package dev.glint.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import org.json.*;
import java.util.*;

/** Bounded arrangement history. Only pages, folders, dock and app labels enter a backup. */
final class HomeHistory implements SharedPreferences.OnSharedPreferenceChangeListener {
  static final String KIND="glint-home-layout";
  static final String[] KEYS={"home_apps_v1","home_pages_more_v1","dock_apps_v1","folders_v1",HomePages.HIDDEN,HomePages.STACK};
  static final int LIMIT=12,MAX_BYTES=1024*1024;
  final SharedPreferences studio,history;
  final Handler handler=new Handler(Looper.getMainLooper());
  final Runnable save=this::flush;
  boolean applying,closed;
  /** Told (after the current message) whenever a new step is recorded, so Undo and Redo always show what's true. */
  Runnable changed;

  HomeHistory(Context context){
    studio=context.getSharedPreferences("studio",0);history=context.getSharedPreferences("home_history_v1",0);
    if(!history.contains("current"))history.edit().putString("current",snapshot()).commit();else flush();
    studio.registerOnSharedPreferenceChangeListener(this);
  }
  static boolean layoutKey(String key){if(key==null)return false;for(String k:KEYS)if(k.equals(key))return true;return key.startsWith("name:");}
  String snapshot(){
    try{
      JSONObject values=new JSONObject(),names=new JSONObject();
      for(String key:KEYS){
        String value=studio.getString(key,null);
        if(value==null&&(key.equals(HomePages.HIDDEN)||key.equals(HomePages.STACK)))continue;
        values.put(key,value==null?JSONObject.NULL:value);
      }
      ArrayList<String> keys=new ArrayList<>(studio.getAll().keySet());Collections.sort(keys);
      for(String key:keys)if(key.startsWith("name:"))names.put(key,studio.getString(key,""));
      return new JSONObject().put("kind",KIND).put("version",1).put("values",values).put("names",names).toString();
    }catch(JSONException e){throw new IllegalStateException(e);}
  }
  @Override public void onSharedPreferenceChanged(SharedPreferences p,String key){
    if(!closed&&!applying&&layoutKey(key)){handler.removeCallbacks(save);handler.postDelayed(save,180);}
  }
  JSONArray stack(String key){try{return new JSONArray(history.getString(key,"[]"));}catch(JSONException e){return new JSONArray();}}
  static JSONArray push(JSONArray old,String value){
    JSONArray next=new JSONArray();next.put(value);
    for(int i=0;i<old.length()&&next.length()<LIMIT;i++){next.put(old.optString(i));}
    return next;
  }
  static JSONArray tail(JSONArray old){JSONArray next=new JSONArray();for(int i=1;i<old.length();i++)next.put(old.optString(i));return next;}
  void flush(){
    handler.removeCallbacks(save);if(closed||applying)return;
    String next=snapshot(),current=history.getString("current",next);
    if(next.equals(current))return;
    history.edit().putString("undo",push(stack("undo"),current).toString()).putString("redo","[]").putString("current",next).commit();
    if(changed!=null)handler.post(changed);
  }
  void acceptCurrent(){handler.removeCallbacks(save);history.edit().putString("current",snapshot()).commit();}
  boolean canUndo(){flush();return stack("undo").length()>0;}
  boolean canRedo(){flush();return stack("redo").length()>0;}
  boolean undo(){return step("undo","redo");}
  boolean redo(){return step("redo","undo");}
  boolean step(String from,String to){
    flush();JSONArray entries=stack(from);if(entries.length()==0)return false;
    String before=snapshot(),target=entries.optString(0);
    if(!apply(target))return false;
    history.edit().putString(from,tail(entries).toString()).putString(to,push(stack(to),before).toString()).putString("current",snapshot()).commit();return true;
  }
  boolean restore(String raw){
    try{validate(raw);}catch(JSONException e){return false;}
    flush();String before=snapshot();
    if(!apply(raw))return false;
    if(before.equals(snapshot()))return true;
    history.edit().putString("undo",push(stack("undo"),before).toString()).putString("redo","[]").putString("current",snapshot()).commit();return true;
  }
  boolean apply(String raw){
    try{
      JSONObject root=validate(raw),values=root.getJSONObject("values"),names=root.getJSONObject("names");
      SharedPreferences.Editor edit=studio.edit();
      for(String key:KEYS){if(values.isNull(key))edit.remove(key);else edit.putString(key,values.getString(key));}
      for(String key:studio.getAll().keySet())if(key.startsWith("name:"))edit.remove(key);
      for(Iterator<String> it=names.keys();it.hasNext();){String key=it.next();edit.putString(key,names.getString(key));}
      applying=true;try{return edit.commit();}finally{applying=false;handler.removeCallbacks(save);}
    }catch(JSONException e){return false;}
  }
  static JSONObject validate(String raw)throws JSONException{
    if(raw==null||raw.length()>MAX_BYTES)throw new JSONException("Backup is too large");
    JSONTokener input=new JSONTokener(raw);
    Object parsed=input.nextValue();
    if(!(parsed instanceof JSONObject)||input.nextClean()!=0)throw new JSONException("Invalid backup document");
    JSONObject root=(JSONObject)parsed;
    if(!KIND.equals(root.optString("kind"))||!Integer.valueOf(1).equals(root.opt("version")))throw new JSONException("Choose a Glint Home backup");
    JSONObject values=root.getJSONObject("values"),names=root.getJSONObject("names");
    if(!values.has(HomePages.STACK))values.put(HomePages.STACK,JSONObject.NULL);
    if(!values.isNull(HomePages.STACK)&&!values.optString(HomePages.STACK).matches("-1|[0-9]{1,3}"))throw new JSONException("Invalid widget page");
    if(!values.has(HomePages.HIDDEN))values.put(HomePages.HIDDEN,JSONObject.NULL);
    if(values.length()!=KEYS.length||names.length()>4096)throw new JSONException("Invalid layout fields");
    for(String key:KEYS){if(!values.has(key)||(!values.isNull(key)&&!(values.get(key) instanceof String)))throw new JSONException("Invalid layout field");}
    int count=0;
    if(!values.isNull(KEYS[0]))count+=apps(new JSONArray(values.getString(KEYS[0])));
    if(!values.isNull(KEYS[1])){JSONArray pages=new JSONArray(values.getString(KEYS[1]));if(pages.length()>100)throw new JSONException("Too many pages");for(int i=0;i<pages.length();i++)count+=apps(pages.getJSONArray(i));}
    if(!values.isNull(KEYS[2])){JSONArray dock=new JSONArray(values.getString(KEYS[2]));if(dock.length()>12)throw new JSONException("Dock is too large");for(int i=0;i<dock.length();i++)packageName(dock.get(i));}
    if(!values.isNull(KEYS[3])){JSONObject folders=new JSONObject(values.getString(KEYS[3]));if(folders.length()>1024)throw new JSONException("Too many folders");for(Iterator<String> it=folders.keys();it.hasNext();){String id=it.next();if(id.length()>160)throw new JSONException("Invalid folder");JSONObject f=folders.getJSONObject(id);text(f.get("name"));count+=apps(f.getJSONArray("apps"));}}
    if(!values.isNull(HomePages.HIDDEN)){
      JSONArray hidden=new JSONArray(values.getString(HomePages.HIDDEN));
      if(hidden.length()>100)throw new JSONException("Too many hidden pages");
      for(int i=0;i<hidden.length();i++){
        JSONObject page=hidden.getJSONObject(i);
        if(page.getInt("at")<0||page.getInt("at")>200)throw new JSONException("Invalid hidden page position");
        count+=apps(page.getJSONArray("apps"));
      }
    }
    if(count>4096)throw new JSONException("Too many apps");
    for(Iterator<String> it=names.keys();it.hasNext();){String key=it.next();if(!key.startsWith("name:")||key.length()>310)throw new JSONException("Invalid app label");text(names.get(key));}
    return root;
  }
  static int apps(JSONArray entries)throws JSONException{
    if(entries.length()>4096)throw new JSONException("Too many apps");
    for(int i=0;i<entries.length();i++){JSONObject entry=entries.getJSONObject(i);text(entry.get("name"));packageName(entry.get("package"));}return entries.length();
  }
  static void text(Object value)throws JSONException{if(!(value instanceof String)||((String)value).length()>1000)throw new JSONException("Invalid app label");}
  static void packageName(Object value)throws JSONException{if(!(value instanceof String)||((String)value).length()>300||((String)value).matches("(?s).*[\\r\\n\\u0000].*"))throw new JSONException("Invalid app reference");}
  static String summary(String raw)throws JSONException{
    JSONObject values=validate(raw).getJSONObject("values");JSONArray first=values.isNull(KEYS[0])?new JSONArray():new JSONArray(values.getString(KEYS[0]));
    JSONArray more=values.isNull(KEYS[1])?new JSONArray():new JSONArray(values.getString(KEYS[1]));
    int apps=first.length();for(int i=0;i<more.length();i++)apps+=more.getJSONArray(i).length();
    int hidden=values.isNull(HomePages.HIDDEN)?0:new JSONArray(values.getString(HomePages.HIDDEN)).length();
    return (hidden==0?"":hidden+" hidden, ")+(more.length()+1)+" Home "+(more.length()==0?"page":"pages")+", "+apps+" "+(apps==1?"position":"positions")+". Your current arrangement will be kept in Undo.";
  }
  void close(){flush();closed=true;studio.unregisterOnSharedPreferenceChangeListener(this);handler.removeCallbacks(save);}
}
