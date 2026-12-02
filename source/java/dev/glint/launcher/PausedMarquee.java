package dev.glint.launcher;

import android.content.Context;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.*;
import android.widget.TextView;

/** Readable reveal: pause at the start, read forward, pause at the end, return, pause again. */
final class PausedMarquee extends TextView {
  long began;boolean initialized;float overflow;
  PausedMarquee(Context c){super(c);setSingleLine(true);setEllipsize(null);setHorizontalScrollBarEnabled(false);setHorizontalFadingEdgeEnabled(true);setFadingEdgeLength(Glint.dp(c,8));initialized=true;}
  static float readMs(float distance,float density){return Math.max(900,distance/Math.max(1,30*density)*1000);}
  static float position(long elapsed,float distance,float density){
    if(distance<=0)return 0;float read=readMs(distance,density),cycle=2400+read+1800+1000;float t=elapsed%cycle;
    if(t<2400)return 0;t-=2400;if(t<read)return distance*t/read;t-=read;if(t<1800)return distance;t-=1800;float q=Math.max(0,Math.min(1,t/1000));return distance*(1-q*q*(3-2*q));
  }
  @Override public void setText(CharSequence text,BufferType type){if(initialized&&TextUtils.equals(getText(),text))return;super.setText(text,type);if(initialized)restart();}
  void restart(){began=SystemClock.uptimeMillis();scrollTo(0,0);removeCallbacks(tick);if(isAttachedToWindow())post(tick);}
  final Runnable tick=new Runnable(){public void run(){
    if(!isAttachedToWindow()||!isShown()||!hasWindowFocus()){scrollTo(0,0);return;}
    if(!StudioMotion.enabled(getContext())){setEllipsize(TextUtils.TruncateAt.END);scrollTo(0,0);postDelayed(this,1000);return;}
    if(getContext() instanceof HomeActivity){HomeActivity h=(HomeActivity)getContext();if(!h.resumed||!h.open.isEmpty()||h.stack.dragging){began=SystemClock.uptimeMillis();scrollTo(0,0);postDelayed(this,300);return;}}
    if(getEllipsize()!=null)setEllipsize(null);
    android.text.Layout layout=getLayout();overflow=layout==null?0:Math.max(0,layout.getLineWidth(0)-(getWidth()-getCompoundPaddingLeft()-getCompoundPaddingRight()));
    if(overflow<1){scrollTo(0,0);return;}
    long elapsed=SystemClock.uptimeMillis()-began;
    float density=getResources().getDisplayMetrics().density,read=readMs(overflow,density);
    scrollTo(Math.round(position(elapsed,overflow,density)),0);
    float phase=elapsed%(2400+read+1800+1000);
    long delay=30;
    if(phase<2400)delay=(long)Math.ceil(2400-phase);
    else if(phase>=2400+read&&phase<4200+read)delay=(long)Math.ceil(4200+read-phase);
    postOnAnimationDelayed(this,delay);
  }};
  @Override protected void onSizeChanged(int w,int h,int ow,int oh){super.onSizeChanged(w,h,ow,oh);if(initialized)restart();}
  @Override protected void onAttachedToWindow(){super.onAttachedToWindow();restart();}
  @Override protected void onDetachedFromWindow(){removeCallbacks(tick);scrollTo(0,0);super.onDetachedFromWindow();}
  @Override public void onWindowFocusChanged(boolean focus){super.onWindowFocusChanged(focus);if(focus&&initialized)restart();else removeCallbacks(tick);}
  @Override public void onVisibilityAggregated(boolean visible){super.onVisibilityAggregated(visible);if(initialized){if(visible)restart();else{removeCallbacks(tick);scrollTo(0,0);}}}
  @Override protected float getLeftFadingEdgeStrength(){return getEllipsize()==null&&getScrollX()>1?1:0;}
  @Override protected float getRightFadingEdgeStrength(){return getEllipsize()==null&&overflow-getScrollX()>1?1:0;}
  @Override public boolean onTouchEvent(MotionEvent e){if(e.getActionMasked()==MotionEvent.ACTION_DOWN){removeCallbacks(tick);scrollTo(0,0);}else if(e.getActionMasked()==MotionEvent.ACTION_UP||e.getActionMasked()==MotionEvent.ACTION_CANCEL)restart();return super.onTouchEvent(e);}
}
