package dev.glint.launcher;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;
import java.util.function.IntConsumer;

/**
 * Calendar's look: iPhone system colours for light and dark mode (picked once per activity from the system night
 * mode), drawn glyphs, glass buttons, a switch, grouped rows, pull-down menus, alerts and action sheets.
 */
final class CalUi {
  private CalUi(){}

  static boolean dark;
  static int BG,PAGE_BG,PAGE_CELL,SHEET_BG,SHEET_CELL,PRESSED,LABEL,LABEL2,LABEL3,SEP,GRID,RED,BLUE,GREEN,FILL,FILL2,GLASS,GLASS_RIM,MENU,MENU_GAP,WEEKEND,BAR_TINT,SCRIM;

  /** Reads the system light/dark mode. Call before building any view. */
  static void init(Context c){
    dark=(c.getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
    if(dark){
      BG=0xFF000000;PAGE_BG=0xFF000000;PAGE_CELL=0xFF1C1C1E;SHEET_BG=0xFF1C1C1E;SHEET_CELL=0xFF2C2C2E;PRESSED=0xFF3A3A3C;
      LABEL=0xFFFFFFFF;LABEL2=0x99EBEBF5;LABEL3=0x4DEBEBF5;SEP=0xFF38383A;GRID=0xFF2C2C2E;
      RED=0xFFFF453A;BLUE=0xFF0A84FF;GREEN=0xFF30D158;FILL=0x52787880;FILL2=0x3D767680;
      GLASS=0xD8262628;GLASS_RIM=0x24FFFFFF;MENU=0xF2262628;MENU_GAP=0xFF141416;WEEKEND=0xFF8E8E93;BAR_TINT=0xB8121214;SCRIM=0x66000000;
    }else{
      BG=0xFFFFFFFF;PAGE_BG=0xFFF2F2F7;PAGE_CELL=0xFFFFFFFF;SHEET_BG=0xFFF2F2F7;SHEET_CELL=0xFFFFFFFF;PRESSED=0xFFD1D1D6;
      LABEL=0xFF000000;LABEL2=0x993C3C43;LABEL3=0x4D3C3C43;SEP=0xFFC6C6C8;GRID=0xFFE3E3E6;
      RED=0xFFFF3B30;BLUE=0xFF007AFF;GREEN=0xFF34C759;FILL=0x29787880;FILL2=0x1F767680;
      GLASS=0xE6FBFBFD;GLASS_RIM=0x1A000000;MENU=0xF5F4F4F6;MENU_GAP=0xFFE0E0E4;WEEKEND=0xFF8E8E93;BAR_TINT=0xC8FAFAFC;SCRIM=0x33000000;
    }
  }

  static int dp(Context c,float v){return Math.round(v*c.getResources().getDisplayMetrics().density);}
  /** Scaled pixels, so canvas-drawn text follows the system font size like TextViews do. */
  static float sp(Context c,float v){return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,v,c.getResources().getDisplayMetrics());}
  static TextView text(Context c,String s,float sp,int weight,int color){return Glint.text(c,s,sp,weight,color);}
  static Paint paint(Context c,float sizeSp,int weight,int color){
    Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.SUBPIXEL_TEXT_FLAG);p.setTypeface(Glint.inter(c));p.setTextSize(sp(c,sizeSp));p.setColor(color);
    try{p.setFontVariationSettings(Glint.axes(sizeSp,weight));}catch(Exception ignored){}
    p.setLetterSpacing(sizeSp>=28?-0.025f:sizeSp>=18?-0.012f:-0.004f);p.setFontFeatureSettings("'tnum', 'kern'");return p;
  }
  static int mix(int a,int b,float t){t=Math.max(0,Math.min(1,t));
    return Color.argb(Math.round(Color.alpha(a)+(Color.alpha(b)-Color.alpha(a))*t),Math.round(Color.red(a)+(Color.red(b)-Color.red(a))*t),Math.round(Color.green(a)+(Color.green(b)-Color.green(a))*t),Math.round(Color.blue(a)+(Color.blue(b)-Color.blue(a))*t));}
  static int alpha(int c,float a){return (c&0x00FFFFFF)|(Math.round(Math.max(0,Math.min(1,a))*255)<<24);}
  /** An event's text colour: its calendar colour pushed toward the label colour so it reads on the tinted block. */
  static int eventText(int color){return dark?mix(color|0xFF000000,0xFFFFFFFF,0.45f):mix(color|0xFF000000,0xFF000000,0.42f);}
  static int eventFill(int color){return dark?mix(0xFF000000,color|0xFF000000,0.34f):mix(0xFFFFFFFF,color|0xFF000000,0.2f);}

  static GradientDrawable round(int color,float radiusPx){GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(radiusPx);return g;}
  /** iOS 26 glass: a light translucent capsule with a fine rim. */
  static GradientDrawable glass(Context c,float radiusDp){GradientDrawable g=round(GLASS,dp(c,radiusDp));g.setStroke(Math.max(1,dp(c,0.6f)),GLASS_RIM);return g;}
  /** Cell background that greys while pressed, like a UITableView cell. */
  static Drawable cellBg(int color){
    StateListDrawable s=new StateListDrawable();s.addState(new int[]{android.R.attr.state_pressed},new ColorDrawable(PRESSED));s.addState(new int[]{},new ColorDrawable(color));
    s.setExitFadeDuration(220);return s;
  }
  /** Buttons and bar items dim while touched. */
  static void pressFade(View v){v.setOnTouchListener((view,e)->{switch(e.getActionMasked()){case MotionEvent.ACTION_DOWN:view.animate().cancel();view.setAlpha(0.35f);break;case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:if(StudioMotion.enabled(view.getContext()))view.animate().alpha(view.isEnabled()?1f:0.35f).setDuration(220).start();else view.setAlpha(view.isEnabled()?1f:0.35f);break;}return false;});}
  /** Glass buttons sink a little and spring back. */
  static void pressScale(View v){StudioMotion.press(v,0.92f);}

  // ------------------------------------------------------------------------------------------------------------
  /** Line glyphs on a 24-unit grid. */
  static final class Icon extends Drawable {
    final String name;final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);final Path path=new Path();float weight=1.9f;
    Icon(String name,int color){this.name=name;p.setColor(color);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);}
    Icon color(int c){p.setColor(c);invalidateSelf();return this;}
    @Override public void draw(Canvas c){
      Rect b=getBounds();float s=Math.min(b.width(),b.height())/24f;c.save();c.translate(b.left+(b.width()-24*s)/2f,b.top+(b.height()-24*s)/2f);c.scale(s,s);
      p.setStrokeWidth(weight);p.setStyle(Paint.Style.STROKE);path.reset();
      switch(name){
        case "chevron.left":path.moveTo(15,4.5f);path.lineTo(7.5f,12);path.lineTo(15,19.5f);c.drawPath(path,p);break;
        case "chevron.right":path.moveTo(9,4.5f);path.lineTo(16.5f,12);path.lineTo(9,19.5f);c.drawPath(path,p);break;
        case "chevron.down":path.moveTo(5,9);path.lineTo(12,16);path.lineTo(19,9);c.drawPath(path,p);break;
        case "chevron.updown":path.moveTo(7.5f,9.5f);path.lineTo(12,5);path.lineTo(16.5f,9.5f);path.moveTo(7.5f,14.5f);path.lineTo(12,19);path.lineTo(16.5f,14.5f);c.drawPath(path,p);break;
        case "plus":c.drawLine(12,4.5f,12,19.5f,p);c.drawLine(4.5f,12,19.5f,12,p);break;
        case "search":c.drawCircle(10.5f,10.5f,6.6f,p);c.drawLine(15.4f,15.4f,20.2f,20.2f,p);break;
        case "list":for(int k=0;k<3;k++){c.drawLine(9,6.5f+k*5.5f,20.5f,6.5f+k*5.5f,p);p.setStyle(Paint.Style.FILL);c.drawCircle(4.8f,6.5f+k*5.5f,1.35f,p);p.setStyle(Paint.Style.STROKE);}break;
        case "grid":c.drawRoundRect(3.5f,4.5f,20.5f,19.5f,3,3,p);c.drawLine(3.5f,9.5f,20.5f,9.5f,p);c.drawLine(9.2f,9.5f,9.2f,19.5f,p);c.drawLine(14.8f,9.5f,14.8f,19.5f,p);c.drawLine(3.5f,14.5f,20.5f,14.5f,p);break;
        case "xmark":c.drawLine(6.5f,6.5f,17.5f,17.5f,p);c.drawLine(17.5f,6.5f,6.5f,17.5f,p);break;
        case "check":path.moveTo(5,12.5f);path.lineTo(10,17.5f);path.lineTo(19.5f,6.5f);c.drawPath(path,p);break;
        case "trash":c.drawLine(3.5f,6,20.5f,6,p);path.moveTo(9,6);path.lineTo(9,3.8f);path.lineTo(15,3.8f);path.lineTo(15,6);c.drawPath(path,p);path.reset();path.moveTo(5.5f,6);path.lineTo(6.6f,20.2f);path.lineTo(17.4f,20.2f);path.lineTo(18.5f,6);c.drawPath(path,p);c.drawLine(10,9.5f,10,16.5f,p);c.drawLine(14,9.5f,14,16.5f,p);break;
        case "pin":path.moveTo(12,21);path.cubicTo(12,21,5,14.5f,5,9.5f);path.cubicTo(5,5.6f,8.1f,3,12,3);path.cubicTo(15.9f,3,19,5.6f,19,9.5f);path.cubicTo(19,14.5f,12,21,12,21);path.close();c.drawPath(path,p);c.drawCircle(12,9.5f,2.6f,p);break;
        case "bell":path.moveTo(6,16.5f);path.lineTo(6,11);path.cubicTo(6,7.5f,8.5f,5,12,5);path.cubicTo(15.5f,5,18,7.5f,18,11);path.lineTo(18,16.5f);path.lineTo(19.5f,18);path.lineTo(4.5f,18);path.close();c.drawPath(path,p);c.drawLine(10.5f,20.5f,13.5f,20.5f,p);break;
        case "repeat":path.moveTo(4,11);path.lineTo(4,9.5f);path.quadTo(4,7,6.5f,7);path.lineTo(18.5f,7);path.moveTo(15.5f,4);path.lineTo(18.5f,7);path.lineTo(15.5f,10);path.moveTo(20,13);path.lineTo(20,14.5f);path.quadTo(20,17,17.5f,17);path.lineTo(5.5f,17);path.moveTo(8.5f,14);path.lineTo(5.5f,17);path.lineTo(8.5f,20);c.drawPath(path,p);break;
        case "clock":c.drawCircle(12,12,8.6f,p);path.moveTo(12,7);path.lineTo(12,12);path.lineTo(15.5f,14);c.drawPath(path,p);break;
        case "lock":c.drawRoundRect(5,10.5f,19,20.5f,2.4f,2.4f,p);path.moveTo(8,10.5f);path.lineTo(8,7.5f);path.cubicTo(8,5,9.8f,3.5f,12,3.5f);path.cubicTo(14.2f,3.5f,16,5,16,7.5f);path.lineTo(16,10.5f);c.drawPath(path,p);break;
        case "calendar":c.drawRoundRect(3.8f,5.2f,20.2f,20.2f,3,3,p);c.drawLine(3.8f,9.8f,20.2f,9.8f,p);c.drawLine(8.3f,3.2f,8.3f,6.8f,p);c.drawLine(15.7f,3.2f,15.7f,6.8f,p);break;
        case "note":c.drawRoundRect(5,3.5f,19,20.5f,2.4f,2.4f,p);c.drawLine(8.5f,8.5f,15.5f,8.5f,p);c.drawLine(8.5f,12,15.5f,12,p);c.drawLine(8.5f,15.5f,13,15.5f,p);break;
        case "person":c.drawCircle(12,8,3.8f,p);path.moveTo(4.5f,20.5f);path.cubicTo(4.5f,15.8f,7.8f,13.6f,12,13.6f);path.cubicTo(16.2f,13.6f,19.5f,15.8f,19.5f,20.5f);c.drawPath(path,p);break;
        case "info":c.drawCircle(12,12,8.6f,p);c.drawLine(12,11,12,16.5f,p);p.setStyle(Paint.Style.FILL);c.drawCircle(12,7.8f,1.15f,p);break;
        case "circle":c.drawCircle(12,12,9,p);break;
        case "checkcircle":p.setStyle(Paint.Style.FILL);c.drawCircle(12,12,10,p);break;
        default:c.drawCircle(12,12,7,p);
      }
      c.restore();
    }
    @Override public void setAlpha(int a){p.setAlpha(a);invalidateSelf();}
    @Override public void setColorFilter(ColorFilter f){p.setColorFilter(f);}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
  }
  static Icon icon(String name,int color){return new Icon(name,color);}

  /** A filled colour dot, optionally with a white check (the calendars list). */
  static final class Dot extends Drawable {
    final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG),k=new Paint(Paint.ANTI_ALIAS_FLAG);int color;boolean ring,check;final Path path=new Path();
    Dot(int color){this.color=color;k.setStyle(Paint.Style.STROKE);k.setStrokeCap(Paint.Cap.ROUND);k.setStrokeJoin(Paint.Join.ROUND);k.setColor(0xFFFFFFFF);}
    Dot checked(boolean on){check=on;ring=!on;invalidateSelf();return this;}
    @Override public void draw(Canvas c){Rect b=getBounds();float r=Math.min(b.width(),b.height())/2f,cx=b.exactCenterX(),cy=b.exactCenterY();p.setColor(color|0xFF000000);
      if(ring){p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(r*0.16f);c.drawCircle(cx,cy,r-r*0.08f,p);return;}
      p.setStyle(Paint.Style.FILL);c.drawCircle(cx,cy,r,p);
      if(check){k.setStrokeWidth(r*0.2f);path.reset();path.moveTo(cx-r*0.42f,cy+r*0.02f);path.lineTo(cx-r*0.1f,cy+r*0.34f);path.lineTo(cx+r*0.45f,cy-r*0.3f);c.drawPath(path,k);}}
    @Override public void setAlpha(int a){}
    @Override public void setColorFilter(ColorFilter f){}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
  }

  // ------------------------------------------------------------------------------------------------------------
  /** Red text button, like a UIBarButtonItem in Calendar's tint. */
  static TextView barButton(Context c,String text,boolean bold,Runnable run){
    TextView t=text(c,text,17,bold?640:450,RED);t.setGravity(Gravity.CENTER);t.setPadding(dp(c,10),0,dp(c,10),0);t.setMinHeight(dp(c,44));t.setSingleLine();
    t.setOnClickListener(v->{if(run!=null&&v.isEnabled())run.run();});pressFade(t);t.setContentDescription(text);return t;
  }
  /** A round glass button with a glyph (iOS 26 toolbar item). */
  static ImageView glassIcon(Context c,String glyph,int tint,String description,Runnable run){
    ImageView v=new ImageView(c);Icon ic=icon(glyph,tint);ic.weight=2f;v.setImageDrawable(ic);int p=dp(c,11);v.setPadding(p,p,p,p);v.setBackground(glass(c,22));
    v.setContentDescription(description);v.setOnClickListener(x->{if(run!=null)run.run();});pressScale(v);v.setElevation(dp(c,2));return v;
  }
  /** A glass capsule with words (Today, Calendars). */
  static TextView glassText(Context c,String words,int color,Runnable run){
    TextView t=text(c,words,16,560,color);t.setGravity(Gravity.CENTER);t.setPadding(dp(c,18),0,dp(c,18),0);t.setSingleLine();t.setBackground(glass(c,22));t.setElevation(dp(c,2));
    t.setOnClickListener(v->{if(run!=null)run.run();});pressScale(t);t.setContentDescription(words);return t;
  }
  /** Back chevron and the previous screen's name. */
  static LinearLayout backButton(Context c,String label,Runnable run){
    LinearLayout b=new LinearLayout(c);b.setGravity(Gravity.CENTER_VERTICAL);b.setMinimumHeight(dp(c,44));b.setPadding(dp(c,4),0,dp(c,10),0);
    ImageView ch=new ImageView(c);Icon ic=icon("chevron.left",RED);ic.weight=2.6f;ch.setImageDrawable(ic);b.addView(ch,new LinearLayout.LayoutParams(dp(c,24),dp(c,24)));
    // The label measures a few pixels narrower than it draws here (cutting "2026" to "20…"), so it gets a little slack.
    final int slack=dp(c,8);TextView t=new TextView(c){@Override protected void onMeasure(int w,int h){super.onMeasure(w,h);setMeasuredDimension(getMeasuredWidth()+slack,getMeasuredHeight());}};
    t.setText(label);Glint.style(t,17,450,RED);t.setSingleLine();t.setMaxWidth(dp(c,150));b.addView(t);
    b.setContentDescription("Back to "+label);b.setOnClickListener(v->{if(run!=null)run.run();});pressFade(b);return b;
  }
  static TextView backLabel(LinearLayout back){return (TextView)back.getChildAt(1);}

  static View hairline(Context c,int color){View v=new View(c);v.setBackgroundColor(color);v.setLayoutParams(new LinearLayout.LayoutParams(-1,Math.max(1,Math.round(c.getResources().getDisplayMetrics().density*0.33f))));return v;}

  // ------------------------------------------------------------------------------------------------------------
  // Grouped (inset) lists
  static LinearLayout group(Context c,int cell){
    LinearLayout g=new LinearLayout(c);g.setOrientation(LinearLayout.VERTICAL);g.setBackground(round(cell,dp(c,12)));g.setClipToOutline(true);
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.leftMargin=lp.rightMargin=dp(c,16);lp.bottomMargin=dp(c,26);g.setLayoutParams(lp);return g;
  }
  static void addRow(LinearLayout g,View row,int insetDp){
    Context c=g.getContext();
    if(g.getChildCount()>0){View sep=new View(c);sep.setBackgroundColor(SEP);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,Math.max(1,Math.round(c.getResources().getDisplayMetrics().density*0.33f)));lp.leftMargin=dp(c,insetDp);sep.setTag("sep");g.addView(sep,lp);}
    if(row.getLayoutParams()==null)row.setLayoutParams(new LinearLayout.LayoutParams(-1,-2));
    g.addView(row);
  }
  /** label ………… value ⌃⌄ — a menu row. */
  static LinearLayout valueRow(Context c,int cell,String label,String value,Runnable run){
    LinearLayout r=new LinearLayout(c);r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(dp(c,16),0,dp(c,12),0);r.setMinimumHeight(dp(c,48));
    TextView l=text(c,label,17,430,LABEL);l.setSingleLine();r.addView(l,new LinearLayout.LayoutParams(0,-2,1));
    TextView v=text(c,value,17,430,LABEL2);v.setSingleLine();v.setEllipsize(TextUtils.TruncateAt.END);v.setMaxWidth(dp(c,220));v.setTag("value");r.addView(v);
    ImageView ch=new ImageView(c);Icon ic=icon("chevron.updown",LABEL3);ic.weight=2.2f;ch.setImageDrawable(ic);LinearLayout.LayoutParams cl=new LinearLayout.LayoutParams(dp(c,16),dp(c,16));cl.leftMargin=dp(c,6);r.addView(ch,cl);
    if(run!=null){r.setBackground(cellBg(cell));r.setOnClickListener(x->run.run());}
    r.setContentDescription(label+", "+value);return r;
  }
  static void setValue(View row,String value){TextView v=row.findViewWithTag("value");if(v!=null)v.setText(value);}

  static Rect rectIn(View v,View host){int[] a=new int[2],b=new int[2];v.getLocationInWindow(a);host.getLocationInWindow(b);return new Rect(a[0]-b[0],a[1]-b[1],a[0]-b[0]+v.getWidth(),a[1]-b[1]+v.getHeight());}

  // ------------------------------------------------------------------------------------------------------------
  /** iPhone's switch: green track, white knob that springs across. */
  static final class Switch extends View {
    interface Change{void changed(boolean on);}
    boolean on;float t;Change change;final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);final Spring s;
    Switch(Context c,boolean on,Change change){
      super(c);this.on=on;t=on?1:0;this.change=change;s=new Spring(this,t,v->{t=v;invalidate();},0.002f).tune(new float[]{0.32f,0.78f});
      setOnClickListener(v->set(!this.on,true));setContentDescription("Switch");setFocusable(true);
      setStateDescription(on?"On":"Off");
    }
    void set(boolean v,boolean user){if(v==on)return;on=v;s.to(on?1:0);setStateDescription(on?"On":"Off");if(user){Haptics.tick(this);if(change!=null)change.changed(on);}}
    @Override protected void onMeasure(int w,int h){setMeasuredDimension(dp(getContext(),51),dp(getContext(),31));}
    @Override protected void onDraw(Canvas c){
      float w=getWidth(),h=getHeight(),r=h/2f,u=Math.max(0,Math.min(1,t));
      p.setColor(mix(dark?0xFF39393D:0xFFE9E9EA,GREEN,u));c.drawRoundRect(0,0,w,h,r,r,p);
      float kr=r-dp(getContext(),2),cx=r+(w-2*r)*t,cy=r;
      p.setColor(0x26000000);c.drawCircle(cx,cy+dp(getContext(),1.2f),kr+0.5f,p);p.setColor(0xFFFFFFFF);c.drawCircle(cx,cy,kr,p);
    }
  }

  // ------------------------------------------------------------------------------------------------------------
  /** A pull-down menu item. */
  static final class Item {
    final String label;final Runnable run;boolean checked,destructive;int dot;String glyph;boolean divider;
    Item(String label,Runnable run){this.label=label;this.run=run;}
    Item check(boolean c){checked=c;return this;} Item red(){destructive=true;return this;} Item dot(int color){dot=color|0xFF000000;return this;} Item glyph(String g){glyph=g;return this;}
    static Item divider(){Item i=new Item(null,null);i.divider=true;return i;}
  }
  /** iPhone's pull-down menu, springing out of the control that opened it. */
  static final class Menu extends FrameLayout {
    final LinearLayout card;final ScrollView scroll;final Spring prog;boolean closing;float pivotX,pivotY;
    Menu(Context c,ArrayList<Item> items,int widthDp){
      super(c);setClickable(true);setTag("menu");
      View scrim=new View(c);scrim.setOnClickListener(v->dismiss(null));addView(scrim,new LayoutParams(-1,-1));
      card=new LinearLayout(c);card.setOrientation(LinearLayout.VERTICAL);
      for(Item it:items){
        if(it.divider){View sep=new View(c);sep.setBackgroundColor(MENU_GAP);card.addView(sep,new LinearLayout.LayoutParams(-1,dp(c,7)));continue;}
        if(card.getChildCount()>0&&"row".equals(card.getChildAt(card.getChildCount()-1).getTag()))card.addView(hairline(c,dark?0xFF3A3A3C:0xFFD8D8DC));
        LinearLayout row=new LinearLayout(c);row.setTag("row");row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(c,14),0,dp(c,16),0);row.setMinimumHeight(dp(c,46));
        ImageView ck=new ImageView(c);if(it.checked){Icon i=icon("check",LABEL);i.weight=2.4f;ck.setImageDrawable(i);}
        LinearLayout.LayoutParams kl=new LinearLayout.LayoutParams(dp(c,16),dp(c,16));kl.rightMargin=dp(c,10);row.addView(ck,kl);
        TextView t=text(c,it.label,17,430,it.destructive?RED:LABEL);t.setSingleLine();t.setEllipsize(TextUtils.TruncateAt.END);row.addView(t,new LinearLayout.LayoutParams(0,-2,1));
        if(it.dot!=0){View d=new View(c);d.setBackground(new Dot(it.dot));LinearLayout.LayoutParams dl=new LinearLayout.LayoutParams(dp(c,12),dp(c,12));dl.leftMargin=dp(c,10);row.addView(d,dl);}
        else if(it.glyph!=null){ImageView g=new ImageView(c);g.setImageDrawable(icon(it.glyph,it.destructive?RED:LABEL));LinearLayout.LayoutParams gl=new LinearLayout.LayoutParams(dp(c,20),dp(c,20));gl.leftMargin=dp(c,10);row.addView(g,gl);}
        row.setBackground(cellBg(0x00000000));
        row.setOnClickListener(v->{Haptics.tick(v);dismiss(it.run);});row.setContentDescription(it.label+(it.checked?", selected":""));
        card.addView(row,new LinearLayout.LayoutParams(-1,-2));
      }
      scroll=new BounceScroll(c);scroll.setOverScrollMode(OVER_SCROLL_NEVER);scroll.setVerticalScrollBarEnabled(false);scroll.addView(card);
      scroll.setBackground(round(MENU,dp(c,16)));scroll.setClipToOutline(true);scroll.setElevation(dp(c,22));
      addView(scroll,new LayoutParams(dp(c,widthDp),-2));
      prog=new Spring(this,0,this::apply,0.002f).tune(new float[]{0.36f,0.78f});
    }
    void apply(float p){float q=Math.max(0,Math.min(1,p));scroll.setAlpha(Math.min(1,q*1.8f));float s=0.25f+0.75f*p;scroll.setPivotX(pivotX);scroll.setPivotY(pivotY);scroll.setScaleX(s);scroll.setScaleY(s);}
    void show(FrameLayout host,Rect anchor){
      host.addView(this,new LayoutParams(-1,-1));Context c=getContext();int w=((LayoutParams)scroll.getLayoutParams()).width;
      card.measure(MeasureSpec.makeMeasureSpec(w,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));
      int h=Math.min(card.getMeasuredHeight(),host.getHeight()-dp(c,120));int margin=dp(c,12);
      int x=anchor.centerX()>host.getWidth()/2?anchor.right-w:anchor.left;x=Math.max(margin,Math.min(host.getWidth()-w-margin,x));
      boolean above=anchor.bottom+h+margin>host.getHeight()-dp(c,40);
      int y=above?anchor.top-h-dp(c,6):anchor.bottom+dp(c,6);y=Math.max(dp(c,40),Math.min(host.getHeight()-h-margin,y));
      LayoutParams lp=(LayoutParams)scroll.getLayoutParams();lp.leftMargin=x;lp.topMargin=y;lp.height=h;scroll.setLayoutParams(lp);
      pivotX=Math.max(0,Math.min(w,anchor.centerX()-x));pivotY=above?h:0;
      Haptics.tick(host);
      if(!StudioMotion.enabled(c)){prog.snap(1);return;}
      apply(0);prog.to(1);
    }
    void dismiss(Runnable then){
      if(closing)return;closing=true;
      Runnable end=()->{ViewGroup p=(ViewGroup)getParent();if(p!=null)p.removeView(this);};
      if(!StudioMotion.enabled(getContext())){end.run();if(then!=null)then.run();return;}
      prog.tune(new float[]{0.24f,1f}).to(0,end::run);if(then!=null)postDelayed(then,40);
    }
  }
  static Menu menu(FrameLayout host,View anchor,ArrayList<Item> items,int widthDp){Menu m=new Menu(host.getContext(),items,widthDp);m.show(host,rectIn(anchor,host));return m;}

  // ------------------------------------------------------------------------------------------------------------
  /** A centred alert with stacked or side-by-side buttons. choose gets the button index (or -1 if dismissed). */
  static void alert(FrameLayout host,String title,String message,String[] buttons,int destructive,int bold,IntConsumer choose){
    Context c=host.getContext();FrameLayout layer=new FrameLayout(c);layer.setTag("alert");layer.setClickable(true);
    View dim=new View(c);dim.setBackgroundColor(SCRIM);layer.addView(dim,new FrameLayout.LayoutParams(-1,-1));
    LinearLayout card=new LinearLayout(c);card.setOrientation(LinearLayout.VERTICAL);card.setBackground(round(MENU,dp(c,22)));card.setClipToOutline(true);card.setElevation(dp(c,24));
    LinearLayout words=new LinearLayout(c);words.setOrientation(LinearLayout.VERTICAL);words.setPadding(dp(c,18),dp(c,20),dp(c,18),dp(c,18));
    TextView t=text(c,title,17,640,LABEL);t.setGravity(Gravity.CENTER);words.addView(t);
    if(message!=null&&!message.isEmpty()){TextView m=text(c,message,13.5f,430,LABEL);m.setGravity(Gravity.CENTER);m.setPadding(0,dp(c,5),0,0);m.setLineSpacing(0,1.15f);words.addView(m);}
    card.addView(words);
    boolean row=buttons.length==2;LinearLayout btns=new LinearLayout(c);btns.setOrientation(row?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
    Runnable[] close=new Runnable[1];
    for(int i=0;i<buttons.length;i++){
      int k=i;if(!row||i>0){View sep=new View(c);sep.setBackgroundColor(dark?0xFF3A3A3C:0xFFD0D0D4);int hl=Math.max(1,Math.round(c.getResources().getDisplayMetrics().density*0.33f));
        if(row)btns.addView(sep,new LinearLayout.LayoutParams(hl,-1));else btns.addView(sep,new LinearLayout.LayoutParams(-1,hl));}
      TextView b=text(c,buttons[i],17,i==bold?640:430,i==destructive?RED:BLUE);b.setGravity(Gravity.CENTER);b.setMinHeight(dp(c,46));b.setBackground(cellBg(0x00000000));
      b.setOnClickListener(v->{Haptics.tick(v);close[0].run();if(choose!=null)choose.accept(k);});
      btns.addView(b,row?new LinearLayout.LayoutParams(0,dp(c,46),1):new LinearLayout.LayoutParams(-1,dp(c,46)));
    }
    if(row){View sep=new View(c);sep.setBackgroundColor(dark?0xFF3A3A3C:0xFFD0D0D4);card.addView(sep,new LinearLayout.LayoutParams(-1,Math.max(1,Math.round(c.getResources().getDisplayMetrics().density*0.33f))));}
    card.addView(btns);
    layer.addView(card,new FrameLayout.LayoutParams(dp(c,286),-2,Gravity.CENTER));
    host.addView(layer,new FrameLayout.LayoutParams(-1,-1));
    Spring sp=new Spring(layer,0,v->{float q=Math.max(0,Math.min(1,v));dim.setAlpha(q);card.setAlpha(q);float s=1.12f-0.12f*v;card.setScaleX(s);card.setScaleY(s);},0.002f).tune(new float[]{0.3f,0.86f});
    close[0]=()->{if(!StudioMotion.enabled(c)){host.removeView(layer);return;}layer.setClickable(false);sp.tune(new float[]{0.2f,1f}).to(0,()->host.removeView(layer));};
    if(buttons.length==1)layer.setTag(R.id.rose_slot,(Runnable)()->{close[0].run();if(choose!=null)choose.accept(0);});
    if(StudioMotion.enabled(c)){sp.snapQuiet(0);sp.to(1);}else sp.snap(1);
    Haptics.tick(host);
  }

  /** iPhone's action sheet: a stack of choices and a separate Cancel, from the bottom. choose gets the index, or -1 on cancel. */
  static void actionSheet(FrameLayout host,String message,String[] options,int destructive,int bottomInset,IntConsumer choose){
    Context c=host.getContext();FrameLayout layer=new FrameLayout(c);layer.setTag("alert");layer.setClickable(true);
    View dim=new View(c);dim.setBackgroundColor(SCRIM);layer.addView(dim,new FrameLayout.LayoutParams(-1,-1));
    LinearLayout col=new LinearLayout(c);col.setOrientation(LinearLayout.VERTICAL);
    LinearLayout box=new LinearLayout(c);box.setOrientation(LinearLayout.VERTICAL);box.setBackground(round(MENU,dp(c,16)));box.setClipToOutline(true);
    if(message!=null){TextView m=text(c,message,13,500,LABEL2);m.setGravity(Gravity.CENTER);m.setPadding(dp(c,16),dp(c,14),dp(c,16),dp(c,14));box.addView(m);}
    Runnable[] close=new Runnable[1];int[] picked={-1};
    for(int i=0;i<options.length;i++){
      int k=i;if(box.getChildCount()>0)box.addView(hairline(c,dark?0xFF3A3A3C:0xFFD0D0D4));
      TextView b=text(c,options[i],19,430,i==destructive||destructive==-2?RED:BLUE);b.setGravity(Gravity.CENTER);b.setBackground(cellBg(0x00000000));
      b.setOnClickListener(v->{Haptics.tick(v);picked[0]=k;close[0].run();});box.addView(b,new LinearLayout.LayoutParams(-1,dp(c,57)));
    }
    col.addView(box);
    TextView cancel=text(c,"Cancel",19,640,BLUE);cancel.setGravity(Gravity.CENTER);cancel.setBackground(round(dark?0xFF2C2C2E:0xFFFFFFFF,dp(c,16)));
    cancel.setOnClickListener(v->{picked[0]=-1;close[0].run();});
    LinearLayout.LayoutParams cl=new LinearLayout.LayoutParams(-1,dp(c,57));cl.topMargin=dp(c,8);col.addView(cancel,cl);
    FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM);lp.leftMargin=lp.rightMargin=dp(c,10);lp.bottomMargin=bottomInset+dp(c,8);
    layer.addView(col,lp);dim.setOnClickListener(v->{picked[0]=-1;close[0].run();});
    host.addView(layer,new FrameLayout.LayoutParams(-1,-1));
    Spring sp=new Spring(layer,0,v->{dim.setAlpha(Math.max(0,Math.min(1,v)));float h=col.getHeight()>0?col.getHeight()+lp.bottomMargin:dp(c,300);col.setTranslationY((1-v)*h);},0.002f).tune(new float[]{0.38f,0.9f});
    close[0]=()->{layer.setClickable(false);Runnable end=()->{host.removeView(layer);if(choose!=null)choose.accept(picked[0]);};
      if(!StudioMotion.enabled(c)){end.run();return;}sp.tune(new float[]{0.28f,1f}).to(0,end::run);};
    layer.setTag(R.id.rose_slot,(Runnable)()->{picked[0]=-1;close[0].run();});
    if(StudioMotion.enabled(c)){col.setTranslationY(dp(c,400));dim.setAlpha(0);layer.post(()->{sp.snapQuiet(0);sp.to(1);});}else sp.snap(1);
  }
}
