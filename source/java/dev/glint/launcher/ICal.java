package dev.glint.launcher;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.zone.ZoneRules;
import java.util.*;

/**
 * A small, defensive iCalendar (RFC 5545) reader for what iCloud serves: VEVENTs with their times, recurrence,
 * exceptions, attendance and alarms, mapped to what Android's calendar provider accepts. Anything it can't
 * understand is skipped rather than guessed. Pure Java (java.time), so the same code is tested on the Mac.
 */
final class ICal {
  private ICal(){}

  // ---------------- Lexical layer ----------------

  static final class Prop {
    final String name;final Map<String,String> params=new HashMap<>();String value="";
    Prop(String name){this.name=name;}
    String param(String k){return params.get(k.toUpperCase(Locale.ROOT));}
  }
  static final class Comp {
    final String name;final List<Prop> props=new ArrayList<>();final List<Comp> children=new ArrayList<>();
    Comp(String name){this.name=name;}
    Prop get(String n){for(Prop p:props)if(p.name.equals(n))return p;return null;}
    List<Prop> all(String n){List<Prop> out=new ArrayList<>();for(Prop p:props)if(p.name.equals(n))out.add(p);return out;}
    String text(String n){Prop p=get(n);return p==null?"":unescape(p.value).trim();}
    List<Comp> kids(String n){List<Comp> out=new ArrayList<>();for(Comp c:children)if(c.name.equals(n))out.add(c);return out;}
  }

  /** Unfolds lines (CRLF or LF followed by a space or tab) and builds the component tree. Never throws on bad input. */
  static Comp parse(String text){
    Comp root=new Comp("ROOT");Deque<Comp> stack=new ArrayDeque<>();stack.push(root);
    if(text==null)return root;
    if(text.startsWith("﻿"))text=text.substring(1);
    String[] raw=text.split("\r\n|\n|\r",-1);
    List<String> lines=new ArrayList<>();
    for(String l:raw){
      if(!l.isEmpty()&&(l.charAt(0)==' '||l.charAt(0)=='\t')&&!lines.isEmpty()){int i=lines.size()-1;lines.set(i,lines.get(i)+l.substring(1));}
      else lines.add(l);
    }
    for(String l:lines){
      if(l.trim().isEmpty())continue;
      Prop p=line(l);if(p==null)continue;
      if(p.name.equals("BEGIN")){if(stack.size()>12)continue;Comp c=new Comp(p.value.trim().toUpperCase(Locale.ROOT));stack.peek().children.add(c);stack.push(c);}
      else if(p.name.equals("END")){
        String n=p.value.trim().toUpperCase(Locale.ROOT);
        Iterator<Comp> it=stack.iterator();boolean found=false;while(it.hasNext()){Comp c=it.next();if(c.name.equals(n)){found=true;break;}}
        if(found)while(stack.size()>1){Comp c=stack.pop();if(c.name.equals(n))break;}
      }else stack.peek().props.add(p);
    }
    return root;
  }

  /** NAME;PARAM=a,"b;c":value — quotes protect ; : and , inside parameter values. */
  static Prop line(String l){
    int i=0,n=l.length();
    while(i<n&&l.charAt(i)!=';'&&l.charAt(i)!=':')i++;
    if(i==0||i>=n)return null;
    Prop p=new Prop(l.substring(0,i).trim().toUpperCase(Locale.ROOT));
    while(i<n&&l.charAt(i)==';'){
      int s=++i;while(i<n&&l.charAt(i)!='='&&l.charAt(i)!=';'&&l.charAt(i)!=':')i++;
      String key=l.substring(s,i).trim().toUpperCase(Locale.ROOT);StringBuilder v=new StringBuilder();
      if(i<n&&l.charAt(i)=='='){
        i++;boolean q=false;
        while(i<n){char c=l.charAt(i);if(c=='"'){q=!q;i++;continue;}if(!q&&(c==';'||c==':'))break;v.append(c);i++;}
      }
      if(!key.isEmpty())p.params.put(key,v.toString());
    }
    if(i<n&&l.charAt(i)==':')p.value=l.substring(i+1);
    return p;
  }

  static String unescape(String v){
    if(v==null||v.indexOf('\\')<0)return v==null?"":v;
    StringBuilder sb=new StringBuilder(v.length());
    for(int i=0;i<v.length();i++){
      char c=v.charAt(i);
      if(c=='\\'&&i+1<v.length()){char d=v.charAt(++i);sb.append(d=='n'||d=='N'?'\n':d);}else sb.append(c);
    }
    return sb.toString();
  }

  // ---------------- Time ----------------

  /** A DTSTART-like value: either a calendar date (all-day) or an instant with the zone it was written in. */
  static final class When {
    boolean date;LocalDate day;long millis;ZoneId zone;   // zone: the event's zone; UTC for dates and Z values
    boolean floating,guessed;                             // floating: no zone; guessed: an unknown zone fell back to the device's
  }

  static final DateTimeFormatter BASIC_DATE=DateTimeFormatter.ofPattern("yyyyMMdd",Locale.ROOT);
  static final DateTimeFormatter BASIC_DT=DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss",Locale.ROOT);

  /** Zones as written in one calendar object: resolved TZIDs, plus whether each was a guess. */
  static final class Zones {final Map<String,ZoneId> custom=new HashMap<>();final Set<String> guessed=new HashSet<>();ZoneId device;}

  /** Parses one value of a date/date-time property, honouring VALUE=DATE, a trailing Z, TZID and floating times. */
  static When when(String value,Prop p,Zones zones,ZoneId device){
    if(value==null)return null;value=value.trim();if(value.isEmpty())return null;
    When w=new When();
    try{
      boolean isDate=(p!=null&&"DATE".equalsIgnoreCase(p.param("VALUE")))||value.length()==8;
      if(isDate){
        w.date=true;w.day=LocalDate.parse(value.substring(0,8),BASIC_DATE);w.zone=ZoneOffset.UTC;
        w.millis=w.day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();return w;
      }
      boolean utc=value.endsWith("Z")||value.endsWith("z");
      String core=utc?value.substring(0,value.length()-1):value;
      if(core.length()>15)core=core.substring(0,15);   // drop fractional seconds some servers add
      LocalDateTime ldt=LocalDateTime.parse(core,BASIC_DT);
      ZoneId z;
      if(utc)z=ZoneOffset.UTC;
      else{
        String tzid=p==null?null:p.param("TZID");
        if(tzid==null||tzid.isEmpty()){z=device;w.floating=true;}
        else{z=resolve(tzid,zones,device);if(z==null){z=device;w.guessed=true;}}
      }
      w.zone=z;w.millis=ldt.atZone(z).toInstant().toEpochMilli();
      return w;
    }catch(Exception e){return null;}
  }

  /** Windows zone names (Outlook / Exchange invitations) to IANA, after CLDR windowsZones. Exact matches only. */
  static final Map<String,String> WINDOWS=new HashMap<>();
  /** Windows display names, as Outlook writes them after "(UTC±hh:mm) ". */
  static final Map<String,String> DISPLAY=new HashMap<>();
  static{
    String[][] t={
      {"Dateline Standard Time","Etc/GMT+12"},{"UTC-11","Etc/GMT+11"},{"Hawaiian Standard Time","Pacific/Honolulu"},{"Alaskan Standard Time","America/Anchorage"},
      {"Pacific Standard Time","America/Los_Angeles"},{"Pacific Standard Time (Mexico)","America/Tijuana"},{"US Mountain Standard Time","America/Phoenix"},
      {"Mountain Standard Time","America/Denver"},{"Mountain Standard Time (Mexico)","America/Mazatlan"},{"Central America Standard Time","America/Guatemala"},
      {"Central Standard Time","America/Chicago"},{"Central Standard Time (Mexico)","America/Mexico_City"},{"Canada Central Standard Time","America/Regina"},
      {"SA Pacific Standard Time","America/Bogota"},{"Eastern Standard Time","America/New_York"},{"Eastern Standard Time (Mexico)","America/Cancun"},
      {"US Eastern Standard Time","America/Indiana/Indianapolis"},{"Venezuela Standard Time","America/Caracas"},{"Atlantic Standard Time","America/Halifax"},
      {"SA Western Standard Time","America/La_Paz"},{"Pacific SA Standard Time","America/Santiago"},{"Newfoundland Standard Time","America/St_Johns"},
      {"E. South America Standard Time","America/Sao_Paulo"},{"Argentina Standard Time","America/Argentina/Buenos_Aires"},{"SA Eastern Standard Time","America/Cayenne"},
      {"Greenland Standard Time","America/Godthab"},{"UTC-02","Etc/GMT+2"},{"Azores Standard Time","Atlantic/Azores"},{"Cape Verde Standard Time","Atlantic/Cape_Verde"},
      {"UTC","Etc/UTC"},{"Coordinated Universal Time","Etc/UTC"},{"GMT Standard Time","Europe/London"},{"Greenwich Standard Time","Atlantic/Reykjavik"},
      {"W. Europe Standard Time","Europe/Berlin"},{"Central Europe Standard Time","Europe/Budapest"},{"Romance Standard Time","Europe/Paris"},
      {"Central European Standard Time","Europe/Warsaw"},{"W. Central Africa Standard Time","Africa/Lagos"},{"GTB Standard Time","Europe/Bucharest"},
      {"E. Europe Standard Time","Europe/Chisinau"},{"FLE Standard Time","Europe/Kiev"},{"Israel Standard Time","Asia/Jerusalem"},{"Egypt Standard Time","Africa/Cairo"},
      {"South Africa Standard Time","Africa/Johannesburg"},{"Turkey Standard Time","Europe/Istanbul"},{"Russian Standard Time","Europe/Moscow"},
      {"Arab Standard Time","Asia/Riyadh"},{"Arabian Standard Time","Asia/Dubai"},{"Iran Standard Time","Asia/Tehran"},{"Pakistan Standard Time","Asia/Karachi"},
      {"India Standard Time","Asia/Kolkata"},{"Nepal Standard Time","Asia/Kathmandu"},{"Bangladesh Standard Time","Asia/Dhaka"},{"SE Asia Standard Time","Asia/Bangkok"},
      {"China Standard Time","Asia/Shanghai"},{"Singapore Standard Time","Asia/Singapore"},{"Taipei Standard Time","Asia/Taipei"},{"W. Australia Standard Time","Australia/Perth"},
      {"Tokyo Standard Time","Asia/Tokyo"},{"Korea Standard Time","Asia/Seoul"},{"Cen. Australia Standard Time","Australia/Adelaide"},
      {"AUS Central Standard Time","Australia/Darwin"},{"E. Australia Standard Time","Australia/Brisbane"},{"AUS Eastern Standard Time","Australia/Sydney"},
      {"West Pacific Standard Time","Pacific/Port_Moresby"},{"Tasmania Standard Time","Australia/Hobart"},{"Central Pacific Standard Time","Pacific/Guadalcanal"},
      {"New Zealand Standard Time","Pacific/Auckland"},{"Fiji Standard Time","Pacific/Fiji"},{"Tonga Standard Time","Pacific/Tongatapu"},
    };
    for(String[] r:t)WINDOWS.put(r[0].toLowerCase(Locale.ROOT),r[1]);
    String[][] d={
      {"Pacific Time (US & Canada)","America/Los_Angeles"},{"Mountain Time (US & Canada)","America/Denver"},{"Central Time (US & Canada)","America/Chicago"},
      {"Eastern Time (US & Canada)","America/New_York"},{"Alaska","America/Anchorage"},{"Hawaii","Pacific/Honolulu"},{"Arizona","America/Phoenix"},
      {"Atlantic Time (Canada)","America/Halifax"},{"Dublin, Edinburgh, Lisbon, London","Europe/London"},
      {"Amsterdam, Berlin, Bern, Rome, Stockholm, Vienna","Europe/Berlin"},{"Brussels, Copenhagen, Madrid, Paris","Europe/Paris"},
      {"Belgrade, Bratislava, Budapest, Ljubljana, Prague","Europe/Budapest"},{"Sarajevo, Skopje, Warsaw, Zagreb","Europe/Warsaw"},
      {"Athens, Bucharest","Europe/Bucharest"},{"Helsinki, Kyiv, Riga, Sofia, Tallinn, Vilnius","Europe/Kiev"},{"Jerusalem","Asia/Jerusalem"},
      {"Moscow, St. Petersburg","Europe/Moscow"},{"Abu Dhabi, Muscat","Asia/Dubai"},{"Chennai, Kolkata, Mumbai, New Delhi","Asia/Kolkata"},
      {"Beijing, Chongqing, Hong Kong, Urumqi","Asia/Shanghai"},{"Kuala Lumpur, Singapore","Asia/Singapore"},{"Osaka, Sapporo, Tokyo","Asia/Tokyo"},
      {"Seoul","Asia/Seoul"},{"Canberra, Melbourne, Sydney","Australia/Sydney"},{"Brisbane","Australia/Brisbane"},{"Darwin","Australia/Darwin"},
      {"Adelaide","Australia/Adelaide"},{"Perth","Australia/Perth"},{"Auckland, Wellington","Pacific/Auckland"},{"Coordinated Universal Time","Etc/UTC"},
      {"Guadalajara, Mexico City, Monterrey","America/Mexico_City"},{"Bogota, Lima, Quito, Rio Branco","America/Bogota"},{"Brasilia","America/Sao_Paulo"},
    };
    for(String[] r:d)DISPLAY.put(r[0].toLowerCase(Locale.ROOT),r[1]);
  }

  /**
   * Resolves a TZID: IANA as is or after a path prefix (/mozilla.org/…/America/Chicago, tzone://Microsoft/…),
   * an exact Windows or "(UTC-08:00) Pacific Time (US & Canada)" name, or the file's own VTIMEZONE matched to a real
   * zone. Returns null if nothing matches (the caller falls back to the device zone and marks it a guess).
   */
  static ZoneId resolve(String tzid,Zones zones,ZoneId device){
    if(tzid==null)return null;
    String id=tzid.trim();if(id.startsWith("\"")&&id.endsWith("\"")&&id.length()>1)id=id.substring(1,id.length()-1).trim();
    List<String> forms=new ArrayList<>();forms.add(id);
    for(int i=id.indexOf('/');i>=0&&i<id.length()-1;i=id.indexOf('/',i+1))forms.add(id.substring(i+1));
    for(String f:forms){ZoneId z=iana(f);if(z!=null)return z;}
    for(String f:forms){String w=WINDOWS.get(f.toLowerCase(Locale.ROOT));if(w!=null)return ZoneId.of(w);}
    String bare=id.replaceFirst("^\\((UTC|GMT)\\s*[+\\-−]?\\s*\\d{0,2}[:.]?\\d{0,2}\\)\\s*","").trim().toLowerCase(Locale.ROOT);
    String disp=DISPLAY.get(bare);if(disp!=null)return ZoneId.of(disp);
    String w=WINDOWS.get(bare);if(w!=null)return ZoneId.of(w);
    if(zones!=null&&zones.custom.containsKey(id))return zones.custom.get(id);
    if(bare.contains("pacific time"))return ZoneId.of("America/Los_Angeles");
    if(bare.contains("mountain time"))return ZoneId.of("America/Denver");
    if(bare.contains("central time"))return ZoneId.of("America/Chicago");
    if(bare.contains("eastern time"))return ZoneId.of("America/New_York");
    return null;
  }
  static ZoneId zone(String tzid,Zones zones,ZoneId device){ZoneId z=resolve(tzid,zones,device);return z==null?device:z;}
  static ZoneId iana(String id){
    if(id.isEmpty()||!(id.contains("/")||id.equals("UTC")||id.equals("GMT")))return null;
    try{return ZoneId.of(id);}catch(Exception e){return null;}
  }

  /**
   * VTIMEZONEs with names nobody recognises ("Customized Time Zone"): matched to a real zone with the same standard
   * and daylight offsets and the same changeover months, so daylight time is handled; a fixed offset only when
   * the VTIMEZONE has a single rule or nothing matches.
   */
  static Zones zones(Comp cal,ZoneId device){
    Zones out=new Zones();out.device=device;
    for(Comp tz:cal.kids("VTIMEZONE")){
      String id=tz.text("TZID");if(id.isEmpty()||iana(id)!=null)continue;
      Comp std=null,dst=null;
      for(Comp k:tz.children){if(k.name.equals("STANDARD"))std=k;else if(k.name.equals("DAYLIGHT"))dst=k;}
      if(std==null&&dst==null)continue;
      ZoneOffset so=offset(std!=null?std.text("TZOFFSETTO"):dst.text("TZOFFSETFROM"));
      if(so==null)continue;
      if(dst==null||std==null){out.custom.put(id,so);continue;}
      ZoneOffset doff=offset(dst.text("TZOFFSETTO"));
      int dMonth=month(dst),sMonth=month(std);
      ZoneId match=matchZone(so,doff,dMonth,sMonth,device);
      out.custom.put(id,match!=null?match:so);
    }
    return out;
  }
  static ZoneOffset offset(String s){
    if(s==null)return null;s=s.trim();if(s.isEmpty())return null;
    try{if(s.length()==5)s=s.substring(0,3)+":"+s.substring(3);if(s.length()==7&&s.charAt(3)!=':')s=s.substring(0,3)+":"+s.substring(3,5)+":"+s.substring(5);return ZoneOffset.of(s);}catch(Exception e){return null;}
  }
  static int month(Comp c){
    Prop rr=c.get("RRULE");if(rr!=null)for(String part:rr.value.split(";"))if(part.toUpperCase(Locale.ROOT).startsWith("BYMONTH="))try{return Integer.parseInt(part.substring(8).split(",")[0].trim());}catch(Exception ignored){}
    String d=c.text("DTSTART");if(d.length()>=6)try{return Integer.parseInt(d.substring(4,6));}catch(Exception ignored){}
    return 0;
  }
  static ZoneId matchZone(ZoneOffset std,ZoneOffset dst,int dMonth,int sMonth,ZoneId device){
    List<String> ids=new ArrayList<>();ids.add(device.getId());ids.addAll(new LinkedHashSet<>(WINDOWS.values()));ids.addAll(new TreeSet<>(ZoneId.getAvailableZoneIds()));
    int year=Year.now().getValue();
    for(String id:ids){
      try{
        ZoneId z=ZoneId.of(id);ZoneRules r=z.getRules();
        Instant mid=LocalDate.of(year,7,1).atStartOfDay(ZoneOffset.UTC).toInstant(),jan=LocalDate.of(year,1,1).atStartOfDay(ZoneOffset.UTC).toInstant();
        if(!r.getStandardOffset(jan).equals(std))continue;
        boolean north=dMonth>=1&&dMonth<=6;
        ZoneOffset summer=r.getOffset(north?mid:jan),winter=r.getOffset(north?jan:mid);
        if(!summer.equals(dst)||!winter.equals(std))continue;
        if(dMonth>0&&sMonth>0){
          java.time.zone.ZoneOffsetTransition t=r.nextTransition(LocalDate.of(year,1,1).atStartOfDay(ZoneOffset.UTC).toInstant());
          int seen=0;boolean ok=true;
          for(int i=0;i<2&&t!=null;i++){int m=t.getDateTimeBefore().getMonthValue();boolean toDst=t.getOffsetAfter().equals(dst);if(m!=(toDst?dMonth:sMonth)){ok=false;break;}seen++;t=r.nextTransition(t.getInstant());}
          if(!ok||seen==0)continue;
        }
        return z;
      }catch(Exception ignored){}
    }
    return null;
  }

  /** RFC 5545 duration (e.g. -PT15M, P1DT12H, P2W) in seconds; null if unparseable. */
  static Long seconds(String d){
    if(d==null)return null;d=d.trim().toUpperCase(Locale.ROOT);if(d.isEmpty())return null;
    int sign=1,i=0;if(d.charAt(0)=='-'){sign=-1;i=1;}else if(d.charAt(0)=='+')i=1;
    if(i>=d.length()||d.charAt(i)!='P')return null;i++;
    long total=0,num=-1;boolean time=false;
    for(;i<d.length();i++){
      char c=d.charAt(i);
      if(c=='T'){time=true;continue;}
      if(Character.isDigit(c)){num=(num<0?0:num*10)+(c-'0');if(num>100000000L)return null;continue;}
      if(num<0)return null;
      switch(c){case 'W':total+=num*604800;break;case 'D':total+=num*86400;break;case 'H':total+=num*3600;break;case 'M':if(!time)return null;total+=num*60;break;case 'S':total+=num;break;default:return null;}
      num=-1;
    }
    return num>=0?null:sign*total;
  }

  // ---------------- Events ----------------

  static final class Event {
    String uid="",summary="",location="",description="",url="";
    When start;long endMillis;LocalDate endDay;   // end: exclusive
    boolean allDay;ZoneId zone;
    String rrule;boolean unsupportedRepeat;final List<When> exdates=new ArrayList<>(),rdates=new ArrayList<>();
    When recurrenceId;           // set on an override of one instance of a series
    boolean cancelled,transparent,declined,tentative,invited,usesDeviceZone;
    final List<Integer> alarms=new ArrayList<>();   // minutes before start (negative: after)
    String organizer="";
    long durationSeconds(){return allDay?Math.max(1,java.time.temporal.ChronoUnit.DAYS.between(start.day,endDay))*86400L:Math.max(0,(endMillis-start.millis)/1000);}
    long durationDays(){return Math.max(1,java.time.temporal.ChronoUnit.DAYS.between(start.day,endDay));}
    boolean recurring(){return rrule!=null||!rdates.isEmpty();}
  }

  /** Every VEVENT in one calendar object resource. {@code self} holds the account's own addresses and ids (lower case). */
  static List<Event> events(String ics,Set<String> self,ZoneId device){
    List<Event> out=new ArrayList<>();
    Comp root=parse(ics);
    for(Comp cal:root.kids("VCALENDAR")){
      Zones zones=zones(cal,device);
      for(Comp v:cal.kids("VEVENT")){Event e=event(v,zones,self,device);if(e!=null)out.add(e);}
    }
    return out;
  }

  static Event event(Comp v,Zones zones,Set<String> self,ZoneId device){
    Event e=new Event();
    e.uid=v.text("UID");
    Prop ps=v.get("DTSTART");if(ps==null)return null;
    e.start=when(ps.value,ps,zones,device);if(e.start==null)return null;
    e.allDay=e.start.date;e.zone=e.start.zone;e.usesDeviceZone=e.start.floating||e.start.guessed;
    e.summary=v.text("SUMMARY");e.location=v.text("LOCATION");e.description=v.text("DESCRIPTION");e.url=v.text("URL");
    // End: DTEND, else DURATION, else the RFC default (a date lasts one day; a date-time lasts no time).
    Prop pe=v.get("DTEND");When end=pe==null?null:when(pe.value,pe,zones,device);
    Long dur=seconds(v.text("DURATION"));
    if(e.allDay){
      LocalDate d=null;
      if(end!=null)d=end.date?end.day:Instant.ofEpochMilli(end.millis).atZone(end.zone).toLocalDate();
      else if(dur!=null)d=e.start.day.plusDays(Math.max(1,(dur+86399)/86400));
      if(d==null||!d.isAfter(e.start.day))d=e.start.day.plusDays(1);
      e.endDay=d;e.endMillis=d.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
    }else{
      long em=end!=null?end.millis:dur!=null?e.start.millis+dur*1000:e.start.millis;
      if(em<e.start.millis)em=e.start.millis;
      e.endMillis=em;
    }
    // Recurrence.
    Prop rr=v.get("RRULE");if(rr!=null&&!rr.value.trim().isEmpty()){e.rrule=rrule(rr.value.trim(),e);if(e.rrule==null)e.unsupportedRepeat=true;}
    for(Prop p:v.all("EXDATE"))for(String s:p.value.split(",")){When w=when(s,p,zones,device);if(w!=null)e.exdates.add(w);}
    for(Prop p:v.all("RDATE")){if("PERIOD".equalsIgnoreCase(p.param("VALUE")))continue;for(String s:p.value.split(",")){When w=when(s,p,zones,device);if(w!=null)e.rdates.add(w);}}
    Prop rid=v.get("RECURRENCE-ID");if(rid!=null)e.recurrenceId=when(rid.value,rid,zones,device);
    // State and attendance.
    String status=v.text("STATUS").toUpperCase(Locale.ROOT);e.cancelled=status.equals("CANCELLED");e.tentative=status.equals("TENTATIVE");
    e.transparent=v.text("TRANSP").equalsIgnoreCase("TRANSPARENT");
    Prop org=v.get("ORGANIZER");if(org!=null)e.organizer=address(org);
    boolean selfOrganizer=org!=null&&isSelf(org,self);
    if(self!=null&&!self.isEmpty())for(Prop a:v.all("ATTENDEE")){
      if(!isSelf(a,self))continue;
      String ps2=a.param("PARTSTAT")==null?"NEEDS-ACTION":a.param("PARTSTAT").toUpperCase(Locale.ROOT);
      if(ps2.equals("DECLINED"))e.declined=true;
      else if(ps2.equals("NEEDS-ACTION")&&!selfOrganizer)e.invited=true;
      break;
    }
    // Alarms, in minutes before the start. "On the day at 9 AM" for an all-day event is after its start: kept.
    for(Comp al:v.kids("VALARM")){
      String action=al.text("ACTION").toUpperCase(Locale.ROOT);
      if(action.equals("NONE"))continue;
      Prop rel=al.get("RELATED-TO");if(rel!=null&&"SNOOZE".equalsIgnoreCase(rel.param("RELTYPE")))continue;   // a snoozed copy, not a reminder
      Prop tr=al.get("TRIGGER");if(tr==null)continue;
      Integer m=null;
      boolean absolute="DATE-TIME".equalsIgnoreCase(tr.param("VALUE"))||tr.value.trim().matches("\\d{8}T\\d{6}Z?");
      if(absolute){
        if(e.recurring()||al.get("ACKNOWLEDGED")!=null)continue;   // fires once, not per instance; or already dismissed
        When at=when(tr.value,tr,zones,device);if(at==null)continue;
        long anchor=e.allDay?e.start.day.atStartOfDay(device).toInstant().toEpochMilli():e.start.millis;
        m=(int)Math.round((anchor-at.millis)/60000.0);
      }else{
        Long s=seconds(tr.value);if(s==null)continue;
        long rels="END".equalsIgnoreCase(tr.param("RELATED"))?(e.endMillis-e.start.millis)/1000+s:s;
        m=(int)Math.round(-rels/60.0);
      }
      if(m==null||m==-1||m<-1440||m>40320)continue;   // -1 is Android's "use the default"
      if(!e.alarms.contains(m))e.alarms.add(m);
    }
    Collections.sort(e.alarms);
    return e;
  }

  /** The calendar user a property names: the mailto address, else its EMAIL parameter, else the raw value (lower case). */
  static String address(Prop p){
    String s=p.value==null?"":p.value.trim().toLowerCase(Locale.ROOT);
    if(s.startsWith("mailto:"))return s.substring(7);
    String em=p.param("EMAIL");if(em!=null&&!em.isEmpty())return em.trim().toLowerCase(Locale.ROOT);
    return s;
  }
  static boolean isSelf(Prop p,Set<String> self){
    if(self==null)return false;
    String raw=p.value==null?"":p.value.trim().toLowerCase(Locale.ROOT);
    if(self.contains(address(p))||self.contains(raw))return true;
    String em=p.param("EMAIL");return em!=null&&self.contains(em.trim().toLowerCase(Locale.ROOT));
  }

  /**
   * Normalises an RRULE for Android's recurrence engine: each part once, values in the ranges Android accepts,
   * UNTIL in UTC (…Z) for timed events and as a plain date for all-day ones. iOS's "yearly on the last weekday of
   * March" (YEARLY + BYMONTH + BYDAY + BYSETPOS) becomes the equivalent MONTHLY every 12 months, which Android
   * expands correctly. Returns null for rules Android would expand wrongly or can't parse.
   */
  static String rrule(String v,Event e){
    if(v.regionMatches(true,0,"RRULE:",0,6))v=v.substring(6);
    LinkedHashMap<String,String> parts=new LinkedHashMap<>();
    for(String part:v.split(";")){
      int eq=part.indexOf('=');if(eq<=0)continue;
      String k=part.substring(0,eq).trim().toUpperCase(Locale.ROOT),val=part.substring(eq+1).trim().toUpperCase(Locale.ROOT);
      if(val.isEmpty()||parts.containsKey(k))continue;
      switch(k){
        case "FREQ":if(!val.matches("SECONDLY|MINUTELY|HOURLY|DAILY|WEEKLY|MONTHLY|YEARLY"))return null;break;
        case "UNTIL":{
          When u=when(val,null,null,e.zone);if(u==null)continue;
          if(e.allDay)val=(u.date?u.day:Instant.ofEpochMilli(u.millis).atZone(ZoneOffset.UTC).toLocalDate()).format(BASIC_DATE);
          else{
            long ms=u.millis;
            if(u.date)ms=u.day.plusDays(1).atStartOfDay(e.zone).toInstant().toEpochMilli()-1000;   // the whole UNTIL day counts
            else if(!val.endsWith("Z"))ms=LocalDateTime.parse(val.substring(0,15),BASIC_DT).atZone(e.zone).toInstant().toEpochMilli();
            val=LocalDateTime.ofInstant(Instant.ofEpochMilli(ms),ZoneOffset.UTC).format(BASIC_DT)+"Z";
          }
          break;
        }
        case "COUNT":case "INTERVAL":if(!val.matches("\\d{1,5}")||Integer.parseInt(val)<1)continue;break;
        case "BYDAY":{
          boolean good=true;
          for(String d:val.split(",")){java.util.regex.Matcher mm=java.util.regex.Pattern.compile("([+-]?\\d{0,2})(MO|TU|WE|TH|FR|SA|SU)").matcher(d);if(!mm.matches()){good=false;break;}
            if(!mm.group(1).isEmpty()&&!mm.group(1).matches("[+-]")){int o=Math.abs(Integer.parseInt(mm.group(1)));if(o<1||o>53){good=false;break;}}}
          if(!good)continue;break;
        }
        case "BYMONTHDAY":if(!range(val,1,31,true))continue;break;
        case "BYYEARDAY":if(!range(val,1,366,true))continue;break;
        case "BYWEEKNO":if(!range(val,1,53,true))continue;break;
        case "BYSETPOS":if(!range(val,1,366,true))continue;break;
        case "BYMONTH":if(!range(val,1,12,false))continue;break;
        case "BYHOUR":if(!range(val,0,23,false))continue;break;
        case "BYMINUTE":case "BYSECOND":if(!range(val,0,59,false))continue;break;
        case "WKST":if(!val.matches("MO|TU|WE|TH|FR|SA|SU"))continue;break;
        default:continue;   // RSCALE, SKIP and X- parts Android can't use
      }
      parts.put(k,val);
    }
    if(!parts.containsKey("FREQ"))return null;
    if(parts.containsKey("BYSETPOS")){
      String f=parts.get("FREQ"),byday=parts.getOrDefault("BYDAY","");boolean numbered=byday.matches(".*\\d.*");
      if(f.equals("YEARLY")&&!numbered&&!byday.isEmpty()&&parts.containsKey("BYMONTH")&&!parts.get("BYMONTH").contains(",")
         &&Integer.parseInt(parts.get("BYMONTH"))==(e.allDay?e.start.day:LocalDateTime.ofInstant(Instant.ofEpochMilli(e.start.millis),e.zone).toLocalDate()).getMonthValue()){
        int interval=parts.containsKey("INTERVAL")?Integer.parseInt(parts.get("INTERVAL")):1;
        parts.put("FREQ","MONTHLY");parts.remove("BYMONTH");parts.put("INTERVAL",String.valueOf(12*interval));
      }else if(!(f.equals("MONTHLY")&&!numbered&&!byday.isEmpty()))return null;   // Android would ignore BYSETPOS and show too many
    }
    StringBuilder out=new StringBuilder();
    for(Map.Entry<String,String> p:parts.entrySet()){if(out.length()>0)out.append(';');out.append(p.getKey()).append('=').append(p.getValue());}
    return out.toString();
  }
  static boolean range(String list,int lo,int hi,boolean signed){
    for(String s:list.split(",")){
      if(!s.matches("[+-]?\\d{1,3}"))return false;
      int n=Integer.parseInt(s.replace("+",""));
      if(!signed&&n<0)return false;
      int a=Math.abs(n);if(a<lo||a>hi||(signed&&n==0))return false;
    }
    return true;
  }

  /** Android's EXDATE/RDATE form: UTC date-times for timed events, plain dates for all-day ones, comma separated. */
  static String androidDates(List<When> list,Event e){
    if(list.isEmpty())return null;
    StringBuilder sb=new StringBuilder();
    for(When w:list){
      if(sb.length()>0)sb.append(',');
      if(e.allDay)sb.append((w.date?w.day:Instant.ofEpochMilli(w.millis).atZone(e.zone).toLocalDate()).format(BASIC_DATE));
      else{
        // A date-only exception on a timed series means "that day's instance": same wall-clock time, DST-safe.
        long ms=w.date?LocalDateTime.of(w.day,LocalDateTime.ofInstant(Instant.ofEpochMilli(e.start.millis),e.zone).toLocalTime()).atZone(e.zone).toInstant().toEpochMilli():w.millis;
        sb.append(LocalDateTime.ofInstant(Instant.ofEpochMilli(ms),ZoneOffset.UTC).format(BASIC_DT)).append('Z');
      }
    }
    return sb.toString();
  }

  /** RDATEs for Android: RFC 5545 counts DTSTART as the first instance, but Android only expands it with an RRULE. */
  static List<When> androidRdates(Event e){
    if(e.rdates.isEmpty()||e.rrule!=null)return e.rdates;
    List<When> out=new ArrayList<>();out.add(e.start);for(When w:e.rdates)if(w.millis!=e.start.millis)out.add(w);
    return out;
  }

  /** Android's DURATION form for a recurring event. */
  static String androidDuration(Event e){return e.allDay?"P"+e.durationDays()+"D":"P"+e.durationSeconds()+"S";}
}
