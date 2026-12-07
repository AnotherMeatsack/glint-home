package dev.glint.launcher;

import android.content.Context;
import android.graphics.*;
import android.os.Build;
import android.view.View;
import java.util.Random;

/**
 * The Weather app's full-screen sky: colour by condition and by the real sun at that place and time, drifting
 * two-depth clouds, sun or moon glow, twinkling stars, fog, falling rain and snow in three depths, and lightning.
 *
 * The gradient, glow, stars, clouds and fog are one AGSL pass rendered at half resolution (they are soft) and scaled
 * up; rain, snow and lightning are drawn on top at full resolution. Particle positions are pure functions of a clock,
 * so nothing is stored or allocated per frame. The look eases toward its target, so paging and scrubbing through
 * hours blend the sky instead of cutting. It animates only while active and visible; with Reduce Motion it is still.
 */
final class WeatherSky extends View {

  /** Everything the sky needs, as 0…1 amounts (plus the sun's place on screen). */
  static final class State {
    float day=1,twilight,cloud,dark,rain,snow,fog,storm,wind,windSign=1,sun=1,stars,sunX=0.80f,sunY=0.14f;
    void set(State o){day=o.day;twilight=o.twilight;cloud=o.cloud;dark=o.dark;rain=o.rain;snow=o.snow;fog=o.fog;storm=o.storm;wind=o.wind;windSign=o.windSign;sun=o.sun;stars=o.stars;sunX=o.sunX;sunY=o.sunY;}
    void mix(State a,State b,float t){
      day=l(a.day,b.day,t);twilight=l(a.twilight,b.twilight,t);cloud=l(a.cloud,b.cloud,t);dark=l(a.dark,b.dark,t);rain=l(a.rain,b.rain,t);snow=l(a.snow,b.snow,t);
      fog=l(a.fog,b.fog,t);storm=l(a.storm,b.storm,t);wind=l(a.wind,b.wind,t);windSign=l(a.windSign,b.windSign,t);sun=l(a.sun,b.sun,t);stars=l(a.stars,b.stars,t);sunX=l(a.sunX,b.sunX,t);sunY=l(a.sunY,b.sunY,t);
    }
    void approach(State o,float k){mix(this,o,k);}
    float distance(State o){return Math.abs(day-o.day)+Math.abs(twilight-o.twilight)+Math.abs(cloud-o.cloud)+Math.abs(dark-o.dark)+Math.abs(rain-o.rain)+Math.abs(snow-o.snow)+Math.abs(fog-o.fog)+Math.abs(storm-o.storm)+Math.abs(sun-o.sun)+Math.abs(stars-o.stars)+Math.abs(sunY-o.sunY)+Math.abs(windSign-o.windSign)*0.1f;}
    static float l(float a,float b,float t){return a+(b-a)*t;}
  }

  static float clamp(float v,float lo,float hi){return v<lo?lo:v>hi?hi:v;}
  static float smooth(float a,float b,float x){float t=clamp((x-a)/(b-a),0,1);return t*t*(3-2*t);}

  /** The sky for a condition at a time and place. {@code lat} may be NaN (then {@code isDay} decides). */
  static void describe(State s,int code,float cloudCover,long time,double lat,double lon,boolean isDay,float windKmh,float windDir){
    float elev=Double.isNaN(lat)?(isDay?35:-30):(float)SunLight.elevation(time,lat,lon);
    s.day=smooth(-7f,4f,elev);
    s.twilight=clamp(1-Math.abs(elev-0.5f)/7.5f,0,1);
    float cloud=clamp(cloudCover/100f,0,1),dark=0,rain=0,snow=0,fog=0,storm=0;
    switch(WeatherData.kind(code)){
      case WeatherData.K_CLEAR:cloud=Math.min(cloud,0.08f);break;
      case WeatherData.K_MOSTLY_CLEAR:cloud=clamp(cloud,0.18f,0.32f);break;
      case WeatherData.K_PARTLY:cloud=clamp(cloud,0.42f,0.62f);break;
      case WeatherData.K_CLOUDY:cloud=Math.max(cloud,0.9f);dark=0.12f;break;
      case WeatherData.K_FOG:cloud=0.7f;fog=0.85f;break;
      case WeatherData.K_DRIZZLE:cloud=0.92f;rain=0.28f;dark=0.32f;break;
      case WeatherData.K_RAIN:cloud=0.97f;rain=0.62f;dark=0.5f;break;
      case WeatherData.K_HEAVY_RAIN:cloud=1f;rain=1f;dark=0.72f;break;
      case WeatherData.K_SNOW:cloud=0.93f;snow=0.6f;dark=0.15f;break;
      case WeatherData.K_HEAVY_SNOW:cloud=1f;snow=1f;dark=0.28f;break;
      case WeatherData.K_SLEET:cloud=0.96f;rain=0.4f;snow=0.4f;dark=0.42f;break;
      default:cloud=1f;rain=0.85f;storm=1f;dark=0.85f;
    }
    s.cloud=cloud;s.dark=dark;s.rain=rain;s.snow=snow;s.fog=fog;s.storm=storm;
    s.wind=clamp(windKmh/55f,0,1);
    // Wind direction is where it comes from; streaks lean toward where it goes (east component only).
    s.windSign=(float)-Math.sin(Math.toRadians(windDir));
    s.sun=clamp(1-cloud*0.9f-fog*0.5f,0,1);
    s.stars=(1-s.day)*clamp(1-cloud*1.35f,0,1)*(1-fog);
    s.sunY=s.day>0.5f?0.08f+0.22f*(1-clamp(elev/45f,0,1)):0.12f;
    s.sunX=0.80f;
  }

  // Day and night palettes: {top, bottom} per family.
  static final int[] CLEAR_D={0xFF1E62C6,0xFF6AA9EC},CLEAR_N={0xFF050917,0xFF17264B};
  static final int[] GREY_D={0xFF55677D,0xFF8D9CAE},GREY_N={0xFF0F141C,0xFF29313F};
  static final int[] WET_D={0xFF39465A,0xFF5E6B7B},WET_N={0xFF090D14,0xFF1C222C};
  static final int[] SNOW_D={0xFF7E8FA5,0xFFC3CCD7},SNOW_N={0xFF1B2333,0xFF3A4558};
  static final int[] FOG_D={0xFF969DA6,0xFFC1C5CA},FOG_N={0xFF23272E,0xFF41464E};

  static int mix(int a,int b,float t){return WeatherIcons.mix(a,b,t);}

  /** Colours for a state: top, bottom, cloud lit, cloud shade, glow, haze. */
  static void palette(State s,int[] out){
    float over=smooth(0.3f,0.95f,s.cloud);
    int td=mix(CLEAR_D[0],GREY_D[0],over),bd=mix(CLEAR_D[1],GREY_D[1],over),tn=mix(CLEAR_N[0],GREY_N[0],over),bn=mix(CLEAR_N[1],GREY_N[1],over);
    float wet=clamp(s.dark*1.25f,0,1);
    td=mix(td,WET_D[0],wet);bd=mix(bd,WET_D[1],wet);tn=mix(tn,WET_N[0],wet);bn=mix(bn,WET_N[1],wet);
    float sn=s.snow*0.8f;td=mix(td,SNOW_D[0],sn);bd=mix(bd,SNOW_D[1],sn);tn=mix(tn,SNOW_N[0],sn);bn=mix(bn,SNOW_N[1],sn);
    float fg=s.fog*0.85f;td=mix(td,FOG_D[0],fg);bd=mix(bd,FOG_D[1],fg);tn=mix(tn,FOG_N[0],fg);bn=mix(bn,FOG_N[1],fg);
    int top=mix(tn,td,s.day),bottom=mix(bn,bd,s.day);
    float tw=s.twilight*(1-s.cloud*0.65f)*(1-s.fog*0.6f);
    bottom=mix(bottom,0xFFEE9A6C,tw*0.62f);top=mix(top,0xFF2F3A78,tw*0.30f);
    out[0]=top;out[1]=bottom;
    int lit=mix(0xFF8C99B0,0xFFFFFFFF,s.day);lit=mix(lit,s.day>0.5f?0xFFBAC2CC:0xFF4A5363,s.dark*0.75f);lit=mix(lit,0xFFFFCFAE,tw*0.5f);
    int shade=mix(0xFF262F3E,0xFF97A3B3,s.day);shade=mix(shade,s.day>0.5f?0xFF39424F:0xFF0D1118,s.dark*0.85f);
    out[2]=lit;out[3]=shade;
    out[4]=mix(0xFF8FA3E6,mix(0xFFFFE6A3,0xFFFFA866,s.twilight),s.day);
    out[5]=mix(0xFF4A5058,0xFFCFD3D8,s.day);
  }

  static final String SHADER=
      "uniform float2 res;\n"
    + "uniform float time;\n"
    + "uniform float scroll;\n"
    + "uniform float cloud;\n"
    + "uniform float overcast;\n"
    + "uniform float dark;\n"
    + "uniform float fog;\n"
    + "uniform float stars;\n"
    + "uniform float sun;\n"
    + "uniform float2 sunPos;\n"
    + "uniform float flash;\n"
    + "uniform float4 top;\n"
    + "uniform float4 bottom;\n"
    + "uniform float4 lit;\n"
    + "uniform float4 shade;\n"
    + "uniform float4 glow;\n"
    + "uniform float4 haze;\n"
    + "float hash21(float2 x){ float3 p = fract(float3(x.xyx) * 0.1031); p += dot(p, p.yzx + 33.33); return fract((p.x + p.y) * p.z); }\n"
    + "float vnoise(float2 x){ float2 i = floor(x); float2 f = x - i; f = f * f * (3.0 - 2.0 * f);\n"
    + "  return mix(mix(hash21(i), hash21(i + float2(1.0, 0.0)), f.x), mix(hash21(i + float2(0.0, 1.0)), hash21(i + float2(1.0, 1.0)), f.x), f.y); }\n"
    + "float fbm(float2 x){ float v = 0.0; float a = 0.5; float2 q = x; for (int i = 0; i < 4; i++) { v += a * vnoise(q); q = q * 2.03 + float2(11.7, 5.3); a *= 0.5; } return v; }\n"
    + "half4 main(float2 p){\n"
    + "  float2 uv = p / res.y;\n"
    + "  float y = uv.y;\n"
    + "  float g = clamp(y * 0.95 + scroll * 0.10, 0.0, 1.0);\n"
    + "  g = g * g * (3.0 - 2.0 * g);\n"
    + "  float3 col = mix(float3(top.rgb), float3(bottom.rgb), g);\n"
    + "  float3 gl = float3(glow.rgb);\n"
    + "  float r = length(uv - sunPos);\n"
    + "  col += gl * sun * (0.60 * exp(-r * r * 60.0) + 0.30 * exp(-r * 4.5));\n"
    + "  if (stars > 0.01) {\n"
    + "    float2 gp = uv * 95.0;\n"
    + "    float2 id = floor(gp);\n"
    + "    float h = hash21(id);\n"
    + "    float2 o = float2(hash21(id + 3.7), hash21(id + 9.1)) - 0.5;\n"
    + "    float rr = length(fract(gp) - 0.5 - o * 0.6);\n"
    + "    float tw = 0.55 + 0.45 * sin(time * (0.6 + h * 2.2) + h * 70.0);\n"
    + "    float big = step(0.993, h);\n"
    + "    col += float3(stars * step(0.972, h) * smoothstep(0.07 + big * 0.05, 0.0, rr) * tw * (1.0 - smoothstep(0.15, 0.75, y + scroll * 0.2)));\n"
    + "  }\n"
    + "  if (cloud > 0.01) {\n"
    + "    float band = mix(1.0 - smoothstep(0.18, 0.80, y), 1.0, overcast);\n"
    + "    float thr = 1.0 - cloud * 0.68;\n"
    + "    float3 L = float3(lit.rgb); float3 S = float3(shade.rgb);\n"
    + "    for (int l = 0; l < 2; l++) {\n"
    + "      float fl = float(l);\n"
    + "      float2 q = float2(uv.x * (1.25 + fl * 0.55) + time * (0.004 + fl * 0.009) + fl * 7.3, (y + scroll * (0.08 + fl * 0.14)) * (2.4 + fl * 1.1));\n"
    + "      float n = fbm(q);\n"
    + "      float cov = smoothstep(thr - 0.05, thr + 0.20, n) * band;\n"
    + "      float n2 = fbm(q + float2(0.06, -0.10));\n"
    + "      float s = clamp((n2 - n) * 5.0 + 0.45 + dark * 0.45, 0.0, 1.0);\n"
    + "      float3 cc = mix(L, S, s) + gl * sun * 0.25 * exp(-r * 3.0);\n"
    + "      col = mix(col, cc, cov * (0.62 + fl * 0.30));\n"
    + "    }\n"
    + "  }\n"
    + "  if (fog > 0.01) {\n"
    + "    float m = fbm(float2(uv.x * 1.4 + time * 0.012, y * 3.2 + scroll * 0.3));\n"
    + "    col = mix(col, float3(haze.rgb), fog * clamp(0.30 + 0.55 * smoothstep(0.05, 0.95, y) + (m - 0.5) * 0.5, 0.0, 1.0));\n"
    + "  }\n"
    + "  col += flash * float3(0.50, 0.55, 0.70);\n"
    + "  col += float3((hash21(p + fract(time) * 61.0) - 0.5) / 255.0);\n"
    + "  return half4(half3(clamp(col, 0.0, 1.0)), 1.0);\n"
    + "}\n";

  static final int MAX_RAIN=260,MAX_SNOW=180;
  static final int[] SHARE={45,33,22},RAIN_ALPHA={0x38,0x55,0x80},RAIN_ALPHA_NIGHT={0x2C,0x44,0x66},SNOW_ALPHA={0x70,0xA0,0xE0};
  static final float[] RAIN_SPEED={560,820,1150},RAIN_LEN={11,17,27},SNOW_SPEED={28,46,70},SNOW_SWAY={10,16,24};
  final State target=new State(),cur=new State();
  float scroll,scrollTarget;boolean active,snapNext=true,motion=true;
  double clock;long last;float flash,boltAge=9;double nextStrike=4;final Random rnd=new Random(11);
  final Path bolt=new Path();final Paint boltGlow=new Paint(Paint.ANTI_ALIAS_FLAG),boltCore=new Paint(Paint.ANTI_ALIAS_FLAG);
  final float[] rain=new float[MAX_RAIN*4],snow=new float[MAX_SNOW*2];
  final Paint[] rainP=new Paint[3],snowP=new Paint[3];
  final Paint paint=new Paint(),plain=new Paint(),glowP=new Paint(Paint.ANTI_ALIAS_FLAG);
  final int[] pal=new int[6];
  final float density;
  private Object shader;private boolean shaderFailed;private RenderNode half;
  private int fbTop,fbBottom,fbH;private float lastFps=-1;

  WeatherSky(Context c){
    super(c);density=c.getResources().getDisplayMetrics().density;
    float[] widths={1.0f,1.4f,2.0f};float[] sizes={2.2f,3.4f,4.8f};
    for(int i=0;i<3;i++){
      Paint r=new Paint(Paint.ANTI_ALIAS_FLAG);r.setStyle(Paint.Style.STROKE);r.setStrokeCap(Paint.Cap.ROUND);r.setStrokeWidth(widths[i]*density);rainP[i]=r;
      Paint s=new Paint(Paint.ANTI_ALIAS_FLAG);s.setStyle(Paint.Style.STROKE);s.setStrokeCap(Paint.Cap.ROUND);s.setStrokeWidth(sizes[i]*density);snowP[i]=s;
    }
    boltGlow.setStyle(Paint.Style.STROKE);boltGlow.setStrokeJoin(Paint.Join.ROUND);boltGlow.setStrokeCap(Paint.Cap.ROUND);boltGlow.setStrokeWidth(9*density);
    boltGlow.setMaskFilter(new BlurMaskFilter(6*density,BlurMaskFilter.Blur.NORMAL));
    boltCore.setStyle(Paint.Style.STROKE);boltCore.setStrokeJoin(Paint.Join.ROUND);boltCore.setStrokeCap(Paint.Cap.ROUND);boltCore.setStrokeWidth(2.2f*density);
    setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    motion=StudioMotion.rich(c);   // the drifting sky is ambient: still in battery saver, as with Reduce Motion
  }

  /** Animate only while the screen shows it. */
  void setActive(boolean on){
    motion=StudioMotion.rich(getContext());
    if(on==active)return;active=on;last=0;
    if(on)postInvalidateOnAnimation();
  }
  void setTarget(State s){target.set(s);if(snapNext){cur.set(s);snapNext=false;}invalidate();}
  /** The sky stays put while the forecast scrolls over it, as on iPhone; moving it with the finger felt queasy. */
  void setScroll(float s){}

  static float hash(float x){float p=(float)(x*0.1031-Math.floor(x*0.1031));p*=p+33.33f;p*=p+p;return p-(float)Math.floor(p);}

  @Override protected void onDraw(Canvas c){
    long now=System.nanoTime();float dt=last==0?0.016f:Math.min(0.05f,(now-last)/1e9f);last=now;
    boolean anim=active&&motion;
    if(anim)clock+=dt;
    float k=anim?1-(float)Math.exp(-dt/0.42f):1;
    cur.approach(target,k);scroll+=(scrollTarget-scroll)*(anim?1-(float)Math.exp(-dt/0.12f):1);
    boolean settling=cur.distance(target)>0.002f||Math.abs(scroll-scrollTarget)>0.0005f;
    // Lightning: a double flicker, then darkness for a few seconds.
    if(anim&&cur.storm>0.3f){
      if(clock>=nextStrike){strike();nextStrike=clock+2.5+rnd.nextFloat()*6.5;}
      boltAge+=dt;
      flash=(float)(Math.exp(-boltAge*7)*0.9+(boltAge>0.11?0.65*Math.exp(-(boltAge-0.11)*9):0))*cur.storm;
      if(boltAge>1.2f)flash=0;
    }else flash=0;

    int w=getWidth(),h=getHeight();if(w<=0||h<=0)return;
    palette(cur,pal);
    drawSky(c,w,h);
    drawRain(c,w,h);
    drawSnow(c,w,h);
    if(flash>0.02f&&boltAge<0.4f){
      int a=(int)(255*clamp(flash*1.2f,0,1));boltGlow.setColor(0x9FB4D8FF);boltGlow.setAlpha((int)(a*0.6f));boltCore.setColor(0xFFFFFFFF);boltCore.setAlpha(a);
      c.drawPath(bolt,boltGlow);c.drawPath(bolt,boltCore);
    }
    boolean particles=cur.rain>0.03f||cur.snow>0.03f||cur.storm>0.3f;
    // Falling rain and snow, lightning and a changing sky need every frame. Clouds, fog and twinkling stars drift so
    // slowly (clouds at 0.004 screen-heights a second) that 30 frames a second look the same; a clear daytime sky has
    // nothing moving at all, so it stops until something changes.
    boolean drifting=cur.cloud>0.01f||cur.fog>0.01f||cur.stars>0.01f;
    if(settling||anim&&particles){requestRate(120f);postInvalidateOnAnimation();}
    else if(anim&&drifting){requestRate(30f);postInvalidateDelayed(DRIFT_MS);}
    else requestRate(-1);
  }
  static final long DRIFT_MS=33;

  /** 120 for motion, 30 for the slow drift (a low vote, so the panel may idle down), or -1 for the normal category. */
  void requestRate(float fps){
    if(Build.VERSION.SDK_INT<35||fps==lastFps)return;lastFps=fps;
    try{setRequestedFrameRate(fps>=120f?120f:fps>0?View.REQUESTED_FRAME_RATE_CATEGORY_LOW:View.REQUESTED_FRAME_RATE_CATEGORY_NORMAL);}catch(Throwable ignored){}
  }

  void strike(){
    int w=getWidth(),h=getHeight();boltAge=0;bolt.reset();
    float x=w*(0.15f+0.7f*rnd.nextFloat()),y=-10*density,end=h*(0.3f+0.25f*rnd.nextFloat());
    bolt.moveTo(x,y);int branchAt=3+rnd.nextInt(4);float bx=0,by=0;int i=0;
    while(y<end){y+=h*(0.025f+0.03f*rnd.nextFloat());x+=(rnd.nextFloat()-0.5f)*42*density;bolt.lineTo(x,y);if(++i==branchAt){bx=x;by=y;}}
    if(bx!=0){bolt.moveTo(bx,by);float dir=rnd.nextBoolean()?1:-1;for(int j=0;j<4;j++){bx+=dir*(10+rnd.nextFloat()*22)*density;by+=h*(0.02f+0.02f*rnd.nextFloat());bolt.lineTo(bx,by);}}
  }

  void drawSky(Canvas c,int w,int h){
    if(Build.VERSION.SDK_INT>=33&&c.isHardwareAccelerated()&&!shaderFailed){
      try{
        RuntimeShader s=(RuntimeShader)shader;
        if(s==null){s=new RuntimeShader(SHADER);shader=s;}
        s.setFloatUniform("res",w,h);
        s.setFloatUniform("time",(float)(clock%10000.0));
        s.setFloatUniform("scroll",scroll);
        s.setFloatUniform("cloud",cur.cloud);
        s.setFloatUniform("overcast",smooth(0.6f,0.95f,cur.cloud));
        s.setFloatUniform("dark",cur.dark);
        s.setFloatUniform("fog",cur.fog);
        s.setFloatUniform("stars",cur.stars);
        s.setFloatUniform("sun",cur.sun*(0.35f+0.65f*cur.day));
        s.setFloatUniform("sunPos",cur.sunX*w/(float)h,cur.sunY-scroll*0.06f);
        s.setFloatUniform("flash",flash);
        color(s,"top",pal[0]);color(s,"bottom",pal[1]);color(s,"lit",pal[2]);color(s,"shade",pal[3]);color(s,"glow",pal[4]);color(s,"haze",pal[5]);
        paint.setShader(s);
        if(c instanceof RecordingCanvas){
          int hw=(w+1)/2,hh=(h+1)/2;
          if(half==null){half=new RenderNode("weather-sky");half.setUseCompositingLayer(true,null);}
          half.setPosition(0,0,hw,hh);half.setPivotX(0);half.setPivotY(0);half.setScaleX(w/(float)hw);half.setScaleY(h/(float)hh);
          RecordingCanvas rc=half.beginRecording(hw,hh);
          try{rc.scale(hw/(float)w,hh/(float)h);rc.drawPaint(paint);}finally{half.endRecording();}
          ((RecordingCanvas)c).drawRenderNode(half);
        }else c.drawPaint(paint);
        return;
      }catch(RuntimeException e){android.util.Log.w("GlintWeather","sky shader unavailable",e);shaderFailed=true;shader=null;paint.setShader(null);}
    }
    // Fallback: the gradient and the glow (rebuilt only when the colours change).
    if(fbTop!=pal[0]||fbBottom!=pal[1]||fbH!=h){fbTop=pal[0];fbBottom=pal[1];fbH=h;plain.setShader(new LinearGradient(0,0,0,h,pal[0],pal[1],Shader.TileMode.CLAMP));
      glowP.setShader(new RadialGradient(0,0,220*density,new int[]{(pal[4]&0x00FFFFFF)|0x88000000,pal[4]&0x00FFFFFF},null,Shader.TileMode.CLAMP));}
    c.drawRect(0,0,w,h,plain);
    if(cur.sun>0.05f){c.save();c.translate(cur.sunX*w,cur.sunY*h);glowP.setAlpha((int)(255*cur.sun));c.drawCircle(0,0,220*density,glowP);c.restore();}
    if(flash>0.01f){plain.setShader(null);int a=(int)(140*flash);c.drawColor((a<<24)|0xC8D2E6);fbTop=0;}
  }

  /** sRGB colour as four floats: unlike setColorUniform, allocates nothing per frame. */
  static void color(RuntimeShader s,String name,int c){s.setFloatUniform(name,((c>>16)&255)/255f,((c>>8)&255)/255f,(c&255)/255f,1f);}

  void drawRain(Canvas c,int w,int h){
    float amount=cur.rain;if(amount<0.03f)return;
    int total=(int)(MAX_RAIN*Math.min(1f,amount*1.05f));
    float slant=(0.10f+cur.wind*0.45f)*(cur.windSign>=0?1:-1);
    float t=(float)clock;int[] share=SHARE;float[] speed=RAIN_SPEED,len=RAIN_LEN;int[] alpha=cur.day<0.5f?RAIN_ALPHA_NIGHT:RAIN_ALPHA;
    int k=0;
    for(int L=0;L<3;L++){
      int n=total*share[L]/100,start=k;float sp=speed[L]*density,ln=len[L]*density*(0.75f+0.5f*amount);
      float spanX=w+Math.abs(slant)*h;
      for(int i=0;i<n;i++){
        float h1=hash(i*1.37f+L*31.1f),h2=hash(i*7.31f+L*3.7f),h3=hash(i*3.11f+L*9.9f);
        float travel=h+ln;float y=(float)((h2*travel+t*sp*(0.85f+0.3f*h3))%travel)-ln;
        float x=h1*spanX-(slant>0?slant*h:0)+slant*y;
        rain[k++]=x;rain[k++]=y;rain[k++]=x+slant*ln;rain[k++]=y+ln;
      }
      Paint p=rainP[L];p.setColor(0xFFFFFFFF);p.setAlpha((int)(alpha[L]*(0.55f+0.45f*amount)));
      if(k>start)c.drawLines(rain,start,k-start,p);
    }
  }

  void drawSnow(Canvas c,int w,int h){
    float amount=cur.snow;if(amount<0.03f)return;
    int total=(int)(MAX_SNOW*Math.min(1f,amount*1.05f));
    float t=(float)clock;int[] share=SHARE;float[] speed=SNOW_SPEED,sway=SNOW_SWAY;int[] alpha=SNOW_ALPHA;
    float drift=cur.wind*(cur.windSign>=0?1:-1)*40*density;
    int k=0;
    for(int L=0;L<3;L++){
      int n=total*share[L]/100,start=k;float sp=speed[L]*density,sw=sway[L]*density;
      for(int i=0;i<n;i++){
        float h1=hash(i*2.31f+L*17.3f),h2=hash(i*5.91f+L*4.1f),h3=hash(i*9.13f+L*2.2f);
        float travel=h+20*density;float y=(float)((h2*travel+t*sp*(0.8f+0.4f*h3))%travel)-10*density;
        float x=(float)(((h1*(w+80*density)+Math.sin(t*(0.5f+h3)+i)*sw+drift*(y/h))%(w+80*density)+w+80*density)%(w+80*density))-40*density;
        snow[k++]=x;snow[k++]=y;
      }
      Paint p=snowP[L];p.setColor(0xFFFFFFFF);p.setAlpha(alpha[L]);
      if(k>start)c.drawPoints(snow,start,k-start,p);
    }
  }
}
