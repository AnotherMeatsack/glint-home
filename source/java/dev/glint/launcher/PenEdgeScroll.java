package dev.glint.launcher;

import android.os.SystemClock;
import android.view.*;
import android.widget.ListView;
import android.widget.ScrollView;
import android.graphics.Rect;

/** Slow pen-only edge scrolling in launcher-owned lists and sheets. */
final class PenEdgeScroll implements Runnable {
  final Rect bounds = new Rect();
  View target;
  int direction;
  float speed, remainder;
  long last;

  boolean move(View surface, MotionEvent event) {
    if (surface == null || event.getToolType(0) != MotionEvent.TOOL_TYPE_STYLUS ||
        event.getActionMasked() == MotionEvent.ACTION_HOVER_EXIT) { stop(); return false; }
    View view = find(surface,event.getX(),event.getY());
    if (view == null || !view.getGlobalVisibleRect(bounds)) { stop(); return false; }
    float top = event.getY()-bounds.top, bottom = bounds.bottom-event.getY();
    int dir = top < bottom ? -1 : 1;
    float band = Math.min(Glint.dp(view.getContext(),16), bounds.height()/5f);
    float depth = 1-Math.min(top,bottom)/band;
    if (depth <= 0 || !view.canScrollVertically(dir)) { stop(); return false; }
    float density = view.getResources().getDisplayMetrics().density;
    speed = density*(5+155*depth*depth);
    if (view != target || direction != dir) {
      stop(); target=view; direction=dir;
      last=SystemClock.uptimeMillis()+160;
      view.postDelayed(this,160);
    }
    return true;
  }

  private View find(View v,float x,float y) {
    if (v.getVisibility()!=View.VISIBLE || v.getAlpha()<.1f || !v.getGlobalVisibleRect(bounds)
        || !bounds.contains((int)x,(int)y)) return null;
    if (v instanceof ViewGroup) {
      ViewGroup group=(ViewGroup)v;
      for (int i=group.getChildCount()-1;i>=0;i--) {
        View child=find(group.getChildAt(i),x,y);
        if (child!=null) return child;
      }
    }
    return v instanceof ScrollView || v instanceof ListView ? v : null;
  }

  @Override public void run() {
    if (target==null) return;
    if (!target.isShown() || !target.hasWindowFocus() || !target.canScrollVertically(direction)) { stop(); return; }
    long now=SystemClock.uptimeMillis();
    remainder+=speed*Math.min(40,Math.max(0,now-last))/1000f;
    last=now;
    int pixels=(int)remainder;
    remainder-=pixels;
    if (pixels>0) {
      if (target instanceof ListView) ((ListView)target).scrollListBy(direction*pixels);
      else target.scrollBy(0,direction*pixels);
    }
    target.postOnAnimation(this);
  }
  void stop() {
    if (target!=null) target.removeCallbacks(this);
    target=null; remainder=0;
  }
}
