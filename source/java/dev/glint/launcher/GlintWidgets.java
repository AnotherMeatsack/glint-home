package dev.glint.launcher;

import android.app.NotificationManager;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;
import android.media.session.PlaybackState;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.util.*;

/** Glint's own widgets for the Smart Stack: Light, Now Playing and Focus. All on-device. */
final class GlintWidgets {
  private GlintWidgets(){}

  // ------------------------------------------------------------------------------------------
  /** A photographer's light meter for the day: the sun's path, the golden and blue bands, and where it is now. */
  static final class LightPage extends FrameLayout {
    final HomeActivity h;final LinearLayout content;final TextView phase,detail;final Arc arc;
    LightPage(HomeActivity h){
      super(h);this.h=h;LiquidGlass.apply(this,26,LiquidGlass.Style.REGULAR,Glint.CARD_TINT);setClipToOutline(true);
      content=Today.column(h);content.setPadding(Glint.dp(h,18),Glint.dp(h,14),Glint.dp(h,18),Glint.dp(h,14));
      LinearLayout head=Today.row(h);
      head.addView(Today.headGlyph(h,Glyphs.make(h,"sun",Glint.INK)),new LinearLayout.LayoutParams(Glint.dp(h,24),Glint.dp(h,24)));
      phase=Glint.text(h,"",15,640,Glint.INK);phase.setPadding(Glint.dp(h,9),0,0,0);head.addView(phase,new LinearLayout.LayoutParams(0,-2,1));
      detail=Glint.numerals(Glint.text(h,"",12,520,Glint.INK2));head.addView(detail);
      content.addView(head);
      arc=new Arc(h);content.addView(arc,new LinearLayout.LayoutParams(-1,0,1));
      addView(content,new LayoutParams(-1,-1));
      setContentDescription("Light");
    }
    void update(){
      long now=System.currentTimeMillis();SunLight.Light l=SunLight.at(now,TimeZone.getDefault());SunLight.Day d=SunLight.day(now,TimeZone.getDefault());
      Today.tick(phase,l.phase);
      String next=null;
      if(now<d.sunrise)next="Sunrise "+Today.clock(d.sunrise);
      else if(now<d.goldenEveningStart)next="Golden hour "+Today.clock(d.goldenEveningStart);
      else if(now<d.sunset)next="Sunset "+Today.clock(d.sunset);
      else if(now<d.blueEveningEnd)next="Blue hour ends "+Today.clock(d.blueEveningEnd);
      // After dark the card looks ahead: the arc, header and labels all describe tomorrow, so the times agree.
      SunLight.Day shown=now>=d.blueEveningEnd?SunLight.day(now+86400000L,TimeZone.getDefault()):d;
      if(now>=d.blueEveningEnd)next="Sunrise "+Today.clock(shown.sunrise);
      else if(next==null)next="";
      Today.tick(detail,next);
      arc.set(shown,l,now);
      setContentDescription("Light. "+l.phase+". "+next+". Sun "+Math.round(l.elevation)+" degrees.");
    }
    static final class Arc extends View {
      float xAt(long t,float w,float pad){return pad+(w-2*pad)*(t-start)/(float)Math.max(1,end-start);}
      void label(Canvas c,String s,float x,float y,float w,float pad){float hw=text.measureText(s)/2f;text.setTextAlign(Paint.Align.CENTER);c.drawText(s,Math.max(pad+hw,Math.min(w-pad-hw,x)),y,text);}
      final Paint line=new Paint(Paint.ANTI_ALIAS_FLAG),fill=new Paint(Paint.ANTI_ALIAS_FLAG),text=new Paint(Paint.ANTI_ALIAS_FLAG);
      SunLight.Day day;SunLight.Light light;long now;final float[] elev=new float[145];long start,end;
      Arc(Context c){super(c);line.setStyle(Paint.Style.STROKE);line.setStrokeCap(Paint.Cap.ROUND);text.setTypeface(Glint.inter(c));text.setTextSize(Glint.dp(c,10.5f));text.setFontFeatureSettings("'tnum'");}
      void set(SunLight.Day d,SunLight.Light l,long t){
        day=d;light=l;now=t;
        start=d.sunrise-2*3600_000L;end=d.sunset+2*3600_000L;
        for(int i=0;i<elev.length;i++){long ti=start+(end-start)*i/(elev.length-1);elev[i]=(float)SunLight.elevation(ti,d.place.lat,d.place.lon);}
        invalidate();
      }
      @Override protected void onDraw(Canvas c){
        if(day==null)return;
        float w=getWidth(),hgt=getHeight(),pad=Glint.dp(getContext(),4);
        float max=-90;for(float e:elev)max=Math.max(max,e);
        float labels=Glint.dp(getContext(),16),area=hgt-labels;
        float horizon=area*0.72f,top=Glint.dp(getContext(),8),scale=(horizon-top)/Math.max(10,max),below=(area-horizon-Glint.dp(getContext(),4))/12f;
        // Bands: blue hour and golden hour as soft horizontal washes.
        // The glow fades in and out at both ends instead of stopping in a hard edge.
        float[] ends={0,0.12f,0.88f,1};
        Shader vert=new LinearGradient(0,horizon-6*scale,0,horizon+6*below,new int[]{0x00FFB35C,0x40FFB35C,0x332F5BD3,0x002F5BD3},new float[]{0,0.45f,0.7f,1},Shader.TileMode.CLAMP);
        Shader mask=new LinearGradient(pad,0,w-pad,0,new int[]{0x00000000,0xFF000000,0xFF000000,0x00000000},ends,Shader.TileMode.CLAMP);
        fill.setShader(new ComposeShader(vert,mask,PorterDuff.Mode.DST_IN));
        c.drawRect(pad,horizon-6*scale,w-pad,horizon+6*below,fill);fill.setShader(null);
        line.setStrokeWidth(Glint.dp(getContext(),1));line.setShader(new LinearGradient(pad,0,w-pad,0,new int[]{0x00FFFFFF,0x33FFFFFF,0x33FFFFFF,0x00FFFFFF},ends,Shader.TileMode.CLAMP));c.drawLine(pad,horizon,w-pad,horizon,line);line.setShader(null);
        Path p=new Path();
        for(int i=0;i<elev.length;i++){float x=pad+(w-2*pad)*i/(elev.length-1);float e=Math.max(-12,elev[i]);float y=e>=0?horizon-e*scale:horizon-e*below;if(i==0)p.moveTo(x,y);else p.lineTo(x,y);}
        line.setStrokeWidth(Glint.dp(getContext(),2.5f));
        line.setShader(new LinearGradient(0,top,0,hgt,new int[]{0xFFFFF4D6,0xFFFFB35C,0xFF7AA7FF},new float[]{0,0.62f,0.9f},Shader.TileMode.CLAMP));
        c.drawPath(p,line);line.setShader(null);
        // Now.
        if(now>=start&&now<=end){
          float x=pad+(w-2*pad)*(now-start)/(float)(end-start);float e=Math.max(-12,light.elevation);float y=Math.min(area-Glint.dp(getContext(),10),e>=0?horizon-e*scale:horizon-e*below);
          fill.setShader(new RadialGradient(x,y,Glint.dp(getContext(),12),new int[]{(light.accent&0x00FFFFFF)|0x99000000,0x00000000},null,Shader.TileMode.CLAMP));c.drawCircle(x,y,Glint.dp(getContext(),12),fill);fill.setShader(null);
          fill.setColor(0xFFFFFFFF);c.drawCircle(x,y,Glint.dp(getContext(),4.5f),fill);
        }
        // Sunrise and sunset sit under the points where the path crosses the horizon.
        float base=hgt-Glint.dp(getContext(),2);
        text.setColor(Glint.INK3);label(c,"↑ "+Today.clockShort(day.sunrise),xAt(day.sunrise,w,pad),base,w,pad);
        label(c,"↓ "+Today.clockShort(day.sunset),xAt(day.sunset,w,pad),base,w,pad);
        text.setColor(0x99FFC27A);label(c,"Golden "+Today.clockShort(day.goldenEveningStart),w/2f,base,w,pad);
      }
    }
  }

  // ------------------------------------------------------------------------------------------
  /** Now Playing: album art glows behind the card; controls answer immediately. */
  static final class MusicPage extends FrameLayout {
    final HomeActivity h;final MusicGlass backdrop;final ImageView art;final TextView title,artist,app;final ImageView play,prev,next;final View progress,track,turnOn;final LinearLayout content;LiveHub.Media media;FrameLayout bar;int access=LiveHub.LIVE;Bitmap placeholder;
    final Runnable tick=new Runnable(){public void run(){updateProgress();if(media!=null&&media.playing&&isShown())postDelayed(this,1000);}};
    MusicPage(HomeActivity h){
      super(h);this.h=h;LiquidGlass.apply(this,26,LiquidGlass.Style.REGULAR,Glint.CARD_TINT);setClipToOutline(true);
      backdrop=new MusicGlass(h,false);
      addView(backdrop,new LayoutParams(-1,-1));
      content=Today.column(h);content.setPadding(Glint.dp(h,16),Glint.dp(h,10),Glint.dp(h,16),Glint.dp(h,2));
      LinearLayout top=Today.row(h);
      art=new ImageView(h);art.setScaleType(ImageView.ScaleType.CENTER_CROP);art.setClipToOutline(true);
      art.setOutlineProvider(new ViewOutlineProvider(){public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),Glint.dp(h,12));}});art.setElevation(Glint.dp(h,4));
      top.addView(art,new LinearLayout.LayoutParams(Glint.dp(h,56),Glint.dp(h,56)));
      LinearLayout words=Today.column(h);words.setPadding(Glint.dp(h,14),0,0,0);
      app=Glint.caps(h,"",Glint.INK2);app.setSingleLine();app.setEllipsize(TextUtils.TruncateAt.END);words.addView(app);
      title=Glint.text(h,"",17,650,Glint.INK);title.setMaxLines(1);title.setEllipsize(TextUtils.TruncateAt.END);title.setPadding(0,Glint.dp(h,3),0,0);words.addView(title);
      artist=Glint.text(h,"",13.5f,450,Glint.INK2);artist.setSingleLine();artist.setEllipsize(TextUtils.TruncateAt.END);words.addView(artist);
      top.addView(words,new LinearLayout.LayoutParams(0,-2,1));
      top.addView(backdrop.button,new LinearLayout.LayoutParams(Glint.dp(h,44),Glint.dp(h,44)));
      content.addView(top);
      content.addView(new View(h),new LinearLayout.LayoutParams(1,0,1));
      bar=new FrameLayout(h);backdrop.header=top;backdrop.footer=bar;
      track=new View(h);GradientDrawable tb=new GradientDrawable();tb.setColor(0x33FFFFFF);tb.setCornerRadius(Glint.dp(h,2));track.setBackground(tb);bar.addView(track,new FrameLayout.LayoutParams(-1,Glint.dp(h,2.5f),Gravity.CENTER_VERTICAL));
      progress=new View(h);GradientDrawable pb=new GradientDrawable();pb.setColor(0xE6FFFFFF);pb.setCornerRadius(Glint.dp(h,2));progress.setBackground(pb);progress.setPivotX(0);bar.addView(progress,new FrameLayout.LayoutParams(-1,Glint.dp(h,2.5f),Gravity.CENTER_VERTICAL));
      LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-1,Glint.dp(h,8));content.addView(bar,bp);
      LinearLayout controls=Today.row(h);controls.setGravity(Gravity.CENTER);
      prev=button("prev","Previous",()->h.hub.previous());play=button("play","Play",()->{if(media!=null&&media.playing)h.hub.pause();else h.hub.play();});next=button("next","Next",()->h.hub.next());
      controls.addView(prev,new LinearLayout.LayoutParams(Glint.dp(h,64),Glint.dp(h,48)));controls.addView(play,new LinearLayout.LayoutParams(Glint.dp(h,76),Glint.dp(h,48)));controls.addView(next,new LinearLayout.LayoutParams(Glint.dp(h,64),Glint.dp(h,48)));
      // Access off: one honest action where the transport controls would be. Opening Settings is a launch, so it's silent.
      turnOn=Today.pill(h,"Turn on",null,()->MediaAccess.guide(h));turnOn.setContentDescription("Turn on Now Playing");turnOn.setVisibility(GONE);controls.addView(turnOn,new LinearLayout.LayoutParams(-2,Glint.dp(h,44)));
      content.addView(controls,new LinearLayout.LayoutParams(-1,Glint.dp(h,48)));
      addView(content,new LayoutParams(-1,-1));
      setOnClickListener(v->{
        if(media!=null)h.launch(media.pkg,art);   // Home's own launch, so the player grows out of the art
        else if(MediaAccess.off(access))MediaAccess.guide(h);
        else if(!h.hub.lastPkg.isEmpty())h.launch(h.hub.lastPkg,art);
        else{   // nothing has played yet: open the music app Android has as the default
          try{h.startActivity(android.content.Intent.makeMainSelectorActivity(android.content.Intent.ACTION_MAIN,android.content.Intent.CATEGORY_APP_MUSIC).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));}catch(RuntimeException none){}
        }
      });
    }
    @Override protected void onMeasure(int ws,int hs){
      int height=MeasureSpec.getSize(hs);
      boolean shortCard=height<Glint.dp(h,144);
      int side=Glint.dp(h,shortCard?12:16);
      if(content.getPaddingLeft()!=side)content.setPadding(side,Glint.dp(h,shortCard?6:10),side,Glint.dp(h,2));
      int size=Glint.dp(h,shortCard?42:height>=Glint.dp(h,214)?72:56);
      art.getLayoutParams().width=art.getLayoutParams().height=size;
      app.setVisibility(shortCard?GONE:VISIBLE);
      super.onMeasure(ws,hs);
    }
    ImageView button(String glyph,String label,Runnable r){ImageView b=new ImageView(h);b.setImageDrawable(Glyphs.make(h,glyph,Glint.INK));b.setPadding(Glint.dp(h,11),Glint.dp(h,11),Glint.dp(h,11),Glint.dp(h,11));b.setContentDescription(label);b.setOnClickListener(v->{Haptics.confirm(v);r.run();});StudioMotion.press(b,0.84f);return b;}
    void update(LiveHub.Media m){
      media=m;removeCallbacks(tick);backdrop.bind(m);
      backdrop.button.setVisibility(m==null?GONE:VISIBLE);
      ((GradientDrawable)progress.getBackground()).setColor(backdrop.elapsed);
      if(m==null){
        // Say what's true: access off (and how to fix it), still connecting, or on with nothing playing.
        access=LiveHub.access(h);boolean off=MediaAccess.off(access);
        Today.tick(title,MediaAccess.headline(access));Today.tick(artist,MediaAccess.detail(access));app.setText("NOW PLAYING");bar.setVisibility(GONE);
        if(!off&&!h.hub.lastPkg.isEmpty())art.setImageBitmap(h.icon(h.hub.lastPkg,Glint.dp(h,72)));
        else{if(placeholder==null)placeholder=MediaAccess.placeholder(h,Glint.dp(h,72),Glint.INK2);art.setImageBitmap(placeholder);}
        play.setImageDrawable(Glyphs.make(h,"play",Glint.INK));play.setContentDescription("Play");progress.setScaleX(0);
        prev.setVisibility(off?GONE:INVISIBLE);next.setVisibility(off?GONE:INVISIBLE);play.setVisibility(off?GONE:VISIBLE);turnOn.setVisibility(off?VISIBLE:GONE);
      }else{
        access=LiveHub.LIVE;
        Today.tick(title,m.title);Today.tick(artist,m.artist);app.setText(m.app.toUpperCase(Locale.US));bar.setVisibility(m.duration>0?VISIBLE:INVISIBLE);
        if(m.art!=null){art.setImageBitmap(m.art);}else{art.setImageBitmap(h.icon(m.pkg,Glint.dp(h,72)));}
        play.setImageDrawable(Glyphs.make(h,m.playing?"pause":"play",Glint.INK));play.setContentDescription(m.playing?"Pause":"Play");
        // Only what the player supports; invisible (not gone) keeps Play centred where your thumb expects it.
        turnOn.setVisibility(GONE);play.setVisibility(VISIBLE);prev.setVisibility(m.canSkipPrevious()?VISIBLE:INVISIBLE);next.setVisibility(m.canSkipNext()?VISIBLE:INVISIBLE);
        updateProgress();if(m.playing&&isShown())postDelayed(tick,1000);
      }
      setContentDescription(m==null?"Now Playing. "+MediaAccess.headline(access)+". "+MediaAccess.detail(access):"Now Playing. "+m.title+(m.artist.isEmpty()?"":" by "+m.artist)+(m.playing?", playing":", paused"));
    }
    @Override public void onVisibilityAggregated(boolean shown){
      super.onVisibilityAggregated(shown);if(tick==null)return;
      removeCallbacks(tick);if(shown&&media!=null)post(tick);
    }
    @Override protected void onDetachedFromWindow(){removeCallbacks(tick);super.onDetachedFromWindow();}
    void updateProgress(){
      if(media==null||media.duration<=0){progress.setScaleX(0);return;}
      progress.setScaleX(Math.max(0,Math.min(1,media.positionNow()/(float)media.duration)));
    }
  }

  // ------------------------------------------------------------------------------------------
  /** Focus: Do Not Disturb without opening Settings (uses Glint's notification access). */
  static final class FocusPage extends FrameLayout {
    final HomeActivity h;final TextView state,meaning;final LinearLayout options;
    FocusPage(HomeActivity h){
      super(h);this.h=h;LiquidGlass.apply(this,26,LiquidGlass.Style.REGULAR,Glint.CARD_TINT);setClipToOutline(true);
      LinearLayout content=Today.column(h);content.setPadding(Glint.dp(h,18),Glint.dp(h,16),Glint.dp(h,18),Glint.dp(h,14));
      LinearLayout head=Today.row(h);
      head.addView(Today.headGlyph(h,new Moon()),new LinearLayout.LayoutParams(Glint.dp(h,24),Glint.dp(h,24)));
      TextView n=Glint.text(h,"Focus",15,640,Glint.INK);n.setPadding(Glint.dp(h,9),0,0,0);head.addView(n,new LinearLayout.LayoutParams(0,-2,1));
      content.addView(head);
      state=Glint.text(h,"",19,650,Glint.INK);state.setPadding(0,Glint.dp(h,12),0,Glint.dp(h,2));content.addView(state);
      meaning=Glint.text(h,"",13,430,Glint.INK2);meaning.setMaxLines(2);content.addView(meaning);
      options=Today.row(h);content.addView(options,new LinearLayout.LayoutParams(-1,0,1));options.setGravity(Gravity.BOTTOM);
      addView(content,new LayoutParams(-1,-1));
    }
    void update(LiveHub hub){
      int f=hub.filter();
      String s=f==NotificationManager.INTERRUPTION_FILTER_PRIORITY?"Do Not Disturb":f==NotificationManager.INTERRUPTION_FILTER_ALARMS?"Alarms only":f==NotificationManager.INTERRUPTION_FILTER_NONE?"Total silence":f==NotificationManager.INTERRUPTION_FILTER_ALL?"Focus is off":"Unavailable";
      Today.tick(state,s);
      Today.tick(meaning,f==NotificationManager.INTERRUPTION_FILTER_PRIORITY?"Only priority people and apps can reach you.":f==NotificationManager.INTERRUPTION_FILTER_ALARMS?"Only alarms will sound.":f==NotificationManager.INTERRUPTION_FILTER_NONE?"Nothing will sound.":f==NotificationManager.INTERRUPTION_FILTER_ALL?"Calls and notifications reach you normally.":"Turn on notification access to control Focus.");
      options.removeAllViews();
      if(hub.service==null){TextView t=Glint.text(h,"Needs notification access",13,450,Glint.INK3);options.addView(t);return;}
      addOption("Do Not Disturb",NotificationManager.INTERRUPTION_FILTER_PRIORITY,f,hub);
      addOption("Alarms only",NotificationManager.INTERRUPTION_FILTER_ALARMS,f,hub);
      addOption("Off",NotificationManager.INTERRUPTION_FILTER_ALL,f,hub);
      setContentDescription("Focus. "+s);
    }
    void addOption(String label,int filter,int current,LiveHub hub){
      boolean on=filter==current;
      TextView t=Glint.text(h,label,13.5f,on?680:560,on?0xFF0A0A0C:Glint.INK);t.setGravity(Gravity.CENTER);t.setPadding(Glint.dp(h,12),0,Glint.dp(h,12),0);t.setMinHeight(Glint.dp(h,38));
      if(on){GradientDrawable g=new GradientDrawable();g.setColor(0xF2B9A4FF);g.setCornerRadius(Glint.dp(h,19));t.setBackground(g);}else t.setBackground(Glint.glass(h,19,0x24FFFFFF));
      t.setContentDescription(label+(on?", selected":""));
      t.setOnClickListener(v->{hub.filter(filter);Haptics.confirm(v);postDelayed(()->update(hub),250);});StudioMotion.press(t,0.94f);
      LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,Glint.dp(h,38));lp.rightMargin=Glint.dp(h,8);options.addView(t,lp);
    }
    static final class Moon extends Drawable{
      final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);{p.setColor(0xFFB9A4FF);}
      @Override public void draw(Canvas c){Rect b=getBounds();float r=b.width()*0.42f;Path m=new Path();m.addCircle(b.exactCenterX(),b.exactCenterY(),r,Path.Direction.CW);Path cut=new Path();cut.addCircle(b.exactCenterX()+r*0.55f,b.exactCenterY()-r*0.35f,r*0.85f,Path.Direction.CW);m.op(cut,Path.Op.DIFFERENCE);c.drawPath(m,p);}
      @Override public void setAlpha(int a){p.setAlpha(a);}@Override public void setColorFilter(ColorFilter f){p.setColorFilter(f);}@Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }
  }

  // ------------------------------------------------------------------------------------------
  /** Memories: a photo you took on this day in an earlier year (or a recent favourite), full bleed. */
  static final class MemoriesPage extends FrameLayout {
    final HomeActivity h;final ImageView photo;final TextView label,sub;final LinearLayout empty;android.net.Uri current;String loadedDay="";
    MemoriesPage(HomeActivity h){
      super(h);this.h=h;LiquidGlass.apply(this,26,LiquidGlass.Style.REGULAR,Glint.CARD_TINT);setClipToOutline(true);
      photo=new ImageView(h);photo.setScaleType(ImageView.ScaleType.CENTER_CROP);addView(photo,new LayoutParams(-1,-1));
      View scrim=new View(h);scrim.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0x00000000,0x00000000,0xB3000000}));addView(scrim,new LayoutParams(-1,-1));
      LinearLayout words=Today.column(h);words.setPadding(Glint.dp(h,18),0,Glint.dp(h,18),Glint.dp(h,14));
      label=Glint.caps(h,"",Glint.INK2);words.addView(label);
      sub=Glint.text(h,"",17,650,Glint.INK);sub.setPadding(0,Glint.dp(h,2),0,0);words.addView(sub);
      addView(words,new LayoutParams(-1,-2,Gravity.BOTTOM));
      empty=Today.column(h);empty.setPadding(Glint.dp(h,18),Glint.dp(h,16),Glint.dp(h,18),Glint.dp(h,14));
      empty.addView(Glint.text(h,"Memories",15,640,Glint.INK));
      TextView t=Glint.text(h,"A photo from this day in past years, right here. Glint reads your camera roll on this phone only.",13.5f,430,Glint.INK2);t.setPadding(0,Glint.dp(h,6),0,Glint.dp(h,10));empty.addView(t);
      LinearLayout r=Today.row(h);r.addView(Today.primary(h,"Allow Photos",false,()->h.requestPermissions(new String[]{android.Manifest.permission.READ_MEDIA_IMAGES},8)));empty.addView(r);
      addView(empty,new LayoutParams(-1,-1));
      setOnClickListener(v->{if(current!=null)try{h.start(new android.content.Intent(android.content.Intent.ACTION_VIEW,current).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION),photo);}catch(Exception ignored){}});
      setContentDescription("Memories");
    }
    boolean permitted(){return h.checkSelfPermission(android.Manifest.permission.READ_MEDIA_IMAGES)==android.content.pm.PackageManager.PERMISSION_GRANTED;}
    void update(){
      boolean ok=permitted();empty.setVisibility(ok?GONE:VISIBLE);
      String day=new java.text.SimpleDateFormat("yyyyMMdd",Locale.US).format(new Date());
      if(!ok||day.equals(loadedDay))return;
      loadedDay=day;
      h.bg(()->{
        Object[] pick=pick();
        if(pick==null){h.handler.post(()->{label.setText("MEMORIES");sub.setText("No photos yet today");});return;}
        android.net.Uri uri=(android.net.Uri)pick[0];Bitmap b=null;
        try{b=h.getContentResolver().loadThumbnail(uri,new android.util.Size(1280,720),null);}catch(Exception ignored){}
        Bitmap bm=b;String lab=(String)pick[1],title=(String)pick[2];
        h.handler.post(()->{current=uri;if(bm!=null)photo.setImageBitmap(bm);label.setText(lab);sub.setText(title);setContentDescription("Memories. "+lab+". "+title);});
      });
    }
    /** On this day in earlier years first; otherwise the newest favourite; otherwise the newest camera photo. */
    Object[] pick(){
      android.content.ContentResolver cr=h.getContentResolver();
      String[] cols={android.provider.MediaStore.Images.Media._ID,android.provider.MediaStore.Images.Media.DATE_TAKEN};
      android.net.Uri base=android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
      Calendar now=Calendar.getInstance();
      for(int back=1;back<=12;back++){
        Calendar a=Calendar.getInstance();a.set(now.get(Calendar.YEAR)-back,now.get(Calendar.MONTH),now.get(Calendar.DAY_OF_MONTH),0,0,0);a.set(Calendar.MILLISECOND,0);
        long from=a.getTimeInMillis(),to=from+86400000L;
        try(android.database.Cursor c=cr.query(base,cols,android.provider.MediaStore.Images.Media.DATE_TAKEN+">=? AND "+android.provider.MediaStore.Images.Media.DATE_TAKEN+"<?",new String[]{""+from,""+to},android.provider.MediaStore.Images.Media.DATE_TAKEN+" DESC")){
          if(c!=null&&c.getCount()>0){c.moveToPosition((int)(now.get(Calendar.DAY_OF_YEAR)%c.getCount()));
            return new Object[]{android.content.ContentUris.withAppendedId(base,c.getLong(0)),"ON THIS DAY",back==1?"One year ago":back+" years ago"};}
        }catch(Exception ignored){}
      }
      try(android.database.Cursor c=cr.query(base,cols,android.provider.MediaStore.MediaColumns.IS_FAVORITE+"=1",null,android.provider.MediaStore.Images.Media.DATE_TAKEN+" DESC")){
        if(c!=null&&c.moveToFirst())return new Object[]{android.content.ContentUris.withAppendedId(base,c.getLong(0)),"FAVORITE",new java.text.SimpleDateFormat("MMMM d, yyyy",Locale.US).format(new Date(c.getLong(1)))};
      }catch(Exception ignored){}
      try(android.database.Cursor c=cr.query(base,cols,null,null,android.provider.MediaStore.Images.Media.DATE_TAKEN+" DESC")){
        if(c!=null&&c.moveToFirst())return new Object[]{android.content.ContentUris.withAppendedId(base,c.getLong(0)),"RECENT",new java.text.SimpleDateFormat("MMMM d",Locale.US).format(new Date(c.getLong(1)))};
      }catch(Exception ignored){}
      return null;
    }
  }
}
