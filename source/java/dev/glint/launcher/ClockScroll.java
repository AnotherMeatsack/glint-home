package dev.glint.launcher;

import android.content.Context;
import android.view.*;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

/**
 * Clock's vertical scroller. One content column, moved only by translation. Flings decay at iPhone's rate
 * (0.998 per ms), both edges rubber-band (also when the content is shorter than the screen) and a fling that hits an
 * edge bounces with a spring that keeps its velocity.
 */
final class ClockScroll extends FrameLayout implements Choreographer.FrameCallback {
  interface Listener{void scrolled(float y);}
  final LinearLayout content;Listener listener;
  float pos,scroll;final Spring bounce;float flingV;long lastFrame;boolean flinging;
  final int slop;final float density;VelocityTracker vt;float downX,downY,lastY;boolean dragging,caught,ignore;
  int bottomPad;

  ClockScroll(Context c){
    super(c);setClipChildren(true);setOverScrollMode(OVER_SCROLL_NEVER);setMotionEventSplittingEnabled(false);
    slop=ViewConfiguration.get(c).getScaledTouchSlop();density=c.getResources().getDisplayMetrics().density;
    content=new LinearLayout(c);content.setOrientation(LinearLayout.VERTICAL);
    addView(content,new LayoutParams(-1,-2));
    bounce=new Spring(this,0,this::display,0.3f).tune(new float[]{0.5f,1f});
  }

  float max(){return Math.max(0,content.getHeight()-getHeight());}
  boolean atTop(){return scroll<=0.5f;}
  float rubber(float x){float d=Math.max(1,getHeight()*0.55f);return (1-1/(x*0.55f/d+1))*d;}
  float unrubber(float y){float d=Math.max(1,getHeight()*0.55f);float a=Math.min(y,d*0.999f);return (d/(1-a/d)-d)/0.55f;}
  void apply(){float m=max();scroll=pos<0?-rubber(-pos):pos>m?m+rubber(pos-m):pos;place();}
  void display(float s){float m=max();scroll=s;pos=s<0?-unrubber(-s):s>m?m+unrubber(s-m):s;place();}
  void place(){content.setTranslationY(-scroll);if(listener!=null)listener.scrolled(scroll);}

  @Override protected void onMeasure(int ws,int hs){
    int w=MeasureSpec.getSize(ws),h=MeasureSpec.getSize(hs);setMeasuredDimension(w,h);
    content.measure(MeasureSpec.makeMeasureSpec(w,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));
  }
  @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
    content.layout(0,0,r-l,content.getMeasuredHeight());
    if(!flinging&&!bounce.running&&!dragging){float m=max();if(pos>m){pos=m;}}
    apply();
  }

  void stopMotion(){if(flinging){flinging=false;Choreographer.getInstance().removeFrameCallback(this);hint(false);}bounce.stop();}
  void scrollToTop(){stopMotion();bounce.snapQuiet(scroll);bounce.tune(new float[]{0.5f,1f}).to(0);}
  void scrollTo(float y,boolean animate){stopMotion();y=Math.max(0,Math.min(max(),y));if(animate){bounce.snapQuiet(scroll);bounce.tune(new float[]{0.45f,1f}).to(y);}else{pos=y;apply();}}
  void hint(boolean on){if(android.os.Build.VERSION.SDK_INT<35)return;try{setRequestedFrameRate(on?120f:View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT);}catch(Throwable ignored){}}

  @Override public boolean onInterceptTouchEvent(MotionEvent e){
    switch(e.getActionMasked()){
      case MotionEvent.ACTION_DOWN:{
        downX=e.getX();downY=lastY=e.getY();dragging=false;ignore=false;if(vt!=null)vt.recycle();vt=VelocityTracker.obtain();vt.addMovement(e);
        caught=flinging||(bounce.running&&Math.abs(bounce.velocity)>200*density);
        stopMotion();if(bounce.value!=scroll)bounce.snapQuiet(scroll);
        if(caught){dragging=true;return true;}   // a touch that stops a fling never taps a row
        return false;
      }
      case MotionEvent.ACTION_MOVE:{
        if(vt!=null)vt.addMovement(e);if(ignore)return false;
        float dx=e.getX()-downX,dy=e.getY()-downY;
        if(Math.abs(dy)>slop&&Math.abs(dy)>Math.abs(dx)){dragging=true;lastY=e.getY();getParent().requestDisallowInterceptTouchEvent(true);return true;}
        if(Math.abs(dx)>slop&&Math.abs(dx)>Math.abs(dy))ignore=true;
        return false;
      }
      case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:if(!dragging&&(scroll<0||scroll>max()))settle(0);return false;
    }
    return false;
  }

  @Override public boolean onTouchEvent(MotionEvent e){
    if(vt==null)vt=VelocityTracker.obtain();int action=e.getActionMasked();
    if(action!=MotionEvent.ACTION_DOWN)vt.addMovement(e);
    switch(action){
      case MotionEvent.ACTION_DOWN:downX=e.getX();downY=lastY=e.getY();vt.clear();vt.addMovement(e);if(!caught){stopMotion();if(bounce.value!=scroll)bounce.snapQuiet(scroll);}return true;
      case MotionEvent.ACTION_MOVE:{
        if(!dragging){float dy=e.getY()-downY;if(Math.abs(dy)>slop){dragging=true;lastY=e.getY();getParent().requestDisallowInterceptTouchEvent(true);}else return true;}
        float dy=e.getY()-lastY;lastY=e.getY();drag(dy);return true;
      }
      case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:{
        vt.computeCurrentVelocity(1000,12000*density);float vy=action==MotionEvent.ACTION_CANCEL?0:vt.getYVelocity();
        boolean was=dragging;dragging=false;caught=false;settle(was?vy:0);return true;
      }
    }
    return true;
  }

  void drag(float dy){
    float d=-dy;float m=max();
    // Inside the rubber band the finger moves the unrubbered position, so resistance grows smoothly.
    pos+=d;apply();
  }

  void settle(float vy){
    float m=max();
    if(scroll<0){bounce.snapQuiet(scroll);bounce.tune(new float[]{0.42f,1f}).fling(0,-vy,null);return;}
    if(scroll>m){bounce.snapQuiet(scroll);bounce.tune(new float[]{0.42f,1f}).fling(m,-vy,null);return;}
    if(Math.abs(vy)<60*density)return;
    flingV=-vy;flinging=true;lastFrame=0;hint(true);Choreographer.getInstance().postFrameCallback(this);
  }
  @Override public void doFrame(long now){
    if(!flinging)return;
    if(lastFrame==0)lastFrame=now-8_333_333L;float dtMs=Math.min(48,(now-lastFrame)/1e6f);lastFrame=now;
    double k=Math.pow(0.998,dtMs);float delta=(float)(flingV/1000f*(1-k)/(1-0.998));float next=flingV*(float)k;
    float m=max();float target=pos+delta;
    if(target<0||target>m){
      float edge=target<0?0:m;flinging=false;hint(false);pos=edge;apply();
      bounce.snapQuiet(edge);bounce.tune(new float[]{0.42f,1f}).fling(edge,next,null);return;
    }
    pos=target;flingV=next;apply();
    if(Math.abs(flingV)<12*density){flinging=false;hint(false);return;}
    Choreographer.getInstance().postFrameCallback(this);
  }
  @Override protected void onDetachedFromWindow(){super.onDetachedFromWindow();stopMotion();}
  @Override public boolean canScrollVertically(int dir){return dir<0?scroll>0.5f:scroll<max()-0.5f;}
}
