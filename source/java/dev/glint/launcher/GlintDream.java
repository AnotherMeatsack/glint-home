package dev.glint.launcher;

import android.content.*;
import android.graphics.*;
import android.os.*;
import android.service.dreams.DreamService;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.text.SimpleDateFormat;
import java.util.*;

/**
 * Glint StandBy: Android's screen saver, styled like iPhone StandBy. It starts when the phone is charging and idle
 * (Settings → Display → Screen saver → Glint StandBy). Daylight behind a large clock, the next event, what's
 * playing and the charge. After dark it turns deep red so it never lights the room. Content drifts a few
 * pixels each minute to protect the OLED. It shows no notification text, because it runs over the lock screen.
 */
public class GlintDream extends DreamService {
  Face face;
  final Handler handler=new Handler(Looper.getMainLooper());
  final Runnable minute=new Runnable(){public void run(){face.update();handler.postDelayed(this,60000-System.currentTimeMillis()%60000+30);}};
  final BroadcastReceiver power=new BroadcastReceiver(){public void onReceive(Context c,Intent i){face.updateBattery(i);}};

  @Override public void onAttachedToWindow(){
    super.onAttachedToWindow();
    setInteractive(false);setFullscreen(true);setScreenBright(false);
    face=new Face(this);setContentView(face.root);
  }

  @Override public void onDreamingStarted(){
    super.onDreamingStarted();
    face.light.setActive(true);
    Intent b=registerReceiver(power,new IntentFilter(Intent.ACTION_BATTERY_CHANGED),Context.RECEIVER_NOT_EXPORTED);face.updateBattery(b);
    handler.post(minute);
    if(StudioMotion.enabled(this)){face.content.setAlpha(0);face.content.setTranslationY(Glint.dp(this,12));face.content.animate().alpha(1).translationY(0).setDuration(700).start();face.light.reveal();}
  }
  @Override public void onDreamingStopped(){
    face.light.setActive(false);handler.removeCallbacks(minute);
    try{unregisterReceiver(power);}catch(Exception ignored){}
    super.onDreamingStopped();
  }

  /** The StandBy face, separate from the service so it can be previewed and tested. */
  static final class Face {
  final Context ctx;FrameLayout root;NightLayer stage;LinearLayout content;DaylightView light;Clock time;TextView date,next,nextWhen,playing,battery;int drift;
  LinearLayout clock,cards;LinearLayout nextCard,playCard,chargeCard;Boolean forceNight;
  Face(Context ctx){
    this.ctx=ctx;
    root=new FrameLayout(ctx);root.setBackgroundColor(Color.BLACK);
    stage=new NightLayer(ctx);root.addView(stage,new FrameLayout.LayoutParams(-1,-1));   // night mode filters this whole layer
    light=new DaylightView(ctx);stage.addView(light,new FrameLayout.LayoutParams(-1,-1));
    content=new LinearLayout(ctx){
      // Landscape: clock beside the cards, like iPhone StandBy. Portrait: clock above them. Decided at measure time.
      @Override protected void onMeasure(int ws,int hs){
        boolean wide=MeasureSpec.getSize(ws)>MeasureSpec.getSize(hs);
        setOrientation(wide?HORIZONTAL:VERTICAL);
        LinearLayout.LayoutParams a=(LinearLayout.LayoutParams)clock.getLayoutParams(),b=(LinearLayout.LayoutParams)cards.getLayoutParams();
        int gap=Glint.dp(getContext(),wide?40:32);
        if(wide){a.width=0;a.weight=1.15f;b.width=0;b.weight=1f;b.leftMargin=gap;b.topMargin=0;}
        else{a.width=-1;a.weight=0;b.width=-1;b.weight=0;b.leftMargin=0;b.topMargin=gap;}
        // Portrait: the light's horizon band sits about a third of the way down, so the clock sits below it, never across it.
        int pad=Glint.dp(getContext(),32),bottom=wide?pad:Math.round(MeasureSpec.getSize(hs)*0.14f);
        setGravity(wide?Gravity.CENTER:Gravity.CENTER_HORIZONTAL|Gravity.BOTTOM);
        if(getPaddingBottom()!=bottom)setPadding(pad,pad,pad,bottom);
        time.maxHeight=MeasureSpec.getSize(hs)*(wide?0.42f:0.17f);
        super.onMeasure(ws,hs);
      }
    };content.setGravity(Gravity.CENTER);
    int pad=Glint.dp(ctx,32);content.setPadding(pad,pad,pad,pad);
    // Left (or top): the clock, as large as its column allows, with the date close beneath it.
    clock=new LinearLayout(ctx);clock.setOrientation(LinearLayout.VERTICAL);clock.setGravity(Gravity.CENTER_VERTICAL);clock.setBackground(new Scrim());
    time=new Clock(ctx);clock.addView(time,new LinearLayout.LayoutParams(-1,-2));
    date=Glint.text(ctx,"",21,520,Glint.INK2);date.setPadding(0,Glint.dp(ctx,14),0,0);clock.addView(date);
    content.addView(clock,new LinearLayout.LayoutParams(-1,-2));
    // Right (or below): glanceable cards.
    cards=new LinearLayout(ctx);cards.setOrientation(LinearLayout.VERTICAL);cards.setGravity(Gravity.CENTER_VERTICAL);
    nextCard=card("UP NEXT");next=Glint.text(ctx,"",18,620,Glint.INK);next.setMaxLines(2);next.setEllipsize(TextUtils.TruncateAt.END);nextCard.addView(next);
    nextWhen=Glint.numerals(Glint.text(ctx,"",15,520,Glint.INK2));nextWhen.setSingleLine();nextWhen.setEllipsize(TextUtils.TruncateAt.END);nextWhen.setPadding(0,Glint.dp(ctx,3),0,0);nextCard.addView(nextWhen);
    chargeCard=card("BATTERY");battery=Glint.numerals(Glint.text(ctx,"",18,620,Glint.LIVE));battery.setMaxLines(2);chargeCard.addView(battery);
    playCard=card("NOW PLAYING");playing=Glint.text(ctx,"",16,520,Glint.INK);playing.setMaxLines(2);playing.setEllipsize(TextUtils.TruncateAt.END);playCard.addView(playing);
    content.addView(cards,new LinearLayout.LayoutParams(-1,-2));
    stage.addView(content,new FrameLayout.LayoutParams(-1,-1));
    update();
  }
  LinearLayout card(String label){
    LinearLayout c=new LinearLayout(ctx);c.setOrientation(LinearLayout.VERTICAL);c.setBackground(Glint.glass(ctx,22,0x1AFFFFFF));c.setPadding(Glint.dp(ctx,18),Glint.dp(ctx,14),Glint.dp(ctx,18),Glint.dp(ctx,16));
    TextView t=Glint.caps(ctx,label,Glint.INK3);t.setPadding(0,0,0,Glint.dp(ctx,5));c.addView(t);
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);if(cards.getChildCount()>0)lp.topMargin=Glint.dp(ctx,12);cards.addView(c,lp);
    return c;
  }

  void update(){
    long now=System.currentTimeMillis();Date d=new Date(now);
    time.set(new SimpleDateFormat("h:mm",Locale.US).format(d));
    date.setText(new SimpleDateFormat("EEEE, MMMM d",Locale.US).format(d));
    // Next event, from the same calendars as Home (titles only; no notification content here).
    CalendarFeed feed=new CalendarFeed(ctx);
    if(feed.permitted()){
      feed.start((list,st)->{
        CalendarFeed.Event e=null;for(CalendarFeed.Event ev:list)if(!ev.allDay&&ev.end>System.currentTimeMillis()){e=ev;break;}
        if(e==null){next.setText("Nothing scheduled");nextWhen.setVisibility(View.GONE);}
        else{next.setText(e.title);nextWhen.setText(Today.when(e,System.currentTimeMillis()));nextWhen.setVisibility(View.VISIBLE);}
        feed.stop();
      });
    }else{next.setText("Calendar access is off");nextWhen.setVisibility(View.GONE);}
    LiveHub.Media m=LiveHub.get(ctx).media();
    playing.setText(m!=null&&m.playing?m.title+" — "+m.artist:"");playCard.setVisibility(m!=null&&m.playing?View.VISIBLE:View.GONE);
    updateBattery(ctx.registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED)));
    // Night: once the sun is well down, everything turns deep red and dim, like StandBy's night mode.
    SunLight.Light l=SunLight.at(now,TimeZone.getDefault());
    boolean night=forceNight!=null?forceNight:l.elevation<-6;
    stage.night(night);
    content.setAlpha(night?0.8f:1f);
    // Burn-in care: drift a few pixels each minute in a slow square.
    drift=(drift+1)%8;int dx=new int[]{0,1,2,1,0,-1,-2,-1}[drift]*Glint.dp(ctx,4),dy=new int[]{-1,0,1,2,1,0,-1,-2}[drift]*Glint.dp(ctx,3);
    content.setTranslationX(dx);content.setTranslationY(dy);
  }

  void updateBattery(Intent i){
    if(i==null)return;
    int level=i.getIntExtra(BatteryManager.EXTRA_LEVEL,0),scale=i.getIntExtra(BatteryManager.EXTRA_SCALE,100);if(scale>0&&scale!=100)level=Math.round(level*100f/scale);
    boolean charging=i.getIntExtra(BatteryManager.EXTRA_PLUGGED,0)!=0;
    boolean full=i.getIntExtra(BatteryManager.EXTRA_STATUS,-1)==BatteryManager.BATTERY_STATUS_FULL||(charging&&level>=100);
    if(full){battery.setText(level+"% · Charged");return;}
    String eta="";
    try{long ms=ctx.getSystemService(BatteryManager.class).computeChargeTimeRemaining();if(charging&&ms>0){long min=ms/60000;eta="\nFull in "+(min>=60?(min/60)+" h "+(min%60)+" min":min+" min");}}catch(Exception ignored){}
    battery.setText(level+"%"+(charging?" · Charging":"")+eta);
  }
  }

  /** Draws its children through a deep-red filter at night, like StandBy's night mode (an offscreen layer, so it works everywhere). */
  static final class NightLayer extends FrameLayout {
    Paint filter;
    NightLayer(Context c){super(c);}
    void night(boolean on){
      if(on==(filter!=null))return;
      if(on){filter=new Paint();filter.setColorFilter(new ColorMatrixColorFilter(new float[]{0.3f,0.3f,0.1f,0,0, 0,0.04f,0,0,0, 0,0,0.03f,0,0, 0,0,0,1,0}));}
      else filter=null;
      invalidate();
    }
    @Override protected void dispatchDraw(Canvas c){
      if(filter==null){super.dispatchDraw(c);return;}
      int s=c.saveLayer(null,filter);super.dispatchDraw(c);c.restoreToCount(s);
    }
  }

  /** The time, as large as its space allows, in a box that hugs the digits (no font padding above or below). */
  static final class Clock extends View {
    final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);String text="";float maxHeight=Float.MAX_VALUE;final Rect digits=new Rect(),ink=new Rect();
    Clock(Context c){super(c);p.setColor(Glint.INK);p.setTypeface(Glint.inter(c));p.setFontVariationSettings("'wght' 250, 'opsz' 32");p.setFontFeatureSettings("'tnum'");p.setLetterSpacing(-0.04f);}
    void set(String t){if(t.equals(text))return;boolean digitsChanged=t.length()!=text.length();text=t;setContentDescription(t);if(digitsChanged)requestLayout();invalidate();}
    @Override protected void onMeasure(int ws,int hs){
      int w=MeasureSpec.getSize(ws);
      String probe=text.isEmpty()?"0:00":text.replaceAll("[0-9]","0");   // size by digit count, so it doesn't jump each minute
      p.setTextSize(100);float tw=p.measureText(probe);p.getTextBounds("0123456789",0,10,digits);
      float size=100*Math.min(w*0.98f/Math.max(1,tw),maxHeight/Math.max(1,digits.height()));
      p.setTextSize(Math.max(Glint.dp(getContext(),40),Math.min(size,Glint.dp(getContext(),240))));
      p.getTextBounds("0123456789",0,10,digits);
      setMeasuredDimension(w,digits.height()+2);
    }
    @Override protected void onDraw(Canvas c){
      p.getTextBounds(text,0,text.length(),ink);
      c.drawText(text,-ink.left,1-digits.top,p);   // the first digit's ink starts exactly at the column edge
    }
  }

  /** A soft shade behind the clock, so a bright band of light never runs through the digits. */
  static final class Scrim extends android.graphics.drawable.Drawable {
    final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    @Override public void draw(Canvas c){
      Rect b=getBounds();if(b.isEmpty())return;
      c.save();c.translate(b.exactCenterX(),b.exactCenterY());c.scale(b.width()/2f,b.height()/2f);
      p.setShader(new RadialGradient(0,0,1,new int[]{0x99000000,0x66000000,0x00000000},new float[]{0,0.6f,1},Shader.TileMode.CLAMP));
      c.drawCircle(0,0,1,p);c.restore();
    }
    @Override public void setAlpha(int a){p.setAlpha(a);}@Override public void setColorFilter(ColorFilter f){p.setColorFilter(f);}@Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
  }
}
