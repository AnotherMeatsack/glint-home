package dev.glint.launcher;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;
import java.text.SimpleDateFormat;
import java.util.*;

/**
 * Glint Glass: an original icon set. Every icon is a deep, jewel-toned glass plate lit from the upper left, with its
 * symbol cast in frosted glass floating above it: a luminous body, a lit upper edge, a shaded lower edge and a soft
 * shadow on the plate. Glint's own apps get symbols drawn here from scratch; every other app keeps its own mark
 * (its themed monochrome layer, or a luminance map of its icon) and its brand colour, set in the same material, so a
 * whole phone of icons reads as one family.
 */
final class NovaIcons {
  private NovaIcons(){}

  static final int GRAPHITE=0;

  /** Brand plates for Glint's own symbols. */
  static int colour(String key){
    switch(key){
      case "phone":return 0xFF19C26B;case "messages":return 0xFF14B4C8;case "browser":return 0xFF3D63FF;case "camera":return 0xFF505665;
      case "photos":return 0xFFB04CF2;case "mail":return 0xFF2F8BFF;case "music":return 0xFFFF3B63;case "maps":return 0xFF26B891;
      case "notes":return 0xFFFFA91F;case "calendar":return 0xFFFF5547;case "files":return 0xFF3D78FF;case "settings":return GRAPHITE;
      case "clock":return 0xFF2E2F3D;case "weather":return 0xFF2F9BFF;case "calculator":return 0xFFFF8A1A;case "contacts":return 0xFF71809A;
      case "voice":return 0xFFE5304E;case "reminders":return 0xFF5E5CE6;case "news":return 0xFFFF3D4F;case "assistant":return 0xFF8A5CFF;
      case "code":return 0xFF1FB8CC;default:return 0;
    }
  }
  static String key(String custom){
    String k=custom.toLowerCase(Locale.US);
    if(k.startsWith("voice"))return "voice";if(k.equals("browser")||k.equals("chrome"))return "browser";
    return k;
  }

  /** The icon for one app at px, in the Glass style. */
  static Bitmap render(Context c,String pkg,String custom,Drawable source,int px){
    // One bad icon must never take Home down: anything that goes wrong falls back to the app's initial in glass.
    try{return renderGlass(c,pkg,custom,source,px);}
    catch(RuntimeException bad){
      android.util.Log.w("GlintIcons","Glass icon fell back to its initial: "+pkg,bad);
      Bitmap mask=letter(c,custom!=null?custom:label(c,pkg),px),fitted=fit(mask,px);mask.recycle();
      Bitmap out=compose(fitted,0,px);fitted.recycle();return out;
    }
  }
  private static Bitmap renderGlass(Context c,String pkg,String custom,Drawable source,int px){
    Bitmap mask=null;int brand=0;
    if(custom!=null){
      String k=key(custom);
      mask=symbol(c,k,px);
      // StudioIcons.art is a shared cache ("callers must not recycle"): work on a copy, which this method owns.
      if(mask==null){try{Bitmap shared=StudioIcons.art(c,custom,StudioIcons.MONO);if(shared!=null&&!shared.isRecycled())mask=shared.copy(Bitmap.Config.ARGB_8888,false);}catch(Exception ignored){}}
      brand=colour(k);
      if(brand==0)brand=customBrand(c,custom);
    }else if(source!=null){
      mask=themed(source,px);
      if(mask==null)mask=Squircle.luminance(source,px);
      brand=brandOf(source);
    }
    if(mask!=null&&!usable(mask)){mask.recycle();mask=null;}
    if(mask==null)mask=letter(c,custom!=null?custom:label(c,pkg),px);
    Bitmap fitted=fit(mask,px);mask.recycle();
    Bitmap out=compose(fitted,brand,px);fitted.recycle();
    return out;
  }

  static String label(Context c,String pkg){try{return c.getPackageManager().getApplicationLabel(c.getPackageManager().getApplicationInfo(pkg,0)).toString();}catch(Exception e){return pkg;}}

  // ------------------------------------------------------------------------------------------------------------------
  // Material
  // ------------------------------------------------------------------------------------------------------------------

  static Bitmap compose(Bitmap glyph,int brand,int px){
    float[] hsv=new float[3];boolean graphite=brand==GRAPHITE;
    if(!graphite){Color.colorToHSV(brand,hsv);graphite=hsv[1]<0.16f;}
    int top,bottom,bloom,tint,shade;
    if(graphite){top=0xFF5D616C;bottom=0xFF1B1C21;bloom=0x66B8C0D0;tint=0xFFE9ECF2;shade=0xFF0C0D10;}
    else{
      float h=hsv[0],s=Math.max(0.5f,Math.min(0.95f,hsv[1]));
      top=Color.HSVToColor(new float[]{h,s*0.86f,0.70f});
      bottom=Color.HSVToColor(new float[]{(h+8)%360,Math.min(1,s*1.06f),0.25f});
      bloom=(Color.HSVToColor(new float[]{(h+352)%360,s*0.45f,1f})&0xFFFFFF)|0x80000000;
      tint=Color.HSVToColor(new float[]{h,0.16f,1f});
      shade=Color.HSVToColor(new float[]{h,Math.min(1,s*1.1f),0.10f});
    }
    Bitmap out=Bitmap.createBitmap(px,px,Bitmap.Config.ARGB_8888);Canvas c=new Canvas(out);
    Path mask=Squircle.icon(px);
    c.save();c.clipPath(mask);
    // The plate: a deep gradient, a bloom of light from the upper left, and a faint caustic low on the right.
    Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.DITHER_FLAG);
    p.setShader(new LinearGradient(0,0,px*0.35f,px,top,bottom,Shader.TileMode.CLAMP));c.drawRect(0,0,px,px,p);
    p.setShader(new RadialGradient(px*0.22f,px*0.10f,px*0.85f,new int[]{bloom,bloom&0x00FFFFFF},null,Shader.TileMode.CLAMP));c.drawRect(0,0,px,px,p);
    p.setShader(new RadialGradient(px*0.80f,px*1.05f,px*0.55f,new int[]{(bloom&0xFFFFFF)|0x30000000,bloom&0x00FFFFFF},null,Shader.TileMode.CLAMP));c.drawRect(0,0,px,px,p);
    p.setShader(null);
    // The symbol's shadow on the plate.
    Paint blur=new Paint(Paint.ANTI_ALIAS_FLAG);blur.setMaskFilter(new BlurMaskFilter(Math.max(1,px*0.035f),BlurMaskFilter.Blur.NORMAL));
    int[] off=new int[2];Bitmap sh=glyph.extractAlpha(blur,off);
    Paint sp=new Paint(Paint.ANTI_ALIAS_FLAG);sp.setColor(shade);sp.setAlpha(150);
    c.drawBitmap(sh,off[0],off[1]+px*0.028f,sp);sh.recycle();
    // The symbol in frosted glass: a luminous body, a lit upper edge, a shaded lower edge.
    Bitmap body=Bitmap.createBitmap(px,px,Bitmap.Config.ARGB_8888);Canvas bc=new Canvas(body);
    bc.drawBitmap(glyph,0,0,null);
    Paint fillP=new Paint();fillP.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));
    fillP.setShader(new LinearGradient(0,px*0.2f,0,px*0.85f,0xFFFFFFFF,tint,Shader.TileMode.CLAMP));bc.drawRect(0,0,px,px,fillP);
    float e=Math.max(1f,px*0.014f);
    Bitmap lit=edge(glyph,0,e,px),low=edge(glyph,0,-e,px);
    Paint lp=new Paint(Paint.FILTER_BITMAP_FLAG);lp.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP));
    lp.setColorFilter(new PorterDuffColorFilter(0xFFFFFFFF,PorterDuff.Mode.SRC_IN));lp.setAlpha(230);bc.drawBitmap(lit,0,0,lp);
    lp.setColorFilter(new PorterDuffColorFilter(shade,PorterDuff.Mode.SRC_IN));lp.setAlpha(80);bc.drawBitmap(low,0,0,lp);
    lit.recycle();low.recycle();
    Paint gp=new Paint(Paint.FILTER_BITMAP_FLAG);gp.setAlpha(246);c.drawBitmap(body,0,-px*0.004f,gp);body.recycle();
    c.restore();
    Squircle.lightAndRim(c,px,mask);
    return out;
  }

  /** The part of a glyph uncovered when it is shifted by (dx, dy): its upper edge for dy > 0, its lower edge for dy < 0. */
  static Bitmap edge(Bitmap g,float dx,float dy,int px){
    Bitmap b=Bitmap.createBitmap(px,px,Bitmap.Config.ARGB_8888);Canvas c=new Canvas(b);c.drawBitmap(g,0,0,null);
    Paint out=new Paint(Paint.FILTER_BITMAP_FLAG);out.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));c.drawBitmap(g,dx,dy,out);
    return b;
  }

  /** Centres a symbol optically and sizes it to the family's common size. */
  static Bitmap fit(Bitmap g,int px){
    int w=g.getWidth(),h=g.getHeight();int[] pix=new int[w*h];g.getPixels(pix,0,w,0,0,w,h);
    int minX=w,minY=h,maxX=-1,maxY=-1;
    for(int y=0;y<h;y++)for(int x=0;x<w;x++)if((pix[y*w+x]>>>24)>24){if(x<minX)minX=x;if(x>maxX)maxX=x;if(y<minY)minY=y;if(y>maxY)maxY=y;}
    Bitmap out=Bitmap.createBitmap(px,px,Bitmap.Config.ARGB_8888);if(maxX<0)return out;
    float bw=maxX-minX+1,bh=maxY-minY+1,target=px*0.56f;
    // Wide marks are kept a touch smaller so they don't crowd the edges; tall ones may stand a little taller.
    float k=target/Math.max(bw,bh*0.96f);
    Canvas c=new Canvas(out);c.translate(px/2f,px/2f-px*0.01f);c.scale(k,k);c.translate(-(minX+bw/2f),-(minY+bh/2f));
    c.drawBitmap(g,0,0,new Paint(Paint.FILTER_BITMAP_FLAG|Paint.ANTI_ALIAS_FLAG));
    return out;
  }
  /**
   * A symbol worth setting in glass: some of it is solid (not a faint wash), and it isn't a photo or a full plate in
   * disguise (a large box that is mostly filled), which reads as mud once frosted. Otherwise the initial is used.
   */
  static boolean usable(Bitmap g){
    int w=g.getWidth(),h=g.getHeight(),step=Math.max(1,w/64);int minX=w,minY=h,maxX=-1,maxY=-1,max=0;double sum=0;int n=0,solid=0;
    for(int y=0;y<h;y+=step)for(int x=0;x<w;x+=step){int a=g.getPixel(x,y)>>>24;n++;sum+=a/255.0;if(a>max)max=a;if(a>140)solid++;if(a>40){if(x<minX)minX=x;if(x>maxX)maxX=x;if(y<minY)minY=y;if(y>maxY)maxY=y;}}
    if(maxX<0||max<150||solid<n*0.01)return false;
    float cover=(float)(sum/n);if(cover>0.55f||cover<0.015f)return false;
    float box=(maxX-minX+step)*(float)(maxY-minY+step)/(w*(float)h);
    float inBox=(float)(sum/n)/Math.max(0.01f,box);
    // A plate or a photo: a large box that's mostly filled, but with no crisp solid core.
    if(box>0.42f&&inBox>0.62f&&solid<n*box*0.55f)return false;
    return true;
  }
  static float coverage(Bitmap g){
    int w=g.getWidth(),h=g.getHeight(),step=Math.max(1,w/48);double s=0;int n=0;
    for(int y=0;y<h;y+=step)for(int x=0;x<w;x+=step){s+=(g.getPixel(x,y)>>>24)/255.0;n++;}
    return (float)(s/Math.max(1,n));
  }

  /** The app's themed (monochrome) layer as a white mask, if it ships one. */
  static Bitmap themed(Drawable d,int px){
    if(android.os.Build.VERSION.SDK_INT<33||!(d instanceof AdaptiveIconDrawable))return null;
    Drawable m=((AdaptiveIconDrawable)d).getMonochrome();if(m==null)return null;
    m=m.mutate();int pad=Math.round(px*0.25f);
    Bitmap b=Bitmap.createBitmap(px,px,Bitmap.Config.ARGB_8888);
    m.setColorFilter(new PorterDuffColorFilter(Color.WHITE,PorterDuff.Mode.SRC_IN));m.setBounds(-pad,-pad,px+pad,px+pad);m.draw(new Canvas(b));
    return b;
  }

  /** The brand colour: the adaptive background if it's coloured, else the strongest saturated hue in the icon. */
  static int brandOf(Drawable d){
    if(d instanceof AdaptiveIconDrawable){int bg=average(((AdaptiveIconDrawable)d).getBackground());if(sat(bg)>0.3f)return bg;}
    Bitmap b=Bitmap.createBitmap(48,48,Bitmap.Config.ARGB_8888);Canvas c=new Canvas(b);
    if(d instanceof AdaptiveIconDrawable){int pad=12;Drawable bg=((AdaptiveIconDrawable)d).getBackground(),fg=((AdaptiveIconDrawable)d).getForeground();if(bg!=null){bg.setBounds(-pad,-pad,48+pad,48+pad);bg.draw(c);}if(fg!=null){fg.setBounds(-pad,-pad,48+pad,48+pad);fg.draw(c);}}
    else{d.setBounds(0,0,48,48);d.draw(c);}
    int[] px=new int[48*48];b.getPixels(px,0,48,0,0,48,48);b.recycle();
    float[] weight=new float[24];float[][] acc=new float[24][3];float[] hsv=new float[3];
    for(int p:px){if((p>>>24)<200)continue;Color.colorToHSV(p,hsv);if(hsv[1]<0.32f||hsv[2]<0.28f)continue;int bin=Math.min(23,(int)(hsv[0]/15));float w=hsv[1]*hsv[2];weight[bin]+=w;acc[bin][0]+=Color.red(p)*w;acc[bin][1]+=Color.green(p)*w;acc[bin][2]+=Color.blue(p)*w;}
    int best=-1;for(int i=0;i<24;i++)if(best<0||weight[i]>weight[best])best=i;
    if(best<0||weight[best]<4)return GRAPHITE;
    float w=weight[best];return Color.rgb(Math.round(acc[best][0]/w),Math.round(acc[best][1]/w),Math.round(acc[best][2]/w));
  }
  static int customBrand(Context c,String custom){
    try{Bitmap b=StudioIcons.art(c,custom,StudioIcons.LIGHT);if(b!=null){int col=brandOf(new BitmapDrawable(c.getResources(),b));return col;}}catch(Exception ignored){}
    return GRAPHITE;
  }
  static int average(Drawable d){
    if(d==null)return 0;Bitmap b=Bitmap.createBitmap(16,16,Bitmap.Config.ARGB_8888);d.setBounds(0,0,16,16);d.draw(new Canvas(b));
    long r=0,g=0,bl=0,n=0;for(int y=0;y<16;y++)for(int x=0;x<16;x++){int p=b.getPixel(x,y);if((p>>>24)<128)continue;r+=Color.red(p);g+=Color.green(p);bl+=Color.blue(p);n++;}
    b.recycle();return n==0?0:Color.rgb((int)(r/n),(int)(g/n),(int)(bl/n));
  }
  static float sat(int c){if(c==0)return 0;float[] h=new float[3];Color.colorToHSV(c,h);return h[1]*Math.min(1,h[2]*1.4f);}

  /** Last resort: the app's initial, set in Glint's typeface. */
  static Bitmap letter(Context c,String name,int px){
    Bitmap b=Bitmap.createBitmap(px,px,Bitmap.Config.ARGB_8888);Canvas cv=new Canvas(b);
    String l=name==null||name.isEmpty()?"•":name.trim().substring(0,1).toUpperCase(Locale.US);
    Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);p.setColor(Color.WHITE);p.setTypeface(Glint.inter(c));p.setFontVariationSettings("'wght' 720");p.setTextSize(px*0.6f);p.setTextAlign(Paint.Align.CENTER);
    Paint.FontMetrics fm=p.getFontMetrics();cv.drawText(l,px/2f,px/2f-(fm.ascent+fm.descent)/2f,p);
    return b;
  }

  // ------------------------------------------------------------------------------------------------------------------
  // Symbols, drawn for Glint (white on clear, in a 100-unit square)
  // ------------------------------------------------------------------------------------------------------------------

  static Bitmap symbol(Context ctx,String key,int px){
    Bitmap b=Bitmap.createBitmap(px,px,Bitmap.Config.ARGB_8888);Canvas c=new Canvas(b);c.scale(px/100f,px/100f);
    Paint f=new Paint(Paint.ANTI_ALIAS_FLAG);f.setColor(Color.WHITE);
    Paint s=new Paint(Paint.ANTI_ALIAS_FLAG);s.setColor(Color.WHITE);s.setStyle(Paint.Style.STROKE);s.setStrokeCap(Paint.Cap.ROUND);s.setStrokeJoin(Paint.Join.ROUND);
    Paint cut=new Paint(Paint.ANTI_ALIAS_FLAG);cut.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));cut.setStyle(Paint.Style.STROKE);cut.setStrokeCap(Paint.Cap.ROUND);cut.setStrokeJoin(Paint.Join.ROUND);
    Paint hole=new Paint(Paint.ANTI_ALIAS_FLAG);hole.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
    Path p=new Path();
    switch(key){
      case "phone":{ // a handset, cups joined by a curved spine, tilted to the ear
        c.save();c.rotate(-38,50,50);
        c.drawRoundRect(32,14,60,34,10,10,f);c.drawRoundRect(32,66,60,86,10,10,f);
        s.setStrokeWidth(13);p.moveTo(42,27);p.quadTo(24,50,42,73);c.drawPath(p,s);
        c.restore();break;}
      case "messages":{ // two speech bubbles, one answering the other
        c.drawOval(14,18,72,62,f);p.moveTo(22,52);p.lineTo(16,72);p.lineTo(36,58);p.close();c.drawPath(p,f);
        cut.setStrokeWidth(8);c.drawOval(44,44,88,80,cut);
        c.drawOval(44,44,88,80,f);Path t=new Path();t.moveTo(80,72);t.lineTo(88,86);t.lineTo(70,77);t.close();c.drawPath(t,f);
        break;}
      case "browser":{ // a planet with an orbit and a moon
        s.setStrokeWidth(7);c.drawCircle(50,50,24,s);
        c.save();c.rotate(-24,50,50);s.setStrokeWidth(5.5f);c.drawOval(8,38,92,62,s);c.restore();
        c.drawCircle(50,50,11,f);float a=(float)Math.toRadians(-24);c.drawCircle(50+42*(float)Math.cos(a)*0.98f,50+42*(float)Math.sin(a)*0.98f-1,6.5f,f);
        break;}
      case "camera":{ // an iris: six blades closing on a hexagonal aperture
        c.drawCircle(50,50,33,f);
        cut.setStrokeWidth(3.6f);
        for(int i=0;i<6;i++){double a=Math.toRadians(i*60+15);float x0=50+12*(float)Math.cos(a),y0=50+12*(float)Math.sin(a);double t=a+Math.toRadians(62);c.drawLine(x0,y0,x0+40*(float)Math.cos(t),y0+40*(float)Math.sin(t),cut);}
        Path hx=new Path();for(int i=0;i<6;i++){double a=Math.toRadians(i*60+15);float x=50+12*(float)Math.cos(a),y=50+12*(float)Math.sin(a);if(i==0)hx.moveTo(x,y);else hx.lineTo(x,y);}hx.close();c.drawPath(hx,hole);
        break;}
      case "photos":{ // three overlapping discs of light: where they cross, brighter
        f.setAlpha(150);c.drawCircle(50,34,21,f);c.drawCircle(35,60,21,f);c.drawCircle(65,60,21,f);f.setAlpha(255);
        break;}
      case "mail":{ // an envelope whose flap folds into a paper plane's crease
        c.drawRoundRect(14,26,86,74,10,10,f);
        cut.setStrokeWidth(5.5f);p.moveTo(19,31);p.lineTo(50,55);p.lineTo(81,31);c.drawPath(p,cut);
        cut.setStrokeWidth(4);c.drawLine(50,55,50,74,cut);
        break;}
      case "music":{ // a bead of sound with waves leaving it on both sides
        c.drawCircle(50,50,11,f);s.setStrokeWidth(7);
        c.drawArc(26,26,74,74,-50,100,false,s);c.drawArc(26,26,74,74,130,100,false,s);
        s.setStrokeWidth(6);c.drawArc(12,12,88,88,-40,80,false,s);c.drawArc(12,12,88,88,140,80,false,s);
        break;}
      case "maps":{ // a pin standing over a folded map
        p.moveTo(50,86);p.cubicTo(40,72,26,60,26,42);p.cubicTo(26,28,37,17,50,17);p.cubicTo(63,17,74,28,74,42);p.cubicTo(74,60,60,72,50,86);p.close();c.drawPath(p,f);
        c.drawCircle(50,42,9,hole);
        break;}
      case "notes":{ // a page with three ruled lines and a dog-eared corner
        p.moveTo(26,14);p.lineTo(62,14);p.lineTo(76,28);p.lineTo(76,86);p.lineTo(26,86);p.close();c.drawPath(p,f);
        Path ear=new Path();ear.moveTo(62,14);ear.lineTo(62,28);ear.lineTo(76,28);ear.close();c.drawPath(ear,hole);
        cut.setStrokeWidth(4.5f);c.drawLine(36,44,66,44,cut);c.drawLine(36,57,66,57,cut);c.drawLine(36,70,56,70,cut);
        break;}
      case "calendar":{ // the day, live
        Date now=new Date();
        Paint t=new Paint(Paint.ANTI_ALIAS_FLAG);t.setColor(Color.WHITE);t.setTypeface(Glint.inter(ctx));t.setTextAlign(Paint.Align.CENTER);
        t.setFontVariationSettings("'wght' 700");t.setTextSize(15);t.setLetterSpacing(0.08f);c.drawText(new SimpleDateFormat("EEE",Locale.US).format(now).toUpperCase(Locale.US),50,30,t);
        t.setFontVariationSettings("'wght' 600");t.setLetterSpacing(-0.04f);t.setTextSize(52);c.drawText(new SimpleDateFormat("d",Locale.US).format(now),50,80,t);
        break;}
      case "files":{ // a folder with its front panel lifted
        c.drawRoundRect(14,22,48,38,7,7,f);c.drawRoundRect(14,30,86,78,10,10,f);
        cut.setStrokeWidth(4.5f);c.drawLine(18,44,82,44,cut);
        break;}
      case "settings":{ // a precision dial: a toothed ring around a knob
        c.drawCircle(50,50,34,f);c.drawCircle(50,50,25,hole);c.drawCircle(50,50,15,f);
        cut.setStrokeWidth(3.2f);for(int i=0;i<12;i++){double a=Math.toRadians(i*30);c.drawLine(50+27*(float)Math.cos(a),50+27*(float)Math.sin(a),50+36*(float)Math.cos(a),50+36*(float)Math.sin(a),cut);}
        c.drawCircle(50,39,3.4f,hole);
        break;}
      case "clock":{ // live hands
        Calendar k=Calendar.getInstance();float m=k.get(Calendar.MINUTE),hh=k.get(Calendar.HOUR)+m/60f;
        s.setStrokeWidth(6);c.drawCircle(50,50,34,s);
        s.setStrokeWidth(8);c.save();c.rotate(hh*30,50,50);c.drawLine(50,50,50,31,s);c.restore();
        s.setStrokeWidth(5.5f);c.save();c.rotate(m*6,50,50);c.drawLine(50,50,50,22,s);c.restore();
        c.drawCircle(50,50,6,f);
        break;}
      case "weather":{ // the sun slipping behind a cloud
        c.drawCircle(38,40,16,f);
        Path cl=cloud();cut.setStrokeWidth(8);c.drawPath(cl,cut);c.drawPath(cl,f);
        break;}
      case "calculator":{ // plus, minus, times, equals
        s.setStrokeWidth(7);
        c.drawLine(22,32,42,32,s);c.drawLine(32,22,32,42,s);
        c.drawLine(58,32,78,32,s);
        c.drawLine(24,60,40,76,s);c.drawLine(40,60,24,76,s);
        c.drawLine(58,63,78,63,s);c.drawLine(58,73,78,73,s);
        break;}
      case "contacts":{ // a person
        c.drawCircle(50,36,15,f);c.save();c.clipRect(0,0,100,84);c.drawOval(22,56,78,104,f);c.restore();
        break;}
      case "voice":{ // a waveform
        float[] hs={14,30,50,64,50,30,14};s.setStrokeWidth(7.5f);for(int i=0;i<7;i++){float x=20+i*10;c.drawLine(x,50-hs[i]/2,x,50+hs[i]/2,s);}
        break;}
      case "reminders":{ // three rows, the first done
        for(int i=0;i<3;i++){float y=30+i*20;s.setStrokeWidth(5);if(i==0)c.drawCircle(26,y,7.5f,f);else c.drawCircle(26,y,6.5f,s);s.setStrokeWidth(6.5f);c.drawLine(42,y,78,y,s);}
        cut.setStrokeWidth(3);Path ck=new Path();ck.moveTo(22.5f,30);ck.lineTo(25.5f,33);ck.lineTo(30,27);c.drawPath(ck,cut);
        break;}
      case "news":{ // a folded front page
        c.drawRoundRect(18,20,82,80,9,9,f);
        hole.setStyle(Paint.Style.FILL);c.drawRect(27,29,52,50,hole);
        cut.setStrokeWidth(4.5f);c.drawLine(59,32,73,32,cut);c.drawLine(59,45,73,45,cut);c.drawLine(27,61,73,61,cut);c.drawLine(27,71,63,71,cut);
        break;}
      case "assistant":{ // a spark and its echo
        spark(c,f,46,54,36);spark(c,f,76,22,13);
        break;}
      case "code":{ // < / >
        s.setStrokeWidth(7.5f);p.moveTo(34,30);p.lineTo(16,50);p.lineTo(34,70);c.drawPath(p,s);Path q=new Path();q.moveTo(66,30);q.lineTo(84,50);q.lineTo(66,70);c.drawPath(q,s);
        s.setStrokeWidth(6.5f);c.drawLine(57,24,43,76,s);
        break;}
      default:b.recycle();return null;
    }
    return b;
  }
  static Path cloud(){
    // One outline from four pieces, so the gap cut around it follows the whole cloud.
    Path out=new Path();Path a=new Path();a.addCircle(48,64,15,Path.Direction.CW);Path b=new Path();b.addCircle(64,55,18,Path.Direction.CW);Path cc=new Path();cc.addCircle(79,65,12,Path.Direction.CW);Path d=new Path();d.addRoundRect(new RectF(36,62,90,79),9,9,Path.Direction.CW);
    out.op(a,b,Path.Op.UNION);out.op(cc,Path.Op.UNION);out.op(d,Path.Op.UNION);
    return out;
  }
  static void spark(Canvas c,Paint f,float x,float y,float r){
    Path p=new Path();float k=r*0.18f;
    p.moveTo(x,y-r);p.quadTo(x+k,y-k,x+r,y);p.quadTo(x+k,y+k,x,y+r);p.quadTo(x-k,y+k,x-r,y);p.quadTo(x-k,y-k,x,y-r);p.close();c.drawPath(p,f);
  }
}
