package dev.glint.launcher;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Reminders and lists, kept only on this phone (databases/reminders.db). Held in memory; writes go to SQLite on one
 * background thread in order. Every change to a reminder re-arms (or cancels) its alarm through {@link RemindersAlarms}.
 * Use from the main thread.
 */
final class RemindersStore {
  interface Listener{void changed();}
  static final int NEVER=0,DAILY=1,WEEKDAYS=2,WEEKENDS=3,WEEKLY=4,BIWEEKLY=5,MONTHLY=6,QUARTERLY=7,HALFYEARLY=8,YEARLY=9;
  static final String[] REPEAT_NAMES={"Never","Daily","Weekdays","Weekends","Weekly","Biweekly","Monthly","Every 3 Months","Every 6 Months","Yearly"};
  static final int NONE=0,LOW=1,MEDIUM=2,HIGH=3;
  static final String[] PRIORITY_NAMES={"None","Low","Medium","High"};
  static final int[] COLORS={0xFFFF3B30,0xFFFF9500,0xFFFFCC00,0xFF34C759,0xFF5AC8FA,0xFF007AFF,0xFF5856D6,0xFFFF2D55,0xFFAF52DE,0xFFA2845E,0xFF8E8E93,0xFF30B0C7};
  static final String[] ICONS={"list.bullet","bookmark.fill","mappin","gift","cart2","house","briefcase","heart.fill","star5.fill","book","leaf.fill","bolt","sun","moon","music","graduation.fill","paw","car","fork","dumbbell","person2.fill","paperplane2.fill","calendar","flag.fill"};

  static final class RList{long id;String name="";int color=0xFF007AFF;String icon="list.bullet";int sort;}
  static final class Rem{
    long id,list,due,doneAt,created,snooze,notified,parent;String title="",notes="";boolean hasTime,flagged,done;int repeat,priority,sort;
    Rem copy(){Rem r=new Rem();r.id=id;r.list=list;r.due=due;r.doneAt=doneAt;r.created=created;r.snooze=snooze;r.notified=notified;r.parent=parent;r.title=title;r.notes=notes;r.hasTime=hasTime;r.flagged=flagged;r.done=done;r.repeat=repeat;r.priority=priority;r.sort=sort;return r;}
  }

  private static RemindersStore instance;
  static synchronized RemindersStore get(Context c){if(instance==null)instance=new RemindersStore(c.getApplicationContext());return instance;}

  final Context ctx;final Helper db;final ExecutorService io=Executors.newSingleThreadExecutor();
  final ArrayList<RList> lists=new ArrayList<>();final ArrayList<Rem> rems=new ArrayList<>();final ArrayList<Listener> listeners=new ArrayList<>();
  long nextList=1,nextRem=1;

  static final class Helper extends SQLiteOpenHelper {
    Helper(Context c){super(c,"reminders.db",null,1);}
    @Override public void onCreate(SQLiteDatabase d){
      d.execSQL("CREATE TABLE lists(id INTEGER PRIMARY KEY,name TEXT NOT NULL,color INTEGER NOT NULL,icon TEXT NOT NULL,sort INTEGER NOT NULL DEFAULT 0)");
      d.execSQL("CREATE TABLE reminders(id INTEGER PRIMARY KEY,list INTEGER NOT NULL,title TEXT NOT NULL DEFAULT '',notes TEXT NOT NULL DEFAULT '',due INTEGER NOT NULL DEFAULT 0,has_time INTEGER NOT NULL DEFAULT 0,repeat INTEGER NOT NULL DEFAULT 0,"+
        "flagged INTEGER NOT NULL DEFAULT 0,priority INTEGER NOT NULL DEFAULT 0,done INTEGER NOT NULL DEFAULT 0,done_at INTEGER NOT NULL DEFAULT 0,sort INTEGER NOT NULL DEFAULT 0,created INTEGER NOT NULL DEFAULT 0,snooze INTEGER NOT NULL DEFAULT 0,notified INTEGER NOT NULL DEFAULT 0,parent INTEGER NOT NULL DEFAULT 0)");
    }
    @Override public void onUpgrade(SQLiteDatabase d,int o,int n){}
  }

  private RemindersStore(Context c){
    ctx=c;db=new Helper(c);SQLiteDatabase r=db.getWritableDatabase();
    try(Cursor q=r.rawQuery("SELECT id,name,color,icon,sort FROM lists ORDER BY sort,id",null)){while(q.moveToNext()){RList l=new RList();l.id=q.getLong(0);l.name=q.getString(1);l.color=q.getInt(2);l.icon=q.getString(3);l.sort=q.getInt(4);lists.add(l);nextList=Math.max(nextList,l.id+1);}}
    try(Cursor q=r.rawQuery("SELECT id,list,title,notes,due,has_time,repeat,flagged,priority,done,done_at,sort,created,snooze,notified,parent FROM reminders",null)){
      while(q.moveToNext()){Rem m=new Rem();m.id=q.getLong(0);m.list=q.getLong(1);m.title=q.getString(2);m.notes=q.getString(3);m.due=q.getLong(4);m.hasTime=q.getInt(5)!=0;m.repeat=q.getInt(6);m.flagged=q.getInt(7)!=0;m.priority=q.getInt(8);
        m.done=q.getInt(9)!=0;m.doneAt=q.getLong(10);m.sort=q.getInt(11);m.created=q.getLong(12);m.snooze=q.getLong(13);m.notified=q.getLong(14);m.parent=q.getLong(15);rems.add(m);nextRem=Math.max(nextRem,m.id+1);}}
    if(lists.isEmpty()){RList l=new RList();l.id=nextList++;l.name="Reminders";l.color=0xFF007AFF;l.icon="list.bullet";l.sort=0;lists.add(l);writeList(l);}
  }

  void listen(Listener l){if(!listeners.contains(l))listeners.add(l);}
  void unlisten(Listener l){listeners.remove(l);}
  void fire(){for(Listener l:new ArrayList<>(listeners))l.changed();}
  /** Blocks until queued writes reach the disk (for broadcast receivers before they finish). */
  void flush(){try{io.submit(()->{}).get(5,TimeUnit.SECONDS);}catch(Exception ignored){}}

  // ---- queries --------------------------------------------------------------------------------------------------
  RList list(long id){for(RList l:lists)if(l.id==id)return l;return null;}
  RList defaultList(){long id=ctx.getSharedPreferences("reminders",0).getLong("default_list",-1);RList l=list(id);return l!=null?l:lists.isEmpty()?null:lists.get(0);}
  int color(long listId){RList l=list(listId);return l==null?0xFF8E8E93:l.color;}
  Rem rem(long id){for(Rem r:rems)if(r.id==id)return r;return null;}
  static long startOfDay(long t){Calendar c=Calendar.getInstance();c.setTimeInMillis(t);c.set(Calendar.HOUR_OF_DAY,0);c.set(Calendar.MINUTE,0);c.set(Calendar.SECOND,0);c.set(Calendar.MILLISECOND,0);return c.getTimeInMillis();}
  static long endOfToday(){Calendar c=Calendar.getInstance();c.setTimeInMillis(startOfDay(System.currentTimeMillis()));c.add(Calendar.DAY_OF_YEAR,1);return c.getTimeInMillis();}
  static boolean overdue(Rem r){if(r.done||r.due==0)return false;long now=System.currentTimeMillis();return r.hasTime?r.due<now:r.due<startOfDay(now);}
  static final Comparator<Rem> BY_SORT=(a,b)->a.sort!=b.sort?Integer.compare(a.sort,b.sort):Long.compare(a.created,b.created);
  static final Comparator<Rem> BY_DUE=(a,b)->{long x=a.due==0?Long.MAX_VALUE:a.hasTime?a.due:a.due-1,y=b.due==0?Long.MAX_VALUE:b.hasTime?b.due:b.due-1;return x!=y?Long.compare(x,y):BY_SORT.compare(a,b);};
  ArrayList<Rem> inList(long list,boolean withDone){ArrayList<Rem> out=new ArrayList<>(),done=new ArrayList<>();for(Rem r:rems)if(r.list==list){if(!r.done)out.add(r);else if(withDone)done.add(r);}out.sort(BY_SORT);done.sort((a,b)->Long.compare(b.doneAt,a.doneAt));out.addAll(done);return out;}
  int countOpen(long list){int n=0;for(Rem r:rems)if(r.list==list&&!r.done)n++;return n;}
  int countDone(long list){int n=0;for(Rem r:rems)if(r.list==list&&r.done)n++;return n;}
  ArrayList<Rem> today(){long end=endOfToday();ArrayList<Rem> out=new ArrayList<>();for(Rem r:rems)if(!r.done&&r.due!=0&&r.due<end&&list(r.list)!=null)out.add(r);out.sort(BY_DUE);return out;}
  ArrayList<Rem> scheduled(){ArrayList<Rem> out=new ArrayList<>();for(Rem r:rems)if(!r.done&&r.due!=0&&list(r.list)!=null)out.add(r);out.sort(BY_DUE);return out;}
  ArrayList<Rem> all(){ArrayList<Rem> out=new ArrayList<>();for(Rem r:rems)if(!r.done&&list(r.list)!=null)out.add(r);out.sort(BY_SORT);return out;}
  ArrayList<Rem> flagged(){ArrayList<Rem> out=new ArrayList<>();for(Rem r:rems)if(!r.done&&r.flagged&&list(r.list)!=null)out.add(r);out.sort(BY_SORT);return out;}
  ArrayList<Rem> completed(){ArrayList<Rem> out=new ArrayList<>();for(Rem r:rems)if(r.done&&list(r.list)!=null)out.add(r);out.sort((a,b)->Long.compare(b.doneAt,a.doneAt));return out;}
  ArrayList<Rem> search(String q){String s=q.trim().toLowerCase(Locale.ROOT);ArrayList<Rem> out=new ArrayList<>();if(s.isEmpty())return out;for(Rem r:rems)if(list(r.list)!=null&&(r.title.toLowerCase(Locale.ROOT).contains(s)||r.notes.toLowerCase(Locale.ROOT).contains(s)))out.add(r);
    out.sort((a,b)->a.done!=b.done?(a.done?1:-1):BY_SORT.compare(a,b));return out;}

  /** When the notification should fire: the time, or 9:00 on an all-day date; a snooze overrides it. */
  static long alertTime(Rem r){
    if(r.done||r.due==0)return 0;long base;
    if(r.hasTime)base=r.due;else{Calendar c=Calendar.getInstance();c.setTimeInMillis(r.due);c.set(Calendar.HOUR_OF_DAY,9);c.set(Calendar.MINUTE,0);c.set(Calendar.SECOND,0);c.set(Calendar.MILLISECOND,0);base=c.getTimeInMillis();}
    return r.snooze>0?r.snooze:base;
  }
  /** The next occurrence after `due` for a repeat rule. */
  static long next(long due,int repeat){
    Calendar c=Calendar.getInstance();c.setTimeInMillis(due);
    switch(repeat){
      case DAILY:c.add(Calendar.DAY_OF_YEAR,1);break;
      case WEEKDAYS:do c.add(Calendar.DAY_OF_YEAR,1);while(c.get(Calendar.DAY_OF_WEEK)==Calendar.SATURDAY||c.get(Calendar.DAY_OF_WEEK)==Calendar.SUNDAY);break;
      case WEEKENDS:do c.add(Calendar.DAY_OF_YEAR,1);while(c.get(Calendar.DAY_OF_WEEK)!=Calendar.SATURDAY&&c.get(Calendar.DAY_OF_WEEK)!=Calendar.SUNDAY);break;
      case WEEKLY:c.add(Calendar.WEEK_OF_YEAR,1);break;
      case BIWEEKLY:c.add(Calendar.WEEK_OF_YEAR,2);break;
      case MONTHLY:c.add(Calendar.MONTH,1);break;
      case QUARTERLY:c.add(Calendar.MONTH,3);break;
      case HALFYEARLY:c.add(Calendar.MONTH,6);break;
      case YEARLY:c.add(Calendar.YEAR,1);break;
      default:return due;
    }
    return c.getTimeInMillis();
  }

  // ---- writes ---------------------------------------------------------------------------------------------------
  Rem create(long list,String title){
    Rem r=new Rem();r.id=nextRem++;r.list=list;r.title=title;r.created=System.currentTimeMillis();int max=-1;for(Rem x:rems)if(x.list==list)max=Math.max(max,x.sort);r.sort=max+1;rems.add(r);save(r);return r;
  }
  /** Inserts after another reminder in the same list (Return while typing a title). */
  Rem createAfter(Rem prev,String title){Rem r=create(prev.list,title);ArrayList<Rem> l=inList(prev.list,false);l.remove(r);int at=l.indexOf(prev)+1;l.add(Math.max(0,Math.min(l.size(),at)),r);for(int i=0;i<l.size();i++)if(l.get(i).sort!=i){l.get(i).sort=i;write(l.get(i));}return r;}
  void save(Rem r){write(r);RemindersAlarms.sync(ctx,r);fire();}
  void write(Rem r){ContentValues v=new ContentValues();v.put("id",r.id);v.put("list",r.list);v.put("title",r.title);v.put("notes",r.notes);v.put("due",r.due);v.put("has_time",r.hasTime?1:0);v.put("repeat",r.repeat);v.put("flagged",r.flagged?1:0);v.put("priority",r.priority);
    v.put("done",r.done?1:0);v.put("done_at",r.doneAt);v.put("sort",r.sort);v.put("created",r.created);v.put("snooze",r.snooze);v.put("notified",r.notified);v.put("parent",r.parent);
    io.execute(()->db.getWritableDatabase().insertWithOnConflict("reminders",null,v,SQLiteDatabase.CONFLICT_REPLACE));}
  void delete(Rem r){rems.remove(r);RemindersAlarms.cancel(ctx,r.id);final long id=r.id;io.execute(()->db.getWritableDatabase().delete("reminders","id=?",new String[]{String.valueOf(id)}));fire();}
  /**
   * Ticks or unticks. Ticking a repeating reminder keeps it open and moves it to its next date, leaving a ticked copy
   * behind (as iPhone does); returns that copy, or null.
   */
  Rem setDone(Rem r,boolean on){
    RemindersAlarms.dismiss(ctx,r.id);
    if(on&&r.repeat!=NEVER&&r.due!=0){
      Rem c=r.copy();c.id=nextRem++;c.done=true;c.doneAt=System.currentTimeMillis();c.repeat=NEVER;c.snooze=0;rems.add(c);write(c);
      long d=next(r.due,r.repeat);long today=startOfDay(System.currentTimeMillis());int guard=0;while((r.hasTime?d<System.currentTimeMillis():d<today)&&guard++<1000)d=next(d,r.repeat);
      r.due=d;r.snooze=0;r.notified=0;save(r);return c;
    }
    r.done=on;r.doneAt=on?System.currentTimeMillis():0;r.snooze=0;if(!on)r.notified=0;save(r);return null;
  }
  void snooze(Rem r,long until){r.snooze=until;r.notified=0;save(r);}
  void clearCompleted(long list){for(Rem r:new ArrayList<>(rems))if(r.done&&(list<0||r.list==list)){rems.remove(r);final long id=r.id;io.execute(()->db.getWritableDatabase().delete("reminders","id=?",new String[]{String.valueOf(id)}));}fire();}
  /** Reorders the open reminders of a list (positions among open items). */
  /** Saves a new order for open reminders (as shown, top to bottom). */
  void reorder(List<Rem> order){for(int i=0;i<order.size();i++){Rem r=order.get(i);if(r.sort!=i){r.sort=i;write(r);}}fire();}
  void move(long list,int from,int to){ArrayList<Rem> l=inList(list,false);if(from<0||to<0||from>=l.size()||to>=l.size())return;Rem r=l.remove(from);l.add(to,r);for(int i=0;i<l.size();i++){l.get(i).sort=i;write(l.get(i));}fire();}

  RList addList(String name,int color,String icon){RList l=new RList();l.id=nextList++;l.name=name;l.color=color;l.icon=icon;l.sort=lists.size();lists.add(l);writeList(l);fire();return l;}
  void updateList(RList l){writeList(l);fire();}
  void writeList(RList l){ContentValues v=new ContentValues();v.put("id",l.id);v.put("name",l.name);v.put("color",l.color);v.put("icon",l.icon);v.put("sort",l.sort);io.execute(()->db.getWritableDatabase().insertWithOnConflict("lists",null,v,SQLiteDatabase.CONFLICT_REPLACE));}
  void deleteList(RList l){
    for(Rem r:new ArrayList<>(rems))if(r.list==l.id){rems.remove(r);RemindersAlarms.cancel(ctx,r.id);}
    lists.remove(l);final long id=l.id;io.execute(()->{SQLiteDatabase d=db.getWritableDatabase();d.delete("reminders","list=?",new String[]{String.valueOf(id)});d.delete("lists","id=?",new String[]{String.valueOf(id)});});
    if(lists.isEmpty()){RList n=new RList();n.id=nextList++;n.name="Reminders";lists.add(n);writeList(n);}
    for(int i=0;i<lists.size();i++){lists.get(i).sort=i;writeList(lists.get(i));}fire();
  }
  void moveList(int from,int to){if(from<0||to<0||from>=lists.size()||to>=lists.size())return;RList l=lists.remove(from);lists.add(to,l);for(int i=0;i<lists.size();i++){lists.get(i).sort=i;writeList(lists.get(i));}fire();}
}
