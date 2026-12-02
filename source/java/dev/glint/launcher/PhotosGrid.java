package dev.glint.launcher;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import java.text.SimpleDateFormat;
import java.util.*;

/**
 * The library grid: one View that draws bitmaps (no child views), so scrolling at 120 Hz only re-records a few hundred
 * drawBitmap calls. Five zoom levels: Years and Months (cards, one per year or month, newest last) and 9, 5 or 3 columns
 * of square thumbnails. Pinching moves between levels continuously: between column counts every cell flies from its old
 * place to its new one; to and from the cards the two levels cross-zoom. Whatever is under the fingers stays there.
 * Scrolling is iPhone's: 0.998/ms deceleration, rubber band at both ends (even when the content is short), bounce on
 * fling. A fast-scroll scrubber appears on long libraries.
 */
final class PhotosGrid extends View implements Choreographer.FrameCallback, PhotosThumbs.Wanter {
  static final int YEARS=0,MONTHS=1,C9=2,C5=3,C3=4;
  static final int[] COLS={1,2,9,5,3};
  /** Size ratio going from level L to L+1 (zooming in). */
  static final float[] STEP_IN={2f,2.2f,9f/5f,5f/3f};
  interface Host{void open(PhotosGrid g,int index);void scrolled(PhotosGrid g);void levelChanged(PhotosGrid g);}

  final PhotosThumbs thumbs;final PhotosStore store;final float d;final int slop;final float gap;
  Host host;Runnable onDrawn;List<PhotosStore.Item> items=new ArrayList<>();
  int[] monthStart=new int[0],yearStart=new int[0],monthKey=new int[0],yearKey=new int[0];
  String[] monthName=new String[0],monthYear=new String[0],yearName=new String[0];
  int level=C5,minLevel=YEARS,photoLevel=C5;
  float topInset,bottomInset,header;String footer="";float footerH;
  long hiddenId=Long.MIN_VALUE;boolean laidOut,startAtBottom=true;

  // Scrolling: pos is the logical offset (past the edges when pulled), scroll the displayed one (rubber-banded).
  float pos,scroll;final Spring bounce;boolean flinging;float flingV;long lastFrame;float dragAccum;
  // Zoom transition between level tFrom and tTo at progress tProg; sFrom/sTo are each level's scroll.
  int tFrom=-1,tTo=-1;float tProg,sFrom,sTo,fx,fy,extra=1f;int anchorUnit;float anchorV=0.5f;boolean alignTop,pinching;float span0;
  final Spring tSpring,extraSpring;final ScaleGestureDetector scaler;
  // Touch
  VelocityTracker vt;float downX,downY,lastY;int mode;boolean caught;static final int NONE=0,VERTICAL=1,IGNORE=2,SCRUB=3,PINCH=4;
  int pressed=-1,pendingPress=-1;final Runnable pressRun=()->{pressed=pendingPress;invalidate();};
  // Scrubber
  final Spring scrubSpring;float scrubA;float grabOff;String scrubLabel="";final Runnable hideScrub=this::hideScrubber;
  void hideScrubber(){if(mode!=SCRUB)scrubSpring.to(0);}
  // Drawing
  final Paint bmp=new Paint(Paint.FILTER_BITMAP_FLAG|Paint.ANTI_ALIAS_FLAG|Paint.DITHER_FLAG),fill=new Paint(),tile=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG),scrimP=new Paint(Paint.ANTI_ALIAS_FLAG),
    badge,big,mid,small,foot,bubbleText,thumbP=new Paint(Paint.ANTI_ALIAS_FLAG),bubbleP=new Paint(Paint.ANTI_ALIAS_FLAG),glyphP=new Paint(Paint.ANTI_ALIAS_FLAG);
  final float bigSize,midSize,smallSize;
  final Rect src=new Rect();final RectF r=new RectF(),ra=new RectF(),rb=new RectF(),rs=new RectF();final Matrix m=new Matrix(),sm=new Matrix();final Path glyphPath=new Path();
  final HashMap<Bitmap,BitmapShader> shaders=new HashMap<>();final LinearGradient scrim;
  volatile int wantLo=0,wantHi=-1;int lo,hi;boolean fastTier;
  final SimpleDateFormat dayFmt=new SimpleDateFormat("MMM d, yyyy",Locale.getDefault()),monthFmt=new SimpleDateFormat("MMMM yyyy",Locale.getDefault());
  int labelUnit=-2,labelLevel=-1;String labelText="";

  PhotosGrid(Context c){
    super(c);thumbs=PhotosThumbs.get(c);store=PhotosStore.get(c);d=c.getResources().getDisplayMetrics().density;slop=ViewConfiguration.get(c).getScaledTouchSlop();
    gap=Math.max(2,Math.round(d*0.85f));
    bounce=new Spring(this,0,this::display,0.3f).tune(new float[]{0.5f,1f});
    tSpring=new Spring(this,0,v->{tProg=v;invalidate();},0.0015f);
    extraSpring=new Spring(this,1,v->{extra=v;invalidate();},0.0005f);
    scrubSpring=new Spring(this,0,v->{scrubA=Math.max(0,Math.min(1,v));invalidate();},0.003f).tune(new float[]{0.28f,1f});
    scaler=new ScaleGestureDetector(c,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
      @Override public boolean onScaleBegin(ScaleGestureDetector s){return pinchBegin(s.getFocusX(),s.getFocusY(),s.getCurrentSpan());}
      @Override public boolean onScale(ScaleGestureDetector s){pinchMove(s.getFocusX(),s.getFocusY(),s.getCurrentSpan());return true;}
      @Override public void onScaleEnd(ScaleGestureDetector s){pinchEnd();}
    });
    scaler.setQuickScaleEnabled(false);
    badge=PhotosUi.paint(c,12,620,0xFFFFFFFF);badge.setShadowLayer(3*d,0,0.5f*d,0x66000000);badge.setTextAlign(Paint.Align.RIGHT);
    big=PhotosUi.paint(c,30,760,0xFFFFFFFF);mid=PhotosUi.paint(c,19,720,0xFFFFFFFF);small=PhotosUi.paint(c,13,600,0xDDFFFFFF);
    bigSize=big.getTextSize();midSize=mid.getTextSize();smallSize=small.getTextSize();
    for(Paint p:new Paint[]{big,mid,small})p.setShadowLayer(6*d,0,1*d,0x40000000);
    foot=PhotosUi.paint(c,13,560,PhotosUi.LABEL2);foot.setTextAlign(Paint.Align.CENTER);
    bubbleText=PhotosUi.paint(c,14,640,PhotosUi.LABEL);
    glyphP.setColor(0xFFFFFFFF);glyphP.setShadowLayer(3*d,0,0.5f*d,0x66000000);
    scrim=new LinearGradient(0,0,0,1,new int[]{0x8A000000,0x2A000000,0x00000000},new float[]{0,0.55f,1},Shader.TileMode.CLAMP);scrimP.setShader(scrim);
    footerH=dp(56);
    setOverScrollMode(OVER_SCROLL_NEVER);setFocusable(true);setContentDescription("Photos");
  }
  float dp(float v){return v*d;}

  // ------------------------------------------------------------------------------------------------------------
  // Data
  void setItems(List<PhotosStore.Item> list){
    boolean atBottom=laidOut&&tTo<0&&scroll>=max()-2;long anchorId=Long.MIN_VALUE;float anchorY=0;
    if(laidOut&&!atBottom&&!items.isEmpty()&&photo(level)){int u=hit(level,scroll,dp(1),getHeight()/2f);if(u>=0&&u<items.size()){anchorId=items.get(u).id;cell(level,u,r);anchorY=r.top-scroll;}}
    if(tTo>=0)finishTransition(false);
    items=list==null?new ArrayList<>():list;
    ArrayList<Integer> ms=new ArrayList<>(),ys=new ArrayList<>();int lastM=Integer.MIN_VALUE,lastY=Integer.MIN_VALUE;
    for(int i=0;i<items.size();i++){PhotosStore.Item it=items.get(i);if(it.month!=lastM){ms.add(i);lastM=it.month;}if(it.year!=lastY){ys.add(i);lastY=it.year;}}
    monthStart=toArray(ms);yearStart=toArray(ys);monthKey=keys(monthStart);yearKey=keys(yearStart);
    SimpleDateFormat mn=new SimpleDateFormat("MMMM",Locale.getDefault());int nowYear=Calendar.getInstance().get(Calendar.YEAR);
    monthName=new String[monthStart.length];monthYear=new String[monthStart.length];
    for(int g=0;g<monthStart.length;g++){PhotosStore.Item it=items.get(monthStart[g]);monthName[g]=mn.format(new Date(it.taken));monthYear[g]=String.valueOf(it.year);}
    yearName=new String[yearStart.length];for(int g=0;g<yearStart.length;g++)yearName[g]=String.valueOf(items.get(yearStart[g]).year);
    footer=PhotosStore.counts(items);labelUnit=-2;
    if(level<minLevel)level=Math.max(minLevel,photoLevel);
    if(laidOut){
      stopMotion();
      if(atBottom)pos=max();
      else if(anchorId!=Long.MIN_VALUE){int ni=indexOf(anchorId);if(ni>=0){cell(level,ni,r);pos=r.top-anchorY;}}
      pos=Math.max(0,Math.min(max(),pos));scroll=pos;
    }
    moved();
  }
  static int[] toArray(ArrayList<Integer> l){int[] a=new int[l.size()];for(int i=0;i<a.length;i++)a[i]=l.get(i);return a;}
  /** A card's photo: near the middle of its span, preferring a photo that isn't a screenshot. */
  int[] keys(int[] starts){
    int[] k=new int[starts.length];
    for(int g=0;g<starts.length;g++){int s=starts[g],e=g+1<starts.length?starts[g+1]:items.size(),mid=s+(e-s)/2,best=mid;
      for(int o=0;o<Math.min(60,e-s);o++){int a=mid+((o&1)==0?o/2:-(o/2+1));if(a<s||a>=e)continue;PhotosStore.Item it=items.get(a);if(!it.video&&!it.screenshot()){best=a;break;}}
      k[g]=best;}
    return k;
  }
  int indexOf(long id){for(int i=items.size()-1;i>=0;i--)if(items.get(i).id==id)return i;return -1;}
  void setInsets(float top,float bottom){boolean atBottom=laidOut&&scroll>=max()-2;topInset=top;bottomInset=bottom;if(laidOut){if(atBottom){pos=scroll=max();}else{pos=scroll=Math.max(0,Math.min(max(),scroll));}}moved();}
  void setHidden(long id){if(hiddenId!=id){hiddenId=id;invalidate();}}

  // ------------------------------------------------------------------------------------------------------------
  // Geometry. Units are items at photo levels and month/year groups at card levels.
  static boolean photo(int L){return L>=C9;}
  int count(int L){return L==YEARS?yearStart.length:L==MONTHS?monthStart.length:items.size();}
  float margin(int L){return photo(L)?0:dp(L==YEARS?16:14);}
  float spacing(int L){return photo(L)?gap:dp(L==YEARS?16:12);}
  float tileW(int L){int c=COLS[L];return (getWidth()-2*margin(L)-(c-1)*spacing(L))/c;}
  float tileH(int L){float w=tileW(L);return L==YEARS?w*0.8f:L==MONTHS?w*1.2f:w;}
  float rowStep(int L){return tileH(L)+spacing(L);}
  float top(){return topInset+header;}
  int rows(int L){int c=COLS[L];return (count(L)+c-1)/c;}
  float contentH(int L){int n=rows(L);return top()+Math.max(0,n*rowStep(L)-spacing(L))+(photo(L)?footerH:dp(20))+bottomInset;}
  float maxScroll(int L){return Math.max(0,contentH(L)-getHeight());}
  float max(){return maxScroll(level);}
  void cell(int L,int i,RectF out){int c=COLS[L];float w=tileW(L),h=tileH(L),sp=spacing(L);int row=i/c,k=i%c;float x=margin(L)+k*(w+sp),y=top()+row*(h+sp);out.set(x,y,x+w,y+h);}
  /** Nearest unit to (x, y) in level L at scroll s. */
  int hit(int L,float s,float x,float y){
    int n=count(L);if(n==0)return 0;int c=COLS[L];int row=(int)Math.floor((y+s-top())/rowStep(L));row=Math.max(0,Math.min(rows(L)-1,row));
    int col=(int)Math.floor((x-margin(L))/(tileW(L)+spacing(L)));col=Math.max(0,Math.min(c-1,col));return Math.min(n-1,row*c+col);
  }
  int hitExact(int L,float s,float x,float y){if(count(L)==0)return -1;int u=hit(L,s,x,y);cell(L,u,rs);rs.offset(0,-s);return rs.contains(x,y)?u:-1;}
  int[] starts(int L){return L==YEARS?yearStart:monthStart;}
  int groupStart(int L,int g){return starts(L)[g];}
  int groupOf(int L,int item){int[] a=starts(L);int lo=0,hi=a.length-1,ans=0;while(lo<=hi){int mid=(lo+hi)>>>1;if(a[mid]<=item){ans=mid;lo=mid+1;}else hi=mid-1;}return ans;}
  int keyOf(int L,int g){return (L==YEARS?yearKey:monthKey)[g];}
  int tierFor(int L){return photo(L)?PhotosThumbs.tierFor(tileW(L)):PhotosThumbs.tierFor(Math.max(tileW(L),tileH(L))*0.85f);}

  /** Cell rect of item `index` in view coordinates (photo levels). */
  RectF rectOf(int index){RectF out=new RectF();cell(level,index,out);out.offset(0,-scroll);return out;}
  /** Scrolls, without animation, so item `index` is fully visible (used while the viewer covers the grid). */
  void ensureVisible(int index){
    if(!photo(level)||index<0||index>=items.size()||getHeight()==0)return;if(tTo>=0)finishTransition(true);
    cell(level,index,r);float vt=topInset+dp(4),vb=getHeight()-bottomInset-dp(4);
    if(r.top-scroll<vt||r.bottom-scroll>vb){stopMotion();pos=scroll=Math.max(0,Math.min(max(),r.centerY()-(vt+vb)/2f));moved();}
  }
  void scrollToEnd(boolean animate){
    stopMotion();float m=max();
    if(!animate){pos=scroll=m;moved();return;}
    bounce.snapQuiet(scroll);bounce.tune(new float[]{0.55f,1f}).to(m);
  }

  // ------------------------------------------------------------------------------------------------------------
  // Scrolling
  float rubber(float x){return ScrollCushion.rubber(x,getHeight(),d);}
  float unrubber(float y){return ScrollCushion.unravel(y,getHeight(),d);}
  void apply(){float mx=max();scroll=pos<0?-rubber(-pos):pos>mx?mx+rubber(pos-mx):pos;moved();}
  void display(float s){float mx=max();scroll=s;pos=s<0?-unrubber(-s):s>mx?mx+unrubber(s-mx):s;moved();}
  void moved(){invalidate();if(host!=null)host.scrolled(this);}
  void stopMotion(){if(flinging){flinging=false;Choreographer.getInstance().removeFrameCallback(this);hint(false);}bounce.stop();}
  void hint(boolean on){if(android.os.Build.VERSION.SDK_INT<35)return;try{setRequestedFrameRate(on?120f:View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT);}catch(Throwable ignored){}}

  void drag(float dy){pos-=dy;if(!StudioMotion.enabled(getContext()))pos=Math.max(0,Math.min(max(),pos));dragAccum+=Math.abs(dy);apply();if(dragAccum>getHeight()*1.2f)poke();}
  void settle(float vy){
    float mx=max();
    if(scroll<0){bounce.snapQuiet(scroll);bounce.tune(ScrollCushion.RETURN).fling(0,ScrollCushion.releaseVelocity(-vy,scroll,getHeight(),d),null);return;}
    if(scroll>mx){bounce.snapQuiet(scroll);bounce.tune(ScrollCushion.RETURN).fling(mx,ScrollCushion.releaseVelocity(-vy,scroll-mx,getHeight(),d),null);return;}
    if(Math.abs(vy)<60*d)return;
    flingV=-vy;flinging=true;lastFrame=0;hint(true);Choreographer.getInstance().postFrameCallback(this);
    if(Math.abs(vy)>2800*d)poke();
  }
  @Override public void doFrame(long now){
    if(!flinging)return;
    if(lastFrame==0)lastFrame=now-8_333_333L;float dtMs=Math.min(48,(now-lastFrame)/1e6f);lastFrame=now;
    double k=Math.pow(0.998,dtMs);float delta=(float)(flingV/1000f*(1-k)/(1-0.998));float next=flingV*(float)k;
    float mx=max();float target=pos+delta;
    if(target<0||target>mx){float edge=target<0?0:mx;flinging=false;hint(false);pos=edge;apply();bounce.snapQuiet(edge);bounce.tune(ScrollCushion.RETURN).fling(edge,ScrollCushion.velocity(next,d),null);return;}
    pos=target;flingV=next;fastTier=Math.abs(flingV)>7000*d;apply();
    if(Math.abs(flingV)<12*d){flinging=false;fastTier=false;hint(false);invalidate();return;}
    Choreographer.getInstance().postFrameCallback(this);
  }

  /** Shows the scrubber for a moment (long libraries only). */
  void poke(){if(!scrubbable())return;if(scrubSpring.target<1)scrubSpring.to(1);removeCallbacks(hideScrub);postDelayed(hideScrub,1400);}
  boolean scrubbable(){return photo(level)&&tTo<0&&getHeight()>0&&contentH(level)>getHeight()*4f;}
  float trackTop(){return topInset+dp(8);}
  float trackH(){return Math.max(1,getHeight()-bottomInset-dp(8)-trackTop());}
  float thumbH(){return dp(44);}
  float thumbTop(){float mx=max();float f=mx<=0?0:Math.max(0,Math.min(1,scroll/mx));return trackTop()+f*(trackH()-thumbH());}

  // ------------------------------------------------------------------------------------------------------------
  // Pinch zoom between levels
  float ratio(int a,int b){if(Math.abs(a-b)==1)return b>a?STEP_IN[a]:1f/STEP_IN[b];return b>a?2f:0.5f;}
  boolean pinchBegin(float x,float y,float span){
    if(items.isEmpty()||mode==SCRUB)return false;
    if(tTo>=0)finishTransition(tSpring.target>=0.5f);
    stopMotion();pos=scroll=Math.max(0,Math.min(max(),scroll));
    pinching=true;mode=PINCH;span0=Math.max(1,span);fx=x;fy=y;setAnchor(x,y);
    tFrom=-1;tTo=-1;tProg=0;sFrom=scroll;cancelPress();scrubSpring.to(0);
    getParent().requestDisallowInterceptTouchEvent(true);return true;
  }
  void setAnchor(float x,float y){anchorUnit=hit(level,scroll,x,y);cell(level,anchorUnit,ra);anchorV=photo(level)?Math.max(0,Math.min(1,(y+scroll-ra.top)/ra.height())):0.5f;}
  void pinchMove(float x,float y,float span){
    if(!pinching)return;fx=x;fy=y;
    for(int guard=0;guard<5;guard++){
      float s=span/span0;int B=s>=1?level+1:level-1;boolean ok=B>=minLevel&&B<=C3;
      sFrom=sourceScroll(y);scroll=pos=sFrom;
      if(!ok){tTo=-1;tProg=0;float over=s>=1?1+0.16f*(1-1/(1+(s-1)*1.6f)):1-0.13f*(1-1/(1+(1-s)*2.6f));extraSpring.snapQuiet(over);break;}
      extraSpring.snapQuiet(1);
      float R=ratio(level,B);float t=(float)(Math.log(s)/Math.log(R));
      if(t>=1){   // arrived: the next level becomes the base and the pinch carries on from there
        float sB=targetScroll(level,B,y);level=B;if(photo(B))photoLevel=B;pos=scroll=sB;span0*=R;setAnchor(x,y);tTo=-1;tProg=0;
        Haptics.tick(this);if(host!=null)host.levelChanged(this);continue;
      }
      tFrom=level;tTo=B;tProg=Math.max(0,t);sTo=targetScroll(level,B,y);break;
    }
    labelUnit=-2;invalidate();if(host!=null)host.scrolled(this);
  }
  void pinchEnd(){
    if(!pinching)return;pinching=false;
    extraSpring.tune(new float[]{0.42f,0.78f}).to(1);
    if(tTo<0){invalidate();return;}
    boolean commit=tProg>0.38f;tSpring.snapQuiet(tProg);
    tSpring.tune(new float[]{0.4f,0.9f}).to(commit?1:0,()->finishTransition(commit));
  }
  void finishTransition(boolean commit){
    tSpring.stop();if(tTo<0)return;
    if(commit){int B=tTo;level=B;if(photo(B))photoLevel=B;scroll=pos=sTo;Haptics.tick(this);tFrom=tTo=-1;tProg=0;alignTop=false;labelUnit=-2;moved();if(host!=null)host.levelChanged(this);return;}
    scroll=pos=sFrom;tFrom=tTo=-1;tProg=0;alignTop=false;labelUnit=-2;moved();
  }
  float sourceScroll(float y){cell(level,anchorUnit,ra);return Math.max(0,Math.min(max(),ra.top+anchorV*ra.height()-y));}
  int mapUnit(int A,int B,int u){
    if(count(A)==0||count(B)==0)return 0;
    if(photo(A)&&photo(B))return u;
    if(photo(A))return groupOf(B,u);
    if(photo(B))return alignTop?groupStart(A,u):keyOf(A,u);
    if(A==YEARS)return groupOf(MONTHS,alignTop?groupStart(YEARS,u):keyOf(YEARS,u));
    return groupOf(YEARS,groupStart(MONTHS,u));
  }
  float targetScroll(int A,int B,float y){
    int u=mapUnit(A,B,anchorUnit);cell(B,u,rb);
    if(alignTop)return Math.max(0,Math.min(maxScroll(B),rb.top-topInset-dp(photo(B)?2:10)));
    float v=photo(A)&&photo(B)?anchorV:0.5f;return Math.max(0,Math.min(maxScroll(B),rb.top+v*rb.height()-y));
  }
  /** Animated jump to level B, zooming about (x, y); `top` lines the target unit up at the top. */
  void zoomTo(int B,int unit,float x,float y,boolean top){
    if(B==level||items.isEmpty()||B<minLevel)return;if(tTo>=0)finishTransition(true);stopMotion();pos=scroll=Math.max(0,Math.min(max(),scroll));
    anchorUnit=unit;anchorV=0.5f;alignTop=top;fx=x;fy=y;tFrom=level;tTo=B;sFrom=scroll;sTo=targetScroll(level,B,y);
    tSpring.snapQuiet(0);tSpring.tune(new float[]{0.5f,0.9f}).to(1,()->finishTransition(true));
  }
  /** Segmented control: change level about the middle of the screen. */
  void showLevel(int B){if(B==level)return;float x=getWidth()/2f,y=(topInset+getHeight()-bottomInset)/2f;zoomTo(B,hit(level,scroll,x,y),x,y,false);}

  // ------------------------------------------------------------------------------------------------------------
  // Touch
  @Override public boolean onTouchEvent(MotionEvent e){
    scaler.onTouchEvent(e);
    int act=e.getActionMasked();
    if(vt==null)vt=VelocityTracker.obtain();
    if(act==MotionEvent.ACTION_DOWN)vt.clear();
    vt.addMovement(e);
    switch(act){
      case MotionEvent.ACTION_DOWN:{
        downX=e.getX();downY=lastY=e.getY();dragAccum=0;
        caught=flinging||(bounce.running&&Math.abs(bounce.velocity)>200*d);
        stopMotion();if(bounce.value!=scroll)bounce.snapQuiet(scroll);
        mode=caught?VERTICAL:NONE;
        if(!caught&&scrubA>0.5f&&scrubbable()&&e.getX()>getWidth()-dp(44)){float ty=thumbTop();
          if(e.getY()>ty-dp(26)&&e.getY()<ty+thumbH()+dp(26)){mode=SCRUB;grabOff=e.getY()-ty;removeCallbacks(hideScrub);scrubSpring.to(1);scrubLabel=label();getParent().requestDisallowInterceptTouchEvent(true);Haptics.tick(this);invalidate();return true;}}
        if(caught)getParent().requestDisallowInterceptTouchEvent(true);
        else if(tTo<0){int u=hitExact(level,scroll,e.getX(),e.getY());if(u>=0){pendingPress=u;postDelayed(pressRun,90);}}
        return true;
      }
      case MotionEvent.ACTION_POINTER_DOWN:cancelPress();if(mode==VERTICAL||mode==NONE){mode=IGNORE;if(!pinching&&(scroll<0||scroll>max()))settle(0);}return true;
      case MotionEvent.ACTION_MOVE:{
        if(pinching||mode==PINCH||mode==IGNORE)return true;
        if(mode==SCRUB){scrubTo(e.getY());return true;}
        float dx=e.getX()-downX,dy=e.getY()-downY;
        if(mode==NONE){
          if(Math.abs(dy)>slop&&Math.abs(dy)>=Math.abs(dx)*0.8f){mode=VERTICAL;lastY=e.getY();cancelPress();getParent().requestDisallowInterceptTouchEvent(true);}
          else if(Math.abs(dx)>slop){mode=IGNORE;cancelPress();}
          else return true;
        }
        if(mode==VERTICAL){drag(e.getY()-lastY);lastY=e.getY();}
        return true;
      }
      case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:{
        boolean up=act==MotionEvent.ACTION_UP;vt.computeCurrentVelocity(1000,14000*d);float vy=up?vt.getYVelocity():0;
        int was=mode;mode=NONE;boolean tapped=up&&was==NONE&&!caught&&!pinching&&pressedCandidate(e);cancelPress();
        if(was==SCRUB){postDelayed(hideScrub,1100);invalidate();return true;}
        if(was==VERTICAL)settle(vy);
        else if(scroll<0||scroll>max())settle(0);
        if(tapped)tap(e.getX(),e.getY());
        return true;
      }
    }
    return true;
  }
  boolean pressedCandidate(MotionEvent e){return Math.abs(e.getX()-downX)<slop&&Math.abs(e.getY()-downY)<slop;}
  void cancelPress(){removeCallbacks(pressRun);pendingPress=-1;if(pressed>=0){pressed=-1;invalidate();}}
  void scrubTo(float y){
    float f=(y-grabOff-trackTop())/Math.max(1,trackH()-thumbH());f=Math.max(0,Math.min(1,f));pos=scroll=f*max();moved();
    String l=label();if(!l.equals(scrubLabel)){scrubLabel=l;Haptics.tick(this);}
  }
  void tap(float x,float y){
    if(tTo>=0)return;int u=hitExact(level,scroll,x,y);if(u<0)return;
    if(photo(level)){if(host!=null)host.open(this,u);return;}
    cell(level,u,r);r.offset(0,-scroll);Haptics.tick(this);
    zoomTo(level==YEARS?MONTHS:photoLevel,u,r.centerX(),r.centerY(),true);
  }

  // ------------------------------------------------------------------------------------------------------------
  // Labels
  /** What the top of the visible area shows: a day, a month, a year or the span of years. */
  String label(){
    int L=tTo>=0&&tProg>0.5f?tTo:level;float s=L==level?scroll:sTo;if(count(L)==0)return "";
    if(L==YEARS)return yearName.length==0?"":yearName.length==1?yearName[0]:yearName[0]+" – "+yearName[yearName.length-1];
    int u=hit(L,s,margin(L)+1,topInset+dp(2));
    if(u==labelUnit&&L==labelLevel)return labelText;labelUnit=u;labelLevel=L;
    if(L==MONTHS)labelText=monthYear[u];
    else{PhotosStore.Item it=items.get(u);labelText=L==C9?monthFmt.format(new Date(it.taken)):dayFmt.format(new Date(it.taken));}
    return labelText;
  }

  // ------------------------------------------------------------------------------------------------------------
  // Drawing
  @Override protected void onSizeChanged(int w,int h,int ow,int oh){
    super.onSizeChanged(w,h,ow,oh);
    if(!laidOut&&w>0&&h>0){laidOut=true;pos=scroll=startAtBottom?max():0;}else{pos=scroll=Math.max(0,Math.min(max(),scroll));}
    labelUnit=-2;if(host!=null)post(()->host.scrolled(this));
  }
  @Override protected void onDraw(Canvas c){
    // A glass surface re-drawing the grid behind itself only needs the rows under it, and must not touch the load range.
    boolean glass=PhotosUi.Glass.recording;clipTop=0;clipBottom=getHeight();
    if(glass&&extra==1f&&c.getClipBounds(clipR)){clipTop=clipR.top;clipBottom=clipR.bottom;}
    lo=Integer.MAX_VALUE;hi=-1;
    if(items.isEmpty()){if(!glass){wantLo=0;wantHi=-1;}return;}
    boolean scaled=extra!=1f;if(scaled){c.save();c.scale(extra,extra,fx,fy);}
    if(tTo>=0)drawTransition(c);
    else{if(!glass)prefetch();drawLevel(c,level,scroll,1f,1f);}
    if(scaled)c.restore();
    if(glass)return;
    if(hi>=lo){int span=hi-lo+1;wantLo=lo-span;wantHi=hi+span;}
    drawScrubber(c);
    if(onDrawn!=null)onDrawn.run();
  }
  float clipTop,clipBottom;final Rect clipR=new Rect();
  /** Rows just beyond the screen, queued before the visible ones so the visible ones load first. */
  void prefetch(){
    if(!photo(level)||mode==SCRUB||fastTier)return;int n=items.size(),c=COLS[level];float step=rowStep(level);
    int r0=(int)Math.floor((scroll-top())/step),r1=(int)Math.floor((scroll+getHeight()-top())/step);int extraRows=Math.max(1,(r1-r0)/2);int tier=tierFor(level);
    boolean down=flinging?flingV>0:true;
    int a=Math.max(0,(down?r1+1:r0-extraRows)*c),b=Math.min(n-1,(down?r1+1+extraRows:r0)*c-1);
    for(int i=b;i>=a;i--){PhotosStore.Item it=items.get(i);if(!thumbs.cached(it.id,tier))thumbs.request(it,tier,i,this,this);}
  }
  void drawLevel(Canvas c,int L,float s,float alpha,float k){
    int n=count(L);if(n==0||alpha<=0.004f)return;
    float y0=s+fy+(clipTop-fy)/k,y1=s+fy+(clipBottom-fy)/k;float step=rowStep(L);int cols=COLS[L];
    int r0=Math.max(0,(int)Math.floor((y0-top())/step)),r1=(int)Math.floor((y1-top())/step);if(r1<r0)return;
    int a=r0*cols,b=Math.min(n-1,(r1+1)*cols-1);int tier=fastTier||mode==SCRUB?0:tierFor(L);boolean snap=k==1f&&tTo<0;
    for(int i=a;i<=b;i++){
      cell(L,i,r);r.offset(0,-s);if(k!=1f)scaleAbout(r,k);if(snap)r.set(Math.round(r.left),Math.round(r.top),Math.round(r.right),Math.round(r.bottom));
      if(r.bottom<clipTop||r.top>clipBottom)continue;
      if(photo(L))drawPhoto(c,i,r,alpha,tier);else drawCard(c,L,i,r,alpha,k,tier);
    }
    if(photo(L)&&b>=n-1&&!footer.isEmpty()){float yy=top()+rows(L)*step-spacing(L)+footerH*0.5f-s;if(k!=1f)yy=fy+(yy-fy)*k;
      foot.setColor(PhotosUi.LABEL2);foot.setAlpha(Math.round(foot.getAlpha()*alpha));c.drawText(footer,getWidth()/2f,yy-(foot.ascent()+foot.descent())/2f,foot);}
  }
  void scaleAbout(RectF q,float k){q.set(fx+(q.left-fx)*k,fy+(q.top-fy)*k,fx+(q.right-fx)*k,fy+(q.bottom-fy)*k);}
  void drawTransition(Canvas c){
    int A=tFrom,B=tTo;float t=tProg;
    if(photo(A)&&photo(B)){
      float H=getHeight();int tier=tierFor(B);
      int from=Math.min(firstRowItem(A,sFrom),firstRowItem(B,sTo)),to=Math.max(lastRowItem(A,sFrom),lastRowItem(B,sTo));to=Math.min(to,from+3000);
      for(int i=from;i<=to;i++){
        cell(A,i,ra);ra.offset(0,-sFrom);cell(B,i,rb);rb.offset(0,-sTo);
        r.set(ra.left+(rb.left-ra.left)*t,ra.top+(rb.top-ra.top)*t,ra.right+(rb.right-ra.right)*t,ra.bottom+(rb.bottom-ra.bottom)*t);
        if(r.bottom<0||r.top>H)continue;drawPhoto(c,i,r,1f,tier);
      }
    }else{
      float R=ratio(A,B);float kA=(float)Math.pow(R,t),kB=(float)Math.pow(R,t-1);float aB=Math.max(0,Math.min(1,t*1.25f-0.1f)),aA=Math.max(0,Math.min(1,1.15f-t*1.3f));
      drawLevel(c,A,sFrom,aA,kA);drawLevel(c,B,sTo,aB,kB);
    }
  }
  int firstRowItem(int L,float s){int row=(int)Math.floor((s-top())/rowStep(L));return Math.max(0,Math.min(items.size()-1,row*COLS[L]));}
  int lastRowItem(int L,float s){int row=(int)Math.floor((s+getHeight()-top())/rowStep(L));return Math.max(0,Math.min(items.size()-1,(row+1)*COLS[L]-1));}

  void drawPhoto(Canvas c,int i,RectF q,float alpha,int tier){
    PhotosStore.Item it=items.get(i);if(i<lo)lo=i;if(i>hi)hi=i;
    if(it.id==hiddenId)return;
    Bitmap exact=thumbs.get(it.id,tier);Bitmap b=exact!=null?exact:thumbs.best(it.id,tier);
    if(exact==null)thumbs.request(it,tier,i,this,this);
    if(b==null){fill.setColor(PhotosUi.PLACE);fill.setAlpha(Math.round(Color.alpha(PhotosUi.PLACE)*alpha));c.drawRect(q,fill);}
    else{cover(b,q.width(),q.height(),src);bmp.setAlpha(Math.round(255*alpha));c.drawBitmap(b,src,q,bmp);}
    if(i==pressed){fill.setColor(0x38000000);c.drawRect(q,fill);}
    if(q.width()>=dp(62)&&alpha>0.6f){
      if(it.video&&!it.dur.isEmpty()){badge.setAlpha(Math.round(255*alpha));c.drawText(it.dur,q.right-dp(6),q.bottom-dp(6),badge);}
      if(store.fav(it.id)){float s=dp(15);glyphP.setAlpha(Math.round(255*alpha));PhotosUi.Icon.draw(c,"heart.fill",glyphP,glyphPath,1.8f,q.left+dp(5),q.bottom-dp(5)-s,s);}
    }
  }
  void drawCard(Canvas c,int L,int g,RectF q,float alpha,float k,int tier){
    int key=keyOf(L,g);PhotosStore.Item it=items.get(key);if(key<lo)lo=key;if(key>hi)hi=key;float rad=dp(L==YEARS?20:16)*k;
    Bitmap exact=thumbs.get(it.id,tier);Bitmap b=exact!=null?exact:thumbs.best(it.id,tier);if(exact==null)thumbs.request(it,tier,key,this,this);
    if(b!=null){
      BitmapShader sh=shaders.get(b);if(sh==null){if(shaders.size()>64)shaders.clear();sh=new BitmapShader(b,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);shaders.put(b,sh);}
      cover(b,q.width(),q.height(),src);rs.set(src);m.setRectToRect(rs,q,Matrix.ScaleToFit.FILL);sh.setLocalMatrix(m);
      tile.setShader(sh);tile.setAlpha(Math.round(255*alpha));c.drawRoundRect(q,rad,rad,tile);
    }else{fill.setColor(PhotosUi.PLACE);fill.setAlpha(Math.round(Color.alpha(PhotosUi.PLACE)*alpha));c.drawRoundRect(q,rad,rad,fill);}
    if(g==pressed){fill.setColor(0x30000000);c.drawRoundRect(q,rad,rad,fill);}
    sm.setScale(1,q.height()*0.55f);sm.postTranslate(0,q.top);scrim.setLocalMatrix(sm);scrimP.setAlpha(Math.round(255*alpha));c.drawRoundRect(q,rad,rad,scrimP);
    float pad=dp(16)*k;
    if(L==YEARS){big.setTextSize(bigSize*k);big.setAlpha(Math.round(255*alpha));c.drawText(yearName[g],q.left+pad,q.top+pad-big.ascent(),big);}
    else{mid.setTextSize(midSize*k);small.setTextSize(smallSize*k);mid.setAlpha(Math.round(255*alpha));small.setAlpha(Math.round(0xDD*alpha));
      float y=q.top+pad*0.85f-mid.ascent();c.drawText(monthName[g],q.left+pad*0.85f,y,mid);c.drawText(monthYear[g],q.left+pad*0.85f,y+mid.descent()-small.ascent()+dp(1)*k,small);}
  }
  /** Centre-crop source rect so the bitmap fills w×h. */
  static void cover(Bitmap b,float w,float h,Rect out){
    int bw=b.getWidth(),bh=b.getHeight();if(w<=0||h<=0){out.set(0,0,bw,bh);return;}float da=w/h,ba=bw/(float)bh;
    if(ba>da){int sw=Math.round(bh*da);int x=(bw-sw)/2;out.set(x,0,x+sw,bh);}else{int sh=Math.round(bw/da);int y=(bh-sh)/2;out.set(0,y,bw,y+sh);}
  }
  void drawScrubber(Canvas c){
    if(scrubA<=0.01f||!scrubbable())return;
    boolean active=mode==SCRUB;float w=dp(active?7:5),x1=getWidth()-dp(4),x0=x1-w,ty=thumbTop(),th=thumbH();
    thumbP.setColor(PhotosUi.dark?0xB3FFFFFF:0x8C000000);thumbP.setAlpha(Math.round(Color.alpha(thumbP.getColor())*scrubA));
    c.drawRoundRect(x0,ty,x1,ty+th,w/2,w/2,thumbP);
    if(active){
      String l=scrubLabel;float tw=bubbleText.measureText(l),bh=dp(34),bw=tw+dp(28),bx1=x0-dp(14),bx0=bx1-bw,by=Math.max(topInset,Math.min(getHeight()-bottomInset-bh,ty+th/2-bh/2));
      bubbleP.setColor(PhotosUi.dark?0xF02C2C2E:0xF7FFFFFF);bubbleP.setShadowLayer(dp(10),0,dp(2),0x33000000);c.drawRoundRect(bx0,by,bx1,by+bh,bh/2,bh/2,bubbleP);
      bubbleText.setColor(PhotosUi.LABEL);c.drawText(l,bx0+dp(14),by+bh/2-(bubbleText.ascent()+bubbleText.descent())/2,bubbleText);
    }
  }

  /** Before the first frame has recorded what's on screen, everything is wanted (or the first screen never loads). */
  @Override public boolean wants(int p,int tier){int a=wantLo,b=wantHi;return b<a||(p>=a&&p<=b);}
  @Override protected void onDetachedFromWindow(){super.onDetachedFromWindow();stopMotion();}
}
