package dev.glint.launcher;
import android.content.*;
import android.graphics.*;
import android.view.View;
import android.os.SystemClock;
/** Cached soft light; display-timed motion without allocating or shading full-screen each frame. */
public class AmbientBackdrop extends View {
 final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
 final RectF destination=new RectF();Bitmap artwork;int artworkForWidth;
 boolean active,attached,motionAllowed;long started=SystemClock.uptimeMillis();float phase=-1;
 final Runnable tick=new Runnable(){public void run(){if(!running())return;invalidate();postOnAnimation(this);}};
 final BroadcastReceiver power=new BroadcastReceiver(){public void onReceive(Context c,Intent i){active(active);}};
 public AmbientBackdrop(Context c){super(c);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
 void active(boolean on){active=on;motionAllowed=StudioMotion.enabled(getContext());removeCallbacks(tick);if(running())postOnAnimation(tick);invalidate();}
 /** Static since Glint 5: an idle screen must not redraw every frame (it held the panel at 120 Hz). */
 boolean running(){return false;}
 @Override protected void onAttachedToWindow(){super.onAttachedToWindow();attached=true;getContext().registerReceiver(power,new IntentFilter(android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),Context.RECEIVER_NOT_EXPORTED);active(active);}
 @Override protected void onDetachedFromWindow(){attached=false;getContext().unregisterReceiver(power);removeCallbacks(tick);super.onDetachedFromWindow();}
 @Override protected void onWindowVisibilityChanged(int visibility){super.onWindowVisibilityChanged(visibility);active(active);}
 @Override protected void onSizeChanged(int w,int h,int ow,int oh){
  super.onSizeChanged(w,h,ow,oh);if(w<=0||h<=0||artwork!=null&&artworkForWidth==w)return;artworkForWidth=w;
  int bw=Math.min(480,w),bh=Math.max(1,Math.round(h*(bw/(float)w)));
  artwork=Bitmap.createBitmap(bw,bh,Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(artwork);canvas.drawColor(0xff101522);
  glow(canvas,bw*.16f,bh*.145f,bw*.95f,0xff463258);
  glow(canvas,bw*.95f,bh*.45f,bw*.88f,0xff174c59);
  glow(canvas,bw*.2f,bh*.97f,bw*.75f,0xff292d53);
 }
 @Override protected void onDraw(Canvas c){super.onDraw(c);if(artwork==null)return;
  double t=phase>=0?phase:motionAllowed?(SystemClock.uptimeMillis()-started)/24000d*Math.PI*2:0;
  float margin=12*getResources().getDisplayMetrics().density;
  float x=(float)Math.sin(t)*margin*.65f,y=(float)Math.cos(t*.73)*margin*.65f;
  destination.set(-margin+x,-margin+y,getWidth()+margin+x,getHeight()+margin+y);
  c.drawBitmap(artwork,null,destination,paint);
 }
 void glow(Canvas c,float x,float y,float radius,int colour){paint.setShader(new RadialGradient(x,y,radius,new int[]{colour,colour&0x00ffffff},null,Shader.TileMode.CLAMP));c.drawCircle(x,y,radius,paint);paint.setShader(null);}
}
