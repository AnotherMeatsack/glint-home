package dev.glint.launcher;

import android.view.*;

/**
 * Base for Calendar's canvas-drawn, vertically scrolling views (Year, Month, List): iPhone scroll physics through
 * {@link CalScroll}, taps (a touch that stops a fling is never a tap), long presses, and the area hidden under the
 * translucent bars (padTop/padBottom) that content scrolls beneath.
 */
abstract class CalCanvas extends View {
  final CalAppActivity a;final CalScroll sy;final float d;final int slop;
  float padTop,padBottom;VelocityTracker vt;float downX,downY,lastY;boolean dragging,caught,longFired,cancelled;
  final Runnable longPress=()->{if(!dragging&&!caught){longFired=true;onLongPress(downX,downY);}};
  final Runnable pressNow=()->{if(!dragging&&!caught)pressAt(downX,downY,true);};

  CalCanvas(CalAppActivity a){
    super(a);this.a=a;d=a.getResources().getDisplayMetrics().density;slop=ViewConfiguration.get(a).getScaledTouchSlop();
    sy=new CalScroll(this,v->{invalidate();scrolled();});setOverScrollMode(OVER_SCROLL_NEVER);setFocusable(false);
  }
  int dp(float v){return Math.round(v*d);}
  /** Height of the scrolling content. */
  abstract float contentHeight();
  void scrolled(){a.chromeInvalidate();}
  void onTap(float x,float y){}
  void onLongPress(float x,float y){}
  void insets(float top,float bottom){padTop=top;padBottom=bottom;updateBounds();invalidate();}
  float viewport(){return Math.max(1,getHeight()-padTop-padBottom);}
  void updateBounds(){sy.dim=getHeight();sy.bounds(0,Math.max(0,contentHeight()-viewport()));}
  /** Screen y of a content y. */
  float screen(float contentY){return contentY-sy.shown+padTop;}
  @Override protected void onSizeChanged(int w,int h,int ow,int oh){super.onSizeChanged(w,h,ow,oh);measureContent(w,h);updateBounds();}
  void measureContent(int w,int h){}

  @Override public boolean onTouchEvent(MotionEvent e){
    if(vt==null)vt=VelocityTracker.obtain();
    switch(e.getActionMasked()){
      case MotionEvent.ACTION_DOWN:
        vt.clear();vt.addMovement(e);downX=e.getX();downY=lastY=e.getY();dragging=false;longFired=false;cancelled=false;caught=sy.down();
        removeCallbacks(longPress);removeCallbacks(pressNow);if(!caught){postDelayed(longPress,420);postDelayed(pressNow,70);}return true;
      case MotionEvent.ACTION_MOVE:{
        vt.addMovement(e);if(longFired){longDrag(e.getX(),e.getY());return true;}
        float dy=e.getY()-downY,dx=e.getX()-downX;
        if(!dragging&&(Math.abs(dy)>slop||Math.abs(dx)>slop*1.5f)){removeCallbacks(longPress);removeCallbacks(pressNow);pressAt(0,0,false);if(Math.abs(dy)>slop&&Math.abs(dy)>=Math.abs(dx)*0.8f){dragging=true;lastY=e.getY();}}
        if(dragging){sy.drag(-(e.getY()-lastY));lastY=e.getY();}
        return true;
      }
      case MotionEvent.ACTION_UP:{
        vt.addMovement(e);removeCallbacks(longPress);removeCallbacks(pressNow);
        if(!dragging&&!caught&&!longFired&&Math.abs(e.getX()-downX)<slop*1.5f&&Math.abs(e.getY()-downY)<slop*1.5f){pressAt(e.getX(),e.getY(),true);postDelayed(()->pressAt(0,0,false),90);}else pressAt(0,0,false);
        if(longFired){longEnd(e.getX(),e.getY(),false);sy.release(0);return true;}
        if(dragging){vt.computeCurrentVelocity(1000,14000*d);sy.release(-vt.getYVelocity());}
        else{sy.release(0);if(!caught&&Math.abs(e.getX()-downX)<slop*1.5f&&Math.abs(e.getY()-downY)<slop*1.5f)onTap(e.getX(),e.getY());}
        dragging=false;return true;
      }
      case MotionEvent.ACTION_CANCEL:removeCallbacks(longPress);removeCallbacks(pressNow);pressAt(0,0,false);if(longFired)longEnd(e.getX(),e.getY(),true);dragging=false;cancelled=true;sy.release(0);return true;
    }
    return true;
  }
  /** Highlight feedback under a finger (on=false clears it). */
  void pressAt(float x,float y,boolean on){}
  void longDrag(float x,float y){}
  void longEnd(float x,float y,boolean cancel){}
  @Override protected void onDetachedFromWindow(){super.onDetachedFromWindow();sy.stop();}
}
