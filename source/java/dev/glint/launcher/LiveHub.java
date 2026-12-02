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

  static final class Media {
    String title="",artist="",app="",pkg="";Bitmap art;boolean playing;MediaController controller;long position,duration;
  }

  private static LiveHub instance;
  static synchronized LiveHub get(Context c){if(instance==null)instance=new LiveHub(c.getApplicationContext());return instance;}

  final Context app;final Handler main=new Handler(Looper.getMainLooper());
  final ArrayList<Listener> listeners=new ArrayList<>();
  final LinkedHashMap<String,Note> notes=new LinkedHashMap<>();
  volatile NotificationListenerServiceRef service;
  Media media;
  long lastArrival;String lastArrivalKey="";
  MediaSessionManager sessions;MediaController active;
  final MediaController.Callback mediaCallback=new MediaController.Callback(){
    @Override public void onPlaybackStateChanged(PlaybackState state){readMedia();}
    @Override public void onMetadataChanged(MediaMetadata m){readMedia();}
    @Override public void onSessionDestroyed(){readMedia();}
  };
  final MediaSessionManager.OnActiveSessionsChangedListener sessionsChanged=list->main.post(this::bindMedia);

  interface NotificationListenerServiceRef{void cancel(String key);StatusBarNotification[] active();int filter();void filter(int f);}

  private LiveHub(Context c){app=c;}

  void add(Listener l){if(!listeners.contains(l))listeners.add(l);}
  void remove(Listener l){listeners.remove(l);}
  void emit(int what){main.post(()->{for(Listener l:new ArrayList<>(listeners))l.onLive(what);});}

  // ---------------- Notification access ----------------

  boolean accessGranted(){
    String flat=android.provider.Settings.Secure.getString(app.getContentResolver(),"enabled_notification_listeners");
    return flat!=null&&flat.contains(app.getPackageName()+"/");
  }

  void connected(NotificationListenerServiceRef ref){
    service=ref;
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
  void disconnected(){service=null;main.postDelayed(this::ensureBound,1500);main.post(()->{unbindMedia();if(!accessGranted())notes.clear();emit(ACCESS|NOTES|AGENTS);});}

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
    try{
      if(sessions==null){sessions=app.getSystemService(MediaSessionManager.class);sessions.addOnActiveSessionsChangedListener(sessionsChanged,new ComponentName(app,AssistantNotifications.class),main);}
      List<MediaController> list=sessions.getActiveSessions(new ComponentName(app,AssistantNotifications.class));
      MediaController pick=null;
      for(MediaController m:list){PlaybackState st=m.getPlaybackState();if(st!=null&&st.getState()==PlaybackState.STATE_PLAYING){pick=m;break;}}
      if(pick==null&&!list.isEmpty())pick=list.get(0);
      if(active!=null&&(pick==null||!active.getSessionToken().equals(pick.getSessionToken()))){active.unregisterCallback(mediaCallback);active=null;}
      if(pick!=null&&active==null){active=pick;active.registerCallback(mediaCallback,main);}
    }catch(SecurityException notGranted){active=null;}
    readMedia();
  }
  void unbindMedia(){
    if(active!=null){active.unregisterCallback(mediaCallback);active=null;}
    if(sessions!=null){try{sessions.removeOnActiveSessionsChangedListener(sessionsChanged);}catch(Exception ignored){}sessions=null;}
    media=null;
  }
  void readMedia(){
    Media m=null;
    if(active!=null){
      MediaMetadata meta=active.getMetadata();PlaybackState st=active.getPlaybackState();
      if(meta!=null&&st!=null&&st.getState()!=PlaybackState.STATE_NONE&&st.getState()!=PlaybackState.STATE_STOPPED&&st.getState()!=PlaybackState.STATE_ERROR){
        m=new Media();
        m.title=clean(meta.getString(MediaMetadata.METADATA_KEY_TITLE),90);
        m.artist=clean(meta.getString(MediaMetadata.METADATA_KEY_ARTIST),90);
        if(m.artist.isEmpty())m.artist=clean(meta.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST),90);
        m.art=meta.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);if(m.art==null)m.art=meta.getBitmap(MediaMetadata.METADATA_KEY_ART);
        m.playing=st.getState()==PlaybackState.STATE_PLAYING||st.getState()==PlaybackState.STATE_BUFFERING;
        m.pkg=active.getPackageName();m.app=label(m.pkg);m.controller=active;
        m.duration=meta.getLong(MediaMetadata.METADATA_KEY_DURATION);m.position=st.getPosition();
        if(m.title.isEmpty())m=null;
      }
    }
    boolean changed=(media==null)!=(m==null)||m!=null&&(!m.title.equals(media.title)||m.playing!=media.playing||m.art!=media.art);
    media=m;
    if(changed)emit(MEDIA);
  }
  Media media(){return media;}
}
