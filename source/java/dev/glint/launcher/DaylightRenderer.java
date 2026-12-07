package dev.glint.launcher;

import android.content.*;
import android.database.ContentObserver;
import android.graphics.*;
import android.hardware.*;
import android.os.*;
import android.provider.Settings;
import android.view.Choreographer;

/**
 * Glint 5 "Daylight": a soft lens light leak on OLED black, lit by {@link SunLight}.
 * One AGSL pass on hardware canvases (a single drawPaint); a cached, dithered bitmap of the same math elsewhere.
 * Used by {@link GlintWallpaper} (the live wallpaper) and {@link DaylightView} (in-window fallback).
 */
final class DaylightRenderer {

  // Coordinates are in screen heights (x 0…width/height, y 0…1, y down). Lighting is done in linear sRGB,
  // tone-mapped with a soft film shoulder, then dithered ±1/255 so gradients never band on the panel.
  // The Mac preview port (numpy) and renderStill() below mirror these constants; change all three together.
  static final String SHADER =
      "uniform float2 resolution;\n"
    + "uniform float2 tilt;\n"
    + "uniform float reveal;\n"
    + "uniform float seed;\n"
    + "uniform float grain;\n"
    + "uniform float exposure;\n"
    + "layout(color) uniform half4 keyColor;\n"
    + "layout(color) uniform half4 fillColor;\n"
    + "layout(color) uniform half4 shadowColor;\n"
    + "layout(color) uniform half4 accentColor;\n"
      // Weather (0…1 each) and a slow clock in seconds that drifts clouds and moves rain and snow.
    + "uniform float cloud;\n"
    + "uniform float rain;\n"
    + "uniform float snow;\n"
    + "uniform float fog;\n"
    + "uniform float storm;\n"
    + "uniform float clock;\n"
    + "uniform float elev;\n"
    + "float hash11(float x){ float p = fract(x * 0.1031); p *= p + 33.33; p *= p + p; return fract(p); }\n"
    + "float hash21(float2 x){ float3 p = fract(float3(x.xyx) * 0.1031); p += dot(p, p.yzx + 33.33); return fract((p.x + p.y) * p.z); }\n"
    + "float vnoise2(float2 x){ float2 i = floor(x); float2 f = x - i; f = f * f * (3.0 - 2.0 * f);\n"
    + "  return mix(mix(hash21(i), hash21(i + float2(1.0, 0.0)), f.x), mix(hash21(i + float2(0.0, 1.0)), hash21(i + float2(1.0, 1.0)), f.x), f.y); }\n"
    + "float fbm(float2 x){ return 0.55 * vnoise2(x) + 0.30 * vnoise2(x * 2.03 + 11.0) + 0.15 * vnoise2(x * 4.01 + 23.0); }\n"
      // Rain on the glass of a lens: thin slanted streaks in two depths, each column its own speed.
    + "float rainLayer(float2 p, float cols, float speed, float len, float seedOff){\n"
    + "  float x = p.x * cols + p.y * cols * 0.10;\n"
    + "  float id = floor(x); float h = hash11(id * 1.7 + seedOff); float on = step(0.55, hash11(id * 3.1 + seedOff + 5.0));\n"
    + "  float y = fract(p.y * (0.8 + 0.6 * h) - clock * speed * (0.8 + 0.5 * h) + h * 9.0);\n"
    + "  float body = smoothstep(0.0, 0.015, y) * (1.0 - smoothstep(0.015, len, y));\n"
    + "  float w = fract(x) - 0.5; return on * body * exp(-w * w / 0.0045);\n"
    + "}\n"
      // Snow: soft flakes drifting down and sideways.
    + "float snowLayer(float2 p, float scale, float speed, float seedOff){\n"
    + "  float2 q = p * scale + float2(sin(clock * 0.35 + p.y * 3.0) * 0.6, -clock * speed);\n"
    + "  float2 i = floor(q); float2 f = fract(q) - 0.5; float h = hash21(i + seedOff);\n"
    + "  float2 c = float2(hash21(i + 3.1 + seedOff), hash21(i + 7.7 + seedOff)) - 0.5;\n"
    + "  float r = length(f - c * 0.7); return step(0.45, h) * smoothstep(0.10, 0.02, r);\n"
    + "}\n"
    + "float vnoise(float x){ float i = floor(x); float f = x - i; f = f * f * (3.0 - 2.0 * f); return mix(hash11(i), hash11(i + 1.0), f); }\n"
    + "float luma(float3 c){ return dot(c, float3(0.2126, 0.7152, 0.0722)); }\n"
    + "half4 main(float2 fc){\n"
    + "  float3 K = float3(toLinearSrgb(keyColor.rgb));\n"
    + "  float3 F = float3(toLinearSrgb(fillColor.rgb));\n"
    + "  float3 S = float3(toLinearSrgb(shadowColor.rgb));\n"
    + "  float3 C = float3(toLinearSrgb(accentColor.rgb));\n"
    + "  float A = resolution.x / resolution.y;\n"
    + "  float2 p = fc / resolution.y;\n"
    + "  float dev = clamp(reveal, 0.0, 1.0);\n"
    + "  float spread = 0.42 + 0.58 * dev;\n"
    + "  float gain = 0.02 + 0.98 * dev * dev;\n"
      // Even out the palette's brightness (indigo night … pale noon) while keeping its order.
    + "  float3 Kn = K * (0.55 / (0.30 + luma(K)));\n"
    + "  float yf = luma(F);\n"
    + "  float3 Fn = max(float3(yf) + (F - float3(yf)) * 1.25, float3(0.0)) * (0.45 / (0.30 + yf));\n"
      // Key: a soft shaft entering from the upper left, falling down and to the right, with rays.
    + "  float2 k = float2(-0.040 + tilt.x * 0.022 - (1.0 - dev) * 0.07, 0.365 + tilt.y * 0.020);\n"
    + "  float ang = 0.40 + tilt.x * 0.035;\n"
    + "  float2 d = float2(cos(ang), sin(ang));\n"
    + "  float2 q = p - k;\n"
    + "  float u = dot(q, d);\n"
    + "  float v = q.y * d.x - q.x * d.y;\n"
    + "  float uu = max(u, 0.0);\n"
    + "  float s = v / ((0.036 + 0.34 * uu) * spread);\n"
    + "  float rays = 0.84 + 0.32 * vnoise(s * 2.3 + 7.0 + seed * 0.0021) * vnoise(s * 5.1 + 3.0 - seed * 0.0013);\n"
    + "  float shaft = exp(-s * s) * exp(-uu / (0.36 * spread)) * smoothstep(-0.10, 0.05, u) * rays;\n"
    + "  float halo = exp(-dot(q, q) / (0.19 * 0.19 * spread * spread));\n"
    + "  float core = exp(-(q.x * q.x) / (0.030 * 0.030 * spread) - (q.y * q.y) / (0.075 * 0.075 * spread));\n"
      // Fill: the bounce, low right. It sits deeper, so it parallaxes the other way.
    + "  float2 g = p - float2(A + 0.06 - tilt.x * 0.018, 0.99 - tilt.y * 0.014);\n"
    + "  float g2 = dot(g, g);\n"
    + "  float fill = exp(-g2 / (0.22 * 0.22 * spread * spread)) * 0.8 + exp(-g2 / (0.085 * 0.085)) * 0.3;\n"
      // Anamorphic streak through the key core.
    + "  float dy = p.y - (k.y + 0.008 + tilt.y * 0.006);\n"
    + "  float a1 = dy / 0.0015;\n"
    + "  float a2 = dy / 0.009;\n"
    + "  float sx = max(p.x - k.x, 0.0);\n"
    + "  float streak = (exp(-a1 * a1) * 0.6 + exp(-a2 * a2) * 0.4) * exp(-sx / ((0.22 + tilt.x * 0.03) * spread));\n"
      // Shadow tone: deep, low, never in the sky.
    + "  float shadowAmt = smoothstep(0.30, 1.0, p.y) * (0.35 + 0.65 * smoothstep(0.0, A, p.x));\n"
      // Overcast: the sun's shaft and core diffuse into a broad, soft glow and the streak dies away.
    + "  float diffuse = clamp(cloud, 0.0, 1.0);\n"
    + "  float wide = exp(-dot(q, q) / (0.48 * 0.48 * spread * spread));\n"
    + "  float3 lin = S * (shadowAmt * 0.40)\n"
    + "    + Kn * ((shaft * 0.30 * (1.0 - 0.80 * diffuse) + halo * 0.055 + core * 0.90 * (1.0 - 0.65 * diffuse) + wide * 0.10 * diffuse) * exposure)\n"
    + "    + Fn * (fill * 0.13 * exposure)\n"
    + "    + (Kn * 0.4 + C * 0.6) * (streak * 0.05 * dev * (1.0 - diffuse));\n"
      // A cloud deck drifting slowly across the top of the frame, lit by the same light.
    + "  float sky = 0.0; if ((diffuse > 0.0 || storm > 0.0) && p.y < 0.75) { float deck = fbm(float2(p.x * 1.4 + clock * 0.010, p.y * 3.2 - clock * 0.002) + seed * 0.0003);\n"
    + "  sky = (1.0 - smoothstep(0.05, 0.75, p.y)) * smoothstep(0.35, 0.85, deck); }\n"
    + "  float3 cloudTone = mix(float3(luma(Kn)), Kn, 0.35) * (0.25 + 0.75 * exposure) + float3(0.010, 0.011, 0.014);\n"
    + "  lin += cloudTone * sky * diffuse * 0.20;\n"
    + "  float y0 = luma(lin); lin = mix(lin, float3(y0), 0.55 * diffuse);\n"
      // Fog lifts the blacks to a cool grey and flattens contrast.
    + "  lin = mix(lin, float3(luma(lin)) * 0.85 + float3(0.020, 0.022, 0.026) * (0.4 + exposure), fog * 0.6);\n"
      // Rain and snow catch the light: brighter where the light falls, faintly visible even at night.
    + "  float3 catchLight = (Kn * (0.35 + 0.65 * exposure) + float3(0.05, 0.055, 0.065)) * (0.4 + 0.6 * (halo + wide + fill * 0.5));\n"
    + "  if (rain > 0.0) { float drops = rainLayer(p, 70.0, 1.30, 0.10, 1.0) * 0.55 + rainLayer(p * 1.7, 110.0, 1.85, 0.07, 9.0) * 0.30;\n"
    + "  lin += catchLight * drops * rain * 0.38; }\n"
    + "  if (snow > 0.0) { float flakes = snowLayer(p, 14.0, 0.18, 1.0) + snowLayer(p, 26.0, 0.11, 4.0) * 0.6;\n"
    + "  lin += catchLight * flakes * snow * 0.55; }\n"
      // A storm: rare, soft flashes of light across the deck.
    + "  if (storm > 0.0) { float flash = pow(max(0.0, sin(clock * 0.61) * sin(clock * 1.73 + 1.0) * sin(clock * 0.29 + 2.0)), 14.0);\n"
    + "  lin += float3(0.55, 0.58, 0.70) * flash * storm * (0.25 + 0.75 * sky) * 0.5; }\n"
      // Day: open sky. The light leak sits in a blue wash that grows with the sun's height (greyer under cloud).
    + "  float day = smoothstep(-4.0, 18.0, elev);\n"
    + "  float3 skyBlue = mix(float3(0.030, 0.075, 0.190), float3(0.050, 0.060, 0.070), diffuse);\n"
    + "  float wash = (1.0 - smoothstep(0.0, 1.05, p.y)) * (0.55 + 0.45 * smoothstep(0.0, A, p.x));\n"
    + "  lin += skyBlue * wash * day * 0.9 + Kn * wide * day * 0.05;\n"
      // Night: a few faint stars on clear nights, above the light and away from the clock.
    + "  float night = 1.0 - smoothstep(-14.0, -6.0, elev);\n"
    + "  if (night > 0.0 && diffuse < 1.0 && fog < 1.0) { float2 sg = p * 64.0; float2 si = floor(sg); float sh = hash21(si + 17.0);\n"
    + "  float2 sd = fract(sg) - 0.5 - (float2(hash21(si + 3.0), hash21(si + 9.0)) - 0.5) * 0.6;\n"
    + "  float star = step(0.965, sh) * smoothstep(0.09, 0.0, length(sd)) * (0.5 + 0.5 * hash21(si + 31.0));\n"
    + "  lin += float3(0.80, 0.85, 1.0) * star * night * (1.0 - diffuse) * (1.0 - fog) * smoothstep(0.92, 0.25, p.y) * 0.22; }\n"
    + "  lin *= gain;\n"
      // Graduated ND over the top (status bar, date, stack stay in shadow) and a gentle vignette.
    + "  float nd = 0.06 + 0.94 * smoothstep(0.14, 0.42, p.y);\n"
    + "  float2 c = fc / resolution - 0.5;\n"
    + "  float vig = 1.0 - 0.55 * smoothstep(0.30, 0.80, length(c * float2(0.9, 1.05)));\n"
    + "  lin *= nd * vig;\n"
    + "  lin = 1.0 - exp(-lin * 1.15);\n"
    + "  float3 col = float3(fromLinearSrgb(half3(lin)));\n"
      // Triangular dither, ±1/255, fading out on true black so OLED black stays off.
    + "  float2 o = fc + float2(fract(grain * 0.618034), fract(grain * 0.414214)) * 64.0;\n"
    + "  float n1 = fract(52.9829189 * fract(dot(o, float2(0.06711056, 0.00583715))));\n"
    + "  float n2 = fract(52.9829189 * fract(dot(o + float2(17.0, 41.0), float2(0.06711056, 0.00583715))));\n"
    + "  float dith = (n1 + n2 - 1.0) / 255.0 * smoothstep(0.0, 3.0 / 255.0, max(col.r, max(col.g, col.b)));\n"
    + "  return half4(half3(clamp(col + dith, 0.0, 1.0)), 1.0);\n"
    + "}\n";

  private RuntimeShader shader;private boolean shaderFailed;private RenderNode half;
  private final Paint paint=new Paint();
  private final Paint stillPaint=new Paint(Paint.FILTER_BITMAP_FLAG|Paint.DITHER_FLAG);
  private final RectF dst=new RectF();
  private Bitmap still;private int stillKey;
  private int frames;

  /**
   * Draws the scene filling (0,0)-(w,h).
   * @param tiltX,tiltY parallax in −1…1. @param reveal 0 = nearly black, light contracted; 1 = developed.
   * @param seed slow time seed (minutes are fine); it only drifts the rays.
   */
  void draw(Canvas c,int w,int h,SunLight.Light l,float tiltX,float tiltY,float reveal,float seed){
    if(w<=0||h<=0||l==null){c.drawColor(Color.BLACK);return;}
    if(Build.VERSION.SDK_INT>=33&&c.isHardwareAccelerated()&&!shaderFailed){
      try{
        if(shader==null)shader=program();
        configure(shader,w,h,l,tiltX,tiltY,reveal,seed);
        shader.setFloatUniform("grain",(frames++&1023)*1.37f);
        paint.setShader(shader);
        if(halfRes&&c instanceof RecordingCanvas){
          // The light is soft, so it's rendered into a half-resolution layer and scaled up when drawn: a quarter of
          // the GPU work per frame (it redraws at 120 Hz while the phone tilts) with no visible difference.
          int hw=(w+1)/2,hh=(h+1)/2;
          if(half==null){half=new RenderNode("daylight-half");half.setUseCompositingLayer(true,null);}
          half.setPosition(0,0,hw,hh);half.setPivotX(0);half.setPivotY(0);half.setScaleX(w/(float)hw);half.setScaleY(h/(float)hh);
          RecordingCanvas rc=half.beginRecording(hw,hh);
          try{rc.scale(hw/(float)w,hh/(float)h);rc.drawPaint(paint);}finally{half.endRecording();}
          ((RecordingCanvas)c).drawRenderNode(half);
          return;
        }
        c.drawPaint(paint);
        return;
      }catch(RuntimeException e){
        android.util.Log.w("Daylight","AGSL unavailable, using the still",e);
        shaderFailed=true;shader=null;paint.setShader(null);
      }
    }
    drawStill(c,w,h,l,tiltX,tiltY,reveal,seed);
  }

  private static RuntimeShader program;
  /**
   * The one compiled Daylight program in this process. The in-window light, the glass (which evaluates it behind every
   * pane) and the wallpaper all record from it: a draw keeps a copy of the uniforms it was recorded with, so sharing
   * never mixes their values, and the SkSL is compiled once instead of once per user.
   */
  static RuntimeShader program(){
    if(program==null){long t0=System.nanoTime();program=new RuntimeShader(SHADER);LiquidGlass.perfCompile("daylight",t0);}
    return program;
  }
  // setColorUniform allocates a Color and a float[] per call, so the palette is set only when it changes.
  private static RuntimeShader coloured;private static int cKey,cFill,cShadow,cAccent;

  /** Sets every uniform of a Daylight shader; Liquid Glass uses this to evaluate the same light behind the glass. */
  static void configure(RuntimeShader s,int w,int h,SunLight.Light l,float tiltX,float tiltY,float reveal,float seed){
    s.setFloatUniform("resolution",w,h);
    s.setFloatUniform("tilt",clamp(tiltX,-1,1),clamp(tiltY,-1,1));
    s.setFloatUniform("reveal",clamp(reveal,0,1));
    s.setFloatUniform("seed",seed%10000f);
    s.setFloatUniform("grain",0f);
    s.setFloatUniform("exposure",l.exposure);
    if(s!=coloured||cKey!=l.key||cFill!=l.fill||cShadow!=l.shadow||cAccent!=l.accent){
      s.setColorUniform("keyColor",l.key);
      s.setColorUniform("fillColor",l.fill);
      s.setColorUniform("shadowColor",l.shadow);
      s.setColorUniform("accentColor",l.accent);
      coloured=s;cKey=l.key;cFill=l.fill;cShadow=l.shadow;cAccent=l.accent;
    }
    s.setFloatUniform("cloud",wCloud);s.setFloatUniform("rain",wRain);s.setFloatUniform("snow",wSnow);
    s.setFloatUniform("fog",wFog);s.setFloatUniform("storm",wStorm);s.setFloatUniform("clock",clock);s.setFloatUniform("elev",l.elevation);
  }

  // ---- Weather: set from WeatherFeed, read by every Daylight shader (wallpaper, in-window view, Liquid Glass) ----
  static volatile float wCloud,wRain,wSnow,wFog,wStorm,clock;
  static void weather(WeatherFeed.Now n){
    if(n==null||!n.valid()){wCloud=wRain=wSnow=wFog=wStorm=0;return;}
    wCloud=n.cloud;wRain=n.rain;wSnow=n.snow;wFog=n.fog;wStorm=n.storm;
  }
  /** Rain, snow, storms and heavier cloud move; clear skies and light cloud stay still (no frames spent). */
  static boolean animatedWeather(){return wRain>0.01f||wSnow>0.01f||wStorm>0.01f||wCloud>0.5f;}
  static void tickClock(){clock=(android.os.SystemClock.uptimeMillis()%3_600_000L)/1000f;}
  static boolean halfRes=true;   // tests compare full and half resolution
  void release(){shader=null;paint.setShader(null);if(half!=null){half.discardDisplayList();half=null;}if(still!=null){still.recycle();still=null;}}   // the shared program stays compiled

  // ---- Software fallback: the same math, rendered once per light into a small dithered bitmap ----
  // Reveal becomes paint alpha and tilt becomes a translation, so animation frames stay cheap.

  private void drawStill(Canvas c,int w,int h,SunLight.Light l,float tx,float ty,float reveal,float seed){
    float m=0.03f*h;
    int key=((((w*31+h)*31+l.key)*31+l.fill)*31+l.shadow)*31+l.accent;key=key*31+Float.floatToIntBits(l.exposure);
    if(still==null||stillKey!=key){
      if(still!=null)still.recycle();
      still=renderStill(w,h,m,l,seed);stillKey=key;
    }
    c.drawColor(Color.BLACK);
    float dev=clamp(reveal,0,1),gain=0.02f+0.98f*dev*dev;
    stillPaint.setAlpha(Math.round(255*(float)Math.pow(gain,1/2.2)));
    float dx=clamp(tx,-1,1)*0.022f*h,dy=clamp(ty,-1,1)*0.020f*h;
    dst.set(-m+dx,-m+dy,w+m+dx,h+m+dy);
    c.drawBitmap(still,null,dst,stillPaint);
  }

  private static Bitmap renderStill(int w,int h,float m,SunLight.Light l,float seed){
    float scale=Math.min(1f,360f/(w+2*m));
    int bw=Math.max(1,Math.round((w+2*m)*scale)),bh=Math.max(1,Math.round((h+2*m)*scale));
    float[] K=lin(l.key),F=lin(l.fill),S=lin(l.shadow),C=lin(l.accent);
    float ex=l.exposure,A=w/(float)h;
    float kn=0.55f/(0.30f+luma(K)),yf=luma(F),fn=0.45f/(0.30f+yf);
    float[] Kn=new float[3],Fn=new float[3],St=new float[3];
    for(int i=0;i<3;i++){Kn[i]=K[i]*kn;Fn[i]=Math.max(0,yf+(F[i]-yf)*1.25f)*fn;St[i]=Kn[i]*0.4f+C[i]*0.6f;}
    float kx=-0.040f,ky=0.365f,ang=0.40f,cx=(float)Math.cos(ang),cy=(float)Math.sin(ang);
    float fx0=A+0.06f,fy0=0.99f,sy=ky+0.008f;
    float[] table=new float[4097];for(int i=0;i<=4096;i++)table[i]=fromLin((i/4096f)*(i/4096f));
    int[] px=new int[bw*bh];float[] lin=new float[3];
    for(int j=0;j<bh;j++){
      float fy=(j+0.5f)/scale-m,py=fy/h;
      float nd=0.06f+0.94f*smooth(0.14f,0.42f,py);
      float a1=(py-sy)/0.0015f,a2=(py-sy)/0.009f,streakY=(float)Math.exp(-a1*a1)*0.6f+(float)Math.exp(-a2*a2)*0.4f;
      float shadowY=smooth(0.30f,1f,py),uy=fy/h-0.5f;
      for(int i=0;i<bw;i++){
        float fx=(i+0.5f)/scale-m,pxn=fx/h;
        float qx=pxn-kx,qy=py-ky,u=qx*cx+qy*cy,v=qy*cx-qx*cy,uu=Math.max(u,0);
        float s=v/(0.036f+0.34f*uu);
        float rays=0.84f+0.32f*vnoise(s*2.3f+7f+seed*0.0021f)*vnoise(s*5.1f+3f-seed*0.0013f);
        float shaft=(float)(Math.exp(-s*s)*Math.exp(-uu/0.36f))*smooth(-0.10f,0.05f,u)*rays;
        float halo=(float)Math.exp(-(qx*qx+qy*qy)/(0.19f*0.19f));
        float core=(float)Math.exp(-(qx*qx)/(0.030f*0.030f)-(qy*qy)/(0.075f*0.075f));
        float gx=pxn-fx0,gy=py-fy0,g2=gx*gx+gy*gy;
        float fill=(float)(Math.exp(-g2/(0.22f*0.22f))*0.8+Math.exp(-g2/(0.085f*0.085f))*0.3);
        float streak=streakY*(float)Math.exp(-Math.max(pxn-kx,0)/0.22f);
        float shadowAmt=shadowY*(0.35f+0.65f*smooth(0,A,pxn));
        float ux=fx/w-0.5f,vig=1f-0.55f*smooth(0.30f,0.80f,(float)Math.sqrt(ux*0.9f*ux*0.9f+uy*1.05f*uy*1.05f));
        float kw=(shaft*0.30f+halo*0.055f+core*0.90f)*ex,fw=fill*0.13f*ex,sw=streak*0.05f,mul=nd*vig;
        float n1=fract(52.9829189f*fract(0.06711056f*i+0.00583715f*j));
        float n2=fract(52.9829189f*fract(0.06711056f*(i+17)+0.00583715f*(j+41)));
        int argb=0xFF000000;float max=0;
        for(int ch=0;ch<3;ch++){
          float x=(S[ch]*shadowAmt*0.40f+Kn[ch]*kw+Fn[ch]*fw+St[ch]*sw)*mul;
          x=1f-(float)Math.exp(-x*1.15f);
          float t=(float)Math.sqrt(Math.max(0,Math.min(1,x)))*4096f;int ti=Math.min(4095,(int)t);
          lin[ch]=table[ti]+(table[ti+1]-table[ti])*(t-ti);max=Math.max(max,lin[ch]);
        }
        float dith=(n1+n2-1f)/255f*smooth(0,3f/255f,max);
        for(int ch=0;ch<3;ch++){int b=Math.round(clamp(lin[ch]+dith,0,1)*255f);argb|=b<<(16-8*ch);}
        px[j*bw+i]=argb;
      }
    }
    Bitmap b=Bitmap.createBitmap(bw,bh,Bitmap.Config.ARGB_8888);
    b.setPixels(px,0,bw,0,0,bw,bh);
    return b;
  }

  static float clamp(float v,float a,float b){return v<a?a:v>b?b:v;}
  static float fract(float x){return x-(float)Math.floor(x);}
  static float smooth(float a,float b,float x){float t=clamp((x-a)/(b-a),0,1);return t*t*(3-2*t);}
  static float hash11(float p){p=fract(p*0.1031f);p*=p+33.33f;p*=p+p;return fract(p);}
  static float vnoise(float x){float i=(float)Math.floor(x),f=x-i;f=f*f*(3-2*f);return hash11(i)+(hash11(i+1)-hash11(i))*f;}
  static float luma(float[] c){return c[0]*0.2126f+c[1]*0.7152f+c[2]*0.0722f;}
  static float[] lin(int color){return new float[]{toLin(Color.red(color)),toLin(Color.green(color)),toLin(Color.blue(color))};}
  static float toLin(int v){float c=v/255f;return c<=0.04045f?c/12.92f:(float)Math.pow((c+0.055f)/1.055f,2.4);}
  static float fromLin(float c){return c<=0.0031308f?c*12.92f:1.055f*(float)Math.pow(c,1/2.4)-0.055f;}

  /** Colours for the system (Material You / One UI palette): dark, but keeping the light's hue. */
  static android.app.WallpaperColors colors(SunLight.Light l){
    return new android.app.WallpaperColors(Color.valueOf(scale(l.key,0.72f)),Color.valueOf(scale(l.fill,0.60f)),Color.valueOf(l.shadow),
        android.app.WallpaperColors.HINT_SUPPORTS_DARK_THEME);
  }
  static int scale(int c,float f){return Color.rgb(Math.round(Color.red(c)*f),Math.round(Color.green(c)*f),Math.round(Color.blue(c)*f));}

  /** Reduced Motion, battery saver, or animations switched off in Developer options. */
  static boolean motionAllowed(Context c){return motionAllowed(c,true);}
  /**
   * {@code otherProcess}: the wallpaper's process must re-read the launcher's preferences file (MODE_MULTI_PROCESS stats
   * it on every call); the launcher's own process already sees its writes.
   */
  static boolean motionAllowed(Context c,boolean otherProcess){
    float scale=Settings.Global.getFloat(c.getContentResolver(),Settings.Global.ANIMATOR_DURATION_SCALE,1f);
    PowerManager pm=c.getSystemService(PowerManager.class);
    return scale!=0f&&!(pm!=null&&pm.isPowerSaveMode())&&!c.getSharedPreferences("appearance",otherProcess?Context.MODE_MULTI_PROCESS:0).getBoolean("reduce_motion",false);
  }

  /**
   * The driver of a Daylight light: the exposure ramp, the tilt sensor (low-passed, slowly re-centred, deadbanded), the
   * once-a-minute sun tick and the 120 Hz request. Everything runs on the main thread. Nothing ticks while idle.
   *
   * The wallpaper engine owns one ({@link #Motion(Context,Host)}). In the launcher's own process, Home's in-window light
   * and Home's glass {@link #follow follow} one shared driver: one sensor listener instead of two, and the light behind
   * the glass can never drift from the light around it, because both read the same tilt, reveal and clock.
   */
  static final class Motion implements SensorEventListener,Choreographer.FrameCallback {
    interface Host{void frame();void fast(boolean on);void minute();}
    static final long REVEAL_NS=900_000_000L;
    // The light follows a tilt only once it has moved DEADBAND (after TILT_GAIN: about 0.8 degrees of phone, under 2 px
    // of light), then settles to within REST and the loop stops. Hand tremor alone no longer re-shades every glass.
    static final float BLOOM_FROM=0.55f,DEADBAND=0.035f,REST=0.01f,TILT_GAIN=2.6f;
    // SENSOR_DELAY_GAME. The light eases toward the sensor every frame, so 50 samples a second move it as smoothly as 120.
    static final int SENSOR_US=20_000;

    final boolean animateWeather;boolean allowed,waitingForWeather;
    final Context context;final Host host;final Handler handler=new Handler(Looper.getMainLooper());
    final SensorManager sensors;final Sensor rotation;final float[] matrix=new float[9];
    float tiltX,tiltY,reveal=1f;
    private float targetX,targetY,drawnX,drawnY,gx,gy,baseX,baseY,revealFrom;
    private long revealStart=-1,lastSensor,lastFrame;
    private boolean active,listening,looping,watching,primed,released,fastNow,following,concealed;private long lastAmbient;
    // A follower reads its driver's light; a shared driver hands each frame to the followers that are showing.
    private final Motion driver;private final java.util.ArrayList<java.lang.ref.WeakReference<Motion>> members;
    private float shownX,shownY,shownReveal=1f;
    private static Motion home;

    private final WeatherFeed.Listener weatherListener=n->onWeather();
    private void onWeather(){if(active){emit(false);if(allowed)startLoop();}}

    private final BroadcastReceiver receiver=new BroadcastReceiver(){@Override public void onReceive(Context c,Intent i){
      String a=i.getAction();
      if(Intent.ACTION_TIME_CHANGED.equals(a)||Intent.ACTION_TIMEZONE_CHANGED.equals(a)){SunLight.forget();emitMinute();}else update();
    }};
    private final SharedPreferences prefs;
    private final SharedPreferences.OnSharedPreferenceChangeListener prefsListener=(p,k)->{if("reduce_motion".equals(k))update();};
    private final ContentObserver scaleObserver;
    private final Runnable minute=new Runnable(){@Override public void run(){if(!active)return;emitMinute();scheduleMinute();}};
    private final Runnable sleepSafety=()->{if(active&&reveal<1f&&revealStart<0)reveal();};
    // Registering the receiver, observer and sensor are binder calls: they wait until the first frame back is out.
    private final Runnable attach=()->{if(active){watch();update();}};
    private final Choreographer.FrameCallback afterFrame=t->handler.post(attach);
    private boolean allowed(){return motionAllowed(context,members==null);}

    Motion(Context c,Host host){this(c,host,true);}
    Motion(Context c,Host host,boolean animateWeather){this(c,host,animateWeather,null);}
    private Motion(Context c,Host host,boolean animateWeather,Motion driver){
      context=c;this.host=host;this.animateWeather=animateWeather;this.driver=driver;
      members=host==null?new java.util.ArrayList<>():null;
      if(driver!=null){sensors=null;rotation=null;prefs=null;scaleObserver=null;return;}
      sensors=c.getSystemService(SensorManager.class);
      rotation=sensors==null?null:sensors.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
      prefs=c.getSharedPreferences("appearance",0);
      scaleObserver=new ContentObserver(handler){@Override public void onChange(boolean self){update();}};
    }

    /**
     * A light that follows this process's shared driver (Home's in-window light and Home's glass). Main thread only.
     * The driver keeps followers weakly; each owner keeps its own follower.
     */
    static Motion follow(Context c,Host host,boolean animateWeather){
      if(home==null)home=new Motion(c.getApplicationContext(),null,true,null);
      Motion m=new Motion(c,host,animateWeather,home);
      home.members.add(new java.lang.ref.WeakReference<>(m));
      return m;
    }

    /** Visible and allowed to listen. Sensors, minute tick and receivers exist only while active. */
    void setActive(boolean on){
      if(released)on=false;
      if(driver!=null){
        if(on==active){if(on)driver.update();return;}
        active=on;
        if(!on&&fastNow){fastNow=false;host.fast(false);}
        driver.refresh();
        // Joining picks up the light as it is now (a finished bloom, the current tilt) in the same frame: never a ramp.
        if(on){copy();if(shownX!=tiltX||shownY!=tiltY||shownReveal!=reveal)show();if(driver.fastNow){fastNow=true;host.fast(true);}}
        return;
      }
      if(on==active){if(on)update();return;}
      active=on;
      if(on){
        DaylightRenderer.weather(WeatherFeed.get(context));   // in memory once parsed: the first frame shows today's sky
        update();scheduleMinute();   // settles the light now if motion is off; the sensor itself waits for attach
        if(reveal<1f)reveal();
        Choreographer.getInstance().postFrameCallback(afterFrame);
      }else{
        Choreographer.getInstance().removeFrameCallback(afterFrame);handler.removeCallbacks(attach);
        unwatch();listen(false);
        handler.removeCallbacks(minute);handler.removeCallbacks(sleepSafety);
        stopLoop();following=false;primed=false;
        // Leaving finishes any bloom, so a return is lit at once instead of blooming again from 0.55. Tilt is kept (and
        // the sensor re-primes around it) so the light neither jumps nor re-settles when it comes back. Only a light
        // concealed for sleep stays dark, so the next wake still develops.
        revealStart=-1;if(!concealed)reveal=1f;
      }
    }
    /** Shared driver: active while any follower is. */
    private void refresh(){
      boolean any=false;
      for(int i=members.size()-1;i>=0;i--){Motion m=members.get(i).get();if(m==null){members.remove(i);continue;}if(m.active)any=true;}
      setActive(any);
    }

    /** Wake, unlock or launcher request: develop from dark after sleep; a gentle bloom if already lit. */
    void reveal(){
      if(driver!=null){driver.reveal();return;}
      if(released)return;
      if(!allowed()){boolean change=reveal<1f;reveal=1f;revealStart=-1;concealed=false;if(change)emit(true);return;}
      if(revealStart>=0||!active)return;   // already developing; or it develops when it becomes visible
      revealFrom=Math.min(reveal,BLOOM_FROM);reveal=revealFrom;revealStart=0;concealed=false;
      emit(true);startLoop();
    }

    /**
     * Going to sleep: draw the undeveloped frame now, so the next wake starts dark instead of flashing. The caller decides
     * whether this light was the one on screen (GlintWallpaper); a later return that isn't a wake calls {@link #lit()}.
     */
    void conceal(){
      if(driver!=null){driver.conceal();return;}
      if(released||!allowed())return;
      revealStart=-1;reveal=0f;concealed=true;emit(true);
      handler.removeCallbacks(sleepSafety);handler.postDelayed(sleepSafety,2500);
    }

    /** Shown again without a wake or an unlock (back from an app): the light is fully developed at once. */
    void lit(){
      if(driver!=null){driver.lit();return;}
      if(reveal>=1f&&revealStart<0&&!concealed)return;
      reveal=1f;revealStart=-1;concealed=false;handler.removeCallbacks(sleepSafety);
      if(active)emit(true);
    }

    void release(){setActive(false);released=true;}

    private void watch(){
      if(watching)return;
      IntentFilter f=new IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED);
      f.addAction(Intent.ACTION_TIME_CHANGED);f.addAction(Intent.ACTION_TIMEZONE_CHANGED);
      context.registerReceiver(receiver,f,Context.RECEIVER_NOT_EXPORTED);
      prefs.registerOnSharedPreferenceChangeListener(prefsListener);
      context.getContentResolver().registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),false,scaleObserver);
      WeatherFeed.listen(weatherListener);
      watching=true;
    }
    private void unwatch(){
      if(!watching)return;watching=false;
      try{context.unregisterReceiver(receiver);}catch(IllegalArgumentException ignored){}
      prefs.unregisterOnSharedPreferenceChangeListener(prefsListener);
      context.getContentResolver().unregisterContentObserver(scaleObserver);
      WeatherFeed.unlisten(weatherListener);
    }

    /** Re-reads Reduced Motion / battery saver; parks the light and finishes any ramp when motion is off. */
    private void update(){
      allowed=active&&allowed();
      listen(allowed&&watching);
      if(allowed&&weatherShown()&&animatedWeather()&&!looping)startLoop();
      if(!allowed&&active){
        boolean change=reveal<1f||tiltX!=0||tiltY!=0;
        reveal=1f;revealStart=-1;concealed=false;tiltX=tiltY=targetX=targetY=drawnX=drawnY=0;following=false;
        stopLoop();if(change)emit(true);
      }
    }

    private void listen(boolean on){
      if(rotation==null||on==listening)return;
      listening=on;
      if(on){primed=false;sensors.registerListener(this,rotation,SENSOR_US,handler);}
      else sensors.unregisterListener(this);
    }

    private void scheduleMinute(){
      handler.removeCallbacks(minute);
      handler.postDelayed(minute,60_000-System.currentTimeMillis()%60_000+250);
    }

    // ---- Handing frames to the host, or to every follower that's showing ----
    /** A follower takes its driver's light. */
    private void copy(){tiltX=driver.tiltX;tiltY=driver.tiltY;reveal=driver.reveal;}
    private void show(){shownX=tiltX;shownY=tiltY;shownReveal=reveal;host.frame();}
    /** {@code light}: tilt or reveal moved (every follower redraws); otherwise only the weather moved (glass keeps still). */
    private void emit(boolean light){
      LiquidGlass.lightFrames++;
      if(members==null){host.frame();return;}
      for(int i=members.size()-1;i>=0;i--){
        Motion m=members.get(i).get();if(m==null){members.remove(i);continue;}
        if(m.active&&(light||m.animateWeather)){m.copy();m.show();}
      }
    }
    private void emitMinute(){
      if(members==null){host.minute();return;}
      for(int i=members.size()-1;i>=0;i--){Motion m=members.get(i).get();if(m!=null&&m.active)m.host.minute();}
    }
    /** Whether anything showing this light animates weather (the glass doesn't; the in-window light and wallpaper do). */
    private boolean weatherShown(){
      if(members==null)return animateWeather;
      for(int i=members.size()-1;i>=0;i--){Motion m=members.get(i).get();if(m!=null&&m.active&&m.animateWeather)return true;}
      return false;
    }

    @Override public void onSensorChanged(SensorEvent e){
      if(!active)return;
      LiquidGlass.sensorEvents++;LiquidGlass.perf();
      SensorManager.getRotationMatrixFromVector(matrix,e.values);
      float x=matrix[6],y=matrix[7];    // world "up" seen in device axes
      float dt=lastSensor==0?0.02f:clamp((e.timestamp-lastSensor)/1e9f,0.001f,0.2f);lastSensor=e.timestamp;
      // Prime around the light as it was last drawn: however the phone moved while away, coming back neither jumps
      // the light nor eases it anywhere. The slow re-centre below brings it home from there.
      if(!primed){gx=x;gy=y;baseX=x+tiltX/TILT_GAIN;baseY=y-tiltY/TILT_GAIN;targetX=drawnX=tiltX;targetY=drawnY=tiltY;primed=true;return;}
      float lp=1f-(float)Math.exp(-dt/0.08f),rc=1f-(float)Math.exp(-dt/2.5f);
      gx+=(x-gx)*lp;gy+=(y-gy)*lp;
      baseX+=(gx-baseX)*rc;baseY+=(gy-baseY)*rc;     // slowly re-centre on however the phone is held
      targetX=clamp(-(gx-baseX)*TILT_GAIN,-1,1);
      targetY=clamp((gy-baseY)*TILT_GAIN,-1,1);
      if(!following&&(Math.abs(targetX-drawnX)>DEADBAND||Math.abs(targetY-drawnY)>DEADBAND)){following=true;startLoop();}
    }
    @Override public void onAccuracyChanged(Sensor s,int a){}

    private void startLoop(){
      if(!active||!allowed)return;
      if(waitingForWeather){Choreographer.getInstance().removeFrameCallback(this);waitingForWeather=false;}
      else if(looping)return;
      looping=true;lastFrame=0;
      Choreographer.getInstance().postFrameCallback(this);
    }
    private void stopLoop(){
      if(!looping)return;
      looping=false;waitingForWeather=false;Choreographer.getInstance().removeFrameCallback(this);fast(false);
    }
    /** 120 Hz only for tilt and reveal; weather alone runs at a calm 30 frames a second. */
    private void fast(boolean on){
      if(on==fastNow)return;fastNow=on;
      if(members==null){host.fast(on);return;}
      for(int i=members.size()-1;i>=0;i--){Motion m=members.get(i).get();if(m!=null&&m.active&&m.fastNow!=on){m.fastNow=on;m.host.fast(on);}}
    }

    @Override public void doFrame(long now){
      if(!looping)return;
      waitingForWeather=false;
      if(!active){stopLoop();return;}
      float dt=lastFrame==0?1/120f:clamp((now-lastFrame)/1e9f,0.001f,0.05f);lastFrame=now;
      boolean draw=false,more=false;
      if(revealStart>=0){
        if(revealStart==0)revealStart=now;
        float t=clamp((now-revealStart)/(float)REVEAL_NS,0,1),ease=1-(1-t)*(1-t)*(1-t);
        reveal=revealFrom+(1-revealFrom)*ease;draw=true;
        if(t>=1){reveal=1f;revealStart=-1;}else more=true;
      }
      // The light eases toward the tilt only while following one past the deadband, and stops within REST of it; so a
      // loop running for the reveal or for rain never turns sensor noise into glass re-shades.
      if(following){
        float k=1f-(float)Math.exp(-dt/0.12f);
        tiltX+=(targetX-tiltX)*k;tiltY+=(targetY-tiltY)*k;
        if(Math.abs(targetX-tiltX)>REST||Math.abs(targetY-tiltY)>REST)more=true;else following=false;
      }
      boolean light=draw||Math.abs(tiltX-drawnX)>0.004f||Math.abs(tiltY-drawnY)>0.004f;
      draw=light;
      fast(more||draw);
      // Sensor noise below the visible tilt threshold must not promote slow cloud drift to display rate.
      boolean ambient=weatherShown()&&animatedWeather();
      long every=wRain>0.01f||wSnow>0.01f||wStorm>0.01f?33_000_000L:50_000_000L;
      if(ambient&&now-lastAmbient>=every){lastAmbient=now;draw=true;}
      if(draw){if(light){drawnX=tiltX;drawnY=tiltY;}tickClock();emit(light);}
      if(more)Choreographer.getInstance().postFrameCallback(this);
      else if(ambient){
        waitingForWeather=true;
        long delay=Math.max(0,(lastAmbient+every-System.nanoTime())/1_000_000L);
        Choreographer.getInstance().postFrameCallbackDelayed(this,delay);
      }
      else{looping=false;fast(false);}
    }
  }
}
