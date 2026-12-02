package dev.glint.launcher;

import android.accounts.Account;
import android.accounts.AccountManager;
import android.app.job.*;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.DeadObjectException;
import android.provider.CalendarContract;
import android.provider.CalendarContract.*;
import java.io.IOException;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/**
 * iCloud Calendar, built into Glint: one-way sync from iCloud (CalDAV) into Android's calendar provider, under
 * Glint's own "iCloud" account, so Home, StandBy, search and Samsung Calendar all see the same events.
 *
 * Safety rules, each from the design review:
 * - The Apple ID and app-specific password are typed by the owner on the phone and kept encrypted (SecretStore); they
 *   go only to iCloud hosts, over TLS. After iCloud rejects the password Glint stops sending it (one probe a day at most)
 *   until a new one is entered. When iCloud asks Glint to wait (429/503), it waits.
 * - Calendars are read-only on the phone. Rows another app edits or deletes are restored on the next sync.
 * - Only resources whose ETag changed are fetched (in batches of 50) and rewritten, each resource atomically. A resource
 *   the provider rejects is skipped and counted; it never blocks the rest. An empty or truncated listing never deletes.
 * - Moved instances become their own events and their original slots are excluded; invitations not yet answered are
 *   marked as invitations, without alerts.
 * Runs every 30 minutes (JobScheduler), when Home opens, when a calendar app asks for a refresh, and on demand.
 */
public class ICloudSync extends JobService {
  static final String TYPE="dev.glint.launcher.icloud";
  static final String PREFS="icloud_calendar",SECRET_USER="icloud_cal_user",SECRET_PASS="icloud_cal_password";
  static final String FORMAT="rose2";   // bump to rewrite every event after a mapping change
  static final int JOB=290101;
  static final long DAY=86400000L,PAST=60*DAY,FUTURE=400*DAY,FULL_EVERY=12*3600000L;
  static final int MAX_OPS=100,MAX_BYTES=256*1024;
  static final String[] CALENDAR_APPS={"com.samsung.android.calendar","com.google.android.calendar","org.fossify.calendar"};
  static final Object LOCK=new Object();
  /** All iCloud work runs here, never on Home's icon/app-list thread. */
  static final ExecutorService SYNC=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"Glint iCloud");t.setPriority(Thread.NORM_PRIORITY-1);return t;});
  static volatile boolean cancelled;

  static final class Result {
    boolean ok,auth,refused;long waitUntil;String message="";int calendars,events,changed,skipped;
    final List<String> failed=new ArrayList<>();
  }

  // ---------------- Status (nothing secret; excluded from backup) ----------------

  static SharedPreferences prefs(Context c){return c.getSharedPreferences(PREFS,0);}
  static boolean connected(Context c){return !prefs(c).getString("account","").isEmpty();}
  static String account(Context c){return prefs(c).getString("account","");}
  /** The Apple ID as the owner typed it (what iCloud is sent). */
  static String typed(Context c){String t=prefs(c).getString("typed","");return t.isEmpty()?account(c):t;}
  static long lastSync(Context c){return prefs(c).getLong("last_ok",0);}
  static boolean needsPassword(Context c){return prefs(c).getBoolean("auth_failed",false);}
  static String lastError(Context c){return prefs(c).getString("last_error","");}
  static long notBefore(Context c){return prefs(c).getLong("not_before",0);}
  /** [{name, color, readOnly}] of the synced calendars, for the sheet. */
  static JSONArray calendars(Context c){try{return new JSONArray(prefs(c).getString("calendars","[]"));}catch(JSONException e){return new JSONArray();}}

  // ---------------- Connect / disconnect (call on SYNC) ----------------

  /** Checks the sign-in with iCloud, then stores it and runs the first sync. */
  static Result connect(Context c,String typed,String pass){
    Result r=new Result();
    String user=typed==null?"":typed.trim();   // sent exactly as typed; only local keys are lower-cased
    String key=user.toLowerCase(Locale.ROOT);
    pass=pass==null?"":pass.replaceAll("\\s","");
    if(!user.contains("@")||pass.isEmpty()){r.message="Enter your Apple ID email and app-specific password.";return r;}
    CalDav dav=new CalDav(user,pass);CalDav.Account a;
    try{a=dav.discover();}
    catch(CalDav.AuthException e){r.auth=true;r.message="iCloud didn't accept that Apple ID and app-specific password.";return r;}
    catch(CalDav.Refused e){r.refused=true;r.message="iCloud refused the sign-in. Check that the Apple ID uses two-factor authentication.";return r;}
    catch(CalDav.RetryLater e){r.message="iCloud is busy. Try again in a few minutes.";return r;}
    catch(Exception e){r.message="Couldn't reach iCloud. Check your connection and try again.";return r;}
    synchronized(LOCK){
      cancelled=false;
      // One Glint iCloud account at a time: an earlier one (another Apple ID, or another spelling) goes, calendars and all.
      for(Account x:AccountManager.get(c).getAccountsByType(TYPE))if(!x.name.equals(key)){deleteCalendars(c,x.name,TYPE);removeAccount(c,x.name);}
      if(!ensureAccount(c,key)){r.message="Android didn't create the account. Try again.";return r;}
      try{SecretStore.save(c,SECRET_USER,user);SecretStore.save(c,SECRET_PASS,pass);}
      catch(Exception e){r.message="This phone couldn't store the password securely.";return r;}
      prefs(c).edit().putString("account",key).putString("typed",user).putBoolean("auth_failed",false).putLong("not_before",0).apply();
      try{r=run(c,dav,a,key,TYPE,true);}
      catch(Exception e){r=new Result();r.message="Connected. The first sync didn't finish; Glint will keep trying.";}
      record(c,r,a);
    }
    schedule(c,true);
    r.ok=true;return r;
  }

  /** Removes Glint's iCloud account(s) and calendars from this phone, and forgets the password. iCloud itself is untouched. */
  static void disconnect(Context c){
    cancelled=true;Http.cancelAll();   // stop a sync in flight so the lock frees quickly
    synchronized(LOCK){
      for(Account x:AccountManager.get(c).getAccountsByType(TYPE)){deleteCalendars(c,x.name,TYPE);removeAccount(c,x.name);}
      forget(c);
      cancelled=false;
    }
  }
  /** Drops the stored sign-in and status (also used when the account is removed in Settings). */
  static void forget(Context c){
    SecretStore.remove(c,SECRET_USER);SecretStore.remove(c,SECRET_PASS);
    prefs(c).edit().clear().apply();
    schedule(c,false);
  }

  /** A sync with the stored sign-in. Unchanged calendars cost one request each. */
  static Result syncNow(Context c,boolean force){
    Result r=new Result();
    if(!connected(c)){r.message="Not connected";return r;}
    long now=System.currentTimeMillis();
    SharedPreferences p=prefs(c);
    if(needsPassword(c)&&now-p.getLong("last_attempt",0)<DAY){r.auth=true;r.message="Glint needs a new app-specific password.";return r;}
    if(now<notBefore(c)){r.waitUntil=notBefore(c);r.message="iCloud asked Glint to wait until "+Today.clock(r.waitUntil)+".";return r;}
    synchronized(LOCK){
      cancelled=false;
      p.edit().putLong("last_attempt",now).apply();
      String key=account(c);
      if(!accountExists(c,key)){forget(c);r.message="The iCloud account was removed from this phone.";return r;}
      String user,pass;
      try{user=SecretStore.read(c,SECRET_USER);pass=SecretStore.read(c,SECRET_PASS);}catch(Exception e){user="";pass="";}
      if(user.isEmpty())user=key;
      if(pass.isEmpty()){r.auth=true;r.message="Glint needs your app-specific password again.";record(c,r,null);return r;}
      CalDav dav=new CalDav(user,pass);CalDav.Account a=null;
      try{a=dav.discover();r=run(c,dav,a,key,TYPE,force);}
      catch(CalDav.AuthException e){r=new Result();r.auth=true;r.message="iCloud stopped accepting the app-specific password. Make a new one and enter it.";}
      catch(CalDav.RetryLater e){r=new Result();r.waitUntil=System.currentTimeMillis()+e.seconds*1000;p.edit().putLong("not_before",r.waitUntil).apply();r.message="iCloud asked Glint to wait until "+Today.clock(r.waitUntil)+".";}
      catch(CalDav.Refused e){r=new Result();r.refused=true;r.message="iCloud refused access to your calendars.";}
      catch(SecurityException e){r=new Result();r.message="Glint no longer has calendar access.";}
      catch(OutOfMemoryError e){r=new Result();r.message="Your calendars were too large to sync in one go; Glint will try again.";}
      catch(Exception e){r=new Result();r.message=cancelled?"Sync stopped.":"Couldn't reach iCloud; Glint will try again.";}
      record(c,r,a);
      return r;
    }
  }

  /** Starts a background sync if one is due and allowed. */
  static void maybeSync(Context c,long minAgeMs){
    if(!connected(c))return;
    long now=System.currentTimeMillis(),last=prefs(c).getLong("last_attempt",0);
    if(now-last<minAgeMs||now<notBefore(c))return;
    if(needsPassword(c)&&now-last<DAY)return;
    Context app=c.getApplicationContext();
    try{SYNC.execute(()->syncNow(app,false));}catch(RejectedExecutionException ignored){}
  }

  static void record(Context c,Result r,CalDav.Account a){
    SharedPreferences.Editor e=prefs(c).edit();
    if(r.ok){
      String msg="";
      if(!r.failed.isEmpty())msg=String.join(", ",r.failed)+(r.failed.size()==1?" couldn't":" couldn't")+" sync this time.";
      if(r.skipped>0)msg=(msg.isEmpty()?"":msg+" ")+r.skipped+(r.skipped==1?" event couldn't":" events couldn't")+" be saved.";
      e.putLong("last_ok",System.currentTimeMillis()).putString("last_error",msg).putBoolean("auth_failed",false).putInt("events",r.events).putLong("not_before",0);
      if(a!=null){
        JSONArray list=new JSONArray();
        for(CalDav.Calendar cal:a.calendars)try{list.put(new JSONObject().put("name",cal.name).put("color",cal.color).put("readOnly",cal.readOnly));}catch(JSONException ignored){}
        e.putString("calendars",list.toString());
      }
    }else e.putString("last_error",r.message).putBoolean("auth_failed",r.auth);
    e.putLong("status_changed",System.currentTimeMillis());
    e.apply();
    if(r.auth)schedule(c,false);   // no background retries with a password iCloud rejected
  }

  // ---------------- The sync ----------------

  /** Mirrors the account's calendars and events into the provider. Also used by the on-device test with a mock server. */
  static Result run(Context c,CalDav dav,CalDav.Account a,String accountName,String accountType,boolean force)throws IOException{
    Result r=new Result();
    ContentProviderClient client=c.getContentResolver().acquireUnstableContentProviderClient(CalendarContract.AUTHORITY);
    if(client==null)throw new IOException("The calendar provider isn't available");
    try{
      ZoneId device=ZoneId.systemDefault();
      Map<String,LocalCal> local=new HashMap<>();
      try(Cursor q=client.query(Calendars.CONTENT_URI,new String[]{Calendars._ID,Calendars._SYNC_ID,Calendars.CAL_SYNC1,Calendars.CAL_SYNC2,Calendars.CAL_SYNC3,Calendars.CALENDAR_DISPLAY_NAME,Calendars.CAL_SYNC5},
          Calendars.ACCOUNT_NAME+"=? AND "+Calendars.ACCOUNT_TYPE+"=?",new String[]{accountName,accountType},null)){
        while(q!=null&&q.moveToNext()){
          LocalCal l=new LocalCal();l.id=q.getLong(0);l.ctag=str(q,2);try{l.full=Long.parseLong(str(q,3));}catch(Exception ignored){}
          l.color=str(q,4);l.name=str(q,5);l.empty=str(q,6);local.put(str(q,1),l);
        }
      }
      Set<String> seen=new HashSet<>();
      Uri cals=asSync(Calendars.CONTENT_URI,accountName,accountType);
      for(CalDav.Calendar cal:a.calendars){
        if(cancelled)throw new IOException("cancelled");
        seen.add(cal.key);
        LocalCal have=local.get(cal.key);long id;
        int color=cal.color!=0?cal.color:0xFF8E8E93;
        if(have==null){
          ContentValues v=new ContentValues();
          v.put(Calendars.ACCOUNT_NAME,accountName);v.put(Calendars.ACCOUNT_TYPE,accountType);
          v.put(Calendars.NAME,cal.key);v.put(Calendars._SYNC_ID,cal.key);
          v.put(Calendars.CALENDAR_DISPLAY_NAME,cal.name);v.put(Calendars.CALENDAR_COLOR,color);v.put(Calendars.CAL_SYNC3,String.valueOf(color));
          v.put(Calendars.OWNER_ACCOUNT,accountName);
          v.put(Calendars.CALENDAR_ACCESS_LEVEL,Calendars.CAL_ACCESS_READ);
          v.put(Calendars.VISIBLE,1);v.put(Calendars.SYNC_EVENTS,1);
          v.put(Calendars.CALENDAR_TIME_ZONE,device.getId());
          v.put(Calendars.ALLOWED_REMINDERS,Reminders.METHOD_ALERT+"");
          v.put(Calendars.ALLOWED_AVAILABILITY,Events.AVAILABILITY_BUSY+","+Events.AVAILABILITY_FREE);
          v.put(Calendars.ALLOWED_ATTENDEE_TYPES,Attendees.TYPE_REQUIRED+","+Attendees.TYPE_OPTIONAL);
          Uri u=client.insert(cals,v);
          if(u==null)throw new IOException("The calendar provider refused a calendar");
          id=Long.parseLong(u.getLastPathSegment());
        }else{
          id=have.id;
          // Only what iCloud changed: a colour the owner picked on the phone stays, and nothing changes if nothing did.
          ContentValues v=new ContentValues();
          if(!cal.name.equals(have.name))v.put(Calendars.CALENDAR_DISPLAY_NAME,cal.name);
          if(!String.valueOf(color).equals(have.color)){v.put(Calendars.CALENDAR_COLOR,color);v.put(Calendars.CAL_SYNC3,String.valueOf(color));}
          if(v.size()>0)client.update(ContentUris.withAppendedId(cals,id),v,null,null);
        }
        r.calendars++;
        try{syncCalendar(client,id,cal,have,dav,a,device,accountName,accountType,force,r);}
        catch(CalDav.AuthException|CalDav.RetryLater e){throw e;}
        catch(DeadObjectException e){throw new IOException("The calendar provider stopped",e);}
        catch(Exception e){if(cancelled)throw new IOException("cancelled");r.failed.add(cal.name);}
        r.events+=count(client,id);
      }
      // Calendars removed in iCloud go too, but only after a listing that actually named calendars.
      if(!a.calendars.isEmpty())for(Map.Entry<String,LocalCal> e:local.entrySet())if(!seen.contains(e.getKey()))
        client.delete(ContentUris.withAppendedId(cals,e.getValue().id),null,null);
      r.ok=true;
      return r;
    }catch(android.os.RemoteException e){throw new IOException("The calendar provider stopped",e);}
    finally{client.close();}
  }

  static final class LocalCal {long id,full;String ctag="",color="",name="",empty="";}
  static final class Row {final List<Long> ids=new ArrayList<>();String tag="";boolean dirty;String zone="";}

  static void syncCalendar(ContentProviderClient client,long calendar,CalDav.Calendar cal,LocalCal have,CalDav dav,CalDav.Account a,ZoneId device,
                           String accountName,String accountType,boolean force,Result r)throws Exception{
    Uri events=asSync(Events.CONTENT_URI,accountName,accountType),cals=asSync(Calendars.CONTENT_URI,accountName,accountType);
    long now=System.currentTimeMillis();
    // What's on the phone, by resource; and whether anything needs repair (edited/deleted elsewhere, created elsewhere, zone changed).
    Map<String,Row> rows=new HashMap<>();boolean repair=false;
    try(Cursor q=client.query(events,new String[]{Events._ID,Events.SYNC_DATA2,Events.SYNC_DATA1,Events.SYNC_DATA3,Events.DIRTY,Events.DELETED,Events.SYNC_DATA4},
        Events.CALENDAR_ID+"=?",new String[]{String.valueOf(calendar)},null)){
      while(q!=null&&q.moveToNext()){
        String key=str(q,1);Row row=rows.computeIfAbsent(key,k->new Row());row.ids.add(q.getLong(0));
        String tag=str(q,2)+"|"+str(q,3);row.tag=row.tag.isEmpty()||row.tag.equals(tag)?tag:"mixed";
        boolean dirty=q.getInt(4)!=0||q.getInt(5)!=0;row.dirty|=dirty;
        row.zone=str(q,6);
        if(dirty||key.isEmpty()||(!row.zone.isEmpty()&&!row.zone.equals(device.getId())))repair=true;
      }
    }
    boolean unchanged=!force&&have!=null&&!repair&&!cal.ctag.isEmpty()&&cal.ctag.equals(have.ctag)&&now-have.full<FULL_EVERY;
    if(unchanged)return;
    CalDav.Listing list=dav.list(cal,now-PAST,now+FUTURE);
    // An empty answer for a calendar that has events here needs to happen twice in a row before anything is deleted.
    boolean nonEmptyHere=false;for(Map.Entry<String,Row> e:rows.entrySet())if(!e.getKey().isEmpty()){nonEmptyHere=true;break;}
    if(list.items.isEmpty()&&nonEmptyHere&&(have==null||!"empty".equals(have.empty))){
      ContentValues t=new ContentValues();t.put(Calendars.CAL_SYNC5,"empty");client.update(ContentUris.withAppendedId(cals,calendar),t,null,null);
      return;
    }
    List<CalDav.Resource> changed=new ArrayList<>();Set<String> listed=new HashSet<>();
    for(CalDav.Resource res:list.items){
      listed.add(res.key);
      Row row=rows.get(res.key);
      boolean zoneStale=row!=null&&!row.zone.isEmpty()&&!row.zone.equals(device.getId());
      if(row==null||row.dirty||zoneStale||res.etag.isEmpty()||!row.tag.equals(res.etag+"|"+FORMAT))changed.add(res);
    }
    // Fetch and write in batches; a resource iCloud couldn't return keeps its rows and is retried next time.
    for(int i=0;i<changed.size();i+=CalDav.BATCH){
      if(cancelled)throw new IOException("cancelled");
      List<CalDav.Resource> batch=changed.subList(i,Math.min(changed.size(),i+CalDav.BATCH));
      dav.fetch(cal,batch);
      List<Group> groups=new ArrayList<>();
      for(CalDav.Resource res:batch){
        if(res.ics==null)continue;
        Group g=group(res,rows.get(res.key),calendar,a.self(),device,accountName);
        groups.add(g);res.ics=null;   // let the text go
      }
      r.changed+=applyGroups(client,groups,events,asSync(Reminders.CONTENT_URI,accountName,accountType),asSync(Attendees.CONTENT_URI,accountName,accountType),r);
    }
    // Deletions: resources no longer listed (only from a complete listing), and rows created by other apps.
    List<Group> gone=new ArrayList<>();
    for(Map.Entry<String,Row> e:rows.entrySet()){
      boolean stray=e.getKey().isEmpty();
      if(stray||(list.complete&&!listed.contains(e.getKey()))){Group g=new Group(e.getKey());g.deletes.addAll(e.getValue().ids);gone.add(g);}
    }
    r.changed+=applyGroups(client,gone,events,null,null,r);
    ContentValues t=new ContentValues();t.put(Calendars.CAL_SYNC1,cal.ctag);t.put(Calendars.CAL_SYNC2,String.valueOf(now));t.put(Calendars.CAL_SYNC5,"");
    client.update(ContentUris.withAppendedId(cals,calendar),t,null,null);
  }

  static int count(ContentProviderClient client,long calendar){
    try(Cursor q=client.query(Events.CONTENT_URI,new String[]{Events._ID},Events.CALENDAR_ID+"=? AND "+Events.DELETED+"=0",new String[]{String.valueOf(calendar)},null)){return q==null?0:q.getCount();}
    catch(Exception e){return 0;}
  }

  // ---------------- Writing: one resource = one atomic group ----------------

  /** Everything one resource writes: deletes of its old rows, its event rows, and their alerts and attendee rows. */
  static final class Group {
    final String key;final List<Long> deletes=new ArrayList<>();final List<ContentValues> events=new ArrayList<>();
    final List<int[]> reminders=new ArrayList<>();          // {event index, minutes}
    final List<Integer> invited=new ArrayList<>();          // event indexes that get the owner's "invited" attendee row
    String owner="";int bytes=512;
    Group(String key){this.key=key;}
    int ops(){return deletes.size()+events.size()+reminders.size()+invited.size();}
  }

  /** The rows for one resource: the series (or single event) plus any moved instances. */
  static Group group(CalDav.Resource res,Row old,long calendar,Set<String> self,ZoneId device,String owner){
    Group g=new Group(res.key);g.owner=owner;
    if(old!=null)g.deletes.addAll(old.ids);
    List<ICal.Event> list=ICal.events(res.ics,self,device);
    Map<String,ICal.Event> masters=new HashMap<>();
    for(ICal.Event e:list)if(e.recurrenceId==null)masters.put(e.uid,e);
    for(ICal.Event e:list){
      if(e.recurrenceId==null)continue;
      ICal.Event m=masters.get(e.uid);
      if(m!=null&&m.recurring())m.exdates.add(e.recurrenceId);   // the original slot of a moved or cancelled instance
    }
    for(ICal.Event e:list){
      if(e.cancelled||e.declined)continue;
      ICal.Event m=masters.get(e.uid);
      if(e.recurrenceId!=null&&m!=null&&m.cancelled)continue;   // a cancelled series takes its instances with it (a declined one doesn't)
      String syncId=res.key+(e.recurrenceId==null?"":"#"+e.recurrenceId.millis);
      ContentValues v=values(e,calendar,res,syncId,e.recurrenceId==null,device);
      int at=g.events.size();g.events.add(v);g.bytes+=estimate(v);
      if(e.invited)g.invited.add(at);
      else for(int minutes:e.alarms){g.reminders.add(new int[]{at,minutes});g.bytes+=160;}
    }
    return g;
  }

  static ContentValues values(ICal.Event e,long calendar,CalDav.Resource res,String syncId,boolean mayRecur,ZoneId device){
    ContentValues v=new ContentValues();
    v.put(Events.CALENDAR_ID,calendar);
    v.put(Events.TITLE,cap(e.summary,1000));
    v.put(Events.EVENT_LOCATION,cap(e.location,2000));
    String desc=cap(e.description,8000);if(!e.url.isEmpty()&&!desc.contains(e.url))desc=desc.isEmpty()?cap(e.url,2000):desc+"\n\n"+cap(e.url,2000);
    v.put(Events.DESCRIPTION,desc);
    v.put(Events.ALL_DAY,e.allDay?1:0);
    v.put(Events.DTSTART,e.start.millis);
    String tz=e.allDay?"UTC":tzId(e.zone);
    v.put(Events.EVENT_TIMEZONE,tz);
    boolean recurring=mayRecur&&e.recurring();
    if(recurring){
      v.putNull(Events.DTEND);
      v.put(Events.DURATION,ICal.androidDuration(e));
      if(e.rrule!=null)v.put(Events.RRULE,e.rrule);
      String ex=ICal.androidDates(e.exdates,e);if(ex!=null)v.put(Events.EXDATE,ex);
      String rd=ICal.androidDates(ICal.androidRdates(e),e);if(rd!=null)v.put(Events.RDATE,rd);
    }else{
      v.put(Events.DTEND,e.endMillis);
      v.put(Events.EVENT_END_TIMEZONE,tz);
    }
    v.put(Events.STATUS,e.tentative?Events.STATUS_TENTATIVE:Events.STATUS_CONFIRMED);
    v.put(Events.AVAILABILITY,e.transparent?Events.AVAILABILITY_FREE:Events.AVAILABILITY_BUSY);
    v.put(Events.HAS_ALARM,!e.invited&&!e.alarms.isEmpty()?1:0);
    v.put(Events.GUESTS_CAN_MODIFY,0);
    if(!e.organizer.isEmpty())v.put(Events.ORGANIZER,cap(e.organizer,320));
    if(e.invited){v.put(Events.HAS_ATTENDEE_DATA,1);v.put(Events.SELF_ATTENDEE_STATUS,Attendees.ATTENDEE_STATUS_INVITED);}
    v.put(Events.UID_2445,cap(e.uid,512));
    v.put(Events._SYNC_ID,syncId);
    v.put(Events.SYNC_DATA1,res.etag);v.put(Events.SYNC_DATA2,res.key);v.put(Events.SYNC_DATA3,FORMAT);
    v.put(Events.SYNC_DATA4,e.usesDeviceZone?device.getId():"");   // floating times follow the phone's zone: rewritten if it changes
    return v;
  }

  static int estimate(ContentValues v){
    int n=600;for(String k:v.keySet()){Object o=v.get(k);n+=k.length()*2+(o instanceof String?((String)o).length()*2:16);}
    return n;
  }

  /**
   * Applies groups in batches that stay well under the binder limit. A batch the provider rejects (a bad row, or too
   * large) is re-applied one group at a time; a group that still fails is retried with shorter notes, then skipped.
   * Returns how many groups were applied.
   */
  static int applyGroups(ContentProviderClient client,List<Group> groups,Uri events,Uri reminders,Uri attendees,Result r)throws android.os.RemoteException{
    int applied=0;List<Group> batch=new ArrayList<>();int ops=0,bytes=0;
    for(Group g:groups){
      if(g.ops()==0)continue;
      if(!batch.isEmpty()&&(ops+g.ops()>MAX_OPS||bytes+g.bytes>MAX_BYTES)){applied+=flush(client,batch,events,reminders,attendees,r);batch.clear();ops=0;bytes=0;}
      batch.add(g);ops+=g.ops();bytes+=g.bytes;
    }
    if(!batch.isEmpty())applied+=flush(client,batch,events,reminders,attendees,r);
    return applied;
  }
  static int flush(ContentProviderClient client,List<Group> batch,Uri events,Uri reminders,Uri attendees,Result r)throws android.os.RemoteException{
    try{client.applyBatch(materialize(batch,events,reminders,attendees));return batch.size();}
    catch(DeadObjectException e){throw e;}
    catch(Exception e){
      if(batch.size()>1){int n=0;for(Group g:batch)n+=flush(client,Collections.singletonList(g),events,reminders,attendees,r);return n;}
      Group g=batch.get(0);
      boolean trimmed=false;
      for(ContentValues v:g.events){String d=v.getAsString(Events.DESCRIPTION);if(d!=null&&d.length()>2000){v.put(Events.DESCRIPTION,d.substring(0,2000));trimmed=true;}}
      if(trimmed)try{client.applyBatch(materialize(batch,events,reminders,attendees));return 1;}catch(DeadObjectException d){throw d;}catch(Exception ignored){}
      android.util.Log.w("GlintICloud","Skipped a resource the calendar provider rejected",e);
      r.skipped++;return 0;
    }
  }
  static ArrayList<ContentProviderOperation> materialize(List<Group> groups,Uri events,Uri reminders,Uri attendees){
    ArrayList<ContentProviderOperation> ops=new ArrayList<>();
    for(Group g:groups){
      for(long id:g.deletes)ops.add(ContentProviderOperation.newDelete(ContentUris.withAppendedId(events,id)).build());
      int[] at=new int[g.events.size()];
      for(int i=0;i<g.events.size();i++){at[i]=ops.size();ops.add(ContentProviderOperation.newInsert(events).withValues(g.events.get(i)).build());}
      if(reminders!=null)for(int[] rm:g.reminders)
        ops.add(ContentProviderOperation.newInsert(reminders).withValueBackReference(Reminders.EVENT_ID,at[rm[0]]).withValue(Reminders.MINUTES,rm[1]).withValue(Reminders.METHOD,Reminders.METHOD_ALERT).build());
      if(attendees!=null)for(int idx:g.invited)
        ops.add(ContentProviderOperation.newInsert(attendees).withValueBackReference(Attendees.EVENT_ID,at[idx]).withValue(Attendees.ATTENDEE_EMAIL,g.owner)
          .withValue(Attendees.ATTENDEE_RELATIONSHIP,Attendees.RELATIONSHIP_ATTENDEE).withValue(Attendees.ATTENDEE_TYPE,Attendees.TYPE_REQUIRED)
          .withValue(Attendees.ATTENDEE_STATUS,Attendees.ATTENDEE_STATUS_INVITED).build());
    }
    return ops;
  }

  /** Android wants region IDs; fixed offsets become GMT±hh:mm. */
  static String tzId(ZoneId z){
    if(z instanceof ZoneOffset){ZoneOffset o=(ZoneOffset)z;return o.getTotalSeconds()==0?"UTC":"GMT"+o.getId();}
    String id=z.getId();return id.equals("Z")||id.equals("Etc/UTC")?"UTC":id;
  }
  static String cap(String s,int n){return s==null?"":s.length()>n?s.substring(0,n):s;}
  static String str(Cursor q,int i){String s=q.getString(i);return s==null?"":s;}

  static Uri asSync(Uri u,String name,String type){
    return u.buildUpon().appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER,"true")
      .appendQueryParameter(Calendars.ACCOUNT_NAME,name).appendQueryParameter(Calendars.ACCOUNT_TYPE,type).build();
  }

  // ---------------- Account ----------------

  static boolean accountExists(Context c,String name){
    for(Account x:AccountManager.get(c).getAccountsByType(TYPE))if(x.name.equals(name))return true;
    return false;
  }
  /** Creates the account (if needed) and lets calendar apps see it and ask it to refresh. */
  static boolean ensureAccount(Context c,String name){
    Account acc=new Account(name,TYPE);AccountManager am=AccountManager.get(c);
    if(!accountExists(c,name))am.addAccountExplicitly(acc,null,null);
    if(!accountExists(c,name))return false;
    for(String pkg:CALENDAR_APPS)try{am.setAccountVisibility(acc,pkg,AccountManager.VISIBILITY_VISIBLE);}catch(Exception ignored){}
    try{ContentResolver.setIsSyncable(acc,CalendarContract.AUTHORITY,1);ContentResolver.setSyncAutomatically(acc,CalendarContract.AUTHORITY,false);}catch(Exception ignored){}
    return true;
  }
  static void removeAccount(Context c,String name){
    try{AccountManager.get(c).removeAccountExplicitly(new Account(name,TYPE));}catch(Exception ignored){}
  }
  static void deleteCalendars(Context c,String name,String type){
    try{c.getContentResolver().delete(asSync(Calendars.CONTENT_URI,name,type),Calendars.ACCOUNT_NAME+"=? AND "+Calendars.ACCOUNT_TYPE+"=?",new String[]{name,type});}catch(Exception ignored){}
  }

  // ---------------- Schedule ----------------

  static void schedule(Context c,boolean on){
    JobScheduler js=c.getSystemService(JobScheduler.class);if(js==null)return;
    if(!on){js.cancel(JOB);return;}
    if(js.getPendingJob(JOB)!=null)return;
    js.schedule(new JobInfo.Builder(JOB,new ComponentName(c,ICloudSync.class))
      .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(30*60000L,10*60000L).setPersisted(true).build());
  }

  volatile Future<?> work;
  @Override public boolean onStartJob(JobParameters p){
    Context app=getApplicationContext();
    try{work=SYNC.submit(()->{try{syncNow(app,false);}finally{jobFinished(p,false);}});}catch(RejectedExecutionException e){return false;}
    return true;
  }
  @Override public boolean onStopJob(JobParameters p){cancelled=true;Http.cancelAll();return true;}
}
