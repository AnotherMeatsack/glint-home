package dev.glint.launcher;

import android.animation.ValueAnimator;
import android.app.WallpaperManager;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.*;
import android.view.animation.PathInterpolator;
import android.widget.*;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Locale;

/**
 * Framing a photo for the wallpaper, as on iPhone. The photo fills the screen: pinch to zoom, drag to place it,
 * double-tap to start over, tap to hide the controls. Home's own icons and widgets float over it (Preview), so you see
 * what will sit where before you set it.
 *
 * Extend lets the picture sit smaller than the screen or be moved past its edges. The space it leaves is filled with
 * the photo's own edges carried outward and softened, and the photo's border melts into it, so a landscape shot or a
 * subject moved lower still reads as one picture.
 *
 * Look offers Natural, Black & White and Dim. Done asks where it goes (Home Screen, Lock Screen or both). The photo
 * and its framing are kept, so Settings › Wallpaper › Adjust current photo reopens it exactly as it was left.
 */
final class WallpaperEditor extends Overlay {
  static final String SOURCE="wallpaper-source.jpg",FRAMING="wallpaper_framing";
  interface Loader{Bitmap load(int longest)throws Exception;}

  private static final String[] LOOKS={"Natural","Black & White","Dim"};
  private static final Handler MAIN=new Handler(Looper.getMainLooper());

  private final HomeActivity h;
  private final Stage stage;
  private final LinearLayout top,bar;
  private final TextView cancel,done,hint;
  private final Tool extendTool,lookTool,previewTool;
  private final ProgressBar spinner;
  private final int panelW,panelH;

  private Bitmap photo,field;private int fieldPad;private float fieldKx=1,fieldKy=1;
  /** Where the wallpaper lands in this view: the panel's shape, as large as fits (on a phone, the whole view). */
  private final RectF frame=new RectF();
  /** Placement, photo px → view px: x·s + tx. */
  private float s=1,tx,ty;
  private boolean extend,preview=true,busy,framed,chromeShown=true;
  private int look;
  /** Framing to restore (photo-relative centre x and y, zoom as a multiple of "fills the screen"), or null. */
  private float[] restore;
  private ValueAnimator anim;

  WallpaperEditor(HomeActivity h,Uri uri){this(h,longest->GlassWallpaper.decode(h,uri,longest),null);}

  /** Reopens the photo last set through the editor, framed as it was left. */
  static WallpaperEditor adjust(HomeActivity h){
    File f=source(h);
    float[] fr=null;boolean ext=false;int lk=0;
    String saved=h.prefs.getString(FRAMING,null);
    if(saved!=null)try{String[] p=saved.split(",");fr=new float[]{Float.parseFloat(p[0]),Float.parseFloat(p[1]),Float.parseFloat(p[2])};ext=p[3].equals("1");lk=Integer.parseInt(p[4]);}catch(RuntimeException bad){fr=null;}
    WallpaperEditor e=new WallpaperEditor(h,longest->decodeFile(f,longest),fr);
    e.extend=ext;e.look=Math.max(0,Math.min(LOOKS.length-1,lk));e.refreshTools();
    return e;
  }
  /** There is a photo to reopen. */
  static boolean canAdjust(Context c){return source(c).isFile();}
  static File source(Context c){return new File(c.getFilesDir(),SOURCE);}

  private WallpaperEditor(HomeActivity h,Loader loader,float[] restore){
    super(h);this.h=h;this.restore=restore;recede=0f;dim=0f;
    int[] panel=GlassWallpaper.panel(h);panelW=panel[0];panelH=panel[1];
    setBackgroundColor(0xFF000000);
    stage=new Stage(h);addView(stage,new LayoutParams(-1,-1));

    // Top: Cancel and Done, as in iOS's photo wallpaper editor.
    top=new LinearLayout(h);top.setGravity(Gravity.CENTER_VERTICAL);top.setPadding(dp(16),0,dp(16),0);
    cancel=capsule("Cancel",false);cancel.setOnClickListener(v->{if(!busy)close();});
    done=capsule("Done",true);done.setOnClickListener(v->{if(!busy&&photo!=null){Haptics.confirm(v);where();}});done.setAlpha(0.4f);
    top.addView(cancel,new LinearLayout.LayoutParams(-2,dp(40)));top.addView(new View(h),new LinearLayout.LayoutParams(0,1,1));top.addView(done,new LinearLayout.LayoutParams(-2,dp(40)));
    addView(top,new LayoutParams(-1,-2,Gravity.TOP));

    hint=Glint.text(h,"Pinch to zoom · Drag to move",13,560,Glint.INK);hint.setGravity(Gravity.CENTER);hint.setPadding(dp(14),dp(8),dp(14),dp(8));
    hint.setBackground(dark(dp(16)));hint.setAlpha(0);hint.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    addView(hint,new LayoutParams(-2,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL));

    // Bottom: the three tools in one capsule.
    bar=new LinearLayout(h);bar.setGravity(Gravity.CENTER);bar.setPadding(dp(8),dp(8),dp(8),dp(6));bar.setBackground(dark(dp(30)));
    extendTool=new Tool("extend","Extend",this::toggleExtend);
    lookTool=new Tool("look","Natural",this::nextLook);
    previewTool=new Tool("preview","Preview",this::togglePreview);
    bar.addView(extendTool,new LinearLayout.LayoutParams(dp(88),-2));bar.addView(lookTool,new LinearLayout.LayoutParams(dp(100),-2));bar.addView(previewTool,new LinearLayout.LayoutParams(dp(88),-2));
    addView(bar,new LayoutParams(-2,-2,Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL));
    refreshTools();

    spinner=new ProgressBar(h);spinner.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(Glint.INK2));
    addView(spinner,new LayoutParams(dp(36),dp(36),Gravity.CENTER));

    setOnApplyWindowInsetsListener((v,in)->{
      android.graphics.Insets bars=in.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
      ((LayoutParams)top.getLayoutParams()).topMargin=bars.top+dp(8);
      ((LayoutParams)hint.getLayoutParams()).topMargin=bars.top+dp(62);
      ((LayoutParams)bar.getLayoutParams()).bottomMargin=bars.bottom+dp(18);
      top.requestLayout();return in;
    });
    setContentDescription("Wallpaper editor");

    int longest=Math.max(panelW,panelH);
    new Thread(()->{
      Bitmap p=null;Object[] fl=null;
      try{p=loader.load(longest);fl=field(p);}catch(Throwable e){android.util.Log.w("GlintWallpaper","Couldn't open that photo",e);p=null;}
      Bitmap loaded=p;Object[] f=fl;
      MAIN.post(()->{
        spinner.setVisibility(GONE);
        if(loaded==null){h.toast("Couldn't open that photo");close();return;}
        photo=loaded;field=(Bitmap)f[0];fieldPad=(int)f[1];fieldKx=(float)f[2];fieldKy=(float)f[3];
        done.animate().alpha(1).setDuration(200).start();
        frameUp();stage.invalidate();
        hint.animate().alpha(1).setDuration(260).start();
        hint.postDelayed(this::hideHint,3200);
        // Copy Home again once anything it was still animating (leaving edit mode, a sheet closing) has settled.
        stage.postDelayed(()->{stage.collected=false;stage.invalidate();},450);
      });
    },"wallpaper-editor-open").start();
  }

  @Override void apply(float p){
    setAlpha(Glint.clamp(p,0,1));
    float k=1.035f-0.035f*Glint.clamp(p,0,1);stage.setScaleX(k);stage.setScaleY(k);
  }
  @Override protected void onDetachedFromWindow(){super.onDetachedFromWindow();if(anim!=null)anim.cancel();photo=null;field=null;}

  // ---------------- Framing ----------------

  private float cover(){return Math.max(frame.width()/photo.getWidth(),frame.height()/photo.getHeight());}
  private float fit(){return Math.min(frame.width()/photo.getWidth(),frame.height()/photo.getHeight());}
  private float minS(){return extend?Math.min(fit()*0.7f,cover()):cover();}
  private float maxS(){return cover()*5f;}
  /** Without Extend the photo always covers the screen; with it, its middle stays on screen. */
  private float clampX(float x,float sc){
    float w=photo.getWidth()*sc;
    if(extend)return Glint.clamp(x,frame.left-w/2,frame.right-w/2);
    return w<=frame.width()?frame.centerX()-w/2:Glint.clamp(x,frame.right-w,frame.left);
  }
  private float clampY(float y,float sc){
    float hgt=photo.getHeight()*sc;
    if(extend)return Glint.clamp(y,frame.top-hgt/2,frame.bottom-hgt/2);
    return hgt<=frame.height()?frame.centerY()-hgt/2:Glint.clamp(y,frame.bottom-hgt,frame.top);
  }
  /** The framing, independent of this view's size: photo-relative centre and zoom relative to "fills the screen". */
  private float[] framing(){
    float cx=(frame.centerX()-tx)/(photo.getWidth()*s),cy=(frame.centerY()-ty)/(photo.getHeight()*s);
    return new float[]{cx,cy,s/cover()};
  }
  private void place(float[] f){
    s=Glint.clamp(f[2]*cover(),minS(),maxS());
    tx=clampX(frame.centerX()-f[0]*photo.getWidth()*s,s);ty=clampY(frame.centerY()-f[1]*photo.getHeight()*s,s);
  }
  /** The starting framing: as it was left (Adjust), or centred, filling the screen (or whole, with Extend). */
  private void frameUp(){
    if(photo==null||frame.isEmpty())return;
    if(restore!=null){place(restore);restore=null;}
    else home();
    framed=true;
  }
  private void home(){
    s=extend?fit():cover();
    tx=frame.centerX()-photo.getWidth()*s/2;ty=frame.centerY()-photo.getHeight()*s/2;
  }
  private void animateTo(float ns,float nx,float ny){
    if(anim!=null)anim.cancel();
    if(!StudioMotion.enabled(getContext())){s=ns;tx=nx;ty=ny;stage.invalidate();return;}
    float s0=s,x0=tx,y0=ty;
    anim=ValueAnimator.ofFloat(0,1);anim.setDuration(420);anim.setInterpolator(new PathInterpolator(0.2f,0.9f,0.25f,1f));
    anim.addUpdateListener(a->{float t=(float)a.getAnimatedValue();s=s0+(ns-s0)*t;tx=x0+(nx-x0)*t;ty=y0+(ny-y0)*t;stage.invalidate();});
    anim.start();
  }
  /** After a gesture: back inside the limits, zooming about the screen's middle. */
  private void settle(){
    float ts=Glint.clamp(s,minS(),maxS());
    float cx=frame.centerX(),cy=frame.centerY();
    float nx=clampX(cx-(cx-tx)*(ts/s),ts),ny=clampY(cy-(cy-ty)*(ts/s),ts);
    if(Math.abs(ts-s)>1e-4f||Math.abs(nx-tx)>0.5f||Math.abs(ny-ty)>0.5f)animateTo(ts,nx,ny);
  }

  // ---------------- Tools ----------------

  private void toggleExtend(){
    if(photo==null)return;
    extend=!extend;refreshTools();
    // On: the whole photo, with the space around it filled. Off: back to filling the screen.
    float ts=extend?fit():Glint.clamp(s,cover(),maxS());
    float nx=frame.centerX()-photo.getWidth()*ts/2,ny=frame.centerY()-photo.getHeight()*ts/2;
    if(!extend){float cx=frame.centerX(),cy=frame.centerY();nx=clampX(cx-(cx-tx)*(ts/s),ts);ny=clampY(cy-(cy-ty)*(ts/s),ts);}
    animateTo(ts,nx,ny);
  }
  private void nextLook(){look=(look+1)%LOOKS.length;refreshTools();stage.invalidate();}
  private void togglePreview(){preview=!preview;refreshTools();stage.invalidate();}
  private void refreshTools(){
    if(extendTool==null)return;
    extendTool.on(extend);lookTool.on(look!=0);lookTool.text(LOOKS[look]);previewTool.on(preview);
  }
  private void hideHint(){if(hint.getAlpha()>0)hint.animate().alpha(0).setDuration(240).start();}
  private void toggleChrome(){
    chromeShown=!chromeShown;boolean shown=chromeShown;
    for(View v:new View[]{top,bar}){
      v.animate().cancel();
      if(shown){v.setVisibility(VISIBLE);v.animate().alpha(1).setDuration(200).withEndAction(null).start();}
      else v.animate().alpha(0).setDuration(200).withEndAction(()->{if(!chromeShown)v.setVisibility(INVISIBLE);}).start();
    }
    hideHint();
  }

  // ---------------- Setting it ----------------

  /** iOS's question: which screen gets the picture. */
  private void where(){
    Overlay.Sheet s=new Overlay.Sheet(h,"Set Wallpaper");
    Welcome.action(h,s,Today.primary(h,"Set Home Screen",false,()->{s.close();commit(WallpaperManager.FLAG_SYSTEM);}));
    Welcome.action(h,s,Today.pill(h,"Set Lock Screen",null,()->{s.close();commit(WallpaperManager.FLAG_LOCK);}));
    Welcome.action(h,s,Today.pill(h,"Set Both",null,()->{s.close();commit(WallpaperManager.FLAG_SYSTEM|WallpaperManager.FLAG_LOCK);}));
    h.show(s);
  }
  private void commit(int which){
    if(busy||photo==null)return;busy=true;
    if(anim!=null)anim.cancel();
    spinner.setVisibility(VISIBLE);done.setAlpha(0.4f);
    Bitmap src=photo,fld=field;RectF fr=new RectF(frame);float ss=s,sx=tx,sy=ty;boolean ext=extend;int lk=look;
    float[] framing=framing();int pad=fieldPad;float kx=fieldKx,ky=fieldKy;
    boolean home=(which&WallpaperManager.FLAG_SYSTEM)!=0;
    new Thread(()->{
      Bitmap out=null;
      try{
        out=Bitmap.createBitmap(panelW,panelH,Bitmap.Config.ARGB_8888);
        Canvas c=new Canvas(out);c.scale(panelW/fr.width(),panelH/fr.height());c.translate(-fr.left,-fr.top);
        Pass p=new Pass(src,fld,pad,kx,ky);p.draw(c,fr,ss,sx,sy,ext,lookFilter(lk,false));
        if(home){
          // Kept so the wallpaper can be reframed later from the original photo, not from the cropped result.
          File f=source(h),tmp=new File(h.getFilesDir(),SOURCE+".tmp");
          try(FileOutputStream o=new FileOutputStream(tmp)){src.compress(Bitmap.CompressFormat.JPEG,92,o);}
          if(!tmp.renameTo(f))android.util.Log.w("GlintWallpaper","Couldn't keep the photo for later adjusting");
          h.prefs.edit().putString(FRAMING,String.format(Locale.US,"%.5f,%.5f,%.5f,%d,%d",framing[0],framing[1],framing[2],ext?1:0,lk)).apply();
        }
      }catch(Throwable e){android.util.Log.w("GlintWallpaper","Couldn't render the wallpaper",e);out=null;}
      Bitmap ready=out;
      MAIN.post(()->{
        if(ready==null){busy=false;spinner.setVisibility(GONE);done.setAlpha(1);h.toast("Couldn't set the wallpaper");return;}
        GlassWallpaper.set(h,ready,which,ok->{
          busy=false;spinner.setVisibility(GONE);done.setAlpha(1);
          if(!ok){h.toast("Couldn't set the wallpaper");return;}
          if(home)h.syncBackdrop();
          h.toast(which==WallpaperManager.FLAG_LOCK?"Lock Screen set":which==WallpaperManager.FLAG_SYSTEM?"Home Screen set":"Wallpaper set");
          close();
        });
      });
    },"wallpaper-editor-set").start();
  }

  // ---------------- Pixels ----------------

  /**
   * The photo's edges carried outward on every side, softened: drawn under the photo where it doesn't cover the
   * screen. Small (a picture's width of 80 px plus as much again around it) and blurred, then scaled up; beyond its
   * own border the shader keeps the edge colour going. Returns {bitmap, pad, photo px per field px x, … y}.
   */
  private static Object[] field(Bitmap photo){
    int pw=photo.getWidth(),ph=photo.getHeight(),L=80;float k=L/(float)Math.max(pw,ph);
    int sw=Math.max(2,Math.round(pw*k)),sh=Math.max(2,Math.round(ph*k)),pad=L;
    Bitmap small=Bitmap.createScaledBitmap(photo,sw,sh,true);
    Bitmap f=Bitmap.createBitmap(sw+2*pad,sh+2*pad,Bitmap.Config.ARGB_8888);
    Paint p=new Paint(Paint.FILTER_BITMAP_FLAG);BitmapShader edge=new BitmapShader(small,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);
    Matrix m=new Matrix();m.setTranslate(pad,pad);edge.setLocalMatrix(m);p.setShader(edge);
    new Canvas(f).drawRect(0,0,f.getWidth(),f.getHeight(),p);
    for(int i=0;i<3;i++)GlassWallpaper.blur(f,5);   // three box passes: close to a Gaussian
    return new Object[]{f,pad,pw/(float)sw,ph/(float)sh};
  }

  /** Natural, Black & White or Dim; {@code glass}: also as Home's clear glass shows a photo. */
  private static ColorFilter lookFilter(int look,boolean glass){
    ColorMatrix m=new ColorMatrix();
    if(look==1){m.setSaturation(0);ColorMatrix contrast=new ColorMatrix(new float[]{1.08f,0,0,0,-10, 0,1.08f,0,0,-10, 0,0,1.08f,0,-10, 0,0,0,1,0});m.postConcat(contrast);}
    else if(look==2)m.setScale(0.7f,0.7f,0.7f,1f);
    if(glass){
      // Home's clear glass over a photo: a little more colour, the darks lifted, the brightest parts softened, a light smoke.
      ColorMatrix clear=new ColorMatrix();clear.setSaturation(1.2f);
      clear.postConcat(new ColorMatrix(new float[]{0.62f,0,0,0,28, 0,0.62f,0,0,28, 0,0,0.62f,0,28, 0,0,0,1,0}));
      m.postConcat(clear);
    }
    return look==0&&!glass?null:new ColorMatrixColorFilter(m);
  }

  /** One drawing of the picture: own paints and shader, so the export can run off the main thread. */
  private static final class Pass {
    final Bitmap photo,field;final int pad;final float kx,ky;
    final Paint photoPaint=new Paint(Paint.FILTER_BITMAP_FLAG|Paint.ANTI_ALIAS_FLAG),fieldPaint=new Paint(Paint.FILTER_BITMAP_FLAG),feather=new Paint(Paint.ANTI_ALIAS_FLAG);
    final BitmapShader fieldShader;final Matrix m=new Matrix(),fm=new Matrix();final RectF pr=new RectF(),vis=new RectF();
    Pass(Bitmap photo,Bitmap field,int pad,float kx,float ky){
      this.photo=photo;this.field=field;this.pad=pad;this.kx=kx;this.ky=ky;
      fieldShader=new BitmapShader(field,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);fieldPaint.setShader(fieldShader);
      feather.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
    }
    void draw(Canvas c,RectF frame,float s,float tx,float ty,boolean extend,ColorFilter filter){
      pr.set(tx,ty,tx+photo.getWidth()*s,ty+photo.getHeight()*s);
      boolean covers=pr.left<=frame.left+0.5f&&pr.top<=frame.top+0.5f&&pr.right>=frame.right-0.5f&&pr.bottom>=frame.bottom-0.5f;
      c.save();c.clipRect(frame);
      m.setScale(s,s);m.postTranslate(tx,ty);photoPaint.setColorFilter(filter);
      if(covers||!extend){
        if(!covers)c.drawColor(0xFF000000);   // only for an instant, while a gesture rubber-bands past an edge
        c.drawBitmap(photo,m,photoPaint);c.restore();return;
      }
      fm.setTranslate(-pad,-pad);fm.postScale(kx*s,ky*s);fm.postTranslate(tx,ty);fieldShader.setLocalMatrix(fm);
      fieldPaint.setColorFilter(filter);c.drawRect(frame,fieldPaint);
      vis.set(pr);
      if(vis.intersect(frame)){
        int layer=c.saveLayer(vis,null);
        c.drawBitmap(photo,m,photoPaint);
        // The photo's border melts into the extension wherever the extension shows.
        float f=Math.min(Math.min(frame.width(),frame.height())*0.07f,Math.min(pr.width(),pr.height())*0.25f);
        if(pr.left>frame.left+0.5f)edge(c,pr.left,0,pr.left+f,0,pr.left,pr.top,pr.left+f,pr.bottom);
        if(pr.right<frame.right-0.5f)edge(c,pr.right,0,pr.right-f,0,pr.right-f,pr.top,pr.right,pr.bottom);
        if(pr.top>frame.top+0.5f)edge(c,0,pr.top,0,pr.top+f,pr.left,pr.top,pr.right,pr.top+f);
        if(pr.bottom<frame.bottom-0.5f)edge(c,0,pr.bottom,0,pr.bottom-f,pr.left,pr.bottom-f,pr.right,pr.bottom);
        c.restoreToCount(layer);
      }
      c.restore();
    }
    private void edge(Canvas c,float x0,float y0,float x1,float y1,float l,float t,float r,float b){
      feather.setShader(new LinearGradient(x0,y0,x1,y1,new int[]{0xFF000000,0x66000000,0x00000000},new float[]{0,0.4f,1},Shader.TileMode.CLAMP));
      c.drawRect(l,t,r,b,feather);
    }
  }

  static Bitmap decodeFile(File f,int longest)throws java.io.IOException{
    return ImageDecoder.decodeBitmap(ImageDecoder.createSource(f),(d,info,src)->{
      int iw=info.getSize().getWidth(),ih=info.getSize().getHeight(),big=Math.max(iw,ih);
      if(big>longest*1.5f){float k=longest*1.5f/big;d.setTargetSize(Math.max(1,Math.round(iw*k)),Math.max(1,Math.round(ih*k)));}
      d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
    });
  }

  // ---------------- The canvas ----------------

  /** Shows the picture (and Home over it) and takes the pinches and drags. */
  private final class Stage extends View {
    Pass pass;Bitmap passFor;ColorFilter photoFilter;int photoLook=-1;
    final ScaleGestureDetector pinch;final GestureDetector taps;
    float lastX,lastY;
    final ArrayList<Ghost> ghosts=new ArrayList<>();boolean collected;
    final Path clip=new Path();final Paint rim=new Paint(Paint.ANTI_ALIAS_FLAG);final RectF inset=new RectF();
    ColorFilter glassFilter;int glassLook=-1;

    Stage(Context c){
      super(c);
      rim.setStyle(Paint.Style.STROKE);rim.setStrokeWidth(Math.max(1,Glint.dp(c,0.8f)));rim.setColor(0x33FFFFFF);
      pinch=new ScaleGestureDetector(c,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
        @Override public boolean onScale(ScaleGestureDetector d){
          if(photo==null)return false;
          float f=d.getScaleFactor();
          if((s<minS()&&f<1)||(s>maxS()&&f>1))f=1+(f-1)*0.35f;   // past a limit the photo resists, then springs back
          float ns=Glint.clamp(s*f,minS()*0.5f,maxS()*1.5f),k=ns/s,fx=d.getFocusX(),fy=d.getFocusY();
          tx=fx-(fx-tx)*k;ty=fy-(fy-ty)*k;s=ns;invalidate();return true;
        }
      });
      pinch.setQuickScaleEnabled(false);
      taps=new GestureDetector(c,new GestureDetector.SimpleOnGestureListener(){
        @Override public boolean onDoubleTap(MotionEvent e){
          if(photo==null)return false;Haptics.tick(Stage.this);
          float s0=s,x0=tx,y0=ty;home();float ns=s,nx=tx,ny=ty;s=s0;tx=x0;ty=y0;animateTo(ns,nx,ny);return true;
        }
        @Override public boolean onSingleTapConfirmed(MotionEvent e){toggleChrome();return true;}
      });
      setContentDescription("Photo. Pinch to zoom, drag to move, double-tap to reset.");
    }

    @Override protected void onSizeChanged(int w,int hgt,int ow,int oh){
      float[] keep=photo!=null&&framed&&!frame.isEmpty()?framing():null;
      float pa=panelW/(float)panelH,va=w/(float)Math.max(1,hgt),fw,fh;
      if(va>pa){fh=hgt;fw=hgt*pa;}else{fw=w;fh=w/pa;}
      frame.set((w-fw)/2f,(hgt-fh)/2f,(w+fw)/2f,(hgt+fh)/2f);
      if(keep!=null)place(keep);else frameUp();
      collected=false;
    }

    @Override public boolean onTouchEvent(MotionEvent e){
      if(photo==null||busy)return true;
      pinch.onTouchEvent(e);taps.onTouchEvent(e);
      int a=e.getActionMasked(),skip=a==MotionEvent.ACTION_POINTER_UP?e.getActionIndex():-1;
      float fx=0,fy=0;int n=0;
      for(int i=0;i<e.getPointerCount();i++){if(i==skip)continue;fx+=e.getX(i);fy+=e.getY(i);n++;}
      if(n>0){fx/=n;fy/=n;}
      switch(a){
        case MotionEvent.ACTION_DOWN:if(anim!=null)anim.cancel();hideHint();getParent().requestDisallowInterceptTouchEvent(true);lastX=fx;lastY=fy;break;
        case MotionEvent.ACTION_POINTER_DOWN:case MotionEvent.ACTION_POINTER_UP:lastX=fx;lastY=fy;break;
        case MotionEvent.ACTION_MOVE:{
          float dx=fx-lastX,dy=fy-lastY;lastX=fx;lastY=fy;
          // Past an edge the photo follows at a third of the pace, as a scroll view's overscroll does.
          float cx=clampX(tx,s),cy=clampY(ty,s);
          if((tx>cx+0.5f&&dx>0)||(tx<cx-0.5f&&dx<0))dx*=0.35f;
          if((ty>cy+0.5f&&dy>0)||(ty<cy-0.5f&&dy<0))dy*=0.35f;
          tx+=dx;ty+=dy;invalidate();break;
        }
        case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:settle();break;
      }
      return true;
    }

    @Override protected void onDraw(Canvas c){
      if(photo==null||field==null||frame.isEmpty())return;
      if(pass==null||passFor!=photo){pass=new Pass(photo,field,fieldPad,fieldKx,fieldKy);passFor=photo;}
      if(photoLook!=look){photoFilter=lookFilter(look,false);photoLook=look;}
      pass.draw(c,frame,s,tx,ty,extend,photoFilter);
      if(preview&&c.isHardwareAccelerated()){
        if(!collected)collect();
        if(glassLook!=look){glassFilter=lookFilter(look,true);glassLook=look;}
        for(Ghost g:ghosts){
          if(g.radius>=0){
            // Home's glass over the new photo: the picture, calmed as the real glass calms it, with a light rim.
            clip.reset();clip.addRoundRect(g.r,g.radius,g.radius,Path.Direction.CW);
            c.save();c.clipPath(clip);pass.draw(c,frame,s,tx,ty,extend,glassFilter);c.restore();
            inset.set(g.r);inset.inset(rim.getStrokeWidth()/2,rim.getStrokeWidth()/2);c.drawRoundRect(inset,g.radius,g.radius,rim);
          }
          if(g.node!=null){c.save();c.translate(g.r.left,g.r.top);((RecordingCanvas)c).drawRenderNode(g.node);c.restore();}
        }
      }
    }

    // ---- Home, over the photo ----

    /**
     * Home's icons and widgets as they are now, drawn over the photo. Glass can't be copied (it bends the old
     * wallpaper), so each glass shape is redrawn over the new photo and the words and icons on it are copied.
     */
    void collect(){
      // A sheet that just closed may still be pushing Home back: copy it once it is back in place.
      if(Math.abs(h.stage.getScaleX()-1f)>0.001f||Math.abs(h.stage.getTranslationX())>0.5f){postInvalidateOnAnimation();return;}
      collected=true;ghosts.clear();
      int[] me=new int[2];getLocationInWindow(me);
      for(View v:h.wallpaperPreviewViews())walk(v,me,1f);
    }
    private void walk(View v,int[] me,float alpha){
      if(v==null||v.getVisibility()!=VISIBLE||v.getWidth()==0||v.getHeight()==0)return;
      alpha*=v.getAlpha();if(alpha<0.05f)return;
      int[] at=new int[2];v.getLocationInWindow(at);
      RectF r=new RectF(at[0]-me[0],at[1]-me[1],at[0]-me[0]+v.getWidth(),at[1]-me[1]+v.getHeight());
      if(!RectF.intersects(r,new RectF(0,0,getWidth(),getHeight()))||!v.getGlobalVisibleRect(new Rect()))return;
      Drawable bg=v.getBackground();
      if(bg instanceof LiquidGlass.Surface){
        ghosts.add(new Ghost(r,Glint.dp(getContext(),((LiquidGlass.Surface)bg).radiusDp),null));
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++)walk(g.getChildAt(i),me,alpha);}
        else if(v instanceof TextView)ghosts.add(new Ghost(r,-1,words((TextView)v,alpha)));
        return;
      }
      if(v instanceof ViewGroup&&holdsGlass(v)){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++)walk(g.getChildAt(i),me,alpha);return;}
      RenderNode n=new RenderNode("wallpaper-preview");n.setPosition(0,0,v.getWidth(),v.getHeight());n.setAlpha(alpha);
      RecordingCanvas rc=n.beginRecording();try{v.draw(rc);}finally{n.endRecording();}
      ghosts.add(new Ghost(r,-1,n));
    }
    private boolean holdsGlass(View v){
      if(v.getBackground() instanceof LiquidGlass.Surface)return true;
      if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++)if(holdsGlass(g.getChildAt(i)))return true;}
      return false;
    }
    /** A glass pill's words and glyph (Search), without its glass. */
    private RenderNode words(TextView t,float alpha){
      RenderNode n=new RenderNode("wallpaper-preview-words");n.setPosition(0,0,t.getWidth(),t.getHeight());n.setAlpha(alpha);
      RecordingCanvas rc=n.beginRecording();
      try{
        android.text.Layout l=t.getLayout();
        int vspace=t.getHeight()-t.getExtendedPaddingTop()-t.getExtendedPaddingBottom();
        Drawable left=t.getCompoundDrawables()[0];
        if(left!=null){
          rc.save();rc.translate(t.getPaddingLeft(),t.getExtendedPaddingTop()+(vspace-left.getBounds().height())/2f);left.draw(rc);rc.restore();
        }
        if(l!=null){
          int voff=(t.getGravity()&Gravity.VERTICAL_GRAVITY_MASK)==Gravity.CENTER_VERTICAL?(vspace-l.getHeight())/2:0;
          rc.save();rc.translate(t.getCompoundPaddingLeft(),t.getExtendedPaddingTop()+voff);
          t.getPaint().setColor(t.getCurrentTextColor());l.draw(rc);rc.restore();
        }
      }finally{n.endRecording();}
      return n;
    }
  }
  /** Something of Home's drawn over the photo: a glass shape (radius ≥ 0), a copy of a view (node), or both. */
  private static final class Ghost{final RectF r;final float radius;final RenderNode node;Ghost(RectF r,float radius,RenderNode node){this.r=r;this.radius=radius;this.node=node;}}

  // ---------------- Controls ----------------

  private int dp(float v){return Glint.dp(getContext(),v);}
  /** Dark capsules: they must read over any photo, the brightest included. */
  private GradientDrawable dark(int radius){
    GradientDrawable g=new GradientDrawable();g.setColor(0xC7141416);g.setCornerRadius(radius);g.setStroke(Math.max(1,dp(0.8f)),0x24FFFFFF);return g;
  }
  private TextView capsule(String label,boolean primary){
    TextView t=Glint.text(getContext(),label,15,primary?680:600,primary?0xFF0A0A0C:Glint.INK);t.setGravity(Gravity.CENTER);t.setPadding(dp(18),0,dp(18),0);
    if(primary){GradientDrawable g=new GradientDrawable();g.setColor(0xFFFFFFFF);g.setCornerRadius(dp(20));t.setBackground(g);}else t.setBackground(dark(dp(20)));
    StudioMotion.press(t,0.94f);t.setContentDescription(label);return t;
  }

  /** A tool in the bottom capsule: an icon in a well (white when on) over its name. */
  private final class Tool extends LinearLayout {
    final String kind;final ImageView icon;final TextView label;final GradientDrawable well=new GradientDrawable();boolean on;
    Tool(String kind,String text,Runnable run){
      super(WallpaperEditor.this.getContext());this.kind=kind;setOrientation(VERTICAL);setGravity(Gravity.CENTER_HORIZONTAL);
      well.setShape(GradientDrawable.OVAL);
      icon=new ImageView(getContext());icon.setBackground(well);icon.setPadding(dp(9),dp(9),dp(9),dp(9));icon.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
      addView(icon,new LayoutParams(dp(42),dp(42)));
      label=Glint.text(getContext(),text,12,600,Glint.INK);label.setGravity(Gravity.CENTER);label.setSingleLine();label.setPadding(0,dp(5),0,0);
      label.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);addView(label,new LayoutParams(-1,-2));
      setMinimumHeight(dp(64));setOnClickListener(v->{if(busy||photo==null)return;Haptics.tick(v);run.run();});StudioMotion.press(this,0.94f);
      on(false);
    }
    void on(boolean v){
      on=v;well.setColor(v?0xFFFFFFFF:0x1FFFFFFF);icon.setImageDrawable(new Icon(kind,v?0xFF0A0A0C:Glint.INK));
      describe();
    }
    void text(String s){label.setText(s);describe();}
    private void describe(){
      String name=kind.equals("look")?"Look, "+label.getText():label.getText().toString();
      setContentDescription(name);
      if(!kind.equals("look"))setStateDescription(on?"On":"Off");
    }
  }

  /** The tools' glyphs, drawn on a 24-unit grid like {@link Glyphs}. */
  private static final class Icon extends Drawable {
    final String kind;final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);final Path path=new Path();
    Icon(String kind,int color){this.kind=kind;p.setColor(color);p.setStyle(Paint.Style.STROKE);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);p.setStrokeWidth(1.8f);}
    @Override public void draw(Canvas c){
      Rect b=getBounds();c.save();c.translate(b.left,b.top);c.scale(b.width()/24f,b.height()/24f);path.reset();
      switch(kind){
        case "extend":   // a photo with arrows leaving its corners
          c.drawRoundRect(8.5f,8.5f,15.5f,15.5f,1.6f,1.6f,p);
          path.moveTo(3.5f,7.5f);path.lineTo(3.5f,3.5f);path.lineTo(7.5f,3.5f);path.moveTo(16.5f,3.5f);path.lineTo(20.5f,3.5f);path.lineTo(20.5f,7.5f);
          path.moveTo(20.5f,16.5f);path.lineTo(20.5f,20.5f);path.lineTo(16.5f,20.5f);path.moveTo(7.5f,20.5f);path.lineTo(3.5f,20.5f);path.lineTo(3.5f,16.5f);
          c.drawPath(path,p);break;
        case "look":   // a circle, half filled
          c.drawCircle(12,12,8,p);path.addArc(4,4,20,20,90,180);path.close();p.setStyle(Paint.Style.FILL);c.drawPath(path,p);p.setStyle(Paint.Style.STROKE);break;
        default:   // preview: Home's grid of apps
          for(int i=0;i<2;i++)for(int j=0;j<2;j++)c.drawRoundRect(4.5f+i*8.5f,4.5f+j*8.5f,10.5f+i*8.5f,10.5f+j*8.5f,2f,2f,p);
      }
      c.restore();
    }
    @Override public void setAlpha(int a){p.setAlpha(a);}
    @Override public void setColorFilter(ColorFilter f){p.setColorFilter(f);}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    @Override public int getIntrinsicWidth(){return 24;}
    @Override public int getIntrinsicHeight(){return 24;}
  }
}
