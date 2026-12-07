package dev.glint.launcher;

import android.content.Context;
import android.view.*;
import java.util.ArrayList;

/**
 * Smart Stack: widgets swiped up and down. Whole cards travel through one fixed rounded footprint;
 * progress follows the finger and settles without stretching or bouncing beyond the ends. Taps still work.
 * Sideways swipes are left to Home, which turns its pages.
 */
final class StackPager extends ViewGroup {
  static final float CORNER_DP=26;
  interface OnPage{void page(int index,float position);}
  interface OnHold{void hold(int index,View page);}
  OnHold holdListener;boolean held;
  final ArrayList<View> pages=new ArrayList<>();
  OnPage listener;int page;float offset;           // gesture offset in px; page i rests at i*stride()
  final Spring spring;
  float downX,downY,startOffset;boolean dragging;VelocityTracker velocity;int slop;
  int dragSelection;boolean crossedCard;
  final float gap;
  boolean contentTouch,touching;
  long lastTouch;
  boolean recentlyTouched(){return touching||android.os.SystemClock.uptimeMillis()-lastTouch<1200;}
  @Override public boolean dispatchTouchEvent(MotionEvent event){
    int action=event.getActionMasked();
    if(action==MotionEvent.ACTION_DOWN){touching=true;dragSelection=Math.round(offset/Math.max(1,stride()));crossedCard=false;}
    boolean handled=super.dispatchTouchEvent(event);
    if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
      touching=false;lastTouch=android.os.SystemClock.uptimeMillis();removeCallbacks(hold);
    }
    return handled;
  }
  static final float[] SETTLE={0.30f,1f};
  final Runnable hold=()->{if(dragging||pages.isEmpty())return;held=true;getParent().requestDisallowInterceptTouchEvent(true);Haptics.pick(this);if(holdListener!=null)holdListener.hold(page,pages.get(page));};

  StackPager(Context c){
    super(c);setClipChildren(true);setClipToPadding(false);
    setOutlineProvider(new ViewOutlineProvider(){@Override public void getOutline(View v,android.graphics.Outline o){
      // The glass cards' own corner (a round rect), so their lit rim isn't trimmed; squircle widget faces fit inside it.
      o.setRoundRect(0,0,v.getWidth(),v.getHeight(),Glint.dp(c,CORNER_DP));
    }});setClipToOutline(true);
    slop=ViewConfiguration.get(c).getScaledTouchSlop();
    gap=Glint.dp(c,6);   // the next card waits fully out of view until you swipe
    spring=new Spring(this,0,v->{offset=v;apply();},0.3f).tune(Spring.SNAPPY);
  }

  void addPage(View v){if(v.getParent() instanceof ViewGroup)((ViewGroup)v.getParent()).removeView(v);pages.add(v);addView(v);}
  void clearPages(){pages.clear();removeAllViews();}
  int count(){return pages.size();}
  float stride(){return getHeight()+gap;}

  @Override protected void onMeasure(int w,int h){
    int width=MeasureSpec.getSize(w),height=MeasureSpec.getSize(h);
    for(View p:pages)p.measure(MeasureSpec.makeMeasureSpec(width,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(height,MeasureSpec.EXACTLY));
    setMeasuredDimension(width,height);
  }
  @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
    int w=r-l,h=b-t;
    for(int i=0;i<pages.size();i++){pages.get(i).layout(0,0,w,h);if(changed&&i==page)invalidateContent(pages.get(i));}
    // Every card stays inside the stack's frame, including while changing pages.
    setClipBounds(new android.graphics.Rect(0,0,w,h));
    if(!spring.running&&!dragging){offset=page*stride();spring.snap(offset);}
    apply();
  }

  static void invalidateContent(View view){view.invalidate();if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++)invalidateContent(group.getChildAt(i));}}

  /** Pages are positioned with translation so neighbours can carry depth without relayout. */
  boolean slide=true;
  void apply(){
    float s=stride();if(s<=0)return;
    float pos=Math.max(0,Math.min(Math.max(0,pages.size()-1),offset/s));
    for(int i=0;i<pages.size();i++){
      View p=pages.get(i);
      float d=i-pos;
      float a=Math.min(1,Math.abs(d));
      p.setTranslationY(slide?d*s:0);
      p.setAlpha(slide?1:1-a);
      p.setVisibility(a<1?VISIBLE:INVISIBLE);

    }
    if(listener!=null)listener.page(page,pos);
  }

  void go(int index,boolean animate){
    index=Math.max(0,Math.min(pages.size()-1,index));
    boolean changed=index!=page;page=index;
    float target=index*stride();
    slide=StudioMotion.enabled(getContext());
    if(animate&&getWidth()>0){spring.velocity=0;spring.tune(SETTLE).to(target);}else{spring.snap(target);}
    // Only a finger turning the stack (or its dots) ticks; turns made for you (unlock, a new message, Home) are silent.
    if(changed&&animate&&touching)Haptics.tick(this);
    if(listener!=null)listener.page(page,offset/Math.max(1,stride()));
  }

  @Override public boolean onInterceptTouchEvent(MotionEvent e){
    switch(e.getActionMasked()){
      case MotionEvent.ACTION_DOWN:
        slide=StudioMotion.enabled(getContext());downX=e.getX();downY=e.getY();startOffset=offset;dragging=false;held=false;
        removeCallbacks(hold);postDelayed(hold,ViewConfiguration.getLongPressTimeout()+120);
        if(velocity!=null)velocity.recycle();velocity=VelocityTracker.obtain();velocity.addMovement(e);
        contentTouch=page>=0&&page<pages.size()&&scrollAreaAt(pages.get(page),downX,downY);
        if(contentTouch){
          if(spring.running)spring.snapQuiet(page*stride());
          return false;
        }
        // Catch a page that is still settling, exactly where it is.
        if(spring.running){spring.stop();startOffset=offset;dragging=true;getParent().requestDisallowInterceptTouchEvent(true);return true;}
        return false;
      case MotionEvent.ACTION_MOVE:
        if(velocity!=null)velocity.addMovement(e);
        float dx=e.getX()-downX,dy=e.getY()-downY;
        if(held)return true;
        if(Math.hypot(dx,dy)>slop)removeCallbacks(hold);
        if(contentTouch)return false;
        if(Math.abs(dy)>slop&&Math.abs(dy)>Math.abs(dx)*1.15f){dragging=true;startOffset=offset;getParent().requestDisallowInterceptTouchEvent(true);return true;}
        return false;
      default:removeCallbacks(hold);return dragging||held;
    }
  }

  @Override public boolean onTouchEvent(MotionEvent e){
    if(velocity==null)velocity=VelocityTracker.obtain();
    velocity.addMovement(e);
    int act=e.getActionMasked();
    if(act==MotionEvent.ACTION_UP||act==MotionEvent.ACTION_CANCEL||(act==MotionEvent.ACTION_MOVE&&!dragging&&Math.hypot(e.getX()-downX,e.getY()-downY)>slop))removeCallbacks(hold);
    if(held){if(e.getActionMasked()==MotionEvent.ACTION_UP||e.getActionMasked()==MotionEvent.ACTION_CANCEL){held=false;removeCallbacks(hold);}return true;}
    if(contentTouch)return true;
    switch(e.getActionMasked()){
      case MotionEvent.ACTION_DOWN:downY=e.getY();startOffset=offset;return true;
      case MotionEvent.ACTION_MOVE:{
        if(!dragging){if(Math.abs(e.getY()-downY)<slop||Math.abs(e.getY()-downY)<=Math.abs(e.getX()-downX))return true;dragging=true;startOffset=offset;getParent().requestDisallowInterceptTouchEvent(true);}
        dragBy(e.getY()-downY);
        return true;
      }
      case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:{
        float v=0;
        if(velocity!=null){velocity.computeCurrentVelocity(1000);v=velocity.getYVelocity();velocity.recycle();velocity=null;}
        if(!dragging)return true;
        finishDrag(v,e.getActionMasked()==MotionEvent.ACTION_CANCEL);
        return true;
      }
    }
    return true;
  }

  void dragBy(float dy){
    offset=Glint.clamp(startOffset-dy,0,Math.max(0,count()-1)*stride());
    float pos=offset/stride();
    int nearest=Math.round(pos);
    if(nearest!=dragSelection&&Math.abs(pos-dragSelection)>.54f){
      dragSelection=nearest;crossedCard=true;Haptics.tick(this);
    }
    apply();
  }

  void finishDrag(float velocityY,boolean cancel){
    int from=page;
    float s=stride(),travel=(offset-startOffset)/s;
    int target=dragSelection;
    // Before crossing a detent, a short deliberate flick can still advance once.
    if(!crossedCard&&Math.abs(travel)>.15f&&-velocityY*travel>0&&Math.abs(velocityY)>s*1.5f)
      target=Math.max(0,Math.min(count()-1,target+(travel>0?1:-1)));
    page=cancel?from:target;
    dragging=false;spring.snapQuiet(offset);
    float remaining=page*s-offset;
    float speed=Glint.clamp(-velocityY,Math.min(0,remaining*12),Math.max(0,remaining*12));
    spring.tune(Spring.PAGE_SETTLE).fling(page*s,speed,null);
    if(!cancel&&page!=dragSelection)Haptics.tick(this);
  }

  /**
   * A card that scrolls its own content (or catches its own fling) takes the touch away from the stack; from then on
   * the stack no longer sees the finger move, so its press-and-hold must be cancelled here or it would fire mid-scroll.
   */
  @Override public void requestDisallowInterceptTouchEvent(boolean disallow){
    if(disallow&&!held)removeCallbacks(hold);
    super.requestDisallowInterceptTouchEvent(disallow);
  }

  /** Bind a touch to the list under its starting point, including at either end. */
  static boolean scrollAreaAt(View v,float x,float y){
    if(v.canScrollVertically(1)||v.canScrollVertically(-1))return true;
    if(!(v instanceof ViewGroup))return false;
    ViewGroup g=(ViewGroup)v;
    for(int i=g.getChildCount()-1;i>=0;i--){
      View c=g.getChildAt(i);if(c.getVisibility()!=VISIBLE)continue;
      float cx=x+g.getScrollX()-c.getX(),cy=y+g.getScrollY()-c.getY();
      if(cx<0||cy<0||cx>c.getWidth()||cy>c.getHeight())continue;
      if(scrollAreaAt(c,cx,cy))return true;
    }
    return false;
  }

}
