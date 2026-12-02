package dev.glint.launcher;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.interfaces.ECPublicKey;
import java.security.spec.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;

/**
 * GlintLink v1 on the phone: the Bluetooth protocol between Glint and Glint for Apple Watch (watch/PROTOCOL.md).
 * Pairing is numeric comparison with a commitment (the owner checks a 6-digit code on both screens); every
 * connection derives fresh AES-256-GCM keys; records carry strictly increasing counters, so replays are dropped.
 * The Swift side (watch/GlintLink) produces the vectors that this class's tests must match byte for byte. Pure Java.
 */
final class WatchCrypto {
  private WatchCrypto(){}

  static final String SERVICE="D6647732-224D-4FAC-804B-3C91197E3CAE",INFO="3F63A98E-43A2-436B-B072-0AA018F42333",
    RX="3D1AE511-B34B-400C-A484-22D2025BB73C",TX="AC918C4C-D978-493D-BA29-BB28EA95EF17",ALERT="11E9CF8F-4083-4EB4-B65B-192F6CA24102";
  static final int MAX_RECORD=256*1024;
  static final SecureRandom RANDOM=new SecureRandom();

  // ---------------- Framing ----------------

  static List<byte[]> frame(byte[] record,int chunk){
    List<byte[]> out=new ArrayList<>();
    int room=chunk-5,first=Math.min(room,record.length);
    byte[] f=new byte[5+first];f[0]=1;u32(record.length,f,1);System.arraycopy(record,0,f,5,first);out.add(f);
    for(int i=first;i<record.length;){int n=Math.min(chunk-1,record.length-i);byte[] c=new byte[1+n];System.arraycopy(record,i,c,1,n);out.add(c);i+=n;}
    return out;
  }
  static final class Reassembler {
    ByteArrayOutputStream buf=new ByteArrayOutputStream();int expected=-1;
    /** Returns a complete record, or null if more chunks are needed. */
    byte[] push(byte[] chunk){
      if(chunk==null||chunk.length==0)throw new IllegalArgumentException("empty");
      if(chunk[0]==1){
        if(chunk.length<5)throw new IllegalArgumentException("short");
        long n=((chunk[1]&0xFFL)<<24)|((chunk[2]&0xFF)<<16)|((chunk[3]&0xFF)<<8)|(chunk[4]&0xFF);
        if(n>MAX_RECORD)throw new IllegalArgumentException("too large");
        expected=(int)n;buf.reset();buf.write(chunk,5,chunk.length-5);
      }else if(chunk[0]==0){
        if(expected<0)throw new IllegalArgumentException("no start");
        buf.write(chunk,1,chunk.length-1);
      }else throw new IllegalArgumentException("flag");
      if(buf.size()>expected){expected=-1;buf.reset();throw new IllegalArgumentException("overrun");}
      if(buf.size()==expected){byte[] r=buf.toByteArray();expected=-1;buf.reset();return r;}
      return null;
    }
  }

  // ---------------- Primitives ----------------

  static void u32(long v,byte[] b,int at){b[at]=(byte)(v>>>24);b[at+1]=(byte)(v>>>16);b[at+2]=(byte)(v>>>8);b[at+3]=(byte)v;}
  static byte[] cat(byte[]... parts){int n=0;for(byte[] p:parts)n+=p.length;byte[] o=new byte[n];int i=0;for(byte[] p:parts){System.arraycopy(p,0,o,i,p.length);i+=p.length;}return o;}
  static byte[] utf8(String s){return s.getBytes(StandardCharsets.UTF_8);}
  static byte[] sha256(byte[] d){try{return MessageDigest.getInstance("SHA-256").digest(d);}catch(Exception e){throw new IllegalStateException(e);}}
  static byte[] hmac(byte[] key,byte[]... parts){
    try{Mac m=Mac.getInstance("HmacSHA256");m.init(new SecretKeySpec(key,"HmacSHA256"));for(byte[] p:parts)m.update(p);return m.doFinal();}catch(Exception e){throw new IllegalStateException(e);}
  }
  /** RFC 5869 HKDF-SHA256. */
  static byte[] hkdf(byte[] ikm,byte[] salt,String info,int len){
    byte[] prk=hmac(salt==null||salt.length==0?new byte[32]:salt,ikm);
    byte[] out=new byte[len],t=new byte[0];int pos=0;
    for(int i=1;pos<len;i++){t=hmac(prk,t,utf8(info),new byte[]{(byte)i});int n=Math.min(t.length,len-pos);System.arraycopy(t,0,out,pos,n);pos+=n;}
    return out;
  }
  static byte[] random(int n){byte[] b=new byte[n];RANDOM.nextBytes(b);return b;}
  static boolean same(byte[] a,byte[] b){return MessageDigest.isEqual(a,b);}

  // ---------------- P-256 ----------------

  static ECParameterSpec params(){
    try{AlgorithmParameters p=AlgorithmParameters.getInstance("EC");p.init(new ECGenParameterSpec("secp256r1"));return p.getParameterSpec(ECParameterSpec.class);}
    catch(Exception e){throw new IllegalStateException(e);}
  }
  static KeyPair generate(){
    try{KeyPairGenerator g=KeyPairGenerator.getInstance("EC");g.initialize(new ECGenParameterSpec("secp256r1"),RANDOM);return g.generateKeyPair();}
    catch(Exception e){throw new IllegalStateException(e);}
  }
  /** Uncompressed point: 0x04 ‖ X ‖ Y (65 bytes), as CryptoKit's x963Representation. */
  static byte[] encode(PublicKey k){
    ECPoint w=((ECPublicKey)k).getW();
    return cat(new byte[]{4},fixed(w.getAffineX()),fixed(w.getAffineY()));
  }
  static byte[] fixed(BigInteger v){byte[] b=v.toByteArray();byte[] o=new byte[32];int n=Math.min(32,b.length);System.arraycopy(b,b.length-n,o,32-n,n);return o;}
  static PublicKey decode(byte[] x963){
    if(x963==null||x963.length!=65||x963[0]!=4)throw new IllegalArgumentException("Not an uncompressed P-256 key");
    try{
      ECPoint w=new ECPoint(new BigInteger(1,Arrays.copyOfRange(x963,1,33)),new BigInteger(1,Arrays.copyOfRange(x963,33,65)));
      return KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(w,params()));
    }catch(Exception e){throw new IllegalArgumentException("Bad key",e);}
  }
  static PrivateKey privateFromScalar(byte[] s){
    try{return KeyFactory.getInstance("EC").generatePrivate(new ECPrivateKeySpec(new BigInteger(1,s),params()));}catch(Exception e){throw new IllegalStateException(e);}
  }
  /** ECDH: the 32-byte x-coordinate, the same bytes CryptoKit's SharedSecret holds. */
  static byte[] agree(PrivateKey mine,byte[] peer){
    try{KeyAgreement a=KeyAgreement.getInstance("ECDH");a.init(mine);a.doPhase(decode(peer),true);return a.generateSecret();}
    catch(Exception e){throw new IllegalArgumentException("Key agreement failed",e);}
  }

  // ---------------- Pairing and session ----------------

  static byte[] commitment(byte[] publicKey,byte[] nonce){return sha256(cat(publicKey,nonce));}

  static final class Pairing {final byte[] root;final String code,id;Pairing(byte[] r,String c,String i){root=r;code=c;id=i;}}
  static Pairing pairing(byte[] shared,byte[] watchKey,byte[] phoneKey,byte[] watchNonce,byte[] phoneNonce){
    byte[] salt=sha256(cat(watchKey,phoneKey,watchNonce,phoneNonce));
    byte[] root=hkdf(shared,salt,"GlintLink v1 root",32);
    byte[] c=hkdf(shared,salt,"GlintLink v1 code",4);
    long v=(((c[0]&0xFFL)<<24)|((c[1]&0xFF)<<16)|((c[2]&0xFF)<<8)|(c[3]&0xFF))%1_000_000L;
    StringBuilder id=new StringBuilder();for(int i=0;i<8;i++)id.append(String.format(Locale.ROOT,"%02x",salt[i]));
    return new Pairing(root,String.format(Locale.ROOT,"%06d",v),id.toString());
  }
  static byte[][] session(byte[] root,byte[] watchNonce,byte[] phoneNonce){
    byte[] salt=cat(watchNonce,phoneNonce);
    return new byte[][]{hkdf(root,salt,"GlintLink v1 w2p",32),hkdf(root,salt,"GlintLink v1 p2w",32)};
  }

  /** One direction of an encrypted session. */
  static final class Channel {
    final byte[] key;final byte direction;long sent,received;
    Channel(byte[] key,int direction){this.key=key;this.direction=(byte)direction;}
    byte[] aad(){return cat(utf8("GlintLink v1"),new byte[]{direction});}
    static byte[] nonce(long n){byte[] b=new byte[12];for(int i=0;i<8;i++)b[4+i]=(byte)(n>>>(56-8*i));return b;}
    byte[] seal(byte[] plain){
      try{
        sent++;Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,nonce(sent)));c.updateAAD(aad());
        return cat(new byte[]{0x45},Arrays.copyOfRange(nonce(sent),4,12),c.doFinal(plain));
      }catch(Exception e){throw new IllegalStateException(e);}
    }
    byte[] open(byte[] record)throws GeneralSecurityException{
      if(record==null||record.length<1+8+16||record[0]!=0x45)throw new GeneralSecurityException("Not a sealed record");
      long counter=0;for(int i=1;i<9;i++)counter=(counter<<8)|(record[i]&0xFF);
      if(counter<=received)throw new GeneralSecurityException("Replayed record");
      Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,nonce(counter)));c.updateAAD(aad());
      byte[] plain=c.doFinal(record,9,record.length-9);
      received=counter;return plain;
    }
  }

  static String b64(byte[] b){return Base64.getEncoder().encodeToString(b);}
  static byte[] unb64(String s){return s==null?null:Base64.getDecoder().decode(s);}
}
