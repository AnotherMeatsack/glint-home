package dev.glint.launcher;

import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.provider.Settings;
import android.text.*;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.text.SimpleDateFormat;
import java.util.*;

/**
 * Pull down anywhere on Home to search. The field is focused and the keyboard rises with it;
 * results rank apps first (prefix and word matches, then your most-used), then events, then actions.
 * Return opens the top hit.
 */
final class SearchPanel extends Overlay {
  // Keep contact immediate while easing the first and last part of the pull.
  static float pullProgress(float travel){
    float t=Glint.clamp(travel,0,1);
    return t*(0.75f+0.25f*t*(3-2*t));
  }

  View origin;
  final Host host;final LinearLayout top,results;final EditText field;final ScrollView scroll;final TextView cancel;
  List<Runnable> topHit=new ArrayList<>();int imeBottom;

  static final String[][] SETTINGS={
    {"Wi-Fi",Settings.ACTION_WIFI_SETTINGS},{"Bluetooth",Settings.ACTION_BLUETOOTH_SETTINGS},{"Display & brightness",Settings.ACTION_DISPLAY_SETTINGS},
    {"Battery",Intent.ACTION_POWER_USAGE_SUMMARY},{"Notifications","android.settings.ALL_APPS_NOTIFICATION_SETTINGS"},{"Sounds & vibration",Settings.ACTION_SOUND_SETTINGS},
    {"Wallpaper",Intent.ACTION_SET_WALLPAPER},{"Apps",Settings.ACTION_APPLICATION_SETTINGS},{"Storage",Settings.ACTION_INTERNAL_STORAGE_SETTINGS},
    {"Location",Settings.ACTION_LOCATION_SOURCE_SETTINGS},{"Privacy",Settings.ACTION_PRIVACY_SETTINGS},{"Accessibility",Settings.ACTION_ACCESSIBILITY_SETTINGS},
    {"Security & lock screen",Settings.ACTION_SECURITY_SETTINGS},{"Accounts & sync",Settings.ACTION_SYNC_SETTINGS},{"Developer options",Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS},
    {"Date & time",Settings.ACTION_DATE_SETTINGS},{"Mobile network",Settings.ACTION_DATA_ROAMING_SETTINGS},{"Hotspot & tethering","android.settings.TETHER_SETTINGS"},
    {"Default home app",Settings.ACTION_HOME_SETTINGS},{"Notification access",Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS}};

  SearchPanel(Context c,Host host){
    super(c);this.host=host;recede=1f;
    setBackgroundColor(0x00000000);
    LinearLayout root=new LinearLayout(c);root.setOrientation(LinearLayout.VERTICAL);addView(root,new LayoutParams(-1,-1));
    top=new LinearLayout(c);top.setGravity(Gravity.CENTER_VERTICAL);top.setPadding(Glint.dp(c,20),0,Glint.dp(c,6),Glint.dp(c,10));
    LinearLayout capsule=new LinearLayout(c);capsule.setGravity(Gravity.CENTER_VERTICAL);capsule.setBackground(Glint.glass(c,14,0x2EFFFFFF));capsule.setPadding(Glint.dp(c,12),0,Glint.dp(c,10),0);
    ImageView glass=new ImageView(c);glass.setImageDrawable(Glyphs.make(c,"search",Glint.INK2));capsule.addView(glass,new LinearLayout.LayoutParams(Glint.dp(c,18),Glint.dp(c,18)));
    field=new EditText(c);Glint.style(field,17,450,Glint.INK);field.setHint("Search apps, settings, events");field.setHintTextColor(Glint.INK3);field.setBackground(null);field.setSingleLine();
    field.setImeOptions(EditorInfo.IME_ACTION_GO|EditorInfo.IME_FLAG_NO_EXTRACT_UI);field.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_NORMAL|InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);
    field.setPadding(Glint.dp(c,8),Glint.dp(c,11),Glint.dp(c,4),Glint.dp(c,11));
    field.setHorizontalFadingEdgeEnabled(true);field.setFadingEdgeLength(Glint.dp(c,18));
    capsule.addView(field,new LinearLayout.LayoutParams(0,-2,1));
    ImageView clear=new ImageView(c);clear.setImageDrawable(new ClearGlyph());clear.setContentDescription("Clear search");clear.setVisibility(GONE);clear.setPadding(Glint.dp(c,4),Glint.dp(c,4),Glint.dp(c,4),Glint.dp(c,4));
    clear.setOnClickListener(v->{field.setText("");focusField();});capsule.addView(clear,new LinearLayout.LayoutParams(Glint.dp(c,28),Glint.dp(c,28)));
    field.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int b,int d){}public void onTextChanged(CharSequence s,int a,int b,int d){clear.setVisibility(s.length()>0?VISIBLE:GONE);}public void afterTextChanged(Editable e){}});
    capsule.setMinimumHeight(Glint.dp(c,46));
    top.addView(capsule,new LinearLayout.LayoutParams(0,-2,1));
    cancel=Glint.text(c,"Cancel",16,520,Glint.INK);cancel.setPadding(Glint.dp(c,14),Glint.dp(c,12),Glint.dp(c,10),Glint.dp(c,12));cancel.setOnClickListener(v->close());StudioMotion.press(cancel);
    top.addView(cancel);
    root.addView(top);
    scroll=new BounceScroll(c);scroll.setVerticalScrollBarEnabled(false);scroll.setClipToPadding(false);
    results=new LinearLayout(c);results.setOrientation(LinearLayout.VERTICAL);results.setPadding(Glint.dp(c,20),Glint.dp(c,6),Glint.dp(c,20),Glint.dp(c,24));
    scroll.addView(results);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));

    field.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int b,int d){}public void onTextChanged(CharSequence s,int a,int b,int d){render(s.toString());}public void afterTextChanged(Editable e){}});
    field.setOnEditorActionListener((v,id,e)->{if(!topHit.isEmpty()){topHit.get(0).run();return true;}return false;});
    setOnApplyWindowInsetsListener((v,in)->{android.graphics.Insets s=in.getInsets(WindowInsets.Type.systemBars());android.graphics.Insets ime=in.getInsets(WindowInsets.Type.ime());
      top.setPadding(top.getPaddingLeft(),s.top+Glint.dp(c,8),top.getPaddingRight(),top.getPaddingBottom());
      results.setPadding(results.getPaddingLeft(),results.getPaddingTop(),results.getPaddingRight(),Math.max(s.bottom,ime.bottom)+Glint.dp(c,24));return in;});
    render("");
  }

  // ---- Swipe up anywhere (once the results can't scroll further) to put Search away; tap empty space to close ----
  float downX,downY,startP;long downAt;boolean swiping,listDrag,restoreIme;VelocityTracker vt;final int slop=ViewConfiguration.get(getContext()).getScaledTouchSlop();
  @Override public boolean onInterceptTouchEvent(MotionEvent e){
    switch(e.getActionMasked()){
      case MotionEvent.ACTION_DOWN:downX=e.getRawX();downY=e.getRawY();downAt=e.getEventTime();swiping=false;listDrag=e.getY()>=scroll.getTop()&&scroll.canScrollVertically(1);if(vt!=null)vt.recycle();vt=VelocityTracker.obtain();vt.addMovement(e);return false;
      case MotionEvent.ACTION_MOVE:{
        if(vt!=null)vt.addMovement(e);
        float dx=e.getRawX()-downX,dy=e.getRawY()-downY;
        // A swipe that starts over scrollable results belongs to the list until lift.
        if(dy<-slop&&-dy>Math.abs(dx)*1.2f&&!listDrag){swiping=true;downY=e.getRawY();startP=p;progress.stop();WindowInsets in=getRootWindowInsets();restoreIme=in!=null&&in.isVisible(WindowInsets.Type.ime());hideKeyboard();getParent().requestDisallowInterceptTouchEvent(true);return true;}
        return false;
      }
      case MotionEvent.ACTION_UP:{
        // A tap below the last result closes Search, like tapping the dimmed area on iPhone.
        if(Math.hypot(e.getRawX()-downX,e.getRawY()-downY)<slop&&e.getEventTime()-downAt<300&&results.getChildCount()>0){
          View lastRow=results.getChildAt(results.getChildCount()-1);int[] a=new int[2];lastRow.getLocationOnScreen(a);
          int[] t=new int[2];top.getLocationOnScreen(t);
          if(e.getRawY()>a[1]+lastRow.getHeight()+Glint.dp(getContext(),24)&&e.getRawY()>t[1]+top.getHeight())post(this::close);
        }
        return false;
      }
    }
    return false;
  }
  @Override public boolean onTouchEvent(MotionEvent e){
    if(!swiping)return super.onTouchEvent(e);
    if(vt!=null)vt.addMovement(e);
    float dist=Glint.dp(getContext(),220);
    switch(e.getActionMasked()){
      case MotionEvent.ACTION_MOVE:{float np=startP+(e.getRawY()-downY)/dist;if(np>1)np=1+(np-1)*0.2f;progress.snapQuiet(Math.max(0,np));return true;}
      case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:{
        float v=0;if(vt!=null){vt.computeCurrentVelocity(1000);v=vt.getYVelocity();}
        swiping=false;
        if(e.getActionMasked()==MotionEvent.ACTION_UP&&(v<-700||(p<0.6f&&v<500))){progress.velocity=Glint.clamp(v/dist,-12*p,0);close();}
        else {
          progress.tune(Spring.PAGE_SETTLE).fling(1,Glint.clamp(v/dist,-2,12*Math.max(0,1-p)),null);
          if(restoreIme)focusField();
        }
        return true;
      }
    }
    return true;
  }

  @Override void apply(float v){
    float k=Math.max(0,Math.min(1,v));
    setBackgroundColor(Color.argb(Math.round(165*k),0,0,0));
    float opacity=k*k*(3-2*k);
    if(origin!=null)origin.setAlpha(1-opacity);
    top.setAlpha(opacity);top.setTranslationY((1-k)*-Glint.dp(getContext(),28));
    scroll.setAlpha(Math.max(0,(k-0.3f)/0.7f));scroll.setTranslationY((1-k)*-Glint.dp(getContext(),16));
  }

  void focusField(){
    if(closing||!isAttachedToWindow()||!hasWindowFocus())return;
    field.requestFocus();
    WindowInsetsController ic=getWindowInsetsController();
    if(ic!=null)ic.show(WindowInsets.Type.ime());
    else{InputMethodManager imm=getContext().getSystemService(InputMethodManager.class);imm.showSoftInput(field,InputMethodManager.SHOW_IMPLICIT);}
  }
  @Override void scrollToTop(){scroll.smoothScrollTo(0,0);}
  /** iPhone's ⓧ: a filled circle with a cut-out cross. */
  static final class ClearGlyph extends Drawable {
    final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    @Override public void draw(Canvas c){Rect b=getBounds();float r=Math.min(b.width(),b.height())/2f,cx=b.exactCenterX(),cy=b.exactCenterY();p.setStyle(Paint.Style.FILL);p.setColor(0x80FFFFFF);c.drawCircle(cx,cy,r,p);p.setColor(0xFF2A2A30);p.setStrokeWidth(r*0.2f);p.setStrokeCap(Paint.Cap.ROUND);float k=r*0.38f;c.drawLine(cx-k,cy-k,cx+k,cy+k,p);c.drawLine(cx+k,cy-k,cx-k,cy+k,p);}
    @Override public void setAlpha(int a){p.setAlpha(a);}@Override public void setColorFilter(ColorFilter f){}@Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
  }
  void hideKeyboard(){WindowInsetsController ic=getWindowInsetsController();if(ic!=null)ic.hide(WindowInsets.Type.ime());}
  @Override float[] closePreset(){return Spring.PAGE_SETTLE;}
  @Override void close(){hideKeyboard();field.clearFocus();super.close();}

  // ------------------------------------------------------------------------------------------

  void render(String raw){
    String q=raw.trim().toLowerCase(Locale.US);
    results.removeAllViews();topHit.clear();
    Context c=getContext();
    if(q.isEmpty()){
      label("Suggestions");
      ArrayList<Host.App> apps=new ArrayList<>(host.apps());
      apps.sort((a,b)->Integer.compare(boost(b),boost(a)));
      iconRow(apps.subList(0,Math.min(8,apps.size())));
      List<CalendarFeed.Event> ev=host.events();
      if(!ev.isEmpty()){label("Up next");for(int i=0;i<Math.min(3,ev.size());i++)event(ev.get(i));}
      return;
    }
    // A question goes to the assistants first, like iPhone's Search or Ask.
    boolean question=raw.trim().endsWith("?")||q.matches("^(who|what|when|where|why|how|which|can|could|should|would|is|are|do|does|did|write|explain|summarize|draft|make|help|tell|find me|give me)\\b.*")&&q.split("\\s+").length>=3;
    boolean claude=available("com.anthropic.claude"),chatgpt=available("com.openai.chatgpt");
    if(question)assistants(raw.trim(),claude,chatgpt);
    // Apps: rank by prefix, word-prefix, then substring; ties broken by how often you open them.
    ArrayList<AppMatch> hits=appMatches(c,host.apps(),q);
    hits.sort((a,b)->Integer.compare(b.score+boost(b.app),a.score+boost(a.app)));
    if(!hits.isEmpty()){
      Host.App best=hits.get(0).app;
      if(topHit.isEmpty())topHit.add(()->{close();host.launch(best.pkg,null);});
      label("Apps");
      ArrayList<Host.App> icons=new ArrayList<>();
      for(AppMatch match:hits.subList(0,Math.min(8,hits.size()))){
        if(match.explanation==null){icons.add(match.app);continue;}
        if(!icons.isEmpty()){iconRow(icons);icons.clear();}
        aliasRow(match);
      }
      if(!icons.isEmpty())iconRow(icons);
    }
    ArrayList<CalendarFeed.Event> events=new ArrayList<>();
    for(CalendarFeed.Event e:host.events())if(e.title.toLowerCase(Locale.US).contains(q)||e.location.toLowerCase(Locale.US).contains(q))events.add(e);
    if(!events.isEmpty()){if(topHit.isEmpty())topHit.add(()->{close();host.openEvent(events.get(0),null);});label("Calendar");for(int i=0;i<Math.min(4,events.size());i++)event(events.get(i));}
    boolean glintSettings=q.equals("glint settings")||q.equals("home settings");
    boolean switchHome=q.equals("home screen")||q.equals("switch back")||q.equals("default launcher")||q.equals("one ui")||q.equals("one ui home");
    boolean any=glintSettings;
    if(glintSettings){
      label("Settings");
      Runnable open=()->{close();host.openSettings();};
      action("Glint settings","Home, gestures and optional features","gear",open);
      topHit.add(0,open);
    }
    for(String[] s:SETTINGS)if(s[0].toLowerCase(Locale.US).contains(q)||(s[1].equals(Settings.ACTION_WIFI_SETTINGS)&&q.equals("wifi"))||(s[1].equals(Settings.ACTION_HOME_SETTINGS)&&switchHome)){
      if(!any){label("Settings");any=true;}
      Runnable open=()->{close();if(s[1].equals(Intent.ACTION_SET_WALLPAPER)){host.openWallpaper();return;}try{c.startActivity(new Intent(s[1]));}catch(ActivityNotFoundException unavailable){c.startActivity(new Intent(Settings.ACTION_SETTINGS));}};
      action(s[0],"Settings","gear",open);
      if(switchHome)topHit.add(0,open);else if(topHit.isEmpty())topHit.add(open);
    }
    if(hits.isEmpty()&&events.isEmpty()&&!any&&!question)label("No local matches");
    if(!question)assistants(raw.trim(),claude,chatgpt);
    action("Search the web","“"+raw.trim()+"”","globe",()->{close();host.web(raw.trim());});
    if(Edition.PERSONAL&&topHit.isEmpty())topHit.add(()->{close();host.web(raw.trim());});
  }

  boolean available(String pkg){
    for(Host.App app:host.apps())if(pkg.equals(app.pkg))return true;
    return false;
  }

  void assistants(String text,boolean claude,boolean chatgpt){
    if(!claude&&!chatgpt)return;
    label("Ask");
    if(claude)askAction("Claude","com.anthropic.claude",text);
    if(chatgpt)askAction("ChatGPT","com.openai.chatgpt",text);
  }

  void askAction(String name,String pkg,String text){
    Runnable ask=()->{close();host.ask(pkg,text);};
    action("Ask "+name,"“"+text+"”","pkg:"+pkg,ask);
    if(Edition.PERSONAL&&topHit.isEmpty())topHit.add(ask);
  }

  /** Things you keep on Home or open often rank first. */
  int boost(Host.App a){return Math.min(90,host.launches(a.pkg)*9)+(host.pinned(a.pkg)?45:0);}

  static final class AppMatch {
    final Host.App app;
    final int score;
    final String explanation;
    AppMatch(Host.App app,int score,String explanation){this.app=app;this.score=score;this.explanation=explanation;}
    String label(){return app.name+(app.sub.isEmpty()?"":", "+app.sub);}
    String description(){return label()+(explanation==null?"":", "+explanation);}
  }

  static ArrayList<AppMatch> appMatches(Context context,List<Host.App> apps,String query){
    Edition.SearchAlias alias=Edition.SearchAlias.forQuery(query);
    Edition.SearchAlias.Destination destination=null;
    if(alias!=null){
      HashSet<String> available=new HashSet<>();
      for(Host.App app:apps)available.add(app.pkg);
      destination=alias.destination(context,available);
    }
    ArrayList<AppMatch> matches=new ArrayList<>();
    for(Host.App app:apps){
      int nativeScore=query.isEmpty()?0:score(app,query);
      if(query.isEmpty()||nativeScore>0)matches.add(new AppMatch(app,nativeScore,null));
      else if(destination!=null&&app.pkg.equals(destination.pkg))matches.add(new AppMatch(app,alias.score(query),destination.explanation));
    }
    return matches;
  }

  static int score(Host.App a,String q){
    if(a.lower.startsWith(q))return 300-a.lower.length();
    for(String w:a.lower.split("[\\s\\-_.]+"))if(w.startsWith(q))return 200-a.lower.length();
    if(a.lower.contains(q))return 100;
    // Initials: "ex raw" style abbreviations, e.g. "er" → Expert RAW.
    StringBuilder initials=new StringBuilder();for(String w:a.lower.split("\\s+"))if(!w.isEmpty())initials.append(w.charAt(0));
    return q.length()>1&&initials.toString().startsWith(q)?150:0;
  }

  void label(String s){TextView t=Glint.caps(getContext(),s,Glint.INK3);t.setPadding(Glint.dp(getContext(),2),Glint.dp(getContext(),18),0,Glint.dp(getContext(),10));results.addView(t);}

  void iconRow(List<Host.App> apps){
    Context c=getContext();
    LinearLayout grid=new LinearLayout(c);grid.setOrientation(LinearLayout.VERTICAL);
    LinearLayout row=null;int px=Glint.dp(c,54);
    for(int i=0;i<apps.size();i++){
      if(i%4==0){row=new LinearLayout(c);grid.addView(row);}
      Host.App a=apps.get(i);
      LinearLayout tile=new LinearLayout(c);tile.setOrientation(LinearLayout.VERTICAL);tile.setGravity(Gravity.CENTER_HORIZONTAL);tile.setPadding(0,0,0,Glint.dp(c,12));
      ImageView icon=new ImageView(c);bindIcon(icon,a.pkg,px);tile.addView(icon,new LinearLayout.LayoutParams(px,px));
      TextView name=Glint.text(c,a.name,11.5f,520,Glint.INK);name.setMaxLines(2);name.setEllipsize(TextUtils.TruncateAt.END);name.setGravity(Gravity.CENTER);name.setPadding(Glint.dp(c,1),0,Glint.dp(c,1),0);
      LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(-1,-2);np.topMargin=Glint.dp(c,7);tile.addView(name,np);
      if(!a.sub.isEmpty()){TextView sub=Glint.text(c,a.sub,10.5f,500,Glint.INK3);sub.setSingleLine();sub.setGravity(Gravity.CENTER);tile.addView(sub,new LinearLayout.LayoutParams(-1,-2));}
      tile.setContentDescription(a.name+(a.sub.isEmpty()?"":", "+a.sub));
      tile.setOnClickListener(v->{close();host.launch(a.pkg,icon);});StudioMotion.press(tile,0.92f);
      if(host instanceof HomeActivity)((HomeActivity)host).homeDrag.bind(tile,icon,a,this);
      row.addView(tile,new LinearLayout.LayoutParams(0,-2,1));
    }
    if(row!=null)for(int k=apps.size()%4;k>0&&k<4;k++)row.addView(new View(c),new LinearLayout.LayoutParams(0,1,1));
    results.addView(grid);
  }

  void aliasRow(AppMatch match){
    Context c=getContext();
    Host.App app=match.app;
    LinearLayout row=new LinearLayout(c);row.setGravity(Gravity.CENTER_VERTICAL);row.setBackground(Glint.glass(c,20,0x1AFFFFFF));row.setPadding(Glint.dp(c,12),Glint.dp(c,10),Glint.dp(c,14),Glint.dp(c,10));
    ImageView icon=new ImageView(c);int px=Glint.dp(c,48);bindIcon(icon,app.pkg,px);row.addView(icon,new LinearLayout.LayoutParams(px,px));
    LinearLayout words=new LinearLayout(c);words.setOrientation(LinearLayout.VERTICAL);words.setPadding(Glint.dp(c,14),0,0,0);
    words.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    words.addView(Glint.text(c,match.label(),17,620,Glint.INK));
    TextView detail=Glint.text(c,match.explanation,12.5f,450,Glint.INK2);detail.setPadding(0,Glint.dp(c,3),0,0);words.addView(detail);
    row.addView(words,new LinearLayout.LayoutParams(0,-2,1));
    row.setContentDescription(match.description());row.setOnClickListener(v->{close();host.launch(app.pkg,icon);});StudioMotion.press(row,0.97f);
    if(host instanceof HomeActivity)((HomeActivity)host).homeDrag.bind(row,icon,app,this);
    LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2);params.bottomMargin=Glint.dp(c,12);
    results.addView(row,params);
  }

  void event(CalendarFeed.Event e){
    Context c=getContext();
    LinearLayout r=new LinearLayout(c);r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(0,Glint.dp(c,8),0,Glint.dp(c,8));
    View bar=new View(c);GradientDrawable g=new GradientDrawable();g.setColor(e.color);g.setCornerRadius(Glint.dp(c,2));bar.setBackground(g);r.addView(bar,new LinearLayout.LayoutParams(Glint.dp(c,4),Glint.dp(c,34)));
    LinearLayout words=new LinearLayout(c);words.setOrientation(LinearLayout.VERTICAL);words.setPadding(Glint.dp(c,12),0,0,0);
    TextView t=Glint.text(c,e.title,15,600,Glint.INK);t.setSingleLine();t.setEllipsize(TextUtils.TruncateAt.END);words.addView(t);
    TextView when=Glint.numerals(Glint.text(c,Today.when(e,System.currentTimeMillis())+(e.source.isEmpty()?"":" · "+e.source),12.5f,450,Glint.INK2));when.setPadding(0,Glint.dp(c,2),0,0);words.addView(when);
    r.addView(words,new LinearLayout.LayoutParams(0,-2,1));
    r.setContentDescription(e.title+", "+when.getText());r.setOnClickListener(v->{close();host.openEvent(e,v);});StudioMotion.press(r,0.98f);
    results.addView(r);
  }

  void action(String title,String detail,String glyph,Runnable run){
    Context c=getContext();
    LinearLayout r=new LinearLayout(c);r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(0,Glint.dp(c,7),0,Glint.dp(c,7));r.setMinimumHeight(Glint.dp(c,48));
    ImageView i=new ImageView(c);
    if(glyph.startsWith("pkg:")){bindIcon(i,glyph.substring(4),Glint.dp(c,34));}
    else{i.setImageDrawable(Glyphs.make(c,glyph,Glint.INK));i.setPadding(Glint.dp(c,8),Glint.dp(c,8),Glint.dp(c,8),Glint.dp(c,8));i.setBackground(Glint.glass(c,10,0x1FFFFFFF));}
    r.addView(i,new LinearLayout.LayoutParams(Glint.dp(c,34),Glint.dp(c,34)));
    LinearLayout words=new LinearLayout(c);words.setOrientation(LinearLayout.VERTICAL);words.setPadding(Glint.dp(c,13),0,0,0);
    words.addView(Glint.text(c,title,15,600,Glint.INK));
    if(!detail.isEmpty()){TextView d=Glint.text(c,detail,12.5f,450,Glint.INK3);d.setSingleLine();d.setEllipsize(TextUtils.TruncateAt.END);words.addView(d);}
    r.addView(words,new LinearLayout.LayoutParams(0,-2,1));
    r.setContentDescription(title+(detail.isEmpty()?"":", "+detail));r.setOnClickListener(v->run.run());StudioMotion.press(r,0.98f);
    results.addView(r);
  }

  void bindIcon(ImageView v,String pkg,int px){
    PenHover.mark(v);
    Bitmap b=host.cachedIcon(pkg,px);
    if(b!=null){v.setImageBitmap(b);return;}
    v.setTag(pkg);host.icon(pkg,px,bm->{if(pkg.equals(v.getTag()))v.setImageBitmap(bm);});
  }
}
