package dev.glint.launcher;

import android.graphics.*;
import java.time.LocalDate;

/** Year view: years stacked vertically, each a large year number over twelve small months. Tap a month to zoom in. */
final class CalYear extends CalCanvas {
  static final int FIRST=1950,LAST=2100;
  float titleH,blockH,miniW,miniH,gapX,margin,cellW,cellH,nameH;
  final Paint yearP,monthP,dayP,todayP,circle=new Paint(Paint.ANTI_ALIAS_FLAG),sep=new Paint();
  static final String[] NUM=new String[32];static{for(int i=0;i<32;i++)NUM[i]=String.valueOf(i);}
  int pressedMonth=-1;

  CalYear(CalAppActivity a){
    super(a);
    yearP=CalUi.paint(a,32,720,CalUi.LABEL);monthP=CalUi.paint(a,16,680,CalUi.LABEL);dayP=CalUi.paint(a,9.5f,560,CalUi.LABEL);todayP=CalUi.paint(a,9.5f,720,0xFFFFFFFF);
    dayP.setTextAlign(Paint.Align.CENTER);todayP.setTextAlign(Paint.Align.CENTER);circle.setColor(CalUi.RED);sep.setColor(CalUi.SEP);
    setContentDescription("Year");
  }
  @Override void measureContent(int w,int h){
    margin=dp(14);gapX=dp(16);miniW=(w-2*margin-2*gapX)/3f;cellW=miniW/7f;cellH=Math.max(cellW*0.95f,CalUi.sp(a,12.5f));
    nameH=CalUi.sp(a,16)+dp(10);miniH=nameH+6*cellH+dp(18);titleH=CalUi.sp(a,32)+dp(22);blockH=titleH+4*miniH+dp(14);
  }
  @Override float contentHeight(){return (LAST-FIRST+1)*blockH;}
  float yearTop(int y){return (y-FIRST)*blockH;}
  int yearAtTop(){return FIRST+Math.max(0,Math.min(LAST-FIRST,(int)Math.floor((sy.shown+dp(1))/Math.max(1,blockH))));}
  void showYear(int y,boolean animate){if(blockH==0){pendingYear=y;return;}float p=yearTop(Math.max(FIRST,Math.min(LAST,y)));if(animate)sy.to(p);else sy.set(Math.min(p,sy.max));}
  int pendingYear=-1;
  @Override protected void onSizeChanged(int w,int h,int ow,int oh){super.onSizeChanged(w,h,ow,oh);if(pendingYear>0){int y=pendingYear;pendingYear=-1;showYear(y,false);}}

  /** The small month's rectangle on screen (for the zoom). */
  RectF monthRect(int month){
    int y=Math.floorDiv(month,12),m=Math.floorMod(month,12);int col=m%3,row=m/3;
    float left=margin+col*(miniW+gapX),top=screen(yearTop(y)+titleH+row*miniH);
    return new RectF(left,top,left+miniW,top+nameH+6*cellH);
  }
  void ensureMonthVisible(int month){
    int y=Math.floorDiv(month,12),row=Math.floorMod(month,12)/3;RectF r=monthRect(month);
    if(r.top<padTop||r.bottom>getHeight()-padBottom){float p=yearTop(y)+(row>=2?titleH+row*miniH-dp(10):0);sy.set(Math.max(0,Math.min(sy.max,p)));}
  }
  int monthAt(float x,float y){
    float cy=y-padTop+sy.shown;int yi=(int)Math.floor(cy/blockH);if(yi<0||yi>LAST-FIRST)return -1;float in=cy-yi*blockH-titleH;if(in<0)return -1;
    int row=(int)(in/miniH);if(row>3)return -1;float lx=x-margin;int col=(int)Math.floor(lx/(miniW+gapX));if(col<0||col>2)return -1;
    if(lx-col*(miniW+gapX)>miniW+gapX*0.5f)return -1;return (FIRST+yi)*12+row*3+col;
  }
  @Override void onTap(float x,float y){int m=monthAt(x,y);if(m>=0){Haptics.tick(this);a.goMonth(m,monthRect(m));}}
  @Override void pressAt(float x,float y,boolean on){int m=on?monthAt(x,y):-1;if(m!=pressedMonth){pressedMonth=m;invalidate();}}
  @Override void scrolled(){super.scrolled();a.levelScrolled(this);}

  @Override protected void onDraw(Canvas c){
    c.drawColor(CalUi.BG);if(blockH<=0)return;
    int today=CalStore.today();LocalDate t=LocalDate.ofEpochDay(today);int thisYear=t.getYear(),thisMonth=thisYear*12+t.getMonthValue()-1;
    int y0=FIRST+(int)Math.floor(Math.max(0,sy.shown-padTop)/blockH)-0;float hairH=Math.max(1,d*0.33f);
    for(int y=Math.max(FIRST,y0-1);y<=LAST;y++){
      float top=screen(yearTop(y));if(top>getHeight())break;if(top+blockH<0)continue;
      yearP.setColor(y==thisYear?CalUi.RED:CalUi.LABEL);
      float base=top+titleH-dp(14);c.drawText(String.valueOf(y),margin+dp(2),base,yearP);
      c.drawRect(margin,top+titleH-dp(4),getWidth()-margin,top+titleH-dp(4)+hairH,sep);
      for(int m=0;m<12;m++){
        int month=y*12+m;float left=margin+(m%3)*(miniW+gapX),mt=top+titleH+(m/3)*miniH+dp(4);
        if(mt>getHeight()||mt+miniH<0)continue;
        if(month==pressedMonth){circle.setColor(CalUi.FILL2);c.drawRoundRect(left-dp(4),mt-dp(4),left+miniW+dp(4),mt+nameH+6*cellH+dp(4),dp(10),dp(10),circle);circle.setColor(CalUi.RED);}
        monthP.setColor(month==thisMonth?CalUi.RED:CalUi.LABEL);
        c.drawText(CalText.monthShort(month),left+cellW*0.18f,mt+CalUi.sp(a,16),monthP);
        int first=CalStore.firstDay(month),n=CalStore.monthDays(month),col0=CalText.column(first);
        float gy=mt+nameH;float asc=-(dayP.ascent()+dayP.descent())/2f;
        for(int i=0;i<n;i++){
          int cell=col0+i;float cx=left+(cell%7+0.5f)*cellW,cy=gy+(cell/7+0.5f)*cellH;
          if(first+i==today){c.drawCircle(cx,cy,Math.min(cellW,cellH)*0.47f,circle);c.drawText(NUM[i+1],cx,cy+asc,todayP);}
          else c.drawText(NUM[i+1],cx,cy+asc,dayP);
        }
      }
    }
  }
}
