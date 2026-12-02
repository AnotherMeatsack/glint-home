package dev.glint.launcher;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;
import android.util.LruCache;
import java.text.SimpleDateFormat;
import java.util.Locale;

/**
 * Glint's own icon family. Every icon is a 256 px full-bleed square — no corners, no margins — because the launcher
 * masks it into a squircle (Squircle.render(..., fullBleed=true)). The family follows the conventions of iPhone icons
 * without borrowing their geometry: vertical gradients that are light at the top and deeper at the foot, white glyphs at
 * ~60% of the tile with one stroke weight, paper-white tiles for the apps that are "documents", and only a breath of
 * contact shadow. Original artwork; nothing is traced from another platform.
 *
 * Each icon exists in three appearances: LIGHT (the family), DARK (a near-black tile with the glyph in its brand colour)
 * and MONO (the bare glyph, white on clear, its shading carried in alpha), which Squircle tints for the tinted style.
 */
public final class StudioIcons {
  private StudioIcons(){}
  static final int S=256;
  static final float C=128f,W=15f; // canvas, centre, the family's stroke weight
  static final int WHITE=0xffffffff;
  static final int LIGHT=0,DARK=1,MONO=2;
  /** The dark appearance's tile, shared with Squircle's dark backgrounds for third-party icons. */
  static final int NIGHT_TOP=0xff313237,NIGHT_BOTTOM=0xff101113;
  static final int[] PAPER={0xffffffff,0xffeff1f4};
  private static final LruCache<String,Bitmap> cache=new LruCache<String,Bitmap>(16*1024*1024){
    @Override protected int sizeOf(String k,Bitmap v){return v.getByteCount();}
  };
  private static Typeface inter;

  public static Drawable make(Context context,String name){return make(context,name,LIGHT);}

  static Drawable make(Context context,String name,int mode){
    BitmapDrawable d=new BitmapDrawable(context.getResources(),art(context,name==null?"":name.trim(),mode));
    d.setFilterBitmap(true);return d;
  }

  static Bitmap art(Context context,String name){return art(context,name,LIGHT);}

  /** Cached by name, appearance and day (and minute, for the live clock), so Calendar turns over at midnight. Callers must not recycle the bitmap. */
  static Bitmap art(Context context,String name,int mode){
    String stamp=new SimpleDateFormat(live(name)?"yyyyMMddHHmm":"yyyyMMdd",Locale.US).format(new java.util.Date());
    String key=name+"#"+mode+"#"+stamp;
    Bitmap hit=cache.get(key);if(hit!=null)return hit;
    Bitmap made=render(context,name,mode);cache.put(key,made);return made;
  }

  /** True when the artwork shows the time and must be redrawn every minute. */
  static boolean live(String name){return name!=null&&kind(name.toLowerCase(Locale.US)).equals("clock");}

  static String kind(String k){
    if(k.contains("setting"))return "settings";
    if(k.equals("tools")||k.equals("tool")||k.equals("folder"))return "tools";
    if(k.contains("field"))return "field";
    if(k.contains("clock"))return "clock";
    if(k.contains("calculat"))return "calculator";
    if(k.contains("weather"))return "weather";
    if(k.contains("voice")||k.contains("recorder")||k.contains("memo"))return "voice";
    if(k.contains("reminder"))return "reminders";
    if(k.contains("contact"))return "contacts";
    if(k.contains("photo")||k.contains("gallery"))return "photos";
    if(k.contains("camera"))return "camera";
    if(k.contains("message"))return "messages";
    if(k.contains("phone"))return "phone";
    if(k.contains("mail"))return "mail";
    if(k.contains("calendar"))return "calendar";
    if(k.contains("file"))return "files";
    if(k.contains("news"))return "news";
    if(k.contains("note"))return "notes";
    if(k.contains("glint browser")||k.contains("roameo"))return "roameo";
    if(k.contains("browser")||k.contains("map"))return "browser";
    if(k.contains("slate"))return "slate";
    if(k.contains("check"))return "checklist";
    if(k.contains("horizon"))return "horizon";
    if(k.contains("exposure"))return "exposure";
    if(k.contains("github"))return "github";
    if(k.contains("assistant")||k.matches("(.*\\W)?(ai|ask)(\\W.*)?"))return "assistant";
    if(k.contains("code")||k.contains("coding"))return "code";
    if(k.contains("continuity")||k.contains("send"))return "continuity";
    if(k.contains("ios"))return "ios";
    if(k.equals("home"))return "home";
    if(k.equals("apps")||k.equals("library"))return "apps";
    if(k.contains("discover")||k.contains("collection")||k.contains("explore"))return "discover";
    return "";
  }

  /** The light tile for each kind, top to foot. */
  static int[] hue(String kind,String label){
    switch(kind){
      case "photos":case "files":case "notes":case "calendar":case "browser":case "reminders":return PAPER;
      case "camera":return new int[]{0xfff5f6f8,0xffc3c7ce};
      case "roameo":return new int[]{0xffffa46e,0xffe8416f};   // a warm evening: amber into rose
      case "messages":case "phone":return new int[]{0xff6df58b,0xff16bd44};
      case "mail":return new int[]{0xff4fcdff,0xff1a6bf0};
      case "news":return new int[]{0xffff727c,0xffe52a43};
      case "settings":return new int[]{0xffdcdfe3,0xff8c9199};
      case "contacts":return new int[]{0xffd5d8de,0xff8e939c};
      case "clock":case "voice":return new int[]{0xff2f3034,0xff070708};
      case "calculator":return new int[]{0xff3e3f44,0xff131315};
      case "weather":return new int[]{0xff2576ea,0xff6dc9ff};
      case "code":return new int[]{0xff353d59,0xff10131c};
      case "assistant":return new int[]{0xffd5a0ff,0xff6f3fe5};
      case "exposure":return new int[]{0xffffc862,0xfff1611f};
      case "horizon":return new int[]{0xff3b4fd0,0xffa45fc8,0xffff9a63};
      case "slate":return new int[]{0xff4b4e57,0xff141518};
      case "checklist":return new int[]{0xffcaf06a,0xff4ea41a};
      case "continuity":return new int[]{0xff5ef1ce,0xff0a968a};
      case "field":return new int[]{0xffecc08c,0xff9a5f33};
      case "ios":return new int[]{0xfffafbfc,0xffd0d5dd};
      case "github":return new int[]{0xff8d78f7,0xff2f1e86};
      case "home":return new int[]{0xffffc39c,0xffec4b7c};
      case "apps":return new int[]{0xff9da8c3,0xff424b64};
      case "tools":return new int[]{0xff6f717d,0xff34353e};
      case "discover":return new int[]{0xff2eb9b0,0xff09465a};
      default:return GENERIC[(label.toLowerCase(Locale.US).hashCode()&0x7fffffff)%GENERIC.length];
    }
  }

  static Bitmap render(Context ctx,String label){return render(ctx,label,LIGHT);}

  static Bitmap render(Context ctx,String label,int mode){
    String k=kind(label.toLowerCase(Locale.US));int[] hue=hue(k,label);
    Bitmap out=Bitmap.createBitmap(S,S,Bitmap.Config.ARGB_8888),layer=Bitmap.createBitmap(S,S,Bitmap.Config.ARGB_8888);
    Canvas c=new Canvas(out),g=new Canvas(layer);
    if(mode==LIGHT)tile(c,hue);else if(mode==DARK)tile(c,new int[]{NIGHT_TOP,NIGHT_BOTTOM});
    boolean own=true; // the artwork carries its own colours; otherwise it is a white glyph that takes the brand colour in DARK
    switch(k){
      case "photos":photos(g,mode);break;
      case "camera":camera(g,mode);break;
      case "files":files(g,mode);break;
      case "notes":notes(c,mode);break;
      case "calendar":calendar(ctx,c,mode);break;
      case "browser":browser(c,g,mode);break;
      case "roameo":roameo(g,mode);break;
      case "clock":clock(c,g,mode);break;
      case "calculator":calculator(g,mode);break;
      case "weather":weather(g,mode);break;
      case "voice":voice(g,mode);break;
      case "reminders":reminders(c,g,mode);break;
      case "settings":settings(g,mode);break;
      case "news":news(g,mode);break;
      case "code":code(g);colorize(g,0xff8bfad0,0xff34c3ea);break;
      case "ios":iosLab(g);break;
      case "tools":tools(ctx,g,mode);break;
      default:own=false;
        switch(k){
          case "messages":messages(g);break;
          case "phone":phone(ctx,g);break;
          case "mail":mail(g);break;
          case "contacts":contacts(g);break;
          case "assistant":assistant(g);break;
          case "exposure":exposure(g);break;
          case "horizon":horizon(g);break;
          case "slate":slate(g);break;
          case "checklist":checklist(g);break;
          case "continuity":continuity(g);break;
          case "field":fieldNotes(g);break;
          case "github":github(g);break;
          case "home":home(g);break;
          case "apps":apps(g);break;
          case "discover":discover(g);break;
          default:monogram(ctx,g,label);
        }
    }
    int bottom=hue[hue.length-1];
    if(!own&&mode==LIGHT){ // white glyphs pick up a breath of the tile's colour toward their foot, as if lit from above
      Paint t=fill(WHITE);t.setShader(new LinearGradient(0,60,0,206,bottom&0x00ffffff,(bottom&0x00ffffff)|0x26000000,Shader.TileMode.CLAMP));
      t.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP));g.drawRect(0,0,S,S,t);
    }
    if(!own&&mode==DARK){ // the glyph takes the brand colour; glyphs from dark tiles stay white
      int top=lightest(hue);
      if(luma(top)>.42f){
        Paint t=fill(WHITE);t.setShader(new LinearGradient(0,56,0,206,top,mix(top,darkest(hue),.38f),Shader.TileMode.CLAMP));
        t.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.MULTIPLY));g.drawRect(0,0,S,S,t);
      }
    }
    if(mode!=MONO){
      Paint blur=new Paint();blur.setMaskFilter(new BlurMaskFilter(8,BlurMaskFilter.Blur.NORMAL));int[] off=new int[2];
      Bitmap shadow=layer.extractAlpha(blur,off);
      int ink=mode==DARK?0x70000000:luma(hue[0])>.9f?0x1c101828:(mix(bottom,0xff000000,.5f)&0x00ffffff)|0x44000000;
      c.drawBitmap(shadow,off[0],off[1]+4,fill(ink));shadow.recycle();
    }
    c.drawBitmap(layer,0,0,fill(WHITE));layer.recycle();
    return mode==MONO?mono(out):out;
  }

  /** White on clear, with alpha = the artwork's luminance; MONO artwork is drawn in white so it passes through unchanged. */
  static Bitmap mono(Bitmap art){
    Bitmap flat=Bitmap.createBitmap(S,S,Bitmap.Config.ARGB_8888);Canvas f=new Canvas(flat);f.drawColor(0xff000000);f.drawBitmap(art,0,0,null);art.recycle();
    Bitmap out=Bitmap.createBitmap(S,S,Bitmap.Config.ARGB_8888);Paint p=new Paint(Paint.FILTER_BITMAP_FLAG);
    p.setColorFilter(new ColorMatrixColorFilter(new float[]{0,0,0,0,255, 0,0,0,0,255, 0,0,0,0,255, .2126f,.7152f,.0722f,0,0}));
    new Canvas(out).drawBitmap(flat,0,0,p);flat.recycle();return out;
  }

  static final int[][] GENERIC={{0xffff937e,0xffe2464d},{0xffffb862,0xffec682a},{0xffa2e0b3,0xff3a9763},{0xff73e4d6,0xff15939a},{0xff82d2ff,0xff2a7ade},
    {0xffa1a9ff,0xff4a4dd6},{0xffd99fff,0xff8843de},{0xffffa3c5,0xffde4884},{0xffadb8ca,0xff525e77},{0xffecca9e,0xffad7743}};

  // ---- the tile -----------------------------------------------------------------------------------------------
  static int tile(Canvas c,int top,int bottom){return tile(c,new int[]{top,bottom});}
  static int tile(Canvas c,int[] colours){
    Paint p=fill(WHITE);
    p.setShader(new LinearGradient(0,0,0,S,colours,colours.length==3?new float[]{0,.58f,1}:null,Shader.TileMode.CLAMP));c.drawRect(0,0,S,S,p);
    return colours[colours.length-1];
  }

  // ---- artwork with its own colours (drawn per appearance) ------------------------------------------------------
  static void photos(Canvas g,int mode){ // eight soft petals, overlapping like coloured gels, in spectral order
    int[] hue={0xffffa13c,0xffffd84e,0xffaedb4b,0xff4bce82,0xff3ebdea,0xff5b84f4,0xffa56ce9,0xfff45f8f};
    for(int k=0;k<8;k++){
      g.save();g.rotate(k*45f,C,C);
      RectF petal=r(C-26,C-90,C+26,C-10);Paint p;
      if(mode==MONO)p=fill(0x75ffffff);
      else{p=fill(WHITE);p.setShader(new LinearGradient(0,C-10,0,C-90,mix(hue[k],WHITE,.22f),hue[k],Shader.TileMode.CLAMP));
        p.setAlpha(mode==DARK?0xf5:0xe6);p.setBlendMode(BlendMode.MULTIPLY);}
      g.drawOval(petal,p);g.restore();
    }
  }

  /**
   * Apple's Camera: a plain black camera body on silver, a raised top in the middle, and one large lens with a silver
   * ring and deep glass. No lamp, no window. The whole mark is centred on the tile (top 72, foot 186).
   */
  static void camera(Canvas g,int mode){
    boolean mono=mode==MONO,dark=mode==DARK;
    Path body=new Path();body.addRoundRect(r(38,92,218,186),26,26,Path.Direction.CW);
    Path hump=new Path();hump.addRoundRect(r(96,72,160,104),12,12,Path.Direction.CW);body.op(hump,Path.Op.UNION);
    if(mono){g.drawPath(body,fill(0xd0ffffff));}
    else{g.drawPath(body,vgrad(dark?0xff4a4d53:0xff2c2e33,dark?0xff26282c:0xff0b0c0e,72,186));
      g.save();g.clipPath(body);g.drawLine(44,93.5f,212,93.5f,stroke(dark?0x30ffffff:0x26ffffff,2));g.restore();}
    float x=C,y=139;
    if(mono){g.drawCircle(x,y,40,cut());g.drawCircle(x,y,34,fill(WHITE));g.drawCircle(x,y,27,cut());return;}
    // Silver ring, black throat, glass with a cool reflection and a single highlight.
    g.drawCircle(x,y,41,vgrad(0xfff2f3f5,0xff8e939b,y-41,y+41));
    g.drawCircle(x,y,35.5f,fill(0xff050608));
    Paint glass=fill(WHITE);glass.setShader(new RadialGradient(x-9,y-11,38,new int[]{0xff4b6fa6,0xff1a2a45,0xff05080e},new float[]{0,.55f,1},Shader.TileMode.CLAMP));
    g.drawCircle(x,y,30,glass);
    g.drawCircle(x,y,20,stroke(0x26ffffff,1.6f));
    g.drawCircle(x-10,y-11,6,fill(0xd9ffffff));g.drawCircle(x+10,y+10,2.6f,fill(0x66ffffff));
  }

  static void files(Canvas g,int mode){ // a blue folder: tabbed back, lighter front
    boolean mono=mode==MONO;
    Path back=new Path();back.addRoundRect(r(48,62,122,104),14,14,Path.Direction.CW);back.addRoundRect(r(48,78,208,190),18,18,Path.Direction.CW);
    g.drawPath(back,mono?fill(0x80ffffff):vgrad(0xff3a8af5,0xff1b5cd5,62,190));
    if(mono)g.drawRoundRect(r(44,93,212,200),20,20,cut());
    g.drawRoundRect(r(48,99,208,196),18,18,mono?fill(WHITE):vgrad(0xff79cbff,0xff2a8af6,99,196));
    if(!mono)g.drawLine(64,101,192,101,stroke(0x8cffffff,2.5f));
  }

  static void notes(Canvas c,int mode){ // paper: a yellow band, a perforation, faint rules
    boolean mono=mode==MONO,dark=mode==DARK;
    Paint rule=fill(mono?0x47ffffff:dark?0xff3c3d42:0xffe3e3e8);
    for(int y=130;y<S;y+=34)c.drawRect(0,y,S,y+3,rule);
    c.drawRect(0,0,S,78,mono?fill(WHITE):vgrad(0xffffdf5e,0xfff9c32b,0,78));
    Paint dot=fill(mono?0x99ffffff:dark?0xff606167:0xffc4c4ca);
    for(float x=7;x<S;x+=13)c.drawCircle(x,93,2.7f,dot);
  }

  static void calendar(Context ctx,Canvas c,int mode){ // today's weekday in red small caps over the date, set large in Inter
    java.util.Date now=new java.util.Date();
    String day=new SimpleDateFormat("EEEE",Locale.US).format(now).toUpperCase(Locale.US);
    Paint p=text(ctx,640,31);p.setLetterSpacing(.07f);p.setColor(mode==MONO?0xd9ffffff:mode==DARK?0xffff554b:0xfff23a31);
    float w=p.measureText(day);if(w>172)p.setTextSize(31*172/w);
    c.drawText(day,C,72,p);
    Paint date=text(ctx,330,142);date.setColor(mode==MONO?WHITE:mode==DARK?0xfff5f5f7:0xff1c1c1f);
    String d=new SimpleDateFormat("d",Locale.US).format(now);date.setTextAlign(Paint.Align.LEFT);
    Rect b=new Rect();date.getTextBounds(d,0,d.length(),b);
    c.drawText(d,C-b.exactCenterX(),160-b.exactCenterY(),date); // centred on its ink, so a lone "1" sits in the middle
  }

  static void browser(Canvas c,Canvas g,int mode){ // a compass: tick marks round a blue face, a red and white needle
    boolean mono=mode==MONO;float R=100;
    Paint face=mono?fill(0x47ffffff):vgrad(0xff43d0ff,0xff1a5af0,C-R,C+R);c.drawCircle(C,C,R,face);
    for(int i=0;i<72;i++){
      boolean major=i%6==0;double a=Math.toRadians(i*5);float r0=R-9,r1=r0-(major?15:8),sn=(float)Math.sin(a),cs=(float)Math.cos(a);
      Paint t=stroke(mono?(major?WHITE:0xb3ffffff):(major?0xf2ffffff:0x9effffff),major?3.6f:2.2f);t.setStrokeCap(Paint.Cap.BUTT);
      c.drawLine(C+r0*sn,C-r0*cs,C+r1*sn,C-r1*cs,t);
    }
    g.save();g.rotate(42,C,C);
    Path n=new Path();n.moveTo(C,C-70);n.lineTo(C+12,C);n.lineTo(C-12,C);n.close();
    Path s=new Path();s.moveTo(C,C+70);s.lineTo(C+12,C);s.lineTo(C-12,C);s.close();
    Paint red=fill(mono?WHITE:0xffff3b30),white=fill(mono?0x8cffffff:WHITE);red.setPathEffect(new CornerPathEffect(3));white.setPathEffect(new CornerPathEffect(3));
    g.drawPath(n,red);g.drawPath(s,white);g.restore();
  }

  /**
   * Roameo: a compass rose (the navigator's star, and Romeo's rose). Four long points and four short ones, each split
   * into a lit half and a shaded half, round a small hub, inside a faint ring.
   */
  static void roameo(Canvas g,int mode){
    boolean mono=mode==MONO,dark=mode==DARK;
    int lit=mono?WHITE:dark?0xffffa98a:WHITE,shade=mono?0x8cffffff:dark?0xffe85a78:0xffffd3c6;
    g.drawCircle(C,C,76,stroke(mono?0x59ffffff:dark?0x66ff8f86:0x80ffffff,3.2f));
    for(int i=0;i<8;i++){boolean major=i%2==0;point(g,i*45f,major?100:60,major?19:13,lit,shade);}
    g.drawCircle(C,C,10,fill(lit));g.drawCircle(C,C,4.5f,fill(mono?0x80ffffff:dark?0xffe85a78:0xffe8416f));
  }
  static void point(Canvas g,float deg,float len,float w,int lit,int shade){
    g.save();g.rotate(deg,C,C);
    Path a=new Path();a.moveTo(C,C);a.lineTo(C,C-len);a.lineTo(C-w,C);a.close();
    Path b=new Path();b.moveTo(C,C);b.lineTo(C,C-len);b.lineTo(C+w,C);b.close();
    Paint pa=fill(lit),pb=fill(shade);pa.setPathEffect(new CornerPathEffect(2));pb.setPathEffect(new CornerPathEffect(2));
    g.drawPath(a,pa);g.drawPath(b,pb);g.restore();
  }

  static void clock(Canvas c,Canvas g,int mode){ // a live face: the time it is now, hour ticks, an amber pin
    boolean mono=mode==MONO,dark=mode==DARK;float R=106;
    c.drawCircle(C,C,R,mono?fill(0x29ffffff):dark?vgrad(0xff26272b,0xff1a1b1e,C-R,C+R):vgrad(0xffffffff,0xffeeeff2,C-R,C+R));
    int ink=mono||dark?(mono?WHITE:0xfff2f2f4):0xff1c1c1f,faint=mono?0x8cffffff:dark?0xff6f7076:0xffa5a6ab;
    for(int i=0;i<60;i++){
      boolean hour=i%5==0;double a=Math.toRadians(i*6);float r0=R-10,r1=r0-(hour?17:7),sn=(float)Math.sin(a),cs=(float)Math.cos(a);
      Paint t=stroke(hour?ink:faint,hour?5.5f:2.4f);t.setStrokeCap(Paint.Cap.BUTT);
      c.drawLine(C+r0*sn,C-r0*cs,C+r1*sn,C-r1*cs,t);
    }
    java.util.Calendar now=java.util.Calendar.getInstance();
    int m=now.get(java.util.Calendar.MINUTE),h=now.get(java.util.Calendar.HOUR);
    hand(g,h*30f+m*.5f,52,12,stroke(ink,11));
    hand(g,m*6f,80,14,stroke(ink,7.5f));
    g.drawCircle(C,C,9,fill(ink));
    if(mono)g.drawCircle(C,C,3.5f,cut());else g.drawCircle(C,C,4.5f,fill(0xffff9500));
  }
  static void hand(Canvas g,float deg,float len,float tail,Paint p){
    double a=Math.toRadians(deg);float sn=(float)Math.sin(a),cs=(float)Math.cos(a);
    g.drawLine(C-tail*sn,C+tail*cs,C+len*sn,C-len*cs,p);
  }

  static void calculator(Canvas g,int mode){ // round keys on a dark face; the operators in orange
    boolean mono=mode==MONO;float d=47,step=59,x0=C-step;
    for(int row=0;row<3;row++)for(int col=0;col<3;col++){
      float x=x0+col*step,y=x0+row*step,top=y-d/2,bot=y+d/2;Paint p;
      if(col==2)p=mono?fill(WHITE):vgrad(0xffffb84d,0xffff8f0c,top,bot);
      else if(row==0)p=mono?fill(0xa3ffffff):vgrad(0xffe4e4e6,0xffb0b0b4,top,bot);
      else p=mono?fill(0x52ffffff):vgrad(0xff77777c,0xff515156,top,bot);
      g.drawCircle(x,y,d/2,p);
      if(col==2){Paint o=mono?cut(5.5f):stroke(WHITE,5.5f);float h=10;
        if(row==0)g.drawLine(x-h,y,x+h,y,o);
        else if(row==1){g.drawLine(x-h,y,x+h,y,o);g.drawLine(x,y-h,x,y+h,o);}
        else{g.drawLine(x-h,y-5.5f,x+h,y-5.5f,o);g.drawLine(x-h,y+5.5f,x+h,y+5.5f,o);}}
    }
  }

  static void weather(Canvas g,int mode){ // the sun half behind a cloud
    boolean mono=mode==MONO,dark=mode==DARK;
    Paint sun=fill(mono?0x99ffffff:WHITE);
    if(!mono)sun.setShader(new RadialGradient(84,86,58,new int[]{0xffffec8f,0xffffcc2b,0xffffa81c},new float[]{0,.6f,1},Shader.TileMode.CLAMP));
    g.drawCircle(96,100,43,sun);
    Path cloud=new Path();
    cloud.addCircle(144,140,40,Path.Direction.CW);cloud.addCircle(101,158,28,Path.Direction.CW);cloud.addCircle(186,160,25,Path.Direction.CW);
    cloud.addRoundRect(r(73,150,211,190),20,20,Path.Direction.CW);
    if(mono)g.drawPath(cloud,cut(14));
    g.drawPath(cloud,mono?fill(WHITE):vgrad(dark?0xfff0f2f5:0xffffffff,dark?0xffaeb6c2:0xffdbe6f3,100,190));
  }

  static void voice(Canvas g,int mode){ // a red waveform on black
    float[] h={14,30,54,36,78,112,62,98,128,80,46,90,42,26,14};float step=11.6f,x0=C-7*step;
    Paint p=stroke(WHITE,8);
    if(mode!=MONO)p.setShader(new LinearGradient(0,C-64,0,C+64,0xffff7058,0xffff2c4b,Shader.TileMode.CLAMP));
    for(int i=0;i<h.length;i++){float x=x0+i*step,half=Math.max(.5f,h[i]-8)/2f;g.drawLine(x,C-half,x,C+half,p);}
  }

  static void reminders(Canvas c,Canvas g,int mode){ // three coloured list dots and their rules
    int[] dot={0xff2f8bff,0xffff4a5b,0xffffa11f};float[] end={202,186,196};
    for(int i=0;i<3;i++){float y=76+i*52;
      c.drawLine(120,y,end[i],y,stroke(mode==MONO?0x5cffffff:mode==DARK?0xff48494f:0xffd5d6dc,9));
      g.drawCircle(76,y,20,mode==MONO?fill(WHITE):vgrad(mix(dot[i],WHITE,.22f),dot[i],y-20,y+20));
    }
  }

  static void settings(Canvas g,int mode){ // a toothed gear with concentric rings and a small gear at its heart
    boolean mono=mode==MONO,dark=mode==DARK;
    Paint body=mono?fill(WHITE):vgrad(dark?0xffa5aab2:0xff62666e,dark?0xff6c7179:0xff32353b,38,218);body.setPathEffect(new CornerPathEffect(4));
    g.drawPath(gear(18,90,76),body);
    int s0=dark?0xffd6d9de:0xfff4f5f7,s1=dark?0xff9a9fa6:0xffb6bac1,well=dark?0xff1e1f22:0xff2d2f34;
    Paint inner;
    if(mono){g.drawCircle(C,C,63,cut());g.drawCircle(C,C,59,fill(0x7affffff));g.drawCircle(C,C,49,cut());inner=fill(WHITE);}
    else{g.drawCircle(C,C,62,vgrad(s0,s1,C-62,C+62));g.drawCircle(C,C,50,fill(well));inner=vgrad(s0,s1,C-42,C+42);}
    inner.setPathEffect(new CornerPathEffect(3));g.drawPath(gear(10,42,34),inner);
    g.drawCircle(C,C,15,mono?cut():fill(well));g.drawCircle(C,C,7,mono?fill(WHITE):vgrad(s0,s1,C-7,C+7));
  }
  static Path gear(int teeth,float tip,float root){
    Path p=new Path();double step=2*Math.PI/teeth;
    for(int t=0;t<teeth;t++){double f=t*step-Math.PI/2;double[] a={f-step*.29,f-step*.16,f+step*.16,f+step*.29};float[] rr={root,tip,tip,root};
      for(int i=0;i<4;i++){float x=C+(float)(rr[i]*Math.cos(a[i])),y=C+(float)(rr[i]*Math.sin(a[i]));if(t==0&&i==0)p.moveTo(x,y);else p.lineTo(x,y);}}
    p.close();return p;
  }

  static void news(Canvas g,int mode){ // a front page: headline, picture, columns
    boolean light=mode==LIGHT;
    g.drawRoundRect(r(60,60,196,196),20,20,mode==DARK?vgrad(0xffff7983,0xffe8364b,60,196):fill(WHITE));
    g.drawRoundRect(r(80,82,176,102),7,7,light?fill(0xffec3348):cut());
    Paint block=light?fill(0xffffc6cc):cut();if(!light)block.setAlpha(0x8c);
    g.drawRoundRect(r(80,120,122,174),9,9,block);
    Paint l=light?stroke(0xffffb0b8,9):cut(9);g.drawLine(139,125,174,125,l);g.drawLine(139,147,174,147,l);g.drawLine(139,169,160,169,l);
  }

  // ---- white glyphs (tinted to the brand colour in DARK) ----------------------------------------------------------
  static void messages(Canvas g){
    Path b=new Path();b.addOval(r(48,60,208,178),Path.Direction.CW);
    Path tail=new Path();tail.moveTo(80,150);tail.cubicTo(82,174,70,190,54,200);tail.cubicTo(86,203,110,190,124,170);tail.close();
    b.op(tail,Path.Op.UNION);g.drawPath(b,fill(WHITE));
  }

  static void phone(Context ctx,Canvas g){ // the packaged Material receiver (Apache 2.0), seated at the family's size
    int id=ctx.getResources().getIdentifier("phone_receiver","drawable",ctx.getPackageName());
    Drawable d=null;try{if(id!=0)d=ctx.getDrawable(id);}catch(RuntimeException ignored){}
    if(d!=null){d=d.mutate();d.setTint(WHITE);d.setBounds(42,42,214,214);d.draw(g);return;}
    Path p=new Path();p.moveTo(80,64);p.cubicTo(72,128,128,186,192,178);g.drawPath(p,stroke(WHITE,W*2.2f));
  }

  static void mail(Canvas g){
    g.drawRoundRect(r(48,76,208,182),18,18,fill(WHITE));
    Path flap=new Path();flap.moveTo(62,92);flap.lineTo(128,140);flap.lineTo(194,92);g.drawPath(flap,cut(8));
  }

  static void contacts(Canvas g){ // a person, shoulders running off the foot of the tile
    Paint p=fill(WHITE);g.drawCircle(C,100,38,p);g.drawOval(r(50,152,206,306),p);
  }

  static void code(Canvas g){
    Path a=new Path();a.moveTo(98,86);a.lineTo(58,128);a.lineTo(98,170);a.moveTo(158,86);a.lineTo(198,128);a.lineTo(158,170);a.moveTo(140,74);a.lineTo(116,182);
    g.drawPath(a,stroke(WHITE,W+1));
  }

  static void assistant(Canvas g){sparkle(g,120,138,64,fill(WHITE));sparkle(g,184,74,24,fill(WHITE));g.drawCircle(70,78,7,fill(0xe6ffffff));}

  static void exposure(Canvas g){ // the camera's exposure-compensation mark: a square split on the diagonal, + and −
    RectF sq=r(62,62,194,194);Path frame=new Path();frame.addRoundRect(sq,30,30,Path.Direction.CW);
    g.save();g.clipPath(frame);Path half=new Path();half.moveTo(62,62);half.lineTo(194,62);half.lineTo(62,194);half.close();g.drawPath(half,fill(WHITE));g.restore();
    g.drawRoundRect(r(62+W/2,62+W/2,194-W/2,194-W/2),30-W/2,30-W/2,stroke(WHITE,W));
    Paint plus=cut(W-2);g.drawLine(84,103,122,103,plus);g.drawLine(103,84,103,122,plus);
    g.drawLine(136,155,174,155,stroke(WHITE,W-2));
  }

  static void horizon(Canvas g){ // a camera's electronic level resting on the horizon
    Paint p=stroke(WHITE,W);
    g.drawCircle(C,C,34,p);g.drawLine(54,C,84,C,p);g.drawLine(172,C,202,C,p);
    g.drawCircle(C,C,10,fill(WHITE));
  }

  static void slate(Canvas g){ // clapperboard: striped sticks, the arm lifted, a clean board
    stick(g,r(60,96,196,116));
    g.save();g.rotate(-13,62,92);stick(g,r(60,70,196,90));g.restore();
    g.drawRoundRect(r(60,122,196,196),14,14,fill(WHITE));
    Paint l=cut(8);g.drawLine(80,148,176,148,l);g.drawLine(80,172,140,172,l);
  }
  static void stick(Canvas g,RectF r){
    Path s=new Path();s.addRoundRect(r,7,7,Path.Direction.CW);g.save();g.clipPath(s);g.drawRect(r,fill(WHITE));
    Paint k=cut();float h=r.height();
    for(float x=r.left+6;x<r.right+h;x+=34){Path q=new Path();q.moveTo(x-h,r.bottom);q.lineTo(x-h+16,r.bottom);q.lineTo(x+16,r.top);q.lineTo(x,r.top);q.close();g.drawPath(q,k);}
    g.restore();
  }

  static void checklist(Canvas g){
    g.drawRoundRect(r(70,64,186,206),22,22,fill(WHITE));
    g.drawRoundRect(r(98,44,158,84),16,16,cut());
    g.drawRoundRect(r(106,50,150,76),10,10,fill(0xffeef3e6));
    Path tick=new Path();tick.moveTo(100,140);tick.lineTo(121,161);tick.lineTo(158,120);g.drawPath(tick,stroke(0xff55ad1f,W+1));
  }

  static void continuity(Canvas g){ // two arcs handing work back and forth
    float R=54;RectF o=r(C-R,C-R,C+R,C+R);Paint p=stroke(WHITE,W);p.setStrokeCap(Paint.Cap.BUTT);
    g.drawArc(o,200,118,false,p);g.drawArc(o,20,118,false,p);head(g,R,318);head(g,R,138);
  }
  static void head(Canvas g,float R,float deg){
    double a=Math.toRadians(deg);float ux=(float)Math.cos(a),uy=(float)Math.sin(a),tx=-uy,ty=ux,x=C+R*ux,y=C+R*uy;
    Path h=new Path();h.moveTo(x+tx*24,y+ty*24);h.lineTo(x+ux*22-tx*2,y+uy*22-ty*2);h.lineTo(x-ux*22-tx*2,y-uy*22-ty*2);h.close();
    Paint p=fill(WHITE);p.setPathEffect(new CornerPathEffect(5));g.drawPath(h,p);
  }

  static void fieldNotes(Canvas g){ // a pocket notebook with its elastic band
    Path b=new Path();b.addRoundRect(r(72,50,184,206),16,16,Path.Direction.CW);
    g.drawPath(b,fill(0xfffff8ef));g.save();g.clipPath(b);
    g.drawRect(72,50,90,206,fill(0xffeedcc5));g.drawRect(156,50,168,206,fill(0xff5e3519));g.restore();
    Paint l=stroke(0xffdcb894,8);g.drawLine(106,100,138,100,l);g.drawLine(106,124,138,124,l);g.drawLine(106,148,128,148,l);
  }

  static void iosLab(Canvas g){ // a graphite phone on brushed silver, its screen lit with a dusk wallpaper
    RectF body=r(84,48,172,208),screen=r(91,55,165,201);
    g.drawRoundRect(body,26,26,vgrad(0xff3a404b,0xff1b1e24,48,208));
    Paint glow=fill(WHITE);glow.setShader(new LinearGradient(0,55,0,201,new int[]{0xff5d7bff,0xffb36ae0,0xffff9a7a},null,Shader.TileMode.CLAMP));g.drawRoundRect(screen,20,20,glow);
    g.drawRoundRect(r(115,66,141,76),5,5,fill(0xff0b0d11));
    sparkle(g,C,138,22,fill(0xf2ffffff));
  }

  static void github(Canvas g){ // a branch joining its trunk
    Paint p=stroke(WHITE,W);float r=17;
    g.drawCircle(92,72,r,p);g.drawCircle(92,184,r,p);g.drawCircle(166,98,r,p);
    g.drawLine(92,72+r,92,184-r,p);
    Path q=new Path();q.moveTo(166,98+r);q.cubicTo(166,146,92,128,92,160);g.drawPath(q,p);
  }

  static void home(Canvas g){
    Path h=new Path();h.moveTo(C,62);h.lineTo(196,120);h.lineTo(180,120);h.lineTo(180,194);h.lineTo(76,194);h.lineTo(76,120);h.lineTo(60,120);h.close();
    Paint p=fill(WHITE);p.setStyle(Paint.Style.FILL_AND_STROKE);p.setStrokeWidth(12);p.setStrokeJoin(Paint.Join.ROUND);g.drawPath(h,p);
    g.drawRoundRect(r(110,146,146,214),12,12,cut());
  }

  static void apps(Canvas g){
    int[] alpha={0xff,0xe0,0xe0,0xc4};
    for(int i=0;i<4;i++){float x=60+(i%2)*76,y=60+(i/2)*76;Paint p=fill(WHITE);p.setAlpha(alpha[i]);g.drawRoundRect(r(x,y,x+60,y+60),19,19,p);}
  }

  static void tools(Context ctx,Canvas g,int mode){ // a real folder: the tools inside, in miniature
    String[] inside={"Exposure desk","Horizon","Assistant","Code"};float m=44,s=74,gap=20;
    Paint p=new Paint(Paint.FILTER_BITMAP_FLAG|Paint.ANTI_ALIAS_FLAG);
    for(int i=0;i<4;i++){float x=m+(i%2)*(s+gap),y=m+(i/2)*(s+gap);
      Bitmap mini=shrink(art(ctx,inside[i],mode),Math.round(s));
      Path mask=squircle(r(x,y,x+s,y+s));g.save();g.clipPath(mask);if(mode==MONO)g.drawPath(mask,fill(0x2effffff));g.drawBitmap(mini,x,y,p);g.restore();g.drawPath(mask,stroke(0x2effffff,1.5f));mini.recycle();}
  }

  static void discover(Canvas g){ // a compass: gold north
    g.drawCircle(C,C,64,stroke(WHITE,W));
    g.save();g.rotate(40,C,C);
    Path n=new Path();n.moveTo(C,C-46);n.lineTo(C+15,C);n.lineTo(C-15,C);n.close();Paint gold=fill(0xffffd36a);g.drawPath(n,gold);
    Path s=new Path();s.moveTo(C,C+46);s.lineTo(C+15,C);s.lineTo(C-15,C);s.close();g.drawPath(s,fill(WHITE));
    g.restore();g.drawCircle(C,C,5,cut());
  }

  static void monogram(Context ctx,Canvas g,String label){
    String m="";for(int i=0;i<label.length();i++){char ch=label.charAt(i);if(Character.isLetterOrDigit(ch)){m=String.valueOf(ch).toUpperCase(Locale.US);break;}}
    if(m.isEmpty()){sparkle(g,C,C,62,fill(WHITE));return;}
    Paint t=text(ctx,600,132);Rect b=new Rect();t.getTextBounds(m,0,m.length(),b);g.drawText(m,C,C-b.exactCenterY(),t);
  }

  // ---- helpers ------------------------------------------------------------------------------------------------
  static void sparkle(Canvas g,float x,float y,float R,Paint p){
    float k=R*.15f;Path s=new Path();s.moveTo(x,y-R);s.quadTo(x+k,y-k,x+R,y);s.quadTo(x+k,y+k,x,y+R);s.quadTo(x-k,y+k,x-R,y);s.quadTo(x-k,y-k,x,y-R);s.close();g.drawPath(s,p);
  }
  static void colorize(Canvas g,int top,int bottom){
    Paint p=fill(WHITE);p.setShader(new LinearGradient(0,70,0,186,top,bottom,Shader.TileMode.CLAMP));p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));g.drawRect(0,0,S,S,p);
  }
  static Path squircle(RectF r){ // continuous-corner rounded square, matching the launcher's mask proportions
    Path p=new Path();float s=Math.min(r.width()*.2237f*1.28f,r.width()/2f),l=r.left,t=r.top,ri=r.right,b=r.bottom,k=.36f;
    p.moveTo(l+s,t);p.lineTo(ri-s,t);p.cubicTo(ri-s*k,t,ri,t+s*k,ri,t+s);p.lineTo(ri,b-s);p.cubicTo(ri,b-s*k,ri-s*k,b,ri-s,b);
    p.lineTo(l+s,b);p.cubicTo(l+s*k,b,l,b-s*k,l,b-s);p.lineTo(l,t+s);p.cubicTo(l,t+s*k,l+s*k,t,l+s,t);p.close();return p;
  }
  /** A new bitmap of size×size, halved step by step so fine strokes survive the reduction. Never returns or recycles b. */
  static Bitmap shrink(Bitmap b,int size){
    Bitmap cur=b;while(cur.getWidth()/2>=size){Bitmap half=Bitmap.createScaledBitmap(cur,cur.getWidth()/2,cur.getHeight()/2,true);if(cur!=b)cur.recycle();cur=half;}
    if(cur!=b&&cur.getWidth()==size)return cur;
    Bitmap out=Bitmap.createScaledBitmap(cur,size,size,true);
    if(out==b)out=b.copy(Bitmap.Config.ARGB_8888,true);
    if(cur!=b&&cur!=out)cur.recycle();return out;
  }
  static Paint text(Context ctx,int weight,float size){
    Paint p=fill(WHITE);p.setTextAlign(Paint.Align.CENTER);p.setTextSize(size);
    if(inter==null)try{int id=ctx.getResources().getIdentifier("inter","font",ctx.getPackageName());if(id!=0)inter=ctx.getResources().getFont(id);}catch(RuntimeException ignored){}
    if(inter!=null){p.setTypeface(inter);if(p.setFontVariationSettings("'wght' "+weight+", 'opsz' 32"))return p;}
    p.setTypeface(Typeface.create(Typeface.SANS_SERIF,weight,false));return p;
  }
  static Paint fill(int colour){Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.DITHER_FLAG|Paint.FILTER_BITMAP_FLAG);p.setColor(colour);return p;}
  static Paint stroke(int colour,float w){Paint p=fill(colour);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(w);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);return p;}
  static Paint cut(){Paint p=fill(0xff000000);p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));return p;}
  static Paint cut(float w){Paint p=stroke(0xff000000,w);p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));return p;}
  static Paint vgrad(int top,int bottom,float y0,float y1){Paint p=fill(WHITE);p.setShader(new LinearGradient(0,y0,0,y1,top,bottom,Shader.TileMode.CLAMP));return p;}
  static RectF r(float l,float t,float ri,float b){return new RectF(l,t,ri,b);}
  static float luma(int c){return (.2126f*Color.red(c)+.7152f*Color.green(c)+.0722f*Color.blue(c))/255f;}
  static int lightest(int[] cs){int best=cs[0];for(int c:cs)if(luma(c)>luma(best))best=c;return best;}
  static int darkest(int[] cs){int best=cs[0];for(int c:cs)if(luma(c)<luma(best))best=c;return best;}
  static int mix(int a,int b,float t){
    return Color.argb(Math.round(Color.alpha(a)+(Color.alpha(b)-Color.alpha(a))*t),Math.round(Color.red(a)+(Color.red(b)-Color.red(a))*t),
      Math.round(Color.green(a)+(Color.green(b)-Color.green(a))*t),Math.round(Color.blue(a)+(Color.blue(b)-Color.blue(a))*t));
  }
}
