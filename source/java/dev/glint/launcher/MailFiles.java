package dev.glint.launcher;

import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;
import java.io.*;

/** Read-only, non-exported provider for downloaded attachments; other apps get one-time grants to a single file. */
public class MailFiles extends ContentProvider {
  static final String AUTHORITY="dev.glint.launcher.mailfiles";
  static Uri uri(Context c,File f){File root=new File(c.getCacheDir(),"mail-files");String rel=root.toURI().relativize(f.toURI()).getPath();return new Uri.Builder().scheme("content").authority(AUTHORITY).encodedPath("/"+Uri.encode(rel,"/")).build();}
  File file(Uri u)throws FileNotFoundException{
    File root=new File(getContext().getCacheDir(),"mail-files");File f=new File(root,u.getPath()==null?"":u.getPath());
    try{if(!f.getCanonicalPath().startsWith(root.getCanonicalPath()+File.separator)||!f.isFile())throw new FileNotFoundException();}catch(IOException e){throw new FileNotFoundException();}
    return f;
  }
  @Override public boolean onCreate(){return true;}
  @Override public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{if(!"r".equals(mode))throw new SecurityException("read only");return ParcelFileDescriptor.open(file(uri),ParcelFileDescriptor.MODE_READ_ONLY);}
  @Override public String getType(Uri uri){String n=uri.getLastPathSegment();int dot=n==null?-1:n.lastIndexOf('.');String t=dot<0?null:MimeTypeMap.getSingleton().getMimeTypeFromExtension(n.substring(dot+1).toLowerCase(java.util.Locale.US));return t==null?"application/octet-stream":t;}
  @Override public Cursor query(Uri uri,String[] projection,String selection,String[] args,String sort){
    File f;try{f=file(uri);}catch(FileNotFoundException e){return null;}
    MatrixCursor c=new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE});c.addRow(new Object[]{f.getName(),f.length()});return c;
  }
  @Override public Uri insert(Uri uri,ContentValues v){throw new UnsupportedOperationException();}
  @Override public int delete(Uri uri,String s,String[] a){return 0;}
  @Override public int update(Uri uri,ContentValues v,String s,String[] a){return 0;}
}
