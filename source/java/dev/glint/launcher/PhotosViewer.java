package dev.glint.launcher;

import android.content.Context;
import android.graphics.*;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.Future;

/**
 * The full-screen viewer. It opens by growing the photo out of its grid cell, pages left and right on a spring, zooms
 * with pinch and double-tap (pans with momentum; past the edge of a zoomed photo the drag turns into paging), and
 * dismisses with a downward drag that shrinks the photo under the finger and, on release, flies it back into its cell
 * while the background fades. Tap toggles the chrome (in light mode the background turns black like iPhone's).
 * Bottom: video controls for videos, the filmstrip and the toolbar (share, favourite, info, delete).
 */
final class PhotosViewer extends FrameLayout implements Choreographer.FrameCallback {
  final PhotosActivity a;final PhotosGrid grid;final ArrayList<PhotosStore.Item> items;final PhotosThumbs thumbs;final PhotosStore store;final float d;final int slop;final float gapPx;

  int index;float pos;final Spring pager;boolean stripScrub;
  int zoomIndex=-1;float z=1,tx,ty;final Spring zoomAnim;float z0,z1,tx0,tx1,ty0,ty1,zbg0;
  float pvx,pvy;boolean panFling;long panLast;float panPo;
  static final int OPENING=1,SHOWN=2,CLOSING=3;int phase;
  final RectF fClip0=new RectF(),fImg0=new RectF(),fClip1=new RectF(),fImg1=new RectF();float fRad0,fRad1,fBg0;boolean fadeOut,fadeIn;final Spring frame;float frameP;
  float ddx,ddy;final Spring dismissBack;float dbx,dby,dbBg;
  float bg;float infoP;
  boolean chromeOn=true;float chromeA=1;final Spring chrome;
  final FrameLayout topBar;final LinearLayout bottomBar,tools;final TextView tDate,tTime;final Strip strip;final VideoBar videoBar;
  final PhotosUi.Glass back,shareBtn,trashBtn,capsule;final ImageView heartView,infoView;final PhotosUi.Icon heartIcon;
  int insetTop,insetBottom;
  final HashMap<Long,Bitmap> full=new HashMap<>();final HashMap<Long,Future<?>> loading=new HashMap<>();
  TextureView tv;MediaPlayer mp;Surface surface;boolean prepared,playing;long videoId=Long.MIN_VALUE;float videoAspect;
  static final int G_NONE=0,G_PAGE=1,G_PAN=2,G_DISMISS=3,G_PINCH=4,G_IGNORE=5;int g;boolean pinching;float downX,downY,lastX,lastY,pageStartPos,pfx,pfy;VelocityTracker vt;
  final ScaleGestureDetector scaler;final GestureDetector taps;
  final Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG|Paint.ANTI_ALIAS_FLAG|Paint.DITHER_FLAG),fill=new Paint(Paint.ANTI_ALIAS_FLAG),glyph=new Paint(Paint.ANTI_ALIAS_FLAG);
  final RectF r=new RectF(),r2=new RectF();final Path clipPath=new Path(),glyphPath=new Path();final float[] bnd=new float[4];

  PhotosViewer(PhotosActivity a,PhotosGrid grid,List<PhotosStore.Item> list,int index){
    super(a);this.a=a;this.grid=grid;items=new ArrayList<>(list);this.index=Math.max(0,Math.min(items.size()-1,index));pos=this.index;zoomIndex=this.index;
    thumbs=PhotosThumbs.get(a);store=PhotosStore.get(a);d=getResources().getDisplayMetrics().density;slop=ViewConfiguration.get(a).getScaledTouchSlop();gapPx=18*d;
    setWillNotDraw(false);setClickable(true);setClipChildren(true);
    pager=new Spring(this,pos,this::pagerAt,0.0008f).tune(new float[]{0.38f,1f});
    zoomAnim=new Spring(this,0,v->{z=z0+(z1-z0)*v;tx=tx0+(tx1-tx0)*v;ty=ty0+(ty1-ty0)*v;bg=zbg0+(1-zbg0)*Math.min(1,v);applyChrome();invalidate();},0.0008f).tune(new float[]{0.38f,0.95f});
    frame=new Spring(this,0,v->{frameP=v;float c=Math.max(0,Math.min(1,v));if(phase==OPENING)bg=c;else if(phase==CLOSING)bg=fBg0*(1-c);applyChrome();invalidate();},0.0008f);
    dismissBack=new Spring(this,0,v->{ddx=dbx*v;ddy=dby*v;bg=1-(1-dbBg)*v;applyChrome();positionVideo();invalidate();},0.0008f).tune(new float[]{0.36f,0.86f});
    chrome=new Spring(this,1,v->{chromeA=Math.max(0,Math.min(1,v));applyChrome();invalidate();},0.002f).tune(new float[]{0.3f,1f});

    // Top: back, and the date and time.
    topBar=new FrameLayout(a);
    back=PhotosUi.circle(a,null,"chevron.left","Back",this::close);topBar.addView(back,new LayoutParams(dp(44),dp(44),Gravity.START|Gravity.BOTTOM));
    ((LayoutParams)back.getLayoutParams()).leftMargin=dp(16);
    LinearLayout title=new LinearLayout(a);title.setOrientation(LinearLayout.VERTICAL);title.setGravity(Gravity.CENTER);
    tDate=PhotosUi.line(a,"",16,660,PhotosUi.LABEL);tDate.setGravity(Gravity.CENTER);tTime=PhotosUi.line(a,"",12,520,PhotosUi.LABEL2);tTime.setGravity(Gravity.CENTER);
    title.addView(tDate);title.addView(tTime);LayoutParams tl=new LayoutParams(-1,dp(44),Gravity.BOTTOM);tl.leftMargin=tl.rightMargin=dp(76);topBar.addView(title,tl);
    addView(topBar,new LayoutParams(-1,dp(60),Gravity.TOP));

    // Bottom: video controls, filmstrip, toolbar.
    bottomBar=new LinearLayout(a);bottomBar.setOrientation(LinearLayout.VERTICAL);
    videoBar=new VideoBar(a);LinearLayout.LayoutParams vl=new LinearLayout.LayoutParams(-1,dp(44));vl.leftMargin=vl.rightMargin=dp(16);vl.bottomMargin=dp(8);bottomBar.addView(videoBar,vl);
    strip=new Strip(a);bottomBar.addView(strip,new LinearLayout.LayoutParams(-1,dp(50)));
    tools=new LinearLayout(a);tools.setGravity(Gravity.CENTER_VERTICAL);tools.setPadding(dp(16),dp(6),dp(16),dp(4));
    shareBtn=PhotosUi.circle(a,null,"share","Share",()->{if(!items.isEmpty())a.share(items.get(this.index));});tools.addView(shareBtn,new LinearLayout.LayoutParams(dp(48),dp(48)));
    tools.addView(new View(a),new LinearLayout.LayoutParams(0,1,1));
    capsule=new PhotosUi.Glass(a,null,-1);LinearLayout cap=new LinearLayout(a);cap.setGravity(Gravity.CENTER);cap.setPadding(dp(6),0,dp(6),0);capsule.addView(cap,new LayoutParams(-1,-1));
    heartIcon=new PhotosUi.Icon("heart",PhotosUi.LABEL);heartIcon.weight=1.9f;heartView=new ImageView(a);heartView.setImageDrawable(heartIcon);heartView.setPadding(dp(13),dp(13),dp(13),dp(13));
    heartView.setOnClickListener(v->toggleFavorite());cap.addView(heartView,new LinearLayout.LayoutParams(dp(50),dp(48)));
    infoView=new ImageView(a);PhotosUi.Icon ii=new PhotosUi.Icon("info",PhotosUi.LABEL);ii.weight=1.9f;infoView.setImageDrawable(ii);infoView.setPadding(dp(13),dp(13),dp(13),dp(13));infoView.setContentDescription("Info");
    infoView.setOnClickListener(v->{if(!items.isEmpty())a.info(items.get(this.index));});cap.addView(infoView,new LinearLayout.LayoutParams(dp(50),dp(48)));
    tools.addView(capsule,new LinearLayout.LayoutParams(-2,dp(48)));
    tools.addView(new View(a),new LinearLayout.LayoutParams(0,1,1));
    trashBtn=PhotosUi.circle(a,null,"trash","Delete",()->{if(!items.isEmpty()){PhotosStore.Item it=items.get(this.index);a.delete(it,()->removed(it.id));}});tools.addView(trashBtn,new LinearLayout.LayoutParams(dp(48),dp(48)));
    bottomBar.addView(tools,new LinearLayout.LayoutParams(-1,-2));
    addView(bottomBar,new LayoutParams(-1,-2,Gravity.BOTTOM));
    PhotosUi.press(heartView);PhotosUi.press(infoView);

    scaler=new ScaleGestureDetector(a,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
      @Override public boolean onScaleBegin(ScaleGestureDetector s){return pinchBegin(s);}
      @Override public boolean onScale(ScaleGestureDetector s){pinch(s);return true;}
      @Override public void onScaleEnd(ScaleGestureDetector s){pinchEnd();}
    });
    scaler.setQuickScaleEnabled(false);
    taps=new GestureDetector(a,new GestureDetector.SimpleOnGestureListener(){
      @Override public boolean onDown(MotionEvent e){return true;}
      @Override public boolean onSingleTapUp(MotionEvent e){if(phase==SHOWN&&isVideo(index)&&g==G_NONE){videoTap(e.getX(),e.getY());return true;}return false;}
      @Override public boolean onSingleTapConfirmed(MotionEvent e){if(phase==SHOWN&&!isVideo(index))setChrome(!chromeOn);return true;}
      @Override public boolean onDoubleTap(MotionEvent e){if(phase==SHOWN)doubleTap(e.getX(),e.getY());return true;}
    });
    updateChrome();applyChrome();
  }
  int dp(float v){return Math.round(v*d);}
  void pagerAt(float v){pos=v;invalidate();if(strip!=null)strip.invalidate();positionVideo();}

  void insets(int top,int bottom){
    insetTop=top;insetBottom=bottom;LayoutParams tl=(LayoutParams)topBar.getLayoutParams();tl.height=top+dp(56);topBar.setLayoutParams(tl);
    tools.setPadding(dp(16),dp(6),dp(16),bottom+dp(6));
  }

  // ------------------------------------------------------------------------------------------------------------
  // Geometry
  boolean isVideo(int i){return i>=0&&i<items.size()&&items.get(i).video;}
  Bitmap pic(int i){PhotosStore.Item it=items.get(i);Bitmap b=full.get(it.id);if(b==null)b=thumbs.best(it.id,4);return b;}
  float aspect(int i){if(i<0||i>=items.size())return 1;PhotosStore.Item it=items.get(i);if(it.video&&videoAspect>0&&it.id==videoId)return videoAspect;Bitmap b=pic(i);if(b!=null&&b.getHeight()>0)return b.getWidth()/(float)b.getHeight();return it.aspect();}
  void fit(int i,RectF out){fitInto(aspect(i),0,0,getWidth(),getHeight(),out);}
  static void fitInto(float A,float l,float t,float rr,float b,RectF out){float W=rr-l,H=b-t;float w=W,h=W/A;if(h>H){h=H;w=H*A;}out.set(l+(W-w)/2,t+(H-h)/2,l+(W+w)/2,t+(H+h)/2);}
  static void coverInto(float A,RectF cell,RectF out){float w,h;if(A>cell.width()/Math.max(1,cell.height())){h=cell.height();w=h*A;}else{w=cell.width();h=w/A;}out.set(cell.centerX()-w/2,cell.centerY()-h/2,cell.centerX()+w/2,cell.centerY()+h/2);}
  void zoomed(RectF q){float w=q.width()*z,h=q.height()*z,cx=getWidth()/2f+tx,cy=getHeight()/2f+ty;q.set(cx-w/2,cy-h/2,cx+w/2,cy+h/2);}
  float dismissScale(){return ddy>0?1-0.45f*Math.min(1,ddy/Math.max(1,getHeight())):1;}
  float ddyEff(){return ddy>=0?ddy:-rubberPx(-ddy,getHeight()*0.25f);}
  static float rubberPx(float x,float dim){return (1-1/(x*0.55f/dim+1))*dim;}
  void dismissed(RectF q){float sc=dismissScale();float cx=q.centerX(),cy=q.centerY(),w=q.width()*sc,h=q.height()*sc;q.set(cx-w/2+ddx,cy-h/2+ddyEff(),cx+w/2+ddx,cy+h/2+ddyEff());}
  /** With the info sheet up, the photo moves into the space above it. */
  void infoShift(RectF q,int i){if(infoP<=0)return;fitInto(aspect(i),dp(12),insetTop+dp(8),getWidth()-dp(12),getHeight()*0.4f,r2);float p=Math.min(1,infoP);
    q.set(q.left+(r2.left-q.left)*p,q.top+(r2.top-q.top)*p,q.right+(r2.right-q.right)*p,q.bottom+(r2.bottom-q.bottom)*p);}
  void bounds(float zz){fit(index,r2);float mx=Math.max(0,(r2.width()*zz-getWidth())/2f),my=Math.max(0,(r2.height()*zz-getHeight())/2f);bnd[0]=-mx;bnd[1]=mx;bnd[2]=-my;bnd[3]=my;}
  float maxZoom(){fit(index,r2);if(r2.width()<=0)return 3;PhotosStore.Item it=items.get(index);float fillZ=Math.max(getWidth()/r2.width(),getHeight()/r2.height());
    float nativeZ=Math.max(it.w,it.h)/Math.max(r2.width(),r2.height());return Math.min(10f,Math.max(3f,Math.max(fillZ*1.6f,nativeZ*1.3f)));}
  int bgColor(){return PhotosUi.dark?0xFF000000:PhotosUi.mix(0xFF000000,0xFFFFFFFF,chromeA);}

  // ------------------------------------------------------------------------------------------------------------
  // Drawing
  @Override protected void onDraw(Canvas c){
    int W=getWidth(),H=getHeight();if(W==0||items.isEmpty())return;
    c.drawColor(PhotosUi.alpha(bgColor(),bg));
    if(phase!=SHOWN){drawFramed(c);return;}
    if(g==G_DISMISS||ddx!=0||ddy!=0||dismissBack.running){fit(index,r);if(zoomIndex==index&&z!=1)zoomed(r);dismissed(r);drawPic(c,index,r,1);if(tv==null||!prepared)drawPlay(c,index,r);return;}
    if(stripScrub){int i=Math.max(0,Math.min(items.size()-1,Math.round(pos)));fit(i,r);drawPic(c,i,r,1);return;}
    float span=W+gapPx;int i0=(int)Math.floor(pos);
    for(int i=i0;i<=i0+1;i++){
      if(i<0||i>=items.size())continue;float off=(i-pos)*span;if(Math.abs(off)>=span)continue;
      fit(i,r);if(i==zoomIndex&&z!=1)zoomed(r);r.offset(off,0);if(i==index)infoShift(r,i);
      drawPic(c,i,r,1);if(i==index&&(tv==null||!playing)&&Math.abs(off)<1)drawPlay(c,i,r);
    }
  }
  void drawPic(Canvas c,int i,RectF q,float alpha){
    PhotosStore.Item it=items.get(i);Bitmap b=pic(i);
    if(b==null){thumbs.request(it,2,i,null,this);fill.setColor(PhotosUi.dark?0xFF1C1C1E:PhotosUi.PLACE);fill.setAlpha(Math.round(255*alpha*0.6f));c.drawRect(q,fill);return;}
    paint.setAlpha(Math.round(255*Math.max(0,Math.min(1,alpha))));c.drawBitmap(b,null,q,paint);
  }
  void drawPlay(Canvas c,int i,RectF q){
    if(!isVideo(i))return;float s=dp(64),cx=q.centerX(),cy=q.centerY();
    fill.setColor(0x73000000);c.drawCircle(cx,cy,s/2,fill);glyph.setColor(0xFFFFFFFF);PhotosUi.Icon.draw(c,"play.fill",glyph,glyphPath,1.8f,cx-s*0.27f+dp(2),cy-s*0.27f,s*0.54f);
  }
  void lerpFrame(float p,RectF clip,RectF img){
    clip.set(fClip0.left+(fClip1.left-fClip0.left)*p,fClip0.top+(fClip1.top-fClip0.top)*p,fClip0.right+(fClip1.right-fClip0.right)*p,fClip0.bottom+(fClip1.bottom-fClip0.bottom)*p);
    img.set(fImg0.left+(fImg1.left-fImg0.left)*p,fImg0.top+(fImg1.top-fImg0.top)*p,fImg0.right+(fImg1.right-fImg0.right)*p,fImg0.bottom+(fImg1.bottom-fImg0.bottom)*p);
  }
  void drawFramed(Canvas c){
    float p=frameP;lerpFrame(p,r2,r);float rad=Math.max(0,fRad0+(fRad1-fRad0)*Math.min(1,Math.max(0,p)));
    float alpha=fadeIn?Math.min(1,p*1.6f):fadeOut?Math.max(0,1-p*1.3f):1;
    c.save();clipPath.reset();clipPath.addRoundRect(r2,rad,rad,Path.Direction.CW);c.clipPath(clipPath);drawPic(c,index,r,alpha);c.restore();
  }

  // ------------------------------------------------------------------------------------------------------------
  // Open and close
  void open(RectF cell){
    if(items.isEmpty()){a.viewerClosed(this);return;}
    phase=OPENING;fit(index,fImg1);fClip1.set(fImg1);fRad1=0;fadeOut=false;
    if(cell!=null&&cell.width()>1){fClip0.set(cell);coverInto(aspect(index),cell,fImg0);fRad0=0;fadeIn=false;}
    else{fImg0.set(fImg1);scale(fImg0,0.88f);fClip0.set(fImg0);fRad0=dp(14);fadeIn=true;}
    grid.setHidden(items.get(index).id);updateChrome();
    frame.snapQuiet(0);frame.tune(new float[]{0.42f,0.84f}).to(1,()->{phase=SHOWN;applyChrome();invalidate();startVideoIfVideo();});
    loadFull();a.statusBar(true);
  }
  static void scale(RectF q,float s){float cx=q.centerX(),cy=q.centerY(),w=q.width()*s/2,h=q.height()*s/2;q.set(cx-w,cy-h,cx+w,cy+h);}
  void close(){
    if(phase==CLOSING||phase==0)return;
    stopVideo();stopPanFling();zoomAnim.stop();pager.stop();dismissBack.stop();chrome.stop();
    int W=getWidth(),H=getHeight();
    if(phase==OPENING){frame.stop();float p=frameP;RectF cl=new RectF(),im=new RectF();lerpFrame(p,cl,im);fClip0.set(cl);fImg0.set(im);}
    else{
      fit(index,fImg0);if(zoomIndex==index&&z!=1)zoomed(fImg0);if(ddx!=0||ddy!=0)dismissed(fImg0);
      fImg0.offset((index-pos)*(W+gapPx),0);infoShift(fImg0,index);
      fClip0.set(fImg0);if(!fClip0.intersect(0,0,W,H))fClip0.set(fImg0);
    }
    fRad0=0;fBg0=bg;fadeIn=false;
    RectF cell=null;
    if(!items.isEmpty()){PhotosStore.Item it=items.get(index);int gi=grid.indexOf(it.id);
      if(gi>=0&&PhotosGrid.photo(grid.level)&&grid.tTo<0&&grid.isAttachedToWindow()){grid.setHidden(it.id);grid.ensureVisible(gi);cell=toViewer(grid.rectOf(gi));}}
    if(cell!=null){fClip1.set(cell);coverInto(fImg0.width()/Math.max(1,fImg0.height()),cell,fImg1);fRad1=0;fadeOut=false;}
    else{fImg1.set(fImg0);scale(fImg1,0.82f);fClip1.set(fClip0);scale(fClip1,0.82f);fRad1=dp(18);fadeOut=true;}
    phase=CLOSING;chromeOn=false;
    frame.snapQuiet(0);frame.tune(new float[]{0.4f,0.9f}).to(1,()->{grid.setHidden(Long.MIN_VALUE);a.viewerClosed(this);});
    a.statusBar(true);
  }
  RectF toViewer(RectF q){int[] gl=new int[2],vl=new int[2];grid.getLocationInWindow(gl);getLocationInWindow(vl);q.offset(gl[0]-vl[0],gl[1]-vl[1]);return q;}

  // ------------------------------------------------------------------------------------------------------------
  // Chrome
  void setChrome(boolean on){chromeOn=on;chrome.to(on?1:0);a.statusBar(on);}
  void applyChrome(){
    float v=chromeA;
    if(phase==OPENING)v*=Math.max(0,Math.min(1,frameP));else if(phase==CLOSING)v*=Math.max(0,1-frameP*2.5f);
    v*=Math.max(0,1-Math.abs(ddy)/(90*d));if(z<1)v*=Math.max(0,Math.min(1,(z-0.6f)/0.4f));
    v=Math.max(0,Math.min(1,v));
    topBar.setAlpha(v);bottomBar.setAlpha(v);int vis=v<0.02f?INVISIBLE:VISIBLE;if(topBar.getVisibility()!=vis){topBar.setVisibility(vis);bottomBar.setVisibility(vis);}
  }
  void updateChrome(){
    if(items.isEmpty())return;PhotosStore.Item it=items.get(index);
    tDate.setText(dayTitle(it.taken));tTime.setText(android.text.format.DateFormat.getTimeFormat(getContext()).format(new Date(it.taken)));
    boolean f=store.fav(it.id);heartIcon.set(f?"heart.fill":"heart");heartView.setContentDescription(f?"Unfavorite":"Favorite");
    videoBar.setVisibility(it.video?VISIBLE:GONE);videoBar.invalidate();strip.invalidate();
  }
  static String dayTitle(long t){
    Calendar c=Calendar.getInstance();c.setTimeInMillis(t);Calendar n=Calendar.getInstance();
    long days=(startOfDay(n)-startOfDay(c))/86_400_000L;
    if(days==0)return "Today";if(days==1)return "Yesterday";
    if(days>1&&days<7)return new java.text.SimpleDateFormat("EEEE",Locale.getDefault()).format(c.getTime());
    if(c.get(Calendar.YEAR)==n.get(Calendar.YEAR))return new java.text.SimpleDateFormat("MMMM d",Locale.getDefault()).format(c.getTime());
    return new java.text.SimpleDateFormat("MMMM d, yyyy",Locale.getDefault()).format(c.getTime());
  }
  static long startOfDay(Calendar c){Calendar k=(Calendar)c.clone();k.set(Calendar.HOUR_OF_DAY,0);k.set(Calendar.MINUTE,0);k.set(Calendar.SECOND,0);k.set(Calendar.MILLISECOND,0);return k.getTimeInMillis();}
  void toggleFavorite(){
    if(items.isEmpty())return;PhotosStore.Item it=items.get(index);boolean on=!store.fav(it.id);store.setFav(it,on);updateChrome();
    if(on){Haptics.confirm(heartView);if(StudioMotion.enabled(getContext())){heartView.setScaleX(0.7f);heartView.setScaleY(0.7f);Spring.on(heartView,Spring.SCALE).tune(new float[]{0.32f,0.5f}).to(1);}}else Haptics.tick(heartView);
  }

  // ------------------------------------------------------------------------------------------------------------
  // Paging
  void setIndex(int i){
    i=Math.max(0,Math.min(items.size()-1,i));if(i==index)return;
    stopVideo();index=i;updateChrome();
    long id=items.get(i).id;grid.setHidden(id);int gi=grid.indexOf(id);if(gi>=0)grid.ensureVisible(gi);
    loadFull();
  }
  void pageSettled(){
    stripScrub=false;if(zoomIndex!=index){zoomIndex=index;z=1;tx=ty=0;}
    invalidate();loadFull();startVideoIfVideo();
  }
  float rubberPages(float x){return (1-1/(x*1.1f+1))*0.5f;}
  float clampPages(float p){float maxP=items.size()-1;if(p<0)return -rubberPages(-p);if(p>maxP)return maxP+rubberPages(p-maxP);return p;}
  void pageRelease(float vx){
    float span=getWidth()+gapPx;int target;
    if(vx<-420*d)target=(int)Math.floor(pos)+1;else if(vx>420*d)target=(int)Math.ceil(pos)-1;else target=Math.round(pos);
    target=Math.max(0,Math.min(items.size()-1,target));
    setIndex(target);pager.snapQuiet(pos);pager.tune(new float[]{0.36f,1f}).fling(target,-vx/span,this::pageSettled);
  }

  // ------------------------------------------------------------------------------------------------------------
  // Touch
  @Override public boolean onTouchEvent(MotionEvent e){
    if(phase!=SHOWN||items.isEmpty())return true;
    taps.onTouchEvent(e);scaler.onTouchEvent(e);
    int act=e.getActionMasked();if(vt==null)vt=VelocityTracker.obtain();if(act==MotionEvent.ACTION_DOWN)vt.clear();vt.addMovement(e);
    float x=e.getX(),y=e.getY();
    switch(act){
      case MotionEvent.ACTION_DOWN:{
        downX=lastX=x;downY=lastY=y;g=G_NONE;stopPanFling();
        if(pager.running){pager.stop();g=G_PAGE;pageStartPos=pos;}
        if(zoomAnim.running)zoomAnim.stop();
        if(dismissBack.running){dismissBack.stop();g=G_DISMISS;downX=x-ddx;downY=y-ddy;}
        return true;
      }
      case MotionEvent.ACTION_POINTER_DOWN:if(g==G_PAGE){pageRelease(0);g=G_IGNORE;}else if(g==G_DISMISS){dismissRelease(0);g=G_IGNORE;}return true;
      case MotionEvent.ACTION_MOVE:{
        if(pinching||g==G_PINCH||g==G_IGNORE)return true;
        float dx=x-lastX,dy=y-lastY;
        if(g==G_NONE){
          float tdx=x-downX,tdy=y-downY;if(Math.hypot(tdx,tdy)<slop)return true;
          boolean zoomedIn=zoomIndex==index&&z>1.02f;
          if(zoomedIn){g=G_PAN;panPo=(index-pos)*(getWidth()+gapPx);}
          else if(Math.abs(tdx)>Math.abs(tdy)){g=G_PAGE;pageStartPos=pos;downX=x;}
          else{g=G_DISMISS;downX=x;downY=y;}
          getParent().requestDisallowInterceptTouchEvent(true);dx=0;dy=0;
        }
        if(g==G_PAGE){pos=clampPages(pageStartPos-(x-downX)/(getWidth()+gapPx));pager.snapQuiet(pos);}
        else if(g==G_PAN)pan(dx,dy);
        else if(g==G_DISMISS){ddx=x-downX;ddy=y-downY;bg=1-Math.max(0,Math.min(1,ddy/(getHeight()*0.32f)));applyChrome();positionVideo();invalidate();}
        lastX=x;lastY=y;return true;
      }
      case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:{
        boolean up=act==MotionEvent.ACTION_UP;vt.computeCurrentVelocity(1000,12000*d);float vx=up?vt.getXVelocity():0,vy=up?vt.getYVelocity():0;
        int was=g;g=G_NONE;
        if(was==G_PAGE)pageRelease(vx);
        else if(was==G_PAN)panRelease(vx,vy);
        else if(was==G_DISMISS)dismissRelease(vy);
        return true;
      }
    }
    return true;
  }

  void dismissRelease(float vy){
    float H=getHeight();
    if(ddy>0&&(vy>650*d||(ddy>H*0.12f&&vy>-250*d))){close();return;}
    boolean info=ddy<0&&(vy<-600*d||ddy<-70*d);
    dbx=ddx;dby=ddy;dbBg=bg;dismissBack.snapQuiet(1);dismissBack.to(0);
    if(info&&!items.isEmpty())a.info(items.get(index));
  }

  void pan(float dx,float dy){
    bounds(z);float span=getWidth()+gapPx;float rem=dx;
    if(panPo>0&&rem<0){float k=Math.max(rem,-panPo);panPo+=k;rem-=k;}
    else if(panPo<0&&rem>0){float k=Math.min(rem,-panPo);panPo+=k;rem-=k;}
    if(Math.abs(panPo)<0.5f&&rem!=0){panPo=0;float ntx=tx+rem;if(ntx>bnd[1]){panPo=ntx-bnd[1];ntx=bnd[1];}else if(ntx<bnd[0]){panPo=ntx-bnd[0];ntx=bnd[0];}tx=ntx;}
    else panPo+=rem;
    pos=clampPages(index-panPo/span);pager.snapQuiet(pos);
    float nty=ty+dy;if(nty>bnd[3]||nty<bnd[2])nty=ty+dy*0.35f;ty=nty;
    invalidate();
  }
  void panRelease(float vx,float vy){
    float span=getWidth()+gapPx;
    if(Math.abs(panPo)>1){
      int target=index;if(panPo>span*0.2f||(vx>600*d&&panPo>0))target=index-1;else if(panPo<-span*0.2f||(vx<-600*d&&panPo<0))target=index+1;
      target=Math.max(0,Math.min(items.size()-1,target));
      if(target==index){bounds(z);animateZoom(z,clamp(tx,bnd[0],bnd[1]),clamp(ty,bnd[2],bnd[3]));}
      setIndex(target);pager.snapQuiet(pos);pager.tune(new float[]{0.36f,1f}).fling(target,-vx/span,this::pageSettled);panPo=0;return;
    }
    panPo=0;bounds(z);
    if(ty<bnd[2]||ty>bnd[3]||tx<bnd[0]||tx>bnd[1]){animateZoom(z,clamp(tx,bnd[0],bnd[1]),clamp(ty,bnd[2],bnd[3]));return;}
    if(Math.hypot(vx,vy)<80*d)return;
    pvx=vx;pvy=vy;panFling=true;panLast=0;Choreographer.getInstance().postFrameCallback(this);
  }
  static float clamp(float v,float lo,float hi){return v<lo?lo:v>hi?hi:v;}
  void stopPanFling(){if(panFling){panFling=false;Choreographer.getInstance().removeFrameCallback(this);}}
  @Override public void doFrame(long now){
    if(!panFling)return;if(panLast==0)panLast=now-8_333_333L;float dt=Math.min(48,(now-panLast)/1e6f);panLast=now;
    double k=Math.pow(0.996,dt);float f=(float)((1-k)/(1-0.996))/1000f;tx+=pvx*f;ty+=pvy*f;pvx*=(float)k;pvy*=(float)k;
    bounds(z);if(tx<bnd[0]){tx=bnd[0];pvx=0;}if(tx>bnd[1]){tx=bnd[1];pvx=0;}if(ty<bnd[2]){ty=bnd[2];pvy=0;}if(ty>bnd[3]){ty=bnd[3];pvy=0;}
    invalidate();if(Math.hypot(pvx,pvy)<15*d){panFling=false;return;}
    Choreographer.getInstance().postFrameCallback(this);
  }
  void animateZoom(float nz,float ntx,float nty){z0=z;tx0=tx;ty0=ty;z1=nz;tx1=ntx;ty1=nty;zbg0=bg;zoomAnim.snapQuiet(0);zoomAnim.to(1);}

  boolean pinchBegin(ScaleGestureDetector s){
    if(phase!=SHOWN||g==G_DISMISS||isVideo(index)||Math.abs(pos-index)>0.02f||items.isEmpty())return false;
    stopPanFling();zoomAnim.stop();pager.stop();pos=index;
    if(zoomIndex!=index){zoomIndex=index;z=1;tx=ty=0;}
    pinching=true;g=G_PINCH;pfx=s.getFocusX();pfy=s.getFocusY();getParent().requestDisallowInterceptTouchEvent(true);return true;
  }
  void pinch(ScaleGestureDetector s){
    if(!pinching)return;float f=s.getScaleFactor();float nz=z*f;float maxZ=maxZoom();
    if(nz>maxZ&&f>1)nz=z*(1+(f-1)*0.3f);if(nz<1&&f<1)nz=z*(1+(f-1)*0.65f);nz=Math.max(0.35f,Math.min(maxZ*1.8f,nz));
    float cx=getWidth()/2f,cy=getHeight()/2f,Fx=s.getFocusX(),Fy=s.getFocusY();
    tx=Fx-cx-(pfx-cx-tx)*(nz/z);ty=Fy-cy-(pfy-cy-ty)*(nz/z);z=nz;pfx=Fx;pfy=Fy;
    bg=z<1?Math.max(0,Math.min(1,(z-0.45f)/0.55f)):1;applyChrome();invalidate();
  }
  void pinchEnd(){
    if(!pinching)return;pinching=false;
    if(z<0.8f){close();return;}
    float tz=Math.max(1,Math.min(maxZoom(),z));float cx=getWidth()/2f,cy=getHeight()/2f;
    float ntx=pfx-cx-(pfx-cx-tx)*(tz/z),nty=pfy-cy-(pfy-cy-ty)*(tz/z);if(tz<=1.001f){ntx=0;nty=0;}
    bounds(tz);animateZoom(tz,clamp(ntx,bnd[0],bnd[1]),clamp(nty,bnd[2],bnd[3]));
  }
  void doubleTap(float x,float y){
    if(isVideo(index)||Math.abs(pos-index)>0.02f)return;
    if(zoomIndex!=index){zoomIndex=index;z=1;tx=ty=0;}
    if(z>1.05f){animateZoom(1,0,0);return;}
    fit(index,r2);float fillZ=Math.max(getWidth()/r2.width(),getHeight()/r2.height());float tz=Math.min(maxZoom(),fillZ>1.2f?Math.max(fillZ,1.8f):2.4f);
    float cx=getWidth()/2f,cy=getHeight()/2f;bounds(tz);animateZoom(tz,clamp((x-cx)*(1-tz),bnd[0],bnd[1]),clamp((y-cy)*(1-tz),bnd[2],bnd[3]));
    Haptics.tick(this);
  }

  // ------------------------------------------------------------------------------------------------------------
  // Full images: the current one first, then its neighbours; everything further away is let go.
  void loadFull(){
    if(items.isEmpty())return;int maxSide=Math.max(getWidth(),getHeight());if(maxSide<=0)maxSide=Math.max(getResources().getDisplayMetrics().widthPixels,getResources().getDisplayMetrics().heightPixels);
    HashSet<Long> keep=new HashSet<>();
    for(int k:new int[]{index,index+1,index-1}){
      if(k<0||k>=items.size())continue;PhotosStore.Item it=items.get(k);keep.add(it.id);
      thumbs.request(it,2,k,null,this);
      if(full.containsKey(it.id)||loading.containsKey(it.id))continue;final long id=it.id;
      loading.put(id,thumbs.full(it,maxSide,b->{loading.remove(id);if(b!=null&&isAttachedToWindow()&&near(id)){full.put(id,b);invalidate();}}));
    }
    for(Iterator<Map.Entry<Long,Bitmap>> i=full.entrySet().iterator();i.hasNext();)if(!keep.contains(i.next().getKey()))i.remove();
    for(Iterator<Map.Entry<Long,Future<?>>> i=loading.entrySet().iterator();i.hasNext();){Map.Entry<Long,Future<?>> en=i.next();if(!keep.contains(en.getKey())){en.getValue().cancel(true);i.remove();}}
  }
  boolean near(long id){for(int k=index-1;k<=index+1;k++)if(k>=0&&k<items.size()&&items.get(k).id==id)return true;return false;}

  /** After the system deleted the item: the next one slides into place, or the viewer closes when none are left. */
  void removed(long id){
    int i=-1;for(int k=0;k<items.size();k++)if(items.get(k).id==id){i=k;break;}if(i<0)return;
    stopVideo();items.remove(i);full.remove(id);
    if(items.isEmpty()){close();return;}
    index=Math.min(i,items.size()-1);pos=index;pager.snapQuiet(index);zoomIndex=index;z=1;tx=ty=0;
    updateChrome();grid.setHidden(items.get(index).id);loadFull();invalidate();strip.invalidate();startVideoIfVideo();
  }

  // ------------------------------------------------------------------------------------------------------------
  // Video: MediaPlayer on a TextureView laid over the poster frame.
  void startVideoIfVideo(){if(isVideo(index)&&phase==SHOWN)startVideo();}
  void startVideo(){
    if(items.isEmpty())return;PhotosStore.Item it=items.get(index);if(!it.video||phase!=SHOWN)return;if(tv!=null&&videoId==it.id)return;
    stopVideo();videoId=it.id;videoAspect=0;
    tv=new TextureView(getContext());tv.setAlpha(0f);fit(index,r);LayoutParams lp=new LayoutParams(Math.round(r.width()),Math.round(r.height()));lp.leftMargin=Math.round(r.left);lp.topMargin=Math.round(r.top);
    addView(tv,0,lp);final TextureView mine=tv;
    tv.setSurfaceTextureListener(new TextureView.SurfaceTextureListener(){
      @Override public void onSurfaceTextureAvailable(SurfaceTexture st,int w,int h){if(tv!=mine)return;surface=new Surface(st);openPlayer(it);}
      @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st,int w,int h){}
      @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st){if(tv==mine||tv==null)releasePlayer();return true;}
      @Override public void onSurfaceTextureUpdated(SurfaceTexture st){}
    });
    positionVideo();
  }
  void openPlayer(PhotosStore.Item it){
    try{
      MediaPlayer p=new MediaPlayer();mp=p;
      p.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build());
      p.setDataSource(getContext(),it.uri);p.setSurface(surface);
      p.setOnPreparedListener(x->{if(mp!=x)return;prepared=true;int vw=x.getVideoWidth(),vh=x.getVideoHeight();if(vw>0&&vh>0){videoAspect=vw/(float)vh;layoutVideo();}x.start();playing=true;videoBar.invalidate();invalidate();});
      p.setOnInfoListener((x,what,extra)->{if(what==MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START&&tv!=null)tv.animate().alpha(1f).setDuration(90).start();return false;});
      p.setOnCompletionListener(x->{playing=false;videoBar.invalidate();invalidate();});
      p.setOnErrorListener((x,w,e)->{playing=false;prepared=false;a.toast("This video can't be played.");return true;});
      p.prepareAsync();
    }catch(Exception e){releasePlayer();a.toast("This video can't be played.");}
  }
  void layoutVideo(){if(tv==null)return;fit(index,r);LayoutParams lp=(LayoutParams)tv.getLayoutParams();lp.width=Math.round(r.width());lp.height=Math.round(r.height());lp.leftMargin=Math.round(r.left);lp.topMargin=Math.round(r.top);tv.setLayoutParams(lp);}
  void positionVideo(){
    if(tv==null)return;float span=getWidth()+gapPx,sc=dismissScale();
    tv.setPivotX(tv.getWidth()/2f);tv.setPivotY(tv.getHeight()/2f);tv.setScaleX(sc);tv.setScaleY(sc);tv.setTranslationX((index-pos)*span+ddx);tv.setTranslationY(ddyEff());
    tv.setVisibility(phase==SHOWN&&!stripScrub&&infoP<0.01f?VISIBLE:INVISIBLE);
  }
  void releasePlayer(){if(mp!=null){MediaPlayer p=mp;mp=null;try{p.release();}catch(Exception ignored){}}prepared=false;playing=false;if(surface!=null){surface.release();surface=null;}}
  void stopVideo(){releasePlayer();if(tv!=null){TextureView t=tv;tv=null;removeView(t);}videoId=Long.MIN_VALUE;videoAspect=0;videoBar.invalidate();}
  void togglePlay(){
    if(mp==null){startVideo();return;}if(!prepared)return;
    try{if(mp.isPlaying()){mp.pause();playing=false;}else{mp.start();playing=true;}}catch(Exception ignored){}
    Haptics.tick(this);videoBar.invalidate();invalidate();
  }
  void videoTap(float x,float y){fit(index,r);if(Math.hypot(x-r.centerX(),y-r.centerY())<dp(48)&&(tv==null||!playing)){togglePlay();return;}setChrome(!chromeOn);}
  void pause(){if(mp!=null&&prepared&&playing){try{mp.pause();}catch(Exception ignored){}playing=false;videoBar.invalidate();invalidate();}}
  void dispose(){stopVideo();stopPanFling();for(Future<?> f:loading.values())f.cancel(true);loading.clear();full.clear();}
  void infoProgress(float p){infoP=p;positionVideo();invalidate();}

  // ============================================================================================================
  /** The filmstrip: thumbnails in a row, the current one widened to its own shape; drag to scrub, tap to jump. */
  final class Strip extends View implements PhotosThumbs.Wanter {
    final float cw=dp(21),ch=dp(40),sg=dp(2);float sx,startPos;boolean dragging;VelocityTracker svt;
    final Paint p=new Paint(Paint.FILTER_BITMAP_FLAG|Paint.ANTI_ALIAS_FLAG),ph=new Paint();final RectF q=new RectF();final Rect s=new Rect();
    final int[] seen=new int[96];final float[] seenL=new float[96],seenR=new float[96];int seenN;
    Strip(Context c){super(c);setContentDescription("Filmstrip");}
    float expanded(int i){float A=aspect(i);return Math.max(ch*0.6f,Math.min(ch*1.8f,ch*A));}
    float near(int i){return Math.max(0,1-Math.abs(i-pos));}
    float slot(int i){if(i<0||i>=items.size())return cw;float n=near(i);return cw+(expanded(i)-cw)*n+dp(10)*n;}
    @Override protected void onDraw(Canvas c){
      int n=items.size();seenN=0;if(n==0)return;float W=getWidth(),top=(getHeight()-ch)/2f;
      float pp=Math.max(0,Math.min(n-1,pos));int k=(int)Math.floor(pp);float f=pp-k;
      float ck=W/2f;if(k+1<n)ck=W/2f-f*((slot(k)+slot(k+1))/2+sg);
      float cx=ck;for(int i=k;i<n;i++){if(i>k)cx+=slot(i-1)/2+sg+slot(i)/2;if(cx-slot(i)/2>W)break;thumb(c,i,cx,top);}
      cx=ck;for(int i=k-1;i>=0;i--){cx-=slot(i+1)/2+sg+slot(i)/2;if(cx+slot(i)/2<0)break;thumb(c,i,cx,top);}
    }
    void thumb(Canvas c,int i,float cx,float top){
      float w=cw+(expanded(i)-cw)*near(i);q.set(cx-w/2,top,cx+w/2,top+ch);
      if(seenN<seen.length){seen[seenN]=i;seenL[seenN]=cx-slot(i)/2-sg/2;seenR[seenN]=cx+slot(i)/2+sg/2;seenN++;}
      PhotosStore.Item it=items.get(i);Bitmap b=thumbs.get(it.id,0);if(b==null){b=thumbs.best(it.id,0);thumbs.request(it,0,i,this,this);}
      if(b==null){ph.setColor(PhotosUi.dark?0xFF2C2C2E:0xFFD1D1D6);c.drawRect(q,ph);}else{PhotosGrid.cover(b,q.width(),q.height(),s);c.drawBitmap(b,s,q,p);}
    }
    int at(float x){for(int k=0;k<seenN;k++)if(x>=seenL[k]&&x<seenR[k])return seen[k];return -1;}
    @Override public boolean wants(int i,int tier){return Math.abs(i-pos)<60;}
    @Override public boolean onTouchEvent(MotionEvent e){
      if(phase!=SHOWN||items.isEmpty())return true;
      if(svt==null)svt=VelocityTracker.obtain();if(e.getActionMasked()==MotionEvent.ACTION_DOWN)svt.clear();svt.addMovement(e);
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN:sx=e.getX();startPos=pos;dragging=false;pager.stop();stopPanFling();getParent().requestDisallowInterceptTouchEvent(true);return true;
        case MotionEvent.ACTION_MOVE:{float dx=e.getX()-sx;
          if(!dragging&&Math.abs(dx)>slop){dragging=true;stripScrub=true;sx=e.getX();startPos=pos;if(zoomIndex==index&&z!=1){z=1;tx=ty=0;}}
          if(dragging){float np=clampPages(startPos-dx/(cw+sg));pager.snapQuiet(np);int ni=Math.max(0,Math.min(items.size()-1,Math.round(np)));if(ni!=index){setIndex(ni);zoomIndex=ni;}positionVideo();}
          return true;}
        case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:{
          boolean up=e.getActionMasked()==MotionEvent.ACTION_UP;
          if(dragging){svt.computeCurrentVelocity(1000);float v=up?svt.getXVelocity():0;int target=Math.round(pos-v/(cw+sg)*0.12f);target=Math.max(0,Math.min(items.size()-1,target));
            setIndex(target);pager.tune(new float[]{0.3f,1f}).to(target,PhotosViewer.this::pageSettled);}
          else if(up){int t=at(e.getX());if(t>=0&&t!=index){stripScrub=Math.abs(t-index)>1;setIndex(t);Haptics.tick(this);pager.tune(new float[]{0.34f,1f}).to(t,PhotosViewer.this::pageSettled);}}
          else if(pager.value!=index){pager.to(index,PhotosViewer.this::pageSettled);}
          dragging=false;return true;}
      }
      return true;
    }
  }

  // ============================================================================================================
  /** Video controls: play/pause, elapsed, a scrubbable track and the time remaining, in a glass capsule. */
  final class VideoBar extends View {
    final Paint bgP=new Paint(Paint.ANTI_ALIAS_FLAG),track=new Paint(Paint.ANTI_ALIAS_FLAG),done=new Paint(Paint.ANTI_ALIAS_FLAG),knob=new Paint(Paint.ANTI_ALIAS_FLAG),txt,icon=new Paint(Paint.ANTI_ALIAS_FLAG);
    final Path ip=new Path();boolean scrubbing,wasPlaying;float scrubFrac;
    VideoBar(Context c){super(c);txt=PhotosUi.paint(c,12,600,PhotosUi.LABEL);setContentDescription("Video controls");setClickable(true);}
    long duration(){if(mp!=null&&prepared)try{return mp.getDuration();}catch(Exception ignored){}return items.isEmpty()?0:items.get(index).duration;}
    long position(){if(scrubbing)return (long)(scrubFrac*duration());if(mp!=null&&prepared)try{return mp.getCurrentPosition();}catch(Exception ignored){}return 0;}
    float x0(){return dp(46)+txt.measureText("00:00")+dp(8);}
    float x1(){return getWidth()-dp(14)-txt.measureText("-00:00")-dp(8);}
    @Override protected void onDraw(Canvas c){
      float w=getWidth(),h=getHeight();bgP.setColor(PhotosUi.GLASS);c.drawRoundRect(0,0,w,h,h/2,h/2,bgP);
      icon.setColor(PhotosUi.LABEL);PhotosUi.Icon.draw(c,playing?"pause.fill":"play.fill",icon,ip,1.8f,dp(14),h/2-dp(9),dp(18));
      long dur=Math.max(1,duration()),at=Math.max(0,Math.min(dur,position()));float f=at/(float)dur;
      txt.setColor(PhotosUi.LABEL2);float base=h/2-(txt.ascent()+txt.descent())/2;c.drawText(time(at),dp(42),base,txt);
      String rem="-"+time(dur-at);c.drawText(rem,w-dp(14)-txt.measureText(rem),base,txt);
      float a=x0(),b=x1(),th=dp(scrubbing?6:4);track.setColor(PhotosUi.dark?0x40FFFFFF:0x26000000);c.drawRoundRect(a,h/2-th/2,b,h/2+th/2,th/2,th/2,track);
      done.setColor(PhotosUi.LABEL);c.drawRoundRect(a,h/2-th/2,a+(b-a)*f,h/2+th/2,th/2,th/2,done);
      if(scrubbing){knob.setColor(PhotosUi.LABEL);c.drawCircle(a+(b-a)*f,h/2,dp(7),knob);}
      if(playing||scrubbing)postInvalidateOnAnimation();
    }
    String time(long ms){long s=ms/1000;return s>=3600?String.format(Locale.US,"%d:%02d:%02d",s/3600,(s/60)%60,s%60):String.format(Locale.US,"%d:%02d",s/60,s%60);}
    @Override public boolean onTouchEvent(MotionEvent e){
      float x=e.getX();
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN:
          if(x<dp(44)){togglePlay();return true;}
          if(mp==null||!prepared)return true;
          scrubbing=true;wasPlaying=playing;if(playing){try{mp.pause();}catch(Exception ignored){}playing=false;}seek(x,false);getParent().requestDisallowInterceptTouchEvent(true);invalidate();return true;
        case MotionEvent.ACTION_MOVE:if(scrubbing)seek(x,false);return true;
        case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:
          if(scrubbing){seek(x,true);scrubbing=false;if(wasPlaying&&mp!=null){try{mp.start();playing=true;}catch(Exception ignored){}}invalidate();}return true;
      }
      return true;
    }
    void seek(float x,boolean exact){scrubFrac=Math.max(0,Math.min(1,(x-x0())/Math.max(1,x1()-x0())));if(mp!=null&&prepared){try{mp.seekTo((long)(scrubFrac*duration()),exact?MediaPlayer.SEEK_CLOSEST:MediaPlayer.SEEK_PREVIOUS_SYNC);}catch(Exception ignored){}}invalidate();}
  }
}
