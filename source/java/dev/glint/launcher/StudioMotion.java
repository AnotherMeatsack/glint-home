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
 static void press(View v,float depth){
  final class Touch implements View.OnTouchListener,View.OnAttachStateChangeListener {
   Spring scale;
   boolean tracking;
   int slop;
   @Override public boolean onTouch(View view,MotionEvent event){
    switch(event.getActionMasked()){
     case MotionEvent.ACTION_DOWN:
      if(!enabled(view.getContext())||!view.isEnabled())break;
      if(scale==null)view.addOnAttachStateChangeListener(this);
      scale=Spring.on(view,Spring.SCALE);
      tracking=true;
      slop=ViewConfiguration.get(view.getContext()).getScaledTouchSlop();
      scale.tune(Spring.PRESS).to(depth);
      break;
     case MotionEvent.ACTION_MOVE:
      if(event.getX()<-slop||event.getY()<-slop||event.getX()>view.getWidth()+slop||event.getY()>view.getHeight()+slop)release(false);
      break;
     case MotionEvent.ACTION_UP:release(true);break;
     case MotionEvent.ACTION_CANCEL:release(false);break;
    }
    return false;
   }
   void release(boolean tap){
    if(!tracking)return;
    tracking=false;
    // A short tap can finish between refreshes. Give it a small, bounded first frame.
    float imprint=1f-Math.min(.024f,Math.max(0f,(1f-depth)*.35f));
    if(tap&&scale.value>imprint&&scale.target==depth&&enabled(v.getContext()))scale.snapQuiet(imprint);
    scale.tune(tap?Spring.RELEASE:Spring.SNAPPY).to(1f);
   }
   @Override public void onViewAttachedToWindow(View view){}
   @Override public void onViewDetachedFromWindow(View view){
    if(scale!=null&&(tracking||scale.running&&scale.target==1f))scale.snapQuiet(1f);
    tracking=false;
   }
  }
  v.setOnTouchListener(new Touch());
 }
 // Toolbar ink has a short attack and a slightly longer return. Keep its motion separate
 // from navigation and layout animators. A cancellation never generates a tap.
 private static final float[] DIM={.15f,1f}, BRIGHTEN={.26f,1f};
 static void pressFade(View v,float disabledAlpha){
  final class Feedback implements View.OnTouchListener,View.OnAttachStateChangeListener {
   Spring ink;
   boolean tracking;
   int slop;
   @Override public boolean onTouch(View view,MotionEvent event){
    switch(event.getActionMasked()){
     case MotionEvent.ACTION_DOWN:
      tracking=true;
      slop=ViewConfiguration.get(view.getContext()).getScaledTouchSlop();
      if(ink==null){
       ink=new Spring(view,view.getAlpha(),value->view.setAlpha(view.isEnabled()?value:disabledAlpha),.002f);
       view.addOnAttachStateChangeListener(this);
      }
      if(!ink.running)ink.value=view.getAlpha();
      ink.tune(DIM).to(.56f);
      break;
     case MotionEvent.ACTION_MOVE:
      if(event.getX()<-slop||event.getY()<-slop||event.getX()>view.getWidth()+slop||event.getY()>view.getHeight()+slop)release(false);
      break;
     case MotionEvent.ACTION_UP:release(true);break;
     case MotionEvent.ACTION_CANCEL:release(false);break;
    }
    return false;
   }
   void release(boolean tap){
    if(!tracking)return;
    tracking=false;
    // A very fast tap can finish before the first frame of the press.
    if(tap&&ink.value>.9f&&enabled(v.getContext()))ink.snapQuiet(.9f);
    ink.tune(BRIGHTEN).to(1f);
   }
   @Override public void onViewAttachedToWindow(View view){}
   @Override public void onViewDetachedFromWindow(View view){
    if(tracking||ink.running)ink.snapQuiet(1f);
    tracking=false;
   }
  }
  v.setOnTouchListener(new Feedback());
 }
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
