package dev.glint.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.view.MotionEvent;
import android.widget.ListView;

/** The indexed Library keeps Android's row recycling, native input and fast selection. */
final class BounceList extends ListView {
  private final ScrollCushion cushion;

  BounceList(Context context) {
    super(context);
    setOverScrollMode(OVER_SCROLL_NEVER);
    cushion = new ScrollCushion(this, false, offset -> invalidate());
  }

  @Override public boolean dispatchTouchEvent(MotionEvent event) {
    // List rows are drawn with an offset. Clear it before hit testing a new contact.
    if (event.getActionMasked() == MotionEvent.ACTION_DOWN && cushion.shown != 0) cushion.reset();
    cushion.beforeTouch(event);
    boolean handled = super.dispatchTouchEvent(event);
    cushion.afterTouch(event, true);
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
    cushion.boundary(dy, dy, touch);
    if (!touch) cushion.flingFrame();
    return super.overScrollBy(dx, dy, x, y, rangeX, rangeY, 0, 0, touch);
  }

  @Override protected void dispatchDraw(Canvas canvas) {
    if (cushion.shown == 0) {
      super.dispatchDraw(canvas);
      return;
    }
    int saved = canvas.save();
    canvas.clipRect(0, 0, getWidth(), getHeight());
    canvas.translate(0, cushion.shown);
    super.dispatchDraw(canvas);
    canvas.restoreToCount(saved);
  }

  @Override protected void onDetachedFromWindow() {
    cushion.reset();
    super.onDetachedFromWindow();
  }
}
