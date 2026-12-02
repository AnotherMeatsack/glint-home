package dev.glint.launcher;

import android.os.Bundle;
import android.os.Parcelable;

/** Typed bundle values through the Android 12 API, including extras supplied by another app. */
final class AndroidCompat {
  private AndroidCompat(){}
  static <T extends Parcelable> T parcelable(Bundle bundle,String key,Class<T> type){
    Parcelable value=bundle.getParcelable(key);
    return type.isInstance(value)?type.cast(value):null;
  }
}
