package dev.glint.launcher;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;
import java.util.function.IntConsumer;

/** Safari's look: light/dark system colours, drawn glyphs, menus, alerts, card sheets, segmented controls and tiles. */
final class SafariViews {
  private SafariViews(){}

  /** iOS system colours for the current appearance. Private Browsing always uses the dark set. */
  static final class Pal {
    final boolean dark;
    final int bg,grouped,card,label,label2,label3,sep,fill,blue,red,green,chrome,glass,rim,overview,tile,menu,menuGap,press,scrim;
    Pal(boolean dark,boolean priv){
      this.dark=dark;
      if(!dark){bg=0xFFFFFFFF;grouped=0xFFF2F2F7;card=0xFFFFFFFF;label=0xFF000000;label2=0x993C3C43;label3=0x4D3C3C43;sep=0x4A3C3C43;fill=0x1F767680;blue=0xFF007AFF;red=0xFFFF3B30;green=0xFF34C759;
        chrome=0xF5F8F8FA;glass=0xF2FFFFFF;rim=0x14000000;overview=0xFFE3E3E8;tile=0xFFFFFFFF;menu=0xF7F4F4F6;menuGap=0x14000000;press=0x14000000;scrim=0x33000000;}
      else{bg=0xFF000000;grouped=0xFF000000;card=0xFF1C1C1E;label=0xFFFFFFFF;label2=0x99EBEBF5;label3=0x4DEBEBF5;sep=0xFF38383A;fill=0x3D767680;blue=0xFF0A84FF;red=0xFFFF453A;green=0xFF30D158;
        chrome=priv?0xF5141418:0xF5121214;glass=priv?0xF2303036:0xF22A2A2D;rim=0x24FFFFFF;overview=priv?0xFF0D0D12:0xFF0E0E10;tile=0xFF2C2C2E;menu=0xF2252528;menuGap=0xFF121214;press=0x1FFFFFFF;scrim=0x59000000;}
    }
  }
  static Pal P=new Pal(true,false);

  static int dp(Context c,float v){return Glint.dp(c,v);}
  static TextView text(Context c,String s,float sp,int weight,int color){TextView t=Glint.text(c,s,sp,weight,color);return t;}
  static GradientDrawable round(int color,float radiusPx){GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(radiusPx);return g;}
  static Drawable pressable(int color,float radiusPx){return new RippleDrawable(ColorStateList.valueOf(P.press),color==0?null:round(color,radiusPx),round(0xFFFFFFFF,radiusPx));}
  static View hairline(Context c){View v=new View(c);v.setBackgroundColor(P.sep);v.setLayoutParams(new LinearLayout.LayoutParams(-1,Math.max(1,Math.round(c.getResources().getDisplayMetrics().density*0.33f))));return v;}
  /** Bar buttons dim while touched, like UIKit. */
  static void pressFade(View v){v.setOnTouchListener((view,e)->{switch(e.getActionMasked()){case MotionEvent.ACTION_DOWN:view.animate().cancel();view.setAlpha(0.3f);break;case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:if(StudioMotion.enabled(view.getContext()))view.animate().alpha(view.isEnabled()?1f:0.3f).setDuration(220).start();else view.setAlpha(view.isEnabled()?1f:0.3f);break;}return false;});}
  static Rect rectIn(View v,View host){int[] a=new int[2],b=new int[2];v.getLocationInWindow(a);host.getLocationInWindow(b);return new Rect(a[0]-b[0],a[1]-b[1],a[0]-b[0]+v.getWidth(),a[1]-b[1]+v.getHeight());}

  // ------------------------------------------------------------------------------------------------------------
  /** Line glyphs on a 24-unit grid (original drawings in the spirit of the system symbols). */
  static final class Icon extends Drawable {
    String name;final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);final Path path=new Path();float weight=1.8f;
    Icon(String n,int color){name=n;p.setColor(color);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);}
    Icon color(int c){p.setColor(c);invalidateSelf();return this;}
    Icon weight(float w){weight=w;invalidateSelf();return this;}
    @Override public void draw(Canvas c){
      Rect b=getBounds();float s=Math.min(b.width(),b.height())/24f;c.save();c.translate(b.left+(b.width()-24*s)/2f,b.top+(b.height()-24*s)/2f);c.scale(s,s);
      p.setStrokeWidth(weight);p.setStyle(Paint.Style.STROKE);path.reset();int col=p.getColor();
      switch(name){
        case "back":path.moveTo(15,4.5f);path.lineTo(7.5f,12);path.lineTo(15,19.5f);c.drawPath(path,p);break;
        case "forward":path.moveTo(9,4.5f);path.lineTo(16.5f,12);path.lineTo(9,19.5f);c.drawPath(path,p);break;
        case "chevron.up":path.moveTo(5,15);path.lineTo(12,8);path.lineTo(19,15);c.drawPath(path,p);break;
        case "chevron.down":path.moveTo(5,9);path.lineTo(12,16);path.lineTo(19,9);c.drawPath(path,p);break;
        case "share":path.moveTo(12,2.8f);path.lineTo(12,14.5f);path.moveTo(8,6.8f);path.lineTo(12,2.8f);path.lineTo(16,6.8f);c.drawPath(path,p);path.reset();path.moveTo(8.8f,9.5f);path.lineTo(6.5f,9.5f);path.quadTo(5,9.5f,5,11);path.lineTo(5,19.5f);path.quadTo(5,21,6.5f,21);path.lineTo(17.5f,21);path.quadTo(19,21,19,19.5f);path.lineTo(19,11);path.quadTo(19,9.5f,17.5f,9.5f);path.lineTo(15.2f,9.5f);c.drawPath(path,p);break;
        case "book":path.moveTo(12,6.5f);path.cubicTo(9.8f,5,6.5f,4.6f,3,5.2f);path.lineTo(3,18.8f);path.cubicTo(6.5f,18.2f,9.8f,18.6f,12,20.2f);path.cubicTo(14.2f,18.6f,17.5f,18.2f,21,18.8f);path.lineTo(21,5.2f);path.cubicTo(17.5f,4.6f,14.2f,5,12,6.5f);path.close();c.drawPath(path,p);c.drawLine(12,6.5f,12,20,p);break;
        case "tabs":c.drawRoundRect(3.5f,7.5f,16.5f,20.5f,3,3,p);path.moveTo(7.5f,4.8f);path.quadTo(7.8f,3.5f,9.5f,3.5f);path.lineTo(18.5f,3.5f);path.quadTo(20.5f,3.5f,20.5f,5.5f);path.lineTo(20.5f,14.5f);path.quadTo(20.5f,16.2f,19.2f,16.5f);c.drawPath(path,p);break;
        case "aa":{p.setStyle(Paint.Style.FILL);p.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));p.setTextSize(10.5f);c.drawText("A",2.2f,17.5f,p);p.setTextSize(16.5f);c.drawText("A",9.4f,18.3f,p);break;}
        case "reload":{RectF r=new RectF(4.5f,4.5f,19.5f,19.5f);path.addArc(r,-60,300);c.drawPath(path,p);path.reset();float ax=12+7.5f*(float)Math.cos(Math.toRadians(-60)),ay=12+7.5f*(float)Math.sin(Math.toRadians(-60));path.moveTo(ax-4.2f,ay-1.2f);path.lineTo(ax+0.3f,ay+0.2f);path.lineTo(ax-0.6f,ay+4.6f);c.drawPath(path,p);break;}
        case "xmark":c.drawLine(6,6,18,18,p);c.drawLine(18,6,6,18,p);break;
        case "xmark.circle":p.setStyle(Paint.Style.FILL);c.drawCircle(12,12,9.5f,p);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.9f);p.setColor(P.dark?0xFF1C1C1E:0xFFFFFFFF);c.drawLine(8.7f,8.7f,15.3f,15.3f,p);c.drawLine(15.3f,8.7f,8.7f,15.3f,p);p.setColor(col);break;
        case "plus":c.drawLine(12,4.5f,12,19.5f,p);c.drawLine(4.5f,12,19.5f,12,p);break;
        case "minus":c.drawLine(4.5f,12,19.5f,12,p);break;
        case "search":c.drawCircle(10.5f,10.5f,6.5f,p);c.drawLine(15.4f,15.4f,20.2f,20.2f,p);break;
        case "clock":c.drawCircle(12,12,9,p);path.moveTo(12,6.5f);path.lineTo(12,12);path.lineTo(15.8f,14.2f);c.drawPath(path,p);break;
        case "star":for(int k=0;k<10;k++){double a=Math.PI*2*k/10-Math.PI/2;float r=k%2==0?9.5f:4.1f;float x=12+(float)Math.cos(a)*r,y=12.6f+(float)Math.sin(a)*r;if(k==0)path.moveTo(x,y);else path.lineTo(x,y);}path.close();c.drawPath(path,p);break;
        case "lock":c.drawRoundRect(5.5f,10.5f,18.5f,20.5f,2.2f,2.2f,p);path.moveTo(8.5f,10.5f);path.lineTo(8.5f,7.8f);path.cubicTo(8.5f,5.6f,10,4,12,4);path.cubicTo(14,4,15.5f,5.6f,15.5f,7.8f);path.lineTo(15.5f,10.5f);c.drawPath(path,p);break;
        case "warning":path.moveTo(12,3.5f);path.lineTo(21.5f,20);path.lineTo(2.5f,20);path.close();c.drawPath(path,p);c.drawLine(12,9.5f,12,14,p);p.setStyle(Paint.Style.FILL);c.drawCircle(12,17,1.1f,p);break;
        case "find":path.moveTo(13.5f,3);path.lineTo(6.5f,3);path.quadTo(4.75f,3,4.75f,4.75f);path.lineTo(4.75f,19.25f);path.quadTo(4.75f,21,6.5f,21);path.lineTo(10,21);c.drawPath(path,p);path.reset();path.moveTo(13.5f,3);path.lineTo(19.25f,8.5f);path.lineTo(19.25f,10.5f);c.drawPath(path,p);c.drawCircle(15,15.2f,3.4f,p);c.drawLine(17.5f,17.7f,20.3f,20.5f,p);break;
        case "desktop":c.drawRoundRect(3,4.5f,21,16,2,2,p);c.drawLine(12,16,12,19.5f,p);c.drawLine(8,19.5f,16,19.5f,p);break;
        case "phone":c.drawRoundRect(7,2.8f,17,21.2f,2.6f,2.6f,p);c.drawLine(10.8f,18.2f,13.2f,18.2f,p);break;
        case "gear":c.drawCircle(12,12,3.2f,p);for(int i=0;i<8;i++){c.save();c.rotate(i*45,12,12);c.drawLine(12,2.8f,12,5.4f,p);c.restore();}c.drawCircle(12,12,6.6f,p);break;
        case "hide":path.moveTo(4.5f,9.5f);path.lineTo(12,4);path.lineTo(19.5f,9.5f);c.drawPath(path,p);path.reset();path.moveTo(4.5f,14.5f);path.lineTo(12,20);path.lineTo(19.5f,14.5f);c.drawPath(path,p);break;
        case "trash":c.drawLine(3.5f,6,20.5f,6,p);path.moveTo(9,6);path.lineTo(9,3.8f);path.lineTo(15,3.8f);path.lineTo(15,6);c.drawPath(path,p);path.reset();path.moveTo(5.5f,6);path.lineTo(6.6f,20.2f);path.lineTo(17.4f,20.2f);path.lineTo(18.5f,6);c.drawPath(path,p);c.drawLine(10,9.5f,10,16.5f,p);c.drawLine(14,9.5f,14,16.5f,p);break;
        case "copy":c.drawRoundRect(8,8,20,20,2.4f,2.4f,p);path.moveTo(16,5.5f);path.lineTo(16,5.4f);path.quadTo(16,4,14.6f,4);path.lineTo(5.4f,4);path.quadTo(4,4,4,5.4f);path.lineTo(4,14.6f);path.quadTo(4,16,5.4f,16);path.lineTo(5.5f,16);c.drawPath(path,p);break;
        case "link":c.save();c.rotate(-45,12,12);c.drawRoundRect(3,9,12.5f,15,3,3,p);c.drawRoundRect(11.5f,9,21,15,3,3,p);c.restore();break;
        case "newtab":c.drawRoundRect(3.5f,3.5f,20.5f,20.5f,4,4,p);c.drawLine(12,8,12,16,p);c.drawLine(8,12,16,12,p);break;
        case "download":c.drawLine(12,3.5f,12,15,p);path.moveTo(7.5f,10.5f);path.lineTo(12,15);path.lineTo(16.5f,10.5f);c.drawPath(path,p);path.reset();path.moveTo(4,15.5f);path.lineTo(4,19);path.quadTo(4,20.5f,5.5f,20.5f);path.lineTo(18.5f,20.5f);path.quadTo(20,20.5f,20,19);path.lineTo(20,15.5f);c.drawPath(path,p);break;
        case "bookmark.add":path.moveTo(12,6.5f);path.cubicTo(9.8f,5,6.5f,4.6f,3,5.2f);path.lineTo(3,18.8f);path.cubicTo(6.5f,18.2f,9.8f,18.6f,12,20.2f);c.drawPath(path,p);path.reset();path.moveTo(12,6.5f);path.cubicTo(14.2f,5,17.5f,4.6f,21,5.2f);path.lineTo(21,10);c.drawPath(path,p);c.drawLine(12,6.5f,12,20,p);c.drawLine(18,13.5f,18,21,p);c.drawLine(14.3f,17.2f,21.7f,17.2f,p);break;
        case "check":path.moveTo(5,12.5f);path.lineTo(10,17.5f);path.lineTo(19.5f,6.5f);c.drawPath(path,p);break;
        case "globe":c.drawCircle(12,12,8.5f,p);c.drawOval(8,3.5f,16,20.5f,p);c.drawLine(3.5f,12,20.5f,12,p);break;
        case "photo":c.drawRoundRect(3,5,21,19,2.6f,2.6f,p);c.drawCircle(9,10,1.8f,p);path.moveTo(3.5f,17);path.lineTo(9.5f,12);path.lineTo(13.5f,15.5f);path.lineTo(16,13.5f);path.lineTo(20.5f,17.2f);c.drawPath(path,p);break;
        case "private":path.moveTo(4,10);path.cubicTo(4,6.5f,7.6f,4.5f,12,4.5f);path.cubicTo(16.4f,4.5f,20,6.5f,20,10);c.drawPath(path,p);c.drawLine(2.5f,10.5f,21.5f,10.5f,p);c.drawCircle(7.8f,15.5f,3.2f,p);c.drawCircle(16.2f,15.5f,3.2f,p);path.reset();path.moveTo(11,15);path.quadTo(12,14.2f,13,15);c.drawPath(path,p);break;
        case "ellipsis":p.setStyle(Paint.Style.FILL);c.drawCircle(5.5f,12,1.7f,p);c.drawCircle(12,12,1.7f,p);c.drawCircle(18.5f,12,1.7f,p);break;
        case "app":c.drawRoundRect(4,4,20,20,5,5,p);path.moveTo(10,14);path.lineTo(15,9);path.moveTo(10.5f,9);path.lineTo(15,9);path.lineTo(15,13.5f);c.drawPath(path,p);break;
        default:c.drawCircle(12,12,8,p);
      }
      c.restore();
    }
    @Override public void setAlpha(int a){p.setAlpha(a);invalidateSelf();}
    @Override public void setColorFilter(ColorFilter f){p.setColorFilter(f);}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    @Override public int getIntrinsicWidth(){return 72;} @Override public int getIntrinsicHeight(){return 72;}
  }
  static Icon icon(String name,int color){return new Icon(name,color);}
  static ImageView glyph(Context c,String name,int color,int boxDp,int glyphDp,String description,Runnable run){
    ImageView v=new ImageView(c);v.setImageDrawable(icon(name,color));int pad=Math.max(0,dp(c,(boxDp-glyphDp)/2f));v.setPadding(pad,pad,pad,pad);v.setScaleType(ImageView.ScaleType.FIT_CENTER);
    v.setContentDescription(description);if(run!=null){v.setOnClickListener(x->run.run());pressFade(v);}return v;
  }

  // ------------------------------------------------------------------------------------------------------------
  /** A website tile: favicon on a plate, or a monogram on a colour derived from the domain. */
  static final int[] MONO={0xFF8E8E93,0xFFE0864A,0xFF4D97D6,0xFF5EAE5A,0xFFC2649A,0xFF8A6DD6,0xFFD46557,0xFF4FA59C,0xFFBF9F3E,0xFF6680C2};
  static final class Tile extends View {
    String url,letter;Bitmap icon;final Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG),text=new Paint(Paint.ANTI_ALIAS_FLAG),bmp=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);final RectF r=new RectF();int color;
    Tile(Context c){super(c);text.setTextAlign(Paint.Align.CENTER);text.setTypeface(Typeface.create(Glint.inter(c),Typeface.NORMAL));try{text.setFontVariationSettings("'wght' 600");}catch(Exception ignored){}}
    void set(String url,Bitmap icon){this.url=url;this.icon=icon;String h=SafariStore.displayHost(url);letter=h.isEmpty()?"?":h.substring(0,1).toUpperCase(java.util.Locale.ROOT);color=MONO[Math.floorMod(h.hashCode(),MONO.length)];invalidate();}
    @Override protected void onDraw(Canvas c){
      float w=getWidth(),h=getHeight(),s=Math.min(w,h);r.set((w-s)/2,(h-s)/2,(w+s)/2,(h+s)/2);float rad=s*0.24f;
      if(icon!=null){fill.setColor(P.tile);c.drawRoundRect(r,rad,rad,fill);float is=s*(icon.getWidth()>=48?0.56f:0.46f);RectF ir=new RectF(r.centerX()-is/2,r.centerY()-is/2,r.centerX()+is/2,r.centerY()+is/2);c.drawBitmap(icon,null,ir,bmp);}
      else{fill.setColor(color);c.drawRoundRect(r,rad,rad,fill);text.setColor(0xFFFFFFFF);text.setTextSize(s*0.44f);c.drawText(letter==null?"":letter,r.centerX(),r.centerY()-(text.ascent()+text.descent())/2,text);}
    }
  }

  /** A page snapshot drawn top-aligned and width-filled inside a rounded clip, as Safari's tab cards are. */
  static final class Snap extends View {
    Bitmap bmp;float radius;int placeholder;final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG),bgp=new Paint(Paint.ANTI_ALIAS_FLAG);final Path clip=new Path();final RectF r=new RectF();final Matrix m=new Matrix();
    String url,title;Tile tile;
    Snap(Context c){super(c);setWillNotDraw(false);}
    void set(Bitmap b,int placeholderColor){bmp=b;placeholder=placeholderColor;invalidate();}
    void radius(float r){if(r!=radius){radius=r;invalidate();}}
    @Override protected void onDraw(Canvas c){
      float w=getWidth(),h=getHeight();if(w<=0||h<=0)return;r.set(0,0,w,h);clip.reset();clip.addRoundRect(r,radius,radius,Path.Direction.CW);c.save();c.clipPath(clip);
      bgp.setColor(placeholder);c.drawRect(r,bgp);
      if(bmp!=null&&!bmp.isRecycled()){float s=w/bmp.getWidth();m.setScale(s,s);c.drawBitmap(bmp,m,paint);}
      c.restore();
    }
  }

  // ------------------------------------------------------------------------------------------------------------
  /** Menu rows: plain actions, a custom view, or a section gap. */
  static final class Item {
    final String label,glyph;final Runnable run;boolean destructive,checked,disabled,section,keepOpen;View view;
    Item(String label,String glyph,Runnable run){this.label=label;this.glyph=glyph;this.run=run;}
    Item red(){destructive=true;return this;} Item check(boolean c){checked=c;return this;} Item off(boolean d){disabled=d;return this;}
    static Item divider(){Item i=new Item(null,null,null);i.section=true;return i;}
    static Item custom(View v){Item i=new Item(null,null,null);i.view=v;return i;}
  }
  /** iPhone's pull-down menu, springing out of the control that opened it; the rest of the screen dims. */
  static final class Menu extends FrameLayout {
    final LinearLayout card;final View scrim;final Spring prog;boolean closing;float pivotX,pivotY;Runnable onClose;
    Menu(Context c,ArrayList<Item> items,int widthDp){
      super(c);setClickable(true);
      scrim=new View(c);scrim.setBackgroundColor(P.dark?0x40000000:0x1A000000);scrim.setOnClickListener(v->dismiss(null));addView(scrim,new LayoutParams(-1,-1));
      card=new LinearLayout(c);card.setOrientation(LinearLayout.VERTICAL);card.setBackground(round(P.menu,dp(c,16)));card.setClipToOutline(true);card.setElevation(dp(c,22));
      for(Item it:items){
        if(it.section){View sep=new View(c);sep.setBackgroundColor(P.menuGap);card.addView(sep,new LinearLayout.LayoutParams(-1,dp(c,7)));continue;}
        if(card.getChildCount()>0&&card.getChildAt(card.getChildCount()-1).getTag()!=null)card.addView(hairline(c));
        if(it.view!=null){it.view.setTag("row");card.addView(it.view,new LinearLayout.LayoutParams(-1,-2));continue;}
        LinearLayout row=new LinearLayout(c);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(c,16),0,dp(c,15),0);row.setMinimumHeight(dp(c,46));row.setTag("row");
        if(it.checked){ImageView ck=new ImageView(c);ck.setImageDrawable(icon("check",P.label).weight(2.2f));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(c,15),dp(c,15));lp.rightMargin=dp(c,10);row.addView(ck,lp);}
        TextView t=text(c,it.label,17,430,it.disabled?P.label3:it.destructive?P.red:P.label);t.setSingleLine();t.setEllipsize(TextUtils.TruncateAt.END);row.addView(t,new LinearLayout.LayoutParams(0,-2,1));
        if(it.glyph!=null){ImageView g=new ImageView(c);g.setImageDrawable(icon(it.glyph,it.disabled?P.label3:it.destructive?P.red:P.label));row.addView(g,new LinearLayout.LayoutParams(dp(c,21),dp(c,21)));}
        row.setBackground(new RippleDrawable(ColorStateList.valueOf(P.press),null,new ColorDrawable(0xFFFFFFFF)));
        if(!it.disabled)row.setOnClickListener(v->{Haptics.tick(v);if(it.keepOpen){if(it.run!=null)it.run.run();}else dismiss(it.run);});
        row.setContentDescription(it.label);
        card.addView(row,new LinearLayout.LayoutParams(-1,-2));
      }
      addView(card,new LayoutParams(dp(c,widthDp),-2));
      prog=new Spring(this,0,this::apply,0.002f).tune(new float[]{0.36f,0.8f});
    }
    void apply(float p){float q=Math.max(0,Math.min(1,p));scrim.setAlpha(q);card.setAlpha(Math.min(1,q*1.8f));float s=0.25f+0.75f*p;card.setPivotX(pivotX);card.setPivotY(pivotY);card.setScaleX(s);card.setScaleY(s);}
    void show(FrameLayout host,Rect anchor,boolean preferAbove){
      host.addView(this,new LayoutParams(-1,-1));Context c=getContext();int w=((LayoutParams)card.getLayoutParams()).width;
      card.measure(MeasureSpec.makeMeasureSpec(w,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(host.getHeight(),MeasureSpec.AT_MOST));
      int h=card.getMeasuredHeight();int margin=dp(c,12);
      int x=anchor.centerX()>host.getWidth()*0.6f?anchor.right-w:anchor.centerX()<host.getWidth()*0.4f?anchor.left:anchor.centerX()-w/2;x=Math.max(margin,Math.min(host.getWidth()-w-margin,x));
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
      prog.tune(new float[]{0.22f,1f}).to(0,()->{ViewGroup p=(ViewGroup)getParent();if(p!=null)p.removeView(this);if(onClose!=null)onClose.run();});
      if(then!=null)post(then);
    }
  }

  /** iPhone alert: title, message and buttons; it settles into place from slightly larger. */
  static FrameLayout alert(FrameLayout host,String title,String message,String[] buttons,int destructive,int bold,IntConsumer choose){
    Context c=host.getContext();FrameLayout layer=new FrameLayout(c);layer.setClickable(true);layer.setTag("alert");View dim=new View(c);dim.setBackgroundColor(P.dark?0x66000000:0x33000000);layer.addView(dim,new FrameLayout.LayoutParams(-1,-1));
    LinearLayout box=new LinearLayout(c);box.setOrientation(LinearLayout.VERTICAL);box.setBackground(round(P.menu,dp(c,16)));box.setClipToOutline(true);box.setElevation(dp(c,20));
    LinearLayout words=new LinearLayout(c);words.setOrientation(LinearLayout.VERTICAL);words.setPadding(dp(c,16),dp(c,19),dp(c,16),dp(c,18));
    TextView t=text(c,title,17,640,P.label);t.setGravity(Gravity.CENTER);words.addView(t);
    if(message!=null&&!message.isEmpty()){TextView m=text(c,message,13,430,P.label);m.setGravity(Gravity.CENTER);m.setPadding(0,dp(c,4),0,0);m.setLineSpacing(0,1.15f);m.setMaxLines(12);m.setEllipsize(TextUtils.TruncateAt.END);words.addView(m);}
    box.addView(words);box.addView(hairline(c));
    boolean row=buttons.length==2;LinearLayout bar=new LinearLayout(c);bar.setOrientation(row?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
    Spring[] s=new Spring[1];boolean[] done={false};
    for(int i=0;i<buttons.length;i++){final int idx=i;
      if(i>0){View sep=new View(c);sep.setBackgroundColor(P.sep);int px=Math.max(1,Math.round(c.getResources().getDisplayMetrics().density*0.33f));bar.addView(sep,row?new LinearLayout.LayoutParams(px,-1):new LinearLayout.LayoutParams(-1,px));}
      TextView b=text(c,buttons[i],17,i==bold?640:430,i==destructive?P.red:P.blue);b.setGravity(Gravity.CENTER);b.setMinHeight(dp(c,44));b.setPadding(dp(c,8),0,dp(c,8),0);
      b.setBackground(new RippleDrawable(ColorStateList.valueOf(P.press),null,new ColorDrawable(0xFFFFFFFF)));
      b.setOnClickListener(v->{if(done[0])return;done[0]=true;s[0].tune(new float[]{0.2f,1f}).to(0,()->host.removeView(layer));if(choose!=null)choose.accept(idx);});
      bar.addView(b,row?new LinearLayout.LayoutParams(0,dp(c,44),1):new LinearLayout.LayoutParams(-1,dp(c,44)));}
    box.addView(bar);
    layer.addView(box,new FrameLayout.LayoutParams(dp(c,272),-2,Gravity.CENTER));host.addView(layer,new FrameLayout.LayoutParams(-1,-1));
    // Back (or tapping outside) chooses the cancel-like button: the bold one when there are two, else the last.
    layer.setTag(R.id.rose_slot,(Runnable)()->{View target=bar.getChildAt(row?0:bar.getChildCount()-1);if(target!=null)target.performClick();});
    s[0]=new Spring(layer,0,v->{float q=Math.max(0,Math.min(1,v));dim.setAlpha(q);box.setAlpha(q);float sc=done[0]?1f:1.16f-0.16f*v;box.setScaleX(sc);box.setScaleY(sc);},0.002f).tune(new float[]{0.32f,0.9f});
    if(StudioMotion.enabled(c))s[0].to(1);else s[0].snap(1);
    Haptics.tick(host);
    return layer;
  }

  /** A small capsule that drops in to confirm an action (Added to Favorites, Copied…). */
  static void hud(FrameLayout host,String words,String glyph,int top){
    Context c=host.getContext();LinearLayout pill=new LinearLayout(c);pill.setGravity(Gravity.CENTER_VERTICAL);pill.setPadding(dp(c,16),0,dp(c,18),0);pill.setBackground(round(P.menu,dp(c,22)));pill.setElevation(dp(c,12));
    if(glyph!=null){ImageView g=new ImageView(c);g.setImageDrawable(icon(glyph,P.label));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(c,18),dp(c,18));lp.rightMargin=dp(c,8);pill.addView(g,lp);}
    pill.addView(text(c,words,15,560,P.label));
    FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-2,dp(c,44),Gravity.TOP|Gravity.CENTER_HORIZONTAL);lp.topMargin=top+dp(c,8);host.addView(pill,lp);
    pill.setAlpha(0);pill.setTranslationY(-dp(c,30));
    Spring.on(pill,Spring.Y).tune(new float[]{0.42f,0.78f}).to(0);Spring.on(pill,Spring.ALPHA).tune(Spring.SNAPPY).to(1);
    pill.postDelayed(()->{Spring.on(pill,Spring.Y).tune(new float[]{0.36f,1f}).to(-dp(c,30));Spring.on(pill,Spring.ALPHA).tune(Spring.SNAPPY).to(0,()->host.removeView(pill));},1700);
  }

  // ------------------------------------------------------------------------------------------------------------
  /** A segmented control whose thumb springs between segments and follows a drag. */
  static final class Segmented extends View {
    final String[] labels;int selected;float thumb;final Spring sp;IntConsumer pick,again;final Paint bg=new Paint(Paint.ANTI_ALIAS_FLAG),th=new Paint(Paint.ANTI_ALIAS_FLAG),tp;final RectF r=new RectF();boolean glass;
    Segmented(Context c,String[] labels,int selected,IntConsumer pick){
      super(c);this.labels=labels;this.selected=selected;this.thumb=selected;this.pick=pick;tp=new Paint(Paint.ANTI_ALIAS_FLAG);tp.setTypeface(Glint.inter(c));tp.setTextAlign(Paint.Align.CENTER);
      tp.setTextSize(android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP,14,c.getResources().getDisplayMetrics()));
      sp=new Spring(this,selected,v->{thumb=v;invalidate();},0.002f).tune(new float[]{0.34f,0.82f});
      th.setShadowLayer(dp(c,3),0,dp(c,1),0x22000000);setLayerType(LAYER_TYPE_SOFTWARE,null);setFocusable(true);
      updateDescription();
    }
    void updateDescription(){setContentDescription(labels[selected]+", "+(selected+1)+" of "+labels.length);}
    void setLabel(int i,String s){labels[i]=s;invalidate();updateDescription();}
    void select(int i,boolean animate){selected=i;if(animate)sp.to(i);else sp.snap(i);updateDescription();}
    @Override protected void onDraw(Canvas c){
      float w=getWidth(),h=getHeight(),pad=dp(getContext(),2);float seg=(w-2*pad)/labels.length;
      bg.setColor(glass?(P.dark?0x33FFFFFF:0x1A000000):P.fill);r.set(0,0,w,h);c.drawRoundRect(r,h/2,h/2,bg);
      th.setColor(glass?(P.dark?0xFF636366:0xFFFFFFFF):(P.dark?0xFF636366:0xFFFFFFFF));r.set(pad+seg*thumb,pad,pad+seg*thumb+seg,h-pad);c.drawRoundRect(r,(h-2*pad)/2,(h-2*pad)/2,th);
      for(int i=0;i<labels.length;i++){float near=1-Math.min(1,Math.abs(thumb-i));try{tp.setFontVariationSettings("'wght' "+(int)(480+140*near));}catch(Exception ignored){}tp.setColor(P.label);
        c.drawText(labels[i],pad+seg*i+seg/2,h/2-(tp.ascent()+tp.descent())/2,tp);}
    }
    @Override public boolean onTouchEvent(MotionEvent e){
      float w=getWidth(),seg=w/labels.length;int i=(int)Math.max(0,Math.min(labels.length-1,e.getX()/seg));
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN:getParent().requestDisallowInterceptTouchEvent(true);return true;
        case MotionEvent.ACTION_MOVE:if(i!=Math.round(sp.target)){sp.to(i);Haptics.tick(this);}return true;
        case MotionEvent.ACTION_UP:if(i!=selected){select(i,true);Haptics.tick(this);if(pick!=null)pick.accept(i);}else{sp.to(selected);if(again!=null){Haptics.tick(this);again.accept(i);}}return true;
        case MotionEvent.ACTION_CANCEL:sp.to(selected);return true;
      }
      return true;
    }
  }

  /** iOS switch: a pill whose knob springs across, stretching while pressed. */
  static final class Switch extends View {
    boolean on;float t,press;final Spring sp,pp;final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG),k=new Paint(Paint.ANTI_ALIAS_FLAG);java.util.function.Consumer<Boolean> change;
    Switch(Context c,boolean on,java.util.function.Consumer<Boolean> change){
      super(c);this.on=on;t=on?1:0;this.change=change;sp=new Spring(this,t,v->{t=v;invalidate();},0.002f).tune(new float[]{0.32f,0.78f});pp=new Spring(this,0,v->{press=v;invalidate();},0.002f).tune(Spring.PRESS);
      k.setColor(0xFFFFFFFF);k.setShadowLayer(dp(c,2.5f),0,dp(c,1.2f),0x33000000);setLayerType(LAYER_TYPE_SOFTWARE,null);
      setClickable(true);setOnClickListener(v->toggle());setAccessibilityDelegate(new AccessibilityDelegate(){@Override public void onInitializeAccessibilityNodeInfo(View host,android.view.accessibility.AccessibilityNodeInfo info){super.onInitializeAccessibilityNodeInfo(host,info);info.setCheckable(true);info.setChecked(Switch.this.on);info.setClassName("android.widget.Switch");}});
    }
    void toggle(){on=!on;sp.to(on?1:0);Haptics.tick(this);if(change!=null)change.accept(on);}
    @Override protected void onMeasure(int a,int b){setMeasuredDimension(dp(getContext(),51),dp(getContext(),31));}
    @Override public boolean onTouchEvent(MotionEvent e){int a=e.getActionMasked();if(a==MotionEvent.ACTION_DOWN)pp.tune(Spring.PRESS).to(1);if(a==MotionEvent.ACTION_UP||a==MotionEvent.ACTION_CANCEL)pp.tune(Spring.RELEASE).to(0);return super.onTouchEvent(e);}
    @Override protected void onDraw(Canvas c){
      float w=getWidth(),h=getHeight();int off=P.dark?0xFF39393D:0xFFE9E9EA;p.setColor(blend(off,P.green,t));c.drawRoundRect(0,0,w,h,h/2,h/2,p);
      float pad=dp(getContext(),2),kh=h-2*pad,kw=kh+dp(getContext(),7)*press;float x=pad+(w-2*pad-kw)*t;c.drawRoundRect(x,pad,x+kw,pad+kh,kh/2,kh/2,k);
    }
  }
  static int blend(int a,int b,float t){t=Math.max(0,Math.min(1,t));int aa=a>>>24,ar=(a>>16)&255,ag=(a>>8)&255,ab=a&255,ba=b>>>24,br=(b>>16)&255,bg=(b>>8)&255,bb=b&255;
    return ((int)(aa+(ba-aa)*t)<<24)|((int)(ar+(br-ar)*t)<<16)|((int)(ag+(bg-ag)*t)<<8)|(int)(ab+(bb-ab)*t);}

  // ------------------------------------------------------------------------------------------------------------
  interface SheetHost{FrameLayout overlay();void stack(float t);int insetTop();int insetBottom();void hideKeyboard();void sheetClosed(Sheet s);}
  /** A card sheet from the bottom: the screen behind shrinks into a rounded card; drag down (with velocity) to dismiss. */
  static class Sheet extends FrameLayout {
    final SheetHost host;final View scrim;final LinearLayout panel;final FrameLayout header,body;final Spring prog;boolean closing;float downY,startP;boolean dragging;VelocityTracker vt;final TextView title;
    View scrollable;Runnable onClosed;
    Sheet(Context c,SheetHost host,String heading){
      super(c);this.host=host;setClickable(true);
      scrim=new View(c);scrim.setOnClickListener(v->close());addView(scrim,new LayoutParams(-1,-1));
      panel=new LinearLayout(c);panel.setOrientation(LinearLayout.VERTICAL);panel.setBackground(round(P.dark?0xFF1C1C1E:0xFFF2F2F7,dp(c,14)));panel.setClipToOutline(true);
      header=new FrameLayout(c);
      View grab=new View(c);grab.setBackground(round(P.label3,dp(c,3)));header.addView(grab,new LayoutParams(dp(c,36),dp(c,5),Gravity.CENTER_HORIZONTAL|Gravity.TOP));((LayoutParams)grab.getLayoutParams()).topMargin=dp(c,6);
      title=text(c,heading,17,620,P.label);title.setGravity(Gravity.CENTER);title.setSingleLine();title.setEllipsize(TextUtils.TruncateAt.END);header.addView(title,new LayoutParams(-1,-1));title.setPadding(dp(c,90),0,dp(c,90),0);
      panel.addView(header,new LinearLayout.LayoutParams(-1,dp(c,58)));
      body=new FrameLayout(c);panel.addView(body,new LinearLayout.LayoutParams(-1,0,1));
      addView(panel,new LayoutParams(-1,-1));
      prog=new Spring(this,0,this::apply,0.0015f).tune(new float[]{0.45f,0.9f});
    }
    void left(View v){header.addView(v,new LayoutParams(-2,-1,Gravity.START));v.setPadding(dp(getContext(),16),0,dp(getContext(),8),0);}
    void right(View v){header.addView(v,new LayoutParams(-2,-1,Gravity.END));v.setPadding(dp(getContext(),8),0,dp(getContext(),16),0);}
    static TextView button(Context c,String s,boolean bold,Runnable run){TextView t=text(c,s,17,bold?620:430,P.blue);t.setGravity(Gravity.CENTER_VERTICAL);t.setOnClickListener(v->{if(run!=null)run.run();});pressFade(t);return t;}
    void insets(){LayoutParams lp=(LayoutParams)panel.getLayoutParams();lp.topMargin=host.insetTop()+dp(getContext(),12);panel.setLayoutParams(lp);}
    void apply(float p){float h=Math.max(1,getHeight()>0?getHeight():host.overlay().getHeight());panel.setTranslationY((1-p)*h);scrim.setBackgroundColor(Color.argb((int)(80*Math.max(0,Math.min(1,p))),0,0,0));host.stack(p);}
    void open(){host.overlay().addView(this,new LayoutParams(-1,-1));insets();host.hideKeyboard();if(!StudioMotion.enabled(getContext())){post(()->prog.snap(1));return;}apply(0);post(()->{apply(0);prog.to(1);});}
    void close(){if(closing)return;closing=true;host.hideKeyboard();prog.tune(new float[]{0.34f,1f}).to(0,()->{ViewGroup p=(ViewGroup)getParent();if(p!=null)p.removeView(this);host.stack(0);host.sheetClosed(this);if(onClosed!=null)onClosed.run();});}
    boolean atTop(){return scrollable==null||!scrollable.canScrollVertically(-1);}
    @Override public boolean onInterceptTouchEvent(MotionEvent e){
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN:downY=e.getRawY();startP=prog.value;dragging=false;if(vt!=null)vt.recycle();vt=VelocityTracker.obtain();vt.addMovement(e);return false;
        case MotionEvent.ACTION_MOVE:{if(vt!=null)vt.addMovement(e);float dy=e.getRawY()-downY;boolean inHeader=e.getY()<panel.getTop()+panel.getTranslationY()+header.getHeight();
          if(dy>ViewConfiguration.get(getContext()).getScaledTouchSlop()&&(atTop()||inHeader)&&e.getY()>panel.getTop()+panel.getTranslationY()){dragging=true;downY=e.getRawY();prog.stop();startP=prog.value;return true;}return false;}
      }
      return false;
    }
    @Override public boolean onTouchEvent(MotionEvent e){
      if(!dragging)return super.onTouchEvent(e);if(vt!=null)vt.addMovement(e);float h=Math.max(1,getHeight());
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_MOVE:{float np=startP-(e.getRawY()-downY)/h;if(np>1)np=1+(np-1)*0.12f;prog.snapQuiet(np);return true;}
        case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:{vt.computeCurrentVelocity(1000);float v=vt.getYVelocity();dragging=false;float dens=getResources().getDisplayMetrics().density;
          if(v>800*dens||prog.value<0.72f){prog.velocity=-v/h;close();}else prog.tune(new float[]{0.4f,0.86f}).fling(1,-v/h,null);return true;}
      }
      return true;
    }
  }

  /** Grouped list helpers in the iOS 26 inset style. */
  static LinearLayout group(Context c){LinearLayout g=new LinearLayout(c);g.setOrientation(LinearLayout.VERTICAL);g.setBackground(round(P.dark?0xFF2C2C2E:0xFFFFFFFF,dp(c,22)));g.setClipToOutline(true);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.leftMargin=lp.rightMargin=dp(c,16);g.setLayoutParams(lp);return g;}
  static void addRow(Context c,LinearLayout g,View row,int indentDp){if(g.getChildCount()>0){View sep=new View(c);sep.setBackgroundColor(P.sep);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,Math.max(1,Math.round(c.getResources().getDisplayMetrics().density*0.33f)));lp.leftMargin=dp(c,indentDp);g.addView(sep,lp);}g.addView(row,new LinearLayout.LayoutParams(-1,-2));}
  static TextView caption(Context c,String s){TextView t=text(c,s.toUpperCase(java.util.Locale.ROOT),13,430,P.label2);t.setLetterSpacing(0.02f);t.setPadding(dp(c,32),dp(c,22),dp(c,32),dp(c,7));return t;}
  static TextView footnote(Context c,String s){TextView t=text(c,s,13,430,P.label2);t.setPadding(dp(c,32),dp(c,7),dp(c,32),0);t.setLineSpacing(0,1.15f);return t;}
}
