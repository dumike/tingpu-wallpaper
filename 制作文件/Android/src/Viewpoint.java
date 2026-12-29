package art.inkfalls.tingpu;

/** Device-relative rotation, with a slowly following neutral pose. */
final class Viewpoint {
    final float[] pose=new float[4];   // w, x, y, z
    private final float[] base=new float[4];
    private boolean valid,rotationVector;
    private int rotation;
    private long last;
    float x,y,strength=1f,page,dragX,dragY;
    boolean dragging;

    void reset(int screenRotation) {
        valid=false;
        rotation=screenRotation;
    }
    void accept(boolean vector) {
        rotationVector=vector;
        if (!valid) {
            System.arraycopy(pose,0,base,0,4);
            valid=true;
        }
        // q and -q represent the same orientation. Follow the shorter arc.
        if(vector && base[0]*pose[0]+base[1]*pose[1]+base[2]*pose[2]+base[3]*pose[3]<0)
            for(int i=0;i<4;i++)pose[i]=-pose[i];
    }
    private static float limit(float v){return Math.max(-1f,Math.min(1f,v));}
    private static float dead(float v){return Math.copySign(Math.max(0f,Math.abs(v)-.015f),v);}

    boolean advance(long now) {
        float dt=last==0 ? .016f : Math.max(0f, Math.min(.15f,(now-last)*1.e-9f));
        last=now;
        float yaw=0,roll=0,pitch=0;
        if(valid) {
            if(rotationVector) {
                // Vector part of conjugate(base)*pose in the phone's axes.
                // This remains well-defined with the phone held upright.
                float w=base[0],i=base[1],j=base[2],k=base[3];
                float a=pose[0],b=pose[1],c=pose[2],d=pose[3];
                pitch=(w*b-i*a-j*d+k*c)*8.6f;
                yaw=(w*c-j*a-k*b+i*d)*8.6f;
                roll=(w*d-k*a-i*c+j*b)*7.4f;
            } else {
                yaw=(pose[1]-base[1])*.42f;
                pitch=(base[3]-pose[3])*.42f;
            }
            float follow=1f-(float)Math.exp(-dt/3.4f);
            float norm=0;
            for(int n=0;n<4;n++) {
                base[n]+=follow*(pose[n]-base[n]);
                norm+=base[n]*base[n];
            }
            if(rotationVector) {
                float inv=1f/(float)Math.sqrt(norm);
                for(int n=0;n<4;n++)base[n]*=inv;
            }
        }
        float h=yaw,v=-pitch;
        switch(rotation) {
            case 1: h=-pitch; v=-yaw; break;
            case 2: h=-yaw; v=pitch; break;
            case 3: h=pitch; v=yaw; break;
        }
        // Keep the full sensor range on every page, with no clipped dead zone.
        float turn=limit(dead(h+roll));
        float tx=strength*(dragging ? limit(dragX) : turn+page*(1f-Math.abs(turn)));
        float ty=strength*limit(dragging ? dragY : dead(v));
        float f=1f-(float)Math.exp(-dt/(dragging?.042f:.078f));
        x+=(tx-x)*f;
        y+=(ty-y)*f;
        return Math.abs(tx-x)+Math.abs(ty-y)>.001f ||
               (!dragging && strength>0 && Math.abs(dead(h+roll))+Math.abs(dead(v))>.001f);
    }
}
