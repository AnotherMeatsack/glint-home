package dev.glint.launcher;

import android.content.Context;
import android.net.Uri;
import android.speech.tts.TextToSpeech;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import java.util.Locale;
import org.json.JSONObject;

/**
 * Reader: the article on its own, in a calm serif layout without ads, menus or pop-ups, with text size and Listen to
 * Page (read aloud on the phone). The article is lifted out of the page by a small script, then shown in a separate
 * view with JavaScript switched off, so nothing from the page can run here.
 */
final class SafariReader extends FrameLayout {
  /** Finds the block of the page with the most paragraph text and copies it with only plain article tags kept. */
  static final String EXTRACT="(function(){try{"
    +"var scores=new Map();function add(el,v){if(!el||el===document.documentElement)return;scores.set(el,(scores.get(el)||0)+v);}"
    +"document.querySelectorAll('p,pre').forEach(function(p){var t=(p.innerText||'').trim();if(t.length<40)return;var v=Math.min(t.length,1500)+t.split(',').length*20;add(p.parentElement,v);if(p.parentElement)add(p.parentElement.parentElement,v/2);});"
    +"var best=null,bs=0;scores.forEach(function(v,el){if(v>bs){bs=v;best=el;}});"
    +"var art=document.querySelector('article');if(art&&best&&(art.innerText||'').length>(best.innerText||'').length*0.6&&art.contains(best))best=art;"
    +"if(!best||bs<600)return {ok:false};"
    +"var bad=/(share|social|comment|related|promo|advert|ad-slot|newsletter|subscribe|recirc|popup|cookie|sidebar|byline-share)/i;"
    +"var keep={P:1,H1:1,H2:1,H3:1,H4:1,UL:1,OL:1,LI:1,BLOCKQUOTE:1,PRE:1,CODE:1,EM:1,STRONG:1,B:1,I:1,A:1,FIGURE:1,FIGCAPTION:1,BR:1};"
    +"function clean(n){var out=document.createElement('div');n.childNodes.forEach(function(c){"
    +"if(c.nodeType===3){out.appendChild(document.createTextNode(c.textContent));return;}if(c.nodeType!==1)return;var tag=c.tagName;"
    +"var cls=(typeof c.className==='string'?c.className:'')+' '+(c.id||'');if(bad.test(cls)&&tag!=='P')return;"
    +"if(/^(SCRIPT|STYLE|NOSCRIPT|IFRAME|FORM|BUTTON|INPUT|SELECT|TEXTAREA|SVG|NAV|ASIDE|FOOTER|DIALOG|VIDEO|AUDIO|OBJECT|EMBED)$/.test(tag))return;"
    +"if(getComputedStyle(c).display==='none'&&(c.textContent||'').length<300)return;"   // menus and pop-ups; folded article sections (phone Wikipedia) stay
    +"if(tag==='IMG'){var src=c.currentSrc||c.src||c.getAttribute('data-src');if(src&&/^https:/.test(src)&&!(c.naturalWidth>0&&c.naturalWidth<120)){var i=document.createElement('img');i.src=src;out.appendChild(i);}return;}"
    +"var inner=clean(c);if(keep[tag]){var e=document.createElement(tag);if(tag==='A'&&/^https?:/.test(c.href))e.setAttribute('href',c.href);"
    +"while(inner.firstChild)e.appendChild(inner.firstChild);if(e.textContent.trim()||e.querySelector('img'))out.appendChild(e);}"
    +"else{var block=/^(DIV|SECTION|ARTICLE|HEADER|MAIN)$/.test(tag);if(block&&inner.childNodes.length&&!inner.querySelector('p,h2,h3,li,img,blockquote')&&inner.textContent.trim().length>40){var pp=document.createElement('p');while(inner.firstChild)pp.appendChild(inner.firstChild);out.appendChild(pp);}else while(inner.firstChild)out.appendChild(inner.firstChild);}"
    +"});return out;}"
    +"var body=clean(best);var meta=function(s){var m=document.querySelector(s);return m?(m.content||''):'';};"
    +"var title=meta('meta[property=\"og:title\"]')||document.title||'';var h1=document.querySelector('h1');if(h1&&h1.innerText.trim().length>8)title=h1.innerText.trim();"
    +"var f=body.querySelector('h1');if(f&&f.textContent.trim()===title.trim())f.remove();"
    +"var text=(body.innerText||body.textContent||'').trim();"
    +"return {ok:true,title:title,byline:meta('meta[name=\"author\"]'),site:meta('meta[property=\"og:site_name\"]')||location.hostname.replace(/^www\\./,''),html:body.innerHTML,text:text.slice(0,60000),words:text.split(/\\s+/).length};"
    +"}catch(e){return {ok:false};}})()";

  final SafariActivity a;final WebView web;final String pageUrl,title,text;final JSONObject art;int size;TextToSpeech tts;boolean speaking;TextView listen;final Spring in;

  SafariReader(SafariActivity a,JSONObject art,String pageUrl){
    super(a);this.a=a;this.art=art;this.pageUrl=pageUrl;title=art.optString("title");text=art.optString("text");
    size=a.getSharedPreferences("safari",0).getInt("reader_size",19);
    SafariViews.Pal P=SafariViews.P;setBackgroundColor(P.dark?0xFF1C1C1E:0xFFFFFFFF);setClickable(true);
    web=new WebView(a);WebSettings s=web.getSettings();s.setJavaScriptEnabled(false);s.setAllowFileAccess(false);s.setAllowContentAccess(false);
    s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);s.setSafeBrowsingEnabled(true);s.setBlockNetworkLoads(false);
    web.setBackgroundColor(P.dark?0xFF1C1C1E:0xFFFFFFFF);web.setOverScrollMode(OVER_SCROLL_NEVER);
    web.setWebViewClient(new WebViewClient(){@Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){String u=r.getUrl().toString();
      if(u.startsWith("https://")||u.startsWith("http://")){close();a.loadInActive(u);}return true;}});
    addView(web,new LayoutParams(-1,-1));
    // Bottom capsule: Done · smaller · larger · Listen.
    // The status bar area stays solid so text doesn't scroll under the clock.
    View strip=new View(a);strip.setBackgroundColor(P.dark?0xF21C1C1E:0xF2FFFFFF);addView(strip,new LayoutParams(-1,a.insetTop,Gravity.TOP));
    LinearLayout bar=new LinearLayout(a);bar.setGravity(Gravity.CENTER_VERTICAL);bar.setBackground(SafariViews.round(P.dark?0xFF2C2C2E:0xFFF2F2F7,Glint.dp(a,26)));bar.setElevation(Glint.dp(a,8));
    bar.setPadding(Glint.dp(a,8),0,Glint.dp(a,8),0);
    bar.addView(pill("Done",true,this::close));bar.addView(pill("A",false,()->resize(-1)));bar.addView(pill("A",false,()->resize(1)));
    ((TextView)bar.getChildAt(1)).setTextSize(14);((TextView)bar.getChildAt(2)).setTextSize(21);
    bar.getChildAt(1).setContentDescription("Smaller text");bar.getChildAt(2).setContentDescription("Larger text");
    listen=pill("Listen",false,this::toggleListen);bar.addView(listen);
    if(SafariActivity.claudeInstalled(a))bar.addView(pill("Summarize",false,()->a.summarize(title,pageUrl,text)));
    LayoutParams bl=new LayoutParams(-2,Glint.dp(a,52),Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);bl.bottomMargin=a.insetBottom+Glint.dp(a,14);addView(bar,bl);
    render();
    setAlpha(0);setTranslationY(Glint.dp(a,40));
    in=new Spring(this,0,v->{setAlpha(Math.min(1,v));setTranslationY((1-v)*Glint.dp(a,40));},0.002f).tune(new float[]{0.38f,0.9f});
  }
  TextView pill(String label,boolean bold,Runnable run){
    TextView t=SafariViews.text(a,label,17,bold?620:500,bold?SafariViews.P.blue:SafariViews.P.label);t.setGravity(Gravity.CENTER);t.setPadding(Glint.dp(a,16),0,Glint.dp(a,16),0);
    t.setOnClickListener(v->{Haptics.tick(v);run.run();});t.setBackground(SafariViews.pressable(0,Glint.dp(a,20)));t.setContentDescription(label);
    t.setLayoutParams(new LinearLayout.LayoutParams(-2,-1));return t;
  }
  void show(ViewGroup host){host.addView(this,new ViewGroup.LayoutParams(-1,-1));in.to(1);a.systemBarIcons(SafariViews.P.dark?0xFF1C1C1E:0xFFFFFFFF);}
  void close(){stopListen();a.updateStatusColor();if(tts!=null){tts.shutdown();tts=null;}in.to(0,()->{ViewGroup p=(ViewGroup)getParent();if(p!=null)p.removeView(this);web.destroy();});a.reader=null;}
  void resize(int step){size=Math.max(14,Math.min(30,size+step*2));a.getSharedPreferences("safari",0).edit().putInt("reader_size",size).apply();render();}

  static String esc(String s){return s==null?"":s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;");}
  void render(){
    boolean dark=SafariViews.P.dark;String fg=dark?"#E6E6E6":"#1C1C1E",sub=dark?"#98989F":"#6C6C70",link=dark?"#0A84FF":"#007AFF",bg=dark?"#1C1C1E":"#FFFFFF";
    int top=Math.round(a.insetTop/getResources().getDisplayMetrics().density)+24;
    String by=art.optString("byline");String site=art.optString("site");int mins=Math.max(1,Math.round(art.optInt("words")/230f));
    String css="html{-webkit-text-size-adjust:100%}body{margin:0;background:"+bg+";color:"+fg+";font:"+size+"px/1.6 'Noto Serif',Georgia,serif;}"
      +"main{max-width:680px;margin:0 auto;padding:"+top+"px 24px 140px}.site{font:600 14px/1.3 sans-serif;color:"+sub+";text-transform:uppercase;letter-spacing:.04em}"
      +"h1.t{font:700 "+(size+11)+"px/1.18 sans-serif;margin:.35em 0 .3em;letter-spacing:-.01em}.by{font:15px/1.4 sans-serif;color:"+sub+";margin-bottom:1.6em}"
      +"h2,h3,h4{font-family:sans-serif;line-height:1.25;margin:1.5em 0 .5em}p,li{margin:0 0 1em}a{color:"+link+";text-decoration:none}"
      +"img{max-width:100%;height:auto;border-radius:12px;display:block;margin:1.2em auto}figcaption{font:14px/1.4 sans-serif;color:"+sub+";margin-top:-.6em}"
      +"blockquote{margin:1.2em 0;padding-left:1em;border-left:3px solid "+sub+";color:"+sub+"}pre,code{font-size:.85em;white-space:pre-wrap;word-break:break-word}";
    String head="<div class=site>"+esc(site)+"</div><h1 class=t>"+esc(title)+"</h1><div class=by>"+(by.isEmpty()?"":esc(by)+" · ")+mins+" min read</div>";
    String page="<!doctype html><html><head><meta name=viewport content='width=device-width,initial-scale=1'><style>"+css+"</style></head><body><main>"+head+art.optString("html")+"</main></body></html>";
    int y=web.getScrollY();web.loadDataWithBaseURL(pageUrl,page,"text/html","utf-8",null);if(y>0)web.postDelayed(()->web.scrollTo(0,y),120);
  }

  // Listen to Page
  void toggleListen(){if(speaking){stopListen();return;}
    if(tts==null){tts=new TextToSpeech(a,st->{if(st==TextToSpeech.SUCCESS)post(this::speak);else post(()->a.hud("Listen isn't available","warning"));});}else speak();}
  void speak(){
    if(tts==null)return;tts.setLanguage(Locale.getDefault());speaking=true;listen.setText("Pause");
    String all=(title+". "+text).replaceAll("\\s+"," ");int i=0,n=0;
    while(i<all.length()){int end=Math.min(all.length(),i+3500);if(end<all.length()){int dot=all.lastIndexOf(". ",end);if(dot>i+500)end=dot+1;}
      tts.speak(all.substring(i,end),n==0?TextToSpeech.QUEUE_FLUSH:TextToSpeech.QUEUE_ADD,null,"r"+n);i=end;n++;}
    final int last=n-1;tts.setOnUtteranceProgressListener(new android.speech.tts.UtteranceProgressListener(){
      @Override public void onStart(String id){} @Override public void onError(String id){post(()->stopListen());}
      @Override public void onDone(String id){if(id.equals("r"+last))post(()->stopListen());}});
  }
  void stopListen(){speaking=false;if(listen!=null)listen.setText("Listen");if(tts!=null)tts.stop();}
}
