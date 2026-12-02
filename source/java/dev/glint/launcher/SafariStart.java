package dev.glint.launcher;

import android.annotation.SuppressLint;
import android.graphics.Rect;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;

/**
 * The start page of a new tab (Favorites and Frequently Visited as tiles) and, while the address field is open, the
 * suggestions list: a search row, a direct address, matching bookmarks and history, and "On This Page".
 */
@SuppressLint("ViewConstructor")
final class SafariStart extends FrameLayout {
  final SafariActivity a;final BounceScroll scroll;final LinearLayout col;final boolean panel;String query="";int top,bottom;boolean dragging;
  final Runnable onStore=this::storeChanged;

  SafariStart(SafariActivity a,boolean panel){
    super(a);this.a=a;this.panel=panel;setBackgroundColor(SafariViews.P.grouped);setClickable(true);
    scroll=new BounceScroll(a);scroll.setVerticalScrollBarEnabled(false);scroll.setFillViewport(true);
    col=new LinearLayout(a);col.setOrientation(LinearLayout.VERTICAL);scroll.addView(col,new FrameLayout.LayoutParams(-1,-2));
    addView(scroll,new LayoutParams(-1,-1));
    // Dragging the suggestions puts the keyboard away, as on iPhone (content changes while typing don't).
    if(panel){scroll.setOnTouchListener((v,e)->{int m=e.getActionMasked();dragging=m!=MotionEvent.ACTION_UP&&m!=MotionEvent.ACTION_CANCEL;return false;});
      scroll.setOnScrollChangeListener((v,x,y,ox,oy)->{if(dragging&&Math.abs(y-oy)>2)a.hideKeyboardKeepEditing();});}
    build();
  }
  @Override protected void onAttachedToWindow(){super.onAttachedToWindow();a.store.listen(onStore);build();}
  @Override protected void onDetachedFromWindow(){a.store.unlisten(onStore);super.onDetachedFromWindow();}
  void storeChanged(){if(query.isEmpty())build();}
  int dp(float v){return Glint.dp(a,v);}
  void pad(int top,int bottom){this.top=top;this.bottom=bottom;col.setPadding(0,top,0,bottom);}
  void query(String q){query=q==null?"":q.trim();build();if(panel)scroll.scrollTo(0,0);}

  void build(){
    col.removeAllViews();
    if(!query.isEmpty()){suggestions();return;}
    if(a.privateMode)col.addView(privateCard());
    ArrayList<SafariStore.Entry> favs=a.store.favorites();
    section("Favorites");
    if(favs.isEmpty()){TextView t=SafariViews.footnote(a,"Pages you bookmark appear here. Hold the Bookmarks button while a page is open to add it.");t.setPadding(dp(20),0,dp(20),dp(8));col.addView(t);}
    else{col.addView(grid(favs,true));SafariIcons.fetchMissing(a.store,favs);}
    if(a.store.showFrequent()&&!a.privateMode){ArrayList<SafariStore.Entry> freq=a.store.frequent(8);if(!freq.isEmpty()){section("Frequently Visited");col.addView(grid(freq,false));SafariIcons.fetchMissing(a.store,freq);}}
    View spacer=new View(a);col.addView(spacer,new LinearLayout.LayoutParams(-1,dp(40)));
  }
  void section(String s){TextView t=SafariViews.text(a,s,22,700,SafariViews.P.label);t.setPadding(dp(20),dp(26),dp(20),dp(14));t.setAccessibilityHeading(true);col.addView(t);}

  View privateCard(){
    LinearLayout c=new LinearLayout(a);c.setOrientation(LinearLayout.VERTICAL);c.setPadding(dp(18),dp(16),dp(18),dp(16));c.setBackground(SafariViews.round(SafariViews.P.dark?0xFF1C1C22:0xFFFFFFFF,dp(22)));
    LinearLayout head=new LinearLayout(a);head.setGravity(Gravity.CENTER_VERTICAL);ImageView g=new ImageView(a);g.setImageDrawable(SafariViews.icon("private",SafariViews.P.label));head.addView(g,new LinearLayout.LayoutParams(dp(24),dp(24)));
    TextView t=SafariViews.text(a,"Private Browsing",17,640,SafariViews.P.label);t.setPadding(dp(10),0,0,0);head.addView(t);c.addView(head);
    TextView m=SafariViews.text(a,"Pages you view here aren't added to History. Cookies, website data and caches live in a separate store that is erased when you close your private tabs or leave Private Browsing.",14,430,SafariViews.P.label2);m.setLineSpacing(0,1.15f);m.setPadding(0,dp(8),0,0);c.addView(m);
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.leftMargin=lp.rightMargin=dp(16);lp.topMargin=dp(14);c.setLayoutParams(lp);return c;
  }

  View grid(ArrayList<SafariStore.Entry> list,boolean favorites){
    GridLayout g=new GridLayout(a);g.setColumnCount(4);g.setUseDefaultMargins(false);g.setPadding(dp(10),0,dp(10),0);
    int W=getWidth()>0?getWidth():getResources().getDisplayMetrics().widthPixels;int cell=(W-dp(20))/4;
    for(SafariStore.Entry e:list){
      LinearLayout cellV=new LinearLayout(a);cellV.setOrientation(LinearLayout.VERTICAL);cellV.setGravity(Gravity.CENTER_HORIZONTAL);cellV.setPadding(dp(4),0,dp(4),dp(18));
      SafariViews.Tile tile=new SafariViews.Tile(a);tile.set(e.url,a.store.icon(e.url));tile.setElevation(dp(1.5f));tile.setOutlineProvider(new ViewOutlineProvider(){@Override public void getOutline(View v,android.graphics.Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),v.getWidth()*0.24f);}});
      cellV.addView(tile,new LinearLayout.LayoutParams(dp(64),dp(64)));
      TextView t=SafariViews.text(a,e.label(),11.5f,430,SafariViews.P.label);t.setGravity(Gravity.CENTER);t.setMaxLines(2);t.setEllipsize(TextUtils.TruncateAt.END);t.setPadding(0,dp(7),0,0);
      cellV.addView(t,new LinearLayout.LayoutParams(-1,-2));
      cellV.setContentDescription(e.label());cellV.setOnClickListener(v->{Haptics.tick(v);a.openFromStart(e.url);});
      cellV.setOnLongClickListener(v->{Haptics.pick(v);tileMenu(v,e,favorites);return true;});
      StudioMotion.press(cellV,0.92f);
      GridLayout.LayoutParams lp=new GridLayout.LayoutParams();lp.width=cell;g.addView(cellV,lp);
    }
    return g;
  }
  void tileMenu(View v,SafariStore.Entry e,boolean favorite){
    ArrayList<SafariViews.Item> it=new ArrayList<>();
    it.add(new SafariViews.Item("Open in New Tab","newtab",()->a.openInNewTab(e.url,false)));
    it.add(new SafariViews.Item("Copy Link","copy",()->a.copy(e.url)));
    it.add(new SafariViews.Item("Share…","share",()->a.share(e.url,e.label())));
    it.add(SafariViews.Item.divider());
    if(favorite)it.add(new SafariViews.Item("Remove from Favorites","trash",()->a.store.removeBookmark(e.url)).red());
    else{it.add(new SafariViews.Item("Add to Favorites","star",()->a.store.addBookmark(e.url,e.title)));it.add(new SafariViews.Item("Remove","trash",()->a.store.deleteHistory(e.url)).red());}
    a.menu(SafariViews.rectIn(v,a.overlay),it,false);
  }

  // ---------------------------------------------------------------------------------------------------------------
  void suggestions(){
    String engine=SafariStore.ENGINES[a.store.engine()];
    String resolved=a.store.resolve(query);boolean address=resolved!=null&&!resolved.startsWith(SafariStore.ENGINE_URLS[a.store.engine()]);
    col.addView(SafariViews.caption(a,engine+" Search"));
    LinearLayout g1=SafariViews.group(a);col.addView(g1);
    if(address)SafariViews.addRow(a,g1,row("globe",SafariStore.stripScheme(resolved),"Go to website",()->a.submitAddress(query)),56);
    SafariViews.addRow(a,g1,row("search",query,null,()->a.loadInActive(a.store.searchUrl(query))),56);
    ArrayList<SafariStore.Entry> hits=a.store.search(query,8);
    if(!hits.isEmpty()){
      col.addView(SafariViews.caption(a,"Bookmarks and History"));LinearLayout g2=SafariViews.group(a);col.addView(g2);
      for(SafariStore.Entry e:hits)SafariViews.addRow(a,g2,entryRow(e),56);
    }
    if(a.hasPage()){col.addView(SafariViews.caption(a,"On This Page"));LinearLayout g3=SafariViews.group(a);col.addView(g3);
      SafariViews.addRow(a,g3,row("find","Find “"+query+"”",null,()->a.startFind(query)),56);}
    View spacer=new View(a);col.addView(spacer,new LinearLayout.LayoutParams(-1,dp(30)));
  }
  View row(String glyph,String title,String sub,Runnable run){
    LinearLayout r=new LinearLayout(a);r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(dp(16),dp(11),dp(16),dp(11));r.setMinimumHeight(dp(50));
    ImageView g=new ImageView(a);g.setImageDrawable(SafariViews.icon(glyph,SafariViews.P.label2));r.addView(g,new LinearLayout.LayoutParams(dp(22),dp(22)));
    LinearLayout words=new LinearLayout(a);words.setOrientation(LinearLayout.VERTICAL);words.setPadding(dp(18),0,0,0);
    TextView t=SafariViews.text(a,"",16.5f,430,SafariViews.P.label);t.setText(highlight(title));t.setSingleLine();t.setEllipsize(TextUtils.TruncateAt.END);words.addView(t);
    if(sub!=null){TextView s=SafariViews.text(a,sub,13,430,SafariViews.P.label2);s.setSingleLine();s.setPadding(0,dp(2),0,0);words.addView(s);}
    r.addView(words,new LinearLayout.LayoutParams(0,-2,1));
    r.setBackground(SafariViews.pressable(0,0));r.setOnClickListener(v->{Haptics.tick(v);run.run();});r.setContentDescription(title+(sub==null?"":", "+sub));
    return r;
  }
  View entryRow(SafariStore.Entry e){
    LinearLayout r=new LinearLayout(a);r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(dp(14),dp(9),dp(16),dp(9));r.setMinimumHeight(dp(56));
    SafariViews.Tile tile=new SafariViews.Tile(a);tile.set(e.url,a.store.icon(e.url));r.addView(tile,new LinearLayout.LayoutParams(dp(28),dp(28)));
    LinearLayout words=new LinearLayout(a);words.setOrientation(LinearLayout.VERTICAL);words.setPadding(dp(14),0,0,0);
    TextView t=SafariViews.text(a,"",16,430,SafariViews.P.label);t.setText(highlight(e.label()));t.setSingleLine();t.setEllipsize(TextUtils.TruncateAt.END);words.addView(t);
    TextView s=SafariViews.text(a,"",13,430,SafariViews.P.label2);s.setText(highlight(SafariStore.stripScheme(e.url)));s.setSingleLine();s.setEllipsize(TextUtils.TruncateAt.MIDDLE);s.setPadding(0,dp(2),0,0);words.addView(s);
    r.addView(words,new LinearLayout.LayoutParams(0,-2,1));
    if(a.store.isBookmarked(e.url)){ImageView b=new ImageView(a);b.setImageDrawable(SafariViews.icon("book",SafariViews.P.label3));r.addView(b,new LinearLayout.LayoutParams(dp(16),dp(16)));}
    r.setBackground(SafariViews.pressable(0,0));r.setOnClickListener(v->{Haptics.tick(v);a.loadInActive(e.url);});r.setContentDescription(e.label());
    return r;
  }
  /** Matched words in the label colour, the rest dimmed, as Safari does in suggestions. */
  CharSequence highlight(String s){
    if(query.isEmpty())return s;SpannableStringBuilder b=new SpannableStringBuilder(s);String low=s.toLowerCase(java.util.Locale.ROOT);
    b.setSpan(new ForegroundColorSpan(SafariViews.P.label2),0,s.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    for(String w:query.toLowerCase(java.util.Locale.ROOT).split("\\s+")){if(w.isEmpty())continue;int i=low.indexOf(w);if(i>=0)b.setSpan(new ForegroundColorSpan(SafariViews.P.label),i,i+w.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);}
    return b;
  }
}
