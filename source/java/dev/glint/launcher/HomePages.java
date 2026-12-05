package dev.glint.launcher;

import android.content.*;
import org.json.*;
import java.util.*;

/**
 * Home's pages of apps. The first page stays in HomePins (so every earlier layout keeps working);
 * the pages after it are stored here as lists of {name, package}.
 */
final class HomePages {
  static final String STACK="home_stack_page_v1";
  static final String HIDDEN="home_hidden_pages_v1";
  static final String KEY="home_pages_more_v1";
  final Context c;final SharedPreferences prefs;
  HomePages(Context c){this.c=c;prefs=c.getSharedPreferences("studio",0);}

  ArrayList<ArrayList<HomePins.Pin>> read(){
    ArrayList<ArrayList<HomePins.Pin>> out=new ArrayList<>();
    out.add(new HomePins(c).read());
    String saved=prefs.getString(KEY,null);
    if(saved!=null)try{
      JSONArray pages=new JSONArray(saved);
      for(int p=0;p<pages.length();p++){
        JSONArray items=pages.getJSONArray(p);ArrayList<HomePins.Pin> list=new ArrayList<>();
        for(int i=0;i<items.length();i++){JSONObject o=items.getJSONObject(i);if(o.has("package"))list.add(new HomePins.Pin(o.optString("name"),o.optString("package")));}   // "" = an empty spot
        out.add(list);
      }
    }catch(JSONException ignored){}
    return out;
  }

  void write(List<? extends List<HomePins.Pin>> pages){
    write(pages,null,null);
  }
  void write(List<? extends List<HomePins.Pin>> pages,JSONArray hidden,Integer stackPage){
    if(pages.isEmpty())return;
    JSONArray more=new JSONArray();
    for(int i=1;i<pages.size();i++)more.put(HomePins.encode(pages.get(i)));
    SharedPreferences.Editor edit=prefs.edit();
    if(stackPage!=null){if(stackPage==0)edit.remove(STACK);else edit.putString(STACK,stackPage.toString());}
    if(hidden!=null){if(hidden.length()==0)edit.remove(HIDDEN);else edit.putString(HIDDEN,hidden.toString());}
    edit.putString(HomePins.KEY,HomePins.encode(pages.get(0)).toString())
        .putString(KEY,more.toString()).commit();
  }

  boolean contains(String pkg){for(List<HomePins.Pin> page:read())for(HomePins.Pin p:page)if(p.pkg.equals(pkg))return true;return false;}
}
