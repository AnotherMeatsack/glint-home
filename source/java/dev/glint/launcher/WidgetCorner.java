package dev.glint.launcher;
import android.content.Context;
import android.graphics.*;
import android.view.*;

/** The resize grip follows the same continuous corner as the 26dp widget surface. */
final class WidgetCorner extends View {
 interface Size {void select(boolean large);}
 interface Resize {boolean begin();void drag(float dy);void end(float velocity,boolean cancel);}
 final Paint ink=new Paint(Paint.ANTI_ALIAS_FLAG);final Path curve=new Path();final Size size;
 float downX,downY;boolean large,top,dragged,resizing;Resize resize;VelocityTracker velocity;
 WidgetCorner(Context c,String name,boolean large,Size size){super(c);this.large=large;this.size=size;setContentDescription("Resize "+name);setClickable(true);setOnClickListener(v->size.select(!this.large));ink.setStyle(Paint.Style.STROKE);ink.setStrokeCap(Paint.Cap.ROUND);}
 protected void onDraw(Canvas canvas){float d=getResources().getDisplayMetrics().density,inset=8*d,radius=(StackPager.CORNER_DP-8)*d,s=radius*1.28f,x=getWidth()-inset,y=top?inset:getHeight()-inset;curve.reset();
  if(top){curve.moveTo(x-s,y);curve.cubicTo(x-s*.36f,y,x,y+s*.36f,x,y+s);}else{curve.moveTo(x,y-s);curve.cubicTo(x,y-s*.36f,x-s*.36f,y,x-s,y);}
  ink.setColor(0x88000000);ink.setStrokeWidth(5*d);canvas.drawPath(curve,ink);ink.setColor(0xffeeeeef);ink.setStrokeWidth(3*d);canvas.drawPath(curve,ink);
 }
 public boolean onTouchEvent(MotionEvent e){switch(e.getActionMasked()){
  case MotionEvent.ACTION_DOWN:downX=e.getRawX();downY=e.getRawY();dragged=false;resizing=resize!=null&&resize.begin();getParent().requestDisallowInterceptTouchEvent(true);if(velocity!=null)velocity.recycle();velocity=VelocityTracker.obtain();velocity.addMovement(e);return true;
  case MotionEvent.ACTION_MOVE:if(velocity!=null)velocity.addMovement(e);dragged|=Math.hypot(e.getRawX()-downX,e.getRawY()-downY)>ViewConfiguration.get(getContext()).getScaledTouchSlop();if(resizing)resize.drag(e.getRawY()-downY);return true;
  case MotionEvent.ACTION_CANCEL:if(resizing)resize.end(0,true);release();return true;
  case MotionEvent.ACTION_UP:float speed=0;if(velocity!=null){velocity.addMovement(e);velocity.computeCurrentVelocity(1000);speed=velocity.getYVelocity();}if(resizing&&dragged)resize.end(speed,false);else if(!dragged)performClick();else if(resize==null){float travel=e.getRawY()-downY;size.select(top?travel<0:travel>0);}else if(resizing)resize.end(0,true);release();return true;
  default:return true;
 }}
 void release(){resizing=false;if(velocity!=null){velocity.recycle();velocity=null;}getParent().requestDisallowInterceptTouchEvent(false);}
}
