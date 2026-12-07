package dev.glint.launcher;

import android.app.WallpaperInfo;
import android.app.WallpaperManager;
import android.content.ComponentName;
import android.content.Context;
import android.graphics.Canvas;
import android.os.Build;
import android.util.AttributeSet;
import android.view.View;
import java.util.TimeZone;

/**
 * The Daylight light drawn inside the launcher window, for when {@link GlintWallpaper} is not the active wallpaper.
 * Same renderer, tilt and exposure as the live wallpaper. Sensors and the minute tick run only while
 * {@link #setActive(boolean) active}, attached and visible.
 */
public class DaylightView extends View {
  private final DaylightRenderer renderer=new DaylightRenderer();
  private final DaylightRenderer.Motion motion;
  private SunLight.Light light;
  private boolean wanted,attached,fast;

  public DaylightView(Context c){this(c,null);}
  public DaylightView(Context c,AttributeSet a){
    super(c,a);
    setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    light=SunLight.at(System.currentTimeMillis(),TimeZone.getDefault());
    // Follows the process's shared driver, as Home's glass does: one tilt sensor, and the same light on both.
    motion=DaylightRenderer.Motion.follow(c,new DaylightRenderer.Motion.Host(){
      @Override public void frame(){invalidate();}
      @Override public void minute(){
        SunLight.Light l=SunLight.at(System.currentTimeMillis(),TimeZone.getDefault());
        boolean redraw=changed(light,l);light=l;if(redraw)invalidate();
      }
      @Override public void fast(boolean on){
        if(on==fast)return;fast=on;
        if(Build.VERSION.SDK_INT>=35)setRequestedFrameRate(on?120f:REQUESTED_FRAME_RATE_CATEGORY_DEFAULT);
      }
    },true);
  }

  /** True when the system's Home wallpaper is our live wallpaper; then this view is not needed. */
  public static boolean liveWallpaperActive(Context c){
    try{
      WallpaperInfo info=WallpaperManager.getInstance(c).getWallpaperInfo();
      return info!=null&&new ComponentName(c,GlintWallpaper.class).equals(info.getComponent());
    }catch(RuntimeException e){return false;}
  }

  /** Develop the exposure (~900 ms ease-out) after wake or unlock; a soft bloom if already lit. Honours Reduced Motion. */
  public void reveal(){motion.reveal();}

  /** Return to the undeveloped (dark) state, e.g. on screen off, so the next {@link #reveal()} develops from black. */
  public void conceal(){motion.conceal();}

  /** Home is in front. Sensors, the minute tick and the reveal ramp run only while active. */
  public void setActive(boolean active){wanted=active;sync();}

  /** Current light phase ("Golden hour", "Blue hour", …), recomputed each minute while active. */
  public String phase(){return light.phase;}

  private void sync(){
    boolean on=wanted&&attached&&getWindowVisibility()==VISIBLE;
    if(on){SunLight.Light l=SunLight.at(System.currentTimeMillis(),TimeZone.getDefault());if(changed(light,l)){light=l;invalidate();}}
    motion.setActive(on);
  }

  @Override protected void onAttachedToWindow(){super.onAttachedToWindow();attached=true;sync();}
  @Override protected void onDetachedFromWindow(){attached=false;sync();renderer.release();super.onDetachedFromWindow();}
  @Override protected void onWindowVisibilityChanged(int visibility){super.onWindowVisibilityChanged(visibility);sync();}

  @Override protected void onDraw(Canvas c){
    renderer.draw(c,getWidth(),getHeight(),light,motion.tiltX,motion.tiltY,motion.reveal,(System.currentTimeMillis()%86_400_000L)/60_000f);
  }

  private static boolean changed(SunLight.Light a,SunLight.Light b){
    return a==null||a.key!=b.key||a.fill!=b.fill||a.shadow!=b.shadow||a.accent!=b.accent||Math.abs(a.exposure-b.exposure)>1e-4f;
  }
}
