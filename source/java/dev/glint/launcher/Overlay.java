package dev.glint.launcher;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;

/**
 * Surfaces that float above Home. One progress value (0 closed … 1 open) drives both the surface and
 * Home's rack focus, so the two always move together, including while a finger drags.
 */
abstract class Overlay extends FrameLayout {
  /**
   * In book posture, the fold's band in window pixels (null otherwise). Modal surfaces sit in one half of the book
   * instead of across the crease: a folder in the half it was opened from, other panels in the half they choose.
   */
  static android.graphics.Rect bookFold;
  /** The half of the book containing {@code windowX}, in this view's own coordinates ({left, right}), or null. */
  int[] bookHalf(float windowX,int width){
    android.graphics.Rect f=bookFold;if(f==null||width<=0)return null;
    int[] at=new int[2];getLocationInWindow(at);
    int foldL=f.left-at[0],foldR=f.right-at[0],m=Glint.dp(getContext(),12);
    if(foldL<=m||foldR>=width-m)return null;
    return windowX<f.centerX()?new int[]{0,foldL}:new int[]{foldR,width};
  }
  interface Depth{void depth(Overlay o,float progress);}
  final Spring progress;float p;Depth depth;Runnable onClosed;boolean closing;
  float recede=1f;   // how far Home recedes when fully open (1 = full rack focus)
  float dim=1f;      // how much darker Home gets behind it (iPhone's folders blur Home but barely darken it)

  Overlay(Context c){
    super(c);setClickable(true);setFocusable(true);
    progress=new Spring(this,0,v->{p=v;apply(v);if(depth!=null)depth.depth(this,v);},0.0015f).tune(Spring.STANDARD);
  }
  abstract void apply(float p);

  void open(FrameLayout host){
    if(getParent()==null)host.addView(this,new FrameLayout.LayoutParams(-1,-1));
    closing=false;progress.tune(openPreset()).to(1);
  }
  float[] openPreset(){return Spring.STANDARD;}
  float[] closePreset(){return Spring.SNAPPY;}
  void close(){
    if(closing)return;closing=true;
    progress.tune(closePreset()).to(0,()->{ViewGroup parent=(ViewGroup)getParent();if(parent!=null)parent.removeView(this);if(onClosed!=null)onClosed.run();});
  }
  boolean back(){close();return true;}
  /** A closing surface never takes taps: no double actions, no catching a half-dismissed sheet. */
  float tapX,tapY;
  @Override protected void onAttachedToWindow(){super.onAttachedToWindow();WindowInsets in=getRootWindowInsets();if(in!=null)dispatchApplyWindowInsets(in);else requestApplyInsets();}
  @Override public boolean dispatchTouchEvent(MotionEvent e){
    if(closing){if(e.getActionMasked()!=MotionEvent.ACTION_DOWN){MotionEvent c=MotionEvent.obtain(e);c.setAction(MotionEvent.ACTION_CANCEL);super.dispatchTouchEvent(c);c.recycle();}return true;}
    // iPhone's tap-the-top: a tap on the status bar area scrolls this surface back to the start.
    int top=getRootWindowInsets()==null?0:getRootWindowInsets().getInsets(WindowInsets.Type.statusBars()).top;
    if(e.getActionMasked()==MotionEvent.ACTION_DOWN){tapX=e.getRawX();tapY=e.getRawY();}
    if(e.getActionMasked()==MotionEvent.ACTION_UP&&top>0&&tapY<top&&e.getRawY()<top+Glint.dp(getContext(),8)&&Math.hypot(e.getRawX()-tapX,e.getRawY()-tapY)<Glint.dp(getContext(),10)){scrollToTop();Haptics.tick(this);return true;}
    return super.dispatchTouchEvent(e);
  }
  void scrollToTop(){}

  // ------------------------------------------------------------------------------------------
  /** Bottom sheet with a grabber; drag down anywhere above the content's scroll top to dismiss. */
  static class Sheet extends Overlay {
    final View scrim;final LinearLayout panel,content;final ScrollView scroll;final TextView title;
    float downY,startP;VelocityTracker vt;boolean dragging;int slop;
    Sheet(Context c,String heading){
      super(c);slop=ViewConfiguration.get(c).getScaledTouchSlop();recede=0.55f;
      scrim=new View(c);scrim.setBackgroundColor(0x59000000);scrim.setContentDescription("Dismiss "+heading);scrim.setOnClickListener(v->close());addView(scrim,new LayoutParams(-1,-1));
      panel=new LinearLayout(c);panel.setOrientation(LinearLayout.VERTICAL);
      // iOS 26 sheet: a floating pane of dark Liquid Glass, inset from the screen's edges, every corner rounded.
      LiquidGlass.apply(panel,34,LiquidGlass.Style.REGULAR,0xD9141418);
      panel.setElevation(Glint.dp(c,16));   // no clip: the content is inset from the rounded corners, and a path clip costs every frame
      View grabber=new View(c);GradientDrawable g=new GradientDrawable();g.setColor(0x4DFFFFFF);g.setCornerRadius(Glint.dp(c,3));grabber.setBackground(g);
      LinearLayout.LayoutParams gp=new LinearLayout.LayoutParams(Glint.dp(c,38),Glint.dp(c,5));gp.gravity=Gravity.CENTER_HORIZONTAL;gp.topMargin=Glint.dp(c,8);panel.addView(grabber,gp);
      title=Glint.text(c,heading,22,700,Glint.INK);title.setAccessibilityHeading(true);title.setPadding(Glint.dp(c,22),Glint.dp(c,14),Glint.dp(c,22),Glint.dp(c,6));
      if(heading!=null&&!heading.isEmpty())panel.addView(title);
      scroll=new BounceScroll(c);scroll.setVerticalScrollBarEnabled(false);
      content=new LinearLayout(c);content.setOrientation(LinearLayout.VERTICAL);content.setPadding(Glint.dp(c,22),Glint.dp(c,6),Glint.dp(c,22),Glint.dp(c,28));
      scroll.addView(content);
      // The soft bottom edge is a plain gradient in the sheet's colour. A fading edge renders an extra offscreen layer
      // every frame and halves scrolling throughput.
      FrameLayout body=new FrameLayout(c);body.addView(scroll,new FrameLayout.LayoutParams(-1,-2));
      View fade=new View(c);fade.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,new int[]{0xE6141418,0x00141418}));
      body.addView(fade,new FrameLayout.LayoutParams(-1,Glint.dp(c,32),Gravity.BOTTOM));fade.setAlpha(0);
      Runnable edge=()->fade.setAlpha(scroll.canScrollVertically(1)?1:0);
      scroll.setOnScrollChangeListener((v,x,y,ox,oy)->edge.run());scroll.addOnLayoutChangeListener((v,l1,t1,r1,b1,l0,t0,r0,b0)->v.post(edge));
      panel.addView(body,new LinearLayout.LayoutParams(-1,-2));
      LayoutParams pp=new LayoutParams(-1,-2,Gravity.BOTTOM);pp.leftMargin=pp.rightMargin=pp.bottomMargin=Glint.dp(c,8);addView(panel,pp);
      setOnApplyWindowInsetsListener((v,in)->{android.graphics.Insets s=in.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.ime());content.setPadding(content.getPaddingLeft(),content.getPaddingTop(),content.getPaddingRight(),Glint.dp(c,20)+Math.max(0,s.bottom-Glint.dp(c,8)));LayoutParams lp=(LayoutParams)panel.getLayoutParams();lp.topMargin=s.top+Glint.dp(c,62);panel.setLayoutParams(lp);return in;});
    }
    /** On a wide window (tablet, unfolded) a sheet keeps a readable width, centred, instead of stretching edge to edge. */
    @Override protected void onMeasure(int ws,int hs){
      int w=MeasureSpec.getSize(ws),max=Glint.dp(getContext(),600);
      LayoutParams lp=(LayoutParams)panel.getLayoutParams();
      int want=w>max+Glint.dp(getContext(),16)?max:-1;
      if(lp.width!=want){lp.width=want;lp.gravity=Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL;}
      super.onMeasure(ws,hs);
    }
    @Override void apply(float v){
      scrim.setAlpha(Math.max(0,Math.min(1,v)));
      float h=panel.getHeight()>0?panel.getHeight():getHeight()>0?getHeight()*0.6f:getResources().getDisplayMetrics().heightPixels*0.6f;
      panel.setTranslationY((1-v)*(h+Glint.dp(getContext(),24)));
    }
    @Override float[] openPreset(){return new float[]{0.42f,0.88f};}
    @Override public boolean onInterceptTouchEvent(MotionEvent e){
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN:downY=e.getRawY();startP=p;dragging=false;if(vt!=null)vt.recycle();vt=VelocityTracker.obtain();vt.addMovement(e);return false;
        case MotionEvent.ACTION_MOVE:vt.addMovement(e);float dy=e.getRawY()-downY;
          if(dy>slop&&!scroll.canScrollVertically(-1)&&e.getY()>panel.getTop()+panel.getTranslationY()){dragging=true;downY=e.getRawY();startP=p;progress.stop();return true;}
          return false;
      }
      return false;
    }
    @Override public boolean onTouchEvent(MotionEvent e){
      if(!dragging)return super.onTouchEvent(e);
      if(vt!=null)vt.addMovement(e);
      float h=Math.max(1,panel.getHeight());
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_MOVE:{float dy=e.getRawY()-downY;float np=startP-dy/h;if(np>1)np=1+(np-1)*0.2f;progress.snapQuiet(np);return true;}
        case MotionEvent.ACTION_CANCEL:dragging=false;progress.tune(Spring.STANDARD).to(1);return true;
        case MotionEvent.ACTION_UP:{vt.computeCurrentVelocity(1000);float v=vt.getYVelocity();dragging=false;
          if(v>1100||p<0.6f){progress.velocity=-v/h;close();}else progress.tune(Spring.STANDARD).fling(1,-v/h,null);return true;}
      }
      return true;
    }
    @Override void scrollToTop(){scroll.smoothScrollTo(0,0);}
    LinearLayout row(){LinearLayout r=new LinearLayout(getContext());r.setGravity(Gravity.CENTER_VERTICAL);return r;}
    TextView section(String s){TextView t=Glint.caps(getContext(),s,Glint.INK3);t.setPadding(0,Glint.dp(getContext(),18),0,Glint.dp(getContext(),8));content.addView(t);return t;}
  }

  // ------------------------------------------------------------------------------------------
  /** Long-press menu anchored to an icon: the icon lifts, Home blurs, actions appear beside it. */
  static final class IconMenu extends Overlay {
    static final class Action{final String label;final Drawable icon;final Runnable run;final boolean destructive;Action(String l,Drawable i,Runnable r,boolean d){label=l;icon=i;run=r;destructive=d;}}
    final ImageView lifted;final LinearLayout card;final Rect anchor;final boolean above;float lift=1.08f;View anchorView;
    IconMenu(Context c,Bitmap icon,Rect anchorOnScreen,ArrayList<Action> actions){
      super(c);recede=0.85f;anchor=anchorOnScreen;
      setOnClickListener(v->close());
      lifted=new ImageView(c);lifted.setImageBitmap(icon);
      lifted.setOutlineProvider(new ViewOutlineProvider(){public void getOutline(View v,Outline o){int w=v.getWidth(),h=v.getHeight();o.setPath(Math.abs(w-h)<4?Squircle.icon(w):Squircle.path(new RectF(0,0,w,h),Glint.dp(c,26)));}});lifted.setElevation(Glint.dp(c,18));
      addView(lifted,new LayoutParams(anchor.width(),anchor.height()));
      card=new LinearLayout(c);card.setOrientation(LinearLayout.VERTICAL);LiquidGlass.apply(card,22,LiquidGlass.Style.REGULAR,0xC41C1C22);card.setClipToOutline(true);card.setElevation(Glint.dp(c,20));
      for(int i=0;i<actions.size();i++){
        Action a=actions.get(i);
        if(i>0){boolean group=a.label.isEmpty();boolean afterGroup=actions.get(i-1).label.isEmpty();if(!afterGroup){View div=new View(c);div.setBackgroundColor(group?0x59000000:0x1AFFFFFF);card.addView(div,new LinearLayout.LayoutParams(-1,group?Glint.dp(c,6):Math.max(1,Glint.dp(c,0.6f))));}if(group)continue;}
        LinearLayout row=new LinearLayout(c);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(Glint.dp(c,16),0,Glint.dp(c,14),0);row.setMinimumHeight(Glint.dp(c,46));
        TextView t=Glint.text(c,a.label,15.5f,450,a.destructive?Glint.ALERT:Glint.INK);t.setSingleLine();t.setEllipsize(TextUtils.TruncateAt.END);row.addView(t,new LinearLayout.LayoutParams(0,-2,1));
        if(a.icon!=null){ImageView iv=new ImageView(c);iv.setImageDrawable(a.icon);row.addView(iv,new LinearLayout.LayoutParams(Glint.dp(c,20),Glint.dp(c,20)));}
        row.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x22FFFFFF),null,new ColorDrawable(Color.WHITE)));
        // Silent and immediate, like every other launch from Home: no confirm buzz, no frame's wait before the shortcut opens.
        row.setOnClickListener(v->{if(closing)return;close();a.run.run();});
        row.setContentDescription(a.label);
        card.addView(row,new LinearLayout.LayoutParams(-1,-2));
      }
      // The window's own height above the navigation bar (split screen, a fold, a tablet on its side), not the display's.
      int screenH=c.getResources().getDisplayMetrics().heightPixels;
      try{WindowMetrics m=c.getSystemService(WindowManager.class).getCurrentWindowMetrics();screenH=m.getBounds().height()-m.getWindowInsets().getInsets(WindowInsets.Type.systemBars()).bottom;}catch(Throwable ignored){}
      above=anchor.bottom+Glint.dp(c,48)*Math.min(6,actions.size())+Glint.dp(c,40)>screenH;
      addView(card,new LayoutParams(Glint.dp(c,250),-2));
    }
    @Override protected void onLayout(boolean ch,int l,int t,int r,int b){
      super.onLayout(ch,l,t,r,b);
      int[] me=new int[2];getLocationOnScreen(me);
      lifted.layout(anchor.left-me[0],anchor.top-me[1],anchor.right-me[0],anchor.bottom-me[1]);
      int cw=card.getMeasuredWidth(),chh=card.getMeasuredHeight();
      int x=Math.max(Glint.dp(getContext(),16),Math.min(getWidth()-cw-Glint.dp(getContext(),16),anchor.centerX()-me[0]-Glint.dp(getContext(),30)));
      if(anchor.width()>cw)x=Math.max(anchor.left-me[0],anchor.right-me[0]-cw);   // wide anchors (widgets): align to their right edge
      int y=above?anchor.top-me[1]-Glint.dp(getContext(),12)-chh:anchor.bottom-me[1]+Glint.dp(getContext(),12);
      card.layout(x,y,x+cw,y+chh);
      card.setPivotX(Math.max(0,Math.min(cw,anchor.centerX()-me[0]-x)));card.setPivotY(above?chh:0);
    }
    @Override void apply(float v){
      float s=1+(lift-1)*v;lifted.setScaleX(s);lifted.setScaleY(s);
      // The menu grows out of the icon (its pivot sits on the icon), as iOS 26's glass menus do.
      card.setAlpha(Math.max(0,Math.min(1,v*2.2f)));float cs=0.25f+0.75f*v;card.setScaleX(cs);card.setScaleY(Math.max(0.12f,cs*cs));
      setBackgroundColor(Color.argb(Math.round(70*Math.max(0,Math.min(1,v))),0,0,0));
    }
    @Override float[] openPreset(){return Spring.EXPRESSIVE;}
  }

  // ------------------------------------------------------------------------------------------
  /** A folder that grows out of its icon. */
  static final class Folder extends Overlay {
    final LinearLayout panel;final TextView title;final Rect from;final LinearLayout body;final BounceScroll scroll;
    Folder(Context c,String name,Rect fromIcon){
      super(c);from=fromIcon;recede=1f;setOnClickListener(v->close());
      title=Glint.text(c,name,30,700,Glint.INK);title.setGravity(Gravity.CENTER);
      addView(title,new LayoutParams(-1,-2));
      panel=new LinearLayout(c);panel.setOrientation(LinearLayout.VERTICAL);LiquidGlass.apply(panel,34,LiquidGlass.Style.REGULAR,0x4D101014);panel.setClipToOutline(true);panel.setClickable(true);
      scroll=new BounceScroll(c);scroll.setVerticalScrollBarEnabled(false);scroll.setVerticalFadingEdgeEnabled(true);scroll.setFadingEdgeLength(Glint.dp(c,28));body=new LinearLayout(c);body.setOrientation(LinearLayout.VERTICAL);body.setPadding(Glint.dp(c,14),Glint.dp(c,16),Glint.dp(c,14),Glint.dp(c,16));scroll.addView(body);
      panel.addView(scroll,new LinearLayout.LayoutParams(-1,-1));
      addView(panel,new LayoutParams(-1,-1));
    }
    @Override protected void onMeasure(int ws,int hs){
      int w=MeasureSpec.getSize(ws),h=MeasureSpec.getSize(hs);
      // In book posture the folder opens in the half it came from, never across the crease.
      int[] half=bookHalf(from.centerX(),w);int room=half==null?w:half[1]-half[0];
      int pw=iphone?Math.round(room*0.78f):room-Glint.dp(getContext(),40);
      pw=Math.min(pw,Glint.dp(getContext(),iphone?440:600));   // a folder stays a folder on a wide screen
      title.measure(MeasureSpec.makeMeasureSpec(room,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(h,MeasureSpec.AT_MOST));
      // As tall as its contents, never taller than the room between the status bar and the gesture bar.
      body.measure(MeasureSpec.makeMeasureSpec(pw,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));
      android.view.WindowInsets in=getRootWindowInsets();int top=in==null?Glint.dp(getContext(),34):in.getInsets(android.view.WindowInsets.Type.systemBars()).top,bottom=in==null?Glint.dp(getContext(),16):in.getInsets(android.view.WindowInsets.Type.systemBars()).bottom;
      int roomH=h-top-bottom-title.getMeasuredHeight()-Glint.dp(getContext(),18+48);
      int ph=Math.min(iphone?Math.max(body.getMeasuredHeight(),pw):body.getMeasuredHeight(),roomH);   // iPhone's folder is a square page
      panel.measure(MeasureSpec.makeMeasureSpec(pw,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(ph,MeasureSpec.EXACTLY));
      setMeasuredDimension(w,h);
    }
    @Override protected void onLayout(boolean ch,int l,int t,int r,int b){
      int w=r-l,h=b-t;int pw=panel.getMeasuredWidth(),ph=panel.getMeasuredHeight();
      int[] half=bookHalf(from.centerX(),w);int left=half==null?0:half[0],right=half==null?w:half[1];
      int x=left+(right-left-pw)/2,y=(h-ph)/2+Glint.dp(getContext(),20);
      panel.layout(x,y,x+pw,y+ph);
      if(iphone)title.layout(x+Glint.dp(getContext(),6),y-title.getMeasuredHeight()-Glint.dp(getContext(),22),right-(x-left),y-Glint.dp(getContext(),22));
      else title.layout(left,y-title.getMeasuredHeight()-Glint.dp(getContext(),18),right,y-Glint.dp(getContext(),18));
      title.setPivotX(0);title.setPivotY(title.getHeight());
      int[] me=new int[2];getLocationOnScreen(me);
      panel.setPivotX(from.centerX()-me[0]-x);panel.setPivotY(from.centerY()-me[1]-y);
      apply(p);
    }
    @Override void apply(float v){
      float startScale=Math.max(0.12f,from.width()/(float)Math.max(1,panel.getWidth()));
      float s=startScale+(1-startScale)*v;panel.setScaleX(s);panel.setScaleY(s);
      panel.setAlpha(Math.max(0,Math.min(1,v*1.6f)));
      body.setAlpha(Math.max(0,Math.min(1,(v-0.35f)/0.65f)));
      title.setAlpha(Math.max(0,Math.min(1,(v-0.25f)/0.75f)));title.setTranslationY((1-v)*Glint.dp(getContext(),14));
    }
    @Override float[] openPreset(){return iphone?new float[]{0.4f,0.8f}:Spring.EXPRESSIVE;}
    /**
     * Made like iPhone's folders: a clear, bright glass square about three-quarters of the screen wide, three apps
     * to a row, the name large and left-aligned above it; Home blurs behind but keeps its colour.
     */
    boolean iphone;
    Folder iphone(){
      iphone=true;dim=0.3f;
      Context c=getContext();
      LiquidGlass.apply(panel,38,LiquidGlass.Style.CLEAR,0x26FFFFFF);
      title.setGravity(Gravity.START);title.setTextSize(34);title.setTypeface(Glint.inter(c),android.graphics.Typeface.BOLD);
      scroll.setVerticalFadingEdgeEnabled(false);body.setPadding(Glint.dp(c,10),Glint.dp(c,18),Glint.dp(c,10),Glint.dp(c,10));
      return this;
    }
  }
}
