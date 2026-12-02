package dev.glint.launcher;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.widget.HorizontalScrollView;

/** The same edge resistance for scrolling strips, with vertical gestures left to the enclosing page. */
class BounceHorizontal extends HorizontalScrollView {
  private final ScrollCushion cushion;

  BounceHorizontal(Context context) {
    super(context);
    setOverScrollMode(OVER_SCROLL_NEVER);
    cushion = new ScrollCushion(this, true, offset -> {
      View content = getChildAt(0);
      if (content != null) content.setTranslationX(offset);
    });
  }

  @Override public boolean dispatchTouchEvent(MotionEvent event) {
    cushion.beforeTouch(event);
    boolean handled = super.dispatchTouchEvent(event);
    cushion.afterTouch(event, false);
    return handled;
  }

  @Override public boolean onInterceptTouchEvent(MotionEvent event) {
    return !cushion.blocksDrag(event) && super.onInterceptTouchEvent(event);
  }

  @Override public boolean onTouchEvent(MotionEvent event) {
    return cushion.blocksDrag(event) || super.onTouchEvent(event);
  }

  @Override protected boolean overScrollBy(int dx, int dy, int x, int y, int rangeX, int rangeY,
      int maxX, int maxY, boolean touch) {
    if (touch) dx = cushion.consumeDrag(dx);
    int target = x + dx;
    if (rangeX > 0) cushion.boundary(target - Math.max(0, Math.min(rangeX, target)), dx, touch);
    if (!touch) cushion.flingFrame();
    return super.overScrollBy(dx, dy, x, y, rangeX, rangeY, 0, 0, touch);
  }

  @Override public void fling(int velocity) {
    if (cushion.isPulled()) return;
    cushion.startFling(velocity);
    super.fling(velocity);
  }

  @Override protected void onDetachedFromWindow() {
    cushion.reset();
    super.onDetachedFromWindow();
  }
}
