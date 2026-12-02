package dev.glint.launcher;

import android.graphics.*;
import android.text.*;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.util.*;

/**
 * A mailbox: iPhone's large collapsing title, pull-down search, iOS 18 category pills with sender digests, swipe actions,
 * long-press preview, multi-select and a blurred toolbar with the update status.
 */
final class MailListPage extends MailPage implements MailStore.Listener,MailScroller.Adapter,MailScroller.Callbacks,MailRow.Host {
  static final int INBOX=0,VIP=1,FLAGGED=2,FOLDER=3,DIGEST=4;
  static final int T_HEADER=0,T_ROW=1,T_DIGEST=2,T_FOOTER=3,T_EMPTY=4;
  static final class Entry{int type;MailStore.Msg m;MailDigest g;long id;float hf=1;boolean ghost;Spring sp;}

  final int kind;final String folder,name;String digestKey;int digestCategory;
  int category;boolean categoriesOn,unreadOnly,editing,searching,noMore,loadingOlder,serverSearching;String query="";ArrayList<MailStore.Msg> serverHits;long lastOlder;
  final MailScroller list;final Header header;final MailRow.Style style;
  ArrayList<Entry> entries=new ArrayList<>();final HashSet<String> selected=new HashSet<>();
  float editP;final Spring editSpring,slide,titleSpring;boolean smallTitle;
  TextView status1,status2;ImageView filterBtn;LinearLayout normalBar,editBar;View backBtn,moreBtn;TextView doneBtn,selectAllBtn;
  final android.content.SharedPreferences prefs;

  MailListPage(MailActivity a,int kind,String folder,String name){
    super(a);this.kind=kind;this.folder=folder;this.name=name;prefs=a.getSharedPreferences("mail",0);style=new MailRow.Style(a);
    categoriesOn=kind==INBOX&&prefs.getBoolean("categories",true);category=kind==INBOX?prefs.getInt("category",0):0;
    list=new MailScroller(a);list.cb=this;list.setBackgroundColor(MailViews.BG);
    header=new Header();
    chrome(list,list,true);
    backBtn=back(kind==DIGEST?"Inbox":"Mailboxes");navLeft.addView(backBtn);
    moreBtn=MailViews.barIcon(a,"ellipsis.circle","More",this::more);navRight.addView(moreBtn,new LinearLayout.LayoutParams(dp(44),dp(44)));
    selectAllBtn=MailViews.barButton(a,"Select All",false,this::selectAll);selectAllBtn.setVisibility(GONE);navLeft.addView(selectAllBtn);
    doneBtn=MailViews.barButton(a,"Done",true,()->setEditing(false));doneBtn.setVisibility(GONE);navRight.addView(doneBtn);
    title(name);navTitle.setAlpha(0);nav.material(0);
    titleSpring=new Spring(navTitle,0,v->navTitle.setAlpha(Math.max(0,Math.min(1,v))),0.002f).tune(new float[]{0.22f,1f});
    // Toolbar: filter · status · compose, or Mark · Move · Trash while selecting.
    normalBar=new LinearLayout(a);normalBar.setGravity(Gravity.CENTER_VERTICAL);
    filterBtn=MailViews.barIcon(a,"filter","Filter unread",this::toggleFilter);normalBar.addView(filterBtn,new LinearLayout.LayoutParams(dp(44),dp(44)));
    LinearLayout st=new LinearLayout(a);st.setOrientation(LinearLayout.VERTICAL);st.setGravity(Gravity.CENTER);
    status1=Glint.text(a,"",12.5f,560,MailViews.LABEL);status1.setGravity(Gravity.CENTER);status1.setSingleLine();status2=Glint.text(a,"",11,430,MailViews.LABEL2);status2.setGravity(Gravity.CENTER);status2.setSingleLine();
    st.addView(status1);st.addView(status2);st.setOnClickListener(v->statusTap());normalBar.addView(st,new LinearLayout.LayoutParams(0,-1,1));
    normalBar.addView(MailViews.barIcon(a,"compose","New Message",()->a.compose(null,"New Message")),new LinearLayout.LayoutParams(dp(44),dp(44)));
    editBar=new LinearLayout(a);editBar.setGravity(Gravity.CENTER_VERTICAL);editBar.setVisibility(GONE);
    TextView mark=MailViews.barButton(a,"Mark",false,null);mark.setOnClickListener(v->markSelected(mark));editBar.addView(mark);
    editBar.addView(new View(a),new LinearLayout.LayoutParams(0,1,1));
    editBar.addView(MailViews.barButton(a,"Move",false,()->{ArrayList<MailStore.Msg> s=selection();if(!s.isEmpty())a.moveSheet(s,()->setEditing(false));}));
    editBar.addView(new View(a),new LinearLayout.LayoutParams(0,1,1));
    editBar.addView(MailViews.barButton(a,MailStore.TRASH.equals(store.role(folder))?"Delete":"Trash",false,()->{ArrayList<MailStore.Msg> s=selection();if(s.isEmpty())return;store.move(s,MailStore.TRASH);Haptics.confirm(this);setEditing(false);}));
    barRow.addView(normalBar,new LinearLayout.LayoutParams(-1,-1));barRow.addView(editBar,new LinearLayout.LayoutParams(-1,-1));
    editSpring=new Spring(this,0,v->{editP=v;for(int i=0;i<list.getChildCount();i++)list.getChildAt(i).invalidate();},0.002f).tune(new float[]{0.38f,1f});
    slide=new Spring(list,0,v->{float w=Math.max(1,list.getWidth());list.rows(v,1-Math.min(1,Math.abs(v)/(w*0.45f))*0.85f);},0.5f).tune(new float[]{0.3f,1f});
    list.revealEnabled=true;list.revealH=header.searchH;
    store.listen(this);
    rebuild(true);list.setAdapter(this);
    if(!store.updated.containsKey(refreshFolder()))post(()->refresh(false));
  }
  String refreshFolder(){return kind==FOLDER?folder:"INBOX";}
  boolean sentLike(){String r=store.role(folder);return kind==FOLDER&&(MailStore.SENT.equals(r)||MailStore.DRAFTS.equals(r));}
  boolean cats(){return categoriesOn&&kind==INBOX&&!searching&&query.isEmpty();}

  @Override void insets(int top,int bottom){super.insets(top,bottom);list.topInset=top+dp(NAV);list.bottomInset=bottom+dp(BAR);list.place();}
  @Override void onShown(){rebuild(false);updateStatus();}
  @Override void onRemoved(){store.unlisten(this);list.stopMotion();}
  @Override void scrollToTop(){list.scrollToTop();}
  @Override boolean handleBack(){if(editing){setEditing(false);return true;}if(searching){cancelSearch();return true;}return false;}
  @Override public void changed(String f){if(f.equals("*")||f.equals(refreshFolder())||f.equals(folder)||kind==FLAGGED){rebuild(!isShown());updateStatus();}}

  // ---------------------------------------------------------------------------------------------------------------
  // Data
  ArrayList<MailStore.Msg> source(){
    ArrayList<MailStore.Msg> out=new ArrayList<>();
    switch(kind){
      case VIP:for(MailStore.Msg m:store.list("INBOX"))if(store.isVip(m.fromAddr))out.add(m);break;
      case FLAGGED:{HashSet<String> seen=new HashSet<>();store.list("INBOX");store.list(store.folder(MailStore.ARCHIVE));for(ArrayList<MailStore.Msg> l:store.lists.values())for(MailStore.Msg m:l)if(m.flagged()&&seen.add(m.key()))out.add(m);MailStore.sort(out);break;}
      case DIGEST:for(MailStore.Msg m:store.list("INBOX"))if(MailClassifier.groupKey(m).equals(digestKey)&&MailClassifier.classify(m,store.overrides,store.address())==digestCategory)out.add(m);break;
      default:out.addAll(store.list(folder));
    }
    return out;
  }
  static long idOf(MailStore.Msg m){return ((long)m.folder.hashCode()<<32)^m.uid;}

  void rebuild(boolean reset){
    ArrayList<MailStore.Msg> src=source();String me=store.address();
    ArrayList<Entry> next=new ArrayList<>();Entry h=new Entry();h.type=T_HEADER;h.id=-1;next.add(h);
    boolean q=!query.trim().isEmpty();
    if(q){String[] terms=query.toLowerCase(Locale.ROOT).trim().split("\\s+");HashSet<String> keys=new HashSet<>();
      for(MailStore.Msg m:src){String hay=(m.fromName+" "+m.fromAddr+" "+m.subject+" "+m.preview+" "+m.to).toLowerCase(Locale.ROOT);boolean ok=true;for(String t:terms)if(!hay.contains(t)){ok=false;break;}if(ok&&keys.add(m.key()))next.add(row(m));}
      if(serverHits!=null)for(MailStore.Msg m:serverHits)if(keys.add(m.key()))next.add(row(m));
    }else if(cats()){
      int[] unread=new int[4];LinkedHashMap<String,MailDigest> groups=new LinkedHashMap<>();
      for(MailStore.Msg m:src){int c=store.isVip(m.fromAddr)?MailClassifier.PRIMARY:MailClassifier.classify(m,store.overrides,me);if(!m.seen())unread[c]++;
        if(unreadOnly&&m.seen())continue;
        if(c!=category)continue;
        if(c==MailClassifier.PRIMARY){next.add(row(m));continue;}
        String key=MailClassifier.groupKey(m);MailDigest g=groups.get(key);
        if(g==null){g=new MailDigest();g.key=key;g.category=c;g.latest=m;g.name=digestName(m,key);groups.put(key,g);}
        g.msgs.add(m);if(!m.seen())g.unread++;}
      for(MailDigest g:groups.values()){Entry e=new Entry();e.type=T_DIGEST;e.g=g;e.m=g.latest;e.id=0x4000000000000000L^((long)g.key.hashCode()<<8)^g.category;next.add(e);}
      System.arraycopy(unread,0,header.bar.unread,0,4);header.bar.invalidate();
    }else for(MailStore.Msg m:src){if(unreadOnly&&!m.seen())next.add(row(m));else if(!unreadOnly)next.add(row(m));}
    if(next.size()==1){Entry e=new Entry();e.type=T_EMPTY;e.id=-2;next.add(e);}
    Entry f=new Entry();f.type=T_FOOTER;f.id=-3;next.add(f);
    if(!reset&&StudioMotion.enabled(a)&&isShown()&&!entries.isEmpty())animateDiff(entries,next);
    entries=next;selected.retainAll(keysOf(next));
    if(list.adapter!=null)list.changed();
    if(editing)updateEditTitle();
  }
  Entry row(MailStore.Msg m){Entry e=new Entry();e.type=T_ROW;e.m=m;e.id=idOf(m);return e;}
  static HashSet<String> keysOf(ArrayList<Entry> l){HashSet<String> s=new HashSet<>();for(Entry e:l)if(e.m!=null)s.add(e.m.key());return s;}
  static String digestName(MailStore.Msg m,String key){
    if(!m.fromName.isEmpty()&&!m.fromName.contains("@"))return m.fromName.replaceAll("(?i)\\s+(via|from)\\s+.*$","").trim();
    String base=key.contains("@")?key.substring(0,key.indexOf('@')):key.contains(".")?key.substring(0,key.indexOf('.')):key;return base.isEmpty()?key:Character.toUpperCase(base.charAt(0))+base.substring(1);
  }
  /** Removed rows collapse with a spring while the rest slide up; new rows open in. */
  void animateDiff(ArrayList<Entry> old,ArrayList<Entry> next){
    HashSet<Long> nextIds=new HashSet<>(),oldIds=new HashSet<>();for(Entry e:next)nextIds.add(e.id);for(Entry e:old)oldIds.add(e.id);
    for(int i=0;i<old.size();i++){Entry e=old.get(i);if((e.type!=T_ROW&&e.type!=T_DIGEST)||nextIds.contains(e.id))continue;
      if(!e.ghost&&list.viewFor(e.id)==null)continue;
      Entry g=e;if(!g.ghost){g.ghost=true;Entry gg=g;g.sp=new Spring(list,g.hf,v->{gg.hf=Math.max(0,v);list.place();},0.004f).tune(new float[]{0.36f,1f});
        g.sp.to(0,()->{entries.remove(gg);list.changed();});}
      int at=Math.max(1,Math.min(i,next.size()-1));next.add(at,g);}
    int inserted=0;for(Entry e:next)if((e.type==T_ROW||e.type==T_DIGEST)&&!oldIds.contains(e.id))inserted++;
    boolean hadRows=false;for(Entry e:old)if(e.type==T_ROW||e.type==T_DIGEST){hadRows=true;break;}
    if(hadRows&&inserted>0&&inserted<8)for(Entry e:next)if((e.type==T_ROW||e.type==T_DIGEST)&&!oldIds.contains(e.id)){Entry ee=e;e.hf=0;e.sp=new Spring(list,0,v->{ee.hf=Math.max(0,v);list.place();},0.004f).tune(new float[]{0.42f,0.9f});e.sp.to(1);}
  }

  // ---------------------------------------------------------------------------------------------------------------
  // Adapter
  @Override public int count(){return entries.size();}
  @Override public int type(int pos){return entries.get(pos).type;}
  @Override public long id(int pos){return entries.get(pos).id;}
  @Override public int height(int pos){
    Entry e=entries.get(pos);
    switch(e.type){
      case T_HEADER:return header.heightFor(list.reveal);
      case T_ROW:return Math.round(style.rowH*e.hf);
      case T_DIGEST:return Math.round(style.digestH*e.hf);
      case T_EMPTY:return Math.max(dp(240),list.getHeight()-(int)list.topInset-(int)list.bottomInset-header.heightFor(list.reveal));
      default:return loadingOlder||serverSearching?dp(56):dp(12);
    }
  }
  @Override public View create(int type){
    switch(type){
      case T_HEADER:return header;
      case T_ROW:case T_DIGEST:return new MailRow(a,style,this);
      case T_EMPTY:{TextView t=Glint.text(a,"",22,620,MailViews.LABEL2);t.setGravity(Gravity.CENTER);t.setPadding(dp(30),0,dp(30),dp(40));return t;}
      default:{LinearLayout l=new LinearLayout(a);l.setGravity(Gravity.CENTER);ProgressBar p=new ProgressBar(a);p.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(0xFF9A9AA0));l.addView(p,new LinearLayout.LayoutParams(dp(20),dp(20)));TextView t=Glint.text(a,"",13,430,MailViews.LABEL2);t.setPadding(dp(8),0,0,0);l.addView(t);return l;}
    }
  }
  @Override public void bind(View v,int pos){
    Entry e=entries.get(pos);
    switch(e.type){
      case T_ROW:((MailRow)v).bindMessage(e.m,store.isVip(e.m.fromAddr),sentLike(),e.id);break;
      case T_DIGEST:((MailRow)v).bindDigest(e.g,e.id);break;
      case T_EMPTY:((TextView)v).setText(emptyText());break;
      case T_FOOTER:{LinearLayout l=(LinearLayout)v;boolean on=loadingOlder||serverSearching;l.setVisibility(on?VISIBLE:INVISIBLE);((TextView)l.getChildAt(1)).setText(serverSearching?"Searching iCloud…":"Loading…");break;}
    }
  }
  String emptyText(){
    if(!query.trim().isEmpty())return serverSearching?"":"No Results";
    if(!store.updated.containsKey(refreshFolder())&&store.syncing.contains(refreshFolder()))return "Checking for Mail…";
    if(kind==VIP)return "No VIP Mail\n\n";
    if(kind==FLAGGED)return "No Flagged Mail";
    if(unreadOnly)return "No Unread Mail";
    if(cats())return "No "+MailClassifier.NAMES[category];
    return "No Mail";
  }

  // ---------------------------------------------------------------------------------------------------------------
  // Scroll-linked chrome
  @Override public void scrolled(float s){
    boolean show=s>header.titleH-dp(14);if(show!=smallTitle){smallTitle=show;titleSpring.to(show?1:0);}
    nav.material(s/dp(6));bar.material((list.contentH-s-list.getHeight())/dp(6));nav.invalidate();bar.invalidate();
    float pull=Math.max(0,-s);float sc=1+Math.min(0.1f,pull/(list.getHeight()*1.6f+1));header.title.setPivotX(0);header.title.setPivotY(header.title.getHeight());header.title.setScaleX(sc);header.title.setScaleY(sc);
  }
  @Override public void refresh(){refresh(true);}
  void refresh(boolean user){
    if(!user&&store.syncing.contains(refreshFolder()))return;
    if(user)list.beginRefresh();
    store.refresh(refreshFolder(),()->{list.endRefresh();updateStatus();});updateStatus();
  }
  @Override public void nearEnd(){
    if(noMore||loadingOlder||searching||store.syncing.contains(folder)||!query.isEmpty()||(kind!=INBOX&&kind!=FOLDER)||System.currentTimeMillis()-lastOlder<4000)return;
    if(!store.updated.containsKey(folder)||store.list(folder).size()<25)return;
    loadingOlder=true;int before=store.list(folder).size();list.post(list::changed);
    store.loadOlder(folder,()->{loadingOlder=false;lastOlder=System.currentTimeMillis();if(store.list(folder).size()<=before)noMore=true;list.changed();});
  }
  static String updatedText(long t){
    if(t<=0)return "";long ago=System.currentTimeMillis()-t;
    if(ago<60_000)return "Updated Just Now";if(ago<3600_000)return "Updated "+(ago/60_000)+(ago<120_000?" minute ago":" minutes ago");
    return "Updated at "+new java.text.SimpleDateFormat("h:mm a",Locale.getDefault()).format(new Date(t));
  }
  void updateStatus(){
    String f=refreshFolder();String err=store.errors.get(f);
    String s1=store.sending>0?"Sending…":store.syncing.contains(f)?"Checking for Mail…":"offline".equals(err)?"Offline":err!=null?"Can't Connect to iCloud":updatedText(store.updated.getOrDefault(f,0L));
    int unread=0;for(Entry e:entries){if(e.type==T_ROW&&!e.m.seen())unread++;else if(e.type==T_DIGEST)unread+=e.g.unread;}
    MailStore.Box b=store.boxes.get(f);if(kind==INBOX&&!cats()&&b!=null&&b.unread>=0&&!unreadOnly)unread=b.unread;
    String s2=unreadOnly?"Filtered by: Unread":unread>0?unread+" Unread":"";
    status1.setText(s1);status2.setText(s2);status2.setVisibility(s2.isEmpty()?GONE:VISIBLE);
    status1.setTextColor(err!=null&&!"offline".equals(err)?MailViews.LABEL2:MailViews.LABEL);
    filterBtn.setImageDrawable(MailViews.icon(a,unreadOnly?"filter.fill":"filter",MailViews.BLUE));
    if(store.authFailed)status1.setText("Account Error");
  }
  void statusTap(){
    String err=store.errors.get(refreshFolder());
    if(store.authFailed)MailViews.alert(a.overlay,"Account Error","iCloud didn't accept the app-specific password. Sign out from Mailboxes and sign in with a new one.",new String[]{"OK"},-1,0,null);
    else if(err!=null&&!"offline".equals(err))MailViews.alert(a.overlay,"Can't Connect",err,new String[]{"OK"},-1,0,null);
    else if(unreadOnly)toggleFilter();
  }
  void toggleFilter(){unreadOnly=!unreadOnly;Haptics.tick(this);rebuild(true);list.jumpTo(Math.min(list.pos,header.titleH));updateStatus();}

  // ---------------------------------------------------------------------------------------------------------------
  // Rows
  @Override public void rowTap(MailRow r){
    if(editing){toggleSelect(r);return;}
    Rect rect=MailViews.rectIn(r,a.stage);
    if(r.isDigest){MailListPage p=new MailListPage(a,DIGEST,"INBOX",r.digest.name);p.digestKey=r.digest.key;p.digestCategory=r.digest.category;p.rebuild(true);a.push(p,null);return;}
    if(r.msg!=null)a.openMessage(r.msg,this,rect);
  }
  @Override public boolean rowLong(MailRow r){
    if(r.isDigest){MailStore.Msg m=r.digest.latest;String key=r.digest.key;ArrayList<MailViews.Item> it=new ArrayList<>();
      it.add(new MailViews.Item("Mark All as Read","envelope.open",()->store.setFlag(r.digest.msgs,MailStore.SEEN,true)));it.add(MailViews.Item.divider());
      String[] glyphs={"person","cart","megaphone","tag"};
      for(int i=0;i<4;i++){final int k=i;it.add(new MailViews.Item("Move to "+MailClassifier.NAMES[i],glyphs[i],()->{store.setCategory(key,k);Haptics.confirm(this);}).check(r.digest.category==i));}
      it.add(MailViews.Item.divider());it.add(new MailViews.Item("Trash All","trash",()->store.move(r.digest.msgs,MailStore.TRASH)).red());
      Haptics.pick(r);a.menuAt(MailViews.rectIn(r,a.overlay),it,false);return true;}
    if(r.msg==null)return false;a.showPreview(r.msg,MailViews.rectIn(r,a.overlay),this);return true;
  }
  @Override public void rowAction(MailRow r,int action){
    MailStore.Msg m=r.msg;if(m==null)return;List<MailStore.Msg> one=r.isDigest?r.digest.msgs:Collections.singletonList(m);
    switch(action){
      case MailRow.A_READ:store.setFlag(one,MailStore.SEEN,!m.seen());break;
      case MailRow.A_FLAG:store.setFlag(one,MailStore.FLAGGED,!m.flagged());break;
      case MailRow.A_MORE:a.menuAt(MailViews.rectIn(r,a.overlay),a.messageItems(m,true,null),false);break;
      case MailRow.A_TRASH:store.move(one,MailStore.TRASH);break;
    }
  }
  @Override public float editProgress(){return editP;}
  @Override public boolean editing(){return editing;}
  @Override public boolean selected(MailRow r){if(r.msg==null)return false;if(r.isDigest){for(MailStore.Msg m:r.digest.msgs)if(!selected.contains(m.key()))return false;return true;}return selected.contains(r.msg.key());}
  @Override public boolean swipeAllowed(MailRow r){return !r.isDigest&&!editing;}
  @Override public String trashLabel(){return MailStore.TRASH.equals(store.role(folder))?"Delete":"Trash";}
  /** Where a message page should shrink back to when closed: its row, if it's on screen. */
  Rect rectFor(MailStore.Msg m){View v=list.viewFor(idOf(m));if(v==null||v.getVisibility()!=VISIBLE)return null;Rect r=MailViews.rectIn(v,a.stage);if(r.top<list.topInset||r.bottom>list.getHeight()-list.bottomInset)return null;return r;}

  // Horizontal swipes on the list change category.
  int dragTarget=-1;
  @Override public int horizontal(int pos,View row,float x,float y){
    if(editing)return 0;
    if(row instanceof MailRow&&!((MailRow)row).isDigest)return 1;
    return cats()?2:0;
  }
  @Override public void horizontalDrag(float dx){
    if(!cats())return;int next=dx<0?category+1:category-1;dragTarget=next;boolean edge=next<0||next>3;
    slide.snapQuiet(edge?dx*0.18f:dx*0.85f);
  }
  @Override public void horizontalEnd(float dx,float vx){
    if(!cats()){slide.to(0);return;}int next=dx<0?category+1:category-1;boolean edge=next<0||next>3;float w=list.getWidth();
    if(!edge&&(Math.abs(dx)>w*0.26f||(Math.abs(vx)>700*d&&Math.signum(vx)==Math.signum(dx))))switchCategory(next);
    else slide.tune(new float[]{0.36f,0.9f}).fling(0,vx,null);
  }
  void switchCategory(int i){
    if(i==category||i<0||i>3)return;int dir=i>category?1:-1;category=i;prefs.edit().putInt("category",i).apply();header.bar.select(i,true);Haptics.tick(this);
    float w=Math.max(1,list.getWidth());
    if(!StudioMotion.enabled(a)){rebuild(true);list.jumpTo(Math.min(list.pos,header.titleH));slide.snap(0);return;}
    slide.tune(new float[]{0.22f,1f}).to(-dir*w*0.45f,()->{rebuild(true);list.jumpTo(Math.min(list.pos,header.titleH));slide.snapQuiet(dir*w*0.38f);slide.tune(new float[]{0.42f,0.92f}).to(0);});
  }

  // ---------------------------------------------------------------------------------------------------------------
  // Selecting
  void setEditing(boolean on){
    if(on==editing)return;editing=on;selected.clear();a.hideKeyboard();
    for(int i=0;i<list.getChildCount();i++){View v=list.getChildAt(i);if(v instanceof MailRow)((MailRow)v).swipeClose();}list.openRow=null;
    editSpring.to(on?1:0);list.refreshEnabled=!on;
    backBtn.setVisibility(on?GONE:VISIBLE);selectAllBtn.setVisibility(on?VISIBLE:GONE);moreBtn.setVisibility(on?GONE:VISIBLE);doneBtn.setVisibility(on?VISIBLE:GONE);
    normalBar.setVisibility(on?GONE:VISIBLE);editBar.setVisibility(on?VISIBLE:GONE);
    if(on){updateEditTitle();titleSpring.to(1);}else{title(name);smallTitle=list.scroll>header.titleH-dp(14);titleSpring.to(smallTitle?1:0);}
    insets(insetTop,insetBottom);
    for(int i=0;i<list.getChildCount();i++)list.getChildAt(i).invalidate();
  }
  void updateEditTitle(){int n=selection().size();title(n==0?"Select Items":n+" Selected");selectAllBtn.setText(n>0&&n==allMessages().size()?"Deselect All":"Select All");}
  void toggleSelect(MailRow r){
    if(r.isDigest){boolean all=selected(r);for(MailStore.Msg m:r.digest.msgs){if(all)selected.remove(m.key());else selected.add(m.key());}}
    else{String k=r.msg.key();if(!selected.remove(k))selected.add(k);}
    Haptics.tick(r);r.invalidate();updateEditTitle();
  }
  ArrayList<MailStore.Msg> allMessages(){ArrayList<MailStore.Msg> out=new ArrayList<>();for(Entry e:entries){if(e.ghost)continue;if(e.type==T_ROW)out.add(e.m);else if(e.type==T_DIGEST)out.addAll(e.g.msgs);}return out;}
  ArrayList<MailStore.Msg> selection(){ArrayList<MailStore.Msg> out=new ArrayList<>();for(MailStore.Msg m:allMessages())if(selected.contains(m.key()))out.add(m);return out;}
  void selectAll(){ArrayList<MailStore.Msg> all=allMessages();boolean none=selected.size()>=all.size()&&!all.isEmpty();selected.clear();if(!none)for(MailStore.Msg m:all)selected.add(m.key());for(int i=0;i<list.getChildCount();i++)list.getChildAt(i).invalidate();updateEditTitle();}
  void markSelected(View anchor){
    ArrayList<MailStore.Msg> s=selection();if(s.isEmpty())return;boolean anyUnread=false,anyUnflagged=false;for(MailStore.Msg m:s){if(!m.seen())anyUnread=true;if(!m.flagged())anyUnflagged=true;}
    boolean fu=anyUnread,ff=anyUnflagged;ArrayList<MailViews.Item> it=new ArrayList<>();
    it.add(new MailViews.Item(fu?"Mark as Read":"Mark as Unread",fu?"envelope.open":"envelope",()->{store.setFlag(s,MailStore.SEEN,fu);setEditing(false);}));
    it.add(new MailViews.Item(ff?"Flag":"Unflag",ff?"flag.fill":"flag",()->{store.setFlag(s,MailStore.FLAGGED,ff);setEditing(false);}));
    it.add(new MailViews.Item("Move to Junk","junk",()->{store.move(s,MailStore.JUNK);setEditing(false);}));
    it.add(new MailViews.Item("Archive","archive",()->{store.move(s,MailStore.ARCHIVE);setEditing(false);}));
    a.menuAt(MailViews.rectIn(anchor,a.overlay),it,true);
  }

  void more(){
    ArrayList<MailViews.Item> it=new ArrayList<>();
    it.add(new MailViews.Item("Select Messages","checkcircle",()->setEditing(true)));
    if(kind==INBOX){it.add(MailViews.Item.divider());
      it.add(new MailViews.Item("Categories","grid",()->setCategories(true)).check(categoriesOn));
      it.add(new MailViews.Item("All Mail","list",()->setCategories(false)).check(!categoriesOn));}
    if(kind==DIGEST&&!entries.isEmpty()){MailStore.Msg first=null;for(Entry e:entries)if(e.m!=null){first=e.m;break;}MailStore.Msg f=first;if(f!=null){it.add(MailViews.Item.divider());it.add(new MailViews.Item("Categorize Sender…","tag",()->a.categorize(f)));}}
    it.add(MailViews.Item.divider());
    it.add(new MailViews.Item("Mark All as Read","envelope.open",()->{ArrayList<MailStore.Msg> all=allMessages();store.setFlag(all,MailStore.SEEN,true);}));
    a.menu(moreBtn,it);
  }
  void setCategories(boolean on){
    if(on==categoriesOn)return;categoriesOn=on;prefs.edit().putBoolean("categories",on).apply();header.requestLayout();
    if(!StudioMotion.enabled(a)){rebuild(true);return;}
    slide.tune(new float[]{0.2f,1f}).to(0.01f,()->{rebuild(true);list.rows(0,0);Spring fade=new Spring(list,0,v->list.rows(0,v),0.002f).tune(new float[]{0.3f,1f});fade.to(1);});
  }

  // ---------------------------------------------------------------------------------------------------------------
  // Search
  void startSearch(){
    if(searching)return;searching=true;list.revealEnabled=false;list.reveal=1;header.cancel(true);header.requestLayout();rebuild(true);list.changed();
  }
  void cancelSearch(){
    searching=false;query="";serverHits=null;serverSearching=false;header.field.setText("");header.field.clearFocus();a.hideKeyboard();header.cancel(false);list.revealEnabled=true;header.requestLayout();rebuild(true);
  }
  void searchServer(){
    String q=query.trim();if(q.length()<2)return;serverSearching=true;list.changed();
    String f=kind==FOLDER?folder:"INBOX";
    store.search(f,q,(hits,err)->{if(!q.equals(query.trim()))return;serverSearching=false;serverHits=hits;rebuild(false);if(err!=null)a.toast(err);});
  }

  // =================================================================================================================
  /** Large title, pull-down search field and category pills: the list's first, non-recycled item. */
  final class Header extends ViewGroup {
    final TextView title,cancel;final FrameLayout search;final EditText field;final ImageView clear;final MailViews.CategoryBar bar;
    final int titleH=dp(52),searchH=dp(52),pillsH=dp(56);float cancelP;final Spring cancelSpring;
    Header(){
      super(a);setClipChildren(true);
      title=Glint.text(a,name,34,700,MailViews.LABEL);title.setSingleLine();title.setEllipsize(TextUtils.TruncateAt.END);addView(title);
      search=new FrameLayout(a);search.setBackground(MailViews.round(MailViews.FILL,dp(10)));
      ImageView mag=new ImageView(a);mag.setImageDrawable(MailViews.icon(a,"search",MailViews.LABEL2));search.addView(mag,new FrameLayout.LayoutParams(dp(18),dp(18),Gravity.CENTER_VERTICAL|Gravity.START));((FrameLayout.LayoutParams)mag.getLayoutParams()).leftMargin=dp(8);
      field=new EditText(a);Glint.style(field,17,430,MailViews.LABEL);field.setHint("Search");field.setHintTextColor(MailViews.LABEL2);field.setBackground(null);field.setSingleLine();field.setPadding(dp(32),0,dp(30),0);
      field.setImeOptions(EditorInfo.IME_ACTION_SEARCH);field.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
      search.addView(field,new FrameLayout.LayoutParams(-1,-1));
      clear=new ImageView(a);clear.setImageDrawable(MailViews.icon(a,"xmark.circle",MailViews.LABEL2).cut(0xFF2A2A2E));clear.setPadding(dp(6),dp(6),dp(6),dp(6));clear.setVisibility(GONE);clear.setOnClickListener(v->field.setText(""));
      search.addView(clear,new FrameLayout.LayoutParams(dp(30),dp(30),Gravity.CENTER_VERTICAL|Gravity.END));
      addView(search);
      cancel=MailViews.barButton(a,"Cancel",false,MailListPage.this::cancelSearch);cancel.setAlpha(0);addView(cancel);
      bar=new MailViews.CategoryBar(a);bar.select(category,false);bar.pick=MailListPage.this::switchCategory;addView(bar);
      field.setOnFocusChangeListener((v,f)->{if(f)startSearch();});
      field.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a1,int b,int c){}public void onTextChanged(CharSequence s,int a1,int b,int c){}
        public void afterTextChanged(Editable s){String q=s.toString();clear.setVisibility(q.isEmpty()?GONE:VISIBLE);if(q.equals(query))return;query=q;serverHits=null;rebuild(true);}});
      field.setOnEditorActionListener((v,id,e)->{searchServer();a.hideKeyboard();return true;});
      cancelSpring=new Spring(this,0,v->{cancelP=v;cancel.setAlpha(Math.max(0,Math.min(1,v)));requestLayout();},0.002f).tune(new float[]{0.34f,1f});
    }
    boolean barShown(){return kind==INBOX&&categoriesOn&&!searching;}
    int heightFor(float reveal){return titleH+Math.round(searchH*reveal)+(barShown()?pillsH:dp(8));}
    void cancel(boolean on){cancelSpring.to(on?1:0);}
    @Override protected void onMeasure(int ws,int hs){
      int w=MeasureSpec.getSize(ws),h=MeasureSpec.getSize(hs);
      title.measure(MeasureSpec.makeMeasureSpec(w-dp(32),MeasureSpec.AT_MOST),MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));
      cancel.measure(MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED),MeasureSpec.makeMeasureSpec(dp(36),MeasureSpec.EXACTLY));
      int sw=w-dp(32)-Math.round(cancelP*(cancel.getMeasuredWidth()+dp(4)));
      search.measure(MeasureSpec.makeMeasureSpec(Math.max(dp(60),sw),MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(dp(36),MeasureSpec.EXACTLY));
      bar.measure(MeasureSpec.makeMeasureSpec(w-dp(32),MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(dp(42),MeasureSpec.EXACTLY));
      setMeasuredDimension(w,h);
    }
    @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
      float rv=list.reveal;int w=r-l;
      int ty=titleH-title.getMeasuredHeight()-dp(6);title.layout(dp(16),ty,dp(16)+title.getMeasuredWidth(),ty+title.getMeasuredHeight());
      int sy=titleH+dp(4);search.layout(dp(16),sy,dp(16)+search.getMeasuredWidth(),sy+search.getMeasuredHeight());
      float sa=Math.max(0,Math.min(1,(rv-0.35f)/0.65f));search.setAlpha(sa);search.setVisibility(rv<0.05f&&!searching?INVISIBLE:VISIBLE);search.setTranslationY(-(1-rv)*dp(20));search.setScaleY(0.6f+0.4f*rv);search.setPivotY(0);
      int cx=dp(16)+search.getMeasuredWidth()+dp(4);cancel.layout(cx,sy,cx+cancel.getMeasuredWidth(),sy+dp(36));cancel.setTranslationY(search.getTranslationY());
      int by=titleH+Math.round(searchH*rv)+dp(6);bar.layout(dp(16),by,dp(16)+bar.getMeasuredWidth(),by+bar.getMeasuredHeight());bar.setVisibility(barShown()?VISIBLE:INVISIBLE);
    }
  }
}
