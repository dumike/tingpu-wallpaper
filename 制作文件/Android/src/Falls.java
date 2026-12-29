package art.inkfalls.tingpu;

import android.service.wallpaper.WallpaperService;
import android.view.SurfaceHolder;

public final class Falls extends WallpaperService {
    @Override public Engine onCreateEngine() { return new InkEngine(); }
    final class InkEngine extends Engine {
        private Scene scene;
        private boolean ready, showing;
        @Override public void onCreate(SurfaceHolder holder) {
            super.onCreate(holder);
            setOffsetNotificationsEnabled(false);
            setTouchEventsEnabled(false);
        }
        private void sync() {
            if (ready && showing && getSurfaceHolder().getSurface().isValid()) {
                if (scene == null) scene = new Scene(Falls.this, getSurfaceHolder().getSurface());
            } else if (scene != null) {
                scene.close();
                scene = null;
            }
        }
        @Override public void onSurfaceCreated(SurfaceHolder holder) {
            super.onSurfaceCreated(holder);
            ready = true;
            sync();
        }
        @Override public void onSurfaceChanged(SurfaceHolder holder, int format, int w, int h) {
            super.onSurfaceChanged(holder,format,w,h);
            sync();
            if (scene != null) scene.resize();
        }
        @Override public void onVisibilityChanged(boolean visible) {
            super.onVisibilityChanged(visible);
            showing=visible;
            sync();
        }
        @Override public void onSurfaceDestroyed(SurfaceHolder holder) {
            ready=false;
            sync();
            super.onSurfaceDestroyed(holder);
        }
        @Override public void onDestroy() {
            ready=false;
            sync();
            super.onDestroy();
        }
    }
}
