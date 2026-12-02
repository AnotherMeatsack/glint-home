package dev.glint.launcher;

import android.view.Choreographer;
import android.view.View;
import java.util.HashMap;

/**
 * Interruptible damped springs driven by the display clock.
 * Retargeting keeps the current value and velocity, so motion never jumps when a finger interrupts it.
 */
final class Spring implements Choreographer.FrameCallback {
  interface Setter{void set(float value);}
  interface End{void done();}

  /** Response in seconds (time to settle the main motion) and damping fraction (1 = no overshoot). */
  static final float[] PAGE_SETTLE={0.44f,1f};
  static final float[] STANDARD={0.38f,0.86f}, SNAPPY={0.26f,0.92f}, EXPRESSIVE={0.46f,0.72f}, GENTLE={0.6f,1f}, PRESS={0.16f,1f}, RELEASE={0.34f,0.62f};

  float value,velocity,target;float stiffness,damping;
  final Setter setter;End end;boolean running;long last;View frameHost;
  final float epsilon;

  Spring(View host,float start,Setter setter,float epsilon){this.frameHost=host;this.value=start;this.target=start;this.setter=setter;this.epsilon=epsilon;tune(STANDARD);}

  Spring tune(float[] preset){
    double response=Math.max(0.05,preset[0]);
    stiffness=(float)Math.pow(2*Math.PI/response,2);
    damping=(float)(4*Math.PI*preset[1]/response);
    return this;
  }

  /** Animate to a new target. Keeps momentum. */
  Spring to(float t){return to(t,null);}
  Spring to(float t,End onEnd){
    target=t;end=onEnd;
    if(frameHost!=null&&!StudioMotion.enabled(frameHost.getContext())){snap(t);return this;}
    if(!running){running=true;last=0;hint(true);Choreographer.getInstance().postFrameCallback(this);}
    return this;
  }
  Spring fling(float t,float initialVelocity,End onEnd){velocity=initialVelocity;return to(t,onEnd);}

  void snap(float t){
    target=t;value=t;velocity=0;
    if(running){running=false;Choreographer.getInstance().removeFrameCallback(this);hint(false);}
    setter.set(t);
    if(end!=null){End e=end;end=null;e.done();}
  }

  /** Follow a finger: set the value directly without animating. */
  void snapQuiet(float v){stop();value=v;target=v;velocity=0;setter.set(v);}

  void stop(){if(running){running=false;Choreographer.getInstance().removeFrameCallback(this);hint(false);}}

  @Override public void doFrame(long now){
    if(!running)return;
    if(last==0)last=now-8_333_333L;
    double dt=Math.min(0.064,(now-last)/1e9);last=now;
    // Semi-implicit Euler in 1 ms substeps: stable for stiff UI springs and cheap.
    int steps=Math.max(1,(int)Math.ceil(dt/0.001));double h=dt/steps;
    double x=value,v=velocity;
    for(int i=0;i<steps;i++){double a=-stiffness*(x-target)-damping*v;v+=a*h;x+=v*h;}
    value=(float)x;velocity=(float)v;
    if(Math.abs(value-target)<epsilon&&Math.abs(velocity)<epsilon*12){
      value=target;velocity=0;running=false;hint(false);setter.set(value);
      if(end!=null){End e=end;end=null;e.done();}
      return;
    }
    setter.set(value);
    Choreographer.getInstance().postFrameCallback(this);
  }

  /** Ask for the panel's top refresh rate only while something moves. */
  private void hint(boolean on){
    if(frameHost==null||android.os.Build.VERSION.SDK_INT<35)return;
    try{frameHost.setRequestedFrameRate(on?120f:View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT);}catch(Throwable ignored){}
  }

  // ---- View helpers: one spring per view/property, retargeted in place ----

  static final String SCALE="scale",X="x",Y="y",ALPHA="alpha",ROT="rot";

  @SuppressWarnings("unchecked")
  static Spring on(View v,String prop){
    Object tag=v.getTag(R.id.rose_springs);
    HashMap<String,Spring> map;
    if(tag instanceof HashMap)map=(HashMap<String,Spring>)tag;else{map=new HashMap<>();v.setTag(R.id.rose_springs,map);}
    Spring s=map.get(prop);
    if(s!=null&&!s.running){s.value=current(v,prop);s.velocity=0;}
    if(s==null){
      Setter set;float start;float eps;
      switch(prop){
        case SCALE:start=v.getScaleX();eps=0.0008f;set=val->{v.setScaleX(val);v.setScaleY(val);};break;
        case X:start=v.getTranslationX();eps=0.25f;set=v::setTranslationX;break;
        case Y:start=v.getTranslationY();eps=0.25f;set=v::setTranslationY;break;
        case ALPHA:start=v.getAlpha();eps=0.002f;set=val->v.setAlpha(Math.max(0,Math.min(1,val)));break;
        default:start=v.getRotation();eps=0.02f;set=v::setRotation;break;
      }
      s=new Spring(v,start,set,eps);map.put(prop,s);
    }
    return s;
  }

  static float current(View v,String prop){switch(prop){case SCALE:return v.getScaleX();case X:return v.getTranslationX();case Y:return v.getTranslationY();case ALPHA:return v.getAlpha();default:return v.getRotation();}}

  static void to(View v,String prop,float target,float[] preset){on(v,prop).tune(preset).to(target);}
}
