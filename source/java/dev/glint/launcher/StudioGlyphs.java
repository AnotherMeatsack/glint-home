package dev.glint.launcher;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;
final class StudioGlyphs {
 static Drawable make(Context context,String name,boolean selected){Bitmap b=Bitmap.createBitmap(96,96,Bitmap.Config.ARGB_8888);Canvas c=new Canvas(b);c.scale(3,3);Paint p=new Paint(3);p.setColor(selected?0xfff4ecff:0xffd0cddf);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.9f);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);Path x=new Path();String key=name.toLowerCase();
  if(key.equals("add")){c.drawLine(16,6,16,26,p);c.drawLine(6,16,26,16,p);}
  else if(key.equals("check")){x.moveTo(6,16);x.lineTo(13,23);x.lineTo(27,8);c.drawPath(x,p);}
  else if(key.equals("tools")){x.moveTo(4,11);x.lineTo(4,7);x.lineTo(13,7);x.lineTo(16,11);x.lineTo(28,11);x.lineTo(28,26);x.lineTo(4,26);x.close();c.drawPath(x,p);}
  else if(key.equals("back")){x.moveTo(21,5);x.lineTo(10,16);x.lineTo(21,27);c.drawPath(x,p);}
  else if(key.equals("home")){x.moveTo(5,14);x.lineTo(16,5);x.lineTo(27,14);x.moveTo(8,12);x.lineTo(8,27);x.lineTo(24,27);x.lineTo(24,12);x.moveTo(13,27);x.lineTo(13,19);x.lineTo(19,19);x.lineTo(19,27);c.drawPath(x,p);}
  else if(key.equals("studio")){c.drawRoundRect(5,10,27,26,4,4,p);x.moveTo(10,10);x.lineTo(12,6);x.lineTo(20,6);x.lineTo(22,10);c.drawPath(x,p);c.drawCircle(16,18,5,p);}
  else if(key.equals("build")){x.moveTo(11,9);x.lineTo(4,16);x.lineTo(11,23);x.moveTo(21,9);x.lineTo(28,16);x.lineTo(21,23);x.moveTo(19,5);x.lineTo(13,27);c.drawPath(x,p);}
  else if(key.equals("assistant")||key.equals("ask")){x.moveTo(15,4);x.quadTo(17,13,25,16);x.quadTo(17,19,15,28);x.quadTo(13,19,5,16);x.quadTo(13,13,15,4);c.drawPath(x,p);c.drawLine(25,4,25,9,p);c.drawLine(22.5f,6.5f,27.5f,6.5f,p);}
  else if(key.equals("apps")||key.equals("library")){for(int y=0;y<2;y++)for(int z=0;z<2;z++)c.drawRoundRect(6+z*12,6+y*12,14+z*12,14+y*12,2,2,p);}
  else if(key.equals("mail")){c.drawRoundRect(4,8,28,25,3,3,p);x.moveTo(5,10);x.lineTo(16,18);x.lineTo(27,10);c.drawPath(x,p);}
  else if(key.equals("messages")){c.drawRoundRect(4,6,28,23,6,6,p);x.moveTo(9,23);x.lineTo(7,28);x.lineTo(17,23);c.drawPath(x,p);}
  else if(key.equals("news")){c.drawRoundRect(6,4,26,28,3,3,p);c.drawLine(11,10,21,10,p);c.drawLine(11,16,21,16,p);c.drawLine(11,22,18,22,p);}
  else if(key.equals("refresh")){c.drawArc(6,6,26,26,35,295,false,p);x.moveTo(26,6);x.lineTo(26,13);x.lineTo(19,13);c.drawPath(x,p);}
  else{for(int i=0;i<32;i++){double a=i*Math.PI/16;float r=i%4<2?11:8.5f;float xx=16+r*(float)Math.cos(a),yy=16+r*(float)Math.sin(a);if(i==0)x.moveTo(xx,yy);else x.lineTo(xx,yy);}x.close();c.drawPath(x,p);c.drawCircle(16,16,3.5f,p);}
 return new BitmapDrawable(context.getResources(),b);}
}
