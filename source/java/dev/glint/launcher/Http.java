package dev.glint.launcher;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.GZIPInputStream;
import javax.net.ssl.*;

/**
 * A small HTTP/1.1 client for CalDAV. Android's HttpURLConnection refuses the WebDAV methods CalDAV needs
 * (PROPFIND, REPORT), so Glint speaks HTTP itself over the platform's TLS:
 * the system trust store, SNI, and hostname verification (both the TLS layer's and an explicit check).
 * Plain HTTP is allowed only to this device's loopback address, which the tests use.
 * Every address the name resolves to is tried in turn; each request has an overall deadline; a sync can be cancelled.
 * Pure Java (no android.*), so the same code is tested on the Mac.
 */
final class Http {
  private Http(){}

  static final int MAX_BODY=8<<20;
  static int connectTimeout=8000,readTimeout=30000,deadlineMs=90000;
  /** Overridable for desktop tests, where the JDK's default verifier rejects everything. */
  static HostnameVerifier verifier=null;
  private static final Set<Socket> ACTIVE=Collections.synchronizedSet(new HashSet<>());

  static final class Response {
    int code;String reason="";final Map<String,String> headers=new HashMap<>();byte[] body=new byte[0];
    String header(String name){return headers.get(name.toLowerCase(Locale.ROOT));}
    String text(){return new String(body,StandardCharsets.UTF_8);}
    boolean ok(){return code>=200&&code<300;}
  }

  static boolean loopback(String host){
    String h=host==null?"":host.toLowerCase(Locale.ROOT);
    return h.equals("127.0.0.1")||h.equals("localhost")||h.equals("::1")||h.equals("[::1]");
  }

  /** Closes every connection in flight (Disconnect, or the system stopping the sync job). */
  static void cancelAll(){synchronized(ACTIVE){for(Socket s:ACTIVE)try{s.close();}catch(IOException ignored){}ACTIVE.clear();}}

  /** Sends one request on a fresh connection ("Connection: close") and reads the whole response. */
  static Response send(String method,URL url,Map<String,String> headers,byte[] body)throws IOException{
    String scheme=url.getProtocol().toLowerCase(Locale.ROOT);
    boolean tls=scheme.equals("https");
    if(!tls&&!(scheme.equals("http")&&loopback(url.getHost())))throw new IOException("Refusing an unencrypted connection to "+url.getHost());
    if(!method.matches("[A-Z]{3,12}"))throw new IOException("Bad method");
    String host=url.getHost();int port=url.getPort()>0?url.getPort():(tls?443:80);
    if(port<1||port>65535)throw new IOException("Bad port");
    String path=url.getFile();if(path==null||path.isEmpty())path="/";
    for(int i=0;i<path.length();i++){char ch=path.charAt(i);if(ch<=0x20||ch==0x7F)throw new IOException("Bad path");}
    long deadline=System.currentTimeMillis()+deadlineMs;
    Socket raw=connect(host,port),sock=raw;
    ACTIVE.add(raw);
    try{
      sock.setSoTimeout(readTimeout);
      if(tls){
        SSLSocketFactory f=HttpsURLConnection.getDefaultSSLSocketFactory();
        SSLSocket ss=(SSLSocket)f.createSocket(sock,host,port,true);
        ACTIVE.add(ss);
        SSLParameters p=ss.getSSLParameters();
        p.setEndpointIdentificationAlgorithm("HTTPS");
        try{p.setServerNames(Collections.singletonList(new SNIHostName(host)));}catch(IllegalArgumentException ignored){}
        ss.setSSLParameters(p);
        ss.startHandshake();
        HostnameVerifier hv=verifier!=null?verifier:HttpsURLConnection.getDefaultHostnameVerifier();
        if(!hv.verify(host,ss.getSession())){ss.close();throw new SSLPeerUnverifiedException("The certificate doesn't belong to "+host);}
        sock=ss;
      }
      OutputStream out=new BufferedOutputStream(sock.getOutputStream());
      StringBuilder h=new StringBuilder(256);
      h.append(method).append(' ').append(path).append(" HTTP/1.1\r\n");
      h.append("Host: ").append(host.contains(":")&&!host.startsWith("[")?"["+host+"]":host);if(url.getPort()>0&&url.getPort()!=(tls?443:80))h.append(':').append(url.getPort());h.append("\r\n");
      h.append("Connection: close\r\nAccept-Encoding: gzip\r\n");
      for(Map.Entry<String,String> e:headers.entrySet()){
        String k=e.getKey(),v=e.getValue();
        if(k.matches(".*[\\r\\n:].*")||v.matches("(?s).*[\\r\\n].*"))throw new IOException("Bad header");
        h.append(k).append(": ").append(v).append("\r\n");
      }
      int len=body==null?0:body.length;
      if(len>0||!method.equals("GET"))h.append("Content-Length: ").append(len).append("\r\n");
      h.append("\r\n");
      out.write(h.toString().getBytes(StandardCharsets.ISO_8859_1));if(len>0)out.write(body);out.flush();
      return read(new BufferedInputStream(new Deadline(sock.getInputStream(),sock,deadline)),method);
    }finally{
      ACTIVE.remove(sock);ACTIVE.remove(raw);
      try{sock.close();}catch(IOException ignored){}
      try{raw.close();}catch(IOException ignored){}
    }
  }

  /** Tries each address the host resolves to (IPv6 and IPv4), so one dead edge address doesn't stall the sync. */
  static Socket connect(String host,int port)throws IOException{
    InetAddress[] all=InetAddress.getAllByName(host);
    IOException last=null;
    for(InetAddress a:all){
      Socket s=new Socket();
      try{s.connect(new InetSocketAddress(a,port),Math.min(connectTimeout,all.length>1?6000:connectTimeout));return s;}
      catch(IOException e){last=e;try{s.close();}catch(IOException ignored){}}
    }
    throw last!=null?last:new UnknownHostException(host);
  }

  /** Enforces an overall deadline on top of the per-read timeout. */
  static final class Deadline extends FilterInputStream {
    final Socket sock;final long deadline;
    Deadline(InputStream in,Socket sock,long deadline){super(in);this.sock=sock;this.deadline=deadline;}
    void arm()throws IOException{long left=deadline-System.currentTimeMillis();if(left<=0)throw new SocketTimeoutException("The server took too long");sock.setSoTimeout((int)Math.max(1,Math.min(readTimeout,left)));}
    @Override public int read()throws IOException{arm();return super.read();}
    @Override public int read(byte[] b,int off,int len)throws IOException{arm();return super.read(b,off,len);}
  }

  static Response read(InputStream in,String method)throws IOException{
    Response r=new Response();
    while(true){
      String status=line(in);if(status==null)throw new EOFException("The server closed the connection");
      String[] parts=status.split(" ",3);
      if(parts.length<2||!parts[0].startsWith("HTTP/"))throw new IOException("Not an HTTP response");
      try{r.code=Integer.parseInt(parts[1]);}catch(NumberFormatException e){throw new IOException("Bad status line");}
      r.reason=parts.length>2?parts[2]:"";r.headers.clear();
      String l;int count=0;
      while((l=line(in))!=null&&!l.isEmpty()){
        if(++count>200)throw new IOException("Too many headers");
        int c=l.indexOf(':');if(c<=0)continue;
        String k=l.substring(0,c).trim().toLowerCase(Locale.ROOT),v=l.substring(c+1).trim();
        r.headers.merge(k,v,(a,b)->a+", "+b);
      }
      if(r.code>=100&&r.code<200)continue;   // 100 Continue and friends
      break;
    }
    if(method.equals("HEAD")||r.code==204||r.code==304){r.body=new byte[0];return r;}
    InputStream body;
    String te=r.header("transfer-encoding"),cl=r.header("content-length");
    if(te!=null&&te.toLowerCase(Locale.ROOT).contains("chunked"))body=new ByteArrayInputStream(chunked(in));
    else if(cl!=null){
      long n;try{n=Long.parseLong(cl.trim().split(",")[0].trim());}catch(NumberFormatException e){throw new IOException("Bad Content-Length");}
      if(n<0||n>MAX_BODY)throw new IOException("Response too large");
      byte[] b=new byte[(int)n];int off=0;while(off<n){int k=in.read(b,off,(int)n-off);if(k<0)throw new EOFException("Response ended early");off+=k;}
      body=new ByteArrayInputStream(b);
    }else body=new ByteArrayInputStream(all(in));
    String ce=r.header("content-encoding");
    if(ce!=null&&ce.toLowerCase(Locale.ROOT).contains("gzip"))body=new GZIPInputStream(body);
    r.body=all(body);
    return r;
  }

  static byte[] chunked(InputStream in)throws IOException{
    ByteArrayOutputStream out=new ByteArrayOutputStream();
    while(true){
      String size=line(in);if(size==null)throw new EOFException("Chunked body ended early");
      int semi=size.indexOf(';');if(semi>=0)size=size.substring(0,semi);
      long n;try{n=Long.parseLong(size.trim(),16);}catch(NumberFormatException e){throw new IOException("Bad chunk size");}
      if(n==0){String t;int count=0;while((t=line(in))!=null&&!t.isEmpty()){if(++count>200)throw new IOException("Too many trailers");}break;}
      if(n<0||n>MAX_BODY-out.size())throw new IOException("Response too large");
      byte[] b=new byte[(int)n];int off=0;while(off<n){int k=in.read(b,off,(int)n-off);if(k<0)throw new EOFException("Chunk ended early");off+=k;}
      out.write(b);line(in);
    }
    return out.toByteArray();
  }

  static byte[] all(InputStream in)throws IOException{
    ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[16384];int n;
    while((n=in.read(b))!=-1){if(out.size()+n>MAX_BODY)throw new IOException("Response too large");out.write(b,0,n);}
    return out.toByteArray();
  }

  /** One CRLF- (or LF-) terminated header line in ISO-8859-1, or null at end of stream. */
  static String line(InputStream in)throws IOException{
    StringBuilder sb=new StringBuilder();int c;
    while((c=in.read())!=-1){
      if(c=='\n'){int n=sb.length();if(n>0&&sb.charAt(n-1)=='\r')sb.setLength(n-1);return sb.toString();}
      sb.append((char)c);if(sb.length()>65536)throw new IOException("Header line too long");
    }
    return sb.length()==0?null:sb.toString();
  }
}
