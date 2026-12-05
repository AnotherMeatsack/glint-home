package dev.glint.launcher;

import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/** Resistance and return shared by Glint's scrolling surfaces. Native containers own logical scroll and fling. */
final class ScrollCushion {
  static final float[] RETURN = {0.38f, 0.82f};
  private static final float RESISTANCE = 0.45f;

  static float limit(float viewport, float density) {
    return Math.max(1f, Math.min(viewport * 0.28f, 64f * density));
  }

  static float rubber(float distance, float viewport, float density) {
    float limit = limit(viewport, density);
    float weighted = Math.abs(distance) * RESISTANCE;
    return Math.signum(distance) * limit * (weighted / (limit + weighted));
  }

  static float unravel(float distance, float viewport, float density) {
    float limit = limit(viewport, density);
    float absolute = Math.min(Math.abs(distance), limit * 0.999f);
    return Math.signum(distance) * absolute * limit / (RESISTANCE * (limit - absolute));
  }

  static float velocity(float speed, float density) {
    float cap = 1450f * density;
    return Math.max(-cap, Math.min(cap, speed * RESISTANCE));
  }

  static float releaseVelocity(float speed, float offset, float viewport, float density) {
    float remaining = 1f - Math.min(1f, Math.abs(offset) / limit(viewport, density));
    return velocity(speed * remaining * remaining, density);
  }

  final View host;
  final boolean horizontal;
  final float density;
  final int slop;
  final Spring spring;
  float shown, raw;
  private boolean enabled;
  boolean immediateReversal;
  private int pointer = -1;
  private int axis;
  private float origin, crossOrigin, carried, last, speed, deadZone;
  private long lastMove, lastFlingFrame, flingDeadline;
  private int flingDirection;
  private boolean nativePull;

  ScrollCushion(View host, boolean horizontal, Spring.Setter draw) {
    this.host = host;
    this.horizontal = horizontal;
    density = host.getResources().getDisplayMetrics().density;
    slop = ViewConfiguration.get(host.getContext()).getScaledTouchSlop();
    spring = new Spring(host, 0, offset -> {
      shown = offset;
      draw.set(offset);
    }, 0.23f * density).tune(RETURN);
  }

  void beforeTouch(MotionEvent event) {
    int action = event.getActionMasked();
    if (action == MotionEvent.ACTION_DOWN) {
      enabled = StudioMotion.enabled(host.getContext());
      if (enabled) {
        spring.stop();
        raw = unravel(shown, extent(), density);
      } else {
        reset();
      }
      flingDirection = 0;
      axis = 0;
      speed = 0;
      focus(event, 0);
    } else if (action == MotionEvent.ACTION_POINTER_DOWN) {
      focus(event, event.getActionIndex());
    } else if (action == MotionEvent.ACTION_POINTER_UP
        && event.getPointerId(event.getActionIndex()) == pointer) {
      focus(event, event.getActionIndex() == 0 ? 1 : 0);
    } else if (action == MotionEvent.ACTION_MOVE) {
      nativePull = false;
      int index = event.findPointerIndex(pointer);
      if (index < 0) return;
      float at = primary(event, index);
      float primary = Math.abs(at - origin);
      float cross = Math.abs(cross(event, index) - crossOrigin);
      if (axis == 0 && Math.max(primary, cross) > slop) {
        if (primary > cross * 1.15f) axis = 1;
        else if (cross > primary * 1.15f) axis = -1;
      }
      long now = event.getEventTime();
      if (now > lastMove) speed = (at - last) * 1000f / (now - lastMove);
      last = at;
      lastMove = now;
    }
  }

  private void focus(MotionEvent event, int index) {
    pointer = event.getPointerId(index);
    origin = last = primary(event, index);
    crossOrigin = cross(event, index);
    carried = raw;
    deadZone = axis == 1 ? 0f : slop;
    lastMove = event.getEventTime();
    speed = 0;
  }

  private float primary(MotionEvent event, int index) {
    return horizontal ? event.getX(index) : event.getY(index);
  }

  private float cross(MotionEvent event, int index) {
    return horizontal ? event.getY(index) : event.getX(index);
  }

  private float extent() {
    return horizontal ? host.getWidth() : host.getHeight();
  }

  boolean blocksDrag(MotionEvent event) {
    return event.getActionMasked() == MotionEvent.ACTION_MOVE && axis != 1;
  }

  boolean shortPull() {
    if (!enabled || axis != 1) return false;
    float drag = last - origin;
    setRaw(carried + Math.signum(drag) * Math.max(0, Math.abs(drag) - deadZone));
    return true;
  }

  void afterTouch(MotionEvent event, boolean list) {
    int action = event.getActionMasked();
    if (action == MotionEvent.ACTION_MOVE && list && raw != 0 && !nativePull
        && Math.signum(speed) != Math.signum(raw) && axis == 1) {
      setRaw(0);
    }
    if (action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL) return;
    boolean fresh = action == MotionEvent.ACTION_UP && event.getEventTime() - lastMove < 50;
    if (raw != 0) {
      float outward = fresh && Math.signum(speed) == Math.signum(raw) ? speed : 0;
      raw = 0;
      spring.fling(0, releaseVelocity(outward, shown, extent(), density), null);
    } else if (list && enabled && fresh && axis == 1 && Math.abs(speed) > 250f * density) {
      startFling((int) -speed);
    }
    pointer = -1;
  }

  boolean isPulled() {
    return raw != 0;
  }

  /** Opposite finger travel uses up the held cushion before moving the logical scroll position. */
  int consumeDrag(int delta) {
    if (!enabled || raw == 0 || Math.signum(delta) != Math.signum(raw)) return delta;
    // Weather must hand a reversed drag back to native scrolling immediately, including
    // a fresh touch catching an edge-return spring. Raw pull can be much larger than
    // the visible offset, so paying it back could swallow an entire second gesture.
    if (immediateReversal) { setRaw(0); return delta; }
    int consumed = Math.min(Math.abs(delta), Math.round(Math.abs(raw)));
    float signed = Math.copySign(consumed, delta);
    setRaw(raw - signed);
    return delta - (int) signed;
  }

  void boundary(int delta, int movement, boolean touch) {
    if (!enabled || delta == 0) return;
    if (touch && axis == 1) {
      nativePull = true;
      setRaw(raw - delta);
    } else if (!touch && pointer == -1 && flingDirection == Integer.signum(delta)) {
      long now = SystemClock.uptimeMillis();
      if (now < flingDeadline) {
        float speed = -movement * 1000f / Math.max(8L, Math.min(17L, now - lastFlingFrame));
        if (Math.abs(speed) > 150f * density) spring.fling(0, velocity(speed, density), null);
      }
      flingDirection = 0;
    }
  }

  void flingFrame() {
    if (flingDirection == 0) return;
    long now = SystemClock.uptimeMillis();
    if (now - lastFlingFrame >= 90) flingDirection = 0;
    else lastFlingFrame = now;
  }

  void startFling(int velocity) {
    if (!enabled) return;
    flingDirection = Integer.signum(velocity);
    lastFlingFrame = SystemClock.uptimeMillis();
    flingDeadline = lastFlingFrame + 2000;
  }

  private void setRaw(float distance) {
    raw = Math.abs(distance) < 0.5f ? 0 : distance;
    spring.snapQuiet(rubber(raw, extent(), density));
  }

  void reset() {
    raw = 0;
    flingDirection = 0;
    spring.snapQuiet(0);
  }
}
