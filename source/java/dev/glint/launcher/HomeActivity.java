package dev.glint.launcher;

import android.Manifest;
import android.app.*;
import android.appwidget.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;

/**
 * Glint 5 "Daylight" Home: pages of apps like iPhone's, the Smart Stack on the first, the Today View to its left
 * and the App Library after the last. Swipe sideways anywhere to turn pages, pull down to search, hold an icon
 * for actions or to rearrange (hold it at the screen's edge to carry it to another page).
 */
public class HomeActivity extends Activity implements Host, AppGrid.Host, LiveHub.Listener {
  GestureStage stage;FrameLayout root,overlays;LinearLayout column,dock,editBar;
  DaylightView daylight;IslandView island;StackPager stack;Dots dots;AppGrid grid;View searchPill;
  HomePager pager;final ArrayList<AppGrid> grids=new ArrayList<>();int stackHome;LinearLayout page0;FrameLayout stackFrame,pillRow;Dots pageDots;
  TodayView todayView;View todayScrim;LaunchCard launchCard;String launchingPkg;float homePos;boolean editingHome;int pitch;
  Today.TodayPage today;Today.AssistantsPage assistants;Today.InboxPage inbox;
  GlintWidgets.LightPage lightPage;GlintWidgets.MusicPage music;GlintWidgets.FocusPage focusPage;GlintWidgets.MemoriesPage memories;Widgets widgets;
  final HashMap<String,View> pageViews=new HashMap<>();ArrayList<String> stackPages=new ArrayList<>();
  final Handler handler=new Handler(Looper.getMainLooper());
  final ExecutorService io=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"Glint io");t.setPriority(Thread.NORM_PRIORITY-1);return t;});
  final ArrayList<Overlay> open=new ArrayList<>();
  final ArrayList<Dialog> dialogs=new ArrayList<>();
  LiveHub hub;CalendarFeed calendar;StudioTools tools;
  volatile List<Host.App> apps=new ArrayList<>();
  List<CalendarFeed.Event> events=new ArrayList<>();CalendarFeed.Status calStatus;
  SharedPreferences prefs,usage;
  HomeHistory homeHistory;
  HomeInstalls homeInstalls;
  float launchFocus=1,revealFocus=1;Spring launchSpring;boolean launched;long launchedAt;
  /** Coming back from an app: 0 = just back (small, blurred, dimmed), 1 = landed. See {@link #land()}. */
  float landFocus=1;Spring landSpring;long landStartedAt;boolean awayInApp;View landScrim;
  boolean revealPending,resumed,started;long preparedAt,userPresentAt;
  int stackPageSaved;
  // ---- Window shape: one page on a phone-width window, a spread of two on a wide one, the fold or hinge between ----
  Posture posture;Posture.Fold fold;float hingeAngle=Float.NaN;int touchedPage,insetLeft,insetRight;Bundle restoring;View islandSpace;
  /** The page grid's row count, decided once from a whole-screen window and kept, so a resize never moves an icon. */
  static final String GRID_ROWS="home_rows_v1";


  // ============================================================================================
  // Lifecycle
  // ============================================================================================

  @Override public void onCreate(Bundle b){
    super.onCreate(b);
    prefs=getSharedPreferences("studio",0);usage=getSharedPreferences("usage",0);homeInstalls=new HomeInstalls(this);
    hub=LiveHub.get(this);calendar=new CalendarFeed(this);tools=new StudioTools(this,dialogs);
    Window w=getWindow();w.setDecorFitsSystemWindows(false);w.setStatusBarColor(Color.TRANSPARENT);w.setNavigationBarColor(Color.TRANSPARENT);
    w.setNavigationBarContrastEnforced(false);
    if(getIntent().getBooleanExtra("export_icons",false))exportIcons();
    stackPageSaved=b!=null?b.getInt("stack",prefs.getInt("stack_page",0)):prefs.getInt("stack_page",0);
    build();
    posture=new Posture(this,new Posture.Listener(){
      @Override public void fold(Posture.Fold f){fold=f;foldChanged();}
      @Override public void angle(float degrees){hingeAngle=degrees;applyHinge();}
    });
    applyOrientation();
    // A wallpaper changed outside Glint (Android's picker, Daylight chosen as the live wallpaper) is settled as it
    // happens, while Home is out of sight, so the first frame back already shows the right backdrop.
    wallpaperColors=(colors,which)->{if((which&android.app.WallpaperManager.FLAG_SYSTEM)!=0&&!destroying)syncBackdrop();};
    try{android.app.WallpaperManager.getInstance(this).addOnColorsChangedListener(wallpaperColors,handler);}catch(RuntimeException ignored){}
    restoring=b;
    homeHistory=new HomeHistory(this);homeHistory.changed=this::updateHistoryButtons;
    homeDrag=new HomeDrag(this);
    loadApps();
    IntentFilter f=new IntentFilter();f.addAction(Intent.ACTION_SCREEN_OFF);f.addAction(Intent.ACTION_USER_PRESENT);f.addAction(Intent.ACTION_TIME_CHANGED);f.addAction(Intent.ACTION_TIMEZONE_CHANGED);f.addAction(Intent.ACTION_DATE_CHANGED);
    registerReceiver(system,f,Context.RECEIVER_NOT_EXPORTED);
    IntentFilter pk=new IntentFilter();for(String a:new String[]{Intent.ACTION_PACKAGE_ADDED,Intent.ACTION_PACKAGE_REMOVED,Intent.ACTION_PACKAGE_CHANGED,Intent.ACTION_PACKAGE_REPLACED})pk.addAction(a);pk.addDataScheme("package");
    registerReceiver(packages,pk,Context.RECEIVER_NOT_EXPORTED);
    hub.add(this);handler.postDelayed(hub::ensureBound,1200);
    AppMirror.listen(mirrorListener);
    // A cheap safety net for Glint's alarms: re-arm them every time Home starts.
    try{ClockSchedule.scheduleAll(getApplicationContext(),ClockSchedule.MODE_NORMAL);}catch(Throwable t){android.util.Log.w("GlintClock","re-arm failed",t);}
    calendar.start((list,st)->{events=list;calStatus=st;today.update(list,st,light());updateIsland(false);});
    if(locked())prepareReveal();
    if(b==null)handler.postDelayed(()->shortcut(getIntent().getAction()),400);
    // A recreated Home (a size change it couldn't absorb, or a display-size change) returns to where you were.
    // A recreation (display size, font size) comes back as it was on its first frame: page, Today, edit mode and any
    // open Search, Library or folder are restored before anything is drawn, with no entrance animation.
    if(b!=null)root.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener(){@Override public boolean onPreDraw(){
      root.getViewTreeObserver().removeOnPreDrawListener(this);restoreState(b);return false;}});
  }

  final BroadcastReceiver system=new BroadcastReceiver(){public void onReceive(Context c,Intent i){
    String a=i.getAction();if(a==null)return;
    switch(a){
      // Only prepare the unlock reveal while Home is visible. Ordinary app returns restore Home immediately.
      case Intent.ACTION_SCREEN_OFF:if(started){closeAll(false);if(grid!=null)setEditing(false);prepareReveal();}break;
      case Intent.ACTION_USER_PRESENT:userPresentAt=SystemClock.uptimeMillis();handler.post(HomeActivity.this::reveal);break;
      case Intent.ACTION_TIMEZONE_CHANGED:{Context app=getApplicationContext();if(ICloudSync.connected(app))try{ICloudSync.SYNC.execute(()->ICloudSync.syncNow(app,false));}catch(Exception ignored){}if(resumed)refreshAll(false);break;}
      default:if(resumed){refreshAll(false);}
    }
  }};
  final AppMirror.Listener mirrorListener=pkg->updateAgents();
  final BroadcastReceiver packages=new BroadcastReceiver(){public void onReceive(Context c,Intent i){
    // An update briefly removes its old package. Keep that gap out of the new-install inventory.
    if(Intent.ACTION_PACKAGE_REMOVED.equals(i.getAction())&&i.getBooleanExtra(Intent.EXTRA_REPLACING,false))return;
    IconPacks.clear();Squircle.clear();loadApps();refreshIcons();
  }};

  @Override protected void onStart(){super.onStart();started=true;widgets.start();ICloudSync.maybeSync(this,10*60000L);if(posture!=null)posture.start();}
  @Override protected void onStop(){
    super.onStop();started=false;widgets.stop();setEditing(false);if(posture!=null)posture.stop();if(homeHistory!=null)homeHistory.flush();launchCard.finish();handler.removeCallbacks(dropCard);
    PowerManager pm=getSystemService(PowerManager.class);
    if(pm!=null&&!pm.isInteractive()){closeAll(false);setEditing(false);prepareReveal();}
    else if(!isFinishing())awayInApp=true;   // an app (or another Glint screen) covered Home: it lands when you come back
  }
  @Override protected void onResume(){
    super.onResume();resumed=true;
    // The hinge sensor registers after the first frame too (a binder call), like the rest of the return's system work.
    if(posture!=null)Choreographer.getInstance().postFrameCallback(t->handler.post(()->{if(resumed)posture.hinge(true);}));
    // Unlocked straight into an app (a notification, the camera) and only now coming Home: that was not an unlock to
    // Home, so there is nothing to arrive. Home is simply there, still, with no replayed arrival and no haptic.
    if(revealPending&&userPresentAt>preparedAt&&SystemClock.uptimeMillis()-userPresentAt>1500&&!locked())settleReveal();
    // Restore the launch state before loading apps or refreshing cards; then, back from an app, Home lands.
    boolean back=awayInApp&&!revealPending;awayInApp=false;
    if(!revealPending)returnFromApp();
    if(back)land();
    loadApps();handler.post(revealInstalls);
    restoreLaunchSource();
    if(launchCard.getVisibility()==View.VISIBLE&&!launched){launchCard.finish();}
    if(daylight!=null)daylight.setActive(true);
    if(glassMotion!=null)glassMotion.setActive(true);
    if(todayView!=null)todayView.setActive(true);
    island.visible(true);island.setExpanded(false,false);
    refreshAll(false);syncWorkspaceUpdates();
    if(calStatus!=null&&calStatus.permission!=calendar.permitted()){calendar.stop();calendar.start((list,st)->{events=list;calStatus=st;today.update(list,st,light());updateIsland(false);});}
    // Binder calls (wallpaper info and id, wallpaper offsets, service binds) wait until the first return frame is out:
    // the frame callback runs in that frame, and its post runs once the frame has been drawn.
    Choreographer.getInstance().postFrameCallback(t->handler.post(()->{if(!resumed)return;syncBackdrop();centerWallpaper();hub.refreshAccess();hub.ensureBound();WeatherFeed.refresh(this,false);WatchLink.ensure(this);}));
    handler.removeCallbacks(minute);handler.postDelayed(minute,msToNextMinute());
    handler.removeCallbacks(islandCycle);handler.postDelayed(islandCycle,6000);
    weatherLive();
    linkICloud();
    if(Welcome.needed(this))handler.post(()->{if(resumed&&open.isEmpty()&&!editingHome&&Welcome.needed(this))Welcome.open(this);});
    handler.post(this::reveal);
    NavigationSetup.resumed(this);
    // Never leave Home hidden: if the unlock signal was missed, show it anyway.
    handler.postDelayed(()->{if(revealPending&&resumed&&!locked())reveal();},900);
  }
  @Override protected void onPause(){
    super.onPause();resumed=false;
    if(music!=null)music.backdrop.stop();
    if(todayView!=null)todayView.nowPlaying.backdrop.stop();
    syncWorkspaceUpdates();endEdgePreview();if(posture!=null)posture.hinge(false);
    handler.removeCallbacks(revealInstalls);handler.removeCallbacks(offerSilentNavigation);
    if(homeDrag!=null)homeDrag.clear();
    if(liquid!=null)liquid.cancel();
    if(stackResize!=null&&stackResize.active)stackResize.cancel();
    cancelPendingApp();
    if(daylight!=null)daylight.setActive(false);
    if(glassMotion!=null)glassMotion.setActive(false);
    if(todayView!=null)todayView.setActive(false);
    island.visible(false);
    handler.removeCallbacks(minute);handler.removeCallbacks(islandCycle);weatherLive();
    prefs.edit().putInt("stack_page",stack.page).apply();
  }
  @Override public void onWindowFocusChanged(boolean focus){super.onWindowFocusChanged(focus);if(!focus){penHover.clear();penEdge.stop();}if(focus){handler.post(this::reveal);NavigationSetup.schedule(this);}}
  final Runnable offerSilentNavigation=()->NavigationSetup.maybeOffer(this);
  @Override protected void onSaveInstanceState(Bundle s){
    super.onSaveInstanceState(s);s.putInt("stack",stack.page);
    // Everything you'd notice losing if Home were rebuilt: where you were, what was open and what you'd typed.
    s.putInt("home_page",touchedPage);s.putBoolean("home_today",homePos<-0.5f);s.putBoolean("home_editing",editingHome);
    Overlay top=open.isEmpty()?null:open.get(open.size()-1);
    if(top instanceof SearchPanel){s.putString("home_overlay","search");s.putString("home_query",((SearchPanel)top).field.getText().toString());}
    else if(top instanceof LibraryPanel)s.putString("home_overlay","library");
    else if(top instanceof Overlay.Folder&&openFolderPkg!=null){s.putString("home_overlay","folder");s.putString("home_folder",openFolderPkg);}
  }
  String openFolderPkg;
  /** Puts Home back as it was before a recreation: page, Today View, edit mode, and an open search, folder or Library. */
  void restoreState(Bundle b){
    if(isFinishing()||pager==null)return;
    restoring=null;
    int page=Math.max(0,Math.min(grids.size()-1,b.getInt("home_page",0)));touchedPage=page;
    if(b.getBoolean("home_today",false)){pager.spring.snap(-1);}
    else pager.go(page,false);
    if(b.getBoolean("home_editing",false))setEditing(true);
    String overlay=b.getString("home_overlay");
    if("search".equals(overlay)){openSearch(false);String q=b.getString("home_query","");if(search!=null){if(!q.isEmpty()){search.field.setText(q);search.field.setSelection(q.length());}search.focusField();}}
    else if("library".equals(overlay))openLibrary(false);
    else if("folder".equals(overlay)){String pkg=b.getString("home_folder");if(pkg!=null)openFolder(pkg,null);}
    if(overlay!=null&&!open.isEmpty())open.get(open.size()-1).progress.snap(1);   // already open, not opening
  }
  boolean destroying;android.app.WallpaperManager.OnColorsChangedListener wallpaperColors;
  @Override protected void onDestroy(){
    destroying=true;
    // Overlays' onClosed hooks remove their LiveHub listeners and revert unconfirmed previews.
    try{closeAll(false);}catch(RuntimeException ignored){}
    try{if(wallpaperColors!=null)android.app.WallpaperManager.getInstance(this).removeOnColorsChangedListener(wallpaperColors);}catch(RuntimeException ignored){}
    if(homeHistory!=null)homeHistory.close();
    WeatherFeed.unlisten(stackWeatherListener);
    try{unregisterReceiver(system);}catch(Exception ignored){}try{unregisterReceiver(packages);}catch(Exception ignored){}
    for(Dialog d:dialogs)d.dismiss();hub.remove(this);AppMirror.unlisten(mirrorListener);calendar.stop();handler.removeCallbacksAndMessages(null);io.shutdownNow();super.onDestroy();
  }
  @Override protected void onNewIntent(Intent intent){
    cancelPendingApp();
    if(homeDrag!=null)homeDrag.clear();
    boolean alreadyHome=hasWindowFocus()&&(intent.getFlags()&Intent.FLAG_ACTIVITY_BROUGHT_TO_FRONT)==0;
    super.onNewIntent(intent);setIntent(intent);
    gestureContract(intent);
    logNewIntent(intent);
    if(intent.getBooleanExtra("export_icons",false))exportIcons();
    previews(intent);
    for(Dialog d:new ArrayList<>(dialogs))d.dismiss();dialogs.clear();
    boolean busy=!open.isEmpty()||editingHome;
    closeAll(alreadyHome);setEditing(false);
    // Pressing Home while already home: back to the first page, like iPhone.
    if(!busy&&alreadyHome&&intent.getAction()!=null&&intent.getAction().startsWith("android.intent.action.MAIN")){if(Math.abs(homePos)>0.01f)goHome(true);else if(stack.page!=0)stack.go(0,true);}
    else if(!alreadyHome&&Math.abs(homePos-pager.page)>0.01f)pager.go(pager.page,false);
    handler.postDelayed(()->shortcut(intent.getAction()),busy?280:60);
  }
  @Override public void onBackPressed(){
    if(homeDrag!=null&&homeDrag.active()){homeDrag.clear();return;}
    if(!open.isEmpty()){open.get(open.size()-1).back();return;}
    if(editingHome){setEditing(false);return;}
    if(Math.abs(homePos)>0.01f){goHome(true);return;}
  }

  /**
   * GestureNavContract: when the system's swipe-home handler asks where the app's icon is, answer with
   * the icon's rectangle so the app window can shrink back into it (if One UI cooperates).
   */
  /** Home-screen shortcuts (long-press Glint, Back Tap via RegiStar, side key): search, live feed, ask, library. */
  void shortcut(String action){
    if(action==null)return;
    switch(action){
      case "dev.glint.launcher.action.SEARCH":openSearch(true);break;
      case "dev.glint.launcher.action.LIVE":openFeed();break;
      case "dev.glint.launcher.action.ASK":compose("Claude","com.anthropic.claude");break;
      case "dev.glint.launcher.action.LIBRARY":openLibrary(true);break;
      case "dev.glint.launcher.action.IMPORT":openImport();break;
      case "dev.glint.launcher.action.WORKSPACE":show(new AgentPanel(this,false));break;
      case "dev.glint.launcher.action.MAC":startActivity(new Intent(this,MacScreenActivity.class));break;
      case "dev.glint.launcher.action.CONTROLS":openControls();break;
      case "dev.glint.launcher.action.ICLOUD":setupICloud();break;
    }
  }

  /**
   * Previews over adb, for checking the light and weather without waiting for them:
   * --es weather_preview clear|cloudy|rain|storm|snow|fog|off   --ei time_preview_hour 0…23 (-1 = now).
   */
  void previews(Intent intent){
    String w=intent.getStringExtra("weather_preview");if(w!=null)WeatherFeed.preview(this,w);
    if(intent.hasExtra("edge_idle_pill"))EdgeService.setIdlePill(this,intent.getBooleanExtra("edge_idle_pill",true));
    String st=intent.getStringExtra("icon_style");
    if(st!=null){getSharedPreferences("appearance",0).edit().putString("icon_style",st).commit();Squircle.clear();refreshIcons();}
    if(intent.getBooleanExtra("icon_sheet",false))bg(this::iconSheet);
    int hr=intent.getIntExtra("time_preview_hour",-2);
    if(hr==-1)SunLight.shift=0;
    else if(hr>=0){Calendar c=Calendar.getInstance();long now=c.getTimeInMillis();c.set(Calendar.HOUR_OF_DAY,hr);c.set(Calendar.MINUTE,0);SunLight.shift=c.getTimeInMillis()-now;}
    if(w!=null||hr>=-1){wallpaperCommand("dev.glint.launcher.action.PREFS");updateGlass();refreshAll(false);if(todayView!=null)todayView.update();}
  }

  void gestureContract(Intent intent){
    Bundle extras;try{extras=intent.getBundleExtra("gesture_nav_contract_v1");}catch(Exception e){return;}
    if(extras==null)return;
    intent.removeExtra("gesture_nav_contract_v1");
    ComponentName cn=AndroidCompat.parcelable(extras,Intent.EXTRA_COMPONENT_NAME,ComponentName.class);
    Message callback=AndroidCompat.parcelable(extras,"android.intent.extra.REMOTE_CALLBACK",Message.class);
    if(cn==null||callback==null||callback.replyTo==null)return;
    View target=iconFor(cn.getPackageName());
    RectF r=new RectF();
    if(target!=null&&target.isAttachedToWindow()){int[] at=new int[2];target.getLocationOnScreen(at);r.set(at[0],at[1],at[0]+target.getWidth(),at[1]+target.getHeight());}
    Message reply=Message.obtain();reply.copyFrom(callback);
    Bundle data=new Bundle();data.putParcelable("gesture_nav_contract_icon_position",r);
    // The icon stays visible: One UI flies the window to it but never says when it has finished, so hiding the icon
    // until then left a gap for over a second. Instead Home zooms out around this icon and the icon settles in place.
    returning=target;
    // The window lands in the icon's square; the badge hangs off its corner and would show over the flying window.
    // It waits until the window has become the icon, then fades in, as on iPhone.
    View badge=badgeFor(cn.getPackageName());
    if(badge!=null){badge.animate().cancel();badge.setAlpha(0);float k=Settings.Global.getFloat(getContentResolver(),Settings.Global.TRANSITION_ANIMATION_SCALE,1f);
      handler.postDelayed(()->badge.animate().alpha(1).setDuration(180).start(),Math.round(520*Math.max(0.5f,Math.min(1.5f,k))));}
    reply.setData(data);
    try{callback.replyTo.send(reply);android.util.Log.i("GlintHome","gesture contract answered for "+cn.getPackageName()+" at "+r);}catch(Exception e){android.util.Log.w("GlintHome","gesture contract reply failed",e);}
    // The window is flying home now: Home lands at the same time, not after it.
    land();
  }
  void logNewIntent(Intent intent){
    Bundle x=intent.getExtras();
    android.util.Log.i("GlintHome","onNewIntent flags=0x"+Integer.toHexString(intent.getFlags())+" extras="+(x==null?"none":x.keySet()));
  }
  View returning;
  /** The red badge of an app's icon on the page you're looking at, or in the dock. */
  View badgeFor(String pkg){
    TextView d=dockCounts.get(pkg);if(d!=null)return d;
    AppGrid g=currentGrid();if(g==null)return null;
    for(int i=0;i<g.getChildCount();i++){View t=g.getChildAt(i);if(t instanceof AppGrid.Tile&&pkg.equals(((AppGrid.Tile)t).item.pkg))return ((AppGrid.Tile)t).count;}
    return null;
  }
  /** The icon an app returns to: in the dock, or on the page you're looking at (never one scrolled out of view). */
  View iconFor(String pkg){
    for(int i=0;i<dock.getChildCount();i++){View cell=dock.getChildAt(i);if(pkg.equals(cell.getTag()))return ((ViewGroup)cell).getChildAt(0);}
    if(homePos<-0.5f)return null;
    for(int p=0;p<grids.size();p++){
      if(!(p==(pager==null?0:pager.page)||pager!=null&&pager.span>1&&pager.shows(p)))continue;
      AppGrid g=grids.get(p);
      for(int i=0;i<g.tiles.size();i++)if(g.items.get(i).pkg.equals(pkg)&&i<g.capacity())return g.tiles.get(i).icon;
    }
    return null;
  }
  AppGrid currentGrid(){
    int i=pager==null?0:pager.page;
    if(pager!=null&&pager.span>1&&pager.shows(touchedPage))i=touchedPage;
    return i>=0&&i<grids.size()?grids.get(i):grid;
  }
  /** The grid under a screen point, among the pages showing now (a spread shows two). */
  AppGrid gridAt(float rawX){
    if(pager==null||pager.span<2)return currentGrid();
    int[] at=new int[2];pager.getLocationOnScreen(at);
    int i=pager.pageAt(rawX-at[0]);
    return i>=0&&i<grids.size()?grids.get(i):currentGrid();
  }

  String iconsShown;
  final Runnable minute=new Runnable(){public void run(){
    String now=Squircle.style(HomeActivity.this);if(iconsShown!=null&&!now.equals(iconsShown))refreshIcons();iconsShown=now;   // Auto crossing dusk or dawn
    refreshAll(false);refreshLiveIcons();handler.postDelayed(this,msToNextMinute());}};
  long msToNextMinute(){long now=System.currentTimeMillis();return 60000-now%60000+50;}

  /** Background work that quietly stops once Home is destroyed. */
  void bg(Runnable r){if(io.isShutdown())return;try{io.execute(r);}catch(java.util.concurrent.RejectedExecutionException ignored){}}

  // ============================================================================================
  // Layout
  // ============================================================================================

  void build(){
    root=new FrameLayout(this);
    root.setBackgroundColor(Color.TRANSPARENT);
    if(!prefs.getBoolean("system_wallpaper",false)&&!DaylightView.liveWallpaperActive(this)){daylight=new DaylightView(this);root.addView(daylight,new FrameLayout.LayoutParams(-1,-1));}
    stage=new GestureStage(this);root.addView(stage,new FrameLayout.LayoutParams(-1,-1));
    // The glass follows the same driver as the in-window light (one sensor, the same tilt, reveal and clock), and keeps
    // following it when the light behind is the live wallpaper or a photo.
    if(LiquidGlass.available())glassMotion=DaylightRenderer.Motion.follow(this,new DaylightRenderer.Motion.Host(){
      @Override public void frame(){updateGlass();}
      // While the light moves (tilt, reveal) the glass re-shades every frame: ask for the panel's top rate so it
      // tracks the phone at 120 Hz instead of whatever rate Home happened to be idling at.
      @Override public void fast(boolean on){LiquidGlass.fast(on);}
      @Override public void minute(){updateGlass();}
    },false);
    // Once Home's first frame is out and the thread idles: compile the finger drop for the first touch, and the glass's
    // light if the first frame didn't need it (a photo wallpaper), instead of paying for either inside a frame.
    root.post(()->Looper.myQueue().addIdleHandler(()->{LiquidGlass.warm();if(liquid!=null)liquid.warm();return false;}));
    root.addOnLayoutChangeListener((v,l1,t1,r1,b1,l0,t0,r0,b0)->updateGlass());
    // A drop of liquid glass under the finger that bends the live Home screen (see LiquidTouch).
    if(LiquidTouch.supported())liquid=new LiquidTouch(root,new LiquidTouch.Host(){
      @Override public boolean allowed(){
        if(!resumed||launched||editingHome||(homeDrag!=null&&homeDrag.active())||!liquidTouchOn())return false;
        if(homePos<-0.5f&&todayView!=null&&todayView.editingWidgets)return false;   // moving or resizing wall widgets
        if(open.isEmpty())return true;   // Home pages and the widget wall
        View top=open.get(open.size()-1);   // the App Library too, while no folder or menu is open over it
        return open.size()==1&&top instanceof LibraryPanel&&((LibraryPanel)top).expanded==null&&((LibraryPanel)top).menu==null&&!((LibraryPanel)top).listMode;
      }
      // Only on Home's pages: on the widget wall and in the Library the dock and pill are faded out of sight.
      @Override public View dock(){return bridgeable(dock);}
      @Override public View pill(){return bridgeable(searchPill);}
    });
    mirror=new Mirror(this,stage);mirror.setVisibility(View.GONE);root.addView(mirror,new FrameLayout.LayoutParams(-1,-1));
    // Darkens wallpaper and Home together while an app opens over Home or Home lands after one, as on iPhone.
    landScrim=new View(this);landScrim.setBackgroundColor(0xFF000000);landScrim.setAlpha(0);landScrim.setVisibility(View.GONE);
    landScrim.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);root.addView(landScrim,new FrameLayout.LayoutParams(-1,-1));
    LiquidGlass.stage=stage;LiquidGlass.stageDim=()->todayScrim==null||todayScrim.getVisibility()!=View.VISIBLE?0:todayScrim.getAlpha()*(0x8C/255f);
    // The Today View dims the light behind it as it slides in.
    todayScrim=new View(this);todayScrim.setBackgroundColor(0x8C000000);todayScrim.setAlpha(0);todayScrim.setVisibility(View.INVISIBLE);stage.addView(todayScrim,new FrameLayout.LayoutParams(-1,-1));
    column=new LinearLayout(this);column.setOrientation(LinearLayout.VERTICAL);column.setClipChildren(false);column.setClipToPadding(false);
    stage.addView(column,new FrameLayout.LayoutParams(-1,-1));
    int side=Glint.dp(this,20);

    // Island space (the island itself floats above the stage so it stays sharp while Home recedes).
    islandSpace=new View(this);column.addView(islandSpace,new LinearLayout.LayoutParams(-1,Glint.dp(this,44+12)));

    // Pages: the first holds the Smart Stack above its apps; the rest are apps only.
    pager=new HomePager(this);pager.listener=new HomePager.Listener(){
      @Override public void moved(float position){pagerMoved(position);}
      @Override public void settled(int page){pagesSettled();}
    };
    column.addView(pager,new LinearLayout.LayoutParams(-1,0,1));
    pager.addOnLayoutChangeListener((v,l1,t1,r1,b1,l0,t0,r0,b0)->{if(b1-t1!=b0-t0||r1-l1!=r0-l0)sizeDirty=true;});
    // A new window size (rotation, fold, split screen) is fitted before anything is drawn: the pages are sized in the
    // same traversal and the stale frame is skipped, so the first frame at the new size is already the final one.
    pager.getViewTreeObserver().addOnPreDrawListener(()->{
      if(!sizeDirty){sizeSkips=0;return true;}
      sizeDirty=false;if(pager.getWidth()>0)sizePages(pager.getWidth(),pager.getHeight());
      boolean again=sizeDirty||pager.isLayoutRequested()||root.isLayoutRequested();
      if(again&&sizeSkips<3){sizeSkips++;return false;}   // never more than a few frames, whatever keeps asking
      sizeSkips=0;return true;
    });
    page0=new LinearLayout(this);page0.setOrientation(LinearLayout.VERTICAL);page0.setClipChildren(false);page0.setClipToPadding(false);
    stackFrame=new FrameLayout(this);stackFrame.setClipChildren(false);
    page0.addView(stackFrame,new LinearLayout.LayoutParams(-1,Glint.dp(this,206)));

    // Smart Stack (the Today View exists first: the stack's Weather card borrows its live sky)
    todayView=new TodayView(this);
    stack=new StackPager(this);
    today=new Today.TodayPage(this);
    inbox=new Today.InboxPage(this);
    lightPage=new GlintWidgets.LightPage(this);music=new GlintWidgets.MusicPage(this);focusPage=new GlintWidgets.FocusPage(this);
    widgets=new Widgets(this,()->{buildStack();refreshAll(false);});
    FrameLayout.LayoutParams sp=new FrameLayout.LayoutParams(-1,Glint.dp(this,178));sp.leftMargin=sp.rightMargin=Glint.dp(this,25);
    stackFrame.addView(stack,sp);
    // iPhone's stack indicator: small vertical dots just right of the widget.
    dots=new StackDots(this);stackFrame.addView(dots,new FrameLayout.LayoutParams(Glint.dp(this,12),Glint.dp(this,60)));
    stack.listener=(page,pos)->{dots.position(pos);weatherLive();
      // The island leaves out what the stack is showing (music, notifications); once the stack settles elsewhere, it's back.
      if(island!=null&&Math.abs(pos-page)<0.001f&&page!=islandStackPage){islandStackPage=page;updateIsland(false);}};
    stack.holdListener=this::holdStack;
    stack.addOnLayoutChangeListener((v,l,t,r,bb,ol,ot,or,ob)->{v.setSystemGestureExclusionRects(java.util.Collections.singletonList(new Rect(0,0,r-l,Math.min(bb-t,Glint.dp(this,190)))));positionStackBadge();});
    stack.page=stackPageSaved;buildStack();

    // Apps on the first page
    grid=newGrid();grids.add(grid);
    page0.addView(gridHolder(grid),new LinearLayout.LayoutParams(-1,0,1));

    // Search pill (it becomes page dots while you turn pages, like iPhone) and dock
    pillRow=new FrameLayout(this);
    // The label (glyph and word) fades as one layer while the glass behind it stays.
    FadeLabel pill=new FadeLabel(this);pill.setText("Search");Glint.style(pill,12.5f,560,Glint.INK);pill.setGravity(Gravity.CENTER);pill.setPadding(Glint.dp(this,13),0,Glint.dp(this,15),0);
    Drawable g=Glyphs.make(this,"search",Glint.INK);int gs=Glint.dp(this,12);g.setBounds(0,0,gs,gs);pill.setCompoundDrawables(g,null,null,null);pill.setCompoundDrawablePadding(Glint.dp(this,5));
    LiquidGlass.apply(pill,14,LiquidGlass.Style.CLEAR,0x2E101014);pill.setMinHeight(Glint.dp(this,28));pill.setContentDescription("Search");
    pill.setSingleLine();pill.setEllipsize(null);pill.setHorizontallyScrolling(false);   // never wraps while the pill narrows
    pill.measure(View.MeasureSpec.UNSPECIFIED,View.MeasureSpec.UNSPECIFIED);searchW=pill.getMeasuredWidth();searchGlyph=g;
    pill.setOnClickListener(v->{if(editingHome)openPages();else openSearch(true);});searchPill=pill;   // glass: it swells under the finger (glassTouch), not shrinks
    pillRow.addView(pill,new FrameLayout.LayoutParams(searchW,Glint.dp(this,28),Gravity.CENTER));
    // One pill, as on iPhone: "Search" at rest; while you turn pages it narrows into the page dots, and a moment after
    // you stop it widens back into Search.
    pageDots=new Dots(this,1);pageDots.setContentDescription("Pages");pageDots.setAlpha(0);
    pillRow.addView(pageDots,new FrameLayout.LayoutParams(-1,Glint.dp(this,28),Gravity.CENTER));
    pill.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->centerSearchPill());
    LinearLayout.LayoutParams pr=new LinearLayout.LayoutParams(-1,-2);pr.topMargin=Glint.dp(this,4);pr.bottomMargin=Glint.dp(this,12);column.addView(pillRow,pr);
    dock=new LinearLayout(this);dock.setClipChildren(false);dock.setClipToPadding(false);dock.setMinimumHeight(Glint.dp(this,84));dock.setGravity(Gravity.CENTER_VERTICAL);dock.setPadding(0,Glint.dp(this,10),0,Glint.dp(this,10));
    LiquidGlass.apply(dock,30,LiquidGlass.Style.REGULAR,0x3D101014);
    LinearLayout.LayoutParams dp=new LinearLayout.LayoutParams(-1,-2);dp.leftMargin=dp.rightMargin=Glint.dp(this,10);column.addView(dock,dp);
    buildDock();

    // Island (above the stage)
    island=new IslandView(this);island.expandOnArrival=false;   // on Home, news rolls into the panel instead of covering the widgets
    FrameLayout.LayoutParams ip=new FrameLayout.LayoutParams(-1,-2,Gravity.TOP);ip.leftMargin=ip.rightMargin=Glint.dp(this,25);root.addView(island,ip);
    island.setOnClickListener(v->{IslandView.State st=island.state;if(st!=null&&st.key.startsWith("wx:"))launch("@weather",v);else openFeed();});
    island.setOnLongClickListener(v->{LiveHub.Media m=hub.media();if(m==null)return false;if(m.playing)hub.pause();else hub.play();Haptics.confirm(v);return true;});

    // Edit bar (replaces the island while rearranging)
    editBar=new LinearLayout(this){
      // Done always keeps its full size. On a narrow phone (or with large text) the bar gives way instead: first its
      // edges tighten and "Widget" becomes a "+", then the Wallpaper shortcut steps aside (it is also in Settings).
      @Override protected void onMeasure(int ws,int hs){
        int avail=MeasureSpec.getSize(ws),level=0;
        if(MeasureSpec.getMode(ws)!=MeasureSpec.UNSPECIFIED)while(level<2&&editBarNeeds(level)>avail)level++;
        if(level!=editLevel)editLevel(level);
        super.onMeasure(ws,hs);
      }
    };
    editBar.setGravity(Gravity.CENTER_VERTICAL);editBar.setPadding(Glint.dp(this,25),0,Glint.dp(this,25),0);editBar.setVisibility(View.INVISIBLE);
    TextView add=Glint.text(this,"Widget",14,620,Glint.INK);Drawable plus=Glyphs.make(this,"plus",Glint.INK);plus.setBounds(0,0,gs,gs);add.setCompoundDrawables(plus,null,null,null);add.setCompoundDrawablePadding(Glint.dp(this,5));
    add.setPadding(Glint.dp(this,14),0,Glint.dp(this,16),0);add.setGravity(Gravity.CENTER);add.setBackground(Glint.onWallpaper(this,17));add.setContentDescription("Add a widget or apps");add.setOnClickListener(v->widgetGallery());StudioMotion.press(add,0.94f);
    editBar.addView(add,new LinearLayout.LayoutParams(-2,Glint.dp(this,36)));editWidget=add;
    // Settings is a gear here, leaving room for Undo and Redo while you rearrange.
    ImageView settings=new ImageView(this);settings.setImageDrawable(Glyphs.make(this,"gear",Glint.INK));settings.setPadding(Glint.dp(this,10),Glint.dp(this,10),Glint.dp(this,10),Glint.dp(this,10));
    settings.setContentDescription("Settings");settings.setTooltipText("Settings");settings.setBackground(Glint.onWallpaper(this,18));settings.setOnClickListener(v->openSettings());StudioMotion.press(settings);
    LinearLayout.LayoutParams stp=new LinearLayout.LayoutParams(Glint.dp(this,44),Glint.dp(this,44));stp.leftMargin=Glint.dp(this,8);editBar.addView(settings,stp);
    ImageView wallpaper=new ImageView(this);wallpaper.setImageDrawable(Glyphs.make(this,"photo",Glint.INK));
    wallpaper.setPadding(Glint.dp(this,10),Glint.dp(this,10),Glint.dp(this,10),Glint.dp(this,10));
    wallpaper.setContentDescription("Wallpaper");wallpaper.setTooltipText("Wallpaper");
    wallpaper.setBackground(Glint.onWallpaper(this,18));wallpaper.setOnClickListener(v->openWallpaper());StudioMotion.press(wallpaper);
    LinearLayout.LayoutParams wp=new LinearLayout.LayoutParams(Glint.dp(this,44),Glint.dp(this,44));wp.leftMargin=Glint.dp(this,5);editBar.addView(wallpaper,wp);editWallpaper=wallpaper;
    undoButton=historyButton(false);redoButton=historyButton(true);
    LinearLayout.LayoutParams up=new LinearLayout.LayoutParams(Glint.dp(this,44),Glint.dp(this,44));up.leftMargin=Glint.dp(this,5);editBar.addView(undoButton,up);
    LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(Glint.dp(this,44),Glint.dp(this,44));rp.leftMargin=Glint.dp(this,4);editBar.addView(redoButton,rp);redoButton.setVisibility(View.GONE);
    LinearLayout.LayoutParams gap=new LinearLayout.LayoutParams(Glint.dp(this,8),1);editBar.addView(new View(this),gap);
    editBar.addView(new View(this),new LinearLayout.LayoutParams(0,1,1));
    TextView done=Glint.text(this,"Done",14,700,0xFF0A0A0C);done.setGravity(Gravity.CENTER);done.setPadding(Glint.dp(this,18),0,Glint.dp(this,18),0);
    GradientDrawable doneBg=new GradientDrawable();doneBg.setColor(0xF2FFFFFF);doneBg.setCornerRadius(Glint.dp(this,18));done.setBackground(doneBg);done.setOnClickListener(v->setEditing(false));StudioMotion.press(done,0.94f);
    editBar.addView(done,new LinearLayout.LayoutParams(-2,Glint.dp(this,36)));editDone=done;
    FrameLayout.LayoutParams ep=new FrameLayout.LayoutParams(-1,Glint.dp(this,44),Gravity.TOP);root.addView(editBar,ep);

    todayView.setVisibility(View.INVISIBLE);stage.addView(todayView,new FrameLayout.LayoutParams(-1,-1));
    // The wall's status-bar fade belongs to the screen, not the sliding page (no edge crossing the middle mid-swipe).
    todayView.topFade.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);stage.addView(todayView.topFade);
    overlays=new FrameLayout(this);overlays.setElevation(Glint.dp(this,40));root.addView(overlays,new FrameLayout.LayoutParams(-1,-1));
    launchCard=new LaunchCard(this);launchCard.setVisibility(View.INVISIBLE);launchCard.setElevation(Glint.dp(this,46));root.addView(launchCard,new FrameLayout.LayoutParams(-1,-1));
    editBar.setElevation(Glint.dp(this,8));editBar.setClickable(true);
    setContentView(root);

    root.setOnApplyWindowInsetsListener((v,in)->{
      android.graphics.Insets s=in.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
      // A side navigation bar or cutout (landscape tablets, some foldables) keeps clear of the pages and dock too.
      insetLeft=s.left;insetRight=s.right;
      column.setPadding(s.left,s.top,s.right,s.bottom+Glint.dp(this,6));bottomInset=s.bottom;
      FrameLayout.LayoutParams il=(FrameLayout.LayoutParams)island.getLayoutParams();il.topMargin=s.top+Glint.dp(this,4);island.setLayoutParams(il);
      FrameLayout.LayoutParams el=(FrameLayout.LayoutParams)editBar.getLayoutParams();el.topMargin=s.top+Glint.dp(this,4);el.leftMargin=s.left;el.rightMargin=s.right;editBar.setLayoutParams(el);
      centerChrome(hingeX);
      return in;});
    loadPages();
  }

  TodayView.WeatherFace stackWeather;boolean weatherTicking;
  final WeatherFeed.Listener stackWeatherListener=n->{if(stackWeather!=null){stackWeather.bind(n);weatherLive();}};
  /** Schedule only the visible, populated sky. Page and overlay changes can both cover it. */
  void weatherLive(){
    boolean visible=stackWeather!=null&&resumed&&stack.page>=0&&stack.page<stackPages.size()
        &&"weather".equals(stackPages.get(stack.page))&&stackHome>=0&&pageShown(stackHome)&&open.isEmpty()
        &&stackWeather.n!=null&&stackWeather.n.valid();
    boolean on=visible&&StudioMotion.rich(this);
    if(on==weatherTicking)return;
    weatherTicking=on;
    if(on)Choreographer.getInstance().postFrameCallback(weatherFrame);
    else Choreographer.getInstance().removeFrameCallback(weatherFrame);
  }
  final Choreographer.FrameCallback weatherFrame=new Choreographer.FrameCallback(){public void doFrame(long t){
    if(!weatherTicking)return;
    if(!StudioMotion.rich(HomeActivity.this)){weatherLive();return;}
    todayView.tt=(t-todayView.base)/1e9;stackWeather.invalidate();
    Choreographer.getInstance().postFrameCallbackDelayed(this,30);
  }};

  /** The Smart Stack follows the saved page list; views are kept and reused across rebuilds. */
  void buildStack(){
    String current=stack.page>=0&&stack.page<stackPages.size()?stackPages.get(stack.page):null;
    stack.clearPages();stackPages=widgets.pages();
    ArrayList<String> shown=new ArrayList<>();
    for(String p:stackPages){View v=pageView(p);if(v!=null&&v.getParent()==null){stack.addPage(v);shown.add(p);}}
    stackPages=shown;
    dots.count=stack.count();dots.setVisibility(dots.count>1?View.VISIBLE:View.INVISIBLE);dots.invalidate();
    String focusOn=prefs.getString("stack_focus",null);if(focusOn!=null){prefs.edit().remove("stack_focus").apply();current=focusOn;}
    int index=current==null?stack.page:stackPages.indexOf(current);
    stack.page=Math.max(0,Math.min(stack.count()-1,index<0?0:index));
    stack.requestLayout();stack.go(stack.page,false);
  }
  View pageView(String p){
    View v=pageViews.get(p);if(v!=null)return v;
    switch(p){
      case "today":v=today;break;case "claude":case "chatgpt":case "assistants":if(assistants==null)assistants=new Today.AssistantsPage(this);v=assistants;break;case "inbox":v=inbox;break;
      case "light":v=lightPage;break;case "music":v=music;break;case "focus":v=focusPage;break;
      case "memories":if(memories==null)memories=new GlintWidgets.MemoriesPage(this);v=memories;break;
      case "weather":{
        // The Today View's live sky, as a Smart Stack card; it moves only while it's the card you're looking at.
        FrameLayout card=Today.card(this);stackWeather=todayView.new WeatherFace();card.addView(stackWeather,new FrameLayout.LayoutParams(-1,-1));
        LiquidGlass.Surface wg=LiquidGlass.apply(card,26,LiquidGlass.Style.REGULAR,0x992A73E8);
        // A touch darker behind the glass than other cards: light-weather tints carry white words on bright wallpapers.
        wg.dimmer=()->Math.max(0.2,todayScrim==null||todayScrim.getVisibility()!=View.VISIBLE?0:todayScrim.getAlpha()*(0x8C/255f));
        card.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
        stackWeather.glass(wg,0x99);
        stackWeather.bind(WeatherFeed.get(this));
        card.setOnClickListener(x->launch("@weather",x));
        WeatherFeed.listen(stackWeatherListener);
        v=card;break;}
      default:
        if(!p.startsWith("aw:"))return null;
        View host=widgets.view(p);if(host==null)return null;
        FrameLayout card=Today.card(this);card.addView(host,new FrameLayout.LayoutParams(-1,-1));card.setContentDescription(widgets.name(p));v=card;
    }
    pageViews.put(p,v);return v;
  }
  boolean hostedPageShowing(){return stack.page>=0&&stack.page<stackPages.size()&&stackPages.get(stack.page).startsWith("aw:");}

  /** Hold a widget: it lifts, Home blurs, and you can edit the stack, add or remove widgets. */
  void holdStack(int index,View page){
    if(index<0||index>=stackPages.size())return;
    String key=stackPages.get(index);
    Rect r=new Rect();page.getGlobalVisibleRect(r);
    Bitmap snap=Bitmap.createBitmap(Math.max(1,page.getWidth()),Math.max(1,page.getHeight()),Bitmap.Config.ARGB_8888);Canvas sc=new Canvas(snap);
    Paint back=new Paint(Paint.ANTI_ALIAS_FLAG);back.setColor(0xF21C1B22);sc.drawPath(Squircle.path(new RectF(0,0,snap.getWidth(),snap.getHeight()),Glint.dp(this,26)),back);
    float px=page.getTranslationX();page.setTranslationX(0);page.draw(sc);page.setTranslationX(px);
    ArrayList<Overlay.IconMenu.Action> actions=new ArrayList<>();
    actions.add(new Overlay.IconMenu.Action("Edit Stack",Glyphs.make(this,"stack",Glint.INK),this::editStack,false));
    actions.add(new Overlay.IconMenu.Action("Add Widget",Glyphs.make(this,"plus",Glint.INK),this::widgetGallery,false));
    actions.add(new Overlay.IconMenu.Action("Edit Home Screen",Glyphs.make(this,"grid",Glint.INK),()->setEditing(true),false));
    actions.add(new Overlay.IconMenu.Action("Remove “"+widgets.name(key)+"”",Glyphs.make(this,"minus",Glint.ALERT),()->removePage(key),true));
    Overlay.IconMenu m=new Overlay.IconMenu(this,snap,r,actions);m.lift=1.03f;show(m);
  }
  void removePage(String key){pageViews.remove(key);widgets.remove(key);}

  void editStack(){
    Overlay.Sheet s=new Overlay.Sheet(this,"Widget Stack");
    stackEditorRows(s);show(s);
  }
  void stackEditorRows(Overlay.Sheet s){
    s.content.removeAllViews();
    settingRow(s,"Stack height",stackRows()==2?"Standard":"Large",()->{
      prefs.edit().putInt("home_stack_rows",stackRows()==2?3:2).apply();
      sizePages(pager.getWidth(),pager.getHeight());fitPages();stackEditorRows(s);
    });
    TextView hint=Glint.text(this,"Hold a widget name and drag it into place. Slide along the dots on Home to browse.",13,450,Glint.INK3);hint.setPadding(0,0,0,Glint.dp(this,8));s.content.addView(hint);
    for(int i=0;i<stackPages.size();i++){
      String key=stackPages.get(i);
      LinearLayout r=s.row();r.setMinimumHeight(Glint.dp(this,52));
      TextView name=Glint.text(this,widgets.name(key),16,520,Glint.INK);name.setSingleLine();name.setEllipsize(TextUtils.TruncateAt.END);r.addView(name,new LinearLayout.LayoutParams(0,-2,1));
      name.setText("≡   "+widgets.name(key));name.setMinHeight(Glint.dp(this,48));name.setGravity(Gravity.CENTER_VERTICAL);
      PageOverview.reorder(name,r,key,(from,to)->{
        int distance=stackPages.indexOf(to)-stackPages.indexOf(from);
        widgets.move(from,distance);stackEditorRows(s);
      });
      for(int dir:new int[]{-1,1}){boolean can=dir<0?i>0:i<stackPages.size()-1;ImageView arrow=new ImageView(this);arrow.setImageDrawable(Glyphs.make(this,"back",can?Glint.INK2:Glint.INK4));arrow.setRotation(dir<0?90:-90);arrow.setPadding(Glint.dp(this,10),Glint.dp(this,10),Glint.dp(this,10),Glint.dp(this,10));arrow.setContentDescription("Move "+widgets.name(key)+(dir<0?" up":" down"));
        if(can){int d=dir;arrow.setOnClickListener(v->{widgets.move(key,d);Haptics.tick(v);stackEditorRows(s);});StudioMotion.press(arrow,0.85f);}r.addView(arrow,new LinearLayout.LayoutParams(Glint.dp(this,40),Glint.dp(this,44)));}
      ImageView rm=new ImageView(this);rm.setImageDrawable(Glyphs.make(this,"minus",Glint.ALERT));rm.setPadding(Glint.dp(this,10),Glint.dp(this,10),Glint.dp(this,10),Glint.dp(this,10));rm.setContentDescription("Remove "+widgets.name(key));
      rm.setOnClickListener(v->{Haptics.confirm(v);removePage(key);stackEditorRows(s);});StudioMotion.press(rm,0.85f);r.addView(rm,new LinearLayout.LayoutParams(Glint.dp(this,44),Glint.dp(this,44)));
      s.content.addView(r);
    }
    LinearLayout r=s.row();r.setPadding(0,Glint.dp(this,12),0,0);r.addView(Today.pill(this,"Add Widget","plus",()->{s.close();widgetGallery();}));s.content.addView(r);
  }

  void widgetGallery(){
    Overlay.Sheet s=new Overlay.Sheet(this,"Add Widget");
    LinearLayout appsRow=s.row();appsRow.setMinimumHeight(Glint.dp(this,48));
    TextView apps=Glint.text(this,"Looking for apps? Open the Library",14,500,Glint.INK2);appsRow.addView(apps,new LinearLayout.LayoutParams(0,-2,1));
    ImageView ch=new ImageView(this);ch.setImageDrawable(Glyphs.make(this,"chevron",Glint.INK3));appsRow.addView(ch,new LinearLayout.LayoutParams(Glint.dp(this,18),Glint.dp(this,18)));
    appsRow.setOnClickListener(v->{s.close();openLibrary(true);});s.content.addView(appsRow);
    ArrayList<String> have=widgets.pages();
    boolean any=false;
    for(String[] w:Widgets.ROSE){
      if(have.contains(w[0]))continue;
      if(!any){s.section("Glint");any=true;}
      s.content.addView(galleryRow(roseGlyph(w[0]),w[1],w[2],()->{s.close();prefs.edit().putString("stack_focus",w[0]).apply();widgets.addGlint(w[0]);}));
    }
    for(Map.Entry<String,ArrayList<AppWidgetProviderInfo>> e:widgets.providers().entrySet()){
      s.section(e.getKey());
      for(AppWidgetProviderInfo info:e.getValue()){
        String label=widgets.label(info);boolean wordy=label.length()>28||label.split("\\s+").length>4;
        s.content.addView(galleryRow(widgets.preview(info),wordy?e.getKey():label,wordy?label:"",()->{s.close();widgets.add(info);}));
      }
    }
    show(s);
  }
  /** A preview tile for Glint's own widgets, in the same frame as app widget previews. */
  Drawable roseGlyph(String key){
    String g=key.equals("weather")?"cloud":key.equals("today")?"calendar":key.equals("claude")||key.equals("chatgpt")||key.equals("assistants")?"assistant":key.equals("inbox")?"bell":key.equals("music")?"play":key.equals("light")?"sun":key.equals("focus")?"moon":key.equals("memories")?"photo":"spark";
    Drawable d=g.equals("moon")?new GlintWidgets.FocusPage.Moon():Glyphs.make(this,g,Glint.INK);
    return new InsetDrawable(d,0.22f);
  }

  View galleryRow(Drawable preview,String title,String detail,Runnable add){
    LinearLayout r=new LinearLayout(this);r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(0,Glint.dp(this,8),0,Glint.dp(this,8));
    if(preview!=null){ImageView p=new ImageView(this);p.setImageDrawable(preview);p.setScaleType(ImageView.ScaleType.FIT_CENTER);p.setBackground(Glint.glass(this,12,0x14FFFFFF));p.setPadding(Glint.dp(this,6),Glint.dp(this,6),Glint.dp(this,6),Glint.dp(this,6));
      r.addView(p,new LinearLayout.LayoutParams(Glint.dp(this,96),Glint.dp(this,64)));}
    LinearLayout w=Today.column(this);w.setPadding(Glint.dp(this,preview==null?0:14),0,Glint.dp(this,8),0);
    TextView t=Glint.text(this,title,15.5f,600,Glint.INK);t.setMaxLines(2);t.setEllipsize(TextUtils.TruncateAt.END);w.addView(t);
    if(!detail.isEmpty()){TextView d=Glint.text(this,detail,12.5f,430,Glint.INK3);d.setMaxLines(3);w.addView(d);}
    r.addView(w,new LinearLayout.LayoutParams(0,-2,1));
    ImageView plus=new ImageView(this);plus.setImageDrawable(Glyphs.make(this,"plus",Glint.INK));plus.setPadding(Glint.dp(this,9),Glint.dp(this,9),Glint.dp(this,9),Glint.dp(this,9));plus.setBackground(Glint.glass(this,20,0x24FFFFFF));
    r.addView(plus,new LinearLayout.LayoutParams(Glint.dp(this,40),Glint.dp(this,40)));
    r.setContentDescription("Add "+title+" widget");r.setOnClickListener(v->{Haptics.confirm(v);add.run();});StudioMotion.press(r,0.98f);
    return r;
  }
  @Override protected void onActivityResult(int request,int result,Intent data){
    super.onActivityResult(request,result,data);
    if(request==PICK_PHOTO){
      // Framed first, as on iPhone: zoom, move, extend, then choose Home, Lock or both.
      if(result==RESULT_OK&&data!=null&&data.getData()!=null){if(editingHome)setEditing(false);show(new WallpaperEditor(this,data.getData()));}
      return;
    }
    if(request==PICK_WALLPAPER){
      int previous=prefs.getInt("wallpaper_before_picker",-1),current=homeWallpaperId();
      boolean changed=current>=0&&previous!=current;
      SharedPreferences.Editor editor=prefs.edit().remove("wallpaper_before_picker");
      if(changed||result==RESULT_OK)editor.putBoolean("system_wallpaper",true);
      editor.apply();syncBackdrop();return;
    }
    if(request==SAVE_HOME||request==READ_HOME){
      if(result==RESULT_OK&&data!=null&&data.getData()!=null){
        Uri uri=data.getData();
        if(request==SAVE_HOME){String raw=homeHistory.snapshot();bg(()->{try(java.io.OutputStream out=getContentResolver().openOutputStream(uri,"wt")){if(out==null)throw new java.io.IOException();out.write(raw.getBytes(java.nio.charset.StandardCharsets.UTF_8));handler.post(()->toast("Home backup saved"));}catch(Exception e){handler.post(()->toast("Couldn't save this Home backup"));}});}
        else bg(()->{try(java.io.InputStream in=getContentResolver().openInputStream(uri)){if(in==null)throw new java.io.IOException();String raw=new String(HomeImport.read(in,HomeHistory.MAX_BYTES),java.nio.charset.StandardCharsets.UTF_8);String summary=HomeHistory.summary(raw);handler.post(()->previewHomeBackup(raw,summary));}catch(Exception e){handler.post(()->toast("Choose a valid Glint Home backup"));}});
      }
      return;
    }
    if(request==PICK_LAYOUT){if(result==RESULT_OK&&data!=null&&data.getData()!=null)importLayout(data.getData());return;}
    if(request==PICK_ICON){String pkg=pendingIconPkg;pendingIconPkg=null;
      if(result==RESULT_OK&&data!=null&&data.getData()!=null&&pkg!=null){Uri u=data.getData();bg(()->{try{Folders.setIcon(this,pkg,u);handler.post(()->{Squircle.clear();refreshIcons();});}catch(Exception e){handler.post(()->Toast.makeText(this,"Couldn't use that photo",Toast.LENGTH_SHORT).show());}});}
      return;}
    widgets.onResult(request,result);
  }

  final HashMap<String,TextView> dockCounts=new HashMap<>();
  void buildDock(){
    dock.removeAllViews();dockCounts.clear();
    for(String pkg:dockApps()){
      FrameLayout cell=new FrameLayout(this);
      IconView icon=new IconView(this);PenHover.mark(icon);int px=Glint.dp(this,60);
      icon.setOutlineProvider(new ViewOutlineProvider(){public void getOutline(View v,Outline o){o.setPath(Squircle.icon(v.getWidth()));o.setAlpha(0.45f);}});cell.setClipChildren(false);
      if(glassTile(pkg)){icon.setImageBitmap(tileIcon(pkg,px));Squircle.glassFolder(icon,px);}else icon.setImageBitmap(icon(pkg,px));
      cell.addView(icon,new FrameLayout.LayoutParams(px,px,Gravity.CENTER));
      TextView count=AppGrid.countBadge(this);FrameLayout.LayoutParams cp=new FrameLayout.LayoutParams(-2,Glint.dp(this,22),Gravity.CENTER);cp.leftMargin=px/2-Glint.dp(this,5);cp.bottomMargin=px/2-Glint.dp(this,9);cell.addView(count,cp);   /* stays inside its slot, so the dock never clips it */dockCounts.put(pkg,count);if(badgesGated)count.setAlpha(0);
      cell.setContentDescription(label(pkg));cell.setTag(pkg);
      cell.setOnClickListener(v->{if(editingHome)return;AppGrid.hideForLaunch(count);open(new AppGrid.Item(label(pkg),pkg),icon);});
      cell.setOnLongClickListener(v->{if(homeDrag==null)return false;homeDrag.holdDock(pkg,icon);return true;});
      cell.setOnTouchListener((v,e)->{if(!StudioMotion.enabled(v.getContext()))return false;int a=e.getActionMasked();if(a==MotionEvent.ACTION_DOWN)AppGrid.press(icon,true);else if(a==MotionEvent.ACTION_UP||a==MotionEvent.ACTION_CANCEL)AppGrid.press(icon,false);return false;});
      dock.addView(cell,new LinearLayout.LayoutParams(0,Glint.dp(this,64),1));
    }
    shapeDock();
  }
  /**
   * The dock on a wide window is a capsule sized to its apps, centered, as on iPad. Across a hinge it keeps the full
   * width but leaves the hinge empty, so no icon sits on the fold.
   */
  void shapeDock(){
    if(dock==null||pager==null)return;
    int n=dock.getChildCount();
    LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)dock.getLayoutParams();if(lp==null)return;
    int margin=Glint.dp(this,10);int width=-1;
    if(hingeX>0&&n>1){
      // Every dock child stays an app cell (drag and badges rely on it): the first cell past the hinge carries the gap.
      int gap=fold!=null&&fold.occluding()?fold.bounds.width()+Glint.dp(this,24):Glint.dp(this,40);
      LinearLayout.LayoutParams cp=(LinearLayout.LayoutParams)dock.getChildAt((n+1)/2).getLayoutParams();cp.leftMargin=gap;
    }else if(wideWindow()&&n>0){
      width=Math.min(root.getWidth()-insetLeft-insetRight-2*margin,n*Glint.dp(this,92)+Glint.dp(this,24));
    }
    lp.width=width;lp.gravity=Gravity.CENTER_HORIZONTAL;lp.leftMargin=lp.rightMargin=width>0?0:margin;dock.setLayoutParams(lp);
  }
  ArrayList<String> dockApps(){
    ArrayList<String> out=new ArrayList<>();
    String saved=prefs.getString("dock_apps_v1",null);
    if(saved!=null)try{org.json.JSONArray a=new org.json.JSONArray(saved);for(int i=0;i<a.length();i++)out.add(a.getString(i));}catch(Exception ignored){out.clear();saved=null;}
    if(saved==null)out.addAll(Edition.defaultDock(this));
    // A browser kept in the dock opens Glint Browser from Home, so it shows as Glint Browser too.
    if(Edition.PERSONAL)for(int i=0;i<out.size();i++)if(BROWSERS.contains(out.get(i))&&!out.contains("@safari"))out.set(i,"@safari");
    return out;
  }

  void saveDock(List<String> chosen){
    homeHistory.flush();writeDock(chosen);homeHistory.flush();
  }
  /** A drag writes its pages and dock together before flushing one history entry. */
  void writeDock(List<String> chosen){
    prefs.edit().putString("dock_apps_v1",new org.json.JSONArray(chosen).toString()).commit();
    dockCache=null;buildDock();updateBadges();
  }
  void openDock(){
    Overlay.Sheet s=new Overlay.Sheet(this,"Dock apps");
    Welcome.paragraph(this,s,"Tap an app to replace or remove it. Use the arrows to change its position.");
    ArrayList<String> current=dockApps();
    for(int i=0;i<current.size();i++){
      String pkg=current.get(i);final int at=i;
      LinearLayout row=s.row();row.setMinimumHeight(Glint.dp(this,56));
      ImageView image=new ImageView(this);image.setImageBitmap(icon(pkg,Glint.dp(this,40)));row.addView(image,new LinearLayout.LayoutParams(Glint.dp(this,40),Glint.dp(this,40)));
      TextView name=Glint.text(this,label(pkg),15,500,Glint.INK);name.setPadding(Glint.dp(this,12),0,0,0);row.setOnClickListener(v->{s.close();dockAppOptions(pkg);});row.addView(name,new LinearLayout.LayoutParams(0,-2,1));
      for(int step:new int[]{-1,1}){
        int to=at+step;TextView move=Glint.text(this,step<0?"←":"→",22,500,Glint.INK);move.setGravity(Gravity.CENTER);move.setContentDescription("Move "+label(pkg)+(step<0?" left":" right"));move.setEnabled(to>=0&&to<current.size());move.setAlpha(move.isEnabled()?1:.25f);
        move.setOnClickListener(v->{Collections.swap(current,at,to);saveDock(current);s.close();openDock();});row.addView(move,new LinearLayout.LayoutParams(Glint.dp(this,48),Glint.dp(this,48)));
      }
      s.content.addView(row);
    }
    if(current.size()<5)settingRow(s,"Add app","",()->{s.close();chooseDockApp(null);});
    settingRow(s,"Reset dock","Default apps",()->{homeHistory.flush();prefs.edit().remove("dock_apps_v1").commit();dockCache=null;buildDock();updateBadges();homeHistory.flush();s.close();openDock();});
    show(s);
  }
  void dockAppOptions(String pkg){
    Overlay.Sheet s=new Overlay.Sheet(this,label(pkg));
    settingRow(s,"Replace app","",()->{s.close();chooseDockApp(pkg);});
    settingRow(s,"Change icon","",()->{s.close();changeIcon(pkg,label(pkg));});
    settingRow(s,"Remove from Dock","",()->{ArrayList<String> a=dockApps();a.remove(pkg);saveDock(a);s.close();openDock();});show(s);
  }
  void chooseDockApp(String replace){
    Overlay.Sheet s=new Overlay.Sheet(this,replace==null?"Add to Dock":"Change Dock App");
    EditText query=new EditText(this);query.setSingleLine();query.setHint("Search apps");Glint.style(query,16,500,Glint.INK);s.content.addView(query);
    LinearLayout list=Today.column(this);s.content.addView(list);
    ArrayList<Host.App> choices=new ArrayList<>(apps);
    Runnable fill=()->{list.removeAllViews();String q=query.getText().toString().toLowerCase(Locale.ROOT);for(Host.App app:choices){if(!app.name.toLowerCase(Locale.ROOT).contains(q)||dockApps().contains(app.pkg))continue;
      TextView row=Glint.text(this,app.name,16,500,Glint.INK);row.setPadding(Glint.dp(this,12),Glint.dp(this,14),Glint.dp(this,12),Glint.dp(this,14));row.setOnClickListener(v->{ArrayList<String> a=dockApps();int at=replace==null?-1:a.indexOf(replace);if(at>=0)a.set(at,app.pkg);else if(a.size()<5)a.add(app.pkg);saveDock(a);s.close();openDock();});list.addView(row);
    }};
    query.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence x,int a,int b,int c){}public void onTextChanged(CharSequence x,int a,int b,int c){fill.run();}public void afterTextChanged(android.text.Editable x){}});fill.run();show(s);
  }
  void openIconPacks(){
    Overlay.Sheet s=new Overlay.Sheet(this,"Icon packs");
    Welcome.paragraph(this,s,"Choose an installed icon pack. Apps without a matching icon keep their Glint icons. Individual photo icons take priority.");
    settingRow(s,"Glint icons",IconPacks.selected(this).isEmpty()?"Selected":"",()->{IconPacks.select(this,"");Squircle.clear();refreshIcons();s.close();});
    bg(()->{List<IconPacks.Pack> packs=IconPacks.installed(this);handler.post(()->{
      if(!s.isAttachedToWindow()||s.closing)return;
      if(packs.isEmpty())Welcome.paragraph(this,s,"No icon packs installed. Install an ADW / Nova-compatible icon pack, then return here.");
      for(IconPacks.Pack pack:packs)settingRow(s,pack.name,pack.pkg.equals(IconPacks.selected(this))?"Selected":"",()->{
        bg(()->{boolean ok=IconPacks.select(this,pack.pkg);handler.post(()->{if(ok){Squircle.clear();refreshIcons();s.close();}else toast("This pack has no supported icon mappings");});});
      });
    });});show(s);
  }

  // ============================================================================================
  // Pins (your apps), migrated from Glint 4 without changing order or choices
  // ============================================================================================

  void loadPages(){
    HomePins store=new HomePins(this);
    ArrayList<ArrayList<HomePins.Pin>> pages=new HomePages(this).read();
    stackHome=Math.min(pages.size()-1,Integer.parseInt(prefs.getString(HomePages.STACK,"0")));
    while(grids.size()<pages.size()){AppGrid g=newGrid();if(editingHome)g.setEditing(true);grids.add(g);}
    while(grids.size()>Math.max(1,pages.size()))grids.remove(grids.size()-1);
    for(int i=0;i<grids.size();i++){
      ArrayList<AppGrid.Item> items=new ArrayList<>();
      if(i<pages.size())for(HomePins.Pin pin:pages.get(i))
        items.add(new AppGrid.Item(homeAppName(pin.pkg,pin.name),pin.pkg));
      grids.get(i).setItems(items);
    }
    attachPages();
    if(pager.position>grids.size()-1)pager.go(grids.size()-1,false);
    if(pitch>0){int rows=gridRows(pager.getHeight());for(int i=0;i<grids.size();i++)grids.get(i).maxRows=Math.max(1,rows-(i==stackHome?stackRows():0));}
    fitPages();
    if(hub!=null)updateBadges();
  }

  /** A grid of apps for one page, sized like the others so rows line up across pages. */
  AppGrid newGrid(){
    AppGrid g=new AppGrid(this,this);g.rowPitch=pitch>0?pitch:Glint.dp(this,96);
    if(pitch>0){g.maxRows=Math.max(1,gridRows(pager.getHeight())-(grids.size()==stackHome?stackRows():0));g.setIconSize(fittedIcon(pitch),labelsShown()&&pitch>=fittedIcon(pitch)+Glint.dp(this,22));}
    return g;
  }
  FrameLayout gridHolder(AppGrid g){
    if(g.getParent() instanceof FrameLayout)return (FrameLayout)g.getParent();
    FrameLayout f=new FrameLayout(this);f.setClipChildren(false);f.setClipToPadding(false);f.setPadding(Glint.dp(this,10),0,Glint.dp(this,10),0);
    f.addView(g,new FrameLayout.LayoutParams(-1,-1));
    return f;
  }
  /** Puts the first page (stack + apps) and one holder per further grid into the pager. */
  void attachPages(){
    ArrayList<View> views=new ArrayList<>();
    FrameLayout owner=stackHome>=0&&stackHome<grids.size()?gridHolder(grids.get(stackHome)):null;
    for(int i=page0.getChildCount()-1;i>=0;i--){
      View child=page0.getChildAt(i);
      if(child!=stackFrame&&child!=owner)page0.removeViewAt(i);
    }
    if(owner!=null&&owner.getParent()!=page0){
      if(owner.getParent() instanceof ViewGroup)((ViewGroup)owner.getParent()).removeView(owner);
      owner.setTranslationX(0);owner.setVisibility(View.VISIBLE);
      page0.addView(owner,new LinearLayout.LayoutParams(-1,0,1));
    }
    if(prefs.getBoolean("stack_below_apps",false))stackFrame.bringToFront();else if(owner!=null)owner.bringToFront();
    for(int i=0;i<grids.size();i++)views.add(i==stackHome?page0:gridHolder(grids.get(i)));
    pager.setPages(views);
    pageDots.count=dotCount();pageDots.setVisibility(dotCount()>1?View.VISIBLE:View.INVISIBLE);pageDots.invalidate();
    if(pager.getWidth()>0)layoutSpread(pager.getWidth());   // a second page turns a centred page into a spread
    pagerMoved(pager.position);
  }

  /**
   * Rows are spread to fill the page exactly, the same pitch on every page so icons line up as you swipe;
   * the Smart Stack takes the first two rows of page one, its card spanning from the top of the first row's
   * icons to the bottom of the second's, aligned to the icon columns like an iPhone widget.
   */
  int stackRows(){return prefs.getInt("home_stack_rows",2)==3?3:2;}
  boolean sizeDirty;int sizeSkips;
  void sizePages(int w,int h){
    if(w<=0||h<=0)return;
    // Chrome changed: let the pager take its new height, then size again (a no-op change ends the loop).
    if(fitChrome()){sizeDirty=true;pager.requestLayout();return;}   // the chrome moved: size the pages again before drawing
    layoutSpread(w);
    int rows=gridRows(h);
    // Rows share the page height evenly, as before; a tall window spreads them out no further than a comfortable rhythm.
    int next=Math.min(h/rows,Glint.dp(this,124));
    int slot=pager.slotWidth();
    int icon=fittedIcon(next),cell=(slot-Glint.dp(this,20))/4,side=Glint.dp(this,10)+(cell-icon)/2;
    int iconTop=Math.max(Glint.dp(this,2),(next-icon-Glint.dp(this,25))/2);
    LinearLayout.LayoutParams fl=(LinearLayout.LayoutParams)stackFrame.getLayoutParams();fl.height=next*stackRows();stackFrame.setLayoutParams(fl);
    FrameLayout.LayoutParams sl=(FrameLayout.LayoutParams)stack.getLayoutParams();sl.leftMargin=sl.rightMargin=side;sl.topMargin=iconTop;sl.height=next*(stackRows()-1)+icon;stack.setLayoutParams(sl);
    if(moveStack!=null){moveStack.setLayoutParams(new FrameLayout.LayoutParams(sl));((WidgetCorner)((FrameLayout)moveStack).getChildAt(1)).large=stackRows()==3;}
    FrameLayout.LayoutParams dl=(FrameLayout.LayoutParams)dots.getLayoutParams();dl.gravity=Gravity.RIGHT|Gravity.TOP;dl.rightMargin=0;dl.width=side;dl.topMargin=iconTop;dl.height=next*(stackRows()-1)+icon;dots.setLayoutParams(dl);
    boolean changed=next!=pitch;pitch=next;
    for(int i=0;i<grids.size();i++){AppGrid g=grids.get(i);g.rowPitch=next;g.maxRows=i==stackHome?rows-stackRows():rows;g.setIconSize(icon,labelsShown()&&next>=icon+labelRoom(22));g.requestLayout();}
    if(changed)fitPages();
  }
  /**
   * A short window (a tablet or unfolded screen on its side) gives the pages more height by tightening the space above
   * them and the dock below. A phone, upright, keeps exactly its usual spacing. True if anything changed.
   */
  boolean fitChrome(){
    if(root==null||root.getHeight()<=0||islandSpace==null)return false;
    boolean tight=root.getHeight()/getResources().getDisplayMetrics().density<720;
    // Tight still leaves the 44dp edit bar its height, so its buttons never sit on the stack while you rearrange.
    int space=Glint.dp(this,tight?46:56),dockMin=Glint.dp(this,tight?74:84),dockPad=Glint.dp(this,tight?5:10),pillGap=Glint.dp(this,tight?6:12);
    boolean changed=false;
    LinearLayout.LayoutParams il=(LinearLayout.LayoutParams)islandSpace.getLayoutParams();
    if(il.height!=space){il.height=space;islandSpace.setLayoutParams(il);changed=true;}
    if(dock.getMinimumHeight()!=dockMin||dock.getPaddingTop()!=dockPad){dock.setMinimumHeight(dockMin);dock.setPadding(dock.getPaddingLeft(),dockPad,dock.getPaddingRight(),dockPad);changed=true;}
    LinearLayout.LayoutParams pr=(LinearLayout.LayoutParams)pillRow.getLayoutParams();
    if(pr.bottomMargin!=pillGap){pr.bottomMargin=pillGap;pr.topMargin=tight?Glint.dp(this,2):Glint.dp(this,4);pillRow.setLayoutParams(pr);changed=true;}
    return changed;
  }
  /**
   * The grid's rows. Decided once, the first time Home fills a whole screen, then kept: a shorter window (landscape,
   * split screen, a fold, a different navigation bar) scales the rows to fit instead of pushing icons to other pages.
   */
  int gridRows(int pagerHeight){
    int saved=prefs.getInt(GRID_ROWS,0);if(saved>=3)return saved;
    int room=pagerHeight;
    if(getResources().getConfiguration().smallestScreenWidthDp>=600&&root!=null&&root.getHeight()>0){
      // A screen that turns (tablet, unfolded inner screen): rows must also fit on its side, as Launcher3 sizes its
      // grid, so turning it never squeezes them. Same chrome, short side for height.
      try{Rect max=getWindowManager().getMaximumWindowMetrics().getBounds();room=Math.min(room,Math.min(max.width(),max.height())-(root.getHeight()-pagerHeight));}catch(Throwable ignored){}
    }
    int fit=Math.max(4,(int)(room/(float)Glint.dp(this,96)));
    // Never fewer rows than the pages you already have use: an upgrade (or a first run on a turned screen) scales the
    // rows to fit rather than moving a single icon.
    fit=Math.max(fit,rowsInUse());
    if(wholeScreen())prefs.edit().putInt(GRID_ROWS,fit).apply();
    return fit;
  }
  int rowsInUse(){
    int need=0;
    for(int i=0;i<grids.size();i++){AppGrid g=grids.get(i);int last=g.items.size();while(last>0&&g.items.get(last-1).empty())last--;need=Math.max(need,(last+3)/4+(i==stackHome?stackRows():0));}
    return need;
  }
  boolean rowsDecided(){return prefs.getInt(GRID_ROWS,0)>=3;}
  /** Home fills its display (not split screen, a freeform window or a moment mid-resize). */
  boolean wholeScreen(){
    if(isInMultiWindowMode())return false;
    try{Rect now=getWindowManager().getCurrentWindowMetrics().getBounds(),max=getWindowManager().getMaximumWindowMetrics().getBounds();return now.width()>=max.width()*0.98f&&now.height()>=max.height()*0.98f;}catch(Throwable t){return true;}
  }
  /** The icon for a row pitch: the chosen size when it fits with its label, smaller when rows are tight. */
  int fittedIcon(int rowPitch){
    int chosen=Glint.dp(this,iconDp());
    int room=rowPitch-labelRoom(26);   // a label and its gap, at the current text size
    if(room>=chosen)return chosen;
    if(room>=Glint.dp(this,32))return room;   // names you turned on stay: the icons shrink a little first
    return Math.max(Glint.dp(this,30),rowPitch-Glint.dp(this,12));   // too short for names at all
  }
  /** A label line (11.5sp) and its gap, in px: {@code baseDp} at normal text size, more with larger text. */
  int labelRoom(int baseDp){
    float scale=getResources().getConfiguration().fontScale,d=getResources().getDisplayMetrics().density;
    return Glint.dp(this,baseDp)+Math.round(Math.max(0f,scale-1f)*11.5f*1.25f*d);
  }
  /** Icon size in dp, chosen separately for phone-width and spread-width windows. */
  float iconDp(){
    SharedPreferences a=getSharedPreferences("appearance",0);
    int size=wideWindow()?a.getInt("icon_size_wide",a.getInt("icon_size",1)):a.getInt("icon_size",1);
    return size==0?54:size==2?66:60;
  }
  /** Tablet-width or unfolded: 600dp or more across. */
  boolean wideWindow(){
    int w=pager!=null&&pager.getWidth()>0?pager.getWidth():root!=null?root.getWidth():0;
    return w>0&&w/getResources().getDisplayMetrics().density>=600;
  }
  boolean labelsShown(){return getSharedPreferences("appearance",0).getBoolean("icon_labels",true);}

  // ---------------- The spread and the fold ----------------

  /** A wide window shows two pages at once; the gutter between them sits on the fold or hinge when there is one. */
  static final int MIN_SPREAD_PAGE_DP=360;
  void layoutSpread(int w){
    float d=getResources().getDisplayMetrics().density;
    boolean wide=w/d>=600&&grids.size()>0;
    if(lastWide==null||wide!=lastWide){lastWide=wide;if(dock!=null&&dock.getChildCount()>0){buildDock();updateBadges();}}   // the dock becomes a capsule, or full width again
    if(!wide){int before=pager.span;pager.spread(1,0,w,0);centerChrome(-1);if(before!=1)spreadChanged();return;}
    int margin=Glint.dp(this,12),gutter=Glint.dp(this,28),maxSlot=Glint.dp(this,560);
    // A spread only where each page gets at least a phone's width; narrower wide windows keep one centred page.
    boolean roomForTwo=(w-2*margin-gutter)/2>=Glint.dp(this,MIN_SPREAD_PAGE_DP);
    int hingeL=-1,hingeR=-1;
    // A fold reported for the previous window shape is ignored until Posture reports the new one.
    Rect window=getWindowManager().getCurrentWindowMetrics().getBounds();
    if(fold!=null&&fold.vertical()&&Posture.valid(fold.bounds,window.width(),window.height())){
      int[] at=new int[2];pager.getLocationInWindow(at);
      hingeL=fold.bounds.left-at[0];hingeR=fold.bounds.right-at[0];
      if(hingeL<=0||hingeR>=w){hingeL=hingeR=-1;}
    }
    int left,slot,gap;
    if(grids.size()<2&&(hingeL<=0||!fold.occluding())||hingeL<=0&&!roomForTwo){
      // A single page on a wide screen sits centred at a readable width rather than in half of an empty spread.
      // A fold line hides nothing, so a lone page stays centred across it, bent or flat: the crease falls between its
      // middle columns, and unfolding (which passes through half-open) never makes the page jump aside and back.
      // Only a hinge that hides pixels (a dual-screen gap) keeps the lone page on one side of it.
      if(homeDrag!=null&&homeDrag.active()&&pager.span>1)return;   // never change shape under a drag
      slot=Math.min(w-2*margin,Glint.dp(this,600));int before=pager.span;
      pager.spread(1,(w-slot)/2,slot,w-slot);centerChrome(-1);if(before!=1)spreadChanged();return;
    }
    if(homeDrag!=null&&homeDrag.active()&&pager.span<2)return;
    if(hingeL>0){
      // Each page fills its own side of the hinge, its inner edge a gutter's half away from it.
      int half=Math.max(Glint.dp(this,14),fold.occluding()?Glint.dp(this,10):gutter/2);
      int leftRoom=hingeL-half-margin,rightRoom=w-margin-(hingeR+half);
      slot=Math.max(1,Math.min(Math.min(leftRoom,rightRoom),maxSlot));
      left=hingeL-half-slot;gap=(hingeR+half)-(left+slot);
    }else{
      slot=Math.max(1,Math.min((w-2*margin-gutter)/2,maxSlot));
      left=(w-2*slot-gutter)/2;gap=gutter;
    }
    int before=pager.span;
    pager.spread(2,left,slot,gap);
    centerChrome(hingeL>0?(hingeL+hingeR)/2:-1);
    if(before!=2)spreadChanged();
  }
  /** Moving between one page and a spread: show the page you last touched, and refresh what sizes itself to a page. */
  void spreadChanged(){
    if(pager==null)return;
    int target=Math.max(0,Math.min(grids.size()-1,touchedPage));
    if(homePos>-0.5f){pager.go(target,false);}
    pageDots.count=dotCount();pageDots.setVisibility(dotCount()>1?View.VISIBLE:View.INVISIBLE);pageDots.invalidate();
    buildDock();updateBadges();
    if(homeDrag!=null&&homeDrag.active())homeDrag.clear();
    sizeDirty=true;pager.requestLayout();   // the stack's margins and the rows follow the new page width before drawing
  }
  int dotCount(){return pager==null||pager.span<2?grids.size():(grids.size()+1)/2;}
  /** The page shown at rest that holds index i (both pages of a spread). */
  boolean pageShown(int i){if(homePos<-0.5f)return false;int rest=pager.normalize(Math.max(0,Math.round(homePos)));return i>=rest&&i<rest+pager.span&&Math.abs(homePos-rest)<0.5f;}

  /** Keeps the dock, island and Search pill off a hinge: centered normally, beside the hinge when one splits the screen. */
  int hingeX=-1;Boolean lastWide;
  void centerChrome(int hingeCenter){
    boolean changed=hingeX!=hingeCenter;hingeX=hingeCenter;
    if(changed&&dock!=null){buildDock();updateBadges();}
    if(island!=null){
      FrameLayout.LayoutParams ip=(FrameLayout.LayoutParams)island.getLayoutParams();
      int side=Glint.dp(this,25);int l=side+insetLeft,r=side+insetRight;
      if(hingeCenter>0){int w=root.getWidth();int half=Glint.dp(this,20);l=Math.max(l,hingeCenter+half);}   // the live island moves to the right-hand screen
      else if(wideWindow()){int w=root.getWidth();int max=Glint.dp(this,560);int extra=Math.max(0,(w-l-r-max)/2);l+=extra;r+=extra;}
      if(ip.leftMargin!=l||ip.rightMargin!=r){ip.leftMargin=l;ip.rightMargin=r;island.setLayoutParams(ip);}
    }
    if(searchPill!=null)searchPill.post(this::centerSearchPill);
    // The widget wall keeps a readable column on a wide screen rather than stretching each card edge to edge.
    if(todayView!=null&&todayView.scroll!=null&&root!=null){
      FrameLayout.LayoutParams tl=(FrameLayout.LayoutParams)todayView.scroll.getLayoutParams();
      int want=wideWindow()?Math.min(root.getWidth(),Glint.dp(this,640)):-1;int lm=0,grav=Gravity.CENTER_HORIZONTAL;
      android.graphics.Rect book=Overlay.bookFold;
      if(book!=null&&book.left>Glint.dp(this,200)){   // in book posture, Today reads on the left page, clear of the crease
        int[] at=new int[2];root.getLocationInWindow(at);int foldL=book.left-at[0];
        want=Math.min(Glint.dp(this,640),foldL-Glint.dp(this,24));lm=Math.max(0,(foldL-want)/2);grav=Gravity.LEFT;}
      if(tl.width!=want||tl.leftMargin!=lm||tl.gravity!=grav){tl.width=want;tl.leftMargin=lm;tl.gravity=grav;todayView.scroll.setLayoutParams(tl);}
    }
  }
  void foldChanged(){
    android.util.Log.i("GlintHome","posture "+(fold==null?"none":fold));
    if(pager==null)return;
    if(homeDrag!=null&&homeDrag.active())homeDrag.clear();   // an interrupted drag returns its icon home
    if(pager.getWidth()>0)sizePages(pager.getWidth(),pager.getHeight());
    applyTabletop();applyHinge();
  }
  /** Follow Android's rotation lock on tablets and unfolded screens; a phone-width Home stays upright, like iPhone. */
  void applyOrientation(){
    // NOSENSOR means "the device's natural orientation": upright on a phone, but landscape on a tablet whose Display
    // size has made it narrower than 600dp. There, Home follows the rotation lock like any other wide screen.
    boolean phone=getResources().getConfiguration().smallestScreenWidthDp<600&&naturalPortrait();
    int want=phone?android.content.pm.ActivityInfo.SCREEN_ORIENTATION_NOSENSOR:android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
    if(getRequestedOrientation()!=want)setRequestedOrientation(want);
  }
  boolean naturalPortrait(){
    try{
      Rect b=getWindowManager().getMaximumWindowMetrics().getBounds();int r=getDisplay().getRotation();
      boolean sideways=r==android.view.Surface.ROTATION_90||r==android.view.Surface.ROTATION_270;
      return (b.height()>=b.width())!=sideways;
    }catch(RuntimeException e){return true;}
  }
  int lastNight=-1;
  @Override public void onConfigurationChanged(android.content.res.Configuration c){
    super.onConfigurationChanged(c);
    applyOrientation();
    int night=c.uiMode&android.content.res.Configuration.UI_MODE_NIGHT_MASK;
    if(lastNight>=0&&night!=lastNight){Squircle.clear();refreshIcons();}   // night-following icon styles change at once
    lastNight=night;
    // Overlays anchored to old positions close; everything else relays out in place, so nothing flashes or resets.
    for(Overlay o:new ArrayList<>(open))if(o instanceof Overlay.IconMenu)o.close();
    if(homeDrag!=null&&homeDrag.active())homeDrag.clear();
    root.requestApplyInsets();root.requestLayout();
    GlassWallpaper.refresh(this,prefs.getBoolean("system_wallpaper",false)&&!DaylightView.liveWallpaperActive(this));
    sizeDirty=true;   // sized in the next traversal, before it draws (see the pager's pre-draw listener)
  }

  // ---------------- Postures ----------------

  TabletopGlance glance;View spine;
  /** The pages' opacity is one product: the page overview hides them, tabletop fades them; nothing else writes it. */
  float pagesAlpha=1f;boolean pagesHidden;android.animation.ValueAnimator pagesFade;
  void applyPagesAlpha(){if(pager!=null)pager.setAlpha(pagesHidden?0f:pagesAlpha);}
  void fadePages(float to,Runnable end){
    if(pagesFade!=null)pagesFade.cancel();
    pagesFade=android.animation.ValueAnimator.ofFloat(pagesAlpha,to).setDuration(to<pagesAlpha?160:220);
    // One driver for both, so the glance and the pages always add up to one screen (never both at full strength).
    pagesFade.addUpdateListener(a->{pagesAlpha=(Float)a.getAnimatedValue();applyPagesAlpha();if(glance!=null)glance.setAlpha(1f-pagesAlpha);});
    pagesFade.addListener(new android.animation.AnimatorListenerAdapter(){boolean cancelled;
      @Override public void onAnimationCancel(android.animation.Animator a){cancelled=true;}
      @Override public void onAnimationEnd(android.animation.Animator a){if(!cancelled&&end!=null)end.run();}});
    pagesFade.start();
  }
  boolean tabletop(){return glance!=null&&glance.getVisibility()==View.VISIBLE&&fold!=null&&fold.tabletop();}
  /**
   * Tabletop (half-open, fold across): the upper half becomes a glance (time, what's playing), the flat lower half
   * keeps the controls and the dock. Pages stay as they are and come back the moment the phone opens flat.
   */
  void applyTabletop(){
    boolean on=fold!=null&&fold.tabletop()&&stage!=null;
    if(on){
      if(glance==null){glance=new TabletopGlance(this);stage.addView(glance,new FrameLayout.LayoutParams(-1,-1));}
      int[] at=new int[2];stage.getLocationInWindow(at);
      glance.place(fold.bounds.top-at[1],fold.bounds.bottom-at[1],0);
      FrameLayout.LayoutParams gl=(FrameLayout.LayoutParams)glance.getLayoutParams();gl.topMargin=islandSpace==null?0:islandSpace.getHeight()+column.getPaddingTop();glance.setLayoutParams(gl);
      glance.place(fold.bounds.top-at[1]-gl.topMargin,fold.bounds.bottom-at[1]-gl.topMargin,0);
      glance.update(hub.media());
      if(glance.getVisibility()!=View.VISIBLE){
        // A short crossfade, the pages giving way to the glance (no movement under Reduce Motion).
        boolean motion=StudioMotion.enabled(this);
        glance.animate().cancel();
        glance.setAlpha(motion?0f:1f);glance.setVisibility(View.VISIBLE);
        if(motion)fadePages(0f,()->{if(tabletop())pager.setVisibility(View.INVISIBLE);});
        else{if(pagesFade!=null)pagesFade.cancel();pagesAlpha=0f;applyPagesAlpha();pager.setVisibility(View.INVISIBLE);}
      }
      if(homeDrag!=null&&homeDrag.active())homeDrag.clear();
    }else if(glance!=null&&glance.getVisibility()==View.VISIBLE){
      boolean motion=StudioMotion.enabled(this);
      glance.animate().cancel();
      pager.setVisibility(View.VISIBLE);
      if(motion)fadePages(1f,()->{if(!(fold!=null&&fold.tabletop()))glance.setVisibility(View.GONE);});
      else{if(pagesFade!=null)pagesFade.cancel();pagesAlpha=1f;applyPagesAlpha();glance.setVisibility(View.GONE);}
    }
  }
  /**
   * Book posture (half-open, fold running top to bottom): a soft shade gathers at the spine and each page leans a few
   * degrees toward you, following the hinge where the hardware reports its angle. Flat again, both are gone.
   */
  void applyHinge(){
    if(pager==null||stage==null)return;
    boolean book=fold!=null&&fold.book()&&pager.span>1&&hingeX>0;
    // Overlays keep to one half of the book (see Overlay.bookFold); the Today column keeps to the left page.
    android.graphics.Rect band=fold!=null&&fold.book()&&fold.vertical()?new android.graphics.Rect(fold.bounds):null;
    if(!java.util.Objects.equals(band,Overlay.bookFold)){Overlay.bookFold=band;for(Overlay o:open)o.requestLayout();centerChrome(hingeX>0?hingeX:-1);}
    float open=Float.isNaN(hingeAngle)?(fold!=null&&fold.halfOpen?135f:180f):Glint.clamp(hingeAngle,0,180);
    float bend=book?Glint.clamp((180f-open)/90f,0f,1f):0f;
    float lean=StudioMotion.enabled(this)?bend*LEAN_DEGREES:0f;
    float d=getResources().getDisplayMetrics().density;
    for(int i=0;i<pager.pages.size();i++){
      View p=pager.pages.get(i);
      if(lean>0.01f&&pager.shows(i)){boolean left=i==pager.page;p.setCameraDistance(14000*d);p.setPivotX(left?p.getWidth():0);p.setPivotY(p.getHeight()/2f);p.setRotationY(left?-lean:lean);}
      else if(p.getRotationY()!=0)p.setRotationY(0);
    }
    if(spine==null&&book){
      spine=new View(this);spine.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      spine.setBackground(new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,new int[]{0x00000000,0x66000000,0x00000000}));
      stage.addView(spine,new FrameLayout.LayoutParams(Glint.dp(this,72),-1));
    }
    if(spine!=null){
      spine.setVisibility(bend>0.01f?View.VISIBLE:View.GONE);
      if(book){int[] at=new int[2],st=new int[2];pager.getLocationInWindow(at);stage.getLocationInWindow(st);spine.setTranslationX(at[0]-st[0]+hingeX-Glint.dp(this,36));}
      spine.setAlpha(bend);
    }
  }
  static final float LEAN_DEGREES=4f;

  /** Keeps every page within what fits: an icon pushed past the end moves to the start of the next page. */
  void fitPages(){fitPages(null);}
  void fitPages(AppGrid dropPage){
    // Until the rows are decided (Home has never filled a whole screen), overflow waits hidden rather than moving.
    if(pitch<=0||!rowsDecided())return;
    // A restored arrangement (Undo, Redo, a backup) comes back exactly: rows grow to hold it rather than move icons.
    if(restoringArrangement){restoringArrangement=false;int need=rowsInUse();if(need>prefs.getInt(GRID_ROWS,0)){prefs.edit().putInt(GRID_ROWS,need).apply();if(pager.getWidth()>0)sizePages(pager.getWidth(),pager.getHeight());}}
    boolean moved=false;
    for(int i=0;i<grids.size();i++){
      AppGrid g=grids.get(i);int cap=g.capacity();
      if(g.items.size()<=cap)continue;
      // Empty spots give way first; only then do icons move on to the next page.
      ArrayList<AppGrid.Item> all=new ArrayList<>(g.items);
      for(int k=all.size()-1;k>=0&&all.size()>cap&&g!=dropPage;k--)if(all.get(k).empty())all.remove(k);
      if(all.size()<=cap){g.setItems(all);moved=true;continue;}
      ArrayList<AppGrid.Item> keep=new ArrayList<>(all.subList(0,cap)),over=new ArrayList<>(all.subList(cap,all.size()));
      if(i+1>=grids.size()){AppGrid n=newGrid();if(editingHome)n.setEditing(true);grids.add(n);}
      AppGrid next=grids.get(i+1);ArrayList<AppGrid.Item> after=new ArrayList<>(over);after.addAll(next.items);
      g.setItems(keep);next.setItems(after);moved=true;
    }
    if(moved){attachPages();savePages();}
  }
  /** Empty pages go away when you finish editing (the first page always stays). */
  /** The spread or centred page that the page count calls for, once a drag that held the old shape has ended. */
  void shapeAfterDrag(){if(pager!=null&&pager.getWidth()>0&&(homeDrag==null||!homeDrag.active()))layoutSpread(pager.getWidth());}
  void dropEmptyPages(){
    int oldPage=pager.page;AppGrid visibleGrid=currentGrid();boolean dropped=false;
    for(int i=grids.size()-1;i>=1;i--)if(i!=stackHome&&grids.get(i).items.isEmpty()){grids.remove(i);if(i<stackHome)stackHome--;dropped=true;}
    if(dropped){int page=grids.indexOf(visibleGrid);attachPages();pager.go(page<0?Math.min(oldPage,grids.size()-1):page,false);savePages();}
  }
  void savePages(){
    ArrayList<ArrayList<HomePins.Pin>> pages=new ArrayList<>();
    for(AppGrid g:grids){ArrayList<HomePins.Pin> list=new ArrayList<>();for(AppGrid.Item it:g.items)list.add(new HomePins.Pin(it.name,it.pkg));pages.add(list);}
    new HomePages(this).write(pages,null,stackHome);
  }

  @Override public void lift(AppGrid grid,AppGrid.Tile tile){homeDrag.fromHome(grid,tile);}

  final PenHover penHover=new PenHover();
  final PenEdgeScroll penEdge=new PenEdgeScroll();
  @Override public boolean dispatchGenericMotionEvent(MotionEvent e){
    int action=e.getActionMasked();
    if(action==MotionEvent.ACTION_HOVER_MOVE||action==MotionEvent.ACTION_HOVER_ENTER||action==MotionEvent.ACTION_HOVER_EXIT){
      View surface=open.isEmpty()?stage:open.get(open.size()-1);
      if(surface instanceof LibraryPanel){
        LibraryPanel panel=(LibraryPanel)surface;
        if(panel.menu!=null)surface=panel.menu;
        else if(panel.expanded!=null)surface=panel.expanded;
      }
      if(penEdge.move(surface,e)){penHover.clear();if(liquid!=null)liquid.hoverAway();return true;}
      if(liquid!=null&&liquid.hover(e)){penHover.clear();return super.dispatchGenericMotionEvent(e);}
      penHover.move(surface,e);
    }
    return super.dispatchGenericMotionEvent(e);
  }
  boolean blankEditTap;
  float blankEditX,blankEditY;
  boolean isBlankEditPoint(float x,float y){
    if(over(searchPill,x,y)||over(stack,x,y)||over(dots,x,y)||over(stackBadge,x,y))return false;
    for(int i=0;i<editBar.getChildCount();i++){
      View control=editBar.getChildAt(i);
      if(control.isClickable()&&over(control,x,y))return false;
    }
    for(int i=0;i<dock.getChildCount();i++){
      FrameLayout cell=(FrameLayout)dock.getChildAt(i);
      if(over(cell.getChildAt(0),x,y))return false;
    }
    AppGrid g=currentGrid();
    if(g!=null)for(AppGrid.Tile tile:g.tiles){
      if(!tile.item.empty()&&(over(tile.icon,x,y)||over(tile.label,x,y)||over(tile.badge,x,y)))return false;
    }
    return true;
  }
  boolean finishBlankEditTap(MotionEvent e){
    int action=e.getActionMasked();
    float x=e.getRawX(),y=e.getRawY();
    if(action==MotionEvent.ACTION_DOWN){
      blankEditTap=editingHome&&open.isEmpty()&&!draggingHomeIcon()&&isBlankEditPoint(x,y);
      blankEditX=x;blankEditY=y;
    }else if(blankEditTap){
      if(action==MotionEvent.ACTION_POINTER_DOWN||action==MotionEvent.ACTION_CANCEL||
          Math.hypot(x-blankEditX,y-blankEditY)>ViewConfiguration.get(this).getScaledTouchSlop())blankEditTap=false;
      if(action==MotionEvent.ACTION_UP){
        boolean finish=blankEditTap&&editingHome&&open.isEmpty()&&!draggingHomeIcon()&&isBlankEditPoint(x,y);
        blankEditTap=false;
        if(finish){
          MotionEvent cancel=MotionEvent.obtain(e);cancel.setAction(MotionEvent.ACTION_CANCEL);
          super.dispatchTouchEvent(cancel);cancel.recycle();setEditing(false);return true;
        }
      }
    }
    return false;
  }
  boolean draggingHomeIcon(){return homeDrag!=null&&homeDrag.active();}
  @Override public boolean dispatchTouchEvent(MotionEvent e){
    if(liquid!=null)liquid.touch(e);
    if(e.getActionMasked()==MotionEvent.ACTION_DOWN){
      if(stackResize!=null&&stackResize.active&&!stackResize.tracking&&moveStack!=null&&!over(((FrameLayout)moveStack).getChildAt(1),e.getRawX(),e.getRawY()))stackResize.finishNow();
      penHover.clear();penEdge.stop();
      if(launchSpring!=null&&launchSpring.running&&launchSpring.target==1)launchSpring.snap(1);
    }
    if(finishBlankEditTap(e))return true;
    if(stage!=null&&stage.catchPageAfterDismissal(e))return true;
    if(homeDrag!=null){
      homeDrag.observe(e);
      if(homeDrag.active()||homeDrag.finishingTouch){
        if(homeDrag.cancelChild){
          homeDrag.cancelChild=false;
          MotionEvent cancel=MotionEvent.obtain(e);cancel.setAction(MotionEvent.ACTION_CANCEL);
          super.dispatchTouchEvent(cancel);cancel.recycle();
        }
        homeDrag.touch(e);return true;
      }
    }
    return super.dispatchTouchEvent(e);
  }
  void goHome(boolean animate){if(animate&&StudioMotion.enabled(this))pager.settle(0,0);else pager.go(0,false);}

  float todayT;int bottomInset;
  /** Everything that follows the pages: the Today View sliding in, the dock and search stepping aside, the dots. */
  void pagerMoved(float pos){
    if(homeDrag!=null)homeDrag.onPageMotion();
    positionStackBadge();
    boolean weatherPage=stackHome>=0&&pageShown(stackHome);
    homePos=pos;
    if(weatherPage!=(stackHome>=0&&pageShown(stackHome)))weatherLive();
    float w=Math.max(1,root.getWidth());
    float t=Math.max(0,Math.min(1,-pos));todayT=t;
    if(todayView!=null){todayView.setTranslationX((-1-pos)*w);todayView.setVisibility(t>0.001f?View.VISIBLE:View.INVISIBLE);todayView.setReveal(t);}
    todayScrim.setAlpha(t);todayScrim.setVisibility(t>0.001f?View.VISIBLE:View.INVISIBLE);
    dock.setTranslationY(t*(dock.getHeight()+bottomInset+Glint.dp(this,12)));dock.setAlpha(1-t);
    pillRow.setTranslationY(t*Glint.dp(this,40));pillRow.setAlpha(1-t);
    pageDots.position(Math.max(0,pos)/Math.max(1,pager.span));
    // Turning pages shows the dots; they fold back into Search once the pages have been still for a moment.
    if(Math.abs(pos-lastDotsPos)>0.002f&&pos>=0&&dotCount()>1){lastDotsPos=pos;morphTo(1);handler.removeCallbacks(backToSearch);handler.postDelayed(backToSearch,900);}
    lastDotsPos=pos;

    for(AppGrid g:grids)if(g.getParent()!=null&&((View)g.getParent()).getVisibility()==View.VISIBLE)g.wake();
    applyFocus();
  }
  boolean paging;
  // ---- Search ⇄ page dots ----
  int searchW;Drawable searchGlyph;float morph,lastDotsPos;Spring morphS;
  final Runnable backToSearch=()->{if(paging){handler.postDelayed(this.backToSearch,400);return;}morphTo(0);};
  void morphTo(float t){
    if(!StudioMotion.enabled(this)){applyMorph(t);return;}
    if(morphS==null)morphS=new Spring(pillRow,morph,this::applyMorph,0.002f).tune(new float[]{0.34f,0.9f});
    if(morphS.target!=t)morphS.to(t);
  }
  void applyMorph(float m){
    morph=m;TextView pill=(TextView)searchPill;
    int n=Math.max(2,pageDots.count);int dotsW=Math.round(n*Glint.dp(this,7)+(n-1)*Glint.dp(this,9)+Glint.dp(this,26));
    // Mid-morph the pill's edges move directly (no layout pass, so Home doesn't re-measure every frame); at rest the
    // width is written to its layout so it stays put.
    int w=Math.round(searchW+(dotsW-searchW)*m);ViewGroup.LayoutParams lp=pill.getLayoutParams();
    boolean rest=m<=0.001f||m>=0.999f;
    if(rest){if(lp.width!=w){lp.width=w;pill.setLayoutParams(lp);}}
    centerSearchPill();
    ((FadeLabel)pill).fade(Math.max(0,1-m*4f));   // the word only shows while the pill is nearly wide enough for it
    pageDots.setAlpha(Math.max(0,Math.min(1,(m-0.18f)/0.45f)));   // overlaps the word's fade: the pill is never empty
    pill.setContentDescription(editingHome?"Edit Home pages":m>0.5f?"Pages":"Search");
  }
  /** Use one parent-space center during both the direct bounds animation and final layout. */
  void centerSearchPill(){
    if(searchPill==null||pageDots==null||pillRow.getWidth()==0)return;
    int n=Math.max(2,pageDots.count);
    int dotsW=Math.round(n*Glint.dp(this,7)+(n-1)*Glint.dp(this,9)+Glint.dp(this,26));
    int w=Math.round(searchW+(dotsW-searchW)*morph);
    int available=pillRow.getWidth()-pillRow.getPaddingLeft()-pillRow.getPaddingRight();
    int left=pillRow.getPaddingLeft()+(available-w)/2;
    // Across a hinge the pill (and the dots it becomes) moves to the middle of the left-hand page, off the fold.
    int shift=hingeX>0&&pager!=null&&pager.span>1?Math.round(pager.slotLeft+pager.slotWidth/2f-pillRow.getWidth()/2f):0;
    left+=shift;pageDots.setTranslationX(shift);
    searchPill.setLeft(left);searchPill.setRight(left+w);
    // Odd widths need half a pixel to share the dots' exact center; do not accumulate rounding.
    float offset=restingGlassX(searchPill);
    Spring.on(searchPill,Spring.X).snapQuiet(offset);
  }
  float restingGlassX(View v){
    if(v!=searchPill)return 0;
    int available=pillRow.getWidth()-pillRow.getPaddingLeft()-pillRow.getPaddingRight();
    return (available-v.getWidth())/2f-(available-v.getWidth())/2;
  }
  void pagesSettled(){
    if(homePos>-0.01f&&!pager.shows(touchedPage))touchedPage=pager.page;
  }

  /** Editing is one state for every page. */
  void openPages(){if(open.isEmpty()&&!homeDrag.active())show(new PageOverview(this));}
  void setEditing(boolean on){editing(on);}

  @Override public Bitmap icon(String pkg,int px){
    if(pkg.equals("@tools"))return folderIcon(px,true);
    return Squircle.app(this,pkg,px);
  }
  /** Folders on Home and in the dock are live glass, the same material as the widgets and the dock. */
  @Override public boolean glassTile(String pkg){return pkg!=null&&(pkg.equals("@tools")||Folders.is(pkg));}
  @Override public Bitmap tileIcon(String pkg,int px){
    if(pkg.equals("@tools"))return folderIcon(px,false);
    return Folders.is(pkg)?Squircle.folderApps(this,pkg,px):icon(pkg,px);
  }

  static final String[] TOOLS_INSIDE={"@assistant","@code","@tool:Exposure desk","@tool:Horizon","@tool:Digital slate","com.samsung.android.app.galaxyraw","com.motioncam.pro","com.adobe.lrmobile","com.github.android"};
  Bitmap folderIcon(int px,boolean plate){
    String key="@tools@"+px+(plate?"":"|glass");Bitmap hit=Squircle.cache.get(key);if(hit!=null)return hit;
    Bitmap b=Squircle.folder(this,TOOLS_INSIDE,px,plate);
    Squircle.cache.put(key,b);return b;
  }

  // AppGrid.Host ---------------------------------------------------------------------------------
  @Override public void open(AppGrid.Item item,View tile){
    if(item.pkg.equals("@tools")){openTools(tile);return;}
    if(Folders.is(item.pkg)){openFolder(item.pkg,tile);return;}
    launch(item.pkg,tile);
  }
  @Override public void menu(AppGrid.Item item,int index,View tile){showMenu(item,index,tile);}
  @Override public void menuMoved(){for(Overlay o:new ArrayList<>(open))if(o instanceof Overlay.IconMenu){Overlay.IconMenu m=(Overlay.IconMenu)o;m.lifted.setVisibility(View.INVISIBLE);if(m.anchorView!=null)m.anchorView.setVisibility(View.VISIBLE);o.close();o.progress.snap(0);}}
  @Override public void editing(boolean on){
    if(on==editingHome)return;
    if(!on&&stackResize!=null&&stackResize.active)stackResize.finishNow();
    editingHome=on;((TextView)searchPill).setText(on?"Pages":"Search");searchPill.setContentDescription(on?"Edit Home pages":"Search");
    for(AppGrid g:grids)g.setEditing(on);
    if(on&&homePos<0)goHome(true);
    island.animate().alpha(on?0:1).setDuration(160).start();
    editBar.setVisibility(View.VISIBLE);editBar.setAlpha(on?0:1);editBar.animate().alpha(on?1:0).setDuration(180).withEndAction(()->{if(!editingHome)editBar.setVisibility(View.INVISIBLE);}).start();
    if(on)Haptics.pick(pager);
    if(on)updateHistoryButtons();
    for(Overlay o:new ArrayList<>(open))if(o instanceof Overlay.IconMenu)o.close();
    stackBadge(on);stackMoveHandle(on);
    if(!on){fitPages();dropEmptyPages();savePages();}
  }
  View moveStack;StackResize stackResize;
  final Object stackDragToken=new Object();
  void stackMoveHandle(boolean on){
    if(moveStack==null&&on){
      FrameLayout edit=new FrameLayout(this);moveStack=edit;
      stackFrame.addView(edit,new FrameLayout.LayoutParams((FrameLayout.LayoutParams)stack.getLayoutParams()));
      View face=new View(this);face.setContentDescription("Move stack");edit.addView(face,new FrameLayout.LayoutParams(-1,-1));
      face.setOnClickListener(v->placeStack(!prefs.getBoolean("stack_below_apps",false)));
      face.setOnLongClickListener(v->{Haptics.pick(v);return v.startDragAndDrop(android.content.ClipData.newPlainText("Move stack",""),new View.DragShadowBuilder(stack),stackDragToken,0);});
      if(stackResize==null)stackResize=new StackResize(this);
      WidgetCorner corner=new WidgetCorner(this,"stack",stackRows()==3,large->stackResize.select(large));
      corner.resize=stackResize;corner.top=prefs.getBoolean("stack_below_apps",false);
      edit.addView(corner,new FrameLayout.LayoutParams(Glint.dp(this,48),Glint.dp(this,48),Gravity.RIGHT|(corner.top?Gravity.TOP:Gravity.BOTTOM)));
      page0.setOnDragListener((v,event)->{
        if(event.getLocalState()!=stackDragToken)return false;
        if(event.getAction()==DragEvent.ACTION_DROP){placeStack(event.getY()>v.getHeight()/2f);Haptics.drop(v);}
        return true;
      });
    }
    if(moveStack!=null){
      ((WidgetCorner)((FrameLayout)moveStack).getChildAt(1)).large=stackRows()==3;
      moveStack.setVisibility(on?View.VISIBLE:View.GONE);
    }
  }
  void placeStack(boolean below){
    if(stackResize!=null&&stackResize.active)stackResize.finishNow();
    prefs.edit().putBoolean("stack_below_apps",below).apply();attachPages();if(moveStack!=null){WidgetCorner corner=(WidgetCorner)((FrameLayout)moveStack).getChildAt(1);corner.top=below;FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)corner.getLayoutParams();lp.gravity=Gravity.RIGHT|(below?Gravity.TOP:Gravity.BOTTOM);corner.setLayoutParams(lp);corner.invalidate();}
  }
  View stackBadge;
  /** In edit mode the Smart Stack gets the same remove badge as the icons; it removes the page showing. */
  void stackBadge(boolean on){
    if(!on){if(stackBadge!=null)stackBadge.animate().scaleX(0).scaleY(0).setDuration(150).withEndAction(()->stackBadge.setVisibility(View.GONE)).start();return;}
    if(stackBadge==null){
      stackBadge=new View(this){final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        @Override protected void onDraw(Canvas cv){float r=getWidth()/2f;p.setStyle(Paint.Style.FILL);p.setColor(0xF2E9E9EE);cv.drawCircle(r,r,r,p);p.setColor(0x33000000);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(Glint.dp(getContext(),0.8f));cv.drawCircle(r,r,r-1,p);p.setStyle(Paint.Style.FILL);p.setColor(0xFF1C1C1E);float w=r*0.9f,hh=Math.max(2,r*0.18f);cv.drawRoundRect(r-w/2,r-hh/2,r+w/2,r+hh/2,hh/2,hh/2,p);}};
      stackBadge.setElevation(Glint.dp(this,8));
      stackBadge.setOnClickListener(v->{if(stackPages.size()<=1||stack.page<0||stack.page>=stackPages.size())return;Haptics.confirm(v);removePage(stackPages.get(stack.page));});
      root.addView(stackBadge,new FrameLayout.LayoutParams(Glint.dp(this,24),Glint.dp(this,24)));
    }
    positionStackBadge();
    stackBadge.setContentDescription("Remove "+(stack.page>=0&&stack.page<stackPages.size()?widgets.name(stackPages.get(stack.page)):"widget")+" from the stack");
    stackBadge.setVisibility(stackPages.size()>1?View.VISIBLE:View.GONE);stackBadge.setScaleX(0);stackBadge.setScaleY(0);stackBadge.animate().scaleX(1).scaleY(1).setDuration(220).start();
  }

  /** On the stack's corner, sliding with its page (so it never lingers on another page), and never under the edit bar. */
  void positionStackBadge(){
    if(stackBadge==null||stackBadge.getVisibility()!=View.VISIBLE)return;int[] a=new int[2],b=new int[2];stack.getLocationInWindow(a);root.getLocationInWindow(b);
    float y=a[1]-b[1]-Glint.dp(this,7);if(editBar!=null&&editBar.getVisibility()==View.VISIBLE)y=Math.max(y,editBar.getBottom()+Glint.dp(this,2));
    stackBadge.setX(a[0]-b[0]-Glint.dp(this,7));stackBadge.setY(y);
    boolean onScreen=stackHome>=0&&pageShown(stackHome)||pager!=null&&pager.moving();stackBadge.setClickable(onScreen);
  }

  // ---------------- Folders, names, icons and hidden apps ----------------

  /** Dropped onto another icon: make a folder of the two (or add to the folder it was dropped on). */
  @Override public void merge(AppGrid g,AppGrid.Item dragged,AppGrid.Item onto){
    if(Folders.is(onto.pkg)){
      LinkedHashMap<String,Folders.Folder> all=Folders.all(this);Folders.Folder f=all.get(onto.pkg.substring(Folders.PREFIX.length()));
      if(f!=null){boolean has=false;for(HomePins.Pin p:f.apps)if(p.pkg.equals(dragged.pkg))has=true;if(!has)f.apps.add(new HomePins.Pin(dragged.name,dragged.pkg));Folders.save(this,all);}
      Squircle.clear();g.setItems(new ArrayList<>(g.items));savePages();return;
    }
    Folders.Folder f=Folders.create(this,new HomePins.Pin(onto.name,onto.pkg),new HomePins.Pin(dragged.name,dragged.pkg));
    ArrayList<AppGrid.Item> items=new ArrayList<>(g.items);int at=items.indexOf(onto);if(at<0)return;
    items.set(at,new AppGrid.Item(f.name,Folders.PREFIX+f.id));g.setItems(items);savePages();
    // Like iPhone: the new folder opens so you can see (and rename) it.
    handler.postDelayed(()->{AppGrid.Tile t=null;for(AppGrid.Tile x:g.tiles)if(x.item.pkg.equals(Folders.PREFIX+f.id))t=x;openFolder(Folders.PREFIX+f.id,t==null?null:t.icon);},280);
  }

  void openFolder(String pkg,View from){
    Folders.Folder f=Folders.get(this,pkg);if(f==null)return;openFolderPkg=pkg;
    Rect r=new Rect();if(from!=null)from.getGlobalVisibleRect(r);else r.set(root.getWidth()/2-50,root.getHeight()/2-50,root.getWidth()/2+50,root.getHeight()/2+50);
    Overlay.Folder o=new Overlay.Folder(this,f.name,r).iphone();
    o.title.setOnClickListener(v->{o.close();handler.postDelayed(()->renameFolder(pkg),260);});   // tap the name to rename, like iPhone
    LinearLayout row=null;int px=Glint.dp(this,62),shown=0;
    for(HomePins.Pin p:f.apps){
      if(shown%3==0){row=new LinearLayout(this);o.body.addView(row);}
      LinearLayout tile=new LinearLayout(this);tile.setOrientation(LinearLayout.VERTICAL);tile.setGravity(Gravity.CENTER_HORIZONTAL);tile.setPadding(0,Glint.dp(this,6),0,Glint.dp(this,12));
      ImageView icon=new ImageView(this);PenHover.mark(icon);icon.setImageBitmap(icon(p.pkg,px));tile.addView(icon,new LinearLayout.LayoutParams(px,px));
      String nm=Folders.name(this,p.pkg)!=null?Folders.name(this,p.pkg):p.name;
      TextView name=Glint.text(this,nm,11.5f,520,Glint.INK);Today.label(name,11.5f);name.setGravity(Gravity.CENTER);LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(-1,Glint.dp(this,16));np.topMargin=Glint.dp(this,6);tile.addView(name,np);
      tile.setContentDescription(nm);tile.setOnClickListener(v->{o.close();launch(p.pkg,icon);});StudioMotion.press(tile,0.92f);
      tile.setOnLongClickListener(v->{Haptics.pick(v);o.close();handler.postDelayed(()->folderAppMenu(pkg,p),240);return true;});
      row.addView(tile,new LinearLayout.LayoutParams(0,-2,1));shown++;
    }
    if(row!=null)for(int k=shown%3;k>0&&k<3;k++)row.addView(new View(this),new LinearLayout.LayoutParams(0,1,1));
    show(o);
  }
  void folderAppMenu(String folderPkg,HomePins.Pin p){
    Overlay.Sheet s=new Overlay.Sheet(this,p.name);
    settingRow(s,"Open","",()->{s.close();launch(p.pkg,null);});
    settingRow(s,"Remove from Folder","",()->{s.close();takeOutOfFolder(folderPkg,p);});
    show(s);
  }
  /** Out of a folder, onto Home; a folder left with one app becomes that app again. */
  void takeOutOfFolder(String folderPkg,HomePins.Pin p){
    LinkedHashMap<String,Folders.Folder> all=Folders.all(this);String id=folderPkg.substring(Folders.PREFIX.length());Folders.Folder f=all.get(id);if(f==null)return;
    f.apps.removeIf(x->x.pkg.equals(p.pkg));
    for(AppGrid g:grids){int at=-1;for(int i=0;i<g.items.size();i++)if(g.items.get(i).pkg.equals(folderPkg))at=i;
      if(at<0)continue;ArrayList<AppGrid.Item> items=new ArrayList<>(g.items);
      if(f.apps.size()<=1){HomePins.Pin last=f.apps.isEmpty()?null:f.apps.get(0);if(last!=null)items.set(at,new AppGrid.Item(last.name,last.pkg));else items.remove(at);all.remove(id);}
      g.setItems(items);}
    Folders.save(this,all);Squircle.clear();savePages();
    pin(p.name,p.pkg);
  }
  void renameFolder(String pkg){
    Folders.Folder f=Folders.get(this,pkg);if(f==null)return;
    ask("Rename Folder",f.name,name->{LinkedHashMap<String,Folders.Folder> all=Folders.all(this);Folders.Folder ff=all.get(f.id);if(ff==null)return;ff.name=name.isEmpty()?"Folder":name;Folders.save(this,all);
      for(AppGrid g:grids){ArrayList<AppGrid.Item> items=new ArrayList<>(g.items);boolean ch=false;for(int i=0;i<items.size();i++)if(items.get(i).pkg.equals(pkg)){items.set(i,new AppGrid.Item(ff.name,pkg));ch=true;}if(ch)g.setItems(items);}
      savePages();});
  }
  void renameApp(String pkg,String current){
    ask("Rename",current,name->{Folders.setName(this,pkg,name);String shown=name.isEmpty()?label(pkg):name;
      for(AppGrid g:grids){ArrayList<AppGrid.Item> items=new ArrayList<>(g.items);boolean ch=false;for(int i=0;i<items.size();i++)if(items.get(i).pkg.equals(pkg)){items.set(i,new AppGrid.Item(shown,pkg));ch=true;}if(ch)g.setItems(items);}
      savePages();loadApps();});
  }
  void toast(String text){Toast.makeText(this,text,Toast.LENGTH_SHORT).show();}
  interface Answer{void with(String text);}
  /** A small sheet with one text field, for naming things. */
  void ask(String title,String current,Answer done){
    Overlay.Sheet s=new Overlay.Sheet(this,title);
    EditText e=new EditText(this);Glint.style(e,17,500,Glint.INK);e.setSingleLine();e.setText(current);e.setSelectAllOnFocus(true);
    e.setBackground(Glint.glass(this,14,0x1AFFFFFF));e.setPadding(Glint.dp(this,14),Glint.dp(this,12),Glint.dp(this,14),Glint.dp(this,12));s.content.addView(e,new LinearLayout.LayoutParams(-1,-2));
    LinearLayout r=s.row();r.setPadding(0,Glint.dp(this,14),0,0);
    r.addView(Today.primary(this,"Save",false,()->{String t=e.getText().toString().trim();WindowInsetsController ic=e.getWindowInsetsController();if(ic!=null)ic.hide(WindowInsets.Type.ime());s.close();done.with(t);}));
    s.content.addView(r);show(s);
    handler.postDelayed(()->{e.requestFocus();WindowInsetsController ic=e.getWindowInsetsController();if(ic!=null)ic.show(WindowInsets.Type.ime());},260);
  }
  String pendingIconPkg;static final int PICK_ICON=51,PICK_LAYOUT=52,SAVE_HOME=53,READ_HOME=54,PICK_WALLPAPER=55,PICK_PHOTO=56;
  void changeIcon(String pkg,String name){
    Overlay.Sheet s=new Overlay.Sheet(this,"Icon for "+name);
    settingRow(s,"Icon packs","Apply to all apps",()->{s.close();openIconPacks();});
    settingRow(s,"Choose a Photo","",()->{s.close();pendingIconPkg=pkg;try{startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE),PICK_ICON);}catch(Exception e){Toast.makeText(this,"No photo picker",Toast.LENGTH_SHORT).show();}});
    if(Folders.iconFile(this,pkg).exists())settingRow(s,"Reset Icon","Use selected icon pack or Glint icons",()->{s.close();Folders.resetIcon(this,pkg);Squircle.clear();refreshIcons();});
    show(s);
  }
  void hideApp(AppGrid.Item item){
    Folders.setHidden(this,item.pkg,true);removeItem(item);loadApps();
    Toast.makeText(this,item.name+" is hidden. Find it in Settings → Hidden Apps.",Toast.LENGTH_LONG).show();
  }
  /** Hidden apps, behind your fingerprint or PIN, like iOS 18. */
  void hiddenApps(){
    android.hardware.biometrics.BiometricPrompt bp=new android.hardware.biometrics.BiometricPrompt.Builder(this).setTitle("Hidden apps").setSubtitle("Unlock to see your hidden apps")
      .setAllowedAuthenticators(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG|android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL).build();
    bp.authenticate(new CancellationSignal(),getMainExecutor(),new android.hardware.biometrics.BiometricPrompt.AuthenticationCallback(){
      @Override public void onAuthenticationSucceeded(android.hardware.biometrics.BiometricPrompt.AuthenticationResult r){showHidden();}
    });
  }
  void showHidden(){
    Overlay.Sheet s=new Overlay.Sheet(this,"Hidden apps");
    Set<String> hid=Folders.hidden(this);
    if(hid.isEmpty())s.content.addView(Glint.text(this,"Nothing hidden. Hold an app on Home and choose Hide App.",14,430,Glint.INK2));
    for(String pkg:hid){
      LinearLayout r=s.row();r.setMinimumHeight(Glint.dp(this,56));
      r.addView(Today.appIcon(this,pkg,36),new LinearLayout.LayoutParams(Glint.dp(this,36),Glint.dp(this,36)));
      TextView n=Glint.text(this,label(pkg),16,520,Glint.INK);n.setPadding(Glint.dp(this,12),0,0,0);r.addView(n,new LinearLayout.LayoutParams(0,-2,1));
      r.addView(Today.pill(this,"Unhide",null,()->{Folders.setHidden(this,pkg,false);loadApps();s.close();handler.postDelayed(this::showHidden,260);}));
      r.setOnClickListener(v->{s.close();launch(pkg,null);});
      s.content.addView(r);
    }
    show(s);
  }
  @Override public void removeItem(AppGrid.Item item){
    for(AppGrid grid:grids){
      AppGrid.Tile tile=grid.tileFor(item);if(tile==null)continue;
      homeHistory.flush();
      if(grid.removeTile(tile)){
        fitPages();dropEmptyPages();savePages();
        homeHistory.flush();
      }
      return;
    }
  }

  // ============================================================================================
  // Opening things
  // ============================================================================================

  boolean locked(){return ((KeyguardManager)getSystemService(KEYGUARD_SERVICE)).isKeyguardLocked();}

  static final Set<String> WEATHER_APPS=new HashSet<>(Arrays.asList("com.sec.android.daemonapp","org.breezyweather","mobi.lockdown.weather","com.google.android.apps.weather"));
  /** Glint's own iPhone-style apps stand in for the phone's: their icons on Home open Glint's version. */
  static final Map<String,String> OWN=new HashMap<>();
  static{if(Edition.PERSONAL){for(String w:WEATHER_APPS)OWN.put(w,"@weather");OWN.put("com.sec.android.gallery3d","@photos");OWN.put("com.samsung.android.calendar","@calendar");
    OWN.put("com.sec.android.app.popupcalculator","@calculator");OWN.put("com.google.android.calculator","@calculator");}}
  static final Map<String,String> OWN_NAMES=new HashMap<>();
  static{OWN_NAMES.put("@weather","Weather");OWN_NAMES.put("@photos","Photos");OWN_NAMES.put("@calendar","Calendar");OWN_NAMES.put("@safari","Glint Browser");OWN_NAMES.put("@calculator","Calculator");OWN_NAMES.put("@clock","Clock");OWN_NAMES.put("@notes","Notes");OWN_NAMES.put("@reminders","Reminders");}
  static String homeAppName(String pkg,String saved){
    String tool=OWN.getOrDefault(pkg,pkg);
    String plain=tool.equals("@icloud")?"Mail":OWN_NAMES.get(tool);
    if(plain==null)return saved;
    if(Edition.PERSONAL||tool.equals("@safari"))return plain;
    if(saved!=null&&!saved.equals(plain))return saved;
    return "Glint "+plain;
  }
  /** Apps whose Home icon opens Glint's version while the original stays in the Library under its own name (your data lives there). */
  static final Map<String,String> SOFT=new HashMap<>();
  static{SOFT.put("com.samsung.android.app.notes","@notes");SOFT.put("com.samsung.android.app.reminder","@reminders");}
  /** Browsers: their icon on Home or the dock opens Safari, but they stay in the Library (passwords, Google sign-in). */
  static final Set<String> BROWSERS=new HashSet<>(Arrays.asList("com.android.chrome","com.sec.android.app.sbrowser"));
  boolean onHome(View v){for(View p=v;p!=null;p=p.getParent() instanceof View?(View)p.getParent():null)if(p==stage)return true;return false;}
  @Override public void launch(String pkg,View from){
    if(pendingApp!=null||launched)return;
    if(pkg.equals("@tools")){openTools(from);return;}
    Intent intent;
    switch(pkg){
      case "@code":intent=new Intent(this,CodeEditorActivity.class);break;
      case "@news":intent=new Intent(this,AssistantActivity.class).putExtra("page","News");break;
      case "@icloud":intent=MailActivity.intent(this);break;
      case "@weather":intent=new Intent(this,WeatherActivity.class);break;
      case "@photos":intent=PhotosActivity.intent(this);break;
      case "@safari":intent=new Intent(this,SafariActivity.class);break;
      case "@calculator":intent=new Intent(this,CalcActivity.class);break;
      case "@clock":intent=new Intent(this,ClockActivity.class);break;
      case "@notes":intent=new Intent(this,NotesActivity.class);break;
      case "@reminders":intent=new Intent(this,RemindersActivity.class);break;
      case "@calendar":intent=new Intent(this,CalAppActivity.class);break;
      case "@assistant":intent=new Intent(this,AssistantActivity.class);break;
      default:
        if(pkg.startsWith("@tool:")){tool(pkg.substring(6));return;}
        // Glint Weather is the phone's weather app here: any weather app's icon on Home opens it.
        if(OWN.containsKey(pkg)){launch(OWN.get(pkg),from);return;}
        if(Edition.PERSONAL&&BROWSERS.contains(pkg)&&from!=null&&onHome(from)){launch("@safari",from);return;}
        if(Edition.PERSONAL&&SOFT.containsKey(pkg)&&from!=null&&onHome(from)){launch(SOFT.get(pkg),from);return;}
        intent=getPackageManager().getLaunchIntentForPackage(pkg);
        if(intent!=null&&intent.getComponent()!=null){
          usage.edit().putInt(pkg,usage.getInt(pkg,0)+1).apply();launchingPkg=pkg;
          Rect bounds=null;if(from!=null&&from.isAttachedToWindow()){bounds=new Rect();from.getGlobalVisibleRect(bounds);}
          anticipate(from);
          final Intent appIntent=intent;final Rect appBounds=bounds;
          final ActivityOptions externalTransition=options(from);
          dispatchLaunch(()->{try{getSystemService(LauncherApps.class).startMainActivity(appIntent.getComponent(),android.os.Process.myUserHandle(),appBounds,externalTransition.toBundle());}catch(Exception e){try{startActivity(appIntent,externalTransition.toBundle());}catch(Exception failure){resetLaunch();toast("Couldn't open that");}}});return;
        }
    }
    if(intent==null){Toast.makeText(this,"That app isn't available",Toast.LENGTH_SHORT).show();return;}
    usage.edit().putInt(pkg,usage.getInt(pkg,0)+1).apply();
    anticipate(from);
    start(intent,from);
  }

  /** Start an activity growing out of the view that was tapped, with Home receding behind it. */
  void start(Intent intent,View from){
    if(pendingApp!=null||launched)return;
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
    if(intent.getComponent()!=null&&getPackageName().equals(intent.getComponent().getPackageName()))intent.putExtra(StudioMotion.HOME_LAUNCH,true);
    ActivityOptions o=options(from);
    dispatchLaunch(()->openActivity(intent,o));
  }
  /** Dispatch now: Android animates the ready app window from the icon in one compositor transition. */
  void dispatchLaunch(Runnable open){
    recedeForLaunch();
    open.run();
  }
  Runnable pendingApp;View launchSource;
  void openActivity(Intent intent,ActivityOptions options){
    try{startActivity(intent,options.toBundle());}catch(Exception e){resetLaunch();Toast.makeText(this,"Couldn't open that",Toast.LENGTH_SHORT).show();return;}
  }
  void cancelPendingApp(){
    if(pendingApp==null)return;
    launchCard.removeCallbacks(pendingApp);
    pendingApp=null;
    resetLaunch();
  }
  void resetLaunch(){
    handler.removeCallbacks(dropCard);
    launchCard.finish();
    restoreLaunchSource();
    returning=null;
    launched=false;
    springFocus().snap(1);
    if(daylight!=null)daylight.setActive(resumed);if(glassMotion!=null)glassMotion.setActive(resumed);if(todayView!=null)todayView.setActive(resumed);weatherLive();
  }
  void restoreLaunchSource(){handler.removeCallbacks(restoreSource);if(launchSource!=null){launchSource.setAlpha(1);if(launchSource instanceof ImageView)((ImageView)launchSource).clearColorFilter();launchSource=null;}}
  final Runnable restoreSource=this::restoreLaunchSource;

  /**
   * iPhone: the app grows out of its icon while Home blurs and darkens behind it (see applyFocus). Home no longer
   * zooms for this; the pivot is still set so anything that does scale Home stays centred on the icon.
   */
  void anticipate(View from){
    if(from==null||!from.isAttachedToWindow())return;
    zoomAround(from);
  }
  /** Centres Home's launch zoom on a view (or the middle of the screen). Only while Home is at rest, so nothing jumps. */
  void zoomAround(View v){
    if(launchFocus<0.999f)return;
    float px=stage.getWidth()/2f,py=stage.getHeight()/2f;
    if(v!=null&&v.isAttachedToWindow()){int[] a=new int[2],b=new int[2];v.getLocationOnScreen(a);stage.getLocationOnScreen(b);
      float sx=stage.getScaleX();px=(a[0]-b[0])/sx+v.getWidth()*v.getScaleX()/2f;py=(a[1]-b[1])/sx+v.getHeight()*v.getScaleY()/2f;}
    stage.setPivotX(px);stage.setPivotY(py);
  }

  ActivityOptions options(View from){
    ActivityOptions o;
    String style=getSharedPreferences("appearance",0).getString("launch_style","scale");String pkg=launchingPkg;launchingPkg=null;
    if(from!=null&&from.isAttachedToWindow()&&StudioMotion.enabled(this)&&!style.equals("none")){
      if(style.equals("clip"))o=ActivityOptions.makeClipRevealAnimation(from,0,0,from.getWidth(),from.getHeight());
      // Animate the ready window over Home, with enough travel to see the motion. No placeholder or delayed dispatch.
      else o=ActivityOptions.makeCustomAnimation(this,openFrom(from),R.anim.home_hold);
    }else o=StudioMotion.enabled(this)&&!style.equals("none")?ActivityOptions.makeCustomAnimation(this,R.anim.app_open,R.anim.home_hold):ActivityOptions.makeCustomAnimation(this,0,0);
    // Other apps show their own icon while they start. Glint's own apps start on their own dark background instead of
    // a white card with the launcher's logo.
    boolean own=pkg!=null&&(pkg.startsWith("@")||pkg.equals(getPackageName()));
    if(Build.VERSION.SDK_INT>=33)o.setSplashScreenStyle(own?android.window.SplashScreen.SPLASH_SCREEN_STYLE_SOLID_COLOR:android.window.SplashScreen.SPLASH_SCREEN_STYLE_ICON);
    return o;
  }

  /**
   * The app grows out of its icon, as on iPhone: one of 24 generated openings (res/anim/app_open_cC_rR.xml), the one
   * whose small starting card sits over this icon's column (of 4) and row (of 6).
   */
  int openFrom(View from){
    int[] a=new int[2];from.getLocationOnScreen(a);
    float u=(a[0]+from.getWidth()*from.getScaleX()/2f)/Math.max(1,root.getWidth()),v=(a[1]+from.getHeight()*from.getScaleY()/2f)/Math.max(1,root.getHeight());
    int c=nearest(u,OPEN_COLUMNS),r=nearest(v,OPEN_ROWS);
    int id=getResources().getIdentifier("app_open_c"+c+"_r"+r,"anim",getPackageName());
    return id!=0?id:R.anim.app_open;
  }
  static final float[] OPEN_COLUMNS={0.125f,0.375f,0.625f,0.875f},OPEN_ROWS={0.12f,0.27f,0.42f,0.57f,0.72f,0.92f};
  static int nearest(float x,float[] at){int best=0;for(int i=1;i<at.length;i++)if(Math.abs(at[i]-x)<Math.abs(at[best]-x))best=i;return best;}

  void expandFrom(View from,String pkg){
    int[] a=new int[2],r=new int[2];from.getLocationOnScreen(a);root.getLocationOnScreen(r);
    RectF rect=new RectF(a[0]-r[0],a[1]-r[1],a[0]-r[0]+from.getWidth()*from.getScaleX(),a[1]-r[1]+from.getHeight()*from.getScaleY());
    Bitmap b=null;
    if(from instanceof ImageView&&((ImageView)from).getDrawable() instanceof BitmapDrawable)b=((BitmapDrawable)((ImageView)from).getDrawable()).getBitmap();
    if(b==null&&pkg!=null&&!pkg.startsWith("@"))b=icon(pkg,Math.max(1,Math.round(rect.width())));
    int color=b!=null?LaunchCard.plate(pkg!=null?pkg:String.valueOf(b.getGenerationId()),b):0xFF1C1C1E;
    launchCard.start(rect,b,color,scaled(new float[]{0.42f,1f}),null);
    // The icon becomes the app: the original steps out (no pressed copy left behind) and is back, clean, on return.
    if(from instanceof ImageView)((ImageView)from).clearColorFilter();
    restoreLaunchSource();launchSource=from;from.setAlpha(0);handler.postDelayed(restoreSource,900);
    // If nothing came to cover Home (a launch that only ran a broadcast), the card steps aside.
    handler.removeCallbacks(dropCard);handler.postDelayed(dropCard,1800);
  }
  final Runnable dropCard=()->{if(launchCard.getVisibility()==View.VISIBLE)launchCard.animate().alpha(0).setDuration(160).withEndAction(()->{launchCard.finish();launchCard.setAlpha(1);}).start();};

  void recedeForLaunch(){
    settleLanding();
    launched=true;launchedAt=SystemClock.uptimeMillis();
    if(daylight!=null)daylight.setActive(false);if(glassMotion!=null)glassMotion.setActive(false);if(todayView!=null)todayView.setActive(false);weatherTicking=false;Choreographer.getInstance().removeFrameCallback(weatherFrame);
    // If nothing actually covered Home (e.g. a notification that only ran a broadcast), come back into focus.
    handler.postDelayed(()->{if(resumed&&launched&&SystemClock.uptimeMillis()-launchedAt>=1400){launched=false;returnFromApp();if(daylight!=null)daylight.setActive(true);if(glassMotion!=null)glassMotion.setActive(true);if(todayView!=null)todayView.setActive(true);weatherLive();}},1500);
    // Instant means no movement at all: Home doesn't lean toward the icon either.
    if(!StudioMotion.enabled(this)||"none".equals(getSharedPreferences("appearance",0).getString("launch_style","scale")))return;
    springFocus().tune(scaled(Spring.SNAPPY)).to(0.55f);
  }

  /**
   * Back from an app, as on iPhone (studied frame by frame from the owner's recording): Home starts a little small
   * (94%), blurred and dimmed, as if it had been waiting behind the app, and lands full size and sharp in about a
   * quarter of a second, with no bounce, while the app's window flies into its icon. The gesture's message and the
   * return itself can both ask; one landing plays. Reduce Motion and the Instant opening style skip it.
   */
  void land(){
    if(!StudioMotion.enabled(this)||revealPending||"none".equals(getSharedPreferences("appearance",0).getString("launch_style","scale")))return;
    if(landSpring!=null&&landSpring.running&&SystemClock.uptimeMillis()-landStartedAt<450)return;
    landStartedAt=SystemClock.uptimeMillis();
    stage.setPivotX(stage.getWidth()/2f);stage.setPivotY(stage.getHeight()/2f);
    landSpring().snap(0);applyFocus();
    landSpring().tune(scaled(LAND)).to(1);
  }
  /** About 0.28 s to rest and no overshoot: the owner's iPhone lands Home in about a quarter of a second. */
  static final float[] LAND={0.3f,1f};
  Spring landSpring(){if(landSpring==null)landSpring=new Spring(stage,1,v->{landFocus=v;applyFocus();},0.002f);return landSpring;}
  /** Ends a landing at once (a launch, a test). */
  void settleLanding(){if(landSpring!=null)landSpring.snap(1);landFocus=1;applyFocus();}

  /** Home is ready underneath the returning app window; the landing (see land) is the only motion on return. */
  void returnFromApp(){
    // Cancel a previously scheduled badge reveal as well as the focus spring.
    badgesGated=false;
    forEachBadge(b->{b.animate().cancel();b.setAlpha(1);});
    resetLaunch();
  }
  /** System app transitions run at the user's animation scale (0.5x here); keep Home's rack focus in step. */
  float[] scaled(float[] preset){float k=Settings.Global.getFloat(getContentResolver(),Settings.Global.TRANSITION_ANIMATION_SCALE,1f);k=Math.max(0.5f,Math.min(1f,k));return new float[]{preset[0]*k,preset[1]};}

  Spring springFocus(){
    if(launchSpring==null)launchSpring=new Spring(stage,1,v->{launchFocus=v;applyFocus();},0.002f);
    return launchSpring;
  }

  void openUrl(String url,String pkg){
    Intent i=new Intent(Intent.ACTION_VIEW,Uri.parse(url));
    try{start(i,null);}catch(Exception e){launch(pkg,null);}
  }

  void openNote(LiveHub.Note note,View from){
    if(!hub.open(note,this)){launch(note.pkg,from);return;}
    recedeForLaunch();
  }

  /** An event opens Glint's Calendar on its day, like tapping an Up Next widget on iPhone. */
  @Override public void openEvent(CalendarFeed.Event e,View from){start(new Intent(this,CalAppActivity.class).putExtra(CalAppActivity.EXTRA_TIME,e.begin),from);}

  @Override public void ask(String pkg,String text){
    Intent send=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,text).setPackage(pkg);
    try{start(send,null);}catch(Exception e){launch(pkg,null);}
  }
  @Override public void web(String q){
    Intent i=new Intent(Intent.ACTION_WEB_SEARCH).putExtra(android.app.SearchManager.QUERY,q);
    if(i.resolveActivity(getPackageManager())==null)i=new Intent(Intent.ACTION_VIEW,Uri.parse("https://www.google.com/search?q="+Uri.encode(q)));
    start(i,null);
  }

  void tool(String name){
    switch(name){
      case "Exposure desk":tools.exposure();break;case "Horizon":tools.level();break;case "Digital slate":tools.slate();break;
      case "Shoot checklist":tools.checklist();break;case "Field notes":tools.notes();break;case "Continuity":tools.continuity();break;
      case "Discover":tools.discover();break;case "iOS Lab":launch("com.asoft.ios",null);break;
    }
  }
  StudioTools tools(){return tools;}

  // ============================================================================================
  // Live state
  // ============================================================================================

  @Override public void onLive(int what){
    if((what&(LiveHub.NOTES|LiveHub.ACCESS))!=0)inbox.update(hub);
    if((what&LiveHub.MEDIA)!=0){music.update(hub.media());if(tabletop())glance.update(hub.media());}
    if((what&(LiveHub.FOCUS|LiveHub.ACCESS))!=0)focusPage.update(hub);
    if((what&(LiveHub.NOTES|LiveHub.AGENTS))!=0)updateAgents();
    boolean arrival=(what&LiveHub.NOTES)!=0&&hub.freshArrival(1500);
    updateIsland(arrival);
    if(arrival)stackAlert();
    if((what&(LiveHub.NOTES|LiveHub.ACCESS))!=0)updateBadges();
    if(todayView!=null)todayView.update();
  }

  /**
   * Something new arrived: the Smart Stack turns to where it belongs when the owner isn't touching it.
   * Its physical footprint stays fixed; an arrival must never bounce it outside its rounded frame.
   */
  void stackAlert(){
    if(!resumed||!open.isEmpty()||editingHome||stackHome<0||!pageShown(stackHome)||stack.recentlyTouched()||dots.isPressed()||glassHeld!=null||paging)return;
    LiveHub.Note n=hub.latest();if(n==null||n.promo())return;
    String want=n.pkg.equals("com.anthropic.claude")?"claude":n.pkg.equals("com.openai.chatgpt")?"chatgpt":"inbox";
    int at=stackPages.indexOf(want);
    if(at<0&&!want.equals("inbox")){at=stackPages.indexOf("assistants");updateAgents();}
    final int to=at;
    if(at>=0&&at!=stack.page)handler.postDelayed(()->{if(resumed&&open.isEmpty()&&!stack.recentlyTouched()&&!dots.isPressed()&&glassHeld==null&&!paging)stack.go(to,true);},260);
  }

  /** Red badges: the notifications each app has waiting (promotions and ongoing ones don't count). */
  void updateBadges(){
    HashMap<String,Integer> n=new HashMap<>();
    if(hub.accessGranted())for(LiveHub.Note x:hub.recent())if(!x.promo())n.merge(x.pkg,1,Integer::sum);
    for(AppGrid g:grids)for(AppGrid.Tile t:g.tiles)if(!t.item.empty())t.setCount(n.getOrDefault(t.item.pkg,0));
    for(Map.Entry<String,TextView> e:dockCounts.entrySet()){int c=n.getOrDefault(e.getKey(),0);TextView v=e.getValue();v.setText(c>99?"99+":String.valueOf(c));v.setVisibility(c>0?View.VISIBLE:View.INVISIBLE);}
  }

  void refreshIcons(){
    loadPages();dockCache=null;buildDock();updateBadges();
    // Everything else that shows app icons follows the new style too.
    if(todayView!=null)todayView.iconsChanged();
    for(String k:new String[]{"claude","chatgpt","assistants","inbox","music"}){View v=pageViews.get(k);if(v!=null)v.invalidate();}
    refreshAll(false);
  }

  void refreshAll(boolean force){
    if(tabletop())glance.update(hub.media());
    if(Squircle.style(this).equals("tinted")){int accent=light().accent;if(accent!=Squircle.tint){Squircle.setTint(accent);refreshIcons();}}
    inbox.update(hub);
    today.update(events,calStatus,light());
    lightPage.update();music.update(hub.media());focusPage.update(hub);if(memories!=null)memories.update();
    updateAgents();
    updateIsland(false);
  }

  SunLight.Light light(){return SunLight.at(System.currentTimeMillis(),TimeZone.getDefault());}

  AgentWorkspace liveWorkspace;
  AgentWorkspace workspace(){if(liveWorkspace==null)liveWorkspace=new AgentWorkspace(this);return liveWorkspace;}

  void updateAgents(){
    if(assistants!=null && assistants.visibleForUpdates())assistants.refresh();
  }

  final HashMap<String,Drawable> persons=new HashMap<>();
  /** Person avatars come from other apps' providers; load them once, off the main thread. */
  Drawable personIcon(LiveHub.Note n){
    if(n.largeIcon==null)return null;
    if(persons.containsKey(n.key))return persons.get(n.key);
    persons.put(n.key,null);
    bg(()->{Drawable d=null;try{d=n.largeIcon.loadDrawable(this);}catch(Exception ignored){}Drawable got=d;handler.post(()->{persons.put(n.key,got);if(got!=null)updateIsland(false);});});
    return null;
  }

  /**
   * The Live panel up top is a slow ticker of what matters right now, most important first: what's playing, news that
   * just arrived, what's next on the calendar, the weather turning, the light, the battery. It moves to the next card
   * every few seconds (the line slides in), holds anything that just arrived, and never cycles while you're doing
   * something on Home.
   */
  final ArrayList<IslandView.State> islandCards=new ArrayList<>();int islandIndex;String islandShowing="";
  final Runnable islandCycle=new Runnable(){public void run(){
    handler.removeCallbacks(this);
    if(!resumed)return;
    if(open.isEmpty()&&!editingHome&&islandCards.size()>1){islandIndex=Math.floorMod(islandIndex+1,islandCards.size());cycling=true;showIslandCard(false);cycling=false;}
    handler.postDelayed(this,islandDwell());
  }};
  long islandDwell(){IslandView.State s=island.state;return s!=null&&s.media?9000:s!=null&&s.key.startsWith("note:")?8000:6000;}

  void updateIsland(boolean arrival){
    if(island==null)return;   // the stack can report its first page while Home is still being built
    long now=System.currentTimeMillis();
    ArrayList<IslandView.State> cards=new ArrayList<>();
    LiveHub.Media m=hub.media();LiveHub.Note n=hub.latest();
    String visible=stack.page>=0&&stack.page<stackPages.size()?stackPages.get(stack.page):"";
    // A notification belongs on the island only while it is news: ten minutes, and not once you've looked at the feed.
    if(n!=null&&(now-n.time>10*60_000L||n.time<feedSeenAt||visible.equals("inbox")))n=null;
    if(m!=null&&visible.equals("music"))m=null;
    CalendarFeed.Event next=null;for(CalendarFeed.Event e:events)if(!e.allDay&&e.end>now&&e.begin-now<12*3600_000L){next=e;break;}
    boolean soon=next!=null&&(next.now(now)||next.begin-now<20*60_000L);
    IslandView.State noteCard=null;
    if(m!=null&&m.playing){
      IslandView.State s=new IslandView.State();s.key="media:"+m.title;s.media=true;s.playing=true;s.art=m.art;s.icon=m.art==null?new BitmapDrawable(getResources(),icon(m.pkg,Glint.dp(this,48))):null;
      s.title=m.title;s.text=m.artist;s.accessory="";cards.add(s);
    }
    if(n!=null){
      IslandView.State s=new IslandView.State();s.key="note:"+n.key;s.title=Today.shortName(n.title.isEmpty()?n.app:n.title);s.text=n.text;s.accessory=Today.ago(n.time);
      Drawable person=n.message?personIcon(n):null;
      if(person!=null){s.icon=person;s.round=true;}else s.icon=new BitmapDrawable(getResources(),icon(n.pkg,Glint.dp(this,48)));
      noteCard=s;cards.add(s);
      // More than one person waiting: say so.
      int waiting=0;for(LiveHub.Note x:hub.recent())if(!x.promo()&&now-x.time<60*60_000L&&x.time>=feedSeenAt)waiting++;
      if(waiting>2){IslandView.State w=new IslandView.State();w.key="waiting:"+waiting;w.icon=Glyphs.make(this,"bell",Glint.INK);w.title=waiting+" new";w.text=summary(now);cards.add(w);}
    }
    if(next!=null){
      IslandView.State s=new IslandView.State();s.key="event:"+next.id+":"+next.begin;s.icon=Glyphs.make(this,"calendar",next.color);s.title=next.title;s.text=Today.when(next,now);s.accessory="";
      if(soon)cards.add(0,s);else cards.add(s);
    }
    IslandView.State wx=weatherCard(now);if(wx!=null)cards.add(wx);
    {
      SunLight.Light l=light();SunLight.Day d=SunLight.day(now,TimeZone.getDefault());
      IslandView.State s=new IslandView.State();s.key="light:"+l.phase;s.icon=Glyphs.make(this,"sun",l.accent);s.title=l.phase;
      s.text=d.goldenEveningStart>now?"Golden hour "+Today.clockShort(d.goldenEveningStart):d.sunset>now?"Sunset "+Today.clockShort(d.sunset):"Sunrise "+Today.clockShort(SunLight.day(now+86400000L,TimeZone.getDefault()).sunrise);
      cards.add(s);
    }
    if(m!=null&&!m.playing){IslandView.State s=new IslandView.State();s.key="media:"+m.title;s.media=true;s.playing=false;s.art=m.art;s.title=m.title;s.text="Paused · "+m.artist;cards.add(s);}
    IslandView.State bat=batteryCard();if(bat!=null)cards.add(bat);
    islandCards.clear();islandCards.addAll(cards);island.tickerWidth(cards);
    if(arrival&&noteCard!=null){islandIndex=islandCards.indexOf(noteCard);handler.removeCallbacks(islandCycle);if(resumed)handler.postDelayed(islandCycle,10_000);}
    showIslandCard(arrival&&resumed);
  }
  void showIslandCard(boolean arrival){
    if(islandCards.isEmpty())return;
    // Keep showing the same card across data refreshes; only the cycle (or an arrival) moves on.
    if(!arrival){for(int i=0;i<islandCards.size();i++)if(islandCards.get(i).key.equals(islandShowing)&&islandIndex%islandCards.size()!=i&&!cycling){islandIndex=i;break;}}
    IslandView.State s=islandCards.get(Math.floorMod(islandIndex,islandCards.size()));
    islandShowing=s.key;island.show(s,arrival);
  }
  boolean cycling;int islandStackPage=-1;
  String summary(long now){
    LinkedHashMap<String,Integer> by=new LinkedHashMap<>();
    for(LiveHub.Note x:hub.recent())if(!x.promo()&&now-x.time<60*60_000L&&x.time>=feedSeenAt)by.merge(x.app,1,Integer::sum);
    StringBuilder b=new StringBuilder();for(Map.Entry<String,Integer> e:by.entrySet()){if(b.length()>0)b.append(" · ");b.append(e.getKey());if(e.getValue()>1)b.append(" ").append(e.getValue());if(b.length()>40)break;}
    return b.toString();
  }
  /** The weather, phrased by what's about to change: rain starting, clearing, or simply now. */
  IslandView.State weatherCard(long now){
    WeatherFeed.Now w=WeatherFeed.get(this);if(w==null||!w.valid())return null;
    IslandView.State s=new IslandView.State();s.key="wx:"+w.code+":"+Math.round(w.temp);s.icon=Glyphs.make(this,w.rain>0.05f||w.snow>0.05f||w.storm>0?"rain":w.cloud>0.5f?"cloud":"sun",w.cloud>0.5f||w.rain>0.05f?Glint.INK:0xFFFFC27A);
    boolean fahrenheit=WeatherData.units(this).f;
    s.key+=fahrenheit?"F":"C";
    s.title=WeatherFeed.degrees(w.temp,fahrenheit)+"° "+w.condition;
    String change="H:"+WeatherFeed.degrees(w.high,fahrenheit)+"° L:"+WeatherFeed.degrees(w.low,fahrenheit)+"°";
    java.text.SimpleDateFormat f=new java.text.SimpleDateFormat("ha",Locale.US);
    boolean wet=w.rain>0.05f||w.snow>0.05f;
    for(int i=1;i<w.hours.size()&&i<8;i++){long[] h=w.hours.get(i);boolean hw=h[3]>=50||(h[2]>=51&&h[2]<=99);
      if(!wet&&hw){change=(h[2]>=71&&h[2]<=86?"Snow":"Rain")+" likely at "+f.format(new Date(h[0]));break;}
      if(wet&&!hw){change="Clearing by "+f.format(new Date(h[0]));break;}}
    s.text=change;return s;
  }
  IslandView.State batteryCard(){
    Intent b=registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));if(b==null)return null;
    int level=b.getIntExtra("level",-1),scale=b.getIntExtra("scale",100);boolean charging=b.getIntExtra("plugged",0)!=0;if(level<0)return null;
    int pct=Math.round(level*100f/Math.max(1,scale));
    if(!charging&&pct>20)return null;
    IslandView.State s=new IslandView.State();s.key="battery:"+pct+charging;s.icon=Glyphs.make(this,"bolt",pct<=20&&!charging?Glint.ALERT:Glint.LIVE);
    s.title=charging?(pct>=100?"Charged":"Charging"):"Battery low";s.text=pct+"%";return s;
  }

  // ============================================================================================
  // Unlock: the screen develops like an exposure
  // ============================================================================================

  void wallpaperCommand(String action){try{android.app.WallpaperManager.getInstance(this).sendWallpaperCommand(getWindow().getDecorView().getWindowToken(),action,0,0,0,null);}catch(Exception ignored){}}

  void prepareReveal(){
    launched=false;if(launchSpring!=null)launchSpring.snap(1);
    if(!StudioMotion.enabled(this)){revealPending=true;return;}
    revealPending=true;preparedAt=SystemClock.uptimeMillis();
    revealFocus=0;applyFocus();
    stage.setAlpha(0.01f);island.setAlpha(0.01f);island.setScaleX(0.6f);island.setScaleY(0.6f);
    // iPhone's arrival (studied frame by frame from a recording of the owner's iPhone): every icon starts big and far
    // out along the line from the screen's centre, the outer ones beyond the edges, and flies in; the further out it
    // starts, the later it lands, with a little unevenness, so Home assembles from the middle outward.
    arrivals.clear();int i=0;
    for(View v:zoomTargets()){float[] a=arrival(v,i++);arrivals.put(v,a);
      Spring.on(v,Spring.SCALE).snap(a[2]);Spring.on(v,Spring.X).snap(a[0]);Spring.on(v,Spring.Y).snap(a[1]);}
  }
  static final float[] ARRIVE={0.5f,0.86f};
  /** Badges wait out the arrival (see reveal); anything not arriving shows its badge as normal. */
  void hideBadges(){
    for(AppGrid g:grids)for(int i=0;i<g.getChildCount();i++){View t=g.getChildAt(i);if(t instanceof AppGrid.Tile){View b=((AppGrid.Tile)t).count;b.animate().cancel();b.setAlpha(arriving(grids.indexOf(g))?0:1);}}
    for(TextView b:dockCounts.values()){b.animate().cancel();b.setAlpha(0);}
  }
  final HashMap<View,float[]> arrivals=new HashMap<>();
  /** Where a piece starts on unlock: {x, y, scale, delay ms}. */
  float[] arrival(View v,int i){
    float[] d=fromCentre(v);float hd=(float)Math.hypot(root.getWidth()/2f,root.getHeight()/2f);
    float r=Math.min(1,(float)Math.hypot(d[0],d[1])/Math.max(1,hd));
    if(v==dock)return new float[]{0,dock.getHeight()*1.4f,1.12f,20,0.42f};   // the dock rises from below
    boolean tile=v instanceof AppGrid.Tile;
    float spread=tile?1.45f:1.0f,scale=tile?1.7f+0.7f*r:1.35f+0.35f*r;
    int jitter=(int)(((i*2654435761L)>>>7)%41)-20;   // ±20 ms, the same every time for the same spot
    // Outer pieces start moving at once but on a slower spring, so nothing hangs still; a hint of delay and jitter
    // keeps it from looking machine-perfect.
    return new float[]{d[0]*spread,d[1]*spread,scale,Math.max(0,40*r+jitter*0.6f),0.36f+0.3f*r};
  }
  /** What arrives on unlock: the icons on the page you're on, the widget area, the page dots, Search and the dock. */
  /** A page that is on screen right now (with no pager yet, the first). */
  boolean arriving(int p){return p>=0&&(pager==null?p==0:pager.shows(p));}
  ArrayList<View> zoomTargets(){
    ArrayList<View> out=new ArrayList<>();
    // Every page on screen arrives: one on a phone, both halves of a spread.
    for(int p=0;p<grids.size();p++)if(arriving(p)){AppGrid g=grids.get(p);for(int i=0;i<g.getChildCount();i++)out.add(g.getChildAt(i));}
    if(pager!=null&&stackHome>=0&&arriving(stackHome))out.add(stackFrame);
    out.add(pillRow);out.add(dock);
    return out;
  }
  /** A view's centre relative to the screen's, in pixels. */
  float[] fromCentre(View v){
    int[] a=new int[2];v.getLocationOnScreen(a);
    float sx=Math.max(0.01f,v.getScaleX());
    float cx=a[0]+v.getWidth()*sx/2f-v.getTranslationX(),cy=a[1]+v.getHeight()*sx/2f-v.getTranslationY();
    return new float[]{cx-root.getWidth()/2f,cy-root.getHeight()/2f};
  }

  /** Ends a prepared unlock arrival without playing it: everything at rest, immediately. */
  void settleReveal(){
    revealPending=false;
    stage.setAlpha(1);island.setAlpha(1);island.setScaleX(1);island.setScaleY(1);revealFocus=1;
    for(View v:zoomTargets()){Spring.on(v,Spring.SCALE).snap(1);Spring.on(v,Spring.X).snap(0);Spring.on(v,Spring.Y).snap(0);}
    for(AppGrid g:grids)for(int i=0;i<g.getChildCount();i++){View t=g.getChildAt(i);Spring.on(t,Spring.SCALE).snap(1);Spring.on(t,Spring.X).snap(0);Spring.on(t,Spring.Y).snap(0);if(t instanceof AppGrid.Tile)((AppGrid.Tile)t).count.setAlpha(1);}
    for(TextView b:dockCounts.values())b.setAlpha(1);
    // No light bloom either: the light behind Home is already at rest when Home comes back (DaylightRenderer).
    launched=false;launchFocus=1;applyFocus();
  }
  void reveal(){
    if(!revealPending||!resumed||locked()||!hasWindowFocus())return;
    revealPending=false;
    if(!StudioMotion.enabled(this)){
      stage.setAlpha(1);island.setAlpha(1);island.setScaleX(1);island.setScaleY(1);revealFocus=1;
      for(View v:zoomTargets()){Spring.on(v,Spring.SCALE).snap(1);Spring.on(v,Spring.X).snap(0);Spring.on(v,Spring.Y).snap(0);}
      for(AppGrid gr:grids)for(int i=0;i<gr.getChildCount();i++){View t=gr.getChildAt(i);if(t instanceof AppGrid.Tile)((AppGrid.Tile)t).count.setAlpha(1);}for(TextView b:dockCounts.values())b.setAlpha(1);
      for(AppGrid g:grids)for(int i=0;i<g.getChildCount();i++){View t=g.getChildAt(i);Spring.on(t,Spring.SCALE).snap(1);Spring.on(t,Spring.X).snap(0);Spring.on(t,Spring.Y).snap(0);}
      launched=false;launchFocus=1;applyFocus();return;
    }
    wallpaperCommand("dev.glint.launcher.action.REVEAL");
    if(daylight!=null)daylight.reveal();
    if(glassMotion!=null)glassMotion.reveal();
    Haptics.wake(this);
    Spring.on(stage,Spring.ALPHA).tune(Spring.SNAPPY).to(1);
    new Spring(stage,0,v->{revealFocus=v;applyFocus();},0.002f).tune(new float[]{0.5f,1f}).to(1);
    island.setAlpha(1);Spring.on(island,Spring.SCALE).tune(Spring.EXPRESSIVE).to(1);
    // Everything settles together on one spring, the way iPhone's Home arrives: no ripple, one motion.
    for(View v:zoomTargets()){
      float[] a=arrivals.get(v);long delay=a==null?0:(long)a[3];
      float[] tune=a==null?ARRIVE:new float[]{a[4],0.86f};
      Runnable go=()->{Spring.on(v,Spring.SCALE).tune(tune).to(1);Spring.on(v,Spring.X).tune(tune).to(0);Spring.on(v,Spring.Y).tune(tune).to(0);};
      if(delay<=0)go.run();else handler.postDelayed(go,delay);
    }
    // Pages you aren't on are simply at rest.
    for(int p=0;p<grids.size();p++){if(arriving(p))continue;AppGrid g=grids.get(p);for(int i=0;i<g.getChildCount();i++){View t=g.getChildAt(i);Spring.on(t,Spring.SCALE).snap(1);Spring.on(t,Spring.X).snap(0);Spring.on(t,Spring.Y).snap(0);}}
    // Turn the stack to what changed while you were away.
    int target=-1;long now=System.currentTimeMillis();
    for(CalendarFeed.Event e:events)if(!e.allDay&&e.begin>now&&e.begin-now<30*60_000L){target=0;break;}
    LiveHub.Note c=hub.latestFrom("com.anthropic.claude"),g=hub.latestFrom("com.openai.chatgpt");
    long seen=prefs.getLong("last_seen",0);
    int ai=stackPages.indexOf("assistants"),ci=ai>=0?ai:stackPages.indexOf("claude"),gi=ai>=0?ai:stackPages.indexOf("chatgpt"),ti=stackPages.indexOf("today"),mi=stackPages.indexOf("music");
    if(target==0)target=ti;
    LiveHub.Media playing=hub.media();if(playing!=null&&playing.playing&&mi>=0&&target<0)target=mi;
    if(c!=null&&c.time>seen&&ci>=0)target=ci;else if(g!=null&&g.time>seen&&gi>=0)target=gi;
    prefs.edit().putLong("last_seen",now).apply();
    final int turn=target;if(turn>=0&&turn!=stack.page)handler.postDelayed(()->{if(resumed&&open.isEmpty()&&!stack.recentlyTouched()&&!dots.isPressed()&&!paging)stack.go(turn,true);},420);
  }

  // ============================================================================================
  // Depth: rack focus
  // ============================================================================================

  void syncWorkspaceUpdates(){if(assistants!=null)assistants.syncUpdates();for(Overlay o:open)if(o instanceof AgentPanel)((AgentPanel)o).syncUpdates();}

  void applyFocus(){
    // A long-press menu blurs Home but doesn't shrink it (as on iPhone), so the lifted icon stays exactly over its place.
    float overlay=1,shrink=1;for(Overlay o:open){overlay*=1-o.p*o.recede;if(!(o instanceof Overlay.IconMenu)&&!(o instanceof Overlay.Folder&&((Overlay.Folder)o).iphone))shrink*=1-o.p*o.recede;}
    // The Library is a page past the last one: Home slides out left as it comes in.
    float lib=0;for(Overlay o:open)if(o instanceof LibraryPanel)lib=Math.max(lib,Math.min(1,o.p));
    stage.setTranslationX(-lib*stage.getWidth());
    if(assistants!=null)assistants.syncUpdates();
    float f=Math.max(0,Math.min(1,revealFocus*overlay));
    // How dark Home gets is separate from how blurred: iPhone's folders blur it fully but barely darken it.
    float dimmed=1;for(Overlay o:open)dimmed*=1-o.p*o.recede*o.dim;
    float fd=Math.max(0,Math.min(1,revealFocus*dimmed));
    float cover=0,sheet=0,overview=0;boolean hasOverview=false;
    // Each surface counts as much as it means to recede and dim Home (a preview sheet asks for neither).
    for(Overlay o:open){if(o instanceof PageOverview){hasOverview=true;overview=Math.max(overview,Glint.clamp(o.p,0,1));}else if(o instanceof SearchPanel||o instanceof LibraryPanel||o instanceof Overlay.Folder||o instanceof ControlsPanel)cover=Math.max(cover,o.p);else sheet=Math.max(sheet,o.p*Math.max(o.recede,o.dim));}
    if(!editingHome&&!revealPending){island.setAlpha(Math.max(0,Math.min(Math.min(1-cover*1.6f,1-sheet*0.7f),1-todayT*1.4f)));island.setTranslationY(-Math.max(Math.max(cover*10,sheet*6),todayT*14)*Glint.dp(this,1));}
    boolean rich=StudioMotion.rich(this);
    // Overlays push Home back; launching an app pulls it forward toward the icon (pivot set by zoomAround).
    float fo=Math.max(0,Math.min(1,revealFocus*shrink));
    // Opening an app blurs and dims Home behind it (iPhone doesn't zoom Home for this); coming back, Home lands.
    float launchAmount=Math.max(0,Math.min(1,(1-launchFocus)/0.45f)),landAmount=1-Math.max(0,Math.min(1,landFocus));
    float away=Math.max(launchAmount,landAmount);
    float scale=(revealFocus<1?1+0.06f*(1-revealFocus):0.92f+0.08f*fo)*(1-0.06f*landAmount);
    if(launchFocus>=0.999f&&!launched&&(launchSpring==null||!launchSpring.running)&&(stage.getPivotX()!=stage.getWidth()/2f||stage.getPivotY()!=stage.getHeight()/2f)){stage.setPivotX(stage.getWidth()/2f);stage.setPivotY(stage.getHeight()/2f);}
    stage.setScaleX(scale);stage.setScaleY(scale);
    // While Home recedes behind a sheet or zooms for an app, its glass only moves because of that scale: hold it.
    LiquidGlass.pausedUnder=Math.abs(scale-1f)>0.0005f?stage:null;
    gateBadges(launchFocus<0.995f||revealFocus<0.995f||revealPending);
    // App windows move over a sharp Home. Only launcher overlays and unlock use rack focus.
    // Rack focus: a blurred mirror of Home fades in over the sharp one. The blur itself never changes size, so Android
    // renders it once and reuses it; animating the blur radius instead re-blurs the whole screen every frame.
    float amount=Math.max(Math.max(0,Math.min(1,(1-f)/0.45f)),away);boolean mirrorOn=rich&&amount>0.004f;   // fully open overlays reach 1: sharp Home stops drawing
    // While an app opens or Home lands, the wallpaper blurs and darkens with Home, so the whole screen recedes.
    boolean withWallpaper=away>0.004f;if(mirror.wallpaper!=withWallpaper){mirror.wallpaper=withWallpaper;mirror.recorded=false;mirror.invalidate();}
    float dark=0.34f*away;landScrim.setAlpha(dark);int scrimVis=dark>0.004f?View.VISIBLE:View.GONE;if(landScrim.getVisibility()!=scrimVis)landScrim.setVisibility(scrimVis);
    float base=rich?0.3f+0.7f*fd:Math.max(0.06f,Math.min(1-cover*0.94f,1-sheet*0.55f));
    if(revealFocus>=1||mirrorOn)stage.setAlpha(base*(mirrorOn?1-amount:1)*(1-overview));
    // The overview animates a sharp copy of the page itself; its original must not ghost behind that copy.
    pagesHidden=hasOverview&&StudioMotion.enabled(this);applyPagesAlpha();
    if(hasOverview){island.setAlpha(editingHome?0:Math.min(island.getAlpha(),1-overview));editBar.setAlpha(editingHome?1-overview:0);}
    if(mirrorOn){
      // Re-recorded each time it appears: a recording kept from earlier goes stale and draws nothing.
      if(mirror.getVisibility()!=View.VISIBLE){mirror.recorded=false;mirror.setVisibility(View.VISIBLE);mirror.radius(Glint.dp(this,22));mirror.invalidate();}
      mirror.setAlpha((revealFocus>=1?base:1)*amount);
    }else if(mirror.getVisibility()!=View.GONE)mirror.setVisibility(View.GONE);
  }

  float launchFocusAlpha(){return 0.6f+0.4f*launchFocus;}

  /**
   * Badges sit out Home's comeback from an app (the blurred copy, the dim and the zoom): an unblurred red dot over a
   * soft, dim Home reads as floating in front of its icon. They fade in once Home has fully settled.
   */
  boolean badgesGated;
  @Override public boolean badgesHeld(){return badgesGated;}
  void gateBadges(boolean settling){
    // Every frame while settling: Home may rebuild its icons mid-return, and new badges must not slip through.
    if(settling){badgesGated=true;forEachBadge(b->{if(b.getAlpha()!=0){b.animate().cancel();b.setAlpha(0);}});return;}
    if(!badgesGated)return;badgesGated=false;
    forEachBadge(b->{if(b.getAlpha()<1)b.animate().alpha(1).setStartDelay(60).setDuration(180).start();});
  }
  void forEachBadge(java.util.function.Consumer<View> f){
    for(AppGrid g:grids)for(int i=0;i<g.getChildCount();i++){View t=g.getChildAt(i);if(t instanceof AppGrid.Tile)f.accept(((AppGrid.Tile)t).count);}
    for(TextView b:dockCounts.values())f.accept(b);
  }

  /** The glass shows the Daylight behind it, so it follows the same light: tilt, reveal and time of day. */
  DaylightRenderer.Motion glassMotion;LiquidTouch liquid;
  /** The dock or pill while it's really on screen (not faded for the widget wall, not mostly slid away for the Library). */
  View bridgeable(View v){
    if(v==null||v.getAlpha()<0.5f||homePos<-0.5f)return null;
    for(Overlay o:open)if(!(o instanceof LibraryPanel)||o.p>=0.5f)return null;
    return v;
  }
  boolean liquidTouchOn(){return getSharedPreferences("appearance",0).getBoolean("liquid_touch",true);}
  void updateGlass(){
    LiquidGlass.Backdrop b=LiquidGlass.BACKDROP;
    int w=b.w,h=b.h;float tx=b.tiltX,ty=b.tiltY,rv=b.reveal;SunLight.Light was=b.light;
    if(root!=null&&root.getWidth()>0){b.w=root.getWidth();b.h=root.getHeight();}
    if(glassMotion!=null){b.tiltX=glassMotion.tiltX;b.tiltY=glassMotion.tiltY;b.reveal=glassMotion.reveal;}
    SunLight.Light l=SunLight.now();   // cached per minute: no Calendar or allocation on a tilt frame
    boolean lightChanged=was!=l&&(was==null||was.key!=l.key||was.fill!=l.fill||was.shadow!=l.shadow||was.accent!=l.accent||Math.abs(was.exposure-l.exposure)>1e-4f);
    b.light=l;   // equal values or the newer minute: either way the next frame compares by identity
    // Re-shade only when something the glass shows actually changed; layout passes alone don't count.
    boolean moved=Math.abs(tx-b.tiltX)>1e-4f||Math.abs(ty-b.tiltY)>1e-4f||Math.abs(rv-b.reveal)>1e-4f;
    if(lightChanged||w!=b.w||h!=b.h)LiquidGlass.invalidateAll(false);else if(moved)LiquidGlass.invalidateAll(true);
    if(moved&&liquid!=null)liquid.relight();
  }

  Mirror mirror;
  /** A live copy of another view's content drawn through a RenderEffect (the shared basis for rack focus and glass). */
  static final class Mirror extends View {
    final View source;final RenderNode node=new RenderNode("rose-mirror"),back=new RenderNode("rose-mirror-wallpaper");float radius=-1;boolean recorded,wallpaper;
    final Paint wallPaint=new Paint(Paint.FILTER_BITMAP_FLAG);
    Mirror(Context c,View source){super(c);this.source=source;setWillNotDraw(false);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);}
    void radius(float r){if(r==radius)return;radius=r;if(Build.VERSION.SDK_INT>=31){RenderEffect e=r>0.5f?RenderEffect.createBlurEffect(r,r,Shader.TileMode.CLAMP):null;node.setRenderEffect(e);back.setRenderEffect(e);}invalidate();}
    @Override protected void onDraw(Canvas c){
      if(!c.isHardwareAccelerated()||source.getWidth()==0)return;
      if(!recorded||node.getWidth()!=source.getWidth()||node.getHeight()!=source.getHeight()){
        // Recording references the source's children's live display lists, so their changes show up without re-recording.
        node.setPosition(0,0,source.getWidth(),source.getHeight());
        RecordingCanvas rc=node.beginRecording();try{source.draw(rc);}finally{node.endRecording();}
        // The wallpaper itself, when Glint has a copy of it: it stays put (not scaled with Home) and blurs with it.
        if(wallpaper&&GlassWallpaper.ready()){
          back.setPosition(0,0,getWidth(),getHeight());wallPaint.setShader(GlassWallpaper.sharp(getWidth(),getHeight()));
          RecordingCanvas bc=back.beginRecording();try{bc.drawRect(0,0,getWidth(),getHeight(),wallPaint);}finally{back.endRecording();}
        }
        recorded=true;
      }
      if(wallpaper&&GlassWallpaper.ready()&&back.hasDisplayList())((RecordingCanvas)c).drawRenderNode(back);
      c.save();c.translate(source.getLeft()-getLeft(),source.getTop()-getTop());c.concat(source.getMatrix());
      ((RecordingCanvas)c).drawRenderNode(node);c.restore();
    }
    @Override public boolean onTouchEvent(android.view.MotionEvent e){return false;}
  }

  void registerOverlay(Overlay o){
    if(liquid!=null)liquid.hoverAway();
    penHover.clear();penEdge.stop();
    o.depth=(ov,p)->applyFocus();
    o.onClosed=()->{open.remove(o);updateOverlayAccessibility();applyFocus();};
    open.add(o);
    updateOverlayAccessibility();
  }
  void updateOverlayAccessibility(){
    weatherLive();
    int background=open.isEmpty()?View.IMPORTANT_FOR_ACCESSIBILITY_AUTO:View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS;
    stage.setImportantForAccessibility(background);
    island.setImportantForAccessibility(background);
    editBar.setImportantForAccessibility(background);
    for(int i=0;i<open.size();i++)open.get(i).setImportantForAccessibility(i==open.size()-1
        ?View.IMPORTANT_FOR_ACCESSIBILITY_AUTO:View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
  }
  void show(Overlay o){registerOverlay(o);o.open(overlays);}
  void closeAll(boolean animate){for(Overlay o:new ArrayList<>(open)){if(animate)o.close();else{o.progress.snap(0);overlays.removeView(o);open.remove(o);if(o.onClosed!=null)o.onClosed.run();}}applyFocus();}

  // ============================================================================================
  // Surfaces
  // ============================================================================================

  SearchPanel search;HomeDrag homeDrag;
  @Override public SearchPanel beginLibrarySearch(LibraryPanel origin){
    if(open.isEmpty()||open.get(open.size()-1)!=origin||origin.closing)return null;
    SearchPanel panel=new SearchPanel(this,this);
    panel.origin=origin;
    search=panel;
    registerOverlay(panel);
    overlays.addView(panel,new FrameLayout.LayoutParams(-1,-1));
    panel.progress.snapQuiet(0);
    return panel;
  }
  void openSearch(boolean focus){
    SearchPanel s=new SearchPanel(this,this);
    if(!open.isEmpty()){
      Overlay below=open.get(open.size()-1);
      if(below instanceof LibraryPanel)s.origin=below;
    }
    search=s;show(s);
    if(focus)handler.postDelayed(s::focusField,40);
  }
  LibraryPanel library;
  void openControls(){show(new ControlsPanel(this));}
  void openLibrary(boolean animate){LibraryPanel l=new LibraryPanel(this,this);library=l;show(l);}

  void openTools(View from){
    Rect r=new Rect();if(from!=null)from.getGlobalVisibleRect(r);else r.set(root.getWidth()/2-50,root.getHeight()/2-50,root.getWidth()/2+50,root.getHeight()/2+50);
    Overlay.Folder f=new Overlay.Folder(this,"Tools",r);openFolderPkg=null;
    section(f,"On set",new String[][]{{"Exposure","@tool:Exposure desk"},{"Horizon","@tool:Horizon"},{"Slate","@tool:Digital slate"},{"Checklist","@tool:Shoot checklist"},{"Field Notes","@tool:Field notes"},{"Devices","@tool:Continuity"},{"Assistant","@assistant"},{"Code","@code"}});
    section(f,"Capture & finish",new String[][]{{"Expert RAW","com.samsung.android.app.galaxyraw"},{"MotionCam","com.motioncam.pro"},{"Lightroom","com.adobe.lrmobile"},{"ProShot","com.riseupgames.proshot2"},{"Cam Assist","com.samsung.android.app.cameraassistant"},{"Toolbox","ru.tech.imageresizershrinker"},{"Voice Memo","com.sec.android.app.voicenote"},{"Shot Design","air.us.hollywoodcamerawork.shotdesigner"},{"Phosphor","site.aroy.phosphor"},{"AI Gallery","com.google.ai.edge.gallery"},{"VoxScribe","com.voxscribe.android"}});
    section(f,"Build",new String[][]{{"Replit","com.replit.app"},{"GitHub","com.github.android"},{"Buddy","app.buddy.assistant"},{"Harness","com.androidharness.app"},{"Droid","com.adetkov.droid"},{"Pocket LLM","com.example.local_llm"},{"iOS Lab","@tool:iOS Lab"},{"Discover","@tool:Discover"}});
    show(f);
  }
  void section(Overlay.Folder f,String title,String[][] items){
    // The heading appears only above apps that are actually installed (no empty sections).
    TextView t=null;
    LinearLayout row=null;int px=Glint.dp(this,54);int shown=0;
    for(String[] it:items){
      String pkg=it[1];
      if(!pkg.startsWith("@")&&getPackageManager().getLaunchIntentForPackage(pkg)==null)continue;
      if(t==null){t=Glint.caps(this,title,Glint.INK3);t.setPadding(Glint.dp(this,12),Glint.dp(this,f.body.getChildCount()==0?2:16),0,Glint.dp(this,10));f.body.addView(t);}
      if(shown%4==0){row=new LinearLayout(this);f.body.addView(row);}
      LinearLayout tile=new LinearLayout(this);tile.setOrientation(LinearLayout.VERTICAL);tile.setGravity(Gravity.CENTER_HORIZONTAL);tile.setPadding(0,0,0,Glint.dp(this,12));
      ImageView icon=new ImageView(this);icon.setImageBitmap(icon(pkg,px));tile.addView(icon,new LinearLayout.LayoutParams(px,px));
      TextView name=Glint.text(this,it[0],11.5f,520,Glint.INK);Today.label(name,11.5f);name.setGravity(Gravity.CENTER);name.setPadding(Glint.dp(this,1),0,Glint.dp(this,1),0);LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(-1,Glint.dp(this,16));np.topMargin=Glint.dp(this,6);tile.addView(name,np);
      tile.setContentDescription(it[0]);tile.setOnClickListener(v->{f.close();if(pkg.startsWith("@tool:"))handler.postDelayed(()->launch(pkg,null),120);else launch(pkg,icon);});StudioMotion.press(tile,0.92f);
      row.addView(tile,new LinearLayout.LayoutParams(0,-2,1));shown++;
    }
    if(row!=null)for(int k=shown%4;k>0&&k<4;k++)row.addView(new View(this),new LinearLayout.LayoutParams(0,1,1));
  }

  void showMenu(AppGrid.Item item,int index,View from){
    final View anchor=from instanceof AppGrid.Tile?((AppGrid.Tile)from).icon:from;   // lift the icon itself, never the whole cell
    Rect r=new Rect();anchor.getGlobalVisibleRect(r);
    ArrayList<Overlay.IconMenu.Action> actions=new ArrayList<>();
    if(!item.pkg.startsWith("@"))for(ShortcutInfo s:shortcuts(item.pkg)){
      Drawable d=null;try{d=getSystemService(LauncherApps.class).getShortcutIconDrawable(s,getResources().getDisplayMetrics().densityDpi);}catch(Exception ignored){}
      d=monochrome(d);
      CharSequence label=s.getShortLabel()==null?s.getLongLabel():s.getShortLabel();if(label==null)continue;
      actions.add(new Overlay.IconMenu.Action(label.toString(),d,()->{try{Rect b=new Rect();anchor.getGlobalVisibleRect(b);getSystemService(LauncherApps.class).startShortcut(s,b,options(anchor).toBundle());recedeForLaunch();}catch(Exception e){launch(item.pkg,anchor);}},false));
    }
    if(!actions.isEmpty())actions.add(new Overlay.IconMenu.Action("",null,()->{},false));
    boolean inDock=index<0&&dockApps().contains(item.pkg);
    if(inDock){
      actions.add(new Overlay.IconMenu.Action("Change Dock App",Glyphs.make(this,"grid",Glint.INK),()->chooseDockApp(item.pkg),false));
      actions.add(new Overlay.IconMenu.Action("Edit Dock",Glyphs.make(this,"edit",Glint.INK),this::openDock,false));
      actions.add(new Overlay.IconMenu.Action("Change Icon",Glyphs.make(this,"photo",Glint.INK),()->changeIcon(item.pkg,item.name),false));
      actions.add(new Overlay.IconMenu.Action("Remove from Dock",Glyphs.make(this,"minus",Glint.ALERT),()->{ArrayList<String> a=dockApps();a.remove(item.pkg);saveDock(a);},true));
    }
    if(Folders.is(item.pkg)){
      actions.add(new Overlay.IconMenu.Action("Rename Folder",Glyphs.make(this,"edit",Glint.INK),()->renameFolder(item.pkg),false));
      actions.add(new Overlay.IconMenu.Action("Edit Home Screen",Glyphs.make(this,"grid",Glint.INK),()->setEditing(true),false));
    }else if(index>=0){
      actions.add(new Overlay.IconMenu.Action("Rename",Glyphs.make(this,"edit",Glint.INK),()->renameApp(item.pkg,item.name),false));
      actions.add(new Overlay.IconMenu.Action("Change Icon",Glyphs.make(this,"photo",Glint.INK),()->changeIcon(item.pkg,item.name),false));
      actions.add(new Overlay.IconMenu.Action("Edit Home Screen",Glyphs.make(this,"grid",Glint.INK),()->setEditing(true),false));
      if(!item.pkg.startsWith("@"))actions.add(new Overlay.IconMenu.Action("Hide App",Glyphs.make(this,"minus",Glint.INK),()->hideApp(item),false));
      if(!item.pkg.startsWith("@"))actions.add(new Overlay.IconMenu.Action("App Info",Glyphs.make(this,"info",Glint.INK),()->start(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+item.pkg)),null),false));
      actions.add(new Overlay.IconMenu.Action("Remove from Home",Glyphs.make(this,"minus",Glint.ALERT),()->removeItem(item),true));
    }else if(!item.pkg.startsWith("@"))actions.add(new Overlay.IconMenu.Action("App Info",Glyphs.make(this,"info",Glint.INK),()->start(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+item.pkg)),null),false));
    boolean glass=glassTile(item.pkg);
    Bitmap b=glass?tileIcon(item.pkg,Math.max(1,r.width())):icon(item.pkg,Math.max(1,r.width()));
    Overlay.IconMenu menu=new Overlay.IconMenu(this,b,r,actions);menu.lift=HomeDrag.LIFT_SCALE;
    // A folder lifts as the same live glass it is on Home; a raised shadow would show through clear glass, so it lifts without one.
    if(glass){LiquidGlass.apply(menu.lifted,Squircle.iconRadius(r.width())/getResources().getDisplayMetrics().density,LiquidGlass.Style.REGULAR,Glint.CARD_TINT);menu.lifted.setClipToOutline(true);menu.lifted.setElevation(0);}
    // The lifted copy stands in for the icon while the menu is up; the icon comes back however the menu ends.
    // Hidden with visibility, not alpha: an icon faded to 0 and back can stay blank (its page stops drawing it).
    menu.anchorView=anchor;anchor.setVisibility(View.INVISIBLE);show(menu);Runnable closed=menu.onClosed;menu.onClosed=()->{anchor.setVisibility(View.VISIBLE);if(closed!=null)closed.run();};
    menu.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){public void onViewAttachedToWindow(View v){}public void onViewDetachedFromWindow(View v){anchor.setVisibility(View.VISIBLE);}});
  }

  /** Shortcut icons as single-colour glyphs, like iPhone menus: the adaptive foreground, tinted. */
  Drawable monochrome(Drawable d){
    if(d==null)return null;
    Drawable glyph=d instanceof AdaptiveIconDrawable&&((AdaptiveIconDrawable)d).getForeground()!=null?new InsetDrawable(((AdaptiveIconDrawable)d).getForeground(),-0.33f):null;
    if(glyph==null)return d;
    glyph=glyph.mutate();glyph.setColorFilter(new PorterDuffColorFilter(Glint.INK,PorterDuff.Mode.SRC_IN));return glyph;
  }

  List<ShortcutInfo> shortcuts(String pkg){
    ArrayList<ShortcutInfo> out=new ArrayList<>();
    try{
      LauncherApps la=getSystemService(LauncherApps.class);if(!la.hasShortcutHostPermission())return out;
      LauncherApps.ShortcutQuery q=new LauncherApps.ShortcutQuery().setPackage(pkg).setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC|LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST);
      List<ShortcutInfo> list=la.getShortcuts(q,android.os.Process.myUserHandle());
      if(list!=null){list.sort((a,b)->Integer.compare(a.getRank(),b.getRank()));for(ShortcutInfo s:list){if(s.isEnabled()&&out.size()<4)out.add(s);}}
    }catch(Exception ignored){}
    return out;
  }

  long feedSeenAt;
  void openFeed(){
    feedSeenAt=System.currentTimeMillis();
    Overlay.Sheet s=new Overlay.Sheet(this,"Live");
    LiveHub.Media m=hub.media();
    LiveHub.Listener follow=null;
    boolean accessAtOpen=hub.accessGranted();
    if(m!=null){
      int sectionFrom=s.content.getChildCount();boolean[] shownPlaying={m.playing};
      s.section("Now playing");
      LinearLayout r=s.row();r.setPadding(0,0,0,Glint.dp(this,6));
      ImageView art=new ImageView(this);if(m.art!=null)art.setImageBitmap(m.art);else art.setImageBitmap(icon(m.pkg,Glint.dp(this,56)));art.setClipToOutline(true);
      art.setOutlineProvider(new ViewOutlineProvider(){public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),Glint.dp(HomeActivity.this,10));}});
      r.addView(art,new LinearLayout.LayoutParams(Glint.dp(this,56),Glint.dp(this,56)));
      LinearLayout w=Today.column(this);w.setPadding(Glint.dp(this,14),0,0,0);
      TextView t=Glint.text(this,m.title,16,640,Glint.INK);t.setSingleLine();t.setEllipsize(TextUtils.TruncateAt.END);w.addView(t);
      TextView by=Glint.text(this,m.artist+(m.app.isEmpty()?"":" · "+m.app),13,450,Glint.INK2);w.addView(by);
      r.addView(w,new LinearLayout.LayoutParams(0,-2,1));s.content.addView(r);
      LinearLayout controls=s.row();controls.setGravity(Gravity.CENTER);
      ImageView[] b=new ImageView[3];String[][] cs={{"prev","Previous"},{"play","Play"},{"next","Next"}};
      for(int i=0;i<3;i++){
        String what=cs[i][0];ImageView v=b[i]=new ImageView(this);v.setImageDrawable(Glyphs.make(this,what,Glint.INK));v.setPadding(Glint.dp(this,14),Glint.dp(this,14),Glint.dp(this,14),Glint.dp(this,14));v.setContentDescription(cs[i][1]);
        // The sheet stays open, so you can skip twice; the title follows the player below.
        // Play/Pause does what its glyph shows.
        v.setOnClickListener(x->{if(what.equals("play")){if(shownPlaying[0])hub.pause();else hub.play();}else hub.control(what);Haptics.confirm(x);});StudioMotion.press(v,0.86f);
        controls.addView(v,new LinearLayout.LayoutParams(Glint.dp(this,60),Glint.dp(this,56)));
      }
      s.content.addView(controls);
      // Show only what the player supports, and keep words, art and Play/Pause true while the sheet is open.
      java.util.function.Consumer<LiveHub.Media> show=x->{
        // Nothing playing any more (or access was turned off): the section goes, rather than showing a stale track.
        for(int i=sectionFrom;i<s.content.getChildCount()&&i<sectionFrom+3;i++)s.content.getChildAt(i).setVisibility(x==null?View.GONE:View.VISIBLE);
        if(x==null)return;
        shownPlaying[0]=x.playing;
        t.setText(x.title);by.setText(x.artist+(x.app.isEmpty()?"":" · "+x.app));if(x.art!=null)art.setImageBitmap(x.art);else art.setImageBitmap(icon(x.pkg,Glint.dp(this,56)));
        b[1].setImageDrawable(Glyphs.make(this,x.playing?"pause":"play",Glint.INK));b[1].setContentDescription(x.playing?"Pause":"Play");
        b[0].setVisibility(x.canSkipPrevious()?View.VISIBLE:View.INVISIBLE);b[2].setVisibility(x.canSkipNext()?View.VISIBLE:View.INVISIBLE);
      };
      show.accept(m);
      follow=what->{
        if((what&LiveHub.ACCESS)!=0&&hub.accessGranted()!=accessAtOpen){s.close();return;}   // the notifications below are no longer true
        if((what&LiveHub.MEDIA)!=0)show.accept(hub.media());};hub.add(follow);
    }else{
      follow=what->{if((what&LiveHub.ACCESS)!=0&&hub.accessGranted()!=accessAtOpen)s.close();};hub.add(follow);
    }
    if(!hub.accessGranted()){
      s.section("Notifications");
      TextView t=Glint.text(this,"Notification access is off, so Home can't show what arrives. Turn it on for Glint — notifications stay on this phone.",14,430,Glint.INK2);s.content.addView(t);
      LinearLayout r=s.row();r.setPadding(0,Glint.dp(this,10),0,0);r.addView(Today.pill(this,"Turn on",null,()->{s.close();MediaAccess.guide(this);}));s.content.addView(r);
    }else{
      List<LiveHub.Note> notes=hub.recent();
      if(notes.isEmpty())s.content.addView(Glint.text(this,"You're all caught up.",14,430,Glint.INK2));
      // People first, then one row per app with a count, then promotions folded away.
      ArrayList<LiveHub.Note> people=new ArrayList<>(),promos=new ArrayList<>();LinkedHashMap<String,ArrayList<LiveHub.Note>> apps=new LinkedHashMap<>();
      for(LiveHub.Note n:notes){if(n.promo())promos.add(n);else if(n.person())people.add(n);else apps.computeIfAbsent(n.pkg,k->new ArrayList<>()).add(n);}
      if(!people.isEmpty()){s.section("People");for(LiveHub.Note n:people.subList(0,Math.min(6,people.size())))s.content.addView(noteRow(s,n,0,true));}
      if(!apps.isEmpty()){s.section("Apps");int shown=0;for(ArrayList<LiveHub.Note> group:apps.values()){if(shown++>=8)break;s.content.addView(noteRow(s,group.get(0),group.size()-1,false));}}
      if(!promos.isEmpty()){
        LinearLayout fold=s.row();fold.setMinimumHeight(Glint.dp(this,46));
        fold.addView(Glint.text(this,"Promotions · "+promos.size(),14,520,Glint.INK3),new LinearLayout.LayoutParams(0,-2,1));
        ImageView ch=new ImageView(this);ch.setImageDrawable(Glyphs.make(this,"chevron",Glint.INK4));ch.setRotation(90);fold.addView(ch,new LinearLayout.LayoutParams(Glint.dp(this,16),Glint.dp(this,16)));
        int at=s.content.getChildCount()+1;
        fold.setOnClickListener(v->{s.content.removeView(v);int i=at-1;for(LiveHub.Note n:promos)s.content.addView(noteRow(s,n,0,false),Math.min(i++,s.content.getChildCount()));});
        s.section("Quieter");s.content.addView(fold);
      }
    }
    if(!events.isEmpty()){
      s.section("Up next");long now=System.currentTimeMillis();
      for(int i=0;i<Math.min(5,events.size());i++)s.content.addView(today.eventRow(events.get(i),now));
    }
    SunLight.Day d=SunLight.day(System.currentTimeMillis(),TimeZone.getDefault());
    s.section("Light in "+d.place.name);
    String[][] times={{"Sunrise",Today.clock(d.sunrise)},{"Golden hour",Today.clock(d.goldenEveningStart)},{"Sunset",Today.clock(d.sunset)},{"Blue hour ends",Today.clock(d.blueEveningEnd)}};
    for(int i=0;i<times.length;i+=2){LinearLayout r=s.row();r.setPadding(0,0,0,Glint.dp(this,8));for(int j=i;j<i+2;j++){LinearLayout cell=Today.column(this);cell.addView(Glint.text(this,times[j][0],12,560,Glint.INK3));cell.addView(Glint.numerals(Glint.text(this,times[j][1],17,600,Glint.INK)));r.addView(cell,new LinearLayout.LayoutParams(0,-2,1));}s.content.addView(r);}
    show(s);
    if(follow!=null){LiveHub.Listener l=follow;Runnable closed=s.onClosed;s.onClosed=()->{hub.remove(l);if(closed!=null)closed.run();};}
  }
  /** A round initials avatar for people with no photo, like iPhone's Contacts. */
  View monogram(String name){
    StringBuilder in=new StringBuilder();for(String w:name.trim().split("\\s+"))if(!w.isEmpty()&&Character.isLetter(w.charAt(0))&&in.length()<2)in.append(Character.toUpperCase(w.charAt(0)));
    TextView t=Glint.text(this,in.length()==0?"•":in.toString(),13,650,Glint.INK);t.setGravity(Gravity.CENTER);
    GradientDrawable g=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0xFF8E8E96,0xFF5E5E66});g.setShape(GradientDrawable.OVAL);t.setBackground(g);
    return t;
  }

  View noteRow(Overlay.Sheet s,LiveHub.Note n,int more,boolean person){
    LinearLayout r=s.row();r.setPadding(0,Glint.dp(this,8),0,Glint.dp(this,8));r.setGravity(Gravity.TOP);
    View avatar=null;
    if(person&&n.largeIcon!=null)try{Drawable d=n.largeIcon.loadDrawable(this);if(d!=null){ImageView iv=new ImageView(this);iv.setImageDrawable(d);iv.setScaleType(ImageView.ScaleType.CENTER_CROP);iv.setClipToOutline(true);iv.setOutlineProvider(ViewOutlineProvider.BACKGROUND);GradientDrawable o=new GradientDrawable();o.setShape(GradientDrawable.OVAL);o.setColor(0xFF333338);iv.setBackground(o);avatar=iv;}}catch(Exception ignored){}
    // Initials only for something that reads like a name; "Claude has a question" keeps its app icon.
    boolean nameLike=!n.title.isEmpty()&&n.title.trim().split("\\s+").length<=3&&!n.title.toLowerCase(Locale.US).contains(n.app.toLowerCase(Locale.US));
    if(avatar==null&&person&&nameLike)avatar=monogram(n.title);
    r.addView(avatar!=null?avatar:Today.appIcon(this,n.pkg,34),new LinearLayout.LayoutParams(Glint.dp(this,34),Glint.dp(this,34)));
    LinearLayout w=Today.column(this);w.setPadding(Glint.dp(this,12),0,0,0);
    LinearLayout top=s.row();TextView a=Glint.text(this,n.app,12,560,Glint.INK3);top.addView(a,new LinearLayout.LayoutParams(0,-2,1));
    if(more>0){TextView c=Glint.text(this,"+"+more,11,620,Glint.INK3);c.setPadding(Glint.dp(this,7),Glint.dp(this,1),Glint.dp(this,7),Glint.dp(this,1));c.setBackground(Glint.glass(this,8,0x1FFFFFFF));LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-2,-2);cp.rightMargin=Glint.dp(this,8);top.addView(c,cp);}
    top.addView(Glint.numerals(Glint.text(this,Today.ago(n.time),12,500,Glint.INK3)));w.addView(top);
    if(!n.title.isEmpty()){TextView t=Glint.text(this,Today.shortName(n.title),15,620,Glint.INK);t.setMaxLines(1);t.setEllipsize(TextUtils.TruncateAt.END);t.setAutoSizeTextTypeUniformWithConfiguration(12,15,1,android.util.TypedValue.COMPLEX_UNIT_SP);w.addView(t);}
    TextView x=Glint.text(this,Today.clean(n.text),14,430,Glint.INK2);x.setMaxLines(person?3:2);x.setEllipsize(TextUtils.TruncateAt.END);w.addView(x);
    r.addView(w,new LinearLayout.LayoutParams(0,-2,1));
    r.setContentDescription(n.app+", "+n.title+", "+n.text+(more>0?", and "+more+" more":"")+". Double tap to open. Hold to clear.");
    r.setOnClickListener(v->{s.close();openNote(n,v);});
    r.setOnLongClickListener(v->{hub.dismiss(n);Haptics.drop(v);v.animate().alpha(0).translationX(v.getWidth()*0.3f).setDuration(180).withEndAction(()->s.content.removeView(v)).start();return true;});
    StudioMotion.press(r,0.98f);
    return r;
  }

  // Kept for callers that pass a word; LiveHub owns gating and the media-key fallback.
  void MediaControl(LiveHub.Media m,String what){hub.control(what);}
  interface Run{void run(String s);}
  Run MediaController(LiveHub.Media m){return hub::control;}

  void agentBrief(String name,String pkg,AgentFeed.Brief b,long synced){
    Overlay.Sheet s=new Overlay.Sheet(this,b.title);
    TextView p=Glint.text(this,b.preview,15,430,Glint.INK);p.setLineSpacing(0,1.15f);s.content.addView(p);
    TextView note=Glint.text(this,b.scope.equals("mac_session")?"This is a Claude Code session on your Mac. Its summary syncs here over USB; a Mac session can't be resumed from the phone, so continue it at your Mac or start a new chat.":"Continue opens this conversation in its app.",13,430,Glint.INK3);
    note.setPadding(0,Glint.dp(this,14),0,0);s.content.addView(note);
    TextView src=Glint.badge(this,"From "+b.source+" · seen "+Today.ago(b.updated)+" ago · synced "+(synced>0?Today.ago(synced)+" ago":"never"),System.currentTimeMillis()-synced<180000?Glint.SYNCED:Glint.SAVED);src.setPadding(0,Glint.dp(this,12),0,Glint.dp(this,14));s.content.addView(src);
    LinearLayout r=s.row();
    r.addView(Today.pill(this,"Open "+name,"chevron",()->{s.close();launch(pkg,null);}));r.addView(new View(this),new LinearLayout.LayoutParams(Glint.dp(this,8),1));
    r.addView(Today.pill(this,"Ask "+name,"assistant",()->{s.close();compose(name,pkg);}));
    s.content.addView(r);show(s);
  }

  void compose(String name,String pkg){
    Overlay.Sheet s=new Overlay.Sheet(this,"Ask "+name);
    EditText e=new EditText(this);Glint.style(e,17,450,Glint.INK);e.setHint("What do you want to work on?");e.setHintTextColor(Glint.INK3);e.setMinLines(3);e.setGravity(Gravity.TOP);
    e.setBackground(Glint.glass(this,18,0x1AFFFFFF));e.setPadding(Glint.dp(this,14),Glint.dp(this,12),Glint.dp(this,14),Glint.dp(this,12));
    s.content.addView(e,new LinearLayout.LayoutParams(-1,-2));
    TextView hint=Glint.text(this,"Opens a new chat in the "+name+" app with this text. Nothing is sent until you send it there.",12.5f,430,Glint.INK3);hint.setPadding(0,Glint.dp(this,10),0,Glint.dp(this,12));s.content.addView(hint);
    LinearLayout r=s.row();r.addView(Today.primary(this,"Continue in "+name,true,()->{String t=e.getText().toString().trim();s.close();if(t.isEmpty())launch(pkg,null);else ask(pkg,t);}));s.content.addView(r);
    show(s);
    handler.postDelayed(()->{e.requestFocus();WindowInsetsController ic=e.getWindowInsetsController();if(ic!=null)ic.show(WindowInsets.Type.ime());},260);
  }

  @Override public void openSettings(){
    Overlay.Sheet s=new Overlay.Sheet(this,"Glint");
    SharedPreferences ap=getSharedPreferences("appearance",0);
    s.section("Home");
    settingRow(s,"Glint updates",GlintUpdater.version(this),()->{s.close();startActivity(new Intent(this,UpdateActivity.class));});
    if(Welcome.isHome(this)){
      boolean samsung="samsung".equalsIgnoreCase(Build.MANUFACTURER);
      settingRow(s,samsung?"Switch back to One UI Home":"Change home app","",()->Welcome.chooseHome(this));
    }else settingRow(s,"Set Glint as home screen","",()->Welcome.requestHome(this));
    settingRow(s,"Dock apps","Choose and reorder",()->{s.close();openDock();});
    settingRow(s,"Icon pack",IconPacks.label(this),()->{s.close();openIconPacks();});
    settingRow(s,"Home gestures","",()->{s.close();Welcome.open(this);});
    switchRow(s,"Double-tap to lock",ap.getBoolean("double_tap_lock",true),on->ap.edit().putBoolean("double_tap_lock",on).apply(),true);
    settingRow(s,"Layout & motion",appearanceSummary(),()->{s.close();handler.postDelayed(this::openAppearance,240);});
    if(NavigationSetup.state(this)!=NavigationSetup.UNSUPPORTED)settingRow(s,"Navigation gesture feedback",NavigationSetup.summary(this),()->{s.close();handler.postDelayed(()->NavigationSetup.open(this),240);});
    switchRow(s,"Liquid drop under your finger",liquidTouchOn(),on->{ap.edit().putBoolean("liquid_touch",on).apply();if(!on&&liquid!=null)liquid.cancel();},true);
    settingRow(s,"Bring Your Home Screen",HomeImport.canUndo(this)?"Imported":"",()->{s.close();handler.postDelayed(this::openImport,260);});
    settingRow(s,"Undo & backups","",()->{s.close();handler.postDelayed(this::openLayoutRecovery,260);});
    // Theme and icon style are chosen where you can see them: the Layout & motion sheet, with Home live behind it.
    boolean familiar=ap.getBoolean("iphone_theme",false);
    String chosen=getSharedPreferences("appearance",0).getString("icon_style","light");
    settingRow(s,"Home theme & icons",(familiar?"iPhone-inspired":"Glint")+(familiar?"":" · "+ICON_STYLE_NAMES[Math.max(0,java.util.Arrays.asList(ICON_STYLES).indexOf(chosen))]),()->{s.close();handler.postDelayed(()->openAppearance("look"),240);});
    String dream=String.valueOf(Settings.Secure.getString(getContentResolver(),"screensaver_components"));
    settingRow(s,"Nightstand while charging",dream.contains(getPackageName())?"On":"Set up",()->start(new Intent(Settings.ACTION_DREAM_SETTINGS),null));
    settingRow(s,"Wallpaper",wallpaperName(),()->{s.close();openWallpaper();});
    s.section("Glint Edge");
    boolean edgeOn=EdgeService.enabled(this);
    settingRow(s,"Island in every app & edge glow",edgeOn?"On":"Off",()->{try{start(EdgeService.settingsIntent(),null);}catch(Exception e){start(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),null);}});
    settingRow(s,"Preview the edge glow","",()->{s.close();handler.postDelayed(this::previewEdge,300);});
    settingRow(s,"Edge vibration",EdgeFeedback.LEVELS[EdgeFeedback.level(this)],()->{s.close();chooseEdgeVibration();});
    SharedPreferences edge=getSharedPreferences("edge",0);
    switchRow(s,"Edge glow for new notifications",edge.getBoolean("glow",true),on->edge.edit().putBoolean("glow",on).apply(),edgeOn);
    switchRow(s,"Show the island when idle",edge.getBoolean("idle_pill",false),on->edge.edit().putBoolean("idle_pill",on).apply(),edgeOn);
    switchRow(s,"Tap the status bar to scroll to top",edge.getBoolean("tap_top",true),on->edge.edit().putBoolean("tap_top",on).apply(),edgeOn);
    switchRow(s,"Mirror Claude & ChatGPT on Home",AppMirror.enabled(this),on->{AppMirror.setEnabled(this,on);updateAgents();},edgeOn);
    settingRow(s,"Hidden apps","",()->{s.close();handler.postDelayed(this::hiddenApps,300);});
    s.section("Connections");
    settingRow(s,"Optional features","",()->{s.close();Welcome.connections(this);});
    settingRow(s,"Live notifications",hub.accessGranted()?"On":"Off",()->{s.close();MediaAccess.guide(this);});
    settingRow(s,"Calendars",calStatus!=null&&calStatus.permission?(calStatus.icloud?"iCloud + Google":"Google · Add iCloud"):"Allow",()->{if(calendar.permitted())setupICloud();else requestCalendar();});
    settingRow(s,"Apple Watch",WatchLink.paired(this)?(WatchLink.state()==WatchLink.State.PAIRED?"Connected":"Paired"):"Not set up",()->{s.close();handler.postDelayed(()->WatchPairing.open(this),300);});
    s.section("Phone");
    settingRow(s,"All settings","",()->start(new Intent(Settings.ACTION_SETTINGS),null));
    TextView about=Glint.text(this,"Glint. Pull down for search, pull from the top-right for Controls, swipe left for every app, hold an icon to rearrange.",12.5f,430,Glint.INK3);about.setPadding(0,Glint.dp(this,18),0,0);s.content.addView(about);
    show(s);
  }
  EdgeGlow localGlow;
  void endEdgePreview(){
    if(localGlow!=null){localGlow.cancel();root.removeView(localGlow);localGlow=null;}
  }
  void previewEdge(){
    if(!resumed)return;
    EdgeService service=EdgeService.instance();
    if(service!=null){service.previewGlow();return;}
    endEdgePreview();
    EdgeGlow g=new EdgeGlow(this);localGlow=g;
    int w=root.getWidth(),h=root.getHeight();
    float[] radii=new float[4];WindowInsets in=root.getRootWindowInsets();float cx=w/2f,cy=0;
    for(int corner=0;corner<4;corner++){
      RoundedCorner curve=in==null?null:in.getRoundedCorner(corner);
      radii[corner]=curve==null?Glint.dp(this,20):curve.getRadius();
    }
    if(in!=null&&in.getDisplayCutout()!=null&&!in.getDisplayCutout().getBoundingRects().isEmpty()){
      Rect cut=in.getDisplayCutout().getBoundingRects().get(0);cx=cut.exactCenterX();cy=cut.exactCenterY();
    }
    g.configure(w,h,radii,cx,cy);root.addView(g,new FrameLayout.LayoutParams(-1,-1));
    boolean motion=StudioMotion.enabled(this);
    if(motion)g.firstFrame=()->EdgeFeedback.play(this,g.travel,true);
    g.play(0xffffb35c,.9f,!motion,()->{if(localGlow==g)endEdgePreview();});
  }
  void chooseEdgeVibration(){
    Overlay.Sheet options=new Overlay.Sheet(this,"Edge vibration");
    Welcome.paragraph(this,options,"The pulses follow the light around the edge. Notification vibration follows the app’s channel and your phone’s sound settings.");
    for(int i=0;i<EdgeFeedback.LEVELS.length;i++){
      final int level=i;
      settingRow(options,EdgeFeedback.LEVELS[i],i==EdgeFeedback.level(this)?"Selected":"",()->{
        getSharedPreferences("edge",0).edit().putInt(EdgeFeedback.KEY,level).apply();
        options.close();handler.postDelayed(this::previewEdge,300);
      });
    }
    show(options);
  }
  interface Toggle{void set(boolean on);}
  /** An iOS-style switch row that toggles in place. Dimmed when it depends on something that's off. */
  void switchRow(Overlay.Sheet s,String title,boolean value,Toggle toggle,boolean enabled){
    LinearLayout r=s.row();r.setMinimumHeight(Glint.dp(this,50));
    r.addView(Glint.text(this,title,16,500,Glint.INK),new LinearLayout.LayoutParams(0,-2,1));
    Switch sw=new Switch(this,value);r.addView(sw,new LinearLayout.LayoutParams(Glint.dp(this,51),Glint.dp(this,31)));
    r.setAlpha(enabled?1f:0.4f);r.setEnabled(enabled);
    r.setContentDescription(title);
    r.setAccessibilityDelegate(new View.AccessibilityDelegate(){
      @Override public void onInitializeAccessibilityNodeInfo(View host,android.view.accessibility.AccessibilityNodeInfo node){
        super.onInitializeAccessibilityNodeInfo(host,node);
        node.setClassName("android.widget.Switch");
        node.setCheckable(true);
        node.setChecked(sw.on);
      }
    });
    r.setOnClickListener(x->{if(!enabled)return;sw.set(!sw.on,true);toggle.set(sw.on);Haptics.confirm(x);r.sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED);});
    s.content.addView(r);
  }
  /** The switch itself: green when on, with a sliding white knob. */
  static final class Switch extends View {
    boolean on;float t;final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);Spring spring;
    Switch(Context c,boolean on){super(c);this.on=on;t=on?1:0;spring=new Spring(this,t,v->{t=v;invalidate();},0.002f).tune(Spring.SNAPPY);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
    void set(boolean v,boolean animate){on=v;if(animate)spring.to(v?1:0);else spring.snap(v?1:0);}
    @Override protected void onDraw(Canvas c){
      float w=getWidth(),h=getHeight(),r=h/2f;
      p.setColor((int)new android.animation.ArgbEvaluator().evaluate(Math.max(0,Math.min(1,t)),0xFF3A3A3F,0xFF34C759));c.drawRoundRect(0,0,w,h,r,r,p);
      float k=h-Glint.dp(getContext(),4),x=Glint.dp(getContext(),2)+(w-k-Glint.dp(getContext(),4))*t;
      p.setColor(0xFFFFFFFF);p.setShadowLayer(Glint.dp(getContext(),2),0,Glint.dp(getContext(),1),0x40000000);c.drawCircle(x+k/2f,h/2f,k/2f,p);p.clearShadowLayer();
    }
  }

  // ---------------- Bring your home screen ----------------
  /** Import a layout from another launcher, or start from your most-used apps; undo puts back what Glint had. */
  void openImport(){
    Overlay.Sheet s=new Overlay.Sheet(this,"Bring Your Home Screen");
    TextView t=Glint.text(this,"Glint can rebuild your old pages, folders and dock. Nova and Lawnchair can export a backup; Samsung's One UI Home keeps its layout private, so for it Glint starts from the apps you use most.",14.5f,430,Glint.INK2);t.setLineSpacing(0,1.12f);s.content.addView(t);
    s.section("From another launcher");
    settingRow(s,"Choose a Backup…","Nova · Lawnchair",()->{s.close();
      Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
      try{startActivityForResult(i,PICK_LAYOUT);}catch(Exception e){toast("Can't open Files");}});
    TextView how=Glint.text(this,"Nova: Nova Settings → Backup & import settings → Backup. Lawnchair: Settings → About → Create backup. Then choose the file here.",12.5f,430,Glint.INK3);how.setPadding(0,Glint.dp(this,6),0,0);s.content.addView(how);
    s.section("Start fresh");
    settingRow(s,"Your Most-Used Apps","Last 30 days",()->{s.close();
      if(!Welcome.usage(this)){toast("Turn on Screen Time access first");try{startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));}catch(Exception ignored){}return;}
      HomeImport.Result r=HomeImport.fromUsage(this,installedPackages(),dockApps());
      if(r.pages.isEmpty()){toast("Not enough app use to go on yet");return;}
      confirmImport(r,"your most-used apps");});
    if(HomeImport.canUndo(this)){s.section("Undo");settingRow(s,"Put Back My Previous Glint Layout","",()->{s.close();if(HomeImport.undo(this)){loadPages();dockCache=null;buildDock();updateBadges();toast("Previous layout restored");}});}
    show(s);
  }
  Set<String> installedPackages(){HashSet<String> out=new HashSet<>();for(Host.App a:apps)out.add(a.pkg);return out;}
  void importLayout(Uri u){
    bg(()->{
      try{HomeImport.Result r=HomeImport.fromBackup(this,u,installedPackages());handler.post(()->confirmImport(r,"that backup"));}
      catch(Exception e){handler.post(()->toast(e.getMessage()==null?"Couldn't read that backup":e.getMessage()));}
    });
  }
  /** Shows what will come across before anything changes. */
  void confirmImport(HomeImport.Result r,String from){
    Overlay.Sheet s=new Overlay.Sheet(this,"Import Home Screen");
    StringBuilder b=new StringBuilder();int folders=0;for(List<HomeImport.Entry> p:r.pages)for(HomeImport.Entry e:p)if(e.apps!=null)folders++;
    b.append(r.apps()).append(r.apps()==1?" app":" apps").append(" on ").append(r.pages.size()).append(r.pages.size()==1?" page":" pages");
    if(folders>0)b.append(", ").append(folders).append(folders==1?" folder":" folders");
    if(!r.dock.isEmpty())b.append(", and a dock of ").append(r.dock.size());
    b.append(" from ").append(from).append(".");
    if(r.widgets>0)b.append(" ").append(r.widgets).append(r.widgets==1?" widget can't come across; add it":" widgets can't come across; add them").append(" from Glint's widget gallery.");
    if(r.missing>0)b.append(" ").append(r.missing).append(r.missing==1?" app isn't installed here and was":" apps aren't installed here and were").append(" left out.");
    b.append(" Your current Glint layout is kept, so you can undo this.");
    TextView t=Glint.text(this,b.toString(),15,430,Glint.INK);t.setLineSpacing(0,1.12f);s.content.addView(t);
    LinearLayout row=s.row();row.setPadding(0,Glint.dp(this,18),0,0);
    row.addView(Today.primary(this,"Import",false,()->{s.close();
      HomeImport.apply(this,r,this::label);loadPages();dockCache=null;buildDock();updateBadges();goHome(true);toast("Home screen imported");}));
    s.content.addView(row);show(s);
  }

  // ============================================================================================
  // Layout & motion: every change shows on the real Home behind the sheet; Cancel puts it all back
  // ============================================================================================

  static final String[] APPEARANCE_KEYS={"icon_size","icon_size_wide","icon_labels","reduce_motion","launch_style","touch_feedback","icon_style","iphone_theme"};
  static final String[] ICON_STYLES={"light","dark","auto","tinted","glass"},ICON_STYLE_NAMES={"Light","Dark","Auto","Tinted","Glass"};
  String appearanceSummary(){
    SharedPreferences ap=getSharedPreferences("appearance",0);
    String ls=ap.getString("launch_style","scale");
    String motion=ap.getBoolean("reduce_motion",false)||!android.animation.ValueAnimator.areAnimatorsEnabled()?"Reduced motion":ls.equals("none")?"Instant":ls.equals("clip")?"From icon":"Grow";
    int size=wideWindow()?ap.getInt("icon_size_wide",ap.getInt("icon_size",1)):ap.getInt("icon_size",1);
    return new String[]{"Small","Standard","Large"}[Math.max(0,Math.min(2,size))]+" · "+motion;
  }
  void openAppearance(){openAppearance(null);}
  /** {@code focus}: the section to open at (look, icons, grid, motion, touch), or null for the top. */
  void openAppearance(String focus){
    SharedPreferences ap=getSharedPreferences("appearance",0);
    HashMap<String,View> sections=new HashMap<>();
    // What to put back on Cancel: these preferences exactly (present or absent), and the rows.
    final Map<String,?> before=new HashMap<>(ap.getAll());final int rowsBefore=prefs.getInt(GRID_ROWS,0);
    // Only Done keeps the preview. Cancel, Back, a tap on Home behind the sheet, a drag down or the Home button all put
    // every option back exactly as it was.
    boolean[] keep={false};
    Runnable restore=()->{
      if(new HashMap<>(ap.getAll()).equals(before)&&prefs.getInt(GRID_ROWS,0)==rowsBefore)return;   // nothing was changed
      SharedPreferences.Editor e=ap.edit();for(String k:APPEARANCE_KEYS)e.remove(k);
      for(Map.Entry<String,?> v:before.entrySet()){Object o=v.getValue();if(o instanceof Boolean)e.putBoolean(v.getKey(),(Boolean)o);else if(o instanceof Integer)e.putInt(v.getKey(),(Integer)o);else if(o instanceof String)e.putString(v.getKey(),(String)o);else if(o instanceof Long)e.putLong(v.getKey(),(Long)o);else if(o instanceof Float)e.putFloat(v.getKey(),(Float)o);}
      e.commit();if(rowsBefore>0)prefs.edit().putInt(GRID_ROWS,rowsBefore).commit();else prefs.edit().remove(GRID_ROWS).commit();
      wallpaperCommand("dev.glint.launcher.action.PREFS");
      if(!destroying){if(daylight!=null)daylight.setActive(resumed);Squircle.clear();if("tinted".equals(ap.getString("icon_style","")))Squircle.setTint(light().accent);refreshIcons();relayoutHome();}};
    // The revert starts the moment the sheet starts to leave, so Home settles back while the sheet slides away.
    Overlay.Sheet s=new Overlay.Sheet(this,"Layout & motion"){@Override void close(){if(!closing&&!keep[0])restore.run();super.close();}};
    // Home stays sharp and bright above the sheet, so each change can be judged where it lives.
    s.recede=0f;s.dim=0f;s.scrim.setBackgroundColor(0x14000000);
    // Half height, its options scrolling inside: the top of Home (stack, first rows) stays in view as you change things.
    FrameLayout.LayoutParams sp=(FrameLayout.LayoutParams)s.panel.getLayoutParams();sp.height=Math.max(Glint.dp(this,320),Math.round(root.getHeight()*0.5f));s.panel.setLayoutParams(sp);
    View body=s.panel.getChildAt(s.panel.getChildCount()-1);body.setLayoutParams(new LinearLayout.LayoutParams(-1,0,1));
    sections.put("look",s.section("Look"));
    boolean familiarNow=ap.getBoolean("iphone_theme",false);
    View[] iconStyles={null};
    segmented(s,"Theme",new String[]{"Glint","iPhone-inspired"},familiarNow?1:0,i->{
      ap.edit().putBoolean("iphone_theme",i==1).commit();Squircle.clear();refreshIcons();
      blockAllowed(iconStyles[0],i==0,"unavailable with the iPhone-inspired theme",ICONS_NOTE,"The iPhone-inspired theme uses its own icons.");},null);
    String style=ap.getString("icon_style","light");int styleAt=Math.max(0,java.util.Arrays.asList(ICON_STYLES).indexOf(style));
    iconStyles[0]=segmented(s,"Icon style",ICON_STYLE_NAMES,styleAt,i->{
      String n=ICON_STYLES[i];ap.edit().putString("icon_style",n).commit();Squircle.clear();if(n.equals("tinted"))Squircle.setTint(light().accent);refreshIcons();},ICONS_NOTE);
    blockAllowed(iconStyles[0],!familiarNow,"unavailable with the iPhone-inspired theme",ICONS_NOTE,"The iPhone-inspired theme uses its own icons.");
    boolean wide=wideWindow();String sizeKey=wide?"icon_size_wide":"icon_size";
    sections.put("icons",s.section(wide?"Icons on wide screens":"Icons"));
    segmented(s,"Size",new String[]{"Small","Standard","Large"},ap.getInt(sizeKey,ap.getInt("icon_size",1)),i->{ap.edit().putInt(sizeKey,i).commit();relayoutHome();},
      wide?"Wide screens keep their own size.":null);
    switchRow(s,"Names under icons",ap.getBoolean("icon_labels",true),on->{ap.edit().putBoolean("icon_labels",on).commit();relayoutHome();},true);
    sections.put("grid",s.section("Grid"));
    int inUse=Math.max(1,rowsInUse()),rows=gridRows(pager.getHeight());
    String[] counts={"4","5","6","7","8"};
    segmented(s,"Rows",counts,Math.max(0,Math.min(4,rows-4)),i->{prefs.edit().putInt(GRID_ROWS,i+4).commit();relayoutHome();},
      "Fewer than "+inUse+" rows would move icons, so those are off.",inUse-4);
    sections.put("motion",s.section("Motion"));
    boolean systemOff=!android.animation.ValueAnimator.areAnimatorsEnabled();
    boolean reduced=ap.getBoolean("reduce_motion",false)||systemOff;
    View[] opening={null};
    View amount=segmented(s,"Movement",new String[]{"Full","Reduced"},reduced?1:0,i->{
      ap.edit().putBoolean("reduce_motion",i==1).commit();wallpaperCommand("dev.glint.launcher.action.PREFS");if(daylight!=null)daylight.setActive(resumed);
      // The sheet stays put: only the choices that depend on Motion change, so Cancel still knows where you started.
      openingAllowed(opening[0],i==0);},systemOff?"Android's Remove animations is on.":null);
    // Android's own Remove animations wins over Glint's choice: show it as Reduced, and say why it can't change here.
    if(systemOff)blockAllowed(amount,false,"set by Android's Remove animations","","Android's Remove animations is on.");
    String ls=ap.getString("launch_style","scale");
    opening[0]=segmented(s,"Apps open",new String[]{"Grow","From icon","Instant"},ls.equals("clip")?1:ls.equals("none")?2:0,i->ap.edit().putString("launch_style",i==1?"clip":i==2?"none":"scale").commit(),
      OPENING_NOTE);
    openingAllowed(opening[0],!reduced);
    sections.put("touch",segmented(s,"Touch feedback",new String[]{"Off","Subtle","Standard"},Haptics.style(this),i->{ap.edit().putInt("touch_feedback",i).commit();if(i>0)Haptics.confirm(s);},
      "Opening apps and returning Home are always silent."));
    LinearLayout buttons=s.row();buttons.setPadding(0,Glint.dp(this,18),0,0);
    TextView cancel=Today.pill(this,"Cancel",null,s::close);
    buttons.addView(cancel,new LinearLayout.LayoutParams(0,Glint.dp(this,48),1));
    View done=Today.primary(this,"Done",false,()->{keep[0]=true;s.close();});
    LinearLayout.LayoutParams dlp=new LinearLayout.LayoutParams(0,Glint.dp(this,48),1);dlp.leftMargin=Glint.dp(this,12);buttons.addView(done,dlp);
    // Cancel and Done stay in reach at the bottom of the sheet, whatever is scrolled above them; scrolled options fade
    // out under the title instead of reading as a stray subtitle.
    android.graphics.Insets bars=root.getRootWindowInsets()==null?android.graphics.Insets.NONE:root.getRootWindowInsets().getInsets(WindowInsets.Type.systemBars());
    buttons.setPadding(Glint.dp(this,22),Glint.dp(this,10),Glint.dp(this,22),Glint.dp(this,12)+Math.max(0,bars.bottom-Glint.dp(this,8)));
    s.panel.addView(buttons,new LinearLayout.LayoutParams(-1,-2));
    s.scroll.setVerticalFadingEdgeEnabled(true);s.scroll.setFadingEdgeLength(Glint.dp(this,18));
    show(s);
    Runnable shown=s.onClosed;s.onClosed=()->{if(!keep[0])restore.run();if(shown!=null)shown.run();};
    // Opened for one setting (Search, a Settings row): land on it, not on the top of the sheet.
    View target=focus==null?null:sections.get(focus);
    if(target!=null)s.scroll.post(()->s.scroll.scrollTo(0,Math.max(0,target.getTop()-Glint.dp(this,4))));
  }
  static final String ICONS_NOTE="Tinted follows the light.";
  static final String OPENING_NOTE="Instant opens apps with no movement.";
  /** Reduce Motion decides how apps open, so "Apps open" is unavailable (and says why) while it is on. */
  void openingAllowed(View block,boolean allowed){blockAllowed(block,allowed,"unavailable while Reduce Motion is on",OPENING_NOTE,"Reduce Motion is on, so apps open and close without movement.");}
  /** A segmented block that depends on another choice: off cell by cell (TalkBack says why), its note says why too. */
  void blockAllowed(View block,boolean allowed,String why,String noteOn,String noteOff){
    if(block==null)return;
    block.setEnabled(allowed);block.setAlpha(allowed?1f:0.4f);
    ViewGroup track=(ViewGroup)((ViewGroup)block).getChildAt(1);
    for(int i=0;i<track.getChildCount();i++){View c=track.getChildAt(i);c.setEnabled(allowed);
      CharSequence d=c.getContentDescription();String base=d==null?"":d.toString().replace(", "+why,"");
      c.setContentDescription(allowed?base:base+", "+why);}
    View last=((ViewGroup)block).getChildAt(((ViewGroup)block).getChildCount()-1);
    if(last instanceof TextView&&last!=track)((TextView)last).setText(allowed?noteOn:noteOff);
  }

  /** Search's Glint results land on the place each option lives (keys are GlintSettingsIndex ids). */
  @Override public void openSetting(String key){
    switch(key==null?"":key){
      case "reduce_motion":case "launch_style":openAppearance("motion");break;
      case "touch_feedback":openAppearance("touch");break;
      case "icon_style":case "home_theme":openAppearance("look");break;
      case "layout":openAppearance();break;
      case "icon_pack":openIconPacks();break;
      case "dock":openDock();break;
      case "wallpaper":openWallpaper();break;
      case "hidden_apps":hiddenApps();break;
      case "undo":case "backup":case "restore":openLayoutRecovery();break;
      case "updates":startActivity(new Intent(this,UpdateActivity.class));break;
      case "gestures":Welcome.open(this);break;
      case "silent_navigation":NavigationSetup.open(this);break;
      case "smart_stack":setEditing(true);widgetGallery();break;
      default:openSettings();
    }
  }
  /** Re-applies size, labels and rows to every page at once (never moves an icon to another page). */
  void relayoutHome(){if(pager!=null&&pager.getWidth()>0)sizePages(pager.getWidth(),pager.getHeight());buildDock();updateBadges();}

  /** A labelled choice of a few options: tap one, it takes effect at once. Options before {@code firstAllowed} are off. */
  View segmented(Overlay.Sheet s,String title,String[] options,int selected,java.util.function.IntConsumer pick,String note){return segmented(s,title,options,selected,pick,note,0);}
  View segmented(Overlay.Sheet s,String title,String[] options,int selected,java.util.function.IntConsumer pick,String note,int firstAllowed){
    LinearLayout block=new LinearLayout(this);block.setOrientation(LinearLayout.VERTICAL);block.setPadding(0,Glint.dp(this,6),0,Glint.dp(this,10));
    block.addView(Glint.text(this,title,16,500,Glint.INK));
    LinearLayout track=new LinearLayout(this);track.setPadding(Glint.dp(this,3),Glint.dp(this,3),Glint.dp(this,3),Glint.dp(this,3));
    android.graphics.drawable.GradientDrawable tb=new android.graphics.drawable.GradientDrawable();tb.setColor(0x1FFFFFFF);tb.setCornerRadius(Glint.dp(this,12));track.setBackground(tb);
    TextView[] cells=new TextView[options.length];int[] current={selected};
    Runnable paint=()->{for(int i=0;i<cells.length;i++){boolean on=i==current[0];boolean allowed=i>=firstAllowed;
      android.graphics.drawable.GradientDrawable g=new android.graphics.drawable.GradientDrawable();g.setCornerRadius(Glint.dp(this,9));g.setColor(on?0xF2FFFFFF:0x00000000);cells[i].setBackground(g);
      cells[i].setTextColor(on?0xFF0A0A0C:allowed?Glint.INK:Glint.INK4);cells[i].setSelected(on);cells[i].setEnabled(allowed&&block.isEnabled());}};
    for(int i=0;i<options.length;i++){
      final int at=i;TextView cell=Glint.text(this,options[i],15,on(i,selected)?640:520,Glint.INK);cell.setGravity(Gravity.CENTER);cell.setShadowLayer(0,0,0,0);cells[i]=cell;
      cell.setContentDescription(title+", "+options[i]+(i<firstAllowed?", unavailable":""));
      cell.setAccessibilityDelegate(new View.AccessibilityDelegate(){@Override public void onInitializeAccessibilityNodeInfo(View h,android.view.accessibility.AccessibilityNodeInfo n){super.onInitializeAccessibilityNodeInfo(h,n);n.setClassName("android.widget.RadioButton");n.setCheckable(true);n.setChecked(current[0]==at);}});
      cell.setOnClickListener(v->{if(at<firstAllowed||current[0]==at||!block.isEnabled())return;current[0]=at;paint.run();pick.accept(at);});
      track.addView(cell,new LinearLayout.LayoutParams(0,Glint.dp(this,48),1));
    }
    paint.run();
    LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(-1,-2);tp.topMargin=Glint.dp(this,8);block.addView(track,tp);
    if(note!=null){TextView n=Glint.text(this,note,13.5f,450,Glint.INK3);n.setPadding(0,Glint.dp(this,8),0,0);n.setLineSpacing(0,1.1f);block.addView(n);}
    s.content.addView(block);
    return block;
  }
  static boolean on(int i,int selected){return i==selected;}

  // ---- Undo and Redo while rearranging ----
  ImageView undoButton,redoButton;
  /** One line per page, enough to tell which page an undo or redo changed. */
  ArrayList<String> pageSignatures(){ArrayList<String> out=new ArrayList<>();for(AppGrid g:grids){StringBuilder b=new StringBuilder();for(AppGrid.Item it:g.items)b.append(it.pkg).append('|');out.add(b.toString());}return out;}
  ImageView historyButton(boolean redo){
    ImageView b=new ImageView(this);b.setImageDrawable(new UndoGlyph(Glint.INK,redo));b.setPadding(Glint.dp(this,11),Glint.dp(this,11),Glint.dp(this,11),Glint.dp(this,11));
    b.setContentDescription(redo?"Redo":"Undo");b.setTooltipText(redo?"Redo":"Undo");b.setBackground(Glint.onWallpaper(this,18));StudioMotion.press(b);
    b.setOnClickListener(v->{
      if(homeDrag!=null&&homeDrag.active())return;
      ArrayList<String> before=pageSignatures();
      boolean ok=redo?homeHistory.redo():homeHistory.undo();
      if(ok){
        reloadArrangement(true);
        // Show what changed: if it was on a page you can't see, go there.
        ArrayList<String> after=pageSignatures();int changed=-1;
        for(int i=0;i<Math.max(before.size(),after.size());i++){String a=i<before.size()?before.get(i):null,c=i<after.size()?after.get(i):null;if(!java.util.Objects.equals(a,c)){changed=Math.min(i,grids.size()-1);break;}}
        if(changed>=0&&!pageShown(changed)){touchedPage=changed;pager.settle(pager.normalize(changed),0);}
        root.announceForAccessibility(redo?"Redone":"Undone");
      }
      updateHistoryButtons();});
    return b;
  }
  TextView editWidget,editDone;View editWallpaper;int editLevel;
  /** The edit bar's width at a level of compactness, from natural sizes (nothing is changed to find out). */
  int editBarNeeds(int level){
    if(editWidget==null||editDone==null)return 0;
    int gs=Glint.dp(this,12),w=2*Glint.dp(this,level>0?16:25);   // gs: the bar's 12dp glyphs
    w+=level>0?Glint.dp(this,40):Glint.dp(this,14+16+5)+gs+Math.round(editWidget.getPaint().measureText("Widget"));
    w+=Glint.dp(this,44+8);                                   // Settings
    if(level<2)w+=Glint.dp(this,44+5);                        // Wallpaper
    w+=Glint.dp(this,44+5);                                   // Undo
    if(redoButton!=null&&redoButton.getVisibility()!=View.GONE)w+=Glint.dp(this,44+4);
    w+=Glint.dp(this,8)+Glint.dp(this,8);                      // gap, and a little air before Done
    w+=Glint.dp(this,18+18)+Math.round(editDone.getPaint().measureText("Done"));
    return w;
  }
  void editLevel(int level){
    editLevel=level;int side=Glint.dp(this,level>0?16:25);editBar.setPadding(side,0,side,0);
    if(level>0){editWidget.setText("");editWidget.setCompoundDrawablePadding(0);editWidget.setPadding(Glint.dp(this,12),0,Glint.dp(this,12),0);}
    else{editWidget.setText("Widget");editWidget.setCompoundDrawablePadding(Glint.dp(this,5));editWidget.setPadding(Glint.dp(this,14),0,Glint.dp(this,16),0);}
    editWallpaper.setVisibility(level>=2?View.GONE:View.VISIBLE);
  }
  void updateHistoryButtons(){
    if(undoButton==null||homeHistory==null)return;
    boolean u=homeHistory.canUndo(),r=homeHistory.canRedo();
    undoButton.setEnabled(u);undoButton.setAlpha(u?1f:0.35f);
    // Redo appears only when there is something to redo, so the bar never crowds Done off a narrow phone.
    redoButton.setEnabled(r);redoButton.setVisibility(r?View.VISIBLE:View.GONE);
  }
  /** A curved arrow: back for Undo, forward for Redo. */
  static final class UndoGlyph extends Drawable {
    final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);final boolean redo;
    UndoGlyph(int color,boolean redo){this.redo=redo;p.setColor(color);p.setStyle(Paint.Style.STROKE);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);}
    @Override public void draw(Canvas c){
      Rect b=getBounds();float w=b.width(),h=b.height();p.setStrokeWidth(Math.max(2f,w*0.1f));
      c.save();c.translate(b.left,b.top);if(redo){c.scale(-1,1,w/2f,h/2f);}
      Path arc=new Path();arc.moveTo(w*0.22f,h*0.42f);arc.lineTo(w*0.62f,h*0.42f);arc.cubicTo(w*0.86f,h*0.42f,w*0.86f,h*0.82f,w*0.62f,h*0.82f);arc.lineTo(w*0.42f,h*0.82f);c.drawPath(arc,p);
      Path head=new Path();head.moveTo(w*0.36f,h*0.26f);head.lineTo(w*0.2f,h*0.42f);head.lineTo(w*0.36f,h*0.58f);c.drawPath(head,p);
      c.restore();
    }
    @Override public void setAlpha(int a){p.setAlpha(a);}
    @Override public void setColorFilter(ColorFilter f){p.setColorFilter(f);}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
  }

  void openLayoutRecovery(){
    Overlay.Sheet s=new Overlay.Sheet(this,"Undo & backups");
    Welcome.paragraph(this,s,"Your recent arrangements are kept on this phone. Backups include pages, folders, dock and app labels. Widget connections, custom icon images, accounts and app data are separate.");
    if(homeHistory.canUndo())settingRow(s,"Undo last arrangement","",()->{if(homeHistory.undo()){reloadArrangement();toast("Arrangement restored");}else toast("Couldn't restore that arrangement");});
    if(homeHistory.canRedo())settingRow(s,"Redo arrangement","",()->{if(homeHistory.redo()){reloadArrangement();toast("Arrangement redone");}else toast("Couldn't redo that arrangement");});
    settingRow(s,"Save Home backup","",()->{s.close();try{Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json").putExtra(Intent.EXTRA_TITLE,"Glint Home "+new java.text.SimpleDateFormat("yyyy-MM-dd",Locale.US).format(new Date())+".json");startActivityForResult(i,SAVE_HOME);}catch(Exception e){toast("Can't open Files");}});
    settingRow(s,"Restore Home backup","",()->{s.close();try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json"),READ_HOME);}catch(Exception e){toast("Can't open Files");}});
    show(s);
  }
  void previewHomeBackup(String raw,String summary){
    if(!resumed)return;
    Overlay.Sheet s=new Overlay.Sheet(this,"Restore Home layout?");Welcome.paragraph(this,s,summary);
    Welcome.action(this,s,Today.primary(this,"Restore layout",false,()->{if(homeHistory.restore(raw)){reloadArrangement();toast("Home layout restored");}else toast("Couldn't restore this backup");}));
    Welcome.action(this,s,Today.pill(this,"Cancel",null,s::close));show(s);
  }
  void reloadArrangement(){reloadArrangement(false);}
  boolean restoringArrangement;
  void reloadArrangement(boolean keepEditing){
    if(homeDrag!=null)homeDrag.clear();closeAll(false);Squircle.clear();restoringArrangement=true;loadPages();restoringArrangement=false;
    if(editingHome&&!keepEditing)setEditing(false);dockCache=null;buildDock();updateBadges();pager.go(pager.page,false);homeHistory.acceptCurrent();Haptics.confirm(root);
  }

  void settingRow(Overlay.Sheet s,String title,String value,Runnable run){
    LinearLayout r=s.row();r.setMinimumHeight(Glint.dp(this,50));
    r.addView(Glint.text(this,title,16,500,Glint.INK),new LinearLayout.LayoutParams(0,-2,1));
    TextView v=Glint.text(this,value,14,500,Glint.INK3);r.addView(v);
    ImageView ch=new ImageView(this);ch.setImageDrawable(Glyphs.make(this,"chevron",Glint.INK4));r.addView(ch,new LinearLayout.LayoutParams(Glint.dp(this,18),Glint.dp(this,18)));
    r.setContentDescription(title+(value.isEmpty()?"":", "+value));r.setOnClickListener(x->run.run());StudioMotion.press(r,0.98f);
    s.content.addView(r);
  }

  boolean installed(String pkg){try{getPackageManager().getPackageInfo(pkg,0);return true;}catch(Exception e){return false;}}

  void appleWatch(){
    Overlay.Sheet s=new Overlay.Sheet(this,"Apple Watch");
    TextView t=Glint.text(this,"Apple doesn't let an Apple Watch pair with Android. The watch stays activated on an iPhone. Two ways to bring this phone to your wrist:",15,430,Glint.INK);t.setLineSpacing(0,1.12f);s.content.addView(t);
    s.section("Direct · Merge Watch");
    TextView m=Glint.text(this,"A third-party bridge (Merge app on this phone and on the watch) that relays chosen notifications over Bluetooth, with an encrypted internet fallback. About $6/month after a trial. Alerts appear inside the Merge watch app, not as native watch notifications. Its privacy policy includes analytics and an installed-app list.",13.5f,430,Glint.INK2);m.setLineSpacing(0,1.12f);s.content.addView(m);
    LinearLayout r=s.row();r.setPadding(0,Glint.dp(this,10),0,0);boolean merge=installed("com.mergecorp.mergeandroid");r.addView(Today.primary(this,merge?"Open Merge":"Get Merge",true,()->{s.close();if(merge)launch("com.mergecorp.mergeandroid",null);else openUrl("market://details?id=com.mergecorp.mergeandroid","com.android.vending");}));s.content.addView(r);
    s.section("Through your iPhone");
    TextView i=Glint.text(this,"Keep the iPhone powered at home. Your shared iCloud calendar already reaches the watch through it. For alerts, an encrypted push app (Pushover or Bark) on the iPhone can mirror chosen notifications from this phone.",13.5f,430,Glint.INK2);i.setLineSpacing(0,1.12f);s.content.addView(i);
    show(s);
  }

  /** What Home shows over its wallpaper, for the wallpaper editor's preview: the pages and dock (the island would sit under Cancel and Done). */
  View[] wallpaperPreviewViews(){return new View[]{column};}

  int homeWallpaperId(){
    try{return WallpaperManager.getInstance(this).getWallpaperId(WallpaperManager.FLAG_SYSTEM);}
    catch(RuntimeException unavailable){return -1;}
  }
  /** Home shows the phone's wallpaper (a photo), not Glint's Dynamic light. */
  boolean showingPhoto(){return prefs.getBoolean("system_wallpaper",false)&&!DaylightView.liveWallpaperActive(this);}
  String wallpaperName(){return showingPhoto()?"Photo":"Dynamic";}

  /**
   * Wallpaper, as on iPhone: the two kinds side by side as pictures (the current one checked), then what you can do
   * with a photo. Tap Photo or Dynamic to switch; tap the checked photo to edit it.
   */
  @Override public void openWallpaper(){
    Overlay.Sheet s=new Overlay.Sheet(this,"Wallpaper");
    boolean photo=showingPhoto(),editable=photo&&WallpaperEditor.canAdjust(this),live=DaylightView.liveWallpaperActive(this);
    Runnable edit=()->{s.close();if(editingHome)setEditing(false);show(WallpaperEditor.adjust(this));};
    Runnable choose=()->{s.close();pickWallpaperPhoto();};

    // The photo's picture: Glint's own copy of it (read off the main thread), or a photo glyph when it can't see it.
    FrameLayout photoPreview=new FrameLayout(this);
    ImageView glyph=new ImageView(this);glyph.setImageDrawable(Glyphs.make(this,"photo",Glint.INK3));
    photoPreview.addView(glyph,new FrameLayout.LayoutParams(Glint.dp(this,34),Glint.dp(this,34),Gravity.CENTER));
    ImageView picture=new ImageView(this);picture.setScaleType(ImageView.ScaleType.CENTER_CROP);photoPreview.addView(picture,new FrameLayout.LayoutParams(-1,-1));
    new Thread(()->{Bitmap b=GlassWallpaper.thumbnail(this);if(b!=null)runOnUiThread(()->{picture.setImageBitmap(b);glyph.setVisibility(View.GONE);});},"wallpaper-thumbnail").start();
    DaylightView light=new DaylightView(this);light.setActive(true);

    LinearLayout choices=s.row();choices.setGravity(Gravity.CENTER);choices.setPadding(0,Glint.dp(this,6),0,Glint.dp(this,18));
    choices.addView(wallpaperChoice("Photo",photoPreview,photo,()->{
      if(photo){if(editable)edit.run();else choose.run();}
      else if(live)choose.run();   // the phone's wallpaper is Dynamic itself: there is no photo to go back to
      else{prefs.edit().putBoolean("system_wallpaper",true).apply();syncBackdrop();s.close();}
    }));
    choices.addView(new View(this),new LinearLayout.LayoutParams(Glint.dp(this,28),1));
    choices.addView(wallpaperChoice("Dynamic",light,!photo,()->{
      if(photo){prefs.edit().putBoolean("system_wallpaper",false).apply();syncBackdrop();}
      s.close();
    }));
    s.content.addView(choices);

    LinearLayout actions=s.row();
    if(editable){
      TextView e=Today.pill(this,"Edit Photo",null,edit);e.setMinHeight(Glint.dp(this,48));actions.addView(e,new LinearLayout.LayoutParams(0,-2,1));
      actions.addView(new View(this),new LinearLayout.LayoutParams(Glint.dp(this,10),1));
      TextView n=Today.primary(this,"New Photo",false,choose);n.setMinHeight(Glint.dp(this,48));actions.addView(n,new LinearLayout.LayoutParams(0,-2,1));
    }else{TextView n=Today.primary(this,"Choose Photo",false,choose);n.setMinHeight(Glint.dp(this,48));actions.addView(n,new LinearLayout.LayoutParams(-1,-2));}
    s.content.addView(actions);

    // Everything else Android offers (the phone maker's wallpapers, live wallpapers), in its own picker.
    TextView more=Glint.text(this,"More Wallpapers",15,560,Glint.INK2);more.setGravity(Gravity.CENTER);more.setPadding(0,Glint.dp(this,16),0,Glint.dp(this,6));
    more.setOnClickListener(v->{
      prefs.edit().putInt("wallpaper_before_picker",homeWallpaperId()).apply();
      try{startActivityForResult(new Intent(Intent.ACTION_SET_WALLPAPER),PICK_WALLPAPER);s.close();}
      catch(ActivityNotFoundException unavailable){prefs.edit().remove("wallpaper_before_picker").apply();toast("No wallpaper picker available");}
    });
    s.content.addView(more,new LinearLayout.LayoutParams(-1,-2));
    show(s);
  }

  void pickWallpaperPhoto(){
    Intent pick=Build.VERSION.SDK_INT>=33?new Intent(android.provider.MediaStore.ACTION_PICK_IMAGES):new Intent(Intent.ACTION_GET_CONTENT).setType("image/*");
    try{startActivityForResult(pick,PICK_PHOTO);}catch(ActivityNotFoundException unavailable){toast("No photo picker available");}
  }

  /** One choice in the Wallpaper sheet: a picture with the screen's shape, its name, and iOS's round check under it. */
  LinearLayout wallpaperChoice(String name,View preview,boolean selected,Runnable pick){
    LinearLayout c=Today.column(this);c.setGravity(Gravity.CENTER_HORIZONTAL);
    int[] panel=GlassWallpaper.panel(this);int w=Glint.dp(this,112),h=Math.round(w*panel[1]/(float)panel[0]),pad=Glint.dp(this,4);
    FrameLayout ring=new FrameLayout(this);ring.setPadding(pad,pad,pad,pad);
    GradientDrawable g=new GradientDrawable();g.setCornerRadius(Glint.dp(this,22));g.setStroke(Glint.dp(this,2.5f),selected?0xFFFFFFFF:0x00000000);ring.setBackground(g);
    FrameLayout clip=new FrameLayout(this);clip.setBackgroundColor(0xFF1C1C1E);clip.setClipToOutline(true);
    float r=Glint.dp(this,18);clip.setOutlineProvider(new ViewOutlineProvider(){public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),r);}});
    clip.addView(preview,new FrameLayout.LayoutParams(-1,-1));ring.addView(clip,new FrameLayout.LayoutParams(-1,-1));
    c.addView(ring,new LinearLayout.LayoutParams(w+2*pad,h+2*pad));
    TextView label=Glint.text(this,name,15,620,Glint.INK);label.setGravity(Gravity.CENTER);label.setPadding(0,Glint.dp(this,10),0,Glint.dp(this,8));c.addView(label,new LinearLayout.LayoutParams(-2,-2));
    View check=new View(this){
      final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);final Path tick=new Path();
      @Override protected void onDraw(Canvas cv){
        float s=getWidth(),m=s/2f;
        if(selected){p.setStyle(Paint.Style.FILL);p.setColor(0xFFFFFFFF);cv.drawCircle(m,m,m,p);
          p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(s*0.1f);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);p.setColor(0xFF0A0A0C);
          tick.reset();tick.moveTo(s*0.29f,s*0.52f);tick.lineTo(s*0.44f,s*0.67f);tick.lineTo(s*0.72f,s*0.36f);cv.drawPath(tick,p);}
        else{p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(Glint.dp(getContext(),1.5f));p.setColor(Glint.INK4);cv.drawCircle(m,m,m-p.getStrokeWidth(),p);}
      }
    };
    c.addView(check,new LinearLayout.LayoutParams(Glint.dp(this,24),Glint.dp(this,24)));
    c.setOnClickListener(v->{Haptics.tick(v);pick.run();});StudioMotion.press(c,0.97f);
    c.setContentDescription(name+" wallpaper");c.setStateDescription(selected?"Selected":"Not selected");
    return c;
  }

  /**
   * Glint never scrolls the wallpaper with its pages, so pin it to the centre explicitly: the glass's copy of the photo
   * is centre-cropped, and this keeps what Android shows lined up with what the glass bends.
   */
  void centerWallpaper(){
    if(root==null||root.getWindowToken()==null)return;
    try{WallpaperManager wm=WallpaperManager.getInstance(this);wm.setWallpaperOffsetSteps(0f,0f);wm.setWallpaperOffsets(root.getWindowToken(),0.5f,0.5f);}catch(RuntimeException ignored){}
  }

  void syncBackdrop(){
    boolean daylightLive=DaylightView.liveWallpaperActive(this);
    GlassWallpaper.refresh(this,prefs.getBoolean("system_wallpaper",false)&&!daylightLive);
    boolean live=prefs.getBoolean("system_wallpaper",false)||daylightLive;
    if(live&&daylight!=null){daylight.setActive(false);root.removeView(daylight);daylight=null;}
    else if(!live&&daylight==null){daylight=new DaylightView(this);root.addView(daylight,0,new FrameLayout.LayoutParams(-1,-1));daylight.setActive(resumed);}
  }

  void setLiveWallpaper(){
    Intent i=new Intent(android.app.WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(android.app.WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,new ComponentName(this,GlintWallpaper.class));
    start(i,null);
  }

  void openNotificationAccess(){
    Intent i=new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,new ComponentName(this,AssistantNotifications.class).flattenToString());
    try{start(i,null);}catch(Exception e){start(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),null);}
  }

  void requestCalendar(){requestPermissions(new String[]{Manifest.permission.READ_CALENDAR},7);}
  @Override public void onRequestPermissionsResult(int code,String[] p,int[] r){super.onRequestPermissionsResult(code,p,r);if(code==8&&memories!=null){memories.loadedDay="";memories.update();}
    if(code==MusicGlass.REQUEST)MusicGlass.permissionResult(this,r);
    if(code==7)restartCalendar();
    if(code==WatchPairing.REQUEST)WatchPairing.permissionsResult(this,r);
    if(code==9){
      if(r.length==0)return;   // the request was interrupted; keep waiting for the real answer
      boolean all=true;for(int g:r)if(g!=PackageManager.PERMISSION_GRANTED)all=false;
      Runnable go=pendingICloud,denied=pendingICloudDenied;pendingICloud=null;pendingICloudDenied=null;restartCalendar();
      if(all){if(go!=null)go.run();}
      else{
        if(denied!=null)denied.run();
        // Denied for good: Android won't ask again, so open Glint's settings where calendar access can be allowed.
        if(!shouldShowRequestPermissionRationale(Manifest.permission.WRITE_CALENDAR))
          try{startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.fromParts("package",getPackageName(),null)));}catch(Exception ignored){}
      }
    }}

  /** A numbered step with a hanging indent: wrapped lines align under the text, not the number. */
  View step(String n,String text){
    LinearLayout r=new LinearLayout(this);r.setPadding(0,0,0,Glint.dp(this,8));
    TextView num=Glint.numerals(Glint.text(this,n,14,650,Glint.INK));r.addView(num,new LinearLayout.LayoutParams(Glint.dp(this,22),-2));
    r.addView(Glint.text(this,text,14,450,Glint.INK2),new LinearLayout.LayoutParams(0,-2,1));
    return r;
  }

  // ---------------- iCloud Calendar (Glint's own sync; see ICloudSync) ----------------

  Runnable pendingICloud;   // a connect waiting on the calendar permission prompt (held in memory only)

  void setupICloud(){
    if(ICloudSync.connected(this)){icloudStatus();return;}
    icloudConnect("");
  }

  void icloudConnect(String presetUser){
    Overlay.Sheet s=new Overlay.Sheet(this,"iCloud Calendar");
    TextView t=Glint.text(this,"Glint brings your iCloud calendars to this phone, so Home, Nightstand and Samsung Calendar all show them. No extra app.",15,430,Glint.INK);t.setLineSpacing(0,1.12f);s.content.addView(t);
    s.section("Two quick steps");
    s.content.addView(step("1","Make an app-specific password at account.apple.com → Sign-In and Security → App-Specific Passwords. Apple shows it once."));
    LinearLayout open=s.row();open.setPadding(Glint.dp(this,22),0,0,Glint.dp(this,12));
    open.addView(Today.pill(this,"account.apple.com","out",()->openUrl("https://account.apple.com/account/manage","com.android.chrome")));s.content.addView(open);
    s.content.addView(step("2","Enter it here. Glint keeps it encrypted on this phone and sends it only to iCloud."));
    EditText user=field("Apple ID email",android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,View.AUTOFILL_HINT_EMAIL_ADDRESS);
    if(!presetUser.isEmpty()){user.setText(presetUser);user.setEnabled(false);user.setAlpha(0.6f);}   // re-entering the password for the same Apple ID
    // Not offered to password managers: Apple shows this password once, and it should live only here and in iCloud.
    EditText pass=field("App-specific password",android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD,null);
    LinearLayout.LayoutParams fp=new LinearLayout.LayoutParams(-1,-2);fp.topMargin=Glint.dp(this,6);
    s.content.addView(user,fp);
    LinearLayout.LayoutParams pp=new LinearLayout.LayoutParams(-1,-2);pp.topMargin=Glint.dp(this,10);
    s.content.addView(pass,pp);
    TextView err=Glint.text(this,"",13.5f,520,Glint.UNAVAILABLE);err.setPadding(0,Glint.dp(this,10),0,0);err.setVisibility(View.GONE);s.content.addView(err);
    LinearLayout r=s.row();r.setPadding(0,Glint.dp(this,14),0,0);
    TextView[] go=new TextView[1];
    go[0]=Today.primary(this,"Connect",false,()->{
      String u=user.getText().toString(),pw=pass.getText().toString();
      if(!u.trim().contains("@")||pw.trim().isEmpty()){err.setText("Enter your Apple ID email and the app-specific password.");err.setVisibility(View.VISIBLE);return;}
      WindowInsetsController ic=pass.getWindowInsetsController();if(ic!=null)ic.hide(WindowInsets.Type.ime());
      connectICloud(s,u,pw,go[0],err);
    });
    r.addView(go[0]);s.content.addView(r);
    // If iCloud Mail is already connected in Glint, its address is a good guess.
    if(presetUser.isEmpty())bg(()->{String m="";try{m=SecretStore.read(this,"icloud_user");}catch(Exception ignored){}String mail=m;
      if(!mail.isEmpty())handler.post(()->{if(user.getText().length()==0)user.setText(mail);});});
    TextView note=Glint.text(this,"One-way for now: events come from iCloud to this phone every 30 minutes and whenever you open Home. Add or change events on your iPhone, Mac or iCloud.com. iCloud Reminders can't sync to Android.",12.5f,430,Glint.INK3);
    note.setPadding(0,Glint.dp(this,16),0,0);s.content.addView(note);
    show(s);
  }

  EditText field(String hint,int type,String autofill){
    EditText e=new EditText(this);Glint.style(e,16,450,Glint.INK);e.setHint(hint);e.setHintTextColor(Glint.INK3);e.setSingleLine(true);
    e.setInputType(type);
    if(autofill!=null){e.setAutofillHints(autofill);e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_YES);}
    else e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
    e.setBackground(Glint.glass(this,14,0x1AFFFFFF));e.setPadding(Glint.dp(this,14),Glint.dp(this,12),Glint.dp(this,14),Glint.dp(this,12));
    return e;
  }

  Runnable pendingICloudDenied;
  void connectICloud(Overlay.Sheet s,String user,String pass,TextView go,TextView err){
    if(!go.isEnabled())return;   // a second tap while connecting or while Android is asking
    if(checkSelfPermission(Manifest.permission.WRITE_CALENDAR)!=PackageManager.PERMISSION_GRANTED||checkSelfPermission(Manifest.permission.READ_CALENDAR)!=PackageManager.PERMISSION_GRANTED){
      if(pendingICloud!=null)return;
      go.setEnabled(false);go.setAlpha(0.7f);
      pendingICloud=()->{go.setEnabled(true);go.setAlpha(1f);connectICloud(s,user,pass,go,err);};
      pendingICloudDenied=()->{go.setEnabled(true);go.setAlpha(1f);err.setText("Glint needs calendar access to add your iCloud calendars.");err.setVisibility(View.VISIBLE);};
      requestPermissions(new String[]{Manifest.permission.READ_CALENDAR,Manifest.permission.WRITE_CALENDAR},9);
      return;
    }
    go.setText("Connecting…");go.setEnabled(false);go.setAlpha(0.7f);err.setVisibility(View.GONE);
    Context app=getApplicationContext();
    try{ICloudSync.SYNC.execute(()->{
      ICloudSync.Result r=ICloudSync.connect(app,user,pass);
      handler.post(()->{
        if(r.ok){
          try{android.view.autofill.AutofillManager afm=getSystemService(android.view.autofill.AutofillManager.class);if(afm!=null)afm.cancel();}catch(Exception ignored){}
          Haptics.confirm(go);s.close();restartCalendar();handler.postDelayed(this::icloudStatus,320);
        }else{
          go.setText("Connect");go.setEnabled(true);go.setAlpha(1f);err.setText(r.message);err.setVisibility(View.VISIBLE);
          if(!go.isAttachedToWindow())Toast.makeText(this,r.message,Toast.LENGTH_LONG).show();
        }
      });
    });}catch(java.util.concurrent.RejectedExecutionException ignored){}
  }

  /**
   * One Apple sign-in for everything: once Mail has your Apple ID and app-specific password, iCloud Calendar connects
   * with the same ones (Apple's app-specific passwords work for mail and calendars alike). Retried every few hours if
   * Apple refuses or the phone is offline; never if calendar access hasn't been allowed.
   */
  void linkICloud(){
    if(ICloudSync.connected(this)||!MailStore.connected(this))return;
    if(checkSelfPermission(Manifest.permission.WRITE_CALENDAR)!=PackageManager.PERMISSION_GRANTED||checkSelfPermission(Manifest.permission.READ_CALENDAR)!=PackageManager.PERMISSION_GRANTED)return;
    long tried=prefs.getLong("icloud_link_tried",0);if(System.currentTimeMillis()-tried<6*3600_000L)return;
    prefs.edit().putLong("icloud_link_tried",System.currentTimeMillis()).apply();
    Context app=getApplicationContext();
    try{ICloudSync.SYNC.execute(()->{
      String u,p;try{u=SecretStore.read(app,"icloud_user").trim();p=SecretStore.read(app,"icloud_password").trim();}catch(Exception e){return;}
      if(u.isEmpty()||p.isEmpty())return;
      ICloudSync.Result r=ICloudSync.connect(app,u,p);
      handler.post(()->{if(r.ok){restartCalendar();Toast.makeText(this,"iCloud Calendar connected with your Mail sign-in",Toast.LENGTH_LONG).show();}});
    });}catch(java.util.concurrent.RejectedExecutionException ignored){}
  }

  void restartCalendar(){calendar.stop();calendar.start((list,st)->{events=list;calStatus=st;today.update(list,st,light());updateIsland(false);});}

  void icloudStatus(){
    Overlay.Sheet s=new Overlay.Sheet(this,"iCloud Calendar");
    boolean bad=ICloudSync.needsPassword(this);long last=ICloudSync.lastSync(this),wait=ICloudSync.notBefore(this);
    String error=ICloudSync.lastError(this);
    boolean waiting=wait>System.currentTimeMillis();
    String state=bad?"Needs a new app-specific password":waiting?"Waiting for iCloud until "+Today.clock(wait):last>0?"Live · synced "+agoWords(last):error.isEmpty()?"Syncing…":"Not synced yet";
    boolean warn=bad||waiting||(last==0&&!error.isEmpty());
    TextView badge=Glint.badge(this,state,warn?Glint.UNAVAILABLE:Glint.LIVE);badge.setTextSize(13.5f);s.content.addView(badge);
    TextView acct=Glint.text(this,ICloudSync.account(this),15,500,Glint.INK2);acct.setPadding(0,Glint.dp(this,8),0,0);s.content.addView(acct);
    if(!bad&&!error.isEmpty()){TextView e=Glint.text(this,error,13,450,Glint.INK3);e.setPadding(0,Glint.dp(this,6),0,0);s.content.addView(e);}
    org.json.JSONArray cals=ICloudSync.calendars(this);
    if(cals.length()>0){
      s.section("On this phone");
      for(int i=0;i<cals.length();i++){
        org.json.JSONObject o=cals.optJSONObject(i);if(o==null)continue;
        LinearLayout row=s.row();row.setMinimumHeight(Glint.dp(this,40));
        View dot=new View(this);GradientDrawable g=new GradientDrawable();g.setShape(GradientDrawable.OVAL);int col=o.optInt("color");g.setColor(col!=0?col:0xFF8E8E93);dot.setBackground(g);
        row.addView(dot,new LinearLayout.LayoutParams(Glint.dp(this,12),Glint.dp(this,12)));
        TextView n=Glint.text(this,o.optString("name"),16,500,Glint.INK);n.setPadding(Glint.dp(this,12),0,0,0);n.setMaxLines(1);n.setEllipsize(TextUtils.TruncateAt.END);row.addView(n,new LinearLayout.LayoutParams(0,-2,1));
        if(o.optBoolean("readOnly"))row.addView(Glint.text(this,"Shared",13,500,Glint.INK3));
        s.content.addView(row);
      }
    }
    LinearLayout r=s.row();r.setPadding(0,Glint.dp(this,16),0,0);
    if(bad)r.addView(Today.primary(this,"Enter new password",false,()->{s.close();handler.postDelayed(()->icloudConnect(ICloudSync.typed(this)),320);}));
    else{
      TextView[] sync=new TextView[1];
      sync[0]=Today.primary(this,"Sync now",false,()->{
        if(!sync[0].isEnabled())return;
        sync[0].setText("Syncing…");sync[0].setEnabled(false);sync[0].setAlpha(0.7f);
        Context app=getApplicationContext();
        try{ICloudSync.SYNC.execute(()->{ICloudSync.Result res=ICloudSync.syncNow(app,true);handler.post(()->{
          sync[0].setEnabled(true);sync[0].setAlpha(1f);sync[0].setText(res.ok?"Synced":"Sync now");
          TextView b=Glint.badge(this,res.ok?(res.message.isEmpty()&&res.failed.isEmpty()&&res.skipped==0?"Live · synced just now":"Synced · "+ICloudSync.lastError(app)):res.message,res.ok?Glint.LIVE:Glint.UNAVAILABLE);
          badge.setCompoundDrawables(b.getCompoundDrawables()[0],null,null,null);badge.setText(b.getText());
          if(res.ok){Haptics.confirm(sync[0]);restartCalendar();}
          if(res.auth){s.close();handler.postDelayed(this::icloudStatus,320);}
        });});}catch(java.util.concurrent.RejectedExecutionException ignored){}
      });
      r.addView(sync[0]);
    }
    r.addView(new View(this),new LinearLayout.LayoutParams(Glint.dp(this,8),1));
    TextView off=Today.pill(this,"Disconnect",null,()->{s.close();handler.postDelayed(this::icloudDisconnect,320);});off.setTextColor(Glint.ALERT);r.addView(off);
    s.content.addView(r);
    TextView note=Glint.text(this,"Events come from iCloud to this phone every 30 minutes and whenever you open Home. They're read-only here; change them on your iPhone, Mac or iCloud.com.",12.5f,430,Glint.INK3);
    note.setPadding(0,Glint.dp(this,16),0,0);s.content.addView(note);
    show(s);
  }

  void icloudDisconnect(){
    Overlay.Sheet s=new Overlay.Sheet(this,"Disconnect iCloud?");
    TextView t=Glint.text(this,"Your iCloud calendars are removed from this phone and Glint forgets the password. Nothing changes in iCloud.",15,430,Glint.INK);t.setLineSpacing(0,1.12f);s.content.addView(t);
    LinearLayout r=s.row();r.setPadding(0,Glint.dp(this,16),0,0);
    TextView[] d=new TextView[1];Context app=getApplicationContext();
    d[0]=Today.pill(this,"Disconnect",null,()->{
      if(!d[0].isEnabled())return;d[0].setText("Removing…");d[0].setEnabled(false);d[0].setAlpha(0.7f);
      // Its own thread: stopping a sync in flight must not wait behind it.
      new Thread(()->{ICloudSync.disconnect(app);handler.post(()->{s.close();restartCalendar();});},"Glint iCloud disconnect").start();
    });
    d[0].setTextColor(Glint.ALERT);r.addView(d[0]);
    r.addView(new View(this),new LinearLayout.LayoutParams(Glint.dp(this,8),1));
    r.addView(Today.pill(this,"Cancel",null,s::close));
    s.content.addView(r);
    show(s);
  }

  static String agoWords(long t){
    long m=Math.max(0,(System.currentTimeMillis()-t)/60000);
    return m<1?"just now":m<60?m+" min ago":m<1440?(m/60)+" h ago":(m/1440)+" d ago";
  }

  // ============================================================================================
  // Host (search + library)
  // ============================================================================================

  void loadApps(){
    bg(()->{
      ArrayList<Host.App> list=new ArrayList<>();HashSet<String> seen=new HashSet<>();Set<String> hidden=Folders.hidden(this);
      HashSet<String> installed=new HashSet<>(),launchable=new HashSet<>();
      for(ApplicationInfo info:getPackageManager().getInstalledApplications(0))installed.add(info.packageName);
      for(ResolveInfo info:getPackageManager().queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),0)){
        if(info.activityInfo!=null&&!info.activityInfo.packageName.equals(getPackageName()))launchable.add(info.activityInfo.packageName);
      }
      LauncherApps la=getSystemService(LauncherApps.class);
      for(LauncherActivityInfo i:la.getActivityList(null,android.os.Process.myUserHandle())){
        String pkg=i.getComponentName().getPackageName();
        if(pkg.equals(getPackageName())||OWN.containsKey(pkg)||!seen.add(pkg)||hidden.contains(pkg))continue;
        String own=Folders.name(this,pkg);
        // Samsung's Clock stays alongside Glint's until Glint's alarms have proven themselves on this phone.
        if(own==null&&pkg.equals("com.sec.android.app.clockpackage"))own="Samsung Clock";
        if(own==null&&pkg.equals("com.samsung.android.app.notes"))own="Samsung Notes";
        if(own==null&&pkg.equals("com.samsung.android.app.reminder"))own="Samsung Reminder";
        list.add(new Host.App(own!=null?own:i.getLabel().toString(),pkg));
      }
      HashMap<String,Integer> counts=new HashMap<>();for(Host.App a:list)counts.merge(a.name.toLowerCase(Locale.US),1,Integer::sum);
      HashMap<String,String> pinNames=new HashMap<>();for(HomePins.Pin p:new HomePins(this).read())pinNames.put(p.pkg,p.name);
      for(int k=0;k<list.size();k++){Host.App a=list.get(k);String name=pinNames.getOrDefault(a.pkg,a.name);boolean dup=counts.get(a.name.toLowerCase(Locale.US))>1;if(dup||!name.equals(a.name))list.set(k,new Host.App(name,a.pkg,dup?vendor(a.pkg):""));}
      // Glint's own apps take the plain names; another app with the same name gets its maker's: "Google Photos".
      HashSet<String> ownNames=new HashSet<>();for(String n:OWN_NAMES.values())ownNames.add(n.toLowerCase(Locale.US));ownNames.add("mail");
      for(int k=0;k<list.size();k++){Host.App a=list.get(k);if(Edition.PERSONAL&&ownNames.contains(a.name.toLowerCase(Locale.US))){String v=vendor(a.pkg);list.set(k,new Host.App(a.name.startsWith(v)?a.name:v+" "+a.name,a.pkg,""));}}
      list.add(new Host.App(homeAppName("@icloud",null),"@icloud"));
      for(String tool:OWN_NAMES.keySet())list.add(new Host.App(homeAppName(tool,null),tool));
      list.add(new Host.App("Sketchbook","@code"));list.add(new Host.App("News","@news"));list.add(new Host.App("Assistant","@assistant"));
      list.sort((a,b)->a.name.compareToIgnoreCase(b.name));
      AppCategories.refresh(this,list,null);   // warm the App Library's folders so its first opening doesn't reflow
      handler.post(()->{apps=list;if(homeInstalls!=null){homeInstalls.observe(installed,launchable);handler.removeCallbacks(revealInstalls);handler.post(revealInstalls);}if(search!=null&&search.isAttachedToWindow()&&!search.closing)search.render(search.field.getText().toString());if(library!=null&&library.isAttachedToWindow())library.fill(library.field.getText().toString());});
    });
  }
  static String vendor(String pkg){
    if(pkg.startsWith("com.google"))return "Google";if(pkg.startsWith("com.samsung")||pkg.startsWith("com.sec"))return "Samsung";
    String[] p=pkg.split("\\.");String v=p.length>1?p[1]:pkg;return v.isEmpty()?pkg:Character.toUpperCase(v.charAt(0))+v.substring(1);
  }
  @Override public List<Host.App> apps(){return apps;}
  ArrayList<String> dockCache;
  /** On Home, counting the phone's app whose icon opens Glint's (the Photos icon is Glint's Photos). */
  @Override public boolean pinned(String pkg){
    for(AppGrid g:grids)for(int i=0;i<g.items.size();i++)if(standsFor(g.items.get(i).pkg,pkg))return true;
    if(dockCache==null)dockCache=dockApps();for(String d:dockCache)if(standsFor(d,pkg))return true;return false;}
  static boolean standsFor(String onHome,String pkg){return onHome.equals(pkg)||Edition.PERSONAL&&(pkg.equals(OWN.get(onHome))||pkg.equals(SOFT.get(onHome))||(pkg.equals("@safari")&&BROWSERS.contains(onHome)));}
  @Override public void pin(String name,String pkg){
    if(placeOnHome(name,pkg)>=0)Toast.makeText(this,"Added "+name+" to Home",Toast.LENGTH_SHORT).show();
  }
  int placeOnHome(String name,String pkg){
    if(pinned(pkg))return -1;
    // Like iPhone: the first page with room, or a new page at the end.
    // An empty spot you left first; then the first page with room; then a new page.
    for(AppGrid g:grids)for(int i=0;i<g.items.size();i++)if(g.items.get(i).empty()){ArrayList<AppGrid.Item> items=new ArrayList<>(g.items);items.set(i,new AppGrid.Item(name,pkg));g.setItems(items);savePages();return grids.indexOf(g);}
    AppGrid into=null;for(AppGrid g:grids)if(g.items.size()<g.capacity()){into=g;break;}
    if(into==null){into=newGrid();if(editingHome)into.setEditing(true);grids.add(into);attachPages();}
    ArrayList<AppGrid.Item> items=new ArrayList<>(into.items);items.add(new AppGrid.Item(name,pkg));into.setItems(items);savePages();
    return grids.indexOf(into);
  }
  final Runnable revealInstalls=this::revealNewInstalls;
  void revealNewInstalls(){
    if(homeInstalls==null||!resumed||homeInstalls.pending().isEmpty())return;
    // The store/installer keeps focus. Reveal on Home once overlays, editing and gestures have finished.
    if(!hasWindowFocus()||!open.isEmpty()||editingHome||homeDrag.active()||pager.moving()||pitch<=0||launchFocus<.999f||revealFocus<.999f){
      handler.removeCallbacks(revealInstalls);handler.postDelayed(revealInstalls,400);return;
    }
    int page=-1;String last=null,lastName=null;Set<String> hidden=Folders.hidden(this);
    for(String pkg:homeInstalls.pending()){
      if(!hidden.contains(pkg)&&!pinned(pkg)&&!HomeInstalls.keptElsewhere(this,pkg)&&getPackageManager().getLaunchIntentForPackage(pkg)!=null){
        String name=Edition.label(getPackageManager(),pkg);int placed=placeOnHome(name,pkg);
        if(placed>=0){page=placed;last=pkg;lastName=name;}
      }
      homeInstalls.handled(pkg);
    }
    if(page<0)return;
    pager.go(page,true);String pkg=last,name=lastName;int at=page;
    handler.postDelayed(()->{
      if(!resumed||!open.isEmpty()||editingHome||pager.page!=at||at>=grids.size())return;
      for(AppGrid.Tile tile:grids.get(at).tiles)if(tile.item.pkg.equals(pkg)){
        if(StudioMotion.enabled(this)){Spring.on(tile.icon,Spring.SCALE).snapQuiet(.84f);Spring.to(tile.icon,Spring.SCALE,1,Spring.RELEASE);}
        root.announceForAccessibility(name+" added to Home, page "+(at+1));break;
      }
    },StudioMotion.enabled(this)?450:0);
  }
  @Override public Bitmap cachedIcon(String pkg,int px){return Squircle.cached(this,pkg,px);}
  /** The Clock icon shows the real time, like iPhone's: redraw live icons each minute. */
  void refreshLiveIcons(){
    for(AppGrid g:grids)for(AppGrid.Tile t:g.tiles)if(Squircle.live(t.item.pkg))t.icon.setImageBitmap(icon(t.item.pkg,g.iconPx));
    for(int i=0;i<dock.getChildCount();i++){View cell=dock.getChildAt(i);Object pkg=cell.getTag();if(pkg instanceof String&&Squircle.live((String)pkg))((ImageView)((ViewGroup)cell).getChildAt(0)).setImageBitmap(icon((String)pkg,Glint.dp(this,60)));}
  }
  @Override public void icon(String pkg,int px,Host.IconDone done){bg(()->{Bitmap b=Squircle.app(this,pkg,px);handler.post(()->done.done(b));});}
  @Override public List<CalendarFeed.Event> events(){return events;}
  @Override public int launches(String pkg){
    int n=usage.getInt(pkg,0);
    if(pkg.startsWith("@"))for(Map.Entry<String,String> e:OWN.entrySet())if(e.getValue().equals(pkg))n+=usage.getInt(e.getKey(),0);
    return n;}
  String label(String pkg){for(Host.App a:apps)if(a.pkg.equals(pkg))return a.name;String c=Squircle.custom(pkg);return c!=null?c:pkg.startsWith("@")?pkg:Edition.label(getPackageManager(),pkg);}

  // ============================================================================================
  // Gestures on Home: sideways anywhere turns pages (Today View before the first, App Library after the last),
  // pull down for search, pull down from the top-right for Control Center
  // ============================================================================================

  final class GestureStage extends FrameLayout {
    float downX,downY,pageDownRawX,startPos,minPageRawX,maxPageRawX;int mode;VelocityTracker vt;long lastScreenMoveAt;Overlay pulling;final int slop;float lastP;
    static final int PULL=1,PAGE=3;
    GestureStage(Context c){super(c);slop=ViewConfiguration.get(c).getScaledTouchSlop();setClipChildren(false);}
    boolean inStack(float x,float y){
      if(homePos<-0.5f||stackHome<0||!pageShown(stackHome))return false;
      int[] a=new int[2],b=new int[2];stack.getLocationOnScreen(a);getLocationOnScreen(b);
      float sx=x+b[0],sy=y+b[1];return sx>=a[0]&&sx<a[0]+stack.getWidth()&&sy>=a[1]&&sy<a[1]+stack.getHeight();
    }
    boolean claimed,stackVertical;
    Overlay exitPanel;
    boolean continuingExit;
    float exitDownX,exitDownY;

    /** Keep a new horizontal contact when its DOWN lands during the last overlay’s dismissal. */
    boolean catchPageAfterDismissal(MotionEvent e){
      int action=e.getActionMasked();
      if(action==MotionEvent.ACTION_DOWN){
        exitPanel=null;continuingExit=false;
        if(open.size()!=1)return false;
        Overlay panel=open.get(0);
        boolean libraryExit=panel instanceof LibraryPanel&&((LibraryPanel)panel).swipedOut;
        if(!panel.closing||!(libraryExit||panel instanceof SearchPanel))return false;
        exitPanel=panel;exitDownX=e.getRawX();exitDownY=e.getRawY();
        if(vt!=null)vt.recycle();vt=VelocityTracker.obtain();
      }
      if(exitPanel==null)return false;
      trackScreenMotion(e);
      float dx=e.getRawX()-exitDownX,dy=e.getRawY()-exitDownY;
      if(!continuingExit&&action==MotionEvent.ACTION_MOVE&&Math.abs(dx)>slop&&Math.abs(dx)>Math.abs(dy)*1.2f){
        continuingExit=true;paging=true;mode=PAGE;pageDownRawX=exitDownX;
        // Search can finish fading independently. Only the Library shares the horizontal page axis.
        pulling=exitPanel instanceof LibraryPanel&&exitPanel.isAttachedToWindow()?exitPanel:null;
        startPos=pager.position+(pulling==null?0:Glint.clamp(pulling.p,0,1));
        pager.spring.stop();
        if(pulling!=null){pulling.progress.stop();pulling.closing=false;}
      }
      if(continuingExit)page(e);
      if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){exitPanel=null;continuingExit=false;}
      return true;
    }
    float pinchSpan;
    boolean overviewPinch;
    PageOverview pinchOverview;
    @Override public boolean dispatchTouchEvent(MotionEvent e){
      int action=e.getActionMasked();
      if(action==MotionEvent.ACTION_DOWN){pinchSpan=0;overviewPinch=false;}
      if(overviewPinch){
        if(pinchOverview!=null){
          if(action==MotionEvent.ACTION_MOVE&&e.getPointerCount()==2){
            float span=(float)Math.hypot(e.getX(0)-e.getX(1),e.getY(0)-e.getY(1));
            pinchOverview.followPinch((pinchSpan-span)/Math.max(1,pinchSpan*.52f));
          }else if(action==MotionEvent.ACTION_POINTER_UP||action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL||e.getPointerCount()!=2){
            pinchOverview.releasePinch(action==MotionEvent.ACTION_CANCEL||e.getPointerCount()>2);pinchOverview=null;
          }
        }
        return true;
      }
      if(e.getPointerCount()==2&&!claimed&&!homeDrag.active()&&open.isEmpty()&&homePos>=0){
        float span=(float)Math.hypot(e.getX(0)-e.getX(1),e.getY(0)-e.getY(1));
        if(action==MotionEvent.ACTION_POINTER_DOWN){pinchSpan=span;holdArmed=false;handler.removeCallbacks(holdEmpty);}
        if(action==MotionEvent.ACTION_MOVE&&pinchSpan>slop*2&&pinchSpan-span>Glint.dp(getContext(),10)){
          MotionEvent cancel=MotionEvent.obtain(e);cancel.setAction(MotionEvent.ACTION_CANCEL);
          cancelling=true;try{super.dispatchTouchEvent(cancel);}finally{cancelling=false;cancel.recycle();}
          for(AppGrid grid:grids)for(AppGrid.Tile tile:grid.tiles)AppGrid.cancelPress(tile.icon);
          overviewPinch=true;pager.go(pager.page,false);
          pinchOverview=new PageOverview(HomeActivity.this);registerOverlay(pinchOverview);
          overlays.addView(pinchOverview,new FrameLayout.LayoutParams(-1,-1));
          pinchOverview.followPinch((pinchSpan-span)/Math.max(1,pinchSpan*.52f));return true;
        }
      }
      if(action==MotionEvent.ACTION_POINTER_UP||e.getPointerCount()>2)pinchSpan=0;
      int a=e.getActionMasked();
      glassTouch(e);
      emptyHold(e);
      if(a==MotionEvent.ACTION_DOWN){
        downX=e.getX();downY=e.getY();pageDownRawX=e.getRawX();mode=0;claimed=false;stackVertical=false;if(vt!=null)vt.recycle();vt=VelocityTracker.obtain();
        if(pager.span>1&&homePos>-0.5f&&!pager.moving()){int[] at=new int[2];pager.getLocationOnScreen(at);touchedPage=pager.pageAt(e.getRawX()-at[0]);}
        // Give the visible tile the down event. detect() takes over only after a sideways drag.
      }
      if(vt!=null)trackScreenMotion(e);
      if(claimed)return onTouchEvent(e);
      // iPhone's tap-the-top: tapping the status bar scrolls the Today View back to the top.
      int top=getRootWindowInsets()==null?0:getRootWindowInsets().getInsets(WindowInsets.Type.statusBars()).top;
      if(a==MotionEvent.ACTION_UP&&top>0&&downY<top&&e.getY()<top+Glint.dp(getContext(),8)&&Math.abs(e.getX()-downX)<Glint.dp(getContext(),10)&&homePos<-0.5f){scrollTop(todayView);Haptics.tick(this);}
      // Decide on paging, pull-down or Control Center before anything inside can take the drag.
      if(a==MotionEvent.ACTION_MOVE&&e.getPointerCount()==1&&mode==0&&detect(e)){
        // Cancel whatever inside had the touch. If nothing did, the cancel comes back to this view: ignore it.
        claimed=true;MotionEvent c=MotionEvent.obtain(e);c.setAction(MotionEvent.ACTION_CANCEL);cancelling=true;try{super.dispatchTouchEvent(c);}finally{cancelling=false;}c.recycle();return true;
      }
      return super.dispatchTouchEvent(e);
    }
    // The Library translates this stage under the finger. Track screen coordinates so
    // view motion cannot halve the drag distance or reverse the release velocity.
    void trackScreenMotion(MotionEvent event){
      int action=event.getActionMasked();
      if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
        if(action==MotionEvent.ACTION_CANCEL||event.getEventTime()-lastScreenMoveAt>120)vt.clear();
        return;
      }
      lastScreenMoveAt=event.getEventTime();
      if(action==MotionEvent.ACTION_DOWN)minPageRawX=maxPageRawX=event.getRawX();
      else if(action==MotionEvent.ACTION_MOVE){minPageRawX=Math.min(minPageRawX,event.getRawX());maxPageRawX=Math.max(maxPageRawX,event.getRawX());}
      MotionEvent screen=MotionEvent.obtain(event);
      screen.offsetLocation(event.getRawX()-event.getX(),event.getRawY()-event.getY());
      vt.addMovement(screen);screen.recycle();
    }
    static final int RETURN_HOME=4;
    boolean cancelling;
    boolean draggingIcon(){return homeDrag!=null&&homeDrag.active();}
    boolean detect(MotionEvent e){
      if(tabletop()){
        // Pages wait until the phone opens flat, but Control Center still pulls down from the top right.
        float tx=e.getX()-downX,ty=e.getY()-downY;
        int inset=getRootWindowInsets()==null?0:getRootWindowInsets().getInsets(WindowInsets.Type.statusBars()).top;
        if(open.isEmpty()&&ty>slop&&Math.abs(ty)>Math.abs(tx)*1.3f&&downY<inset+Glint.dp(getContext(),110)&&downX>getWidth()*0.55f){mode=PULL;begin(new ControlsPanel(HomeActivity.this));downY=e.getY();return true;}
        return false;
      }
      if(!open.isEmpty()||draggingIcon()||stackResize!=null&&stackResize.active&&stackResize.tracking||(homePos<-.5f&&todayView.editingWidgets))return false;
      float dx=e.getX()-downX,dy=e.getY()-downY;
      if(stackVertical)return false;
      boolean onWidget=inStack(downX,downY)||over(dots,e.getRawX()-dx,e.getRawY()-dy);
      if(onWidget&&Math.abs(dy)>slop&&Math.abs(dy)>Math.abs(dx)*1.15f){
        stackVertical=true;
        return false;
      }
      if(Math.abs(dx)>slop&&Math.abs(dx)>Math.abs(dy)*1.2f){
        mode=PAGE;startPos=homePos;pageDownRawX=e.getRawX();pager.spring.stop();paging=true;return true;
      }
      if(homePos<-0.5f||editingHome)return false;   // the Today View scrolls itself; no search while editing
      // An upward stroke on a secondary Home page returns as soon as intent is clear.
      if(homePos>.5f&&dy<-Math.max(2*slop,Glint.dp(getContext(),24))&&-dy>Math.abs(dx)*1.5f){
        mode=RETURN_HOME;goHome(true);return true;
      }
      // Top-right corner pulls down Control Center, like iPhone; anywhere else, Search (the stack scrolls its widgets).
      int topInset=getRootWindowInsets()==null?0:getRootWindowInsets().getInsets(WindowInsets.Type.statusBars()).top;
      if(dy>slop&&Math.abs(dy)>Math.abs(dx)*1.3f&&downY<topInset+Glint.dp(getContext(),110)&&downX>getWidth()*0.55f){mode=PULL;begin(new ControlsPanel(HomeActivity.this));downY=e.getY();return true;}
      if(dy>slop&&Math.abs(dy)>Math.abs(dx)*1.3f&&!inStack(downX,downY)){mode=PULL;begin(new SearchPanel(getContext(),HomeActivity.this));downY=e.getY();return true;}
      return false;
    }
    @Override public boolean onInterceptTouchEvent(MotionEvent e){return false;}
    void begin(Overlay o){pulling=o;registerOverlay(o);overlays.addView(o,new FrameLayout.LayoutParams(-1,-1));o.progress.snapQuiet(0);lastP=0;if(o instanceof SearchPanel)search=(SearchPanel)o;else if(o instanceof LibraryPanel)library=(LibraryPanel)o;}
    @Override public boolean onTouchEvent(MotionEvent e){
      if(cancelling)return true;
      if(mode==RETURN_HOME)return true;
      if(mode==PAGE)return page(e);
      if(pulling==null)return true;
      boolean searchPull=pulling instanceof SearchPanel;
      float dist=Glint.dp(getContext(),searchPull?208:190);
      float p=(e.getY()-downY)/dist;
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_MOVE:{
          float q=searchPull&&p<=1?SearchPanel.pullProgress(p):Math.max(0,p);if(q>1)q=1+(q-1)*0.15f;pulling.progress.snapQuiet(q);
          if((lastP<0.4f)!=(p<0.4f))Haptics.tick(this);lastP=p;return true;
        }
        case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:{
          vt.computeCurrentVelocity(1000);float v=vt.getYVelocity();
          Overlay o=pulling;pulling=null;
          boolean commit=e.getActionMasked()==MotionEvent.ACTION_UP&&(p>0.4f||(v>900&&(!searchPull||p>0.18f)));
          if(commit){o.closing=false;if(searchPull){
              o.progress.tune(Spring.PAGE_SETTLE).fling(1,Glint.clamp(v/dist,0,8*Math.max(0,1-o.p)),null);
              ((SearchPanel)o).focusField();
            }else o.progress.tune(Spring.STANDARD).fling(1,v/dist,null);}
          else{o.closing=false;o.close();}
          return true;
        }
      }
      return true;
    }
    /** Sideways: pages follow the finger 1:1; past the last page the App Library slides in as if it were a page. */
    boolean page(MotionEvent e){
      // Pages follow the finger: a page step per page (half the window in a spread), a whole window toward Today.
      float w=pager.width();int last=pager.lastRest();float min=editingHome?0:-1;
      float raw=pager.positionFor(pager.shift(startPos)+(pageDownRawX-e.getRawX()));
      // The Library slides a whole window, so past the last page the finger is measured in windows, not page steps
      // (in a spread a step is half the window, and the Library would otherwise run at twice the finger's speed).
      float lib=(pager.shift(startPos)+(pageDownRawX-e.getRawX())-pager.shift(last))/Math.max(1,getWidth());
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_MOVE:{
          if(raw>last&&!editingHome){
            if(!(pulling instanceof LibraryPanel)||!pulling.isAttachedToWindow()){
              requestUnbufferedDispatch(e);
              begin(new LibraryPanel(getContext(),HomeActivity.this));
            }
            float q=lib;if(q>1)q=1+LibraryPanel.rubber(q-1);
            ((LibraryPanel)pulling).dragTo(q);
            lastP=q;
            if(pager.position!=last)pager.drag(last,min,last);
          }else{
            if(pulling!=null){
              Overlay previous=pulling;pulling=null;
              previous.close();previous.progress.snap(0);
            }
            pager.drag(raw,min,last);
          }
          return true;
        }
        case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:{
          vt.computeCurrentVelocity(1000);float v=-vt.getXVelocity()/(homePos<0?Math.max(1,getWidth()):w);   // pages per second, positive toward later pages
          float travel=pageDownRawX-e.getRawX();
          float reversal=travel<0?maxPageRawX-e.getRawX():e.getRawX()-minPageRawX;
          if(v*travel<0&&reversal<Math.max(slop*2,Glint.dp(getContext(),18)))v=0;
          paging=false;mode=0;claimed=false;
          if(pulling!=null){
            Overlay o=pulling;pulling=null;
            if(o instanceof LibraryPanel)((LibraryPanel)o).finishDragFrame();
            float q=lib,vl=v*w/Math.max(1,getWidth());   // the Library's own units: windows, windows per second
            boolean commit=e.getActionMasked()==MotionEvent.ACTION_UP&&q>0.02f&&(q>0.4f||v*w>900);
            if(commit){o.closing=false;o.progress.tune(Spring.PAGE_SETTLE).fling(1,Glint.clamp(vl,-2,12*Math.max(0,1-o.p)),null);pager.settle(last,0);}
            else{o.closing=false;o.close();pager.settle(last,v);}
            return true;
          }
          // Decide in screens (a spread is one screen of two pages), then turn that back into a page index.
          int span=pager.span;
          float projected=(homePos<0?homePos:homePos/span)+(homePos<0?v:v/span)*0.22f;
          int from=startPos<0?Math.round(startPos):Math.round(Math.min(last,startPos)/span);int target=Math.round(projected);
          target=Math.max(from-1,Math.min(from+1,target));
          if(e.getActionMasked()==MotionEvent.ACTION_CANCEL)target=homePos<0?Math.round(homePos):Math.round(homePos/span);
          target=target<0?(min<0?-1:0):Math.min(last,target*span);
          if(target<0)pager.settleTo(-1,v,null);else pager.settle(target,v);
          return true;
        }
      }
      return true;
    }
  }
  // ---- Liquid Glass under the finger (iOS 26): it lights where you touch, swells a little, leans toward your drag,
  // and springs back with a small wobble when you let go. Dock, Search pill and the Smart Stack's card. ----
  View glassHeld;float glassDownX,glassDownY;
  View glassAt(float rx,float ry){
    if(open.isEmpty()&&!editingHome&&homePos>-0.5f){
      View card=stack.page>=0&&stack.page<stack.pages.size()?stack.pages.get(stack.page):null;
      for(View v:new View[]{dock,searchPill,card}){
        if(v==null||!v.isShown()||!(v.getBackground() instanceof LiquidGlass.Surface))continue;
        int[] at=new int[2];v.getLocationOnScreen(at);
        if(rx>=at[0]&&rx<at[0]+v.getWidth()&&ry>=at[1]&&ry<at[1]+v.getHeight())return v;
      }
    }
    return null;
  }
  void glassTouch(MotionEvent e){
    if(!StudioMotion.enabled(this))return;
    int a=e.getActionMasked();float rx=e.getRawX(),ry=e.getRawY();
    if(a==MotionEvent.ACTION_DOWN){
      glassRelease();
      View v=glassAt(rx,ry);if(v==null)return;
      glassHeld=v;glassDownX=rx;glassDownY=ry;
      hot(v,rx,ry);v.setPressed(true);
      if(stack.pages.contains(v))Spring.on(v,Spring.SCALE).snapQuiet(1);
      else Spring.on(v,Spring.SCALE).tune(new float[]{0.3f,0.8f}).to(v==dock?1.015f:1.04f);
    }else if(glassHeld!=null&&a==MotionEvent.ACTION_MOVE){
      View v=glassHeld;hot(v,rx,ry);
      // Lean toward the finger with growing resistance (never more than a few points), like a drop of glass.
      float dx=rx-glassDownX,lim=Glint.dp(this,v==dock?5:8);
      float lean=lim*(1-1/(Math.abs(dx)/Glint.dp(this,90)+1))*Math.signum(dx);
      if(!stack.pages.contains(v))Spring.on(v,Spring.X).snapQuiet(restingGlassX(v)+lean);
      // A sideways drag (Home turning pages) lets the glass go.
      if(paging)glassRelease();
    }else if(a==MotionEvent.ACTION_UP||a==MotionEvent.ACTION_CANCEL)glassRelease();
  }
  void hot(View v,float rx,float ry){int[] at=new int[2];v.getLocationOnScreen(at);float sx=Math.max(0.01f,v.getScaleX());v.drawableHotspotChanged((rx-at[0])/sx,(ry-at[1])/sx);}
  void glassRelease(){
    View v=glassHeld;glassHeld=null;if(v==null)return;
    // After the view has seen the lift: clearing "pressed" first would cancel its tap (the Search pill wouldn't open).
    handler.post(()->v.setPressed(false));
    if(stack.pages.contains(v))Spring.on(v,Spring.SCALE).snapQuiet(1);
    else Spring.on(v,Spring.SCALE).tune(new float[]{0.42f,0.52f}).to(1);
    float restX=restingGlassX(v);
    if(v.getTranslationX()!=restX)Spring.on(v,Spring.X).tune(new float[]{0.42f,0.5f}).to(restX);
  }

  // ---- Hold any empty spot on Home to start editing, like iPhone ----
  float holdX,holdY;boolean holdArmed;
  final Runnable holdEmpty=()->{if(!holdArmed||editingHome||!open.isEmpty())return;holdArmed=false;Haptics.pick(pager);setEditing(true);};
  void emptyHold(MotionEvent e){
    int a=e.getActionMasked();
    if(a==MotionEvent.ACTION_DOWN){
      holdArmed=false;handler.removeCallbacks(holdEmpty);
      if(editingHome||!open.isEmpty()||homePos<-0.5f||pager.moving())return;
      float rx=e.getRawX(),ry=e.getRawY();
      for(View v:new View[]{stack,dots,dock,searchPill,island,editBar})if(over(v,rx,ry))return;
      AppGrid g=currentGrid();if(g!=null){int[] at=new int[2];g.getLocationOnScreen(at);if(g.tileAt(rx-at[0],ry-at[1])!=null)return;}
      holdArmed=true;holdX=rx;holdY=ry;
      handler.postDelayed(holdEmpty,ViewConfiguration.getLongPressTimeout()+80);
    }else if(holdArmed&&a==MotionEvent.ACTION_MOVE){
      if(Math.hypot(e.getRawX()-holdX,e.getRawY()-holdY)>ViewConfiguration.get(this).getScaledTouchSlop()){holdArmed=false;handler.removeCallbacks(holdEmpty);}
    }else if(a==MotionEvent.ACTION_UP&&holdArmed){
      holdArmed=false;handler.removeCallbacks(holdEmpty);
      // Double-tap an empty spot to lock the phone (Settings → Double-tap to lock).
      long t=e.getEventTime();
      if(t-lastEmptyTap<320&&Math.hypot(e.getRawX()-lastEmptyX,e.getRawY()-lastEmptyY)<Glint.dp(this,48)&&getSharedPreferences("appearance",0).getBoolean("double_tap_lock",true)){
        lastEmptyTap=0;EdgeService es=EdgeService.instance();
        if(es!=null){Haptics.tick(pager);es.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN);}
        else Toast.makeText(this,"Turn on Glint Edge in Accessibility to double-tap to lock",Toast.LENGTH_SHORT).show();
      }else{lastEmptyTap=t;lastEmptyX=e.getRawX();lastEmptyY=e.getRawY();}
    }else if(a==MotionEvent.ACTION_UP||a==MotionEvent.ACTION_CANCEL||a==MotionEvent.ACTION_POINTER_DOWN){holdArmed=false;handler.removeCallbacks(holdEmpty);}
  }
  long lastEmptyTap;float lastEmptyX,lastEmptyY;
  boolean over(View v,float rx,float ry){if(v==null||!v.isShown())return false;int[] at=new int[2];v.getLocationOnScreen(at);return rx>=at[0]&&rx<at[0]+v.getWidth()&&ry>=at[1]&&ry<at[1]+v.getHeight();}

  /** Scrolls the first scrolling view inside back to the top. */
  static void scrollTop(View v){
    if(v instanceof ScrollView){((ScrollView)v).smoothScrollTo(0,0);return;}
    if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++)scrollTop(g.getChildAt(i));}
  }

  /** Page indicator that tracks a position continuously; vertical for the Smart Stack, like iPhone's. */
  /** A TextView whose text and icons fade without fading its background. */
  static final class FadeLabel extends TextView {
    float fade=1;FadeLabel(Context c){super(c);}
    // TextView's pre-draw alignment scrolls its stale narrow text layout during a morph.
    // This display-only label paints its own complete contents, so it must never scroll.
    @Override public void scrollTo(int x,int y){super.scrollTo(0,0);}
    void fade(float f){f=Math.max(0,Math.min(1,f));if(f!=fade){fade=f;invalidate();}}
    @Override protected void onDraw(Canvas c){
      if(fade<=0.001f)return;
      // Bounds change without relayout during the morph. TextView's last narrow layout can
      // contain only "S"; draw the complete label centred in the current glass instead.
      int sc=c.saveLayerAlpha(0,0,getWidth(),getHeight(),Math.round(255*fade));
      Paint p=getPaint();p.setColor(getCurrentTextColor());String text=getText().toString();
      Drawable glyph=getCompoundDrawables()[0];float gw=glyph==null?0:glyph.getBounds().width();
      float gap=glyph==null?0:getCompoundDrawablePadding(),x=(getWidth()-gw-gap-p.measureText(text))/2f;
      if(glyph!=null){c.save();c.translate(x,(getHeight()-glyph.getBounds().height())/2f);glyph.draw(c);c.restore();}
      Paint.FontMetrics fm=p.getFontMetrics();c.drawText(text,x+gw+gap,(getHeight()-fm.ascent-fm.descent)/2f,p);
      c.restoreToCount(sc);
    }
  }
  /** The dots keep their resting geometry. Their full-height touch target includes the gutter. */
  final class StackDots extends Dots {
    int originalPage,selectedDot;
    boolean tracking;
    StackDots(Context c){
      super(c,0);vertical=true;setFocusable(true);setClickable(true);
      setContentDescription("Widget pages");setTooltipText("Drag up or down to change widget");
    }
    @Override protected void onDraw(Canvas c){
      if(count<2)return;
      float mid=(getPaddingLeft()+getWidth()-getPaddingRight())/2f;
      float step=dotStep(),radius=Glint.dp(getContext(),7),half=(count-1)*step/2;
      float first=getHeight()/2f-half;
      p.setColor(0x60000000);
      c.drawRoundRect(mid-radius,first-radius,mid+radius,first+2*half+radius,radius,radius,p);
      for(int i=0;i<count;i++){
        float y=first+i*step,r=Glint.dp(getContext(),1.6f);
        p.setColor(0x80FFFFFF);c.drawCircle(mid,y,r,p);
      }
      float y=first+pos*step,r=Glint.dp(getContext(),2),h=step*.48f;
      p.setColor(0xE6FFFFFF);c.drawRoundRect(mid-r,y-h,mid+r,y+h,r,r,p);
    }
    float dotStep(){return Math.min(Glint.dp(getContext(),10),(getHeight()-Glint.dp(getContext(),16))/(float)Math.max(1,count-1));}
    @Override public boolean onTouchEvent(MotionEvent event){
      if(count<2)return false;
      int action=event.getActionMasked();
      if(action==MotionEvent.ACTION_DOWN){
        tracking=true;stack.touching=true;originalPage=stack.page;selectedDot=originalPage;
        setPressed(true);getParent().requestDisallowInterceptTouchEvent(true);
      }
      if(!tracking)return false;
      if(action==MotionEvent.ACTION_DOWN||action==MotionEvent.ACTION_MOVE||action==MotionEvent.ACTION_UP){
        float position=(event.getY()-getHeight()/2f)/dotStep()+(count-1)/2f;
        int next=Math.max(0,Math.min(count-1,Math.round(position)));
        if(next!=selectedDot&&(action==MotionEvent.ACTION_DOWN||Math.abs(position-selectedDot)>.56f)){
          selectedDot=next;stack.go(next,true);
        }
      }
      if(action==MotionEvent.ACTION_CANCEL)stack.go(originalPage,false);
      if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
        tracking=false;stack.touching=false;stack.lastTouch=android.os.SystemClock.uptimeMillis();setPressed(false);
      }
      return true;
    }
    @Override public boolean performClick(){
      super.performClick();
      if(count<2)return false;
      stack.go((stack.page+1)%count,true);return true;
    }
    @Override public void onInitializeAccessibilityNodeInfo(android.view.accessibility.AccessibilityNodeInfo info){
      super.onInitializeAccessibilityNodeInfo(info);
      info.setContentDescription("Widget "+(stack.page+1)+" of "+count);
      info.setScrollable(count>1);
      if(stack.page+1<count)info.addAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
      if(stack.page>0)info.addAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
    }
    @Override public boolean performAccessibilityAction(int action,Bundle args){
      if(action==android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD&&stack.page+1<count){stack.go(stack.page+1,true);return true;}
      if(action==android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD&&stack.page>0){stack.go(stack.page-1,true);return true;}
      return super.performAccessibilityAction(action,args);
    }
  }

  static class Dots extends View {
    final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);int count;float pos;boolean vertical;
    Dots(Context c,int n){super(c);count=n;}
    void position(float x){if(x==pos)return;pos=x;invalidate();}
    @Override protected void onDraw(Canvas c){
      if(count<2)return;
      float d=Glint.dp(getContext(),vertical?5:7),gap=Glint.dp(getContext(),vertical?5:9);
      float total=count*d+gap*(count-1);
      float along=vertical?getHeight():getWidth(),across=vertical?getWidth():getHeight();
      float start=(along-total)/2f,mid=vertical?(getPaddingLeft()+across-getPaddingRight())/2f:across/2f;
      for(int i=0;i<count;i++){
        float k=Math.max(0,1-Math.abs(pos-i));
        p.setColor(Color.argb(Math.round(255*(0.3f+0.62f*k)),255,255,255));
        float at=start+i*(d+gap)+d/2f;
        if(vertical)c.drawCircle(mid,at,d/2f,p);else c.drawCircle(at,mid,d/2f,p);
      }
    }
  }

  /** Every launchable app in the current icon style, on one contact sheet (Android/data/…/files/icons/sheet.png). */
  void iconSheet(){
    try{
      List<Host.App> list=new ArrayList<>(apps);int px=Glint.dp(this,60)/2*2,cols=10,cell=px+Glint.dp(this,26),rows=(list.size()+cols-1)/cols;
      Bitmap sheet=Bitmap.createBitmap(cols*cell,rows*cell,Bitmap.Config.ARGB_8888);Canvas c=new Canvas(sheet);c.drawColor(0xFF07070A);
      Paint t=new Paint(Paint.ANTI_ALIAS_FLAG);t.setColor(0xCCFFFFFF);t.setTextSize(Glint.dp(this,8.5f));t.setTypeface(Glint.inter(this));t.setTextAlign(Paint.Align.CENTER);
      for(int i=0;i<list.size();i++){Host.App a=list.get(i);Bitmap b=Squircle.app(this,a.pkg,px);float x=(i%cols)*cell+(cell-px)/2f,y=(i/cols)*cell+Glint.dp(this,4);c.drawBitmap(b,x,y,null);
        String n=a.name.length()>13?a.name.substring(0,12)+"…":a.name;c.drawText(n,(i%cols)*cell+cell/2f,y+px+Glint.dp(this,12),t);}
      java.io.File dir=new java.io.File(getExternalFilesDir(null),"icons");dir.mkdirs();
      try(java.io.FileOutputStream out=new java.io.FileOutputStream(new java.io.File(dir,"sheet.png"))){sheet.compress(Bitmap.CompressFormat.PNG,100,out);}
      sheet.recycle();android.util.Log.i("GlintIcons","sheet of "+list.size()+" apps written");
    }catch(Exception e){android.util.Log.w("GlintIcons","sheet failed",e);}
  }

  void exportIcons(){
    try{
      java.io.File dir=new java.io.File(getExternalFilesDir(null),"icons");dir.mkdirs();
      for(String name:new String[]{"Photos","Camera","Messages","Phone","Mail","Files","Notes","Calendar","Browser","News","Code","Assistant"}){
        Bitmap b=Squircle.render(StudioIcons.make(this,name),240,true);
        try(java.io.FileOutputStream out=new java.io.FileOutputStream(new java.io.File(dir,name+".png"))){b.compress(Bitmap.CompressFormat.PNG,100,out);}
      }
    }catch(Exception ignored){}
  }
}
