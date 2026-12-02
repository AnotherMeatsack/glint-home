package dev.glint.launcher;

import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.*;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import org.json.*;

/**
 * Bring your old home screen: reads a backup from Nova Launcher, Lawnchair or any launcher built on Android's own
 * Launcher3 (their "favorites" table) and rebuilds the same pages, folders and dock in Glint. Samsung's One UI Home
 * keeps its layout behind a system-only permission, so for it Glint starts from the apps you actually use most.
 * The layout you had in Glint is kept, so an import can always be undone.
 */
final class HomeImport {
  private HomeImport(){}

  static final class Entry{final String pkg,folder;final List<String> apps;Entry(String pkg){this.pkg=pkg;folder=null;apps=null;}Entry(String name,List<String> apps){pkg=null;folder=name;this.apps=apps;}}
  static final class Result{final ArrayList<ArrayList<Entry>> pages=new ArrayList<>();final ArrayList<String> dock=new ArrayList<>();int widgets,missing;String source="";
    int apps(){int n=0;for(List<Entry> p:pages)for(Entry e:p)n+=e.apps==null?1:e.apps.size();return n;}}

  // ---------------------------------------------------------------- backups
  static Result fromBackup(Context c,Uri uri,Set<String> installed)throws IOException{
    byte[] data;try(InputStream in=c.getContentResolver().openInputStream(uri)){data=read(in,64<<20);}
    if(data==null||data.length<16)throw new IOException("Empty file");
    File db=new File(c.getCacheDir(),"import-launcher.db");
    if(data[0]=='P'&&data[1]=='K'){   // .novabackup / .lawnchairbackup are zip files with the launcher's database inside
      byte[] best=null;String name="";
      try(ZipInputStream z=new ZipInputStream(new ByteArrayInputStream(data))){ZipEntry e;
        while((e=z.getNextEntry())!=null){if(e.isDirectory())continue;byte[] b=read(z,64<<20);if(sqlite(b)&&(best==null||b.length>best.length)){best=b;name=e.getName();}}}
      if(best==null)throw new IOException("No home screen database in that backup");
      data=best;
    }
    if(!sqlite(data))throw new IOException("Not a home screen backup");
    try(FileOutputStream o=new FileOutputStream(db)){o.write(data);}
    try{return parse(db,installed);}finally{db.delete();new File(db.getPath()+"-journal").delete();}
  }
  static boolean sqlite(byte[] b){return b!=null&&b.length>16&&new String(b,0,15,java.nio.charset.StandardCharsets.US_ASCII).equals("SQLite format 3");}

  static Result parse(File file,Set<String> installed)throws IOException{
    Result r=new Result();
    try(SQLiteDatabase db=SQLiteDatabase.openDatabase(file.getPath(),null,SQLiteDatabase.OPEN_READONLY|SQLiteDatabase.NO_LOCALIZED_COLLATORS)){
      // Screen order: Launcher3's workspaceScreens (if present), otherwise the screen numbers themselves.
      HashMap<Long,Integer> order=new HashMap<>();
      try(Cursor s=db.rawQuery("SELECT _id,screenRank FROM workspaceScreens",null)){while(s.moveToNext())order.put(s.getLong(0),s.getInt(1));}catch(Exception ignored){}
      ArrayList<long[]> rows=new ArrayList<>();ArrayList<String[]> text=new ArrayList<>();   // {id,container,screen,cellX,cellY,itemType} + {title,intent}
      try(Cursor q=db.rawQuery("SELECT _id,container,screen,cellX,cellY,itemType,title,intent FROM favorites",null)){
        while(q.moveToNext()){rows.add(new long[]{q.getLong(0),q.getLong(1),q.getLong(2),q.getLong(3),q.getLong(4),q.getLong(5)});text.add(new String[]{q.getString(6),q.getString(7)});}
      }catch(Exception e){throw new IOException("Unrecognised layout",e);}
      r.source=db.getPath();
      HashMap<Long,ArrayList<int[]>> folderItems=new HashMap<>();   // folder id → indexes of rows inside, by position
      for(int i=0;i<rows.size();i++){long[] a=rows.get(i);if(a[1]>=0){folderItems.computeIfAbsent(a[1],k->new ArrayList<>()).add(new int[]{i,(int)(a[2]*100+a[4]*10+a[3])});}}
      TreeMap<Integer,TreeMap<Integer,Entry>> pages=new TreeMap<>();TreeMap<Long,String> dock=new TreeMap<>();
      for(int i=0;i<rows.size();i++){
        long[] a=rows.get(i);long container=a[1];int type=(int)a[5];
        if(type==4||type==5){if(container==-100)r.widgets++;continue;}           // widgets can't be carried over
        if(container!=-100&&container!=-101)continue;                           // inside a folder: handled with it
        Entry e=null;
        if(type==2){
          ArrayList<int[]> kids=folderItems.getOrDefault(a[0],new ArrayList<>());kids.sort((x,y)->Integer.compare(x[1],y[1]));
          ArrayList<String> apps=new ArrayList<>();for(int[] k:kids){String p=pkg(text.get(k[0])[1]);if(p!=null&&installed.contains(p)&&!apps.contains(p))apps.add(p);else if(p!=null&&!installed.contains(p))r.missing++;}
          String name=text.get(i)[0]==null||text.get(i)[0].trim().isEmpty()?"Folder":text.get(i)[0].trim();
          if(apps.size()>=2)e=new Entry(name,apps);else if(apps.size()==1)e=new Entry(apps.get(0));
        }else if(type==0||type==1){String p=pkg(text.get(i)[1]);if(p==null)continue;if(!installed.contains(p)){r.missing++;continue;}e=new Entry(p);}
        if(e==null)continue;
        if(container==-101){if(e.pkg!=null)dock.put(a[2]*100+a[3],e.pkg);continue;}
        int screen=order.containsKey(a[2])?order.get(a[2]):(int)a[2];
        pages.computeIfAbsent(screen,k->new TreeMap<>()).put((int)(a[4]*100+a[3]),e);
      }
      HashSet<String> seen=new HashSet<>();
      for(TreeMap<Integer,Entry> p:pages.values()){ArrayList<Entry> page=new ArrayList<>();
        for(Entry e:p.values()){if(e.pkg!=null){if(seen.add(e.pkg))page.add(e);}else page.add(e);}
        if(!page.isEmpty())r.pages.add(page);}
      for(String p:dock.values())if(!r.dock.contains(p)&&r.dock.size()<5)r.dock.add(p);
    }catch(IOException e){throw e;}catch(Exception e){throw new IOException("Unrecognised layout",e);}
    if(r.pages.isEmpty()&&r.dock.isEmpty())throw new IOException("Nothing to import in that backup");
    return r;
  }
  /** The app a launcher entry opens: its component, or the package it targets. */
  static String pkg(String intent){
    if(intent==null||intent.isEmpty())return null;
    try{Intent i=Intent.parseUri(intent,0);if(i.getComponent()!=null)return i.getComponent().getPackageName();if(i.getPackage()!=null)return i.getPackage();}catch(Exception ignored){}
    return null;
  }

  // ---------------------------------------------------------------- most-used apps
  /** For phones whose launcher can't be read (Samsung): the apps you used most over the last month, most used first. */
  static Result fromUsage(Context c,Set<String> installed,List<String> keepDock){
    Result r=new Result();r.source="usage";
    UsageStatsManager um=c.getSystemService(UsageStatsManager.class);long now=System.currentTimeMillis();
    HashMap<String,Long> time=new HashMap<>();
    try{List<UsageStats> list=um.queryUsageStats(UsageStatsManager.INTERVAL_DAILY,now-30L*86400000L,now);
      if(list!=null)for(UsageStats u:list)time.merge(u.getPackageName(),u.getTotalTimeInForeground(),Long::sum);}catch(Exception ignored){}
    ArrayList<String> ranked=new ArrayList<>();for(String p:time.keySet())if(installed.contains(p)&&time.get(p)>60_000&&!keepDock.contains(p))ranked.add(p);
    ranked.sort((a,b)->Long.compare(time.get(b),time.get(a)));
    ArrayList<Entry> page=new ArrayList<>();for(int i=0;i<Math.min(16,ranked.size());i++)page.add(new Entry(ranked.get(i)));
    if(!page.isEmpty())r.pages.add(page);
    ArrayList<Entry> second=new ArrayList<>();for(int i=16;i<Math.min(40,ranked.size());i++)second.add(new Entry(ranked.get(i)));
    if(!second.isEmpty())r.pages.add(second);
    r.dock.addAll(keepDock);
    return r;
  }

  // ---------------------------------------------------------------- apply and undo
  static final String BACKUP="layout_before_import_v1";
  static boolean canUndo(Context c){return c.getSharedPreferences("studio",0).contains(BACKUP);}

  /** Saves what Glint has now, then writes the imported pages, folders and dock. */
  static void apply(Context c,Result r,java.util.function.Function<String,String> label){
    SharedPreferences p=c.getSharedPreferences("studio",0);
    try{JSONObject b=new JSONObject();JSONArray pages=new JSONArray();
      for(ArrayList<HomePins.Pin> page:new HomePages(c).read()){JSONArray a=new JSONArray();for(HomePins.Pin pin:page)a.put(new JSONObject().put("name",pin.name).put("package",pin.pkg));pages.put(a);}
      b.put("pages",pages).put("dock",p.getString("dock_apps_v1","[]")).put("folders",p.getString("folders_v1","{}"));
      p.edit().putString(BACKUP,b.toString()).apply();}catch(JSONException ignored){}
    ArrayList<ArrayList<HomePins.Pin>> out=new ArrayList<>();
    for(ArrayList<Entry> page:r.pages){ArrayList<HomePins.Pin> pins=new ArrayList<>();
      for(Entry e:page){
        if(e.pkg!=null)pins.add(new HomePins.Pin(label.apply(e.pkg),e.pkg));
        else{Folders.Folder f=Folders.create(c,new HomePins.Pin(label.apply(e.apps.get(0)),e.apps.get(0)),new HomePins.Pin(label.apply(e.apps.get(1)),e.apps.get(1)));
          f.name=e.folder;for(int i=2;i<e.apps.size();i++)f.apps.add(new HomePins.Pin(label.apply(e.apps.get(i)),e.apps.get(i)));
          LinkedHashMap<String,Folders.Folder> all=Folders.all(c);all.put(f.id,f);Folders.save(c,all);
          pins.add(new HomePins.Pin(e.folder,Folders.PREFIX+f.id));}
      }
      out.add(pins);}
    if(out.isEmpty())out.add(new ArrayList<>());
    new HomePages(c).write(out);
    if(!r.dock.isEmpty())p.edit().putString("dock_apps_v1",new JSONArray(r.dock).toString()).apply();
  }
  static boolean undo(Context c){
    SharedPreferences p=c.getSharedPreferences("studio",0);String raw=p.getString(BACKUP,null);if(raw==null)return false;
    try{JSONObject b=new JSONObject(raw);JSONArray pages=b.getJSONArray("pages");ArrayList<ArrayList<HomePins.Pin>> out=new ArrayList<>();
      for(int i=0;i<pages.length();i++){JSONArray a=pages.getJSONArray(i);ArrayList<HomePins.Pin> page=new ArrayList<>();for(int k=0;k<a.length();k++){JSONObject o=a.getJSONObject(k);page.add(new HomePins.Pin(o.optString("name"),o.optString("package")));}out.add(page);}
      new HomePages(c).write(out);
      p.edit().putString("dock_apps_v1",b.optString("dock","[]")).putString("folders_v1",b.optString("folders","{}")).remove(BACKUP).apply();
      return true;}catch(JSONException e){return false;}
  }

  static byte[] read(InputStream in,int max)throws IOException{ByteArrayOutputStream o=new ByteArrayOutputStream();byte[] buf=new byte[65536];int n;while((n=in.read(buf))>0){o.write(buf,0,n);if(o.size()>max)throw new IOException("Too large");}return o.toByteArray();}
}
