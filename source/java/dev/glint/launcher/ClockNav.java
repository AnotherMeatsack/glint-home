package dev.glint.launcher;

import android.content.Context;
import android.graphics.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;

/**
 * Clock navigation pieces: a page with a bar (large title that collapses into a small centred title over a blurred
 * bar), an iPhone navigation stack (push slides in from the right, the page below parallaxes and dims, swipe right
 * from anywhere drags back), and card sheets that stack the screen behind them and drag down to dismiss.
 */
final class ClockNav {
  private ClockNav(){}

  /** A scrolling page with a navigation bar. */
  static class Page extends FrameLayout {
    final ClockUi.Pal p;final boolean large;final float d;
    final ClockScroll scroll;final ClockUi.BlurBar bar;final LinearLayout left,right;final TextView small,big;final LinearLayout body;
    int insetTop,bottomSpace;final int barH;Runnable scrollHook;
    Page(Context c,ClockUi.Pal p,String title,boolean large,int background){
      super(c);this.p=p;this.large=large;d=c.getResources().getDisplayMetrics().density;setBackgroundColor(background);setClickable(true);
      barH=Math.round((large?52:56)*d);
      scroll=new ClockScroll(c);addView(scroll,new LayoutParams(-1,-1));
      big=ClockUi.text(c,title,34,720,p.label);big.setPadding(Math.round(16*d),Math.round(2*d),Math.round(16*d),Math.round(8*d));big.setSingleLine();big.setEllipsize(TextUtils.TruncateAt.END);
      big.setPivotX(0);big.setPivotY(0);
      if(large)scroll.content.addView(big,new LinearLayout.LayoutParams(-1,-2));
      body=new LinearLayout(c);body.setOrientation(LinearLayout.VERTICAL);scroll.content.addView(body,new LinearLayout.LayoutParams(-1,-2));
      bar=new ClockUi.BlurBar(c,p,scroll,false);bar.base=background;
      small=ClockUi.text(c,title,17,620,p.label);small.setGravity(Gravity.CENTER);small.setSingleLine();small.setEllipsize(TextUtils.TruncateAt.END);
      bar.addView(small,new LayoutParams(-1,barH,Gravity.BOTTOM));
      left=new LinearLayout(c);left.setGravity(Gravity.CENTER_VERTICAL);left.setPadding(Math.round(8*d),0,0,0);
      right=new LinearLayout(c);right.setGravity(Gravity.CENTER_VERTICAL|Gravity.END);right.setPadding(0,0,Math.round(12*d),0);
      bar.addView(left,new LayoutParams(-2,barH,Gravity.BOTTOM|Gravity.START));bar.addView(right,new LayoutParams(-2,barH,Gravity.BOTTOM|Gravity.END));
      addView(bar,new LayoutParams(-1,barH));
      small.setOnClickListener(v->scroll.scrollToTop());
      scroll.listener=this::scrolled;
      bar.material(0);if(large)small.setAlpha(0);
      insets(0,0);
    }
    void title(String t){small.setText(t);big.setText(t);}
    public void insets(int top,int bottom){
      insetTop=top;bottomSpace=bottom;
      LayoutParams lp=(LayoutParams)bar.getLayoutParams();lp.height=top+barH;bar.setLayoutParams(lp);
      scroll.content.setPadding(0,top+barH,0,bottom+Math.round(24*d));
      post(()->{int side=Math.max(left.getWidth(),right.getWidth())+Math.round(4*d);small.setPadding(side,0,side,0);});
    }
    void scrolled(float y){
      if(large){
        float h=Math.max(1,big.getHeight());float k=Glint.clamp((y-h*0.55f)/(h*0.35f),0,1);
        small.setAlpha(k);bar.material(Glint.clamp(y/(Math.max(1,h)),0,1));
        float s=y<0?1+Math.min(0.12f,-y/(1400*d)):1;big.setScaleX(s);big.setScaleY(s);
      }else bar.material(Glint.clamp(y/(10*d),0,1));
      bar.invalidate();if(scrollHook!=null)scrollHook.run();
    }
  }

  // --------------------------------------------------------------------------------------------------------------
  /** Navigation stack. */
  static final class Stack extends FrameLayout {
    final ArrayList<View> pages=new ArrayList<>();final Spring nav;View top,below;final View dim;boolean busy;
    float gx,gy;boolean gesture,maybe;VelocityTracker vt;final float d;
    Runnable onChange;
    Stack(Context c){
      super(c);d=c.getResources().getDisplayMetrics().density;
      dim=new View(c);dim.setBackgroundColor(0xFF000000);dim.setAlpha(0);dim.setVisibility(GONE);
      nav=new Spring(this,1,this::apply,0.0012f);
    }
    void root(View v){pages.add(v);addView(v,new LayoutParams(-1,-1));}
    View top(){return pages.isEmpty()?null:pages.get(pages.size()-1);}
    void push(View p){
      if(nav.running)nav.snap(nav.target);
      below=top();top=p;pages.add(p);
      if(dim.getParent()!=null)removeView(dim);addView(dim,new LayoutParams(-1,-1));dim.setVisibility(VISIBLE);
      addView(p,new LayoutParams(-1,-1));p.setTranslationZ(2*d);
      nav.snapQuiet(0);apply(0);Haptics.tick(this);
      nav.tune(new float[]{0.42f,1f}).to(1,()->{if(top()==p&&below!=null)below.setVisibility(INVISIBLE);dim.setVisibility(GONE);});
      if(onChange!=null)onChange.run();
    }
    boolean canPop(){return pages.size()>1;}
    void pop(){
      if(!canPop())return;top=top();below=pages.get(pages.size()-2);below.setVisibility(VISIBLE);dim.setVisibility(VISIBLE);
      final View t=top,b=below;nav.snapQuiet(nav.value>=0.999f?1:nav.value);
      nav.tune(new float[]{0.36f,1f}).to(0,()->finishPop(t,b));
    }
    void finishPop(View t,View b){pages.remove(t);removeView(t);b.setTranslationX(0);dim.setVisibility(GONE);top=b;below=null;if(onChange!=null)onChange.run();}
    void apply(float t){
      if(top==null)return;float w=getWidth();
      top.setTranslationX((1-t)*w);
      if(below!=null)below.setTranslationX(-0.3f*w*t);
      dim.setAlpha(0.18f*t);
    }
    @Override public boolean onInterceptTouchEvent(MotionEvent e){
      if(!canPop())return false;
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN:gx=e.getX();gy=e.getY();gesture=false;maybe=true;if(vt!=null)vt.recycle();vt=VelocityTracker.obtain();vt.addMovement(e);return false;
        case MotionEvent.ACTION_MOVE:{
          if(vt!=null)vt.addMovement(e);if(!maybe)return gesture;
          float dx=e.getX()-gx,dy=e.getY()-gy;int slop=ViewConfiguration.get(getContext()).getScaledTouchSlop();
          if(dx>slop&&dx>Math.abs(dy)*1.4f){gesture=true;gx=e.getX();start();getParent().requestDisallowInterceptTouchEvent(true);return true;}
          if(Math.abs(dy)>slop||dx<-slop)maybe=false;return false;}
      }
      return gesture;
    }
    void start(){top=top();below=pages.get(pages.size()-2);nav.stop();below.setVisibility(VISIBLE);dim.setVisibility(VISIBLE);apply(nav.value);}
    @Override public boolean onTouchEvent(MotionEvent e){
      if(!gesture)return super.onTouchEvent(e);
      if(vt!=null)vt.addMovement(e);
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_MOVE:{float w=Math.max(1,getWidth());nav.snapQuiet(1-Math.max(0,Math.min(1,(e.getX()-gx)/w)));return true;}
        case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:{
          float vx=0;if(vt!=null){vt.computeCurrentVelocity(1000);vx=vt.getXVelocity();}gesture=false;float w=Math.max(1,getWidth());
          boolean commit=e.getActionMasked()==MotionEvent.ACTION_UP&&(vx>500*d||(nav.value<0.55f&&vx>-250*d));final View t=top,b=below;
          nav.tune(new float[]{0.34f,1f}).fling(commit?0:1,-vx/w,commit?()->finishPop(t,b):()->{if(top()==t&&b!=null)b.setVisibility(INVISIBLE);dim.setVisibility(GONE);});
          if(commit)Haptics.tick(this);return true;}
      }
      return true;
    }
  }

  // --------------------------------------------------------------------------------------------------------------
  /** Where sheets live: the host shrinks the stage behind them. */
  interface SheetHost{FrameLayout overlay();void stackBehind(float t);int insetTop();int insetBottom();void sheetClosed(Sheet s);}

  /** A card that slides up over the screen; drag down (with velocity) to dismiss. */
  static class Sheet extends FrameLayout {
    final SheetHost host;final View scrim;final FrameLayout panel;final Spring prog;final float d;boolean closing,dragging;float downY,startP;VelocityTracker vt;
    final Stack stack;Runnable onClosed;
    Sheet(Context c,ClockUi.Pal p,SheetHost host){
      super(c);this.host=host;d=c.getResources().getDisplayMetrics().density;setClickable(true);
      scrim=new View(c);scrim.setOnClickListener(v->close());addView(scrim,new LayoutParams(-1,-1));
      panel=new FrameLayout(c);panel.setBackground(ClockUi.round(p.dark?0xFF1C1C1E:0xFFF2F2F7,14*d));panel.setClipToOutline(true);
      stack=new Stack(c);panel.addView(stack,new LayoutParams(-1,-1));
      addView(panel,new LayoutParams(-1,-1));
      prog=new Spring(this,0,this::apply,0.0015f).tune(new float[]{0.45f,0.92f});
    }
    int sheetBg(ClockUi.Pal p){return p.dark?0xFF1C1C1E:0xFFF2F2F7;}
    void insets(){LayoutParams lp=(LayoutParams)panel.getLayoutParams();lp.topMargin=host.insetTop()+Math.round(10*d);lp.bottomMargin=-Math.round(20*d);panel.setLayoutParams(lp);}
    void apply(float t){float h=Math.max(1,getHeight()>0?getHeight():host.overlay().getHeight());panel.setTranslationY((1-t)*h);scrim.setBackgroundColor(Color.argb((int)(100*Glint.clamp(t,0,1)),0,0,0));host.stackBehind(t);}
    void open(){host.overlay().addView(this,new LayoutParams(-1,-1));insets();panel.setTranslationY(Math.max(1,host.overlay().getHeight()));post(()->{apply(0);prog.to(1);});}
    void close(){
      if(closing)return;closing=true;View f=findFocus();if(f!=null){f.clearFocus();getContext().getSystemService(android.view.inputmethod.InputMethodManager.class).hideSoftInputFromWindow(getWindowToken(),0);}
      prog.tune(new float[]{0.34f,1f}).to(0,()->{host.overlay().removeView(this);host.stackBehind(0);host.sheetClosed(this);if(onClosed!=null)onClosed.run();});
    }
    /** Back: pop inside the sheet first. */
    boolean back(){if(stack.canPop()){stack.pop();return true;}cancel();return true;}
    void cancel(){close();}
    View scrollerAt(){View t=stack.top();if(t instanceof Page)return ((Page)t).scroll;return null;}
    @Override public boolean onInterceptTouchEvent(MotionEvent e){
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN:downY=e.getRawY();startP=prog.value;dragging=false;if(vt!=null)vt.recycle();vt=VelocityTracker.obtain();vt.addMovement(e);return false;
        case MotionEvent.ACTION_MOVE:{
          if(vt!=null)vt.addMovement(e);float dy=e.getRawY()-downY;View s=scrollerAt();boolean top=s==null||!s.canScrollVertically(-1);
          if(dy>ViewConfiguration.get(getContext()).getScaledTouchSlop()&&top&&e.getY()>panel.getTop()+panel.getTranslationY()){dragging=true;downY=e.getRawY();prog.stop();startP=prog.value;getParent().requestDisallowInterceptTouchEvent(true);return true;}
          return false;}
      }
      return false;
    }
    @Override public boolean onTouchEvent(MotionEvent e){
      if(!dragging)return super.onTouchEvent(e);if(vt!=null)vt.addMovement(e);float h=Math.max(1,getHeight());
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_MOVE:{float np=startP-(e.getRawY()-downY)/h;if(np>1)np=1+(np-1)*0.15f;prog.snapQuiet(np);return true;}
        case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:{
          float v=0;if(vt!=null){vt.computeCurrentVelocity(1000);v=vt.getYVelocity();}dragging=false;
          if(v>900*d||prog.value<0.7f){prog.velocity=-v/h;cancel();}else prog.tune(new float[]{0.4f,0.9f}).fling(1,-v/h,null);return true;}
      }
      return true;
    }
  }
}
