package dev.glint.launcher;

import android.graphics.*;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.*;
import java.util.*;

/**
 * Day view: an hour grid that pages sideways between days and scrolls vertically (one vertical offset shared by all
 * days, like iPhone), an all-day band, the red now line, overlapping events side by side, and drag-to-move: hold an
 * event to lift it, drag it in 15-minute steps (a haptic tick per step), auto-scrolling at the edges and carrying it to
 * the previous or next day when held at the side. The week strip with the date lives in the bar ({@link Strip}).
 */
final class CalDay extends View {
  final CalAppActivity a;final float d;final int slop;
  final CalScroll sx,sy;int origin;float padTop,padBottom;
  float hourH,gutter,gridPadTop,allDayRowH;int lastDay=Integer.MIN_VALUE;
  final Paint hourP,line=new Paint(),nowP=new Paint(Paint.ANTI_ALIAS_FLAG),fill=new Paint(Paint.ANTI_ALIAS_FLAG),bar=new Paint(Paint.ANTI_ALIAS_FLAG),nowText,allDayLabel;
  final TextPaint titleP,subP,adP;
  final HashMap<Integer,Layout> layouts=new HashMap<>();

  CalDay(CalAppActivity a){
    super(a);this.a=a;d=a.getResources().getDisplayMetrics().density;slop=ViewConfiguration.get(a).getScaledTouchSlop();setFocusable(false);
    sx=new CalScroll(this,v->{invalidate();pageMoved();});sx.page=1;sx.min=-1e7f;sx.max=1e7f;sx.settled=this::rebase;
    sy=new CalScroll(this,v->{invalidate();a.chromeInvalidate();});
    hourP=CalUi.paint(a,11.5f,520,CalUi.LABEL2);hourP.setTextAlign(Paint.Align.RIGHT);
    nowText=CalUi.paint(a,11.5f,700,0xFFFFFFFF);nowText.setTextAlign(Paint.Align.CENTER);allDayLabel=CalUi.paint(a,11.5f,520,CalUi.LABEL2);allDayLabel.setTextAlign(Paint.Align.RIGHT);
    line.setColor(CalUi.GRID);nowP.setColor(CalUi.RED);
    titleP=new TextPaint(CalUi.paint(a,13,680,CalUi.LABEL));subP=new TextPaint(CalUi.paint(a,12,480,CalUi.LABEL));adP=new TextPaint(CalUi.paint(a,12.5f,620,CalUi.LABEL));
    hourH=Math.max(dp(54),CalUi.sp(a,12)*4.6f);gutter=Math.max(dp(56),hourP.measureText("12 PM")+dp(16));gridPadTop=dp(12);allDayRowH=Math.max(dp(24),CalUi.sp(a,12.5f)+dp(10));
    origin=CalStore.today();
  }
  int dp(float v){return Math.round(v*d);}

  // ---------------------------------------------------------------------------------------------------------------
  // Days and paging
  float exact(){return origin+sx.shown/Math.max(1,getWidth());}
  int day(){return origin+Math.round(sx.shown/Math.max(1,getWidth()));}
  int goTarget=Integer.MIN_VALUE;
  void rebase(){goTarget=Integer.MIN_VALUE;int w=getWidth();if(w==0)return;int dd=day();if(Math.abs(sx.shown-(dd-origin)*w)<1){origin=dd;sx.set(0);}a.dayChanged(dd,true);}
  /** Shows a day immediately (scroll position kept). */
  void show(int day){origin=day;sx.set(0);pageMoved();a.dayChanged(day,true);}
  /** Slides to a nearby day, or jumps to a distant one. */
  void go(int day){
    int w=getWidth();if(w==0||!StudioMotion.enabled(a)||Math.abs(day-day())>7){show(day);return;}
    goTarget=day;float target=(day-origin)*w;sx.to(target,new float[]{0.42f,1f});
  }
  /** While sliding to a tapped day, the days passed on the way don't flash in the week strip. */
  void pageMoved(){int dd=day();if(dd!=lastDay){lastDay=dd;if(goTarget==Integer.MIN_VALUE||dd==goTarget)a.dayChanged(dd,false);}}
  /** Scrolls the hours so the morning (or now, for today) is in view. */
  void scrollToWorkday(int day){scrollToWorkday(day,false);}
  void scrollToWorkday(int day,boolean animate){
    if(getHeight()==0){pendingScroll=day;return;}
    int min=day==CalStore.today()?Math.max(0,CalStore.minuteOf(System.currentTimeMillis())-90):7*60+30;
    List<CalStore.Ev> evs=a.store.day(day);for(CalStore.Ev e:evs)if(e.timedOn(day)){min=Math.min(min,Math.max(0,e.from(day)-30));break;}
    float target=Math.max(sy.min,Math.min(sy.max,minuteY(min)-gridPadTop));if(animate)sy.to(target);else sy.set(target);
  }
  int pendingScroll=Integer.MIN_VALUE;

  void insets(float top,float bottom){padTop=top;padBottom=bottom;bounds();invalidate();}
  float allDayH(){int rows=0;float f=exact();for(int dd=(int)Math.floor(f);dd<=(int)Math.ceil(f);dd++){Layout l=layout(dd);if(l!=null)rows=Math.max(rows,Math.min(4,l.allDay.size()));}return rows==0?0:rows*allDayRowH+dp(8);}
  float gridTop(){return padTop+allDayH();}
  float contentH(){return 24*hourH+gridPadTop*2;}
  void bounds(){float vp=Math.max(1,getHeight()-padTop-padBottom-allDayH());sy.dim=getHeight();sy.bounds(0,Math.max(0,contentH()-vp));}
  float minuteY(int m){return gridPadTop+m/60f*hourH;}
  @Override protected void onSizeChanged(int w,int h,int ow,int oh){
    super.onSizeChanged(w,h,ow,oh);sx.page=Math.max(1,w);if(ow>0&&w!=ow){origin=day();sx.set(0);}layouts.clear();bounds();
    if(pendingScroll!=Integer.MIN_VALUE){int dd=pendingScroll;pendingScroll=Integer.MIN_VALUE;scrollToWorkday(dd);}
  }
  void dataChanged(){
    layouts.clear();
    if(pendingMove!=null){boolean still=false;for(CalStore.Ev e:a.store.day(pendingMove.it.ev.startDay))if(e.key().equals(pendingMove.key)){still=true;break;}if(!still)pendingMove=null;}
    bounds();invalidate();
  }
  void settleX(){int w=getWidth();if(w==0)return;float near=Math.round(sx.shown/w)*(float)w;if(Math.abs(sx.shown-near)>0.5f)sx.release(0);}

  // ---------------------------------------------------------------------------------------------------------------
  // Layout: overlapping events share the width in columns, each widened into free columns to its right.
  static final class Item {CalStore.Ev ev;int from,to,col,span,cols;float x0,x1,y0,y1;String t1,t2;float tw;boolean oneLine;}
  static final class Layout {final ArrayList<Item> timed=new ArrayList<>();final ArrayList<CalStore.Ev> allDay=new ArrayList<>();}
  Layout layout(int day){
    Layout l=layouts.get(day);if(l!=null)return l;if(!a.store.isLoaded(day)){a.store.day(day);return null;}
    l=new Layout();List<CalStore.Ev> evs=a.store.day(day);
    ArrayList<Item> items=new ArrayList<>();
    for(CalStore.Ev e:evs){if(!e.timedOn(day)){l.allDay.add(e);continue;}Item it=new Item();it.ev=e;it.from=e.from(day);it.to=Math.max(it.from+20,e.to(day));items.add(it);}
    items.sort((x,y)->x.from!=y.from?Integer.compare(x.from,y.from):Integer.compare(y.to,x.to));
    ArrayList<Item> cluster=new ArrayList<>();int clusterEnd=-1;ArrayList<Integer> colEnds=new ArrayList<>();
    for(Item it:items){
      if(it.from>=clusterEnd&&!cluster.isEmpty()){finish(cluster,colEnds.size());cluster.clear();colEnds.clear();}
      int col=-1;for(int k=0;k<colEnds.size();k++)if(colEnds.get(k)<=it.from){col=k;break;}
      if(col<0){col=colEnds.size();colEnds.add(it.to);}else colEnds.set(col,it.to);
      it.col=col;cluster.add(it);clusterEnd=Math.max(clusterEnd,it.to);
    }
    if(!cluster.isEmpty())finish(cluster,colEnds.size());
    l.timed.addAll(items);layouts.put(day,l);return l;
  }
  static void finish(ArrayList<Item> cluster,int cols){
    for(Item it:cluster){
      it.cols=cols;it.span=1;
      for(int c=it.col+1;c<cols;c++){boolean free=true;for(Item o:cluster)if(o.col==c&&o.from<it.to&&o.to>it.from){free=false;break;}if(!free)break;it.span++;}
    }
  }

  // ---------------------------------------------------------------------------------------------------------------
  @Override protected void onDraw(Canvas c){
    c.drawColor(CalUi.BG);int w=getWidth(),h=getHeight();if(w==0)return;
    float f=exact();int d0=(int)Math.floor(f),d1=(int)Math.ceil(f);float gt=gridTop();
    if(Math.abs(allDayH()-lastAllDay)>0.5f){lastAllDay=allDayH();bounds();}
    for(int dd=d0;dd<=d1;dd++){
      float ox=(dd-f)*w;if(ox>=w||ox<=-w)continue;
      c.save();c.translate(ox,0);
      c.save();c.clipRect(0,gt,w,h);drawGrid(c,dd,gt);c.restore();
      drawAllDay(c,dd);
      c.restore();
    }
    if(drag!=null)drawDrag(c,gt);
  }
  float lastAllDay;

  void drawGrid(Canvas c,int day,float gt){
    int w=getWidth(),h=getHeight();float off=gt-sy.shown;float hair=Math.max(1,d*0.5f);boolean today=day==CalStore.today();
    int nowMin=today?CalStore.minuteOf(System.currentTimeMillis()):-100;
    float asc=-(hourP.ascent()+hourP.descent())/2f;
    for(int hr=0;hr<=24;hr++){
      float y=off+minuteY(hr*60);if(y<gt-hourH||y>h+hourH)continue;
      c.drawRect(gutter,y-hair/2,w,y+hair/2,line);
      if(Math.abs(hr*60-nowMin)>13||!today)c.drawText(CalText.hour(a,hr),gutter-dp(8),y+asc,hourP);
    }
    Layout l=layout(day);
    if(l!=null){
      float areaL=gutter+dp(3),areaW=w-areaL-dp(6);
      for(Item it:l.timed){
        if(drag!=null&&drag.it.ev==it.ev)continue;
        boolean moved=pendingMove!=null&&pendingMove.key.equals(it.ev.key());
        if(moved)continue;
        float colW=areaW/Math.max(1,it.cols);
        it.x0=areaL+it.col*colW;it.x1=it.span+it.col>=it.cols?areaL+areaW:areaL+(it.col+it.span)*colW+dp(4);
        it.y0=off+minuteY(it.from)+dp(1);it.y1=off+minuteY(it.to)-dp(1);
        if(it.y1<gt||it.y0>h)continue;
        drawEvent(c,it,it.x0,it.y0,it.x1,it.y1,it==pressed,1f);
      }
    }
    if(pendingMove!=null&&pendingMove.day==day){Item it=pendingMove.it;float hgt=it.y1-it.y0;float y0=off+minuteY(pendingMove.min)+dp(1);drawEvent(c,it,gutter+dp(3),y0,w-dp(6),y0+hgt,false,1f);}
    if(today){
      float y=off+minuteY(nowMin);
      c.drawRect(gutter,y-dp(1),w,y+dp(1),nowP);
      String t=CalText.time(a,System.currentTimeMillis());float tw=nowText.measureText(t)+dp(10),th=CalUi.sp(a,11.5f)+dp(6);
      float cx=gutter-dp(6)-tw/2f;c.drawRoundRect(cx-tw/2f,y-th/2f,cx+tw/2f,y+th/2f,th/2f,th/2f,nowP);c.drawText(t,cx,y-(nowText.ascent()+nowText.descent())/2f,nowText);
    }
  }
  Item pressed;

  void drawEvent(Canvas c,Item it,float x0,float y0,float x1,float y1,boolean press,float lift){
    int color=it.ev.color;float r=dp(5);
    fill.setColor(press?CalUi.mix(CalUi.eventFill(color),color,0.25f):CalUi.eventFill(color));
    if(it.ev.invited||it.ev.tentative){fill.setColor(CalUi.alpha(CalUi.eventFill(color),0.6f));}
    c.drawRoundRect(x0,y0,x1,y1,r,r,fill);
    bar.setColor(color);c.save();c.clipRect(x0,y0,x0+dp(3.5f),y1);c.drawRoundRect(x0,y0,x1,y1,r,r,bar);c.restore();
    float tw=x1-x0-dp(10);if(tw<dp(10))return;
    if(it.t1==null||Math.abs(it.tw-tw)>1){
      it.tw=tw;String sub=it.ev.location.isEmpty()?CalText.time(a,it.ev.begin):it.ev.location;
      it.oneLine=(y1-y0)<CalUi.sp(a,13)*2.4f+dp(6);
      if(it.oneLine){String time=CalText.time(a,it.ev.begin);it.t1=TextUtils.ellipsize(it.ev.title,titleP,tw*0.72f,TextUtils.TruncateAt.END).toString();float used=titleP.measureText(it.t1)+dp(6);it.t2=used<tw?TextUtils.ellipsize(time,subP,tw-used,TextUtils.TruncateAt.END).toString():"";}
      else{it.t1=TextUtils.ellipsize(it.ev.title,titleP,tw,TextUtils.TruncateAt.END).toString();it.t2=TextUtils.ellipsize(sub,subP,tw,TextUtils.TruncateAt.END).toString();}
    }
    int tc=CalUi.eventText(color);titleP.setColor(tc);subP.setColor(CalUi.alpha(tc,0.85f));
    c.save();c.clipRect(x0,y0,x1,y1);
    float tx=x0+dp(8),ty=y0+dp(3)-titleP.ascent();
    c.drawText(it.t1,tx,ty,titleP);
    if(it.oneLine){if(!it.t2.isEmpty())c.drawText(it.t2,tx+titleP.measureText(it.t1)+dp(6),ty,subP);}
    else if(ty+titleP.descent()+dp(2)-subP.ascent()<y1)c.drawText(it.t2,tx,ty+titleP.descent()+dp(2)-subP.ascent(),subP);
    c.restore();
  }

  void drawAllDay(Canvas c,int day){
    float ah=allDayH();if(ah<=0)return;Layout l=layout(day);float top=padTop;int w=getWidth();
    fill.setColor(CalUi.BG);c.drawRect(0,top,w,top+ah,fill);
    c.drawRect(0,top+ah-Math.max(1,d*0.5f),w,top+ah,line);
    if(l==null||l.allDay.isEmpty())return;
    c.drawText("all-day",gutter-dp(8),top+dp(4)+allDayRowH/2f-(allDayLabel.ascent()+allDayLabel.descent())/2f,allDayLabel);
    int n=Math.min(4,l.allDay.size());
    for(int i=0;i<n;i++){
      CalStore.Ev e=l.allDay.get(i);float y0=top+dp(4)+i*allDayRowH,y1=y0+allDayRowH-dp(3),x0=gutter+dp(3),x1=w-dp(6);
      boolean more=i==3&&l.allDay.size()>4;
      fill.setColor(CalUi.eventFill(e.color));c.drawRoundRect(x0,y0,x1,y1,dp(5),dp(5),fill);
      adP.setColor(CalUi.eventText(e.color));
      String t=more?"+"+(l.allDay.size()-3)+" more":e.title;
      c.drawText(TextUtils.ellipsize(t,adP,x1-x0-dp(16),TextUtils.TruncateAt.END).toString(),x0+dp(8),(y0+y1)/2f-(adP.ascent()+adP.descent())/2f,adP);
    }
  }

  // ---------------------------------------------------------------------------------------------------------------
  // Touch: one axis at a time; tap opens, hold lifts an event (or makes a new one on an empty slot).
  VelocityTracker vt;float downX,downY,lastX,lastY;int mode;boolean caught,touching;static final int NONE=0,H=1,V=2,DRAG=3,DONE=4;
  final Runnable hold=this::onHold;
  @Override public boolean onTouchEvent(MotionEvent e){
    if(vt==null)vt=VelocityTracker.obtain();
    switch(e.getActionMasked()){
      case MotionEvent.ACTION_DOWN:{
        vt.clear();vt.addMovement(e);downX=lastX=e.getX();downY=lastY=e.getY();mode=NONE;touching=true;
        boolean a1=sx.down(),a2=sy.down();caught=a1||a2;goTarget=Integer.MIN_VALUE;
        if(!caught){pressed=itemAt(downX,downY);invalidate();postDelayed(hold,400);}
        return true;
      }
      case MotionEvent.ACTION_MOVE:{
        vt.addMovement(e);float x=e.getX(),y=e.getY();
        if(mode==DRAG){dragTo(x,y);return true;}
        if(mode==NONE){float dx=x-downX,dy=y-downY;
          if(Math.abs(dx)>slop&&Math.abs(dx)>Math.abs(dy)){mode=H;lastX=x;}else if(Math.abs(dy)>slop){mode=V;lastY=y;}
          if(mode!=NONE){removeCallbacks(hold);if(pressed!=null){pressed=null;invalidate();}}
        }
        if(mode==H){sx.drag(-(x-lastX));lastX=x;}
        else if(mode==V){sy.drag(-(y-lastY));lastY=y;}
        return true;
      }
      case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:{
        boolean cancel=e.getActionMasked()==MotionEvent.ACTION_CANCEL;touching=false;
        vt.addMovement(e);vt.computeCurrentVelocity(1000,14000*d);removeCallbacks(hold);
        if(mode==DRAG){dragEnd(cancel);}
        else if(mode==H)sx.release(cancel?0:-vt.getXVelocity());
        else if(mode==V){sy.release(cancel?0:-vt.getYVelocity());settleX();}
        else{settleX();sy.release(0);if(!cancel&&!caught&&mode==NONE)tap(e.getX(),e.getY());}
        if(pressed!=null){pressed=null;invalidate();}
        mode=NONE;return true;
      }
    }
    return true;
  }
  void tap(float x,float y){
    CalStore.Ev ad=allDayAt(x,y);if(ad!=null){Haptics.tick(this);a.openEvent(ad);return;}
    Item it=itemAt(x,y);if(it!=null){a.openEvent(it.ev);}
  }
  Item itemAt(float x,float y){
    if(y<gridTop()||y>getHeight())return null;Layout l=layout(day());if(l==null)return null;
    for(int i=l.timed.size()-1;i>=0;i--){Item it=l.timed.get(i);if(x>=it.x0&&x<=it.x1&&y>=it.y0&&y<=Math.max(it.y1,it.y0+dp(22)))return it;}
    return null;
  }
  CalStore.Ev allDayAt(float x,float y){
    float ah=allDayH();if(ah<=0||y<padTop||y>padTop+ah||x<gutter)return null;Layout l=layout(day());if(l==null||l.allDay.isEmpty())return null;
    int i=(int)((y-padTop-dp(4))/allDayRowH);if(i<0)return null;if(i>=Math.min(4,l.allDay.size()))return null;
    if(i==3&&l.allDay.size()>4){a.toggleList(day());return null;}
    return l.allDay.get(i);
  }

  // Drag to move
  static final class Drag {Item it;int day,min,startMin,startDay,dur;float grabY,x0,x1,h;long edgeSince;int edgeDir;}
  static final class Pending {String key;int day,min;Item it;}
  Drag drag;Pending pendingMove;float fingerX,fingerY;
  void onHold(){
    if(mode!=NONE)return;
    Item it=itemAt(downX,downY);
    if(it==null){
      if(downY<gridTop()||downX<gutter)return;
      int min=(int)((downY-gridTop()+sy.shown-gridPadTop)/hourH*60);min=Math.max(0,Math.min(1440-60,Math.round(min/15f)*15));
      Haptics.pick(this);mode=DONE;pressed=null;invalidate();
      long s=CalStore.at(day(),min);a.newEvent(s,s+3600000L,false);return;
    }
    CalStore.Cal cal=a.store.cal(it.ev.cal);
    if(cal==null||!cal.writable()){mode=DONE;pressed=null;invalidate();Haptics.tick(this);a.banner("“"+(cal==null?"This calendar":cal.name)+"” is read-only on this phone");return;}
    if(it.ev.endDay!=it.ev.startDay){mode=DONE;pressed=null;invalidate();a.banner("Open the event to change a multi-day event");return;}
    Drag g=new Drag();g.it=it;g.day=day();g.startDay=g.day;g.startMin=it.from;g.min=it.from;g.dur=Math.max(15,it.ev.endMin-it.ev.startMin);
    g.x0=it.x0;g.x1=it.x1;g.h=Math.max(it.y1-it.y0,dp(22));g.grabY=downY-it.y0;
    drag=g;mode=DRAG;pressed=null;fingerX=downX;fingerY=downY;Haptics.pick(this);
    lift=1f;liftSpring().snapQuiet(0);liftSpring().to(1);
    getParent().requestDisallowInterceptTouchEvent(true);
    postOnAnimation(edgeLoop);invalidate();
  }
  float lift;Spring liftS;
  Spring liftSpring(){if(liftS==null)liftS=new Spring(this,0,v->{lift=v;invalidate();},0.002f).tune(new float[]{0.3f,0.7f});return liftS;}
  void dragTo(float x,float y){fingerX=x;fingerY=y;updateDrag();}
  void updateDrag(){
    Drag g=drag;if(g==null)return;
    float top=fingerY-g.grabY;   // where the block's top would be
    int min=Math.round(((top-gridTop()+sy.shown-gridPadTop)/hourH*60)/15f)*15;min=Math.max(0,Math.min(1440-Math.min(g.dur,1440),min));
    if(min!=g.min){g.min=min;Haptics.tick(this);}
    invalidate();
  }
  /** Auto-scroll near the top and bottom, and carry the event to the next or previous day when held at a side. */
  final Runnable edgeLoop=new Runnable(){public void run(){
    Drag g=drag;if(g==null)return;
    float gt=gridTop(),bottom=getHeight()-padBottom,zone=dp(56),speed=0;
    if(fingerY<gt+zone)speed=-(1-(fingerY-gt)/zone);else if(fingerY>bottom-zone)speed=1-(bottom-fingerY)/zone;
    if(speed!=0){speed=Math.max(-1.4f,Math.min(1.4f,speed));float before=sy.shown;sy.set(Math.max(sy.min,Math.min(sy.max,sy.shown+speed*dp(9))));if(sy.shown!=before)updateDrag();}
    int dir=fingerX<dp(30)?-1:fingerX>getWidth()-dp(30)?1:0;long now=android.os.SystemClock.uptimeMillis();
    if(dir!=g.edgeDir){g.edgeDir=dir;g.edgeSince=now;}
    else if(dir!=0&&now-g.edgeSince>550&&!sx.moving()){g.edgeSince=now;g.day+=dir;Haptics.tick(CalDay.this);go(g.day);}
    postOnAnimation(this);
  }};
  void drawDrag(Canvas c,float gt){
    Drag g=drag;float off=gt-sy.shown;int w=getWidth();
    float y0=off+minuteY(g.min)+dp(1),y1=y0+Math.max(dp(22),g.dur/60f*hourH-dp(2));
    float x0=gutter+dp(3),x1=w-dp(6);
    c.save();c.clipRect(0,gt,w,getHeight());
    float s=1+0.03f*lift;c.scale(s,s,(x0+x1)/2f,(y0+y1)/2f);
    fill.setColor(0x33000000);fill.setShadowLayer(dp(14)*lift,0,dp(6)*lift,CalUi.dark?0x99000000:0x40000000);c.drawRoundRect(x0,y0,x1,y1,dp(5),dp(5),fill);fill.clearShadowLayer();
    g.it.t1=null;drawEvent(c,g.it,x0,y0,x1,y1,false,lift);g.it.t1=null;
    c.restore();
    // The time it would move to, by the block's top in the gutter.
    String t=CalText.time(a,g.day,g.min);float tw=nowText.measureText(t)+dp(10),th=CalUi.sp(a,11.5f)+dp(6);float cx=gutter-dp(6)-tw/2f;
    fill.setColor(CalUi.LABEL);c.drawRoundRect(cx-tw/2f,y0-th/2f,cx+tw/2f,y0+th/2f,th/2f,th/2f,fill);nowText.setColor(CalUi.BG);c.drawText(t,cx,y0-(nowText.ascent()+nowText.descent())/2f,nowText);nowText.setColor(0xFFFFFFFF);
  }
  void dragEnd(boolean cancel){
    Drag g=drag;drag=null;removeCallbacks(edgeLoop);getParent().requestDisallowInterceptTouchEvent(false);if(g==null)return;
    Haptics.drop(this);
    if(cancel||(g.min==g.startMin&&g.day==g.startDay)){if(g.day!=day())go(g.startDay);invalidate();return;}
    CalStore.Ev ev=g.it.ev;long begin=CalStore.at(g.day,g.min),end=begin+(ev.end-ev.begin);
    Pending p=new Pending();p.key=ev.key();p.day=g.day;p.min=g.min;p.it=g.it;pendingMove=p;invalidate();
    postDelayed(()->{if(pendingMove==p){pendingMove=null;invalidate();}},5000);
    a.moveEvent(ev,begin,end,ok->{if(!ok&&pendingMove==p){pendingMove=null;invalidate();}});
  }

  // ===============================================================================================================
  /** The week strip under the navigation bar: weekday letters, the week's dates (swipe for other weeks) and the date. */
  static final class Strip extends View {
    final CalAppActivity a;final CalScroll s;int origin;int selected;final float d;final int slop;
    final Paint letterP,numP,selP,circle=new Paint(Paint.ANTI_ALIAS_FLAG),dateP,line=new Paint();final String[] letters;
    float lettersH,numsH,dateH;
    Strip(CalAppActivity a){
      super(a);this.a=a;d=a.getResources().getDisplayMetrics().density;slop=ViewConfiguration.get(a).getScaledTouchSlop();
      s=new CalScroll(this,v->invalidate());s.page=1;s.min=-1e7f;s.max=1e7f;s.settled=this::settled;
      letterP=CalUi.paint(a,11,560,CalUi.LABEL2);letterP.setTextAlign(Paint.Align.CENTER);numP=CalUi.paint(a,19,500,CalUi.LABEL);numP.setTextAlign(Paint.Align.CENTER);
      selP=CalUi.paint(a,19,700,0xFFFFFFFF);selP.setTextAlign(Paint.Align.CENTER);dateP=CalUi.paint(a,15,500,CalUi.LABEL);dateP.setTextAlign(Paint.Align.CENTER);
      letters=CalText.weekdayLetters();line.setColor(CalUi.SEP);
      lettersH=CalUi.sp(a,11)+Math.round(8*d);numsH=Math.max(Math.round(42*d),CalUi.sp(a,19)+Math.round(20*d));dateH=CalUi.sp(a,15)+Math.round(16*d);
      selected=CalStore.today();origin=CalText.weekStart(selected);
    }
    int height(){return Math.round(lettersH+numsH+dateH);}
    @Override protected void onSizeChanged(int w,int h,int ow,int oh){super.onSizeChanged(w,h,ow,oh);s.page=Math.max(1,w);if(ow>0&&w!=ow){origin=week();s.set(0);}}
    int week(){return origin+7*Math.round(s.shown/Math.max(1,getWidth()));}
    void select(int day,boolean animate){
      selected=day;int ws=CalText.weekStart(day);int w=getWidth();
      if(ws!=week()){if(animate&&w>0&&Math.abs(ws-week())<=21&&StudioMotion.enabled(a)){s.to((ws-origin)/7f*w,new float[]{0.42f,1f});}else{origin=ws;s.set(0);}}
      setContentDescription(CalText.day("EEEEMMMMdyyyy",day));invalidate();
    }
    void settled(){int w=getWidth();if(w==0)return;int ws=week();
      if(Math.abs(s.shown-(ws-origin)/7f*w)<1){origin=ws;s.set(0);}
      boolean swiped=userSwiped;userSwiped=false;
      if(swiped&&CalText.weekStart(selected)!=ws){int day=ws+CalText.column(selected);selected=day;Haptics.tick(this);a.stripPicked(day,false);}
      invalidate();}
    boolean userSwiped;int dateFor=Integer.MIN_VALUE;String dateText="";
    @Override protected void onDraw(Canvas c){
      int w=getWidth();float cw=w/7f;int today=CalStore.today();
      float ly=lettersH/2f+Math.round(2*d)-(letterP.ascent()+letterP.descent())/2f;int first=CalText.firstWeekday();
      for(int i=0;i<7;i++){int dow=((first-1+i)%7)+1;letterP.setColor(dow>=6?CalUi.WEEKEND:CalUi.LABEL2);c.drawText(letters[i],(i+0.5f)*cw,ly,letterP);}
      float f=s.shown/Math.max(1,w);int p0=(int)Math.floor(f),p1=(int)Math.ceil(f);float cy=lettersH+numsH/2f,r=Math.min(cw*0.4f,numsH*0.46f);
      for(int p=p0;p<=p1;p++){
        float ox=(p-f)*w;if(ox>=w||ox<=-w)continue;int ws=origin+7*p;
        for(int i=0;i<7;i++){
          int day=ws+i;float cx=ox+(i+0.5f)*cw;String num=CalYear.NUM[java.time.LocalDate.ofEpochDay(day).getDayOfMonth()];
          float asc=-(numP.ascent()+numP.descent())/2f;
          if(day==selected){circle.setColor(day==today?CalUi.RED:CalUi.LABEL);c.drawCircle(cx,cy,r,circle);selP.setColor(day==today?0xFFFFFFFF:CalUi.BG);c.drawText(num,cx,cy+asc,selP);}
          else{numP.setColor(day==today?CalUi.RED:CalText.weekend(day)?CalUi.WEEKEND:CalUi.LABEL);c.drawText(num,cx,cy+asc,numP);}
        }
      }
      if(dateFor!=selected){dateFor=selected;dateText=CalText.day("EEEEMMMMdyyyy",selected);}
      c.drawText(dateText,w/2f,lettersH+numsH+dateH/2f-(dateP.ascent()+dateP.descent())/2f,dateP);
    }
    VelocityTracker vt;float downX,lastX;boolean dragging,caught;
    @Override public boolean onTouchEvent(MotionEvent e){
      if(vt==null)vt=VelocityTracker.obtain();
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN:vt.clear();vt.addMovement(e);downX=lastX=e.getX();dragging=false;caught=s.down();return true;
        case MotionEvent.ACTION_MOVE:vt.addMovement(e);if(!dragging&&Math.abs(e.getX()-downX)>slop){dragging=true;lastX=e.getX();getParent().requestDisallowInterceptTouchEvent(true);}
          if(dragging){s.drag(-(e.getX()-lastX));lastX=e.getX();}return true;
        case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:
          vt.addMovement(e);vt.computeCurrentVelocity(1000,14000*d);
          if(dragging){userSwiped=true;s.release(e.getActionMasked()==MotionEvent.ACTION_CANCEL?0:-vt.getXVelocity());}
          else{s.release(0);if(!caught&&e.getActionMasked()==MotionEvent.ACTION_UP&&e.getY()>lettersH&&e.getY()<lettersH+numsH){int i=Math.max(0,Math.min(6,(int)(e.getX()/(getWidth()/7f))));int day=week()+i;if(day!=selected){Haptics.tick(this);selected=day;invalidate();a.stripPicked(day,true);}}}
          dragging=false;return true;
      }
      return true;
    }
  }
}
