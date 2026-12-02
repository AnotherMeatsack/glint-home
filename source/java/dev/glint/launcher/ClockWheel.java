package dev.glint.launcher;

import android.content.Context;
import android.graphics.*;
import android.os.Bundle;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;

/**
 * An iPhone picker wheel: rows on a drum, a fixed selection band, momentum that always lands on a row, rubber-band
 * ends (or endless looping), a detent tick as each row passes the band, and tap-to-select on neighbouring rows.
 */
final class ClockWheel extends View implements Choreographer.FrameCallback {
  interface Labels{String label(int i);}
  interface Listener{void selected(ClockWheel w,int index);}

  final ClockUi.Pal p;final int n;final boolean loop;final Labels labels;String unit;Listener listener;String name="";
  float off;int lastTick;final float rh,radius;final Paint txt,unitPaint;final float d;
  float downY,lastY;long downT;boolean dragging;VelocityTracker vt;final int slop;
  boolean animating;float from,to,v0;long start;final Spring snap;int align=Gravity.CENTER;float unitGap;

  ClockWheel(Context c,ClockUi.Pal p,int count,boolean loop,Labels labels){
    super(c);this.p=p;this.n=count;this.loop=loop;this.labels=labels;d=c.getResources().getDisplayMetrics().density;
    rh=34*d;radius=rh*3.3f;slop=ViewConfiguration.get(c).getScaledTouchSlop();
    txt=ClockUi.paint(c,22,420,p.label);txt.setTextAlign(Paint.Align.CENTER);
    unitPaint=ClockUi.paint(c,17,600,p.label);
    snap=new Spring(this,0,v->{off=v;changed();invalidate();},0.0005f).tune(new float[]{0.36f,1f});
    setFocusable(true);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
  }
  ClockWheel unit(String u,float gapDp){unit=u;unitGap=gapDp*d;return this;}
  ClockWheel align(int g){align=g;return this;}

  int index(){int i=Math.round(off);if(loop){i%=n;if(i<0)i+=n;}else i=Math.max(0,Math.min(n-1,i));return i;}
  void set(int i,boolean animate){
    stop();if(!animate){off=i;lastTick=Math.round(off);describe();invalidate();return;}
    float target=i;if(loop){float cur=off;float base=(float)Math.floor(cur/n)*n;target=base+i;if(target-cur>n/2f)target-=n;if(cur-target>n/2f)target+=n;}
    snap.snapQuiet(off);snap.to(target,this::settled);
  }

  @Override protected void onMeasure(int ws,int hs){int h=Math.round(216*d);setMeasuredDimension(MeasureSpec.getMode(ws)==MeasureSpec.UNSPECIFIED?Math.round(80*d):MeasureSpec.getSize(ws),MeasureSpec.getMode(hs)==MeasureSpec.EXACTLY?MeasureSpec.getSize(hs):h);}

  @Override protected void onDraw(Canvas c){
    float cy=getHeight()/2f;float w=getWidth();
    float tx=align==Gravity.CENTER?w/2f:align==Gravity.END?w-(unit!=null?unitGap:0)-12*d:w/2f;
    if(align==Gravity.END)txt.setTextAlign(Paint.Align.RIGHT);else txt.setTextAlign(Paint.Align.CENTER);
    int first=(int)Math.floor(off)-6,last=(int)Math.ceil(off)+6;
    for(int i=first;i<=last;i++){
      if(!loop&&(i<0||i>=n))continue;
      float theta=(i-off)*rh/radius;if(Math.abs(theta)>=Math.PI/2*0.98)continue;
      float y=cy+radius*(float)Math.sin(theta);float sc=(float)Math.cos(theta);
      int idx=loop?((i%n)+n)%n:i;
      float near=Math.max(0,1-Math.abs(i-off));
      int col=ClockUi.mix(p.label2,p.label,near);txt.setColor(ClockUi.alpha(col,0.25f+0.75f*sc*sc));
      c.save();c.translate(0,y);c.scale(1,sc);
      c.drawText(labels.label(idx),tx,-(txt.descent()+txt.ascent())/2,txt);
      c.restore();
    }
    if(unit!=null){unitPaint.setColor(p.label);float ux=align==Gravity.END?w-unitGap+6*d:w/2f+txt.measureText("00")/2+6*d;c.drawText(unit,ux,cy-(unitPaint.descent()+unitPaint.ascent())/2,unitPaint);}
  }

  void changed(){
    int t=Math.round(off);if(t!=lastTick){lastTick=t;if(loop||(t>=0&&t<n)){Haptics.tick(this);}describe();}
  }
  void describe(){setContentDescription(name+" "+labels.label(index())+(unit!=null?" "+unit:""));}

  void stop(){snap.stop();if(animating){animating=false;Choreographer.getInstance().removeFrameCallback(this);}}

  float rubber(float x){float lim=2.2f;return (1-1/(Math.abs(x)*0.55f/lim+1))*lim*Math.signum(x);}

  @Override public boolean onTouchEvent(MotionEvent e){
    if(vt==null)vt=VelocityTracker.obtain();vt.addMovement(e);
    switch(e.getActionMasked()){
      case MotionEvent.ACTION_DOWN:stop();downY=lastY=e.getY();downT=e.getEventTime();dragging=false;getParent().requestDisallowInterceptTouchEvent(true);return true;
      case MotionEvent.ACTION_MOVE:{
        float y=e.getY();if(!dragging&&Math.abs(y-downY)>slop){dragging=true;lastY=y;}
        if(dragging){float dy=y-lastY;lastY=y;float raw=off-dy/rh;
          if(!loop){ // rubber band past the ends
            if(raw<0&&dy>0)raw=off-dy/rh*Math.max(0.12f,1+off/2.2f);else if(raw>n-1&&dy<0)raw=off-dy/rh*Math.max(0.12f,1-(off-(n-1))/2.2f);
          }
          off=raw;changed();invalidate();}
        return true;
      }
      case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:{
        vt.computeCurrentVelocity(1000,8000*d);float v=-vt.getYVelocity()/rh;vt.recycle();vt=null;
        if(!dragging&&e.getActionMasked()==MotionEvent.ACTION_UP){ // tap a neighbour row to pick it
          float dy=e.getY()-getHeight()/2f;if(Math.abs(dy)>rh*0.5f){float s=Math.max(-0.99f,Math.min(0.99f,dy/radius));float rows=(float)Math.asin(s)*radius/rh;int t=Math.round(off+rows);if(!loop)t=Math.max(0,Math.min(n-1,t));snap.snapQuiet(off);snap.to(t,this::settled);return true;}
          settleNearest(0);return true;
        }
        fling(v);return true;
      }
    }
    return true;
  }

  void settleNearest(float v){
    int t=Math.round(off);if(!loop)t=Math.max(0,Math.min(n-1,t));snap.snapQuiet(off);snap.velocity=v;snap.to(t,this::settled);
  }
  /** Momentum with iPhone's decay, adjusted so it comes to rest exactly on a row. */
  void fling(float v){
    if(!loop&&(off<0||off>n-1)){settleNearest(v);return;}
    if(Math.abs(v)<1.2f){settleNearest(v);return;}
    float proj=off+v*0.499f;float target=Math.round(proj);
    if(!loop)target=Math.max(0,Math.min(n-1,target));
    from=off;to=target;v0=(to-from)/0.499f;start=0;animating=true;Choreographer.getInstance().postFrameCallback(this);
  }
  @Override public void doFrame(long now){
    if(!animating)return;if(start==0)start=now-8_333_333L;float ms=(now-start)/1e6f;
    double k=Math.pow(0.998,ms);off=from+(to-from)*(float)(1-k);changed();invalidate();
    if(Math.abs(to-off)<0.004f){off=to;animating=false;invalidate();settled();return;}
    // When nearly stopped, hand over to a spring so the last bit doesn't crawl.
    if(Math.abs((to-from)*k*0.002f*1000)<0.9f){animating=false;snap.snapQuiet(off);snap.velocity=(float)((to-from)*k*(-Math.log(0.998))*1000);snap.to(to,this::settled);return;}
    Choreographer.getInstance().postFrameCallback(this);
  }
  void settled(){
    if(loop){float m=((Math.round(off)%n)+n)%n;off=m;}
    lastTick=Math.round(off);describe();invalidate();if(listener!=null)listener.selected(this,index());
  }

  // Accessibility: step with scroll actions.
  @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info){
    super.onInitializeAccessibilityNodeInfo(info);info.setScrollable(true);
    info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
  }
  @Override public boolean performAccessibilityAction(int action,Bundle args){
    if(action==AccessibilityNodeInfo.ACTION_SCROLL_FORWARD||action==AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD){
      int i=index()+(action==AccessibilityNodeInfo.ACTION_SCROLL_FORWARD?1:-1);if(loop)i=(i+n)%n;else i=Math.max(0,Math.min(n-1,i));
      set(i,false);if(listener!=null)listener.selected(this,i);announceForAccessibility(labels.label(i));return true;
    }
    return super.performAccessibilityAction(action,args);
  }
  @Override protected void onDetachedFromWindow(){super.onDetachedFromWindow();stop();}

  /** Wheels side by side over one shared selection band. */
  static final class Group extends LinearLayout {
    final ClockUi.Pal p;final Paint band=new Paint(Paint.ANTI_ALIAS_FLAG);final float d;
    Group(Context c,ClockUi.Pal p){super(c);this.p=p;d=c.getResources().getDisplayMetrics().density;setOrientation(HORIZONTAL);setWillNotDraw(false);band.setColor(p.band);setPadding(Math.round(12*d),0,Math.round(12*d),0);setGravity(Gravity.CENTER);}
    @Override protected void dispatchDraw(Canvas c){
      float cy=getHeight()/2f,h=34*d;c.drawRoundRect(Math.round(12*d),cy-h/2,getWidth()-Math.round(12*d),cy+h/2,9*d,9*d,band);
      super.dispatchDraw(c);
    }
  }
}
