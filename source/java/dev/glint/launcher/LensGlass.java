package dev.glint.launcher;

import android.content.Context;
import android.graphics.*;
import android.os.Build;
import android.view.View;
import android.widget.FrameLayout;

/**
 * iOS 26 Liquid Glass for a bar or button floating over scrolling content. The view re-draws the content behind it,
 * lightly blurred, and bends it at the rounded rim the way a thick piece of glass does: content approaching the
 * edge is pulled into the rim, stretched along it, with red and blue separating slightly, then a bright edge
 * catches the light from above. It follows the content frame by frame as it scrolls or rubber-bands underneath.
 *
 * Android 13+ (RuntimeShader); older phones get the blur and rim without the bending.
 */
class LensGlass extends FrameLayout {
  /** Rounded-rect slab: flat in the middle, refracting toward the rim along the edge normal. */
  static final String SLAB="uniform shader content;uniform float2 origin;uniform float2 size;uniform float radius;uniform float rim;uniform float bend;"
    +"float sdr(float2 p,float2 b,float r){float2 q=abs(p)-b+r;return length(max(q,0.0))+min(max(q.x,q.y),0.0)-r;}"
    +"half4 main(float2 p){float2 hs=size*0.5;float2 c=origin+hs;float2 d=p-c;float sd=sdr(d,hs,radius);"
    +"if(sd>0.0)return content.eval(p);"
    +"float t=clamp(-sd/rim,0.0,1.0);float x=1.0-t;float e=1.0-sqrt(max(0.0,1.0-x*x));"            // circular shoulder: steepest at the rim
    +"float2 inner=max(hs-radius,float2(0.0));float2 q=d-clamp(d,-inner,inner);float2 n;"
    +"if(length(q)>0.001)n=q/length(q);else n=(abs(d.x)/max(hs.x,1.0)>abs(d.y)/max(hs.y,1.0))?float2(sign(d.x),0.0):float2(0.0,sign(d.y));"
    +"float2 off=n*e*bend;"                                                                       // pull from outside the rim
    +"float2 mid=(c-p)*0.035*(1.0-e);"                                                            // a hint of magnifying lens in the middle
    +"half4 g=content.eval(p+off+mid);half3 col=g.rgb;half a=g.a;"
    +"if(e>0.004){half4 r=content.eval(p+off*0.88+mid);half4 b=content.eval(p+off*1.12+mid);col=half3(r.r,g.g,b.b);a=max(max(r.a,g.a),b.a);}"   // red bends least, blue most
    +"float w=max(1.0,rim*0.08);float3 dd=(float3(-sd)-float3(0.7,1.5,2.3)*w)/w;float3 band=exp(-dd*dd);"
    +"float3 hue=band-float3(dot(band,float3(0.3333)));float lit=0.35+0.65*clamp(-n.y,0.0,1.0);"      // brighter along the top edge
    +"half3 prism=half3((hue*1.5+band*0.3)*0.06*lit);"
    +"float glow=e*e*0.08;"+"return half4(col+half3(glow)+prism,max(a,glow));}";

  View source;float radiusPx;int tint;boolean dark=true;float blurDp=3,bendDp=8,rimDp=22;   // enough blur that shapes behind read as soft light, not boxes
  final RenderNode node=new RenderNode("lens-glass");Object shader;boolean shaderFailed;
  final Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG),edge=new Paint(Paint.ANTI_ALIAS_FLAG),spec=new Paint(Paint.ANTI_ALIAS_FLAG);
  final Path shape=new Path();final RectF box=new RectF();final int[] me=new int[2],them=new int[2];int lastW,lastH;
  final float d;int lastSig;

  LensGlass(Context c,View source,float radiusDp,int tint){
    super(c);this.source=source;this.tint=tint;d=c.getResources().getDisplayMetrics().density;radiusPx=radiusDp<0?-1:radiusDp*d;setWillNotDraw(false);
    edge.setStyle(Paint.Style.STROKE);edge.setStrokeWidth(Math.max(1,0.8f*d));spec.setStyle(Paint.Style.STROKE);spec.setStrokeWidth(Math.max(1,1.4f*d));
    setOutlineProvider(new android.view.ViewOutlineProvider(){@Override public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),r(v.getHeight()));}});
  }
  float r(int h){return radiusPx<0?h/2f:radiusPx;}
  /**
   * Follows the content behind frame by frame: before each frame, if it has scrolled, flung, rubber-banded or moved
   * since the glass last drew, the glass redraws with it. Still content costs nothing.
   */
  int lastProbeSig;private RenderEffect fxCached;private int fxKey;
  final android.view.ViewTreeObserver.OnPreDrawListener follow=()->{
    if(source==null||!isShown())return true;
    // A fling advances after this point in the frame, so "still changing" counts too, not only "differs from drawn".
    int s=signature();if(s!=lastSig||s!=lastProbeSig)invalidate();lastProbeSig=s;return true;};
  @Override protected void onAttachedToWindow(){super.onAttachedToWindow();getViewTreeObserver().addOnPreDrawListener(follow);}
  @Override protected void onDetachedFromWindow(){getViewTreeObserver().removeOnPreDrawListener(follow);super.onDetachedFromWindow();}
  void setSource(View v){source=v;invalidate();}

  @Override protected void dispatchDraw(Canvas c){
    int w=getWidth(),h=getHeight();
    if(w>0&&h>0){
      if(w!=lastW||h!=lastH){lastW=w;lastH=h;float in=edge.getStrokeWidth()/2f;box.set(in,in,w-in,h-in);shape.reset();shape.addRoundRect(box,r(h)-in,r(h)-in,Path.Direction.CW);   // the rim sits fully inside, never clipped
        edge.setShader(new LinearGradient(0,0,0,h,new int[]{dark?0x8CFFFFFF:0xCCFFFFFF,dark?0x14FFFFFF:0x26FFFFFF,dark?0x40FFFFFF:0x66FFFFFF},new float[]{0,0.55f,1},Shader.TileMode.CLAMP));
        spec.setShader(new LinearGradient(0,0,0,h*0.5f,new int[]{dark?0x30FFFFFF:0x80FFFFFF,0x00FFFFFF},null,Shader.TileMode.CLAMP));}
      c.save();c.clipPath(shape);
      boolean drew=false;
      if(source!=null&&c.isHardwareAccelerated()&&source.isAttachedToWindow()&&source.getVisibility()==VISIBLE&&source.getAlpha()>0.02f)drew=refract(c,w,h);
      fill.setColor(tint);c.drawRect(0,0,w,h,fill);
      // A soft sheen across the top half, inside the glass.
      float in=1.6f*d;c.drawRoundRect(in,in,w-in,h-in,Math.max(0,r(h)-in),Math.max(0,r(h)-in),spec);
      c.restore();
      c.drawPath(shape,edge);
      lastSig=signature();
    }
    super.dispatchDraw(c);
  }
  int signature(){
    if(source==null)return 0;int s=source.getScrollY()*31+source.getScrollX();
    if(source instanceof android.view.ViewGroup&&((android.view.ViewGroup)source).getChildCount()>0){View k=((android.view.ViewGroup)source).getChildAt(0);s=s*31+Math.round(k.getTranslationY()*4)+k.getTop()*7;}
    source.getLocationInWindow(them);return s*31+them[0]*13+them[1]+Math.round(source.getAlpha()*100);
  }

  /** Records what's behind the glass (with a margin, so the rim has something to pull in), blurs and bends it. */
  boolean refract(Canvas c,int w,int h){
    int m=Math.round((bendDp+blurDp)*d*1.6f);
    getLocationInWindow(me);source.getLocationInWindow(them);
    node.setPosition(0,0,w+2*m,h+2*m);RecordingCanvas rc=node.beginRecording(w+2*m,h+2*m);
    try{rc.translate(m+them[0]-me[0]-source.getScrollX(),m+them[1]-me[1]-source.getScrollY());source.draw(rc);}catch(Throwable ignored){}finally{node.endRecording();}
    // The blur and lens only depend on the size and settings; a scroll just re-records the content under them.
    // Hashed by hand: Objects.hash boxed eight values into a new array on every draw of a scrolling bar.
    int key=((((((w*31+h)*31+m)*31+Float.floatToIntBits(blurDp))*31+Float.floatToIntBits(bendDp))*31+Float.floatToIntBits(rimDp))*31+Float.floatToIntBits(r(h)))*31+(shaderFailed?1:0);
    if(fxCached!=null&&key==fxKey){node.setRenderEffect(fxCached);c.save();c.translate(-m,-m);c.drawRenderNode(node);c.restore();return true;}
    float b=blurDp*d;RenderEffect blur=b>0.5f?RenderEffect.createBlurEffect(b,b,Shader.TileMode.CLAMP):null;
    RenderEffect fx=blur;
    if(Build.VERSION.SDK_INT>=33&&!shaderFailed){
      try{
        if(shader==null)shader=new RuntimeShader(SLAB);RuntimeShader s=(RuntimeShader)shader;
        s.setFloatUniform("origin",m,m);s.setFloatUniform("size",w,h);s.setFloatUniform("radius",r(h));
        s.setFloatUniform("rim",Math.min(rimDp*d,Math.min(w,h)*0.5f));s.setFloatUniform("bend",bendDp*d);
        RenderEffect lens=RenderEffect.createRuntimeShaderEffect(s,"content");fx=blur==null?lens:RenderEffect.createChainEffect(lens,blur);
      }catch(Throwable t){shaderFailed=true;}
    }
    node.setRenderEffect(fx);fxCached=fx;fxKey=key;
    c.save();c.translate(-m,-m);c.drawRenderNode(node);c.restore();
    return true;
  }
}
