package dev.glint.launcher;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import java.time.LocalDate;

/** iPhone-style inline pickers for the event editor: a graphical month calendar and a spinning wheel. */
final class CalPickers {
  private CalPickers(){}

  /** The graphical date picker: month and year with arrows, weekday letters, and the month's days. Swipe for other months. */
  static final class DateGrid extends View {
    interface Pick{void picked(int day);}
    final CalScroll s;int origin;int selected;Pick pick;final float d;final int slop;
    final Paint titleP,letterP,numP,selP,circle=new Paint(Paint.ANTI_ALIAS_FLAG),arrow=new Paint(Paint.ANTI_ALIAS_FLAG);final String[] letters;
    float headH,lettersH,rowH;
    DateGrid(Context c,int selected,Pick pick){
      super(c);this.selected=selected;this.pick=pick;d=c.getResources().getDisplayMetrics().density;slop=ViewConfiguration.get(c).getScaledTouchSlop();
      origin=CalStore.monthOf(selected);
      s=new CalScroll(this,v->invalidate());s.page=1;s.min=-1e6f;s.max=1e6f;s.settled=this::settled;
      titleP=CalUi.paint(c,17,640,CalUi.LABEL);letterP=CalUi.paint(c,13,600,CalUi.LABEL3);letterP.setTextAlign(Paint.Align.CENTER);
      numP=CalUi.paint(c,20,420,CalUi.LABEL);numP.setTextAlign(Paint.Align.CENTER);selP=CalUi.paint(c,20,680,CalUi.RED);selP.setTextAlign(Paint.Align.CENTER);
      arrow.setColor(CalUi.RED);arrow.setStyle(Paint.Style.STROKE);arrow.setStrokeWidth(2.4f*d);arrow.setStrokeCap(Paint.Cap.ROUND);arrow.setStrokeJoin(Paint.Join.ROUND);
      letters=CalText.weekdayLetters();headH=Math.max(44*d,CalUi.sp(c,17)+24*d);lettersH=CalUi.sp(c,13)+12*d;rowH=Math.max(44*d,CalUi.sp(c,20)+22*d);
      setContentDescription("Date picker");
    }
    int month(){return origin+Math.round(s.shown/Math.max(1,getWidth()));}
    @Override protected void onSizeChanged(int w,int h,int ow,int oh){super.onSizeChanged(w,h,ow,oh);s.page=Math.max(1,w);}
    void settled(){int w=getWidth();if(w==0)return;int m=month();if(Math.abs(s.shown-(m-origin)*w)<1){origin=m;s.set(0);}invalidate();}
    void setSelected(int day){selected=day;int m=CalStore.monthOf(day);if(m!=month()){origin=m;s.set(0);}invalidate();}
    @Override protected void onMeasure(int w,int h){setMeasuredDimension(MeasureSpec.getSize(w),Math.round(headH+lettersH+6*rowH+8*d));}
    @Override protected void onDraw(Canvas c){
      int w=getWidth();float f=s.shown/Math.max(1,w);int m0=(int)Math.floor(f),m1=(int)Math.ceil(f);int today=CalStore.today();
      int shownMonth=month();String title=CalText.monthName(shownMonth)+" "+Math.floorDiv(shownMonth,12);
      c.drawText(title,16*d,headH/2f-(titleP.ascent()+titleP.descent())/2f,titleP);
      float tw=titleP.measureText(title);float ax=16*d+tw+10*d,ay=headH/2f;c.drawLine(ax,ay-5*d,ax+5*d,ay,arrow);c.drawLine(ax+5*d,ay,ax,ay+5*d,arrow);
      float rx=w-24*d;c.drawLine(rx-5*d,ay-7*d,rx+2*d,ay,arrow);c.drawLine(rx+2*d,ay,rx-5*d,ay+7*d,arrow);
      float lx=w-64*d;c.drawLine(lx+5*d,ay-7*d,lx-2*d,ay,arrow);c.drawLine(lx-2*d,ay,lx+5*d,ay+7*d,arrow);
      float pad=8*d,cw=(w-2*pad)/7f;
      for(int i=0;i<7;i++)c.drawText(letters[i].toUpperCase(),pad+(i+0.5f)*cw,headH+lettersH/2f-(letterP.ascent()+letterP.descent())/2f,letterP);
      c.save();c.clipRect(0,headH+lettersH,w,getHeight());
      for(int p=m0;p<=m1;p++){
        float ox=(p-f)*w;if(ox>=w||ox<=-w)continue;int month=origin+p;int first=CalStore.firstDay(month),n=CalStore.monthDays(month),col0=CalText.column(first);
        for(int i=0;i<n;i++){int cell=col0+i,day=first+i;float cx=ox+pad+(cell%7+0.5f)*cw,cy=headH+lettersH+(cell/7+0.5f)*rowH;String num=CalYear.NUM[i+1];
          float asc=-(numP.ascent()+numP.descent())/2f;
          if(day==selected){circle.setColor(CalUi.alpha(CalUi.RED,CalUi.dark?0.28f:0.14f));c.drawCircle(cx,cy,Math.min(cw,rowH)*0.44f,circle);selP.setColor(CalUi.RED);c.drawText(num,cx,cy+asc,selP);}
          else{numP.setColor(day==today?CalUi.RED:CalUi.LABEL);c.drawText(num,cx,cy+asc,numP);}
        }
      }
      c.restore();
    }
    VelocityTracker vt;float downX,downY,lastX;boolean dragging,caught;
    @Override public boolean onTouchEvent(MotionEvent e){
      if(vt==null)vt=VelocityTracker.obtain();
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN:vt.clear();vt.addMovement(e);downX=lastX=e.getX();downY=e.getY();dragging=false;caught=s.down();getParent().requestDisallowInterceptTouchEvent(true);return true;
        case MotionEvent.ACTION_MOVE:vt.addMovement(e);
          if(!dragging&&Math.abs(e.getX()-downX)>slop&&Math.abs(e.getX()-downX)>Math.abs(e.getY()-downY)){dragging=true;lastX=e.getX();}
          else if(!dragging&&Math.abs(e.getY()-downY)>slop){getParent().requestDisallowInterceptTouchEvent(false);return false;}
          if(dragging){s.drag(-(e.getX()-lastX));lastX=e.getX();}return true;
        case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:{
          vt.addMovement(e);vt.computeCurrentVelocity(1000,12000*d);
          if(dragging)s.release(-vt.getXVelocity());
          else{s.release(0);if(!caught&&e.getActionMasked()==MotionEvent.ACTION_UP)tap(e.getX(),e.getY());}
          dragging=false;return true;}
      }
      return true;
    }
    void tap(float x,float y){
      int w=getWidth();
      if(y<headH){if(x>w-44*d){step(1);}else if(x>w-88*d){step(-1);}return;}
      float pad=8*d,cw=(w-2*pad)/7f;if(y<headH+lettersH)return;int col=(int)((x-pad)/cw),row=(int)((y-headH-lettersH)/rowH);if(col<0||col>6)return;
      int m=month();int idx=row*7+col-CalText.column(CalStore.firstDay(m));if(idx<0||idx>=CalStore.monthDays(m))return;
      selected=CalStore.firstDay(m)+idx;Haptics.tick(this);invalidate();if(pick!=null)pick.picked(selected);
    }
    void step(int dir){Haptics.tick(this);int w=getWidth();s.to((month()+dir-origin)*(float)w,new float[]{0.42f,1f});}
  }

  // ---------------------------------------------------------------------------------------------------------------
  /** A spinning picker with one or more wheels; values snap into the band in the middle with a tick each. */
  static final class Wheel extends View {
    interface Change{void changed(int column,int index);}
    final String[][] values;final boolean[] loop;final float[] widths;final float[] pos;final int[] last;final Spring[] springs;Change change;
    final Paint p,band=new Paint(Paint.ANTI_ALIAS_FLAG);final float d,rowH;final int slop;static final int VISIBLE=5;
    Wheel(Context c,String[][] values,boolean[] loop,float[] widths,int[] selected,Change change){
      super(c);this.values=values;this.loop=loop;this.widths=widths;this.change=change;d=c.getResources().getDisplayMetrics().density;slop=ViewConfiguration.get(c).getScaledTouchSlop();
      p=CalUi.paint(c,21,430,CalUi.LABEL);p.setTextAlign(Paint.Align.CENTER);band.setColor(CalUi.FILL2);rowH=Math.max(34*d,CalUi.sp(c,21)+12*d);
      int n=values.length;pos=new float[n];last=new int[n];springs=new Spring[n];
      for(int i=0;i<n;i++){final int k=i;pos[i]=selected[i]*rowH;last[i]=selected[i];springs[i]=new Spring(this,pos[i],v->{pos[k]=v;moved(k);invalidate();},0.3f);}
      setContentDescription("Time picker");
    }
    int index(int col){int n=values[col].length;int i=Math.round(pos[col]/rowH);return loop[col]?Math.floorMod(i,n):Math.max(0,Math.min(n-1,i));}
    void set(int col,int idx,boolean animate){
      int n=values[col].length;float target=idx*rowH;
      if(loop[col]){float cur=pos[col];int base=Math.round(cur/rowH);int curIdx=Math.floorMod(base,n);int delta=idx-curIdx;if(delta>n/2)delta-=n;if(delta<-n/2)delta+=n;target=(base+delta)*rowH;}
      if(animate&&StudioMotion.enabled(getContext()))springs[col].tune(new float[]{0.4f,1f}).to(target);else springs[col].snap(target);
      last[col]=idx;
    }
    void moved(int col){int i=index(col);if(i!=last[col]){last[col]=i;if(touchCol>=0||springs[col].running)Haptics.tick(this);if(change!=null)change.changed(col,i);}}
    @Override protected void onMeasure(int w,int h){setMeasuredDimension(MeasureSpec.getSize(w),Math.round(rowH*VISIBLE+8*d));}
    float colLeft(int col){float total=0;for(float x:widths)total+=x;float x=(getWidth()-total*d)/2f;for(int i=0;i<col;i++)x+=widths[i]*d;return x;}
    @Override protected void onDraw(Canvas c){
      float cy=getHeight()/2f;float total=0;for(float x:widths)total+=x;float left=(getWidth()-total*d)/2f-8*d;
      c.drawRoundRect(Math.max(8*d,left),cy-rowH/2f,Math.min(getWidth()-8*d,left+total*d+16*d),cy+rowH/2f,9*d,9*d,band);
      for(int col=0;col<values.length;col++){
        float cx=colLeft(col)+widths[col]*d/2f;int n=values[col].length;float off=pos[col]/rowH;int center=Math.round(off);
        for(int k=-3;k<=3;k++){
          int i=center+k;float dy=(i-off)*rowH;float a=Math.abs(dy)/(rowH*2.6f);if(a>=1)continue;
          int idx=loop[col]?Math.floorMod(i,n):i;if(idx<0||idx>=n)continue;
          float ang=(float)(dy/(rowH*VISIBLE/2.0)*Math.PI/2*0.9);float y=cy+(float)Math.sin(ang)*(rowH*VISIBLE/2f)*0.92f;float sc=(float)Math.cos(ang);
          p.setAlpha((int)(255*Math.max(0.15f,1-a*1.05f)));
          c.save();c.scale(1,Math.max(0.2f,sc),cx,y);c.drawText(values[col][idx],cx,y-(p.ascent()+p.descent())/2f,p);c.restore();
        }
      }
      p.setAlpha(255);
    }
    VelocityTracker vt;float lastY,downY;int touchCol=-1;boolean dragging;
    @Override public boolean onTouchEvent(MotionEvent e){
      if(vt==null)vt=VelocityTracker.obtain();
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN:{vt.clear();vt.addMovement(e);lastY=downY=e.getY();dragging=false;touchCol=-1;
          for(int col=0;col<values.length;col++){float l=colLeft(col);if(e.getX()>=l-12*d&&e.getX()<=l+widths[col]*d+12*d){touchCol=col;break;}}
          if(touchCol<0)touchCol=e.getX()<getWidth()/2f?0:values.length-1;springs[touchCol].stop();getParent().requestDisallowInterceptTouchEvent(true);return true;}
        case MotionEvent.ACTION_MOVE:{vt.addMovement(e);if(!dragging&&Math.abs(e.getY()-downY)>slop){dragging=true;lastY=e.getY();}
          if(dragging){int col=touchCol;float np=pos[col]-(e.getY()-lastY);lastY=e.getY();
            if(!loop[col]){float max=(values[col].length-1)*rowH;if(np<0)np=np*0.5f+pos[col]*0f;if(np>max)np=max+(np-max)*0.5f;}
            springs[col].snapQuiet(np);pos[col]=np;moved(col);invalidate();}
          return true;}
        case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:{
          vt.addMovement(e);vt.computeCurrentVelocity(1000,9000*d);int col=touchCol;if(col<0)return true;
          float v=dragging?-vt.getYVelocity():0;
          if(!dragging&&e.getActionMasked()==MotionEvent.ACTION_UP){float dy=e.getY()-getHeight()/2f;int steps=Math.round(dy/rowH);if(steps!=0){float t=(Math.round(pos[col]/rowH)+steps)*rowH;settle(col,t,0);touchCol=-1;return true;}}
          float projected=pos[col]+v*0.35f;float t=Math.round(projected/rowH)*rowH;
          if(!loop[col])t=Math.max(0,Math.min((values[col].length-1)*rowH,t));
          settle(col,t,v);touchCol=-1;dragging=false;return true;}
      }
      return true;
    }
    void settle(int col,float target,float v){Spring s=springs[col];s.value=pos[col];s.velocity=v;s.tune(new float[]{0.55f,1f}).to(target);}
  }

  /** Hours/minutes(/AM-PM) wheels for a minute of the day. */
  static Wheel time(Context c,int minute,boolean h24,java.util.function.IntConsumer changed){
    int h=minute/60,m=minute%60;
    String[] mins=new String[12];for(int i=0;i<12;i++)mins[i]=String.format(java.util.Locale.getDefault(),"%02d",i*5);
    int[] state=new int[3];
    if(h24){
      String[] hrs=new String[24];for(int i=0;i<24;i++)hrs[i]=String.format(java.util.Locale.getDefault(),"%02d",i);
      state[0]=h;state[1]=Math.round(m/5f)%12;
      int exact=m;
      return new Wheel(c,new String[][]{hrs,mins},new boolean[]{true,true},new float[]{64,64},new int[]{state[0],state[1]},(col,idx)->{state[col]=idx;changed.accept(state[0]*60+state[1]*5);});
    }
    String[] hrs=new String[12];for(int i=0;i<12;i++)hrs[i]=String.valueOf(i==0?12:i);
    String[] ap={CalText.amPm(0),CalText.amPm(1)};
    state[0]=h%12;state[1]=Math.round(m/5f)%12;state[2]=h>=12?1:0;
    return new Wheel(c,new String[][]{hrs,mins,ap},new boolean[]{true,true,false},new float[]{60,64,64},new int[]{state[0],state[1],state[2]},(col,idx)->{state[col]=idx;changed.accept((state[0]+state[2]*12)*60+state[1]*5);});
  }
  static int dayOf(LocalDate d){return (int)d.toEpochDay();}
}
