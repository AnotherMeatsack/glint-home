package dev.glint.launcher;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import java.util.HashMap;

/**
 * iPhone's app opening, drawn by Home: the tapped icon grows into a card the colour of the icon's plate, its corners
 * relaxing from the icon's squircle to the screen's, while the icon itself swells and fades into it. The app's own
 * window is held transparent by its window animation and appears on top just as the card fills the screen
 * (res/anim/app_reveal.xml), so the app seems to open out of its icon. Android won't let a launcher move another
 * app's window itself, so this is the closest faithful way to get the same motion.
 */
final class LaunchCard extends View {
  static final HashMap<String,Integer> PLATES=new HashMap<>();
  final RectF from=new RectF(),to=new RectF(),now=new RectF();
  final Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG),art=new Paint(Paint.FILTER_BITMAP_FLAG|Paint.ANTI_ALIAS_FLAG);
  final Path path=new Path();final RectF dst=new RectF();
  Bitmap icon;float t,iconRadius,screenRadius;Spring spring;Runnable done;

  LaunchCard(Context c){super(c);setWillNotDraw(false);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);setClickable(false);}

  /** The colour behind an icon's artwork: the average of a thin ring just inside its edge. */
  static int plate(String pkg,Bitmap b){
    Integer hit=PLATES.get(pkg);if(hit!=null)return hit;
    int w=b.getWidth(),h=b.getHeight();long r=0,g=0,bl=0,n=0;
    for(int i=0;i<48;i++){
      double a=i*Math.PI*2/48;int x=(int)(w/2f+Math.cos(a)*w*0.36f),y=(int)(h/2f+Math.sin(a)*h*0.36f);
      int p=b.getPixel(Math.max(0,Math.min(w-1,x)),Math.max(0,Math.min(h-1,y)));if(Color.alpha(p)<200)continue;
      r+=Color.red(p);g+=Color.green(p);bl+=Color.blue(p);n++;
    }
    int c=n==0?0xFF1C1C1E:Color.rgb((int)(r/n),(int)(g/n),(int)(bl/n));
    PLATES.put(pkg,c);return c;
  }

  void start(RectF icon,Bitmap bitmap,int color,float[] preset,Runnable onDone){
    from.set(icon);to.set(0,0,getWidth(),getHeight());this.icon=bitmap;done=onDone;
    iconRadius=icon.width()*0.2237f;
    screenRadius=Glint.dp(getContext(),44);
    fill.setColor(color);
    t=0;setAlpha(1);setVisibility(VISIBLE);
    if(spring==null)spring=new Spring(this,0,v->{t=v;invalidate();},0.001f);
    spring.snapQuiet(0);
    spring.tune(preset).to(1,()->{if(done!=null)done.run();});
  }
  // Keep the overlay measured while idle: GONE gives the first launch a zero-sized destination.
  void finish(){if(spring!=null)spring.stop();setVisibility(INVISIBLE);icon=null;done=null;}

  @Override protected void onDraw(Canvas c){
    if(getVisibility()!=VISIBLE)return;
    float k=Math.max(0,t);   // may overshoot slightly past 1; the card never shrinks below the icon
    now.set(lerp(from.left,to.left,k),lerp(from.top,to.top,k),lerp(from.right,to.right,k),lerp(from.bottom,to.bottom,k));
    float rad=lerp(iconRadius,screenRadius,Math.min(1,k));
    path.reset();path.addRoundRect(now,rad,rad,Path.Direction.CW);
    c.drawPath(path,fill);
    // The icon IS the card at first: its picture grows with the card, filling it edge to edge (never a small icon
    // inside a growing coloured frame). Keep it visible through the growth, then ease into the plate.
    float fade=Math.max(0,Math.min(1,(k-0.08f)/0.67f));
    float a=1-fade*fade*(3-2*fade);
    if(a>0&&icon!=null){
      float s=Math.max(Math.max(now.width(),now.height()),from.width());float cx=now.centerX(),cy=now.centerY();   /* covers the whole card */
      art.setAlpha(Math.round(255*a));
      c.save();c.clipPath(path);
      dst.set(cx-s/2,cy-s/2,cx+s/2,cy+s/2);c.drawBitmap(icon,null,dst,art);
      c.restore();
    }
  }
  static float lerp(float a,float b,float t){return a+(b-a)*t;}
}
