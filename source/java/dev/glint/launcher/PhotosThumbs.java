package dev.glint.launcher;

import android.app.ActivityManager;
import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.util.LruCache;
import android.util.Size;
import android.view.View;
import java.util.*;
import java.util.concurrent.*;

/**
 * Thumbnails for the grid, filmstrip and tiles: ContentResolver.loadThumbnail on three background threads, newest
 * request first (what is on screen now beats what was on screen a moment ago), dropped when the requester no longer
 * shows it, uploaded to the GPU off the main thread and kept in a byte-bounded LRU. Full-resolution images for the
 * viewer decode on their own thread with ImageDecoder, sized to the screen. Nothing is ever decoded on the main thread.
 */
final class PhotosThumbs {
  /** Asked on a worker just before loading: is item at `pos` still wanted at this tier? */
  interface Wanter{boolean wants(int pos,int tier);}
  interface Done{void done(Bitmap b);}

  static final int[] SIZES={160,320,512,768,1080};
  static int tierFor(float px){for(int i=0;i<SIZES.length;i++)if(SIZES[i]>=px*0.92f)return i;return SIZES.length-1;}
  static long key(long id,int tier){return id*8+tier;}

  private static PhotosThumbs inst;
  static PhotosThumbs get(Context c){if(inst==null)inst=new PhotosThumbs(c.getApplicationContext());return inst;}

  static final class Task{long key;PhotosStore.Item item;int tier,pos;Wanter wanter;final ArrayList<View> views=new ArrayList<>(2);final CancellationSignal signal=new CancellationSignal();volatile boolean cancelled;}

  final ContentResolver cr;final Handler main=new Handler(Looper.getMainLooper());final LruCache<Long,Bitmap> cache;
  final HashMap<Long,Task> pending=new HashMap<>();final HashSet<Long> failed=new HashSet<>(),nudged=new HashSet<>();   // main thread only
  final ArrayDeque<Task> queue=new ArrayDeque<>();   // guarded by itself
  final ExecutorService fullPool=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(()->{Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY);r.run();},"photos-full");return t;});

  private PhotosThumbs(Context c){
    cr=c.getContentResolver();
    int mem=1;try{mem=c.getSystemService(ActivityManager.class).getMemoryClass();}catch(Exception ignored){}
    int kb=(int)Math.max(48*1024,Math.min(160*1024,mem*1024L*2/5));
    cache=new LruCache<Long,Bitmap>(kb){@Override protected int sizeOf(Long k,Bitmap b){return Math.max(1,b.getWidth()*b.getHeight()*4/1024);}};
    for(int i=0;i<3;i++){Thread t=new Thread(this::work,"photos-thumb-"+i);t.setDaemon(true);t.start();}
  }

  Bitmap get(long id,int tier){return cache.get(key(id,tier));}
  /** The requested tier, else the nearest larger one, else the nearest smaller one. */
  Bitmap best(long id,int tier){
    Bitmap b=cache.get(key(id,tier));if(b!=null)return b;
    for(int t=tier+1;t<SIZES.length;t++){b=cache.get(key(id,t));if(b!=null)return b;}
    for(int t=tier-1;t>=0;t--){b=cache.get(key(id,t));if(b!=null)return b;}
    return null;
  }

  /** Main thread. Queues a load unless it is cached, already queued or known to fail; `v` is invalidated when it lands. */
  void request(PhotosStore.Item it,int tier,int pos,Wanter w,View v){
    long k=key(it.id,tier);
    Task t=pending.get(k);
    if(t!=null){t.pos=pos;t.wanter=w;if(v!=null&&!t.views.contains(v))t.views.add(v);return;}
    if(cache.get(k)!=null||failed.contains(k))return;
    t=new Task();t.key=k;t.item=it;t.tier=tier;t.pos=pos;t.wanter=w;if(v!=null)t.views.add(v);pending.put(k,t);
    synchronized(queue){queue.addLast(t);queue.notify();}
  }
  boolean cached(long id,int tier){return cache.get(key(id,tier))!=null;}

  void work(){
    Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND+Process.THREAD_PRIORITY_MORE_FAVORABLE);
    while(true){
      Task t;
      synchronized(queue){while(queue.isEmpty()){try{queue.wait();}catch(InterruptedException e){return;}}t=queue.pollLast();}
      if(t.cancelled||(t.wanter!=null&&!t.wanter.wants(t.pos,t.tier))){finish(t,null,false);continue;}
      Bitmap b=null;boolean fail=false;
      try{
        int s=SIZES[t.tier];Size size=new Size(s,s);
        // Large tiers ask for the short side, so the square crop is never upscaled.
        if(t.tier>=2){float A=t.item.aspect();if(A>1.05f)size=new Size(Math.round(s*Math.min(A,3f)),s);else if(A<0.95f)size=new Size(s,Math.round(s/Math.max(A,1/3f)));}
        b=cr.loadThumbnail(t.item.uri,size,t.signal);
        if(b!=null&&b.getConfig()!=Bitmap.Config.HARDWARE){Bitmap hw=b.copy(Bitmap.Config.HARDWARE,false);if(hw!=null){b.recycle();b=hw;}}
      }catch(android.os.OperationCanceledException e){b=null;}
      catch(Throwable e){fail=true;}
      finish(t,b,fail);
    }
  }
  void finish(Task t,Bitmap b,boolean fail){
    main.post(()->{
      if(pending.get(t.key)==t)pending.remove(t.key);
      if(fail)failed.add(t.key);
      // Dropped as off-screen: the grid may have moved on before it recorded what's visible, so let it ask once more.
      if(b==null&&!fail&&!t.cancelled&&nudged.add(t.key))for(int i=0;i<t.views.size();i++)t.views.get(i).postInvalidateOnAnimation();
      if(b!=null){nudged.remove(t.key);cache.put(t.key,b);for(int i=0;i<t.views.size();i++)t.views.get(i).postInvalidateOnAnimation();}
    });
  }

  /** Full image for the viewer, at most `maxSide` on its long edge, on the full-image thread. */
  Future<?> full(PhotosStore.Item it,int maxSide,Done done){
    return fullPool.submit(()->{
      Bitmap b=null;
      try{
        if(it.video)b=cr.loadThumbnail(it.uri,new Size(Math.min(maxSide,1440),Math.min(maxSide,1440)),null);
        else{ImageDecoder.Source src=ImageDecoder.createSource(cr,it.uri);
          b=ImageDecoder.decodeBitmap(src,(dec,info,s)->{int w=info.getSize().getWidth(),h=info.getSize().getHeight();float k=Math.min(1f,maxSide/(float)Math.max(1,Math.max(w,h)));
            if(k<1f)dec.setTargetSize(Math.max(1,Math.round(w*k)),Math.max(1,Math.round(h*k)));});}
        if(b!=null&&b.getConfig()!=Bitmap.Config.HARDWARE){Bitmap hw=b.copy(Bitmap.Config.HARDWARE,false);if(hw!=null){b.recycle();b=hw;}}
      }catch(Throwable ignored){}
      if(Thread.currentThread().isInterrupted())return;
      Bitmap fb=b;main.post(()->done.done(fb));
    });
  }
}
