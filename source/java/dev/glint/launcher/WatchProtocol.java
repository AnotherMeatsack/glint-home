package dev.glint.launcher;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.util.*;

/**
 * GlintLink v1, the phone's side of the conversation (watch/PROTOCOL.md): pairing by numeric comparison with a
 * commitment, the per-connection hello handshake and the encrypted session. Pure Java, so WatchLink drives it from
 * Bluetooth and tests/host/WatchLinkTests.java drives it from a simulated watch built on WatchCrypto.
 * One Conn per Bluetooth connection. Not thread-safe: WatchLink calls it from its single worker thread.
 * Failure messages never contain secrets or message contents.
 */
final class WatchProtocol {
  private WatchProtocol(){}
  static final int NONCE=16,PUBLIC_KEY=65;

  /** Anything that must end the connection: bad MAC, failed decryption, replay, wrong step, malformed input. */
  static final class Failure extends Exception {
    private static final long serialVersionUID=1L;
    /** When set, the watch is told why in a plain {"k":"error","why":…} record before the link drops. */
    final String why;
    Failure(String m){this(m,null);}
    Failure(String m,String why){super(m);this.why=why;}
  }

  /** What a connection needs from the phone. */
  interface Host {
    /** Queue one record (WatchLink frames it for the link's MTU). */
    void send(Conn c,byte[] record);
    /** Pairing is only accepted while the owner has the pairing sheet open. */
    boolean pairingOpen();
    /** Show the 6-digit comparison code; the owner then confirms or cancels. */
    void code(Conn c,String code);
    /** Persist the new pairing (it replaces any previous watch). Throwing aborts pairing before pair6 is sent. */
    void paired(Conn c,byte[] root,String id)throws Exception;
    /** The stored pairing, or null when no watch is paired. */
    byte[] root();
    String id();
    /** The encrypted session is up. */
    void ready(Conn c);
    /** The watch started a new hello on a live session (it relaunched): the old session is gone, so anything still
     *  queued under the old keys must be discarded before hello2 is sent. */
    void restarted(Conn c);
    /** A decrypted app message (always has a string "t"). */
    void message(Conn c,Map<String,Object> m);
  }

  enum Phase{IDLE,COMMITTED,COMPARING,HELLO,SESSION,CLOSED}

  static final class Conn {
    final Host host;Phase phase=Phase.IDLE;
    private KeyPair keys;private byte[] pkP,nP;private WatchCrypto.Pairing pairing;private boolean watchConfirmed,ownerConfirmed;
    private byte[] root,helloW,helloP;private WatchCrypto.Channel tx,rx;

    Conn(Host host){this.host=host;}

    boolean secure(){return phase==Phase.SESSION;}
    boolean pairing(){return phase==Phase.COMMITTED||phase==Phase.COMPARING;}
    /** The comparison code while waiting for the owner, else null. */
    String code(){return phase==Phase.COMPARING&&pairing!=null?pairing.code:null;}
    boolean ownerConfirmed(){return ownerConfirmed;}

    /** Handles one complete record from the watch. Throws (and closes) on anything that must drop the link. */
    void receive(byte[] record)throws Failure{
      if(phase==Phase.CLOSED)throw new Failure("closed");
      Map<String,Object> message=null;
      try{
        if(record==null||record.length==0)throw new Failure("empty record");
        if(phase==Phase.SESSION&&record[0]=='{'){
          // A relaunched watch says hello again on the same link: drop the old session and handshake afresh.
          Map<String,Object> m=object(record);
          if(!"hello".equals(m.get("k")))throw new Failure("plain record during session");
          endSession();host.restarted(this);
          hello(m);
        }else if(phase==Phase.SESSION){
          if(record[0]!=0x45)throw new Failure("plain record during session");
          byte[] plain;
          try{plain=rx.open(record);}catch(GeneralSecurityException e){throw new Failure("record rejected");}
          message=object(plain);
          if(!(message.get("t") instanceof String))throw new Failure("message without type");
        }else{
          if(record[0]!='{')throw new Failure("unexpected record");
          Map<String,Object> m=object(record);
          Object k=m.get("k");
          if("pair1".equals(k))pair1();
          else if("pair3".equals(k))pair3(m);
          else if("pair5".equals(k))pair5(m);
          else if("hello".equals(k))hello(m);
          else if("hello3".equals(k))hello3(m);
          else throw new Failure("unexpected handshake step");
        }
      }catch(Failure f){
        if(f.why!=null)try{send(msg("k","error","why",f.why));}catch(RuntimeException ignored){}
        close();throw f;
      }catch(RuntimeException e){close();throw new Failure("malformed record");}
      if(message!=null)host.message(this,message);
    }

    /** The owner tapped Confirm on the phone. pair6 goes out once the watch's pair5 has also verified. */
    void confirm()throws Failure{
      if(phase!=Phase.COMPARING){close();throw new Failure("nothing to confirm");}
      ownerConfirmed=true;
      try{finishPairing();}catch(Failure f){close();throw f;}
    }

    /** Encrypts one app message for the watch. */
    byte[] seal(Map<String,Object> message)throws Failure{
      if(phase!=Phase.SESSION)throw new Failure("no session");
      return tx.seal(WatchCrypto.utf8(Json.write(message)));
    }

    private void endSession(){
      if(tx!=null)wipe(tx.key);if(rx!=null)wipe(rx.key);tx=null;rx=null;
      phase=Phase.IDLE;
    }

    void close(){
      phase=Phase.CLOSED;keys=null;
      wipe(root);wipe(helloW);wipe(helloP);wipe(nP);
      if(pairing!=null)wipe(pairing.root);
      if(tx!=null)wipe(tx.key);if(rx!=null)wipe(rx.key);
      pairing=null;tx=null;rx=null;root=null;
    }

    // ---------------- Pairing ----------------

    private void pair1()throws Failure{
      if(phase!=Phase.IDLE)throw new Failure("pair1 out of order");
      if(!host.pairingOpen())throw new Failure("pairing is closed","pairing-closed");
      keys=WatchCrypto.generate();pkP=WatchCrypto.encode(keys.getPublic());nP=WatchCrypto.random(NONCE);
      phase=Phase.COMMITTED;
      send(msg("k","pair2","c",WatchCrypto.b64(WatchCrypto.commitment(pkP,nP))));
    }

    private void pair3(Map<String,Object> m)throws Failure{
      if(phase!=Phase.COMMITTED)throw new Failure("pair3 out of order");
      if(!host.pairingOpen())throw new Failure("pairing is closed","pairing-closed");
      byte[] pkW=bytes(m,"pk",PUBLIC_KEY,PUBLIC_KEY),nW=bytes(m,"n",NONCE,NONCE);
      byte[] z;
      try{z=WatchCrypto.agree(keys.getPrivate(),pkW);}catch(IllegalArgumentException e){throw new Failure("bad watch key");}
      pairing=WatchCrypto.pairing(z,pkW,pkP,nW,nP);wipe(z);keys=null;
      phase=Phase.COMPARING;
      send(msg("k","pair4","pk",WatchCrypto.b64(pkP),"n",WatchCrypto.b64(nP)));
      host.code(this,pairing.code);
    }

    private void pair5(Map<String,Object> m)throws Failure{
      if(phase!=Phase.COMPARING||watchConfirmed)throw new Failure("pair5 out of order");
      byte[] mac=bytes(m,"mac",32,32);
      if(!WatchCrypto.same(mac,WatchCrypto.hmac(pairing.root,WatchCrypto.utf8("watch confirm"))))throw new Failure("watch confirmation failed");
      watchConfirmed=true;
      finishPairing();
    }

    private void finishPairing()throws Failure{
      if(!watchConfirmed||!ownerConfirmed)return;
      try{host.paired(this,pairing.root.clone(),pairing.id);}catch(Exception e){throw new Failure("pairing could not be saved");}
      send(msg("k","pair6","mac",WatchCrypto.b64(WatchCrypto.hmac(pairing.root,WatchCrypto.utf8("phone confirm"))),"id",pairing.id));
      wipe(pairing.root);pairing=null;watchConfirmed=false;ownerConfirmed=false;
      phase=Phase.IDLE;   // the watch may say hello on this same connection
    }

    // ---------------- Session ----------------

    private void hello(Map<String,Object> m)throws Failure{
      if(phase!=Phase.IDLE)throw new Failure("hello out of order");
      byte[] k=host.root();String id=host.id();
      if(k==null||id==null)throw new Failure("no watch is paired","unpaired");
      if(!id.equals(m.get("id")))throw new Failure("unknown watch","unpaired");
      wipe(root);wipe(helloW);wipe(helloP);
      root=k.clone();helloW=bytes(m,"n",NONCE,NONCE);helloP=WatchCrypto.random(NONCE);
      phase=Phase.HELLO;
      send(msg("k","hello2","n",WatchCrypto.b64(helloP),"mac",WatchCrypto.b64(WatchCrypto.hmac(root,WatchCrypto.utf8("hello2"),helloW,helloP))));
    }

    private void hello3(Map<String,Object> m)throws Failure{
      if(phase!=Phase.HELLO)throw new Failure("hello3 out of order");
      byte[] mac=bytes(m,"mac",32,32);
      if(!WatchCrypto.same(mac,WatchCrypto.hmac(root,WatchCrypto.utf8("hello3"),helloW,helloP)))throw new Failure("session MAC failed");
      byte[][] k=WatchCrypto.session(root,helloW,helloP);
      rx=new WatchCrypto.Channel(k[0],1);tx=new WatchCrypto.Channel(k[1],2);
      wipe(root);root=null;
      phase=Phase.SESSION;
      host.ready(this);
    }

    private void send(Map<String,Object> m){host.send(this,WatchCrypto.utf8(Json.write(m)));}
  }

  // ---------------- Helpers ----------------

  static void wipe(byte[] b){if(b!=null)Arrays.fill(b,(byte)0);}

  @SuppressWarnings("unchecked")
  static Map<String,Object> object(byte[] utf8)throws Failure{
    Object o=Json.parse(new String(utf8,StandardCharsets.UTF_8));
    if(!(o instanceof Map))throw new Failure("not an object");
    return (Map<String,Object>)o;
  }
  static byte[] bytes(Map<String,Object> m,String key,int min,int max)throws Failure{
    Object v=m.get(key);if(!(v instanceof String))throw new Failure("missing field");
    byte[] b;try{b=WatchCrypto.unb64((String)v);}catch(IllegalArgumentException e){throw new Failure("bad base64");}
    if(b.length<min||b.length>max)throw new Failure("bad length");
    return b;
  }
  /** A JSON object from alternating keys and values; null values are left out. Keys are sorted on output. */
  static Map<String,Object> msg(Object... kv){
    TreeMap<String,Object> m=new TreeMap<>();
    for(int i=0;i+1<kv.length;i+=2){Object v=kv[i+1];if(v instanceof Integer||v instanceof Short||v instanceof Byte)v=((Number)v).longValue();if(v!=null)m.put((String)kv[i],v);}
    return m;
  }

  /** Chunks for a link with this ATT MTU: MTU − 3, never more than an attribute value can hold. */
  static List<byte[]> chunks(byte[] record,int mtu){return WatchCrypto.frame(record,Math.min(512,Math.max(23,mtu)-3));}

  // ---------------- App messages (P→W) ----------------

  static Map<String,Object> note(String id,String app,String title,String text,long time){return msg("t","note","id",id,"app",app,"title",title,"text",text,"time",time);}
  static Map<String,Object> gone(String id){return msg("t","gone","id",id);}
  static Map<String,Object> notes(List<Map<String,Object>> list){return msg("t","notes","list",new ArrayList<Object>(list));}
  /** event and media are left out when absent. */
  static Map<String,Object> status(int battery,boolean charging,String eventTitle,long eventWhen,String mediaTitle,String mediaArtist,boolean playing,String mediaApp){
    return msg("t","status","battery",battery,"charging",charging,
      "event",eventTitle==null?null:msg("title",eventTitle,"when",eventWhen),
      "media",mediaTitle==null?null:msg("title",mediaTitle,"artist",mediaArtist==null?"":mediaArtist,"playing",playing,"app",mediaApp==null?"":mediaApp));
  }
  static String str(Map<String,Object> m,String key){Object v=m.get(key);return v instanceof String?(String)v:null;}

  // ---------------- Minimal JSON (org.json isn't on the host test classpath) ----------------

  static final class Json {
    private Json(){}
    static String write(Object o){StringBuilder b=new StringBuilder();write(b,o);return b.toString();}
    @SuppressWarnings("unchecked")
    private static void write(StringBuilder b,Object o){
      if(o==null)b.append("null");
      else if(o instanceof String)string(b,(String)o);
      else if(o instanceof Boolean)b.append(o);
      else if(o instanceof Integer||o instanceof Long||o instanceof Short||o instanceof Byte)b.append(((Number)o).longValue());
      else if(o instanceof Number){double d=((Number)o).doubleValue();if(Double.isNaN(d)||Double.isInfinite(d))b.append("null");else if(d==Math.rint(d)&&Math.abs(d)<1e15)b.append((long)d);else b.append(d);}
      else if(o instanceof Map){
        b.append('{');boolean first=true;
        for(Map.Entry<String,Object> e:new TreeMap<>((Map<String,Object>)o).entrySet()){if(!first)b.append(',');first=false;string(b,e.getKey());b.append(':');write(b,e.getValue());}
        b.append('}');
      }else if(o instanceof Collection){
        b.append('[');boolean first=true;for(Object x:(Collection<Object>)o){if(!first)b.append(',');first=false;write(b,x);}b.append(']');
      }else string(b,o.toString());
    }
    private static void string(StringBuilder b,String s){
      b.append('"');
      for(int i=0;i<s.length();i++){
        char c=s.charAt(i);
        switch(c){
          case '"':b.append("\\\"");break;case '\\':b.append("\\\\");break;
          case '\n':b.append("\\n");break;case '\r':b.append("\\r");break;case '\t':b.append("\\t");break;
          case '\b':b.append("\\b");break;case '\f':b.append("\\f");break;
          default:if(c<0x20)b.append(String.format(Locale.ROOT,"\\u%04x",(int)c));else b.append(c);
        }
      }
      b.append('"');
    }

    static Object parse(String s)throws Failure{
      Parser p=new Parser(s);p.space();Object v=p.value(0);p.space();
      if(p.i!=s.length())throw new Failure("trailing data");
      return v;
    }
    private static final class Parser {
      final String s;int i;Parser(String s){this.s=s;}
      void space(){while(i<s.length()&&" \t\r\n".indexOf(s.charAt(i))>=0)i++;}
      char peek()throws Failure{if(i>=s.length())throw new Failure("truncated JSON");return s.charAt(i);}
      void expect(char c)throws Failure{if(peek()!=c)throw new Failure("bad JSON");i++;}
      Object value(int depth)throws Failure{
        if(depth>32)throw new Failure("JSON too deep");
        char c=peek();
        if(c=='{'){
          i++;TreeMap<String,Object> m=new TreeMap<>();space();
          if(peek()=='}'){i++;return m;}
          while(true){space();String k=string();space();expect(':');space();m.put(k,value(depth+1));space();char d=peek();i++;if(d=='}')return m;if(d!=',')throw new Failure("bad JSON");}
        }
        if(c=='['){
          i++;ArrayList<Object> l=new ArrayList<>();space();
          if(peek()==']'){i++;return l;}
          while(true){space();l.add(value(depth+1));space();char d=peek();i++;if(d==']')return l;if(d!=',')throw new Failure("bad JSON");}
        }
        if(c=='"')return string();
        if(s.startsWith("true",i)){i+=4;return Boolean.TRUE;}
        if(s.startsWith("false",i)){i+=5;return Boolean.FALSE;}
        if(s.startsWith("null",i)){i+=4;return null;}
        if(c=='-'||(c>='0'&&c<='9'))return number();
        throw new Failure("bad JSON");
      }
      String string()throws Failure{
        expect('"');StringBuilder b=new StringBuilder();
        while(true){
          char c=peek();i++;
          if(c=='"')return b.toString();
          if(c=='\\'){
            char e=peek();i++;
            switch(e){
              case '"':b.append('"');break;case '\\':b.append('\\');break;case '/':b.append('/');break;
              case 'b':b.append('\b');break;case 'f':b.append('\f');break;case 'n':b.append('\n');break;case 'r':b.append('\r');break;case 't':b.append('\t');break;
              case 'u':if(i+4>s.length())throw new Failure("bad escape");try{b.append((char)Integer.parseInt(s.substring(i,i+4),16));}catch(NumberFormatException x){throw new Failure("bad escape");}i+=4;break;
              default:throw new Failure("bad escape");
            }
          }else if(c<0x20)throw new Failure("control character in string");
          else b.append(c);
        }
      }
      Object number()throws Failure{
        int start=i;if(peek()=='-')i++;
        while(i<s.length()&&"0123456789.eE+-".indexOf(s.charAt(i))>=0)i++;
        String n=s.substring(start,i);
        try{
          if(n.indexOf('.')<0&&n.indexOf('e')<0&&n.indexOf('E')<0)return Long.parseLong(n);
          return Double.parseDouble(n);
        }catch(NumberFormatException e){throw new Failure("bad number");}
      }
    }
  }
}
