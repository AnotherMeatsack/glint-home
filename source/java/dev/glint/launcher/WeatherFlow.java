package dev.glint.launcher;

import android.content.Context;
import android.graphics.*;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.*;
import java.util.Locale;

/** A time-aligned landscape of the actual hourly forecast. Animation never advances forecast time. */
final class WeatherFlow extends WeatherCards.Card {
  final WeatherData.Forecast f;
  final WeatherData.Units u;
  final WeatherCards.Sink sink;
  final float d;
  final int start,count;
  final TextView conditions,wind,reading,amount,hint;
  final Scene scene;
  final FrameLayout modeTrack;final View modePill;
  int selected;
  boolean windMode,active;
  String[] hours,descriptions;

  WeatherFlow(Context c,WeatherData.Forecast forecast,WeatherData.Units units,WeatherCards.Sink sink){
    super(c);f=forecast;u=units;this.sink=sink;d=WeatherCards.dp(c,1);
    start=f.nowHour();count=Math.min(12,f.n-start);
    windMode=c.getSharedPreferences(WeatherData.PREFS,0).getBoolean("flow_wind",false);
    hours=new String[count];descriptions=new String[count];
    for(int i=0;i<count;i++){
      int h=start+i;
      hours[i]=i==0?"Now":u.hour(f.hHour[h]);
      // A forecast ending before now must never be presented as current.
      if(i==0&&System.currentTimeMillis()>=f.ht[h]+WeatherData.HOUR)hours[i]=u.hour(f.hHour[h]);
      descriptions[i]=WeatherData.words(f.hCode[h],f.hDay[h]);
    }
    TextView title=label(c,12,620,WeatherCards.LABEL);title.setText("NEXT "+count+(count==1?" HOUR":" HOURS"));title.setPadding(px(16),px(13),px(16),px(10));head(title);
    modeTrack=new FrameLayout(c){@Override protected void onLayout(boolean changed,int l,int t,int r,int b){
      super.onLayout(changed,l,t,r,b);int half=(getWidth()-getPaddingLeft()-getPaddingRight())/2;
      modePill.layout(getPaddingLeft(),getPaddingTop(),getPaddingLeft()+half,getHeight()-getPaddingBottom());
      if(changed)modePill.setTranslationX(windMode?half:0);
    }};modeTrack.setPadding(px(3),px(3),px(3),px(3));
    android.graphics.drawable.GradientDrawable track=new android.graphics.drawable.GradientDrawable();track.setColor(0x25061022);track.setCornerRadius(13*d);modeTrack.setBackground(track);
    modePill=new View(c);android.graphics.drawable.GradientDrawable pill=new android.graphics.drawable.GradientDrawable();pill.setColor(0x30FFFFFF);pill.setCornerRadius(10*d);pill.setStroke(px(0.6f),0x35FFFFFF);modePill.setBackground(pill);
    modeTrack.addView(modePill,new FrameLayout.LayoutParams(px(90),-1));
    LinearLayout modes=new LinearLayout(c);conditions=mode(c,"Weather");wind=mode(c,"Wind");
    modes.addView(conditions,new LinearLayout.LayoutParams(0,-1,1));modes.addView(wind,new LinearLayout.LayoutParams(0,-1,1));
    modeTrack.addView(modes,new FrameLayout.LayoutParams(-1,-1));
    boolean largeType=c.getResources().getConfiguration().fontScale>1.3f;
    Paint.FontMetrics fm=conditions.getPaint().getFontMetrics();int tabsHeight=largeType?Math.max(px(44),Math.round((fm.bottom-fm.top)*2+10*d)):px(44);
    LinearLayout.LayoutParams ml=new LinearLayout.LayoutParams(largeType?-1:px(186),tabsHeight);ml.leftMargin=px(16);ml.rightMargin=px(16);ml.bottomMargin=px(4);addView(modeTrack,ml);
    conditions.setOnClickListener(v->selectMode(false));wind.setOnClickListener(v->selectMode(true));
    scene=new Scene(c);addView(scene,new LinearLayout.LayoutParams(-1,px(244)));
    reading=label(c,18,600,0xFFFFFFFF);reading.setPadding(px(16),px(4),px(16),0);addView(reading);
    amount=label(c,13,480,0xCCFFFFFF);amount.setPadding(px(16),px(4),px(16),0);addView(amount);
    hint=label(c,11,480,0x99FFFFFF);hint.setPadding(px(16),px(8),px(16),px(14));addView(hint);
    refresh();
  }
  int px(float v){return Math.round(v*d);}
  TextView label(Context c,float size,int weight,int color){TextView t=Glint.text(c,"",size,weight,color);t.setLineSpacing(d,1);return t;}
  TextView mode(Context c,String title){TextView t=label(c,14,650,0xFFFFFFFF);t.setText(title);t.setGravity(Gravity.CENTER);t.setFocusable(true);return t;}
  void selectMode(boolean w){if(w==windMode)return;Haptics.tick(this);scene.modeFrom=scene.windBlend;scene.modeStart=SystemClock.elapsedRealtimeNanos();windMode=w;getContext().getSharedPreferences(WeatherData.PREFS,0).edit().putBoolean("flow_wind",w).apply();refresh();scene.wake();float to=w?modePill.getWidth():0;if(StudioMotion.enabled(getContext()))Spring.on(modePill,Spring.X).tune(Spring.SNAPPY).to(to);else modePill.setTranslationX(to);}
  void refresh(){
    for(TextView t:new TextView[]{conditions,wind}){
      boolean chosen=(t==wind)==windMode;t.setSelected(chosen);t.setTextColor(chosen?0xFFFFFFFF:0xB3FFFFFF);
      t.setStateDescription(chosen?"Selected":"Not selected");
    }
    int h=start+selected;
    String time=hours[selected];
    reading.setText(time+" · "+(windMode?u.windText(f.hWind[h])+" "+direction(f.hDir[h]):descriptions[selected]));
    amount.setText(windMode?"Gusts "+u.windText(f.hGust[h])+" · from "+direction(f.hDir[h]):u.deg(f.hTemp[h])+" · "+Math.round(f.hPop[h])+"% chance · "+u.precip(f.hPrecip[h])+" / hr");
    boolean ended=System.currentTimeMillis()>=f.ht[f.n-1]+WeatherData.HOUR;
    hint.setText(ended?"Saved forecast has ended · connect to refresh":System.currentTimeMillis()-f.fetched>WeatherData.FRESH?"Saved forecast · updated "+Today.ago(f.fetched):windMode?"Height shows speed · dashed line shows gusts":"Cloud height shows cover · blue height shows rain");
    if(scene!=null){scene.cursorTarget=selected;scene.describe();}
  }
  static String direction(float degrees){String[] names={"N","NE","E","SE","S","SW","W","NW"};return names[((Math.round(degrees/45)%8)+8)%8];}
  void choose(int i,boolean scrub){
    i=Math.max(0,Math.min(count-1,i));if(i!=selected){selected=i;Haptics.tick(this);refresh();}
    if(scrub)sink.scrub(start+i,u.hourWords(f.hHour[start+i]));scene.wake();
  }
  void setActive(boolean enabled){active=enabled;scene.wake();}
  void visibleChanged(){scene.wake();}

  final class Scene extends View {
    final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG),line=WeatherCards.stroke(getContext(),1,0x44FFFFFF),text=WeatherCards.ink(getContext(),10,600,0xCCFFFFFF);
    final DashPathEffect gustDash=new DashPathEffect(new float[]{3*d,5*d},0);
    final Path path=new Path(),clip=new Path(),rainArea=new Path();final RectF rect=new RectF();final Rect visible=new Rect();
    final int[] colors=new int[count];final float[] positions=new float[count];
    final String[] values=new String[count],windValues=new String[count];
    final float[] cover=new float[count],rainfall=new float[count],snowfall=new float[count],storm=new float[count];
    Shader skyShader,cloudShader,rainShader,windShader,sunGlow,puffShader;
    float left,right,step,downX,downY,minTickGap,cursor,cursorTarget,windBlend;
    long lastFrame,modeStart;float modeFrom;double clock;int tickStride=3,clearIndex=-1,moonIndex=-1;boolean dragging,cancelled,queued;
    final int slop=ViewConfiguration.get(getContext()).getScaledTouchSlop();
    final Runnable frame=()->{queued=false;if(animateVisible())invalidate();};
    Scene(Context c){
      super(c);setFocusable(true);setClickable(true);text.setTextAlign(Paint.Align.CENTER);
      windBlend=windMode?1:0;
      for(int i=0;i<count;i++){
        int h=start+i;int k=WeatherData.kind(f.hCode[h]);
        cover[i]=Math.max(0,Math.min(1,f.hCloud[h]/100f));rainfall[i]=Math.max(0,f.hPrecip[h]);
        snowfall[i]=(k==WeatherData.K_SNOW||k==WeatherData.K_HEAVY_SNOW)?1:0;
        storm[i]=k==WeatherData.K_THUNDER?1:0;
        colors[i]=mix(f.hDay[h]?0xFF387DA9:0xFF172745,f.hDay[h]?0xFF384F69:0xFF283248,cover[i]*0.85f);
        positions[i]=count==1?0:i/(float)(count-1);values[i]=u.deg(f.hTemp[h]);windValues[i]=String.valueOf(Math.round(u.wind(f.hWind[h])));
        if(clearIndex<0&&f.hDay[h]&&cover[i]<0.3f)clearIndex=i;
        if(!f.hDay[h]&&cover[i]<0.35f)moonIndex=i;
      }
      setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }
    boolean animateVisible(){return active&&isAttachedToWindow()&&hasWindowFocus()&&isShown()&&getLocalVisibleRect(visible)&&rich();}
    // Asked twice a frame; battery saver and Reduce Motion are read at most once a second, not as prefs and binder calls.
    private long richAt;private boolean richNow;
    private boolean rich(){long now=SystemClock.uptimeMillis();if(now-richAt>=1000||now<richAt){richAt=now;richNow=StudioMotion.rich(getContext());}return richNow;}
    // Choreographer follows the display's vsync, including 120 Hz. No 33 ms timer.
    void schedule(){if(!queued){queued=true;postOnAnimation(frame);}}
    void wake(){removeCallbacks(frame);queued=false;invalidate();if(animateVisible())schedule();}
    @Override protected void onAttachedToWindow(){super.onAttachedToWindow();lastFrame=0;wake();}
    @Override protected void onDetachedFromWindow(){removeCallbacks(frame);queued=false;lastFrame=0;super.onDetachedFromWindow();}
    @Override public void onWindowFocusChanged(boolean focus){super.onWindowFocusChanged(focus);lastFrame=0;wake();}
    @Override public void onVisibilityAggregated(boolean shown){super.onVisibilityAggregated(shown);lastFrame=0;wake();}
    @Override protected void onSizeChanged(int w,int h,int ow,int oh){
      left=28*d;right=w-28*d;step=(right-left)/Math.max(1,count-1);
      minTickGap=0;for(int i=0;i<count;i++)minTickGap=Math.max(minTickGap,Math.max(text.measureText(hours[i]),Math.max(text.measureText(values[i]),text.measureText(windValues[i])))+18*d);
      tickStride=Math.max(3,(int)Math.ceil(minTickGap/Math.max(1,step)));
      skyShader=count>1?new LinearGradient(left,0,right,0,colors,positions,Shader.TileMode.CLAMP):new LinearGradient(0,0,0,h,colors[0],0xFF17263F,Shader.TileMode.CLAMP);
      cloudShader=new LinearGradient(0,38*d,0,146*d,new int[]{0x15E1EDF6,0x99C1D3E3,0xDF93ACC3},new float[]{0,0.58f,1},Shader.TileMode.CLAMP);
      rainShader=new LinearGradient(0,152*d,0,204*d,0xCC8BE0F5,0x285897C7,Shader.TileMode.CLAMP);
      windShader=new LinearGradient(0,67*d,0,204*d,0x508DDCEB,0x008DDCEB,Shader.TileMode.CLAMP);
      puffShader=new RadialGradient(0,0,1,new int[]{0x80D5E3EF,0x39BCCFDF,0x00ABC2D5},new float[]{0,0.5f,1},Shader.TileMode.CLAMP);
      sunGlow=new RadialGradient(0,0,42*d,new int[]{0x70FFF0BD,0x00FFF0BD},null,Shader.TileMode.CLAMP);
      clip.reset();rect.set(12*d,8*d,w-12*d,207*d);clip.addRoundRect(rect,13*d,13*d,Path.Direction.CW);
    }
    boolean tick(int i){if(i==0)return true;if(i==count-1)return right-left>=minTickGap;return i%tickStride==0&&right-x(i)>=minTickGap;}
    int mix(int a,int b,float t){t=Math.max(0,Math.min(1,t));return Color.rgb((int)(Color.red(a)+(Color.red(b)-Color.red(a))*t),(int)(Color.green(a)+(Color.green(b)-Color.green(a))*t),(int)(Color.blue(a)+(Color.blue(b)-Color.blue(a))*t));}
    float x(int i){return left+step*i;}
    float labelX(String value,float at){float half=text.measureText(value)/2;return Math.max(18*d+half,Math.min(getWidth()-18*d-half,at));}
    float sample(float[] data,float at){float v=Math.max(0,Math.min(count-1,at));int a=(int)v,b=Math.min(count-1,a+1);float q=v-a;q=q*q*(3-2*q);return data[a]+(data[b]-data[a])*q;}
    float hourAt(float xx){return (xx-left)/Math.max(1,step);}
    float cloudBase(float at,float t){float coverage=sample(cover,at);return (36+coverage*83+coverage*(2.0f*(float)Math.sin(at*2.1+t*0.14)+1.3f*(float)Math.sin(at*4.7-t*0.1)))*d;}
    float rainY(float at){return (201-43*(float)(Math.log1p(Math.min(25,sample(rainfall,at)))/Math.log(26)))*d;}
    float maxWind(){float m=10;for(int i=0;i<count;i++)m=Math.max(m,f.hGust[start+i]);return m;}
    float speedY(float v){return 187*d-Math.max(0,Math.min(1,v/maxWind()))*118*d;}
    @Override protected void onDraw(Canvas c){
      super.onDraw(c);if(getWidth()==0)return;
      boolean moving=animateVisible();long now=SystemClock.elapsedRealtimeNanos();float dt=lastFrame==0?1/120f:Math.min(0.05f,(now-lastFrame)/1e9f);lastFrame=now;
      if(moving)clock+=dt;
      float ease=moving?1-(float)Math.exp(-dt/0.065f):1;
      cursor+=(cursorTarget-cursor)*ease;float modeProgress=Math.min(1,(now-modeStart)/260_000_000f);modeProgress=modeProgress*modeProgress*(3-2*modeProgress);windBlend=moving?modeFrom+((windMode?1:0)-modeFrom)*modeProgress:(windMode?1:0);
      float t=(float)clock;
      c.save();c.clipPath(clip);p.setShader(skyShader);p.setAlpha(255);c.drawRect(0,0,getWidth(),207*d,p);p.setShader(null);
      // Restrained guides keep time readable without slicing the sky into boxes.
      line.setColor(0x17FFFFFF);line.setStrokeWidth(0.6f*d);
      for(int i=0;i<count;i++)if(tick(i))c.drawLine(x(i),36*d,x(i),203*d,line);
      // A layer only while the two modes cross-fade; fully in one mode draws straight to the canvas.
      if(windBlend<0.999f){if(windBlend<=0.001f)drawWeather(c,t);else{int layer=c.saveLayerAlpha(0,8*d,getWidth(),207*d,Math.round(255*(1-windBlend)));drawWeather(c,t);c.restoreToCount(layer);}}
      if(windBlend>0.001f){if(windBlend>=0.999f)drawWind(c,t);else{int layer=c.saveLayerAlpha(0,8*d,getWidth(),207*d,Math.round(255*windBlend));drawWind(c,t);c.restoreToCount(layer);}}
      float cx=left+step*cursor;
      line.setColor(dragging?0xCCFFFFFF:0x70FFFFFF);line.setStrokeWidth(d);c.drawLine(cx,36*d,cx,203*d,line);
      p.setColor(0xFFFFFFFF);c.drawCircle(cx,202*d,2.5f*d,p);c.restore();
      for(int i=0;i<count;i++)if(tick(i)){
        text.setColor(i==selected?0xFFFFFFFF:0xBFFFFFFF);c.drawText(hours[i],labelX(hours[i],x(i)),229*d,text);
        text.setColor(0xE6FFFFFF);String v=windBlend>0.5f?windValues[i]:values[i];c.drawText(v,labelX(v,x(i)),29*d,text);
      }
      if(moving)schedule();
    }
    void drawWeather(Canvas c,float t){
      // One light source per day/night region, instead of a stack of hourly icons.
      if(clearIndex>=0){float sx=Math.max(42*d,x(clearIndex)+12*d);c.save();c.translate(sx,70*d);p.setShader(sunGlow);p.setAlpha(255);c.drawCircle(0,0,42*d,p);p.setShader(null);p.setColor(0xFFFFE3A0);c.drawCircle(0,0,10*d,p);c.restore();}
      if(moonIndex>=0){float mx=Math.min(getWidth()-40*d,x(moonIndex)-6*d);WeatherIcons.moon(c,mx,70*d,8*d);}
      // Three smooth cloud banks. Cover controls the depth; the edge only breathes gently.
      for(int bank=0;bank<3;bank++){
        path.reset();path.moveTo(10*d,36*d);path.lineTo(getWidth()-10*d,36*d);
        for(float xx=getWidth()-10*d;xx>=10*d;xx-=3*d){float at=hourAt(xx),cv=sample(cover,at);float edge=cloudBase(at,t)-(bank*7+3*(float)Math.sin(at*2.6+bank*1.7+t*0.12))*cv*d;path.lineTo(xx,edge);}
        path.close();p.setShader(cloudShader);p.setAlpha(55+bank*27);c.drawPath(path,p);p.setShader(null);
      }
      // Soft volume at the cloud edge keeps the coverage silhouette atmospheric.
      for(int j=0;j<34;j++){
        float xx=10*d+j*(getWidth()-20*d)/33f,at=hourAt(xx),cv=sample(cover,at);if(cv<0.08f)continue;
        float yy=cloudBase(at,t)-13*d;float rx=(18+cv*11)*d,ry=(10+cv*9)*d;
        c.save();c.translate(xx+(float)Math.sin(t*0.1+j)*1.5f*d,yy);c.scale(rx,ry);p.setShader(puffShader);p.setAlpha((int)(cv*100));c.drawCircle(0,0,1,p);p.setShader(null);c.restore();
      }
      // Particles sample continuous forecast amounts and spawn beneath the cloud bank.
      for(int j=0;j<130;j++){
        float seed=WeatherSky.hash(j*7.13f+3),xx=14*d+seed*(getWidth()-28*d),at=hourAt(xx);
        float mm=sample(rainfall,at),strength=Math.min(1,mm/8f),chance=Math.min(1,mm*2);
        float visibility=chance*Math.max(0,Math.min(1,(strength+0.12f-WeatherSky.hash(j*3.71f))*5));
        if(visibility<0.01f)continue;
        float cy=cloudBase(at,t)+4*d,span=Math.max(12*d,197*d-cy),phase=(WeatherSky.hash(j*1.77f)+t*(0.38f+strength*0.55f))%1;
        float yy=cy+phase*span;line.setColor(0xFFB0DEEF);line.setAlpha((int)(125*visibility*Math.min(1,phase*5)));line.setStrokeWidth((j%3==0?1.2f:0.7f)*d);
        if(sample(snowfall,at)>0.5f)c.drawCircle(xx+(float)Math.sin(t+j)*2*d,yy,1.1f*d,line);
        else c.drawLine(xx,yy,xx-1.5f*d,Math.min(199*d,yy+(4+strength*5)*d),line);
      }
      // A single continuous amount ribbon, on the same time axis as the cloud cover.
      rainArea.reset();rainArea.moveTo(12*d,203*d);
      for(float xx=12*d;xx<=getWidth()-12*d;xx+=3*d)rainArea.lineTo(xx,rainY(hourAt(xx)));
      rainArea.lineTo(getWidth()-12*d,203*d);rainArea.close();p.setShader(rainShader);p.setAlpha(255);c.drawPath(rainArea,p);p.setShader(null);
      path.reset();for(float xx=12*d;xx<=getWidth()-12*d;xx+=3*d){float yy=rainY(hourAt(xx));if(xx==12*d)path.moveTo(xx,yy);else path.lineTo(xx,yy);}
      line.setAlpha(255);line.setColor(0xDD89D8ED);line.setStrokeWidth(1.3f*d);c.drawPath(path,line);
      // One quiet bolt at the strongest storm, with a slow illumination, no flashing panel.
      int peak=-1;for(int i=0;i<count;i++)if(storm[i]>0&&(peak<0||rainfall[i]>rainfall[peak]))peak=i;
      if(peak>=0){c.save();c.translate(x(peak),132*d);c.scale(9*d,9*d);p.setColor(0xFFFFE3AD);p.setAlpha((int)(180+45*Math.sin(t*1.5)));c.drawPath(WeatherIcons.BOLT,p);c.restore();}
      p.setAlpha(255);
    }
    void drawWind(Canvas c,float t){
      path.reset();path.moveTo(left,203*d);for(float xx=left;xx<=right+1;xx+=3*d)path.lineTo(xx,speedY(sampleWind(false,hourAt(xx))));path.lineTo(right,203*d);path.close();p.setShader(windShader);p.setAlpha(255);c.drawPath(path,p);p.setShader(null);
      path.reset();for(float xx=left;xx<=right+1;xx+=3*d){float yy=speedY(sampleWind(true,hourAt(xx)));if(xx==left)path.moveTo(xx,yy);else path.lineTo(xx,yy);}
      line.setColor(0x99D9D9F1);line.setStrokeWidth(d);line.setPathEffect(gustDash);c.drawPath(path,line);line.setPathEffect(null);
      path.reset();for(float xx=left;xx<=right+1;xx+=3*d){float yy=speedY(sampleWind(false,hourAt(xx)));if(xx==left)path.moveTo(xx,yy);else path.lineTo(xx,yy);}
      line.setColor(0xFF9CE4EE);line.setStrokeWidth(2*d);c.drawPath(path,line);
      for(int j=0;j<44;j++){
        float at=(count-1)*WeatherSky.hash(j*5.31f),speed=sampleWind(false,at),cx=left+step*at;
        float yy=speedY(speed)+(WeatherSky.hash(j*1.73f)-0.5f)*42*d;
        float travel=((t*(0.15f+speed*0.007f)+WeatherSky.hash(j*3.19f))%1-0.5f)*24*d;
        int h=start+Math.round(at);c.save();c.translate(cx,yy);c.rotate(f.hDir[h]+180);
        line.setColor(0x709FDDE8);line.setStrokeWidth(0.8f*d);c.drawLine(0,travel-4*d,0,travel+4*d,line);c.restore();
      }
      for(int i=0;i<count;i++)if(tick(i)){int h=start+i;c.save();c.translate(x(i),speedY(f.hWind[h])+20*d);c.rotate(f.hDir[h]+180);line.setColor(0xCCDAF7FA);line.setStrokeWidth(1.1f*d);c.drawLine(0,4*d,0,-4*d,line);c.drawLine(-2.5f*d,-0.5f*d,0,-4*d,line);c.drawLine(2.5f*d,-0.5f*d,0,-4*d,line);c.restore();}
    }
    float sampleWind(boolean gust,float at){float v=Math.max(0,Math.min(count-1,at));int a=(int)v,b=Math.min(count-1,a+1);float q=v-a;q=q*q*(3-2*q);float[] data=gust?f.hGust:f.hWind;return data[start+a]+(data[start+b]-data[start+a])*q;}
    void describe(){
      if(scene==null)return;int h=start+selected;
      setContentDescription(hours[selected]+", "+descriptions[selected]+", "+u.deg(f.hTemp[h])+", "+Math.round(f.hPop[h])+" percent precipitation chance, "+u.precip(f.hPrecip[h])+" in this hour. Wind "+u.windText(f.hWind[h])+" from "+direction(f.hDir[h])+", gusts "+u.windText(f.hGust[h])+". Swipe forward or backward to change hour.");
    }
    @Override public boolean canScrollHorizontally(int dir){return count>1;}
    @Override public boolean onTouchEvent(MotionEvent e){
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN:downX=e.getX();downY=e.getY();dragging=false;cancelled=false;return true;
        case MotionEvent.ACTION_MOVE:
          if(cancelled)return false;
          if(!dragging&&Math.abs(e.getY()-downY)>slop&&Math.abs(e.getY()-downY)>Math.abs(e.getX()-downX)){cancelled=true;sink.endScrub();return false;}
          if(Math.abs(e.getX()-downX)>slop){dragging=true;getParent().requestDisallowInterceptTouchEvent(true);choose(Math.round((e.getX()-left)/Math.max(1,step)),true);cursorTarget=Math.max(0,Math.min(count-1,hourAt(e.getX())));}return true;
        case MotionEvent.ACTION_UP:
          if(!cancelled){choose(Math.round((e.getX()-left)/Math.max(1,step)),true);performClick();}sink.endScrub();getParent().requestDisallowInterceptTouchEvent(false);dragging=false;return true;
        case MotionEvent.ACTION_CANCEL:sink.endScrub();getParent().requestDisallowInterceptTouchEvent(false);dragging=false;return true;
      }return true;
    }
    @Override public boolean performClick(){super.performClick();return true;}
    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info){
      super.onInitializeAccessibilityNodeInfo(info);info.setClassName("android.widget.SeekBar");info.setScrollable(count>1);info.setRangeInfo(AccessibilityNodeInfo.RangeInfo.obtain(AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT,0,count-1,selected));
      if(selected<count-1)info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);if(selected>0)info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
    }
    @Override public boolean performAccessibilityAction(int action,Bundle args){
      if(action==AccessibilityNodeInfo.ACTION_SCROLL_FORWARD&&selected<count-1){choose(selected+1,false);sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_SELECTED);return true;}
      if(action==AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD&&selected>0){choose(selected-1,false);sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_SELECTED);return true;}
      return super.performAccessibilityAction(action,args);
    }
    @Override public boolean onKeyDown(int key,android.view.KeyEvent event){if(key==KeyEvent.KEYCODE_DPAD_RIGHT||key==KeyEvent.KEYCODE_DPAD_LEFT){choose(selected+(key==KeyEvent.KEYCODE_DPAD_RIGHT?1:-1),false);return true;}return super.onKeyDown(key,event);}
  }
}
