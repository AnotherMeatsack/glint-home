package dev.glint.launcher;

import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.text.SimpleDateFormat;
import java.util.*;

/** Card sheets: Bookmarks and History, and Safari settings. */
final class SafariSheets {
  private SafariSheets(){}

  // ---------------------------------------------------------------------------------------------------------------
  /** Bookmarks / History, switched by a segmented control, like Safari's book sheet. */
  static final class Library extends SafariViews.Sheet {
    final SafariActivity a;final BounceScroll scroll;final LinearLayout col;final SafariViews.Segmented seg;int page;final Runnable onStore=this::build;
    Library(SafariActivity a,int startPage){
      super(a,a,"");this.a=a;page=startPage;
      right(SafariViews.Sheet.button(a,"Done",true,this::close));
      seg=new SafariViews.Segmented(a,new String[]{"Bookmarks","History"},page,i->{page=i;build();Library.this.scroll.scrollTo(0,0);});
      FrameLayout.LayoutParams sl=new FrameLayout.LayoutParams(Glint.dp(a,210),Glint.dp(a,34),Gravity.CENTER);sl.topMargin=Glint.dp(a,6);header.addView(seg,sl);
      scroll=new BounceScroll(a);scroll.setVerticalScrollBarEnabled(false);col=new LinearLayout(a);col.setOrientation(LinearLayout.VERTICAL);scroll.addView(col);
      body.addView(scroll,new FrameLayout.LayoutParams(-1,-1));scrollable=scroll;
      build();a.store.listen(onStore);onClosed=()->a.store.unlisten(onStore);
    }
    int dp(float v){return Glint.dp(a,v);}
    void build(){
      col.removeAllViews();col.setPadding(0,dp(4),0,a.insetBottom+dp(30));
      if(page==0)bookmarks();else history();
    }
    void bookmarks(){
      SafariTab t=a.active();
      if(t!=null&&!t.blank()&&!a.store.isBookmarked(t.url)){
        LinearLayout g=SafariViews.group(a);col.addView(g);
        SafariViews.addRow(a,g,action("bookmark.add","Add Bookmark for This Page",()->{a.store.addBookmark(t.url,t.title);a.hudAdded();}),56);
        View sp=new View(a);col.addView(sp,new LinearLayout.LayoutParams(-1,dp(14)));
      }
      col.addView(SafariViews.caption(a,"Favorites"));
      ArrayList<SafariStore.Entry> favs=a.store.favorites();
      if(favs.isEmpty())col.addView(SafariViews.footnote(a,"No favorites yet."));
      else{LinearLayout g=SafariViews.group(a);col.addView(g);for(SafariStore.Entry e:favs)SafariViews.addRow(a,g,entry(e,true),58);}
      for(String f:a.store.folders()){
        if(collapsed.contains(f)){col.addView(folderHead(f,true));continue;}
        col.addView(folderHead(f,false));LinearLayout g=SafariViews.group(a);col.addView(g);
        for(SafariStore.Entry e:a.store.bookmarks)if(f.equals(e.folder))SafariViews.addRow(a,g,entry(e,true),58);
      }
      View sp=new View(a);col.addView(sp,new LinearLayout.LayoutParams(-1,dp(14)));
      LinearLayout gi=SafariViews.group(a);col.addView(gi);
      SafariViews.addRow(a,gi,action("download","Import Bookmarks…",a::importBookmarks),56);
      col.addView(SafariViews.footnote(a,"Bring bookmarks from Chrome or another browser: choose its bookmarks file (Chrome on a computer: Bookmarks → Bookmark Manager → ⋮ → Export bookmarks). Favorites appear on the start page; hold a bookmark to remove it or move it to the top."));
    }
    void history(){
      if(a.privateMode){col.addView(SafariViews.footnote(a,"History isn't kept in Private Browsing. Pages you visited before are shown below."));}
      if(a.store.history.isEmpty()){col.addView(SafariViews.caption(a,"History"));col.addView(SafariViews.footnote(a,"Pages you visit appear here."));return;}
      LinearLayout g0=SafariViews.group(a);col.addView(g0);((LinearLayout.LayoutParams)g0.getLayoutParams()).topMargin=dp(8);
      SafariViews.addRow(a,g0,action("trash","Clear History…",this::clearAsk),56);
      String lastDay=null;LinearLayout g=null;int n=0;Calendar cal=Calendar.getInstance();
      for(SafariStore.Entry e:a.store.history){
        if(++n>400)break;String day=dayLabel(e.time,cal);
        if(!day.equals(lastDay)){lastDay=day;col.addView(SafariViews.caption(a,day));g=SafariViews.group(a);col.addView(g);}
        SafariViews.addRow(a,g,entry(e,false),58);
      }
    }
    static String dayLabel(long t,Calendar cal){
      Calendar now=Calendar.getInstance();cal.setTimeInMillis(t);
      if(now.get(Calendar.YEAR)==cal.get(Calendar.YEAR)&&now.get(Calendar.DAY_OF_YEAR)==cal.get(Calendar.DAY_OF_YEAR))return "Today";
      now.add(Calendar.DAY_OF_YEAR,-1);if(now.get(Calendar.YEAR)==cal.get(Calendar.YEAR)&&now.get(Calendar.DAY_OF_YEAR)==cal.get(Calendar.DAY_OF_YEAR))return "Yesterday";
      return new SimpleDateFormat("EEEE, d MMMM",Locale.getDefault()).format(new Date(t));
    }
    void clearAsk(){
      SafariViews.alert(a.overlay,"Clear History","Clearing removes the pages you visited, Frequently Visited and saved site icons from this phone.",new String[]{"Last Hour","Today","All History","Cancel"},2,3,i->{
        long now=System.currentTimeMillis();Calendar c=Calendar.getInstance();c.set(Calendar.HOUR_OF_DAY,0);c.set(Calendar.MINUTE,0);c.set(Calendar.SECOND,0);
        if(i==0)a.store.clearHistory(now-3600_000L);else if(i==1)a.store.clearHistory(c.getTimeInMillis());else if(i==2){a.store.clearHistory(0);a.clearWebsiteData(false);}
        if(i<3)Haptics.confirm(this);});
    }
    final HashSet<String> collapsed=new HashSet<>();
    /** A folder's caption; tap to fold it away or open it again. */
    View folderHead(String name,boolean closed){
      TextView c=SafariViews.caption(a,(closed?"▸ ":"▾ ")+name);c.setOnClickListener(v->{Haptics.tick(v);if(!collapsed.remove(name))collapsed.add(name);build();});
      c.setContentDescription(name+" folder, "+(closed?"collapsed":"expanded"));return c;
    }
    View action(String glyph,String label,Runnable run){
      LinearLayout r=new LinearLayout(a);r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(dp(16),0,dp(16),0);r.setMinimumHeight(dp(50));
      ImageView g=new ImageView(a);g.setImageDrawable(SafariViews.icon(glyph,SafariViews.P.blue));r.addView(g,new LinearLayout.LayoutParams(dp(22),dp(22)));
      TextView t=SafariViews.text(a,label,17,430,SafariViews.P.blue);t.setPadding(dp(14),0,0,0);r.addView(t);
      r.setBackground(SafariViews.pressable(0,0));r.setOnClickListener(v->{Haptics.tick(v);run.run();});return r;
    }
    View entry(SafariStore.Entry e,boolean bookmark){
      LinearLayout r=new LinearLayout(a);r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(dp(14),dp(9),dp(16),dp(9));r.setMinimumHeight(dp(58));
      SafariViews.Tile tile=new SafariViews.Tile(a);tile.set(e.url,a.store.icon(e.url));r.addView(tile,new LinearLayout.LayoutParams(dp(30),dp(30)));
      LinearLayout words=new LinearLayout(a);words.setOrientation(LinearLayout.VERTICAL);words.setPadding(dp(14),0,0,0);
      TextView t=SafariViews.text(a,e.label(),16,430,SafariViews.P.label);t.setSingleLine();t.setEllipsize(TextUtils.TruncateAt.END);words.addView(t);
      TextView s=SafariViews.text(a,SafariStore.stripScheme(e.url),13,430,SafariViews.P.label2);s.setSingleLine();s.setEllipsize(TextUtils.TruncateAt.MIDDLE);s.setPadding(0,dp(2),0,0);words.addView(s);
      r.addView(words,new LinearLayout.LayoutParams(0,-2,1));
      if(!bookmark){TextView tm=SafariViews.text(a,android.text.format.DateFormat.getTimeFormat(a).format(new Date(e.time)),13,430,SafariViews.P.label2);Glint.numerals(tm);tm.setPadding(dp(8),0,0,0);r.addView(tm);}
      r.setBackground(SafariViews.pressable(0,0));
      r.setOnClickListener(v->{Haptics.tick(v);close();a.loadInActive(e.url);});
      r.setOnLongClickListener(v->{Haptics.pick(v);menu(v,e,bookmark);return true;});
      r.setContentDescription(e.label()+", "+SafariStore.displayHost(e.url));
      return r;
    }
    void menu(View v,SafariStore.Entry e,boolean bookmark){
      ArrayList<SafariViews.Item> it=new ArrayList<>();
      it.add(new SafariViews.Item("Open in New Tab","newtab",()->{close();a.openInNewTab(e.url,false);}));
      it.add(new SafariViews.Item("Copy Link","copy",()->a.copy(e.url)));
      it.add(new SafariViews.Item("Share…","share",()->a.share(e.url,e.label())));
      if(bookmark){int i=a.store.bookmarks.indexOf(e);if(i>0)it.add(new SafariViews.Item("Move to Top","chevron.up",()->a.store.moveBookmark(i,0)));}
      else if(!a.store.isBookmarked(e.url))it.add(new SafariViews.Item("Add Bookmark","bookmark.add",()->{a.store.addBookmark(e.url,e.title);a.hudAdded();}));
      it.add(SafariViews.Item.divider());
      it.add(new SafariViews.Item(bookmark?"Delete Bookmark":"Delete","trash",()->{if(bookmark)a.store.removeBookmark(e.url);else a.store.deleteHistory(e.url);}).red());
      a.menu(SafariViews.rectIn(v,a.overlay),it,false);
    }
  }

  // ---------------------------------------------------------------------------------------------------------------
  /** Safari settings: search engine, start page, pop-ups, default browser and clearing data. */
  static final class Settings extends SafariViews.Sheet {
    final SafariActivity a;final LinearLayout col;
    Settings(SafariActivity a){
      super(a,a,"Glint Browser");this.a=a;right(SafariViews.Sheet.button(a,"Done",true,this::close));
      BounceScroll scroll=new BounceScroll(a);scroll.setVerticalScrollBarEnabled(false);col=new LinearLayout(a);col.setOrientation(LinearLayout.VERTICAL);scroll.addView(col);
      body.addView(scroll,new FrameLayout.LayoutParams(-1,-1));scrollable=scroll;build();
    }
    int dp(float v){return Glint.dp(a,v);}
    void build(){
      col.removeAllViews();col.setPadding(0,0,0,a.insetBottom+dp(30));
      col.addView(SafariViews.caption(a,"Search Engine"));
      LinearLayout g=SafariViews.group(a);col.addView(g);int cur=a.store.engine();
      for(int i=0;i<SafariStore.ENGINES.length;i++){final int k=i;SafariViews.addRow(a,g,choice(SafariStore.ENGINES[i],i==cur,()->{a.store.setEngine(k);build();}),16);}
      col.addView(SafariViews.footnote(a,"Used when what you type isn't a website address. Suggestions come only from your bookmarks and history on this phone; nothing you type is sent anywhere until you search."));
      col.addView(SafariViews.caption(a,"General"));
      LinearLayout g2=SafariViews.group(a);col.addView(g2);
      SafariViews.addRow(a,g2,toggle("Show Frequently Visited",a.store.showFrequent(),b->a.store.setShowFrequent(b)),16);
      SafariViews.addRow(a,g2,toggle("Block Pop-ups",a.store.blockPopups(),b->{a.store.setBlockPopups(b);a.applyPopupSetting();}),16);
      SafariViews.addRow(a,g2,toggle("Prevent Cross-Site Tracking",a.store.blockTrackers(),b->a.store.setBlockTrackers(b)),16);
      col.addView(SafariViews.footnote(a,"Stops advertising and analytics companies from following you from site to site. The aA menu shows what was stopped on each page."));
      col.addView(SafariViews.caption(a,"Passwords"));
      LinearLayout gp=SafariViews.group(a);col.addView(gp);
      SafariViews.addRow(a,gp,link("Passwords",a::openPasswords),16);
      SafariViews.addRow(a,gp,link("AutoFill From: "+a.passwordManagerName(),a::choosePasswordManager),16);
      col.addView(SafariViews.footnote(a,"Glint Browser fills and saves passwords with your phone's password manager; it never keeps them itself. To use the passwords you saved in Chrome, choose Google here."));
      col.addView(SafariViews.caption(a,"Default Browser"));
      LinearLayout g3=SafariViews.group(a);col.addView(g3);
      SafariViews.addRow(a,g3,link(a.isDefaultBrowser()?"Glint Browser is the default browser":"Make Glint Browser the Default Browser",a.isDefaultBrowser()?null:()->a.requestDefaultBrowser()),16);
      col.addView(SafariViews.footnote(a,"Links you tap in other apps open here in a new tab."));
      col.addView(SafariViews.caption(a,"Privacy"));
      LinearLayout g4=SafariViews.group(a);col.addView(g4);
      SafariViews.addRow(a,g4,link("Clear History and Website Data…",()->SafariViews.alert(a.overlay,"Clear History and Data?","This removes history, cookies, website data and caches from this phone. Open tabs stay open.",new String[]{"Clear History and Data","Cancel"},0,1,i->{if(i==0){a.store.clearHistory(0);a.clearWebsiteData(true);Haptics.confirm(this);}}),true),16);
      col.addView(SafariViews.footnote(a,"Glint Browser blocks third-party cookies, insecure content on secure pages and pop-ups, and checks sites with Google Safe Browsing. Pages are always requested over HTTPS."));
    }
    View choice(String label,boolean on,Runnable run){
      LinearLayout r=new LinearLayout(a);r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(dp(16),0,dp(16),0);r.setMinimumHeight(dp(50));
      TextView t=SafariViews.text(a,label,17,430,SafariViews.P.label);r.addView(t,new LinearLayout.LayoutParams(0,-2,1));
      if(on){ImageView ck=new ImageView(a);ck.setImageDrawable(SafariViews.icon("check",SafariViews.P.blue).weight(2.4f));r.addView(ck,new LinearLayout.LayoutParams(dp(18),dp(18)));}
      r.setBackground(SafariViews.pressable(0,0));r.setOnClickListener(v->{Haptics.tick(v);run.run();});r.setContentDescription(label+(on?", selected":""));return r;
    }
    View toggle(String label,boolean on,java.util.function.Consumer<Boolean> change){
      LinearLayout r=new LinearLayout(a);r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(dp(16),0,dp(14),0);r.setMinimumHeight(dp(50));
      TextView t=SafariViews.text(a,label,17,430,SafariViews.P.label);r.addView(t,new LinearLayout.LayoutParams(0,-2,1));
      SafariViews.Switch s=new SafariViews.Switch(a,on,change);s.setContentDescription(label);r.addView(s);return r;
    }
    View link(String label,Runnable run){return link(label,run,false);}
    View link(String label,Runnable run,boolean red){
      LinearLayout r=new LinearLayout(a);r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(dp(16),0,dp(16),0);r.setMinimumHeight(dp(50));
      TextView t=SafariViews.text(a,label,17,430,run==null?SafariViews.P.label2:red?SafariViews.P.red:SafariViews.P.blue);r.addView(t,new LinearLayout.LayoutParams(0,-2,1));
      if(run!=null){r.setBackground(SafariViews.pressable(0,0));r.setOnClickListener(v->{Haptics.tick(v);run.run();});}
      return r;
    }
  }
}
