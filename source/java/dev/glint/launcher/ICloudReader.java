package dev.glint.launcher;
import javax.mail.*;
import javax.mail.internet.ContentType;
import com.sun.mail.imap.IMAPSSLStore;
import org.json.*;
import java.util.*;
import java.io.*;

/** IMAP read-only, TLS with hostname verification. No SMTP or message mutation. */
final class ICloudReader {
  interface Operation<T>{T run(Folder folder)throws Exception;}
  static <T>T connected(String user,String pass,Operation<T> operation)throws Exception{
    Properties p=new Properties();
    p.setProperty("mail.imaps.ssl.checkserveridentity","true");
    p.setProperty("mail.imaps.connectiontimeout","12000");p.setProperty("mail.imaps.timeout","15000");p.setProperty("mail.imaps.writetimeout","15000");
    p.setProperty("mail.imaps.peek","true");p.setProperty("mail.imaps.partialfetch","true");p.setProperty("mail.imaps.fetchsize","16384");
    p.setProperty("mail.imaps.ssl.protocols","TLSv1.2 TLSv1.3");
    Session session=Session.getInstance(p);session.setDebug(false);Store store=new IMAPSSLStore(session,null);Folder folder=null;
    try{store.connect("imap.mail.me.com",993,user,pass);folder=store.getFolder("INBOX");folder.open(Folder.READ_ONLY);return operation.run(folder);}
    finally{if(folder!=null&&folder.isOpen())folder.close(false);if(store.isConnected())store.close();}
  }
  static JSONArray headers(String user,String pass)throws Exception{
    return connected(user,pass,f->{JSONArray out=new JSONArray();int total=f.getMessageCount();if(total==0)return out;
      Message[] messages=f.getMessages(Math.max(1,total-19),total);FetchProfile fp=new FetchProfile();fp.add(FetchProfile.Item.ENVELOPE);fp.add(UIDFolder.FetchProfileItem.UID);f.fetch(messages,fp);
      for(int i=messages.length-1;i>=0;i--){Message m=messages[i];Address[] from=m.getFrom();Date date=m.getReceivedDate();
        out.put(new JSONObject().put("uid",((UIDFolder)f).getUID(m)).put("uidvalidity",((UIDFolder)f).getUIDValidity()).put("subject",m.getSubject()==null?"(No subject)":m.getSubject()).put("from",from==null||from.length==0?"Unknown sender":from[0].toString()).put("time",date==null?0:date.getTime()));}
      return out;});
  }
  static String body(String user,String pass,long uid,long validity)throws Exception{
    return connected(user,pass,f->{if(validity<=0||((UIDFolder)f).getUIDValidity()!=validity)throw new IOException("Refresh the inbox before opening this message");Message message=((UIDFolder)f).getMessageByUID(uid);if(message==null)throw new IOException("This message is no longer in the inbox");return plain(message,0);});
  }
  static String plain(Part part,int depth)throws Exception{
    if(depth>6||Part.ATTACHMENT.equalsIgnoreCase(part.getDisposition()))return "";
    if(part.isMimeType("text/plain")||part.isMimeType("text/html")){
      ByteArrayOutputStream out=new ByteArrayOutputStream();boolean truncated=false;
      try(InputStream in=part.getInputStream()){byte[] buffer=new byte[4096];int n;while((n=in.read(buffer))!=-1){int take=Math.min(n,48000-out.size());out.write(buffer,0,take);if(take<n||out.size()>=48000){truncated=true;break;}}}
      String charset=new ContentType(part.getContentType()).getParameter("charset");String value;
      try{value=out.toString(charset==null?"UTF-8":charset);}catch(Exception e){value=out.toString("UTF-8");}
      if(part.isMimeType("text/html"))value=android.text.Html.fromHtml(value,android.text.Html.FROM_HTML_MODE_LEGACY).toString();
      if(value.length()>14000){value=value.substring(0,14000);truncated=true;}
      return value+(truncated?"\n[Message truncated]":"");
    }
    if(part.isMimeType("multipart/*")){
      Multipart multi=(Multipart)part.getContent();StringBuilder all=new StringBuilder();
      for(int i=0;i<multi.getCount();i++){BodyPart child=multi.getBodyPart(i);String text=plain(child,depth+1);if(!text.isEmpty()){if(part.isMimeType("multipart/alternative"))return text;all.append(text).append("\n");if(all.length()>14000)return all.substring(0,14000)+"\n[Message truncated]";}}
      return all.toString();
    }
    return "";
  }
}
