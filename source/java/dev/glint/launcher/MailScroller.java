package dev.glint.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.util.SparseArray;
import android.view.*;
import java.util.ArrayList;

/**
 * The message list's scroller, built for 120 Hz: rows are recycled views positioned only by translation (no relayout
 * or redraw while scrolling), flings decelerate with iPhone's rate (0.998 per ms), edges rubber-band and bounce with a
 * spring that keeps the fling's velocity, a pull past the top reveals search and then refreshes.
 */
final class MailScroller extends ViewGroup implements Choreographer.FrameCallback {
  interface Adapter{int count();int type(int pos);int height(int pos);long id(int pos);View create(int type);void bind(View v,int pos);}
  interface Callbacks{
    void scrolled(float scroll);
    void refresh();
    /** 0 = not mine (let the page have it), 1 = swipe this row, 2 = page-level horizontal swipe. */
    int horizontal(int pos,View row,float x,float y);
    void horizontalDrag(float dx);
    void horizontalEnd(float dx,float vx);
    void nearEnd();
  }
  interface Swipeable{void swipeStart();void swipeDrag(float dx);void swipeEnd(float vx);boolean swipeOpen();void swipeClose();}

  static final class Holder{View v;long id;int type,version=-1;boolean used;}
  Adapter adapter;Callbacks cb;
  final ArrayList<Holder> active=new ArrayList<>();final SparseArray<ArrayList<Holder>> pool=new SparseArray<>();
  float[] tops=new float[64],heights=new float[64];int n;
  float topInset,bottomInset,contentH;
  float pos;          // logical (unrubbered) offset: <0 pulled past the top, >max pulled past the end
  float scroll;       // displayed offset
  float reveal;int revealH;boolean revealEnabled;Spring revealSpring;
  boolean refreshing,refreshEnabled=true;float refreshTrigger,refreshHold;boolean triggered;
  int version;float rowsShift,rowsAlpha=1f;
  final Spring bounce;final MailViews.Spinner spinner;
  // Touch
  final int slop;final float density;VelocityTracker vt;float downX,downY,lastY,lastX;int mode;static final int NONE=0,VERTICAL=1,ROW=2,HORIZ=3,IGNORE=4,CONSUMED=5;
  View swipeRow;View openRow;boolean caught;
  // Fling
  float flingV;long lastFrame;boolean flinging;

  MailScroller(Context c){
    super(c);setClipChildren(true);setWillNotDraw(false);setMotionEventSplittingEnabled(false);
    slop=ViewConfiguration.get(c).getScaledTouchSlop();density=c.getResources().getDisplayMetrics().density;
    bounce=new Spring(this,0,this::display,0.3f).tune(new float[]{0.5f,1f});
    revealSpring=new Spring(this,0,v->{reveal=Math.max(0,Math.min(1,v));place();},0.001f).tune(new float[]{0.34f,1f});
    spinner=new MailViews.Spinner(c);refreshTrigger=96*density;refreshHold=56*density;
    setFocusable(false);
  }

  // ---------------------------------------------------------------------------------------------------------------
  void setAdapter(Adapter a){adapter=a;changed();}
  /** Data changed: visible rows rebind on the next placement. */
  void changed(){version++;place();}
  float max(){return Math.max(0,contentH-getHeight());}
  float rubber(float x,float dim){float d=Math.max(1,dim*0.55f);return (1-1/(x*0.55f/d+1))*d;}
  float unrubber(float y,float dim){float d=Math.max(1,dim*0.55f);float a=Math.min(y,d*0.999f);return (d/(1-a/d)-d)/0.55f;}
  void apply(){float m=max();scroll=pos<0?-topRubber(-pos):pos>m?m+ScrollCushion.rubber(pos-m,getHeight(),density):pos;place();}
  float topRubber(float distance){return refreshEnabled?rubber(distance,getHeight()):ScrollCushion.rubber(distance,getHeight(),density);}
  /** Sets the displayed offset directly (springs drive this). */
  void display(float s){float m=max();scroll=s;pos=s<0?-topUnrubber(-s):s>m?m+ScrollCushion.unravel(s-m,getHeight(),density):s;place();}
  float topUnrubber(float distance){return refreshEnabled?unrubber(distance,getHeight()):ScrollCushion.unravel(distance,getHeight(),density);}

  void place(){
    if(adapter==null||getWidth()==0)return;
    int count=adapter.count();if(tops.length<count+1){tops=new float[count*2+16];heights=new float[count*2+16];}
    float y=topInset;for(int i=0;i<count;i++){tops[i]=y;float h=adapter.height(i);heights[i]=h;y+=h;}n=count;contentH=y+bottomInset;
    if(!bounce.running&&!flinging&&mode!=VERTICAL){float m=max();if(pos>m&&!(pos<0)){pos=m;scroll=m;}}
    for(int i=0;i<active.size();i++)active.get(i).used=false;
    int w=getWidth(),H=getHeight();
    for(int i=0;i<count;i++){
      float top=tops[i]-scroll,h=heights[i];if(top+h<0||h<0.5f)continue;if(top>H)break;
      long id=adapter.id(i);Holder hd=null;
      for(int k=0;k<active.size();k++){Holder a=active.get(k);if(!a.used&&a.id==id){hd=a;break;}}
      int type=adapter.type(i);
      if(hd!=null&&hd.type!=type){recycle(hd);active.remove(hd);hd=null;}
      if(hd==null){hd=obtain(type);hd.id=id;hd.version=-1;active.add(hd);}
      hd.used=true;
      if(hd.version!=version){adapter.bind(hd.v,i);hd.version=version;}
      int ih=Math.max(1,(int)Math.ceil(h));
      if(hd.v.getWidth()!=w||hd.v.getHeight()!=ih||hd.v.isLayoutRequested()){hd.v.measure(MeasureSpec.makeMeasureSpec(w,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(ih,MeasureSpec.EXACTLY));hd.v.layout(0,0,w,ih);}
      if(hd.v.getVisibility()!=VISIBLE)hd.v.setVisibility(VISIBLE);
      hd.v.setTranslationY(top);
      boolean header=type==0;hd.v.setTranslationX(header?0:rowsShift);hd.v.setAlpha(header?1:rowsAlpha);
    }
    for(int k=active.size()-1;k>=0;k--){Holder a=active.get(k);if(!a.used){recycle(a);active.remove(k);}}
    if(cb!=null)cb.scrolled(scroll);
    if(scroll<0||refreshing)invalidate();
    if(cb!=null&&contentH-scroll-H<H*1.5f&&count>0)cb.nearEnd();
  }
  Holder obtain(int type){ArrayList<Holder> p=pool.get(type);if(p!=null&&!p.isEmpty())return p.remove(p.size()-1);Holder h=new Holder();h.type=type;h.v=adapter.create(type);if(h.v.getParent()==null){addViewInLayout(h.v,-1,new LayoutParams(-1,-2),true);invalidate();}return h;}
  void recycle(Holder h){if(h.v==openRow)openRow=null;h.v.setVisibility(INVISIBLE);h.version=-1;h.id=Long.MIN_VALUE;ArrayList<Holder> p=pool.get(h.type);if(p==null){p=new ArrayList<>();pool.put(h.type,p);}p.add(h);}
  View viewFor(long id){for(Holder h:active)if(h.id==id)return h.v;return null;}
  int positionAt(float y){float s=y+scroll;for(int i=0;i<n;i++)if(s>=tops[i]&&s<tops[i]+heights[i])return i;return -1;}
  View viewAt(float x,float y){for(Holder h:active){View v=h.v;if(v.getVisibility()==VISIBLE&&y>=v.getTranslationY()&&y<v.getTranslationY()+v.getHeight())return v;}return null;}
  float topOf(int pos){return pos<n?tops[pos]:contentH;}
  void rows(float shift,float alpha){rowsShift=shift;rowsAlpha=alpha;for(Holder h:active)if(h.type!=0){h.v.setTranslationX(shift);h.v.setAlpha(alpha);}}

  @Override protected void onMeasure(int w,int h){setMeasuredDimension(MeasureSpec.getSize(w),MeasureSpec.getSize(h));}
  @Override protected void onLayout(boolean changed,int l,int t,int r,int b){if(changed){for(Holder h:active)h.version=-1;}place();}

  // ---------------------------------------------------------------------------------------------------------------
  // Pull-to-refresh spinner, drawn in the gap the pull opens above the content.
  @Override protected void dispatchDraw(Canvas c){
    super.dispatchDraw(c);
    if(refreshEnabled&&(scroll<-1||refreshing)){float gap=Math.max(-scroll,0);float cy=topInset+Math.max(gap,refreshHold*(refreshing?1:0))/2f;
      float reveal=Math.min(1,gap/(refreshTrigger*0.9f));
      if(refreshing||reveal>0.05f){c.save();c.clipRect(0,topInset,getWidth(),topInset+Math.max(gap,0));spinner.draw(c,getWidth()/2f,cy,reveal,System.nanoTime(),refreshing||triggered);c.restore();}
      if(refreshing||triggered)postInvalidateOnAnimation();
    }
  }
  void endRefresh(){
    if(!refreshing)return;refreshing=false;triggered=false;
    if(mode!=VERTICAL&&scroll<0){bounce.snapQuiet(scroll);bounce.tune(ScrollCushion.RETURN).to(0);}
    invalidate();
  }
  void beginRefresh(){if(refreshing)return;refreshing=true;if(mode!=VERTICAL&&scroll<=0){bounce.snapQuiet(scroll);bounce.tune(new float[]{0.4f,1f}).to(-refreshHold);}invalidate();}

  // ---------------------------------------------------------------------------------------------------------------
  void stopMotion(){if(flinging){flinging=false;Choreographer.getInstance().removeFrameCallback(this);hint(false);}bounce.stop();revealSpring.stop();}
  void scrollToTop(){stopMotion();bounce.snapQuiet(scroll);bounce.tune(new float[]{0.5f,1f}).to(refreshing?-refreshHold:0);if(revealEnabled&&reveal<1)revealSpring.snapQuiet(reveal);}
  void jumpTo(float p){stopMotion();pos=Math.max(0,Math.min(max(),p));apply();}
  void hint(boolean on){if(android.os.Build.VERSION.SDK_INT<35)return;try{setRequestedFrameRate(on?120f:View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT);}catch(Throwable ignored){}}

  @Override public boolean onInterceptTouchEvent(MotionEvent e){
    switch(e.getActionMasked()){
      case MotionEvent.ACTION_DOWN:{
        downX=lastX=e.getX();downY=lastY=e.getY();mode=NONE;if(vt!=null)vt.recycle();vt=VelocityTracker.obtain();vt.addMovement(e);
        caught=flinging||bounce.running&&Math.abs(bounce.velocity)>200*density;
        stopMotion();
        if(bounce.value!=scroll)bounce.snapQuiet(scroll);
        if(openRow!=null){View under=viewAt(e.getX(),e.getY());if(under!=openRow){((Swipeable)openRow).swipeClose();openRow=null;mode=CONSUMED;return true;}}
        if(caught){mode=VERTICAL;lastY=e.getY();return true;}   // a touch that stops a fling never taps a row
        return false;
      }
      case MotionEvent.ACTION_MOVE:{
        if(vt!=null)vt.addMovement(e);
        if(mode==IGNORE)return false;
        float dx=e.getX()-downX,dy=e.getY()-downY;
        if(mode==NONE){
          if(Math.abs(dy)>slop&&Math.abs(dy)>Math.abs(dx)){mode=VERTICAL;lastY=e.getY();getParent().requestDisallowInterceptTouchEvent(true);return true;}
          if(Math.abs(dx)>slop&&Math.abs(dx)>Math.abs(dy)*1.15f){
            int p=positionAt(downY);View row=viewAt(downX,downY);int k=cb==null?0:cb.horizontal(p,row,downX,downY);
            if(k==1&&row instanceof Swipeable){mode=ROW;swipeRow=row;lastX=e.getX();((Swipeable)row).swipeStart();getParent().requestDisallowInterceptTouchEvent(true);return true;}
            if(k==2){mode=HORIZ;lastX=e.getX();getParent().requestDisallowInterceptTouchEvent(true);return true;}
            mode=IGNORE;return false;
          }
        }
        return mode==VERTICAL||mode==ROW||mode==HORIZ;
      }
      case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:if(mode==NONE&&!bounce.running)settle(0);mode=NONE;return false;
    }
    return false;
  }

  @Override public boolean onTouchEvent(MotionEvent e){
    if(vt==null)vt=VelocityTracker.obtain();
    int action=e.getActionMasked();
    if(action!=MotionEvent.ACTION_DOWN)vt.addMovement(e);
    switch(action){
      case MotionEvent.ACTION_DOWN:downX=lastX=e.getX();downY=lastY=e.getY();if(mode!=VERTICAL&&mode!=CONSUMED)mode=NONE;vt.clear();vt.addMovement(e);return true;
      case MotionEvent.ACTION_MOVE:{
        if(mode==CONSUMED)return true;
        if(mode==NONE){float dx=e.getX()-downX,dy=e.getY()-downY;if(Math.abs(dy)>slop&&Math.abs(dy)>=Math.abs(dx)){mode=VERTICAL;lastY=e.getY();}else if(Math.abs(dx)>slop){int k=cb==null?0:cb.horizontal(positionAt(downY),viewAt(downX,downY),downX,downY);if(k==2){mode=HORIZ;lastX=e.getX();}else return true;}else return true;}
        if(mode==VERTICAL){float dy=e.getY()-lastY;lastY=e.getY();drag(dy);}
        else if(mode==ROW&&swipeRow!=null){((Swipeable)swipeRow).swipeDrag(e.getX()-downX);}
        else if(mode==HORIZ&&cb!=null)cb.horizontalDrag(e.getX()-downX);
        return true;
      }
      case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:{
        vt.computeCurrentVelocity(1000,12000*density);float vy=action==MotionEvent.ACTION_CANCEL?0:vt.getYVelocity(),vx=action==MotionEvent.ACTION_CANCEL?0:vt.getXVelocity();
        if(mode==VERTICAL)settle(vy);
        else if(mode==ROW&&swipeRow!=null){Swipeable s=(Swipeable)swipeRow;s.swipeEnd(vx);if(s.swipeOpen())openRow=swipeRow;swipeRow=null;}
        else if(mode==HORIZ&&cb!=null)cb.horizontalEnd(e.getX()-downX,vx);
        mode=NONE;return true;
      }
    }
    return true;
  }

  /** dy > 0: the finger moves down. The pull is shared out: content first, then the search field, then the rubber band. */
  void drag(float dy){
    float d=-dy;float m=max();
    if(d<0){
      if(pos>0){float k=Math.max(d,-pos);pos+=k;d-=k;}
      if(d<0&&revealEnabled&&reveal<1&&pos<=0&&scroll>=-0.5f){float k=Math.max(d,-(1-reveal)*revealH);reveal=Math.min(1,reveal-k/revealH);d-=k;}
      if(d<0)pos+=d;
    }else if(d>0){
      if(pos<0){float k=Math.min(d,-pos);pos+=k;d-=k;}
      if(d>0&&revealEnabled&&reveal>0&&pos>=0&&pos<0.5f){float k=Math.min(d,reveal*revealH);reveal=Math.max(0,reveal-k/revealH);d-=k;}
      if(d>0)pos+=d;
    }
    if(!StudioMotion.enabled(getContext())){
      pos=Math.min(pos,m);
      if(!refreshEnabled)pos=Math.max(0,pos);
    }
    apply();
    boolean over=refreshEnabled&&!refreshing&&scroll<=-refreshTrigger;
    if(over!=triggered){triggered=over;if(over)Haptics.tick(this);invalidate();}
  }

  /** Release: snap the search field, refresh, bounce back or fling. */
  void settle(float vy){
    float m=max();
    if(revealEnabled&&reveal>0&&reveal<1){float target=vy>500*density?1:vy<-500*density?0:reveal>0.5f?1:0;revealSpring.snapQuiet(reveal);revealSpring.tune(new float[]{0.34f,1f}).to(target);}
    if(scroll<0){
      if(triggered&&!refreshing){refreshing=true;triggered=false;if(cb!=null)cb.refresh();}
      bounce.snapQuiet(scroll);bounce.tune(ScrollCushion.RETURN).fling(refreshing?-refreshHold:0,ScrollCushion.releaseVelocity(-vy,scroll,getHeight(),density),null);return;
    }
    if(scroll>m){bounce.snapQuiet(scroll);bounce.tune(ScrollCushion.RETURN).fling(m,ScrollCushion.releaseVelocity(-vy,scroll-m,getHeight(),density),null);return;}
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
      float v=next;
      bounce.snapQuiet(edge);bounce.tune(ScrollCushion.RETURN).fling(edge,ScrollCushion.velocity(v,density),null);return;
    }
    pos=target;flingV=next;apply();
    if(Math.abs(flingV)<12*density){flinging=false;hint(false);return;}
    Choreographer.getInstance().postFrameCallback(this);
  }
  @Override protected void onDetachedFromWindow(){super.onDetachedFromWindow();stopMotion();}
}
