package dev.glint.launcher;

import android.content.Context;
import android.content.Intent;
import android.graphics.*;
import android.text.format.DateFormat;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.util.ArrayList;
import java.util.Locale;

/**
 * Timers tab: hours/minutes/seconds wheels, Start, presets and recents; while running, a big ring counts down with the
 * end time beneath, Pause/Resume and Cancel. The end is scheduled with AlarmManager so it rings with Clock closed.
 */
final class ClockTimers extends ClockNav.Page implements ClockActivity.Tab,Choreographer.FrameCallback {
  final ClockActivity a;ClockStore.Timer t;final LinearLayout idle,running;final ClockWheel hw,mw,sw;final ClockUi.RoundButton cancel,start,cancel2,pause;
  final Ring ring;final LinearLayout recents;TextView soundValue,soundValue2;EditText label,label2;boolean visible,ticking;long lastShown=-1;boolean ringLaunched;

  ClockTimers(ClockActivity a){
    super(a,a.p,"Timers",true,a.p.bg);this.a=a;t=ClockStore.timer(a);
    // ---- idle: wheels, buttons, options, presets, recents
    idle=new LinearLayout(a);idle.setOrientation(LinearLayout.VERTICAL);
    ClockWheel.Group g=new ClockWheel.Group(a,p);
    hw=new ClockWheel(a,p,24,false,i->String.valueOf(i)).unit("hours",0);hw.name="Hours";
    mw=new ClockWheel(a,p,60,true,i->String.valueOf(i)).unit("min",0);mw.name="Minutes";
    sw=new ClockWheel(a,p,60,true,i->String.valueOf(i)).unit("sec",0);sw.name="Seconds";
    for(ClockWheel w:new ClockWheel[]{hw,mw,sw}){w.listener=(x,i)->readWheels();g.addView(w,new LinearLayout.LayoutParams(0,-1,1));}
    setWheels(t.duration);
    idle.addView(g,new LinearLayout.LayoutParams(-1,Math.round(216*d)));
    cancel=new ClockUi.RoundButton(a,p,"Cancel");cancel.setEnabled(false);
    start=new ClockUi.RoundButton(a,p,"Start");start.style("Start",p.green,ClockUi.alpha(p.green,0.25f));start.setOnClickListener(v->{readWheels();begin(t.duration);});
    idle.addView(buttons(cancel,start));
    idle.addView(options(true));
    idle.addView(ClockUi.header(a,p,"Presets"));
    HorizontalScrollView hs=new BounceHorizontal(a);hs.setOverScrollMode(OVER_SCROLL_NEVER);hs.setHorizontalScrollBarEnabled(false);
    LinearLayout chips=new LinearLayout(a);chips.setPadding(Math.round(16*d),0,Math.round(8*d),0);
    long[] presets={60_000L,3*60_000L,5*60_000L,10*60_000L,15*60_000L,30*60_000L,60*60_000L};
    for(long ms:presets){TextView c=ClockUi.text(a,shortName(ms),15,600,p.orange);c.setGravity(Gravity.CENTER);c.setPadding(Math.round(16*d),0,Math.round(16*d),0);c.setBackground(ClockUi.round(ClockUi.alpha(p.orange,0.16f),18*d));c.setContentDescription("Start "+longName(ms)+" timer");
      c.setOnClickListener(v->{setWheels(ms);begin(ms);});StudioMotion.press(c,0.94f);LinearLayout.LayoutParams cl=new LinearLayout.LayoutParams(-2,Math.round(36*d));cl.rightMargin=Math.round(8*d);chips.addView(c,cl);}
    hs.addView(chips);idle.addView(hs,new LinearLayout.LayoutParams(-1,-2));
    recents=new LinearLayout(a);recents.setOrientation(LinearLayout.VERTICAL);idle.addView(recents,new LinearLayout.LayoutParams(-1,-2));
    body.addView(idle,new LinearLayout.LayoutParams(-1,-2));
    // ---- running: ring, buttons, options
    running=new LinearLayout(a);running.setOrientation(LinearLayout.VERTICAL);
    ring=new Ring(a);LinearLayout.LayoutParams rl=new LinearLayout.LayoutParams(-1,Math.round(320*d));rl.topMargin=Math.round(4*d);running.addView(ring,rl);
    cancel2=new ClockUi.RoundButton(a,p,"Cancel");cancel2.setOnClickListener(v->cancelTimer());
    pause=new ClockUi.RoundButton(a,p,"Pause");pause.setOnClickListener(v->{if(t.state==1)pauseTimer();else resumeTimer();});
    running.addView(buttons(cancel2,pause));running.addView(options(false));
    body.addView(running,new LinearLayout.LayoutParams(-1,-2));
    buildRecents();show(false);
  }
  @Override public View view(){return this;}
  @Override public void visible(boolean on){visible=on;if(on){t=ClockStore.timer(a);ringLaunched=false;show(false);buildRecents();}loop();}

  LinearLayout buttons(View l,View r){
    FrameLayout f=new FrameLayout(a);f.setPadding(Math.round(16*d),0,Math.round(16*d),0);
    f.addView(l,new FrameLayout.LayoutParams(-2,-2,Gravity.START));f.addView(r,new FrameLayout.LayoutParams(-2,-2,Gravity.END));
    LinearLayout w=new LinearLayout(a);w.addView(f,new LinearLayout.LayoutParams(-1,-2));w.setPadding(0,Math.round(4*d),0,Math.round(18*d));return w;
  }
  LinearLayout options(boolean first){
    LinearLayout g=ClockUi.group(a,p);g.setBackground(ClockUi.round(p.dark?0xFF1C1C1E:0xFFF2F2F7,12*d));
    LinearLayout labelRow=new LinearLayout(a);labelRow.setGravity(Gravity.CENTER_VERTICAL);labelRow.setPadding(Math.round(16*d),0,Math.round(16*d),0);labelRow.setMinimumHeight(Math.round(48*d));
    labelRow.addView(ClockUi.text(a,"Label",17,430,p.label));
    EditText e=new EditText(a);e.setBackground(null);e.setText(t.label);e.setHint("Timer");e.setHintTextColor(p.label3);e.setTextColor(p.label2);e.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
    e.setSingleLine();e.setImeOptions(EditorInfo.IME_ACTION_DONE);e.setTypeface(Glint.inter(a));e.setTextSize(17);e.setPadding(Math.round(12*d),0,0,0);
    e.setOnEditorActionListener((v,id,ev)->{v.clearFocus();a.getSystemService(android.view.inputmethod.InputMethodManager.class).hideSoftInputFromWindow(v.getWindowToken(),0);return true;});
    e.setOnFocusChangeListener((v,has)->{if(!has){t.label=e.getText().toString().trim();ClockStore.saveTimer(a,t);(first?label2:label).setText(t.label);if(t.state==1)ClockRing.timerLive(a);}});
    labelRow.addView(e,new LinearLayout.LayoutParams(0,Math.round(46*d),1));ClockUi.addRow(a,p,g,labelRow);
    if(first)label=e;else label2=e;
    LinearLayout sound=ClockUi.row(a,p,"When Timer Ends",ClockSounds.name(a,t.sound),true,this::pickSound);ClockUi.addRow(a,p,g,sound);
    if(first)soundValue=ClockUi.rowValue(sound);else soundValue2=ClockUi.rowValue(sound);
    return g;
  }
  void pickSound(){
    ClockNav.Sheet s=new ClockNav.Sheet(a,p,a);final String[] chosen={t.sound};
    ClockSounds page=new ClockSounds(a,s.sheetBg(p),t.sound,(v,n)->chosen[0]=v);page.title("When Timer Ends");
    page.left.addView(ClockUi.barText(a,"Cancel",p.orange,false,s::close));
    page.right.addView(ClockUi.barText(a,"Set",p.orange,true,()->{t.sound=chosen[0];ClockStore.saveTimer(a,t);String n=ClockSounds.name(a,t.sound);soundValue.setText(n);soundValue2.setText(n);s.close();}));
    page.insets(0,a.insetBottom);s.stack.root(page);a.openSheet(s);
  }

  void setWheels(long ms){long s=ms/1000;hw.set((int)Math.min(23,s/3600),false);mw.set((int)(s/60%60),false);sw.set((int)(s%60),false);}
  void readWheels(){long ms=(hw.index()*3600L+mw.index()*60L+sw.index())*1000L;start.setEnabled(ms>0);if(ms>0){t.duration=ms;ClockStore.saveTimer(a,t);}}

  void begin(long ms){
    if(ms<=0)return;Haptics.confirm(this);
    t.duration=ms;t.state=1;t.endAt=System.currentTimeMillis()+ms;if(label!=null)t.label=label.getText().toString().trim();
    ClockStore.saveTimer(a,t);ClockSchedule.scheduleTimer(a);ClockStore.addRecent(a,ms);a.askNotifications();
    ringLaunched=false;buildRecents();show(true);
  }
  void pauseTimer(){long now=System.currentTimeMillis();t.remaining=Math.max(0,t.endAt-now);t.state=2;ClockStore.saveTimer(a,t);ClockSchedule.scheduleTimer(a);sync();}
  void resumeTimer(){t.endAt=System.currentTimeMillis()+t.remaining;t.state=1;ClockStore.saveTimer(a,t);ClockSchedule.scheduleTimer(a);sync();}
  void cancelTimer(){t.state=0;ClockStore.saveTimer(a,t);ClockSchedule.scheduleTimer(a);show(true);}

  /** Swap between the wheels and the ring. */
  void show(boolean animate){
    boolean run=t.state!=0;View in=run?running:idle,out=run?idle:running;
    out.setVisibility(GONE);in.setVisibility(VISIBLE);
    if(animate&&StudioMotion.enabled(a)){in.setAlpha(0);in.setScaleX(0.96f);in.setScaleY(0.96f);Spring.to(in,Spring.ALPHA,1,Spring.SNAPPY);Spring.to(in,Spring.SCALE,1,Spring.STANDARD);}
    if(!run)readWheels();sync();
  }
  void sync(){
    if(t.state==1)pause.style("Pause",p.orange,ClockUi.alpha(p.orange,0.25f));else pause.style("Resume",p.green,ClockUi.alpha(p.green,0.25f));
    lastShown=-1;ring.update();loop();
  }
  void loop(){
    boolean want=visible&&t.state==1;if(want==ticking)return;ticking=want;
    if(want)Choreographer.getInstance().postFrameCallback(this);else Choreographer.getInstance().removeFrameCallback(this);
  }
  @Override public void doFrame(long now){
    if(!ticking)return;ring.update();
    if(t.state==1&&t.endAt<=System.currentTimeMillis()){
      // Finished: the receiver takes it from here; when Clock is on screen, show the ringing screen ourselves.
      if(!ringLaunched&&System.currentTimeMillis()-t.endAt>600){
        ringLaunched=true;ClockStore.Timer fresh=ClockStore.timer(a);
        if(ClockRing.ringing(a)){try{a.startActivity(new Intent(a,ClockRingActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));}catch(Exception ignored){}}
        if(fresh.state==0){t=fresh;show(true);return;}
      }
      if(System.currentTimeMillis()-t.endAt>5000){t=ClockStore.timer(a);if(t.state!=1){show(true);return;}}
    }
    Choreographer.getInstance().postFrameCallback(this);
  }
  @Override protected void onDetachedFromWindow(){super.onDetachedFromWindow();ticking=false;Choreographer.getInstance().removeFrameCallback(this);}

  void buildRecents(){
    recents.removeAllViews();ArrayList<long[]> r=ClockStore.recents(a);if(r.isEmpty())return;
    recents.addView(ClockUi.header(a,p,"Recents"));recents.addView(ClockUi.hairline(a,p,16));
    for(long[] x:r){
      long ms=x[0];LinearLayout row=new LinearLayout(a);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(Math.round(16*d),Math.round(8*d),Math.round(16*d),Math.round(8*d));
      LinearLayout words=new LinearLayout(a);words.setOrientation(LinearLayout.VERTICAL);
      words.addView(Glint.numerals(ClockUi.text(a,clock(ms),40,220,p.label)));words.addView(ClockUi.text(a,longName(ms),14,430,p.label2));
      row.addView(words,new LinearLayout.LayoutParams(0,-2,1));
      ImageView play=new ImageView(a);ClockUi.Glyph pg=new ClockUi.Glyph("play",p.green);play.setImageDrawable(pg);int pad=Math.round(13*d);play.setPadding(pad+Math.round(2*d),pad,pad-Math.round(2*d),pad);
      play.setBackground(ClockUi.round(ClockUi.alpha(p.green,0.22f),24*d));play.setContentDescription("Start "+longName(ms)+" timer");play.setOnClickListener(v->{setWheels(ms);begin(ms);});StudioMotion.press(play,0.9f);
      row.addView(play,new LinearLayout.LayoutParams(Math.round(48*d),Math.round(48*d)));
      row.setBackground(ClockUi.pressable(p));row.setOnClickListener(v->{Haptics.tick(v);setWheels(ms);readWheels();});
      ClockUi.SwipeRow swr=new ClockUi.SwipeRow(a,p,row,()->{ClockStore.removeRecent(a,ms);buildRecents();});
      row.setBackground(ClockUi.pressable(p));
      recents.addView(swr,new LinearLayout.LayoutParams(-1,-2));recents.addView(ClockUi.hairline(a,p,16));
    }
  }

  static String clock(long ms){long s=(ms+999)/1000;long h=s/3600,m=s/60%60,sec=s%60;return h>0?String.format(Locale.US,"%d:%02d:%02d",h,m,sec):String.format(Locale.US,"%d:%02d",m,sec);}
  static String shortName(long ms){long s=ms/1000;if(s%3600==0)return (s/3600)+" hr";if(s%60==0)return (s/60)+" min";return s+" sec";}
  static String longName(long ms){
    long s=ms/1000,h=s/3600,m=s/60%60,sec=s%60;ArrayList<String> parts=new ArrayList<>();
    if(h>0)parts.add(h+" hr");if(m>0)parts.add(m+" min");if(sec>0)parts.add(sec+" sec");return parts.isEmpty()?"0 sec":String.join(", ",parts);
  }

  /** The countdown ring: the orange arc empties as time runs out; time and end time in the middle. */
  final class Ring extends View {
    final Paint track=new Paint(Paint.ANTI_ALIAS_FLAG),arc=new Paint(Paint.ANTI_ALIAS_FLAG),big,smallP;final RectF r=new RectF();String text="",end="";float frac=1;
    Ring(Context c){
      super(c);track.setStyle(Paint.Style.STROKE);arc.setStyle(Paint.Style.STROKE);arc.setStrokeCap(Paint.Cap.ROUND);
      big=ClockUi.paint(c,66,220,p.label);big.setTextAlign(Paint.Align.CENTER);smallP=ClockUi.paint(c,17,450,p.label2);smallP.setTextAlign(Paint.Align.CENTER);
      setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }
    void update(){
      long now=System.currentTimeMillis();long left=t.left(now);frac=t.duration>0?Math.max(0,Math.min(1,left/(float)t.duration)):0;
      long shown=(left+999)/1000;
      if(shown!=lastShown){lastShown=shown;text=clock(left);end=t.state==1?ClockRing.time(getContext(),t.endAt):"Paused";setContentDescription(longName(shown*1000)+" left"+(t.state==1?", ends at "+end:", paused"));}
      invalidate();
    }
    @Override protected void onDraw(Canvas c){
      float cx=getWidth()/2f,cy=getHeight()/2f,rad=Math.min(cx-24*d,cy-8*d);float sw=7*d;
      track.setStrokeWidth(sw);arc.setStrokeWidth(sw);track.setColor(p.fill2);arc.setColor(p.orange);
      r.set(cx-rad,cy-rad,cx+rad,cy+rad);c.drawOval(r,track);
      if(frac>0.0005f)c.drawArc(r,-90+360*(1-frac),360*frac,false,arc);
      big.setTextSize(ClockUi.sp(getContext(),66));float max=rad*1.6f;float tw=big.measureText(text);if(tw>max)big.setTextSize(big.getTextSize()*max/tw);
      c.drawText(text,cx,cy-(big.descent()+big.ascent())/2,big);
      float y=cy+rad*0.42f;
      if(t.state==1){float bw=smallP.measureText(end);float gs=14*d;ClockUi.Glyph g=new ClockUi.Glyph("bell.fill",p.label2);g.setBounds((int)(cx-bw/2-gs-3*d),(int)(y-gs+2*d),(int)(cx-bw/2-3*d),(int)(y+2*d));g.draw(c);c.drawText(end,cx+gs/2,y,smallP);}
      else c.drawText(end,cx,y,smallP);
    }
  }
}
