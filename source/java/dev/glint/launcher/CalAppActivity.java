package dev.glint.launcher;

import android.Manifest;
import android.app.Activity;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.time.LocalDate;
import java.util.*;
import java.util.function.Consumer;

/**
 * Calendar, after iPhone's (iOS 26), on Android's calendar provider. Year → Month → Day zoom into each other (tap, or
 * pinch; swipe from the left edge or press back to zoom out), with a List view beside Month/Day; event pages push onto
 * a navigation stack; New/Edit Event and Calendars are card sheets.
 *
 * Launch with {@code new Intent(ctx, CalAppActivity.class)}; optional long extra {@link #EXTRA_TIME} (millis) opens
 * Day view on that day.
 */
public class CalAppActivity extends Activity implements CalStore.Listener {
  static final String EXTRA_TIME="time";
  static final int YEAR=0,MONTH=1,DAY=2,LIST=3;
  static final int REQ_CAL=52;

  CalStore store;float d;int insetTop,insetBottom,insetLeft,insetRight,ime;final Handler h=new Handler(Looper.getMainLooper());
  FrameLayout root,stage,overlay;final ArrayList<CalPage> stack=new ArrayList<>();Home home;CalPage.Sheet sheet;
  Spring nav;CalPage navTop,navBelow;boolean navBusy;

  @Override protected void onCreate(Bundle state){
    super.onCreate(state);CalUi.init(this);StudioMotion.activity(this);d=getResources().getDisplayMetrics().density;store=CalStore.get(this);
    Window w=getWindow();w.setDecorFitsSystemWindows(false);w.setStatusBarColor(Color.TRANSPARENT);w.setNavigationBarColor(Color.TRANSPARENT);
    try{w.setNavigationBarContrastEnforced(false);w.setStatusBarContrastEnforced(false);}catch(Throwable ignored){}
    w.setBackgroundDrawable(new ColorDrawable(0xFF000000));w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING|WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
    WindowManager.LayoutParams lp=w.getAttributes();lp.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;w.setAttributes(lp);
    try{int light=WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;w.getInsetsController().setSystemBarsAppearance(CalUi.dark?0:light,light);}catch(Exception ignored){}
    root=new FrameLayout(this);root.setBackgroundColor(0xFF000000);
    stage=new FrameLayout(this);stage.setBackgroundColor(CalUi.BG);
    stage.setOutlineProvider(new ViewOutlineProvider(){@Override public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),stageRadius);}});
    root.addView(stage,new FrameLayout.LayoutParams(-1,-1));overlay=new FrameLayout(this);root.addView(overlay,new FrameLayout.LayoutParams(-1,-1));
    setContentView(root);
    nav=new Spring(stage,1,this::applyNav,0.0012f);
    home=new Home(this);stack.add(home);stage.addView(home,new FrameLayout.LayoutParams(-1,-1));
    root.setOnApplyWindowInsetsListener((v,in)->{Insets s=in.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());int im=in.getInsets(WindowInsets.Type.ime()).bottom;
      boolean changed=s.top!=insetTop||s.bottom!=insetBottom||im!=ime;insetTop=s.top;insetBottom=s.bottom;insetLeft=s.left;insetRight=s.right;ime=im;
      if(changed){for(CalPage p:stack)p.insets(insetTop,insetBottom);if(sheet!=null)sheet.insets();}return WindowInsets.CONSUMED;});
    int startLevel=getSharedPreferences("cal_app",0).getInt("level",MONTH);int day=CalStore.today();
    if(state!=null){startLevel=state.getInt("level",startLevel);day=state.getInt("day",day);home.listFrom=state.getInt("listFrom",MONTH);}
    long t=getIntent().getLongExtra(EXTRA_TIME,0);if(t>0&&state==null){day=CalStore.dayOf(t);startLevel=DAY;}
    home.insets(0,0);home.start(startLevel,day);
    wasReadable=store.canRead();store.listen(this);
    if(!store.canRead())home.showPermission(true);
    if(Build.VERSION.SDK_INT>=33){android.window.OnBackInvokedCallback cb=this::back;backCallback=cb;
      try{getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,cb);}catch(Exception ignored){}}
  }
  @Override protected void onSaveInstanceState(Bundle out){super.onSaveInstanceState(out);out.putInt("level",home.level);out.putInt("day",home.anchorDay());out.putInt("listFrom",home.listFrom);}
  @Override protected void onNewIntent(Intent i){
    super.onNewIntent(i);setIntent(i);long t=i.getLongExtra(EXTRA_TIME,0);if(t<=0)return;
    while(stack.size()>1){CalPage p=stack.remove(stack.size()-1);stage.removeView(p);p.onRemoved();}
    home.setTranslationX(0);home.covered(0);home.setVisibility(View.VISIBLE);
    if(sheet!=null){overlay.removeView(sheet);sheet=null;stackBehind(0);}
    home.jumpTo(DAY,CalStore.dayOf(t));
  }
  boolean wasReadable;
  @Override protected void onResume(){
    super.onResume();
    boolean can=store.canRead();if(can!=wasReadable||can&&home.permissionShown()){home.showPermission(!can);if(can)store.reloadAll();}wasReadable=can;
    ICloudSync.maybeSync(this,15*60_000L);
    IntentFilter f=new IntentFilter();f.addAction(Intent.ACTION_TIME_TICK);f.addAction(Intent.ACTION_TIME_CHANGED);f.addAction(Intent.ACTION_TIMEZONE_CHANGED);f.addAction(Intent.ACTION_DATE_CHANGED);
    registerReceiver(clock,f,Context.RECEIVER_NOT_EXPORTED);home.invalidateLevels();
  }
  @Override protected void onPause(){try{unregisterReceiver(clock);}catch(Exception ignored){}getSharedPreferences("cal_app",0).edit().putInt("level",home.level==LIST?LIST:home.level).apply();super.onPause();}
  @Override protected void onDestroy(){
    if(Build.VERSION.SDK_INT>=33&&backCallback!=null)try{getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback((android.window.OnBackInvokedCallback)backCallback);}catch(Exception ignored){}
    store.unlisten(this);for(CalPage p:stack)p.onRemoved();super.onDestroy();}
  final BroadcastReceiver clock=new BroadcastReceiver(){@Override public void onReceive(Context c,Intent i){
    if(Intent.ACTION_TIMEZONE_CHANGED.equals(i.getAction())||Intent.ACTION_TIME_CHANGED.equals(i.getAction())){CalText.cache.clear();store.reloadAll();}
    home.invalidateLevels();}};

  @Override public void calChanged(){home.dataChanged();for(CalPage p:stack)if(p instanceof CalEventPage)((CalEventPage)p).refresh();if(sheet instanceof CalCalendars)((CalCalendars)sheet).maybeRebuild();}

  int dp(float v){return Math.round(v*d);}
  CalPage top(){return stack.get(stack.size()-1);}
  void chromeInvalidate(){home.chrome.invalidate();}

  // ---------------------------------------------------------------------------------------------------------------
  // Permission
  void askPermission(){
    SharedPreferences p=getSharedPreferences("cal_app",0);
    boolean asked=p.getBoolean("asked",false);
    if(asked&&!shouldShowRequestPermissionRationale(Manifest.permission.READ_CALENDAR)){
      try{startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.fromParts("package",getPackageName(),null)));}catch(Exception e){banner("Open Settings › Apps › Glint › Permissions");}return;
    }
    p.edit().putBoolean("asked",true).apply();
    requestPermissions(new String[]{Manifest.permission.READ_CALENDAR,Manifest.permission.WRITE_CALENDAR},REQ_CAL);
  }
  @Override public void onRequestPermissionsResult(int code,String[] perms,int[] res){
    super.onRequestPermissionsResult(code,perms,res);if(code!=REQ_CAL)return;
    boolean can=store.canRead();wasReadable=can;home.showPermission(!can);if(can){store.reloadAll();home.dataChanged();}
    if(pendingWrite!=null&&store.canWrite()){Runnable r=pendingWrite;pendingWrite=null;r.run();}else pendingWrite=null;
  }
  Runnable pendingWrite;
  /** Runs an action that changes calendars once write access is granted. */
  void withWrite(Runnable r){if(store.canWrite()){r.run();return;}pendingWrite=r;requestPermissions(new String[]{Manifest.permission.READ_CALENDAR,Manifest.permission.WRITE_CALENDAR},REQ_CAL);}

  // ---------------------------------------------------------------------------------------------------------------
  // Navigation stack: pages push in from the right; the one below parallaxes left and dims.
  void push(CalPage p){
    if(navBusy&&nav.running)nav.snap(nav.target);
    CalPage below=top();stack.add(p);stage.addView(p,new FrameLayout.LayoutParams(-1,-1));p.insets(insetTop,insetBottom);navTop=p;navBelow=below;
    p.setVisibility(View.VISIBLE);navBusy=true;hideKeyboard();
    nav.snapQuiet(0);applyNav(0);
    nav.tune(new float[]{0.42f,1f}).to(1,()->{navBusy=false;if(top()!=p)return;below.setVisibility(View.INVISIBLE);});
    p.onShown();
  }
  void pop(){
    if(stack.size()<2)return;CalPage t=top(),b=stack.get(stack.size()-2);navTop=t;navBelow=b;b.setVisibility(View.VISIBLE);hideKeyboard();navBusy=true;
    nav.snapQuiet(1);nav.tune(new float[]{0.36f,1f}).to(0,()->finishPop(t,b));
  }
  void finishPop(CalPage t,CalPage b){navBusy=false;stack.remove(t);stage.removeView(t);t.onRemoved();b.setTranslationX(0);b.covered(0);b.onShown();}
  void applyNav(float t){
    if(navTop==null)return;float w=stage.getWidth();
    navTop.setTranslationX((1-t)*w);navTop.setTranslationZ(dp(2));if(navBelow!=null){navBelow.setTranslationX(-0.3f*w*t);navBelow.covered(t);}
  }
  void backStart(){if(stack.size()<2)return;CalPage t=top(),b=stack.get(stack.size()-2);nav.stop();navTop=t;navBelow=b;b.setVisibility(View.VISIBLE);hideKeyboard();applyNav(nav.value);}
  void backDrag(float dx){float w=Math.max(1,stage.getWidth());nav.snapQuiet(1-Math.min(1,dx/w));}
  void backRelease(float vx){
    float w=Math.max(1,stage.getWidth());boolean commit=vx>500*d||(nav.value<0.55f&&vx>-250*d);CalPage t=navTop,b=navBelow;
    nav.tune(new float[]{0.34f,1f}).fling(commit?0:1,-vx/w,commit?()->finishPop(t,b):()->{if(b!=null&&top()==t)b.setVisibility(View.INVISIBLE);});
  }

  float stageRadius;
  /** Card stacking: the screen behind a sheet shrinks, rounds its corners and dims, as on iPhone. */
  void stackBehind(float t){
    float w=stage.getWidth();if(w==0)return;t=Math.max(0,Math.min(1.05f,t));
    float s=1-0.07f*t;stage.setPivotX(w/2f);stage.setPivotY(0);stage.setScaleX(s);stage.setScaleY(s);stage.setTranslationY((insetTop+dp(6))*t);
    stageRadius=dp(12)*Math.min(1,t*1.6f);
    if(t>0.001f){if(!stage.getClipToOutline())stage.setClipToOutline(true);stage.invalidateOutline();}else stage.setClipToOutline(false);
    stage.setAlpha(1-(CalUi.dark?0.3f:0.12f)*Math.min(1,t));
  }

  @SuppressWarnings("deprecation")
  @Override public void onBackPressed(){back();}
  Object backCallback;
  /** Back (button, gesture or key): closes the topmost thing; at the top level, leaves like the system would. */
  void back(){
    if(overlay.getChildCount()>0){View v=overlay.getChildAt(overlay.getChildCount()-1);
      if(v instanceof CalUi.Menu){((CalUi.Menu)v).dismiss(null);return;}
      if("alert".equals(v.getTag())){Object c=v.getTag(R.id.rose_slot);if(c instanceof Runnable)((Runnable)c).run();return;}
      if(v instanceof CalPage.Sheet){((CalPage.Sheet)v).requestClose();return;}
      if("banner".equals(v.getTag())){overlay.removeView(v);}
    }
    CalPage t=top();if(t.handleBack())return;
    if(stack.size()>1){pop();return;}
    if(home.back())return;
    if(isTaskRoot())moveTaskToBack(true);else finish();
  }

  // ---------------------------------------------------------------------------------------------------------------
  // Things the views ask for
  void goMonth(int month,RectF from){home.goMonth(month,from);}
  void goDay(int day,RectF from){home.goDay(day,from);}
  void levelScrolled(View v){home.levelScrolled(v);}
  void dayChanged(int day,boolean settled){home.dayChanged(day,settled);}
  void stripPicked(int day,boolean tap){home.stripPicked(day,tap);}
  void toggleList(int day){home.toggleList(day);}
  void listToDay(int day){home.listToDay(day);}
  void openEvent(CalStore.Ev e){push(new CalEventPage(this,e));}
  void openSearch(){CalSearch s=new CalSearch(this);push(s);}
  void openCalendars(){if(sheet!=null)return;new CalCalendars(this).open();}
  void newEvent(long start,long end,boolean allDay){
    if(sheet!=null)return;
    withWrite(()->{
      CalStore.Cal cal=store.defaultCal();
      if(cal==null){CalUi.alert(overlay,"No Calendar for New Events","None of the calendars on this phone accept new events. Calendars that Glint mirrors from iCloud are read-only here; add a Google or phone calendar, or use DAVx5 to edit iCloud calendars on this phone.",new String[]{"OK"},-1,0,null);return;}
      CalStore.Draft dr=new CalStore.Draft();dr.cal=cal.id;dr.start=start;dr.end=end;dr.allDay=allDay;dr.alert=-1000;
      new CalEdit(this,dr,null).open();
    });
  }
  void editEvent(CalStore.Draft d,CalStore.Ev ev){if(sheet!=null)return;withWrite(()->new CalEdit(this,d,ev).open());}

  /** Day view drag: asks about repeating events, then saves. done(false) if it was cancelled or failed. */
  void moveEvent(CalStore.Ev ev,long begin,long end,Consumer<Boolean> done){
    withWrite(()->{
      Runnable[] run=new Runnable[1];
      java.util.function.IntConsumer go=scope->store.move(ev,begin,end,scope,err->{if(err!=null){alert("Couldn't Move Event",err);done.accept(false);}else{Haptics.confirm(stage);done.accept(true);}});
      if(ev.recurring){
        CalUi.actionSheet(overlay,"This is a repeating event.",new String[]{"Save for This Event Only","Save for Future Events"},-1,insetBottom,i->{if(i<0){done.accept(false);return;}go.accept(i==0?CalStore.THIS:CalStore.FUTURE);});
      }else go.accept(CalStore.ALL);
    });
    if(!store.canWrite()&&pendingWrite!=null){/* asked for permission; the drop snaps back until it is granted */done.accept(false);}
  }
  void alert(String title,String message){CalUi.alert(overlay,title,message,new String[]{"OK"},-1,0,null);}
  void hideKeyboard(){View f=getCurrentFocus();if(f!=null){getSystemService(InputMethodManager.class).hideSoftInputFromWindow(f.getWindowToken(),0);f.clearFocus();}}

  /** A short note in a capsule under the bar (iPhone-style HUD), for things like read-only calendars. */
  void banner(String text){
    for(int i=overlay.getChildCount()-1;i>=0;i--)if("banner".equals(overlay.getChildAt(i).getTag()))overlay.removeViewAt(i);
    TextView t=CalUi.text(this,text,14,560,CalUi.LABEL);t.setTag("banner");t.setGravity(Gravity.CENTER);t.setPadding(dp(18),dp(11),dp(18),dp(11));t.setBackground(CalUi.glass(this,22));t.setElevation(dp(8));t.setMaxWidth(stage.getWidth()-dp(48));
    FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL);lp.topMargin=insetTop+dp(60);overlay.addView(t,lp);
    t.announceForAccessibility(text);
    Spring s=new Spring(t,0,v->{t.setAlpha(Math.max(0,Math.min(1,v)));t.setTranslationY((1-v)*-dp(16));float sc=0.9f+0.1f*v;t.setScaleX(sc);t.setScaleY(sc);},0.002f).tune(new float[]{0.36f,0.8f});
    s.snapQuiet(0);s.to(1);t.postDelayed(()->s.tune(new float[]{0.3f,1f}).to(0,()->overlay.removeView(t)),2200);
  }

  // ===============================================================================================================
  /**
   * The root page: the zoom levels (Year, Month, Day, List) under one bar whose height and contents follow the level,
   * and the floating Today / Calendars buttons. Pinch and the left-edge swipe drive the zoom interactively.
   */
  static final class Home extends CalPage {
    final CalYear yearV;final CalMonth monthV;final CalDay dayV;final CalList listV;final View[] views;final Levels levels;
    final Bar chrome;final FrameLayout navRow;final LinearLayout back,rightGroup;final ImageView listBtn,searchBtn,addBtn;final CalMonth.Header weekHeader;final CalDay.Strip strip;
    final FrameLayout toolbar;final TextView todayBtn,calsBtn;FrameLayout permission;
    int level=MONTH,listFrom=MONTH;final float[] weight=new float[4];boolean listShownOn;final TextView centerTitle;boolean centerOn;
    final Spring zoom,fade;int zOuter,zInner;RectF zR,zF;boolean zoomBusy;int fadeFrom,fadeTo;

    Home(CalAppActivity a){
      super(a);setBackgroundColor(CalUi.BG);
      levels=new Levels(this);addView(levels,new LayoutParams(-1,-1));
      yearV=new CalYear(a);monthV=new CalMonth(a);dayV=new CalDay(a);listV=new CalList(a);views=new View[]{yearV,monthV,dayV,listV};
      for(View v:views){levels.addView(v,new LayoutParams(-1,-1));v.setVisibility(INVISIBLE);v.setPivotX(0);v.setPivotY(0);}
      chrome=new Bar(a,levels);chrome.material(1);chrome.setClipChildren(true);
      navRow=new FrameLayout(a);
      back=CalUi.backButton(a,String.valueOf(java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)),a::back);navRow.addView(back,new LayoutParams(-2,dp(NAV),Gravity.START|Gravity.CENTER_VERTICAL));
      rightGroup=new LinearLayout(a);rightGroup.setGravity(Gravity.CENTER_VERTICAL);
      listBtn=CalUi.glassIcon(a,"list",CalUi.LABEL,"List view",()->toggleList(Integer.MIN_VALUE));
      searchBtn=CalUi.glassIcon(a,"search",CalUi.LABEL,"Search",a::openSearch);
      addBtn=CalUi.glassIcon(a,"plus",CalUi.RED,"New event",this::add);
      LinearLayout.LayoutParams bl=new LinearLayout.LayoutParams(dp(44),dp(44));bl.leftMargin=dp(8);
      rightGroup.addView(listBtn,new LinearLayout.LayoutParams(bl));rightGroup.addView(searchBtn,new LinearLayout.LayoutParams(bl));rightGroup.addView(addBtn,new LinearLayout.LayoutParams(bl));
      LayoutParams rl=new LayoutParams(-2,dp(NAV),Gravity.END|Gravity.CENTER_VERTICAL);rl.rightMargin=dp(12);navRow.addView(rightGroup,rl);
      centerTitle=CalUi.text(a,"",17,640,CalUi.LABEL);centerTitle.setGravity(Gravity.CENTER);centerTitle.setSingleLine();centerTitle.setAlpha(0);
      centerTitle.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
      navRow.addView(centerTitle,0,new LayoutParams(-2,dp(NAV),Gravity.CENTER));
      centerTitle.setOnClickListener(v->scrollTop());
      chrome.addView(navRow,new LayoutParams(-1,dp(NAV)));
      weekHeader=new CalMonth.Header(a);chrome.addView(weekHeader,new LayoutParams(-1,dp(26)));
      strip=new CalDay.Strip(a);chrome.addView(strip,new LayoutParams(-1,strip.height()));
      addView(chrome,new LayoutParams(-1,dp(NAV)));
      toolbar=new FrameLayout(a);
      todayBtn=CalUi.glassText(a,"Today",CalUi.RED,this::today);calsBtn=CalUi.glassText(a,"Calendars",CalUi.RED,a::openCalendars);
      LayoutParams tl=new LayoutParams(-2,dp(44),Gravity.START|Gravity.CENTER_VERTICAL);tl.leftMargin=dp(16);toolbar.addView(todayBtn,tl);
      toolbar.addView(calsBtn,new LayoutParams(-2,dp(44),Gravity.CENTER));
      addView(toolbar,new LayoutParams(-1,dp(60),Gravity.BOTTOM));
      addView(dim,new LayoutParams(-1,-1));
      zoom=new Spring(this,0,this::applyZoom,0.0015f);fade=new Spring(this,0,this::applyFade,0.002f);
    }
    float navH(){return insetTop+dp(NAV);}
    float chromeH(int l){return navH()+(l==MONTH?dp(26):l==DAY?strip.height():0);}
    float bottomPad(){return insetBottom+dp(66);}
    @Override void insets(int top,int bottom){
      insetTop=top;insetBottom=bottom;
      ((LayoutParams)navRow.getLayoutParams()).topMargin=top;((LayoutParams)weekHeader.getLayoutParams()).topMargin=(int)navH();((LayoutParams)strip.getLayoutParams()).topMargin=(int)navH();
      LayoutParams tl=(LayoutParams)toolbar.getLayoutParams();tl.bottomMargin=bottom;toolbar.setLayoutParams(tl);
      yearV.insets(chromeH(YEAR),bottomPad());monthV.insets(chromeH(MONTH),bottomPad());dayV.insets(chromeH(DAY),bottomPad());listV.insets(chromeH(LIST),bottomPad());
      navRow.setPadding(a.insetLeft,0,a.insetRight,0);
      if(permission!=null)permission.setPadding(dp(32),top+dp(40),dp(32),bottom+dp(40));
      applyChrome();requestLayout();
    }
    void invalidateLevels(){for(View v:views)v.invalidate();strip.invalidate();weekHeader.invalidate();}
    void dataChanged(){dayV.dataChanged();listV.dataChanged();invalidateLevels();}
    int anchorDay(){switch(level){case DAY:return dayV.day();case LIST:return listV.topDay();case MONTH:{int m=monthV.topMonth();int t=CalStore.today();return CalStore.monthOf(t)==m?t:CalStore.firstDay(m);}default:return CalStore.today();}}

    void start(int l,int day){
      if(l==LIST){listFrom=MONTH;}
      level=l;for(int i=0;i<4;i++){views[i].setVisibility(i==l?VISIBLE:INVISIBLE);views[i].setAlpha(1);weight[i]=i==l?1:0;}
      int m=CalStore.monthOf(day);
      yearV.showYear(LocalDate.ofEpochDay(day).getYear(),false);monthV.showMonth(m);dayV.show(day);dayV.scrollToWorkday(day);strip.select(day,false);
      if(l==LIST){listV.scrollToDay(day,false);}
      labels();applyChrome();post(this::title);
    }
    void jumpTo(int l,int day){zoom.stop();fade.stop();zoomBusy=false;for(View v:views){v.setTranslationX(0);v.setTranslationY(0);v.setScaleX(1);v.setScaleY(1);}start(l,day);}

    // ---- chrome -------------------------------------------------------------------------------------------------
    void applyChrome(){
      float hgt=0;for(int i=0;i<4;i++)hgt+=weight[i]*chromeH(i);
      LayoutParams lp=(LayoutParams)chrome.getLayoutParams();int ih=Math.round(hgt);if(lp.height!=ih){lp.height=ih;chrome.setLayoutParams(lp);}
      weekHeader.setAlpha(weight[MONTH]);weekHeader.setVisibility(weight[MONTH]>0.01f?VISIBLE:INVISIBLE);
      strip.setAlpha(weight[DAY]);strip.setVisibility(weight[DAY]>0.01f?VISIBLE:INVISIBLE);
      float backA=weight[MONTH]+weight[DAY];back.setAlpha(backA);back.setVisibility(backA>0.02f?VISIBLE:INVISIBLE);
      float listA=1-weight[YEAR];listBtn.setAlpha(listA);listBtn.setVisibility(listA>0.02f?VISIBLE:GONE);
      boolean listOn=weight[LIST]>0.5f;
      if(listOn!=listShownOn){listShownOn=listOn;listBtn.setBackground(listOn?CalUi.round(CalUi.RED,dp(22)):CalUi.glass(a,22));((CalUi.Icon)listBtn.getDrawable()).color(listOn?0xFFFFFFFF:CalUi.LABEL);
        listBtn.setContentDescription(listOn?"List view, on":"List view");}
      chrome.invalidate();
    }
    /** Back button label: the year in Month view, the month in Day view. */
    void labels(){
      String text;if(weight[DAY]>weight[MONTH]||level==DAY)text=CalText.monthName(CalStore.monthOf(dayV.day()));else text=String.valueOf(Math.floorDiv(monthV.topMonth(),12));
      if(level==DAY&&weight[MONTH]>weight[DAY])text=String.valueOf(Math.floorDiv(monthV.topMonth(),12));
      TextView t=CalUi.backLabel(back);if(!t.getText().toString().equals(text)){t.setText(text);back.setContentDescription("Back to "+text);back.post(back::requestLayout);}   // may change mid-layout, when a re-measure is dropped
    }
    void levelScrolled(View v){if(v==monthV&&(level==MONTH||zoomBusy))labels();if(v==views[level]&&!zoomBusy)title();}
    /** The large inline title (year or month) collapses into a small centred one once it scrolls under the bar. */
    void title(){
      String text=null;boolean on=false;
      if(level==YEAR){int y=yearV.yearAtTop();text=String.valueOf(y);on=yearV.screen(yearV.yearTop(y))+yearV.titleH*0.55f<yearV.padTop;}
      else if(level==MONTH){int m=monthV.topMonth();text=CalText.monthName(m);on=monthV.screen(monthV.top(m))+monthV.titleH*0.6f<monthV.padTop;}
      if(text!=null&&!text.contentEquals(centerTitle.getText()))centerTitle.setText(text);
      if(on!=centerOn){centerOn=on;Spring.to(centerTitle,Spring.ALPHA,on?1:0,Spring.SNAPPY);}
    }
    void scrollTop(){if(level==YEAR)yearV.showYear(yearV.yearAtTop(),true);else if(level==MONTH)monthV.scrollToMonth(monthV.topMonth());}
    void dayChanged(int day,boolean settled){strip.select(day,true);labels();a.store.ensureDays(day-3,day+3);dayV.bounds();}
    void stripPicked(int day,boolean tap){if(tap)dayV.go(day);else{dayV.show(day);}labels();}

    // ---- zoom ---------------------------------------------------------------------------------------------------
    void goMonth(int month,RectF from){
      if(zoomBusy||level!=YEAR)return;monthV.showMonth(month);
      beginZoom(YEAR,MONTH,from,monthV.blockRect(month));runZoom(0,1,0);
    }
    void goDay(int day,RectF from){
      if(zoomBusy||level!=MONTH)return;dayV.show(day);dayV.scrollToWorkday(day);strip.select(day,false);
      beginZoom(MONTH,DAY,from,stripRow());runZoom(0,1,0);
    }
    RectF stripRow(){float t=navH()+strip.lettersH;return new RectF(0,t,getWidth(),t+strip.numsH);}
    /** Prepares the zoom out of the current level (Month → Year or Day → Month). */
    boolean prepareOut(){
      if(level==MONTH){int m=monthV.topMonth();yearV.showYear(Math.floorDiv(m,12),false);yearV.ensureMonthVisible(m);beginZoom(YEAR,MONTH,yearV.monthRect(m),monthV.blockRect(m));return true;}
      if(level==DAY){int day=dayV.day();int m=CalStore.monthOf(day);if(Math.abs(monthV.topMonth()-m)>1)monthV.showMonth(m);monthV.ensureDayVisible(day);beginZoom(MONTH,DAY,monthV.rowRect(day),stripRow());return true;}
      return false;
    }
    /** Prepares the zoom into whatever is under a point (pinch). */
    boolean prepareIn(float x,float y){
      if(level==YEAR){int m=yearV.monthAt(x,y);if(m<0)m=yearV.monthAt(getWidth()/2f,getHeight()/2f);if(m<0)return false;RectF r=yearV.monthRect(m);monthV.showMonth(m);beginZoom(YEAR,MONTH,r,monthV.blockRect(m));return true;}
      if(level==MONTH){int day=monthV.dayAt(x,y);if(day==Integer.MIN_VALUE){int m=monthV.topMonth();int t=CalStore.today();day=CalStore.monthOf(t)==m?t:CalStore.firstDay(m);}
        RectF r=monthV.rowRect(day);dayV.show(day);dayV.scrollToWorkday(day);strip.select(day,false);beginZoom(MONTH,DAY,r,stripRow());return true;}
      return false;
    }
    void zoomOut(){if(zoomBusy)return;if(prepareOut())runZoom(1,0,0);}
    void beginZoom(int outer,int inner,RectF r,RectF f){
      zoomBusy=true;centerOn=false;Spring.to(centerTitle,Spring.ALPHA,0,Spring.SNAPPY);zOuter=outer;zInner=inner;zR=new RectF(r);zF=new RectF(f);if(zR.width()<1)zR.right=zR.left+1;if(zF.width()<1)zF.right=zF.left+1;
      views[outer].setVisibility(VISIBLE);views[inner].setVisibility(VISIBLE);levels.bringChildToFront(views[inner]);
      a.hideKeyboard();
    }
    void runZoom(float from,float to,float velocity){
      zoom.snapQuiet(from);zoom.velocity=velocity;boolean in=to>from;
      zoom.tune(in?new float[]{0.5f,0.88f}:new float[]{0.44f,0.94f}).to(to,()->endZoom(to>0.5f));
    }
    void applyZoom(float t){
      if(zR==null)return;View in=views[zInner],out=views[zOuter];
      float ml=zR.left+(zF.left-zR.left)*t,mt=zR.top+(zF.top-zR.top)*t,mw=zR.width()+(zF.width()-zR.width())*t;
      float si=mw/zF.width();in.setScaleX(si);in.setScaleY(si);in.setTranslationX(ml-zF.left*si);in.setTranslationY(mt-zF.top*si);
      float so=mw/zR.width();out.setScaleX(so);out.setScaleY(so);out.setTranslationX(ml-zR.left*so);out.setTranslationY(mt-zR.top*so);
      float u=Math.max(0,Math.min(1,t));in.setAlpha(Math.min(1,u/0.55f));out.setAlpha(1-Math.max(0,Math.min(1,(u-0.08f)/0.62f)));
      for(int i=0;i<4;i++)weight[i]=0;weight[zInner]=u;weight[zOuter]=1-u;applyChrome();labels();
    }
    void endZoom(boolean toInner){
      int keep=toInner?zInner:zOuter,drop=toInner?zOuter:zInner;
      for(View v:views){v.setScaleX(1);v.setScaleY(1);v.setTranslationX(0);v.setTranslationY(0);v.setAlpha(1);}
      views[drop].setVisibility(INVISIBLE);level=keep;zoomBusy=false;zR=null;
      for(int i=0;i<4;i++)weight[i]=i==keep?1:0;applyChrome();labels();title();
      if(keep==DAY)strip.select(dayV.day(),false);
    }

    // ---- list ---------------------------------------------------------------------------------------------------
    void toggleList(int day){
      if(zoomBusy)return;
      if(level==LIST){int dd=day!=Integer.MIN_VALUE?day:listV.topDay();int to=listFrom==DAY?DAY:MONTH;
        if(to==DAY){dayV.show(dd);dayV.scrollToWorkday(dd);strip.select(dd,false);}else monthV.showMonth(CalStore.monthOf(dd));
        crossfade(LIST,to);return;}
      if(level==YEAR)return;
      listFrom=level;int dd=day!=Integer.MIN_VALUE?day:anchorDay();listV.rebuild();listV.scrollToDay(dd,false);crossfade(level,LIST);Haptics.tick(this);
    }
    void listToDay(int day){if(level!=LIST||zoomBusy)return;listFrom=DAY;dayV.show(day);dayV.scrollToWorkday(day);strip.select(day,false);crossfade(LIST,DAY);}
    void crossfade(int from,int to){
      zoomBusy=true;centerOn=false;Spring.to(centerTitle,Spring.ALPHA,0,Spring.SNAPPY);fadeFrom=from;fadeTo=to;views[to].setVisibility(VISIBLE);views[to].setAlpha(0);levels.bringChildToFront(views[to]);
      fade.snapQuiet(0);fade.tune(new float[]{0.34f,1f}).to(1,()->{views[fadeFrom].setVisibility(INVISIBLE);views[fadeFrom].setAlpha(1);views[fadeTo].setAlpha(1);views[fadeTo].setScaleX(1);views[fadeTo].setScaleY(1);views[fadeTo].setPivotX(0);views[fadeTo].setPivotY(0);level=fadeTo;zoomBusy=false;
        for(int i=0;i<4;i++)weight[i]=i==fadeTo?1:0;applyChrome();labels();title();});
    }
    void applyFade(float t){
      View in=views[fadeTo];float u=Math.max(0,Math.min(1,t));in.setAlpha(u);float s=0.985f+0.015f*u;in.setPivotX(getWidth()/2f);in.setPivotY(getHeight()/3f);in.setScaleX(s);in.setScaleY(s);
      for(int i=0;i<4;i++)weight[i]=0;weight[fadeTo]=u;weight[fadeFrom]=1-u;applyChrome();
      if(u>=1){in.setPivotX(0);in.setPivotY(0);}
    }

    // ---- actions ------------------------------------------------------------------------------------------------
    void today(){
      Haptics.tick(this);int t=CalStore.today();
      switch(level){
        case YEAR:yearV.showYear(LocalDate.ofEpochDay(t).getYear(),true);break;
        case MONTH:{int m=CalStore.monthOf(t);if(Math.abs(monthV.topMonth()-m)>18)monthV.showMonth(m+(monthV.topMonth()>m?2:-2));monthV.scrollToMonth(m);break;}
        case DAY:dayV.go(t);h(()->dayV.scrollToWorkday(t,true));break;
        case LIST:listV.scrollToDay(t,true);break;
      }
    }
    void h(Runnable r){postDelayed(r,280);}
    void add(){
      int day=level==DAY?dayV.day():CalStore.today();int min;
      if(day==CalStore.today()){min=CalStore.minuteOf(System.currentTimeMillis());min=Math.min(23*60,(min/60+1)*60);}else min=9*60;
      long s=CalStore.at(day,min);a.newEvent(s,s+3600000L,false);
    }
    boolean back(){
      if(zoomBusy)return true;
      if(level==LIST){toggleList(Integer.MIN_VALUE);return true;}
      if(level==MONTH||level==DAY){zoomOut();return true;}
      return false;
    }

    // ---- permission ---------------------------------------------------------------------------------------------
    boolean permissionShown(){return permission!=null&&permission.getParent()!=null;}
    void showPermission(boolean on){
      if(!on){if(permission!=null){removeView(permission);permission=null;}toolbar.setVisibility(VISIBLE);rightGroup.setVisibility(VISIBLE);return;}
      if(permissionShown())return;
      permission=new FrameLayout(a);permission.setBackgroundColor(CalUi.BG);permission.setClickable(true);
      LinearLayout col=new LinearLayout(a);col.setOrientation(LinearLayout.VERTICAL);col.setGravity(Gravity.CENTER_HORIZONTAL);
      View icon=new View(a){final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG),tp=CalUi.paint(a,11,700,0xFFFFFFFF),np=CalUi.paint(a,34,300,0xFF1C1C1E);
        @Override protected void onDraw(Canvas c){float w=getWidth();Path sq=Squircle.path(new RectF(0,0,w,w),w*0.225f);p.setColor(0xFFFFFFFF);c.drawPath(sq,p);
          p.setColor(0x1A000000);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(Math.max(1,d*0.6f));c.drawPath(sq,p);p.setStyle(Paint.Style.FILL);
          LocalDate t=LocalDate.now();String wd=t.getDayOfWeek().getDisplayName(java.time.format.TextStyle.SHORT,Locale.getDefault()).toUpperCase(Locale.getDefault());
          tp.setColor(CalUi.RED);tp.setTextAlign(Paint.Align.CENTER);tp.setTextSize(w*0.15f);c.drawText(wd,w/2f,w*0.3f,tp);
          np.setTextAlign(Paint.Align.CENTER);np.setTextSize(w*0.5f);c.drawText(String.valueOf(t.getDayOfMonth()),w/2f,w*0.8f,np);}};
      col.addView(icon,new LinearLayout.LayoutParams(dp(84),dp(84)));
      TextView title=CalUi.text(a,"Calendar Access",28,700,CalUi.LABEL);title.setGravity(Gravity.CENTER);title.setPadding(0,dp(22),0,dp(10));col.addView(title);
      boolean denied=a.getSharedPreferences("cal_app",0).getBoolean("asked",false)&&!a.shouldShowRequestPermissionRationale(Manifest.permission.READ_CALENDAR);
      TextView msg=CalUi.text(a,"Glint shows the calendars already on this phone (iCloud, Google, Samsung and others) and lets you add and change events. Your calendars stay on this phone."+(denied?"\n\nCalendar access is turned off for Glint. Turn it on in Settings › Permissions › Calendar.":""),16,430,CalUi.LABEL2);
      msg.setGravity(Gravity.CENTER);msg.setLineSpacing(0,1.2f);col.addView(msg);
      TextView btn=CalUi.text(a,denied?"Open Settings":"Allow Calendar Access",17,620,0xFFFFFFFF);btn.setGravity(Gravity.CENTER);btn.setBackground(CalUi.round(CalUi.RED,dp(26)));
      btn.setOnClickListener(v->a.askPermission());StudioMotion.press(btn,0.97f);
      LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-1,dp(52));bp.topMargin=dp(30);col.addView(btn,bp);
      permission.addView(col,new LayoutParams(-1,-2,Gravity.CENTER));
      permission.setPadding(dp(32),insetTop+dp(40),dp(32),insetBottom+dp(40));
      addView(permission,indexOfChild(dim),new LayoutParams(-1,-1));toolbar.setVisibility(GONE);rightGroup.setVisibility(INVISIBLE);back.setVisibility(INVISIBLE);
    }
    @Override void covered(float t){super.covered(t);}
  }

  // ===============================================================================================================
  /** Holds the zoom levels; owns the gestures that move between them (pinch, and the left-edge swipe back). */
  static final class Levels extends FrameLayout {
    final Home h;final int slop;int mode;float downX,downY,span0,t,lastT;long lastTime;float tv;boolean decided;int dir;VelocityTracker vt;
    static final int NONE=0,EDGE=1,EDGE_ON=2,PINCH=3,SPENT=4;
    Levels(Home h){super(h.getContext());this.h=h;slop=ViewConfiguration.get(h.getContext()).getScaledTouchSlop();setMotionEventSplittingEnabled(false);}
    static float span(MotionEvent e){if(e.getPointerCount()<2)return 1;float dx=e.getX(0)-e.getX(1),dy=e.getY(0)-e.getY(1);return (float)Math.hypot(dx,dy);}
    @Override public boolean onInterceptTouchEvent(MotionEvent e){
      if(h.zoomBusy&&mode!=EDGE_ON&&mode!=PINCH)return e.getActionMasked()==MotionEvent.ACTION_DOWN&&(h.zoom.running||h.fade.running);
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN:downX=e.getX();downY=e.getY();mode=(h.level==MONTH||h.level==DAY)&&downX<h.dp(22)?EDGE:NONE;if(vt!=null)vt.recycle();vt=VelocityTracker.obtain();vt.addMovement(e);return false;
        case MotionEvent.ACTION_POINTER_DOWN:if(h.level!=LIST&&e.getPointerCount()==2&&mode!=EDGE_ON){mode=PINCH;span0=Math.max(1,span(e));decided=false;return true;}return false;
        case MotionEvent.ACTION_MOVE:{
          if(vt!=null)vt.addMovement(e);
          if(mode==EDGE){float dx=e.getX()-downX,dy=e.getY()-downY;
            if(dx>slop&&dx>Math.abs(dy)*1.2f){if(h.prepareOut()){mode=EDGE_ON;downX=e.getX();h.zoom.snapQuiet(1);return true;}mode=NONE;}
            else if(Math.abs(dy)>slop*2||dx<-slop)mode=NONE;}
          return false;
        }
      }
      return false;
    }
    @Override public boolean onTouchEvent(MotionEvent e){
      if(vt!=null)vt.addMovement(e);
      int act=e.getActionMasked();
      if(mode==EDGE_ON){
        float w=Math.max(1,getWidth());
        if(act==MotionEvent.ACTION_MOVE){float p=Math.max(0,Math.min(1,(e.getX()-downX)/w));h.zoom.snapQuiet(1-p);}
        else if(act==MotionEvent.ACTION_UP||act==MotionEvent.ACTION_CANCEL){
          float vx=0;if(vt!=null){vt.computeCurrentVelocity(1000);vx=vt.getXVelocity();}float p=1-h.zoom.value;
          boolean commit=act==MotionEvent.ACTION_UP&&(vx>500*h.d||(p>0.4f&&vx>-250*h.d));
          mode=NONE;h.runZoom(h.zoom.value,commit?0:1,-vx/w);if(commit)Haptics.tick(this);
        }
        return true;
      }
      if(mode==PINCH){
        if(act==MotionEvent.ACTION_MOVE&&e.getPointerCount()>=2){
          float s=span(e)/span0;float cx=(e.getX(0)+e.getX(1))/2f,cy=(e.getY(0)+e.getY(1))/2f;
          if(!decided){
            if(s>1.06f&&h.level<DAY&&h.prepareIn(cx,cy)){decided=true;dir=1;h.zoom.snapQuiet(0);Haptics.tick(this);}
            else if(s<0.94f&&(h.level==MONTH||h.level==DAY)&&h.prepareOut()){decided=true;dir=-1;h.zoom.snapQuiet(1);Haptics.tick(this);}
            span0=decided?span0*(dir>0?1.06f:0.94f):span0;
          }
          if(decided){
            float nt=dir>0?Math.max(0,Math.min(1.08f,(s-1)/1.1f)):Math.max(-0.08f,Math.min(1,1-(1-s)/0.5f));
            long now=SystemClock.uptimeMillis();if(lastTime>0&&now>lastTime)tv=tv*0.5f+0.5f*(nt-lastT)*1000f/(now-lastTime);lastT=nt;lastTime=now;
            h.zoom.snapQuiet(nt);
          }
          return true;
        }
        if(act==MotionEvent.ACTION_POINTER_UP||act==MotionEvent.ACTION_UP||act==MotionEvent.ACTION_CANCEL){
          if(decided){float v=act==MotionEvent.ACTION_CANCEL?0:tv;boolean in;
            if(dir>0)in=h.zoom.value>0.3f&&v>-1.5f||v>2f;else in=!(h.zoom.value<0.7f&&v<1.5f||v<-2f);
            h.runZoom(h.zoom.value,in?1:0,v);}
          decided=false;tv=0;lastTime=0;mode=act==MotionEvent.ACTION_POINTER_UP?SPENT:NONE;return true;
        }
        return true;
      }
      if(mode==SPENT){if(act==MotionEvent.ACTION_UP||act==MotionEvent.ACTION_CANCEL)mode=NONE;return true;}
      return act==MotionEvent.ACTION_DOWN;
    }
  }
}
