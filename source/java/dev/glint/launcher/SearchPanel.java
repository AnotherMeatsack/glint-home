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
 * results rank apps first (exact, prefix and word matches, then your most-used), then Glint's own options, events,
 * Android settings and actions. A question is matched on its meaningful words ("how do i turn off vibration?" finds
 * Touch feedback), and one typo in a long word is forgiven ("calender"), ranked under every real match. Return opens
 * the top hit (see opens), or searches the web when nothing here matches.
 */
final class SearchPanel extends Overlay {
  // Keep contact immediate while easing the first and last part of the pull.
  static float pullProgress(float travel){
    float t=Glint.clamp(travel,0,1);
    return t*(0.75f+0.25f*t*(3-2*t));
  }

  View origin;
  final Host host;final LinearLayout top,results;final EditText field;final ScrollView scroll;final TextView cancel,status;
  List<Runnable> topHit=new ArrayList<>();int imeBottom;
  LinearLayout root;
  /** On wide windows Search reads as one centered column rather than rows stretched across the screen. */
  @Override protected void onMeasure(int ws,int hs){
    if(root!=null){
      LayoutParams lp=(LayoutParams)root.getLayoutParams();int full=MeasureSpec.getSize(ws);
      // In book posture Search reads on the left-hand page, clear of the crease.
      int[] half=bookHalf(0,full);int w=half==null?full:half[1]-half[0];
      lp.width=Math.min(w,Glint.dp(getContext(),640));
      if(half==null){lp.gravity=Gravity.CENTER_HORIZONTAL;lp.leftMargin=0;}else{lp.gravity=Gravity.LEFT;lp.leftMargin=half[0]+Math.max(0,(w-lp.width)/2);}
    }
    super.onMeasure(ws,hs);
  }

  SearchPanel(Context c,Host host){
    super(c);this.host=host;recede=1f;
    setBackgroundColor(0x00000000);
    root=new LinearLayout(c);root.setOrientation(LinearLayout.VERTICAL);addView(root,new LayoutParams(-1,-1));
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
    // The ⓧ stays small, but takes a 48dp touch inside the capsule while it shows.
    capsule.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
      if(clear.getVisibility()!=VISIBLE){capsule.setTouchDelegate(null);return;}
      Rect hit=new Rect();clear.getHitRect(hit);int grow=Glint.dp(c,10);hit.inset(-grow,-grow);capsule.setTouchDelegate(new TouchDelegate(hit,clear));
    });
    top.addView(capsule,new LinearLayout.LayoutParams(0,-2,1));
    cancel=Glint.text(c,"Cancel",16,520,Glint.INK);cancel.setPadding(Glint.dp(c,14),Glint.dp(c,12),Glint.dp(c,10),Glint.dp(c,12));cancel.setOnClickListener(v->close());StudioMotion.press(cancel);
    top.addView(cancel);
    root.addView(top);
    // Result counts for TalkBack: a polite live region, updated only once typing pauses (see announce).
    status=new TextView(c);status.setTextColor(0);status.setTextSize(1);status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    root.addView(status,new LinearLayout.LayoutParams(-1,1));
    scroll=new BounceScroll(c);scroll.setVerticalScrollBarEnabled(false);scroll.setClipToPadding(false);
    results=new LinearLayout(c);results.setOrientation(LinearLayout.VERTICAL);results.setPadding(Glint.dp(c,20),Glint.dp(c,6),Glint.dp(c,20),Glint.dp(c,24));
    scroll.addView(results);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));

    field.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int b,int d){}public void onTextChanged(CharSequence s,int a,int b,int d){scheduleRender();}public void afterTextChanged(Editable e){}});
    // A hardware Enter reaches this twice (down, then up): act once, on the down.
    field.setOnEditorActionListener((v,id,e)->{if(closing||e!=null&&e.getAction()!=KeyEvent.ACTION_DOWN)return true;flushRender();if(!topHit.isEmpty()){topHit.get(0).run();return true;}return false;});
    setOnApplyWindowInsetsListener((v,in)->{android.graphics.Insets s=in.getInsets(WindowInsets.Type.systemBars());android.graphics.Insets ime=in.getInsets(WindowInsets.Type.ime());
      top.setPadding(top.getPaddingLeft(),s.top+Glint.dp(c,8),top.getPaddingRight(),top.getPaddingBottom());
      results.setPadding(results.getPaddingLeft(),results.getPaddingTop(),results.getPaddingRight(),Math.max(s.bottom,ime.bottom)+Glint.dp(c,24));return in;});
    render("");
    // Words and initials for every app, once the pull leaves the main thread idle, so the first letter doesn't wait.
    android.os.Looper.myQueue().addIdleHandler(()->{if(!closing)index();return false;});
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
  // Results. Keystrokes render at most once a frame, and a render keeps the rows the last one made when they show the
  // same thing, so typing only adds or removes what changed. Apps are ranked by SearchIndex, shared with the Library.

  SearchIndex index;boolean renderPending;
  final Runnable renderFrame=this::renderFrame;
  void renderFrame(){renderPending=false;render(field.getText().toString());}
  // A renamed app's old name and the Safari/App Store/Photos destinations arrive a moment after the index: re-rank once.
  final Runnable reindexed=this::reindexed;
  void reindexed(){if(isAttachedToWindow()&&!closing&&!field.getText().toString().trim().isEmpty())render(field.getText().toString());}
  void scheduleRender(){if(!renderPending){renderPending=true;postOnAnimation(renderFrame);}}
  /** Return acts on what the field says now, not on the last frame's results. */
  void flushRender(){if(renderPending)render(field.getText().toString());}
  SearchIndex index(){SearchIndex i=SearchIndex.of(getContext(),host.apps());if(i!=index){index=i;i.whenReady(reindexed);}return i;}

  // Android's own settings pages, by their names and the words people use for them. Two letters before any show.
  static final GlintSettingsIndex.Topic HOME_APP=new GlintSettingsIndex.Topic(Settings.ACTION_HOME_SETTINGS,"Default home app","","home app,home screen,launcher,default launcher,switch back,one ui,one ui home");
  static final GlintSettingsIndex.Topic[] SETTINGS={
    new GlintSettingsIndex.Topic(Settings.ACTION_WIFI_SETTINGS,"Wi-Fi","","wifi,wi fi,wireless,internet,network"),
    new GlintSettingsIndex.Topic(Settings.ACTION_BLUETOOTH_SETTINGS,"Bluetooth","","bt,pair,pairing,headphones,earbuds"),
    new GlintSettingsIndex.Topic(Settings.ACTION_DISPLAY_SETTINGS,"Display & brightness","","dark mode,dark theme,night mode,brightness,screen,font size,screen timeout,refresh rate"),
    new GlintSettingsIndex.Topic(Intent.ACTION_POWER_USAGE_SUMMARY+"|"+Settings.ACTION_BATTERY_SAVER_SETTINGS,"Battery","","power,charging,battery saver,power saving,battery usage"),
    new GlintSettingsIndex.Topic("android.settings.ALL_APPS_NOTIFICATION_SETTINGS|android.settings.NOTIFICATION_SETTINGS","Notifications","","alerts,badges,do not disturb,dnd,notification"),
    new GlintSettingsIndex.Topic(Settings.ACTION_SOUND_SETTINGS,"Sounds & vibration","","sound,sounds,volume,vibration,vibrate,ringtone,ring,mute,silent"),
    new GlintSettingsIndex.Topic(Settings.ACTION_APPLICATION_SETTINGS,"Apps","","applications,app info,default apps,uninstall"),
    new GlintSettingsIndex.Topic(Settings.ACTION_INTERNAL_STORAGE_SETTINGS,"Storage","","space,disk,free up space"),
    new GlintSettingsIndex.Topic(Settings.ACTION_LOCATION_SOURCE_SETTINGS,"Location","","gps,location services"),
    new GlintSettingsIndex.Topic(Settings.ACTION_PRIVACY_SETTINGS,"Privacy","","permissions,permission manager"),
    new GlintSettingsIndex.Topic(Settings.ACTION_ACCESSIBILITY_SETTINGS,"Accessibility","","talkback,screen reader,magnification,hearing,captions"),
    new GlintSettingsIndex.Topic(Settings.ACTION_SECURITY_SETTINGS,"Security & lock screen","","security,lock,password,pin,fingerprint,face unlock,biometrics,screen lock"),
    new GlintSettingsIndex.Topic(Settings.ACTION_SYNC_SETTINGS,"Accounts & sync","","accounts,account,sync"),
    new GlintSettingsIndex.Topic(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS,"Developer options","","developer,usb debugging"),
    new GlintSettingsIndex.Topic(Settings.ACTION_DATE_SETTINGS,"Date & time","","date,time,time zone,timezone"),
    new GlintSettingsIndex.Topic(Settings.ACTION_LOCALE_SETTINGS,"Languages","","language,languages,locale,region"),
    new GlintSettingsIndex.Topic(Settings.ACTION_INPUT_METHOD_SETTINGS,"Keyboard","","keyboard,keyboards,input,typing,autocorrect"),
    // Mobile network: the SIM's own page where there is one, else the internet panel, else the network list.
    new GlintSettingsIndex.Topic(Settings.ACTION_NETWORK_OPERATOR_SETTINGS+"|"+Settings.Panel.ACTION_INTERNET_CONNECTIVITY+"|"+Settings.ACTION_WIRELESS_SETTINGS,"Mobile network","","cellular,mobile data,data,sim,carrier,roaming,apn,5g,lte"),
    new GlintSettingsIndex.Topic("android.settings.TETHER_SETTINGS|"+Settings.ACTION_WIRELESS_SETTINGS,"Hotspot & tethering","","hotspot,tether,tethering,share internet"),
    HOME_APP,
    new GlintSettingsIndex.Topic(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS,"Notification access","","notification listener,now playing access"),
  };
  /** The first of a row's actions that this phone has, else Android's main Settings. */
  static void openAndroid(Context c,String actions){
    for(String a:actions.split("\\|")){try{c.startActivity(new Intent(a));return;}catch(ActivityNotFoundException|SecurityException unavailable){}}
    c.startActivity(new Intent(Settings.ACTION_SETTINGS));
  }

  // A question goes to the assistants first, like iPhone's Search or Ask.
  static final java.util.regex.Pattern QUESTION=java.util.regex.Pattern.compile("^(who|what|when|where|why|how|which|can|could|should|would|is|are|do|does|did|write|explain|summarize|draft|make|help|tell|find me|give me)\\b.*");
  static boolean question(String text,String q,String[] words){return text.endsWith("?")||words.length>=3&&QUESTION.matcher(q).matches();}
  // A question about doing something here ("how do i turn off vibration?"), as opposed to one for the web ("what time is it").
  static final java.util.regex.Pattern HOW_TO=java.util.regex.Pattern.compile("^(how|can i|could i|where do|where can|where is the|where are the|where'?s the|where’s the|is there a way|turn|switch|change|open|show|set|make|disable|enable|stop)\\b.*");
  /**
   * Whether Return may open a result here. A typo only for an app, and only in one word of six letters or more
   * ("calender" opens Calendar; "storm" doesn't open Play Store, "heading" doesn't open Accessibility: they show, and
   * Return searches the web). A question only when it asks how to do something and names the result in full; any other
   * question searches the web (or asks the assistant), as before.
   */
  static boolean opens(boolean typo,boolean whole,boolean question,boolean howTo,SearchIndex.Query query){
    if(question)return howTo&&whole&&!typo;
    return !typo||query.coreWords.length==1&&query.core.length()>=6;
  }
  static boolean eventMatches(String title,String place,String q){return q.length()<2?title.startsWith(q):title.contains(q)||place.contains(q);}

  int shown;String lastAnnounced="";
  void render(String raw){
    if(renderPending){removeCallbacks(renderFrame);renderPending=false;}
    String text=raw.trim(),q=SearchIndex.fold(text);
    begin();topHit.clear();shown=0;
    Context c=getContext();
    SearchIndex.Boost boost=new SearchIndex.Boost(host);
    if(q.isEmpty()){
      label("Suggestions");
      ArrayList<Host.App> apps=new ArrayList<>(host.apps());
      apps.sort((a,b)->Integer.compare(boost.of(b),boost.of(a)));
      iconRows(apps.subList(0,Math.min(8,apps.size())));
      List<CalendarFeed.Event> ev=host.events();
      if(!ev.isEmpty()){label("Up next");for(int i=0;i<Math.min(3,ev.size());i++)event(ev.get(i));}
      commit(q);
      return;
    }
    SearchIndex index=index();
    // Worked out once: the words as typed, and the ones that mean something ("how do i turn off vibration?" → vibration).
    SearchIndex.Query query=new SearchIndex.Query(q);
    String[] words=query.words;
    boolean question=question(text,q,words),howTo=question&&HOW_TO.matcher(q).matches();
    if(question)assistants(text,index.claude,index.chatgpt,true);
    // Apps: exact, prefix, word, initials, substring, package words, then one typo; what you use breaks ties within each.
    ArrayList<AppMatch> hits=index.rank(query,boost);
    if(!hits.isEmpty()){
      AppMatch top=hits.get(0);Host.App best=top.app;
      if(topHit.isEmpty()&&opens(top.typo,top.whole,question,howTo,query))topHit.add(()->{close();host.launch(best.pkg,null);});
      label("Apps");
      ArrayList<Host.App> icons=new ArrayList<>();
      for(AppMatch match:hits.subList(0,Math.min(8,hits.size()))){
        shown++;
        if(match.explanation==null){icons.add(match.app);continue;}
        if(!icons.isEmpty()){iconRows(icons);icons.clear();}
        aliasRow(match);
      }
      if(!icons.isEmpty())iconRows(icons);
    }
    // Glint's own options, under the apps: "reduce motion", "dock", "haptics".
    boolean glintSettings=q.equals("glint settings")||q.equals("home settings");
    ArrayList<GlintSettingsIndex.Topic.Hit> glint=GlintSettingsIndex.search(query);
    if(!glint.isEmpty()){
      label("Glint settings");
      for(int i=0;i<Math.min(4,glint.size());i++){
        GlintSettingsIndex.Topic.Hit hit=glint.get(i);GlintSettingsIndex.Topic t=hit.topic;Runnable open=()->{close();host.openSetting(t.key);};
        row("Glint setting",t.title,t.detail,"pkg:"+c.getPackageName(),open);shown++;
        if(glintSettings&&t.key.equals("settings"))topHit.add(0,open);
        else if(i==0&&topHit.isEmpty()&&hit.score>=GlintSettingsIndex.Topic.KEYWORD&&opens(false,hit.whole,question,howTo,query))topHit.add(open);
      }
    }
    ArrayList<CalendarFeed.Event> events=new ArrayList<>();
    for(CalendarFeed.Event e:host.events()){String title=SearchIndex.fold(e.title==null?"":e.title),place=SearchIndex.fold(e.location==null?"":e.location);if(eventMatches(title,place,q)||query.loose&&eventMatches(title,place,query.core))events.add(e);}
    if(!events.isEmpty()){
      CalendarFeed.Event first=events.get(0);
      if(topHit.isEmpty()&&opens(false,SearchIndex.wholeWords(SearchIndex.fold(first.title==null?"":first.title),query.core),question,howTo,query))topHit.add(()->{close();host.openEvent(first,null);});
      label("Calendar");for(int i=0;i<Math.min(4,events.size());i++){event(events.get(i));shown++;}
    }
    boolean switchHome=q.equals("home screen")||q.equals("switch back")||q.equals("default launcher")||q.equals("one ui")||q.equals("one ui home");
    ArrayList<GlintSettingsIndex.Topic.Hit> phone=GlintSettingsIndex.Topic.rank(SETTINGS,query,null);
    if(!phone.isEmpty()){
      // The section says whose settings these are, so each row is just the page's name.
      label("Android settings");
      for(int i=0;i<Math.min(5,phone.size());i++){
        GlintSettingsIndex.Topic.Hit hit=phone.get(i);GlintSettingsIndex.Topic t=hit.topic;Runnable open=()->{close();openAndroid(c,t.key);};
        row("Android setting",t.title,"","gear",open);shown++;
        if(switchHome&&t==HOME_APP)topHit.add(0,open);
        else if(topHit.isEmpty()&&hit.score>GlintSettingsIndex.Topic.TYPO&&opens(false,hit.whole,question,howTo,query))topHit.add(open);
      }
    }
    if(shown==0&&!question)label("No local matches");
    // Return with nothing local searches the web, in every edition. Only a question goes to an assistant first.
    Runnable web=()->{close();host.web(text);};
    row("","Search the web","“"+text+"”","globe",web);
    if(!question)assistants(text,index.claude,index.chatgpt,false);
    if(topHit.isEmpty())topHit.add(web);
    commit(q);
  }

  void assistants(String text,boolean claude,boolean chatgpt,boolean first){
    if(!claude&&!chatgpt)return;
    label("Ask");
    if(claude)askAction("Claude","com.anthropic.claude",text,first);
    if(chatgpt)askAction("ChatGPT","com.openai.chatgpt",text,first);
  }

  void askAction(String name,String pkg,String text,boolean first){
    Runnable ask=()->{close();host.ask(pkg,text);};
    row("","Ask "+name,"“"+text+"”","pkg:"+pkg,ask);
    if(first&&Edition.PERSONAL&&topHit.isEmpty())topHit.add(ask);
  }

  /** Things you keep on Home or open often rank first. */
  int boost(Host.App a){return SearchIndex.boost(host,a);}

  static final class AppMatch {
    final Host.App app;
    final int score;
    final String explanation;
    int rank;   // score plus the usage boost, for sorting
    boolean typo;    // found only by forgiving one typo
    boolean whole;   // the query's meaningful words are whole words of its name ("maps", not "map", for Google Maps)
    AppMatch(Host.App app,int score,String explanation){this.app=app;this.score=score;this.explanation=explanation;rank=score;}
    String label(){return app.name+(app.sub.isEmpty()?"":", "+app.sub);}
    String description(){return label()+(explanation==null?"":", "+explanation);}
  }

  /** Apps matching query, best first; the same order the Library list uses. */
  static ArrayList<AppMatch> appMatches(Context context,Host host,String query){
    return SearchIndex.of(context,host.apps()).rank(SearchIndex.fold(query),new SearchIndex.Boost(host));
  }
  static int score(Host.App a,String q){return SearchIndex.score(a,q);}

  // ---- Row reuse: a row is kept by what it shows, so the next render can put the same view back ----
  HashMap<String,View> kept=new HashMap<>(),made=new HashMap<>();final HashMap<String,View> tiles=new HashMap<>();final ArrayList<View> order=new ArrayList<>();
  void begin(){kept=made;made=new HashMap<>();order.clear();}
  void place(String key,View v){made.put(key,v);order.add(v);}
  /** Puts this render's rows in order, touching only the children that changed. */
  void commit(String q){
    for(int i=0;i<order.size();i++){
      View v=order.get(i);
      if(i<results.getChildCount()&&results.getChildAt(i)==v)continue;
      ViewGroup parent=(ViewGroup)v.getParent();if(parent!=null)parent.removeView(v);
      results.addView(v,i);
    }
    while(results.getChildCount()>order.size())results.removeViewAt(results.getChildCount()-1);
    kept.clear();
    // TalkBack hears the count once typing pauses, not after every letter.
    removeCallbacks(announce);
    if(!q.isEmpty())postDelayed(announce,900);
  }
  final Runnable announce=this::announce;
  void announce(){
    android.view.accessibility.AccessibilityManager am=getContext().getSystemService(android.view.accessibility.AccessibilityManager.class);
    if(am==null||!am.isEnabled()||closing)return;
    String words=shown==0?"No matches. Return searches the web":shown==1?"1 result":shown+" results";
    if(!words.equals(lastAnnounced)){lastAnnounced=words;status.setText(words);}
  }

  /** A section heading in sentence case and readable type ("Glint settings"), not tiny capitals. */
  void label(String s){
    String key="label:"+s;View v=kept.remove(key);
    if(v==null){TextView t=Glint.text(getContext(),s,15,650,Glint.INK2);t.setPadding(Glint.dp(getContext(),2),Glint.dp(getContext(),18),0,Glint.dp(getContext(),10));t.setAccessibilityHeading(true);t.setLayoutParams(new LinearLayout.LayoutParams(-1,-2));v=t;}
    place(key,v);
  }

  /** Icons four to a row. A row showing the same apps is reused whole; a new row reuses each app's tile. */
  void iconRows(List<Host.App> apps){
    Context c=getContext();
    for(int start=0;start<apps.size();start+=4){
      List<Host.App> part=apps.subList(start,Math.min(apps.size(),start+4));
      StringBuilder k=new StringBuilder("icons:");for(Host.App a:part)k.append(a.pkg).append('|').append(a.name).append('|').append(a.sub).append(';');
      String key=k.toString();View v=kept.remove(key);
      if(v==null){
        LinearLayout row=new LinearLayout(c);
        for(Host.App a:part){View tile=tile(a);ViewGroup p=(ViewGroup)tile.getParent();if(p!=null)p.removeView(tile);row.addView(tile,new LinearLayout.LayoutParams(0,-2,1));}
        for(int i=part.size();i<4;i++)row.addView(new View(c),new LinearLayout.LayoutParams(0,1,1));
        row.setLayoutParams(new LinearLayout.LayoutParams(-1,-2));v=row;
      }
      place(key,v);
    }
  }

  View tile(Host.App a){
    String key=a.pkg+"|"+a.name+"|"+a.sub;View made=tiles.get(key);if(made!=null)return made;
    Context c=getContext();int px=Glint.dp(c,54);
    LinearLayout tile=new LinearLayout(c);tile.setOrientation(LinearLayout.VERTICAL);tile.setGravity(Gravity.CENTER_HORIZONTAL);tile.setPadding(0,0,0,Glint.dp(c,12));tile.setMinimumHeight(Glint.dp(c,48));
    ImageView icon=new ImageView(c);bindIcon(icon,a.pkg,px);tile.addView(icon,new LinearLayout.LayoutParams(px,px));
    TextView name=Glint.text(c,a.name,11.5f,520,Glint.INK);name.setMaxLines(2);name.setEllipsize(TextUtils.TruncateAt.END);name.setGravity(Gravity.CENTER);name.setPadding(Glint.dp(c,1),0,Glint.dp(c,1),0);
    LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(-1,-2);np.topMargin=Glint.dp(c,7);tile.addView(name,np);
    if(!a.sub.isEmpty()){TextView sub=Glint.text(c,a.sub,10.5f,500,Glint.INK3);sub.setSingleLine();sub.setGravity(Gravity.CENTER);tile.addView(sub,new LinearLayout.LayoutParams(-1,-2));}
    tile.setContentDescription(a.name+(a.sub.isEmpty()?"":", "+a.sub)+", App");
    tile.setOnClickListener(v->{close();host.launch(a.pkg,icon);});StudioMotion.press(tile,0.92f);
    if(host instanceof HomeActivity)((HomeActivity)host).homeDrag.bind(tile,icon,a,this);
    tiles.put(key,tile);
    return tile;
  }

  void aliasRow(AppMatch match){
    String key="alias:"+match.app.pkg+"|"+match.app.name+"|"+match.explanation;View v=kept.remove(key);
    if(v!=null){place(key,v);return;}
    Context c=getContext();
    Host.App app=match.app;
    LinearLayout row=new LinearLayout(c);row.setGravity(Gravity.CENTER_VERTICAL);row.setBackground(Glint.glass(c,20,0x1AFFFFFF));row.setPadding(Glint.dp(c,12),Glint.dp(c,10),Glint.dp(c,14),Glint.dp(c,10));
    ImageView icon=new ImageView(c);int px=Glint.dp(c,48);bindIcon(icon,app.pkg,px);row.addView(icon,new LinearLayout.LayoutParams(px,px));
    LinearLayout words=new LinearLayout(c);words.setOrientation(LinearLayout.VERTICAL);words.setPadding(Glint.dp(c,14),0,0,0);
    words.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    words.addView(Glint.text(c,match.label(),17,620,Glint.INK));
    TextView detail=Glint.text(c,match.explanation,12.5f,450,Glint.INK2);detail.setPadding(0,Glint.dp(c,3),0,0);words.addView(detail);
    row.addView(words,new LinearLayout.LayoutParams(0,-2,1));
    row.setContentDescription(match.label()+", App, "+match.explanation);row.setOnClickListener(x->{close();host.launch(app.pkg,icon);});StudioMotion.press(row,0.97f);
    if(host instanceof HomeActivity)((HomeActivity)host).homeDrag.bind(row,icon,app,this);
    LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2);params.bottomMargin=Glint.dp(c,12);row.setLayoutParams(params);
    place(key,row);
  }

  void event(CalendarFeed.Event e){
    Context c=getContext();
    String when=Today.when(e,System.currentTimeMillis())+(e.source.isEmpty()?"":" · "+e.source);
    String key="event:"+e.id+"|"+e.begin+"|"+e.title+"|"+when;View v=kept.remove(key);
    if(v!=null){place(key,v);return;}
    LinearLayout r=new LinearLayout(c);r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(0,Glint.dp(c,8),0,Glint.dp(c,8));r.setMinimumHeight(Glint.dp(c,48));
    View bar=new View(c);GradientDrawable g=new GradientDrawable();g.setColor(e.color);g.setCornerRadius(Glint.dp(c,2));bar.setBackground(g);r.addView(bar,new LinearLayout.LayoutParams(Glint.dp(c,4),Glint.dp(c,34)));
    LinearLayout words=new LinearLayout(c);words.setOrientation(LinearLayout.VERTICAL);words.setPadding(Glint.dp(c,12),0,0,0);
    TextView t=Glint.text(c,e.title,15,600,Glint.INK);t.setSingleLine();t.setEllipsize(TextUtils.TruncateAt.END);words.addView(t);
    TextView w=Glint.numerals(Glint.text(c,when,12.5f,450,Glint.INK2));w.setPadding(0,Glint.dp(c,2),0,0);words.addView(w);
    r.addView(words,new LinearLayout.LayoutParams(0,-2,1));
    r.setContentDescription(e.title+", Event, "+when);r.setOnClickListener(x->{close();host.openEvent(e,x);});StudioMotion.press(r,0.98f);
    r.setLayoutParams(new LinearLayout.LayoutParams(-1,-2));
    place(key,r);
  }

  /** What a reused action row needs to change: the detail line (it quotes the query) and what a tap does. */
  static final class Act {TextView detail;Runnable run;}
  /** An action row: a Glint or Android setting, Search the web, Ask. section is read out by TalkBack ("Glint setting"). */
  void row(String section,String title,String detail,String glyph,Runnable run){
    String key="row:"+section+"|"+title+"|"+glyph;View v=kept.remove(key);
    String spoken=title+(section.isEmpty()?"":", "+section)+(detail.isEmpty()?"":", "+detail);
    if(v!=null){
      Act a=(Act)v.getTag();a.run=run;
      if(a.detail!=null&&!detail.contentEquals(a.detail.getText()))a.detail.setText(detail);
      v.setContentDescription(spoken);place(key,v);return;
    }
    Context c=getContext();Act a=new Act();a.run=run;
    LinearLayout r=new LinearLayout(c);r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(0,Glint.dp(c,7),0,Glint.dp(c,7));r.setMinimumHeight(Glint.dp(c,48));
    ImageView i=new ImageView(c);
    if(glyph.startsWith("pkg:")){bindIcon(i,glyph.substring(4),Glint.dp(c,34));}
    else{i.setImageDrawable(Glyphs.make(c,glyph,Glint.INK));i.setPadding(Glint.dp(c,8),Glint.dp(c,8),Glint.dp(c,8),Glint.dp(c,8));i.setBackground(Glint.glass(c,10,0x1FFFFFFF));}
    r.addView(i,new LinearLayout.LayoutParams(Glint.dp(c,34),Glint.dp(c,34)));
    LinearLayout words=new LinearLayout(c);words.setOrientation(LinearLayout.VERTICAL);words.setPadding(Glint.dp(c,13),0,0,0);
    words.addView(Glint.text(c,title,15,600,Glint.INK));
    if(!detail.isEmpty()){TextView d=Glint.text(c,detail,12.5f,450,Glint.INK3);d.setSingleLine();d.setEllipsize(TextUtils.TruncateAt.END);words.addView(d);a.detail=d;}
    r.addView(words,new LinearLayout.LayoutParams(0,-2,1));
    r.setTag(a);r.setContentDescription(spoken);r.setOnClickListener(x->a.run.run());StudioMotion.press(r,0.98f);
    r.setLayoutParams(new LinearLayout.LayoutParams(-1,-2));
    place(key,r);
  }

  void bindIcon(ImageView v,String pkg,int px){
    PenHover.mark(v);
    Bitmap b=host.cachedIcon(pkg,px);
    if(b!=null){v.setImageBitmap(b);return;}
    v.setTag(pkg);host.icon(pkg,px,bm->{if(pkg.equals(v.getTag()))v.setImageBitmap(bm);});
  }
}
