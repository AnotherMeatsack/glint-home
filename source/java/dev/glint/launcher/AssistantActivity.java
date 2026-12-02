package dev.glint.launcher;
import android.app.*;
import android.os.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.provider.Settings;
import android.text.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.text.SimpleDateFormat;
import java.util.*;

public class AssistantActivity extends Activity {
  final int WHITE=0xfff5f2ff,MUTED=0xffd0cddf,LILAC=0xffd4c1f5;
  LinearLayout root,body;android.content.SharedPreferences prefs;String page="Ask";EditText prompt;TextView reply;boolean busy=false;String selected="",answer="";ScrollView pageScroll;final HashMap<String,Integer> scrollOffsets=new HashMap<>();FrameLayout contentHost;LinearLayout subnav;HorizontalScrollView subnavScroll;AmbientBackdrop ambient;
  int d(int v){return Math.round(v*getResources().getDisplayMetrics().density);}
  TextView label(String s,int size,int colour){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(colour);return t;}
  GradientDrawable bg(int colour,int radius){GradientDrawable b=new GradientDrawable();b.setColor(colour);b.setCornerRadius(d(radius));return b;}
  LinearLayout col(){LinearLayout l=new LinearLayout(this);l.setOrientation(1);return l;}
  void gap(LinearLayout parent,int n){parent.addView(new View(this),new LinearLayout.LayoutParams(1,d(n)));}
  void line(String s){body.addView(label(s,13,MUTED));gap(body,12);}
  void action(String icon,String name,String subtitle,Runnable run){
    LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(d(13),d(11),d(13),d(11));row.setBackground(bg(0x12ffffff,15));
    ImageView image=new ImageView(this);image.setImageDrawable(StudioIcons.make(this,icon));row.addView(image,new LinearLayout.LayoutParams(d(34),d(34)));
    LinearLayout words=col();words.setPadding(d(13),0,0,0);words.addView(label(name,15,WHITE));if(!subtitle.isEmpty())words.addView(label(subtitle,12,MUTED));row.addView(words,new LinearLayout.LayoutParams(0,-2,1));
    row.setContentDescription(name+". "+subtitle);row.setOnClickListener(v->{v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);run.run();});StudioMotion.press(row);body.addView(row);gap(body,6);
  }
  @Override public void onCreate(Bundle state){super.onCreate(state);StudioMotion.activity(this);prefs=getSharedPreferences("assistant",0);getWindow().setStatusBarColor(0xff171827);getWindow().setNavigationBarColor(0xff171827);Intent i=getIntent();if(Intent.ACTION_SEND.equals(i.getAction())){String t=i.getStringExtra(Intent.EXTRA_TEXT);if(t!=null)selected=t.substring(0,Math.min(t.length(),12000));}show(i.getStringExtra("page")==null?"Ask":i.getStringExtra("page"));}
  @Override protected void onNewIntent(Intent i){super.onNewIntent(i);setIntent(i);if(Intent.ACTION_SEND.equals(i.getAction())){String t=i.getStringExtra(Intent.EXTRA_TEXT);selected=t==null?"":t.substring(0,Math.min(t.length(),12000));show("Ask");}else if(i.getStringExtra("page")!=null)show(i.getStringExtra("page"));}
  void setupShell(){
    FrameLayout host=new FrameLayout(this);ambient=new AmbientBackdrop(this);host.addView(ambient,new FrameLayout.LayoutParams(-1,-1));root=col();StudioMotion.insets(root,20,8,8);host.addView(root,new FrameLayout.LayoutParams(-1,-1));setContentView(host);
    LinearLayout top=new LinearLayout(this);top.setGravity(Gravity.CENTER_VERTICAL);ImageView back=new ImageView(this);back.setImageDrawable(StudioGlyphs.make(this,"Back",false));back.setPadding(d(10),d(10),d(10),d(10));back.setContentDescription("Back");back.setOnClickListener(v->finish());StudioMotion.press(back);top.addView(back,new LinearLayout.LayoutParams(d(44),d(44)));top.addView(label("Assistant",18,WHITE));root.addView(top);
    gap(root,8);
    subnav=new LinearLayout(this);subnav.setBackground(bg(0x10ffffff,13));subnav.setPadding(d(3),d(3),d(3),d(3));subnavScroll=new BounceHorizontal(this);subnavScroll.setHorizontalScrollBarEnabled(false);subnavScroll.setFillViewport(true);subnavScroll.addView(subnav,new HorizontalScrollView.LayoutParams(-2,-2));root.addView(subnavScroll,new LinearLayout.LayoutParams(-1,-2));gap(root,10);
    contentHost=new FrameLayout(this);root.addView(contentHost,new LinearLayout.LayoutParams(-1,0,1));
  }
  void show(String next){
    String previous=page;if(pageScroll!=null)scrollOffsets.put(page,pageScroll.getScrollY());page=next;if(root==null)setupShell();
    subnav.removeAllViews();for(String tab:new String[]{"Ask","Mail","Messages","News","Settings"}){LinearLayout item=new LinearLayout(this);item.setGravity(Gravity.CENTER);item.setMinimumHeight(d(48));item.setPadding(d(7),0,d(7),0);ImageView glyph=new ImageView(this);glyph.setImageDrawable(StudioGlyphs.make(this,tab,tab.equals(next)));item.addView(glyph,new LinearLayout.LayoutParams(d(14),d(14)));TextView t=label(tab,10,tab.equals(next)?WHITE:MUTED);t.setMaxLines(1);t.setEllipsize(TextUtils.TruncateAt.END);t.setPadding(d(3),0,0,0);item.addView(t);item.setSelected(tab.equals(next));item.setStateDescription(tab.equals(next)?"Selected":null);item.setContentDescription(tab);item.setBackground(new android.graphics.drawable.InsetDrawable(bg(tab.equals(next)?0x22d5c5ff:0,10),0,d(6),0,d(6)));item.setOnClickListener(v->show(tab));StudioMotion.press(item);subnav.addView(item,new LinearLayout.LayoutParams(-2,-2,1));if(tab.equals(next)){final View chosen=item;subnavScroll.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener(){public boolean onPreDraw(){subnavScroll.getViewTreeObserver().removeOnPreDrawListener(this);subnavScroll.scrollTo(Math.max(0,chosen.getLeft()-(subnavScroll.getWidth()-chosen.getWidth())/2),0);return true;}});}}
    pageScroll=new BounceScroll(this);pageScroll.setVerticalScrollBarEnabled(false);body=col();pageScroll.addView(body);contentHost.removeAllViews();contentHost.addView(pageScroll,new FrameLayout.LayoutParams(-1,-1));
    String heading=next.equals("Ask")?"Ask anything":next.equals("Mail")?"iCloud Mail":next.equals("Messages")?"Messages":next.equals("News")?"Your briefing":"Connections";body.addView(label(heading,26,WHITE));gap(body,12);
    if(next.equals("Ask"))ask();else if(next.equals("Mail"))mail();else if(next.equals("Messages"))messages();else if(next.equals("News"))news();else settings();
    ScrollView current=pageScroll;int offset=scrollOffsets.getOrDefault(next,0);current.post(()->current.scrollTo(0,offset));if(!previous.equals(next))StudioMotion.enter(current,1);
  }
  @Override protected void onResume(){super.onResume();if(ambient!=null)ambient.active(true);}
  @Override protected void onPause(){if(ambient!=null)ambient.active(false);super.onPause();}
  String provider(){return prefs.getString("provider","");}
  void ask(){
    line(provider().isEmpty()?"Choose your AI provider in Settings. Only text you submit is sent.":"Provider: "+provider()+" · Model: "+prefs.getString("model_"+provider(),"not selected"));
    prompt=new EditText(this);prompt.setTextColor(WHITE);prompt.setHintTextColor(MUTED);prompt.setHint("Ask a question, or share text here from another app");prompt.setGravity(Gravity.TOP);prompt.setText(selected);prompt.setMinLines(5);prompt.setMaxLines(12);prompt.setInputType(131073);prompt.setFilters(new InputFilter[]{new InputFilter.LengthFilter(12000)});prompt.setBackground(bg(0xff28263c,18));prompt.setPadding(d(15),d(15),d(15),d(15));prompt.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){}public void onTextChanged(CharSequence s,int a,int before,int count){selected=s.toString();}public void afterTextChanged(Editable e){}});body.addView(prompt);gap(body,14);
    action("Assistant","Ask AI","Send this text to your selected provider",()->confirmAsk());
    reply=label(busy?"Thinking…":answer,16,WHITE);reply.setTextIsSelectable(true);body.addView(reply);gap(body,16);
    action("Checklist","Find possible follow-ups","Review selected text for commitments and dates",()->{selected="Review the following source text for possible follow-ups. Quote the evidence, identify dates, and distinguish suggestions from confirmed obligations. Do not assume it is unanswered.\n\n"+prompt.getText();show("Ask");});
  }
  void confirmAsk(){
    if(busy)return;String p=provider(),model=prefs.getString("model_"+p,"");String key;
    try{key=SecretStore.read(this,p);}catch(Exception e){toast("Credential storage is unavailable; re-enter the key in Settings.");return;}
    if(p.isEmpty()||key.isEmpty()||model.isEmpty()){toast("Connect a provider and select a model in Settings first.");return;}
    String text=prompt.getText().toString().trim();if(text.isEmpty())return;
    new AlertDialog.Builder(this).setTitle("Send to "+p+"?").setMessage("Only the text in this box will be sent to "+p+" using model "+model+". Your provider's API charges apply. Mail and messages are not sent automatically.").setPositiveButton("Send text",(a,b)->{
      busy=true;reply.setText("Thinking…");new Thread(()->{try{String result=AiClient.ask(p,key,model,text);runOnUiThread(()->{busy=false;answer=result;if(!isFinishing()&&page.equals("Ask"))reply.setText(result);});}catch(Exception e){runOnUiThread(()->{busy=false;answer="Could not complete the request. "+safeError(e);if(!isFinishing()&&page.equals("Ask"))reply.setText(answer);});}}).start();
    }).setNegativeButton("Cancel",null).show();
  }
  void settings(){
    line("Connect your accounts. Keys stay encrypted on this phone.");
    action("Assistant","AI provider",provider().isEmpty()?"Not connected":provider()+" · tap to change",()->credentials());
    action("Code","Select a model","Fetch the models available to your API account",()->models());
    action("Mail","iCloud Mail login","App-specific password · read-only inbox",()->mailCredentials());
    action("Messages","Notification sources","Choose apps, then grant Android notification access",()->notificationSources());
    action("News","News sources","Choose your photography, filmmaking and technology feeds",()->newsSources());
    action("News","News alerts",prefs.getBoolean("news_alerts",false)?"Enabled · roughly every six hours when Android allows":"Off · enable occasional public-headline alerts",()->newsAlerts());
    action("Files","Forget saved API key","Remove the selected provider's key from this phone",()->new AlertDialog.Builder(this).setTitle("Forget API key?").setMessage("Your provider account is not changed.").setPositiveButton("Forget",(a,b)->{SecretStore.remove(this,provider());show("Settings");}).setNegativeButton("Cancel",null).show());
    action("Mail","Disconnect iCloud Mail","Remove stored mail credentials and cached headers",()->new AlertDialog.Builder(this).setTitle("Disconnect iCloud Mail?").setPositiveButton("Disconnect",(a,b)->{SecretStore.remove(this,"icloud_password");SecretStore.remove(this,"icloud_user");SecretStore.remove(this,"mail_headers");show("Settings");}).setNegativeButton("Cancel",null).show());
  }
  EditText field(LinearLayout form,String hint,boolean secret){EditText e=new EditText(this);e.setTextColor(WHITE);e.setHintTextColor(MUTED);e.setHint(hint);e.setSingleLine();e.setInputType(secret?129:1);e.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);form.addView(e,new LinearLayout.LayoutParams(-1,d(58)));return e;}
  void credentials(){
    LinearLayout form=col();form.setPadding(d(22),0,d(22),d(10));Spinner choice=new Spinner(this);String[] choices={"Choose provider","Anthropic","OpenAI"};choice.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,choices));int index=Arrays.asList(choices).indexOf(provider());choice.setSelection(Math.max(0,index));form.addView(choice);EditText key=field(form,"Paste a new API key",true);form.addView(label("Leave the field empty to keep the current key. Use an API key intended for this personal app.",12,MUTED));
    AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Connect your AI").setView(form).setPositiveButton("Save",null).setNegativeButton("Cancel",null).create();dialog.show();dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    dialog.getButton(-1).setOnClickListener(v->{String p=choices[choice.getSelectedItemPosition()];if(p.equals("Choose provider")){toast("Select a provider");return;}try{String value=key.getText().toString().trim();if(!value.isEmpty())SecretStore.save(this,p,value);if(SecretStore.read(this,p).isEmpty()){toast("Enter your API key");return;}prefs.edit().putString("provider",p).apply();key.setText("");dialog.dismiss();show("Settings");}catch(Exception e){toast("Could not save the credential");}});
  }
  void models(){
    String p=provider();if(p.isEmpty()){credentials();return;}String key;try{key=SecretStore.read(this,p);}catch(Exception e){toast("Re-enter the API key");return;}if(key.isEmpty()){credentials();return;}if(busy)return;busy=true;toast("Fetching your available models…");
    new Thread(()->{try{String[] names=AiClient.models(p,key);runOnUiThread(()->{busy=false;if(isFinishing())return;new AlertDialog.Builder(this).setTitle("Select "+p+" model").setItems(names,(a,b)->{prefs.edit().putString("model_"+p,names[b]).apply();show("Ask");}).setNegativeButton("Cancel",null).show();});}catch(Exception e){runOnUiThread(()->{busy=false;toast(safeError(e));});}}).start();
  }
  void mailCredentials(){
    LinearLayout form=col();form.setPadding(d(22),0,d(22),d(10));form.addView(label("Use an Apple app-specific password, not your Apple Account password. The connection reads INBOX without sending, deleting or marking mail read.",13,MUTED));EditText user=field(form,"iCloud Mail address",false);user.setInputType(33);EditText password=field(form,"App-specific password",true);
    AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Connect iCloud Mail").setView(form).setPositiveButton("Save",null).setNegativeButton("Cancel",null).setNeutralButton("Apple instructions",(a,b)->open("https://support.apple.com/102654")).create();dialog.show();dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    dialog.getButton(-1).setOnClickListener(v->{String u=user.getText().toString().trim(),p=password.getText().toString().trim();if(u.isEmpty()||p.isEmpty()){toast("Enter your iCloud address and app-specific password");return;}try{SecretStore.save(this,"icloud_user",u);SecretStore.save(this,"icloud_password",p);password.setText("");dialog.dismiss();show("Mail");}catch(Exception e){toast("Credentials could not be stored");}});
  }
  void mail(){
    line("Read-only iCloud INBOX. Refresh retrieves the newest 20 headers; message text is fetched only when you open it.");
    action("Mail","Refresh iCloud inbox","Connect directly to Apple over TLS",()->loadMail());
    try{String saved=SecretStore.read(this,"mail_headers");if(saved.isEmpty()){line("No inbox loaded on this phone. Connect your iCloud account in Settings.");action("Mail","Connect iCloud Mail","Enter your app-specific password on the phone",()->mailCredentials());return;}
      JSONArray items=new JSONArray(saved);if(items.length()==0)line("The inbox was empty at the last refresh.");
      for(int i=0;i<items.length();i++){JSONObject item=items.getJSONObject(i);action("Mail",item.optString("subject"),item.optString("from"),()->openMail(item));}
    }catch(Exception e){line("Reconnect iCloud Mail to load the inbox.");}
  }
  void loadMail(){
    if(busy)return;String user,password;try{user=SecretStore.read(this,"icloud_user");password=SecretStore.read(this,"icloud_password");}catch(Exception e){toast("Re-enter mail credentials");return;}if(user.isEmpty()||password.isEmpty()){mailCredentials();return;}busy=true;toast("Reading iCloud inbox…");
    new Thread(()->{try{JSONArray items=ICloudReader.headers(user,password);SecretStore.save(this,"mail_headers",items.toString());runOnUiThread(()->{busy=false;if(!isFinishing())show("Mail");});}catch(Exception e){runOnUiThread(()->{busy=false;toast("Could not read iCloud. Check the app-specific password and connection.");});}}).start();
  }
  void openMail(JSONObject item){
    if(busy)return;busy=true;toast("Opening message…");new Thread(()->{try{String text=ICloudReader.body(SecretStore.read(this,"icloud_user"),SecretStore.read(this,"icloud_password"),item.getLong("uid"),item.optLong("uidvalidity"));runOnUiThread(()->{busy=false;if(!isFinishing())review(item.optString("subject"),"From: "+item.optString("from")+"\nSubject: "+item.optString("subject")+"\n\n"+text);});}catch(Exception e){runOnUiThread(()->{busy=false;toast("Message could not be opened. Refresh the inbox and try again.");});}}).start();
  }
  boolean notificationAccess(){return ((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).isNotificationListenerAccessGranted(new ComponentName(this,AssistantNotifications.class));}
  void notificationSources(){
    String[] names={"OpenBubbles messages","Gmail notifications","Zoho Mail notifications"};String[] packages={"com.openbubbles.messaging","com.google.android.gm","com.zoho.mail"};boolean[] selected=new boolean[3];for(int i=0;i<3;i++)selected[i]=prefs.getBoolean("watch_"+packages[i],false);
    new AlertDialog.Builder(this).setTitle("Notification sources").setMultiChoiceItems(names,selected,(a,b,on)->selected[b]=on).setPositiveButton("Save choices",(a,b)->{for(int i=0;i<3;i++)prefs.edit().putBoolean("watch_"+packages[i],selected[i]).apply();show("Messages");}).setNeutralButton("Android access",(a,b)->startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))).setNegativeButton("Cancel",null).show();
  }
  void messages(){
    line(notificationAccess()?"Only new notifications from your selected apps are captured. They stay encrypted on this phone until you choose text to send.":"Notification access is off. No message notifications are being captured.");
    action("Messages","Choose message sources","Select apps and manage Android notification access",()->notificationSources());
    line("This is a notification inbox, not complete conversation history. It cannot reliably tell whether you already replied.");
    try{String saved=SecretStore.read(this,"inbox");if(saved.isEmpty()){line("No captured notifications yet.");return;}JSONArray items=new JSONArray(saved);for(int i=0;i<items.length();i++){JSONObject item=items.getJSONObject(i);String when=new SimpleDateFormat("MMM d, h:mm a",Locale.US).format(new Date(item.optLong("time")));action("Messages",item.optString("title"),when+" · "+item.optString("package"),()->review(item.optString("title"),item.optString("text")));}
      action("Files","Clear captured notifications","Remove this app's local notification cache",()->new AlertDialog.Builder(this).setTitle("Clear local inbox?").setPositiveButton("Clear",(a,b)->{SecretStore.remove(this,"inbox");show("Messages");}).setNegativeButton("Cancel",null).show());
    }catch(Exception e){line("The local inbox could not be opened.");}
  }
  void review(String title,String text){ScrollView scroll=new BounceScroll(this);TextView message=label(text,15,WHITE);message.setPadding(d(20),d(10),d(20),d(10));message.setTextIsSelectable(true);scroll.addView(message);new AlertDialog.Builder(this).setTitle(title).setView(scroll).setPositiveButton("Review with AI",(a,b)->{selected=text.substring(0,Math.min(text.length(),12000));show("Ask");}).setNegativeButton("Close",null).show();}
  void newsSources(){boolean[] selected=new boolean[NewsReader.NAMES.length];for(int i=0;i<selected.length;i++)selected[i]=prefs.getBoolean("feed_"+i,true);new AlertDialog.Builder(this).setTitle("News sources").setMultiChoiceItems(NewsReader.NAMES,selected,(a,b,on)->selected[b]=on).setPositiveButton("Save",(a,b)->{for(int i=0;i<selected.length;i++)prefs.edit().putBoolean("feed_"+i,selected[i]).apply();show("News");}).setNegativeButton("Cancel",null).show();}
  void news(){
    LinearLayout toolbar=new LinearLayout(this);compact(toolbar,"Refresh","Refresh",()->refreshNews());compact(toolbar,"Settings","Sources",()->newsSources());body.addView(toolbar);gap(body,8);
    String updated=prefs.getString("news_updated","");if(!updated.isEmpty())line("Updated "+updated);
    try{JSONArray items=new JSONArray(prefs.getString("news","[]"));if(items.length()==0)line("Refresh to load headlines.");for(int i=0;i<items.length();i++){JSONObject item=items.getJSONObject(i);article(item);}}catch(Exception e){line("Refresh to reload the headlines.");}
  }
  void compact(LinearLayout row,String icon,String title,Runnable action){LinearLayout button=new LinearLayout(this);button.setGravity(Gravity.CENTER);button.setMinimumHeight(d(48));ImageView image=new ImageView(this);image.setImageDrawable(StudioGlyphs.make(this,icon,false));button.addView(image,new LinearLayout.LayoutParams(d(18),d(18)));TextView name=label(title,13,LILAC);name.setPadding(d(7),0,0,0);button.addView(name);button.setContentDescription(title);button.setOnClickListener(v->action.run());StudioMotion.press(button);row.addView(button,new LinearLayout.LayoutParams(0,-2,1));}
  void article(JSONObject item){LinearLayout row=col();row.setPadding(d(2),d(13),d(2),d(14));TextView source=label(item.optString("source"),11,LILAC);String date=NewsReader.shortDate(item.optString("date"));source.setText(item.optString("source")+(date.isEmpty()?"":" · "+date));row.addView(source);gap(row,5);TextView headline=label(item.optString("title"),17,WHITE);headline.setTypeface(android.graphics.Typeface.create("sans-serif-medium",0));row.addView(headline);row.setContentDescription(item.optString("source")+". "+item.optString("title"));row.setOnClickListener(v->open(item.optString("link")));StudioMotion.press(row);body.addView(row);View divider=new View(this);divider.setBackgroundColor(0x17ffffff);body.addView(divider,new LinearLayout.LayoutParams(-1,d(1)));}
  void newsAlerts(){
    if(prefs.getBoolean("news_alerts",false)){prefs.edit().putBoolean("news_alerts",false).apply();NewsAlerts.schedule(this,false);show("Settings");return;}
    new AlertDialog.Builder(this).setTitle("Enable news alerts?").setMessage("Check your chosen public feeds roughly every six hours when Android allows. The first check establishes a baseline; later checks alert you to new stories. No email, messages or API credits are used.").setPositiveButton("Enable",(a,b)->{
      if(checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},41);else enableNews();
    }).setNegativeButton("Cancel",null).show();
  }
  void enableNews(){prefs.edit().putBoolean("news_alerts",true).apply();NewsAlerts.schedule(this,true);show("Settings");toast("News alerts enabled. Android controls the timing.");}
  @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results){super.onRequestPermissionsResult(code,permissions,results);if(code==41&&results.length>0&&results[0]==android.content.pm.PackageManager.PERMISSION_GRANTED)enableNews();}
  void refreshNews(){
    if(busy)return;busy=true;toast("Fetching headlines…");new Thread(()->{JSONArray items=new JSONArray();int failures=0;ArrayList<JSONArray> feeds=new ArrayList<>();for(int i:new int[]{3,4,1,0,2})if(prefs.getBoolean("feed_"+i,true)){try{feeds.add(NewsReader.feed(i));}catch(Exception e){failures++;}}
      for(int row=0;row<8;row++)for(JSONArray feed:feeds)if(row<feed.length())try{items.put(feed.get(row));}catch(Exception ignored){}
      if(items.length()>0)prefs.edit().putString("news",items.toString()).putString("news_updated",new SimpleDateFormat("MMM d, h:mm a",Locale.US).format(new Date())).apply();final int failed=failures;
      runOnUiThread(()->{busy=false;if(!isFinishing()){show("News");if(failed>0)toast(failed+" source(s) unavailable; other headlines were retained.");}});
    }).start();
  }
  void open(String url){if(url.startsWith("https://"))startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}
  void toast(String text){Toast.makeText(this,text,Toast.LENGTH_LONG).show();}
  String safeError(Exception e){return e instanceof java.io.IOException?e.getMessage():"Check your connection and provider settings.";}
}
