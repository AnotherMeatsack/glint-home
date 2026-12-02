package dev.glint.launcher;

import android.app.Activity;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.util.*;

/**
 * Mail: an iCloud Mail client shaped after iPhone Mail (iOS 18/26). One activity hosts a navigation stack of pages
 * (Mailboxes → message list → message), sheets that stack cards (compose, move), menus and the long-press preview.
 * Launch with {@link #intent(Context)}; a notification opens a message with extras folder/uid/validity.
 */
public class MailActivity extends Activity implements MailStore.Listener {
  static volatile boolean visible;
  static Intent intent(Context c){return new Intent(c,MailActivity.class);}

  MailStore store;FrameLayout root,stage,overlay;final ArrayList<MailPage> stack=new ArrayList<>();
  int insetTop,insetBottom,insetLeft,insetRight,ime;float d;final Handler h=new Handler(Looper.getMainLooper());
  Spring nav;MailPage navTop,navBelow;boolean navExpand,navBusy;
  MailCompose compose;Sheet sheet;View preview;Intent pendingOpen;
  final Runnable poll=new Runnable(){public void run(){MailListPage l=topList();if(l!=null&&!stack.isEmpty())l.refresh(false);h.postDelayed(this,120_000L);}};

  @Override protected void onCreate(Bundle state){
    super.onCreate(state);StudioMotion.activity(this);d=getResources().getDisplayMetrics().density;store=MailStore.get(this);
    Window w=getWindow();w.setDecorFitsSystemWindows(false);w.setStatusBarColor(Color.TRANSPARENT);w.setNavigationBarColor(Color.TRANSPARENT);w.setNavigationBarContrastEnforced(false);
    w.setBackgroundDrawable(new ColorDrawable(0xFF000000));w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
    try{w.getInsetsController().setSystemBarsAppearance(0,WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);}catch(Exception ignored){}
    root=new FrameLayout(this);root.setBackgroundColor(0xFF000000);
    stage=new FrameLayout(this);stage.setBackgroundColor(MailViews.BG);
    stage.setOutlineProvider(new ViewOutlineProvider(){@Override public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),stageRadius);}});
    root.addView(stage,new FrameLayout.LayoutParams(-1,-1));overlay=new FrameLayout(this);root.addView(overlay,new FrameLayout.LayoutParams(-1,-1));
    setContentView(root);
    root.setOnApplyWindowInsetsListener((v,in)->{Insets s=in.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());int im=in.getInsets(WindowInsets.Type.ime()).bottom;
      boolean changed=s.top!=insetTop||s.bottom!=insetBottom||im!=ime;insetTop=s.top;insetBottom=s.bottom;insetLeft=s.left;insetRight=s.right;ime=im;
      if(changed){for(MailPage p:stack)p.insets(insetTop,insetBottom);if(compose!=null)compose.insets();if(sheet!=null)sheet.insets();}return in;});
    nav=new Spring(stage,1,this::applyNav,0.0012f);
    store.listen(this);
    if(!MailStore.connected(this))showOnboarding();else showMail();
    handleIntent(getIntent());
  }
  @Override protected void onNewIntent(Intent i){super.onNewIntent(i);setIntent(i);handleIntent(i);}
  void handleIntent(Intent i){if(i!=null&&i.hasExtra("uid")){pendingOpen=i;h.post(this::tryPendingOpen);}}
  void tryPendingOpen(){
    if(pendingOpen==null||stack.isEmpty()||!MailStore.connected(this))return;
    String folder=pendingOpen.getStringExtra("folder");long uid=pendingOpen.getLongExtra("uid",-1);if(folder==null)folder="INBOX";
    MailStore.Msg m=null;for(MailStore.Msg x:store.list(folder))if(x.uid==uid){m=x;break;}
    if(m==null)return;pendingOpen=null;MailNotify.cancel(this,uid);
    while(stack.size()>2){MailPage p=stack.remove(stack.size()-1);stage.removeView(p);p.onRemoved();}
    MailListPage l=topList();openMessage(m,l,null);
  }
  @Override public void changed(String folder){if(pendingOpen!=null)tryPendingOpen();}
  @Override protected void onResume(){super.onResume();visible=true;h.removeCallbacks(poll);if(MailStore.connected(this)){h.postDelayed(poll,1500);store.flushLater();}MailNotify.cancelAll(this);}
  @Override protected void onPause(){visible=false;h.removeCallbacks(poll);store.disconnectSoon();super.onPause();}
  @Override protected void onDestroy(){store.unlisten(this);for(MailPage p:stack)p.onRemoved();super.onDestroy();}

  MailPage top(){return stack.isEmpty()?null:stack.get(stack.size()-1);}
  MailListPage topList(){for(int i=stack.size()-1;i>=0;i--)if(stack.get(i) instanceof MailListPage)return (MailListPage)stack.get(i);return null;}
  boolean motion(){return StudioMotion.enabled(this);}

  // -------------------------------------------------------------------------------------------------------------
  void showMail(){
    getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
    for(MailPage p:stack){stage.removeView(p);p.onRemoved();}stack.clear();
    MailboxesPage boxes=new MailboxesPage(this);MailListPage inbox=new MailListPage(this,MailListPage.INBOX,"INBOX","Inbox");
    add(boxes);add(inbox);boxes.setTranslationX(-0.3f*getResources().getDisplayMetrics().widthPixels);boxes.setVisibility(View.INVISIBLE);
    inbox.onShown();
    if(checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED&&!getSharedPreferences("mail",0).getBoolean("asked_notify",false)){getSharedPreferences("mail",0).edit().putBoolean("asked_notify",true).apply();requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},77);}
    MailNotify.schedule(this,getSharedPreferences("mail",0).getBoolean("notify",true));
  }
  void add(MailPage p){stack.add(p);stage.addView(p,new FrameLayout.LayoutParams(-1,-1));p.insets(insetTop,insetBottom);}
  void showOnboarding(){for(MailPage p:stack){stage.removeView(p);p.onRemoved();}stack.clear();getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);add(new Onboarding(this));}

  // -------------------------------------------------------------------------------------------------------------
  // Navigation: one spring drives the push/pop (or the reveal), and a finger can take it over at any time.
  void push(MailPage p,Rect from){
    if(navBusy&&nav.running){nav.snap(nav.target);}
    MailPage below=top();add(p);p.revealFrom=motion()?from:null;navTop=p;navBelow=below;navExpand=p.revealFrom!=null;p.zoomed=navExpand;
    if(below!=null){below.onCovered();}
    p.setVisibility(View.VISIBLE);navBusy=true;
    nav.snapQuiet(0);applyNav(0);
    nav.tune(navExpand?new float[]{0.48f,0.86f}:new float[]{0.42f,1f}).to(1,()->{navBusy=false;if(top()!=p)return;if(below!=null)below.setVisibility(View.INVISIBLE);p.reveal(1);});
    p.onShown();
  }
  void pop(){
    if(stack.size()<2){finish();return;}
    MailPage t=top(),b=stack.get(stack.size()-2);navTop=t;navBelow=b;b.setVisibility(View.VISIBLE);
    Rect target=motion()?t.collapseTarget():null;navExpand=target!=null&&t.revealT>=0.999f;
    if(navExpand){t.revealFrom=target;}else{t.reveal(1);t.revealFrom=null;}
    hideKeyboard();navBusy=true;
    nav.snapQuiet(1);nav.tune(navExpand?new float[]{0.4f,0.92f}:new float[]{0.36f,1f}).to(0,()->finishPop(t,b));
  }
  void finishPop(MailPage t,MailPage b){navBusy=false;stack.remove(t);stage.removeView(t);t.onRemoved();b.setTranslationX(0);b.covered(0);b.onShown();}
  void applyNav(float t){
    if(navTop==null)return;float w=stage.getWidth();
    if(navExpand){navTop.setTranslationX(0);navTop.reveal(t);if(navBelow!=null){navBelow.setTranslationX(0);navBelow.covered(t*0.6f);}}
    else{navTop.setTranslationX((1-t)*w);navTop.setTranslationZ(dp(2));if(navBelow!=null){navBelow.setTranslationX(navTop.zoomed?0:-0.3f*w*t);navBelow.covered(t);}}
  }
  void backStart(){if(stack.size()<2)return;MailPage t=top(),b=stack.get(stack.size()-2);nav.stop();navTop=t;navBelow=b;b.setVisibility(View.VISIBLE);navExpand=false;t.reveal(1);t.revealFrom=null;hideKeyboard();applyNav(nav.value);}
  void backDrag(float dx){float w=Math.max(1,stage.getWidth());nav.snapQuiet(1-Math.min(1,dx/w));}
  void backRelease(float vx){
    float w=Math.max(1,stage.getWidth());boolean commit=vx>500*d||(nav.value<0.55f&&vx>-250*d);MailPage t=navTop,b=navBelow;
    nav.tune(new float[]{0.34f,1f}).fling(commit?0:1,-vx/w,commit?()->finishPop(t,b):()->{if(b!=null&&top()==t)b.setVisibility(View.INVISIBLE);});
    if(commit)Haptics.tick(stage);
  }
  int dp(float v){return Math.round(v*d);}

  @SuppressWarnings("deprecation")
  @Override public void onBackPressed(){
    if(overlay.getChildCount()>0){View v=overlay.getChildAt(overlay.getChildCount()-1);
      if(v instanceof MailViews.Menu){((MailViews.Menu)v).dismiss(null);return;}
      if(v==preview){closePreview(null);return;}
      if(v instanceof MailCompose){((MailCompose)v).cancel();return;}
      if(v instanceof Sheet){((Sheet)v).close();return;}
      if("alert".equals(v.getTag()))return;   // an alert needs an answer
    }
    MailPage t=top();if(t!=null&&t.handleBack())return;
    if(stack.size()>1&&!(stack.size()==2&&stack.get(0) instanceof MailboxesPage&&false)){pop();return;}
    super.onBackPressed();
  }

  // -------------------------------------------------------------------------------------------------------------
  // Opening things
  void openMessage(MailStore.Msg m,MailListPage from,Rect rowRect){
    if(store.role(m.folder)!=null&&store.role(m.folder).equals(MailStore.DRAFTS)){openDraft(m);return;}
    MailMessagePage p=new MailMessagePage(this,m,from);push(p,rowRect);
  }
  void openDraft(MailStore.Msg m){
    store.body(m,(b,err)->{MailStore.Draft dr=new MailStore.Draft();dr.to=m.to;dr.cc=m.cc;dr.subject=m.subject;dr.body=b==null?m.preview:b.text;dr.replacesDraft=m;compose(dr,"Draft");});
  }
  void compose(MailStore.Draft draft,String title){
    if(compose!=null){if(!compose.closing)return;compose.prog.stop();compose.fly.stop();overlay.removeView(compose);compose=null;stack(0);}hideKeyboard();compose=new MailCompose(this,draft==null?new MailStore.Draft():draft,title);overlay.addView(compose,new FrameLayout.LayoutParams(-1,-1));compose.open();
  }
  float stageRadius;
  /** Card stacking: the screen behind a sheet shrinks, rounds its corners and dims, as on iPhone. */
  void stack(float t){
    float w=stage.getWidth(),hh=stage.getHeight();if(w==0)return;t=Math.max(0,Math.min(1.05f,t));
    float s=1-0.075f*t;stage.setPivotX(w/2f);stage.setPivotY(0);stage.setScaleX(s);stage.setScaleY(s);stage.setTranslationY((insetTop+dp(8))*t-(hh*(1-s))*0f);
    stageRadius=dp(12)*Math.min(1,t*1.6f)+(t>0?dp(34)*(1-Math.min(1,t*1.6f))*0:0);
    if(t>0.001f){if(!stage.getClipToOutline())stage.setClipToOutline(true);stage.invalidateOutline();}else{stage.setClipToOutline(false);}
    stage.setAlpha(1-0.25f*Math.min(1,t));
  }
  void composeClosed(){if(compose!=null&&compose.closing){overlay.removeView(compose);compose=null;stack(0);}}

  void hideKeyboard(){View f=getCurrentFocus();if(f!=null){getSystemService(InputMethodManager.class).hideSoftInputFromWindow(f.getWindowToken(),0);f.clearFocus();}}
  void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
  void alert(String title,String message){MailViews.alert(overlay,title,message,new String[]{"OK"},-1,0,null);}
  void menu(View anchor,ArrayList<MailViews.Item> items){if(anchor==null)return;MailViews.Menu m=new MailViews.Menu(this,items,250);m.show(overlay,MailViews.rectIn(anchor,overlay),false);}
  void menuAt(Rect r,ArrayList<MailViews.Item> items,boolean above){MailViews.Menu m=new MailViews.Menu(this,items,250);m.show(overlay,r,above);}

  // -------------------------------------------------------------------------------------------------------------
  // Shared actions for one or more messages
  ArrayList<MailViews.Item> replyItems(MailStore.Msg m,Runnable after){
    ArrayList<MailViews.Item> it=new ArrayList<>();
    it.add(new MailViews.Item("Reply","reply",()->{reply(m,false);if(after!=null)after.run();}));
    if(MailStore.addresses(m.to+", "+m.cc).size()>1)it.add(new MailViews.Item("Reply All","replyall",()->{reply(m,true);if(after!=null)after.run();}));
    it.add(new MailViews.Item("Forward","forward",()->{forward(m);if(after!=null)after.run();}));
    return it;
  }
  ArrayList<MailViews.Item> messageItems(MailStore.Msg m,boolean withReply,Runnable after){
    ArrayList<MailViews.Item> it=withReply?replyItems(m,after):new ArrayList<>();if(withReply)it.add(MailViews.Item.divider());
    List<MailStore.Msg> one=Collections.singletonList(m);String role=store.role(m.folder);
    it.add(new MailViews.Item(m.seen()?"Mark as Unread":"Mark as Read",m.seen()?"envelope":"envelope.open",()->{store.setFlag(one,MailStore.SEEN,!m.seen());if(after!=null)after.run();}));
    it.add(new MailViews.Item(m.flagged()?"Unflag":"Flag",m.flagged()?"flag":"flag.fill",()->{store.setFlag(one,MailStore.FLAGGED,!m.flagged());if(after!=null)after.run();}));
    it.add(new MailViews.Item("Move Message…","folder",()->{moveSheet(one,after);}));
    if(MailStore.JUNK.equals(role))it.add(new MailViews.Item("Not Junk","tray",()->{store.move(one,MailStore.INBOX);if(after!=null)after.run();}));
    else it.add(new MailViews.Item("Move to Junk","junk",()->{store.move(one,MailStore.JUNK);if(after!=null)after.run();}));
    if(!MailStore.ARCHIVE.equals(role))it.add(new MailViews.Item("Archive","archive",()->{store.move(one,MailStore.ARCHIVE);if(after!=null)after.run();}));
    it.add(new MailViews.Item(store.isVip(m.fromAddr)?"Remove from VIP":"Add to VIP",store.isVip(m.fromAddr)?"star":"star.fill",()->store.setVip(m.fromAddr,!store.isVip(m.fromAddr))));
    if("INBOX".equals(m.folder))it.add(new MailViews.Item("Categorize Sender…","tag",()->categorize(m)));
    it.add(MailViews.Item.divider());
    it.add(new MailViews.Item(MailStore.TRASH.equals(role)?"Delete Message":"Trash Message","trash",()->{store.move(one,MailStore.TRASH);if(after!=null)after.run();}).red());
    return it;
  }
  void categorize(MailStore.Msg m){
    String key=MailClassifier.groupKey(m);int now=MailClassifier.classify(m,store.overrides,store.address());ArrayList<MailViews.Item> it=new ArrayList<>();
    String[] glyphs={"person","cart","megaphone","tag"};
    for(int i=0;i<4;i++){final int k=i;it.add(new MailViews.Item(MailClassifier.NAMES[i],glyphs[i],()->{store.setCategory(key,k);toast("Mail from "+(m.fromName.isEmpty()?key:m.fromName)+" will appear in "+MailClassifier.NAMES[k]+".");}).check(now==i));}
    View anchor=top();menuAt(new Rect(stage.getWidth()/2-dp(125),stage.getHeight()/3,stage.getWidth()/2+dp(125),stage.getHeight()/3+dp(1)),it,false);
  }
  void reply(MailStore.Msg m,boolean all){
    store.body(m,(b,err)->{MailStore.Draft dr=new MailStore.Draft();String me=store.address();
      String to=m.replyTo.isEmpty()?(m.fromName.isEmpty()?m.fromAddr:quote(m.fromName)+" <"+m.fromAddr+">"):m.replyTo;
      if(MailStore.SENT.equals(store.role(m.folder)))to=m.to;
      dr.to=to;
      if(all){StringBuilder cc=new StringBuilder();HashSet<String> seen=new HashSet<>();seen.add(me.toLowerCase(Locale.ROOT));for(String[] x:MailStore.addresses(to))seen.add(x[1]);
        for(String[] x:MailStore.addresses(m.to+", "+m.cc)){if(seen.contains(x[1]))continue;seen.add(x[1]);if(cc.length()>0)cc.append(", ");cc.append(x[0].isEmpty()?x[1]:quote(x[0])+" <"+x[1]+">");}dr.cc=cc.toString();}
      dr.subject=m.subject.matches("(?i)^\\s*re:.*")?m.subject:"Re: "+m.subject;
      dr.inReplyTo=m.mid;dr.references=(m.refs.isEmpty()?"":m.refs+" ")+m.mid;dr.replyOf=m;
      String text=b==null?m.preview:b.text;
      dr.body="\n\n"+"On "+new java.text.SimpleDateFormat("MMM d, yyyy 'at' h:mm a",Locale.getDefault()).format(new Date(m.date))+", "+m.sender()+(m.fromName.isEmpty()?"":" <"+m.fromAddr+">")+" wrote:\n\n"+quoteLines(text);
      compose(dr,"Reply");});
  }
  void forward(MailStore.Msg m){
    store.body(m,(b,err)->{MailStore.Draft dr=new MailStore.Draft();dr.subject=m.subject.matches("(?i)^\\s*(fwd?|fw):.*")?m.subject:"Fwd: "+m.subject;dr.forwardOf=m;dr.forwardAttachments=b!=null&&!b.atts.isEmpty();
      String text=b==null?m.preview:b.text;
      dr.body="\n\nBegin forwarded message:\n\nFrom: "+m.sender()+" <"+m.fromAddr+">\nSubject: "+m.subject+"\nDate: "+new java.text.SimpleDateFormat("MMMM d, yyyy 'at' h:mm:ss a zzz",Locale.getDefault()).format(new Date(m.date))+"\nTo: "+m.to+(m.cc.isEmpty()?"":"\nCc: "+m.cc)+"\n\n"+text;
      if(b!=null&&!b.atts.isEmpty()){StringBuilder n=new StringBuilder();for(MailStore.Att a:b.atts){if(n.length()>0)n.append(", ");n.append(a.name);}dr.fileNames.clear();dr.body+="\n\n[Attachments included: "+n+"]";}
      compose(dr,"Forward");});
  }
  static String quote(String n){return n.matches("[\\p{L}\\p{N} .'-]*")?n:"\""+n.replace("\"","")+"\"";}
  static String quoteLines(String t){StringBuilder b=new StringBuilder();String[] lines=t.replace("\r","").split("\n");int n=0;for(String l:lines){b.append("> ").append(l).append('\n');if(++n>400){b.append("> …\n");break;}}return b.toString();}

  // -------------------------------------------------------------------------------------------------------------
  /** Move sheet: the mailboxes list in a card that stacks over the screen. */
  void moveSheet(List<MailStore.Msg> msgs,Runnable after){
    if(msgs.isEmpty())return;Sheet s=new Sheet(this,"Move "+(msgs.size()==1?"Message":msgs.size()+" Messages"));
    LinearLayout list=s.body;
    MailStore.Msg first=msgs.get(0);
    LinearLayout head=new LinearLayout(this);head.setGravity(Gravity.CENTER_VERTICAL);head.setPadding(dp(16),dp(8),dp(16),dp(14));
    View av=MailViews.avatarView(this,first.fromName,first.fromAddr,36);head.addView(av,new LinearLayout.LayoutParams(dp(36),dp(36)));
    LinearLayout words=new LinearLayout(this);words.setOrientation(LinearLayout.VERTICAL);words.setPadding(dp(12),0,0,0);
    TextView a=Glint.text(this,first.sender(),15,620,MailViews.LABEL);a.setSingleLine();a.setEllipsize(TextUtils.TruncateAt.END);words.addView(a);
    TextView b=Glint.text(this,msgs.size()>1?msgs.size()+" messages":first.subjectOrEmpty(),13,430,MailViews.LABEL2);b.setSingleLine();b.setEllipsize(TextUtils.TruncateAt.END);words.addView(b);head.addView(words,new LinearLayout.LayoutParams(0,-2,1));
    list.addView(head);
    LinearLayout group=MailboxesPage.group(this);list.addView(group);
    String current=first.folder;
    for(MailStore.Box box:store.boxes.values()){
      boolean here=box.name.equals(current);
      View row=MailboxesPage.row(this,MailboxesPage.glyph(box.role),box.display,"",here?MailViews.LABEL3:MailViews.BLUE,()->{if(here)return;store.move(msgs,box.name);s.close();if(after!=null)after.run();Haptics.confirm(stage);},false);
      if(here)row.setAlpha(0.45f);MailboxesPage.addRow(this,group,row);
    }
    s.open();
  }

  /** A card sheet from the bottom with a grabber, cancel button and title; drags down to dismiss. */
  static class Sheet extends FrameLayout {
    final MailActivity a;final View scrim;final LinearLayout panel,body;final ScrollView scroll;final Spring prog;boolean closing;float downY,startP;boolean dragging;VelocityTracker vt;final TextView title;LinearLayout header;
    Sheet(MailActivity a,String heading){
      super(a);this.a=a;setClickable(true);
      scrim=new View(a);scrim.setBackgroundColor(0x00000000);scrim.setOnClickListener(v->close());addView(scrim,new LayoutParams(-1,-1));
      panel=new LinearLayout(a);panel.setOrientation(LinearLayout.VERTICAL);panel.setBackground(MailViews.round(MailViews.ELEVATED,a.dp(12)));panel.setClipToOutline(true);
      header=new LinearLayout(a);header.setGravity(Gravity.CENTER_VERTICAL);header.setPadding(a.dp(8),a.dp(6),a.dp(8),a.dp(6));
      TextView cancel=MailViews.barButton(a,"Cancel",false,this::close);header.addView(cancel);
      title=Glint.text(a,heading,17,620,MailViews.LABEL);title.setGravity(Gravity.CENTER);title.setSingleLine();title.setEllipsize(TextUtils.TruncateAt.END);header.addView(title,new LinearLayout.LayoutParams(0,-2,1));
      View spacer=new View(a);header.addView(spacer,new LinearLayout.LayoutParams(a.dp(76),1));
      panel.addView(header,new LinearLayout.LayoutParams(-1,a.dp(56)));
      scroll=new BounceScroll(a);scroll.setVerticalScrollBarEnabled(false);body=new LinearLayout(a);body.setOrientation(LinearLayout.VERTICAL);body.setPadding(0,0,0,a.dp(30));scroll.addView(body);
      panel.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
      addView(panel,new LayoutParams(-1,-1));
      prog=new Spring(this,0,this::apply,0.0015f).tune(new float[]{0.45f,0.9f});
    }
    void insets(){LayoutParams lp=(LayoutParams)panel.getLayoutParams();lp.topMargin=a.insetTop+a.dp(10);panel.setLayoutParams(lp);body.setPadding(0,0,0,a.insetBottom+a.dp(30));}
    void apply(float p){float h=Math.max(1,getHeight()>0?getHeight():a.overlay.getHeight());panel.setTranslationY((1-p)*h);scrim.setBackgroundColor(Color.argb((int)(90*Math.max(0,Math.min(1,p))),0,0,0));a.stack(p);}
    void open(){a.sheet=this;a.overlay.addView(this,new LayoutParams(-1,-1));insets();a.hideKeyboard();if(!StudioMotion.enabled(a)){post(()->prog.snap(1));return;}post(()->{apply(0);prog.to(1);});}
    void close(){if(closing)return;closing=true;prog.tune(new float[]{0.34f,1f}).to(0,()->{a.overlay.removeView(this);if(a.sheet==this)a.sheet=null;a.stack(0);});}
    @Override public boolean onInterceptTouchEvent(MotionEvent e){
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN:downY=e.getRawY();startP=prog.value;dragging=false;if(vt!=null)vt.recycle();vt=VelocityTracker.obtain();vt.addMovement(e);return false;
        case MotionEvent.ACTION_MOVE:{vt.addMovement(e);float dy=e.getRawY()-downY;if(dy>ViewConfiguration.get(a).getScaledTouchSlop()&&!scroll.canScrollVertically(-1)&&e.getY()>panel.getTop()+panel.getTranslationY()){dragging=true;downY=e.getRawY();prog.stop();startP=prog.value;return true;}return false;}
      }
      return false;
    }
    @Override public boolean onTouchEvent(MotionEvent e){
      if(!dragging)return super.onTouchEvent(e);if(vt!=null)vt.addMovement(e);float h=Math.max(1,getHeight());
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_MOVE:{float np=startP-(e.getRawY()-downY)/h;if(np>1)np=1+(np-1)*0.15f;prog.snapQuiet(np);return true;}
        case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:{vt.computeCurrentVelocity(1000);float v=vt.getYVelocity();dragging=false;if(v>900*a.d||prog.value<0.7f){prog.velocity=-v/h;dismissFromDrag();}else prog.tune(new float[]{0.4f,0.9f}).fling(1,-v/h,null);return true;}
      }
      return true;
    }
    void dismissFromDrag(){close();}
  }

  // -------------------------------------------------------------------------------------------------------------
  /** Long-press preview: the row lifts into a card showing the message, with actions below; everything else blurs. */
  void showPreview(MailStore.Msg m,Rect from,MailListPage page){
    if(preview!=null)return;hideKeyboard();Haptics.pick(stage);
    FrameLayout layer=new FrameLayout(this);layer.setClickable(true);preview=layer;
    View dimv=new View(this);dimv.setBackgroundColor(0x59000000);layer.addView(dimv,new FrameLayout.LayoutParams(-1,-1));
    int w=stage.getWidth(),margin=dp(14);int cardH=(int)(stage.getHeight()*0.42f);
    LinearLayout card=new LinearLayout(this);card.setOrientation(LinearLayout.VERTICAL);card.setBackground(MailViews.round(MailViews.ELEVATED,dp(16)));card.setClipToOutline(true);card.setPadding(dp(16),dp(14),dp(16),dp(14));card.setElevation(dp(20));
    LinearLayout head=new LinearLayout(this);head.setGravity(Gravity.CENTER_VERTICAL);head.addView(MailViews.avatarView(this,m.fromName,m.fromAddr,38),new LinearLayout.LayoutParams(dp(38),dp(38)));
    LinearLayout words=new LinearLayout(this);words.setOrientation(LinearLayout.VERTICAL);words.setPadding(dp(11),0,0,0);
    LinearLayout l1=new LinearLayout(this);TextView sn=Glint.text(this,m.sender(),16,640,MailViews.LABEL);sn.setSingleLine();sn.setEllipsize(TextUtils.TruncateAt.END);l1.addView(sn,new LinearLayout.LayoutParams(0,-2,1));
    TextView tm=Glint.text(this,MailRow.when(m.date),14,430,MailViews.LABEL2);l1.addView(tm);words.addView(l1);
    TextView to=Glint.text(this,"To: "+(m.to.isEmpty()?store.address():m.to),13,430,MailViews.LABEL2);to.setSingleLine();to.setEllipsize(TextUtils.TruncateAt.END);words.addView(to);
    head.addView(words,new LinearLayout.LayoutParams(0,-2,1));card.addView(head);
    TextView sub=Glint.text(this,m.subjectOrEmpty(),18,700,MailViews.LABEL);sub.setPadding(0,dp(12),0,dp(8));sub.setMaxLines(2);sub.setEllipsize(TextUtils.TruncateAt.END);card.addView(sub);
    TextView body=Glint.text(this,m.preview,15,430,0xE6FFFFFF);body.setLineSpacing(0,1.2f);body.setEllipsize(TextUtils.TruncateAt.END);card.addView(body,new LinearLayout.LayoutParams(-1,0,1));
    store.body(m,(b,err)->{if(b!=null&&preview==layer){String t=b.text.trim().replaceAll("\\n{3,}","\n\n");body.setText(t.length()>2500?t.substring(0,2500):t);}});
    int top=Math.max(insetTop+dp(20),Math.min(from==null?insetTop+dp(60):from.top-dp(30),stage.getHeight()/2-cardH));
    FrameLayout.LayoutParams cl=new FrameLayout.LayoutParams(w-2*margin,cardH);cl.leftMargin=margin;cl.topMargin=top;layer.addView(card,cl);
    // Actions under the card.
    ArrayList<MailViews.Item> items=messageItems(m,true,null);
    LinearLayout acts=new LinearLayout(this);acts.setOrientation(LinearLayout.VERTICAL);acts.setBackground(MailViews.round(0xF0252528,dp(14)));acts.setClipToOutline(true);
    Runnable[] closeRef=new Runnable[1];
    for(MailViews.Item it:items){if(it.section){View sep=new View(this);sep.setBackgroundColor(0xFF121214);acts.addView(sep,new LinearLayout.LayoutParams(-1,dp(7)));continue;}
      if(acts.getChildCount()>0&&acts.getChildAt(acts.getChildCount()-1).getTag()!=null)acts.addView(MailViews.hairline(this));
      LinearLayout row=new LinearLayout(this);row.setTag("r");row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(16),0,dp(14),0);
      TextView t=Glint.text(this,it.label,16,430,it.destructive?MailViews.RED:MailViews.LABEL);row.addView(t,new LinearLayout.LayoutParams(0,-2,1));
      ImageView g=new ImageView(this);g.setImageDrawable(MailViews.icon(this,it.glyph,it.destructive?MailViews.RED:MailViews.LABEL));row.addView(g,new LinearLayout.LayoutParams(dp(20),dp(20)));
      row.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x22FFFFFF),null,new ColorDrawable(0xFFFFFFFF)));
      row.setOnClickListener(v->{Haptics.tick(v);closePreview(it.run);});acts.addView(row,new LinearLayout.LayoutParams(-1,dp(44)));}
    acts.measure(View.MeasureSpec.makeMeasureSpec(dp(250),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(stage.getHeight(),View.MeasureSpec.AT_MOST));
    int actsH=Math.min(acts.getMeasuredHeight(),stage.getHeight()-(top+cardH+dp(12))-insetBottom-dp(10));
    FrameLayout.LayoutParams al=new FrameLayout.LayoutParams(dp(250),Math.max(dp(140),actsH));al.leftMargin=margin;al.topMargin=top+cardH+dp(12);
    ScrollView actScroll=new BounceScroll(this);actScroll.setVerticalScrollBarEnabled(false);actScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);actScroll.addView(acts);actScroll.setClipToOutline(true);actScroll.setBackground(MailViews.round(0x00000000,dp(14)));
    if(al.topMargin+al.height>stage.getHeight()-insetBottom){int shift=al.topMargin+al.height-(stage.getHeight()-insetBottom-dp(10));cl.topMargin-=shift;al.topMargin-=shift;card.setLayoutParams(cl);}
    layer.addView(actScroll,al);
    card.setOnClickListener(v->closePreview(()->openMessage(m,page,null)));
    dimv.setOnClickListener(v->closePreview(null));
    overlay.addView(layer,new FrameLayout.LayoutParams(-1,-1));
    Rect target=new Rect(margin,cl.topMargin,margin+w-2*margin,cl.topMargin+cardH);Rect src=from==null?target:from;
    Spring sp=new Spring(layer,0,v->{float p=Math.max(0,v);dimv.setAlpha(Math.min(1,p));float r=dp(18)*Math.min(1,p);stage.setRenderEffect(r<0.6f?null:RenderEffect.createBlurEffect(r,r,Shader.TileMode.CLAMP));
      float sx=(src.width()+(target.width()-src.width())*v)/target.width(),sy=(src.height()+(target.height()-src.height())*v)/target.height();
      card.setPivotX(0);card.setPivotY(0);card.setScaleX(sx);card.setScaleY(sy);card.setTranslationX((src.left-target.left)*(1-v));card.setTranslationY((src.top-target.top)*(1-v));
      actScroll.setAlpha(Math.max(0,Math.min(1,(v-0.4f)/0.6f)));actScroll.setScaleX(0.6f+0.4f*v);actScroll.setScaleY(0.6f+0.4f*v);actScroll.setPivotX(0);actScroll.setPivotY(0);},0.0015f);
    sp.tune(new float[]{0.42f,0.8f});layer.setTag(sp);
    closeRef[0]=null;
    if(!motion())sp.snap(1);else{sp.snapQuiet(0);sp.to(1);}
  }
  void closePreview(Runnable then){
    View layer=preview;if(layer==null)return;preview=null;Spring sp=(Spring)layer.getTag();
    Runnable end=()->{overlay.removeView(layer);stage.setRenderEffect(null);};
    if(sp==null||!motion()){end.run();if(then!=null)then.run();return;}
    if(then!=null){sp.tune(new float[]{0.26f,1f}).to(0,end::run);h.postDelayed(then,60);}else sp.tune(new float[]{0.32f,1f}).to(0,end::run);
  }

  // Attachments in and out (system document picker; no storage permission needed).
  java.io.File pendingSave;
  void pickAttachment(){try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),81);}catch(Exception e){toast("No file picker is available.");}}
  void saveFile(java.io.File f,String name,String mime){pendingSave=f;try{startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime==null||mime.isEmpty()?"application/octet-stream":mime).putExtra(Intent.EXTRA_TITLE,name),82);}catch(Exception e){toast("No file saver is available.");}}
  @Override protected void onActivityResult(int code,int result,Intent data){
    super.onActivityResult(code,result,data);if(result!=RESULT_OK||data==null||data.getData()==null)return;Uri u=data.getData();
    if(code==81&&compose!=null){String name=null;try(android.database.Cursor q=getContentResolver().query(u,new String[]{android.provider.OpenableColumns.DISPLAY_NAME},null,null,null)){if(q!=null&&q.moveToFirst())name=q.getString(0);}catch(Exception ignored){}compose.addFile(u,name);}
    if(code==82&&pendingSave!=null){java.io.File f=pendingSave;pendingSave=null;new Thread(()->{boolean ok=true;try(java.io.InputStream in=new java.io.FileInputStream(f);java.io.OutputStream out=getContentResolver().openOutputStream(u)){byte[] b=new byte[32768];int n;while((n=in.read(b))>0)out.write(b,0,n);}catch(Exception e){ok=false;}boolean fo=ok;h.post(()->toast(fo?"Saved to Files":"The file couldn't be saved."));}).start();}
  }

  @Override public void onRequestPermissionsResult(int code,String[] p,int[] r){super.onRequestPermissionsResult(code,p,r);if(code==77)MailNotify.schedule(this,true);}

  // =============================================================================================================
  /** Mailboxes: iPhone's grouped list with counts. */
  static final class MailboxesPage extends MailPage implements MailStore.Listener {
    final BounceScroll scroll;final LinearLayout list;TextView large;TextView status;
    MailboxesPage(MailActivity a){
      super(a);scroll=new BounceScroll(a);scroll.setVerticalScrollBarEnabled(false);list=new LinearLayout(a);list.setOrientation(LinearLayout.VERTICAL);scroll.addView(list);
      chrome(scroll,scroll,true);title("");
      navRight.addView(MailViews.barIcon(a,"ellipsis.circle","More",this::more),new LinearLayout.LayoutParams(dp(44),dp(44)));
      status=Glint.text(a,"",12,430,MailViews.LABEL);status.setGravity(Gravity.CENTER);
      View left=new View(a);barRow.addView(left,new LinearLayout.LayoutParams(dp(44),dp(44)));barRow.addView(status,new LinearLayout.LayoutParams(0,-2,1));
      barRow.addView(MailViews.barIcon(a,"compose","New Message",()->a.compose(null,"New Message")),new LinearLayout.LayoutParams(dp(44),dp(44)));
      scroll.setOnScrollChangeListener((v,x,y,ox,oy)->{float t=Math.max(0,Math.min(1,(y-dp(30))/(float)dp(12)));navTitle.setAlpha(t);nav.material(Math.min(1,y/(float)dp(8)));bar.invalidate();nav.invalidate();});
      navTitle.setText("Mailboxes");navTitle.setAlpha(0);nav.material(0);
      store.listen(this);build();
    }
    @Override void insets(int top,int bottom){super.insets(top,bottom);list.setPadding(0,top+dp(NAV),0,bottom+dp(BAR)+dp(20));}
    @Override void onShown(){build();store.refreshCounts(null);}
    @Override void onRemoved(){store.unlisten(this);}
    @Override public void changed(String folder){if(getVisibility()==VISIBLE)build();}
    @Override void scrollToTop(){scroll.smoothScrollTo(0,0);}
    void more(){
      ArrayList<MailViews.Item> it=new ArrayList<>();boolean on=a.getSharedPreferences("mail",0).getBoolean("notify",true);
      it.add(new MailViews.Item(store.address(),"person.crop",null).off(true));
      it.add(new MailViews.Item("New Mail Notifications","bell",()->{boolean n=!on;a.getSharedPreferences("mail",0).edit().putBoolean("notify",n).apply();MailNotify.schedule(a,n);if(n&&a.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)a.requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},77);}).check(on));
      it.add(MailViews.Item.divider());
      it.add(new MailViews.Item("Sign Out of iCloud Mail","xmark.circle",()->MailViews.alert(a.overlay,"Sign Out of iCloud Mail?","Mail stored on this phone will be removed. Your iCloud account isn't changed.",new String[]{"Cancel","Sign Out"},1,0,i->{if(i==1){store.signOut();a.showOnboarding();}})).red());
      a.menu(navRight,it);
    }
    void build(){
      list.removeAllViews();
      large=Glint.text(a,"Mailboxes",34,700,MailViews.LABEL);large.setPadding(dp(16),dp(4),dp(16),dp(14));list.addView(large);
      LinearLayout g1=group(a);list.addView(g1);
      MailStore.Box inbox=store.boxes.get("INBOX");int vipUnread=0,flagged=0;
      for(MailStore.Msg m:store.list("INBOX")){if(!m.seen()&&store.isVip(m.fromAddr))vipUnread++;}
      HashSet<String> seen=new HashSet<>();for(ArrayList<MailStore.Msg> l:store.lists.values())for(MailStore.Msg m:l)if(m.flagged()&&seen.add(m.key()))flagged++;
      addRow(a,g1,row(a,"tray","Inbox",count(inbox==null?-1:inbox.unread),MailViews.BLUE,()->open(MailListPage.INBOX,"INBOX","Inbox"),true));
      addRow(a,g1,row(a,"star","VIP",vipUnread>0?String.valueOf(vipUnread):"",MailViews.BLUE,()->open(MailListPage.VIP,"INBOX","VIP"),true));
      addRow(a,g1,row(a,"flag","Flagged",flagged>0?String.valueOf(flagged):"",MailViews.ORANGE,()->open(MailListPage.FLAGGED,"INBOX","Flagged"),true));
      TextView acct=Glint.text(a,"iCloud",22,700,MailViews.LABEL);acct.setPadding(dp(20),dp(28),dp(16),dp(8));list.addView(acct);
      LinearLayout g2=group(a);list.addView(g2);
      for(MailStore.Box b:store.boxes.values()){String c=MailStore.DRAFTS.equals(b.role)||MailStore.SENT.equals(b.role)||MailStore.TRASH.equals(b.role)?(b.total>0&&MailStore.DRAFTS.equals(b.role)?String.valueOf(b.total):""):count(b.unread);
        int indent=b.role==null?Math.max(0,b.name.split("[/.]").length-1):0;
        View r=row(a,glyph(b.role),b.display,c,MailViews.BLUE,()->open(MailListPage.FOLDER,b.name,b.display),true);if(indent>0)r.setPadding(r.getPaddingLeft()+dp(16*indent),0,r.getPaddingRight(),0);addRow(a,g2,r);}
      long u=store.updated.getOrDefault("INBOX",0L);status.setText(store.syncing.contains("INBOX")?"Checking for Mail…":MailListPage.updatedText(u));
    }
    static String count(int n){return n>0?String.valueOf(n):"";}
    void open(int kind,String folder,String title){a.push(new MailListPage(a,kind,folder,title),null);}
    static String glyph(String role){if(role==null)return "folder";switch(role){case MailStore.INBOX:return "tray";case MailStore.DRAFTS:return "doc";case MailStore.SENT:return "paperplane";case MailStore.JUNK:return "junk";case MailStore.TRASH:return "trash";case MailStore.ARCHIVE:return "archive";default:return "folder";}}
    static LinearLayout group(MailActivity a){LinearLayout g=new LinearLayout(a);g.setOrientation(LinearLayout.VERTICAL);g.setBackground(MailViews.round(MailViews.ELEVATED,a.dp(11)));g.setClipToOutline(true);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.leftMargin=lp.rightMargin=a.dp(16);g.setLayoutParams(lp);return g;}
    static void addRow(MailActivity a,LinearLayout g,View row){if(g.getChildCount()>0){View sep=new View(a);sep.setBackgroundColor(MailViews.SEPARATOR);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,Math.max(1,Math.round(a.d*0.33f)));lp.leftMargin=a.dp(56);g.addView(sep,lp);}g.addView(row,new LinearLayout.LayoutParams(-1,a.dp(50)));}
    static View row(MailActivity a,String glyph,String label,String count,int tint,Runnable run,boolean chevron){
      LinearLayout r=new LinearLayout(a);r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(a.dp(16),0,a.dp(14),0);
      ImageView g=new ImageView(a);g.setImageDrawable(MailViews.icon(a,glyph,tint));r.addView(g,new LinearLayout.LayoutParams(a.dp(25),a.dp(25)));
      TextView t=Glint.text(a,label,17,430,MailViews.LABEL);t.setPadding(a.dp(15),0,0,0);t.setSingleLine();t.setEllipsize(TextUtils.TruncateAt.END);r.addView(t,new LinearLayout.LayoutParams(0,-2,1));
      if(!count.isEmpty()){TextView c=Glint.numerals(Glint.text(a,count,17,430,MailViews.LABEL2));c.setPadding(a.dp(8),0,a.dp(6),0);r.addView(c);}
      if(chevron){ImageView ch=new ImageView(a);MailViews.Icon ic=MailViews.icon(a,"chevron.right",MailViews.LABEL3);ic.weight=2.4f;ch.setImageDrawable(ic);r.addView(ch,new LinearLayout.LayoutParams(a.dp(13),a.dp(13)));}
      r.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x1FFFFFFF),null,new ColorDrawable(0xFFFFFFFF)));
      r.setOnClickListener(v->{if(run!=null)run.run();});r.setContentDescription(label+(count.isEmpty()?"":", "+count+" unread"));return r;
    }
  }

  // =============================================================================================================
  /** First run: sign in with an Apple app-specific password; verified by logging in before it is saved. */
  static final class Onboarding extends MailPage {
    EditText user,pass;TextView connect,error;ProgressBar spin;boolean busy;
    Onboarding(MailActivity a){
      super(a);BounceScroll scroll=new BounceScroll(a);scroll.setVerticalScrollBarEnabled(false);LinearLayout col=new LinearLayout(a);col.setOrientation(LinearLayout.VERTICAL);col.setPadding(dp(24),0,dp(24),dp(40));scroll.addView(col);
      content=scroll;addView(scroll,new LayoutParams(-1,-1));addView(dim,new LayoutParams(-1,-1));
      View icon=new View(a){final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);final MailViews.Icon env=new MailViews.Icon("envelope.fill",0xFFFFFFFF).cut(0xFF1E8BFF);
        @Override protected void onDraw(Canvas c){int w=getWidth();p.setShader(new LinearGradient(0,0,0,w,0xFF3EB4FF,0xFF1468F0,Shader.TileMode.CLAMP));c.drawPath(Squircle.path(new RectF(0,0,w,w),w*0.225f),p);int i=(int)(w*0.2f);env.cut(0xFF2A8EF8);env.setBounds(i,i,w-i,w-i);env.draw(c);}};
      LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(dp(76),dp(76));ip.gravity=Gravity.CENTER_HORIZONTAL;ip.topMargin=dp(70);col.addView(icon,ip);
      TextView title=Glint.text(a,"Mail",34,700,MailViews.LABEL);title.setGravity(Gravity.CENTER);title.setPadding(0,dp(18),0,dp(10));col.addView(title);
      TextView sub=Glint.text(a,"Sign in to iCloud Mail to read, sort and send your mail. Use an app-specific password from your Apple Account, not your Apple Account password. It stays encrypted on this phone.",15,430,MailViews.LABEL2);sub.setGravity(Gravity.CENTER);sub.setLineSpacing(0,1.18f);col.addView(sub);
      TextView link=Glint.text(a,"Create an app-specific password at account.apple.com",15,560,MailViews.BLUE);link.setGravity(Gravity.CENTER);link.setPadding(0,dp(12),0,dp(26));
      link.setOnClickListener(v->{try{a.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://account.apple.com/account/manage")));}catch(Exception e){a.toast("No browser is available.");}});MailViews.pressFade(link);col.addView(link);
      LinearLayout form=MailboxesPage.group(a);((LinearLayout.LayoutParams)form.getLayoutParams()).leftMargin=0;((LinearLayout.LayoutParams)form.getLayoutParams()).rightMargin=0;col.addView(form);
      user=field("Email","name@icloud.com",false);pass=field("Password","xxxx-xxxx-xxxx-xxxx",true);
      user.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);user.setAutofillHints(View.AUTOFILL_HINT_EMAIL_ADDRESS);
      pass.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);pass.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);pass.setImeOptions(EditorInfo.IME_ACTION_GO|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
      pass.setOnEditorActionListener((v,id,e)->{submit();return true;});
      form.addView(row("Email",user));form.addView(MailViews.hairline(a));form.addView(row("Password",pass));
      try{String saved=SecretStore.read(a,"icloud_user");if(!saved.isEmpty())user.setText(saved);}catch(Exception ignored){}
      error=Glint.text(a,"",14,430,MailViews.RED);error.setGravity(Gravity.CENTER);error.setPadding(0,dp(14),0,0);error.setVisibility(GONE);col.addView(error);
      FrameLayout btn=new FrameLayout(a);btn.setBackground(MailViews.round(MailViews.BLUE,dp(14)));
      connect=Glint.text(a,"Connect",17,620,0xFFFFFFFF);connect.setGravity(Gravity.CENTER);btn.addView(connect,new LayoutParams(-1,-1));
      spin=new ProgressBar(a);spin.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(0xFFFFFFFF));spin.setVisibility(GONE);btn.addView(spin,new LayoutParams(dp(24),dp(24),Gravity.CENTER));
      LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-1,dp(52));bp.topMargin=dp(22);col.addView(btn,bp);btn.setOnClickListener(v->submit());StudioMotion.press(btn,0.97f);
      TextView fine=Glint.text(a,"Mail connects directly to Apple over TLS: imap.mail.me.com and smtp.mail.me.com. Your mail is cached only on this phone and excluded from backups.",12,430,MailViews.LABEL3);fine.setGravity(Gravity.CENTER);fine.setPadding(dp(10),dp(18),dp(10),0);fine.setLineSpacing(0,1.15f);col.addView(fine);
    }
    @Override void insets(int top,int bottom){super.insets(top,bottom);content.setPadding(0,top,0,bottom+a.ime);}
    EditText field(String label,String hint,boolean secret){EditText e=new EditText(a);Glint.style(e,17,430,MailViews.LABEL);e.setHint(hint);e.setHintTextColor(MailViews.LABEL3);e.setBackground(null);e.setSingleLine();e.setPadding(0,0,0,0);
      e.setImeOptions(EditorInfo.IME_ACTION_NEXT|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);return e;}
    View row(String label,EditText e){LinearLayout r=new LinearLayout(a);r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(dp(16),0,dp(16),0);TextView l=Glint.text(a,label,17,430,MailViews.LABEL);r.addView(l,new LinearLayout.LayoutParams(dp(100),-2));r.addView(e,new LinearLayout.LayoutParams(0,-2,1));r.setMinimumHeight(dp(50));return r;}
    void submit(){
      if(busy)return;String u=user.getText().toString().trim(),p=pass.getText().toString().replace(" ","").trim();
      if(!u.contains("@")||p.isEmpty()){showError("Enter your iCloud email address and an app-specific password.");return;}
      busy=true;error.setVisibility(GONE);connect.setVisibility(INVISIBLE);spin.setVisibility(VISIBLE);a.hideKeyboard();
      store.verify(u,p,(ok,err)->{busy=false;connect.setVisibility(VISIBLE);spin.setVisibility(GONE);
        if(!ok){showError(err==null?"Couldn't sign in.":err);Haptics.compose(a,new int[]{android.os.VibrationEffect.Composition.PRIMITIVE_CLICK,android.os.VibrationEffect.Composition.PRIMITIVE_CLICK},new float[]{0.6f,0.6f},new int[]{0,70});return;}
        try{store.signIn(u,p);}catch(Exception e){showError("Your password couldn't be stored securely on this phone.");return;}
        pass.setText("");Haptics.confirm(this);a.showMail();store.refresh("INBOX",store::markNotifiedBaseline);});
    }
    void showError(String s){error.setText(s);error.setVisibility(VISIBLE);if(StudioMotion.enabled(a)){error.setTranslationX(dp(12));Spring.on(error,Spring.X).tune(new float[]{0.3f,0.3f}).to(0);}}
  }
}
