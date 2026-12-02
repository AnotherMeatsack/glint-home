package dev.glint.launcher;

import android.graphics.Bitmap;
import android.os.Bundle;
import java.util.HashMap;

/** One tab: its address and title (persisted), its live WebView while it is kept warm, and its snapshots. */
final class SafariTab {
  static long nextId=System.currentTimeMillis();
  final long id;String url,title;
  SafariWeb web;               // null while the tab sleeps (or shows the start page)
  Bundle state;                // back/forward list kept when a sleeping tab's WebView was released
  Bitmap shot;                 // last snapshot for the tab overview and swipes
  boolean desktop,external,loading,secure=true;int progress;String error,errorUrl;long used=System.currentTimeMillis();
  /** Trackers refused on the current page (Prevent Cross-Site Tracking). Written from WebView threads. */
  final java.util.concurrent.atomic.AtomicInteger blocked=new java.util.concurrent.atomic.AtomicInteger();final java.util.Set<String> blockedSites=java.util.Collections.synchronizedSet(new java.util.TreeSet<>());
  int themeColor;              // the page's theme-color, for the status bar strip (0 = none)
  SafariTab opener;            // the tab whose page opened this one with window.open / target=_blank
  /** Snapshots of earlier pages in this tab's history, by back/forward index, for the interactive back swipe. */
  final HashMap<Integer,Bitmap> pages=new HashMap<>();final HashMap<Integer,String> pageUrls=new HashMap<>();

  SafariTab(String url,String title){this(++nextId,url,title);}
  SafariTab(long id,String url,String title){this.id=id;this.url=url;this.title=title;if(id>nextId)nextId=id;}

  boolean blank(){return url==null||url.isEmpty();}
  String label(){if(blank())return "Start Page";return title==null||title.trim().isEmpty()?SafariStore.displayHost(url):title.trim();}

  void keepPage(int index,String pageUrl,Bitmap b){
    if(b==null)return;pages.put(index,b);pageUrls.put(index,pageUrl);
    // Keep the few nearest pages only.
    if(pages.size()>5){int far=-1,dist=-1;for(int k:pages.keySet()){int dd=Math.abs(k-index);if(dd>dist){dist=dd;far=k;}}pages.remove(far);pageUrls.remove(far);}
  }
  Bitmap page(int index,String pageUrl){Bitmap b=pages.get(index);String u=pageUrls.get(index);return b!=null&&u!=null&&SafariStore.key(u).equals(SafariStore.key(pageUrl))?b:null;}
  void forgetPages(){pages.clear();pageUrls.clear();}
}
