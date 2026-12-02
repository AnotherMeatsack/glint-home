package dev.glint.launcher;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import java.util.Locale;

/** One cancellable reading, including engine startup and all chunks of a long reply. */
final class ReplySpeech {
  interface Factory {TextToSpeech create(Context c, TextToSpeech.OnInitListener ready);}
  interface Status {void update(String label, String error);}

  private final Context context;
  private final Factory factory;
  private final Status status;
  private final Handler main=new Handler(Looper.getMainLooper());
  private TextToSpeech engine;
  private String text="",utterance="";
  private int generation,offset;
  private boolean preparing;

  ReplySpeech(Context context,Factory factory,Status status){
    this.context=context;this.factory=factory;this.status=status;
  }
  String label(){return preparing?"Cancel reader":engine!=null?"Stop reading":"Read aloud";}
  void toggle(String reply){
    if(engine!=null||preparing){stop();return;}
    if(reply.trim().isEmpty())return;
    text=reply;
    int session=++generation;
    preparing=true;
    status.update(label(),"");
    try{
      engine=factory.create(context,code->main.post(()->ready(session,code)));
    }catch(RuntimeException e){finish("Read aloud couldn’t start.");}
  }
  private void ready(int session,int code){
    if(session!=generation)return;
    if(code!=TextToSpeech.SUCCESS||engine==null){finish("Read aloud couldn’t start.");return;}
    try{
      int language=engine.setLanguage(Locale.getDefault());
      if(language<0){
        finish(language==TextToSpeech.LANG_MISSING_DATA?"Read aloud needs voice data for this language.":"Read aloud doesn’t support this language.");
        return;
      }
      int registered=engine.setOnUtteranceProgressListener(new UtteranceProgressListener(){
        @Override public void onStart(String id){}
        @Override public void onDone(String id){main.post(()->{
          if(session!=generation||!utterance.equals(id))return;
          if(offset<text.length())next(session);else stop();
        });}
        @Override public void onError(String id){main.post(()->{
          if(session==generation&&utterance.equals(id))finish("Read aloud couldn’t finish.");
        });}
        @Override public void onStop(String id,boolean interrupted){main.post(()->{
          if(session==generation&&utterance.equals(id))stop();
        });}
      });
      if(registered!=TextToSpeech.SUCCESS){finish("Read aloud couldn’t start.");return;}
      next(session);
    }catch(RuntimeException e){finish("Read aloud couldn’t start.");}
  }
  private void next(int session){
    int start=offset;
    int end=Math.min(text.length(),start+TextToSpeech.getMaxSpeechInputLength());
    if(end<text.length()){
      int split=end;
      while(split>start&&!Character.isWhitespace(text.charAt(split-1)))split--;
      if(split>start)end=split;
      else if(Character.isHighSurrogate(text.charAt(end-1)))end--;
    }
    utterance=session+"-"+start;
    offset=end;
    try{
      if(engine.speak(text.substring(start,end),TextToSpeech.QUEUE_FLUSH,null,utterance)!=TextToSpeech.SUCCESS){
        finish("The voice engine couldn’t read this reply.");return;
      }
      preparing=false;
      status.update(label(),"");
    }catch(RuntimeException e){finish("The voice engine couldn’t read this reply.");}
  }
  void stop(){if(preparing||engine!=null)finish("");}
  private void finish(String error){
    generation++;preparing=false;offset=0;text="";utterance="";
    TextToSpeech old=engine;engine=null;
    if(old!=null){
      try{old.stop();}finally{old.shutdown();}
    }
    status.update(label(),error);
  }
}
