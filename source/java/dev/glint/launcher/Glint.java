package dev.glint.launcher;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;
import android.util.TypedValue;
import android.view.*;
import android.widget.TextView;

/** Glint 5 "Daylight" design tokens: Inter variable type, ink levels, glass surfaces and status colours. */
final class Glint {
  private Glint(){}

  // Ink: white at three emphasis levels, on OLED black and smoked glass. Solid, not see-through: over glass that shows a
  // photo, translucent white takes on the picture's colour (green words over a green lawn). INK4 stays translucent: it
  // is only for chevrons, hairlines and disabled marks.
  static final int INK=0xFFFFFFFF, INK2=0xFFD6D6DB, INK3=0xFFB0B0B6, INK4=0x4DFFFFFF;
  // Truth colours. Reserved for data state; never decorative.
  static final int LIVE=0xFF4BE38A, SYNCED=0xFF6EB6FF, SAVED=0x99FFFFFF, UNAVAILABLE=0xFFFFB547, ALERT=0xFFFF5D6F;
  /** Tint over card glass, so white text stays legible over the brightest daylight. */
  static final int CARD_TINT=0x5C101014;
  static final int GLASS=0x17FFFFFF, GLASS_STRONG=0x24FFFFFF, SHEET=0xF21A1A20, SCRIM=0x66000000;

  private static Typeface inter;
  static Typeface inter(Context c){
    if(inter==null){
      try{inter=c.getResources().getFont(R.font.inter);}catch(Exception e){inter=Typeface.create("sans-serif",Typeface.NORMAL);}
    }
    return inter;
  }

  /** Optical size follows point size, like the platform type on iPhone. */
  static String axes(float sp,int weight){
    float opsz=Math.max(14,Math.min(32,sp*1.05f));
    return "'wght' "+weight+", 'opsz' "+Math.round(opsz);
  }

  static TextView text(Context c,String s,float sp,int weight,int color){
    TextView t=new TextView(c);
    t.setText(s);
    style(t,sp,weight,color);
    return t;
  }

  static void style(TextView t,float sp,int weight,int color){
    t.setTypeface(inter(t.getContext()));
    t.setTextSize(TypedValue.COMPLEX_UNIT_SP,sp);
    t.setFontVariationSettings(axes(sp,weight));
    t.setTextColor(color);
    // Light words carry a soft shadow, as on iPhone's clear widgets: on clear glass over a bright photo it keeps them
    // readable without darkening the glass. On dark sheets it can't be seen; dark words never get one.
    if(Color.alpha(color)>0x80&&(0.2126f*Color.red(color)+0.7152f*Color.green(color)+0.0722f*Color.blue(color))/255f>0.55f)
      t.setShadowLayer(dp(t.getContext(),2.5f),0,dp(t.getContext(),0.5f),0x6B000000);
    else t.setShadowLayer(0,0,0,0);
    t.setIncludeFontPadding(false);
    // Tight tracking at display sizes, neutral at text sizes, open for tiny caps.
    t.setLetterSpacing(sp>=28?-0.025f:sp>=18?-0.012f:sp<=11?0.01f:-0.003f);
    t.setFontFeatureSettings("'kern', 'ss01' 0");
    t.setBreakStrategy(android.text.Layout.BREAK_STRATEGY_BALANCED);t.setHyphenationFrequency(android.text.Layout.HYPHENATION_FREQUENCY_NONE);
  }

  /** Tabular figures so times and countdowns never wobble while ticking. */
  static TextView numerals(TextView t){t.setFontFeatureSettings("'tnum', 'kern'");return t;}

  static TextView caps(Context c,String s,int color){
    TextView t=text(c,s.toUpperCase(java.util.Locale.US),11,620,color);
    t.setLetterSpacing(0.07f);
    return t;
  }

  static float clamp(float v,float lo,float hi){return v<lo?lo:v>hi?hi:v;}

  /**
   * A colour lifted toward white until it reads on dark glass over any wallpaper (about 4.5:1 or better), keeping its
   * hue: a deep blue weekday at dawn becomes a pale blue rather than disappearing into a green photo.
   */
  static int legible(int color){
    int a=Color.alpha(color);float r=Color.red(color)/255f,g=Color.green(color)/255f,b=Color.blue(color)/255f;
    for(int i=0;i<12&&luminance(r,g,b)<0.42f;i++){r+=(1-r)*0.18f;g+=(1-g)*0.18f;b+=(1-b)*0.18f;}
    return Color.argb(a==0?255:a,Math.round(r*255),Math.round(g*255),Math.round(b*255));
  }
  private static float luminance(float r,float g,float b){return 0.2126f*lin(r)+0.7152f*lin(g)+0.0722f*lin(b);}
  private static float lin(float v){return v<=0.04045f?v/12.92f:(float)Math.pow((v+0.055f)/1.055f,2.4f);}
  static int dp(Context c,float v){return Math.round(v*c.getResources().getDisplayMetrics().density);}

  /**
   * A button that sits straight on the wallpaper (the edit bar's): smoked glass, so its words and glyphs read on any
   * picture. A white fill there would wash out over a bright one.
   */
  static Drawable onWallpaper(Context c,float radiusDp){return new GlassDrawable(c,radiusDp,0x66141416);}

  /** Smoked glass: translucent fill and a rim that catches light from above. */
  static Drawable glass(Context c,float radiusDp,int fill){
    return new GlassDrawable(c,radiusDp,fill);
  }

  static final class GlassDrawable extends Drawable {
    final Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG), rim=new Paint(Paint.ANTI_ALIAS_FLAG), sheen=new Paint(Paint.ANTI_ALIAS_FLAG);
    final float radius, stroke;final RectF r=new RectF();Path path=new Path();
    float light=0;   // −1…1 horizontal light position from the tilt sensor
    GlassDrawable(Context c,float radiusDp,int color){
      radius=radiusDp*c.getResources().getDisplayMetrics().density;
      stroke=Math.max(1,c.getResources().getDisplayMetrics().density*0.6f);
      fill.setColor(color);
      rim.setStyle(Paint.Style.STROKE);rim.setStrokeWidth(stroke);
    }
    void light(float x){if(Math.abs(x-light)>0.01f){light=x;onBoundsChange(getBounds());invalidateSelf();}}
    @Override protected void onBoundsChange(Rect b){
      r.set(b);path=Squircle.path(r,radius);
      rim.setShader(new LinearGradient(0,b.top,0,b.bottom,new int[]{0x42FFFFFF,0x12FFFFFF,0x08FFFFFF},new float[]{0,.35f,1},Shader.TileMode.CLAMP));
      float cx=b.left+b.width()*(0.5f+light*0.35f);
      sheen.setShader(new RadialGradient(cx,b.top,Math.max(1,b.width()*0.75f),new int[]{0x14FFFFFF,0x00FFFFFF},null,Shader.TileMode.CLAMP));
    }
    @Override public void draw(Canvas c){
      c.drawPath(path,fill);
      c.drawPath(path,sheen);
      RectF inset=new RectF(r);inset.inset(stroke/2,stroke/2);
      c.drawPath(Squircle.path(inset,radius-stroke/2),rim);
    }
    @Override public void getOutline(Outline o){o.setPath(path);}
    @Override public void setAlpha(int a){fill.setAlpha(a);invalidateSelf();}
    @Override public void setColorFilter(ColorFilter f){fill.setColorFilter(f);}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
  }

  /** A small capsule state badge: coloured dot and words, so state is never colour-only. */
  static TextView badge(Context c,String words,int dot){
    TextView t=text(c,words,11,560,INK2);
    Drawable d=new Drawable(){
      final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
      {p.setColor(dot);}
      @Override public void draw(Canvas canvas){Rect b=getBounds();canvas.drawCircle(b.exactCenterX(),b.exactCenterY(),b.width()/2f,p);}
      @Override public void setAlpha(int a){p.setAlpha(a);}
      @Override public void setColorFilter(ColorFilter f){}
      @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    };
    int s=dp(c,6);d.setBounds(0,0,s,s);
    t.setCompoundDrawables(d,null,null,null);t.setCompoundDrawablePadding(dp(c,6));
    t.setGravity(Gravity.CENTER_VERTICAL);
    return t;
  }
}
