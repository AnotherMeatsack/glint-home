package dev.glint.launcher;

import android.app.Activity;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.text.TextUtils;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.util.ArrayList;
import java.util.List;

/**
 * The iPhone app shell shared by Notes and Reminders: a navigation stack (push slides in from the right while the
 * page below parallaxes and dims; a swipe from the left edge drags back and springs to finish or cancel; system back
 * animates the same), pages with large titles that collapse into a small centred title over a blurred bar, card
 * sheets that stack the screen behind them, pull-down menus and alerts. The keyboard is followed frame by frame.
 */
abstract class NotesShell extends Activity {
  NotesUi.Pal p;FrameLayout root,stage,overlay;final ArrayList<Page> stack=new ArrayList<>();
  int insetTop,insetBottom;float ime,imeTarget;boolean imeAnimating;float d;final Handler h=new Handler(Looper.getMainLooper());
  Spring nav;Page navTop,navBelow;boolean navBusy;float stageRadius;Object backCallback;

  abstract int accentLight();
  abstract int accentDark();

  @Override protected void onCreate(Bundle state){
    super.onCreate(state);StudioMotion.activity(this);d=getResources().getDisplayMetrics().density;
    p=new NotesUi.Pal(NotesUi.night(this),accentLight(),accentDark());
    Window w=getWindow();w.setDecorFitsSystemWindows(false);w.setStatusBarColor(Color.TRANSPARENT);w.setNavigationBarColor(Color.TRANSPARENT);
    try{w.setNavigationBarContrastEnforced(false);w.setStatusBarContrastEnforced(false);}catch(Throwable ignored){}
    w.setBackgroundDrawable(new ColorDrawable(0xFF000000));w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING|WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
    WindowManager.LayoutParams lp=w.getAttributes();lp.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;w.setAttributes(lp);
    int light=WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
    root=new FrameLayout(this);root.setBackgroundColor(0xFF000000);
    stage=new FrameLayout(this);stage.setBackgroundColor(p.grouped);
    stage.setOutlineProvider(new ViewOutlineProvider(){@Override public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),stageRadius);}});
    root.addView(stage,new FrameLayout.LayoutParams(-1,-1));overlay=new FrameLayout(this);root.addView(overlay,new FrameLayout.LayoutParams(-1,-1));
    setContentView(root);
    try{w.getInsetsController().setSystemBarsAppearance(p.dark?0:light,light);}catch(Exception ignored){}
    root.setOnApplyWindowInsetsListener((v,in)->{
      Insets s=in.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());int im=in.getInsets(WindowInsets.Type.ime()).bottom;
      boolean changed=s.top!=insetTop||s.bottom!=insetBottom;insetTop=s.top;insetBottom=s.bottom;imeTarget=im;
      if(changed){for(Page pg:stack)pg.insets();for(int i=0;i<overlay.getChildCount();i++)if(overlay.getChildAt(i) instanceof Sheet)((Sheet)overlay.getChildAt(i)).insets();}
      if(!imeAnimating)setIme(im);
      return WindowInsets.CONSUMED;});
    // Follow the keyboard frame by frame, so bars and carets ride with it instead of jumping.
    root.setWindowInsetsAnimationCallback(new WindowInsetsAnimation.Callback(WindowInsetsAnimation.Callback.DISPATCH_MODE_STOP){
      @Override public void onPrepare(WindowInsetsAnimation a){if((a.getTypeMask()&WindowInsets.Type.ime())!=0)imeAnimating=true;}
      @Override public WindowInsets onProgress(WindowInsets in,List<WindowInsetsAnimation> running){
        boolean imeRunning=false;for(WindowInsetsAnimation a:running)if((a.getTypeMask()&WindowInsets.Type.ime())!=0)imeRunning=true;
        if(imeRunning){Insets nav=in.getInsets(WindowInsets.Type.navigationBars());setIme(Math.max(0,in.getInsets(WindowInsets.Type.ime()).bottom));}
        return in;}
      @Override public void onEnd(WindowInsetsAnimation a){if((a.getTypeMask()&WindowInsets.Type.ime())!=0){imeAnimating=false;setIme(imeTarget);}}
    });
    nav=new Spring(stage,1,this::applyNav,0.0012f);
    if(Build.VERSION.SDK_INT>=33){
      android.window.OnBackInvokedCallback cb=this::back;backCallback=cb;
      try{getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,cb);}catch(Exception ignored){}
    }
  }
  @Override protected void onDestroy(){
    if(Build.VERSION.SDK_INT>=33&&backCallback!=null)try{getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback((android.window.OnBackInvokedCallback)backCallback);}catch(Exception ignored){}
    for(Page pg:stack)pg.onRemoved();super.onDestroy();
  }
  void setIme(float v){ime=v;for(Page pg:stack)pg.ime(v);for(int i=0;i<overlay.getChildCount();i++){View o=overlay.getChildAt(i);if(o instanceof Sheet)((Sheet)o).ime(v);}}
  boolean keyboardUp(){return imeTarget>0;}

  Page top(){return stack.isEmpty()?null:stack.get(stack.size()-1);}
  boolean motion(){return StudioMotion.enabled(this);}
  int dp(float v){return Math.round(v*d);}

  // -------------------------------------------------------------------------------------------------------------
  // Navigation: one spring drives the push/pop, and a finger can take it over at any time.
  void setRoot(Page pg){for(Page x:stack){stage.removeView(x);x.onRemoved();}stack.clear();add(pg);pg.onShown();}
  void add(Page pg){stack.add(pg);stage.addView(pg,new FrameLayout.LayoutParams(-1,-1));pg.insets();pg.ime(ime);}
  /** Adds a page under the top one without animation (to restore a stack). */
  void addQuiet(Page pg){add(pg);if(stack.size()>1){Page below=stack.get(stack.size()-2);below.setVisibility(View.INVISIBLE);below.covered(1);}pg.onShown();}
  void push(Page pg){push(pg,null);}
  void push(Page pg,Runnable after){
    if(navBusy&&nav.running)nav.snap(nav.target);
    Page below=top();add(pg);navTop=pg;navBelow=below;if(below!=null)below.onCovered();
    pg.setVisibility(View.VISIBLE);navBusy=true;nav.snapQuiet(0);applyNav(0);
    nav.tune(new float[]{0.42f,1f}).to(1,()->{navBusy=false;if(top()!=pg)return;if(below!=null)below.setVisibility(View.INVISIBLE);if(after!=null)after.run();});
    pg.onShown();
  }
  void pop(){
    if(stack.size()<2){finish();return;}
    Page t=top(),b=stack.get(stack.size()-2);navTop=t;navBelow=b;b.setVisibility(View.VISIBLE);t.onLeaving();
    hideKeyboard();navBusy=true;nav.snapQuiet(nav.running?nav.value:1);nav.tune(new float[]{0.36f,1f}).to(0,()->finishPop(t,b));
  }
  /** Removes pages above `size` at once; the new top is shown as it was. */
  void trimTo(int size){while(stack.size()>Math.max(1,size)){Page x=stack.remove(stack.size()-1);stage.removeView(x);x.onRemoved();}Page t=top();if(t!=null){t.setVisibility(View.VISIBLE);t.covered(0);t.setTranslationX(0);t.onShown();}}
  /** Animates back to stack[index], dropping any pages in between without animation. */
  void popTo(int index){if(index<0||index>=stack.size()-1)return;while(stack.size()-2>index){Page x=stack.remove(stack.size()-2);stage.removeView(x);x.onRemoved();}pop();}
  void finishPop(Page t,Page b){navBusy=false;stack.remove(t);stage.removeView(t);t.onRemoved();b.setTranslationX(0);b.covered(0);b.onShown();}
  void applyNav(float t){
    if(navTop==null)return;float w=stage.getWidth();
    navTop.setTranslationX((1-t)*w);navTop.setTranslationZ(dp(2));navTop.edgeShadow(1-t);
    if(navBelow!=null){navBelow.setTranslationX(-0.3f*w*t);navBelow.covered(t);}
  }
  void backStart(){if(stack.size()<2)return;Page t=top(),b=stack.get(stack.size()-2);nav.stop();navTop=t;navBelow=b;b.setVisibility(View.VISIBLE);hideKeyboard();applyNav(nav.value);}
  void backDrag(float dx){float w=Math.max(1,stage.getWidth());nav.snapQuiet(1-Math.min(1,dx/w));}
  void backRelease(float vx){
    float w=Math.max(1,stage.getWidth());boolean commit=vx>500*d||(nav.value<0.55f&&vx>-250*d);Page t=navTop,b=navBelow;
    if(commit)t.onLeaving();
    nav.tune(new float[]{0.34f,1f}).fling(commit?0:1,-vx/w,commit?()->finishPop(t,b):()->{navBusy=false;if(b!=null&&top()==t)b.setVisibility(View.INVISIBLE);t.edgeShadow(0);});
    if(commit)Haptics.tick(stage);
  }

  @SuppressWarnings("deprecation") @Override public void onBackPressed(){back();}
  void back(){
    if(overlay.getChildCount()>0){View v=overlay.getChildAt(overlay.getChildCount()-1);
      if(v instanceof Menu){((Menu)v).dismiss(null);return;}
      if(v instanceof Sheet){((Sheet)v).cancel();return;}
      if("alert".equals(v.getTag())){Object c=v.getTag(R.id.rose_slot);if(c instanceof Runnable)((Runnable)c).run();return;}
      if(v.getTag() instanceof Runnable){((Runnable)v.getTag()).run();return;}
    }
    Page t=top();if(t!=null&&t.handleBack())return;
    if(stack.size()>1){pop();return;}
    finish();
  }

  /** Card stacking: the screen behind a sheet shrinks, rounds its corners and dims, as on iPhone. */
  void stack(float t){
    float w=stage.getWidth(),hh=stage.getHeight();if(w==0)return;t=Math.max(0,Math.min(1.05f,t));
    float s=1-0.075f*t;stage.setPivotX(w/2f);stage.setPivotY(0);stage.setScaleX(s);stage.setScaleY(s);stage.setTranslationY((insetTop+dp(8))*t);
    stageRadius=dp(12)*Math.min(1,t*1.6f);
    if(t>0.001f){if(!stage.getClipToOutline())stage.setClipToOutline(true);stage.invalidateOutline();}else stage.setClipToOutline(false);
    stage.setAlpha(1-(p.dark?0.25f:0.12f)*Math.min(1,t));
    // Light mode: the black behind a stacked card needs light status-bar icons, as on iPhone.
    if(!p.dark){boolean lightIcons=t>0.35f;if(lightIcons!=sheetBars){sheetBars=lightIcons;try{getWindow().getInsetsController().setSystemBarsAppearance(lightIcons?0:WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS,WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS);}catch(Exception ignored){}}}
  }
  boolean sheetBars;

  void hideKeyboard(){View f=getCurrentFocus();if(f!=null){getSystemService(InputMethodManager.class).hideSoftInputFromWindow(f.getWindowToken(),0);f.clearFocus();}}
  void showKeyboard(View v){v.requestFocus();v.post(()->{try{v.getWindowInsetsController().show(WindowInsets.Type.ime());}catch(Exception e){getSystemService(InputMethodManager.class).showSoftInput(v,0);}});}
  void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}

  // =============================================================================================================
  /** iOS 26 glass circle for bar buttons. */
  FrameLayout glass(String glyph,int glyphColor,String description,Runnable run){
    FrameLayout f=NotesUi.roundButton(this,p,p.dark?0xE62C2C2E:0xF5FFFFFF,glyphColor,glyph,description,run);return f;
  }
  /** iOS 26 glass capsule with a word (Edit, Done…). */
  TextView glassText(String text,boolean prominent,Runnable run){
    TextView t=Glint.text(this,text,17,prominent?620:500,prominent?0xFFFFFFFF:p.label);t.setGravity(Gravity.CENTER);t.setPadding(dp(16),0,dp(16),0);
    t.setBackground(prominent?NotesUi.round(p.accent,dp(22)):new NotesUi.OvalDrawable(p.dark?0xE62C2C2E:0xF5FFFFFF,p.dark?0x26FFFFFF:0x14000000){@Override public void draw(Canvas c){Rect b=getBounds();float r=b.height()/2f;c.drawRoundRect(b.left,b.top,b.right,b.bottom,r,r,fill);}@Override public void getOutline(Outline o){o.setRoundRect(getBounds(),getBounds().height()/2f);}});
    t.setElevation(dp(2));t.setOnClickListener(v->{if(run!=null)run.run();});NotesUi.pressScale(t,0.93f);t.setContentDescription(text);t.setMinWidth(dp(44));return t;
  }

  // =============================================================================================================
  /**
   * A navigation-stack page: a scroller holding a column, under a blurred bar with a small centred title that takes
   * over from the large title as you scroll; optional floating bottom bar. Handles the interactive back swipe.
   */
  static class Page extends FrameLayout {
    final NotesShell a;final NotesUi.Pal p;final float d;
    NotesScroller scroller;LinearLayout col;NotesUi.Bar nav;LinearLayout navLeft,navRight,bottom;TextView navTitle,large;final View dim;View shadow;
    static final int NAV=52,BAR=64;boolean hasBottom;float largeScale=1f;

    Page(NotesShell a){
      super(a);this.a=a;p=a.p;d=a.d;setBackgroundColor(p.grouped);setClickable(true);setClipChildren(false);
      dim=new View(a);dim.setBackgroundColor(0xFF000000);dim.setAlpha(0);dim.setVisibility(GONE);
      shadow=new View(a);shadow.setBackground(new GradientDrawable(GradientDrawable.Orientation.RIGHT_LEFT,new int[]{0x22000000,0x00000000}));shadow.setAlpha(0);shadow.setTranslationX(-dp(14));
    }
    int dp(float v){return Math.round(v*d);}

    void build(String title,boolean largeTitle,boolean bottomBar){
      scroller=new NotesScroller(a);col=new LinearLayout(a);col.setOrientation(LinearLayout.VERTICAL);scroller.addView(col,new FrameLayout.LayoutParams(-1,-2));
      addView(scroller,new LayoutParams(-1,-1));
      if(largeTitle){large=Glint.text(a,title,34,720,p.label);large.setPadding(dp(20),dp(2),dp(20),dp(10));large.setSingleLine();large.setEllipsize(TextUtils.TruncateAt.END);large.setAccessibilityHeading(true);col.addView(large);}
      nav=new NotesUi.Bar(a,p,scroller,true);
      navLeft=new LinearLayout(a);navLeft.setGravity(Gravity.CENTER_VERTICAL);navRight=new LinearLayout(a);navRight.setGravity(Gravity.CENTER_VERTICAL|Gravity.END);
      navTitle=Glint.text(a,title,17,640,p.label);navTitle.setSingleLine();navTitle.setEllipsize(TextUtils.TruncateAt.END);navTitle.setGravity(Gravity.CENTER);
      nav.addView(navTitle,new LayoutParams(-1,dp(NAV),Gravity.BOTTOM));
      nav.addView(navLeft,new LayoutParams(-2,dp(NAV),Gravity.BOTTOM|Gravity.START));nav.addView(navRight,new LayoutParams(-2,dp(NAV),Gravity.BOTTOM|Gravity.END));
      navLeft.setPadding(dp(12),0,0,0);navRight.setPadding(0,0,dp(12),0);
      addView(nav,new LayoutParams(-1,dp(NAV)));
      hasBottom=bottomBar;
      if(bottomBar){bottom=new LinearLayout(a);bottom.setGravity(Gravity.CENTER_VERTICAL);bottom.setPadding(dp(16),0,dp(16),0);bottom.setClipChildren(false);bottom.setClipToPadding(false);
        int edge=p.dark?0xFF000000:p.grouped;bottom.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,new int[]{NotesUi.alpha(edge,0.92f),NotesUi.alpha(edge,0.7f),NotesUi.alpha(edge,0f)}));
        addView(bottom,new LayoutParams(-1,dp(BAR),Gravity.BOTTOM));}
      addView(dim,new LayoutParams(-1,-1));addView(shadow,new LayoutParams(dp(14),-1));
      navTitle.setOnClickListener(v->scroller.scrollToTop());
      scroller.listener=this::scrolled;
      if(largeTitle){navTitle.setAlpha(0);nav.material(0);}else nav.material(0);
    }
    /** Adds a bar button to the left or right nav group. */
    View navButton(View v,boolean right){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(v instanceof TextView?-2:dp(44),dp(44));lp.leftMargin=right?dp(8):0;lp.rightMargin=right?0:dp(8);(right?navRight:navLeft).addView(v,lp);a.h.post(this::titlePadding);return v;}
    View backButton(String label){FrameLayout b=a.glass("chevron.left",p.label,"Back to "+label,a::pop);return navButton(b,false);}
    void titlePadding(){if(navTitle==null)return;int side=Math.max(navLeft.getWidth(),navRight.getWidth())+dp(4);navTitle.setPadding(side,0,side,0);}
    void setTitle(String t){if(navTitle!=null)navTitle.setText(t);if(large!=null)large.setText(t);}

    void scrolled(float y){
      if(large!=null){
        float lh=large.getHeight();float t=Math.max(0,Math.min(1,(y-lh*0.55f)/(lh*0.35f+1)));navTitle.setAlpha(t);
        float s=y<0?1+Math.min(0.1f,-y/(getHeight()*1.4f+1)):1f;if(s!=largeScale){largeScale=s;large.setPivotX(dp(20));large.setPivotY(large.getHeight());large.setScaleX(s);large.setScaleY(s);}
        nav.material(Math.min(1,(y-lh*0.4f)/(float)dp(14)));
      }else nav.material(Math.min(1,y/(float)dp(10)));
      nav.invalidate();
    }
    void insets(){
      LayoutParams lp=(LayoutParams)nav.getLayoutParams();lp.height=a.insetTop+dp(NAV);nav.setLayoutParams(lp);
      if(bottom!=null){LayoutParams bp=(LayoutParams)bottom.getLayoutParams();bp.height=a.insetBottom+dp(BAR);bottom.setLayoutParams(bp);bottom.setPadding(dp(16),0,dp(16),a.insetBottom);}
      col.setPadding(0,a.insetTop+dp(NAV),0,a.insetBottom+(hasBottom?dp(BAR):0)+dp(28));
      scroller.obscuredTop=a.insetTop+dp(NAV);scroller.obscuredBottom=a.insetBottom+(hasBottom?dp(BAR):0);
      post(this::titlePadding);
    }
    /** The keyboard moved (every frame while it animates). */
    void ime(float v){
      float lift=Math.max(0,v-a.insetBottom);if(bottom!=null)bottom.setTranslationY(-lift);
      scroller.setExtraBottom(v>0?v+(hasBottom?dp(BAR):0)-(hasBottom?0:0):0);
      View f=a.getCurrentFocus();if(f instanceof EditText&&v>0&&isAncestorOf(f))revealCaret((EditText)f,false);
    }
    boolean isAncestorOf(View v){ViewParent x=v.getParent();while(x!=null){if(x==this)return true;x=x.getParent();}return false;}
    /** Keeps an editor's caret above the keyboard and below the bar. */
    void revealCaret(EditText e,boolean animate){
      android.text.Layout l=e.getLayout();if(l==null||scroller==null)return;int sel=Math.max(0,e.getSelectionEnd());int line=l.getLineForOffset(sel);
      float top=scroller.topOf(e)+e.getTotalPaddingTop()+l.getLineTop(line),bottom=scroller.topOf(e)+e.getTotalPaddingTop()+l.getLineBottom(line);scroller.reveal(top,bottom,animate);
    }

    void onShown(){}
    void onCovered(){}
    void onLeaving(){}
    void onRemoved(){}
    boolean handleBack(){return false;}
    boolean swipeAnywhere(){return false;}
    void covered(float t){if(t<=0.001f){dim.setVisibility(GONE);}else{dim.setVisibility(VISIBLE);dim.setAlpha((p.dark?0.4f:0.12f)*t);}}
    void edgeShadow(float t){shadow.setAlpha(Math.max(0,Math.min(1,t>0.001f&&t<0.999f?1:0)));}

    // Interactive back.
    float gx,gy;boolean edge,gesture;VelocityTracker vt;
    boolean canGoBack(){return a.stack.size()>1&&a.top()==this&&a.overlay.getChildCount()==0;}
    boolean allowBackFrom(float x,float y){return x<dp(28)||swipeAnywhere();}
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

  // =============================================================================================================
  /** A card sheet from the bottom: round X to cancel, title, round check to confirm; drags down to dismiss. */
  static class Sheet extends FrameLayout {
    final NotesShell a;final NotesUi.Pal p;final View scrim;final LinearLayout panel,header;final NotesScroller scroll;final LinearLayout body;final Spring prog;final TextView title;
    boolean closing;float downY,startP;boolean dragging;VelocityTracker vt;View confirm;Runnable onCancel,onDone,onClosed;boolean full=true;
    Sheet(NotesShell a,String heading,boolean withDone){
      super(a);this.a=a;p=a.p;setClickable(true);
      scrim=new View(a);scrim.setBackgroundColor(0x00000000);scrim.setOnClickListener(v->cancel());addView(scrim,new LayoutParams(-1,-1));
      panel=new LinearLayout(a);panel.setOrientation(LinearLayout.VERTICAL);panel.setBackground(NotesUi.round(p.dark?0xFF1C1C1E:0xFFF2F2F7,a.dp(26)));panel.setClipToOutline(true);
      header=new LinearLayout(a);header.setGravity(Gravity.CENTER_VERTICAL);header.setPadding(a.dp(14),a.dp(14),a.dp(14),a.dp(6));
      FrameLayout x=a.glass("xmark",p.label,"Cancel",this::cancel);header.addView(x,new LinearLayout.LayoutParams(a.dp(44),a.dp(44)));
      title=Glint.text(a,heading,17,640,p.label);title.setGravity(Gravity.CENTER);title.setSingleLine();title.setEllipsize(TextUtils.TruncateAt.END);header.addView(title,new LinearLayout.LayoutParams(0,-2,1));
      if(withDone){confirm=NotesUi.roundButton(a,p,p.accent,0xFFFFFFFF,"checkmark","Done",this::done);header.addView(confirm,new LinearLayout.LayoutParams(a.dp(44),a.dp(44)));}
      else{View sp=new View(a);header.addView(sp,new LinearLayout.LayoutParams(a.dp(44),1));}
      panel.addView(header,new LinearLayout.LayoutParams(-1,-2));
      scroll=new NotesScroller(a);body=new LinearLayout(a);body.setOrientation(LinearLayout.VERTICAL);body.setPadding(0,a.dp(6),0,a.dp(30));scroll.addView(body,new FrameLayout.LayoutParams(-1,-2));
      panel.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
      addView(panel,new LayoutParams(-1,-1));
      prog=new Spring(this,0,this::apply,0.0015f).tune(new float[]{0.45f,0.9f});
    }
    void enableDone(boolean on){if(confirm!=null){confirm.setEnabled(on);confirm.setAlpha(on?1f:0.4f);}}
    void insets(){LayoutParams lp=(LayoutParams)panel.getLayoutParams();lp.topMargin=a.insetTop+a.dp(10);panel.setLayoutParams(lp);body.setPadding(0,a.dp(6),0,a.insetBottom+a.dp(30));}
    void ime(float v){scroll.setExtraBottom(Math.max(0,v-a.insetBottom));View f=a.getCurrentFocus();if(f instanceof EditText&&v>0&&isAncestorOf(f)){EditText e=(EditText)f;android.text.Layout l=e.getLayout();if(l!=null){int line=l.getLineForOffset(Math.max(0,e.getSelectionEnd()));float t=scroll.topOf(e)+e.getTotalPaddingTop();scroll.reveal(t+l.getLineTop(line),t+l.getLineBottom(line),false);}}}
    boolean isAncestorOf(View v){ViewParent x=v.getParent();while(x!=null){if(x==this)return true;x=x.getParent();}return false;}
    void apply(float t){float hh=Math.max(1,getHeight()>0?getHeight():a.overlay.getHeight());panel.setTranslationY((1-t)*hh);scrim.setBackgroundColor(Color.argb((int)(80*Math.max(0,Math.min(1,t))),0,0,0));a.stack(t);}
    void open(){a.overlay.addView(this,new LayoutParams(-1,-1));insets();ime(a.ime);a.hideKeyboard();if(!StudioMotion.enabled(a)){post(()->prog.snap(1));return;}post(()->{apply(0);prog.to(1);});}
    void cancel(){if(onCancel!=null)onCancel.run();close();}
    void done(){Haptics.confirm(this);if(onDone!=null)onDone.run();close();}
    void close(){if(closing)return;closing=true;a.hideKeyboard();prog.tune(new float[]{0.34f,1f}).to(0,()->{a.overlay.removeView(this);a.stack(0);if(onClosed!=null)onClosed.run();});}
    @Override public boolean onInterceptTouchEvent(MotionEvent e){
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN:downY=e.getRawY();startP=prog.value;dragging=false;if(vt!=null)vt.recycle();vt=VelocityTracker.obtain();vt.addMovement(e);return false;
        case MotionEvent.ACTION_MOVE:{if(vt!=null)vt.addMovement(e);float dy=e.getRawY()-downY;
          boolean onHeader=e.getY()<panel.getTop()+panel.getTranslationY()+header.getHeight();
          if(dy>ViewConfiguration.get(a).getScaledTouchSlop()&&(onHeader||!scroll.canScrollVertically(-1))&&e.getY()>panel.getTop()+panel.getTranslationY()){dragging=true;downY=e.getRawY();prog.stop();startP=prog.value;getParent().requestDisallowInterceptTouchEvent(true);return true;}return false;}
      }
      return false;
    }
    @Override public boolean onTouchEvent(MotionEvent e){
      if(!dragging)return super.onTouchEvent(e);if(vt!=null)vt.addMovement(e);float hh=Math.max(1,getHeight());
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_MOVE:{float np=startP-(e.getRawY()-downY)/hh;if(np>1)np=1+(np-1)*0.15f;prog.snapQuiet(np);return true;}
        case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:{vt.computeCurrentVelocity(1000);float v=vt.getYVelocity();dragging=false;if(v>900*a.d||prog.value<0.7f){prog.velocity=-v/hh;cancel();}else prog.tune(new float[]{0.4f,0.9f}).fling(1,-v/hh,null);return true;}
      }
      return true;
    }
  }

  // =============================================================================================================
  // Menus: iPhone's pull-down / context menu, springing out of the control that opened it.
  static final class Item {
    final String label,glyph;final Runnable run;boolean destructive,checked,disabled,section;String subtitle;int glyphColor;
    Item(String label,String glyph,Runnable run){this.label=label;this.glyph=glyph;this.run=run;}
    Item red(){destructive=true;return this;} Item check(boolean c){checked=c;return this;} Item sub(String s){subtitle=s;return this;} Item off(boolean v){disabled=v;return this;} Item tint(int c){glyphColor=c;return this;}
    static Item divider(){Item i=new Item(null,null,null);i.section=true;return i;}
  }
  static final class Menu extends FrameLayout {
    final LinearLayout card;final View scrim;final Spring prog;boolean closing;float pivotX,pivotY;final NotesUi.Pal p;
    Menu(NotesShell a,List<Item> items){
      super(a);p=a.p;setClickable(true);
      scrim=new View(a);scrim.setBackgroundColor(p.dark?0x40000000:0x14000000);scrim.setOnClickListener(v->dismiss(null));addView(scrim,new LayoutParams(-1,-1));
      card=new LinearLayout(a);card.setOrientation(LinearLayout.VERTICAL);card.setBackground(NotesUi.round(p.menu,a.dp(22)));card.setClipToOutline(true);card.setElevation(a.dp(24));card.setPadding(0,a.dp(6),0,a.dp(6));
      for(Item it:items){
        if(it.section){View sep=new View(a);sep.setBackgroundColor(p.menuGap);LinearLayout.LayoutParams sl=new LinearLayout.LayoutParams(-1,a.dp(6));sl.topMargin=sl.bottomMargin=a.dp(4);card.addView(sep,sl);continue;}
        LinearLayout row=new LinearLayout(a);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(a.dp(18),a.dp(it.subtitle!=null?7:0),a.dp(16),a.dp(it.subtitle!=null?7:0));row.setMinimumHeight(a.dp(46));
        int col=it.disabled?p.label3:it.destructive?p.red:p.label;
        ImageView ck=new ImageView(a);if(it.checked)ck.setImageDrawable(NotesUi.icon("checkmark",col));LinearLayout.LayoutParams cl=new LinearLayout.LayoutParams(a.dp(16),a.dp(16));cl.rightMargin=a.dp(10);row.addView(ck,cl);
        LinearLayout words=new LinearLayout(a);words.setOrientation(LinearLayout.VERTICAL);
        TextView t=NotesUi.line(a,it.label,17,430,col);words.addView(t);
        if(it.subtitle!=null){TextView s=NotesUi.line(a,it.subtitle,13,430,p.label2);s.setPadding(0,a.dp(2),0,0);words.addView(s);}
        row.addView(words,new LinearLayout.LayoutParams(0,-2,1));
        if(it.glyph!=null){ImageView g=new ImageView(a);g.setImageDrawable(NotesUi.icon(it.glyph,it.glyphColor!=0&&!it.disabled?it.glyphColor:col));LinearLayout.LayoutParams gl=new LinearLayout.LayoutParams(a.dp(21),a.dp(21));gl.leftMargin=a.dp(12);row.addView(g,gl);}
        row.setBackground(NotesUi.ripple(p,null));
        if(!it.disabled)row.setOnClickListener(v->{Haptics.tick(v);dismiss(it.run);});
        row.setContentDescription(it.label+(it.checked?", selected":""));
        card.addView(row,new LinearLayout.LayoutParams(-1,-2));
      }
      addView(card,new LayoutParams(a.dp(260),-2));
      prog=new Spring(this,0,this::apply,0.002f).tune(new float[]{0.36f,0.8f});
    }
    void apply(float v){float q=Math.max(0,Math.min(1,v));scrim.setAlpha(q);card.setAlpha(Math.min(1,q*1.6f));float s=0.25f+0.75f*v;card.setPivotX(pivotX);card.setPivotY(pivotY);card.setScaleX(s);card.setScaleY(s);}
    void show(FrameLayout host,Rect anchor,boolean preferAbove){
      host.addView(this,new LayoutParams(-1,-1));android.content.Context c=getContext();int dp10=NotesUi.dp(c,10);
      card.measure(MeasureSpec.makeMeasureSpec(NotesUi.dp(c,260),MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(host.getHeight(),MeasureSpec.AT_MOST));
      int w=((LayoutParams)card.getLayoutParams()).width,hgt=card.getMeasuredHeight();
      int x=anchor.centerX()>host.getWidth()/2?anchor.right-w:anchor.left;x=Math.max(dp10,Math.min(host.getWidth()-w-dp10,x));
      boolean above=preferAbove?anchor.top-hgt-dp10>NotesUi.dp(c,40):anchor.bottom+hgt+dp10>host.getHeight()-NotesUi.dp(c,30);
      int y=above?anchor.top-hgt-NotesUi.dp(c,8):anchor.bottom+NotesUi.dp(c,8);y=Math.max(NotesUi.dp(c,40),Math.min(host.getHeight()-hgt-dp10,y));
      LayoutParams lp=(LayoutParams)card.getLayoutParams();lp.leftMargin=x;lp.topMargin=y;card.setLayoutParams(lp);
      pivotX=Math.max(0,Math.min(w,anchor.centerX()-x));pivotY=above?hgt:0;
      Haptics.tick(host);
      if(!StudioMotion.enabled(c)){prog.snap(1);return;}
      apply(0);prog.to(1);
    }
    void dismiss(Runnable then){
      if(closing)return;closing=true;
      prog.tune(new float[]{0.24f,1f}).to(0,()->{ViewGroup g=(ViewGroup)getParent();if(g!=null)g.removeView(this);});
      if(then!=null)post(then);
    }
  }
  void menu(View anchor,List<Item> items){if(anchor==null)return;hideKeyboard();Menu m=new Menu(this,items);m.show(overlay,rectIn(anchor,overlay),false);}
  void menuAbove(View anchor,List<Item> items){if(anchor==null)return;Menu m=new Menu(this,items);m.show(overlay,rectIn(anchor,overlay),true);}
  static Rect rectIn(View v,View host){int[] a=new int[2],b=new int[2];v.getLocationInWindow(a);host.getLocationInWindow(b);return new Rect(a[0]-b[0],a[1]-b[1],a[0]-b[0]+v.getWidth(),a[1]-b[1]+v.getHeight());}

  // =============================================================================================================
  /** iPhone alert: title, message, optional text field, and buttons; appears scaling down into place. */
  interface Answer{void chose(int index,String text);}
  void alert(String title,String message,String[] buttons,int destructiveIndex,int boldIndex,Answer answer){prompt(title,message,null,null,buttons,destructiveIndex,boldIndex,answer);}
  void prompt(String title,String message,String initial,String hint,String[] buttons,int destructiveIndex,int boldIndex,Answer answer){
    FrameLayout layer=new FrameLayout(this);layer.setClickable(true);layer.setTag("alert");View dimv=new View(this);dimv.setBackgroundColor(p.dark?0x66000000:0x33000000);layer.addView(dimv,new FrameLayout.LayoutParams(-1,-1));
    LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setBackground(NotesUi.round(p.dark?0xF2262628:0xF7F4F4F6,dp(28)));box.setClipToOutline(true);box.setElevation(dp(20));
    LinearLayout words=new LinearLayout(this);words.setOrientation(LinearLayout.VERTICAL);words.setPadding(dp(20),dp(20),dp(20),dp(16));
    TextView t=Glint.text(this,title,17,640,p.label);t.setGravity(Gravity.CENTER);words.addView(t);
    if(message!=null&&!message.isEmpty()){TextView m=Glint.text(this,message,13,430,p.label);m.setGravity(Gravity.CENTER);m.setPadding(0,dp(4),0,0);m.setLineSpacing(0,1.15f);words.addView(m);}
    EditText field=null;
    if(initial!=null){field=new EditText(this);Glint.style(field,15,430,p.label);field.setText(initial);field.setHint(hint);field.setHintTextColor(p.label3);field.setSingleLine();field.setSelectAllOnFocus(true);
      field.setBackground(NotesUi.round(p.dark?0xFF1C1C1E:0xFFFFFFFF,dp(8)));field.setPadding(dp(10),dp(8),dp(10),dp(8));field.setTextCursorDrawable(NotesUi.cursor(this,p.accent));field.setImeOptions(EditorInfo.IME_ACTION_DONE);
      LinearLayout.LayoutParams fl=new LinearLayout.LayoutParams(-1,-2);fl.topMargin=dp(14);words.addView(field,fl);}
    box.addView(words);
    boolean row=buttons.length==2;LinearLayout bar=new LinearLayout(this);bar.setOrientation(row?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);bar.setPadding(dp(14),0,dp(14),dp(14));
    Spring[] s=new Spring[1];boolean[] done={false};EditText ff=field;
    Runnable[] choose=new Runnable[buttons.length];
    for(int i=0;i<buttons.length;i++){final int idx=i;
      TextView b=Glint.text(this,buttons[i],17,i==boldIndex?640:500,i==destructiveIndex?p.red:p.label);b.setGravity(Gravity.CENTER);b.setMinHeight(dp(48));
      b.setBackground(NotesUi.round(i==boldIndex&&i!=destructiveIndex?(p.dark?0x40767680:0x29767680):(p.dark?0x2E767680:0x1A767680),dp(24)));
      choose[i]=()->{if(done[0])return;done[0]=true;String text=ff==null?null:ff.getText().toString();hideKeyboard();s[0].tune(new float[]{0.22f,1f}).to(0,()->overlay.removeView(layer));if(answer!=null)answer.chose(idx,text);};
      b.setOnClickListener(v->choose[idx].run());NotesUi.pressScale(b,0.95f);
      LinearLayout.LayoutParams bl=row?new LinearLayout.LayoutParams(0,dp(48),1):new LinearLayout.LayoutParams(-1,dp(48));if(i>0){if(row)bl.leftMargin=dp(10);else bl.topMargin=dp(8);}
      bar.addView(b,bl);}
    box.addView(bar);
    int cancelIdx=0;for(int i=0;i<buttons.length;i++)if(buttons[i].equals("Cancel"))cancelIdx=i;int ci=cancelIdx;
    layer.setTag(R.id.rose_slot,(Runnable)()->choose[ci].run());
    if(field!=null){int bi=boldIndex;field.setOnEditorActionListener((v,id,e)->{if(bi>=0)choose[bi].run();return true;});
      if(answer!=null&&boldIndex>=0){View okv=bar.getChildAt(boldIndex);okv.setEnabled(!initial.trim().isEmpty()||hint==null);okv.setAlpha(okv.isEnabled()?1f:0.4f);
        field.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence q,int a,int b,int c){}public void onTextChanged(CharSequence q,int a,int b,int c){}public void afterTextChanged(android.text.Editable q){boolean on=q.toString().trim().length()>0;okv.setEnabled(on);okv.setAlpha(on?1f:0.4f);}});}}
    FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(dp(300),-2,Gravity.CENTER);layer.addView(box,lp);overlay.addView(layer,new FrameLayout.LayoutParams(-1,-1));
    // Ride above the keyboard when there is a text field.
    if(field!=null){layer.setOnApplyWindowInsetsListener(null);Runnable follow=new Runnable(){public void run(){if(layer.getParent()==null)return;box.setTranslationY(-Math.max(0,ime-insetBottom)/2f);layer.postOnAnimation(this);}};layer.postOnAnimation(follow);}
    s[0]=new Spring(layer,0,v->{dimv.setAlpha(Math.max(0,Math.min(1,v)));box.setAlpha(Math.max(0,Math.min(1,v)));float sc=done[0]?1f:1.15f-0.15f*v;box.setScaleX(sc);box.setScaleY(sc);},0.002f).tune(new float[]{0.32f,0.86f});
    s[0].to(1);
    if(field!=null){EditText f2=field;f2.postDelayed(()->{f2.requestFocus();showKeyboard(f2);},80);}
  }

  // =============================================================================================================
  /** Grouped settings-style row: optional coloured icon square, label, value, accessory. */
  LinearLayout formRow(String glyph,int glyphBg,String label,View accessory){
    LinearLayout r=new LinearLayout(this);r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(dp(16),dp(6),dp(14),dp(6));r.setMinimumHeight(dp(52));
    if(glyph!=null){FrameLayout sq=new FrameLayout(this);sq.setBackground(NotesUi.round(glyphBg,dp(8)));ImageView g=new ImageView(this);Drawable ic=NotesUi.icon(glyph,0xFFFFFFFF);
      if(ic instanceof NotesUi.Icon)((NotesUi.Icon)ic).cut(glyphBg);else if(ic instanceof MailViews.Icon)((MailViews.Icon)ic).cut(glyphBg);g.setImageDrawable(ic);int pd=dp(5);g.setPadding(pd,pd,pd,pd);sq.addView(g,new FrameLayout.LayoutParams(-1,-1));
      LinearLayout.LayoutParams sl=new LinearLayout.LayoutParams(dp(30),dp(30));sl.rightMargin=dp(14);r.addView(sq,sl);}
    LinearLayout words=new LinearLayout(this);words.setOrientation(LinearLayout.VERTICAL);TextView t=NotesUi.line(this,label,17,430,p.label);words.addView(t);r.addView(words,new LinearLayout.LayoutParams(0,-2,1));
    if(accessory!=null)r.addView(accessory);
    return r;
  }
  static TextView rowSubtitle(LinearLayout row){LinearLayout words=null;for(int i=0;i<row.getChildCount();i++)if(row.getChildAt(i) instanceof LinearLayout&&((LinearLayout)row.getChildAt(i)).getOrientation()==LinearLayout.VERTICAL){words=(LinearLayout)row.getChildAt(i);break;}
    if(words==null)return null;if(words.getChildCount()>1)return (TextView)words.getChildAt(1);NotesShell a=(NotesShell)row.getContext();TextView s=NotesUi.line(a,"",14,430,a.p.accent);s.setPadding(0,a.dp(1),0,0);words.addView(s);return s;}
  void addToCard(LinearLayout card,View row){if(card.getChildCount()>0){View sep=new View(this);sep.setBackgroundColor(p.sep);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,NotesUi.hairPx(this));lp.leftMargin=dp(row instanceof LinearLayout&&((LinearLayout)row).getChildAt(0) instanceof FrameLayout?60:16);card.addView(sep,lp);}card.addView(row,new LinearLayout.LayoutParams(-1,-2));}
  Drawable chevron(){MailViews.Icon ic=new MailViews.Icon("chevron.right",p.label3);ic.weight=2.4f;return ic;}
  ImageView chevronView(){ImageView ch=new ImageView(this);ch.setImageDrawable(chevron());ch.setLayoutParams(new LinearLayout.LayoutParams(dp(13),dp(13)));return ch;}
}
