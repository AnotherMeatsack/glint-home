package dev.glint.launcher;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.os.*;
import android.text.format.DateFormat;
import android.view.*;
import android.widget.*;
import java.util.Date;

/**
 * The ringing alarm or timer, full screen and over the lock screen: the time, the label, a large Snooze and Stop.
 * Volume keys snooze (when snooze is on). Back does nothing: the alarm needs an answer.
 * Direct-boot aware, so it avoids anything that reads credential-encrypted storage.
 */
public class ClockRingActivity extends Activity implements ClockRing.Listener {
  final Handler h=new Handler(Looper.getMainLooper());TextView time,date;ClockRing.Record r;View bell;ValueAnimator wiggle;float d;boolean done;
  final Runnable tick=new Runnable(){@Override public void run(){updateTime();h.postDelayed(this,1000-(System.currentTimeMillis()%1000));}};

  @Override protected void onCreate(Bundle state){
    super.onCreate(state);d=getResources().getDisplayMetrics().density;
    setShowWhenLocked(true);setTurnScreenOn(true);
    Window w=getWindow();w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON|WindowManager.LayoutParams.FLAG_ALLOW_LOCK_WHILE_SCREEN_ON);
    w.setDecorFitsSystemWindows(false);w.setStatusBarColor(Color.TRANSPARENT);w.setNavigationBarColor(Color.TRANSPARENT);w.setBackgroundDrawable(new ColorDrawable(0xFF000000));
    try{w.setNavigationBarContrastEnforced(false);}catch(Throwable ignored){}
    WindowManager.LayoutParams lp=w.getAttributes();lp.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;w.setAttributes(lp);
    w.getDecorView();   // the insets controller needs the decor; before it exists this throws on some phones
    if(w.getInsetsController()!=null)w.getInsetsController().setSystemBarsAppearance(0,WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
    r=ClockRing.record(this);
    if(r==null){finish();return;}
    build();
  }

  void build(){
    boolean timer=r.kind==ClockRing.KIND_TIMER;
    FrameLayout root=new FrameLayout(this){
      final Paint glow=new Paint(Paint.ANTI_ALIAS_FLAG);
      {setWillNotDraw(false);}
      @Override protected void onDraw(Canvas c){
        glow.setShader(new RadialGradient(getWidth()/2f,getHeight()*0.3f,Math.max(1,getWidth()*0.9f),new int[]{0x55FF9F0A,0x00FF9F0A},null,Shader.TileMode.CLAMP));
        c.drawRect(0,0,getWidth(),getHeight(),glow);
      }
    };
    root.setBackgroundColor(0xFF000000);
    LinearLayout col=new LinearLayout(this);col.setOrientation(LinearLayout.VERTICAL);col.setGravity(Gravity.CENTER_HORIZONTAL);
    ImageView b=new ImageView(this);ClockUi.Glyph g=new ClockUi.Glyph(timer?"timer":"alarm",0xFFFF9F0A);g.weight=2f;b.setImageDrawable(g);bell=b;
    col.addView(b,new LinearLayout.LayoutParams(Math.round(54*d),Math.round(54*d)));
    TextView label=Glint.text(this,timer?(r.label.equals("Timer")?"Timer":r.label):r.label,24,600,0xFFFFFFFF);label.setGravity(Gravity.CENTER);label.setPadding(Math.round(24*d),Math.round(14*d),Math.round(24*d),0);
    col.addView(label,new LinearLayout.LayoutParams(-1,-2));
    if(timer){TextView sub=Glint.text(this,"Timer done",17,450,0xB3FFFFFF);sub.setGravity(Gravity.CENTER);sub.setPadding(0,Math.round(4*d),0,0);col.addView(sub,new LinearLayout.LayoutParams(-1,-2));}
    time=Glint.numerals(Glint.text(this,"",92,250,0xFFFFFFFF));time.setGravity(Gravity.CENTER);time.setPadding(0,Math.round(18*d),0,0);time.setSingleLine();
    col.addView(time,new LinearLayout.LayoutParams(-1,-2));
    date=Glint.text(this,"",19,500,0xCCFFFFFF);date.setGravity(Gravity.CENTER);col.addView(date,new LinearLayout.LayoutParams(-1,-2));
    FrameLayout.LayoutParams cl=new FrameLayout.LayoutParams(-1,-2,Gravity.TOP);cl.topMargin=Math.round(110*d);root.addView(col,cl);

    LinearLayout buttons=new LinearLayout(this);buttons.setOrientation(LinearLayout.VERTICAL);buttons.setGravity(Gravity.CENTER_HORIZONTAL);int side=Math.round(28*d);buttons.setPadding(side,0,side,0);
    if(r.snoozable){TextView s=big("Snooze",0xFFFF9F0A,0xFF000000);s.setOnClickListener(v->{Haptics.confirm(v);snooze();});buttons.addView(s,new LinearLayout.LayoutParams(-1,Math.round(72*d)));}
    if(timer){TextView rep=big("Repeat",0xFFFF9F0A,0xFF000000);rep.setOnClickListener(v->{Haptics.confirm(v);done=true;ClockRing.repeatTimer(this);finish();});buttons.addView(rep,new LinearLayout.LayoutParams(-1,Math.round(72*d)));}
    TextView stop=big("Stop",0x3DFFFFFF,0xFFFFFFFF);stop.setOnClickListener(v->{Haptics.confirm(v);done=true;ClockRing.dismiss(this);finish();});
    LinearLayout.LayoutParams sl=new LinearLayout.LayoutParams(-1,Math.round(72*d));sl.topMargin=Math.round(14*d);buttons.addView(stop,sl);
    FrameLayout.LayoutParams bl=new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM);root.addView(buttons,bl);
    setContentView(root);
    root.setOnApplyWindowInsetsListener((v,in)->{Insets s=in.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
      ((FrameLayout.LayoutParams)buttons.getLayoutParams()).bottomMargin=s.bottom+Math.round(36*d);((FrameLayout.LayoutParams)col.getLayoutParams()).topMargin=s.top+Math.round(70*d);buttons.requestLayout();return WindowInsets.CONSUMED;});
    updateTime();
    if(ValueAnimator.areAnimatorsEnabled()){
      bell.setPivotY(Math.round(10*d));
      wiggle=ValueAnimator.ofFloat(0,1);wiggle.setDuration(1400);wiggle.setRepeatCount(ValueAnimator.INFINITE);
      wiggle.addUpdateListener(a->{float t=(float)a.getAnimatedValue();float k=t<0.45f?(float)Math.sin(t/0.45f*Math.PI*6)*(1-t/0.45f):0;bell.setRotation(k*16);});
      wiggle.start();
    }
  }

  TextView big(String s,int fill,int text){
    TextView t=Glint.text(this,s,21,620,text);t.setGravity(Gravity.CENTER);t.setBackground(ClockUi.round(fill,36*d));t.setContentDescription(s);
    t.setOnTouchListener((v,e)->{switch(e.getActionMasked()){case MotionEvent.ACTION_DOWN:v.animate().cancel();v.setAlpha(0.6f);v.setScaleX(0.97f);v.setScaleY(0.97f);break;case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:v.animate().alpha(1).scaleX(1).scaleY(1).setDuration(260).start();break;}return false;});
    return t;
  }

  void updateTime(){
    if(time==null)return;long now=System.currentTimeMillis();
    String t=DateFormat.is24HourFormat(this)?DateFormat.format("H:mm",now).toString():DateFormat.format("h:mm",now).toString();
    time.setText(t);time.setContentDescription(DateFormat.getTimeFormat(this).format(new Date(now)));
    date.setText(DateFormat.format("EEEE, MMMM d",now));
  }

  @Override protected void onNewIntent(android.content.Intent i){
    super.onNewIntent(i);setIntent(i);ClockRing.Record n=ClockRing.record(this);
    if(n!=null&&(r==null||n.since!=r.since)){r=n;if(wiggle!=null)wiggle.cancel();build();}   // another alarm took over
  }

  void snooze(){done=true;ClockRing.snooze(this);finish();}

  @Override protected void onResume(){
    super.onResume();ClockRing.listener=this;
    if(r==null||!ClockRing.ringing(this)){finish();return;}
    ClockRing.ensureService(this);   // if the service could not start from the background, start it now
    h.removeCallbacks(tick);h.post(tick);
  }
  @Override protected void onPause(){h.removeCallbacks(tick);super.onPause();}
  @Override protected void onDestroy(){if(ClockRing.listener==this)ClockRing.listener=null;if(wiggle!=null)wiggle.cancel();super.onDestroy();}
  @Override public void ended(){h.post(()->{if(!isFinishing())finish();});}

  @Override public boolean onKeyDown(int code,KeyEvent e){
    if(code==KeyEvent.KEYCODE_VOLUME_UP||code==KeyEvent.KEYCODE_VOLUME_DOWN||code==KeyEvent.KEYCODE_CAMERA){
      if(r!=null&&r.snoozable&&e.getRepeatCount()==0&&!done)snooze();
      return true;
    }
    return super.onKeyDown(code,e);
  }
  @Override public boolean onKeyUp(int code,KeyEvent e){if(code==KeyEvent.KEYCODE_VOLUME_UP||code==KeyEvent.KEYCODE_VOLUME_DOWN)return true;return super.onKeyUp(code,e);}
  @SuppressWarnings("deprecation") @Override public void onBackPressed(){/* an alarm needs an answer */}
}
