package dev.glint.launcher;

import android.content.*;
import android.graphics.*;
import android.net.Uri;
import java.io.*;
import java.util.*;
import org.json.*;

/**
 * Home's customisation store: folders you make by dropping one icon on another, names you give apps, icons you choose
 * for them, and apps you've hidden. All on the phone, in Glint's private storage.
 */
final class Folders {
  private Folders(){}
  static final String PREFIX="@folder:";

  static final class Folder{final String id;String name;final ArrayList<HomePins.Pin> apps=new ArrayList<>();Folder(String id,String name){this.id=id;this.name=name;}}

  static SharedPreferences prefs(Context c){return c.getSharedPreferences("studio",0);}

  // ---------------- folders ----------------

  static LinkedHashMap<String,Folder> all(Context c){
    LinkedHashMap<String,Folder> out=new LinkedHashMap<>();
    try{JSONObject o=new JSONObject(prefs(c).getString("folders_v1","{}"));
      for(Iterator<String> it=o.keys();it.hasNext();){String id=it.next();JSONObject f=o.getJSONObject(id);Folder folder=new Folder(id,f.optString("name","Folder"));
        JSONArray a=f.optJSONArray("apps");for(int i=0;a!=null&&i<a.length();i++){JSONObject p=a.getJSONObject(i);folder.apps.add(new HomePins.Pin(p.optString("name"),p.optString("package")));}
        out.put(id,folder);}
    }catch(JSONException ignored){}
    return out;
  }
  static void save(Context c,Map<String,Folder> folders){
    JSONObject o=new JSONObject();
    try{for(Folder f:folders.values()){JSONArray a=new JSONArray();for(HomePins.Pin p:f.apps)a.put(new JSONObject().put("name",p.name).put("package",p.pkg));o.put(f.id,new JSONObject().put("name",f.name).put("apps",a));}}catch(JSONException ignored){}
    prefs(c).edit().putString("folders_v1",o.toString()).apply();
  }
  static Folder get(Context c,String pkg){return pkg!=null&&pkg.startsWith(PREFIX)?all(c).get(pkg.substring(PREFIX.length())):null;}
  static boolean is(String pkg){return pkg!=null&&pkg.startsWith(PREFIX);}

  /** A new folder named the way iPhone does: after what the apps are (their App Library category). */
  static Folder create(Context c,HomePins.Pin a,HomePins.Pin b){
    LinkedHashMap<String,Folder> all=all(c);
    String id=Long.toString(System.currentTimeMillis(),36);
    Folder f=new Folder(id,suggestName(c,a.pkg,b.pkg));f.apps.add(a);f.apps.add(b);
    all.put(id,f);save(c,all);return f;
  }
  static String suggestName(Context c,String a,String b){
    try{String ca=categoryOf(c,a),cb=categoryOf(c,b);
      if(ca!=null&&ca.equals(cb)&&!ca.equals("Other"))return ca;
      if(ca!=null&&!ca.equals("Other"))return ca;
      if(cb!=null&&!cb.equals("Other"))return cb;
    }catch(Throwable ignored){}
    return "Folder";
  }

  static String categoryOf(Context c,String pkg){
    if(pkg.startsWith("@"))return "Utilities";
    try{android.content.pm.PackageManager pm=c.getPackageManager();android.content.pm.ApplicationInfo ai=pm.getApplicationInfo(pkg,0);
      return AppCategories.classify(pkg,pm.getApplicationLabel(ai).toString(),ai.category);}catch(Exception e){return null;}
  }

  // ---------------- names ----------------

  static String name(Context c,String pkg){return prefs(c).getString("name:"+pkg,null);}
  static void setName(Context c,String pkg,String name){if(name==null||name.trim().isEmpty())prefs(c).edit().remove("name:"+pkg).apply();else prefs(c).edit().putString("name:"+pkg,name.trim()).apply();}

  // ---------------- icons ----------------

  static File iconFile(Context c,String pkg){File d=new File(c.getFilesDir(),"icons");d.mkdirs();return new File(d,pkg.replaceAll("[^A-Za-z0-9._@:-]","_")+".png");}
  static Bitmap customIcon(Context c,String pkg){File f=iconFile(c,pkg);return f.exists()?BitmapFactory.decodeFile(f.getPath()):null;}
  /** Saves a photo as an app's icon: centre-cropped to a square, 512 px. */
  static void setIcon(Context c,String pkg,Uri image)throws IOException{
    Bitmap src;try(InputStream in=c.getContentResolver().openInputStream(image)){src=BitmapFactory.decodeStream(in);}
    if(src==null)throw new IOException("Not an image");
    int s=Math.min(src.getWidth(),src.getHeight());Bitmap sq=Bitmap.createBitmap(src,(src.getWidth()-s)/2,(src.getHeight()-s)/2,s,s);
    Bitmap out=Bitmap.createScaledBitmap(sq,512,512,true);
    try(FileOutputStream o=new FileOutputStream(iconFile(c,pkg))){out.compress(Bitmap.CompressFormat.PNG,100,o);}
  }
  static void resetIcon(Context c,String pkg){iconFile(c,pkg).delete();}

  // ---------------- hidden ----------------

  static Set<String> hidden(Context c){return new HashSet<>(prefs(c).getStringSet("hidden_v1",new HashSet<>()));}
  static void setHidden(Context c,String pkg,boolean on){Set<String> s=hidden(c);if(on)s.add(pkg);else s.remove(pkg);prefs(c).edit().putStringSet("hidden_v1",s).apply();}
}
