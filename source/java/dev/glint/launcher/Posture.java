package dev.glint.launcher;

import android.app.Activity;
import android.content.Context;
import android.graphics.Rect;
import android.hardware.*;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import java.lang.reflect.Method;
import java.util.List;

/**
 * The device's physical shape: folds, hinges and how far they're open.
 *
 * Android reports folds through the OEM "window extensions" library (/system_ext/framework/androidx.window.extensions.jar),
 * the same library Jetpack WindowManager loads underneath. Glint has no AndroidX, so it reads that library directly:
 * the manifest declares it with {@code <uses-library android:required="false">} and this class calls it by reflection,
 * looking methods up on the public interfaces (the implementations are package-private). Anything missing or throwing
 * means "no fold information", exactly as Jetpack treats a vendor API level of 0.
 *
 * The hinge-angle sensor (Sensor.TYPE_HINGE_ANGLE) is separate and optional: many foldables don't expose a continuous
 * angle to apps, so posture never depends on it; it only refines motion where the hardware offers it.
 */
final class Posture {
  /** A fold or hinge crossing the window, in window pixels. */
  static final class Fold {
    final Rect bounds;final boolean hinge,halfOpen;
    Fold(Rect b,boolean hinge,boolean halfOpen){bounds=new Rect(b);this.hinge=hinge;this.halfOpen=halfOpen;}
    /** Content should not cross it: a physical hinge always, a flexible fold only while bent (Jetpack's isSeparating). */
    boolean separating(){return hinge||halfOpen;}
    /** The hinge runs top to bottom: pages sit to its left and right (book posture, side-by-side screens). */
    boolean vertical(){return bounds.height()>bounds.width();}
    /** It hides pixels (a dual-screen hinge has width); a flexible fold is a zero-width line. */
    boolean occluding(){return bounds.width()>0&&bounds.height()>0;}
    boolean tabletop(){return halfOpen&&!vertical();}
    boolean book(){return halfOpen&&vertical();}
    @Override public boolean equals(Object o){if(!(o instanceof Fold))return false;Fold f=(Fold)o;return f.bounds.equals(bounds)&&f.hinge==hinge&&f.halfOpen==halfOpen;}
    @Override public int hashCode(){return bounds.hashCode()*31+(hinge?2:0)+(halfOpen?1:0);}
    @Override public String toString(){return (hinge?"hinge":"fold")+bounds.toShortString()+(halfOpen?" half-open":" flat");}
  }
  interface Listener{void fold(Fold fold);default void angle(float degrees){}}

  private final Activity activity;private final Listener listener;private final Handler main=new Handler(Looper.getMainLooper());
  private Object component,consumer;private Method remove;private Class<?> wli,folding;
  private SensorManager sensors;private Sensor hingeSensor;private SensorEventListener hingeListener;
  Fold current;float angle=Float.NaN;int level;boolean available,hingeWanted;

  Posture(Activity a,Listener l){activity=a;listener=l;}

  /** Starts listening (onStart). The current layout arrives right after registration, on the main thread. */
  void start(){wantStarted=true;if(component==null&&!available&&!attaching)attach();}
  boolean attaching;
  boolean wantStarted;
  void stop(){
    wantStarted=false;
    stopHinge();
    if(component!=null&&consumer!=null&&remove!=null)try{remove.invoke(component,consumer);}catch(Throwable ignored){}
    component=null;consumer=null;remove=null;available=false;
  }

  private void attach(){
    try{
      ClassLoader cl=activity.getClassLoader();
      Class<?> provider=cl.loadClass("androidx.window.extensions.WindowExtensionsProvider");
      Class<?> ext=cl.loadClass("androidx.window.extensions.WindowExtensions");
      Class<?> wlc=cl.loadClass("androidx.window.extensions.layout.WindowLayoutComponent");
      wli=cl.loadClass("androidx.window.extensions.layout.WindowLayoutInfo");
      folding=cl.loadClass("androidx.window.extensions.layout.FoldingFeature");
      Object extensions=provider.getMethod("getWindowExtensions").invoke(null);
      if(extensions==null)return;
      level=(Integer)ext.getMethod("getVendorApiLevel").invoke(extensions);
      if(level<1)return;
      Object c=ext.getMethod("getWindowLayoutComponent").invoke(extensions);
      if(c==null)return;
      if(Build.VERSION.SDK_INT<=33){
        // Android 13's extension asks for fold data before its first device-state report would leave self-removing
        // callbacks that make its next notification throw. Creating the component above starts that report (posted to
        // this thread); registering on the following turn means it has already arrived.
        guardExtensionsRace();
        attaching=true;main.post(()->{attaching=false;if(activity.isDestroyed()||!wantStarted)return;register(cl,level,c,wlc);});
        return;
      }
      register(cl,level,c,wlc);
    }catch(Throwable t){
      // No extensions on this device (most phones and older Android): Glint uses window size alone.
      component=null;consumer=null;remove=null;available=false;
    }
  }
  private void register(ClassLoader cl,int level,Object c,Class<?> wlc){
    try{
      if(level>=2){
        // Level 2+: a Context-based listener with the library's own Consumer type (avoids desugaring on old devices).
        Class<?> core=cl.loadClass("androidx.window.extensions.core.util.function.Consumer");
        Object proxy=java.lang.reflect.Proxy.newProxyInstance(cl,new Class<?>[]{core},(p,m,args)->{
          if(m.getDeclaringClass()==Object.class){
            switch(m.getName()){case "equals":return p==args[0];case "hashCode":return System.identityHashCode(p);default:return "GlintPosture";}
          }
          if("accept".equals(m.getName())&&args!=null&&args.length==1){Object info=args[0];main.post(()->deliver(info));}
          return null;
        });
        wlc.getMethod("addWindowLayoutInfoListener",Context.class,core).invoke(c,activity,proxy);
        remove=wlc.getMethod("removeWindowLayoutInfoListener",core);consumer=proxy;
      }else{
        java.util.function.Consumer<Object> l=info->main.post(()->deliver(info));
        wlc.getMethod("addWindowLayoutInfoListener",Activity.class,java.util.function.Consumer.class).invoke(c,activity,l);
        remove=wlc.getMethod("removeWindowLayoutInfoListener",java.util.function.Consumer.class);consumer=l;
      }
      component=c;available=true;
    }catch(Throwable t){
      component=null;consumer=null;remove=null;available=false;
    }
  }

  // ---------------- Android 13 window-extensions race ----------------

  static boolean guarded;
  /**
   * Android 13's androidx.window.extensions (BaseDataProducer.notifyDataChanged) iterates its callbacks while a
   * one-shot callback removes itself, which can throw ConcurrentModificationException on the main thread during a
   * posture change and take Home down (Android then drops it as the default Home). Fixed in later Android versions.
   * This keeps the main thread running for that one exception, from that one method, on Android 13 and earlier only;
   * everything else still crashes exactly as before.
   */
  static void guardExtensionsRace(){
    if(guarded||Build.VERSION.SDK_INT>33)return;guarded=true;
    Thread mainThread=Looper.getMainLooper().getThread();
    Thread.UncaughtExceptionHandler previous=Thread.getDefaultUncaughtExceptionHandler();
    Thread.setDefaultUncaughtExceptionHandler((t,e)->{
      if(t!=mainThread||!extensionsRace(e)){if(previous!=null)previous.uncaughtException(t,e);return;}
      android.util.Log.w("GlintPosture","Contained Android 13 window-extensions race; Home keeps running",e);
      while(true){
        try{Looper.loop();return;}
        catch(Throwable again){
          if(!extensionsRace(again)){if(previous!=null)previous.uncaughtException(t,again);return;}
          android.util.Log.w("GlintPosture","Contained Android 13 window-extensions race again",again);
        }
      }
    });
  }
  static boolean extensionsRace(Throwable e){
    if(!(e instanceof java.util.ConcurrentModificationException))return false;
    StackTraceElement[] st=e.getStackTrace();
    for(int i=0;i<st.length&&i<6;i++)if("androidx.window.util.BaseDataProducer".equals(st[i].getClassName())&&"notifyDataChanged".equals(st[i].getMethodName()))return true;
    return false;
  }

  private void deliver(Object info){
    Fold next=null;
    try{
      Rect window=activity.getWindowManager().getCurrentWindowMetrics().getBounds();
      int w=window.width(),h=window.height();
      List<?> features=(List<?>)wli.getMethod("getDisplayFeatures").invoke(info);
      for(Object f:features){
        if(!folding.isInstance(f))continue;
        Rect b=(Rect)folding.getMethod("getBounds").invoke(f);
        int type=(Integer)folding.getMethod("getType").invoke(f),state=(Integer)folding.getMethod("getState").invoke(f);
        if(!valid(b,w,h)||(type!=1&&type!=2)||(state!=1&&state!=2))continue;
        next=new Fold(b,type==2,state==2);break;
      }
    }catch(Throwable t){next=null;}
    if(next==null?current==null:next.equals(current))return;
    current=next;
    if(current==null)stopHinge();else startHinge();
    listener.fold(current);
  }

  /** As Jetpack validates them: a real line or band, spanning the window across one axis, never the whole window. */
  static boolean valid(Rect b,int w,int h){
    if(b==null||b.width()==0&&b.height()==0)return false;
    if(b.left==0&&b.top==0&&b.right==w&&b.bottom==h)return false;
    boolean spansWidth=b.left==0&&b.right==w,spansHeight=b.top==0&&b.bottom==h;
    return spansWidth||spansHeight;
  }

  // ---------------- Hinge angle (only where the hardware offers it) ----------------

  /** Hinge angle only while Home is in front (onResume/onPause), and only while a fold is reported. */
  void hinge(boolean on){hingeWanted=on;if(on)startHinge();else stopHinge();}
  private void startHinge(){
    if(!hingeWanted||hingeListener!=null||current==null)return;
    if(sensors==null)sensors=activity.getSystemService(SensorManager.class);
    if(sensors==null)return;
    if(hingeSensor==null)hingeSensor=sensors.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE);
    if(hingeSensor==null)return;
    hingeListener=new SensorEventListener(){
      @Override public void onSensorChanged(SensorEvent e){if(e.values.length>0){angle=e.values[0];listener.angle(angle);}}
      @Override public void onAccuracyChanged(Sensor s,int a){}
    };
    // On-change sensor: it only reports when the hinge actually moves, so this costs nothing at rest.
    sensors.registerListener(hingeListener,hingeSensor,SensorManager.SENSOR_DELAY_UI,main);
  }
  private void stopHinge(){if(hingeListener!=null&&sensors!=null)sensors.unregisterListener(hingeListener);hingeListener=null;angle=Float.NaN;}
  boolean hasHingeSensor(){
    if(sensors==null)sensors=activity.getSystemService(SensorManager.class);
    return sensors!=null&&sensors.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE)!=null;
  }
}
