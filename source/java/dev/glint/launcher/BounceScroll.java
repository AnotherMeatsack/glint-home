package dev.glint.launcher;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ScrollView;

/** Vertical scrolling with a resisted content offset at the native scroll limits. */
final class BounceScroll extends ScrollView {
  // Used by the Home and Library page transitions.
  static final float[] BACK = {0.56f, 1f};
  private final ScrollCushion cushion;
  private boolean shortDrag;
  private java.util.function.Supplier<SearchPanel> topPull;
  private SearchPanel pullPanel;
  private boolean committed;
  private boolean searchPull;
  private float startX,startY;

  void immediateEdgeReversal(boolean enabled) { cushion.immediateReversal = enabled; }

  void onTopPull(java.util.function.Supplier<SearchPanel> action) { topPull = action; }

  BounceScroll(Context context) {
    super(context);
    setOverScrollMode(OVER_SCROLL_NEVER);
    cushion = new ScrollCushion(this, false, offset -> {
      View content = getChildAt(0);
      if (content != null) content.setTranslationY(offset);
    });
  }

  @Override public boolean dispatchTouchEvent(MotionEvent event) {
    int action = event.getActionMasked();
    if (action == MotionEvent.ACTION_DOWN) shortDrag = false;
    if (topPull != null) {
      if (action == MotionEvent.ACTION_DOWN) {
        searchPull = !canScrollVertically(-1);
        startX = event.getRawX();
        startY = event.getRawY();
      }
      float dx = Math.abs(event.getRawX() - startX);
      float dy = event.getRawY() - startY;
      int slop = android.view.ViewConfiguration.get(getContext()).getScaledTouchSlop();
      if (event.getPointerCount() != 1 || action == MotionEvent.ACTION_CANCEL
          || (pullPanel==null && (dy < -slop || (dx > slop && dx > Math.abs(dy))))) searchPull = false;
      if (searchPull && pullPanel==null && action==MotionEvent.ACTION_MOVE
          && dy>slop && dy>dx*1.4f && !canScrollVertically(-1)) {
        pullPanel=topPull.get();
        if(pullPanel!=null){
          committed=false;
          MotionEvent cancel=MotionEvent.obtain(event);
          cancel.setAction(MotionEvent.ACTION_CANCEL);
          super.dispatchTouchEvent(cancel);
          cushion.afterTouch(cancel,false);
          cancel.recycle();
          getParent().requestDisallowInterceptTouchEvent(true);
        }
      }
      if(pullPanel!=null){
        float fraction=SearchPanel.pullProgress((dy-slop)/Glint.dp(getContext(),164));
        if(searchPull && !committed && dy>=Glint.dp(getContext(),76)){
          committed=true;
          pullPanel.focusField();
          Haptics.tick(this);
        }else if(committed && dy<Glint.dp(getContext(),48)){
          committed=false;
          pullPanel.hideKeyboard();
          pullPanel.field.clearFocus();
        }
        if(!searchPull || action==MotionEvent.ACTION_UP){
          if(searchPull && committed)pullPanel.progress.tune(Spring.PAGE_SETTLE).to(1);
          else pullPanel.close();
          pullPanel=null;
          searchPull=committed=false;
        }else pullPanel.progress.snapQuiet(fraction);
        return true;
      }
    }
    cushion.beforeTouch(event);
    boolean handled = super.dispatchTouchEvent(event);
    cushion.afterTouch(event, false);
    if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) shortDrag = false;
    return handled;
  }

  /** Inside a card that pages (the Smart Stack): when everything fits, drags belong to the card's pager, not a bounce. */
  boolean passWhenFits;
  @Override public boolean onInterceptTouchEvent(MotionEvent event) {
    if (passWhenFits && fits()) return false;
    if (cushion.blocksDrag(event)) return false;
    if (event.getActionMasked() == MotionEvent.ACTION_MOVE && fits()
        && getChildCount() != 0 && (getNestedScrollAxes() & SCROLL_AXIS_VERTICAL) == 0
        && cushion.shortPull()) {
      shortDrag = true;
      if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
      return true;
    }
    return super.onInterceptTouchEvent(event);
  }

  @Override public boolean onTouchEvent(MotionEvent event) {
    if (cushion.blocksDrag(event)) return true;
    int action = event.getActionMasked();
    if (action == MotionEvent.ACTION_MOVE && getChildCount() != 0
        && (shortDrag || fits()) && cushion.shortPull()) {
      shortDrag = true;
      return true;
    }
    if (shortDrag && action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL) return true;
    return super.onTouchEvent(event);
  }

  private boolean fits() {
    return !canScrollVertically(-1) && !canScrollVertically(1);
  }

  @Override protected boolean overScrollBy(int dx, int dy, int x, int y, int rangeX, int rangeY,
      int maxX, int maxY, boolean touch) {
    if (touch) dy = cushion.consumeDrag(dy);
    int target = y + dy;
    cushion.boundary(target - Math.max(0, Math.min(rangeY, target)), dy, touch);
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
