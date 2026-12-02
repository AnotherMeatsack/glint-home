package dev.glint.launcher;

import android.content.Intent;
import android.graphics.*;
import android.net.Uri;
import android.text.TextUtils;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.*;

/**
 * A message (and its thread): header with expandable recipients, the body in a locked-down WebView (no JavaScript, no
 * file or content access, remote content blocked until asked for), attachments, and iPhone's bottom toolbar.
 */
final class MailMessagePage extends MailPage implements MailStore.Listener {
  MailStore.Msg msg;final MailListPage from;final BounceScroll scroll;LinearLayout col;ImageView flagBtn,upBtn,downBtn;boolean expanded;
  final ArrayList<WebView> webs=new ArrayList<>();boolean removed;static final HashSet<String> remoteAllowed=new HashSet<>();

  MailMessagePage(MailActivity a,MailStore.Msg m,MailListPage from){
    super(a);msg=m;this.from=from;
    scroll=new BounceScroll(a);scroll.setVerticalScrollBarEnabled(false);scroll.setFillViewport(true);
    chrome(scroll,scroll,true);
    navLeft.addView(back(from==null?"Inbox":from.name));
    upBtn=MailViews.barIcon(a,"chevron.up","Previous message",()->step(-1));downBtn=MailViews.barIcon(a,"chevron.down","Next message",()->step(1));
    navRight.addView(upBtn,new LinearLayout.LayoutParams(dp(42),dp(44)));navRight.addView(downBtn,new LinearLayout.LayoutParams(dp(42),dp(44)));
    nav.material(0);
    scroll.setOnScrollChangeListener((v,x,y,ox,oy)->{nav.material(y/(float)dp(6));nav.invalidate();bar.invalidate();});
    flagBtn=tool("flag","Flag",()->{boolean on=!msg.flagged();store.setFlag(Collections.singletonList(msg),MailStore.FLAGGED,on);Haptics.tick(this);updateTools();});
    tool("folder","Move",()->a.moveSheet(Collections.singletonList(msg),()->a.pop()));
    tool(MailStore.TRASH.equals(store.role(msg.folder))?"trash":"trash","Trash",this::trash);
    ImageView reply=tool("reply","Reply",null);reply.setOnClickListener(v->replyMenu(v));
    tool("compose","New Message",()->a.compose(null,"New Message"));
    store.listen(this);
    show(m,0);
  }
  ImageView tool(String glyph,String label,Runnable run){ImageView v=MailViews.barIcon(a,glyph,label,run);if(barRow.getChildCount()>0)barRow.addView(new View(a),new LinearLayout.LayoutParams(0,1,1));barRow.addView(v,new LinearLayout.LayoutParams(dp(44),dp(44)));return v;}
  @Override void insets(int top,int bottom){super.insets(top,bottom);if(col!=null)col.setPadding(0,top+dp(NAV)+dp(6),0,bottom+dp(BAR)+dp(24));}
  @Override boolean swipeAnywhere(){return true;}
  @Override void scrollToTop(){scroll.smoothScrollTo(0,0);}
  @Override Rect collapseTarget(){return from!=null&&expanded?from.rectFor(msg):null;}
  @Override void onRemoved(){removed=true;store.unlisten(this);for(WebView w:webs){try{w.stopLoading();w.destroy();}catch(Exception ignored){}}webs.clear();}
  @Override public void changed(String f){updateTools();}
  @Override void reveal(float t){super.reveal(t);if(revealFrom!=null&&t<0.999f)expanded=true;}

  void updateTools(){flagBtn.setImageDrawable(MailViews.icon(a,msg.flagged()?"flag.fill":"flag",msg.flagged()?MailViews.ORANGE:MailViews.BLUE));
    ArrayList<MailStore.Msg> rows=siblings();int i=indexIn(rows);upBtn.setEnabled(i>0);upBtn.setAlpha(i>0?1:0.3f);downBtn.setEnabled(i>=0&&i<rows.size()-1);downBtn.setAlpha(i>=0&&i<rows.size()-1?1:0.3f);}
  ArrayList<MailStore.Msg> siblings(){ArrayList<MailStore.Msg> out=new ArrayList<>();if(from==null)return out;for(MailListPage.Entry e:from.entries)if(e.type==MailListPage.T_ROW&&!e.ghost)out.add(e.m);return out;}
  int indexIn(ArrayList<MailStore.Msg> rows){for(int i=0;i<rows.size();i++)if(rows.get(i).key().equals(msg.key()))return i;return -1;}
  void step(int dir){ArrayList<MailStore.Msg> rows=siblings();int i=indexIn(rows)+dir;if(i<0||i>=rows.size())return;Haptics.tick(this);show(rows.get(i),dir);}

  void trash(){
    MailStore.Msg m=msg;boolean purge=MailStore.TRASH.equals(store.role(m.folder));Haptics.confirm(this);
    a.pop();postDelayed(()->store.move(Collections.singletonList(m),MailStore.TRASH),purge?120:260);
  }
  void replyMenu(View anchor){a.menu(anchor,a.replyItems(msg,null));}

  // ---------------------------------------------------------------------------------------------------------------
  void show(MailStore.Msg m,int dir){
    msg=m;LinearLayout old=col;
    col=new LinearLayout(a);col.setOrientation(LinearLayout.VERTICAL);col.setPadding(0,insetTop+dp(NAV)+dp(6),0,insetBottom+dp(BAR)+dp(24));
    for(WebView w:webs){try{w.destroy();}catch(Exception ignored){}}webs.clear();
    ArrayList<MailStore.Msg> thread=thread(m);
    TextView subject=Glint.text(a,m.subjectOrEmpty(),22,700,MailViews.LABEL);subject.setPadding(dp(16),dp(6),dp(16),thread.size()>1?dp(2):dp(12));subject.setTextIsSelectable(true);col.addView(subject);
    if(thread.size()>1){TextView n=Glint.text(a,thread.size()+" Messages",13,560,MailViews.LABEL2);n.setPadding(dp(16),0,dp(16),dp(10));col.addView(n);}
    for(int i=0;i<thread.size();i++){MailStore.Msg t=thread.get(i);boolean open=t.key().equals(m.key())||(i==0&&!containsKey(thread,m));
      if(i>0||thread.size()>1)col.addView(MailViews.hairline(a));col.addView(open?expandedCard(t):collapsedCard(t));}
    scroll.removeAllViews();scroll.addView(col);scroll.scrollTo(0,0);
    if(dir!=0&&StudioMotion.enabled(a)){col.setTranslationY(dir*dp(60));col.setAlpha(0);Spring.on(col,Spring.Y).tune(new float[]{0.36f,0.92f}).to(0);Spring.on(col,Spring.ALPHA).tune(new float[]{0.28f,1f}).to(1);}
    if(!m.seen())store.setFlag(Collections.singletonList(m),MailStore.SEEN,true);
    MailNotify.cancel(a,m.uid);
    updateTools();
  }
  static boolean containsKey(ArrayList<MailStore.Msg> l,MailStore.Msg m){for(MailStore.Msg x:l)if(x.key().equals(m.key()))return true;return false;}

  /** The conversation: linked by Message-ID/In-Reply-To/References across cached mailboxes, newest first. */
  ArrayList<MailStore.Msg> thread(MailStore.Msg m){
    ArrayList<MailStore.Msg> pool=new ArrayList<>();store.list(store.folder(MailStore.SENT));
    for(ArrayList<MailStore.Msg> l:store.lists.values())pool.addAll(l);
    LinkedHashMap<String,MailStore.Msg> found=new LinkedHashMap<>();found.put(m.key(),m);
    HashSet<String> ids=new HashSet<>();addIds(ids,m);
    if(!ids.isEmpty())for(int pass=0;pass<3;pass++){boolean grew=false;
      for(MailStore.Msg x:pool){if(found.containsKey(x.key()))continue;boolean linked=(!x.mid.isEmpty()&&ids.contains(x.mid))||ids.contains(x.irt);if(!linked)for(String r:x.refs.split("\\s+"))if(!r.isEmpty()&&ids.contains(r)){linked=true;break;}
        if(linked){found.put(x.key(),x);addIds(ids,x);grew=true;}}
      if(!grew)break;}
    ArrayList<MailStore.Msg> out=new ArrayList<>();HashSet<String> mids=new HashSet<>();
    for(MailStore.Msg x:found.values()){if(!x.mid.isEmpty()&&!mids.add(x.mid)&&!x.key().equals(m.key()))continue;if(x!=m&&MailStore.TRASH.equals(store.role(x.folder)))continue;out.add(x);}
    Collections.sort(out,(p,q)->Long.compare(q.date,p.date));if(out.size()>25)out=new ArrayList<>(out.subList(0,25));if(!containsKey(out,m))out.add(0,m);
    return out;
  }
  static void addIds(HashSet<String> ids,MailStore.Msg m){if(!m.mid.isEmpty())ids.add(m.mid);if(!m.irt.isEmpty())ids.add(m.irt);for(String r:m.refs.split("\\s+"))if(!r.isEmpty())ids.add(r);}

  // ---------------------------------------------------------------------------------------------------------------
  View collapsedCard(MailStore.Msg m){
    LinearLayout c=new LinearLayout(a);c.setPadding(dp(16),dp(12),dp(16),dp(12));
    c.addView(MailViews.avatarView(a,m.fromName,m.fromAddr,32),new LinearLayout.LayoutParams(dp(32),dp(32)));
    LinearLayout w=new LinearLayout(a);w.setOrientation(LinearLayout.VERTICAL);w.setPadding(dp(11),0,0,0);
    LinearLayout l1=new LinearLayout(a);TextView s=Glint.text(a,m.sender(),15.5f,620,MailViews.LABEL);s.setSingleLine();s.setEllipsize(TextUtils.TruncateAt.END);l1.addView(s,new LinearLayout.LayoutParams(0,-2,1));l1.addView(Glint.text(a,MailRow.when(m.date),14,430,MailViews.LABEL2));w.addView(l1);
    TextView p=Glint.text(a,m.preview,14.5f,430,MailViews.LABEL2);p.setMaxLines(2);p.setEllipsize(TextUtils.TruncateAt.END);p.setPadding(0,dp(3),0,0);w.addView(p);
    c.addView(w,new LinearLayout.LayoutParams(0,-2,1));
    c.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x1AFFFFFF),null,new android.graphics.drawable.ColorDrawable(0xFFFFFFFF)));
    c.setOnClickListener(v->{int i=col.indexOfChild(c);if(i<0)return;View e=expandedCard(m);col.removeViewAt(i);col.addView(e,i);if(StudioMotion.enabled(a)){e.setAlpha(0);Spring.on(e,Spring.ALPHA).tune(Spring.SNAPPY).to(1);}if(!m.seen())store.setFlag(Collections.singletonList(m),MailStore.SEEN,true);});
    return c;
  }
  View expandedCard(MailStore.Msg m){
    LinearLayout card=new LinearLayout(a);card.setOrientation(LinearLayout.VERTICAL);
    LinearLayout head=new LinearLayout(a);head.setPadding(dp(16),dp(8),dp(16),dp(10));
    head.addView(MailViews.avatarView(a,m.fromName,m.fromAddr,42),new LinearLayout.LayoutParams(dp(42),dp(42)));
    LinearLayout w=new LinearLayout(a);w.setOrientation(LinearLayout.VERTICAL);w.setPadding(dp(12),0,0,0);
    LinearLayout l1=new LinearLayout(a);l1.setGravity(Gravity.CENTER_VERTICAL);
    TextView s=Glint.text(a,m.sender(),17,640,MailViews.LABEL);s.setSingleLine();s.setEllipsize(TextUtils.TruncateAt.END);l1.addView(s,new LinearLayout.LayoutParams(0,-2,1));
    if(store.isVip(m.fromAddr)){ImageView st=new ImageView(a);st.setImageDrawable(MailViews.icon(a,"star.fill",MailViews.BLUE));l1.addView(st,new LinearLayout.LayoutParams(dp(14),dp(14)));}
    TextView dt=Glint.text(a," "+MailRow.when(m.date),15,430,MailViews.LABEL2);l1.addView(dt);w.addView(l1);
    LinearLayout l2=new LinearLayout(a);l2.setGravity(Gravity.CENTER_VERTICAL);
    TextView to=Glint.text(a,"To: "+names(m.to)+(m.cc.isEmpty()?"":", Cc: "+names(m.cc)),15,430,MailViews.LABEL2);to.setSingleLine();to.setEllipsize(TextUtils.TruncateAt.END);l2.addView(to,new LinearLayout.LayoutParams(0,-2,1));
    TextView det=Glint.text(a,"Details",15,430,MailViews.BLUE);det.setPadding(dp(8),dp(4),0,dp(4));l2.addView(det);w.addView(l2);
    LinearLayout details=new LinearLayout(a);details.setOrientation(LinearLayout.VERTICAL);details.setVisibility(GONE);details.setPadding(0,dp(6),0,0);
    detail(details,"From",m.fromName.isEmpty()?m.fromAddr:m.fromName+" <"+m.fromAddr+">");if(!m.replyTo.isEmpty())detail(details,"Reply-To",m.replyTo);
    detail(details,"To",m.to.isEmpty()?"—":m.to);if(!m.cc.isEmpty())detail(details,"Cc",m.cc);detail(details,"Date",longDate(m.date));
    LinearLayout actions=new LinearLayout(a);actions.setPadding(0,dp(6),0,0);
    TextView vip=Glint.text(a,store.isVip(m.fromAddr)?"Remove from VIP":"Add to VIP",14,560,MailViews.BLUE);vip.setPadding(0,dp(4),dp(16),dp(4));vip.setOnClickListener(v->{store.setVip(m.fromAddr,!store.isVip(m.fromAddr));((TextView)v).setText(store.isVip(m.fromAddr)?"Remove from VIP":"Add to VIP");Haptics.tick(v);});MailViews.pressFade(vip);actions.addView(vip);
    TextView cat=Glint.text(a,"Categorize Sender",14,560,MailViews.BLUE);cat.setPadding(0,dp(4),0,dp(4));cat.setOnClickListener(v->a.categorize(m));MailViews.pressFade(cat);if("INBOX".equals(m.folder))actions.addView(cat);
    details.addView(actions);
    w.addView(details);
    det.setOnClickListener(v->{boolean show=details.getVisibility()!=VISIBLE;details.setVisibility(show?VISIBLE:GONE);det.setText(show?"Hide":"Details");to.setVisibility(show?GONE:VISIBLE);if(show&&StudioMotion.enabled(a)){details.setAlpha(0);Spring.on(details,Spring.ALPHA).tune(Spring.SNAPPY).to(1);}});
    head.addView(w,new LinearLayout.LayoutParams(0,-2,1));card.addView(head);
    // Mailing list: iPhone's unsubscribe banner.
    String unsub=unsubscribeTarget(m.unsub);
    if(unsub!=null&&!MailStore.SENT.equals(store.role(m.folder))){LinearLayout b=banner("This message is from a mailing list.","Unsubscribe",()->unsubscribe(m,unsub));card.addView(b);}
    FrameLayout bodyHost=new FrameLayout(a);bodyHost.setMinimumHeight(dp(120));
    ProgressBar spin=new ProgressBar(a);spin.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(0xFF9A9AA0));bodyHost.addView(spin,new FrameLayout.LayoutParams(dp(26),dp(26),Gravity.CENTER_HORIZONTAL|Gravity.TOP));((FrameLayout.LayoutParams)spin.getLayoutParams()).topMargin=dp(30);
    card.addView(bodyHost,new LinearLayout.LayoutParams(-1,-2));
    LinearLayout atts=new LinearLayout(a);atts.setOrientation(LinearLayout.VERTICAL);atts.setPadding(dp(16),0,dp(16),dp(8));card.addView(atts);
    load(m,bodyHost,spin,atts,card);
    return card;
  }
  void detail(LinearLayout parent,String label,String value){LinearLayout r=new LinearLayout(a);r.setPadding(0,dp(2),0,dp(2));TextView l=Glint.text(a,label,14,560,MailViews.LABEL2);r.addView(l,new LinearLayout.LayoutParams(dp(68),-2));TextView v=Glint.text(a,value,14,430,MailViews.LABEL);v.setTextIsSelectable(true);r.addView(v,new LinearLayout.LayoutParams(0,-2,1));parent.addView(r);}
  String names(String list){ArrayList<String[]> l=MailStore.addresses(list);if(l.isEmpty())return "—";String me=store.address().toLowerCase(Locale.ROOT);StringBuilder b=new StringBuilder();int n=0;
    for(String[] x:l){if(n==3){b.append(" & ").append(l.size()-3).append(" more");break;}if(b.length()>0)b.append(", ");b.append(x[1].equals(me)?"Me":x[0].isEmpty()?x[1]:x[0]);n++;}return b.toString();}
  static String longDate(long t){Calendar c=Calendar.getInstance();c.setTimeInMillis(t);String day=MailRow.when(t);boolean today=day.contains(":");
    if(today)return "Today at "+new SimpleDateFormat("h:mm a",Locale.getDefault()).format(new Date(t));if(day.equals("Yesterday"))return "Yesterday at "+new SimpleDateFormat("h:mm a",Locale.getDefault()).format(new Date(t));
    return new SimpleDateFormat("MMMM d, yyyy 'at' h:mm a",Locale.getDefault()).format(new Date(t));}
  LinearLayout banner(String text,String button,Runnable run){
    LinearLayout b=new LinearLayout(a);b.setGravity(Gravity.CENTER_VERTICAL);b.setBackground(MailViews.round(MailViews.ELEVATED,dp(12)));b.setPadding(dp(14),dp(10),dp(10),dp(10));
    TextView t=Glint.text(a,text,14,430,MailViews.LABEL2);b.addView(t,new LinearLayout.LayoutParams(0,-2,1));
    TextView btn=Glint.text(a,button,14,620,MailViews.BLUE);btn.setPadding(dp(10),dp(6),dp(6),dp(6));btn.setOnClickListener(v->run.run());MailViews.pressFade(btn);b.addView(btn);
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.leftMargin=lp.rightMargin=dp(16);lp.bottomMargin=dp(10);b.setLayoutParams(lp);return b;
  }
  static String unsubscribeTarget(String header){
    if(header==null||header.isEmpty())return null;String https=null,mailto=null;
    java.util.regex.Matcher mt=java.util.regex.Pattern.compile("<([^>]+)>").matcher(header);while(mt.find()){String u=mt.group(1).trim();if(u.startsWith("https://")&&https==null)https=u;else if(u.toLowerCase(Locale.ROOT).startsWith("mailto:")&&mailto==null)mailto=u;}
    return https!=null?https:mailto;
  }
  void unsubscribe(MailStore.Msg m,String target){
    MailViews.alert(a.overlay,"Unsubscribe?",target.startsWith("https://")?"The sender's unsubscribe page will open in your browser.":"A message asking to unsubscribe will be prepared for you to send.",new String[]{"Cancel","Unsubscribe"},-1,1,i->{if(i!=1)return;
      if(target.startsWith("https://")){try{a.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(target)));}catch(Exception e){a.toast("No browser is available.");}}
      else{Uri u=Uri.parse(target);MailStore.Draft d=new MailStore.Draft();String ssp=u.getSchemeSpecificPart();int q=ssp.indexOf('?');d.to=q<0?ssp:ssp.substring(0,q);String subj=u.isHierarchical()?null:null;
        try{Uri x=Uri.parse("mailto://x/?"+(q<0?"":ssp.substring(q+1)));subj=x.getQueryParameter("subject");String body=x.getQueryParameter("body");if(body!=null)d.body=body;}catch(Exception ignored){}
        d.subject=subj==null?"Unsubscribe":subj;a.compose(d,"Unsubscribe");}});
  }

  void load(MailStore.Msg m,FrameLayout host,ProgressBar spin,LinearLayout atts,LinearLayout card){
    store.body(m,(b,err)->{
      if(removed)return;
      spin.setVisibility(GONE);
      if(b==null){TextView t=Glint.text(a,err==null?"This message couldn't be loaded.":err,15,430,MailViews.LABEL2);t.setGravity(Gravity.CENTER);t.setPadding(dp(24),dp(24),dp(24),dp(8));host.addView(t);
        TextView again=Glint.text(a,"Try Again",15,620,MailViews.BLUE);again.setGravity(Gravity.CENTER);again.setPadding(0,dp(56),0,dp(10));again.setOnClickListener(v->{host.removeAllViews();host.addView(spin);spin.setVisibility(VISIBLE);load(m,host,spin,atts,card);});host.addView(again,new FrameLayout.LayoutParams(-1,-2));return;}
      boolean allow=remoteAllowed.contains(m.key());
      if(b.remote&&!allow){LinearLayout bar=banner("Remote content in this message is blocked to protect your privacy.","Load",null);
        int idx=card.indexOfChild(host);card.addView(bar,idx);
        ((TextView)bar.getChildAt(1)).setOnClickListener(v->{remoteAllowed.add(m.key());card.removeView(bar);WebView w=(WebView)host.getTag();if(w!=null){w.getSettings().setBlockNetworkLoads(false);w.getSettings().setBlockNetworkImage(false);w.setTag(Boolean.TRUE);loadHtml(w,b);}});}
      WebView w=web(b,allow);host.setTag(w);host.addView(w,new FrameLayout.LayoutParams(-1,-2));
      if(StudioMotion.enabled(a)){w.setAlpha(0);Spring.on(w,Spring.ALPHA).tune(Spring.GENTLE).to(1);}
      for(MailStore.Att at:b.atts)atts.addView(attachment(m,at));
    });
  }

  WebView web(MailStore.Body b,boolean remote){
    WebView w=new WebView(a);webs.add(w);
    WebSettings s=w.getSettings();
    s.setJavaScriptEnabled(false);s.setAllowFileAccess(false);s.setAllowContentAccess(false);s.setDomStorageEnabled(false);s.setGeolocationEnabled(false);
    s.setSupportMultipleWindows(false);s.setJavaScriptCanOpenWindowsAutomatically(false);s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
    s.setBlockNetworkLoads(!remote);s.setBlockNetworkImage(!remote);s.setLoadsImagesAutomatically(true);
    s.setUseWideViewPort(true);s.setLoadWithOverviewMode(true);s.setSupportZoom(false);s.setBuiltInZoomControls(false);s.setDisplayZoomControls(false);s.setTextZoom(100);s.setDefaultTextEncodingName("utf-8");
    s.setCacheMode(WebSettings.LOAD_NO_CACHE);s.setSafeBrowsingEnabled(true);
    if(android.os.Build.VERSION.SDK_INT>=33){try{s.setAlgorithmicDarkeningAllowed(!b.simple);}catch(Throwable ignored){}}
    try{CookieManager.getInstance().setAcceptThirdPartyCookies(w,false);}catch(Exception ignored){}
    w.setBackgroundColor(b.simple||android.os.Build.VERSION.SDK_INT>=33?MailViews.BG:0xFFFFFFFF);
    w.setVerticalScrollBarEnabled(false);w.setHorizontalScrollBarEnabled(false);w.setOverScrollMode(View.OVER_SCROLL_NEVER);w.setLongClickable(true);
    w.setWebViewClient(new WebViewClient(){
      @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){openLink(r.getUrl());return true;}
      @Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest r){
        String sch=r.getUrl().getScheme();boolean allowed=Boolean.TRUE.equals(v.getTag());
        if(sch!=null&&(sch.equals("http")||sch.equals("https"))&&!allowed)return new WebResourceResponse("text/plain","utf-8",new java.io.ByteArrayInputStream(new byte[0]));
        if(sch!=null&&(sch.equals("file")||sch.equals("content")))return new WebResourceResponse("text/plain","utf-8",new java.io.ByteArrayInputStream(new byte[0]));
        return null;}
    });
    w.setTag(remote?Boolean.TRUE:Boolean.FALSE);
    loadHtml(w,b);return w;
  }
  void loadHtml(WebView w,MailStore.Body b){
    String css="html,body{margin:0;padding:0;-webkit-text-size-adjust:100%;overflow-wrap:anywhere;word-wrap:break-word}"
      +"body{font:17px/1.45 sans-serif;padding:2px 16px 20px}img{max-width:100%;height:auto}table{max-width:100%}pre{white-space:pre-wrap}"
      +"blockquote[type=cite]{margin:10px 0 10px 2px;padding:0 0 0 12px;border-left:2px solid #0A84FF}blockquote[type=cite] blockquote[type=cite]{border-left-color:#30D158}"
      +(b.simple?"body{color:#F2F2F7;background:#0A0A0C}body *{background-color:transparent!important;color:inherit!important;border-color:#3a3a3c!important}a,a *{color:#0A84FF!important}blockquote[type=cite]{color:#A1A1A8!important}":"");
    String head="<meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"><style>"+css+"</style>";
    String html=b.html;String lower=html.length()>4000?html.substring(0,4000).toLowerCase(Locale.ROOT):html.toLowerCase(Locale.ROOT);int hi=lower.indexOf("<head");
    String doc;if(hi>=0){int close=html.indexOf('>',hi);doc=close<0?head+html:html.substring(0,close+1)+head+html.substring(close+1);}
    else doc="<!doctype html><html><head>"+head+"</head><body>"+html+"</body></html>";
    w.loadDataWithBaseURL("about:blank",doc,"text/html","utf-8",null);
  }
  void openLink(Uri u){
    String sch=u.getScheme()==null?"":u.getScheme().toLowerCase(Locale.ROOT);
    if(sch.equals("mailto")){MailStore.Draft d=new MailStore.Draft();String ssp=u.getSchemeSpecificPart();int q=ssp.indexOf('?');d.to=q<0?ssp:ssp.substring(0,q);
      try{Uri x=Uri.parse("mailto://x/?"+(q<0?"":ssp.substring(q+1)));String sub=x.getQueryParameter("subject"),body=x.getQueryParameter("body"),cc=x.getQueryParameter("cc");if(sub!=null)d.subject=sub;if(body!=null)d.body=body;if(cc!=null)d.cc=cc;}catch(Exception ignored){}
      a.compose(d,"New Message");return;}
    if(sch.equals("http")||sch.equals("https")||sch.equals("tel")||sch.equals("sms")||sch.equals("geo")){try{a.startActivity(new Intent(Intent.ACTION_VIEW,u).addCategory(Intent.CATEGORY_BROWSABLE));}catch(Exception e){a.toast("No app can open this link.");}}
  }

  View attachment(MailStore.Msg m,MailStore.Att at){
    LinearLayout r=new LinearLayout(a);r.setGravity(Gravity.CENTER_VERTICAL);r.setBackground(MailViews.round(MailViews.ELEVATED,dp(12)));r.setPadding(dp(12),dp(10),dp(12),dp(10));
    String g=at.mime.startsWith("image/")?"photo":"doc";ImageView ic=new ImageView(a);ic.setImageDrawable(MailViews.icon(a,g,MailViews.BLUE));r.addView(ic,new LinearLayout.LayoutParams(dp(28),dp(28)));
    LinearLayout w=new LinearLayout(a);w.setOrientation(LinearLayout.VERTICAL);w.setPadding(dp(12),0,0,0);
    TextView n=Glint.text(a,at.name,15,560,MailViews.LABEL);n.setSingleLine();n.setEllipsize(TextUtils.TruncateAt.MIDDLE);w.addView(n);
    TextView sz=Glint.text(a,size(at.size),13,430,MailViews.LABEL2);w.addView(sz);r.addView(w,new LinearLayout.LayoutParams(0,-2,1));
    ImageView dl=new ImageView(a);dl.setImageDrawable(MailViews.icon(a,"download",MailViews.BLUE));r.addView(dl,new LinearLayout.LayoutParams(dp(24),dp(24)));
    ProgressBar pb=new ProgressBar(a);pb.setVisibility(GONE);r.addView(pb,new LinearLayout.LayoutParams(dp(22),dp(22)));
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(8);r.setLayoutParams(lp);
    Runnable get=()->{};
    r.setOnClickListener(v->fetch(m,at,dl,pb,false));
    r.setOnLongClickListener(v->{Haptics.pick(v);ArrayList<MailViews.Item> it=new ArrayList<>();it.add(new MailViews.Item("Open","eye",()->fetch(m,at,dl,pb,false)));it.add(new MailViews.Item("Save to Files","download",()->fetch(m,at,dl,pb,true)));a.menu(v,it);return true;});
    r.setContentDescription("Attachment "+at.name+", "+size(at.size));StudioMotion.press(r,0.98f);
    return r;
  }
  void fetch(MailStore.Msg m,MailStore.Att at,View dl,ProgressBar pb,boolean save){
    dl.setVisibility(GONE);pb.setVisibility(VISIBLE);
    store.attachment(m,at,(f,err)->{dl.setVisibility(VISIBLE);pb.setVisibility(GONE);
      if(f==null){a.alert("Can't Download Attachment",err==null?"Try again later.":err);return;}
      if(save){a.saveFile(f,at.name,at.mime);return;}
      Uri u=MailFiles.uri(a,f);Intent i=new Intent(Intent.ACTION_VIEW).setDataAndType(u,at.mime==null||at.mime.isEmpty()?"application/octet-stream":at.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
      try{a.startActivity(Intent.createChooser(i,at.name).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));}catch(Exception e){a.saveFile(f,at.name,at.mime);}
    });
  }
  static String size(long b){if(b<=0)return "Attachment";if(b<1024)return b+" bytes";if(b<1024*1024)return Math.round(b/1024f)+" KB";return String.format(Locale.US,"%.1f MB",b/1048576f);}
}
