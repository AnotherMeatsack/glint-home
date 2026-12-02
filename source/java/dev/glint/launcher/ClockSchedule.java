package dev.glint.launcher;

import android.app.*;
import android.content.*;
import android.graphics.drawable.Icon;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;
import java.util.ArrayList;

/**
 * Puts alarms and the timer into AlarmManager. Alarms use setAlarmClock (exact, shown in the status bar and on the
 * lock screen, exempt from Doze); the timer uses setExactAndAllowWhileIdle. Everything is rebuilt from stored state on
 * boot, time and time-zone changes and app updates, see {@link ClockReceiver}.
 */
final class ClockSchedule {
  private ClockSchedule(){}
  static final String TAG="GlintClock";
  /** An alarm missed while the phone was off still rings at boot if it is at most this late. */
  static final long LATE_WINDOW=30*60_000L;
  static final int MODE_NORMAL=0,MODE_BOOT=1;

  static PendingIntent firePI(Context c,int id){
    Intent i=new Intent(c,ClockReceiver.class).setAction(ClockReceiver.ACTION_ALARM).putExtra("id",id);
    i.setData(Uri.parse("glint-clock://alarm/"+id));
    return PendingIntent.getBroadcast(c,1000+id,i,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
  }
  static PendingIntent timerPI(Context c){
    Intent i=new Intent(c,ClockReceiver.class).setAction(ClockReceiver.ACTION_TIMER);i.setData(Uri.parse("glint-clock://timer"));
    return PendingIntent.getBroadcast(c,900,i,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
  }
  static PendingIntent showAlarmsPI(Context c){
    Intent i=new Intent(c,ClockActivity.class).putExtra(ClockActivity.EXTRA_TAB,ClockActivity.TAB_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    return PendingIntent.getActivity(c,901,i,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
  }

  static boolean canExact(Context c){AlarmManager am=c.getSystemService(AlarmManager.class);try{return am.canScheduleExactAlarms();}catch(Throwable t){return true;}}

  /** Reschedule every alarm from stored state. */
  static void scheduleAll(Context c,int mode){scheduleAll(c,mode,-1,0);}
  /**
   * @param fired the alarm that just rang (its next time is computed from at least `firedAt` + 30 s, so an alarm that
   *              fires a moment early can never ring twice).
   */
  static synchronized void scheduleAll(Context c,int mode,int fired,long firedAt){
    AlarmManager am=c.getSystemService(AlarmManager.class);long now=System.currentTimeMillis();
    ArrayList<ClockStore.Alarm> list=ClockStore.alarms(c);ArrayList<ClockStore.Alarm> missed=new ArrayList<>();
    for(ClockStore.Alarm a:list){
      PendingIntent pi=firePI(c,a.id);
      if(!a.enabled){am.cancel(pi);a.nextAt=0;a.snoozeUntil=0;c.getSystemService(NotificationManager.class).cancel(ClockRing.NOTIF_SNOOZED+a.id);continue;}
      long planned=a.snoozeUntil>0?a.snoozeUntil:a.nextAt;long t;
      if(mode==MODE_BOOT&&planned>0&&planned<=now){
        if(now-planned<=LATE_WINDOW){t=now+3000;}            // rang while the phone was off: ring now
        else{missed.add(a.copy());a.snoozeUntil=0;if(a.days==0){a.enabled=false;am.cancel(pi);a.nextAt=0;continue;}t=ClockStore.next(a,now);}
      }else if(a.snoozeUntil>now){t=a.snoozeUntil;}
      else if(a.id!=fired&&a.nextAt>now&&a.nextAt-now<=60_000L){t=a.nextAt;}   // due within the minute (or a late ring at boot): leave it be
      else{a.snoozeUntil=0;long from=a.id==fired?Math.max(now,firedAt)+30_000L:now;t=ClockStore.next(a,from);}
      a.nextAt=t;set(c,am,t,pi);
    }
    ClockStore.saveAlarms(c,list);
    for(ClockStore.Alarm a:missed)ClockRing.missed(c,a.title(),a.nextAt>0?a.nextAt:now);
  }

  static void set(Context c,AlarmManager am,long t,PendingIntent pi){
    try{am.setAlarmClock(new AlarmManager.AlarmClockInfo(t,showAlarmsPI(c)),pi);return;}
    catch(SecurityException e){Log.w(TAG,"setAlarmClock refused, falling back",e);}
    try{am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,t,pi);return;}catch(SecurityException e){Log.w(TAG,"exact refused",e);}
    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,t,pi);
  }

  // ------------------------------------------------------------------------------------------------------------
  static void scheduleTimer(Context c){
    ClockStore.Timer t=ClockStore.timer(c);AlarmManager am=c.getSystemService(AlarmManager.class);PendingIntent pi=timerPI(c);
    if(t.state!=1){am.cancel(pi);ClockRing.cancelTimerLive(c);return;}
    try{am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,t.endAt,pi);}
    catch(SecurityException e){Log.w(TAG,"exact timer refused",e);am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,t.endAt,pi);}
  }
  /** After boot or a clock change: a running timer that should have finished rings now if recent, else is dropped. */
  static void rescheduleTimer(Context c,int mode){
    ClockStore.Timer t=ClockStore.timer(c);if(t.state!=1){scheduleTimer(c);return;}
    long now=System.currentTimeMillis();
    if(t.endAt<=now){
      if(mode==MODE_BOOT&&now-t.endAt<=LATE_WINDOW){t.endAt=now+3000;ClockStore.saveTimer(c,t);}
      else if(mode==MODE_BOOT){t.state=0;ClockStore.saveTimer(c,t);ClockRing.missed(c,"Timer",t.endAt);return;}
    }
    scheduleTimer(c);
  }

  // ------------------------------------------------------------------------------------------------------------
  // Things that can stop an alarm from being seen or heard, for the warnings on the Alarms tab.
  static boolean notificationsAllowed(Context c){NotificationManager nm=c.getSystemService(NotificationManager.class);return nm.areNotificationsEnabled();}
  static boolean fullScreenAllowed(Context c){if(Build.VERSION.SDK_INT<34)return true;try{return c.getSystemService(NotificationManager.class).canUseFullScreenIntent();}catch(Throwable t){return true;}}
  static boolean alarmChannelOk(Context c){
    ClockRing.channels(c);NotificationChannel ch=c.getSystemService(NotificationManager.class).getNotificationChannel(ClockRing.CH_ALARM);
    return ch==null||ch.getImportance()>=NotificationManager.IMPORTANCE_HIGH;
  }
  static boolean alarmVolumeOff(Context c){AudioManager am=c.getSystemService(AudioManager.class);return am.getStreamVolume(AudioManager.STREAM_ALARM)==0;}
  static Intent fullScreenSettings(Context c){
    if(Build.VERSION.SDK_INT>=34)return new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,Uri.parse("package:"+c.getPackageName()));
    return notificationSettings(c);
  }
  static Intent notificationSettings(Context c){return new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,c.getPackageName());}
  static Intent channelSettings(Context c){return new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,c.getPackageName()).putExtra(Settings.EXTRA_CHANNEL_ID,ClockRing.CH_ALARM);}
  static Intent exactSettings(Context c){return new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,Uri.parse("package:"+c.getPackageName()));}
}
