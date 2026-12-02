package dev.glint.launcher;

import android.app.*;
import android.content.*;
import android.graphics.drawable.Icon;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.net.Uri;
import android.provider.Settings;
import android.text.format.DateFormat;
import android.util.Log;
import java.util.Date;

/**
 * Ringing: the record of what is ringing, the notifications (full-screen alarm, backup, snoozed, missed, running timer)
 * and the actions (snooze, stop, repeat). The sound itself is played by {@link ClockRingService}.
 *
 * Belt and braces: the full-screen notification is posted straight from the receiver, before the service starts, so the
 * alarm screen appears even if the service cannot start; if the service cannot start, a backup notification on its
 * own alarm-sound channel rings insistently instead.
 */
final class ClockRing {
  private ClockRing(){}
  static final String CH_ALARM="clock_alarm_v1",CH_BACKUP="clock_alarm_backup_v1",CH_TIMER_LIVE="clock_timer_live_v1",CH_INFO="clock_info_v1";
  static final int KIND_ALARM=1,KIND_TIMER=2;
  static final int NOTIF_RING=7301,NOTIF_TIMER_LIVE=7302,NOTIF_MISSED=7303,NOTIF_SNOOZED=7400;
  static final long SNOOZE=9*60_000L,AUTO_SILENCE=15*60_000L;

  interface Listener{void ended();}
  static volatile Listener listener;

  static final class Record{int kind,id;String label,sound;boolean snoozable;long since;}
  static Record record(Context c){
    SharedPreferences p=ClockStore.prefs(c);if(p.getInt("ring_kind",0)==0)return null;
    Record r=new Record();r.kind=p.getInt("ring_kind",0);r.id=p.getInt("ring_id",0);r.label=p.getString("ring_label","Alarm");r.sound=p.getString("ring_sound","");r.snoozable=p.getBoolean("ring_snooze",false);r.since=p.getLong("ring_since",0);
    // A record older than the auto-silence window is stale (the process died mid-ring).
    if(System.currentTimeMillis()-r.since>AUTO_SILENCE+60_000L){clear(c);return null;}
    return r;
  }
  static void clear(Context c){ClockStore.prefs(c).edit().putInt("ring_kind",0).commit();}
  static boolean ringing(Context c){return record(c)!=null;}

  static AudioAttributes alarmAttrs(){return new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();}

  static void channels(Context c){
    NotificationManager nm=c.getSystemService(NotificationManager.class);
    NotificationChannel a=new NotificationChannel(CH_ALARM,"Alarms and timers",NotificationManager.IMPORTANCE_HIGH);
    a.setDescription("The ringing alarm or timer. Keep this on, or alarms can't appear.");a.setSound(null,null);a.enableVibration(false);a.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);a.setShowBadge(false);
    NotificationChannel b=new NotificationChannel(CH_BACKUP,"Alarms (backup sound)",NotificationManager.IMPORTANCE_HIGH);
    b.setDescription("Used only if the alarm sound service can't start.");b.setSound(Settings.System.DEFAULT_ALARM_ALERT_URI,alarmAttrs());b.enableVibration(true);b.setVibrationPattern(new long[]{0,600,400,600,400});b.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);b.setShowBadge(false);
    NotificationChannel t=new NotificationChannel(CH_TIMER_LIVE,"Running timer",NotificationManager.IMPORTANCE_LOW);t.setShowBadge(false);t.setSound(null,null);
    NotificationChannel i=new NotificationChannel(CH_INFO,"Snoozed and missed alarms",NotificationManager.IMPORTANCE_DEFAULT);i.setShowBadge(false);i.setSound(null,null);
    nm.createNotificationChannel(a);nm.createNotificationChannel(b);nm.createNotificationChannel(t);nm.createNotificationChannel(i);
  }

  static Icon small(Context c,String glyph){try{return Icon.createWithBitmap(ClockUi.glyphBitmap(c,glyph,24));}catch(Throwable t){return Icon.createWithResource(c,android.R.drawable.ic_lock_idle_alarm);}}
  static String time(Context c,long t){return DateFormat.getTimeFormat(c).format(new Date(t));}

  static PendingIntent action(Context c,String action,int code){
    Intent i=new Intent(c,ClockReceiver.class).setAction(action);
    return PendingIntent.getBroadcast(c,code,i,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
  }
  static PendingIntent ringScreen(Context c){
    Intent i=new Intent(c,ClockRingActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_NO_USER_ACTION);
    return PendingIntent.getActivity(c,7301,i,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
  }

  static Notification ringNotification(Context c,Record r,boolean backup){
    channels(c);boolean timer=r.kind==KIND_TIMER;
    Notification.Builder b=new Notification.Builder(c,backup?CH_BACKUP:CH_ALARM)
      .setSmallIcon(small(c,timer?"timer":"alarm")).setColor(0xFFFF9F0A)
      .setContentTitle(timer?(r.label.isEmpty()||r.label.equals("Timer")?"Timer":r.label):r.label)
      .setContentText(timer?"Timer done":time(c,r.since))
      .setCategory(Notification.CATEGORY_ALARM).setVisibility(Notification.VISIBILITY_PUBLIC).setOngoing(true).setAutoCancel(false).setShowWhen(false)
      .setFullScreenIntent(ringScreen(c),true).setContentIntent(ringScreen(c))
      .setDeleteIntent(action(c,ClockReceiver.ACTION_REPOST,7311))
      .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
    if(r.snoozable)b.addAction(new Notification.Action.Builder(null,"Snooze",action(c,ClockReceiver.ACTION_SNOOZE,7312)).build());
    if(timer)b.addAction(new Notification.Action.Builder(null,"Repeat",action(c,ClockReceiver.ACTION_REPEAT,7313)).build());
    b.addAction(new Notification.Action.Builder(null,"Stop",action(c,ClockReceiver.ACTION_STOP,7314)).build());
    Notification n=b.build();
    if(backup)n.flags|=Notification.FLAG_INSISTENT;
    return n;
  }

  /** Start ringing. Called from the receiver (alarm broadcast) or from the app. */
  static void start(Context c,int kind,int id,String label,boolean snoozable,String sound){
    long now=System.currentTimeMillis();
    ClockStore.prefs(c).edit().putInt("ring_kind",kind).putInt("ring_id",id).putString("ring_label",label==null?"":label).putString("ring_sound",sound==null?"":sound).putBoolean("ring_snooze",snoozable).putLong("ring_since",now).commit();
    Record r=record(c);NotificationManager nm=c.getSystemService(NotificationManager.class);
    nm.cancel(NOTIF_SNOOZED+id);
    try{nm.notify(NOTIF_RING,ringNotification(c,r,false));}catch(Throwable t){Log.w(ClockSchedule.TAG,"ring notification",t);}
    Intent s=new Intent(c,ClockRingService.class).setAction(ClockRingService.ACTION_START);
    try{c.startForegroundService(s);}
    catch(Throwable t){Log.e(ClockSchedule.TAG,"ring service could not start; using backup notification",t);backup(c);}
  }
  static void backup(Context c){
    Record r=record(c);if(r==null)return;
    try{c.getSystemService(NotificationManager.class).notify(NOTIF_RING,ringNotification(c,r,true));}catch(Throwable t){Log.e(ClockSchedule.TAG,"backup",t);}
  }
  /** From a visible activity, starting the service is always allowed. */
  static void ensureService(Context c){
    if(ClockRingService.running)return;
    try{c.startForegroundService(new Intent(c,ClockRingService.class).setAction(ClockRingService.ACTION_START));}catch(Throwable t){Log.e(ClockSchedule.TAG,"ensure",t);backup(c);}
  }

  /** Stop whatever is ringing and tidy up. */
  static void stop(Context c){
    clear(c);
    try{c.stopService(new Intent(c,ClockRingService.class));}catch(Throwable ignored){}
    c.getSystemService(NotificationManager.class).cancel(NOTIF_RING);
    Listener l=listener;if(l!=null)l.ended();
  }

  static void snooze(Context c){
    Record r=record(c);if(r==null){stop(c);return;}
    if(r.kind==KIND_ALARM&&r.snoozable){
      ClockStore.Alarm a=ClockStore.alarm(c,r.id);
      if(a!=null){a.enabled=true;a.snoozeUntil=System.currentTimeMillis()+SNOOZE;ClockStore.put(c,a);ClockSchedule.scheduleAll(c,ClockSchedule.MODE_NORMAL);snoozed(c,a);}
    }
    stop(c);
  }
  static void dismiss(Context c){
    Record r=record(c);
    if(r!=null&&r.kind==KIND_ALARM){ClockStore.Alarm a=ClockStore.alarm(c,r.id);if(a!=null&&a.snoozeUntil!=0){a.snoozeUntil=0;if(a.days==0)a.enabled=false;ClockStore.put(c,a);ClockSchedule.scheduleAll(c,ClockSchedule.MODE_NORMAL);}}
    if(r!=null&&r.kind==KIND_TIMER){ClockStore.Timer t=ClockStore.timer(c);if(t.state==1&&t.endAt<=System.currentTimeMillis()+1000){t.state=0;ClockStore.saveTimer(c,t);}}
    stop(c);
  }
  static void repeatTimer(Context c){
    stop(c);ClockStore.Timer t=ClockStore.timer(c);t.state=1;t.endAt=System.currentTimeMillis()+t.duration;ClockStore.saveTimer(c,t);ClockSchedule.scheduleTimer(c);timerLive(c);
  }
  /** Auto-silence after 15 minutes: stop, and leave a missed-alarm notice. */
  static void autoSilence(Context c){
    Record r=record(c);if(r!=null)missed(c,r.kind==KIND_TIMER?"Timer":r.label,r.since);
    dismiss(c);
  }

  static void snoozed(Context c,ClockStore.Alarm a){
    channels(c);
    Notification n=new Notification.Builder(c,CH_INFO).setSmallIcon(small(c,"alarm")).setColor(0xFFFF9F0A)
      .setContentTitle(a.title()).setContentText("Snoozed until "+time(c,a.snoozeUntil)).setOngoing(true).setShowWhen(false)
      .setContentIntent(ClockSchedule.showAlarmsPI(c))
      .addAction(new Notification.Action.Builder(null,"Stop",cancelSnoozePI(c,a.id)).build()).build();
    try{c.getSystemService(NotificationManager.class).notify(NOTIF_SNOOZED+a.id,n);}catch(Throwable ignored){}
  }
  static PendingIntent cancelSnoozePI(Context c,int id){
    Intent i=new Intent(c,ClockReceiver.class).setAction(ClockReceiver.ACTION_CANCEL_SNOOZE).putExtra("id",id).setData(Uri.parse("glint-clock://snooze/"+id));
    return PendingIntent.getBroadcast(c,7500+id,i,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
  }
  static void missed(Context c,String title,long when){
    channels(c);
    Notification n=new Notification.Builder(c,CH_INFO).setSmallIcon(small(c,"alarm")).setColor(0xFFFF9F0A)
      .setContentTitle("Missed: "+(title==null||title.isEmpty()?"Alarm":title)).setContentText(time(c,when)).setWhen(when).setShowWhen(true).setAutoCancel(true)
      .setContentIntent(ClockSchedule.showAlarmsPI(c)).build();
    try{c.getSystemService(NotificationManager.class).notify(NOTIF_MISSED,n);}catch(Throwable ignored){}
  }

  /** A quiet countdown in the shade while a timer runs and Clock isn't on screen. */
  static void timerLive(Context c){
    ClockStore.Timer t=ClockStore.timer(c);if(t.state!=1){cancelTimerLive(c);return;}
    channels(c);
    Intent open=new Intent(c,ClockActivity.class).putExtra(ClockActivity.EXTRA_TAB,ClockActivity.TAB_TIMERS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    Notification n=new Notification.Builder(c,CH_TIMER_LIVE).setSmallIcon(small(c,"timer")).setColor(0xFFFF9F0A)
      .setContentTitle(t.label.isEmpty()?"Timer":t.label).setContentText("Ends at "+time(c,t.endAt))
      .setUsesChronometer(true).setChronometerCountDown(true).setWhen(t.endAt).setShowWhen(true).setOngoing(true).setOnlyAlertOnce(true)
      .setContentIntent(PendingIntent.getActivity(c,7320,open,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT))
      .addAction(new Notification.Action.Builder(null,"Cancel",action(c,ClockReceiver.ACTION_TIMER_CANCEL,7321)).build()).build();
    try{c.getSystemService(NotificationManager.class).notify(NOTIF_TIMER_LIVE,n);}catch(Throwable ignored){}
  }
  static void cancelTimerLive(Context c){c.getSystemService(NotificationManager.class).cancel(NOTIF_TIMER_LIVE);}

  /** The sound to play: chosen, else the phone's alarm sound; null means silent (vibrate only). */
  static Uri soundUri(Context c,String sound){
    if("silent".equals(sound))return null;
    if(sound!=null&&!sound.isEmpty())return Uri.parse(sound);
    return defaultAlarm(c);
  }
  static Uri defaultAlarm(Context c){
    Uri u=null;try{u=RingtoneManager.getActualDefaultRingtoneUri(c,RingtoneManager.TYPE_ALARM);}catch(Throwable ignored){}
    return u!=null?u:Settings.System.DEFAULT_ALARM_ALERT_URI;
  }
}
