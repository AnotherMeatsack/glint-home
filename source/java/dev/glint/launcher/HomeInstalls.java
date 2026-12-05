package dev.glint.launcher;

import android.content.*;
import org.json.*;
import java.util.*;

/** Installer-independent inventory and durable queue. First use records a baseline without repinning old apps. */
final class HomeInstalls {
  private final SharedPreferences prefs;
  HomeInstalls(Context context){prefs=context.getSharedPreferences("home_installs_v1",0);}

  void observe(Set<String> installed,Set<String> launchable){
    LinkedHashSet<String> pending=pending();pending.retainAll(installed);
    if(prefs.contains("known")){
      TreeSet<String> added=new TreeSet<>(installed);added.removeAll(prefs.getStringSet("known",Collections.emptySet()));
      added.retainAll(launchable);pending.addAll(added);
    }
    prefs.edit().putStringSet("known",new HashSet<>(installed)).putString("pending",new JSONArray(pending).toString()).commit();
  }
  LinkedHashSet<String> pending(){
    LinkedHashSet<String> out=new LinkedHashSet<>();
    try{JSONArray values=new JSONArray(prefs.getString("pending","[]"));for(int i=0;i<values.length();i++)out.add(values.getString(i));}
    catch(JSONException e){throw new IllegalStateException(e);}
    return out;
  }
  void handled(String pkg){LinkedHashSet<String> values=pending();values.remove(pkg);prefs.edit().putString("pending",new JSONArray(values).toString()).commit();}

  /** A hidden page or a folder still owns its app; a new install must not make a second copy. */
  static boolean keptElsewhere(Context c,String pkg){
    for(Folders.Folder folder:Folders.all(c).values())for(HomePins.Pin pin:folder.apps)if(pin.pkg.equals(pkg))return true;
    try{
      JSONArray pages=new JSONArray(c.getSharedPreferences("studio",0).getString(HomePages.HIDDEN,"[]"));
      for(int i=0;i<pages.length();i++){JSONArray apps=pages.getJSONObject(i).getJSONArray("apps");for(int j=0;j<apps.length();j++)if(pkg.equals(apps.getJSONObject(j).optString("package")))return true;}
    }catch(JSONException e){throw new IllegalStateException(e);}
    return false;
  }
}
