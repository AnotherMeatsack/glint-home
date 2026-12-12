package dev.glint.launcher;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.media.MediaMetadata;
import android.media.session.*;
import android.os.*;
import android.service.notification.StatusBarNotification;
import java.util.*;

/**
 * In-process live state for Home: notifications (from the opt-in listener), what's playing and calendar.
 * Nothing here is written to disk or sent anywhere; it mirrors what the phone already shows.
 */
final class LiveHub {
  static final int NOTES=1, MEDIA=2, CALENDAR=4, AGENTS=8, ACCESS=16, FOCUS=32, ACTIVITIES=64;
  interface Listener{void onLive(int what);}

  static final class Note {
    String key,pkg,app,title,text;long time;PendingIntent intent;Icon largeIcon;boolean message,autoCancel;int color;String category,channel;Notification.Action[] actions;
    boolean person(){return message||Notification.CATEGORY_MESSAGE.equals(category)||Notification.CATEGORY_CALL.equals(category)||Notification.CATEGORY_EMAIL.equals(category)&&!promo();}
    static final java.util.regex.Pattern SALE=java.util.regex.Pattern.compile("(\\d+% off|% off|black friday|cyber monday|ends (today|tonight|soon)|last chance|final hours|limited time|reply stop|text stop|schedule your|save \\$|\\bsale\\b|deals?\\b|coupon|promo code|free shipping|discount|offer ends|unsubscribe)",java.util.regex.Pattern.CASE_INSENSITIVE);
    boolean promo(){if(SALE.matcher(title+" "+text).find())return true;if(title.matches("\\d{3,6}"))return true;   // SMS short codes are senders like 30295: marketing, not people
String c=(channel+" "+(category==null?"":category)).toLowerCase(java.util.Locale.US);return Notification.CATEGORY_PROMO.equals(category)||Notification.CATEGORY_RECOMMENDATION.equals(category)||c.matches(".*(promo|marketing|deal|offer|recommend|suggest|campaign).*")||pkg.equals("com.sec.android.app.samsungapps")||pkg.equals("com.samsung.android.voc")||pkg.equals("com.android.vending");}
    String line(){return title.isEmpty()?text:text.isEmpty()?title:title+" · "+text;}
  }
  /** Ongoing "Live Activity"-like things: calls, timers, stopwatches, navigation, progress. */
  static final class Activity {
    String key,pkg,app,kind,title="",text="";long when;boolean countDown,chronometer;int progress=-1,max;PendingIntent intent,answer,decline,hangUp;Icon largeIcon;int color;
  }
  final LinkedHashMap<String,Activity> activities=new LinkedHashMap<>();
  List<Activity> activities(){ArrayList<Activity> a=new ArrayList<>(activities.values());a.sort((x,y)->Integer.compare(rank(y.kind),rank(x.kind)));return a;}
  static int rank(String kind){switch(kind){case "call":return 5;case "navigation":return 4;case "timer":return 3;case "stopwatch":return 2;default:return 1;}}

  boolean activity(StatusBarNotification s){
    Notification n=s.getNotification();
    if((n.flags&Notification.FLAG_ONGOING_EVENT)==0&&!Notification.CATEGORY_CALL.equals(n.category))return false;
    if(s.getPackageName().equals(app.getPackageName()))return false;
    Bundle x=n.extras;if(x==null)return false;
    String kind=null;
    if(Notification.CATEGORY_CALL.equals(n.category)||x.containsKey("android.callType"))kind="call";
    else if(Notification.CATEGORY_NAVIGATION.equals(n.category))kind="navigation";
    else if(Notification.CATEGORY_STOPWATCH.equals(n.category))kind="stopwatch";
    else if(x.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER)&&x.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN))kind="timer";
    else if(Notification.CATEGORY_ALARM.equals(n.category)&&x.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))kind="timer";
    else if(x.getInt(Notification.EXTRA_PROGRESS_MAX,0)>0&&!x.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE))kind="progress";
    if(kind==null)return false;
    Activity a=new Activity();a.key=s.getKey();a.pkg=s.getPackageName();a.app=label(a.pkg);a.kind=kind;
    a.title=clean(x.getCharSequence(Notification.EXTRA_TITLE),80);a.text=clean(x.getCharSequence(Notification.EXTRA_TEXT),120);
    a.when=n.when;a.chronometer=x.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER);a.countDown=x.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN);
    a.progress=x.getInt(Notification.EXTRA_PROGRESS,-1);a.max=x.getInt(Notification.EXTRA_PROGRESS_MAX,0);
    a.intent=n.contentIntent;a.largeIcon=n.getLargeIcon();a.color=n.color;
    a.answer=AndroidCompat.parcelable(x,Notification.EXTRA_ANSWER_INTENT,PendingIntent.class);a.decline=AndroidCompat.parcelable(x,Notification.EXTRA_DECLINE_INTENT,PendingIntent.class);a.hangUp=AndroidCompat.parcelable(x,Notification.EXTRA_HANG_UP_INTENT,PendingIntent.class);
    activities.put(a.key,a);return true;
  }

  /** What's playing. One object per change key; position fields refresh in place so holders never go stale. */
  static final class Media {
    String title="",artist="",album="",app="",pkg="",key="";Bitmap art;int artSig;boolean playing;int state;long actions;MediaController controller;PendingIntent sessionActivity;
    long position,positionUpdateTime,duration;float speed=1;
    /** The reported position advanced by the time since it was reported. Some players report speed 0 while playing; buffering holds still. */
    long positionNow(){long p=position;if(state==PlaybackState.STATE_PLAYING&&positionUpdateTime>0)p+=(long)((SystemClock.elapsedRealtime()-positionUpdateTime)*(speed>0?speed:1f));p=Math.max(0,p);return duration>0?Math.min(duration,p):p;}
    boolean can(long action){return (actions&action)!=0;}
    // Gated like Android's own media controls: a button only shows for what the session says it supports.
    boolean canSkipNext(){return can(PlaybackState.ACTION_SKIP_TO_NEXT);}
    boolean canSkipPrevious(){return can(PlaybackState.ACTION_SKIP_TO_PREVIOUS);}
    boolean canSeek(){return duration>0&&can(PlaybackState.ACTION_SEEK_TO);}
    boolean sameTrack(Media o){return o!=null&&pkg.equals(o.pkg)&&title.equals(o.title)&&artist.equals(o.artist)&&album.equals(o.album);}
  }

  private static LiveHub instance;
  static synchronized LiveHub get(Context c){if(instance==null)instance=new LiveHub(c.getApplicationContext());return instance;}

  final Context app;final Handler main=new Handler(Looper.getMainLooper());
  final ArrayList<Listener> listeners=new ArrayList<>();
  final LinkedHashMap<String,Note> notes=new LinkedHashMap<>();
  volatile NotificationListenerServiceRef service;
  Media media;
  /** The last app that played anything in this process (memory only), so an empty card can still open it. */
  String lastPkg="";
  long lastArrival;String lastArrivalKey="";
  MediaSessionManager sessions;MediaController active;
  final MediaController.Callback mediaCallback=new MediaController.Callback(){
    @Override public void onPlaybackStateChanged(PlaybackState state){readMedia();}
    @Override public void onMetadataChanged(MediaMetadata m){readMedia();}
    @Override public void onSessionDestroyed(){readMedia();}
    // Casting can change the route without changing title, position or playback state.
    @Override public void onAudioInfoChanged(MediaController.PlaybackInfo info){emit(MEDIA);}
  };
  final MediaSessionManager.OnActiveSessionsChangedListener sessionsChanged=list->main.post(this::bindMedia);

  interface NotificationListenerServiceRef{void cancel(String key);StatusBarNotification[] active();int filter();void filter(int f);}

  private LiveHub(Context c){app=c;}

  void add(Listener l){if(!listeners.contains(l))listeners.add(l);}
  void remove(Listener l){listeners.remove(l);}
  void emit(int what){main.post(()->{for(Listener l:new ArrayList<>(listeners))l.onLive(what);});}

  // ---------------- Notification access ----------------

  /**
   * A connected listener proves access without asking the system. Otherwise the last answer is reused: asking means
   * binder calls (NotificationManager, AppOps, PackageManager), and cards ask on every return to Home. Home refreshes the
   * answer after its first frame (refreshAccess), and connecting or losing the listener clears it.
   */
  boolean accessGranted(){
    if(service!=null)return true;
    int k=accessCache;if(k>=0)return k==CONNECTING;
    return queryGranted();
  }
  private boolean queryGranted(){
    try{return app.getSystemService(NotificationManager.class).isNotificationListenerAccessGranted(new ComponentName(app,AssistantNotifications.class));}catch(RuntimeException e){return false;}
  }

  static final int OFF=0,RESTRICTED_LIKELY=1,CONNECTING=2,LIVE=3;
  /** Without a bound listener: OFF, RESTRICTED_LIKELY or CONNECTING as last found, or -1 when not known. */
  volatile int accessCache=-1;
  /** Now Playing access, honestly: off, off and probably blocked by restricted settings, on but not bound yet, or live. */
  static int access(Context c){LiveHub h=get(c);if(h.service!=null)return LIVE;int k=h.accessCache;return k>=0?k:h.computeAccess();}
  private int computeAccess(){int k=queryGranted()?CONNECTING:restrictedLikely(app)?RESTRICTED_LIKELY:OFF;accessCache=k;return k;}
  /** Asks the system again (off Home's first frame); tells the cards only if the answer changed. */
  void refreshAccess(){if(service!=null)return;int was=accessCache,now=computeAccess();if(was>=0&&was!=now)emit(ACCESS|MEDIA);}
  /**
   * Android 13+ greys out notification access for apps installed from a file until App info › ⋮ › Allow restricted
   * settings. The app op is the system's own answer when it can be read; the install source is the fallback guess.
   */
  /** The system's ACCESS_RESTRICTED_SETTINGS mode for this app, or -1 where the build won't say. */
  static int restrictedOp(Context c){
    try{return c.getSystemService(AppOpsManager.class).unsafeCheckOpNoThrow("android:access_restricted_settings",android.os.Process.myUid(),c.getPackageName());}catch(RuntimeException unreadable){return -1;}
  }
  static boolean restrictedLikely(Context c){
    if(Build.VERSION.SDK_INT<33)return false;
    String pkg=c.getPackageName();int mode=restrictedOp(c);
    if(mode==AppOpsManager.MODE_ALLOWED||mode==AppOpsManager.MODE_DEFAULT)return false;if(mode==AppOpsManager.MODE_ERRORED||mode==AppOpsManager.MODE_IGNORED)return true;
    try{InstallSourceInfo i=c.getPackageManager().getInstallSourceInfo(pkg);int src=i.getPackageSource();
      // Only installs from a file are restricted. ADB installs (no installer) are not, so they get the plain Turn on.
      return src==PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE||src==PackageInstaller.PACKAGE_SOURCE_LOCAL_FILE;}catch(Exception e){return false;}
  }

  void connected(NotificationListenerServiceRef ref){
    service=ref;accessCache=-1;
    main.post(()->{
      notes.clear();
      activities.clear();
      try{StatusBarNotification[] all=ref.active();if(all!=null)for(StatusBarNotification s:all)try{activity(s);accept(s,false);}catch(Exception bad){}}catch(Exception ignored){}
      bindMedia();
      emit(NOTES|ACCESS|MEDIA|AGENTS);
    });
  }
  /** If access is on but the system hasn't bound the listener (e.g. right after an update), ask it to. */
  void ensureBound(){
    if(service==null&&accessGranted())try{android.service.notification.NotificationListenerService.requestRebind(new ComponentName(app,AssistantNotifications.class));}catch(Exception ignored){}
  }
  // MEDIA too: unbindMedia clears what's playing, and every card must drop the dead controller now, not on next resume.
  void disconnected(){service=null;accessCache=-1;main.postDelayed(this::ensureBound,1500);main.post(()->{unbindMedia();if(!accessGranted())notes.clear();emit(ACCESS|NOTES|AGENTS|MEDIA);});}

  void posted(StatusBarNotification s){main.post(()->{try{if(activity(s))emit(ACTIVITIES);if(accept(s,true))emit(NOTES|AGENTS);}catch(Exception bad){android.util.Log.w("GlintLive","Ignored a malformed notification from "+s.getPackageName(),bad);}});}
  void removed(StatusBarNotification s){main.post(()->{if(activities.remove(s.getKey())!=null)emit(ACTIVITIES);if(notes.remove(s.getKey())!=null)emit(NOTES|AGENTS);});}

  private boolean accept(StatusBarNotification s,boolean arriving){
    if(s.getPackageName().equals(app.getPackageName()))return false;
    Notification n=s.getNotification();
    if((n.flags&Notification.FLAG_GROUP_SUMMARY)!=0)return false;
    if((n.flags&(Notification.FLAG_ONGOING_EVENT|Notification.FLAG_FOREGROUND_SERVICE))!=0)return false;
    if(Notification.CATEGORY_TRANSPORT.equals(n.category)||Notification.CATEGORY_SERVICE.equals(n.category)||Notification.CATEGORY_SYSTEM.equals(n.category)||Notification.CATEGORY_PROGRESS.equals(n.category))return false;
    Bundle x=n.extras;if(x==null)return false;
    Note note=new Note();
    note.key=s.getKey();note.pkg=s.getPackageName();note.app=label(note.pkg);note.time=s.getPostTime();
    note.intent=n.contentIntent;note.actions=n.actions;note.color=n.color;note.category=n.category;note.autoCancel=(n.flags&Notification.FLAG_AUTO_CANCEL)!=0;note.channel=n.getChannelId()==null?"":n.getChannelId();
    CharSequence title=x.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE);
    if(title==null)title=x.getCharSequence(Notification.EXTRA_TITLE_BIG);
    if(title==null)title=x.getCharSequence(Notification.EXTRA_TITLE);
    CharSequence text=null;
    Parcelable[] messages=x.getParcelableArray(Notification.EXTRA_MESSAGES);
    if(messages!=null&&messages.length>0){
      note.message=true;
      if(!(messages[messages.length-1] instanceof Bundle))messages=null;
    }
    if(messages!=null&&messages.length>0){
      Bundle last=(Bundle)messages[messages.length-1];
      CharSequence sender=null;
      Person p=AndroidCompat.parcelable(last,"sender_person",Person.class);
      if(p!=null)sender=p.getName();
      if(sender==null)sender=last.getCharSequence("sender");
      text=last.getCharSequence("text");
      if(sender!=null&&title!=null&&!title.toString().equals(sender.toString())&&x.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION))text=sender+": "+text;
    }
    if(text==null)text=x.getCharSequence(Notification.EXTRA_BIG_TEXT);
    if(text==null)text=x.getCharSequence(Notification.EXTRA_TEXT);
    note.title=clean(title,120);note.text=clean(text,400);
    if(note.title.isEmpty()&&note.text.isEmpty())return false;
    Icon large=n.getLargeIcon();note.largeIcon=large;
    Note previous=notes.remove(note.key);
    notes.put(note.key,note);
    // Keep the most recent 40, newest last in the map.
    while(notes.size()>40){Iterator<String> i=notes.keySet().iterator();i.next();i.remove();}
    // Promotions are kept in the feed (folded) but never announce themselves on the island or the edge.
    if(arriving&&!note.promo()&&(previous==null||!previous.text.equals(note.text))){lastArrival=SystemClock.uptimeMillis();lastArrivalKey=note.key;}
    return true;
  }

  static String clean(CharSequence c,int max){
    if(c==null)return "";
    String s=c.toString().replaceAll("[\\p{Cntrl}&&[^\\n]]","").replace('\n',' ').trim();
    return s.length()>max?s.substring(0,max).trim()+"…":s;
  }

  final HashMap<String,String> labels=new HashMap<>();
  String label(String pkg){
    String l=labels.get(pkg);
    if(l==null){
      try{PackageManager pm=app.getPackageManager();l=pm.getApplicationLabel(pm.getApplicationInfo(pkg,0)).toString();}catch(Exception e){l=pkg;}
      labels.put(pkg,l);
    }
    return l;
  }

  /** Newest first. */
  List<Note> recent(){ArrayList<Note> list=new ArrayList<>(notes.values());list.sort((a,b)->Long.compare(b.time,a.time));return list;}
  /** The newest notification that is news (promotions excluded). */
  Note latest(){Note best=null;for(Note n:notes.values())if(!n.promo()&&(best==null||n.time>best.time))best=n;return best;}
  Note latestFrom(String pkg){Note best=null;for(Note n:notes.values())if(n.pkg.equals(pkg)&&(best==null||n.time>best.time))best=n;return best;}
  boolean freshArrival(long withinMs){return SystemClock.uptimeMillis()-lastArrival<withinMs;}

  /** Opens exactly what the notification opens, as if tapped in the shade. */
  /** Fires any PendingIntent the way the shade would (used for activities and call buttons). */
  boolean fire(PendingIntent pi,android.app.Activity from){
    if(pi==null)return false;
    try{ActivityOptions o=ActivityOptions.makeBasic();if(Build.VERSION.SDK_INT>=36)o.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE);else if(Build.VERSION.SDK_INT>=34)o.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);pi.send(from==null?app:from,0,null,null,null,null,o.toBundle());return true;}catch(Exception e){return false;}
  }

  /**
   * Press one of a notification's own buttons from Home (Allow, Approve, Mark done, …), exactly as if you'd tapped it
   * in the shade. A Reply-style button takes your typed text the way the shade's inline reply does.
   */
  boolean act(Note n,Notification.Action a,String reply,android.app.Activity from){
    if(a==null||a.actionIntent==null)return false;
    try{
      Intent fill=null;
      android.app.RemoteInput[] inputs=a.getRemoteInputs();
      if(inputs!=null&&inputs.length>0){
        if(reply==null)return false;
        fill=new Intent();Bundle results=new Bundle();for(android.app.RemoteInput in:inputs)results.putCharSequence(in.getResultKey(),reply);
        android.app.RemoteInput.addResultsToIntent(inputs,fill,results);
      }
      ActivityOptions o=ActivityOptions.makeBasic();
      if(Build.VERSION.SDK_INT>=34)o.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
      a.actionIntent.send(from,0,fill,null,null,null,o.toBundle());
      return true;
    }catch(Exception e){return false;}
  }
  static boolean needsReply(Notification.Action a){android.app.RemoteInput[] r=a.getRemoteInputs();return r!=null&&r.length>0;}

  boolean open(Note n,android.app.Activity from){
    if(n==null||n.intent==null)return false;
    try{
      ActivityOptions o=ActivityOptions.makeBasic();
      if(Build.VERSION.SDK_INT>=36)o.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE);
      else if(Build.VERSION.SDK_INT>=34)o.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
      if(Build.VERSION.SDK_INT>=33)o.setSplashScreenStyle(android.window.SplashScreen.SPLASH_SCREEN_STYLE_ICON);
      n.intent.send(from,0,null,null,null,null,o.toBundle());
      if(n.autoCancel)dismiss(n);
      return true;
    }catch(Exception e){return false;}
  }

  /** Current Do Not Disturb state (NotificationManager.INTERRUPTION_FILTER_*), or 0 if unknown. */
  int filter(){NotificationListenerServiceRef s=service;if(s==null)return 0;try{return s.filter();}catch(Exception e){return 0;}}
  void filter(int f){NotificationListenerServiceRef s=service;if(s!=null)try{s.filter(f);}catch(Exception ignored){}}
  void filterChanged(){emit(FOCUS);}

  void dismiss(Note n){NotificationListenerServiceRef s=service;if(s!=null&&n!=null)try{s.cancel(n.key);}catch(Exception ignored){}}

  // ---------------- Now playing ----------------

  void bindMedia(){
    MediaSessionManager msm=app.getSystemService(MediaSessionManager.class);ComponentName me=new ComponentName(app,AssistantNotifications.class);
    try{
      // Ask for the list first: without access it throws before anything is registered, so nothing is left half-bound.
      List<MediaController> list=msm.getActiveSessions(me);
      if(sessions==null){msm.addOnActiveSessionsChangedListener(sessionsChanged,me,main);sessions=msm;}
      MediaController pick=null;
      for(MediaController m:list){PlaybackState st=m.getPlaybackState();if(st!=null&&st.getState()==PlaybackState.STATE_PLAYING){pick=m;break;}}
      // Nothing playing: stay with the session already shown rather than flipping to whichever is listed first.
      if(pick==null&&active!=null)for(MediaController m:list)if(m.getSessionToken().equals(active.getSessionToken())){pick=active;break;}
      if(pick==null&&!list.isEmpty())pick=list.get(0);
      if(active!=null&&(pick==null||!active.getSessionToken().equals(pick.getSessionToken()))){active.unregisterCallback(mediaCallback);active=null;}
      if(pick!=null&&active==null){active=pick;active.registerCallback(mediaCallback,main);}
    }catch(SecurityException notGranted){if(active!=null){try{active.unregisterCallback(mediaCallback);}catch(RuntimeException ignored){}active=null;}}
    readMedia();
  }
  void unbindMedia(){
    if(active!=null){try{active.unregisterCallback(mediaCallback);}catch(RuntimeException ignored){}active=null;}
    if(sessions!=null){try{sessions.removeOnActiveSessionsChangedListener(sessionsChanged);}catch(Exception ignored){}sessions=null;}
    media=null;
  }
  /** A cheap fingerprint of album art: its size and an 8×8 sample of its pixels (size alone for hardware bitmaps). */
  static int artSig(Bitmap b){
    if(b==null)return 0;int w=b.getWidth(),h=b.getHeight(),sig=w*31+h;
    try{
      if(b.isRecycled()||b.getConfig()==Bitmap.Config.HARDWARE||w<1||h<1)return sig;
      for(int y=0;y<8;y++)for(int x=0;x<8;x++)sig=sig*31+b.getPixel(x*(w-1)/7,y*(h-1)/7);
    }catch(RuntimeException unreadable){}
    return sig;
  }
  void readMedia(){
    Media m=null;MediaController c=active;
    if(c!=null){
      MediaMetadata meta=null;PlaybackState st=null;
      try{meta=c.getMetadata();st=c.getPlaybackState();}catch(RuntimeException deadSession){}
      int s=st==null?PlaybackState.STATE_NONE:st.getState();
      if(meta!=null&&s!=PlaybackState.STATE_NONE&&s!=PlaybackState.STATE_STOPPED&&s!=PlaybackState.STATE_ERROR){
        m=new Media();
        m.title=clean(meta.getString(MediaMetadata.METADATA_KEY_TITLE),90);
        m.artist=clean(meta.getString(MediaMetadata.METADATA_KEY_ARTIST),90);
        if(m.artist.isEmpty())m.artist=clean(meta.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST),90);
        m.album=clean(meta.getString(MediaMetadata.METADATA_KEY_ALBUM),90);
        m.state=s;m.playing=s==PlaybackState.STATE_PLAYING||s==PlaybackState.STATE_BUFFERING;m.actions=st.getActions();
        m.position=st.getPosition();m.positionUpdateTime=st.getLastPositionUpdateTime();m.speed=st.getPlaybackSpeed();
        m.duration=Math.max(0,meta.getLong(MediaMetadata.METADATA_KEY_DURATION));
        m.pkg=c.getPackageName();m.app=label(m.pkg);m.controller=c;
        try{m.sessionActivity=c.getSessionActivity();}catch(RuntimeException ignored){}
        Bitmap art=meta.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);if(art==null)art=meta.getBitmap(MediaMetadata.METADATA_KEY_ART);if(art==null)art=meta.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
        // Every metadata read decodes a new Bitmap. The same track keeps the first one, so art-keyed caches (blurred
        // backdrops, edge colours) stay warm and a playback-state change never looks like new art.
        Media was=media;
        // "The same art" means the same pixels (a sparse sample), not just the same size: a player that swaps a
        // placeholder for the real cover at the same size must still update every card.
        int sig=artSig(art);
        m.art=art!=null&&m.sameTrack(was)&&was.art!=null&&was.artSig==sig?was.art:art;m.artSig=sig;
        m.key=m.pkg+"|"+m.title+"|"+m.artist+"|"+m.album+"|"+m.duration+"|"+s+"|"+m.actions+"|"+(art==null?"-":Integer.toHexString(sig));
        if(m.title.isEmpty())m=null;
      }
    }
    Media was=media;
    if(m!=null&&was!=null&&m.key.equals(was.key)){
      // Same thing playing: only the clock moved (seek, buffering resume, a republished position). No emit.
      was.position=m.position;was.positionUpdateTime=m.positionUpdateTime;was.speed=m.speed;was.controller=m.controller;was.sessionActivity=m.sessionActivity;return;
    }
    media=m;if(m!=null)lastPkg=m.pkg;
    if(was!=null||m!=null)emit(MEDIA);
  }
  Media media(){return media;}

  // ---------------- One way to control what's playing ----------------
  // Every surface (stack card, Today, island, Control Center, edge, watch, Drive) goes through here. With no controller
  // (access off, or no session) play/pause/next/previous become media keys, which need no permission and reach the
  // session Android routes media buttons to (the last player). Glint never opens a MediaSession of its own: an active
  // one would take the media buttons, steering-wheel keys included, away from the real player.

  MediaController controller(){Media m=media;return m!=null&&m.controller!=null?m.controller:active;}
  boolean hasController(){return controller()!=null;}
  long actions(){Media m=media;if(m!=null)return m.actions;MediaController c=active;try{PlaybackState st=c==null?null:c.getPlaybackState();return st==null?0:st.getActions();}catch(RuntimeException e){return 0;}}
  boolean canSkipNext(){return (actions()&PlaybackState.ACTION_SKIP_TO_NEXT)!=0;}
  boolean canSkipPrevious(){return (actions()&PlaybackState.ACTION_SKIP_TO_PREVIOUS)!=0;}
  boolean canSeek(){Media m=media;return m!=null&&m.canSeek();}
  boolean playing(){Media m=media;return m!=null&&m.playing;}

  boolean play(){MediaController c=controller();if(c==null)return key(android.view.KeyEvent.KEYCODE_MEDIA_PLAY);try{c.getTransportControls().play();return true;}catch(RuntimeException dead){return key(android.view.KeyEvent.KEYCODE_MEDIA_PLAY);}}
  boolean pause(){MediaController c=controller();if(c==null)return key(android.view.KeyEvent.KEYCODE_MEDIA_PAUSE);try{c.getTransportControls().pause();return true;}catch(RuntimeException dead){return key(android.view.KeyEvent.KEYCODE_MEDIA_PAUSE);}}
  boolean toggle(){if(controller()==null)return key(android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);return playing()?pause():play();}
  boolean next(){MediaController c=controller();if(c==null)return key(android.view.KeyEvent.KEYCODE_MEDIA_NEXT);if(!canSkipNext())return false;try{c.getTransportControls().skipToNext();return true;}catch(RuntimeException dead){return false;}}
  boolean previous(){MediaController c=controller();if(c==null)return key(android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS);if(!canSkipPrevious())return false;try{c.getTransportControls().skipToPrevious();return true;}catch(RuntimeException dead){return false;}}
  boolean seekTo(long ms){
    Media m=media;MediaController c=controller();if(c==null||m==null||!m.canSeek())return false;
    long to=Math.max(0,Math.min(m.duration,ms));
    try{c.getTransportControls().seekTo(to);}catch(RuntimeException dead){return false;}
    m.position=to;m.positionUpdateTime=SystemClock.elapsedRealtime();   // the bar lands where you let go, not where it was
    return true;
  }
  /** "play", "pause", "toggle", "next", "prev"/"previous": for surfaces that pass the control as a word. */
  boolean control(String what){
    switch(what==null?"":what){case "play":return play();case "pause":return pause();case "next":return next();case "prev":case "previous":return previous();default:return toggle();}
  }
  /** A key press and release to the system's media-button session, exactly like a headset or steering-wheel button. */
  boolean key(int code){
    try{android.media.AudioManager am=app.getSystemService(android.media.AudioManager.class);long t=SystemClock.uptimeMillis();
      am.dispatchMediaKeyEvent(new android.view.KeyEvent(t,t,android.view.KeyEvent.ACTION_DOWN,code,0));
      am.dispatchMediaKeyEvent(new android.view.KeyEvent(t,t,android.view.KeyEvent.ACTION_UP,code,0));return true;}catch(RuntimeException e){return false;}
  }
  /** Opens the player the way its own notification would (its session activity). False if it has none. */
  boolean openPlayer(android.app.Activity from){Media m=media;return m!=null&&m.sessionActivity!=null&&fire(m.sessionActivity,from);}
}
