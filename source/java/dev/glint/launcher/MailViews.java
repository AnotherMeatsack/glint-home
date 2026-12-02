package dev.glint.launcher;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;
import java.util.Locale;

/** Mail's shared look: iPhone dark palette, SF-Symbols-like glyphs, avatars, menus, blurred bars and category pills. */
final class MailViews {
  private MailViews(){}
  // iOS dark system colours.
  static final int BG=0xFF0A0A0C,ELEVATED=0xFF1C1C1E,ELEVATED2=0xFF2C2C2E,FILL=0x3D767680,SEPARATOR=0xFF2C2C30,
    BLUE=0xFF0A84FF,RED=0xFFFF453A,ORANGE=0xFFFF9F0A,PURPLE=0xFFBF5AF2,GRAY=0xFF8E8E93,GRAY2=0xFF636366,GREEN=0xFF30D158,YELLOW=0xFFFFD60A,
    LABEL=0xFFFFFFFF,LABEL2=0x99EBEBF5,LABEL3=0x4DEBEBF5,HIGHLIGHT=0xFF2C2C2E;

  static float sp(Context c,float v){return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,v,c.getResources().getDisplayMetrics());}
  static int dp(Context c,float v){return Glint.dp(c,v);}
  static Paint textPaint(Context c,float sizeSp,int weight,int color){
    Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.SUBPIXEL_TEXT_FLAG);p.setTypeface(Glint.inter(c));p.setTextSize(sp(c,sizeSp));p.setColor(color);
    try{p.setFontVariationSettings(Glint.axes(sizeSp,weight));}catch(Exception ignored){}
    p.setLetterSpacing(sizeSp>=28?-0.025f:sizeSp>=18?-0.012f:-0.004f);return p;
  }
  static TextView label(Context c,String s,float size,int weight,int color){return Glint.text(c,s,size,weight,color);}

  // ------------------------------------------------------------------------------------------------------------
  // Glyphs on a 24-unit grid, stroked like SF Symbols' regular weight; ".fill" variants are solid.
  static Icon icon(Context c,String name,int color){return new Icon(name,color);}
  static final class Icon extends Drawable {
    String name;final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);final Path path=new Path(),path2=new Path();float weight=1.75f;int cut=BG,saved;
    /** Solid glyphs knock their inner lines out in the colour behind them (no offscreen layer needed). */
    Icon cut(int c){cut=c;return this;}
    void knock(boolean on){if(on){saved=p.getColor();int a=p.getAlpha();p.setColor(cut);p.setAlpha(Math.min(a,Color.alpha(cut)));}else if(saved!=0){p.setColor(saved);saved=0;}}
    Icon(String n,int color){name=n;p.setColor(color);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);}
    Icon color(int c){p.setColor(c);invalidateSelf();return this;}
    @Override public void draw(Canvas c){
      Rect b=getBounds();float s=Math.min(b.width(),b.height())/24f;c.save();c.translate(b.left+(b.width()-24*s)/2f,b.top+(b.height()-24*s)/2f);c.scale(s,s);
      int alpha=p.getAlpha();boolean fill=name.endsWith(".fill");String n=fill?name.substring(0,name.length()-5):name;
      p.setStrokeWidth(weight);p.setStyle(fill?Paint.Style.FILL:Paint.Style.STROKE);path.reset();
      switch(n){
        case "envelope":
          if(fill){c.drawRoundRect(2.5f,5,21.5f,19,2.6f,2.6f,p);p.setStyle(Paint.Style.STROKE);knock(true);path.moveTo(3.5f,6.5f);path.lineTo(12,13);path.lineTo(20.5f,6.5f);c.drawPath(path,p);knock(false);break;}
          c.drawRoundRect(2.75f,5.25f,21.25f,18.75f,2.6f,2.6f,p);path.moveTo(3.4f,6.4f);path.lineTo(12,12.9f);path.lineTo(20.6f,6.4f);c.drawPath(path,p);break;
        case "envelope.open":path.moveTo(2.75f,10);path.lineTo(12,3.8f);path.lineTo(21.25f,10);path.lineTo(21.25f,19.5f);path.lineTo(2.75f,19.5f);path.close();c.drawPath(path,p);path.reset();path.moveTo(3.2f,10.3f);path.lineTo(12,15.5f);path.lineTo(20.8f,10.3f);c.drawPath(path,p);break;
        case "flag":path.moveTo(5.5f,21);path.lineTo(5.5f,3.5f);c.drawPath(path,p);path.reset();path.moveTo(5.5f,4);path.cubicTo(9,2.2f,11.5f,5.8f,15,4.4f);path.lineTo(19,3.4f);path.lineTo(19,13.2f);path.cubicTo(15.5f,14.8f,12.5f,11.3f,9,12.6f);path.lineTo(5.5f,13.6f);
          if(fill){path.close();p.setStyle(Paint.Style.FILL);c.drawPath(path,p);p.setStyle(Paint.Style.STROKE);c.drawLine(5.5f,4,5.5f,21,p);}else c.drawPath(path,p);break;
        case "trash":c.drawLine(3.5f,6,20.5f,6,p);path.moveTo(9,6);path.lineTo(9,3.8f);path.lineTo(15,3.8f);path.lineTo(15,6);c.drawPath(path,p);path.reset();path.moveTo(5.5f,6);path.lineTo(6.6f,20.2f);path.lineTo(17.4f,20.2f);path.lineTo(18.5f,6);
          if(fill){path.close();p.setStyle(Paint.Style.FILL);c.drawPath(path,p);}else{c.drawPath(path,p);c.drawLine(10,9.5f,10,16.5f,p);c.drawLine(14,9.5f,14,16.5f,p);}break;
        case "archive":c.drawRoundRect(2.75f,4,21.25f,8.5f,1.4f,1.4f,p);path.moveTo(4.2f,8.5f);path.lineTo(4.2f,19);path.quadTo(4.2f,20.2f,5.4f,20.2f);path.lineTo(18.6f,20.2f);path.quadTo(19.8f,20.2f,19.8f,19);path.lineTo(19.8f,8.5f);if(fill){path.close();c.drawPath(path,p);}else c.drawPath(path,p);
          p.setStyle(Paint.Style.STROKE);if(fill)knock(true);c.drawLine(9.5f,12,14.5f,12,p);knock(false);break;
        case "folder":path.moveTo(2.75f,7);path.quadTo(2.75f,4.75f,5,4.75f);path.lineTo(9.2f,4.75f);path.lineTo(11.2f,7);path.lineTo(19,7);path.quadTo(21.25f,7,21.25f,9.2f);path.lineTo(21.25f,17.5f);path.quadTo(21.25f,19.5f,19,19.5f);path.lineTo(5,19.5f);path.quadTo(2.75f,19.5f,2.75f,17.5f);path.close();c.drawPath(path,p);if(!fill)c.drawLine(2.75f,9.5f,21.25f,9.5f,p);break;
        case "junk":c.drawLine(3.5f,6,20.5f,6,p);path.moveTo(5.5f,6);path.lineTo(6.6f,20.2f);path.lineTo(17.4f,20.2f);path.lineTo(18.5f,6);c.drawPath(path,p);c.drawLine(9.5f,10,14.5f,15.5f,p);c.drawLine(14.5f,10,9.5f,15.5f,p);c.drawLine(9,6,9.6f,3.8f,p);c.drawLine(15,6,14.4f,3.8f,p);c.drawLine(9.6f,3.8f,14.4f,3.8f,p);break;
        case "ellipsis":p.setStyle(Paint.Style.FILL);c.drawCircle(5.5f,12,1.7f,p);c.drawCircle(12,12,1.7f,p);c.drawCircle(18.5f,12,1.7f,p);break;
        case "ellipsis.circle":if(fill){c.drawCircle(12,12,10,p);knock(true);}else c.drawCircle(12,12,9.5f,p);p.setStyle(Paint.Style.FILL);c.drawCircle(7.6f,12,1.45f,p);c.drawCircle(12,12,1.45f,p);c.drawCircle(16.4f,12,1.45f,p);knock(false);break;
        case "reply":path.moveTo(9.5f,5);path.lineTo(3.5f,10.5f);path.lineTo(9.5f,16);c.drawPath(path,p);path.reset();path.moveTo(3.8f,10.5f);path.lineTo(13,10.5f);path.cubicTo(17.5f,10.5f,20.5f,13.2f,20.5f,19.5f);c.drawPath(path,p);break;
        case "replyall":path.moveTo(11,5.5f);path.lineTo(5.5f,10.5f);path.lineTo(11,15.5f);c.drawPath(path,p);path.reset();path.moveTo(7,5.5f);path.lineTo(1.8f,10.5f);path.lineTo(7,15.5f);c.drawPath(path,p);path.reset();path.moveTo(6,10.5f);path.lineTo(14,10.5f);path.cubicTo(18.3f,10.5f,21.3f,13.2f,21.3f,19.5f);c.drawPath(path,p);break;
        case "forward":path.moveTo(14.5f,5);path.lineTo(20.5f,10.5f);path.lineTo(14.5f,16);c.drawPath(path,p);path.reset();path.moveTo(20.2f,10.5f);path.lineTo(11,10.5f);path.cubicTo(6.5f,10.5f,3.5f,13.2f,3.5f,19.5f);c.drawPath(path,p);break;
        case "compose":path.moveTo(11,4);path.lineTo(6,4);path.quadTo(3.5f,4,3.5f,6.5f);path.lineTo(3.5f,18);path.quadTo(3.5f,20.5f,6,20.5f);path.lineTo(17.5f,20.5f);path.quadTo(20,20.5f,20,18);path.lineTo(20,13);c.drawPath(path,p);path.reset();path.moveTo(18.4f,3.2f);path.lineTo(20.8f,5.6f);path.lineTo(12.2f,14.2f);path.lineTo(9,15);path.lineTo(9.8f,11.8f);path.close();c.drawPath(path,p);break;
        case "chevron.left":path.moveTo(15,4.5f);path.lineTo(7.5f,12);path.lineTo(15,19.5f);c.drawPath(path,p);break;
        case "chevron.right":path.moveTo(9,4.5f);path.lineTo(16.5f,12);path.lineTo(9,19.5f);c.drawPath(path,p);break;
        case "chevron.up":path.moveTo(4.5f,15.5f);path.lineTo(12,8);path.lineTo(19.5f,15.5f);c.drawPath(path,p);break;
        case "chevron.down":path.moveTo(4.5f,8.5f);path.lineTo(12,16);path.lineTo(19.5f,8.5f);c.drawPath(path,p);break;
        case "star":for(int k=0;k<10;k++){double a=Math.PI*2*k/10-Math.PI/2;float r=k%2==0?9.5f:4.1f;float x=12+(float)Math.cos(a)*r,y=12.6f+(float)Math.sin(a)*r;if(k==0)path.moveTo(x,y);else path.lineTo(x,y);}path.close();c.drawPath(path,p);break;
        case "clip":path.moveTo(16.5f,9);path.lineTo(10,15.5f);path.cubicTo(8.9f,16.6f,7.4f,16.6f,6.6f,15.6f);path.cubicTo(5.7f,14.6f,5.9f,13.2f,6.8f,12.3f);path.lineTo(14.2f,4.9f);path.cubicTo(15.9f,3.2f,18.4f,3.3f,19.8f,4.8f);path.cubicTo(21.2f,6.3f,21.1f,8.6f,19.6f,10.1f);path.lineTo(11.4f,18.3f);path.cubicTo(9,20.7f,5.3f,20.8f,3.4f,18.6f);path.cubicTo(1.6f,16.6f,1.9f,13.5f,3.9f,11.5f);path.lineTo(10.6f,4.8f);p.setStyle(Paint.Style.STROKE);c.drawPath(path,p);break;
        case "person":c.drawCircle(12,8,4,p);path.moveTo(4,20.5f);path.cubicTo(4,15.8f,7.6f,13.5f,12,13.5f);path.cubicTo(16.4f,13.5f,20,15.8f,20,20.5f);if(fill)path.close();c.drawPath(path,p);break;
        case "cart":path.moveTo(2,3.5f);path.lineTo(5,3.5f);path.lineTo(7.4f,15);path.lineTo(18.6f,15);path.lineTo(21,6.5f);path.lineTo(5.8f,6.5f);if(fill){p.setStyle(Paint.Style.STROKE);c.drawPath(path,p);p.setStyle(Paint.Style.FILL);path2.reset();path2.moveTo(5.8f,6.5f);path2.lineTo(21,6.5f);path2.lineTo(18.6f,15);path2.lineTo(7.4f,15);path2.close();c.drawPath(path2,p);}else c.drawPath(path,p);p.setStyle(Paint.Style.FILL);c.drawCircle(8.6f,19.3f,1.6f,p);c.drawCircle(17.2f,19.3f,1.6f,p);break;
        case "megaphone":path.moveTo(3.5f,9.5f);path.lineTo(3.5f,14.5f);path.lineTo(7.5f,14.5f);path.lineTo(17.5f,19.5f);path.lineTo(17.5f,4.5f);path.lineTo(7.5f,9.5f);path.close();c.drawPath(path,p);p.setStyle(Paint.Style.STROKE);c.drawLine(7.5f,14.5f,9.2f,20,p);c.drawLine(20.3f,9.5f,20.3f,14.5f,p);break;
        case "tag":path.moveTo(3.5f,4.8f);path.lineTo(3.5f,11.3f);path.lineTo(12.7f,20.5f);path.lineTo(20.5f,12.7f);path.lineTo(11.3f,3.5f);path.lineTo(4.8f,3.5f);path.close();c.drawPath(path,p);p.setStyle(Paint.Style.FILL);if(fill)knock(true);c.drawCircle(8,8,1.6f,p);knock(false);break;
        case "tray":path.moveTo(3,13.5f);path.lineTo(5.6f,5);path.lineTo(18.4f,5);path.lineTo(21,13.5f);path.lineTo(21,18.5f);path.quadTo(21,20,19.5f,20);path.lineTo(4.5f,20);path.quadTo(3,20,3,18.5f);path.close();c.drawPath(path,p);path.reset();path.moveTo(3,13.5f);path.lineTo(8,13.5f);path.quadTo(8.5f,16,12,16);path.quadTo(15.5f,16,16,13.5f);path.lineTo(21,13.5f);c.drawPath(path,p);break;
        case "paperplane":path.moveTo(21,3);path.lineTo(2.8f,10.6f);path.lineTo(10,13.8f);path.lineTo(13.4f,21.2f);path.close();if(fill){c.drawPath(path,p);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.4f);knock(true);c.drawLine(21,3,10,13.8f,p);knock(false);}else{c.drawPath(path,p);c.drawLine(21,3,10,13.8f,p);}break;
        case "doc":path.moveTo(14,3);path.lineTo(6.5f,3);path.quadTo(4.75f,3,4.75f,4.75f);path.lineTo(4.75f,19.25f);path.quadTo(4.75f,21,6.5f,21);path.lineTo(17.5f,21);path.quadTo(19.25f,21,19.25f,19.25f);path.lineTo(19.25f,8.2f);path.close();c.drawPath(path,p);path.reset();path.moveTo(14,3);path.lineTo(14,8.2f);path.lineTo(19.25f,8.2f);c.drawPath(path,p);if(!fill){c.drawLine(8.5f,12.5f,15.5f,12.5f,p);c.drawLine(8.5f,16,15.5f,16,p);}break;
        case "search":c.drawCircle(10.5f,10.5f,6.5f,p);c.drawLine(15.4f,15.4f,20.2f,20.2f,p);break;
        case "filter":c.drawCircle(12,12,9.5f,p);c.drawLine(7.5f,9,16.5f,9,p);c.drawLine(9,12.3f,15,12.3f,p);c.drawLine(10.6f,15.6f,13.4f,15.6f,p);break;
        case "filter.fill":c.drawCircle(12,12,10,p);p.setStyle(Paint.Style.STROKE);knock(true);c.drawLine(7.5f,9,16.5f,9,p);c.drawLine(9,12.3f,15,12.3f,p);c.drawLine(10.6f,15.6f,13.4f,15.6f,p);knock(false);break;
        case "check":path.moveTo(5,12.5f);path.lineTo(10,17.5f);path.lineTo(19.5f,6.5f);c.drawPath(path,p);break;
        case "checkcircle":c.drawCircle(12,12,10,p);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2f);int was=p.getColor();p.setColor(0xFFFFFFFF);path.moveTo(7.3f,12.4f);path.lineTo(10.6f,15.6f);path.lineTo(16.8f,8.8f);c.drawPath(path,p);p.setColor(was);break;
        case "circle":c.drawCircle(12,12,9.6f,p);break;
        case "xmark":c.drawLine(6,6,18,18,p);c.drawLine(18,6,6,18,p);break;
        case "xmark.circle":c.drawCircle(12,12,10,p);p.setStyle(Paint.Style.STROKE);knock(true);c.drawLine(8.6f,8.6f,15.4f,15.4f,p);c.drawLine(15.4f,8.6f,8.6f,15.4f,p);knock(false);break;
        case "plus":c.drawLine(12,4.5f,12,19.5f,p);c.drawLine(4.5f,12,19.5f,12,p);break;
        case "arrow.up":c.drawLine(12,19,12,5.5f,p);path.moveTo(6,11);path.lineTo(12,5);path.lineTo(18,11);c.drawPath(path,p);break;
        case "arrow.down":c.drawLine(12,5,12,18.5f,p);path.moveTo(6,13);path.lineTo(12,19);path.lineTo(18,13);c.drawPath(path,p);break;
        case "bell":path.moveTo(6,16.5f);path.lineTo(6,11);path.cubicTo(6,7.5f,8.5f,5,12,5);path.cubicTo(15.5f,5,18,7.5f,18,11);path.lineTo(18,16.5f);path.lineTo(19.5f,18);path.lineTo(4.5f,18);path.close();c.drawPath(path,p);c.drawLine(10.5f,20.5f,13.5f,20.5f,p);break;
        case "gear":c.drawCircle(12,12,3.2f,p);for(int i=0;i<8;i++){c.save();c.rotate(i*45,12,12);c.drawLine(12,3.2f,12,5.6f,p);c.restore();}c.drawCircle(12,12,6.6f,p);break;
        case "undo":path.moveTo(8,4.5f);path.lineTo(3.5f,9);path.lineTo(8,13.5f);c.drawPath(path,p);path.reset();path.moveTo(4,9);path.lineTo(14.5f,9);path.cubicTo(18,9,20.5f,11.5f,20.5f,14.8f);path.cubicTo(20.5f,18,18,20.5f,14.5f,20.5f);path.lineTo(10,20.5f);c.drawPath(path,p);break;
        case "photo":c.drawRoundRect(3,5,21,19,2.6f,2.6f,p);c.drawCircle(9,10,1.8f,p);path.moveTo(3.5f,17);path.lineTo(9.5f,12);path.lineTo(13.5f,15.5f);path.lineTo(16,13.5f);path.lineTo(20.5f,17.2f);c.drawPath(path,p);break;
        case "download":c.drawCircle(12,12,9.5f,p);c.drawLine(12,7,12,16,p);path.moveTo(8,12.5f);path.lineTo(12,16.5f);path.lineTo(16,12.5f);c.drawPath(path,p);break;
        case "person.crop":c.drawCircle(12,12,9.5f,p);c.drawCircle(12,10,3.2f,p);path.moveTo(6.2f,18.3f);path.cubicTo(7.4f,15.8f,9.5f,14.6f,12,14.6f);path.cubicTo(14.5f,14.6f,16.6f,15.8f,17.8f,18.3f);c.drawPath(path,p);break;
        case "bellslash":path.moveTo(6,16.5f);path.lineTo(6,11);path.cubicTo(6,7.5f,8.5f,5,12,5);path.cubicTo(15.5f,5,18,7.5f,18,11);path.lineTo(18,16.5f);path.lineTo(19.5f,18);path.lineTo(4.5f,18);path.close();c.drawPath(path,p);c.drawLine(4,4,20,20,p);break;
        case "list":for(int k=0;k<3;k++){c.drawLine(8.5f,6.5f+k*5.5f,20.5f,6.5f+k*5.5f,p);p.setStyle(Paint.Style.FILL);c.drawCircle(4.5f,6.5f+k*5.5f,1.3f,p);p.setStyle(Paint.Style.STROKE);}break;
        case "grid":for(int i=0;i<2;i++)for(int j=0;j<2;j++)c.drawRoundRect(4+i*9,4+j*9,11+i*9,11+j*9,2.2f,2.2f,p);break;
        case "eye":path.moveTo(2.5f,12);path.cubicTo(5,7,8.5f,5,12,5);path.cubicTo(15.5f,5,19,7,21.5f,12);path.cubicTo(19,17,15.5f,19,12,19);path.cubicTo(8.5f,19,5,17,2.5f,12);path.close();c.drawPath(path,p);c.drawCircle(12,12,3.3f,p);break;
        default:c.drawCircle(12,12,8,p);
      }
      p.setAlpha(alpha);c.restore();
    }
    @Override public void setAlpha(int a){p.setAlpha(a);invalidateSelf();}
    @Override public void setColorFilter(ColorFilter f){p.setColorFilter(f);}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
  }
  static ImageView glyph(Context c,String name,int color,int sizeDp){ImageView v=new ImageView(c);v.setImageDrawable(icon(c,name,color));v.setScaleType(ImageView.ScaleType.FIT_CENTER);int pad=Math.max(0,dp(c,(44-sizeDp)/2f));v.setPadding(pad,pad,pad,pad);return v;}

  // ------------------------------------------------------------------------------------------------------------
  // Avatars: monogram on a colour derived from the address; gradients are cached so drawing allocates nothing.
  static final int[][] AVATAR={{0xFFA0A7B4,0xFF7D8491},{0xFFF0B36A,0xFFD9853B},{0xFF85C6F2,0xFF4D97D6},{0xFF9ED987,0xFF62AE57},{0xFFE79AC2,0xFFC2649A},{0xFFB7A3EF,0xFF8A6DD6},{0xFFF19B8E,0xFFD46557},{0xFF8CD3CC,0xFF4FA59C},{0xFFE3CB78,0xFFBF9F3E},{0xFF9AB0E6,0xFF6680C2}};
  static int avatarIndex(String addr){if(addr==null||addr.isEmpty())return 0;int h=0;for(int i=0;i<addr.length();i++)h=h*31+addr.charAt(i);return 1+Math.floorMod(h,AVATAR.length-1);}
  static String initials(String name,String addr){
    String n=name==null?"":name.replaceAll("[\"'()\\[\\]<>]","").trim();
    if(n.isEmpty()||n.contains("@")){String a=addr==null?"":addr;int at=a.indexOf('@');String local=at>0?a.substring(0,at):a;return local.isEmpty()?"":local.substring(0,1).toUpperCase(Locale.ROOT);}
    String[] parts=n.split("[\\s,._-]+");StringBuilder b=new StringBuilder();
    for(String p:parts){if(p.isEmpty())continue;int cp=p.codePointAt(0);if(!Character.isLetterOrDigit(cp))continue;b.appendCodePoint(Character.toUpperCase(cp));if(b.length()>=2)break;}
    if(parts.length>2&&b.length()==2){String last=parts[parts.length-1];if(!last.isEmpty()&&Character.isLetter(last.codePointAt(0))){b.setLength(0);b.appendCodePoint(Character.toUpperCase(parts[0].codePointAt(0)));b.appendCodePoint(Character.toUpperCase(last.codePointAt(0)));}}
    return b.toString();
  }
  static final class Avatar {
    final Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG),text;final LinearGradient[] shaders=new LinearGradient[AVATAR.length];float size;
    Avatar(Context c,float textSp){text=textPaint(c,textSp,620,0xFFFFFFFF);text.setTextAlign(Paint.Align.CENTER);text.setLetterSpacing(0.02f);}
    void draw(Canvas c,float cx,float cy,float r,int index,String initials){
      if(size!=r){size=r;for(int i=0;i<shaders.length;i++)shaders[i]=null;}
      if(shaders[index]==null)shaders[index]=new LinearGradient(0,-r,0,r,AVATAR[index][0],AVATAR[index][1],Shader.TileMode.CLAMP);
      c.save();c.translate(cx,cy);fill.setShader(shaders[index]);c.drawCircle(0,0,r,fill);
      if(initials!=null&&!initials.isEmpty()){c.drawText(initials,0,-(text.ascent()+text.descent())/2f,text);}
      else{fill.setShader(null);fill.setColor(0xE6FFFFFF);c.drawCircle(0,-r*0.22f,r*0.3f,fill);c.drawOval(-r*0.55f,r*0.18f,r*0.55f,r*1.05f,fill);}
      c.restore();
    }
  }
  /** A standalone avatar view for headers and cards. */
  static View avatarView(Context c,String name,String addr,int sizeDp){
    String ini=initials(name,addr);int idx=avatarIndex(addr);
    View v=new View(c){final Avatar a=new Avatar(c,sizeDp*0.4f);@Override protected void onDraw(Canvas cv){float r=Math.min(getWidth(),getHeight())/2f;a.draw(cv,getWidth()/2f,getHeight()/2f,r,idx,ini);}};
    v.setLayoutParams(new ViewGroup.LayoutParams(dp(c,sizeDp),dp(c,sizeDp)));return v;
  }

  // ------------------------------------------------------------------------------------------------------------
  // A bar that blurs whatever scrolls beneath it, like iPhone's chrome material. The source is recorded into a node
  // each draw (children are reused display lists, so this is cheap) and blurred on the GPU.
  static class BlurBar extends FrameLayout {
    View source;final RenderNode node=new RenderNode("mail-bar");float material=1f;final Paint tint=new Paint(),hair=new Paint();final boolean top;
    BlurBar(Context c,View source,boolean top){
      super(c);this.source=source;this.top=top;setWillNotDraw(false);setClipChildren(false);
      float r=dp(c,26);node.setRenderEffect(RenderEffect.createBlurEffect(r,r,Shader.TileMode.CLAMP));
      tint.setColor(0xC8141416);hair.setColor(0x33FFFFFF);setClickable(true);
    }
    void material(float m){m=Math.max(0,Math.min(1,m));if(Math.abs(m-material)>0.004f){material=m;invalidate();}}
    @Override protected void dispatchDraw(Canvas c){
      int w=getWidth(),h=getHeight();
      if(material>0.01f){
        if(source!=null&&c.isHardwareAccelerated()&&source.getWidth()>0&&w>0&&h>0){
          // A scrolling view's own scroll offset is applied by its parent's display list, so apply it here too.
          float dx=getLeft()+getTranslationX()-source.getLeft()-source.getTranslationX(),dy=getTop()+getTranslationY()-source.getTop()-source.getTranslationY();
          node.setPosition(0,0,w,h);RecordingCanvas rc=node.beginRecording(w,h);
          try{rc.drawColor(BG);rc.translate(-dx-source.getScrollX(),-dy-source.getScrollY());source.draw(rc);}finally{node.endRecording();}
          node.setAlpha(material);c.drawRenderNode(node);
        }
        tint.setAlpha((int)(0xC8*material));c.drawRect(0,0,w,h,tint);
        hair.setAlpha((int)(0x2E*material));float t=Math.max(1,getResources().getDisplayMetrics().density*0.33f);
        if(top)c.drawRect(0,h-t,w,h,hair);else c.drawRect(0,0,w,t,hair);
      }
      super.dispatchDraw(c);
    }
  }

  // ------------------------------------------------------------------------------------------------------------
  /** Blue text button, like a UIBarButtonItem. */
  static TextView barButton(Context c,String text,boolean bold,Runnable run){
    TextView t=Glint.text(c,text,17,bold?620:430,BLUE);t.setGravity(Gravity.CENTER_VERTICAL);t.setPadding(dp(c,8),0,dp(c,8),0);t.setMinHeight(dp(c,44));
    t.setOnClickListener(v->{if(run!=null)run.run();});pressFade(t);t.setContentDescription(text);return t;
  }
  static ImageView barIcon(Context c,String glyph,String description,Runnable run){
    ImageView v=new ImageView(c);v.setImageDrawable(icon(c,glyph,BLUE));int p=dp(c,10);v.setPadding(p,p,p,p);v.setContentDescription(description);v.setOnClickListener(x->{if(run!=null)run.run();});pressFade(v);return v;
  }
  /** iPhone bar buttons dim while touched instead of scaling. */
  static void pressFade(View v){v.setOnTouchListener((view,e)->{switch(e.getActionMasked()){case MotionEvent.ACTION_DOWN:view.animate().cancel();view.setAlpha(0.35f);break;case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:if(StudioMotion.enabled(view.getContext()))view.animate().alpha(view.isEnabled()?1f:0.35f).setDuration(220).start();else view.setAlpha(1);break;}return false;});}
  static View hairline(Context c){View v=new View(c);v.setBackgroundColor(SEPARATOR);v.setLayoutParams(new LinearLayout.LayoutParams(-1,Math.max(1,Math.round(c.getResources().getDisplayMetrics().density*0.33f))));return v;}
  static GradientDrawable round(int color,float radiusPx){GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(radiusPx);return g;}

  // ------------------------------------------------------------------------------------------------------------
  // Menus: iPhone's context/pull-down menu, springing out of the control that opened it.
  static final class Item {
    final String label,glyph;final Runnable run;boolean destructive,checked,disabled,section;String subtitle;
    Item(String label,String glyph,Runnable run){this.label=label;this.glyph=glyph;this.run=run;}
    Item red(){destructive=true;return this;} Item check(boolean c){checked=c;return this;} Item sub(String s){subtitle=s;return this;} Item off(boolean d){disabled=d;return this;}
    static Item divider(){Item i=new Item(null,null,null);i.section=true;return i;}
  }
  static final class Menu extends FrameLayout {
    final LinearLayout card;final View scrim;final Spring prog;boolean closing;Runnable onClose;float pivotX,pivotY;View blurTarget;
    Menu(Context c,ArrayList<Item> items,int menuWidthDp){
      super(c);setClickable(true);
      scrim=new View(c);scrim.setBackgroundColor(0x40000000);scrim.setOnClickListener(v->dismiss(null));addView(scrim,new LayoutParams(-1,-1));
      card=new LinearLayout(c);card.setOrientation(LinearLayout.VERTICAL);card.setBackground(round(0xF0252528,dp(c,14)));card.setClipToOutline(true);card.setElevation(dp(c,24));
      for(Item it:items){
        if(it.section){View sep=new View(c);sep.setBackgroundColor(0xFF121214);card.addView(sep,new LinearLayout.LayoutParams(-1,dp(c,7)));continue;}
        if(card.getChildCount()>0&&!(card.getChildAt(card.getChildCount()-1).getTag()==null)){card.addView(hairline(c));}
        LinearLayout row=new LinearLayout(c);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(c,16),0,dp(c,14),0);row.setMinimumHeight(dp(c,46));row.setTag("row");
        if(it.checked){ImageView ck=new ImageView(c);ck.setImageDrawable(icon(c,"check",LABEL));row.addView(ck,new LinearLayout.LayoutParams(dp(c,16),dp(c,16)));((LinearLayout.LayoutParams)ck.getLayoutParams()).rightMargin=dp(c,10);}
        LinearLayout words=new LinearLayout(c);words.setOrientation(LinearLayout.VERTICAL);
        TextView t=Glint.text(c,it.label,17,430,it.disabled?LABEL3:it.destructive?RED:LABEL);t.setSingleLine();t.setEllipsize(TextUtils.TruncateAt.END);words.addView(t);
        if(it.subtitle!=null){TextView s=Glint.text(c,it.subtitle,13,430,LABEL2);s.setSingleLine();s.setEllipsize(TextUtils.TruncateAt.END);s.setPadding(0,dp(c,2),0,0);words.addView(s);}
        row.addView(words,new LinearLayout.LayoutParams(0,-2,1));
        if(it.glyph!=null){ImageView g=new ImageView(c);g.setImageDrawable(icon(c,it.glyph,it.disabled?LABEL3:it.destructive?RED:LABEL));row.addView(g,new LinearLayout.LayoutParams(dp(c,21),dp(c,21)));}
        row.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x22FFFFFF),null,new android.graphics.drawable.ColorDrawable(0xFFFFFFFF)));
        if(!it.disabled)row.setOnClickListener(v->{Haptics.tick(v);dismiss(it.run);});
        row.setPadding(row.getPaddingLeft(),dp(c,it.subtitle!=null?8:0),row.getPaddingRight(),dp(c,it.subtitle!=null?8:0));
        card.addView(row,new LinearLayout.LayoutParams(-1,-2));
      }
      addView(card,new LayoutParams(dp(c,menuWidthDp),-2));
      prog=new Spring(this,0,this::apply,0.002f).tune(new float[]{0.36f,0.8f});
    }
    void apply(float p){float q=Math.max(0,Math.min(1,p));scrim.setAlpha(q);card.setAlpha(Math.min(1,q*1.6f));float s=0.3f+0.7f*p;card.setPivotX(pivotX);card.setPivotY(pivotY);card.setScaleX(s);card.setScaleY(s);
      if(blurTarget!=null){float r=dp(getContext(),10)*q;blurTarget.setRenderEffect(r<0.5f?null:RenderEffect.createBlurEffect(r,r,Shader.TileMode.CLAMP));}}
    /** Shows the menu beside an anchor (a rect in this host's coordinates). */
    void show(FrameLayout host,Rect anchor,boolean preferAbove){
      host.addView(this,new LayoutParams(-1,-1));Context c=getContext();
      card.measure(MeasureSpec.makeMeasureSpec(dp(c,250),MeasureSpec.AT_MOST),MeasureSpec.makeMeasureSpec(host.getHeight(),MeasureSpec.AT_MOST));
      int w=((LayoutParams)card.getLayoutParams()).width,h=card.getMeasuredHeight();int margin=dp(c,10);
      int x=anchor.centerX()>host.getWidth()/2?anchor.right-w:anchor.left;x=Math.max(margin,Math.min(host.getWidth()-w-margin,x));
      boolean above=preferAbove?anchor.top-h-margin>dp(c,40):anchor.bottom+h+margin>host.getHeight()-dp(c,30);
      int y=above?anchor.top-h-dp(c,8):anchor.bottom+dp(c,8);y=Math.max(dp(c,40),Math.min(host.getHeight()-h-margin,y));
      LayoutParams lp=(LayoutParams)card.getLayoutParams();lp.leftMargin=x;lp.topMargin=y;card.setLayoutParams(lp);
      pivotX=Math.max(0,Math.min(w,anchor.centerX()-x));pivotY=above?h:0;
      Haptics.tick(host);
      if(!StudioMotion.enabled(c)){prog.snap(1);return;}
      apply(0);prog.to(1);
    }
    void dismiss(Runnable then){
      if(closing)return;closing=true;
      prog.tune(new float[]{0.24f,1f}).to(0,()->{ViewGroup p=(ViewGroup)getParent();if(p!=null)p.removeView(this);if(blurTarget!=null)blurTarget.setRenderEffect(null);if(onClose!=null)onClose.run();});
      if(then!=null)post(then);
    }
  }
  static Rect rectIn(View v,View host){int[] a=new int[2],b=new int[2];v.getLocationInWindow(a);host.getLocationInWindow(b);return new Rect(a[0]-b[0],a[1]-b[1],a[0]-b[0]+v.getWidth(),a[1]-b[1]+v.getHeight());}

  /** iPhone alert: title, message and stacked or side-by-side buttons; appears scaling down into place. */
  static void alert(FrameLayout host,String title,String message,String[] buttons,int destructiveIndex,int boldIndex,java.util.function.IntConsumer choose){
    Context c=host.getContext();FrameLayout layer=new FrameLayout(c);layer.setClickable(true);layer.setTag("alert");View dim=new View(c);dim.setBackgroundColor(0x66000000);layer.addView(dim,new FrameLayout.LayoutParams(-1,-1));
    LinearLayout box=new LinearLayout(c);box.setOrientation(LinearLayout.VERTICAL);box.setBackground(round(0xF2252528,dp(c,14)));box.setClipToOutline(true);
    LinearLayout words=new LinearLayout(c);words.setOrientation(LinearLayout.VERTICAL);words.setPadding(dp(c,16),dp(c,19),dp(c,16),dp(c,18));
    TextView t=Glint.text(c,title,17,640,LABEL);t.setGravity(Gravity.CENTER);words.addView(t);
    if(message!=null&&!message.isEmpty()){TextView m=Glint.text(c,message,13,430,LABEL);m.setGravity(Gravity.CENTER);m.setPadding(0,dp(c,4),0,0);m.setLineSpacing(0,1.15f);words.addView(m);}
    box.addView(words);box.addView(hairline(c));
    boolean row=buttons.length==2;LinearLayout bar=new LinearLayout(c);bar.setOrientation(row?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
    Spring[] s=new Spring[1];boolean[] done={false};
    Runnable close=()->{};
    for(int i=0;i<buttons.length;i++){final int idx=i;
      if(i>0){View sep=new View(c);sep.setBackgroundColor(SEPARATOR);int px=Math.max(1,Math.round(c.getResources().getDisplayMetrics().density*0.33f));bar.addView(sep,row?new LinearLayout.LayoutParams(px,-1):new LinearLayout.LayoutParams(-1,px));}
      TextView b=Glint.text(c,buttons[i],17,i==boldIndex?640:430,i==destructiveIndex?RED:BLUE);b.setGravity(Gravity.CENTER);b.setMinHeight(dp(c,44));
      b.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x22FFFFFF),null,new android.graphics.drawable.ColorDrawable(0xFFFFFFFF)));
      b.setOnClickListener(v->{if(done[0])return;done[0]=true;s[0].tune(new float[]{0.22f,1f}).to(0,()->host.removeView(layer));if(choose!=null)choose.accept(idx);});
      bar.addView(b,row?new LinearLayout.LayoutParams(0,dp(c,44),1):new LinearLayout.LayoutParams(-1,dp(c,44)));}
    box.addView(bar);
    FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(dp(c,272),-2,Gravity.CENTER);layer.addView(box,lp);host.addView(layer,new FrameLayout.LayoutParams(-1,-1));
    s[0]=new Spring(layer,0,v->{dim.setAlpha(Math.max(0,Math.min(1,v)));box.setAlpha(Math.max(0,Math.min(1,v)));float sc=done[0]?1f:1.18f-0.18f*v;box.setScaleX(sc);box.setScaleY(sc);},0.002f).tune(new float[]{0.32f,0.9f});
    s[0].to(1);
  }

  // ------------------------------------------------------------------------------------------------------------
  /** iPhone's activity indicator: eight tapered spokes; `reveal` draws them in as you pull. */
  static final class Spinner {
    final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);float r;
    Spinner(Context c){p.setColor(0xFF9A9AA0);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeWidth(dp(c,2.6f));r=dp(c,10);}
    void draw(Canvas c,float cx,float cy,float reveal,long now,boolean spinning){
      int spokes=8;int head=spinning?(int)((now/1_000_000L/95)%spokes):0;int shown=spinning?spokes:(int)Math.floor(Math.max(0,Math.min(1,reveal))*spokes+0.001f);
      for(int i=0;i<shown;i++){double a=-Math.PI/2+i*2*Math.PI/spokes;float x0=cx+(float)Math.cos(a)*r*0.48f,y0=cy+(float)Math.sin(a)*r*0.48f,x1=cx+(float)Math.cos(a)*r,y1=cy+(float)Math.sin(a)*r;
        int age=spinning?Math.floorMod(head-i,spokes):0;p.setAlpha(spinning?Math.max(60,255-age*28):220);c.drawLine(x0,y0,x1,y1,p);}
    }
  }

  // ------------------------------------------------------------------------------------------------------------
  /** iOS 18 category bar: the chosen pill opens to show its name in its colour; the others shrink to glass icons. */
  static final class CategoryBar extends View {
    interface Pick{void pick(int index);}
    final String[] glyphs={"person.fill","cart.fill","megaphone.fill","tag.fill"};
    final Icon[] icons=new Icon[4];final float[] open=new float[4];final Spring[] springs=new Spring[4];
    final Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG),rim=new Paint(Paint.ANTI_ALIAS_FLAG),label;final RectF r=new RectF();
    final int[] unread=new int[4];final Paint badge=new Paint(Paint.ANTI_ALIAS_FLAG);
    int selected=0;Pick pick;float gap,collapsed,iconSize;int downIndex=-1;float pressScale=1f;Spring press;
    CategoryBar(Context c){
      super(c);for(int i=0;i<4;i++){icons[i]=new Icon(glyphs[i],0xFFFFFFFF);final int k=i;open[i]=i==0?1:0;springs[i]=new Spring(this,open[i],v->{open[k]=v;invalidate();},0.001f).tune(new float[]{0.42f,0.82f});}
      label=textPaint(c,15,620,0xFFFFFFFF);rim.setStyle(Paint.Style.STROKE);rim.setStrokeWidth(Math.max(1,dp(c,0.7f)));
      gap=dp(c,8);collapsed=dp(c,58);iconSize=dp(c,19);setClickable(true);
      press=new Spring(this,1,v->{pressScale=v;invalidate();},0.0008f);
      setContentDescription("Mail categories");
    }
    void select(int i,boolean animate){selected=i;for(int k=0;k<4;k++){if(animate)springs[k].to(k==i?1:0);else springs[k].snap(k==i?1:0);}
      setStateDescription(MailClassifier.NAMES[i]+" selected");}
    @Override protected void onSizeChanged(int w,int h,int ow,int oh){rim.setShader(new LinearGradient(0,0,0,h,new int[]{0x40FFFFFF,0x10FFFFFF,0x08FFFFFF},new float[]{0,.4f,1},Shader.TileMode.CLAMP));}
    float left(int i){float W=getWidth()-getPaddingLeft()-getPaddingRight();float extra=W-4*collapsed-3*gap;float sum=0;for(float o:open)sum+=Math.max(0,o);if(sum<0.001f)sum=1;
      float x=getPaddingLeft();for(int k=0;k<i;k++)x+=collapsed+extra*Math.max(0,open[k])/sum+gap;return x;}
    float width(int i){float W=getWidth()-getPaddingLeft()-getPaddingRight();float extra=W-4*collapsed-3*gap;float sum=0;for(float o:open)sum+=Math.max(0,o);if(sum<0.001f)sum=1;return collapsed+extra*Math.max(0,open[i])/sum;}
    @Override protected void onDraw(Canvas c){
      float h=getHeight()-getPaddingTop()-getPaddingBottom(),top=getPaddingTop();
      for(int i=0;i<4;i++){float x=left(i),w=width(i),o=Math.max(0,Math.min(1,open[i]));r.set(x,top,x+w,top+h);
        float s=i==downIndex?pressScale:1f;c.save();c.scale(s,s,r.centerX(),r.centerY());
        int col=MailClassifier.COLORS[i];fill.setColor(blend(0x26FFFFFF,col,o));c.drawRoundRect(r,h/2,h/2,fill);c.drawRoundRect(r,h/2,h/2,rim);
        String name=MailClassifier.NAMES[i];float tw=label.measureText(name);float content=iconSize+(dp(getContext(),7)+tw)*o;float cx=r.centerX()-content/2f;
        icons[i].color(blend(0xFFB4B4BC,0xFFFFFFFF,o));icons[i].setBounds((int)cx,(int)(r.centerY()-iconSize/2),(int)(cx+iconSize),(int)(r.centerY()+iconSize/2));icons[i].draw(c);
        if(o>0.02f){c.save();c.clipRect(r.left+h*0.25f,r.top,r.right-h*0.25f,r.bottom);label.setAlpha((int)(255*Math.min(1,o*1.4f-0.2f<0?0:o*1.4f-0.2f)));c.drawText(name,cx+iconSize+dp(getContext(),7),r.centerY()-(label.ascent()+label.descent())/2f,label);c.restore();}
        if(unread[i]>0&&i!=selected&&o<0.5f){badge.setColor(col);c.drawCircle(r.right-h*0.24f,r.top+h*0.24f,dp(getContext(),4),badge);}
        c.restore();}
    }
    static int blend(int a,int b,float t){t=Math.max(0,Math.min(1,t));int aa=a>>>24,ar=(a>>16)&255,ag=(a>>8)&255,ab=a&255,ba=b>>>24,br=(b>>16)&255,bg=(b>>8)&255,bb=b&255;
      return ((int)(aa+(ba-aa)*t)<<24)|((int)(ar+(br-ar)*t)<<16)|((int)(ag+(bg-ag)*t)<<8)|(int)(ab+(bb-ab)*t);}
    int hit(float x){for(int i=0;i<4;i++){float l=left(i);if(x>=l-gap/2&&x<=l+width(i)+gap/2)return i;}return -1;}
    @Override public boolean onTouchEvent(MotionEvent e){
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN:downIndex=hit(e.getX());if(downIndex>=0)press.tune(Spring.PRESS).to(0.94f);return true;
        case MotionEvent.ACTION_UP:{int i=hit(e.getX());press.tune(Spring.RELEASE).to(1);if(i>=0&&i==downIndex&&i!=selected){Haptics.tick(this);if(pick!=null)pick.pick(i);}return true;}
        case MotionEvent.ACTION_CANCEL:press.tune(Spring.RELEASE).to(1);return true;
      }
      return true;
    }
  }
}
