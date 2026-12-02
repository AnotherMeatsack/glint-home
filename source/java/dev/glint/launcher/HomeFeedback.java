package dev.glint.launcher;

import android.view.*;
import android.view.accessibility.AccessibilityManager;
import android.widget.*;

/** Short-lived guidance for the edit in progress. The persistent history remains in Settings. */
final class HomeFeedback {
  final HomeActivity home;
  private LinearLayout undo;
  private TextView hint;
  private String before,after;
  private int sourcePage;
  private final Runnable expire=this::dismissUndo;
  private final Runnable checkEdit=()->{if(undo!=null&&!homeSnapshotMatches())dismissUndo();};

  HomeFeedback(HomeActivity home){this.home=home;}
  int dp(float value){return Glint.dp(home,value);}
  String beginEdit(){
    dismissUndo();
    home.homeHistory.flush();
    return home.homeHistory.snapshot();
  }
  void offer(String previous,int page,String message){
    HomeHistory history=home.homeHistory;
    history.flush();
    String current=history.snapshot();
    if(previous.equals(current)||!previous.equals(history.stack("undo").optString(0)))return;
    before=previous;after=current;sourcePage=page;
    undo=new LinearLayout(home);undo.setGravity(Gravity.CENTER_VERTICAL);
    undo.setBackground(Glint.glass(home,20,0xF1212227));undo.setPadding(dp(16),0,dp(4),0);
    undo.setElevation(dp(44));undo.setClickable(true);
    TextView status=Glint.text(home,message,14,520,Glint.INK);
    status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    undo.addView(status,new LinearLayout.LayoutParams(0,-2,1));
    TextView button=Glint.text(home,"Undo",15,650,Glint.INK);
    button.setGravity(Gravity.CENTER);button.setMinWidth(dp(64));button.setMinHeight(dp(48));
    button.setContentDescription("Undo: "+message);button.setOnClickListener(v->applyUndo());
    undo.addView(button,new LinearLayout.LayoutParams(-2,-2));
    FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM);
    lp.leftMargin=lp.rightMargin=dp(18);lp.bottomMargin=home.bottomInset+home.dock.getHeight()+dp(12);
    home.root.addView(undo,lp);
    AccessibilityManager am=home.getSystemService(AccessibilityManager.class);
    int timeout=am.getRecommendedTimeoutMillis(6500,AccessibilityManager.FLAG_CONTENT_TEXT|AccessibilityManager.FLAG_CONTENT_CONTROLS);
    home.handler.postDelayed(expire,timeout);
  }
  void layoutChanged(){
    if(undo!=null){home.handler.removeCallbacks(checkEdit);home.handler.post(checkEdit);}
  }
  private boolean homeSnapshotMatches(){return after!=null&&after.equals(home.homeHistory.snapshot());}
  private void applyUndo(){
    boolean valid=homeSnapshotMatches()&&before.equals(home.homeHistory.stack("undo").optString(0));
    int page=sourcePage;dismissUndo();
    if(valid&&home.homeHistory.undo()){
      home.reloadArrangement(true);home.pager.go(Math.min(page,home.grids.size()-1),false);
      home.root.announceForAccessibility("Arrangement restored");
    }
  }
  void dismissUndo(){
    home.handler.removeCallbacks(expire);home.handler.removeCallbacks(checkEdit);
    if(undo!=null)home.root.removeView(undo);
    undo=null;before=null;after=null;
  }
  void carryHint(){
    if(hint!=null||home.prefs.getBoolean("learned_multi_carry",false))return;
    hint=Glint.text(home,"Keep holding. Tap another app with a second finger.",15,560,Glint.INK);
    hint.setGravity(Gravity.CENTER);hint.setPadding(dp(12),dp(8),dp(12),dp(8));
    hint.setBackground(Glint.glass(home,18,0xF1212227));hint.setElevation(dp(45));
    hint.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-1,-2,Gravity.TOP);
    lp.leftMargin=lp.rightMargin=dp(20);
    lp.topMargin=((FrameLayout.LayoutParams)home.editBar.getLayoutParams()).topMargin;
    home.root.addView(hint,lp);home.editBar.setVisibility(View.INVISIBLE);
    final TextView shown=hint;
    shown.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener(){
      public boolean onPreDraw(){
        shown.getViewTreeObserver().removeOnPreDrawListener(this);
        if(hint==shown)learned();
        return true;
      }
    });
  }
  void learned(){home.prefs.edit().putBoolean("learned_multi_carry",true).apply();}
  void hideHint(){
    if(hint==null)return;
    home.root.removeView(hint);hint=null;
    if(home.editingHome)home.editBar.setVisibility(View.VISIBLE);
  }
}
