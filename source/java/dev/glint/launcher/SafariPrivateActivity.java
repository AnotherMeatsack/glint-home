package dev.glint.launcher;

import android.os.Bundle;
import android.webkit.WebView;
import java.io.File;

/**
 * Private Browsing. It runs in its own process (":safari_private") whose WebView uses a separate data directory, so
 * private cookies, storage and cache never mix with normal tabs. Nothing is written to history or the tab list.
 * Closing the last private tab erases that store; leftovers from a killed process are deleted before the WebView
 * starts next time.
 */
public class SafariPrivateActivity extends SafariActivity {
  static boolean prepared;
  static final String SUFFIX="safari_private";

  @Override boolean isPrivate(){return true;}

  @Override protected void onCreate(Bundle state){
    if(!prepared){
      prepared=true;
      // Only this process uses these folders, and no WebView has started in it yet.
      deleteMatching(getDataDir());deleteMatching(getCacheDir());deleteMatching(new File(getCacheDir(),"WebView"));
      try{WebView.setDataDirectorySuffix(SUFFIX);}catch(Exception ignored){}
    }
    super.onCreate(state);
  }
  static void deleteMatching(File dir){File[] fs=dir==null?null:dir.listFiles();if(fs==null)return;for(File f:fs)if(f.getName().contains(SUFFIX))deleteTree(f);}
  static void deleteTree(File f){File[] kids=f.listFiles();if(kids!=null)for(File k:kids)deleteTree(k);f.delete();}
}
