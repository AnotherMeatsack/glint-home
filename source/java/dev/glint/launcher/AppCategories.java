package dev.glint.launcher;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * App Library folders, after iPhone's: Suggestions, Recently Added, then categories ordered by how much you use them.
 *
 * A category comes from, in order: a table of well-known packages (so AI, banking and camera apps land where people
 * expect, whatever they declare); the app's own ApplicationInfo.category; keywords in its package name and label;
 * and finally the vendor (Samsung/Google/Android system tools are Utilities). Glint's own "@…" pseudo-apps are Utilities.
 *
 * The PackageManager half (declared category, first install time, system flag) runs off the main thread once per
 * package and is kept in a static between openings; grouping is cheap and happens on the main thread.
 */
final class AppCategories {
  private AppCategories(){}

  static final String SUGGESTIONS="Suggestions",RECENT="Recently Added";
  static final String SOCIAL="Social",ENTERTAINMENT="Entertainment",CREATIVITY="Creativity",AI="AI",PRODUCTIVITY="Productivity & Finance",
      UTILITIES="Utilities",INFO="Information & Reading",TRAVEL="Travel",HEALTH="Health & Fitness",SHOPPING="Shopping & Food",GAMES="Games",OTHER="Other";
  /** Tie-break order for categories with equal use (and the order on a fresh install). Other is always last. */
  static final String[] ORDER={SOCIAL,PRODUCTIVITY,CREATIVITY,AI,UTILITIES,ENTERTAINMENT,INFO,TRAVEL,HEALTH,SHOPPING,GAMES,OTHER};

  static final class Folder {
    final String name;final ArrayList<Host.App> apps=new ArrayList<>();
    Folder(String n){name=n;}
  }

  /** What PackageManager knows about one package. */
  static final class Info {
    final String folder;final long installed;final boolean system;
    Info(String f,long i,boolean s){folder=f;installed=i;system=s;}
  }

  // ---- Cache ------------------------------------------------------------------------------------------------
  /** Published whole (copy-on-write), so the main thread never sees a half-filled map. */
  private static volatile Map<String,Info> known=Collections.emptyMap();
  private static final ExecutorService WORKER=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"rose-categories");t.setDaemon(true);t.setPriority(Thread.MIN_PRIORITY+1);return t;});
  private static final Handler MAIN=new Handler(Looper.getMainLooper());

  /** True when every app already has its PackageManager info. */
  static boolean fresh(List<Host.App> apps){
    Map<String,Info> k=known;
    for(Host.App a:apps)if(!a.pkg.startsWith("@")&&!k.containsKey(a.pkg))return false;
    return true;
  }

  /** Looks up any apps not yet known (off the main thread), then runs done on the main thread. */
  static void refresh(Context c,List<Host.App> apps,Runnable done){
    Context app=c.getApplicationContext();
    ArrayList<String[]> wanted=new ArrayList<>();for(Host.App a:apps)if(!a.pkg.startsWith("@"))wanted.add(new String[]{a.pkg,a.name});
    try{
      WORKER.execute(()->{
        Map<String,Info> k=known;PackageManager pm=app.getPackageManager();
        HashMap<String,Info> next=null;
        for(String[] w:wanted){
          if(k.containsKey(w[0]))continue;
          if(next==null)next=new HashMap<>(k);
          next.put(w[0],lookup(pm,w[0],w[1]));
        }
        if(next!=null)known=Collections.unmodifiableMap(next);
        if(done!=null)MAIN.post(done);
      });
    }catch(java.util.concurrent.RejectedExecutionException ignored){}
  }

  private static Info lookup(PackageManager pm,String pkg,String label){
    long installed=0;boolean system=false;int declared=ApplicationInfo.CATEGORY_UNDEFINED;boolean game=false;
    try{
      PackageInfo pi=pm.getPackageInfo(pkg,0);installed=pi.firstInstallTime;
      ApplicationInfo ai=pi.applicationInfo;
      if(ai!=null){declared=ai.category;system=(ai.flags&ApplicationInfo.FLAG_SYSTEM)!=0;   // preloaded, even if since updated: its install date is the factory's
        @SuppressWarnings("deprecation") boolean g=(ai.flags&ApplicationInfo.FLAG_IS_GAME)!=0;game=g;}
    }catch(Exception ignored){}
    return new Info(classify(pkg,label,game?ApplicationInfo.CATEGORY_GAME:declared),installed,system);
  }

  // ---- Classification --------------------------------------------------------------------------------------

  /** The folder for an app: known package, then declared category, then keywords, then vendor. */
  static String classify(String pkg,String label,int declared){
    if(pkg.startsWith("@"))return UTILITIES;
    String exact=PACKAGES.get(pkg);if(exact!=null)return exact;
    for(String[] p:PREFIXES)if(pkg.startsWith(p[0]))return p[1];
    String byCategory=declared(declared);if(byCategory!=null)return byCategory;
    String hay=(" "+pkg+" "+(label==null?"":label)+" ").toLowerCase(Locale.US);
    for(String[] k:KEYWORDS)if(hay.contains(k[0]))return k[1];
    if(pkg.startsWith("com.samsung.")||pkg.startsWith("com.sec.")||pkg.startsWith("com.google.android.")||pkg.startsWith("com.android.")||pkg.startsWith("android"))return UTILITIES;
    return OTHER;
  }

  static String declared(int category){
    switch(category){
      case ApplicationInfo.CATEGORY_GAME:return GAMES;
      case ApplicationInfo.CATEGORY_AUDIO:case ApplicationInfo.CATEGORY_VIDEO:return ENTERTAINMENT;
      case ApplicationInfo.CATEGORY_IMAGE:return CREATIVITY;
      case ApplicationInfo.CATEGORY_SOCIAL:return SOCIAL;
      case ApplicationInfo.CATEGORY_NEWS:return INFO;
      case ApplicationInfo.CATEGORY_MAPS:return TRAVEL;
      case ApplicationInfo.CATEGORY_PRODUCTIVITY:return PRODUCTIVITY;
      case ApplicationInfo.CATEGORY_ACCESSIBILITY:return UTILITIES;
      default:return null;
    }
  }

  static final HashMap<String,String> PACKAGES=new HashMap<>();
  private static void put(String folder,String... pkgs){for(String p:pkgs)PACKAGES.put(p,folder);}
  static{
    put(CREATIVITY,"com.adobe.lrmobile","com.adobe.psmobile","com.adobe.premiererush.videoeditor","com.adobe.spark.post","com.adobe.photoshopmix",
        "com.motioncam.pro","com.motioncam","com.samsung.android.app.galaxyraw","com.blackmagicdesign.blackmagiccam","com.blackmagicdesign.android.blackmagiccam",
        "com.riseupgames.proshot2","com.samsung.android.app.cameraassistant","com.sec.android.app.camera","com.sec.android.gallery3d","com.google.android.apps.photos",
        "com.google.android.GoogleCamera","com.lemon.lvoverseas","com.vsco.cam","com.niksoftware.snapseed","com.picsart.studio","com.canva.editor",
        "air.us.hollywoodcamerawork.shotdesigner","ru.tech.imageresizershrinker","com.sec.android.app.vepreload","com.samsung.app.newtrim","com.nexstreaming.app.kinemasterfree",
        "com.filmic.filmicpro","com.mcpeppers.mcpro24fps","net.sourceforge.opencamera","com.affinity.photo","com.ibis.paint.x","com.infinitestudio.infinitepainter",
        "com.samsung.android.app.pinboard","com.samsung.android.app.penup","site.aroy.phosphor");
    put(AI,"com.openai.chatgpt","com.anthropic.claude","com.google.android.apps.bard","ai.perplexity.app.android","com.microsoft.copilot","com.deepseek.chat",
        "ai.x.grok","com.google.ai.edge.gallery","app.buddy.assistant","com.example.local_llm","ai.mistral.chat","com.quora.poe","ai.character.app",
        "com.google.android.apps.labs.language.tailwind","com.voxscribe.android","com.meta.ai","com.microsoft.bing","com.pi.ai");
    put(SOCIAL,"com.reddit.frontpage","com.instagram.android","com.instagram.barcelona","com.zhiliaoapp.musically","com.ss.android.ugc.trill","com.facebook.katana",
        "com.facebook.orca","com.twitter.android","com.snapchat.android","com.whatsapp","org.telegram.messenger","com.discord","com.linkedin.android",
        "com.pinterest","xyz.blueskyweb.app","com.tumblr","org.thoughtcrime.securesms","org.joinmastodon.android","com.openbubbles.messaging",
        "com.samsung.android.messaging","com.google.android.apps.messaging","com.samsung.android.dialer","com.google.android.dialer",
        "com.samsung.android.app.contacts","com.google.android.contacts","com.google.android.apps.tachyon","com.skype.raider","us.zoom.videomeetings","com.beeper.android");
    put(ENTERTAINMENT,"com.google.android.youtube","com.google.android.apps.youtube.music","com.netflix.mediaclient","com.spotify.music","com.disney.disneyplus",
        "com.wbd.stream","com.hbo.hbonow","com.amazon.avod.thirdpartyclient","tv.twitch.android.app","com.apple.android.music","com.plexapp.android",
        "com.hulu.plus","com.pandora.android","com.soundcloud.android","au.com.shiftyjelly.pocketcasts","com.samsung.android.video","com.sec.android.app.music",
        "com.samsung.android.tvplus","com.crunchyroll.crunchyroid","com.apple.atve.androidtv.appletv","com.google.android.videos","com.peacocktv.peacockandroid",
        "com.paramount.android.pplus","com.google.android.apps.youtube.kids","com.shazam.android","tv.pluto.android","com.tubitv");
    put(INFO,"com.google.android.apps.magazines","flipboard.app","com.nytimes.android","com.medium.reader","com.amazon.kindle","com.google.android.apps.books",
        "com.audible.application","org.wikipedia","com.sec.android.daemonapp","org.breezyweather","mobi.lockdown.weather","com.feedly","com.cnn.mobile.android.phone",
        "bbc.mobile.news.ww","com.bbc.news","com.washingtonpost.android","com.guardian","com.weather.Weather","com.accuweather.android","com.ap.mobile",
        "com.instapaper.android","com.pocket","com.readwise","com.samsung.android.app.spage");
    put(TRAVEL,"com.google.android.apps.maps","com.waze","com.ubercab","com.lyft.android","com.airbnb.android","com.booking","com.tripadvisor.tripadvisor",
        "com.expedia.bookings","com.citymapper.app.release","com.delta.mobile.android","com.united.mobile.android","com.aa.android","com.southwestairlines.mobile",
        "com.hopper.mountainview.play","com.kayak.android","com.google.android.apps.travel.onthego","com.flightradar24free","com.tripit","com.transit");
    put(PRODUCTIVITY,"com.google.android.gm","com.microsoft.office.outlook","com.google.android.apps.docs","com.google.android.apps.docs.editors.docs",
        "com.google.android.apps.docs.editors.sheets","com.google.android.apps.docs.editors.slides","com.microsoft.teams","com.Slack","com.slack","notion.id","com.notion.id",
        "com.todoist","com.evernote","md.obsidian","com.dropbox.android","com.microsoft.office.officehubrow","com.microsoft.skydrive","com.samsung.android.app.notes",
        "com.samsung.android.calendar","com.google.android.calendar","com.samsung.android.app.reminder","com.google.android.keep","com.google.android.apps.tasks",
        "com.github.android","com.replit.app","com.androidharness.app","com.adetkov.droid","com.termux","com.linear","com.figma.mirror","com.trello","com.asana.app",
        "com.paypal.android.p2pmobile","com.venmo","com.squareup.cash","com.chase.sig.android","com.wf.wellsfargomobile","com.infonow.bofa","com.citi.citimobile",
        "com.usaa.mobile.android.usaa","com.konylabs.capitalone","com.americanexpress.android.acctsvcs.us","com.discoverfinancial.mobile","com.robinhood.android",
        "com.coinbase.android","com.fidelity.android","com.schwab.mobile","com.mint","com.intuit.turbotax.mobile","com.intuit.quickbooks","com.samsung.android.spay",
        "com.google.android.apps.walletnfcrel","com.zellepay.zelle","com.sofi.mobile","com.ally.MobileBanking","com.revolut.revolut","com.transferwise.android",
        "com.monzo.android","com.ynab.evergreen.app","com.copilot.money","com.adobe.reader","com.adobe.scan.android","com.microsoft.office.word",
        "com.microsoft.office.excel","com.microsoft.office.powerpoint","com.microsoft.office.onenote","com.readdle.spark","com.superhuman.mail","com.proton.android.mail",
        "ch.protonmail.android","com.fastmail.app","com.samsung.android.email.provider");
    put(UTILITIES,"com.android.settings","com.sec.android.app.myfiles","com.google.android.apps.nbu.files","com.sec.android.app.clockpackage",
        "com.google.android.deskclock","com.sec.android.app.popupcalculator","com.google.android.calculator","com.sec.android.app.voicenote","com.android.chrome",
        "com.sec.android.app.sbrowser","org.mozilla.firefox","com.brave.browser","com.duckduckgo.mobile.android","com.android.vending","com.sec.android.app.samsungapps",
        "com.google.android.googlequicksearchbox","com.samsung.android.oneconnect","com.samsung.android.app.watchmanager","com.samsung.android.lool",
        "com.samsung.android.voc","com.samsung.android.app.tips","com.agilebits.onepassword","com.x8bit.bitwarden","com.google.android.apps.authenticator2",
        "com.authy.authy","com.google.android.apps.translate","com.google.ar.lens","com.samsung.android.app.smartcapture","com.samsung.android.app.galaxyfinder",
        "com.samsung.android.app.routines","com.samsung.android.smartswitchassistant","com.sec.android.easyMover","com.google.android.apps.recorder",
        "com.samsung.android.scloud","com.google.android.apps.chromecast.app","com.google.android.apps.googleassistant","com.samsung.android.bixby.agent",
        "com.tailscale.ipn","com.cloudflare.onedotonedotonedotone","com.wireguard.android","com.speedtest.android","org.ookla.speedtest");
    put(HEALTH,"com.sec.android.app.shealth","com.samsung.android.app.health","com.google.android.apps.fitness","com.google.android.apps.healthdata","com.strava",
        "com.myfitnesspal.android","com.fitbit.FitbitMobile","com.ouraring.oura","com.whoop.android","com.calm.android","com.getsomeheadspace.android",
        "com.nike.plusgps","com.nike.ntc","com.onepeloton.callisto","com.garmin.android.apps.connectmobile","org.iggymedia.periodtracker","com.flo.health",
        "com.samsung.android.forest","com.google.android.apps.wellbeing","com.sleepcycle.sleepcycle","com.cronometer.android","com.ladder.app","com.zwift.zwiftgame");
    put(SHOPPING,"com.amazon.mShop.android.shopping","com.ebay.mobile","com.walmart.android","com.target.ui","com.etsy.android","com.contextlogic.wish","com.zzkko",
        "com.einnovation.temu","com.ubercab.eats","com.dd.doordash","com.grubhub.android","com.instacart.client","com.starbucks.mobilecard","com.mcdonalds.app",
        "com.chipotle.ordering","com.costco.app.android","com.bestbuy.android","com.alibaba.aliexpresshd","com.offerup","com.poshmark.app","com.depop",
        "com.facebook.marketplace","com.google.android.apps.shopping.express","com.wholefoods","com.ikea.kompis","com.nike.omega","com.stockx.stockx",
        "com.yelp.android","com.opentable","com.postmates.android","com.wolt.android","com.deliveroo.orderapp","com.amazon.dee.app");
  }

  /** Vendor families that all belong together. */
  static final String[][] PREFIXES={
    {"com.adobe.",CREATIVITY},{"com.blackmagicdesign.",CREATIVITY},{"com.lightricks.",CREATIVITY},{"com.openai.",AI},{"com.anthropic.",AI},
    {"com.chase.",PRODUCTIVITY},{"com.microsoft.office.",PRODUCTIVITY},{"com.supercell.",GAMES},{"com.king.",GAMES},{"com.mojang.",GAMES},
    {"com.ea.",GAMES},{"com.rockstargames.",GAMES},{"com.nianticlabs.",GAMES},{"com.roblox.",GAMES},{"com.miHoYo.",GAMES},{"com.HoYoverse.",GAMES},
  };

  /** Substrings of "package label", lower case, checked in order: the more specific words come first. */
  static final String[][] KEYWORDS={
    {"chatgpt",AI},{"claude",AI},{"gemini",AI},{"perplexity",AI},{"copilot",AI},{"llm",AI},{" ai ",AI},{" ai.",AI},{".ai.",AI},{"assistant",AI},{"gpt",AI},
    {"github",PRODUCTIVITY},{"gitlab",PRODUCTIVITY},{"code",PRODUCTIVITY},{"terminal",PRODUCTIVITY},{"ssh",PRODUCTIVITY},
    {"lightroom",CREATIVITY},{"photoshop",CREATIVITY},{"motioncam",CREATIVITY},{"expert raw",CREATIVITY},{"blackmagic",CREATIVITY},{"camera",CREATIVITY},
    {"photo",CREATIVITY},{"video edit",CREATIVITY},{"editor",CREATIVITY},{"capcut",CREATIVITY},{"sketch",CREATIVITY},{"paint",CREATIVITY},{"draw",CREATIVITY},
    {"film",CREATIVITY},
    {"reddit",SOCIAL},{"instagram",SOCIAL},{"tiktok",SOCIAL},{"musically",SOCIAL},{"facebook",SOCIAL},{"twitter",SOCIAL},{"threads",SOCIAL},{"mastodon",SOCIAL},
    {"bluesky",SOCIAL},{"messenger",SOCIAL},{"messag",SOCIAL},{"chat",SOCIAL},{"dialer",SOCIAL},{"contacts",SOCIAL},
    {"bank",PRODUCTIVITY},{"banking",PRODUCTIVITY},{"finance",PRODUCTIVITY},{"credit",PRODUCTIVITY},{"wallet",PRODUCTIVITY},{"invest",PRODUCTIVITY},{"money",PRODUCTIVITY},
    {"pay",PRODUCTIVITY},{"budget",PRODUCTIVITY},{"crypto",PRODUCTIVITY},{"mail",PRODUCTIVITY},{"calendar",PRODUCTIVITY},{"notes",PRODUCTIVITY},{"todo",PRODUCTIVITY},
    {"task",PRODUCTIVITY},{"office",PRODUCTIVITY},{"docs",PRODUCTIVITY},
    {"amazon",SHOPPING},{"ebay",SHOPPING},{"shop",SHOPPING},{"food",SHOPPING},{"eats",SHOPPING},{"delivery",SHOPPING},{"pizza",SHOPPING},{"coffee",SHOPPING},
    {"grocer",SHOPPING},{"restaurant",SHOPPING},
    {"health",HEALTH},{"fitness",HEALTH},{"workout",HEALTH},{"sleep",HEALTH},{"meditat",HEALTH},{"yoga",HEALTH},{"running",HEALTH},{"strava",HEALTH},
    {"maps",TRAVEL},{"travel",TRAVEL},{"airline",TRAVEL},{"airways",TRAVEL},{"flight",TRAVEL},{"hotel",TRAVEL},{"transit",TRAVEL},{"uber",TRAVEL},{"lyft",TRAVEL},
    {"news",INFO},{"weather",INFO},{"kindle",INFO},{"books",INFO},{"reader",INFO},{"wiki",INFO},{"podcast",ENTERTAINMENT},
    {"music",ENTERTAINMENT},{"video",ENTERTAINMENT},{"stream",ENTERTAINMENT},{"radio",ENTERTAINMENT},{"anime",ENTERTAINMENT},
    {"game",GAMES},{"games",GAMES},{"puzzle",GAMES},
    {"browser",UTILITIES},{"files",UTILITIES},{"calculator",UTILITIES},{"clock",UTILITIES},{"settings",UTILITIES},{"vpn",UTILITIES},{"password",UTILITIES},
    {"scanner",UTILITIES},{"launcher",UTILITIES},{"widget",UTILITIES},{"tool",UTILITIES},
  };

  // ---- Grouping (main thread, cheap) -----------------------------------------------------------------------

  /** The folders to show, in order, empty ones left out. Unknown apps use the keyword tables until their info arrives. */
  static ArrayList<Folder> folders(List<Host.App> apps,Host host){
    Map<String,Info> k=known;
    ArrayList<Folder> out=new ArrayList<>();
    // Suggestions: what you open most, through Glint.
    ArrayList<Host.App> used=new ArrayList<>();HashMap<String,Integer> count=new HashMap<>();
    for(Host.App a:apps){int n=host.launches(a.pkg);count.put(a.pkg,n);if(n>0)used.add(a);}
    Comparator<Host.App> byUse=(x,y)->{int c=Integer.compare(count.get(y.pkg),count.get(x.pkg));return c!=0?c:x.name.compareToIgnoreCase(y.name);};
    used.sort(byUse);
    if(!used.isEmpty()){Folder s=new Folder(SUGGESTIONS);for(int i=0;i<Math.min(4,used.size());i++)s.apps.add(used.get(i));out.add(s);}
    // Recently Added: newest first, user-installed only (preloaded apps all share the factory's install time).
    ArrayList<Host.App> recent=new ArrayList<>();
    for(Host.App a:apps){Info i=k.get(a.pkg);if(i!=null&&!i.system&&i.installed>0)recent.add(a);}
    recent.sort((x,y)->Long.compare(k.get(y.pkg).installed,k.get(x.pkg).installed));
    if(!recent.isEmpty()){Folder r=new Folder(RECENT);for(int i=0;i<Math.min(12,recent.size());i++)r.apps.add(recent.get(i));out.add(r);}
    // Categories, ordered by how much you use them; within each, most-used first.
    LinkedHashMap<String,Folder> cats=new LinkedHashMap<>();for(String n:ORDER)cats.put(n,new Folder(n));
    for(Host.App a:apps){Info i=k.get(a.pkg);String f=i!=null?i.folder:classify(a.pkg,a.name,ApplicationInfo.CATEGORY_UNDEFINED);Folder fo=cats.get(f);if(fo==null)fo=cats.get(OTHER);fo.apps.add(a);}
    ArrayList<Folder> ordered=new ArrayList<>();HashMap<Folder,Integer> use=new HashMap<>();
    for(Folder f:cats.values()){if(f.apps.isEmpty())continue;f.apps.sort(byUse);int u=0;for(Host.App a:f.apps)u+=count.get(a.pkg);use.put(f,u);ordered.add(f);}
    List<String> order=Arrays.asList(ORDER);
    ordered.sort((x,y)->{
      if(x.name.equals(OTHER)!=y.name.equals(OTHER))return x.name.equals(OTHER)?1:-1;
      int c=Integer.compare(use.get(y),use.get(x));return c!=0?c:Integer.compare(order.indexOf(x.name),order.indexOf(y.name));
    });
    out.addAll(ordered);
    return out;
  }

  /** A fingerprint of the folder layout, so a refresh that changes nothing doesn't rebuild the views. */
  static String signature(List<Folder> folders){
    StringBuilder b=new StringBuilder();
    for(Folder f:folders){b.append(f.name).append(':');for(Host.App a:f.apps)b.append(a.pkg).append('|').append(a.name).append(',');b.append(';');}
    return b.toString();
  }
}
