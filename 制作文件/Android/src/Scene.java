package art.inkfalls.tingpu;
import android.content.*;
import android.content.res.AssetFileDescriptor;
import android.hardware.*;
import android.media.*;
import android.os.*;
import android.util.Log;
import android.view.Surface;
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
    private boolean tilt,origin;
    private float baseX,baseZ,x,y;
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
            pref.registerOnSharedPreferenceChangeListener(this);
            preference();
            painting.draw(false,tilt,x,y);
            painting.stream.setOnFrameAvailableListener(s->draw(),handler);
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
    private void draw() {
        if(stopped||painting==null)return;
        try {painting.draw(true,tilt,x,y);}
        catch(RuntimeException e){if(!stopped)Log.e(TAG,"Drawing failed",e);endVideo();}
    }
    void resize() {
        if(!stopped)handler.post(()->{if(!stopped&&painting!=null)painting.resize();});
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
        tilt=pref.getBoolean("tilt",true);
        x=y=0;origin=false;
        if(sensors==null)return;
        sensors.unregisterListener(this);
        if(!tilt)return;
        Sensor s=sensors.getDefaultSensor(Sensor.TYPE_GRAVITY);
        if(s==null)s=sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if(s!=null)sensors.registerListener(this,s,33000,handler);
        else tilt=false;
    }
    private static float bound(float v){return Math.min(1f,Math.max(-1f,v));}
    @Override public void onSensorChanged(SensorEvent e){
        if(stopped||!tilt)return;
        float gx=e.values[0],gz=e.values[2];
        if(!origin){
            if(gx*gx+gz*gz+e.values[1]*e.values[1]<20f)return;
            baseX=gx;baseZ=gz;origin=true;
        }
        x+=.18f*(bound((gx-baseX)*.30f)-x);
        y+=.18f*(bound((gz-baseZ)*.25f)-y);
    }
    @Override public void onAccuracyChanged(Sensor s,int v){}
    private void endVideo() {
        if(decoder!=null){
            try { decoder.release(); }catch(RuntimeException ignored){}
            decoder=null;
        }
        if(reader!=null){reader.release();reader=null;}
    }
    void close(){
        if(stopped)return;
        stopped=true;
        CountDownLatch done=new CountDownLatch(1);
        handler.postAtFrontOfQueue(()->{
            try {
                pref.unregisterOnSharedPreferenceChangeListener(this);
                if(sensors!=null)sensors.unregisterListener(this);
                endVideo();
                if(painting!=null)painting.close();
            } finally {thread.quit();done.countDown();}
        });
        try{done.await(600,TimeUnit.MILLISECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}
    }
}
