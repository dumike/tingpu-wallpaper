package art.inkfalls.tingpu;
import android.content.*;
import android.content.res.AssetFileDescriptor;
import android.hardware.*;
import android.media.*;
import android.os.*;
import android.util.Log;
import android.view.Surface;
import android.view.Choreographer;
import android.view.WindowManager;
import java.nio.ByteBuffer;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** One scene per visible surface. Never reset the decoder at the loop boundary. */
final class Scene implements SensorEventListener, SharedPreferences.OnSharedPreferenceChangeListener {
    private static final String TAG="Tingpu";
    private final Context app;
    private final SharedPreferences pref;
    private final HandlerThread thread=new HandlerThread("Waterfall",android.os.Process.THREAD_PRIORITY_DISPLAY);
    private final Handler handler;
    private final SensorManager sensors;
    private final Viewpoint view=new Viewpoint();
    private boolean tilt,framePending,scheduled,dirty;
    private int rotation;
    private Choreographer clock;
    private final Choreographer.FrameCallback vsync=this::draw;
    private float drawnX,drawnY;
    private Painting painting;
    private MediaExtractor reader;
    private MediaCodec decoder;
    private final MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
    private long inputCount,t0;
    private int output=-1;
    private volatile boolean stopped;
    private final Runnable run=this::pump;

    Scene(Context context, Surface target){
        app=context.getApplicationContext();
        pref=app.getSharedPreferences("art",Context.MODE_PRIVATE);
        sensors=(SensorManager)app.getSystemService(Context.SENSOR_SERVICE);
        thread.start();
        handler=new Handler(thread.getLooper());
        handler.post(()->open(target));
    }
    private void open(Surface surface) {
        try {
            if(stopped || !surface.isValid())return;
            painting=new Painting(app,surface);
            if(stopped)return;
            clock=Choreographer.getInstance();
            rotation=screenRotation();
            pref.registerOnSharedPreferenceChangeListener(this);
            preference();
            painting.draw(false,0,0);
            if(stopped)return;
            painting.stream.setOnFrameAvailableListener(s->{framePending=true;request();},handler);
            reader=new MediaExtractor();
            try(AssetFileDescriptor asset=app.getResources().openRawResourceFd(R.raw.river)){
                reader.setDataSource(asset.getFileDescriptor(),asset.getStartOffset(),asset.getLength());
            }
            reader.selectTrack(0);
            MediaFormat fmt=reader.getTrackFormat(0);
            decoder=MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME));
            decoder.configure(fmt,painting.output,null,0);
            decoder.start();
            Log.i(TAG,"Started "+decoder.getName());
            handler.post(run);
        }catch(Exception e){ Log.e(TAG,"Could not start video",e); endVideo(); }
    }
    // The decoder only supplies new images. Reproject the latest image at
    // display vsync during motion, coalescing sensor, touch and offset events.
    private void request(){
        if(!scheduled && !stopped && clock!=null){
            scheduled=true;
            clock.postFrameCallback(vsync);
        }
    }
    private void draw(long now) {
        scheduled=false;
        if(stopped||painting==null)return;
        try {
            boolean moving=view.advance(now);
            if(framePending||dirty||Math.abs(view.x-drawnX)+Math.abs(view.y-drawnY)>.0008f){
                painting.draw(framePending,view.x,view.y);
                framePending=dirty=false;
                drawnX=view.x;drawnY=view.y;
            }
            if(moving)request();
        }
        catch(RuntimeException e){if(!stopped)Log.e(TAG,"Drawing failed",e);endVideo();}
    }
    private int screenRotation(){
        return ((WindowManager)app.getSystemService(Context.WINDOW_SERVICE)).getDefaultDisplay().getRotation();
    }
    void resize() {
        if(!stopped)handler.post(()->{
            if(stopped||painting==null)return;
            painting.resize();
            int r=screenRotation();
            if(rotation!=r){rotation=r;view.reset(r);}
            dirty=true;request();
        });
    }
    void page(float offset){
        if(!stopped)handler.post(()->{view.page=offset;request();});
    }
    void drag(boolean active,float x,float y){
        if(!stopped)handler.post(()->{
            view.dragging=active;view.dragX=x;view.dragY=y;request();
        });
    }
    private void pump(){
        if(stopped||decoder==null)return;
        try{
            if(output<0){
                for(int i=0;i<6 && !stopped;i++){
                    int idx=decoder.dequeueInputBuffer(0);
                    if(idx<0)break;
                    ByteBuffer buffer=decoder.getInputBuffer(idx);
                    buffer.clear();
                    int n=reader.readSampleData(buffer,0);
                    if(n<=0)throw new IllegalStateException("Missing video sample");
                    // The supplied track has one closed GOP at 24 fps and no B-frames.
                    decoder.queueInputBuffer(idx,0,n,inputCount*1000000L/24,0);
                    ++inputCount;
                    if(!reader.advance()) reader.seekTo(0,MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
                }
                output=decoder.dequeueOutputBuffer(info,1500);
                if(output<0){ handler.postDelayed(run,3L);return; }
                if((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG)!=0){
                    decoder.releaseOutputBuffer(output,false);
                    output=-1;
                    handler.post(run);return;
                }
            }
            long now=System.nanoTime();
            long pts=info.presentationTimeUs*1000L;
            if(t0==0 || now-t0-pts>130000000L)t0=now-pts;
            long wait=t0+pts-now;
            if(wait>1000000L){
                handler.postDelayed(run,wait/1000000L);
                return;
            }
            decoder.releaseOutputBuffer(output,true);
            if(info.presentationTimeUs<=12000000L && info.presentationTimeUs%3000000L==0)
                Log.d(TAG,"Cycle at "+info.presentationTimeUs+" us");
            output=-1;
            handler.post(run);
        } catch(RuntimeException e){
            if(!stopped)Log.e(TAG,"Decoder stopped",e);
            endVideo();
        }
    }
    @Override public void onSharedPreferenceChanged(SharedPreferences p,String key) {
        if(!stopped)handler.post(()->{ if(!stopped) preference(); });
    }
    private void preference(){
        view.strength=pref.getBoolean("tilt",true) ? pref.getInt("strength",100)*.01f : 0f;
        request();
        boolean enabled=view.strength>0;
        if(tilt==enabled)return;
        tilt=enabled;
        view.reset(rotation);
        if(sensors==null)return;
        sensors.unregisterListener(this);
        if(!tilt)return;
        for(int type:new int[]{Sensor.TYPE_GAME_ROTATION_VECTOR,Sensor.TYPE_ROTATION_VECTOR,
                               Sensor.TYPE_GRAVITY,Sensor.TYPE_ACCELEROMETER}){
            Sensor s=sensors.getDefaultSensor(type);
            if(s!=null && sensors.registerListener(this,s,SensorManager.SENSOR_DELAY_GAME,handler)){
                Log.i(TAG,"Motion: "+s.getStringType());
                break;
            }
        }
    }
    @Override public void onSensorChanged(SensorEvent e){
        if(stopped||!tilt)return;
        int type=e.sensor.getType();
        if(type==Sensor.TYPE_GAME_ROTATION_VECTOR||type==Sensor.TYPE_ROTATION_VECTOR){
            SensorManager.getQuaternionFromVector(view.pose,e.values);
            view.accept(true);
        }else{
            float x=e.values[0],y=e.values[1],z=e.values[2];
            if(x*x+y*y+z*z<20f)return;
            view.pose[0]=0;view.pose[1]=x;view.pose[2]=y;view.pose[3]=z;
            view.accept(false);
        }
        request();
    }
    @Override public void onAccuracyChanged(Sensor s,int v){}
    private void endVideo() {
        if(decoder!=null){
            try { decoder.release(); }catch(RuntimeException ignored){}
            decoder=null;
        }
        if(reader!=null){reader.release();reader=null;}
    }
    void close(){close(null);}
    void close(Runnable released){
        if(stopped)return;
        stopped=true;
        CountDownLatch done=new CountDownLatch(1);
        handler.postAtFrontOfQueue(()->{
            try {
                pref.unregisterOnSharedPreferenceChangeListener(this);
                if(clock!=null)clock.removeFrameCallback(vsync);
                if(sensors!=null)sensors.unregisterListener(this);
                endVideo();
                if(painting!=null)painting.close();
            } finally {
                thread.quit();
                done.countDown();
                if(released!=null)released.run();
            }
        });
        try{done.await(600,TimeUnit.MILLISECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}
    }
}
