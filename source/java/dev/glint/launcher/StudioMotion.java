package dev.glint.launcher;
import android.animation.ValueAnimator;
import android.content.Context;
import android.os.PowerManager;
import android.view.*;
/** Shared motion policy. Honours Android animation settings, battery saver and the Reduced Motion switch. */
final class StudioMotion {
 static final String HOME_LAUNCH="dev.glint.launcher.HOME_LAUNCH";
 /**
  * Essential motion: app open and close, springs, pages, sheets. Off only for Reduce Motion or animations switched off in
  * Developer options, so battery saver keeps Graceful grow and Reveal from icon graceful.
  */
 static boolean enabled(Context c){if(c==null)return ValueAnimator.areAnimatorsEnabled();return ValueAnimator.areAnimatorsEnabled()&&!c.getSharedPreferences("appearance",0).getBoolean("reduce_motion",false);}
 /** Ambient motion as well (tilt light, weather particles, the finger drop, blur): battery saver drops these. */
 static boolean rich(Context c){if(!enabled(c))return false;PowerManager pm=c.getSystemService(PowerManager.class);return pm==null||!pm.isPowerSaveMode();}
 static void press(View v){press(v,0.96f);}
 /** Pressed things sink immediately and spring back with a touch of life when released. */
 static void press(View v,float depth){v.setOnTouchListener((view,event)->{if(!enabled(view.getContext()))return false;switch(event.getActionMasked()){case MotionEvent.ACTION_DOWN:Spring.on(view,Spring.SCALE).tune(Spring.PRESS).to(depth);break;case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:Spring.on(view,Spring.SCALE).tune(Spring.RELEASE).to(1);break;}return false;});}
 static void enter(View v,int direction){
  v.animate().cancel();v.setTranslationX(0);v.setTranslationY(0);
  if(!enabled(v.getContext())){v.setAlpha(1);return;}
  v.setAlpha(0);v.setTranslationY(Glint.dp(v.getContext(),8));Spring.to(v,Spring.ALPHA,1,Spring.SNAPPY);Spring.to(v,Spring.Y,0,Spring.SNAPPY);
 }
 static android.os.Bundle launchOptions(android.app.Activity a){return android.app.ActivityOptions.makeCustomAnimation(a,0,0).toBundle();}
 static void activity(android.app.Activity a){
  // Home supplies the opening window animation. Avoid a second entrance at the handoff.
  boolean fromHome=a.getIntent()!=null&&a.getIntent().getBooleanExtra(HOME_LAUNCH,false);
  boolean animate=enabled(a)&&(!fromHome||!"none".equals(a.getSharedPreferences("appearance",0).getString("launch_style","scale")));
  a.getWindow().setWindowAnimations(animate?R.style.GlintAppWindowAnimations:0);
  if(android.os.Build.VERSION.SDK_INT<34){
   if(!fromHome)a.overridePendingTransition(animate?R.anim.app_open:0,animate?R.anim.app_hold:0);
   return;
  }
  if(!fromHome)a.overrideActivityTransition(android.app.Activity.OVERRIDE_TRANSITION_OPEN,animate?R.anim.app_open:0,animate?R.anim.app_hold:0);
  a.overrideActivityTransition(android.app.Activity.OVERRIDE_TRANSITION_CLOSE,animate?R.anim.app_return:0,animate?R.anim.app_close:0);
 }
 static void insets(View root,int horizontal,int top,int bottom){float density=root.getResources().getDisplayMetrics().density;root.setPadding(Math.round(horizontal*density),Math.round(top*density),Math.round(horizontal*density),Math.round(bottom*density));root.setOnApplyWindowInsetsListener((v,insets)->{android.graphics.Insets safe=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());v.setPadding(Math.round(horizontal*density)+safe.left,Math.round(top*density)+safe.top,Math.round(horizontal*density)+safe.right,Math.round(bottom*density)+safe.bottom);return insets;});root.requestApplyInsets();}
}
