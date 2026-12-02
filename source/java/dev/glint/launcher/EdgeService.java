package dev.glint.launcher;

import android.accessibilityservice.AccessibilityService;
import android.app.Application;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.*;
import android.content.pm.ApplicationInfo;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.hardware.camera2.CameraManager;
import android.hardware.display.DisplayManager;
import android.media.AudioManager;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.os.*;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.util.Log;
import android.view.*;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.util.*;

/**
 * Glint Edge: an iPhone-style island around the punch-hole camera in every app, and a glow that runs around the
 * screen edge when a notification arrives.
 *
 * What it reads, and only on demand: the list of windows on screen (type, bounds, owning package) to know when to
 * hide (Glint Home, full screen, the shade, the keyguard), the positions of status-bar items beside the camera so the
 * pill never covers them, and — only when you tap the idle island — the scroll actions of the current app's list.
 * It never reads text, keeps nothing, and sends nothing anywhere. Live content (notifications, music, calls, timers)
 * comes from {@link LiveHub}, which mirrors Glint's existing notification access in memory.
 *
 * Work happens on events only: window changes, LiveHub changes, screen/power broadcasts, audio-mode and camera
 * callbacks. Idle costs nothing: no timers, no redraws.
 */
public class EdgeService extends AccessibilityService implements LiveHub.Listener, EdgeIsland.Host {
  static final String TAG="GlintEdge",PREFS="edge";
  private static volatile EdgeService live;

  // ---------------- Public API (for Home's settings, shortcuts and tests) ----------------

  /** The running, connected service, or null when it isn't enabled. */
  static EdgeService instance(){return live;}
  /** Whether the owner has switched the service on in Accessibility settings. */
  static boolean enabled(Context c){
    String s=Settings.Secure.getString(c.getContentResolver(),Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
    if(s==null)return false;ComponentName me=new ComponentName(c,EdgeService.class);
    for(String part:s.split(":")){ComponentName cn=ComponentName.unflattenFromString(part);if(me.equals(cn))return true;}
    return false;
  }
  static Intent settingsIntent(){return new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);}
  static SharedPreferences prefs(Context c){return c.getSharedPreferences(PREFS,0);}
  static boolean islandOn(Context c){return prefs(c).getBoolean("island",true);}
  static boolean glowOn(Context c){return prefs(c).getBoolean("glow",true);}
  static boolean idlePill(Context c){return prefs(c).getBoolean("idle_pill",false);}
  static void setIsland(Context c,boolean on){prefs(c).edit().putBoolean("island",on).apply();}
  static void setGlow(Context c,boolean on){prefs(c).edit().putBoolean("glow",on).apply();}
  static void setIdlePill(Context c,boolean on){prefs(c).edit().putBoolean("idle_pill",on).apply();}
  static void setHideWhileRecording(Context c,boolean on){prefs(c).edit().putBoolean("hide_recording",on).apply();}
  /** Lens calibration: Samsung reports a strip, not the lens; nudge the island ±16 dp (stored in px). */
  static void setCalibration(Context c,int dyPx){prefs(c).edit().putInt("island_dy",dyPx).apply();}

  /** Re-read everything now. */
  void refresh(){h.post(this::evaluate);}
  /** Play the edge glow once now (a settings preview); still honours Power Saver and Reduced Motion. */
  void previewGlow(){h.post(()->{if(!pm.isPowerSaveMode()&&pm.isInteractive()){lastGlow=SystemClock.uptimeMillis();play(0xFFFFB35C,true,true);}});}
  /** Expand the island: music controls if something is playing, otherwise the newest notification. */
  void expand(){h.post(()->{
    long now=SystemClock.uptimeMillis();LiveHub.Media m=hub.media();
    if(m!=null)mediaExpandedUntil=now+8000;
    else{LiveHub.Note n=hub.latest();if(n!=null&&!n.pkg.equals(getPackageName())){noteShown=n;noteContent=null;noteUntil=now+3500;}}
    evaluate();
  });}
  /** iPhone's tap-the-status-bar: scroll the foreground app's main list back to the top. */
  void scrollToTop(){h.post(()->{int token=++scrollToken;scrollStep(token,0);});}

  // ---------------- State ----------------

  final Handler h=new Handler(Looper.getMainLooper());
  Context ui;WindowManager wm;float density;
  EdgeIsland island;WindowManager.LayoutParams islandLp;boolean islandAttached,islandVisible;final Rect pendingBounds=new Rect();boolean pendingExpanded;
  View probe;boolean probeAttached,probeLive,probeVisible=true;int probeY=-1;
  EdgeGlow glow;
  LiveHub hub;SharedPreferences prefs;PowerManager pm;KeyguardManager km;AudioManager audio;CameraManager cameras;NotificationManager nm;
  boolean connected,receiverOn,recordingOn;

  int screenW,screenH,statusBarH;Rect hole;final float[] radii=new float[4];float camX,camY;boolean landscape;float calibration;
  boolean interactive=true,keyguard,homeResumed,homeKnown,shadeOpen,a11yHidden,statusBarEverSeen,recording;String foreground;long a11yHiddenSince;
  final HashSet<String> busyCameras=new HashSet<>();
  float freeL=-1,freeR=-1;long spanAt;boolean spanDirty=true;AccessibilityWindowInfo barWindow;

  LiveHub.Note noteShown;EdgeIsland.Content noteContent;
  long noteUntil,chargeUntil,mediaExpandedUntil,actExpandedUntil,callExpandedUntil,lastPlayingAt,lastGlow,handledArrival,callSince;
  boolean wasPlaying;String actExpandedKey,callCollapsedKey;
  int scrollToken;
  final HashMap<String,Integer> glowColors=new HashMap<>();
  final WeakHashMap<Bitmap,Integer> artColors=new WeakHashMap<>();
  final WeakHashMap<Icon,Object> iconCache=new WeakHashMap<>();
  final HashMap<String,Boolean> games=new HashMap<>();

  final Runnable evaluateTask=this::evaluate;

  // ---------------- Lifecycle ----------------

  @Override protected void onServiceConnected(){
    try{
      live=this;connected=true;
      density=getResources().getDisplayMetrics().density;
      hub=LiveHub.get(this);prefs=getSharedPreferences(PREFS,0);
      pm=getSystemService(PowerManager.class);km=getSystemService(KeyguardManager.class);audio=getSystemService(AudioManager.class);
      cameras=getSystemService(CameraManager.class);nm=getSystemService(NotificationManager.class);
      ui();
      hub.add(this);hub.ensureBound();
      IntentFilter f=new IntentFilter();
      f.addAction(Intent.ACTION_POWER_CONNECTED);f.addAction(Intent.ACTION_POWER_DISCONNECTED);
      f.addAction(Intent.ACTION_SCREEN_ON);f.addAction(Intent.ACTION_SCREEN_OFF);f.addAction(Intent.ACTION_USER_PRESENT);
      f.addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED);
      if(Build.VERSION.SDK_INT>=33)registerReceiver(receiver,f,Context.RECEIVER_NOT_EXPORTED);else registerReceiver(receiver,f);
      receiverOn=true;
      try{audio.addOnModeChangedListener(getMainExecutor(),modeListener);}catch(Throwable t){Log.w(TAG,"audio mode",t);}
      try{cameras.registerAvailabilityCallback(cameraCallback,h);}catch(Throwable t){Log.w(TAG,"camera",t);}
      if(Build.VERSION.SDK_INT>=35)try{recording=wm.addScreenRecordingCallback(getMainExecutor(),recordingCallback)==WindowManager.SCREEN_RECORDING_STATE_VISIBLE;recordingOn=true;}catch(Throwable noPermission){recordingOn=false;}
      getApplication().registerActivityLifecycleCallbacks(lifecycle);
      prefs.registerOnSharedPreferenceChangeListener(prefsChanged);
      readGeometry();
      evaluate();
    }catch(Throwable t){Log.w(TAG,"connect",t);}
  }

  @Override public boolean onUnbind(Intent intent){teardown();return super.onUnbind(intent);}
  @Override public void onDestroy(){teardown();super.onDestroy();}
  @Override public void onInterrupt(){scrollToken++;}

  @Override public void onConfigurationChanged(Configuration c){
    super.onConfigurationChanged(c);
    try{removeGlow();readGeometry();spanDirty=true;evaluate();}catch(Throwable t){Log.w(TAG,"config",t);}
  }

  @Override public void onAccessibilityEvent(AccessibilityEvent e){
    try{
      if(e==null||!connected)return;
      // Content changes are only for the Claude/ChatGPT mirror (opt-in); they never wake the island's layout work.
      if(e.getEventType()==AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED){AppMirror.onEvent(this,e);return;}
      AppMirror.onEvent(this,e);
      if(e.getEventType()==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED){scrollToken++;spanDirty=true;}   // a new screen cancels a scroll in flight
      schedule();
    }catch(Throwable ignored){}
  }

  void teardown(){
    connected=false;if(live==this)live=null;
    h.removeCallbacksAndMessages(null);scrollToken++;
    removeGlow();detachIsland();detachStrip();
    if(probe!=null&&probeAttached)remove(probe);probeAttached=false;probe=null;
    if(receiverOn)try{unregisterReceiver(receiver);}catch(Throwable ignored){}receiverOn=false;
    try{if(audio!=null)audio.removeOnModeChangedListener(modeListener);}catch(Throwable ignored){}
    try{if(cameras!=null)cameras.unregisterAvailabilityCallback(cameraCallback);}catch(Throwable ignored){}
    if(recordingOn&&Build.VERSION.SDK_INT>=35)try{wm.removeScreenRecordingCallback(recordingCallback);}catch(Throwable ignored){}recordingOn=false;
    try{getApplication().unregisterActivityLifecycleCallbacks(lifecycle);}catch(Throwable ignored){}
    try{if(prefs!=null)prefs.unregisterOnSharedPreferenceChangeListener(prefsChanged);}catch(Throwable ignored){}
    try{if(hub!=null)hub.remove(this);}catch(Throwable ignored){}
  }

  // ---------------- Signals ----------------

  final BroadcastReceiver receiver=new BroadcastReceiver(){
    @Override public void onReceive(Context c,Intent i){
      try{
        String a=String.valueOf(i.getAction());
        if(Intent.ACTION_POWER_CONNECTED.equals(a)){chargeUntil=SystemClock.uptimeMillis()+2600;evaluate();}
        else if(Intent.ACTION_POWER_DISCONNECTED.equals(a)){chargeUntil=0;evaluate();}
        else if(Intent.ACTION_SCREEN_OFF.equals(a)){
          // Nothing personal may be waiting on the island when the screen comes back on the lock screen.
          interactive=false;noteShown=null;noteContent=null;noteUntil=0;mediaExpandedUntil=actExpandedUntil=callExpandedUntil=0;scrollToken++;
          removeGlow();setIslandVisible(false);
        }else evaluate();
      }catch(Throwable t){Log.w(TAG,"broadcast",t);}
    }
  };

  final AudioManager.OnModeChangedListener modeListener=mode->{
    try{
      boolean call=mode==AudioManager.MODE_IN_CALL||mode==AudioManager.MODE_IN_COMMUNICATION;
      if(call&&callSince==0)callSince=System.currentTimeMillis();else if(!call&&mode!=AudioManager.MODE_RINGTONE)callSince=0;
      schedule();
    }catch(Throwable ignored){}
  };

  final CameraManager.AvailabilityCallback cameraCallback=new CameraManager.AvailabilityCallback(){
    @Override public void onCameraUnavailable(String id){busyCameras.add(id);schedule();}
    @Override public void onCameraAvailable(String id){busyCameras.remove(id);schedule();}
  };

  final java.util.function.Consumer<Integer> recordingCallback=state->{recording=state!=null&&state==WindowManager.SCREEN_RECORDING_STATE_VISIBLE;schedule();};

  final SharedPreferences.OnSharedPreferenceChangeListener prefsChanged=(p,k)->schedule();

  final Application.ActivityLifecycleCallbacks lifecycle=new Application.ActivityLifecycleCallbacks(){
    boolean home(android.app.Activity a){return a!=null&&a.getClass().getName().endsWith(".HomeActivity");}
    @Override public void onActivityResumed(android.app.Activity a){if(home(a)){homeResumed=true;homeKnown=true;schedule();}}
    @Override public void onActivityPaused(android.app.Activity a){if(home(a)){homeResumed=false;homeKnown=true;schedule();}}
    @Override public void onActivityDestroyed(android.app.Activity a){if(home(a)){homeResumed=false;schedule();}}
    @Override public void onActivityCreated(android.app.Activity a,Bundle b){}
    @Override public void onActivityStarted(android.app.Activity a){}
    @Override public void onActivityStopped(android.app.Activity a){}
    @Override public void onActivitySaveInstanceState(android.app.Activity a,Bundle b){}
  };

  @Override public void onLive(int what){
    try{
      if(!connected)return;
      if((what&(LiveHub.NOTES|LiveHub.ACTIVITIES))!=0){
        // A new status-bar icon may have appeared; read the free span now and again once it has settled in.
        spanDirty=true;h.postDelayed(()->{spanDirty=true;schedule();},700);
      }
      if((what&LiveHub.NOTES)!=0&&hub.freshArrival(2500)&&hub.lastArrival!=handledArrival){
        handledArrival=hub.lastArrival;arrival(hub.notes.get(hub.lastArrivalKey));
      }
      evaluate();
    }catch(Throwable t){Log.w(TAG,"live",t);}
  }

  // ---------------- Windows ----------------

  void ui(){
    if(wm!=null)return;
    // Android gives this service's WindowManager the token for accessibility overlays.
    // A separate window context supplies display resources and insets for the views.
    wm=getSystemService(WindowManager.class);
    Display display=getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
    ui=display==null?this:createWindowContext(display,WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,null);
  }

  boolean add(View v,WindowManager.LayoutParams lp){
    try{wm.addView(v,lp);return true;}
    catch(RuntimeException unavailable){Log.w(TAG,"addView failed",unavailable);return false;}
  }
  void remove(View v){try{wm.removeViewImmediate(v);}catch(RuntimeException ignored){}}

  static WindowManager.LayoutParams overlay(int w,int h,int flags){
    WindowManager.LayoutParams p=new WindowManager.LayoutParams(w,h,WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        flags|WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN|WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS|WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
        PixelFormat.TRANSLUCENT);
    p.gravity=Gravity.TOP|Gravity.LEFT;
    p.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
    p.setFitInsetsTypes(0);   // sit at y=0, over the status bar
    p.windowAnimations=0;
    return p;
  }

  // ---------------- Tap the status bar to scroll to the top (iPhone) ----------------
  // An invisible strip over the status bar in other apps: a tap scrolls the app to its top; a swipe down still opens
  // notifications (or quick settings from the right half). The island sits above it and keeps its own taps.
  View strip;boolean stripAttached;float stripX,stripY;long stripAt;boolean stripUsed;
  void attachStrip(){
    if(stripAttached||statusBarH<=0||screenW<=0)return;
    strip=new View(ui);strip.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    int slop=android.view.ViewConfiguration.get(this).getScaledTouchSlop();
    strip.setOnTouchListener((v,e)->{
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN:stripX=e.getRawX();stripY=e.getRawY();stripAt=e.getEventTime();stripUsed=false;return true;
        case MotionEvent.ACTION_MOVE:
          if(!stripUsed&&e.getRawY()-stripY>slop){stripUsed=true;performGlobalAction(stripX>screenW*0.5f?GLOBAL_ACTION_QUICK_SETTINGS:GLOBAL_ACTION_NOTIFICATIONS);}
          return true;
        case MotionEvent.ACTION_UP:
          if(!stripUsed&&Math.hypot(e.getRawX()-stripX,e.getRawY()-stripY)<slop*1.5f&&e.getEventTime()-stripAt<450){Haptics.tick(v);scrollToTop();}
          return true;
      }
      return true;
    });
    WindowManager.LayoutParams lp=overlay(screenW,statusBarH,WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL);lp.setTitle("Glint tap to top");
    strip.setVisibility(View.GONE);
    stripAttached=add(strip,lp);
    // The island must stay above the strip so its own taps (media, calls, opening what it shows) keep working.
    if(stripAttached&&islandAttached&&island!=null){remove(island);islandAttached=false;attachIsland();}
  }
  void showStrip(boolean on){if(strip!=null&&stripAttached){int vis=on?View.VISIBLE:View.GONE;if(strip.getVisibility()!=vis)strip.setVisibility(vis);}}
  void detachStrip(){if(strip!=null&&stripAttached)remove(strip);stripAttached=false;strip=null;}

  void attachIsland(){
    if(islandAttached)return;
    if(island==null){island=new EdgeIsland(ui,this);island.idlePill=prefs.getBoolean("idle_pill",false);island.geometry(screenW,screenH,hole,statusBarH,calibration);}
    islandLp=overlay(Math.max(1,pendingBounds.width()),Math.max(1,pendingBounds.height()),WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL);
    islandLp.x=pendingBounds.left;islandLp.y=pendingBounds.top;islandLp.setTitle("Glint Edge island");
    island.setVisibility(View.GONE);islandVisible=false;island.shown=false;
    islandAttached=add(island,islandLp);
  }

  void detachIsland(){
    if(island!=null&&islandAttached)remove(island);
    islandAttached=false;islandVisible=false;island=null;
  }

  /** A 1×1 invisible window that fits status-bar insets: it moves to y=0 (and reports the bar hidden) in full screen. */
  void attachProbe(){
    if(probeAttached)return;
    probe=new View(ui);
    WindowManager.LayoutParams p=new WindowManager.LayoutParams(1,1,WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,PixelFormat.TRANSPARENT);
    p.gravity=Gravity.TOP|Gravity.LEFT;p.setFitInsetsTypes(WindowInsets.Type.statusBars());p.setFitInsetsIgnoringVisibility(false);
    p.setTitle("Glint Edge probe");p.windowAnimations=0;
    probe.setOnApplyWindowInsetsListener((v,in)->{try{probeVisible=in.isVisible(WindowInsets.Type.statusBars());h.post(this::readProbe);}catch(Throwable ignored){}return in;});
    probeAttached=add(probe,p);
  }
  void readProbe(){
    if(probe==null||!probe.isAttachedToWindow())return;
    int[] l=new int[2];probe.getLocationOnScreen(l);
    if(l[1]>0)probeLive=true;
    if(l[1]!=probeY){probeY=l[1];schedule();}else schedule();
  }
  boolean probeSaysHidden(){return !probeVisible||probeLive&&probeY==0;}

  @Override public void islandBounds(Rect r,boolean expanded){
    pendingBounds.set(r);pendingExpanded=expanded;
    if(!islandAttached||islandLp==null||island==null)return;
    int flags=islandLp.flags;
    // Outside taps are reported only while expanded, so an idle island never hears about touches elsewhere.
    if(expanded)flags|=WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH;else flags&=~WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH;
    if(islandLp.x==r.left&&islandLp.y==r.top&&islandLp.width==r.width()&&islandLp.height==r.height()&&islandLp.flags==flags)return;
    islandLp.x=r.left;islandLp.y=r.top;islandLp.width=Math.max(1,r.width());islandLp.height=Math.max(1,r.height());islandLp.flags=flags;
    try{wm.updateViewLayout(island,islandLp);}catch(Throwable t){Log.w(TAG,"update island",t);}
  }

  void setIslandVisible(boolean on){
    if(island==null||on==islandVisible)return;
    islandVisible=on;
    island.setVisibility(on?View.VISIBLE:View.GONE);   // GONE hides the surface: no drawing, no touches
    island.setShown(on);
  }

  // ---------------- Geometry ----------------

  void readGeometry(){
    Rect bounds=null;WindowInsets in=null;
    try{WindowMetrics m=ui.getSystemService(WindowManager.class).getCurrentWindowMetrics();bounds=m.getBounds();in=m.getWindowInsets();}catch(Throwable ignored){}
    Display d=null;try{d=getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);}catch(Throwable ignored){}
    if((bounds==null||bounds.isEmpty())&&d!=null){Point p=new Point();d.getRealSize(p);bounds=new Rect(0,0,p.x,p.y);}
    if(bounds==null)return;
    screenW=bounds.width();screenH=bounds.height();landscape=screenW>screenH;
    DisplayCutout cut=null;
    try{if(in!=null)cut=in.getDisplayCutout();}catch(Throwable ignored){}
    if(cut==null&&d!=null)try{cut=d.getCutout();}catch(Throwable ignored){}
    hole=null;camX=screenW/2f;camY=0;
    if(cut!=null){
      for(Rect r:cut.getBoundingRects())if(r!=null&&!r.isEmpty()){camX=r.exactCenterX();camY=r.exactCenterY();break;}
      Rect top=cut.getBoundingRectTop();if(top!=null&&!top.isEmpty()){hole=new Rect(top);camX=top.exactCenterX();camY=top.exactCenterY();}
    }
    int sb=0;
    try{if(in!=null)sb=in.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top;}catch(Throwable ignored){}
    if(sb<=0&&cut!=null)sb=cut.getSafeInsetTop();
    if(sb<=0){int id=getResources().getIdentifier("status_bar_height","dimen","android");sb=id>0?getResources().getDimensionPixelSize(id):Math.round(34*density);}
    statusBarH=sb;
    int[] pos={RoundedCorner.POSITION_TOP_LEFT,RoundedCorner.POSITION_TOP_RIGHT,RoundedCorner.POSITION_BOTTOM_RIGHT,RoundedCorner.POSITION_BOTTOM_LEFT};
    for(int i=0;i<4;i++){
      RoundedCorner rc=null;
      try{if(d!=null)rc=d.getRoundedCorner(pos[i]);}catch(Throwable ignored){}
      try{if(rc==null&&in!=null)rc=in.getRoundedCorner(pos[i]);}catch(Throwable ignored){}
      radii[i]=rc==null?0:rc.getRadius();
    }
    calibration=calibration();
    if(island!=null)island.geometry(screenW,screenH,hole,statusBarH,calibration);
    spanDirty=true;
  }

  float calibration(){int dy=prefs==null?0:prefs.getInt("island_dy",0);float lim=16*density;return Math.max(-lim,Math.min(lim,dy));}

  // ---------------- Deciding what to show ----------------

  void schedule(){h.removeCallbacks(evaluateTask);h.postDelayed(evaluateTask,60);}

  void evaluate(){
    h.removeCallbacks(evaluateTask);
    if(!connected)return;
    try{evaluateNow();}catch(Throwable t){Log.w(TAG,"evaluate",t);}
  }

  void evaluateNow(){
    if(!prefs.getBoolean("island",true)){detachIsland();return;}
    attachProbe();attachIsland();
    if(!islandAttached||island==null)return;
    long now=SystemClock.uptimeMillis();
    interactive=pm.isInteractive();keyguard=km.isKeyguardLocked();
    boolean pill=prefs.getBoolean("idle_pill",false);
    float cal=calibration();
    if(pill!=island.idlePill||Math.abs(cal-calibration)>0.5f){island.idlePill=pill;calibration=cal;island.geometry(screenW,screenH,hole,statusBarH,calibration);}
    scanWindows(now);
    boolean fullscreen=probeSaysHidden()||(!keyguard&&a11yHidden&&now-a11yHiddenSince>=250);
    if(!keyguard&&a11yHidden&&now-a11yHiddenSince<250)h.postDelayed(evaluateTask,260);   // confirm before hiding, so app transitions don't flicker
    if(prefs.getBoolean("tap_top",true)){attachStrip();showStrip(interactive&&!keyguard&&!landscape&&!fullscreen&&!shadeOpen&&!homeVisible()&&!isGame(foreground));}else{showStrip(false);}
    boolean hide=!interactive||landscape||screenW==0||!busyCameras.isEmpty()||fullscreen
        ||recording&&prefs.getBoolean("hide_recording",false)
        ||!keyguard&&(homeVisible()||shadeOpen||isGame(foreground));
    EdgeIsland.Content c=hide?null:pick(now,keyguard);
    if(c==null||keyguard&&c.kind==EdgeIsland.IDLE){setIslandVisible(false);next(now);return;}
    if(!c.isExpanded()&&!(c.kind==EdgeIsland.IDLE&&!pill)){float[] r=room(now);island.room(r[0],r[1]);}   // an empty idle island needs no measuring
    island.show(c);
    setIslandVisible(true);
    next(now);
  }

  /** Priority: call › new notification › (music controls you asked for) › charging › music › timers & navigation › idle. */
  EdgeIsland.Content pick(long now,boolean locked){
    int mode=AudioManager.MODE_NORMAL;try{mode=audio.getMode();}catch(Throwable ignored){}
    boolean ringing=mode==AudioManager.MODE_RINGTONE;
    boolean talking=mode==AudioManager.MODE_IN_CALL||mode==AudioManager.MODE_IN_COMMUNICATION||mode==AudioManager.MODE_CALL_SCREENING;
    LiveHub.Activity call=null,act=null;
    for(LiveHub.Activity a:hub.activities()){
      if(a==null||a.kind==null)continue;
      if("call".equals(a.kind)){if(call==null&&(a.answer!=null||a.decline!=null||a.hangUp!=null||ringing||talking))call=a;continue;}
      if(act==null&&!isForeground(a.pkg))act=a;   // iPhone rule: an activity hides while its own app is open
    }
    LiveHub.Media m=hub.media();
    if(m!=null){if(m.playing){lastPlayingAt=now;wasPlaying=true;}else if(wasPlaying){lastPlayingAt=now;wasPlaying=false;}}
    if(!locked){
      if(call!=null&&!isForeground(call.pkg)||call==null&&(ringing||mode==AudioManager.MODE_IN_CALL))return call(call,ringing,talking,now);
      if(noteShown!=null&&now<noteUntil)return note(noteShown);
      if(m!=null&&now<mediaExpandedUntil&&!isForeground(m.pkg))return media(m,true);
    }
    if(now<chargeUntil)return charging();
    if(m!=null&&(m.playing||now-lastPlayingAt<30_000)&&!isForeground(m.pkg))return media(m,false);
    // On the lock screen only non-sensitive kinds show: music, timers, stopwatches, charging.
    if(act!=null&&(!locked||"timer".equals(act.kind)||"stopwatch".equals(act.kind)))return activity(act,!locked&&now<actExpandedUntil&&act.key.equals(actExpandedKey));
    return new EdgeIsland.Content();
  }

  boolean isForeground(String pkg){return pkg!=null&&pkg.equals(foreground);}

  /** Glint Home has its own island. Lifecycle callbacks are the truth; until the first one, go by the active window's package. */
  boolean homeVisible(){return homeKnown?homeResumed:getPackageName().equals(foreground);}

  /** Re-evaluate once at the next deadline (end of an arrival, a charging burst, a paused-music grace period). */
  void next(long now){
    long t=Long.MAX_VALUE;
    for(long d:new long[]{noteUntil,chargeUntil,mediaExpandedUntil,actExpandedUntil,callExpandedUntil,wasPlaying?0:lastPlayingAt+30_000})if(d>now&&d<t)t=d;
    if(t!=Long.MAX_VALUE)h.postDelayed(evaluateTask,t-now+20);
  }

  EdgeIsland.Content note(LiveHub.Note n){
    if(noteContent!=null&&noteContent.payload==n)return noteContent;
    EdgeIsland.Content c=new EdgeIsland.Content();
    c.kind=EdgeIsland.NOTE;c.key="note:"+n.key+"@"+n.time+"#"+n.text.hashCode();
    c.title=n.title;c.text=n.text;c.app=n.app;c.meta="now";c.payload=n;
    int px=Math.round(42*density);
    c.icon=appIcon(n.pkg,px);
    if(n.largeIcon!=null&&n.person())c.avatar=bitmap(n.largeIcon,px);
    noteContent=c;return c;
  }

  EdgeIsland.Content media(LiveHub.Media m,boolean expanded){
    EdgeIsland.Content c=new EdgeIsland.Content();
    c.kind=EdgeIsland.MEDIA;c.key="media:"+m.pkg;c.expanded=expanded;c.payload=m;
    c.title=m.title;c.text=m.artist;c.app=m.app;c.art=m.art;c.playing=m.playing;c.duration=m.duration;
    Integer a=m.art==null?null:artColors.get(m.art);
    if(a==null){a=EdgeGlow.dominant(m.art,0xFFFFFFFF);if(m.art!=null)artColors.put(m.art,a);}
    c.accent=a;
    if(expanded)try{PlaybackState st=m.controller==null?null:m.controller.getPlaybackState();if(st!=null){c.position=st.getPosition();c.positionAt=st.getLastPositionUpdateTime();c.speed=st.getPlaybackSpeed()==0?1:st.getPlaybackSpeed();}}catch(Throwable ignored){}
    return c;
  }

  EdgeIsland.Content call(LiveHub.Activity a,boolean ringing,boolean talking,long now){
    EdgeIsland.Content c=new EdgeIsland.Content();
    c.kind=EdgeIsland.CALL;c.payload=a;c.accent=EdgeIsland.GREEN;
    c.key="call:"+(a==null?"audio":a.key);
    c.incoming=ringing||a!=null&&a.answer!=null&&!talking;
    c.title=a!=null&&!a.title.isEmpty()?a.title:"Call";c.app=a==null?"":a.app;
    if(a!=null&&a.chronometer&&a.when>0){c.chrono=true;c.base=a.when;}
    else if(!c.incoming&&callSince>0){c.chrono=true;c.base=callSince;}
    if(a!=null){
      if(c.incoming){if(a.answer!=null)c.buttons|=EdgeIsland.ANSWER;if(a.decline!=null)c.buttons|=EdgeIsland.DECLINE;}
      else if(a.hangUp!=null)c.buttons|=EdgeIsland.HANG_UP;
    }
    // Incoming calls open up with Answer/Decline (when the app offers them); ongoing ones expand on long-press.
    c.expanded=c.incoming?c.buttons!=0&&!a.key.equals(callCollapsedKey):now<callExpandedUntil;
    int px=Math.round(44*density);
    if(a!=null&&a.largeIcon!=null)c.avatar=bitmap(a.largeIcon,px);
    if(c.avatar==null&&a!=null)c.icon=appIcon(a.pkg,px);
    return c;
  }

  EdgeIsland.Content activity(LiveHub.Activity a,boolean expanded){
    EdgeIsland.Content c=new EdgeIsland.Content();
    c.kind=EdgeIsland.ACTIVITY;c.sub=a.kind;c.key="activity:"+a.key;c.payload=a;c.expanded=expanded;
    c.title=a.title;c.text=a.text;c.app=a.app;
    boolean clock="timer".equals(a.kind)||"stopwatch".equals(a.kind);
    c.chrono=clock&&a.chronometer&&a.when>0;c.base=a.when;c.countDown=a.countDown||"timer".equals(a.kind)&&a.when>System.currentTimeMillis();
    c.progress=a.progress;c.max=a.max;
    int px=Math.round(38*density);
    if("navigation".equals(a.kind)&&a.largeIcon!=null){Object d=drawable(a.largeIcon);if(d instanceof Drawable)c.glyph=(Drawable)d;}
    if("progress".equals(a.kind)||expanded)c.icon=appIcon(a.pkg,px);
    int fallback=clock?EdgeIsland.ORANGE:"navigation".equals(a.kind)?Glint.INK:EdgeGlow.dominant(c.icon!=null?c.icon:appIcon(a.pkg,px),0xFFFFFFFF);
    c.accent=a.color!=0&&saturated(a.color)?EdgeGlow.vivid(a.color):fallback;
    return c;
  }

  EdgeIsland.Content charging(){
    EdgeIsland.Content c=new EdgeIsland.Content();
    c.kind=EdgeIsland.CHARGING;c.key="charging";c.accent=EdgeIsland.GREEN;
    try{c.level=getSystemService(BatteryManager.class).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);}catch(Throwable t){c.level=0;}
    c.level=Math.max(0,Math.min(100,c.level));
    return c;
  }

  // ---------------- Window structure (never text) ----------------

  void scanWindows(long now){
    List<AccessibilityWindowInfo> ws=null;
    try{ws=getWindows();}catch(Throwable ignored){}
    if(ws==null||ws.isEmpty())return;
    boolean bar=false,shade=false;String fg=null;AccessibilityWindowInfo top=null,status=null;int topLayer=Integer.MIN_VALUE;
    Rect r=new Rect();
    for(AccessibilityWindowInfo w:ws){
      int type=w.getType();
      if(type==AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY)continue;
      w.getBoundsInScreen(r);
      if(type==AccessibilityWindowInfo.TYPE_SYSTEM){
        if(r.height()>screenH/2)shade=true;   // the shade, quick settings or the keyguard
        else if(r.top<=0&&r.height()>0&&r.height()<=statusBarH*2&&r.width()>=screenW*0.6f){bar=true;status=w;}
      }else if(type==AccessibilityWindowInfo.TYPE_APPLICATION){
        if(w.isActive()||w.isFocused()){if(fg==null)fg=packageOf(w);}
        else if(w.getLayer()>topLayer&&(long)r.width()*r.height()>(long)screenW*screenH/3){topLayer=w.getLayer();top=w;}
      }
    }
    if(fg==null&&top!=null)fg=packageOf(top);
    shadeOpen=shade;barWindow=status;
    if(bar)statusBarEverSeen=true;
    boolean hidden=statusBarEverSeen&&!bar&&!shade;
    if(hidden&&!a11yHidden)a11yHiddenSince=now;
    a11yHidden=hidden;
    if(fg!=null){if(!fg.equals(foreground))spanDirty=true;foreground=fg;}
  }

  String packageOf(AccessibilityWindowInfo w){
    try{
      AccessibilityNodeInfo root=Build.VERSION.SDK_INT>=33?w.getRoot(0):w.getRoot();   // the root alone, no descendants
      if(root==null)return null;CharSequence p=root.getPackageName();return p==null?null:p.toString();
    }catch(Throwable t){return null;}
  }

  /** How far, from the lens centre, the compact pill may reach left and right without covering a status-bar item. */
  float[] room(long now){
    if(barWindow!=null&&(spanDirty||now-spanAt>4000))readSpan(barWindow,now);
    float cx=island.holeCx,fallback=52*density;
    if(freeL<0||freeR<0)return new float[]{fallback,fallback};
    return new float[]{cx-freeL-4*density,freeR-cx-4*density};
  }

  /** Reads only the bounds and widget kind of status-bar items (clock, icons, the ongoing chip) — never their text. */
  void readSpan(AccessibilityWindowInfo w,long now){
    spanAt=now;spanDirty=false;
    try{
      AccessibilityNodeInfo root=Build.VERSION.SDK_INT>=33?w.getRoot(AccessibilityNodeInfo.FLAG_PREFETCH_DESCENDANTS_HYBRID):w.getRoot();
      if(root==null){freeL=freeR=-1;return;}
      float cx=island.holeCx,half=island.holeD/2f+8*density,left=0,right=screenW;
      ArrayDeque<AccessibilityNodeInfo> q=new ArrayDeque<>();q.add(root);int budget=240;Rect r=new Rect();
      while(!q.isEmpty()&&budget-->0){
        AccessibilityNodeInfo n=q.poll();
        if(n==null||!n.isVisibleToUser())continue;
        n.getBoundsInScreen(r);
        if(r.isEmpty()||r.top>=statusBarH||r.width()>screenW*0.45f&&n.getChildCount()==0)continue;
        int count=n.getChildCount();
        if(count==0){
          CharSequence k=n.getClassName();String kind=k==null?"":k.toString();
          if(!(kind.endsWith("ImageView")||kind.endsWith("TextView")||kind.endsWith("Button")||kind.endsWith("ProgressBar")||kind.endsWith("Chronometer")))continue;
          if(r.right<=cx)left=Math.max(left,r.right);
          else if(r.left>=cx)right=Math.min(right,r.left);
          else if(r.width()>2*half){left=Math.max(left,cx);right=Math.min(right,cx);}   // something sits across the camera
        }else for(int i=0;i<count;i++){AccessibilityNodeInfo ch=n.getChild(i);if(ch!=null)q.add(ch);}
      }
      freeL=left;freeR=right;
    }catch(Throwable t){freeL=freeR=-1;}
  }

  boolean isGame(String pkg){
    if(pkg==null)return false;
    Boolean g=games.get(pkg);
    if(g==null){try{g=getPackageManager().getApplicationInfo(pkg,0).category==ApplicationInfo.CATEGORY_GAME;}catch(Throwable t){g=false;}games.put(pkg,g);}
    return g;
  }

  // ---------------- Arrivals and the glow ----------------

  void arrival(LiveHub.Note n){
    if(n==null||getPackageName().equals(n.pkg)||n.promo())return;
    if(quiet(n.key))return;                                  // silent, low importance, DND-blocked or suspended
    if(isForeground(n.pkg))return;                           // that app is already on screen
    long now=SystemClock.uptimeMillis();
    if(pm.isInteractive()&&!km.isKeyguardLocked()){noteShown=n;noteContent=null;noteUntil=now+3500;}
    glowFor(n);
  }

  /**
   * True when the notification shouldn't interrupt. Reads the listener's ranking (importance, DND match, ambient,
   * suspended) in-process; if that isn't reachable, any Do Not Disturb mode counts as quiet.
   */
  boolean quiet(String key){
    try{
      NotificationListenerService l=listener();
      if(l!=null){
        NotificationListenerService.RankingMap map=l.getCurrentRanking();NotificationListenerService.Ranking r=new NotificationListenerService.Ranking();
        if(map!=null&&map.getRanking(key,r))return r.getImportance()<NotificationManager.IMPORTANCE_DEFAULT||!r.matchesInterruptionFilter()||r.isSuspended()||r.isAmbient();
      }
    }catch(Throwable ignored){}
    int f=hub.filter();if(f==0)try{f=nm.getCurrentInterruptionFilter();}catch(Throwable ignored){}
    return f>NotificationManager.INTERRUPTION_FILTER_ALL;
  }

  NotificationListenerService listener(){
    Object ref=hub.service;if(ref==null)return null;
    for(Class<?> k=ref.getClass();k!=null&&k!=Object.class;k=k.getSuperclass())
      for(java.lang.reflect.Field f:k.getDeclaredFields())
        if(NotificationListenerService.class.isAssignableFrom(f.getType()))try{f.setAccessible(true);Object v=f.get(ref);if(v!=null)return (NotificationListenerService)v;}catch(Throwable ignored){}
    return null;
  }

  void glowFor(LiveHub.Note n){
    if(!prefs.getBoolean("glow",true))return;
    // Only on a lit screen: Samsung Edge Lighting (on for this phone) already covers the screen-off case.
    if(!pm.isInteractive()||pm.isPowerSaveMode())return;
    long now=SystemClock.uptimeMillis();
    if(now-lastGlow<4000)return;
    lastGlow=now;
    boolean vibrates=false;
    NotificationListenerService listener=listener();
    if(listener!=null)try{
      NotificationListenerService.Ranking rank=new NotificationListenerService.Ranking();
      if(listener.getCurrentRanking().getRanking(n.key,rank)&&rank.getChannel()!=null)vibrates=rank.getChannel().shouldVibrate();
    }catch(RuntimeException ignored){}
    play(glowColor(n.pkg,n.color),vibrates,false);
  }

  int glowColor(String pkg,int color){
    if(color!=0&&saturated(color))return EdgeGlow.vivid(color);
    Integer c=glowColors.get(pkg);if(c!=null)return c;
    int v=EdgeGlow.dominant(appIcon(pkg,Math.round(48*density)),color!=0?EdgeGlow.vivid(color):0xFFDCE8FF);
    glowColors.put(pkg,v);return v;
  }

  static boolean saturated(int c){float[] hsv=new float[3];Color.colorToHSV(c|0xFF000000,hsv);return hsv[1]>=0.25f&&hsv[2]>=0.2f;}

  void play(int color,boolean vibrates,boolean preview){
    try{
      removeGlow();
      if(screenW<=0||screenH<=0)readGeometry();
      EdgeGlow g=new EdgeGlow(ui);
      g.configure(screenW,screenH,radii,camX,camY);
      WindowManager.LayoutParams lp=overlay(screenW,screenH,WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
      lp.setTitle("Glint Edge glow");
      boolean motion=StudioMotion.enabled(this);
      if(motion)lp.preferredRefreshRate=EdgeGlow.highestRate(getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY));
      if(!add(g,lp))return;
      glow=g;
      if(motion&&vibrates)g.firstFrame=()->EdgeFeedback.play(this,g.travel,preview);
      g.play(color,sunStrength(),!motion,()->{if(glow==g)removeGlow();});
    }catch(Throwable t){Log.w(TAG,"glow",t);removeGlow();}
  }

  void removeGlow(){EdgeGlow g=glow;glow=null;if(g!=null){g.cancel();remove(g);}}

  /** Dimmer at night, full by day: the glow follows the same sun as the Daylight wallpaper. */
  float sunStrength(){
    try{SunLight.Light l=SunLight.at(System.currentTimeMillis(),TimeZone.getDefault());return 0.65f+0.35f*Math.max(0,Math.min(1,(l.exposure-0.5f)/0.5f));}
    catch(Throwable t){return 1;}
  }

  // ---------------- Island gestures ----------------

  @Override public void islandTap(EdgeIsland.Content c,String control){
    try{
      long now=SystemClock.uptimeMillis();
      if(keyguard&&c.kind!=EdgeIsland.MEDIA)return;   // nothing on the lock screen opens an app
      switch(c.kind){
        case EdgeIsland.NOTE:{
          LiveHub.Note n=(LiveHub.Note)c.payload;Haptics.tick(island);
          if(n!=null&&hub.fire(n.intent,null)&&n.autoCancel)hub.dismiss(n);
          noteUntil=0;noteShown=null;noteContent=null;break;
        }
        case EdgeIsland.MEDIA:{
          LiveHub.Media m=(LiveHub.Media)c.payload;if(m==null||m.controller==null)break;
          MediaController.TransportControls t=m.controller.getTransportControls();
          if(control==null&&c.expanded&&!keyguard){PendingIntent pi=m.controller.getSessionActivity();if(pi!=null)hub.fire(pi,null);mediaExpandedUntil=0;Haptics.tick(island);break;}
          if("prev".equals(control))t.skipToPrevious();else if("next".equals(control))t.skipToNext();else if(m.playing)t.pause();else t.play();
          if(c.expanded)mediaExpandedUntil=now+8000;
          Haptics.confirm(island);break;
        }
        case EdgeIsland.CALL:{
          LiveHub.Activity a=(LiveHub.Activity)c.payload;if(a==null)break;
          PendingIntent pi="answer".equals(control)?a.answer:"decline".equals(control)?a.decline:"hangup".equals(control)?a.hangUp:a.intent;
          if(pi==null)pi=a.intent;
          hub.fire(pi,null);Haptics.confirm(island);if(control!=null)callExpandedUntil=0;break;
        }
        case EdgeIsland.ACTIVITY:{
          LiveHub.Activity a=(LiveHub.Activity)c.payload;if(a!=null)hub.fire(a.intent,null);actExpandedUntil=0;Haptics.tick(island);break;
        }
        case EdgeIsland.CHARGING:chargeUntil=0;break;
        default:Haptics.tick(island);scrollToTop();return;
      }
      evaluate();
    }catch(Throwable t){Log.w(TAG,"tap",t);}
  }

  @Override public void islandLongPress(EdgeIsland.Content c){
    try{
      if(keyguard)return;
      long now=SystemClock.uptimeMillis();
      switch(c.kind){
        case EdgeIsland.MEDIA:mediaExpandedUntil=c.expanded?0:now+8000;break;
        case EdgeIsland.CALL:if(!c.incoming)callExpandedUntil=c.expanded?0:now+8000;break;
        case EdgeIsland.ACTIVITY:{LiveHub.Activity a=(LiveHub.Activity)c.payload;if(c.expanded)actExpandedUntil=0;else if(a!=null){actExpandedKey=a.key;actExpandedUntil=now+6000;}break;}
        case EdgeIsland.NOTE:noteUntil=now+8000;break;     // hold to keep reading
        default:return;
      }
      evaluate();
    }catch(Throwable t){Log.w(TAG,"long press",t);}
  }

  @Override public void islandSwipe(boolean down){
    try{collapse();if(down)performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS);evaluate();}catch(Throwable t){Log.w(TAG,"swipe",t);}
  }

  @Override public void islandOutside(){
    try{if(island!=null&&island.cur.isExpanded()){collapse();evaluate();}}catch(Throwable t){Log.w(TAG,"outside",t);}
  }

  void collapse(){
    noteUntil=0;mediaExpandedUntil=0;actExpandedUntil=0;callExpandedUntil=0;
    EdgeIsland.Content c=island==null?null:island.cur;
    if(c!=null&&c.kind==EdgeIsland.CALL&&c.incoming&&c.payload instanceof LiveHub.Activity)callCollapsedKey=((LiveHub.Activity)c.payload).key;
  }

  // ---------------- Tap to top (TopService's search, with the review fixes) ----------------

  void scrollStep(int token,int count){
    if(token!=scrollToken||count>=30)return;   // about 2 s at most
    AccessibilityNodeInfo root=null;
    try{root=Build.VERSION.SDK_INT>=33?getRootInActiveWindow(AccessibilityNodeInfo.FLAG_PREFETCH_DESCENDANTS_HYBRID):getRootInActiveWindow();}catch(Throwable ignored){}
    AccessibilityNodeInfo node=findScrollable(root,0);
    if(node==null)return;
    if(count==0){
      for(AccessibilityNodeInfo.AccessibilityAction a:node.getActionList()){
        if(a.getId()==AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_TO_POSITION.getId()){
          Bundle b=new Bundle();b.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_ROW_INT,0);b.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_COLUMN_INT,0);
          if(node.performAction(a.getId(),b))return;
        }
      }
    }
    if(node.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD))h.postDelayed(()->scrollStep(token,count+1),70);
  }

  /** The biggest vertically scrollable node that can still scroll back, preferring one under the screen's centre line. */
  AccessibilityNodeInfo findScrollable(AccessibilityNodeInfo n,int depth){
    if(n==null||depth>48||!n.isVisibleToUser())return null;
    AccessibilityNodeInfo best=canScrollBack(n)?n:null;
    for(int i=0;i<n.getChildCount();i++){AccessibilityNodeInfo c=findScrollable(n.getChild(i),depth+1);if(score(c)>score(best))best=c;}
    return best;
  }
  boolean canScrollBack(AccessibilityNodeInfo n){
    if(!n.isScrollable())return false;
    boolean back=false,vertical=false,horizontal=false;
    for(AccessibilityNodeInfo.AccessibilityAction a:n.getActionList()){
      int id=a.getId();
      back|=id==AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD.getId()||id==AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP.getId();
      vertical|=id==AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP.getId()||id==AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN.getId();
      horizontal|=id==AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_LEFT.getId()||id==AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT.getId();
    }
    return back&&(vertical||!horizontal);
  }
  long score(AccessibilityNodeInfo n){
    if(n==null)return 0;Rect b=new Rect();n.getBoundsInScreen(b);
    long area=(long)Math.max(0,b.width())*Math.max(0,b.height());
    return b.left<=screenW/2&&b.right>=screenW/2?area*2:area;
  }

  // ---------------- Images ----------------

  Bitmap appIcon(String pkg,int px){try{return Squircle.app(this,pkg,px);}catch(Throwable t){return null;}}

  Object drawable(Icon icon){
    Object d=iconCache.get(icon);
    if(d==null){try{d=icon.loadDrawable(this);}catch(Throwable t){d=null;}iconCache.put(icon,d==null?Boolean.FALSE:d);}
    return d;
  }

  Bitmap bitmap(Icon icon,int px){
    try{
      Object o=drawable(icon);if(!(o instanceof Drawable))return null;Drawable d=(Drawable)o;
      Bitmap b=Bitmap.createBitmap(px,px,Bitmap.Config.ARGB_8888);Canvas c=new Canvas(b);
      int iw=d.getIntrinsicWidth(),ih=d.getIntrinsicHeight();
      if(iw>0&&ih>0&&iw!=ih){float s=Math.max(px/(float)iw,px/(float)ih);int w=Math.round(iw*s),hgt=Math.round(ih*s);d.setBounds((px-w)/2,(px-hgt)/2,(px+w)/2,(px+hgt)/2);}
      else d.setBounds(0,0,px,px);
      d.draw(c);return b;
    }catch(Throwable t){return null;}
  }
}
