package dev.glint.launcher;

import android.app.AppOpsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.provider.Settings;
import java.util.*;

/**
 * On-device app usage for the Today View: today's screen time, and the apps you usually open around this hour.
 * Reads UsageStatsManager only (the user allows Usage access in Settings). Nothing is stored or sent anywhere.
 * Every query here blocks; call from a background thread.
 */
final class UsageInsights {
  private UsageInsights(){}

  interface Counter{int launches(String pkg);}

  /** Today's foreground time since local midnight; the top apps longest first. */
  static final class Day{boolean granted;long total,at;int n;final String[] pkgs=new String[4];final long[] ms=new long[4];}


  /** Never counted or suggested: system chrome, keyboards, launchers and installers. */
  static final Set<String> SYSTEM=new HashSet<>(Arrays.asList(
    "android","com.android.systemui","com.sec.android.app.launcher","com.sec.android.app.desktoplauncher","com.google.android.apps.nexuslauncher","com.android.launcher3",
    "com.google.android.permissioncontroller","com.android.permissioncontroller","com.android.intentresolver","com.google.android.packageinstaller","com.android.packageinstaller",
    "com.samsung.android.app.cocktailbarservice","com.samsung.android.honeyboard","com.google.android.inputmethod.latin","com.samsung.android.biometrics.app.setting",
    "com.android.vending.billing","com.google.android.gms","com.samsung.android.app.aodservice"));

  static final long DAY=86_400_000L;

  // ------------------------------------------------------------------------------------------
  // Access

  @SuppressWarnings("deprecation")   // unsafeCheckOpNoThrow is the API on minSdk 31; still correct on 36
  static boolean granted(Context c){
    try{
      AppOpsManager ops=c.getSystemService(AppOpsManager.class);
      int mode=ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,android.os.Process.myUid(),c.getPackageName());
      if(mode==AppOpsManager.MODE_DEFAULT)return c.checkSelfPermission(android.Manifest.permission.PACKAGE_USAGE_STATS)==PackageManager.PERMISSION_GRANTED;
      return mode==AppOpsManager.MODE_ALLOWED;
    }catch(Exception e){return false;}
  }

  /** Usage access settings, opened on Glint's own row where the system supports it. */
  static Intent settings(Context c){
    Intent i=new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS,Uri.parse("package:"+c.getPackageName()));
    try{if(i.resolveActivity(c.getPackageManager())==null)i=new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS);}catch(Exception e){i=new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS);}
    return i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
  }

  private static volatile Set<String> homes;
  /** Every installed Home app (Settings' FallbackHome aside, which is a real app the owner uses). */
  static Set<String> homes(Context c){
    Set<String> s=homes;
    if(s==null){
      s=new HashSet<>();
      try{for(ResolveInfo r:c.getPackageManager().queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),PackageManager.MATCH_ALL))if(r.activityInfo!=null)s.add(r.activityInfo.packageName);}catch(Exception ignored){}
      s.remove("com.android.settings");
      homes=s;
    }
    return s;
  }

  static boolean ignored(Context c,String pkg){
    if(pkg==null||pkg.isEmpty()||pkg.startsWith("@"))return true;
    if(pkg.equals(c.getPackageName())||SYSTEM.contains(pkg))return true;
    return homes(c).contains(pkg);
  }

  static boolean launchable(PackageManager pm,String pkg){try{return pm.getLaunchIntentForPackage(pkg)!=null;}catch(Exception e){return false;}}

  // ------------------------------------------------------------------------------------------
  // Today's screen time

  /** Foreground time per app since local midnight, from activity resume/pause pairs. */
  static Day today(Context c){
    Day d=new Day();d.at=System.currentTimeMillis();d.granted=granted(c);
    if(!d.granted)return d;
    UsageStatsManager u=c.getSystemService(UsageStatsManager.class);if(u==null)return d;
    long now=d.at,begin=Today.startOfDay(now);
    HashMap<String,Long> acc=new HashMap<>();
    UsageEvents events;try{events=u.queryEvents(begin,now);}catch(Exception e){return d;}
    if(events==null)return d;
    UsageEvents.Event e=new UsageEvents.Event();
    String cur=null;long since=0;boolean first=true;
    while(events.hasNextEvent()){
      if(!events.getNextEvent(e))break;
      int type=e.getEventType();long t=e.getTimeStamp();String p=e.getPackageName();
      switch(type){
        case UsageEvents.Event.ACTIVITY_RESUMED:
          if(cur!=null&&!cur.equals(p))add(c,acc,cur,t-since);
          if(!p.equals(cur)){cur=p;since=t;}
          first=false;break;
        case UsageEvents.Event.ACTIVITY_PAUSED:
          if(p.equals(cur)){add(c,acc,cur,t-since);cur=null;}
          else if(first&&cur==null)add(c,acc,p,t-begin);   // it was already open at midnight
          first=false;break;
        case UsageEvents.Event.SCREEN_NON_INTERACTIVE:case UsageEvents.Event.KEYGUARD_SHOWN:case UsageEvents.Event.DEVICE_SHUTDOWN:
          if(cur!=null){add(c,acc,cur,t-since);cur=null;}
          break;
        default:break;
      }
    }
    if(cur!=null)add(c,acc,cur,now-since);
    ArrayList<Map.Entry<String,Long>> list=new ArrayList<>(acc.entrySet());
    list.sort((a,b)->Long.compare(b.getValue(),a.getValue()));
    for(Map.Entry<String,Long> x:list){
      d.total+=x.getValue();
      if(d.n<d.pkgs.length&&x.getValue()>=60_000L){d.pkgs[d.n]=x.getKey();d.ms[d.n]=x.getValue();d.n++;}
    }
    return d;
  }

  private static void add(Context c,HashMap<String,Long> acc,String pkg,long ms){
    if(ms<=0||ms>DAY||ignored(c,pkg))return;
    Long was=acc.get(pkg);acc.put(pkg,(was==null?0:was)+ms);
  }

  // ------------------------------------------------------------------------------------------
  // Suggestions

  /**
   * Apps you tend to open now: each launch in the last 14 days within an hour of this time of day scores,
   * more on the same weekday (or the same kind of day: weekday/weekend) and more when recent.
   * A small all-day prior breaks ties. Falls back to Glint's own launch counts, then to the phone's default dock apps.
   */
  static List<String> suggest(Context c,int count,Counter counter){
    long now=System.currentTimeMillis();
    HashMap<String,Double> score=new HashMap<>();
    if(granted(c))try{
      UsageStatsManager u=c.getSystemService(UsageStatsManager.class);
      UsageEvents events=u==null?null:u.queryEvents(now-14*DAY,now);
      if(events!=null){
        Calendar cal=Calendar.getInstance();cal.setTimeInMillis(now);
        double nowH=cal.get(Calendar.HOUR_OF_DAY)+cal.get(Calendar.MINUTE)/60.0;
        int dow=cal.get(Calendar.DAY_OF_WEEK);boolean weekend=dow==Calendar.SATURDAY||dow==Calendar.SUNDAY;
        UsageEvents.Event e=new UsageEvents.Event();String fg=null;
        while(events.hasNextEvent()){
          if(!events.getNextEvent(e))break;
          int type=e.getEventType();
          if(type==UsageEvents.Event.SCREEN_NON_INTERACTIVE||type==UsageEvents.Event.KEYGUARD_SHOWN){fg=null;continue;}
          if(type!=UsageEvents.Event.ACTIVITY_RESUMED)continue;
          String p=e.getPackageName();
          if(p.equals(fg))continue;   // another screen inside the same app is not a new launch
          fg=p;
          if(ignored(c,p))continue;
          long t=e.getTimeStamp();cal.setTimeInMillis(t);
          double hh=cal.get(Calendar.HOUR_OF_DAY)+cal.get(Calendar.MINUTE)/60.0;
          double dh=Math.abs(hh-nowH);dh=Math.min(dh,24-dh);
          double age=(now-t)/(double)DAY;
          double recency=0.35+0.65*Math.exp(-age/5.0);
          int ed=cal.get(Calendar.DAY_OF_WEEK);boolean ew=ed==Calendar.SATURDAY||ed==Calendar.SUNDAY;
          double day=ed==dow?1.6:ew==weekend?1.15:0.85;
          double hour=dh<=1?1-0.5*dh:0;
          double s=0.04*recency+hour*day*recency;
          Double was=score.get(p);score.put(p,(was==null?0:was)+s);
        }
      }
    }catch(Exception ignored){}
    PackageManager pm=c.getPackageManager();
    ArrayList<Map.Entry<String,Double>> ranked=new ArrayList<>(score.entrySet());
    ranked.sort((a,b)->Double.compare(b.getValue(),a.getValue()));
    LinkedHashSet<String> out=new LinkedHashSet<>();
    for(Map.Entry<String,Double> x:ranked){if(out.size()>=count)break;if(launchable(pm,x.getKey()))out.add(x.getKey());}
    if(out.size()<count&&counter!=null)try{
      ArrayList<String> keys=new ArrayList<>(c.getSharedPreferences("usage",0).getAll().keySet());
      HashMap<String,Integer> n=new HashMap<>();for(String k:keys)n.put(k,counter.launches(k));
      keys.sort((a,b)->Integer.compare(n.get(b),n.get(a)));
      for(String p:keys){if(out.size()>=count)break;if(n.get(p)>0&&!out.contains(p)&&!ignored(c,p)&&launchable(pm,p))out.add(p);}
    }catch(Exception ignored){}
    for(String p:Edition.defaultDock(c)){if(out.size()>=count)break;if(!out.contains(p)&&launchable(pm,p))out.add(p);}
    return new ArrayList<>(out);
  }
}
