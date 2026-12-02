package dev.glint.launcher;

import android.graphics.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;

/**
 * A navigation-stack page: content under a blurred navigation bar and (optionally) a blurred toolbar. Handles the
 * interactive back swipe (from the left edge, or from anywhere when the page allows it) and the "row expands into the
 * page" reveal.
 */
abstract class MailPage extends FrameLayout {
  final MailActivity a;final float d;final MailStore store;
  MailViews.BlurBar nav,bar;LinearLayout navLeft,navRight,barRow;TextView navTitle;View content;final View dim;
  int insetTop,insetBottom;static final int NAV=44,BAR=50;
  Rect revealFrom;float revealT=1;boolean zoomed;final RectF clip=new RectF();float clipRadius;

  MailPage(MailActivity a){
    super(a);this.a=a;d=a.getResources().getDisplayMetrics().density;store=a.store;setBackgroundColor(MailViews.BG);setClickable(true);
    dim=new View(a);dim.setBackgroundColor(0xFF000000);dim.setAlpha(0);dim.setClickable(false);dim.setVisibility(GONE);
    setOutlineProvider(new ViewOutlineProvider(){@Override public void getOutline(View v,Outline o){o.setRoundRect(Math.round(clip.left),Math.round(clip.top),Math.round(clip.right),Math.round(clip.bottom),clipRadius);}});
  }
  int dp(float v){return Math.round(v*d);}

  /** Lays out content with a blurred nav bar on top and, optionally, a toolbar. */
  void chrome(View content,View blurSource,boolean toolbar){
    this.content=content;addView(content,new LayoutParams(-1,-1));
    nav=new MailViews.BlurBar(a,blurSource,true);
    navLeft=new LinearLayout(a);navLeft.setGravity(Gravity.CENTER_VERTICAL);navRight=new LinearLayout(a);navRight.setGravity(Gravity.CENTER_VERTICAL|Gravity.END);
    navTitle=Glint.text(a,"",17,620,MailViews.LABEL);navTitle.setSingleLine();navTitle.setEllipsize(TextUtils.TruncateAt.END);navTitle.setGravity(Gravity.CENTER);
    nav.addView(navTitle,new LayoutParams(-1,dp(NAV),Gravity.BOTTOM));
    nav.addView(navLeft,new LayoutParams(-2,dp(NAV),Gravity.BOTTOM|Gravity.START));nav.addView(navRight,new LayoutParams(-2,dp(NAV),Gravity.BOTTOM|Gravity.END));
    navLeft.setPadding(dp(6),0,0,0);navRight.setPadding(0,0,dp(8),0);
    addView(nav,new LayoutParams(-1,dp(NAV)));
    if(toolbar){bar=new MailViews.BlurBar(a,blurSource,false);barRow=new LinearLayout(a);barRow.setGravity(Gravity.CENTER_VERTICAL);barRow.setPadding(dp(8),0,dp(8),0);bar.addView(barRow,new LayoutParams(-1,dp(BAR),Gravity.TOP));addView(bar,new LayoutParams(-1,dp(BAR),Gravity.BOTTOM));}
    addView(dim,new LayoutParams(-1,-1));
    navTitle.setOnClickListener(v->scrollToTop());
  }
  void insets(int top,int bottom){
    insetTop=top;insetBottom=bottom;
    if(nav!=null){LayoutParams lp=(LayoutParams)nav.getLayoutParams();lp.height=top+dp(NAV);nav.setLayoutParams(lp);}
    if(bar!=null){LayoutParams lp=(LayoutParams)bar.getLayoutParams();lp.height=bottom+dp(BAR);bar.setLayoutParams(lp);}
    // Keep the title clear of the side buttons.
    if(navTitle!=null)post(()->{int side=Math.max(navLeft.getWidth(),navRight.getWidth())+dp(4);navTitle.setPadding(side,0,side,0);});
  }
  /** Back chevron with the previous page's title, like a UINavigationBar back item. */
  View back(String label){
    LinearLayout b=new LinearLayout(a);b.setGravity(Gravity.CENTER_VERTICAL);b.setMinimumHeight(dp(44));b.setPadding(dp(2),0,dp(8),0);
    ImageView ch=new ImageView(a);MailViews.Icon ic=MailViews.icon(a,"chevron.left",MailViews.BLUE);ic.weight=2.6f;ch.setImageDrawable(ic);b.addView(ch,new LinearLayout.LayoutParams(dp(24),dp(24)));
    TextView t=Glint.text(a,label,17,430,MailViews.BLUE);t.setSingleLine();t.setEllipsize(TextUtils.TruncateAt.END);t.setMaxWidth(dp(130));b.addView(t);
    b.setContentDescription("Back to "+label);b.setOnClickListener(v->a.pop());MailViews.pressFade(b);return b;
  }
  void title(String t){if(navTitle!=null)navTitle.setText(t);}

  void onShown(){}
  void onCovered(){}
  void onRemoved(){}
  boolean handleBack(){return false;}
  boolean swipeAnywhere(){return false;}
  void scrollToTop(){}
  void covered(float t){if(t<=0.001f){dim.setVisibility(GONE);}else{dim.setVisibility(VISIBLE);dim.setAlpha(0.32f*t);}}
  /** Rect (in stage coordinates) the page should collapse back into when closed, or null to slide. */
  Rect collapseTarget(){return revealFrom;}

  /** 0..1 reveal from `revealFrom`: the page's clip grows from the row to the full screen while its content follows. */
  void reveal(float t){
    revealT=t;
    if(revealFrom==null||t>=0.999f){if(getClipToOutline())setClipToOutline(false);if(content!=null)content.setTranslationY(0);if(nav!=null)nav.setAlpha(1);if(bar!=null)bar.setAlpha(1);setAlpha(1);return;}
    View parent=(View)getParent();float w=getWidth()>0?getWidth():parent==null?0:parent.getWidth(),h=getHeight()>0?getHeight():parent==null?0:parent.getHeight();float u=Math.max(0,t);
    clip.set(revealFrom.left+(0-revealFrom.left)*u,revealFrom.top+(0-revealFrom.top)*u,revealFrom.right+(w-revealFrom.right)*u,revealFrom.bottom+(h-revealFrom.bottom)*u);
    clipRadius=dp(14)*(1-u)+dp(2)*u;
    if(!getClipToOutline())setClipToOutline(true);invalidateOutline();
    if(content!=null)content.setTranslationY((revealFrom.top-insetTop-dp(NAV))*(1-u));
    float chromeA=Math.max(0,Math.min(1,(u-0.35f)/0.65f));if(nav!=null)nav.setAlpha(chromeA);if(bar!=null)bar.setAlpha(chromeA);
    setAlpha(Math.min(1,0.15f+u*2.5f));
  }

  // ---------------------------------------------------------------------------------------------------------------
  // Interactive back
  float gx,gy;boolean edge,gesture;VelocityTracker vt;
  boolean canGoBack(){return a.stack.size()>1&&a.top()==this;}
  boolean allowBackFrom(float x,float y){return x<dp(26)||swipeAnywhere();}
  @Override public boolean onInterceptTouchEvent(MotionEvent e){
    if(!canGoBack())return false;
    switch(e.getActionMasked()){
      case MotionEvent.ACTION_DOWN:gx=e.getX();gy=e.getY();gesture=false;edge=allowBackFrom(gx,gy);if(vt!=null)vt.recycle();vt=VelocityTracker.obtain();vt.addMovement(e);return false;
      case MotionEvent.ACTION_MOVE:{if(vt!=null)vt.addMovement(e);if(!edge||gesture)return gesture;float dx=e.getX()-gx,dy=e.getY()-gy;int slop=ViewConfiguration.get(a).getScaledTouchSlop();
        if(dx>slop&&dx>Math.abs(dy)*1.3f){gesture=true;gx=e.getX();a.backStart();getParent().requestDisallowInterceptTouchEvent(true);return true;}
        if(Math.abs(dy)>slop*2||dx<-slop)edge=false;return false;}
    }
    return false;
  }
  @Override public boolean onTouchEvent(MotionEvent e){
    if(!gesture){
      if(canGoBack()&&e.getActionMasked()==MotionEvent.ACTION_DOWN){gx=e.getX();gy=e.getY();edge=allowBackFrom(gx,gy);if(vt!=null)vt.recycle();vt=VelocityTracker.obtain();}
      if(canGoBack()&&edge&&e.getActionMasked()==MotionEvent.ACTION_MOVE){if(vt!=null)vt.addMovement(e);float dx=e.getX()-gx,dy=e.getY()-gy;if(dx>ViewConfiguration.get(a).getScaledTouchSlop()&&dx>Math.abs(dy)*1.3f){gesture=true;gx=e.getX();a.backStart();}}
      if(!gesture)return super.onTouchEvent(e)||canGoBack();
    }
    if(vt!=null)vt.addMovement(e);
    switch(e.getActionMasked()){
      case MotionEvent.ACTION_MOVE:a.backDrag(Math.max(0,e.getX()-gx));return true;
      case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:{float vx=0;if(vt!=null){vt.computeCurrentVelocity(1000);vx=vt.getXVelocity();}gesture=false;a.backRelease(e.getActionMasked()==MotionEvent.ACTION_CANCEL?-1:vx);return true;}
    }
    return true;
  }
}
