package dev.glint.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.provider.Settings;
import java.time.*;
import java.util.*;
import org.json.*;

/**
 * Clock's state on the phone. Everything lives in device-protected storage so alarms can be read and rescheduled
 * straight after a reboot, before the phone is first unlocked.
 */
final class ClockStore {
  private ClockStore(){}
  static final String PREFS="clock";
  static SharedPreferences prefs(Context c){return c.createDeviceProtectedStorageContext().getSharedPreferences(PREFS,Context.MODE_PRIVATE);}
  private static final Object LOCK=new Object();

  // ------------------------------------------------------------------------------------------------------------
  static final class Alarm {
    int id,hour=7,minute=0,days;String label="";boolean enabled=true;String sound="";boolean snooze=true;
    /** When it is next due (written by the scheduler) and, while snoozed, when the snooze ends. */
    long nextAt,snoozeUntil;
    JSONObject json(){JSONObject o=new JSONObject();try{o.put("id",id).put("h",hour).put("m",minute).put("days",days).put("label",label).put("on",enabled).put("sound",sound).put("snooze",snooze).put("next",nextAt).put("snz",snoozeUntil);}catch(JSONException ignored){}return o;}
    static Alarm from(JSONObject o){Alarm a=new Alarm();a.id=o.optInt("id");a.hour=o.optInt("h",7);a.minute=o.optInt("m");a.days=o.optInt("days");a.label=o.optString("label","");a.enabled=o.optBoolean("on",true);a.sound=o.optString("sound","");a.snooze=o.optBoolean("snooze",true);a.nextAt=o.optLong("next");a.snoozeUntil=o.optLong("snz");return a;}
    Alarm copy(){return from(json());}
    String title(){return label.isEmpty()?"Alarm":label;}
  }

  static ArrayList<Alarm> alarms(Context c){
    synchronized(LOCK){
      ArrayList<Alarm> out=new ArrayList<>();
      try{JSONArray a=new JSONArray(prefs(c).getString("alarms","[]"));for(int i=0;i<a.length();i++)out.add(Alarm.from(a.getJSONObject(i)));}catch(JSONException ignored){}
      out.sort((x,y)->x.hour!=y.hour?x.hour-y.hour:x.minute!=y.minute?x.minute-y.minute:x.id-y.id);
      return out;
    }
  }
  static void saveAlarms(Context c,List<Alarm> list){
    synchronized(LOCK){JSONArray a=new JSONArray();for(Alarm x:list)a.put(x.json());prefs(c).edit().putString("alarms",a.toString()).commit();}
  }
  static Alarm alarm(Context c,int id){for(Alarm a:alarms(c))if(a.id==id)return a;return null;}
  static void put(Context c,Alarm a){
    synchronized(LOCK){ArrayList<Alarm> l=alarms(c);boolean found=false;for(int i=0;i<l.size();i++)if(l.get(i).id==a.id){l.set(i,a);found=true;}if(!found)l.add(a);saveAlarms(c,l);}
  }
  static void remove(Context c,int id){synchronized(LOCK){ArrayList<Alarm> l=alarms(c);l.removeIf(x->x.id==id);saveAlarms(c,l);}}
  static int newId(Context c){synchronized(LOCK){SharedPreferences p=prefs(c);int id=p.getInt("next_id",1);p.edit().putInt("next_id",id+1).commit();return id;}}

  /** Bit 0 = Sunday … bit 6 = Saturday. */
  static int bit(DayOfWeek d){return 1<<(d.getValue()%7);}
  static final int WEEKDAYS=0b0111110,WEEKEND=0b1000001,EVERY=0b1111111;

  /** Next time this alarm is due strictly after `after` (local time, DST-safe). */
  static long next(Alarm a,long after){
    ZoneId z=ZoneId.systemDefault();LocalDate day=Instant.ofEpochMilli(after).atZone(z).toLocalDate();
    for(int i=0;i<9;i++){
      LocalDate dd=day.plusDays(i);ZonedDateTime t=dd.atTime(a.hour,a.minute).atZone(z);long ms=t.toInstant().toEpochMilli();
      if(ms<=after)continue;
      if(a.days==0||(a.days&bit(dd.getDayOfWeek()))!=0)return ms;
    }
    return after+86_400_000L;
  }

  static String repeatText(int days){
    if(days==0)return "Never";if(days==EVERY)return "Every day";if(days==WEEKDAYS)return "Weekdays";if(days==WEEKEND)return "Weekends";
    String[] s={"Sun","Mon","Tue","Wed","Thu","Fri","Sat"};
    int count=Integer.bitCount(days);if(count==1){String[] l={"Sunday","Monday","Tuesday","Wednesday","Thursday","Friday","Saturday"};for(int i=0;i<7;i++)if((days&(1<<i))!=0)return "Every "+l[i];}
    StringBuilder b=new StringBuilder();int[] order={1,2,3,4,5,6,0};for(int i:order)if((days&(1<<i))!=0){if(b.length()>0)b.append(' ');b.append(s[i]);}return b.toString();
  }

  // ------------------------------------------------------------------------------------------------------------
  /** One countdown timer. State: 0 idle, 1 running (endAt), 2 paused (remaining). */
  static final class Timer {
    long duration=5*60_000L,endAt,remaining;int state;String label="";String sound="";
    long left(long now){return state==1?Math.max(0,endAt-now):state==2?remaining:duration;}
  }
  static Timer timer(Context c){
    SharedPreferences p=prefs(c);Timer t=new Timer();t.duration=p.getLong("t_dur",5*60_000L);t.endAt=p.getLong("t_end",0);t.remaining=p.getLong("t_rem",0);t.state=p.getInt("t_state",0);t.label=p.getString("t_label","");t.sound=p.getString("t_sound","");return t;
  }
  static void saveTimer(Context c,Timer t){prefs(c).edit().putLong("t_dur",t.duration).putLong("t_end",t.endAt).putLong("t_rem",t.remaining).putInt("t_state",t.state).putString("t_label",t.label).putString("t_sound",t.sound).commit();}
  static ArrayList<long[]> recents(Context c){
    ArrayList<long[]> out=new ArrayList<>();try{JSONArray a=new JSONArray(prefs(c).getString("t_recent","[]"));for(int i=0;i<a.length();i++)out.add(new long[]{a.getLong(i)});}catch(JSONException ignored){}return out;
  }
  static void addRecent(Context c,long dur){
    ArrayList<long[]> r=recents(c);r.removeIf(x->x[0]==dur);r.add(0,new long[]{dur});while(r.size()>8)r.remove(r.size()-1);
    JSONArray a=new JSONArray();for(long[] x:r)a.put(x[0]);prefs(c).edit().putString("t_recent",a.toString()).apply();
  }
  static void removeRecent(Context c,long dur){ArrayList<long[]> r=recents(c);r.removeIf(x->x[0]==dur);JSONArray a=new JSONArray();for(long[] x:r)a.put(x[0]);prefs(c).edit().putString("t_recent",a.toString()).apply();}

  // ------------------------------------------------------------------------------------------------------------
  /** Stopwatch: total = accumulated + (running ? now − start : 0). Survives the app closing and reboots. */
  static final class Stopwatch {
    boolean running;long accumulated,startElapsed,startWall;int boot;final ArrayList<Long> laps=new ArrayList<>(); // lap end totals
    android.content.ContentResolver cr;
    long total(){
      if(!running)return accumulated;
      long since=bootCount(cr)==boot?SystemClock.elapsedRealtime()-startElapsed:System.currentTimeMillis()-startWall;
      return accumulated+Math.max(0,since);
    }
    void start(){if(running)return;running=true;startElapsed=SystemClock.elapsedRealtime();startWall=System.currentTimeMillis();boot=bootCount(cr);}
    void stop(){if(!running)return;accumulated=total();running=false;}
    void reset(){running=false;accumulated=0;laps.clear();}
    void lap(){laps.add(total());}
  }
  static int bootCount(android.content.ContentResolver cr){try{return cr==null?0:Settings.Global.getInt(cr,Settings.Global.BOOT_COUNT,0);}catch(Exception e){return 0;}}
  static Stopwatch stopwatch(Context c){
    SharedPreferences p=prefs(c);Stopwatch s=new Stopwatch();s.cr=c.getContentResolver();s.running=p.getBoolean("sw_run",false);s.accumulated=p.getLong("sw_acc",0);s.startElapsed=p.getLong("sw_se",0);s.startWall=p.getLong("sw_sw",0);s.boot=p.getInt("sw_boot",0);
    try{JSONArray a=new JSONArray(p.getString("sw_laps","[]"));for(int i=0;i<a.length();i++)s.laps.add(a.getLong(i));}catch(JSONException ignored){}
    return s;
  }
  static void saveStopwatch(Context c,Stopwatch s){
    JSONArray a=new JSONArray();for(long l:s.laps)a.put(l);
    prefs(c).edit().putBoolean("sw_run",s.running).putLong("sw_acc",s.accumulated).putLong("sw_se",s.startElapsed).putLong("sw_sw",s.startWall).putInt("sw_boot",s.boot).putString("sw_laps",a.toString()).apply();
  }

  // ------------------------------------------------------------------------------------------------------------
  /** World clock cities, by key "City|Zone". */
  static ArrayList<String> cities(Context c){
    SharedPreferences p=prefs(c);ArrayList<String> out=new ArrayList<>();
    if(!p.contains("cities")){
      String zone=ZoneId.systemDefault().getId();for(String[] city:ClockCities.ALL)if(city[2].equals(zone)){out.add(city[0]+"|"+city[2]);break;}
      saveCities(c,out);return out;
    }
    try{JSONArray a=new JSONArray(p.getString("cities","[]"));for(int i=0;i<a.length();i++)out.add(a.getString(i));}catch(JSONException ignored){}
    return out;
  }
  static void saveCities(Context c,List<String> l){JSONArray a=new JSONArray();for(String s:l)a.put(s);prefs(c).edit().putString("cities",a.toString()).apply();}
  static boolean analog(Context c){return prefs(c).getBoolean("analog",false);}
  static void setAnalog(Context c,boolean v){prefs(c).edit().putBoolean("analog",v).apply();}
}
