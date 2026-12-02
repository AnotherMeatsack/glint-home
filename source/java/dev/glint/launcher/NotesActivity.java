package dev.glint.launcher;

import android.content.Context;
import android.content.Intent;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.*;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.*;
import android.widget.*;
import java.util.*;

/**
 * Notes, after iPhone's (iOS 26): Folders → notes list (pinned first, then grouped by date; swipe to pin, move or
 * delete; touch and hold for actions) → the editor (first line is the title; checklists, lists and headings from the
 * Aa format bar above the keyboard; undo; autosave). Search across every note from the bottom bar. Notes stay on the
 * phone (see {@link NotesStore}).
 *
 * Launch with {@code new Intent(ctx, NotesActivity.class)}. Optional extras: {@link #EXTRA_NOTE} (long, open that
 * note) and {@link #EXTRA_NEW} (boolean, start a new note with the keyboard up).
 */
public class NotesActivity extends NotesShell implements NotesStore.Listener {
  static final String EXTRA_NOTE="note",EXTRA_NEW="new";
  NotesStore store;

  @Override int accentLight(){return 0xFFE3A200;}
  @Override int accentDark(){return 0xFFFFD60A;}

  @Override protected void onCreate(Bundle state){
    super.onCreate(state);store=NotesStore.get(this);store.listen(this);
    stage.setBackgroundColor(p.grouped);
    long folder=state!=null?state.getLong("folder",NotesStore.DEFAULT):getSharedPreferences("notes",0).getLong("folder",NotesStore.DEFAULT);
    if(folder!=NotesStore.DEFAULT&&folder!=ListPage.ALL&&folder!=ListPage.DELETED&&store.folder(folder)==null)folder=NotesStore.DEFAULT;
    setRoot(new FoldersPage());addQuiet(new ListPage(folder));
    long note=state!=null?state.getLong("note",-1):-1;
    if(note>=0&&store.note(note)!=null)addQuiet(new EditorPage(store.note(note),false));
    handle(getIntent(),false);
  }
  @Override protected void onNewIntent(Intent i){super.onNewIntent(i);setIntent(i);handle(i,true);}
  void handle(Intent i,boolean animate){
    if(i==null)return;
    if(i.getBooleanExtra(EXTRA_NEW,false)){i.removeExtra(EXTRA_NEW);ListPage l=topList();h.post(()->newNote(l==null?NotesStore.DEFAULT:l.folderForNew()));}
    else if(i.hasExtra(EXTRA_NOTE)){long id=i.getLongExtra(EXTRA_NOTE,-1);i.removeExtra(EXTRA_NOTE);NotesStore.Note n=store.note(id);if(n!=null&&n.deleted==0){if(stack.size()>2)trimTo(2);h.post(()->push(new EditorPage(n,false)));}}
  }
  @Override protected void onSaveInstanceState(Bundle out){super.onSaveInstanceState(out);ListPage l=topList();if(l!=null)out.putLong("folder",l.folder);Page t=top();if(t instanceof EditorPage)out.putLong("note",((EditorPage)t).note.id);}
  @Override protected void onPause(){Page t=top();if(t instanceof EditorPage)((EditorPage)t).saveNow();ListPage l=topList();if(l!=null)getSharedPreferences("notes",0).edit().putLong("folder",l.folder).apply();super.onPause();}
  @Override protected void onDestroy(){store.unlisten(this);super.onDestroy();}
  @Override public void changed(){for(Page pg:stack)if(pg instanceof Refreshable)((Refreshable)pg).dirty();}
  ListPage topList(){for(int i=stack.size()-1;i>=0;i--)if(stack.get(i) instanceof ListPage)return (ListPage)stack.get(i);return null;}

  interface Refreshable{void dirty();}

  // =============================================================================================================
  // Shared helpers
  void newNote(long folder){
    NotesStore.Note n=store.create(folder);
    Page t=top();
    if(t instanceof EditorPage){EditorPage e=(EditorPage)t;e.saveNow();hideKeyboard();push(new EditorPage(n,true),()->{if(stack.remove(e)){stage.removeView(e);e.onRemoved();}});return;}
    push(new EditorPage(n,true));
  }
  void newFolder(java.util.function.Consumer<NotesStore.Folder> then){
    prompt("New Folder","Enter a name for this folder.","","Name",new String[]{"Cancel","Save"},-1,1,(i,text)->{
      if(i!=1||text==null||text.trim().isEmpty())return;String name=text.trim();
      if(store.folderExists(name,null)){alert("Name Taken","Please choose a different name.",new String[]{"OK"},-1,0,null);return;}
      NotesStore.Folder f=store.addFolder(name);Haptics.confirm(stage);if(then!=null)then.accept(f);});
  }
  void renameFolder(NotesStore.Folder f){
    prompt("Rename Folder",null,f.name,"Name",new String[]{"Cancel","Save"},-1,1,(i,text)->{
      if(i!=1||text==null||text.trim().isEmpty())return;String name=text.trim();if(name.equals(f.name))return;
      if(store.folderExists(name,f)){alert("Name Taken","Please choose a different name.",new String[]{"OK"},-1,0,null);return;}
      store.renameFolder(f,name);for(Page pg:stack)if(pg instanceof ListPage&&((ListPage)pg).folder==f.id)pg.setTitle(name);});
  }
  void deleteFolder(NotesStore.Folder f,Runnable cancelled){
    int n=store.count(f.id);
    alert("Delete Folder?",n==0?"This folder will be deleted.":"This folder and its "+n+(n==1?" note":" notes")+" will be deleted. Notes stay in Recently Deleted for 30 days.",new String[]{"Cancel","Delete"},1,-1,(i,t)->{
      if(i!=1){if(cancelled!=null)cancelled.run();return;}store.deleteFolder(f);Haptics.confirm(stage);
      for(int k=stack.size()-1;k>=1;k--){Page pg=stack.get(k);if(pg instanceof ListPage&&((ListPage)pg).folder==f.id){popTo(k-1);break;}}});
  }
  void share(NotesStore.Note n,String text){
    Intent s=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,text);if(!n.title.isEmpty())s.putExtra(Intent.EXTRA_SUBJECT,n.title);
    try{startActivity(Intent.createChooser(s,null));}catch(Exception e){toast("Nothing can share this note.");}
  }
  static String plain(NotesStore.Note n){
    NotesEditor.Para[] ps=null;String codes="";try{if(!n.meta.isEmpty())codes=new org.json.JSONObject(n.meta).optString("p","");}catch(Exception ignored){}
    String[] lines=n.text.split("\n",-1);StringBuilder b=new StringBuilder();int num=0;
    for(int i=0;i<lines.length;i++){char c=i<codes.length()?codes.charAt(i):'a';int st=Character.toLowerCase(c)-'a';boolean ck=Character.isUpperCase(c);num=st==NotesEditor.NUMBER?num+1:0;
      switch(st){case NotesEditor.BULLET:b.append("• ");break;case NotesEditor.DASH:b.append("– ");break;case NotesEditor.NUMBER:b.append(num).append(". ");break;case NotesEditor.CHECK:b.append(ck?"✓ ":"◦ ");break;default:}
      b.append(lines[i]);if(i<lines.length-1)b.append('\n');}
    return b.toString().trim();
  }
  void moveSheet(NotesStore.Note n,Runnable after){
    Sheet s=new Sheet(this,"Move Note",false);LinearLayout body=s.body;
    TextView head=Glint.text(this,n.title.isEmpty()?"New Note":n.title,15,560,p.label2);head.setGravity(Gravity.CENTER);head.setPadding(dp(30),0,dp(30),dp(14));head.setSingleLine();head.setEllipsize(TextUtils.TruncateAt.END);body.addView(head);
    LinearLayout card=NotesUi.card(this,p);body.addView(card);
    ArrayList<long[]> ids=new ArrayList<>();ids.add(new long[]{NotesStore.DEFAULT});for(NotesStore.Folder f:store.folders)ids.add(new long[]{f.id});
    for(long[] id:ids){long fid=id[0];boolean here=fid==n.folder;
      ImageView g=new ImageView(this);g.setImageDrawable(NotesUi.icon("folder",here?p.label3:p.accent));
      LinearLayout row=formRow(null,0,store.folderName(fid),null);row.addView(g,0,new LinearLayout.LayoutParams(dp(26),dp(26)));((LinearLayout.LayoutParams)row.getChildAt(1).getLayoutParams()).leftMargin=dp(14);
      TextView cnt=Glint.numerals(Glint.text(this,String.valueOf(store.count(fid)),17,430,p.label2));row.addView(cnt);
      if(here){row.setAlpha(0.5f);}else{row.setBackground(NotesUi.ripple(p,null));row.setOnClickListener(v->{store.move(n,fid);Haptics.confirm(v);s.close();if(after!=null)after.run();});}
      addToCard(card,row);}
    LinearLayout card2=NotesUi.card(this,p);((LinearLayout.LayoutParams)card2.getLayoutParams()).topMargin=dp(20);body.addView(card2);
    LinearLayout nf=formRow(null,0,"New Folder…",null);ImageView g=new ImageView(this);g.setImageDrawable(NotesUi.icon("folder.badge.plus",p.accent));nf.addView(g,0,new LinearLayout.LayoutParams(dp(26),dp(26)));((LinearLayout.LayoutParams)nf.getChildAt(1).getLayoutParams()).leftMargin=dp(14);
    ((TextView)((LinearLayout)nf.getChildAt(1)).getChildAt(0)).setTextColor(p.accent);nf.setBackground(NotesUi.ripple(p,null));
    nf.setOnClickListener(v->newFolder(f->{store.move(n,f.id);s.close();if(after!=null)after.run();}));card2.addView(nf);
    s.open();
  }
  ArrayList<Item> noteMenu(NotesStore.Note n,Runnable after){
    ArrayList<Item> it=new ArrayList<>();
    it.add(new Item(n.pinned?"Unpin Note":"Pin Note",n.pinned?"pin.slash":"pin",()->{store.setPinned(n,!n.pinned);Haptics.confirm(stage);}));
    it.add(new Item("Move","move",()->moveSheet(n,after)));
    it.add(new Item("Share Note","share",()->share(n,plain(n))));
    it.add(Item.divider());
    it.add(new Item("Delete","trash",()->{store.trash(n);if(after!=null)after.run();}).red());
    return it;
  }

  // Dates, as Notes shows them.
  static int dayDiff(long t){Calendar a=Calendar.getInstance(),b=Calendar.getInstance();b.setTimeInMillis(t);for(Calendar c:new Calendar[]{a,b}){c.set(Calendar.HOUR_OF_DAY,0);c.set(Calendar.MINUTE,0);c.set(Calendar.SECOND,0);c.set(Calendar.MILLISECOND,0);}
    return (int)Math.round((a.getTimeInMillis()-b.getTimeInMillis())/86_400_000.0);}
  String when(long t){int d=dayDiff(t);if(d==0)return android.text.format.DateFormat.getTimeFormat(this).format(new Date(t));if(d==1)return "Yesterday";
    if(d>1&&d<7)return new java.text.SimpleDateFormat("EEEE",Locale.getDefault()).format(new Date(t));return android.text.format.DateFormat.getDateFormat(this).format(new Date(t));}
  static String section(long t){int d=dayDiff(t);if(d<=0)return "Today";if(d==1)return "Yesterday";if(d<7)return "Previous 7 Days";if(d<30)return "Previous 30 Days";
    Calendar c=Calendar.getInstance();int y=c.get(Calendar.YEAR);c.setTimeInMillis(t);if(c.get(Calendar.YEAR)==y)return new java.text.SimpleDateFormat("LLLL",Locale.getDefault()).format(new Date(t));return String.valueOf(c.get(Calendar.YEAR));}

  /** The bottom bar Notes uses on lists: a search capsule and the compose button (which turns into Close). */
  final class SearchBar {
    final NotesUi.SearchField field;final FrameLayout action;final ImageView actionGlyph;boolean searching;final Page page;Runnable onStart,onEnd;java.util.function.Consumer<String> onQuery;
    SearchBar(Page pg,Runnable compose){
      page=pg;field=new NotesUi.SearchField(NotesActivity.this,p,"Search");field.setBackground(NotesUi.round(p.dark?0xE62C2C2E:0xF5FFFFFF,dp(24)));field.setElevation(dp(2));
      LinearLayout.LayoutParams fl=new LinearLayout.LayoutParams(0,dp(48),1);pg.bottom.addView(field,fl);
      action=glass("compose",p.accent,"New Note",()->{if(searching)end();else compose.run();});actionGlyph=(ImageView)action.getChildAt(0);
      LinearLayout.LayoutParams al=new LinearLayout.LayoutParams(dp(48),dp(48));al.leftMargin=dp(12);pg.bottom.addView(action,al);
      field.edit.setOnFocusChangeListener((v,has)->{if(has&&!searching)start();});
      field.edit.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int b,int c){}public void onTextChanged(CharSequence s,int a,int b,int c){}public void afterTextChanged(Editable s){if(searching&&onQuery!=null)onQuery.accept(s.toString());}});
      field.edit.setOnEditorActionListener((v,id,e)->{hideKeyboard();return true;});
    }
    void start(){searching=true;actionGlyph.setImageDrawable(NotesUi.icon("xmark",p.label));action.setContentDescription("Close Search");if(motion()){actionGlyph.setRotation(-90);actionGlyph.animate().rotation(0).setDuration(240).start();}if(onStart!=null)onStart.run();}
    void end(){searching=false;field.edit.setText("");hideKeyboard();actionGlyph.setImageDrawable(NotesUi.icon("compose",p.accent));action.setContentDescription("New Note");if(onEnd!=null)onEnd.run();}
  }

  /** A note row for lists and search results. */
  NotesUi.SwipeRow noteRow(NotesStore.Note n,boolean showFolder,String highlight,boolean deleted,Runnable open){
    NotesUi.SwipeRow row=new NotesUi.SwipeRow(this,p);row.destructive(p.red);
    LinearLayout col=new LinearLayout(this);col.setOrientation(LinearLayout.VERTICAL);col.setPadding(dp(18),dp(11),dp(18),dp(12));
    TextView t=NotesUi.line(this,n.title.isEmpty()?"New Note":n.title,17,640,p.label);col.addView(t);
    LinearLayout l2=new LinearLayout(this);l2.setPadding(0,dp(3),0,0);
    TextView w=Glint.text(this,when(deleted?n.deleted:n.modified),15,430,p.label);w.setSingleLine();l2.addView(w);
    TextView pv=NotesUi.line(this,n.preview.isEmpty()?"No additional text":n.preview,15,430,p.label2);pv.setPadding(dp(10),0,0,0);l2.addView(pv,new LinearLayout.LayoutParams(0,-2,1));
    if(highlight!=null&&!highlight.isEmpty()){t.setText(mark(t.getText().toString(),highlight));CharSequence snip=snippet(n,highlight);if(snip!=null)pv.setText(snip);}
    col.addView(l2);
    if(showFolder){LinearLayout l3=new LinearLayout(this);l3.setGravity(Gravity.CENTER_VERTICAL);l3.setPadding(0,dp(4),0,0);ImageView fg=new ImageView(this);fg.setImageDrawable(NotesUi.icon("folder",p.label2));l3.addView(fg,new LinearLayout.LayoutParams(dp(14),dp(14)));
      TextView fn=NotesUi.line(this,store.folderName(n.folder),13,430,p.label2);fn.setPadding(dp(5),0,0,0);l3.addView(fn);col.addView(l3);}
    row.setContent(col);
    row.setContentDescription((n.title.isEmpty()?"New Note":n.title)+", "+when(n.modified)+(n.pinned?", pinned":""));
    row.setOnClickListener(v->{if(open!=null)open.run();});
    if(!deleted){
      row.lead(new NotesUi.SwipeRow.Action(n.pinned?"pin.slash":"pin.fill",n.pinned?"Unpin":"Pin",p.orange,()->{Haptics.confirm(row);store.setPinned(n,!n.pinned);}));
      row.trail(new NotesUi.SwipeRow.Action("trash.fill","Delete",p.red,()->NotesUi.collapse(row,()->store.trash(n))));
      row.trail(new NotesUi.SwipeRow.Action("move","Move",p.purple,()->moveSheet(n,null)));
      row.setOnLongClickListener(v->{Haptics.pick(v);menu(v,noteMenu(n,null));return true;});
    }else{
      row.trail(new NotesUi.SwipeRow.Action("trash.fill","Delete",p.red,()->NotesUi.collapse(row,()->store.destroy(n))));
      row.trail(new NotesUi.SwipeRow.Action("move","Recover",p.purple,()->{store.restore(n);Haptics.confirm(row);}));
    }
    return row;
  }
  CharSequence mark(String s,String q){SpannableString sp=new SpannableString(s);String low=s.toLowerCase(Locale.ROOT);for(String w:q.toLowerCase(Locale.ROOT).trim().split("\\s+")){if(w.isEmpty())continue;int i=low.indexOf(w);while(i>=0){sp.setSpan(new ForegroundColorSpan(p.accent),i,i+w.length(),0);i=low.indexOf(w,i+w.length());}}return sp;}
  CharSequence snippet(NotesStore.Note n,String q){String w=q.toLowerCase(Locale.ROOT).trim().split("\\s+")[0];if(w.isEmpty())return null;String t=n.text.replace('\n',' ');int i=t.toLowerCase(Locale.ROOT).indexOf(w);if(i<0||n.title.toLowerCase(Locale.ROOT).contains(w))return null;
    int s=Math.max(0,i-18);String cut=(s>0?"…":"")+t.substring(s).trim();return mark(cut,q);}

  // =============================================================================================================
  /** Folders: Notes, your folders, Recently Deleted. */
  final class FoldersPage extends Page implements Refreshable {
    boolean dirty;SearchBar search;LinearLayout content;
    FoldersPage(){
      super(NotesActivity.this);build("Folders",true,true);
      navButton(glass("folder.badge.plus",p.accent,"New Folder",()->newFolder(null)),true);
      search=new SearchBar(this,()->newNote(NotesStore.DEFAULT));search.onStart=this::searchStart;search.onEnd=this::rebuild;search.onQuery=q->results(q);
      content=new LinearLayout(a);content.setOrientation(LinearLayout.VERTICAL);col.addView(content);rebuild();
    }
    boolean quiet;
    @Override public void dirty(){if(quiet)return;if(getVisibility()==VISIBLE&&a.top()==this&&!search.searching)rebuild();else dirty=true;}
    @Override void onShown(){if(dirty&&!search.searching){dirty=false;rebuild();}else if(search.searching)results(search.field.edit.getText().toString());}
    @Override boolean handleBack(){if(search.searching){search.end();return true;}return false;}
    void searchStart(){large.setText("Search");results(search.field.edit.getText().toString());}
    void results(String q){content.removeAllViews();showResults(this,content,q);}
    void rebuild(){
      large.setText("Folders");content.removeAllViews();
      TextView hdr=NotesUi.sectionHeader(a,p,"On My Phone");hdr.setPadding(dp(20),dp(8),dp(20),dp(8));content.addView(hdr);
      LinearLayout card=NotesUi.card(a,p);content.addView(card);
      card.addView(folderRow("folder","Notes",store.count(NotesStore.DEFAULT),()->push(new ListPage(NotesStore.DEFAULT)),null));
      LinearLayout group=new LinearLayout(a);group.setOrientation(LinearLayout.VERTICAL);card.addView(group);
      NotesScroller.Reorder re=new NotesScroller.Reorder(scroller,group,new NotesScroller.Reorder.Host(){
        @Override public void moved(int from,int to){quiet=true;store.moveFolder(from,to);quiet=false;}
        @Override public void held(View row){int i=group.indexOfChild(row);if(i<0||i>=store.folders.size())return;NotesStore.Folder f=store.folders.get(i);ArrayList<Item> it=new ArrayList<>();
          it.add(new Item("Rename Folder","compose",()->renameFolder(f)));it.add(Item.divider());it.add(new Item("Delete Folder","trash",()->deleteFolder(f,null)).red());menu(row,it);}});
      for(NotesStore.Folder f:store.folders){NotesUi.SwipeRow r=folderRow("folder",f.name,store.count(f.id),()->push(new ListPage(f.id)),f);r.reorder=re;group.addView(r);}
      ArrayList<NotesStore.Note> del=store.recentlyDeleted();
      NotesUi.SwipeRow last=folderRow("trash","Recently Deleted",del.size(),()->push(new ListPage(ListPage.DELETED)),null);card.addView(last);last.separator=false;
      NotesUi.SwipeRow all=folderRow("note","All Notes",store.countAll(),()->push(new ListPage(ListPage.ALL)),null);
      LinearLayout card2=NotesUi.card(a,p);((LinearLayout.LayoutParams)card2.getLayoutParams()).topMargin=dp(22);card2.addView(all);all.separator=false;content.addView(card2);
    }
    NotesUi.SwipeRow folderRow(String glyph,String name,int count,Runnable open,NotesStore.Folder f){
      NotesUi.SwipeRow row=new NotesUi.SwipeRow(a,p);row.destructive(p.red);row.sepInset=dp(56);
      LinearLayout r=new LinearLayout(a);r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(dp(16),0,dp(14),0);r.setMinimumHeight(dp(52));
      ImageView g=new ImageView(a);g.setImageDrawable(NotesUi.icon(glyph,p.accent));r.addView(g,new LinearLayout.LayoutParams(dp(26),dp(26)));
      TextView t=NotesUi.line(a,name,17,430,p.label);t.setPadding(dp(14),0,0,0);r.addView(t,new LinearLayout.LayoutParams(0,-2,1));
      TextView c=Glint.numerals(Glint.text(a,String.valueOf(count),17,430,p.label2));c.setPadding(dp(8),0,dp(8),0);r.addView(c);r.addView(chevronView());
      row.setContent(r);row.setContentDescription(name+", "+count+(count==1?" note":" notes"));
      row.face.setForeground(NotesUi.ripple(p,null));
      row.setOnClickListener(v->{if(open!=null)open.run();});
      if(f!=null){
        row.trail(new NotesUi.SwipeRow.Action("trash.fill","Delete",p.red,()->deleteFolder(f,()->row.close())));
        row.trail(new NotesUi.SwipeRow.Action("compose","Rename",p.gray,()->renameFolder(f)));
        row.setOnLongClickListener(v->{row.startDrag(lastRawY);return true;});
        row.setOnTouchListener((v,e)->{lastRawY=e.getRawY();return false;});
      }
      return row;
    }
    float lastRawY;
  }

  void showResults(Page pg,LinearLayout content,String q){
    if(q.trim().isEmpty()){TextView hint=Glint.text(this,"Search all your notes by any word in them.",15,430,p.label2);hint.setGravity(Gravity.CENTER);hint.setPadding(dp(40),dp(60),dp(40),0);content.addView(hint);return;}
    ArrayList<NotesStore.Note> found=store.search(q);
    TextView hdr=NotesUi.sectionHeader(this,p,found.isEmpty()?"No Results":found.size()==1?"1 Note":found.size()+" Notes");hdr.setPadding(dp(20),dp(6),dp(20),dp(8));content.addView(hdr);
    if(found.isEmpty())return;LinearLayout card=NotesUi.card(this,p);content.addView(card);
    for(int i=0;i<found.size()&&i<200;i++){NotesStore.Note n=found.get(i);NotesUi.SwipeRow r=noteRow(n,true,q,false,()->push(new EditorPage(n,false)));if(i==found.size()-1||i==199)r.separator=false;card.addView(r);}
  }

  // =============================================================================================================
  /** A folder's notes (or every note, or Recently Deleted). */
  final class ListPage extends Page implements Refreshable {
    static final long ALL=-1,DELETED=-2;
    final long folder;boolean dirty;SearchBar search;LinearLayout content;TextView count;boolean gallery;
    ListPage(long folder){
      super(NotesActivity.this);this.folder=folder;build(name(),true,true);
      backButton("Folders");
      gallery=getSharedPreferences("notes",0).getBoolean("gallery",false);
      navButton(glass("ellipsis",p.label,"More",this::more),true);
      if(folder!=DELETED){search=new SearchBar(this,()->newNote(folderForNew()));search.onStart=()->{large.setText("Search");results(search.field.edit.getText().toString());};search.onEnd=this::rebuild;search.onQuery=this::results;}
      else{TextView info=Glint.text(a,"",13,430,p.label2);info.setGravity(Gravity.CENTER);bottom.addView(info,new LinearLayout.LayoutParams(0,-2,1));count=info;}
      content=new LinearLayout(a);content.setOrientation(LinearLayout.VERTICAL);col.addView(content);rebuild();
    }
    long folderForNew(){return folder>=0?folder:NotesStore.DEFAULT;}
    String name(){return folder==ALL?"All Notes":folder==DELETED?"Recently Deleted":store.folderName(folder);}
    @Override public void dirty(){if(a.top()==this&&getVisibility()==VISIBLE&&(search==null||!search.searching))rebuild();else dirty=true;}
    @Override void onShown(){if(dirty&&(search==null||!search.searching)){dirty=false;rebuild();}else if(search!=null&&search.searching)results(search.field.edit.getText().toString());}
    @Override boolean handleBack(){if(search!=null&&search.searching){search.end();return true;}return false;}
    void results(String q){content.removeAllViews();showResults(this,content,q);}
    ArrayList<NotesStore.Note> notes(){return folder==DELETED?store.recentlyDeleted():store.inFolder(folder==ALL?-1:folder);}
    void more(){
      ArrayList<Item> it=new ArrayList<>();
      if(folder!=DELETED){
        it.add(new Item("View as List","line.3",()->setGallery(false)).check(!gallery));
        it.add(new Item("View as Gallery","square.grid",()->setGallery(true)).check(gallery));
        it.add(Item.divider());
        it.add(new Item("New Note","compose",()->newNote(folderForNew())));
        NotesStore.Folder f=store.folder(folder);
        if(f!=null){it.add(new Item("Rename Folder","compose",()->renameFolder(f)));it.add(Item.divider());it.add(new Item("Delete Folder","trash",()->deleteFolder(f,null)).red());}
      }else{
        boolean any=!store.recentlyDeleted().isEmpty();
        it.add(new Item("Recover All","move",()->{for(NotesStore.Note n:store.recentlyDeleted())store.restore(n);}).off(!any));
        it.add(new Item("Delete All","trash",()->alert("Delete All Notes?","These notes will be deleted immediately. You can't undo this action.",new String[]{"Cancel","Delete"},1,-1,(i,t)->{if(i==1)store.emptyTrash();})).red().off(!any));
      }
      menu(navRight,it);
    }
    void setGallery(boolean on){gallery=on;getSharedPreferences("notes",0).edit().putBoolean("gallery",on).apply();rebuild();}
    void rebuild(){
      large.setText(name());content.removeAllViews();ArrayList<NotesStore.Note> list=notes();
      TextView sub=Glint.text(a,list.size()==1?"1 Note":list.size()+" Notes",15,430,p.label2);sub.setPadding(dp(20),0,dp(20),dp(8));if(folder!=DELETED)content.addView(sub);
      if(count!=null)count.setText(list.isEmpty()?"No Notes":"Notes are deleted after 30 days.");
      if(folder==DELETED){TextView foot=NotesUi.footnote(a,p,"Notes are available here for 30 days. After that time, notes will be permanently deleted.");foot.setPadding(dp(20),0,dp(20),dp(12));content.addView(foot);}
      if(list.isEmpty()){TextView none=Glint.text(a,"No Notes",17,600,p.label2);none.setGravity(Gravity.CENTER);none.setPadding(0,dp(140),0,0);content.addView(none);return;}
      ArrayList<NotesStore.Note> pinned=new ArrayList<>(),rest=new ArrayList<>();for(NotesStore.Note n:list)(n.pinned&&folder!=DELETED?pinned:rest).add(n);
      if(!pinned.isEmpty())section("Pinned",pinned);
      String cur=null;ArrayList<NotesStore.Note> group=new ArrayList<>();
      for(NotesStore.Note n:rest){String s=NotesActivity.section(folder==DELETED?n.deleted:n.modified);if(!s.equals(cur)){if(!group.isEmpty())section(cur,group);group=new ArrayList<>();cur=s;}group.add(n);}
      if(!group.isEmpty())section(cur,group);
    }
    void section(String title,ArrayList<NotesStore.Note> notes){
      content.addView(NotesUi.sectionHeader(a,p,title));
      if(gallery&&folder!=DELETED){galleryGrid(notes);return;}
      LinearLayout card=NotesUi.card(a,p);content.addView(card);
      for(int i=0;i<notes.size();i++){NotesStore.Note n=notes.get(i);NotesUi.SwipeRow r=noteRow(n,folder==ALL,null,folder==DELETED,folder==DELETED?null:()->push(new EditorPage(n,false)));
        if(folder==DELETED){r.setOnClickListener(v->{ArrayList<Item> it=new ArrayList<>();it.add(new Item("Recover","move",()->store.restore(n)));it.add(new Item("Delete Permanently","trash",()->store.destroy(n)).red());menu(v,it);});}
        if(i==notes.size()-1)r.separator=false;card.addView(r);}
    }
    void galleryGrid(ArrayList<NotesStore.Note> notes){
      LinearLayout row=null;
      for(int i=0;i<notes.size();i++){
        if(i%2==0){row=new LinearLayout(a);row.setPadding(dp(16),0,dp(16),dp(14));content.addView(row);}
        NotesStore.Note n=notes.get(i);LinearLayout cell=new LinearLayout(a);cell.setOrientation(LinearLayout.VERTICAL);cell.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView thumb=Glint.text(a,"",9.5f,430,p.label);thumb.setText(thumbText(n));thumb.setLineSpacing(0,1.1f);thumb.setPadding(dp(12),dp(12),dp(12),dp(12));thumb.setBackground(NotesUi.round(p.card,dp(12)));thumb.setEllipsize(TextUtils.TruncateAt.END);thumb.setMaxLines(11);
        cell.addView(thumb,new LinearLayout.LayoutParams(-1,dp(170)));
        TextView t=NotesUi.line(a,n.title.isEmpty()?"New Note":n.title,14,640,p.label);t.setGravity(Gravity.CENTER);t.setPadding(dp(4),dp(8),dp(4),0);cell.addView(t,new LinearLayout.LayoutParams(-1,-2));
        TextView w=NotesUi.line(a,when(n.modified),12,430,p.label2);w.setGravity(Gravity.CENTER);cell.addView(w,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout.LayoutParams cl=new LinearLayout.LayoutParams(0,-2,1);if(i%2==1)cl.leftMargin=dp(14);row.addView(cell,cl);
        cell.setOnClickListener(v->push(new EditorPage(n,false)));cell.setOnLongClickListener(v->{Haptics.pick(v);menu(v,noteMenu(n,null));return true;});NotesUi.pressScale(cell,0.96f);
        cell.setContentDescription((n.title.isEmpty()?"New Note":n.title)+", "+when(n.modified));
      }
      if(notes.size()%2==1&&row!=null){View sp=new View(a);LinearLayout.LayoutParams cl=new LinearLayout.LayoutParams(0,1,1);cl.leftMargin=dp(14);row.addView(sp,cl);}
    }
    CharSequence thumbText(NotesStore.Note n){String t=plain(n);SpannableString s=new SpannableString(t);int nl=t.indexOf('\n');s.setSpan(new StyleSpan(Typeface.BOLD),0,nl<0?t.length():nl,0);return s;}
  }

  // =============================================================================================================
  /** The note itself. */
  final class EditorPage extends Page {
    final NotesStore.Note note;final NotesEditor ed;final TextView date;boolean dirty,fresh;final Runnable saver=this::saveNow;
    FrameLayout tools;LinearLayout restRow,keyRow;ImageView undoB,redoB;View done;FrameLayout share,more;
    // Format panel
    FrameLayout panel;Spring panelS;float panelT;int panelH;boolean panelOpen,reopenKeyboard;float lastIme;
    ArrayList<TextView> styleChips=new ArrayList<>();ArrayList<View> charButtons=new ArrayList<>(),listButtons=new ArrayList<>();

    EditorPage(NotesStore.Note n,boolean isNew){
      super(NotesActivity.this);note=n;fresh=isNew;setBackgroundColor(p.bg);build("",false,true);col.setBackgroundColor(p.bg);
      bottom.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,new int[]{NotesUi.alpha(p.bg,0.92f),NotesUi.alpha(p.bg,0.7f),NotesUi.alpha(p.bg,0f)}));
      backButton(store.folderName(n.folder));
      done=NotesUi.roundButton(a,p,p.accent,0xFFFFFFFF,"checkmark","Done",()->{hideKeyboard();closePanel(false);});done.setVisibility(GONE);
      more=glass("ellipsis",p.label,"More",this::more);share=glass("share",p.label,"Share",()->{saveNow();share(note,EditorPage.this.ed.plainText());});
      navButton(share,true);navButton(more,true);navButton(done,true);
      date=Glint.text(a,"",13,500,p.label2);date.setGravity(Gravity.CENTER);date.setPadding(0,dp(4),0,dp(10));col.addView(date);
      ed=new NotesEditor(a,p);ed.setPadding(dp(20),0,dp(20),dp(40));ed.sortChecked=getSharedPreferences("notes",0).getBoolean("sort_checked",true);
      col.addView(ed,new LinearLayout.LayoutParams(-1,-2));
      ed.load(n.text,n.meta);ed.changed=()->{dirty=true;a.h.removeCallbacks(saver);a.h.postDelayed(saver,700);updateTools();};ed.undoChanged=this::updateTools;
      ed.setOnFocusChangeListener((v,has)->editing(has));ed.selectionChanged=()->{if(panelOpen)syncPanel();};
      updateDate();buildTools();buildPanel();
      scroller.listener=y->{nav.material(Math.min(1,y/(float)dp(10)));nav.invalidate();};
      nav.material(0);
      if(isNew){post(()->{ed.requestFocus();ed.setSelection(ed.getText().length());a.showKeyboard(ed);});}
    }
    void updateDate(){long t=note.modified;date.setText(android.text.format.DateFormat.getLongDateFormat(a).format(new Date(t))+" at "+android.text.format.DateFormat.getTimeFormat(a).format(new Date(t)));}
    @Override void insets(){super.insets();post(()->{int min=scroller.getHeight()-col.getPaddingTop()-col.getPaddingBottom()-date.getHeight();if(min>0)ed.setMinHeight(min);});panel.setPadding(0,0,0,a.insetBottom);}
    @Override void ime(float v){lastIme=v>0?v:lastIme;layoutBottom(v);boolean up=v>a.insetBottom+dp(40);setKeyRow(up||panelOpen);
      View f=a.getCurrentFocus();if(f==ed&&v>0)revealCaret(ed,false);}
    void layoutBottom(float v){
      float panelPx=panelH*panelT;float lift=Math.max(v,panelPx);float up=Math.max(0,lift-a.insetBottom);
      bottom.setTranslationY(-up);scroller.setExtraBottom(lift>0?lift+dp(BAR)-a.insetBottom:0);
      if(panel!=null)panel.setTranslationY(panelH*(1-panelT));
    }
    void editing(boolean has){done.setVisibility(has?VISIBLE:GONE);share.setVisibility(has?GONE:VISIBLE);more.setVisibility(has?GONE:VISIBLE);titlePadding();if(!has){closePanel(false);saveNow();}}
    void more(){
      ArrayList<Item> it=new ArrayList<>();
      it.add(new Item(note.pinned?"Unpin Note":"Pin Note",note.pinned?"pin.slash":"pin",()->{saveNow();store.setPinned(note,!note.pinned);}));
      it.add(new Item("Move Note","move",()->{saveNow();moveSheet(note,null);}));
      boolean sort=ed.sortChecked;it.add(new Item("Move Checked Items to Bottom","checklist",()->{ed.sortChecked=!sort;getSharedPreferences("notes",0).edit().putBoolean("sort_checked",!sort).apply();}).check(sort));
      it.add(Item.divider());
      it.add(new Item("Delete Note","trash",()->{saveNow();boolean was=!note.empty();store.trash(note);pop();if(was)toast("Moved to Recently Deleted");}).red());
      menu(more,it);
    }
    void saveNow(){a.h.removeCallbacks(saver);if(!dirty)return;dirty=false;String[] s=ed.serialize();store.save(note,s[0],s[1]);updateDate();}
    @Override void onLeaving(){saveNow();store.discardIfEmpty(note);}
    @Override void onRemoved(){saveNow();store.discardIfEmpty(note);}
    @Override boolean handleBack(){if(panelOpen){closePanel(false);return true;}return false;}

    // ---- toolbars ----
    void buildTools(){
      tools=new FrameLayout(a);bottom.addView(tools,new LinearLayout.LayoutParams(-1,dp(52)));bottom.setClipChildren(false);
      restRow=new LinearLayout(a);restRow.setGravity(Gravity.CENTER_VERTICAL);
      restRow.addView(glass("checklist",p.label,"Checklist",()->{ensureFocus(true);ed.applyStyle(NotesEditor.CHECK);}),new LinearLayout.LayoutParams(dp(48),dp(48)));
      LinearLayout.LayoutParams al=new LinearLayout.LayoutParams(dp(48),dp(48));al.leftMargin=dp(10);restRow.addView(glass("textformat",p.label,"Format",()->{ensureFocus(false);togglePanel();}),al);
      restRow.addView(new View(a),new LinearLayout.LayoutParams(0,1,1));
      restRow.addView(glass("compose",p.accent,"New Note",()->newNote(note.folder)),new LinearLayout.LayoutParams(dp(48),dp(48)));
      tools.addView(restRow,new FrameLayout.LayoutParams(-1,-1));
      keyRow=new LinearLayout(a);keyRow.setGravity(Gravity.CENTER_VERTICAL);keyRow.setPadding(dp(6),0,dp(6),0);
      keyRow.setBackground(new NotesUi.OvalDrawable(p.dark?0xF22C2C2E:0xFAFFFFFF,p.dark?0x26FFFFFF:0x14000000){@Override public void draw(Canvas c){Rect b=getBounds();float r=b.height()/2f;c.drawRoundRect(b.left,b.top,b.right,b.bottom,r,r,fill);}@Override public void getOutline(Outline o){o.setRoundRect(getBounds(),getBounds().height()/2f);}});
      keyRow.setElevation(dp(3));
      addKey("textformat","Format",this::togglePanel);addKey("checklist","Checklist",()->ed.applyStyle(NotesEditor.CHECK));addKey("list.bullet","Bulleted List",()->ed.applyStyle(NotesEditor.BULLET));
      undoB=addKey("undo","Undo",ed::undo);redoB=addKey("redo","Redo",ed::redo);
      keyRow.addView(new View(a),new LinearLayout.LayoutParams(0,1,1));
      addKey("keyboard.down","Hide Keyboard",()->{closePanel(false);hideKeyboard();});
      tools.addView(keyRow,new FrameLayout.LayoutParams(-1,-1));keyRow.setAlpha(0);keyRow.setVisibility(INVISIBLE);
      updateTools();
    }
    ImageView addKey(String glyph,String desc,Runnable run){ImageView v=NotesUi.barIcon(a,p.label,glyph,desc,run);v.setPadding(dp(11),dp(11),dp(11),dp(11));keyRow.addView(v,new LinearLayout.LayoutParams(dp(46),dp(46)));return v;}
    boolean keyShown;
    void setKeyRow(boolean on){if(on==keyShown)return;keyShown=on;View in=on?keyRow:restRow,out=on?restRow:keyRow;in.setVisibility(VISIBLE);
      if(!motion()){in.setAlpha(1);out.setAlpha(0);out.setVisibility(INVISIBLE);return;}
      in.setScaleX(0.94f);in.setScaleY(0.94f);in.animate().alpha(1).scaleX(1).scaleY(1).setDuration(180).start();out.animate().alpha(0).setDuration(120).withEndAction(()->{if(keyShown!=on)return;out.setVisibility(INVISIBLE);}).start();}
    void updateTools(){if(undoB!=null){undoB.setEnabled(ed.canUndo());undoB.setAlpha(ed.canUndo()?1f:0.35f);redoB.setEnabled(ed.canRedo());redoB.setAlpha(ed.canRedo()?1f:0.35f);}if(panelOpen)syncPanel();}
    void ensureFocus(boolean keyboard){if(!ed.hasFocus()){if(!keyboard)ed.setShowSoftInputOnFocus(false);ed.requestFocus();if(ed.getSelectionStart()<0)ed.setSelection(ed.getText().length());if(!keyboard)ed.setShowSoftInputOnFocus(true);}if(keyboard)a.showKeyboard(ed);}

    // ---- the Aa format panel (takes the keyboard's place, as on iPhone) ----
    void buildPanel(){
      panel=new FrameLayout(a);panel.setClickable(true);
      GradientDrawable bg=new GradientDrawable();bg.setColor(p.dark?0xFF1C1C1E:0xFFFFFFFF);float r=dp(24);bg.setCornerRadii(new float[]{r,r,r,r,0,0,0,0});panel.setBackground(bg);panel.setElevation(dp(10));
      LinearLayout box=new LinearLayout(a);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(dp(16),dp(14),dp(16),dp(10));panel.addView(box,new FrameLayout.LayoutParams(-1,-2));
      LinearLayout head=new LinearLayout(a);head.setGravity(Gravity.CENTER_VERTICAL);TextView ht=Glint.text(a,"Format",20,700,p.label);head.addView(ht,new LinearLayout.LayoutParams(0,-2,1));
      FrameLayout x=NotesUi.roundButton(a,p,p.dark?0xFF2C2C2E:0xFFF0F0F3,p.label2,"xmark","Close",()->closePanel(true));head.addView(x,new LinearLayout.LayoutParams(dp(34),dp(34)));box.addView(head);
      LinearLayout chipRows=new LinearLayout(a);chipRows.setOrientation(LinearLayout.VERTICAL);LinearLayout chips=null;
      String[] names={"Title","Heading","Subheading","Body","Monostyled"};int[] styles={NotesEditor.TITLE,NotesEditor.HEADING,NotesEditor.SUBHEADING,NotesEditor.BODY,NotesEditor.MONO};float[] sizes={20,17,15.5f,15,14};int[] weights={720,700,640,430,430};
      // Title, Heading, Subheading on one row; Body and Monostyled on the next (no sideways scrolling).
      for(int i=0;i<names.length;i++){if(i==0||i==3){chips=new LinearLayout(a);LinearLayout.LayoutParams rl0=new LinearLayout.LayoutParams(-1,dp(44));rl0.topMargin=dp(i==0?0:8);chipRows.addView(chips,rl0);}
        int st=styles[i];TextView c=Glint.text(a,names[i],sizes[i],weights[i],p.label);if(st==NotesEditor.MONO)c.setTypeface(Typeface.MONOSPACE);c.setGravity(Gravity.CENTER);c.setSingleLine();c.setTag(st);
        c.setOnClickListener(v->{ed.applyStyle(st);syncPanel();Haptics.tick(v);});NotesUi.pressScale(c,0.94f);LinearLayout.LayoutParams cl=new LinearLayout.LayoutParams(0,-1,1);if(i!=0&&i!=3)cl.leftMargin=dp(8);chips.addView(c,cl);styleChips.add(c);}
      LinearLayout.LayoutParams hl=new LinearLayout.LayoutParams(-1,-2);hl.topMargin=dp(14);box.addView(chipRows,hl);
      LinearLayout row=new LinearLayout(a);row.setGravity(Gravity.CENTER_VERTICAL);LinearLayout.LayoutParams rl=new LinearLayout.LayoutParams(-1,dp(48));rl.topMargin=dp(12);box.addView(row,rl);
      LinearLayout chars=segment();String[] cg={"bold","italic","underline","strike"};String[] cn={"Bold","Italic","Underline","Strikethrough"};
      for(int i=0;i<4;i++){int k=i;View b=segButton(chars,cg[i],cn[i],()->{ed.toggleChar(k);syncPanel();});charButtons.add(b);}
      row.addView(chars,new LinearLayout.LayoutParams(0,-1,1));
      LinearLayout lists=segment();String[] lg={"list.bullet","list.dash","list.number","checklist"};String[] ln={"Bulleted List","Dashed List","Numbered List","Checklist"};int[] ls={NotesEditor.BULLET,NotesEditor.DASH,NotesEditor.NUMBER,NotesEditor.CHECK};
      for(int i=0;i<4;i++){int st=ls[i];View b=segButton(lists,lg[i],ln[i],()->{ed.applyStyle(st);syncPanel();});b.setTag(st);listButtons.add(b);}
      LinearLayout.LayoutParams ll=new LinearLayout.LayoutParams(0,-1,1);ll.leftMargin=dp(10);row.addView(lists,ll);
      addView(panel,indexOfChild(bottom),new LayoutParams(-1,-2,Gravity.BOTTOM));panel.setVisibility(INVISIBLE);
      panelS=new Spring(this,0,v->{panelT=Math.max(0,v);layoutBottom(a.ime);},0.002f).tune(new float[]{0.4f,0.92f});
    }
    LinearLayout segment(){LinearLayout s=new LinearLayout(a);s.setBackground(NotesUi.round(p.dark?0xFF2C2C2E:0xFFF0F0F3,dp(12)));s.setClipToOutline(true);s.setPadding(dp(3),dp(3),dp(3),dp(3));return s;}
    View segButton(LinearLayout seg,String glyph,String desc,Runnable run){ImageView v=new ImageView(a);v.setImageDrawable(NotesUi.icon(glyph,p.label));v.setPadding(dp(10),dp(8),dp(10),dp(8));v.setContentDescription(desc);v.setOnClickListener(x->{Haptics.tick(x);run.run();});
      seg.addView(v,new LinearLayout.LayoutParams(0,-1,1));return v;}
    void syncPanel(){
      int st=ed.currentStyle();
      for(TextView c:styleChips){boolean on=((Integer)c.getTag())==st||(st>=NotesEditor.BULLET&&((Integer)c.getTag())==NotesEditor.BODY);c.setBackground(on?NotesUi.round(p.accent,dp(12)):NotesUi.round(p.dark?0xFF2C2C2E:0xFFF0F0F3,dp(12)));c.setTextColor(on?(p.dark?0xFF000000:0xFFFFFFFF):p.label);}
      for(int i=0;i<4;i++){boolean on=ed.charActive(i);charButtons.get(i).setBackground(on?NotesUi.round(NotesUi.alpha(p.accent,0.9f),dp(9)):null);}
      for(View b:listButtons){boolean on=((Integer)b.getTag())==st;b.setBackground(on?NotesUi.round(NotesUi.alpha(p.accent,0.9f),dp(9)):null);}
    }
    void togglePanel(){if(panelOpen)closePanel(true);else openPanel();}
    void openPanel(){
      if(panelOpen)return;panelOpen=true;reopenKeyboard=a.keyboardUp();
      panel.measure(MeasureSpec.makeMeasureSpec(getWidth(),MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));
      panelH=Math.max(panel.getMeasuredHeight(),reopenKeyboard?(int)lastIme:0);FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)panel.getLayoutParams();lp.height=panelH;panel.setLayoutParams(lp);
      panel.setVisibility(VISIBLE);syncPanel();setKeyRow(true);
      if(reopenKeyboard){try{ed.getWindowInsetsController().hide(WindowInsets.Type.ime());}catch(Exception e){}}
      if(motion())panelS.to(1);else panelS.snap(1);
      ed.setShowSoftInputOnFocus(false);
    }
    void closePanel(boolean keyboard){
      if(!panelOpen)return;panelOpen=false;ed.setShowSoftInputOnFocus(true);
      if(keyboard&&ed.hasFocus()){a.showKeyboard(ed);}
      if(motion())panelS.to(0,()->{if(!panelOpen)panel.setVisibility(INVISIBLE);});else{panelS.snap(0);panel.setVisibility(INVISIBLE);}
      setKeyRow(a.keyboardUp()||keyboard);
    }
  }
}
