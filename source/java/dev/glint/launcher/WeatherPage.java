package dev.glint.launcher;

import android.content.Context;
import android.graphics.*;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;
import java.util.Locale;

/**
 * One place in the Weather app: a large header (place, huge thin temperature, condition, high and low) over a
 * rubber-banding scroll of cards. Scrolling collapses the header into one compact line, smoothly and tied to the
 * scroll; cards then slide under it, their headers sticking and collapsing as each card leaves. Scrubbing an hour
 * shows that hour in the header and the sky.
 */
final class WeatherPage extends FrameLayout implements WeatherCards.Sink {

  interface Host{void skyChanged(WeatherPage p);void scrolled(WeatherPage p);void openDetail(WeatherPage p,int day,int metric);}

  // Header geometry in dp, measured from the top inset.
  static final float TITLE_E=58,TITLE_C=44,COMPACT_H=90;

  final Host host;WeatherData.Place place;WeatherData.Forecast f;WeatherData.Units u;
  final BounceScroll scroll;final Content content;final Head head;final float d;
  final ArrayList<WeatherCards.Card> cards=new ArrayList<>();
  final WeatherSky.State sky=new WeatherSky.State();
  float progress;int top,bottom;boolean failed,touching,timelineActive;
  WeatherFlow flow;
  void setTimelineActive(boolean active){timelineActive=active;if(flow!=null)flow.setActive(active);}
  /** Like iPhone: a half-collapsed header settles open or closed when the scroll comes to rest. */
  final Runnable settle=this::settle;
  void settle(){int s=scroll.getScrollY();float r=range();if(!touching&&s>2&&s<r-2)scroll.smoothScrollTo(0,s<r*0.5f?0:Math.round(r));}

  WeatherPage(Context c,Host host,WeatherData.Place place,WeatherData.Units u){
    super(c);this.host=host;this.place=place;this.u=u;d=c.getResources().getDisplayMetrics().density;
    scroll=new BounceScroll(c);scroll.immediateEdgeReversal(true);scroll.setVerticalScrollBarEnabled(false);scroll.setClipToPadding(false);
    content=new Content(c);scroll.addView(content,new ScrollView.LayoutParams(-1,-2));
    addView(scroll,new LayoutParams(-1,-1));
    head=new Head(c);addView(head,new LayoutParams(-1,-1));
    scroll.setOnScrollChangeListener((v,x,y,ox,oy)->{onScrolled();removeCallbacks(settle);if(!touching)postDelayed(settle,110);});
    int hour=java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
    WeatherSky.describe(sky,2,40,System.currentTimeMillis(),place.lat,place.lon,hour>=7&&hour<18,0,0);
    head.texts();build();
  }

  @Override public boolean dispatchTouchEvent(MotionEvent event){
    int action=event.getActionMasked();
    if(action==MotionEvent.ACTION_DOWN){touching=true;removeCallbacks(settle);}
    boolean handled=super.dispatchTouchEvent(event);
    if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){touching=false;removeCallbacks(settle);postDelayed(settle,110);}
    return handled;
  }

  float expandedH(){return tempBase()+84;}
  float tempBase(){return place.here?172:150;}

  void insets(int t,int b){if(t==top&&b==bottom)return;top=t;bottom=b;build();}
  void setUnits(WeatherData.Units un){u=un;head.texts();build();}
  void fail(){if(f==null){failed=true;head.texts();}}

  void bind(WeatherData.Forecast fc){
    f=fc;failed=false;
    if(f!=null&&f.valid()){
      WeatherSky.describe(sky,f.code,f.cloud,System.currentTimeMillis(),place.lat,place.lon,f.day,f.wind,f.dir);
      host.skyChanged(this);
    }
    head.texts();build();
  }

  // ---------------- cards ----------------

  void build(){
    int sy=scroll.getScrollY();
    if(flow!=null)flow.setActive(false);flow=null;
    content.removeAllViews();cards.clear();
    Context c=getContext();int side=Math.round(16*d),gap=Math.round(10*d);
    content.setPadding(side,top+Math.round(expandedH()*d)+Math.round(6*d),side,bottom+Math.round(24*d));
    if(f!=null&&f.valid()){
      if(!f.limited){flow=new WeatherFlow(c,f,u,this);add(flow,gap);flow.setActive(timelineActive);}
      if(WeatherData.rainSoon(f))add(WeatherCards.nextHour(c,f,this),gap);
      WeatherCards.Hourly[] h=new WeatherCards.Hourly[1];
      add(WeatherCards.hourly(c,f,u,this,h),gap);
      add(WeatherCards.tenDay(c,f,u,this),gap);
      if(f.aqi>=0)add(WeatherCards.air(c,f,this),gap);
      if(!f.limited){
      pair(WeatherCards.uv(c,f,u,this),WeatherCards.sun(c,f,u,this),gap);
      add(WeatherCards.wind(c,f,u,this),gap);
      pair(WeatherCards.precipitation(c,f,u,this),WeatherCards.feelsLike(c,f,u,this),gap);
      pair(WeatherCards.humidity(c,f,u,this),WeatherCards.visibility(c,f,u,this),gap);
      pair(WeatherCards.pressure(c,f,u,this),averages(c),gap);
      }
      TextView credit=Glint.text(c,(f.limited?"National Weather Service · Hourly and daily forecast":"Weather data by Open-Meteo.com (CC BY 4.0)")+(f.fetched>0?" · Updated "+Today.ago(f.fetched):"")+"\nOnly a position rounded to about 10 km is sent.",12,520,0x80FFFFFF);
      credit.setGravity(Gravity.CENTER);credit.setLineSpacing(2*d,1);credit.setPadding(0,Math.round(8*d),0,0);
      content.addView(credit,new LinearLayout.LayoutParams(-1,-2));
    }
    scroll.post(()->{scroll.scrollTo(0,sy);onScrolled();});
  }
  void add(WeatherCards.Card k,int gap){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=gap;content.addView(k,lp);cards.add(k);WeatherCards.shade(k);}
  void pair(WeatherCards.Card a,WeatherCards.Card b,int gap){
    LinearLayout row=new LinearLayout(getContext());row.setClipChildren(false);
    LinearLayout.LayoutParams la=new LinearLayout.LayoutParams(0,-2,1);la.rightMargin=gap/2;row.addView(a,la);
    LinearLayout.LayoutParams lb=new LinearLayout.LayoutParams(0,-2,1);lb.leftMargin=gap-gap/2;row.addView(b,lb);
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=gap;content.addView(row,lp);cards.add(a);cards.add(b);WeatherCards.shade(row);
  }

  /** Averages: today's high against the coming ten days. */
  WeatherCards.Card averages(Context c){
    int t=f.today();int n=Math.min(10,f.days-t);float sum=0;for(int i=0;i<n;i++)sum+=f.dMax[t+i];float avg=n>0?sum/n:f.dMax[t];
    int diff=u.temp(f.dMax[t])-u.temp(avg);
    String value=(diff>0?"+":"")+diff+"°",sub=diff==0?"at the 10-day average":diff>0?"above 10-day average":"below 10-day average";
    String foot="Today's high is "+u.deg(f.dMax[t])+"; the 10-day average high is "+u.deg(avg)+".";
    return WeatherCards.small(c,WeatherIcons.G_CHART,"Averages",WeatherCards.body(c,value,sub,null,foot),this,WeatherCards.M_TEMP);
  }

  // ---------------- scrolling ----------------

  float range(){return (expandedH()-COMPACT_H)*d;}

  void onScrolled(){
    int s=scroll.getScrollY();float pull=content.getTranslationY();
    if(flow!=null)flow.visibleChanged();
    float r=range(),p=Math.max(0,Math.min(1,s/r));
    float limit=top+expandedH()*d+Math.max(0,s-r);   // in content coordinates
    content.clipLine(limit);
    for(WeatherCards.Card k:cards)k.limit(limit-k.offset);
    head.place(s,pull,p);
    if(Math.abs(p-progress)>0.0001f){progress=p;host.scrolled(this);}
  }

  final class Content extends LinearLayout {
    float clip;
    Content(Context c){super(c);setOrientation(VERTICAL);setClipChildren(false);}
    void clipLine(float y){if(y!=clip){clip=y;invalidate();}}
    @Override public void setTranslationY(float t){super.setTranslationY(t);onScrolled();}
    @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
      super.onLayout(changed,l,t,r,b);
      for(WeatherCards.Card k:cards){int o=0;View v=k;while(v!=null&&v!=this){o+=v.getTop();ViewParent vp=v.getParent();v=vp instanceof View?(View)vp:null;}k.offset=o;}
      onScrolled();
    }
    @Override protected void dispatchDraw(Canvas c){c.save();c.clipRect(0,clip,getWidth(),getHeight()+getHeight());super.dispatchDraw(c);c.restore();}
  }

  // ---------------- scrubbing (from the hourly strip, the 10-day list) ----------------

  @Override public void scrub(int hour,String label){
    if(f==null||!f.valid())return;
    head.scrubbed=true;head.temp=String.valueOf(u.temp(f.hTemp[hour]));head.cond=WeatherData.words(f.hCode[hour],f.hDay[hour]);head.hl=label;
    head.compact=u.deg(f.hTemp[hour])+" | "+head.cond;head.invalidate();
    WeatherSky.describe(sky,f.hCode[hour],f.hCloud[hour],f.ht[hour]+30*60_000L,place.lat,place.lon,f.hDay[hour],f.hWind[hour],f.hDir[hour]);
    host.skyChanged(this);
  }
  @Override public void endScrub(){
    head.texts();
    if(f!=null&&f.valid())WeatherSky.describe(sky,f.code,f.cloud,System.currentTimeMillis(),place.lat,place.lon,f.day,f.wind,f.dir);
    host.skyChanged(this);
  }
  @Override public void open(int day,int metric){if(f!=null&&f.valid())host.openDetail(this,day<0?f.today():day,metric);}

  // ---------------- the header ----------------

  final class Head extends View {
    final Paint title,sub,big,deg,condP,hlP,compactP;
    String titleText="",subText="",temp="",cond="",hl="",compact="";boolean scrubbed;
    float s,pull,p;
    Head(Context c){
      super(c);
      title=paint(c,34,430);sub=paint(c,13,640);sub.setLetterSpacing(0.06f);big=paint(c,104,200);deg=paint(c,104,200);
      condP=paint(c,20,560);hlP=paint(c,20,560);compactP=paint(c,20,560);
      for(Paint q:new Paint[]{title,sub,big,condP,hlP,compactP})q.setTextAlign(Paint.Align.CENTER);
      deg.setTextAlign(Paint.Align.LEFT);big.setLetterSpacing(-0.02f);
      setClickable(false);setFocusable(false);
    }
    Paint paint(Context c,float sp,int weight){
      Paint q=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.SUBPIXEL_TEXT_FLAG);q.setTypeface(Glint.inter(c));
      q.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,sp,c.getResources().getDisplayMetrics()));
      q.setFontVariationSettings("'wght' "+weight+", 'opsz' "+Math.round(Math.max(14,Math.min(32,sp*1.05f))));q.setFontFeatureSettings("'tnum', 'kern'");q.setColor(0xFFFFFFFF);
      q.setShadowLayer(sp>=40?7*getResources().getDisplayMetrics().density:4*getResources().getDisplayMetrics().density,0,getResources().getDisplayMetrics().density,sp>=40?0x40000000:0x4D000000);
      q.setShadowLayer(6*d,0,1*d,0x26000000);
      return q;
    }
    /** The resting texts for the current forecast. */
    void texts(){
      scrubbed=false;titleText=place.title();subText=place.here?(place.name.isEmpty()?"":(place.approx?place.name+" · approximate":place.name).toUpperCase(Locale.getDefault())):"";
      if(f!=null&&f.valid()){
        int t=f.today();temp=String.valueOf(u.temp(f.temp));cond=f.limited&&!f.summary.isEmpty()?f.summary:WeatherData.words(f.code,f.day);hl="H:"+u.deg(f.dMax[t])+"  L:"+u.deg(f.dMin[t]);compact=u.deg(f.temp)+" | "+cond;
        setContentDescription(titleText+(subText.isEmpty()?"":", "+place.name)+". "+temp+" degrees, "+cond+". High "+u.deg(f.dMax[t])+", low "+u.deg(f.dMin[t])+".");
      }else{temp="—";cond=failed?"Weather unavailable":"Updating…";hl=failed?"Try again shortly":"";compact=cond;setContentDescription(titleText+", "+cond);}
      invalidate();
    }
    void place(float scroll,float pullY,float prog){if(scroll==s&&pullY==pull&&prog==p)return;s=scroll;pull=pullY;p=prog;invalidate();}
    float smooth(float a,float b,float x){float t=Math.max(0,Math.min(1,(x-a)/(b-a)));return t*t*(3-2*t);}
    @Override protected void onDraw(Canvas c){
      float cx=getWidth()/2f,pullDown=Math.max(0,pull);
      float ty=top+(TITLE_E+(TITLE_C-TITLE_E)*p)*d+pullDown;
      c.drawText(titleText,cx,ty,title);
      float clipY=ty+8*d;
      if(!subText.isEmpty()){float a=1-smooth(0,0.3f,p);if(a>0.01f){sub.setAlpha((int)(255*a*0.85f));c.drawText(subText,cx,ty+22*d,sub);clipY=ty+8*d+22*d*a;}}
      float rise=s*0.7f;
      c.save();c.clipRect(0,clipY,getWidth(),getHeight());
      float aT=1-smooth(0,0.42f,p),aC=1-smooth(0.22f,0.72f,p),aH=1-smooth(0.1f,0.55f,p);
      if(aT>0.01f){
        float by=top+tempBase()*d-rise+pullDown;big.setAlpha((int)(255*aT));deg.setAlpha((int)(255*aT));
        c.drawText(temp,cx,by,big);
        if(!"—".equals(temp))c.drawText("°",cx+big.measureText(temp)/2f,by,deg);
      }
      if(aC>0.01f){condP.setAlpha((int)(255*aC*0.92f));c.drawText(cond,cx,top+(tempBase()+36)*d-rise+pullDown,condP);}
      if(aH>0.01f){hlP.setAlpha((int)(255*aH));c.drawText(hl,cx,top+(tempBase()+64)*d-rise+pullDown,hlP);}
      c.restore();
      float aK=smooth(0.72f,1f,p);
      if(aK>0.01f){compactP.setAlpha((int)(255*aK*0.85f));c.drawText(compact,cx,ty+31*d,compactP);}
    }
  }
}
