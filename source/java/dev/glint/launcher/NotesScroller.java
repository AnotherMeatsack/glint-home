package dev.glint.launcher;

import android.content.Context;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

/**
 * The vertical scroller behind every Notes and Reminders screen. One child, scrolled by the display clock:
 * flings decelerate at iPhone's rate (0.998 per ms), both ends rubber-band with iOS's curve (also when the content
 * is shorter than the screen), a fling that hits an edge bounces with the velocity it had, and a text caret that moves
 * is kept clear of the bars and the keyboard. Also hosts drag-to-reorder for rows in a LinearLayout.
 */
final class NotesScroller extends FrameLayout implements Choreographer.FrameCallback {
  interface Listener{void scrolled(float y);}
  interface Tap{void tap(float contentY);}
  View content;Listener listener;Tap emptyTap;
  float pos,shown;              // logical (unrubbered) and displayed offsets
  float extraBottom;            // keyboard height: more room to scroll, no relayout
  float obscuredTop,obscuredBottom;  // bars over the content, for keeping things visible
  final Spring bounce;final int slop;final float density;
  VelocityTracker vt;float downX,downY,lastY;int mode;static final int NONE=0,VERTICAL=1,IGNORE=2,CONSUMED=3;boolean caught;
  float flingV;long lastFrame;boolean flinging;

  NotesScroller(Context c){
    super(c);setClipChildren(true);setOverScrollMode(OVER_SCROLL_NEVER);setVerticalScrollBarEnabled(false);setMotionEventSplittingEnabled(false);
    slop=ViewConfiguration.get(c).getScaledTouchSlop();density=c.getResources().getDisplayMetrics().density;
    bounce=new Spring(this,0,this::display,0.3f).tune(new float[]{0.5f,1f});
    setFocusable(false);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
  }
  @Override public void addView(View child,int index,ViewGroup.LayoutParams params){super.addView(child,index,params);content=child;}

  @Override protected void onMeasure(int w,int h){
    int W=MeasureSpec.getSize(w),H=MeasureSpec.getSize(h);setMeasuredDimension(W,H);
    if(content!=null)content.measure(MeasureSpec.makeMeasureSpec(W,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));
  }
  @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
    if(content!=null)content.layout(0,0,r-l,content.getMeasuredHeight());
    settleIfOut();
  }
  float contentH(){return content==null?0:content.getHeight();}
  float max(){return Math.max(0,contentH()+extraBottom-getHeight());}
  void setExtraBottom(float px){if(px==extraBottom)return;extraBottom=px;settleIfOut();}
  /** If the content shrank under us while nobody is touching it, glide back inside. */
  void settleIfOut(){if(mode==VERTICAL||flinging||Reorder.active!=null)return;float m=max();if(shown>m+0.5f&&!bounce.running){bounce.snapQuiet(shown);bounce.tune(new float[]{0.42f,1f}).to(m);}else if(shown<-0.5f&&!bounce.running){bounce.snapQuiet(shown);bounce.tune(new float[]{0.42f,1f}).to(0);}}

  float rubber(float x){return ScrollCushion.rubber(x,getHeight(),density);}
  float unrubber(float y){return ScrollCushion.unravel(y,getHeight(),density);}
  void apply(){float m=max();shown=pos<0?-rubber(-pos):pos>m?m+rubber(pos-m):pos;push();}
  void display(float s){float m=max();shown=s;pos=s<0?-unrubber(-s):s>m?m+unrubber(s-m):s;push();}
  void push(){scrollTo(0,Math.round(shown));if(listener!=null)listener.scrolled(shown);}
  @Override public boolean canScrollVertically(int dir){return dir<0?shown>0.5f:shown<max()-0.5f;}
  void stopMotion(){if(flinging){flinging=false;Choreographer.getInstance().removeFrameCallback(this);hint(false);}bounce.stop();}
  void scrollToTop(){stopMotion();bounce.snapQuiet(shown);bounce.tune(new float[]{0.5f,1f}).to(0);}
  void jumpTo(float y){stopMotion();pos=Math.max(0,Math.min(max(),y));apply();}
  void glideTo(float y){stopMotion();float t=Math.max(0,Math.min(max(),y));if(!StudioMotion.enabled(getContext())){pos=t;apply();return;}bounce.snapQuiet(shown);bounce.tune(new float[]{0.42f,1f}).to(t);}
  void hint(boolean on){if(android.os.Build.VERSION.SDK_INT<35)return;try{setRequestedFrameRate(on?120f:View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT);}catch(Throwable ignored){}}

  /** Keeps [top,bottom] (content coordinates) inside the clear part of the screen. */
  boolean reveal(float top,float bottom,boolean animate){
    float margin=12*density;float H=getHeight();if(H==0)return false;
    float clearTop=shown+obscuredTop,clearBottom=shown+H-Math.max(obscuredBottom,extraBottom);float target=shown;
    if(bottom+margin>clearBottom)target=bottom+margin-(H-Math.max(obscuredBottom,extraBottom));
    if(top-margin<shown+obscuredTop&&bottom-top<clearBottom-clearTop)target=Math.min(target,top-margin-obscuredTop);
    if(top-margin<clearTop&&target==shown)target=top-margin-obscuredTop;
    target=Math.max(0,Math.min(max(),target));
    if(Math.abs(target-shown)<1)return false;
    if(mode==VERTICAL)return false;
    if(animate)glideTo(target);else jumpTo(target);
    return true;
  }
  @Override public boolean requestChildRectangleOnScreen(View child,Rect r,boolean immediate){
    return reveal(r.top,r.bottom,!immediate&&StudioMotion.enabled(getContext()));
  }
  /** Position of a descendant's top in content coordinates. */
  float topOf(View v){float y=0;View x=v;while(x!=null&&x!=content){y+=x.getTop()+x.getTranslationY();if(!(x.getParent() instanceof View))break;x=(View)x.getParent();y-=x==content?0:x.getScrollY();}return y;}

  // ---------------------------------------------------------------------------------------------------------------
  @Override public boolean onInterceptTouchEvent(MotionEvent e){
    switch(e.getActionMasked()){
      case MotionEvent.ACTION_DOWN:{
        downX=e.getX();downY=lastY=e.getY();mode=NONE;if(vt!=null)vt.recycle();vt=VelocityTracker.obtain();vt.addMovement(e);
        caught=flinging||bounce.running&&Math.abs(bounce.velocity)>200*density;
        stopMotion();
        if(NotesUi.SwipeRow.open!=null&&!inside(NotesUi.SwipeRow.open,e)){NotesUi.SwipeRow.open.close();mode=CONSUMED;return true;}
        if(caught||shown<-0.5f||shown>max()+0.5f){mode=VERTICAL;lastY=e.getY();return true;}   // a touch that stops a fling never taps
        return false;
      }
      case MotionEvent.ACTION_MOVE:{
        if(vt!=null)vt.addMovement(e);
        if(mode==IGNORE)return false;
        float dx=e.getX()-downX,dy=e.getY()-downY;
        if(mode==NONE){
          if(Math.abs(dy)>slop&&Math.abs(dy)>Math.abs(dx)){mode=VERTICAL;lastY=e.getY();getParent().requestDisallowInterceptTouchEvent(true);return true;}
          if(Math.abs(dx)>slop){mode=IGNORE;return false;}
        }
        return mode==VERTICAL||mode==CONSUMED;
      }
      case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:mode=NONE;settleIfOut();return false;
    }
    return false;
  }
  boolean inside(View v,MotionEvent e){int[] a=new int[2];v.getLocationOnScreen(a);float x=e.getRawX(),y=e.getRawY();return x>=a[0]&&x<a[0]+v.getWidth()&&y>=a[1]&&y<a[1]+v.getHeight();}

  @Override public boolean onTouchEvent(MotionEvent e){
    if(vt==null)vt=VelocityTracker.obtain();
    int action=e.getActionMasked();if(action!=MotionEvent.ACTION_DOWN)vt.addMovement(e);
    switch(action){
      case MotionEvent.ACTION_DOWN:downX=e.getX();downY=lastY=e.getY();if(mode!=VERTICAL&&mode!=CONSUMED)mode=NONE;vt.clear();vt.addMovement(e);return true;
      case MotionEvent.ACTION_MOVE:{
        if(mode==CONSUMED){if(Math.abs(e.getY()-downY)>slop){mode=VERTICAL;lastY=e.getY();getParent().requestDisallowInterceptTouchEvent(true);}return true;}
        if(mode==NONE){float dx=e.getX()-downX,dy=e.getY()-downY;if(Math.abs(dy)>slop&&Math.abs(dy)>=Math.abs(dx)){mode=VERTICAL;lastY=e.getY();getParent().requestDisallowInterceptTouchEvent(true);}else return true;}
        if(mode==VERTICAL){float dy=e.getY()-lastY;lastY=e.getY();pos-=dy;if(!StudioMotion.enabled(getContext()))pos=Math.max(0,Math.min(max(),pos));apply();}
        return true;
      }
      case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:{
        vt.computeCurrentVelocity(1000,12000*density);float vy=action==MotionEvent.ACTION_CANCEL?0:vt.getYVelocity();
        if(mode==VERTICAL)settle(vy);
        else if(mode==NONE&&action==MotionEvent.ACTION_UP&&emptyTap!=null){emptyTap.tap(e.getY()+shown);}
        else settleIfOut();
        mode=NONE;return true;
      }
    }
    return true;
  }

  void settle(float vy){
    float m=max();
    if(shown<0){bounce.snapQuiet(shown);bounce.tune(ScrollCushion.RETURN).fling(0,ScrollCushion.releaseVelocity(-vy,shown,getHeight(),density),null);return;}
    if(shown>m){bounce.snapQuiet(shown);bounce.tune(ScrollCushion.RETURN).fling(m,ScrollCushion.releaseVelocity(-vy,shown-m,getHeight(),density),null);return;}
    if(Math.abs(vy)<60*density)return;
    flingV=-vy;flinging=true;lastFrame=0;hint(true);Choreographer.getInstance().postFrameCallback(this);
  }
  @Override public void doFrame(long now){
    if(!flinging)return;
    if(lastFrame==0)lastFrame=now-8_333_333L;float dtMs=Math.min(48,(now-lastFrame)/1e6f);lastFrame=now;
    double k=Math.pow(0.998,dtMs);float delta=(float)(flingV/1000f*(1-k)/(1-0.998));float next=flingV*(float)k;
    float m=max();float target=pos+delta;
    if(target<0||target>m){float edge=target<0?0:m;flinging=false;hint(false);pos=edge;apply();bounce.snapQuiet(edge);bounce.tune(ScrollCushion.RETURN).fling(edge,ScrollCushion.velocity(next,density),null);return;}
    pos=target;flingV=next;apply();
    if(Math.abs(flingV)<12*density){flinging=false;hint(false);return;}
    Choreographer.getInstance().postFrameCallback(this);
  }
  @Override protected void onDetachedFromWindow(){super.onDetachedFromWindow();stopMotion();}

  // Accessibility scrolling.
  @Override public CharSequence getAccessibilityClassName(){return "android.widget.ScrollView";}
  @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info){super.onInitializeAccessibilityNodeInfo(info);info.setScrollable(max()>0);
    if(canScrollVertically(-1))info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);if(canScrollVertically(1))info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);}
  @Override public boolean performAccessibilityAction(int action,Bundle args){
    float page=getHeight()-obscuredTop-obscuredBottom;
    if(action==AccessibilityNodeInfo.ACTION_SCROLL_FORWARD){glideTo(shown+page*0.8f);return true;}
    if(action==AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD){glideTo(shown-page*0.8f);return true;}
    return super.performAccessibilityAction(action,args);
  }

  // ===============================================================================================================
  /**
   * Touch-and-hold, then drag a row to a new place in its LinearLayout: the row lifts, its neighbours spring out of
   * the way, the scroller creeps when the finger nears an edge, and dropping glides everything into place.
   */
  static final class Reorder implements Choreographer.FrameCallback {
    interface Host{void moved(int from,int to);default void held(View row){}}
    static Reorder active;
    final NotesScroller sc;final LinearLayout group;final Host host;
    View row;int from,to;float startRaw,lastRaw,startScroll;float[] tops;float rowH;long lastFrame;boolean running;int fixedTop;
    Reorder(NotesScroller sc,LinearLayout group,Host host){this.sc=sc;this.group=group;this.host=host;}
    /** Rows before `fixedTop` (headers) never move and nothing can be dropped above them. */
    Reorder fixed(int n){fixedTop=n;return this;}
    void start(View r,float raw){
      if(active!=null)return;active=this;row=r;from=to=group.indexOfChild(r);if(from<0){active=null;return;}
      startRaw=lastRaw=raw;startScroll=sc.shown;rowH=r.getHeight();int n=group.getChildCount();tops=new float[n];for(int i=0;i<n;i++)tops[i]=group.getChildAt(i).getTop();
      r.setTranslationZ(12*sc.density);if(StudioMotion.enabled(sc.getContext()))Spring.to(r,Spring.SCALE,1.03f,Spring.SNAPPY);r.setAlpha(0.96f);
      if(group.getClipChildren())group.setClipChildren(false);ViewParent gp=group.getParent();if(gp instanceof ViewGroup)((ViewGroup)gp).setClipChildren(false);
      Haptics.pick(r);running=true;lastFrame=0;Choreographer.getInstance().postFrameCallback(this);
    }
    void move(float raw){lastRaw=raw;place();}
    void place(){
      if(row==null)return;float dy=lastRaw-startRaw+(sc.shown-startScroll);
      float minY=from>fixedTop?tops[fixedTop]-tops[from]:0,maxY=tops[tops.length-1]+group.getChildAt(tops.length-1).getHeight()-rowH-tops[from];
      dy=Math.max(minY-rowH*0.3f,Math.min(maxY+rowH*0.3f,dy));row.setTranslationY(dy);
      float center=tops[from]+dy+rowH/2;int t=from;
      for(int i=fixedTop;i<tops.length;i++){if(i==from)continue;View v=group.getChildAt(i);float mid=tops[i]+v.getHeight()/2f;if(i<from&&center<mid){t=Math.min(t,i);}if(i>from&&center>mid)t=Math.max(t,i);}
      if(t!=to){to=t;Haptics.tick(row);
        for(int i=fixedTop;i<tops.length;i++){if(i==from)continue;View v=group.getChildAt(i);float shift=from<to&&i>from&&i<=to?-rowH:from>to&&i>=to&&i<from?rowH:0;Spring.to(v,Spring.Y,shift,new float[]{0.32f,1f});}}
    }
    @Override public void doFrame(long now){
      if(!running)return;if(lastFrame==0)lastFrame=now-8_333_333L;float dt=Math.min(0.05f,(now-lastFrame)/1e9f);lastFrame=now;
      int[] loc=new int[2];sc.getLocationOnScreen(loc);float y=lastRaw-loc[1];float edge=70*sc.density;float speed=0;
      float topZone=sc.obscuredTop+edge,bottomZone=sc.getHeight()-Math.max(sc.obscuredBottom,sc.extraBottom)-edge;
      if(y<topZone)speed=-Math.min(1,(topZone-y)/edge)*900*sc.density;else if(y>bottomZone)speed=Math.min(1,(y-bottomZone)/edge)*900*sc.density;
      if(speed!=0){float before=sc.shown;sc.pos=Math.max(0,Math.min(sc.max(),sc.pos+speed*dt));sc.apply();if(sc.shown!=before)place();}
      Choreographer.getInstance().postFrameCallback(this);
    }
    void end(){
      running=false;Choreographer.getInstance().removeFrameCallback(this);View r=row;if(r==null){active=null;return;}row=null;
      int f=from,t=to;boolean still=Math.abs(lastRaw-startRaw)<ViewConfiguration.get(r.getContext()).getScaledTouchSlop()*2;
      java.util.IdentityHashMap<View,Float> before=new java.util.IdentityHashMap<>();for(int i=0;i<group.getChildCount();i++){View v=group.getChildAt(i);before.put(v,v.getTop()+v.getTranslationY());}
      Spring.to(r,Spring.SCALE,1f,Spring.SNAPPY);r.setAlpha(1);r.postDelayed(()->r.setTranslationZ(0),260);Haptics.drop(r);
      // Re-order the views after this touch has finished dispatching, then glide everything from where it is.
      group.post(()->{
        if(f!=t&&group.indexOfChild(r)==f){group.removeView(r);group.addView(r,t);}
        group.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener(){@Override public boolean onPreDraw(){group.getViewTreeObserver().removeOnPreDrawListener(this);
          for(int i=0;i<group.getChildCount();i++){View v=group.getChildAt(i);Float old=before.get(v);if(old==null)continue;Spring.on(v,Spring.Y).snapQuiet(old-v.getTop());Spring.to(v,Spring.Y,0,new float[]{0.36f,0.9f});}
          return true;}});
        active=null;
        if(f!=t&&host!=null)host.moved(f-fixedTop,t-fixedTop);
        else if(host!=null&&still)host.held(r);
      });
    }
  }
}
