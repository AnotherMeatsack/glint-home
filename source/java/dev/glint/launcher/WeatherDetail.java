package dev.glint.launcher;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;

/**
 * The detail sheet: day chips across the top, a metric picker, a readout, and a 24-hour chart for the chosen day that
 * you scrub with a finger (crosshair, point and value bubble, a haptic tick per hour). Then the day's summary and a
 * short explanation of the metric. Slides up on a spring; drag the top down, tap the scrim or press Back to close.
 */
final class WeatherDetail extends FrameLayout {
  interface Host{void detailClosed();}

  static final String[] ABOUT={
    "The chart shows the forecast temperature through the day. The high and low are the warmest and coolest temperatures expected between midnight and midnight.",
    "Feels like combines the temperature with humidity, wind and sunshine to describe how warm or cold it is likely to feel. The faint line is the actual temperature.",
    "The bars show the chance of precipitation in each hour. Amounts are the liquid equivalent forecast for the day.",
    "Wind speed is the average over the hour, 10 m above the ground; the faint line shows gusts, brief bursts of stronger wind. Arrows point where the wind is heading.",
    "The UV index measures the strength of the sun's ultraviolet light. From 3 upward, shade, clothing and sunscreen help, especially around midday.",
    "Relative humidity compares the moisture in the air with the most it could hold at that temperature. The dew point is the temperature at which dew would form.",
    "Visibility is how far away objects can be clearly seen. Fog, haze, rain and snow reduce it.",
    "Pressure at sea level. Falling pressure often comes before unsettled weather; rising pressure usually brings calmer conditions."};

  final Host host;final float d;final View scrim;final LinearLayout sheet,top,body;final BounceScroll scroll;
  final TextView title,big,sub,caption,summary,about,aboutHead;final Chips chips;final LinearLayout metrics;final HorizontalScrollView metricScroll;final Chart chart;
  WeatherData.Forecast f;WeatherData.Units u;int day,metric;boolean open;int insetTop,insetBottom;
  float dragStart,dragDown;boolean dragging;VelocityTracker vt;final int slop;

  WeatherDetail(Context c,Host host){
    super(c);this.host=host;d=c.getResources().getDisplayMetrics().density;slop=ViewConfiguration.get(c).getScaledTouchSlop();
    setVisibility(GONE);
    scrim=new View(c);scrim.setBackgroundColor(0x80000000);scrim.setAlpha(0);scrim.setOnClickListener(v->close());addView(scrim,new LayoutParams(-1,-1));
    sheet=new LinearLayout(c);sheet.setOrientation(LinearLayout.VERTICAL);
    GradientDrawable bg=new GradientDrawable();bg.setColor(0xFF16181D);float r=14*d;bg.setCornerRadii(new float[]{r,r,r,r,0,0,0,0});sheet.setBackground(bg);
    sheet.setClickable(true);sheet.setClipToOutline(true);
    addView(sheet,new LayoutParams(-1,-1));

    top=new LinearLayout(c){
      @Override public boolean onInterceptTouchEvent(MotionEvent e){return dragIntercept(e);}
      @Override public boolean onTouchEvent(MotionEvent e){return drag(e);}
    };
    top.setOrientation(LinearLayout.VERTICAL);
    View grab=new View(c);GradientDrawable g=new GradientDrawable();g.setColor(0x59FFFFFF);g.setCornerRadius(3*d);grab.setBackground(g);
    LinearLayout.LayoutParams gl=new LinearLayout.LayoutParams(Math.round(36*d),Math.round(5*d));gl.gravity=Gravity.CENTER_HORIZONTAL;gl.topMargin=Math.round(6*d);top.addView(grab,gl);
    FrameLayout bar=new FrameLayout(c);
    title=Glint.text(c,"Conditions",17,640,Glint.INK);title.setGravity(Gravity.CENTER);bar.addView(title,new FrameLayout.LayoutParams(-1,Math.round(44*d)));
    ImageView x=new ImageView(c);x.setImageDrawable(Glyphs.make(c,"close",0xCCFFFFFF));int pp=Math.round(8*d);x.setPadding(pp,pp,pp,pp);
    GradientDrawable xb=new GradientDrawable();xb.setShape(GradientDrawable.OVAL);xb.setColor(0x26FFFFFF);x.setBackground(xb);x.setContentDescription("Close");x.setOnClickListener(v->close());StudioMotion.press(x);
    FrameLayout.LayoutParams xl=new FrameLayout.LayoutParams(Math.round(30*d),Math.round(30*d),Gravity.END|Gravity.CENTER_VERTICAL);xl.rightMargin=Math.round(16*d);bar.addView(x,xl);
    top.addView(bar,new LinearLayout.LayoutParams(-1,Math.round(44*d)));
    chips=new Chips(c);top.addView(chips,new LinearLayout.LayoutParams(-1,Math.round(62*d)));
    View hr=new View(c);hr.setBackgroundColor(0x1FFFFFFF);top.addView(hr,new LinearLayout.LayoutParams(-1,Math.max(1,Math.round(0.6f*d))));
    sheet.addView(top,new LinearLayout.LayoutParams(-1,-2));

    scroll=new BounceScroll(c);scroll.setVerticalScrollBarEnabled(false);
    body=new LinearLayout(c);body.setOrientation(LinearLayout.VERTICAL);body.setPadding(0,Math.round(12*d),0,Math.round(24*d));
    scroll.addView(body,new ScrollView.LayoutParams(-1,-2));
    sheet.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));

    metrics=new LinearLayout(c);metricScroll=new BounceHorizontal(c);metricScroll.setHorizontalScrollBarEnabled(false);metricScroll.setOverScrollMode(OVER_SCROLL_NEVER);
    metrics.setPadding(Math.round(16*d),0,Math.round(16*d),0);metricScroll.addView(metrics);
    for(int i=0;i<WeatherCards.METRICS.length;i++){
      final int m=i;TextView t=Glint.text(c,WeatherCards.METRICS[i],14,620,Glint.INK);t.setGravity(Gravity.CENTER);t.setPadding(Math.round(14*d),0,Math.round(14*d),0);
      t.setOnClickListener(v->{if(metric!=m){Haptics.tick(v);metric=m;refresh(true);}});StudioMotion.press(t);
      LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,Math.round(34*d));lp.rightMargin=Math.round(8*d);metrics.addView(t,lp);
    }
    body.addView(metricScroll,new LinearLayout.LayoutParams(-1,-2));

    LinearLayout read=new LinearLayout(c);read.setOrientation(LinearLayout.VERTICAL);read.setPadding(Math.round(20*d),Math.round(16*d),Math.round(20*d),Math.round(4*d));
    big=Glint.text(c,"",34,520,Glint.INK);Glint.numerals(big);big.setSingleLine();read.addView(big);
    sub=Glint.text(c,"",15,560,0xB3FFFFFF);sub.setSingleLine();sub.setEllipsize(TextUtils.TruncateAt.END);sub.setPadding(0,Math.round(4*d),0,0);read.addView(sub);
    caption=Glint.text(c,"",13,540,0x80FFFFFF);caption.setSingleLine();caption.setEllipsize(TextUtils.TruncateAt.END);caption.setPadding(0,Math.round(2*d),0,0);read.addView(caption);
    body.addView(read);

    chart=new Chart(c,this);body.addView(chart,new LinearLayout.LayoutParams(-1,Math.round(290*d)));

    LinearLayout sum=section(c,"Daily Summary");summary=Glint.text(c,"",15,500,Glint.INK);summary.setLineSpacing(3*d,1);sum.addView(summary);body.addView(sum,sectionLp());
    LinearLayout ab=section(c,"About");aboutHead=(TextView)ab.getChildAt(0);about=Glint.text(c,"",15,500,0xCCFFFFFF);about.setLineSpacing(3*d,1);ab.addView(about);body.addView(ab,sectionLp());
  }

  LinearLayout section(Context c,String head){
    LinearLayout l=new LinearLayout(c);l.setOrientation(LinearLayout.VERTICAL);int p=Math.round(16*d);l.setPadding(p,Math.round(12*d),p,Math.round(14*d));
    GradientDrawable b=new GradientDrawable();b.setColor(0xFF22252C);b.setCornerRadius(14*d);l.setBackground(b);
    TextView h=Glint.text(c,head,17,660,Glint.INK);h.setPadding(0,0,0,Math.round(8*d));l.addView(h);return l;
  }
  LinearLayout.LayoutParams sectionLp(){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);int m=Math.round(16*d);lp.setMargins(m,Math.round(16*d),m,0);return lp;}

  void insets(int t,int b){insetTop=t;insetBottom=b;LayoutParams lp=(LayoutParams)sheet.getLayoutParams();lp.topMargin=t+Math.round(10*d);sheet.setLayoutParams(lp);body.setPadding(0,Math.round(12*d),0,Math.round(24*d)+b);}

  void show(WeatherData.Forecast fc,WeatherData.Units un,int dy,int m){
    f=fc;u=un;day=Math.max(fc.today(),Math.min(fc.days-1,dy));metric=m;open=true;
    setVisibility(VISIBLE);bringToFront();refresh(false);scroll.scrollTo(0,0);
    float h=sheet.getHeight()>0?sheet.getHeight():getRootView().getHeight();
    Spring.on(sheet,Spring.Y).snapQuiet(h);Spring.to(sheet,Spring.Y,0,new float[]{0.42f,0.9f});
    Spring.on(scrim,Spring.ALPHA).snapQuiet(0);Spring.to(scrim,Spring.ALPHA,1,Spring.STANDARD);
    metricScroll.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener(){
      @Override public boolean onPreDraw(){metricScroll.getViewTreeObserver().removeOnPreDrawListener(this);metricScroll.scrollTo(Math.max(0,metrics.getChildAt(metric).getLeft()-Math.round(16*d)),0);return true;}
    });
    sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED);
  }
  void close(){
    if(!open)return;open=false;
    float h=sheet.getHeight();
    Spring.on(sheet,Spring.Y).tune(new float[]{0.36f,1f}).to(h,()->{if(!open){setVisibility(GONE);host.detailClosed();}});
    Spring.to(scrim,Spring.ALPHA,0,Spring.STANDARD);
  }
  void setUnits(WeatherData.Units un){u=un;if(open)refresh(false);}

  void refresh(boolean animate){
    title.setText(WeatherCards.METRICS[metric]);
    for(int i=0;i<metrics.getChildCount();i++){TextView t=(TextView)metrics.getChildAt(i);GradientDrawable b=new GradientDrawable();b.setCornerRadius(17*d);b.setColor(i==metric?0x40FFFFFF:0x14FFFFFF);t.setBackground(b);t.setTextColor(i==metric?Glint.INK:0xB3FFFFFF);t.setSelected(i==metric);}
    chips.invalidate();
    chart.set(f,u,day,metric);
    resting();
    summary.setText(WeatherData.daySummary(f,day,u));
    aboutHead.setText("About "+(metric==WeatherCards.M_TEMP?"Temperature":WeatherCards.METRICS[metric]));about.setText(ABOUT[metric]);
    if(animate&&StudioMotion.enabled(getContext())){chart.setAlpha(0.3f);Spring.to(chart,Spring.ALPHA,1,Spring.SNAPPY);}
  }

  /** The readout when not scrubbing: now (today) or the day's figures. */
  void resting(){
    boolean today=day==f.today();int b=day*24,e=Math.min(f.n,b+24);
    float avgHum=0,avgVis=0,maxWind=0,maxGust=0,maxFeels=-999,minFeels=999;for(int h=b;h<e;h++){avgHum+=f.hHum[h];avgVis+=f.hVis[h];maxWind=Math.max(maxWind,f.hWind[h]);maxGust=Math.max(maxGust,f.hGust[h]);maxFeels=Math.max(maxFeels,f.hFeels[h]);minFeels=Math.min(minFeels,f.hFeels[h]);}
    int cnt=Math.max(1,e-b);avgHum/=cnt;avgVis/=cnt;
    String hl="H:"+u.deg(f.dMax[day])+"  L:"+u.deg(f.dMin[day]),when=today?"Now":f.dayName(day);
    switch(metric){
      case WeatherCards.M_TEMP:big.setText(today?u.deg(f.temp):u.deg(f.dMax[day]));sub.setText(hl);caption.setText(WeatherData.words(today?f.code:f.dCode[day],today?f.day:true));break;
      case WeatherCards.M_FEELS:big.setText(today?u.deg(f.feels):u.deg(maxFeels));sub.setText(today?"Actual: "+u.deg(f.temp):"H:"+u.deg(maxFeels)+"  L:"+u.deg(minFeels));caption.setText(when);break;
      case WeatherCards.M_PRECIP:big.setText(Math.round(f.dPop[day])+"%");sub.setText("Chance "+(today?"today":"on "+f.dayName(day)));caption.setText(u.precip(f.dPrecip[day])+" total");break;
      case WeatherCards.M_WIND:big.setText(today?u.windText(f.wind):u.windText(maxWind));sub.setText("Gusts: "+(today?u.windText(f.gust):u.windText(maxGust)));caption.setText(today?Math.round(f.dir)+"° "+WeatherData.compass(f.dir):"Strongest of the day");break;
      case WeatherCards.M_UV:{float v=today?f.uv:f.dUv[day];big.setText(String.valueOf(Math.round(v)));sub.setText(WeatherData.uvLevel(v));caption.setText(today?"Now · peak "+Math.round(f.dUv[day]):"Peak for the day");break;}
      case WeatherCards.M_HUM:big.setText(Math.round(today?f.hum:avgHum)+"%");sub.setText("Dew point: "+u.deg(today?f.dew:f.hDew[Math.min(f.n-1,b+14)]));caption.setText(today?"Now":"Daily average");break;
      case WeatherCards.M_VIS:big.setText(u.vis(today?f.vis:avgVis));sub.setText(today?"Now":"Daily average");caption.setText("");break;
      default:big.setText(u.pressure(today?f.pres:f.hPres[Math.min(f.n-1,b+12)])+" "+u.presUnit());sub.setText(today?"Now":"Midday");caption.setText("");
    }
  }

  void scrubbed(int i){
    if(i<0){resting();return;}
    big.setText(chart.valText[i]);sub.setText(chart.timeText[i]);caption.setText(chart.subText[i]);
  }

  // ---------------- drag the top down to close ----------------

  boolean dragIntercept(MotionEvent e){
    switch(e.getActionMasked()){
      case MotionEvent.ACTION_DOWN:dragStart=e.getRawY();dragging=false;if(vt!=null)vt.recycle();vt=VelocityTracker.obtain();vt.addMovement(e);return false;
      case MotionEvent.ACTION_MOVE:if(vt!=null)vt.addMovement(e);if(e.getRawY()-dragStart>slop*1.5f){dragging=true;return true;}return false;
    }
    return false;
  }
  boolean drag(MotionEvent e){
    if(vt==null)vt=VelocityTracker.obtain();vt.addMovement(e);
    switch(e.getActionMasked()){
      case MotionEvent.ACTION_DOWN:dragStart=e.getRawY();return true;
      case MotionEvent.ACTION_MOVE:{float dy=Math.max(0,e.getRawY()-dragStart);Spring.on(sheet,Spring.Y).snapQuiet(dy);scrim.setAlpha(Math.max(0,1-dy/Math.max(1,sheet.getHeight())));return true;}
      case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:{
        vt.computeCurrentVelocity(1000);float v=vt.getYVelocity();vt.recycle();vt=null;
        float dy=sheet.getTranslationY();
        if(dy>sheet.getHeight()*0.25f||v>1200*d)close();
        else{Spring.on(sheet,Spring.Y).tune(Spring.RELEASE).to(0);Spring.to(scrim,Spring.ALPHA,1,Spring.STANDARD);}
        dragging=false;return true;
      }
    }
    return true;
  }

  // ---------------- day chips ----------------

  final class Chips extends View {
    final Paint letter,num,numSel,sel;
    Chips(Context c){
      super(c);letter=WeatherCards.ink(c,11.5f,640,0x99FFFFFF);num=WeatherCards.ink(c,17,600,Glint.INK);numSel=WeatherCards.ink(c,17,680,0xFF000000);sel=WeatherCards.fill(0xFFFFFFFF);
      letter.setTextAlign(Paint.Align.CENTER);num.setTextAlign(Paint.Align.CENTER);numSel.setTextAlign(Paint.Align.CENTER);setClickable(true);
    }
    int count(){return f==null?0:Math.min(10,f.days-f.today());}
    @Override protected void onDraw(Canvas c){
      int n=count();if(n==0)return;float pad=12*d,cw=(getWidth()-2*pad)/n;
      for(int i=0;i<n;i++){
        int dd=f.today()+i;float cx=pad+cw*(i+0.5f);
        c.drawText(WeatherData.DOW_LETTER[f.dDow[dd]],cx,16*d,letter);
        boolean s=dd==day;if(s)c.drawCircle(cx,39*d,16*d,sel);
        c.drawText(DAYS[f.dDom[dd]],cx,45*d,s?numSel:num);
      }
    }
    @Override public boolean onTouchEvent(MotionEvent e){
      if(e.getActionMasked()==MotionEvent.ACTION_UP){int n=count();if(n>0){float pad=12*d,cw=(getWidth()-2*pad)/n;int i=Math.max(0,Math.min(n-1,(int)((e.getX()-pad)/cw)));int dd=f.today()+i;if(dd!=day){day=dd;Haptics.tick(this);refresh(true);}}}
      return true;
    }
  }
  static final String[] DAYS=new String[32];
  static{for(int i=0;i<32;i++)DAYS[i]=String.valueOf(i);}

  // ---------------- the chart ----------------

  static final class Chart extends View {
    final WeatherDetail owner;final float d;
    int n;final float[] v=new float[24],v2=new float[24],vc=new float[24],dirs=new float[24];final int[] codes=new int[24];final boolean[] days=new boolean[24];
    boolean hasV2,bars,icons,arrows;int mode;float lo,hi,nowX=-1;int hiIdx=-1,loIdx=-1;int color;
    final String[] valText=new String[24],timeText=new String[24],subText=new String[24];
    String[] yLabels=new String[0];float[] yVals=new float[0];String[] xLabels=new String[4];
    final Path line=new Path(),line2=new Path(),area=new Path();
    final Paint lineP,line2P,areaP,grid,axis,barP,cross,dotP,ringP,bubble,bubbleText,bubbleSub,hlP,arrowP;
    final RectF rr=new RectF();int scrub=-1;float scrubX;
    static final String H="H";

    Chart(Context c,WeatherDetail owner){
      super(c);this.owner=owner;d=c.getResources().getDisplayMetrics().density;
      lineP=WeatherCards.stroke(c,3,0xFFFFFFFF);line2P=WeatherCards.stroke(c,2,0x4DFFFFFF);areaP=new Paint(Paint.ANTI_ALIAS_FLAG);
      grid=WeatherCards.stroke(c,1,0x1FFFFFFF);axis=WeatherCards.ink(c,11.5f,600,0x8CFFFFFF);barP=WeatherCards.fill(WeatherIcons.POP_BLUE);
      cross=WeatherCards.stroke(c,1.5f,0xCCFFFFFF);dotP=WeatherCards.fill(0xFFFFFFFF);ringP=WeatherCards.stroke(c,2.5f,0xFF16181D);
      bubble=WeatherCards.fill(0xFF2C3038);bubbleText=WeatherCards.ink(c,14,680,Glint.INK);bubbleSub=WeatherCards.ink(c,11.5f,600,0xB3FFFFFF);
      bubbleText.setTextAlign(Paint.Align.CENTER);bubbleSub.setTextAlign(Paint.Align.CENTER);hlP=WeatherCards.ink(c,12,720,0xCCFFFFFF);hlP.setTextAlign(Paint.Align.CENTER);
      arrowP=WeatherCards.stroke(c,1.8f,0xCCFFFFFF);
      setClickable(true);
    }
    float left(){return 16*d;}float right(){return getWidth()-46*d;}float top(){return 40*d;}float bottom(){return getHeight()-30*d;}
    float x(float i){return left()+(right()-left())*i/23f;}
    float y(float val){return bottom()-(bottom()-top())*(val-lo)/Math.max(0.0001f,hi-lo);}

    void set(WeatherData.Forecast f,WeatherData.Units u,int day,int metric){
      int b=day*24;n=Math.max(0,Math.min(24,f.n-b));hasV2=false;bars=false;icons=false;arrows=false;mode=0;color=0xFFFFFFFF;hiIdx=loIdx=-1;
      float mn=Float.MAX_VALUE,mx=-Float.MAX_VALUE;
      for(int i=0;i<n;i++){
        int h=b+i;codes[i]=f.hCode[h];days[i]=f.hDay[h];dirs[i]=f.hDir[h];timeText[i]=(day==f.today()&&h==f.nowHour()?"Now · ":"")+u.hourWords(f.hHour[h]);
        switch(metric){
          case WeatherCards.M_TEMP:v[i]=u.tempValue(f.hTemp[h]);vc[i]=f.hTemp[h];valText[i]=u.deg(f.hTemp[h]);subText[i]=WeatherData.words(f.hCode[h],f.hDay[h]);break;
          case WeatherCards.M_FEELS:v[i]=u.tempValue(f.hFeels[h]);vc[i]=f.hFeels[h];v2[i]=u.tempValue(f.hTemp[h]);valText[i]=u.deg(f.hFeels[h]);subText[i]="Actual: "+u.deg(f.hTemp[h]);break;
          case WeatherCards.M_PRECIP:v[i]=f.hPop[h];valText[i]=Math.round(f.hPop[h])+"%";subText[i]=u.precip(f.hPrecip[h])+" · "+WeatherData.words(f.hCode[h],f.hDay[h]);break;
          case WeatherCards.M_WIND:v[i]=u.wind(f.hWind[h]);v2[i]=u.wind(f.hGust[h]);valText[i]=u.windText(f.hWind[h]);subText[i]="Gusts "+u.windText(f.hGust[h])+" · from "+WeatherData.compass(f.hDir[h]);break;
          case WeatherCards.M_UV:v[i]=f.hUv[h];valText[i]=String.valueOf(Math.round(f.hUv[h]));subText[i]=WeatherData.uvLevel(f.hUv[h]);break;
          case WeatherCards.M_HUM:v[i]=f.hHum[h];valText[i]=Math.round(f.hHum[h])+"%";subText[i]="Dew point "+u.deg(f.hDew[h]);break;
          case WeatherCards.M_VIS:v[i]=u.visValue(f.hVis[h]);valText[i]=u.vis(f.hVis[h]);subText[i]=WeatherData.words(f.hCode[h],f.hDay[h]);break;
          default:v[i]=u.presValue(f.hPres[h]);valText[i]=u.pressure(f.hPres[h])+" "+u.presUnit();subText[i]="";
        }
        mn=Math.min(mn,v[i]);mx=Math.max(mx,v[i]);if(metric==WeatherCards.M_FEELS||metric==WeatherCards.M_WIND){mn=Math.min(mn,v2[i]);mx=Math.max(mx,v2[i]);}
      }
      if(n==0){invalidate();return;}
      float step;
      switch(metric){
        case WeatherCards.M_TEMP:case WeatherCards.M_FEELS:
          mode=1;icons=metric==WeatherCards.M_TEMP;hasV2=metric==WeatherCards.M_FEELS;step=nice((mx-mn+4)/4f);lo=(float)Math.floor((mn-2)/step)*step;hi=(float)Math.ceil((mx+2)/step)*step;
          for(int i=0;i<n;i++){if(hiIdx<0||v[i]>v[hiIdx])hiIdx=i;if(loIdx<0||v[i]<v[loIdx])loIdx=i;}break;
        case WeatherCards.M_PRECIP:bars=true;lo=0;hi=100;step=25;break;
        case WeatherCards.M_WIND:arrows=true;hasV2=true;lo=0;step=nice(Math.max(4,mx)/4f);hi=(float)Math.ceil(mx*1.1f/step)*step;if(hi<=0)hi=step;break;
        case WeatherCards.M_UV:mode=2;lo=0;step=2;hi=Math.max(12,(float)Math.ceil((mx+1)/2)*2);break;
        case WeatherCards.M_HUM:lo=0;hi=100;step=25;color=0xFF7FD3FF;break;
        case WeatherCards.M_VIS:lo=0;step=nice(Math.max(1,mx)/4f);hi=(float)Math.ceil(mx*1.05f/step)*step;if(hi<=0)hi=step;break;
        default:step=nice(Math.max(u.imperial?0.2f:6f,mx-mn)/4f);lo=(float)Math.floor(mn/step)*step-step;hi=(float)Math.ceil(mx/step)*step+step;
      }
      int count=(int)Math.round((hi-lo)/step)+1;if(count>8){step*=2;count=(int)Math.round((hi-lo)/step)+1;}
      yVals=new float[count];yLabels=new String[count];
      for(int i=0;i<count;i++){float val=lo+step*i;yVals[i]=val;yLabels[i]=label(metric,val,u,step);}
      for(int i=0;i<4;i++)xLabels[i]=u.hour(i*6);
      nowX=-1;if(day==f.today()){long t0=f.ht[b];float frac=(System.currentTimeMillis()-t0)/(float)WeatherData.HOUR;if(frac>=0&&frac<=23)nowX=frac;}
      scrub=-1;rebuild();invalidate();
      setContentDescription(WeatherCards.METRICS[metric]+" chart for "+f.dayName(day)+". Touch and drag to read each hour.");
    }
    static float nice(float raw){if(raw<=0)return 1;double e=Math.pow(10,Math.floor(Math.log10(raw)));double m=raw/e;double s=m<=1?1:m<=2?2:m<=2.5?2.5:m<=5?5:10;return (float)(s*e);}
    static String label(int metric,float v,WeatherData.Units u,float step){
      switch(metric){
        case WeatherCards.M_TEMP:case WeatherCards.M_FEELS:return Math.round(v)+"°";
        case WeatherCards.M_PRECIP:case WeatherCards.M_HUM:return Math.round(v)+"%";
        case WeatherCards.M_PRES:return step<1?String.format(java.util.Locale.US,"%.1f",v):String.valueOf(Math.round(v));
        default:return step<1?String.format(java.util.Locale.US,"%.1f",v):String.valueOf(Math.round(v));
      }
    }
    @Override protected void onSizeChanged(int w,int h,int ow,int oh){rebuild();}
    void rebuild(){
      line.reset();line2.reset();area.reset();if(n==0||getWidth()==0)return;
      curve(line,v);if(hasV2)curve(line2,v2);
      area.addPath(line);area.lineTo(x(n-1),bottom());area.lineTo(x(0),bottom());area.close();
      float t=top(),b=bottom();
      if(mode==1){
        int[] cols=new int[6];float[] pos=new float[6];
        for(int i=0;i<6;i++){float val=hi-(hi-lo)*i/5f;pos[i]=i/5f;cols[i]=WeatherIcons.tempColor(owner.u.f?(val-32)*5f/9f:val);}
        lineP.setShader(new LinearGradient(0,t,0,b,cols,pos,Shader.TileMode.CLAMP));
        areaP.setShader(new LinearGradient(0,t,0,b,new int[]{(cols[1]&0x00FFFFFF)|0x59000000,(cols[4]&0x00FFFFFF)|0x05000000},null,Shader.TileMode.CLAMP));
      }else if(mode==2){
        int[] cols=new int[5];float[] pos=new float[5];
        for(int i=0;i<5;i++){float val=hi-(hi-lo)*i/4f;pos[i]=i/4f;float k=Math.min(1,val/11f);cols[i]=uvColor(k);}
        lineP.setShader(new LinearGradient(0,t,0,b,cols,pos,Shader.TileMode.CLAMP));
        areaP.setShader(new LinearGradient(0,t,0,b,new int[]{0x4DF3E04A,0x0555D36B},null,Shader.TileMode.CLAMP));
      }else{
        lineP.setShader(null);lineP.setColor(color);
        areaP.setShader(new LinearGradient(0,t,0,b,new int[]{(color&0x00FFFFFF)|0x47000000,(color&0x00FFFFFF)|0x03000000},null,Shader.TileMode.CLAMP));
      }
    }
    static int uvColor(float k){int[] c=WeatherIcons.UV_COLORS;float p=k*(c.length-1);int i=Math.min(c.length-2,(int)p);return WeatherIcons.mix(c[i],c[i+1],p-i);}
    /** Catmull–Rom through the points, as cubic Béziers (smooth, passes through every hour). */
    void curve(Path p,float[] vals){
      p.moveTo(x(0),y(vals[0]));
      for(int i=0;i<n-1;i++){
        float x0=x(Math.max(0,i-1)),y0=y(vals[Math.max(0,i-1)]),x1=x(i),y1=y(vals[i]),x2=x(i+1),y2=y(vals[i+1]),x3=x(Math.min(n-1,i+2)),y3=y(vals[Math.min(n-1,i+2)]);
        p.cubicTo(x1+(x2-x0)/6f,y1+(y2-y0)/6f,x2-(x3-x1)/6f,y2-(y3-y1)/6f,x2,y2);
      }
    }
    float valueAt(float fi){int i=(int)Math.floor(fi);if(i>=n-1)return v[n-1];float t=fi-i;return v[i]+(v[i+1]-v[i])*t;}

    @Override protected void onDraw(Canvas c){
      if(n==0)return;
      float L=left(),R=right(),T=top(),B=bottom();
      for(int i=0;i<yVals.length;i++){float yy=y(yVals[i]);c.drawLine(L,yy,R,yy,grid);axis.setTextAlign(Paint.Align.LEFT);c.drawText(yLabels[i],R+8*d,yy+4*d,axis);}
      for(int i=0;i<4;i++){float xx=x(i*6);c.drawLine(xx,T,xx,B,grid);axis.setTextAlign(Paint.Align.LEFT);c.drawText(xLabels[i],xx+3*d,getHeight()-10*d,axis);}
      if(icons)for(int i=1;i<n;i+=3)WeatherIcons.draw(c,codes[i],days[i],x(i),20*d,18*d);
      if(arrows)for(int i=1;i<n;i+=3){c.save();c.translate(x(i),20*d);c.rotate(dirs[i]+180);c.drawLine(0,7*d,0,-7*d,arrowP);c.drawLine(-4*d,-3*d,0,-7*d,arrowP);c.drawLine(4*d,-3*d,0,-7*d,arrowP);c.restore();}
      if(bars){
        float slot=(R-L)/24f,bw=slot*0.62f;
        for(int i=0;i<n;i++){float cx=L+slot*(i+0.5f),top=y(v[i]);if(v[i]<=0)continue;barP.setAlpha(nowX>=0&&i<Math.floor(nowX)?110:255);if(scrub>=0&&i!=scrub)barP.setAlpha(120);rr.set(cx-bw/2,top,cx+bw/2,B);c.drawRoundRect(rr,bw/2,bw/2,barP);}
        barP.setAlpha(255);
      }else{
        c.drawPath(area,areaP);
        if(hasV2)c.drawPath(line2,line2P);
        if(nowX>0){
          float nx=x(nowX);
          c.save();c.clipRect(0,0,nx,getHeight());lineP.setAlpha(110);c.drawPath(line,lineP);c.restore();
          c.save();c.clipRect(nx,0,getWidth(),getHeight());lineP.setAlpha(255);c.drawPath(line,lineP);c.restore();
        }else{lineP.setAlpha(255);c.drawPath(line,lineP);}
        if(hiIdx>=0&&scrub<0){c.drawText(H,x(hiIdx),y(v[hiIdx])-10*d,hlP);c.drawText(L_,x(loIdx),y(v[loIdx])+20*d,hlP);}
        if(nowX>=0&&scrub<0){float nx=x(nowX),ny=y(valueAt(nowX));c.drawCircle(nx,ny,6*d,ringP);c.drawCircle(nx,ny,5*d,dotP);}
      }
      if(scrub>=0){
        float sx=bars?L+(R-L)/24f*(scrub+0.5f):x(scrub),sy=y(v[scrub]);
        c.drawLine(sx,T-4*d,sx,B,cross);
        if(!bars){c.drawCircle(sx,sy,6.5f*d,ringP);c.drawCircle(sx,sy,5.5f*d,dotP);}
        String a=valText[scrub],b=timeText[scrub];float bw=Math.max(bubbleText.measureText(a),bubbleSub.measureText(b))+20*d;
        float bx=Math.max(bw/2,Math.min(getWidth()-bw/2,sx));rr.set(bx-bw/2,0,bx+bw/2,34*d);c.drawRoundRect(rr,9*d,9*d,bubble);
        c.drawText(a,bx,15*d,bubbleText);c.drawText(b,bx,29*d,bubbleSub);
      }
    }
    static final String L_="L";

    @Override public boolean onTouchEvent(MotionEvent e){
      if(n==0)return false;
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN:getParent().requestDisallowInterceptTouchEvent(true);Haptics.pick(this);at(e.getX());return true;
        case MotionEvent.ACTION_MOVE:at(e.getX());return true;
        case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:scrub=-1;owner.scrubbed(-1);invalidate();return true;
      }
      return true;
    }
    void at(float px){
      float L=left(),R=right();int i=bars?(int)((px-L)/((R-L)/24f)):Math.round((px-L)/(R-L)*23);i=Math.max(0,Math.min(n-1,i));
      if(i!=scrub){if(scrub>=0)Haptics.tick(this);scrub=i;owner.scrubbed(i);invalidate();}
    }
  }
}
