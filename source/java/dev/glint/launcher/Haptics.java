package dev.glint.launcher;

import android.content.Context;
import android.os.*;
import android.provider.Settings;
import android.view.HapticFeedbackConstants;
import android.view.View;

/** A small haptic vocabulary, honouring the system touch-feedback setting. */
final class Haptics {
  private Haptics(){}

  static final String[] STYLES={"Off","Subtle","Standard"};
  static int style(Context c){return Math.max(0,Math.min(2,c.getSharedPreferences("appearance",0).getInt("touch_feedback",1)));}

  static boolean allowed(Context c){
    if(style(c)==0)return false;
    try{return Settings.System.getInt(c.getContentResolver(),Settings.System.HAPTIC_FEEDBACK_ENABLED,1)!=0;}catch(Exception e){return true;}
  }

  static Vibrator vibrator(Context c){
    VibratorManager m=c.getSystemService(VibratorManager.class);
    return m==null?null:m.getDefaultVibrator();
  }

  static boolean compose(Context c,int[] primitives,float[] scales,int[] delays){
    if(!allowed(c))return false;
    Vibrator v=vibrator(c);if(v==null||!v.hasVibrator())return false;
    try{
      if(!v.areAllPrimitivesSupported(primitives))return false;
      VibrationEffect.Composition comp=VibrationEffect.startComposition();
      for(int i=0;i<primitives.length;i++)comp.addPrimitive(primitives[i],scales[i],delays==null?0:delays[i]);
      VibrationEffect effect=comp.compose();
      if(Build.VERSION.SDK_INT>=33)v.vibrate(effect,VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH));
      else v.vibrate(effect,new android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).build());
      return true;
    }catch(Exception ignored){return false;}
  }

  /** A crisp detent: page snaps, scrubber letters. */
  static void tick(View v){
    if(!allowed(v.getContext()))return;
    int type=Build.VERSION.SDK_INT>=34?(style(v.getContext())==1?HapticFeedbackConstants.SEGMENT_FREQUENT_TICK:HapticFeedbackConstants.SEGMENT_TICK):HapticFeedbackConstants.CLOCK_TICK;
    if(!v.performHapticFeedback(type))v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
  }

  /** Lifting something off the surface. */
  static void pick(View v){
    if(!allowed(v.getContext()))return;boolean subtle=style(v.getContext())==1;
    if(!compose(v.getContext(),new int[]{VibrationEffect.Composition.PRIMITIVE_QUICK_RISE,VibrationEffect.Composition.PRIMITIVE_CLICK},new float[]{subtle?.18f:.35f,subtle?.32f:.6f},new int[]{0,subtle?12:20}))v.performHapticFeedback(HapticFeedbackConstants.GESTURE_START);
  }

  /** Setting it down. */
  static void drop(View v){
    if(!allowed(v.getContext()))return;
    if(!compose(v.getContext(),new int[]{VibrationEffect.Composition.PRIMITIVE_CLICK},new float[]{style(v.getContext())==1?.3f:.55f},null))v.performHapticFeedback(HapticFeedbackConstants.GESTURE_END);
  }

  /** Confirmation for a tap that changes state. */
  static void confirm(View v){
    if(!allowed(v.getContext()))return;
    if(style(v.getContext())!=1||!compose(v.getContext(),new int[]{VibrationEffect.Composition.PRIMITIVE_CLICK},new float[]{.4f},null))v.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
  }

  /** New live information arriving on the island. */
  static void arrive(View v){compose(v.getContext(),new int[]{VibrationEffect.Composition.PRIMITIVE_LOW_TICK,VibrationEffect.Composition.PRIMITIVE_TICK},new float[]{style(v.getContext())==1?.25f:.7f,style(v.getContext())==1?.15f:.35f},new int[]{0,45});}

  /** The phone coming alive after unlock: a soft swell, barely there. */
  static void wake(Context c){compose(c,new int[]{VibrationEffect.Composition.PRIMITIVE_SLOW_RISE,VibrationEffect.Composition.PRIMITIVE_LOW_TICK},new float[]{0.18f,0.35f},new int[]{0,40});}
}
