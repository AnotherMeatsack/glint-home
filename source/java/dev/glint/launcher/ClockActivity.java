package dev.glint.launcher;

import android.Manifest;
import android.app.Activity;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.os.*;
import android.view.*;
import android.widget.*;

/**
 * Clock, after iPhone's: World Clock, Alarms, Stopwatch and Timers under a floating tab bar. Sheets (add alarm, choose
 * a city, sounds) slide up as cards over the stacked screen.
 *
 * Launch with {@code new Intent(ctx, ClockActivity.class)}; optional extra {@link #EXTRA_TAB} (0 World Clock, 1 Alarms,
 * 2 Stopwatch, 3 Timers). Alarms ring through {@link ClockReceiver}, {@link ClockRingService} and
 * {@link ClockRingActivity}; see {@link ClockSchedule}.
 */
public class ClockActivity extends Activity implements ClockNav.SheetHost {
  static final String EXTRA_TAB="tab";
  static final int TAB_WORLD=0,TAB_ALARMS=1,TAB_STOPWATCH=2,TAB_TIMERS=3;
  static final int REQ_NOTIFY=61;

  /** A tab's page. */
  interface Tab{View view();void insets(int top,int bottom);void visible(boolean on);default boolean back(){return false;}}

  ClockUi.Pal p;float d;FrameLayout root,stage,overlay;TabBar tabs;final Tab[] pages=new Tab[4];int current=-1;
  int insetTop,insetBottom,ime;boolean resumed;ClockNav.Sheet sheet;

  @Override protected void onCreate(Bundle state){
    super.onCreate(state);StudioMotion.activity(this);d=getResources().getDisplayMetrics().density;p=ClockUi.pal(this);
    Window w=getWindow();w.setDecorFitsSystemWindows(false);w.setStatusBarColor(Color.TRANSPARENT);w.setNavigationBarColor(Color.TRANSPARENT);
    try{w.setNavigationBarContrastEnforced(false);w.setStatusBarContrastEnforced(false);}catch(Throwable ignored){}
    w.setBackgroundDrawable(new ColorDrawable(0xFF000000));w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING|WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
    WindowManager.LayoutParams lp=w.getAttributes();lp.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;w.setAttributes(lp);
    w.getDecorView();   // the insets controller needs the decor; before it exists this throws on some phones
    if(w.getInsetsController()!=null){int light=WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;w.getInsetsController().setSystemBarsAppearance(p.dark?0:light,light);}

    root=new FrameLayout(this);root.setBackgroundColor(0xFF000000);
    stage=new FrameLayout(this);stage.setBackgroundColor(p.bg);
    stage.setOutlineProvider(new ViewOutlineProvider(){@Override public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),stageRadius);}});
    root.addView(stage,new FrameLayout.LayoutParams(-1,-1));
    overlay=new FrameLayout(this);root.addView(overlay,new FrameLayout.LayoutParams(-1,-1));
    pages[TAB_WORLD]=new ClockWorld(this);pages[TAB_ALARMS]=new ClockAlarms(this);pages[TAB_STOPWATCH]=new ClockStopwatch(this);pages[TAB_TIMERS]=new ClockTimers(this);
    tabs=new TabBar(this);
    for(Tab t:pages){stage.addView(t.view(),new FrameLayout.LayoutParams(-1,-1));t.view().setVisibility(View.INVISIBLE);if(t.view() instanceof ClockNav.Page)((ClockNav.Page)t.view()).scrollHook=tabs::invalidate;}
    stage.addView(tabs,new FrameLayout.LayoutParams(-1,Math.round(64*d),Gravity.BOTTOM));stage.setClipChildren(false);
    setContentView(root);
    root.setOnApplyWindowInsetsListener((v,in)->{
      Insets s=in.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());int im=in.getInsets(WindowInsets.Type.ime()).bottom;
      boolean changed=s.top!=insetTop||s.bottom!=insetBottom;insetTop=s.top;insetBottom=s.bottom;ime=im;
      if(changed)applyInsets();
      return in;
    });
    int tab=getIntent().getIntExtra(EXTRA_TAB,ClockStore.prefs(this).getInt("tab",TAB_ALARMS));
    applyInsets();select(Math.max(0,Math.min(3,tab)),false);
    ClockSchedule.scheduleAll(this,ClockSchedule.MODE_NORMAL);   // safety net: re-arm every alarm whenever Clock opens
  }
  @Override protected void onNewIntent(Intent i){super.onNewIntent(i);setIntent(i);if(i.hasExtra(EXTRA_TAB)){if(sheet!=null)sheet.close();select(Math.max(0,Math.min(3,i.getIntExtra(EXTRA_TAB,current))),true);}}

  void applyInsets(){
    int tabH=Math.round(64*d),margin=Math.round(8*d);
    FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)tabs.getLayoutParams();lp.bottomMargin=insetBottom+margin;lp.leftMargin=lp.rightMargin=Math.round(22*d);tabs.setLayoutParams(lp);
    int bottom=insetBottom+margin+tabH;
    for(Tab t:pages)t.insets(insetTop,bottom);
    if(sheet!=null)sheet.insets();
  }

  void select(int i,boolean animate){
    if(i==current)return;int old=current;current=i;ClockStore.prefs(this).edit().putInt("tab",i).apply();
    for(int k=0;k<4;k++){View v=pages[k].view();if(k==i){v.setVisibility(View.VISIBLE);if(animate&&StudioMotion.enabled(this)){v.setAlpha(0.4f);Spring.to(v,Spring.ALPHA,1,new float[]{0.22f,1f});}else v.setAlpha(1);}else v.setVisibility(View.INVISIBLE);}
    if(old>=0)pages[old].visible(false);
    if(resumed)pages[i].visible(true);
    tabs.select(i,animate);
    View src=pages[i].view();tabs.source=src instanceof ClockNav.Page?((ClockNav.Page)src).scroll:src;tabs.invalidate();
  }

  @Override protected void onResume(){
    super.onResume();resumed=true;if(current>=0)pages[current].visible(true);ClockRing.cancelTimerLive(this);
    for(Tab t:pages)if(t instanceof ClockAlarms)((ClockAlarms)t).refresh();
  }
  @Override protected void onPause(){
    resumed=false;if(current>=0)pages[current].visible(false);
    if(ClockStore.timer(this).state==1)ClockRing.timerLive(this);
    super.onPause();
  }

  @SuppressWarnings("deprecation") @Override public void onBackPressed(){
    if(overlay.getChildCount()>0){View top=overlay.getChildAt(overlay.getChildCount()-1);if(top instanceof ClockUi.Menu){((ClockUi.Menu)top).dismiss();return;}}
    if(sheet!=null){sheet.back();return;}
    if(current>=0&&pages[current].back())return;
    super.onBackPressed();
  }

  /** Ask for notifications once (alarms can't be shown without them). */
  void askNotifications(){
    if(android.os.Build.VERSION.SDK_INT<33||checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED)return;
    requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},REQ_NOTIFY);
  }
  @Override public void onRequestPermissionsResult(int code,String[] perms,int[] res){super.onRequestPermissionsResult(code,perms,res);((ClockAlarms)pages[TAB_ALARMS]).refresh();}

  // ---------------- sheets ----------------
  void openSheet(ClockNav.Sheet s){
    if(sheet!=null)return;
    sheet=s;
    stage.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    s.open();
  }
  float stageRadius;
  @Override public FrameLayout overlay(){return overlay;}
  @Override public int insetTop(){return insetTop;}
  @Override public int insetBottom(){return insetBottom;}
  @Override public void sheetClosed(ClockNav.Sheet s){
    if(sheet!=s)return;
    sheet=null;
    stage.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
  }
  /** The screen behind a sheet shrinks, rounds its corners and dims, as on iPhone. */
  @Override public void stackBehind(float t){
    float w=stage.getWidth();if(w==0)return;t=Math.max(0,Math.min(1.05f,t));
    float s=1-0.07f*t;stage.setPivotX(w/2f);stage.setPivotY(0);stage.setScaleX(s);stage.setScaleY(s);stage.setTranslationY((insetTop+4*d)*t);
    stageRadius=12*d*Math.min(1,t*1.6f);
    if(t>0.001f){if(!stage.getClipToOutline())stage.setClipToOutline(true);stage.invalidateOutline();}else stage.setClipToOutline(false);
    stage.setAlpha(1-0.2f*Math.min(1,t));
  }

  // ---------------- tab bar ----------------
  /** iOS 26 tab bar: a floating glass capsule; the selected tab sits on a lighter pill that springs across. */
  final class TabBar extends FrameLayout {
    final String[] names={"World Clock","Alarms","Stopwatch","Timers"},glyphs={"globe","alarm","stopwatch","timer"};
    final LinearLayout row;final ImageView[] icons=new ImageView[4];final TextView[] labels=new TextView[4];final Paint pill=new Paint(Paint.ANTI_ALIAS_FLAG);
    final RenderNode node=new RenderNode("clock-tabs");View source;final Paint tint=new Paint();float pos;final Spring spring;
    TabBar(Context c){
      super(c);setWillNotDraw(false);setClipToOutline(false);slop=ViewConfiguration.get(c).getScaledTouchSlop();   // the glass bubble stands out over the edges
      setOutlineProvider(new ViewOutlineProvider(){@Override public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),v.getHeight()/2f);}});
      setElevation(8*d);float r=22*d;node.setRenderEffect(RenderEffect.createBlurEffect(r,r,Shader.TileMode.CLAMP));
      tint.setColor(p.dark?0xA6262628:0xC7F7F7F9);pill.setColor(p.dark?0x26FFFFFF:0x14000000);
      row=new LinearLayout(c);row.setPadding(Math.round(4*d),0,Math.round(4*d),0);
      for(int i=0;i<4;i++){
        final int k=i;LinearLayout item=new LinearLayout(c);item.setOrientation(LinearLayout.VERTICAL);item.setGravity(Gravity.CENTER);
        ImageView ic=new ImageView(c);icons[i]=ic;item.addView(ic,new LinearLayout.LayoutParams(Math.round(27*d),Math.round(27*d)));
        TextView t=Glint.text(c,names[i],10,620,p.label);t.setGravity(Gravity.CENTER);t.setSingleLine();t.setPadding(0,Math.round(1*d),0,0);labels[i]=t;item.addView(t);
        item.setContentDescription(names[i]);item.setOnClickListener(v->{if(current!=k){Haptics.tick(v);ClockActivity.this.select(k,true);}else{View pv=pages[k].view();if(pv instanceof ClockNav.Page)((ClockNav.Page)pv).scroll.scrollToTop();}});
        StudioMotion.press(item,0.9f);
        row.addView(item,new LinearLayout.LayoutParams(0,-1,1));
      }
      addView(row,new LayoutParams(-1,-1));
      spring=new Spring(this,0,v->{pos=v;invalidate();},0.001f).tune(new float[]{0.4f,0.8f});
      lift=new Spring(this,0,v->{liftK=v;invalidate();},0.003f).tune(new float[]{0.32f,0.72f});
      rimP.setStyle(Paint.Style.STROKE);
    }
    // ---- Liquid Glass drag: hold or drag across the bar and the highlight lifts into a lens that follows the finger.
    final int slop;Spring lift;float liftK,downX,downY;boolean lifted,tracking;int near=-1;final Runnable liftLater=this::liftUp;
    final RenderNode lensNode=new RenderNode("clock-lens");Object lensShader;boolean lensFailed;
    final Paint glassP=new Paint(Paint.ANTI_ALIAS_FLAG),rimP=new Paint(Paint.ANTI_ALIAS_FLAG),shadowP=new Paint(Paint.ANTI_ALIAS_FLAG);final Path bubble=new Path(),capsule=new Path();final RectF box=new RectF();
    final float[] REST={0.4f,0.8f},FOLLOW={0.16f,0.9f};
    float slotW(){return (getWidth()-8*d)/4f;}
    int slotAt(float x){return Math.max(0,Math.min(3,(int)((x-4*d)/Math.max(1,slotW()))));}
    float pillFor(float x){float v=(x-4*d)/Math.max(1,slotW())-0.5f;if(v<0)v=-rubber(-v);else if(v>3)v=3+rubber(v-3);return v;}
    float rubber(float o){return (1-1/(o*0.55f+1))*0.6f;}
    void liftUp(){if(lifted||!tracking)return;lifted=true;near=current;if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);Haptics.tick(this);lift.to(1);spring.tune(FOLLOW).to(pillFor(downX));}
    void follow(float x){spring.tune(FOLLOW).to(pillFor(x));int n=slotAt(x);if(n!=near){near=n;Haptics.tick(this);tintTo(n);}}
    // The glass follows the finger with a spring and can still be a whole tab behind at release.
    @Override protected void onDetachedFromWindow(){
      removeCallbacks(liftLater);tracking=lifted=false;
      lift.snapQuiet(0);spring.snapQuiet(Math.max(0,current));
      if(current>=0)tintTo(current);
      super.onDetachedFromWindow();
    }
    void settle(boolean up,float releaseX){
      tracking=false;if(!lifted)return;lifted=false;lift.to(0);int k=slotAt(releaseX);
      if(up&&k!=current){Haptics.tick(this);ClockActivity.this.select(k,true);}else{spring.tune(REST).to(current);tintTo(current);}
    }
    void tintTo(int i){for(int k=0;k<4;k++){boolean on=k==i;int col=on?p.orange:p.label;ClockUi.Glyph g=new ClockUi.Glyph(glyphs[k]+(on?".fill":""),col);g.knock=p.dark?0xFF000000:0xFFFFFFFF;g.weight=1.7f;icons[k].setImageDrawable(g);labels[k].setTextColor(col);}}
    @Override public boolean onInterceptTouchEvent(MotionEvent e){
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN:downX=e.getX();downY=e.getY();tracking=true;lifted=false;postDelayed(liftLater,260);return false;
        case MotionEvent.ACTION_MOVE:{float dx=e.getX()-downX,dy=e.getY()-downY;
          if(!lifted&&Math.abs(dx)>slop&&Math.abs(dx)>Math.abs(dy)){removeCallbacks(liftLater);liftUp();}
          if(lifted){follow(e.getX());return true;}return false;}
        case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:removeCallbacks(liftLater);if(lifted){settle(e.getActionMasked()==MotionEvent.ACTION_UP,e.getX());return true;}tracking=false;return false;
      }
      return false;
    }
    @Override public boolean onTouchEvent(MotionEvent e){
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_MOVE:if(lifted)follow(e.getX());return true;
        case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:removeCallbacks(liftLater);settle(e.getActionMasked()==MotionEvent.ACTION_UP,e.getX());return true;
      }
      return true;
    }
    @Override protected void dispatchDraw(Canvas c){
      float k=Math.max(0,liftK);
      if(k<0.01f){super.dispatchDraw(c);return;}
      int w=getWidth(),h=getHeight();float iw=slotW(),px=4*d+pos*iw,cx=px+iw/2f,cy=h/2f,bw=iw*(1+0.18f*k),bh=(h-6*d)*(1+0.32f*k);
      box.set(cx-bw/2f,cy-bh/2f,cx+bw/2f,cy+bh/2f);bubble.reset();bubble.addRoundRect(box,bh/2f,bh/2f,Path.Direction.CW);
      shadowP.setColor(0x02000000);shadowP.setShadowLayer(14*d*k,0,4*d*k,Color.argb(Math.round((p.dark?110:60)*Math.min(1,k)),0,0,0));c.drawPath(bubble,shadowP);
      glassP.setColor(p.dark?Color.argb(Math.round(28*Math.min(1,k)),255,255,255):Color.argb(Math.round(85*Math.min(1,k)),255,255,255));c.drawPath(bubble,glassP);
      if(!lens(c,w,h,cx,cy,bw,bh,k))super.dispatchDraw(c);
      float sw=Math.max(1,1.2f*d);rimP.setStrokeWidth(sw);int a=Math.round(255*Math.min(1,k));
      c.save();c.translate(-0.9f*d*k,0);rimP.setShader(null);rimP.setColor(Color.argb(a*40/255,255,70,90));c.drawPath(bubble,rimP);c.restore();
      c.save();c.translate(0.9f*d*k,0);rimP.setColor(Color.argb(a*40/255,70,150,255));c.drawPath(bubble,rimP);c.restore();
      rimP.setShader(new LinearGradient(0,box.top,0,box.bottom,new int[]{Color.argb(a*(p.dark?150:220)/255,255,255,255),Color.argb(a*30/255,255,255,255),Color.argb(a*90/255,255,255,255)},new float[]{0,0.55f,1},Shader.TileMode.CLAMP));
      c.drawPath(bubble,rimP);rimP.setShader(null);
    }
    /** The tabs drawn through the bubble with the same lens as Photos (magnified centre, bent edge, colour split). */
    boolean lens(Canvas c,int w,int h,float cx,float cy,float bw,float bh,float k){
      if(Build.VERSION.SDK_INT<33||lensFailed||!c.isHardwareAccelerated())return false;
      try{
        if(lensShader==null)lensShader=new RuntimeShader(PhotosUi.TabBar.LENS);RuntimeShader sh=(RuntimeShader)lensShader;
        int ov=Math.round(Math.max(0,(bh-h)/2f)+8*d);
        lensNode.setPosition(0,-ov,w,h+ov);RecordingCanvas rc=lensNode.beginRecording(w,h+2*ov);
        try{rc.translate(0,ov);rc.translate(row.getLeft(),row.getTop());row.draw(rc);}finally{lensNode.endRecording();}
        sh.setFloatUniform("center",cx,cy+ov);sh.setFloatUniform("halfSize",bw/2f,bh/2f);sh.setFloatUniform("radius",bh/2f);sh.setFloatUniform("k",Math.min(1.2f,k));
        lensNode.setRenderEffect(RenderEffect.createRuntimeShaderEffect(sh,"content"));
        c.drawRenderNode(lensNode);return true;   // its position already sits it -ov above the bar
      }catch(Throwable t){lensFailed=true;return false;}
    }
    void select(int i,boolean animate){
      for(int k=0;k<4;k++){boolean on=k==i;int col=on?p.orange:p.label;ClockUi.Glyph g=new ClockUi.Glyph(glyphs[k]+(on?".fill":""),col);g.knock=p.dark?0xFF000000:0xFFFFFFFF;g.weight=1.7f;icons[k].setImageDrawable(g);labels[k].setTextColor(col);
        ((View)icons[k].getParent()).setSelected(on);}
      if(animate)spring.tune(REST).to(i);else spring.snapQuiet(i);
    }
    @Override protected void onDraw(Canvas c){
      int w=getWidth(),h=getHeight();
      capsule.reset();capsule.addRoundRect(0,0,w,h,h/2f,h/2f,Path.Direction.CW);c.save();c.clipPath(capsule);
      if(source!=null&&c.isHardwareAccelerated()&&source.getWidth()>0){
        int[] a=new int[2],b=new int[2];getLocationInWindow(a);source.getLocationInWindow(b);
        node.setPosition(0,0,w,h);RecordingCanvas rc=node.beginRecording(w,h);
        try{rc.drawColor(p.bg);rc.translate(b[0]-a[0],b[1]-a[1]);source.draw(rc);}finally{node.endRecording();}
        c.drawRenderNode(node);
      }
      c.drawRect(0,0,w,h,tint);
      float iw=(w-8*d)/4f;float x=4*d+iw*pos;float inset=3*d;
      int pa=pill.getAlpha();pill.setAlpha(Math.round(pa*Math.max(0,1-liftK*1.6f)));
      c.drawRoundRect(x+inset,inset,x+iw-inset,h-inset,(h-2*inset)/2f,(h-2*inset)/2f,pill);pill.setAlpha(pa);
      c.restore();
    }
  }
}
