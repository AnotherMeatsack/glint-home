package dev.glint.launcher;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;
import javax.xml.parsers.*;
import org.w3c.dom.*;

/**
 * Read-only CalDAV for iCloud: find the account's calendars, list their events' versions, and fetch the changed ones.
 *
 * - Credentials go only to iCloud hosts over TLS on port 443 (or to this device's loopback address in tests).
 * - Calendars and events are identified by their decoded path: iCloud sometimes answers with absolute links on a
 *   different host, so whole URLs aren't stable. Requests always go to the calendar-home host.
 * - Listing asks for ETags only; event data is fetched in batches of 50 (calendar-multiget), so a big calendar
 *   never arrives as one huge response.
 * - 401 → AuthException, 403 → Refused, 429/503 → RetryLater (honouring Retry-After).
 * Pure Java, so the same code is tested on the Mac.
 */
final class CalDav {
  static final String DAV="DAV:",CAL="urn:ietf:params:xml:ns:caldav",CS="http://calendarserver.org/ns/",APPLE="http://apple.com/ns/ical/";
  static final String ICLOUD="https://caldav.icloud.com/";
  static final int BATCH=50;

  /** Wrong Apple ID or app-specific password (or the account can't use CalDAV). */
  static final class AuthException extends IOException{AuthException(String m){super(m);}}
  /** iCloud refused this request (403). */
  static final class Refused extends IOException{Refused(String m){super(m);}}
  /** iCloud asked us to wait (429/503); {@link #seconds} from Retry-After. */
  static final class RetryLater extends IOException{final long seconds;RetryLater(long s){super("iCloud asked Glint to wait");seconds=s;}}

  static final class Calendar {
    String url,key,name="",ctag="",syncToken="";int color;boolean readOnly;int order=Integer.MAX_VALUE;
  }
  /** One calendar object resource: its request path, identity key, version, and (once fetched) data. */
  static final class Resource {String href,key,etag="",ics;}
  /** The result of listing a calendar: every resource with its version. {@code complete} is false if the server said the list was cut short. */
  static final class Listing {final List<Resource> items=new ArrayList<>();boolean complete=true;}
  static final class Account {
    String principal="",home="";
    final Set<String> addresses=new LinkedHashSet<>();   // email addresses (lower case)
    final Set<String> ids=new LinkedHashSet<>();          // urn:uuid:, urn:x-uid: and principal paths (lower case)
    final List<Calendar> calendars=new ArrayList<>();
    Set<String> self(){Set<String> s=new HashSet<>(addresses);s.addAll(ids);return s;}
  }

  final String user,pass;final URL start;final boolean test;
  String userAgent="Glint/1.0 (Android; CalDAV read-only)";

  CalDav(String user,String pass){this(ICLOUD,user,pass);}
  CalDav(String start,String user,String pass){
    try{this.start=new URL(start);}catch(MalformedURLException e){throw new IllegalArgumentException(e);}
    this.user=user;this.pass=pass;this.test=Http.loopback(this.start.getHost());
  }

  /** Credentials and requests go only here. */
  boolean allowed(URL u){
    String h=u.getHost().toLowerCase(Locale.ROOT);
    if(test)return Http.loopback(h);
    if(!u.getProtocol().equals("https")||(u.getPort()!=-1&&u.getPort()!=443))return false;
    return h.equals("icloud.com")||h.endsWith(".icloud.com");
  }

  // ---------------- Requests ----------------

  Http.Response request(String method,URL url,int depth,String xml)throws IOException{
    for(int hop=0;hop<6;hop++){
      if(!allowed(url))throw new IOException("Refusing to send your sign-in to "+url.getHost());
      Map<String,String> h=new LinkedHashMap<>();
      h.put("Authorization","Basic "+Base64.getEncoder().encodeToString((user+":"+pass).getBytes(StandardCharsets.UTF_8)));
      h.put("User-Agent",userAgent);
      if(depth>=0)h.put("Depth",String.valueOf(depth));
      if(xml!=null)h.put("Content-Type","application/xml; charset=utf-8");
      Http.Response r=Http.send(method,url,h,xml==null?null:xml.getBytes(StandardCharsets.UTF_8));
      if(r.code==301||r.code==302||r.code==303||r.code==307||r.code==308){
        String loc=r.header("location");if(loc==null)return r;
        url=new URL(url,loc);continue;
      }
      if(r.code==401)throw new AuthException("iCloud didn't accept the Apple ID or app-specific password");
      if(r.code==403)throw new Refused("iCloud refused the request");
      if(r.code==429||r.code==503)throw new RetryLater(retryAfter(r.header("retry-after")));
      return r;
    }
    throw new IOException("Too many redirects");
  }

  /** Retry-After as seconds or an HTTP date; 15 minutes if absent, capped at 6 hours. */
  static long retryAfter(String v){
    long s=900;
    if(v!=null)try{s=Long.parseLong(v.trim());}catch(NumberFormatException e){
      try{SimpleDateFormat f=new SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz",Locale.US);s=(f.parse(v.trim()).getTime()-System.currentTimeMillis())/1000;}catch(Exception ignored){}
    }
    return Math.max(60,Math.min(6*3600,s));
  }

  static final String PRINCIPAL="<?xml version=\"1.0\" encoding=\"utf-8\"?><d:propfind xmlns:d=\"DAV:\"><d:prop><d:current-user-principal/></d:prop></d:propfind>";
  static final String HOME="<?xml version=\"1.0\" encoding=\"utf-8\"?><d:propfind xmlns:d=\"DAV:\" xmlns:c=\"urn:ietf:params:xml:ns:caldav\"><d:prop><c:calendar-home-set/><c:calendar-user-address-set/><d:displayname/></d:prop></d:propfind>";
  static final String LIST="<?xml version=\"1.0\" encoding=\"utf-8\"?><d:propfind xmlns:d=\"DAV:\" xmlns:c=\"urn:ietf:params:xml:ns:caldav\" xmlns:cs=\"http://calendarserver.org/ns/\" xmlns:a=\"http://apple.com/ns/ical/\"><d:prop><d:resourcetype/><d:displayname/><c:supported-calendar-component-set/><a:calendar-color/><a:calendar-order/><cs:getctag/><d:sync-token/><d:current-user-privilege-set/></d:prop></d:propfind>";

  /** Finds the principal, the calendar home and every calendar that holds events. */
  Account discover()throws IOException{
    Account a=new Account();
    URL principal=null;
    // iCloud answers PROPFIND / directly; /.well-known/caldav (which it also answers with 207, not a redirect) is the fallback.
    for(String path:new String[]{"/","/.well-known/caldav"}){
      URL u=new URL(start,path);
      Http.Response r=request("PROPFIND",u,0,PRINCIPAL);
      if(r.code==207){Doc d=new Doc(r.body,u);String href=d.firstHref("current-user-principal");if(href!=null){principal=new URL(u,href);break;}}
    }
    if(principal==null)throw new IOException("iCloud didn't say where your calendars are");
    a.principal=principal.toString();
    Http.Response r=request("PROPFIND",principal,0,HOME);   // never Depth 1 on the principal: iCloud answers 400
    if(r.code!=207)throw new IOException("iCloud answered "+r.code+" for your account");
    Doc d=new Doc(r.body,principal);
    String home=d.firstHref("calendar-home-set");if(home==null)throw new IOException("iCloud didn't list a calendar home");
    URL homeUrl=new URL(principal,home);
    if(!allowed(homeUrl))throw new IOException("Unexpected calendar host "+homeUrl.getHost());
    a.home=homeUrl.toString();
    for(String h:d.hrefs("calendar-user-address-set")){
      String s=h.trim().toLowerCase(Locale.ROOT);
      if(s.startsWith("mailto:"))a.addresses.add(s.substring(7));
      else if(s.startsWith("urn:"))a.ids.add(s);
      else if(s.startsWith("/")||s.startsWith("http"))a.ids.add(key(principal,h));
    }
    a.ids.add(key(principal,principal.toString()));
    a.addresses.add(user.trim().toLowerCase(Locale.ROOT));
    a.calendars.addAll(calendars(homeUrl));
    return a;
  }

  List<Calendar> calendars(URL home)throws IOException{
    Http.Response r=request("PROPFIND",home,1,LIST);
    if(r.code!=207)throw new IOException("iCloud answered "+r.code+" listing calendars");
    List<Calendar> out=new ArrayList<>();
    Doc d=new Doc(r.body,home);
    for(Element resp:d.responses()){
      Element prop=d.okProp(resp);if(prop==null)continue;
      Element rt=child(prop,DAV,"resourcetype");
      if(rt==null||child(rt,CAL,"calendar")==null)continue;   // inbox, outbox, notifications, the home itself
      Element comps=child(prop,CAL,"supported-calendar-component-set");
      if(comps!=null){
        boolean events=false;NodeList cs=comps.getElementsByTagNameNS(CAL,"comp");
        for(int i=0;i<cs.getLength();i++)if("VEVENT".equalsIgnoreCase(((Element)cs.item(i)).getAttribute("name")))events=true;
        if(!events)continue;   // Reminders lists (VTODO only)
      }
      String href=d.href(resp);if(href==null)continue;
      Calendar c=new Calendar();
      c.key=key(home,href);c.url=onHost(home,href);
      c.name=text(child(prop,DAV,"displayname"));if(c.name.isEmpty())c.name="Calendar";
      c.color=color(text(child(prop,APPLE,"calendar-color")));
      try{c.order=Integer.parseInt(text(child(prop,APPLE,"calendar-order")));}catch(NumberFormatException ignored){}
      c.ctag=text(child(prop,CS,"getctag"));c.syncToken=text(child(prop,DAV,"sync-token"));
      Element priv=child(prop,DAV,"current-user-privilege-set");
      if(priv!=null)c.readOnly=priv.getElementsByTagNameNS(DAV,"write").getLength()==0&&priv.getElementsByTagNameNS(DAV,"all").getLength()==0&&priv.getElementsByTagNameNS(DAV,"write-content").getLength()==0;
      out.add(c);
    }
    out.sort((x,y)->Integer.compare(x.order,y.order));
    return out;
  }

  /** Every event resource that touches [from, to), with its ETag but no data. Series that recur into the window are listed too. */
  Listing list(Calendar c,long from,long to)throws IOException{
    URL url=new URL(c.url);
    String xml="<?xml version=\"1.0\" encoding=\"utf-8\"?><c:calendar-query xmlns:d=\"DAV:\" xmlns:c=\"urn:ietf:params:xml:ns:caldav\"><d:prop><d:getetag/></d:prop>"
      +"<c:filter><c:comp-filter name=\"VCALENDAR\"><c:comp-filter name=\"VEVENT\"><c:time-range start=\""+utc(from)+"\" end=\""+utc(to)+"\"/></c:comp-filter></c:comp-filter></c:filter></c:calendar-query>";
    Http.Response r=request("REPORT",url,1,xml);
    if(r.code!=207)throw new IOException("iCloud answered "+r.code+" for "+c.name);
    Listing out=new Listing();
    Doc d=new Doc(r.body,url);
    for(Element resp:d.responses()){
      String href=d.href(resp);if(href==null)continue;
      String key=key(url,href);
      if(same(key,c.key)){   // the calendar itself; a non-2xx status here (e.g. 507) means the list was truncated
        String st=text(child(resp,DAV,"status"));if(!st.isEmpty()&&!ok(st))out.complete=false;
        continue;
      }
      Element prop=d.okProp(resp);if(prop==null)continue;   // 404 entries
      Resource res=new Resource();res.key=key;res.href=new URL(url,href).getPath();res.etag=text(child(prop,DAV,"getetag"));
      out.items.add(res);
    }
    return out;
  }

  /** Fetches the data for these resources (calendar-multiget, at most {@link #BATCH} per request). Unfetchable ones are left without data. */
  void fetch(Calendar c,List<Resource> wanted)throws IOException{
    URL url=new URL(c.url);
    Map<String,Resource> byKey=new HashMap<>();for(Resource w:wanted)byKey.put(w.key,w);
    StringBuilder sb=new StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?><c:calendar-multiget xmlns:d=\"DAV:\" xmlns:c=\"urn:ietf:params:xml:ns:caldav\"><d:prop><d:getetag/><c:calendar-data/></d:prop>");
    for(Resource w:wanted)sb.append("<d:href>").append(escape(w.href)).append("</d:href>");   // path only: iCloud 404s absolute links here
    sb.append("</c:calendar-multiget>");
    Http.Response r=request("REPORT",url,1,sb.toString());
    if(r.code!=207)throw new IOException("iCloud answered "+r.code+" fetching events");
    Doc d=new Doc(r.body,url);
    for(Element resp:d.responses()){
      String href=d.href(resp);if(href==null)continue;
      Resource w=byKey.get(key(url,href));if(w==null)continue;
      Element prop=d.okProp(resp);if(prop==null)continue;
      String data=text(child(prop,CAL,"calendar-data"));if(data.isEmpty())continue;
      w.ics=data;String et=text(child(prop,DAV,"getetag"));if(!et.isEmpty())w.etag=et;
    }
  }

  // ---------------- Identity ----------------

  /** The decoded path of a link, resolved against {@code base}: the same for every host iCloud chooses to answer with. */
  static String key(URL base,String href){
    try{
      URL u=new URL(base,href.trim());
      String p=new URI(null,null,u.getPath(),null).getPath();   // normalise, then decode
      try{p=URLDecoder.decode(u.getPath().replace("+","%2B"),"UTF-8");}catch(Exception ignored){}
      if(p.length()>1&&p.endsWith("/"))p=p.substring(0,p.length()-1);
      return p;
    }catch(Exception e){return href.trim();}
  }
  static boolean same(String a,String b){return a!=null&&b!=null&&a.equals(b);}
  /** A request URL for {@code href} on the home host, whatever host the server named. */
  static String onHost(URL home,String href)throws MalformedURLException{
    URL u=new URL(home,href.trim());
    return new URL(home.getProtocol(),home.getHost(),home.getPort(),u.getFile()).toString();
  }
  static boolean ok(String status){return status.matches(".*\\s2\\d\\d(\\s.*|$)");}

  // ---------------- XML ----------------

  /** A parsed multistatus document. */
  static final class Doc {
    final Element root;final URL base;
    Doc(byte[] xml,URL base)throws IOException{
      this.base=base;
      checkProlog(xml);
      try{
        DocumentBuilderFactory f=DocumentBuilderFactory.newInstance();f.setNamespaceAware(true);
        try{f.setExpandEntityReferences(false);}catch(Exception ignored){}
        try{f.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);}catch(Exception ignored){}
        DocumentBuilder b=f.newDocumentBuilder();
        root=b.parse(new ByteArrayInputStream(xml)).getDocumentElement();
      }catch(Exception e){throw new IOException("Couldn't read the server's answer",e);}
    }
    List<Element> responses(){List<Element> out=new ArrayList<>();NodeList n=root.getElementsByTagNameNS(DAV,"response");for(int i=0;i<n.getLength();i++)out.add((Element)n.item(i));return out;}
    String href(Element resp){Element h=child(resp,DAV,"href");return h==null?null:text(h);}
    /** The prop element of the 2xx propstat, or null. */
    Element okProp(Element resp){
      for(Node n=resp.getFirstChild();n!=null;n=n.getNextSibling()){
        if(!(n instanceof Element)||!"propstat".equals(n.getLocalName())||!DAV.equals(n.getNamespaceURI()))continue;
        String st=text(child((Element)n,DAV,"status"));
        if(st.isEmpty()||ok(st))return child((Element)n,DAV,"prop");
      }
      return null;
    }
    String firstHref(String localName){List<String> h=hrefs(localName);return h.isEmpty()?null:h.get(0);}
    List<String> hrefs(String localName){
      List<String> out=new ArrayList<>();
      for(Element resp:responses()){
        Element prop=okProp(resp);if(prop==null)continue;
        for(Node n=prop.getFirstChild();n!=null;n=n.getNextSibling()){
          if(!(n instanceof Element)||!localName.equals(n.getLocalName()))continue;
          NodeList hs=((Element)n).getElementsByTagNameNS(DAV,"href");
          for(int i=0;i<hs.getLength();i++){String s=text((Element)hs.item(i));if(!s.isEmpty())out.add(s);}
        }
      }
      return out;
    }
  }

  /**
   * Rejects a DTD in the prolog (the only place one can declare entities). Event text later in the body, such as an
   * Outlook invitation's "<!DOCTYPE HTML…" inside CDATA calendar-data, is fine.
   */
  static void checkProlog(byte[] xml)throws IOException{
    int n=Math.min(xml.length,8192);String s=new String(xml,0,n,StandardCharsets.UTF_8);
    int i=0;if(s.startsWith("﻿"))i=1;
    while(true){
      while(i<s.length()&&Character.isWhitespace(s.charAt(i)))i++;
      if(s.startsWith("<?",i)){int e=s.indexOf("?>",i+2);if(e<0)return;i=e+2;continue;}
      if(s.startsWith("<!--",i)){int e=s.indexOf("-->",i+4);if(e<0)return;i=e+3;continue;}
      if(s.startsWith("<!",i))throw new IOException("Unexpected XML from the server");
      return;
    }
  }

  static Element child(Element e,String ns,String local){
    if(e==null)return null;
    for(Node n=e.getFirstChild();n!=null;n=n.getNextSibling())if(n instanceof Element&&local.equals(n.getLocalName())&&ns.equals(n.getNamespaceURI()))return (Element)n;
    return null;
  }
  static String text(Element e){return e==null?"":e.getTextContent()==null?"":e.getTextContent().trim();}

  /** Apple colours are #RRGGBB or #RRGGBBAA; Android wants opaque ARGB. 0 when absent. */
  static int color(String s){
    if(s==null)return 0;s=s.trim();if(s.startsWith("#"))s=s.substring(1);
    try{if(s.length()>=6)return 0xFF000000|Integer.parseInt(s.substring(0,6),16);}catch(NumberFormatException ignored){}
    return 0;
  }
  static String utc(long ms){SimpleDateFormat f=new SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'",Locale.ROOT);f.setTimeZone(TimeZone.getTimeZone("UTC"));return f.format(new Date(ms));}
  static String escape(String s){return s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;");}
}
