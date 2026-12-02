package dev.glint.launcher;

import android.view.Choreographer;
import android.view.View;

/**
 * One axis of iPhone scrolling for the canvas-drawn calendar views: the finger moves content 1:1, past an edge it
 * rubber-bands (also when the content is shorter than the view), a fling decelerates at UIScrollView's normal rate
 * (0.998 per ms) and, if it reaches an edge, carries on past it and springs back. With a page size it settles on pages
 * instead (UIScrollView's paging), choosing the next page from the release velocity.
 * Positions grow toward the end of the content; `shown` is what is drawn (rubber-banded), `pos` the unbanded value.
 */
final class CalScroll implements Choreographer.FrameCallback {
  interface Out{void at(float shown);}
  interface Settled{void settled();}
  final View host;final Out out;final float density;
  float min,max,dim=1,page;float pos,shown;
  final Spring spring;boolean flinging;float fv;long last;Settled settled;

  CalScroll(View host,Out out){
    this.host=host;this.out=out;density=host.getResources().getDisplayMetrics().density;
    spring=new Spring(host,0,v->{shown=v;pos=unshow(v);out.at(v);},0.25f);
  }
  void bounds(float lo,float hi){min=lo;max=Math.max(lo,hi);if(!moving()){float p=pos;if(p<min)p=min;if(p>max)p=max;if(p!=pos){pos=p;shown=p;out.at(p);}}}
  float show(float p){return p<min?min-rub(min-p):p>max?max+rub(p-max):p;}
  float unshow(float s){return s<min?min-unrub(min-s):s>max?max+unrub(s-max):s;}
  float rub(float x){if(page<=0)return ScrollCushion.rubber(x,dim,density);float d=Math.max(1,dim*0.55f);return (1-1/(x*0.55f/d+1))*d;}
  float unrub(float y){if(page<=0)return ScrollCushion.unravel(y,dim,density);float d=Math.max(1,dim*0.55f);float a=Math.min(y,d*0.999f);return (d/(1-a/d)-d)/0.55f;}

  boolean moving(){return flinging||spring.running;}
  /** Jumps without animation. */
  void set(float p){stop();pos=p;shown=show(p);spring.value=shown;spring.velocity=0;out.at(shown);}
  void stop(){if(flinging){flinging=false;Choreographer.getInstance().removeFrameCallback(this);hint(false);}spring.stop();spring.value=shown;spring.velocity=0;}
  /** A finger landed: catch whatever is moving. Returns true if something was moving (so the touch is not a tap). */
  boolean down(){boolean was=moving()&&(flinging?Math.abs(fv)>80*density:Math.abs(spring.velocity)>120*density);stop();return was;}
  /** The finger moved the content by d (positive toward the end). */
  void drag(float d){pos+=d;if(!StudioMotion.enabled(host.getContext()))pos=Math.max(min,Math.min(max,pos));shown=show(pos);out.at(shown);}
  /** The finger lifted with velocity v (content units per second, positive toward the end). */
  void release(float v){
    if(page>0){
      float p=pos/page;int at=Math.round(p);float thr=300*density;
      if(v>thr)at=(int)Math.floor(p+0.02f)+1;else if(v<-thr)at=(int)Math.ceil(p-0.02f)-1;
      float target=Math.max(min,Math.min(max,at*page));
      spring.value=shown;spring.velocity=v;spring.tune(new float[]{0.42f,1f}).to(target,this::done);return;
    }
    if(pos<min||pos>max){
      float edge=pos<min?min:max;
      spring.value=shown;spring.velocity=ScrollCushion.releaseVelocity(v,shown-edge,dim,density);
      spring.tune(ScrollCushion.RETURN).to(edge,this::done);return;
    }
    if(Math.abs(v)<40*density){done();return;}
    fv=v;flinging=true;last=0;hint(true);Choreographer.getInstance().postFrameCallback(this);
  }
  /** Content above changed height: move everything (including a fling or bounce in flight) so nothing appears to jump. */
  void shift(float delta){if(delta==0)return;pos+=delta;shown+=delta;if(spring.running){spring.value+=delta;spring.target+=delta;}out.at(shown);}
  /** Animated scroll, like setContentOffset(animated:). */
  void to(float target){stop();target=Math.max(min,Math.min(max,target));spring.value=shown;spring.velocity=0;spring.tune(new float[]{0.55f,1f}).to(target,this::done);}
  void to(float target,float[] tune){stop();spring.value=shown;spring.velocity=0;spring.tune(tune).to(target,this::done);}
  void done(){if(settled!=null)settled.settled();}

  @Override public void doFrame(long now){
    if(!flinging)return;
    if(last==0)last=now-8_333_333L;float dt=Math.min(48,(now-last)/1e6f);last=now;
    double k=Math.pow(0.998,dt);float delta=(float)(fv/1000f*(1-k)/(1-0.998));fv*=(float)k;
    float next=pos+delta;
    if(next<min||next>max){
      // Hit an edge mid-fling: carry the momentum past it and spring back, as iPhone does.
      float edge=next<min?min:max;flinging=false;hint(false);pos=edge;shown=edge;out.at(edge);
      spring.value=edge;spring.velocity=ScrollCushion.velocity(fv,density);spring.tune(ScrollCushion.RETURN).to(edge,this::done);return;
    }
    pos=next;shown=next;out.at(next);
    if(Math.abs(fv)<8*density){flinging=false;hint(false);done();return;}
    Choreographer.getInstance().postFrameCallback(this);
  }
  void hint(boolean on){if(android.os.Build.VERSION.SDK_INT<35)return;try{host.setRequestedFrameRate(on?120f:View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT);}catch(Throwable ignored){}}
}
