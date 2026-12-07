package dev.glint.launcher;

import android.os.Build;
import java.util.*;

/**
 * Glint's own options as search results. Keys are stable ids: Host.openSetting maps each one to the sheet or row that
 * changes it, so a new Settings layout only has to keep the keys. Titles are the name the option has where it opens,
 * in sentence case; keywords are the words people reach for instead ("haptics" for Touch feedback, "animation" for
 * Apps open). Subtitles are a few words: what you can choose there.
 */
final class GlintSettingsIndex {
  private GlintSettingsIndex(){}

  static final Topic[] ALL={
    new Topic("reduce_motion","Reduce Motion","Fewer animations. Apps open instantly.","motion,less motion,animation,animations,vestibular,accessibility,reduced"),
    new Topic("launch_style","Apps open","Grow, From icon or Instant","app opening,open apps,opening,launch,animation,transition,grow,from icon,instant,zoom"),
    new Topic("touch_feedback","Touch feedback","Off, Subtle or Standard","haptics,haptic,vibration,vibrate,vibrations,buzz,taptic,feedback"),
    new Topic("icon_style","Icon style","Light, Dark, Auto, Tinted or Glass. Shown live.","icon style,icons,light icons,dark icons,tinted icons,glass icons,auto,tinted,glass,look,appearance"),
    new Topic("icon_pack","Icon pack","Icons from an installed pack","icon pack,icon theme,icons,pack"),
    new Topic("home_theme","Theme","Glint or iPhone-inspired. Shown live.","theme,home theme,iphone,ios,iphone-inspired,style,look,appearance"),
    new Topic("wallpaper","Wallpaper","Photo or Dynamic","background,daylight,dynamic,live wallpaper,photo,crop,zoom"),
    new Topic("dock","Dock apps","Choose and reorder","dock,bottom row,favorites,favourites"),
    new Topic("hidden_apps","Hidden apps","Show apps you hid","hidden,hide,unhide,hidden apps"),
    new Topic("undo","Undo last arrangement","In Undo & backups","undo,revert,redo,arrangement,layout history,mistake,recover,undo & backups"),
    new Topic("backup","Save Home backup","In Undo & backups","backup,backups,back up,export,save layout,undo & backups"),
    new Topic("restore","Restore Home backup","In Undo & backups","restore,import,recover,backups,undo & backups"),
    new Topic("liquid_touch","Liquid drop under your finger","On Home","liquid,liquid touch,drop,ripple,touch effect"),
    new Topic("double_tap_lock","Double-tap to lock","Double-tap empty Home to turn off the screen","double tap,lock,screen off,sleep"),
    new Topic("edge","Glint Edge","Island in every app and edge glow","edge,island,glow,notification glow,dynamic island"),
    new Topic("updates","Glint updates","Check for a new version","update,updates,version,upgrade,new version"),
    new Topic("layout","Layout & motion","Theme, icons, grid and motion","layout,home layout,grid,rows,columns,icon size,labels,names,spacing,bigger icons,smaller icons,motion,appearance,look"),
    new Topic("smart_stack","Smart Stack","Widgets on Home","smart stack,widget,widgets,stack,today"),
    new Topic("gestures","Home gestures","How to move around Glint","gestures,welcome,swipe,tutorial,help"),
    new Topic("silent_navigation","Silent navigation","No vibration when you go Home","navigation,silent,gesture vibration,nav bar,samsung").samsungOnly(),
    new Topic("settings","Glint settings","Home, gestures and optional features","settings,glint settings,home settings,preferences,options,launcher"),
  };

  /** Glint options matching the query, best first. Two letters at least: one is noise. */
  static ArrayList<Topic.Hit> search(SearchIndex.Query query){
    boolean samsung="samsung".equalsIgnoreCase(Build.MANUFACTURER);
    return Topic.rank(ALL,query,t->!t.samsungOnly||samsung);
  }
  /** q already folded (see SearchIndex.fold). */
  static ArrayList<Topic.Hit> search(String q,String[] words){return search(new SearchIndex.Query(q));}

  /**
   * Something you can search for by its title or by the words people use for it: a Glint option, or an Android
   * settings page. Words are split once here, so matching a keystroke is only startsWith over short arrays.
   */
  static final class Topic {
    // Title before keywords before loose matches before one typo; every tier is above anything the next one can reach.
    static final int EXACT=600,TITLE=500,TITLE_WORD=400,KEYWORD=300,ALL_WORDS=250,CONTAINS=200,TYPO=150;
    // Filler that shouldn't have to match: "turn off haptics" is a question about haptics. Question words too.
    static final Set<String> FILLER=new HashSet<>(SearchIndex.FILLER);
    static{FILLER.addAll(Arrays.asList("settings","setting","options","option"));}
    final String key,title,detail,lower;final String[] titleWords,keywords,keywordWords,near;boolean samsungOnly;
    Topic(String key,String title,String detail,String keywords){
      this.key=key;this.title=title;this.detail=detail;lower=SearchIndex.fold(title);titleWords=SearchIndex.words(title);
      String[] k=keywords.isEmpty()?new String[0]:keywords.split(",");for(int i=0;i<k.length;i++)k[i]=SearchIndex.fold(k[i]);
      this.keywords=k;keywordWords=SearchIndex.words(keywords);
      LinkedHashSet<String> n=new LinkedHashSet<>();
      for(String w:titleWords)if(w.length()>=SearchIndex.TYPO_LETTERS)n.add(w);
      for(String w:keywordWords)if(w.length()>=SearchIndex.TYPO_LETTERS)n.add(w);
      near=n.toArray(new String[0]);
    }
    Topic samsungOnly(){samsungOnly=true;return this;}

    static final class Hit {
      final Topic topic;final int score;final boolean whole;
      Hit(Topic t,int s,boolean whole){topic=t;score=s;this.whole=whole;}
    }
    interface Filter{boolean keep(Topic t);}
    /** Topics matching the query, best first; equal scores keep the table's order (the sort is stable). */
    static ArrayList<Hit> rank(Topic[] topics,SearchIndex.Query query,Filter filter){
      ArrayList<Hit> out=new ArrayList<>();
      if(query.text.length()<2)return out;
      for(Topic t:topics){if(filter!=null&&!filter.keep(t))continue;int s=t.score(query);if(s>0)out.add(new Hit(t,s,s>TYPO&&t.names(query.core)));}
      out.sort((a,b)->Integer.compare(b.score,a.score));
      return out;
    }
    static ArrayList<Hit> rank(Topic[] topics,String q,String[] words,Filter filter){return rank(topics,new SearchIndex.Query(q),filter);}

    /** What was typed, or only its meaningful words ("how do i turn off vibration?" → vibration), or one typo. */
    int score(SearchIndex.Query query){
      int s=score(query.text,query.words);
      if(query.loose)s=Math.max(s,score(query.core,query.coreWords));
      if(s==0&&query.typos&&query.core.length()>=2&&typo(query.coreWords))s=TYPO;
      return s;
    }
    int score(String q,String[] words){
      if(q.length()<2)return 0;
      if(lower.equals(q))return EXACT;
      if(lower.startsWith(q))return TITLE;
      for(String w:titleWords)if(w.startsWith(q))return TITLE_WORD;
      // A keyword needs three letters (or all of a short one): two-letter keyword hits are mostly noise ("go" → go back).
      // A keyword then only filler counts too ("dark mode settings"), but not a keyword then more words ("icons bigger").
      for(String k:keywords)if(k.startsWith(q)&&(q.length()>=3||k.equals(q))||q.startsWith(k+" ")&&filler(q,k.length()+1))return KEYWORD;
      if(words.length>1&&allWords(words))return ALL_WORDS;
      if(q.length()>=3&&lower.contains(q))return CONTAINS;
      return 0;
    }
    /** Every meaningful query word starts a word of the title or keywords: "icon bigger" finds Layout & motion. */
    boolean allWords(String[] words){
      int meaningful=0;
      for(String w:words){
        // One letter on its own says nothing yet: "how do i t" is a question still being typed, not a search for T.
        if(FILLER.contains(w)||w.length()<2)continue;meaningful++;
        if(!startsAny(titleWords,w)&&!startsAny(keywordWords,w))return false;
      }
      return meaningful>0;
    }
    /** q from {@code from} on is only filler words. */
    static boolean filler(String q,int from){
      int start=-1;
      for(int i=from;i<=q.length();i++){
        boolean space=i==q.length()||q.charAt(i)==' ';
        if(space){if(start>=0&&!FILLER.contains(q.substring(start,i)))return false;start=-1;}else if(start<0)start=i;
      }
      return true;
    }
    /** Like allWords, but a word of five letters or more may be one typo away: "settngs", "reduse motion". */
    boolean typo(String[] words){
      boolean any=false;
      for(String w:words){
        if(FILLER.contains(w)||startsAny(titleWords,w)||startsAny(keywordWords,w))continue;
        if(w.length()<SearchIndex.TYPO_LETTERS||!SearchIndex.nearAny(near,w))return false;
        any=true;
      }
      return any;
    }
    /** q is this topic's title, a keyword, or whole words of the title: "vibration" names Touch feedback, "vib" doesn't. */
    boolean names(String q){
      if(lower.equals(q)||SearchIndex.wholeWords(lower,q))return true;
      for(String k:keywords)if(k.equals(q))return true;
      return false;
    }
    static boolean startsAny(String[] words,String prefix){for(String w:words)if(w.startsWith(prefix))return true;return false;}
  }
}
