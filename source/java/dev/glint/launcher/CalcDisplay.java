package dev.glint.launcher;

import android.content.Context;
import android.graphics.*;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/**
 * The calculator's display: the big number, right-aligned and shrinking to fit as digits arrive (growing back on a
 * spring), and the smaller grey expression line above it. Swipe sideways to delete the last digit; hold to copy.
 */
final class CalcDisplay extends View {
  interface Listener{void swiped();void held(RectF number);}

  String main="0",expr="";boolean rad,highlight;int ink=0xFFFFFFFF,ink2=0xFF8E8E93;
  float maxMain,exprSize;final Paint mp=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.SUBPIXEL_TEXT_FLAG),ep=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.SUBPIXEL_TEXT_FLAG),
    hp=new Paint(Paint.ANTI_ALIAS_FLAG);
  final Spring size;float sizeValue=-1;Listener listener;
  final int slop;final long holdDelay;float downX,downY;boolean swiped,armed;final float d;
  final Runnable hold=new Runnable(){@Override public void run(){armed=false;if(listener!=null&&!"Error".equals(main))listener.held(numberBounds());}};

  CalcDisplay(Context c){
    super(c);d=c.getResources().getDisplayMetrics().density;
    Typeface tf=Glint.inter(c);mp.setTypeface(tf);ep.setTypeface(tf);
    try{mp.setFontVariationSettings("'wght' 300, 'opsz' 32");ep.setFontVariationSettings("'wght' 400, 'opsz' 22");}catch(Exception ignored){}
    mp.setFontFeatureSettings("'tnum', 'kern'");ep.setFontFeatureSettings("'tnum', 'kern'");
    mp.setLetterSpacing(-0.02f);
    slop=ViewConfiguration.get(c).getScaledTouchSlop();holdDelay=ViewConfiguration.getLongPressTimeout();
    size=new Spring(this,0,v->{sizeValue=v;invalidate();},0.2f).tune(new float[]{0.32f,1f});
    setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);setFocusable(true);
    setContentDescription("0");
  }

  void colors(int ink,int ink2){this.ink=ink;this.ink2=ink2;invalidate();}
  void sizes(float maxMainPx,float exprPx){maxMain=maxMainPx;exprSize=exprPx;sizeValue=-1;size.stop();invalidate();}

  void set(String main,String expr,boolean rad){
    boolean changed=!main.equals(this.main)||!expr.equals(this.expr)||rad!=this.rad;
    this.main=main;this.expr=expr;this.rad=rad;
    if(!changed)return;
    setContentDescription(main.equals("Error")?"Error":main.replace("-","minus "));
    float fit=fit();
    if(sizeValue<0)size.snapQuiet(fit);else if(Math.abs(size.target-fit)>0.5f)size.to(fit);
    invalidate();
  }
  void setHighlight(boolean on){if(highlight!=on){highlight=on;invalidate();}}

  float bottomPad(){return 4*d;}
  /** The largest size the height allows. */
  float cap(){float room=getHeight()-bottomPad()-exprSize*1.45f;return Math.max(12*d,Math.min(maxMain,room/0.8f));}
  float fit(){
    float cap=cap(),avail=getWidth()-pad();if(avail<=0)return cap;
    mp.setTextSize(cap);float w=mp.measureText(main);
    return w<=avail?cap:Math.max(cap*0.2f,cap*avail/w);
  }
  float pad(){return 2*d;}
  float drawSize(){float f=fit();return sizeValue<0?f:Math.min(sizeValue,f);}

  @Override protected void onSizeChanged(int w,int h,int ow,int oh){sizeValue=-1;size.stop();}

  @Override protected void onDraw(Canvas c){
    if(getWidth()==0)return;
    if(sizeValue<0){sizeValue=fit();size.snapQuiet(sizeValue);}
    float s=drawSize();mp.setTextSize(s);mp.setColor(ink);
    float right=getWidth()-pad(),baseline=getHeight()-bottomPad();
    float w=mp.measureText(main);
    if(highlight){hp.setColor((ink&0x00FFFFFF)|0x2E000000);float r=8*d;c.drawRoundRect(right-w-8*d,baseline-s*0.82f,right+6*d,baseline+s*0.12f,r,r,hp);}
    c.drawText(main,right-w,baseline,mp);
    // Expression line: shrinks a little, then shows its newest end.
    float exprBase=baseline-s*0.8f-exprSize*0.55f;
    if(!expr.isEmpty()){
      float es=exprSize;ep.setTextSize(es);ep.setColor(ink2);
      float avail=getWidth()-pad()*2;float ew=ep.measureText(expr);
      if(ew>avail){es=Math.max(exprSize*0.75f,es*avail/ew);ep.setTextSize(es);ew=ep.measureText(expr);}
      String show=expr;
      if(ew>avail){int i=0;while(i<expr.length()-1&&ep.measureText("…"+expr.substring(i))>avail)i++;show="…"+expr.substring(i);ew=ep.measureText(show);}
      c.drawText(show,right-ew,exprBase,ep);
    }
    if(rad){ep.setTextSize(Math.max(12*d,exprSize*0.7f));ep.setColor(ink2);c.drawText("Rad",pad()+4*d,baseline-s*0.05f,ep);}
  }

  RectF numberBounds(){
    float s=drawSize();mp.setTextSize(s);float right=getWidth()-pad(),baseline=getHeight()-bottomPad(),w=mp.measureText(main);
    return new RectF(right-w,baseline-s*0.78f,right,baseline);
  }

  @Override public boolean onTouchEvent(MotionEvent e){
    switch(e.getActionMasked()){
      case MotionEvent.ACTION_DOWN:downX=e.getX();downY=e.getY();swiped=false;armed=true;postDelayed(hold,holdDelay);return true;
      case MotionEvent.ACTION_MOVE:{
        float dx=e.getX()-downX,dy=e.getY()-downY;
        if(!swiped&&Math.abs(dx)>slop*1.2f&&Math.abs(dx)>Math.abs(dy)*1.2f){
          swiped=true;armed=false;removeCallbacks(hold);getParent().requestDisallowInterceptTouchEvent(true);
          if(listener!=null)listener.swiped();
        }else if(Math.hypot(dx,dy)>slop){armed=false;removeCallbacks(hold);}
        return true;
      }
      case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:removeCallbacks(hold);armed=false;return true;
    }
    return true;
  }
  /** TalkBack's double-tap-and-hold reaches the copy menu this way. */
  @Override public boolean performLongClick(){if(listener!=null&&!"Error".equals(main))listener.held(numberBounds());return true;}
  @Override protected void onDetachedFromWindow(){removeCallbacks(hold);size.stop();super.onDetachedFromWindow();}
}
