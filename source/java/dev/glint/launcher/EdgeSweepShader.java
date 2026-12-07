package dev.glint.launcher;

import android.content.Context;
import android.graphics.*;
import java.io.*;
import java.nio.charset.StandardCharsets;

/** Shades only four narrow edge strips. The centre does no GPU work. Android 13+. */
final class EdgeSweepShader {
  // Compiled once per process and shared by every play (each play used to compile it again on the main thread).
  // A play sets its own fixed uniforms again only when another play used the program in between.
  private static String source;private static RuntimeShader program;private static EdgeSweepShader owner;
  final RuntimeShader shader;
  final Paint paint=new Paint();
  final float[] left=new float[2],right=new float[2],middle=new float[2],camera=new float[2];
  final float width,height,band;
  private final float inset,dp,origin,strength;private final float[] corners;private final int accent,hot;
  EdgeSweepShader(Context context,int w,int h,float inset,float dp,float[] corners,float start,PathMeasure path,int accent,int hot,float strength) throws IOException {
    if(source==null)try(BufferedReader reader=new BufferedReader(new InputStreamReader(context.getAssets().open("edge_sweep.agsl"),StandardCharsets.UTF_8))){
      StringBuilder code=new StringBuilder();String line;while((line=reader.readLine())!=null)code.append(line).append('\n');source=code.toString();
    }
    if(program==null){long t0=System.nanoTime();program=new RuntimeShader(source);LiquidGlass.perfCompile("edge-sweep",t0);}
    shader=program;paint.setShader(shader);
    width=w;height=h;float largest=Math.max(Math.max(corners[0],corners[1]),Math.max(corners[2],corners[3]));
    band=Math.min(Math.min(w,h)/2f,(float)Math.ceil(Math.max(44*dp,largest+27*dp)));
    this.inset=inset;this.dp=dp;this.corners=corners.clone();this.origin=w/2f-inset-corners[0]+start;this.strength=strength;this.accent=accent;this.hot=hot;
    path.getPosTan(start,camera,null);path.getPosTan((start+path.getLength()/2f)%path.getLength(),middle,null);
    fixed();
  }
  private void fixed(){
    shader.setFloatUniform("size",width,height);shader.setFloatUniform("inset",inset);shader.setFloatUniform("dp",dp);
    shader.setFloatUniform("corners",corners);shader.setFloatUniform("origin",origin);
    shader.setFloatUniform("strength",strength);shader.setColorUniform("accent",accent);shader.setColorUniform("hot",hot);
    shader.setFloatUniform("camera",camera);shader.setFloatUniform("meeting",middle);
    owner=this;
  }
  void draw(Canvas canvas,EdgeGlow glow,float ms){
    if(owner!=this)fixed();
    float u=Math.min(1,ms/EdgeGlow.SWEEP),distance=glow.travel.getInterpolation(u)*glow.len/2f;
    float fade=ms<=EdgeGlow.SWEEP?1:1-EdgeGlow.ease((ms-EdgeGlow.SWEEP)/(EdgeGlow.TOTAL-EdgeGlow.SWEEP));
    float tail=(glow.len*.07f+.34f*distance)*fade;
    glow.pm.getPosTan(glow.mod(glow.start-distance),left,null);glow.pm.getPosTan(glow.mod(glow.start+distance),right,null);
    shader.setFloatUniform("heads",left[0],left[1],right[0],right[1]);
    shader.setFloatUniform("phase",distance,tail,fade,u);
    float kick=Math.max(0,1-ms/320f),meet=EdgeGlow.ease((u-.82f)/.18f);
    shader.setFloatUniform("blooms",(30-20*kick)*glow.dp,.6f*kick*glow.intensity,(10+13*meet)*glow.dp,meet*fade*glow.intensity*.8f);
    canvas.drawRect(0,0,width,band,paint);canvas.drawRect(0,height-band,width,height,paint);
    canvas.drawRect(0,band,band,height-band,paint);canvas.drawRect(width-band,band,width,height-band,paint);
  }
}
