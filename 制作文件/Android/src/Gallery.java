package art.inkfalls.tingpu;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.WallpaperManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public final class Gallery extends Activity implements SurfaceHolder.Callback {
    private Scene scene;
    private SurfaceView film;
    private boolean ready, active, checking, pendingManual, pendingInstall;
    private float downX, downY;
    private TextView updatePill;
    private Updater.Release latestRelease;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private AtomicBoolean activeCancel;

    private int dp(int v){return Math.round(getResources().getDisplayMetrics().density*v);}
    private FrameLayout.LayoutParams box(int w,int h,int where){return new FrameLayout.LayoutParams(w,h,where);}

    private void choose() {
        Intent change = new Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER);
        change.putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,new ComponentName(this,Falls.class));
        try { startActivity(change); }
        catch (RuntimeException e) {
            try { startActivity(new Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)); }
            catch (RuntimeException ignored) {
                Toast.makeText(this,"系统未开放动态壁纸选择器，请在壁纸设置中查找「听瀑」",Toast.LENGTH_LONG).show();
            }
        }
    }

    private void openUrl(String url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
        catch (RuntimeException ignored) {
            Toast.makeText(this,"无法打开浏览器，请手动访问 GitHub 发布页",Toast.LENGTH_LONG).show();
        }
    }

    private void stylePill(boolean highlight) {
        if (updatePill == null) return;
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(18));
        if (highlight) {
            bg.setColor(0xe09a392e);
            bg.setStroke(dp(1), 0x44f9efe1);
        } else {
            bg.setColor(0x66182226);
            bg.setStroke(dp(1), 0x33ffffff);
        }
        updatePill.setBackground(new RippleDrawable(ColorStateList.valueOf(0x35ffffff), bg, null));
    }

    private void updatePillText(String text, boolean highlight) {
        if (updatePill == null) return;
        updatePill.setText(text);
        stylePill(highlight);
    }

    private void checkUpdates(boolean manual) {
        if (checking) {
            if (manual) {
                pendingManual = true;
                updatePillText("检查中…", false);
            }
            return;
        }
        checking = true;
        pendingManual = manual;
        final String current = Updater.currentVersionName(this);
        if (manual) updatePillText("检查中…", false);
        io.execute(() -> {
            try {
                Updater.Release rel = Updater.checkLatest(getApplicationContext());
                boolean newer = Updater.compareVersions(rel.version, current) > 0;
                runOnUiThread(() -> {
                    boolean showUi = pendingManual;
                    checking = false;
                    pendingManual = false;
                    if (isFinishing() || isDestroyed()) return;
                    if (newer) {
                        latestRelease = rel;
                        updatePillText("有新版 v" + rel.version, true);
                        if (showUi) showUpdateDialog(rel);
                    } else {
                        latestRelease = null;
                        updatePillText("v" + current + " · 检查更新", false);
                        if (showUi) {
                            Toast.makeText(this, "当前已是最新版本（v" + current + "）", Toast.LENGTH_SHORT).show();
                        }
                    }
                });
            } catch (Exception e) {
                final String msg = e.getMessage() != null ? e.getMessage() : "网络连接失败";
                runOnUiThread(() -> {
                    boolean showUi = pendingManual;
                    checking = false;
                    pendingManual = false;
                    if (isFinishing() || isDestroyed()) return;
                    updatePillText(latestRelease != null ? "有新版 v" + latestRelease.version : "v" + current + " · 检查更新", latestRelease != null);
                    if (showUi) showErrorDialog("检查更新失败", msg, Updater.RELEASES_PAGE);
                });
            }
        });
    }

    private void showUpdateDialog(Updater.Release rel) {
        String current = Updater.currentVersionName(this);
        StringBuilder msg = new StringBuilder();
        msg.append("当前版本：v").append(current).append("\n");
        msg.append("最新版本：").append(rel.tag);
        if (rel.apkSize > 0) msg.append("（").append(Updater.formatSize(rel.apkSize)).append("）");
        if (!rel.notes.isEmpty()) {
            String trimmed = rel.notes.length() > 420 ? rel.notes.substring(0, 420) + "…" : rel.notes;
            msg.append("\n\n").append(trimmed);
        }
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("发现新版本 " + rel.tag)
            .setMessage(msg.toString())
            .setPositiveButton("下载并安装", (d, w) -> startDownload(rel))
            .setNeutralButton("浏览器查看", (d, w) -> openUrl(rel.htmlUrl))
            .setNegativeButton("稍后再说", null)
            .show();
    }

    private void startDownload(Updater.Release rel) {
        final AtomicBoolean cancelled = new AtomicBoolean(false);
        activeCancel = cancelled;

        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(dp(24), dp(18), dp(24), dp(8));
        TextView status = new TextView(this);
        status.setText("正在连接 GitHub 下载 " + rel.tag + "…");
        status.setTextSize(14);
        wrap.addView(status);

        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setIndeterminate(true);
        bar.setMax(100);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(12);
        wrap.addView(bar, lp);

        AlertDialog dialog = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("正在下载更新")
            .setView(wrap)
            .setCancelable(false)
            .setNegativeButton("取消", (d, w) -> cancelled.set(true))
            .show();

        io.execute(() -> {
            try {
                Updater.downloadAndVerify(getApplicationContext(), rel, (received, total) -> runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || !dialog.isShowing()) return;
                    if (total > 0) {
                        int pct = (int) Math.min(100, (received * 100L) / total);
                        bar.setIndeterminate(false);
                        bar.setProgress(pct);
                        status.setText("已下载 " + Updater.formatSize(received) + " / " + Updater.formatSize(total) + "（" + pct + "%）");
                    } else {
                        status.setText("已下载 " + Updater.formatSize(received) + "…");
                    }
                }), cancelled);

                runOnUiThread(() -> {
                    if (dialog.isShowing()) dialog.dismiss();
                    if (isFinishing() || isDestroyed()) return;
                    triggerInstallOrPermission();
                });
            } catch (Exception e) {
                final String err = e.getMessage() != null ? e.getMessage() : "下载失败";
                runOnUiThread(() -> {
                    if (dialog.isShowing()) dialog.dismiss();
                    if (isFinishing() || isDestroyed()) return;
                    if (!cancelled.get()) {
                        showErrorDialog("更新未能完成", err, rel.htmlUrl);
                    } else {
                        Toast.makeText(this, "已取消下载", Toast.LENGTH_SHORT).show();
                    }
                });
            }
        });
    }

    private void triggerInstallOrPermission() {
        if (Updater.launchInstall(this)) {
            pendingInstall = false;
            return;
        }
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("需要允许安装更新")
            .setMessage("安装包已校验通过。请在接下来的系统页面打开「允许来自此来源的应用」，返回后将自动继续安装。")
            .setPositiveButton("前往开启", (d, w) -> {
                pendingInstall = true;
                Intent intent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName()));
                try { startActivity(intent); }
                catch (RuntimeException e) {
                    pendingInstall = false;
                    Toast.makeText(this, "无法打开安装权限设置，请在系统设置中允许本应用安装未知应用", Toast.LENGTH_LONG).show();
                }
            })
            .setNegativeButton("稍后安装", null)
            .show();
    }

    private void showErrorDialog(String title, String message, String fallbackUrl) {
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(title)
            .setMessage(message + "\n\n如果当前网络直连 GitHub 较慢，也可以直接在浏览器打开发布页下载。")
            .setPositiveButton("浏览器打开", (d, w) -> openUrl(fallbackUrl))
            .setNegativeButton("关闭", null)
            .show();
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Window w=getWindow();
        if (Build.VERSION.SDK_INT>=30) w.setDecorFitsSystemWindows(false);
        else w.getDecorView().setSystemUiVisibility(1792 | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        if (Build.VERSION.SDK_INT>=29) w.setNavigationBarContrastEnforced(false);
        FrameLayout root=new FrameLayout(this);
        film=new SurfaceView(this);
        film.getHolder().addCallback(this);
        film.setOnTouchListener((v,e)->{
            if(scene==null)return false;
            switch(e.getActionMasked()){
                case MotionEvent.ACTION_DOWN:
                    downX=e.getX();downY=e.getY();
                    scene.drag(true,0,0);
                    break;
                case MotionEvent.ACTION_MOVE:
                    scene.drag(true,(e.getX()-downX)/(.28f*v.getWidth()),
                                     (e.getY()-downY)/(.18f*v.getHeight()));
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    scene.drag(false,0,0);
                    break;
            }
            return true;
        });
        root.addView(film,box(-1,-1,Gravity.CENTER));
        FrameLayout ui=new FrameLayout(this);
        root.addView(ui,box(-1,-1,Gravity.CENTER));
        ui.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{0x12ffffff,0x00000000,0x00000000,0x00000000,0x00000000,0x00000000,0x91070a0c,0xf5080e12}));
        ui.setOnApplyWindowInsetsListener((v,insets)->{
            int top=insets.getSystemWindowInsetTop(),bottom=insets.getSystemWindowInsetBottom();
            if (Build.VERSION.SDK_INT>=30){
                Insets bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                top=bars.top; bottom=bars.bottom;
            }
            v.setPadding(dp(27),top+dp(17),dp(27),bottom+dp(21));
            return insets;
        });
        LinearLayout label=new LinearLayout(this);
        label.setGravity(Gravity.CENTER_VERTICAL);
        TextView title=new TextView(this);
        title.setText("听瀑");
        title.setTypeface(Typeface.SERIF);
        title.setLetterSpacing(.12f);
        title.setTextColor(0xff222c31);
        title.setTextSize(38);
        title.setIncludeFontPadding(false);
        label.addView(title);
        TextView seal=new TextView(this);
        seal.setText("山\n水");
        seal.setTextSize(10);
        seal.setTextColor(0xfff9efe1);
        seal.setGravity(Gravity.CENTER);
        GradientDrawable stamp=new GradientDrawable();
        stamp.setColor(0xff9a392e);stamp.setCornerRadius(dp(3));
        seal.setBackground(stamp);
        label.addView(seal,new LinearLayout.LayoutParams(dp(17),dp(31)));
        ui.addView(label,box(-2,-2,Gravity.TOP|Gravity.START));

        updatePill=new TextView(this);
        updatePill.setText("v"+Updater.currentVersionName(this)+" · 检查更新");
        updatePill.setTextColor(0xfff5f3ee);
        updatePill.setTextSize(12);
        updatePill.setPadding(dp(12),dp(7),dp(12),dp(7));
        updatePill.setContentDescription("检查 GitHub 更新");
        stylePill(false);
        updatePill.setOnClickListener(v->{
            if(latestRelease!=null)showUpdateDialog(latestRelease);
            else checkUpdates(true);
        });
        FrameLayout.LayoutParams pillLp=box(-2,-2,Gravity.TOP|Gravity.END);
        pillLp.topMargin=dp(6);
        ui.addView(updatePill,pillLp);

        LinearLayout panel=new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        LinearLayout row=new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView text=new TextView(this);
        text.setText("转动手机或拖动画面试看");
        text.setTextColor(0xfff5f3ee);
        text.setTextSize(15);
        row.addView(text,new LinearLayout.LayoutParams(0,-2,1));
        Switch tilt=new Switch(this);
        tilt.setContentDescription("开启视差");
        SharedPreferences pref=getSharedPreferences("art",MODE_PRIVATE);
        tilt.setChecked(pref.getBoolean("tilt",true));
        row.addView(tilt,new LinearLayout.LayoutParams(-2,dp(47)));
        row.setOnClickListener(v->tilt.toggle());
        panel.addView(row);
        LinearLayout controls=new LinearLayout(this);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        TextView value=new TextView(this);
        value.setTextColor(0xfff5f3ee);
        value.setTextSize(14);
        SeekBar strength=new SeekBar(this);
        strength.setContentDescription("视差强度");
        strength.setMax(100);
        strength.setProgress(pref.getInt("strength",100));
        strength.setEnabled(tilt.isChecked());
        value.setText("视差强度  "+strength.getProgress()+"%");
        controls.addView(value,new LinearLayout.LayoutParams(dp(119),-2));
        controls.addView(strength,new LinearLayout.LayoutParams(0,dp(44),1));
        strength.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int level,boolean user){
                value.setText("视差强度  "+level+"%");
                if(user)pref.edit().putInt("strength",level).apply();
            }
            public void onStartTrackingTouch(SeekBar bar){}
            public void onStopTrackingTouch(SeekBar bar){}
        });
        tilt.setOnCheckedChangeListener((v,enable)->{
            strength.setEnabled(enable);
            pref.edit().putBoolean("tilt",enable).apply();
        });
        panel.addView(controls);
        Button button=new Button(this);
        GradientDrawable shape=new GradientDrawable();
        shape.setColor(0xfff3f1eb);
        shape.setCornerRadius(dp(28));
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x30212b2c),shape,null));
        button.setText("预览并设置壁纸");
        button.setTextColor(0xff192124);
        button.setTextSize(16);
        button.setLetterSpacing(.045f);
        button.setOnClickListener(v->choose());
        LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-1,dp(52));
        bp.topMargin=dp(7);
        panel.addView(button,bp);
        ui.addView(panel,box(-1,-2,Gravity.BOTTOM));
        setContentView(root);

        io.execute(() -> Updater.cleanStaleCache(getApplicationContext()));
        checkUpdates(false);
    }

    private void refresh() {
        if(active && ready){
            if(scene==null)scene=new Scene(this,film.getHolder().getSurface());
        }else if(scene!=null){scene.close();scene=null;}
    }

    @Override public void onResume(){
        super.onResume();
        active=true;
        refresh();
        if (pendingInstall && UpdateProvider.apkFile(this).isFile()
                && getPackageManager().canRequestPackageInstalls()) {
            pendingInstall = false;
            Updater.launchInstall(this);
        }
    }
    @Override public void onPause(){active=false;refresh();super.onPause();}
    @Override protected void onDestroy(){
        if(activeCancel!=null)activeCancel.set(true);
        io.shutdownNow();
        super.onDestroy();
    }
    public void surfaceCreated(SurfaceHolder h){ready=true;refresh();}
    public void surfaceChanged(SurfaceHolder h,int f,int w,int y){if(scene!=null)scene.resize();}
    public void surfaceDestroyed(SurfaceHolder h){ready=false;refresh();}
}
