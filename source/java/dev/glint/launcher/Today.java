package dev.glint.launcher;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.text.SimpleDateFormat;
import java.util.*;

/** Smart Stack pages. Each is a glass card whose first child is the content (for inner parallax). */
final class Today {
  private Today(){}

  // ---------------- shared helpers ----------------

  /** "4 PM", "4:30 PM" — with a non-breaking space so a time never splits across lines. */
  static String clock(long t){return new SimpleDateFormat("h:mm a",Locale.US).format(new Date(t)).replace(":00 "," ").replace(' ','\u00A0');}
  static String clockShort(long t){String s=new SimpleDateFormat("h:mm",Locale.US).format(new Date(t));return s.endsWith(":00")?s.substring(0,s.length()-3):s;}

  /** "Now · ends 4:45", "in 13 min", "4–5 PM", "Tomorrow 9 AM", "Thu 2:30 PM", "All day". */
  static String when(CalendarFeed.Event e,long now){
    if(e.allDay)return CalendarFeed.sameDay(e.begin,now)||e.now(now)?"All day":dayName(e.begin,now)+" · all day";
    if(e.now(now))return "Now · ends "+clock(e.end);
    long mins=(e.begin-now)/60000;
    if(mins<60)return "in "+Math.max(1,mins)+" min · "+clock(e.begin);
    if(CalendarFeed.sameDay(e.begin,now))return clock(e.begin)+" – "+clock(e.end);
    return dayName(e.begin,now)+"\u00A0"+clock(e.begin);
  }
  static String dayName(long t,long now){
    if(CalendarFeed.sameDay(t,now+86400000L))return "Tomorrow";
    // Within the week a weekday is clear; a week or more out, "Tue" could mean tomorrow, so give the date.
    long days=Math.round((startOfDay(t)-startOfDay(now))/86400000.0);
    return new SimpleDateFormat(days>=7?"MMM\u00A0d":"EEE",Locale.US).format(new Date(t));
  }
  static long startOfDay(long t){Calendar c=Calendar.getInstance();c.setTimeInMillis(t);c.set(Calendar.HOUR_OF_DAY,0);c.set(Calendar.MINUTE,0);c.set(Calendar.SECOND,0);c.set(Calendar.MILLISECOND,0);return c.getTimeInMillis();}
  /** Tidy text from other apps: one "…" instead of "...", no space before it, and curly quotes. */
  static String clean(CharSequence s){
    if(s==null)return "";
    String t=s.toString().replaceAll("\\.{3,}","\u2026").replaceAll("\\s+\u2026","\u2026");
    t=t.replaceAll("(^|[\\s(\\[])\"","$1\u201C").replace('"','\u201D');
    return t.trim();
  }
  /** A small glass chip for a quiet, optional action. */
  static TextView chip(Context c,String label,Runnable run){
    TextView t=Glint.text(c,label,12,600,Glint.INK);t.setGravity(Gravity.CENTER);t.setPadding(Glint.dp(c,10),0,Glint.dp(c,10),0);t.setMinHeight(Glint.dp(c,26));
    t.setBackground(Glint.glass(c,13,0x29FFFFFF));t.setOnClickListener(v->run.run());StudioMotion.press(t,0.94f);t.setContentDescription(label);return t;
  }
  /** Header icons share one 24 dp slot so every card's title starts at the same x. */
  static ImageView headGlyph(Context c,Drawable d){ImageView i=new ImageView(c);i.setImageDrawable(d);int p=Glint.dp(c,2);i.setPadding(p,p,p,p);return i;}
  static String ago(long t){
    long m=Math.max(0,(System.currentTimeMillis()-t)/60000);
    if(m<1)return "now";if(m<60)return m+"m";if(m<1440)return (m/60)+"h";return (m/1440)+"d";
  }
  static String relativeTime(long t){String age=ago(t);return age.equals("now")?"just now":age+" ago";}

  /** Show as many whole lines as the space allows, so text never stops mid-line or mid-word at a clipped edge. */
  static void fitLines(TextView t){
    t.addOnLayoutChangeListener((v,l,tp,r,b,ol,ot,or,ob)->{
      float lh=t.getLineHeight();if(lh<=0)return;
      int avail=(b-tp)-t.getPaddingTop()-t.getPaddingBottom();int lines=Math.max(1,(int)Math.floor(avail/lh));
      if(t.getMaxLines()!=lines)t.post(()->t.setMaxLines(lines));
      t.post(()->tidyEllipsis(t));
    });
  }
  /** When text must be shortened, end on a whole word with no stray space or comma before the "…". */
  static void tidyEllipsis(TextView t){
    android.text.Layout l=t.getLayout();if(l==null||l.getLineCount()==0)return;
    int last=l.getLineCount()-1;if(l.getEllipsisCount(last)<=0)return;
    int cut=l.getLineStart(last)+l.getEllipsisStart(last);CharSequence all=t.getText();if(cut<=0||cut>all.length())return;
    String head=all.subSequence(0,cut).toString().replaceAll("[\\s,;:\\u2013\\u2014-]+$","");
    // End on a whole word: drop a partial last word unless that would throw away a long stretch.
    int space=head.lastIndexOf(' ');if(space>0&&space>head.length()-24)head=head.substring(0,space).replaceAll("[\\s,;:\\u2013\\u2014-]+$","");
    t.setText(head+"\u2026");
  }
  /** "Larry Rodriguez, Larry Delgadillo, Angela" → "Larry Rodriguez & 2 others". */
  static String shortName(String s){
    if(s==null)return "";String[] parts=s.split(",\\s*");
    if(parts.length>=3)return parts[0].trim()+" & "+(parts.length-1)+" others";
    return s;
  }
  /** Labels under icons shrink a little rather than truncate. */
  static void label(TextView t,float maxSp){
    t.setMaxLines(1);t.setEllipsize(TextUtils.TruncateAt.END);   // not setSingleLine: that scrolls horizontally and disables auto-size
    t.setAutoSizeTextTypeUniformWithConfiguration(9,Math.round(maxSp),1,android.util.TypedValue.COMPLEX_UNIT_SP);
  }

  /** Values change with a short cross-slide instead of popping. */
  static void tick(TextView t,CharSequence value){
    // Compare with what was last asked for (the view may show a tidied, shortened form of it).
    Object asked=t.getTag(R.id.rose_slot);
    if(asked!=null?TextUtils.equals((CharSequence)asked,value):TextUtils.equals(t.getText(),value))return;
    t.setTag(R.id.rose_slot,value==null?"":value.toString());
    t.setText(value);
    if(t.isShown()&&StudioMotion.enabled(t.getContext())){
      t.setAlpha(0.15f);t.setTranslationY(Glint.dp(t.getContext(),6));
      Spring.to(t,Spring.ALPHA,1,Spring.STANDARD);Spring.to(t,Spring.Y,0,Spring.STANDARD);
    }
  }

  static FrameLayout card(Context c){
    FrameLayout card=new FrameLayout(c);card.setBackground(Glint.glass(c,26,0x1FFFFFFF));card.setClipToOutline(true);
    card.setOutlineProvider(new ViewOutlineProvider(){public void getOutline(View v,Outline o){o.setPath(Squircle.path(new RectF(0,0,v.getWidth(),v.getHeight()),Glint.dp(c,26)));}});
    return card;
  }
  static LinearLayout column(Context c){LinearLayout l=new LinearLayout(c);l.setOrientation(LinearLayout.VERTICAL);return l;}
  /**
   * A card's list, made to fit: whatever doesn't fit fades out softly at the edge instead of being sliced, and you
   * can scroll it with a finger. The list stops at its ends inside the card.
   */
  static ScrollView fitted(Context c,View list){
    BounceScroll s=new BounceScroll(c);s.passWhenFits=true;s.setOverScrollMode(View.OVER_SCROLL_NEVER);s.setVerticalScrollBarEnabled(false);s.setVerticalFadingEdgeEnabled(true);s.setFadingEdgeLength(Glint.dp(c,22));
    s.addView(list,new FrameLayout.LayoutParams(-1,-2));return s;
  }
  static LinearLayout row(Context c){LinearLayout l=new LinearLayout(c);l.setGravity(Gravity.CENTER_VERTICAL);return l;}

  static TextView pill(Context c,String label,String glyph,Runnable run){return pill(c,label,glyph,run,false);}
  /** Primary actions are solid white; secondary ones are glass. A trailing ↗ marks actions that leave Glint. */
  static TextView primary(Context c,String label,boolean leaves,Runnable run){return pill(c,label,leaves?"out":null,run,true);}
  static TextView pill(Context c,String label,String glyph,Runnable run,boolean primary){
    TextView t=Glint.text(c,label,primary?14:13.5f,primary?680:600,primary?0xFF0A0A0C:Glint.INK);t.setGravity(Gravity.CENTER);t.setPadding(Glint.dp(c,16),0,Glint.dp(c,16),0);t.setMinHeight(Glint.dp(c,38));
    if(primary){GradientDrawable g=new GradientDrawable();g.setColor(0xF2FFFFFF);g.setCornerRadius(Glint.dp(c,19));t.setBackground(g);}else t.setBackground(Glint.glass(c,19,0x24FFFFFF));
    if(glyph!=null&&!glyph.equals("chevron")){Drawable d=Glyphs.make(c,glyph,primary?0xFF0A0A0C:Glint.INK);if(glyph.equals("out"))((Glyphs)d).weight=2.3f;int s=Glint.dp(c,glyph.equals("out")?14:15);d.setBounds(0,0,s,s);
      if(glyph.equals("out")){t.setCompoundDrawables(null,null,d,null);t.setCompoundDrawablePadding(Glint.dp(c,2));t.setPadding(Glint.dp(c,16),0,Glint.dp(c,11),0);}
      else{t.setCompoundDrawables(d,null,null,null);t.setCompoundDrawablePadding(Glint.dp(c,6));}}
    t.setOnClickListener(v->run.run());StudioMotion.press(t,0.94f);t.setContentDescription(label);
    return t;
  }

  static ImageView appIcon(HomeActivity h,String pkg,int dp){ImageView i=new ImageView(h);i.setImageBitmap(h.icon(pkg,Glint.dp(h,dp)));return i;}

  /** Recording time for a bitrate in Mbps, keeping 10% of free space. */

  // ---------------- Today ----------------

  static final class TodayPage extends FrameLayout {
    final HomeActivity h;final LinearLayout content,events;final TextView weekday,date,month,status,sun,addICloud;
    String fullWeekday="",shortWeekday="";
    TodayPage(HomeActivity h){
      super(h);this.h=h;FrameLayout.LayoutParams fp;
      LiquidGlass.apply(this,26,LiquidGlass.Style.REGULAR,Glint.CARD_TINT);setClipToOutline(true);
      boolean largeType=getResources().getConfiguration().fontScale>=1.5f;
      content=row(h);content.setGravity(Gravity.TOP);content.setPadding(Glint.dp(h,18),Glint.dp(h,largeType?5:16),Glint.dp(h,16),Glint.dp(h,largeType?5:14));
      LinearLayout left=column(h);
      weekday=Glint.caps(h,"",Glint.ALERT);weekday.setSingleLine();weekday.setEllipsize(TextUtils.TruncateAt.END);left.addView(weekday);weekday.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->fitWeekday());
      date=Glint.numerals(Glint.text(h,"",54,300,Glint.INK));date.setMaxLines(1);date.setPadding(0,Glint.dp(h,2),0,0);left.addView(date);
      month=Glint.text(h,"",13,520,Glint.INK2);month.setPadding(0,Glint.dp(h,2),0,0);left.addView(month);
      int dateWidth=Math.max(Glint.dp(h,92),(int)Math.ceil(date.getPaint().measureText("31"))+Glint.dp(h,2));
      content.addView(fitted(h,left),new LinearLayout.LayoutParams(dateWidth,-1));
      LinearLayout right=column(h);
      events=column(h);right.addView(fitted(h,events),new LinearLayout.LayoutParams(-1,0,1));
      sun=Glint.numerals(Glint.text(h,"",12,520,Glint.INK2));sun.setSingleLine();sun.setVisibility(GONE);
      LinearLayout foot=row(h);foot.setPadding(0,Glint.dp(h,4),0,0);
      status=Glint.badge(h,"",Glint.SAVED);foot.addView(status,new LinearLayout.LayoutParams(0,-2,1));
      addICloud=chip(h,"Add iCloud",()->h.setupICloud());addICloud.setVisibility(GONE);foot.addView(addICloud);
      right.addView(foot);
      content.addView(right,new LinearLayout.LayoutParams(0,-1,1));
      addView(content,new LayoutParams(-1,-1));
      setContentDescription("Today");
    }

    void fitWeekday(){
      float needed=weekday.getPaint().measureText(fullWeekday)+Math.max(0,fullWeekday.length()-1)*weekday.getLetterSpacing()*weekday.getTextSize();
      int available=weekday.getWidth()-weekday.getPaddingLeft()-weekday.getPaddingRight();
      String text=available>0&&needed>available?shortWeekday:fullWeekday;
      if(!text.contentEquals(weekday.getText()))weekday.setText(text);
      weekday.setContentDescription(fullWeekday);
    }

    void update(List<CalendarFeed.Event> list,CalendarFeed.Status st,SunLight.Light light){
      long now=System.currentTimeMillis();Date d=new Date(now);
      weekday.setTextColor(Glint.legible(light==null?Glint.ALERT:light.accent));
      fullWeekday=new SimpleDateFormat("EEEE",Locale.US).format(d).toUpperCase(Locale.US);shortWeekday=new SimpleDateFormat("EEE",Locale.US).format(d).toUpperCase(Locale.US);fitWeekday();
      String dn=new SimpleDateFormat("d",Locale.US).format(d);tick(date,dn);
      Rect gb=new Rect();date.getPaint().getTextBounds(dn,0,dn.length(),gb);date.setTranslationX(-gb.left);   // the digit's ink, not its box, lines up with "MONDAY"
      tick(month,new SimpleDateFormat("MMMM",Locale.US).format(d));
      events.removeAllViews();
      ArrayList<CalendarFeed.Event> show=new ArrayList<>();
      for(CalendarFeed.Event e:list){if(show.size()>=12)break;show.add(e);}
      SunLight.Day day=SunLight.day(now,TimeZone.getDefault());
      String sunLine;
      if(day.goldenEveningStart>now)sunLine="Golden hour "+clock(day.goldenEveningStart)+" · Sunset "+clock(day.sunset);
      else if(day.sunset>now)sunLine="Golden hour now · Sunset "+clock(day.sunset);
      else if(day.blueEveningEnd>now)sunLine="Blue hour until "+clock(day.blueEveningEnd);
      else{SunLight.Day next=SunLight.day(now+86400000L,TimeZone.getDefault());sunLine="Sunrise "+clock(next.sunrise);}
      if(st==null){
        events.addView(message("Checking calendars…","",null,null));
      }else if(!st.permission){
        if(Edition.PERSONAL)events.addView(message("Your calendars, here","Allow calendar access to see what's next from iCloud and Google.","Allow",h::requestCalendar));
        else events.addView(message("Daylight · "+day.place.name,sunLine,"Add calendar",h::requestCalendar));
      }else if(show.isEmpty()){
        events.addView(message("Nothing scheduled","The next 8 days are clear.",null,null));
      }else for(CalendarFeed.Event e:show){try{events.addView(eventRow(e,now,show.size()<=1?2:1));}catch(Exception bad){android.util.Log.w("GlintToday","Skipped an event row",bad);}}
      Drawable sd=Glyphs.make(h,"sun",light==null?Glint.INK2:Glint.legible(light.accent));int s=Glint.dp(h,14);sd.setBounds(0,0,s,s);sun.setCompoundDrawables(sd,null,null,null);sun.setCompoundDrawablePadding(Glint.dp(h,6));
      tick(sun,sunLine);sun.setVisibility(GONE);
      status.setVisibility(!Edition.PERSONAL&&st!=null&&!st.permission?GONE:VISIBLE);
      if(st==null||!st.permission){setStatus("Calendar access off",Glint.UNAVAILABLE,()->h.requestCalendar());addICloud.setVisibility(GONE);}
      else if(st.icloudProblem){setStatus("iCloud needs attention",Glint.UNAVAILABLE,()->h.setupICloud());addICloud.setVisibility(GONE);}
      else if(st.icloudStale){setStatus(st.icloudSynced>0?"iCloud · synced "+relativeTime(st.icloudSynced):"iCloud · not synced yet",Glint.UNAVAILABLE,()->h.setupICloud());addICloud.setVisibility(GONE);}
      else if(!st.icloud){setStatus("Live · Google",Glint.LIVE,null);addICloud.setVisibility(VISIBLE);}
      else{setStatus("Live · iCloud and Google",Glint.LIVE,null);addICloud.setVisibility(GONE);}
    }
    void setStatus(String s,int dot,Runnable action){
      TextView b=Glint.badge(h,s,dot);status.setCompoundDrawables(b.getCompoundDrawables()[0],null,null,null);tick(status,s);
      status.setTextColor(Glint.INK3);
      status.setOnClickListener(action==null?null:v->action.run());status.setClickable(action!=null);
    }
    View eventRow(CalendarFeed.Event e,long now){return eventRow(e,now,2);}
    View eventRow(CalendarFeed.Event e,long now,int titleLines){
      LinearLayout r=row(h);r.setPadding(0,0,0,Glint.dp(h,9));
      View bar=new View(h);GradientDrawable g=new GradientDrawable();g.setColor(e.color);g.setCornerRadius(Glint.dp(h,2));bar.setBackground(g);
      r.addView(bar,new LinearLayout.LayoutParams(Glint.dp(h,3.5f),-1));   // spans the whole event, title to time
      LinearLayout w=column(h);w.setPadding(Glint.dp(h,10),0,0,0);
      TextView t=Glint.text(h,e.title,16,620,Glint.INK);t.setMaxLines(titleLines);t.setEllipsize(TextUtils.TruncateAt.END);t.setLineSpacing(0,1.02f);w.addView(t);
      String[] parts=e.location.split(",");String first=parts.length>0?parts[0].trim():"";String place=first.isEmpty()?"":" · "+first;
      TextView when=Glint.numerals(Glint.text(h,(e.invited?"Invited · ":"")+when(e,now)+place,12,500,e.now(now)?Glint.LIVE:Glint.INK2));when.setSingleLine();when.setEllipsize(TextUtils.TruncateAt.END);when.setPadding(0,Glint.dp(h,2),0,0);w.addView(when);
      r.addView(w,new LinearLayout.LayoutParams(0,-2,1));
      r.setContentDescription(e.title+", "+when.getText()+", "+e.source+" calendar");
      r.setOnClickListener(v->h.openEvent(e,v));StudioMotion.press(r,0.97f);
      return r;
    }
    View message(String title,String body,String action,Runnable run){
      TextView b=Glint.text(h,body,12.5f,430,Glint.INK2);b.setPadding(0,Glint.dp(h,3),0,Glint.dp(h,8));b.setMaxLines(3);b.setEllipsize(TextUtils.TruncateAt.END);
      LinearLayout m=action==null?column(h):new FitMessage(h,b);
      m.addView(Glint.text(h,title,15,640,Glint.INK));
      m.addView(b);
      if(action!=null){LinearLayout r=row(h);r.addView(pill(h,action,null,run));m.addView(r);}
      return m;
    }
    /**
     * A message with an action, in a card that can be short (a cover screen, a short window): the explanation gives up
     * lines, then disappears, before the action would slide under the card's edge fade. The title and the action stay.
     */
    static final class FitMessage extends LinearLayout {
      final TextView body;View scroll;
      final View.OnLayoutChangeListener follow=(v,l,t,r,bt,ol,ot,or,ob)->{if(bt-t!=ob-ot)requestLayout();};
      FitMessage(Context c,TextView body){super(c);setOrientation(VERTICAL);this.body=body;}
      @Override protected void onAttachedToWindow(){super.onAttachedToWindow();for(android.view.ViewParent p=getParent();p instanceof View;p=p.getParent())if(p instanceof ScrollView){scroll=(View)p;scroll.addOnLayoutChangeListener(follow);break;}}
      @Override protected void onDetachedFromWindow(){if(scroll!=null)scroll.removeOnLayoutChangeListener(follow);scroll=null;super.onDetachedFromWindow();}
      @Override protected void onMeasure(int ws,int hs){
        body.setVisibility(body.length()==0?GONE:VISIBLE);body.setMaxLines(3);
        super.onMeasure(ws,hs);
        int room=scroll==null?0:scroll.getHeight()-scroll.getPaddingTop()-scroll.getPaddingBottom();
        for(int lines=2;room>0&&getMeasuredHeight()>room&&lines>=0&&body.getVisibility()==VISIBLE;lines--){
          if(lines==0)body.setVisibility(GONE);else body.setMaxLines(lines);
          super.onMeasure(ws,hs);
        }
      }
    }
  }

  // ---------------- Claude / ChatGPT ----------------

  static final class AgentPage extends FrameLayout {
    final HomeActivity h;final String name,pkg;final LinearLayout content,transcript;final TextView title,preview,badge;final LinearLayout actions;final ScrollView scroll;long shownMirror=-1;ImageView headIcon;TextView nameView;
    // In a short card the buttons give way to the conversation (tapping the card still continues it).
    @Override protected void onSizeChanged(int w,int hh,int ow,int oh){super.onSizeChanged(w,hh,ow,oh);roomy=hh>Glint.dp(h,250);layoutActions();}
    Runnable primary=()->{};
    AgentPage(HomeActivity h,String name,String pkg){
      super(h);this.h=h;this.name=name;this.pkg=pkg;
      LiquidGlass.apply(this,26,LiquidGlass.Style.REGULAR,Glint.CARD_TINT);setClipToOutline(true);
      content=column(h);content.setPadding(Glint.dp(h,18),Glint.dp(h,16),Glint.dp(h,18),Glint.dp(h,14));
      LinearLayout head=row(h);
      headIcon=appIcon(h,pkg,24);head.addView(headIcon,new LinearLayout.LayoutParams(Glint.dp(h,24),Glint.dp(h,24)));
      TextView n=Glint.text(h,name,15,640,Glint.INK);n.setPadding(Glint.dp(h,9),0,0,0);head.addView(n,new LinearLayout.LayoutParams(0,-2,1));nameView=n;
      badge=Glint.badge(h,"",Glint.SAVED);head.addView(badge);
      content.addView(head);
      title=Glint.text(h,"",18,650,Glint.INK);title.setMaxLines(2);title.setEllipsize(TextUtils.TruncateAt.END);title.setPadding(0,Glint.dp(h,12),0,0);content.addView(title);
      preview=Glint.text(h,"",13.5f,430,Glint.INK2);preview.setLineSpacing(0,1.1f);preview.setPadding(0,Glint.dp(h,5),0,0);
      // The body scrolls inside the card (the stack hands the swipe over), so a long reply or a whole conversation fits.
      scroll=fitted(h,transcript=column(h));transcript.addView(preview);
      content.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
      actions=row(h);content.addView(actions);
      addView(content,new LayoutParams(-1,-1));
      setOnClickListener(v->primary.run());
    }
    void update(LiveHub.Note live,AgentFeed.Brief brief,long syncedAt){update(live,brief,syncedAt,null);}
    void update(LiveHub.Note live,AgentFeed.Brief brief,long syncedAt,AppMirror.Snapshot mirror){
      long now=System.currentTimeMillis();
      urgent=false;
      boolean useMirror=mirror!=null&&!mirror.lines.isEmpty()&&(live==null||mirror.at>=live.time-5_000L);
      if(useMirror){
        // What's on screen in the app itself: is it still working, waiting on you, or done?
        String state;int dot;
        if(mirror.needs){state="Needs you";dot=Glint.UNAVAILABLE;urgent=true;}
        else if(mirror.working&&now-mirror.at<20*60_000L){state=mirror.live()?"Working…":"Working · "+relativeTime(mirror.at);dot=Glint.SYNCED;}
        else{state=mirror.live()?"Live":"Done · "+relativeTime(mirror.changedAt);dot=mirror.live()?Glint.LIVE:Glint.LIVE;}
        setBadge(state,dot);
        String t=mirror.title.isEmpty()?name:mirror.title;tick(title,clean(t));
        long sig=mirror.changedAt*31+(mirror.needs?1:0)+(mirror.working?2:0);
        if(sig!=shownMirror){shownMirror=sig;showReply(mirror);}
        Runnable go=()->h.launch(pkg,this);primary=go;
        actions.removeAllViews();
        if(mirror.needs)actions.addView(primary(h,"Review in "+name,true,go));
        else{actions.addView(primary(h,"Continue",true,go));space();actions.addView(pill(h,"Ask "+name,null,()->h.compose(name,pkg)));}
        ArrayList<String> reply=mirror.reply();
        setContentDescription(name+". "+state+". "+t+(reply.isEmpty()?"":". "+reply.get(reply.size()-1)));
        layoutActions();return;
      }
      if(shownMirror!=-1){shownMirror=-1;transcript.removeAllViews();transcript.addView(preview);}
      String state;int dot;String t,p;Runnable go;String goLabel;
      actions.removeAllViews();
      if(live!=null){
        // These apps post when a reply is finished, or when they stop to ask you something.
        urgent=asks(live);
        state=urgent?"Needs you":"Finished · "+ago(live.time);dot=urgent?Glint.UNAVAILABLE:Glint.LIVE;
        t=live.title.isEmpty()?name:live.title;p=live.text;go=()->h.openNote(live,this);goLabel="Open";
        int shown=0;
        if(live.actions!=null)for(android.app.Notification.Action a:live.actions){
          if(a==null||a.title==null||shown>=2)continue;String label=a.title.toString();
          Runnable press=LiveHub.needsReply(a)
            ?()->h.ask(label,"",text->{if(!text.isEmpty()&&h.hub.act(live,a,text,h))h.toast("Sent to "+name);})
            :()->{if(h.hub.act(live,a,null,h)){Haptics.confirm(this);h.toast(label+" · "+name);}};
          if(shown>0)space();
          actions.addView(shown==0?primary(h,label,false,press):pill(h,label,null,press));shown++;urgent=true;
        }
        if(shown>0){space();actions.addView(pill(h,"Open",null,go));}
        else{actions.addView(primary(h,"Continue",true,go));space();actions.addView(pill(h,"Ask "+name,null,()->h.compose(name,pkg)));}
      }else if(brief!=null){
        boolean fresh=syncedAt>0&&now-syncedAt<180000;
        boolean recent=now-brief.updated<3600_000L;   // blue only while the work itself is recent, not just the sync
        state=(fresh?"Mac · seen ":"Saved · seen ")+relativeTime(brief.updated);dot=fresh&&recent?Glint.SYNCED:Glint.SAVED;t=brief.title;p=brief.preview;
        if(!brief.url.isEmpty()){go=()->h.openUrl(brief.url,pkg);goLabel="Continue";}
        else{go=()->h.agentBrief(name,pkg,brief,syncedAt);goLabel="Summary";}
        actions.addView(primary(h,goLabel,!goLabel.equals("Summary"),go));space();actions.addView(pill(h,"Ask "+name,null,()->h.compose(name,pkg)));
      }else{
        state="No recent work";dot=Glint.UNAVAILABLE;t="Start something new";p="New "+name+" replies appear here the moment the app posts them.";go=()->h.launch(pkg,this);
        actions.addView(primary(h,"Open",true,go));space();actions.addView(pill(h,"Ask "+name,null,()->h.compose(name,pkg)));
      }
      setBadge(state,dot);
      tick(title,clean(t));tick(preview,clean(p));
      primary=go;
      setContentDescription(name+". "+state+". "+t);
      layoutActions();
    }
    boolean roomy,urgent;
    /** Buttons show when there's room, or always when the app is waiting on you. */
    void layoutActions(){actions.setVisibility(roomy||urgent?VISIBLE:GONE);title.setMaxLines(roomy?2:1);}
    void space(){actions.addView(new View(h),new LinearLayout.LayoutParams(Glint.dp(h,8),1));}
    void setBadge(String state,int dot){TextView b=Glint.badge(h,state,dot);badge.setCompoundDrawables(b.getCompoundDrawables()[0],null,null,null);tick(badge,state);badge.setTextColor(dot==Glint.UNAVAILABLE?Glint.UNAVAILABLE:Glint.INK2);}
    static final java.util.regex.Pattern ASKING=java.util.regex.Pattern.compile("(?i)(needs your (approval|input|permission)|waiting (for|on) (your (approval|input|permission)|you to)|requires your (approval|input|permission)|approval (requested|required)|permission (requested|required)|please (approve|confirm))");
    static boolean asks(LiveHub.Note n){
      if(ASKING.matcher(n.title+" "+n.text).find())return true;
      if(n.actions!=null)for(android.app.Notification.Action a:n.actions)if(a!=null&&a.title!=null&&a.title.toString().matches("(?i)(allow|approve|deny|yes|no|accept|reject).*"))return true;
      return false;
    }
    /** Just the conversation that matters: your last message as a small bubble, then the reply (tool chatter left out). */
    void showReply(AppMirror.Snapshot m){
      transcript.removeAllViews();
      AppMirror.Line mine=m.lastMine();
      if(mine!=null){
        TextView v=Glint.text(h,mine.text,13f,500,Glint.INK);v.setLineSpacing(0,1.1f);v.setMaxLines(2);v.setEllipsize(TextUtils.TruncateAt.END);
        v.setBackground(Glint.glass(h,14,0x2EFFFFFF));v.setPadding(Glint.dp(h,10),Glint.dp(h,6),Glint.dp(h,10),Glint.dp(h,6));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);lp.topMargin=Glint.dp(h,6);lp.gravity=Gravity.END;lp.leftMargin=Glint.dp(h,40);transcript.addView(v,lp);
      }
      ArrayList<String> reply=m.reply();
      for(String r:reply){TextView v=Glint.text(h,r,13.5f,430,Glint.INK2);v.setLineSpacing(0,1.12f);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=Glint.dp(h,6);transcript.addView(v,lp);}
      if(m.working&&!m.needs){TextView v=Glint.text(h,"Working…",13f,560,Glint.SYNCED);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);lp.topMargin=Glint.dp(h,8);transcript.addView(v,lp);}
      if(m.needs){TextView v=Glint.text(h,m.ask.isEmpty()?name+" is waiting for your OK":m.ask,13.5f,600,Glint.UNAVAILABLE);v.setLineSpacing(0,1.1f);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=Glint.dp(h,8);transcript.addView(v,lp);}
      if(transcript.getChildCount()==0){preview.setText("");transcript.addView(preview);}
      scroll.post(()->scroll.fullScroll(View.FOCUS_DOWN));
    }
  }

  // ---------------- Claude & ChatGPT, one card ----------------

  /**
   * Both assistants in one live card: it shows whichever you used last (what's on screen in the app, or its latest
   * reply), with a source-aware workspace for phone updates and Mac coding tasks.
   */
  static final class AssistantsPage extends AgentWidget {
    AssistantsPage(HomeActivity h){super(h);}
  }

  // ---------------- Notifications ----------------

  static final class InboxPage extends FrameLayout {
    final HomeActivity h;final LinearLayout content,list;final TextView badge;
    InboxPage(HomeActivity h){
      super(h);this.h=h;LiquidGlass.apply(this,26,LiquidGlass.Style.REGULAR,Glint.CARD_TINT);setClipToOutline(true);
      content=column(h);content.setPadding(Glint.dp(h,18),Glint.dp(h,16),Glint.dp(h,18),Glint.dp(h,12));
      LinearLayout head=row(h);
      head.addView(headGlyph(h,Glyphs.make(h,"bell",Glint.INK)),new LinearLayout.LayoutParams(Glint.dp(h,24),Glint.dp(h,24)));
      TextView n=Glint.text(h,"Notifications",15,640,Glint.INK);n.setPadding(Glint.dp(h,9),0,0,0);head.addView(n,new LinearLayout.LayoutParams(0,-2,1));
      badge=Glint.badge(h,"",Glint.SAVED);head.addView(badge);content.addView(head);
      list=column(h);list.setPadding(0,Glint.dp(h,10),0,Glint.dp(h,6));content.addView(fitted(h,list),new LinearLayout.LayoutParams(-1,0,1));
      addView(content,new LayoutParams(-1,-1));
      setOnClickListener(v->h.openFeed());
    }
    void update(LiveHub hub){
      list.removeAllViews();
      boolean access=hub.accessGranted();
      String state=access?(hub.service!=null?"Live":"Connecting"):"Off";int dot=access?Glint.LIVE:Glint.UNAVAILABLE;
      TextView b=Glint.badge(h,state,dot);badge.setCompoundDrawables(b.getCompoundDrawables()[0],null,null,null);tick(badge,state);
      if(!access){
        // It fits the card (the explanation gives way first), so Turn on is never under the fade and swipes reach the stack.
        TextView t=Glint.text(h,"Turn on notification access for Glint. Nothing leaves your phone.",12.5f,430,Glint.INK2);t.setPadding(0,Glint.dp(h,3),0,Glint.dp(h,8));t.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout m=new TodayPage.FitMessage(h,t);
        m.addView(Glint.text(h,"See your latest notification right on Home",15,620,Glint.INK));m.addView(t);
        LinearLayout r=row(h);r.addView(pill(h,"Turn on",null,()->MediaAccess.guide(h)));m.addView(r);list.addView(m);
        return;
      }
      List<LiveHub.Note> notes=hub.recent();
      if(notes.isEmpty()){list.addView(Glint.text(h,"You're all caught up",15,620,Glint.INK));TextView t=Glint.text(h,"New notifications land here and on the island above.",12.5f,430,Glint.INK2);t.setPadding(0,Glint.dp(h,3),0,0);list.addView(t);return;}
      // Three one-line rows when there are three or more; otherwise two rows with room for two lines each.
      boolean three=notes.size()>=3;
      for(int i=0;i<Math.min(12,notes.size());i++){
        LiveHub.Note note=notes.get(i);
        LinearLayout r=row(h);r.setPadding(0,0,0,Glint.dp(h,three?6:8));
        r.addView(appIcon(h,note.pkg,30),new LinearLayout.LayoutParams(Glint.dp(h,30),Glint.dp(h,30)));
        LinearLayout w=column(h);w.setPadding(Glint.dp(h,10),0,0,0);
        LinearLayout top=row(h);
        TextView ti=Glint.text(h,clean(shortName(note.title.isEmpty()?note.app:note.title)),13.5f,620,Glint.INK);ti.setSingleLine();ti.setEllipsize(TextUtils.TruncateAt.END);top.addView(ti,new LinearLayout.LayoutParams(0,-2,1));
        top.addView(Glint.numerals(Glint.text(h,ago(note.time),11.5f,500,Glint.INK3)));w.addView(top);
        TextView tx=Glint.text(h,clean(note.text),12.5f,430,Glint.INK2);tx.setMaxLines(three?1:2);tx.setEllipsize(TextUtils.TruncateAt.END);if(tx.getText().length()==0)tx.setVisibility(GONE);w.addView(tx);
        r.addView(w,new LinearLayout.LayoutParams(0,-2,1));
        r.setContentDescription(note.app+", "+note.title+", "+note.text);
        r.setOnClickListener(v->h.openNote(note,v));StudioMotion.press(r,0.97f);
        list.addView(r);
      }
    }
  }
}
