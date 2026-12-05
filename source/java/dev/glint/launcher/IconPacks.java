package dev.glint.launcher;

import android.content.*;
import android.content.pm.*;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.util.Xml;
import org.xmlpull.v1.XmlPullParser;
import java.io.*;
import java.util.*;

/** ADW/Nova appfilter packs. Missing or removed resources fall back to Glint. */
final class IconPacks {
  static final String KEY="icon_pack_v1";
  static final String[] ACTIONS={"org.adw.launcher.THEMES","com.novalauncher.THEME","com.gau.go.launcherex.theme","com.anddoes.launcher.THEME","com.teslacoilsw.launcher.THEME","com.fede.launcher.THEME","com.teslacoilsw.launcher.icons.ACTION_PICK_ICON"};
  static final class Pack {final String pkg,name;Pack(String p,String n){pkg=p;name=n;}}
  static final class Mapping {final String drawable;final boolean calendar;Mapping(String d,boolean c){drawable=d;calendar=c;}}
  static final class Data {
    final String pkg;final Resources resources;final Map<String,Mapping> components=new HashMap<>();
    Data(String p,Resources r){pkg=p;resources=r;}
  }
  private static Data loaded;
  private static String attempted;
  static synchronized void clear(){loaded=null;attempted=null;}
  static String selected(Context c){return c.getSharedPreferences("appearance",0).getString(KEY,"");}
  static String label(Context c){String pkg=selected(c);if(pkg.isEmpty())return "Glint icons";try{return c.getPackageManager().getApplicationLabel(c.getPackageManager().getApplicationInfo(pkg,0)).toString();}catch(Exception e){return "Pack unavailable · Glint icons";}}
  static List<Pack> installed(Context c){
    PackageManager pm=c.getPackageManager();Map<String,Pack> found=new HashMap<>();
    for(String action:ACTIONS)for(ResolveInfo r:pm.queryIntentActivities(new Intent(action),0)){
      if(r.activityInfo==null)continue;String pkg=r.activityInfo.packageName;
      found.put(pkg,new Pack(pkg,r.activityInfo.applicationInfo.loadLabel(pm).toString()));
    }
    ArrayList<Pack> out=new ArrayList<>(found.values());out.sort((a,b)->a.name.compareToIgnoreCase(b.name));return out;
  }
  static synchronized boolean select(Context c,String pkg){
    Data next=pkg.isEmpty()?null:read(c,pkg);
    if(!pkg.isEmpty()&&(next==null||next.components.isEmpty()))return false;
    c.getSharedPreferences("appearance",0).edit().putString(KEY,pkg).commit();loaded=next;attempted=pkg;return true;
  }
  static String normalize(String raw){
    if(raw==null)return null;
    if(raw.startsWith("ComponentInfo{")&&raw.endsWith("}"))raw=raw.substring(14,raw.length()-1);
    ComponentName component=ComponentName.unflattenFromString(raw);return component==null?null:component.flattenToString();
  }
  static void parse(XmlPullParser parser,Data data)throws Exception{
    for(int event=parser.getEventType();event!=XmlPullParser.END_DOCUMENT;event=parser.next()){
      if(event!=XmlPullParser.START_TAG)continue;
      boolean calendar="calendar".equals(parser.getName());if(!calendar&&!"item".equals(parser.getName()))continue;
      String component=normalize(parser.getAttributeValue(null,"component"));String drawable=parser.getAttributeValue(null,calendar?"prefix":"drawable");
      if(component!=null&&drawable!=null&&!drawable.isEmpty())data.components.put(component,new Mapping(drawable,calendar));
    }
  }
  static Data read(Context c,String pkg){
    try{
      Resources res=c.getPackageManager().getResourcesForApplication(pkg);Data data=new Data(pkg,res);
      int xml=res.getIdentifier("appfilter","xml",pkg);
      if(xml!=0){try(android.content.res.XmlResourceParser p=res.getXml(xml)){parse(p,data);}}
      else {
        int raw=res.getIdentifier("appfilter","raw",pkg);
        try(InputStream in=raw!=0?res.openRawResource(raw):res.getAssets().open("appfilter.xml")){
          XmlPullParser p=Xml.newPullParser();p.setInput(in,"UTF-8");parse(p,data);
        }
      }
      return data;
    }catch(Exception e){return null;}
  }
  static synchronized Drawable icon(Context c,String pkg){
    if(pkg.startsWith("@"))return null;
    String pack=selected(c);if(pack.isEmpty())return null;
    if(!pack.equals(attempted)){loaded=read(c,pack);attempted=pack;}
    if(loaded==null)return null;
    try{
      // Use the exact launch component; a different activity in the same package may have a different icon.
      Intent launch=c.getPackageManager().getLaunchIntentForPackage(pkg);if(launch==null||launch.getComponent()==null)return null;
      Mapping mapping=loaded.components.get(launch.getComponent().flattenToString());if(mapping==null)return null;
      String name=mapping.drawable+(mapping.calendar?Calendar.getInstance().get(Calendar.DAY_OF_MONTH):"");
      int id=loaded.resources.getIdentifier(name,"drawable",pack);if(id==0)id=loaded.resources.getIdentifier(name,"mipmap",pack);
      return id==0?null:loaded.resources.getDrawable(id,null).mutate();
    }catch(Exception e){return null;}
  }
}
