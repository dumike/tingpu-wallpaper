package art.inkfalls.tingpu;

import android.service.wallpaper.WallpaperService;
import android.os.Handler;
import android.os.Looper;
import android.view.SurfaceHolder;

public final class Falls extends WallpaperService {
    @Override public Engine onCreateEngine() { return new InkEngine(); }
    final class InkEngine extends Engine {
        private Scene scene;
        private final Handler main=new Handler(Looper.getMainLooper());
        private boolean ready, showing, closing;
        private float page,firstOffset=Float.NaN;
        @Override public void onCreate(SurfaceHolder holder) {
            super.onCreate(holder);
            setOffsetNotificationsEnabled(true);
            setTouchEventsEnabled(false);
        }
        @Override public void onOffsetsChanged(float x,float y,float xStep,float yStep,int px,int py) {
            if(isPreview() || !(x>=0 && x<=1))return;
            if(Float.isNaN(firstOffset))firstOffset=x;
            // Even a one-page launcher may report x=0, xStep=1. The first
            // real offset is neutral, and a launcher that never scrolls stays so.
            page=(firstOffset-x)*.66f;
            if(scene!=null)scene.page(page);
        }
        private void sync() {
            // The picker may hide and immediately show the very same Surface.
            // Don't start a second EGL producer while the first is releasing.
            if(closing)return;
            if (ready && showing && getSurfaceHolder().getSurface().isValid()) {
                if (scene == null) {
                    scene = new Scene(Falls.this, getSurfaceHolder().getSurface());
                    scene.page(page);
                }
            } else if (scene != null) {
                closing=true;
                scene.close(()->main.post(()->{closing=false;sync();}));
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
