package dev.glint.launcher;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;
import com.sun.mail.iap.ProtocolException;
import com.sun.mail.iap.Response;
import com.sun.mail.imap.IMAPFolder;
import com.sun.mail.imap.IMAPSSLStore;
import com.sun.mail.imap.IMAPStore;
import com.sun.mail.imap.protocol.BODY;
import com.sun.mail.imap.protocol.BODYSTRUCTURE;
import com.sun.mail.imap.protocol.ENVELOPE;
import com.sun.mail.imap.protocol.FetchResponse;
import com.sun.mail.imap.protocol.INTERNALDATE;
import com.sun.mail.imap.protocol.RFC822SIZE;
import com.sun.mail.imap.protocol.UID;
import java.io.*;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import javax.mail.*;
import javax.mail.internet.*;
import javax.mail.search.*;
import org.json.*;

/**
 * iCloud Mail: IMAP (imap.mail.me.com:993, TLS, server identity checked) and SMTP (smtp.mail.me.com:587, STARTTLS
 * required). One serial network thread owns the IMAP connection; one disk thread owns writes to the cache. The in-memory
 * model lives on the main thread only, so the UI never locks.
 *
 * The cache is a SQLite file in no-backup storage: mail never leaves the phone through Android backup. Credentials stay
 * in SecretStore under the same keys the Assistant's iCloud setup uses. Nothing here logs credentials or message content.
 */
final class MailStore {
  static final String HOST_IMAP="imap.mail.me.com",HOST_SMTP="smtp.mail.me.com";
  static final int SEEN=1,FLAGGED=2,ANSWERED=4,DRAFT=8,FORWARDED=32;
  static final int LIMIT=150,KEEP=400,OLDER=50;
  static final String HEADERS="LIST-UNSUBSCRIBE LIST-UNSUBSCRIBE-POST LIST-ID PRECEDENCE IN-REPLY-TO REFERENCES FROM REPLY-TO AUTO-SUBMITTED FEEDBACK-ID X-AUTO-RESPONSE-SUPPRESS";

  // Roles; iCloud's own names are the defaults, SPECIAL-USE attributes win when the server advertises them.
  static final String INBOX="inbox",DRAFTS="drafts",SENT="sent",JUNK="junk",TRASH="trash",ARCHIVE="archive";

  // ------------------------------------------------------------------------------------------------------------
  static final class Msg {
    String folder="INBOX";long uid,validity;
    String mid="",irt="",refs="",fromName="",fromAddr="",replyTo="",to="",cc="",subject="",preview="",unsub="",listId="",prec="",auto="",feedback="";
    long date;int flags,size;boolean attach;
    // Derived, main thread only.
    int category=-1;String digest;
    String key(){return folder+"\n"+uid;}
    boolean seen(){return (flags&SEEN)!=0;}
    boolean flagged(){return (flags&FLAGGED)!=0;}
    String sender(){return fromName.isEmpty()?(fromAddr.isEmpty()?"No Sender":fromAddr):fromName;}
    String subjectOrEmpty(){return subject.isEmpty()?"(No Subject)":subject;}
    Msg copy(){Msg m=new Msg();m.folder=folder;m.uid=uid;m.validity=validity;m.mid=mid;m.irt=irt;m.refs=refs;m.fromName=fromName;m.fromAddr=fromAddr;m.replyTo=replyTo;m.to=to;m.cc=cc;m.subject=subject;m.preview=preview;m.unsub=unsub;m.listId=listId;m.prec=prec;m.auto=auto;m.feedback=feedback;m.date=date;m.flags=flags;m.size=size;m.attach=attach;return m;}
  }
  static final class Att {String name,mime,path;long size;}
  static final class Body {String html="";boolean plain;boolean remote;boolean simple;String text="";ArrayList<Att> atts=new ArrayList<>();}
  static final class Box {String name,role,display;int unread=-1,total=-1;boolean selectable=true;}
  interface Listener{void changed(String folder);}
  interface Done<T>{void done(T value,String error);}

  // ------------------------------------------------------------------------------------------------------------
  private static MailStore instance;
  static synchronized MailStore get(Context c){if(instance==null)instance=new MailStore(c.getApplicationContext());return instance;}

  final Context app;final Handler main=new Handler(Looper.getMainLooper());
  final ExecutorService net=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"mail-net");t.setDaemon(true);return t;});
  final ExecutorService io=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"mail-disk");t.setDaemon(true);return t;});

  // Main-thread model.
  final HashMap<String,ArrayList<Msg>> lists=new HashMap<>();
  final HashSet<String> loaded=new HashSet<>(),syncing=new HashSet<>(),pendingKeys=new HashSet<>();
  final HashMap<String,Long> updated=new HashMap<>();
  final HashMap<String,String> errors=new HashMap<>();
  final HashSet<String> vip=new HashSet<>();
  final HashMap<String,Integer> overrides=new HashMap<>();
  final LinkedHashMap<String,Box> boxes=new LinkedHashMap<>();
  final ArrayList<Listener> listeners=new ArrayList<>();
  int sending;String user="";boolean authFailed;

  // Network-thread state.
  private Imap imap;private long lastUse;

  private MailStore(Context c){app=c;
    for(String[] r:new String[][]{{INBOX,"INBOX"},{DRAFTS,"Drafts"},{SENT,"Sent Messages"},{JUNK,"Junk"},{TRASH,"Deleted Messages"},{ARCHIVE,"Archive"}}){Box b=new Box();b.role=r[0];b.name=r[1];b.display=display(r[0],r[1]);boxes.put(r[1],b);}
    io.execute(()->{
      HashSet<String> v=new HashSet<>();HashMap<String,Integer> o=new HashMap<>();ArrayList<Box> found=new ArrayList<>();
      try{SQLiteDatabase d=db(app);
        try(Cursor q=d.rawQuery("SELECT addr,vip,cat FROM sender",null)){while(q.moveToNext()){if(q.getInt(1)!=0)v.add(q.getString(0));if(!q.isNull(2)&&q.getInt(2)>=0)o.put(q.getString(0),q.getInt(2));}}
        try(Cursor q=d.rawQuery("SELECT name,role,unread,total FROM box ORDER BY sort",null)){while(q.moveToNext()){Box b=new Box();b.name=q.getString(0);b.role=q.isNull(1)?null:q.getString(1);b.unread=q.getInt(2);b.total=q.getInt(3);b.display=display(b.role,b.name);found.add(b);}}
      }catch(Exception ignored){}
      main.post(()->{vip.addAll(v);overrides.putAll(o);if(!found.isEmpty()){boxes.clear();for(Box b:found)boxes.put(b.name,b);}notifyAll("*");});
    });
  }

  static String display(String role,String name){
    if(role!=null)switch(role){case INBOX:return "Inbox";case DRAFTS:return "Drafts";case SENT:return "Sent";case JUNK:return "Junk";case TRASH:return "Trash";case ARCHIVE:return "Archive";}
    int slash=Math.max(name.lastIndexOf('/'),name.lastIndexOf('.'));return slash>=0&&slash<name.length()-1?name.substring(slash+1):name;
  }
  /** The server folder name for a role, e.g. "Deleted Messages" for trash. */
  String folder(String role){for(Box b:boxes.values())if(role.equals(b.role))return b.name;
    switch(role){case INBOX:return "INBOX";case DRAFTS:return "Drafts";case SENT:return "Sent Messages";case JUNK:return "Junk";case TRASH:return "Deleted Messages";default:return "Archive";}}
  String role(String folder){Box b=boxes.get(folder);return b==null?null:b.role;}

  // ------------------------------------------------------------------------------------------------------------
  // Credentials
  static String[] credentials(Context c){
    try{String u=SecretStore.read(c,"icloud_user"),p=SecretStore.read(c,"icloud_password");if(u.isEmpty()||p.isEmpty())return null;return new String[]{u.trim(),p.trim()};}catch(Exception e){return null;}
  }
  static boolean connected(Context c){return credentials(c)!=null;}
  String address(){String[] cr=credentials(app);if(cr==null)return "";String from=app.getSharedPreferences("mail",0).getString("from","");if(!from.isEmpty())return from;return cr[0].contains("@")?cr[0]:cr[0]+"@icloud.com";}
  String imapUser(String u){return u;}

  /** Verifies by logging in (no folder is changed). Runs on the network thread. */
  void verify(String u,String p,Done<Boolean> done){
    net.execute(()->{String err=null;Imap test=new Imap(u,p);
      try{test.store();test.store.getFolder("INBOX").exists();}catch(Exception e){err=describe(e);}finally{test.close();}
      String fe=err;main.post(()->done.done(fe==null,fe));});
  }
  void signIn(String u,String p)throws Exception{SecretStore.save(app,"icloud_user",u);SecretStore.save(app,"icloud_password",p);authFailed=false;net.execute(()->{if(imap!=null)imap.close();imap=null;});}
  void signOut(){
    SecretStore.remove(app,"icloud_password");SecretStore.remove(app,"icloud_user");SecretStore.remove(app,"mail_headers");
    lists.clear();loaded.clear();updated.clear();errors.clear();pendingKeys.clear();
    net.execute(()->{if(imap!=null)imap.close();imap=null;});
    io.execute(()->{try{SQLiteDatabase d=db(app);for(String t:new String[]{"msg","body","pending","box"})d.delete(t,null,null);}catch(Exception ignored){}});
    app.getSharedPreferences("mail",0).edit().clear().apply();MailNotify.schedule(app,false);notifyAll("*");
  }

  static String describe(Throwable e){
    if(e instanceof AuthenticationFailedException)return "The email address or app-specific password for iCloud is incorrect.";
    Throwable t=e;while(t!=null){if(t instanceof java.net.UnknownHostException)return "You appear to be offline.";if(t instanceof java.net.SocketTimeoutException)return "The connection to iCloud timed out.";if(t instanceof javax.net.ssl.SSLException)return "A secure connection to iCloud could not be made.";t=t.getCause();}
    if(e instanceof SendFailedException)return "One or more recipient addresses were rejected by the server.";
    if(e instanceof MessagingException)return "The iCloud server is not responding.";
    return "Mail could not be loaded.";
  }
  boolean online(){try{ConnectivityManager cm=app.getSystemService(ConnectivityManager.class);NetworkCapabilities nc=cm.getNetworkCapabilities(cm.getActiveNetwork());return nc!=null&&nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);}catch(Exception e){return true;}}

  // ------------------------------------------------------------------------------------------------------------
  // Listeners (main thread)
  void listen(Listener l){if(!listeners.contains(l))listeners.add(l);}
  void unlisten(Listener l){listeners.remove(l);}
  void notifyAll(String folder){for(Listener l:new ArrayList<>(listeners))l.changed(folder);}

  ArrayList<Msg> list(String folder){ArrayList<Msg> l=lists.get(folder);if(l==null){l=new ArrayList<>();lists.put(folder,l);}if(!loaded.contains(folder)){loaded.add(folder);loadCached(folder);}return l;}
  Msg find(String folder,long uid){ArrayList<Msg> l=lists.get(folder);if(l!=null)for(Msg m:l)if(m.uid==uid)return m;return null;}

  private void loadCached(String folder){
    io.execute(()->{ArrayList<Msg> out=new ArrayList<>();
      try{try(Cursor q=db(app).rawQuery("SELECT * FROM msg WHERE folder=? ORDER BY date DESC",new String[]{folder})){while(q.moveToNext())out.add(read(q));}}catch(Exception ignored){}
      main.post(()->{ArrayList<Msg> l=list(folder);HashSet<Long> have=new HashSet<>();for(Msg m:l)have.add(m.uid);for(Msg m:out)if(!have.contains(m.uid))l.add(m);sort(l);notifyAll(folder);});
    });
  }
  static void sort(ArrayList<Msg> l){Collections.sort(l,(a,b)->Long.compare(b.date,a.date)!=0?Long.compare(b.date,a.date):Long.compare(b.uid,a.uid));}

  // ------------------------------------------------------------------------------------------------------------
  // Sync
  static final class Result {String folder;long validity;boolean reset;ArrayList<Msg> added=new ArrayList<>();HashMap<Long,Integer> flags=new HashMap<>();HashSet<Long> removed=new HashSet<>();int unread=-1,total=-1;ArrayList<Box> boxes;}

  /** Brings a folder up to date: new headers by UID, flag changes and expunges for what is cached. */
  void refresh(String folder,Runnable done){
    if(credentials(app)==null){if(done!=null)done.run();return;}
    if(syncing.contains(folder)){if(done!=null)main.postDelayed(done,400);return;}
    if(!online()){errors.put(folder,"offline");notifyAll(folder);if(done!=null)done.run();return;}
    syncing.add(folder);errors.remove(folder);notifyAll(folder);list(folder);
    boolean discover=boxes.size()<=6||System.currentTimeMillis()-app.getSharedPreferences("mail",0).getLong("discovered",0)>3600_000L;
    net.execute(()->{Result r=null;String err=null;
      try{flushPending();r=withImap(i->{ArrayList<Box> found=discover?discover(i):null;Result x=sync(i,folder,LIMIT);x.boxes=found;return x;});}
      catch(Exception e){err=describe(e);if(e instanceof AuthenticationFailedException)main.post(()->authFailed=true);}
      Result fr=r;String fe=err;
      main.post(()->{syncing.remove(folder);if(fr!=null){apply(fr);updated.put(folder,System.currentTimeMillis());if(fr.boxes!=null){app.getSharedPreferences("mail",0).edit().putLong("discovered",System.currentTimeMillis()).apply();}}else errors.put(folder,fe);notifyAll(folder);if(done!=null)done.run();});
      idleClose();
    });
  }
  void loadOlder(String folder,Runnable done){
    if(syncing.contains(folder)||credentials(app)==null){if(done!=null)done.run();return;}
    syncing.add(folder);
    net.execute(()->{Result r=null;try{r=withImap(i->older(i,folder));}catch(Exception ignored){}
      Result fr=r;main.post(()->{syncing.remove(folder);if(fr!=null)apply(fr);notifyAll(folder);if(done!=null)done.run();});idleClose();});
  }
  /** Unread and total counts for the Mailboxes screen (STATUS, no folder is selected). */
  void refreshCounts(Runnable done){
    if(credentials(app)==null||!online()){if(done!=null)done.run();return;}
    ArrayList<String> names=new ArrayList<>(boxes.keySet());
    net.execute(()->{HashMap<String,int[]> counts=new HashMap<>();
      try{withImap(i->{boolean first=true;for(String n:names){try{Folder f=i.store().getFolder(n);if(!f.exists())continue;counts.put(n,new int[]{f.getUnreadMessageCount(),f.getMessageCount()});}catch(MessagingException e){if(first)throw e;}first=false;}return null;});}catch(Exception ignored){}
      main.post(()->{for(Map.Entry<String,int[]> e:counts.entrySet()){Box b=boxes.get(e.getKey());if(b!=null){b.unread=e.getValue()[0];b.total=e.getValue()[1];}}saveBoxes();notifyAll("*");if(done!=null)done.run();});idleClose();});
  }

  private void apply(Result r){
    if(r.boxes!=null&&!r.boxes.isEmpty()){LinkedHashMap<String,Box> next=new LinkedHashMap<>();for(Box b:r.boxes){Box old=boxes.get(b.name);if(old!=null){b.unread=old.unread;b.total=old.total;}next.put(b.name,b);}boxes.clear();boxes.putAll(next);saveBoxes();}
    ArrayList<Msg> l=list(r.folder);
    if(r.reset)l.clear();
    if(!r.removed.isEmpty())for(Iterator<Msg> it=l.iterator();it.hasNext();){Msg m=it.next();if(r.removed.contains(m.uid)&&!pendingKeys.contains(m.key()))it.remove();}
    for(Msg m:l){Integer f=r.flags.get(m.uid);if(f!=null&&!pendingKeys.contains(m.key()))m.flags=f;}
    HashSet<Long> have=new HashSet<>();for(Msg m:l)have.add(m.uid);
    for(Msg m:r.added)if(!have.contains(m.uid))l.add(m);
    sort(l);while(l.size()>KEEP)l.remove(l.size()-1);
    Box b=boxes.get(r.folder);if(b!=null){if(r.unread>=0)b.unread=r.unread;if(r.total>=0)b.total=r.total;}
  }
  private void saveBoxes(){ArrayList<Box> copy=new ArrayList<>(boxes.values());io.execute(()->{try{SQLiteDatabase d=db(app);d.beginTransaction();try{d.delete("box",null,null);int i=0;for(Box b:copy){ContentValues v=new ContentValues();v.put("name",b.name);v.put("role",b.role);v.put("unread",b.unread);v.put("total",b.total);v.put("sort",i++);d.insert("box",null,v);}d.setTransactionSuccessful();}finally{d.endTransaction();}}catch(Exception ignored){}});}

  /** Lists every folder and maps the special ones by SPECIAL-USE attributes, then by known names. */
  ArrayList<Box> discover(Imap i)throws MessagingException{
    Folder[] all=i.store().getDefaultFolder().list("*");ArrayList<Box> out=new ArrayList<>();HashMap<String,Box> byRole=new HashMap<>();
    for(Folder f:all){Box b=new Box();b.name=f.getFullName();String[] attrs=((IMAPFolder)f).getAttributes();
      for(String a:attrs){String x=a.toLowerCase(Locale.US);if(x.equals("\\noselect")||x.equals("\\nonexistent"))b.selectable=false;
        if(x.equals("\\sent"))b.role=SENT;else if(x.equals("\\drafts"))b.role=DRAFTS;else if(x.equals("\\junk"))b.role=JUNK;else if(x.equals("\\trash"))b.role=TRASH;else if(x.equals("\\archive"))b.role=ARCHIVE;}
      if(b.name.equalsIgnoreCase("INBOX")){b.role=INBOX;b.name="INBOX";}
      if(b.role!=null&&byRole.containsKey(b.role))b.role=null;if(b.role!=null)byRole.put(b.role,b);
      if(b.selectable)out.add(b);}
    String[][] names={{SENT,"Sent Messages","Sent","Sent Items","Sent Mail"},{DRAFTS,"Drafts","Draft"},{JUNK,"Junk","Spam","Junk E-mail","Bulk Mail"},{TRASH,"Deleted Messages","Trash","Deleted Items","Bin"},{ARCHIVE,"Archive","Archives","All Mail"}};
    for(String[] n:names){if(byRole.containsKey(n[0]))continue;outer:for(int k=1;k<n.length;k++)for(Box b:out)if(b.role==null&&b.name.equalsIgnoreCase(n[k])){b.role=n[0];byRole.put(n[0],b);break outer;}}
    // iCloud may not have an Archive until something is archived: create it so Archive always works.
    if(!byRole.containsKey(ARCHIVE)){try{Folder f=i.store().getFolder("Archive");if(!f.exists())f.create(Folder.HOLDS_MESSAGES);Box b=new Box();b.name="Archive";b.role=ARCHIVE;out.add(b);byRole.put(ARCHIVE,b);}catch(MessagingException ignored){}}
    String[] order={INBOX,DRAFTS,SENT,JUNK,TRASH,ARCHIVE};ArrayList<Box> sorted=new ArrayList<>();
    for(String r:order){Box b=byRole.get(r);if(b!=null)sorted.add(b);}
    ArrayList<Box> rest=new ArrayList<>();for(Box b:out)if(b.role==null)rest.add(b);Collections.sort(rest,(a,b)->a.name.compareToIgnoreCase(b.name));sorted.addAll(rest);
    for(Box b:sorted)b.display=display(b.role,b.name);
    return sorted;
  }

  /** Incremental by UID: new mail since the newest cached UID, plus flags and expunges for the cached range. */
  Result sync(Imap i,String folder,int limit)throws Exception{
    IMAPFolder f=i.open(folder,Folder.READ_ONLY);Result r=new Result();r.folder=folder;
    long validity=f.getUIDValidity();r.validity=validity;
    long cachedValidity=-1;long maxUid=0,minUid=Long.MAX_VALUE;HashSet<Long> cached=new HashSet<>();
    SQLiteDatabase d=db(app);
    try(Cursor q=d.rawQuery("SELECT validity FROM folderstate WHERE folder=?",new String[]{folder})){if(q.moveToFirst())cachedValidity=q.getLong(0);}
    if(cachedValidity!=validity){
      // UIDVALIDITY changed (or first sync): every cached UID is meaningless now.
      d.delete("msg","folder=?",new String[]{folder});d.delete("body","folder=?",new String[]{folder});d.delete("pending","folder=?",new String[]{folder});
      ContentValues v=new ContentValues();v.put("folder",folder);v.put("validity",validity);d.insertWithOnConflict("folderstate",null,v,SQLiteDatabase.CONFLICT_REPLACE);
      r.reset=cachedValidity!=-1;
    }else try(Cursor q=d.rawQuery("SELECT uid FROM msg WHERE folder=?",new String[]{folder})){while(q.moveToNext()){long u=q.getLong(0);cached.add(u);maxUid=Math.max(maxUid,u);minUid=Math.min(minUid,u);}}
    if(r.reset)r.removed.addAll(cached);
    int total=f.getMessageCount();r.total=total;
    if(total==0){r.removed.addAll(cached);cached.clear();}
    else{
      ArrayList<Msg> fresh;
      if(cached.isEmpty())fresh=fetch(f,folder,validity,"FETCH "+Math.max(1,total-limit+1)+":"+total);
      else{
        // UIDs first (tiny), then full headers for at most the newest `limit` of them.
        Message[] news=f.getMessagesByUID(maxUid+1,UIDFolder.LASTUID);ArrayList<Integer> seqs=new ArrayList<>();
        for(Message m:news)if(m!=null&&f.getUID(m)>maxUid)seqs.add(m.getMessageNumber());
        Collections.sort(seqs);if(seqs.size()>limit)seqs=new ArrayList<>(seqs.subList(seqs.size()-limit,seqs.size()));
        if(seqs.isEmpty())fresh=new ArrayList<>();
        else{StringBuilder set=new StringBuilder();for(Integer q:seqs){if(set.length()>0)set.append(',');set.append(q);}fresh=fetch(f,folder,validity,"FETCH "+set);for(Iterator<Msg> it=fresh.iterator();it.hasNext();)if(it.next().uid<=maxUid)it.remove();}
      }
      if(fresh.size()>limit){Collections.sort(fresh,(a,b)->Long.compare(b.uid,a.uid));fresh=new ArrayList<>(fresh.subList(0,limit));}
      if(!cached.isEmpty()){
        HashMap<Long,Integer> now=flags(f,"UID FETCH "+minUid+":"+maxUid+" (UID FLAGS)");
        for(Long u:cached){Integer fl=now.get(u);if(fl==null)r.removed.add(u);else r.flags.put(u,fl);}
      }
      previews(f,fresh);
      r.added=fresh;
    }
    try{r.unread=f.getUnreadMessageCount();}catch(MessagingException ignored){}
    // Persist.
    d.beginTransaction();
    try{
      for(Long u:r.removed){d.delete("msg","folder=? AND uid=?",new String[]{folder,String.valueOf(u)});d.delete("body","folder=? AND uid=?",new String[]{folder,String.valueOf(u)});}
      for(Map.Entry<Long,Integer> e:r.flags.entrySet()){ContentValues v=new ContentValues();v.put("flags",e.getValue());d.update("msg",v,"folder=? AND uid=?",new String[]{folder,String.valueOf(e.getKey())});}
      for(Msg m:r.added)d.insertWithOnConflict("msg",null,values(m),SQLiteDatabase.CONFLICT_REPLACE);
      d.execSQL("DELETE FROM msg WHERE folder=? AND uid NOT IN (SELECT uid FROM msg WHERE folder=? ORDER BY date DESC LIMIT "+KEEP+")",new Object[]{folder,folder});
      d.setTransactionSuccessful();
    }finally{d.endTransaction();}
    return r;
  }
  Result older(Imap i,String folder)throws Exception{
    IMAPFolder f=i.open(folder,Folder.READ_ONLY);Result r=new Result();r.folder=folder;long validity=f.getUIDValidity();r.validity=validity;
    long minUid=Long.MAX_VALUE;SQLiteDatabase d=db(app);
    try(Cursor q=d.rawQuery("SELECT MIN(uid) FROM msg WHERE folder=? AND validity=?",new String[]{folder,String.valueOf(validity)})){if(q.moveToFirst()&&!q.isNull(0))minUid=q.getLong(0);}
    if(minUid==Long.MAX_VALUE||minUid<=1)return r;
    Message anchor=f.getMessageByUID(minUid);int seq;
    if(anchor!=null)seq=anchor.getMessageNumber();else{Message[] before=f.getMessagesByUID(1,minUid-1);if(before.length==0)return r;seq=before[before.length-1].getMessageNumber()+1;}
    if(seq<=1)return r;
    ArrayList<Msg> fresh=fetch(f,folder,validity,"FETCH "+Math.max(1,seq-OLDER)+":"+(seq-1));previews(f,fresh);r.added=fresh;
    d.beginTransaction();try{for(Msg m:fresh)d.insertWithOnConflict("msg",null,values(m),SQLiteDatabase.CONFLICT_REPLACE);d.setTransactionSuccessful();}finally{d.endTransaction();}
    return r;
  }

  /** One round trip for envelope, flags, structure and the classification headers of a whole range. */
  @SuppressWarnings("unchecked")
  static ArrayList<Msg> fetch(IMAPFolder f,String folder,long validity,String command)throws MessagingException{
    String cmd=command+" (UID FLAGS INTERNALDATE RFC822.SIZE ENVELOPE BODYSTRUCTURE BODY.PEEK[HEADER.FIELDS ("+HEADERS+")])";
    return (ArrayList<Msg>)f.doCommand(p->{
      Response[] rs=p.command(cmd,null);ArrayList<Msg> out=new ArrayList<>();
      for(Response r:rs){if(!(r instanceof FetchResponse))continue;FetchResponse fr=(FetchResponse)r;UID u=fr.getItem(UID.class);ENVELOPE env=fr.getItem(ENVELOPE.class);if(u==null||env==null)continue;
        Msg m=new Msg();m.folder=folder;m.uid=u.uid;m.validity=validity;
        Flags fl=fr.getItem(com.sun.mail.imap.protocol.FLAGS.class);if(fl!=null)m.flags=bits(fl);
        INTERNALDATE id=fr.getItem(INTERNALDATE.class);m.date=id!=null&&id.getDate()!=null?id.getDate().getTime():env.date!=null?env.date.getTime():0;
        RFC822SIZE sz=fr.getItem(RFC822SIZE.class);if(sz!=null)m.size=(int)Math.min(Integer.MAX_VALUE,sz.size);
        m.subject=decode(env.subject);m.mid=clean(env.messageId);m.irt=clean(env.inReplyTo);
        if(env.from!=null&&env.from.length>0){m.fromAddr=lower(env.from[0].getAddress());m.fromName=personal(env.from[0]);}
        if(env.replyTo!=null&&env.replyTo.length>0&&!lower(env.replyTo[0].getAddress()).equals(m.fromAddr))m.replyTo=env.replyTo[0].toUnicodeString();
        m.to=join(env.to);m.cc=join(env.cc);
        BODYSTRUCTURE bs=fr.getItem(BODYSTRUCTURE.class);if(bs!=null)m.attach=hasAttachment(bs,0);
        for(int k=0;k<fr.getItemCount();k++){Object it=fr.getItem(k);if(it instanceof BODY&&((BODY)it).getByteArrayInputStream()!=null){
          try{InternetHeaders h=new InternetHeaders(((BODY)it).getByteArrayInputStream());
            m.unsub=hv(h,"List-Unsubscribe");m.listId=hv(h,"List-Id");m.prec=hv(h,"Precedence").toLowerCase(Locale.US);m.refs=hv(h,"References");m.auto=hv(h,"Auto-Submitted").toLowerCase(Locale.US);m.feedback=hv(h,"Feedback-ID");
            if(m.irt.isEmpty())m.irt=clean(hv(h,"In-Reply-To"));if(m.unsub.length()>600)m.unsub=m.unsub.substring(0,600);if(m.refs.length()>2000)m.refs=m.refs.substring(m.refs.length()-2000);
          }catch(Exception ignored){}}}
        STRUCT.put(m.uid,bs);
        out.add(m);
      }
      p.notifyResponseHandlers(rs);p.handleResult(rs[rs.length-1]);return out;
    });
  }
  // Structures from the last fetch, keyed by UID, used for the preview pass (network thread only).
  static final HashMap<Long,BODYSTRUCTURE> STRUCT=new HashMap<>();

  @SuppressWarnings("unchecked")
  static HashMap<Long,Integer> flags(IMAPFolder f,String cmd)throws MessagingException{
    return (HashMap<Long,Integer>)f.doCommand(p->{Response[] rs=p.command(cmd,null);HashMap<Long,Integer> out=new HashMap<>();
      for(Response r:rs)if(r instanceof FetchResponse){FetchResponse fr=(FetchResponse)r;UID u=fr.getItem(UID.class);Flags fl=fr.getItem(com.sun.mail.imap.protocol.FLAGS.class);if(u!=null&&fl!=null)out.put(u.uid,bits(fl));}
      p.notifyResponseHandlers(rs);p.handleResult(rs[rs.length-1]);return out;});
  }

  /** Short previews: the first bytes of each message's text part, grouped by section so it costs a few round trips. */
  static void previews(IMAPFolder f,ArrayList<Msg> msgs){
    HashMap<String,ArrayList<Msg>> groups=new HashMap<>();HashMap<Long,String[]> info=new HashMap<>();
    for(Msg m:msgs){BODYSTRUCTURE bs=STRUCT.get(m.uid);if(bs==null)continue;String[] t=textPart(bs,"",0);if(t==null)continue;info.put(m.uid,t);String key=t[0]+"|"+("html".equals(t[1])?6000:1600);ArrayList<Msg> g=groups.get(key);if(g==null){g=new ArrayList<>();groups.put(key,g);}g.add(m);}
    for(Map.Entry<String,ArrayList<Msg>> e:groups.entrySet()){
      String[] parts=e.getKey().split("\\|");String section=parts[0];int len=Integer.parseInt(parts[1]);StringBuilder set=new StringBuilder();
      for(Msg m:e.getValue()){if(set.length()>0)set.append(',');set.append(m.uid);}
      HashMap<Long,Msg> byUid=new HashMap<>();for(Msg m:e.getValue())byUid.put(m.uid,m);
      try{f.doCommand(p->{Response[] rs=p.command("UID FETCH "+set+" (UID BODY.PEEK["+section+"]<0."+len+">)",null);
        for(Response r:rs)if(r instanceof FetchResponse){FetchResponse fr=(FetchResponse)r;UID u=fr.getItem(UID.class);BODY b=fr.getItem(BODY.class);if(u==null||b==null)continue;Msg m=byUid.get(u.uid);String[] t=info.get(u.uid);if(m==null||t==null)continue;
          try{com.sun.mail.iap.ByteArray ba=b.getByteArray();if(ba==null)continue;byte[] raw=Arrays.copyOfRange(ba.getBytes(),ba.getStart(),ba.getStart()+ba.getCount());m.preview=preview(decodePartial(raw,t[2],t[3]),"html".equals(t[1]));}catch(Exception ignored){}}
        p.notifyResponseHandlers(rs);p.handleResult(rs[rs.length-1]);return null;});}catch(Exception ignored){}
    }
    for(Msg m:msgs)STRUCT.remove(m.uid);
  }
  /** {section, "plain"|"html", encoding, charset} of the best text part. */
  static String[] textPart(BODYSTRUCTURE bs,String prefix,int depth){
    if(depth>8||bs==null)return null;
    if(bs.isMulti()&&bs.bodies!=null){String[] html=null;
      for(int k=0;k<bs.bodies.length;k++){String sec=prefix.isEmpty()?String.valueOf(k+1):prefix+"."+(k+1);BODYSTRUCTURE c=bs.bodies[k];
        if(c.isMulti()){String[] t=textPart(c,sec,depth+1);if(t!=null&&"plain".equals(t[1]))return t;if(t!=null&&html==null)html=t;continue;}
        if("attachment".equalsIgnoreCase(c.disposition))continue;
        if("text".equalsIgnoreCase(c.type)&&"plain".equalsIgnoreCase(c.subtype))return new String[]{sec,"plain",c.encoding,param(c,"charset")};
        if("text".equalsIgnoreCase(c.type)&&"html".equalsIgnoreCase(c.subtype)&&html==null)html=new String[]{sec,"html",c.encoding,param(c,"charset")};}
      return html;}
    if("text".equalsIgnoreCase(bs.type)){String sec=prefix.isEmpty()?"1":prefix;return new String[]{sec,"html".equalsIgnoreCase(bs.subtype)?"html":"plain",bs.encoding,param(bs,"charset")};}
    return null;
  }
  static String param(BODYSTRUCTURE b,String n){return b.cParams==null?null:b.cParams.get(n);}
  static boolean hasAttachment(BODYSTRUCTURE bs,int depth){
    if(bs==null||depth>8)return false;
    if(bs.isMulti()){if(bs.bodies!=null)for(BODYSTRUCTURE c:bs.bodies)if(hasAttachment(c,depth+1))return true;return false;}
    if("attachment".equalsIgnoreCase(bs.disposition))return true;
    String t=bs.type==null?"":bs.type.toLowerCase(Locale.US);
    if(t.equals("application"))return !"pkcs7-signature".equalsIgnoreCase(bs.subtype)&&!"pgp-signature".equalsIgnoreCase(bs.subtype);
    return (t.equals("audio")||t.equals("video"))||(t.equals("image")&&bs.id==null&&(bs.dParams!=null&&bs.dParams.get("filename")!=null));
  }
  static String decodePartial(byte[] raw,String encoding,String charset){
    byte[] bytes=raw;String enc=encoding==null?"":encoding.toLowerCase(Locale.US);
    try{
      if(enc.equals("base64")){StringBuilder s=new StringBuilder();for(byte b:raw){char c=(char)(b&0xff);if(Character.isLetterOrDigit(c)||c=='+'||c=='/'||c=='=')s.append(c);}int n=s.length()-s.length()%4;String b64=s.substring(0,n);int eq=b64.indexOf('=');if(eq>0&&eq<b64.length()-2)b64=b64.substring(0,eq-eq%4);bytes=java.util.Base64.getDecoder().decode(b64);}
      else if(enc.equals("quoted-printable")){int n=raw.length;for(int k=Math.max(0,n-3);k<n;k++)if(raw[k]=='='){n=k;break;}
        ByteArrayOutputStream out=new ByteArrayOutputStream();try(InputStream in=MimeUtility.decode(new ByteArrayInputStream(raw,0,n),"quoted-printable")){byte[] buf=new byte[2048];int c;while((c=in.read(buf))>0)out.write(buf,0,c);}catch(Exception ignored){}bytes=out.toByteArray();}
    }catch(Exception ignored){}
    return string(bytes,charset);
  }
  static String string(byte[] b,String charset){try{return new String(b,Charset.forName(MimeUtility.javaCharset(charset==null?"UTF-8":charset)));}catch(Exception e){return new String(b,StandardCharsets.UTF_8);}}
  static String preview(String s,boolean html){
    if(html)s=strip(s);
    StringBuilder out=new StringBuilder(240);boolean space=false;
    for(int k=0;k<s.length()&&out.length()<230;k++){char c=s.charAt(k);
      if(c=='\u200c'||c=='\u200b'||c=='\u034f'||c=='\u00ad'||c=='\u200d'||c=='\ufeff'||c=='\u2007'||c=='\u00a0'&&space)continue;
      if(Character.isWhitespace(c)||c=='\u00a0'){if(!space&&out.length()>0)out.append(' ');space=true;continue;}
      space=false;out.append(c);}
    String p=out.toString().trim();
    // Drop quoted reply headers so replies preview their new text, as on iPhone.
    return p;
  }
  /** HTML to readable text: paragraphs and line breaks survive (for quoting), styles, scripts and images don't. */
  static String strip(String html){
    String s=html.replaceAll("(?is)<(head|style|script|title)\\b[^>]*>.*?</\\1\\s*>"," ").replaceAll("(?is)<(head|style|script)\\b[^>]*>.*$"," ").replaceAll("(?s)<!--.*?-->"," ").replaceAll("(?s)<[^>]*$","");
    s=s.replaceAll("(?i)<img[^>]*>","").replaceAll("(?i)</?(table|tbody|thead|tfoot)[^>]*>","").replaceAll("(?i)</tr\\s*>","<br>").replaceAll("(?i)</t[dh]\\s*>"," ");
    String out;try{out=android.text.Html.fromHtml(s,android.text.Html.FROM_HTML_MODE_COMPACT).toString();}catch(Exception e){out=s.replaceAll("(?i)<br\\s*/?>|</p>|</div>","\n").replaceAll("(?s)<[^>]*>"," ");}
    return out.replace('\uFFFC',' ').replaceAll("[ \t\u00a0]+\n","\n").replaceAll("\n{3,}","\n\n").trim();
  }
  static int bits(Flags f){int b=0;if(f.contains(Flags.Flag.SEEN))b|=SEEN;if(f.contains(Flags.Flag.FLAGGED))b|=FLAGGED;if(f.contains(Flags.Flag.ANSWERED))b|=ANSWERED;if(f.contains(Flags.Flag.DRAFT))b|=DRAFT;if(f.contains("$Forwarded"))b|=FORWARDED;return b;}
  static String decode(String s){if(s==null)return "";try{return MimeUtility.decodeText(MimeUtility.unfold(s)).trim();}catch(Exception e){return s.trim();}}
  static String clean(String s){return s==null?"":s.trim();}
  static String lower(String s){return s==null?"":s.trim().toLowerCase(Locale.US);}
  static String personal(InternetAddress a){String p=a.getPersonal();if(p==null)return "";p=p.trim();if(p.length()>1&&p.startsWith("\"")&&p.endsWith("\""))p=p.substring(1,p.length()-1);return p.equalsIgnoreCase(a.getAddress())?"":p;}
  static String join(InternetAddress[] a){if(a==null)return "";StringBuilder s=new StringBuilder();for(InternetAddress x:a){if(x.getAddress()==null)continue;if(s.length()>0)s.append(", ");s.append(x.toUnicodeString());}return s.toString();}
  static String hv(InternetHeaders h,String name){String v=h.getHeader(name,", ");return v==null?"":MimeUtility.unfold(v).trim();}

  // ------------------------------------------------------------------------------------------------------------
  // Search on the server: matches From, Subject or body; headers only, newest 60.
  void search(String folder,String query,Done<ArrayList<Msg>> done){
    if(credentials(app)==null||query.trim().length()<2){done.done(new ArrayList<>(),null);return;}
    net.execute(()->{ArrayList<Msg> out=null;String err=null;
      try{out=withImap(i->{IMAPFolder f=i.open(folder,Folder.READ_ONLY);long validity=f.getUIDValidity();String q=query.trim();
        Message[] hits=f.search(new OrTerm(new SearchTerm[]{new FromStringTerm(q),new SubjectTerm(q),new BodyTerm(q)}));
        if(hits.length==0)return new ArrayList<Msg>();
        int from=Math.max(0,hits.length-60);StringBuilder set=new StringBuilder();for(int k=from;k<hits.length;k++){if(set.length()>0)set.append(',');set.append(hits[k].getMessageNumber());}
        ArrayList<Msg> r=fetch(f,folder,validity,"FETCH "+set);previews(f,r);return r;});}
      catch(Exception e){err=describe(e);}
      ArrayList<Msg> fo=out;String fe=err;main.post(()->{if(fo!=null)sort(fo);done.done(fo==null?new ArrayList<>():fo,fe);});idleClose();});
  }

  // ------------------------------------------------------------------------------------------------------------
  // Actions. The model changes at once; the server catches up through a persistent queue that survives offline use.
  void setFlag(List<Msg> msgs,int flag,boolean on){
    if(msgs.isEmpty())return;HashMap<String,ArrayList<Long>> byFolder=new HashMap<>();
    for(Msg m:msgs){int before=m.flags;m.flags=on?m.flags|flag:m.flags&~flag;if(before==m.flags)continue;pendingKeys.add(m.key());
      for(ArrayList<Msg> l:lists.values())for(Msg o:l)if(o!=m&&o.folder.equals(m.folder)&&o.uid==m.uid)o.flags=m.flags;
      ArrayList<Long> u=byFolder.get(m.folder+"\n"+m.validity);if(u==null){u=new ArrayList<>();byFolder.put(m.folder+"\n"+m.validity,u);}u.add(m.uid);
      if(flag==SEEN){Box b=boxes.get(m.folder);if(b!=null&&b.unread>=0)b.unread=Math.max(0,b.unread+(on?-1:1));}}
    if(byFolder.isEmpty())return;
    String op=(on?"+":"-")+flag;
    for(Map.Entry<String,ArrayList<Long>> e:byFolder.entrySet()){String[] fv=e.getKey().split("\n");queue(op,fv[0],Long.parseLong(fv[1]),e.getValue(),null,msgs);}
    notifyAll("*");
  }
  /** Moves to a role's folder (archive, trash, junk, inbox) or a named folder. From Trash, "trash" deletes for good. */
  void move(List<Msg> msgs,String destRoleOrFolder){
    if(msgs.isEmpty())return;String dest=isRole(destRoleOrFolder)?folder(destRoleOrFolder):destRoleOrFolder;
    HashMap<String,ArrayList<Long>> byFolder=new HashMap<>();HashSet<String> keys=new HashSet<>();
    for(Msg m:msgs){if(m.folder.equals(dest))continue;keys.add(m.key());pendingKeys.add(m.key());ArrayList<Long> u=byFolder.get(m.folder+"\n"+m.validity);if(u==null){u=new ArrayList<>();byFolder.put(m.folder+"\n"+m.validity,u);}u.add(m.uid);
      if(!m.seen()){Box b=boxes.get(m.folder);if(b!=null&&b.unread>0)b.unread--;}}
    for(ArrayList<Msg> l:lists.values())for(Iterator<Msg> it=l.iterator();it.hasNext();)if(keys.contains(it.next().key()))it.remove();
    for(Map.Entry<String,ArrayList<Long>> e:byFolder.entrySet()){String[] fv=e.getKey().split("\n");boolean purge=TRASH.equals(role(fv[0]))&&TRASH.equals(role(dest));
      queue(purge?"purge":"move",fv[0],Long.parseLong(fv[1]),e.getValue(),dest,msgs);}
    notifyAll("*");
  }
  void deleteForever(List<Msg> msgs){HashSet<String> keys=new HashSet<>();HashMap<String,ArrayList<Long>> byFolder=new HashMap<>();
    for(Msg m:msgs){keys.add(m.key());ArrayList<Long> u=byFolder.get(m.folder+"\n"+m.validity);if(u==null){u=new ArrayList<>();byFolder.put(m.folder+"\n"+m.validity,u);}u.add(m.uid);}
    for(ArrayList<Msg> l:lists.values())for(Iterator<Msg> it=l.iterator();it.hasNext();)if(keys.contains(it.next().key()))it.remove();
    for(Map.Entry<String,ArrayList<Long>> e:byFolder.entrySet()){String[] fv=e.getKey().split("\n");queue("purge",fv[0],Long.parseLong(fv[1]),e.getValue(),null,msgs);}notifyAll("*");}
  boolean isRole(String s){return s.equals(INBOX)||s.equals(DRAFTS)||s.equals(SENT)||s.equals(JUNK)||s.equals(TRASH)||s.equals(ARCHIVE);}

  private void queue(String op,String folder,long validity,ArrayList<Long> uids,String arg,List<Msg> msgs){
    StringBuilder set=new StringBuilder();for(Long u:uids){if(set.length()>0)set.append(',');set.append(u);}
    String s=set.toString();ArrayList<String> keys=new ArrayList<>();for(Long u:uids)keys.add(folder+"\n"+u);
    HashMap<Long,Integer> newFlags=new HashMap<>();for(Msg m:msgs)if(m.folder.equals(folder))newFlags.put(m.uid,m.flags);
    Future<?> written=io.submit(()->{try{SQLiteDatabase d=db(app);d.beginTransaction();try{
      ContentValues v=new ContentValues();v.put("op",op);v.put("folder",folder);v.put("validity",validity);v.put("uids",s);v.put("arg",arg);d.insert("pending",null,v);
      if(op.equals("move")||op.equals("purge")){for(Long u:uids){d.delete("msg","folder=? AND uid=?",new String[]{folder,String.valueOf(u)});d.delete("body","folder=? AND uid=?",new String[]{folder,String.valueOf(u)});}}
      else for(Long u:uids){Integer f=newFlags.get(u);if(f==null)continue;ContentValues fv=new ContentValues();fv.put("flags",f);d.update("msg",fv,"folder=? AND uid=?",new String[]{folder,String.valueOf(u)});}
      d.setTransactionSuccessful();}finally{d.endTransaction();}}catch(Exception ignored){}});
    net.execute(()->{try{written.get(5,TimeUnit.SECONDS);}catch(Exception ignored){}boolean ok=false;try{ok=flushPending();}catch(Exception ignored){}
      boolean fok=ok;main.post(()->{for(String k:keys)pendingKeys.remove(k);if(!fok)notifyAll("*");});idleClose();});
  }

  void flushLater(){if(credentials(app)!=null)net.execute(()->{flushPending();idleClose();});}
  /** Replays queued actions in order. Returns false if the server could not be reached (they stay queued). */
  boolean flushPending(){
    if(credentials(app)==null||!online())return false;
    ArrayList<Object[]> ops=new ArrayList<>();
    try(Cursor q=db(app).rawQuery("SELECT id,op,folder,validity,uids,arg FROM pending ORDER BY id",null)){while(q.moveToNext())ops.add(new Object[]{q.getLong(0),q.getString(1),q.getString(2),q.getLong(3),q.getString(4),q.isNull(5)?null:q.getString(5)});}catch(Exception e){return false;}
    if(ops.isEmpty())return true;
    try{withImap(i->{
      for(Object[] o:ops){long id=(Long)o[0];String op=(String)o[1],folder=(String)o[2],arg=(String)o[5];long validity=(Long)o[3];
        try{IMAPFolder f=i.open(folder,Folder.READ_WRITE);
          if(f.getUIDValidity()==validity){
            String[] parts=((String)o[4]).split(",");long[] uids=new long[parts.length];for(int k=0;k<parts.length;k++)uids[k]=Long.parseLong(parts[k].trim());
            ArrayList<Message> found=new ArrayList<>();for(Message m:f.getMessagesByUID(uids))if(m!=null)found.add(m);Message[] ms=found.toArray(new Message[0]);
            if(ms.length>0){
              if(op.equals("move")){IMAPFolder dest=(IMAPFolder)i.store().getFolder(arg);if(!dest.exists())dest.create(Folder.HOLDS_MESSAGES);
                if(i.store.hasCapability("MOVE"))f.moveMessages(ms,dest);else{f.copyMessages(ms,dest);f.setFlags(ms,new Flags(Flags.Flag.DELETED),true);if(i.store.hasCapability("UIDPLUS"))f.expunge(ms);else f.expunge();}}
              else if(op.equals("purge")){f.setFlags(ms,new Flags(Flags.Flag.DELETED),true);if(i.store.hasCapability("UIDPLUS"))f.expunge(ms);else f.expunge();}
              else{boolean on=op.charAt(0)=='+';int bit=Integer.parseInt(op.substring(1));Flags fl=new Flags();
                if(bit==SEEN)fl.add(Flags.Flag.SEEN);else if(bit==FLAGGED)fl.add(Flags.Flag.FLAGGED);else if(bit==ANSWERED)fl.add(Flags.Flag.ANSWERED);else if(bit==FORWARDED)fl.add("$Forwarded");
                f.setFlags(ms,fl,on);}
            }
          }
          db(app).delete("pending","id=?",new String[]{String.valueOf(id)});
        }catch(FolderNotFoundException e){db(app).delete("pending","id=?",new String[]{String.valueOf(id)});}
        catch(MessagingException e){if(e instanceof FolderClosedException||e instanceof StoreClosedException||e.getNextException() instanceof IOException)throw e;
          // A server refusal (not a dropped connection) won't succeed on retry: drop it so the queue never jams.
          db(app).delete("pending","id=?",new String[]{String.valueOf(id)});}
      }return null;});return true;}catch(Exception e){return false;}
  }

  // ------------------------------------------------------------------------------------------------------------
  // Bodies
  void body(Msg msg,Done<Body> done){
    String folder=msg.folder;long uid=msg.uid,validity=msg.validity;
    io.execute(()->{Body cached=null;
      try(Cursor q=db(app).rawQuery("SELECT html,plain,atts,validity,remote,simple,text FROM body WHERE folder=? AND uid=?",new String[]{folder,String.valueOf(uid)})){
        if(q.moveToFirst()&&q.getLong(3)==validity){cached=new Body();cached.html=q.getString(0);cached.plain=q.getInt(1)!=0;cached.remote=q.getInt(4)!=0;cached.simple=q.getInt(5)!=0;cached.text=q.isNull(6)?"":q.getString(6);JSONArray a=new JSONArray(q.getString(2));for(int k=0;k<a.length();k++){JSONObject o=a.getJSONObject(k);Att t=new Att();t.name=o.optString("name");t.mime=o.optString("mime");t.path=o.optString("path");t.size=o.optLong("size");cached.atts.add(t);}}
      }catch(Exception ignored){}
      if(cached!=null){Body c=cached;main.post(()->done.done(c,null));return;}
      net.execute(()->{Body b=null;String err=null;
        try{b=withImap(i->{IMAPFolder f=i.open(folder,Folder.READ_ONLY);if(f.getUIDValidity()!=validity)throw new FolderNotFoundException();Message m=f.getMessageByUID(uid);if(m==null)throw new MessageRemovedException();return parse(m);});
          Body fb=b;io.execute(()->saveBody(folder,uid,validity,fb));}
        catch(MessageRemovedException|FolderNotFoundException e){err="This message is no longer on the server.";}
        catch(Exception e){err=describe(e);}
        Body ob=b;String oe=err;main.post(()->done.done(ob,oe));idleClose();});
    });
  }
  private void saveBody(String folder,long uid,long validity,Body b){
    try{JSONArray a=new JSONArray();for(Att t:b.atts)a.put(new JSONObject().put("name",t.name).put("mime",t.mime).put("path",t.path).put("size",t.size));
      ContentValues v=new ContentValues();v.put("folder",folder);v.put("uid",uid);v.put("validity",validity);v.put("html",b.html);v.put("plain",b.plain?1:0);v.put("atts",a.toString());v.put("remote",b.remote?1:0);v.put("simple",b.simple?1:0);v.put("text",b.text);v.put("at",System.currentTimeMillis());
      SQLiteDatabase d=db(app);d.insertWithOnConflict("body",null,v,SQLiteDatabase.CONFLICT_REPLACE);
      d.execSQL("DELETE FROM body WHERE rowid NOT IN (SELECT rowid FROM body ORDER BY at DESC LIMIT 300)");
    }catch(Exception ignored){}
  }

  static final int MAX_TEXT=1_500_000,MAX_INLINE=2_000_000,MAX_INLINE_TOTAL=8_000_000;
  static Body parse(Message m)throws Exception{
    Body b=new Body();StringBuilder html=new StringBuilder();HashMap<String,String> cids=new HashMap<>();boolean[] anyHtml={false};
    walk(m,"",b,html,cids,anyHtml,0,new int[]{0});
    String h=html.toString();
    for(Map.Entry<String,String> e:cids.entrySet())h=h.replace("cid:"+e.getKey(),e.getValue());
    h=h.replaceAll("(?is)<script\\b[^>]*>.*?</script\\s*>","").replaceAll("(?is)<(iframe|object|embed|frameset)\\b[^>]*>.*?</\\1\\s*>","").replaceAll("(?is)<(iframe|object|embed|frame|base)\\b[^>]*>","").replaceAll("(?is)<meta[^>]+http-equiv[^>]*>","");
    b.html=h;b.plain=!anyHtml[0];
    b.remote=java.util.regex.Pattern.compile("(?is)(src|background|href)\\s*=\\s*[\"']?\\s*https?:|url\\(\\s*[\"']?\\s*https?:|@import").matcher(h.replaceAll("(?is)<a\\s[^>]*>","<a>")).find();
    String lower=h.toLowerCase(Locale.US);
    b.simple=b.plain||(!lower.contains("bgcolor")&&!java.util.regex.Pattern.compile("background(-color)?\\s*:\\s*(#(?!fff\\b|ffffff\\b)|rgb|[a-z])").matcher(lower.replace("background-color: transparent","").replace("background-color:transparent","")).find()&&count(lower,"<table")<4&&count(lower,"<img")<4);
    b.text=strip(h);if(b.text.length()>60000)b.text=b.text.substring(0,60000);
    return b;
  }
  static int count(String s,String needle){int n=0,i=0;while((i=s.indexOf(needle,i))>=0){n++;i+=needle.length();}return n;}
  private static void walk(Part p,String path,Body b,StringBuilder html,HashMap<String,String> cids,boolean[] anyHtml,int depth,int[] inline)throws Exception{
    if(depth>10)return;
    String disp=p.getDisposition();String name=null;try{name=p.getFileName();if(name!=null)name=MimeUtility.decodeText(name);}catch(Exception ignored){}
    boolean attachment=Part.ATTACHMENT.equalsIgnoreCase(disp);
    if(p.isMimeType("multipart/alternative")){
      Multipart mp=(Multipart)p.getContent();int best=-1;
      for(int k=0;k<mp.getCount();k++){BodyPart c=mp.getBodyPart(k);if(c.isMimeType("text/plain")){if(best<0)best=k;}else if(c.isMimeType("text/html")||c.isMimeType("multipart/*"))best=k;}
      if(best>=0)walk(mp.getBodyPart(best),path.isEmpty()?String.valueOf(best):path+"."+best,b,html,cids,anyHtml,depth+1,inline);
      for(int k=0;k<mp.getCount();k++)if(k!=best){BodyPart c=mp.getBodyPart(k);if(!c.isMimeType("text/*")&&!c.isMimeType("multipart/*"))walk(c,path.isEmpty()?String.valueOf(k):path+"."+k,b,html,cids,anyHtml,depth+1,inline);}
      return;
    }
    if(p.isMimeType("multipart/*")){Multipart mp=(Multipart)p.getContent();for(int k=0;k<mp.getCount();k++)walk(mp.getBodyPart(k),path.isEmpty()?String.valueOf(k):path+"."+k,b,html,cids,anyHtml,depth+1,inline);return;}
    if(!attachment&&(p.isMimeType("text/html")||p.isMimeType("text/plain"))&&(name==null||!Part.ATTACHMENT.equalsIgnoreCase(disp))){
      String text=readText(p);if(html.length()>MAX_TEXT)return;
      if(p.isMimeType("text/html")){anyHtml[0]=true;html.append(text);}else html.append(plainToHtml(text));
      return;
    }
    String cid=null;if(p instanceof MimePart){String[] ids=((MimePart)p).getHeader("Content-ID");if(ids!=null&&ids.length>0)cid=ids[0].replaceAll("[<>\\s]","");}
    if(cid!=null&&p.isMimeType("image/*")&&!attachment&&inline[0]<MAX_INLINE_TOTAL){
      byte[] data=readBytes(p,MAX_INLINE);if(data!=null){inline[0]+=data.length;String mime=new ContentType(p.getContentType()).getBaseType().toLowerCase(Locale.US);
        if(mime.matches("image/(png|jpe?g|gif|webp|bmp|svg\\+xml)")){cids.put(cid,"data:"+mime+";base64,"+android.util.Base64.encodeToString(data,android.util.Base64.NO_WRAP));if(name==null)return;}}
    }
    Att a=new Att();a.name=safeName(name==null?(p.isMimeType("message/rfc822")?"Forwarded Message.eml":"Attachment"):name);
    try{a.mime=new ContentType(p.getContentType()).getBaseType().toLowerCase(Locale.US);}catch(Exception e){a.mime="application/octet-stream";}
    int size=p.getSize();a.size=size<0?0:(long)(size*("base64".equalsIgnoreCase(encoding(p))?0.74:1));a.path=path.isEmpty()?"0":path;b.atts.add(a);
  }
  static String encoding(Part p){try{return p instanceof MimePart?((MimePart)p).getEncoding():null;}catch(Exception e){return null;}}
  static String safeName(String n){String s=n.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]","_").trim();if(s.startsWith("."))s="_"+s;return s.isEmpty()?"Attachment":s.length()>120?s.substring(s.length()-120):s;}
  static String readText(Part p)throws Exception{
    ByteArrayOutputStream out=new ByteArrayOutputStream();try(InputStream in=p.getInputStream()){byte[] buf=new byte[8192];int n;while((n=in.read(buf))>0){out.write(buf,0,n);if(out.size()>MAX_TEXT)break;}}
    String cs=null;try{cs=new ContentType(p.getContentType()).getParameter("charset");}catch(Exception ignored){}
    return string(out.toByteArray(),cs);
  }
  static byte[] readBytes(Part p,int max){try(InputStream in=p.getInputStream()){ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buf=new byte[16384];int n;while((n=in.read(buf))>0){out.write(buf,0,n);if(out.size()>max)return null;}return out.toByteArray();}catch(Exception e){return null;}}
  static String esc(String s){StringBuilder b=new StringBuilder(s.length()+16);for(int k=0;k<s.length();k++){char c=s.charAt(k);switch(c){case '<':b.append("&lt;");break;case '>':b.append("&gt;");break;case '&':b.append("&amp;");break;case '"':b.append("&quot;");break;default:b.append(c);}}return b.toString();}
  static final java.util.regex.Pattern URL=java.util.regex.Pattern.compile("(https?://[^\\s<>\"]+[^\\s<>\".,;:!?)\\]'])|([A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,})");
  /** Plain text as HTML: escaped, links made tappable, quoted lines as iPhone's blue bars. */
  static String plainToHtml(String text){
    StringBuilder out=new StringBuilder("<div class=\"plain\">");int depth=0;
    for(String line:text.replace("\r\n","\n").split("\n",-1)){int q=0;String l=line;while(l.startsWith(">")){q++;l=l.substring(1);if(l.startsWith(" "))l=l.substring(1);}
      while(depth<q){out.append("<blockquote type=\"cite\">");depth++;}while(depth>q){out.append("</blockquote>");depth--;}
      java.util.regex.Matcher m=URL.matcher(l);int last=0;StringBuilder ln=new StringBuilder();
      while(m.find()){ln.append(esc(l.substring(last,m.start())));String u=m.group();String href=m.group(1)!=null?u:"mailto:"+u;ln.append("<a href=\"").append(esc(href)).append("\">").append(esc(u)).append("</a>");last=m.end();}
      ln.append(esc(l.substring(last)));out.append(ln).append("<br>");}
    while(depth-->0)out.append("</blockquote>");
    return out.append("</div>").toString();
  }

  /** Downloads one attachment to private cache storage and returns the file. */
  void attachment(Msg msg,Att att,Done<File> done){
    net.execute(()->{File out=null;String err=null;
      try{out=withImap(i->{IMAPFolder f=i.open(msg.folder,Folder.READ_ONLY);if(f.getUIDValidity()!=msg.validity)throw new MessageRemovedException();Message m=f.getMessageByUID(msg.uid);if(m==null)throw new MessageRemovedException();
        Part p=m;for(String idx:att.path.split("\\.")){if(!p.isMimeType("multipart/*"))break;Multipart mp=(Multipart)p.getContent();int k=Integer.parseInt(idx);if(k>=mp.getCount())throw new IOException("missing");p=mp.getBodyPart(k);}
        File dir=new File(app.getCacheDir(),"mail-files/"+UUID.randomUUID());if(!dir.mkdirs())throw new IOException("storage");File file=new File(dir,safeName(att.name));
        try(InputStream in=p.isMimeType("message/rfc822")&&p.getContent() instanceof Message?rfc822((Message)p.getContent()):p.getInputStream();OutputStream os=new FileOutputStream(file)){byte[] buf=new byte[32768];int n;long total=0;while((n=in.read(buf))>0){os.write(buf,0,n);total+=n;if(total>200_000_000L)throw new IOException("too large");}}
        return file;});}
      catch(Exception e){err=e instanceof MessageRemovedException?"This message is no longer on the server.":describe(e);}
      File fo=out;String fe=err;main.post(()->done.done(fo,fe));idleClose();});
  }
  static InputStream rfc822(Message m)throws Exception{ByteArrayOutputStream b=new ByteArrayOutputStream();m.writeTo(b);return new ByteArrayInputStream(b.toByteArray());}

  // ------------------------------------------------------------------------------------------------------------
  // Sending and drafts
  static final class Draft {
    String from="",to="",cc="",bcc="",subject="",body="";String inReplyTo="",references="";
    Msg replyOf,forwardOf,replacesDraft;boolean forwardAttachments=true;
    ArrayList<android.net.Uri> files=new ArrayList<>();ArrayList<String> fileNames=new ArrayList<>();
  }
  static Properties smtpProps(){
    Properties p=new Properties();
    p.setProperty("mail.smtp.host",HOST_SMTP);p.setProperty("mail.smtp.port","587");p.setProperty("mail.smtp.auth","true");
    p.setProperty("mail.smtp.starttls.enable","true");p.setProperty("mail.smtp.starttls.required","true");
    p.setProperty("mail.smtp.ssl.checkserveridentity","true");p.setProperty("mail.smtp.ssl.protocols","TLSv1.2 TLSv1.3");
    p.setProperty("mail.smtp.connectiontimeout","15000");p.setProperty("mail.smtp.timeout","30000");p.setProperty("mail.smtp.writetimeout","60000");
    return p;
  }
  MimeMessage build(Session s,Draft d)throws Exception{
    MimeMessage m=new MimeMessage(s);
    m.setFrom(new InternetAddress(d.from.isEmpty()?address():d.from,true));
    if(!d.to.trim().isEmpty())m.setRecipients(Message.RecipientType.TO,InternetAddress.parse(d.to,false));
    if(!d.cc.trim().isEmpty())m.setRecipients(Message.RecipientType.CC,InternetAddress.parse(d.cc,false));
    if(!d.bcc.trim().isEmpty())m.setRecipients(Message.RecipientType.BCC,InternetAddress.parse(d.bcc,false));
    m.setSubject(d.subject,"UTF-8");m.setSentDate(new Date());
    if(!d.inReplyTo.isEmpty())m.setHeader("In-Reply-To",d.inReplyTo);
    if(!d.references.isEmpty())m.setHeader("References",MimeUtility.fold(12,d.references));
    m.setHeader("X-Mailer","Glint Mail");
    MimeBodyPart text=new MimeBodyPart();text.setText(d.body,"UTF-8","plain");
    boolean extras=!d.files.isEmpty()||(d.forwardOf!=null&&d.forwardAttachments);
    if(!extras){m.setText(d.body,"UTF-8","plain");return m;}
    MimeMultipart mixed=new MimeMultipart("mixed");mixed.addBodyPart(text);
    for(int k=0;k<d.files.size();k++){android.net.Uri u=d.files.get(k);byte[] data;try(InputStream in=app.getContentResolver().openInputStream(u)){ByteArrayOutputStream b=new ByteArrayOutputStream();byte[] buf=new byte[32768];int n;while((n=in.read(buf))>0){b.write(buf,0,n);if(b.size()>25_000_000)throw new IOException("Attachments are limited to 25 MB.");}data=b.toByteArray();}
      String type=app.getContentResolver().getType(u);MimeBodyPart part=new MimeBodyPart();part.setDataHandler(new javax.activation.DataHandler(new javax.mail.util.ByteArrayDataSource(data,type==null?"application/octet-stream":type)));part.setFileName(MimeUtility.encodeText(d.fileNames.get(k),"UTF-8",null));part.setDisposition(Part.ATTACHMENT);mixed.addBodyPart(part);}
    m.setContent(mixed);return m;
  }
  /** Sends through iCloud SMTP, then files a copy in Sent and marks the original answered. */
  void send(Draft d,Done<Boolean> done){
    String[] cr=credentials(app);if(cr==null){done.done(false,"Sign in to iCloud Mail first.");return;}
    sending++;notifyAll("*");
    net.execute(()->{String err=null;
      try{
        Session s=Session.getInstance(smtpProps());s.setDebug(false);MimeMessage m=build(s,d);
        if(d.forwardOf!=null&&d.forwardAttachments)attachForwarded(m,d);
        m.saveChanges();
        Transport t=s.getTransport("smtp");
        try{t.connect(HOST_SMTP,587,cr[0].contains("@")?cr[0]:cr[0]+"@icloud.com",cr[1]);t.sendMessage(m,m.getAllRecipients());}finally{try{t.close();}catch(Exception ignored){}}
        try{withImap(i->{IMAPFolder sent=(IMAPFolder)i.store().getFolder(folder(SENT));if(!sent.exists())sent.create(Folder.HOLDS_MESSAGES);m.setFlag(Flags.Flag.SEEN,true);sent.appendMessages(new Message[]{m});
          if(d.replacesDraft!=null)purgeOne(i,d.replacesDraft);return null;});}catch(Exception ignored){}
      }catch(Exception e){err=e instanceof IOException&&e.getMessage()!=null&&e.getMessage().startsWith("Attach")?e.getMessage():describe(e);}
      String fe=err;
      main.post(()->{sending--;
        if(fe==null){if(d.replyOf!=null)setFlag(Collections.singletonList(d.replyOf),ANSWERED,true);if(d.forwardOf!=null)setFlag(Collections.singletonList(d.forwardOf),FORWARDED,true);
          if(d.replacesDraft!=null){for(ArrayList<Msg> l:lists.values())l.remove(d.replacesDraft);}}
        notifyAll("*");done.done(fe==null,fe);});
      idleClose();});
  }
  private void attachForwarded(MimeMessage out,Draft d)throws Exception{
    Msg src=d.forwardOf;Object content=out.getContent();if(!(content instanceof MimeMultipart))return;MimeMultipart mixed=(MimeMultipart)content;
    withImap(i->{IMAPFolder f=i.open(src.folder,Folder.READ_ONLY);if(f.getUIDValidity()!=src.validity)return null;Message m=f.getMessageByUID(src.uid);if(m==null)return null;Body b=parse(m);
      for(Att a:b.atts){Part p=m;for(String idx:a.path.split("\\.")){if(!p.isMimeType("multipart/*"))break;Multipart mp=(Multipart)p.getContent();int k=Integer.parseInt(idx);if(k>=mp.getCount()){p=null;break;}p=mp.getBodyPart(k);}
        if(p==null)continue;byte[] data=readBytes(p,25_000_000);if(data==null)continue;MimeBodyPart part=new MimeBodyPart();part.setDataHandler(new javax.activation.DataHandler(new javax.mail.util.ByteArrayDataSource(data,a.mime)));part.setFileName(MimeUtility.encodeText(a.name,"UTF-8",null));part.setDisposition(Part.ATTACHMENT);mixed.addBodyPart(part);}
      return null;});
    out.setContent(mixed);
  }
  private void purgeOne(Imap i,Msg m)throws MessagingException{IMAPFolder f=i.open(m.folder,Folder.READ_WRITE);if(f.getUIDValidity()!=m.validity)return;Message x=f.getMessageByUID(m.uid);if(x==null)return;f.setFlags(new Message[]{x},new Flags(Flags.Flag.DELETED),true);if(i.store.hasCapability("UIDPLUS"))f.expunge(new Message[]{x});else f.expunge();
    try{db(app).delete("msg","folder=? AND uid=?",new String[]{m.folder,String.valueOf(m.uid)});}catch(Exception ignored){}}
  /** Saves to Drafts with IMAP APPEND, replacing the draft it was opened from. */
  void saveDraft(Draft d,Done<Boolean> done){
    if(credentials(app)==null){done.done(false,"Sign in first.");return;}
    net.execute(()->{String err=null;
      try{Session s=Session.getInstance(smtpProps());MimeMessage m=build(s,d);m.saveChanges();m.setFlag(Flags.Flag.DRAFT,true);m.setFlag(Flags.Flag.SEEN,true);
        withImap(i->{IMAPFolder f=(IMAPFolder)i.store().getFolder(folder(DRAFTS));if(!f.exists())f.create(Folder.HOLDS_MESSAGES);f.appendMessages(new Message[]{m});if(d.replacesDraft!=null)purgeOne(i,d.replacesDraft);return null;});}
      catch(Exception e){err=describe(e);}
      String fe=err;main.post(()->{if(fe==null&&d.replacesDraft!=null)for(ArrayList<Msg> l:lists.values())l.remove(d.replacesDraft);notifyAll("*");done.done(fe==null,fe);refresh(folder(DRAFTS),null);});idleClose();});
  }

  // ------------------------------------------------------------------------------------------------------------
  // Senders: VIP and category overrides (local only)
  boolean isVip(String addr){return vip.contains(lower(addr));}
  void setVip(String addr,boolean on){String a=lower(addr);if(on)vip.add(a);else vip.remove(a);writeSender(a);notifyAll("*");}
  void setCategory(String key,int cat){overrides.put(key,cat);for(ArrayList<Msg> l:lists.values())for(Msg m:l)m.category=-1;writeSender(key);notifyAll("*");}
  private void writeSender(String a){boolean v=vip.contains(a);Integer c=overrides.get(a);io.execute(()->{try{ContentValues cv=new ContentValues();cv.put("addr",a);cv.put("vip",v?1:0);if(c!=null)cv.put("cat",c);else cv.putNull("cat");db(app).insertWithOnConflict("sender",null,cv,SQLiteDatabase.CONFLICT_REPLACE);}catch(Exception ignored){}});}

  /** Addresses the user has corresponded with, for recipient suggestions. */
  ArrayList<String[]> contacts(){
    LinkedHashMap<String,String> seen=new LinkedHashMap<>();
    ArrayList<Msg> sent=lists.get(folder(SENT));if(sent!=null)for(Msg m:sent)for(String[] a:addresses(m.to+", "+m.cc))if(!seen.containsKey(a[1]))seen.put(a[1],a[0]);
    for(ArrayList<Msg> l:lists.values())for(Msg m:l)if(!m.fromAddr.isEmpty()&&!seen.containsKey(m.fromAddr)&&m.unsub.isEmpty())seen.put(m.fromAddr,m.fromName);
    ArrayList<String[]> out=new ArrayList<>();for(Map.Entry<String,String> e:seen.entrySet())out.add(new String[]{e.getValue(),e.getKey()});return out;
  }
  static ArrayList<String[]> addresses(String list){ArrayList<String[]> out=new ArrayList<>();if(list==null||list.trim().isEmpty())return out;
    try{for(InternetAddress a:InternetAddress.parse(list,false)){if(a.getAddress()==null)continue;out.add(new String[]{personal(a),lower(a.getAddress())});}}catch(Exception ignored){}return out;}

  // ------------------------------------------------------------------------------------------------------------
  // IMAP connection, owned by the network thread
  static final class Imap {
    final String user,pass;IMAPStore store;IMAPFolder folder;int mode;
    Imap(String u,String p){user=u;pass=p;}
    static Properties props(){
      Properties p=new Properties();
      p.setProperty("mail.imaps.ssl.checkserveridentity","true");
      p.setProperty("mail.imaps.connectiontimeout","12000");p.setProperty("mail.imaps.timeout","20000");p.setProperty("mail.imaps.writetimeout","20000");
      p.setProperty("mail.imaps.peek","true");p.setProperty("mail.imaps.partialfetch","true");p.setProperty("mail.imaps.fetchsize","16384");
      p.setProperty("mail.imaps.ssl.protocols","TLSv1.2 TLSv1.3");
      p.setProperty("mail.imaps.connectionpool.debug","false");p.setProperty("mail.imaps.closefoldersonstorefailure","true");
      return p;
    }
    IMAPStore store()throws MessagingException{
      if(store==null||!store.isConnected()){close();Session s=Session.getInstance(props());s.setDebug(false);store=new IMAPSSLStore(s,null);store.connect(HOST_IMAP,993,user,pass);}
      return store;
    }
    IMAPFolder open(String name,int m)throws MessagingException{
      if(folder!=null&&folder.isOpen()&&folder.getFullName().equals(name)&&(mode==Folder.READ_WRITE||m==Folder.READ_ONLY)){try{folder.getMessageCount();return folder;}catch(MessagingException e){}}
      if(folder!=null){try{if(folder.isOpen())folder.close(false);}catch(Exception ignored){}folder=null;}
      IMAPFolder f=(IMAPFolder)store().getFolder(name);f.open(m);folder=f;mode=m;return f;
    }
    void close(){try{if(folder!=null&&folder.isOpen())folder.close(false);}catch(Exception ignored){}folder=null;try{if(store!=null)store.close();}catch(Exception ignored){}store=null;}
  }
  interface Op<T>{T run(Imap i)throws Exception;}
  /** Runs on the network thread; a dropped connection is reopened and the work retried once. */
  <T> T withImap(Op<T> op)throws Exception{
    String[] cr=credentials(app);if(cr==null)throw new AuthenticationFailedException("no credentials");
    if(imap==null||!imap.user.equals(cr[0])||!imap.pass.equals(cr[1])){if(imap!=null)imap.close();imap=new Imap(cr[0],cr[1]);}
    lastUse=System.currentTimeMillis();
    try{return op.run(imap);}
    catch(AuthenticationFailedException e){imap.close();throw e;}
    catch(MessagingException|IllegalStateException e){if(!connectionLost(e))throw e;imap.close();lastUse=System.currentTimeMillis();return op.run(imap);}
    finally{lastUse=System.currentTimeMillis();}
  }
  static boolean connectionLost(Exception e){
    if(e instanceof FolderClosedException||e instanceof StoreClosedException||e instanceof IllegalStateException)return true;
    Throwable t=e;while(t!=null){if(t instanceof IOException||t instanceof com.sun.mail.iap.ConnectionException)return true;t=t instanceof MessagingException?((MessagingException)t).getNextException():t.getCause();}
    String m=e.getMessage();return m!=null&&(m.contains("onnect")||m.contains("closed")||m.contains("BYE"));
  }
  private final Runnable closer=()->net.execute(()->{if(imap!=null&&System.currentTimeMillis()-lastUse>170_000L)imap.close();});
  private void idleClose(){main.removeCallbacks(closer);main.postDelayed(closer,180_000L);}
  void disconnectSoon(){main.removeCallbacks(closer);main.postDelayed(closer,180_000L);}

  // ------------------------------------------------------------------------------------------------------------
  // Cache
  private static SQLiteDatabase db;
  static synchronized SQLiteDatabase db(Context c){
    if(db!=null&&db.isOpen())return db;
    File f=new File(c.getNoBackupFilesDir(),"mail.db");
    SQLiteDatabase d=SQLiteDatabase.openOrCreateDatabase(f,null);
    try{d.enableWriteAheadLogging();}catch(Exception ignored){}
    int v=d.getVersion();
    if(v<1){
      d.execSQL("DROP TABLE IF EXISTS msg");d.execSQL("DROP TABLE IF EXISTS body");
      d.execSQL("CREATE TABLE msg(folder TEXT NOT NULL,uid INTEGER NOT NULL,validity INTEGER,mid TEXT,irt TEXT,refs TEXT,fname TEXT,faddr TEXT,rto TEXT,rcpt TEXT,cc TEXT,subject TEXT,preview TEXT,date INTEGER,flags INTEGER,attach INTEGER,unsub TEXT,listid TEXT,prec TEXT,auto TEXT,fid TEXT,size INTEGER,PRIMARY KEY(folder,uid))");
      d.execSQL("CREATE INDEX msg_date ON msg(folder,date)");
      d.execSQL("CREATE TABLE body(folder TEXT NOT NULL,uid INTEGER NOT NULL,validity INTEGER,html TEXT,plain INTEGER,atts TEXT,remote INTEGER,simple INTEGER,text TEXT,at INTEGER,PRIMARY KEY(folder,uid))");
      d.execSQL("CREATE TABLE IF NOT EXISTS folderstate(folder TEXT PRIMARY KEY,validity INTEGER)");
      d.execSQL("CREATE TABLE IF NOT EXISTS box(name TEXT PRIMARY KEY,role TEXT,unread INTEGER,total INTEGER,sort INTEGER)");
      d.execSQL("CREATE TABLE IF NOT EXISTS sender(addr TEXT PRIMARY KEY,vip INTEGER,cat INTEGER)");
      d.execSQL("CREATE TABLE IF NOT EXISTS pending(id INTEGER PRIMARY KEY AUTOINCREMENT,op TEXT,folder TEXT,validity INTEGER,uids TEXT,arg TEXT)");
      d.execSQL("CREATE TABLE IF NOT EXISTS notified(folder TEXT PRIMARY KEY,validity INTEGER,uid INTEGER)");
      d.setVersion(1);
    }
    db=d;return d;
  }
  static Msg read(Cursor q){Msg m=new Msg();
    m.folder=q.getString(q.getColumnIndexOrThrow("folder"));m.uid=q.getLong(q.getColumnIndexOrThrow("uid"));m.validity=q.getLong(q.getColumnIndexOrThrow("validity"));
    m.mid=s(q,"mid");m.irt=s(q,"irt");m.refs=s(q,"refs");m.fromName=s(q,"fname");m.fromAddr=s(q,"faddr");m.replyTo=s(q,"rto");m.to=s(q,"rcpt");m.cc=s(q,"cc");m.subject=s(q,"subject");m.preview=s(q,"preview");
    m.date=q.getLong(q.getColumnIndexOrThrow("date"));m.flags=q.getInt(q.getColumnIndexOrThrow("flags"));m.attach=q.getInt(q.getColumnIndexOrThrow("attach"))!=0;
    m.unsub=s(q,"unsub");m.listId=s(q,"listid");m.prec=s(q,"prec");m.auto=s(q,"auto");m.feedback=s(q,"fid");m.size=q.getInt(q.getColumnIndexOrThrow("size"));return m;}
  static String s(Cursor q,String c){int i=q.getColumnIndexOrThrow(c);return q.isNull(i)?"":q.getString(i);}
  static ContentValues values(Msg m){ContentValues v=new ContentValues();
    v.put("folder",m.folder);v.put("uid",m.uid);v.put("validity",m.validity);v.put("mid",m.mid);v.put("irt",m.irt);v.put("refs",m.refs);v.put("fname",m.fromName);v.put("faddr",m.fromAddr);v.put("rto",m.replyTo);v.put("rcpt",m.to);v.put("cc",m.cc);
    v.put("subject",m.subject);v.put("preview",m.preview);v.put("date",m.date);v.put("flags",m.flags);v.put("attach",m.attach?1:0);v.put("unsub",m.unsub);v.put("listid",m.listId);v.put("prec",m.prec);v.put("auto",m.auto);v.put("fid",m.feedback);v.put("size",m.size);return v;}

  // ------------------------------------------------------------------------------------------------------------
  /** Background check used by the notification job: new inbox mail since the last check, cached for instant opening. */
  static ArrayList<Msg> checkNew(Context c)throws Exception{
    MailStore s=get(c);
    Callable<ArrayList<Msg>> task=()->{
      ArrayList<Msg> fresh=new ArrayList<>();
      s.withImap(i->{
        SQLiteDatabase d=db(c);long lastUid=-1,lastValidity=-1;
        try(Cursor q=d.rawQuery("SELECT validity,uid FROM notified WHERE folder='INBOX'",null)){if(q.moveToFirst()){lastValidity=q.getLong(0);lastUid=q.getLong(1);}}
        Result r=s.sync(i,"INBOX",LIMIT);long max=lastUid;
        for(Msg m:r.added){if(lastValidity==r.validity&&m.uid>lastUid&&!m.seen())fresh.add(m);max=Math.max(max,m.uid);}
        try(Cursor q=d.rawQuery("SELECT MAX(uid) FROM msg WHERE folder='INBOX'",null)){if(q.moveToFirst())max=Math.max(max,q.getLong(0));}
        ContentValues v=new ContentValues();v.put("folder","INBOX");v.put("validity",r.validity);v.put("uid",Math.max(max,0));d.insertWithOnConflict("notified",null,v,SQLiteDatabase.CONFLICT_REPLACE);
        Result fr=r;s.main.post(()->{if(s.loaded.contains("INBOX"))s.apply(fr);s.notifyAll("INBOX");});
        return null;});
      return fresh;};
    Future<ArrayList<Msg>> f=s.net.submit(task);
    try{return f.get(90,TimeUnit.SECONDS);}finally{s.idleClose();}
  }
  /** Marks everything currently cached as already notified, so the first job run doesn't announce old mail. */
  void markNotifiedBaseline(){io.execute(()->{try{SQLiteDatabase d=db(app);long validity=-1,max=0;
    try(Cursor q=d.rawQuery("SELECT validity FROM folderstate WHERE folder='INBOX'",null)){if(q.moveToFirst())validity=q.getLong(0);}
    try(Cursor q=d.rawQuery("SELECT MAX(uid) FROM msg WHERE folder='INBOX'",null)){if(q.moveToFirst())max=q.getLong(0);}
    if(validity<0)return;ContentValues v=new ContentValues();v.put("folder","INBOX");v.put("validity",validity);v.put("uid",max);d.insertWithOnConflict("notified",null,v,SQLiteDatabase.CONFLICT_REPLACE);}catch(Exception ignored){}});}
}
