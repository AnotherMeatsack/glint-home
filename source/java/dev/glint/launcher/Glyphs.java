package dev.glint.launcher;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;

/** Resolution-independent line glyphs for interface chrome (one stroke weight, rounded joins). */
final class Glyphs extends Drawable {
  final String name;final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);final Path path=new Path();float weight=1.8f;

  static Drawable make(Context c,String name,int color){Glyphs g=new Glyphs(name,color);return g;}

  Glyphs(String name,int color){
    this.name=name;p.setColor(color);p.setStyle(Paint.Style.STROKE);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
  }

  @Override public void draw(Canvas c){
    Rect b=getBounds();float s=Math.min(b.width(),b.height())/24f;
    c.save();c.translate(b.left+(b.width()-24*s)/2f,b.top+(b.height()-24*s)/2f);c.scale(s,s);
    p.setStrokeWidth(weight);p.setStyle(Paint.Style.STROKE);path.reset();
    switch(name){
      case "search":c.drawCircle(10.5f,10.5f,6.5f,p);c.drawLine(15.3f,15.3f,20,20,p);break;
      case "gear":c.drawCircle(12,12,3.2f,p);for(int i=0;i<8;i++){c.save();c.rotate(i*45,12,12);c.drawLine(12,3.2f,12,5.6f,p);c.restore();}c.drawCircle(12,12,6.6f,p);break;
      case "globe":c.drawCircle(12,12,8.5f,p);c.drawOval(8,3.5f,16,20.5f,p);c.drawLine(3.5f,12,20.5f,12,p);break;
      case "plus":c.drawLine(12,5,12,19,p);c.drawLine(5,12,19,12,p);break;
      case "check":path.moveTo(5,12.5f);path.lineTo(10,17.5f);path.lineTo(19.5f,7);c.drawPath(path,p);break;
      case "grid":for(int i=0;i<2;i++)for(int j=0;j<2;j++)c.drawRoundRect(4+i*9,4+j*9,11+i*9,11+j*9,2.2f,2.2f,p);break;
      case "folder":path.moveTo(3.5f,8);path.lineTo(3.5f,6);path.lineTo(9.5f,6);path.lineTo(11.5f,8.2f);path.lineTo(20.5f,8.2f);path.lineTo(20.5f,18.5f);path.lineTo(3.5f,18.5f);path.close();c.drawPath(path,p);break;
      case "back":path.moveTo(15,5);path.lineTo(8,12);path.lineTo(15,19);c.drawPath(path,p);break;
      case "bolt":path.moveTo(13.5f,3);path.lineTo(5.5f,13.5f);path.lineTo(11.5f,13.5f);path.lineTo(10.5f,21);path.lineTo(18.5f,10.5f);path.lineTo(12.5f,10.5f);path.close();p.setStyle(Paint.Style.FILL);c.drawPath(path,p);break;
      case "out":path.moveTo(8,16);path.lineTo(16,8);path.moveTo(9.5f,8);path.lineTo(16,8);path.lineTo(16,14.5f);c.drawPath(path,p);break;
      case "stack":c.drawRoundRect(5,9,19,20,3,3,p);c.drawLine(7,6.5f,17,6.5f,p);c.drawLine(9,4,15,4,p);break;
      case "photo":c.drawRoundRect(3.5f,5,20.5f,19,3,3,p);c.drawCircle(9,10,1.8f,p);path.moveTo(4,17);path.lineTo(10,12);path.lineTo(14,15.5f);path.lineTo(16.5f,13.5f);path.lineTo(20,16.5f);c.drawPath(path,p);break;
      case "chevron":path.moveTo(9,5);path.lineTo(16,12);path.lineTo(9,19);c.drawPath(path,p);break;
      case "close":c.drawLine(6,6,18,18,p);c.drawLine(18,6,6,18,p);break;
      case "share":path.moveTo(12,3.5f);path.lineTo(12,14.5f);path.moveTo(8,7.5f);path.lineTo(12,3.5f);path.lineTo(16,7.5f);c.drawPath(path,p);path.reset();path.moveTo(8.5f,10);path.lineTo(5.5f,10);path.lineTo(5.5f,20.5f);path.lineTo(18.5f,20.5f);path.lineTo(18.5f,10);path.lineTo(15.5f,10);c.drawPath(path,p);break;
      case "info":c.drawCircle(12,12,8.5f,p);c.drawLine(12,11,12,16.5f,p);p.setStyle(Paint.Style.FILL);c.drawCircle(12,7.8f,1.1f,p);break;
      case "minus":c.drawLine(6,12,18,12,p);break;
      case "trash":c.drawLine(4.5f,6.5f,19.5f,6.5f,p);path.moveTo(9.5f,6.5f);path.lineTo(9.5f,4);path.lineTo(14.5f,4);path.lineTo(14.5f,6.5f);c.drawPath(path,p);path.reset();path.moveTo(6.5f,6.5f);path.lineTo(7.5f,20);path.lineTo(16.5f,20);path.lineTo(17.5f,6.5f);c.drawPath(path,p);break;
      case "edit":c.drawRoundRect(4,4,20,20,5,5,p);c.drawLine(8,12,16,12,p);c.drawLine(12,8,12,16,p);break;
      case "assistant":path.moveTo(12,3.5f);path.quadTo(13,11,20.5f,12);path.quadTo(13,13,12,20.5f);path.quadTo(11,13,3.5f,12);path.quadTo(11,11,12,3.5f);c.drawPath(path,p);break;
      case "spark":c.drawCircle(12,12,3,p);for(int i=0;i<6;i++){c.save();c.rotate(i*60,12,12);c.drawLine(12,3.5f,12,6.5f,p);c.restore();}break;
      case "play":p.setStyle(Paint.Style.FILL);path.moveTo(8,5);path.lineTo(19,12);path.lineTo(8,19);path.close();c.drawPath(path,p);break;
      case "pause":p.setStyle(Paint.Style.FILL);c.drawRoundRect(6.5f,5,10,19,1.3f,1.3f,p);c.drawRoundRect(14,5,17.5f,19,1.3f,1.3f,p);break;
      case "next":p.setStyle(Paint.Style.FILL);path.moveTo(4,6);path.lineTo(12,12);path.lineTo(4,18);path.close();path.moveTo(12,6);path.lineTo(20,12);path.lineTo(12,18);path.close();c.drawPath(path,p);break;
      case "prev":p.setStyle(Paint.Style.FILL);path.moveTo(20,6);path.lineTo(12,12);path.lineTo(20,18);path.close();path.moveTo(12,6);path.lineTo(4,12);path.lineTo(12,18);path.close();c.drawPath(path,p);break;
      case "calendar":c.drawRoundRect(4,5.5f,20,20,3,3,p);c.drawLine(4,10,20,10,p);c.drawLine(8.5f,3.5f,8.5f,7,p);c.drawLine(15.5f,3.5f,15.5f,7,p);break;
      case "bell":path.moveTo(6,16.5f);path.lineTo(6,11);path.cubicTo(6,7.5f,8.5f,5,12,5);path.cubicTo(15.5f,5,18,7.5f,18,11);path.lineTo(18,16.5f);path.lineTo(19.5f,18);path.lineTo(4.5f,18);path.close();c.drawPath(path,p);c.drawLine(10.5f,20.5f,13.5f,20.5f,p);break;
      case "cloud":path.moveTo(7.5f,18.5f);path.cubicTo(4.6f,18.5f,3,16.4f,3.3f,14.1f);path.cubicTo(3.6f,11.9f,5.6f,10.5f,7.7f,10.9f);path.cubicTo(8.4f,7.7f,11,5.7f,14,6);path.cubicTo(17.2f,6.4f,19.3f,9.1f,19,12.2f);path.cubicTo(20.8f,12.6f,21.8f,14.2f,21.5f,15.9f);path.cubicTo(21.2f,17.5f,19.9f,18.5f,18.3f,18.5f);path.close();c.drawPath(path,p);break;
      case "rain":path.moveTo(7.5f,15);path.cubicTo(4.6f,15,3,13,3.3f,10.8f);path.cubicTo(3.6f,8.6f,5.6f,7.3f,7.7f,7.7f);path.cubicTo(8.4f,4.7f,11,2.9f,14,3.2f);path.cubicTo(17.2f,3.6f,19.3f,6.2f,19,9.2f);path.cubicTo(20.8f,9.6f,21.8f,11.1f,21.5f,12.7f);path.cubicTo(21.2f,14.2f,19.9f,15,18.3f,15);path.close();c.drawPath(path,p);c.drawLine(9,18,8,21,p);c.drawLine(13,18,12,21,p);c.drawLine(17,18,16,21,p);break;
      case "sun":c.drawCircle(12,12,4,p);for(int i=0;i<8;i++){c.save();c.rotate(i*45,12,12);c.drawLine(12,2.8f,12,5,p);c.restore();}break;
      case "camera":c.drawRoundRect(3.5f,7,20.5f,19,3,3,p);path.moveTo(8.5f,7);path.lineTo(10,4.8f);path.lineTo(14,4.8f);path.lineTo(15.5f,7);c.drawPath(path,p);c.drawCircle(12,13,3.6f,p);break;
      case "watch":c.drawRoundRect(6.5f,6,17.5f,18,3.5f,3.5f,p);c.drawLine(9,6,9.5f,3,p);c.drawLine(15,6,14.5f,3,p);c.drawLine(9,18,9.5f,21,p);c.drawLine(15,18,14.5f,21,p);break;
      case "mac":c.drawRoundRect(4,5,20,16,2,2,p);c.drawLine(2.5f,19,21.5f,19,p);break;
      case "wave":for(int i=0;i<4;i++){float h=new float[]{6,12,9,4}[i];c.drawLine(6+i*4,12-h/2,6+i*4,12+h/2,p);}break;
      default:c.drawCircle(12,12,7,p);
    }
    c.restore();
  }
  @Override public void setAlpha(int a){p.setAlpha(a);}
  @Override public void setColorFilter(ColorFilter f){p.setColorFilter(f);}
  @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
  @Override public int getIntrinsicWidth(){return 72;}
  @Override public int getIntrinsicHeight(){return 72;}
}
