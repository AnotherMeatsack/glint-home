package dev.glint.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.*;
import android.util.LruCache;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;

/**
 * Continuous-curvature shapes and one consistent icon family for every app, in three appearances chosen by
 * appearance/icon_style: "light" (the family as drawn), "dark" (near-black tiles, glyphs in their brand colour) and
 * "tinted" (one accent colour on dark glass, like iPhone's tinted Home Screen).
 */
final class Squircle {
  private Squircle(){}

  static final String LIGHT="light",DARK="dark",TINTED="tinted",GLASS="glass",AUTO="auto";

  /** Accent for the tinted appearance. Change it with setTint so cached icons are redrawn. */
  static volatile int tint=0xFFFFC27A;

  private static SharedPreferences.OnSharedPreferenceChangeListener watcher; // strong ref: prefs hold listeners weakly
  private static final HashMap<String,String> liveKeys=new HashMap<>();

  /** Rounded rectangle whose corners blend into the edges (no visible tangent break). */
  static Path path(RectF r,float radius){
    Path p=new Path();path(p,r,radius);return p;
  }
  static void path(Path p,RectF r,float radius){
    p.reset();
    float w=r.width(),h=r.height();
    float rad=Math.min(radius,Math.min(w,h)/2f);
    if(rad<=0){p.addRect(r,Path.Direction.CW);return;}
    // Corner smoothing similar to continuous corners: start the curve 1.28× the radius from the corner.
    float s=Math.min(rad*1.28f,Math.min(w,h)/2f);
    float l=r.left,t=r.top,ri=r.right,b=r.bottom;
    p.moveTo(l+s,t);
    p.lineTo(ri-s,t);
    p.cubicTo(ri-s*0.36f,t,ri,t+s*0.36f,ri,t+s);
    p.lineTo(ri,b-s);
    p.cubicTo(ri,b-s*0.36f,ri-s*0.36f,b,ri-s,b);
    p.lineTo(l+s,b);
    p.cubicTo(l+s*0.36f,b,l,b-s*0.36f,l,b-s);
    p.lineTo(l,t+s);
    p.cubicTo(l,t+s*0.36f,l+s*0.36f,t,l+s,t);
    p.close();
  }

  /** Icon mask: an iOS-like superellipse proportion (corner ≈ 22.5% of the side). */
  static float iconRadius(float size){return size*.2237f;}
  static Path icon(float size){return path(new RectF(0,0,size,size),iconRadius(size));}

  static final LruCache<String,Bitmap> cache=new LruCache<String,Bitmap>(24*1024*1024){
    @Override protected int sizeOf(String k,Bitmap v){return v.getByteCount();}
  };

  static void clear(){cache.evictAll();synchronized(liveKeys){liveKeys.clear();}}

  /** Sets the tinted appearance's accent (ARGB); clears the cache when it changes. */
  static void setTint(int argb){if(argb!=tint){tint=argb;clear();}}

  /** The current appearance: LIGHT, DARK or TINTED. Watches the preference so a change drops every cached icon. */
  static String style(Context c){
    SharedPreferences p=c.getSharedPreferences("appearance",0);
    if(watcher==null)watch(p);
    if(p.getBoolean("iphone_theme",false)){
      int night=c.getResources().getConfiguration().uiMode&android.content.res.Configuration.UI_MODE_NIGHT_MASK;
      return night==android.content.res.Configuration.UI_MODE_NIGHT_YES?DARK:LIGHT;
    }
    String s=p.getString("icon_style",LIGHT);
    if(AUTO.equals(s))return autoStyle(c);
    return DARK.equals(s)||TINTED.equals(s)||GLASS.equals(s)?s:LIGHT;
  }
  private static synchronized void watch(SharedPreferences p){
    if(watcher!=null)return;
    watcher=(prefs,key)->{if(key==null||"icon_style".equals(key))clear();};
    p.registerOnSharedPreferenceChangeListener(watcher);
  }

  /** True for icons that show the time (the clocks); their cache key carries the minute, so callers should re-request them each minute. */
  static boolean live(String pkg){return pkg!=null&&"Clock".equals(custom(pkg));}

  /** Cache key: package, size and day; then the appearance (and tint) unless light; then the minute for live icons. */
  static String key(Context c,String pkg,int px){return key(pkg,px,style(c))+"|pack:"+IconPacks.selected(c);}
  static String key(String pkg,int px,String style){
    Date now=new Date();
    StringBuilder k=new StringBuilder(pkg).append('@').append(px).append('#').append(new SimpleDateFormat("yyyyMMdd",Locale.US).format(now));
    if(!LIGHT.equals(style)){k.append('|').append(style);if(TINTED.equals(style))k.append(':').append(Integer.toHexString(tint));}
    if(live(pkg))k.append('|').append(new SimpleDateFormat("HHmm",Locale.US).format(now));
    return k.toString();
  }
  /** The cached icon for the current appearance, or null. */
  static Bitmap cached(Context c,String pkg,int px){return cache.get(key(c,pkg,px));}

  /** Returns a masked, lit icon bitmap of the requested pixel size in the current appearance. */
  static Bitmap app(Context c,String pkg,int px){
    String style=style(c),key=key(c,pkg,px);
    Bitmap hit=cache.get(key);if(hit!=null)return hit;
    // Folders you made, and icons you chose for an app, come first.
    if(Folders.is(pkg)){Bitmap f=folderIcon(c,pkg,px);cache.put(key,f);return f;}
    Bitmap own=Folders.customIcon(c,pkg);
    if(own!=null){Bitmap o=render(new BitmapDrawable(c.getResources(),own),px,true);own.recycle();cache.put(key,o);return o;}
    Drawable packed=IconPacks.icon(c,pkg);
    if(packed!=null){Bitmap out=Bitmap.createBitmap(px,px,Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(out);packed.setBounds(0,0,px,px);packed.draw(canvas);cache.put(key,out);return out;}
    String custom=custom(pkg);Drawable source=null;
    if(custom==null)try{source=c.getPackageManager().getApplicationIcon(pkg);}catch(PackageManager.NameNotFoundException e){custom="Apps";}
    Bitmap out;
    if(GLASS.equals(style)){
      // Glint Glass draws its own symbols for Music and Maps too.
      String drawn=custom!=null?custom:"com.apple.android.music".equals(pkg)?"Music":"com.google.android.apps.maps".equals(pkg)?"Maps":null;
      out=NovaIcons.render(c,pkg,drawn,drawn==null?source:null,px);
    }else if(custom!=null){
      if(TINTED.equals(style))out=tinted(StudioIcons.art(c,custom,StudioIcons.MONO),px);
      else out=render(StudioIcons.make(c,custom,DARK.equals(style)?StudioIcons.DARK:StudioIcons.LIGHT),px,true);
    }else if(DARK.equals(style))out=opposite(source,px);
    else if(TINTED.equals(style))out=tinted(source,px);
    else out=render(source,px,false);
    cache.put(key,out);
    if(live(pkg)){ // drop last minute's face
      String slot=pkg+"@"+px+"|"+style,old;synchronized(liveKeys){old=liveKeys.put(slot,key);}
      if(old!=null&&!old.equals(key))cache.remove(old);
    }
    return out;
  }

  static Bitmap render(Drawable d,int px,boolean fullBleed){
    Bitmap out=Bitmap.createBitmap(px,px,Bitmap.Config.ARGB_8888);
    Canvas c=new Canvas(out);
    Path mask=icon(px);
    c.save();c.clipPath(mask);
    paint(c,d,px,fullBleed);
    finish(c,px,mask);
    return out;
  }

  /** Draws an icon's artwork, unmasked, across px×px. */
  static void paint(Canvas c,Drawable d,int px,boolean fullBleed){
    if(d instanceof AdaptiveIconDrawable){
      AdaptiveIconDrawable a=(AdaptiveIconDrawable)d;
      int pad=Math.round(px*0.25f);
      Drawable bg=a.getBackground(),fg=a.getForeground();
      if(bg!=null){bg.setBounds(-pad,-pad,px+pad,px+pad);bg.draw(c);}else c.drawColor(Color.WHITE);
      if(fg!=null){
        float k=opticalScale(fg,px,pad);
        c.save();c.scale(k,k,px/2f,px/2f);fg.setBounds(-pad,-pad,px+pad,px+pad);fg.draw(c);c.restore();
      }
    }else if(fullBleed){
      Bitmap b=d instanceof BitmapDrawable?((BitmapDrawable)d).getBitmap():null;
      if(b!=null&&b.getWidth()>=px*2){Bitmap small=StudioIcons.shrink(b,px);c.drawBitmap(small,0,0,new Paint(Paint.FILTER_BITMAP_FLAG));small.recycle();}
      else{d.setBounds(0,0,px,px);d.draw(c);}
    }else{
      // Legacy icon: check whether it already fills its square; otherwise seat it on a light plate.
      Bitmap probe=Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888);
      Canvas pc=new Canvas(probe);d.setBounds(0,0,64,64);d.draw(pc);
      boolean opaqueCorners=Color.alpha(probe.getPixel(4,4))>230&&Color.alpha(probe.getPixel(59,59))>230&&Color.alpha(probe.getPixel(59,4))>230;
      probe.recycle();
      if(opaqueCorners){d.setBounds(0,0,px,px);d.draw(c);}
      else{c.drawColor(0xFFF7F7FA);int inset=Math.round(px*0.12f);d.setBounds(inset,inset,px-inset,px-inset);d.draw(c);}
    }
  }

  /**
   * Optical sizing, as Apple's icon grid does by eye: a foreground mark that crowds its plate (LocalSend's ring) is
   * brought in to the common size, and a tiny one is brought up a little. Full-bleed artwork is left alone.
   */
  static float opticalScale(Drawable fg,int px,int pad){
    int n=96;Bitmap b=Bitmap.createBitmap(n,n,Bitmap.Config.ARGB_8888);Canvas pc=new Canvas(b);
    float s=n/(float)px;pc.scale(s,s);fg.setBounds(-pad,-pad,px+pad,px+pad);fg.draw(pc);
    int[] pix=new int[n*n];b.getPixels(pix,0,n,0,0,n,n);b.recycle();
    int minX=n,minY=n,maxX=-1,maxY=-1;double cover=0;
    for(int y=0;y<n;y++)for(int x=0;x<n;x++){int a=pix[y*n+x]>>>24;if(a>40){if(x<minX)minX=x;if(x>maxX)maxX=x;if(y<minY)minY=y;if(y>maxY)maxY=y;}cover+=a/255.0;}
    if(maxX<0)return 1f;
    cover/=n*n;
    // A foreground that reaches the corners is the artwork itself, not a mark on a plate.
    boolean corners=(pix[3*n+3]>>>24)>120||(pix[3*n+n-4]>>>24)>120||(pix[(n-4)*n+3]>>>24)>120||(pix[(n-4)*n+n-4]>>>24)>120;
    if(corners||cover>0.6)return 1f;
    float span=Math.max(maxX-minX+1,maxY-minY+1)/(float)n;
    if(span>0.74f)return 0.70f/span;
    if(span<0.40f)return 0.46f/span;
    return 1f;
  }

  /**
   * Lights a clipped icon like iOS 26's glass-edged icons: a soft light from above, a lit rim that is brightest where
   * the light strikes (top left) and catches again faintly bottom right, and a whisper of shade along the bottom.
   */
  /** Auto: Light while the sun is up (and through dawn and dusk), Dark from the end of dusk to first light. */
  /**
   * Like iPhone's Automatic: dark whenever the phone is in dark mode. With the phone in light mode, dark from sunset
   * to sunrise (the sun's upper edge, not the first glow of dawn).
   */
  static String autoStyle(Context c){
    int night=c.getApplicationContext().getResources().getConfiguration().uiMode&android.content.res.Configuration.UI_MODE_NIGHT_MASK;
    if(night==android.content.res.Configuration.UI_MODE_NIGHT_YES)return DARK;
    SunLight.Light l=SunLight.at(System.currentTimeMillis(),java.util.TimeZone.getDefault());
    return l.elevation>-0.833f?LIGHT:DARK;
  }

  /**
   * Dark, as the true opposite of Light, the way iPhone's dark icons work: the plate goes dark and the mark stays.
   * A light plate becomes the night tile and its mark keeps its colours (a black mark turns white); a coloured plate
   * becomes the night tile and a white mark takes the brand colour. Artwork that is a picture rather than a mark on a
   * plate (a photo, an illustration) keeps itself, a little dimmed so it sits with the rest.
   */
  static Bitmap opposite(Drawable d,int px){
    // Read the artwork itself (without Glint's light and rim, which would read as part of the mark).
    Bitmap light=Bitmap.createBitmap(px,px,Bitmap.Config.ARGB_8888);{Canvas lc=new Canvas(light);lc.clipPath(icon(px));paint(lc,d,px,false);}
    int[] pix=new int[px*px];light.getPixels(pix,0,px,0,0,px,px);
    // The plate's colour: a ring just inside the edge.
    int n=0;double r=0,g=0,b=0;double[] lum=new double[64];
    for(int i=0;i<64;i++){double a=i*Math.PI*2/64;int x=(int)(px/2f+Math.cos(a)*px*0.45f),y=(int)(px/2f+Math.sin(a)*px*0.45f);int p=pix[Math.max(0,Math.min(px-1,y))*px+Math.max(0,Math.min(px-1,x))];r+=(p>>16)&255;g+=(p>>8)&255;b+=p&255;lum[i]=lum(p);n++;}
    int plate=Color.rgb((int)(r/n),(int)(g/n),(int)(b/n));
    double mean=0;for(double v:lum)mean+=v;mean/=64;double var=0;for(double v:lum)var+=(v-mean)*(v-mean);var/=64;
    float pl=lum(plate),ps=saturation(Color.red(plate),Color.green(plate),Color.blue(plate));
    boolean picture=var>0.012;   // a busy edge: it's an image, not a plate
    if(picture||pl<0.22f){
      light.recycle();light=render(d,px,false);
      Bitmap out=Bitmap.createBitmap(px,px,Bitmap.Config.ARGB_8888);Canvas c=new Canvas(out);
      Paint dim=new Paint(Paint.FILTER_BITMAP_FLAG);dim.setColorFilter(new ColorMatrixColorFilter(new ColorMatrix(new float[]{0.86f,0,0,0,0, 0,0.86f,0,0,0, 0,0,0.86f,0,0, 0,0,0,1,0})));
      c.drawBitmap(light,0,0,dim);light.recycle();return out;
    }
    boolean lightPlate=pl>0.72f&&ps<0.25f;
    int brand=lift(plate);
    int pr=Color.red(plate),pg=Color.green(plate),pb=Color.blue(plate);
    Bitmap mark=Bitmap.createBitmap(px,px,Bitmap.Config.ARGB_8888);int[] m=new int[px*px];
    for(int i=0;i<pix.length;i++){
      int p=pix[i];int al=p>>>24;if(al==0)continue;
      int cr=(p>>16)&255,cg=(p>>8)&255,cb=p&255;
      double dist=Math.sqrt((cr-pr)*(cr-pr)+(cg-pg)*(cg-pg)+(cb-pb)*(cb-pb))/441.0;
      float a=(float)Math.max(0,Math.min(1,(dist-0.06)/0.22));if(a<=0)continue;
      int col;
      if(lightPlate){float l=lum(p),sa=saturation(cr,cg,cb);col=l<0.38f&&sa<0.28f?0xFFF2F2F7:lift(p|0xFF000000);}
      else{float l=lum(p),sa=saturation(cr,cg,cb);col=l>0.78f&&sa<0.22f?brand:lift(p|0xFF000000);}
      m[i]=(Math.round(a*al)<<24)|(col&0xFFFFFF);
    }
    mark.setPixels(m,0,px,0,0,px,px);light.recycle();
    Bitmap out=Bitmap.createBitmap(px,px,Bitmap.Config.ARGB_8888);Canvas c=new Canvas(out);Path mask=icon(px);
    c.save();c.clipPath(mask);
    Paint bg=new Paint(Paint.DITHER_FLAG);bg.setShader(new LinearGradient(0,0,0,px,StudioIcons.NIGHT_TOP,StudioIcons.NIGHT_BOTTOM,Shader.TileMode.CLAMP));c.drawRect(0,0,px,px,bg);
    // A faint glow of the brand colour behind the mark, so a dark icon still says whose it is at a glance.
    if(!lightPlate&&ps>0.25f){Paint glow=new Paint(Paint.ANTI_ALIAS_FLAG);glow.setShader(new RadialGradient(px*0.5f,px*0.42f,px*0.62f,new int[]{(brand&0xFFFFFF)|0x2E000000,brand&0xFFFFFF},null,Shader.TileMode.CLAMP));c.drawRect(0,0,px,px,glow);}
    c.drawBitmap(mark,0,0,null);mark.recycle();
    finish(c,px,mask);
    return out;
  }

  /** A folder: iPhone's frosted plate with up to nine of its apps in a 3×3. */
  static Bitmap folderIcon(Context c,String pkg,int px){
    Folders.Folder f=Folders.get(c,pkg);String[] inside=new String[f==null?0:Math.min(9,f.apps.size())];
    for(int i=0;i<inside.length;i++)inside[i]=f.apps.get(i).pkg;
    return folder(c,inside,px,true);
  }
  /**
   * A folder's apps in a 3×3. {@code plate}: on the baked frosted plate, for copies that can't be live glass (a
   * dragged sprite, a pile). Home and the dock draw the apps alone and put live glass behind them ({@link #glassFolder}),
   * so a folder is the same clear glass as the widgets and the dock.
   */
  static Bitmap folder(Context c,String[] inside,int px,boolean plate){
    Bitmap b=Bitmap.createBitmap(px,px,Bitmap.Config.ARGB_8888);Canvas cv=new Canvas(b);Path mask=icon(px);
    if(plate){Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);p.setShader(new LinearGradient(0,0,0,px,0x66A8A8B4,0x4A6E6E7A,Shader.TileMode.CLAMP));cv.drawPath(mask,p);}
    float cell=px*0.24f,gap=px*0.055f,start=(px-(cell*3+gap*2))/2f;
    for(int i=0;i<Math.min(9,inside.length);i++){Bitmap mini=app(c,inside[i],Math.round(cell));cv.drawBitmap(mini,start+(i%3)*(cell+gap),start+(i/3)*(cell+gap),null);}
    if(plate){
      Paint edge=new Paint(Paint.ANTI_ALIAS_FLAG);edge.setStyle(Paint.Style.STROKE);edge.setStrokeWidth(Math.max(2f,px/48f));
      edge.setShader(new LinearGradient(0,0,px,px,new int[]{0x99FFFFFF,0x1FFFFFFF,0x0AFFFFFF,0x33FFFFFF},new float[]{0,.3f,.65f,1},Shader.TileMode.CLAMP));
      cv.save();cv.clipPath(mask);cv.drawPath(mask,edge);cv.restore();
    }
    return b;
  }
  /** A folder's apps without the plate, cached, for a tile that carries live glass. */
  static Bitmap folderApps(Context c,String pkg,int px){
    String key="glass|"+key(c,pkg,px);Bitmap hit=cache.get(key);if(hit!=null)return hit;
    Folders.Folder f=Folders.get(c,pkg);String[] inside=new String[f==null?0:Math.min(9,f.apps.size())];
    for(int i=0;i<inside.length;i++)inside[i]=f.apps.get(i).pkg;
    Bitmap b=folder(c,inside,px,false);cache.put(key,b);return b;
  }
  /**
   * Makes an icon view a folder of live glass: the same material as the widgets and the dock (one tint over a photo,
   * see {@link LiquidGlass#overPhoto}), clipped to the icon's shape, with no baked shadow under it (it would show
   * through the clear glass as a dark smudge).
   */
  static void glassFolder(IconView v,int px){
    v.glass=true;v.shadow=false;
    float r=iconRadius(px)/v.getResources().getDisplayMetrics().density;
    LiquidGlass.apply(v,r,LiquidGlass.Style.REGULAR,Glint.CARD_TINT);
    v.setOutlineProvider(new android.view.ViewOutlineProvider(){public void getOutline(android.view.View view,Outline o){o.setPath(icon(view.getWidth()));o.setAlpha(0.5f);}});
    v.setClipToOutline(true);
  }

  /** The shared light and lit rim, for icons drawn elsewhere (Glint Glass). */
  static void lightAndRim(Canvas c,int px,Path mask){c.save();c.clipPath(mask);finish(c,px,mask);}
  private static void finish(Canvas c,int px,Path mask){
    Paint light=new Paint(Paint.ANTI_ALIAS_FLAG);
    light.setShader(new LinearGradient(0,0,0,px,new int[]{0x1CFFFFFF,0x00FFFFFF,0x00000000,0x0E000000},new float[]{0,.42f,.7f,1},Shader.TileMode.CLAMP));
    c.drawRect(0,0,px,px,light);
    // The rim, drawn inside the clip so only its inner half shows: a crisp lit edge with no halo outside the icon.
    Paint rim=new Paint(Paint.ANTI_ALIAS_FLAG);rim.setStyle(Paint.Style.STROKE);rim.setStrokeWidth(Math.max(2f,px/42f));
    rim.setShader(new LinearGradient(0,0,px,px,new int[]{0x8CFFFFFF,0x26FFFFFF,0x08FFFFFF,0x1FFFFFFF,0x3DFFFFFF},new float[]{0,.22f,.5f,.8f,1},Shader.TileMode.CLAMP));
    rim.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SCREEN));
    c.drawPath(mask,rim);
    c.restore();
    // A hairline outside so light icons hold their shape on bright light and dark ones on OLED black.
    Paint edge=new Paint(Paint.ANTI_ALIAS_FLAG);edge.setStyle(Paint.Style.STROKE);edge.setStrokeWidth(Math.max(1f,px/200f));edge.setColor(0x1AFFFFFF);
    c.drawPath(mask,edge);
  }

  // ---- dark ---------------------------------------------------------------------------------------------------
  /**
   * Third-party icons in the dark appearance: an adaptive icon moves onto the dark tile only when its foreground stays
   * legible there (at least 3:1 against the tile for 80% of its ink) and does not already cover the tile; a white
   * glyph on a coloured background takes that colour, as the system apps do. Anything else keeps its own artwork.
   */
  static Bitmap dark(Drawable d,int px){
    if(!(d instanceof AdaptiveIconDrawable))return render(d,px,false);
    AdaptiveIconDrawable a=(AdaptiveIconDrawable)d;Drawable fg=a.getForeground();
    if(fg==null)return render(d,px,false);
    int pad=Math.round(px*0.25f);
    Bitmap f=Bitmap.createBitmap(px,px,Bitmap.Config.ARGB_8888);Canvas fc=new Canvas(f);
    fg.setBounds(-pad,-pad,px+pad,px+pad);fg.draw(fc);
    int[] pix=new int[px*px];f.getPixels(pix,0,px,0,0,px,px);
    double cover=0,ink=0,legible=0,white=0;
    for(int p:pix){
      int al=p>>>24;if(al==0)continue;double w=al/255.0;cover+=w;if(al<128)continue;
      int r=(p>>16)&255,g=(p>>8)&255,b=p&255;double y=relative(r,g,b);
      ink+=w;if(y>=.16)legible+=w;if(y>.6&&saturation(r,g,b)<.14f)white+=w;
    }
    cover/=pix.length;
    int plate=0;float[] at={.16f,.84f}; // ink outside the safe circle, in two or more corners, means the foreground brings its own plate
    for(float fx:at)for(float fy:at)if((pix[Math.round(fy*(px-1))*px+Math.round(fx*(px-1))]>>>24)>200)plate++;
    if(cover>.85||plate>=2||ink==0||legible/ink<.8){f.recycle();return render(d,px,false);}
    if(white/ink>.85){
      int brand=average(a.getBackground());
      if(brand!=0&&saturation(Color.red(brand),Color.green(brand),Color.blue(brand))>.25f){
        brand=lift(brand);Paint t=new Paint();
        t.setShader(new LinearGradient(0,px*.2f,0,px*.85f,StudioIcons.mix(brand,0xffffffff,.18f),brand,Shader.TileMode.CLAMP));
        t.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.MULTIPLY));fc.drawRect(0,0,px,px,t);
      }
    }
    Bitmap out=Bitmap.createBitmap(px,px,Bitmap.Config.ARGB_8888);Canvas c=new Canvas(out);Path mask=icon(px);
    c.save();c.clipPath(mask);
    Paint bg=new Paint(Paint.DITHER_FLAG);bg.setShader(new LinearGradient(0,0,0,px,StudioIcons.NIGHT_TOP,StudioIcons.NIGHT_BOTTOM,Shader.TileMode.CLAMP));c.drawRect(0,0,px,px,bg);
    c.drawBitmap(f,0,0,null);f.recycle();
    finish(c,px,mask);
    return out;
  }

  // ---- tinted -------------------------------------------------------------------------------------------------
  /** Third-party icons tinted: the adaptive monochrome layer when there is one, else a luminance map of the whole icon. */
  static Bitmap tinted(Drawable d,int px){
    Bitmap glyph=null;
    if(android.os.Build.VERSION.SDK_INT>=33&&d instanceof AdaptiveIconDrawable){
      Drawable m=((AdaptiveIconDrawable)d).getMonochrome();
      if(m!=null){
        m=m.mutate();int pad=Math.round(px*0.25f);glyph=Bitmap.createBitmap(px,px,Bitmap.Config.ARGB_8888);
        m.setColorFilter(new PorterDuffColorFilter(Color.WHITE,PorterDuff.Mode.SRC_IN));m.setBounds(-pad,-pad,px+pad,px+pad);m.draw(new Canvas(glyph));
      }
    }
    if(glyph==null)glyph=luminance(d,px);
    Bitmap out=tinted(glyph,px);glyph.recycle();return out;
  }

  /** A white-on-clear glyph (any size; it is scaled to px) set in the accent on a dark glass squircle. Does not recycle glyph. */
  static Bitmap tinted(Bitmap glyph,int px){
    int t=tint|0xff000000;
    Bitmap out=Bitmap.createBitmap(px,px,Bitmap.Config.ARGB_8888);Canvas c=new Canvas(out);Path mask=icon(px);
    c.save();c.clipPath(mask);
    Paint glass=new Paint(Paint.DITHER_FLAG);
    glass.setShader(new LinearGradient(0,0,0,px,StudioIcons.mix(0xff2a2b2f,t,.09f),StudioIcons.mix(0xff0b0c0e,t,.04f),Shader.TileMode.CLAMP));c.drawRect(0,0,px,px,glass);
    glass.setShader(new RadialGradient(px*.5f,-px*.2f,px*.9f,new int[]{0x14ffffff,0x00ffffff},null,Shader.TileMode.CLAMP));c.drawRect(0,0,px,px,glass);
    Bitmap g=Bitmap.createBitmap(px,px,Bitmap.Config.ARGB_8888);Canvas gc=new Canvas(g);
    Bitmap src=glyph.getWidth()>=px*2?StudioIcons.shrink(glyph,px):glyph;
    gc.drawBitmap(src,null,new Rect(0,0,px,px),new Paint(Paint.FILTER_BITMAP_FLAG|Paint.ANTI_ALIAS_FLAG));if(src!=glyph)src.recycle();
    Paint ink=new Paint(Paint.DITHER_FLAG);
    ink.setShader(new LinearGradient(0,px*.18f,0,px*.85f,StudioIcons.mix(t,0xffffffff,.32f),t,Shader.TileMode.CLAMP));
    ink.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));gc.drawRect(0,0,px,px,ink);
    c.drawBitmap(g,0,0,null);g.recycle();
    finish(c,px,mask);
    return out;
  }

  /**
   * A desaturated, luminance-mapped glyph: white with alpha from how far each pixel stands out from the icon's own
   * background, so the background falls away to glass. Light backgrounds are inverted first, so a dark mark on white
   * becomes the bright part.
   */
  static Bitmap luminance(Drawable d,int px){
    Bitmap full=Bitmap.createBitmap(px,px,Bitmap.Config.ARGB_8888);paint(new Canvas(full),d,px,false);
    int[] pix=new int[px*px];full.getPixels(pix,0,px,0,0,px,px);
    double sum=0;int n=0,in=Math.max(1,Math.round(px*.1f));
    for(int i=px/4;i<px*3/4;i++)for(int q:new int[]{in*px+i,(px-1-in)*px+i,i*px+in,i*px+px-1-in}){sum+=lum(pix[q]);n++;}
    float bg=(float)(sum/n);boolean invert=bg>.6f;float lo=(invert?1-bg:bg)*.85f;
    for(int i=0;i<pix.length;i++){
      int p=pix[i],al=p>>>24;if(al==0)continue;
      float l=lum(p);if(invert)l=1-l;
      float v=Math.max(0f,Math.min(1f,(l-lo)/(1f-lo)));v=(float)Math.pow(v,.8);
      pix[i]=Color.argb(Math.round(v*al),255,255,255);
    }
    full.setPixels(pix,0,px,0,0,px,px);return full;
  }

  private static float lum(int p){return (.2126f*((p>>16)&255)+.7152f*((p>>8)&255)+.0722f*(p&255))/255f;}
  private static double lin(int v){double s=v/255.0;return s<=.04045?s/12.92:Math.pow((s+.055)/1.055,2.4);}
  private static double relative(int r,int g,int b){return .2126*lin(r)+.7152*lin(g)+.0722*lin(b);}
  private static float saturation(int r,int g,int b){int mx=Math.max(r,Math.max(g,b)),mn=Math.min(r,Math.min(g,b));return mx==0?0:(mx-mn)/(float)mx;}
  /** Average colour of a drawable (an adaptive background), or 0. */
  private static int average(Drawable d){
    if(d==null)return 0;
    Bitmap b=Bitmap.createBitmap(24,24,Bitmap.Config.ARGB_8888);d.setBounds(0,0,24,24);d.draw(new Canvas(b));
    int[] px=new int[576];b.getPixels(px,0,24,0,0,24,24);b.recycle();
    long r=0,g=0,bl=0,n=0;for(int p:px){if((p>>>24)<128)continue;r+=(p>>16)&255;g+=(p>>8)&255;bl+=p&255;n++;}
    return n==0?0:Color.rgb((int)(r/n),(int)(g/n),(int)(bl/n));
  }
  /** Lightens a brand colour until it reads on the dark tile. */
  private static int lift(int c){float l=StudioIcons.luma(c);return l>=.55f?c:StudioIcons.mix(c,0xffffffff,(.55f-l)/(1f-l));}

  /** Glint-drawn artwork for system shortcuts and built-in tools. */
  static String custom(String pkg){
    // The public build shows every installed app's own icon; only Glint's own items are drawn here.
    if(!Edition.PERSONAL&&!pkg.startsWith("@"))return null;
    switch(pkg){
      case "@photos": case "com.sec.android.gallery3d": return "Photos";
      case "com.sec.android.app.camera": return "Camera";
      case "com.openbubbles.messaging": return "Messages";
      case "com.samsung.android.dialer": return "Phone";
      case "@icloud": case "com.google.android.gm": return "Mail";
      case "@code": return "Code";
      case "@news": return "News";
      case "@assistant": return "Assistant";
      case "com.sec.android.app.myfiles": return "Files";
      case "@notes": case "com.samsung.android.app.notes": return "Notes";
      case "@calendar": case "com.samsung.android.calendar": return "Calendar";
      case "@safari": return "Glint Browser";
      case "com.android.chrome": return "Browser";
      case "@clock": case "com.sec.android.app.clockpackage": case "com.google.android.deskclock": return "Clock";
      case "@calculator": case "com.google.android.calculator": case "com.sec.android.app.popupcalculator": return "Calculator";
      case "@weather": case "com.sec.android.daemonapp": case "org.breezyweather": case "mobi.lockdown.weather": return "Weather";
      case "com.sec.android.app.voicenote": return "Voice Recorder";
      case "@reminders": case "com.samsung.android.app.reminder": return "Reminders";
      case "com.samsung.android.app.contacts": return "Contacts";
      case "com.android.settings": return "Settings";
      default: return pkg.startsWith("@tool:")?pkg.substring(6):null;
    }
  }
}
