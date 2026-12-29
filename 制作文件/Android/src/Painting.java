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
    private final int[] textures=new int[3];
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
        "uniform sampler2D depthMap, poster; uniform mat4 transform;"+
        "uniform vec2 tilt; uniform bool video;"+
        "void main(){float z=texture2D(depthMap,uv).r;"+
        "vec2 pos=uv+tilt*(z-.30)*vec2(.022,.008);"+
        "vec2 screen=(transform*vec4(pos.x,1.-pos.y,0.,1.)).xy;"+
        "vec3 col=video?texture2D(film,screen).rgb:texture2D(poster,pos).rgb;"+
        "gl_FragColor=vec4(col,1.);}";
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
        glGenTextures(3,textures,0);
        bitmap(app,R.drawable.depth,1);bitmap(app,R.drawable.still,2);
        setTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,textures[0],0);
        stream=new SurfaceTexture(textures[0]);
        stream.setDefaultBufferSize(1440,3168);
        output=new Surface(stream);
        glUniform1i(glGetUniformLocation(program,"film"),0);
        glUniform1i(glGetUniformLocation(program,"depthMap"),1);
        glUniform1i(glGetUniformLocation(program,"poster"),2);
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
    void draw(boolean update,boolean enabled,float x,float y) {
        if(update){
            stream.updateTexImage();
            stream.getTransformMatrix(matrix);
            ready=true;
        }
        float ratio=(w*3168f)/(h*1440f);
        float scale=enabled?.966f:1f;
        glUniform2f(uFit,scale*Math.min(1f,ratio),scale*Math.min(1f,1f/ratio));
        glUniform2f(uTilt,enabled?x:0f,enabled?y:0f);
        glUniform1i(uVideo,ready?1:0);
        glUniformMatrix4fv(uMatrix,1,false,matrix,0);
        glDrawArrays(GL_TRIANGLE_STRIP,0,4);
        if(!eglSwapBuffers(display,window))throw new IllegalStateException("Surface released");
    }
    void close() {
        stream.setOnFrameAvailableListener(null);
        output.release();stream.release();
        glDeleteTextures(3,textures,0);
        glDeleteProgram(program);
        eglMakeCurrent(display,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT);
        eglDestroySurface(display,window);eglDestroyContext(display,context);
        eglReleaseThread();eglTerminate(display);
    }
}
