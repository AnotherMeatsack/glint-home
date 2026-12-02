package dev.glint.launcher;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;

/**
 * Clock's shared look: iPhone system colours for light and dark, drawn glyphs, the switch, the ringed round buttons,
 * grouped rows, blurred bars, a popup menu and swipe-to-delete rows.
 */
final class ClockUi {
  private ClockUi(){}

  /** iOS semantic colours for the current appearance. */
  static final class Pal {
    final boolean dark;
    final int bg,grouped,cell,cell2,label,label2,label3,sep,fill,fill2,orange,green,red,blue,bar,hair,band,switchOff,knob;
    Pal(boolean dark){
      this.dark=dark;
      if(dark){
        bg=0xFF000000;grouped=0xFF000000;cell=0xFF1C1C1E;cell2=0xFF2C2C2E;label=0xFFFFFFFF;label2=0x99EBEBF5;label3=0x4DEBEBF5;sep=0xFF38383A;
        fill=0x3D767680;fill2=0x5C787880;orange=0xFFFF9F0A;green=0xFF30D158;red=0xFFFF453A;blue=0xFF0A84FF;bar=0xB8161618;hair=0x33FFFFFF;band=0x24FFFFFF;switchOff=0xFF39393D;knob=0xFFFFFFFF;
      }else{
        bg=0xFFFFFFFF;grouped=0xFFF2F2F7;cell=0xFFFFFFFF;cell2=0xFFE5E5EA;label=0xFF000000;label2=0x993C3C43;label3=0x4D3C3C43;sep=0xFFC6C6C8;
        fill=0x1F767680;fill2=0x33787880;orange=0xFFFF9500;green=0xFF34C759;red=0xFFFF3B30;blue=0xFF007AFF;bar=0xC8F9F9F9;hair=0x33000000;band=0x14000000;switchOff=0xFFE9E9EA;knob=0xFFFFFFFF;
      }
    }
  }
  static boolean dark(Context c){return (c.getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;}
  static Pal pal(Context c){return new Pal(dark(c));}

  static int dp(Context c,float v){return Math.round(v*c.getResources().getDisplayMetrics().density);}
  static float sp(Context c,float v){return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,v,c.getResources().getDisplayMetrics());}
  static int alpha(int color,float a){return (color&0x00FFFFFF)|(Math.round(Color.alpha(color)*Math.max(0,Math.min(1,a)))<<24);}
  static int mix(int a,int b,float t){t=Math.max(0,Math.min(1,t));return Color.argb(Math.round(Color.alpha(a)+(Color.alpha(b)-Color.alpha(a))*t),Math.round(Color.red(a)+(Color.red(b)-Color.red(a))*t),Math.round(Color.green(a)+(Color.green(b)-Color.green(a))*t),Math.round(Color.blue(a)+(Color.blue(b)-Color.blue(a))*t));}

  static TextView text(Context c,String s,float sp,int weight,int color){return Glint.text(c,s,sp,weight,color);}
  static Paint paint(Context c,float sizeSp,int weight,int color){
    Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.SUBPIXEL_TEXT_FLAG);p.setTypeface(Glint.inter(c));p.setTextSize(sp(c,sizeSp));p.setColor(color);
    try{p.setFontVariationSettings(Glint.axes(sizeSp,weight));}catch(Exception ignored){}
    p.setFontFeatureSettings("'tnum', 'kern'");p.setLetterSpacing(sizeSp>=28?-0.02f:-0.004f);return p;
  }
  static GradientDrawable round(int color,float radiusPx){GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(radiusPx);return g;}

  /** Bar buttons dim while touched and fade back, as on iPhone. */
  static void pressFade(View v){
    v.setOnTouchListener((view,e)->{
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN:view.animate().cancel();view.setAlpha(0.3f);break;
        case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:view.animate().alpha(view.isEnabled()?1f:0.35f).setDuration(240).start();break;
      }
      return false;
    });
  }
  static TextView barText(Context c,String s,int color,boolean bold,Runnable run){
    TextView t=text(c,s,17,bold?620:430,color);t.setGravity(Gravity.CENTER_VERTICAL);int p=dp(c,8);t.setPadding(p,0,p,0);t.setMinHeight(dp(c,44));
    t.setContentDescription(s);t.setOnClickListener(v->{if(run!=null)run.run();});pressFade(t);return t;
  }
  /** iOS 26 bar button: a glyph in a round glass chip. */
  static ImageView barGlyph(Context c,Pal p,String glyph,String description,Runnable run){
    ImageView v=new ImageView(c);Glyph g=new Glyph(glyph,p.label);g.weight=2f;v.setImageDrawable(g);int pad=dp(c,10);v.setPadding(pad,pad,pad,pad);
    v.setBackground(round(p.fill,dp(c,22)));v.setContentDescription(description);v.setOnClickListener(x->{if(run!=null)run.run();});pressFade(v);return v;
  }
  static TextView barChip(Context c,Pal p,String s,Runnable run){
    TextView t=text(c,s,17,560,p.label);t.setGravity(Gravity.CENTER);int pad=dp(c,16);t.setPadding(pad,0,pad,0);t.setMinHeight(dp(c,44));
    t.setBackground(round(p.fill,dp(c,22)));t.setContentDescription(s);t.setOnClickListener(v->{if(run!=null)run.run();});pressFade(t);return t;
  }

  // ------------------------------------------------------------------------------------------------------------
  /** Line glyphs on a 24-unit grid. */
  static final class Glyph extends Drawable {
    final String name;final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);final Path path=new Path();float weight=1.8f;int knock=0;
    Glyph(String name,int color){this.name=name;p.setColor(color);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);}
    Glyph color(int c){p.setColor(c);invalidateSelf();return this;}
    @Override public void draw(Canvas c){
      Rect b=getBounds();float s=Math.min(b.width(),b.height())/24f;c.save();c.translate(b.left+(b.width()-24*s)/2f,b.top+(b.height()-24*s)/2f);c.scale(s,s);
      drawGlyph(c,name,p,path,weight,knock);c.restore();
    }
    @Override public void setAlpha(int a){p.setAlpha(a);}
    @Override public void setColorFilter(ColorFilter f){p.setColorFilter(f);}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    @Override public int getIntrinsicWidth(){return 72;}
    @Override public int getIntrinsicHeight(){return 72;}
  }

  static void drawGlyph(Canvas c,String name,Paint p,Path path,float weight,int knock){
    p.setStrokeWidth(weight);p.setStyle(Paint.Style.STROKE);path.reset();int col=p.getColor();
    switch(name){
      case "globe":c.drawCircle(12,12,9,p);c.drawOval(7.6f,3,16.4f,21,p);c.drawLine(3,12,21,12,p);path.moveTo(4.6f,7.5f);path.quadTo(12,9.6f,19.4f,7.5f);path.moveTo(4.6f,16.5f);path.quadTo(12,14.4f,19.4f,16.5f);c.drawPath(path,p);break;
      case "globe.fill":p.setStyle(Paint.Style.FILL);c.drawCircle(12,12,9.6f,p);p.setStyle(Paint.Style.STROKE);p.setColor(knock);p.setStrokeWidth(1.5f);c.drawOval(7.8f,2.6f,16.2f,21.4f,p);c.drawLine(2.5f,12,21.5f,12,p);path.moveTo(4.4f,7.4f);path.quadTo(12,9.6f,19.6f,7.4f);path.moveTo(4.4f,16.6f);path.quadTo(12,14.4f,19.6f,16.6f);c.drawPath(path,p);p.setColor(col);break;
      case "alarm":case "alarm.fill":{
        boolean f=name.endsWith("fill");
        if(f){p.setStyle(Paint.Style.FILL);c.drawCircle(12,13,8,p);p.setStyle(Paint.Style.STROKE);}else c.drawCircle(12,13,7.6f,p);
        path.moveTo(3.4f,6.6f);path.quadTo(4.4f,3.6f,7.4f,3.2f);path.moveTo(20.6f,6.6f);path.quadTo(19.6f,3.6f,16.6f,3.2f);c.drawPath(path,p);
        c.drawLine(6.6f,19,5.2f,21,p);c.drawLine(17.4f,19,18.8f,21,p);
        if(f){p.setColor(knock);p.setStrokeWidth(1.7f);}
        c.drawLine(12,13,12,9,p);c.drawLine(12,13,14.8f,14.6f,p);p.setColor(col);break;}
      case "stopwatch":case "stopwatch.fill":{
        boolean f=name.endsWith("fill");
        if(f){p.setStyle(Paint.Style.FILL);c.drawCircle(12,13.5f,8,p);p.setStyle(Paint.Style.STROKE);}else c.drawCircle(12,13.5f,7.6f,p);
        c.drawLine(10,3,14,3,p);c.drawLine(12,3,12,5.6f,p);c.drawLine(18.2f,6.2f,19.6f,4.8f,p);
        if(f){p.setColor(knock);p.setStrokeWidth(1.7f);}
        c.drawLine(12,13.5f,12,9.2f,p);p.setColor(col);break;}
      case "timer":case "timer.fill":{
        boolean f=name.endsWith("fill");
        if(f){p.setStyle(Paint.Style.FILL);c.drawCircle(12,12,9.2f,p);p.setStyle(Paint.Style.STROKE);p.setColor(knock);p.setStrokeWidth(1.7f);}
        else{path.addArc(3,3,21,21,-80,340);c.drawPath(path,p);}
        c.drawLine(12,12,8,8,p);if(!f)c.drawLine(12,3,12,6,p);else{c.drawLine(12,4.4f,12,6.2f,p);}
        p.setColor(col);break;}
      case "plus":c.drawLine(12,5,12,19,p);c.drawLine(5,12,19,12,p);break;
      case "minus":c.drawLine(5.5f,12,18.5f,12,p);break;
      case "ellipsis":p.setStyle(Paint.Style.FILL);c.drawCircle(5.5f,12,1.8f,p);c.drawCircle(12,12,1.8f,p);c.drawCircle(18.5f,12,1.8f,p);break;
      case "chevron.right":path.moveTo(9,5);path.lineTo(16,12);path.lineTo(9,19);c.drawPath(path,p);break;
      case "chevron.left":path.moveTo(15,4.5f);path.lineTo(7.5f,12);path.lineTo(15,19.5f);c.drawPath(path,p);break;
      case "check":path.moveTo(5,12.5f);path.lineTo(10,17.5f);path.lineTo(19.5f,6.5f);c.drawPath(path,p);break;
      case "close":c.drawLine(6.5f,6.5f,17.5f,17.5f,p);c.drawLine(17.5f,6.5f,6.5f,17.5f,p);break;
      case "search":c.drawCircle(10.5f,10.5f,6.5f,p);c.drawLine(15.4f,15.4f,20.2f,20.2f,p);break;
      case "bell":case "bell.fill":path.moveTo(6,16.5f);path.lineTo(6,11);path.cubicTo(6,7.5f,8.5f,5,12,5);path.cubicTo(15.5f,5,18,7.5f,18,11);path.lineTo(18,16.5f);path.lineTo(19.5f,18);path.lineTo(4.5f,18);path.close();
        if(name.endsWith("fill"))p.setStyle(Paint.Style.FILL);c.drawPath(path,p);p.setStyle(Paint.Style.STROKE);c.drawLine(10.5f,20.6f,13.5f,20.6f,p);c.drawLine(12,3.2f,12,5,p);break;
      case "play":p.setStyle(Paint.Style.FILL);path.moveTo(8,5.5f);path.lineTo(18.5f,12);path.lineTo(8,18.5f);path.close();c.drawPath(path,p);break;
      case "pause":p.setStyle(Paint.Style.FILL);c.drawRoundRect(6.5f,5.5f,10,18.5f,1.3f,1.3f,p);c.drawRoundRect(14,5.5f,17.5f,18.5f,1.3f,1.3f,p);break;
      case "minus.circle":p.setStyle(Paint.Style.FILL);c.drawCircle(12,12,10,p);p.setColor(knock);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2.4f);c.drawLine(7.5f,12,16.5f,12,p);p.setColor(col);break;
      case "list":for(int i=0;i<3;i++){c.drawLine(8.5f,6.5f+i*5.5f,20,6.5f+i*5.5f,p);}p.setStyle(Paint.Style.FILL);for(int i=0;i<3;i++)c.drawCircle(4.5f,6.5f+i*5.5f,1.3f,p);break;
      case "clock":c.drawCircle(12,12,9,p);c.drawLine(12,12,12,7,p);c.drawLine(12,12,15.5f,13.8f,p);break;
      case "moon":path.moveTo(15.5f,3.5f);path.cubicTo(9,4,6,10,8.5f,15);path.cubicTo(10.5f,19,15.5f,20.8f,20,18.5f);path.cubicTo(13,18,9.5f,10,15.5f,3.5f);path.close();c.drawPath(path,p);break;
      case "reorder":c.drawLine(5,8.5f,19,8.5f,p);c.drawLine(5,12,19,12,p);c.drawLine(5,15.5f,19,15.5f,p);break;
      default:c.drawCircle(12,12,7,p);
    }
  }

  static Bitmap glyphBitmap(Context c,String name,int sizeDp){
    int s=Math.max(24,dp(c,sizeDp));Bitmap b=Bitmap.createBitmap(s,s,Bitmap.Config.ARGB_8888);Canvas cv=new Canvas(b);
    Glyph g=new Glyph(name,Color.WHITE);g.weight=2.2f;g.setBounds(0,0,s,s);g.draw(cv);return b;
  }

  // ------------------------------------------------------------------------------------------------------------
  /** iOS switch: a green capsule with a white knob that springs across. */
  static final class Switch extends View {
    interface Listener{void changed(boolean on);}
    final Pal p;boolean on;float t;final Spring s;Listener listener;final Paint track=new Paint(Paint.ANTI_ALIAS_FLAG),knob=new Paint(Paint.ANTI_ALIAS_FLAG),shadow=new Paint(Paint.ANTI_ALIAS_FLAG);float press;final Spring ps;
    Switch(Context c,Pal p,boolean on){
      super(c);this.p=p;this.on=on;t=on?1:0;
      s=new Spring(this,t,v->{t=v;invalidate();},0.002f).tune(new float[]{0.32f,0.78f});
      ps=new Spring(this,0,v->{press=v;invalidate();},0.002f).tune(Spring.SNAPPY);
      knob.setColor(p.knob);shadow.setColor(0x26000000);setClickable(true);setFocusable(true);
      setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);describe();
    }
    void describe(){setContentDescription(on?"On":"Off");setStateDescription(on?"On":"Off");}
    @Override public CharSequence getAccessibilityClassName(){return android.widget.Switch.class.getName();}
    void set(boolean v,boolean animate){on=v;describe();if(animate)s.to(v?1:0);else{s.snapQuiet(v?1:0);}invalidate();}
    @Override protected void onMeasure(int w,int h){setMeasuredDimension(dp(getContext(),51)+getPaddingLeft()+getPaddingRight(),dp(getContext(),31)+getPaddingTop()+getPaddingBottom());}
    @Override protected void onDraw(Canvas c){
      float d=getResources().getDisplayMetrics().density;float l=getPaddingLeft(),tp=getPaddingTop(),w=51*d,h=31*d;
      track.setColor(mix(p.switchOff,p.green,t));c.drawRoundRect(l,tp,l+w,tp+h,h/2,h/2,track);
      float r=13.5f*d,kw=r*2+press*7*d;float x=l+2*d+(w-4*d-kw)*t;
      c.drawRoundRect(x,tp+2*d+0.8f*d,x+kw,tp+h-2*d+0.8f*d,r,r,shadow);
      c.drawRoundRect(x,tp+2*d,x+kw,tp+h-2*d,r,r,knob);
    }
    @Override public boolean onTouchEvent(MotionEvent e){
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN:ps.to(1);return true;
        case MotionEvent.ACTION_UP:ps.to(0);if(e.getX()>=-dp(getContext(),20)&&e.getX()<=getWidth()+dp(getContext(),20)){performClick();}return true;
        case MotionEvent.ACTION_CANCEL:ps.to(0);return true;
      }
      return true;
    }
    @Override public boolean performClick(){super.performClick();set(!on,true);Haptics.tick(this);if(listener!=null)listener.changed(on);return true;}
  }

  // ------------------------------------------------------------------------------------------------------------
  /** Stopwatch/timer button: a tinted disc with a thin ring around it, as on iPhone. */
  static final class RoundButton extends View {
    final Pal p;String label;int tint,fill;final Paint disc=new Paint(Paint.ANTI_ALIAS_FLAG),ring=new Paint(Paint.ANTI_ALIAS_FLAG),txt;float hi;final Spring hs;
    RoundButton(Context c,Pal p,String label){
      super(c);this.p=p;this.label=label;txt=paint(c,17,500,p.label);txt.setTextAlign(Paint.Align.CENTER);txt.setFontFeatureSettings("'kern'");
      ring.setStyle(Paint.Style.STROKE);ring.setStrokeWidth(dp(c,2));
      hs=new Spring(this,0,v->{hi=v;invalidate();},0.003f).tune(new float[]{0.4f,1f});
      setClickable(true);setFocusable(true);style(label,p.label,p.fill2);
    }
    void style(String l,int textColor,int fillColor){label=l;tint=textColor;fill=fillColor;setContentDescription(l);invalidate();}
    @Override protected void onMeasure(int w,int h){int s=dp(getContext(),82);setMeasuredDimension(s,s);}
    @Override protected void onDraw(Canvas c){
      float cx=getWidth()/2f,cy=getHeight()/2f,r=Math.min(cx,cy);float a=isEnabled()?1:0.5f;
      int f=mix(fill,p.dark?0xFFFFFFFF:0xFF000000,hi*0.12f);
      disc.setColor(alpha(f,Color.alpha(f)/255f*a));ring.setColor(alpha(f,Color.alpha(f)/255f*a));
      c.drawCircle(cx,cy,r-dp(getContext(),4.5f),disc);c.drawCircle(cx,cy,r-dp(getContext(),1.2f),ring);
      txt.setColor(alpha(tint,a));float size=Math.min(sp(getContext(),17),r*0.42f);txt.setTextSize(size);
      c.drawText(label,cx,cy-(txt.descent()+txt.ascent())/2,txt);
    }
    @Override public boolean onTouchEvent(MotionEvent e){
      if(!isEnabled())return false;
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN:hs.snapQuiet(1);return true;
        case MotionEvent.ACTION_UP:hs.to(0);if(e.getX()>=0&&e.getY()>=0&&e.getX()<=getWidth()&&e.getY()<=getHeight())performClick();return true;
        case MotionEvent.ACTION_CANCEL:hs.to(0);return true;
      }
      return true;
    }
    @Override public boolean performClick(){Haptics.tick(this);return super.performClick();}
    @Override public void setEnabled(boolean e){super.setEnabled(e);invalidate();}
  }

  // ------------------------------------------------------------------------------------------------------------
  /** A blurred translucent bar: the view behind it (source) is redrawn blurred under a tint, like UINavigationBar. */
  static class BlurBar extends FrameLayout {
    View source;final RenderNode node=new RenderNode("clock-bar");float material=1f;final Paint tint=new Paint(),hair=new Paint();final boolean hairTop;int base,tintColor,hairColor;
    BlurBar(Context c,Pal p,View source,boolean hairTop){
      super(c);this.source=source;this.hairTop=hairTop;base=p.bg;setWillNotDraw(false);
      float r=dp(c,24);node.setRenderEffect(RenderEffect.createBlurEffect(r,r,Shader.TileMode.CLAMP));
      tintColor=p.bar;hairColor=p.hair;setClickable(true);
    }
    void material(float m){m=Math.max(0,Math.min(1,m));if(Math.abs(m-material)>0.004f){material=m;invalidate();}}
    @Override protected void dispatchDraw(Canvas c){
      int w=getWidth(),h=getHeight();
      if(material>0.01f){
        if(source!=null&&c.isHardwareAccelerated()&&source.getWidth()>0&&w>0&&h>0){
          int[] a=new int[2],b=new int[2];getLocationInWindow(a);source.getLocationInWindow(b);
          node.setPosition(0,0,w,h);RecordingCanvas rc=node.beginRecording(w,h);
          try{rc.drawColor(base);rc.translate(b[0]-a[0],b[1]-a[1]);source.draw(rc);}finally{node.endRecording();}
          node.setAlpha(material);c.drawRenderNode(node);
        }
        int ta=Color.alpha(tintColor);tint.setColor(tintColor);tint.setAlpha((int)(ta*material));c.drawRect(0,0,w,h,tint);
        hair.setColor(hairColor);hair.setAlpha((int)(Color.alpha(hairColor)*material));float th=Math.max(1,getResources().getDisplayMetrics().density*0.33f);
        if(hairTop)c.drawRect(0,0,w,th,hair);else c.drawRect(0,h-th,w,h,hair);
      }
      super.dispatchDraw(c);
    }
  }

  // ------------------------------------------------------------------------------------------------------------
  /** Grouped inset list: a rounded card of rows with inset separators. */
  static LinearLayout group(Context c,Pal p){
    LinearLayout g=new LinearLayout(c);g.setOrientation(LinearLayout.VERTICAL);g.setBackground(round(p.cell,dp(c,12)));g.setClipToOutline(true);
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.leftMargin=lp.rightMargin=dp(c,16);g.setLayoutParams(lp);return g;
  }
  static void addRow(Context c,Pal p,LinearLayout group,View row){
    if(group.getChildCount()>0){View sep=new View(c);sep.setBackgroundColor(p.sep);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,Math.max(1,Math.round(c.getResources().getDisplayMetrics().density*0.33f)));lp.leftMargin=dp(c,16);group.addView(sep,lp);}
    group.addView(row);
  }
  /** A tappable row: title, optional value on the right, optional chevron. */
  static LinearLayout row(Context c,Pal p,String title,String value,boolean chevron,Runnable tap){
    LinearLayout r=new LinearLayout(c);r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(dp(c,16),0,dp(c,12),0);r.setMinimumHeight(dp(c,48));
    TextView t=text(c,title,17,430,p.label);t.setSingleLine();r.addView(t,new LinearLayout.LayoutParams(-2,-2));
    TextView v=text(c,value==null?"":value,17,430,p.label2);v.setSingleLine();v.setEllipsize(TextUtils.TruncateAt.END);v.setGravity(Gravity.END);v.setTag("value");
    LinearLayout.LayoutParams vl=new LinearLayout.LayoutParams(0,-2,1);vl.leftMargin=dp(c,12);r.addView(v,vl);
    if(chevron){ImageView ch=new ImageView(c);Glyph g=new Glyph("chevron.right",p.label3);g.weight=2.4f;ch.setImageDrawable(g);LinearLayout.LayoutParams cl=new LinearLayout.LayoutParams(dp(c,14),dp(c,14));cl.leftMargin=dp(c,6);r.addView(ch,cl);}
    if(tap!=null){r.setOnClickListener(x->tap.run());r.setBackground(pressable(p));}
    return r;
  }
  static TextView rowValue(View row){return (TextView)row.findViewWithTag("value");}
  /** Grey highlight while pressed that fades out, like a table cell. */
  static Drawable pressable(Pal p){
    android.graphics.drawable.StateListDrawable s=new android.graphics.drawable.StateListDrawable();
    s.addState(new int[]{android.R.attr.state_pressed},new android.graphics.drawable.ColorDrawable(p.dark?0xFF3A3A3C:0xFFD1D1D6));
    s.addState(new int[]{},new android.graphics.drawable.ColorDrawable(0));s.setExitFadeDuration(260);return s;
  }
  static TextView header(Context c,Pal p,String s){
    TextView t=text(c,s,13,430,p.label2);t.setPadding(dp(c,32),dp(c,22),dp(c,32),dp(c,7));t.setAllCaps(false);return t;
  }
  static View hairline(Context c,Pal p,int leftDp){
    View v=new View(c);v.setBackgroundColor(p.sep);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,Math.max(1,Math.round(c.getResources().getDisplayMetrics().density*0.33f)));lp.leftMargin=dp(c,leftDp);v.setLayoutParams(lp);return v;
  }

  // ------------------------------------------------------------------------------------------------------------
  /** Row that slides left to show a red Delete action; a long swipe deletes straight away. */
  static final class SwipeRow extends FrameLayout {
    static SwipeRow open;
    final Pal p;final View front;final TextView del;Runnable onDelete;float downX,downY,startX;boolean dragging,blocked;final Spring s;VelocityTracker vt;float x;boolean enabled=true;
    SwipeRow(Context c,Pal p,View front,Runnable onDelete){
      super(c);this.p=p;this.front=front;this.onDelete=onDelete;
      del=text(c,"Delete",17,500,0xFFFFFFFF);del.setGravity(Gravity.CENTER);del.setBackgroundColor(p.red);del.setContentDescription("Delete");
      del.setOnClickListener(v->delete());
      addView(del,new LayoutParams(-1,-1));addView(front,new LayoutParams(-1,-2));
      front.setBackgroundColor(p.bg);del.setVisibility(INVISIBLE);
      s=new Spring(this,0,this::place,0.3f).tune(new float[]{0.36f,1f});
    }
    int actionW(){return dp(getContext(),88);}
    void place(float v){x=v;front.setTranslationX(v);del.setVisibility(v<-0.5f?VISIBLE:INVISIBLE);
      float w=getWidth();float shown=Math.max(0,-v);
      del.setTranslationX(w-shown);del.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
      float tw=del.getPaint().measureText("Delete");
      int pad=shown>w*0.6f?dp(getContext(),24):Math.round(Math.max(0,(Math.max(shown,actionW())-tw)/2f));
      if(del.getPaddingLeft()!=pad)del.setPadding(pad,0,0,0);
    }
    void reveal(){if(open!=null&&open!=this)open.close();open=this;s.to(-actionW());}
    void close(){if(open==this)open=null;s.to(0);}
    void delete(){
      if(open==this)open=null;Haptics.confirm(this);
      s.tune(new float[]{0.3f,1f}).to(-getWidth(),()->{
        final int h0=getHeight();android.animation.ValueAnimator va=android.animation.ValueAnimator.ofFloat(1,0);va.setDuration(220);
        va.addUpdateListener(an->{ViewGroup.LayoutParams lp=getLayoutParams();lp.height=Math.max(1,Math.round(h0*(float)an.getAnimatedValue()));setLayoutParams(lp);});
        va.addListener(new android.animation.AnimatorListenerAdapter(){@Override public void onAnimationEnd(android.animation.Animator a){if(onDelete!=null)onDelete.run();}});va.start();
      });
    }
    @Override public boolean onInterceptTouchEvent(MotionEvent e){
      if(!enabled)return false;
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN:downX=e.getX();downY=e.getY();startX=x;dragging=false;blocked=false;if(vt!=null)vt.recycle();vt=VelocityTracker.obtain();vt.addMovement(e);
          if(open!=null&&open!=this){open.close();}
          return false;
        case MotionEvent.ACTION_MOVE:{
          if(vt!=null)vt.addMovement(e);if(blocked)return false;float dx=e.getX()-downX,dy=e.getY()-downY;int slop=ViewConfiguration.get(getContext()).getScaledTouchSlop();
          if(Math.abs(dy)>slop&&Math.abs(dy)>Math.abs(dx)){blocked=true;return false;}
          if(Math.abs(dx)>slop&&Math.abs(dx)>Math.abs(dy)*1.2f&&(dx<0||x<0)){dragging=true;downX=e.getX();startX=x;getParent().requestDisallowInterceptTouchEvent(true);s.stop();return true;}
          return false;}
      }
      return false;
    }
    @Override public boolean onTouchEvent(MotionEvent e){
      if(!dragging){if(e.getActionMasked()==MotionEvent.ACTION_DOWN)return enabled;if(enabled&&e.getActionMasked()==MotionEvent.ACTION_MOVE){onInterceptTouchEvent(e);}return dragging||enabled;}
      if(vt!=null)vt.addMovement(e);
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_MOVE:{float v=startX+(e.getX()-downX);if(v>0)v=v*0.2f;s.snapQuiet(v);return true;}
        case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:{
          dragging=false;float vx=0;if(vt!=null){vt.computeCurrentVelocity(1000);vx=vt.getXVelocity();}
          float w=getWidth();
          if(-x>w*0.6f&&e.getActionMasked()==MotionEvent.ACTION_UP){delete();return true;}
          if(vx<-600*getResources().getDisplayMetrics().density||(-x>actionW()*0.5f&&vx<300*getResources().getDisplayMetrics().density)){if(open!=null&&open!=this)open.close();open=this;s.velocity=vx;s.to(-actionW());}
          else close();
          return true;}
      }
      return true;
    }
  }

  // ------------------------------------------------------------------------------------------------------------
  /** A popup menu that springs out of its anchor; tapping outside dismisses. */
  static final class Menu extends FrameLayout {
    static final class Item{final String title;final Runnable run;final boolean checked;Item(String t,boolean checked,Runnable r){title=t;run=r;this.checked=checked;}}
    final LinearLayout panel;final FrameLayout host;
    Menu(Context c,Pal p,FrameLayout host,ArrayList<Item> items){
      super(c);this.host=host;setClickable(true);setOnClickListener(v->dismiss());
      panel=new LinearLayout(c);panel.setOrientation(LinearLayout.VERTICAL);panel.setBackground(round(p.dark?0xF22C2C2E:0xF7F2F2F7,dp(c,16)));panel.setClipToOutline(true);panel.setElevation(dp(c,18));
      for(int i=0;i<items.size();i++){
        Item it=items.get(i);LinearLayout r=new LinearLayout(c);r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(dp(c,14),0,dp(c,18),0);r.setMinimumHeight(dp(c,46));
        ImageView ck=new ImageView(c);if(it.checked){Glyph g=new Glyph("check",p.label);g.weight=2.4f;ck.setImageDrawable(g);}r.addView(ck,new LinearLayout.LayoutParams(dp(c,16),dp(c,16)));
        TextView t=text(c,it.title,17,430,p.label);t.setPadding(dp(c,10),0,0,0);r.addView(t);
        r.setBackground(pressable(p));r.setOnClickListener(v->{dismiss();if(it.run!=null)it.run.run();});
        if(i>0)panel.addView(hairline(c,p,0));panel.addView(r,new LinearLayout.LayoutParams(-1,-2));
      }
    }
    void show(View anchor){
      int[] a=new int[2],h=new int[2];anchor.getLocationInWindow(a);host.getLocationInWindow(h);
      LayoutParams lp=new LayoutParams(dp(getContext(),230),-2);lp.topMargin=a[1]-h[1]+anchor.getHeight()+dp(getContext(),6);
      int right=a[0]-h[0]+anchor.getWidth();lp.leftMargin=Math.max(dp(getContext(),8),Math.min(host.getWidth()-lp.width-dp(getContext(),8),right-lp.width));
      addView(panel,lp);host.addView(this,new LayoutParams(-1,-1));
      panel.setPivotX(right-lp.leftMargin);panel.setPivotY(0);panel.setScaleX(0.4f);panel.setScaleY(0.4f);panel.setAlpha(0);
      Spring.to(panel,Spring.SCALE,1,new float[]{0.38f,0.78f});Spring.to(panel,Spring.ALPHA,1,Spring.SNAPPY);
    }
    void dismiss(){Spring.on(panel,Spring.ALPHA).tune(new float[]{0.2f,1f}).to(0,()->host.removeView(this));Spring.to(panel,Spring.SCALE,0.6f,new float[]{0.24f,1f});}
  }
}
