package dev.glint.launcher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Due alarms (post the notification), the notification's Complete and Snooze actions, and re-arming after boot, an
 * app update or a clock change. Store work runs on the main thread (where the store lives); the receiver stays alive
 * until the database writes are on disk.
 */
public class RemindersReceiver extends BroadcastReceiver {
  @Override public void onReceive(Context context,Intent intent){
    Context c=context.getApplicationContext();String action=intent.getAction();if(action==null)return;
    RemindersStore s=RemindersStore.get(c);long id=intent.getLongExtra("id",-1);RemindersStore.Rem r=id>=0?s.rem(id):null;
    switch(action){
      case RemindersAlarms.FIRE:{
        if(r==null||r.done)break;long at=intent.getLongExtra("at",0),want=RemindersStore.alertTime(r);
        // Only if the reminder still wants this alert (it may have been edited since the alarm was set).
        if(want>0&&Math.abs(want-at)<60_000L&&r.notified!=want){RemindersAlarms.post(c,r);r.notified=want;s.write(r);}
        else if(want>System.currentTimeMillis())RemindersAlarms.sync(c,r);
        break;}
      case RemindersAlarms.COMPLETE:if(r!=null&&!r.done)s.setDone(r,true);RemindersAlarms.dismiss(c,id);break;
      case RemindersAlarms.SNOOZE:if(r!=null&&!r.done)s.snooze(r,System.currentTimeMillis()+RemindersAlarms.SNOOZE_FOR);RemindersAlarms.dismiss(c,id);break;
      case Intent.ACTION_BOOT_COMPLETED:case Intent.ACTION_MY_PACKAGE_REPLACED:RemindersAlarms.rescheduleAll(c,true);break;
      case Intent.ACTION_TIME_CHANGED:case Intent.ACTION_TIMEZONE_CHANGED:RemindersAlarms.rescheduleAll(c,false);break;
      default:return;
    }
    PendingResult pr=goAsync();new Thread(()->{try{s.flush();}finally{pr.finish();}},"reminders-flush").start();
  }
}
