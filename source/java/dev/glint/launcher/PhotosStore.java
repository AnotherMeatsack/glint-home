package dev.glint.launcher;

import android.content.ContentUris;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import java.util.*;

/**
 * The phone's own photos and videos, read from MediaStore on a background thread and kept in date order (oldest
 * first, so the newest sit at the bottom of the grid like iPhone's). Albums are MediaStore buckets; Favorites are kept by
 * Glint on this phone. A content observer reloads when the library changes.
 */
final class PhotosStore {
  static final class Item {
    long id;Uri uri;boolean video;long taken,added;int w,h,orientation;long size,duration;long bucketId;String bucket="",mime="",name="",path="",dur="";
    int year,month;   // month = year*12 + (0..11)
    float aspect(){int a=orientation==90||orientation==270?h:w,b=orientation==90||orientation==270?w:h;return a>0&&b>0?a/(float)b:1f;}
    boolean screenshot(){return bucket.equalsIgnoreCase("Screenshots")||path.contains("Screenshots/")||name.startsWith("Screenshot_");}
  }
  static final class Album {long id;String name;final ArrayList<Item> items=new ArrayList<>();}
  interface Listener{void photosChanged();}

  static final int ALL=0,ALBUM=1,FAVORITES=2,VIDEOS=3,SCREENSHOTS=4,RECENT=5;

  private static PhotosStore inst;
  static PhotosStore get(Context c){if(inst==null)inst=new PhotosStore(c.getApplicationContext());return inst;}

  final Context app;final Handler main=new Handler(Looper.getMainLooper());final SharedPreferences prefs;
  ArrayList<Item> all=new ArrayList<>();ArrayList<Album> albums=new ArrayList<>();
  final HashSet<Long> favs=new HashSet<>();final ArrayList<Listener> listeners=new ArrayList<>();
  boolean loaded,loading,again;long loadedAt;int photos,videos;ContentObserver observer;
  final Runnable reload=this::load;

  private PhotosStore(Context c){
    app=c;prefs=c.getSharedPreferences("photos",0);
    for(String s:prefs.getStringSet("favorites",new HashSet<>()))try{favs.add(Long.parseLong(s));}catch(NumberFormatException ignored){}
  }

  void listen(Listener l){if(!listeners.contains(l))listeners.add(l);}
  void unlisten(Listener l){listeners.remove(l);}
  void changed(){for(Listener l:new ArrayList<>(listeners))l.photosChanged();}

  /** Starts watching MediaStore and loads; safe to call again (e.g. after a permission change). */
  void start(){
    if(observer==null){
      observer=new ContentObserver(main){@Override public void onChange(boolean self){main.removeCallbacks(reload);main.postDelayed(reload,500);}};
      try{
        app.getContentResolver().registerContentObserver(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL),true,observer);
        app.getContentResolver().registerContentObserver(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL),true,observer);
      }catch(Exception ignored){}
    }
    load();
  }

  void load(){
    if(loading){again=true;return;}loading=true;
    Thread t=new Thread(()->{
      ArrayList<Item> list=new ArrayList<>();
      query(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL),false,list);
      query(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL),true,list);
      Collections.sort(list,(a,b)->a.taken!=b.taken?Long.compare(a.taken,b.taken):Long.compare(a.id,b.id));
      Calendar cal=Calendar.getInstance();int np=0,nv=0;
      LinkedHashMap<Long,Album> map=new LinkedHashMap<>();
      for(Item it:list){
        cal.setTimeInMillis(it.taken);it.year=cal.get(Calendar.YEAR);it.month=it.year*12+cal.get(Calendar.MONTH);
        if(it.video){nv++;long s=it.duration/1000;it.dur=s>=3600?String.format(Locale.US,"%d:%02d:%02d",s/3600,(s/60)%60,s%60):String.format(Locale.US,"%d:%02d",s/60,s%60);}else np++;
        Album a=map.get(it.bucketId);if(a==null){a=new Album();a.id=it.bucketId;a.name=it.bucket.isEmpty()?"Other":it.bucket;map.put(it.bucketId,a);}a.items.add(it);
      }
      ArrayList<Album> al=new ArrayList<>(map.values());
      Collections.sort(al,(a,b)->{int ra=rank(a),rb=rank(b);if(ra!=rb)return Integer.compare(ra,rb);
        long la=a.items.get(a.items.size()-1).taken,lb=b.items.get(b.items.size()-1).taken;return Long.compare(lb,la);});
      final int fp=np,fv=nv;
      main.post(()->{
        all=list;albums=al;photos=fp;videos=fv;loaded=true;loading=false;loadedAt=System.currentTimeMillis();
        changed();
        if(again){again=false;load();}
      });
    },"photos-load");
    t.setPriority(Thread.NORM_PRIORITY-1);t.start();
  }

  static int rank(Album a){String n=a.name.toLowerCase(Locale.ROOT);
    if(n.equals("camera"))return 0;if(n.equals("screenshots"))return 1;if(n.contains("download"))return 2;if(n.contains("screen record"))return 3;return 4;}

  void query(Uri collection,boolean video,ArrayList<Item> out){
    String[] cols={MediaStore.MediaColumns._ID,MediaStore.MediaColumns.DATE_TAKEN,MediaStore.MediaColumns.DATE_ADDED,MediaStore.MediaColumns.DATE_MODIFIED,
      MediaStore.MediaColumns.WIDTH,MediaStore.MediaColumns.HEIGHT,MediaStore.MediaColumns.ORIENTATION,MediaStore.MediaColumns.SIZE,MediaStore.MediaColumns.DURATION,
      MediaStore.MediaColumns.BUCKET_ID,MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,MediaStore.MediaColumns.MIME_TYPE,MediaStore.MediaColumns.DISPLAY_NAME,MediaStore.MediaColumns.RELATIVE_PATH};
    try(Cursor c=app.getContentResolver().query(collection,cols,null,null,null)){
      if(c==null)return;
      int iId=c.getColumnIndex(cols[0]),iT=c.getColumnIndex(cols[1]),iA=c.getColumnIndex(cols[2]),iM=c.getColumnIndex(cols[3]),iW=c.getColumnIndex(cols[4]),iH=c.getColumnIndex(cols[5]),
        iO=c.getColumnIndex(cols[6]),iS=c.getColumnIndex(cols[7]),iD=c.getColumnIndex(cols[8]),iB=c.getColumnIndex(cols[9]),iBn=c.getColumnIndex(cols[10]),iMi=c.getColumnIndex(cols[11]),iN=c.getColumnIndex(cols[12]),iP=c.getColumnIndex(cols[13]);
      while(c.moveToNext()){
        Item it=new Item();it.id=c.getLong(iId);it.video=video;it.uri=ContentUris.withAppendedId(collection,it.id);
        long added=iA<0?0:c.getLong(iA)*1000L,mod=iM<0?0:c.getLong(iM)*1000L,taken=iT<0||c.isNull(iT)?0:c.getLong(iT);
        it.added=added>0?added:mod;it.taken=taken>0?taken:mod>0?mod:added;
        it.w=iW<0?0:c.getInt(iW);it.h=iH<0?0:c.getInt(iH);it.orientation=iO<0||c.isNull(iO)?0:c.getInt(iO);it.size=iS<0?0:c.getLong(iS);it.duration=iD<0||c.isNull(iD)?0:c.getLong(iD);
        it.bucketId=iB<0?0:c.getLong(iB);it.bucket=str(c,iBn);it.mime=str(c,iMi);it.name=str(c,iN);it.path=str(c,iP);
        out.add(it);
      }
    }catch(Exception ignored){}
  }
  static String str(Cursor c,int i){if(i<0||c.isNull(i))return "";String s=c.getString(i);return s==null?"":s;}

  // ------------------------------------------------------------------------------------------------------------
  boolean fav(long id){return favs.contains(id);}
  void setFav(Item it,boolean on){if(on)favs.add(it.id);else favs.remove(it.id);saveFavs();changed();}
  void saveFavs(){HashSet<String> s=new HashSet<>();for(Long l:favs)s.add(String.valueOf(l));prefs.edit().putStringSet("favorites",s).apply();}

  /** Optimistically drops an item the system just deleted; the observer's reload confirms it. */
  void removed(long id){
    for(int i=all.size()-1;i>=0;i--)if(all.get(i).id==id){Item it=all.remove(i);if(it.video)videos--;else photos--;break;}
    ArrayList<Album> keep=new ArrayList<>();
    for(Album a:albums){ArrayList<Item> l=new ArrayList<>(a.items);for(int i=l.size()-1;i>=0;i--)if(l.get(i).id==id)l.remove(i);
      if(!l.isEmpty()){Album b=new Album();b.id=a.id;b.name=a.name;b.items.addAll(l);keep.add(b);}}
    albums=keep;all=new ArrayList<>(all);
    if(favs.remove(id))saveFavs();
    changed();
  }

  Album album(long bucket){for(Album a:albums)if(a.id==bucket)return a;return null;}

  /** A collection's items, oldest first. Each call returns a fresh list. */
  ArrayList<Item> list(int kind,long bucket){
    ArrayList<Item> out=new ArrayList<>();
    switch(kind){
      case ALBUM:{Album a=album(bucket);if(a!=null)out.addAll(a.items);break;}
      case FAVORITES:for(Item it:all)if(favs.contains(it.id))out.add(it);break;
      case VIDEOS:for(Item it:all)if(it.video)out.add(it);break;
      case SCREENSHOTS:for(Item it:all)if(!it.video&&it.screenshot())out.add(it);break;
      case RECENT:{long since=System.currentTimeMillis()-30L*86_400_000L;for(Item it:all)if(it.added>=since)out.add(it);
        Collections.sort(out,(a,b)->a.added!=b.added?Long.compare(a.added,b.added):Long.compare(a.id,b.id));break;}
      default:out.addAll(all);
    }
    return out;
  }

  static String counts(List<Item> list){
    int p=0,v=0;for(Item it:list){if(it.video)v++;else p++;}
    String ps=String.format(Locale.getDefault(),"%,d %s",p,p==1?"Photo":"Photos"),vs=String.format(Locale.getDefault(),"%,d %s",v,v==1?"Video":"Videos");
    if(p==0&&v==0)return "";if(v==0)return ps;if(p==0)return vs;return ps+", "+vs;
  }
}
