package dev.glint.launcher;

import android.view.View;

/** Card reveal on Today. */
final class PageReveal {
  static final float POP_START=.6f;

  static void card(View view,int order,float progress,boolean motion){
    float delay=Math.min(.3f,order*.04f);
    float q=Glint.clamp((progress-delay)/(1-delay),0,1);
    q=1-(1-q)*(1-q)*(1-q);
    float scale=motion?.94f+.06f*q:1;
    view.setAlpha(q);view.setScaleX(scale);view.setScaleY(scale);
  }
}
