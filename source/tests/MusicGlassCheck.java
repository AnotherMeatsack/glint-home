package dev.glint.launcher;

import android.Manifest;
import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.*;
import android.view.View;
import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.atomic.AtomicReference;

/** Disposable emulator only. All playback metadata and artwork are synthetic. */
public final class MusicGlassCheck extends Instrumentation {
  volatile HomeActivity home;
  boolean movie,probe;
  int checks, warmAccent;
  Bitmap warm, cool;

  @Override public void onCreate(Bundle b) {
    super.onCreate(b);
    probe = b != null && "1".equals(b.getString("probe"));
    movie = b != null && "1".equals(b.getString("movie"));
    start();
  }
  @Override public void callActivityOnResume(Activity a) {
    super.callActivityOnResume(a);
    if (a instanceof HomeActivity) home = (HomeActivity)a;
  }
  void require(boolean ok, String message) {
    checks++;
    if (!ok) throw new AssertionError(message);
  }
  void main(Runnable task) {
    AtomicReference<Throwable> error = new AtomicReference<>();
    runOnMainSync(() -> { try { task.run(); } catch (Throwable t) { error.set(t); } });
    if (error.get() != null) throw new RuntimeException(error.get());
  }
  void status(String key, String value) {
    Bundle b = new Bundle(); b.putString(key, value); sendStatus(1, b);
  }
  void motion() {
    for (int fps : new int[]{30,60,90,120}) {
      MusicGlass.PlaybackMotion m = new MusicGlass.PlaybackMotion();
      float dt=1f/fps, peak=0;
      for(int i=0;i<fps;i++){m.advance(dt,true,1);peak=Math.max(peak,m.lift);}
      require(peak>1.02f&&peak<1.08f&&Math.abs(1-m.lift)<.003f,"Wake overshoot at "+fps);
      double phase=m.phase;
      for(int i=0;i<fps/4;i++)m.advance(dt,false,0);
      require(m.lift>.39f&&m.lift<.52f&&m.phase>phase,"Pause decay at "+fps);
      float before=m.lift;
      m.advance(.001f,true,1);
      require(Math.abs(m.lift-before)<.01f&&m.velocity<0,"Resume jumped at "+fps);
      for(int i=0;i<fps;i++)m.advance(dt,true,1);
      for(int i=0;i<2*fps;i++)m.advance(dt,false,0);
      require(!m.awake()&&m.lift==0,"Animation did not sleep at "+fps);
    }
  }

  void bands() {
    byte[] fft = new byte[1024];
    float[] out = new float[3];
    fft[0] = fft[1] = 127;
    fft[2] = fft[3] = 1;
    OutputSpectrum.levels(fft, 48000, out);
    require(out[0] == 0 && out[1] == 0 && out[2] == 0, "Noise floor, DC or Nyquist leaked");
    int[] bins = {4, 44, 256};
    for (int i = 0; i < bins.length; i++) {
      int at = bins[i] + (i & 1);
      fft[at] = -96;
      OutputSpectrum.levels(fft, 48000, out);
      require(out[i] > .5f && out[i] <= 1f, "Lost band " + i);
      require(out[(i+1)%3] == 0 && out[(i+2)%3] == 0, "Bleed from band " + i);
      fft[at] = 0;
    }
    OutputSpectrum.levels(fft, 48000, out);
    require(out[0] + out[1] + out[2] == 0, "Held previous frame during silence");
  }

  static void shape(Canvas canvas, Paint p, int color, int... xy) {
    Path path = new Path(); path.moveTo(xy[0], xy[1]);
    for (int i = 2; i < xy.length; i += 2) path.lineTo(xy[i], xy[i+1]);
    path.close(); p.setColor(color); canvas.drawPath(path, p);
  }
  static Bitmap cover(boolean ocean) {
    Bitmap b = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(b);
    Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    int[] sky = ocean ? new int[]{0xff00395f, 0xff04bac1, 0xffd0fdf9}
                      : new int[]{0xffba245c, 0xffff6433, 0xffffb75b};
    p.setShader(new LinearGradient(0, 0, 112, 280, sky, null, Shader.TileMode.CLAMP));
    c.drawRect(0, 0, 400, 400, p); p.setShader(null);
    if (ocean) {
      p.setColor(0xffcefff5); c.drawCircle(128, 132, 62, p);
      shape(c,p,0xff98ece7, 110,240, 285,82, 400,177, 400,320, 110,320);
      shape(c,p,0xff0e8197, 163,267, 285,82, 247,219, 329,238, 360,282);
      for (int i=0;i<5;i++) {
        int y = 211+i*31;
        Path wave = new Path(); wave.moveTo(0,y);
        wave.cubicTo(145,y-82, 192,y+90, 400,y-14);
        wave.lineTo(400,400); wave.lineTo(0,400); wave.close();
        p.setColor(Color.rgb(2,190-i*37,193-i*27)); c.drawPath(wave,p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(3); p.setColor(0xaaffffff);
        c.drawPath(wave,p); p.setStyle(Paint.Style.FILL);
      }
    } else {
      p.setColor(0xffffebad); c.drawCircle(239,174,121,p);
      shape(c,p,0xffec523b, 0,272, 97,157, 154,195, 225,151, 400,269, 400,400, 0,400);
      shape(c,p,0xffac2859, 0,130, 159,238, 254,255, 400,188, 400,400, 0,400);
      shape(c,p,0xff5a214f, 0,292, 78,234, 182,276, 265,290, 400,206, 400,400, 0,400);
      shape(c,p,0xff29183d, 0,270, 135,335, 264,311, 400,274, 400,400, 0,400);
    }
    return b;
  }
  void save(Bitmap b, File file) throws Exception {
    require(b != null, "Missing " + file.getName());
    try (FileOutputStream out = new FileOutputStream(file)) {
      require(b.compress(Bitmap.CompressFormat.PNG, 100, out), "Write failed " + file.getName());
    } finally { b.recycle(); }
  }
  void capture(String name) throws Exception {
    Thread.sleep(name.equals("controls")?1900:700);
    save(getUiAutomation().takeScreenshot(), new File(getTargetContext().getExternalFilesDir(null), name+".png"));
  }
  void wallpaper() throws Exception {
    Bitmap b = Bitmap.createBitmap(540,1170,Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(b); Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    p.setShader(new LinearGradient(0,0,540,1170,new int[]{0xff0b1541,0xff286b9b,0xffb66b80,0xff291c46},null,Shader.TileMode.CLAMP));
    c.drawRect(0,0,540,1170,p); p.setShader(null);
    p.setColor(0xffdba58e); c.drawCircle(380,430,160,p);
    p.setColor(0xff27496d); c.drawCircle(120,850,260,p);
    File file = new File(getTargetContext().getCacheDir(),"music-check-wallpaper.png");
    save(b,file);
    AtomicReference<Boolean> chosen = new AtomicReference<>();
    try {
      main(() -> GlassWallpaper.choose(home,Uri.fromFile(file),ok -> {
        if (ok) home.syncBackdrop();
        chosen.set(ok);
      }));
      for (int i=0; i<120 && chosen.get()==null; i++) Thread.sleep(100);
      require(Boolean.TRUE.equals(chosen.get()), "Test wallpaper unavailable");
    } finally { file.delete(); }
  }

  void bind(LiveHub.Media m) {
    home.hub.media = m;
    home.music.update(m);
    home.todayView.nowPlaying.update(System.currentTimeMillis());
    home.music.backdrop.sync();
  }
  void play(Bitmap cover, boolean playing) {
    LiveHub.Media m = new LiveHub.Media();
    m.app = "Apple Music"; m.pkg = "com.apple.android.music";
    m.title = cover == cool ? "Glass Tides" : "After the Sun";
    m.artist = cover == cool ? "North Channel" : "Paloma Vale";
    m.art = cover; m.artSig = LiveHub.artSig(cover);
    m.duration = 214000; m.position = cover == cool ? 123000 : 84000;
    m.positionUpdateTime = SystemClock.elapsedRealtime();
    m.state = playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED;
    m.playing = playing; m.key = m.title + m.state;
    m.actions = PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS;
    bind(m);
  }
  void style(int style) {
    home.prefs.edit().putInt(MusicGlass.STYLE, style).apply();
    home.music.backdrop.sync();
    require(home.music.backdrop.style == style, "Style did not update");
  }
  void still(String why) {
    MusicGlass g = home.music.backdrop;
    require(!g.running && !g.listening && !g.live, "Animation or audio active " + why);
  }
  // Optional emulator probe. Exercise Android's output effect on generated PCM,
  // separately from deterministic frequency checks. Never run on an owner's phone.
  void outputCheck() throws Exception {
    require(home.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED,
        "Grant RECORD_AUDIO only on the disposable emulator for this test");
    int rate=48000;
    short[] samples=new short[rate];
    for(int i=0;i<rate;i++){
      double phase=2*Math.PI*i/rate;
      samples[i]=(short)(5000*Math.sin(94*phase)+4000*Math.sin(984*phase)+3500*Math.sin(6050*phase));
    }
    android.media.AudioTrack track=new android.media.AudioTrack.Builder()
        .setAudioFormat(new android.media.AudioFormat.Builder().setSampleRate(rate)
            .setChannelMask(android.media.AudioFormat.CHANNEL_OUT_MONO)
            .setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT).build())
        .setTransferMode(android.media.AudioTrack.MODE_STATIC)
        .setBufferSizeInBytes(samples.length*2).build();
    android.media.session.MediaSession session=new android.media.session.MediaSession(home,"Glass check");
    try {
      require(track.write(samples,0,samples.length)==samples.length,"Test tone write");
      track.setLoopPoints(0,samples.length,-1);track.play();
      main(()->{
        home.hub.media.controller=session.getController();
        home.prefs.edit().putBoolean(MusicGlass.AUDIO,true).apply();
        home.music.backdrop.sync();
        require(home.music.backdrop.listening,"Missing opt-in");
      });
      boolean[] received={false};
      for(int i=0;i<30&&!received[0];i++){
        Thread.sleep(100);
        main(()->received[0]=home.music.backdrop.live);
      }
      status("output_probe",received[0]?"signal":"unavailable");
      if(received[0])capture("live");
      main(()->{
        MusicGlass g=home.music.backdrop;
        require(g.running,"Fallback motion stopped");
        play(warm,false);still("audio during pause");
        play(warm,true);
        home.hub.media.controller=session.getController();g.sync();
        require(g.listening,"No restart");
        session.setPlaybackToRemote(new android.media.VolumeProvider(android.media.VolumeProvider.VOLUME_CONTROL_FIXED,1,1){});
        g.sync();
        require(!g.listening&&!g.live,"Mixed output still active while casting");
        session.setPlaybackToLocal(new android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA).build());
        g.sync();require(g.listening,"Local route did not recover");
        home.hub.media.pkg="com.example.unrelated";
        bind(home.hub.media);
        require(!g.listening&&!g.live,"Active outside Apple Music");
        home.prefs.edit().remove(MusicGlass.AUDIO).apply();
      });
    } finally {track.stop();track.release();session.release();}
  }

  void verify() throws Exception {
    main(() -> {
      home.closeAll(false);
      require(home.stackPages.contains("music") && home.stackPages.contains("weather"), "Missing stack pages");
      home.stack.go(home.stackPages.indexOf("music"), false);
      play(warm, true);
    });
    Thread.sleep(1100);
    int[] rect = new int[4];
    main(() -> {
      MusicGlass g = home.music.backdrop;
      require(g.isShown() && g.running && g.style == 1, "Expected Flow on the visible widget");
      require(!g.listening && !g.live, "Audio requires explicit opt-in");
      require(home.music.prev.isShown() && home.music.play.isShown() && home.music.next.isShown(), "Transport missing");
      require("Pause".contentEquals(home.music.play.getContentDescription()), "Wrong play state");
      require(home.music.progress.getScaleX() > 0 && home.music.progress.getScaleX() < 1, "Progress missing");
      warmAccent = g.accent;
      home.music.getLocationOnScreen(rect); rect[2] = home.music.getWidth(); rect[3] = home.music.getHeight();
    });
    status("music_rect",rect[0]+","+rect[1]+","+rect[2]+","+rect[3]);
    if(probe){outputCheck();return;}
    if (movie) {
      status("movie_start","1");
      Thread.sleep(1500); // Recording lead-in.
      Thread.sleep(6000);
      main(() -> { style(2); play(cool,true); });
      Thread.sleep(6000);
      return;
    }
    capture("flow");
    main(() -> { style(3); play(warm,true); });
    capture("halo");
    main(() -> require(home.music.backdrop.style==3&&home.music.backdrop.running,"Halo stopped"));
    main(() -> { style(2); play(cool,true); });
    capture("spectrum");
    main(() -> {
      require(home.music.backdrop.accent != warmAccent, "Same-size cover swap retained old palette");
      require(home.music.backdrop.style == 2 && home.music.backdrop.running, "Spectrum lost on track change");
      MusicGlass g=home.music.backdrop;
      float height=g.motion.lift;
      double phase=g.motion.phase;
      bind(null);
      require(!g.running&&!g.listening&&g.media==null&&g.motion.lift==height,"Stop leaked state or lost the trace");
      play(cool,true);
      require(g.motion.phase==phase&&g.motion.lift==height,"Session reconnected with a jump");
      play(cool,false);
      require(height>.5f&&g.motion.lift==height&&!g.listening,"Pause cut the tail");
      play(cool,true);
      require(g.motion.lift==height&&g.running,"Rapid resume jumped");
      play(cool,false);
      require("Play".contentEquals(home.music.play.getContentDescription()), "Wrong paused control");
    });
    Thread.sleep(1100);capture("paused");
    main(() -> {
      still("while paused");
      require(!home.music.backdrop.motion.awake(),"Paused tail never settled");
      play(null,true);
      require(home.music.backdrop.running && !home.music.backdrop.live, "Missing-art fallback");
    });
    capture("no-art");
    main(()->{
      home.hub.media.duration=0;bind(home.hub.media);
      require(home.music.bar.getVisibility()!=View.VISIBLE,"Radio shows a fictitious duration");
    });
    Thread.sleep(200);
    main(()->{
      require(home.music.backdrop.running,"No visualizer for radio");
      play(warm,true);style(1);home.pager.spring.snap(-1);
    });
    Thread.sleep(600);
    main(()->home.todayView.scroll.scrollTo(0,Math.max(0,home.todayView.nowPlaying.wrap.getTop()-160)));
    Thread.sleep(400);
    main(()->{
      still("behind the widget wall");
      MusicGlass wall=home.todayView.nowPlaying.backdrop;
      require(wall.running&&!wall.listening,"Widget wall failed to animate");
      require(wall.accent==home.music.backdrop.accent,"Artwork mismatch");
    });
    capture("wall");
    main(()->{
      home.todayView.scroll.scrollTo(0,0);
      home.goHome(false);
    });
    Thread.sleep(400);
    main(()->require(!home.todayView.nowPlaying.backdrop.running,"Wall still active behind Home"));
    main(() -> { play(warm,true); home.music.backdrop.options(); });
    capture("controls");
    main(() -> {
      require(!home.open.isEmpty(), "No visualizer controls");
      still("covered by settings");
      home.closeAll(false);
      style(0); still("while disabled");
      style(1);
      home.getSharedPreferences("appearance",0).edit().putBoolean("reduce_motion",true).apply();
      home.music.backdrop.sync(); still("in reduced motion");
      home.getSharedPreferences("appearance",0).edit().putBoolean("reduce_motion",false).apply();
      home.music.backdrop.sync();
      require(home.music.backdrop.running, "Motion did not resume");
      if (home.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
        home.prefs.edit().putBoolean(MusicGlass.AUDIO,true).apply();
        home.music.backdrop.sync();
        require(!home.music.backdrop.listening && !home.music.backdrop.live, "Capture without permission");
        require(!home.prefs.getBoolean(MusicGlass.AUDIO,false),"Remembered opt-in without permission");
        home.prefs.edit().remove(MusicGlass.AUDIO).apply();
      }
      home.stack.go(home.stackPages.indexOf("weather"),false);
    });
    Thread.sleep(350);
    main(() -> {
      still("off screen");
      home.stack.go(home.stackPages.indexOf("music"),false);
      bind(null);
      still("without a session");
      require(home.music.bar.getVisibility() == View.GONE && home.music.progress.getScaleX()==0, "Stale progress");
      require(!home.todayView.nowPlaying.shown && home.music.media == null, "Stale media");
    });
  }

  @Override public void onStart() {
    Bundle result = new Bundle();
    try {
      require("ranchu".equals(Build.HARDWARE) || "goldfish".equals(Build.HARDWARE), "Disposable emulator required");
      bands();motion();
      Context ctx = getTargetContext();
      ctx.getSharedPreferences("studio",0).edit().putBoolean("welcomed",true).putBoolean("system_wallpaper",false)
          .remove(MusicGlass.STYLE).remove(MusicGlass.AUDIO).commit();
      ctx.getSharedPreferences("appearance",0).edit().putBoolean("reduce_motion",false).commit();
      ctx.startActivity(new Intent(ctx,HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
      for (int i=0; i<100 && (home==null || !home.hasWindowFocus()); i++) Thread.sleep(100);
      require(home!=null && home.hasWindowFocus(), "Home did not launch");
      warm = cover(false); cool = cover(true);
      if (Build.VERSION.SDK_INT >= 33) wallpaper();
      Thread.sleep(1000);
      verify();
      result.putString("result","passed");
    } catch (Throwable t) {
      result.putString("error", android.util.Log.getStackTraceString(t));
    } finally {
      if (home!=null) main(() -> {
        home.prefs.edit().remove(MusicGlass.STYLE).remove(MusicGlass.AUDIO).apply();
        home.getSharedPreferences("appearance",0).edit().putBoolean("reduce_motion",false).apply();
        bind(null);
      });
    }
    result.putInt("checks",checks);
    finish(result.containsKey("error") ? 0 : -1, result);
  }
}
