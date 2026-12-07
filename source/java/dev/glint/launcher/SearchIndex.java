package dev.glint.launcher;

import android.content.Context;
import android.content.pm.LauncherActivityInfo;
import android.content.pm.LauncherApps;
import android.os.Handler;
import android.os.Looper;
import java.text.Normalizer;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;

/**
 * App search shared by Search and the App Library, so a query ranks the same in both. Words, initials and package
 * tokens are worked out once per apps list (Home swaps in a new list object when it reloads), never per keystroke.
 * Android's own label for a renamed app and the Safari / App Store / Photos destinations need PackageManager, so they
 * are looked up on a worker thread and land a moment later; typing never waits on PackageManager.
 */
final class SearchIndex {
  // Tiers sit 1000 apart so the usage boost (at most 135) and the shorter-name bonus (at most 60) only order apps
  // within a tier: a substring hit never outranks an initials hit because you open it often. A one-typo match sits
  // under every other tier, so "calender" finds Calendar but never pushes a real match down.
  static final int EXACT=6000,PREFIX=5000,WORD=4000,INITIALS=3000,SUBSTRING=2000,PACKAGE=1000,TYPO=700;
  // A match on Android's name for an app you renamed stays in its tier but below matches on the name you gave it.
  static final int ORIGINAL=-400;
  // A match on a question's meaningful words alone ("what's on my calendar" → calendar) stays in its tier but below a
  // match on everything typed, so "my files" still puts My Files above Files.
  static final int LOOSE=-200;
  // Package words that say nothing about the app.
  static final Set<String> GENERIC=new HashSet<>(Arrays.asList("com","org","net","android","app","apps","mobile","client","google","samsung","sec","main","release","free","pro","lite","beta"));
  static final Pattern MARKS=Pattern.compile("\\p{M}+");

  static final class Entry {
    final Host.App app;final String name,initials;final String[] words,pkgWords,near;
    String original,originalName,originalInitials;String[] originalWords,originalNear;   // set when Android's label differs from the shown name
    Entry(Host.App a){app=a;name=fold(a.name);words=words(a.name);initials=initials(name);pkgWords=pkgWords(a.pkg);near=typoTargets(name,words);}
    void original(String label){
      String f=fold(label);if(f.isEmpty()||f.equals(name))return;
      original=label.trim();originalName=f;originalWords=words(label);originalInitials=initials(f);originalNear=typoTargets(f,originalWords);
    }
  }

  final List<Host.App> source;final Entry[] entries;final boolean claude,chatgpt;
  EnumMap<Edition.SearchAlias,Edition.SearchAlias.Destination> aliases=new EnumMap<>(Edition.SearchAlias.class);
  boolean ready;final LinkedHashSet<Runnable> listeners=new LinkedHashSet<>();

  SearchIndex(List<Host.App> apps){
    source=apps;entries=new Entry[apps.size()];boolean c=false,g=false;
    for(int i=0;i<entries.length;i++){Host.App a=apps.get(i);entries[i]=new Entry(a);c|=a.pkg.equals("com.anthropic.claude");g|=a.pkg.equals("com.openai.chatgpt");}
    claude=c;chatgpt=g;
  }

  // ---- One index per apps list, built on the main thread (string work only, about a millisecond for 200 apps) ----
  private static SearchIndex current;
  private static ExecutorService worker;

  /** The index for this apps list. Main thread only. */
  static SearchIndex of(Context c,List<Host.App> apps){
    SearchIndex s=current;
    if(s!=null&&s.source==apps)return s;
    s=new SearchIndex(apps);current=s;
    if(c!=null)s.enrich(c.getApplicationContext()!=null?c.getApplicationContext():c);
    return s;
  }

  /** Runs once the PackageManager details have landed (now, if they already have). Duplicates collapse. */
  void whenReady(Runnable r){if(ready)return;listeners.add(r);}

  private void enrich(Context app){
    if(worker==null)worker=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"glint-search-index");t.setDaemon(true);t.setPriority(Thread.MIN_PRIORITY);return t;});
    HashSet<String> available=new HashSet<>();for(Entry e:entries)available.add(e.app.pkg);
    worker.execute(()->{
      HashMap<String,String> labels=new HashMap<>();
      try{
        LauncherApps la=app.getSystemService(LauncherApps.class);
        for(LauncherActivityInfo i:la.getActivityList(null,android.os.Process.myUserHandle())){
          String pkg=i.getComponentName().getPackageName();CharSequence l=i.getLabel();
          if(available.contains(pkg)&&l!=null&&!labels.containsKey(pkg))labels.put(pkg,l.toString());
        }
      }catch(RuntimeException unavailable){}   // a profile going away mid-scan: renamed apps just miss their old name
      EnumMap<Edition.SearchAlias,Edition.SearchAlias.Destination> found=Edition.SearchAlias.resolveAll(app,available);
      new Handler(Looper.getMainLooper()).post(()->{
        for(Entry e:entries){String l=labels.get(e.app.pkg);if(l!=null)e.original(l);}
        aliases=found;ready=true;
        ArrayList<Runnable> waiting=new ArrayList<>(listeners);listeners.clear();
        for(Runnable r:waiting)r.run();
      });
    });
  }

  // ---- Ranking ----

  /** What you keep on Home or open often, worked out once per render instead of once per comparison. */
  static final class Boost {
    final Host host;final HashMap<String,Integer> memo=new HashMap<>();
    Boost(Host host){this.host=host;}
    int of(Host.App a){Integer v=memo.get(a.pkg);if(v==null){v=boost(host,a);memo.put(a.pkg,v);}return v;}
  }
  static int boost(Host host,Host.App a){return Math.min(90,host.launches(a.pkg)*9)+(host.pinned(a.pkg)?45:0);}

  /**
   * Apps matching q, best first: exact, prefix, word prefix, initials, substring, package word, one typo; then what
   * you use; then the shorter name. q must be folded (see fold). An empty q returns every app, unsorted.
   */
  ArrayList<SearchPanel.AppMatch> rank(String q,Boost boost){return rank(new Query(q),boost);}
  ArrayList<SearchPanel.AppMatch> rank(Query query,Boost boost){
    ArrayList<SearchPanel.AppMatch> out=new ArrayList<>();
    String q=query.text,core=query.core;
    if(q.isEmpty()){for(Entry e:entries)out.add(new SearchPanel.AppMatch(e.app,0,null));return out;}
    Edition.SearchAlias alias=Edition.SearchAlias.forQuery(q);
    if(alias==null&&query.loose)alias=Edition.SearchAlias.forQuery(core);
    Edition.SearchAlias.Destination destination=alias==null?null:aliases.get(alias);
    for(Entry e:entries){
      int s=0;String why=null;boolean typo=false;
      // What was typed, then (for a question) only its meaningful words, a step lower.
      for(int pass=0;pass<(query.loose?2:1);pass++){
        String t=pass==0?q:core;String[] tw=pass==0?query.words:query.coreWords;int lower=pass==0?0:LOOSE;
        int shown=match(e.name,e.words,e.initials,t,tw),c=shown>0?shown+lower:0;String cw=null;
        if(e.originalName!=null){
          int o=match(e.originalName,e.originalWords,e.originalInitials,t,tw);
          // Found only by the name Android gives it: say so, or a renamed app looks like a wrong answer.
          if(o>0&&o+ORIGINAL+lower>c){c=o+ORIGINAL+lower;if(shown==0)cw=originally(e);}
        }
        if(c>s){s=c;why=cw;}
      }
      if(s==0&&core.length()>=3)for(String w:e.pkgWords)if(w.startsWith(core)){s=PACKAGE+bonus(e.name);break;}
      if(s==0&&destination!=null&&e.app.pkg.equals(destination.pkg)){s=alias.score(alias.score(q)>0?q:core)>=260?PREFIX:WORD;why=destination.explanation;}
      // One typo in a long word ("calender", "settngs"), only when nothing else found this app.
      if(s==0&&query.typos){
        if(typo(e.words,e.near,query.coreWords)){s=TYPO+bonus(e.name);typo=true;}
        else if(e.originalNear!=null&&typo(e.originalWords,e.originalNear,query.coreWords)){s=TYPO-100+bonus(e.name);typo=true;why=originally(e);}
      }
      if(s>0){SearchPanel.AppMatch m=new SearchPanel.AppMatch(e.app,s,why);m.typo=typo;m.whole=typo?false:named(e,core);m.rank=s+(boost==null?0:boost.of(e.app));out.add(m);}
    }
    out.sort((a,b)->a.rank!=b.rank?Integer.compare(b.rank,a.rank):a.app.name.compareToIgnoreCase(b.app.name));
    return out;
  }
  static String originally(Entry e){return "Originally “"+e.original+"”";}
  /** The app's name (or its original name) holds all of q as whole words: "maps" names Google Maps, "map" doesn't. */
  static boolean named(Entry e,String q){return wholeWords(e.name,q)||e.originalName!=null&&wholeWords(e.originalName,q);}
  static boolean wholeWords(String name,String q){
    int at=name.indexOf(q);
    while(at>=0){
      int end=at+q.length();
      if((at==0||!Character.isLetterOrDigit(name.charAt(at-1)))&&(end==name.length()||!Character.isLetterOrDigit(name.charAt(end))))return true;
      at=name.indexOf(q,at+1);
    }
    return false;
  }

  /** Score of one name against q, without boost. */
  static int match(String name,String[] words,String initials,String q,String[] qw){
    int bonus=bonus(name);
    if(name.equals(q))return EXACT+bonus;
    if(name.startsWith(q))return PREFIX+bonus;
    for(String w:words)if(w.startsWith(q))return WORD+bonus;
    // Several words, each starting a word of the name: "maps goo" finds Google Maps.
    if(qw.length>1){boolean all=true;for(String w:qw)if(!GlintSettingsIndex.Topic.startsAny(words,w)){all=false;break;}if(all)return WORD+bonus;}
    if(q.length()>1&&initials.startsWith(q))return INITIALS+bonus;   // "er" → Expert RAW
    if(q.length()>1&&name.contains(q))return SUBSTRING+bonus;
    return 0;
  }
  static int bonus(String name){return 60-Math.min(60,name.length());}

  /** The Library and older checks score one app on its own; the index does this for a whole list at once. */
  static int score(Host.App a,String q){Entry e=new Entry(a);return match(e.name,e.words,e.initials,fold(q),queryWords(fold(q)));}

  // ---- Typos ----

  /**
   * Typos are forgiven only between words this long: shorter words are too close to too many others ("mal", "maps";
   * "black" is one letter from "back").
   */
  static final int TYPO_LETTERS=5;
  /** The words a typo is checked against: the name's long words, and the whole name run together ("youtube"). */
  static String[] typoTargets(String folded,String[] words){
    ArrayList<String> out=new ArrayList<>();
    for(String w:words)if(w.length()>=TYPO_LETTERS)out.add(w);
    StringBuilder run=new StringBuilder();for(int i=0;i<folded.length();i++){char ch=folded.charAt(i);if(Character.isLetterOrDigit(ch))run.append(ch);}
    if(run.length()>=TYPO_LETTERS&&!out.contains(run.toString()))out.add(run.toString());
    return out.toArray(new String[0]);
  }
  /**
   * Every query word starts a word of the name, or (five letters or more) is one typo away from one of its words,
   * and at least one needed the typo: "calender" finds Calendar, "goggle ma" finds Google Maps.
   */
  static boolean typo(String[] words,String[] near,String[] qw){
    boolean any=false;
    for(String w:qw){
      if(GlintSettingsIndex.Topic.startsAny(words,w))continue;
      if(w.length()<TYPO_LETTERS||!nearAny(near,w))return false;
      any=true;
    }
    return any;
  }
  static boolean nearAny(String[] targets,String w){for(String t:targets)if(oneEdit(w,t))return true;return false;}
  /**
   * At most one insertion, deletion, substitution or swap of neighbouring letters turns a into b, keeping the first
   * letter (or swapping the first two): a changed first letter is usually a different word ("block", "clock").
   * No allocation: this runs on every keystroke.
   */
  static boolean oneEdit(String a,String b){
    int la=a.length(),lb=b.length();
    if(Math.abs(la-lb)>1||la<2||lb<2)return false;
    if(a.charAt(0)!=b.charAt(0)&&!(a.charAt(0)==b.charAt(1)&&a.charAt(1)==b.charAt(0)&&la==lb))return false;
    int i=0;while(i<la&&i<lb&&a.charAt(i)==b.charAt(i))i++;
    if(i==la||i==lb)return true;   // equal, or one letter added or missing at the end
    if(la==lb){
      if(a.regionMatches(i+1,b,i+1,la-i-1))return true;   // one letter changed
      return i+1<la&&a.charAt(i)==b.charAt(i+1)&&a.charAt(i+1)==b.charAt(i)&&a.regionMatches(i+2,b,i+2,la-i-2);   // two swapped
    }
    return la>lb?a.regionMatches(i+1,b,i,lb-i):b.regionMatches(i+1,a,i,la-i);   // one letter extra or missing
  }

  // ---- Queries ----

  /**
   * Question and filler words. "how do i turn off vibration?" is a search for vibration, so these are dropped before
   * matching, but only when other words remain: "to do" and "on" are still searched as typed.
   */
  static final Set<String> FILLER=new HashSet<>(Arrays.asList(
    "how","what","whats","where","wheres","when","why","who","which","is","are","am","was","can","could","should","would","will",
    "do","does","did","i","im","me","my","you","your","the","a","an","to","of","for","from","on","off","in","at","it","its",
    "this","that","there","with","and","&","up","please","want","need",
    "turn","switch","open","show","see","view","find","get","set","make","use","add","change","enable","disable","stop"));
  /** Every beginning of a filler word, so a question's word still being typed ("how do i tu…") doesn't search for "tu". */
  static final Set<String> FILLER_STARTS=new HashSet<>();
  static{for(String f:FILLER)for(int i=1;i<f.length();i++)FILLER_STARTS.add(f.substring(0,i));}
  static final String EDGE_MARKS="?!.,;:\"'“”‘’()[]{}¿¡…";

  /** One typed query, worked out once per keystroke: what was typed, and the words in it that carry meaning. */
  static final class Query {
    final String text;final String[] words;   // folded, as typed
    final String core;final String[] coreWords;   // without question words, filler and punctuation; text when none
    final boolean loose;   // core differs from text, so both are matched
    final boolean typos;   // some meaningful word is long enough to forgive a typo in
    Query(String q){
      text=q;words=queryWords(q);
      ArrayList<String> keep=new ArrayList<>();boolean filler=false,lastKept=false;
      for(String w:words){
        String bare=bare(w);lastKept=false;if(bare.isEmpty())continue;
        if(filler(bare)){filler=true;continue;}
        keep.add(bare);lastKept=true;
      }
      // The last word of a question may be a filler word still being typed: "how do i t" is on its way to "turn".
      if(filler&&lastKept&&FILLER_STARTS.contains(keep.get(keep.size()-1)))keep.remove(keep.size()-1);
      if(keep.isEmpty()){core=text;coreWords=words;}
      else{core=String.join(" ",keep);coreWords=keep.toArray(new String[0]);}
      loose=!core.equals(text);
      boolean t=false;for(String w:coreWords)if(w.length()>=TYPO_LETTERS)t=true;
      typos=t;
    }
  }
  /** A filler word, with or without its apostrophe ("what's", "whats"). Allocates only for a word with one. */
  static boolean filler(String w){
    if(FILLER.contains(w))return true;
    return (w.indexOf('\'')>=0||w.indexOf('’')>=0)&&FILLER.contains(w.replace("'","").replace("’",""));
  }
  /** A word without the punctuation around it: "vibration?" → vibration, "“dock”" → dock. Inner marks stay ("wi-fi"). */
  static String bare(String w){
    int a=0,b=w.length();
    while(a<b&&EDGE_MARKS.indexOf(w.charAt(a))>=0)a++;
    while(b>a&&EDGE_MARKS.indexOf(w.charAt(b-1))>=0)b--;
    return a==0&&b==w.length()?w:w.substring(a,b);
  }

  // ---- Text ----

  /** Lower case without accents, so "cafe" finds Café. */
  static String fold(String s){
    String l=s.trim().toLowerCase(Locale.US);
    for(int i=0;i<l.length();i++)if(l.charAt(i)>127)return MARKS.matcher(Normalizer.normalize(l,Normalizer.Form.NFD)).replaceAll("");
    return l;
  }
  /** Words of a name: split at anything that isn't a letter or digit, and at camel case ("YouTube" → you, tube). */
  static String[] words(String s){
    ArrayList<String> out=new ArrayList<>();StringBuilder w=new StringBuilder();char prev=0;
    for(int i=0;i<s.length();i++){
      char ch=s.charAt(i);
      if(!Character.isLetterOrDigit(ch)){add(out,w);prev=0;continue;}
      if(w.length()>0&&Character.isUpperCase(ch)&&Character.isLowerCase(prev))add(out,w);
      w.append(ch);prev=ch;
    }
    add(out,w);
    return out.toArray(new String[0]);
  }
  private static void add(ArrayList<String> out,StringBuilder w){if(w.length()==0)return;String f=fold(w.toString());w.setLength(0);if(!out.contains(f))out.add(f);}
  /** First letter of each space- or punctuation-separated word (not camel case): "Expert RAW" → er. */
  static String initials(String folded){
    StringBuilder b=new StringBuilder();boolean start=true;
    for(int i=0;i<folded.length();i++){char ch=folded.charAt(i);if(!Character.isLetterOrDigit(ch)){start=true;continue;}if(start)b.append(ch);start=false;}
    return b.toString();
  }
  static String[] pkgWords(String pkg){
    ArrayList<String> out=new ArrayList<>();
    for(String w:words(pkg.toLowerCase(Locale.US)))if(w.length()>=3&&!GENERIC.contains(w))out.add(w);
    return out.toArray(new String[0]);
  }
  /** The query's words, split on spaces without a regex: this runs on every keystroke. */
  static String[] queryWords(String q){
    ArrayList<String> out=new ArrayList<>();int start=-1;
    for(int i=0;i<=q.length();i++){boolean space=i==q.length()||Character.isWhitespace(q.charAt(i));if(space){if(start>=0)out.add(q.substring(start,i));start=-1;}else if(start<0)start=i;}
    return out.toArray(new String[0]);
  }
}
