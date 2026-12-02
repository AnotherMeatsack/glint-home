package dev.glint.launcher;

import android.content.Context;
import android.graphics.*;
import android.os.Build;
import android.os.SystemClock;
import android.view.View;
import android.view.animation.PathInterpolator;

/**
 * Glint Edge glow: light that leaves the camera, runs down both sides of the display's real rounded rectangle and
 * meets at the bottom, then the whole rim breathes out. About 1.4 s, then the owner removes the window.
 * Drawn as gradient-stroked {@link PathMeasure#getSegment} pieces, so a frame costs a handful of path draws.
 * It only exists while it animates; Reduced Motion gets a short whole-rim fade instead of the sweep.
 */
final class EdgeGlow extends View {
  interface Done{void done();}

  static final long SWEEP=820, TOTAL=1400, REDUCED=640;

  final float dp;
  final Path ring=new Path();final PathMeasure pm=new PathMeasure();
  float len,start;int w,h;
  final float[] head=new float[2],tail=new float[2],tan=new float[2];
  final Paint body=stroke(),spark=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.DITHER_FLAG);
  final Matrix sparkMatrix=new Matrix(),trailMatrix=new Matrix();Shader sparkShader;
  final float[] transform={1,0,0,0,1,0,0,0,1};
  final Shader[] softTrail=new Shader[2],brightTrail=new Shader[2];
  final Path[] arm={new Path(),new Path()};float drawnDistance=-1;
  Runnable firstFrame;EdgeSweepShader gpu;float ringInset;float[] ringCorners;
  float requestedHz;
  long frameNanos;
  final android.view.Choreographer.FrameCallback clock=this::tick;
  void tick(long nanos){
    if(finished||!isAttachedToWindow())return;
    frameNanos=nanos;
    if(t0<0){t0=nanos;if(firstFrame!=null){Runnable r=firstFrame;firstFrame=null;r.run();}}
    invalidate();
    if(!finished)android.view.Choreographer.getInstance().postFrameCallback(clock);
  }

  static float highestRate(android.view.Display display){
    if(display==null)return 60f;
    android.view.Display.Mode current=display.getMode();float hz=current.getRefreshRate();
    for(android.view.Display.Mode mode:display.getSupportedModes())
      if(mode.getPhysicalWidth()==current.getPhysicalWidth()&&mode.getPhysicalHeight()==current.getPhysicalHeight())hz=Math.max(hz,mode.getRefreshRate());
    return hz;
  }
  final PathInterpolator travel=new PathInterpolator(0.32f,0f,0.16f,1f);
  int color=0xFFDCE8FF,hot=0xFFFFFFFF;float intensity=1;boolean reduced,finished;long t0=-1;Done done;

  EdgeGlow(Context c){
    super(c);dp=c.getResources().getDisplayMetrics().density;
    setWillNotDraw(false);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
  }

  /** Round caps, so each wide pass ends in a soft bulb rather than a cut; where the halves overlap (camera, meeting point) a bloom sits anyway. */
  static Paint stroke(){Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.DITHER_FLAG);p.setStyle(Paint.Style.STROKE);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);return p;}

  /**
   * The display outline, inset so the bright core sits fully on glass.
   * @param radii corner radii in px, clockwise from top-left (Display.getRoundedCorner).
   * @param camX camera centre in px, where both heads start (top centre if unknown).
   */
  void configure(int width,int height,float[] radii,float camX,float camY){
    w=width;h=height;
    float inset=PASS_W[PASS_W.length-1]*dp/2f+0.8f*dp;
    float l=inset,t=inset,r=w-inset,b=h-inset;
    float tl=Math.max(0,radii[0]-inset),tr=Math.max(0,radii[1]-inset),br=Math.max(0,radii[2]-inset),bl=Math.max(0,radii[3]-inset);
    ringInset=inset;ringCorners=new float[]{tl,tr,br,bl};
    ring.reset();
    ring.moveTo(w/2f,t);
    ring.lineTo(r-tr,t);if(tr>0)ring.arcTo(r-2*tr,t,r,t+2*tr,270,90,false);
    ring.lineTo(r,b-br);if(br>0)ring.arcTo(r-2*br,b-2*br,r,b,0,90,false);
    ring.lineTo(l+bl,b);if(bl>0)ring.arcTo(l,b-2*bl,l+2*bl,b,90,90,false);
    ring.lineTo(l,t+tl);if(tl>0)ring.arcTo(l,t,l+2*tl,t+2*tl,180,90,false);
    ring.close();
    pm.setPath(ring,true);len=pm.getLength();
    // Start where the rim passes closest to the camera (top centre in portrait, a side in landscape).
    start=0;float best=Float.MAX_VALUE;
    for(int i=0;i<480;i++){float d=len*i/480f;pm.getPosTan(d,head,null);float dx=head[0]-camX,dy=head[1]-camY,q=dx*dx+dy*dy;if(q<best){best=q;start=d;}}
  }

  /** Begin. {@code strength} scales brightness (dimmer at night); {@code reducedMotion} swaps the sweep for a fade. */
  void play(int accent,float strength,boolean reducedMotion,Done onDone){
    color=accent;hot=mix(accent,0xFFFFFFFF,0.6f);intensity=Math.max(0.3f,Math.min(1,strength));reduced=reducedMotion;done=onDone;finished=false;t0=-1;
    float sr=14*dp;
    sparkShader=new RadialGradient(0,0,sr,new int[]{0xFFFFFFFF,withAlpha(hot,0.85f),withAlpha(color,0.35f),0x00000000},new float[]{0,0.22f,0.55f,1},Shader.TileMode.CLAMP);
    spark.setShader(sparkShader);
    drawnDistance=-1;gpu=null;
    if(Build.VERSION.SDK_INT>=33&&!reduced&&ringCorners!=null)try{
      gpu=new EdgeSweepShader(getContext(),w,h,ringInset,dp,ringCorners,start,pm,color,hot,intensity);
    }catch(Exception unavailable){android.util.Log.w("GlintEdge","Using path renderer",unavailable);}
    for(int i=0;i<2;i++){
      softTrail[i]=new LinearGradient(0,0,1,0,new int[]{withAlpha(color,.2f),withAlpha(color,.2f),withAlpha(color,.7f),color},new float[]{0,.3f,.8f,1},Shader.TileMode.CLAMP);
      brightTrail[i]=new LinearGradient(0,0,1,0,new int[]{withAlpha(hot,.12f),withAlpha(hot,.12f),withAlpha(hot,.75f),0xffffffff},new float[]{0,.4f,.85f,1},Shader.TileMode.CLAMP);
    }
    requestedHz=highestRate(getDisplay());frameRate(!reduced);
    android.view.Choreographer scheduler=android.view.Choreographer.getInstance();
    scheduler.removeFrameCallback(clock);scheduler.postFrameCallback(clock);
  }

  void cancel(){finished=true;done=null;firstFrame=null;android.view.Choreographer.getInstance().removeFrameCallback(clock);frameRate(false);}

  @Override protected void onAttachedToWindow(){
    super.onAttachedToWindow();
    if(sparkShader!=null&&!finished){requestedHz=highestRate(getDisplay());frameRate(!reduced);android.view.Choreographer scheduler=android.view.Choreographer.getInstance();scheduler.removeFrameCallback(clock);scheduler.postFrameCallback(clock);}
  }
  @Override protected void onDetachedFromWindow(){cancel();super.onDetachedFromWindow();}

  @Override protected void onDraw(Canvas c){
    if(finished||len<=0)return;
    if(t0<0)return;
    float ms=(frameNanos-t0)/1_000_000f;
    try{
      if(ms>=(reduced?REDUCED:TOTAL)){finish();return;}
      frame(c,ms);
    }catch(Throwable t){finish();return;}
  }

  void finish(){
    if(finished)return;finished=true;android.view.Choreographer.getInstance().removeFrameCallback(clock);frameRate(false);
    Done d=done;done=null;if(d!=null)post(d::done);
  }

  /**
   * Soft falloff across the stroke: widths (dp) and alphas, widest first, solved so the stacked passes approximate
   * exp(−d / 7.5 dp) from the rim inward without visible steps. The last pass is the hot core.
   */
  static final float[] PASS_W={50,39,30,23,17,12,8,4.8f,2.2f},PASS_A={0.051f,0.051f,0.079f,0.112f,0.159f,0.215f,0.286f,0.401f,1f};

  /** Draw the glow as it looks {@code ms} after it started. Public to the package so previews can render any frame. */
  void frame(Canvas c,float ms){
    if(reduced){fade(c,ms);return;}
    if(gpu!=null&&c.isHardwareAccelerated()){gpu.draw(c,this,ms);return;}
    float u=Math.min(1,ms/SWEEP),p=travel.getInterpolation(u);
    float fade=ms<=SWEEP?1:1-ease((ms-SWEEP)/(TOTAL-SWEEP));
    float half=len/2f,headD=p*half;
    float tailLen=half*(0.14f+0.34f*p);if(ms>SWEEP)tailLen*=fade;
    // The rim stays faintly lit behind each comet, so when they meet the whole edge is a ring that breathes once.
    float breathe=ms<=SWEEP?0:(float)Math.sin(Math.PI*Math.min(1,(ms-SWEEP)/(TOTAL-SWEEP)*1.5f));

    if(headD>1)for(int k=-1;k<=1;k+=2){
      float b=start+k*headD,a=start+k*Math.max(0,headD-tailLen);
      pm.getPosTan(mod(a),tail,null);pm.getPosTan(mod(b),head,null);
      float fx=tail[0],fy=tail[1],hx=head[0],hy=head[1];
      if(Math.abs(hx-fx)+Math.abs(hy-fy)<2){pm.getPosTan(mod(start),tail,null);fx=tail[0];fy=tail[1];}
      if(Math.abs(hx-fx)+Math.abs(hy-fy)<2)continue;
      // One gradient from the tail to the head; CLAMP carries the tail's level back along the lit rim to the camera.
      int side=k<0?0:1;
      Shader soft=softTrail[side],bright=brightTrail[side];
      float dx=hx-fx,dy=hy-fy;
      transform[0]=dx;transform[1]=-dy;transform[2]=fx;
      transform[3]=dy;transform[4]=dx;transform[5]=fy;
      trailMatrix.setValues(transform);soft.setLocalMatrix(trailMatrix);bright.setLocalMatrix(trailMatrix);
      Path path=arm[side];
      if(drawnDistance!=headD){path.rewind();addSegment(path,Math.min(start,b),Math.max(start,b));}
      for(int i=0;i<PASS_W.length;i++){
        boolean core=i==PASS_W.length-1;
        body.setStrokeWidth(PASS_W[i]*dp);body.setShader(core?bright:soft);
        body.setAlpha(Math.round(255*Math.min(1,PASS_A[i]*fade*(1+.2f*breathe)*(core?Math.min(1,intensity*1.15f):intensity))));
        c.drawPath(path,body);
      }
      // A soft spark rides each head while it travels.
      float sa=fade*intensity*(ms<=SWEEP?1:0.5f);
      if(sa>0.02f){float s=1.1f+0.3f*(1-u);sparkMatrix.setTranslate(hx,hy);sparkMatrix.preScale(s,s);sparkShader.setLocalMatrix(sparkMatrix);spark.setAlpha(Math.round(255*sa));c.drawCircle(hx,hy,14*dp*s,spark);}
    }
    drawnDistance=headD;
    // A breath of light at the camera as they leave, and a bloom where they meet.
    if(ms<320){float q=1-ms/320f;bloom(c,start,10*dp+20*dp*(1-q),0.6f*q*intensity);}
    if(u>0.82f){float q=ease((u-0.82f)/0.18f)*fade;bloom(c,start+half,24*dp+22*dp*q,0.7f*q*intensity);}
  }

  /** Reduced Motion: the whole rim fades in and out, nothing travels. */
  void fade(Canvas c,float ms){
    float a=(ms<160?ms/160f:ms<300?1:1-ease((ms-300)/(REDUCED-300)))*intensity;
    for(int i=0;i<PASS_W.length;i++){
      boolean core=i==PASS_W.length-1;
      body.setShader(null);body.setColor(core?hot:color);body.setStrokeWidth(PASS_W[i]*dp);
      body.setAlpha(Math.round(255*Math.min(1,PASS_A[i]*a*0.75f)));
      c.drawPath(ring,body);
    }
  }

  void bloom(Canvas c,float at,float radius,float alpha){
    if(alpha<=0.01f)return;
    pm.getPosTan(mod(at),head,null);
    sparkMatrix.setTranslate(head[0],head[1]);float s=radius/(14*dp);sparkMatrix.preScale(s,s);sparkShader.setLocalMatrix(sparkMatrix);
    spark.setAlpha(Math.round(255*Math.min(1,alpha)));c.drawCircle(head[0],head[1],radius,spark);
  }

  /** Append the rim between two distances (either may be outside 0…len) to {@link #seg}, splitting where it wraps. */
  void addSegment(Path seg,float from,float to){
    if(to-from>=len-0.5f){seg.addPath(ring);return;}
    float a=mod(from),b=a+(to-from);
    if(b<=len)pm.getSegment(a,b,seg,true);
    else{pm.getSegment(a,len,seg,true);pm.getSegment(0,b-len,seg,true);}
  }

  float mod(float d){float m=d%len;return m<0?m+len:m;}

  void frameRate(boolean on){
    if(Build.VERSION.SDK_INT<35)return;
    try{setRequestedFrameRate(on?requestedHz:View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT);}catch(Throwable ignored){}
  }

  static float ease(float t){t=Math.max(0,Math.min(1,t));return t*t*(3-2*t);}
  static int withAlpha(int c,float a){return (Math.round(255*Math.max(0,Math.min(1,a)))<<24)|(c&0xFFFFFF);}
  static int mix(int a,int b,float t){
    int ar=(a>>16)&255,ag=(a>>8)&255,ab=a&255,br=(b>>16)&255,bg=(b>>8)&255,bb=b&255;
    return 0xFF000000|(Math.round(ar+(br-ar)*t)<<16)|(Math.round(ag+(bg-ag)*t)<<8)|Math.round(ab+(bb-ab)*t);
  }

  // ---------------- Colour ----------------

  /** Make any colour read as light on OLED: saturated enough to carry the app's identity, bright enough to glow. */
  static int vivid(int c){
    float[] hsv=new float[3];Color.colorToHSV(c|0xFF000000,hsv);
    if(hsv[1]<0.12f)return 0xFFDCE8FF;            // greys and blacks become cool white light
    hsv[1]=Math.max(0.5f,Math.min(0.85f,hsv[1]));hsv[2]=Math.max(hsv[2],0.95f);
    return Color.HSVToColor(hsv);
  }

  /**
   * The dominant saturated colour of an icon or album cover, or {@code fallback} when it is mostly neutral.
   * Hue-binned and weighted by saturation × value, so a white plate doesn't outvote a small bright logo.
   */
  static int dominant(Bitmap src,int fallback){
    if(src==null)return fallback;
    try{
      Bitmap b=src.getConfig()==Bitmap.Config.HARDWARE?src.copy(Bitmap.Config.ARGB_8888,false):src;
      Bitmap s=Bitmap.createScaledBitmap(b,28,28,true);
      int[] px=new int[28*28];s.getPixels(px,0,28,0,0,28,28);
      float[] hsv=new float[3],weight=new float[36],r=new float[36],g=new float[36],bl=new float[36];int counted=0;
      for(int p:px){
        if((p>>>24)<160)continue;counted++;
        Color.colorToHSV(p,hsv);if(hsv[2]<0.16f||hsv[1]<0.18f)continue;
        float wgt=hsv[1]*hsv[1]*hsv[2];int bin=((int)(hsv[0]/10f))%36;
        weight[bin]+=wgt;r[bin]+=wgt*((p>>16)&255);g[bin]+=wgt*((p>>8)&255);bl[bin]+=wgt*(p&255);
      }
      int best=-1;float top=0;
      for(int i=0;i<36;i++){float v=weight[(i+35)%36]*0.5f+weight[i]+weight[(i+1)%36]*0.5f;if(v>top){top=v;best=i;}}
      if(best<0||counted==0||top<counted*0.035f)return fallback;
      float W=0,R=0,G=0,B=0;for(int j=-1;j<=1;j++){int i=(best+j+36)%36;W+=weight[i];R+=r[i];G+=g[i];B+=bl[i];}
      return vivid(Color.rgb(Math.round(R/W),Math.round(G/W),Math.round(B/W)));
    }catch(Throwable t){return fallback;}
  }
}
