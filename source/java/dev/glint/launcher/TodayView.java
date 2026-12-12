package dev.glint.launcher;

import android.app.Notification;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.*;
import android.graphics.drawable.*;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.os.BatteryManager;
import android.os.Build;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;
import java.text.SimpleDateFormat;
import java.util.*;

/**
 * The Today View: the page to the left of the first Home page, like iPhone's. A date header, then glass widgets on a
 * two-column grid of small squares and full-width mediums.
 *
 * Motion: one Choreographer clock owned by this view ticks only the widgets that are animating and on screen, and only
 * while the page is revealed, Home is resumed and the window is visible. Custom drawing uses preallocated paints and
 * paths. With Reduce Motion every widget shows its final state.
 */
final class TodayView extends FrameLayout {
  static final String OPENBUBBLES="com.openbubbles.messaging",GMAIL="com.google.android.gm",CLAUDE="com.anthropic.claude",CHATGPT="com.openai.chatgpt",CAMERA="com.sec.android.app.camera";
  static final Set<String> MESSENGERS=new HashSet<>(Arrays.asList(OPENBUBBLES,"com.google.android.apps.messaging","com.samsung.android.messaging","org.thoughtcrime.securesms",
    "com.whatsapp","org.telegram.messenger","com.facebook.orca","com.discord","com.instagram.android","com.snapchat.android","com.google.android.apps.dynamite","com.Slack"));
  static final int SMALL=0,MEDIUM=1,WRAP=2,FIXED=3,ROW=50;

  final WeatherFeed.Listener weatherListener=n->{if(isAttachedToWindow())update();};
  final String messagesPackage,mailPackage,mailLabel;
  final HomeActivity h;final float density;final int side,gap;
  final ScrollView scroll;final LinearLayout column,head;final TextView weekday,date;
  final ArrayList<View> revealViews=new ArrayList<>();final ArrayList<Live> lives=new ArrayList<>();
  final Rect vis=new Rect();
  final WeatherCard weather;final SunCompass compass;final Suggestions suggestions;final Messages messages;final Mail mail;final SunCard sun;final Assistants assistants;final Battery battery;final UpNext upNext;final NowPlaying nowPlaying;final ScreenTime screenTime;
  boolean active=true,ticking,motion,touching,pendingUpdate,entered,revealApplied;float reveal;long lastNanos;double tt;final long base=System.nanoTime();
  final Choreographer.FrameCallback clock=this::frame;final Runnable updater=this::update;
  final ViewOutlineProvider oval=new ViewOutlineProvider(){public void getOutline(View v,Outline o){o.setOval(0,0,v.getWidth(),v.getHeight());}};

  TodayView(HomeActivity h){
    super(h);this.h=h;density=getResources().getDisplayMetrics().density;
    messagesPackage=Edition.handler(h,new Intent(Intent.ACTION_SENDTO,android.net.Uri.parse("smsto:")));
    mailPackage=Edition.handler(h,Intent.makeMainSelectorActivity(Intent.ACTION_MAIN,Intent.CATEGORY_APP_EMAIL),GMAIL);
    mailLabel=mailPackage==null?"Mail":Edition.label(h.getPackageManager(),mailPackage);
    side=dp(20);gap=dp(16);motion=StudioMotion.rich(h);   // the wall's live widgets are ambient: still in battery saver
    scroll=new BounceScroll(h);   // pulls past either end stretch and spring back, like iPhone
   scroll.setVerticalScrollBarEnabled(false);scroll.setClipToPadding(false);scroll.setFillViewport(true);
    column=Today.column(h);column.setClipChildren(false);column.setClipToPadding(false);
    column.setPadding(side,dp(52),side,dp(140));
    scroll.addView(column,new ScrollView.LayoutParams(-1,-2));
    addView(scroll,new FrameLayout.LayoutParams(-1,-1));

    head=Today.column(h);head.setPadding(dp(6),dp(10),dp(6),dp(18));
    weekday=Glint.text(h,"",14,650,Glint.ALERT);weekday.setLetterSpacing(0.07f);head.addView(weekday);
    date=Glint.numerals(Glint.text(h,"",34,700,Glint.INK));date.setPadding(0,dp(2),0,0);head.addView(date);
    column.addView(head,new LinearLayout.LayoutParams(-1,-2));revealViews.add(head);

    weather=new WeatherCard();add(weather.card);
    suggestions=new Suggestions();add(suggestions.card);
    messages=new Messages();add(messages.card);
    mail=new Mail();sun=new SunCard();pair(mail.card,sun.card);
    assistants=new Assistants();add(assistants.card);
    compass=new SunCompass();add(compass.card);
    battery=new Battery();upNext=new UpNext();pair(battery.card,upNext.card);
    nowPlaying=new NowPlaying();add(nowPlaying.wrap);
    screenTime=new ScreenTime();add(screenTime.card);
    Collections.addAll(lives,weather,suggestions,messages,mail,sun,assistants,compass,battery,upNext,nowPlaying,screenTime);

    configureWidgetPage();
    // Cards scrolling up fade away beneath the status bar instead of running under its icons, like iPhone's Today View.
    topFade=new View(h);topFade.setBackground(new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0xF0000000,0xB0000000,0x00000000}));
    topFade.setAlpha(0);topFade.setLayoutParams(new FrameLayout.LayoutParams(-1,dp(52)));   // Home places it on the stage, above the wall
    scroll.setOnScrollChangeListener((v,x,y,ox,oy)->{kick();scrollFade=Math.min(1,y/(float)dp(24));placeTopFade();});
    setOnApplyWindowInsetsListener((v,in)->{
      Insets s=in.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
      column.setPadding(side+s.left,s.top+dp(10),side+s.right,s.bottom+dp(110));
      FrameLayout.LayoutParams fl=(FrameLayout.LayoutParams)topFade.getLayoutParams();fl.height=s.top+dp(22);topFade.setLayoutParams(fl);
      return in;
    });
    update();
  }

  final ArrayList<String> widgetOrder=new ArrayList<>();
  final LinkedHashMap<String,View> widgetViews=new LinkedHashMap<>();
  final Set<String> largeWidgets=new HashSet<>(),hiddenWidgets=new HashSet<>();
  boolean editingWidgets;

  void configureWidgetPage(){
    String[] names={"Weather","Suggestions","Messages","Mail","Sun","Assistants","Compass","Battery","Up Next","Now Playing","Screen Time"};
    View[] cards={weather.card,suggestions.card,messages.card,mail.card,sun.card,assistants.card,compass.card,battery.card,upNext.card,nowPlaying.wrap,screenTime.card};
    for(int i=0;i<names.length;i++)widgetViews.put(names[i],cards[i]);
    for(String name:h.prefs.getString("today_widget_order","").split(",")){
      if(widgetViews.containsKey(name)&&!widgetOrder.contains(name))widgetOrder.add(name);
    }
    for(String name:names)if(!widgetOrder.contains(name))widgetOrder.add(name);
    largeWidgets.addAll(h.prefs.getStringSet("today_large",Collections.emptySet()));
    hiddenWidgets.addAll(h.prefs.getStringSet("today_hidden",Collections.emptySet()));
    compactWidgets.addAll(h.prefs.getStringSet("today_compact",Collections.emptySet()));
    column.setOnDragListener(this::widgetDrag);
    renderWidgetPage();
  }

  void saveWidgetPage(){
    h.prefs.edit().putString("today_widget_order",TextUtils.join(",",widgetOrder))
        .putStringSet("today_compact",new HashSet<>(compactWidgets)).putStringSet("today_large",new HashSet<>(largeWidgets)).putStringSet("today_hidden",new HashSet<>(hiddenWidgets)).apply();
    renderWidgetPage();
  }

  final Set<String> compactWidgets=new HashSet<>();
  final Map<String,View> editFrames=new HashMap<>(),emptySlots=new HashMap<>();
  String movingWidget;
  ArrayList<String> originalOrder;
  float snapX,snapY;
  boolean receivedDrop;

  boolean widgetDrag(View v,DragEvent e){
    if(movingWidget==null||e.getLocalState()!=movingWidget)return false;
    switch(e.getAction()){
      case DragEvent.ACTION_DRAG_LOCATION:
        float x=e.getX(),y=e.getY();
        if(Math.hypot(x-snapX,y-snapY)<dp(32))break;
        if(halfWidth(movingWidget)){
          for(Map.Entry<String,View> slot:emptySlots.entrySet()){
            if(slot.getKey().equals(movingWidget))continue;
            View space=slot.getValue();Rect available=new Rect(0,0,space.getWidth(),space.getHeight());
            column.offsetDescendantRectToMyCoords(space,available);
            if(!available.contains((int)x,(int)y))continue;
            widgetOrder.remove(movingWidget);widgetOrder.add(widgetOrder.indexOf(slot.getKey())+1,movingWidget);
            snapX=x;snapY=y;Haptics.tick(column);renderWidgetPage();return true;
          }
        }
        for(String name:new ArrayList<>(editFrames.keySet())){
          View frame=editFrames.get(name);
          Rect bounds=new Rect(0,0,frame.getWidth(),frame.getHeight());
          column.offsetDescendantRectToMyCoords(frame,bounds);
          if(name.equals(movingWidget)||!bounds.contains((int)x,(int)y))continue;
          int dest=widgetOrder.indexOf(name);widgetOrder.remove(movingWidget);widgetOrder.add(dest,movingWidget);
          snapX=x;snapY=y;Haptics.tick(column);renderWidgetPage();break;
        }
        break;
      case DragEvent.ACTION_DROP:receivedDrop=true;break;
      case DragEvent.ACTION_DRAG_ENDED:
        if(!receivedDrop){widgetOrder.clear();widgetOrder.addAll(originalOrder);}
        movingWidget=null;saveWidgetPage();break;
    }
    return true;
  }

  boolean halfWidth(String name){
    View v=widgetViews.get(name);
    return compactWidgets.contains(name)||v instanceof Card&&((Card)v).kind==SMALL&&!largeWidgets.contains(name);
  }

  void renderWidgetPage(){
    for(View card:widgetViews.values())if(card.getParent() instanceof ViewGroup)((ViewGroup)card.getParent()).removeView(card);
    editFrames.clear();emptySlots.clear();column.removeAllViews();column.addView(head);revealViews.clear();revealViews.add(head);
    ArrayList<String> visible=new ArrayList<>(widgetOrder);
    if(!editingWidgets)visible.removeAll(hiddenWidgets);
    if(editingWidgets)column.addView(Today.pill(h,"Done","grid",()->{editingWidgets=false;renderWidgetPage();}));
    for(String key:widgetViews.keySet()){
      View view=widgetViews.get(key);
      Card surface=view==nowPlaying.wrap?nowPlaying.c:(Card)view;
      surface.compact=halfWidth(key);surface.enlarged=largeWidgets.contains(key);surface.requestLayout();
    }
    for(int i=0;i<visible.size();i++){
      String name=visible.get(i);View card=widgetViews.get(name);
      if(hiddenWidgets.contains(name)){
        column.addView(Today.pill(h,"Show "+name,"plus",()->{hiddenWidgets.remove(name);saveWidgetPage();}));
        continue;
      }
      View first=editingWidgets?editCard(name,card):card;
      if(halfWidth(name)&&i+1<visible.size()&&halfWidth(visible.get(i+1))&&!hiddenWidgets.contains(visible.get(i+1))){
        String second=visible.get(++i);View other=widgetViews.get(second);
        pair(first,editingWidgets?editCard(second,other):other);
      }else if(halfWidth(name)){
        View space=new View(h);space.setMinimumHeight(Math.max(dp(48),(scroll.getWidth()-2*side-gap)/2));
        emptySlots.put(name,space);pair(first,space);
      }else add(first);
    }
    column.addView(Today.pill(h,editingWidgets?"Done":"Edit Widgets","grid",()->{editingWidgets=!editingWidgets;Haptics.pick(this);renderWidgetPage();scroll.scrollTo(0,0);}));
    head.setOnLongClickListener(v->{editingWidgets=true;renderWidgetPage();return true;});
    for(View v:widgetViews.values())v.setOnLongClickListener(w->{editingWidgets=true;Haptics.pick(w);renderWidgetPage();return true;});
  }

  View editCard(String name,View card){
    FrameLayout frame=new FrameLayout(h);
    frame.addView(card,new FrameLayout.LayoutParams(-1,-2));
    View face=new View(h);face.setContentDescription("Move "+name);
    frame.addView(face,new FrameLayout.LayoutParams(-1,-1));
    editFrames.put(name,frame);
    if(name.equals(movingWidget))frame.setAlpha(.32f);
    face.setOnLongClickListener(v->{
      originalOrder=new ArrayList<>(widgetOrder);movingWidget=name;receivedDrop=false;snapX=-9999;snapY=-9999;
      boolean started=v.startDragAndDrop(android.content.ClipData.newPlainText("Move widget",""),new View.DragShadowBuilder(frame),name,0);
      if(started){frame.setAlpha(.32f);Haptics.pick(v);}else movingWidget=null;
      return started;
    });
    face.setOnTouchListener(new View.OnTouchListener(){
      float x,y;
      public boolean onTouch(View v,MotionEvent e){
        if(e.getActionMasked()==MotionEvent.ACTION_DOWN){x=e.getX();y=e.getY();v.getParent().requestDisallowInterceptTouchEvent(true);}
        if(e.getActionMasked()==MotionEvent.ACTION_MOVE&&movingWidget==null&&Math.hypot(e.getX()-x,e.getY()-y)>ViewConfiguration.get(h).getScaledTouchSlop()){v.cancelLongPress();return v.performLongClick();}
        return false;
      }
    });
    face.setOnClickListener(v->{String[] slots=widgetOrder.toArray(new String[0]);
      new android.app.AlertDialog.Builder(h).setTitle("Move "+name+" to position").setItems(slots,(d,n)->{widgetOrder.remove(name);widgetOrder.add(n,name);saveWidgetPage();}).show();});
    TextView minus=Glint.text(h,"−",18,650,Glint.INK);minus.setGravity(Gravity.CENTER);
    minus.setBackground(Glint.glass(h,20,Glint.CARD_TINT));minus.setContentDescription("Hide "+name);
    minus.setOnClickListener(v->{hiddenWidgets.add(name);saveWidgetPage();});
    frame.addView(minus,new FrameLayout.LayoutParams(dp(32),dp(32),Gravity.TOP|Gravity.LEFT));
    WidgetCorner corner=new WidgetCorner(h,name,largeWidgets.contains(name),large->{
      if(large){compactWidgets.remove(name);largeWidgets.add(name);}
      else{largeWidgets.remove(name);compactWidgets.add(name);}
      Haptics.tick(frame);saveWidgetPage();
    });
    frame.addView(corner,new FrameLayout.LayoutParams(dp(48),dp(48),Gravity.BOTTOM|Gravity.RIGHT));
    if(StudioMotion.enabled(h)&&!name.equals(movingWidget)){
      android.view.animation.RotateAnimation wiggle=new android.view.animation.RotateAnimation(-.45f,.45f,
          android.view.animation.Animation.RELATIVE_TO_SELF,.5f,android.view.animation.Animation.RELATIVE_TO_SELF,.5f);
      wiggle.setDuration(185);wiggle.setRepeatMode(android.view.animation.Animation.REVERSE);
      wiggle.setRepeatCount(android.view.animation.Animation.INFINITE);frame.startAnimation(wiggle);
    }
    return frame;
  }

  void openCamera(View source){
    String pkg=Edition.handler(h,new Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA));
    if(pkg!=null)h.launch(pkg,source);else h.toast("No camera app available");
  }

  void add(View v){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=gap;column.addView(v,lp);revealViews.add(v);}
  void pair(View a,View b){
    LinearLayout row=new LinearLayout(h);row.setClipChildren(false);
    LinearLayout.LayoutParams la=new LinearLayout.LayoutParams(0,-2,1);la.rightMargin=gap;row.addView(a,la);
    row.addView(b,new LinearLayout.LayoutParams(0,-2,1));
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=gap;column.addView(row,lp);
    revealViews.add(a);revealViews.add(b);
  }

  // ==========================================================================================
  // Public API
  // ==========================================================================================

  /** Data refresh: minute tick, onResume and every LiveHub change. Cheap; usage stats and sun tables load off the main thread. */
  void update(){
    if(touching){pendingUpdate=true;return;}   // never reshuffle content under a finger; apply on release
    motion=StudioMotion.rich(getContext());
    long now=System.currentTimeMillis();
    header(now);
    for(int i=0,n=lives.size();i<n;i++){try{lives.get(i).update(now);}catch(Exception e){android.util.Log.w("GlintTodayView","A Today widget couldn't refresh",e);}}
    kick();
  }

  /** The icon style changed: every widget that shows app icons draws them again now, not at its next refresh. */
  void iconsChanged(){suggestions.computed=0;suggestions.hour=-1;screenTime.computed=0;screenTime.data=null;update();}

  View topFade;float scrollFade;
  /**
   * The status-bar fade belongs to the screen, not the sliding page: it stays where it is and fades with the reveal, so
   * no hard edge travels across the middle while you swipe between Home and the wall (as the Library's does).
   */
  void placeTopFade(){if(topFade!=null)topFade.setAlpha(scrollFade*reveal);}

  /** 0 = off-screen, 1 = fully shown; called every frame of a page drag. */
  void setReveal(float p){
    p=p<0?0:p>1?1:p;
    if(p==reveal&&revealApplied)return;
    if(reveal==0&&p>0)suggestions.prepareVisit();
    reveal=p;revealApplied=true;placeTopFade();
    for(int i=0,n=revealViews.size();i<n;i++){
      View card=revealViews.get(i);
      PageReveal.card(card,i,card==suggestions.card&&!suggestions.playEntrance?1:p,motion);
    }
    if(p<=0){suggestions.endVisit();entered=false;stopClock();settleAll();return;}
    if(!entered&&p>=0.3f&&active){entered=true;entrance();}
    kick();
  }

  /**
   * Home resumed / paused. Coming back from an app to the Today View shows it exactly as it was left, already settled:
   * the entrance (sun arc, rings, bars, Suggestions popping in) plays only when you swipe into Today (setReveal).
   */
  void setActive(boolean on){
    if(on==active)return;
    active=on;
    if(!on){suggestions.endVisit();stopClock();settleAll();return;}
    motion=StudioMotion.rich(getContext());
    if(reveal>=0.5f){entered=true;suggestions.resumeVisit();}
    kick();
  }

  // ==========================================================================================
  // Clock
  // ==========================================================================================

  boolean clockAllowed(){return active&&motion&&reveal>0&&isAttachedToWindow()&&getWindowVisibility()==VISIBLE;}
  boolean visibleNow(){return active&&reveal>0&&isShown();}
  boolean onScreen(View v){return v.isShown()&&v.getGlobalVisibleRect(vis);}

  void kick(){
    if(ticking||!clockAllowed())return;
    boolean any=false;for(int i=0,n=lives.size();i<n;i++)if(lives.get(i).animating()){any=true;break;}
    if(!any)return;
    ticking=true;lastNanos=0;Choreographer.getInstance().postFrameCallback(clock);
  }
  void stopClock(){if(!ticking)return;ticking=false;Choreographer.getInstance().removeFrameCallback(clock);}

  void frame(long nanos){
    if(!ticking)return;
    if(!clockAllowed()){stopClock();return;}
    float dt=lastNanos==0?1/120f:Math.min(0.05f,Math.max(0f,(nanos-lastNanos)/1e9f));lastNanos=nanos;
    tt=(nanos-base)/1e9;
    boolean more=false;
    for(int i=0,n=lives.size();i<n;i++){
      Live w=lives.get(i);
      if(!w.animating()||!onScreen(w.card))continue;   // off-screen widgets wait; scrolling restarts the clock
      w.frame(dt);
      if(w.animating())more=true;
    }
    if(more)Choreographer.getInstance().postFrameCallback(clock);else stopClock();
  }

  void entrance(){suggestions.beginVisit();if(!motion)return;for(int i=0,n=lives.size();i<n;i++)lives.get(i).entrance();kick();}
  void settleAll(){for(int i=0,n=lives.size();i<n;i++)lives.get(i).settle();}

  @Override protected void onAttachedToWindow(){super.onAttachedToWindow();WeatherFeed.listen(weatherListener);requestApplyInsets();kick();}
  @Override protected void onDetachedFromWindow(){WeatherFeed.unlisten(weatherListener);stopClock();settleAll();removeCallbacks(updater);super.onDetachedFromWindow();}
  @Override protected void onWindowVisibilityChanged(int v){super.onWindowVisibilityChanged(v);if(v==VISIBLE)kick();else stopClock();}

  @Override public boolean dispatchTouchEvent(MotionEvent e){
    int a=e.getActionMasked();
    if(a==MotionEvent.ACTION_DOWN)touching=true;
    boolean r=super.dispatchTouchEvent(e);
    if(a==MotionEvent.ACTION_UP||a==MotionEvent.ACTION_CANCEL){touching=false;if(pendingUpdate){pendingUpdate=false;removeCallbacks(updater);post(updater);}}
    return r;
  }

  // ==========================================================================================
  // Building blocks
  // ==========================================================================================

  int dp(float v){return Math.round(v*density);}
  float dpf(float v){return v*density;}
  void go(Val v,float x){if(motion)v.target=x;else v.snap(x);}

  Paint ink(float sp,int weight,int color){
    Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.SUBPIXEL_TEXT_FLAG);p.setTypeface(Glint.inter(h));
    p.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,sp,getResources().getDisplayMetrics()));
    p.setFontVariationSettings(Glint.axes(sp,weight));p.setFontFeatureSettings("'tnum', 'kern'");p.setColor(color);return p;
  }
  Paint stroke(float wDp,int color){Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(dpf(wDp));p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);p.setColor(color);return p;}
  Paint fill(int color){Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);p.setColor(color);return p;}

  /** A widget surface. Small = square; medium = full width at a small's height; fixed and wrap for the rest. */
  final class Card extends FrameLayout {
    final int kind,fixed;boolean enlarged,compact;
    Card(int kind){this(kind,0);}
    Card(int kind,int fixedDp){
      super(h);this.kind=kind;this.fixed=dp(fixedDp);
      // Liquid Glass, so the wall's cards bend the wallpaper as they scroll and slide in; dimmed by the same scrim
      // that darkens the wall behind them, so the glass never shows a brighter wallpaper than its surroundings.
      LiquidGlass.Surface g=LiquidGlass.apply(this,26,LiquidGlass.Style.REGULAR,Glint.CARD_TINT,Glint.CARD_TINT);
      g.dimmer=()->{View sc=h.todayScrim;return sc==null||sc.getVisibility()!=View.VISIBLE?0:sc.getAlpha()*(0x8C/255f);};
    }
    @Override protected void onMeasure(int ws,int hs){
      int w=MeasureSpec.getSize(ws);
      if(compact||kind==SMALL)hs=MeasureSpec.makeMeasureSpec(w,MeasureSpec.EXACTLY);
      else if(kind==MEDIUM)hs=MeasureSpec.makeMeasureSpec(Math.max(0,(w-gap)/2),MeasureSpec.EXACTLY);
      else if(kind==FIXED)hs=MeasureSpec.makeMeasureSpec(fixed,MeasureSpec.EXACTLY);
      if(enlarged){
        if(kind==WRAP)super.onMeasure(ws,hs);
        int natural=kind==WRAP?getMeasuredHeight():MeasureSpec.getSize(hs);
        hs=MeasureSpec.makeMeasureSpec(natural+dp(72),MeasureSpec.EXACTLY);
      }
      super.onMeasure(MeasureSpec.makeMeasureSpec(w,MeasureSpec.EXACTLY),hs);
    }
    /** Fading during a page drag multiplies alpha per draw instead of rendering each card offscreen. */
    @Override public boolean hasOverlappingRendering(){return false;}
  }

  /** One widget: binds data in update(), advances animations in frame(). */
  abstract class Live {
    View card;
    abstract void update(long now);
    boolean animating(){return false;}
    /** Fast motion asks the panel for 120 Hz; slow ambient motion is happy at the normal rate. */
    boolean fast(){return true;}
    void frame(float dt){}
    void entrance(){}
    void settle(){}
  }

  /** A damped spring advanced by the shared clock (no allocation, no callbacks of its own). */
  static final class Val {
    float v,vel,target,delay;final float k,c,eps;
    Val(float start,float[] preset,float eps){v=target=start;double r=Math.max(0.05,preset[0]);k=(float)Math.pow(2*Math.PI/r,2);c=(float)(4*Math.PI*preset[1]/r);this.eps=eps;}
    boolean moving(){return delay>0||v!=target||vel!=0;}
    void snap(float x){v=target=x;vel=0;delay=0;}
    void from(float x,float wait){v=x;vel=0;delay=wait;}
    void step(float dt){
      if(delay>0){delay-=dt;if(delay>0)return;dt=Math.min(dt,-delay);delay=0;}
      if(v==target&&vel==0)return;
      int n=Math.max(1,(int)Math.ceil(dt/0.002f));float s=dt/n;
      for(int i=0;i<n;i++){float a=-k*(v-target)-c*vel;vel+=a*s;v+=vel*s;}
      if(Math.abs(v-target)<eps&&Math.abs(vel)<eps*10){v=target;vel=0;}
    }
  }

  /** A custom-drawn view the clock invalidates; it votes for 120 Hz only while something moves quickly. */
  abstract static class Drawn extends View {
    boolean fastHint;
    Drawn(Context c){super(c);}
    void tick(boolean fast){
      if(Build.VERSION.SDK_INT>=35&&fast!=fastHint){fastHint=fast;try{setRequestedFrameRate(fast?120f:View.REQUESTED_FRAME_RATE_CATEGORY_NORMAL);}catch(Throwable ignored){}}
      invalidate();
    }
  }

  // ---------------- formatting ----------------

  static String dur(long ms){long m=Math.max(0,ms/60000);if(m<1)return "<1m";if(m<60)return m+"m";long hh=m/60,mm=m%60;return mm==0?hh+"h":hh+"h "+mm+"m";}
  static String durWords(long ms){long m=Math.max(0,ms/60000);if(m<1)return "under a minute";long hh=m/60,mm=m%60;String a=hh>0?hh+(hh==1?" hour":" hours"):"";String b=mm>0?mm+(mm==1?" minute":" minutes"):"";return a.isEmpty()?b:b.isEmpty()?a:a+" "+b;}
  static String agoWords(long t){long m=Math.max(0,(System.currentTimeMillis()-t)/60000);if(m<1)return "just now";if(m<60)return m+(m==1?" minute ago":" minutes ago");if(m<1440){long hh=m/60;return hh+(hh==1?" hour ago":" hours ago");}long d=m/1440;return d+(d==1?" day ago":" days ago");}
  static String initials(String name){StringBuilder in=new StringBuilder();for(String w:name.trim().split("\\s+"))if(!w.isEmpty()&&Character.isLetter(w.charAt(0))&&in.length()<2)in.append(Character.toUpperCase(w.charAt(0)));return in.length()==0?"•":in.toString();}
  static boolean nameLike(LiveHub.Note n){return !n.title.isEmpty()&&n.title.trim().split("\\s+").length<=3&&!n.title.toLowerCase(Locale.US).contains(n.app.toLowerCase(Locale.US));}
  String appName(String pkg){String n=null;try{n=h.label(pkg);}catch(Exception ignored){}if(n==null||n.equals(pkg))n=h.hub.label(pkg);return n;}

  // ---------------- header ----------------

  void header(long now){
    Date d=new Date(now);
    String wd=new SimpleDateFormat("EEEE",Locale.US).format(d).toUpperCase(Locale.US),dt=new SimpleDateFormat("MMMM d",Locale.US).format(d);
    Today.tick(weekday,wd);Today.tick(date,dt);
    try{weekday.setTextColor(h.light().accent);}catch(Exception ignored){}
    head.setContentDescription(new SimpleDateFormat("EEEE, MMMM d",Locale.US).format(d));
  }

  // ==========================================================================================
  // 1. Suggestions
  // ==========================================================================================

  final class Suggestions extends Live {
    final LinearLayout[] cells=new LinearLayout[4];final ImageView[] icons=new ImageView[4];final TextView[] names=new TextView[4];
    final String[] pkgs=new String[4];final Runnable[] pops=new Runnable[4];long computed;int hour=-1;boolean loading;
    static final long REPLAY_AFTER=5*60_000L;
    boolean visiting,playEntrance;
    long enteredAt;
    void prepareVisit(){
      long now=System.currentTimeMillis(),last=h.prefs.getLong("suggestions_last_visit",0);
      playEntrance=motion&&(last==0||now<last||now-last>=REPLAY_AFTER);
    }
    void beginVisit(){
      if(visiting)return;
      prepareVisit();visiting=true;
      enteredAt=android.os.SystemClock.elapsedRealtime();
      h.prefs.edit().putLong("suggestions_last_visit",System.currentTimeMillis()).apply();
    }
    /** Back on Today from an app: the visit carries on, with nothing popping in (that is for swiping in). */
    void resumeVisit(){
      if(visiting)return;
      visiting=true;playEntrance=false;enteredAt=android.os.SystemClock.elapsedRealtime();
    }
    void endVisit(){
      if(!visiting)return;
      visiting=false;playEntrance=false;
      h.prefs.edit().putLong("suggestions_last_visit",System.currentTimeMillis()).apply();
    }
    Suggestions(){
      Card c=new Card(WRAP);card=c;
      LinearLayout col=Today.column(h);col.setPadding(dp(14),dp(14),dp(14),dp(14));
      TextView cap=Glint.caps(h,"Suggestions",Glint.INK3);cap.setPadding(dp(4),0,0,0);col.addView(cap);
      LinearLayout row=Today.row(h);row.setPadding(0,dp(12),0,0);
      for(int i=0;i<4;i++){
        final int k=i;
        LinearLayout cell=Today.column(h);cell.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageView icon=new ImageView(h);cell.addView(icon,new LinearLayout.LayoutParams(dp(58),dp(58)));
        TextView name=Glint.text(h,"",11.5f,540,Glint.INK2);name.setGravity(Gravity.CENTER);name.setMaxLines(1);name.setEllipsize(TextUtils.TruncateAt.END);name.setPadding(dp(2),dp(6),dp(2),0);
        cell.addView(name,new LinearLayout.LayoutParams(-1,-2));
        cell.setOnClickListener(v->{if(pkgs[k]!=null)h.launch(pkgs[k],icons[k]);});StudioMotion.press(cell,0.9f);
        cell.setVisibility(INVISIBLE);
        row.addView(cell,new LinearLayout.LayoutParams(0,-2,1));
        cells[i]=cell;icons[i]=icon;names[i]=name;pops[i]=()->pop(cells[k]);
      }
      col.addView(row);c.addView(col,new FrameLayout.LayoutParams(-1,-2));
      c.setContentDescription("Suggestions");
    }
    @Override void update(long now){
      int hr=Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
      if(loading||hr==hour&&now-computed<20*60_000L)return;
      loading=true;final int px=dp(58);
      h.bg(()->{
        List<String> list;try{list=UsageInsights.suggest(h,4,h::launches);}catch(Exception e){list=new ArrayList<>();}
        final List<String> got=list;final Bitmap[] bm=new Bitmap[got.size()];
        for(int i=0;i<bm.length;i++)try{bm[i]=h.icon(got.get(i),px);}catch(Exception ignored){}
        h.handler.post(()->{loading=false;computed=System.currentTimeMillis();hour=hr;apply(got,bm);});
      });
    }
    void apply(List<String> list,Bitmap[] bm){
      boolean live=visiting&&playEntrance&&motion&&visibleNow()&&android.os.SystemClock.elapsedRealtime()-enteredAt<800;
      StringBuilder d=new StringBuilder("Suggested apps");int shown=0;
      for(int i=0;i<4;i++){
        String p=i<list.size()?list.get(i):null;
        if(p==null){pkgs[i]=null;cells[i].setVisibility(INVISIBLE);continue;}
        String n=appName(p);
        if(!p.equals(pkgs[i])){
          pkgs[i]=p;if(bm[i]!=null)icons[i].setImageBitmap(bm[i]);names[i].setText(n);cells[i].setContentDescription("Open "+n);cells[i].setVisibility(VISIBLE);
          if(live){removeCallbacks(pops[i]);hide(cells[i]);postDelayed(pops[i],i*55L);}   // a new prediction pops in where the old one was
        }
        d.append(shown++==0?": ":", ").append(n);
      }
      card.setContentDescription(d);
    }
    void hide(View v){v.setScaleX(PageReveal.POP_START);v.setScaleY(PageReveal.POP_START);v.setAlpha(0);}
    void pop(View v){Spring.on(v,Spring.SCALE).tune(Spring.EXPRESSIVE).to(1);Spring.on(v,Spring.ALPHA).tune(Spring.STANDARD).to(1);}
    @Override void entrance(){
      if(!playEntrance||!motion)return;
      for(int i=0;i<4;i++){if(pkgs[i]==null)continue;removeCallbacks(pops[i]);hide(cells[i]);postDelayed(pops[i],70+i*55L);}
    }
    @Override void settle(){for(int i=0;i<4;i++){removeCallbacks(pops[i]);Spring.on(cells[i],Spring.SCALE).snap(1);Spring.on(cells[i],Spring.ALPHA).snap(1);}}
  }

  // ==========================================================================================
  // 2. Messages
  // ==========================================================================================

  final class Messages extends Live {
    final MsgRow[] rows=new MsgRow[4];final LinearLayout list,empty;final Idle idle;final TextView badge;
    final String[] ids=new String[4];final long[] times=new long[4];boolean bound;
    MsgRow typing;long typingAt;int retries;final Runnable retry=()->{if(!touching)update(System.currentTimeMillis());};
    final HashMap<String,Drawable> avatars=new HashMap<>();
    Messages(){
      Card c=new Card(FIXED,ROW*4+50);card=c;
      LinearLayout col=Today.column(h);col.setPadding(dp(16),dp(14),dp(16),dp(8));
      LinearLayout top=Today.row(h);
      if(messagesPackage!=null)top.addView(Today.appIcon(h,messagesPackage,20),new LinearLayout.LayoutParams(dp(20),dp(20)));
      TextView t=Glint.text(h,"Messages",15,650,Glint.INK);t.setPadding(dp(8),0,0,0);top.addView(t,new LinearLayout.LayoutParams(0,-2,1));
      badge=Glint.numerals(Glint.text(h,"",12,600,Glint.SYNCED));top.addView(badge);
      if(messagesPackage!=null){top.setOnClickListener(v->h.launch(messagesPackage,v));top.setContentDescription("Open Messages");}
      col.addView(top,new LinearLayout.LayoutParams(-1,dp(22)));
      FrameLayout body=new FrameLayout(h);
      list=Today.column(h);list.setPadding(0,dp(6),0,0);
      for(int i=0;i<4;i++){rows[i]=new MsgRow();rows[i].setVisibility(INVISIBLE);list.addView(rows[i],new LinearLayout.LayoutParams(-1,dp(ROW)));}
      body.addView(list,new FrameLayout.LayoutParams(-1,-1));
      empty=Today.column(h);empty.setGravity(Gravity.CENTER);
      idle=new Idle();empty.addView(idle,new LinearLayout.LayoutParams(dp(72),dp(52)));
      TextView et=Glint.text(h,"No new messages",15,620,Glint.INK);et.setPadding(0,dp(10),0,0);empty.addView(et);
      TextView es=Glint.text(h,"Recent message notifications appear here when notification access is on.",12.5f,450,Glint.INK3);es.setGravity(Gravity.CENTER);es.setPadding(dp(16),dp(3),dp(16),dp(16));empty.addView(es);
      empty.setVisibility(INVISIBLE);
      body.addView(empty,new FrameLayout.LayoutParams(-1,-1));
      col.addView(body,new LinearLayout.LayoutParams(-1,0,1));
      c.addView(col,new FrameLayout.LayoutParams(-1,-1));
    }
    boolean isMessage(LiveHub.Note n){
      if(n.pkg.equals(mailPackage)||n.pkg.equals(GMAIL)||n.pkg.equals(CLAUDE)||n.pkg.equals(CHATGPT)||n.promo())return false;
      if(MESSENGERS.contains(n.pkg))return true;
      return n.message||Notification.CATEGORY_MESSAGE.equals(n.category);
    }
    String id(LiveHub.Note n){return n.pkg+"|"+n.title;}
    @Override void update(long now){
      ArrayList<LiveHub.Note> conv=new ArrayList<>(4);HashSet<String> seen=new HashSet<>();
      for(LiveHub.Note n:h.hub.recent()){if(!isMessage(n)||!seen.add(id(n)))continue;conv.add(n);if(conv.size()==4)break;}
      boolean animate=bound&&motion&&visibleNow();
      String typingId=typing!=null&&typing.note!=null?id(typing.note):null;
      String[] newIds=new String[4];long[] newTimes=new long[4];int arrived=-1,unread=0;float stride=dpf(ROW);
      for(int i=0;i<4;i++){
        MsgRow r=rows[i];
        if(i>=conv.size()){r.setVisibility(INVISIBLE);r.note=null;continue;}
        LiveHub.Note n=conv.get(i);String id=id(n);newIds[i]=id;newTimes[i]=n.time;
        int was=-1;for(int j=0;j<4;j++)if(id.equals(ids[j])){was=j;break;}
        boolean fresh=bound&&(was<0||n.time>times[was]);
        r.setVisibility(VISIBLE);r.bind(n,now);
        if(now-n.time<15*60_000L)unread++;
        if(animate){
          // The list reorders in place: each conversation slides from where it was to where it now belongs.
          if(was>=0&&was!=i){Spring.on(r,Spring.Y).snapQuiet((was-i)*stride);Spring.on(r,Spring.Y).tune(Spring.STANDARD).to(0);}
          else if(was<0){Spring.on(r,Spring.Y).snapQuiet(-stride*0.4f);Spring.on(r,Spring.Y).tune(Spring.STANDARD).to(0);Spring.on(r,Spring.ALPHA).snapQuiet(0);Spring.on(r,Spring.ALPHA).tune(Spring.STANDARD).to(1);}
          if(fresh&&arrived<0)arrived=i;
        }
      }
      if(typing!=null&&(typing.note==null||!id(typing.note).equals(typingId)))endTyping(false);
      if(arrived>=0){retries=0;startTyping(rows[arrived]);}
      System.arraycopy(newIds,0,ids,0,4);System.arraycopy(newTimes,0,times,0,4);bound=true;
      boolean none=conv.isEmpty();
      list.setVisibility(none?INVISIBLE:VISIBLE);empty.setVisibility(none?VISIBLE:INVISIBLE);
      Today.tick(badge,unread>0?unread+" new":"");
      // Avatars no one shows any more can go.
      if(avatars.size()>12){HashSet<String> keep=new HashSet<>();for(LiveHub.Note n:conv)keep.add(n.key);avatars.keySet().retainAll(keep);}
      StringBuilder d=new StringBuilder("Messages. ");
      if(none)d.append("No new messages.");else{d.append(conv.size()).append(conv.size()==1?" conversation":" conversations");if(unread>0)d.append(", ").append(unread).append(" new");d.append('.');}
      card.setContentDescription(d);
    }
    Drawable avatarFor(LiveHub.Note n){
      Drawable mine=avatars.get(n.key);if(mine!=null)return mine;
      Drawable d=h.personIcon(n);
      if(d==null){if(n.largeIcon!=null&&retries<4){retries++;removeCallbacks(retry);postDelayed(retry,450);}return null;}
      // Our own copy, so another surface showing the same drawable never fights over its bounds.
      Drawable copy=d instanceof BitmapDrawable?new BitmapDrawable(getResources(),((BitmapDrawable)d).getBitmap()):d.getConstantState()!=null?d.getConstantState().newDrawable(getResources()).mutate():null;
      if(copy!=null)avatars.put(n.key,copy);
      return copy;
    }
    void startTyping(MsgRow r){
      if(typing!=null&&typing!=r)endTyping(false);
      typing=r;typingAt=SystemClock.uptimeMillis();
      r.dots.setVisibility(VISIBLE);r.preview.setVisibility(INVISIBLE);
      Spring.on(r.avatar,Spring.SCALE).snapQuiet(0.8f);Spring.on(r.avatar,Spring.SCALE).tune(Spring.EXPRESSIVE).to(1);
      kick();
    }
    void endTyping(boolean fade){
      MsgRow r=typing;typing=null;if(r==null)return;
      r.dots.setVisibility(INVISIBLE);r.preview.setVisibility(VISIBLE);
      if(fade&&motion){Spring.on(r.preview,Spring.ALPHA).snapQuiet(0);Spring.on(r.preview,Spring.ALPHA).tune(Spring.STANDARD).to(1);}else{Spring.on(r.preview,Spring.ALPHA).snap(1);}
    }
    @Override boolean animating(){return typing!=null||motion&&empty.getVisibility()==VISIBLE;}
    @Override boolean fast(){return typing!=null;}
    @Override void frame(float dt){
      if(typing!=null){if(SystemClock.uptimeMillis()-typingAt>=1500)endTyping(true);else typing.dots.tick(true);}
      if(empty.getVisibility()==VISIBLE)idle.tick(false);
    }
    @Override void settle(){endTyping(false);}
  }

  final class MsgRow extends LinearLayout {
    final View dot;final FrameLayout avatar;final ImageView photo;final TextView mono,name,time,preview;final Typing dots;LiveHub.Note note;
    MsgRow(){
      super(h);setGravity(Gravity.CENTER_VERTICAL);
      dot=new View(h);GradientDrawable g=new GradientDrawable();g.setShape(GradientDrawable.OVAL);g.setColor(Glint.SYNCED);dot.setBackground(g);
      LinearLayout.LayoutParams dl=new LinearLayout.LayoutParams(dp(8),dp(8));dl.rightMargin=dp(6);addView(dot,dl);
      avatar=new FrameLayout(h);
      photo=new ImageView(h);photo.setScaleType(ImageView.ScaleType.CENTER_CROP);photo.setOutlineProvider(oval);
      mono=Glint.text(h,"",14,650,Glint.INK);mono.setGravity(Gravity.CENTER);
      GradientDrawable mg=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0xFF8E8E96,0xFF5E5E66});mg.setShape(GradientDrawable.OVAL);mono.setBackground(mg);
      avatar.addView(photo,new FrameLayout.LayoutParams(-1,-1));avatar.addView(mono,new FrameLayout.LayoutParams(-1,-1));
      addView(avatar,new LinearLayout.LayoutParams(dp(38),dp(38)));
      LinearLayout w=Today.column(h);w.setPadding(dp(11),0,0,0);
      LinearLayout top=Today.row(h);
      name=Glint.text(h,"",14.5f,620,Glint.INK);name.setMaxLines(1);name.setEllipsize(TextUtils.TruncateAt.END);top.addView(name,new LinearLayout.LayoutParams(0,-2,1));
      time=Glint.numerals(Glint.text(h,"",12,500,Glint.INK3));time.setPadding(dp(8),0,0,0);top.addView(time);
      w.addView(top);
      FrameLayout pv=new FrameLayout(h);
      preview=Glint.text(h,"",13,430,Glint.INK2);preview.setMaxLines(1);preview.setEllipsize(TextUtils.TruncateAt.END);
      pv.addView(preview,new FrameLayout.LayoutParams(-1,-2,Gravity.CENTER_VERTICAL));
      dots=new Typing();dots.setVisibility(INVISIBLE);pv.addView(dots,new FrameLayout.LayoutParams(dp(38),dp(18),Gravity.CENTER_VERTICAL|Gravity.START));
      LinearLayout.LayoutParams pl=new LinearLayout.LayoutParams(-1,dp(19));pl.topMargin=dp(2);w.addView(pv,pl);
      addView(w,new LinearLayout.LayoutParams(0,-2,1));
      setOnClickListener(v->{if(note!=null)h.openNote(note,avatar);});StudioMotion.press(this,0.97f);
    }
    void bind(LiveHub.Note n,long now){
      note=n;
      String nm=Today.shortName(Today.clean(n.title.isEmpty()?n.app:n.title)),pv=Today.clean(n.text);
      if(!TextUtils.equals(name.getText(),nm))name.setText(nm);
      String ago=Today.ago(n.time);if(!TextUtils.equals(time.getText(),ago))time.setText(ago);
      String shown=pv.isEmpty()?"Message":pv;if(!TextUtils.equals(preview.getText(),shown))preview.setText(shown);
      boolean unread=now-n.time<15*60_000L;dot.setVisibility(unread?VISIBLE:INVISIBLE);
      Drawable d=messages==null?null:messages.avatarFor(n);
      if(d!=null){if(photo.getDrawable()!=d)photo.setImageDrawable(d);photo.setClipToOutline(true);photo.setVisibility(VISIBLE);mono.setVisibility(INVISIBLE);}
      else if(nameLike(n)){mono.setText(initials(nm));mono.setVisibility(VISIBLE);photo.setVisibility(INVISIBLE);}
      else{photo.setImageBitmap(h.icon(n.pkg,dp(38)));photo.setClipToOutline(false);photo.setVisibility(VISIBLE);mono.setVisibility(INVISIBLE);}
      setContentDescription(nm+", "+shown+", "+agoWords(n.time)+(unread?", new":"")+". Double tap to open.");
    }
  }

  /** iMessage's typing indicator: three dots rippling in a bubble. */
  final class Typing extends Drawn {
    final Paint bubble=fill(0x33FFFFFF),dotP=fill(Glint.INK);final RectF r=new RectF();
    Typing(){super(h);}
    @Override protected void onDraw(Canvas c){
      float w=getWidth(),hh=getHeight();r.set(0,0,w,hh);c.drawRoundRect(r,hh/2,hh/2,bubble);
      float sp=dpf(8.5f),cx=w/2-sp,cy=hh/2;
      for(int i=0;i<3;i++){
        float s=(float)Math.max(0,Math.sin(tt*2*Math.PI/0.9-i*0.75));
        dotP.setAlpha((int)(90+150*s));c.drawCircle(cx+i*sp,cy-dpf(1.6f)*s,dpf(2.5f),dotP);
      }
    }
  }

  /** The calm empty state: a chat bubble floating gently while its dots breathe. */
  final class Idle extends Drawn {
    final Paint line=stroke(1.6f,Glint.INK3),dotP=fill(Glint.INK2);final Path bubble=new Path();final RectF r=new RectF();
    Idle(){super(h);}
    @Override protected void onSizeChanged(int w,int hh,int ow,int oh){
      float bw=w*0.82f,bh=hh*0.66f,l=(w-bw)/2,t=dpf(3);r.set(l,t,l+bw,t+bh);
      bubble.reset();bubble.addRoundRect(r,bh/2,bh/2,Path.Direction.CW);
      Path tail=new Path();tail.moveTo(l+bw*0.18f,t+bh-dpf(3));tail.lineTo(l+bw*0.08f,t+bh+dpf(8));tail.lineTo(l+bw*0.36f,t+bh-dpf(1));tail.close();
      bubble.op(tail,Path.Op.UNION);
    }
    @Override protected void onDraw(Canvas c){
      float fy=motion?(float)Math.sin(tt*2*Math.PI/4.2)*dpf(1.6f):0;
      c.save();c.translate(0,fy);c.drawPath(bubble,line);
      float sp=dpf(9),cx=r.centerX(),cy=r.centerY();
      for(int i=0;i<3;i++){float s=motion?(float)(0.5+0.5*Math.sin(tt*2*Math.PI/2.6-i*0.9)):0.5f;dotP.setAlpha((int)(60+150*s));c.drawCircle(cx+(i-1)*sp,cy,dpf(2.4f)+dpf(0.6f)*s,dotP);}
      c.restore();
    }
  }

  // ==========================================================================================
  // 3. Mail
  // ==========================================================================================

  final class Mail extends Live {
    final Rolling count;final TextView sender,subject;LiveHub.Note latest;
    Mail(){
      Card c=new Card(SMALL);card=c;
      LinearLayout col=Today.column(h);col.setPadding(dp(16),dp(14),dp(16),dp(14));
      LinearLayout top=Today.row(h);if(mailPackage!=null)top.addView(Today.appIcon(h,mailPackage,26),new LinearLayout.LayoutParams(dp(26),dp(26)));
      TextView name=Glint.text(h,mailLabel,13,620,Glint.INK2);name.setPadding(dp(8),0,0,0);top.addView(name);
      col.addView(top);
      count=new Rolling();LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,dp(48));cp.topMargin=dp(4);col.addView(count,cp);
      col.addView(new View(h),new LinearLayout.LayoutParams(1,0,1));
      sender=Glint.text(h,"",14,640,Glint.INK);sender.setMaxLines(1);sender.setEllipsize(TextUtils.TruncateAt.END);col.addView(sender);
      subject=Glint.text(h,"",12.5f,440,Glint.INK2);subject.setMaxLines(2);subject.setEllipsize(TextUtils.TruncateAt.END);subject.setPadding(0,dp(2),0,0);col.addView(subject);
      c.addView(col,new FrameLayout.LayoutParams(-1,-1));
      if(mailPackage!=null)c.setOnClickListener(v->{if(latest!=null)h.openNote(latest,v);else h.launch(mailPackage,v);});StudioMotion.press(c,0.96f);
    }
    @Override void update(long now){
      int n=0;LiveHub.Note best=null;
      for(LiveHub.Note x:h.hub.recent())if(x.pkg.equals(mailPackage)){n++;if(best==null)best=x;}
      latest=best;count.set(n,"new");
      if(best==null){Today.tick(sender,mailPackage==null?"No mail app":"No recent mail");Today.tick(subject,mailPackage==null?"Install an email app to use this card.":"Mail notifications appear here.");}
      else{Today.tick(sender,Today.shortName(Today.clean(best.title.isEmpty()?best.app:best.title)));Today.tick(subject,Today.clean(best.text));}
      card.setContentDescription(mailLabel+". "+n+" new"+(best==null?"":". Latest from "+best.title+": "+best.text));
    }
    @Override boolean animating(){return count.roll.moving();}
    @Override void frame(float dt){count.roll.step(dt);count.tick(true);}
  }

  /** A count whose digits roll like an odometer when it changes: up when it grows, down when it shrinks. */
  final class Rolling extends Drawn {
    final Paint num=ink(40,700,Glint.INK),cap=ink(13,560,Glint.INK3);final char[] from=new char[8],to=new char[8];
    int fromN,toN,value=Integer.MIN_VALUE;boolean up;String caption="";final float digit,capH;
    final Val roll=new Val(1,new float[]{0.5f,0.8f},0.001f);
    Rolling(){super(h);digit=num.measureText("0");capH=num.getTextSize()*0.72f;}
    void set(int v,String captionText){
      caption=captionText;
      if(v==value){invalidate();return;}
      boolean animate=value!=Integer.MIN_VALUE&&motion&&visibleNow();
      System.arraycopy(to,0,from,0,toN);fromN=toN;
      String s=Integer.toString(Math.max(0,v));toN=Math.min(to.length,s.length());s.getChars(0,toN,to,0);
      up=v>value;value=v;
      if(animate){roll.v=0;roll.vel=0;roll.target=1;kick();}else roll.snap(1);
      invalidate();
    }
    @Override protected void onDraw(Canvas c){
      if(toN==0)return;
      float hh=getHeight(),base=(hh+capH)/2,lineH=num.getTextSize()*1.1f;
      float p=roll.v,a=p<0?0:p>1?1:p,dir=up?-1:1;
      float W=fromN*digit+(toN-fromN)*digit*a;   // the number's width eases between digit counts
      c.save();c.clipRect(0,0,W+dpf(2),hh);
      int n=Math.max(fromN,toN);
      for(int j=0;j<n;j++){
        char fc=j<fromN?from[fromN-1-j]:0,tc=j<toN?to[toN-1-j]:0;float x=W-(j+1)*digit;
        if(fc==tc){num.setAlpha(0xF5);c.drawText(to,toN-1-j,1,x,base,num);continue;}
        if(fc!=0&&a<1){num.setAlpha((int)(0xF5*(1-a)));c.drawText(from,fromN-1-j,1,x,base+dir*lineH*p,num);}
        if(tc!=0){num.setAlpha((int)(0xF5*a));c.drawText(to,toN-1-j,1,x,base-dir*lineH*(1-p),num);}
      }
      c.restore();num.setAlpha(0xF5);
      c.drawText(caption,W+dpf(6),base,cap);
    }
  }

  // ==========================================================================================
  // 7. Light
  // ==========================================================================================

  static float[] sample(SunLight.Day d,long[] window){
    long start=d.sunrise>0?d.sunrise-90*60_000L:Today.startOfDay(d.sunset>0?d.sunset:System.currentTimeMillis())+5*3600_000L;
    long end=d.sunset>0?d.sunset+90*60_000L:start+14*3600_000L;
    window[0]=start;window[1]=end;
    float[] e=new float[97];
    for(int i=0;i<e.length;i++)e[i]=(float)SunLight.elevation(start+(end-start)*i/(e.length-1),d.place.lat,d.place.lon);
    return e;
  }

  final class SunCard extends Live {
    final TextView phase,at,big,small;final ImageView glyph;final Arc arc;
    SunLight.Day today,tomorrow;String dayKey="";boolean loading,golden,night,showingMoon;int accent;
    SunCard(){
      Card c=new Card(SMALL);card=c;
      LinearLayout col=Today.column(h);col.setPadding(dp(16),dp(14),dp(16),dp(14));
      LinearLayout top=Today.row(h);
      glyph=new ImageView(h);glyph.setImageDrawable(Glyphs.make(h,"sun",0xFFFFC27A));top.addView(glyph,new LinearLayout.LayoutParams(dp(18),dp(18)));
      phase=Glint.text(h,"Light",13,640,Glint.INK2);phase.setPadding(dp(6),0,dp(4),0);phase.setMaxLines(1);phase.setEllipsize(TextUtils.TruncateAt.END);top.addView(phase,new LinearLayout.LayoutParams(0,-2,1));
      at=Glint.numerals(Glint.text(h,"",12,560,Glint.INK3));top.addView(at);
      col.addView(top);
      arc=new Arc();LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(-1,0,1);ap.topMargin=dp(4);ap.bottomMargin=dp(6);col.addView(arc,ap);
      big=Glint.numerals(Glint.text(h,"",22,700,Glint.INK));big.setMaxLines(1);col.addView(big);
      small=Glint.text(h,"",12,520,Glint.INK2);small.setMaxLines(1);small.setEllipsize(TextUtils.TruncateAt.END);small.setPadding(0,dp(1),0,0);col.addView(small);
      c.addView(col,new FrameLayout.LayoutParams(-1,-1));
      c.setOnClickListener(v->openCamera(v));StudioMotion.press(c,0.96f);
    }
    @Override void update(long now){
      TimeZone tz=TimeZone.getDefault();
      String key=new SimpleDateFormat("yyyyMMdd",Locale.US).format(new Date(now))+tz.getID();
      if(!key.equals(dayKey)&&!loading){
        loading=true;
        h.bg(()->{
          SunLight.Day d=SunLight.day(now,tz),t=SunLight.day(now+86_400_000L,tz);long[] wa=new long[2],wb=new long[2];float[] a=sample(d,wa),b=sample(t,wb);
          h.handler.post(()->{loading=false;dayKey=key;today=d;tomorrow=t;arc.load(a,wa,b,wb);update(System.currentTimeMillis());kick();});
        });
      }
      if(today==null){Today.tick(big,"—");Today.tick(small,"Reading the sky…");return;}
      SunLight.Day d=today;SunLight.Light l=SunLight.at(now,tz);
      boolean afterDusk=d.blueEveningEnd>0&&now>=d.blueEveningEnd;
      night=afterDusk||d.blueMorningStart>0&&now<d.blueMorningStart;
      golden=d.sunrise>0&&(now>=d.sunrise&&now<d.goldenMorningEnd||now>=d.goldenEveningStart&&now<d.sunset);
      long target;String b,s;
      if(now<d.sunrise){target=d.sunrise;s="until sunrise";}
      else if(now<d.goldenMorningEnd){target=d.goldenMorningEnd;s="of golden hour left";}
      else if(now<d.goldenEveningStart){target=d.goldenEveningStart;s="until golden hour";}
      else if(now<d.sunset){target=d.sunset;s="until sunset";}
      else if(now<d.blueEveningEnd){target=d.blueEveningEnd;s="of blue hour left";}
      else{target=tomorrow.sunrise;s="until sunrise";}
      b=dur(target-now);
      Today.tick(big,b);Today.tick(small,s);Today.tick(at,Today.clock(target));Today.tick(phase,l.phase);
      if(l.accent!=accent||night!=showingMoon){
        accent=l.accent;showingMoon=night;
        glyph.setImageDrawable(night?new GlintWidgets.FocusPage.Moon():Glyphs.make(h,"sun",accent));
      }
      boolean switched=arc.showTomorrow!=afterDusk;
      arc.night=night;arc.golden=golden;arc.showTomorrow=afterDusk;arc.choose();arc.accent(l.accent);
      float f=(now-arc.start)/(float)Math.max(1,arc.end-arc.start);f=f<0?0:f>1?1:f;
      if(switched)arc.sunF.snap(f);else go(arc.sunF,f);
      arc.invalidate();
      card.setContentDescription("Light. "+l.phase+". "+durWords(target-now)+" "+s+", at "+Today.clock(target).replace(' ',' ')+".");
    }
    @Override boolean animating(){return arc.sunF.moving()||motion&&(golden||night);}
    @Override boolean fast(){return arc.sunF.moving();}
    @Override void frame(float dt){arc.sunF.step(dt);arc.tick(fast());}
    @Override void entrance(){if(!motion||today==null||night)return;arc.sunF.from(0,0.12f);}   // the sun rises along its path to now
  }

  /** The sun's path for the day, the golden band at the horizon, and where the sun is now. */
  final class Arc extends Drawn {
    final Paint lit=stroke(2.4f,0xFFFFFFFF),dim=stroke(2.4f,0x33FFFFFF),horizon=stroke(1f,0xFFFFFFFF),dot=fill(0xFFFFFFFF),glow=fill(0xFFFFFFFF),band=fill(0xFFFFFFFF),moonP=fill(0xFFB9A4FF);
    final Path curve=new Path(),moon=new Path();float[] elev,elevA,elevB;long start,end;long[] winA,winB;boolean showTomorrow,night,golden;int accent;
    final Val sunF=new Val(0,new float[]{1.2f,0.92f},0.0004f);
    float pad,hz,top,scale,below;Shader warm,cool;
    Arc(){super(h);}
    void load(float[] a,long[] wa,float[] b,long[] wb){elevA=a;winA=wa;elevB=b;winB=wb;elev=null;choose();}
    void choose(){
      float[] e=showTomorrow?elevB:elevA;long[] w=showTomorrow?winB:winA;
      if(e!=null&&e!=elev){elev=e;start=w[0];end=w[1];rebuild();}
    }
    void accent(int c){if(c!=accent){accent=c;rebuild();}}
    @Override protected void onSizeChanged(int w,int hh,int ow,int oh){rebuild();}
    void rebuild(){
      float w=getWidth(),hh=getHeight();if(elev==null||w<=0||hh<=0)return;
      pad=dpf(10);top=dpf(10);hz=hh*0.68f;
      float max=10;for(float e:elev)max=Math.max(max,e);
      scale=(hz-top)/max;below=(hh-hz-dpf(3))/14f;
      curve.reset();
      for(int i=0;i<elev.length;i++){float x=pad+(w-2*pad)*i/(elev.length-1),y=yFor(elev[i]);if(i==0)curve.moveTo(x,y);else curve.lineTo(x,y);}
      lit.setShader(new LinearGradient(0,top,0,hh,new int[]{0xFFFFF4D6,0xFFFFB35C,0xFF7AA7FF},new float[]{0,0.6f,0.95f},Shader.TileMode.CLAMP));
      horizon.setShader(new LinearGradient(pad,0,w-pad,0,new int[]{0x00FFFFFF,0x40FFFFFF,0x40FFFFFF,0x00FFFFFF},new float[]{0,.15f,.85f,1},Shader.TileMode.CLAMP));
      band.setShader(new LinearGradient(0,hz-6*scale,0,hz+3*below,new int[]{0x00FFB35C,0x38FFB35C,0x302F5BD3,0x002F5BD3},new float[]{0,.62f,.78f,1},Shader.TileMode.CLAMP));
      int a=accent==0?0xFFFFC27A:accent;float gr=dpf(16);
      warm=new RadialGradient(0,0,gr,new int[]{(a&0xFFFFFF)|0xB0000000,(a&0xFFFFFF)|0x38000000,a&0xFFFFFF},new float[]{0,.45f,1},Shader.TileMode.CLAMP);
      cool=new RadialGradient(0,0,dpf(20),new int[]{0x70B9A4FF,0x00B9A4FF},null,Shader.TileMode.CLAMP);
      float r=dpf(7);moon.reset();moon.addCircle(0,0,r,Path.Direction.CW);Path cut=new Path();cut.addCircle(r*0.55f,-r*0.35f,r*0.85f,Path.Direction.CW);moon.op(cut,Path.Op.DIFFERENCE);
      invalidate();
    }
    float yFor(float e){e=Math.max(-14,e);return e>=0?hz-e*scale:hz-e*below;}
    float yAt(float f){int n=elev.length-1;float x=(f<0?0:f>1?1:f)*n;int i=(int)x;if(i>=n)return yFor(elev[n]);return yFor(elev[i]+(elev[i+1]-elev[i])*(x-i));}
    @Override protected void onDraw(Canvas c){
      if(elev==null||warm==null)return;
      float w=getWidth(),hh=getHeight();
      c.drawRect(pad,hz-6*scale,w-pad,hz+3*below,band);
      c.drawLine(pad,hz,w-pad,hz,horizon);
      float f=sunF.v,x=pad+(w-2*pad)*(f<0?0:f>1?1:f);
      if(night){c.drawPath(curve,dim);}
      else{c.save();c.clipRect(0,0,x,hh);c.drawPath(curve,lit);c.restore();c.save();c.clipRect(x,0,w,hh);c.drawPath(curve,dim);c.restore();}
      if(!night){
        float y=yAt(f);
        float pulse=golden&&motion?(float)(0.5+0.5*Math.sin(tt*2*Math.PI/3.6)):0.5f;   // golden hour breathes, slowly
        float s=golden?1.15f+0.35f*pulse:0.9f;
        glow.setShader(warm);glow.setAlpha(golden?(int)(170+85*pulse):150);
        c.save();c.translate(x,y);c.scale(s,s);c.drawCircle(0,0,dpf(16),glow);c.restore();
        c.drawCircle(x,y,dpf(4.5f),dot);
      }else{
        float mx=w-pad-dpf(12),my=top+dpf(8),b=motion?(float)(0.5+0.5*Math.sin(tt*2*Math.PI/6.0)):0.5f;
        glow.setShader(cool);glow.setAlpha((int)(120+100*b));
        c.save();c.translate(mx,my);c.drawCircle(0,0,dpf(20),glow);c.drawPath(moon,moonP);c.restore();
      }
    }
  }

  // ==========================================================================================
  // Weather: the sky itself, live (Open-Meteo via WeatherFeed)
  // ==========================================================================================

  final class WeatherCard extends Live {
    final WeatherFace face;WeatherFeed.Now n;
    WeatherCard(){
      Card c=new Card(MEDIUM);card=c;
      face=new WeatherFace();c.addView(face,new FrameLayout.LayoutParams(-1,-1));
      if(c.getBackground() instanceof LiquidGlass.Surface)face.glass((LiquidGlass.Surface)c.getBackground(),0x80);   // the wall's scrim already darkens it
      c.setClipToOutline(true);c.setOutlineProvider(ViewOutlineProvider.BACKGROUND);   // clip to the glass itself, so its rim isn't cut at the corners
      c.setOnClickListener(v->h.launch("@weather",v));
      StudioMotion.press(c,0.97f);
    }
    boolean installed(String pkg){try{h.getPackageManager().getPackageInfo(pkg,0);return true;}catch(Exception e){return false;}}
    @Override void update(long now){
      WeatherFeed.Now w=WeatherFeed.get(h);
      if(w!=n){n=w;face.bind(w);}
      WeatherFeed.refresh(h,false);
    }
    @Override boolean animating(){return motion&&n!=null&&n.valid();}
    @Override boolean fast(){return false;}
    @Override void frame(float dt){face.tick(false);}
  }

  /** One drawn surface: the sky's gradient and weather, then the reading on top. Nothing is allocated per frame. */
  final class WeatherFace extends Drawn {
    WeatherFeed.Now n;
    final Paint sky=new Paint(),glow=new Paint(Paint.ANTI_ALIAS_FLAG),cloudP=fill(0xFFFFFFFF),dropP=stroke(1.3f,0xB0FFFFFF),flakeP=fill(0xE6FFFFFF),starP=fill(0xFFFFFFFF),flashP=fill(0xFFFFFFFF),line=fill(0x33FFFFFF);
    final Paint place=ink(15,640,0xFFFFFFFF),temp=ink(40,500,0xFFFFFFFF),cond=ink(13.5f,600,0xFFFFFFFF),hl=ink(13,560,0xE6FFFFFF),hour=ink(11.5f,600,0xD9FFFFFF),htemp=ink(13,620,0xFFFFFFFF);
    final Paint glyph=stroke(1.7f,0xFFFFFFFF),glyphFill=fill(0xFFFFFFFF),sunFill=fill(0xFFFFD35C);
    final Path tmp=new Path();
    int top,bottom;boolean day=true;float cloud,rain,snow,storm,fog;
    /** The glass this face sits on: tinted by the weather but still clear, so the wallpaper bends through it. */
    LiquidGlass.Surface glass;int tintAlpha=0x99;
    void glass(LiquidGlass.Surface g,int alpha){
      glass=g;tintAlpha=alpha;
      // White words on clear glass: a soft shadow keeps them readable over bright weather and bright wallpaper.
      for(Paint p:new Paint[]{place,temp,cond,hl,hour,htemp,probability})p.setShadowLayer(dpf(3),0,dpf(0.5f),0x4D000000);
      colours();
    }String tempText="",condText="",hlText="",placeText="";
    final String[] hourLabel=new String[6],hourTemp=new String[6],chance=new String[6];
    final float[] chanceWidth=new float[6];
    final float minColumn=Math.max(dpf(39),Math.max(hour.measureText("12PM"),htemp.measureText("−100°"))+dpf(5));
    String visiblePlace="";
    final boolean[] hourDay=new boolean[6];
    final int[] hourCode=new int[6];
    final Paint probability=ink(10,680,0xFFFFFFFF),shade=fill(0xFFFFFFFF);
    final Path crescent=new Path();
    int hours;
    WeatherFace(){super(h);
      crescent.moveTo(.32f,-.83f);
      crescent.cubicTo(-.36f,-.22f,.18f,.62f,.89f,.36f);
      crescent.cubicTo(.36f,1.4f,-1.04f,.91f,-.92f,-.08f);
      crescent.cubicTo(-.86f,-.64f,-.31f,-1.06f,.32f,-.83f);
      crescent.close();
      place.setTextAlign(Paint.Align.LEFT);hour.setTextAlign(Paint.Align.CENTER);htemp.setTextAlign(Paint.Align.CENTER);cond.setTextAlign(Paint.Align.RIGHT);hl.setTextAlign(Paint.Align.RIGHT);}
    void fitPlace(){
      float width=getWidth()-dpf(64);
      if(width<=0||place.measureText(placeText)<=width){visiblePlace=placeText;return;}
      int count=place.breakText(placeText,true,Math.max(0,width-place.measureText("…")),null);
      visiblePlace=placeText.substring(0,count).trim()+"…";
    }
    final android.content.SharedPreferences.OnSharedPreferenceChangeListener unitListener=(prefs,key)->{
      if(key==null||"unit".equals(key))bind(n);
    };
    @Override protected void onAttachedToWindow(){
      super.onAttachedToWindow();
      h.getSharedPreferences(WeatherData.PREFS,0).registerOnSharedPreferenceChangeListener(unitListener);
      if(n!=null)bind(n);
    }
    @Override protected void onDetachedFromWindow(){
      h.getSharedPreferences(WeatherData.PREFS,0).unregisterOnSharedPreferenceChangeListener(unitListener);
      super.onDetachedFromWindow();
    }
    void bind(WeatherFeed.Now w){
      n=w;
      View card=getParent() instanceof View?(View)getParent():null;
      if(card!=null&&(w==null||!w.valid()))card.setContentDescription("Weather, updating");
      if(w==null||!w.valid()){placeText="Weather";tempText="—";condText="Updating…";hlText="";hours=0;cloud=rain=snow=storm=fog=0;day=true;fitPlace();colours();invalidate();return;}
      day=w.day;cloud=w.cloud;rain=w.rain;snow=w.snow;storm=w.storm;fog=w.fog;
      WeatherData.Units units=WeatherData.units(h);
      int current=WeatherFeed.degrees(w.temp,units.f),high=WeatherFeed.degrees(w.high,units.f),low=WeatherFeed.degrees(w.low,units.f);
      placeText=w.place.isEmpty()?"My Location":w.place;tempText=current+"°";condText=w.condition;hlText="H:"+high+"°  L:"+low+"°";
      if(card!=null)card.setContentDescription("Weather, "+placeText+", "+current+" degrees "+(units.f?"Fahrenheit":"Celsius")+", "+w.condition+". High "+high+", low "+low+".");
      hours=0;
      SimpleDateFormat f=new SimpleDateFormat(units.h24?"HH":"ha",Locale.US);
      Calendar clock=Calendar.getInstance();
      for(long[] hr:w.hours){
        if(hours>=6)break;
        int i=hours++;
        clock.setTimeInMillis(hr[0]);
        int local=clock.get(Calendar.HOUR_OF_DAY);
        hourLabel[i]=i==0?"Now":f.format(clock.getTime());
        hourTemp[i]=i==0?tempText:WeatherFeed.degrees(hr[1]/10f,units.f)+"°";
        hourCode[i]=i==0?w.code:(int)hr[2];
        hourDay[i]=i==0?day:(hr.length>4&&hr[4]>=0?hr[4]==1:local>=7&&local<18);
        chance[i]=hr.length>3&&hr[3]>=30&&hr[3]<=100?hr[3]+"%":null;
        chanceWidth[i]=chance[i]==null?0:probability.measureText(chance[i]);
      }
      fitPlace();colours();invalidate();
    }
    /** iPhone's Weather palette: the sky's real colour for the condition and the time of day. */
    void colours(){
      int a,b;
      if(storm>0.5f){a=day?0xFF39424F:0xFF0E1218;b=day?0xFF59626E:0xFF232A35;}
      else if(snow>0.1f){a=day?0xFF7A8EA6:0xFF1E2838;b=day?0xFFB2C1D2:0xFF3A4658;}
      else if(rain>0.1f){a=day?0xFF46566A:0xFF111A26;b=day?0xFF6D7C8D:0xFF283241;}
      else if(fog>0.3f){a=day?0xFF7C858F:0xFF1E232A;b=day?0xFFA7AEB5:0xFF3A4049;}
      else if(cloud>0.6f){a=day?0xFF5C6E84:0xFF161E2B;b=day?0xFF8C9CAE:0xFF2D3748;}
      else{a=day?0xFF2A73E8:0xFF081430;b=day?0xFF6AAFFC:0xFF1C2C57;}
      if(getHeight()>0)sky.setShader(new LinearGradient(0,0,0,getHeight(),a,b,Shader.TileMode.CLAMP));
      if(glass!=null){
        // The weather's own colour, at a little over half strength: it reads as the sky, and the warp still shows.
        int mid=ClockUi.mix(a,b,0.5f);
        glass.tint=(mid&0xFFFFFF)|(tintAlpha<<24);glass.fallback.fill.setColor((mid&0xFFFFFF)|0xD9000000);glass.changed();
        sky.setAlpha(0x18);   // just a hint of the sky's top-to-bottom shading over the glass
      }
      glow.setShader(new RadialGradient(0,0,dpf(70),new int[]{day?0x99FFE39A:0x55C9D6FF,0x00FFE39A},null,Shader.TileMode.CLAMP));
      cloudP.setShader(new RadialGradient(0,0,100,new int[]{day?0xFFFFFFFF:0xFFB8C4D8,day?0x99FFFFFF:0x80B8C4D8,0x00FFFFFF},new float[]{0,0.45f,1},Shader.TileMode.CLAMP));
    }
    @Override protected void onSizeChanged(int w,int hh,int ow,int oh){
      colours();
      fitPlace();
      if(hh>0)shade.setShader(new LinearGradient(0,0,0,hh,0x0A03122A,0x5303122A,Shader.TileMode.CLAMP));
    }
    float hash(float x){float p=(float)(x*0.1031-Math.floor(x*0.1031));p*=p+33.33f;p*=p+p;return p-(float)Math.floor(p);}
    @Override protected void onDraw(Canvas c){
      float w=getWidth(),hh=getHeight();double t=motion?tt:0;
      c.drawRect(0,0,w,hh,sky);
      // Sun or moon glow, breathing slowly; stars twinkle on clear nights.
      float clear=1-Math.max(cloud,Math.max(rain,snow));
      if(clear>0.15f){
        float b=(float)(0.85+0.15*Math.sin(t*2*Math.PI/5));
        c.save();c.translate(w*0.86f,hh*0.12f);c.scale(b,b);glow.setAlpha((int)(255*Math.min(1,clear*1.2f)));c.drawCircle(0,0,dpf(70),glow);c.restore();
        if(!day)for(int i=0;i<24;i++){float sx=hash(i*1.7f)*w,sy=hash(i*3.3f+1)*hh*0.55f,tw=(float)(0.35+0.65*(0.5+0.5*Math.sin(t*(0.8+hash(i)*1.6)+i)));starP.setAlpha((int)(200*tw*clear));c.drawCircle(sx,sy,dpf(0.6f+hash(i*7)*0.9f),starP);}
      }
      // Clouds drift across, two depths.
      if(cloud>0.15f)for(int i=0;i<6;i++){
        float speed=dpf(5+i*2.5f);float span=w+dpf(220);float x=(float)((hash(i*5.1f)*span+t*speed)%span)-dpf(110);
        float y=hh*(0.02f+0.30f*hash(i*2.9f)),r=dpf(40+30*hash(i*1.3f));
        cloudP.setAlpha((int)(255*Math.min(0.5f,0.18f+0.32f*cloud)));
        puff(c,x,y,r);puff(c,x+r*0.85f,y+r*0.18f,r*0.75f);puff(c,x-r*0.8f,y+r*0.22f,r*0.65f);
      }
      // Rain: slanted drops; snow: drifting flakes.
      if(rain>0.05f){int count=(int)(18+42*rain);float len=dpf(9+6*rain),slant=dpf(3);
        dropP.setAlpha((int)(110+110*rain));
        for(int i=0;i<count;i++){float x=hash(i*1.91f)*w,sp=dpf(260+160*hash(i*3.7f));float y=(float)((hash(i*7.3f)*hh+t*sp)%(hh+len))-len;c.drawLine(x+slant*(y/hh),y,x+slant*(y/hh)-slant*0.4f,y+len,dropP);}}
      if(snow>0.05f){int count=(int)(14+30*snow);
        for(int i=0;i<count;i++){float x=hash(i*2.31f)*w+(float)Math.sin(t*0.9+i)*dpf(8),sp=dpf(22+18*hash(i*1.7f));float y=(float)((hash(i*5.9f)*hh+t*sp)%(hh+dpf(4)))-dpf(2);c.drawCircle(x,y,dpf(1.4f+1.2f*hash(i*9.1f)),flakeP);}}
      if(storm>0.3f){float f=(float)Math.pow(Math.max(0,Math.sin(t*0.61)*Math.sin(t*1.73+1)*Math.sin(t*0.29+2)),10);if(f>0.01f){flashP.setAlpha((int)(170*f));c.drawRect(0,0,w,hh,flashP);}}
      c.drawRect(0,0,w,hh,shade);
      // The reading.
      float pad=dpf(16),y=pad+place.getTextSize();
      c.drawText(visiblePlace,pad,y,place);
      c.drawText(tempText,pad-dpf(1),y+temp.getTextSize()*0.95f,temp);
      float rx=w-pad;
      if(n!=null&&n.valid())drawIcon(c,n.code,day,rx-dpf(11),pad+dpf(10),dpf(11));
      c.drawText(condText,rx,pad+dpf(42),cond);
      c.drawText(hlText,rx,pad+dpf(60),hl);
      // A short card (landscape rows, larger Display size or text) drops the hourly row rather than overlap the reading.
      float readingBottom=Math.max(y+temp.getTextSize()*0.95f+temp.descent(),pad+dpf(60)+hl.descent());
      if(hours>0&&readingBottom+dpf(5)<=hh-dpf(69)){
        float rowTop=hh-dpf(63);c.drawRect(pad,rowTop-dpf(6),w-pad,rowTop-dpf(6)+Math.max(1,dpf(0.6f)),line);
        int columns=Math.min(hours,Math.max(1,(int)((w-2*pad)/minColumn)));
        float cw=(w-2*pad)/columns;
        for(int i=0;i<columns;i++){
          float cx=pad+cw*(i+.5f);
          c.drawText(hourLabel[i],cx,rowTop+dpf(10),hour);
          float width=chanceWidth[i];
          if(width>0&&width+dpf(20)<=cw){
            float left=cx-(width+dpf(16))/2;
            drawIcon(c,hourCode[i],hourDay[i],left+dpf(6),rowTop+dpf(25),dpf(6));
            c.drawText(chance[i],left+dpf(16),rowTop+dpf(29),probability);
          }else drawIcon(c,hourCode[i],hourDay[i],cx,rowTop+dpf(25),dpf(8));
          c.drawText(hourTemp[i],cx,rowTop+dpf(50),htemp);
        }
      }
    }
    /** A soft, feathered puff of cloud (one shared radial gradient, scaled). */
    void puff(Canvas c,float x,float y,float r){c.save();c.translate(x,y);c.scale(r/100f,r/100f*0.62f);c.drawCircle(0,0,100,cloudP);c.restore();}

    /** Small condition symbols in the spirit of SF Symbols: sun, moon, cloud, rain, snow, bolt, fog. */
    void drawIcon(Canvas c,int code,boolean isDay,float cx,float cy,float r){
      boolean clear=code<=1,partly=code==2,fogC=code==45||code==48,rainC=code>=51&&code<=67||code>=80&&code<=82,snowC=code>=71&&code<=77||code==85||code==86,stormC=code>=95;
      glyph.setStrokeWidth(Math.max(1,r*0.16f));
      if(clear||partly){
        float sx=partly?cx-r*0.45f:cx,sy=partly?cy-r*0.35f:cy,sr=partly?r*0.55f:r*0.62f;
        if(isDay){sunFill.setColor(0xFFFFD35C);c.drawCircle(sx,sy,sr*0.62f,sunFill);if(!partly)for(int k=0;k<8;k++){double a=k*Math.PI/4;c.drawLine(sx+(float)Math.cos(a)*sr*0.85f,sy+(float)Math.sin(a)*sr*0.85f,sx+(float)Math.cos(a)*sr*1.15f,sy+(float)Math.sin(a)*sr*1.15f,glyph);}}
        else{sunFill.setColor(0xFFE9EEFF);c.save();c.translate(sx,sy);c.scale(sr*1.28f,sr*1.28f);c.drawPath(crescent,sunFill);c.restore();}
        if(!partly)return;
      }
      // Cloud body
      float by=cy+(rainC||snowC||stormC?-r*0.25f:0);
      c.drawCircle(cx-r*0.35f,by+r*0.1f,r*0.38f,glyphFill);c.drawCircle(cx+r*0.12f,by-r*0.12f,r*0.48f,glyphFill);c.drawCircle(cx+r*0.55f,by+r*0.12f,r*0.34f,glyphFill);
      c.drawRect(cx-r*0.35f,by+r*0.1f,cx+r*0.55f,by+r*0.46f,glyphFill);
      if(rainC)for(int k=0;k<3;k++){float x=cx-r*0.35f+k*r*0.42f;c.drawLine(x,by+r*0.7f,x-r*0.15f,by+r*1.05f,glyph);}
      if(snowC)for(int k=0;k<3;k++){float x=cx-r*0.35f+k*r*0.42f;c.drawCircle(x,by+r*0.85f,r*0.09f,glyphFill);}
      if(stormC){tmp.reset();tmp.moveTo(cx+r*0.1f,by+r*0.5f);tmp.lineTo(cx-r*0.12f,by+r*0.9f);tmp.lineTo(cx+r*0.06f,by+r*0.9f);tmp.lineTo(cx-r*0.08f,by+r*1.25f);glyph.setColor(0xFFFFD35C);c.drawPath(tmp,glyph);glyph.setColor(0xFFFFFFFF);}
      if(fogC)for(int k=0;k<2;k++)c.drawLine(cx-r*0.6f,by+r*(0.75f+k*0.3f),cx+r*0.7f,by+r*(0.75f+k*0.3f),glyph);
    }
  }

  // ==========================================================================================
  // Sun Compass: where the sun is, and where it will set, relative to where the phone points
  // ==========================================================================================

  final class SunCompass extends Live implements android.hardware.SensorEventListener {
    final CompassFace face=new CompassFace();android.hardware.SensorManager sm;android.hardware.Sensor rot;boolean listening;
    double lat=34,lon=-118;boolean placed;float heading,target;final float[] m=new float[9],o=new float[3];
    SunCompass(){
      Card c=new Card(MEDIUM);card=c;c.addView(face,new FrameLayout.LayoutParams(-1,-1));
      sm=h.getSystemService(android.hardware.SensorManager.class);rot=sm==null?null:sm.getDefaultSensor(android.hardware.Sensor.TYPE_ROTATION_VECTOR);
      c.setOnClickListener(v->openCamera(v));StudioMotion.press(c,0.97f);
    }
    @Override void update(long now){
      if(!placed){placed=true;h.bg(()->{double[] p=WeatherFeed.position(h);h.handler.post(()->{lat=p[0];lon=p[1];face.recompute(System.currentTimeMillis());face.invalidate();});});}
      face.recompute(now);face.invalidate();
      card.setContentDescription(face.description());
    }
    void listen(boolean on){
      if(rot==null||on==listening)return;listening=on;
      if(on)sm.registerListener(this,rot,android.hardware.SensorManager.SENSOR_DELAY_UI);else sm.unregisterListener(this);
    }
    @Override public void onSensorChanged(android.hardware.SensorEvent e){
      android.hardware.SensorManager.getRotationMatrixFromVector(m,e.values);android.hardware.SensorManager.getOrientation(m,o);
      float deg=(float)Math.toDegrees(o[0]);
      // Declination: magnetic → true north at this place.
      try{deg+=new android.hardware.GeomagneticField((float)lat,(float)lon,0,System.currentTimeMillis()).getDeclination();}catch(Exception ignored){}
      target=(deg%360+360)%360;kick();
    }
    @Override public void onAccuracyChanged(android.hardware.Sensor s,int a){}
    @Override boolean animating(){boolean on=active&&reveal>0.5f&&card.isShown();listen(on);return on&&motion;}
    @Override boolean fast(){return Math.abs(diff(target,heading))>0.5f;}
    @Override void frame(float dt){
      float d=diff(target,heading);float k=1-(float)Math.exp(-dt/0.10f);heading=((heading+d*k)%360+360)%360;
      face.heading=heading;face.tick(fast());
    }
    @Override void settle(){listen(false);}
    float diff(float a,float b){float d=(a-b)%360;if(d>180)d-=360;if(d<-180)d+=360;return d;}

    /** A compass rose that turns with the phone; the sun sits on its ring, today's path arcs across, sunset is marked. */
    final class CompassFace extends Drawn {
      float heading,sunAz,sunEl,setAz,riseAz;long sunset,sunrise;boolean up;
      final Paint ring=stroke(1.2f,0x40FFFFFF),tick=stroke(1.2f,0x66FFFFFF),major=stroke(1.8f,0xCCFFFFFF),north=fill(0xFFFF453A),sunP=fill(0xFFFFD35C),glowP=new Paint(Paint.ANTI_ALIAS_FLAG),setP=fill(0xFFFF8A5C),riseP=fill(0xFF8FB4FF),pathP=stroke(2f,0x55FFC27A),aim=stroke(1.5f,0xB3FFFFFF);
      final Paint big=ink(26,700,0xFFFFFFFF),label=ink(12.5f,600,0xB3FFFFFF),card=ink(10,700,0x99FFFFFF),title=ink(13,640,0xFFFFFFFF);
      final Path tri=new Path();final RectF oval=new RectF();
      CompassFace(){super(h);card.setTextAlign(Paint.Align.CENTER);glowP.setShader(new RadialGradient(0,0,dpf(22),new int[]{0xAAFFC93C,0x00FFC93C},null,Shader.TileMode.CLAMP));}
      void recompute(long now){
        sunAz=(float)SunLight.azimuth(now,lat,lon);sunEl=(float)SunLight.elevation(now,lat,lon);up=sunEl>-0.833f;
        SunLight.Day d=SunLight.day(now,TimeZone.getDefault());sunset=d.sunset;sunrise=now<d.sunrise?d.sunrise:SunLight.day(now+86_400_000L,TimeZone.getDefault()).sunrise;
        setAz=(float)SunLight.azimuth(d.sunset>0?d.sunset:now,lat,lon);riseAz=(float)SunLight.azimuth(sunrise,lat,lon);
      }
      String description(){return "Sun compass. The sun is "+(up?Math.round(sunEl)+" degrees high":"below the horizon")+", bearing "+Math.round(sunAz)+" degrees "+point(sunAz)+". Sunset bearing "+Math.round(setAz)+" degrees.";}
      String point(float a){String[] p={"N","NE","E","SE","S","SW","W","NW"};return p[Math.round(((a%360)+360)%360/45f)%8];}
      @Override protected void onDraw(Canvas c){
        float w=getWidth(),hh=getHeight(),pad=dpf(16);float r=hh/2f-dpf(16),cx=w-pad-r-dpf(6),cy=hh/2f;
        // Readout on the left.
        c.drawText("Sun",pad,pad+dpf(12),title);
        String head=up?Math.round(sunAz)+"° "+point(sunAz):"Below horizon";
        c.drawText(head,pad,pad+dpf(44),big);
        c.drawText(up?Math.round(sunEl)+"° above the horizon":"Rises "+Today.clockShort(sunrise)+" at "+Math.round(riseAz)+"°",pad,pad+dpf(64),label);
        if(sunset>System.currentTimeMillis())c.drawText("Sets "+Today.clockShort(sunset)+" at "+Math.round(setAz)+"° "+point(setAz),pad,hh-pad,label);
        else c.drawText("Facing "+Math.round(heading)+"° "+point(heading),pad,hh-pad,label);
        // The rose turns so the top is where the phone points.
        c.save();c.translate(cx,cy);
        c.drawCircle(0,0,r,ring);
        c.rotate(-heading);
        for(int i=0;i<72;i++){float a=i*5;c.save();c.rotate(a);boolean M=i%18==0;c.drawLine(0,-r,0,-r+(M?dpf(8):i%6==0?dpf(5):dpf(3)),M?major:tick);c.restore();}
        String[] names={"N","E","S","W"};for(int i=0;i<4;i++){c.save();c.rotate(i*90);c.translate(0,-r+dpf(19));c.rotate(-(i*90)+heading);c.drawText(names[i],0,dpf(4),card);c.restore();}
        c.save();tri.reset();tri.moveTo(0,-r-dpf(2));tri.lineTo(-dpf(4),-r+dpf(6));tri.lineTo(dpf(4),-r+dpf(6));tri.close();c.drawPath(tri,north);c.restore();
        // Today's sunrise and sunset bearings, and the sun now.
        float ir=r-dpf(22);
        oval.set(-ir,-ir,ir,ir);float span=((setAz-riseAz)%360+360)%360;c.drawArc(oval,riseAz-90,span,false,pathP);
        dot(c,riseAz,ir,dpf(3),riseP);dot(c,setAz,ir,dpf(3.5f),setP);
        if(up){float sr=ir*(1-Math.max(0,Math.min(1,sunEl/90f)));
          c.save();c.rotate(sunAz);c.translate(0,-sr);float b=motion?(float)(0.9+0.1*Math.sin(tt*2*Math.PI/4)):1f;c.scale(b,b);c.drawCircle(0,0,dpf(22),glowP);c.drawCircle(0,0,dpf(5),sunP);c.restore();}
        c.restore();
        // Where the phone points: a fixed hairline at the top.
        c.drawLine(cx,cy-r-dpf(5),cx,cy-r+dpf(10),aim);
      }
      void dot(Canvas c,float az,float rr,float size,Paint p){c.save();c.rotate(az);c.drawCircle(0,-rr,size,p);c.restore();}
    }
  }

  // ==========================================================================================
  // 4. Assistants
  // ==========================================================================================

  final class Assistants extends Live {
    final Agent codex,claude;
    Assistants(){
      Card c=new Card(MEDIUM);card=c;
      LinearLayout col=Today.column(h);col.setPadding(dp(8),dp(8),dp(8),dp(8));
      codex=new Agent("codex",0xFF82ADFB);claude=new Agent("claude",0xFFD97757);
      col.addView(codex,new LinearLayout.LayoutParams(-1,0,1));
      View hair=new View(h);hair.setBackgroundColor(0x14FFFFFF);LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(-1,Math.max(1,dp(0.5f)));hp.leftMargin=dp(58);hp.rightMargin=dp(10);col.addView(hair,hp);
      col.addView(claude,new LinearLayout.LayoutParams(-1,0,1));
      c.addView(col,new FrameLayout.LayoutParams(-1,-1));
    }
    @Override void update(long now){h.workspace().refresh();codex.bind(now);claude.bind(now);card.setContentDescription("Assistants. "+codex.getContentDescription()+" "+claude.getContentDescription());}
    @Override boolean animating(){return codex.glowing()||claude.glowing();}
    @Override boolean fast(){return false;}
    @Override void frame(float dt){codex.step(dt);claude.step(dt);}
  }

  final class Agent extends FrameLayout {
    final String name,provider;final Fresh fx;final ImageView icon;final TextView age,line;long when;boolean saved;
    Agent(String provider,int brand){
      super(h);this.name=AgentWorkspace.name(provider);this.provider=provider;
      fx=new Fresh(brand);addView(fx,new FrameLayout.LayoutParams(-1,-1));
      LinearLayout r=Today.row(h);r.setPadding(dp(8),dp(4),dp(6),dp(4));
      icon=new ImageView(h);if(provider.equals("claude"))icon.setImageBitmap(h.icon(CLAUDE,dp(36)));else icon.setImageDrawable(Glyphs.make(h,"mac",brand));r.addView(icon,new LinearLayout.LayoutParams(dp(36),dp(36)));
      LinearLayout w=Today.column(h);w.setPadding(dp(11),0,dp(8),0);
      LinearLayout top=Today.row(h);
      top.addView(Glint.text(h,name,14.5f,650,Glint.INK));
      age=Glint.numerals(Glint.text(h,"",12,500,Glint.INK3));age.setPadding(dp(6),0,0,0);top.addView(age);
      w.addView(top);
      line=Glint.text(h,"",13,440,Glint.INK2);line.setMaxLines(2);line.setEllipsize(TextUtils.TruncateAt.END);line.setLineSpacing(0,1.04f);line.setPadding(0,dp(2),0,0);w.addView(line);
      r.addView(w,new LinearLayout.LayoutParams(0,-2,1));
      TextView ask=Today.chip(h,"Draft",()->open(true));ask.setContentDescription("Draft in "+name);
      r.addView(ask,new LinearLayout.LayoutParams(-2,dp(30)));
      addView(r,new FrameLayout.LayoutParams(-1,-1));
      setOnClickListener(v->open(false));StudioMotion.press(this,0.97f);
    }
    void open(boolean compose){h.workspace().latest(provider);h.show(new AgentPanel(h,compose));}
    void bind(long now){
      AgentWorkspace.Item item=h.workspace().attention(provider);
      when=item.updated;saved=item.saved;
      String text=item.phase.equals("empty")?item.body:item.title;
      Today.tick(line,text);
      String a=saved?"· Saved":when>0?"· "+Today.ago(when):"";if(!TextUtils.equals(age.getText(),a))age.setText(a);
      boolean fresh=!saved&&when>0&&when<=now&&now-when<120_000L;
      fx.target=fresh?1:0;if(!motion){fx.level=fx.target;fx.invalidate();}
      setContentDescription(name+(when>0?", "+agoWords(when):"")+(fresh?", new":"")+". "+text);
    }
    boolean glowing(){return motion&&(!saved&&when>0&&System.currentTimeMillis()-when<120_000L||fx.level>0.001f);}
    void step(float dt){
      long age=System.currentTimeMillis()-when;
      fx.target=!saved&&when>0&&age>=0&&age<120_000L?Math.min(1f,(120_000L-age)/20_000f):0;   // glow fades over the last 20 s of "fresh"
      fx.level+=(fx.target-fx.level)*Math.min(1f,dt*5);if(Math.abs(fx.level-fx.target)<0.002f)fx.level=fx.target;
      fx.tick(false);
    }
  }

  /** Fresh-reply glow: the brand colour breathing under the row, with a soft band of light sweeping across. */
  final class Fresh extends Drawn {
    final int brand;float level,target;final Paint tint=fill(0),sweepP=fill(0xFFFFFFFF);final RectF r=new RectF();final Matrix m=new Matrix();Shader sweep;float bw;
    Fresh(int brand){super(h);this.brand=brand;}
    @Override protected void onSizeChanged(int w,int hh,int ow,int oh){
      r.set(0,0,w,hh);bw=Math.max(dpf(80),w*0.4f);
      sweep=new LinearGradient(0,0,bw,0,new int[]{0x00FFFFFF,0x24FFFFFF,0x00FFFFFF},null,Shader.TileMode.CLAMP);sweepP.setShader(sweep);
    }
    @Override protected void onDraw(Canvas c){
      if(level<=0.001f||sweep==null)return;
      float rad=dpf(18),breathe=motion?(float)(0.5+0.5*Math.sin(tt*2*Math.PI/2.6)):0.5f;
      tint.setColor(brand);tint.setAlpha((int)(level*(28+24*breathe)));c.drawRoundRect(r,rad,rad,tint);
      if(motion){
        double period=2.4;float ph=(float)((tt%period)/period),x=-bw+(r.width()+bw)*ph;
        m.setTranslate(x,0);sweep.setLocalMatrix(m);sweepP.setAlpha((int)(255*level));c.drawRoundRect(r,rad,rad,sweepP);
      }
    }
  }

  // ==========================================================================================
  // 8. Battery
  // ==========================================================================================

  final class Battery extends Live {
    final Ring ring;final TextView caption;boolean charging;long readAt;
    Battery(){
      Card c=new Card(SMALL);card=c;
      LinearLayout col=Today.column(h);col.setGravity(Gravity.CENTER_HORIZONTAL);col.setPadding(dp(14),dp(16),dp(14),dp(12));
      ring=new Ring();col.addView(ring,new LinearLayout.LayoutParams(-1,0,1));
      caption=Glint.text(h,"",13,600,Glint.INK2);caption.setGravity(Gravity.CENTER);caption.setPadding(0,dp(8),0,0);col.addView(caption,new LinearLayout.LayoutParams(-1,-2));
      c.addView(col,new FrameLayout.LayoutParams(-1,-1));
      c.setOnClickListener(v->{try{h.startActivity(new Intent(Intent.ACTION_POWER_USAGE_SUMMARY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));}catch(Exception ignored){}});StudioMotion.press(c,0.96f);
    }
    @Override void update(long now){
      if(now-readAt<3000)return;   // the sticky battery state is a binder call; LiveHub can fire in bursts
      readAt=now;
      Intent b=null;try{b=h.registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));}catch(Exception ignored){}
      if(b==null)return;
      int lv=b.getIntExtra(BatteryManager.EXTRA_LEVEL,-1),sc=b.getIntExtra(BatteryManager.EXTRA_SCALE,100),st=b.getIntExtra(BatteryManager.EXTRA_STATUS,-1);
      boolean ch=b.getIntExtra(BatteryManager.EXTRA_PLUGGED,0)!=0||st==BatteryManager.BATTERY_STATUS_CHARGING;
      int pct=lv<0?0:Math.round(lv*100f/Math.max(1,sc));
      charging=ch;ring.charging=ch;ring.low=pct<=20&&!ch;
      go(ring.lv,pct/100f);ring.invalidate();
      Today.tick(caption,ch?(pct>=100?"Charged":"Charging"):pct<=20?"Low battery":"Phone");
      card.setContentDescription("Battery. "+pct+" percent"+(ch?(pct>=100?", charged":", charging"):""));
    }
    @Override boolean animating(){return ring.lv.moving()||motion&&charging;}
    @Override boolean fast(){return ring.lv.moving();}
    @Override void frame(float dt){ring.lv.step(dt);ring.tick(fast());}
    @Override void entrance(){if(motion)ring.lv.from(0,0.08f);}
  }

  /** Battery ring; while charging a highlight flows around the filled part and a bolt sits over the number. */
  final class Ring extends Drawn {
    final Paint track=stroke(9,0x24FFFFFF),arcP=stroke(9,Glint.INK),flow=stroke(9,0xFFFFFFFF),num=ink(24,700,Glint.INK),pctP=ink(13,650,Glint.INK2),boltP=fill(Glint.LIVE);
    final RectF oval=new RectF();final Path bolt=new Path();final char[] digits=new char[3];
    final Val lv=new Val(0,new float[]{0.9f,0.88f},0.0005f);boolean charging,low;float cx,cy,rad;
    Ring(){super(h);}
    @Override protected void onSizeChanged(int w,int hh,int ow,int oh){
      float sw=dpf(9);rad=Math.min(w,hh)/2f-sw/2-dpf(1);cx=w/2f;cy=hh/2f;oval.set(cx-rad,cy-rad,cx+rad,cy+rad);
      flow.setShader(new SweepGradient(cx,cy,new int[]{0x00FFFFFF,0x00FFFFFF,0xB3FFFFFF,0x00FFFFFF},new float[]{0,0.7f,0.86f,1f}));
      float u=dpf(13)/24f,ox=cx-12*u,oy=cy-dpf(20)-12*u;
      bolt.reset();bolt.moveTo(ox+13.5f*u,oy+3*u);bolt.lineTo(ox+5.5f*u,oy+13.5f*u);bolt.lineTo(ox+11.5f*u,oy+13.5f*u);bolt.lineTo(ox+10.5f*u,oy+21*u);bolt.lineTo(ox+18.5f*u,oy+10.5f*u);bolt.lineTo(ox+12.5f*u,oy+10.5f*u);bolt.close();
    }
    @Override protected void onDraw(Canvas c){
      c.drawCircle(cx,cy,rad,track);
      float v=lv.v<0?0:lv.v>1?1:lv.v,sweep=360*v;
      arcP.setColor(charging?Glint.LIVE:low?Glint.ALERT:Glint.INK);
      if(sweep>0.5f)c.drawArc(oval,-90,sweep,false,arcP);
      if(charging&&motion&&sweep>4){float rot=(float)((tt*110)%360);c.save();c.rotate(rot,cx,cy);c.drawArc(oval,-90-rot,sweep,false,flow);c.restore();}
      int pct=Math.round(v*100),n=0;
      if(pct>=100){digits[n++]='1';digits[n++]='0';digits[n++]='0';}else{if(pct>=10)digits[n++]=(char)('0'+pct/10);digits[n++]=(char)('0'+pct%10);}
      float dw=num.measureText(digits,0,n),pw=pctP.measureText("%"),x=cx-(dw+pw)/2,base=cy+num.getTextSize()*0.36f+(charging?dpf(5):0);
      c.drawText(digits,0,n,x,base,num);c.drawText("%",x+dw,base,pctP);
      if(charging)c.drawPath(bolt,boltP);
    }
  }

  // ==========================================================================================
  // 9. Up Next
  // ==========================================================================================

  final class UpNext extends Live {
    final Countdown ring;final TextView label,title,when,place;CalendarFeed.Event ev;boolean soon;
    UpNext(){
      Card c=new Card(SMALL);card=c;
      LinearLayout col=Today.column(h);col.setPadding(dp(16),dp(14),dp(16),dp(14));
      LinearLayout top=Today.row(h);top.setGravity(Gravity.TOP);
      ring=new Countdown();top.addView(ring,new LinearLayout.LayoutParams(dp(46),dp(46)));
      top.addView(new View(h),new LinearLayout.LayoutParams(0,1,1));
      label=Glint.caps(h,"Up next",Glint.INK3);top.addView(label);
      col.addView(top);
      col.addView(new View(h),new LinearLayout.LayoutParams(1,0,1));
      title=Glint.text(h,"",15.5f,650,Glint.INK);title.setMaxLines(2);title.setEllipsize(TextUtils.TruncateAt.END);col.addView(title);
      when=Glint.numerals(Glint.text(h,"",12.5f,520,Glint.INK2));when.setMaxLines(1);when.setEllipsize(TextUtils.TruncateAt.END);when.setPadding(0,dp(3),0,0);col.addView(when);
      place=Glint.text(h,"",12,480,Glint.INK3);place.setMaxLines(1);place.setEllipsize(TextUtils.TruncateAt.END);place.setPadding(0,dp(1),0,0);col.addView(place);
      c.addView(col,new FrameLayout.LayoutParams(-1,-1));
      c.setOnClickListener(v->{if(ev!=null)h.openEvent(ev,v);else openCalendar();});StudioMotion.press(c,0.96f);
    }
    void openCalendar(){
      h.launch("@calendar",null);
    }
    @Override void update(long now){
      CalendarFeed.Event next=null,later=null;
      List<CalendarFeed.Event> list=h.events;
      if(list!=null)for(CalendarFeed.Event e:list){
        if(e.allDay||e.end<=now)continue;
        if(e.now(now)||CalendarFeed.sameDay(e.begin,now)){next=e;break;}
        if(later==null){later=e;break;}
      }
      ev=next;
      if(next==null){
        soon=false;ring.center="";ring.color=Glint.INK3;go(ring.p,0);ring.invalidate();
        label.setText("UP NEXT");label.setTextColor(Glint.INK3);
        Today.tick(title,"No more events today");
        Today.tick(when,later==null?"Your calendar is clear":Today.dayName(later.begin,now)+" · "+Today.clock(later.begin));
        Today.tick(place,later==null?"":Today.clean(later.title));
        card.setContentDescription("Up Next. No more events today."+(later==null?"":" Next: "+later.title+", "+Today.dayName(later.begin,now)+" "+Today.clock(later.begin).replace(' ',' ')));
        return;
      }
      boolean live=next.now(now);float p;String center;
      if(live){p=(now-next.begin)/(float)Math.max(1,next.end-next.begin);center="now";}
      else{long mins=(next.begin-now+59_999L)/60_000L;p=1-Math.min(60,mins)/60f;center=mins<60?mins+"m":Today.clockShort(next.begin);}
      soon=!live&&next.begin-now<15*60_000L;
      ring.color=live?Glint.LIVE:next.color;ring.center=center;go(ring.p,p<0?0:p>1?1:p);ring.invalidate();
      label.setText(live?"NOW":"UP NEXT");label.setTextColor(live?Glint.LIVE:Glint.INK3);
      Today.tick(title,Today.clean(next.title));Today.tick(when,Today.when(next,now));
      String loc=next.location==null?"":next.location.split(",")[0].trim();Today.tick(place,loc);
      card.setContentDescription((live?"Now: ":"Up Next: ")+next.title+", "+Today.when(next,now).replace(' ',' ')+(loc.isEmpty()?"":", "+loc)+".");
    }
    @Override boolean animating(){return ring.p.moving()||motion&&soon;}
    @Override boolean fast(){return ring.p.moving();}
    @Override void frame(float dt){ring.p.step(dt);ring.pulse=soon;ring.tick(fast());}
    @Override void entrance(){if(motion&&ev!=null)ring.p.from(0,0.12f);}
  }

  /** Fills over the last hour before an event; during it, shows how much has passed. Its head glows when it's close. */
  final class Countdown extends Drawn {
    final Paint track=stroke(4.5f,0x24FFFFFF),arcP=stroke(4.5f,Glint.INK),txt=ink(12,680,Glint.INK),head=fill(Glint.INK),cal=stroke(1.6f,Glint.INK3);
    final RectF oval=new RectF();final Val p=new Val(0,new float[]{0.8f,0.9f},0.0005f);int color=Glint.INK;String center="";boolean pulse;float cx,cy,rad;
    Countdown(){super(h);}
    @Override protected void onSizeChanged(int w,int hh,int ow,int oh){rad=Math.min(w,hh)/2f-dpf(3);cx=w/2f;cy=hh/2f;oval.set(cx-rad,cy-rad,cx+rad,cy+rad);}
    @Override protected void onDraw(Canvas c){
      c.drawCircle(cx,cy,rad,track);
      float v=p.v<0?0:p.v>1?1:p.v;arcP.setColor(color);
      if(v>0.002f){
        c.drawArc(oval,-90,360*v,false,arcP);
        if(pulse){double a=Math.toRadians(-90+360*v);float hx=cx+rad*(float)Math.cos(a),hy=cy+rad*(float)Math.sin(a),s=motion?(float)(0.5+0.5*Math.sin(tt*2*Math.PI/1.6)):0.5f;
          head.setColor(color);head.setAlpha((int)(110*s));c.drawCircle(hx,hy,dpf(3.5f)+dpf(3)*s,head);}
      }
      if(center.isEmpty()){
        float s=dpf(8);c.drawRoundRect(cx-s,cy-s+dpf(1),cx+s,cy+s,dpf(3),dpf(3),cal);c.drawLine(cx-s,cy-dpf(3),cx+s,cy-dpf(3),cal);
      }else{float tw=txt.measureText(center);c.drawText(center,cx-tw/2,cy+txt.getTextSize()*0.36f,txt);}
    }
  }

  // ==========================================================================================
  // 6. Now Playing
  // ==========================================================================================

  final class NowPlaying extends Live {
    final FrameLayout wrap;final Card c;final MusicGlass backdrop;final ImageView art,play;final TextView app,title,artist;final Progress bar;
    LiveHub.Media m;Bitmap shownArt;String shownPkg="";boolean playing,shown;long pos,posAt,duration;float speed=1;
    NowPlaying(){
      wrap=new FrameLayout(h);
      c=new Card(MEDIUM);card=c;c.setClipToOutline(true);
      backdrop=new MusicGlass(h,true);
      c.addView(backdrop,new FrameLayout.LayoutParams(-1,-1));
      LinearLayout col=Today.column(h);col.setPadding(dp(16),dp(14),dp(16),dp(12));
      LinearLayout top=Today.row(h);
      art=new ImageView(h);art.setScaleType(ImageView.ScaleType.CENTER_CROP);art.setClipToOutline(true);
      art.setOutlineProvider(new ViewOutlineProvider(){public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),dpf(12));}});
      top.addView(art,new LinearLayout.LayoutParams(dp(64),dp(64)));
      LinearLayout words=Today.column(h);words.setPadding(dp(14),0,dp(8),0);
      app=Glint.caps(h,"",Glint.INK3);app.setMaxLines(1);words.addView(app);
      title=Glint.text(h,"",16,650,Glint.INK);title.setMaxLines(1);title.setEllipsize(TextUtils.TruncateAt.END);title.setPadding(0,dp(3),0,0);words.addView(title);
      artist=Glint.text(h,"",13.5f,450,Glint.INK2);artist.setMaxLines(1);artist.setEllipsize(TextUtils.TruncateAt.END);words.addView(artist);
      top.addView(words,new LinearLayout.LayoutParams(0,-2,1));
      top.addView(backdrop.button,new LinearLayout.LayoutParams(dp(42),dp(44)));
      col.addView(top);
      col.addView(new View(h),new LinearLayout.LayoutParams(1,0,1));
      LinearLayout bottom=Today.row(h);
      backdrop.header=top;backdrop.footer=bottom;
      bar=new Progress(this);bottom.addView(bar,new LinearLayout.LayoutParams(0,dp(20),1));
      play=new ImageView(h);int pp=dp(12);play.setPadding(pp,pp,pp,pp);play.setBackground(Glint.glass(h,21,0x29FFFFFF));
      LinearLayout.LayoutParams plp=new LinearLayout.LayoutParams(dp(42),dp(42));plp.leftMargin=dp(14);bottom.addView(play,plp);
      play.setOnClickListener(this::toggle);StudioMotion.press(play,0.86f);
      col.addView(bottom);
      c.addView(col,new FrameLayout.LayoutParams(-1,-1));
      wrap.addView(c,new FrameLayout.LayoutParams(-1,-2));
      wrap.setVisibility(GONE);
      c.setOnClickListener(v->{if(m!=null)h.launch(m.pkg,art);});StudioMotion.press(c,0.96f);
    }
    long position(){long p=pos;if(playing&&posAt>0)p+=(long)((SystemClock.elapsedRealtime()-posAt)*speed);return Math.max(0,duration>0?Math.min(duration,p):p);}
    void toggle(View v){
      Haptics.tick(v);
      if(m==null)return;
      // Our own optimistic state decides, so two quick taps never send the same command twice.
      if(playing)h.hub.pause();else h.hub.play();
      if(playing){pos=position();posAt=0;}else posAt=SystemClock.elapsedRealtime();   // the bar keeps its place across the tap
      playing=!playing;glyph();bar.invalidate();kick();
    }
    void glyph(){play.setImageDrawable(Glyphs.make(h,playing?"pause":"play",Glint.INK));play.setContentDescription(playing?"Pause":"Play");}
    @Override void update(long now){
      LiveHub.Media nm=h.hub.media();
      backdrop.bind(nm);bar.fillP.setColor(backdrop.elapsed);
      if(nm==null){
        m=null;shownArt=null;shownPkg="";art.setImageDrawable(null);
        title.setText("");artist.setText("");app.setText("");card.setContentDescription(null);
        if(shown)hideCard();return;
      }
      boolean appear=!shown;m=nm;
      if(appear)showCard();
      Today.tick(title,nm.title);Today.tick(artist,nm.artist.isEmpty()?nm.app:nm.artist);app.setText(nm.app.toUpperCase(Locale.US));
      if(nm.art!=shownArt||!nm.pkg.equals(shownPkg)){
        shownArt=nm.art;shownPkg=nm.pkg;
        if(nm.art!=null){art.setImageBitmap(nm.art);}else{art.setImageBitmap(h.icon(nm.pkg,dp(64)));}
      }
      boolean was=playing;playing=nm.playing;duration=nm.duration;
      // LiveHub keeps position current in place; no binder call per update.
      pos=nm.position;posAt=nm.state==PlaybackState.STATE_PLAYING?nm.positionUpdateTime:0;speed=nm.speed<=0?1:nm.speed;
      if(was!=playing||appear)glyph();
      bar.invalidate();
      card.setContentDescription("Now Playing. "+nm.title+(nm.artist.isEmpty()?"":" by "+nm.artist)+(playing?", playing":", paused")+", in "+nm.app+".");
    }
    void showCard(){
      shown=true;wrap.setVisibility(VISIBLE);
      if(motion&&visibleNow()){Spring.on(c,Spring.ALPHA).snapQuiet(0);Spring.on(c,Spring.SCALE).snapQuiet(0.94f);Spring.on(c,Spring.ALPHA).tune(Spring.STANDARD).to(1);Spring.on(c,Spring.SCALE).tune(Spring.EXPRESSIVE).to(1);}
      else{Spring.on(c,Spring.ALPHA).snap(1);Spring.on(c,Spring.SCALE).snap(1);}
    }
    void hideCard(){
      shown=false;
      if(motion&&visibleNow()){Spring.on(c,Spring.SCALE).tune(Spring.SNAPPY).to(0.96f);Spring.on(c,Spring.ALPHA).tune(Spring.SNAPPY).to(0,()->{if(!shown){wrap.setVisibility(GONE);Spring.on(c,Spring.SCALE).snap(1);Spring.on(c,Spring.ALPHA).snap(1);}});}
      else wrap.setVisibility(GONE);
    }
    @Override boolean animating(){return shown&&motion&&playing&&duration>0;}
    @Override void frame(float dt){bar.tick(false);}
  }

  final class Progress extends Drawn {
    final NowPlaying np;final Paint track=fill(0x33FFFFFF),fillP=fill(0xE6FFFFFF);final RectF r=new RectF();
    Progress(NowPlaying np){super(h);this.np=np;}
    @Override protected void onDraw(Canvas c){
      if(np.duration<=0)return;
      float w=getWidth(),cy=getHeight()/2f,th=dpf(4),f=Math.min(1f,np.position()/(float)np.duration);
      r.set(0,cy-th/2,w,cy+th/2);c.drawRoundRect(r,th/2,th/2,track);
      float right=w*f;if(right>th){r.right=right;c.drawRoundRect(r,th/2,th/2,fillP);}
    }
  }

  // ==========================================================================================
  // 5. Screen Time
  // ==========================================================================================

  final class ScreenTime extends Live {
    final TextView total;final Bars bars;final LinearLayout off;UsageInsights.Day data;long computed;boolean loading;
    ScreenTime(){
      Card c=new Card(MEDIUM);card=c;
      LinearLayout col=Today.column(h);col.setPadding(dp(16),dp(14),dp(16),dp(14));
      LinearLayout top=Today.row(h);
      top.addView(Glint.text(h,"Screen Time",13,640,Glint.INK2),new LinearLayout.LayoutParams(0,-2,1));
      total=Glint.numerals(Glint.text(h,"",20,700,Glint.INK));top.addView(total);
      col.addView(top);
      FrameLayout body=new FrameLayout(h);
      bars=new Bars();body.addView(bars,new FrameLayout.LayoutParams(-1,-1));
      off=Today.column(h);off.setGravity(Gravity.CENTER_VERTICAL);
      TextView t=Glint.text(h,"See where today goes, app by app. Allow usage access for Glint — it stays on this phone.",13,440,Glint.INK2);t.setMaxLines(3);off.addView(t);
      LinearLayout r=Today.row(h);r.setPadding(0,dp(10),0,0);r.addView(Today.pill(h,"Allow access",null,this::openAccess));off.addView(r);
      off.setVisibility(INVISIBLE);
      body.addView(off,new FrameLayout.LayoutParams(-1,-1));
      LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-1,0,1);bp.topMargin=dp(8);col.addView(body,bp);
      c.addView(col,new FrameLayout.LayoutParams(-1,-1));
      c.setOnClickListener(this::open);StudioMotion.press(c,0.96f);
    }
    void openAccess(){try{h.startActivity(UsageInsights.settings(h));}catch(Exception ignored){}}
    void open(View v){
      if(data==null||!data.granted){openAccess();return;}
      for(String p:new String[]{"com.samsung.android.forest","com.google.android.apps.wellbeing"})
        if(UsageInsights.launchable(h.getPackageManager(),p)){h.launch(p,v);return;}
      try{h.startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));}catch(Exception ignored){}
    }
    @Override void update(long now){
      boolean stale=data==null||(data.granted?now-computed>2*60_000L:now-computed>5_000L);
      if(loading||!stale)return;
      loading=true;final int px=dp(22);
      h.bg(()->{
        UsageInsights.Day d;try{d=UsageInsights.today(h);}catch(Exception e){d=new UsageInsights.Day();}
        final UsageInsights.Day got=d;final Bitmap[] icons=new Bitmap[got.n];
        for(int i=0;i<got.n;i++)try{icons[i]=h.icon(got.pkgs[i],px);}catch(Exception ignored){}
        h.handler.post(()->{loading=false;computed=System.currentTimeMillis();apply(got,icons);});
      });
    }
    void apply(UsageInsights.Day d,Bitmap[] icons){
      boolean first=data==null||!data.granted;data=d;
      if(!d.granted){off.setVisibility(VISIBLE);bars.setVisibility(INVISIBLE);total.setText("");card.setContentDescription("Screen Time. Usage access is off. Double tap to allow it.");return;}
      off.setVisibility(INVISIBLE);bars.setVisibility(VISIBLE);
      Today.tick(total,dur(d.total));
      bars.set(d,icons,first&&motion&&visibleNow());kick();
      StringBuilder s=new StringBuilder("Screen Time today, ").append(durWords(d.total)).append('.');
      for(int i=0;i<d.n;i++)s.append(' ').append(appName(d.pkgs[i])).append(", ").append(durWords(d.ms[i])).append('.');
      card.setContentDescription(s);
    }
    @Override boolean animating(){return bars.moving();}
    @Override void frame(float dt){bars.step(dt);bars.tick(true);}
    @Override void entrance(){if(motion)bars.grow();}
  }

  /** Top apps as horizontal bars, each growing from its icon with a slight stagger. */
  final class Bars extends Drawn {
    int n;final Bitmap[] icons=new Bitmap[4];final String[] times=new String[4];final Val[] v=new Val[4];
    final Paint track=fill(0x1AFFFFFF),bar=fill(0xFFFFFFFF),txt=ink(12,600,Glint.INK2),empty=ink(13,480,Glint.INK3),bmp=new Paint(Paint.FILTER_BITMAP_FLAG|Paint.ANTI_ALIAS_FLAG);final RectF r=new RectF();
    final int[] colors={0xFF6EB6FF,0xFF5AD8C8,0xFFFFB35C,0xFFB9A4FF};
    Bars(){super(h);for(int i=0;i<4;i++)v[i]=new Val(0,new float[]{0.7f,0.82f},0.0005f);}
    void set(UsageInsights.Day d,Bitmap[] bm,boolean grow){
      n=d.n;
      for(int i=0;i<4;i++){
        if(i>=n){icons[i]=null;times[i]=null;v[i].snap(0);continue;}
        icons[i]=bm[i];times[i]=dur(d.ms[i]);
        float f=d.ms[0]<=0?0:d.ms[i]/(float)d.ms[0];
        if(grow)v[i].from(0,0.05f*i);
        go(v[i],f);
      }
      invalidate();
    }
    void grow(){for(int i=0;i<n;i++)v[i].from(0,0.06f+0.06f*i);}
    boolean moving(){for(int i=0;i<4;i++)if(v[i].moving())return true;return false;}
    void step(float dt){for(int i=0;i<4;i++)v[i].step(dt);}
    @Override protected void onDraw(Canvas c){
      float w=getWidth(),hh=getHeight();
      if(n==0){c.drawText("No screen time yet today",0,hh/2+empty.getTextSize()*0.36f,empty);return;}
      float rowH=hh/4f,ic=dpf(22),tw=dpf(50),x1=ic+dpf(10),x2=w-tw-dpf(6),bh=dpf(8);
      for(int i=0;i<n;i++){
        float cy=rowH*i+rowH/2;
        if(icons[i]!=null){r.set(0,cy-ic/2,ic,cy+ic/2);c.drawBitmap(icons[i],null,r,bmp);}
        r.set(x1,cy-bh/2,x2,cy+bh/2);c.drawRoundRect(r,bh/2,bh/2,track);
        float f=v[i].v<0?0:v[i].v;
        if(f>0.001f){r.right=x1+Math.max(bh,(x2-x1)*Math.min(1.04f,f));bar.setColor(colors[i]);c.drawRoundRect(r,bh/2,bh/2,bar);}
        if(times[i]!=null)c.drawText(times[i],w-txt.measureText(times[i]),cy+txt.getTextSize()*0.36f,txt);
      }
    }
  }
}
