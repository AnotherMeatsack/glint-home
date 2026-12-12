package dev.glint.launcher;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;

/**
 * Photos' shared look: iPhone system colours for light and dark, drawn glyphs, glass surfaces (a blurred copy of what
 * is behind them, tinted), the floating tab bar, a segmented control and the card sheet.
 */
final class PhotosUi {
  private PhotosUi(){}

  static boolean dark;
  static int BG,BG2,CARD,CARD2,LABEL,LABEL2,LABEL3,SEP,BLUE,RED,PLACE,GLASS,RIM,PILL;

  /** Follows the system light/dark setting; call before building views. */
  static void theme(Context c){
    dark=(c.getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
    if(dark){
      BG=0xFF000000;BG2=0xFF000000;CARD=0xFF1C1C1E;CARD2=0xFF2C2C2E;LABEL=0xFFFFFFFF;LABEL2=0x99EBEBF5;LABEL3=0x4DEBEBF5;SEP=0x5C545458;
      BLUE=0xFF0A84FF;RED=0xFFFF453A;PLACE=0xFF1C1C1E;GLASS=0xA8202023;RIM=0x30FFFFFF;PILL=0x24FFFFFF;
    }else{
      BG=0xFFFFFFFF;BG2=0xFFF2F2F7;CARD=0xFFFFFFFF;CARD2=0xFFF2F2F7;LABEL=0xFF000000;LABEL2=0x993C3C43;LABEL3=0x4D3C3C43;SEP=0x4A3C3C43;
      BLUE=0xFF007AFF;RED=0xFFFF3B30;PLACE=0xFFE8E8ED;GLASS=0xC4F7F7F9;RIM=0x1F000000;PILL=0x14000000;
    }
  }

  static int dp(Context c,float v){return Math.round(v*c.getResources().getDisplayMetrics().density);}
  static float sp(Context c,float v){return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,v,c.getResources().getDisplayMetrics());}
  static int alpha(int color,float a){return (Math.round(Color.alpha(color)*Math.max(0,Math.min(1,a)))<<24)|(color&0xFFFFFF);}
  static int mix(int a,int b,float t){t=Math.max(0,Math.min(1,t));
    return Color.argb(Math.round(Color.alpha(a)+(Color.alpha(b)-Color.alpha(a))*t),Math.round(Color.red(a)+(Color.red(b)-Color.red(a))*t),Math.round(Color.green(a)+(Color.green(b)-Color.green(a))*t),Math.round(Color.blue(a)+(Color.blue(b)-Color.blue(a))*t));}

  /** A text paint in the app face; size in sp so it follows the font scale. */
  static Paint paint(Context c,float sizeSp,int weight,int color){
    Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.SUBPIXEL_TEXT_FLAG);p.setTypeface(Glint.inter(c));p.setTextSize(sp(c,sizeSp));p.setColor(color);
    try{p.setFontVariationSettings(Glint.axes(sizeSp,weight));}catch(Exception ignored){}
    p.setLetterSpacing(sizeSp>=28?-0.025f:sizeSp>=18?-0.012f:-0.003f);return p;
  }
  static TextView text(Context c,String s,float sp,int weight,int color){TextView t=Glint.text(c,s,sp,weight,color);return t;}
  static TextView line(Context c,String s,float sp,int weight,int color){TextView t=Glint.text(c,s,sp,weight,color);t.setSingleLine();t.setEllipsize(TextUtils.TruncateAt.END);return t;}

  /** Pressed things sink a little and spring back. */
  static void press(View v){StudioMotion.press(v,0.92f);}

  // ------------------------------------------------------------------------------------------------------------
  /** Line glyphs on a 24-unit grid; names ending ".fill" are solid. */
  static final class Icon extends Drawable {
    String name;final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);final Path path=new Path();float weight=1.8f;
    Icon(String name,int color){this.name=name;p.setColor(color);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);}
    Icon set(String n){if(!n.equals(name)){name=n;invalidateSelf();}return this;}
    Icon color(int c){p.setColor(c);invalidateSelf();return this;}
    @Override public void draw(Canvas c){Rect b=getBounds();draw(c,name,p,path,weight,b.left,b.top,Math.min(b.width(),b.height()));}
    @Override public void setAlpha(int a){p.setAlpha(a);invalidateSelf();}
    @Override public void setColorFilter(ColorFilter f){p.setColorFilter(f);}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    @Override public int getIntrinsicWidth(){return 72;}
    @Override public int getIntrinsicHeight(){return 72;}

    /** Draws a glyph into a square at (x, y) of side `size`. */
    static void draw(Canvas c,String name,Paint p,Path path,float weight,float x,float y,float size){
      float s=size/24f;c.save();c.translate(x,y);c.scale(s,s);
      boolean fill=name.endsWith(".fill");String n=fill?name.substring(0,name.length()-5):name;
      p.setStrokeWidth(weight);p.setStyle(fill?Paint.Style.FILL:Paint.Style.STROKE);path.reset();
      switch(n){
        case "chevron.left":path.moveTo(15,4.5f);path.lineTo(7.5f,12);path.lineTo(15,19.5f);p.setStyle(Paint.Style.STROKE);c.drawPath(path,p);break;
        case "chevron.right":path.moveTo(9,4.5f);path.lineTo(16.5f,12);path.lineTo(9,19.5f);p.setStyle(Paint.Style.STROKE);c.drawPath(path,p);break;
        case "heart":path.moveTo(12,20.2f);path.cubicTo(5.2f,15.7f,2.8f,12.4f,2.8f,8.9f);path.cubicTo(2.8f,6.1f,4.9f,4,7.6f,4);path.cubicTo(9.5f,4,11.1f,5.1f,12,6.7f);
          path.cubicTo(12.9f,5.1f,14.5f,4,16.4f,4);path.cubicTo(19.1f,4,21.2f,6.1f,21.2f,8.9f);path.cubicTo(21.2f,12.4f,18.8f,15.7f,12,20.2f);path.close();c.drawPath(path,p);break;
        case "share":p.setStyle(Paint.Style.STROKE);path.moveTo(12,3.2f);path.lineTo(12,14.5f);path.moveTo(8,7.2f);path.lineTo(12,3.2f);path.lineTo(16,7.2f);c.drawPath(path,p);path.reset();
          path.moveTo(8.5f,10);path.lineTo(6.5f,10);path.quadTo(5,10,5,11.5f);path.lineTo(5,19.5f);path.quadTo(5,21,6.5f,21);path.lineTo(17.5f,21);path.quadTo(19,21,19,19.5f);path.lineTo(19,11.5f);path.quadTo(19,10,17.5f,10);path.lineTo(15.5f,10);c.drawPath(path,p);break;
        case "info":p.setStyle(Paint.Style.STROKE);c.drawCircle(12,12,9,p);c.drawLine(12,11,12,16.6f,p);p.setStyle(Paint.Style.FILL);c.drawCircle(12,7.7f,1.15f,p);break;
        case "trash":p.setStyle(Paint.Style.STROKE);c.drawLine(3.5f,6,20.5f,6,p);path.moveTo(9,6);path.lineTo(9,3.8f);path.lineTo(15,3.8f);path.lineTo(15,6);c.drawPath(path,p);path.reset();
          path.moveTo(5.5f,6);path.lineTo(6.6f,20.2f);path.lineTo(17.4f,20.2f);path.lineTo(18.5f,6);c.drawPath(path,p);c.drawLine(10,9.5f,10,16.5f,p);c.drawLine(14,9.5f,14,16.5f,p);break;
        case "play":p.setStyle(Paint.Style.FILL);path.moveTo(7.5f,4.6f);path.lineTo(19.5f,12);path.lineTo(7.5f,19.4f);path.close();c.drawPath(path,p);break;
        case "pause":p.setStyle(Paint.Style.FILL);c.drawRoundRect(6,4.5f,10,19.5f,1.4f,1.4f,p);c.drawRoundRect(14,4.5f,18,19.5f,1.4f,1.4f,p);break;
        case "library":p.setStyle(Paint.Style.STROKE);path.moveTo(7,6.2f);path.lineTo(7,5.6f);path.quadTo(7,3.5f,9.1f,3.5f);path.lineTo(19,3.5f);path.quadTo(21,3.5f,21,5.6f);path.lineTo(21,14);path.quadTo(21,16,19,16);path.lineTo(18.6f,16);c.drawPath(path,p);
          path.reset();c.drawRoundRect(3,7.5f,17.5f,20.5f,2.4f,2.4f,p);path.moveTo(3.4f,18.4f);path.lineTo(7.8f,14.2f);path.lineTo(10.8f,17);path.lineTo(12.8f,15.2f);path.lineTo(17.1f,18.8f);c.drawPath(path,p);
          p.setStyle(Paint.Style.FILL);c.drawCircle(13.2f,11.2f,1.35f,p);break;
        case "collections":p.setStyle(Paint.Style.STROKE);c.drawRoundRect(3.5f,9,20.5f,20.5f,2.6f,2.6f,p);c.drawLine(5.6f,6.1f,18.4f,6.1f,p);c.drawLine(7.8f,3.3f,16.2f,3.3f,p);break;
        case "photo":p.setStyle(Paint.Style.STROKE);c.drawRoundRect(3,4.5f,21,19.5f,2.8f,2.8f,p);path.moveTo(3.5f,17);path.lineTo(8.5f,12.2f);path.lineTo(12,15.4f);path.lineTo(14.6f,13);path.lineTo(20.5f,18);c.drawPath(path,p);
          p.setStyle(Paint.Style.FILL);c.drawCircle(15.5f,8.8f,1.5f,p);break;
        case "video":path.addRoundRect(2.5f,6,15.5f,18,2.6f,2.6f,Path.Direction.CW);path.moveTo(16.5f,10.4f);path.lineTo(21.5f,7.4f);path.lineTo(21.5f,16.6f);path.lineTo(16.5f,13.6f);path.close();c.drawPath(path,p);break;
        case "screenshot":p.setStyle(Paint.Style.STROKE);c.drawRoundRect(6,2.5f,18,21.5f,2.8f,2.8f,p);
          path.moveTo(8.8f,8.6f);path.lineTo(8.8f,6.6f);path.lineTo(10.8f,6.6f);path.moveTo(13.2f,6.6f);path.lineTo(15.2f,6.6f);path.lineTo(15.2f,8.6f);
          path.moveTo(15.2f,15.4f);path.lineTo(15.2f,17.4f);path.lineTo(13.2f,17.4f);path.moveTo(10.8f,17.4f);path.lineTo(8.8f,17.4f);path.lineTo(8.8f,15.4f);c.drawPath(path,p);break;
        case "clock":p.setStyle(Paint.Style.STROKE);c.drawCircle(12,12,9,p);path.moveTo(12,6.8f);path.lineTo(12,12);path.lineTo(15.6f,14.2f);c.drawPath(path,p);break;
        case "close":p.setStyle(Paint.Style.STROKE);c.drawLine(6.5f,6.5f,17.5f,17.5f,p);c.drawLine(17.5f,6.5f,6.5f,17.5f,p);break;
        case "folder":p.setStyle(Paint.Style.STROKE);path.moveTo(2.75f,7);path.quadTo(2.75f,4.75f,5,4.75f);path.lineTo(9.2f,4.75f);path.lineTo(11.2f,7);path.lineTo(19,7);path.quadTo(21.25f,7,21.25f,9.2f);path.lineTo(21.25f,17.5f);path.quadTo(21.25f,19.5f,19,19.5f);path.lineTo(5,19.5f);path.quadTo(2.75f,19.5f,2.75f,17.5f);path.close();c.drawPath(path,p);break;
        case "camera":p.setStyle(Paint.Style.STROKE);c.drawRoundRect(2.5f,7,21.5f,19.5f,3,3,p);path.moveTo(8,7);path.lineTo(9.6f,4.6f);path.lineTo(14.4f,4.6f);path.lineTo(16,7);c.drawPath(path,p);c.drawCircle(12,13.2f,3.8f,p);break;
        case "download":p.setStyle(Paint.Style.STROKE);path.moveTo(12,3.5f);path.lineTo(12,14.5f);path.moveTo(7.8f,10.4f);path.lineTo(12,14.6f);path.lineTo(16.2f,10.4f);path.moveTo(4,15.5f);path.lineTo(4,19);path.quadTo(4,20.5f,5.5f,20.5f);path.lineTo(18.5f,20.5f);path.quadTo(20,20.5f,20,19);path.lineTo(20,15.5f);c.drawPath(path,p);break;
        case "sparkles":p.setStyle(Paint.Style.FILL);star(path,10,13,7.2f);star(path,18.2f,5.6f,3.4f);c.drawPath(path,p);break;
        case "lock":p.setStyle(Paint.Style.STROKE);c.drawRoundRect(5,10.5f,19,20.5f,2.6f,2.6f,p);path.moveTo(8,10.5f);path.lineTo(8,7.5f);path.cubicTo(8,5.2f,9.8f,3.5f,12,3.5f);path.cubicTo(14.2f,3.5f,16,5.2f,16,7.5f);path.lineTo(16,10.5f);c.drawPath(path,p);break;
        case "speaker":p.setStyle(Paint.Style.FILL);path.moveTo(3.5f,9.2f);path.lineTo(7.5f,9.2f);path.lineTo(12.5f,4.8f);path.lineTo(12.5f,19.2f);path.lineTo(7.5f,14.8f);path.lineTo(3.5f,14.8f);path.close();c.drawPath(path,p);
          p.setStyle(Paint.Style.STROKE);path.reset();path.moveTo(15.6f,8.6f);path.quadTo(17.4f,12,15.6f,15.4f);path.moveTo(18.2f,6.2f);path.quadTo(21.4f,12,18.2f,17.8f);c.drawPath(path,p);break;
        case "check":p.setStyle(Paint.Style.STROKE);path.moveTo(5,12.5f);path.lineTo(10,17.5f);path.lineTo(19.5f,6.5f);c.drawPath(path,p);break;
        default:p.setStyle(Paint.Style.STROKE);c.drawCircle(12,12,8,p);
      }
      c.restore();
    }
    static void star(Path path,float cx,float cy,float r){path.moveTo(cx,cy-r);path.quadTo(cx+r*0.14f,cy-r*0.14f,cx+r,cy);path.quadTo(cx+r*0.14f,cy+r*0.14f,cx,cy+r);path.quadTo(cx-r*0.14f,cy+r*0.14f,cx-r,cy);path.quadTo(cx-r*0.14f,cy-r*0.14f,cx,cy-r);path.close();}
  }

  static ImageView icon(Context c,String name,int color,int sizeDp){ImageView v=new ImageView(c);v.setImageDrawable(new Icon(name,color));v.setScaleType(ImageView.ScaleType.FIT_CENTER);int pad=dp(c,(44-sizeDp)/2f);v.setPadding(pad,pad,pad,pad);return v;}

  // ------------------------------------------------------------------------------------------------------------
  /**
   * Glass: a blurred, tinted copy of `source` (a sibling, never an ancestor) clipped to a rounded shape, with a fine
   * rim. Radius < 0 makes a capsule; radius 0 a plain bar. `material` fades the whole surface (0 = invisible).
   */
  static class Glass extends FrameLayout {
    static boolean recording;   // true while some glass is re-drawing its source; sources must not invalidate glass then
    View source;float radiusPx;float material=1f;int tint=GLASS;boolean rim=true,hairline;
    final RenderNode node=new RenderNode("photos-glass");final Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG),edge=new Paint(Paint.ANTI_ALIAS_FLAG),line=new Paint();
    final Path shape=new Path();final RectF box=new RectF();final int[] me=new int[2],them=new int[2];int lastW,lastH;
    Glass(Context c,View source,float radiusDp){
      super(c);this.source=source;radiusPx=radiusDp<0?-1:radiusDp*c.getResources().getDisplayMetrics().density;setWillNotDraw(false);
      float r=dp(c,dark?22:26);node.setRenderEffect(RenderEffect.createBlurEffect(r,r,Shader.TileMode.CLAMP));
      edge.setStyle(Paint.Style.STROKE);edge.setStrokeWidth(Math.max(1,c.getResources().getDisplayMetrics().density*0.6f));
      setOutlineProvider(new ViewOutlineProvider(){@Override public void getOutline(View v,Outline o){float rr=radiusPx<0?v.getHeight()/2f:radiusPx;o.setRoundRect(0,0,v.getWidth(),v.getHeight(),rr);}});
    }
    void material(float m){m=Math.max(0,Math.min(1,m));if(Math.abs(m-material)>0.003f){material=m;invalidate();}}
    void setSource(View v){source=v;invalidate();}
    /** Fades out toward the bottom: a blur band under a large title, as on iPhone. */
    boolean fade;final Paint fadeP=new Paint();
    @Override protected void dispatchDraw(Canvas c){
      if(!fade){drawGlass(c);drawUnder(c);super.dispatchDraw(c);return;}
      int h=getHeight();int sc=c.saveLayer(0,0,getWidth(),h,null);drawGlass(c);drawUnder(c);super.dispatchDraw(c);
      fadeP.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
      fadeP.setShader(new LinearGradient(0,0,0,h,new int[]{0xFF000000,0xFF000000,0xB0000000,0x00000000},new float[]{0,0.45f,0.72f,1},Shader.TileMode.CLAMP));
      c.drawRect(0,0,getWidth(),h,fadeP);c.restoreToCount(sc);
    }
    void drawUnder(Canvas c){}
    void drawGlass(Canvas c){
      int w=getWidth(),h=getHeight();
      if(material>0.01f&&w>0&&h>0){
        if(w!=lastW||h!=lastH){lastW=w;lastH=h;shape.reset();box.set(0,0,w,h);float rr=radiusPx<0?h/2f:radiusPx;if(rr>0)shape.addPath(Squircle.path(box,rr));else shape.addRect(box,Path.Direction.CW);
          edge.setShader(new LinearGradient(0,0,0,h,new int[]{dark?0x40FFFFFF:0x80FFFFFF,RIM,RIM},new float[]{0,0.45f,1},Shader.TileMode.CLAMP));}
        c.save();c.clipPath(shape);
        if(source!=null&&c.isHardwareAccelerated()&&source.getWidth()>0&&source.isAttachedToWindow()&&!recording){
          getLocationInWindow(me);source.getLocationInWindow(them);
          node.setPosition(0,0,w,h);RecordingCanvas rc=node.beginRecording(w,h);
          recording=true;
          try{rc.drawColor(BG);rc.clipRect(0,0,w,h);rc.translate(them[0]-me[0]-source.getScrollX(),them[1]-me[1]-source.getScrollY());source.draw(rc);}
          catch(Throwable ignored){}finally{recording=false;node.endRecording();}
          node.setAlpha(material);c.drawRenderNode(node);
        }
        fill.setColor(alpha(tint,material));c.drawRect(0,0,w,h,fill);
        c.restore();
        if(rim&&radiusPx!=0){edge.setAlpha(Math.round(255*material));c.drawPath(shape,edge);}
        if(hairline){line.setColor(alpha(SEP,material));float t=Math.max(1,getResources().getDisplayMetrics().density*0.33f);c.drawRect(0,h-t,w,h,line);}
      }
    }
  }

  /** A round glass button with a glyph. */
  static Glass circle(Context c,View source,String glyph,String description,Runnable run){
    Glass g=new Glass(c,source,-1);ImageView iv=new ImageView(c);Icon ic=new Icon(glyph,LABEL);ic.weight=2.1f;iv.setImageDrawable(ic);
    int pad=dp(c,11);iv.setPadding(pad,pad,pad,pad);g.addView(iv,new FrameLayout.LayoutParams(-1,-1));g.setTag(ic);
    g.setContentDescription(description);g.setClickable(true);g.setOnClickListener(v->{if(run!=null)run.run();});press(g);return g;
  }

  // ------------------------------------------------------------------------------------------------------------
  /**
   * iOS 26 tab bar. Tap a tab, or hold (or just drag) anywhere on the bar: the highlight lifts out of the bar as a
   * Liquid Glass bubble that magnifies the tabs under it, with a bright rim split into colour at the edges, follows
   * your finger, and settles into whichever tab you let go on.
   */
  static final class TabBar extends Glass {
    interface Listener{void tab(int index,boolean again);}
    final String[] labels;final Icon[] icons;final Paint label,labelOn;final Path glyph=new Path(),bubble=new Path();final Paint glyphP=new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint pillPaint=new Paint(Paint.ANTI_ALIAS_FLAG),glassP=new Paint(Paint.ANTI_ALIAS_FLAG),rimP=new Paint(Paint.ANTI_ALIAS_FLAG),shadowP=new Paint(Paint.ANTI_ALIAS_FLAG);
    final RectF box=new RectF();final int slop;
    int selected,pressedAt=-1,near=-1;float pillX,pressK,liftK;Spring pill,press,lift;Listener listener;
    float downX,downY;boolean lifted,tracking;final Runnable liftLater=this::liftUp;
    TabBar(Context c,View source,String[] labels,String[] glyphs){
      super(c,source,-1);this.labels=labels;icons=new Icon[labels.length];slop=ViewConfiguration.get(c).getScaledTouchSlop();
      label=paint(c,10.5f,560,LABEL);labelOn=paint(c,10.5f,680,BLUE);label.setTextAlign(Paint.Align.CENTER);labelOn.setTextAlign(Paint.Align.CENTER);
      glyphP.setStrokeCap(Paint.Cap.ROUND);glyphP.setStrokeJoin(Paint.Join.ROUND);
      rimP.setStyle(Paint.Style.STROKE);shadowP.setColor(0x00000000);
      // Empty children: the accessibility tabs (TalkBack clicks them; touches go to the bar itself).
      LinearLayout row=new LinearLayout(c);row.setPadding(dp(c,4),dp(c,4),dp(c,4),dp(c,4));addView(row,new FrameLayout.LayoutParams(-1,-1));
      for(int i=0;i<labels.length;i++){final int k=i;icons[i]=new Icon(glyphs[i],LABEL);
        View item=new View(c);item.setContentDescription(labels[i]);
        item.setAccessibilityDelegate(new View.AccessibilityDelegate(){@Override public void onInitializeAccessibilityNodeInfo(View v,android.view.accessibility.AccessibilityNodeInfo n){super.onInitializeAccessibilityNodeInfo(v,n);n.setClassName("android.widget.Tab");n.setSelected(selected==k);}});
        item.setOnClickListener(v->choose(k));
        row.addView(item,new LinearLayout.LayoutParams(0,-1,1));}
      pill=new Spring(this,0,v->{pillX=v;invalidate();},0.002f).tune(REST);
      press=new Spring(this,0,v->{pressK=v;invalidate();},0.004f).tune(new float[]{0.22f,1f});
      lift=new Spring(this,0,v->{liftK=v;invalidate();},0.003f).tune(new float[]{0.32f,0.72f});
    }
    static final float[] REST={0.36f,0.78f},FOLLOW={0.16f,0.9f};
    void recolor(){invalidate();}
    void select(int i,boolean animate){selected=i;if(animate)pill.tune(REST).to(i);else pill.snap(i);invalidate();}
    void choose(int k){boolean again=selected==k;select(k,true);Haptics.tick(this);if(listener!=null)listener.tab(k,again);}

    float slotW(){return (getWidth()-2*dp(getContext(),4))/(float)labels.length;}
    int slotAt(float x){return Math.max(0,Math.min(labels.length-1,(int)((x-dp(getContext(),4))/Math.max(1,slotW()))));}
    /** The bubble's position for a finger at x: centred under it, rubber-banding past the first and last tab. */
    float pillFor(float x){float v=(x-dp(getContext(),4))/Math.max(1,slotW())-0.5f,max=labels.length-1;
      if(v<0)v=-rubber(-v);else if(v>max)v=max+rubber(v-max);return v;}
    static float rubber(float o){return (1-1/(o*0.55f+1))*0.6f;}

    @Override protected void onDetachedFromWindow(){
      removeCallbacks(liftLater);tracking=lifted=false;pressedAt=-1;
      lift.snapQuiet(0);press.snapQuiet(0);pill.snapQuiet(selected);
      super.onDetachedFromWindow();
    }
    void liftUp(){
      if(lifted||!tracking)return;lifted=true;near=selected;
      if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);
      Haptics.tick(this);lift.to(1);pill.tune(FOLLOW).to(pillFor(downX));
    }
    @Override public boolean onInterceptTouchEvent(MotionEvent e){return true;}
    @Override public boolean onTouchEvent(MotionEvent e){
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN:
          downX=e.getX();downY=e.getY();tracking=true;lifted=false;pressedAt=slotAt(downX);press.to(1);
          postDelayed(liftLater,ViewConfiguration.getLongPressTimeout()/2);return true;
        case MotionEvent.ACTION_MOVE:{
          if(!tracking)return true;float x=e.getX();
          if(!lifted&&Math.abs(x-downX)>slop){removeCallbacks(liftLater);liftUp();}
          if(lifted){pill.tune(FOLLOW).to(pillFor(x));int n=slotAt(x);if(n!=near){near=n;Haptics.tick(this);}}
          return true;}
        case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:{
          removeCallbacks(liftLater);press.to(0);
          if(!tracking)return true;tracking=false;
          boolean up=e.getActionMasked()==MotionEvent.ACTION_UP;
          if(lifted){lifted=false;lift.to(0);int k=slotAt(e.getX());
            if(up&&k!=selected)choose(k);else pill.tune(REST).to(selected);}
          else if(up&&Math.abs(e.getY()-downY)<getHeight()*1.5f)choose(slotAt(e.getX()));
          return true;}
      }
      return true;
    }

    @Override void drawUnder(Canvas c){
      int w=getWidth(),h=getHeight();if(w==0)return;Context x=getContext();float D=x.getResources().getDisplayMetrics().density;
      float pad=4*D,iw=slotW(),r=(h-2*pad)/2f;float k=Math.max(0,liftK);
      // The resting highlight: it becomes the bubble as the bubble lifts.
      float px=pad+pillX*iw;pillPaint.setColor(alpha(PILL,Math.max(0,1-k*1.6f)));c.drawRoundRect(px,pad,px+iw,h-pad,r,r,pillPaint);
      if(k<0.01f){drawItems(c,w,h,iw,pad);return;}
      // The bubble: a little wider than a tab, taller than the bar, so it stands out over its edges.
      float cx=px+iw/2f,cy=h/2f,bw=iw*(1+0.14f*k),bh=(h-2*pad)*(1+0.52f*k);
      box.set(cx-bw/2f,cy-bh/2f,cx+bw/2f,cy+bh/2f);bubble.reset();bubble.addRoundRect(box,bh/2f,bh/2f,Path.Direction.CW);
      // Soft shadow and the clear glass body.
      shadowP.setShadowLayer(14*D*k,0,4*D*k,Color.argb(Math.round((dark?110:60)*Math.min(1,k)),0,0,0));shadowP.setColor(Color.argb(Math.round(2*Math.min(1,k)),0,0,0));
      c.drawPath(bubble,shadowP);
      glassP.setColor(alpha(dark?0x1CFFFFFF:0x55FFFFFF,Math.min(1,k)));c.drawPath(bubble,glassP);
      if(!lens(c,w,h,iw,pad,cx,cy,bw,bh,k)){
        // Without the shader: the tabs under the bubble, gently enlarged.
        c.save();c.clipOutPath(bubble);drawItems(c,w,h,iw,pad);c.restore();
        c.save();c.clipPath(bubble);float m=1+0.1f*k;c.scale(m,m,cx,cy);drawItems(c,w,h,iw,pad);c.restore();
      }
      // Rim: a bright top edge, and the edges split into red and blue like light through a lens.
      float sw=Math.max(1,1.2f*D);rimP.setStrokeWidth(sw);int a=Math.round(255*Math.min(1,k));
      c.save();c.translate(-0.9f*D*k,0);rimP.setShader(null);rimP.setColor(Color.argb(a*40/255,255,70,90));c.drawPath(bubble,rimP);c.restore();
      c.save();c.translate(0.9f*D*k,0);rimP.setColor(Color.argb(a*40/255,70,150,255));c.drawPath(bubble,rimP);c.restore();
      rimP.setShader(new LinearGradient(0,box.top,0,box.bottom,new int[]{Color.argb(a*(dark?150:220)/255,255,255,255),Color.argb(a*30/255,255,255,255),Color.argb(a*90/255,255,255,255)},new float[]{0,0.55f,1},Shader.TileMode.CLAMP));
      c.drawPath(bubble,rimP);rimP.setShader(null);
    }
    // Liquid Glass: inside the bubble the tabs are magnified a little at the centre; toward the rim the glass bends
    // light from just outside it inward, with the colours separating slightly, like the edge of a lens.
    static final String LENS="uniform shader content;uniform float2 center;uniform float2 halfSize;uniform float radius;uniform float k;"
      +"float sdr(float2 p,float2 b,float r){float2 q=abs(p)-b+r;return length(max(q,0.0))+min(max(q.x,q.y),0.0)-r;}"
      +"half4 main(float2 p){float2 d=p-center;float sd=sdr(d,halfSize,radius);if(sd>0.0)return content.eval(p);"
      +"float t=clamp(-sd/(radius*0.8),0.0,1.0);float e=(1.0-t)*(1.0-t);float mag=1.0+0.14*k;"
      +"float s=mix(1.0/mag,1.0+0.3*k,e);float ca=0.055*k*e;"
      +"half4 r=content.eval(center+d*(s+ca));half4 g=content.eval(center+d*s);half4 b=content.eval(center+d*(s-ca));"
      +"return half4(r.r,g.g,b.b,max(max(r.a,g.a),b.a));}";
    final RenderNode lensNode=new RenderNode("tab-lens");Object lensShader;boolean lensFailed;
    boolean lens(Canvas c,int w,int h,float iw,float pad,float cx,float cy,float bw,float bh,float k){
      if(android.os.Build.VERSION.SDK_INT<33||lensFailed||!c.isHardwareAccelerated())return false;
      try{
        if(lensShader==null)lensShader=new RuntimeShader(LENS);RuntimeShader sh=(RuntimeShader)lensShader;
        int ov=Math.round(Math.max(0,(bh-h)/2f)+dp(getContext(),8));
        lensNode.setPosition(0,-ov,w,h+ov);RecordingCanvas rc=lensNode.beginRecording(w,h+2*ov);
        try{rc.translate(0,ov);drawItems(rc,w,h,iw,pad);}finally{lensNode.endRecording();}
        sh.setFloatUniform("center",cx,cy+ov);sh.setFloatUniform("halfSize",bw/2f,bh/2f);sh.setFloatUniform("radius",bh/2f);sh.setFloatUniform("k",Math.min(1.2f,k));
        lensNode.setRenderEffect(RenderEffect.createRuntimeShaderEffect(sh,"content"));
        c.drawRenderNode(lensNode);return true;
      }catch(Throwable t){lensFailed=true;return false;}
    }
    void drawItems(Canvas c,int w,int h,float iw,float pad){
      Context x=getContext();float icon=dp(x,25),gap=dp(x,3.5f);Paint.FontMetrics fm=label.getFontMetrics();float th=fm.descent-fm.ascent;
      float top=(h-(icon+gap+th))/2f;
      for(int i=0;i<labels.length;i++){
        float cx=pad+iw*(i+0.5f);
        // Colour follows the highlight as it slides, so a tab lights up as the highlight arrives under it.
        float on=Math.max(0,1-Math.abs(pillX-i));int col=mix(LABEL,BLUE,on);
        float s=i==pressedAt&&!lifted?1-0.06f*pressK:1;c.save();c.scale(s,s,cx,h/2f);
        glyphP.setColor(col);Icon.draw(c,icons[i].name,glyphP,glyph,1.9f,cx-icon/2f,top,icon);
        Paint p=on>0.5f?labelOn:label;p.setColor(col);c.drawText(labels[i],cx,top+icon+gap-fm.ascent,p);
        c.restore();
      }
    }
    static int mix(int a,int b,float t){t=Math.max(0,Math.min(1,t));return Color.argb(Math.round(Color.alpha(a)+(Color.alpha(b)-Color.alpha(a))*t),Math.round(Color.red(a)+(Color.red(b)-Color.red(a))*t),Math.round(Color.green(a)+(Color.green(b)-Color.green(a))*t),Math.round(Color.blue(a)+(Color.blue(b)-Color.blue(a))*t));}
  }

  /** Segmented control in a glass capsule (Years · Months · All Photos). */
  static final class Segments extends Glass {
    interface Listener{void segment(int index);}
    final String[] labels;final Paint text,sel,pillPaint=new Paint(Paint.ANTI_ALIAS_FLAG);int selected;float pillX;final Spring pill;Listener listener;
    Segments(Context c,View source,String[] labels){
      super(c,source,-1);this.labels=labels;text=paint(c,13,560,LABEL);sel=paint(c,13,680,LABEL);text.setTextAlign(Paint.Align.CENTER);sel.setTextAlign(Paint.Align.CENTER);
      pill=new Spring(this,0,v->{pillX=v;invalidate();},0.002f).tune(new float[]{0.34f,0.8f});setClickable(true);
      StringBuilder sb=new StringBuilder();for(String l:labels){if(sb.length()>0)sb.append(", ");sb.append(l);}setContentDescription("View: "+sb);
    }
    void select(int i,boolean animate){if(i==selected&&animate)return;selected=i;if(animate)pill.to(i);else pill.snap(i);invalidate();}
    @Override public boolean onTouchEvent(MotionEvent e){
      if(e.getActionMasked()==MotionEvent.ACTION_UP){float pad=dp(getContext(),3);int i=(int)((e.getX()-pad)/((getWidth()-2*pad)/labels.length));i=Math.max(0,Math.min(labels.length-1,i));
        if(i!=selected){select(i,true);Haptics.tick(this);if(listener!=null)listener.segment(i);}}
      return true;
    }
    @Override void drawUnder(Canvas c){
      int w=getWidth(),h=getHeight();if(w==0)return;
      float pad=dp(getContext(),3),iw=(w-2*pad)/labels.length;pillPaint.setColor(dark?0x38FFFFFF:0xFFFFFFFF);
      float x=pad+pillX*iw;c.drawRoundRect(x,pad,x+iw,h-pad,(h-2*pad)/2f,(h-2*pad)/2f,pillPaint);
      if(!dark){pillPaint.setColor(0x0F000000);pillPaint.setStyle(Paint.Style.STROKE);pillPaint.setStrokeWidth(1);c.drawRoundRect(x,pad,x+iw,h-pad,(h-2*pad)/2f,(h-2*pad)/2f,pillPaint);pillPaint.setStyle(Paint.Style.FILL);}
      text.setColor(LABEL);sel.setColor(LABEL);float base=h/2f-(text.ascent()+text.descent())/2f;
      for(int i=0;i<labels.length;i++)c.drawText(labels[i],pad+iw*(i+0.5f),base,i==selected?sel:text);
    }
  }

  // ------------------------------------------------------------------------------------------------------------
  /**
   * A card sheet from the bottom with a grabber; it wraps its content up to 62% of the screen, scrolls beyond that, and
   * drags down to dismiss with velocity. `progress` reports 0..1 so the screen behind can respond.
   */
  static final class Sheet extends FrameLayout {
    interface Progress{void at(float p);}
    final View scrim;final LinearLayout panel,body;final BounceScroll scroll;final Spring prog;Progress progress;Runnable onClosed;
    boolean closing,dragging;float downY,startP;VelocityTracker vt;int insetBottom;final float d;
    Sheet(Context c,String title){
      super(c);d=c.getResources().getDisplayMetrics().density;setClickable(true);
      scrim=new View(c);scrim.setOnClickListener(v->close());addView(scrim,new LayoutParams(-1,-1));
      panel=new LinearLayout(c){@Override protected void onMeasure(int w,int h){int max=(int)(((View)getParent()).getHeight()*0.62f);if(max<=0)max=MeasureSpec.getSize(h);super.onMeasure(w,MeasureSpec.makeMeasureSpec(max,MeasureSpec.AT_MOST));}};
      panel.setOrientation(LinearLayout.VERTICAL);
      final float rad=24*d;panel.setBackground(new android.graphics.drawable.GradientDrawable(){{setColor(dark?0xFF1C1C1E:0xFFF2F2F7);setCornerRadii(new float[]{rad,rad,rad,rad,0,0,0,0});}});
      panel.setClipToOutline(true);panel.setElevation(12*d);
      View grab=new View(c);grab.setBackground(new android.graphics.drawable.GradientDrawable(){{setColor(dark?0x66FFFFFF:0x403C3C43);setCornerRadius(3*d);}});
      LinearLayout.LayoutParams gl=new LinearLayout.LayoutParams(Math.round(36*d),Math.round(5*d));gl.gravity=Gravity.CENTER_HORIZONTAL;gl.topMargin=Math.round(6*d);panel.addView(grab,gl);
      if(title!=null&&!title.isEmpty()){TextView t=Glint.text(c,title,17,660,LABEL);t.setGravity(Gravity.CENTER);t.setPadding(0,Math.round(10*d),0,Math.round(4*d));panel.addView(t);}
      scroll=new BounceScroll(c);scroll.setVerticalScrollBarEnabled(false);body=new LinearLayout(c);body.setOrientation(LinearLayout.VERTICAL);scroll.addView(body);
      panel.addView(scroll,new LinearLayout.LayoutParams(-1,-2));
      addView(panel,new LayoutParams(-1,-2,Gravity.BOTTOM));
      prog=new Spring(this,0,this::apply,0.0015f).tune(new float[]{0.44f,0.88f});
    }
    void insets(int bottom){insetBottom=bottom;body.setPadding(0,0,0,bottom+Math.round(20*d));}
    void apply(float p){float h=Math.max(1,panel.getHeight()>0?panel.getHeight():getHeight()*0.5f);panel.setTranslationY((1-p)*(h+20*d));scrim.setBackgroundColor(Color.argb((int)(70*Math.max(0,Math.min(1,p))),0,0,0));if(progress!=null)progress.at(Math.max(0,p));}
    void open(ViewGroup host){host.addView(this,new LayoutParams(-1,-1));panel.setTranslationY(Math.max(1,host.getHeight()));if(!StudioMotion.enabled(getContext())){post(()->prog.snap(1));return;}post(()->{apply(0);prog.to(1);});}
    void close(){if(closing)return;closing=true;prog.tune(new float[]{0.34f,1f}).to(0,()->{ViewGroup p=(ViewGroup)getParent();if(p!=null)p.removeView(this);if(progress!=null)progress.at(0);if(onClosed!=null)onClosed.run();});}
    @Override public boolean onInterceptTouchEvent(MotionEvent e){
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN:downY=e.getRawY();dragging=false;if(vt!=null)vt.recycle();vt=VelocityTracker.obtain();vt.addMovement(e);return false;
        case MotionEvent.ACTION_MOVE:{if(vt!=null)vt.addMovement(e);float dy=e.getRawY()-downY;
          if(dy>ViewConfiguration.get(getContext()).getScaledTouchSlop()&&!scroll.canScrollVertically(-1)&&e.getY()>panel.getTop()+panel.getTranslationY()){dragging=true;downY=e.getRawY();prog.stop();startP=prog.value;return true;}return false;}
      }
      return false;
    }
    @Override public boolean onTouchEvent(MotionEvent e){
      if(!dragging)return super.onTouchEvent(e);if(vt!=null)vt.addMovement(e);float h=Math.max(1,panel.getHeight());
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_MOVE:{float np=startP-(e.getRawY()-downY)/h;if(np>1)np=1+(np-1)*0.12f;prog.snapQuiet(np);return true;}
        case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:{vt.computeCurrentVelocity(1000);float v=vt.getYVelocity();dragging=false;
          if(v>800*d||prog.value<0.6f){prog.velocity=-v/h;close();}else prog.tune(new float[]{0.4f,0.9f}).fling(1,-v/h,null);return true;}
      }
      return true;
    }
  }

  /** A grouped inset card for rows. */
  static LinearLayout card(Context c){LinearLayout g=new LinearLayout(c);g.setOrientation(LinearLayout.VERTICAL);
    g.setBackground(new android.graphics.drawable.GradientDrawable(){{setColor(dark?0xFF2C2C2E:0xFFFFFFFF);setCornerRadius(dp(c,16));}});g.setClipToOutline(true);
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.leftMargin=lp.rightMargin=dp(c,16);lp.topMargin=dp(c,12);g.setLayoutParams(lp);return g;}
  static View hairline(Context c,int insetDp){View v=new View(c);v.setBackgroundColor(SEP);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,Math.max(1,Math.round(c.getResources().getDisplayMetrics().density*0.33f)));lp.leftMargin=dp(c,insetDp);v.setLayoutParams(lp);return v;}
}
