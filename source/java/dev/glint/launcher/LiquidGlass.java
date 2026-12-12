package dev.glint.launcher;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;
import java.util.TimeZone;

/**
 * Glint Liquid Glass: glass that bends light instead of only blurring it, after iOS 26/27.
 *
 * What it reproduces (values from Apple's WWDC25/26 material talks and published measurements of iOS 27's glass):
 * - Lensing in a quarter-circle shoulder along the edge (displacement amount · (1 − √(1 − (1 − depth/bevel)²))), with a
 *   flat, undistorted centre. Normals come from a wider-radius field so corners bend smoothly.
 * - iOS 27's dark-appearance face: darks lifted, slight saturation boost; the darkened rim; two specular highlights
 *   180° apart, lit by a light that moves with the phone's tilt.
 * - Press: the glass lights from within, with a glow centred under the finger (it also swells, via the view's spring).
 * - Up to four shapes in one surface, smooth-unioned, so neighbouring glass bridges and splits like liquid.
 * - Dispersion: on the shoulder red, green and blue bend by different amounts, so edges behind the glass split into
 *   colour; a thin spectral fringe follows the lit rim.
 * - Over a photo wallpaper the glass bends the photo itself (see {@link GlassWallpaper}), frosted in the body and
 *   clear at the rim.
 *
 * Home's background is the Daylight light (a live wallpaper in its own process, or a view in this window). Glass can't
 * capture the wallpaper, so it evaluates the same Daylight shader at each refracted point: the light behind the glass
 * is the real light, bent, with no capture, no extra layer and no cycles.
 *
 * Shader structure adapted from Kyant0/AndroidLiquidGlass (Apache-2.0, © 2025 Kyant) and chrisbanes/haze glass
 * (Apache-2.0, © 2025 Christopher Banes and the Haze contributors); modified for Glint. Licences in assets/licenses/.
 */
final class LiquidGlass {
  private LiquidGlass(){}

  static final String AGSL=
      "uniform shader backdrop;\n"        // sharp: Daylight itself, or the wallpaper photo at half size
    + "uniform shader frost;\n"           // the same backdrop, heavily blurred (photo only)
    + "uniform float frostMix;\n"         // 0 = no frost layer (Daylight is already soft)
    + "uniform float disperse;\n"         // chromatic spread: blue bends this much more than green, red this much less
    + "uniform float prism;\n"            // strength of the spectral fringe along the lit rim
    + "uniform float2 origin;\n"          // this drawable's top-left, in window px
    + "uniform float4 rects[4];\n"        // member l,t,r,b in local px
    + "uniform float radii[4];\n"
    + "uniform float count;\n"
    + "uniform float merge;\n"            // smooth-union k (px); 0 = hard union
    + "uniform float bevel;\n"            // depth of the bending rim (px)
    + "uniform float lens;\n"             // displacement at the rim (px, inward)
    + "uniform float2 light;\n"           // unit vector toward the key light
    + "uniform float spec;\n"
    + "uniform float edgeDark;\n"
    + "uniform float4 face;\n"            // black lift, white point, saturation, rim lift
    + "uniform float3 touch;\n"           // x, y (local px), press 0..1
    + "uniform float materialize;\n"      // 0..1: glass appears by ramping its lensing and light, not its alpha
    + "uniform float2 vscale;\n"           // the view's on-screen scale (cards grow in, glass swells under the finger)
    + "uniform float dim;\n"              // 0..1: a scrim between the wallpaper and this glass (widget wall, App Library)
    + "uniform float legible;\n"          // 0..1: over a photo, tame only its brightest parts; the glass stays clear
    + "layout(color) uniform half4 tint;\n"
    + "float3 sdg(float2 p, float4 rc, float r){\n"
    + "  float2 h = 0.5 * (rc.zw - rc.xy);\n"
    + "  float2 q = p - 0.5 * (rc.xy + rc.zw);\n"
    + "  r = min(r, min(h.x, h.y));\n"
    + "  float2 w = abs(q) - h + r;\n"
    + "  float g = max(w.x, w.y);\n"
    + "  float2 o = max(w, 0.0);\n"
    + "  float l = length(o);\n"
    + "  float2 n = g > 0.0 ? o / max(l, 0.0001) : (w.x > w.y ? float2(1.0, 0.0) : float2(0.0, 1.0));\n"
    + "  return float3((g > 0.0 ? l : g) - r, sign(q) * n);\n"
    + "}\n"
    + "float3 member(float2 p, float4 rc, float r){\n"
    + "  float3 s = sdg(p, rc, r);\n"
    + "  float3 n = sdg(p, rc, max(r * 1.5, bevel));\n"
    + "  return float3(s.x, n.yz);\n"
    + "}\n"
    + "float3 field(float2 p){\n"
    + "  float3 f = member(p, rects[0], radii[0]);\n"
    + "  for (int i = 1; i < 4; i++) {\n"
    + "    if (float(i) >= count) break;\n"
    + "    float3 m = member(p, rects[i], radii[i]);\n"
    + "    if (merge <= 0.0) { f = m.x < f.x ? m : f; }\n"
    + "    else { float h = clamp(0.5 + 0.5 * (m.x - f.x) / merge, 0.0, 1.0);\n"
    + "      f = float3(mix(m.x, f.x, h) - merge * h * (1.0 - h), mix(m.yz, f.yz, h)); }\n"
    + "  }\n"
    + "  return f;\n"
    + "}\n"
      // What the glass sees at a window point: the sharp backdrop, frosted by the blurred copy toward the middle.
    + "float3 look(float2 q, float sharpness){\n"
    + "  float3 c = float3(backdrop.eval(q).rgb);\n"
    + "  if (frostMix > 0.0) c = mix(c, float3(frost.eval(q).rgb), frostMix * (1.0 - sharpness));\n"
    + "  return c;\n"
    + "}\n"
    + "half4 main(float2 p){\n"
    + "  float3 f = field(p);\n"
    + "  float cover = clamp(0.5 - f.x, 0.0, 1.0);\n"
    + "  if (cover <= 0.0) return half4(0.0);\n"
    + "  float depth = max(-f.x, 0.0);\n"
    + "  float gl = length(f.yz);\n"
    + "  float2 n = gl > 0.0001 ? f.yz / gl : float2(0.0);\n"
    + "  float t = clamp(depth / max(bevel, 0.001), 0.0, 1.0);\n"
    + "  float x = 1.0 - t;\n"
      // A circular shoulder: flat in the middle, steepest at the very edge, as a thick slab's rounded rim.
    + "  float rim = 1.0 - sqrt(max(0.0, 1.0 - x * x));\n"
    + "  float m = materialize;\n"
    + "  float nearPress = 0.0;\n"
    + "  if (touch.z > 0.0) {\n"
    + "    float radius = max(1.0, min(rects[0].z-rects[0].x, rects[0].w-rects[0].y));\n"
    + "    float2 delta = (p - touch.xy) / radius;\n"
    + "    nearPress = touch.z * (1.0 - smoothstep(0.0, 1.2, dot(delta, delta)));\n"
    + "  }\n"
    + "  float2 disp = -n * (lens * (1.0 + 0.8 * nearPress) * m * rim * smoothstep(0.15, 0.6, gl)) * vscale;\n"
      // Local px to window px, including any scale on the view, so scaled glass samples exactly what's behind it.
    + "  float2 q = origin + p * vscale;\n"
      // The rim is clearer than the body: light there is bent in from outside rather than diffused.
    + "  float sharp = smoothstep(0.0, 0.85, rim);\n"
    + "  float3 c = look(q + disp, sharp);\n"
      // Dispersion: on the shoulder each wavelength bends by a different amount, so edges behind split into
      // red outside, blue inside. Only the rim pays for the extra samples; the flat middle has nothing to split.
    + "  if (disperse > 0.0 && rim > 0.004) {\n"
    + "    float k = disperse * m;\n"
    + "    float2 dr = disp * (1.0 - k);\n"
    + "    float2 db = disp * (1.0 + k);\n"
    + "    c.r = look(q + dr, sharp).r;\n"
    + "    c.b = look(q + db, sharp).b;\n"
    + "  }\n"
    + "  c *= 1.0 - dim;\n"
      // iOS 27 face: lift the darks, keep whites near 1, saturate a little.
    + "  float y = dot(c, float3(0.2126, 0.7152, 0.0722));\n"
    + "  c = mix(float3(y), c, face.z);\n"
    + "  c = face.x + c * (face.y - face.x);\n"
      // Legibility. Over Daylight a gentle roll-off is enough. Over a photo the glass stays clear and colourful (the
      // owner wants it to look like glass, not smoke): only the brightest parts are softened, so a white sky or wall
      // never swallows the words. The words carry a soft shadow for the rest (Glint.style).
    + "  float yl = dot(c, float3(0.2126, 0.7152, 0.0722));\n"
    + "  if (legible > 0.0) {\n"
    + "    float knee = 0.62;\n"
    + "    float squeeze = yl > knee ? (knee + (yl - knee) * 0.5) / yl : 1.0;\n"
    + "    c *= mix(1.0, squeeze, legible);\n"
    + "    float vivid = max(c.r, max(c.g, c.b)) - min(c.r, min(c.g, c.b));\n"
    + "    float calm = legible * 0.12 * smoothstep(0.2, 0.5, vivid) * smoothstep(0.5, 0.9, yl);\n"
    + "    c = mix(c, float3(dot(c, float3(0.2126, 0.7152, 0.0722))), calm);\n"
    + "  } else {\n"
    + "    c *= 1.0 - 0.18 * smoothstep(0.5, 1.4, yl);\n"   // gentle: highlights keep their detail
    + "  }\n"
    + "  c = mix(c, float3(tint.rgb), float(tint.a));\n"
    + "  float edge = 1.0 - smoothstep(0.0, max(1.5, bevel * 0.14), depth);\n"
    + "  float facing = dot(n, light);\n"
      // Two highlights 180 degrees apart: the key light, and its weaker reflection out of the far side of the slab.
    + "  float s = pow(max(facing, 0.0), 3.0) + 0.55 * pow(max(-facing, 0.0), 3.0);\n"
    + "  c *= 1.0 - edgeDark * m * edge * (1.0 - s);\n"
    + "  c += spec * m * edge * s;\n"
      // A faint return reflection below the bevel, strongest opposite the key light.
    + "  float returnLight = max(-facing, 0.0) * (1.0 - edge) * rim;\n"
    + "  c += m * returnLight * (1.0 - c) * 0.32;\n"
      // Fresnel: grazing light off the shoulder brightens the rim a little all the way round.
    + "  c += face.w * m * rim * (0.6 + 0.4 * s);\n"
      // Prism: the highlight's light split into a thin spectrum just inside the edge, red outermost.
    + "  if (prism > 0.0) {\n"
    + "    float w = max(1.1, bevel * 0.075);\n"
    + "    float3 d3 = (float3(depth) - float3(0.7, 1.5, 2.3) * w) / w;\n"
    + "    float3 band = exp(-d3 * d3);\n"
    + "    float3 hue = band - float3(dot(band, float3(0.3333)));\n"
    + "    c += prism * m * (0.25 + 0.75 * s) * (hue * 1.6 + band * 0.35);\n"
    + "  }\n"
      // Reflect the touch along the curved shoulder. Leave the flat reading area clear.
    + "  c += m * nearPress * (0.38 * edge + 0.22 * rim + 0.025) * (1.0 - 0.75 * c);\n"
    + "  return half4(half3(clamp(c, 0.0, 1.0)) * cover, cover);\n"
    + "}\n";

  private static RuntimeShader program;private static boolean failed;
  static boolean available(){return Build.VERSION.SDK_INT>=33&&!failed;}
  /** The glass program and the Daylight program it evaluates (shared with the in-window light), compiled once. */
  private static RuntimeShader program(){
    if(program==null){long t0=System.nanoTime();program=new RuntimeShader(AGSL);perfCompile("glass",t0);}
    return program;
  }
  /** Compiles both ahead of need, at idle; harmless if a frame already did. */
  static void warm(){
    if(!available())return;
    try{program();DaylightRenderer.program();}catch(RuntimeException e){android.util.Log.w("GlintGlass","Liquid glass unavailable; using the plain glass",e);failed=true;}
  }

  // ---------------- The light behind the glass ----------------

  /** What the Daylight behind the glass looks like right now; HomeActivity keeps it current. */
  static final class Backdrop {
    int w=1440,h=3120;SunLight.Light light=SunLight.at(System.currentTimeMillis(),TimeZone.getDefault());
    float tiltX,tiltY,reveal=1f;
  }
  static final Backdrop BACKDROP=new Backdrop();
  /** Every view showing glass, so a change of light (tilt, time of day, reveal) redraws them all. */
  static final java.util.Set<Surface> SURFACES=java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
  /** The light changed (tilt, reveal, time of day): every glass re-shades once. */
  static void invalidateAll(){invalidateAll(false);}
  /** {@code moving}: the light is in motion (tilt). Glass re-shades at full resolution every frame either way. */
  private static boolean fast;
  /**
   * While the light moves (tilt, reveal) every visible glass re-shades each frame: each one asks for 120 Hz itself,
   * because a frame-rate vote only counts on the views that actually redraw.
   */
  // Both walk SURFACES directly: neither loop adds or removes glass, so no copy of the set is made on a light frame.
  static void fast(boolean on){
    if(on==fast)return;fast=on;
    if(Build.VERSION.SDK_INT<35)return;
    for(Surface s:SURFACES)if(s!=null)try{s.host.setRequestedFrameRate(on?120f:View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT);}catch(Throwable ignored){}
  }
  static void invalidateAll(boolean moving){
    // Off-screen glass (wall cards and Library folders scrolled away) just remembers to re-shade when it shows up.
    for(Surface s:SURFACES){
      if(s==null)continue;
      if(!s.host.isShown()||!s.host.getGlobalVisibleRect(TMP)){s.dirty=true;continue;}
      s.changed();
    }
  }
  private static final Rect TMP=new Rect();
  private static int tinted;private static RuntimeShader tintedOn;
  /**
   * Set (to Home's stage) while Home recedes or zooms: glass inside it moves only because of that scale, so it isn't
   * chased frame by frame. Glass elsewhere (App Library, sheets) keeps following.
   */
  static View pausedUnder;
  /** Home's stage and the scrim lying under its glass (the widget wall's darkening), for glass without its own dimmer. */
  static View stage;static java.util.function.DoubleSupplier stageDim;
  static boolean under(View v,View ancestor){for(android.view.ViewParent p=v.getParent();p instanceof View;p=p.getParent())if(p==ancestor)return true;return false;}
  static int reshades;   // for the frame-time benchmark: how often glass actually re-ran its shader

  // ---------------- Frame-work probe (debug builds of the scenarios; silent unless asked) ----------------
  /**
   * Counters for the scripted frame-time scenarios: glass re-shades, tilt samples handled on the main thread, light frames
   * handed to the light's hosts, and finger-drop frames. {@code adb shell setprop log.tag.GlintPerf D} logs them (tag
   * GlintPerf) at most every 2 s while they change, plus once after they stop. Costs one property read per 2 s otherwise.
   */
  static int sensorEvents,lightFrames,touchFrames;
  private static long perfAt;
  private static final android.os.Handler PERF=new android.os.Handler(android.os.Looper.getMainLooper());
  private static final Runnable PERF_LOG=LiquidGlass::perfLog;
  static void perf(){
    long now=android.os.SystemClock.uptimeMillis();if(now-perfAt<2000)return;perfAt=now;
    if(!android.util.Log.isLoggable("GlintPerf",android.util.Log.DEBUG))return;
    perfLog();PERF.removeCallbacks(PERF_LOG);PERF.postDelayed(PERF_LOG,2100);
  }
  private static void perfLog(){
    android.util.Log.d("GlintPerf","reshades="+reshades+" sensor="+sensorEvents+" light="+lightFrames+" touch="+touchFrames
        +" alloc="+android.os.Debug.getRuntimeStat("art.gc.bytes-allocated")+" gc="+android.os.Debug.getRuntimeStat("art.gc.gc-count")+" at="+android.os.SystemClock.uptimeMillis());
  }
  /** First-use shader compiles, timed on the thread that pays for them. */
  static void perfCompile(String what,long startNs){
    if(android.util.Log.isLoggable("GlintPerf",android.util.Log.DEBUG))android.util.Log.d("GlintPerf","compile "+what+" "+(System.nanoTime()-startNs)/1000+"us on "+Thread.currentThread().getName());
  }

  // ---------------- A glass surface ----------------

  enum Style{REGULAR,CLEAR}

  /**
   * A glass shape as a view background. It follows the view's position on screen, lights up under the finger
   * (pressed state + hotspot, like a ripple), and can carry up to three extra shapes that merge with it.
   */
  static final class Surface extends Drawable {
    final View host;float radiusDp;Style style;int tint;
    final Glint.GlassDrawable fallback;
    /** Over a picture the glass can't see (set outside Glint): smoked glass, dark enough for white words on any wallpaper. */
    final Glint.GlassDrawable smoke;
    final float[] rects=new float[16],radii=new float[4];int extra;   // extra members, in local px
    float press,touchX,touchY,materialize=1f;
    private static final float[] LIGHT_UP={.135f,1f},FADE_OUT={.315f,1f};
    private Spring contact;
    final int[] loc=new int[2],drawnAt={Integer.MIN_VALUE,0};final Paint paint=new Paint();
    // The shaded glass is kept as a GPU layer: an idle Home, or something else animating, only reuses it.
    private final RenderNode node=new RenderNode("liquid-glass");boolean dirty=true;
    void changed(){dirty=true;invalidateSelf();}
    float shadedScale=1f;
    /** The scrim between the wallpaper and this glass, 0..1 (null: none). Read every frame. */
    java.util.function.DoubleSupplier dimmer;float drawnDim=-1f;
    private final int[] probe=new int[2],lastProbe={Integer.MIN_VALUE,0};private final Rect seen=new Rect();private android.view.ViewTreeObserver watched;
    /**
     * Moving glass (paging, scrolling, rubber-banding, the Library sliding) is shaded without the two extra colour-split
     * samples: they only fringe edges behind the rim, which can't be seen in motion. The frame it comes to rest it
     * re-shades once at full quality. {@code moving}: it has moved on three frames in a row; a step or two (a relayout, a
     * nudge) re-shades at full quality straight away, since its settle shade would cost more than the rough frames save.
     * {@code rough}: it shows a moving-quality shade.
     */
    private float split=1f,drawnSplit=-1f;
    private long splitAt;
    private boolean moving,rough;private int streak;
    private final float[] scale=new float[2];

    /**
     * Glass that moves must re-bend what's behind it every frame. Pages, the Smart Stack, the widget wall and the App
     * Library move glass with translation and scrolling, which never re-records the view, so without this the
     * refraction was frozen in place while you dragged. Before each frame, if this glass has moved on screen (or its
     * scrim changed) and it's visible, it re-shades.
     */
    private final android.view.ViewTreeObserver.OnPreDrawListener follow=this::followFrame;
    private boolean followFrame(){
      if(host.getBackground()!=this){unwatch();return true;}
      if(!available()||GlassWallpaper.blind()||!host.isShown())return true;
      host.getLocationInWindow(probe);float dm=dim();
      // A fling advances its scroll after this point in the frame, so "still moving" also counts as moved.
      boolean step=probe[0]!=lastProbe[0]||probe[1]!=lastProbe[1];lastProbe[0]=probe[0];lastProbe[1]=probe[1];
      streak=step?streak+1:0;moving=streak>=3;
      if(pausedUnder!=null&&!dirty&&under(host,pausedUnder))return true;
      if((dirty||step||rough||probe[0]!=drawnAt[0]||probe[1]!=drawnAt[1]||Math.abs(dm-drawnDim)>0.004f)&&host.getGlobalVisibleRect(seen))invalidateSelf();
      return true;
    }
    private void watch(View v){unwatch();watched=v.getViewTreeObserver();watched.addOnPreDrawListener(follow);}
    private void unwatch(){
      if(watched!=null&&watched.isAlive())watched.removeOnPreDrawListener(follow);
      watched=null;jumpToCurrentState();
    }
    /** The host's scale on screen: its own times every ancestor's (no rotation in Glint's glass). */
    float[] screenScale(){
      float sx=host.getScaleX(),sy=host.getScaleY();
      for(android.view.ViewParent p=host.getParent();p instanceof View;p=p.getParent()){sx*=((View)p).getScaleX();sy*=((View)p).getScaleY();}
      scale[0]=sx;scale[1]=sy;return scale;   // reused: read at once by shade()
    }
    float dim(){
      if(dimmer!=null)return Glint.clamp((float)dimmer.getAsDouble(),0,1);
      return stageDim!=null&&stage!=null&&under(host,stage)?Glint.clamp((float)stageDim.getAsDouble(),0,1):0f;
    }

    Surface(View host,float radiusDp,Style style,int tint){
      this.host=host;this.radiusDp=radiusDp;this.style=style;this.tint=tint;
      fallback=new Glint.GlassDrawable(host.getContext(),radiusDp,style==Style.CLEAR?0x24FFFFFF:0x1FFFFFFF);
      smoke=new Glint.GlassDrawable(host.getContext(),radiusDp,style==Style.CLEAR?0x66141416:0x80141416);
      SURFACES.add(this);node.setUseCompositingLayer(true,null);
      host.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
        @Override public void onViewAttachedToWindow(View v){if(v.getBackground()==Surface.this)watch(v);}
        @Override public void onViewDetachedFromWindow(View v){unwatch();}
      });
      if(host.isAttachedToWindow())watch(host);
    }

    /** Adds (or moves) one of up to three extra shapes, in this drawable's local px; it merges with the main shape. */
    void member(int i,float l,float t,float r,float b,float radius){int o=(i+1)<<2;rects[o]=l;rects[o+1]=t;rects[o+2]=r;rects[o+3]=b;radii[i+1]=radius;extra=Math.max(extra,i+1);changed();}
    void clearMembers(){extra=0;changed();}
    /** 0..1: how "present" the glass is. Appearing glass ramps its lensing and light, as Apple's does. */
    void materialize(float v){materialize=v;changed();}

    @Override public void draw(Canvas c){
      Rect b=getBounds();if(b.isEmpty())return;
      if(GlassWallpaper.blind()){smoke.setBounds(b);smoke.draw(c);return;}
      if(!available()||!(c instanceof RecordingCanvas)){fallback.setBounds(b);fallback.draw(c);return;}
      host.getLocationInWindow(loc);float dm=dim();
      boolean moved=loc[0]!=drawnAt[0]||loc[1]!=drawnAt[1];
      // Fade dispersion back as motion settles. Stop scheduling frames once cached at full quality.
      long now=android.view.animation.AnimationUtils.currentAnimationTimeMillis();
      float dt=Math.min(50,now-splitAt);splitAt=now;
      if(moving&&moved)split=0f;
      else if(split<1f)split=StudioMotion.enabled(host.getContext())?Math.min(1f,split+dt/220f):1f;
      if(dirty||moved||split!=drawnSplit||Math.abs(dm-drawnDim)>0.004f||!node.hasDisplayList()){
        if(!shade(b,dm,split*split*(3f-2f*split)))return;
        drawnAt[0]=loc[0];drawnAt[1]=loc[1];drawnDim=dm;dirty=false;drawnSplit=split;
      }
      rough=split<1f;
      if(rough)host.postInvalidateOnAnimation();
      int save=c.save();c.translate(b.left,b.top);if(shadedScale!=1f)c.scale(1f/shadedScale,1f/shadedScale);((RecordingCanvas)c).drawRenderNode(node);c.restoreToCount(save);
    }

    /** Re-runs the glass shader into the cached layer. */
    private boolean shade(Rect b,float dm,float fine){
      try{
        reshades++;perf();
        float d=host.getResources().getDisplayMetrics().density;
        Backdrop bd=BACKDROP;
        RuntimeShader g=program();
        boolean clear=style==Style.CLEAR,photo=GlassWallpaper.ready();
        if(photo){
          // A photo: bend the real picture, frosted through its blurred copy.
          g.setInputShader("backdrop",GlassWallpaper.full(bd.w,bd.h));g.setInputShader("frost",GlassWallpaper.full(bd.w,bd.h));
          // Clear glass, not frosted: the photo shows through sharp, bent at the rim; only the tint calms it behind words.
          g.setFloatUniform("frostMix",0f);
        }else{
          RuntimeShader daylight=DaylightRenderer.program();
          DaylightRenderer.configure(daylight,bd.w,bd.h,bd.light,bd.tiltX,bd.tiltY,bd.reveal,(System.currentTimeMillis()%86_400_000L)/60_000f);
          g.setInputShader("backdrop",daylight);g.setInputShader("frost",daylight);g.setFloatUniform("frostMix",0f);
        }
        // Calm at rest so words on the glass stay crisp; the drama lives in the drop under the finger (LiquidTouch).
        // Under the finger it comes alive: the rim bends further and splits colour more, then settles back.
        g.setFloatUniform("disperse",fine*((clear?0.12f:0.08f)+0.16f*press));
        g.setFloatUniform("prism",(clear?0.05f:0.03f)+0.05f*press);
        g.setFloatUniform("dim",dm);
        // A photo is calmed behind every glass alike, so words read on any picture; Daylight was drawn to be read on already.
        g.setFloatUniform("legible",photo?1f:0f);
        float[] sc=screenScale();
        g.setFloatUniform("vscale",sc[0],sc[1]);
        g.setFloatUniform("origin",loc[0]+b.left*sc[0],loc[1]+b.top*sc[1]);
        float r=Math.min(radiusDp*d,Math.min(b.width(),b.height())/2f);
        rects[0]=0;rects[1]=0;rects[2]=b.width();rects[3]=b.height();radii[0]=r;
        g.setFloatUniform("rects",rects);g.setFloatUniform("radii",radii);
        g.setFloatUniform("count",1+extra);
        g.setFloatUniform("merge",16*d);
        float bevel=Math.min(r,(clear?18:22)*d);
        g.setFloatUniform("bevel",bevel);
        // Larger glass folds more light in at the rim (Apple's lens reaches past its rim depth); thin pills stay gentle
        // because their whole height is rim and carries words.
        boolean thin=Math.min(b.width(),b.height())<40*d;
        g.setFloatUniform("lens",bevel*(thin?0.9f:1.45f));
        // The key light comes from above and slides with the tilt, so highlights travel round the rim as you move.
        float lx=-0.35f+Glint.clamp(bd.tiltX,-1,1)*0.55f,ly=-1f+Math.abs(Glint.clamp(bd.tiltY,-1,1))*0.25f;float len=(float)Math.hypot(lx,ly);
        g.setFloatUniform("light",lx/len,ly/len);
        g.setFloatUniform("spec",clear?0.42f:0.48f);
        g.setFloatUniform("edgeDark",0.14f);
        g.setFloatUniform("face",clear?0.06f:0.125f,clear?1.06f:1.125f,clear?1.1f:1.3f,0.05f);
        g.setFloatUniform("touch",touchX,touchY,press);
        g.setFloatUniform("materialize",materialize);
        int t=photo?overPhoto(tint,clear):tint;
        if(tinted!=t||g!=tintedOn){g.setColorUniform("tint",t);tinted=t;tintedOn=g;}   // setColorUniform allocates: only on change
        paint.setShader(g);
        shadedScale=1f;   // always full resolution: a half-res pass while tilting read as shimmer on the rim
        int nw=Math.max(1,Math.round(b.width()*shadedScale)),nh=Math.max(1,Math.round(b.height()*shadedScale));
        node.setPosition(0,0,nw,nh);
        RecordingCanvas rc=node.beginRecording();
        try{rc.scale(shadedScale,shadedScale);rc.drawRect(0,0,b.width(),b.height(),paint);}finally{node.endRecording();}
        return true;
      }catch(RuntimeException e){
        android.util.Log.w("GlintGlass","Liquid glass unavailable; using the plain glass",e);
        failed=true;invalidateSelf();return false;
      }
    }

    // Pressed state and hotspot arrive like a ripple's: the glass lights from within, centred on the finger.
    @Override protected void onBoundsChange(Rect b){dirty=true;}
    @Override public boolean isStateful(){return true;}
    @Override protected boolean onStateChange(int[] state){
      boolean down=false;for(int s:state)if(s==android.R.attr.state_pressed)down=true;
      float target=down?1f:0f;
      // Focus, selection and enabled changes also reach here. They must never restart the reflection.
      if((contact==null?press:contact.target)==target)return false;
      if(!available()||GlassWallpaper.blind()||!host.isAttachedToWindow()||!StudioMotion.enabled(host.getContext())){
        if(contact!=null)contact.snapQuiet(target);else setPress(target);
        return true;
      }
      // Keep the light's velocity when a tap reverses or interrupts a release. The surface already
      // votes for its own frame rate, so the light should never reset that vote when it settles.
      if(contact==null)contact=new Spring(null,press,this::setPress,.001f);
      contact.tune(down?LIGHT_UP:FADE_OUT).to(target);
      return true;
    }
    private void setPress(float value){
      float next=Math.max(0f,Math.min(1f,value));
      if(press!=next){press=next;changed();}
    }
    @Override public void jumpToCurrentState(){
      if(contact!=null&&contact.running)contact.snapQuiet(contact.target);
    }
    @Override public void setHotspot(float x,float y){
      Rect b=getBounds();x-=b.left;y-=b.top;
      if(x==touchX&&y==touchY)return;
      touchX=x;touchY=y;if(press>0)changed();
    }
    @Override public void getOutline(Outline o){Rect b=getBounds();float r=Math.min(radiusDp*host.getResources().getDisplayMetrics().density,Math.min(b.width(),b.height())/2f);o.setRoundRect(b,r);o.setAlpha(0.6f);}
    @Override public void setAlpha(int a){}
    @Override public void setColorFilter(ColorFilter f){}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
  }

  /**
   * Over a photo every glass is one material, whatever tint its surface asked for, so the dock, widgets, Search and
   * folders match: clear glass with a light smoke (the dock's own level; clear glass a little less). Surfaces meant to
   * be nearly solid (sheets, menus, coloured cards, 40% and up) keep their own tint.
   */
  static int overPhoto(int tint,boolean clear){
    if(Color.alpha(tint)>=0x66)return tint;
    return clear?0x2E101014:0x3D101014;
  }

  /** Makes a view a glass surface and keeps its light current. */
  /** As {@link #apply(View,float,Style,int)}, with the plain frost shown when glass can't bend anything set to {@code fallbackColor}. */
  static Surface apply(View v,float radiusDp,Style style,int tint,int fallbackColor){
    Surface s=apply(v,radiusDp,style,tint);s.fallback.fill.setColor(fallbackColor);return s;
  }
  static Surface apply(View v,float radiusDp,Style style,int tint){
    Surface s=new Surface(v,radiusDp,style,tint);v.setBackground(s);
    return s;
  }
}
