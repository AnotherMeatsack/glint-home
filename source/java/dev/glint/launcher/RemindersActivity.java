package dev.glint.launcher;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.*;
import android.text.style.ForegroundColorSpan;
import android.text.style.ImageSpan;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.util.*;

/**
 * Reminders, after iPhone's (iOS 26): the home with Today, Scheduled, All, Flagged and Completed tiles and My Lists
 * (coloured, with icons; add, rename, recolour, reorder), then lists where you add by tapping empty space, tick with a
 * filling circle, swipe to delete or flag, hold and drag to reorder, and open Details for date, time, repeat, flag,
 * priority, notes and list. Alerts come from {@link RemindersAlarms}. Everything stays on the phone.
 *
 * Launch with {@code new Intent(ctx, RemindersActivity.class)}. Optional extras: {@link #EXTRA_LIST} (long list id),
 * {@link #EXTRA_REMINDER} (long, opens the reminder's list; notifications use this) and {@link #EXTRA_NEW} (boolean,
 * start typing a new reminder in the default list).
 */
public class RemindersActivity extends NotesShell implements RemindersStore.Listener {
  static final String EXTRA_LIST="list",EXTRA_REMINDER="reminder",EXTRA_NEW="new";
  static final int LIST=0,TODAY=1,SCHEDULED=2,ALL=3,FLAGGED=4,COMPLETED=5;
  RemindersStore store;

  @Override int accentLight(){return 0xFF007AFF;}
  @Override int accentDark(){return 0xFF0A84FF;}

  @Override protected void onCreate(Bundle state){
    super.onCreate(state);store=RemindersStore.get(this);store.listen(this);stage.setBackgroundColor(p.grouped);
    setRoot(new HomePage());
    if(state!=null){int kind=state.getInt("kind",-1);long list=state.getLong("list",-1);if(kind==LIST&&store.list(list)!=null)addQuiet(new ListPage(LIST,list));else if(kind>LIST)addQuiet(new ListPage(kind,-1));}
    handle(getIntent());
    RemindersAlarms.channel(this);
    h.postDelayed(()->RemindersAlarms.rescheduleAll(this,false),1500);
  }
  @Override protected void onNewIntent(Intent i){super.onNewIntent(i);setIntent(i);handle(i);}
  void handle(Intent i){
    if(i==null)return;long list=-1;
    if(i.hasExtra(EXTRA_REMINDER)){RemindersStore.Rem r=store.rem(i.getLongExtra(EXTRA_REMINDER,-1));if(r!=null){list=r.list;RemindersAlarms.dismiss(this,r.id);}i.removeExtra(EXTRA_REMINDER);}
    if(i.hasExtra(EXTRA_LIST)){list=i.getLongExtra(EXTRA_LIST,-1);i.removeExtra(EXTRA_LIST);}
    boolean add=i.getBooleanExtra(EXTRA_NEW,false);i.removeExtra(EXTRA_NEW);
    if(add&&list<0&&store.defaultList()!=null)list=store.defaultList().id;
    if(list>=0&&store.list(list)!=null){
      Page t=top();if(t instanceof ListPage&&((ListPage)t).kind==LIST&&((ListPage)t).listId==list){if(add)((ListPage)t).addAtEnd();return;}
      trimTo(1);
      ListPage lp=new ListPage(LIST,list);
      if(stage.getWidth()==0){addQuiet(lp);if(add)h.postDelayed(lp::addAtEnd,350);}else{push(lp);if(add)h.postDelayed(lp::addAtEnd,420);}
    }
  }
  @Override protected void onSaveInstanceState(Bundle out){super.onSaveInstanceState(out);Page t=top();if(t instanceof ListPage){out.putInt("kind",((ListPage)t).kind);out.putLong("list",((ListPage)t).listId);}}
  @Override protected void onPause(){Page t=top();if(t instanceof ListPage)((ListPage)t).commitEditing();super.onPause();}
  @Override protected void onDestroy(){store.unlisten(this);super.onDestroy();}
  @Override public void changed(){for(Page pg:stack){if(pg instanceof HomePage)((HomePage)pg).dirty();if(pg instanceof ListPage)((ListPage)pg).dirty();}}

  void askNotifications(){
    if(checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED)return;
    if(getSharedPreferences("reminders",0).getBoolean("asked_notify",false))return;getSharedPreferences("reminders",0).edit().putBoolean("asked_notify",true).apply();
    requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},61);
  }

  // =============================================================================================================
  // Shared bits
  int kindColor(int kind){switch(kind){case TODAY:return p.blue;case SCHEDULED:return p.red;case ALL:return p.dark?0xFF5A5A5F:0xFF3A3A3C;case FLAGGED:return p.orange;case COMPLETED:return p.gray;default:return p.accent;}}
  static String kindName(int kind){switch(kind){case TODAY:return "Today";case SCHEDULED:return "Scheduled";case ALL:return "All";case FLAGGED:return "Flagged";case COMPLETED:return "Completed";default:return "";}}
  String kindGlyph(int kind){switch(kind){case TODAY:return "calendar.today.fill";case SCHEDULED:return "calendar.fill";case ALL:return "tray2.fill";case FLAGGED:return "flag.fill";case COMPLETED:return "checkmark";default:return "list.bullet";}}
  /** A coloured disc with a white glyph (list and tile icons). */
  View disc(String glyph,int color,int sizeDp,String label){
    View v=new View(this){final Paint pt=new Paint(Paint.ANTI_ALIAS_FLAG);Drawable ic;
      @Override protected void onDraw(Canvas c){float r=getWidth()/2f;pt.setColor(color);c.drawCircle(r,r,r,pt);if(ic==null){ic=NotesUi.icon(glyph,0xFFFFFFFF);if(ic instanceof NotesUi.Icon){((NotesUi.Icon)ic).cut(color);if(label!=null)((NotesUi.Icon)ic).label(label);}else if(ic instanceof MailViews.Icon)((MailViews.Icon)ic).cut(color);}
        int in=Math.round(getWidth()*0.22f);ic.setBounds(in,in,getWidth()-in,getWidth()-in);ic.draw(c);}};
    v.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp),dp(sizeDp)));v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);return v;
  }
  /** iOS 26 bottom capsule: "+ New Reminder" in the list's colour. */
  LinearLayout newButton(int color,Runnable run){
    LinearLayout b=new LinearLayout(this);b.setGravity(Gravity.CENTER_VERTICAL);b.setPadding(dp(12),0,dp(18),0);
    b.setBackground(new NotesUi.OvalDrawable(p.dark?0xE62C2C2E:0xF5FFFFFF,p.dark?0x26FFFFFF:0x14000000){@Override public void draw(Canvas c){Rect r=getBounds();float rr=r.height()/2f;c.drawRoundRect(r.left,r.top,r.right,r.bottom,rr,rr,fill);}@Override public void getOutline(Outline o){o.setRoundRect(getBounds(),getBounds().height()/2f);}});
    b.setElevation(dp(2));ImageView g=new ImageView(this);g.setImageDrawable(NotesUi.icon("plus.circle.fill",color));b.addView(g,new LinearLayout.LayoutParams(dp(24),dp(24)));
    TextView t=Glint.text(this,"New Reminder",17,640,color);t.setPadding(dp(8),0,0,0);b.addView(t);b.setOnClickListener(v->run.run());NotesUi.pressScale(b,0.95f);b.setContentDescription("New Reminder");return b;
  }

  void listMenu(View anchor,RemindersStore.RList l){
    ArrayList<Item> it=new ArrayList<>();
    it.add(new Item("Show List Info","info",()->listSheet(l)));
    it.add(new Item("Make Default List","checkmark",()->getSharedPreferences("reminders",0).edit().putLong("default_list",l.id).apply()).check(store.defaultList()==l));
    it.add(Item.divider());
    it.add(new Item("Delete List","trash",()->deleteList(l,null)).red());
    menu(anchor,it);
  }
  void deleteList(RemindersStore.RList l,Runnable cancelled){
    int n=store.countOpen(l.id)+store.countDone(l.id);
    alert("Delete \""+l.name+"\"?",n==0?"This list will be deleted.":"This will delete all "+n+(n==1?" reminder":" reminders")+" in this list.",new String[]{"Cancel","Delete"},1,-1,(i,t)->{
      if(i!=1){if(cancelled!=null)cancelled.run();return;}
      for(int k=stack.size()-1;k>=1;k--){Page pg=stack.get(k);if(pg instanceof ListPage&&((ListPage)pg).listId==l.id){popTo(k-1);break;}}
      store.deleteList(l);Haptics.confirm(stage);});
  }

  // =============================================================================================================
  /** The home: search, smart-list tiles, My Lists. */
  final class HomePage extends Page {
    LinearLayout content;NotesUi.SearchField search;TextView cancel;boolean searching,dirty;LinearLayout searchRow;
    HomePage(){
      super(RemindersActivity.this);build("Lists",false,true);navTitle.setAlpha(0);
      navButton(glass("ellipsis",p.label,"More",()->{ArrayList<Item> it=new ArrayList<>();it.add(new Item("New List","plus.circle",()->listSheet(null)));
        it.add(new Item("Clear All Completed","trash",()->alert("Clear All Completed?","Completed reminders in every list will be deleted.",new String[]{"Cancel","Clear"},1,-1,(i,t)->{if(i==1)store.clearCompleted(-1);})).red().off(store.completed().isEmpty()));menu(navRight,it);}),true);
      searchRow=new LinearLayout(a);searchRow.setGravity(Gravity.CENTER_VERTICAL);searchRow.setPadding(dp(16),dp(2),dp(16),dp(12));
      search=new NotesUi.SearchField(a,p,"Search");searchRow.addView(search,new LinearLayout.LayoutParams(0,dp(40),1));
      cancel=Glint.text(a,"Cancel",17,430,p.accent);cancel.setPadding(dp(14),dp(8),dp(2),dp(8));cancel.setVisibility(GONE);cancel.setOnClickListener(v->endSearch());NotesUi.pressFade(cancel);searchRow.addView(cancel);
      col.addView(searchRow);
      search.edit.setOnFocusChangeListener((v,has)->{if(has&&!searching){searching=true;cancel.setVisibility(VISIBLE);rebuild();}});
      search.edit.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int x,int y,int z){}public void onTextChanged(CharSequence s,int x,int y,int z){}public void afterTextChanged(Editable s){if(searching)rebuild();}});
      search.edit.setOnEditorActionListener((v,id,e)->{hideKeyboard();return true;});
      content=new LinearLayout(a);content.setOrientation(LinearLayout.VERTICAL);col.addView(content);
      LinearLayout nb=newButton(p.accent,()->{RemindersStore.RList l=store.defaultList();if(l==null)return;ListPage lp=new ListPage(LIST,l.id);push(lp);h.postDelayed(lp::addAtEnd,380);});
      bottom.addView(nb,new LinearLayout.LayoutParams(-2,dp(48)));bottom.addView(new View(a),new LinearLayout.LayoutParams(0,1,1));
      TextView add=glassText("Add List",false,()->listSheet(null));add.setTextColor(p.accent);bottom.addView(add,new LinearLayout.LayoutParams(-2,dp(48)));
      rebuild();
    }
    @Override void scrolled(float y){super.scrolled(y);navTitle.setAlpha(Math.max(0,Math.min(1,(y-dp(40))/dp(20))));}
    @Override void ime(float v){super.ime(v);boolean hide=searching&&v>a.insetBottom+dp(40);bottom.setAlpha(hide?0:1);bottom.setVisibility(hide?INVISIBLE:VISIBLE);}
    boolean quiet;
    void dirty(){if(quiet)return;if(a.top()==this&&getVisibility()==VISIBLE)rebuild();else dirty=true;}
    @Override void onShown(){if(dirty){dirty=false;rebuild();}}
    @Override boolean handleBack(){if(searching){endSearch();return true;}return false;}
    void endSearch(){searching=false;search.edit.setText("");hideKeyboard();cancel.setVisibility(GONE);rebuild();}
    void rebuild(){
      content.removeAllViews();
      if(searching){results(search.edit.getText().toString());return;}
      // Smart lists, two to a row.
      int[] kinds={TODAY,SCHEDULED,ALL,FLAGGED,COMPLETED};LinearLayout row=null;
      for(int i=0;i<kinds.length;i++){if(i%2==0){row=new LinearLayout(a);row.setPadding(dp(16),0,dp(16),dp(12));content.addView(row);}
        View t=tile(kinds[i]);float fs=getResources().getConfiguration().fontScale;LinearLayout.LayoutParams tl=new LinearLayout.LayoutParams(0,dp(56+32*Math.max(1f,fs)),1);if(i%2==1)tl.leftMargin=dp(12);row.addView(t,tl);}
      View spacer=new View(a);LinearLayout.LayoutParams sl=new LinearLayout.LayoutParams(0,1,1);sl.leftMargin=dp(12);row.addView(spacer,sl);
      TextView my=Glint.text(a,"My Lists",22,720,p.label);my.setPadding(dp(20),dp(14),dp(20),dp(10));my.setAccessibilityHeading(true);content.addView(my);
      LinearLayout card=NotesUi.card(a,p);content.addView(card);
      NotesScroller.Reorder re=new NotesScroller.Reorder(scroller,card,new NotesScroller.Reorder.Host(){
        @Override public void moved(int from,int to){quiet=true;store.moveList(from,to);quiet=false;}
        @Override public void held(View r){int i=card.indexOfChild(r);if(i>=0&&i<store.lists.size())listMenu(r,store.lists.get(i));}});
      for(int i=0;i<store.lists.size();i++){RemindersStore.RList l=store.lists.get(i);NotesUi.SwipeRow r=listRow(l);r.reorder=re;if(i==store.lists.size()-1)r.separator=false;card.addView(r);}
    }
    View tile(int kind){
      int n=kind==TODAY?store.today().size():kind==SCHEDULED?store.scheduled().size():kind==ALL?store.all().size():kind==FLAGGED?store.flagged().size():store.completed().size();
      FrameLayout t=new FrameLayout(a);t.setBackground(NotesUi.round(p.card,dp(14)));t.setElevation(p.dark?0:dp(0.5f));
      String day=String.valueOf(Calendar.getInstance().get(Calendar.DAY_OF_MONTH));
      View d=disc(kindGlyph(kind),kindColor(kind),32,kind==TODAY?day:null);FrameLayout.LayoutParams dl=new FrameLayout.LayoutParams(dp(32),dp(32));dl.leftMargin=dp(12);dl.topMargin=dp(12);t.addView(d,dl);
      if(kind!=COMPLETED){TextView c=Glint.numerals(Glint.text(a,String.valueOf(n),28,720,p.label));FrameLayout.LayoutParams cl=new FrameLayout.LayoutParams(-2,-2,Gravity.END|Gravity.TOP);cl.rightMargin=dp(14);cl.topMargin=dp(10);t.addView(c,cl);}
      TextView name=Glint.text(a,kindName(kind),16,640,p.label2);FrameLayout.LayoutParams nl=new FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM|Gravity.START);nl.leftMargin=dp(14);nl.bottomMargin=dp(11);t.addView(name,nl);
      t.setOnClickListener(v->{Haptics.tick(v);push(new ListPage(kind,-1));});NotesUi.pressScale(t,0.95f);t.setContentDescription(kindName(kind)+(kind==COMPLETED?"":", "+n));
      return t;
    }
    NotesUi.SwipeRow listRow(RemindersStore.RList l){
      NotesUi.SwipeRow row=new NotesUi.SwipeRow(a,p);row.destructive(p.red);row.sepInset=dp(62);
      LinearLayout r=new LinearLayout(a);r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(dp(14),0,dp(14),0);r.setMinimumHeight(dp(56));
      r.addView(disc(l.icon,l.color,34,null));
      TextView t=NotesUi.line(a,l.name,17,500,p.label);t.setPadding(dp(14),0,0,0);r.addView(t,new LinearLayout.LayoutParams(0,-2,1));
      int n=store.countOpen(l.id);TextView c=Glint.numerals(Glint.text(a,String.valueOf(n),17,430,p.label2));c.setPadding(dp(8),0,dp(8),0);r.addView(c);r.addView(chevronView());
      row.setContent(r);row.face.setForeground(NotesUi.ripple(p,null));row.setContentDescription(l.name+", "+n+(n==1?" reminder":" reminders"));
      row.setOnClickListener(v->push(new ListPage(LIST,l.id)));
      row.trail(new NotesUi.SwipeRow.Action("trash.fill","Delete",p.red,()->deleteList(l,row::close)));
      row.trail(new NotesUi.SwipeRow.Action("info","Info",p.gray,()->listSheet(l)));
      float[] raw=new float[1];row.setOnTouchListener((v,e)->{raw[0]=e.getRawY();return false;});
      row.setOnLongClickListener(v->{row.startDrag(raw[0]);return true;});
      return row;
    }
    void results(String q){
      ArrayList<RemindersStore.Rem> found=store.search(q);
      if(q.trim().isEmpty()){TextView hint=Glint.text(a,"Search reminders by title or notes.",15,430,p.label2);hint.setGravity(Gravity.CENTER);hint.setPadding(dp(40),dp(60),dp(40),0);content.addView(hint);return;}
      if(found.isEmpty()){TextView none=Glint.text(a,"No Results",17,600,p.label2);none.setGravity(Gravity.CENTER);none.setPadding(0,dp(80),0,0);content.addView(none);return;}
      LinearLayout card=NotesUi.card(a,p);content.addView(card);
      for(int i=0;i<found.size()&&i<200;i++){RemindersStore.Rem r=found.get(i);RemindersStore.RList l=store.list(r.list);
        LinearLayout row=new LinearLayout(a);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(16),dp(10),dp(14),dp(10));row.setMinimumHeight(dp(54));
        Check ck=new Check(a,l.color);ck.set(r.done,false);row.addView(ck,new LinearLayout.LayoutParams(dp(24),dp(24)));
        LinearLayout w=new LinearLayout(a);w.setOrientation(LinearLayout.VERTICAL);w.setPadding(dp(12),0,0,0);
        TextView t=NotesUi.line(a,r.title,17,430,r.done?p.label2:p.label);w.addView(t);
        String sub=l.name+(r.due!=0?" · "+RemindersAlarms.describe(a,r):"");TextView s=NotesUi.line(a,sub,14,430,p.label2);w.addView(s);
        row.addView(w,new LinearLayout.LayoutParams(0,-2,1));row.addView(chevronView());row.setBackground(NotesUi.ripple(p,null));
        row.setOnClickListener(v->{hideKeyboard();push(new ListPage(LIST,l.id));});addToCard(card,row);}
    }
  }

  // =============================================================================================================
  /** The ticking circle: a ring that fills with the list colour, with a little bloom. */
  static final class Check extends View {
    int color;boolean on;float t;final Spring s;final Paint pt=new Paint(Paint.ANTI_ALIAS_FLAG);float bloom;Spring bs;final float d;int ring;
    Check(NotesShell a,int color){super(a);this.color=color;d=a.d;ring=a.p.dark?0x66EBEBF5:0x4D3C3C43;s=new Spring(this,0,v->{t=v;invalidate();},0.002f).tune(new float[]{0.32f,0.62f});bs=new Spring(this,0,v->{bloom=v;invalidate();},0.002f).tune(new float[]{0.5f,1f});
      setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
    void set(boolean v,boolean animate){on=v;if(animate&&StudioMotion.enabled(getContext())){s.to(v?1:0);if(v){bs.snapQuiet(0);bs.to(1);}}else{s.snap(v?1:0);}}
    @Override protected void onDraw(Canvas c){
      float cx=getWidth()/2f,cy=getHeight()/2f,r=Math.min(cx,cy)-d*1.2f;
      pt.setStyle(Paint.Style.STROKE);pt.setStrokeWidth(d*1.7f);pt.setColor(NotesUi.blend(ring,color,Math.min(1,Math.max(0,t)*1.5f)));c.drawCircle(cx,cy,r,pt);
      if(t>0.01f){pt.setStyle(Paint.Style.FILL);pt.setColor(color);c.drawCircle(cx,cy,r*0.68f*Math.max(0,Math.min(1.12f,t)),pt);}
      if(bloom>0.01f&&bloom<0.99f&&on){pt.setStyle(Paint.Style.STROKE);pt.setStrokeWidth(d*1.4f*(1-bloom));pt.setColor(NotesUi.alpha(color,0.55f*(1-bloom)));c.drawCircle(cx,cy,r*(1+0.7f*bloom),pt);}
    }
  }

  // =============================================================================================================
  /** A list, or a smart list. */
  final class ListPage extends Page {
    final int kind;final long listId;int color;boolean showDone;int busy;boolean pendingDirty;RemRow editing;
    LinearLayout content,openGroup;TextView doneLine;View addArea;
    FrameLayout tools;LinearLayout restRow,keyRow;boolean keyShown;LinearLayout newBtn;
    ListPage(int kind,long listId){
      super(RemindersActivity.this);this.kind=kind;this.listId=listId;RemindersStore.RList l=store.list(listId);
      color=kind==LIST?(l==null?p.accent:l.color):kindColor(kind);if(kind==ALL)color=p.dark?0xFFEBEBF0:0xFF1C1C1E;
      setBackgroundColor(p.bg);build(kind==LIST?(l==null?"":l.name):kindName(kind),true,true);col.setBackgroundColor(p.bg);large.setTextColor(color);
      if(kind==ALL)large.setTextColor(p.label);
      bottom.setBackground(new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.BOTTOM_TOP,new int[]{NotesUi.alpha(p.bg,0.92f),NotesUi.alpha(p.bg,0.7f),NotesUi.alpha(p.bg,0f)}));
      backButton("Lists");
      navButton(glass("ellipsis",p.label,"More",this::more),true);
      showDone=kind==COMPLETED||(kind==LIST&&getSharedPreferences("reminders",0).getBoolean("show_done_"+listId,false));
      content=new LinearLayout(a);content.setOrientation(LinearLayout.VERTICAL);col.addView(content);
      buildTools();
      scroller.emptyTap=y->{if(editing!=null){commitEditing();hideKeyboard();return;}if(kind!=COMPLETED&&y>content.getTop()+(addArea!=null?addArea.getTop():content.getHeight())-dp(4))addAtEnd();};
      rebuild();
    }
    int rowColor(RemindersStore.Rem r){return kind==LIST?color:store.color(r.list);}
    void dirty(){if(kind==LIST&&store.list(listId)==null)return;if(busy>0||editing!=null||a.top()!=this||getVisibility()!=VISIBLE){pendingDirty=true;return;}rebuild();}
    void release(){busy=Math.max(0,busy-1);if(busy==0&&pendingDirty&&editing==null){pendingDirty=false;rebuild();}}
    void release2(){if(busy==0&&pendingDirty&&editing==null){pendingDirty=false;rebuild();}}
    @Override void onShown(){if(pendingDirty&&editing==null&&busy==0){pendingDirty=false;rebuild();}}
    @Override void onLeaving(){commitEditing();}
    @Override boolean handleBack(){return false;}
    void commitEditing(){if(editing!=null)editing.endEdit();}

    void more(){
      ArrayList<Item> it=new ArrayList<>();RemindersStore.RList l=store.list(listId);
      if(kind==LIST&&l!=null){it.add(new Item("Show List Info","info",()->listSheet(l)));it.add(Item.divider());}
      if(kind==LIST){boolean s=showDone;it.add(new Item(s?"Hide Completed":"Show Completed",s?"eye":"eye",()->{showDone=!s;getSharedPreferences("reminders",0).edit().putBoolean("show_done_"+listId,showDone).apply();rebuild();}));}
      if(kind==LIST||kind==COMPLETED){int n=kind==LIST?store.countDone(listId):store.completed().size();
        it.add(new Item("Clear Completed","trash",()->alert("Clear "+n+" Completed?","These reminders will be deleted.",new String[]{"Cancel","Clear"},1,-1,(i,t)->{if(i==1)store.clearCompleted(kind==LIST?listId:-1);})).off(n==0));}
      if(kind==LIST&&l!=null){it.add(Item.divider());it.add(new Item("Delete List","trash",()->deleteList(l,null)).red());}
      if(it.isEmpty())return;menu(navRight,it);
    }

    ArrayList<RemindersStore.Rem> data(){
      switch(kind){case TODAY:return store.today();case SCHEDULED:return store.scheduled();case ALL:return store.all();case FLAGGED:return store.flagged();case COMPLETED:return store.completed();default:return store.inList(listId,false);}
    }
    void rebuild(){
      content.removeAllViews();openGroup=null;ArrayList<RemindersStore.Rem> items=data();
      if(kind==LIST){int nd=store.countDone(listId);if(nd>0){
        LinearLayout dl=new LinearLayout(a);dl.setGravity(Gravity.CENTER_VERTICAL);dl.setPadding(dp(20),0,dp(20),dp(8));
        TextView t=Glint.text(a,nd+" Completed",15,430,p.label2);dl.addView(t);
        TextView dot=Glint.text(a,"  •  ",15,430,p.label2);dl.addView(dot);
        TextView clear=Glint.text(a,"Clear",15,560,color);clear.setOnClickListener(v->alert("Clear "+nd+" Completed?","These reminders will be deleted.",new String[]{"Cancel","Clear"},1,-1,(i,x)->{if(i==1)store.clearCompleted(listId);}));NotesUi.pressFade(clear);dl.addView(clear);
        dl.addView(new View(a),new LinearLayout.LayoutParams(0,1,1));
        TextView show=Glint.text(a,showDone?"Hide":"Show",15,560,color);show.setOnClickListener(v->{showDone=!showDone;getSharedPreferences("reminders",0).edit().putBoolean("show_done_"+listId,showDone).apply();rebuild();});NotesUi.pressFade(show);dl.addView(show);
        content.addView(dl);content.addView(NotesUi.hairline(a,p));}}
      if(kind==LIST){
        openGroup=group();content.addView(openGroup);
        NotesScroller.Reorder re=new NotesScroller.Reorder(scroller,openGroup,new NotesScroller.Reorder.Host(){
          @Override public void moved(int from,int to){ArrayList<RemindersStore.Rem> order=new ArrayList<>();for(int i=0;i<openGroup.getChildCount();i++){View v=openGroup.getChildAt(i);if(v instanceof RemRow&&!((RemRow)v).draft)order.add(((RemRow)v).r);}
            boolean was=pendingDirty;busy++;store.reorder(order);busy--;pendingDirty=was;}
          @Override public void held(View row){if(row instanceof RemRow)((RemRow)row).contextMenu();}});
        for(RemindersStore.Rem r:items){RemRow row=new RemRow(this,r);row.reorder=re;openGroup.addView(row);}
        if(showDone){ArrayList<RemindersStore.Rem> done=new ArrayList<>();for(RemindersStore.Rem r:store.inList(listId,true))if(r.done)done.add(r);
          if(!done.isEmpty()){LinearLayout g=group();content.addView(g);for(RemindersStore.Rem r:done)g.addView(new RemRow(this,r));}}
      }else if(kind==SCHEDULED||kind==TODAY){
        String cur=null;LinearLayout g=null;
        for(RemindersStore.Rem r:items){String s=dayHeader(r);if(!s.equals(cur)){cur=s;content.addView(header(s,s.equals("Overdue")?p.red:p.label));g=group();content.addView(g);}g.addView(new RemRow(this,r));}
        openGroup=g;
      }else if(kind==ALL){
        for(RemindersStore.RList l:store.lists){ArrayList<RemindersStore.Rem> in=new ArrayList<>();for(RemindersStore.Rem r:items)if(r.list==l.id)in.add(r);if(in.isEmpty())continue;
          content.addView(header(l.name,l.color));LinearLayout g=group();content.addView(g);for(RemindersStore.Rem r:in)g.addView(new RemRow(this,r));openGroup=g;}
      }else{LinearLayout g=group();content.addView(g);for(RemindersStore.Rem r:items)g.addView(new RemRow(this,r));openGroup=g;}
      if(openGroup==null){openGroup=group();content.addView(openGroup);}
      fixSeparators();
      boolean empty=items.isEmpty()&&!(kind==LIST&&showDone&&store.countDone(listId)>0);
      addArea=new FrameLayout(a);addArea.setMinimumHeight(dp(empty?320:160));
      if(empty){TextView none=Glint.text(a,kind==COMPLETED?"No Completed Reminders":kind==SCHEDULED?"No Scheduled Reminders":kind==FLAGGED?"No Flagged Reminders":kind==TODAY?"Nothing Due Today":"No Reminders",17,500,p.label3);none.setGravity(Gravity.CENTER);
        ((FrameLayout)addArea).addView(none,new FrameLayout.LayoutParams(-1,dp(240),Gravity.CENTER));}
      content.addView(addArea,new LinearLayout.LayoutParams(-1,-2));
    }
    String dayHeader(RemindersStore.Rem r){
      if(RemindersStore.overdue(r)&&!(r.hasTime&&RemindersStore.startOfDay(r.due)==RemindersStore.startOfDay(System.currentTimeMillis())))return "Overdue";
      long day=RemindersStore.startOfDay(r.due),today=RemindersStore.startOfDay(System.currentTimeMillis());long diff=Math.round((day-today)/86_400_000.0);
      if(diff==0)return "Today";if(diff==1)return "Tomorrow";
      Calendar a=Calendar.getInstance(),b=Calendar.getInstance();b.setTimeInMillis(r.due);
      return new java.text.SimpleDateFormat(a.get(Calendar.YEAR)==b.get(Calendar.YEAR)?"EEE, MMM d":"EEE, MMM d, yyyy",Locale.getDefault()).format(new Date(r.due));
    }
    TextView header(String s,int c){TextView t=Glint.text(a,s,20,700,c);t.setPadding(dp(20),dp(18),dp(20),dp(4));t.setAccessibilityHeading(true);return t;}
    LinearLayout group(){LinearLayout g=new LinearLayout(a);g.setOrientation(LinearLayout.VERTICAL);return g;}
    void fixSeparators(){for(int i=0;i<content.getChildCount();i++){View v=content.getChildAt(i);if(v instanceof LinearLayout&&((LinearLayout)v).getOrientation()==LinearLayout.VERTICAL){LinearLayout g=(LinearLayout)v;for(int k=0;k<g.getChildCount();k++)if(g.getChildAt(k) instanceof NotesUi.SwipeRow)((NotesUi.SwipeRow)g.getChildAt(k)).separator=true;}}}

    /** Starts a new reminder at the end of the list (or after `after`), with the keyboard up. */
    void addAtEnd(){addAfter(null);}
    void addAfter(RemRow after){
      if(kind==COMPLETED)return;
      RemindersStore.RList l=kind==LIST?store.list(listId):store.defaultList();if(l==null)return;
      RemindersStore.Rem r=new RemindersStore.Rem();r.list=l.id;
      if(kind==TODAY||kind==SCHEDULED){r.due=RemindersStore.startOfDay(System.currentTimeMillis());}
      if(kind==FLAGGED)r.flagged=true;
      RemRow row=new RemRow(this,r,true);row.after=after==null?null:after.r;
      LinearLayout g=after!=null&&after.getParent() instanceof LinearLayout?(LinearLayout)after.getParent():openGroup;
      int idx=after!=null?g.indexOfChild(after)+1:g.getChildCount();
      if(addArea!=null&&addArea instanceof FrameLayout&&((FrameLayout)addArea).getChildCount()>0)((FrameLayout)addArea).removeAllViews();
      NotesUi.flip(g,()->g.addView(row,Math.max(0,Math.min(g.getChildCount(),idx))));
      row.beginEdit();
    }

    // ---- the bar: "New Reminder", or the quick-edit tools while typing ----
    void buildTools(){
      tools=new FrameLayout(a);bottom.addView(tools,new LinearLayout.LayoutParams(-1,dp(52)));
      restRow=new LinearLayout(a);restRow.setGravity(Gravity.CENTER_VERTICAL);
      if(kind!=COMPLETED){newBtn=newButton(color==p.label||kind==ALL?p.accent:color,this::addAtEnd);restRow.addView(newBtn,new LinearLayout.LayoutParams(-2,dp(48)));}
      tools.addView(restRow,new FrameLayout.LayoutParams(-1,-1));
      keyRow=new LinearLayout(a);keyRow.setGravity(Gravity.CENTER_VERTICAL);keyRow.setPadding(dp(6),0,dp(6),0);
      keyRow.setBackground(new NotesUi.OvalDrawable(p.dark?0xF22C2C2E:0xFAFFFFFF,p.dark?0x26FFFFFF:0x14000000){@Override public void draw(Canvas c){Rect b=getBounds();float r=b.height()/2f;c.drawRoundRect(b.left,b.top,b.right,b.bottom,r,r,fill);}@Override public void getOutline(Outline o){o.setRoundRect(getBounds(),getBounds().height()/2f);}});
      keyRow.setElevation(dp(3));
      addKey("calendar","Date",this::quickDate);addKey("flag","Flag",()->{if(editing!=null)editing.toggleFlag();});addKey("info","Details",()->{if(editing!=null)editing.openDetails();});
      keyRow.addView(new View(a),new LinearLayout.LayoutParams(0,1,1));
      addKey("keyboard.down","Hide Keyboard",()->{commitEditing();hideKeyboard();});
      tools.addView(keyRow,new FrameLayout.LayoutParams(-1,-1));keyRow.setAlpha(0);keyRow.setVisibility(INVISIBLE);
    }
    void addKey(String glyph,String desc,Runnable run){ImageView v=NotesUi.barIcon(a,p.label,glyph,desc,run);v.setPadding(dp(11),dp(11),dp(11),dp(11));keyRow.addView(v,new LinearLayout.LayoutParams(dp(46),dp(46)));}
    @Override void ime(float v){super.ime(v);setKeyRow(v>a.insetBottom+dp(40)&&editing!=null);}
    void setKeyRow(boolean on){if(on==keyShown)return;keyShown=on;View in=on?keyRow:restRow,out=on?restRow:keyRow;in.setVisibility(VISIBLE);
      if(!motion()){in.setAlpha(1);out.setAlpha(0);out.setVisibility(INVISIBLE);return;}
      in.setScaleX(0.94f);in.setScaleY(0.94f);in.animate().alpha(1).scaleX(1).scaleY(1).setDuration(180).start();out.animate().alpha(0).setDuration(120).withEndAction(()->{if(keyShown!=on)return;out.setVisibility(INVISIBLE);}).start();}
    void quickDate(){
      if(editing==null)return;RemRow row=editing;RemindersStore.Rem r=row.r;ArrayList<Item> it=new ArrayList<>();long today=RemindersStore.startOfDay(System.currentTimeMillis());
      Calendar c=Calendar.getInstance();c.setTimeInMillis(today);int dow=c.get(Calendar.DAY_OF_WEEK);
      Calendar sat=(Calendar)c.clone();sat.add(Calendar.DAY_OF_YEAR,(Calendar.SATURDAY-dow+7)%7);if(dow==Calendar.SATURDAY||dow==Calendar.SUNDAY)sat.setTimeInMillis(today);
      Calendar mon=(Calendar)c.clone();mon.add(Calendar.DAY_OF_YEAR,((Calendar.MONDAY-dow+7)%7)==0?7:(Calendar.MONDAY-dow+7)%7);
      it.add(new Item("Today","calendar.today",()->row.setDate(today)));
      it.add(new Item("Tomorrow","sun",()->row.setDate(tomorrowStart())));
      it.add(new Item("This Weekend","calendar",()->row.setDate(sat.getTimeInMillis())));
      it.add(new Item("Next Week","calendar",()->row.setDate(mon.getTimeInMillis())));
      if(r.due!=0){it.add(Item.divider());it.add(new Item("No Date","xmark",()->row.setDate(0)));}
      it.add(Item.divider());it.add(new Item("Date & Time…","clock",row::openDetails));
      Menu m=new Menu(RemindersActivity.this,it);m.show(overlay,rectIn(keyRow,overlay),true);
    }
  }
  static long tomorrowStart(){Calendar c=Calendar.getInstance();c.setTimeInMillis(RemindersStore.startOfDay(System.currentTimeMillis()));c.add(Calendar.DAY_OF_YEAR,1);return c.getTimeInMillis();}

  // =============================================================================================================
  /** One reminder: circle, title (edited in place), notes and date, flag; swipe actions; hold to drag. */
  final class RemRow extends NotesUi.SwipeRow {
    final ListPage page;RemindersStore.Rem r;final Check check;final TextView title,sub;final LinearLayout words;final ImageView flagV;final FrameLayout info;EditText edit;
    boolean draft;RemindersStore.Rem after;float raw;final RemindersActivity a=RemindersActivity.this;FrameLayout target;
    RemRow(ListPage page,RemindersStore.Rem rem){this(page,rem,false);}
    RemRow(ListPage page,RemindersStore.Rem rem,boolean isDraft){
      super(RemindersActivity.this,p);this.page=page;this.r=rem;this.draft=isDraft;face.setBackgroundColor(p.bg);destructive(p.red);sepInset=dp(54);
      LinearLayout h=new LinearLayout(a);h.setPadding(dp(6),dp(2),dp(10),dp(2));h.setMinimumHeight(dp(48));
      target=new FrameLayout(a);target.setClipChildren(false);check=new Check(RemindersActivity.this,page.rowColor(rem));check.set(rem.done,false);target.addView(check,new FrameLayout.LayoutParams(dp(25),dp(25),Gravity.CENTER));
      target.setOnClickListener(v->toggle());
      h.addView(target,new LinearLayout.LayoutParams(dp(46),dp(44)));
      words=new LinearLayout(a);words.setOrientation(LinearLayout.VERTICAL);words.setPadding(dp(2),dp(11),0,dp(11));
      title=Glint.text(a,"",17,430,p.label);title.setLineSpacing(0,1.08f);words.addView(title,new LinearLayout.LayoutParams(-1,-2));
      sub=Glint.text(a,"",15,430,p.label2);sub.setPadding(0,dp(2),0,0);sub.setLineSpacing(0,1.08f);words.addView(sub);
      h.addView(words,new LinearLayout.LayoutParams(0,-2,1));
      flagV=new ImageView(a);flagV.setImageDrawable(NotesUi.icon("flag.fill",p.orange));LinearLayout.LayoutParams fl=new LinearLayout.LayoutParams(dp(18),dp(18));fl.topMargin=dp(13);fl.leftMargin=dp(6);h.addView(flagV,fl);
      info=new FrameLayout(a);ImageView ig=new ImageView(a);ig.setImageDrawable(NotesUi.icon("info",p.accent));info.addView(ig,new FrameLayout.LayoutParams(dp(24),dp(24),Gravity.CENTER));info.setContentDescription("Details");
      info.setOnClickListener(v->openDetails());NotesUi.pressFade(info);info.setVisibility(GONE);LinearLayout.LayoutParams il=new LinearLayout.LayoutParams(dp(40),dp(44));h.addView(info,il);
      setContent(h);bind();
      setOnClickListener(v->beginEdit());
      setOnTouchListener((v,e)->{raw=e.getRawY();return false;});
      setOnLongClickListener(v->{if(edit!=null)return false;if(reorder!=null&&!r.done){startDrag(raw);}else{Haptics.pick(v);contextMenu();}return true;});
      if(!draft)actions();
    }
    void actions(){
      trail(new Action("trash.fill","Delete",p.red,()->{page.busy++;NotesUi.collapse(this,()->{store.delete(r);page.release();});}));
      trail(new Action("flag.fill",r.flagged?"Unflag":"Flag",p.orange,this::toggleFlag));
      trail(new Action("info","Details",p.gray,this::openDetails));
    }
    void bind(){
      SpannableStringBuilder t=new SpannableStringBuilder();int col=page.rowColor(r);
      if(r.priority>0){String bang=r.priority==3?"!!!":r.priority==2?"!!":"!";t.append(bang+" ");t.setSpan(new ForegroundColorSpan(col),0,bang.length(),0);}
      t.append(r.title);title.setText(t);title.setTextColor(r.done?p.label2:p.label);
      SpannableStringBuilder s=new SpannableStringBuilder();
      if(!r.notes.trim().isEmpty()){String n=r.notes.trim();int nl=n.indexOf('\n');s.append(nl>0?n.substring(0,nl)+"…":n);}
      if(r.due!=0){if(s.length()>0)s.append('\n');int st=s.length();s.append(RemindersAlarms.describe(a,r));if(RemindersStore.overdue(r))s.setSpan(new ForegroundColorSpan(p.red),st,s.length(),0);
        if(r.repeat!=RemindersStore.NEVER){s.append("  ");int is=s.length();s.append("￼");Drawable ic=NotesUi.icon("repeat",p.label2);int z=Math.round(sub.getTextSize()*0.95f);ic.setBounds(0,0,z,z);s.setSpan(new ImageSpan(ic,ImageSpan.ALIGN_CENTER),is,is+1,0);
          s.append(" ").append(RemindersStore.REPEAT_NAMES[r.repeat]);}}
      if(page.kind!=LIST){RemindersStore.RList l=store.list(r.list);if(l!=null){if(s.length()>0)s.append('\n');int st=s.length();s.append(l.name);s.setSpan(new ForegroundColorSpan(l.color),st,s.length(),0);}}
      sub.setText(s);sub.setVisibility(s.length()==0?GONE:VISIBLE);
      flagV.setVisibility(r.flagged?VISIBLE:GONE);target.setContentDescription(r.done?"Completed. Double-tap to mark as not completed":"Mark as completed");
      StringBuilder cd=new StringBuilder(r.title);if(r.due!=0)cd.append(", ").append(RemindersAlarms.describe(a,r));if(r.flagged)cd.append(", flagged");if(r.done)cd.append(", completed");setContentDescription(cd);
    }
    void contextMenu(){
      if(draft)return;ArrayList<Item> it=new ArrayList<>();
      it.add(new Item(r.done?"Mark as Not Completed":"Mark as Completed","checkmark.circle",this::toggle));
      it.add(new Item(r.flagged?"Unflag":"Flag","flag",this::toggleFlag));
      it.add(new Item("Show Details","info",this::openDetails));
      it.add(Item.divider());
      it.add(new Item("Delete","trash",()->{page.busy++;NotesUi.collapse(this,()->{store.delete(r);page.release();});}).red());
      menu(this,it);
    }
    void toggle(){
      if(draft)return;boolean on=!r.done;Haptics.confirm(this);check.set(on,true);page.busy++;
      RemindersStore.Rem copy=store.setDone(r,on);
      if(copy!=null){postDelayed(()->{check.set(false,true);bind();page.release();},850);return;}
      boolean leaves=page.kind==COMPLETED?!on:on&&!page.showDone;
      if(leaves)postDelayed(()->{if(r.done==on&&isAttachedToWindow())NotesUi.collapse(this,page::release);else page.release();},on?1300:900);
      else postDelayed(()->{bind();page.release();},250);
      bind();
    }
    void toggleFlag(){
      if(draft&&edit!=null){r.flagged=!r.flagged;Haptics.tick(this);bind();return;}
      r.flagged=!r.flagged;Haptics.tick(this);page.busy++;store.save(r);bind();postDelayed(page::release,200);
    }
    void setDate(long day){r.due=day;r.hasTime=false;r.snooze=0;if(day!=0)askNotifications();if(!draft)store.save(r);bind();}

    // ---- inline editing ----
    void beginEdit(){
      if(edit!=null||r.done&&!draft)return;RemRow prev=page.editing;
      page.editing=this;close();swipeOff=true;
      edit=new EditText(a);edit.setTypeface(NotesEditor.inter(a,430,17));edit.setTextSize(17);edit.setTextColor(p.label);edit.setBackground(null);edit.setPadding(0,0,0,0);edit.setIncludeFontPadding(false);edit.setLineSpacing(0,1.08f);
      edit.setTextCursorDrawable(NotesUi.cursor(a,page.rowColor(r)));edit.setHighlightColor(NotesUi.alpha(p.accent,0.3f));
      edit.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES|InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);edit.setHorizontallyScrolling(false);edit.setMaxLines(20);
      edit.setImeOptions(EditorInfo.IME_ACTION_NEXT|EditorInfo.IME_FLAG_NO_FULLSCREEN);edit.setText(r.title);edit.setSelection(edit.getText().length());
      edit.setOnEditorActionListener((v,id,e)->{if(e!=null&&e.getAction()!=KeyEvent.ACTION_DOWN)return true;returnPressed();return true;});
      edit.setOnFocusChangeListener((v,has)->{if(!has)post(()->{if(edit!=null&&!edit.hasFocus())endEdit();});});
      title.setVisibility(GONE);words.addView(edit,0,new LinearLayout.LayoutParams(-1,-2));info.setVisibility(VISIBLE);
      edit.requestFocus();showKeyboard(edit);page.setKeyRow(keyboardUp());
      if(prev!=null&&prev!=this)prev.endEdit();   // after focus moved here, so the keyboard stays up
      post(()->page.revealCaret(edit,true));
    }
    void returnPressed(){
      String t=edit.getText().toString().trim();
      if(t.isEmpty()){endEdit();hideKeyboard();return;}
      commitTitle();ListPage pg=page;RemRow me=this;
      // Keep the keyboard: hand focus straight to the new row.
      pg.addAfter(me);
    }
    void commitTitle(){
      if(edit==null)return;String t=edit.getText().toString().replace('\n',' ').trim();
      if(draft){if(t.isEmpty())return;r.title=t;RemindersStore.Rem made=after!=null&&store.rem(after.id)!=null&&after.list==r.list?store.createAfter(after,t):store.create(r.list,t);
        made.due=r.due;made.hasTime=r.hasTime;made.flagged=r.flagged;made.priority=r.priority;made.notes=r.notes;made.repeat=r.repeat;
        if(made.due!=0||made.flagged||!made.notes.isEmpty())store.save(made);
        r=made;draft=false;actions();}
      else if(!t.equals(r.title)&&!t.isEmpty()){r.title=t;store.save(r);}
    }
    void endEdit(){
      if(edit==null)return;EditText e=edit;String t=e.getText().toString().trim();
      if(draft&&t.isEmpty()){edit=null;if(page.editing==this)page.editing=null;NotesUi.collapse(this,()->{ViewGroup g=(ViewGroup)getParent();if(g!=null)g.removeView(this);page.release2();});return;}
      if(!draft&&t.isEmpty()){edit=null;if(page.editing==this)page.editing=null;page.busy++;NotesUi.collapse(this,()->{store.delete(r);page.release();});return;}
      commitTitle();edit=null;swipeOff=false;words.removeView(e);title.setVisibility(VISIBLE);info.setVisibility(GONE);
      bind();if(page.editing==this)page.editing=null;page.release2();
    }
    void openDetails(){
      if(edit!=null){String t=edit.getText().toString().trim();if(draft&&t.isEmpty())return;commitTitle();}
      RemindersStore.Rem target=r;if(store.rem(target.id)==null)return;
      endEditQuiet();hideKeyboard();detailsSheet(target);
    }
    void endEditQuiet(){if(edit!=null)endEdit();}
  }

  // =============================================================================================================
  /** Details: title, notes, date and time, repeat, flag, priority, list, delete. */
  void detailsSheet(RemindersStore.Rem real){
    RemindersStore.Rem r=real.copy();Sheet s=new Sheet(this,"Details",true);LinearLayout b=s.body;
    LinearLayout c1=NotesUi.card(this,p);b.addView(c1);
    EditText title=field(r.title,"Title",17,false);c1.addView(title);c1.addView(NotesUi.hairline(this,p));
    EditText notes=field(r.notes,"Notes",15,true);notes.setTextColor(p.label2);c1.addView(notes);
    title.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence q,int x,int y,int z){}public void onTextChanged(CharSequence q,int x,int y,int z){}public void afterTextChanged(Editable e){s.enableDone(e.toString().trim().length()>0);}});
    // Date & time
    LinearLayout c2=NotesUi.card(this,p);((LinearLayout.LayoutParams)c2.getLayoutParams()).topMargin=dp(20);b.addView(c2);
    NotesUi.Switch dateSw=new NotesUi.Switch(this,p,r.due!=0),timeSw=new NotesUi.Switch(this,p,r.due!=0&&r.hasTime);
    LinearLayout dateRow=formRow("calendar.fill",p.red,"Date",dateSw),timeRow=formRow("clock",p.blue,"Time",timeSw);
    TextView dateSub=rowSubtitle(dateRow),timeSub=rowSubtitle(timeRow);
    MonthGrid grid=new MonthGrid(this);TimeWheel wheel=new TimeWheel(this);
    addToCard(c2,dateRow);c2.addView(grid);addToCard(c2,timeRow);c2.addView(wheel);
    LinearLayout c3=NotesUi.card(this,p);((LinearLayout.LayoutParams)c3.getLayoutParams()).topMargin=dp(20);b.addView(c3);
    TextView repeatV=Glint.text(this,"",17,430,p.label2);LinearLayout repeatRow=formRow("repeat",p.gray,"Repeat",repeatV);repeatRow.addView(chevronView());c3.addView(repeatRow);repeatRow.setBackground(NotesUi.ripple(p,null));
    boolean[] gridOpen={false},wheelOpen={false};
    Runnable sync=()->{
      dateSub.setText(r.due==0?"":RemindersAlarms.describe(this,dateOnly(r)));dateSub.setVisibility(r.due==0?View.GONE:View.VISIBLE);
      timeSub.setText(r.due!=0&&r.hasTime?android.text.format.DateFormat.getTimeFormat(this).format(new Date(r.due)):"");timeSub.setVisibility(r.due!=0&&r.hasTime?View.VISIBLE:View.GONE);
      repeatV.setText(RemindersStore.REPEAT_NAMES[r.repeat]);c3.setVisibility(r.due!=0?View.VISIBLE:View.GONE);
      grid.setVisibility(gridOpen[0]&&r.due!=0?View.VISIBLE:View.GONE);wheel.setVisibility(wheelOpen[0]&&r.hasTime&&r.due!=0?View.VISIBLE:View.GONE);
      if(r.due!=0)grid.select(r.due);
    };
    grid.pick=day->{long t=r.hasTime?day+(r.due-RemindersStore.startOfDay(r.due)):day;r.due=t;r.snooze=0;sync.run();};
    wheel.changed=(hh,mm)->{Calendar c=Calendar.getInstance();c.setTimeInMillis(RemindersStore.startOfDay(r.due==0?System.currentTimeMillis():r.due));c.set(Calendar.HOUR_OF_DAY,hh);c.set(Calendar.MINUTE,mm);r.due=c.getTimeInMillis();r.hasTime=true;r.snooze=0;sync.run();};
    dateSw.changed=on->{if(on){r.due=RemindersStore.startOfDay(System.currentTimeMillis());r.hasTime=false;gridOpen[0]=true;wheelOpen[0]=false;askNotifications();}else{r.due=0;r.hasTime=false;r.repeat=0;timeSw.set(false,true);}r.snooze=0;sync.run();};
    timeSw.changed=on->{if(on){Calendar c=Calendar.getInstance();c.add(Calendar.HOUR_OF_DAY,1);c.set(Calendar.MINUTE,0);c.set(Calendar.SECOND,0);c.set(Calendar.MILLISECOND,0);
        long day=r.due==0?RemindersStore.startOfDay(System.currentTimeMillis()):RemindersStore.startOfDay(r.due);Calendar d=Calendar.getInstance();d.setTimeInMillis(day);d.set(Calendar.HOUR_OF_DAY,c.get(Calendar.HOUR_OF_DAY));
        if(r.due==0)dateSw.set(true,true);r.due=d.getTimeInMillis();r.hasTime=true;wheelOpen[0]=true;gridOpen[0]=false;wheel.set(r.due);askNotifications();}
      else{if(r.due!=0)r.due=RemindersStore.startOfDay(r.due);r.hasTime=false;wheelOpen[0]=false;}r.snooze=0;sync.run();};
    dateRow.setOnClickListener(v->{if(r.due==0)return;gridOpen[0]=!gridOpen[0];wheelOpen[0]=false;sync.run();});dateRow.setBackground(NotesUi.ripple(p,null));
    timeRow.setOnClickListener(v->{if(!r.hasTime)return;wheelOpen[0]=!wheelOpen[0];gridOpen[0]=false;wheel.set(r.due);sync.run();});timeRow.setBackground(NotesUi.ripple(p,null));
    repeatRow.setOnClickListener(v->{ArrayList<Item> it=new ArrayList<>();for(int i=0;i<RemindersStore.REPEAT_NAMES.length;i++){int k=i;it.add(new Item(RemindersStore.REPEAT_NAMES[i],null,()->{r.repeat=k;sync.run();}).check(r.repeat==i));if(i==0)it.add(Item.divider());}menu(repeatV,it);});
    // Flag, priority, list
    LinearLayout c4=NotesUi.card(this,p);((LinearLayout.LayoutParams)c4.getLayoutParams()).topMargin=dp(20);b.addView(c4);
    NotesUi.Switch flagSw=new NotesUi.Switch(this,p,r.flagged);flagSw.changed=on->r.flagged=on;c4.addView(formRow("flag.fill",p.orange,"Flag",flagSw));
    LinearLayout c5=NotesUi.card(this,p);((LinearLayout.LayoutParams)c5.getLayoutParams()).topMargin=dp(20);b.addView(c5);
    TextView prioV=Glint.text(this,RemindersStore.PRIORITY_NAMES[r.priority],17,430,p.label2);LinearLayout prioRow=formRow("exclamation",p.red,"Priority",prioV);prioRow.addView(chevronView());prioRow.setBackground(NotesUi.ripple(p,null));addToCard(c5,prioRow);
    prioRow.setOnClickListener(v->{ArrayList<Item> it=new ArrayList<>();for(int i=0;i<4;i++){int k=i;it.add(new Item(RemindersStore.PRIORITY_NAMES[i],null,()->{r.priority=k;prioV.setText(RemindersStore.PRIORITY_NAMES[k]);}).check(r.priority==i));if(i==0)it.add(Item.divider());}menu(prioV,it);});
    RemindersStore.RList cur=store.list(r.list);TextView listV=Glint.text(this,cur==null?"":cur.name,17,430,p.label2);
    LinearLayout listRow=formRow("list.bullet",cur==null?p.accent:cur.color,"List",listV);listRow.addView(chevronView());listRow.setBackground(NotesUi.ripple(p,null));addToCard(c5,listRow);
    listRow.setOnClickListener(v->{ArrayList<Item> it=new ArrayList<>();for(RemindersStore.RList l:store.lists)it.add(new Item(l.name,"circle.fill",()->{r.list=l.id;listV.setText(l.name);}).check(r.list==l.id).tint(l.color));menu(listV,it);});
    // Delete
    LinearLayout c6=NotesUi.card(this,p);((LinearLayout.LayoutParams)c6.getLayoutParams()).topMargin=dp(20);b.addView(c6);
    TextView del=Glint.text(this,"Delete Reminder",17,500,p.red);del.setGravity(Gravity.CENTER);del.setMinHeight(dp(50));del.setBackground(NotesUi.ripple(p,null));c6.addView(del,new LinearLayout.LayoutParams(-1,-2));
    del.setOnClickListener(v->{RemindersStore.Rem x=store.rem(real.id);if(x!=null)store.delete(x);s.close();});
    sync.run();if(r.hasTime)wheel.set(r.due);
    s.onDone=()->{RemindersStore.Rem x=store.rem(real.id);if(x==null)return;String t=title.getText().toString().trim();if(!t.isEmpty())x.title=t;x.notes=notes.getText().toString().trim();
      boolean dateChanged=x.due!=r.due||x.hasTime!=r.hasTime;x.due=r.due;x.hasTime=r.hasTime;x.repeat=r.due==0?0:r.repeat;x.flagged=r.flagged;x.priority=r.priority;x.list=r.list;if(dateChanged){x.snooze=0;x.notified=0;}
      store.save(x);};
    s.open();
  }
  static RemindersStore.Rem dateOnly(RemindersStore.Rem r){RemindersStore.Rem c=r.copy();c.hasTime=false;return c;}
  EditText field(String text,String hint,float size,boolean multi){
    EditText e=new EditText(this);e.setTypeface(NotesEditor.inter(this,430,size));e.setTextSize(size);e.setTextColor(p.label);e.setHint(hint);e.setHintTextColor(p.label3);e.setText(text);e.setBackground(null);
    e.setPadding(dp(16),dp(14),dp(16),dp(14));e.setTextCursorDrawable(NotesUi.cursor(this,p.accent));e.setHighlightColor(NotesUi.alpha(p.accent,0.3f));
    e.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES|(multi?InputType.TYPE_TEXT_FLAG_MULTI_LINE:0));if(multi){e.setMinLines(3);e.setGravity(Gravity.TOP);}else{e.setImeOptions(EditorInfo.IME_ACTION_DONE);}
    e.setLayoutParams(new LinearLayout.LayoutParams(-1,-2));return e;
  }

  // =============================================================================================================
  interface DayPick{void pick(long day);}
  interface TimeChanged{void changed(int hour,int minute);}
  /** A month calendar: tap a day; arrows change the month. */
  final class MonthGrid extends View {
    DayPick pick;final Calendar month=Calendar.getInstance();long selected;final Paint txt=new Paint(Paint.ANTI_ALIAS_FLAG),fill=new Paint(Paint.ANTI_ALIAS_FLAG);final Paint head,small;
    final float cell,top;Spring slide;float slideX;
    MonthGrid(RemindersActivity a){
      super(a);month.setTimeInMillis(RemindersStore.startOfDay(System.currentTimeMillis()));month.set(Calendar.DAY_OF_MONTH,1);
      head=MailViews.textPaint(a,17,640,p.label);small=MailViews.textPaint(a,13,600,p.label3);small.setTextAlign(Paint.Align.CENTER);txt.set(MailViews.textPaint(a,20,430,p.label));txt.setTextAlign(Paint.Align.CENTER);
      cell=dp(44);top=dp(78);setPadding(dp(12),0,dp(12),dp(10));setContentDescription("Calendar");setClickable(true);
      slide=new Spring(this,0,v->{slideX=v;invalidate();},0.3f).tune(new float[]{0.34f,1f});
    }
    void select(long day){selected=RemindersStore.startOfDay(day);Calendar c=Calendar.getInstance();c.setTimeInMillis(selected);if(c.get(Calendar.MONTH)!=month.get(Calendar.MONTH)||c.get(Calendar.YEAR)!=month.get(Calendar.YEAR)){month.setTimeInMillis(selected);month.set(Calendar.DAY_OF_MONTH,1);}invalidate();}
    int rows(){Calendar c=(Calendar)month.clone();int lead=(c.get(Calendar.DAY_OF_WEEK)-c.getFirstDayOfWeek()+7)%7;int days=c.getActualMaximum(Calendar.DAY_OF_MONTH);return (lead+days+6)/7;}
    @Override protected void onMeasure(int w,int h){setMeasuredDimension(MeasureSpec.getSize(w),(int)(top+6*cell+getPaddingBottom()));}
    @Override protected void onDraw(Canvas c){
      float W=getWidth()-getPaddingLeft()-getPaddingRight(),cw=W/7f,x0=getPaddingLeft();
      head.setColor(p.label);c.drawText(new java.text.SimpleDateFormat("LLLL yyyy",Locale.getDefault()).format(month.getTime()),x0+dp(6),dp(32),head);
      Drawable l=NotesUi.icon("chevron.left",p.accent),r=NotesUi.icon("chevron.right",p.accent);int s=dp(20);l.setBounds((int)(getWidth()-dp(84)),dp(16),(int)(getWidth()-dp(84))+s,dp(16)+s);r.setBounds(getWidth()-dp(38),dp(16),getWidth()-dp(38)+s,dp(16)+s);l.draw(c);r.draw(c);
      Calendar c0=(Calendar)month.clone();int fd=c0.getFirstDayOfWeek();String[] letters=new java.text.DateFormatSymbols(Locale.getDefault()).getShortWeekdays();
      for(int i=0;i<7;i++){int dow=(fd-1+i)%7+1;c.drawText(letters[dow].toUpperCase(Locale.getDefault()).substring(0,Math.min(3,letters[dow].length())),x0+cw*i+cw/2,dp(62),small);}
      int lead=(c0.get(Calendar.DAY_OF_WEEK)-fd+7)%7;int days=c0.getActualMaximum(Calendar.DAY_OF_MONTH);long today=RemindersStore.startOfDay(System.currentTimeMillis());
      c.save();c.translate(slideX,0);
      for(int d=1;d<=days;d++){int idx=lead+d-1;int row=idx/7,colm=idx%7;float cx=x0+cw*colm+cw/2,cy=top+cell*row+cell/2;Calendar cd=(Calendar)c0.clone();cd.set(Calendar.DAY_OF_MONTH,d);long t=cd.getTimeInMillis();
        boolean sel=t==selected,isToday=t==today;
        if(sel){fill.setColor(isToday?p.red:p.accent);c.drawCircle(cx,cy,dp(19),fill);txt.setColor(0xFFFFFFFF);txt.setFakeBoldText(true);}
        else{txt.setColor(isToday?p.red:p.label);txt.setFakeBoldText(isToday);}
        c.drawText(String.valueOf(d),cx,cy-(txt.ascent()+txt.descent())/2f,txt);}
      c.restore();
    }
    @Override public boolean onTouchEvent(MotionEvent e){
      if(e.getAction()==MotionEvent.ACTION_DOWN)return true;
      if(e.getAction()!=MotionEvent.ACTION_UP)return true;
      float x=e.getX(),y=e.getY();
      if(y<dp(50)){if(x>getWidth()-dp(100)&&x<getWidth()-dp(54)){shift(-1);return true;}if(x>=getWidth()-dp(54)){shift(1);return true;}return true;}
      float W=getWidth()-getPaddingLeft()-getPaddingRight(),cw=W/7f;int colm=(int)((x-getPaddingLeft())/cw),row=(int)((y-top)/cell);if(colm<0||colm>6||row<0)return true;
      Calendar c0=(Calendar)month.clone();int lead=(c0.get(Calendar.DAY_OF_WEEK)-c0.getFirstDayOfWeek()+7)%7;int d=row*7+colm-lead+1;if(d<1||d>c0.getActualMaximum(Calendar.DAY_OF_MONTH))return true;
      c0.set(Calendar.DAY_OF_MONTH,d);selected=c0.getTimeInMillis();Haptics.tick(this);invalidate();if(pick!=null)pick.pick(selected);return true;
    }
    void shift(int dir){month.add(Calendar.MONTH,dir);Haptics.tick(this);if(StudioMotion.enabled(getContext())){slide.snapQuiet(dir*dp(40));slide.to(0);}invalidate();announceForAccessibility(new java.text.SimpleDateFormat("LLLL yyyy",Locale.getDefault()).format(month.getTime()));}
  }

  /** Hour and minute wheels (12- or 24-hour, following the phone). */
  final class TimeWheel extends LinearLayout {
    TimeChanged changed;final NumberPicker hour,minute,ampm;final boolean h24;boolean quiet;
    TimeWheel(RemindersActivity a){
      super(a);setGravity(Gravity.CENTER);setPadding(0,dp(4),0,dp(10));h24=android.text.format.DateFormat.is24HourFormat(a);
      hour=wheel(h24?0:1,h24?23:12);minute=wheel(0,59);String[] mins=new String[60];for(int i=0;i<60;i++)mins[i]=String.format(Locale.getDefault(),"%02d",i);minute.setDisplayedValues(mins);
      ampm=wheel(0,1);ampm.setDisplayedValues(new java.text.DateFormatSymbols(Locale.getDefault()).getAmPmStrings());ampm.setWrapSelectorWheel(false);
      addView(hour,new LayoutParams(dp(72),dp(160)));addView(minute,new LayoutParams(dp(72),dp(160)));if(!h24)addView(ampm,new LayoutParams(dp(72),dp(160)));
      NumberPicker.OnValueChangeListener l=(pk,o,n)->{if(quiet)return;Haptics.tick(pk);int hh=hour.getValue();if(!h24){hh=hh%12+(ampm.getValue()==1?12:0);}if(changed!=null)changed.changed(hh,minute.getValue());};
      hour.setOnValueChangedListener(l);minute.setOnValueChangedListener(l);ampm.setOnValueChangedListener(l);
    }
    NumberPicker wheel(int min,int max){NumberPicker n=new NumberPicker(getContext());n.setMinValue(min);n.setMaxValue(max);n.setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
      try{n.setTextColor(p.label);n.setTextSize(NotesUi.sp(getContext(),21));n.setSelectionDividerHeight(0);}catch(Throwable ignored){}n.setBackground(NotesUi.round(0,0));return n;}
    void set(long t){if(t==0)return;Calendar c=Calendar.getInstance();c.setTimeInMillis(t);quiet=true;int hh=c.get(Calendar.HOUR_OF_DAY);if(h24)hour.setValue(hh);else{hour.setValue(hh%12==0?12:hh%12);ampm.setValue(hh>=12?1:0);}minute.setValue(c.get(Calendar.MINUTE));quiet=false;}
    @Override protected void dispatchDraw(Canvas c){Paint pt=new Paint(Paint.ANTI_ALIAS_FLAG);pt.setColor(p.dark?0x24FFFFFF:0x0F000000);float cy=getHeight()/2f+(getPaddingTop()-getPaddingBottom())/2f;float hh=dp(38);c.drawRoundRect(dp(16),cy-hh/2,getWidth()-dp(16),cy+hh/2,dp(9),dp(9),pt);super.dispatchDraw(c);}
  }

  // =============================================================================================================
  /** New List / List Info: name, colour and icon. */
  void listSheet(RemindersStore.RList existing){
    Sheet s=new Sheet(this,existing==null?"New List":"List Info",true);LinearLayout b=s.body;
    int[] color={existing==null?RemindersStore.COLORS[5]:existing.color};String[] icon={existing==null?"list.bullet":existing.icon};
    LinearLayout c1=NotesUi.card(this,p);c1.setGravity(Gravity.CENTER_HORIZONTAL);c1.setPadding(0,dp(22),0,dp(18));b.addView(c1);
    FrameLayout big=new FrameLayout(this);View[] disc={disc(icon[0],color[0],92,null)};big.addView(disc[0],new FrameLayout.LayoutParams(dp(92),dp(92)));c1.addView(big,new LinearLayout.LayoutParams(dp(92),dp(92)));
    EditText name=new EditText(this);name.setTypeface(NotesEditor.inter(this,700,22));name.setTextSize(22);name.setTextColor(color[0]);name.setHint("List Name");name.setHintTextColor(p.label3);name.setGravity(Gravity.CENTER);name.setSingleLine();
    name.setBackground(NotesUi.round(p.dark?0xFF2C2C2E:0xFFEDEDF0,dp(12)));name.setPadding(dp(12),dp(12),dp(12),dp(12));name.setTextCursorDrawable(NotesUi.cursor(this,color[0]));name.setText(existing==null?"":existing.name);name.setImeOptions(EditorInfo.IME_ACTION_DONE);
    name.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_WORDS);
    LinearLayout.LayoutParams nl=new LinearLayout.LayoutParams(-1,-2);nl.leftMargin=nl.rightMargin=dp(16);nl.topMargin=dp(18);c1.addView(name,nl);
    Runnable redraw=()->{big.removeAllViews();disc[0]=disc(icon[0],color[0],92,null);big.addView(disc[0],new FrameLayout.LayoutParams(dp(92),dp(92)));name.setTextColor(color[0]);name.setTextCursorDrawable(NotesUi.cursor(this,color[0]));};
    // Colours
    LinearLayout c2=NotesUi.card(this,p);((LinearLayout.LayoutParams)c2.getLayoutParams()).topMargin=dp(20);c2.setPadding(dp(10),dp(12),dp(10),dp(12));b.addView(c2);
    ArrayList<View> swatches=new ArrayList<>();LinearLayout row=null;
    for(int i=0;i<RemindersStore.COLORS.length;i++){if(i%6==0){row=new LinearLayout(this);c2.addView(row,new LinearLayout.LayoutParams(-1,dp(54)));}int col=RemindersStore.COLORS[i];
      View sw=new View(this){final Paint pt=new Paint(Paint.ANTI_ALIAS_FLAG);@Override protected void onDraw(Canvas c){float cx=getWidth()/2f,cy=getHeight()/2f,r=dp(17);pt.setStyle(Paint.Style.FILL);pt.setColor(col);c.drawCircle(cx,cy,r,pt);
        if(color[0]==col){pt.setStyle(Paint.Style.STROKE);pt.setStrokeWidth(dp(2.5f));pt.setColor(p.dark?0x80FFFFFF:0x40000000);c.drawCircle(cx,cy,r+dp(4.5f),pt);}}};
      sw.setOnClickListener(v->{color[0]=col;Haptics.tick(v);for(View x:swatches)x.invalidate();redraw.run();});sw.setContentDescription("Colour "+(i+1));swatches.add(sw);NotesUi.pressScale(sw,0.88f);
      row.addView(sw,new LinearLayout.LayoutParams(0,-1,1));}
    // Icons
    LinearLayout c3=NotesUi.card(this,p);((LinearLayout.LayoutParams)c3.getLayoutParams()).topMargin=dp(20);c3.setPadding(dp(10),dp(12),dp(10),dp(12));b.addView(c3);
    ArrayList<View> icons=new ArrayList<>();row=null;
    for(int i=0;i<RemindersStore.ICONS.length;i++){if(i%6==0){row=new LinearLayout(this);c3.addView(row,new LinearLayout.LayoutParams(-1,dp(56)));}String g=RemindersStore.ICONS[i];
      View iv=new View(this){final Paint pt=new Paint(Paint.ANTI_ALIAS_FLAG);Drawable ic;@Override protected void onDraw(Canvas c){float cx=getWidth()/2f,cy=getHeight()/2f,r=dp(20);pt.setStyle(Paint.Style.FILL);pt.setColor(p.dark?0xFF3A3A3C:0xFFE5E5EA);c.drawCircle(cx,cy,r,pt);
        if(icon[0].equals(g)){pt.setStyle(Paint.Style.STROKE);pt.setStrokeWidth(dp(2.5f));pt.setColor(p.dark?0x80FFFFFF:0x40000000);c.drawCircle(cx,cy,r+dp(4),pt);}
        if(ic==null){ic=NotesUi.icon(g,p.dark?0xFFE5E5EA:0xFF48484A);if(ic instanceof NotesUi.Icon)((NotesUi.Icon)ic).cut(p.dark?0xFF3A3A3C:0xFFE5E5EA);else if(ic instanceof MailViews.Icon)((MailViews.Icon)ic).cut(p.dark?0xFF3A3A3C:0xFFE5E5EA);}
        int s2=dp(22);ic.setBounds((int)(cx-s2/2f),(int)(cy-s2/2f),(int)(cx+s2/2f),(int)(cy+s2/2f));ic.draw(c);}};
      iv.setOnClickListener(v->{icon[0]=g;Haptics.tick(v);for(View x:icons)x.invalidate();redraw.run();});iv.setContentDescription(g.replace(".fill","").replace('.',' ')+" icon");icons.add(iv);NotesUi.pressScale(iv,0.88f);
      row.addView(iv,new LinearLayout.LayoutParams(0,-1,1));}
    if(row!=null)while(row.getChildCount()<6)row.addView(new View(this),new LinearLayout.LayoutParams(0,-1,1));
    s.enableDone(!name.getText().toString().trim().isEmpty());
    name.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence q,int x,int y,int z){}public void onTextChanged(CharSequence q,int x,int y,int z){}public void afterTextChanged(Editable e){s.enableDone(e.toString().trim().length()>0);}});
    name.setOnEditorActionListener((v,id,e)->{hideKeyboard();return true;});
    s.onDone=()->{String n=name.getText().toString().trim();if(n.isEmpty())return;
      if(existing==null){store.addList(n,color[0],icon[0]);}else{existing.name=n;existing.color=color[0];existing.icon=icon[0];store.updateList(existing);
        for(Page pg:stack)if(pg instanceof ListPage&&((ListPage)pg).listId==existing.id){ListPage lp=(ListPage)pg;lp.color=existing.color;lp.setTitle(n);lp.large.setTextColor(existing.color);lp.dirty();}}};
    s.open();
    if(existing==null)name.postDelayed(()->{name.requestFocus();showKeyboard(name);},380);
  }
}
