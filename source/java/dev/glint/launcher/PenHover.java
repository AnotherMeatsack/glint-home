package dev.glint.launcher;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.*;
import android.animation.ValueAnimator;
import android.view.animation.OvershootInterpolator;
import android.os.SystemClock;

/** Highlights the nearest visible icon while the system owns the pen cursor and touch input. */
final class PenHover {
  final Rect bounds = new Rect();
  View current, nearest;
  float best, currentDistance, x, y;
  final Halo halo = new Halo();
  ValueAnimator reveal;
  View root;
  final Rect destination = new Rect(), origin = new Rect(), frame = new Rect();
  float progress = 1;
  long lastTick;
  final ViewTreeObserver.OnPreDrawListener follow = () -> { position(); return true; };

  static void mark(View icon) {
    icon.setTag(R.id.pen_hover_target, Boolean.TRUE);
  }

  void move(View surface, MotionEvent event) {
    if (surface == null || event.getToolType(0) != MotionEvent.TOOL_TYPE_STYLUS
        || event.getActionMasked() == MotionEvent.ACTION_HOVER_EXIT) {
      clear();
      return;
    }
    x = event.getX();
    y = event.getY();
    float acquire = Glint.dp(surface.getContext(), 24);
    float slack = Glint.dp(surface.getContext(), 9);
    best = acquire;
    currentDistance = Float.POSITIVE_INFINITY;
    nearest = null;
    visit(surface, acquire + slack);
    if (currentDistance <= acquire + slack &&
        (nearest == null || currentDistance <= best + slack)) return;
    if (nearest == current) return;
    View next = nearest;
    Rect previous = current == null ? null : new Rect(halo.getBounds());
    clear();
    if (next == null) return;
    current = next;
    root = next.getRootView();
    halo.stroke = Glint.dp(next.getContext(), 1.6f);
    halo.opacity = 1;
    next.getGlobalVisibleRect(destination);
    origin.set(destination);
    if (previous != null && Math.hypot(previous.centerX()-x,previous.centerY()-y)
        < Glint.dp(next.getContext(),120)) {
      origin.set(previous);
    } else {
      origin.inset(origin.width()/9, origin.height()/9);
      int travel = Glint.dp(next.getContext(),12);
      origin.offset(Math.round(Math.max(-travel,Math.min(travel,x-origin.centerX()))),
          Math.round(Math.max(-travel,Math.min(travel,y-origin.centerY()))));
    }
    boolean animate = StudioMotion.enabled(next.getContext());
    progress = animate ? 0 : 1;
    root.getOverlay().add(halo);
    root.getViewTreeObserver().addOnPreDrawListener(follow);
    position();
    long now = SystemClock.uptimeMillis();
    if (now-lastTick >= 100) { Haptics.tick(next); lastTick = now; }
    if (animate) {
      reveal = ValueAnimator.ofFloat(0,1);
      reveal.setDuration(205);
      reveal.setInterpolator(new OvershootInterpolator(.78f));
      reveal.addUpdateListener(a -> { progress = (float)a.getAnimatedValue(); position(); });
      reveal.start();
    }
  }

  private void position() {
    if (current == null) return;
    if (!current.isShown() || !current.getGlobalVisibleRect(destination)) { clear(); return; }
    int pad = Glint.dp(current.getContext(),4);
    destination.inset(-pad,-pad);
    frame.set(blend(origin.left,destination.left),blend(origin.top,destination.top),
        blend(origin.right,destination.right),blend(origin.bottom,destination.bottom));
    halo.setBounds(frame);
  }

  private int blend(int from,int to) { return Math.round(from+(to-from)*progress); }

  private boolean visit(View view, float reach) {
    if (view.getVisibility() != View.VISIBLE || view.getAlpha() < .1f
        || !view.isEnabled() || !view.getGlobalVisibleRect(bounds)) return false;
    float dx = Math.max(0, Math.max(bounds.left-x, x-bounds.right));
    float dy = Math.max(0, Math.max(bounds.top-y, y-bounds.bottom));
    if (dx > reach || dy > reach) return false;
    boolean marked = view.getTag(R.id.pen_hover_target) != null;
    boolean childTarget = false;
    if (!marked && view instanceof ViewGroup) {
      ViewGroup group = (ViewGroup)view;
      for (int i=group.getChildCount()-1; i>=0; i--)
        childTarget |= visit(group.getChildAt(i), reach);
    }
    if (childTarget) return true;
    // Ignore full-screen scrims and containers. The visible children remain eligible.
    if (!marked && (!view.isClickable() || view.getHeight() > Glint.dp(view.getContext(),180)
        || view.getImportantForAccessibility()==View.IMPORTANT_FOR_ACCESSIBILITY_NO)) return false;
    float distance = (float)Math.hypot(dx,dy);
    if (distance > reach) return false;
    if (view == current) currentDistance = distance;
    if (distance < best) { nearest = view; best = distance; }
    return true;
  }

  void clear() {
    if (reveal != null) { reveal.cancel(); reveal = null; }
    if (root != null) {
      if (root.getViewTreeObserver().isAlive()) root.getViewTreeObserver().removeOnPreDrawListener(follow);
      root.getOverlay().remove(halo);
      root = null;
    }
    current = nearest = null;
  }

  static final class Halo extends Drawable {
    final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Path path = new Path();
    final RectF rect = new RectF();
    float stroke, opacity;
    @Override public void draw(Canvas c) {
      rect.set(getBounds());
      rect.inset(stroke, stroke);
      Squircle.path(path,rect,Squircle.iconRadius(Math.min(rect.width(),rect.height())));
      paint.setColor(Color.WHITE);
      paint.setStyle(Paint.Style.FILL);
      paint.setAlpha(Math.round(46*opacity));
      c.drawPath(path,paint);
      paint.setStyle(Paint.Style.STROKE);
      // The darker edge keeps a white glyph or tile distinct in daylight.
      paint.setColor(Color.BLACK);
      paint.setAlpha(Math.round(140*opacity));
      paint.setStrokeWidth(stroke*2);
      c.drawPath(path,paint);
      paint.setColor(Color.WHITE);
      paint.setStrokeWidth(stroke);
      paint.setAlpha(Math.round(190*opacity));
      c.drawPath(path,paint);
    }
    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(ColorFilter filter) {}
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
  }
}
