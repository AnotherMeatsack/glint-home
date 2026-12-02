package dev.glint.launcher;

import android.os.Bundle;
import android.webkit.WebView;

/**
 * Safari's Work profile: its own process with its own WebView data (cookies, logins, site data), history and tabs,
 * so work accounts stay signed in here and personal ones in the normal Safari. Bookmarks are shared.
 */
public class SafariWorkActivity extends SafariActivity {
  static boolean prepared;
  @Override boolean isWork(){return true;}
  @Override protected void onCreate(Bundle state){
    if(!prepared){prepared=true;SafariStore.profile="work";try{WebView.setDataDirectorySuffix("safari_work");}catch(Exception ignored){}}
    super.onCreate(state);
  }
}
