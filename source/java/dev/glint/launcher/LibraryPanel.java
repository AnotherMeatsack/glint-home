package dev.glint.launcher;

import android.content.Context;
import android.content.Intent;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.provider.Settings;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;

/**
 * App Library, after iPhone's: category folders in two columns (Suggestions, Recently Added, then categories by use);
 * on wide windows, as on iPad, the folders stay phone-size and the shelf gains columns.
 * A folder shows three apps you can open directly and a cluster of the next four that opens the whole folder, which
 * grows out of its tile into a large glass panel. The search capsule switches to the alphabetical list with a letter
 * scrubber that ticks under the thumb; Cancel or Back returns to the folders.
 *
 * Slides in past Home's last page following the finger, and slides back the same way: drag right from anywhere on it
 * (not just the edge) and it follows you out. Long-press an icon to add it to Home or open App Info.
 */
final class LibraryPanel extends Overlay {
  final Host host;final EditText field;final ListView list;final Scrubber scrubber;final FrameLayout column;LensGlass capsuleGlass,doneGlass;View edgeFade;LinearLayout head;
  final ArrayList<Object> rows=new ArrayList<>();   // String header or SearchPanel.AppMatch
  final ArrayList<String> letters=new ArrayList<>();final HashMap<String,Integer> letterRow=new HashMap<>();
  final BaseAdapter adapter;

  // Folders
  final FrameLayout listHost;final BounceScroll shelfScroll;final LinearLayout shelf;final ImageView done;final TextView cancel;
  /** Tile side when the Library opened, the large icon cell (the same pixel size as Home's icons, so they share the icon cache) and the mini icon. */
  final int tileW,iconPx,miniPx;
  /** Side margin of the shelf and the space between folder columns. */
  final int gutter,gap;
  /** Phones (narrower than WIDE_DP): two folder columns in a column at most COLUMN_DP wide, centered. */
  static final int COLUMN_DP=520;
  /**
   * Wide windows (tablets, unfolded foldables, wide split screen), as on iPadOS: the folders keep the size a phone-width
   * window (PHONE_DP) gives them, never larger, and the shelf adds columns instead, three or four, in a centered column
   * just wide enough for them and never wider than WIDE_COLUMN_DP.
   */
  static final int WIDE_DP=600,PHONE_DP=412,WIDE_COLUMN_DP=900;
  /** Folder columns the shelf's rows are built with. Follows the panel's width, so a rotation or unfold regroups the same tiles. */
  int columns;
  boolean wide(int w){return w>=Glint.dp(getContext(),WIDE_DP);}
  /** The folder tile a phone-width window gets; the wide layout's tiles are never bigger. */
  int phoneTile(){return (Glint.dp(getContext(),PHONE_DP)-2*gutter-gap)/2;}
  /** Room for tiles and the gaps between them on a wide window. */
  int wideRoom(int w){return Math.min(w,Glint.dp(getContext(),WIDE_COLUMN_DP))-2*gutter;}
  /** How many folder columns a panel this wide shows. */
  int columnsFor(int w){
    if(!wide(w))return 2;
    // A near fit still gets its column (tiles give up to 3%), so an 800 dp portrait tablet shows four, not three.
    return Math.max(3,Math.min(4,(wideRoom(w)+gap)/(Math.round(phoneTile()*0.97f)+gap)));
  }
  /** Tile side on a wide window: phone size, or a little less when that's what it takes to fit the columns. */
  int wideTile(int w,int n){return Math.min(phoneTile(),(wideRoom(w)-(n-1)*gap)/n);}
  /** The shelf's column for a panel this wide: phone-width on phones; on wide windows just wide enough for its folder columns. */
  int columnWidth(int w){
    if(!wide(w))return Math.min(w,Glint.dp(getContext(),COLUMN_DP));
    int n=columnsFor(w);return Math.min(w,2*gutter+n*wideTile(w,n)+(n-1)*gap);
  }
  @Override protected void onMeasure(int ws,int hs){
    if(column!=null){
      int full=MeasureSpec.getSize(ws);
      // In book posture the Library reads on the right-hand page (it's the page after your last), clear of the crease.
      int[] half=bookHalf(Float.MAX_VALUE,full);int w=half==null?full:half[1]-half[0];
      LayoutParams lp=(LayoutParams)column.getLayoutParams();lp.width=columnWidth(w);
      if(half==null){lp.gravity=Gravity.CENTER_HORIZONTAL;lp.leftMargin=0;}
      else{lp.gravity=Gravity.LEFT;lp.leftMargin=half[0]+Math.max(0,(w-lp.width)/2);}
      // Resized while open (rotation, unfold, split screen): the same folder tiles regroup for the new width, before
      // anything is measured, so no frame shows the old rows squeezed or stretched.
      if(w>0){int n=columnsFor(w);if(n!=columns){columns=n;arrange();}}
    }
    super.onMeasure(ws,hs);
  }
  String folderSig="";int foldersFor=-1;boolean foldersLoaded;
  View[] cells=new View[0];
  boolean listMode;Expanded expanded;Overlay.IconMenu menu;
  // Take unbatched contact positions, but update the glass and folder views once per display frame.
  private float dragPosition;
  private boolean dragFramePending;
  private final Runnable dragFrame=this::finishDragFrame;
  void dragTo(float position){
    dragPosition=position;
    if(!dragFramePending){dragFramePending=true;postOnAnimation(dragFrame);}
  }
  void finishDragFrame(){
    if(!dragFramePending)return;
    removeCallbacks(dragFrame);dragFramePending=false;progress.snapQuiet(dragPosition);
  }
  LibraryPanel(Context c,Host host){
    super(c);this.host=host;recede=0f;   // Home doesn't recede: it slides away to the left, page-like (HomeActivity.applyFocus)
    setBackgroundColor(0);
    gutter=Glint.dp(c,22);gap=Glint.dp(c,22);
    // Tiles size from the window (split screen, tablets, folds), never the whole display: on a phone inside a column that
    // stays phone-width; on a wide window at phone size, with more columns.
    int window=c instanceof android.app.Activity?((android.app.Activity)c).getWindowManager().getCurrentWindowMetrics().getBounds().width():getResources().getDisplayMetrics().widthPixels;
    columns=columnsFor(window);
    tileW=wide(window)?wideTile(window,columns):Math.max(Glint.dp(c,120),(Math.min(window,Glint.dp(c,COLUMN_DP))-2*gutter-gap)/2);
    iconPx=Math.min(Glint.dp(c,60),Math.round(tileW*0.36f));
    miniPx=Math.round(iconPx*0.39f);

    // The folders fill the page and scroll under a floating Liquid Glass search bar, as on iPhone (no hard edge).
    column=new FrameLayout(c);addView(column,new LayoutParams(-1,-1));
    // The search capsule is the title, as on iPhone.
    head=new LinearLayout(c);head.setGravity(Gravity.CENTER_VERTICAL);head.setPadding(gutter,0,gutter,0);
    capsuleGlass=new LensGlass(c,null,-1,0x38000000);LiquidGlass.apply(capsuleGlass,24,LiquidGlass.Style.CLEAR,0x24101014).dimmer=this::scrim;   // radius = half the 48dp height, matching the lens layer
    capsuleGlass.blurDp=1.5f;   // clear glass: the folders scrolling under the bar stay recognisable as they bend through its rim
    LinearLayout capsule=new LinearLayout(c);capsule.setGravity(Gravity.CENTER_VERTICAL);capsule.setPadding(Glint.dp(c,13),0,Glint.dp(c,10),0);capsuleGlass.addView(capsule,new FrameLayout.LayoutParams(-1,-1));
    capsuleGlass.setOnClickListener(v->setListMode(true));StudioMotion.press(capsuleGlass,0.97f);
    ImageView glass=new ImageView(c);glass.setImageDrawable(Glyphs.make(c,"search",Glint.INK2));capsule.addView(glass,new LinearLayout.LayoutParams(Glint.dp(c,18),Glint.dp(c,18)));
    field=new EditText(c);Glint.style(field,16,450,Glint.INK);field.setHint("Library");field.setHintTextColor(Glint.INK2);field.setBackground(null);field.setSingleLine();field.setPadding(Glint.dp(c,8),Glint.dp(c,10),Glint.dp(c,4),Glint.dp(c,10));
    field.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_GO);field.setContentDescription("Search "+host.apps().size()+" apps");
    // Not focusable until tapped: a focus handed back by a closing surface must not flip the library into its list.
    field.setFocusable(false);field.setFocusableInTouchMode(false);field.setOnClickListener(v->setListMode(true));
    capsule.setOnClickListener(v->setListMode(true));
    capsule.addView(field,new LinearLayout.LayoutParams(0,-2,1));
    head.addView(capsuleGlass,new LinearLayout.LayoutParams(0,Glint.dp(c,48),1));
    done=new ImageView(c);done.setImageDrawable(Glyphs.make(c,"close",Glint.INK));done.setPadding(Glint.dp(c,13),Glint.dp(c,13),Glint.dp(c,13),Glint.dp(c,13));done.setContentDescription("Close Library");done.setOnClickListener(v->close());
    doneGlass=new LensGlass(c,null,-1,0x38000000);LiquidGlass.apply(doneGlass,24,LiquidGlass.Style.CLEAR,0x24101014).dimmer=this::scrim;doneGlass.addView(done,new FrameLayout.LayoutParams(-1,-1));StudioMotion.press(doneGlass,0.9f);
    LinearLayout.LayoutParams dp=new LinearLayout.LayoutParams(Glint.dp(c,48),Glint.dp(c,48));dp.leftMargin=Glint.dp(c,10);head.addView(doneGlass,dp);
    cancel=Glint.text(c,"Cancel",16,520,Glint.INK);cancel.setPadding(Glint.dp(c,14),Glint.dp(c,12),Glint.dp(c,2),Glint.dp(c,12));cancel.setOnClickListener(v->setListMode(false));StudioMotion.press(cancel);cancel.setVisibility(GONE);
    head.addView(cancel);
    FrameLayout body=new FrameLayout(c);column.addView(body,new FrameLayout.LayoutParams(-1,-1));
    // Scroll edge: the page darkens softly toward the top so the status bar and the bar stay calm over busy icons.
    edgeFade=new View(c);edgeFade.setBackground(new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0xD90A0A0C,0x990A0A0C,0x330A0A0C,0x000A0A0C}));
    edgeFade.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);addView(edgeFade,0,new FrameLayout.LayoutParams(-1,Glint.dp(c,140),Gravity.TOP));edgeFade.setAlpha(0);
    column.addView(head,new FrameLayout.LayoutParams(-1,-2,Gravity.TOP));head.setClipChildren(false);head.setClipToPadding(false);column.setClipChildren(false);
    shelfScroll=new BounceScroll(c);shelfScroll.onTopPull(()->host.beginLibrarySearch(this));shelfScroll.setVerticalScrollBarEnabled(false);shelfScroll.setClipToPadding(false);
    shelf=new LinearLayout(c);shelf.setOrientation(LinearLayout.VERTICAL);shelf.setPadding(gutter,Glint.dp(c,8),gutter,Glint.dp(c,24));
    shelfScroll.addView(shelf,new FrameLayout.LayoutParams(-1,-2));
    body.addView(shelfScroll,new FrameLayout.LayoutParams(-1,-1));

    listHost=new FrameLayout(c);listHost.setVisibility(GONE);listHost.setAlpha(0);body.addView(listHost,new FrameLayout.LayoutParams(-1,-1));
    list=new BounceList(c);list.setOverScrollMode(View.OVER_SCROLL_NEVER);list.setDivider(null);list.setVerticalScrollBarEnabled(false);list.setClipToPadding(false);list.setSelector(new ColorDrawable(0));list.setPadding(Glint.dp(c,20),0,Glint.dp(c,34),Glint.dp(c,24));
    listHost.addView(list,new FrameLayout.LayoutParams(-1,-1));
    scrubber=new Scrubber(c);listHost.addView(scrubber,new FrameLayout.LayoutParams(Glint.dp(c,28),-1,Gravity.END));
    adapter=new BaseAdapter(){
      public int getCount(){return rows.size();}public Object getItem(int i){return rows.get(i);}public long getItemId(int i){return i;}
      public int getViewTypeCount(){return 2;}public int getItemViewType(int i){return rows.get(i) instanceof String?0:1;}
      public boolean isEnabled(int i){return !(rows.get(i) instanceof String);}
      public View getView(int i,View recycled,ViewGroup parent){
        Object o=rows.get(i);
        if(o instanceof String){TextView t=recycled instanceof TextView?(TextView)recycled:Glint.caps(c,"",Glint.INK3);t.setText((String)o);t.setPadding(Glint.dp(c,2),Glint.dp(c,18),0,Glint.dp(c,6));return t;}
        Row r=recycled instanceof Row?(Row)recycled:new Row(c);r.bind((SearchPanel.AppMatch)o);return r;
      }
    };
    list.setAdapter(adapter);
    list.setOnScrollListener(new AbsListView.OnScrollListener(){public void onScrollStateChanged(AbsListView v,int s){if(s!=SCROLL_STATE_IDLE)hideKeyboard();}public void onScroll(AbsListView v,int f,int n,int t){}});
    field.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int b,int d){}public void onTextChanged(CharSequence s,int a,int b,int d){fill(s.toString());if(s.length()>0&&!listMode)setListMode(true);}public void afterTextChanged(Editable e){}});
    // A hardware Enter reaches this twice (down, then up): launch once, on the down.
    // Return opens the first real match; a typo match only for one word of six letters or more, as in Search.
    field.setOnEditorActionListener((v,id,e)->{if(e!=null&&e.getAction()!=KeyEvent.ACTION_DOWN)return true;
      String typed=SearchIndex.fold(field.getText().toString().trim());boolean longWord=typed.indexOf(' ')<0&&typed.length()>=6;
      for(Object o:rows)if(o instanceof SearchPanel.AppMatch){SearchPanel.AppMatch m=(SearchPanel.AppMatch)o;if(m.typo&&!longWord)continue;close();host.launch(m.app.pkg,null);return true;}return false;});
    setOnApplyWindowInsetsListener((v,in)->{android.graphics.Insets s=in.getInsets(WindowInsets.Type.systemBars());android.graphics.Insets ime=in.getInsets(WindowInsets.Type.ime());
      int headTop=s.top+Glint.dp(c,14),under=headTop+Glint.dp(c,48)+Glint.dp(c,16);int bottom=Math.max(s.bottom,ime.bottom)+Glint.dp(c,24);
      FrameLayout.LayoutParams hl=(FrameLayout.LayoutParams)head.getLayoutParams();hl.topMargin=headTop;head.setLayoutParams(hl);
      edgeFade.getLayoutParams().height=under+Glint.dp(c,10);edgeFade.setLayoutParams(edgeFade.getLayoutParams());
      list.setPadding(list.getPaddingLeft(),under,list.getPaddingRight(),bottom);shelf.setPadding(shelf.getPaddingLeft(),under,shelf.getPaddingRight(),bottom);
      ((FrameLayout.LayoutParams)scrubber.getLayoutParams()).topMargin=under;return in;});
    // The search bar is real glass over the shelf: folders scrolling under it bend and split colour through its rim.
    capsuleGlass.setSource(shelfScroll);doneGlass.blurDp=1.5f;doneGlass.setSource(shelfScroll);
    fill("");
    // Categories and install dates are looked up off the main thread now, so they're likely ready when the folders build.
    if(!AppCategories.fresh(host.apps()))AppCategories.refresh(c,host.apps(),this::regroup);
    // Built a frame later: the panel is often created mid-drag, and the first frame should only have to slide in.
    post(()->{if(isAttachedToWindow()&&!closing)loadFolders();});
  }

  // ============================================================================================
  // Alphabetical list (search)
  // ============================================================================================

  // A renamed app's old name and the alias destinations land a moment after the index: re-rank a query once.
  final Runnable reindexed=this::reindexed;
  void reindexed(){if(isAttachedToWindow()&&!closing&&field.getText().toString().trim().length()>0)fill(field.getText().toString());}
  void fill(String raw){
    String q=SearchIndex.fold(raw);
    rows.clear();letters.clear();letterRow.clear();
    ArrayList<SearchPanel.AppMatch> matches=new ArrayList<>();
    if(!q.isEmpty()){
      // The same index and order as Search, usage boost included, so a query ranks identically in both places.
      SearchIndex index=SearchIndex.of(getContext(),host.apps());index.whenReady(reindexed);
      matches=index.rank(q,new SearchIndex.Boost(host));
    }else{
      // The plain list needs no index: the Library is often built mid-drag, and this keeps that frame light.
      for(Host.App a:host.apps())matches.add(new SearchPanel.AppMatch(a,0,null));
      // Letters first, then everything else in one # bucket at the end, like iPhone.
      HashMap<String,Integer> used=new HashMap<>();for(SearchPanel.AppMatch m:matches)used.put(m.app.pkg,host.launches(m.app.pkg));   // once per app, not per comparison
      ArrayList<SearchPanel.AppMatch> recent=new ArrayList<>(matches);recent.removeIf(m->used.get(m.app.pkg)==0);recent.sort((x,y)->Integer.compare(used.get(y.app.pkg),used.get(x.app.pkg)));
      if(!recent.isEmpty()){rows.add("Recent");for(int i=0;i<Math.min(4,recent.size());i++)rows.add(recent.get(i));}
      matches.sort((a,b)->{String x=a.app.name,y=b.app.name;boolean lx=!x.isEmpty()&&Character.isLetter(x.charAt(0)),ly=!y.isEmpty()&&Character.isLetter(y.charAt(0));return lx!=ly?(lx?-1:1):x.compareToIgnoreCase(y);});
    }
    String last=null;
    for(SearchPanel.AppMatch match:matches){
      if(q.isEmpty()){
        Host.App a=match.app;
        String L=a.name.isEmpty()?"#":a.name.substring(0,1).toUpperCase(Locale.US);if(!Character.isLetter(L.charAt(0)))L="#";
        if(!L.equals(last)){letterRow.put(L,rows.size());letters.add(L);rows.add(L);last=L;}
      }
      rows.add(match);
    }
    scrubber.setVisibility(q.isEmpty()?VISIBLE:GONE);scrubber.invalidate();
    adapter.notifyDataSetChanged();
    // Home reloads its app list on installs and removals and calls back here: regroup when it changes.
    if(foldersLoaded&&host.apps().size()!=foldersFor)loadFolders();
  }

  void refreshPins(){adapter.notifyDataSetChanged();}

  /** Search mode shows the alphabetical list; folders otherwise. */
  /** How dark the Library's own scrim is right now (0..1): the glass on it dims to match. */
  double scrim(){android.graphics.drawable.Drawable b=getBackground();return b instanceof ColorDrawable?((ColorDrawable)b).getAlpha()/255.0:0;}

  void setListMode(boolean on){
    if(on==listMode){if(on)focusField();return;}
    listMode=on;
    if(on){
      if(expanded!=null)expanded.dismissNow();
      fade(listHost,1);fade(shelfScroll,0);doneGlass.setVisibility(GONE);cancel.setVisibility(VISIBLE);capsuleGlass.setSource(list);
      field.setFocusable(true);field.setFocusableInTouchMode(true);focusField();
    }else{
      field.setText("");hideKeyboard();field.clearFocus();field.setFocusable(false);field.setFocusableInTouchMode(false);
      fade(shelfScroll,1);fade(listHost,0);cancel.setVisibility(GONE);doneGlass.setVisibility(VISIBLE);capsuleGlass.setSource(shelfScroll);
      list.setSelection(0);
    }
  }
  void focusField(){
    field.requestFocus();
    WindowInsetsController ic=getWindowInsetsController();
    if(ic!=null)ic.show(WindowInsets.Type.ime());
    else{android.view.inputmethod.InputMethodManager imm=getContext().getSystemService(android.view.inputmethod.InputMethodManager.class);if(imm!=null)imm.showSoftInput(field,0);}
  }
  static void fade(View v,float to){
    if(to>0)v.setVisibility(VISIBLE);
    Spring.on(v,Spring.ALPHA).tune(Spring.SNAPPY).to(to,to>0?null:()->v.setVisibility(GONE));
  }

  // ============================================================================================
  // Folders
  // ============================================================================================

  void loadFolders(){
    List<Host.App> apps=host.apps();
    foldersLoaded=true;foldersFor=apps.size();
    buildFolders(AppCategories.folders(apps,host));
    // Declared categories and install dates come from PackageManager, off the main thread, once per package.
    if(!AppCategories.fresh(apps))AppCategories.refresh(getContext(),apps,this::regroup);
  }
  /** PackageManager answered: regroup (a no-op when nothing moved). */
  void regroup(){if(foldersLoaded&&isAttachedToWindow()&&!closing)buildFolders(AppCategories.folders(host.apps(),host));}

  void buildFolders(ArrayList<AppCategories.Folder> folders){
    String sig=AppCategories.signature(folders);
    if(sig.equals(folderSig))return;
    folderSig=sig;
    if(expanded!=null)expanded.dismissNow();
    cells=new View[folders.size()];
    for(int i=0;i<folders.size();i++)cells[i]=cell(folders.get(i));
    arrange();
  }

  /**
   * Puts the folder cells in rows of {@link #columns}, equal widths with a gap between them, the last row filled out with
   * blanks. The cells themselves are kept, so regrouping on a resize neither rebuilds the tiles nor reloads their icons.
   */
  void arrange(){
    Context c=getContext();
    for(int i=0;i<shelf.getChildCount();i++)if(shelf.getChildAt(i) instanceof ViewGroup)((ViewGroup)shelf.getChildAt(i)).removeAllViews();
    shelf.removeAllViews();
    int n=columns;LinearLayout row=null;
    for(int i=0,slots=(cells.length+n-1)/n*n;i<slots;i++){
      int k=i%n;
      if(k==0){row=new LinearLayout(c);row.setPadding(0,0,0,Glint.dp(c,18));shelf.addView(row,new LinearLayout.LayoutParams(-1,-2));}
      boolean blank=i>=cells.length;
      LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,blank?1:-2,1);if(k>0)lp.leftMargin=gap/2;if(k<n-1)lp.rightMargin=gap/2;
      row.addView(blank?new View(c):cells[i],lp);
    }
  }

  /** One folder: the glass tile and its name. */
  View cell(AppCategories.Folder f){
    Context c=getContext();
    LinearLayout cell=new LinearLayout(c){@Override public boolean hasOverlappingRendering(){return false;}};   // fades without an offscreen layer
    cell.setOrientation(LinearLayout.VERTICAL);cell.setGravity(Gravity.CENTER_HORIZONTAL);
    FolderTile tile=new FolderTile(c,f);cell.addView(tile,new LinearLayout.LayoutParams(-1,-2));
    TextView name=Glint.text(c,f.name,12.5f,560,Glint.INK2);name.setGravity(Gravity.CENTER);name.setMaxLines(1);name.setEllipsize(TextUtils.TruncateAt.END);
    name.setPadding(Glint.dp(c,4),Glint.dp(c,8),Glint.dp(c,4),Glint.dp(c,2));name.setOnClickListener(v->expand(tile));name.setContentDescription("Open "+f.name);
    cell.addView(name,new LinearLayout.LayoutParams(-1,-2));
    return cell;
  }

  @Override protected void onDetachedFromWindow(){removeCallbacks(dragFrame);dragFramePending=false;if(vt!=null){vt.recycle();vt=null;}super.onDetachedFromWindow();}

  void expand(FolderTile t){
    if(expanded!=null||closing||listMode||t.folder.apps.isEmpty())return;
    if(t.cluster!=null)Spring.on(t.cluster,Spring.SCALE).snap(1);
    column.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    expanded=new Expanded(getContext(),t);
    addView(expanded,indexOfChild(column)+1,new LayoutParams(-1,-1));
  }

  // ============================================================================================
  // Icons
  // ============================================================================================

  void bind(ImageView iv,String pkg,int px){
    Bitmap b=host.cachedIcon(pkg,px);
    iv.setTag(pkg);
    if(b!=null)iv.setImageBitmap(b);
    else{iv.setImageDrawable(null);host.icon(pkg,px,bm->{if(pkg.equals(iv.getTag()))iv.setImageBitmap(bm);});}
  }
  static Bitmap bitmap(ImageView iv){Drawable d=iv==null?null:iv.getDrawable();return d instanceof BitmapDrawable?((BitmapDrawable)d).getBitmap():null;}

  /** An icon you can open, press and long-press. */
  ImageView appIcon(Host.App a){
    ImageView iv=new ImageView(getContext());iv.setScaleType(ImageView.ScaleType.FIT_XY);bind(iv,a.pkg,iconPx);
    PenHover.mark(iv);iv.setContentDescription(a.name);
    iv.setOnClickListener(v->open(a,iv));iv.setOnLongClickListener(v->{showMenu(a,iv);return true;});
    StudioMotion.press(iv,0.9f);
    return iv;
  }
  void open(Host.App a,View from){if(closing)return;close();host.launch(a.pkg,from);}

  void showMenu(Host.App a,ImageView iv){
    if(menu!=null||closing)return;
    Spring.on(iv,Spring.SCALE).snap(1);
    Bitmap b=bitmap(iv);if(b==null)b=host.cachedIcon(a.pkg,iconPx);if(b==null)return;
    Context c=getContext();
    ArrayList<Overlay.IconMenu.Action> actions=new ArrayList<>();
    if(!host.pinned(a.pkg))actions.add(new Overlay.IconMenu.Action("Add to Home",Glyphs.make(c,"plus",Glint.INK),()->{host.pin(a.name,a.pkg);refreshPins();},false));
    if(!a.pkg.startsWith("@"))actions.add(new Overlay.IconMenu.Action("App Info",Glyphs.make(c,"info",Glint.INK),()->{
      try{c.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+a.pkg)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));}catch(Exception ignored){}
    },false));
    if(actions.isEmpty())return;
    int[] at=new int[2];iv.getLocationOnScreen(at);
    Rect r=new Rect(at[0],at[1],at[0]+iv.getWidth(),at[1]+iv.getHeight());
    Haptics.pick(iv);
    hideKeyboard();
    Overlay.IconMenu m=new Overlay.IconMenu(c,b,r,actions);menu=m;
    // The lifted copy stands in for the icon while the menu is up (hidden with visibility, never alpha).
    iv.setVisibility(INVISIBLE);
    m.onClosed=()->{iv.setVisibility(VISIBLE);if(menu==m)menu=null;};
    m.open(this);
  }

  // ---- Swipe right anywhere to go back to Home ----
  float downX,downY,startP,furthestSwipeX;boolean swiping,swipedOut,verticalSwipe,cancellingSwipeChild;VelocityTracker vt;long lastSwipeMoveAt;final int slop=android.view.ViewConfiguration.get(getContext()).getScaledTouchSlop();
  @Override public boolean dispatchTouchEvent(MotionEvent e){
    if(expanded!=null||menu!=null||closing)return super.dispatchTouchEvent(e);
    // A caught ScrollView fling/bounce can disallow normal parent interception on DOWN.
    // Resolve a new swipe here, before dispatching to that child, just like Home paging.
    switch(e.getActionMasked()){
      case MotionEvent.ACTION_DOWN:downX=furthestSwipeX=e.getRawX();downY=e.getRawY();swiping=false;verticalSwipe=false;if(vt!=null)vt.recycle();vt=VelocityTracker.obtain();break;
      case MotionEvent.ACTION_MOVE:{
        furthestSwipeX=Math.max(furthestSwipeX,e.getRawX());
        float dx=e.getRawX()-downX,dy=e.getRawY()-downY;
        if(!swiping&&!verticalSwipe){
          if(Math.abs(dx)>slop&&Math.abs(dx)>Math.abs(dy)*1.3f){
            swiping=true;downX=e.getRawX();startP=p;progress.stop();hideKeyboard();
            MotionEvent cancel=MotionEvent.obtain(e);cancel.setAction(MotionEvent.ACTION_CANCEL);
            cancellingSwipeChild=true;try{super.dispatchTouchEvent(cancel);}finally{cancellingSwipeChild=false;cancel.recycle();}
            if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);
          }else if(Math.abs(dy)>slop)verticalSwipe=true;
        }
        break;
      }
    }
    if(vt!=null){
      int action=e.getActionMasked();
      // Input resampling can extrapolate the final MOVE past the finger's lift position.
      // Do not turn that tiny UP correction into a backwards fling; a held finger stops.
      if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){if(action==MotionEvent.ACTION_CANCEL||e.getEventTime()-lastSwipeMoveAt>120)vt.clear();}
      else{lastSwipeMoveAt=e.getEventTime();MotionEvent screen=MotionEvent.obtain(e);screen.offsetLocation(e.getRawX()-e.getX(),e.getRawY()-e.getY());vt.addMovement(screen);screen.recycle();}
    }
    return swiping?onTouchEvent(e):super.dispatchTouchEvent(e);
  }
  @Override public boolean onTouchEvent(MotionEvent e){
    if(cancellingSwipeChild)return true;
    if(!swiping)return super.onTouchEvent(e);
    float w=Math.max(1,getWidth());
    switch(e.getActionMasked()){
      case MotionEvent.ACTION_MOVE:{float np=startP-(e.getRawX()-downX)/w;if(np>1)np=1+rubber(np-1);progress.snapQuiet(Math.max(0,np));return true;}
      case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:{
        float v=0;if(vt!=null){vt.computeCurrentVelocity(1000);v=vt.getXVelocity();}
        swiping=false;
        float reversal=furthestSwipeX-e.getRawX();
        boolean reversed=v<-500&&reversal>Math.max(slop*2,Glint.dp(getContext(),18));
        boolean fastRight=v>700&&e.getRawX()-downX>slop;
        if(e.getActionMasked()==MotionEvent.ACTION_UP&&!reversed&&(fastRight||p<0.6f)){swipedOut=true;progress.velocity=-Math.max(0,v)/w;close();}
        else progress.tune(BounceScroll.BACK).fling(1,-v/w,null);
        return true;
      }
    }
    return true;
  }

  @Override void apply(float v){
    // Like iPhone's App Library: a page that slides in 1:1 with the finger (Home slides out the other way), and
    // rubber-bands if you keep pulling past it.
    float k=Math.max(0,Math.min(1,v));
    // Lighter when the glass can bend the wallpaper (so the bending reads); as dark as before when it can't.
    int top=(!LiquidGlass.available()||GlassWallpaper.blind())?190:150;
    setBackgroundColor(Color.argb(Math.round(top*k),0,0,0));edgeFade.setAlpha(k);
    column.setTranslationX(v>=1?-(v-1)*getWidth():(1-k)*getWidth());column.setAlpha(expanded==null?1:1-Glint.clamp(expanded.m,0,1));
    if(expanded!=null){expanded.setTranslationX(column.getTranslationX());}
  }
  /** iOS's rubber band, in page widths: resistance grows the further you pull. */
  static float rubber(float x){return (1-1/(x*0.55f/0.5f+1))*0.5f*0.6f;}
  @Override void scrollToTop(){if(listMode)list.smoothScrollToPositionFromTop(0,0,260);else shelfScroll.smoothScrollTo(0,0);}
  void hideKeyboard(){WindowInsetsController ic=getWindowInsetsController();if(ic!=null)ic.hide(WindowInsets.Type.ime());}
  @Override float[] closePreset(){return Spring.PAGE_SETTLE;}
  @Override void close(){finishDragFrame();hideKeyboard();field.clearFocus();super.close();}
  @Override boolean back(){
    if(menu!=null){menu.close();return true;}
    if(expanded!=null){expanded.collapse();return true;}
    if(listMode){setListMode(false);return true;}
    close();return true;
  }

  /** Rounded rectangle with continuous corners, written into an existing path (Squircle.path, without allocating). */
  // ============================================================================================
  // A folder tile
  // ============================================================================================

  /**
   * Square glass tile. Up to four apps: a 2×2 of full-size icons. More: three icons and, bottom right, a cluster of
   * the next four that opens the folder.
   */
  final class FolderTile extends ViewGroup {
    final AppCategories.Folder folder;final ImageView[] big;final ImageView[] minis;final Cluster cluster;
    FolderTile(Context c,AppCategories.Folder f){
      super(c);folder=f;
      boolean four=f.apps.size()<=4;
      big=new ImageView[four?f.apps.size():3];
      for(int i=0;i<big.length;i++){big[i]=appIcon(f.apps.get(i));addView(big[i]);}
      if(four){cluster=null;minis=new ImageView[0];}
      else{
        cluster=new Cluster(c);minis=new ImageView[Math.min(4,f.apps.size()-3)];
        for(int i=0;i<minis.length;i++){ImageView m=new ImageView(c);m.setScaleType(ImageView.ScaleType.FIT_XY);bind(m,f.apps.get(3+i).pkg,miniPx);minis[i]=m;cluster.addView(m);}
        PenHover.mark(cluster);cluster.setContentDescription("Open "+f.name+", "+f.apps.size()+" apps");cluster.setOnClickListener(v->expand(this));StudioMotion.press(cluster,0.9f);
        addView(cluster);
      }
      setContentDescription(f.name);setOnClickListener(v->expand(this));
    }
    float cornerRadius(){return Squircle.iconRadius(getWidth());}
    /** Shows or hides the icons on the tile, leaving its glass. */
    void contents(boolean on){for(int i=0;i<getChildCount();i++)getChildAt(i).setVisibility(on?VISIBLE:INVISIBLE);}
    @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){
      super.onSizeChanged(w,h,oldW,oldH);
      if(w<=0)return;
      float r=cornerRadius()/getResources().getDisplayMetrics().density;
      // Liquid Glass: the folders bend the wallpaper behind them as the Library slides in and scrolls.
      if(getBackground() instanceof LiquidGlass.Surface){LiquidGlass.Surface g=(LiquidGlass.Surface)getBackground();g.radiusDp=r;g.changed();}
      else{LiquidGlass.Surface g=LiquidGlass.apply(this,r,LiquidGlass.Style.REGULAR,0x1FFFFFFF);g.dimmer=LibraryPanel.this::scrim;}
    }
    int cellSize(int w){return Math.min(iconPx,Math.round(w*0.36f));}
    int margin(int w){return (w-2*cellSize(w))/3;}
    /** Left/top of slot 0…3 (TL, TR, BL, BR). */
    int slotX(int i,int w){int m=margin(w);return m+(i&1)*(cellSize(w)+m);}
    int slotY(int i,int w){int m=margin(w);return m+(i>>1)*(cellSize(w)+m);}
    @Override protected void onMeasure(int ws,int hs){
      int w=MeasureSpec.getSize(ws);setMeasuredDimension(w,w);
      int spec=MeasureSpec.makeMeasureSpec(cellSize(w),MeasureSpec.EXACTLY);
      for(int i=0;i<getChildCount();i++)getChildAt(i).measure(spec,spec);
    }
    @Override protected void onLayout(boolean ch,int l,int t,int r,int b){
      int w=r-l,s=cellSize(w);
      for(int i=0;i<big.length;i++){int x=slotX(i,w),y=slotY(i,w);big[i].layout(x,y,x+s,y+s);}
      if(cluster!=null){int x=slotX(3,w),y=slotY(3,w);cluster.layout(x,y,x+s,y+s);}
    }
    @Override public boolean hasOverlappingRendering(){return false;}
  }

  /** Four small icons in the space of one. */
  final class Cluster extends ViewGroup {
    Cluster(Context c){super(c);}
    int mini(int s){return Math.round(s*0.39f);}
    int inset(int s){return Math.round(s*0.06f);}
    int slot(int i,int s,boolean x){int m=mini(s),in=inset(s),g=s-2*in-2*m;int k=x?(i&1):(i>>1);return in+k*(m+g);}
    @Override protected void onMeasure(int ws,int hs){
      int s=MeasureSpec.getSize(ws);setMeasuredDimension(s,s);
      int spec=MeasureSpec.makeMeasureSpec(mini(s),MeasureSpec.EXACTLY);
      for(int i=0;i<getChildCount();i++)getChildAt(i).measure(spec,spec);
    }
    @Override protected void onLayout(boolean ch,int l,int t,int r,int b){
      int s=r-l,m=mini(s);
      for(int i=0;i<getChildCount();i++){int x=slot(i,s,true),y=slot(i,s,false);getChildAt(i).layout(x,y,x+m,y+m);}
    }
    @Override public boolean hasOverlappingRendering(){return false;}
  }

  // ============================================================================================
  // An open folder
  // ============================================================================================

  /**
   * The folder grown out of its tile: the glass morphs from the tile's rectangle to a large panel while every visible
   * icon flies from its place in the tile to its place in a four-column grid. One spring drives it all, so it can be
   * reversed at any moment: tap outside, swipe down or press Back to shrink it back into the tile.
   */
  final class Expanded extends FrameLayout {
    final FolderTile tile;final AppCategories.Folder folder;final TextView title;final BounceScroll scroll;final LinearLayout grid;
    final ImageView[] icons;final Spring spring;
    final RectF from=new RectF(),to=new RectF(),cur=new RectF(),dst=new RectF();final Path path=new Path();
    final Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG),rim=new Paint(Paint.ANTI_ALIAS_FLAG),art=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    final float[] start,end;final boolean[] inView;final int[] me=new int[2],at=new int[2];
    final float endRadius;final int margin;
    float m;boolean laidOut,leaving,flying=true,dragging,caught;float downX,downY,startM;VelocityTracker vt;final int slop;

    Expanded(Context c,FolderTile t){
      super(c);tile=t;folder=t.folder;setClickable(true);setWillNotDraw(false);
      slop=ViewConfiguration.get(c).getScaledTouchSlop();margin=Glint.dp(c,18);endRadius=Glint.dp(c,38);
      fill.setColor(0x30FFFFFF);rim.setStyle(Paint.Style.STROKE);rim.setStrokeWidth(Math.max(1,Glint.dp(c,0.6f)));rim.setColor(0x33FFFFFF);
      int n=folder.apps.size();start=new float[n*4];end=new float[n*4];inView=new boolean[n];icons=new ImageView[n];

      title=Glint.text(c,folder.name,28,700,Glint.INK);title.setGravity(Gravity.CENTER);title.setMaxLines(1);title.setEllipsize(TextUtils.TruncateAt.END);title.setPadding(margin,0,margin,0);
      addView(title,new LayoutParams(-1,-2));
      scroll=new BounceScroll(c);scroll.setVerticalScrollBarEnabled(false);
      scroll.setOutlineProvider(new ViewOutlineProvider(){public void getOutline(View v,Outline o){o.setPath(Squircle.path(new RectF(0,0,v.getWidth(),v.getHeight()),endRadius));}});scroll.setClipToOutline(true);
      grid=new LinearLayout(c);grid.setOrientation(LinearLayout.VERTICAL);grid.setPadding(Glint.dp(c,10),Glint.dp(c,20),Glint.dp(c,10),Glint.dp(c,6));
      scroll.addView(grid,new FrameLayout.LayoutParams(-1,-2));
      LinearLayout row=null;
      for(int i=0;i<n;i++){
        if(i%4==0){row=new LinearLayout(c);grid.addView(row,new LinearLayout.LayoutParams(-1,-2));}
        Host.App a=folder.apps.get(i);
        LinearLayout cell=new LinearLayout(c);cell.setOrientation(LinearLayout.VERTICAL);cell.setGravity(Gravity.CENTER_HORIZONTAL);cell.setPadding(0,0,0,Glint.dp(c,16));
        ImageView iv=new ImageView(c);iv.setScaleType(ImageView.ScaleType.FIT_XY);bind(iv,a.pkg,iconPx);iv.setAlpha(0f);icons[i]=iv;
        PenHover.mark(iv);cell.addView(iv,new LinearLayout.LayoutParams(iconPx,iconPx));
        TextView name=Glint.text(c,a.name,11.5f,520,Glint.INK);Today.label(name,11.5f);name.setGravity(Gravity.CENTER);name.setPadding(Glint.dp(c,2),0,Glint.dp(c,2),0);
        LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(-1,Glint.dp(c,16));np.topMargin=Glint.dp(c,7);cell.addView(name,np);
        cell.setContentDescription(a.name);cell.setOnClickListener(v->{if(!leaving)open(a,iv);});cell.setOnLongClickListener(v->{if(leaving)return false;showMenu(a,iv);return true;});
        StudioMotion.press(cell,0.92f);
        row.addView(cell,new LinearLayout.LayoutParams(0,-2,1));
      }
      if(row!=null)for(int k=n%4;k>0&&k<4;k++)row.addView(new View(c),new LinearLayout.LayoutParams(0,1,1));
      addView(scroll,new LayoutParams(-1,-1));
      title.setAlpha(0);scroll.setAlpha(0);
      spring=new Spring(this,0,v->{m=v;morph();},0.001f);
    }

    @Override protected void onMeasure(int ws,int hs){
      // On a wide window the panel spans the shelf's column, not the whole window, so it lines up with the folders.
      int w=MeasureSpec.getSize(ws),h=MeasureSpec.getSize(hs);int pw=(wide(w)?columnWidth(w):w)-2*margin;
      title.measure(MeasureSpec.makeMeasureSpec(w,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(h,MeasureSpec.AT_MOST));
      grid.measure(MeasureSpec.makeMeasureSpec(pw,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));
      int room=h-insetTop()-insetBottom()-title.getMeasuredHeight()-Glint.dp(getContext(),18+40);
      int ph=Math.max(Glint.dp(getContext(),120),Math.min(grid.getMeasuredHeight(),room));
      scroll.measure(MeasureSpec.makeMeasureSpec(pw,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(ph,MeasureSpec.EXACTLY));
      setMeasuredDimension(w,h);
    }
    int insetTop(){WindowInsets in=getRootWindowInsets();return in==null?Glint.dp(getContext(),34):in.getInsets(WindowInsets.Type.systemBars()).top;}
    int insetBottom(){WindowInsets in=getRootWindowInsets();return in==null?Glint.dp(getContext(),16):in.getInsets(WindowInsets.Type.systemBars()).bottom;}
    @Override protected void onLayout(boolean ch,int l,int t,int r,int b){
      int w=r-l,h=b-t;int pw=scroll.getMeasuredWidth(),ph=scroll.getMeasuredHeight(),th=title.getMeasuredHeight(),gapT=Glint.dp(getContext(),18);
      int x=(w-pw)/2,y=(h-ph)/2+Glint.dp(getContext(),24);
      y=Math.max(y,insetTop()+Glint.dp(getContext(),16)+th+gapT);
      scroll.layout(x,y,x+pw,y+ph);title.layout(0,y-th-gapT,w,y-gapT);
      to.set(x,y,x+pw,y+ph);
      measureFlight();
      if(!laidOut){
        laidOut=true;
        tile.contents(false);   // the morph flies the icons from here on; the tile's glass fades with the shelf
        morph();
        spring.tune(Spring.EXPRESSIVE).to(1,this::settled);
      }else morph();
    }

    /** Where each icon starts (its place in the tile) and ends (its place in the grid), in this view's coordinates. */
    void measureFlight(){
      getLocationInWindow(me);
      tile.getLocationInWindow(at);float tx=at[0]-me[0],ty=at[1]-me[1];
      from.set(tx,ty,tx+tile.getWidth(),ty+tile.getHeight());
      // Apps past the cluster grow out of the cluster's last mini icon.
      float hx=from.centerX(),hy=from.centerY();
      for(int i=0;i<icons.length;i++){
        View v=i<tile.big.length?tile.big[i]:(i-tile.big.length<tile.minis.length?tile.minis[i-tile.big.length]:null);
        int o=i*4;
        if(v!=null){
          float ox=tx+v.getLeft(),oy=ty+v.getTop();
          if(v.getParent()==tile.cluster){ox+=tile.cluster.getLeft();oy+=tile.cluster.getTop();}
          start[o]=ox;start[o+1]=oy;start[o+2]=ox+v.getWidth();start[o+3]=oy+v.getHeight();
          if(i==tile.big.length+tile.minis.length-1){hx=(start[o]+start[o+2])/2;hy=(start[o+1]+start[o+3])/2;}
        }else{start[o]=hx;start[o+1]=hy;start[o+2]=hx;start[o+3]=hy;}
      }
      for(int i=tile.big.length+tile.minis.length;i<icons.length;i++){int o=i*4;start[o]=hx;start[o+1]=hy;start[o+2]=hx;start[o+3]=hy;}
      for(int i=0;i<icons.length;i++){
        ImageView iv=icons[i];iv.getLocationInWindow(at);float ex=at[0]-me[0],ey=at[1]-me[1];int o=i*4;
        end[o]=ex;end[o+1]=ey;end[o+2]=ex+iv.getWidth();end[o+3]=ey+iv.getHeight();
        inView[i]=end[o+3]>to.top&&end[o+1]<to.bottom;
      }
    }

    void morph(){
      float k=m,a=Glint.clamp(m,0,1);
      column.setAlpha(1-a);
      cur.set(from.left+(to.left-from.left)*k,from.top+(to.top-from.top)*k,from.right+(to.right-from.right)*k,from.bottom+(to.bottom-from.bottom)*k);
      if(cur.width()<1||cur.height()<1)cur.set(from);
      Squircle.path(path,cur,tile.cornerRadius()+(endRadius-tile.cornerRadius())*a);
      fill.setAlpha(Math.round(0x30*a));rim.setAlpha(Math.round(0x33*a));   // grows in over the tile's own glass
      title.setAlpha(Glint.clamp((m-0.4f)/0.6f,0,1));title.setTranslationY((1-a)*Glint.dp(getContext(),14));
      scroll.setAlpha(flying?Glint.clamp((m-0.55f)/0.45f,0,1):1);
      invalidate();
    }

    /** While flying the grid's icons are drawn by the morph; at rest the real (touchable) icons show. */
    void setFlying(boolean on){
      if(flying==on)return;flying=on;
      for(ImageView iv:icons)iv.setAlpha(on?0f:1f);
      morph();
    }
    void settled(){if(!leaving&&!dragging)setFlying(false);}

    @Override protected void dispatchDraw(Canvas c){
      if(!laidOut)return;
      float a=Glint.clamp(m,0,1);
      c.drawColor(Color.argb(Math.round(115*a),0,0,0));
      c.drawPath(path,fill);c.drawPath(path,rim);
      super.dispatchDraw(c);
      if(!flying)return;
      for(int i=0;i<icons.length;i++){
        boolean inTile=i<tile.big.length+tile.minis.length;
        float alpha=inView[i]?1:1-a;   // icons that land below the fold fade as they go
        if(!inTile)alpha*=Glint.clamp(m*2.2f-0.2f,0,1);
        if(alpha<=0.01f)continue;
        Bitmap b=bitmap(icons[i]);
        if(b==null&&i<tile.big.length)b=bitmap(tile.big[i]);
        if(b==null&&inTile&&i>=tile.big.length)b=bitmap(tile.minis[i-tile.big.length]);
        if(b==null)continue;
        int o=i*4;
        dst.set(start[o]+(end[o]-start[o])*m,start[o+1]+(end[o+1]-start[o+1])*m,start[o+2]+(end[o+2]-start[o+2])*m,start[o+3]+(end[o+3]-start[o+3])*m);
        if(dst.width()<1)continue;
        art.setAlpha(Math.round(255*alpha));c.drawBitmap(b,null,dst,art);
      }
    }

    void collapse(){
      if(leaving)return;leaving=true;
      measureFlight();setFlying(true);
      spring.tune(Spring.SNAPPY).to(0,this::finish);
    }
    void reopen(){
      leaving=false;
      spring.tune(Spring.EXPRESSIVE).to(1,this::settled);
    }
    void finish(){
      tile.setVisibility(VISIBLE);tile.contents(true);
      ViewGroup parent=(ViewGroup)getParent();if(parent!=null)parent.removeView(this);
      if(expanded==this){
        expanded=null;
        column.setAlpha(1);
        column.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_AUTO);
      }
    }
    /** Gone at once (the folders are being rebuilt, or the list is taking over). */
    void dismissNow(){spring.stop();leaving=true;finish();}

    // ---- Tap outside or swipe down to close; touch the shrinking panel to catch it ----
    @Override public boolean onInterceptTouchEvent(MotionEvent e){
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN:
          downX=e.getX();downY=e.getY();dragging=false;caught=false;if(vt!=null)vt.recycle();vt=VelocityTracker.obtain();vt.addMovement(e);
          if(leaving){if(cur.contains(e.getX(),e.getY())){caught=true;reopen();}return true;}
          return false;
        case MotionEvent.ACTION_MOVE:
          if(vt!=null)vt.addMovement(e);
          if(shouldDrag(e)){beginDrag(e);return true;}
          return false;
      }
      return false;
    }
    boolean shouldDrag(MotionEvent e){float dx=e.getX()-downX,dy=e.getY()-downY;return !to.contains(downX,downY)&&dy>slop&&dy>Math.abs(dx)*1.2f;}
    void beginDrag(MotionEvent e){
      dragging=true;leaving=false;startM=m;downY=e.getY();spring.stop();measureFlight();setFlying(true);
      getParent().requestDisallowInterceptTouchEvent(true);
    }
    @Override public boolean onTouchEvent(MotionEvent e){
      if(vt!=null&&e.getActionMasked()!=MotionEvent.ACTION_DOWN)vt.addMovement(e);
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN:return true;
        case MotionEvent.ACTION_MOVE:
          if(!dragging&&!leaving&&shouldDrag(e))beginDrag(e);
          if(dragging){float h=Math.max(1,to.height());float nm=startM-(e.getY()-downY)/h;if(nm>1)nm=1+(nm-1)*0.2f;spring.snapQuiet(Math.max(0,nm));}
          return true;
        case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:{
          if(dragging){
            dragging=false;float v=0;if(vt!=null){vt.computeCurrentVelocity(1000);v=vt.getYVelocity();}
            float h=Math.max(1,to.height());
            if(e.getActionMasked()==MotionEvent.ACTION_UP&&(v>800||m<0.8f)){spring.velocity=-v/h;collapse();}
            else{spring.velocity=-v/h;reopen();}
            return true;
          }
          boolean tap=e.getActionMasked()==MotionEvent.ACTION_UP&&Math.hypot(e.getX()-downX,e.getY()-downY)<slop;
          if(tap&&!caught&&!leaving&&!to.contains(e.getX(),e.getY()))collapse();
          return true;
        }
      }
      return true;
    }
  }

  // ============================================================================================
  // List rows and the letter scrubber
  // ============================================================================================

  final class Row extends LinearLayout {
    final ImageView icon,add;final TextView name,detail;SearchPanel.AppMatch match;
    Row(Context c){
      super(c);setGravity(Gravity.CENTER_VERTICAL);setPadding(Glint.dp(c,2),Glint.dp(c,6),0,Glint.dp(c,6));
      icon=new ImageView(c);PenHover.mark(icon);addView(icon,new LayoutParams(Glint.dp(c,42),Glint.dp(c,42)));
      LinearLayout words=new LinearLayout(c);words.setOrientation(VERTICAL);words.setPadding(Glint.dp(c,14),0,Glint.dp(c,8),0);
      words.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
      name=Glint.text(c,"",16,500,Glint.INK);name.setEllipsize(TextUtils.TruncateAt.END);words.addView(name,new LayoutParams(-1,-2));
      detail=Glint.text(c,"",12.5f,450,Glint.INK2);detail.setPadding(0,Glint.dp(c,3),0,0);words.addView(detail,new LayoutParams(-1,-2));
      addView(words,new LayoutParams(0,-2,1));
      add=new ImageView(c);add.setPadding(Glint.dp(c,11),Glint.dp(c,11),Glint.dp(c,11),Glint.dp(c,11));addView(add,new LayoutParams(Glint.dp(c,40),Glint.dp(c,40)));
      add.setOnClickListener(v->{if(match==null||host.pinned(match.app.pkg))return;host.pin(match.app.name,match.app.pkg);Haptics.confirm(v);bind(match);Spring.on(add,Spring.SCALE).snap(0.6f);Spring.to(add,Spring.SCALE,1,Spring.EXPRESSIVE);});
      setOnClickListener(v->{if(match!=null){close();host.launch(match.app.pkg,icon);}});
      setOnLongClickListener(v->{if(match!=null&&icon.getDrawable()!=null){hideKeyboard();showMenu(match.app,icon);}return true;});
      StudioMotion.press(this,0.97f);
    }
    void bind(SearchPanel.AppMatch next){
      boolean alias=next.explanation!=null;
      if(match==null||alias!=(match.explanation!=null)){
        name.setMaxLines(alias?Integer.MAX_VALUE:1);
        if(alias){
          name.setAutoSizeTextTypeWithDefaults(TextView.AUTO_SIZE_TEXT_TYPE_NONE);name.setTextSize(16);
        }else name.setAutoSizeTextTypeUniformWithConfiguration(12,16,1,android.util.TypedValue.COMPLEX_UNIT_SP);
      }
      match=next;
      Host.App a=next.app;
      name.setText(alias?next.label():a.name);
      detail.setText(alias?next.explanation:"");detail.setVisibility(alias?VISIBLE:GONE);
      boolean pinned=host.pinned(a.pkg);
      add.setImageDrawable(Glyphs.make(getContext(),pinned?"check":"plus",pinned?Glint.LIVE:Glint.INK4));
      add.setContentDescription(pinned?a.name+" is on Home":"Add "+a.name+" to Home");
      setContentDescription(next.description());
      int px=Glint.dp(getContext(),42);Bitmap b=host.cachedIcon(a.pkg,px);
      if(b!=null)icon.setImageBitmap(b);else{icon.setImageBitmap(null);String pkg=a.pkg;host.icon(pkg,px,bm->{if(match!=null&&pkg.equals(match.app.pkg))icon.setImageBitmap(bm);});}
    }
  }

  /** A–Z rail: drag to jump, with a detent tick per letter. */
  final class Scrubber extends View {
    final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);String current="";
    Scrubber(Context c){super(c);p.setTypeface(Glint.inter(c));p.setTextAlign(Paint.Align.CENTER);p.setTextSize(Glint.dp(c,10.5f));p.setColor(Glint.INK2);setContentDescription("Index");}
    final String[] ALL="ABCDEFGHIJKLMNOPQRSTUVWXYZ#".split("");
    float stepH(){return Math.min(getHeight()*0.8f,ALL.length*Glint.dp(getContext(),17))/ALL.length;}
    float startY(){return (getHeight()-stepH()*ALL.length)/2f;}
    @Override protected void onDraw(Canvas c){
      if(letters.isEmpty())return;float step=stepH(),start=startY();
      for(int i=0;i<ALL.length;i++){String L=ALL[i];p.setColor(L.equals(current)?Glint.INK:letters.contains(L)?Glint.INK2:Glint.INK4);c.drawText(L,getWidth()/2f,start+step*i+step*0.7f,p);}
    }
    /** The section for a letter, or the next one that exists (iPhone's index never skips letters). */
    Integer rowFor(int index){for(int i=index;i<ALL.length;i++){Integer r=letterRow.get(ALL[i]);if(r!=null)return r;}for(int i=index-1;i>=0;i--){Integer r=letterRow.get(ALL[i]);if(r!=null)return r;}return null;}
    @Override public boolean onTouchEvent(MotionEvent e){
      if(letters.isEmpty())return false;
      int i=Math.max(0,Math.min(ALL.length-1,(int)((e.getY()-startY())/stepH())));
      String L=ALL[i];
      if(!L.equals(current)){current=L;Haptics.tick(this);Integer row=rowFor(i);if(row!=null)list.setSelectionFromTop(row,0);invalidate();}
      if(e.getActionMasked()==MotionEvent.ACTION_DOWN)getParent().requestDisallowInterceptTouchEvent(true);
      if(e.getActionMasked()==MotionEvent.ACTION_UP||e.getActionMasked()==MotionEvent.ACTION_CANCEL){current="";invalidate();}
      return true;
    }
  }
}
