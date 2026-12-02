package dev.glint.launcher;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.*;
import java.util.ArrayList;

/**
 * The look shared by Notes and Reminders: iPhone system colours for light and dark, line glyphs on a 24-unit grid,
 * the blurred bar material, iOS switches, swipe-action rows and a FLIP helper that glides rows to new places.
 */
final class NotesUi {
  private NotesUi(){}

  // ------------------------------------------------------------------------------------------------------------
  /** iOS system colours resolved for the current light/dark mode. */
  static final class Pal {
    final boolean dark;int accent;
    final int bg,grouped,card,card2,label,label2,label3,sep,fill,red,orange,yellow,green,blue,purple,gray,bar,hair,menu,menuGap,ripple,scrim,knobOff;
    Pal(boolean dark,int accentLight,int accentDark){
      this.dark=dark;accent=dark?accentDark:accentLight;
      if(dark){bg=0xFF000000;grouped=0xFF000000;card=0xFF1C1C1E;card2=0xFF2C2C2E;label=0xFFFFFFFF;label2=0x99EBEBF5;label3=0x4DEBEBF5;sep=0xFF38383A;fill=0x3D767680;
        red=0xFFFF453A;orange=0xFFFF9F0A;yellow=0xFFFFD60A;green=0xFF30D158;blue=0xFF0A84FF;purple=0xFFBF5AF2;gray=0xFF8E8E93;bar=0xC40E0E10;hair=0x38FFFFFF;menu=0xF2262628;menuGap=0xFF111113;ripple=0x24FFFFFF;scrim=0x73000000;knobOff=0xFF39393D;}
      else{bg=0xFFFFFFFF;grouped=0xFFF2F2F7;card=0xFFFFFFFF;card2=0xFFF2F2F7;label=0xFF000000;label2=0x993C3C43;label3=0x4D3C3C43;sep=0xFFD8D8DC;fill=0x1F767680;
        red=0xFFFF3B30;orange=0xFFFF9500;yellow=0xFFFFCC00;green=0xFF34C759;blue=0xFF007AFF;purple=0xFFAF52DE;gray=0xFF8E8E93;bar=0xD6F7F7F9;hair=0x29000000;menu=0xF7F7F7F8;menuGap=0xFFE6E6EB;ripple=0x14000000;scrim=0x40000000;knobOff=0xFFE9E9EA;}
    }
  }
  static boolean night(Context c){return (c.getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;}

  static int dp(Context c,float v){return Math.round(v*c.getResources().getDisplayMetrics().density);}
  static float sp(Context c,float v){return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,v,c.getResources().getDisplayMetrics());}
  static TextView text(Context c,String s,float size,int weight,int color){return Glint.text(c,s,size,weight,color);}
  static TextView line(Context c,String s,float size,int weight,int color){TextView t=Glint.text(c,s,size,weight,color);t.setSingleLine();t.setEllipsize(TextUtils.TruncateAt.END);return t;}
  static GradientDrawable round(int color,float radiusPx){GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(radiusPx);return g;}
  /** iPhone's row highlight: an instant grey wash while pressed that fades out on release (no ripple). */
  static Drawable ripple(Pal p,Drawable content){
    StateListDrawable d=new StateListDrawable();d.setExitFadeDuration(260);d.addState(new int[]{android.R.attr.state_pressed},new ColorDrawable(p.dark?0x2EFFFFFF:0x1C000000));d.addState(new int[]{},new ColorDrawable(0));
    if(content==null)return d;return new LayerDrawable(new Drawable[]{content,d});
  }
  static int alpha(int color,float a){return (Math.round(Color.alpha(color)*Math.max(0,Math.min(1,a)))<<24)|(color&0xFFFFFF);}
  static int blend(int a,int b,float t){t=Math.max(0,Math.min(1,t));int aa=a>>>24,ar=(a>>16)&255,ag=(a>>8)&255,ab=a&255,ba=b>>>24,br=(b>>16)&255,bg=(b>>8)&255,bb=b&255;
    return ((int)(aa+(ba-aa)*t)<<24)|((int)(ar+(br-ar)*t)<<16)|((int)(ag+(bg-ag)*t)<<8)|(int)(ab+(bb-ab)*t);}
  static int hairPx(Context c){return Math.max(1,Math.round(c.getResources().getDisplayMetrics().density*0.33f));}

  /** iPhone bar buttons dim while touched instead of scaling. */
  static void pressFade(View v){v.setOnTouchListener((view,e)->{switch(e.getActionMasked()){case MotionEvent.ACTION_DOWN:view.animate().cancel();view.setAlpha(0.35f);break;case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:if(StudioMotion.enabled(view.getContext()))view.animate().alpha(view.isEnabled()?1f:0.35f).setDuration(220).start();else view.setAlpha(1);break;}return false;});}
  /** Tiles and round buttons sink a little and spring back. */
  static void pressScale(View v,float depth){StudioMotion.press(v,depth);}

  static TextView barButton(Context c,Pal p,String text,boolean bold,Runnable run){
    TextView t=Glint.text(c,text,17,bold?620:430,p.accent);t.setGravity(Gravity.CENTER_VERTICAL);t.setPadding(dp(c,10),0,dp(c,10),0);t.setMinHeight(dp(c,44));
    t.setOnClickListener(v->{if(run!=null)run.run();});pressFade(t);t.setContentDescription(text);return t;
  }
  static ImageView barIcon(Context c,int color,String glyph,String description,Runnable run){
    ImageView v=new ImageView(c);v.setImageDrawable(icon(glyph,color));int pd=dp(c,10);v.setPadding(pd,pd,pd,pd);v.setContentDescription(description);
    v.setOnClickListener(x->{if(run!=null)run.run();});pressFade(v);v.setMinimumWidth(dp(c,44));v.setMinimumHeight(dp(c,44));return v;
  }
  /** iOS 26 round glass button (a solid tint disc with a glyph), used for the primary action in bars. */
  static FrameLayout roundButton(Context c,Pal p,int fill,int glyphColor,String glyph,String description,Runnable run){
    FrameLayout f=new FrameLayout(c);f.setBackground(new OvalDrawable(fill,p.dark?0x26FFFFFF:0x14000000));
    ImageView g=new ImageView(c);g.setImageDrawable(icon(glyph,glyphColor));int pd=dp(c,11);g.setPadding(pd,pd,pd,pd);f.addView(g,new FrameLayout.LayoutParams(-1,-1));
    f.setContentDescription(description);f.setOnClickListener(v->{if(run!=null)run.run();});pressScale(f,0.9f);f.setElevation(dp(c,2));return f;
  }
  static class OvalDrawable extends Drawable {
    final Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG),rim=new Paint(Paint.ANTI_ALIAS_FLAG);
    OvalDrawable(int color,int rimColor){fill.setColor(color);rim.setColor(rimColor);rim.setStyle(Paint.Style.STROKE);rim.setStrokeWidth(2);}
    void color(int c){fill.setColor(c);invalidateSelf();}
    @Override public void draw(Canvas c){Rect b=getBounds();float r=Math.min(b.width(),b.height())/2f;c.drawCircle(b.exactCenterX(),b.exactCenterY(),r,fill);c.drawCircle(b.exactCenterX(),b.exactCenterY(),r-1,rim);}
    @Override public void getOutline(Outline o){o.setOval(getBounds());}
    @Override public void setAlpha(int a){fill.setAlpha(a);}
    @Override public void setColorFilter(ColorFilter f){}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
  }
  static View hairline(Context c,Pal p){View v=new View(c);v.setBackgroundColor(p.sep);v.setLayoutParams(new LinearLayout.LayoutParams(-1,hairPx(c)));return v;}

  /** An inset-grouped card (rounded, clipped) that rows are added to. */
  static LinearLayout card(Context c,Pal p){LinearLayout g=new LinearLayout(c);g.setOrientation(LinearLayout.VERTICAL);g.setBackground(round(p.card,dp(c,12)));g.setClipToOutline(true);
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.leftMargin=lp.rightMargin=dp(c,16);g.setLayoutParams(lp);return g;}
  static TextView sectionHeader(Context c,Pal p,String s){TextView t=Glint.text(c,s,20,700,p.label);t.setPadding(dp(c,20),dp(c,22),dp(c,20),dp(c,8));t.setAccessibilityHeading(true);return t;}
  static TextView footnote(Context c,Pal p,String s){TextView t=Glint.text(c,s,13,430,p.label2);t.setPadding(dp(c,32),dp(c,7),dp(c,32),0);t.setLineSpacing(0,1.12f);return t;}

  // ------------------------------------------------------------------------------------------------------------
  /** Glyphs: ours first, then Mail's family (same weight and grid) for the common ones. */
  static Drawable icon(String name,int color){
    switch(name.endsWith(".fill")?name.substring(0,name.length()-5):name){
      case "pin":case "pin.slash":case "checklist":case "textformat":case "list.dash":case "list.number":case "list.bullet":case "redo":case "share":case "folder.badge.plus":
      case "calendar":case "calendar.today":case "clock":case "repeat":case "exclamation":case "info":case "keyboard.down":case "bookmark":case "mappin":case "gift":case "house":
      case "briefcase":case "heart":case "star5":case "book":case "leaf":case "bolt":case "sun":case "moon":case "music":case "cart2":case "checkmark":case "tray2":case "circle.ring":
      case "checkmark.circle":case "ellipsis.circle2":case "note":case "arrow.down.to.line":case "move":case "minus.circle":case "plus.circle":case "line.3":case "square.grid":
      case "bold":case "italic":case "underline":case "strike":case "paperplane2":case "person2":case "graduation":case "paw":case "car":case "fork":case "dumbbell":
        return new Icon(name,color);
      default:return new MailViews.Icon(name,color);
    }
  }
  static final class Icon extends Drawable {
    final String name;final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG),tp=new Paint(Paint.ANTI_ALIAS_FLAG);final Path path=new Path(),path2=new Path();float weight=1.8f;String label;int cut=0xFF000000;
    Icon(String n,int color){name=n;p.setColor(color);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);tp.setColor(color);tp.setTextAlign(Paint.Align.CENTER);tp.setTypeface(Typeface.create(Typeface.DEFAULT,700,false));}
    Icon label(String s){label=s;return this;}
    Icon weight(float w){weight=w;return this;}
    Icon cut(int c){cut=c;return this;}
    void color(int c){p.setColor(c);tp.setColor(c);invalidateSelf();}
    @Override public void draw(Canvas c){
      Rect b=getBounds();float s=Math.min(b.width(),b.height())/24f;c.save();c.translate(b.left+(b.width()-24*s)/2f,b.top+(b.height()-24*s)/2f);c.scale(s,s);
      boolean fill=name.endsWith(".fill");String n=fill?name.substring(0,name.length()-5):name;
      p.setStrokeWidth(weight);p.setStyle(fill?Paint.Style.FILL:Paint.Style.STROKE);path.reset();path2.reset();
      switch(n){
        case "pin":case "pin.slash":{c.save();c.rotate(40,12,12);path.moveTo(9.3f,4.5f);path.lineTo(14.7f,4.5f);path.lineTo(14.2f,10.5f);path.lineTo(17,13.5f);path.lineTo(7,13.5f);path.lineTo(9.8f,10.5f);path.close();
          c.drawPath(path,p);p.setStyle(Paint.Style.STROKE);c.drawLine(12,13.5f,12,20.5f,p);c.drawLine(8.4f,3.5f,15.6f,3.5f,p);c.restore();if(n.equals("pin.slash"))c.drawLine(4,4,20,20,p);break;}
        case "checklist":{p.setStyle(Paint.Style.STROKE);for(int k=0;k<2;k++){float y=k==0?7.5f:16.5f;path.reset();path.moveTo(3,y);path.lineTo(5,y+2);path.lineTo(8.5f,y-2.4f);c.drawPath(path,p);c.drawLine(11.5f,y,21,y,p);}break;}
        case "circle.ring":p.setStyle(Paint.Style.STROKE);c.drawCircle(12,12,9.5f,p);break;
        case "checkmark.circle":p.setStyle(Paint.Style.FILL);c.drawCircle(12,12,10,p);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2.1f);int was=p.getColor();p.setColor(0xFFFFFFFF);path.moveTo(7.3f,12.4f);path.lineTo(10.6f,15.6f);path.lineTo(16.8f,8.8f);c.drawPath(path,p);p.setColor(was);break;
        case "textformat":{tp.setTextSize(13.5f);tp.setTextAlign(Paint.Align.LEFT);c.drawText("A",2.2f,18,tp);tp.setTextSize(10.5f);c.drawText("a",12.4f,18,tp);tp.setTextAlign(Paint.Align.CENTER);break;}
        case "bold":tp.setTextSize(17);c.drawText("B",12,18.2f,tp);break;
        case "italic":{tp.setTextSize(17);tp.setTextSkewX(-0.25f);tp.setTypeface(Typeface.create(Typeface.SERIF,Typeface.ITALIC));c.drawText("I",12.5f,18.2f,tp);tp.setTextSkewX(0);tp.setTypeface(Typeface.create(Typeface.DEFAULT,700,false));break;}
        case "underline":tp.setTextSize(15);tp.setTypeface(Typeface.DEFAULT);c.drawText("U",12,16.5f,tp);p.setStyle(Paint.Style.STROKE);c.drawLine(6.5f,20.5f,17.5f,20.5f,p);tp.setTypeface(Typeface.create(Typeface.DEFAULT,700,false));break;
        case "strike":tp.setTextSize(15);tp.setTypeface(Typeface.DEFAULT);c.drawText("S",12,17.5f,tp);p.setStyle(Paint.Style.STROKE);c.drawLine(5.5f,12.2f,18.5f,12.2f,p);tp.setTypeface(Typeface.create(Typeface.DEFAULT,700,false));break;
        case "list.bullet":for(int k=0;k<3;k++){float y=6.5f+k*5.5f;p.setStyle(Paint.Style.STROKE);c.drawLine(9,y,21,y,p);p.setStyle(Paint.Style.FILL);c.drawCircle(4.6f,y,1.55f,p);}break;
        case "list.dash":p.setStyle(Paint.Style.STROKE);for(int k=0;k<3;k++){float y=6.5f+k*5.5f;c.drawLine(9,y,21,y,p);c.drawLine(3,y,6,y,p);}break;
        case "list.number":{p.setStyle(Paint.Style.STROKE);tp.setTextSize(6.6f);for(int k=0;k<3;k++){float y=6.5f+k*5.5f;c.drawLine(9,y,21,y,p);c.drawText(String.valueOf(k+1),4.4f,y+2.4f,tp);}break;}
        case "line.3":p.setStyle(Paint.Style.STROKE);for(int k=0;k<3;k++){float y=6.5f+k*5.5f;c.drawLine(3.5f,y,20.5f,y,p);}break;
        case "square.grid":p.setStyle(Paint.Style.STROKE);for(int i=0;i<2;i++)for(int j=0;j<2;j++)c.drawRoundRect(3.5f+i*9.5f,3.5f+j*9.5f,10.5f+i*9.5f,10.5f+j*9.5f,2,2,p);break;
        case "redo":{c.save();c.scale(-1,1,12,12);p.setStyle(Paint.Style.STROKE);path.moveTo(8,4.5f);path.lineTo(3.5f,9);path.lineTo(8,13.5f);c.drawPath(path,p);path.reset();path.moveTo(4,9);path.lineTo(14.5f,9);path.cubicTo(18,9,20.5f,11.5f,20.5f,14.8f);path.cubicTo(20.5f,18,18,20.5f,14.5f,20.5f);path.lineTo(10,20.5f);c.drawPath(path,p);c.restore();break;}
        case "share":{p.setStyle(Paint.Style.STROKE);path.moveTo(12,3);path.lineTo(12,14.5f);path.moveTo(8,7);path.lineTo(12,3);path.lineTo(16,7);c.drawPath(path,p);path.reset();path.moveTo(8.5f,10);path.lineTo(6.5f,10);path.quadTo(5,10,5,11.5f);path.lineTo(5,19.5f);path.quadTo(5,21,6.5f,21);path.lineTo(17.5f,21);path.quadTo(19,21,19,19.5f);path.lineTo(19,11.5f);path.quadTo(19,10,17.5f,10);path.lineTo(15.5f,10);c.drawPath(path,p);break;}
        case "folder.badge.plus":{p.setStyle(Paint.Style.STROKE);path.moveTo(2.75f,7);path.quadTo(2.75f,4.75f,5,4.75f);path.lineTo(9.2f,4.75f);path.lineTo(11.2f,7);path.lineTo(19,7);path.quadTo(21.25f,7,21.25f,9.2f);path.lineTo(21.25f,17.5f);path.quadTo(21.25f,19.5f,19,19.5f);path.lineTo(5,19.5f);path.quadTo(2.75f,19.5f,2.75f,17.5f);path.close();c.drawPath(path,p);c.drawLine(12,10.5f,12,16.5f,p);c.drawLine(9,13.5f,15,13.5f,p);break;}
        case "calendar":case "calendar.today":{if(fill){c.drawRoundRect(3.5f,4.5f,20.5f,20.5f,3.2f,3.2f,p);}else{c.drawRoundRect(3.5f,4.5f,20.5f,20.5f,3.2f,3.2f,p);c.drawLine(3.5f,9.2f,20.5f,9.2f,p);}
          p.setStyle(Paint.Style.STROKE);c.drawLine(8,2.6f,8,5.8f,p);c.drawLine(16,2.6f,16,5.8f,p);
          if(n.equals("calendar.today")&&label!=null){tp.setTextSize(9.2f);int tc=tp.getColor();if(fill)tp.setColor(cut);c.drawText(label,12,17.6f,tp);tp.setColor(tc);}
          else if(fill){int sv=p.getColor();p.setColor(cut);p.setStyle(Paint.Style.FILL);for(int i=0;i<3;i++)for(int j=0;j<2;j++)c.drawCircle(8+i*4,12.5f+j*4,1.05f,p);p.setColor(sv);}
          break;}
        case "clock":p.setStyle(Paint.Style.STROKE);c.drawCircle(12,12,9.2f,p);path.moveTo(12,6.5f);path.lineTo(12,12);path.lineTo(15.8f,14.2f);c.drawPath(path,p);break;
        case "repeat":{p.setStyle(Paint.Style.STROKE);path.moveTo(4,11.5f);path.lineTo(4,9.5f);path.quadTo(4,6.5f,7,6.5f);path.lineTo(19.5f,6.5f);path.moveTo(16.5f,3.5f);path.lineTo(19.5f,6.5f);path.lineTo(16.5f,9.5f);
          path.moveTo(20,12.5f);path.lineTo(20,14.5f);path.quadTo(20,17.5f,17,17.5f);path.lineTo(4.5f,17.5f);path.moveTo(7.5f,14.5f);path.lineTo(4.5f,17.5f);path.lineTo(7.5f,20.5f);c.drawPath(path,p);break;}
        case "exclamation":p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2.4f);c.drawLine(12,4,12,14.5f,p);p.setStyle(Paint.Style.FILL);c.drawCircle(12,19.3f,1.5f,p);break;
        case "info":p.setStyle(Paint.Style.STROKE);c.drawCircle(12,12,9.3f,p);c.drawLine(12,10.8f,12,16.8f,p);p.setStyle(Paint.Style.FILL);c.drawCircle(12,7.6f,1.15f,p);break;
        case "keyboard.down":{p.setStyle(Paint.Style.STROKE);c.drawRoundRect(2.5f,3.5f,21.5f,15,2.4f,2.4f,p);p.setStyle(Paint.Style.FILL);for(int i=0;i<5;i++)c.drawCircle(6+i*3,7,0.9f,p);for(int i=0;i<5;i++)c.drawCircle(6+i*3,10,0.9f,p);p.setStyle(Paint.Style.STROKE);c.drawLine(8.5f,12.6f,15.5f,12.6f,p);
          path.moveTo(9,18);path.lineTo(12,21);path.lineTo(15,18);c.drawPath(path,p);break;}
        case "bookmark":path.moveTo(6.5f,4.5f);path.quadTo(6.5f,3,8,3);path.lineTo(16,3);path.quadTo(17.5f,3,17.5f,4.5f);path.lineTo(17.5f,21);path.lineTo(12,16.8f);path.lineTo(6.5f,21);path.close();c.drawPath(path,p);break;
        case "mappin":{c.drawCircle(12,8.5f,5.2f,p);p.setStyle(Paint.Style.STROKE);c.drawLine(12,13.7f,12,21,p);break;}
        case "gift":{p.setStyle(Paint.Style.STROKE);c.drawRect(5,11.5f,19,20.5f,p);c.drawRoundRect(3.5f,7.5f,20.5f,11.5f,1.2f,1.2f,p);c.drawLine(12,7.5f,12,20.5f,p);
          path.moveTo(12,7.5f);path.cubicTo(10.5f,3,6.2f,3.6f,7.4f,6.2f);path.cubicTo(8,7.3f,10,7.5f,12,7.5f);path.cubicTo(13.5f,3,17.8f,3.6f,16.6f,6.2f);path.cubicTo(16,7.3f,14,7.5f,12,7.5f);c.drawPath(path,p);break;}
        case "house":{path.moveTo(3,11.5f);path.lineTo(12,3.8f);path.lineTo(21,11.5f);p.setStyle(Paint.Style.STROKE);c.drawPath(path,p);path.reset();path.moveTo(5.5f,9.8f);path.lineTo(5.5f,20.5f);path.lineTo(18.5f,20.5f);path.lineTo(18.5f,9.8f);c.drawPath(path,p);c.drawRect(10,14,14,20.5f,p);break;}
        case "briefcase":{p.setStyle(Paint.Style.STROKE);c.drawRoundRect(3,7.5f,21,20,2.5f,2.5f,p);path.moveTo(8.8f,7.5f);path.lineTo(8.8f,5.5f);path.quadTo(8.8f,4.2f,10,4.2f);path.lineTo(14,4.2f);path.quadTo(15.2f,4.2f,15.2f,5.5f);path.lineTo(15.2f,7.5f);c.drawPath(path,p);c.drawLine(3,13,21,13,p);break;}
        case "heart":path.moveTo(12,20.5f);path.cubicTo(5,15.5f,2.5f,12,3.2f,8.6f);path.cubicTo(3.9f,5.4f,7.6f,3.9f,10.2f,5.8f);path.cubicTo(11,6.3f,11.6f,7,12,7.6f);path.cubicTo(12.4f,7,13,6.3f,13.8f,5.8f);path.cubicTo(16.4f,3.9f,20.1f,5.4f,20.8f,8.6f);path.cubicTo(21.5f,12,19,15.5f,12,20.5f);path.close();c.drawPath(path,p);break;
        case "star5":for(int k=0;k<10;k++){double a=Math.PI*2*k/10-Math.PI/2;float r=k%2==0?9.6f:4.3f;float x=12+(float)Math.cos(a)*r,y=12.8f+(float)Math.sin(a)*r;if(k==0)path.moveTo(x,y);else path.lineTo(x,y);}path.close();c.drawPath(path,p);break;
        case "book":{p.setStyle(Paint.Style.STROKE);path.moveTo(12,6.5f);path.cubicTo(9.5f,4.6f,6,4.6f,3,5.6f);path.lineTo(3,18.6f);path.cubicTo(6,17.6f,9.5f,17.6f,12,19.5f);path.cubicTo(14.5f,17.6f,18,17.6f,21,18.6f);path.lineTo(21,5.6f);path.cubicTo(18,4.6f,14.5f,4.6f,12,6.5f);path.close();c.drawPath(path,p);c.drawLine(12,6.5f,12,19.5f,p);break;}
        case "leaf":{path.moveTo(5,19.5f);path.cubicTo(4,11,10,4.5f,20,4);path.cubicTo(20,13.5f,14,19.8f,5,19.5f);path.close();c.drawPath(path,p);p.setStyle(Paint.Style.STROKE);if(!fill)c.drawLine(5,19.5f,13.5f,11,p);else c.drawLine(3,21.5f,6,18.5f,p);break;}
        case "bolt":p.setStyle(Paint.Style.FILL);path.moveTo(13.5f,2.5f);path.lineTo(5,13.5f);path.lineTo(11.3f,13.5f);path.lineTo(10.3f,21.5f);path.lineTo(19,10.3f);path.lineTo(12.7f,10.3f);path.close();c.drawPath(path,p);break;
        case "sun":p.setStyle(Paint.Style.FILL);c.drawCircle(12,12,4.3f,p);p.setStyle(Paint.Style.STROKE);for(int i=0;i<8;i++){c.save();c.rotate(i*45,12,12);c.drawLine(12,2.6f,12,4.8f,p);c.restore();}break;
        case "moon":{path.addCircle(11,12.5f,8.3f,Path.Direction.CW);path2.addCircle(16.2f,8.2f,7.2f,Path.Direction.CW);path.op(path2,Path.Op.DIFFERENCE);p.setStyle(Paint.Style.FILL);c.drawPath(path,p);break;}
        case "music":{p.setStyle(Paint.Style.STROKE);path.moveTo(9,17.5f);path.lineTo(9,5);path.lineTo(19.5f,3);path.lineTo(19.5f,15.5f);c.drawPath(path,p);p.setStyle(Paint.Style.FILL);c.drawOval(4,15.2f,9.6f,19.8f,p);c.drawOval(14,13.2f,19.6f,17.8f,p);break;}
        case "cart2":{p.setStyle(Paint.Style.STROKE);path.moveTo(2,3.5f);path.lineTo(5,3.5f);path.lineTo(7.4f,15);path.lineTo(18.6f,15);path.lineTo(21,6.5f);path.lineTo(5.8f,6.5f);c.drawPath(path,p);p.setStyle(Paint.Style.FILL);c.drawCircle(8.6f,19.3f,1.7f,p);c.drawCircle(17.2f,19.3f,1.7f,p);break;}
        case "checkmark":p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(weight*1.25f);path.moveTo(5,12.5f);path.lineTo(10,17.5f);path.lineTo(19.5f,6.5f);c.drawPath(path,p);break;
        case "tray2":{path.moveTo(3,13.5f);path.lineTo(5.6f,5);path.lineTo(18.4f,5);path.lineTo(21,13.5f);path.lineTo(21,18.5f);path.quadTo(21,20,19.5f,20);path.lineTo(4.5f,20);path.quadTo(3,20,3,18.5f);path.close();c.drawPath(path,p);
          int sv2=p.getColor();if(fill)p.setColor(cut);p.setStyle(Paint.Style.STROKE);
          path.reset();path.moveTo(3,13.5f);path.lineTo(8,13.5f);path.quadTo(8.5f,16,12,16);path.quadTo(15.5f,16,16,13.5f);path.lineTo(21,13.5f);c.drawPath(path,p);p.setColor(sv2);break;}
        case "ellipsis.circle2":p.setStyle(Paint.Style.STROKE);c.drawCircle(12,12,9.5f,p);p.setStyle(Paint.Style.FILL);c.drawCircle(7.6f,12,1.45f,p);c.drawCircle(12,12,1.45f,p);c.drawCircle(16.4f,12,1.45f,p);break;
        case "note":{p.setStyle(Paint.Style.STROKE);c.drawRoundRect(4.5f,3,19.5f,21,2.6f,2.6f,p);c.drawLine(8,8,16,8,p);c.drawLine(8,12,16,12,p);c.drawLine(8,16,13,16,p);break;}
        case "move":{p.setStyle(Paint.Style.STROKE);path.moveTo(2.75f,7);path.quadTo(2.75f,4.75f,5,4.75f);path.lineTo(9.2f,4.75f);path.lineTo(11.2f,7);path.lineTo(19,7);path.quadTo(21.25f,7,21.25f,9.2f);path.lineTo(21.25f,17.5f);path.quadTo(21.25f,19.5f,19,19.5f);path.lineTo(5,19.5f);path.quadTo(2.75f,19.5f,2.75f,17.5f);path.close();c.drawPath(path,p);
          path.reset();path.moveTo(8,13.3f);path.lineTo(15.5f,13.3f);path.moveTo(12.8f,10.6f);path.lineTo(15.5f,13.3f);path.lineTo(12.8f,16);c.drawPath(path,p);break;}
        case "minus.circle":p.setStyle(Paint.Style.FILL);c.drawCircle(12,12,10,p);p.setColor(0xFFFFFFFF);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2.2f);c.drawLine(7.5f,12,16.5f,12,p);break;
        case "plus.circle":p.setStyle(Paint.Style.FILL);c.drawCircle(12,12,10,p);int pc=p.getColor();p.setColor(0xFFFFFFFF);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2.2f);c.drawLine(7.5f,12,16.5f,12,p);c.drawLine(12,7.5f,12,16.5f,p);p.setColor(pc);break;
        case "arrow.down.to.line":p.setStyle(Paint.Style.STROKE);c.drawLine(12,3.5f,12,16,p);path.moveTo(7,11);path.lineTo(12,16);path.lineTo(17,11);c.drawPath(path,p);c.drawLine(5,20.5f,19,20.5f,p);break;
        case "paperplane2":{path.moveTo(21,3);path.lineTo(2.8f,10.6f);path.lineTo(10,13.8f);path.lineTo(13.4f,21.2f);path.close();c.drawPath(path,p);break;}
        case "person2":c.drawCircle(12,8,4,p);path.moveTo(4,20.5f);path.cubicTo(4,15.8f,7.6f,13.5f,12,13.5f);path.cubicTo(16.4f,13.5f,20,15.8f,20,20.5f);path.close();c.drawPath(path,p);break;
        case "graduation":{path.moveTo(12,4.5f);path.lineTo(22,9.5f);path.lineTo(12,14.5f);path.lineTo(2,9.5f);path.close();c.drawPath(path,p);p.setStyle(Paint.Style.STROKE);path.reset();path.moveTo(6,11.8f);path.lineTo(6,16);path.quadTo(12,20.5f,18,16);path.lineTo(18,11.8f);c.drawPath(path,p);c.drawLine(21,10,21,15.5f,p);break;}
        case "paw":{p.setStyle(Paint.Style.FILL);c.drawOval(7,12,17,20.5f,p);c.drawOval(3,8.5f,7,13,p);c.drawOval(17,8.5f,21,13,p);c.drawOval(7.5f,3.5f,11,9,p);c.drawOval(13,3.5f,16.5f,9,p);break;}
        case "car":{p.setStyle(Paint.Style.STROKE);path.moveTo(3,16.5f);path.lineTo(3,12.5f);path.lineTo(5.5f,6.5f);path.lineTo(18.5f,6.5f);path.lineTo(21,12.5f);path.lineTo(21,16.5f);path.close();c.drawPath(path,p);c.drawLine(3,12.5f,21,12.5f,p);c.drawLine(5,16.5f,5,19.5f,p);c.drawLine(19,16.5f,19,19.5f,p);p.setStyle(Paint.Style.FILL);c.drawCircle(7,14.5f,1.1f,p);c.drawCircle(17,14.5f,1.1f,p);break;}
        case "fork":{p.setStyle(Paint.Style.STROKE);c.drawLine(7,3,7,21,p);path.moveTo(4.5f,3);path.lineTo(4.5f,8);path.quadTo(4.5f,10.5f,7,10.5f);path.quadTo(9.5f,10.5f,9.5f,8);path.lineTo(9.5f,3);c.drawPath(path,p);path.reset();path.moveTo(17,21);path.lineTo(17,3);path.quadTo(13.5f,5,13.5f,10.5f);path.lineTo(17,12);c.drawPath(path,p);break;}
        case "dumbbell":{p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2.2f);c.drawLine(7,12,17,12,p);c.drawRoundRect(4,7,7,17,1,1,p);c.drawRoundRect(17,7,20,17,1,1,p);c.drawLine(2.5f,10,2.5f,14,p);c.drawLine(21.5f,10,21.5f,14,p);break;}
        default:c.drawCircle(12,12,8,p);
      }
      c.restore();
    }
    @Override public void setAlpha(int a){p.setAlpha(a);tp.setAlpha(a);invalidateSelf();}
    @Override public void setColorFilter(ColorFilter f){p.setColorFilter(f);tp.setColorFilter(f);}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
  }

  // ------------------------------------------------------------------------------------------------------------
  /** A bar that blurs whatever scrolls beneath it (iPhone's chrome material), tinted for light or dark. */
  static class Bar extends FrameLayout {
    View source;final RenderNode node=new RenderNode("notes-bar");float material=1f;final Paint tint=new Paint(),hair=new Paint();final boolean top;final int base,tintColor,hairColor;
    Bar(Context c,Pal p,View source,boolean top){
      super(c);this.source=source;this.top=top;setWillNotDraw(false);setClipChildren(false);base=p.dark?0xFF000000:0xFFF2F2F7;tintColor=p.bar;hairColor=p.hair;
      float r=dp(c,26);node.setRenderEffect(RenderEffect.createBlurEffect(r,r,Shader.TileMode.CLAMP));tint.setColor(tintColor);hair.setColor(hairColor);setClickable(true);
    }
    void material(float m){m=Math.max(0,Math.min(1,m));if(Math.abs(m-material)>0.004f){material=m;invalidate();}}
    @Override protected void dispatchDraw(Canvas c){
      int w=getWidth(),h=getHeight();
      if(material>0.01f){
        if(source!=null&&c.isHardwareAccelerated()&&source.getWidth()>0&&w>0&&h>0&&StudioMotion.rich(getContext())){
          float dx=getLeft()+getTranslationX()-source.getLeft()-source.getTranslationX(),dy=getTop()+getTranslationY()-source.getTop()-source.getTranslationY();
          node.setPosition(0,0,w,h);RecordingCanvas rc=node.beginRecording(w,h);
          try{rc.drawColor(base);rc.translate(-dx-source.getScrollX(),-dy-source.getScrollY());source.draw(rc);}finally{node.endRecording();}
          node.setAlpha(material);c.drawRenderNode(node);
          tint.setColor(tintColor);
        }else tint.setColor(alpha(tintColor,1.12f)|0xF0000000);
        tint.setAlpha((int)(Color.alpha(tint.getColor())*material));c.drawRect(0,0,w,h,tint);
        hair.setAlpha((int)(Color.alpha(hairColor)*material));float t=hairPx(getContext());
        if(top)c.drawRect(0,h-t,w,h,hair);else c.drawRect(0,0,w,t,hair);
      }
      super.dispatchDraw(c);
    }
  }

  // ------------------------------------------------------------------------------------------------------------
  /** iOS switch: green track, white knob, springs between states; tap or drag. */
  static final class Switch extends View {
    interface Changed{void changed(boolean on);}
    final Pal p;boolean on;float t;final Spring s;final Paint track=new Paint(Paint.ANTI_ALIAS_FLAG),knob=new Paint(Paint.ANTI_ALIAS_FLAG);Changed changed;float downX;boolean moved;int onColor;
    Switch(Context c,Pal p,boolean on){super(c);this.p=p;this.on=on;t=on?1:0;onColor=p.green;s=new Spring(this,t,v->{t=v;invalidate();},0.002f).tune(new float[]{0.32f,0.82f});
      knob.setColor(0xFFFFFFFF);knob.setShadowLayer(dp(c,2),0,dp(c,1),0x33000000);setLayerType(LAYER_TYPE_SOFTWARE,null);setClickable(true);setFocusable(true);
      setAccessibilityDelegate(new AccessibilityDelegate(){@Override public void onInitializeAccessibilityNodeInfo(View host,AccessibilityNodeInfo info){super.onInitializeAccessibilityNodeInfo(host,info);info.setClassName("android.widget.Switch");info.setCheckable(true);info.setChecked(Switch.this.on);}});}
    void set(boolean v,boolean animate){on=v;if(animate)s.to(v?1:0);else s.snap(v?1:0);}
    @Override protected void onMeasure(int w,int h){setMeasuredDimension(dp(getContext(),51),dp(getContext(),31));}
    @Override protected void onDraw(Canvas c){float w=getWidth(),h=getHeight();float r=h/2f;track.setColor(blend(p.knobOff,onColor,t));c.drawRoundRect(0,0,w,h,r,r,track);
      float kr=r-dp(getContext(),2);float cx=r+(w-2*r)*Math.max(0,Math.min(1,t));c.drawCircle(cx,r,kr,knob);}
    @Override public boolean performClick(){super.performClick();on=!on;s.to(on?1:0);Haptics.tick(this);if(changed!=null)changed.changed(on);return true;}
  }

  // ------------------------------------------------------------------------------------------------------------
  /** A row with swipe actions behind it (leading and trailing), like UITableView's; one row open at a time. */
  static class SwipeRow extends FrameLayout {
    static SwipeRow open;
    static final class Action{final String glyph,label;final int color;final Runnable run;Drawable icon;Action(String glyph,String label,int color,Runnable run){this.glyph=glyph;this.label=label;this.color=color;this.run=run;}
      Drawable icon(){if(icon==null)icon=NotesUi.icon(glyph,0xFFFFFFFF);return icon;}}
    final ArrayList<Action> lead=new ArrayList<>(),trail=new ArrayList<>();final FrameLayout face;final Strip strip;
    float offset;final Spring spring;boolean swiping,armed;float downX,downY,startOffset;VelocityTracker vt;final int slop;final float d;
    /** Drag-to-reorder hook (null when the row can't be moved). */
    NotesScroller.Reorder reorder;boolean dragging,swipeOff;boolean separator=true;final Paint sepPaint=new Paint();int sepInset;
    SwipeRow(Context c,Pal pal){
      super(c);d=c.getResources().getDisplayMetrics().density;slop=ViewConfiguration.get(c).getScaledTouchSlop();
      strip=new Strip(c);addView(strip,new LayoutParams(-1,-1));face=new FrameLayout(c);face.setBackgroundColor(pal.card);addView(face,new LayoutParams(-1,-2));
      spring=new Spring(this,0,v->{offset=v;face.setTranslationX(v);strip.invalidate();},0.3f).tune(new float[]{0.36f,1f});
      setWillNotDraw(false);sepPaint.setColor(pal.sep);sepInset=dp(c,16);setClickable(true);
    }
    SwipeRow lead(Action a){lead.add(a);return this;}
    SwipeRow trail(Action a){trail.add(a);return this;}
    void setContent(View v){face.removeAllViews();face.addView(v,new LayoutParams(-1,-2));}
    @Override protected void dispatchDraw(Canvas c){super.dispatchDraw(c);if(separator){float t=hairPx(getContext());c.drawRect(sepInset+offset,getHeight()-t,getWidth()+offset,getHeight(),sepPaint);}}
    float limit(boolean leading){return (leading?lead.size():trail.size())*dp(getContext(),74);}
    void close(){if(open==this)open=null;spring.tune(new float[]{0.36f,1f}).to(0);armed=false;}
    void snapClosed(){if(open==this)open=null;spring.snapQuiet(0);armed=false;}
    boolean isOpen(){return Math.abs(offset)>1;}
    @Override public boolean onInterceptTouchEvent(MotionEvent e){
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN:downX=e.getX();downY=e.getY();swiping=false;if(vt!=null)vt.recycle();vt=VelocityTracker.obtain();vt.addMovement(e);
          if(open!=null&&open!=this){open.close();}
          if(isOpen()&&e.getX()<getWidth()+Math.min(0,offset)&&e.getX()>Math.max(0,offset)){close();return true;}
          return false;
        case MotionEvent.ACTION_MOVE:{if(vt!=null)vt.addMovement(e);if(dragging)return true;if(swipeOff)return false;float dx=e.getX()-downX,dy=e.getY()-downY;
          if(Math.abs(dx)>slop&&Math.abs(dx)>Math.abs(dy)*1.2f&&(isOpen()||(dx<0?!trail.isEmpty():!lead.isEmpty()))){begin(e);return true;}return false;}
      }
      return false;
    }
    void begin(MotionEvent e){swiping=true;spring.stop();startOffset=offset;downX=e.getX();getParent().requestDisallowInterceptTouchEvent(true);if(open!=null&&open!=this)open.close();
      MotionEvent cancel=MotionEvent.obtain(e);cancel.setAction(MotionEvent.ACTION_CANCEL);super.onTouchEvent(cancel);cancel.recycle();}
    @Override public boolean onTouchEvent(MotionEvent e){
      if(dragging&&reorder!=null){
        switch(e.getActionMasked()){case MotionEvent.ACTION_MOVE:reorder.move(e.getRawY());return true;case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:dragging=false;setPressed(false);reorder.end();return true;}
        return true;
      }
      if(!swiping){
        if(e.getActionMasked()==MotionEvent.ACTION_MOVE&&vt!=null&&!swipeOff){vt.addMovement(e);float dx=e.getX()-downX,dy=e.getY()-downY;if(Math.abs(dx)>slop&&Math.abs(dx)>Math.abs(dy)*1.2f&&(isOpen()||(dx<0?!trail.isEmpty():!lead.isEmpty()))){begin(e);return true;}}
        if(e.getActionMasked()==MotionEvent.ACTION_DOWN){downX=e.getX();downY=e.getY();if(vt!=null)vt.recycle();vt=VelocityTracker.obtain();vt.addMovement(e);}
        return super.onTouchEvent(e);
      }
      if(vt!=null)vt.addMovement(e);float w=getWidth();
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_MOVE:{
          float raw=startOffset+(e.getX()-downX);float lim=raw<0?limit(false):limit(true);boolean has=raw<0?!trail.isEmpty():!lead.isEmpty();
          float o=!has?rubber(raw,dp(getContext(),40)):Math.abs(raw)>lim?Math.signum(raw)*(lim+(Math.abs(raw)-lim)*0.82f):raw;
          spring.snapQuiet(o);
          boolean arm=has&&Math.abs(o)>w*0.58f;if(arm!=armed){armed=arm;Haptics.tick(this);strip.arm(arm);}
          return true;}
        case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:{
          swiping=false;float vx=0;if(vt!=null){vt.computeCurrentVelocity(1000);vx=vt.getXVelocity();}
          if(e.getActionMasked()==MotionEvent.ACTION_UP&&armed){Action a=offset<0?trail.get(0):lead.get(0);boolean destructive=offset<0&&a.color==strip.redHint;armed=false;
            if(destructive){spring.tune(new float[]{0.3f,1f}).fling(-w,-Math.abs(vx),()->{});postDelayed(()->{if(a.run!=null)a.run.run();},120);}
            else{spring.tune(new float[]{0.36f,1f}).to(0);if(a.run!=null)a.run.run();}strip.arm(false);if(open==this)open=null;return true;}
          armed=false;strip.arm(false);
          float lim=offset<0?limit(false):limit(true);boolean opening=(offset<0?-1:1)*vx>300*d||(Math.abs(offset)>lim*0.5f&&(offset<0?-1:1)*vx>-300*d);
          if(offset!=0&&opening&&lim>0){spring.tune(new float[]{0.36f,0.9f}).fling(Math.signum(offset)*lim,vx,null);open=this;}else{spring.tune(new float[]{0.36f,1f}).fling(0,vx,null);if(open==this)open=null;}
          return true;}
      }
      return true;
    }
    static float rubber(float x,float dim){float a=Math.abs(x);return Math.signum(x)*(1-1/(a*0.55f/dim+1))*dim;}
    /** Starts dragging this row (called from a long press). */
    void startDrag(float rawY){if(reorder==null||NotesScroller.Reorder.active!=null)return;dragging=true;setPressed(false);cancelLongPress();getParent().requestDisallowInterceptTouchEvent(true);reorder.start(this,rawY);}

    /** The coloured buttons revealed behind the row. */
    final class Strip extends View {
      final Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG);final RectF r=new RectF();float armT;final Spring armS;int redHint=0;
      Strip(Context c){super(c);armS=new Spring(this,0,v->{armT=v;invalidate();},0.002f).tune(new float[]{0.3f,0.9f});}
      void arm(boolean on){armS.to(on?1:0);}
      @Override protected void onDraw(Canvas c){
        if(Math.abs(offset)<0.5f)return;boolean leading=offset>0;ArrayList<Action> acts=leading?lead:trail;int n=acts.size();if(n==0)return;
        float W=Math.abs(offset),h=getHeight(),gap=dp(getContext(),6),pad=dp(getContext(),6);float each=W/n;
        for(int i=0;i<n;i++){
          Action a=acts.get(i);float x0,x1;
          // The primary (outermost) action grows to cover the others as a full swipe arms.
          float share=i==0?each+(W-each)*armT:each*(1-armT);
          float before=0;for(int k=0;k<i;k++)before+=k==0?each+(W-each)*armT:each*(1-armT);
          if(leading){x0=before;x1=before+share;}else{x1=getWidth()-before;x0=x1-share;}
          if(x1-x0<1)continue;r.set(x0+gap/2,pad,x1-gap/2,h-pad);fill.setColor(a.color);float rad=Math.min(r.height()/2f,dp(getContext(),22));
          if(r.width()>0)c.drawRoundRect(r,rad,rad,fill);
          float isz=Math.min(dp(getContext(),24),Math.min(r.width()-dp(getContext(),8),r.height()*0.42f));
          if(isz>dp(getContext(),8)){Drawable ic=a.icon();float cx=leading&&i==0&&armT>0.5f?r.right-dp(getContext(),37):!leading&&i==0&&armT>0.5f?r.left+dp(getContext(),37):r.centerX();
            ic.setBounds((int)(cx-isz/2),(int)(r.centerY()-isz/2),(int)(cx+isz/2),(int)(r.centerY()+isz/2));ic.draw(c);}
        }
      }
      @Override public boolean onTouchEvent(MotionEvent e){
        if(!isOpen())return false;
        if(e.getActionMasked()==MotionEvent.ACTION_DOWN)return true;
        if(e.getActionMasked()==MotionEvent.ACTION_UP){boolean leading=offset>0;ArrayList<Action> acts=leading?lead:trail;int n=acts.size();if(n==0)return true;float W=Math.abs(offset),each=W/n;
          float x=leading?e.getX():getWidth()-e.getX();int i=(int)Math.min(n-1,Math.max(0,x/each));Action a=acts.get(i);Haptics.tick(this);
          if(a.color==redHint){spring.tune(new float[]{0.3f,1f}).to(-getWidth());postDelayed(()->{if(a.run!=null)a.run.run();},140);}else{close();if(a.run!=null)a.run.run();}if(open==SwipeRow.this)open=null;}
        return true;
      }
    }
    /** Marks which colour means "destructive" (it slides the row away before running). */
    SwipeRow destructive(int red){strip.redHint=red;return this;}
    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info){super.onInitializeAccessibilityNodeInfo(info);
      int id=0x7f0a1000;for(Action a:lead)info.addAction(new AccessibilityNodeInfo.AccessibilityAction(id++,a.label));for(Action a:trail)info.addAction(new AccessibilityNodeInfo.AccessibilityAction(id++,a.label));}
    @Override public boolean performAccessibilityAction(int action,android.os.Bundle args){
      int id=0x7f0a1000;for(Action a:lead){if(action==id++){if(a.run!=null)a.run.run();return true;}}for(Action a:trail){if(action==id++){if(a.run!=null)a.run.run();return true;}}
      return super.performAccessibilityAction(action,args);}
  }

  // ------------------------------------------------------------------------------------------------------------
  /** FLIP: remember where every child of `g` is, make a change, then glide each child from its old place. */
  static void flip(ViewGroup g,Runnable change){
    if(!StudioMotion.enabled(g.getContext())){change.run();return;}
    java.util.IdentityHashMap<View,Float> before=new java.util.IdentityHashMap<>();
    for(int i=0;i<g.getChildCount();i++){View v=g.getChildAt(i);before.put(v,v.getTop()+v.getTranslationY());}
    change.run();
    g.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener(){@Override public boolean onPreDraw(){
      g.getViewTreeObserver().removeOnPreDrawListener(this);
      for(int i=0;i<g.getChildCount();i++){View v=g.getChildAt(i);Float old=before.get(v);
        if(old==null){v.setAlpha(0);Spring.to(v,Spring.ALPHA,1,new float[]{0.3f,1f});continue;}
        float dy=old-v.getTop();if(Math.abs(dy)<0.5f)continue;Spring.on(v,Spring.Y).snapQuiet(dy);Spring.to(v,Spring.Y,0,new float[]{0.4f,0.92f});}
      return true;}});
  }
  /** Collapses a view's height to zero with a spring, then runs `then` (used when a row leaves a list). */
  static void collapse(View v,Runnable then){
    if(!StudioMotion.enabled(v.getContext())||v.getHeight()==0){if(then!=null)then.run();return;}
    int h=v.getHeight();ViewGroup.LayoutParams lp=v.getLayoutParams();
    new Spring(v,1,t->{float q=Math.max(0,t);lp.height=Math.max(0,Math.round(h*q));v.setLayoutParams(lp);v.setAlpha(Math.max(0,Math.min(1,q*1.4f-0.4f)));},0.003f).tune(new float[]{0.34f,1f}).to(0,()->{if(then!=null)then.run();});
  }

  /** A rounded search capsule with a magnifier and clear button. */
  static final class SearchField extends LinearLayout {
    final EditText edit;final ImageView clear;
    SearchField(Context c,Pal p,String hint){
      super(c);setGravity(Gravity.CENTER_VERTICAL);setPadding(dp(c,10),0,dp(c,6),0);setBackground(round(p.fill,dp(c,22)));
      ImageView mag=new ImageView(c);mag.setImageDrawable(icon("search",p.label2));addView(mag,new LayoutParams(dp(c,18),dp(c,18)));
      edit=new EditText(c);Glint.style(edit,17,430,p.label);edit.setHint(hint);edit.setHintTextColor(p.label2);edit.setBackground(null);edit.setSingleLine();edit.setPadding(dp(c,7),0,dp(c,4),0);
      edit.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);edit.setTextCursorDrawable(cursor(c,p.accent));
      LayoutParams ep=new LayoutParams(0,-1,1);addView(edit,ep);
      clear=new ImageView(c);clear.setImageDrawable(icon("xmark.circle",p.label2));((MailViews.Icon)((ImageView)clear).getDrawable()).cut(p.dark?0xFF2C2C2E:0xFFE3E3E8);clear.setPadding(dp(c,5),dp(c,5),dp(c,5),dp(c,5));clear.setContentDescription("Clear text");clear.setVisibility(GONE);
      clear.setOnClickListener(v->edit.setText(""));addView(clear,new LayoutParams(dp(c,30),dp(c,30)));
      edit.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int b,int cc){}public void onTextChanged(CharSequence s,int a,int b,int cc){}public void afterTextChanged(android.text.Editable s){clear.setVisibility(s.length()>0?VISIBLE:GONE);}});
    }
  }
  static Drawable cursor(Context c,int color){GradientDrawable g=new GradientDrawable();g.setColor(color);g.setSize(dp(c,2),dp(c,20));g.setCornerRadius(dp(c,1));return g;}
}
