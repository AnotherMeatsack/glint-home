package dev.glint.launcher;

import android.app.Notification;
import android.content.*;
import android.graphics.*;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.text.*;
import android.text.style.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;
import java.util.regex.*;

/** A native Home workspace: useful work, a live receipt, and a composer that never opens an app by surprise. */
final class AgentPanel extends Overlay {
  final HomeActivity h;final AgentWorkspace w;final LinearLayout panel,header,scrollContent,body,composer;final ScrollView scroll;
  final TextView link,chooser,kept,route,receipt,send;final TextView[] tabs=new TextView[AgentWorkspace.PROVIDERS.length];final EditText field;
  final AgentUsage allowance;
  boolean imeVisible,scrollHeader;
  AgentWorkspace.Item item,savedItem,pendingOriginal;String signature="",shownKey="",pendingId="",sentText="",tabProvider="";boolean setting,showKept;
  final ReplySpeech reader;TextView readButton;final boolean startTyping;
  AgentPanel(HomeActivity h,boolean compose){
    super(h);this.h=h;w=h.workspace();reader=new ReplySpeech(h,TextToSpeech::new,(label,error)->{
      if(readButton!=null)readButton.setText(label);
      if(!error.isEmpty()&&isAttachedToWindow()&&!closing)h.toast(error);
    });startTyping=compose;recede=0.55f;dim=0.65f;
    View scrim=new View(h);scrim.setBackgroundColor(0x50000000);scrim.setOnClickListener(v->close());addView(scrim,new LayoutParams(-1,-1));
    panel=Today.column(h);LiquidGlass.apply(panel,34,LiquidGlass.Style.REGULAR,0xED141418);panel.setElevation(dp(16));
    LayoutParams pp=new LayoutParams(-1,-1);pp.leftMargin=pp.rightMargin=dp(8);pp.topMargin=dp(46);pp.bottomMargin=dp(8);addView(panel,pp);
    View grab=new View(h);grab.setBackground(Glint.glass(h,3,0x55FFFFFF));LinearLayout.LayoutParams gp=new LinearLayout.LayoutParams(dp(38),dp(5));gp.gravity=Gravity.CENTER_HORIZONTAL;gp.topMargin=dp(8);panel.addView(grab,gp);
    header=Today.column(h);panel.addView(header);
    LinearLayout head=Today.row(h);head.setPadding(dp(20),dp(10),dp(16),dp(6));head.addView(Glint.text(h,"Workspace",25,730,Glint.INK),new LinearLayout.LayoutParams(0,-2,1));
    TextView done=chip("Done",()->close());head.addView(done);header.addView(head);
    LinearLayout providers=Today.row(h);providers.setPadding(dp(18),dp(4),dp(18),dp(8));
    for(int k=0;k<tabs.length;k++){final String p=AgentWorkspace.PROVIDERS[k];TextView t=Glint.text(h,AgentWorkspace.name(p),14,650,Glint.INK2);t.setGravity(Gravity.CENTER);t.setOnClickListener(v->{w.latest(p);showKept=false;savedItem=null;resetPending();refresh();Haptics.tick(v);});tabs[k]=t;t.setMinHeight(dp(36));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);if(k>0)lp.leftMargin=dp(6);providers.addView(t,lp);}header.addView(providers);
    allowance=new AgentUsage(h);header.addView(allowance);
    LinearLayout tools=Today.row(h);tools.setPadding(dp(22),0,dp(20),dp(9));
    link=Glint.text(h,"",11.5f,550,Glint.INK3);link.setOnClickListener(v->{if(!w.connected())linkMac();else h.startActivity(new Intent(h,MacScreenActivity.class));});tools.addView(link,new LinearLayout.LayoutParams(0,-2,1));
    chooser=chip("Conversations ⌄",this::choose);tools.addView(chooser);kept=chip("Kept",()->{showKept=!showKept;savedItem=null;signature="";refresh();});LinearLayout.LayoutParams kl=new LinearLayout.LayoutParams(-2,-2);kl.leftMargin=dp(7);tools.addView(kept,kl);header.addView(tools);
    scroll=new BounceScroll(h);scroll.setVerticalScrollBarEnabled(false);body=Today.column(h);body.setPadding(dp(22),dp(7),dp(22),dp(24));scrollContent=Today.column(h);scrollContent.addView(body);scroll.addView(scrollContent,new ScrollView.LayoutParams(-1,-2));panel.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
    composer=Today.column(h);composer.setPadding(dp(18),dp(10),dp(18),dp(12));composer.setBackground(Glint.glass(h,22,0x13FFFFFF));
    route=Glint.text(h,"",11.5f,500,Glint.INK3);route.setPadding(dp(4),0,dp(4),dp(7));composer.addView(route);
    LinearLayout row=Today.row(h);field=new EditText(h);Glint.style(field,16,450,Glint.INK);field.setHintTextColor(Glint.INK3);field.setBackground(null);field.setGravity(Gravity.TOP);field.setMinLines(1);field.setMaxLines(4);field.setPadding(dp(12),dp(10),dp(10),dp(10));field.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
    row.setBackground(Glint.glass(h,20,0x18FFFFFF));row.addView(field,new LinearLayout.LayoutParams(0,-2,1));
    send=Glint.text(h,"Send",13,700,Glint.INK);send.setGravity(Gravity.CENTER);send.setPadding(dp(12),0,dp(12),0);send.setBackground(Glint.glass(h,18,0x286EB6FF));send.setOnClickListener(v->send());send.setMinHeight(dp(36));LinearLayout.LayoutParams sn=new LinearLayout.LayoutParams(-2,-2);sn.rightMargin=dp(6);sn.gravity=Gravity.CENTER_VERTICAL;row.addView(send,sn);composer.addView(row);
    receipt=Glint.text(h,"",11.5f,550,Glint.INK2);receipt.setPadding(dp(4),dp(5),dp(4),0);receipt.setVisibility(GONE);composer.addView(receipt);
    LinearLayout suggestions=Today.row(h);suggestions.setBaselineAligned(false);suggestions.setPadding(0,dp(8),0,0);String[] prompts={"Short version","Needs me?","Next step"};String[] messages={"Give me the short version.","What do you need from me?","What is the next useful step?"};
    for(int k=0;k<prompts.length;k++){final String t=messages[k];TextView c=chip(prompts[k],()->{field.setText(t);field.setSelection(field.length());focus();});c.setSingleLine();c.setTextSize(11);c.setMinHeight(dp(34));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);if(k>0)lp.leftMargin=dp(5);suggestions.addView(c,lp);}
    HorizontalScrollView promptScroll=new BounceHorizontal(h){
      @Override protected void onMeasure(int widthSpec,int heightSpec){
        int width=MeasureSpec.getSize(widthSpec), widest=0, gaps=0;
        for(int i=0;i<suggestions.getChildCount();i++){
          TextView v=(TextView)suggestions.getChildAt(i);
          int textWidth=(int)Math.ceil(Layout.getDesiredWidth(v.getText(),v.getPaint()));
          widest=Math.max(widest,textWidth+v.getPaddingLeft()+v.getPaddingRight());
          gaps+=((LinearLayout.LayoutParams)v.getLayoutParams()).leftMargin;
        }
        boolean fit=widest*suggestions.getChildCount()+gaps<=width;
        for(int i=0;i<suggestions.getChildCount();i++){
          View v=suggestions.getChildAt(i);
          LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)v.getLayoutParams();
          int wanted=fit?0:LayoutParams.WRAP_CONTENT;
          if(lp.width!=wanted){lp.width=wanted;lp.weight=fit?1:0;v.forceLayout();suggestions.forceLayout();}
        }
        super.onMeasure(widthSpec,heightSpec);
      }
    };
    promptScroll.setFillViewport(true);promptScroll.setHorizontalScrollBarEnabled(false);
    promptScroll.addView(suggestions);composer.addView(promptScroll);panel.addView(composer);
    field.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){}public void onTextChanged(CharSequence s,int a,int b,int c){if(!setting&&item!=null)w.draft(item,s.toString());updateSend();}public void afterTextChanged(Editable e){}});
    setOnApplyWindowInsetsListener((v,in)->{android.graphics.Insets bars=in.getInsets(WindowInsets.Type.systemBars()),ime=in.getInsets(WindowInsets.Type.ime());imeVisible=in.isVisible(WindowInsets.Type.ime());LayoutParams lp=(LayoutParams)panel.getLayoutParams();lp.topMargin=bars.top+dp(10);lp.bottomMargin=Math.max(bars.bottom,ime.bottom)+dp(6);panel.setLayoutParams(lp);return in;});
    refresh();if(startTyping)postDelayed(this::focus,350);
  }
  @Override protected void onMeasure(int widthSpec,int heightSpec){
    super.onMeasure(widthSpec,heightSpec);
    int maxLines=imeVisible&&panel.getMeasuredHeight()<16*field.getLineHeight()?2:4;
    if(maxLines!=field.getMaxLines()){
      field.setMaxLines(maxLines);
      super.onMeasure(widthSpec,heightSpec);
    }
    int room=panel.getMeasuredHeight()-panel.getChildAt(0).getMeasuredHeight()
        -header.getMeasuredHeight()-composer.getMeasuredHeight();
    boolean compact=imeVisible&&room<field.getLineHeight()*3;
    if(compact==scrollHeader)return;
    scrollHeader=compact;
    ((ViewGroup)header.getParent()).removeView(header);
    if(compact){
      scrollContent.addView(header,0);
      composer.removeView(route);
      header.addView(route);
      route.setPadding(dp(22),0,dp(22),dp(7));
    }else{
      panel.addView(header,1);
      header.removeView(route);
      composer.addView(route,0);
      route.setPadding(dp(4),0,dp(4),dp(7));
    }
    super.onMeasure(widthSpec,heightSpec);
    scroll.post(()->scroll.scrollTo(0,scrollHeader?body.getTop():0));
  }
  int dp(float n){return Glint.dp(h,n);}
  TextView chip(String text,Runnable run){TextView t=Glint.text(h,text,11.5f,600,Glint.INK2);t.setGravity(Gravity.CENTER);t.setPadding(dp(10),dp(7),dp(10),dp(7));t.setBackground(Glint.glass(h,14,0x18FFFFFF));t.setOnClickListener(v->{Haptics.tick(v);run.run();});return t;}
  void focus(){if(closing||!isAttachedToWindow()||!hasWindowFocus())return;field.requestFocus();WindowInsetsController ic=getWindowInsetsController();if(ic!=null)ic.show(WindowInsets.Type.ime());}
  void resetPending(){pendingId="";pendingOriginal=null;receipt.setVisibility(GONE);}
  void refresh(){
    w.refresh();String provider=w.selectedProvider();
    boolean phoneOnly=w.phoneOnly();
    allowance.setVisibility(phoneOnly?GONE:VISIBLE);
    if(!phoneOnly)allowance.refresh();
    link.setVisibility(phoneOnly?INVISIBLE:VISIBLE);
    if(!provider.equals(tabProvider)){tabProvider=provider;for(int k=0;k<tabs.length;k++){boolean on=provider.equals(AgentWorkspace.PROVIDERS[k]);tabs[k].setSelected(on);tabs[k].setBackground(on?Glint.glass(h,18,0x35FFFFFF):Glint.glass(h,18,0x0AFFFFFF));tabs[k].setTextColor(on?Glint.INK:Glint.INK3);}}
    link.setText(w.connected()?"● Mac screen ↗":"○ Mac offline");link.setTextColor(w.connected()?Glint.LIVE:Glint.INK3);chooser.setText(provider.equals("codex")?"Tasks ⌄":"Conversations ⌄");kept.setText(showKept?"Live":"Kept");
    item=showKept&&savedItem!=null?savedItem:w.current();
    composer.setVisibility(showKept&&savedItem==null?GONE:VISIBLE);
    if(!shownKey.equals(item.key)){reader.stop();resetPending();}
    if(showKept&&savedItem==null)reader.stop();
    if(pendingId.isEmpty()){
      JSONObject pending=w.pending(item);if(pending!=null){pendingId=pending.optString("id");receipt.setVisibility(VISIBLE);receipt.setText(w.connected()?"Waiting for your Mac…":"Mac offline · request pending");sentText=pending.optString("text");if(item.key.equals(pending.optString("key")))pendingOriginal=item;else for(AgentWorkspace.Item original:w.items(pending.optString("provider")))if(original.key.equals(pending.optString("key"))){pendingOriginal=original;break;}}
    }
    String sig=Boolean.toString(phoneOnly)+(showKept?"kept":"live")+item.key+item.title+item.phase+item.body+item.activity+Today.ago(item.updated)+item.saved+item.trace.toString()+w.keptId(item)+(showKept?w.kept().toString():"");
    if(!sig.equals(signature)){
      boolean newItem=!shownKey.equals(item.key),follow=scroll.getScrollY()+scroll.getHeight()>=scrollContent.getHeight()-dp(60);int y=scroll.getScrollY();signature=sig;
      readButton=null;body.removeAllViews();if(showKept&&savedItem==null)renderKept();else render(item);
      if(newItem){shownKey=item.key;setting=true;field.setText(w.draft(item));field.setSelection(field.length());setting=false;scroll.post(()->scroll.scrollTo(0,scrollHeader?body.getTop():0));}
      else scroll.post(()->scroll.scrollTo(0,follow&&item.running()?Math.max(0,scrollContent.getHeight()-scroll.getHeight()):y));
    }
    field.setHint(item.queueable?"A note for this Mac task…":"Follow up here…");route.setText(w.route(item));
    if(!pendingId.isEmpty()){
      JSONObject r=w.receipt(pendingId);
      if(r==null)receipt.setText(w.connected()?"Waiting for your Mac…":"Mac offline · request pending");
      if(r!=null){String status=r.optString("state");receipt.setText(r.optString("message"));receipt.setVisibility(VISIBLE);
        if(status.equals("complete")||status.equals("queued")||status.equals("failed")||status.equals("interrupted")){
          w.finishPending(pendingId,!status.equals("failed")&&!status.equals("interrupted"));
          if((status.equals("complete")||status.equals("queued"))&&pendingOriginal!=null&&item.key.equals(pendingOriginal.key)&&field.getText().toString().equals(sentText))field.setText("");
          if(!status.equals("failed")&&!status.equals("interrupted")&&pendingOriginal!=null&&w.draft(pendingOriginal).equals(sentText))w.draft(pendingOriginal,"");
          if((status.equals("failed")||status.equals("interrupted"))&&pendingOriginal!=null&&!item.key.equals(pendingOriginal.key)){w.select(pendingOriginal);signature="";}
          pendingId="";pendingOriginal=null;
        }
      }
    }
    updateSend();
  }
  void render(AgentWorkspace.Item i){
    TextView origin=Glint.text(h,i.source.toUpperCase(Locale.US),10.5f,650,Glint.INK3);body.addView(origin);
    TextView heading=Glint.text(h,i.title,23,710,Glint.INK);heading.setMaxLines(3);heading.setEllipsize(TextUtils.TruncateAt.END);heading.setPadding(0,dp(7),0,dp(10));body.addView(heading);
    LinearLayout stateRow=Today.row(h);AgentWidget.Signal signal=new AgentWidget.Signal(h);signal.set(i.running(),i.color());stateRow.addView(signal,new LinearLayout.LayoutParams(dp(18),dp(20)));
    TextView state=Glint.text(h,i.phaseText()+(i.updated>0?" · "+Today.relativeTime(i.updated):""),12,600,i.color());LinearLayout.LayoutParams st=new LinearLayout.LayoutParams(0,-2,1);st.leftMargin=dp(5);stateRow.addView(state,st);body.addView(stateRow);
    if(!i.activity.isEmpty()){TextView activity=Glint.text(h,i.activity,13,500,Glint.INK2);activity.setPadding(0,dp(8),0,dp(13));body.addView(activity);}
    if(!i.body.isEmpty()){TextView answer=Glint.text(h,"",16,430,Glint.INK);answer.setText(rich(i.body));answer.setTextIsSelectable(true);answer.setLineSpacing(dp(2),1.13f);answer.setPadding(0,dp(3),0,dp(16));body.addView(answer);}
    else if(i.running()){TextView waiting=Glint.text(h,"The reply will appear here as it arrives.",15,450,Glint.INK3);waiting.setPadding(0,dp(18),0,dp(18));body.addView(waiting);}
    LinearLayout actions=Today.row(h);
    if(!i.body.isEmpty()&&!i.phase.equals("empty")){
      actions.addView(chip("Copy",()->{h.getSystemService(android.content.ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Glint reply",i.body));h.toast("Copied reply");}));
      TextView save=showKept?chip("Remove",()->confirmRemove(i)):chip(w.isKept(i)?"Kept":"Keep",()->{w.keep(i);signature="";refresh();});if(!showKept)save.setEnabled(!w.isKept(i));LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-2,-2);cp.leftMargin=dp(7);actions.addView(save,cp);
      readButton=chip(reader.label(),()->reader.toggle(rich(i.body).toString()));LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-2,-2);rp.leftMargin=dp(7);actions.addView(readButton,rp);
    }
    if(i.managed&&i.running()){TextView stop=chip("Stop reply",()->w.stop(i));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);lp.leftMargin=dp(7);actions.addView(stop,lp);}
    HorizontalScrollView actionScroll=new BounceHorizontal(h);actionScroll.setHorizontalScrollBarEnabled(false);actionScroll.addView(actions);body.addView(actionScroll);
    if(i.note!=null&&i.note.actions!=null){int count=0;for(Notification.Action a:i.note.actions){if(a==null||a.actionIntent==null||a.actionIntent.isActivity()||LiveHub.needsReply(a)||a.title==null||count++>=2)continue;TextView action=chip(a.title.toString(),()->{LiveHub.Note current=h.hub.latestFrom(AgentWorkspace.pkg(i.provider));if(current!=null&&current.key.equals(i.note.key)&&h.hub.act(current,a,null,h))h.toast(a.title.toString());else h.toast("That action is no longer available");});LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(9);body.addView(action,lp);}}
    if(i.trace.length()>0){section("ACTIVITY");for(int k=0;k<i.trace.length();k++){JSONObject t=i.trace.optJSONObject(k);if(t==null)continue;TextView line=Glint.text(h,"•  "+t.optString("text"),12.5f,450,Glint.INK2);line.setPadding(0,dp(5),0,dp(5));body.addView(line);}}
    if(w.phoneOnly()&&!i.provider.equals("codex")&&!showKept){
      String pkg=AgentWorkspace.pkg(i.provider);
      if(h.getPackageManager().getLaunchIntentForPackage(pkg)!=null)body.addView(chip("Open "+AgentWorkspace.name(i.provider),()->h.launch(pkg,null)));
    }else if(!w.phoneOnly()&&!w.connected()&&!i.queueable){section("KEEP WORKING FROM HOME");TextView note=Glint.text(h,"Link your Mac for a Home chat. Drafts and kept replies stay available here even when it’s offline.",13,450,Glint.INK3);body.addView(note);TextView connect=chip("Link your Mac",this::linkMac);LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-2,-2);cp.topMargin=dp(10);body.addView(connect,cp);}
  }
  void section(String s){TextView t=Glint.text(h,s,10.5f,650,Glint.INK3);t.setPadding(0,dp(24),0,dp(8));body.addView(t);}
  void renderKept(){
    section("KEPT ON HOME");JSONArray list=w.kept();boolean any=false;
    for(int k=0;k<list.length();k++){JSONObject o=list.optJSONObject(k);if(o==null||!o.optString("provider").equals(w.selectedProvider()))continue;any=true;
      LinearLayout card=Today.column(h);card.setPadding(dp(14),dp(12),dp(14),dp(12));card.setBackground(Glint.glass(h,18,0x18FFFFFF));
      card.addView(Glint.text(h,o.optString("title"),16,650,Glint.INK));TextView excerpt=Glint.text(h,o.optString("body"),13,450,Glint.INK2);excerpt.setMaxLines(3);excerpt.setEllipsize(TextUtils.TruncateAt.END);excerpt.setPadding(0,dp(6),0,0);card.addView(excerpt);
      card.setOnClickListener(v->{AgentWorkspace.Item saved=new AgentWorkspace.Item();saved.id=o.optString("id");saved.key="kept:"+saved.id;saved.provider=o.optString("provider");saved.title=o.optString("title");saved.body=o.optString("body");saved.updated=o.optLong("at");saved.source="Kept on Home";saved.phase="ready";savedItem=saved;signature="";refresh();});LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(10);body.addView(card,lp);
    }
    if(!any)body.addView(Glint.text(h,"Keep a reply to make it yours. It will stay here when the conversation moves on.",16,450,Glint.INK2));
  }
  void choose(){
    Overlay.Sheet s=new Overlay.Sheet(h,item.provider.equals("codex")?"Your Mac tasks":"Pick up a conversation");
    for(AgentWorkspace.Item option:w.items(w.selectedProvider())){LinearLayout row=Today.column(h);row.setPadding(0,dp(12),0,dp(12));row.addView(Glint.text(h,option.title,15,650,Glint.INK));TextView detail=Glint.text(h,option.phaseText()+" · "+option.source,12,500,option.color());detail.setPadding(0,dp(4),0,0);row.addView(detail);row.setOnClickListener(v->{w.select(option);showKept=false;savedItem=null;pendingId="";pendingOriginal=null;receipt.setVisibility(GONE);signature="";refresh();s.close();});s.content.addView(row);}h.show(s);
  }
  void confirmRemove(AgentWorkspace.Item saved){
    Overlay.Sheet confirm=new Overlay.Sheet(h,"Remove from Kept?");
    Welcome.paragraph(h,confirm,"Remove “"+saved.title+"” and its local follow-up draft from this phone?");
    Welcome.action(h,confirm,Today.primary(h,"Remove saved reply",false,()->{
      boolean removed=w.removeKept(saved.id);
      savedItem=null;signature="";refresh();confirm.close();
      h.toast(removed?"Removed from Kept":"This reply was already removed");
    }));
    Welcome.action(h,confirm,Today.pill(h,"Cancel",null,confirm::close));
    h.show(confirm);
  }
  void linkMac(){Overlay.Sheet s=new Overlay.Sheet(h,"Link your Mac");s.content.addView(Glint.text(h,"On your Mac, open Start Glint Workspace in your Glint folder. Keep this phone paired with the Mac.\n\nYour Mac handles the Home chat, so you can follow up without opening another app here. Your existing account stays on the Mac.",15,450,Glint.INK2));h.show(s);}
  void updateSend(){if(send==null||field==null||item==null)return;boolean pending=w.writing.contains(item.key)||!pendingId.isEmpty()||item.managed&&item.running();send.setText(pending?"Working…":w.canSend(item)?"Send":"Save");boolean enabled=!pending&&field.getText().toString().trim().length()>0;send.setEnabled(enabled);send.setAlpha(enabled?1:0.4f);}
  void send(){
    if(item==null||w.writing.contains(item.key)||!pendingId.isEmpty()||item.managed&&item.running())return;String text=field.getText().toString().trim();if(text.isEmpty())return;
    if(!w.canSend(item)){w.draft(item,text);h.toast("Draft saved on Home");return;}
    AgentWorkspace.Item target=item;
    w.send(target,text,(id,error)->{
      if(!isAttachedToWindow()||closing||!item.key.equals(target.key))return;
      if(!error.isEmpty()){receipt.setText(error);receipt.setVisibility(VISIBLE);updateSend();return;}
      if(id.equals("native")){
        field.setText("");
        receipt.setText("Sent to "+AgentWorkspace.name(target.provider));
        receipt.setVisibility(VISIBLE);
      }
      refresh();
    });
    updateSend();
  }
  final Runnable tick=new Runnable(){public void run(){if(!isAttachedToWindow()||closing||!h.resumed||getWindowVisibility()!=VISIBLE)return;refresh();postDelayed(this,1000);}};
  void syncUpdates(){removeCallbacks(tick);if(isAttachedToWindow()&&!closing&&h.resumed&&getWindowVisibility()==VISIBLE)post(tick);}
  @Override protected void onAttachedToWindow(){super.onAttachedToWindow();syncUpdates();}
  @Override protected void onDetachedFromWindow(){removeCallbacks(tick);reader.stop();super.onDetachedFromWindow();}
  @Override protected void onWindowVisibilityChanged(int visibility){super.onWindowVisibilityChanged(visibility);if(h!=null)syncUpdates();}
  @Override void close(){reader.stop();super.close();}
  @Override void apply(float p){panel.setTranslationY((1-p)*(getHeight()+dp(24)));setAlpha(Math.max(0,Math.min(1,p*2)));}
  @Override void scrollToTop(){scroll.smoothScrollTo(0,0);}
  @Override boolean back(){WindowInsets in=getRootWindowInsets();if(in!=null&&in.isVisible(WindowInsets.Type.ime())){WindowInsetsController ic=getWindowInsetsController();if(ic!=null)ic.hide(WindowInsets.Type.ime());field.clearFocus();return true;}if(showKept&&savedItem!=null){savedItem=null;signature="";refresh();return true;}close();return true;}
  static CharSequence rich(String raw){
    SpannableStringBuilder out=new SpannableStringBuilder();String[] chunks=raw.split("```",-1);
    for(int n=0;n<chunks.length;n++){
      String text=chunks[n];
      if((n&1)==1){text=text.replaceFirst("^[a-zA-Z0-9_+-]*\\r?\\n","");int a=out.length();out.append(text);out.setSpan(new TypefaceSpan("monospace"),a,out.length(),33);out.setSpan(new RelativeSizeSpan(.88f),a,out.length(),33);out.setSpan(new BackgroundColorSpan(0x16FFFFFF),a,out.length(),33);continue;}
      text=text.replaceAll("(?m)^#{1,6}\\s+","");appendInline(out,text,true);
    }
    return out;
  }
  static final Pattern INLINE=Pattern.compile("\\*\\*(.+?)\\*\\*|`([^`]+)`|\\[([^\\[\\]\\r\\n]+)\\]\\((https?://(?:[^\\s()]++|\\([^\\s()]*\\))++)\\)",Pattern.DOTALL|Pattern.CASE_INSENSITIVE);
  static void appendInline(SpannableStringBuilder out,String text,boolean allowBold){
    Matcher m=INLINE.matcher(text);
    int pos=0;
    while(m.find()){
      out.append(text,pos,m.start());
      int start=out.length();
      if(m.group(1)!=null){
        if(allowBold)appendInline(out,m.group(1),false);else out.append(m.group(1));
        out.setSpan(new StyleSpan(Typeface.BOLD),start,out.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
      }else if(m.group(2)!=null){
        out.append(m.group(2));
        out.setSpan(new TypefaceSpan("monospace"),start,out.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
      }else{
        String host=null;
        try{
          java.net.URI uri=new java.net.URI(m.group(4));
          if(uri.getRawUserInfo()==null)host=uri.getHost();
        }catch(java.net.URISyntaxException ignored){}
        if(host==null)out.append(m.group());
        else{
          out.append(m.group(3));
          out.setSpan(new ForegroundColorSpan(Glint.SYNCED),start,out.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
          out.append(" (").append(host).append(")");
        }
      }
      pos=m.end();
    }
    out.append(text,pos,text.length());
  }

}
