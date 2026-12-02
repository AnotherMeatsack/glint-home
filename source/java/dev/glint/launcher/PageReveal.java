package dev.glint.launcher;

import android.view.View;

/** The same reveal vocabulary on the two sides of Home; page translation supplies direction. */
final class PageReveal {
  static final float POP_START=.6f;
  static final Response POP=new Response(Spring.EXPRESSIVE);
  static final Response FADE=new Response(Spring.STANDARD);

  static void card(View view,int order,float progress,boolean motion){
    float delay=Math.min(.3f,order*.04f);
    float q=Glint.clamp((progress-delay)/(1-delay),0,1);
    q=1-(1-q)*(1-q)*(1-q);
    float scale=motion?.94f+.06f*q:1;
    view.setAlpha(q);view.setScaleX(scale);view.setScaleY(scale);
  }

  /** Sample the Suggestions springs by swipe progress, so a held/reversed drag never runs ahead. */
  static final class Response {
    final double omega,decay,frequency,coefficient,duration,end;
    Response(float[] preset){
      omega=2*Math.PI/preset[0];decay=preset[1]*omega;
      frequency=omega*Math.sqrt(1-preset[1]*preset[1]);
      coefficient=decay/frequency;duration=preset[0]*1.4;
      end=sample(duration);
    }
    double sample(double seconds){return 1-Math.exp(-decay*seconds)*(Math.cos(frequency*seconds)+coefficient*Math.sin(frequency*seconds));}
    float afterMillis(long elapsed){return at((float)(elapsed/(1000*duration)));}
    float at(float progress){
      if(progress<=0)return 0;if(progress>=1)return 1;
      return (float)(sample(progress*duration)/end);
    }
  }
}
