package dev.glint.launcher;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;

/**
 * The Live Island: one capsule that always shows the most important live thing and morphs when it changes.
 * Compact: icon · one line · accessory. Expanded (on arrival): icon · title · two lines · accessory.
 */
final class IslandView extends FrameLayout {
  static final class State {
    String key="";Drawable icon;Bitmap art;boolean round;String title="",text="",accessory="";int accent=Glint.INK2;boolean live;boolean media;boolean playing;
    String description(){return title+(text.isEmpty()?"":". "+text)+(accessory.isEmpty()?"":". "+accessory);}
  }

  final Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG),rim=new Paint(Paint.ANTI_ALIAS_FLAG);
  final RectF shape=new RectF();final Path clip=new Path();
  final LinearLayout compact,expanded;final ImageView cIcon,eIcon;final TextView cLine,cAccessory,eTitle,eText,eAccessory;
  final Equalizer eq;
  float w,h;final Spring widthSpring,heightSpring,expandSpring;float expand;   // 0 compact … 1 expanded
  State state=new State();final Runnable collapse=()->setExpanded(false,true);
  final int compactH,expandedH,margin;

  IslandView(Context c){
    super(c);setWillNotDraw(false);setClipChildren(false);
    compactH=Glint.dp(c,44);expandedH=Glint.dp(c,96);margin=Glint.dp(c,18);
    fill.setColor(0xF2050507);
    rim.setStyle(Paint.Style.STROKE);rim.setStrokeWidth(Math.max(1,Glint.dp(c,0.7f)));rim.setColor(0x26FFFFFF);
    setElevation(Glint.dp(c,6));
    setOutlineProvider(new ViewOutlineProvider(){public void getOutline(View v,Outline o){o.setRoundRect(Math.round(shape.left),Math.round(shape.top),Math.round(shape.right),Math.round(shape.bottom),shape.height()/2f);o.setAlpha(0.35f);}});

    compact=new LinearLayout(c);compact.setGravity(Gravity.CENTER_VERTICAL);compact.setPadding(Glint.dp(c,9),0,Glint.dp(c,16),0);
    cIcon=new ImageView(c);cIcon.setScaleType(ImageView.ScaleType.CENTER_CROP);compact.addView(cIcon,new LinearLayout.LayoutParams(Glint.dp(c,28),Glint.dp(c,28)));
    cLine=Glint.text(c,"",13.5f,560,Glint.INK);cLine.setSingleLine();cLine.setEllipsize(TextUtils.TruncateAt.END);cLine.setPadding(Glint.dp(c,10),0,Glint.dp(c,10),0);
    compact.addView(cLine,new LinearLayout.LayoutParams(0,-2,1));
    eq=new Equalizer(c);compact.addView(eq,new LinearLayout.LayoutParams(Glint.dp(c,18),Glint.dp(c,16)));
    cAccessory=Glint.numerals(Glint.text(c,"",12.5f,560,Glint.INK2));compact.addView(cAccessory);
    addView(compact,new LayoutParams(-1,compactH));

    expanded=new LinearLayout(c);expanded.setGravity(Gravity.CENTER_VERTICAL);expanded.setPadding(Glint.dp(c,14),0,Glint.dp(c,18),0);
    eIcon=new ImageView(c);eIcon.setScaleType(ImageView.ScaleType.CENTER_CROP);expanded.addView(eIcon,new LinearLayout.LayoutParams(Glint.dp(c,48),Glint.dp(c,48)));
    LinearLayout words=new LinearLayout(c);words.setOrientation(LinearLayout.VERTICAL);words.setPadding(Glint.dp(c,13),0,Glint.dp(c,8),0);
    eTitle=Glint.text(c,"",15,640,Glint.INK);eTitle.setSingleLine();eTitle.setEllipsize(TextUtils.TruncateAt.END);words.addView(eTitle);
    eText=Glint.text(c,"",13.5f,430,Glint.INK2);eText.setMaxLines(2);eText.setEllipsize(TextUtils.TruncateAt.END);eText.setPadding(0,Glint.dp(c,3),0,0);eText.setLineSpacing(0,1.08f);words.addView(eText);
    expanded.addView(words,new LinearLayout.LayoutParams(0,-2,1));
    eAccessory=Glint.numerals(Glint.text(c,"",12,560,Glint.INK3));eAccessory.setGravity(Gravity.END|Gravity.TOP);expanded.addView(eAccessory);
    addView(expanded,new LayoutParams(-1,expandedH));
    expanded.setAlpha(0);

    widthSpring=new Spring(this,0,v->{w=v;reshape();},0.4f).tune(Spring.EXPRESSIVE);
    heightSpring=new Spring(this,compactH,v->{h=v;reshape();},0.4f).tune(Spring.EXPRESSIVE);
    expandSpring=new Spring(this,0,v->{expand=v;compact.setAlpha(Math.max(0,1-v*2.2f));expanded.setAlpha(Math.max(0,(v-0.35f)/0.65f));expanded.setTranslationY((1-v)*-Glint.dp(getContext(),6));},0.003f).tune(Spring.EXPRESSIVE);
    h=compactH;
    setFocusable(true);
    StudioMotion.press(this);
  }

  @Override protected void onMeasure(int ws,int hs){
    int width=MeasureSpec.getSize(ws);
    for(int i=0;i<getChildCount();i++){View v=getChildAt(i);v.measure(MeasureSpec.makeMeasureSpec(width,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(v==compact?compactH:expandedH,MeasureSpec.EXACTLY));}
    setMeasuredDimension(width,expandedH);
  }
  @Override protected void onLayout(boolean ch,int l,int t,int r,int b){
    for(int i=0;i<getChildCount();i++){View v=getChildAt(i);if(v!=compact)v.layout(0,0,v.getMeasuredWidth(),v.getMeasuredHeight());}
    if(w==0){w=targetWidth();widthSpring.snap(w);}
    compact.layout(0,0,0,0);reshape();
  }

  /** Compact width hugs its content, like a capsule that grows only as much as it needs. */
  int targetWidth(){
    int full=getWidth();if(full<=0)return 0;
    if(expandSpring.target>0.5f)return full;
    int content=Math.max(Math.round(contentWidth()),sticky);
    return Math.max(Glint.dp(getContext(),148),Math.min(full,content+Glint.dp(getContext(),22)));
  }
  /**
   * The ticker keeps one width for all the cards it cycles through (the widest), so the capsule holds still and only
   * its line changes. Set whenever the set of cards changes.
   */
  int sticky;boolean expandOnArrival=true;
  void tickerWidth(java.util.List<State> cards){
    int max=0;android.graphics.Paint p=cLine.getPaint(),a=cAccessory.getPaint();
    for(State s:cards){
      String line=s.title.isEmpty()?s.text:s.title+(s.text.isEmpty()?"":"  "+s.text);
      float wdt=Glint.dp(getContext(),9+28+10+10+16)+p.measureText(line)+a.measureText(s.accessory)+(s.media?Glint.dp(getContext(),18):0);
      max=Math.max(max,Math.round(wdt));
    }
    if(max!=sticky){sticky=max;if(expandSpring.target<0.5f&&getWidth()>0)widthSpring.to(targetWidth());}
  }
  float contentWidth(){
    float textW=cLine.getPaint().measureText(cLine.getText().toString());
    float acc=cAccessory.getPaint().measureText(cAccessory.getText().toString());
    return Glint.dp(getContext(),9+28+10+10+16)+textW+acc+(eq.getVisibility()==VISIBLE?Glint.dp(getContext(),18):0);
  }

  void reshape(){
    float left=(getWidth()-w)/2f;
    shape.set(left,0,left+w,h);
    clip.reset();clip.addRoundRect(shape,h/2f,h/2f,Path.Direction.CW);
    // Children are laid out full width; center the compact row inside the capsule.
    int cw=Math.max(1,Math.round(w));
    // Width beyond what the content needs is split evenly, so icon and text sit centered in the capsule.
    int extra=Math.max(0,Math.round(w-contentWidth()-Glint.dp(getContext(),4)));
    int pl=Glint.dp(getContext(),9)+extra/2,pr=Glint.dp(getContext(),16)+(extra-extra/2);
    boolean padChanged=compact.getPaddingLeft()!=pl||compact.getPaddingRight()!=pr;
    if(padChanged)compact.setPadding(pl,0,pr,0);
    if(padChanged||compact.getWidth()!=cw){compact.measure(MeasureSpec.makeMeasureSpec(cw,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(compactH,MeasureSpec.EXACTLY));compact.layout(0,0,cw,compactH);}
    compact.setTranslationX(left);
    expanded.setTranslationX(left);
    invalidate();invalidateOutline();
  }

  @Override protected void dispatchDraw(Canvas c){
    c.drawRoundRect(shape,h/2f,h/2f,fill);
    c.save();c.clipPath(clip);super.dispatchDraw(c);c.restore();
    RectF r=new RectF(shape);r.inset(rim.getStrokeWidth()/2,rim.getStrokeWidth()/2);c.drawRoundRect(r,r.height()/2f,r.height()/2f,rim);
  }

  @Override public boolean dispatchTouchEvent(MotionEvent e){
    if(e.getActionMasked()==MotionEvent.ACTION_DOWN&&(getAlpha()<0.5f||!shape.contains(e.getX(),e.getY())))return false;
    return super.dispatchTouchEvent(e);
  }

  /** Apply new content. {@code arrival} morphs open briefly, as new information lands. */
  void show(State s,boolean arrival){
    boolean changed=!s.key.equals(state.key)||!s.text.equals(state.text)||!s.title.equals(state.title)||s.playing!=state.playing||!s.accessory.equals(state.accessory);
    state=s;
    setIcon(cIcon,s,Glint.dp(getContext(),28));setIcon(eIcon,s,Glint.dp(getContext(),48));
    android.text.SpannableStringBuilder line=new android.text.SpannableStringBuilder(s.title.isEmpty()?s.text:s.title);
    // Never show a stub like "Sho…": if fewer than ~8 characters of the secondary text would fit, show the title alone.
    float room=getWidth()-Glint.dp(getContext(),9+28+10+10+16+18)-cAccessory.getPaint().measureText(s.accessory);
    boolean textFits=getWidth()<=0||room-cLine.getPaint().measureText(line+"  ")>cLine.getPaint().measureText("abcdefgh");
    if(!s.title.isEmpty()&&!s.text.isEmpty()&&textFits){int at=line.length();line.append("  ").append(s.text);line.setSpan(new android.text.style.ForegroundColorSpan(Glint.INK2),at,line.length(),0);}
    if(!cLine.getText().toString().equals(line.toString())){
      cLine.setText(line);
      if(changed&&isShown()&&StudioMotion.enabled(getContext())&&!arrival){
        // A ticker: the new line rises into place from below; the icon gives a small turn as it changes.
        cLine.setAlpha(0.02f);cLine.setTranslationY(Glint.dp(getContext(),12));Spring.to(cLine,Spring.ALPHA,1,Spring.STANDARD);Spring.to(cLine,Spring.Y,0,new float[]{0.46f,0.9f});
        cIcon.setScaleX(0.6f);cIcon.setScaleY(0.6f);cIcon.setAlpha(0.02f);   // never exactly 0: a view faded to 0 can stop being drawn
        Spring.to(cIcon,Spring.SCALE,1,new float[]{0.42f,0.62f});Spring.to(cIcon,Spring.ALPHA,1,Spring.SNAPPY);
      }
    }
    cAccessory.setText(s.accessory);eTitle.setText(s.title.isEmpty()?s.text:s.title);eText.setText(s.title.isEmpty()?"":s.text);eAccessory.setText(s.accessory);
    eq.setVisibility(s.media?VISIBLE:GONE);eq.playing(s.media&&s.playing&&isShown());
    setContentDescription(s.description());
    if(arrival&&changed&&expandOnArrival){setExpanded(true,true);removeCallbacks(collapse);postDelayed(collapse,3600);Haptics.arrive(this);}
    else if(arrival&&changed){
      // On Home the panel never grows over the widgets: the news rolls in and the capsule gives one soft bounce.
      if(expandSpring.target>0.5f)setExpanded(false,true);
      if(StudioMotion.enabled(getContext())){Spring b=Spring.on(this,Spring.SCALE);b.velocity=0.55f;b.tune(new float[]{0.42f,0.5f}).to(1);}
      Haptics.arrive(this);
      if(expandSpring.target<0.5f)widthSpring.to(targetWidth());
    }
    else if(expandSpring.target<0.5f)widthSpring.to(targetWidth());
  }

  void setExpanded(boolean on,boolean animate){
    float t=on?1:0;
    if(animate&&StudioMotion.enabled(getContext())){expandSpring.to(t);heightSpring.to(on?expandedH:compactH);widthSpring.to(on?getWidth():targetWidthFor(false));}
    else{expandSpring.snap(t);heightSpring.snap(on?expandedH:compactH);widthSpring.snap(on?getWidth():targetWidthFor(false));}
  }
  int targetWidthFor(boolean expanded){float keep=expandSpring.target;expandSpring.target=expanded?1:0;int w=targetWidth();expandSpring.target=keep;return w;}

  void setIcon(ImageView v,State s,int size){
    if(s.art!=null){
      v.setImageDrawable(new BitmapDrawable(getResources(),s.art));
    }else if(s.icon!=null){v.setImageDrawable(s.icon);}
    else v.setImageDrawable(null);
    v.setClipToOutline(true);
    v.setOutlineProvider(new ViewOutlineProvider(){public void getOutline(View view,Outline o){if(s.round)o.setOval(0,0,view.getWidth(),view.getHeight());else o.setRoundRect(0,0,view.getWidth(),view.getHeight(),view.getWidth()*0.24f);}});
  }

  void visible(boolean on){eq.playing(on&&state.media&&state.playing);}

  /** Three bars that move while music plays (≈30 fps, only while Home is visible). */
  static final class Equalizer extends View {
    final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);boolean on;long start=System.nanoTime();
    Equalizer(Context c){super(c);p.setColor(0xFFFF8FB1);}
    void playing(boolean playing){if(on==playing)return;on=playing;if(on){start=System.nanoTime();postInvalidateOnAnimation();}else invalidate();}
    @Override protected void onDraw(Canvas c){
      float w=getWidth(),h=getHeight(),bw=w/5f;double t=(System.nanoTime()-start)/1e9;
      for(int i=0;i<3;i++){
        float v=on?(float)(0.35+0.65*Math.abs(Math.sin(t*(3.1+i*1.3)+i*1.7))):0.3f;
        float bh=Math.max(bw,h*v);float x=i*bw*2;
        c.drawRoundRect(x,(h-bh)/2f,x+bw,(h+bh)/2f,bw/2,bw/2,p);
      }
      if(on&&isShown())postOnAnimationDelayed(this::invalidate,32);
    }
  }
}
