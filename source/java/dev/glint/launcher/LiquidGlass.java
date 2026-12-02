package dev.glint.launcher;

import android.animation.ValueAnimator;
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
      "uniform shader backdrop;\n"
    + "uniform float2 origin;\n"          // this drawable's top-left, in Daylight (window) px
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
    + "half4 main(float2 p){\n"
    + "  float3 f = field(p);\n"
    + "  float cover = clamp(0.5 - f.x, 0.0, 1.0);\n"
    + "  if (cover <= 0.0) return half4(0.0);\n"
    + "  float depth = max(-f.x, 0.0);\n"
    + "  float gl = length(f.yz);\n"
    + "  float2 n = gl > 0.0001 ? f.yz / gl : float2(0.0);\n"
    + "  float t = clamp(depth / max(bevel, 0.001), 0.0, 1.0);\n"
    + "  float x = 1.0 - t;\n"
    + "  float rim = 1.0 - sqrt(max(0.0, 1.0 - x * x));\n"
    + "  float2 disp = -n * (lens * materialize * rim * smoothstep(0.15, 0.6, gl));\n"
    + "  float3 c = float3(backdrop.eval(origin + p + disp).rgb);\n"
      // iOS 27 dark face: lift the darks, keep whites near 1, saturate a little.
    + "  float y = dot(c, float3(0.2126, 0.7152, 0.0722));\n"
    + "  c = mix(float3(y), c, face.z);\n"
    + "  c = face.x + c * (face.y - face.x);\n"
    + "  c = mix(c, float3(tint.rgb), float(tint.a));\n"
    + "  float edge = 1.0 - smoothstep(0.0, max(1.5, bevel * 0.14), depth);\n"
    + "  float facing = dot(n, light);\n"
    + "  float s = pow(max(facing, 0.0), 3.0) + 0.55 * pow(max(-facing, 0.0), 3.0);\n"
    + "  float m = materialize;\n"
    + "  c *= 1.0 - edgeDark * m * edge * (1.0 - s);\n"
    + "  c += spec * m * edge * s;\n"
    + "  c += face.w * m * rim;\n"
    + "  if (touch.z > 0.0) {\n"
    + "    float R = max(min(rects[0].z - rects[0].x, rects[0].w - rects[0].y) * 1.5, 1.0);\n"
    + "    float g = 1.0 - smoothstep(0.0, R, distance(p, touch.xy));\n"
    + "    c += (0.06 + 0.16 * g) * touch.z;\n"
    + "  }\n"
    + "  return half4(half3(clamp(c, 0.0, 1.0)) * cover, cover);\n"
    + "}\n";

  private static RuntimeShader program,daylight;private static boolean failed;
  static boolean available(){return Build.VERSION.SDK_INT>=33&&!failed;}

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
  /** {@code moving}: the light is in motion (tilt), so re-shade at half resolution now and sharply once it settles. */
  static void invalidateAll(boolean moving){
    lowRes=moving;
    for(Surface s:new java.util.ArrayList<>(SURFACES))if(s!=null)s.changed();
    SETTLE.removeCallbacks(SHARPEN);if(moving)SETTLE.postDelayed(SHARPEN,200);
  }
  static boolean lowRes;
  static final android.os.Handler SETTLE=new android.os.Handler(android.os.Looper.getMainLooper());
  static final Runnable SHARPEN=()->invalidateAll(false);
  static int reshades;   // for the frame-time benchmark: how often glass actually re-ran its shader

  // ---------------- A glass surface ----------------

  enum Style{REGULAR,CLEAR}

  /**
   * A glass shape as a view background. It follows the view's position on screen, lights up under the finger
   * (pressed state + hotspot, like a ripple), and can carry up to three extra shapes that merge with it.
   */
  static final class Surface extends Drawable {
    final View host;float radiusDp;Style style;int tint;
    final Glint.GlassDrawable fallback;
    final float[] rects=new float[16],radii=new float[4];int extra;   // extra members, in local px
    float press,touchX,touchY,materialize=1f;ValueAnimator anim;
    final int[] loc=new int[2],drawnAt={Integer.MIN_VALUE,0};final Paint paint=new Paint();
    // The shaded glass is kept as a GPU layer: an idle Home, or something else animating, only reuses it.
    private final RenderNode node=new RenderNode("liquid-glass");private boolean dirty=true;
    void changed(){dirty=true;invalidateSelf();}
    float shadedScale=1f;

    Surface(View host,float radiusDp,Style style,int tint){
      this.host=host;this.radiusDp=radiusDp;this.style=style;this.tint=tint;
      fallback=new Glint.GlassDrawable(host.getContext(),radiusDp,style==Style.CLEAR?0x24FFFFFF:0x1FFFFFFF);
      SURFACES.add(this);node.setUseCompositingLayer(true,null);
    }

    /** Adds (or moves) one of up to three extra shapes, in this drawable's local px; it merges with the main shape. */
    void member(int i,float l,float t,float r,float b,float radius){int o=(i+1)<<2;rects[o]=l;rects[o+1]=t;rects[o+2]=r;rects[o+3]=b;radii[i+1]=radius;extra=Math.max(extra,i+1);changed();}
    void clearMembers(){extra=0;changed();}
    /** 0..1: how "present" the glass is. Appearing glass ramps its lensing and light, as Apple's does. */
    void materialize(float v){materialize=v;changed();}

    @Override public void draw(Canvas c){
      Rect b=getBounds();if(b.isEmpty())return;
      if(!available()||!(c instanceof RecordingCanvas)){fallback.setBounds(b);fallback.draw(c);return;}
      host.getLocationInWindow(loc);
      if(dirty||loc[0]!=drawnAt[0]||loc[1]!=drawnAt[1]||!node.hasDisplayList()){
        if(!shade(b))return;
        drawnAt[0]=loc[0];drawnAt[1]=loc[1];dirty=false;
      }
      int save=c.save();c.translate(b.left,b.top);if(shadedScale!=1f)c.scale(1f/shadedScale,1f/shadedScale);((RecordingCanvas)c).drawRenderNode(node);c.restoreToCount(save);
    }

    /** Re-runs the glass shader into the cached layer. */
    private boolean shade(Rect b){
      try{
        reshades++;
        float d=host.getResources().getDisplayMetrics().density;
        if(program==null){program=new RuntimeShader(AGSL);daylight=new RuntimeShader(DaylightRenderer.SHADER);}
        Backdrop bd=BACKDROP;
        DaylightRenderer.configure(daylight,bd.w,bd.h,bd.light,bd.tiltX,bd.tiltY,bd.reveal,(System.currentTimeMillis()%86_400_000L)/60_000f);
        RuntimeShader g=program;
        g.setInputShader("backdrop",daylight);
        g.setFloatUniform("origin",loc[0]+b.left,loc[1]+b.top);
        float r=Math.min(radiusDp*d,Math.min(b.width(),b.height())/2f);
        rects[0]=0;rects[1]=0;rects[2]=b.width();rects[3]=b.height();radii[0]=r;
        g.setFloatUniform("rects",rects);g.setFloatUniform("radii",radii);
        g.setFloatUniform("count",1+extra);
        g.setFloatUniform("merge",16*d);
        boolean clear=style==Style.CLEAR;
        float bevel=Math.min(r,(clear?18:22)*d);
        g.setFloatUniform("bevel",bevel);
        g.setFloatUniform("lens",clear?bevel*1.3f:bevel);
        // The key light comes from above and slides with the tilt, so highlights travel round the rim as you move.
        float lx=-0.35f+Glint.clamp(bd.tiltX,-1,1)*0.55f,ly=-1f+Math.abs(Glint.clamp(bd.tiltY,-1,1))*0.25f;float len=(float)Math.hypot(lx,ly);
        g.setFloatUniform("light",lx/len,ly/len);
        g.setFloatUniform("spec",clear?0.42f:0.48f);
        g.setFloatUniform("edgeDark",0.14f);
        g.setFloatUniform("face",clear?0.06f:0.125f,clear?1.06f:1.125f,clear?1.1f:1.3f,0.05f);
        g.setFloatUniform("touch",touchX,touchY,press);
        g.setFloatUniform("materialize",materialize);
        g.setColorUniform("tint",tint);
        paint.setShader(g);
        shadedScale=lowRes&&press==0?0.5f:1f;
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
      if(anim!=null)anim.cancel();
      if(!StudioMotion.enabled(host.getContext())){press=target;changed();return true;}
      anim=ValueAnimator.ofFloat(press,target);anim.setDuration(down?140:420);
      anim.setInterpolator(down?new android.view.animation.DecelerateInterpolator(2f):new android.view.animation.DecelerateInterpolator(1.2f));
      anim.addUpdateListener(a->{press=(float)a.getAnimatedValue();changed();});anim.start();
      return true;
    }
    @Override public void setHotspot(float x,float y){Rect b=getBounds();touchX=x-b.left;touchY=y-b.top;if(press>0)changed();}
    @Override public void getOutline(Outline o){Rect b=getBounds();float r=Math.min(radiusDp*host.getResources().getDisplayMetrics().density,Math.min(b.width(),b.height())/2f);o.setRoundRect(b,r);o.setAlpha(0.6f);}
    @Override public void setAlpha(int a){}
    @Override public void setColorFilter(ColorFilter f){}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
  }

  /** Makes a view a glass surface and keeps its light current. */
  static Surface apply(View v,float radiusDp,Style style,int tint){
    Surface s=new Surface(v,radiusDp,style,tint);v.setBackground(s);
    return s;
  }
}
