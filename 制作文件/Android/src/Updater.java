package art.inkfalls.tingpu;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.net.Uri;
import android.os.Build;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/** GitHub Releases checker, verified APK downloader, and installer launcher. */
final class Updater {
    static final String REPO = "dumike/tingpu-wallpaper";
    static final String API_LATEST = "https://api.github.com/repos/" + REPO + "/releases/latest";
    static final String RELEASES_PAGE = "https://github.com/" + REPO + "/releases/latest";
    private static final int MAX_REDIRECTS = 6;
    private static final Pattern HEX64 = Pattern.compile("\\b([0-9a-fA-F]{64})\\b");

    interface Progress {
        void onProgress(long received, long total);
    }

    static final class Release {
        final String tag;
        final String version;
        final String notes;
        final String htmlUrl;
        final String apkName;
        final String apkUrl;
        final long apkSize;
        final String sha256;

        Release(String tag, String version, String notes, String htmlUrl,
                String apkName, String apkUrl, long apkSize, String sha256) {
            this.tag = tag;
            this.version = version;
            this.notes = notes;
            this.htmlUrl = htmlUrl;
            this.apkName = apkName;
            this.apkUrl = apkUrl;
            this.apkSize = apkSize;
            this.sha256 = sha256;
        }
    }

    static String currentVersionName(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            return pi.versionName != null ? pi.versionName : "0.0.0";
        } catch (PackageManager.NameNotFoundException e) {
            return "0.0.0";
        }
    }

    @SuppressWarnings("deprecation")
    static long currentVersionCode(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
        } catch (PackageManager.NameNotFoundException e) {
            return 0L;
        }
    }

    static boolean isAllowedUrl(String rawUrl) {
        try {
            URL u = new URL(rawUrl);
            if (!"https".equalsIgnoreCase(u.getProtocol())) return false;
            String host = u.getHost();
            if (host == null) return false;
            String h = host.toLowerCase(Locale.ROOT);
            return "github.com".equals(h)
                || "api.github.com".equals(h)
                || h.endsWith(".githubusercontent.com");
        } catch (Exception e) {
            return false;
        }
    }

    /** Compare semantic versions like v2.1.0 vs 2.10.0. Returns >0 if a > b. */
    static int compareVersions(String a, String b) {
        String sa = normalizeVersion(a);
        String sb = normalizeVersion(b);
        int dashA = sa.indexOf('-');
        int dashB = sb.indexOf('-');
        String coreA = dashA >= 0 ? sa.substring(0, dashA) : sa;
        String coreB = dashB >= 0 ? sb.substring(0, dashB) : sb;
        String[] pa = coreA.split("\\.");
        String[] pb = coreB.split("\\.");
        int n = Math.max(pa.length, pb.length);
        for (int i = 0; i < n; i++) {
            int va = i < pa.length ? parseIntSafe(pa[i]) : 0;
            int vb = i < pb.length ? parseIntSafe(pb[i]) : 0;
            if (va != vb) return Integer.compare(va, vb);
        }
        // Stable release beats pre-release with the same numeric version.
        if (dashA < 0 && dashB >= 0) return 1;
        if (dashA >= 0 && dashB < 0) return -1;
        if (dashA >= 0) return sa.substring(dashA + 1).compareTo(sb.substring(dashB + 1));
        return 0;
    }

    static String normalizeVersion(String raw) {
        if (raw == null) return "0";
        String s = raw.trim();
        if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1);
        return s.isEmpty() ? "0" : s;
    }

    private static int parseIntSafe(String part) {
        int val = 0;
        for (int i = 0; i < part.length(); i++) {
            char c = part.charAt(i);
            if (c < '0' || c > '9') break;
            val = val * 10 + (c - '0');
        }
        return val;
    }

    static Release parseRelease(String jsonText) throws Exception {
        JSONObject obj = new JSONObject(jsonText);
        if (obj.optBoolean("draft", false)) throw new IOException("Release 为草稿状态");
        String tag = obj.optString("tag_name", "").trim();
        if (tag.isEmpty()) throw new IOException("Release 缺少版本号");
        String version = normalizeVersion(tag);
        String notes = obj.optString("body", "").trim();
        String htmlUrl = obj.optString("html_url", RELEASES_PAGE).trim();
        if (!isAllowedUrl(htmlUrl)) htmlUrl = RELEASES_PAGE;

        JSONArray assets = obj.optJSONArray("assets");
        JSONObject chosen = null;
        if (assets != null) {
            for (int i = 0; i < assets.length(); i++) {
                JSONObject a = assets.optJSONObject(i);
                if (a == null) continue;
                String name = a.optString("name", "");
                if (name.equalsIgnoreCase("Tingpu.apk")) {
                    chosen = a;
                    break;
                }
                if (chosen == null && name.toLowerCase(Locale.ROOT).endsWith(".apk")) {
                    chosen = a;
                }
            }
        }
        if (chosen == null) throw new IOException("该版本未附带 APK 安装包");
        String apkName = chosen.optString("name", "Tingpu.apk");
        String apkUrl = chosen.optString("browser_download_url", "").trim();
        if (!isAllowedUrl(apkUrl)) throw new IOException("安装包下载地址不受信任");
        long apkSize = chosen.optLong("size", -1L);
        String sha256 = extractSha256(chosen.optString("digest", ""), notes, apkName);
        return new Release(tag, version, notes, htmlUrl, apkName, apkUrl, apkSize, sha256);
    }

    static String extractSha256(String digestField, String notes, String apkName) {
        if (digestField != null) {
            String d = digestField.trim().toLowerCase(Locale.ROOT);
            if (d.startsWith("sha256:")) {
                String hex = d.substring(7).trim();
                if (hex.matches("[0-9a-f]{64}")) return hex;
            }
        }
        if (notes != null && !notes.isEmpty()) {
            String lowerName = apkName.toLowerCase(Locale.ROOT);
            for (String line : notes.split("\\r?\\n")) {
                if (line.toLowerCase(Locale.ROOT).contains(lowerName)) {
                    Matcher m = HEX64.matcher(line);
                    if (m.find()) return m.group(1).toLowerCase(Locale.ROOT);
                }
            }
        }
        return null;
    }

    static Release checkLatest(Context ctx) throws Exception {
        String ver = currentVersionName(ctx);
        Exception apiErr = null;
        try {
            return checkLatestViaApi(ver);
        } catch (Exception e) {
            apiErr = e;
        }
        try {
            return checkLatestViaWeb(ver);
        } catch (Exception webErr) {
            throw apiErr != null ? apiErr : webErr;
        }
    }

    static Release checkLatestViaApi(String currentVer) throws Exception {
        HttpURLConnection conn = openGet(API_LATEST, currentVer, true);
        try {
            int code = conn.getResponseCode();
            if (code == 404) throw new IOException("GitHub 上尚未发布可用版本");
            if (code == 403) throw new IOException("GitHub 接口访问频繁，请稍后重试或用浏览器查看");
            if (code != 200) throw new IOException("检查更新失败（HTTP " + code + "）");
            String body = readUtf8(conn.getInputStream(), 512 * 1024);
            return parseRelease(body);
        } finally {
            conn.disconnect();
        }
    }

    static String parseTagFromRedirect(String location) {
        if (location == null || !isAllowedUrl(location)) return null;
        String marker = "/releases/tag/";
        int idx = location.indexOf(marker);
        if (idx < 0) return null;
        String rest = location.substring(idx + marker.length());
        int cut = rest.length();
        for (char sep : new char[]{'?', '#', '/'}) {
            int p = rest.indexOf(sep);
            if (p >= 0 && p < cut) cut = p;
        }
        String tag = rest.substring(0, cut).trim();
        return tag.matches("[A-Za-z0-9._-]{1,48}") ? tag : null;
    }

    static Release checkLatestViaWeb(String currentVer) throws Exception {
        HttpURLConnection conn = openGet(RELEASES_PAGE, currentVer, false);
        String loc;
        try {
            int code = conn.getResponseCode();
            if (code != 301 && code != 302 && code != 303 && code != 307 && code != 308) {
                throw new IOException("无法获取最新版本页（HTTP " + code + "）");
            }
            loc = conn.getHeaderField("Location");
            if (loc != null) loc = new URL(new URL(RELEASES_PAGE), loc).toString();
        } finally {
            conn.disconnect();
        }
        String tag = parseTagFromRedirect(loc);
        if (tag == null) throw new IOException("未能从 GitHub 发布页解析版本号");
        String apkUrl = "https://github.com/" + REPO + "/releases/download/" + tag + "/Tingpu.apk";
        String shaUrl = "https://github.com/" + REPO + "/releases/download/" + tag + "/SHA256.txt";
        String sha256 = null;
        try {
            String shaText = fetchTextFollowingRedirects(shaUrl, currentVer, 64 * 1024);
            sha256 = extractSha256(null, shaText, "Tingpu.apk");
        } catch (Exception ignored) {
        }
        return new Release(tag, normalizeVersion(tag),
            "检测到 GitHub 最新版本 " + tag + "（已通过发布页直连获取）。",
            loc, "Tingpu.apk", apkUrl, -1L, sha256);
    }

    private static String fetchTextFollowingRedirects(String startUrl, String currentVer, int maxBytes) throws IOException {
        String currentUrl = startUrl;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            if (!isAllowedUrl(currentUrl)) throw new IOException("重定向目标不受信任");
            HttpURLConnection conn = openGet(currentUrl, currentVer, false);
            try {
                int code = conn.getResponseCode();
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    String loc = conn.getHeaderField("Location");
                    if (loc == null || loc.trim().isEmpty()) throw new IOException("重定向无效");
                    currentUrl = new URL(new URL(currentUrl), loc).toString();
                    continue;
                }
                if (code != 200) throw new IOException("HTTP " + code);
                return readUtf8(conn.getInputStream(), maxBytes);
            } finally {
                conn.disconnect();
            }
        }
        throw new IOException("重定向次数过多");
    }

    static File downloadAndVerify(Context ctx, Release rel, Progress progress, AtomicBoolean cancelled) throws Exception {
        File dir = UpdateProvider.updateDir(ctx);
        if (!dir.exists() && !dir.mkdirs()) throw new IOException("无法创建更新缓存目录");
        File part = UpdateProvider.partFile(ctx);
        File target = UpdateProvider.apkFile(ctx);
        if (part.exists()) part.delete();

        String currentUrl = rel.apkUrl;
        HttpURLConnection conn = null;
        try {
            for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
                if (cancelled.get()) throw new IOException("已取消下载");
                if (!isAllowedUrl(currentUrl)) throw new IOException("重定向目标不受信任");
                conn = openGet(currentUrl, currentVersionName(ctx), false);
                int code = conn.getResponseCode();
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    String loc = conn.getHeaderField("Location");
                    conn.disconnect();
                    conn = null;
                    if (loc == null || loc.trim().isEmpty()) throw new IOException("下载地址重定向无效");
                    currentUrl = new URL(new URL(currentUrl), loc).toString();
                    continue;
                }
                if (code != 200) throw new IOException("下载安装包失败（HTTP " + code + "）");
                break;
            }
            if (conn == null) throw new IOException("重定向次数过多");

            long total = conn.getContentLengthLong();
            if (total <= 0) total = rel.apkSize;
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            long received = 0;
            long lastReport = 0;
            byte[] buf = new byte[16384];
            try (InputStream in = new BufferedInputStream(conn.getInputStream());
                 OutputStream out = new BufferedOutputStream(new FileOutputStream(part))) {
                int n;
                while ((n = in.read(buf)) != -1) {
                    if (cancelled.get()) throw new IOException("已取消下载");
                    out.write(buf, 0, n);
                    md.update(buf, 0, n);
                    received += n;
                    long now = System.currentTimeMillis();
                    if (progress != null && (now - lastReport >= 80 || (total > 0 && received >= total))) {
                        lastReport = now;
                        progress.onProgress(received, total);
                    }
                }
                out.flush();
            }
            if (rel.apkSize > 0 && received != rel.apkSize) {
                throw new IOException("安装包下载不完整（" + received + "/" + rel.apkSize + "）");
            }
            String actualHash = toHex(md.digest());
            if (rel.sha256 != null && !rel.sha256.equalsIgnoreCase(actualHash)) {
                throw new IOException("安装包 SHA-256 校验失败，已中止安装");
            }
            verifyArchive(ctx, part);
            if (target.exists() && !target.delete()) throw new IOException("无法清理旧缓存包");
            if (!part.renameTo(target)) throw new IOException("无法保存已校验的安装包");
            return target;
        } catch (Exception e) {
            if (part.exists()) part.delete();
            throw e;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    @SuppressWarnings("deprecation")
    private static void verifyArchive(Context ctx, File apk) throws Exception {
        PackageManager pm = ctx.getPackageManager();
        String pkg = ctx.getPackageName();
        int flags = Build.VERSION.SDK_INT >= 28
            ? PackageManager.GET_SIGNING_CERTIFICATES
            : PackageManager.GET_SIGNATURES;
        PackageInfo archive = pm.getPackageArchiveInfo(apk.getAbsolutePath(), flags);
        if (archive == null) throw new IOException("下载的文件不是有效的 Android 安装包");
        if (!pkg.equals(archive.packageName)) {
            throw new IOException("安装包包名不匹配：" + archive.packageName);
        }
        long archiveCode = Build.VERSION.SDK_INT >= 28 ? archive.getLongVersionCode() : archive.versionCode;
        long installedCode = currentVersionCode(ctx);
        if (archiveCode <= installedCode) {
            throw new IOException("安装包版本不高于当前已安装版本");
        }
        PackageInfo installed = pm.getPackageInfo(pkg, flags);
        Set<String> installedSigs = signerHashes(installed);
        Set<String> archiveSigs = signerHashes(archive);
        if (installedSigs.isEmpty() || !installedSigs.equals(archiveSigs)) {
            throw new IOException("安装包签名与当前版本不一致，无法覆盖安装");
        }
    }

    @SuppressWarnings("deprecation")
    private static Set<String> signerHashes(PackageInfo pi) throws Exception {
        Set<String> out = new HashSet<>();
        Signature[] sigs = null;
        if (Build.VERSION.SDK_INT >= 28 && pi.signingInfo != null) {
            SigningInfo si = pi.signingInfo;
            sigs = si.hasMultipleSigners() ? si.getApkContentsSigners() : si.getSigningCertificateHistory();
            if (sigs == null || sigs.length == 0) sigs = si.getApkContentsSigners();
        } else {
            sigs = pi.signatures;
        }
        if (sigs == null) return out;
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        for (Signature s : sigs) {
            if (s != null) out.add(toHex(md.digest(s.toByteArray())));
        }
        return out;
    }

    static boolean launchInstall(Activity activity) {
        if (!activity.getPackageManager().canRequestPackageInstalls()) return false;
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(UpdateProvider.APK_URI, "application/vnd.android.package-archive");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        activity.startActivity(intent);
        return true;
    }

    @SuppressWarnings("deprecation")
    static void cleanStaleCache(Context ctx) {
        try {
            File part = UpdateProvider.partFile(ctx);
            if (part.exists()) part.delete();
            File cached = UpdateProvider.apkFile(ctx);
            if (!cached.isFile()) return;
            PackageInfo archive = ctx.getPackageManager().getPackageArchiveInfo(cached.getAbsolutePath(), 0);
            if (archive == null) {
                cached.delete();
                return;
            }
            long archiveCode = Build.VERSION.SDK_INT >= 28 ? archive.getLongVersionCode() : archive.versionCode;
            if (archiveCode <= currentVersionCode(ctx)) cached.delete();
        } catch (Exception ignored) {
        }
    }

    static String formatSize(long bytes) {
        if (bytes <= 0) return "";
        if (bytes < 1024L * 1024L) return String.format(Locale.US, "%.0f KB", bytes / 1024.0);
        return String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0));
    }

    private static HttpURLConnection openGet(String url, String version, boolean isApi) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setRequestMethod("GET");
        conn.setInstanceFollowRedirects(false);
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(isApi ? 12000 : 25000);
        conn.setRequestProperty("User-Agent", "Tingpu-Android/" + version);
        if (isApi) {
            conn.setRequestProperty("Accept", "application/vnd.github+json");
            conn.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
        }
        return conn;
    }

    private static String readUtf8(InputStream in, int maxBytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int total = 0, n;
        try (InputStream s = in) {
            while ((n = s.read(buf)) != -1) {
                total += n;
                if (total > maxBytes) throw new IOException("响应体积过大");
                out.write(buf, 0, n);
            }
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String toHex(byte[] data) {
        char[] digits = "0123456789abcdef".toCharArray();
        char[] out = new char[data.length * 2];
        for (int i = 0; i < data.length; i++) {
            int v = data[i] & 0xff;
            out[i * 2] = digits[v >>> 4];
            out[i * 2 + 1] = digits[v & 0x0f];
        }
        return new String(out);
    }
}
