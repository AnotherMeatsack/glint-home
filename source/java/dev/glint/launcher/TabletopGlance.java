package dev.glint.launcher;

import android.content.Context;
import android.graphics.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.text.SimpleDateFormat;
import java.util.*;

/**
 * Tabletop posture: the phone half-open on a table, its fold running across. The upper half faces you, so it shows
 * what you look at (the time, the date, what's playing). The lower half lies flat under your hand, so it keeps the
 * controls you touch (play/pause, skip, then the dock). Your pages wait, untouched, until you open the phone flat.
 */
final class TabletopGlance extends FrameLayout {
  final LinearLayout top,controls;final TextView time,date,title,detail;final ImageView art;
  final ImageView prev,play,next;
  private final SimpleDateFormat clock,day;
  LiveHub.Media media;

  TabletopGlance(Context c){
    super(c);setClipChildren(false);
    clock=new SimpleDateFormat(android.text.format.DateFormat.is24HourFormat(c)?"H:mm":"h:mm",Locale.getDefault());
    day=new SimpleDateFormat("EEEE, MMMM d",Locale.getDefault());
    top=new LinearLayout(c);top.setOrientation(LinearLayout.VERTICAL);top.setGravity(Gravity.CENTER);
    time=Glint.numerals(Glint.text(c,"",92,250,Glint.INK));time.setGravity(Gravity.CENTER);time.setIncludeFontPadding(false);
    date=Glint.text(c,"",19,560,Glint.INK2);date.setGravity(Gravity.CENTER);
    top.addView(time,new LinearLayout.LayoutParams(-2,-2));top.addView(date,new LinearLayout.LayoutParams(-2,-2));
    LinearLayout now=new LinearLayout(c);now.setGravity(Gravity.CENTER_VERTICAL);now.setPadding(0,Glint.dp(c,18),0,0);
    art=new ImageView(c);art.setScaleType(ImageView.ScaleType.CENTER_CROP);art.setClipToOutline(true);
    art.setOutlineProvider(new ViewOutlineProvider(){public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),Glint.dp(v.getContext(),10));}});
    now.addView(art,new LinearLayout.LayoutParams(Glint.dp(c,52),Glint.dp(c,52)));
    LinearLayout words=new LinearLayout(c);words.setOrientation(LinearLayout.VERTICAL);words.setPadding(Glint.dp(c,14),0,0,0);
    title=Glint.text(c,"",18,640,Glint.INK);title.setSingleLine();title.setEllipsize(TextUtils.TruncateAt.END);
    detail=Glint.text(c,"",15,500,Glint.INK2);detail.setSingleLine();detail.setEllipsize(TextUtils.TruncateAt.END);
    title.setMaxWidth(Glint.dp(c,360));detail.setMaxWidth(Glint.dp(c,360));
    words.addView(title);words.addView(detail);now.addView(words,new LinearLayout.LayoutParams(-2,-2));
    top.addView(now,new LinearLayout.LayoutParams(-2,-2));
    addView(top,new LayoutParams(-1,-2,Gravity.TOP));
    controls=new LinearLayout(c);controls.setGravity(Gravity.CENTER);
    prev=button(c,"Previous","prev");play=button(c,"Play","play");next=button(c,"Next","next");
    controls.addView(prev,new LinearLayout.LayoutParams(Glint.dp(c,72),Glint.dp(c,72)));
    LinearLayout.LayoutParams mid=new LinearLayout.LayoutParams(Glint.dp(c,88),Glint.dp(c,88));mid.leftMargin=mid.rightMargin=Glint.dp(c,28);controls.addView(play,mid);
    controls.addView(next,new LinearLayout.LayoutParams(Glint.dp(c,72),Glint.dp(c,72)));
    addView(controls,new LayoutParams(-1,-2,Gravity.TOP));
    // Through LiveHub, like every other Now Playing surface: gated by what the player supports, media keys without access.
    LiveHub hub=LiveHub.get(c);
    prev.setOnClickListener(v->hub.previous());
    next.setOnClickListener(v->hub.next());
    // With a session, Play/Pause follows it. Without one (no access) Glint can't know what's playing, so the button
    // only ever plays: a media key that resumes your last player and never pauses something you can't see here.
    play.setOnClickListener(v->{if(media!=null&&media.controller!=null)hub.toggle();else hub.play();});
    setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
  }
  private static ImageView button(Context c,String label,String glyph){
    ImageView b=new ImageView(c);b.setImageDrawable(Glyphs.make(c,glyph,Glint.INK));b.setScaleType(ImageView.ScaleType.FIT_CENTER);
    int pad=Glint.dp(c,glyph.equals("play")||glyph.equals("pause")?28:24);b.setPadding(pad,pad,pad,pad);b.setContentDescription(label);
    android.graphics.drawable.GradientDrawable g=new android.graphics.drawable.GradientDrawable();g.setShape(android.graphics.drawable.GradientDrawable.OVAL);g.setColor(0x24FFFFFF);g.setStroke(Glint.dp(c,1),0x2EFFFFFF);b.setBackground(g);
    StudioMotion.press(b,0.92f);return b;
  }

  /** Lays the glance out around the fold: {@code foldTop}/{@code foldBottom} in this view's px. */
  void place(int foldTop,int foldBottom,int bottomReserved){
    LayoutParams tp=(LayoutParams)top.getLayoutParams();tp.topMargin=0;tp.height=Math.max(1,foldTop-Glint.dp(getContext(),12));top.setLayoutParams(tp);
    LayoutParams cp=(LayoutParams)controls.getLayoutParams();cp.topMargin=foldBottom+Glint.dp(getContext(),20);controls.setLayoutParams(cp);
  }

  void update(LiveHub.Media m){
    media=m;Date now=new Date();
    time.setText(clock.format(now));date.setText(day.format(now));
    boolean has=m!=null&&(m.title!=null&&!m.title.isEmpty());
    // Honest about what Glint can see: without notification access it says so rather than "Nothing playing".
    int access=has?LiveHub.LIVE:LiveHub.access(getContext());
    title.setText(has?m.title:MediaAccess.headline(access));
    detail.setText(has?(m.artist==null||m.artist.isEmpty()?(m.app==null?"":m.app):m.artist):"Play resumes your last player");
    art.setVisibility(has&&m.art!=null?VISIBLE:GONE);if(has&&m.art!=null)art.setImageBitmap(m.art);
    // Play always works (with no player it resumes the last one through a media key); skips only when the player offers them.
    boolean session=m!=null&&m.controller!=null;
    prev.setVisibility(session&&m.canSkipPrevious()?VISIBLE:INVISIBLE);
    next.setVisibility(session&&m.canSkipNext()?VISIBLE:INVISIBLE);
    boolean pausing=session&&m.playing;
    play.setImageDrawable(Glyphs.make(getContext(),pausing?"pause":"play",Glint.INK));play.setContentDescription(pausing?"Pause":"Play");
    setContentDescription(time.getText()+", "+date.getText()+(has?", playing "+title.getText():""));
  }
}
