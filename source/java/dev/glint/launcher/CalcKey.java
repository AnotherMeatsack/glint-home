package dev.glint.launcher;

import android.content.Context;
import android.graphics.*;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import java.util.ArrayList;

/**
 * One calculator key: a circle (or a capsule when it is wider or taller than round) that lights up the instant a
 * finger lands and fades back after, like iPhone's. Operators can be "selected" (inverted colours) while they wait for
 * the next number. Labels support simple ^{superscript} and _{subscript} markup; operators are drawn as strokes.
 */
final class CalcKey extends View {
  static final int DIGIT=0,FUNC=1,OP=2,SCI=3;

  final int role;final String id;String glyph;Runnable action;
  int fill,fillHi,fillSel,ink,inkSel;boolean toggled;
  float hi,sel;final Spring hiSpring,selSpring;
  final Paint shape=new Paint(Paint.ANTI_ALIAS_FLAG),text=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.SUBPIXEL_TEXT_FLAG),
    small=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.SUBPIXEL_TEXT_FLAG),stroke=new Paint(Paint.ANTI_ALIAS_FLAG),dot=new Paint(Paint.ANTI_ALIAS_FLAG);
  final ArrayList<String> segs=new ArrayList<>();final ArrayList<Integer> kinds=new ArrayList<>();
  final Path path=new Path();final int slop;boolean down;

  CalcKey(Context c,String id,int role,String label,String glyph,String description,Runnable action){
    super(c);this.id=id;this.role=role;this.glyph=glyph;this.action=action;
    slop=ViewConfiguration.get(c).getScaledTouchSlop();
    Typeface tf=Glint.inter(c);text.setTypeface(tf);small.setTypeface(tf);
    int weight=role==DIGIT?420:role==SCI?460:520;
    try{text.setFontVariationSettings("'wght' "+weight+", 'opsz' 32");small.setFontVariationSettings("'wght' "+(weight+40)+", 'opsz' 18");}catch(Exception ignored){}
    text.setFontFeatureSettings("'tnum', 'kern'");
    stroke.setStyle(Paint.Style.STROKE);stroke.setStrokeCap(Paint.Cap.ROUND);stroke.setStrokeJoin(Paint.Join.ROUND);
    hiSpring=new Spring(this,0,v->{hi=Math.max(0,Math.min(1,v));invalidate();},0.002f);
    selSpring=new Spring(this,0,v->{sel=Math.max(0,Math.min(1,v));invalidate();},0.002f).tune(new float[]{0.22f,1f});
    setLabel(label,description);
    setClickable(true);setFocusable(true);
    setOnClickListener(v->{if(this.action!=null)this.action.run();});
  }

  void colors(int fill,int fillHi,int fillSel,int ink,int inkSel){this.fill=fill;this.fillHi=fillHi;this.fillSel=fillSel;this.ink=ink;this.inkSel=inkSel;invalidate();}

  void setLabel(String label,String description){
    segs.clear();kinds.clear();
    if(label!=null){
      StringBuilder b=new StringBuilder();int i=0;
      while(i<label.length()){
        char ch=label.charAt(i);
        if((ch=='^'||ch=='_')&&i+1<label.length()&&label.charAt(i+1)=='{'){
          int end=label.indexOf('}',i);if(end<0)end=label.length();
          if(b.length()>0){segs.add(b.toString());kinds.add(0);b.setLength(0);}
          segs.add(label.substring(i+2,end));kinds.add(ch=='^'?1:2);i=end+1;continue;
        }
        b.append(ch);i++;
      }
      if(b.length()>0){segs.add(b.toString());kinds.add(0);}
    }
    setContentDescription(description);invalidate();
  }
  void setGlyph(String g,String description){glyph=g;setContentDescription(description);invalidate();}

  /** The selected (waiting) operator state. */
  void select(boolean on,boolean animate){
    float t=on?1:0;
    if(!animate){selSpring.snapQuiet(t);return;}
    if(selSpring.target!=t)selSpring.to(t);
  }
  void toggle(boolean on){if(toggled!=on){toggled=on;invalidate();}}

  static int mix(int a,int b,float t){
    if(t<=0)return a;if(t>=1)return b;
    int aa=a>>>24,ar=(a>>16)&255,ag=(a>>8)&255,ab=a&255,ba=b>>>24,br=(b>>16)&255,bg=(b>>8)&255,bb=b&255;
    return ((int)(aa+(ba-aa)*t)<<24)|((int)(ar+(br-ar)*t)<<16)|((int)(ag+(bg-ag)*t)<<8)|(int)(ab+(bb-ab)*t);
  }

  @Override protected void onDraw(Canvas c){
    float w=getWidth(),h=getHeight();if(w<=0||h<=0)return;
    float base=Math.min(w,h),r=base/2f;
    int f=toggled?fillSel:mix(fill,fillSel,sel);
    f=mix(f,sel>0.5f&&!toggled?mix(fillSel,fillHi,0.35f):fillHi,hi);
    shape.setColor(f);c.drawRoundRect(0,0,w,h,r,r,shape);
    int col=mix(ink,inkSel,toggled?0:sel);
    if(glyph!=null)drawGlyph(c,w,h,base,col);else drawLabel(c,w,h,base,col);
  }

  void drawLabel(Canvas c,float w,float h,float base,int col){
    if(segs.isEmpty())return;
    float fs=Math.max(1f,Math.min(1.15f,getResources().getConfiguration().fontScale));
    float size=base*(role==DIGIT?0.45f:role==OP?0.45f:role==FUNC?0.36f:0.36f)*fs;
    // Long labels ("Rand", "sinh⁻¹") get the same treatment iPhone gives them: smaller, never clipped.
    float total=measure(size);float maxW=w*(role==SCI?0.78f:0.7f);
    if(total>maxW){size*=maxW/total;total=measure(size);}
    text.setColor(col);small.setColor(col);
    float baseline=h/2f+size*0.727f/2f;
    float x=w/2f-total/2f;
    for(int i=0;i<segs.size();i++){
      int k=kinds.get(i);Paint p=k==0?text:small;
      float y=k==1?baseline-size*0.36f:k==2?baseline+size*0.18f:baseline;
      c.drawText(segs.get(i),x,y,p);x+=p.measureText(segs.get(i));
    }
  }
  float measure(float size){
    text.setTextSize(size);small.setTextSize(size*0.62f);float t=0;
    for(int i=0;i<segs.size();i++)t+=(kinds.get(i)==0?text:small).measureText(segs.get(i));
    return t;
  }

  void drawGlyph(Canvas c,float w,float h,float base,int col){
    float cx=w/2f,cy=h/2f,s=base*0.165f,sw=base*0.042f;
    stroke.setColor(col);stroke.setStrokeWidth(sw);dot.setColor(col);
    switch(glyph){
      case "+":c.drawLine(cx-s,cy,cx+s,cy,stroke);c.drawLine(cx,cy-s,cx,cy+s,stroke);break;
      case "-":c.drawLine(cx-s,cy,cx+s,cy,stroke);break;
      case "*":{float d=s*0.74f;c.drawLine(cx-d,cy-d,cx+d,cy+d,stroke);c.drawLine(cx+d,cy-d,cx-d,cy+d,stroke);break;}
      case "/":c.drawLine(cx-s,cy,cx+s,cy,stroke);c.drawCircle(cx,cy-s*0.66f,sw*0.82f,dot);c.drawCircle(cx,cy+s*0.66f,sw*0.82f,dot);break;
      case "=":c.drawLine(cx-s,cy-s*0.34f,cx+s,cy-s*0.34f,stroke);c.drawLine(cx-s,cy+s*0.34f,cx+s,cy+s*0.34f,stroke);break;
      case "+-":{
        // A plus over a minus, split by a slash, like iPhone's ± key.
        float q=s*0.52f;stroke.setStrokeWidth(sw*0.85f);
        float px=cx-s*0.62f,py=cy-s*0.55f;c.drawLine(px-q,py,px+q,py,stroke);c.drawLine(px,py-q,px,py+q,stroke);
        c.drawLine(cx+s*0.42f,cy-s*0.95f,cx-s*0.42f,cy+s*0.95f,stroke);
        float mx=cx+s*0.62f,my=cy+s*0.55f;c.drawLine(mx-q,my,mx+q,my,stroke);break;
      }
      case "%":{
        float q=s*0.3f;stroke.setStrokeWidth(sw*0.8f);
        c.drawCircle(cx-s*0.58f,cy-s*0.58f,q,stroke);c.drawCircle(cx+s*0.58f,cy+s*0.58f,q,stroke);
        c.drawLine(cx+s*0.72f,cy-s*0.95f,cx-s*0.72f,cy+s*0.95f,stroke);break;
      }
      case "back":{
        // delete.left: a key cap pointing left with an × in it.
        float hw=s*1.2f,hh=s*0.82f,tip=s*0.62f,rr=s*0.18f;stroke.setStrokeWidth(sw*0.85f);
        path.reset();path.moveTo(cx-hw,cy);path.lineTo(cx-hw+tip,cy-hh);path.lineTo(cx+hw-rr,cy-hh);path.quadTo(cx+hw,cy-hh,cx+hw,cy-hh+rr);
        path.lineTo(cx+hw,cy+hh-rr);path.quadTo(cx+hw,cy+hh,cx+hw-rr,cy+hh);path.lineTo(cx-hw+tip,cy+hh);path.close();c.drawPath(path,stroke);
        float xx=cx+s*0.3f,d=s*0.32f;c.drawLine(xx-d,cy-d,xx+d,cy+d,stroke);c.drawLine(xx+d,cy-d,xx-d,cy+d,stroke);break;
      }
      case "calc":{
        float hw=s*0.72f,hh=s*0.98f;stroke.setStrokeWidth(sw*0.8f);
        c.drawRoundRect(cx-hw,cy-hh,cx+hw,cy+hh,s*0.24f,s*0.24f,stroke);
        c.drawLine(cx-hw*0.5f,cy-hh*0.5f,cx+hw*0.5f,cy-hh*0.5f,stroke);
        float rd=sw*0.62f;
        for(int i=0;i<3;i++)for(int j=0;j<3;j++)c.drawCircle(cx+(i-1)*hw*0.5f,cy+hh*0.06f+j*hh*0.34f,rd,dot);
        break;
      }
    }
  }

  // ---------------------------------------------------------------------------------------------------------------
  // Touch: light on contact, act on release inside, fade after. Sliding off cancels, sliding back re-arms.

  @Override public boolean onTouchEvent(MotionEvent e){
    if(!isEnabled())return false;
    switch(e.getActionMasked()){
      case MotionEvent.ACTION_DOWN:
        down=true;hiSpring.snapQuiet(1);
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        return true;
      case MotionEvent.ACTION_MOVE:{
        boolean inside=e.getX()>=-slop&&e.getY()>=-slop&&e.getX()<=getWidth()+slop&&e.getY()<=getHeight()+slop;
        if(inside!=down){down=inside;if(inside)hiSpring.snapQuiet(1);else fade();}
        return true;
      }
      case MotionEvent.ACTION_UP:
        if(down){down=false;fade();performClick();}
        return true;
      case MotionEvent.ACTION_CANCEL:down=false;fade();return true;
    }
    return true;
  }
  void fade(){hiSpring.tune(new float[]{0.5f,1f}).to(0);}
}
