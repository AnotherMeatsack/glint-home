package dev.glint.launcher;

import android.graphics.*;
import android.view.View;
import java.time.LocalDate;
import java.util.List;

/**
 * Month view: months scroll continuously, each its own block (title, then its weeks) like iPhone's. Today is a red
 * disc; days with events get coloured dots. The weekday letters stay pinned in the bar above ({@link Header}).
 */
final class CalMonth extends CalCanvas {
  static final int FIRST=CalYear.FIRST*12,LAST=CalYear.LAST*12+11;
  float[] tops;float titleH,rowH,colW;
  final Paint numP,todayP,titleP,dotP=new Paint(Paint.ANTI_ALIAS_FLAG),circle=new Paint(Paint.ANTI_ALIAS_FLAG),sep=new Paint(),press=new Paint(Paint.ANTI_ALIAS_FLAG);
  int pressedDay=Integer.MIN_VALUE,selectedDay=Integer.MIN_VALUE;int lastTop=-1;

  CalMonth(CalAppActivity a){
    super(a);
    numP=CalUi.paint(a,19,480,CalUi.LABEL);numP.setTextAlign(Paint.Align.CENTER);todayP=CalUi.paint(a,19,680,0xFFFFFFFF);todayP.setTextAlign(Paint.Align.CENTER);
    titleP=CalUi.paint(a,22,700,CalUi.LABEL);circle.setColor(CalUi.RED);sep.setColor(CalUi.SEP);press.setColor(CalUi.FILL2);
    setContentDescription("Month");
  }
  @Override void measureContent(int w,int h){
    colW=w/7f;titleH=CalUi.sp(a,22)+dp(26);rowH=Math.max(dp(72),CalUi.sp(a,19)+dp(52));
    int n=LAST-FIRST+1;tops=new float[n+1];float y=0;
    for(int i=0;i<n;i++){tops[i]=y;y+=titleH+weeks(FIRST+i)*rowH;}tops[n]=y;
  }
  static int weeks(int month){int f=CalStore.firstDay(month);return (CalText.column(f)+CalStore.monthDays(month)+6)/7;}
  @Override float contentHeight(){return tops==null?0:tops[tops.length-1];}
  float top(int month){return tops==null?0:tops[Math.max(0,Math.min(LAST-FIRST,month-FIRST))];}
  int monthAtContent(float cy){
    if(tops==null)return FIRST;int lo=0,hi=LAST-FIRST;
    while(lo<hi){int mid=(lo+hi+1)>>>1;if(tops[mid]<=cy)lo=mid;else hi=mid-1;}
    return FIRST+lo;
  }
  /** The month filling the top of the screen (decides the year in the back button). */
  int topMonth(){return monthAtContent(sy.shown+dp(40));}
  int pending=Integer.MIN_VALUE;
  void showMonth(int month){if(tops==null){pending=month;return;}sy.set(Math.max(sy.min,Math.min(sy.max,top(month))));}
  void scrollToMonth(int month){sy.to(top(month));}
  @Override protected void onSizeChanged(int w,int h,int ow,int oh){
    int keep=tops!=null&&ow>0?topMonth():Integer.MIN_VALUE;super.onSizeChanged(w,h,ow,oh);
    if(pending!=Integer.MIN_VALUE){int m=pending;pending=Integer.MIN_VALUE;showMonth(m);}else if(keep!=Integer.MIN_VALUE)showMonth(keep);
  }
  RectF blockRect(int month){float t=screen(top(month));return new RectF(0,t,getWidth(),t+titleH+weeks(month)*rowH);}
  RectF rowRect(int day){int m=CalStore.monthOf(day);int row=(CalText.column(CalStore.firstDay(m))+day-CalStore.firstDay(m))/7;float t=screen(top(m)+titleH+row*rowH);return new RectF(0,t,getWidth(),t+rowH);}
  void ensureDayVisible(int day){RectF r=rowRect(day);if(r.top<padTop+dp(8)||r.bottom>getHeight()-padBottom-dp(8)){float p=sy.shown+(r.top-padTop)-viewport()*0.3f;sy.set(Math.max(sy.min,Math.min(sy.max,p)));}}
  int dayAt(float x,float y){
    float cy=y-padTop+sy.shown;int m=monthAtContent(cy);float in=cy-top(m)-titleH;if(in<0)return Integer.MIN_VALUE;
    int row=(int)(in/rowH),col=Math.max(0,Math.min(6,(int)(x/colW)));int idx=row*7+col-CalText.column(CalStore.firstDay(m));
    if(idx<0||idx>=CalStore.monthDays(m))return Integer.MIN_VALUE;return CalStore.firstDay(m)+idx;
  }
  @Override void onTap(float x,float y){int day=dayAt(x,y);if(day!=Integer.MIN_VALUE){Haptics.tick(this);selectedDay=day;a.goDay(day,rowRect(day));}}
  @Override void pressAt(float x,float y,boolean on){int dd=on?dayAt(x,y):Integer.MIN_VALUE;if(dd!=pressedDay){pressedDay=dd;invalidate();}}
  @Override void scrolled(){super.scrolled();a.levelScrolled(this);}

  @Override protected void onDraw(Canvas c){
    c.drawColor(CalUi.BG);if(tops==null)return;
    int today=CalStore.today();int thisMonth=CalStore.monthOf(today);float hair=Math.max(1,d*0.33f);
    int m=monthAtContent(Math.max(0,sy.shown-padTop));
    float numY=dp(8)+CalUi.sp(a,19)*0.5f+dp(9);float r=Math.min(colW*0.4f,CalUi.sp(a,19)*0.86f+dp(2));float asc=-(numP.ascent()+numP.descent())/2f;float dotR=dp(3);
    CalStore store=a.store;
    for(;m<=LAST;m++){
      float t=screen(top(m));if(t>getHeight())break;
      int first=CalStore.firstDay(m),n=CalStore.monthDays(m),col0=CalText.column(first);int rows=(col0+n+6)/7;
      if(t+titleH+rows*rowH<0)continue;
      // Title above the column of the 1st, as on iPhone.
      titleP.setColor(m==thisMonth?CalUi.RED:CalUi.LABEL);String name=CalText.monthName(m);float tw=titleP.measureText(name);
      float tx=Math.max(dp(12),Math.min(getWidth()-tw-dp(12),col0*colW+colW/2f-CalUi.sp(a,9)));
      c.drawText(name,tx,t+titleH-dp(14),titleP);
      for(int row=0;row<rows;row++){
        float ry=t+titleH+row*rowH;if(ry>getHeight())break;if(ry+rowH<0)continue;
        int c0=row==0?col0:0,c1=Math.min(6,col0+n-1-row*7);
        c.drawRect(c0*colW,ry,(c1+1)*colW,ry+hair,sep);
        for(int col=c0;col<=c1;col++){
          int day=first+row*7+col-col0;float cx=(col+0.5f)*colW,cy=ry+numY;String num=CalYear.NUM[day-first+1];
          if(day==pressedDay){c.drawCircle(cx,cy,r,press);}
          if(day==today){c.drawCircle(cx,cy,r,circle);c.drawText(num,cx,cy+asc,todayP);}
          else{numP.setColor(CalText.weekend(day)?CalUi.WEEKEND:CalUi.LABEL);c.drawText(num,cx,cy+asc,numP);}
          List<CalStore.Ev> evs=store.day(day);
          if(!evs.isEmpty()){
            int k=0;int[] cols=dotColors;
            for(CalStore.Ev e:evs){boolean dup=false;for(int j=0;j<k;j++)if(cols[j]==e.color){dup=true;break;}if(dup)continue;cols[k++]=e.color;if(k==3)break;}
            float span=(k-1)*dotR*2.8f,dx=cx-span/2f,dy=cy+r+dp(9);
            for(int j=0;j<k;j++){dotP.setColor(CalUi.dark?CalUi.mix(cols[j],0xFFFFFFFF,0.1f):cols[j]);c.drawCircle(dx+j*dotR*2.8f,dy,dotR,dotP);}
          }
        }
      }
    }
  }
  final int[] dotColors=new int[3];

  /** The weekday letters pinned under the navigation bar. */
  static final class Header extends View {
    final Paint p;final String[] letters;
    Header(CalAppActivity a){super(a);p=CalUi.paint(a,12.5f,560,CalUi.LABEL);p.setTextAlign(Paint.Align.CENTER);letters=CalText.weekdayLetters();setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
    @Override protected void onDraw(Canvas c){
      float w=getWidth()/7f,y=getHeight()/2f-(p.ascent()+p.descent())/2f;int first=CalText.firstWeekday();
      for(int i=0;i<7;i++){int dow=((first-1+i)%7)+1;p.setColor(dow>=6?CalUi.WEEKEND:CalUi.LABEL);c.drawText(letters[i],(i+0.5f)*w,y,p);}
    }
  }
  static int dayOfEpoch(LocalDate d){return (int)d.toEpochDay();}
}
