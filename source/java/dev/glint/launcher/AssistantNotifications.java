package dev.glint.launcher;
import android.app.Notification;
import android.service.notification.*;
import org.json.*;
/**
 * Opt-in notification access. Feeds Home's in-memory live state (latest notification, now playing) and,
 * only for apps explicitly selected in Assistant, the encrypted local inbox. No network activity.
 */
public class AssistantNotifications extends NotificationListenerService {
  @Override public void onListenerConnected(){
    super.onListenerConnected();
    LiveHub.get(this).connected(new LiveHub.NotificationListenerServiceRef(){
      public void cancel(String key){cancelNotification(key);}
      public StatusBarNotification[] active(){return getActiveNotifications();}
      public int filter(){return getCurrentInterruptionFilter();}
      public void filter(int f){requestInterruptionFilter(f);}
    });
  }
  @Override public void onInterruptionFilterChanged(int filter){LiveHub.get(this).filterChanged();}
  @Override public void onListenerDisconnected(){LiveHub.get(this).disconnected();super.onListenerDisconnected();}
  @Override public void onNotificationRemoved(StatusBarNotification sbn){LiveHub.get(this).removed(sbn);}
  @Override public void onNotificationPosted(StatusBarNotification sbn) {
    LiveHub.get(this).posted(sbn);
    String pkg=sbn.getPackageName();
    if(!getSharedPreferences("assistant",0).getBoolean("watch_"+pkg,false))return;
    Notification n=sbn.getNotification();
    if((n.flags&Notification.FLAG_GROUP_SUMMARY)!=0)return;
    CharSequence title=n.extras.getCharSequence(Notification.EXTRA_TITLE);
    CharSequence text=n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT);
    if(text==null||text.length()==0)text=n.extras.getCharSequence(Notification.EXTRA_TEXT);
    if(text==null||text.length()==0)return;
    final CharSequence ftitle=title,ftext=text;
    INBOX.execute(()->{try {
      synchronized(AssistantNotifications.class) {
        String saved=SecretStore.read(this,"inbox");JSONArray old=saved.isEmpty()?new JSONArray():new JSONArray(saved);
        JSONObject item=new JSONObject().put("package",pkg).put("title",limit(ftitle,160)).put("text",limit(ftext,2400)).put("time",sbn.getPostTime()).put("key",sbn.getKey());
        JSONArray items=new JSONArray();items.put(item);
        long cutoff=System.currentTimeMillis()-7L*86400000;
        for(int i=0;i<old.length()&&items.length()<50;i++){
          JSONObject o=old.getJSONObject(i);
          if(o.optLong("time")>=cutoff&&!o.optString("key").equals(sbn.getKey()))items.put(o);
        }
        SecretStore.save(this,"inbox",items.toString());
      }
    }catch(Exception ignored){}});
  }
  static final java.util.concurrent.ExecutorService INBOX=java.util.concurrent.Executors.newSingleThreadExecutor();
  private String limit(CharSequence s,int max){if(s==null)return "";String v=s.toString();return v.length()>max?v.substring(0,max):v;}
}
