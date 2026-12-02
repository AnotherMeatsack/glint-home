package dev.glint.launcher;

import android.app.Notification;
import android.content.*;
import android.os.SystemClock;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Source-aware live work and local drafts. The paired Mac exchanges files, never account credentials. */
final class AgentWorkspace {
  static final String[] PROVIDERS={"codex","claude"};
  static String name(String p){return p.equals("claude")?"Claude":p.equals("codex")?"Codex":"ChatGPT";}
  static String pkg(String p){return p.equals("claude")?"com.anthropic.claude":"com.openai.chatgpt";}
  static final class Item {
    String key="",id="",provider="",source="",title="",body="",activity="",phase="observed";
    long updated;boolean managed,queueable,saved;LiveHub.Note note;JSONArray trace=new JSONArray();
    String phaseText(){if(saved)return phase.equals("ready")?"Saved reply":phase.equals("needs")?"Saved request":"Saved update";switch(phase){case "working":return managed?"Answering":"Working";case "ready":return "Ready";case "needs":return "Needs you";case "queued":return "Waiting for Mac";case "failed":return "Couldn’t finish";case "stopped":return "Stopped";case "empty":return "Ready when you are";default:return "Last seen";}}
    int color(){if(saved)return Glint.INK3;return phase.equals("needs")||phase.equals("failed")?Glint.UNAVAILABLE:phase.equals("working")||phase.equals("queued")?Glint.SYNCED:phase.equals("ready")?Glint.LIVE:Glint.INK3;}
    boolean running(){return !saved&&phase.equals("working");}
  }
  final HomeActivity h;final android.content.SharedPreferences prefs;
  JSONObject state=new JSONObject();long modified;final Set<String> writing=new HashSet<>();
  JSONObject usageState=new JSONObject();long usageModified;
  AgentWorkspace(HomeActivity h){this.h=h;prefs=h.getSharedPreferences("live_workspace",0);}
  File folder(){return new File(h.getExternalFilesDir(null),"workspace");}
  boolean refresh(){
    refreshUsage();
    File f=new File(folder(),"state.json");long at=f.lastModified();if(at==modified)return false;
    if(!f.isFile()||f.length()>600000)return false;
    try(FileInputStream in=new FileInputStream(f)){JSONObject next=new JSONObject(new String(HomeImport.read(in,600000),StandardCharsets.UTF_8));state=next;modified=at;
      JSONArray receipts=state.optJSONArray("receipts");
      if(receipts!=null)for(int i=0;i<receipts.length();i++){JSONObject r=receipts.optJSONObject(i);if(r==null)continue;String id=r.optString("id");if(id.matches("[a-zA-Z0-9_-]{8,80}"))new File(new File(folder(),"outbox"),id+".json").delete();}
      return true;
    }catch(Exception e){return false;}
  }
  void refreshUsage(){
    File f=new File(folder(),"usage-state.json");long at=f.lastModified();
    if(at==usageModified||!f.isFile()||f.length()>8192)return;
    try(FileInputStream in=new FileInputStream(f)){
      usageState=new JSONObject(new String(HomeImport.read(in,8192),StandardCharsets.UTF_8));usageModified=at;
    }catch(Exception ignored){}
  }
  boolean phoneOnly(){return !Edition.PERSONAL&&!state.has("syncedAt");}
  static boolean freshConnection(JSONObject state,long now){long at=state.optLong("syncedAt"),age=now-at;return state.optBoolean("connected")&&at>0&&age>=0&&age<15000;}
  boolean connected(){return freshConnection(state,System.currentTimeMillis());}
  boolean chatReady(String p){JSONObject caps=state.optJSONObject("capabilities");return connected()&&caps!=null&&caps.optBoolean(p);}
  String providerHint(String p){JSONObject hints=state.optJSONObject("providerHints");return connected()&&hints!=null?hints.optString(p):"";}
  String selectedProvider(){return "claude".equals(prefs.getString("provider","codex"))?"claude":"codex";}
  void provider(String p){prefs.edit().putString("provider",p).putLong("picked",System.currentTimeMillis()).apply();}
  void latest(String p){provider(p);prefs.edit().remove("selected_"+p).apply();}
  void select(Item i){provider(i.provider);prefs.edit().putString("selected_"+i.provider,i.key).apply();}
  String draft(Item i){return prefs.getString("draft_"+i.key,"");}
  void draft(Item i,String text){prefs.edit().putString("draft_"+i.key,text).apply();}
  JSONObject pending(Item i){try{return new JSONObject(prefs.getString("pending_"+i.key,""));}catch(Exception e){return null;}}
  void rememberPending(Item i,String id,String text,String conversation){
    try{JSONObject p=new JSONObject().put("id",id).put("text",text).put("key",i.key).put("provider",i.provider);
      android.content.SharedPreferences.Editor edit=prefs.edit().putString("pending_"+i.key,p.toString());
      if(!i.queueable)edit.putString("pending_chat:"+conversation,p.toString());edit.apply();
    }catch(Exception ignored){}
  }
  void finishPending(String id,boolean success){
    android.content.SharedPreferences.Editor edit=prefs.edit();
    for(Map.Entry<String,?> entry:prefs.getAll().entrySet())if(entry.getKey().startsWith("pending_"))try{
      JSONObject p=new JSONObject(String.valueOf(entry.getValue()));if(!id.equals(p.optString("id")))continue;
      edit.remove(entry.getKey());String key="draft_"+p.optString("key");if(success&&prefs.getString(key,"").equals(p.optString("text")))edit.remove(key);
    }catch(Exception ignored){}edit.apply();
  }
  List<Item> items(String provider){
    ArrayList<Item> out=new ArrayList<>();
    JSONArray chats=state.optJSONArray("chats");if(chats!=null)for(int i=chats.length()-1;i>=0;i--){JSONObject o=chats.optJSONObject(i);if(o!=null&&provider.equals(o.optString("provider")))out.add(fromJson(o,"chat:"));}
    if(provider.equals("codex")){
      JSONArray tasks=state.optJSONArray("tasks");if(tasks!=null)for(int i=0;i<tasks.length();i++){JSONObject o=tasks.optJSONObject(i);if(o!=null)out.add(fromJson(o,"task:"));}
      JSONObject status=usageState.optJSONObject("codexStatus");
      if(status!=null){
        Item signal=fromJson(status,"task:");
        long now=System.currentTimeMillis();
        signal.saved=!AgentUsage.sourceConnected(this,usageState,now);
        Item match=null;
        for(Item candidate:out)if(candidate.key.equals(signal.key)){match=candidate;break;}
        if(match==null)out.add(signal);
        else if(!signal.saved && (signal.phase.equals("needs") || match.saved && signal.updated>=match.updated)){
          match.saved=false;match.phase=signal.phase;match.updated=signal.updated;
          if(signal.phase.equals("needs")||match.body.isEmpty())match.body=signal.body;
        }
      }
      if(out.isEmpty()){Item x=new Item();x.key="codex:empty";x.provider=provider;x.source="Mac";x.title="No confirmed Codex request";x.body=connected()?"Your recent Codex tasks will appear here.":"Link your Mac to follow coding tasks and queue a next step from Home.";x.phase="empty";out.add(x);}
    }else {
      Item primary=phone(provider);
      out.add(primary);
      for(LiveHub.Note note:h.hub.recent()){
        if(!note.pkg.equals(pkg(provider)) || (note==primary.note && primary.phase.equals("needs")) || !Today.AgentPage.asks(note))continue;
        Item i=new Item();i.provider=provider;i.key="note:"+note.key;i.note=note;i.updated=note.time;
        i.source="On your phone";i.phase="needs";i.title=note.title;i.body=note.text;out.add(i);
      }
    }
    return out;
  }
  Item current(){return current(selectedProvider());}
  Item current(String p){
    List<Item> list=items(p);String key=prefs.getString("selected_"+p,"");for(Item i:list)if(i.key.equals(key))return i;
    return latestAttention(list);
  }
  Item attention(String p){return latestAttention(items(p));}
  static Item latestAttention(List<Item> list){
    long now=System.currentTimeMillis();
    Item best=null;
    int bestRank=-1;
    for(Item item:list){
      if(item.updated>now)continue;
      int rank=item.phase.equals("empty")?0:!item.saved&&item.phase.equals("needs")?3:!item.saved?2:1;
      if(rank>bestRank || rank==bestRank && item.updated>best.updated){best=item;bestRank=rank;}
    }
    if(best!=null)return best;
    Item empty=new Item();empty.provider=list.get(0).provider;empty.key=empty.provider+":unconfirmed";
    empty.title=name(empty.provider);empty.body="No confirmed update available.";empty.phase="empty";return empty;
  }
  Item fromJson(JSONObject o,String prefix){
    Item i=new Item();i.id=o.optString("id");i.key=prefix+i.id;i.provider=o.optString("provider","codex");i.source=o.optString("source","Mac");i.title=clean(o.optString("title"),160);i.body=clean(o.optString("body"),24000);i.activity=clean(o.optString("activity"),220);i.phase=o.optString("phase","observed");i.updated=o.optLong("updated");i.managed=o.optBoolean("managed");i.queueable=o.optBoolean("queueable");i.saved=!connected();i.trace=o.optJSONArray("trace");if(i.trace==null)i.trace=new JSONArray();if(i.saved&&i.phase.equals("working")){i.phase="observed";i.activity="Mac offline · saved update";}return i;
  }
  static String clean(String t,int max){return AgentFeed.limit(t==null?"":t,max);}
  static boolean usefulTitle(String s){return s!=null&&!s.trim().isEmpty()&&!s.matches("(?i)^.*\\.local$")&&!chatter(s);}
  static boolean metadata(String s){return s.trim().matches("(?i)^([+−-]?\\d+|\\d+ files? changed.*|[+−-]\\d+\\s+[+−-]\\d+|\\d+(\\.\\d+)?\\s*(sol|astra|terra|high|medium|low).*)$");}
  static boolean chatter(String text){
    String s=text.trim();
    if(metadata(s)||s.matches("(?i)^.*\\.local$"))return true;
    if(s.matches("(?is)^(ran|running)\\s+.*"))return true;
    if(s.matches("(?is)^(read|edited|viewed|searched|explored|listed|updated)\\s+\\d+\\s+(files?|commands?|searches?).*"))return true;
    if(s.matches("(?is)^(script|command|tool) (completed|failed|running).*"))return true;
    return s.startsWith("/Users/")||s.startsWith("$ ")||s.startsWith("<environment_context>");
  }
  Item phone(String p){
    Item i=new Item();i.provider=p;i.key="phone:"+p;i.source="On your phone";String app=pkg(p);
    LiveHub.Note n=h.hub.latestFrom(app);i.note=n;
    AppMirror.Snapshot m=AppMirror.enabled(h)?AppMirror.load(h,app):null;
    if(m!=null&&(!m.lines.isEmpty())&&(n==null||m.at>=n.time-5000)){
      i.updated=m.changedAt;i.title=usefulTitle(m.title)?m.title:"";
      ArrayList<String> reply=m.reply();StringBuilder body=new StringBuilder();for(String r:reply)if(!chatter(r)){if(body.length()>0)body.append("\n\n");body.append(r);}
      i.body=body.toString();AppMirror.Line mine=m.lastMine();
      if(i.title.isEmpty()&&mine!=null&&!chatter(mine.text))i.title=clean(mine.text,110).replace('\n',' ');
      if(i.title.isEmpty()&&body.length()>0)i.title=clean(body.toString(),110).replace('\n',' ');
      if(m.needs&&System.currentTimeMillis()-m.at<120000){i.phase="needs";i.activity=m.ask.isEmpty()?name(p)+" is waiting for you":m.ask;}
      else if(m.working&&System.currentTimeMillis()-m.at<30000){i.phase="working";i.activity="Answering when you last looked";}
      else{i.phase="observed";i.activity="Last visible update · "+Today.relativeTime(i.updated);}
    }else if(n!=null){i.title=n.title;i.body=n.text;i.updated=n.time;i.phase=Today.AgentPage.asks(n)?"needs":"ready";i.activity=i.phase.equals("needs")?"A response is waiting for you":"New reply · "+Today.relativeTime(n.time);}
    else{
      i.phase="empty";i.title="No confirmed "+name(p)+" request";i.body=phoneOnly()?"Write a draft here. Replies from "+name(p)+" can appear here when you allow notifications.":"Start a "+name(p)+" draft or choose a conversation.";i.activity=phoneOnly()?"":chatReady(p)?"Your Mac is ready":!providerHint(p).isEmpty()?"Claude needs a Mac sign-in":"A quiet place to pick up a thought";
    }
    if(i.title.isEmpty())i.title="Your latest "+name(p)+" conversation";
    if(i.body.isEmpty()&&!i.phase.equals("working")&&!i.phase.equals("needs"))i.body="No answer text in the last visible update. You can still start a Home chat or keep a draft here.";
    return i;
  }
  Notification.Action replyAction(Item i){
    if(i.note==null||i.note.actions==null)return null;
    LiveHub.Note current=h.hub.latestFrom(pkg(i.provider));if(current==null||!current.key.equals(i.note.key))return null;
    for(Notification.Action a:i.note.actions)if(a!=null&&a.actionIntent!=null&&LiveHub.needsReply(a)&&current.actions!=null)
      for(Notification.Action live:current.actions)if(live!=null&&a.actionIntent.equals(live.actionIntent)&&LiveHub.needsReply(live))return live;
    return null;
  }
  String route(Item i){
    if(i.queueable)return connected()?"Queues a follow-up for this Mac task’s next turn.":"Mac offline. Your draft stays on Home.";
    if(replyAction(i)!=null)return "Replies through "+name(i.provider)+" without leaving Home.";
    if(!providerHint(i.provider).isEmpty())return providerHint(i.provider);
    if(chatReady(i.provider))return i.managed?"Home chat · answered on your Mac":i.phase.equals("empty")?"Start a Home chat, answered on your Mac.":"Starts a Home chat on your Mac, using this update as context.";
    return phoneOnly()?"Draft on this phone":"Your draft stays on Home. Link your Mac for a Home chat.";
  }
  boolean canSend(Item i){return replyAction(i)!=null||(i.queueable?connected():chatReady(i.provider));}
  interface Sent{void result(String id,String error);}
  void send(Item item,String text,Sent callback){
    Notification.Action nativeReply=replyAction(item);
    if(nativeReply!=null){boolean ok=h.hub.act(item.note,nativeReply,text,h);callback.result(ok?"native":"",ok?"":"That reply action expired. Your draft is kept.");return;}
    if(item.note!=null&&item.note.actions!=null)for(Notification.Action action:item.note.actions){
      if(action!=null&&LiveHub.needsReply(action)){callback.result("","That reply action expired. Your draft is kept.");return;}
    }
    if(!canSend(item)){callback.result("","Your Mac is offline. Your draft is kept.");return;}
    String id=UUID.randomUUID().toString(),conversation=item.managed?item.id:UUID.randomUUID().toString();
    if(pending(item)!=null||!writing.add(item.key)){callback.result("","This request is already pending.");return;}
    String originalSelection=prefs.getString("selected_"+item.provider,"");
    h.bg(()->{try{JSONObject cmd=new JSONObject().put("id",id).put("kind",item.queueable?"queue":"chat").put("provider",item.provider).put("text",text).put("conversation",conversation).put("task",item.queueable?item.id:"").put("context",item.managed?"":clean(item.title+"\n\n"+item.body,8000));
      writeRequest(id,cmd);h.handler.post(()->{
        writing.remove(item.key);
        rememberPending(item,id,text,conversation);
        if(!item.queueable&&selectedProvider().equals(item.provider)&&prefs.getString("selected_"+item.provider,"").equals(originalSelection))
          prefs.edit().putString("selected_"+item.provider,"chat:"+conversation).apply();
        callback.result(id,"");
      });
    }catch(Exception e){h.handler.post(()->{writing.remove(item.key);callback.result("","Couldn’t save this request. Your draft is kept.");});}});
  }
  void writeRequest(String id,JSONObject cmd)throws Exception{
    File dir=new File(folder(),"outbox");if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("outbox");File tmp=new File(dir,id+".pending"),dest=new File(dir,id+".json");
    try(FileOutputStream out=new FileOutputStream(tmp)){out.write(cmd.toString().getBytes(StandardCharsets.UTF_8));out.getFD().sync();}
    if(!tmp.renameTo(dest))throw new IOException("request");
  }
  void stop(Item i){if(!i.managed||!i.running())return;h.bg(()->{try{String id=UUID.randomUUID().toString();writeRequest(id,new JSONObject().put("id",id).put("kind","cancel").put("conversation",i.id));h.handler.post(()->h.toast("Stopping Home chat…"));}catch(Exception e){h.handler.post(()->h.toast("Couldn’t reach your Mac"));}});}
  JSONObject receipt(String id){JSONArray a=state.optJSONArray("receipts");for(int n=0;a!=null&&n<a.length();n++){JSONObject r=a.optJSONObject(n);if(r!=null&&id.equals(r.optString("id")))return r;}return null;}
  JSONArray kept(){try{return new JSONArray(prefs.getString("kept","[]"));}catch(Exception e){return new JSONArray();}}
  boolean removeKept(String id){
    JSONArray entries=kept();
    for(int i=0;i<entries.length();i++){
      JSONObject entry=entries.optJSONObject(i);
      if(entry!=null&&id.equals(entry.optString("id"))){
        entries.remove(i);
        prefs.edit().putString("kept",entries.toString()).remove("draft_kept:"+id).apply();
        return true;
      }
    }
    return false;
  }
  String keptId(Item item){
    JSONArray list=kept();for(int n=0;n<list.length();n++){JSONObject entry=list.optJSONObject(n);if(entry!=null&&item.provider.equals(entry.optString("provider"))&&item.title.equals(entry.optString("title"))&&item.body.equals(entry.optString("body")))return entry.optString("id");}
    return "";
  }
  boolean isKept(Item item){return !keptId(item).isEmpty();}
  void keep(Item i){
    if(isKept(i)){h.toast("Already kept on Home");return;}
    if(i.body.isEmpty()||i.phase.equals("empty")){h.toast("No reply to keep yet");return;}
    JSONArray out=new JSONArray();try{out.put(new JSONObject().put("id",UUID.randomUUID().toString()).put("provider",i.provider).put("title",i.title).put("body",i.body).put("source",i.source).put("updated",i.updated).put("at",System.currentTimeMillis()));JSONArray old=kept();for(int n=0;n<old.length()&&out.length()<20;n++)out.put(old.get(n));prefs.edit().putString("kept",out.toString()).apply();h.toast("Kept on Home");}catch(Exception e){h.toast("Couldn’t keep this reply");}
  }
}
