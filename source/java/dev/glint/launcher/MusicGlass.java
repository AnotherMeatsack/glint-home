package dev.glint.launcher;

import android.Manifest;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;

/** A transparent layer between LiquidGlass and the Now Playing controls. */
final class MusicGlass extends View implements OutputSpectrum.Listener {
  static final String STYLE="music_glass_style", AUDIO="music_glass_output";
  static final int REQUEST=731;
  static final int NEUTRAL=0xFF8BB8FF;
  final HomeActivity h;
  final boolean wall;
  final float d;
  final OutputSpectrum spectrum=new OutputSpectrum(this);
  final Rect visible=new Rect();
  final Paint wash=new Paint(), glow=new Paint(), ink=new Paint(Paint.ANTI_ALIAS_FLAG);
  final Path line=new Path();
  final MeterButton button;
  View header,footer;
  LiveHub.Media media;
  int accent=NEUTRAL, elapsed=0xE6FFFFFF, style=1;
  boolean running, listening, live, remote, unavailable, optIn;
  private long lastSignal, checked, lastFrame;
  final PlaybackMotion motion=new PlaybackMotion();
  private boolean settling;
  private float tailTop,tailBottom;
  private float bass, mid, high, lowTarget, midTarget, highTarget, strength;
  private boolean attached;
  private final ViewTreeObserver.OnPreDrawListener observer=()->{checkVisible();return true;};

  MusicGlass(HomeActivity home,boolean onWall){
    super(home);h=home;wall=onWall;d=getResources().getDisplayMetrics().density;
    setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    button=new MeterButton();
    ink.setStrokeCap(Paint.Cap.ROUND);ink.setStrokeJoin(Paint.Join.ROUND);
  }

  void bind(LiveHub.Media next){
    Bitmap art=next==null?null:next.art;
    if((media==null?null:media.art)!=art){
      accent=art==null||art.isRecycled()||art.getConfig()==Bitmap.Config.HARDWARE
          ?NEUTRAL:EdgeGlow.dominant(art,NEUTRAL);
      elapsed=art==null?0xE6FFFFFF:EdgeGlow.mix(accent,Color.WHITE,.62f);
      shaders();
    }
    if(next==null||!next.sameTrack(media)){
      // A change of track must not carry over any live levels. Keep the visual
      // phase continuous when the player swaps covers without a pause.
      stopAudio();unavailable=false;strength=bass=mid=high=0;
      if(next!=null&&media==null&&!settling)motion.phase=next.positionNow()*.001;
    }
    media=next;
    sync();
  }

  private boolean localOutput(){
    if(media.controller==null)return false;
    try{
      MediaController.PlaybackInfo info=media.controller.getPlaybackInfo();
      return info!=null&&info.getPlaybackType()==MediaController.PlaybackInfo.PLAYBACK_TYPE_LOCAL;
    }catch(RuntimeException dead){return false;}
  }

  boolean permitted(){return h.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED;}
  boolean apple(){return media!=null&&"com.apple.android.music".equals(media.pkg);}
  private boolean visibleCard(){
    if(!attached||media!=h.hub.media()||
        !h.resumed||h.revealPending||!hasWindowFocus()||getWindowVisibility()!=VISIBLE||!isShown()||
        !h.open.isEmpty()||h.editingHome||h.launched)return false;
    if(wall){
      if(h.todayView==null||!h.todayView.active||h.todayView.reveal<=.5f||h.todayView.editingWidgets)return false;
    }else if(h.stack==null||h.stackHome<0||!h.pageShown(h.stackHome)||h.stack.page<0||
        h.stack.page>=h.stackPages.size()||!"music".equals(h.stackPages.get(h.stack.page)))return false;
    return getGlobalVisibleRect(visible)&&visible.height()>getHeight()/4;
  }

  private boolean canAnimate(){
    if((media==null&&!settling&&!running)||!visibleCard()||header==null||footer==null)return false;
    if(media==null)return !wall&&tailBottom-tailTop>=6*d;
    return footer.getTop()-header.getBottom()>=10*d;
  }
  private boolean playing(){return media!=null&&media.playing&&media.state==PlaybackState.STATE_PLAYING;}
  private boolean wasVisible;
  void checkVisible(){
    boolean show=canAnimate();
    if(show!=wasVisible)sync();
  }
  void sync(){
    int choice=h.prefs.getInt(STYLE,1);
    style=choice>=0&&choice<=3?choice:1;
    optIn=h.prefs.getBoolean(AUDIO,false);
    if(optIn&&!permitted()){
      optIn=false;h.prefs.edit().remove(AUDIO).apply();
    }
    wasVisible=canAnimate();
    if(!wasVisible||style==0||!StudioMotion.rich(h))stop();
    else{
      boolean posted=running||settling;
      running=playing();
      if(!running){
        // Stop listening immediately. Only the already drawn shape coasts to rest.
        stopAudio();settling=motion.awake();
        if(!settling)stop();
      }else{
        settling=false;
        remote=optIn&&apple()&&!localOutput();
        if(!optIn||!apple()||remote)stopAudio();
        else if(!listening&&!unavailable){listening=true;spectrum.start();}
      }
      checked=SystemClock.uptimeMillis();
      if(!posted&&(running||settling)){lastFrame=0;postOnAnimation(frame);}
    }
    button.refresh();invalidate();
  }
  void stopAudio(){
    if(listening)spectrum.stop();
    listening=false;lastSignal=0;lowTarget=midTarget=highTarget=0;
    if(live){live=false;button.refresh();}
  }
  void stop(){
    if(running||settling){removeCallbacks(frame);invalidate();}
    settling=false;motion.reset();
    running=false;stopAudio();bass=mid=high=strength=0;lastFrame=0;
  }
  @Override protected void onAttachedToWindow(){
    super.onAttachedToWindow();attached=true;getViewTreeObserver().addOnPreDrawListener(observer);sync();
  }
  @Override protected void onDetachedFromWindow(){
    attached=false;getViewTreeObserver().removeOnPreDrawListener(observer);stop();super.onDetachedFromWindow();
  }
  @Override public void onWindowFocusChanged(boolean focus){
    super.onWindowFocusChanged(focus);
    if(focus){unavailable=false;sync();}else stop();
  }
  @Override public void onVisibilityAggregated(boolean visible){
    super.onVisibilityAggregated(visible);if(!attached)return;
    if(visible)sync();else{wasVisible=false;stop();}
  }

  @Override public void onBands(float low,float body,float air){
    if(!listening||!running)return;
    lowTarget=low;midTarget=body;highTarget=air;
    if(low+body+air>.01f)lastSignal=SystemClock.uptimeMillis();
  }
  @Override public void onUnavailable(){unavailable=true;stopAudio();button.refresh();}
  static float ease(float now,float target,float dt){
    return now+(target-now)*Math.min(1,dt*(target>now?18f:6f));
  }
  private final Runnable frame=new Runnable(){
    public void run(){
      if(!running&&!settling)return;
      long now=SystemClock.uptimeMillis();
      if(!canAnimate()||now-checked>=750||running!=playing()){
        sync();if(!running&&!settling)return;
      }
      float dt=lastFrame==0?.008f:Math.min(.1f,(now-lastFrame)*.001f);
      lastFrame=now;
      boolean signal=listening&&lastSignal!=0&&now-lastSignal<1000;
      if(signal!=live){live=signal;button.refresh();}
      strength=ease(strength,live?1:0,dt);
      bass=ease(bass,lowTarget,dt);mid=ease(mid,midTarget,dt);high=ease(high,highTarget,dt);
      motion.advance(dt,running,media==null?1:media.speed);
      if(settling&&!motion.awake()){stop();return;}
      invalidate();
      postOnAnimation(this);
    }
  };

  // One visual clock for both effects. Retarget from the visible height and
  // speed, even if a second tap arrives halfway through the first transition.
  static final class PlaybackMotion {
    float lift,velocity;
    double phase;
    boolean awake(){return lift>.002f||Math.abs(velocity)>.02f;}
    void reset(){lift=velocity=0;}
    void advance(float dt,boolean play,float speed){
      float target=play?1:0,frequency=play?13.5f:7.6f,damping=play?.68f:1f;
      float rate=Float.isFinite(speed)&&speed>0?Math.min(2,speed):1;
      int count=Math.max(1,(int)Math.ceil(dt*240));float step=dt/count;
      for(int i=0;i<count;i++){
        velocity+=(frequency*frequency*(target-lift)-2*damping*frequency*velocity)*step;
        lift=Math.max(0,lift+velocity*step);
        phase+=step*rate*lift;
      }
      if(Math.abs(target-lift)<.002f&&Math.abs(velocity)<.02f){lift=target;velocity=0;}
    }
  }

  @Override protected void onSizeChanged(int w,int height,int oldW,int oldH){shaders();}
  private void shaders(){
    float w=getWidth(),height=getHeight();if(w<=0||height<=0)return;
    float[] hsv=new float[3];Color.colorToHSV(accent,hsv);
    hsv[0]=(hsv[0]+(hsv[0]<60||hsv[0]>270?309:52))%360;hsv[1]=.68f;hsv[2]=1;
    int side=Color.HSVToColor(hsv);
    int cool=EdgeGlow.mix(side,Color.WHITE,.36f),light=EdgeGlow.mix(accent,Color.WHITE,.48f);
    // The album casts light near its edge. A separate veil under the type keeps white wallpaper readable.
    glow.setShader(new RadialGradient(w*.13f,height*.25f,w*.67f,
        new int[]{(accent&0xffffff)|0x9A000000,(accent&0xffffff)|0x32000000,accent&0xffffff},
        new float[]{0,.47f,1},Shader.TileMode.CLAMP));
    wash.setShader(new LinearGradient(0,0,0,height,
        new int[]{0x72030917,0x60051124,0x21041122,0x5D030A19},new float[]{0,.35f,.6f,1},Shader.TileMode.CLAMP));
    ink.setShader(new LinearGradient(0,0,w,0,new int[]{side,light,accent,0xFFF4FDFF,cool,side,light},
        new float[]{0,.13f,.34f,.53f,.68f,.88f,1},Shader.TileMode.CLAMP));
  }

  @Override protected void onDraw(Canvas c){
    if(media==null&&!settling)return;
    float w=getWidth(),height=getHeight();
    if(w<1||height<1)return;
    float energy=Math.min(1,motion.lift);
    if(media!=null){
      c.drawRect(0,0,w,height,wash);
      glow.setAlpha(Math.round(161+86*motion.lift));c.drawRect(0,0,w,height,glow);
    }
    if(style==0||header==null||footer==null)return;
    // The two rows share a parent. Size the effect from the actual laid-out gap so
    // larger text, short cards and the wall can never put peaks through the type.
    if(media!=null){tailTop=header.getBottom()+2*d;tailBottom=footer.getTop()-2*d;}
    float top=tailTop,bottom=tailBottom;
    if(bottom-top<6*d)return;
    float middle=(top+bottom)*.5f;
    float radius=Math.min(height*.24f,(bottom-top)*.5f);
    double t=motion.phase;
    // Session metadata can disappear entirely on Stop. Keep only a neutral
    // trace in the old waveform lane, without retaining the title or artwork.
    float opacity=media==null?energy:.30f+.70f*energy;
    float low=.42f+.22f*(float)Math.sin(t*2.7),body=.42f+.25f*(float)Math.sin(t*3.4+1),air=.36f+.2f*(float)Math.cos(t*4.3);
    low+=(bass-low)*strength;body+=(mid-body)*strength;air+=(high-air)*strength;
    radius*=.095f+.905f*motion.lift;
    c.save();c.clipRect(0,top,w,bottom);
    if(style==1)ribbons(c,w,middle,radius,t,low,body,air,opacity);
    else if(style==3)halo(c,w,middle,radius,t,low,body,air,opacity);
    else spectrum(c,w,middle,radius,t,low,body,air,opacity);
    c.restore();
  }

  // Two folded translucent ribbons. Their light catches along the outside and where the filaments cross.
  private final float[] sin1=new float[65],cos1=new float[65],sin2=new float[65],cos2=new float[65],
      sin3=new float[65],cos3=new float[65],bend=new float[65];
  private static final float[] edge=new float[65];
  static {for(int i=0;i<=64;i++)edge[i]=(float)(.74+.26*Math.sin(i*Math.PI/64));}
  private void ribbons(Canvas c,float w,float y,float a,double t,float low,float body,float air,float opacity){
    ink.setStyle(Paint.Style.STROKE);
    for(int k=0;k<2;k++){
      float amp=(k==0?.60f+low*1.38f:.52f+body*1.28f);
      float direction=k==0?1:-1;
      double phase=t*(k==0?1.78:-1.29)+k*2.1;
      // Evaluate the travelling waves once per sample, then rotate the phase
      // for the other filaments. No trigonometry in the inner path loop.
      for(int i=0;i<=64;i++){
        double x=i/64.0;
        sin1[i]=(float)Math.sin(x*8.4+phase);cos1[i]=(float)Math.cos(x*8.4+phase);
        sin2[i]=(float)Math.sin(x*15.4-phase*.67);cos2[i]=(float)Math.cos(x*15.4-phase*.67);
        sin3[i]=(float)Math.sin(x*23+t*2.7+k);cos3[i]=(float)Math.cos(x*23+t*2.7+k);
        bend[i]=(float)Math.sin(x*9-phase);
      }
      for(int j=0;j<=7;j++){
        float z=j/7f-.5f;
        float s1=(float)Math.sin(z*1.38),c1=(float)Math.cos(z*1.38);
        float s2=(float)Math.sin(z*1.8),c2=(float)Math.cos(z*1.8);
        float s3=(float)Math.sin(z),c3=(float)Math.cos(z);
        line.rewind();
        for(int i=0;i<=64;i++){
          float x=i/64f;
          float wave=(sin1[i]*c1+cos1[i]*s1)*.66f+(sin2[i]*c2-cos2[i]*s2)*.31f+
              (sin3[i]*c3+cos3[i]*s3)*(.07f+air*.17f);
          float fold=wave*edge[i]+z*.36f*bend[i];
          float v=y+direction*(a-.6f*d)*(float)Math.tanh(amp*fold);
          if(i==0)line.moveTo(0,v);else line.lineTo(w*x,v);
        }
        boolean seam=j==0||j==7;
        if(seam){ink.setStrokeWidth(d*3.6f);ink.setAlpha(Math.round(22*opacity));c.drawPath(line,ink);}
        ink.setStrokeWidth(d*(seam?.94f:.48f));ink.setAlpha(Math.round((seam?224:87)*opacity));
        c.drawPath(line,ink);
      }
    }
  }
  // Each band lights a pair of arcs on the same shallow ellipse. Use the existing
  // album gradient and the float drawArc overload to keep the animation allocation-free.
  private void halo(Canvas c,float w,float y,float a,double t,float low,float body,float air,float opacity){
    ink.setStyle(Paint.Style.STROKE);
    float x=w*.5f;
    for(int i=0;i<3;i++){
      float level=i==0?low:i==1?body:air;
      float pulse=.5f+.5f*(float)Math.sin(t*(2.1+i*.45)+i*1.8);
      float ry=a*(.35f+i*.21f+.12f*level+.055f*pulse);
      float rx=w*(.18f+i*.089f+.044f*level+.013f*pulse);
      float start=(float)((t*(i==1?-34:23+i*9)+i*57)%360);
      float sweep=56+53*level+18*pulse;
      ink.setStrokeWidth(.8f*d);ink.setAlpha(Math.round(36*opacity));
      c.drawOval(x-rx,y-ry,x+rx,y+ry,ink);
      for(int j=0;j<2;j++){
        float angle=start+j*180;
        ink.setStrokeWidth((3.6f+2*level)*d);ink.setAlpha(Math.round((13+13*level)*opacity));
        c.drawArc(x-rx,y-ry,x+rx,y+ry,angle,sweep,false,ink);
        ink.setStrokeWidth((.75f+.55f*level)*d);ink.setAlpha(Math.round((99+72*level)*opacity));
        c.drawArc(x-rx,y-ry,x+rx,y+ry,angle,sweep,false,ink);
      }
    }
  }

  private void spectrum(Canvas c,float w,float y,float a,double t,float low,float body,float air,float opacity){
    ink.setStyle(Paint.Style.STROKE);
    int count=Math.max(18,Math.min(84,Math.round(w/(4.8f*d))));
    float dx=w/count;
    for(int i=0;i<count;i++){
      float x=(i+.5f)/count;
      float band=x<.5f?low+(body-low)*x*2:body+(air-body)*(x*2-1);
      double crest=.51+.24*Math.sin(15*x-t*2)+.17*Math.sin(30*x+t*2.8)+.08*Math.cos(i*3.7+t*5);
      float center=y+(float)Math.sin(x*7-t)*a*.065f;
      float length=(a*.92f-dx*.42f)*(float)Math.tanh(crest*(.75+band*2.3)*(.70+.30*Math.sin(x*Math.PI)));
      length=Math.max(.35f*d,length);
      ink.setStrokeWidth(dx*.52f);ink.setAlpha(Math.round(223*opacity));c.drawLine(w*x,center-length,w*x,center+length*.22f,ink);
      ink.setStrokeWidth(dx*.39f);ink.setAlpha(Math.round(84*opacity));c.drawLine(w*x,center+length*.22f+dx*.55f,w*x,center+length*.78f+dx*.55f,ink);
    }
  }

  final class MeterButton extends View{
    final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    MeterButton(){
      super(MusicGlass.this.h);setOnClickListener(v->options());
      StudioMotion.press(this,.88f);setTooltipText("Music visualizer");
    }
    void refresh(){
      String mode=style==0?"off":live?"live audio":running?"playback motion":"still";
      setContentDescription("Music visualizer, "+mode+". Change effects and audio access");invalidate();
    }
    @Override protected void onDraw(Canvas c){
      float x=getWidth()/2f,y=getHeight()/2f;
      p.setStyle(Paint.Style.FILL);p.setColor(0x40091627);c.drawCircle(x,y,d*15.5f,p);
      p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(d*.8f);p.setColor(0x50FFFFFF);c.drawCircle(x,y,d*15.5f,p);
      p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeWidth(d*1.65f);p.setColor(style==0?0xAAFFFFFF:Color.WHITE);
      for(int i=-2;i<=2;i++){
        float len=d*(style==0?1:i==-2?2:i==-1?5:i==0?3.5f:i==1?6:2.4f);
        c.drawLine(x+i*d*3.2f,y-len,x+i*d*3.2f,y+len,p);
      }
      if(live){p.setStyle(Paint.Style.FILL);p.setColor(Glint.LIVE);c.drawCircle(x+11*d,y-11*d,d*3.3f,p);}
    }
  }
  void options(){
    Overlay.Sheet s=new Overlay.Sheet(h,"Music visualizer");
    String status=style==0?"The visualizer is off.":!StudioMotion.rich(h)?"Motion pauses with Reduced Motion or Battery Saver.":
        live?"Live · Reacting to the phone’s audio output.":optIn&&(!permitted()||unavailable||remote)?"Using playback motion. Live audio is unavailable.":
        optIn&&apple()?"Playback motion until an audio signal arrives.":"Playback motion follows the player’s clock.";
    h.segmented(s,"Effect",new String[]{"Off","Flow","Spectrum","Halo"},style,i->{
      h.prefs.edit().putInt(STYLE,i).apply();refresh(h);s.close();
    },status);
    h.switchRow(s,"Live audio for Apple Music",optIn&&permitted(),on->{
      if(on&&!permitted()){
        s.close();h.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},REQUEST);
      }else{h.prefs.edit().putBoolean(AUDIO,on).apply();refresh(h);s.close();}
    },true);
    TextView details=Glint.text(h,"A green dot means the visualizer detects sound. Android requires microphone permission for the phone’s mixed output, which can include other apps. Glint reads levels only while Apple Music plays and the widget is visible. Nothing is saved or sent.",14,440,Glint.INK2);
    details.setLineSpacing(0,1.13f);details.setPadding(0,(int)(6*d),0,(int)(16*d));s.content.addView(details);
    s.content.addView(Today.primary(h,"Done",false,s::close));
    h.show(s);
  }

  static void refresh(HomeActivity h){
    if(h.music!=null){h.music.backdrop.unavailable=false;h.music.backdrop.sync();}
    if(h.todayView!=null){MusicGlass g=h.todayView.nowPlaying.backdrop;g.unavailable=false;g.sync();}
  }
  static void permissionResult(HomeActivity h,int[] result){
    boolean allowed=result.length>0&&result[0]==PackageManager.PERMISSION_GRANTED;
    h.prefs.edit().putBoolean(AUDIO,allowed).apply();refresh(h);
    if(!allowed)Toast.makeText(h,"Live audio is off. Playback motion is still available.",Toast.LENGTH_SHORT).show();
  }
}
