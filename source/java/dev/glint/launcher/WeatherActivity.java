package dev.glint.launcher;

import android.Manifest;
import android.app.Activity;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;

/**
 * Weather: a full-screen app after iPhone's Weather. One page per place over a live sky; swipe between places; the
 * list button opens the places list (search to add, swipe to delete, hold and drag to reorder). Data from Open-Meteo,
 * see {@link WeatherData}.
 *
 * Launch with {@code new Intent(ctx, WeatherActivity.class)}; extras: {@link #EXTRA_PLACE} (int, page to show) and
 * {@link #EXTRA_LIST} (boolean, open on the list).
 */
public class WeatherActivity extends Activity implements WeatherPage.Host,WeatherList.Host,WeatherDetail.Host {
  static final String EXTRA_PLACE="place",EXTRA_LIST="list";
  static final int REQ_LOCATION=41;

  FrameLayout root;WeatherSky sky;Pager pager;FrameLayout bar;Dots dots;WeatherList list;WeatherDetail detail;Preview preview;
  ArrayList<WeatherData.Place> places;final ArrayList<WeatherPage> pages=new ArrayList<>();WeatherData.Units units;
  int insetTop,insetBottom,ime;float d;boolean resumed;final WeatherSky.State blend=new WeatherSky.State();
  final Handler handler=new Handler(Looper.getMainLooper());
  final Runnable periodic=new Runnable(){@Override public void run(){if(resumed){refresh(false);handler.postDelayed(this,10*60_000L);}}};
  Object backCallback;

  @Override protected void onCreate(Bundle state){
    super.onCreate(state);StudioMotion.activity(this);
    Window w=getWindow();w.setDecorFitsSystemWindows(false);w.setStatusBarColor(Color.TRANSPARENT);w.setNavigationBarColor(Color.TRANSPARENT);
    try{w.setNavigationBarContrastEnforced(false);w.setStatusBarContrastEnforced(false);}catch(Throwable ignored){}
    w.setBackgroundDrawable(new ColorDrawable(Color.BLACK));
    WindowManager.LayoutParams lp=w.getAttributes();lp.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;w.setAttributes(lp);
    w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING|WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
    d=getResources().getDisplayMetrics().density;units=WeatherData.units(this);places=WeatherData.places(this);

    root=new FrameLayout(this);root.setBackgroundColor(Color.BLACK);
    sky=new WeatherSky(this);root.addView(sky,new FrameLayout.LayoutParams(-1,-1));
    // A light veil over the sky, deeper at the top and foot, so white text holds up on bright clouds and rain.
    View veil=new View(this);veil.setBackground(new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0x33000000,0x14000000,0x1A000000,0x33000000}));
    veil.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);root.addView(veil,new FrameLayout.LayoutParams(-1,-1));
    pager=new Pager(this);root.addView(pager,new FrameLayout.LayoutParams(-1,-1));
    bar=buildBar();root.addView(bar,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
    list=new WeatherList(this,this);root.addView(list,new FrameLayout.LayoutParams(-1,-1));
    preview=new Preview(this);root.addView(preview,new FrameLayout.LayoutParams(-1,-1));
    detail=new WeatherDetail(this,this);root.addView(detail,new FrameLayout.LayoutParams(-1,-1));
    setContentView(root);
    root.setOnApplyWindowInsetsListener((v,in)->{
      Insets s=in.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
      insetTop=s.top;insetBottom=s.bottom;ime=in.getInsets(WindowInsets.Type.ime()).bottom;applyInsets();return WindowInsets.CONSUMED;
    });
    w.getDecorView();   // the insets controller needs the decor; before it exists this throws on some phones
    if(w.getInsetsController()!=null)w.getInsetsController().setSystemBarsAppearance(0,WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);

    buildPages();
    Intent i=getIntent();pager.jump(Math.max(0,Math.min(pages.size()-1,i.getIntExtra(EXTRA_PLACE,0))));
    if(i.getBooleanExtra(EXTRA_LIST,false))list.show(false);
    if(Build.VERSION.SDK_INT>=33){
      android.window.OnBackInvokedCallback cb=this::back;backCallback=cb;
      getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,cb);
    }
    askLocation();
  }

  @Override protected void onNewIntent(Intent i){
    super.onNewIntent(i);setIntent(i);
    if(i.hasExtra(EXTRA_PLACE))pager.jump(Math.max(0,Math.min(pages.size()-1,i.getIntExtra(EXTRA_PLACE,0))));
    if(i.getBooleanExtra(EXTRA_LIST,false))list.show(true);
  }

  @Override protected void onResume(){
    super.onResume();resumed=true;
    WeatherData.Units u=WeatherData.units(this);if(u.f!=units.f||u.h24!=units.h24){units=u;for(WeatherPage p:pages)p.setUnits(u);}
    // Request up to 120 Hz for this visible Weather window; the system still owns power policy.
    WindowManager.LayoutParams motionParams=getWindow().getAttributes();float rate=0;
    Display display=getDisplay();if(display!=null&&StudioMotion.rich(this))for(Display.Mode mode:display.getSupportedModes())if(mode.getRefreshRate()<=120.1f)rate=Math.max(rate,mode.getRefreshRate());
    motionParams.preferredRefreshRate=rate;getWindow().setAttributes(motionParams);
    activeSky();refresh(false);handler.removeCallbacks(periodic);handler.postDelayed(periodic,10*60_000L);
  }
  @Override protected void onPause(){resumed=false;handler.removeCallbacks(periodic);sky.setActive(false);preview.sky.setActive(false);activeTimelines();super.onPause();}
  @Override protected void onDestroy(){
    if(Build.VERSION.SDK_INT>=33&&backCallback!=null)try{getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback((android.window.OnBackInvokedCallback)backCallback);}catch(Exception ignored){}
    super.onDestroy();
  }
  /** The main sky animates only while it is what you see. */
  void activeTimelines(){
    for(int i=0;i<pages.size();i++)pages.get(i).setTimelineActive(resumed&&!list.showing&&!preview.showing&&!detail.open&&i==pager.page);
    if(preview.page!=null)preview.page.setTimelineActive(resumed&&preview.showing&&!detail.open);
  }
  void activeSky(){
    activeTimelines();
    sky.setActive(resumed&&!list.showing&&!preview.showing&&!detail.open);
    preview.sky.setActive(resumed&&preview.showing&&!detail.open);
  }

  @SuppressWarnings("deprecation") @Override public void onBackPressed(){back();}
  void back(){
    if(detail.open){detail.close();return;}
    if(preview.showing){preview.hide();return;}
    if(list.showing&&list.cancel.getVisibility()==View.VISIBLE){list.endSearch();return;}
    if(list.showing&&!pages.isEmpty()){list.hide(true);activeSky();return;}
    finish();
  }

  void applyInsets(){
    int barH=Math.round(50*d)+insetBottom;
    bar.setPadding(0,0,0,insetBottom);bar.getLayoutParams().height=barH;bar.requestLayout();
    for(WeatherPage p:pages)p.insets(insetTop,barH);
    list.insets(insetTop,Math.max(insetBottom,ime));
    detail.insets(insetTop,insetBottom);
    preview.insets();
  }

  // ---------------- places and data ----------------

  void buildPages(){
    int keep=pager.page;
    pager.removeAllViews();pages.clear();
    for(WeatherData.Place p:places){
      WeatherPage pg=new WeatherPage(this,this,p,units);pg.insets(insetTop,Math.round(50*d)+insetBottom);
      WeatherData.Forecast f=WeatherData.cached(this,p);if(f!=null)pg.bind(f);
      pages.add(pg);pager.addView(pg);
    }
    dots.requestLayout();dots.invalidate();pager.jump(Math.max(0,Math.min(pages.size()-1,keep)));
  }
  WeatherPage pageFor(WeatherData.Place p){for(WeatherPage pg:pages)if(pg.place==p)return pg;return null;}

  void refresh(boolean force){
    for(WeatherData.Place p:new ArrayList<>(places)){
      WeatherData.load(this,p,force,f->{
        if(isFinishing()||isDestroyed())return;
        WeatherPage pg=pageFor(p);if(pg!=null){if(f!=null)pg.bind(f);else pg.fail();}
        list.updated(p);dots.invalidate();
      });
    }
  }

  void askLocation(){
    if(checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED)return;
    SharedPreferences p=getSharedPreferences(WeatherData.PREFS,0);if(p.getBoolean("asked_location",false))return;
    p.edit().putBoolean("asked_location",true).apply();
    requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION},REQ_LOCATION);
  }
  @Override public void onRequestPermissionsResult(int code,String[] perms,int[] results){
    super.onRequestPermissionsResult(code,perms,results);
    if(code==REQ_LOCATION&&results.length>0&&results[0]==PackageManager.PERMISSION_GRANTED&&!places.isEmpty()){
      WeatherData.Place here=places.get(0);
      WeatherData.load(this,here,true,f->{WeatherPage pg=pageFor(here);if(pg!=null&&f!=null)pg.bind(f);list.updated(here);});
    }
  }

  // ---------------- sky ----------------

  void blendSky(){
    if(pages.isEmpty())return;
    float p=Math.max(0,Math.min(pages.size()-1,pager.pos));int i=(int)Math.floor(p),j=Math.min(pages.size()-1,i+1);float t=p-i;
    WeatherPage a=pages.get(i),b=pages.get(j);
    blend.mix(a.sky,b.sky,t);sky.setTarget(blend);sky.setScroll(a.progress+(b.progress-a.progress)*t);
  }

  // ---------------- WeatherPage.Host ----------------

  @Override public void skyChanged(WeatherPage p){if(p==preview.page)preview.sky.setTarget(p.sky);else blendSky();}
  @Override public void scrolled(WeatherPage p){if(p==preview.page)preview.sky.setScroll(p.progress);else blendSky();}
  @Override public void openDetail(WeatherPage p,int day,int metric){if(p.f==null)return;Haptics.tick(p);detail.show(p.f,units,day,metric);activeSky();}

  // ---------------- WeatherDetail.Host ----------------

  @Override public void detailClosed(){activeSky();}

  // ---------------- WeatherList.Host ----------------

  @Override public ArrayList<WeatherData.Place> places(){return places;}
  @Override public WeatherData.Forecast forecast(WeatherData.Place p){return WeatherData.cached(this,p);}
  @Override public WeatherData.Units units(){return units;}
  @Override public void pick(int index){pager.jump(index);list.hide(true);activeSky();}
  @Override public void removed(WeatherData.Place p){
    int idx=places.indexOf(p);places.remove(p);WeatherData.save(this,places);
    int cur=pager.page;buildPages();pager.jump(idx>=0&&idx<=cur?Math.max(0,cur-1):cur);
  }
  @Override public void reordered(int from,int to){
    WeatherData.Place shown=pages.isEmpty()?null:pages.get(pager.page).place;
    places.add(to,places.remove(from));WeatherData.save(this,places);buildPages();
    if(shown!=null)pager.jump(Math.max(0,places.indexOf(shown)));
  }
  @Override public void preview(WeatherData.Place p){
    for(int i=0;i<places.size();i++){WeatherData.Place q=places.get(i);if(!q.here&&q.id().equals(p.id())){list.endSearch();pick(i);return;}}
    preview.show(p);
  }
  @Override public void setFahrenheit(boolean f){
    WeatherData.setFahrenheit(this,f);units=WeatherData.units(this);
    for(WeatherPage p:pages)p.setUnits(units);if(preview.page!=null)preview.page.setUnits(units);detail.setUnits(units);
  }

  void add(WeatherData.Place p){
    places.add(p);WeatherData.save(this,places);buildPages();list.endSearch();list.refresh();list.unitsChanged();
    WeatherData.load(this,p,false,f->{WeatherPage pg=pageFor(p);if(pg!=null&&f!=null)pg.bind(f);list.updated(p);});
  }

  // ---------------- bottom bar ----------------

  FrameLayout buildBar(){
    FrameLayout b=new FrameLayout(this){
      final Paint fillP=new Paint(),line=new Paint();
      {setWillNotDraw(false);fillP.setColor(0x38000000);line.setColor(0x26FFFFFF);}
      @Override protected void onDraw(Canvas c){c.drawRect(0,0,getWidth(),getHeight(),fillP);c.drawRect(0,0,getWidth(),Math.max(1,0.6f*d),line);}
    };
    dots=new Dots(this);b.addView(dots,new FrameLayout.LayoutParams(-2,Math.round(50*d),Gravity.CENTER_HORIZONTAL|Gravity.TOP));
    ImageView listBtn=new ImageView(this);listBtn.setImageDrawable(WeatherIcons.drawable(WeatherIcons.G_LIST,0xFFFFFFFF));int p=Math.round(12*d);listBtn.setPadding(p,p,p,p);
    listBtn.setContentDescription("Places");listBtn.setOnClickListener(v->{Haptics.tick(v);list.show(true);activeSky();});StudioMotion.press(listBtn,0.9f);
    FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(Math.round(48*d),Math.round(48*d),Gravity.END|Gravity.TOP);lp.rightMargin=Math.round(10*d);lp.topMargin=Math.round(1*d);b.addView(listBtn,lp);
    return b;
  }

  /** Page dots; the first is a location arrow when it is My Location. Tap either side to step. */
  final class Dots extends View {
    final Paint on=new Paint(Paint.ANTI_ALIAS_FLAG),arrow=new Paint(Paint.ANTI_ALIAS_FLAG);
    Dots(Context c){super(c);on.setColor(0xFFFFFFFF);arrow.setColor(0xFFFFFFFF);setClickable(true);}
    int n(){return pages.size();}
    @Override protected void onMeasure(int ws,int hs){setMeasuredDimension(Math.round(Math.max(1,n())*16*d+24*d),MeasureSpec.getSize(hs));}
    @Override protected void onDraw(Canvas c){
      int n=n();float sp=16*d,x0=getWidth()/2f-(n-1)*sp/2f,cy=getHeight()/2f;
      for(int i=0;i<n;i++){
        float k=Math.max(0,1-Math.abs(i-pager.pos));int a=(int)(255*(0.35f+0.65f*k));
        if(i==0&&!places.isEmpty()&&places.get(0).here){arrow.setAlpha(a);float s=11*d;WeatherIcons.glyph(c,WeatherIcons.G_ARROW,x0+i*sp-s/2,cy-s/2,s,arrow);}
        else{on.setAlpha(a);c.drawCircle(x0+i*sp,cy,3.6f*d,on);}
      }
    }
    @Override public boolean onTouchEvent(MotionEvent e){
      if(e.getActionMasked()==MotionEvent.ACTION_UP){int t=pager.page+(e.getX()<getWidth()/2f?-1:1);if(t>=0&&t<pages.size()){Haptics.tick(this);pager.go(t,0);}}
      return true;
    }
    void describe(){if(pages.isEmpty())return;setContentDescription("Page "+(pager.page+1)+" of "+pages.size()+", "+places.get(pager.page).title());}
  }

  // ---------------- the pager ----------------

  /** Horizontal paging between places, on a spring; leaves horizontal drags to anything inside that can scroll. */
  final class Pager extends ViewGroup {
    float pos,startPos,downX,downY;int page;boolean dragging;final Spring spring;VelocityTracker vt;final int slop,flingMin;
    Pager(Context c){
      super(c);slop=ViewConfiguration.get(c).getScaledTouchSlop();flingMin=ViewConfiguration.get(c).getScaledMinimumFlingVelocity()*4;
      spring=new Spring(this,0,v->{pos=v;apply();},0.0004f);spring.tune(new float[]{0.42f,0.95f});
    }
    @Override protected void onMeasure(int ws,int hs){int w=MeasureSpec.getSize(ws),h=MeasureSpec.getSize(hs);setMeasuredDimension(w,h);for(int i=0;i<getChildCount();i++)getChildAt(i).measure(MeasureSpec.makeMeasureSpec(w,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(h,MeasureSpec.EXACTLY));}
    @Override protected void onLayout(boolean ch,int l,int t,int r,int b){for(int i=0;i<getChildCount();i++)getChildAt(i).layout(0,0,r-l,b-t);apply();}
    void apply(){
      int w=getWidth();
      for(int i=0;i<getChildCount();i++){View c=getChildAt(i);float off=(i-pos)*w;c.setTranslationX(off);c.setVisibility(Math.abs(i-pos)<0.999f?VISIBLE:INVISIBLE);}
      int p=Math.max(0,Math.min(getChildCount()-1,Math.round(pos)));
      if(p!=page){page=p;dots.describe();}
      dots.invalidate();blendSky();activeTimelines();
    }
    void jump(int p){page=p;spring.snapQuiet(p);pos=p;apply();dots.describe();}
    void go(int p,float velocity){p=Math.max(0,Math.min(getChildCount()-1,p));spring.value=pos;spring.velocity=velocity;spring.to(p,()->{});}
    boolean canScroll(View v,boolean self,int dx,int x,int y){
      if(v instanceof ViewGroup){
        ViewGroup g=(ViewGroup)v;int sx=v.getScrollX(),sy=v.getScrollY();
        for(int i=g.getChildCount()-1;i>=0;i--){
          View c=g.getChildAt(i);if(c.getVisibility()!=VISIBLE)continue;
          float cl=c.getLeft()+c.getTranslationX(),ct=c.getTop()+c.getTranslationY();
          if(x+sx>=cl&&x+sx<cl+c.getWidth()&&y+sy>=ct&&y+sy<ct+c.getHeight()&&canScroll(c,true,dx,(int)(x+sx-cl),(int)(y+sy-ct)))return true;
        }
      }
      return self&&v.canScrollHorizontally(-dx);
    }
    @Override public boolean onInterceptTouchEvent(MotionEvent e){
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN:
          downX=e.getX();downY=e.getY();startPos=pos;dragging=false;
          if(vt!=null)vt.recycle();vt=VelocityTracker.obtain();vt.addMovement(e);
          if(spring.running&&Math.abs(pos-Math.round(pos))>0.02f){spring.stop();dragging=true;getParent().requestDisallowInterceptTouchEvent(true);return true;}
          return false;
        case MotionEvent.ACTION_MOVE:{
          if(vt!=null)vt.addMovement(e);
          float dx=e.getX()-downX,dy=e.getY()-downY;
          if(!dragging&&getChildCount()>1&&Math.abs(dx)>slop&&Math.abs(dx)>Math.abs(dy)*1.3f&&!canScroll(this,false,(int)dx,(int)downX,(int)downY)){
            dragging=true;downX=e.getX();startPos=pos;getParent().requestDisallowInterceptTouchEvent(true);return true;
          }
          return false;
        }
      }
      return dragging;
    }
    @Override public boolean onTouchEvent(MotionEvent e){
      if(vt==null)vt=VelocityTracker.obtain();vt.addMovement(e);
      int w=Math.max(1,getWidth()),n=getChildCount();
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN:return dragging;
        case MotionEvent.ACTION_MOVE:{
          if(!dragging)return false;
          float p=startPos-(e.getX()-downX)/w;
          if(p<0)p=-rubber(-p);else if(p>n-1)p=n-1+rubber(p-(n-1));
          spring.snapQuiet(p);return true;
        }
        case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:{
          if(!dragging)return false;dragging=false;
          vt.computeCurrentVelocity(1000);float v=vt.getXVelocity();vt.recycle();vt=null;
          int target=Math.round(pos);
          if(Math.abs(v)>flingMin)target=v<0?(int)Math.floor(startPos)+1:(int)Math.ceil(startPos)-1;
          target=Math.max(0,Math.min(n-1,target));
          if(target!=Math.round(startPos))Haptics.tick(this);
          go(target,-v/w);return true;
        }
      }
      return true;
    }
    float rubber(float x){return (1-1/(x*0.55f/0.5f+1))*0.5f;}
  }

  // ---------------- previewing a search result ----------------

  /** A sheet that previews a place before adding it: its own sky and page, Cancel and Add. */
  final class Preview extends FrameLayout implements WeatherPage.Host {
    final WeatherSky sky;final FrameLayout card;final LinearLayout top;WeatherPage page;WeatherData.Place place;boolean showing;
    Preview(Context c){
      super(c);setVisibility(GONE);setBackgroundColor(0x99000000);setClickable(true);
      card=new FrameLayout(c);card.setClipToOutline(true);
      card.setOutlineProvider(new ViewOutlineProvider(){@Override public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight()+Math.round(20*d),14*d);}});
      sky=new WeatherSky(c);card.addView(sky,new FrameLayout.LayoutParams(-1,-1));
      top=new LinearLayout(c);top.setGravity(Gravity.CENTER_VERTICAL);int p=Math.round(16*d);top.setPadding(p,0,p,0);
      TextView cancel=Glint.text(c,"Cancel",17,520,Glint.INK);cancel.setPadding(0,Math.round(10*d),Math.round(10*d),Math.round(10*d));cancel.setOnClickListener(v->hide());
      TextView add=Glint.text(c,"Add",17,700,Glint.INK);add.setPadding(Math.round(10*d),Math.round(10*d),0,Math.round(10*d));add.setOnClickListener(v->{Haptics.confirm(v);WeatherData.Place pl=place;hide();if(pl!=null)add(pl);});
      top.addView(cancel);top.addView(new View(c),new LinearLayout.LayoutParams(0,1,1));top.addView(add);
      card.addView(top,new FrameLayout.LayoutParams(-1,Math.round(52*d)));
      addView(card,new FrameLayout.LayoutParams(-1,-1));
    }
    void insets(){
      ((FrameLayout.LayoutParams)card.getLayoutParams()).topMargin=insetTop+Math.round(10*d);card.requestLayout();
      if(page!=null)page.insets(Math.round(44*d),insetBottom);
    }
    void show(WeatherData.Place p){
      place=p;showing=true;
      if(page!=null)card.removeView(page);
      page=new WeatherPage(getContext(),this,p,units);page.insets(Math.round(44*d),insetBottom);card.addView(page,1,new FrameLayout.LayoutParams(-1,-1));
      sky.snapNext=true;sky.setTarget(page.sky);
      WeatherData.Forecast f=WeatherData.cached(getContext(),p);if(f!=null)page.bind(f);
      WeatherData.load(getContext(),p,false,fc->{if(page!=null&&page.place==p){if(fc!=null)page.bind(fc);else page.fail();}});
      insets();setVisibility(VISIBLE);bringToFront();detail.bringToFront();
      float h=card.getHeight()>0?card.getHeight():getRootView().getHeight();
      Spring.on(card,Spring.Y).snapQuiet(h);Spring.to(card,Spring.Y,0,new float[]{0.42f,0.92f});
      activeSky();
    }
    void hide(){
      showing=false;activeSky();
      Spring.on(card,Spring.Y).tune(new float[]{0.36f,1f}).to(card.getHeight(),()->{if(!showing){setVisibility(GONE);if(page!=null){card.removeView(page);page=null;}}});
    }
    @Override public void skyChanged(WeatherPage p){sky.setTarget(p.sky);}
    @Override public void scrolled(WeatherPage p){sky.setScroll(p.progress);}
    @Override public void openDetail(WeatherPage p,int day,int metric){WeatherActivity.this.openDetail(p,day,metric);}
  }
}
