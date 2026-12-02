package dev.glint.launcher;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.text.*;
import android.view.*;

/**
 * Glint Edge's system-wide island: a black capsule that wraps the punch-hole camera, like iPhone's Dynamic Island.
 *
 * One custom view draws everything in screen coordinates, so the window around it can grow for an expanded state and
 * shrink back to the pill without the capsule moving. Width and height ride their own springs (width leads, height
 * follows, as on iPhone); content cross-fades with a short blur while the shape settles. Nothing redraws while idle:
 * the only loops are the music bars while playing and a 1 Hz tick for timers and calls.
 */
final class EdgeIsland extends View {
  static final int IDLE=0,ACTIVITY=1,MEDIA=2,CHARGING=3,NOTE=4,CALL=5;
  static final int GREEN=Glint.LIVE,RED=Glint.ALERT,ORANGE=0xFFFF9F0A;
  static final int DECLINE=1,ANSWER=2,HANG_UP=4;

  interface Host{
    /** The window must cover {@code screen}. {@code expanded} asks for outside-touch reporting. */
    void islandBounds(Rect screen,boolean expanded);
    void islandTap(Content c,String control);
    void islandLongPress(Content c);
    void islandSwipe(boolean down);
    void islandOutside();
  }

  /** What the island shows. The service builds a fresh one per evaluation; the key decides morph versus update. */
  static final class Content {
    int kind=IDLE;String key="idle",sub="";
    String title="",text="",app="",meta="";
    Bitmap icon,avatar,art;Drawable glyph;
    int accent=0xFFFFFFFF;
    boolean playing,incoming,expanded,chrono,countDown,ghost,locked;
    int buttons;                     // calls: DECLINE | ANSWER | HANG_UP, only for intents that exist
    long base;                       // chronometer reference (System.currentTimeMillis clock)
    int level=-1,progress=-1,max;
    long position=-1,duration,positionAt;float speed=1;   // media; positionAt is elapsedRealtime
    Object payload;
    // Layout, filled by prepare().
    float tw,th,earL,earR,pad,gap,shift;boolean brief,tight,single,singleRight;
    String titleLine="",textLine="",appLine="";StaticLayout bodyLayout;float titleTop,bodyTop;int chronoLen=-1;

    boolean sameAs(Content o){return o!=null&&o.kind==kind&&o.key.equals(key)&&o.expanded==expanded&&o.ghost==ghost&&o.incoming==incoming;}
    boolean isExpanded(){return kind==NOTE||expanded;}
    String describe(){
      switch(kind){
        case NOTE:return app+". "+title+(text.isEmpty()?"":". "+text)+". Double-tap to open.";
        case MEDIA:return (playing?"Playing ":"Paused: ")+title+(text.isEmpty()?"":", "+text)+". Double-tap to "+(playing?"pause":"play")+"; long-press for controls.";
        case CALL:return (incoming?"Incoming call from ":"Call with ")+title+".";
        case CHARGING:return "Charging, "+level+" percent.";
        case ACTIVITY:return app+": "+title+(text.isEmpty()?"":", "+text)+".";
        default:return "Island. Double-tap to scroll to the top. Swipe down for notifications.";
      }
    }
  }

  final float dp;final Host host;
  // Geometry, screen px.
  float holeCx,holeCy,holeD,baseCy;int screenW,screenH;
  float idleW,idleH,compactH,expandedW,radiusMax,ghostD,room,roomL,roomR;
  boolean idlePill;
  // Animated state.
  float w,h,m=1,press=1,vis=1,shift;
  final Spring ws,hs,ms,ps,vs,xs;ValueAnimator crossfade;
  Content cur=new Content(),old;
  boolean shown=true;
  final Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG),rim=new Paint(Paint.ANTI_ALIAS_FLAG),bar=new Paint(Paint.ANTI_ALIAS_FLAG),img=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG),shape=new Paint(Paint.ANTI_ALIAS_FLAG),line=new Paint(Paint.ANTI_ALIAS_FLAG);
  final TextPaint ear,earNum,header,title,body,small,big;
  final Path clip=new Path(),scratch=new Path();final RectF pill=new RectF(),box=new RectF(),tmp=new RectF();final int[] loc=new int[2];
  final RectF hitA=new RectF(),hitB=new RectF(),hitC=new RectF();String hitAName,hitBName,hitCName;
  RenderNode nodeOld,nodeCur;
  final Runnable tick=this::invalidate;

  static final float[] GROW_W={0.42f,0.8f},GROW_H={0.5f,0.7f},SHRINK_W={0.36f,0.9f},SHRINK_H={0.4f,0.86f},FADE={0.34f,1f};

  EdgeIsland(Context c,Host host){
    super(c);this.host=host;dp=c.getResources().getDisplayMetrics().density;BATTERY_W=24*dp;
    fill.setColor(0xFF000000);
    rim.setStyle(Paint.Style.STROKE);rim.setStrokeWidth(Math.max(1f,dp*0.6f));
    line.setStyle(Paint.Style.STROKE);line.setStrokeCap(Paint.Cap.ROUND);line.setStrokeJoin(Paint.Join.ROUND);
    Typeface tf=Glint.inter(c);
    float fs=Math.max(1f,Math.min(1.15f,c.getResources().getConfiguration().fontScale));
    ear=text(tf,13f,620,Glint.INK,false);earNum=text(tf,13.5f,600,Glint.INK,true);
    header=text(tf,12f*fs,560,Glint.INK3,false);title=text(tf,15f*fs,640,Glint.INK,false);body=text(tf,13.5f*fs,430,Glint.INK2,false);
    small=text(tf,11f,560,Glint.INK3,true);big=text(tf,24f,500,Glint.INK,true);
    ws=new Spring(this,0,v->{w=v;invalidate();},0.35f).tune(GROW_W);
    hs=new Spring(this,0,v->{h=v;invalidate();},0.35f).tune(GROW_H);
    ms=new Spring(this,1,v->{m=v;invalidate();},0.002f).tune(FADE);
    ps=new Spring(this,1,v->{press=v;invalidate();},0.0008f);
    vs=new Spring(this,1,v->{vis=v;invalidate();},0.002f).tune(Spring.SNAPPY);
    xs=new Spring(this,0,v->{shift=v;invalidate();},0.35f).tune(GROW_W);
    setWillNotDraw(false);setClickable(true);setLongClickable(true);setFocusable(false);
    setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
  }

  TextPaint text(Typeface tf,float size,int weight,int color,boolean tnum){
    TextPaint p=new TextPaint(Paint.ANTI_ALIAS_FLAG|Paint.SUBPIXEL_TEXT_FLAG);
    p.setTypeface(tf);p.setTextSize(size*dp);p.setColor(color);
    try{p.setFontVariationSettings(Glint.axes(size,weight));}catch(Throwable ignored){}
    p.setFontFeatureSettings(tnum?"'tnum', 'kern'":"'kern'");
    p.setLetterSpacing(size>=20?-0.02f:size>=15?-0.012f:-0.003f);
    return p;
  }

  // ---------------- Geometry ----------------

  /**
   * @param hole the punch-hole's bounding rect (screen px); Samsung reports a strip from the top edge to the bottom of
   *             the status band, so the lens is taken to sit at its centre unless calibrated.
   * @param band status-bar height in px; the compact pill stays inside it.
   */
  void geometry(int sw,int sh,Rect hole,int band,float calibrateY){
    screenW=sw;screenH=sh;
    if(band<=0)band=Math.round(34*dp);
    if(hole!=null&&!hole.isEmpty()){holeCx=hole.exactCenterX();holeD=Math.min(hole.width(),hole.height());baseCy=hole.exactCenterY();}
    else{holeCx=sw/2f;holeD=0;baseCy=band/2f;}
    compactH=Math.min(Math.max(holeD+11*dp,26*dp),band-2*dp);
    holeCy=Math.max(compactH/2f+1,Math.min(band-compactH/2f-1,baseCy+calibrateY));
    idleH=Math.min(Math.max(holeD+5*dp,20*dp),compactH-2*dp);idleW=idleH+14*dp;
    ghostD=Math.max(3*dp,holeD*0.7f);
    expandedW=Math.min(sw-24*dp,420*dp);
    radiusMax=32*dp;   // tight enough that the status-bar clock and the privacy dot stay clear of the corners
    if(room<=0){roomL=roomR=room=80*dp;}   // One UI leaves ~100 dp beside the lens with a few icons; measured room replaces this
    relayout();
  }

  /**
   * How far the compact pill may reach either side of the lens centre without covering a status-bar item (clock,
   * notification icons, the ongoing chip, system icons), in px. One UI fills icons up to the cutout, so the two sides
   * often differ; the pill goes lopsided before it ever covers an icon, and stays hidden if even that won't fit.
   */
  void room(float left,float right){
    float l=Math.max(holeD/2f,left),r=Math.max(holeD/2f,right);
    if(Math.abs(l-roomL)<0.5f&&Math.abs(r-roomR)<0.5f)return;
    roomL=l;roomR=r;room=Math.min(l,r);
    if(!cur.isExpanded()){prepare(cur);retarget(false);}
  }

  void relayout(){
    prepare(cur);if(old!=null)prepare(old);
    ws.snap(cur.tw);hs.snap(cur.th);xs.snap(cur.shift);ms.snap(1);old=null;
    bounds(cur.tw,cur.th,cur.shift,cur.tw,cur.th,cur.shift);
  }

  /** The capsule for a given size: compact shapes centre on the lens (shifted when lopsided); taller ones keep the compact top and grow down. */
  void shapeFor(RectF out,float ww,float hh,float sh){
    float top=hh<=compactH?holeCy-hh/2f:holeCy-compactH/2f;
    float cx=holeCx+sh;
    if(ww>=screenW*0.6f)cx=Math.min(Math.max(cx,ww/2f+2*dp),screenW-ww/2f-2*dp);
    out.set(cx-ww/2f,top,cx+ww/2f,top+hh);
  }
  void shapeFor(RectF out,float ww,float hh){shapeFor(out,ww,hh,shift);}

  void bounds(float aw,float ah,float as,float bw,float bh,float bs){
    if(screenW<=0)return;
    shapeFor(tmp,aw,ah,as);RectF u=new RectF(tmp);shapeFor(tmp,bw,bh,bs);u.union(tmp);
    // Keep the idle tap target even when the idle island draws nothing.
    if(cur.kind==IDLE){shapeFor(tmp,idleWidth(),idleH,0);u.union(tmp);}
    u.inset(-2*dp,-2*dp);
    Rect r=new Rect((int)Math.floor(u.left),(int)Math.floor(Math.max(0,u.top)),(int)Math.ceil(u.right),(int)Math.ceil(u.bottom));
    r.left=Math.max(0,r.left);r.right=Math.min(screenW,r.right);
    try{host.islandBounds(r,cur.isExpanded());}catch(Throwable ignored){}
  }

  // ---------------- Content ----------------

  /** Show new content: same key updates in place; a different key morphs. */
  void show(Content n){
    if(n==null)n=new Content();
    if(n.kind==IDLE)n.ghost=!idlePill;
    prepare(n);
    if(n.tight){Content g=new Content();g.ghost=!idlePill;g.payload=null;prepare(g);n=g;}
    setContentDescription(n.describe());
    if(n.sameAs(cur)){
      boolean resize=Math.abs(n.tw-cur.tw)>0.5f||Math.abs(n.th-cur.th)>0.5f;
      cur=n;if(resize)retarget(false);
      invalidate();return;
    }
    // Whichever content is more visible right now becomes the one fading out.
    Content leaving=(old!=null&&m<0.45f)?old:cur;
    old=leaving;cur=n;
    if(crossfade!=null){crossfade.cancel();crossfade=null;}
    if(StudioMotion.enabled(getContext())&&shown&&vis>0.5f){
      ms.snapQuiet(0);ms.tune(FADE).to(1,()->{old=null;invalidate();});
    }else if(shown&&vis>0.5f){
      // Reduced Motion: the shape snaps; content cross-fades.
      m=0;crossfade=ValueAnimator.ofFloat(0,1).setDuration(200);
      crossfade.addUpdateListener(a->{m=(float)a.getAnimatedValue();invalidate();});
      crossfade.addListener(new android.animation.AnimatorListenerAdapter(){@Override public void onAnimationEnd(android.animation.Animator a){m=1;old=null;invalidate();}});
      crossfade.start();
    }else{m=1;old=null;}
    retarget(true);
  }

  void retarget(boolean morph){
    float tw=cur.tw,th=cur.th;
    if(!shown){ws.snap(tw);hs.snap(th);xs.snap(cur.shift);bounds(tw,th,cur.shift,tw,th,cur.shift);return;}
    boolean grow=tw>w+0.5f||th>h+0.5f;
    // Window first: cover where the shape is and where it is going (plus room for the overshoot), then move.
    float ow=grow?tw+Math.max(0,tw-w)*0.12f:tw,oh=grow?th+Math.max(0,th-h)*0.14f:th;
    bounds(Math.max(w,ow),Math.max(h,oh),shift,Math.max(w,ow),Math.max(h,oh),cur.shift);
    ws.tune(grow?GROW_W:SHRINK_W);hs.tune(grow?GROW_H:SHRINK_H);xs.tune(grow?GROW_W:SHRINK_W);
    ws.to(tw,this::settled);hs.to(th,this::settled);xs.to(cur.shift,this::settled);
    loops();
  }

  void settled(){if(!ws.running&&!hs.running&&!xs.running)bounds(cur.tw,cur.th,cur.shift,cur.tw,cur.th,cur.shift);}

  /** Jump to the current target with no motion (after being hidden, or for previews). */
  void settleNow(){
    if(crossfade!=null){crossfade.cancel();crossfade=null;}
    ws.snap(cur.tw);hs.snap(cur.th);xs.snap(cur.shift);ms.snap(1);old=null;ps.snap(1);vs.snap(1);
    bounds(cur.tw,cur.th,cur.shift,cur.tw,cur.th,cur.shift);invalidate();
  }

  /** Hidden islands draw nothing and run no loops. Re-showing grows out of the camera. */
  void setShown(boolean on){
    if(on==shown)return;shown=on;
    if(on){
      float g=ghostD;ws.snap(g);hs.snap(g);xs.snap(0);old=null;ms.snap(1);
      vs.snapQuiet(0);
      if(StudioMotion.enabled(getContext()))vs.tune(Spring.SNAPPY).to(1);else vs.snap(1);
      retarget(true);
    }else{removeCallbacks(tick);vs.snapQuiet(0);ps.snap(1);}
    invalidate();
  }

  void prepare(Content k){
    k.tight=false;
    switch(k.kind){
      case IDLE:k.tw=k.ghost?ghostD:idleWidth();k.th=k.ghost?ghostD:idleH;break;
      case NOTE:prepareNote(k);break;
      case MEDIA:if(k.expanded)prepareMedia(k);else compact(k);break;
      case CALL:if(k.expanded)prepareCall(k);else compact(k);break;
      case ACTIVITY:if(k.expanded)prepareActivity(k);else compact(k);break;
      default:compact(k);
    }
  }

  /**
   * Ears: the leading and trailing content either side of the camera. Tries, in order: symmetric (the iPhone look),
   * lopsided (each ear hugs its own side), the brief forms of both, then a single ear on the roomier side.
   */
  void compact(Content k){
    float hole=holeD/2f;
    k.single=false;k.tight=false;k.shift=0;k.th=compactH;
    for(int form=0;form<2;form++){
      float[] e=ears(k,form==1);float gap=(form==0?8:6)*dp;
      float nl=hole+gap+e[0]+e[2],nr=hole+gap+e[1]+e[2],sym=Math.max(nl,nr);
      boolean fitsSym=sym<=Math.min(roomL,roomR),fitsLop=nl<=roomL&&nr<=roomR;
      if(fitsSym||fitsLop){
        k.brief=form==1;k.earL=e[0];k.earR=e[1];k.pad=e[2];k.gap=gap;
        if(fitsSym){k.tw=2*sym;k.shift=0;}else{k.tw=nl+nr;k.shift=(nr-nl)/2f;}
        return;
      }
    }
    float one=singleWidth(k),gap=6*dp,pad=10*dp;
    boolean right=roomR>=roomL;
    float far=hole+gap+one+pad,roomNear=right?roomL:roomR,roomFar=right?roomR:roomL;
    float near=Math.max(hole,Math.min(hole+4*dp,roomNear));
    if(far<=roomFar){
      k.single=true;k.singleRight=right;k.brief=true;k.earL=k.earR=one;k.pad=pad;k.gap=gap;
      float l=right?near:far,r=right?far:near;k.tw=l+r;k.shift=(r-l)/2f;return;
    }
    k.tight=true;k.tw=ghostD;
  }

  /** Width of the one-ear form: the single most telling thing for each kind. */
  float singleWidth(Content k){
    switch(k.kind){
      case MEDIA:return 15*dp;
      case CHARGING:return earNum.measureText(k.level+"%");
      case CALL:return k.incoming?22*dp:earNum.measureText(chronoText(k));
      case ACTIVITY:return k.sub.equals("progress")?18*dp:Math.min(earNum.measureText(activityRight(k)),72*dp);
      default:return 0;
    }
  }

  /** {leftWidth, rightWidth, outerPadding} in px. */
  float[] ears(Content k,boolean brief){
    float art=(brief?17:21)*dp,artPad=(compactH-art)/2f+1*dp;
    switch(k.kind){
      case MEDIA:return new float[]{art,(brief?14:17)*dp,artPad};
      case CHARGING:{
        String pct=k.level+"%";
        if(brief)return new float[]{earNum.measureText(pct),BATTERY_W,11*dp};
        return new float[]{ear.measureText("Charging"),earNum.measureText(pct)+5*dp+BATTERY_W,11*dp};
      }
      case CALL:{
        if(k.incoming){
          if(brief)return new float[]{15*dp,8*dp,10*dp};
          // The button stays concentric with the end cap; the name gets the same 11 dp inset as Charging.
          float cp=(compactH-22*dp)/2f+1*dp,extra=Math.max(0,11*dp-cp);
          return new float[]{Math.min(ear.measureText(k.title),92*dp)+extra,22*dp,cp};
        }
        String t=chronoText(k);
        if(brief)return new float[]{15*dp,earNum.measureText(t),10*dp};
        return new float[]{15*dp+5*dp+earNum.measureText(t),17*dp,11*dp};
      }
      case ACTIVITY:{
        String right=activityRight(k);
        float icon=(k.sub.equals("progress")?18:17)*dp;
        float rw=k.sub.equals("progress")?18*dp+(brief?0:5*dp+earNum.measureText(right)):Math.min(earNum.measureText(right),(brief?60:96)*dp);
        return new float[]{icon,rw,10*dp};
      }
      default:return new float[]{0,0,0};
    }
  }

  /** The idle pill (and the idle tap target) never reaches status-bar icons beside the camera. */
  float idleWidth(){return Math.min(idleW,Math.max(idleH,2*room));}

  float expandedLeft(){shapeFor(tmp,expandedW,compactH*3,0);return tmp.left;}

  void prepareNote(Content k){
    float padX=16*dp,icon=42*dp,tx=padX+icon+12*dp,textW=expandedW-tx-padX;
    String t=k.title.isEmpty()?k.app:k.title,b=k.title.isEmpty()&&!k.text.isEmpty()?k.text:k.text;
    k.titleLine=ellipsize(t,title,textW);
    float appW=(holeCx-holeD/2f-10*dp)-(expandedLeft()+tx);
    k.appLine=k.title.isEmpty()?"":ellipsize(k.app,header,Math.max(0,appW));
    k.titleTop=compactH/2f+holeD/2f+4*dp;
    float titleH=title.descent()-title.ascent();
    k.bodyTop=k.titleTop+titleH+1*dp;
    k.bodyLayout=b.isEmpty()?null:StaticLayout.Builder.obtain(b,0,b.length(),body,Math.max(1,(int)textW)).setMaxLines(3).setEllipsize(TextUtils.TruncateAt.END).setIncludePad(false).setLineSpacing(0,1.04f).build();
    float bottom=k.bodyLayout!=null?k.bodyTop+k.bodyLayout.getHeight():k.titleTop+titleH;
    k.tw=expandedW;k.th=Math.max(bottom+15*dp,72*dp);
  }

  void prepareMedia(Content k){
    float padX=18*dp,art=56*dp,tx=padX+art+14*dp,textW=expandedW-tx-padX;
    k.titleLine=ellipsize(k.title,title,textW);k.textLine=ellipsize(k.text,body,textW);
    k.appLine=ellipsize(k.app,header,Math.max(0,(holeCx-holeD/2f-10*dp)-(expandedLeft()+padX)));
    k.titleTop=compactH/2f+holeD/2f+6*dp;
    k.tw=expandedW;k.th=(k.duration>0?162:134)*dp;
  }

  void prepareCall(Content k){
    int n=Integer.bitCount(k.buttons);
    float padX=16*dp,icon=44*dp,tx=padX+icon+12*dp,buttons=n==0?0:(n*46+(n-1)*12)*dp,textW=expandedW-tx-buttons-padX-8*dp;
    k.titleLine=ellipsize(k.title,title,textW);
    k.textLine=ellipsize(k.incoming?(k.app.isEmpty()?"Incoming call":k.app):"",body,textW);
    k.titleTop=compactH/2f+holeD/2f+6*dp;
    k.tw=expandedW;k.th=92*dp;
  }

  void prepareActivity(Content k){
    float padX=16*dp,icon=38*dp,tx=padX+icon+12*dp,valueW=Math.max(big.measureText(activityRight(k)),0)+12*dp,textW=expandedW-tx-padX-valueW;
    k.titleLine=ellipsize(k.title.isEmpty()?k.app:k.title,title,textW);k.textLine=ellipsize(k.text,body,textW);
    k.appLine=ellipsize(k.app,header,Math.max(0,(holeCx-holeD/2f-10*dp)-(expandedLeft()+padX)));
    k.titleTop=compactH/2f+holeD/2f+6*dp;
    k.tw=expandedW;k.th=88*dp;
  }

  static String ellipsize(String s,TextPaint p,float w){if(s==null||s.isEmpty()||w<=0)return "";return TextUtils.ellipsize(s,p,w,TextUtils.TruncateAt.END).toString();}

  // ---------------- Drawing ----------------

  @Override protected void onDraw(Canvas c){
    try{getLocationOnScreen(loc);render(c,loc[0],loc[1]);}catch(Throwable ignored){}
  }

  /** Draw with the view's top-left at screen point (ox, oy). */
  void render(Canvas c,float ox,float oy){
    if(!shown||vis<=0.01f){removeCallbacks(tick);return;}
    shapeFor(pill,w,h);
    boolean resting=old==null&&cur.kind==IDLE&&cur.ghost&&!ws.running&&!hs.running;
    if(resting){loops();return;}                    // idle, no pill: nothing to draw
    c.save();c.translate(-ox,-oy);
    float s=press*(0.86f+0.14f*vis);
    c.scale(s,s,pill.centerX(),holeCy);
    float r=Math.min(h/2f,radiusMax);
    // A ghost pill (idle with nothing to show) melts into the lens as it arrives.
    float fillA=vis;
    if(cur.kind==IDLE&&cur.ghost&&old!=null)fillA*=1-smooth(0.55f,1f,m);
    else if(cur.kind==IDLE&&cur.ghost)fillA*=Math.min(1,(Math.max(w,h)-ghostD)/(6*dp));
    fill.setAlpha(Math.round(255*clamp(fillA)));
    // Expanded, the island drops from the top edge: square shoulders cover the status band so the clock and
    // battery never peek around its corners (Android won't let an overlay hide the status bar the way iOS does).
    float grown=clamp((h-compactH)/(28*dp))*vis;
    if(grown>0.01f){
      int keep=fill.getAlpha();fill.setAlpha(Math.round(keep*grown));
      c.drawRect(pill.left,Math.min(0,pill.top),pill.right,pill.top+r,fill);
      fill.setAlpha(keep);
    }
    c.drawRoundRect(pill,r,r,fill);
    clip.reset();clip.addRoundRect(pill,r,r,Path.Direction.CW);
    c.save();c.clipPath(clip);
    if(old!=null){float a=(1-smooth(0f,0.38f,m))*vis;if(a>0.01f)layer(c,old,a,ox,oy,false);}
    float a=(old==null?1:smooth(0.4f,0.9f,m))*vis;
    if(a>0.01f)layer(c,cur,a,ox,oy,true);
    c.restore();
    float e=clamp((h-compactH)/(28*dp))*vis;
    if(e>0.01f){
      rim.setColor(Color.argb(Math.round(36*e),255,255,255));
      tmp.set(pill);float i=rim.getStrokeWidth()/2f;tmp.inset(i,i);
      c.save();c.clipRect(pill.left-4*dp,pill.top+r,pill.right+4*dp,pill.bottom+4*dp);   // rim only below the shoulders
      c.drawRoundRect(tmp,r-i,r-i,rim);c.restore();
      // The sides carry on up the shoulders and fade toward the top edge, so the outline never reads as open-topped.
      int rc=rim.getColor();float top=Math.min(0,pill.top);
      rim.setColor(0xFFFFFFFF);rim.setShader(new LinearGradient(0,top,0,pill.top+r,rc&0x00FFFFFF,rc,Shader.TileMode.CLAMP));
      c.drawLine(tmp.left,top,tmp.left,pill.top+r,rim);c.drawLine(tmp.right,top,tmp.right,pill.top+r,rim);
      rim.setShader(null);rim.setColor(rc);
    }
    c.restore();
    loops();
  }

  void layer(Canvas c,Content k,float alpha,float ox,float oy,boolean primary){
    if(k.kind==IDLE)return;
    boolean exp=k.isExpanded();
    RectF b=new RectF();shapeFor(b,k.tw,k.th,k.shift);
    float blur=exp?(1-alpha)*10*dp:0;
    if(blur>0.6f&&c.isHardwareAccelerated()&&getWidth()>0){
      RenderNode n=primary?(nodeCur!=null?nodeCur:(nodeCur=new RenderNode("island"))):(nodeOld!=null?nodeOld:(nodeOld=new RenderNode("island-old")));
      n.setPosition(0,0,getWidth(),getHeight());
      RecordingCanvas rc=n.beginRecording();
      try{rc.translate(-ox,-oy);content(rc,k,b);}finally{n.endRecording();}
      n.setAlpha(alpha);n.setRenderEffect(RenderEffect.createBlurEffect(blur,blur,Shader.TileMode.DECAL));
      float sc=0.94f+0.06f*alpha;n.setPivotX(b.centerX()-ox);n.setPivotY(b.top-oy);n.setScaleX(sc);n.setScaleY(sc);
      c.save();c.translate(ox,oy);c.drawRenderNode(n);c.restore();
      return;
    }
    int save=alpha<0.995f?c.saveLayerAlpha(pill,Math.round(alpha*255)):c.save();
    if(exp&&alpha<0.995f){float sc=0.94f+0.06f*alpha;c.scale(sc,sc,b.centerX(),b.top);}
    content(c,k,b);
    c.restoreToCount(save);
  }

  void content(Canvas c,Content k,RectF b){
    switch(k.kind){
      case NOTE:drawNote(c,k,b);break;
      case MEDIA:if(k.expanded)drawMedia(c,k,b);else drawEars(c,k,b);break;
      case CALL:if(k.expanded)drawCall(c,k,b);else drawEars(c,k,b);break;
      case ACTIVITY:if(k.expanded)drawActivity(c,k,b);else drawEars(c,k,b);break;
      default:drawEars(c,k,b);
    }
  }

  void drawEars(Canvas c,Content k,RectF b){
    float cy=holeCy,hole=holeD/2f;
    if(k.single){drawSingle(c,k,b);return;}
    float lx=b.left+k.pad,rEnd=b.right-k.pad;
    float lMax=holeCx-hole-k.gap-lx;
    switch(k.kind){
      case MEDIA:{
        float s=k.earL;
        art(c,k.art!=null?k.art:k.icon,lx,cy-s/2f,s,s*0.26f,k.accent);
        bars(c,rEnd-k.earR,cy,k.earR,k.earR*0.86f,k.accent,k.playing);
        break;
      }
      case CHARGING:{
        int col=GREEN;String pct=k.level+"%";
        battery(c,rEnd-BATTERY_W,cy,k.level,col);
        earNum.setColor(col);
        if(k.brief)c.drawText(pct,lx,cy+earNum.getTextSize()*0.36f,earNum);
        else{
          ear.setColor(Glint.INK);c.drawText(ellipsize("Charging",ear,lMax),lx,cy+ear.getTextSize()*0.36f,ear);
          c.drawText(pct,rEnd-BATTERY_W-5*dp-earNum.measureText(pct),cy+earNum.getTextSize()*0.36f,earNum);
        }
        break;
      }
      case CALL:{
        if(k.incoming){
          double t=SystemClock.uptimeMillis()/1000.0;float pulse=0.75f+0.25f*(float)Math.sin(t*5.2);
          if(k.brief){glyph(c,"phone",lx,cy,15*dp,GREEN);shape.setColor(GREEN);shape.setAlpha(Math.round(255*pulse));c.drawCircle(rEnd-4*dp,cy,4*dp,shape);}
          else{
            float extra=Math.max(0,11*dp-k.pad);
            ear.setColor(Glint.INK);c.drawText(ellipsize(k.title,ear,Math.min(k.earL,lMax)-extra),lx+extra,cy+ear.getTextSize()*0.36f,ear);
            float d=22*dp;shape.setColor(GREEN);shape.setAlpha(Math.round(255*pulse));c.drawCircle(rEnd-d/2f,cy,d/2f,shape);
            glyph(c,"phone",rEnd-d/2f-6.5f*dp,cy,13*dp,0xFFFFFFFF);
          }
        }else{
          String t=chronoText(k);earNum.setColor(GREEN);
          glyph(c,"phone",lx,cy,15*dp,GREEN);
          if(k.brief)c.drawText(t,rEnd-earNum.measureText(t),cy+earNum.getTextSize()*0.36f,earNum);
          else{c.drawText(t,lx+20*dp,cy+earNum.getTextSize()*0.36f,earNum);bars(c,rEnd-k.earR,cy,k.earR,k.earR*0.86f,GREEN,true);}
        }
        break;
      }
      case ACTIVITY:{
        String right=activityRight(k);int col=k.accent;
        if(k.sub.equals("progress")){
          if(k.icon!=null)bitmap(c,k.icon,lx,cy-k.earL/2f,k.earL);else glyph(c,"progress",lx,cy,k.earL,col);
          float ring=18*dp;progressRing(c,rEnd-ring/2f,cy,ring/2f,k.max>0?k.progress/(float)k.max:0,col);
          if(!k.brief){earNum.setColor(Glint.INK);c.drawText(right,rEnd-ring-5*dp-earNum.measureText(right),cy+earNum.getTextSize()*0.36f,earNum);}
        }else{
          if(k.sub.equals("navigation")&&k.glyph!=null){k.glyph.setBounds(Math.round(lx),Math.round(cy-k.earL/2f),Math.round(lx+k.earL),Math.round(cy+k.earL/2f));k.glyph.draw(c);}
          else glyph(c,k.sub.equals("navigation")?"nav":k.sub.equals("stopwatch")?"stopwatch":"timer",lx,cy,k.earL,col);
          TextPaint p=k.chrono?earNum:ear;p.setColor(k.sub.equals("navigation")?Glint.INK:col);
          String s=ellipsize(right,p,k.earR+1);c.drawText(s,rEnd-p.measureText(s),cy+p.getTextSize()*0.36f,p);
          ear.setColor(Glint.INK);earNum.setColor(Glint.INK);
        }
        break;
      }
      default:break;
    }
    ear.setColor(Glint.INK);earNum.setColor(Glint.INK);
  }

  /** One ear on the roomier side of the camera; the other side just wraps the lens. */
  void drawSingle(Canvas c,Content k,RectF b){
    float cy=holeCy,w1=k.earR;
    float x=k.singleRight?b.right-k.pad-w1:b.left+k.pad;
    switch(k.kind){
      case MEDIA:bars(c,x,cy,w1,w1*0.9f,k.accent,k.playing);break;
      case CHARGING:earNum.setColor(GREEN);c.drawText(k.level+"%",x,cy+earNum.getTextSize()*0.36f,earNum);break;
      case CALL:
        if(k.incoming){shape.setColor(GREEN);shape.setAlpha(255);c.drawCircle(x+w1/2f,cy,w1/2f,shape);glyph(c,"phone",x+w1/2f-6.5f*dp,cy,13*dp,0xFFFFFFFF);}
        else{earNum.setColor(GREEN);c.drawText(chronoText(k),x,cy+earNum.getTextSize()*0.36f,earNum);}
        break;
      case ACTIVITY:
        if(k.sub.equals("progress"))progressRing(c,x+w1/2f,cy,w1/2f,k.max>0?k.progress/(float)k.max:0,k.accent);
        else{TextPaint p=k.chrono?earNum:ear;p.setColor(k.sub.equals("navigation")?Glint.INK:k.accent);String s=ellipsize(activityRight(k),p,w1+1);c.drawText(s,x,cy+p.getTextSize()*0.36f,p);}
        break;
      default:break;
    }
    ear.setColor(Glint.INK);earNum.setColor(Glint.INK);
  }

  void drawNote(Canvas c,Content k,RectF b){
    float padX=16*dp,icon=42*dp,tx=b.left+padX+icon+12*dp;
    float hb=holeCy+header.getTextSize()*0.36f;
    if(!k.appLine.isEmpty())c.drawText(k.appLine,tx,hb,header);
    if(!k.meta.isEmpty())c.drawText(k.meta,b.right-padX-header.measureText(k.meta),hb,header);
    c.drawText(k.titleLine,tx,b.top+k.titleTop-title.ascent(),title);
    if(k.bodyLayout!=null){c.save();c.translate(tx,b.top+k.bodyTop);k.bodyLayout.draw(c);c.restore();}
    float top=b.top+k.titleTop+1*dp,bottom=k.bodyLayout!=null?b.top+k.bodyTop+k.bodyLayout.getHeight():b.top+k.titleTop+title.getTextSize()*1.3f;
    float iy=Math.max(b.top+10*dp,(top+bottom)/2f-icon/2f);
    if(k.avatar!=null){
      avatar(c,k.avatar,b.left+padX,iy,icon);
      if(k.icon!=null){float bs=18*dp,bx=b.left+padX+icon-bs+3*dp,by=iy+icon-bs+3*dp;shape.setColor(0xFF000000);shape.setAlpha(255);tmp.set(bx-1.6f*dp,by-1.6f*dp,bx+bs+1.6f*dp,by+bs+1.6f*dp);c.drawRoundRect(tmp,6*dp,6*dp,shape);bitmap(c,k.icon,bx,by,bs);}
    }else if(k.icon!=null)bitmap(c,k.icon,b.left+padX,iy,icon);
  }

  void drawMedia(Canvas c,Content k,RectF b){
    float padX=18*dp,art=56*dp,tx=b.left+padX+art+14*dp;
    float hb=holeCy+header.getTextSize()*0.36f;
    if(!k.appLine.isEmpty())c.drawText(k.appLine,b.left+padX,hb,header);
    bars(c,b.right-padX-17*dp,holeCy,17*dp,14*dp,k.accent,k.playing);
    float ay=b.top+k.titleTop-2*dp;
    art(c,k.art!=null?k.art:k.icon,b.left+padX,ay,art,art*0.22f,k.accent);
    float titleH=title.descent()-title.ascent(),bodyH=body.descent()-body.ascent();
    float ty=ay+(art-titleH-bodyH-2*dp)/2f;
    c.drawText(k.titleLine,tx,ty-title.ascent(),title);
    c.drawText(k.textLine,tx,ty+titleH+2*dp-body.ascent(),body);
    float y=ay+art+18*dp;
    if(k.duration>0){
      long pos=k.position;if(k.playing&&k.positionAt>0)pos+=(long)((SystemClock.elapsedRealtime()-k.positionAt)*k.speed);
      pos=Math.max(0,Math.min(k.duration,pos));float f=k.duration>0?pos/(float)k.duration:0;
      float x0=b.left+padX,x1=b.right-padX,th=4*dp;
      shape.setColor(0x33FFFFFF);tmp.set(x0,y-th/2,x1,y+th/2);c.drawRoundRect(tmp,th/2,th/2,shape);
      shape.setColor(Glint.INK);tmp.set(x0,y-th/2,x0+(x1-x0)*f,y+th/2);if(tmp.width()>th)c.drawRoundRect(tmp,th/2,th/2,shape);
      String el=time(pos),rem="\u2212"+time(k.duration-pos);
      c.drawText(el,x0,y+15*dp,small);c.drawText(rem,x1-small.measureText(rem),y+15*dp,small);
      y+=36*dp;
    }else y+=14*dp;
    float cx=b.centerX(),gap=84*dp;
    control(c,"prev",cx-gap,y,26*dp,hitA);hitAName="prev";
    control(c,k.playing?"pause":"play",cx,y,34*dp,hitB);hitBName="toggle";
    control(c,"next",cx+gap,y,26*dp,hitC);hitCName="next";
  }

  void drawCall(Canvas c,Content k,RectF b){
    float padX=16*dp,icon=44*dp,tx=b.left+padX+icon+12*dp;
    float rowTop=b.top+k.titleTop,rowH=b.bottom-10*dp-rowTop,cy=rowTop+rowH/2f;
    if(k.avatar!=null)avatar(c,k.avatar,b.left+padX,cy-icon/2f,icon);
    else if(k.icon!=null)bitmap(c,k.icon,b.left+padX,cy-icon/2f,icon);
    else{shape.setColor(0x33FFFFFF);c.drawCircle(b.left+padX+icon/2f,cy,icon/2f,shape);glyph(c,"phone",b.left+padX+icon/2f-9*dp,cy,18*dp,Glint.INK);}
    float titleH=title.descent()-title.ascent();
    String sub=k.incoming?k.textLine:chronoText(k);
    if(sub.isEmpty()){c.drawText(k.titleLine,tx,cy-titleH/2f-title.ascent(),title);}
    else{
      float bodyH=body.descent()-body.ascent(),ty=cy-(titleH+bodyH+1*dp)/2f;
      c.drawText(k.titleLine,tx,ty-title.ascent(),title);
      TextPaint p=k.incoming?body:earNum;int keep=p.getColor();if(!k.incoming)p.setColor(GREEN);
      c.drawText(sub,tx,ty+titleH+1*dp-body.ascent(),p);p.setColor(keep);
    }
    float d=46*dp,right=b.right-padX;
    hitA.setEmpty();hitB.setEmpty();hitC.setEmpty();
    float x=right-d/2f;
    if((k.buttons&ANSWER)!=0){callButton(c,x,cy,d,GREEN,false,hitB);hitBName="answer";x-=d+12*dp;}
    if((k.buttons&DECLINE)!=0){callButton(c,x,cy,d,RED,true,hitA);hitAName="decline";x-=d+12*dp;}
    else if((k.buttons&HANG_UP)!=0){callButton(c,x,cy,d,RED,true,hitA);hitAName="hangup";}
  }

  void drawActivity(Canvas c,Content k,RectF b){
    float padX=16*dp,icon=38*dp,tx=b.left+padX+icon+12*dp;
    float hb=holeCy+header.getTextSize()*0.36f;
    if(!k.appLine.isEmpty())c.drawText(k.appLine,b.left+padX,hb,header);
    float rowTop=b.top+k.titleTop,cy=rowTop+(b.bottom-10*dp-rowTop)/2f;
    if(k.icon!=null)bitmap(c,k.icon,b.left+padX,cy-icon/2f,icon);else glyph(c,k.sub.equals("navigation")?"nav":"timer",b.left+padX,cy,icon,k.accent);
    float titleH=title.descent()-title.ascent(),bodyH=body.descent()-body.ascent();
    float ty=k.textLine.isEmpty()?cy-titleH/2f:cy-(titleH+bodyH+1*dp)/2f;
    c.drawText(k.titleLine,tx,ty-title.ascent(),title);
    if(!k.textLine.isEmpty())c.drawText(k.textLine,tx,ty+titleH+1*dp-body.ascent(),body);
    String v=activityRight(k);
    if(!v.isEmpty()&&!k.sub.equals("navigation")){big.setColor(k.accent);c.drawText(v,b.right-padX-big.measureText(v),cy+big.getTextSize()*0.36f,big);big.setColor(Glint.INK);}
  }

  // ---------------- Pieces ----------------

  void art(Canvas c,Bitmap a,float x,float y,float s,float r,int accent){
    tmp.set(x,y,x+s,y+s);
    if(a==null){shape.setColor(0x2EFFFFFF);c.drawRoundRect(tmp,r,r,shape);glyph(c,"note",x+s*0.2f,y+s/2f,s*0.6f,accent);return;}
    c.save();scratch.reset();scratch.addRoundRect(tmp,r,r,Path.Direction.CW);c.clipPath(scratch);
    c.drawBitmap(a,null,tmp,img);c.restore();
  }
  void bitmap(Canvas c,Bitmap a,float x,float y,float s){tmp.set(x,y,x+s,y+s);c.drawBitmap(a,null,tmp,img);}
  void avatar(Canvas c,Bitmap a,float x,float y,float s){c.save();scratch.reset();scratch.addCircle(x+s/2f,y+s/2f,s/2f,Path.Direction.CW);c.clipPath(scratch);tmp.set(x,y,x+s,y+s);c.drawBitmap(a,null,tmp,img);c.restore();}

  /** Four bars that breathe while playing (about 30 fps, only while visible); flat and dim when paused. */
  void bars(Canvas c,float x,float cy,float wdt,float hgt,int color,boolean live){
    int n=4;float bw=wdt/(n+(n-1)*0.62f),g=bw*0.62f;double t=SystemClock.uptimeMillis()/1000.0;
    bar.setColor(color);if(!live)bar.setAlpha(140);
    for(int i=0;i<n;i++){
      float v=live?0.28f+0.72f*(float)Math.abs(0.62*Math.sin(t*(3.9+i*1.45)+i*1.7)+0.38*Math.sin(t*(2.2+i*0.8)+i*2.6)):0.24f;
      float bh=Math.max(bw,hgt*Math.min(1,v)),x0=x+i*(bw+g);
      c.drawRoundRect(x0,cy-bh/2f,x0+bw,cy+bh/2f,bw/2f,bw/2f,bar);
    }
  }

  final float BATTERY_W;
  void battery(Canvas c,float x,float cy,int level,int color){
    float bw=BATTERY_W-2.4f*dp,bh=11.5f*dp,r=3.4f*dp;
    line.setColor(color);line.setAlpha(150);line.setStrokeWidth(1.2f*dp);
    tmp.set(x,cy-bh/2f,x+bw,cy+bh/2f);c.drawRoundRect(tmp,r,r,line);
    shape.setColor(color);shape.setAlpha(150);tmp.set(x+bw+1*dp,cy-2.4f*dp,x+bw+2.4f*dp,cy+2.4f*dp);c.drawRoundRect(tmp,1*dp,1*dp,shape);
    shape.setAlpha(255);float in=2.2f*dp;tmp.set(x+in,cy-bh/2f+in,x+in+(bw-2*in)*Math.max(0.08f,Math.min(1,level/100f)),cy+bh/2f-in);c.drawRoundRect(tmp,1.6f*dp,1.6f*dp,shape);
  }

  void progressRing(Canvas c,float cx,float cy,float r,float f,int color){
    line.setStrokeWidth(2.6f*dp);line.setColor(0x33FFFFFF);c.drawCircle(cx,cy,r-1.3f*dp,line);
    line.setColor(color);tmp.set(cx-r+1.3f*dp,cy-r+1.3f*dp,cx+r-1.3f*dp,cy+r-1.3f*dp);c.drawArc(tmp,-90,360*Math.max(0.02f,Math.min(1,f)),false,line);
  }

  void callButton(Canvas c,float cx,float cy,float d,int color,boolean down,RectF hit){
    shape.setColor(color);shape.setAlpha(255);c.drawCircle(cx,cy,d/2f,shape);
    c.save();if(down)c.rotate(135,cx,cy);glyph(c,"phone",cx-d*0.22f,cy,d*0.44f,0xFFFFFFFF);c.restore();
    hit.set(cx-d*0.7f,cy-d*0.7f,cx+d*0.7f,cy+d*0.7f);
  }

  void control(Canvas c,String name,float cx,float cy,float s,RectF hit){
    Drawable g=Glyphs.make(getContext(),name,Glint.INK);g.setBounds(Math.round(cx-s/2f),Math.round(cy-s/2f),Math.round(cx+s/2f),Math.round(cy+s/2f));g.draw(c);
    hit.set(cx-30*dp,cy-26*dp,cx+30*dp,cy+26*dp);
  }

  /** Small filled glyphs drawn in a 24-unit box whose left edge is x and vertical centre is cy. */
  void glyph(Canvas c,String name,float x,float cy,float size,int color){
    float u=size/24f;c.save();c.translate(x,cy-size/2f);c.scale(u,u);
    shape.setColor(color);shape.setAlpha(Color.alpha(color));line.setColor(color);line.setStrokeWidth(2f);
    scratch.reset();
    switch(name){
      case "phone":   // Material "call" receiver (Apache 2.0)
        scratch.moveTo(6.62f,10.79f);scratch.cubicTo(8.06f,13.62f,10.38f,15.93f,13.21f,17.38f);scratch.lineTo(15.41f,15.18f);
        scratch.cubicTo(15.68f,14.91f,16.08f,14.82f,16.43f,14.94f);scratch.cubicTo(17.55f,15.31f,18.76f,15.51f,20f,15.51f);
        scratch.cubicTo(20.55f,15.51f,21f,15.96f,21f,16.51f);scratch.lineTo(21f,20f);scratch.cubicTo(21f,20.55f,20.55f,21f,20f,21f);
        scratch.cubicTo(10.61f,21f,3f,13.39f,3f,4f);scratch.cubicTo(3f,3.45f,3.45f,3f,4f,3f);scratch.lineTo(7.5f,3f);
        scratch.cubicTo(8.05f,3f,8.5f,3.45f,8.5f,4f);scratch.cubicTo(8.5f,5.25f,8.7f,6.45f,9.07f,7.57f);
        scratch.cubicTo(9.18f,7.92f,9.1f,8.31f,8.82f,8.59f);scratch.close();c.drawPath(scratch,shape);break;
      case "bolt":scratch.moveTo(13.5f,2);scratch.lineTo(4.5f,13.5f);scratch.lineTo(11,13.5f);scratch.lineTo(10,22);scratch.lineTo(19.5f,9.5f);scratch.lineTo(13,9.5f);scratch.close();c.drawPath(scratch,shape);break;
      case "nav":scratch.moveTo(12,2.5f);scratch.lineTo(20,21);scratch.lineTo(12,16.8f);scratch.lineTo(4,21);scratch.close();c.drawPath(scratch,shape);break;
      case "note":scratch.moveTo(9,17);scratch.lineTo(9,5.5f);scratch.lineTo(19,3.5f);scratch.lineTo(19,15);c.drawPath(scratch,line);c.drawCircle(7,17.5f,2.6f,shape);c.drawCircle(17,15.5f,2.6f,shape);break;
      case "stopwatch":c.drawCircle(12,13.5f,7.6f,line);c.drawLine(9.5f,2.8f,14.5f,2.8f,line);c.drawLine(12,3,12,5.6f,line);c.drawLine(12,13.5f,12,9,line);c.drawLine(18.2f,6.6f,19.6f,5.2f,line);break;
      case "progress":c.drawCircle(12,12,8,line);break;
      default:   // timer: a dial with a filled wedge
        c.drawCircle(12,13,8,line);tmp.set(6.5f,7.5f,17.5f,18.5f);c.drawArc(tmp,-90,250,true,shape);c.drawLine(10,2.6f,14,2.6f,line);
    }
    c.restore();
  }

  // ---------------- Text helpers ----------------

  String chronoText(Content k){
    if(!k.chrono||k.base==0)return k.kind==CALL?"Call":"";
    long now=System.currentTimeMillis(),ms=k.countDown?k.base-now:now-k.base;
    if(k.countDown)ms=Math.max(0,ms+999);       // count down shows the second you are in, like a timer
    return time(Math.max(0,ms));
  }

  String activityRight(Content k){
    switch(k.sub){
      case "timer":case "stopwatch":return k.chrono?chronoText(k):k.title;
      case "progress":return k.max>0?Math.round(100f*k.progress/k.max)+"%":"";
      default:return k.title;
    }
  }

  static String time(long ms){
    long s=ms/1000,hh=s/3600,mm=(s/60)%60,ss=s%60;
    return hh>0?String.format(java.util.Locale.US,"%d:%02d:%02d",hh,mm,ss):String.format(java.util.Locale.US,"%d:%02d",mm,ss);
  }

  /** Bars animate at ~30 fps while music plays; chronometers tick once a second. Idle schedules nothing. */
  void loops(){
    removeCallbacks(tick);
    if(!shown||vis<0.01f||!isAttachedToWindow())return;
    Content k=cur;
    boolean bars=(k.kind==MEDIA&&k.playing)||(k.kind==CALL&&!k.expanded&&(k.incoming||!k.brief));
    if(bars){postOnAnimationDelayed(tick,33);return;}
    boolean chrono=k.chrono&&(k.kind==CALL||k.kind==ACTIVITY);
    if(chrono||k.kind==MEDIA&&k.expanded&&k.playing){
      if(k.kind==ACTIVITY||k.kind==CALL){int len=chronoText(k).length();if(k.chronoLen>=0&&len!=k.chronoLen&&!k.expanded){k.chronoLen=len;post(()->{prepare(cur);retarget(false);});}k.chronoLen=len;}
      postDelayed(tick,1000-(System.currentTimeMillis()%1000)+8);
    }
  }

  // ---------------- Touch ----------------

  float downX,downY;boolean tracking,longFired,swiped;
  final Runnable longPress=this::longPressed;
  void longPressed(){longFired=true;tracking=false;release();performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);try{host.islandLongPress(cur);}catch(Throwable ignored){}}

  @Override public boolean onTouchEvent(MotionEvent e){
    try{
      float rx=e.getRawX(),ry=e.getRawY();
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_OUTSIDE:host.islandOutside();return false;
        case MotionEvent.ACTION_DOWN:{
          shapeFor(pill,w,h);RectF hit=new RectF(pill);
          if(cur.kind==IDLE){shapeFor(tmp,idleWidth(),idleH,0);hit.union(tmp);}
          hit.inset(-6*dp,-6*dp);hit.top=Math.min(hit.top,0);
          if(!shown||!hit.contains(rx,ry))return false;
          tracking=true;longFired=false;swiped=false;downX=rx;downY=ry;
          if(StudioMotion.enabled(getContext())&&cur.kind!=IDLE)ps.tune(Spring.PRESS).to(cur.isExpanded()?0.985f:0.94f);
          postDelayed(longPress,ViewConfiguration.getLongPressTimeout());
          return true;
        }
        case MotionEvent.ACTION_MOVE:{
          if(!tracking)return longFired;
          float dx=rx-downX,dy=ry-downY,slop=ViewConfiguration.get(getContext()).getScaledTouchSlop();
          if(!swiped&&Math.abs(dy)>14*dp&&Math.abs(dy)>Math.abs(dx)*1.2f){swiped=true;tracking=false;removeCallbacks(longPress);release();host.islandSwipe(dy>0);}
          else if(Math.hypot(dx,dy)>slop)removeCallbacks(longPress);
          return true;
        }
        case MotionEvent.ACTION_UP:{
          if(!tracking)return true;
          tracking=false;removeCallbacks(longPress);release();
          float slop=ViewConfiguration.get(getContext()).getScaledTouchSlop()*1.5f;
          if(!longFired&&!swiped&&Math.hypot(rx-downX,ry-downY)<slop)host.islandTap(cur,control(rx,ry));
          return true;
        }
        case MotionEvent.ACTION_CANCEL:tracking=false;removeCallbacks(longPress);release();return true;
        default:return true;
      }
    }catch(Throwable t){return false;}
  }

  void release(){if(StudioMotion.enabled(getContext()))ps.tune(Spring.RELEASE).to(1);else ps.snap(1);}

  String control(float x,float y){
    Content k=cur;
    if(!(k.expanded&&(k.kind==MEDIA||k.kind==CALL)))return null;
    if(hitA.contains(x,y))return hitAName;if(hitB.contains(x,y))return hitBName;if(hitC.contains(x,y))return hitCName;
    return null;
  }

  @Override public boolean performClick(){super.performClick();try{host.islandTap(cur,null);}catch(Throwable ignored){}return true;}
  @Override public boolean performLongClick(){try{host.islandLongPress(cur);}catch(Throwable ignored){}return true;}

  @Override protected void onDetachedFromWindow(){removeCallbacks(tick);removeCallbacks(longPress);ws.stop();hs.stop();ms.stop();ps.stop();vs.stop();if(crossfade!=null)crossfade.cancel();super.onDetachedFromWindow();}

  static float clamp(float v){return Math.max(0,Math.min(1,v));}
  static float smooth(float a,float b,float v){float t=clamp((v-a)/(b-a));return t*t*(3-2*t);}
}
