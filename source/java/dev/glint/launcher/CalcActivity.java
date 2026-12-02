package dev.glint.launcher;

import android.app.Activity;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;

/**
 * Calculator, after iPhone's (iOS 18/26): round keys in a 4 × 5 grid, the expression line above the number, a backspace
 * key while typing, operator keys that stay lit until the next number, history in a card sheet, and the scientific
 * keys in landscape or from the mode key. Swipe the display to delete a digit; hold it to copy or paste.
 *
 * Launch with {@code new Intent(ctx, CalcActivity.class)}. No extras.
 */
public class CalcActivity extends Activity implements CalcHistory.Host {
  final CalcEngine eng=new CalcEngine();
  FrameLayout root,overlay;Stage stage;CalcDisplay display;HistoryButton historyBtn;
  final ArrayList<CalcKey> basic=new ArrayList<>(),sci=new ArrayList<>();final HashMap<String,CalcKey> byId=new HashMap<>();
  boolean dark,second,sciPortrait;int insetTop,insetBottom,insetLeft,insetRight;float d;String clearShown;
  CalcHistory.Sheet sheet;View popup,popupCard;Object backCallback;float stageRadius;int dpi;

  // Palette (set by palette()).
  int BG,INK,EXPR,DIG,DIG_HI,FN,FN_HI,OPC,OP_HI,OP_SEL,OP_SEL_INK,SCI,SCI_HI,SCI_ON,MENU,SEP;

  @Override protected void onCreate(Bundle state){
    super.onCreate(state);StudioMotion.activity(this);d=getResources().getDisplayMetrics().density;dpi=getResources().getConfiguration().densityDpi;
    Window w=getWindow();w.setDecorFitsSystemWindows(false);w.setStatusBarColor(Color.TRANSPARENT);w.setNavigationBarColor(Color.TRANSPARENT);
    try{w.setNavigationBarContrastEnforced(false);w.setStatusBarContrastEnforced(false);}catch(Throwable ignored){}
    WindowManager.LayoutParams lp=w.getAttributes();lp.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;w.setAttributes(lp);
    SharedPreferences p=getSharedPreferences(CalcHistory.PREFS,0);
    sciPortrait=p.getBoolean("scientific",false);eng.deg=p.getBoolean("degrees",true);eng.restore(p.getString("value",""));
    eng.listener=(e,r,plain)->CalcHistory.add(this,e,r,plain);
    root=new FrameLayout(this);root.setBackgroundColor(Color.BLACK);setContentView(root);
    root.setOnApplyWindowInsetsListener((v,in)->{
      Insets s=in.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
      insetTop=s.top;insetBottom=s.bottom;insetLeft=s.left;insetRight=s.right;
      if(stage!=null)stage.requestLayout();if(sheet!=null)sheet.insets();
      return WindowInsets.CONSUMED;
    });
    build();
    if(Build.VERSION.SDK_INT>=33){
      android.window.OnBackInvokedCallback cb=this::back;backCallback=cb;
      getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,cb);
    }
  }

  @Override protected void onPause(){
    getSharedPreferences(CalcHistory.PREFS,0).edit().putString("value",eng.snapshot()).putBoolean("scientific",sciPortrait).putBoolean("degrees",eng.deg).apply();
    super.onPause();
  }
  @Override protected void onDestroy(){
    if(Build.VERSION.SDK_INT>=33&&backCallback!=null)try{getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback((android.window.OnBackInvokedCallback)backCallback);}catch(Exception ignored){}
    super.onDestroy();
  }

  @Override public void onConfigurationChanged(Configuration c){
    super.onConfigurationChanged(c);d=getResources().getDisplayMetrics().density;
    boolean nowDark=(c.uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
    if(nowDark!=dark||c.densityDpi!=dpi){dpi=c.densityDpi;build();return;}
    dismissPopup();
    // Rotation keeps every view and the engine; only the grid moves.
    stage.requestLayout();if(sheet!=null)sheet.insets();
    root.requestApplyInsets();
  }

  @SuppressWarnings("deprecation") @Override public void onBackPressed(){back();}
  void back(){
    if(popup!=null){dismissPopup();return;}
    if(sheet!=null){sheet.close();return;}
    finish();
  }

  int dp(float v){return Math.round(v*d);}

  // ---------------------------------------------------------------------------------------------------------------
  // Look

  void palette(){
    if(dark){
      BG=0xFF000000;INK=0xFFFFFFFF;EXPR=0xFF8E8E93;
      DIG=0xFF333333;DIG_HI=0xFF737373;FN=0xFF5C5C5F;FN_HI=0xFF8E8E93;
      OPC=0xFFFF9F0A;OP_HI=0xFFFCC78E;OP_SEL=0xFFFFFFFF;OP_SEL_INK=0xFFFF9F0A;
      SCI=0xFF1F1F21;SCI_HI=0xFF4A4A4D;SCI_ON=0xFF5C5C5F;MENU=0xFF2C2C2E;SEP=0xFF48484A;
    }else{
      BG=0xFFFFFFFF;INK=0xFF000000;EXPR=0xFF8A8A8E;
      DIG=0xFFE9E9EB;DIG_HI=0xFFC7C7CC;FN=0xFFCFCFD4;FN_HI=0xFFA8A8AD;
      OPC=0xFFFF9500;OP_HI=0xFFFFC27A;OP_SEL=0xFFFFE1BC;OP_SEL_INK=0xFFFF8A00;
      SCI=0xFFF2F2F5;SCI_HI=0xFFD1D1D6;SCI_ON=0xFFCFCFD4;MENU=0xFFFFFFFF;SEP=0xFFD8D8DC;
    }
  }

  void build(){
    dark=(getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
    palette();
    root.removeAllViews();byId.clear();basic.clear();sci.clear();popup=null;popupCard=null;sheet=null;clearShown=null;
    getWindow().setBackgroundDrawable(new ColorDrawable(BG));
    try{getWindow().getInsetsController().setSystemBarsAppearance(dark?0:WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
      WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);}catch(Exception ignored){}
    stage=new Stage(this);stage.setBackgroundColor(BG);
    display=new CalcDisplay(this);display.colors(INK,EXPR);stage.addView(display);
    display.listener=new CalcDisplay.Listener(){
      @Override public void swiped(){if(eng.backspace()){Haptics.tick(display);refresh(true);}}
      @Override public void held(RectF r){showCopyMenu(r);}
    };
    historyBtn=new HistoryButton(this);stage.addView(historyBtn);

    String[][] b={
      {"clear","AC",null,"All clear"},{"neg",null,"+-","Plus minus"},{"pct",null,"%","Percent"},{"/",null,"/","Divide"},
      {"7","7",null,"7"},{"8","8",null,"8"},{"9","9",null,"9"},{"*",null,"*","Multiply"},
      {"4","4",null,"4"},{"5","5",null,"5"},{"6","6",null,"6"},{"-",null,"-","Minus"},
      {"1","1",null,"1"},{"2","2",null,"2"},{"3","3",null,"3"},{"+",null,"+","Plus"},
      {"mode",null,"calc","Calculator mode"},{"0","0",null,"0"},{".",String.valueOf(CalcEngine.point()),null,"Decimal point"},{"=",null,"=","Equals"}};
    for(String[] k:b){
      String id=k[0];int role=id.matches("[0-9.]|mode")?CalcKey.DIGIT:id.matches("clear|neg|pct")?CalcKey.FUNC:CalcKey.OP;
      basic.add(key(id,role,k[1],k[2],k[3]));
    }
    String[][] s={
      {"(","(","Open parenthesis"},{")",")","Close parenthesis"},{"mc","mc","Memory clear"},{"m+","m+","Memory add"},{"m-","m−","Memory subtract"},{"mr","mr","Memory recall"},
      {"2nd","2^{nd}","Second functions"},{"x2","x^{2}","Square"},{"x3","x^{3}","Cube"},{"pow","x^{y}","x to the power y"},{"ex","e^{x}","e to the power x"},{"10x","10^{x}","10 to the power x"},
      {"inv","1/x","Reciprocal"},{"sqrt","^{2}√x","Square root"},{"cbrt","^{3}√x","Cube root"},{"root","^{y}√x","y-th root of x"},{"ln","ln","Natural logarithm"},{"log10","log_{10}","Log base 10"},
      {"fact","x!","Factorial"},{"sin","sin","Sine"},{"cos","cos","Cosine"},{"tan","tan","Tangent"},{"e","e","Euler's number"},{"EE","EE","Times ten to the power"},
      {"rad","Rad","Use radians"},{"sinh","sinh","Hyperbolic sine"},{"cosh","cosh","Hyperbolic cosine"},{"tanh","tanh","Hyperbolic tangent"},{"pi","π","Pi"},{"rand","Rand","Random number"}};
    for(String[] k:s)sci.add(key(k[0],CalcKey.SCI,k[1],null,k[2]));
    for(CalcKey k:basic){
      if(k.role==CalcKey.DIGIT)k.colors(DIG,DIG_HI,DIG,INK,INK);
      else if(k.role==CalcKey.FUNC)k.colors(FN,FN_HI,FN,dark?0xFFFFFFFF:0xFF000000,INK);
      else k.colors(OPC,OP_HI,OP_SEL,0xFFFFFFFF,OP_SEL_INK);
    }
    for(CalcKey k:sci)k.colors(SCI,SCI_HI,SCI_ON,INK,INK);

    root.addView(stage,new FrameLayout.LayoutParams(-1,-1));
    overlay=new FrameLayout(this);root.addView(overlay,new FrameLayout.LayoutParams(-1,-1));
    stack(0);relabel();refresh(false);root.requestApplyInsets();
  }

  CalcKey key(String id,int role,String label,String glyph,String desc){
    CalcKey k=new CalcKey(this,id,role,label,glyph,desc,()->press(id));byId.put(id,k);stage.addView(k);return k;
  }

  boolean scientific(){return stage!=null&&stage.getWidth()>stage.getHeight()||sciPortrait;}

  // ---------------------------------------------------------------------------------------------------------------
  // Keys

  void press(String id){
    if(popup!=null)dismissPopup();
    switch(id){
      case "0":case "1":case "2":case "3":case "4":case "5":case "6":case "7":case "8":case "9":eng.digit(id.charAt(0)-'0');break;
      case ".":eng.dot();break;
      case "+":case "-":case "*":case "/":eng.op(id.charAt(0));break;
      case "=":eng.equals();break;
      case "clear":if(!CalcEngine.CLASSIC_C&&eng.canBackspace())eng.backspace();else eng.clearKey();break;
      case "neg":eng.negate();break;
      case "pct":eng.percent();break;
      case "mode":showModeMenu();return;
      case "(":eng.open();break;
      case ")":eng.close();break;
      case "mc":case "m+":case "m-":case "mr":eng.memoryKey(id);break;
      case "2nd":second=!second;relabel();break;
      case "x2":case "x3":case "inv":case "sqrt":case "cbrt":case "fact":eng.unary(id);break;
      case "pow":eng.op('^');break;
      case "root":eng.op('r');break;
      case "EE":eng.op('E');break;
      case "ex":if(second)eng.op('y');else eng.unary("ex");break;
      case "10x":eng.unary(second?"2x":"10x");break;
      case "ln":if(second)eng.op('l');else eng.unary("ln");break;
      case "log10":eng.unary(second?"log2":"log10");break;
      case "sin":case "cos":case "tan":case "sinh":case "cosh":case "tanh":eng.unary(second?"a"+id:id);break;
      case "e":eng.constant("e");break;
      case "pi":eng.constant("pi");break;
      case "rand":eng.constant("rand");break;
      case "rad":eng.deg=!eng.deg;relabel();break;
    }
    refresh(true);
  }

  /** Labels that change with 2nd and Rad/Deg. */
  void relabel(){
    set("ex",second?"y^{x}":"e^{x}",second?"y to the power x":"e to the power x");
    set("10x",second?"2^{x}":"10^{x}",second?"2 to the power x":"10 to the power x");
    set("ln",second?"log_{y}":"ln",second?"Log base y":"Natural logarithm");
    set("log10",second?"log_{2}":"log_{10}",second?"Log base 2":"Log base 10");
    String[] trig={"sin","cos","tan","sinh","cosh","tanh"};String[] names={"sine","cosine","tangent","hyperbolic sine","hyperbolic cosine","hyperbolic tangent"};
    for(int i=0;i<trig.length;i++)set(trig[i],second?trig[i]+"^{−1}":trig[i],second?"Inverse "+names[i]:Character.toUpperCase(names[i].charAt(0))+names[i].substring(1));
    CalcKey k=byId.get("2nd");if(k!=null)k.toggle(second);
    set("rad",eng.deg?"Rad":"Deg",eng.deg?"Use radians":"Use degrees");
  }
  void set(String id,String label,String desc){CalcKey k=byId.get(id);if(k!=null)k.setLabel(label,desc);}

  void refresh(boolean animate){
    if(display==null)return;
    display.set(eng.display(),eng.expression(),!eng.deg&&scientific());
    String c=eng.clearLabel();
    if(!c.equals(clearShown)){
      clearShown=c;CalcKey k=byId.get("clear");
      if(c.equals("⌫"))k.setGlyph("back","Delete");else{k.glyph=null;k.setLabel(c,c.equals("AC")?"All clear":"Clear");}
    }
    char h=eng.highlighted();
    sel("+",h=='+',animate);sel("-",h=='-',animate);sel("*",h=='*',animate);sel("/",h=='/',animate);
    sel("pow",h=='^',animate);sel("ex",h=='y',animate);sel("root",h=='r',animate);sel("ln",h=='l',animate);sel("EE",h=='E',animate);
    CalcKey mr=byId.get("mr");if(mr!=null)mr.toggle(eng.memory!=null);
  }
  void sel(String id,boolean on,boolean animate){CalcKey k=byId.get(id);if(k!=null)k.select(on,animate);}

  // A hardware keyboard works too.
  @Override public boolean onKeyDown(int code,KeyEvent e){
    String id=null;
    switch(code){
      case KeyEvent.KEYCODE_DEL:if(eng.backspace()){flash("clear");refresh(true);}return true;
      case KeyEvent.KEYCODE_ENTER:case KeyEvent.KEYCODE_NUMPAD_ENTER:id="=";break;
      case KeyEvent.KEYCODE_ESCAPE:eng.clearAll();flash("clear");refresh(true);return true;
      default:{
        int u=e.getUnicodeChar(e.getMetaState());
        if(u>='0'&&u<='9')id=String.valueOf((char)u);
        else switch(u){case '.':case ',':id=".";break;case '+':id="+";break;case '-':id="-";break;case '*':case 'x':case 'X':id="*";break;case '/':id="/";break;case '=':id="=";break;case '%':id="pct";break;case '(':id="(";break;case ')':id=")";break;}
      }
    }
    if(id==null)return super.onKeyDown(code,e);
    flash(id);press(id);return true;
  }
  void flash(String id){CalcKey k=byId.get(id);if(k!=null&&k.isShown()){k.hiSpring.snapQuiet(1);k.fade();}}

  // ---------------------------------------------------------------------------------------------------------------
  // Popups: the copy/paste bubble and the mode menu

  void showPopup(View card,float x,float y,float pivotX,float pivotY){
    dismissPopup();
    FrameLayout layer=new FrameLayout(this);layer.setClickable(true);layer.setOnClickListener(v->dismissPopup());
    layer.addView(card,new FrameLayout.LayoutParams(-2,-2));overlay.addView(layer,new FrameLayout.LayoutParams(-1,-1));
    card.setX(x);card.setY(y);card.setPivotX(pivotX);card.setPivotY(pivotY);
    popup=layer;popupCard=card;
    if(StudioMotion.enabled(this)){
      card.setAlpha(0);card.setScaleX(0.6f);card.setScaleY(0.6f);
      Spring.on(card,Spring.SCALE).snapQuiet(0.6f);Spring.to(card,Spring.SCALE,1,new float[]{0.34f,0.78f});
      Spring.on(card,Spring.ALPHA).snapQuiet(0);Spring.to(card,Spring.ALPHA,1,new float[]{0.2f,1f});
    }
  }
  void dismissPopup(){
    if(popup==null)return;View layer=popup,card=popupCard;popup=null;popupCard=null;display.setHighlight(false);
    layer.setClickable(false);
    if(!StudioMotion.enabled(this)){overlay.removeView(layer);return;}
    Spring.to(card,Spring.SCALE,0.85f,new float[]{0.25f,1f});
    Spring.on(card,Spring.ALPHA).tune(new float[]{0.18f,1f}).to(0,()->overlay.removeView(layer));
  }
  LinearLayout menuCard(boolean horizontal,float radius){
    LinearLayout card=new LinearLayout(this);card.setOrientation(horizontal?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
    GradientDrawable g=new GradientDrawable();g.setColor(MENU);g.setCornerRadius(radius);card.setBackground(g);card.setClipToOutline(true);card.setElevation(dp(14));
    return card;
  }
  View pressable(View v){
    v.setOnTouchListener((x,e)->{switch(e.getActionMasked()){case MotionEvent.ACTION_DOWN:x.setBackgroundColor(dark?0x1FFFFFFF:0x14000000);break;case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:x.setBackgroundColor(0);break;}return false;});
    return v;
  }
  View divider(boolean vertical){View v=new View(this);v.setBackgroundColor(SEP);v.setLayoutParams(vertical?new LinearLayout.LayoutParams(Math.max(1,dp(0.5f)),-1):new LinearLayout.LayoutParams(-1,Math.max(1,dp(0.5f))));return v;}
  float[] inOverlay(View v){int[] a=new int[2],b=new int[2];v.getLocationInWindow(a);overlay.getLocationInWindow(b);return new float[]{a[0]-b[0],a[1]-b[1]};}

  void showCopyMenu(RectF number){
    Haptics.pick(display);display.setHighlight(true);
    LinearLayout card=menuCard(true,dp(10));
    TextView copy=Glint.text(this,"Copy",15,520,INK);copy.setPadding(dp(16),dp(11),dp(16),dp(11));copy.setContentDescription("Copy");
    copy.setOnClickListener(v->{copyValue();dismissPopup();});card.addView(pressable(copy));
    ClipboardManager cm=getSystemService(ClipboardManager.class);
    boolean canPaste=false;
    try{canPaste=cm!=null&&cm.hasPrimaryClip()&&cm.getPrimaryClipDescription()!=null&&cm.getPrimaryClipDescription().hasMimeType("text/*");}catch(Exception ignored){}
    if(canPaste){
      card.addView(divider(true));
      TextView paste=Glint.text(this,"Paste",15,520,INK);paste.setPadding(dp(16),dp(11),dp(16),dp(11));paste.setContentDescription("Paste");
      paste.setOnClickListener(v->{pasteValue();dismissPopup();});card.addView(pressable(paste));
    }
    card.measure(View.MeasureSpec.UNSPECIFIED,View.MeasureSpec.UNSPECIFIED);
    float[] o=inOverlay(display);int cw=card.getMeasuredWidth(),ch=card.getMeasuredHeight();
    float cx=o[0]+number.centerX(),x=Math.max(dp(12)+insetLeft,Math.min(overlay.getWidth()-insetRight-dp(12)-cw,cx-cw/2f));
    float y=o[1]+number.top-ch-dp(10);boolean below=y<insetTop+dp(4);if(below)y=o[1]+number.bottom+dp(10);
    showPopup(card,x,y,cx-x,below?0:ch);
  }
  void copyValue(){
    String v=eng.display().replace(String.valueOf(CalcEngine.group()),"");
    ClipboardManager cm=getSystemService(ClipboardManager.class);
    if(cm!=null){cm.setPrimaryClip(ClipData.newPlainText("Calculator",v));Haptics.confirm(display);}
  }
  void pasteValue(){
    ClipboardManager cm=getSystemService(ClipboardManager.class);
    try{
      ClipData clip=cm.getPrimaryClip();if(clip==null||clip.getItemCount()==0)return;
      CharSequence t=clip.getItemAt(0).coerceToText(this);if(t==null)return;
      String s=t.toString().trim().replace(String.valueOf(CalcEngine.group()),"").replace(" ","").replace(" ","").replace(" ","").replace("−","-");
      if(CalcEngine.point()!='.')s=s.replace(CalcEngine.point(),'.');
      BigDecimal v=new BigDecimal(s);
      eng.setOperand(v);refresh(true);
    }catch(Exception e){Toast.makeText(this,"That isn't a number.",Toast.LENGTH_SHORT).show();}
  }

  void showModeMenu(){
    CalcKey k=byId.get("mode");Haptics.tick(k);
    LinearLayout card=menuCard(false,dp(14));
    boolean land=stage.getWidth()>stage.getHeight();
    String[] names={"Basic","Scientific"};
    for(int i=0;i<2;i++){
      final boolean wantSci=i==1;boolean current=land?wantSci:sciPortrait==wantSci;
      if(i>0)card.addView(divider(false));
      LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(12),0,dp(18),0);row.setMinimumHeight(dp(46));
      ImageView check=new ImageView(this);check.setImageDrawable(Glyphs.make(this,"check",INK));check.setVisibility(current?View.VISIBLE:View.INVISIBLE);
      row.addView(check,new LinearLayout.LayoutParams(dp(20),dp(20)));
      TextView t=Glint.text(this,names[i],17,430,INK);t.setPadding(dp(10),0,0,0);row.addView(t,new LinearLayout.LayoutParams(0,-2,1));
      row.setContentDescription(names[i]+(current?", selected":""));
      row.setOnClickListener(v->{
        Haptics.tick(v);dismissPopup();
        if(sciPortrait!=wantSci){sciPortrait=wantSci;stage.requestLayout();}
      });
      card.addView(pressable(row),new LinearLayout.LayoutParams(dp(230),-2));
    }
    if(land){TextView note=Glint.text(this,"Landscape is always scientific.",13,430,EXPR);note.setPadding(dp(16),dp(8),dp(16),dp(10));card.addView(note,new LinearLayout.LayoutParams(dp(230),-2));}
    card.measure(View.MeasureSpec.UNSPECIFIED,View.MeasureSpec.UNSPECIFIED);int ch=card.getMeasuredHeight();
    float[] o=inOverlay(k);
    float y=Math.max(insetTop+dp(8),o[1]-ch-dp(8));
    showPopup(card,o[0],y,dp(20),ch);
  }

  // ---------------------------------------------------------------------------------------------------------------
  // History

  void openHistory(){
    if(sheet!=null)return;dismissPopup();Haptics.tick(historyBtn);
    sheet=new CalcHistory.Sheet(this,this,dark,OPC);sheet.open(overlay);
  }
  @Override public void stack(float t){
    float w=stage.getWidth(),hh=stage.getHeight();if(w==0)return;t=Math.max(0,Math.min(1.05f,t));
    float s=1-0.075f*t;stage.setPivotX(w/2f);stage.setPivotY(0);stage.setScaleX(s);stage.setScaleY(s);stage.setTranslationY((insetTop+dp(8))*t);
    stageRadius=dp(12)*Math.min(1,t*1.6f);
    if(t>0.001f){if(!stage.getClipToOutline())stage.setClipToOutline(true);stage.invalidateOutline();}else stage.setClipToOutline(false);
    stage.setAlpha(1-0.25f*Math.min(1,t));
  }
  @Override public int insetTop(){return insetTop;}
  @Override public int insetBottom(){return insetBottom;}
  @Override public void pick(CalcHistory.Entry e){
    try{eng.setOperand(new BigDecimal(e.plain));}catch(Exception ignored){return;}
    refresh(true);
  }
  @Override public void sheetClosed(){sheet=null;}

  // ---------------------------------------------------------------------------------------------------------------
  // Layout

  /** Places the display and keys by hand: iPhone's proportions in portrait, the 10-column grid in landscape. */
  final class Stage extends ViewGroup {
    Stage(Context c){
      super(c);setMotionEventSplittingEnabled(true);
      setOutlineProvider(new ViewOutlineProvider(){@Override public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),stageRadius);}});
    }
    @Override protected void onMeasure(int ws,int hs){setMeasuredDimension(MeasureSpec.getSize(ws),MeasureSpec.getSize(hs));}
    void place(View v,float x,float y,float w,float h){
      int l=Math.round(x),t=Math.round(y),r=Math.round(x+w),b=Math.round(y+h);
      v.measure(MeasureSpec.makeMeasureSpec(Math.max(0,r-l),MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(Math.max(0,b-t),MeasureSpec.EXACTLY));v.layout(l,t,r,b);
    }
    @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
      int W=r-l,H=b-t;if(W==0||H==0)return;
      boolean land=W>H,sciMode=land||sciPortrait;
      int digits=sciMode?16:9;
      if(eng.maxDigits!=digits){eng.maxDigits=digits;post(()->refresh(false));}
      for(CalcKey k:sci)k.setVisibility(sciMode?VISIBLE:GONE);
      float L=insetLeft,R=W-insetRight,width=R-L,top=insetTop,bottom=H-Math.max(insetBottom,dp(12))-(land?dp(8):dp(16)),hb=dp(44);
      if(!land){
        float m,g,gv,kw,kh,sw=0,sh=0;
        if(!sciMode){
          kw=width*0.204f;g=width*0.035f;m=(width-4*kw-3*g)/2;gv=g;
          kh=Math.min(kw,(bottom-(top+hb)-dp(150)-4*gv)/5);
        }else{
          m=width*0.04f;g=width*0.028f;gv=g*0.85f;kw=(width-2*m-3*g)/4;sw=(width-2*m-5*g)/6;
          kh=Math.min(kw*0.74f,(bottom-(top+hb)-dp(120)-9*gv)/(5+5*0.78f));sh=kh*0.78f;
        }
        float y0=bottom-(5*kh+4*gv+(sciMode?5*sh+5*gv:0)),yb=y0;
        if(sciMode){for(int i=0;i<sci.size();i++)place(sci.get(i),L+m+(i%6)*(sw+g),y0+(i/6)*(sh+gv),sw,sh);yb=y0+5*(sh+gv);}
        for(int i=0;i<basic.size();i++)place(basic.get(i),L+m+(i%4)*(kw+g),yb+(i/4)*(kh+gv),kw,kh);
        place(historyBtn,L+m-dp(6),top+dp(2),hb,hb);
        display.sizes(width*(sciMode?0.17f:0.235f),width*(sciMode?0.056f:0.068f));
        place(display,L+m,top+hb,width-2*m,y0-gv*0.4f-(top+hb));
      }else{
        float m=dp(14),g=dp(9),gv=dp(8);
        float kw=(width-2*m-9*g)/10,dispH=Math.max(dp(72),(bottom-top)*0.24f);
        float kh=Math.min(kw*0.75f,(bottom-top-dispH-4*gv)/5);
        float y0=bottom-(5*kh+4*gv);
        for(int i=0;i<sci.size();i++)place(sci.get(i),L+m+(i%6)*(kw+g),y0+(i/6)*(kh+gv),kw,kh);
        for(int i=0;i<basic.size();i++)place(basic.get(i),L+m+(6+i%4)*(kw+g),y0+(i/4)*(kh+gv),kw,kh);
        place(historyBtn,L+m-dp(6),top,hb,hb);
        display.sizes(dp(84),dp(17));
        place(display,L+m+hb,top,width-2*m-hb,y0-gv*0.5f-top);
      }
      display.set(eng.display(),eng.expression(),!eng.deg&&sciMode);
    }
  }

  /** The round history button, top left (list.bullet in a glass circle). */
  final class HistoryButton extends View {
    final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG),bg=new Paint(Paint.ANTI_ALIAS_FLAG),f=new Paint(Paint.ANTI_ALIAS_FLAG);
    HistoryButton(Context c){
      super(c);p.setStyle(Paint.Style.STROKE);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeWidth(2*d);p.setColor(OPC);
      bg.setColor(dark?0x24FFFFFF:0x12000000);f.setColor(OPC);
      setContentDescription("History");setClickable(true);setFocusable(true);
      setOnClickListener(v->openHistory());StudioMotion.press(this,0.9f);
    }
    @Override protected void onDraw(Canvas c){
      float cx=getWidth()/2f,cy=getHeight()/2f,s=dp(9);
      c.drawCircle(cx,cy,Math.min(getWidth(),getHeight())/2f-dp(2),bg);
      for(int i=-1;i<=1;i++){float y=cy+i*s*0.6f;c.drawCircle(cx-s*0.62f,y,d*1.4f,f);c.drawLine(cx-s*0.18f,y,cx+s*0.72f,y,p);}
    }
  }
}
