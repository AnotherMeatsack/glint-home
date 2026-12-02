package dev.glint.launcher;
import org.json.*;
import org.xmlpull.v1.XmlPullParser;
import android.util.Xml;
import javax.net.ssl.HttpsURLConnection;
import java.net.URL;
import java.io.*;

final class NewsReader {
  static final String[] NAMES={"Apple","AI","Android development","Photography","Filmmaking"};
  static final String[] URLS={"https://www.apple.com/newsroom/rss-feed.rss","https://openai.com/news/rss.xml","https://developer.android.com/static/blog/atom.xml","https://petapixel.com/feed/","https://www.cined.com/feed/"};
  static String shortDate(String raw){if(raw.isEmpty())return "";try{return java.time.ZonedDateTime.parse(raw,java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).format(java.time.format.DateTimeFormatter.ofPattern("MMM d",java.util.Locale.US));}catch(Exception ignored){}try{return java.time.ZonedDateTime.parse(raw).format(java.time.format.DateTimeFormatter.ofPattern("MMM d",java.util.Locale.US));}catch(Exception ignored){}return "";}
  static JSONArray feed(int index)throws Exception{
    HttpsURLConnection con=(HttpsURLConnection)new URL(URLS[index]).openConnection();con.setConnectTimeout(10000);con.setReadTimeout(10000);con.setRequestProperty("User-Agent","GlintStudio/2.0 RSS Reader");
    con.setInstanceFollowRedirects(false);
    try{int status=con.getResponseCode();if(status!=200)throw new IOException(NAMES[index]+" feed unavailable ("+status+")");
      byte[] data;try(InputStream in=con.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(out.size()+n>1500000)throw new IOException("Feed too large");out.write(b,0,n);}data=out.toByteArray();}
      XmlPullParser parser=Xml.newPullParser();parser.setInput(new ByteArrayInputStream(data),null);JSONArray items=new JSONArray();JSONObject current=null;String field="";StringBuilder value=new StringBuilder();
      for(int event=parser.getEventType();event!=XmlPullParser.END_DOCUMENT&&items.length()<8;event=parser.next()){
        String name=parser.getName();
        if(event==XmlPullParser.START_TAG){
          if("item".equals(name)||"entry".equals(name))current=new JSONObject();
          if(current!=null&&("title".equals(name)||"link".equals(name)||"pubDate".equals(name)||"published".equals(name))){field=name;value.setLength(0);if("link".equals(name)){String href=parser.getAttributeValue(null,"href");if(href!=null&&href.startsWith("https://"))current.put("link",href);}}
        }else if(event==XmlPullParser.TEXT&&!field.isEmpty())value.append(parser.getText());
        else if(event==XmlPullParser.END_TAG&&current!=null){
          if(name.equals(field)){String text=value.toString().trim();if(!text.isEmpty())current.put(field.equals("pubDate")||field.equals("published")?"date":field,text);field="";}
          if("item".equals(name)||"entry".equals(name)){if(!current.optString("title").isEmpty()&&current.optString("link").startsWith("https://"))items.put(current.put("source",NAMES[index]));current=null;}
        }
      }
      return items;
    }finally{con.disconnect();}
  }
}
