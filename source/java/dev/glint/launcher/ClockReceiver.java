package dev.glint.launcher;

import android.app.NotificationManager;
import android.content.*;
import android.os.PowerManager;
import android.util.Log;

/**
 * Every way Clock is woken: an alarm or timer going off, the notification buttons, and the system events after which
 * alarms must be put back into AlarmManager (boot, including before first unlock; clock and time-zone changes; app
 * updates; the exact-alarm permission changing). Direct-boot aware.
 */
public class ClockReceiver extends BroadcastReceiver {
  static final String ACTION_ALARM="dev.glint.launcher.clock.ALARM",ACTION_TIMER="dev.glint.launcher.clock.TIMER",
    ACTION_SNOOZE="dev.glint.launcher.clock.SNOOZE",ACTION_STOP="dev.glint.launcher.clock.STOP",ACTION_REPEAT="dev.glint.launcher.clock.REPEAT",
    ACTION_REPOST="dev.glint.launcher.clock.REPOST",ACTION_CANCEL_SNOOZE="dev.glint.launcher.clock.CANCEL_SNOOZE",ACTION_TIMER_CANCEL="dev.glint.launcher.clock.TIMER_CANCEL";

  @Override public void onReceive(Context c,Intent intent){
    String action=intent==null?null:intent.getAction();if(action==null)return;
    PowerManager.WakeLock wl=c.getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"glint:clock-receiver");wl.acquire(20_000L);
    try{handle(c,intent,action);}catch(Throwable t){Log.e(ClockSchedule.TAG,"receiver "+action,t);if(ACTION_ALARM.equals(action)||ACTION_TIMER.equals(action))emergency(c,action);}
    finally{if(wl.isHeld())wl.release();}
  }

  void handle(Context c,Intent intent,String action){
    switch(action){
      case Intent.ACTION_LOCKED_BOOT_COMPLETED:case Intent.ACTION_BOOT_COMPLETED:
        ClockSchedule.scheduleAll(c,ClockSchedule.MODE_BOOT);ClockSchedule.rescheduleTimer(c,ClockSchedule.MODE_BOOT);break;
      case Intent.ACTION_TIME_CHANGED:case Intent.ACTION_TIMEZONE_CHANGED:case Intent.ACTION_MY_PACKAGE_REPLACED:
      case "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED":
        ClockSchedule.scheduleAll(c,ClockSchedule.MODE_NORMAL);ClockSchedule.rescheduleTimer(c,ClockSchedule.MODE_NORMAL);break;
      case ACTION_ALARM:fireAlarm(c,intent.getIntExtra("id",-1));break;
      case ACTION_TIMER:fireTimer(c);break;
      case ACTION_SNOOZE:ClockRing.snooze(c);break;
      case ACTION_STOP:ClockRing.dismiss(c);break;
      case ACTION_REPEAT:ClockRing.repeatTimer(c);break;
      case ACTION_REPOST:{ClockRing.Record r=ClockRing.record(c);if(r!=null&&ClockRingService.running)try{c.getSystemService(NotificationManager.class).notify(ClockRing.NOTIF_RING,ClockRing.ringNotification(c,r,false));}catch(Throwable ignored){}break;}
      case ACTION_CANCEL_SNOOZE:{
        int id=intent.getIntExtra("id",-1);ClockStore.Alarm a=ClockStore.alarm(c,id);
        if(a!=null){a.snoozeUntil=0;if(a.days==0)a.enabled=false;a.nextAt=0;ClockStore.put(c,a);ClockSchedule.scheduleAll(c,ClockSchedule.MODE_NORMAL);}
        c.getSystemService(NotificationManager.class).cancel(ClockRing.NOTIF_SNOOZED+id);break;
      }
      case ACTION_TIMER_CANCEL:{ClockStore.Timer t=ClockStore.timer(c);t.state=0;ClockStore.saveTimer(c,t);ClockSchedule.scheduleTimer(c);ClockRing.cancelTimerLive(c);break;}
    }
  }

  static void fireAlarm(Context c,int id){
    ClockStore.Alarm a=ClockStore.alarm(c,id);
    if(a==null||!a.enabled){Log.i(ClockSchedule.TAG,"stale alarm "+id);return;}
    long now=System.currentTimeMillis();long planned=a.snoozeUntil>0?a.snoozeUntil:a.nextAt;
    if(planned>now+60_000L){ClockSchedule.scheduleAll(c,ClockSchedule.MODE_NORMAL);return;}   // early or out of date: put it back
    a.snoozeUntil=0;if(a.days==0)a.enabled=false;   // a one-time alarm turns itself off once it rings (snooze turns it back on)
    ClockStore.put(c,a);
    ClockSchedule.scheduleAll(c,ClockSchedule.MODE_NORMAL,a.id,planned>0?planned:now);
    ClockRing.start(c,ClockRing.KIND_ALARM,a.id,a.title(),a.snooze,a.sound);
  }

  static void fireTimer(Context c){
    ClockStore.Timer t=ClockStore.timer(c);if(t.state!=1)return;
    long now=System.currentTimeMillis();if(t.endAt-now>2000){ClockSchedule.scheduleTimer(c);return;}
    t.state=0;t.remaining=0;ClockStore.saveTimer(c,t);ClockRing.cancelTimerLive(c);
    ClockRing.start(c,ClockRing.KIND_TIMER,0,t.label.isEmpty()?"Timer":t.label,false,t.sound);
  }

  /** Something threw while handling a ring: ring anyway, on the backup channel. */
  static void emergency(Context c,String action){
    try{
      ClockRing.Record r=new ClockRing.Record();r.kind=ACTION_TIMER.equals(action)?ClockRing.KIND_TIMER:ClockRing.KIND_ALARM;r.label=r.kind==ClockRing.KIND_TIMER?"Timer":"Alarm";r.since=System.currentTimeMillis();
      ClockStore.prefs(c).edit().putInt("ring_kind",r.kind).putInt("ring_id",-1).putString("ring_label",r.label).putBoolean("ring_snooze",false).putLong("ring_since",r.since).commit();
      ClockRing.channels(c);c.getSystemService(NotificationManager.class).notify(ClockRing.NOTIF_RING,ClockRing.ringNotification(c,r,true));
    }catch(Throwable t){Log.e(ClockSchedule.TAG,"emergency ring failed",t);}
  }
}
