package dev.glint.launcher;

import android.app.*;
import android.app.job.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.*;
import android.graphics.drawable.Icon;
import java.util.*;

/** New-mail alerts: every 15 minutes (Android decides exactly when) checks iCloud for new Primary mail. */
public class MailNotify extends JobService {
  static final int JOB=318701;static final String CHANNEL="mail",GROUP="dev.glint.launcher.MAIL";
  volatile boolean stopped;

  static void schedule(Context c,boolean on){
    JobScheduler s=c.getSystemService(JobScheduler.class);if(s==null)return;
    if(!on){s.cancel(JOB);return;}
    if(s.getPendingJob(JOB)!=null)return;
    s.schedule(new JobInfo.Builder(JOB,new ComponentName(c,MailNotify.class)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(15*60_000L,5*60_000L).setPersisted(true).build());
  }
  static void channel(Context c){NotificationManager m=c.getSystemService(NotificationManager.class);NotificationChannel ch=new NotificationChannel(CHANNEL,"Mail",NotificationManager.IMPORTANCE_HIGH);ch.setDescription("New mail in your Primary inbox");ch.setShowBadge(true);m.createNotificationChannel(ch);}
  static boolean allowed(Context c){return c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED&&c.getSharedPreferences("mail",0).getBoolean("notify",true);}

  @Override public boolean onStartJob(JobParameters params){
    stopped=false;
    new Thread(()->{
      try{
        if(MailStore.credentials(this)==null){schedule(this,false);return;}
        ArrayList<MailStore.Msg> fresh=MailStore.checkNew(this);
        if(stopped||fresh.isEmpty()||!allowed(this)||MailActivity.visible)return;
        HashMap<String,Integer> overrides=new HashMap<>();HashSet<String> vip=new HashSet<>();
        try(Cursor q=MailStore.db(this).rawQuery("SELECT addr,vip,cat FROM sender",null)){while(q.moveToNext()){if(q.getInt(1)!=0)vip.add(q.getString(0));if(!q.isNull(2))overrides.put(q.getString(0),q.getInt(2));}}
        String me=MailStore.get(this).address();
        ArrayList<MailStore.Msg> primary=new ArrayList<>();
        for(MailStore.Msg m:fresh)if(vip.contains(m.fromAddr)||MailClassifier.compute(m,overrides,me)==MailClassifier.PRIMARY)primary.add(m);
        if(primary.isEmpty())return;
        post(this,primary);
      }catch(Exception ignored){}
      finally{if(!stopped)jobFinished(params,false);}
    },"mail-notify").start();
    return true;
  }
  @Override public boolean onStopJob(JobParameters params){stopped=true;return true;}

  static void post(Context c,List<MailStore.Msg> msgs){
    channel(c);NotificationManager nm=c.getSystemService(NotificationManager.class);Icon small=Icon.createWithBitmap(glyph(c));
    int shown=0;
    for(int i=0;i<msgs.size()&&shown<6;i++,shown++){MailStore.Msg m=msgs.get(i);
      Intent open=new Intent(c,MailActivity.class).setAction("dev.glint.launcher.MAIL_OPEN."+m.uid).putExtra("folder",m.folder).putExtra("uid",m.uid).putExtra("validity",m.validity).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP);
      PendingIntent pi=PendingIntent.getActivity(c,(int)(m.uid&0x7fffffff),open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
      Notification pub=new Notification.Builder(c,CHANNEL).setSmallIcon(small).setContentTitle("Mail").setContentText("New message").setColor(0xFF0A84FF).build();
      String body=m.subjectOrEmpty()+(m.preview.isEmpty()?"":"\n"+m.preview);
      Notification n=new Notification.Builder(c,CHANNEL).setSmallIcon(small).setColor(0xFF0A84FF).setContentTitle(m.sender()).setContentText(m.subjectOrEmpty())
        .setStyle(new Notification.BigTextStyle().bigText(body)).setWhen(m.date).setShowWhen(true).setContentIntent(pi).setAutoCancel(true)
        .setCategory(Notification.CATEGORY_EMAIL).setGroup(GROUP).setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(pub).build();
      nm.notify("mail",(int)(m.uid&0x7fffffff),n);
    }
    if(msgs.size()>1){
      Intent open=new Intent(c,MailActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
      PendingIntent pi=PendingIntent.getActivity(c,JOB,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
      Notification sum=new Notification.Builder(c,CHANNEL).setSmallIcon(small).setColor(0xFF0A84FF).setContentTitle(msgs.size()+" new messages").setGroup(GROUP).setGroupSummary(true).setContentIntent(pi).setAutoCancel(true).setVisibility(Notification.VISIBILITY_PRIVATE).build();
      nm.notify("mail",JOB,sum);
    }
  }
  static void cancel(Context c,long uid){try{c.getSystemService(NotificationManager.class).cancel("mail",(int)(uid&0x7fffffff));}catch(Exception ignored){}}
  static void cancelAll(Context c){try{NotificationManager nm=c.getSystemService(NotificationManager.class);for(android.service.notification.StatusBarNotification s:nm.getActiveNotifications())if("mail".equals(s.getTag()))nm.cancel(s.getTag(),s.getId());}catch(Exception ignored){}}

  static Bitmap glyph(Context c){
    int s=Glint.dp(c,24);Bitmap b=Bitmap.createBitmap(s,s,Bitmap.Config.ARGB_8888);Canvas cv=new Canvas(b);
    android.graphics.drawable.Drawable d=MailViews.icon(c,"envelope",0xFFFFFFFF);d.setBounds(0,0,s,s);d.draw(cv);return b;
  }
}
