package dev.glint.launcher;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Notes, kept only on this phone in an SQLite file (files/../databases/notes.db). Everything is held in memory once
 * loaded; writes go to the database on one background thread in order. Folder 0 is the built-in "Notes" folder.
 * Deleted notes sit in Recently Deleted for 30 days.
 */
final class NotesStore {
  interface Listener{void changed();}
  static final long DEFAULT=0;static final long PURGE_AFTER=30L*24*3600*1000;

  static final class Folder{long id;String name;int sort;}
  static final class Note{
    long id,folder,created,modified,deleted;String text="",meta="";boolean pinned;String title="",preview="";
    void derive(){
      String t=text.replace("\u200B","");String first=null,second=null;int i=0,n=t.length();
      while(i<=n&&second==null){int e=t.indexOf('\n',i);if(e<0)e=n;String line=t.substring(i,e).trim();if(!line.isEmpty()){if(first==null)first=line;else second=line;}i=e+1;}
      title=first==null?"":first.length()>160?first.substring(0,160):first;preview=second==null?"":second.length()>200?second.substring(0,200):second;
    }
    boolean empty(){return text.replace("\u200B","").trim().isEmpty();}
  }

  private static NotesStore instance;
  static synchronized NotesStore get(Context c){if(instance==null)instance=new NotesStore(c.getApplicationContext());return instance;}

  final Helper db;final ExecutorService io=Executors.newSingleThreadExecutor();
  final ArrayList<Folder> folders=new ArrayList<>();final ArrayList<Note> notes=new ArrayList<>();
  final ArrayList<Listener> listeners=new ArrayList<>();long nextNote=1,nextFolder=1;

  static final class Helper extends SQLiteOpenHelper {
    Helper(Context c){super(c,"notes.db",null,1);}
    @Override public void onCreate(SQLiteDatabase d){
      d.execSQL("CREATE TABLE folders(id INTEGER PRIMARY KEY,name TEXT NOT NULL,sort INTEGER NOT NULL DEFAULT 0)");
      d.execSQL("CREATE TABLE notes(id INTEGER PRIMARY KEY,folder INTEGER NOT NULL DEFAULT 0,body TEXT NOT NULL DEFAULT '',meta TEXT NOT NULL DEFAULT '',pinned INTEGER NOT NULL DEFAULT 0,created INTEGER NOT NULL,modified INTEGER NOT NULL,deleted INTEGER NOT NULL DEFAULT 0)");
    }
    @Override public void onUpgrade(SQLiteDatabase d,int o,int n){}
  }

  private NotesStore(Context c){
    db=new Helper(c);SQLiteDatabase r=db.getWritableDatabase();long now=System.currentTimeMillis();
    r.delete("notes","deleted>0 AND deleted<?",new String[]{String.valueOf(now-PURGE_AFTER)});
    try(Cursor q=r.rawQuery("SELECT id,name,sort FROM folders ORDER BY sort,id",null)){while(q.moveToNext()){Folder f=new Folder();f.id=q.getLong(0);f.name=q.getString(1);f.sort=q.getInt(2);folders.add(f);nextFolder=Math.max(nextFolder,f.id+1);}}
    try(Cursor q=r.rawQuery("SELECT id,folder,body,meta,pinned,created,modified,deleted FROM notes",null)){while(q.moveToNext()){Note n=new Note();n.id=q.getLong(0);n.folder=q.getLong(1);n.text=q.getString(2);n.meta=q.getString(3);n.pinned=q.getInt(4)!=0;n.created=q.getLong(5);n.modified=q.getLong(6);n.deleted=q.getLong(7);n.derive();notes.add(n);nextNote=Math.max(nextNote,n.id+1);}}
  }

  void listen(Listener l){if(!listeners.contains(l))listeners.add(l);}
  void unlisten(Listener l){listeners.remove(l);}
  void fire(){for(Listener l:new ArrayList<>(listeners))l.changed();}

  // ---- queries --------------------------------------------------------------------------------------------------
  Folder folder(long id){for(Folder f:folders)if(f.id==id)return f;return null;}
  String folderName(long id){if(id==DEFAULT)return "Notes";Folder f=folder(id);return f==null?"Notes":f.name;}
  Note note(long id){for(Note n:notes)if(n.id==id)return n;return null;}
  static final Comparator<Note> RECENT=(x,y)->Long.compare(y.modified,x.modified);
  /** Live notes in a folder (folder = -1 for every folder). */
  ArrayList<Note> inFolder(long folder){ArrayList<Note> out=new ArrayList<>();for(Note n:notes)if(n.deleted==0&&(folder<0||n.folder==folder)&&!n.empty())out.add(n);out.sort(RECENT);return out;}
  ArrayList<Note> recentlyDeleted(){ArrayList<Note> out=new ArrayList<>();for(Note n:notes)if(n.deleted>0)out.add(n);out.sort((x,y)->Long.compare(y.deleted,x.deleted));return out;}
  int count(long folder){int c=0;for(Note n:notes)if(n.deleted==0&&n.folder==folder&&!n.empty())c++;return c;}
  int countAll(){int c=0;for(Note n:notes)if(n.deleted==0&&!n.empty())c++;return c;}
  ArrayList<Note> search(String query){
    String q=query.trim().toLowerCase(Locale.ROOT);ArrayList<Note> out=new ArrayList<>();if(q.isEmpty())return out;String[] words=q.split("\\s+");
    for(Note n:notes){if(n.deleted>0||n.empty())continue;String t=n.text.toLowerCase(Locale.ROOT);boolean all=true;for(String w:words)if(!t.contains(w)){all=false;break;}if(all)out.add(n);}
    out.sort((x,y)->{boolean xt=x.title.toLowerCase(Locale.ROOT).contains(q),yt=y.title.toLowerCase(Locale.ROOT).contains(q);if(xt!=yt)return xt?-1:1;return Long.compare(y.modified,x.modified);});return out;
  }

  // ---- writes ---------------------------------------------------------------------------------------------------
  Note create(long folder){Note n=new Note();n.id=nextNote++;n.folder=folder<0?DEFAULT:folder;n.created=n.modified=System.currentTimeMillis();notes.add(n);return n;}
  /** Saves text and formatting; an empty note is not written (and is removed if it had been). */
  void save(Note n,String text,String meta){
    if(text.equals(n.text)&&meta.equals(n.meta))return;n.text=text;n.meta=meta;n.modified=System.currentTimeMillis();n.derive();
    if(n.empty()){final long id=n.id;io.execute(()->db.getWritableDatabase().delete("notes","id=?",new String[]{String.valueOf(id)}));}else write(n);
    fire();
  }
  void write(Note n){ContentValues v=new ContentValues();v.put("id",n.id);v.put("folder",n.folder);v.put("body",n.text);v.put("meta",n.meta);v.put("pinned",n.pinned?1:0);v.put("created",n.created);v.put("modified",n.modified);v.put("deleted",n.deleted);
    io.execute(()->db.getWritableDatabase().insertWithOnConflict("notes",null,v,SQLiteDatabase.CONFLICT_REPLACE));}
  /** Drops a note that was never given any text (e.g. New Note, then back). */
  void discardIfEmpty(Note n){if(n!=null&&n.empty()){notes.remove(n);final long id=n.id;io.execute(()->db.getWritableDatabase().delete("notes","id=?",new String[]{String.valueOf(id)}));fire();}}
  void setPinned(Note n,boolean on){n.pinned=on;if(!n.empty())write(n);fire();}
  void move(Note n,long folder){n.folder=folder;if(!n.empty())write(n);fire();}
  void trash(Note n){n.deleted=System.currentTimeMillis();n.pinned=false;if(!n.empty())write(n);else notes.remove(n);fire();}
  void restore(Note n){n.deleted=0;if(n.folder!=DEFAULT&&folder(n.folder)==null)n.folder=DEFAULT;write(n);fire();}
  void destroy(Note n){notes.remove(n);final long id=n.id;io.execute(()->db.getWritableDatabase().delete("notes","id=?",new String[]{String.valueOf(id)}));fire();}
  void emptyTrash(){for(Note n:recentlyDeleted())notes.remove(n);io.execute(()->db.getWritableDatabase().delete("notes","deleted>0",null));fire();}

  Folder addFolder(String name){Folder f=new Folder();f.id=nextFolder++;f.name=name;f.sort=folders.size();folders.add(f);writeFolder(f);fire();return f;}
  void renameFolder(Folder f,String name){f.name=name;writeFolder(f);fire();}
  void writeFolder(Folder f){ContentValues v=new ContentValues();v.put("id",f.id);v.put("name",f.name);v.put("sort",f.sort);io.execute(()->db.getWritableDatabase().insertWithOnConflict("folders",null,v,SQLiteDatabase.CONFLICT_REPLACE));}
  /** Deleting a folder sends its notes to Recently Deleted, as on iPhone. */
  void deleteFolder(Folder f){long now=System.currentTimeMillis();for(Note n:new ArrayList<>(notes))if(n.folder==f.id&&n.deleted==0){n.deleted=now;n.pinned=false;n.folder=DEFAULT;if(n.empty())notes.remove(n);else write(n);}
    folders.remove(f);final long id=f.id;io.execute(()->db.getWritableDatabase().delete("folders","id=?",new String[]{String.valueOf(id)}));fire();}
  void moveFolder(int from,int to){if(from<0||to<0||from>=folders.size()||to>=folders.size())return;Folder f=folders.remove(from);folders.add(to,f);for(int i=0;i<folders.size();i++){folders.get(i).sort=i;writeFolder(folders.get(i));}fire();}
  boolean folderExists(String name,Folder except){for(Folder f:folders)if(f!=except&&f.name.equalsIgnoreCase(name.trim()))return true;return "Notes".equalsIgnoreCase(name.trim())||"Recently Deleted".equalsIgnoreCase(name.trim());}
}
