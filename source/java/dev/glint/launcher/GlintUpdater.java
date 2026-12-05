package dev.glint.launcher;

import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** Explicit, signed in-place updates. Public GitHub feed and an optional private tailnet feed are separate. */
final class GlintUpdater {
  static final String PUBLIC_FEED="https://github.com/AnotherMeatsack/glint-home/releases/latest/download/update.json";
  static final int MAX_APK=50*1024*1024;
  static final class Release {
    final String name,pkg,url,sha;final long code,size;
    Release(String name,String pkg,String url,String sha,long code,long size){this.name=name;this.pkg=pkg;this.url=url;this.sha=sha;this.code=code;this.size=size;}
  }
  interface Progress {void bytes(long done,long total);}
  static String feed(Context c){return Edition.PERSONAL?c.getSharedPreferences("glint_updates",0).getString("private_feed",""):PUBLIC_FEED;}
  static PackageInfo installed(Context c)throws PackageManager.NameNotFoundException{return c.getPackageManager().getPackageInfo(c.getPackageName(),PackageManager.GET_SIGNING_CERTIFICATES);}
  static String version(Context c){try{return installed(c).versionName;}catch(Exception e){return "";}}
  static File directory(Context c){File dir=new File(c.getCacheDir(),"updates");dir.mkdirs();return dir;}
  static File apk(Context c){return new File(directory(c),"Glint.apk");}
  static boolean sameOrigin(URI a,URI b){return Objects.equals(a.getScheme(),b.getScheme())&&Objects.equals(a.getHost(),b.getHost())&&a.getPort()==b.getPort();}
  static boolean privateFeed(URI uri){String host=uri.getHost();if(!"https".equals(uri.getScheme())||host==null||uri.getUserInfo()!=null)return false;if(host.endsWith(".ts.net")||host.endsWith(".local"))return true;try{if(!host.matches("[0-9.]+"))return false;java.net.InetAddress address=java.net.InetAddress.getByName(host);return address.isSiteLocalAddress()||address.isLoopbackAddress();}catch(Exception e){return false;}}
  static boolean githubAsset(URI uri){return "https".equals(uri.getScheme())&&"github.com".equals(uri.getHost())&&(uri.getPort()==-1||uri.getPort()==443)&&uri.getUserInfo()==null&&uri.getPath()!=null&&uri.getPath().startsWith("/AnotherMeatsack/glint-home/releases/");}
  static void validateFeed(String url)throws IOException {
    try{URI uri=URI.create(url);if(!githubAsset(uri)&&!(Edition.PERSONAL&&privateFeed(uri)))throw new IOException("Update source is not supported");}catch(IllegalArgumentException e){throw new IOException("Update source is not configured");}
  }
  static Release parse(Context c,String raw,String source)throws Exception{
    validateFeed(source);JSONObject json=new JSONObject(raw);String pkg=json.getString("packageName"),name=json.getString("versionName"),url=json.getString("url"),sha=json.getString("sha256").toLowerCase(Locale.ROOT);long code=json.getLong("versionCode"),size=json.getLong("size");
    if(!c.getPackageName().equals(pkg)||!name.matches("[0-9]+(?:\\.[0-9]+){1,3}(?:-[A-Za-z0-9.]+)?")||code<=0||size<=0||size>MAX_APK||!sha.matches("[0-9a-f]{64}"))throw new IOException("This update does not match your Glint build");
    URI origin=URI.create(source),asset=origin.resolve(url);url=asset.toString();
    boolean trusted=githubAsset(origin)?githubAsset(asset):Edition.PERSONAL&&privateFeed(origin)&&sameOrigin(origin,asset)&&asset.getPath()!=null&&asset.getPath().startsWith(origin.getPath().substring(0,origin.getPath().lastIndexOf('/')+1));
    if(!trusted||asset.getUserInfo()!=null||asset.getFragment()!=null||!asset.getPath().endsWith(".apk"))throw new IOException("Update download source is not supported");
    return new Release(name,pkg,url,sha,code,size);
  }
  static boolean allowedRedirect(URI source,URI next){
    if(!"https".equals(next.getScheme())||next.getUserInfo()!=null)return false;
    if(privateFeed(source))return sameOrigin(source,next);
    String host=next.getHost();return "github.com".equals(host)||"release-assets.githubusercontent.com".equals(host)||"objects.githubusercontent.com".equals(host)||"github-releases.githubusercontent.com".equals(host);
  }
  static void privateTLS(Context c,HttpURLConnection connection,URI uri)throws IOException{
    if(!Edition.PERSONAL||!privateFeed(uri))return;
    String pin=c.getSharedPreferences("glint_updates",0).getString("private_tls_pin","");
    if(pin.isEmpty()){if(uri.getHost().endsWith(".ts.net"))return;throw new IOException("Private update certificate is not configured");}
    try{
      javax.net.ssl.TrustManager[] trust={new javax.net.ssl.X509TrustManager(){
        public java.security.cert.X509Certificate[] getAcceptedIssuers(){return new java.security.cert.X509Certificate[0];}
        public void checkClientTrusted(java.security.cert.X509Certificate[] chain,String type)throws java.security.cert.CertificateException{throw new java.security.cert.CertificateException("Client certificates are not accepted");}
        public void checkServerTrusted(java.security.cert.X509Certificate[] chain,String type)throws java.security.cert.CertificateException{
          try{if(chain==null||chain.length==0)throw new Exception();chain[0].checkValidity();byte[] hash=MessageDigest.getInstance("SHA-256").digest(chain[0].getEncoded());StringBuilder value=new StringBuilder();for(byte b:hash)value.append(String.format(Locale.ROOT,"%02x",b));if(!pin.equals(value.toString()))throw new Exception();}catch(Exception e){throw new java.security.cert.CertificateException("Private update server certificate changed");}
        }
      }};
      javax.net.ssl.SSLContext tls=javax.net.ssl.SSLContext.getInstance("TLS");tls.init(null,trust,new SecureRandom());javax.net.ssl.HttpsURLConnection secure=(javax.net.ssl.HttpsURLConnection)connection;secure.setSSLSocketFactory(tls.getSocketFactory());secure.setHostnameVerifier((host,session)->host.equalsIgnoreCase(uri.getHost()));
    }catch(Exception e){throw new IOException("Private update connection could not be secured",e);}
  }
  static HttpURLConnection connect(Context c,String url)throws IOException{
    URI source=URI.create(url),current=source;
    for(int redirects=0;redirects<6;redirects++){
      HttpURLConnection connection=(HttpURLConnection)current.toURL().openConnection();connection.setConnectTimeout(15000);connection.setReadTimeout(20000);connection.setInstanceFollowRedirects(false);connection.setRequestProperty("User-Agent","Glint-Updater");connection.setRequestProperty("Accept","application/octet-stream, application/json");
      privateTLS(c,connection,current);int status=connection.getResponseCode();
      if(status==200)return connection;
      if(status==301||status==302||status==303||status==307||status==308){String location=connection.getHeaderField("Location");connection.disconnect();if(location==null)throw new IOException("Update server returned an invalid redirect");URI next=current.resolve(location);if(!allowedRedirect(source,next))throw new IOException("Update server redirected to an unsupported source");current=next;continue;}
      connection.disconnect();throw new IOException(status==404?"No update has been published for this build yet":"Update server is unavailable ("+status+")");
    }
    throw new IOException("Update server redirected too many times");
  }
  static Release check(Context c)throws Exception{
    String source=feed(c);if(source.isEmpty())throw new IOException("Private updates are not configured on this phone");validateFeed(source);
    String raw;try{raw=readManifest(c,source);}catch(IOException first){String fallback=Edition.PERSONAL?c.getSharedPreferences("glint_updates",0).getString("private_feed_fallback",""):"";if(fallback.isEmpty())throw first;validateFeed(fallback);if(!privateFeed(URI.create(fallback)))throw first;source=fallback;raw=readManifest(c,source);}
    Release release=parse(c,raw,source);c.getSharedPreferences("glint_updates",0).edit().putLong("checked_at",System.currentTimeMillis()).putLong("latest_code",release.code).putString("latest_name",release.name).apply();return release;
  }
  static String readManifest(Context c,String source)throws IOException{HttpURLConnection connection=connect(c,source);try(InputStream in=connection.getInputStream()){return new String(HomeImport.read(in,65536),StandardCharsets.UTF_8);}finally{connection.disconnect();}}
  static String sha(File file)throws Exception{MessageDigest digest=MessageDigest.getInstance("SHA-256");try(InputStream in=new FileInputStream(file)){byte[] bytes=new byte[65536];for(int n;(n=in.read(bytes))!=-1;)digest.update(bytes,0,n);}StringBuilder out=new StringBuilder();for(byte b:digest.digest())out.append(String.format(Locale.ROOT,"%02x",b));return out.toString();}
  static Set<String> signers(PackageInfo info)throws Exception{
    if(info==null||info.signingInfo==null)throw new IOException("The update signature could not be read");Set<String> result=new HashSet<>();for(android.content.pm.Signature signature:info.signingInfo.getApkContentsSigners()){byte[] hash=MessageDigest.getInstance("SHA-256").digest(signature.toByteArray());result.add(android.util.Base64.encodeToString(hash,android.util.Base64.NO_WRAP));}if(result.isEmpty())throw new IOException("The update is not signed");return result;
  }
  static void validate(Context c,File file,Release release)throws Exception{
    if(file.length()!=release.size||!sha(file).equals(release.sha))throw new IOException("The download is incomplete or damaged. Try downloading again.");
    PackageInfo current=installed(c),candidate=c.getPackageManager().getPackageArchiveInfo(file.getPath(),PackageManager.GET_SIGNING_CERTIFICATES);
    if(candidate==null||!c.getPackageName().equals(candidate.packageName)||candidate.getLongVersionCode()!=release.code||!release.name.equals(candidate.versionName)||candidate.getLongVersionCode()<=current.getLongVersionCode())throw new IOException("This APK is not a newer update for your installed Glint");
    if(!signers(current).equals(signers(candidate)))throw new IOException("This APK was signed with a different key. Your installed Glint was kept.");
  }
  static synchronized File download(Context c,Release release,Progress progress)throws Exception{
    File partial=File.createTempFile("glint-",".part",directory(c));HttpURLConnection connection=null;
    try{
      if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
      connection=connect(c,release.url);long advertised=connection.getContentLengthLong();if(advertised>0&&advertised!=release.size)throw new IOException("The update download size changed");long done=0,last=0;
      try(InputStream in=connection.getInputStream();FileOutputStream out=new FileOutputStream(partial)){byte[] bytes=new byte[65536];for(int n;(n=in.read(bytes))!=-1;){if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();done+=n;if(done>release.size||done>MAX_APK)throw new IOException("The update download is larger than expected");out.write(bytes,0,n);if(done-last>262144){progress.bytes(done,release.size);last=done;}}out.getFD().sync();}
      validate(c,partial,release);if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();Files.move(partial.toPath(),apk(c).toPath(),StandardCopyOption.REPLACE_EXISTING);return apk(c);
    }finally{if(connection!=null)connection.disconnect();partial.delete();}
  }
  static Intent installer(Context c){Uri uri=Uri.parse("content://"+c.getPackageName()+".updates/Glint.apk");Intent intent=new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);intent.setClipData(ClipData.newRawUri("Glint update",uri));return intent;}
}
