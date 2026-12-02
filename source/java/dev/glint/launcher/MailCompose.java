package dev.glint.launcher;

import android.graphics.*;
import android.net.Uri;
import android.text.*;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.util.*;

/**
 * Compose: a card that slides up while the screen behind shrinks into a stacked card. Send flies the card away;
 * Cancel offers Delete Draft or Save Draft (IMAP APPEND to Drafts). Pull the card down to dismiss.
 */
final class MailCompose extends FrameLayout {
  final MailActivity a;final MailStore.Draft draft;final float d;
  final View scrim;final LinearLayout panel,fields,suggest,files;final ScrollView scroll;final TextView title,cancelBtn;final FrameLayout sendBtn;
  final EditText to,cc,bcc,from,subject,body;LinearLayout ccCollapsed,ccRow,bccRow,fromRow;boolean expandedCc;
  final Spring prog,fly;boolean closing,dragging;float downY,startP;VelocityTracker vt;String initialHash;EditText activeRecipients;
  final MailViews.Icon planeIcon;final View planeView;

  MailCompose(MailActivity a,MailStore.Draft draft,String heading){
    super(a);this.a=a;this.draft=draft;d=a.getResources().getDisplayMetrics().density;setClickable(true);
    scrim=new View(a);scrim.setBackgroundColor(0x00000000);addView(scrim,new LayoutParams(-1,-1));
    panel=new LinearLayout(a);panel.setOrientation(LinearLayout.VERTICAL);panel.setBackground(MailViews.round(MailViews.ELEVATED,dp(12)));panel.setClipToOutline(true);panel.setElevation(dp(16));
    // Header: Cancel · title · send.
    FrameLayout header=new FrameLayout(a);header.setPadding(dp(8),dp(6),dp(12),dp(6));
    View grab=new View(a);grab.setBackground(MailViews.round(0x55FFFFFF,dp(3)));LayoutParams gp=new LayoutParams(dp(36),dp(5),Gravity.TOP|Gravity.CENTER_HORIZONTAL);gp.topMargin=-dp(1);header.addView(grab,gp);
    cancelBtn=MailViews.barButton(a,"Cancel",false,this::cancel);header.addView(cancelBtn,new LayoutParams(-2,dp(44),Gravity.CENTER_VERTICAL|Gravity.START));
    title=Glint.text(a,heading==null||heading.isEmpty()?"New Message":heading,17,640,MailViews.LABEL);title.setSingleLine();title.setEllipsize(TextUtils.TruncateAt.END);title.setGravity(Gravity.CENTER);title.setPadding(dp(96),0,dp(96),0);
    header.addView(title,new LayoutParams(-1,dp(44),Gravity.CENTER_VERTICAL));
    sendBtn=new FrameLayout(a);sendBtn.setBackground(MailViews.round(MailViews.BLUE,dp(18)));planeIcon=MailViews.icon(a,"paperplane.fill",0xFFFFFFFF);planeIcon.cut(MailViews.BLUE);
    ImageView pv=new ImageView(a);pv.setImageDrawable(planeIcon);pv.setPadding(dp(7),dp(8),dp(9),dp(6));planeView=pv;sendBtn.addView(pv,new LayoutParams(-1,-1));
    sendBtn.setContentDescription("Send");sendBtn.setOnClickListener(v->send());StudioMotion.press(sendBtn,0.88f);
    header.addView(sendBtn,new LayoutParams(dp(36),dp(36),Gravity.CENTER_VERTICAL|Gravity.END));
    panel.addView(header,new LinearLayout.LayoutParams(-1,dp(58)));
    // Fields.
    scroll=new BounceScroll(a);scroll.setVerticalScrollBarEnabled(false);scroll.setFillViewport(true);
    fields=new LinearLayout(a);fields.setOrientation(LinearLayout.VERTICAL);scroll.addView(fields,new ScrollView.LayoutParams(-1,-2));
    to=field();cc=field();bcc=field();from=field();subject=field();
    for(EditText e:new EditText[]{to,cc,bcc})e.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
    from.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
    subject.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
    fields.addView(row("To:",to,null));
    suggest=new LinearLayout(a);suggest.setOrientation(LinearLayout.VERTICAL);suggest.setVisibility(GONE);fields.addView(suggest);
    ccCollapsed=new LinearLayout(a);ccCollapsed.setGravity(Gravity.CENTER_VERTICAL);ccCollapsed.setPadding(dp(16),0,dp(16),0);
    TextView cl=Glint.text(a,"Cc/Bcc, From:",16,430,MailViews.LABEL2);ccCollapsed.addView(cl);TextView fv=Glint.text(a," "+a.store.address(),16,430,MailViews.LABEL2);fv.setSingleLine();fv.setEllipsize(TextUtils.TruncateAt.END);ccCollapsed.addView(fv,new LinearLayout.LayoutParams(0,-2,1));
    ccCollapsed.setMinimumHeight(dp(46));ccCollapsed.setOnClickListener(v->expandCc(true));
    fields.addView(ccCollapsed);fields.addView(MailViews.hairline(a));
    ccRow=row("Cc:",cc,null);bccRow=row("Bcc:",bcc,null);fromRow=row("From:",from,null);
    for(View r:new View[]{ccRow,bccRow,fromRow}){r.setVisibility(GONE);fields.addView(r);}
    ImageView clipBtn=MailViews.glyph(a,"clip",MailViews.LABEL2,22);clipBtn.setContentDescription("Add attachment");clipBtn.setOnClickListener(v->a.pickAttachment());MailViews.pressFade(clipBtn);
    fields.addView(row("Subject:",subject,clipBtn));
    files=new LinearLayout(a);files.setOrientation(LinearLayout.VERTICAL);files.setPadding(dp(16),0,dp(16),0);fields.addView(files);
    body=new EditText(a);Glint.style(body,17,430,MailViews.LABEL);body.setBackground(null);body.setGravity(Gravity.TOP|Gravity.START);body.setPadding(dp(16),dp(14),dp(16),dp(40));
    body.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES|InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);body.setMinHeight(dp(260));body.setLineSpacing(0,1.18f);
    fields.addView(body,new LinearLayout.LayoutParams(-1,-2,1));
    panel.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
    addView(panel,new LayoutParams(-1,-1));
    // Prefill.
    to.setText(draft.to);cc.setText(draft.cc);bcc.setText(draft.bcc);from.setText(draft.from.isEmpty()?a.store.address():draft.from);subject.setText(draft.subject);body.setText(draft.body);
    if(!draft.cc.isEmpty()||!draft.bcc.isEmpty())expandCc(false);
    refreshFiles();
    subject.addTextChangedListener(watch(()->{String s=subject.getText().toString().trim();title.setText(s.isEmpty()?(heading==null?"New Message":heading):s);}));
    for(EditText e:new EditText[]{to,cc,bcc}){EditText fe=e;e.addTextChangedListener(watch(()->{updateSend();suggestFor(fe);}));e.setOnFocusChangeListener((v,f)->{if(!f)hideSuggest();else{activeRecipients=fe;}});}
    if(subject.getText().length()>0)title.setText(subject.getText());
    updateSend();initialHash=hash();
    prog=new Spring(this,0,this::apply,0.0015f).tune(new float[]{0.46f,0.88f});
    fly=new Spring(this,0,this::applyFly,0.002f).tune(new float[]{0.5f,1f});
  }
  int dp(float v){return Math.round(v*d);}
  EditText field(){EditText e=new EditText(a);Glint.style(e,16,430,MailViews.LABEL);e.setBackground(null);e.setPadding(dp(4),dp(12),0,dp(12));e.setImeOptions(EditorInfo.IME_ACTION_NEXT|EditorInfo.IME_FLAG_NO_FULLSCREEN);e.setMaxLines(4);return e;}
  LinearLayout row(String label,EditText e,View trailing){
    LinearLayout wrap=new LinearLayout(a);wrap.setOrientation(LinearLayout.VERTICAL);
    LinearLayout r=new LinearLayout(a);r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(dp(16),0,dp(10),0);r.setMinimumHeight(dp(46));
    r.addView(Glint.text(a,label,16,430,MailViews.LABEL2));r.addView(e,new LinearLayout.LayoutParams(0,-2,1));if(trailing!=null)r.addView(trailing,new LinearLayout.LayoutParams(dp(40),dp(40)));
    r.setOnClickListener(v->{e.requestFocus();a.getSystemService(InputMethodManager.class).showSoftInput(e,0);});
    wrap.addView(r);View h=MailViews.hairline(a);((LinearLayout.LayoutParams)h.getLayoutParams()).leftMargin=dp(16);wrap.addView(h);return wrap;
  }
  static TextWatcher watch(Runnable r){return new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int b,int c){}public void onTextChanged(CharSequence s,int a,int b,int c){}public void afterTextChanged(Editable e){r.run();}};}
  void expandCc(boolean focus){if(expandedCc)return;expandedCc=true;ccCollapsed.setVisibility(GONE);((View)ccCollapsed).setTag(null);
    int i=fields.indexOfChild(ccCollapsed);if(i>=0&&i+1<fields.getChildCount())fields.getChildAt(i+1).setVisibility(GONE);
    for(View r:new View[]{ccRow,bccRow,fromRow}){r.setVisibility(VISIBLE);if(StudioMotion.enabled(a)){r.setAlpha(0);Spring.on(r,Spring.ALPHA).tune(Spring.SNAPPY).to(1);}}
    if(focus){cc.requestFocus();a.getSystemService(InputMethodManager.class).showSoftInput(cc,0);}}
  void updateSend(){boolean ok=!(to.getText().toString().trim().isEmpty()&&cc.getText().toString().trim().isEmpty()&&bcc.getText().toString().trim().isEmpty());
    sendBtn.setEnabled(ok);sendBtn.setBackground(MailViews.round(ok?MailViews.BLUE:0xFF3A3A3C,dp(18)));planeIcon.cut(ok?MailViews.BLUE:0xFF3A3A3C);planeIcon.color(ok?0xFFFFFFFF:0x80FFFFFF);}

  // Recipient suggestions from people you've written to or heard from.
  void suggestFor(EditText e){
    if(!e.hasFocus()){hideSuggest();return;}String text=e.getText().toString();int cut=Math.max(text.lastIndexOf(','),text.lastIndexOf(';'));String token=text.substring(cut+1).trim().toLowerCase(Locale.ROOT);
    if(token.isEmpty()){hideSuggest();return;}
    ArrayList<String[]> hits=new ArrayList<>();for(String[] c:a.store.contacts()){if(c[1].startsWith(token)||c[0].toLowerCase(Locale.ROOT).startsWith(token)||c[0].toLowerCase(Locale.ROOT).contains(" "+token)){hits.add(c);if(hits.size()>=5)break;}}
    if(hits.isEmpty()){hideSuggest();return;}
    int idx=fields.indexOfChild(suggest),want=fields.indexOfChild(e==to?fields.getChildAt(0):e==cc?ccRow:bccRow)+1;
    if(idx!=want){fields.removeView(suggest);fields.addView(suggest,Math.min(want,fields.getChildCount()));}
    suggest.removeAllViews();
    for(String[] c:hits){LinearLayout r=new LinearLayout(a);r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(dp(16),dp(8),dp(16),dp(8));
      r.addView(MailViews.avatarView(a,c[0],c[1],32),new LinearLayout.LayoutParams(dp(32),dp(32)));
      LinearLayout w=new LinearLayout(a);w.setOrientation(LinearLayout.VERTICAL);w.setPadding(dp(12),0,0,0);
      w.addView(Glint.text(a,c[0].isEmpty()?c[1]:c[0],16,560,MailViews.LABEL));if(!c[0].isEmpty())w.addView(Glint.text(a,c[1],13,430,MailViews.LABEL2));r.addView(w);
      r.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x1FFFFFFF),null,new android.graphics.drawable.ColorDrawable(0xFFFFFFFF)));
      r.setOnClickListener(v->{String pre=cut>=0?text.substring(0,cut+1)+" ":"";String addr=c[0].isEmpty()?c[1]:MailActivity.quote(c[0])+" <"+c[1]+">";e.setText(pre+addr+", ");e.setSelection(e.getText().length());hideSuggest();Haptics.tick(v);});
      suggest.addView(r);}
    suggest.setVisibility(VISIBLE);
  }
  void hideSuggest(){suggest.setVisibility(GONE);}

  void addFile(Uri u,String name){draft.files.add(u);draft.fileNames.add(name==null?"Attachment":MailStore.safeName(name));refreshFiles();}
  void refreshFiles(){
    files.removeAllViews();
    if(draft.forwardOf!=null&&draft.forwardAttachments)files.addView(chip("Original attachments",()->{draft.forwardAttachments=false;refreshFiles();}));
    for(int i=0;i<draft.files.size();i++){final int k=i;files.addView(chip(draft.fileNames.get(i),()->{draft.files.remove(k);draft.fileNames.remove(k);refreshFiles();}));}
  }
  View chip(String label,Runnable remove){LinearLayout c=new LinearLayout(a);c.setGravity(Gravity.CENTER_VERTICAL);c.setBackground(MailViews.round(MailViews.ELEVATED2,dp(10)));c.setPadding(dp(12),dp(8),dp(6),dp(8));
    ImageView ic=new ImageView(a);ic.setImageDrawable(MailViews.icon(a,"clip",MailViews.LABEL2));c.addView(ic,new LinearLayout.LayoutParams(dp(16),dp(16)));
    TextView t=Glint.text(a,label,14,500,MailViews.LABEL);t.setPadding(dp(8),0,0,0);t.setSingleLine();t.setEllipsize(TextUtils.TruncateAt.MIDDLE);c.addView(t,new LinearLayout.LayoutParams(0,-2,1));
    ImageView x=new ImageView(a);x.setImageDrawable(MailViews.icon(a,"xmark.circle",MailViews.LABEL2).cut(MailViews.ELEVATED2));x.setPadding(dp(6),dp(6),dp(6),dp(6));x.setOnClickListener(v->remove.run());c.addView(x,new LinearLayout.LayoutParams(dp(32),dp(32)));
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(8);c.setLayoutParams(lp);return c;}

  // ---------------------------------------------------------------------------------------------------------------
  void insets(){
    LayoutParams lp=(LayoutParams)panel.getLayoutParams();lp.topMargin=a.insetTop+dp(10);panel.setLayoutParams(lp);
    panel.setPadding(0,0,0,Math.max(a.ime,a.insetBottom));
  }
  void open(){insets();if(!StudioMotion.enabled(a)){post(()->{prog.snap(1);focusFirst();});return;}post(()->{apply(0);prog.to(1,this::focusFirst);});}
  void focusFirst(){EditText f=to.getText().length()==0?to:body;f.requestFocus();if(f==body)body.setSelection(0);a.getSystemService(InputMethodManager.class).showSoftInput(f,0);}
  float height(){return Math.max(1,getHeight()>0?getHeight():a.overlay.getHeight());}
  void apply(float p){float h=height();panel.setTranslationY((1-p)*h);scrim.setBackgroundColor(Color.argb((int)(80*Math.max(0,Math.min(1,p))),0,0,0));a.stack(p);}
  void applyFly(float f){float h=height();panel.setTranslationY(-f*(h*0.9f));panel.setAlpha(1-Math.max(0,(f-0.55f)/0.45f));float s=1-0.06f*f;panel.setScaleX(s);panel.setScaleY(s);a.stack(1-f);scrim.setBackgroundColor(Color.argb((int)(80*(1-f)),0,0,0));}
  void closeDown(){if(closing)return;closing=true;a.hideKeyboard();prog.tune(new float[]{0.36f,1f}).to(0,a::composeClosed);}

  String hash(){return to.getText()+"\u0001"+cc.getText()+"\u0001"+bcc.getText()+"\u0001"+subject.getText()+"\u0001"+body.getText()+"\u0001"+draft.files.size();}
  boolean dirty(){return !hash().equals(initialHash)||draft.replacesDraft==null&&(to.length()>0||subject.length()>0||body.getText().toString().trim().length()>0);}
  void collect(){draft.to=to.getText().toString().trim().replaceAll("[,;\\s]+$","");draft.cc=cc.getText().toString().trim().replaceAll("[,;\\s]+$","");draft.bcc=bcc.getText().toString().trim().replaceAll("[,;\\s]+$","");
    draft.from=from.getText().toString().trim();draft.subject=subject.getText().toString().trim();draft.body=body.getText().toString();}

  void cancel(){
    if(closing)return;
    if(!dirty()){closeDown();return;}
    a.hideKeyboard();ArrayList<MailViews.Item> it=new ArrayList<>();
    it.add(new MailViews.Item("Delete Draft","trash",()->{if(draft.replacesDraft!=null)a.store.deleteForever(Collections.singletonList(draft.replacesDraft));closeDown();}).red());
    it.add(new MailViews.Item("Save Draft","doc",()->{collect();MailStore.Draft dr=draft;closeDown();a.store.saveDraft(dr,(ok,err)->{if(!ok)a.alert("Draft Not Saved",err);});}));
    MailViews.Menu m=new MailViews.Menu(a,it,230);m.show(a.overlay,MailViews.rectIn(cancelBtn,a.overlay),false);
  }
  void send(){
    if(closing)return;collect();
    String all=(draft.to+","+draft.cc+","+draft.bcc).replaceAll("^[,\\s]+|[,\\s]+$","");
    try{javax.mail.internet.InternetAddress[] list=javax.mail.internet.InternetAddress.parse(all,false);if(list.length==0)throw new Exception();for(javax.mail.internet.InternetAddress x:list){x.validate();}}
    catch(Exception e){MailViews.alert(a.overlay,"Invalid Address","Check the recipients and try again.",new String[]{"OK"},-1,0,null);Haptics.compose(a,new int[]{android.os.VibrationEffect.Composition.PRIMITIVE_CLICK,android.os.VibrationEffect.Composition.PRIMITIVE_CLICK},new float[]{0.6f,0.6f},new int[]{0,70});return;}
    if(!draft.from.isEmpty()){try{new javax.mail.internet.InternetAddress(draft.from,true);}catch(Exception e){MailViews.alert(a.overlay,"Invalid From Address","Use your iCloud address or one of its aliases.",new String[]{"OK"},-1,0,null);return;}}
    if(draft.subject.isEmpty()){MailViews.alert(a.overlay,"No Subject","This message has no subject. Do you want to send it anyway?",new String[]{"Cancel","Send"},-1,1,i->{if(i==1)go();});return;}
    go();
  }
  /** The card flies up and away; the screen behind settles back. Failures come back as an alert with the draft kept. */
  void go(){
    closing=true;a.hideKeyboard();Haptics.confirm(this);
    if(!draft.from.isEmpty()&&!draft.from.equalsIgnoreCase(a.store.address()))a.getSharedPreferences("mail",0).edit().putString("from",draft.from).apply();
    MailStore.Draft dr=draft;
    if(StudioMotion.enabled(a)){planeView.animate().translationX(dp(14)).translationY(-dp(14)).alpha(0).setDuration(180).start();fly.to(1,a::composeClosed);}else a.composeClosed();
    a.store.send(dr,(ok,err)->{
      if(ok){return;}
      MailViews.alert(a.overlay,"Cannot Send Mail",(err==null?"The message could not be sent.":err)+" Your message hasn't been lost.",new String[]{"Edit Message","Save Draft"},-1,0,i->{
        if(i==0)a.compose(dr,"New Message");else a.store.saveDraft(dr,(ok2,e2)->{if(!ok2)a.alert("Draft Not Saved",e2);});});
    });
  }

  // Pull the card down from its header to dismiss.
  @Override public boolean onInterceptTouchEvent(MotionEvent e){
    if(closing)return true;
    switch(e.getActionMasked()){
      case MotionEvent.ACTION_DOWN:downY=e.getRawY();startP=prog.value;dragging=false;if(vt!=null)vt.recycle();vt=VelocityTracker.obtain();vt.addMovement(e);return false;
      case MotionEvent.ACTION_MOVE:{vt.addMovement(e);float dy=e.getRawY()-downY;boolean inHeader=e.getY()<panel.getTop()+panel.getTranslationY()+dp(58);
        if(dy>ViewConfiguration.get(a).getScaledTouchSlop()&&(inHeader||!scroll.canScrollVertically(-1)&&!body.hasFocus())){dragging=true;downY=e.getRawY();prog.stop();startP=prog.value;a.hideKeyboard();return true;}return false;}
    }
    return false;
  }
  @Override public boolean onTouchEvent(MotionEvent e){
    if(!dragging)return true;if(vt!=null)vt.addMovement(e);float h=Math.max(1,getHeight());
    switch(e.getActionMasked()){
      case MotionEvent.ACTION_MOVE:{float np=startP-(e.getRawY()-downY)/h;if(np>1)np=1+(np-1)*0.15f;prog.snapQuiet(np);return true;}
      case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:{vt.computeCurrentVelocity(1000);float v=vt.getYVelocity();dragging=false;
        if(v>900*d||prog.value<0.72f){if(dirty()){prog.tune(new float[]{0.4f,0.9f}).fling(1,-v/h,null);cancel();}else{prog.velocity=-v/h;closeDown();}}
        else prog.tune(new float[]{0.4f,0.9f}).fling(1,-v/h,null);return true;}
    }
    return true;
  }
}
