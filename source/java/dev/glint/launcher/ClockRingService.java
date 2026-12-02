package dev.glint.launcher;

import android.app.*;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.util.Log;

/**
 * Plays the ringing alarm or timer: a short-lived foreground service that loops the sound on the ALARM stream at the
 * alarm volume, vibrates, holds a wake lock, and silences itself after 15 minutes. If the chosen sound can't be played
 * it falls back to the phone's alarm sound, then to a tone generated here, so an alarm is never silent by accident.
 */
public class ClockRingService extends Service {
  static final String ACTION_START="dev.glint.launcher.clock.RING";
  static volatile boolean running;

  final Handler h=new Handler(Looper.getMainLooper());
  MediaPlayer player;AudioTrack tone;Vibrator vibrator;PowerManager.WakeLock wake;AudioFocusRequest focus;long ringSince;int attempt;
  final Runnable silence=()->ClockRing.autoSilence(this);
  final Runnable watchdog=()->{if((player==null||!safePlaying(player))&&tone==null){Log.w(ClockSchedule.TAG,"sound did not start; trying fallback");nextSound();}};

  @Override public IBinder onBind(Intent i){return null;}
  @Override public void onCreate(){super.onCreate();running=true;}

  @Override public int onStartCommand(Intent intent,int flags,int startId){
    ClockRing.Record r=ClockRing.record(this);
    ClockRing.Record shown=r;if(shown==null){shown=new ClockRing.Record();shown.label="Alarm";shown.since=System.currentTimeMillis();}
    if(!foreground(ClockRing.ringNotification(this,shown,false))){ClockRing.backup(this);stopSelf();return START_NOT_STICKY;}
    if(r==null){stopSelf();return START_NOT_STICKY;}
    if(r.since!=ringSince){ringSince=r.since;begin(r);}   // a new ring (or the first): restart sound and the silence timer
    return START_REDELIVER_INTENT;
  }

  boolean foreground(Notification n){
    if(Build.VERSION.SDK_INT>=34&&ClockSchedule.canExact(this)){
      try{startForeground(ClockRing.NOTIF_RING,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED);return true;}catch(Throwable t){Log.w(ClockSchedule.TAG,"systemExempted refused",t);}
    }
    try{startForeground(ClockRing.NOTIF_RING,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);return true;}catch(Throwable t){Log.w(ClockSchedule.TAG,"mediaPlayback refused",t);}
    try{startForeground(ClockRing.NOTIF_RING,n);return true;}catch(Throwable t){Log.e(ClockSchedule.TAG,"startForeground failed",t);}
    return false;
  }

  String sound;
  void begin(ClockRing.Record r){
    stopSound();
    if(wake==null){wake=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"glint:clock-ring");wake.setReferenceCounted(false);}
    wake.acquire(ClockRing.AUTO_SILENCE+60_000L);
    AudioManager am=getSystemService(AudioManager.class);
    focus=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(ClockRing.alarmAttrs()).setOnAudioFocusChangeListener(ch->{}).build();
    try{am.requestAudioFocus(focus);}catch(Throwable ignored){}
    sound=r.sound;attempt=0;
    boolean inCall=am.getMode()==AudioManager.MODE_IN_CALL||am.getMode()==AudioManager.MODE_IN_COMMUNICATION;
    if(inCall)playTone(0.12f);       // on a call: a quiet beep instead of a full-volume alarm in your ear
    else if(ClockRing.soundUri(this,sound)!=null)nextSound();
    vibrate();
    h.removeCallbacks(silence);h.postDelayed(silence,ClockRing.AUTO_SILENCE-Math.max(0,System.currentTimeMillis()-r.since));
  }

  /** Try the chosen sound, then the phone's alarm sound, then a generated tone. */
  void nextSound(){
    releasePlayer();h.removeCallbacks(watchdog);
    Uri uri=null;
    if(attempt==0)uri=ClockRing.soundUri(this,sound);
    if(attempt<=1&&uri==null&&attempt<2){attempt=1;uri=ClockRing.defaultAlarm(this);}
    if(attempt>=2||uri==null){playTone(1f);return;}
    attempt++;
    try{
      MediaPlayer mp=new MediaPlayer();player=mp;
      mp.setAudioAttributes(ClockRing.alarmAttrs());mp.setDataSource(this,uri);mp.setLooping(true);
      mp.setOnPreparedListener(m->{if(player==m)try{m.start();}catch(Throwable t){nextSound();}});
      mp.setOnErrorListener((m,what,extra)->{Log.w(ClockSchedule.TAG,"player error "+what+"/"+extra);h.post(this::nextSound);return true;});
      mp.prepareAsync();
      h.postDelayed(watchdog,4000);
    }catch(Throwable t){Log.w(ClockSchedule.TAG,"cannot play "+uri,t);nextSound();}
  }
  static boolean safePlaying(MediaPlayer m){try{return m.isPlaying();}catch(Throwable t){return false;}}

  /** A two-note alarm generated here, for when no sound file can be played. */
  void playTone(float volume){
    releasePlayer();if(tone!=null)return;
    try{
      int rate=44100;int len=(int)(rate*1.4f);short[] buf=new short[len];
      float[][] beeps={{0f,0.16f,988},{0.22f,0.38f,1319},{0.5f,0.66f,988},{0.72f,0.88f,1319}};
      for(float[] b:beeps){int s=(int)(b[0]*rate),e=(int)(b[1]*rate);for(int i=s;i<e&&i<len;i++){float t=(i-s)/(float)rate;float env=Math.min(1,Math.min(t/0.01f,((e-i)/(float)rate)/0.02f));buf[i]=(short)(Math.sin(2*Math.PI*b[2]*t)*env*0.6f*Short.MAX_VALUE);}}
      AudioTrack t=new AudioTrack.Builder().setAudioAttributes(ClockRing.alarmAttrs())
        .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
        .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(len*2).build();
      t.write(buf,0,len);t.setLoopPoints(0,len,-1);t.setVolume(volume);t.play();tone=t;
    }catch(Throwable e){Log.e(ClockSchedule.TAG,"tone failed",e);}
  }

  void vibrate(){
    try{
      VibratorManager vm=getSystemService(VibratorManager.class);vibrator=vm==null?null:vm.getDefaultVibrator();if(vibrator==null||!vibrator.hasVibrator())return;
      VibrationEffect e=VibrationEffect.createWaveform(new long[]{0,700,500},1);
      if(Build.VERSION.SDK_INT>=33)vibrator.vibrate(e,VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM));
      else vibrator.vibrate(e,ClockRing.alarmAttrs());
    }catch(Throwable t){Log.w(ClockSchedule.TAG,"vibrate",t);}
  }

  void releasePlayer(){if(player!=null){MediaPlayer m=player;player=null;try{m.stop();}catch(Throwable ignored){}try{m.release();}catch(Throwable ignored){}}}
  void stopSound(){
    h.removeCallbacks(watchdog);releasePlayer();
    if(tone!=null){try{tone.stop();}catch(Throwable ignored){}tone.release();tone=null;}
    if(vibrator!=null)try{vibrator.cancel();}catch(Throwable ignored){}
  }

  @Override public void onDestroy(){
    running=false;h.removeCallbacksAndMessages(null);stopSound();
    if(focus!=null)try{getSystemService(AudioManager.class).abandonAudioFocusRequest(focus);}catch(Throwable ignored){}
    if(wake!=null&&wake.isHeld())wake.release();
    try{stopForeground(STOP_FOREGROUND_REMOVE);}catch(Throwable ignored){}
    ClockRing.Listener l=ClockRing.listener;if(l!=null&&!ClockRing.ringing(this))l.ended();
    super.onDestroy();
  }
}
