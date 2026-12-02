package dev.glint.launcher;

import android.graphics.*;
import android.text.TextPaint;
import android.text.TextUtils;
import java.util.*;

/**
 * List view: every day that has events, in order, under date headers that stick to the top as they scroll (today is
 * always listed). Loads months on demand in both directions and keeps the reading position steady as they arrive.
 */
final class CalList extends CalCanvas {
  static final int HEADER=0,EVENT=1,EMPTY=2;
  static final class Row {int type,day;CalStore.Ev ev;float y,h;String t1,t2;float tw;}
  final ArrayList<Row> rows=new ArrayList<>();int fromMonth,toMonth;float headerH,rowH;
  final TextPaint headP,todayP,titleP,subP,timeP,time2P;final Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG),sep=new Paint();
  Row pressed;

  CalList(CalAppActivity a){
    super(a);
    headP=new TextPaint(CalUi.paint(a,15,680,CalUi.LABEL));todayP=new TextPaint(CalUi.paint(a,15,680,CalUi.RED));titleP=new TextPaint(CalUi.paint(a,16,600,CalUi.LABEL));
    subP=new TextPaint(CalUi.paint(a,13.5f,450,CalUi.LABEL2));timeP=new TextPaint(CalUi.paint(a,14,520,CalUi.LABEL));time2P=new TextPaint(CalUi.paint(a,13,450,CalUi.LABEL2));
    timeP.setTextAlign(Paint.Align.RIGHT);time2P.setTextAlign(Paint.Align.RIGHT);sep.setColor(CalUi.SEP);
    headerH=CalUi.sp(a,15)+dp(20);rowH=Math.max(dp(58),CalUi.sp(a,16)+CalUi.sp(a,13.5f)+dp(26));
    int m=CalStore.monthOf(CalStore.today());fromMonth=m-1;toMonth=m+3;
    setContentDescription("Events list");
  }
  @Override float contentHeight(){return rows.isEmpty()?0:rows.get(rows.size()-1).y+rows.get(rows.size()-1).h+dp(20);}

  /** Rebuilds the rows from loaded data, keeping the row at the top of the screen where it is. */
  void rebuild(){
    int anchorDay=Integer.MIN_VALUE;float anchorY=0;
    Row top=rowAtContent(sy.shown);if(top!=null){anchorDay=top.day;Row h=firstFrom(top.day);anchorY=h==null?top.y:h.y;}
    rows.clear();float y=0;int today=CalStore.today();
    CalStore st=a.store;st.ensureDays(CalStore.firstDay(fromMonth),CalStore.firstDay(toMonth+1)-1);
    for(int dd=CalStore.firstDay(fromMonth),end=CalStore.firstDay(toMonth+1);dd<end;dd++){
      if(!st.isLoaded(dd))continue;
      List<CalStore.Ev> evs=st.day(dd);if(evs.isEmpty()&&dd!=today)continue;
      Row h=new Row();h.type=HEADER;h.day=dd;h.y=y;h.h=headerH;rows.add(h);y+=headerH;
      if(evs.isEmpty()){Row r=new Row();r.type=EMPTY;r.day=dd;r.y=y;r.h=rowH*0.8f;rows.add(r);y+=r.h;}
      for(CalStore.Ev e:evs){Row r=new Row();r.type=EVENT;r.day=dd;r.ev=e;r.y=y;r.h=rowH;rows.add(r);y+=rowH;}
    }
    sy.dim=getHeight();sy.min=0;sy.max=Math.max(0,contentHeight()-viewport());
    Row r=anchorDay==Integer.MIN_VALUE?null:firstFrom(anchorDay);
    if(r!=null)sy.shift(r.y-anchorY);
    if(!sy.moving()&&!dragging){float p=Math.max(sy.min,Math.min(sy.max,sy.pos));if(p!=sy.pos)sy.set(p);}
    invalidate();
  }
  Row firstFrom(int day){for(Row r:rows)if(r.day>=day)return r;return rows.isEmpty()?null:rows.get(rows.size()-1);}
  Row rowAtContent(float cy){int lo=0,hi=rows.size()-1,at=-1;while(lo<=hi){int mid=(lo+hi)>>>1;if(rows.get(mid).y<=cy){at=mid;lo=mid+1;}else hi=mid-1;}return at<0?null:rows.get(at);}
  /** Scrolls so a day's section (or the next day with events) is at the top. */
  void scrollToDay(int day,boolean animate){
    int m=CalStore.monthOf(day);boolean grow=false;if(m-1<fromMonth){fromMonth=m-1;grow=true;}if(m+2>toMonth){toMonth=m+2;grow=true;}
    if(grow)rebuild();
    Row r=firstFrom(day);if(r==null){pendingDay=day;return;}
    if(!a.store.isLoaded(day))pendingDay=day;
    float target=Math.max(sy.min,Math.min(sy.max,r.y));if(animate)sy.to(target);else sy.set(target);
  }
  int pendingDay=Integer.MIN_VALUE;
  void dataChanged(){rebuild();if(pendingDay!=Integer.MIN_VALUE&&a.store.isLoaded(pendingDay)){int dd=pendingDay;pendingDay=Integer.MIN_VALUE;scrollToDay(dd,false);}}

  @Override void scrolled(){
    super.scrolled();if(rows.isEmpty())return;
    // Grow the range as the ends come near.
    CalStore st=a.store;
    if(sy.shown<viewport()*1.5f&&fromMonth>CalYear.FIRST*12&&st.isLoaded(CalStore.firstDay(fromMonth))){fromMonth-=3;post(this::rebuild);}
    else if(contentHeight()-sy.shown<viewport()*2.5f&&toMonth<CalYear.LAST*12+11&&st.isLoaded(CalStore.firstDay(toMonth))){toMonth+=3;post(this::rebuild);}
    Row r=rowAtContent(sy.shown+dp(2));if(r!=null&&r.day!=lastTopDay){lastTopDay=r.day;a.levelScrolled(this);}
  }
  int lastTopDay=Integer.MIN_VALUE;
  int topDay(){Row r=rowAtContent(sy.shown+dp(2));return r==null?CalStore.today():r.day;}

  @Override void onTap(float x,float y){Row r=rowAtContent(y-padTop+sy.shown);if(r!=null&&r.type==EVENT&&y-padTop+sy.shown<r.y+r.h){Haptics.tick(this);a.openEvent(r.ev);}else if(r!=null&&r.type==HEADER){a.listToDay(r.day);}}
  @Override void pressAt(float x,float y,boolean on){Row r=on?rowAtContent(y-padTop+sy.shown):null;if(r!=null&&r.type!=EVENT)r=null;if(r!=pressed){pressed=r;invalidate();}}

  @Override protected void onDraw(Canvas c){
    c.drawColor(CalUi.BG);int w=getWidth(),h=getHeight();float hair=Math.max(1,d*0.33f);int today=CalStore.today();
    if(rows.isEmpty()){
      TextPaint p=subP;p.setTextAlign(Paint.Align.CENTER);c.drawText(a.store.canRead()?"Loading…":"",w/2f,padTop+dp(80),p);p.setTextAlign(Paint.Align.LEFT);return;
    }
    float timeX=dp(16)+Math.max(timeP.measureText("12:00 PM"),time2P.measureText("all-day"));float barX=timeX+dp(12),textX=barX+dp(14);
    int start=0;{Row t=rowAtContent(sy.shown-padTop);if(t!=null)start=rows.indexOf(t);}
    for(int i=Math.max(0,start);i<rows.size();i++){
      Row r=rows.get(i);float y=screen(r.y);if(y>h)break;if(y+r.h<0)continue;
      if(r.type==HEADER){drawHeader(c,r,y,w,today);continue;}
      if(r==pressed){fill.setColor(CalUi.FILL2);c.drawRect(0,y,w,y+r.h,fill);}
      if(r.type==EMPTY){subP.setColor(CalUi.LABEL2);c.drawText("No Events",dp(16),y+r.h/2f-(subP.ascent()+subP.descent())/2f,subP);continue;}
      CalStore.Ev e=r.ev;float mid=y+r.h/2f;
      if(e.allDay||!e.timedOn(r.day)){c.drawText("all-day",timeX,mid-(time2P.ascent()+time2P.descent())/2f,time2P);}
      else{
        String t1=r.day==e.startDay?CalText.time(a,e.begin):"…",t2=r.day==e.endDay?CalText.time(a,e.end):"…";
        c.drawText(t1,timeX,mid-dp(2),timeP);c.drawText(t2,timeX,mid+dp(2)-time2P.ascent(),time2P);
      }
      fill.setColor(e.color);c.drawRoundRect(barX,y+dp(10),barX+dp(4),y+r.h-dp(10),dp(2),dp(2),fill);
      float tw=w-textX-dp(16);
      if(r.t1==null||Math.abs(r.tw-tw)>1){r.tw=tw;r.t1=TextUtils.ellipsize(e.title,titleP,tw,TextUtils.TruncateAt.END).toString();r.t2=e.location.isEmpty()?"":TextUtils.ellipsize(e.location,subP,tw,TextUtils.TruncateAt.END).toString();}
      subP.setColor(CalUi.LABEL2);
      if(r.t2.isEmpty())c.drawText(r.t1,textX,mid-(titleP.ascent()+titleP.descent())/2f,titleP);
      else{c.drawText(r.t1,textX,mid-dp(2),titleP);c.drawText(r.t2,textX,mid+dp(3)-subP.ascent(),subP);}
      if(i+1<rows.size()&&rows.get(i+1).type!=HEADER)c.drawRect(textX,y+r.h-hair,w,y+r.h,sep);
    }
    // The current section's header sticks under the bar, pushed up by the next one.
    Row cur=rowAtContent(sy.shown+0.5f);
    if(cur!=null){
      Row head=null;for(int i=rows.indexOf(cur);i>=0;i--)if(rows.get(i).type==HEADER){head=rows.get(i);break;}
      if(head!=null&&screen(head.y)<padTop){
        float y=padTop;for(int i=rows.indexOf(head)+1;i<rows.size();i++)if(rows.get(i).type==HEADER){y=Math.min(padTop,screen(rows.get(i).y)-headerH);break;}
        drawHeader(c,head,y,w,today);
      }
    }
  }
  void drawHeader(Canvas c,Row r,float y,int w,int today){
    fill.setColor(CalUi.dark?0xFF1C1C1E:0xFFF2F2F7);c.drawRect(0,y,w,y+r.h,fill);
    float by=y+r.h/2f-(headP.ascent()+headP.descent())/2f;String date=CalText.day("EEEEMMMMd",r.day);
    if(r.day==today){String t="Today ";c.drawText(t,dp(16),by,todayP);c.drawText(date,dp(16)+todayP.measureText(t),by,headP);}
    else if(r.day==today+1){String t="Tomorrow ";headP.setColor(CalUi.LABEL);c.drawText(t,dp(16),by,headP);headP.setColor(CalUi.LABEL2);c.drawText(date,dp(16)+headP.measureText(t),by,headP);headP.setColor(CalUi.LABEL);}
    else c.drawText(date,dp(16),by,headP);
  }
}
