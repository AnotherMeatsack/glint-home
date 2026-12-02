package dev.glint.launcher;

import android.app.NotificationManager;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.os.*;
import android.view.animation.Interpolator;

/** One finite vibration scheduled with the first painted frame of the edge sweep. */
final class EdgeFeedback {
  static final String KEY="sweep_haptic";
  static final String[] LEVELS={"Off","Light","Medium","Strong"};
  static int level(Context c){return Math.max(0,Math.min(3,c.getSharedPreferences("edge",0).getInt(KEY,Edition.PERSONAL?2:0)));}

  static void play(Context c,Interpolator travel,boolean preview){
    int level=level(c);
    if(level==0||!Haptics.allowed(c))return;
    if(!preview){
      AudioManager audio=c.getSystemService(AudioManager.class);
      NotificationManager notifications=c.getSystemService(NotificationManager.class);
      if(audio==null||audio.getRingerMode()==AudioManager.RINGER_MODE_SILENT||notifications==null||notifications.getCurrentInterruptionFilter()!=NotificationManager.INTERRUPTION_FILTER_ALL)return;
    }
    Vibrator motor=Haptics.vibrator(c);
    if(motor==null||!motor.hasVibrator())return;
    try{
      VibrationEffect effect;
      if(motor.hasAmplitudeControl()){
        // Short pulses follow successive distances around the rim. The faster part of the
        // visual sweep packs them closer together. A small final pulse lands at the bottom.
        int count=41;
        long[] durations=new long[count+2];int[] amplitudes=new int[count+2];
        int peak=level==1?64:level==2?112:170;
        for(int i=0;i<count;i++){
          float t=(i+.5f)/count,p=travel.getInterpolation(t);
          float pulse=(float)Math.pow(Math.max(0,Math.cos((p-.03f)*Math.PI*7)),3);
          float envelope=Math.min(1,(1-p)*5f);
          durations[i]=EdgeGlow.SWEEP/count;
          amplitudes[i]=Math.round(peak*pulse*envelope);
        }
        durations[count]=18;amplitudes[count]=peak;
        durations[count+1]=22;amplitudes[count+1]=peak/3;
        effect=VibrationEffect.createWaveform(durations,amplitudes,-1);
      }else{
        long pulse=5+level*3;
        effect=VibrationEffect.createWaveform(new long[]{0,pulse,205-pulse,pulse,150-pulse,pulse,EdgeGlow.SWEEP-355-pulse,pulse},-1);
      }
      int usage=preview?AudioAttributes.USAGE_ASSISTANCE_SONIFICATION:AudioAttributes.USAGE_NOTIFICATION;
      motor.vibrate(effect,new AudioAttributes.Builder().setUsage(usage).build());
    }catch(RuntimeException unavailable){android.util.Log.w("GlintEdge","Edge vibration unavailable",unavailable);}
  }
  private EdgeFeedback(){}
}
