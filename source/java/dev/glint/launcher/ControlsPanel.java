package dev.glint.launcher;

import android.app.NotificationManager;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.hardware.camera2.CameraManager;
import android.provider.AlarmClock;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;

/**
 * Control Center for Glint: pull down from the top-right of Home. Glass tiles that act immediately
 * (flashlight, Do Not Disturb, media) or open the system's own panel (Wi-Fi, Bluetooth, volume).
 */
final class ControlsPanel extends Overlay {
  final HomeActivity h;final LinearLayout column;final GridLayout grid;
  CameraManager cameras;String torchId;boolean torch;
  final CameraManager.TorchCallback torchCallback=new CameraManager.TorchCallback(){
    @Override public void onTorchModeChanged(String id,boolean enabled){if(id.equals(torchId)){torch=enabled;h.handler.post(ControlsPanel.this::refresh);}}
  };
  View torchTile,focusTile;

  ControlsPanel(HomeActivity h){
    super(h);this.h=h;recede=1f;
    column=new LinearLayout(h);column.setOrientation(LinearLayout.VERTICAL);column.setPadding(Glint.dp(h,22),0,Glint.dp(h,22),Glint.dp(h,24));
    addView(column,new LayoutParams(-1,-2));
    setOnClickListener(v->close());
    grid=new GridLayout(h);grid.setColumnCount(4);grid.setUseDefaultMargins(false);
    column.addView(grid,new LinearLayout.LayoutParams(-1,-2));
    cameras=h.getSystemService(CameraManager.class);
    try{for(String id:cameras.getCameraIdList()){Boolean flash=cameras.getCameraCharacteristics(id).get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE);if(flash!=null&&flash){torchId=id;break;}}}catch(Exception ignored){}
    build();
    setOnApplyWindowInsetsListener((v,in)->{android.graphics.Insets s=in.getInsets(WindowInsets.Type.systemBars());column.setPadding(column.getPaddingLeft(),s.top+Glint.dp(h,24),column.getPaddingRight(),column.getPaddingBottom());return in;});
  }

  @Override protected void onAttachedToWindow(){super.onAttachedToWindow();try{if(torchId!=null)cameras.registerTorchCallback(torchCallback,h.handler);}catch(Exception ignored){}h.hub.add(follow);}
  @Override protected void onDetachedFromWindow(){h.hub.remove(follow);try{cameras.unregisterTorchCallback(torchCallback);}catch(Exception ignored){}super.onDetachedFromWindow();}
  /** The media tile follows the player while Control Center is open (rebuilt only when what it shows changes). */
  String mediaShown="";
  final LiveHub.Listener follow=what->{if((what&(LiveHub.MEDIA|LiveHub.ACCESS))!=0&&!closing&&!mediaSignature().equals(mediaShown))build();};
  String mediaSignature(){LiveHub.Media m=h.hub.media();return m==null?"none:"+LiveHub.access(h):m.key+"|"+m.playing;}

  static final int COLUMN_DP=440;
  int columnWidth(){int w=getWidth()>0?getWidth():h.root!=null&&h.root.getWidth()>0?h.root.getWidth():getResources().getDisplayMetrics().widthPixels;return Math.min(w,Glint.dp(getContext(),COLUMN_DP));}
  int cell(){int w=columnWidth()-Glint.dp(getContext(),44);return (w-Glint.dp(getContext(),12)*3)/4;}
  int builtCell;
  @Override protected void onMeasure(int ws,int hs){
    LayoutParams lp=(LayoutParams)column.getLayoutParams();int w=Math.min(MeasureSpec.getSize(ws),Glint.dp(getContext(),COLUMN_DP));
    lp.width=w;lp.gravity=Gravity.TOP|Gravity.END;
    super.onMeasure(ws,hs);
    // A resize while open (rotation, fold) rebuilds the tiles at the new cell size, after this layout pass.
    int next=(w-Glint.dp(getContext(),44)-Glint.dp(getContext(),12)*3)/4;
    if(builtCell>0&&next!=builtCell){builtCell=next;post(this::build);}
  }

  void build(){
    grid.removeAllViews();int c=cell(),gap=Glint.dp(getContext(),12);builtCell=c;mediaShown=mediaSignature();
    // Media: 2×2.
    LiveHub.Media m=h.hub.media();int access=m!=null?LiveHub.LIVE:LiveHub.access(h);boolean off=MediaAccess.off(access);
    LinearLayout media=new LinearLayout(h);media.setOrientation(LinearLayout.VERTICAL);media.setPadding(Glint.dp(h,14),Glint.dp(h,12),Glint.dp(h,14),Glint.dp(h,10));LiquidGlass.apply(media,24,LiquidGlass.Style.REGULAR,0x33101014);
    TextView t=Glint.text(h,m==null?MediaAccess.headline(access):m.title,14,640,Glint.INK);t.setMaxLines(2);t.setEllipsize(TextUtils.TruncateAt.END);media.addView(t);
    TextView a=Glint.text(h,m==null?MediaAccess.detail(access):m.artist,12.5f,450,Glint.INK2);a.setMaxLines(off?2:1);a.setEllipsize(TextUtils.TruncateAt.END);media.addView(a,new LinearLayout.LayoutParams(-1,0,1));
    LinearLayout ctl=new LinearLayout(h);ctl.setGravity(Gravity.CENTER);
    if(off){
      // Honest about why nothing shows; Turn on opens Settings, and opening things from here is silent.
      TextView on=Today.pill(h,"Turn on",null,()->{close();MediaAccess.guide(h);});on.setContentDescription("Turn on Now Playing");ctl.addView(on,new LinearLayout.LayoutParams(-2,Glint.dp(h,48)));
    }else for(String[] g:new String[][]{{"prev","Previous"},{m!=null&&m.playing?"pause":"play",m!=null&&m.playing?"Pause":"Play"},{"next","Next"}}){
      ImageView b=new ImageView(h);b.setImageDrawable(Glyphs.make(h,g[0],Glint.INK));b.setPadding(Glint.dp(h,8),Glint.dp(h,8),Glint.dp(h,8),Glint.dp(h,8));b.setContentDescription(g[1]);
      // Prev/next only when the player supports them (nothing playing: just Play, which resumes the last player).
      boolean shown=g[0].equals("prev")?m!=null&&m.canSkipPrevious():g[0].equals("next")?m!=null&&m.canSkipNext():true;
      if(!shown)b.setVisibility(View.INVISIBLE);
      b.setOnClickListener(v->{Haptics.confirm(v);h.hub.control(g[0]);h.handler.postDelayed(this::build,350);});StudioMotion.press(b,0.85f);
      ctl.addView(b,new LinearLayout.LayoutParams(0,Glint.dp(h,48),1));
    }
    media.addView(ctl);
    media.setContentDescription(m==null?"Now Playing. "+MediaAccess.headline(access):"Now Playing. "+m.title+(m.artist.isEmpty()?"":" by "+m.artist));
    add(media,0,0,2,2,c,gap);
    // Toggles.
    torchTile=toggle("Flashlight","torch",torch,()->{try{if(torchId!=null){cameras.setTorchMode(torchId,!torch);}}catch(Exception ignored){}});add(torchTile,0,2,1,1,c,gap);
    int f=h.hub.filter();boolean dnd=f==NotificationManager.INTERRUPTION_FILTER_PRIORITY||f==NotificationManager.INTERRUPTION_FILTER_ALARMS||f==NotificationManager.INTERRUPTION_FILTER_NONE;
    focusTile=toggle("Focus","moon",dnd,()->{h.hub.filter(dnd?NotificationManager.INTERRUPTION_FILTER_ALL:NotificationManager.INTERRUPTION_FILTER_PRIORITY);h.handler.postDelayed(this::build,300);});add(focusTile,0,3,1,1,c,gap);
    add(toggle("Wi-Fi","wifi",wifiOn(),()->open(new Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)),false),1,2,1,1,c,gap);
    add(toggle("Bluetooth","bt",btOn(),()->open(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)),false),1,3,1,1,c,gap);
    // Shortcuts row.
    // Tall sliders you drag, like iPhone's: brightness and volume.
    add(new Slider(h,"sun",brightness(),this::setBrightness,"Brightness"),2,0,2,1,c,gap);
    android.media.AudioManager am=h.getSystemService(android.media.AudioManager.class);
    add(new Slider(h,"volume",am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)/(float)Math.max(1,am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)),v->am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC,Math.round(v*am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)),0),"Volume"),2,1,2,1,c,gap);
    add(shortcut("Timer","timer",()->open(new Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_SKIP_UI,false))),2,2,1,1,c,gap);
    add(app("Camera","com.sec.android.app.camera"),2,3,1,1,c,gap);
    add(app("Expert RAW","com.samsung.android.app.galaxyraw"),3,2,1,1,c,gap);
    add(shortcut("Ask Claude","assistant",()->{close();h.handler.postDelayed(()->h.compose("Claude","com.anthropic.claude"),200);}),3,3,1,1,c,gap);
    add(app("Shazam","com.shazam.android"),4,0,1,1,c,gap);
    add(app("Calculator","com.google.android.calculator"),4,1,1,1,c,gap);
    add(app("Recorder","com.sec.android.app.voicenote"),4,2,1,1,c,gap);
    add(shortcut("Sound","bell",()->open(new Intent(Settings.Panel.ACTION_VOLUME))),4,3,1,1,c,gap);
  }

  void add(View v,int row,int col,int rs,int cs,int c,int gap){
    GridLayout.LayoutParams lp=new GridLayout.LayoutParams(GridLayout.spec(row,rs),GridLayout.spec(col,cs));
    lp.width=c*cs+gap*(cs-1);lp.height=c*rs+gap*(rs-1);lp.setMargins(col==0?0:gap/2,row==0?0:gap/2,col==3||col+cs==4?0:gap/2,gap/2);
    v.setClickable(true);grid.addView(v,lp);
  }

  View toggle(String label,String glyph,boolean on,Runnable run){return toggle(label,glyph,on,run,true);}
  /** {@code inPlace}: the tile changes something right here (haptic confirm); false when it opens Settings (silent). */
  View toggle(String label,String glyph,boolean on,Runnable run,boolean inPlace){
    FrameLayout f=new FrameLayout(h);
    GradientDrawable bg=new GradientDrawable();bg.setShape(GradientDrawable.OVAL);bg.setColor(on?0xF2FFFFFF:0x2EFFFFFF);f.setBackground(bg);
    ImageView i=new ImageView(h);i.setImageDrawable(icon(glyph,on?0xFF0A0A0C:Glint.INK));
    int pad=Glint.dp(h,20);i.setPadding(pad,pad,pad,pad);f.addView(i,new FrameLayout.LayoutParams(-1,-1));
    f.setContentDescription(label+(on?", on":", off"));
    f.setOnClickListener(v->{if(inPlace)Haptics.confirm(v);run.run();});StudioMotion.press(f,0.9f);
    return f;
  }
  // Shortcuts open something (Timer, Sound, Ask Claude): opening stays silent, like opening apps from Home.
  View shortcut(String label,String glyph,Runnable run){
    FrameLayout f=new FrameLayout(h);LiquidGlass.apply(f,22,LiquidGlass.Style.REGULAR,0x33101014);
    ImageView i=new ImageView(h);i.setImageDrawable(icon(glyph,Glint.INK));int pad=Glint.dp(h,20);i.setPadding(pad,pad,pad,pad);f.addView(i,new FrameLayout.LayoutParams(-1,-1));
    f.setContentDescription(label);f.setOnClickListener(v->run.run());StudioMotion.press(f,0.9f);
    return f;
  }
  View app(String label,String pkg){
    FrameLayout f=new FrameLayout(h);LiquidGlass.apply(f,22,LiquidGlass.Style.REGULAR,0x33101014);
    ImageView i=new ImageView(h);Drawable glyph=monoGlyph(pkg);
    if(glyph!=null){i.setImageDrawable(glyph);f.addView(i,new FrameLayout.LayoutParams(Glint.dp(h,30),Glint.dp(h,30),Gravity.CENTER));}
    else{i.setImageBitmap(h.icon(pkg,Glint.dp(h,40)));f.addView(i,new FrameLayout.LayoutParams(Glint.dp(h,40),Glint.dp(h,40),Gravity.CENTER));}
    f.setContentDescription(label);f.setOnClickListener(v->{close();h.launch(pkg,i);});StudioMotion.press(f,0.9f);
    return f;
  }
  /** The app's own monochrome icon layer (Android 13 themed icons), in white, so controls read as one family. */
  Drawable monoGlyph(String pkg){
    try{Drawable d=h.getPackageManager().getApplicationIcon(pkg);
      if(android.os.Build.VERSION.SDK_INT>=33&&d instanceof AdaptiveIconDrawable&&((AdaptiveIconDrawable)d).getMonochrome()!=null){Drawable m=((AdaptiveIconDrawable)d).getMonochrome().mutate();m.setColorFilter(new PorterDuffColorFilter(Glint.INK,PorterDuff.Mode.SRC_IN));return new InsetDrawable(m,-0.25f);}
    }catch(Exception ignored){}
    return null;
  }
  boolean wifiOn(){try{return h.getSystemService(android.net.wifi.WifiManager.class).isWifiEnabled();}catch(Exception e){return false;}}
  boolean btOn(){try{android.bluetooth.BluetoothAdapter a=h.getSystemService(android.bluetooth.BluetoothManager.class).getAdapter();return a!=null&&a.isEnabled();}catch(Exception e){return false;}}
  float brightness(){try{return Settings.System.getInt(h.getContentResolver(),Settings.System.SCREEN_BRIGHTNESS)/255f;}catch(Exception e){return 0.5f;}}
  void setBrightness(float v){
    if(!Settings.System.canWrite(h)){open(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,android.net.Uri.parse("package:"+h.getPackageName())));return;}
    try{Settings.System.putInt(h.getContentResolver(),Settings.System.SCREEN_BRIGHTNESS,Math.max(1,Math.round(v*255)));}catch(Exception ignored){}
  }

  /** A tall glass slider: drag anywhere on it; the fill follows the finger, with a tick at the ends. */
  static final class Slider extends View {
    interface Change{void set(float v);}
    final Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG),bg=new Paint(Paint.ANTI_ALIAS_FLAG);final Drawable glyph;final Change change;float value,downY,downValue;final RectF r=new RectF();final Path clip=new Path();
    Slider(Context c,String glyphName,float start,Change change,String label){
      super(c);this.change=change;value=Math.max(0,Math.min(1,start));glyph=new Glyph(glyphName,0xFF2A2A30);
      bg.setColor(0x2EFFFFFF);fill.setColor(0xF2FFFFFF);setContentDescription(label);setClickable(true);
    }
    @Override protected void onDraw(Canvas c){
      r.set(0,0,getWidth(),getHeight());float rad=Glint.dp(getContext(),24);
      clip.reset();clip.addRoundRect(r,rad,rad,Path.Direction.CW);c.save();c.clipPath(clip);
      c.drawRect(r,bg);c.drawRect(0,getHeight()*(1-value),getWidth(),getHeight(),fill);c.restore();
      int s=Glint.dp(getContext(),26),x=(getWidth()-s)/2,y=getHeight()-s-Glint.dp(getContext(),18);
      glyph.setColorFilter(new PorterDuffColorFilter(value>0.12f?0xFF2A2A30:Glint.INK,PorterDuff.Mode.SRC_IN));glyph.setBounds(x,y,x+s,y+s);glyph.draw(c);
    }
    @Override public boolean onTouchEvent(MotionEvent e){
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN:downY=e.getY();downValue=value;getParent().requestDisallowInterceptTouchEvent(true);Spring.on(this,Spring.SCALE).tune(Spring.PRESS).to(1.04f);return true;
        case MotionEvent.ACTION_MOVE:{float v=Math.max(0,Math.min(1,downValue+(downY-e.getY())/getHeight()));if((v==0||v==1)&&v!=value)Haptics.tick(this);value=v;change.set(v);invalidate();return true;}
        case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:Spring.on(this,Spring.SCALE).tune(Spring.RELEASE).to(1);return true;
      }
      return true;
    }
  }

  void open(Intent i){close();try{h.start(i,null);}catch(Exception e){h.start(new Intent(Settings.ACTION_SETTINGS),null);}}
  void refresh(){build();}

  Drawable icon(String glyph,int color){
    switch(glyph){
      case "moon":{GlintWidgets.FocusPage.Moon m=new GlintWidgets.FocusPage.Moon();m.setColorFilter(new PorterDuffColorFilter(color,PorterDuff.Mode.SRC_IN));return m;}
      default:return new Glyph(glyph,color);
    }
  }

  /** Control glyphs not in the shared set. */
  static final class Glyph extends Drawable {
    final String name;final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);final Path path=new Path();
    Glyph(String n,int c){name=n;p.setColor(c);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);}
    @Override public void draw(Canvas c){
      Rect b=getBounds();float s=Math.min(b.width(),b.height())/24f;c.save();c.translate(b.left+(b.width()-24*s)/2f,b.top+(b.height()-24*s)/2f);c.scale(s,s);
      p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.9f);path.reset();
      switch(name){
        case "torch":path.moveTo(8,3);path.lineTo(16,3);path.lineTo(16,7);path.lineTo(14,11);path.lineTo(14,21);path.lineTo(10,21);path.lineTo(10,11);path.lineTo(8,7);path.close();c.drawPath(path,p);c.drawLine(12,14,12,16,p);break;
        case "wifi":c.drawArc(3,6,21,24,225,90,false,p);c.drawArc(6.5f,9.5f,17.5f,20.5f,225,90,false,p);p.setStyle(Paint.Style.FILL);c.drawCircle(12,18,1.6f,p);break;
        case "bt":path.moveTo(7,7.5f);path.lineTo(17,16.5f);path.lineTo(12,21);path.lineTo(12,3);path.lineTo(17,7.5f);path.lineTo(7,16.5f);c.drawPath(path,p);break;
        case "timer":c.drawCircle(12,13,8,p);c.drawLine(12,13,12,8.5f,p);c.drawLine(10,3,14,3,p);break;
        case "volume":path.moveTo(4,9.5f);path.lineTo(8,9.5f);path.lineTo(13,5);path.lineTo(13,19);path.lineTo(8,14.5f);path.lineTo(4,14.5f);path.close();c.drawPath(path,p);c.drawArc(11,8,19,16,-50,100,false,p);break;
        case "sun":c.drawCircle(12,12,4,p);for(int i=0;i<8;i++){c.save();c.rotate(i*45,12,12);c.drawLine(12,2.8f,12,5,p);c.restore();}break;
        case "bell":path.moveTo(6,16.5f);path.lineTo(6,11);path.cubicTo(6,7.5f,8.5f,5,12,5);path.cubicTo(15.5f,5,18,7.5f,18,11);path.lineTo(18,16.5f);path.lineTo(19.5f,18);path.lineTo(4.5f,18);path.close();c.drawPath(path,p);c.drawLine(10.5f,20.5f,13.5f,20.5f,p);break;
        case "assistant":path.moveTo(12,3.5f);path.quadTo(13,11,20.5f,12);path.quadTo(13,13,12,20.5f);path.quadTo(11,13,3.5f,12);path.quadTo(11,11,12,3.5f);c.drawPath(path,p);break;
        default:c.drawCircle(12,12,7,p);
      }
      c.restore();
    }
    @Override public void setAlpha(int a){p.setAlpha(a);}@Override public void setColorFilter(ColorFilter f){p.setColorFilter(f);}@Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
  }

  @Override void apply(float v){
    float k=Math.max(0,Math.min(1,v));
    setBackgroundColor(Color.argb(Math.round(150*k),0,0,0));
    column.setAlpha(k);column.setTranslationY((1-k)*-Glint.dp(getContext(),40));
    float sc=0.92f+0.08f*k;column.setScaleX(sc);column.setScaleY(sc);column.setPivotX(column.getWidth());column.setPivotY(0);
  }
  @Override float[] openPreset(){return Spring.EXPRESSIVE;}
}
