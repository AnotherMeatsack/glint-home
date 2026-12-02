package dev.glint.launcher;

import android.content.Context;
import android.graphics.*;
import android.graphics.fonts.Font;
import android.graphics.fonts.FontFamily;
import android.text.*;
import android.text.style.*;
import android.util.TypedValue;
import android.view.*;
import android.widget.EditText;
import java.util.*;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * The note editor: one EditText whose paragraphs each carry a style (Title, Heading, Subheading, Body, Monostyled,
 * bulleted, dashed, numbered or checklist) kept in a parallel model, plus bold/italic/underline/strikethrough runs.
 * Return continues a list (and leaves it on an empty item), backspace at the start of an item removes its marker,
 * a tap on a checklist circle ticks it (ticked items can sink to the bottom of their list), and there is a real undo
 * history that includes formatting.
 */
final class NotesEditor extends EditText {
  static final int BODY=0,TITLE=1,HEADING=2,SUBHEADING=3,MONO=4,BULLET=5,DASH=6,NUMBER=7,CHECK=8;
  static final String ZW="\u200B";
  interface Changed{void changed();}
  static final class Para{int style;boolean checked;Para(int s,boolean c){style=s;checked=c;}Para copy(){return new Para(style,checked);}}

  final NotesUi.Pal p;final ArrayList<Para> paras=new ArrayList<>();Changed changed;
  int internal;boolean restoring;final float base;final float density;
  Typeface tBody,tTitle,tHeading,tSub,tBold,tMono;
  boolean sortChecked=true;

  NotesEditor(Context c,NotesUi.Pal pal){
    super(c);p=pal;density=c.getResources().getDisplayMetrics().density;
    tBody=inter(c,430,17);tTitle=inter(c,720,28);tHeading=inter(c,700,22);tSub=inter(c,640,19);tBold=inter(c,700,17);tMono=Typeface.create(Typeface.MONOSPACE,Typeface.NORMAL);
    setTypeface(tBody);setTextSize(TypedValue.COMPLEX_UNIT_SP,17);setTextColor(p.label);setHintTextColor(p.label3);setLinkTextColor(p.accent);
    base=getTextSize();setLineSpacing(0,1.14f);setIncludeFontPadding(false);setBackground(null);setGravity(Gravity.TOP|Gravity.START);
    setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES|InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);
    setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN);setHorizontallyScrolling(false);setVerticalScrollBarEnabled(false);setOverScrollMode(OVER_SCROLL_NEVER);
    setTextCursorDrawable(NotesUi.cursor(c,p.accent));setHighlightColor(NotesUi.alpha(p.accent,0.32f));
    try{android.graphics.drawable.Drawable hd=getTextSelectHandle();if(hd!=null){hd=hd.mutate();hd.setTint(p.accent);setTextSelectHandle(hd);}
      hd=getTextSelectHandleLeft();if(hd!=null){hd=hd.mutate();hd.setTint(p.accent);setTextSelectHandleLeft(hd);}
      hd=getTextSelectHandleRight();if(hd!=null){hd=hd.mutate();hd.setTint(p.accent);setTextSelectHandleRight(hd);}}catch(Throwable ignored){}
    setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE);setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE);
    paras.add(new Para(TITLE,false));
    addTextChangedListener(watcher);
    setFilters(new InputFilter[]{filter});
  }

  /** Inter at an exact weight and optical size (the variable axes baked into a Typeface, so spans stay cheap). */
  static final HashMap<String,Typeface> faces=new HashMap<>();
  static Typeface inter(Context c,int weight,float opsz){
    String key=weight+"/"+opsz;Typeface t=faces.get(key);if(t!=null)return t;
    try{Font f=new Font.Builder(c.getResources(),R.font.inter).setFontVariationSettings("'wght' "+weight+", 'opsz' "+Math.round(Math.max(14,Math.min(32,opsz)))).setWeight(Math.max(1,Math.min(1000,weight))).build();
      t=new Typeface.CustomFallbackBuilder(new FontFamily.Builder(f).build()).setSystemFallback("sans-serif").build();}
    catch(Throwable e){t=Typeface.create(Typeface.DEFAULT,Math.max(1,Math.min(1000,weight)),false);}
    faces.put(key,t);return t;
  }
  int dp(float v){return Math.round(v*density);}
  static boolean isList(int s){return s==BULLET||s==DASH||s==NUMBER||s==CHECK;}

  // ===============================================================================================================
  // Paragraph geometry
  static int paraIndexAt(CharSequence s,int off){int n=0;off=Math.min(off,s.length());for(int i=0;i<off;i++)if(s.charAt(i)=='\n')n++;return n;}
  static int countNL(CharSequence s,int a,int b){int n=0;for(int i=a;i<b&&i<s.length();i++)if(s.charAt(i)=='\n')n++;return n;}
  int paraStart(int idx){CharSequence s=getText();int n=0;if(idx==0)return 0;for(int i=0;i<s.length();i++)if(s.charAt(i)=='\n'&&++n==idx)return i+1;return s.length();}
  int paraEnd(int start){CharSequence s=getText();for(int i=start;i<s.length();i++)if(s.charAt(i)=='\n')return i;return s.length();}
  String paraText(int idx){int s=paraStart(idx),e=paraEnd(s);return getText().subSequence(s,e).toString().replace(ZW,"");}

  // ===============================================================================================================
  // Keeping the paragraph model in step with the text
  int bPara,bRemoved;int enterAt=-1,enterPara;boolean zwGone;long lastEdit;boolean lastNewline;
  final TextWatcher watcher=new TextWatcher(){
    @Override public void beforeTextChanged(CharSequence s,int start,int count,int after){
      bPara=paraIndexAt(s,start);bRemoved=countNL(s,start,start+count);
      if(internal==0&&!restoring){long now=System.currentTimeMillis();if(now-lastEdit>900||lastNewline||bRemoved>0)checkpoint();lastEdit=now;}
    }
    @Override public void onTextChanged(CharSequence s,int start,int before,int count){
      int added=countNL(s,start,start+count);
      if(bPara>=paras.size())bPara=Math.max(0,paras.size()-1);
      for(int i=0;i<bRemoved&&bPara+1<paras.size();i++)paras.remove(bPara+1);
      Para basePara=paras.isEmpty()?new Para(BODY,false):paras.get(bPara);
      int ps=0;{int n=0;for(int i=0;i<start&&i<s.length();i++)if(s.charAt(i)=='\n'){n++;ps=i+1;}if(n==0)ps=0;}
      int after=start+count;   // first character after the inserted text
      boolean onlyHelper=after<s.length()&&s.charAt(after)=='\u200B'&&(after+1==s.length()||s.charAt(after+1)=='\n');
      boolean atStart=start==ps&&added>0&&count==added&&after<s.length()&&s.charAt(after)!='\n'&&!onlyHelper;
      for(int i=1;i<=added;i++){
        if(atStart)paras.add(bPara,new Para(basePara.style,false));    // Return at the start of a line pushes it down, keeping its style
        else{int st=basePara.style;if(st==TITLE||st==HEADING||st==SUBHEADING)st=BODY;paras.add(bPara+i,new Para(st,false));}
      }
      int want=countNL(s,0,s.length())+1;while(paras.size()<want)paras.add(new Para(BODY,false));while(paras.size()>want)paras.remove(paras.size()-1);
      enterAt=-1;if(internal==0&&!restoring&&before==0&&count==1&&s.charAt(start)=='\n'){enterAt=start;enterPara=atStart?bPara+1:bPara;}
      lastNewline=added>0;
    }
    @Override public void afterTextChanged(Editable e){
      if(internal>0||restoring)return;
      if(enterAt>=0){int at=enterAt;enterAt=-1;
        if(enterPara<paras.size()&&isList(paras.get(enterPara).style)&&at<=e.length()){
          int s=paraStart(enterPara);String t=s<=at?e.subSequence(s,Math.min(at,e.length())).toString().replace(ZW,""):"x";
          if(t.isEmpty()){internal++;try{e.delete(at,at+1);}finally{internal--;}paras.get(enterPara).style=BODY;}   // Return on an empty item leaves the list
        }
      }
      if(e.toString().replace(ZW,"").isEmpty()&&paras.size()==1&&paras.get(0).style==BODY&&e.length()==0)paras.get(0).style=TITLE;
      restyle();
      if(changed!=null)changed.changed();
    }
  };

  /** Backspace at the start of a list item first removes the marker, as on iPhone. */
  final InputFilter filter=(source,st,en,dest,ds,de)->{
    if(internal>0||restoring)return null;
    if(en-st==0&&de-ds==1){
      char ch=dest.charAt(ds);
      if(ch=='\n'){int pi=paraIndexAt(dest,ds)+1;if(pi<paras.size()&&isList(paras.get(pi).style)){int target=pi;post(()->setStyleAt(target,BODY,true));return dest.subSequence(ds,de);}}
      if(ch=='\u200B'){int pi=paraIndexAt(dest,ds);if(pi<paras.size()){Para q=paras.get(pi);
        if(isList(q.style)){int target=pi;post(()->setStyleAt(target,BODY,true));return dest.subSequence(ds,de);}
        if(q.style!=BODY&&pi>0){int at=ds;post(()->{Editable e=getText();if(at>0&&at<=e.length()&&e.charAt(at-1)=='\n'){checkpoint();internal++;try{e.delete(at-1,at);}finally{internal--;}restyle();if(changed!=null)changed.changed();}});zwGone=true;return null;}}}
    }
    return null;
  };

  // ===============================================================================================================
  // Styling
  void restyle(){
    Editable e=getText();internal++;
    try{
      // An empty last paragraph that isn't plain body gets a zero-width space, so its marker, indent and type size show.
      int lastStart=paraStart(paras.size()-1);
      if(paras.get(paras.size()-1).style!=BODY&&lastStart==e.length()&&!zwGone){int sel=getSelectionStart(),selE=getSelectionEnd();e.append(ZW);if(sel==lastStart&&selE==lastStart)setSelection(lastStart+1);}
      zwGone=false;
      // Drop zero-width spaces that are no longer needed (body paragraphs, or paragraphs with other text).
      // (Not while the keyboard is composing a word: the helper is invisible and can wait.)
      if(android.view.inputmethod.BaseInputConnection.getComposingSpanStart(e)<0)
        for(int i=e.length()-1;i>=0;i--){if(e.charAt(i)!='\u200B')continue;int pi=paraIndexAt(e,i);int s=paraStart(pi),en=paraEnd(s);
          boolean keepIt=pi==paras.size()-1&&en==e.length()&&en-s==1&&paras.get(pi).style!=BODY;if(!keepIt)e.delete(i,i+1);}
      ParaSpan[] old=e.getSpans(0,e.length(),ParaSpan.class);HashMap<Integer,ParaSpan> byStart=new HashMap<>();for(ParaSpan sp:old)byStart.put(e.getSpanStart(sp),sp);
      HashSet<ParaSpan> keep=new HashSet<>();int s=0,num=0,len=e.length();
      for(int i=0;i<paras.size();i++){
        int en=s;while(en<len&&e.charAt(en)!='\n')en++;int end=Math.min(len,en+1);Para q=paras.get(i);
        num=q.style==NUMBER?num+1:0;
        ParaSpan sp=byStart.get(s);
        if(sp!=null&&e.getSpanEnd(sp)==end&&sp.style==q.style&&sp.checked==q.checked&&sp.number==num&&!keep.contains(sp)){keep.add(sp);}
        else if(q.style!=BODY){ParaSpan ns=new ParaSpan(q.style,q.checked,num);e.setSpan(ns,s,end,(s==end?Spanned.SPAN_INCLUSIVE_INCLUSIVE:Spanned.SPAN_EXCLUSIVE_INCLUSIVE)|(10<<Spanned.SPAN_PRIORITY_SHIFT));keep.add(ns);}
        s=en+1;if(s>len&&i<paras.size()-1)s=len;
      }
      for(ParaSpan sp:old)if(!keep.contains(sp))e.removeSpan(sp);
    }finally{internal--;}
  }
  /** One paragraph's look: size, weight, colour and its leading marker. */
  final class ParaSpan extends MetricAffectingSpan implements LeadingMarginSpan {
    final int style,number;final boolean checked;float pop=1f;
    ParaSpan(int style,boolean checked,int number){this.style=style;this.checked=checked;this.number=number;}
    @Override public void updateMeasureState(TextPaint tp){apply(tp,false);}
    @Override public void updateDrawState(TextPaint tp){apply(tp,true);}
    void apply(TextPaint tp,boolean draw){
      switch(style){
        case TITLE:tp.setTextSize(base*28f/17f);tp.setTypeface(tTitle);tp.setLetterSpacing(-0.02f);break;
        case HEADING:tp.setTextSize(base*22f/17f);tp.setTypeface(tHeading);tp.setLetterSpacing(-0.012f);break;
        case SUBHEADING:tp.setTextSize(base*19f/17f);tp.setTypeface(tSub);break;
        case MONO:tp.setTextSize(base*15.5f/17f);tp.setTypeface(tMono);break;
        case CHECK:if(draw&&checked)tp.setColor(p.label2);break;
        default:break;
      }
    }
    @Override public int getLeadingMargin(boolean first){return style==CHECK?dp(34):isList(style)?dp(28):0;}
    @Override public void drawLeadingMargin(Canvas c,Paint paint,int x,int dir,int top,int baseline,int bottom,CharSequence text,int start,int end,boolean first,Layout layout){
      if(!first||!isList(style))return;Spanned sp=(Spanned)text;if(sp.getSpanStart(this)!=start)return;
      float size=paint.getTextSize();float cy=baseline-size*0.34f;Paint q=marker;q.reset();q.setAntiAlias(true);
      switch(style){
        case BULLET:q.setColor(p.label);c.drawCircle(x+dp(11),cy,dp(2.9f),q);break;
        case DASH:q.setColor(p.label);q.setStrokeWidth(dp(1.6f));q.setStrokeCap(Paint.Cap.ROUND);c.drawLine(x+dp(7),cy,x+dp(15),cy,q);break;
        case NUMBER:{q.set(paint);q.setColor(p.label);q.setTextAlign(Paint.Align.RIGHT);q.setFontFeatureSettings("'tnum'");c.drawText(number+".",x+dp(22),baseline,q);break;}
        case CHECK:{float r=dp(11.5f)*pop,cx=x+dp(13);
          if(checked){q.setColor(p.accent);q.setStyle(Paint.Style.FILL);c.drawCircle(cx,cy,r,q);q.setColor(0xFFFFFFFF);q.setStyle(Paint.Style.STROKE);q.setStrokeWidth(dp(2.1f));q.setStrokeCap(Paint.Cap.ROUND);q.setStrokeJoin(Paint.Join.ROUND);
            Path path=new Path();float u=r/10f;path.moveTo(cx-4.6f*u,cy+0.3f*u);path.lineTo(cx-1.4f*u,cy+3.5f*u);path.lineTo(cx+4.8f*u,cy-3.4f*u);c.drawPath(path,q);}
          else{q.setColor(p.dark?0x66EBEBF5:0x593C3C43);q.setStyle(Paint.Style.STROKE);q.setStrokeWidth(dp(1.6f));c.drawCircle(cx,cy,r-dp(0.8f),q);}
          break;}
      }
    }
  }
  final Paint marker=new Paint(Paint.ANTI_ALIAS_FLAG);
  /** Character styles we own (so IME composing underlines are never saved). */
  static final class Bold extends MetricAffectingSpan{final Typeface t,mono;Bold(Typeface t,Typeface mono){this.t=t;this.mono=mono;}@Override public void updateMeasureState(TextPaint p){Typeface c=p.getTypeface();if(c!=null&&c==mono)p.setFakeBoldText(true);else if(c==null||!c.isBold())p.setTypeface(t);}@Override public void updateDrawState(TextPaint p){updateMeasureState(p);}}
  static final class Italic extends MetricAffectingSpan{@Override public void updateMeasureState(TextPaint p){p.setTextSkewX(-0.2f);}@Override public void updateDrawState(TextPaint p){p.setTextSkewX(-0.2f);}}
  static final class Under extends UnderlineSpan{}
  static final class Strike extends StrikethroughSpan{}

  // ===============================================================================================================
  // Commands from the format bar
  int[] selectedParas(){int a=paraIndexAt(getText(),Math.max(0,getSelectionStart())),b=paraIndexAt(getText(),Math.max(0,getSelectionEnd()));return new int[]{Math.min(a,b),Math.max(a,b)};}
  int currentStyle(){int[] r=selectedParas();return r[0]<paras.size()?paras.get(r[0]).style:BODY;}
  /** Applies a paragraph style to the selected paragraphs; a list style that is already on toggles off. */
  void applyStyle(int style){
    int[] r=selectedParas();boolean all=true;for(int i=r[0];i<=r[1]&&i<paras.size();i++)if(paras.get(i).style!=style)all=false;
    checkpoint();int target=all&&isList(style)?BODY:style;for(int i=r[0];i<=r[1]&&i<paras.size();i++){Para q=paras.get(i);if(q.style!=target){q.style=target;if(target!=CHECK)q.checked=false;}}
    restyle();if(changed!=null)changed.changed();
  }
  void setStyleAt(int idx,int style,boolean undoable){if(idx<0||idx>=paras.size())return;if(undoable)checkpoint();paras.get(idx).style=style;paras.get(idx).checked=false;restyle();if(changed!=null)changed.changed();}
  /** Toggles a character style over the selection (or the word at the caret). */
  void toggleChar(int kind){
    Editable e=getText();int a=getSelectionStart(),b=getSelectionEnd();if(a<0)return;if(a>b){int t=a;a=b;b=t;}
    if(a==b){int s=a,en=a;while(s>0&&Character.isLetterOrDigit(e.charAt(s-1)))s--;while(en<e.length()&&Character.isLetterOrDigit(e.charAt(en)))en++;if(s==en)return;a=s;b=en;}
    checkpoint();Class<?> cls=kind==0?Bold.class:kind==1?Italic.class:kind==2?Under.class:Strike.class;
    boolean covered=coveredBy(e,a,b,cls);internal++;
    try{
      for(Object o:e.getSpans(a,b,cls)){int s=e.getSpanStart(o),en=e.getSpanEnd(o);e.removeSpan(o);if(s<a)e.setSpan(make(kind),s,a,Spanned.SPAN_EXCLUSIVE_INCLUSIVE);if(en>b)e.setSpan(make(kind),b,en,Spanned.SPAN_EXCLUSIVE_INCLUSIVE);}
      if(!covered)e.setSpan(make(kind),a,b,Spanned.SPAN_EXCLUSIVE_INCLUSIVE);
    }finally{internal--;}
    if(changed!=null)changed.changed();
  }
  boolean charActive(int kind){Editable e=getText();int a=Math.max(0,getSelectionStart()),b=Math.max(0,getSelectionEnd());if(a>b){int t=a;a=b;b=t;}if(a==b){if(a==0)return false;a=a-1;}return coveredBy(e,a,b,kind==0?Bold.class:kind==1?Italic.class:kind==2?Under.class:Strike.class);}
  static boolean coveredBy(Spanned e,int a,int b,Class<?> cls){for(int i=a;i<b;i++){char ch=e.charAt(i);if(ch=='\n'||ch=='\u200B')continue;if(e.getSpans(i,i+1,cls).length==0)return false;}return true;}
  Object make(int kind){return kind==0?new Bold(tBold,tMono):kind==1?new Italic():kind==2?new Under():new Strike();}

  // ===============================================================================================================
  // Checklists: tap the circle to tick
  int downPara=-1;float downX,downY;
  @Override public boolean onTouchEvent(MotionEvent ev){
    switch(ev.getActionMasked()){
      case MotionEvent.ACTION_DOWN:{downPara=checkAt(ev.getX(),ev.getY());downX=ev.getX();downY=ev.getY();if(downPara>=0)return true;break;}
      case MotionEvent.ACTION_MOVE:if(downPara>=0){if(Math.hypot(ev.getX()-downX,ev.getY()-downY)>ViewConfiguration.get(getContext()).getScaledTouchSlop())downPara=-1;return true;}break;
      case MotionEvent.ACTION_UP:if(downPara>=0){int i=downPara;downPara=-1;toggleCheck(i);return true;}break;
      case MotionEvent.ACTION_CANCEL:if(downPara>=0){downPara=-1;return true;}break;
    }
    return super.onTouchEvent(ev);
  }
  int checkAt(float x,float y){
    Layout l=getLayout();if(l==null)return -1;float lx=x-getTotalPaddingLeft();if(lx>dp(34)||lx<-dp(12))return -1;
    int line=l.getLineForVertical((int)(y-getTotalPaddingTop()+getScrollY()));int off=l.getLineStart(line);Editable e=getText();if(off>0&&e.charAt(off-1)!='\n')return -1;
    int pi=paraIndexAt(e,off);return pi<paras.size()&&paras.get(pi).style==CHECK?pi:-1;
  }
  final android.os.Handler sortH=new android.os.Handler(android.os.Looper.getMainLooper());
  void toggleCheck(int i){
    if(i<0||i>=paras.size())return;checkpoint();Para q=paras.get(i);q.checked=!q.checked;restyle();Haptics.tick(this);
    ParaSpan sp=spanFor(i);if(sp!=null&&StudioMotion.enabled(getContext())){ParaSpan s2=sp;new Spring(this,0.6f,v->{s2.pop=v;invalidate();},0.002f).tune(new float[]{0.3f,0.5f}).to(1f);}
    if(changed!=null)changed.changed();
    if(q.checked&&sortChecked){sortH.removeCallbacksAndMessages(null);sortH.postDelayed(()->sinkChecked(i),900);}
  }
  ParaSpan spanFor(int i){int s=paraStart(i);for(ParaSpan sp:getText().getSpans(s,s,ParaSpan.class))if(getText().getSpanStart(sp)==s)return sp;return null;}
  /** Ticked items move below the unticked ones in their checklist. */
  void sinkChecked(int anyIndex){
    if(anyIndex>=paras.size()||paras.get(anyIndex).style!=CHECK)return;
    Editable e=getText();
    // Never rewrite text under a word the keyboard is still composing; try again shortly.
    if(android.view.inputmethod.BaseInputConnection.getComposingSpanStart(e)>=0){sortH.postDelayed(()->sinkChecked(anyIndex),800);return;}
    int a=anyIndex,b=anyIndex;
    while(a>0&&paras.get(a-1).style==CHECK)a--;while(b<paras.size()-1&&paras.get(b+1).style==CHECK)b++;
    while(b>a&&paraText(b).trim().isEmpty())b--;   // an empty item being typed into stays where it is
    ArrayList<Integer> order=new ArrayList<>();for(int i=a;i<=b;i++)if(!paras.get(i).checked)order.add(i);for(int i=a;i<=b;i++)if(paras.get(i).checked)order.add(i);
    boolean same=true;for(int k=0;k<order.size();k++)if(order.get(k)!=a+k)same=false;if(same)return;
    int s=paraStart(a),en=paraEnd(paraStart(b));SpannableStringBuilder out=new SpannableStringBuilder();ArrayList<Para> np=new ArrayList<>();
    for(int k=0;k<order.size();k++){int idx=order.get(k);int ps=paraStart(idx),pe=paraEnd(ps);if(k>0)out.append('\n');out.append(e.subSequence(ps,pe));np.add(paras.get(idx).copy());}
    for(ParaSpan sp:out.getSpans(0,out.length(),ParaSpan.class))out.removeSpan(sp);
    int sel=getSelectionEnd(),selPara=sel<0?-1:paraIndexAt(e,sel),selOff=sel<0?0:sel-paraStart(selPara);
    internal++;try{e.replace(s,en,out);}finally{internal--;}
    for(int k=0;k<np.size();k++)paras.set(a+k,np.get(k));
    restyle();
    if(selPara>=a&&selPara<=b){int ni=a+order.indexOf(selPara);int ps=paraStart(ni),pe=paraEnd(ps);setSelection(Math.max(ps,Math.min(pe,ps+selOff)));}
    if(StudioMotion.enabled(getContext())){setAlpha(0.6f);Spring.to(this,Spring.ALPHA,1f,new float[]{0.35f,1f});}
    if(changed!=null)changed.changed();
  }

  // ===============================================================================================================
  // Undo
  static final class Snap{CharSequence text;ArrayList<Para> paras;int a,b;}
  final ArrayDeque<Snap> undo=new ArrayDeque<>(),redo=new ArrayDeque<>();
  Runnable undoChanged;
  Snap snap(){Snap s=new Snap();SpannableStringBuilder t=new SpannableStringBuilder(getText());for(Object o:t.getSpans(0,t.length(),Object.class))if(!(o instanceof Bold||o instanceof Italic||o instanceof Under||o instanceof Strike))t.removeSpan(o);
    s.text=t;s.paras=new ArrayList<>();for(Para q:paras)s.paras.add(q.copy());s.a=getSelectionStart();s.b=getSelectionEnd();return s;}
  void checkpoint(){if(restoring)return;Snap s=snap();Snap top=undo.peekLast();if(top!=null&&top.text.toString().equals(s.text.toString())&&sameParas(top.paras,s.paras))return;undo.addLast(s);while(undo.size()>120)undo.removeFirst();redo.clear();if(undoChanged!=null)undoChanged.run();}
  static boolean sameParas(ArrayList<Para> x,ArrayList<Para> y){if(x.size()!=y.size())return false;for(int i=0;i<x.size();i++)if(x.get(i).style!=y.get(i).style||x.get(i).checked!=y.get(i).checked)return false;return true;}
  boolean canUndo(){return !undo.isEmpty();}
  boolean canRedo(){return !redo.isEmpty();}
  void undo(){if(undo.isEmpty())return;Snap cur=snap();Snap s=undo.removeLast();redo.addLast(cur);restore(s);Haptics.tick(this);}
  void redo(){if(redo.isEmpty())return;Snap cur=snap();Snap s=redo.removeLast();undo.addLast(cur);restore(s);Haptics.tick(this);}
  void restore(Snap s){
    restoring=true;Editable e=getText();
    try{for(Object o:e.getSpans(0,e.length(),Object.class))if(o instanceof Bold||o instanceof Italic||o instanceof Under||o instanceof Strike)e.removeSpan(o);
      e.replace(0,e.length(),s.text);paras.clear();for(Para q:s.paras)paras.add(q.copy());
      int want=countNL(e,0,e.length())+1;while(paras.size()<want)paras.add(new Para(BODY,false));while(paras.size()>want)paras.remove(paras.size()-1);}
    finally{restoring=false;}
    restyle();int len=e.length();setSelection(Math.max(0,Math.min(len,s.a)),Math.max(0,Math.min(len,s.b)));
    lastEdit=0;if(changed!=null)changed.changed();if(undoChanged!=null)undoChanged.run();
  }

  // ===============================================================================================================
  // Loading and saving: plain text plus {"p": one letter per paragraph (upper case = ticked), "r": [[start,end,kind]]}
  void load(String text,String meta){
    restoring=true;Editable e=getText();
    try{e.clear();e.append(text);paras.clear();int n=countNL(text,0,text.length())+1;String codes="";JSONArray runs=null;
      try{if(meta!=null&&!meta.isEmpty()){JSONObject o=new JSONObject(meta);codes=o.optString("p","");runs=o.optJSONArray("r");}}catch(Exception ignored){}
      for(int i=0;i<n;i++){if(i<codes.length()){char ch=codes.charAt(i);boolean up=Character.isUpperCase(ch);int st=Character.toLowerCase(ch)-'a';if(st<0||st>CHECK)st=BODY;paras.add(new Para(st,up));}else paras.add(new Para(i==0&&codes.isEmpty()?TITLE:BODY,false));}
      if(runs!=null)for(int i=0;i<runs.length();i++){JSONArray r=runs.optJSONArray(i);if(r==null||r.length()<3)continue;int a=r.optInt(0),b=r.optInt(1),k=r.optInt(2);if(a<0||b>e.length()||a>=b||k<0||k>3)continue;e.setSpan(make(k),a,b,Spanned.SPAN_EXCLUSIVE_INCLUSIVE);}
    }finally{restoring=false;}
    undo.clear();redo.clear();restyle();
  }
  /** Returns {text, meta} with zero-width helpers removed and run offsets adjusted to match. */
  String[] serialize(){
    Editable e=getText();int len=e.length();int[] map=new int[len+1];StringBuilder t=new StringBuilder(len);int j=0;
    for(int i=0;i<len;i++){map[i]=j;char ch=e.charAt(i);if(ch!='\u200B'){t.append(ch);j++;}}map[len]=j;
    StringBuilder codes=new StringBuilder();for(Para q:paras){char ch=(char)('a'+q.style);codes.append(q.checked?Character.toUpperCase(ch):ch);}
    JSONArray runs=new JSONArray();
    for(int k=0;k<4;k++){Class<?> cls=k==0?Bold.class:k==1?Italic.class:k==2?Under.class:Strike.class;for(Object o:e.getSpans(0,len,cls)){int a=map[e.getSpanStart(o)],b=map[e.getSpanEnd(o)];if(b>a){JSONArray r=new JSONArray();r.put(a);r.put(b);r.put(k);runs.put(r);}}}
    try{JSONObject o=new JSONObject();o.put("p",codes.toString());if(runs.length()>0)o.put("r",runs);return new String[]{t.toString(),o.toString()};}catch(Exception ex){return new String[]{t.toString(),""};}
  }
  /** Plain text with list markers, for sharing. */
  String plainText(){
    StringBuilder b=new StringBuilder();int num=0;
    for(int i=0;i<paras.size();i++){Para q=paras.get(i);String line=paraText(i);num=q.style==NUMBER?num+1:0;
      switch(q.style){case BULLET:b.append("• ");break;case DASH:b.append("– ");break;case NUMBER:b.append(num).append(". ");break;case CHECK:b.append(q.checked?"✓ ":"◦ ");break;default:break;}
      b.append(line);if(i<paras.size()-1)b.append('\n');}
    return b.toString().trim();
  }
  Runnable selectionChanged;
  @Override protected void onSelectionChanged(int a,int b){super.onSelectionChanged(a,b);if(selectionChanged!=null)selectionChanged.run();}
  /** Caret to the end of the text (a tap on the empty space below a note). */
  void caretToEnd(){requestFocus();setSelection(getText().length());}
}
