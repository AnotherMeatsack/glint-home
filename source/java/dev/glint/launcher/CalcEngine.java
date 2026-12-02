package dev.glint.launcher;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;
import java.text.DecimalFormatSymbols;
import java.util.ArrayDeque;
import java.util.ArrayList;

/**
 * The calculator's brain, after iPhone's Calculator: decimal arithmetic (BigDecimal, so 0.1 + 0.2 is 0.3), real
 * operator precedence over a token list (2 + 3 × 4 = 14), the display showing the running value as precedence allows
 * (after "2 + 3 ×" it shows 3, after "2 × 3 +" it shows 6), operator replacement, repeated equals, iPhone's percent,
 * ±, memory and the scientific functions. Pure Java (no Android types) so it can be tested on a desktop JVM.
 *
 * Internal binary operators: + - * / ^ (xʸ) y (yˣ) r (ʸ√x) l (logᵧ) E (EE).
 */
final class CalcEngine {
  /** iOS 18 shows a backspace key while typing; iOS 17 and earlier showed "C" (clear entry, keep the pending op). */
  static final boolean CLASSIC_C=false;
  static final MathContext MC=MathContext.DECIMAL128;
  interface Listener{void evaluated(String expression,String result,String plain);}

  static final int NUM=0,OP=1,LP=2,RP=3;
  static final class Tok{
    final int kind;final BigDecimal num;final char op;
    Tok(int kind,BigDecimal num,char op){this.kind=kind;this.num=num;this.op=op;}
  }

  final ArrayList<Tok> toks=new ArrayList<>();
  /** The number being typed: digits, an optional '.', an optional leading '-'. Null when not typing. */
  String entry;
  boolean error,evaluated,cleared;
  String shownExpression="";
  char lastOp;BigDecimal lastOperand;
  BigDecimal memory;
  boolean deg=true;
  int maxDigits=9;
  Listener listener;

  // ---------------------------------------------------------------------------------------------------------------
  // Keys

  void digit(int d){
    if(error)clearAll();
    if(evaluated){toks.clear();evaluated=false;}
    cleared=false;
    if(entry==null){startEntry(String.valueOf(d));return;}
    if(entry.equals("0")){entry=String.valueOf(d);return;}
    if(entry.equals("-0")){entry="-"+d;return;}
    if(digits(entry)>=maxDigits)return;
    entry+=d;
  }

  void dot(){
    if(error)clearAll();
    if(evaluated){toks.clear();evaluated=false;}
    cleared=false;
    if(entry==null){startEntry("0.");return;}
    if(entry.contains(".")||digits(entry)>=maxDigits)return;
    entry+=".";
  }

  private void startEntry(String s){
    Tok t=last();
    if(t!=null&&t.kind==NUM)toks.remove(toks.size()-1);
    else if(t!=null&&t.kind==RP)toks.add(new Tok(OP,null,'*'));
    entry=s;
  }

  void op(char o){
    if(error)return;
    BigDecimal shown=displayValueOrZero();boolean wasCleared=cleared;cleared=false;evaluated=false;
    if(entry!=null)commit();
    Tok t=last();
    if(t==null)toks.add(num(shown));
    else if(t.kind==OP){
      if(wasCleared)toks.add(num(BigDecimal.ZERO));
      else{toks.remove(toks.size()-1);if(last()==null||last().kind==LP)toks.add(num(BigDecimal.ZERO));}
    }
    else if(t.kind==LP)toks.add(num(BigDecimal.ZERO));
    toks.add(new Tok(OP,null,o));
    try{partial();}catch(ArithmeticException e){fail();}
  }

  void equals(){
    if(error)return;
    BigDecimal shown=displayValueOrZero();cleared=false;
    if(entry!=null)commit();
    String expression;BigDecimal result;
    try{
      if(!hasStructure()){
        if(toks.isEmpty())toks.add(num(BigDecimal.ZERO));
        if(lastOp==0||lastOperand==null){evaluated=true;shownExpression="";return;}
        BigDecimal a=toks.get(0).num;
        expression=fmt(a,16)+sym(lastOp)+fmt(lastOperand,16);
        result=apply(lastOp,a,lastOperand);
      }else{
        Tok t=last();
        if(t.kind==OP)toks.add(num(shown));
        else if(t.kind==LP)toks.add(num(BigDecimal.ZERO));
        for(int open=openCount();open>0;open--)toks.add(new Tok(RP,null,')'));
        lastOp=0;lastOperand=null;
        for(int i=toks.size()-2;i>=0;i--){
          Tok k=toks.get(i);
          if(k.kind==OP){Tok n=toks.get(i+1);if(n.kind==NUM){lastOp=k.op;lastOperand=n.num;}break;}
        }
        expression=expression(toks,null);
        result=eval(toks,false);
      }
    }catch(ArithmeticException e){shownExpression=expression(toks,null);fail();return;}
    result=clean(result);
    toks.clear();toks.add(num(result));evaluated=true;shownExpression=expression;
    if(listener!=null)listener.evaluated(expression,fmt(result,16),result.toPlainString());
  }

  /** AC, or (with CLASSIC_C) C. */
  void clearKey(){
    if(CLASSIC_C&&!error&&entry!=null&&!zeroEntry()){entry=null;cleared=true;return;}
    clearAll();
  }
  void clearAll(){toks.clear();entry=null;error=false;evaluated=false;cleared=false;lastOp=0;lastOperand=null;shownExpression="";}

  /** Swipe on the display, or the backspace key. Returns false when there was nothing to delete. */
  boolean backspace(){
    if(error){clearAll();return true;}
    if(entry==null){
      Tok t=last();
      if(t==null||t.kind!=NUM)return false;
      String plain=t.num.stripTrailingZeros().toPlainString();
      if(plain.equals("0")||digits(plain)>maxDigits)return false;
      toks.remove(toks.size()-1);evaluated=false;entry=plain;
    }
    cleared=false;
    if(zeroEntry())return false;
    entry=entry.substring(0,entry.length()-1);
    if(entry.isEmpty()||entry.equals("-"))entry="0";
    return true;
  }
  boolean canBackspace(){return !error&&entry!=null&&!zeroEntry();}
  String clearLabel(){if(CLASSIC_C)return entry!=null&&!zeroEntry()&&!error?"C":"AC";return canBackspace()?"⌫":"AC";}
  private boolean zeroEntry(){return entry!=null&&(entry.equals("0")||entry.equals("-0"));}

  void negate(){
    if(error)return;
    if(entry!=null){entry=entry.startsWith("-")?entry.substring(1):"-"+entry;cleared=false;return;}
    Tok t=last();
    if(!cleared&&t!=null&&t.kind==NUM){toks.set(toks.size()-1,num(t.num.negate()));return;}
    if(!cleared&&t!=null&&t.kind==RP){BigDecimal x=takeOperand();toks.add(num(x.negate()));return;}
    cleared=false;
    if(t==null){entry="-0";return;}
    entry="-0";
  }

  /** iPhone's %: with + or − pending it is that share of the left side (50 + 10% = 55), otherwise ÷ 100. */
  void percent(){
    if(error)return;
    BigDecimal b=takeOperand();cleared=false;
    Tok prev=last();BigDecimal r;
    try{
      if(prev!=null&&prev.kind==OP&&(prev.op=='+'||prev.op=='-')){
        int start=0,depth=0;
        for(int i=toks.size()-2;i>=0;i--){Tok k=toks.get(i);if(k.kind==RP)depth++;else if(k.kind==LP){if(depth==0){start=i+1;break;}depth--;}}
        BigDecimal a=eval(new ArrayList<>(toks.subList(start,toks.size()-1)),false);
        r=a.multiply(b,MC).divide(BigDecimal.valueOf(100),MC);
      }else r=b.divide(BigDecimal.valueOf(100),MC);
    }catch(ArithmeticException e){fail();return;}
    toks.add(num(clean(r)));
  }

  void open(){
    if(error)clearAll();
    if(evaluated){toks.clear();evaluated=false;}
    cleared=false;
    if(entry!=null){commit();toks.add(new Tok(OP,null,'*'));}
    else{Tok t=last();if(t!=null&&(t.kind==NUM||t.kind==RP))toks.add(new Tok(OP,null,'*'));}
    toks.add(new Tok(LP,null,'('));
  }

  void close(){
    if(error||openCount()==0)return;
    BigDecimal shown=displayValueOrZero();cleared=false;
    if(entry!=null)commit();
    Tok t=last();
    if(t.kind==LP)toks.add(num(BigDecimal.ZERO));
    else if(t.kind==OP)toks.add(num(shown));
    toks.add(new Tok(RP,null,')'));
    try{partial();}catch(ArithmeticException e){fail();}
  }

  /** Puts a value in as the current operand (π, e, Rand, mr, a history pick or a paste). */
  void setOperand(BigDecimal v){
    if(error)clearAll();
    if(evaluated){toks.clear();evaluated=false;}
    cleared=false;entry=null;
    Tok t=last();
    if(t!=null&&t.kind==NUM)toks.remove(toks.size()-1);
    else if(t!=null&&t.kind==RP)toks.add(new Tok(OP,null,'*'));
    toks.add(num(v));
  }

  void constant(String name){
    switch(name){
      case "pi":setOperand(new BigDecimal("3.141592653589793238462643383279503"));break;
      case "e":setOperand(new BigDecimal("2.718281828459045235360287471352662"));break;
      default:setOperand(round15(Math.random()));
    }
  }

  void memoryKey(String k){
    if(error&&!k.equals("mc"))return;
    switch(k){
      case "mc":memory=null;return;
      case "mr":if(memory!=null)setOperand(memory);return;
    }
    BigDecimal v=displayValueOrZero();
    if(memory==null)memory=BigDecimal.ZERO;
    memory=k.equals("m+")?memory.add(v,MC):memory.subtract(v,MC);
    if(entry!=null)commit();
  }

  /** One-operand functions apply to the number on the display. */
  void unary(String fn){
    if(error)return;
    BigDecimal x=takeOperand();cleared=false;
    try{toks.add(num(clean(function(fn,x))));}catch(ArithmeticException e){fail();}
  }

  // ---------------------------------------------------------------------------------------------------------------
  // What is shown

  String display(){
    if(error)return "Error";
    if(cleared)return "0";
    if(entry!=null)return formatEntry(entry);
    Tok t=last();
    if(t==null||t.kind==LP)return "0";
    if(t.kind==NUM)return fmt(t.num,maxDigits);
    try{return fmt(partial(),maxDigits);}catch(ArithmeticException e){return "Error";}
  }

  /** The value on the display, for copying and for functions. */
  BigDecimal displayValueOrZero(){
    if(error||cleared)return BigDecimal.ZERO;
    if(entry!=null)return parse(entry);
    Tok t=last();
    if(t==null||t.kind==LP)return BigDecimal.ZERO;
    if(t.kind==NUM)return t.num;
    try{return partial();}catch(ArithmeticException e){return BigDecimal.ZERO;}
  }

  /** The smaller expression line above the number ("12×3+4"); empty when it would only repeat the number. */
  String expression(){
    if(evaluated||error)return shownExpression;
    if(!hasStructure())return "";
    return expression(toks,entry);
  }

  /** The operator key to show selected (inverted), or 0. */
  char highlighted(){
    if(error||entry!=null)return 0;
    Tok t=last();
    return t!=null&&t.kind==OP?t.op:0;
  }

  String snapshot(){if(error)return "";return displayValueOrZero().toPlainString();}
  void restore(String s){
    clearAll();
    if(s==null||s.isEmpty())return;
    try{BigDecimal v=new BigDecimal(s);if(v.signum()!=0){toks.add(num(v));evaluated=true;}}catch(Exception ignored){}
  }

  // ---------------------------------------------------------------------------------------------------------------
  // Internals

  private Tok last(){return toks.isEmpty()?null:toks.get(toks.size()-1);}
  private static Tok num(BigDecimal v){return new Tok(NUM,v,'0');}
  private void commit(){toks.add(num(parse(entry)));entry=null;}
  private void fail(){error=true;entry=null;toks.clear();evaluated=false;cleared=false;}
  private boolean hasStructure(){for(Tok t:toks)if(t.kind!=NUM)return true;return false;}
  int openCount(){int n=0;for(Tok t:toks){if(t.kind==LP)n++;else if(t.kind==RP)n--;}return Math.max(0,n);}
  static int digits(String s){int n=0;for(int i=0;i<s.length();i++)if(Character.isDigit(s.charAt(i)))n++;return n;}
  static BigDecimal parse(String s){
    if(s==null||s.isEmpty()||s.equals("-"))return BigDecimal.ZERO;
    if(s.endsWith("."))s=s.substring(0,s.length()-1);
    try{return new BigDecimal(s);}catch(NumberFormatException e){return BigDecimal.ZERO;}
  }

  /** Removes and returns the operand a function should act on. */
  private BigDecimal takeOperand(){
    if(cleared)return BigDecimal.ZERO;
    if(evaluated){BigDecimal x=toks.get(0).num;toks.clear();evaluated=false;return x;}
    if(entry!=null){BigDecimal x=parse(entry);entry=null;return x;}
    Tok t=last();
    if(t==null||t.kind==LP)return BigDecimal.ZERO;
    if(t.kind==NUM){toks.remove(toks.size()-1);return t.num;}
    if(t.kind==RP){
      int depth=0,start=0;
      for(int i=toks.size()-1;i>=0;i--){Tok k=toks.get(i);if(k.kind==RP)depth++;else if(k.kind==LP){depth--;if(depth==0){start=i;break;}}}
      ArrayList<Tok> group=new ArrayList<>(toks.subList(start,toks.size()));
      BigDecimal v;try{v=eval(group,false);}catch(ArithmeticException e){v=BigDecimal.ZERO;}
      while(toks.size()>start)toks.remove(toks.size()-1);
      return v;
    }
    try{return partial();}catch(ArithmeticException e){return BigDecimal.ZERO;}
  }

  BigDecimal partial(){return eval(toks,true);}

  static int prec(char o){switch(o){case '+':case '-':return 1;case '*':case '/':return 2;case 'E':return 4;default:return 3;}}
  static boolean rightAssoc(char o){return o=='^'||o=='y';}

  /**
   * Shunting-yard evaluation. Partial mode stops after the last token and returns what precedence has resolved so
   * far: the value the display shows while an expression is unfinished.
   */
  static BigDecimal eval(java.util.List<Tok> list,boolean partial){
    ArrayDeque<BigDecimal> vals=new ArrayDeque<>();ArrayDeque<Character> ops=new ArrayDeque<>();
    for(Tok t:list){
      switch(t.kind){
        case NUM:vals.push(t.num);break;
        case LP:ops.push('(');break;
        case RP:while(!ops.isEmpty()&&ops.peek()!='(')reduce(vals,ops);if(!ops.isEmpty())ops.pop();break;
        default:
          while(!ops.isEmpty()&&ops.peek()!='('&&(prec(ops.peek())>prec(t.op)||prec(ops.peek())==prec(t.op)&&!rightAssoc(t.op)))reduce(vals,ops);
          ops.push(t.op);
      }
    }
    if(!list.isEmpty()&&list.get(list.size()-1).kind==LP&&partial)return BigDecimal.ZERO;
    if(partial)return vals.isEmpty()?BigDecimal.ZERO:vals.peek();
    while(!ops.isEmpty()){if(ops.peek()=='(')ops.pop();else reduce(vals,ops);}
    return vals.isEmpty()?BigDecimal.ZERO:vals.peek();
  }
  private static void reduce(ArrayDeque<BigDecimal> vals,ArrayDeque<Character> ops){
    char o=ops.pop();
    if(vals.size()<2)return;
    BigDecimal b=vals.pop(),a=vals.pop();
    vals.push(apply(o,a,b));
  }

  static BigDecimal apply(char o,BigDecimal a,BigDecimal b){
    switch(o){
      case '+':return a.add(b,MC);
      case '-':return a.subtract(b,MC);
      case '*':return a.multiply(b,MC);
      case '/':if(b.signum()==0)throw new ArithmeticException("divide by zero");return a.divide(b,MC);
      case '^':return pow(a,b);
      case 'y':return pow(b,a);
      case 'r':return root(a,b);
      case 'l':{if(a.signum()<=0||b.signum()<=0||b.compareTo(BigDecimal.ONE)==0)throw new ArithmeticException();return round15(Math.log(a.doubleValue())/Math.log(b.doubleValue()));}
      case 'E':{
        if(isInt(b)&&b.abs().compareTo(BigDecimal.valueOf(9999))<=0)return a.scaleByPowerOfTen(b.intValueExact());
        return a.multiply(pow(BigDecimal.TEN,b),MC);
      }
    }
    throw new ArithmeticException("op");
  }

  static boolean isInt(BigDecimal v){return v.signum()==0||v.stripTrailingZeros().scale()<=0;}

  static BigDecimal pow(BigDecimal a,BigDecimal b){
    if(isInt(b)&&b.abs().compareTo(BigDecimal.valueOf(99999))<=0){
      int n=b.intValueExact();
      if(a.signum()==0&&n<0)throw new ArithmeticException();
      if(n==0)return BigDecimal.ONE;
      BigDecimal r=a.pow(n,MC);
      checkRange(r);return r;
    }
    double r=Math.pow(a.doubleValue(),b.doubleValue());
    return round15(r);
  }

  /** The b-th root of a. Odd roots of negative numbers are real. */
  static BigDecimal root(BigDecimal a,BigDecimal b){
    if(b.signum()==0)throw new ArithmeticException();
    if(b.compareTo(BigDecimal.valueOf(2))==0)return sqrt(a);
    double x=a.doubleValue(),n=b.doubleValue();
    if(x<0){
      if(isInt(b)&&b.toBigInteger().testBit(0))return round15(-Math.pow(-x,1/n));
      throw new ArithmeticException();
    }
    if(n==3)return round15(Math.cbrt(x));
    return round15(Math.pow(x,1/n));
  }

  static BigDecimal sqrt(BigDecimal a){
    if(a.signum()<0)throw new ArithmeticException();
    if(a.signum()==0)return BigDecimal.ZERO;
    double g=Math.sqrt(a.doubleValue());
    BigDecimal x=Double.isInfinite(g)||g==0?a.divide(BigDecimal.valueOf(2),MC):new BigDecimal(g);
    BigDecimal two=BigDecimal.valueOf(2);
    for(int i=0;i<12;i++)x=x.add(a.divide(x,MC),MC).divide(two,MC);
    return x.round(new MathContext(33)).stripTrailingZeros();
  }

  static void checkRange(BigDecimal r){
    if(r.signum()!=0){int e=r.precision()-r.scale()-1;if(e>9999||e<-9999)throw new ArithmeticException("range");}
  }

  /** Floating-point results are trusted to 15 significant digits, which removes binary noise (cos 60° = 0.5). */
  static BigDecimal round15(double d){
    if(Double.isNaN(d)||Double.isInfinite(d))throw new ArithmeticException();
    if(d==0)return BigDecimal.ZERO;
    return new BigDecimal(d).round(new MathContext(15,RoundingMode.HALF_EVEN)).stripTrailingZeros();
  }

  /** Tidies a result: trims to 34 digits, drops trailing zeros and the sign of zero. */
  static BigDecimal clean(BigDecimal v){
    if(v.signum()==0)return BigDecimal.ZERO;
    checkRange(v);
    return v.round(MC).stripTrailingZeros();
  }

  BigDecimal function(String fn,BigDecimal x){
    double d=x.doubleValue();
    switch(fn){
      case "x2":return x.multiply(x,MC);
      case "x3":return x.pow(3,MC);
      case "inv":if(x.signum()==0)throw new ArithmeticException();return BigDecimal.ONE.divide(x,MC);
      case "sqrt":return sqrt(x);
      case "cbrt":return round15(Math.cbrt(d));
      case "ex":return round15(Math.exp(d));
      case "10x":return pow(BigDecimal.TEN,x);
      case "2x":return pow(BigDecimal.valueOf(2),x);
      case "ln":if(x.signum()<=0)throw new ArithmeticException();return round15(Math.log(d));
      case "log10":{
        if(x.signum()<=0)throw new ArithmeticException();
        BigDecimal s=x.stripTrailingZeros();
        if(s.unscaledValue().equals(BigInteger.ONE))return BigDecimal.valueOf(-s.scale());
        return round15(Math.log10(d));
      }
      case "log2":if(x.signum()<=0)throw new ArithmeticException();return round15(Math.log(d)/Math.log(2));
      case "fact":return factorial(x);
      case "sin":case "cos":case "tan":return trig(fn,x);
      case "asin":if(Math.abs(d)>1)throw new ArithmeticException();return angleOut(Math.asin(d));
      case "acos":if(Math.abs(d)>1)throw new ArithmeticException();return angleOut(Math.acos(d));
      case "atan":return angleOut(Math.atan(d));
      case "sinh":return round15(Math.sinh(d));
      case "cosh":return round15(Math.cosh(d));
      case "tanh":return round15(Math.tanh(d));
      case "asinh":return round15(Math.log(d+Math.sqrt(d*d+1)));
      case "acosh":if(d<1)throw new ArithmeticException();return round15(Math.log(d+Math.sqrt(d*d-1)));
      case "atanh":if(Math.abs(d)>=1)throw new ArithmeticException();return round15(0.5*Math.log((1+d)/(1-d)));
    }
    throw new ArithmeticException("fn");
  }

  private BigDecimal angleOut(double rad){return round15(deg?Math.toDegrees(rad):rad);}

  private BigDecimal trig(String fn,BigDecimal x){
    double r;
    if(deg){
      // Exact answers at the angles people actually type.
      BigDecimal a=x.remainder(BigDecimal.valueOf(360));if(a.signum()<0)a=a.add(BigDecimal.valueOf(360));
      if(isInt(a)){
        int k=a.intValue();
        switch(fn){
          case "sin":if(k%180==0)return BigDecimal.ZERO;if(k==90)return BigDecimal.ONE;if(k==270)return BigDecimal.ONE.negate();break;
          case "cos":if(k%180==90)return BigDecimal.ZERO;if(k==0)return BigDecimal.ONE;if(k==180)return BigDecimal.ONE.negate();break;
          default:if(k%180==0)return BigDecimal.ZERO;if(k%180==90)throw new ArithmeticException();if(k%180==45)return BigDecimal.ONE;if(k%180==135)return BigDecimal.ONE.negate();
        }
      }
      r=Math.toRadians(a.doubleValue());
    }else r=x.doubleValue();
    double v=fn.equals("sin")?Math.sin(r):fn.equals("cos")?Math.cos(r):Math.tan(r);
    if(Math.abs(v)<1e-15)return BigDecimal.ZERO;
    return round15(v);
  }

  static BigDecimal factorial(BigDecimal x){
    if(isInt(x)){
      if(x.signum()<0)throw new ArithmeticException();
      int n=x.intValueExact();
      if(n>3000)throw new ArithmeticException();
      BigInteger f=BigInteger.ONE;for(int i=2;i<=n;i++)f=f.multiply(BigInteger.valueOf(i));
      return new BigDecimal(f).round(MC);
    }
    return round15(gamma(x.doubleValue()+1));
  }

  /** Lanczos approximation, with reflection for negative arguments. */
  static double gamma(double z){
    if(z<0.5)return Math.PI/(Math.sin(Math.PI*z)*gamma(1-z));
    double[] g={0.99999999999980993,676.5203681218851,-1259.1392167224028,771.32342877765313,-176.61502916214059,12.507343278686905,-0.13857109526572012,9.9843695780195716e-6,1.5056327351493116e-7};
    z-=1;double a=g[0];double t=z+7.5;
    for(int i=1;i<9;i++)a+=g[i]/(z+i);
    return Math.sqrt(2*Math.PI)*Math.pow(t,z+0.5)*Math.exp(-t)*a;
  }

  // ---------------------------------------------------------------------------------------------------------------
  // Formatting

  static char group(){return DecimalFormatSymbols.getInstance().getGroupingSeparator();}
  static char point(){return DecimalFormatSymbols.getInstance().getDecimalSeparator();}

  /** Plain while it fits in maxSig digits, otherwise scientific like "1.23457e10". Grouped integer digits. */
  static String fmt(BigDecimal v,int maxSig){
    if(v.signum()==0)return "0";
    BigDecimal r=v.round(new MathContext(maxSig,RoundingMode.HALF_UP)).stripTrailingZeros();
    int exp=r.precision()-r.scale()-1;
    if(exp>=maxSig)return sci(v,maxSig);
    if(exp>=0)return grouped(r.toPlainString());
    BigDecimal p=v.setScale(maxSig,RoundingMode.HALF_UP).stripTrailingZeros();
    if(p.signum()==0||p.precision()<Math.min(3,r.precision()))return sci(v,maxSig);
    return grouped(p.toPlainString());
  }
  static String sci(BigDecimal v,int maxSig){
    int exp=v.precision()-v.scale()-1;
    int mant=Math.max(1,maxSig-1-String.valueOf(exp).length());
    BigDecimal r=v.round(new MathContext(mant,RoundingMode.HALF_UP));
    int e=r.precision()-r.scale()-1;
    BigDecimal m=r.movePointLeft(e).stripTrailingZeros();
    String ms=m.toPlainString().replace('.',point());
    return ms+"e"+e;
  }
  static String grouped(String plain){
    boolean neg=plain.startsWith("-");if(neg)plain=plain.substring(1);
    int dotAt=plain.indexOf('.');
    String ip=dotAt<0?plain:plain.substring(0,dotAt),fp=dotAt<0?null:plain.substring(dotAt+1);
    StringBuilder b=new StringBuilder();char g=group();
    for(int i=0;i<ip.length();i++){if(i>0&&(ip.length()-i)%3==0)b.append(g);b.append(ip.charAt(i));}
    if(fp!=null)b.append(point()).append(fp);
    return (neg?"-":"")+b;
  }
  static String formatEntry(String e){return grouped(e);}

  static String sym(char o){
    switch(o){case '+':return "+";case '-':return "−";case '*':return "×";case '/':return "÷";case '^':return "^";case 'y':return " yˣ ";case 'r':return " ʸ√ ";case 'l':return " logᵧ ";case 'E':return "E";}
    return String.valueOf(o);
  }

  static String expression(java.util.List<Tok> list,String entry){
    StringBuilder b=new StringBuilder();
    for(Tok t:list){
      switch(t.kind){
        case NUM:b.append(fmt(t.num,16));break;
        case LP:b.append('(');break;
        case RP:b.append(')');break;
        default:b.append(sym(t.op));
      }
    }
    if(entry!=null)b.append(formatEntry(entry));
    return b.toString();
  }
}
