package dev.glint.launcher;
import android.accessibilityservice.AccessibilityService;
import android.graphics.PixelFormat;
import android.os.*;
import android.view.*;
import android.view.accessibility.*;
import android.widget.Toast;
public class TopService extends AccessibilityService {
  View hotspot;
  WindowManager wm;
  Handler h = new Handler();
  float y;
  long start;
  int sequence = 0;
  long pausedUntil = 0;
  @Override
  protected void onServiceConnected() {
    wm = (WindowManager) getSystemService(WINDOW_SERVICE);
    if (hotspot != null)
      return;
    hotspot = new View(this);
    int height = getResources().getIdentifier("status_bar_height", "dimen", "android");
    height = height > 0 ? getResources().getDimensionPixelSize(height)
                        : (int) (28 * getResources().getDisplayMetrics().density);
    WindowManager.LayoutParams p =
        new WindowManager.LayoutParams((int) (105 * getResources().getDisplayMetrics().density),
            height, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT);
    p.gravity = Gravity.TOP | Gravity.LEFT;
    p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
    hotspot.setContentDescription("Tap clock area to scroll to top; swipe down for notifications");
    hotspot.setOnTouchListener((v, e) -> {
      if (e.getAction() == MotionEvent.ACTION_DOWN) {
        y = e.getRawY();
        start = System.currentTimeMillis();
        return true;
      }
      if (e.getAction() == MotionEvent.ACTION_UP) {
        sequence++;
        if (e.getRawY() - y > 20 * getResources().getDisplayMetrics().density) {
          performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS);
          return true;
        }
        if (System.currentTimeMillis() - start > 700) {
          pausedUntil = System.currentTimeMillis() + 15000;
          Toast.makeText(this, "Scroll shortcut paused for 15 seconds", 0).show();
          return true;
        }
        if (System.currentTimeMillis() >= pausedUntil) {
          v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
          scroll(sequence, 0);
        }
        return true;
      }
      return true;
    });
    wm.addView(hotspot, p);
  }
  long area(AccessibilityNodeInfo node) {
    if (node == null)
      return 0;
    android.graphics.Rect bounds = new android.graphics.Rect();
    node.getBoundsInScreen(bounds);
    return (long) Math.max(0, bounds.width()) * Math.max(0, bounds.height());
  }
  AccessibilityNodeInfo find(AccessibilityNodeInfo n) {
    if (n == null || !n.isVisibleToUser())
      return null;
    boolean vertical = false, horizontal = false;
    for (AccessibilityNodeInfo.AccessibilityAction action : n.getActionList()) {
      int id = action.getId();
      vertical |= id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP.getId()
          || id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN.getId();
      horizontal |= id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_LEFT.getId()
          || id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT.getId();
    }
    AccessibilityNodeInfo best = n.isScrollable() && (vertical || !horizontal) ? n : null;
    for (int i = 0; i < n.getChildCount(); i++) {
      AccessibilityNodeInfo candidate = find(n.getChild(i));
      if (area(candidate) > area(best))
        best = candidate;
    }
    return best;
  }
  void scroll(int token, int count) {
    if (token != sequence || count >= 45)
      return;
    AccessibilityNodeInfo node = find(getRootInActiveWindow());
    if (node == null)
      return;
    boolean moved = false;
    if (count == 0) {
      for (AccessibilityNodeInfo.AccessibilityAction a : node.getActionList()) {
        if (a.getId()
            == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_TO_POSITION.getId()) {
          Bundle b = new Bundle();
          b.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_ROW_INT, 0);
          b.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_COLUMN_INT, 0);
          if (node.performAction(a.getId(), b))
            return;
        }
      }
    }
    moved = node.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
    if (moved)
      h.postDelayed(() -> scroll(token, count + 1), 70);
  }
  public void onAccessibilityEvent(AccessibilityEvent e) {
    if (e.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
      sequence++;
      h.removeCallbacksAndMessages(null);
    }
  }
  public void onInterrupt() {
    sequence++;
  }
  public void onDestroy() {
    sequence++;
    h.removeCallbacksAndMessages(null);
    if (wm != null && hotspot != null)
      wm.removeView(hotspot);
    super.onDestroy();
  }
}
