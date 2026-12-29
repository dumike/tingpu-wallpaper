package art.inkfalls.tingpu;

import android.app.Activity;
import android.app.WallpaperManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.*;
import android.widget.*;

public final class Gallery extends Activity implements SurfaceHolder.Callback {
    private Scene scene;
    private SurfaceView film;
    private boolean ready, active;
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
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Window w=getWindow();
        if (Build.VERSION.SDK_INT>=30) w.setDecorFitsSystemWindows(false);
        else w.getDecorView().setSystemUiVisibility(1792 | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        if (Build.VERSION.SDK_INT>=29) w.setNavigationBarContrastEnforced(false);
        FrameLayout root=new FrameLayout(this);
        film=new SurfaceView(this);
        film.getHolder().addCallback(this);
        root.addView(film,box(-1,-1,Gravity.CENTER));
        FrameLayout ui=new FrameLayout(this);
        root.addView(ui,box(-1,-1,Gravity.CENTER));
        ui.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{0x12ffffff,0x00000000,0x00000000,0x00000000,0x00000000,0x00000000,0x3a070a0c,0xf5080e12}));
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
        LinearLayout panel=new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        LinearLayout row=new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView text=new TextView(this);
        text.setText("倾斜手机，感受远近层次");
        text.setTextColor(0xfff5f3ee);
        text.setTextSize(15);
        row.addView(text,new LinearLayout.LayoutParams(0,-2,1));
        Switch tilt=new Switch(this);
        tilt.setContentDescription("倾斜视差");
        SharedPreferences pref=getSharedPreferences("art",MODE_PRIVATE);
        tilt.setChecked(pref.getBoolean("tilt",true));
        tilt.setOnCheckedChangeListener((v,enable)->pref.edit().putBoolean("tilt",enable).apply());
        row.addView(tilt,new LinearLayout.LayoutParams(-2,dp(47)));
        row.setOnClickListener(v->tilt.toggle());
        panel.addView(row);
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
    }
    private void refresh() {
        if(active && ready){
            if(scene==null)scene=new Scene(this,film.getHolder().getSurface());
        }else if(scene!=null){scene.close();scene=null;}
    }
    @Override public void onResume(){super.onResume();active=true;refresh();}
    @Override public void onPause(){active=false;refresh();super.onPause();}
    public void surfaceCreated(SurfaceHolder h){ready=true;refresh();}
    public void surfaceChanged(SurfaceHolder h,int f,int w,int y){if(scene!=null)scene.resize();}
    public void surfaceDestroyed(SurfaceHolder h){ready=false;refresh();}
}
