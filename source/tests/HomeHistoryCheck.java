package dev.glint.launcher;

import android.app.Instrumentation;
import android.content.*;
import android.os.Bundle;
import org.json.*;

/** Exercises recovery with isolated preferences, never the installed Home arrangement. */
public final class HomeHistoryCheck extends Instrumentation {
  @Override public void onCreate(Bundle b){super.onCreate(b);start();}
  static void require(boolean ok,String reason){if(!ok)throw new AssertionError(reason);}
  @Override public void onStart(){
    Bundle out=new Bundle();runOnMainSync(()->{try{check();out.putString("result","passed");}catch(Throwable t){out.putString("error",t.toString());}});finish(out.containsKey("error")?0:-1,out);
  }
  void check()throws Exception{
    Context c=new ContextWrapper(getTargetContext()){
      @Override public SharedPreferences getSharedPreferences(String name,int mode){return super.getSharedPreferences("recovery_test_"+name,mode);}
    };
    c.getSharedPreferences("studio",0).edit().clear().putString("account_token","untouched").commit();
    c.getSharedPreferences("home_history_v1",0).edit().clear().commit();
    HomeHistory h=new HomeHistory(c);SharedPreferences p=h.studio;
    String initial=h.snapshot();
    p.edit().putString("home_apps_v1","[{\"name\":\"Example\",\"package\":\"example.app\"}]").putString("dock_apps_v1","[\"example.app\"]").putString("name:example.app","My app").commit();
    h.flush();String arranged=h.snapshot();
    require(h.stack("undo").length()==1,"Multi-key arrangement must be one undo");
    h.close();h=new HomeHistory(c);
    require(h.undo()&&h.snapshot().equals(initial),"Undo must survive restart");
    require(h.redo()&&h.snapshot().equals(arranged),"Redo must restore pages dock and names");
    require(h.undo(),"Second undo");
    p.edit().putString("home_apps_v1","[]").commit();h.flush();
    require(!h.canRedo(),"A new arrangement must clear redo");
    require(h.restore(arranged)&&h.snapshot().equals(arranged),"Backup round trip");
    String before=h.snapshot();
    String[] invalid={arranged+"trailing",arranged.replace("\"version\":1","\"version\":1.5"),"{",arranged.replace("\"version\":1","\"version\":9"),arranged.replace("\"values\":{","\"values\":{\"account_token\":\"replace\","),arranged.replace("example.app","bad\\napp")};
    for(String raw:invalid){require(!h.restore(raw),"Invalid backup accepted");require(h.snapshot().equals(before),"Invalid backup changed arrangement");}
    require("untouched".equals(p.getString("account_token","")),"Backup touched account state");
    String historyBefore=h.history.getAll().toString();
    require(h.restore(new JSONObject(arranged).toString(2))&&historyBefore.equals(h.history.getAll().toString()),"Equivalent backup consumed undo");
    for(String name:new String[]{"First","Second","First","Third"}){
      p.edit().putString("name:example.app",name).commit();h.flush();
    }
    for(String expected:new String[]{"First","Second","First","My app"}){
      require(h.undo()&&expected.equals(p.getString("name:example.app","")),"Lost repeated arrangement in undo");
    }
    for(int i=0;i<20;i++){p.edit().putString("name:example.app","Label "+i).commit();h.flush();}
    require(h.stack("undo").length()==HomeHistory.LIMIT,"History must be bounded");
    String history=h.history.getAll().toString();h.flush();h.flush();require(history.equals(h.history.getAll().toString()),"Idle history write");
    JSONObject state=new JSONObject().put("connected",true).put("syncedAt",1000);
    require(AgentWorkspace.freshConnection(state,1001),"Fresh Mac connection");
    require(!AgentWorkspace.freshConnection(state,999),"Future timestamp must not be live");
    require(!AgentWorkspace.freshConnection(state,16000),"Stale timestamp must not be live");
    AgentWorkspace.Item item=new AgentWorkspace.Item();item.phase="working";item.saved=true;
    require(!item.running()&&item.phaseText().equals("Saved update"),"Saved work shown live");
    item.phase="needs";require(item.phaseText().equals("Saved request"),"Saved approval shown as live request");
    h.close();p.edit().clear().commit();c.getSharedPreferences("home_history_v1",0).edit().clear().commit();
  }
}
