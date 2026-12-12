package dev.glint.launcher;

import android.graphics.*;
import android.os.Build;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.MotionEvent;
import android.view.View;

/**
 * Liquid under the finger. Touch Home and a drop of glass forms under your fingertip and refracts the live screen:
 * icons, words, widgets and the light behind them. The middle magnifies like a water droplet, the shoulder squeezes and
 * bends what's beneath it with red and blue separating, and a highlight follows the phone's tilt.
 *
 * It's liquid, not a cursor: the drop chases the finger on a spring, stretches along fast motion, and a smaller
 * droplet trails behind it, pinching off when you move quickly and flowing back in when you slow down. Near the dock
 * or the Search pill it bridges into their glass and pulls away again. Lifting lets it wobble and vanish.
 *
 * The whole Home window is drawn through one RuntimeShader RenderEffect while the drop exists, and only then.
 * Android 13+; elsewhere (and with Reduced Motion) it does nothing.
 */
final class LiquidTouch implements Choreographer.FrameCallback {

  static final String AGSL=
      "uniform shader content;\n"
    + "uniform shader wall;\n"            // the photo behind a transparent Home window, when Glint has it
    + "uniform float hasWall;\n"
    + "uniform float2 a; uniform float ra;\n"      // drop
    + "uniform float2 b; uniform float rb;\n"      // trailing droplet
    + "uniform float2 vel;\n"                      // drop velocity, px per second
    + "uniform float4 dockR; uniform float dockRad;\n"
    + "uniform float4 pillR; uniform float pillRad;\n"
    + "uniform float k;\n"                         // how far liquid reaches to merge (px)
    + "uniform float mag;\n"                       // centre magnification
    + "uniform float lens;\n"                      // rim displacement (px)
    + "uniform float disperse;\n"
    + "uniform float2 light;\n"
    + "uniform float amount;\n"                    // 0..1 overall presence
    + "float sdRR(float2 p, float4 r, float rad){\n"
    + "  float2 h = 0.5 * (r.zw - r.xy); float2 q = abs(p - 0.5 * (r.xy + r.zw)) - h + rad;\n"
    + "  return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - rad;\n"
    + "}\n"
    + "float smin(float x, float y, float s){ float h = clamp(0.5 + 0.5 * (y - x) / s, 0.0, 1.0); return mix(y, x, h) - s * h * (1.0 - h); }\n"
      // The drop, stretched along its motion: distances along the velocity are shortened.
    + "float drop(float2 p){\n"
    + "  float sp = length(vel);\n"
    + "  float2 d = p - a;\n"
    + "  if (sp > 1.0) { float2 dir = vel / sp; float s = clamp(sp / 5200.0, 0.0, 0.55);\n"
    + "    float al = dot(d, dir); d = d - dir * al * (s / (1.0 + s)); d -= dir * ra * s * 0.35; }\n"
    + "  return length(d) - ra;\n"
    + "}\n"
    + "float blobs(float2 p){\n"
    + "  float f = drop(p);\n"
    + "  if (rb > 0.5) f = smin(f, length(p - b) - rb, k);\n"
    + "  return f;\n"
    + "}\n"
      // Liquid field: drop and droplet merge; they also bridge into the dock and pill, but only outside those
      // (their own glass draws inside).
    + "float field(float2 p){\n"
    + "  float f = blobs(p);\n"
    + "  float dk = sdRR(p, dockR, dockRad); float pl = sdRR(p, pillR, pillRad);\n"
    + "  if (dk > 0.0 && dockR.z > dockR.x) f = smin(f, dk + k * 0.35, k * 0.8);\n"
    + "  if (pl > 0.0 && pillR.z > pillR.x) f = smin(f, pl + k * 0.35, k * 0.8);\n"
    + "  return f;\n"
    + "}\n"
    + "half4 see(float2 q){\n"
    + "  half4 c = content.eval(q);\n"
    + "  if (hasWall > 0.5) c = c + wall.eval(q) * (1.0 - c.a);\n"
    + "  return c;\n"
    + "}\n"
    + "half4 main(float2 p){\n"
    + "  float f = field(p);\n"
    + "  float reach = max(ra, 1.0);\n"
      // Outside: a soft contact shadow just below the drop, nothing else.
    + "  if (f > 0.5) {\n"
    + "    half4 c = content.eval(p);\n"
    + "    float sh = exp(-max(f - 1.0, 0.0) / (reach * 0.22)) * smoothstep(-reach, reach * 0.6, p.y - a.y);\n"
    + "    return half4(c.rgb * half(1.0 - 0.16 * amount * sh), c.a);\n"
    + "  }\n"
    + "  float e = 1.0;\n"
    + "  float2 g = float2(field(p + float2(e, 0.0)) - field(p - float2(e, 0.0)), field(p + float2(0.0, e)) - field(p - float2(0.0, e)));\n"
    + "  float gl = length(g); float2 n = gl > 0.0001 ? g / gl : float2(0.0);\n"   // outward normal
    + "  float depth = max(-f, 0.0);\n"
    + "  float t = clamp(depth / (reach * 0.85), 0.0, 1.0); float x = 1.0 - t;\n"
      // A dome: slope grows toward the edge, so the middle magnifies and the shoulder squeezes hard.
    + "  float slope = x / sqrt(max(1.0 - x * x, 0.02));\n"
    + "  float bend = min(slope, 4.0) / 4.0;\n"
    + "  float2 toC = a - p; float2 inward = -n;\n"
    + "  float2 disp = (toC * mag * t + inward * lens * bend) * amount;\n"
    + "  half4 cg = see(p + disp);\n"
    + "  float kk = disperse * amount * (0.25 + 0.75 * bend);\n"
    + "  half4 cr = see(p + disp * (1.0 - kk) - inward * kk * lens * 0.5);\n"
    + "  half4 cb = see(p + disp * (1.0 + kk) + inward * kk * lens * 0.5);\n"
    + "  float3 c = float3(cr.r, cg.g, cb.b);\n"
    + "  float al = max(max(cr.a, cg.a), cb.a);\n"
      // Glass: a whisper of lift, a bright lit rim, a dimmer counter-highlight, fresnel all round.
    + "  float edge = 1.0 - smoothstep(0.0, max(1.5, reach * 0.09), depth);\n"
    + "  float facing = dot(n, light);\n"
    + "  float s = pow(max(facing, 0.0), 2.5) + 0.45 * pow(max(-facing, 0.0), 2.5);\n"
    + "  c = c * (1.0 - 0.10 * amount * edge * (1.0 - s));\n"
    + "  c += amount * (0.55 * edge * s + 0.10 * bend * bend + 0.025);\n"
      // A thin spectrum just inside the lit edge.
    + "  float w = max(1.2, reach * 0.045);\n"
    + "  float3 d3 = (float3(depth) - float3(0.8, 1.8, 2.8) * w) / w;\n"
    + "  float3 band = exp(-d3 * d3);\n"
    + "  c += amount * (0.3 + 0.7 * s) * ((band - float3(dot(band, float3(0.3333)))) * 0.45 + band * 0.08);\n"
    + "  float cover = clamp(0.5 - f, 0.0, 1.0);\n"
    + "  half4 inside = half4(half3(clamp(c, 0.0, 1.0)), half(max(al, 0.12 * amount)));\n"
    + "  return mix(content.eval(p), inside, half(cover));\n"
    + "}\n";

  interface Host {
    /** Whether a drop may form now (Home in front, not editing, nothing open, no icon being dragged). */
    boolean allowed();
    /** Window rects of the dock and Search pill for bridging, or null. */
    View dock();View pill();
  }

  final View root;final Host host;final float d;
  private RuntimeShader shader;private boolean failed;
  // Springs: drop position (fast, a little liquid lag), droplet (slower, so it falls behind and pinches off), size.
  private float ax,ay,avx,avy,bx,by,bvx,bvy,size,sizeV,targetSize;
  private float fx,fy;private boolean down,hovering,looping,applied;
  /**
   * A finger held still: the drop has settled, so the last effect stays on the window and nothing is re-recorded or
   * asked of the panel at 120 Hz. A slow watch (no drawing) notices Home turning the drop away (an icon picked up);
   * movement, a lift, a change of light or an overlay opening wake it at once.
   */
  private boolean parked,stale;
  /** An S Pen hovering carries a slightly smaller drop than a fingertip. */
  static final float HOVER=0.72f;
  private final Runnable hoverEnd=this::hoverAway;private long downAt,lastFrame;private float downX,downY;
  private final Runnable grow;
  private final android.os.Handler handler=new android.os.Handler(android.os.Looper.getMainLooper());
  private final int[] at=new int[2],me=new int[2],it=new int[2];private final float[] sv=new float[2];
  private static final Shader NONE=new LinearGradient(0,0,1,0,Color.TRANSPARENT,Color.TRANSPARENT,Shader.TileMode.CLAMP);

  LiquidTouch(View root,Host host){
    this.root=root;this.host=host;d=root.getResources().getDisplayMetrics().density;
    grow=()->{if(down&&host.allowed()){targetSize=1f;start();}};
  }

  static boolean supported(){return Build.VERSION.SDK_INT>=33;}
  /** Compiles the drop at idle, so the first touch doesn't pay for it inside a frame. */
  void warm(){
    if(!supported()||failed||shader!=null)return;
    try{long t0=System.nanoTime();shader=new RuntimeShader(AGSL);LiquidGlass.perfCompile("touch",t0);}catch(RuntimeException e){android.util.Log.w("GlintGlass","Liquid touch unavailable",e);failed=true;}
  }

  void touch(MotionEvent e){
    if(!supported()||failed)return;
    int act=e.getActionMasked();
    root.getLocationOnScreen(at);
    float x=e.getRawX()-at[0],y=e.getRawY()-at[1];
    if(act==MotionEvent.ACTION_DOWN){
      if(!StudioMotion.rich(root.getContext())||!host.allowed())return;   // an ambient effect: off in battery saver too
      down=true;downAt=SystemClock.uptimeMillis();downX=x;downY=y;fx=x;fy=y;
      boolean fromPen=hovering;
      handler.removeCallbacks(hoverEnd);hovering=false;
      if(size<0.02f){ax=bx=x;ay=by=y;avx=avy=bvx=bvy=0;}
      handler.removeCallbacks(grow);
      // The pen was already carrying a drop: it simply swells into the full one as the tip touches.
      if(fromPen&&size>0.05f){targetSize=1f;start();}
      // A short delay keeps quick taps on icons clean; anything held or dragged grows a drop.
      else handler.postDelayed(grow,55);
    }else if(act==MotionEvent.ACTION_MOVE&&down){
      if(x!=fx||y!=fy)kick();
      fx=x;fy=y;
      if(targetSize==0&&Math.hypot(x-downX,y-downY)>6*d){handler.removeCallbacks(grow);grow.run();}
    }else if(act==MotionEvent.ACTION_POINTER_DOWN){
      release(false);
    }else if(act==MotionEvent.ACTION_UP||act==MotionEvent.ACTION_CANCEL){
      if(!down)return;
      boolean tap=SystemClock.uptimeMillis()-downAt<170&&Math.hypot(x-downX,y-downY)<10*d;
      release(tap);
    }
  }

  /**
   * The S Pen hovering over the glass: the drop forms under the tip and follows it. Returns true when the drop took
   * the hover (so the icon halo stays out of the way). Touching down grows it; lifting the pen away lets it go.
   */
  boolean hover(MotionEvent e){
    if(!supported()||failed||e.getToolType(0)!=MotionEvent.TOOL_TYPE_STYLUS)return false;
    int act=e.getActionMasked();
    if(act==MotionEvent.ACTION_HOVER_EXIT){if(hovering){handler.removeCallbacks(hoverEnd);handler.postDelayed(hoverEnd,90);}return hovering;}
    if(act!=MotionEvent.ACTION_HOVER_ENTER&&act!=MotionEvent.ACTION_HOVER_MOVE)return false;
    if(down)return true;
    if(!StudioMotion.rich(root.getContext())||!host.allowed()){if(hovering)hoverAway();return false;}
    root.getLocationOnScreen(at);
    float x=e.getRawX()-at[0],y=e.getRawY()-at[1];
    handler.removeCallbacks(hoverEnd);
    if(size<0.02f){ax=bx=x;ay=by=y;avx=avy=bvx=bvy=0;}
    fx=x;fy=y;hovering=true;targetSize=HOVER;start();
    return true;
  }
  /** The light moved: a parked drop (pen or finger) takes one more frame so its highlight follows the tilt. */
  void relight(){if(parked){stale=true;kick();}else if(hovering&&!looping&&size>0)start();}
  /** The pen left (or something else took over): the hover drop wobbles away. */
  void hoverAway(){
    handler.removeCallbacks(hoverEnd);
    kick();   // something else took over: a held drop checks at once whether it may stay
    if(!hovering)return;hovering=false;
    if(!down){targetSize=0;if(size>0)start();}
  }

  /** Lift: wobble away; a quick tap (often an app opening) just clears. */
  void release(boolean quick){
    down=false;handler.removeCallbacks(grow);targetSize=0;
    if(quick){size=sizeV=0;clear();return;}
    start();
  }

  private void start(){
    if(looping){kick();return;}
    looping=true;lastFrame=0;parked=false;
    rate(true);
    Choreographer.getInstance().postFrameCallback(this);
  }
  /** A parked drop runs its next frame now instead of at the next slow watch. */
  private void kick(){if(parked&&looping){Choreographer c=Choreographer.getInstance();c.removeFrameCallback(this);c.postFrameCallback(this);}}

  @Override public void doFrame(long now){
    if(!looping)return;
    if(down&&!host.allowed()){down=false;targetSize=0;}
    if(hovering&&!down&&!host.allowed()){hovering=false;targetSize=0;}
    float dt=lastFrame==0||parked?1/120f:Math.min(0.033f,Math.max(0.001f,(now-lastFrame)/1e9f));lastFrame=now;   // a parked drop resumes from a normal step
    // Integrate in small, consistent steps on 60 and 120 Hz panels. Substeps only advance
    // the five scalars below, with one shader update per display frame.
    int n=Math.max(1,(int)Math.ceil(dt*240f-1e-3f));float h=dt/n;float[] s;
    for(int i=0;i<n;i++){
      // Drop: quick and slightly underdamped, so it lags a hair and settles with a tiny overshoot.
      s=spring(sv,ax,avx,fx,46f,0.74f,h);ax=s[0];avx=s[1];
      s=spring(sv,ay,avy,fy,46f,0.74f,h);ay=s[0];avy=s[1];
      // Droplet: follows the drop, slower and looser; fast moves pull it apart.
      s=spring(sv,bx,bvx,ax,15f,0.62f,h);bx=s[0];bvx=s[1];
      s=spring(sv,by,bvy,ay,15f,0.62f,h);by=s[0];bvy=s[1];
      // Size: pops in fast; leaving it wobbles (underdamped) down to nothing.
      s=spring(sv,size,sizeV,targetSize,targetSize>0?26f:19f,targetSize>0?0.62f:0.5f,h);size=s[0];sizeV=s[1];
    }
    // A spring can overshoot zero. Retire the lens on its first downward crossing so
    // the invisible negative-radius phase cannot rebound into a tiny second flash.
    if(targetSize==0&&size<0.015f&&sizeV<=0f){size=sizeV=0;clear();return;}
    boolean settled=targetSize>0&&Math.abs(ax-fx)+Math.abs(ay-fy)+Math.abs(bx-ax)+Math.abs(by-ay)<0.5f
        &&Math.abs(avx)+Math.abs(avy)+Math.abs(bvx)+Math.abs(bvy)<2f&&Math.abs(size-targetSize)<0.002f&&Math.abs(sizeV)<0.01f;
    // A pen held still over the glass: once everything has settled, the last frame stays and nothing re-runs.
    if(settled&&hovering&&!down){if(!parked||stale)draw();looping=false;parked=false;stale=false;rate(false);return;}
    // A finger held still: keep the last frame (drawn once more if the light moved) and only watch for a change.
    if(settled&&down){
      if(!parked||stale){draw();parked=true;stale=false;rate(false);}
      Choreographer.getInstance().postFrameCallbackDelayed(this,50);return;
    }
    if(parked){parked=false;rate(true);}
    draw();
    Choreographer.getInstance().postFrameCallback(this);
  }

  /** Semi-implicit spring step toward {@code target} with angular frequency w and damping z, into {@code out}. */
  private static float[] spring(float[] out,float x,float v,float target,float w,float z,float dt){
    float a=-w*w*(x-target)-2*z*w*v;v+=a*dt;x+=v*dt;out[0]=x;out[1]=v;return out;
  }

  private void draw(){
    try{
      if(shader==null){long t0=System.nanoTime();shader=new RuntimeShader(AGSL);LiquidGlass.perfCompile("touch",t0);}
      LiquidGlass.touchFrames++;LiquidGlass.perf();
      RuntimeShader g=shader;
      float R=46*d*Math.max(0f,size);   // a fingertip-and-a-bit, like a drop of water on the glass
      float sep=(float)Math.hypot(ax-bx,ay-by);
      // The droplet shrinks as it trails further away and vanishes once it has truly pinched off.
      float rb=R*0.58f*Math.max(0f,1f-sep/(R*5.5f+1));
      g.setFloatUniform("a",ax,ay);g.setFloatUniform("ra",Math.max(0.5f,R));
      g.setFloatUniform("b",bx,by);g.setFloatUniform("rb",rb);
      g.setFloatUniform("vel",avx,avy);
      rect(g,"dockR","dockRad",host.dock());rect(g,"pillR","pillRad",host.pill());
      g.setFloatUniform("k",R*0.55f+1);
      g.setFloatUniform("mag",0.22f);
      g.setFloatUniform("lens",R*0.55f);
      g.setFloatUniform("disperse",0.18f);
      LiquidGlass.Backdrop bd=LiquidGlass.BACKDROP;
      float lx=-0.35f+Glint.clamp(bd.tiltX,-1,1)*0.55f,ly=-1f+Math.abs(Glint.clamp(bd.tiltY,-1,1))*0.25f;float len=(float)Math.hypot(lx,ly);
      g.setFloatUniform("light",lx/len,ly/len);
      g.setFloatUniform("amount",Math.min(1f,Math.max(0f,size)));
      boolean wall=GlassWallpaper.ready()&&root.getWidth()>0;
      if(wall)g.setInputShader("wall",GlassWallpaper.sharp(root.getWidth(),root.getHeight()));
      else g.setInputShader("wall",NONE);
      g.setFloatUniform("hasWall",wall?1f:0f);
      root.setRenderEffect(RenderEffect.createRuntimeShaderEffect(g,"content"));applied=true;
    }catch(RuntimeException e){
      android.util.Log.w("GlintGlass","Liquid touch unavailable",e);failed=true;clear();
    }
  }

  private void rect(RuntimeShader g,String r,String rad,View v){
    if(v==null||!v.isShown()||v.getWidth()==0){g.setFloatUniform(r,0,0,0,0);g.setFloatUniform(rad,0);return;}
    root.getLocationOnScreen(me);v.getLocationOnScreen(it);
    float l=it[0]-me[0],t=it[1]-me[1],w=v.getWidth()*v.getScaleX(),h=v.getHeight()*v.getScaleY();
    g.setFloatUniform(r,l,t,l+w,t+h);g.setFloatUniform(rad,Math.min(w,h)/2f);
  }

  private void clear(){
    looping=false;parked=false;stale=false;Choreographer.getInstance().removeFrameCallback(this);
    if(applied){root.setRenderEffect(null);applied=false;}
    rate(false);
  }
  private boolean fast;
  /** 120 Hz while the drop moves; this vote is the drop's own (the glass tilt votes on the stage). */
  private void rate(boolean on){
    if(on==fast||Build.VERSION.SDK_INT<35)return;fast=on;
    try{root.setRequestedFrameRate(on?120f:View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT);}catch(Throwable ignored){}
  }

  /** Home is leaving or something covered it: drop everything at once. */
  void cancel(){down=false;hovering=false;handler.removeCallbacks(grow);handler.removeCallbacks(hoverEnd);targetSize=size=sizeV=0;clear();}
}
