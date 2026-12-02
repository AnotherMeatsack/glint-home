package dev.glint.launcher;

import android.content.Context;
import android.graphics.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;

/**
 * A page on Calendar's navigation stack: content under a translucent bar that blurs what scrolls beneath it, an
 * interactive back swipe from the left edge, and the dim it gets while another page slides over it.
 */
abstract class CalPage extends FrameLayout {
  final CalAppActivity a;final float d;final View dim;
  Bar nav;LinearLayout navLeft,navRight;TextView navTitle;View content;
  int insetTop,insetBottom;static final int NAV=52;

  CalPage(CalAppActivity a){
    super(a);this.a=a;d=a.getResources().getDisplayMetrics().density;setBackgroundColor(CalUi.PAGE_BG);setClickable(true);
    dim=new View(a);dim.setBackgroundColor(0xFF000000);dim.setAlpha(0);dim.setVisibility(GONE);
  }
  int dp(float v){return Math.round(v*d);}

  void chrome(View content,View blurSource){
    this.content=content;addView(content,new LayoutParams(-1,-1));
    nav=new Bar(a,blurSource);
    navLeft=new LinearLayout(a);navLeft.setGravity(Gravity.CENTER_VERTICAL);navRight=new LinearLayout(a);navRight.setGravity(Gravity.CENTER_VERTICAL|Gravity.END);
    navTitle=CalUi.text(a,"",17,640,CalUi.LABEL);navTitle.setSingleLine();navTitle.setEllipsize(TextUtils.TruncateAt.END);navTitle.setGravity(Gravity.CENTER);
    nav.addView(navTitle,new LayoutParams(-1,dp(NAV),Gravity.BOTTOM));
    nav.addView(navLeft,new LayoutParams(-2,dp(NAV),Gravity.BOTTOM|Gravity.START));nav.addView(navRight,new LayoutParams(-2,dp(NAV),Gravity.BOTTOM|Gravity.END));
    navLeft.setPadding(dp(4),0,0,0);navRight.setPadding(0,0,dp(6),0);
    addView(nav,new LayoutParams(-1,dp(NAV)));addView(dim,new LayoutParams(-1,-1));
  }
  void insets(int top,int bottom){
    insetTop=top;insetBottom=bottom;
    if(nav!=null){LayoutParams lp=(LayoutParams)nav.getLayoutParams();lp.height=top+dp(NAV);nav.setLayoutParams(lp);
      post(()->{int side=Math.max(navLeft.getWidth(),navRight.getWidth())+dp(4);navTitle.setPadding(side,0,side,0);});}
  }
  void onShown(){}
  void onRemoved(){}
  boolean handleBack(){return false;}
  void covered(float t){if(t<=0.001f){dim.setVisibility(GONE);}else{dim.setVisibility(VISIBLE);dim.setAlpha((CalUi.dark?0.45f:0.12f)*t);}}

  // Interactive back swipe from the left edge.
  float gx,gy;boolean edge,gesture;VelocityTracker vt;
  boolean canGoBack(){return a.stack.size()>1&&a.top()==this;}
  boolean allowBackFrom(float x){return x<dp(28);}
  @Override public boolean onInterceptTouchEvent(MotionEvent e){
    if(!canGoBack())return false;
    switch(e.getActionMasked()){
      case MotionEvent.ACTION_DOWN:gx=e.getX();gy=e.getY();gesture=false;edge=allowBackFrom(gx);if(vt!=null)vt.recycle();vt=VelocityTracker.obtain();vt.addMovement(e);return false;
      case MotionEvent.ACTION_MOVE:{if(vt!=null)vt.addMovement(e);if(!edge||gesture)return gesture;float dx=e.getX()-gx,dy=e.getY()-gy;int slop=ViewConfiguration.get(a).getScaledTouchSlop();
        if(dx>slop&&dx>Math.abs(dy)*1.2f){gesture=true;gx=e.getX();a.backStart();getParent().requestDisallowInterceptTouchEvent(true);return true;}
        if(Math.abs(dy)>slop*2||dx<-slop)edge=false;return false;}
    }
    return false;
  }
  @Override public boolean onTouchEvent(MotionEvent e){
    if(!gesture){
      if(canGoBack()&&e.getActionMasked()==MotionEvent.ACTION_DOWN){gx=e.getX();gy=e.getY();edge=allowBackFrom(gx);if(vt!=null)vt.recycle();vt=VelocityTracker.obtain();}
      if(canGoBack()&&edge&&e.getActionMasked()==MotionEvent.ACTION_MOVE){if(vt!=null)vt.addMovement(e);float dx=e.getX()-gx,dy=e.getY()-gy;if(dx>ViewConfiguration.get(a).getScaledTouchSlop()&&dx>Math.abs(dy)*1.2f){gesture=true;gx=e.getX();a.backStart();}}
      if(!gesture)return super.onTouchEvent(e)||canGoBack();
    }
    if(vt!=null)vt.addMovement(e);
    switch(e.getActionMasked()){
      case MotionEvent.ACTION_MOVE:a.backDrag(Math.max(0,e.getX()-gx));return true;
      case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:{float vx=0;if(vt!=null){vt.computeCurrentVelocity(1000);vx=vt.getXVelocity();}gesture=false;a.backRelease(e.getActionMasked()==MotionEvent.ACTION_CANCEL?-1:vx);return true;}
    }
    return true;
  }

  // ---------------------------------------------------------------------------------------------------------------
  /**
   * Translucent bar material: what scrolls beneath is recorded into a node each frame and blurred on the GPU, then
   * tinted in the light or dark bar colour, with a hairline that appears once content runs under it.
   */
  static class Bar extends FrameLayout {
    View source;final RenderNode node=new RenderNode("cal-bar");float material=1f,hairline=1f;final Paint tint=new Paint(),hair=new Paint();boolean top=true;
    Bar(Context c,View source){
      super(c);this.source=source;setWillNotDraw(false);setClipChildren(false);
      float r=CalUi.dp(c,24);node.setRenderEffect(RenderEffect.createBlurEffect(r,r,Shader.TileMode.CLAMP));
      tint.setColor(CalUi.BAR_TINT);hair.setColor(CalUi.dark?0x40FFFFFF:0x33000000);setClickable(true);
    }
    void material(float m){m=Math.max(0,Math.min(1,m));if(Math.abs(m-material)>0.004f){material=m;invalidate();}}
    @Override protected void dispatchDraw(Canvas c){
      int w=getWidth(),h=getHeight();
      if(material>0.01f){
        if(source!=null&&c.isHardwareAccelerated()&&source.getWidth()>0&&w>0&&h>0){
          float dx=getLeft()+getTranslationX()-source.getLeft()-source.getTranslationX(),dy=getTop()+getTranslationY()-source.getTop()-source.getTranslationY();
          node.setPosition(0,0,w,h);RecordingCanvas rc=node.beginRecording(w,h);
          try{rc.drawColor(CalUi.BG);rc.translate(-dx-source.getScrollX(),-dy-source.getScrollY());source.draw(rc);}finally{node.endRecording();}
          node.setAlpha(material);c.drawRenderNode(node);
        }
        int base=Color.alpha(CalUi.BAR_TINT);tint.setAlpha((int)(base*material));c.drawRect(0,0,w,h,tint);
        float t=Math.max(1,getResources().getDisplayMetrics().density*0.33f);hair.setAlpha((int)((CalUi.dark?0x40:0x33)*material*hairline));
        if(top)c.drawRect(0,h-t,w,h,hair);else c.drawRect(0,0,w,t,hair);
      }
      super.dispatchDraw(c);
    }
  }

  // ---------------------------------------------------------------------------------------------------------------
  /** A card sheet from the bottom: Cancel / title / action header, scrolling body, drag down to dismiss. */
  static class Sheet extends FrameLayout {
    final CalAppActivity a;final View scrim;final LinearLayout panel,body,header;final BounceScroll scroll;final Spring prog;final TextView title;TextView left,right;
    boolean closing,dragging;float downY,startP;VelocityTracker vt;
    Sheet(CalAppActivity a,String heading){
      super(a);this.a=a;setClickable(true);
      scrim=new View(a);scrim.setOnClickListener(v->requestClose());addView(scrim,new LayoutParams(-1,-1));
      panel=new LinearLayout(a);panel.setOrientation(LinearLayout.VERTICAL);panel.setBackground(CalUi.round(CalUi.SHEET_BG,a.dp(14)));panel.setClipToOutline(true);panel.setElevation(a.dp(12));
      View grab=new View(a);grab.setBackground(CalUi.round(CalUi.dark?0x66FFFFFF:0x40000000,a.dp(3)));LinearLayout.LayoutParams gl=new LinearLayout.LayoutParams(a.dp(36),a.dp(5));gl.gravity=Gravity.CENTER_HORIZONTAL;gl.topMargin=a.dp(6);panel.addView(grab,gl);
      header=new LinearLayout(a);header.setGravity(Gravity.CENTER_VERTICAL);header.setPadding(a.dp(6),0,a.dp(6),0);
      left=CalUi.barButton(a,"Cancel",false,this::requestClose);header.addView(left,new LinearLayout.LayoutParams(a.dp(96),-2));
      left.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
      title=CalUi.text(a,heading,17,640,CalUi.LABEL);title.setGravity(Gravity.CENTER);title.setSingleLine();title.setEllipsize(TextUtils.TruncateAt.END);header.addView(title,new LinearLayout.LayoutParams(0,-2,1));
      right=CalUi.barButton(a,"",true,null);right.setGravity(Gravity.CENTER_VERTICAL|Gravity.END);header.addView(right,new LinearLayout.LayoutParams(a.dp(96),-2));
      panel.addView(header,new LinearLayout.LayoutParams(-1,a.dp(50)));
      scroll=new BounceScroll(a);scroll.setVerticalScrollBarEnabled(false);body=new LinearLayout(a);body.setOrientation(LinearLayout.VERTICAL);body.setPadding(0,a.dp(10),0,a.dp(30));scroll.addView(body);
      panel.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
      addView(panel,new LayoutParams(-1,-1));
      prog=new Spring(this,0,this::apply,0.0015f).tune(new float[]{0.46f,0.9f});
    }
    void action(String label,Runnable run){right.setText(label);right.setContentDescription(label);right.setOnClickListener(v->{if(v.isEnabled()&&run!=null)run.run();});}
    void insets(){LayoutParams lp=(LayoutParams)panel.getLayoutParams();lp.topMargin=a.insetTop+a.dp(10);panel.setLayoutParams(lp);body.setPadding(0,a.dp(10),0,Math.max(a.insetBottom,a.ime)+a.dp(30));}
    void apply(float p){float h=Math.max(1,getHeight()>0?getHeight():a.overlay.getHeight());panel.setTranslationY((1-p)*h);scrim.setBackgroundColor(Color.argb((int)(80*Math.max(0,Math.min(1,p))),0,0,0));a.stackBehind(p);}
    void open(){a.sheet=this;a.overlay.addView(this,new LayoutParams(-1,-1));insets();if(!StudioMotion.enabled(a)){post(()->prog.snap(1));return;}apply(0);post(()->{apply(0);prog.to(1);});}
    /** Asks first when there are unsaved changes. */
    void requestClose(){close();}
    void close(){if(closing)return;closing=true;a.hideKeyboard();prog.tune(new float[]{0.34f,1f}).to(0,()->{a.overlay.removeView(this);if(a.sheet==this)a.sheet=null;a.stackBehind(0);onClosed();});}
    void onClosed(){}
    boolean dirty(){return false;}
    @Override public boolean onInterceptTouchEvent(MotionEvent e){
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN:downY=e.getRawY();startP=prog.value;dragging=false;if(vt!=null)vt.recycle();vt=VelocityTracker.obtain();vt.addMovement(e);return false;
        case MotionEvent.ACTION_MOVE:{if(vt!=null)vt.addMovement(e);float dy=e.getRawY()-downY;
          boolean onHeader=e.getY()<panel.getTop()+panel.getTranslationY()+header.getBottom();
          if(dy>ViewConfiguration.get(a).getScaledTouchSlop()&&(onHeader||!scroll.canScrollVertically(-1))&&scroll.getChildAt(0).getTranslationY()<=0.5f&&e.getY()>panel.getTop()+panel.getTranslationY()){dragging=true;downY=e.getRawY();prog.stop();startP=prog.value;a.hideKeyboard();return true;}
          return false;}
      }
      return false;
    }
    @Override public boolean onTouchEvent(MotionEvent e){
      if(!dragging)return super.onTouchEvent(e);if(vt!=null)vt.addMovement(e);float h=Math.max(1,getHeight());
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_MOVE:{float np=startP-(e.getRawY()-downY)/h;if(np>1)np=1+(np-1)*0.15f;if(dirty()&&np<1)np=1-(1-np)*0.35f;prog.snapQuiet(np);return true;}
        case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:{vt.computeCurrentVelocity(1000);float v=vt.getYVelocity();dragging=false;
          boolean go=v>900*a.d||prog.value<0.7f;
          if(go&&dirty()){prog.tune(new float[]{0.4f,0.9f}).fling(1,-v/h,null);requestClose();}
          else if(go){prog.velocity=-v/h;close();}
          else prog.tune(new float[]{0.4f,0.9f}).fling(1,-v/h,null);return true;}
      }
      return true;
    }
  }
}
