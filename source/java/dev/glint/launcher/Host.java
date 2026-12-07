package dev.glint.launcher;

import android.graphics.Bitmap;
import android.view.View;
import java.util.List;

/** What Home's panels need from the launcher, kept small so each surface stays independent. */
interface Host {
  final class App{final String name,pkg,sub;final String lower;App(String n,String p){this(n,p,"");}App(String n,String p,String s){name=n;pkg=p;sub=s==null?"":s;lower=n.toLowerCase(java.util.Locale.US);}}
  interface IconDone{void done(Bitmap b);}
  List<App> apps();
  void openSettings();
  void openWallpaper();
  SearchPanel beginLibrarySearch(LibraryPanel origin);
  boolean pinned(String pkg);
  void pin(String name,String pkg);
  void launch(String pkg,View from);
  Bitmap cachedIcon(String pkg,int px);
  void icon(String pkg,int px,IconDone done);
  List<CalendarFeed.Event> events();
  void openEvent(CalendarFeed.Event e,View from);
  void ask(String pkg,String text);
  void web(String query);
  int launches(String pkg);
  /**
   * Opens one of Glint's own options; keys are GlintSettingsIndex ids ("reduce_motion", "dock", "undo"...). Until Home
   * maps a key to its own sheet or row, this opens the place each option lives today.
   */
  default void openSetting(String key){if("wallpaper".equals(key))openWallpaper();else openSettings();}
}
