package dev.glint.launcher;

import android.Manifest;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import android.provider.CalendarContract;
import android.provider.CalendarContract.*;
import java.text.SimpleDateFormat;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

/**
 * Calendar's data: the calendars and event instances in Android's calendar provider (CalendarContract), cached by
 * month and refreshed live through a ContentObserver; plus every write the app makes.
 *
 * Writes go through the ordinary (non-sync-adapter) URIs, so the provider marks each changed row DIRTY (or DELETED)
 * and the calendar's own sync adapter (Google, Samsung, DAVx5…) uploads it. Glint's own iCloud mirror (ICloudSync) is
 * one-way and read-only by design: rows edited on the phone are restored from iCloud on its next sync, and rows added
 * to its calendars are removed. So its calendars are never offered as writable here (they are also stored with
 * CAL_ACCESS_READ), rather than letting a change appear to save and then vanish.
 */
final class CalStore {
  interface Listener{void calChanged();}
  interface Done{void done(String error);}

  static final class Cal {
    long id;String name="",account="",type="",owner="";int color,access;boolean providerVisible,primary;
    boolean mirror(){return ICloudSync.TYPE.equals(type);}
    boolean writable(){return access>=Calendars.CAL_ACCESS_CONTRIBUTOR&&!mirror();}
    /** The account heading in the calendars list. */
    String source(){
      String a=account.toLowerCase(Locale.ROOT);
      if(mirror())return "iCloud";
      if(type.startsWith("bitfire.at.davdroid")||type.contains("davx5"))return a.contains("icloud")||a.contains("me.com")||a.contains("mac.com")?"iCloud (DAVx5)":"CalDAV";
      if(type.equals("com.google"))return "Google";
      if(type.equals(CalendarContract.ACCOUNT_TYPE_LOCAL)||type.contains("local")||type.contains("osp")||type.contains("samsung"))return "On My Phone";
      if(type.contains("exchange")||type.contains("outlook"))return "Exchange";
      return "Other";
    }
  }
  static final class Ev {
    long id,begin,end,cal;boolean allDay,recurring,invited,tentative;String title="",location="",rrule;int color;
    int startDay,endDay,startMin,endMin;   // local days (epoch days, inclusive) and minutes of the day
    boolean timedOn(int d){int a=d==startDay?startMin:0,b=d==endDay?endMin:1440;return !allDay&&!(a==0&&b==1440);}
    int from(int d){return d==startDay?startMin:0;}
    int to(int d){return d==endDay?endMin:1440;}
    String key(){return id+"@"+begin;}
  }
  static final class Detail {
    long id,cal,dtstart,dtend,originalId;boolean allDay;String title="",location="",notes="",rrule,rdate,tz,duration,organizer="";int selfStatus,availability,status;
    final ArrayList<Integer> alarms=new ArrayList<>();final ArrayList<String> attendees=new ArrayList<>();
  }
  /** What the New/Edit Event sheet edits. Times are local; for all-day events start/end are the first and last day's midnights. */
  static final class Draft {
    long eventId=-1,cal=-1,start,end;boolean allDay;String title="",location="",notes="",rrule;int alert=-1000;   // -1000 = none
    // For an existing event:
    long instanceBegin,masterDtstart;int instanceStartDay,origAlert=-1000;boolean masterAllDay,wasRecurring;String originalRrule;long originalCal=-1;
    Draft copy(){Draft d=new Draft();d.eventId=eventId;d.cal=cal;d.start=start;d.end=end;d.allDay=allDay;d.title=title;d.location=location;d.notes=notes;d.rrule=rrule;d.alert=alert;
      d.instanceBegin=instanceBegin;d.masterDtstart=masterDtstart;d.origAlert=origAlert;d.instanceStartDay=instanceStartDay;d.masterAllDay=masterAllDay;d.wasRecurring=wasRecurring;d.originalRrule=originalRrule;d.originalCal=originalCal;return d;}
    boolean same(Draft o){return o!=null&&cal==o.cal&&start==o.start&&end==o.end&&allDay==o.allDay&&title.equals(o.title)&&location.equals(o.location)&&notes.equals(o.notes)&&Objects.equals(rrule,o.rrule)&&alert==o.alert;}
  }
  static final int ALL=0,THIS=1,FUTURE=2;

  // ---------------------------------------------------------------------------------------------------------------
  private static CalStore instance;
  static CalStore get(Context c){if(instance==null)instance=new CalStore(c.getApplicationContext());return instance;}

  final Context c;final Handler main=new Handler(Looper.getMainLooper());
  final ExecutorService io=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"Glint calendar");t.setPriority(Thread.NORM_PRIORITY-1);return t;});
  final ArrayList<Listener> listeners=new ArrayList<>();
  volatile List<Cal> calendars=new ArrayList<>();final HashMap<Long,Cal> byId=new HashMap<>();
  final HashMap<Integer,ArrayList<Ev>> days=new HashMap<>();final HashSet<Integer> loaded=new HashSet<>(),loading=new HashSet<>();
  final HashMap<Integer,ArrayList<Ev>> visibleCache=new HashMap<>();
  final SharedPreferences prefs;int generation;ContentObserver observer;
  static final ArrayList<Ev> NONE=new ArrayList<>();

  CalStore(Context c){this.c=c;prefs=c.getSharedPreferences("cal_app",0);}

  boolean canRead(){return c.checkSelfPermission(Manifest.permission.READ_CALENDAR)==PackageManager.PERMISSION_GRANTED;}
  boolean canWrite(){return c.checkSelfPermission(Manifest.permission.WRITE_CALENDAR)==PackageManager.PERMISSION_GRANTED;}

  void listen(Listener l){if(!listeners.contains(l))listeners.add(l);start();}
  void unlisten(Listener l){listeners.remove(l);if(listeners.isEmpty())stop();}
  void notifyChanged(){visibleCache.clear();for(Listener l:new ArrayList<>(listeners))l.calChanged();}

  final Runnable reload=this::reloadAll;
  void start(){
    if(observer==null&&canRead()){
      observer=new ContentObserver(main){@Override public void onChange(boolean self){main.removeCallbacks(reload);main.postDelayed(reload,250);}};
      try{c.getContentResolver().registerContentObserver(CalendarContract.CONTENT_URI,true,observer);}catch(Exception e){observer=null;}
      reloadAll();
    }
  }
  void stop(){if(observer!=null){try{c.getContentResolver().unregisterContentObserver(observer);}catch(Exception ignored){}observer=null;}}
  /** Something changed in the provider (or permission arrived): refresh calendars and every month already shown. */
  void reloadAll(){
    if(!canRead())return;
    generation++;final int gen=generation;
    final ArrayList<Integer> months=new ArrayList<>(loaded);loading.clear();
    io.execute(()->{
      List<Cal> cals=queryCalendars();
      main.post(()->{if(gen!=generation)return;calendars=cals;byId.clear();for(Cal x:cals)byId.put(x.id,x);notifyChanged();});
      for(int m:months)loadMonthNow(m,gen);
    });
    if(observer==null)start();
  }

  // ---------------------------------------------------------------------------------------------------------------
  // Calendars and per-app visibility (like iPhone, hiding a calendar here doesn't hide it in other apps).
  List<Cal> queryCalendars(){
    List<Cal> out=queryCalendars(true);
    return out!=null?out:(out=queryCalendars(false))!=null?out:new ArrayList<>();
  }
  /** withPrimary=false is the fallback for a provider that doesn't know IS_PRIMARY. */
  List<Cal> queryCalendars(boolean withPrimary){
    ArrayList<Cal> out=new ArrayList<>();
    String[] cols={Calendars._ID,Calendars.CALENDAR_DISPLAY_NAME,Calendars.CALENDAR_COLOR,Calendars.ACCOUNT_NAME,Calendars.ACCOUNT_TYPE,Calendars.CALENDAR_ACCESS_LEVEL,Calendars.VISIBLE,Calendars.OWNER_ACCOUNT,withPrimary?Calendars.IS_PRIMARY:Calendars._ID};
    try(Cursor q=c.getContentResolver().query(Calendars.CONTENT_URI,cols,null,null,Calendars.ACCOUNT_TYPE+","+Calendars.ACCOUNT_NAME+","+Calendars.CALENDAR_DISPLAY_NAME)){
      while(q!=null&&q.moveToNext()){
        Cal x=new Cal();x.id=q.getLong(0);x.name=s(q,1);x.color=q.getInt(2)|0xFF000000;x.account=s(q,3);x.type=s(q,4);x.access=q.getInt(5);x.providerVisible=q.getInt(6)!=0;
        x.owner=s(q,7);x.primary=withPrimary?!q.isNull(8)&&q.getInt(8)!=0:x.owner.equalsIgnoreCase(x.account);if(x.name.isEmpty())x.name=x.account.isEmpty()?"Calendar":x.account;out.add(x);
      }
    }catch(IllegalArgumentException e){return null;}
    catch(Exception ignored){}
    return out;
  }
  boolean shown(long cal){String k="v_"+cal;if(prefs.contains(k))return prefs.getBoolean(k,true);Cal x=byId.get(cal);return x==null||x.providerVisible;}
  void setShown(long cal,boolean on){prefs.edit().putBoolean("v_"+cal,on).apply();notifyChanged();}
  Cal cal(long id){return byId.get(id);}
  List<Cal> writable(){ArrayList<Cal> w=new ArrayList<>();for(Cal x:calendars)if(x.writable())w.add(x);return w;}
  /** Where new events go: the last calendar used, else the primary writable one. */
  Cal defaultCal(){
    long last=prefs.getLong("default_cal",-1);Cal best=null;
    for(Cal x:calendars){if(!x.writable())continue;if(x.id==last)return x;if(best==null||(x.primary&&!best.primary&&shown(x.id))||(!shown(best.id)&&shown(x.id)))best=x;}
    return best;
  }
  void rememberCal(long id){prefs.edit().putLong("default_cal",id).apply();}

  // ---------------------------------------------------------------------------------------------------------------
  // Instances, cached by month
  static int monthOf(int day){LocalDate d=LocalDate.ofEpochDay(day);return d.getYear()*12+d.getMonthValue()-1;}
  static int firstDay(int month){return (int)LocalDate.of(Math.floorDiv(month,12),Math.floorMod(month,12)+1,1).toEpochDay();}
  static int monthDays(int month){return LocalDate.of(Math.floorDiv(month,12),Math.floorMod(month,12)+1,1).lengthOfMonth();}

  /** Visible events on a day (all-day first, then by start), or an empty list while the month loads. */
  List<Ev> day(int d){
    ArrayList<Ev> v=visibleCache.get(d);if(v!=null)return v;
    int m=monthOf(d);if(!loaded.contains(m)){ensureMonth(m);return NONE;}
    ArrayList<Ev> all=days.get(d);if(all==null||all.isEmpty())return NONE;
    v=new ArrayList<>();for(Ev e:all)if(shown(e.cal))v.add(e);visibleCache.put(d,v);return v;
  }
  boolean isLoaded(int day){return loaded.contains(monthOf(day));}
  void ensureDays(int from,int to){for(int m=monthOf(from);m<=monthOf(to);m++)ensureMonth(m);}
  void ensureMonth(int m){
    if(loaded.contains(m)||loading.contains(m)||!canRead())return;loading.add(m);final int gen=generation;
    io.execute(()->loadMonthNow(m,gen));
  }
  void loadMonthNow(int m,int gen){
    int first=firstDay(m),last=first+monthDays(m)-1;
    ZoneId zone=ZoneId.systemDefault();
    long begin=LocalDate.ofEpochDay(first-1).atStartOfDay(zone).toInstant().toEpochMilli(),end=LocalDate.ofEpochDay(last+2).atStartOfDay(zone).toInstant().toEpochMilli();
    HashMap<Integer,ArrayList<Ev>> out=new HashMap<>();
    for(Ev e:queryInstances(begin,end,null,zone)){
      for(int d=Math.max(first,e.startDay);d<=Math.min(last,e.endDay);d++){out.computeIfAbsent(d,k->new ArrayList<>()).add(e);}
    }
    for(ArrayList<Ev> l:out.values())l.sort(ORDER);
    main.post(()->{
      if(gen!=generation){loading.remove(m);return;}
      for(int d=first;d<=last;d++){ArrayList<Ev> l=out.get(d);if(l==null)days.remove(d);else days.put(d,l);}
      loaded.add(m);loading.remove(m);notifyChanged();
    });
  }
  static final Comparator<Ev> ORDER=(a,b)->{
    boolean aa=a.allDay||(a.startMin==0&&a.endMin==1440&&a.startDay!=a.endDay),bb=b.allDay||(b.startMin==0&&b.endMin==1440&&b.startDay!=b.endDay);
    if(a.allDay!=b.allDay)return a.allDay?-1:1;
    int k=Long.compare(a.begin,b.begin);if(k!=0)return k;k=Long.compare(b.end-b.begin,a.end-a.begin);if(k!=0)return k;return a.title.compareToIgnoreCase(b.title);
  };

  static final String[] INSTANCE_COLS={Instances.EVENT_ID,Instances.BEGIN,Instances.END,Instances.ALL_DAY,Instances.TITLE,Instances.EVENT_LOCATION,Instances.CALENDAR_ID,
    Instances.DISPLAY_COLOR,Instances.RRULE,Instances.RDATE,Instances.SELF_ATTENDEE_STATUS,Instances.STATUS};
  /** Instances overlapping [begin,end), optionally matching a search. Declined and cancelled ones are left out. */
  List<Ev> queryInstances(long begin,long end,String search,ZoneId zone){
    ArrayList<Ev> out=new ArrayList<>();if(!canRead())return out;
    Uri.Builder b=(search==null?Instances.CONTENT_URI:Instances.CONTENT_SEARCH_URI).buildUpon();ContentUris.appendId(b,begin);ContentUris.appendId(b,end);if(search!=null)b.appendPath(search);
    try(Cursor q=c.getContentResolver().query(b.build(),INSTANCE_COLS,null,null,Instances.BEGIN+" ASC")){
      while(q!=null&&q.moveToNext()){
        if(q.getInt(10)==Attendees.ATTENDEE_STATUS_DECLINED||(!q.isNull(11)&&q.getInt(11)==Events.STATUS_CANCELED))continue;
        Ev e=new Ev();e.id=q.getLong(0);e.begin=q.getLong(1);e.end=Math.max(e.begin,q.getLong(2));e.allDay=q.getInt(3)!=0;e.title=s(q,4).trim();e.location=s(q,5).trim();e.cal=q.getLong(6);
        e.color=q.getInt(7)|0xFF000000;e.rrule=q.isNull(8)?null:q.getString(8);e.recurring=(e.rrule!=null&&!e.rrule.isEmpty())||(!q.isNull(9)&&!q.getString(9).isEmpty());
        e.invited=q.getInt(10)==Attendees.ATTENDEE_STATUS_INVITED;e.tentative=!q.isNull(11)&&q.getInt(11)==Events.STATUS_TENTATIVE;
        if(e.title.isEmpty())e.title="New Event";
        place(e,zone);out.add(e);
      }
    }catch(Exception ignored){}
    return out;
  }
  static void place(Ev e,ZoneId zone){
    if(e.allDay){e.startDay=(int)Math.floorDiv(e.begin,86400000L);e.endDay=Math.max(e.startDay,(int)Math.floorDiv(e.end,86400000L)-1);e.startMin=0;e.endMin=1440;return;}
    ZonedDateTime a=Instant.ofEpochMilli(e.begin).atZone(zone),z=Instant.ofEpochMilli(e.end).atZone(zone);
    e.startDay=(int)a.toLocalDate().toEpochDay();e.startMin=a.getHour()*60+a.getMinute();
    e.endDay=(int)z.toLocalDate().toEpochDay();e.endMin=z.getHour()*60+z.getMinute();
    if(e.endMin==0&&e.endDay>e.startDay){e.endDay--;e.endMin=1440;}
    if(e.endDay<e.startDay){e.endDay=e.startDay;e.endMin=e.startMin;}
  }

  /** Searches title, location, notes and guests over three years around today; results by start time. */
  void search(String text,java.util.function.Consumer<List<Ev>> done){
    final int gen=++searchGen;
    io.execute(()->{
      long now=System.currentTimeMillis();List<Ev> r=queryInstances(now-400*86400000L,now+800*86400000L,text,ZoneId.systemDefault());
      main.post(()->{if(gen!=searchGen)return;ArrayList<Ev> v=new ArrayList<>();for(Ev e:r)if(shown(e.cal))v.add(e);done.accept(v);});
    });
  }
  volatile int searchGen;

  // ---------------------------------------------------------------------------------------------------------------
  // One event, for the detail page and the editor
  void detail(long id,java.util.function.Consumer<Detail> done){io.execute(()->{Detail d=detailNow(id);main.post(()->done.accept(d));});}
  Detail detailNow(long id){
    String[] cols={Events._ID,Events.CALENDAR_ID,Events.TITLE,Events.EVENT_LOCATION,Events.DESCRIPTION,Events.DTSTART,Events.DTEND,Events.ALL_DAY,Events.RRULE,Events.RDATE,Events.EVENT_TIMEZONE,
      Events.DURATION,Events.ORGANIZER,Events.SELF_ATTENDEE_STATUS,Events.AVAILABILITY,Events.STATUS,Events.ORIGINAL_ID};
    try(Cursor q=c.getContentResolver().query(ContentUris.withAppendedId(Events.CONTENT_URI,id),cols,null,null,null)){
      if(q==null||!q.moveToFirst())return null;
      Detail d=new Detail();d.id=q.getLong(0);d.cal=q.getLong(1);d.title=s(q,2);d.location=s(q,3);d.notes=s(q,4);d.dtstart=q.getLong(5);d.dtend=q.isNull(6)?0:q.getLong(6);d.allDay=q.getInt(7)!=0;
      d.rrule=q.isNull(8)||q.getString(8).isEmpty()?null:q.getString(8);d.rdate=q.isNull(9)?null:q.getString(9);d.tz=s(q,10);d.duration=q.isNull(11)?null:q.getString(11);
      d.organizer=s(q,12);d.selfStatus=q.getInt(13);d.availability=q.getInt(14);d.status=q.isNull(15)?0:q.getInt(15);d.originalId=q.isNull(16)?0:q.getLong(16);
      try(Cursor r=c.getContentResolver().query(Reminders.CONTENT_URI,new String[]{Reminders.MINUTES},Reminders.EVENT_ID+"=?",new String[]{String.valueOf(id)},Reminders.MINUTES)){while(r!=null&&r.moveToNext())d.alarms.add(r.getInt(0));}catch(Exception ignored){}
      try(Cursor a=c.getContentResolver().query(Attendees.CONTENT_URI,new String[]{Attendees.ATTENDEE_NAME,Attendees.ATTENDEE_EMAIL,Attendees.ATTENDEE_RELATIONSHIP},Attendees.EVENT_ID+"=?",new String[]{String.valueOf(id)},null)){
        while(a!=null&&a.moveToNext()){if(a.getInt(2)==Attendees.RELATIONSHIP_ORGANIZER)continue;String n=s(a,0).isEmpty()?s(a,1):s(a,0);if(!n.isEmpty()&&!n.equalsIgnoreCase(d.organizer))d.attendees.add(n);}
      }catch(Exception ignored){}
      return d;
    }catch(Exception e){return null;}
  }
  /** A draft for editing this occurrence (times are the occurrence's). */
  static Draft draftOf(Detail d,Ev ev){
    Draft r=new Draft();r.eventId=d.id;r.cal=d.cal;r.originalCal=d.cal;r.title=d.title;r.location=d.location;r.notes=d.notes;r.allDay=d.allDay;r.rrule=d.rrule;r.originalRrule=d.rrule;
    r.wasRecurring=d.rrule!=null||(d.rdate!=null&&!d.rdate.isEmpty());r.masterDtstart=d.dtstart;r.masterAllDay=d.allDay;
    r.alert=d.alarms.isEmpty()?-1000:d.alarms.get(0);r.origAlert=r.alert;
    long begin=ev!=null?ev.begin:d.dtstart,end=ev!=null?ev.end:(d.dtend>0?d.dtend:d.dtstart+durationMs(d.duration));
    r.instanceBegin=begin;
    if(d.allDay){int a=(int)Math.floorDiv(begin,86400000L),z=Math.max(a,(int)Math.floorDiv(end,86400000L)-1);r.start=dayStart(a);r.end=dayStart(z);r.instanceStartDay=a;}
    else{r.start=begin;r.end=end;r.instanceStartDay=dayOf(begin);}
    return r;
  }

  // ---------------------------------------------------------------------------------------------------------------
  // Writes. Each runs off the main thread; done gets null or a sentence for the owner.
  String readOnly(long cal){Cal x=byId.get(cal);return x!=null&&!x.writable()?"“"+x.name+"” is read-only on this phone.":null;}
  void save(Draft d,int scope,Done done){String ro=readOnly(d.cal);if(ro==null)ro=readOnly(d.originalCal);if(ro!=null){done.done(ro);return;}io.execute(()->{String e=saveNow(d,scope);main.post(()->done.done(e));});}
  void delete(Draft d,int scope,Done done){String ro=readOnly(d.originalCal);if(ro!=null){done.done(ro);return;}io.execute(()->{String e=deleteNow(d,scope);main.post(()->done.done(e));});}
  /** Moves one occurrence to new times (Day view drag). */
  void move(Ev ev,long begin,long end,int scope,Done done){
    String ro=readOnly(ev.cal);if(ro!=null){done.done(ro);return;}
    io.execute(()->{
      Detail det=detailNow(ev.id);String err;
      if(det==null)err="This event no longer exists.";
      else{Draft d=draftOf(det,ev);d.start=begin;d.end=end;err=saveNow(d,scope);}
      String fe=err;main.post(()->done.done(fe));
    });
  }

  String saveNow(Draft d,int scope){
    if(!canWrite())return "Glint needs permission to change your calendars.";
    ContentResolver r=c.getContentResolver();
    try{
      if(d.eventId<0){
        Uri u=r.insert(Events.CONTENT_URI,values(d,d.rrule,d.allDay?utcMidnight(dayOf(d.start)):d.start));
        if(u==null)return "The calendar didn't accept the event.";
        setAlert(ContentUris.parseId(u),d.alert);rememberCal(d.cal);return null;
      }
      boolean recurring=d.wasRecurring;
      boolean first=Math.abs(d.instanceBegin-d.masterDtstart)<1000;
      if(!recurring||scope==ALL||(scope==FUTURE&&first)){
        long dtstart=recurring?shiftedStart(d):(d.allDay?utcMidnight(dayOf(d.start)):d.start);
        String rule=d.rrule;if(recurring&&rule!=null&&rule.equals(d.originalRrule)){/* unchanged rule keeps COUNT/UNTIL */}
        ContentValues v=values(d,rule,dtstart);
        if(d.cal!=d.originalCal){
          // Moving between calendars: sync adapters expect a new event in the new calendar and a deletion in the old.
          Uri u=r.insert(Events.CONTENT_URI,v);if(u==null)return "The calendar didn't accept the event.";
          setAlert(ContentUris.parseId(u),d.alert);r.delete(ContentUris.withAppendedId(Events.CONTENT_URI,d.eventId),null,null);rememberCal(d.cal);return null;
        }
        v.remove(Events.CALENDAR_ID);
        if(d.alert==d.origAlert)v.remove(Events.HAS_ALARM);   // other alerts (a second one) stay as they are
        int n=r.update(ContentUris.withAppendedId(Events.CONTENT_URI,d.eventId),v,null,null);if(n<1)return "This event couldn't be saved.";
        if(d.alert!=d.origAlert)setAlert(d.eventId,d.alert);return null;
      }
      if(scope==THIS){
        ContentValues v=new ContentValues();
        v.put(Events.ORIGINAL_INSTANCE_TIME,d.instanceBegin);v.put(Events.ORIGINAL_ALL_DAY,d.masterAllDay?1:0);
        v.put(Events.TITLE,d.title);v.put(Events.EVENT_LOCATION,d.location);v.put(Events.DESCRIPTION,d.notes);v.put(Events.ALL_DAY,d.allDay?1:0);
        putTimes(v,d,d.allDay?utcMidnight(dayOf(d.start)):d.start,false);v.put(Events.STATUS,Events.STATUS_CONFIRMED);
        Uri u=r.insert(Uri.withAppendedPath(Events.CONTENT_EXCEPTION_URI,String.valueOf(d.eventId)),v);
        if(u==null)return "This occurrence couldn't be saved.";
        setAlert(ContentUris.parseId(u),d.alert);return null;
      }
      // This and future occurrences: end the series before this one, then start a new series here.
      String err=truncate(d);if(err!=null)return err;
      String rule=stripEnd(d.rrule,d.rrule!=null&&d.rrule.equals(d.originalRrule));
      Uri u=r.insert(Events.CONTENT_URI,values(d,rule,d.allDay?utcMidnight(dayOf(d.start)):d.start));
      if(u==null)return "The new events couldn't be saved.";
      setAlert(ContentUris.parseId(u),d.alert);return null;
    }catch(SecurityException e){return "Glint needs permission to change your calendars.";}
    catch(Exception e){android.util.Log.w("GlintCalendar","save failed",e);return "The calendar couldn't save this change.";}
  }

  String deleteNow(Draft d,int scope){
    if(!canWrite())return "Glint needs permission to change your calendars.";
    ContentResolver r=c.getContentResolver();
    try{
      boolean first=Math.abs(d.instanceBegin-d.masterDtstart)<1000;
      if(!d.wasRecurring||scope==ALL||(scope==FUTURE&&first)){r.delete(ContentUris.withAppendedId(Events.CONTENT_URI,d.eventId),null,null);return null;}
      if(scope==THIS){
        ContentValues v=new ContentValues();v.put(Events.ORIGINAL_INSTANCE_TIME,d.instanceBegin);v.put(Events.ORIGINAL_ALL_DAY,d.masterAllDay?1:0);v.put(Events.STATUS,Events.STATUS_CANCELED);
        Uri u=r.insert(Uri.withAppendedPath(Events.CONTENT_EXCEPTION_URI,String.valueOf(d.eventId)),v);return u==null?"This occurrence couldn't be deleted.":null;
      }
      return truncate(d);
    }catch(SecurityException e){return "Glint needs permission to change your calendars.";}
    catch(Exception e){android.util.Log.w("GlintCalendar","delete failed",e);return "The calendar couldn't delete this event.";}
  }

  /** Ends a series just before the given occurrence, and drops changed occurrences after it. */
  String truncate(Draft d){
    ContentResolver r=c.getContentResolver();
    String until;
    if(d.masterAllDay)until=new SimpleDateFormat("yyyyMMdd",Locale.ROOT){{setTimeZone(TimeZone.getTimeZone("UTC"));}}.format(new Date(d.instanceBegin-86400000L));
    else until=new SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'",Locale.ROOT){{setTimeZone(TimeZone.getTimeZone("UTC"));}}.format(new Date(d.instanceBegin-1000));
    String rule=stripEnd(d.originalRrule,false);if(rule==null)return "This repeating event can't be split.";
    ContentValues v=new ContentValues();v.put(Events.RRULE,rule+";UNTIL="+until);
    if(r.update(ContentUris.withAppendedId(Events.CONTENT_URI,d.eventId),v,null,null)<1)return "This repeating event couldn't be changed.";
    try{r.delete(Events.CONTENT_URI,Events.ORIGINAL_ID+"=? AND "+Events.ORIGINAL_INSTANCE_TIME+">=?",new String[]{String.valueOf(d.eventId),String.valueOf(d.instanceBegin)});}catch(Exception ignored){}
    return null;
  }
  /** Drops UNTIL (and COUNT) from a rule; keepUntil keeps an UNTIL the owner set. */
  static String stripEnd(String rule,boolean keepUntil){
    if(rule==null)return null;StringBuilder b=new StringBuilder();
    for(String part:rule.split(";")){String u=part.toUpperCase(Locale.ROOT);if(u.startsWith("COUNT=")||(!keepUntil&&u.startsWith("UNTIL="))||part.isEmpty())continue;if(b.length()>0)b.append(';');b.append(part);}
    return b.length()==0?null:b.toString();
  }
  /** Where the whole series starts when one occurrence moves by some days and to a new time of day. */
  static long shiftedStart(Draft d){
    int base=d.masterAllDay?(int)Math.floorDiv(d.masterDtstart,86400000L):dayOf(d.masterDtstart);
    int shift=dayOf(d.start)-d.instanceStartDay;
    return d.allDay?utcMidnight(base+shift):at(base+shift,minuteOf(d.start));
  }
  ContentValues values(Draft d,String rule,long dtstart){
    ContentValues v=new ContentValues();
    v.put(Events.CALENDAR_ID,d.cal);v.put(Events.TITLE,d.title);v.put(Events.EVENT_LOCATION,d.location);v.put(Events.DESCRIPTION,d.notes);v.put(Events.ALL_DAY,d.allDay?1:0);
    if(rule!=null){
      String tz=d.allDay?"UTC":TimeZone.getDefault().getID();
      v.put(Events.DTSTART,dtstart);v.put(Events.EVENT_TIMEZONE,tz);v.put(Events.RRULE,rule);v.putNull(Events.DTEND);
      if(d.allDay)v.put(Events.DURATION,"P"+(Math.max(0,dayOf(d.end)-dayOf(d.start))+1)+"D");else v.put(Events.DURATION,"P"+Math.max(0,(d.end-d.start)/1000)+"S");
    }else{
      putTimes(v,d,dtstart,true);v.putNull(Events.RRULE);v.putNull(Events.DURATION);v.putNull(Events.RDATE);v.putNull(Events.EXDATE);
    }
    v.put(Events.HAS_ALARM,d.alert!=-1000?1:0);
    return v;
  }
  static void putTimes(ContentValues v,Draft d,long dtstart,boolean endZone){
    String tz=d.allDay?"UTC":TimeZone.getDefault().getID();
    long end=d.allDay?utcMidnight(dayOf(d.end)+1):Math.max(d.end,d.start);
    v.put(Events.DTSTART,dtstart);v.put(Events.DTEND,end);v.put(Events.EVENT_TIMEZONE,tz);if(endZone)v.put(Events.EVENT_END_TIMEZONE,tz);
  }
  void setAlert(long event,int minutes){
    ContentResolver r=c.getContentResolver();
    try{r.delete(Reminders.CONTENT_URI,Reminders.EVENT_ID+"=?",new String[]{String.valueOf(event)});}catch(Exception ignored){}
    if(minutes==-1000)return;
    ContentValues v=new ContentValues();v.put(Reminders.EVENT_ID,event);v.put(Reminders.MINUTES,minutes);v.put(Reminders.METHOD,Reminders.METHOD_ALERT);
    try{r.insert(Reminders.CONTENT_URI,v);}catch(Exception ignored){}
  }

  // ---------------------------------------------------------------------------------------------------------------
  // Dates
  static ZoneId zone(){return ZoneId.systemDefault();}
  static int today(){return (int)LocalDate.now(zone()).toEpochDay();}
  static long dayStart(int d){return LocalDate.ofEpochDay(d).atStartOfDay(zone()).toInstant().toEpochMilli();}
  static int dayOf(long ms){return (int)Instant.ofEpochMilli(ms).atZone(zone()).toLocalDate().toEpochDay();}
  static int minuteOf(long ms){ZonedDateTime z=Instant.ofEpochMilli(ms).atZone(zone());return z.getHour()*60+z.getMinute();}
  static long at(int day,int minute){if(minute>=1440)return dayStart(day+minute/1440)+0;return LocalDateTime.of(LocalDate.ofEpochDay(day),LocalTime.of(minute/60,minute%60)).atZone(zone()).toInstant().toEpochMilli();}
  static long utcMidnight(int day){return day*86400000L;}
  static long durationMs(String dur){
    if(dur==null||dur.isEmpty())return 3600000L;
    try{boolean neg=dur.startsWith("-");String s=dur.replace("+","").replace("-","").toUpperCase(Locale.ROOT);if(!s.startsWith("P"))return 3600000L;s=s.substring(1);
      long ms=0;boolean time=false;StringBuilder n=new StringBuilder();
      for(char ch:s.toCharArray()){
        if(ch=='T'){time=true;continue;}if(Character.isDigit(ch)){n.append(ch);continue;}
        long v=n.length()==0?0:Long.parseLong(n.toString());n.setLength(0);
        switch(ch){case 'W':ms+=v*7*86400000L;break;case 'D':ms+=v*86400000L;break;case 'H':ms+=v*3600000L;break;case 'M':ms+=time?v*60000L:v*30*86400000L;break;case 'S':ms+=v*1000L;break;default:}
      }
      return neg?-ms:ms;}catch(Exception e){return 3600000L;}
  }
  static String s(Cursor q,int i){String v=q.isNull(i)?null:q.getString(i);return v==null?"":v;}
}
