package dev.glint.launcher;

import android.app.WallpaperColors;
import android.graphics.Canvas;
import android.os.Bundle;
import android.os.SystemClock;
import android.service.wallpaper.WallpaperService;
import android.view.Surface;
import android.view.SurfaceHolder;
import java.util.TimeZone;

/**
 * The Daylight live wallpaper. Owned by the launcher, so returning Home can never show a different image.
 * Draws only on visibility, reveal frames, tilt beyond a deadband and once a minute; asks for 120 Hz only while moving.
 * Commands: android.wallpaper.wakingup / keyguardgoingaway and dev.glint.launcher.action.REVEAL develop the exposure;
 * android.wallpaper.goingtosleep returns it to dark so the next wake develops again.
 */
public class GlintWallpaper extends WallpaperService {
  public static final String REVEAL="dev.glint.launcher.action.REVEAL";
  static final String WAKING_UP="android.wallpaper.wakingup",GOING_TO_SLEEP="android.wallpaper.goingtosleep",KEYGUARD_GOING_AWAY="android.wallpaper.keyguardgoingaway";

  @Override public Engine onCreateEngine(){return new Daylight();}

  final class Daylight extends Engine implements DaylightRenderer.Motion.Host {
    final DaylightRenderer renderer=new DaylightRenderer();
    DaylightRenderer.Motion motion;
    volatile SunLight.Light light;String phase;
    int width,height;boolean surface,fast;
    // When the last wake, unlock or launcher reveal arrived: Home showing within this window is that arrival.
    static final long WAKE_WINDOW_MS=3000,SLEEP_HIDE_MS=1000;long wokeAt=-WAKE_WINDOW_MS,hiddenAt=-SLEEP_HIDE_MS;
    boolean keyguardLocked(){
      try{android.app.KeyguardManager k=getSystemService(android.app.KeyguardManager.class);return k!=null&&k.isKeyguardLocked();}catch(RuntimeException e){return false;}
    }

    @Override public void onCreate(SurfaceHolder holder){
      super.onCreate(holder);
      setOffsetNotificationsEnabled(false);
      light=SunLight.at(System.currentTimeMillis(),TimeZone.getDefault());phase=light.phase;
      motion=new DaylightRenderer.Motion(GlintWallpaper.this,this);
    }

    @Override public void onSurfaceCreated(SurfaceHolder holder){super.onSurfaceCreated(holder);surface=true;}
    @Override public void onSurfaceChanged(SurfaceHolder holder,int format,int w,int h){
      super.onSurfaceChanged(holder,format,w,h);surface=true;width=w;height=h;fast=false;
      if(isVisible())motion.setActive(true);
      draw();
    }
    @Override public void onSurfaceRedrawNeeded(SurfaceHolder holder){super.onSurfaceRedrawNeeded(holder);draw();}
    @Override public void onSurfaceDestroyed(SurfaceHolder holder){
      motion.setActive(false);surface=false;fast=false;super.onSurfaceDestroyed(holder);
    }

    @Override public void onVisibilityChanged(boolean visible){
      super.onVisibilityChanged(visible);
      if(!visible)hiddenAt=SystemClock.uptimeMillis();
      if(visible){
        refreshLight(false);
        // Back from an app, not a wake or unlock: Home's light is already developed. Only a wake or unlock that is
        // still under way (or a lock screen in front) may develop it, so a return never starts from black.
        if(!keyguardLocked()&&SystemClock.uptimeMillis()-wokeAt>WAKE_WINDOW_MS)motion.lit();
      }
      motion.setActive(visible&&surface);
      if(visible)draw();
    }

    @Override public Bundle onCommand(String action,int x,int y,int z,Bundle extras,boolean resultRequested){
      if(action!=null)switch(action){
        case WAKING_UP:case KEYGUARD_GOING_AWAY:case REVEAL:wokeAt=SystemClock.uptimeMillis();motion.reveal();break;
        // Concealed only if Home was showing as the screen went off (the screen turning off can hide the engine a moment
        // before this arrives). Asleep inside an app, the light stays lit: that app is what wakes, not this light.
        case GOING_TO_SLEEP:if(isVisible()||SystemClock.uptimeMillis()-hiddenAt<SLEEP_HIDE_MS)motion.conceal();break;
        case "dev.glint.launcher.action.PREFS":refreshLight(true);motion.setActive(isVisible());draw();break;
        default:break;
      }
      return super.onCommand(action,x,y,z,extras,resultRequested);
    }

    // The light does not scroll with Home pages.
    @Override public void onOffsetsChanged(float xOffset,float yOffset,float xStep,float yStep,int xPixels,int yPixels){}

    @Override public WallpaperColors onComputeColors(){
      SunLight.Light l=light;
      return l==null?super.onComputeColors():DaylightRenderer.colors(l);
    }

    @Override public void onDestroy(){
      motion.release();renderer.release();surface=false;
      super.onDestroy();
    }

    // Motion.Host
    @Override public void frame(){draw();}
    @Override public void minute(){refreshLight(true);}
    @Override public void fast(boolean on){
      if(on==fast||!surface)return;
      try{
        Surface s=getSurfaceHolder().getSurface();
        if(s==null||!s.isValid())return;
        s.setFrameRate(on?120f:0f,Surface.FRAME_RATE_COMPATIBILITY_DEFAULT);fast=on;
      }catch(RuntimeException ignored){}
    }

    void refreshLight(boolean redraw){
      SunLight.Light old=light,l=SunLight.at(System.currentTimeMillis(),TimeZone.getDefault());
      light=l;
      boolean changed=old==null||old.key!=l.key||old.fill!=l.fill||old.shadow!=l.shadow||old.accent!=l.accent||Math.abs(old.exposure-l.exposure)>1e-4f;
      if(redraw&&changed&&isVisible())draw();
      if(l.phase!=null&&!l.phase.equals(phase)){phase=l.phase;notifyColorsChanged();}
    }

    void draw(){
      if(!surface||width<=0||height<=0)return;
      SurfaceHolder holder=getSurfaceHolder();Canvas c=null;
      try{
        c=holder.lockHardwareCanvas();
        if(c!=null)renderer.draw(c,width,height,light,motion.tiltX,motion.tiltY,motion.reveal,(System.currentTimeMillis()%86_400_000L)/60_000f);
      }catch(RuntimeException e){
        android.util.Log.w("GlintWallpaper","draw failed",e);
      }finally{
        if(c!=null)try{holder.unlockCanvasAndPost(c);}catch(RuntimeException ignored){}
      }
    }
  }
}
