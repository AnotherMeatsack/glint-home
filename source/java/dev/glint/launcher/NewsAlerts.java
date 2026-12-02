package dev.glint.launcher;
import android.app.*;
import android.app.job.*;
import android.content.*;
import org.json.*;
import java.util.*;

/** Optional public-headline alerts. No mail, message or AI access. Android schedules delivery. */
public class NewsAlerts extends JobService {
 static final int JOB=281126,NOTICE=281127;static final String CHANNEL="rose_news";
 volatile boolean stopped;
 static void schedule(Context c,boolean enabled){JobScheduler s=c.getSystemService(JobScheduler.class);if(!enabled){s.cancel(JOB);return;}s.schedule(new JobInfo.Builder(JOB,new ComponentName(c,NewsAlerts.class)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(6*3600000L,3600000L).setPersisted(true).build());}
 @Override public boolean onStartJob(JobParameters params){stopped=false;new Thread(()->{
  try{
   android.content.SharedPreferences p=getSharedPreferences("assistant",0);if(!p.getBoolean("news_alerts",false))return;
   JSONArray items=new JSONArray();for(int i=0;i<NewsReader.NAMES.length&&!stopped;i++)if(p.getBoolean("feed_"+i,true))try{JSONArray feed=NewsReader.feed(i);for(int j=0;j<feed.length();j++)items.put(feed.get(j));}catch(Exception ignored){}
   if(stopped||items.length()==0)return;
   Set<String> known=new HashSet<>(p.getStringSet("news_seen",new HashSet<>()));boolean seeded=p.getBoolean("news_seeded",false);String first="";int count=0;Set<String> next=new HashSet<>();
   for(int i=0;i<items.length();i++){JSONObject item=items.getJSONObject(i);String link=item.optString("link");next.add(link);if(!known.contains(link)){count++;if(first.isEmpty())first=item.optString("title");}}
   if(stopped)return;
   p.edit().putStringSet("news_seen",next).putBoolean("news_seeded",true).putString("news",items.toString()).putString("news_updated",new java.text.SimpleDateFormat("MMM d, h:mm a",Locale.US).format(new Date())).apply();
   if(seeded&&count>0&&p.getBoolean("news_alerts",false)){
    NotificationManager manager=getSystemService(NotificationManager.class);manager.createNotificationChannel(new NotificationChannel(CHANNEL,"Your creative news",NotificationManager.IMPORTANCE_DEFAULT));
    Intent open=new Intent(this,AssistantActivity.class).putExtra("page","News");PendingIntent click=PendingIntent.getActivity(this,NOTICE,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
    String title=count==1?"A new story for you":count+" new stories in your feeds";
    manager.notify(NOTICE,new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle(title).setContentText(first).setStyle(new Notification.BigTextStyle().bigText(first)).setContentIntent(click).setAutoCancel(true).build());
   }
  }catch(Exception ignored){}finally{if(!stopped)jobFinished(params,false);}
 }).start();return true;}
 @Override public boolean onStopJob(JobParameters params){stopped=true;return true;}
}
