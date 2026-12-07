package dev.glint.launcher;

import android.app.WallpaperManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.*;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * The photo behind Liquid Glass when Home shows a picture instead of Daylight.
 *
 * Glass has to see the real wallpaper to bend it, but Android only hands the wallpaper's pixels to privileged apps.
 * So Glint keeps its own copy: when you choose a photo through Glint, it sets that photo as the Home wallpaper and
 * saves the same crop here, tagged with the wallpaper id Android gave it. If the phone's wallpaper later changes
 * behind Glint's back, the id no longer matches and the glass falls back to plain frost instead of bending the wrong
 * picture. (If Android does allow reading the wallpaper directly, that is used too.)
 *
 * Two textures: a sharp half-resolution copy for the bent rim, and a heavily blurred eighth-resolution copy for the
 * frosted body. Both are plain GPU bitmaps, so the glass can sample them many times per pixel at 120 Hz.
 */
final class GlassWallpaper {
  private GlassWallpaper(){}
  static final String FILE="glass-wallpaper.png",ID="glass_wallpaper_id";

  private static Bitmap sharp,soft;private static int loadedId=Integer.MIN_VALUE,loadingId=Integer.MIN_VALUE;
  /** The panel the copies were cut for: a fold's cover and inner screens differ, so a change of panel re-cuts them. */
  private static int loadedW,loadedH;
  private static boolean wanted,blind,lastPhoto,listening;
  /** Glint is setting a photo itself: its own wallpaper-change callback must not race the copy being saved. */
  private static volatile boolean choosing;
  private static BitmapShader sharpShader,softShader;private static int shaderW,shaderH;
  private static final Handler MAIN=new Handler(Looper.getMainLooper());

  /** Home shows a photo and the glass has it: bend the photo. */
  static boolean ready(){return wanted&&sharp!=null&&!blind;}
  /** Home shows something the glass can't see (another app's live wallpaper, or a photo Glint has no copy of). */
  static boolean blind(){return wanted&&(blind||sharp==null);}

  /** Keeps the copy in step with what Home shows. {@code photo}: Home shows the phone's wallpaper, not Daylight. */
  static void refresh(Context c,boolean photo){
    Context app=c.getApplicationContext();
    lastPhoto=photo;
    WallpaperManager wm=WallpaperManager.getInstance(app);
    // Re-read whenever the phone's wallpaper changes behind Glint's back (Samsung's Wallpaper & style, Gallery…).
    if(!listening){listening=true;try{wm.addOnColorsChangedListener((colors,which)->{if(!choosing&&(which&WallpaperManager.FLAG_SYSTEM)!=0)refresh(app,lastPhoto);},MAIN);}catch(Throwable ignored){}}
    if(!photo){if(wanted){wanted=false;LiquidGlass.invalidateAll();}return;}
    int id;
    try{
      if(wm.getWallpaperInfo()!=null){boolean was=blind;wanted=true;blind=true;if(!was)LiquidGlass.invalidateAll();return;}   // a live wallpaper: nothing to read
      id=wm.getWallpaperId(WallpaperManager.FLAG_SYSTEM);
    }catch(RuntimeException e){wanted=true;blind=true;LiquidGlass.invalidateAll();return;}
    boolean was=wanted;wanted=true;
    int[] panel=panel(app);int sw=panel[0],sh=panel[1];
    if(id==loadedId&&sharp!=null&&sw==loadedW&&sh==loadedH){blind=false;if(!was)LiquidGlass.invalidateAll();return;}
    if(id==loadingId)return;
    loadingId=id;
    new Thread(()->{
      Bitmap src=null;
      SharedPreferences p=app.getSharedPreferences("studio",0);
      File f=new File(app.getFilesDir(),FILE);
      if(f.exists()&&p.getInt(ID,Integer.MIN_VALUE)==id)src=BitmapFactory.decodeFile(f.getPath());
      if(src==null)src=readSystem(wm,Math.max(sw,sh));
      Bitmap[] out=src==null?null:prepare(src,sw,sh);
      MAIN.post(()->{
        if(loadingId!=id)return;loadingId=Integer.MIN_VALUE;
        if(choosing)return;   // Glint is setting a photo right now; its own result decides
        // A picture the glass can't read: it shows dark smoked glass instead (see LiquidGlass), so words still read.
        if(out==null){blind=true;sharp=soft=null;}
        else{sharp=out[0];soft=out[1];loadedId=id;loadedW=sw;loadedH=sh;blind=false;sharpShader=softShader=null;}
        LiquidGlass.invalidateAll();
      });
    },"glass-wallpaper").start();
  }

  /**
   * Sets a photo the person chose as the Home wallpaper (lock screen untouched) and keeps the same crop for the glass,
   * centre-cropped. The wallpaper editor ({@link WallpaperEditor}) frames it first; this is the no-questions path.
   */
  static void choose(Context c,Uri uri,java.util.function.Consumer<Boolean> done){
    Context app=c.getApplicationContext();
    int[] panel=panel(app);final int W=panel[0],H=panel[1];
    new Thread(()->{
      Bitmap crop=null;
      try{Bitmap src=decode(app,uri,Math.max(W,H));if(src!=null)crop=cover(src,W,H,1f);}
      catch(Throwable e){android.util.Log.w("GlintGlass","Couldn't open that photo",e);}
      Bitmap ready=crop;
      if(ready==null)MAIN.post(()->done.accept(false));else set(app,ready,WallpaperManager.FLAG_SYSTEM,done);
    },"glass-wallpaper-open").start();
  }

  /**
   * Sets a picture already cut to the panel ({@link #panel}) as the wallpaper. {@code which}: WallpaperManager's
   * FLAG_SYSTEM (Home), FLAG_LOCK, or both. When Home changes, the glass keeps the same picture so it bends exactly
   * what is behind it. Runs off the main thread; calls back on it with true when the wallpaper changed.
   */
  static void set(Context c,Bitmap crop,int which,java.util.function.Consumer<Boolean> done){
    Context app=c.getApplicationContext();
    int[] panel=panel(app);final int W=panel[0],H=panel[1];
    boolean home=(which&WallpaperManager.FLAG_SYSTEM)!=0;
    if(home)choosing=true;
    new Thread(()->{
      boolean ok=false;
      try{
        WallpaperManager wm=WallpaperManager.getInstance(app);
        int id=wm.setBitmap(crop,null,true,which);
        if(home){
          File f=new File(app.getFilesDir(),FILE);
          try(FileOutputStream o=new FileOutputStream(f)){crop.compress(Bitmap.CompressFormat.PNG,100,o);}
          int real=id>0&&which==WallpaperManager.FLAG_SYSTEM?id:wm.getWallpaperId(WallpaperManager.FLAG_SYSTEM);
          app.getSharedPreferences("studio",0).edit().putInt(ID,real).putBoolean("system_wallpaper",true).apply();
          Bitmap[] out=prepare(crop,W,H);
          MAIN.post(()->{sharp=out[0];soft=out[1];loadedId=real;loadedW=W;loadedH=H;loadingId=Integer.MIN_VALUE;blind=false;wanted=true;sharpShader=softShader=null;LiquidGlass.invalidateAll();});
        }
        ok=true;
      }catch(Throwable e){android.util.Log.w("GlintGlass","Couldn't set that photo as the wallpaper",e);}
      boolean result=ok;MAIN.post(()->{if(home){choosing=false;if(!result)refresh(app,lastPhoto);}done.accept(result);});
    },"glass-wallpaper-set").start();
  }

  /**
   * The phone's own wallpaper file. Android only hands it to apps with All-files access (or privileged ones); without
   * that it throws, and the glass stays plain frost rather than bending the wrong picture. getWallpaperFile, unlike
   * getDrawable, never substitutes the stock wallpaper.
   */
  private static Bitmap readSystem(WallpaperManager wm,int longest){
    try(android.os.ParcelFileDescriptor fd=wm.getWallpaperFile(WallpaperManager.FLAG_SYSTEM)){
      if(fd==null)return null;
      byte[] bytes;
      try(java.io.FileInputStream in=new java.io.FileInputStream(fd.getFileDescriptor());java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream()){
        byte[] buf=new byte[1<<16];int n;while((n=in.read(buf))>0)out.write(buf,0,n);bytes=out.toByteArray();
      }
      ImageDecoder.Source s=ImageDecoder.createSource(java.nio.ByteBuffer.wrap(bytes));
      return ImageDecoder.decodeBitmap(s,(d,info,src)->{
        int iw=info.getSize().getWidth(),ih=info.getSize().getHeight(),big=Math.max(iw,ih);
        if(big>longest*1.5f){float k=longest*1.5f/big;d.setTargetSize(Math.max(1,Math.round(iw*k)),Math.max(1,Math.round(ih*k)));}
        d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
      });
    }catch(Throwable e){
      android.util.Log.w("GlintGlass","Can't read the phone's wallpaper ("+e.getClass().getSimpleName()+": "+e.getMessage()+"); glass stays frosted",e instanceof SecurityException?null:e);
      return null;
    }
  }

  /**
   * A small copy of the phone's Home wallpaper, for the Wallpaper sheet, or null when Glint can't see it (a live
   * wallpaper, or a picture set elsewhere). Off the main thread: it may decode Glint's saved copy.
   */
  static Bitmap thumbnail(Context c){
    Context app=c.getApplicationContext();int id;
    try{WallpaperManager wm=WallpaperManager.getInstance(app);if(wm.getWallpaperInfo()!=null)return null;id=wm.getWallpaperId(WallpaperManager.FLAG_SYSTEM);}
    catch(RuntimeException e){return null;}
    Bitmap cached=sharp;
    if(cached!=null&&loadedId==id)return cached;
    File f=new File(app.getFilesDir(),FILE);
    if(!f.exists()||app.getSharedPreferences("studio",0).getInt(ID,Integer.MIN_VALUE)!=id)return null;
    BitmapFactory.Options o=new BitmapFactory.Options();o.inSampleSize=4;
    return BitmapFactory.decodeFile(f.getPath(),o);
  }

  /** Whether Glint may read the phone's wallpaper directly (All-files access granted in Android Settings). */
  static boolean canReadPhone(){
    try{return android.os.Environment.isExternalStorageManager();}catch(Throwable e){return false;}
  }

  /** The whole panel in portrait, not the app's window, so the crop matches what Android shows edge to edge. */
  static int[] panel(Context c){
    android.util.DisplayMetrics m=c.getResources().getDisplayMetrics();
    int w=m.widthPixels,h=m.heightPixels;
    try{android.view.WindowManager wm=c.getSystemService(android.view.WindowManager.class);Rect b=wm.getMaximumWindowMetrics().getBounds();w=b.width();h=b.height();}catch(Throwable ignored){}
    return new int[]{Math.max(1,Math.min(w,h)),Math.max(1,Math.max(w,h))};
  }

  /** The bitmap as a shader in window pixels: the wallpaper fills the window the way Android draws it (centre crop). */
  static Shader sharp(int w,int h){if(sharpShader==null||w!=shaderW||h!=shaderH)build(w,h);return sharpShader;}
  /** Full panel resolution, for Liquid Glass: its clear middle sits right beside the real wallpaper, so it must be as sharp. */
  static Shader full(int w,int h){if(softShader==null||w!=shaderW||h!=shaderH)build(w,h);return softShader;}
  private static void build(int w,int h){
    shaderW=w;shaderH=h;
    sharpShader=shader(sharp,w,h);softShader=shader(soft,w,h);
  }
  private static BitmapShader shader(Bitmap b,int w,int h){
    BitmapShader s=new BitmapShader(b,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);
    if(android.os.Build.VERSION.SDK_INT>=33)s.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
    // The copies are cut for the panel upright. Fill the window the way Android fills it with the wallpaper: one uniform
    // scale, centred. Upright on a phone that is exactly the old plain scale; turned or unfolded it never stretches.
    float k=Math.max(w/(float)b.getWidth(),h/(float)b.getHeight());
    Matrix mx=new Matrix();mx.setScale(k,k);mx.postTranslate((w-b.getWidth()*k)/2f,(h-b.getHeight()*k)/2f);s.setLocalMatrix(mx);
    return s;
  }

  // ---------------- Pixels ----------------

  static Bitmap decode(Context c,Uri uri,int longest)throws java.io.IOException{
    if(android.os.Build.VERSION.SDK_INT>=28){
      ImageDecoder.Source s=ImageDecoder.createSource(c.getContentResolver(),uri);
      return ImageDecoder.decodeBitmap(s,(d,info,src)->{
        int iw=info.getSize().getWidth(),ih=info.getSize().getHeight(),big=Math.max(iw,ih);
        if(big>longest*1.5f){float k=longest*1.5f/big;d.setTargetSize(Math.max(1,Math.round(iw*k)),Math.max(1,Math.round(ih*k)));}
        d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
      });
    }
    try(InputStream in=c.getContentResolver().openInputStream(uri)){return BitmapFactory.decodeStream(in);}
  }

  /** Two copies with the screen's aspect: sharp at half size, frosted at an eighth. */
  /** Two copies with the screen's aspect: half size (the finger drop's, unchanged) and full size (the clear glass's). */
  static Bitmap[] prepare(Bitmap src,int sw,int sh){
    Bitmap sharp=cover(src,Math.max(1,sw/2),Math.max(1,sh/2),1f);
    // Already exactly the panel's size (Glint's own picks): use it as is rather than resampling a copy.
    Bitmap full=src.getWidth()==sw&&src.getHeight()==sh?src:cover(src,Math.max(1,sw),Math.max(1,sh),1f);
    return new Bitmap[]{sharp,full};
  }

  /** Scales and centre-crops {@code src} to exactly w×h. */
  static Bitmap cover(Bitmap src,int w,int h,float extra){
    Bitmap out=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
    Canvas c=new Canvas(out);
    float k=Math.max(w/(float)src.getWidth(),h/(float)src.getHeight())*extra;
    float dw=src.getWidth()*k,dh=src.getHeight()*k;
    RectF dst=new RectF((w-dw)/2f,(h-dh)/2f,(w+dw)/2f,(h+dh)/2f);
    Paint p=new Paint(Paint.FILTER_BITMAP_FLAG|Paint.ANTI_ALIAS_FLAG);
    c.drawBitmap(src,null,dst,p);
    return out;
  }

  /** One separable box blur pass of radius r, in place. */
  static void blur(Bitmap b,int r){
    int w=b.getWidth(),h=b.getHeight();int[] px=new int[w*h],tmp=new int[w*h];
    b.getPixels(px,0,w,0,0,w,h);
    box(px,tmp,w,h,r,true);box(tmp,px,w,h,r,false);
    b.setPixels(px,0,w,0,0,w,h);
  }
  private static void box(int[] in,int[] out,int w,int h,int r,boolean horizontal){
    int lines=horizontal?h:w,len=horizontal?w:h;float div=2*r+1;
    for(int l=0;l<lines;l++){
      int sr=0,sg=0,sb=0;
      for(int i=-r;i<=r;i++){int c=in[idx(l,clampI(i,0,len-1),w,horizontal)];sr+=(c>>16)&255;sg+=(c>>8)&255;sb+=c&255;}
      for(int i=0;i<len;i++){
        out[idx(l,i,w,horizontal)]=0xFF000000|(Math.round(sr/div)<<16)|(Math.round(sg/div)<<8)|Math.round(sb/div);
        int a=in[idx(l,clampI(i+r+1,0,len-1),w,horizontal)],o=in[idx(l,clampI(i-r,0,len-1),w,horizontal)];
        sr+=((a>>16)&255)-((o>>16)&255);sg+=((a>>8)&255)-((o>>8)&255);sb+=(a&255)-(o&255);
      }
    }
  }
  private static int idx(int line,int i,int w,boolean horizontal){return horizontal?line*w+i:i*w+line;}
  private static int clampI(int v,int lo,int hi){return v<lo?lo:v>hi?hi:v;}
}
