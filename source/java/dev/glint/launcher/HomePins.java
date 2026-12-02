package dev.glint.launcher;
import android.content.*;import org.json.*;import java.util.*;
/** Ordered Home apps, migrated without changing any existing favorites. */
final class HomePins {
 static final String KEY="home_apps_v1";
 static final class Pin {final String name,pkg;Pin(String name,String pkg){this.name=name;this.pkg=pkg;}}
 final android.content.SharedPreferences prefs;
 final Context ctx;
 HomePins(Context c){ctx=c;prefs=c.getSharedPreferences("studio",0);}
 ArrayList<Pin> read(){
  ArrayList<Pin> pins=new ArrayList<>();String saved=prefs.getString(KEY,null);
  if(saved!=null)try{JSONArray items=new JSONArray(saved);for(int i=0;i<items.length();i++){JSONObject item=items.getJSONObject(i);if(item.has("package"))pins.add(new Pin(item.optString("name"),item.optString("package")));}return pins;}catch(JSONException ignored){}   // a package of "" is an empty spot kept on purpose
  pins=Edition.defaultPins(ctx);write(pins);return pins;
 }
 static JSONArray encode(List<Pin> pins){JSONArray array=new JSONArray();try{for(Pin pin:pins)array.put(new JSONObject().put("name",pin.name).put("package",pin.pkg));}catch(JSONException e){throw new IllegalStateException(e);}return array;}
 void write(List<Pin> pins){prefs.edit().putString(KEY,encode(pins).toString()).commit();}
 boolean contains(String pkg){for(Pin pin:read())if(pin.pkg.equals(pkg))return true;return false;}
 int add(List<Pin> additions){ArrayList<Pin> pins=read();HashSet<String> existing=new HashSet<>();for(Pin pin:pins)existing.add(pin.pkg);int count=0;for(Pin pin:additions)if(existing.add(pin.pkg)){pins.add(pin);count++;}if(count>0)write(pins);return count;}
 void remove(int index){ArrayList<Pin> pins=read();if(index>=0&&index<pins.size()){pins.remove(index);write(pins);}}
 void move(int from,int to){ArrayList<Pin> pins=read();if(from>=0&&from<pins.size()&&to>=0&&to<pins.size()){Pin pin=pins.remove(from);pins.add(to,pin);write(pins);}}
 void replace(int index,Pin pin){ArrayList<Pin> pins=read();if(index>=0&&index<pins.size()){pins.set(index,pin);write(pins);}}
}
