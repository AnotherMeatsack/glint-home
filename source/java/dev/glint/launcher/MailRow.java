package dev.glint.launcher;

import android.content.Context;
import android.graphics.*;
import android.text.*;
import android.view.*;
import java.text.SimpleDateFormat;
import java.util.*;

/**
 * One drawn row: a message (avatar, sender, time, subject, two-line preview, marks) or a category digest card.
 * Text is laid out once at bind; drawing allocates nothing. Swipe actions follow iPhone's thresholds and haptics.
 */
final class MailRow extends View implements MailScroller.Swipeable {
  static final int A_READ=1,A_FLAG=2,A_MORE=3,A_TRASH=4;
  interface Host{
    void rowTap(MailRow r);boolean rowLong(MailRow r);void rowAction(MailRow r,int action);
    float editProgress();boolean editing();boolean selected(MailRow r);boolean swipeAllowed(MailRow r);String trashLabel();
  }

  /** Paints and metrics shared by every row of a list. */
  static final class Style {
    final Context c;final float d;final Paint sender,senderBold,time,subject,subjectBold,count,action,bg,hl,sep,dot,stack,card;final TextPaint preview;
    final MailViews.Avatar avatar,bigAvatar;final MailViews.Icon flag,clip,chevron,star,starFill,reply,fwd,circle,check,aRead,aUnread,aFlag,aMore,aTrash,aUnflag;
    final float rowH,digestH,pad,textLeft,avatarR,aw,hair;
    Style(Context c){
      this.c=c;d=c.getResources().getDisplayMetrics().density;
      sender=MailViews.textPaint(c,16.5f,590,MailViews.LABEL);senderBold=MailViews.textPaint(c,16.5f,700,MailViews.LABEL);
      time=MailViews.textPaint(c,14.5f,430,MailViews.LABEL2);subject=MailViews.textPaint(c,15f,500,MailViews.LABEL);subjectBold=MailViews.textPaint(c,15f,590,MailViews.LABEL);
      Paint pv=MailViews.textPaint(c,15f,430,MailViews.LABEL2);preview=new TextPaint(pv);
      count=MailViews.textPaint(c,12.5f,620,MailViews.LABEL2);action=MailViews.textPaint(c,13f,560,0xFFFFFFFF);action.setTextAlign(Paint.Align.CENTER);
      bg=new Paint();bg.setColor(MailViews.BG);hl=new Paint();hl.setColor(MailViews.HIGHLIGHT);sep=new Paint();sep.setColor(MailViews.SEPARATOR);
      dot=new Paint(Paint.ANTI_ALIAS_FLAG);dot.setColor(MailViews.BLUE);stack=new Paint(Paint.ANTI_ALIAS_FLAG);card=new Paint(Paint.ANTI_ALIAS_FLAG);card.setColor(MailViews.ELEVATED);
      avatar=new MailViews.Avatar(c,15.5f);bigAvatar=new MailViews.Avatar(c,17f);
      flag=new MailViews.Icon("flag.fill",MailViews.ORANGE);clip=new MailViews.Icon("clip",MailViews.LABEL2);chevron=new MailViews.Icon("chevron.right",MailViews.LABEL3);chevron.weight=2.4f;
      star=new MailViews.Icon("star",MailViews.LABEL2);starFill=new MailViews.Icon("star.fill",MailViews.BLUE);reply=new MailViews.Icon("reply",MailViews.LABEL2);fwd=new MailViews.Icon("forward",MailViews.LABEL2);
      circle=new MailViews.Icon("circle",0x80FFFFFF);check=new MailViews.Icon("checkcircle",MailViews.BLUE);
      aRead=new MailViews.Icon("envelope.open",0xFFFFFFFF);aUnread=new MailViews.Icon("envelope.fill",0xFFFFFFFF).cut(MailViews.BLUE);aFlag=new MailViews.Icon("flag.fill",0xFFFFFFFF);aUnflag=new MailViews.Icon("flag",0xFFFFFFFF);
      aMore=new MailViews.Icon("ellipsis.circle.fill",0xFFFFFFFF).cut(0xFF7C7C80);aTrash=new MailViews.Icon("trash.fill",0xFFFFFFFF);
      pad=16*d;avatarR=20*d;textLeft=78*d;aw=78*d;hair=Math.max(1,0.34f*d);
      Paint.FontMetrics fs=sender.getFontMetrics(),fj=subject.getFontMetrics(),fp=preview.getFontMetrics();
      float pl=(fp.descent-fp.ascent)*1.06f;
      rowH=(float)Math.ceil(11*d+(fs.descent-fs.ascent)+3*d+(fj.descent-fj.ascent)+2*d+pl*2+12*d);
      digestH=rowH+26*d;
    }
  }

  final Style s;final Host host;
  // Bound content
  MailStore.Msg msg;MailDigest digest;long id;boolean isDigest,unread,flagged,vip,attach,answered,forwarded;int avatarIndex;String initials="",senderText="",timeText="",subjectText="",previewText="",countText="";
  CharSequence senderE="",subjectE="";StaticLayout previewL;int builtW=-1;boolean builtEdit;
  // Swipe
  float offset,expand,base;boolean fullL,fullT,open;final Spring offSpring,expSpring;float downX;
  int trailing=3;

  MailRow(Context c,Style style,Host host){
    super(c);s=style;this.host=host;setClickable(true);setLongClickable(true);
    offSpring=new Spring(this,0,v->{offset=v;invalidate();},0.4f).tune(new float[]{0.36f,1f});
    expSpring=new Spring(this,0,v->{expand=v;invalidate();},0.002f).tune(new float[]{0.28f,0.9f});
    setOnClickListener(v->{if(offset!=0)return;host.rowTap(this);});
    setOnLongClickListener(v->offset==0&&!host.editing()&&host.rowLong(this));
  }

  void bindMessage(MailStore.Msg m,boolean isVip,boolean sentFolder,long rowId){
    boolean same=msg==m&&!isDigest&&id==rowId;msg=m;digest=null;isDigest=false;id=rowId;
    unread=!m.seen();flagged=m.flagged();vip=isVip;attach=m.attach;answered=(m.flags&MailStore.ANSWERED)!=0;forwarded=(m.flags&MailStore.FORWARDED)!=0;
    if(sentFolder){ArrayList<String[]> to=MailStore.addresses(m.to);String first=to.isEmpty()?"":to.get(0)[0].isEmpty()?to.get(0)[1]:to.get(0)[0];senderText=to.isEmpty()?"No Recipients":first+(to.size()>1?" & "+(to.size()-1)+" more":"");
      avatarIndex=MailViews.avatarIndex(to.isEmpty()?"":to.get(0)[1]);initials=MailViews.initials(first,to.isEmpty()?"":to.get(0)[1]);}
    else{senderText=m.sender();avatarIndex=MailViews.avatarIndex(m.fromAddr);initials=MailViews.initials(m.fromName,m.fromAddr);}
    timeText=when(m.date);subjectText=m.subjectOrEmpty();previewText=m.preview.isEmpty()?"This message has no content.":m.preview;
    builtW=-1;if(!same)resetSwipe();
    setContentDescription((unread?"Unread. ":"")+(flagged?"Flagged. ":"")+senderText+". "+subjectText+". "+timeText+". "+m.preview);
    invalidate();
  }
  void bindDigest(MailDigest g,long rowId){
    boolean same=digest==g&&isDigest&&id==rowId;digest=g;msg=g.latest;isDigest=true;id=rowId;
    unread=g.unread>0;flagged=false;vip=false;attach=false;answered=false;forwarded=false;
    senderText=g.name;avatarIndex=MailViews.avatarIndex(g.key);initials=MailViews.initials(g.name,g.latest.fromAddr);timeText=when(g.latest.date);
    subjectText=g.latest.subjectOrEmpty();StringBuilder b=new StringBuilder();
    if(g.msgs.size()==1)b.append(g.latest.preview);else for(int i=1;i<g.msgs.size()&&i<4;i++){if(b.length()>0)b.append("  ·  ");b.append(g.msgs.get(i).subjectOrEmpty());}
    previewText=b.length()==0?"":b.toString();countText=g.msgs.size()>1?String.valueOf(g.msgs.size()):"";
    builtW=-1;if(!same)resetSwipe();
    setContentDescription(g.name+". "+g.msgs.size()+" messages"+(g.unread>0?", "+g.unread+" unread":"")+". Latest: "+subjectText);
    invalidate();
  }
  void resetSwipe(){offSpring.stop();expSpring.stop();offset=0;expand=0;fullL=fullT=false;open=false;}

  static final SimpleDateFormat CLOCK=new SimpleDateFormat("h:mm a",Locale.getDefault()),WEEKDAY=new SimpleDateFormat("EEEE",Locale.getDefault()),SHORT=new SimpleDateFormat("M/d/yy",Locale.getDefault());
  /** iPhone list dates: time today, "Yesterday", the weekday within a week, then a short date. */
  static String when(long t){
    if(t<=0)return "";Calendar now=Calendar.getInstance(),c=Calendar.getInstance();c.setTimeInMillis(t);
    long dayNow=now.get(Calendar.YEAR)*400L+now.get(Calendar.DAY_OF_YEAR),day=c.get(Calendar.YEAR)*400L+c.get(Calendar.DAY_OF_YEAR);
    if(day==dayNow)return CLOCK.format(new Date(t));Calendar y=(Calendar)now.clone();y.add(Calendar.DAY_OF_YEAR,-1);
    if(c.get(Calendar.YEAR)==y.get(Calendar.YEAR)&&c.get(Calendar.DAY_OF_YEAR)==y.get(Calendar.DAY_OF_YEAR))return "Yesterday";
    if(now.getTimeInMillis()-t<6L*86400_000L&&t<now.getTimeInMillis())return WEEKDAY.format(new Date(t));
    return SHORT.format(new Date(t));
  }

  void build(int w){
    boolean edit=host.editing();if(builtW==w&&builtEdit==edit)return;builtW=w;builtEdit=edit;
    float right=w-s.pad-(isDigest?12*s.d:0);float left=(isDigest?s.textLeft+6*s.d:s.textLeft)+(edit?40*s.d:0);
    float timeW=s.time.measureText(timeText)+14*s.d+(attach?18*s.d:0)+(isDigest&&!countText.isEmpty()?s.count.measureText(countText)+20*s.d:0);
    senderE=TextUtils.ellipsize(senderText,new TextPaint(unread?s.senderBold:s.sender),Math.max(10,right-left-timeW-8*s.d),TextUtils.TruncateAt.END);
    float subjW=right-left-(flagged?22*s.d:0)-(vip&&isDigest?0:0);
    subjectE=TextUtils.ellipsize(subjectText,new TextPaint(unread&&isDigest?s.subjectBold:s.subject),Math.max(10,subjW),TextUtils.TruncateAt.END);
    int pw=(int)Math.max(10,right-left);
    previewL=StaticLayout.Builder.obtain(previewText,0,previewText.length(),s.preview,pw).setMaxLines(2).setEllipsize(TextUtils.TruncateAt.END).setIncludePad(false).setLineSpacing(0,1.06f).setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE).setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE).build();
  }

  @Override protected void onDraw(Canvas c){
    int w=getWidth(),h=getHeight();if(w==0)return;build(w);float d=s.d;
    if(offset<0)drawTrailing(c,w,h,-offset);else if(offset>0)drawLeading(c,w,h,offset);
    c.save();c.translate(offset,0);
    float e=host.editProgress()*40*d;boolean sel=host.selected(this);
    if(isDigest){drawDigest(c,w,h,e,sel);c.restore();return;}
    c.drawRect(0,0,w,h,isPressed()&&offset==0||sel&&host.editing()?s.hl:s.bg);
    if(e>0.5f){MailViews.Icon ic=sel?s.check:s.circle;int r=(int)(11*d);int cx=(int)(e-40*d+22*d),cy=(int)(h/2f);ic.setAlpha((int)(255*Math.min(1,e/(40*d))));ic.setBounds(cx-r,cy-r,cx+r,cy+r);ic.draw(c);}
    c.translate(e,0);
    Paint.FontMetrics fm=s.sender.getFontMetrics();float base1=11*d-fm.ascent;
    // Gutter: unread dot, VIP star, replied arrow.
    float gx=10*d,gy=base1+(fm.ascent+fm.descent)/2f;
    if(vip){MailViews.Icon st=unread?s.starFill:s.star;int r=(int)(6.5f*d);st.setBounds((int)(gx-r+1*d),(int)(gy-r),(int)(gx+r+1*d),(int)(gy+r));st.draw(c);}
    else if(unread)c.drawCircle(gx+1*d,gy,5*d,s.dot);
    else if(answered||forwarded){MailViews.Icon ic=answered?s.reply:s.fwd;int r=(int)(6.5f*d);ic.setBounds((int)(gx-r+1*d),(int)(gy-r),(int)(gx+r+1*d),(int)(gy+r));ic.draw(c);}
    s.avatar.draw(c,24*d+s.avatarR,11*d+s.avatarR+2*d,s.avatarR,avatarIndex,initials);
    float left=s.textLeft,right=w-s.pad-e;
    c.drawText(senderE,0,senderE.length(),left,base1,unread?s.senderBold:s.sender);
    // Time and chevron, right-aligned and fixed while the edit gutter slides in.
    float cr=w-s.pad-e;int cs=(int)(11*d);s.chevron.setBounds((int)(cr-cs),(int)(gy-cs/2f),(int)cr,(int)(gy+cs/2f));s.chevron.draw(c);
    float tw=s.time.measureText(timeText);float tx=cr-cs-5*d-tw;c.drawText(timeText,tx,base1,s.time);
    if(attach){int a=(int)(14*d);s.clip.setBounds((int)(tx-a-5*d),(int)(gy-a/2f),(int)(tx-5*d),(int)(gy+a/2f));s.clip.draw(c);}
    Paint.FontMetrics fj=s.subject.getFontMetrics();float base2=base1+fm.descent+3*d-fj.ascent;
    c.drawText(subjectE,0,subjectE.length(),left,base2,s.subject);
    if(flagged){int a=(int)(14*d);s.flag.setBounds((int)(right-a),(int)(base2+fj.ascent/2f-a/2f+1*d),(int)right,(int)(base2+fj.ascent/2f+a/2f+1*d));s.flag.draw(c);}
    if(previewL!=null){c.save();c.translate(left,base2+fj.descent+2*d);previewL.draw(c);c.restore();}
    c.restore();
    c.drawRect(s.textLeft+e+offset,h-s.hair,w,h,s.sep);
  }

  void drawDigest(Canvas c,int w,int h,float e,boolean sel){
    float d=s.d;c.drawRect(0,0,w,h,s.bg);
    float l=12*d,r=w-12*d,t=6*d,b=h-16*d;int many=digest==null?0:Math.min(2,digest.msgs.size()-1);
    // The stack: up to two cards peeking out below, narrower and dimmer, like a pile of letters.
    for(int k=many;k>=1;k--){s.stack.setColor(k==1?0xFF17171A:0xFF121214);float inset=k*10*d;c.drawRoundRect(l+inset,t+6*d,r-inset,b+k*5*d,16*d,16*d,s.stack);}
    s.card.setColor(isPressed()&&offset==0?MailViews.ELEVATED2:MailViews.ELEVATED);c.drawRoundRect(l,t,r,b,16*d,16*d,s.card);
    float ax=l+14*d+22*d,ay=t+14*d+22*d;s.bigAvatar.draw(c,ax,ay,22*d,avatarIndex,initials);
    Paint.FontMetrics fm=s.sender.getFontMetrics();float base1=t+14*d-fm.ascent;float left=s.textLeft+6*d,right=r-14*d;
    if(unread)c.drawCircle(l+7*d,ay,4*d,s.dot);
    c.drawText(senderE,0,senderE.length(),left,base1,unread?s.senderBold:s.sender);
    float tw=s.time.measureText(timeText);float tx=right-tw;c.drawText(timeText,tx,base1,s.time);
    if(!countText.isEmpty()){float cw=s.count.measureText(countText)+12*d;float cx=tx-8*d-cw;float cy=base1+(fm.ascent+fm.descent)/2f;s.stack.setColor(0xFF3A3A3C);c.drawRoundRect(cx,cy-9*d,cx+cw,cy+9*d,9*d,9*d,s.stack);c.drawText(countText,cx+6*d,cy-(s.count.ascent()+s.count.descent())/2f,s.count);}
    Paint.FontMetrics fj=s.subject.getFontMetrics();float base2=base1+fm.descent+3*d-fj.ascent;
    c.drawText(subjectE,0,subjectE.length(),left,base2,unread?s.subjectBold:s.subject);
    if(previewL!=null){c.save();c.clipRect(left,0,right,b-6*d);c.translate(left,base2+fj.descent+2*d);previewL.draw(c);c.restore();}
  }

  void drawLeading(Canvas c,int w,int h,float R){
    float d=s.d;s.stack.setColor(MailViews.BLUE);c.drawRect(0,0,R,h,s.stack);
    float cx=R<s.aw?R/2f:R-s.aw/2f;MailViews.Icon ic=unread?s.aRead:s.aUnread;
    drawAction(c,ic,unread?"Read":"Unread",cx,h,R,0,R);
  }
  void drawTrailing(Canvas c,int w,int h,float R){
    String trash=host.trashLabel();
    float x0=w-R;float tw=R/3f+(R-R/3f)*expand,ow=(R-tw)/2f;
    float[] lefts={x0,x0+ow,x0+2*ow};float[] widths={ow,ow,tw};int[] cols={0xFF7C7C80,MailViews.ORANGE,MailViews.RED};
    MailViews.Icon[] icons={s.aMore,flagged?s.aUnflag:s.aFlag,s.aTrash};String[] labels={"More",flagged?"Unflag":"Flag",trash};
    for(int k=0;k<3;k++){if(widths[k]<0.5f)continue;s.stack.setColor(cols[k]);c.drawRect(lefts[k],0,k==2?w:lefts[k]+widths[k]+1,h,s.stack);
      float cx=k==2&&expand>0.01f?Math.max(lefts[k]+s.aw/2f,lefts[k]+widths[k]/2f*(1-expand)+s.aw/2f*expand):lefts[k]+widths[k]/2f;
      if(widths[k]>20*s.d)drawAction(c,icons[k],labels[k],cx,h,widths[k],lefts[k],lefts[k]+widths[k]);}
  }
  void drawAction(Canvas c,MailViews.Icon ic,String label,float cx,int h,float width,float l,float r){
    float d=s.d;int a=(int)(23*d);float cy=h/2f-9*d;c.save();c.clipRect(l,0,r,h);int alpha=(int)(255*Math.max(0,Math.min(1,(width-20*d)/(30*d))));
    ic.setAlpha(alpha);ic.setBounds((int)(cx-a/2f),(int)(cy-a/2f),(int)(cx+a/2f),(int)(cy+a/2f));ic.draw(c);ic.setAlpha(255);
    s.action.setAlpha(alpha);c.drawText(label,cx,cy+a/2f+15*d,s.action);s.action.setAlpha(255);c.restore();
  }

  // -------------------------------------------------------------------------------------------------------------
  // Swipes
  @Override public void swipeStart(){offSpring.stop();base=offset;getParent().requestDisallowInterceptTouchEvent(true);}
  @Override public void swipeDrag(float dx){
    int w=getWidth();float x=base+dx;
    if(isDigest||!host.swipeAllowed(this)){offset=x*0.1f;invalidate();return;}
    if(x>w)x=w+(x-w)*0.2f;if(x<-w)x=-w+(x+w)*0.2f;
    offset=x;
    boolean fl=x>w*0.45f,ft=-x>w*0.58f;
    if(fl!=fullL){fullL=fl;Haptics.tick(this);}
    if(ft!=fullT){fullT=ft;Haptics.tick(this);expSpring.to(ft?1:0);}
    invalidate();
  }
  @Override public void swipeEnd(float vx){
    int w=getWidth();
    if(isDigest||!host.swipeAllowed(this)){settle(0,vx);return;}
    if(fullT){open=false;offSpring.tune(new float[]{0.26f,1f}).fling(-w*1.02f,vx,()->host.rowAction(this,A_TRASH));return;}
    if(fullL){open=false;host.rowAction(this,A_READ);fullL=false;settle(0,vx);return;}
    float full=s.aw*trailing;
    if(offset<0){boolean o=vx<-900*s.d||(-offset>full*0.5f&&vx<500*s.d);settle(o?-full:0,vx);}
    else if(offset>0){boolean o=vx>900*s.d||(offset>s.aw*0.5f&&vx>-500*s.d);settle(o?s.aw:0,vx);}
    else settle(0,0);
  }
  void settle(float target,float v){open=target!=0;if(!open)expSpring.to(0);offSpring.tune(new float[]{0.4f,0.92f}).fling(target,v,null);}
  @Override public boolean swipeOpen(){return open;}
  @Override public void swipeClose(){fullL=fullT=false;settle(0,0);}

  @Override public boolean onTouchEvent(MotionEvent e){
    if(e.getActionMasked()==MotionEvent.ACTION_DOWN)downX=e.getX();
    if(e.getActionMasked()==MotionEvent.ACTION_UP&&offset!=0&&open){
      int w=getWidth();
      if(offset<0&&downX>w+offset){float R=-offset,x0=w-R;int k=(int)((downX-x0)/(R/3f));k=Math.max(0,Math.min(2,k));
        int a=k==0?A_MORE:k==1?A_FLAG:A_TRASH;
        if(a==A_TRASH){open=false;offSpring.tune(new float[]{0.26f,1f}).to(-w*1.02f,()->host.rowAction(this,A_TRASH));}
        else{swipeClose();host.rowAction(this,a);}
        Haptics.tick(this);return true;}
      if(offset>0&&downX<offset){swipeClose();host.rowAction(this,A_READ);Haptics.tick(this);return true;}
      swipeClose();return true;
    }
    return super.onTouchEvent(e);
  }
  @Override public boolean hasOverlappingRendering(){return false;}
  @Override protected void drawableStateChanged(){super.drawableStateChanged();invalidate();}
}
