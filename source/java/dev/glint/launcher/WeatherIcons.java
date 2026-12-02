package dev.glint.launcher;

import android.graphics.*;
import android.graphics.drawable.Drawable;

/**
 * Original condition symbols drawn in the spirit of multicolour weather symbols (yellow sun, white cloud, blue drops),
 * and line glyphs for card titles. Shapes are built once in unit space and scaled at draw time, so nothing is
 * allocated while drawing. UI thread only (the paints and scratch path are shared).
 */
final class WeatherIcons {
  private WeatherIcons(){}

  static final int YELLOW=0xFFFFD426,DROP_BLUE=0xFF5AC8FA,POP_BLUE=0xFF7FD3FF,MOON_WHITE=0xFFF4F6FF,BACK_CLOUD=0xFFC9D1DB;
  static final Paint FILL=new Paint(Paint.ANTI_ALIAS_FLAG),LINE=new Paint(Paint.ANTI_ALIAS_FLAG);
  static final Path CLOUD,MOON,BOLT,TMP=new Path();
  static final RectF R=new RectF();
  static{
    LINE.setStyle(Paint.Style.STROKE);LINE.setStrokeCap(Paint.Cap.ROUND);LINE.setStrokeJoin(Paint.Join.ROUND);
    // Cloud in unit space: three lobes and a flat, rounded base, centred near the origin, about 1.6 wide.
    Path p=new Path();p.addCircle(-0.40f,0.10f,0.34f,Path.Direction.CW);
    Path q=new Path();q.addCircle(0.06f,-0.14f,0.46f,Path.Direction.CW);p.op(q,Path.Op.UNION);
    q.reset();q.addCircle(0.50f,0.14f,0.32f,Path.Direction.CW);p.op(q,Path.Op.UNION);
    q.reset();q.addRoundRect(new RectF(-0.74f,0.02f,0.82f,0.46f),0.22f,0.22f,Path.Direction.CW);p.op(q,Path.Op.UNION);
    CLOUD=p;
    Path m=new Path();m.addCircle(0,0,1,Path.Direction.CW);Path cut=new Path();cut.addCircle(0.52f,-0.36f,0.84f,Path.Direction.CW);m.op(cut,Path.Op.DIFFERENCE);MOON=m;
    Path b=new Path();b.moveTo(0.10f,-0.62f);b.lineTo(-0.34f,0.08f);b.lineTo(-0.02f,0.08f);b.lineTo(-0.16f,0.62f);b.lineTo(0.34f,-0.12f);b.lineTo(0.02f,-0.12f);b.close();BOLT=b;
  }

  static void cloud(Canvas c,float cx,float cy,float r,int color){c.save();c.translate(cx,cy);c.scale(r,r);FILL.setColor(color);c.drawPath(CLOUD,FILL);c.restore();}
  static void sun(Canvas c,float cx,float cy,float r,boolean rays){
    FILL.setColor(YELLOW);c.drawCircle(cx,cy,r*(rays?0.46f:0.62f),FILL);
    if(!rays)return;
    LINE.setColor(YELLOW);LINE.setStrokeWidth(r*0.13f);
    for(int k=0;k<8;k++){double a=k*Math.PI/4;float cs=(float)Math.cos(a),sn=(float)Math.sin(a);c.drawLine(cx+cs*r*0.68f,cy+sn*r*0.68f,cx+cs*r*0.92f,cy+sn*r*0.92f,LINE);}
  }
  static void moon(Canvas c,float cx,float cy,float r){c.save();c.translate(cx,cy);c.scale(r,r);c.rotate(-12);FILL.setColor(MOON_WHITE);c.drawPath(MOON,FILL);c.restore();}
  static void drops(Canvas c,float cx,float top,float r,int count,int color,float len){
    LINE.setColor(color);LINE.setStrokeWidth(r*0.15f);float span=r*1.05f,step=count>1?span/(count-1):0,x0=cx-span/2-r*0.02f;
    for(int k=0;k<count;k++){float x=x0+k*step,y=top+(k%2==1?r*0.12f:0);c.drawLine(x,y,x-r*0.14f*len,y+r*0.32f*len,LINE);}
  }
  static void flakes(Canvas c,float cx,float top,float r,int count){
    FILL.setColor(0xFFFFFFFF);float span=r*1.0f,step=count>1?span/(count-1):0,x0=cx-span/2;
    for(int k=0;k<count;k++){float x=x0+k*step,y=top+r*0.14f+(k%2==1?r*0.18f:0);c.drawCircle(x,y,r*0.105f,FILL);}
  }

  /** A condition symbol centred on (cx, cy) in a box {@code size} wide. */
  static void draw(Canvas c,int code,boolean day,float cx,float cy,float size){
    float r=size/2f;int k=WeatherData.kind(code);
    switch(k){
      case WeatherData.K_CLEAR:if(day)sun(c,cx,cy,r,true);else moon(c,cx,cy,r*0.72f);return;
      case WeatherData.K_MOSTLY_CLEAR:case WeatherData.K_PARTLY:{
        float sx=cx-r*0.24f,sy=cy-r*0.26f;
        if(day)sun(c,sx,sy,r*0.72f,true);else moon(c,sx+r*0.04f,sy,r*0.5f);
        cloud(c,cx+r*0.16f,cy+r*0.22f,r*(k==WeatherData.K_PARTLY?0.78f:0.62f),0xFFFFFFFF);return;
      }
      case WeatherData.K_CLOUDY:cloud(c,cx+r*0.26f,cy-r*0.24f,r*0.6f,BACK_CLOUD);cloud(c,cx-r*0.06f,cy+r*0.12f,r*0.82f,0xFFFFFFFF);return;
      case WeatherData.K_FOG:{
        cloud(c,cx,cy-r*0.22f,r*0.78f,0xFFFFFFFF);LINE.setColor(0xFFFFFFFF);LINE.setStrokeWidth(r*0.12f);
        c.drawLine(cx-r*0.62f,cy+r*0.42f,cx+r*0.52f,cy+r*0.42f,LINE);c.drawLine(cx-r*0.44f,cy+r*0.70f,cx+r*0.66f,cy+r*0.70f,LINE);return;
      }
      default:{
        float top=cy+r*0.22f;
        cloud(c,cx,cy-r*0.22f,r*0.8f,0xFFFFFFFF);
        if(k==WeatherData.K_THUNDER){c.save();c.translate(cx-r*0.02f,cy+r*0.55f);c.scale(r*0.62f,r*0.62f);FILL.setColor(YELLOW);c.drawPath(BOLT,FILL);c.restore();drops(c,cx,top+r*0.02f,r,2,DROP_BLUE,0.8f);}
        else if(k==WeatherData.K_SNOW||k==WeatherData.K_HEAVY_SNOW)flakes(c,cx,top,r,k==WeatherData.K_HEAVY_SNOW?4:3);
        else if(k==WeatherData.K_SLEET){drops(c,cx-r*0.26f,top,r*0.7f,2,DROP_BLUE,1);flakes(c,cx+r*0.3f,top,r*0.55f,2);}
        else drops(c,cx,top,r,k==WeatherData.K_DRIZZLE?3:k==WeatherData.K_HEAVY_RAIN?4:3,DROP_BLUE,k==WeatherData.K_DRIZZLE?0.6f:k==WeatherData.K_HEAVY_RAIN?1.25f:1f);
      }
    }
  }

  /** Sunrise or sunset: half a sun on the horizon and an arrow. */
  static void sunEvent(Canvas c,boolean rise,float cx,float cy,float size){
    float r=size/2f,hy=cy+r*0.30f;
    c.save();c.clipRect(cx-r,cy-r*1.2f,cx+r,hy);FILL.setColor(YELLOW);c.drawCircle(cx,hy,r*0.42f,FILL);
    LINE.setColor(YELLOW);LINE.setStrokeWidth(r*0.12f);
    for(int k=0;k<5;k++){double a=Math.PI+k*Math.PI/4;float cs=(float)Math.cos(a),sn=(float)Math.sin(a);c.drawLine(cx+cs*r*0.60f,hy+sn*r*0.60f,cx+cs*r*0.82f,hy+sn*r*0.82f,LINE);}
    c.restore();
    LINE.setColor(0xFFFFFFFF);LINE.setStrokeWidth(r*0.11f);c.drawLine(cx-r*0.9f,hy,cx+r*0.9f,hy,LINE);
    float ay=hy+r*0.42f,d=rise?-1:1;
    float tip=ay+r*0.2f*d,base=ay+r*0.02f*d;
    c.drawLine(cx,ay-r*0.2f*d,cx,tip,LINE);c.drawLine(cx-r*0.17f,base,cx,tip,LINE);c.drawLine(cx+r*0.17f,base,cx,tip,LINE);
  }

  // ---------------- line glyphs (24-unit box) ----------------

  static final int G_CLOCK=0,G_CALENDAR=1,G_UMBRELLA=2,G_THERMO=3,G_SUN=4,G_WIND=5,G_SUNSET=6,G_SUNRISE=7,G_DROP=8,G_EYE=9,G_HUMIDITY=10,G_GAUGE=11,G_AQI=12,G_LIST=13,G_ARROW=14,G_CHART=15;

  static void glyph(Canvas c,int g,float x,float y,float size,Paint p){
    c.save();c.translate(x,y);float s=size/24f;c.scale(s,s);
    float w=p.getStrokeWidth();p.setStrokeWidth(1.9f);Paint.Style st=p.getStyle();p.setStyle(Paint.Style.STROKE);
    Path t=TMP;t.reset();
    switch(g){
      case G_CLOCK:c.drawCircle(12,12,8.5f,p);c.drawLine(12,12,12,7,p);c.drawLine(12,12,15.5f,14,p);break;
      case G_CALENDAR:c.drawRoundRect(4,5.5f,20,20,3,3,p);c.drawLine(4,10,20,10,p);c.drawLine(8.5f,3.5f,8.5f,7,p);c.drawLine(15.5f,3.5f,15.5f,7,p);break;
      case G_UMBRELLA:t.moveTo(3,12);t.cubicTo(3,6.5f,7,3.5f,12,3.5f);t.cubicTo(17,3.5f,21,6.5f,21,12);t.close();c.drawPath(t,p);t.reset();t.moveTo(12,12);t.lineTo(12,18.5f);t.cubicTo(12,21,8.5f,21,8.5f,18.5f);c.drawPath(t,p);break;
      case G_THERMO:t.moveTo(10,14.5f);t.lineTo(10,5.5f);t.cubicTo(10,3,14,3,14,5.5f);t.lineTo(14,14.5f);c.drawPath(t,p);c.drawCircle(12,17.2f,3.6f,p);c.drawLine(12,15,12,9,p);break;
      case G_SUN:c.drawCircle(12,12,4,p);for(int i=0;i<8;i++){c.save();c.rotate(i*45,12,12);c.drawLine(12,2.8f,12,5.2f,p);c.restore();}break;
      case G_WIND:t.moveTo(3,9);t.lineTo(14,9);t.cubicTo(17,9,17,4.5f,14,4.5f);t.cubicTo(12.5f,4.5f,12,5.5f,12,6.5f);c.drawPath(t,p);t.reset();t.moveTo(3,13);t.lineTo(18,13);t.cubicTo(21,13,21,17.5f,18,17.5f);t.cubicTo(16.5f,17.5f,16,16.5f,16,15.5f);c.drawPath(t,p);c.drawLine(3,17,10,17,p);break;
      case G_SUNSET:case G_SUNRISE:{c.drawLine(3,17.5f,21,17.5f,p);t.addArc(7,9.5f,17,19.5f,180,180);c.drawPath(t,p);float d=g==G_SUNRISE?-1:1;c.drawLine(12,8-2.8f*d,12,8+2.8f*d,p);c.drawLine(9.8f,8+0.6f*d,12,8+2.8f*d,p);c.drawLine(14.2f,8+0.6f*d,12,8+2.8f*d,p);c.drawLine(7,21,17,21,p);break;}
      case G_DROP:t.moveTo(12,3.5f);t.cubicTo(12,3.5f,5.5f,10.5f,5.5f,14.5f);t.cubicTo(5.5f,18.2f,8.4f,20.8f,12,20.8f);t.cubicTo(15.6f,20.8f,18.5f,18.2f,18.5f,14.5f);t.cubicTo(18.5f,10.5f,12,3.5f,12,3.5f);t.close();c.drawPath(t,p);break;
      case G_EYE:t.moveTo(2.5f,12);t.cubicTo(5,7,8.5f,5.5f,12,5.5f);t.cubicTo(15.5f,5.5f,19,7,21.5f,12);t.cubicTo(19,17,15.5f,18.5f,12,18.5f);t.cubicTo(8.5f,18.5f,5,17,2.5f,12);t.close();c.drawPath(t,p);c.drawCircle(12,12,3.2f,p);break;
      case G_HUMIDITY:t.moveTo(9,4);t.cubicTo(9,4,4,9.5f,4,13);t.cubicTo(4,15.8f,6.2f,18,9,18);t.cubicTo(11.8f,18,14,15.8f,14,13);t.cubicTo(14,9.5f,9,4,9,4);c.drawPath(t,p);c.drawCircle(17.5f,15.5f,2.5f,p);c.drawCircle(17.5f,8,1.6f,p);break;
      case G_GAUGE:t.addArc(3.5f,4.5f,20.5f,21.5f,150,240);c.drawPath(t,p);c.drawLine(12,13,16,8.5f,p);p.setStyle(Paint.Style.FILL);c.drawCircle(12,13,1.6f,p);break;
      case G_AQI:for(int i=0;i<3;i++)for(int j=0;j<3;j++){float r=(i+j)%2==0?1.6f:1.1f;c.drawCircle(6+i*6,6+j*6,r,p);}break;
      case G_LIST:for(int i=0;i<3;i++){p.setStyle(Paint.Style.FILL);c.drawCircle(4.5f,6.5f+i*5.5f,1.4f,p);p.setStyle(Paint.Style.STROKE);c.drawLine(9,6.5f+i*5.5f,20.5f,6.5f+i*5.5f,p);}break;
      case G_ARROW:t.moveTo(20,4);t.lineTo(4,11.2f);t.lineTo(11.6f,12.4f);t.lineTo(12.8f,20);t.close();p.setStyle(Paint.Style.FILL);c.drawPath(t,p);break;
      case G_CHART:c.drawLine(4,20,20,20,p);t.moveTo(4,16);t.lineTo(9,11);t.lineTo(13,14);t.lineTo(20,6);c.drawPath(t,p);break;
      default:c.drawCircle(12,12,7,p);
    }
    p.setStrokeWidth(w);p.setStyle(st);c.restore();
  }

  /** A glyph as a Drawable, for ImageViews. */
  static Drawable drawable(int g,int color){
    return new Drawable(){
      final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
      {p.setColor(color);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);}
      @Override public void draw(Canvas c){Rect b=getBounds();float s=Math.min(b.width(),b.height());glyph(c,g,b.left+(b.width()-s)/2f,b.top+(b.height()-s)/2f,s,p);}
      @Override public void setAlpha(int a){p.setAlpha(a);}
      @Override public void setColorFilter(ColorFilter f){p.setColorFilter(f);}
      @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
      @Override public int getIntrinsicWidth(){return 72;}
      @Override public int getIntrinsicHeight(){return 72;}
    };
  }

  /** Temperature → colour, for range bars and charts (°C in). */
  static final float[] T_STOPS={-12,0,10,18,24,30,38};
  static final int[] T_COLORS={0xFF6E8CFF,0xFF56B8F5,0xFF62D6C1,0xFF9BDB5A,0xFFF5D24A,0xFFF7963A,0xFFF0483A};
  static int tempColor(float c){
    if(c<=T_STOPS[0])return T_COLORS[0];
    for(int i=0;i<T_STOPS.length-1;i++)if(c<=T_STOPS[i+1]){float t=(c-T_STOPS[i])/(T_STOPS[i+1]-T_STOPS[i]);return mix(T_COLORS[i],T_COLORS[i+1],t);}
    return T_COLORS[T_COLORS.length-1];
  }
  static final int[] UV_COLORS={0xFF55D36B,0xFFF3E04A,0xFFF7A23A,0xFFF0483A,0xFFB65CF0};
  static final float[] UV_POS={0,0.25f,0.5f,0.75f,1};
  static final int[] AQI_COLORS={0xFF4CD964,0xFFF8DC3A,0xFFF7963A,0xFFF0483A,0xFF9F5CF0,0xFF8A2443};
  static final float[] AQI_POS={0,0.2f,0.4f,0.6f,0.8f,1};
  static int mix(int a,int b,float t){
    t=Math.max(0,Math.min(1,t));
    int aa=a>>>24,ar=(a>>16)&255,ag=(a>>8)&255,ab=a&255,ba=b>>>24,br=(b>>16)&255,bg=(b>>8)&255,bb=b&255;
    return (Math.round(aa+(ba-aa)*t)<<24)|(Math.round(ar+(br-ar)*t)<<16)|(Math.round(ag+(bg-ag)*t)<<8)|Math.round(ab+(bb-ab)*t);
  }
}
