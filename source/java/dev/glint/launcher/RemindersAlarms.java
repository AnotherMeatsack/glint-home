package dev.glint.launcher;

import android.app.*;
import android.content.Context;
import android.content.Intent;
import android.graphics.*;
import android.graphics.drawable.Icon;
import android.net.Uri;
import java.text.DateFormat;
import java.util.Calendar;
import java.util.Date;

/**
 * Reminder alerts: one exact alarm per reminder (setExactAndAllowWhileIdle when exact alarms are allowed, otherwise a
 * short setWindow), fired into {@link RemindersReceiver}, which posts a notification with Complete and Snooze actions.
 * Everything is re-armed after a reboot, an app update, or a clock/time-zone change.
 */
final class RemindersAlarms {
  private RemindersAlarms(){}
  static final String CHANNEL="reminders",TAG="reminder";
  static final String FIRE="dev.glint.launcher.reminders.FIRE",COMPLETE="dev.glint.launcher.reminders.COMPLETE",SNOOZE="dev.glint.launcher.reminders.SNOOZE";
  static final long SNOOZE_FOR=60*60_000L;

  static PendingIntent fireIntent(Context c,long id,long at,boolean create){
    Intent i=new Intent(c,RemindersReceiver.class).setAction(FIRE).setData(Uri.parse("reminder://"+id)).putExtra("id",id).putExtra("at",at);
    return PendingIntent.getBroadcast(c,(int)(id&0x7fffffff),i,PendingIntent.FLAG_IMMUTABLE|(create?PendingIntent.FLAG_UPDATE_CURRENT:PendingIntent.FLAG_NO_CREATE));
  }
  /** Arms or disarms the alarm for one reminder after it changed. */
  static void sync(Context c,RemindersStore.Rem r){
    long at=RemindersStore.alertTime(r);
    if(at<=System.currentTimeMillis()||r.done){cancel(c,r.id);return;}
    AlarmManager am=c.getSystemService(AlarmManager.class);if(am==null)return;PendingIntent pi=fireIntent(c,r.id,at,true);
    try{
      if(am.canScheduleExactAlarms())am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,pi);
      else am.setWindow(AlarmManager.RTC_WAKEUP,at,5*60_000L,pi);
    }catch(SecurityException e){am.setWindow(AlarmManager.RTC_WAKEUP,at,5*60_000L,pi);}
  }
  static void cancel(Context c,long id){
    AlarmManager am=c.getSystemService(AlarmManager.class);PendingIntent pi=fireIntent(c,id,0,false);if(am!=null&&pi!=null){am.cancel(pi);pi.cancel();}
  }
  /** Re-arms every pending alert; posts any that came due in the last day while the phone was off. */
  static void rescheduleAll(Context c,boolean catchUp){
    RemindersStore s=RemindersStore.get(c);long now=System.currentTimeMillis();
    for(RemindersStore.Rem r:s.rems){long at=RemindersStore.alertTime(r);if(at==0)continue;
      if(at>now)sync(c,r);
      else if(catchUp&&at>now-24*3600_000L&&r.notified!=at&&s.list(r.list)!=null){post(c,r);r.notified=at;s.write(r);}}
  }

  static void channel(Context c){
    NotificationManager m=c.getSystemService(NotificationManager.class);if(m==null||m.getNotificationChannel(CHANNEL)!=null)return;
    NotificationChannel ch=new NotificationChannel(CHANNEL,"Reminders",NotificationManager.IMPORTANCE_HIGH);ch.setDescription("Alerts when a reminder is due");ch.setShowBadge(true);ch.enableVibration(true);m.createNotificationChannel(ch);
  }
  static void post(Context c,RemindersStore.Rem r){
    channel(c);NotificationManager nm=c.getSystemService(NotificationManager.class);if(nm==null)return;
    RemindersStore s=RemindersStore.get(c);int color=s.color(r.list);int nid=(int)(r.id&0x7fffffff);
    Intent open=new Intent(c,RemindersActivity.class).putExtra(RemindersActivity.EXTRA_REMINDER,r.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP).setData(Uri.parse("reminder://open/"+r.id));
    PendingIntent content=PendingIntent.getActivity(c,nid,open,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
    PendingIntent done=PendingIntent.getBroadcast(c,nid,new Intent(c,RemindersReceiver.class).setAction(COMPLETE).setData(Uri.parse("reminder://complete/"+r.id)).putExtra("id",r.id),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
    PendingIntent snooze=PendingIntent.getBroadcast(c,nid,new Intent(c,RemindersReceiver.class).setAction(SNOOZE).setData(Uri.parse("reminder://snooze/"+r.id)).putExtra("id",r.id),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
    String when=describe(c,r);String body=r.notes.trim().isEmpty()?when:when+"\n"+r.notes.trim();
    Notification.Builder b=new Notification.Builder(c,CHANNEL).setSmallIcon(Icon.createWithBitmap(glyph(c))).setColor(color).setContentTitle(r.title.isEmpty()?"Reminder":r.title).setContentText(when)
      .setStyle(new Notification.BigTextStyle().bigText(body)).setContentIntent(content).setAutoCancel(true).setCategory(Notification.CATEGORY_REMINDER).setShowWhen(true).setWhen(RemindersStore.alertTime(r)>0?RemindersStore.alertTime(r):System.currentTimeMillis())
      .addAction(new Notification.Action.Builder(Icon.createWithBitmap(glyph(c)),"Complete",done).build())
      .addAction(new Notification.Action.Builder(Icon.createWithBitmap(glyph(c)),"Snooze 1 Hour",snooze).build())
      .setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(new Notification.Builder(c,CHANNEL).setSmallIcon(Icon.createWithBitmap(glyph(c))).setColor(color).setContentTitle("Reminder").build());
    try{nm.notify(TAG,nid,b.build());}catch(SecurityException ignored){}   // notifications not allowed
  }
  static void dismiss(Context c,long id){try{c.getSystemService(NotificationManager.class).cancel(TAG,(int)(id&0x7fffffff));}catch(Exception ignored){}}

  /** "Today, 5:00 PM", "Tomorrow", "Wed, Dec 3, 9:00 AM"… */
  static String describe(Context c,RemindersStore.Rem r){
    if(r.due==0)return "";long day=RemindersStore.startOfDay(r.due),today=RemindersStore.startOfDay(System.currentTimeMillis());long diff=Math.round((day-today)/86_400_000.0);
    String d;if(diff==0)d="Today";else if(diff==1)d="Tomorrow";else if(diff==-1)d="Yesterday";
    else{Calendar a=Calendar.getInstance(),b=Calendar.getInstance();b.setTimeInMillis(r.due);d=new java.text.SimpleDateFormat(a.get(Calendar.YEAR)==b.get(Calendar.YEAR)?"EEE, MMM d":"EEE, MMM d, yyyy",java.util.Locale.getDefault()).format(new Date(r.due));}
    if(r.hasTime)d+=", "+android.text.format.DateFormat.getTimeFormat(c).format(new Date(r.due));
    return d;
  }
  static Bitmap glyph;
  static Bitmap glyph(Context c){
    if(glyph!=null)return glyph;int s=Math.round(24*c.getResources().getDisplayMetrics().density);Bitmap b=Bitmap.createBitmap(s,s,Bitmap.Config.ARGB_8888);Canvas cv=new Canvas(b);
    NotesUi.Icon ic=new NotesUi.Icon("checklist",0xFFFFFFFF);ic.weight(2.2f);ic.setBounds(0,0,s,s);ic.draw(cv);glyph=b;return b;
  }
}
