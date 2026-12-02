package dev.glint.launcher;

import android.Manifest;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.*;
import android.net.Uri;
import android.os.*;
import android.provider.CalendarContract;
import java.util.*;

/**
 * Upcoming events from every calendar Android syncs (Google, Samsung, and iCloud through Glint's own sync or DAVx5).
 * Read-only. Updates live through a ContentObserver; queries run off the UI thread.
 */
final class CalendarFeed {
  static final class Event {
    long id,begin,end;boolean allDay,invited;String title,location,calendar,source;int color;
    boolean now(long t){return begin<=t&&t<end;}
  }
  interface Callback{void onEvents(List<Event> events,Status status);}
  static final class Status{boolean permission;boolean icloud;boolean icloudProblem;boolean icloudStale;long icloudSynced;boolean davx5Installed;int calendars;long checked;}

  final Context c;final Handler main=new Handler(Looper.getMainLooper());Callback callback;ContentObserver observer;
  volatile List<Event> last=new ArrayList<>();volatile Status status=new Status();

  CalendarFeed(Context c){this.c=c.getApplicationContext();}

  boolean permitted(){return c.checkSelfPermission(Manifest.permission.READ_CALENDAR)==PackageManager.PERMISSION_GRANTED;}

  void start(Callback cb){
    callback=cb;
    if(observer==null&&permitted()){
      observer=new ContentObserver(main){@Override public void onChange(boolean self){main.removeCallbacks(query);main.postDelayed(query,400);}};
      try{c.getContentResolver().registerContentObserver(CalendarContract.CONTENT_URI,true,observer);}catch(Exception ignored){observer=null;}
    }
    if(statusListener==null){statusListener=(p,k)->{if("status_changed".equals(k)){main.removeCallbacks(query);main.postDelayed(query,300);}};ICloudSync.prefs(c).registerOnSharedPreferenceChangeListener(statusListener);}
    main.post(query);
  }
  void stop(){if(observer!=null){c.getContentResolver().unregisterContentObserver(observer);observer=null;}if(statusListener!=null){ICloudSync.prefs(c).unregisterOnSharedPreferenceChangeListener(statusListener);statusListener=null;}callback=null;main.removeCallbacks(query);}
  /** Re-reads when iCloud sync status changes (a failure or recovery in the background), not only when events change. */
  SharedPreferences.OnSharedPreferenceChangeListener statusListener;

  final Runnable query=()->new Thread(this::load,"Glint calendar").start();

  void load(){
    Status s=new Status();s.checked=System.currentTimeMillis();s.permission=permitted();
    try{c.getPackageManager().getPackageInfo("at.bitfire.davdroid",0);s.davx5Installed=true;}catch(Exception e){s.davx5Installed=false;}
    s.icloudProblem=ICloudSync.connected(c)&&ICloudSync.needsPassword(c);
    s.icloudSynced=ICloudSync.lastSync(c);
    s.icloudStale=ICloudSync.connected(c)&&!s.icloudProblem&&(!ICloudSync.lastError(c).isEmpty()||System.currentTimeMillis()-s.icloudSynced>2*3600000L);
    ArrayList<Event> out=new ArrayList<>();
    if(s.permission){
      HashMap<Long,String[]> calendars=new HashMap<>();
      try(Cursor cal=c.getContentResolver().query(CalendarContract.Calendars.CONTENT_URI,new String[]{CalendarContract.Calendars._ID,CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,CalendarContract.Calendars.ACCOUNT_TYPE,CalendarContract.Calendars.ACCOUNT_NAME,CalendarContract.Calendars.VISIBLE},null,null,null)){
        while(cal!=null&&cal.moveToNext()){
          if(cal.getInt(4)==0)continue;
          String type=cal.getString(2)==null?"":cal.getString(2),account=cal.getString(3)==null?"":cal.getString(3).toLowerCase(Locale.US);
          String source=type.equals(ICloudSync.TYPE)?"iCloud":type.startsWith("bitfire.at.davdroid")?(account.contains("icloud")||account.contains("me.com")||account.contains("mac.com")||account.contains("apple")?"iCloud":"CalDAV"):type.equals("com.google")?"Google":type.contains("osp")||type.contains("samsung")?"Samsung":"Phone";
          if(source.equals("iCloud"))s.icloud=true;
          calendars.put(cal.getLong(0),new String[]{cal.getString(1),source});
        }
      }catch(Exception ignored){}
      s.calendars=calendars.size();
      long now=System.currentTimeMillis();
      Uri.Builder b=CalendarContract.Instances.CONTENT_URI.buildUpon();
      ContentUris.appendId(b,now-6*3600_000L);ContentUris.appendId(b,now+8*86400_000L);
      String[] cols={CalendarContract.Instances.EVENT_ID,CalendarContract.Instances.BEGIN,CalendarContract.Instances.END,CalendarContract.Instances.ALL_DAY,CalendarContract.Instances.TITLE,CalendarContract.Instances.EVENT_LOCATION,CalendarContract.Instances.CALENDAR_ID,CalendarContract.Instances.DISPLAY_COLOR,CalendarContract.Instances.SELF_ATTENDEE_STATUS,CalendarContract.Instances.STATUS};
      try(Cursor e=c.getContentResolver().query(b.build(),cols,null,null,CalendarContract.Instances.BEGIN+" ASC")){
        while(e!=null&&e.moveToNext()){
          String[] cal=calendars.get(e.getLong(6));if(cal==null)continue;
          if(e.getInt(8)==CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED)continue;
          boolean invited=e.getInt(8)==CalendarContract.Attendees.ATTENDEE_STATUS_INVITED;
          if(e.getInt(9)==CalendarContract.Events.STATUS_CANCELED)continue;
          Event ev=new Event();ev.id=e.getLong(0);ev.allDay=e.getInt(3)!=0;ev.invited=invited;
          ev.begin=e.getLong(1);ev.end=e.getLong(2);
          if(ev.allDay){ev.begin=utcDayToLocal(ev.begin);ev.end=utcDayToLocal(ev.end);}
          if(ev.end<now)continue;
          ev.title=e.getString(4)==null||e.getString(4).trim().isEmpty()?"Busy":e.getString(4).trim();
          ev.location=e.getString(5)==null?"":e.getString(5).trim();
          ev.color=e.getInt(7)|0xFF000000;ev.calendar=cal[0]==null?"":cal[0];ev.source=cal[1];
          // Skip the auto-generated holiday calendars' noise only when something else exists the same day.
          out.add(ev);
        }
      }catch(Exception ignored){}
      out.sort((x,y)->x.allDay!=y.allDay&&sameDay(x.begin,y.begin)?(x.allDay?-1:1):Long.compare(x.begin,y.begin));
    }
    last=out;status=s;
    main.post(()->{if(callback!=null)callback.onEvents(out,s);});
  }

  /** All-day instances are stored at UTC midnight; show them on the local calendar day. */
  static long utcDayToLocal(long utc){
    Calendar u=Calendar.getInstance(TimeZone.getTimeZone("UTC"));u.setTimeInMillis(utc);
    Calendar l=Calendar.getInstance();l.clear();l.set(u.get(Calendar.YEAR),u.get(Calendar.MONTH),u.get(Calendar.DAY_OF_MONTH));
    return l.getTimeInMillis();
  }
  static boolean sameDay(long a,long b){Calendar x=Calendar.getInstance(),y=Calendar.getInstance();x.setTimeInMillis(a);y.setTimeInMillis(b);return x.get(Calendar.YEAR)==y.get(Calendar.YEAR)&&x.get(Calendar.DAY_OF_YEAR)==y.get(Calendar.DAY_OF_YEAR);}

  /** Opens the event in the user's calendar app. */
  static Intent open(Event e){
    return new Intent(Intent.ACTION_VIEW,ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI,e.id))
      .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME,e.begin).putExtra(CalendarContract.EXTRA_EVENT_END_TIME,e.end);
  }
}
