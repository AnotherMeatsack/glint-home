package dev.glint.launcher;

import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;
import java.util.Locale;

/**
 * The Weather app's cards: a translucent dark card whose header sticks and collapses under the page's compact header,
 * the hourly strip and the 10-day list (both scrubbable with press-and-drag), next-hour precipitation, and the small
 * and wide detail cards. Every drawn view prepares its strings, paths and shaders when bound or resized; onDraw only
 * draws.
 */
final class WeatherCards {
  private WeatherCards(){}

  static final int M_TEMP=0,M_FEELS=1,M_PRECIP=2,M_WIND=3,M_UV=4,M_HUM=5,M_VIS=6,M_PRES=7;
  static final String[] METRICS={"Conditions","Feels Like","Precipitation","Wind","UV Index","Humidity","Visibility","Pressure"};
  static final int[] METRIC_GLYPHS={WeatherIcons.G_THERMO,WeatherIcons.G_THERMO,WeatherIcons.G_UMBRELLA,WeatherIcons.G_WIND,WeatherIcons.G_SUN,WeatherIcons.G_HUMIDITY,WeatherIcons.G_EYE,WeatherIcons.G_GAUGE};
  static final int CARD_FILL=0x4D0B1526,LABEL=0x99FFFFFF,HAIR=0x29FFFFFF,TRACK=0x47000000;

  /** Where cards report scrubbing and taps (the page). {@code day} −1 means today. */
  interface Sink{void scrub(int hour,String label);void endScrub();void open(int day,int metric);}

  static float dp(Context c,float v){return v*c.getResources().getDisplayMetrics().density;}
  static Paint ink(Context c,float sp,int weight,int color){
    Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.SUBPIXEL_TEXT_FLAG);p.setTypeface(Glint.inter(c));
    p.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,sp,c.getResources().getDisplayMetrics()));
    p.setFontVariationSettings(Glint.axes(sp,weight));p.setFontFeatureSettings("'tnum', 'kern'");p.setColor(color);
    p.setShadowLayer(dp(c,3),0,dp(c,0.6f),0x38000000);   // keeps white text readable over a bright sky
    return p;
  }
  static Paint stroke(Context c,float wDp,int color){Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(dp(c,wDp));p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);p.setColor(color);return p;}
  /** Gives every label inside a card the same soft shadow as the drawn text. */
  static void shade(View v){
    if(v instanceof TextView){TextView t=(TextView)v;t.setShadowLayer(dp(v.getContext(),3),0,dp(v.getContext(),0.6f),0x38000000);}
    else if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++)shade(g.getChildAt(i));}
  }
  static Paint fill(int color){Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);p.setColor(color);return p;}
  static Paint glyphPaint(int color){Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);p.setColor(color);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);return p;}

  // ==========================================================================================
  // Card: translucent rounded glass with a sticky, collapsing header
  // ==========================================================================================

  static class Card extends LinearLayout {
    final Paint bg=fill(CARD_FILL),rim=new Paint(Paint.ANTI_ALIAS_FLAG);final RectF r=new RectF();final float radius;
    View header;boolean square;float stick,clipTop;int offset;
    Card(Context c){
      super(c);setOrientation(VERTICAL);setWillNotDraw(false);radius=dp(c,16);
      rim.setStyle(Paint.Style.STROKE);rim.setStrokeWidth(Math.max(1,dp(c,0.6f)));rim.setColor(0x17FFFFFF);
    }
    Card head(View h){header=h;addView(h,0,new LayoutParams(-1,-2));return this;}
    Card body(View b,boolean grow){addView(b,new LayoutParams(-1,grow?0:-2,grow?1:0));return this;}
    @Override protected void onMeasure(int ws,int hs){
      if(square){int w=MeasureSpec.getSize(ws);super.onMeasure(ws,MeasureSpec.makeMeasureSpec(w,MeasureSpec.EXACTLY));}else super.onMeasure(ws,hs);
    }
    /** {@code lim}: how far the page's header edge reaches into this card (px from its top). */
    void limit(float lim){
      int h=getHeight();float hh=header==null?0:header.getHeight();
      float s=Math.max(0,Math.min(lim,h-hh)),clip=Math.max(0,Math.min(lim,h));
      if(s==stick&&clip==clipTop)return;
      stick=s;clipTop=clip;
      if(header!=null){header.setTranslationY(s);header.setAlpha(hh<=0?1:Math.max(0,Math.min(1,(h-lim)/hh)));}
      invalidate();
    }
    @Override protected void dispatchDraw(Canvas c){
      int w=getWidth(),h=getHeight();if(clipTop>=h)return;
      c.save();if(clipTop>0)c.clipRect(0,clipTop,w,h);
      r.set(0,stick,w,h);c.drawRoundRect(r,radius,radius,bg);
      float i=rim.getStrokeWidth()/2;r.inset(i,i);c.drawRoundRect(r,radius-i,radius-i,rim);
      super.dispatchDraw(c);c.restore();
    }
    @Override protected boolean drawChild(Canvas c,View child,long t){
      if(child==header||stick<=0)return super.drawChild(c,child,t);
      c.save();c.clipRect(0,stick+(header==null?0:header.getHeight()),getWidth(),getHeight());boolean b=super.drawChild(c,child,t);c.restore();return b;
    }
    @Override public boolean dispatchTouchEvent(MotionEvent e){
      if(e.getActionMasked()==MotionEvent.ACTION_DOWN&&e.getY()<clipTop)return false;
      return super.dispatchTouchEvent(e);
    }
  }

  /** Small caps title with a glyph, like the system's card headers. */
  static final class Header extends View {
    final Paint text,glyphP,line;final String title;final int glyph;final boolean sep;final float d;
    Header(Context c,int glyph,String title,boolean separator){
      super(c);d=dp(c,1);this.glyph=glyph;this.title=title.toUpperCase(Locale.US);sep=separator;
      text=ink(c,12.5f,620,LABEL);text.setLetterSpacing(0.035f);glyphP=glyphPaint(LABEL);line=fill(HAIR);
      setContentDescription(title);
    }
    @Override protected void onMeasure(int ws,int hs){setMeasuredDimension(MeasureSpec.getSize(ws),Math.round(36*d));}
    @Override protected void onDraw(Canvas c){
      float gs=14*d,cy=getHeight()/2f+d;
      WeatherIcons.glyph(c,glyph,16*d,cy-gs/2,gs,glyphP);
      c.drawText(title,16*d+gs+6*d,cy+text.getTextSize()*0.36f,text);
      if(sep)c.drawRect(16*d,getHeight()-Math.max(1,0.6f*d),getWidth()-16*d,getHeight(),line);
    }
  }

  /** The hourly card's header: the day's summary sentence, with a hairline under it. */
  static final class Sentence extends TextView {
    final Paint line=fill(HAIR);final float d;
    Sentence(Context c,String s){
      super(c);d=dp(c,1);setText(s);Glint.style(this,15,520,Glint.INK);setLineSpacing(2*d,1);
      int p=Math.round(16*d);setPadding(p,Math.round(12*d),p,Math.round(12*d));
    }
    @Override protected void onDraw(Canvas c){super.onDraw(c);c.drawRect(16*d,getHeight()-Math.max(1,0.6f*d),getWidth()-16*d,getHeight(),line);}
  }

  // ==========================================================================================
  // Hourly: a horizontal strip; press and hold, then drag, to scrub through the hours
  // ==========================================================================================

  static final class Hourly extends BounceHorizontal {
    final Row row;final Sink sink;final int slop;final float d;
    boolean scrubbing,moved;float downX,downY,lastX;
    final Runnable arm=this::beginScrub;
    final Runnable edge=new Runnable(){@Override public void run(){autoScroll();}};

    Hourly(Context c,Sink s){
      super(c);sink=s;d=dp(c,1);slop=ViewConfiguration.get(c).getScaledTouchSlop();
      setHorizontalScrollBarEnabled(false);setOverScrollMode(OVER_SCROLL_NEVER);
      row=new Row(c);addView(row,new FrameLayout.LayoutParams(-2,-2));
    }
    void bind(WeatherData.Forecast f,WeatherData.Units u){row.bind(f,u);scrollTo(0,0);}

    @Override public boolean dispatchTouchEvent(MotionEvent e){
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN:downX=e.getX();downY=e.getY();lastX=downX;moved=false;scrubbing=false;removeCallbacks(arm);postDelayed(arm,240);break;
        case MotionEvent.ACTION_MOVE:
          lastX=e.getX();
          if(scrubbing){scrubAt(lastX);return true;}
          if(!moved&&Math.hypot(e.getX()-downX,e.getY()-downY)>slop){moved=true;removeCallbacks(arm);}
          break;
        case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:
          removeCallbacks(arm);
          if(scrubbing){finishScrub();return true;}
          break;
      }
      return super.dispatchTouchEvent(e);
    }
    void beginScrub(){
      if(moved||row.count==0)return;
      scrubbing=true;getParent().requestDisallowInterceptTouchEvent(true);
      long now=SystemClock.uptimeMillis();MotionEvent cancel=MotionEvent.obtain(now,now,MotionEvent.ACTION_CANCEL,downX,downY,0);super.dispatchTouchEvent(cancel);cancel.recycle();
      Haptics.pick(this);row.scrubItem=-1;
      int item=row.itemAt(downX+getScrollX());row.indX.snapQuiet(row.center(item));row.indA.tune(Spring.SNAPPY).to(1);
      scrubAt(downX);
    }
    void scrubAt(float x){
      int item=row.itemAt(x+getScrollX());
      if(item!=row.scrubItem){
        row.scrubItem=item;Haptics.tick(this);row.indX.tune(Spring.SNAPPY).to(row.center(item));
        sink.scrub(row.hour[item],row.scrubLabel[item]);
      }
      removeCallbacks(edge);
      if(x<40*d||x>getWidth()-40*d)postOnAnimation(edge);
    }
    void autoScroll(){
      if(!scrubbing)return;
      int dx=lastX<40*d?-Math.round(7*d):lastX>getWidth()-40*d?Math.round(7*d):0;
      if(dx==0)return;
      int before=getScrollX();scrollBy(dx,0);
      if(getScrollX()!=before){scrubAt(lastX);}
    }
    void finishScrub(){
      scrubbing=false;removeCallbacks(edge);row.scrubItem=-1;
      sink.endScrub();
      row.indX.tune(Spring.RELEASE).to(row.center(0));row.indA.tune(Spring.GENTLE).to(0);
    }

    static final class Row extends View {
      static final int CAP=48;
      int count;final int[] hour=new int[CAP],code=new int[CAP];final boolean[] isDay=new boolean[CAP],sunEvt=new boolean[CAP],rise=new boolean[CAP];
      final String[] label=new String[CAP],temp=new String[CAP],pop=new String[CAP],scrubLabel=new String[CAP];final float[] x=new float[CAP],w=new float[CAP];
      final Paint labelP,nowP,tempP,popP,sunWordP,ind;final float d;int width;int scrubItem=-1;
      final Spring indX,indA;float indicatorX,indicatorA;final RectF rr=new RectF();
      Row(Context c){
        super(c);d=dp(c,1);
        labelP=ink(c,14,600,Glint.INK);nowP=ink(c,14,720,Glint.INK);tempP=ink(c,19,520,Glint.INK);popP=ink(c,12,720,WeatherIcons.POP_BLUE);sunWordP=ink(c,14,560,Glint.INK);
        for(Paint p:new Paint[]{labelP,nowP,tempP,popP,sunWordP})p.setTextAlign(Paint.Align.CENTER);
        ind=fill(0x2EFFFFFF);
        indX=new Spring(this,0,v->{indicatorX=v;invalidate();},0.5f);indA=new Spring(this,0,v->{indicatorA=v;invalidate();},0.003f);
      }
      void bind(WeatherData.Forecast f,WeatherData.Units u){
        count=0;if(f==null||!f.valid()){requestLayout();invalidate();return;}
        int start=f.nowHour();long now=System.currentTimeMillis();float pos=8*d;
        for(int i=start;i<Math.min(f.n,start+25)&&count<CAP-3;i++){
          int k=count++;boolean first=i==start;
          hour[k]=i;sunEvt[k]=false;code[k]=first?f.code:f.hCode[i];isDay[k]=first?f.day:f.hDay[i];
          label[k]=first?"Now":u.hour(f.hHour[i]);temp[k]=u.deg(first?f.temp:f.hTemp[i]);
          float pp=f.hPop[i];pop[k]=!first&&pp>=20&&(WeatherData.wet(code[k])||pp>=40)?(Math.round(pp/10f)*10)+"%":null;
          if(first&&WeatherData.wet(code[k])&&pp>=20)pop[k]=(Math.round(pp/10f)*10)+"%";
          scrubLabel[k]=first?"Now":(f.dayOfHour(i)==f.today()?"":f.dayShort(f.dayOfHour(i))+" ")+u.hourWords(f.hHour[i]);
          x[k]=pos;w[k]=58*d;pos+=w[k];
          long a=Math.max(now,f.ht[i]),b=f.ht[i]+WeatherData.HOUR;
          for(int dd=0;dd<f.days&&count<CAP;dd++){
            if(f.rise[dd]>=a&&f.rise[dd]<b)pos=sun(f,u,i,dd,true,pos);
            if(f.set[dd]>=a&&f.set[dd]<b)pos=sun(f,u,i,dd,false,pos);
          }
        }
        width=Math.round(pos+8*d);requestLayout();invalidate();
      }
      float sun(WeatherData.Forecast f,WeatherData.Units u,int i,int dd,boolean r,float pos){
        int k=count++;hour[k]=i;sunEvt[k]=true;rise[k]=r;code[k]=0;isDay[k]=true;
        label[k]=u.clock(r?f.riseMin[dd]:f.setMin[dd]);temp[k]=r?"Sunrise":"Sunset";pop[k]=null;scrubLabel[k]=temp[k]+" "+label[k];
        x[k]=pos;w[k]=72*d;return pos+w[k];
      }
      int itemAt(float px){for(int i=0;i<count;i++)if(px<x[i]+w[i])return i;return Math.max(0,count-1);}
      float center(int i){return count==0?0:x[i]+w[i]/2f;}
      @Override protected void onMeasure(int ws,int hs){setMeasuredDimension(width,Math.round(118*d));}
      @Override protected void onDraw(Canvas c){
        if(indicatorA>0.01f&&count>0){
          ind.setAlpha((int)(0x2E*indicatorA));float hw=27*d;rr.set(indicatorX-hw,6*d,indicatorX+hw,getHeight()-6*d);c.drawRoundRect(rr,16*d,16*d,ind);
        }
        for(int i=0;i<count;i++){
          float cx=x[i]+w[i]/2f;
          c.drawText(label[i],cx,24*d,i==0?nowP:labelP);
          if(sunEvt[i]){WeatherIcons.sunEvent(c,rise[i],cx,59*d,26*d);c.drawText(temp[i],cx,104*d,sunWordP);continue;}
          if(pop[i]!=null){WeatherIcons.draw(c,code[i],isDay[i],cx,52*d,27*d);c.drawText(pop[i],cx,80*d,popP);}
          else WeatherIcons.draw(c,code[i],isDay[i],cx,59*d,28*d);
          c.drawText(temp[i],cx,104*d,tempP);
        }
      }
    }
  }

  // ==========================================================================================
  // 10-Day forecast: tap a day for its details; press, hold and drag along a day to scrub its hours
  // ==========================================================================================

  static final class TenDay extends View {
    final Sink sink;final float d;final int slop;
    int rows,first;WeatherData.Forecast f;WeatherData.Units u;
    final String[] name=new String[12],lo=new String[12],hi=new String[12],pop=new String[12],hours=new String[24];
    final int[] code=new int[12];final float[] min=new float[12],max=new float[12];
    float lo10,hi10,now;boolean today;
    final Paint nameP,loP,hiP,popP,track,seg,dot,ring,line,hl;final RectF rr=new RectF();
    int scrubRow=-1,scrubHour=-1,downRow=-1;boolean scrubbing,moved;float downX,downY;
    final Runnable arm=this::beginScrub;

    TenDay(Context c,Sink s){
      super(c);sink=s;d=dp(c,1);slop=ViewConfiguration.get(c).getScaledTouchSlop();
      nameP=ink(c,19,560,Glint.INK);loP=ink(c,19,520,0x99FFFFFF);hiP=ink(c,19,560,Glint.INK);popP=ink(c,12,720,WeatherIcons.POP_BLUE);
      loP.setTextAlign(Paint.Align.RIGHT);hiP.setTextAlign(Paint.Align.RIGHT);popP.setTextAlign(Paint.Align.CENTER);
      track=fill(TRACK);seg=fill(0xFFFFFFFF);dot=fill(0xFFFFFFFF);ring=stroke(c,1.6f,0x8C000000);line=fill(HAIR);hl=fill(0x14FFFFFF);
      setClickable(true);
    }
    void bind(WeatherData.Forecast fc,WeatherData.Units un){
      f=fc;u=un;rows=0;if(f==null||!f.valid()){requestLayout();invalidate();return;}
      first=f.today();rows=Math.min(10,f.days-first);lo10=Float.MAX_VALUE;hi10=-Float.MAX_VALUE;
      for(int r=0;r<rows;r++){int dd=first+r;name[r]=f.dayShort(dd);lo[r]=u.deg(f.dMin[dd]);hi[r]=u.deg(f.dMax[dd]);code[r]=f.dCode[dd];min[r]=f.dMin[dd];max[r]=f.dMax[dd];
        pop[r]=f.dPop[dd]>=30&&WeatherData.wet(f.dCode[dd])?(Math.round(f.dPop[dd]/10f)*10)+"%":null;lo10=Math.min(lo10,min[r]);hi10=Math.max(hi10,max[r]);}
      now=f.temp;lo10=Math.min(lo10,now);hi10=Math.max(hi10,now);if(hi10-lo10<1)hi10=lo10+1;
      for(int h=0;h<24;h++)hours[h]=u.hour(h);
      StringBuilder desc=new StringBuilder("10-day forecast. ");for(int r=0;r<rows;r++)desc.append(name[r]).append(", ").append(WeatherData.words(code[r],true)).append(", high ").append(hi[r]).append(", low ").append(lo[r]).append(". ");
      setContentDescription(desc);
      shader();requestLayout();invalidate();
    }
    float trackL(){return 180*d;}
    float trackR(){return getWidth()-68*d;}
    float xOf(float t){return trackL()+(trackR()-trackL())*(t-lo10)/(hi10-lo10);}
    void shader(){
      if(getWidth()==0||rows==0)return;
      int[] cols=new int[7];for(int i=0;i<7;i++)cols[i]=WeatherIcons.tempColor(lo10+(hi10-lo10)*i/6f);
      seg.setShader(new LinearGradient(trackL(),0,trackR(),0,cols,null,Shader.TileMode.CLAMP));
    }
    @Override protected void onSizeChanged(int w,int h,int ow,int oh){shader();}
    @Override protected void onMeasure(int ws,int hs){setMeasuredDimension(MeasureSpec.getSize(ws),Math.round(rows*54*d+6*d));}
    @Override protected void onDraw(Canvas c){
      float rh=54*d,W=getWidth();
      for(int r=0;r<rows;r++){
        float y0=r*rh+3*d,cy=y0+rh/2;
        if(r>0)c.drawRect(16*d,y0,W-16*d,y0+Math.max(1,0.6f*d),line);
        if(r==scrubRow&&scrubbing){rr.set(8*d,y0+3*d,W-8*d,y0+rh-3*d);c.drawRoundRect(rr,12*d,12*d,hl);}
        String nm=r==scrubRow&&scrubHour>=0?hours[scrubHour]:name[r];
        c.drawText(nm,16*d,cy+nameP.getTextSize()*0.36f,nameP);
        if(pop[r]!=null){WeatherIcons.draw(c,code[r],true,102*d,cy-7*d,25*d);c.drawText(pop[r],102*d,cy+17*d,popP);}
        else WeatherIcons.draw(c,code[r],true,102*d,cy,27*d);
        c.drawText(lo[r],170*d,cy+loP.getTextSize()*0.36f,loP);
        c.drawText(hi[r],W-16*d,cy+hiP.getTextSize()*0.36f,hiP);
        float th=5*d;rr.set(trackL(),cy-th/2,trackR(),cy+th/2);c.drawRoundRect(rr,th/2,th/2,track);
        rr.set(xOf(min[r])-th/2,cy-th/2,xOf(max[r])+th/2,cy+th/2);c.drawRoundRect(rr,th/2,th/2,seg);
        float dotT=Float.NaN;
        if(r==scrubRow&&scrubHour>=0){int hi=(first+r)*24+scrubHour;if(hi<f.n)dotT=f.hTemp[hi];}
        else if(r==0&&!(scrubbing))dotT=now;
        if(!Float.isNaN(dotT)){float x=Math.max(trackL(),Math.min(trackR(),xOf(dotT)));c.drawCircle(x,cy,4.2f*d,ring);c.drawCircle(x,cy,3.6f*d,dot);}
      }
    }
    int rowAt(float y){return Math.max(0,Math.min(rows-1,(int)((y-3*d)/(54*d))));}
    @Override public boolean onTouchEvent(MotionEvent e){
      if(rows==0)return false;
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN:downX=e.getX();downY=e.getY();downRow=rowAt(downY);moved=false;scrubbing=false;postDelayed(arm,260);return true;
        case MotionEvent.ACTION_MOVE:
          if(scrubbing){scrubAt(e.getX());return true;}
          if(!moved&&Math.hypot(e.getX()-downX,e.getY()-downY)>slop){moved=true;removeCallbacks(arm);}
          return true;
        case MotionEvent.ACTION_UP:
          removeCallbacks(arm);
          if(scrubbing){endScrub();return true;}
          if(!moved){playSoundEffect(SoundEffectConstants.CLICK);Haptics.tick(this);sink.open(first+downRow,M_TEMP);}
          return true;
        case MotionEvent.ACTION_CANCEL:removeCallbacks(arm);if(scrubbing)endScrub();return true;
      }
      return super.onTouchEvent(e);
    }
    @Override public boolean performClick(){super.performClick();return true;}
    void beginScrub(){
      if(moved)return;scrubbing=true;scrubRow=downRow;scrubHour=-1;getParent().requestDisallowInterceptTouchEvent(true);Haptics.pick(this);scrubAt(downX);
    }
    void scrubAt(float x){
      float t=Math.max(0,Math.min(1,(x-trackL())/(trackR()-trackL())));int h=Math.round(t*23);
      if(h!=scrubHour){scrubHour=h;Haptics.tick(this);int hi=(first+scrubRow)*24+h;
        if(hi<f.n)sink.scrub(hi,(scrubRow==0?"Today ":f.dayShort(first+scrubRow)+" ")+u.hourWords(h));invalidate();}
    }
    void endScrub(){scrubbing=false;scrubRow=-1;scrubHour=-1;sink.endScrub();invalidate();}
  }

  // ==========================================================================================
  // Next two hours of precipitation (from 15-minute data, eased to 5-minute bars)
  // ==========================================================================================

  static final class NextHour extends View {
    final float[] v=new float[24];int n;final Paint bar,grid,axis,small,pillP=fill(0xB0182230);final float d;final RectF rr=new RectF();
    static final String[] X={"Now","30m","60m","90m","2h"};static final String[] Y={"Heavy","Moderate","Light"};
    static final float[] LEVELS={level(10),level(4),level(1)};
    NextHour(Context c,WeatherData.Forecast f){
      super(c);d=dp(c,1);n=WeatherData.nextTwoHours(f,v);
      bar=fill(WeatherIcons.POP_BLUE);grid=stroke(c,1,0x40FFFFFF);grid.setPathEffect(new DashPathEffect(new float[]{3*d,4*d},0));axis=ink(c,11.5f,600,0x99FFFFFF);small=ink(c,10.5f,650,0xD9FFFFFF);
      setContentDescription(WeatherData.nextHourText(f));
    }
    @Override protected void onMeasure(int ws,int hs){setMeasuredDimension(MeasureSpec.getSize(ws),Math.round(128*d));}
    static float level(float mmh){return (float)Math.min(1,Math.sqrt(mmh/12f));}
    @Override protected void onDraw(Canvas c){
      float l=16*d,r=getWidth()-16*d,top=10*d,bottom=getHeight()-28*d,h=bottom-top;
      for(int i=0;i<3;i++){float y=bottom-h*LEVELS[i];c.drawLine(l,y,r,y,grid);}
      c.drawLine(l,bottom,r,bottom,grid);
      float step=(r-l)/Math.max(1,n);
      for(int i=0;i<n;i++){float bh=Math.max(v[i]>0.05f?2*d:0,h*level(v[i]));if(bh<=0)continue;float cx=l+step*(i+0.5f),bw=step*0.56f;rr.set(cx-bw/2,bottom-bh,cx+bw/2,bottom);c.drawRoundRect(rr,bw/2,bw/2,bar);}
      // Level names go on top of the bars, each on a small dark pill, so the bars never hide them.
      Paint.FontMetrics fm=small.getFontMetrics();
      for(int i=0;i<3;i++){float y=bottom-h*LEVELS[i]-4*d;float tw=small.measureText(Y[i]);
        rr.set(l-5*d,y+fm.ascent-3*d,l+tw+5*d,y+fm.descent+3*d);c.drawRoundRect(rr,rr.height()/2,rr.height()/2,pillP);c.drawText(Y[i],l,y,small);}
      for(int i=0;i<X.length;i++){float x=l+(r-l)*i/(X.length-1);axis.setTextAlign(i==0?Paint.Align.LEFT:i==X.length-1?Paint.Align.RIGHT:Paint.Align.CENTER);c.drawText(X[i],x,getHeight()-8*d,axis);}
    }
  }

  // ==========================================================================================
  // Small visuals
  // ==========================================================================================

  /** A capsule gradient bar with a dot (UV index, air quality). */
  static final class Bar extends View {
    final int[] colors;final float[] stops;float value;final Paint p=fill(0xFFFFFFFF),dot=fill(0xFFFFFFFF),ring;final float d;final RectF rr=new RectF();
    Bar(Context c,int[] colors,float[] stops,float value){super(c);d=dp(c,1);this.colors=colors;this.stops=stops;this.value=Math.max(0,Math.min(1,value));ring=stroke(c,2,0x99000000);}
    @Override protected void onSizeChanged(int w,int h,int ow,int oh){p.setShader(new LinearGradient(0,0,w,0,colors,stops,Shader.TileMode.CLAMP));}
    @Override protected void onMeasure(int ws,int hs){int h=MeasureSpec.getMode(hs)==MeasureSpec.UNSPECIFIED?Math.round(22*d):MeasureSpec.getSize(hs);setMeasuredDimension(MeasureSpec.getSize(ws),Math.max(h,Math.round(14*d)));}
    @Override protected void onDraw(Canvas c){
      float th=5*d,cy=getHeight()/2f;rr.set(0,cy-th/2,getWidth(),cy+th/2);c.drawRoundRect(rr,th/2,th/2,p);
      float x=th/2+(getWidth()-th)*value;c.drawCircle(x,cy,4.6f*d,ring);c.drawCircle(x,cy,3.8f*d,dot);
    }
  }

  /** Wind: a compass dial with an arrow showing where the wind goes, and the speed in the middle. */
  static final class Compass extends View {
    final float dir;final String speed,unit;final Paint tick,major,letters,num,unitP,arrow,arrowFill,hub;final float d;final Path head=new Path();
    static final String[] NESW={"N","E","S","W"};
    Compass(Context c,float dir,String speed,String unit){
      super(c);d=dp(c,1);this.dir=dir;this.speed=speed;this.unit=unit;
      tick=stroke(c,1,0x4DFFFFFF);major=stroke(c,1.4f,0xB3FFFFFF);letters=ink(c,11,700,0xCCFFFFFF);letters.setTextAlign(Paint.Align.CENTER);
      num=ink(c,22,600,Glint.INK);num.setTextAlign(Paint.Align.CENTER);unitP=ink(c,11,650,0xB3FFFFFF);unitP.setTextAlign(Paint.Align.CENTER);
      arrow=stroke(c,2.6f,0xFFFFFFFF);arrow.setStrokeCap(Paint.Cap.BUTT);arrowFill=fill(0xFFFFFFFF);hub=fill(0x40000000);
    }
    @Override protected void onSizeChanged(int w,int h,int ow,int oh){float R=Math.min(w,h)/2f-2*d;head.reset();head.moveTo(0,-R+8*d);head.lineTo(-6*d,-R+19*d);head.lineTo(6*d,-R+19*d);head.close();}
    @Override protected void onMeasure(int ws,int hs){int s=Math.round(138*d);setMeasuredDimension(s,s);}
    @Override protected void onDraw(Canvas c){
      float cx=getWidth()/2f,cy=getHeight()/2f,R=Math.min(getWidth(),getHeight())/2f-2*d;
      c.save();c.translate(cx,cy);
      for(int i=0;i<72;i++){boolean M=i%18==0;c.save();c.rotate(i*5);c.drawLine(0,-R,0,-R+(i%6==0?6*d:4*d),M?major:tick);c.restore();}
      for(int i=0;i<4;i++){double a=Math.toRadians(i*90);float lx=(float)Math.sin(a)*(R-16*d),ly=-(float)Math.cos(a)*(R-16*d);c.drawText(NESW[i],lx,ly+letters.getTextSize()*0.36f,letters);}
      // Arrow: tail where the wind comes from, head where it goes, broken around the reading.
      c.save();c.rotate(dir+180);
      float hubR=26*d;
      c.drawLine(0,R-10*d,0,hubR+2*d,arrow);c.drawLine(0,-hubR-2*d,0,-R+18*d,arrow);
      c.drawPath(head,arrowFill);c.drawCircle(0,R-10*d,3.4f*d,arrowFill);
      c.restore();
      c.drawCircle(0,0,hubR,hub);
      c.drawText(speed,0,4*d,num);c.drawText(unit,0,18*d,unitP);
      c.restore();
    }
  }

  /** Sunrise/sunset: the sun's path through the day, the horizon, and the sun now. */
  static final class SunPath extends View {
    final int rise,set,nowMin;final Paint up,down,horizon,sunP,glow;final Path path=new Path();final float d;float hy;
    SunPath(Context c,int rise,int set,int nowMin){
      super(c);d=dp(c,1);this.rise=rise;this.set=Math.max(set,rise+1);this.nowMin=nowMin;
      up=stroke(c,2.6f,0xE6FFFFFF);down=stroke(c,2.2f,0x40FFFFFF);horizon=stroke(c,1,0x66FFFFFF);sunP=fill(0xFFFFFFFF);glow=new Paint(Paint.ANTI_ALIAS_FLAG);
    }
    float valueAt(float minute){float noon=(rise+set)/2f;return (float)-Math.cos(2*Math.PI*(minute-noon+720)/1440.0);}
    @Override protected void onSizeChanged(int w,int h,int ow,int oh){
      path.reset();float top=6*d,bot=h-6*d,mid=(top+bot)/2f,amp=(bot-top)/2f;
      for(int i=0;i<=72;i++){float m=i*20f,x=w*m/1440f,y=mid-amp*valueAt(m);if(i==0)path.moveTo(x,y);else path.lineTo(x,y);}
      hy=mid-amp*valueAt(rise);
      glow.setShader(new RadialGradient(0,0,16*d,new int[]{0x99FFE6A3,0x00FFE6A3},null,Shader.TileMode.CLAMP));
    }
    @Override protected void onMeasure(int ws,int hs){setMeasuredDimension(MeasureSpec.getSize(ws),MeasureSpec.getMode(hs)==MeasureSpec.UNSPECIFIED?Math.round(56*d):MeasureSpec.getSize(hs));}
    @Override protected void onDraw(Canvas c){
      int w=getWidth(),h=getHeight();
      c.save();c.clipRect(0,0,w,hy);c.drawPath(path,up);c.restore();
      c.save();c.clipRect(0,hy,w,h);c.drawPath(path,down);c.restore();
      c.drawLine(0,hy,w,hy,horizon);
      float top=6*d,bot=h-6*d,mid=(top+bot)/2f,amp=(bot-top)/2f,x=w*nowMin/1440f,y=mid-amp*valueAt(nowMin);
      boolean above=y<hy;
      if(above){c.save();c.translate(x,y);c.drawCircle(0,0,16*d,glow);c.restore();}
      sunP.setAlpha(above?255:110);c.drawCircle(x,y,4.6f*d,sunP);
    }
  }

  /** Pressure: a gauge of ticks with a marker at the reading, the trend in the middle. */
  static final class Gauge extends View {
    final float frac;final int trend;final String value,unit;final Paint tick,mark,num,unitP,glyph;final RectF arc=new RectF();final float d;
    Gauge(Context c,float frac,int trend,String value,String unit){
      super(c);d=dp(c,1);this.frac=Math.max(0,Math.min(1,frac));this.trend=trend;this.value=value;this.unit=unit;
      tick=stroke(c,1.3f,0x59FFFFFF);mark=stroke(c,4,0xFFFFFFFF);num=ink(c,20,600,Glint.INK);num.setTextAlign(Paint.Align.CENTER);unitP=ink(c,12,650,0xB3FFFFFF);unitP.setTextAlign(Paint.Align.CENTER);glyph=stroke(c,2,0xFFFFFFFF);
    }
    @Override protected void onDraw(Canvas c){
      float cx=getWidth()/2f,R=Math.min(getWidth(),getHeight())/2f-4*d,cy=getHeight()/2f+4*d;
      c.save();c.translate(cx,cy);
      for(int i=0;i<=40;i++){float a=-135+270f*i/40f;c.save();c.rotate(a);c.drawLine(0,-R,0,-R+7*d,tick);c.restore();}
      c.save();c.rotate(-135+270f*frac);c.drawLine(0,-R-1*d,0,-R+10*d,mark);c.restore();
      // Trend: up, down or steady.
      float gy=-R*0.42f;
      if(trend==0){c.drawLine(-7*d,gy-3*d,7*d,gy-3*d,glyph);c.drawLine(-7*d,gy+3*d,7*d,gy+3*d,glyph);}
      else{float s=trend>0?-1:1;c.drawLine(0,gy-8*d*s,0,gy+8*d*s,glyph);c.drawLine(-5*d,gy-3*d*s,0,gy-8*d*s,glyph);c.drawLine(5*d,gy-3*d*s,0,gy-8*d*s,glyph);}
      c.drawText(value,0,R*0.18f+7*d,num);c.drawText(unit,0,R*0.18f+24*d,unitP);
      c.restore();
    }
  }

  // ==========================================================================================
  // Card builders
  // ==========================================================================================

  static LinearLayout body(Context c,String value,String sub,View visual,String footer){
    LinearLayout l=new LinearLayout(c);l.setOrientation(LinearLayout.VERTICAL);int p=Math.round(dp(c,16));l.setPadding(p,0,p,Math.round(dp(c,14)));
    if(value!=null){TextView v=Glint.text(c,value,32,520,Glint.INK);Glint.numerals(v);v.setSingleLine();l.addView(v);}
    if(sub!=null){TextView t=Glint.text(c,sub,17,580,Glint.INK);t.setPadding(0,Math.round(dp(c,4)),0,0);t.setSingleLine();t.setEllipsize(TextUtils.TruncateAt.END);l.addView(t);}
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,0,1);
    if(visual!=null)lp.setMargins(0,Math.round(dp(c,6)),0,Math.round(dp(c,6)));
    l.addView(visual==null?new Space(c):visual,lp);
    if(footer!=null){TextView f=Glint.text(c,footer,13.5f,540,Glint.INK);f.setMaxLines(3);f.setEllipsize(TextUtils.TruncateAt.END);f.setLineSpacing(dp(c,1.5f),1);l.addView(f);}
    return l;
  }

  static Card small(Context c,int glyph,String title,View body,Sink s,int metric){
    Card k=new Card(c);k.square=true;k.head(new Header(c,glyph,title,false));k.body(body,true);
    if(metric>=0){k.setOnClickListener(v->s.open(-1,metric));StudioMotion.press(k,0.97f);}
    return k;
  }

  static Card hourly(Context c,WeatherData.Forecast f,WeatherData.Units u,Sink s,Hourly[] out){
    Card k=new Card(c);k.head(new Sentence(c,WeatherData.summary(f,u)));
    Hourly h=new Hourly(c,s);h.bind(f,u);k.body(h,false);out[0]=h;return k;
  }

  static Card tenDay(Context c,WeatherData.Forecast f,WeatherData.Units u,Sink s){
    Card k=new Card(c);k.head(new Header(c,WeatherIcons.G_CALENDAR,Math.min(10,f.days-f.today())+"-Day Forecast",true));
    TenDay t=new TenDay(c,s);t.bind(f,u);k.body(t,false);return k;
  }

  static Card nextHour(Context c,WeatherData.Forecast f,Sink s){
    Card k=new Card(c);k.head(new Header(c,WeatherIcons.G_UMBRELLA,"Precipitation · Next 2 Hours",false));
    LinearLayout b=new LinearLayout(c);b.setOrientation(LinearLayout.VERTICAL);
    TextView head=Glint.text(c,WeatherData.nextHourText(f),20,600,Glint.INK);int p=Math.round(dp(c,16));head.setPadding(p,0,p,Math.round(dp(c,4)));b.addView(head);
    b.addView(new NextHour(c,f));
    k.body(b,false);k.setOnClickListener(v->s.open(-1,M_PRECIP));StudioMotion.press(k,0.98f);
    return k;
  }

  static Card feelsLike(Context c,WeatherData.Forecast f,WeatherData.Units u,Sink s){
    float diff=f.feels-f.temp;
    String foot=Math.abs(diff)<1.5f?"Similar to the actual temperature.":diff>0?(f.hum>=60?"Humidity is making it feel warmer.":"Sunshine is making it feel warmer."):(f.wind>=10?"Wind is making it feel colder.":"It feels colder than the actual temperature.");
    return small(c,WeatherIcons.G_THERMO,"Feels Like",body(c,u.deg(f.feels),"Actual: "+u.deg(f.temp),null,foot),s,M_FEELS);
  }

  static Card uv(Context c,WeatherData.Forecast f,WeatherData.Units u,Sink s){
    int i=f.nowHour(),end=Math.min(f.n,(f.today()+1)*24);String foot;
    if(f.uv>=3){int j=i+1;while(j<end&&f.hUv[j]>=3)j++;foot=j<end?"Use sun protection until "+u.hourWords(f.hHour[j])+".":"Use sun protection for the rest of the day.";}
    else{int a=-1,b=-1;for(int j=i+1;j<end;j++){if(f.hUv[j]>=3){if(a<0)a=j;b=j;}}
      foot=a>=0?"Use sun protection "+u.hourWords(f.hHour[a])+"–"+u.hourWords((f.hHour[b]+1)%24)+".":"Low for the rest of the day.";}
    return small(c,WeatherIcons.G_SUN,"UV Index",body(c,String.valueOf(Math.round(f.uv)),WeatherData.uvLevel(f.uv),new Bar(c,WeatherIcons.UV_COLORS,WeatherIcons.UV_POS,f.uv/11f),foot),s,M_UV);
  }

  static Card sun(Context c,WeatherData.Forecast f,WeatherData.Units u,Sink s){
    int t=f.today(),nx=Math.min(t+1,f.days-1);long now=System.currentTimeMillis();String title,value,foot;
    if(now>=f.rise[t]&&now<f.set[t]){title="Sunset";value=u.clock(f.setMin[t]);foot="Sunrise: "+u.clock(f.riseMin[nx]);}
    else if(now<f.rise[t]){title="Sunrise";value=u.clock(f.riseMin[t]);foot="Sunset: "+u.clock(f.setMin[t]);}
    else{title="Sunrise";value=u.clock(f.riseMin[nx]);foot="Sunset: "+u.clock(f.setMin[nx]);}
    return small(c,title.equals("Sunset")?WeatherIcons.G_SUNSET:WeatherIcons.G_SUNRISE,title,body(c,value,null,new SunPath(c,f.riseMin[t],f.setMin[t],f.localMinutes()),foot),s,M_TEMP);
  }

  static Card precipitation(Context c,WeatherData.Forecast f,WeatherData.Units u,Sink s){
    int i=f.nowHour();float last=0,next=0;for(int j=Math.max(0,i-23);j<=i;j++)last+=f.hPrecip[j];for(int j=i+1;j<Math.min(f.n,i+25);j++)next+=f.hPrecip[j];
    String foot=next>=0.1f?u.precip(next)+" expected in next 24h.":"None expected in next 24h.";
    return small(c,WeatherIcons.G_DROP,"Precipitation",body(c,u.precip(last),"in last 24h",null,foot),s,M_PRECIP);
  }

  static Card visibility(Context c,WeatherData.Forecast f,WeatherData.Units u,Sink s){
    float v=f.vis;String foot=v>=16000?"Perfectly clear view.":v>=10000?"Clear view.":v>=5000?"Light haze is affecting visibility.":v>=1000?"Haze is affecting visibility.":"Fog is affecting visibility.";
    return small(c,WeatherIcons.G_EYE,"Visibility",body(c,u.vis(v),null,null,foot),s,M_VIS);
  }

  static Card humidity(Context c,WeatherData.Forecast f,WeatherData.Units u,Sink s){
    return small(c,WeatherIcons.G_HUMIDITY,"Humidity",body(c,Math.round(f.hum)+"%",null,null,"The dew point is "+u.deg(f.dew)+" right now."),s,M_HUM);
  }

  static Card pressure(Context c,WeatherData.Forecast f,WeatherData.Units u,Sink s){
    int i=f.nowHour();float delta=f.hPres[Math.min(f.n-1,i+3)]-f.hPres[Math.max(0,i-3)];int trend=delta>1f?1:delta<-1f?-1:0;
    float frac=(f.pres-960f)/(1060f-960f);
    LinearLayout b=body(c,null,null,new Gauge(c,frac,trend,u.pressure(f.pres),u.presUnit()),null);
    Card k=small(c,WeatherIcons.G_GAUGE,"Pressure",b,s,M_PRES);
    k.setContentDescription("Pressure "+u.pressure(f.pres)+" "+u.presUnit()+", "+(trend>0?"rising":trend<0?"falling":"steady"));
    return k;
  }

  static Card wind(Context c,WeatherData.Forecast f,WeatherData.Units u,Sink s){
    Card k=new Card(c);k.head(new Header(c,WeatherIcons.G_WIND,"Wind",false));
    LinearLayout row=new LinearLayout(c);row.setGravity(Gravity.CENTER_VERTICAL);int p=Math.round(dp(c,16));row.setPadding(p,0,p,Math.round(dp(c,14)));
    LinearLayout list=new LinearLayout(c);list.setOrientation(LinearLayout.VERTICAL);
    String[][] lines={{"Wind",u.windText(f.wind)},{"Gusts",u.windText(f.gust)},{"Direction",Math.round(f.dir)+"° "+WeatherData.compass(f.dir)}};
    for(int i=0;i<lines.length;i++){
      LinearLayout l=new LinearLayout(c);l.setGravity(Gravity.CENTER_VERTICAL);l.setMinimumHeight(Math.round(dp(c,44)));
      l.addView(Glint.text(c,lines[i][0],16,560,Glint.INK),new LinearLayout.LayoutParams(0,-2,1));
      TextView v=Glint.text(c,lines[i][1],16,520,0x99FFFFFF);Glint.numerals(v);l.addView(v);
      list.addView(l);
      if(i<lines.length-1){View hr=new View(c);hr.setBackgroundColor(HAIR);list.addView(hr,new LinearLayout.LayoutParams(-1,Math.max(1,Math.round(dp(c,0.6f)))));}
    }
    row.addView(list,new LinearLayout.LayoutParams(0,-2,1));
    View gap=new View(c);row.addView(gap,new LinearLayout.LayoutParams(Math.round(dp(c,18)),1));
    row.addView(new Compass(c,f.dir,String.valueOf(Math.round(u.wind(f.wind))),u.windUnit()));
    k.body(row,false);k.setOnClickListener(v->s.open(-1,M_WIND));StudioMotion.press(k,0.98f);
    return k;
  }

  static Card air(Context c,WeatherData.Forecast f,Sink s){
    Card k=new Card(c);k.head(new Header(c,WeatherIcons.G_AQI,"Air Quality",false));
    int a=Math.round(f.aqi);String level=WeatherData.aqiLevel(a);
    LinearLayout b=new LinearLayout(c);b.setOrientation(LinearLayout.VERTICAL);int p=Math.round(dp(c,16));b.setPadding(p,0,p,Math.round(dp(c,14)));
    TextView v=Glint.text(c,String.valueOf(a),32,520,Glint.INK);Glint.numerals(v);b.addView(v);
    TextView t=Glint.text(c,level,17,580,Glint.INK);t.setPadding(0,Math.round(dp(c,4)),0,Math.round(dp(c,8)));b.addView(t);
    b.addView(new Bar(c,WeatherIcons.AQI_COLORS,WeatherIcons.AQI_POS,a/300f),new LinearLayout.LayoutParams(-1,Math.round(dp(c,18))));
    String why=a<=50?"Air quality is satisfactory and poses little or no risk.":a<=100?"Air quality is acceptable; unusually sensitive people may be affected.":a<=150?"Sensitive groups may experience health effects.":a<=200?"Everyone may begin to feel health effects.":a<=300?"Health alert: everyone may experience more serious effects.":"Health warning of emergency conditions.";
    TextView foot=Glint.text(c,why+(f.pm25>=0?" PM2.5 is "+Math.round(f.pm25)+" µg/m³.":""),13.5f,540,Glint.INK);foot.setPadding(0,Math.round(dp(c,10)),0,0);foot.setLineSpacing(dp(c,1.5f),1);b.addView(foot);
    k.body(b,false);k.setContentDescription("Air quality "+a+", "+level);
    return k;
  }
}
