package dev.glint.launcher;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.util.Locale;

/**
 * Safari's bottom bar: a floating glass address pill above a row of toolbar buttons. Scrolling down shrinks it to a
 * small domain label; tapping it opens an address field that rides above the keyboard; a sideways drag on the pill
 * switches tabs and an upward flick opens the tab overview. Find on Page reuses the same pill.
 */
@SuppressLint("ViewConstructor")
final class SafariBar extends FrameLayout {
  static final int BROWSE=0,EDIT=1,FIND=2;
  final SafariActivity a;final float d;int mode=BROWSE;
  float xp=1,ep=0,ime,progress,progressAlpha;final Spring xs,es,progS,progA;int insetB;
  final Pill pill;final EditText field,findField;final ImageView clear,cancel,up,down;final TextView count;final LinearLayout tools;
  final ImageView back,fwd,share,book,tabs;
  String label="",neighbor="";boolean blank=true,search,loading;float swipeF,swipeDx;int neighborDir;
  boolean completing;String typed="";
  final Paint backdrop=new Paint();int backdropTop=-1;int backdropColor;

  SafariBar(SafariActivity a){
    super(a);this.a=a;d=getResources().getDisplayMetrics().density;setClipChildren(false);setWillNotDraw(false);
    xs=new Spring(this,1,v->{xp=v;relayout();},0.001f).tune(new float[]{0.42f,0.9f});
    es=new Spring(this,0,v->{ep=v;relayout();},0.001f).tune(new float[]{0.4f,0.88f});
    progS=new Spring(this,0,v->{progress=v;pillInvalidate();},0.001f).tune(new float[]{0.5f,1f});
    progA=new Spring(this,0,v->{progressAlpha=v;pillInvalidate();},0.003f).tune(new float[]{0.3f,1f});

    tools=new LinearLayout(a);tools.setGravity(Gravity.CENTER_VERTICAL);tools.setPadding(dp(8),0,dp(8),0);
    back=tool("back","Back",a::goBack);fwd=tool("forward","Forward",a::goForward);share=tool("share","Share",a::sharePage);book=tool("book","Bookmarks and History",a::showLibrary);tabs=tool("tabs","Tabs",()->a.openOverview(true));
    back.setOnLongClickListener(v->{a.historyMenu(v,true);return true;});fwd.setOnLongClickListener(v->{a.historyMenu(v,false);return true;});
    book.setOnLongClickListener(v->{a.toggleBookmark();return true;});tabs.setOnLongClickListener(v->{a.tabsMenu(v);return true;});
    addView(tools,new LayoutParams(-1,dp(46),Gravity.BOTTOM));

    pill=new Pill(a);addView(pill,new LayoutParams(-1,-1));

    field=new EditText(a);Glint.style(field,17,430,SafariViews.P.label);field.setBackground(null);field.setSingleLine();field.setPadding(0,0,0,0);
    field.setHint("Search or enter website name");field.setHintTextColor(SafariViews.P.label2);field.setSelectAllOnFocus(true);
    field.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
    field.setImeOptions(EditorInfo.IME_ACTION_GO|(a.privateMode?EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING:0));
    field.setOnEditorActionListener((v,id,e)->{a.submitAddress(field.getText().toString());return true;});
    field.setHighlightColor(SafariViews.P.dark?0x660A84FF:0x55007AFF);
    field.addTextChangedListener(new TextWatcher(){
      int before;String prior="";
      public void beforeTextChanged(CharSequence s,int st,int c,int af){prior=s.toString();}
      public void onTextChanged(CharSequence s,int st,int b,int c){before=b;}
      public void afterTextChanged(Editable s){
        if(completing||mode!=EDIT)return;
        String now=s.toString();int selS=field.getSelectionStart(),selE=field.getSelectionEnd();
        // Typed text is what precedes the inline completion (the selected tail).
        String t=selE==now.length()&&selS<selE?now.substring(0,selS):now;
        boolean grew=t.length()>typed.length()&&t.startsWith(typed);typed=t;
        clear.setVisibility(now.isEmpty()?INVISIBLE:VISIBLE);
        a.queryChanged(t);
        if(grew&&selS==selE&&selE==now.length())inlineComplete(t);
      }});
    field.setContentDescription("Address");styleField(field);
    addView(field,new LayoutParams(-1,dp(50),Gravity.BOTTOM));
    field.setVisibility(INVISIBLE);   // until editing starts; left visible it sits over the bar and takes the tap without entering edit mode

    findField=new EditText(a);Glint.style(findField,17,430,SafariViews.P.label);findField.setBackground(null);findField.setSingleLine();findField.setPadding(0,0,0,0);
    findField.setHint("Find on Page");findField.setHintTextColor(SafariViews.P.label2);findField.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
    findField.setImeOptions(EditorInfo.IME_ACTION_SEARCH);findField.setOnEditorActionListener((v,id,e)->{a.findNext(true);return true;});
    findField.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int c,int af){}public void onTextChanged(CharSequence s,int st,int b,int c){}public void afterTextChanged(Editable s){if(mode==FIND)a.find(s.toString());}});
    findField.setContentDescription("Find on page");styleField(findField);
    addView(findField,new LayoutParams(-1,dp(50),Gravity.BOTTOM));findField.setVisibility(INVISIBLE);

    clear=SafariViews.glyph(a,"xmark.circle",SafariViews.P.label3,40,18,"Clear text",()->{field.setText("");typed="";a.queryChanged("");});
    addView(clear,new LayoutParams(dp(40),dp(50),Gravity.BOTTOM|Gravity.END));
    count=SafariViews.text(a,"",14,430,SafariViews.P.label2);count.setGravity(Gravity.CENTER_VERTICAL|Gravity.END);Glint.numerals(count);addView(count,new LayoutParams(dp(70),dp(50),Gravity.BOTTOM|Gravity.END));
    up=SafariViews.glyph(a,"chevron.up",SafariViews.P.blue,38,18,"Previous match",()->a.findNext(false));addView(up,new LayoutParams(dp(38),dp(50),Gravity.BOTTOM|Gravity.END));
    down=SafariViews.glyph(a,"chevron.down",SafariViews.P.blue,38,18,"Next match",()->a.findNext(true));addView(down,new LayoutParams(dp(38),dp(50),Gravity.BOTTOM|Gravity.END));

    cancel=new ImageView(a);cancel.setImageDrawable(SafariViews.icon("xmark",SafariViews.P.label).weight(2.1f));int p=dp(14);cancel.setPadding(p,p,p,p);
    GradientDrawable g=new GradientDrawable();g.setShape(GradientDrawable.OVAL);g.setColor(SafariViews.P.glass);g.setStroke(Math.max(1,dp(0.6f)),SafariViews.P.rim);cancel.setBackground(g);cancel.setElevation(dp(6));
    cancel.setContentDescription("Cancel");cancel.setOnClickListener(v->{if(mode==FIND)a.endFind();else a.endEdit(true);});StudioMotion.press(cancel,0.9f);
    addView(cancel,new LayoutParams(dp(48),dp(48),Gravity.BOTTOM|Gravity.END));
    relayout();
  }
  int dp(float v){return Math.round(v*d);}
  /** System-blue caret and selection handles instead of the theme's accent. */
  void styleField(EditText e){
    e.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);int blue=SafariViews.P.blue;
    GradientDrawable caret=new GradientDrawable();caret.setColor(blue);caret.setSize(dp(2),dp(22));e.setTextCursorDrawable(caret);
    try{android.graphics.drawable.Drawable h=e.getTextSelectHandle().mutate();h.setTint(blue);e.setTextSelectHandle(h);
      android.graphics.drawable.Drawable l=e.getTextSelectHandleLeft().mutate();l.setTint(blue);e.setTextSelectHandleLeft(l);
      android.graphics.drawable.Drawable r=e.getTextSelectHandleRight().mutate();r.setTint(blue);e.setTextSelectHandleRight(r);}catch(Exception ignored){}
  }
  ImageView tool(String glyph,String desc,Runnable run){ImageView v=SafariViews.glyph(a,glyph,SafariViews.P.blue,46,24,desc,run);tools.addView(v,new LinearLayout.LayoutParams(0,-1,1));return v;}

  @Override protected void onSizeChanged(int w,int h,int ow,int oh){super.onSizeChanged(w,h,ow,oh);post(this::relayout);}
  void insets(int bottom){insetB=bottom;ViewGroup.LayoutParams lp=getLayoutParams();if(lp!=null){lp.height=bottom+dp(118);setLayoutParams(lp);}
    ((LayoutParams)tools.getLayoutParams()).bottomMargin=bottom;tools.setLayoutParams(tools.getLayoutParams());relayout();}
  /** Height the page should leave free at the bottom when the bar is collapsed. */
  int collapsedHeight(){return insetB+dp(34);}

  void setIme(float offset){ime=offset;setTranslationY(-offset);}

  // ---------------------------------------------------------------------------------------------------------------
  void expand(boolean on){if(mode!=BROWSE&&!on)return;float t=on?1:0;if(Math.abs(xs.target-t)<0.001f)return;if(StudioMotion.enabled(a))xs.tune(on?new float[]{0.42f,0.86f}:new float[]{0.38f,1f}).to(t);else xs.snap(t);a.barMoved();}
  boolean expanded(){return xs.target>0.5f;}

  void setMode(int m){
    if(m==mode)return;int was=mode;mode=m;
    field.setVisibility(m==EDIT?VISIBLE:INVISIBLE);findField.setVisibility(m==FIND?VISIBLE:INVISIBLE);
    if(m!=BROWSE)xs.snap(1);
    if(StudioMotion.enabled(a))es.to(m==BROWSE?0:1);else es.snap(m==BROWSE?0:1);
    ((ImageView)cancel).setImageDrawable(SafariViews.icon(m==FIND?"check":"xmark",m==FIND?SafariViews.P.blue:SafariViews.P.label).weight(2.1f));cancel.setContentDescription(m==FIND?"Done":"Cancel");
    relayout();
  }

  void showPage(String url,String title,boolean loading){
    blank=url==null||url.isEmpty();String terms=SafariStore.searchTerms(url);search=terms!=null&&!terms.isEmpty();
    label=blank?"Search or enter website name":search?terms:"about:blank".equals(url)?"":SafariStore.displayHost(url);
    pill.setContentDescription(blank?"Address, search or enter website name":"Address, "+label);
    setLoading(loading);pillInvalidate();
  }
  void setLoading(boolean l){loading=l;if(l){progA.snap(1);}pillInvalidate();}
  void setProgress(int p){
    float t=Math.max(0.08f,p/100f);if(t<progS.target)progS.snap(t);else progS.to(t);
    if(p>=100){progS.to(1);progA.to(0);loading=false;}else{if(progA.target<1)progA.snap(1);loading=true;}
    pillInvalidate();
  }
  /** Shows a tab's loading state at once (no animation), used when switching tabs. */
  void progressState(boolean l,int p){loading=l;if(l){progA.snap(1);progS.snap(Math.max(0.08f,p/100f));}else{progA.snap(0);progS.snap(0);}pillInvalidate();}
  void setNav(boolean canBack,boolean canForward){back.setEnabled(canBack);back.setAlpha(canBack?1:0.3f);fwd.setEnabled(canForward);fwd.setAlpha(canForward?1:0.3f);}
  void setFindCount(int at,int total,boolean done){count.setText(findField.getText().length()==0?"":total==0?(done?"No matches":""):(at+1)+" of "+total);}

  /** fraction: how far the page has moved, in page widths; the label moves by the same share of the pill. */
  void swipe(float fraction,String neighborLabel,int dir){swipeF=fraction;neighbor=neighborLabel==null?"":neighborLabel;neighborDir=dir;pillInvalidate();}

  void inlineComplete(String t){
    String best=a.store.complete(t);if(best==null||best.length()<=t.length()||!best.startsWith(t.toLowerCase(Locale.ROOT)))return;
    completing=true;String full=t+best.substring(t.length());field.setText(full);field.setSelection(t.length(),full.length());completing=false;
  }

  // ---------------------------------------------------------------------------------------------------------------
  // Geometry: one rect for the pill blended between collapsed, expanded and editing.
  final RectF rect=new RectF(),tmp=new RectF();
  RectF pillRect(RectF out){
    float W=getWidth(),H=getHeight();if(W<=0)W=getResources().getDisplayMetrics().widthPixels;if(H<=0)H=insetB+dp(118);
    float base=H-insetB;
    // Expanded: capsule above the toolbar.
    float eb=base-dp(46)-dp(4),et=eb-dp(50),el=dp(14),er=W-dp(14);
    // Collapsed: small label centred over the gesture area.
    float tw=pill.textWidth(13)+dp(30);float cb=base-dp(3),ct=cb-dp(27),cl=W/2-tw/2,cr=W/2+tw/2;
    float x=xp;float l=cl+(el-cl)*x,t=ct+(et-ct)*x,r=cr+(er-cr)*x,b=cb+(eb-cb)*x;
    // Editing: wider, sitting just above the keyboard with room for the cancel circle.
    float kb=base-dp(10),kt=kb-dp(50),kl=dp(12),kr=W-dp(12)-dp(48)-dp(10);
    float e=Math.max(0,Math.min(1.05f,ep));
    out.set(l+(kl-l)*e,t+(kt-t)*e,r+(kr-r)*e,b+(kb-b)*e);return out;
  }

  void relayout(){
    pillRect(rect);float H=getHeight();if(H<=0)H=insetB+dp(118);
    float e=Math.max(0,Math.min(1,ep));
    tools.setAlpha(Math.max(0,Math.min(1,xp))*(1-e));tools.setTranslationY((1-xp)*dp(26)+e*dp(30));tools.setVisibility(tools.getAlpha()<0.02f?INVISIBLE:VISIBLE);
    // Field and find controls ride inside the pill.
    float fieldBottom=H-rect.bottom;
    LayoutParams f=(LayoutParams)field.getLayoutParams();f.leftMargin=(int)rect.left+dp(40);f.rightMargin=(int)(getWidth()-rect.right)+dp(40);f.bottomMargin=(int)fieldBottom;f.height=(int)rect.height();field.setLayoutParams(f);field.setAlpha(e);
    LayoutParams ff=(LayoutParams)findField.getLayoutParams();ff.leftMargin=(int)rect.left+dp(40);ff.rightMargin=(int)(getWidth()-rect.right)+dp(146);ff.bottomMargin=(int)fieldBottom;ff.height=(int)rect.height();findField.setLayoutParams(ff);findField.setAlpha(e);
    LayoutParams cl=(LayoutParams)clear.getLayoutParams();cl.rightMargin=(int)(getWidth()-rect.right)+dp(2);cl.bottomMargin=(int)fieldBottom;cl.height=(int)rect.height();clear.setLayoutParams(cl);
    clear.setAlpha(mode==EDIT?e:0);clear.setVisibility(mode==EDIT&&field.getText().length()>0?VISIBLE:INVISIBLE);
    int rm=(int)(getWidth()-rect.right);
    LayoutParams dn=(LayoutParams)down.getLayoutParams();dn.rightMargin=rm+dp(4);dn.bottomMargin=(int)fieldBottom;dn.height=(int)rect.height();down.setLayoutParams(dn);
    LayoutParams upl=(LayoutParams)up.getLayoutParams();upl.rightMargin=rm+dp(40);upl.bottomMargin=(int)fieldBottom;upl.height=(int)rect.height();up.setLayoutParams(upl);
    LayoutParams co=(LayoutParams)count.getLayoutParams();co.rightMargin=rm+dp(80);co.bottomMargin=(int)fieldBottom;co.height=(int)rect.height();count.setLayoutParams(co);
    float fa=mode==FIND?e:0;up.setAlpha(fa);down.setAlpha(fa);count.setAlpha(fa);int fv=mode==FIND?VISIBLE:INVISIBLE;up.setVisibility(fv);down.setVisibility(fv);count.setVisibility(fv);
    LayoutParams ca=(LayoutParams)cancel.getLayoutParams();ca.rightMargin=dp(12);ca.bottomMargin=(int)(H-rect.bottom)+dp(1);cancel.setLayoutParams(ca);
    cancel.setAlpha(e);float cs=0.5f+0.5f*e;cancel.setScaleX(cs);cancel.setScaleY(cs);cancel.setVisibility(e<0.02f?INVISIBLE:VISIBLE);
    invalidate();pillInvalidate();
  }
  void pillInvalidate(){pill.invalidate();}

  /** iOS 26's scroll edge: the page fades into the bar's material instead of meeting a hard edge. */
  @Override protected void dispatchDraw(Canvas c){
    pillRect(rect);float H=getHeight(),W=getWidth();
    float e=Math.max(0,Math.min(1,ep));float top=rect.top-dp(26)-(1-xp)*dp(4);
    if(mode!=BROWSE&&ime>0)top=rect.top-dp(18);
    int col=a.chromeColor();if((int)top!=backdropTop||col!=backdropColor){backdropTop=(int)top;backdropColor=col;
      int clear=col&0x00FFFFFF;backdrop.setShader(new LinearGradient(0,top,0,Math.min(H,rect.centerY()),new int[]{clear,(col&0x00FFFFFF)|0x99000000,col},new float[]{0,0.55f,1},Shader.TileMode.CLAMP));}
    c.drawRect(0,top,W,H,backdrop);
    super.dispatchDraw(c);
  }

  /** Lets touches above the bar's controls fall through to the page. */
  @Override public boolean dispatchTouchEvent(MotionEvent e){
    if(e.getActionMasked()==MotionEvent.ACTION_DOWN){
      pillRect(rect);float y=e.getY();boolean onTools=tools.getVisibility()==VISIBLE&&tools.getAlpha()>0.5f&&y>=tools.getTop()+tools.getTranslationY();
      boolean onCancel=cancel.getVisibility()==VISIBLE&&y>=cancel.getTop()-dp(6)&&e.getX()>=cancel.getLeft()-dp(6);
      tmp.set(rect);tmp.inset(-dp(4),-dp(8));
      if(!tmp.contains(e.getX(),y)&&!onTools&&!onCancel){
        // Below the collapsed label the strip still belongs to the bar.
        if(!(xp<0.5f&&y>rect.top-dp(6)))return false;
      }
    }
    return super.dispatchTouchEvent(e);
  }

  // ---------------------------------------------------------------------------------------------------------------
  /** The glass capsule itself: domain, page-menu and reload buttons, the loading line, and tab-swipe labels. */
  final class Pill extends View {
    final Paint glass=new Paint(Paint.ANTI_ALIAS_FLAG),rim=new Paint(Paint.ANTI_ALIAS_FLAG),text=new Paint(Paint.ANTI_ALIAS_FLAG),prog=new Paint(Paint.ANTI_ALIAS_FLAG);
    final SafariViews.Icon aa,reload,stop,mag;final Path clip=new Path();final RectF r=new RectF();
    float press=1;final Spring pressS;
    Pill(Context c){
      super(c);text.setTypeface(Glint.inter(c));text.setTextAlign(Paint.Align.CENTER);
      rim.setStyle(Paint.Style.STROKE);rim.setStrokeWidth(Math.max(1,dp(0.7f)));
      aa=SafariViews.icon("aa",SafariViews.P.label);reload=SafariViews.icon("reload",SafariViews.P.label).weight(1.9f);stop=SafariViews.icon("xmark",SafariViews.P.label).weight(1.9f);mag=SafariViews.icon("search",SafariViews.P.label2).weight(2f);
      pressS=new Spring(this,1,v->{press=v;invalidate();},0.0008f);
      setFocusable(true);setClickable(true);setOnClickListener(v->{if(xp<0.5f)expand(true);else a.beginEdit(null);});
    }
    // TalkBack: the pill is one button (edit the address) with the page menu and reload as extra actions.
    static final int ACT_MENU=0x5afa01,ACT_RELOAD=0x5afa02;
    @Override public void onInitializeAccessibilityNodeInfo(android.view.accessibility.AccessibilityNodeInfo info){
      super.onInitializeAccessibilityNodeInfo(info);info.setClassName("android.widget.Button");
      if(!blank&&mode==BROWSE){info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(ACT_MENU,"Page menu"));info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(ACT_RELOAD,loading?"Stop loading":"Reload page"));}
    }
    @Override public boolean performAccessibilityAction(int action,android.os.Bundle args){
      if(action==ACT_MENU){pillRect(r);a.pageMenu(new Rect((int)r.left,(int)r.top,(int)r.left+dp(52),(int)r.bottom));return true;}
      if(action==ACT_RELOAD){a.reloadOrStop();return true;}
      return super.performAccessibilityAction(action,args);
    }
    float textWidth(float sp){text.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,sp,getResources().getDisplayMetrics()));try{text.setFontVariationSettings("'wght' 560");}catch(Exception ignored){}float w=text.measureText(label);if(blank)w=text.measureText("Search");if(search)w+=dp(16);return Math.min(w,getResources().getDisplayMetrics().widthPixels*0.6f);}
    @Override protected void onDraw(Canvas c){
      pillRect(r);float e=Math.max(0,Math.min(1,ep));float s=press;swipeDx=swipeF*(r.width()+dp(24));
      c.save();c.scale(s,s,r.centerX(),r.centerY());
      float rad=r.height()/2;
      // Shadow and glass.
      float glassA=Math.min(1,0.35f+xp*0.65f+e);
      glass.setColor(SafariViews.P.glass);glass.setAlpha((int)(Color.alpha(SafariViews.P.glass)*glassA));
      glass.setShadowLayer(dp(14)*glassA,0,dp(3),SafariViews.P.dark?0x66000000:0x26000000);
      c.drawRoundRect(r,rad,rad,glass);
      rim.setShader(new LinearGradient(0,r.top,0,r.bottom,new int[]{SafariViews.P.dark?0x40FFFFFF:0x0D000000,SafariViews.P.dark?0x0FFFFFFF:0x1F000000},null,Shader.TileMode.CLAMP));rim.setAlpha((int)(255*glassA));
      c.drawRoundRect(r,rad,rad,rim);
      clip.reset();clip.addRoundRect(r,rad,rad,Path.Direction.CW);c.save();c.clipPath(clip);
      // Loading line along the bottom edge.
      if(progressAlpha>0.01f&&mode==BROWSE){prog.setColor(SafariViews.P.blue);prog.setAlpha((int)(255*progressAlpha));float lh=dp(2.5f);c.drawRect(r.left,r.bottom-lh,r.left+r.width()*progress,r.bottom,prog);}
      if(mode==BROWSE||e<0.99f){
        float fade=1-e;
        // Label, following a tab swipe; the neighbouring tab's label comes in from the side.
        float sp=13+(16.5f-13)*xp;text.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,sp,getResources().getDisplayMetrics()));
        try{text.setFontVariationSettings("'wght' "+(int)(560+(blank?-120:0)*xp));}catch(Exception ignored){}
        float side=dp(46)*xp;float maxW=r.width()-2*side-dp(8);float cy=r.centerY()-(text.ascent()+text.descent())/2;
        drawLabel(c,label,blank,search,r.centerX()+swipeDx,cy,maxW,fade);
        if(neighborDir!=0&&Math.abs(swipeDx)>1){float off=neighborDir*(r.width()+dp(24));boolean nb=neighbor.equals("Search or enter website name");drawLabel(c,neighbor,nb,false,r.centerX()+swipeDx+off,cy,maxW,fade);}
        // Side buttons, only when expanded.
        float ba=Math.max(0,(xp-0.5f)*2)*fade*(Math.abs(swipeDx)>dp(4)?Math.max(0,1-Math.abs(swipeDx)/dp(60)):1);
        if(ba>0.01f){int is=dp(21);int al=(int)(255*ba);
          aa.setAlpha(al);aa.setBounds((int)(r.left+dp(14)),(int)(r.centerY()-is/2f),(int)(r.left+dp(14)+is),(int)(r.centerY()+is/2f));if(!blank)aa.draw(c);
          SafariViews.Icon right=loading?stop:reload;right.setAlpha(al);int rs=dp(19);right.setBounds((int)(r.right-dp(16)-rs),(int)(r.centerY()-rs/2f),(int)(r.right-dp(16)),(int)(r.centerY()+rs/2f));if(!blank)right.draw(c);}
      }
      if(e>0.01f){int ms=dp(18);mag.setAlpha((int)(255*e));mag.setBounds((int)(r.left+dp(15)),(int)(r.centerY()-ms/2f),(int)(r.left+dp(15)+ms),(int)(r.centerY()+ms/2f));mag.draw(c);}
      c.restore();c.restore();
    }
    void drawLabel(Canvas c,String s,boolean placeholder,boolean isSearch,float cx,float cy,float maxW,float alpha){
      if(alpha<0.01f)return;
      String shown=s;float w=text.measureText(shown);
      if(w>maxW){shown=android.text.TextUtils.ellipsize(s,new android.text.TextPaint(text),maxW,android.text.TextUtils.TruncateAt.END).toString();w=text.measureText(shown);}
      text.setColor(placeholder?SafariViews.P.label2:SafariViews.P.label);text.setAlpha((int)(Color.alpha(text.getColor())*alpha));
      if(placeholder||isSearch){int ms=(int)(text.getTextSize()*0.95f);float gx=cx-w/2-ms-dp(5);if(placeholder||isSearch){gx+= (ms+dp(5))/2f;}
        mag.setAlpha((int)(255*alpha));mag.setBounds((int)gx,(int)(cy+text.ascent()*0.5f-ms/2f+text.descent()*0.3f),(int)gx+ms,(int)(cy+text.ascent()*0.5f+ms/2f+text.descent()*0.3f));mag.draw(c);
        c.drawText(shown,cx+(ms+dp(5))/2f,cy,text);}
      else c.drawText(shown,cx,cy,text);
    }

    // Touch: tap zones, long press, sideways tab swipe, upward flick to the overview.
    float dx0,dy0;boolean moved,horizontal,vertical,longFired;VelocityTracker vt;int zone;
    final Runnable longPress=()->{if(!moved&&mode==BROWSE){longFired=true;Haptics.pick(this);a.addressMenu(this,rectOnScreen());}};
    Rect rectOnScreen(){pillRect(r);return new Rect((int)r.left,(int)r.top,(int)r.right,(int)r.bottom);}
    @Override public boolean onTouchEvent(MotionEvent ev){
      pillRect(r);int slop=ViewConfiguration.get(a).getScaledTouchSlop();
      switch(ev.getActionMasked()){
        case MotionEvent.ACTION_DOWN:{
          tmp.set(r);tmp.inset(-dp(4),-dp(8));if(!tmp.contains(ev.getX(),ev.getY())&&!(xp<0.5f&&ev.getY()>r.top-dp(6)))return false;
          if(mode!=BROWSE)return true;
          dx0=ev.getX();dy0=ev.getY();moved=horizontal=vertical=longFired=false;if(vt!=null)vt.recycle();vt=VelocityTracker.obtain();vt.addMovement(ev);
          zone=xp<0.5f||blank?0:ev.getX()<r.left+dp(52)?1:ev.getX()>r.right-dp(52)?2:0;
          if(zone==0)pressS.tune(Spring.PRESS).to(0.975f);
          postDelayed(longPress,ViewConfiguration.getLongPressTimeout());return true;}
        case MotionEvent.ACTION_MOVE:{
          if(mode!=BROWSE)return true;if(vt!=null)vt.addMovement(ev);float dx=ev.getX()-dx0,dy=ev.getY()-dy0;
          if(!moved&&(Math.abs(dx)>slop||Math.abs(dy)>slop)){moved=true;removeCallbacks(longPress);pressS.tune(Spring.RELEASE).to(1);
            if(Math.abs(dx)>Math.abs(dy)&&xp>0.5f){horizontal=true;a.tabSwipeBegin();getParent().requestDisallowInterceptTouchEvent(true);}
            else if(dy<0)vertical=true;}
          if(horizontal)a.tabSwipeDrag(dx);
          if(vertical&&dy<-dp(46)){vertical=false;Haptics.tick(this);a.openOverview(true);}
          return true;}
        case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:{
          removeCallbacks(longPress);pressS.tune(Spring.RELEASE).to(1);if(mode!=BROWSE)return true;
          if(horizontal){float vx=0;if(vt!=null){vt.computeCurrentVelocity(1000);vx=vt.getXVelocity();}horizontal=false;a.tabSwipeEnd(ev.getActionMasked()==MotionEvent.ACTION_CANCEL?0:vx,ev.getActionMasked()==MotionEvent.ACTION_CANCEL);return true;}
          if(ev.getActionMasked()==MotionEvent.ACTION_UP&&!moved&&!longFired){
            if(xp<0.5f){expand(true);return true;}
            if(zone==1){a.pageMenu(new Rect((int)r.left,(int)r.top,(int)r.left+dp(52),(int)r.bottom));}
            else if(zone==2){Haptics.tick(this);a.reloadOrStop();}
            else a.beginEdit(null);
          }
          return true;}
      }
      return true;
    }
  }
}
