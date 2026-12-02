package dev.glint.launcher;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.util.Locale;

/**
 * Stopwatch tab: a digital readout and an analogue dial you swipe between, Lap/Reset and Start/Stop, and the lap list
 * with the best lap in green and the worst in red. Runs on the display clock while visible; keeps running when closed.
 */
final class ClockStopwatch extends FrameLayout implements ClockActivity.Tab,Choreographer.FrameCallback {
  final ClockActivity a;final ClockUi.Pal p;final float d;final ClockStore.Stopwatch sw;
  final Faces faces;final Digital digital;final Dial dial;final ClockUi.RoundButton left,right;final Dots dots;final ClockScroll laps;
  boolean visible,ticking;int insetTop,bottom;

  ClockStopwatch(ClockActivity a){
    super(a);this.a=a;p=a.p;d=a.getResources().getDisplayMetrics().density;sw=ClockStore.stopwatch(a);setBackgroundColor(p.bg);setClickable(true);
    digital=new Digital(a);dial=new Dial(a);faces=new Faces(a);faces.addView(digital);faces.addView(dial);addView(faces);
    left=new ClockUi.RoundButton(a,p,"Lap");right=new ClockUi.RoundButton(a,p,"Start");dots=new Dots(a);
    addView(left);addView(right);addView(dots);
    laps=new ClockScroll(a);addView(laps);laps.listener=y->a.tabs.invalidate();
    left.setOnClickListener(v->{if(sw.running){sw.lap();}else{sw.reset();}save();sync();});
    right.setOnClickListener(v->{if(sw.running)sw.stop();else sw.start();save();sync();});
    sync();
  }
  @Override public View view(){return this;}
  @Override public void insets(int top,int bottom){insetTop=top;this.bottom=bottom;requestLayout();}
  @Override public void visible(boolean on){visible=on;if(on){sw.laps.clear();ClockStore.Stopwatch fresh=ClockStore.stopwatch(a);copy(fresh);sync();}updateLoop();}
  void copy(ClockStore.Stopwatch s){sw.running=s.running;sw.accumulated=s.accumulated;sw.startElapsed=s.startElapsed;sw.startWall=s.startWall;sw.boot=s.boot;sw.laps.clear();sw.laps.addAll(s.laps);}
  void save(){ClockStore.saveStopwatch(a,sw);}

  @Override protected void onMeasure(int ws,int hs){
    int w=MeasureSpec.getSize(ws),h=MeasureSpec.getSize(hs);setMeasuredDimension(w,h);
    int face=Math.min(w-Math.round(40*d),Math.round(h*0.42f));
    faces.measure(MeasureSpec.makeMeasureSpec(w,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(face,MeasureSpec.EXACTLY));
    int b=Math.round(82*d);left.measure(MeasureSpec.makeMeasureSpec(b,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(b,MeasureSpec.EXACTLY));right.measure(MeasureSpec.makeMeasureSpec(b,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(b,MeasureSpec.EXACTLY));
    dots.measure(MeasureSpec.makeMeasureSpec(Math.round(60*d),MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(Math.round(20*d),MeasureSpec.EXACTLY));
    int top=insetTop+Math.round(24*d)+face+Math.round(8*d)+b+Math.round(14*d);
    laps.measure(MeasureSpec.makeMeasureSpec(w,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(Math.max(0,h-top),MeasureSpec.EXACTLY));
    laps.content.setPadding(0,0,0,bottom+Math.round(12*d));
  }
  @Override protected void onLayout(boolean ch,int l,int t,int r,int b){
    int w=r-l,y=insetTop+Math.round(24*d);faces.layout(0,y,w,y+faces.getMeasuredHeight());y+=faces.getMeasuredHeight()+Math.round(8*d);
    int bs=left.getMeasuredWidth(),m=Math.round(16*d);left.layout(m,y,m+bs,y+bs);right.layout(w-m-bs,y,w-m,y+bs);
    dots.layout(w/2-dots.getMeasuredWidth()/2,y+bs/2-dots.getMeasuredHeight()/2,w/2+dots.getMeasuredWidth()/2,y+bs/2+dots.getMeasuredHeight()/2);
    y+=bs+Math.round(14*d);laps.layout(0,y,w,b-t);
  }

  /** Buttons and lap rows follow the state. */
  void sync(){
    long total=sw.total();
    if(sw.running){left.style("Lap",p.label,p.fill2);left.setEnabled(true);right.style("Stop",p.red,ClockUi.alpha(p.red,0.25f));}
    else{left.style(total>0?"Reset":"Lap",p.label,p.fill2);left.setEnabled(total>0);right.style("Start",p.green,ClockUi.alpha(p.green,0.25f));}
    buildLaps();updateLoop();tick(true);
  }
  void updateLoop(){
    boolean want=visible&&sw.running;if(want==ticking)return;ticking=want;
    if(want)Choreographer.getInstance().postFrameCallback(this);else Choreographer.getInstance().removeFrameCallback(this);
    if(android.os.Build.VERSION.SDK_INT>=35)try{setRequestedFrameRate(want?120f:View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT);}catch(Throwable ignored){}
  }
  @Override public void doFrame(long now){if(!ticking)return;tick(false);Choreographer.getInstance().postFrameCallback(this);}
  @Override protected void onDetachedFromWindow(){super.onDetachedFromWindow();ticking=false;Choreographer.getInstance().removeFrameCallback(this);}

  TextView currentLapTime;
  void tick(boolean force){
    long total=sw.total();digital.set(total);dial.set(total,currentLap(total));
    if(currentLapTime!=null)currentLapTime.setText(fmt(currentLap(total)));
    if(ticking&&a.tabs!=null)a.tabs.invalidate();   // the glass tab bar shows the ticking laps beneath it
  }
  long currentLap(long total){return sw.laps.isEmpty()?total:total-sw.laps.get(sw.laps.size()-1);}

  void buildLaps(){
    laps.content.removeAllViews();currentLapTime=null;long total=sw.total();int n=sw.laps.size();
    if(total==0&&n==0)return;
    laps.content.addView(ClockUi.hairline(a,p,16));
    long best=Long.MAX_VALUE,worst=-1;long[] times=new long[n];
    for(int i=0;i<n;i++){times[i]=sw.laps.get(i)-(i==0?0:sw.laps.get(i-1));best=Math.min(best,times[i]);worst=Math.max(worst,times[i]);}
    boolean colour=n>=2;
    // The lap in progress first, then finished laps newest first, as on iPhone.
    currentLapTime=lapRow(n+1,currentLap(total),p.label);
    for(int i=n-1;i>=0;i--){int col=p.label;if(colour&&times[i]==best)col=p.green;else if(colour&&times[i]==worst)col=p.red;lapRow(i+1,times[i],col);}
  }
  TextView lapRow(int number,long ms,int color){
    LinearLayout r=new LinearLayout(a);r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(Math.round(16*d),0,Math.round(16*d),0);r.setMinimumHeight(Math.round(44*d));
    TextView n=ClockUi.text(a,"Lap "+number,17,430,color);r.addView(n,new LinearLayout.LayoutParams(0,-2,1));
    TextView t=Glint.numerals(ClockUi.text(a,fmt(ms),17,430,color));r.addView(t);
    laps.content.addView(r,new LinearLayout.LayoutParams(-1,-2));laps.content.addView(ClockUi.hairline(a,p,16));
    return t;
  }

  static String fmt(long ms){
    long cs=ms/10,s=cs/100,m=s/60,h=m/60;
    if(h>0)return String.format(Locale.US,"%d:%02d:%02d.%02d",h,m%60,s%60,cs%100);
    return String.format(Locale.US,"%02d:%02d.%02d",m,s%60,cs%100);
  }

  /** Big thin digits, sized to fit the width, drawn directly (no relayout while ticking). */
  final class Digital extends View {
    final Paint paint;String text="00:00.00";
    Digital(Context c){super(c);paint=ClockUi.paint(c,88,200,p.label);paint.setTextAlign(Paint.Align.CENTER);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);}
    long lastSec=-1;
    void set(long ms){String t=fmt(ms);if(!t.equals(text)){text=t;invalidate();}if(ms/1000!=lastSec){lastSec=ms/1000;setContentDescription(fmt(lastSec*1000).replaceAll("\\.\\d\\d$",""));}}
    @Override protected void onDraw(Canvas c){
      float max=getWidth()-32*d;paint.setTextSize(ClockUi.sp(getContext(),88));float tw=paint.measureText(text);
      if(tw>max)paint.setTextSize(paint.getTextSize()*max/tw);
      c.drawText(text,getWidth()/2f,getHeight()/2f-(paint.descent()+paint.ascent())/2,paint);
    }
  }

  /** iPhone's analogue stopwatch: quarter-second ticks, a 30-minute sub-dial, orange second hand, blue lap hand. */
  final class Dial extends View {
    final Paint tick=new Paint(Paint.ANTI_ALIAS_FLAG),num,small,hand=new Paint(Paint.ANTI_ALIAS_FLAG),readout;long total,lap;
    Dial(Context c){super(c);setContentDescription("Analogue stopwatch");num=ClockUi.paint(c,20,450,p.label);num.setTextAlign(Paint.Align.CENTER);small=ClockUi.paint(c,10,500,p.label);small.setTextAlign(Paint.Align.CENTER);readout=ClockUi.paint(c,20,400,p.label);readout.setTextAlign(Paint.Align.CENTER);hand.setStrokeCap(Paint.Cap.ROUND);tick.setStrokeCap(Paint.Cap.BUTT);}
    void set(long t,long l){total=t;lap=l;if(getVisibility()==VISIBLE&&getAlpha()>0)invalidate();}
    @Override protected void onDraw(Canvas c){
      float cx=getWidth()/2f,cy=getHeight()/2f,R=Math.min(cx,cy)-2*d;
      for(int i=0;i<240;i++){
        boolean sec=i%4==0,five=i%20==0;tick.setColor(five?p.label:sec?p.label:p.label3);tick.setStrokeWidth(five?2.2f*d:sec?1.4f*d:1f*d);
        float len=five?R*0.08f:sec?R*0.06f:R*0.04f;double ang=Math.PI*2*i/240-Math.PI/2;float co=(float)Math.cos(ang),si=(float)Math.sin(ang);
        c.drawLine(cx+co*(R-len),cy+si*(R-len),cx+co*R,cy+si*R,tick);
      }
      num.setTextSize(R*0.12f);
      for(int k=1;k<=12;k++){double ang=Math.PI*2*k/12-Math.PI/2;float rr=R*0.8f;c.drawText(String.valueOf(k*5),cx+(float)Math.cos(ang)*rr,cy+(float)Math.sin(ang)*rr-(num.descent()+num.ascent())/2,num);}
      // Sub-dial: minutes, 0–30.
      float sy=cy-R*0.4f,sr=R*0.2f;
      for(int i=0;i<60;i++){boolean big=i%2==0;tick.setColor(big?p.label:p.label3);tick.setStrokeWidth(big?1.3f*d:0.8f*d);double ang=Math.PI*2*i/60-Math.PI/2;float len=big?sr*0.16f:sr*0.1f;c.drawLine(cx+(float)Math.cos(ang)*(sr-len),sy+(float)Math.sin(ang)*(sr-len),cx+(float)Math.cos(ang)*sr,sy+(float)Math.sin(ang)*sr,tick);}
      small.setTextSize(sr*0.3f);for(int k=1;k<=6;k++){double ang=Math.PI*2*k/6-Math.PI/2;float rr=sr*0.65f;c.drawText(String.valueOf(k*5),cx+(float)Math.cos(ang)*rr,sy+(float)Math.sin(ang)*rr-(small.descent()+small.ascent())/2,small);}
      float mins=(total/60000f)%30f;handAt(c,cx,sy,mins/30f,sr*0.95f,0,1.6f*d,p.orange);
      hand.setColor(p.orange);c.drawCircle(cx,sy,2.2f*d,hand);
      readout.setTextSize(R*0.15f);readout.setColor(p.label);c.drawText(fmt(total),cx,cy+R*0.42f,readout);
      if(!sw.laps.isEmpty()){float lt=(lap/1000f)%60f;handAt(c,cx,cy,lt/60f,R*1.0f,R*0.18f,1.6f*d,p.blue);}
      float st=(total/1000f)%60f;handAt(c,cx,cy,st/60f,R*1.0f,R*0.18f,1.6f*d,p.orange);
      hand.setStyle(Paint.Style.FILL);hand.setColor(p.orange);c.drawCircle(cx,cy,4.5f*d,hand);hand.setColor(p.bg);c.drawCircle(cx,cy,1.8f*d,hand);
    }
    void handAt(Canvas c,float cx,float cy,float turn,float len,float tail,float w,int col){
      double ang=Math.PI*2*turn-Math.PI/2;float co=(float)Math.cos(ang),si=(float)Math.sin(ang);hand.setStyle(Paint.Style.STROKE);hand.setColor(col);hand.setStrokeWidth(w);
      c.drawLine(cx-co*tail,cy-si*tail,cx+co*len,cy+si*len,hand);
    }
  }

  /** Two faces side by side; swipe to page between them (spring, rubber-band ends). */
  final class Faces extends FrameLayout {
    float pos,downX,downY,start;boolean dragging;VelocityTracker vt;final Spring s;final int slop;
    Faces(Context c){super(c);slop=ViewConfiguration.get(c).getScaledTouchSlop();s=new Spring(this,0,v->{pos=v;place();},0.0005f).tune(new float[]{0.42f,0.95f});pos=ClockStore.prefs(c).getInt("sw_face",0);}
    void place(){int w=getWidth();for(int i=0;i<getChildCount();i++){View v=getChildAt(i);v.setTranslationX((i-pos)*w);v.setAlpha(Math.max(0,1-Math.abs(i-pos)*1.2f));}dots.invalidate();}
    @Override protected void onLayout(boolean ch,int l,int t,int r,int b){super.onLayout(ch,l,t,r,b);place();}
    void go(int i,float v){i=Math.max(0,Math.min(1,i));ClockStore.prefs(getContext()).edit().putInt("sw_face",i).apply();s.snapQuiet(pos);s.velocity=v;s.to(i);}
    @Override public boolean onInterceptTouchEvent(MotionEvent e){
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN:downX=e.getX();downY=e.getY();start=pos;dragging=false;if(vt!=null)vt.recycle();vt=VelocityTracker.obtain();vt.addMovement(e);s.stop();return false;
        case MotionEvent.ACTION_MOVE:{vt.addMovement(e);float dx=e.getX()-downX;if(Math.abs(dx)>slop&&Math.abs(dx)>Math.abs(e.getY()-downY)){dragging=true;downX=e.getX();getParent().requestDisallowInterceptTouchEvent(true);return true;}return false;}
      }
      return false;
    }
    @Override public boolean onTouchEvent(MotionEvent e){
      if(vt==null)vt=VelocityTracker.obtain();vt.addMovement(e);float w=Math.max(1,getWidth());
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN:downX=e.getX();downY=e.getY();start=pos;return true;
        case MotionEvent.ACTION_MOVE:{float dx=e.getX()-downX;if(!dragging&&Math.abs(dx)>slop){dragging=true;downX=e.getX();dx=0;}if(!dragging)return true;float np=start-dx/w;if(np<0)np=np*0.25f;if(np>1)np=1+(np-1)*0.25f;s.snapQuiet(np);return true;}
        case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:{
          vt.computeCurrentVelocity(1000);float v=vt.getXVelocity();dragging=false;int target=Math.abs(v)>600*d?(v<0?1:0):Math.round(pos);
          if(target!=Math.round(start))Haptics.tick(this);go(target,-v/w);return true;}
      }
      return true;
    }
  }
  final class Dots extends View {
    final Paint dot=new Paint(Paint.ANTI_ALIAS_FLAG);
    Dots(Context c){super(c);setContentDescription("Switch between digital and analogue");setOnClickListener(v->faces.go(faces.pos<0.5f?1:0,0));}
    @Override protected void onDraw(Canvas c){float cy=getHeight()/2f,cx=getWidth()/2f;for(int i=0;i<2;i++){float k=Math.max(0,1-Math.abs(i-faces.pos));dot.setColor(ClockUi.mix(p.label3,p.label,k));c.drawCircle(cx+(i==0?-6:6)*d,cy,3.5f*d,dot);}}
  }
}
