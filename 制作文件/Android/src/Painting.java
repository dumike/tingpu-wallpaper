package art.inkfalls.tingpu;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.SurfaceTexture;
import android.opengl.*;
import android.view.Surface;
import java.nio.*;
import static android.opengl.GLES20.*;
import static android.opengl.EGL14.*;

final class Painting {
    private final EGLDisplay display;
    private final EGLContext context;
    private final EGLSurface window;
    private final FloatBuffer vertices;
    private final int[] textures=new int[7];
    private final float[] matrix=new float[16];
    final SurfaceTexture stream;
    final Surface output;
    private final int program;
    private final int uVideo,uMatrix,uFit,uTilt;
    private int w,h;
    private boolean ready;
    private static final String VERT =
        "attribute vec2 point; varying vec2 uv; uniform vec2 fit;" +
        "void main(){gl_Position=vec4(point,0.,1.);uv=vec2(.5)+point*vec2(.5,-.5)*fit;}";
    private static final String FRAG =
        "#extension GL_OES_EGL_image_external : require\n"+
        "precision highp float; varying vec2 uv; uniform samplerExternalOES film;"+
        "uniform sampler2D depthMap, poster, matte, mist, valley, horizon; uniform mat4 transform;"+
        "uniform vec2 tilt,fit; uniform bool video;"+
        "vec3 sampleFrame(vec2 p){"+
        "  vec2 st=(transform*vec4(p.x,1.-p.y,0.,1.)).xy;"+
        "  return video?texture2D(film,st).rgb:texture2D(poster,p).rgb;"+
        "}"+
        "void main(){"+
        // Both waterfalls use the fixed video UV. Mask, fill and video of
        // each moving layer share their own translated coordinates.
        "  vec2 stepUV=tilt*fit;"+
        "  vec2 peakUV=uv-stepUV*vec2(.016,.008);"+
        "  vec2 midUV=uv-stepUV*vec2(.0325,.015);"+
        "  vec2 nearUV=uv-stepUV*vec2(.0485,.0225);"+
        "  vec3 scene=mix(sampleFrame(uv),texture2D(horizon,uv).rgb,texture2D(depthMap,uv).a);"+
        "  vec2 peak=texture2D(depthMap,peakUV).rb;"+
        "  vec3 rock=mix(sampleFrame(peakUV),texture2D(valley,peakUV).rgb,peak.y);"+
        "  scene=mix(scene,rock,peak.x);"+
        "  vec3 house=mix(sampleFrame(midUV),texture2D(mist,midUV).rgb,texture2D(matte,midUV).b);"+
        "  scene=mix(scene,house,texture2D(depthMap,midUV).g);"+
        "  vec3 front=sampleFrame(nearUV);"+
        "  vec2 key=texture2D(matte,nearUV).rg;"+
        "  float a=max(key.r,key.g*(1.-smoothstep(42./255.,125./255.,front.g)));"+
        "  gl_FragColor=vec4(mix(scene,front,a),1.);}";
    private static int shader(int type,String body) {
        int id=glCreateShader(type);
        glShaderSource(id,body);glCompileShader(id);
        int[] state=new int[1];
        glGetShaderiv(id,GL_COMPILE_STATUS,state,0);
        if (state[0]==0)throw new IllegalStateException(glGetShaderInfoLog(id));
        return id;
    }
    private static void setTexture(int type,int tex,int unit) {
        glActiveTexture(GL_TEXTURE0+unit); glBindTexture(type,tex);
        glTexParameteri(type,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);
        glTexParameteri(type,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
        glTexParameteri(type,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
        glTexParameteri(type,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
    }
    private void bitmap(Context app,int res,int unit) {
        setTexture(GL_TEXTURE_2D,textures[unit],unit);
        BitmapFactory.Options opts=new BitmapFactory.Options();
        opts.inScaled=false;
        // depth.png stores four independent masks, including the alpha byte.
        opts.inPremultiplied=false;
        opts.inPreferredConfig=Bitmap.Config.ARGB_8888;
        Bitmap img=BitmapFactory.decodeResource(app.getResources(),res,opts);
        GLUtils.texImage2D(GL_TEXTURE_2D,0,img,0);
        img.recycle();
    }
    Painting(Context app,Surface target) {
        display=eglGetDisplay(EGL_DEFAULT_DISPLAY);
        int[] num=new int[2];
        if(!eglInitialize(display,num,0,num,1)) throw new IllegalStateException("EGL init");
        int[] attrs={EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,
            EGL_RENDERABLE_TYPE,EGL_OPENGL_ES2_BIT,EGL_SURFACE_TYPE,EGL_WINDOW_BIT,EGL_NONE};
        EGLConfig[] configs=new EGLConfig[1];
        if(!eglChooseConfig(display,attrs,0,configs,0,1,num,0)||num[0]==0)throw new IllegalStateException("EGL config");
        context=eglCreateContext(display,configs[0],EGL_NO_CONTEXT,new int[]{EGL_CONTEXT_CLIENT_VERSION,2,EGL_NONE},0);
        window=eglCreateWindowSurface(display,configs[0],target,new int[]{EGL_NONE},0);
        if(!eglMakeCurrent(display,window,window,context))throw new IllegalStateException("EGL window");
        program=glCreateProgram();
        int v=shader(GL_VERTEX_SHADER,VERT), f=shader(GL_FRAGMENT_SHADER,FRAG);
        glAttachShader(program,v);glAttachShader(program,f);
        glLinkProgram(program);glDeleteShader(v);glDeleteShader(f);
        glGetProgramiv(program,GL_LINK_STATUS,num,0);
        if(num[0]==0)throw new IllegalStateException(glGetProgramInfoLog(program));
        glUseProgram(program);
        vertices=ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer();
        vertices.put(new float[]{-1,-1,1,-1,-1,1,1,1}).position(0);
        int a=glGetAttribLocation(program,"point");
        glVertexAttribPointer(a,2,GL_FLOAT,false,0,vertices);glEnableVertexAttribArray(a);
        glGenTextures(textures.length,textures,0);
        bitmap(app,R.drawable.depth,1);bitmap(app,R.drawable.still,2);
        bitmap(app,R.drawable.matte,3);bitmap(app,R.drawable.mist,4);
        bitmap(app,R.drawable.valley,5);bitmap(app,R.drawable.horizon,6);
        setTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,textures[0],0);
        stream=new SurfaceTexture(textures[0]);
        stream.setDefaultBufferSize(1440,3168);
        output=new Surface(stream);
        glUniform1i(glGetUniformLocation(program,"film"),0);
        glUniform1i(glGetUniformLocation(program,"depthMap"),1);
        glUniform1i(glGetUniformLocation(program,"poster"),2);
        glUniform1i(glGetUniformLocation(program,"matte"),3);
        glUniform1i(glGetUniformLocation(program,"mist"),4);
        glUniform1i(glGetUniformLocation(program,"valley"),5);
        glUniform1i(glGetUniformLocation(program,"horizon"),6);
        uVideo=glGetUniformLocation(program,"video");
        uTilt=glGetUniformLocation(program,"tilt");
        uFit=glGetUniformLocation(program,"fit");
        uMatrix=glGetUniformLocation(program,"transform");
        Matrix.setIdentityM(matrix,0);
        resize();
    }
    void resize() {
        int[] a=new int[2];
        eglQuerySurface(display,window,EGL_WIDTH,a,0);
        eglQuerySurface(display,window,EGL_HEIGHT,a,1);
        w=Math.max(1,a[0]);h=Math.max(1,a[1]);
        glViewport(0,0,w,h);
    }
    void draw(boolean update,float x,float y) {
        if(update){
            stream.updateTexImage();
            stream.getTransformMatrix(matrix);
            ready=true;
        }
        float ratio=(w*3168f)/(h*1440f);
        // Fixed framing even at zero intensity. At maximum excursion the
        // nearest UV is .05 - .90 * .0485 = .00635 from the edge.
        float scale=.90f;
        glUniform2f(uFit,scale*Math.min(1f,ratio),scale*Math.min(1f,1f/ratio));
        glUniform2f(uTilt,x,y);
        glUniform1i(uVideo,ready?1:0);
        glUniformMatrix4fv(uMatrix,1,false,matrix,0);
        glDrawArrays(GL_TRIANGLE_STRIP,0,4);
        if(!eglSwapBuffers(display,window))throw new IllegalStateException("Surface released");
    }
    void close() {
        stream.setOnFrameAvailableListener(null);
        output.release();stream.release();
        glDeleteTextures(textures.length,textures,0);
        glDeleteProgram(program);
        eglMakeCurrent(display,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT);
        eglDestroySurface(display,window);eglDestroyContext(display,context);
        eglReleaseThread();eglTerminate(display);
    }
}
