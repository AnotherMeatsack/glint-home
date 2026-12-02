package dev.glint.launcher;

import android.Manifest;
import android.app.*;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.media.*;
import android.media.session.MediaController;
import android.net.Uri;
import android.os.*;
import android.util.Log;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * GlintLink v1 on the phone (watch/PROTOCOL.md): a foreground service that makes this phone a Bluetooth LE peripheral
 * for Glint for Apple Watch. It advertises the GlintLink service, runs the GATT server, frames records for each link's
 * MTU, and drives WatchProtocol (pairing, hello, encrypted session) on one worker thread. Once a watch has synced it
 * gets notification deltas, an ALERT indication when something new arrives, and status (battery, next event, media).
 * The watch can control media, ring the phone, dismiss and open notifications.
 *
 * Nothing is logged except state changes and failure reasons; secrets and message contents never are.
 */
public class WatchLink extends Service {
  static final String TAG="GlintWatch";
  static final UUID SERVICE=UUID.fromString(WatchCrypto.SERVICE),INFO=UUID.fromString(WatchCrypto.INFO),RX=UUID.fromString(WatchCrypto.RX),
    TX=UUID.fromString(WatchCrypto.TX),ALERT=UUID.fromString(WatchCrypto.ALERT),CCCD=UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
  static final String CHANNEL="watch",HANDOFF_CHANNEL="watch_handoff",ACTION_STOP_FIND="dev.glint.launcher.watch.STOP_FIND";
  static final int NOTIFICATION=3101,HANDOFF=3102,MAX_PEERS=4,MAX_QUEUE=6000,MAX_NOTES=30;
  static final long STATUS_EVERY=5*60_000L,HANDSHAKE_IDLE=30_000L,PAIRING_WAIT=120_000L,FAST_ADVERTISING=60_000L,FIND_FOR=10_000L;

  /** What the UI shows. PAIRED means an authenticated, encrypted session with the paired watch is live. */
  enum State{OFF,NO_PERMISSION,NO_BLUETOOTH,ADVERTISING,CONNECTED,PAIRING,PAIRED}
  /** Called on the main thread whenever state(), code(), confirmed() or lastSync() may have changed. */
  interface Listener{void onWatch(State state);}

  // ---------------- Static API (main thread) ----------------

  private static volatile State state=State.OFF;
  private static volatile String code;
  private static volatile boolean ownerConfirmed,pairingOpen,finding;
  private static volatile WatchLink instance;
  private static final CopyOnWriteArrayList<Listener> listeners=new CopyOnWriteArrayList<>();
  private static final Handler MAIN=new Handler(Looper.getMainLooper());

  static SharedPreferences prefs(Context c){return c.getSharedPreferences("watch_link",0);}
  /** The runtime permissions WatchLink needs (POST_NOTIFICATIONS only for the status notification). */
  static String[] permissions(){
    ArrayList<String> p=new ArrayList<>(Arrays.asList(Manifest.permission.BLUETOOTH_CONNECT,Manifest.permission.BLUETOOTH_ADVERTISE));
    if(Build.VERSION.SDK_INT>=33)p.add(Manifest.permission.POST_NOTIFICATIONS);
    return p.toArray(new String[0]);
  }
  /** Bluetooth permissions granted (the notification permission is optional). */
  static boolean permitted(Context c){
    return c.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)==PackageManager.PERMISSION_GRANTED&&c.checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE)==PackageManager.PERMISSION_GRANTED;
  }
  /** Turns the link on (remembered) and starts the service. False if the Bluetooth permissions are missing. */
  static boolean start(Context c){
    prefs(c).edit().putBoolean("on",true).apply();
    if(!permitted(c)){publish(State.NO_PERMISSION,null,false);return false;}
    try{c.startForegroundService(new Intent(c,WatchLink.class));return true;}
    catch(Exception e){Log.w(TAG,"Could not start the watch link: "+e.getClass().getSimpleName());return false;}
  }
  /** Turns the link off (remembered) and stops the service. */
  static void stop(Context c){
    prefs(c).edit().putBoolean("on",false).apply();
    c.stopService(new Intent(c,WatchLink.class));
    if(instance==null)publish(State.OFF,null,false);
  }
  /** Restarts the service if the owner left it on (call from HomeActivity.onResume; covers reboots and kills). */
  static void ensure(Context c){if(enabled(c)&&instance==null&&permitted(c))start(c);}
  static boolean enabled(Context c){return prefs(c).getBoolean("on",false);}
  static boolean running(){return instance!=null;}
  /** A watch is paired (its key is stored). */
  static boolean paired(Context c){return prefs(c).getBoolean("paired",false);}
  /** When the watch last synced, or 0. */
  static long lastSync(Context c){return prefs(c).getLong("last_sync",0);}
  static State state(){return state;}
  /** The 6-digit comparison code while pairing, else null. */
  static String code(){return code;}
  /** The owner has confirmed the code and the phone is waiting for the watch's confirmation. */
  static boolean confirmed(){return ownerConfirmed;}
  static boolean finding(){return finding;}

  static void addListener(Listener l){if(l!=null&&!listeners.contains(l))listeners.add(l);}
  static void removeListener(Listener l){listeners.remove(l);}

  /** Set while the pairing sheet is open. Pairing requests are refused otherwise, so strangers can't pair. */
  static void pairingOpen(boolean open){
    pairingOpen=open;
    WatchLink w=instance;if(w!=null)w.post(()->{if(!open)w.dropPairing("pairing sheet closed");else w.fastAdvertising();w.updateAdvertising();w.publishState();});
  }
  /** The owner tapped Confirm: the codes match. */
  static void confirm(){WatchLink w=instance;if(w!=null)w.post(w::confirmPairing);}
  /** The owner tapped Cancel, or the codes differ. */
  static void cancelPairing(){WatchLink w=instance;if(w!=null)w.post(()->w.dropPairing("pairing cancelled"));}
  /** Forgets the paired watch: its key is erased and any session with it ends. */
  static void forget(Context c){
    SecretStore.remove(c,"watch_root");SecretStore.remove(c,"watch_id");
    prefs(c).edit().putBoolean("paired",false).remove("last_sync").apply();
    WatchLink w=instance;
    if(w!=null)w.post(()->{w.root=null;w.id=null;for(Peer p:new ArrayList<>(w.peers.values()))w.drop(p,"watch forgotten");w.fastAdvertising();w.updateAdvertising();w.publishState();});
    else publish(state,null,false);
  }
  static void stopFinding(){WatchLink w=instance;if(w!=null)MAIN.post(w::stopFind);}

  private static void publish(State s,String c,boolean confirmed){
    state=s;code=c;ownerConfirmed=confirmed;
    MAIN.post(()->{for(Listener l:listeners)try{l.onWatch(state);}catch(RuntimeException e){Log.w(TAG,"Watch listener failed",e);}});
  }

  // ---------------- Service ----------------

  HandlerThread thread;Handler worker;
  BluetoothManager manager;volatile BluetoothGattServer server;BluetoothLeAdvertiser advertiser;
  BluetoothGattCharacteristic txChar,alertChar;
  boolean serviceAdded,advertising,advertisingWanted;int advertisingMode=-1;long fastUntil;
  final ConcurrentHashMap<String,Peer> peers=new ConcurrentHashMap<>();
  byte[] root;String id;   // the stored pairing (worker thread)
  byte[] info;
  LiveHub hub;final HashMap<String,LiveHub.Note> byId=new HashMap<>();   // main thread
  int batteryLevel=-1;boolean batteryCharging;
  CalendarFeed calendar;long calendarAt;String eventTitle;long eventWhen;
  String shownText;boolean foreground;

  void post(Runnable r){Handler h=worker;if(h!=null)h.post(r);}

  @Override public IBinder onBind(Intent i){return null;}

  @Override public void onCreate(){
    super.onCreate();
    instance=this;
    thread=new HandlerThread("Glint watch");thread.start();worker=new Handler(thread.getLooper());
    manager=getSystemService(BluetoothManager.class);
    hub=LiveHub.get(this);
    info=WatchCrypto.utf8(WatchProtocol.Json.write(WatchProtocol.msg("v",1,"name",shortName())));
    NotificationManager nm=getSystemService(NotificationManager.class);
    NotificationChannel ch=new NotificationChannel(CHANNEL,"Apple Watch",NotificationManager.IMPORTANCE_LOW);ch.setShowBadge(false);nm.createNotificationChannel(ch);
    nm.createNotificationChannel(new NotificationChannel(HANDOFF_CHANNEL,"From Apple Watch",NotificationManager.IMPORTANCE_HIGH));
    IntentFilter bt=new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED);
    IntentFilter battery=new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
    if(Build.VERSION.SDK_INT>=33){registerReceiver(bluetoothReceiver,bt,null,worker,Context.RECEIVER_NOT_EXPORTED);registerReceiver(batteryReceiver,battery,null,worker,Context.RECEIVER_NOT_EXPORTED);}
    else{registerReceiver(bluetoothReceiver,bt,null,worker);registerReceiver(batteryReceiver,battery,null,worker);}
    MAIN.post(()->{if(instance==this){hub.add(hubListener);snapshot();}});
    worker.postDelayed(statusTick,STATUS_EVERY);
    worker.postDelayed(sweep,10_000);
  }

  @Override public int onStartCommand(Intent intent,int flags,int startId){
    if(intent!=null&&ACTION_STOP_FIND.equals(intent.getAction()))MAIN.post(this::stopFind);   // then carry on as a normal start
    if(!goForeground()){stopSelf();return START_NOT_STICKY;}
    if(!enabled(this)){stopSelf();return START_NOT_STICKY;}
    post(this::setup);
    return START_STICKY;
  }

  @Override public void onDestroy(){
    instance=null;
    MAIN.removeCallbacks(mediaStatus);
    hub.remove(hubListener);
    stopFind();
    try{unregisterReceiver(bluetoothReceiver);}catch(IllegalArgumentException ignored){}
    try{unregisterReceiver(batteryReceiver);}catch(IllegalArgumentException ignored){}
    Handler w=worker;
    w.removeCallbacksAndMessages(null);
    w.post(()->{teardown();root=null;id=null;});
    thread.quitSafely();worker=null;
    publish(State.OFF,null,false);
    super.onDestroy();
  }

  boolean goForeground(){
    try{
      Notification n=notification(notificationText());
      startForeground(NOTIFICATION,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
      foreground=true;return true;
    }catch(Exception e){   // missing permission, or a sticky restart while Glint is in the background
      Log.w(TAG,"Watch link can't run in the foreground now: "+e.getClass().getSimpleName());
      return false;
    }
  }

  String notificationText(){
    if(finding)return "Ringing for your Apple Watch";
    return state==State.PAIRED?"Connected to Apple Watch":"Waiting for Apple Watch";
  }
  Notification notification(String text){
    Intent home=new Intent(this,HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP);
    Notification.Builder b=new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
      .setContentTitle(text).setOngoing(true).setShowWhen(false).setCategory(Notification.CATEGORY_SERVICE).setLocalOnly(true)
      .setContentIntent(PendingIntent.getActivity(this,0,home,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT));
    if(state==State.NO_BLUETOOTH)b.setContentText("Bluetooth is off");
    if(finding)b.addAction(new Notification.Action.Builder(null,"Stop ringing",PendingIntent.getService(this,1,new Intent(this,WatchLink.class).setAction(ACTION_STOP_FIND),PendingIntent.FLAG_IMMUTABLE)).build());
    return b.build();
  }
  void refreshNotification(){
    String t=notificationText()+(state==State.NO_BLUETOOTH?"/bt":"");
    if(!foreground||t.equals(shownText))return;shownText=t;
    try{getSystemService(NotificationManager.class).notify(NOTIFICATION,notification(notificationText()));}catch(Exception ignored){}
  }

  // ---------------- Bluetooth lifecycle (worker) ----------------

  final BroadcastReceiver bluetoothReceiver=new BroadcastReceiver(){
    @Override public void onReceive(Context c,Intent i){
      int s=i.getIntExtra(BluetoothAdapter.EXTRA_STATE,BluetoothAdapter.ERROR);
      if(s==BluetoothAdapter.STATE_TURNING_OFF||s==BluetoothAdapter.STATE_OFF){teardown();publishState();}
      else if(s==BluetoothAdapter.STATE_ON)setup();
    }
  };

  BluetoothAdapter adapter(){return manager==null?null:manager.getAdapter();}
  boolean bluetoothOn(){BluetoothAdapter a=adapter();try{return a!=null&&a.isEnabled();}catch(SecurityException e){return false;}}

  void setup(){
    if(instance!=this)return;
    if(!permitted(this)||!bluetoothOn()){publishState();return;}
    if(server!=null){publishState();return;}
    loadPairing();
    try{
      BluetoothGattServer s=manager.openGattServer(this,gattCallback);
      if(s==null){Log.w(TAG,"No GATT server; retrying");worker.postDelayed(this::setup,5000);return;}
      server=s;serviceAdded=false;
      if(!s.addService(gattService())){Log.w(TAG,"Could not add the GlintLink service; retrying");teardown();worker.postDelayed(this::setup,5000);return;}
      advertiser=adapter().getBluetoothLeAdvertiser();
      fastAdvertising();
      Log.i(TAG,"Watch link ready");
    }catch(SecurityException e){Log.w(TAG,"Bluetooth permission missing");teardown();}
    publishState();
  }

  void teardown(){
    stopAdvertising();
    BluetoothGattServer s=server;server=null;serviceAdded=false;
    for(Peer p:peers.values()){p.closed=true;p.conn.close();p.queue.clear();if(s!=null)try{s.cancelConnection(p.device);}catch(Exception ignored){}}
    peers.clear();
    if(s!=null){try{s.clearServices();}catch(Exception ignored){}try{s.close();}catch(Exception ignored){}}
    advertiser=null;
  }

  void loadPairing(){
    try{
      String r=SecretStore.read(this,"watch_root"),i=SecretStore.read(this,"watch_id");
      if(!r.isEmpty()&&!i.isEmpty()){root=WatchCrypto.unb64(r);id=i;}else{root=null;id=null;}
    }catch(Exception e){root=null;id=null;Log.w(TAG,"The stored watch pairing could not be read");}
    prefs(this).edit().putBoolean("paired",root!=null).apply();
  }

  BluetoothGattService gattService(){
    BluetoothGattService s=new BluetoothGattService(SERVICE,BluetoothGattService.SERVICE_TYPE_PRIMARY);
    s.addCharacteristic(new BluetoothGattCharacteristic(INFO,BluetoothGattCharacteristic.PROPERTY_READ,BluetoothGattCharacteristic.PERMISSION_READ));
    s.addCharacteristic(new BluetoothGattCharacteristic(RX,BluetoothGattCharacteristic.PROPERTY_WRITE|BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,BluetoothGattCharacteristic.PERMISSION_WRITE));
    txChar=new BluetoothGattCharacteristic(TX,BluetoothGattCharacteristic.PROPERTY_NOTIFY,0);
    txChar.addDescriptor(new BluetoothGattDescriptor(CCCD,BluetoothGattDescriptor.PERMISSION_READ|BluetoothGattDescriptor.PERMISSION_WRITE));
    alertChar=new BluetoothGattCharacteristic(ALERT,BluetoothGattCharacteristic.PROPERTY_INDICATE,0);
    alertChar.addDescriptor(new BluetoothGattDescriptor(CCCD,BluetoothGattDescriptor.PERMISSION_READ|BluetoothGattDescriptor.PERMISSION_WRITE));
    s.addCharacteristic(txChar);s.addCharacteristic(alertChar);
    return s;
  }

  // ---------------- Advertising (worker) ----------------

  /** Low latency for a minute after starting, a disconnect or opening the pairing sheet, and whenever no watch is paired. */
  void fastAdvertising(){fastUntil=SystemClock.elapsedRealtime()+FAST_ADVERTISING;Handler w=worker;if(w!=null){w.removeCallbacks(advertisingCheck);w.postDelayed(advertisingCheck,FAST_ADVERTISING+200);}}
  final Runnable advertisingCheck=this::updateAdvertising;

  void updateAdvertising(){
    boolean secure=false;for(Peer p:peers.values())if(p.conn.secure())secure=true;
    boolean want=server!=null&&serviceAdded&&bluetoothOn()&&!secure&&peers.size()<MAX_PEERS;
    int mode=root==null||pairingOpen||SystemClock.elapsedRealtime()<fastUntil?AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY:AdvertiseSettings.ADVERTISE_MODE_BALANCED;
    if(!want){stopAdvertising();return;}
    if(advertisingWanted&&mode==advertisingMode)return;
    stopAdvertising();
    BluetoothLeAdvertiser a=advertiser;if(a==null)return;
    AdvertiseSettings settings=new AdvertiseSettings.Builder().setAdvertiseMode(mode).setConnectable(true).setTimeout(0).setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM).build();
    AdvertiseData data=new AdvertiseData.Builder().setIncludeDeviceName(false).setIncludeTxPowerLevel(false).addServiceUuid(new ParcelUuid(SERVICE)).build();
    try{a.startAdvertising(settings,data,advertiseCallback);advertisingWanted=true;advertisingMode=mode;}
    catch(Exception e){Log.w(TAG,"Advertising failed to start: "+e.getClass().getSimpleName());}
  }
  void stopAdvertising(){
    BluetoothLeAdvertiser a=advertiser;
    if(advertisingWanted&&a!=null)try{a.stopAdvertising(advertiseCallback);}catch(Exception ignored){}
    advertisingWanted=false;advertising=false;advertisingMode=-1;
  }
  final AdvertiseCallback advertiseCallback=new AdvertiseCallback(){
    @Override public void onStartSuccess(AdvertiseSettings s){post(()->{advertising=true;publishState();});}
    @Override public void onStartFailure(int error){
      if(error==ADVERTISE_FAILED_ALREADY_STARTED)return;
      Log.w(TAG,"Advertising failed ("+error+"); retrying");
      post(()->{advertisingWanted=false;advertising=false;advertisingMode=-1;Handler w=worker;if(w!=null){w.removeCallbacks(advertisingCheck);w.postDelayed(advertisingCheck,5000);}});
    }
  };

  // ---------------- GATT (binder threads → worker) ----------------

  final BluetoothGattServerCallback gattCallback=new BluetoothGattServerCallback(){
    @Override public void onServiceAdded(int status,BluetoothGattService s){
      post(()->{if(status==BluetoothGatt.GATT_SUCCESS){serviceAdded=true;updateAdvertising();publishState();}else{Log.w(TAG,"GlintLink service not added ("+status+"); retrying");teardown();Handler w=worker;if(w!=null)w.postDelayed(WatchLink.this::setup,5000);}});
    }
    @Override public void onConnectionStateChange(BluetoothDevice d,int status,int newState){
      post(()->{if(newState==BluetoothProfile.STATE_CONNECTED)connected(d);else if(newState==BluetoothProfile.STATE_DISCONNECTED)disconnected(d);});
    }
    @Override public void onMtuChanged(BluetoothDevice d,int mtu){post(()->{Peer p=peers.get(d.getAddress());if(p!=null)p.mtu=mtu;});}
    @Override public void onCharacteristicReadRequest(BluetoothDevice d,int request,int offset,BluetoothGattCharacteristic c){
      BluetoothGattServer s=server;if(s==null)return;
      try{
        if(!INFO.equals(c.getUuid()))s.sendResponse(d,request,BluetoothGatt.GATT_READ_NOT_PERMITTED,offset,null);
        else if(offset>info.length)s.sendResponse(d,request,BluetoothGatt.GATT_INVALID_OFFSET,offset,null);
        else s.sendResponse(d,request,BluetoothGatt.GATT_SUCCESS,offset,Arrays.copyOfRange(info,offset,info.length));
      }catch(SecurityException ignored){}
    }
    @Override public void onCharacteristicWriteRequest(BluetoothDevice d,int request,BluetoothGattCharacteristic c,boolean prepared,boolean responseNeeded,int offset,byte[] value){
      boolean ok=RX.equals(c.getUuid())&&!prepared&&offset==0&&value!=null&&value.length>0;
      BluetoothGattServer s=server;
      if(responseNeeded&&s!=null)try{s.sendResponse(d,request,ok?BluetoothGatt.GATT_SUCCESS:prepared?BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED:BluetoothGatt.GATT_WRITE_NOT_PERMITTED,offset,null);}catch(SecurityException ignored){}
      if(ok){byte[] v=value.clone();post(()->received(d,v));}
    }
    @Override public void onDescriptorReadRequest(BluetoothDevice d,int request,int offset,BluetoothGattDescriptor desc){
      BluetoothGattServer s=server;if(s==null)return;
      Peer p=peers.get(d.getAddress());
      byte[] v=p==null?new byte[]{0,0}:ALERT.equals(desc.getCharacteristic().getUuid())?p.alertCccd:p.txCccd;
      try{s.sendResponse(d,request,BluetoothGatt.GATT_SUCCESS,0,v.clone());}catch(SecurityException ignored){}
    }
    @Override public void onDescriptorWriteRequest(BluetoothDevice d,int request,BluetoothGattDescriptor desc,boolean prepared,boolean responseNeeded,int offset,byte[] value){
      boolean ok=CCCD.equals(desc.getUuid())&&!prepared&&offset==0&&value!=null&&value.length==2;
      BluetoothGattServer s=server;
      if(responseNeeded&&s!=null)try{s.sendResponse(d,request,ok?BluetoothGatt.GATT_SUCCESS:BluetoothGatt.GATT_WRITE_NOT_PERMITTED,offset,null);}catch(SecurityException ignored){}
      if(ok){boolean alert=ALERT.equals(desc.getCharacteristic().getUuid());byte[] v=value.clone();post(()->subscribed(d,alert,v));}
    }
    @Override public void onExecuteWrite(BluetoothDevice d,int request,boolean execute){
      BluetoothGattServer s=server;if(s!=null)try{s.sendResponse(d,request,BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED,0,null);}catch(SecurityException ignored){}
    }
    @Override public void onNotificationSent(BluetoothDevice d,int status){post(()->{Peer p=peers.get(d.getAddress());if(p!=null){p.inFlight=false;pump(p);}});}
  };

  // ---------------- Peers (worker) ----------------

  /** One Bluetooth connection: its MTU, reassembly, protocol state and outgoing queue. */
  final class Peer implements WatchProtocol.Host {
    final BluetoothDevice device;final WatchProtocol.Conn conn=new WatchProtocol.Conn(this);
    final WatchCrypto.Reassembler reassembler=new WatchCrypto.Reassembler();
    final ArrayDeque<Out> queue=new ArrayDeque<>();
    volatile byte[] txCccd={0,0},alertCccd={0,0};
    int mtu=23,busy;boolean inFlight,closed,closing,synced;long sentAt,lastHeard=SystemClock.elapsedRealtime(),codeAt;int sendSeq;
    HashMap<String,String> known=new HashMap<>();   // note id → signature, what the watch has
    Peer(BluetoothDevice d){device=d;}

    @Override public void send(WatchProtocol.Conn c,byte[] record){enqueue(this,record);}
    @Override public boolean pairingOpen(){
      if(!pairingOpen)return false;
      for(Peer o:peers.values())if(o!=this&&o.conn.pairing())return false;   // one pairing at a time
      return true;
    }
    @Override public void code(WatchProtocol.Conn c,String code){codeAt=SystemClock.elapsedRealtime();Log.i(TAG,"Pairing: comparing codes");publishState();}
    @Override public void paired(WatchProtocol.Conn c,byte[] k,String i)throws Exception{
      SecretStore.save(WatchLink.this,"watch_root",WatchCrypto.b64(k));
      SecretStore.save(WatchLink.this,"watch_id",i);
      prefs(WatchLink.this).edit().putBoolean("paired",true).remove("last_sync").apply();
      root=k;id=i;
      for(Peer o:new ArrayList<>(peers.values()))if(o!=this&&o.conn.secure())drop(o,"replaced by a new pairing");
      Log.i(TAG,"Paired with a watch");
    }
    @Override public byte[] root(){return root;}
    @Override public String id(){return id;}
    @Override public void ready(WatchProtocol.Conn c){Log.i(TAG,"Watch session established");updateAdvertising();publishState();}
    @Override public void restarted(WatchProtocol.Conn c){
      Log.i(TAG,"Watch restarted its session");
      queue.clear();synced=false;known=new HashMap<>();   // records sealed under the old keys mean nothing now
      updateAdvertising();publishState();
    }
    @Override public void message(WatchProtocol.Conn c,Map<String,Object> m){handle(this,m);}
  }
  static final class Out{final byte[] value;final boolean alert;Out(byte[] v,boolean a){value=v;alert=a;}}

  void connected(BluetoothDevice d){
    if(server==null)return;
    String a=d.getAddress();if(peers.containsKey(a))return;
    if(peers.size()>=MAX_PEERS){try{server.cancelConnection(d);}catch(Exception ignored){}return;}
    peers.put(a,new Peer(d));
    // Registering interest lets cancelConnection() actually end an incoming link when it must be dropped.
    try{server.connect(d,false);}catch(Exception ignored){}
    stopAdvertising();updateAdvertising();   // restart: some controllers stop advertising when a central connects
    publishState();
  }
  void disconnected(BluetoothDevice d){
    Peer p=peers.remove(d.getAddress());
    if(p!=null){p.closed=true;p.conn.close();p.queue.clear();}
    fastAdvertising();updateAdvertising();publishState();
  }
  Peer peer(BluetoothDevice d){
    Peer p=peers.get(d.getAddress());
    if(p==null&&server!=null&&peers.size()<MAX_PEERS){p=new Peer(d);peers.put(d.getAddress(),p);}
    return p;
  }
  void drop(Peer p,String reason){
    if(p.closed)return;
    Log.i(TAG,"Dropping watch link: "+reason);
    p.closed=true;p.conn.close();p.queue.clear();
    peers.remove(p.device.getAddress(),p);
    BluetoothGattServer s=server;if(s!=null)try{s.cancelConnection(p.device);}catch(Exception ignored){}
    updateAdvertising();publishState();
  }
  void dropPairing(String reason){for(Peer p:new ArrayList<>(peers.values()))if(p.conn.pairing())drop(p,reason);}
  void confirmPairing(){
    for(Peer p:new ArrayList<>(peers.values()))if(p.conn.code()!=null){
      try{p.conn.confirm();}catch(WatchProtocol.Failure f){drop(p,f.getMessage());}
    }
    publishState();
  }

  void received(BluetoothDevice d,byte[] chunk){
    Peer p=peer(d);if(p==null||p.closed||p.closing)return;
    p.lastHeard=SystemClock.elapsedRealtime();
    byte[] record;
    try{record=p.reassembler.push(chunk);}catch(IllegalArgumentException e){drop(p,"bad frame");return;}
    if(record==null)return;
    try{p.conn.receive(record);}
    catch(WatchProtocol.Failure f){
      if(f.why==null){drop(p,f.getMessage());return;}
      // Let the {"k":"error"} record reach the watch before the link goes.
      Log.i(TAG,"Ending watch link after telling it why: "+f.why);
      p.closing=true;
      Handler w=worker;if(w!=null)w.postDelayed(()->drop(p,f.getMessage()),1500);else drop(p,f.getMessage());
    }
    publishState();
  }
  void subscribed(BluetoothDevice d,boolean alert,byte[] v){
    Peer p=peer(d);if(p==null)return;
    if(alert)p.alertCccd=v;else p.txCccd=v;
    pump(p);
  }

  /** Disconnects links that stall mid-handshake and pairings the owner never answered. */
  final Runnable sweep=new Runnable(){public void run(){
    long now=SystemClock.elapsedRealtime();
    for(Peer p:new ArrayList<>(peers.values())){
      if(p.conn.secure())continue;
      if(p.conn.code()!=null){if(now-p.codeAt>PAIRING_WAIT)drop(p,"pairing timed out");}
      else if(now-p.lastHeard>HANDSHAKE_IDLE)drop(p,"handshake timed out");
    }
    Handler w=worker;if(w!=null)w.postDelayed(this,10_000);
  }};

  // ---------------- Sending (worker) ----------------

  void enqueue(Peer p,byte[] record){
    if(p.closed)return;
    for(byte[] chunk:WatchProtocol.chunks(record,p.mtu))p.queue.add(new Out(chunk,false));
    if(p.queue.size()>MAX_QUEUE){drop(p,"watch isn't reading");return;}
    pump(p);
  }
  void seal(Peer p,Map<String,Object> m){
    if(p.closed||!p.conn.secure())return;
    try{enqueue(p,p.conn.seal(m));}catch(WatchProtocol.Failure f){drop(p,f.getMessage());}
  }
  void alert(Peer p,int pending){
    if(p.closed||!p.conn.secure()||(p.alertCccd[0]&2)==0)return;
    p.queue.add(new Out(new byte[]{(byte)Math.min(255,Math.max(0,pending))},true));pump(p);
  }
  /** Sends the next chunk once the previous one has gone (onNotificationSent), one at a time per link. */
  void pump(Peer p){
    BluetoothGattServer s=server;
    while(true){
      if(p.closed||p.inFlight||s==null)return;
      Out o=p.queue.peek();if(o==null)return;
      byte[] cccd=o.alert?p.alertCccd:p.txCccd;
      if(cccd[0]==0&&cccd[1]==0){if(o.alert){p.queue.poll();continue;}return;}   // TX waits for the subscription; an unwanted ALERT is skipped
      BluetoothGattCharacteristic ch=o.alert?alertChar:txChar;
      int status;
      try{
        if(Build.VERSION.SDK_INT>=33)status=s.notifyCharacteristicChanged(p.device,ch,o.alert,o.value);
        else{ch.setValue(o.value);status=s.notifyCharacteristicChanged(p.device,ch,o.alert)?BluetoothStatusCodes.SUCCESS:-1;}
      }catch(SecurityException|IllegalArgumentException e){status=-1;}
      if(status==BluetoothStatusCodes.SUCCESS){
        p.queue.poll();p.inFlight=true;p.busy=0;p.sentAt=SystemClock.elapsedRealtime();int seq=++p.sendSeq;
        // Some stacks occasionally skip onNotificationSent; don't let one lost callback stall the link.
        Handler w=worker;if(w!=null)w.postDelayed(()->{if(p.inFlight&&p.sendSeq==seq){p.inFlight=false;pump(p);}},1500);
      }else{
        if(++p.busy>400){drop(p,"link stalled");return;}
        Handler w=worker;if(w!=null)w.postDelayed(()->pump(p),15);
      }
      return;
    }
  }

  // ---------------- App messages ----------------

  static final class NoteSnap{final String id,app,title,text;final long time;NoteSnap(String i,String a,String t,String x,long w){id=i;app=a;title=t;text=x;time=w;}String sig(){return app+"\u0000"+title+"\u0000"+text+"\u0000"+time;}}
  static final class MediaSnap{String title,artist,app;boolean playing;}

  /** Main thread: the notes the watch should have (newest first, promotions left out, at most 30). */
  List<NoteSnap> snapshot(){
    ArrayList<NoteSnap> out=new ArrayList<>();byId.clear();
    try{
      for(LiveHub.Note n:hub.recent()){
        try{if(n.promo())continue;}catch(RuntimeException e){continue;}
        String nid=shortId(n.key);byId.put(nid,n);
        out.add(new NoteSnap(nid,n.app==null?"":n.app,n.title==null?"":n.title,n.text==null?"":n.text,n.time));
        if(out.size()>=MAX_NOTES)break;
      }
    }catch(RuntimeException e){Log.w(TAG,"Could not read notifications");}
    return out;
  }
  static String shortId(String key){byte[] h=WatchCrypto.sha256(WatchCrypto.utf8(key==null?"":key));StringBuilder s=new StringBuilder();for(int i=0;i<8;i++)s.append(String.format(Locale.ROOT,"%02x",h[i]));return s.toString();}
  /** Main thread. */
  MediaSnap mediaSnap(){
    LiveHub.Media m=hub.media();if(m==null)return null;
    MediaSnap s=new MediaSnap();s.title=m.title;s.artist=m.artist;s.app=m.app;s.playing=m.playing;return s;
  }

  final LiveHub.Listener hubListener=what->{
    if(instance!=this)return;
    if((what&LiveHub.NOTES)!=0){List<NoteSnap> s=snapshot();post(()->deltas(s));}
    if((what&LiveHub.MEDIA)!=0){MAIN.removeCallbacks(this.mediaStatus);MAIN.postDelayed(this.mediaStatus,1200);}
  };
  final Runnable mediaStatus=()->{if(instance==this){MediaSnap m=mediaSnap();post(()->statusAll(m));}};
  final Runnable statusTick=new Runnable(){public void run(){MAIN.post(mediaStatus);Handler w=worker;if(w!=null)w.postDelayed(this,STATUS_EVERY);}};

  final BroadcastReceiver batteryReceiver=new BroadcastReceiver(){
    @Override public void onReceive(Context c,Intent i){
      int level=battery(i);boolean charging=charging(i);
      if(level!=batteryLevel||charging!=batteryCharging){boolean first=batteryLevel<0;batteryLevel=level;batteryCharging=charging;if(!first)MAIN.post(mediaStatus);}
    }
  };
  static int battery(Intent i){int l=i.getIntExtra(BatteryManager.EXTRA_LEVEL,-1),s=i.getIntExtra(BatteryManager.EXTRA_SCALE,100);return l<0||s<=0?-1:Math.round(l*100f/s);}
  static boolean charging(Intent i){int st=i.getIntExtra(BatteryManager.EXTRA_STATUS,-1);return st==BatteryManager.BATTERY_STATUS_CHARGING||st==BatteryManager.BATTERY_STATUS_FULL||i.getIntExtra(BatteryManager.EXTRA_PLUGGED,0)!=0;}

  /** Worker: handles one decrypted message from the watch. Unknown types are ignored (forward compatible). */
  void handle(Peer p,Map<String,Object> m){
    String t=WatchProtocol.str(m,"t");
    final String cmd=WatchProtocol.str(m,"cmd"),nid=WatchProtocol.str(m,"id");
    switch(t){
      case "sync":
        MAIN.post(()->{if(instance!=this)return;List<NoteSnap> s=snapshot();MediaSnap ms=mediaSnap();post(()->sync(p,s,ms));});
        break;
      case "media":if(cmd!=null)MAIN.post(()->media(cmd));break;
      case "find":MAIN.post(this::find);break;
      case "dismiss":if(nid!=null)MAIN.post(()->{LiveHub.Note n=byId.get(nid);if(n!=null)hub.dismiss(n);});break;
      case "open":if(nid!=null)MAIN.post(()->open(nid));break;
      default:break;
    }
  }

  void sync(Peer p,List<NoteSnap> list,MediaSnap media){
    if(p.closed||!p.conn.secure())return;
    ArrayList<Map<String,Object>> notes=new ArrayList<>();HashMap<String,String> known=new HashMap<>();
    for(NoteSnap n:list){notes.add(WatchProtocol.note(n.id,n.app,n.title,n.text,n.time));known.put(n.id,n.sig());}
    seal(p,WatchProtocol.notes(notes));
    p.known=known;p.synced=true;
    seal(p,status(media));
    prefs(this).edit().putLong("last_sync",System.currentTimeMillis()).apply();
    publish(state,code,ownerConfirmed);   // last sync changed
  }

  void deltas(List<NoteSnap> list){
    for(Peer p:peers.values()){
      if(p.closed||!p.conn.secure()||!p.synced)continue;
      HashMap<String,String> now=new HashMap<>();int arrivals=0;
      for(NoteSnap n:list){
        String sig=n.sig(),old=p.known.get(n.id);now.put(n.id,sig);
        if(!sig.equals(old)){seal(p,WatchProtocol.note(n.id,n.app,n.title,n.text,n.time));if(old==null)arrivals++;}
      }
      for(String gone:p.known.keySet())if(!now.containsKey(gone))seal(p,WatchProtocol.gone(gone));
      p.known=now;
      if(arrivals>0)alert(p,list.size());
    }
  }

  void statusAll(MediaSnap media){
    Map<String,Object> s=null;
    for(Peer p:peers.values())if(!p.closed&&p.conn.secure()&&p.synced){if(s==null)s=status(media);seal(p,s);}
  }

  /** Worker: battery, the next timed event within 12 hours, and what's playing. */
  Map<String,Object> status(MediaSnap media){
    if(batteryLevel<0){
      Intent b=registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
      if(b!=null){batteryLevel=battery(b);batteryCharging=charging(b);}
    }
    long now=System.currentTimeMillis();
    if(now-calendarAt>STATUS_EVERY-10_000){
      calendarAt=now;eventTitle=null;eventWhen=0;
      try{
        if(calendar==null)calendar=new CalendarFeed(this);
        if(calendar.permitted()){
          calendar.load();
          for(CalendarFeed.Event e:calendar.last)if(!e.allDay&&e.begin>=now&&e.begin<=now+12*3600_000L){eventTitle=e.title;eventWhen=e.begin;break;}
        }
      }catch(RuntimeException e){Log.w(TAG,"Calendar unavailable for the watch");}
    }
    String et=eventTitle!=null&&eventWhen>=now?eventTitle:null;
    return WatchProtocol.status(Math.max(0,batteryLevel),batteryCharging,et,eventWhen,media==null?null:media.title,media==null?null:media.artist,media!=null&&media.playing,media==null?null:media.app);
  }

  /** Main thread: play, pause, next or previous on the active media session. */
  void media(String cmd){
    LiveHub.Media m=hub.media();MediaController c=m!=null&&m.controller!=null?m.controller:hub.active;
    if(c==null)return;
    try{
      MediaController.TransportControls t=c.getTransportControls();
      switch(cmd){case "play":t.play();break;case "pause":t.pause();break;case "next":t.skipToNext();break;case "prev":t.skipToPrevious();break;default:break;}
    }catch(RuntimeException e){Log.w(TAG,"Media command failed");}
  }

  /** Main thread: opens what the notification opens. Unlocked, it opens now; locked, a notification waits for a tap. */
  void open(String nid){
    LiveHub.Note n=byId.get(nid);if(n==null||n.intent==null)return;
    PowerManager pm=getSystemService(PowerManager.class);KeyguardManager km=getSystemService(KeyguardManager.class);
    boolean unlocked=pm!=null&&pm.isInteractive()&&km!=null&&!km.isKeyguardLocked();
    if(unlocked){
      try{
        ActivityOptions o=ActivityOptions.makeBasic();
        if(Build.VERSION.SDK_INT>=36)o.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS);
        else if(Build.VERSION.SDK_INT>=34)o.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
        n.intent.send(this,0,null,null,null,null,o.toBundle());
        if(n.autoCancel)hub.dismiss(n);
        return;
      }catch(PendingIntent.CanceledException e){return;}
      catch(RuntimeException e){/* fall through to the tap-to-open notification */}
    }
    try{
      Notification h=new Notification.Builder(this,HANDOFF_CHANNEL).setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
        .setContentTitle("Continue on phone").setContentText(n.app+(n.title.isEmpty()?"":" · "+n.title))
        .setContentIntent(n.intent).setAutoCancel(true).setCategory(Notification.CATEGORY_REMINDER).setTimeoutAfter(10*60_000L).build();
      getSystemService(NotificationManager.class).notify(HANDOFF,h);
    }catch(RuntimeException e){Log.w(TAG,"Could not post the handoff notification");}
  }

  // ---------------- Find my phone (main thread) ----------------

  MediaPlayer player;int restoreVolume=-1;AudioFocusRequest focus;
  final Runnable findTimeout=this::stopFind;

  /** Rings the default alarm at full alarm volume and vibrates for ten seconds. A second "find" stops it. */
  void find(){
    if(finding){stopFind();return;}
    finding=true;
    AudioManager am=getSystemService(AudioManager.class);
    AudioAttributes attrs=new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
    try{
      restoreVolume=am.getStreamVolume(AudioManager.STREAM_ALARM);
      am.setStreamVolume(AudioManager.STREAM_ALARM,am.getStreamMaxVolume(AudioManager.STREAM_ALARM),0);
      focus=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(attrs).build();am.requestAudioFocus(focus);
    }catch(RuntimeException e){restoreVolume=-1;}
    Uri u=RingtoneManager.getActualDefaultRingtoneUri(this,RingtoneManager.TYPE_ALARM);
    if(u==null)u=RingtoneManager.getActualDefaultRingtoneUri(this,RingtoneManager.TYPE_RINGTONE);
    if(u==null)u=RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
    try{
      MediaPlayer mp=new MediaPlayer();player=mp;
      mp.setAudioAttributes(attrs);mp.setDataSource(this,u);mp.setLooping(true);
      mp.setOnPreparedListener(x->{if(player==x)x.start();});
      mp.setOnErrorListener((x,w,e)->true);
      mp.prepareAsync();
    }catch(Exception e){Log.w(TAG,"Could not play the find sound");if(player!=null){player.release();player=null;}}
    try{
      Vibrator v=Haptics.vibrator(this);
      if(v!=null&&v.hasVibrator()){
        VibrationEffect effect=VibrationEffect.createWaveform(new long[]{0,700,500},0);
        if(Build.VERSION.SDK_INT>=33)v.vibrate(effect,VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM));else v.vibrate(effect,attrs);
      }
    }catch(RuntimeException ignored){}
    MAIN.removeCallbacks(findTimeout);MAIN.postDelayed(findTimeout,FIND_FOR);
    refreshNotification();publish(state,code,ownerConfirmed);
  }
  void stopFind(){
    MAIN.removeCallbacks(findTimeout);
    if(!finding)return;
    finding=false;
    MediaPlayer mp=player;player=null;
    if(mp!=null)try{mp.stop();}catch(RuntimeException ignored){}finally{mp.release();}
    try{Vibrator v=Haptics.vibrator(this);if(v!=null)v.cancel();}catch(RuntimeException ignored){}
    AudioManager am=getSystemService(AudioManager.class);
    try{if(restoreVolume>=0)am.setStreamVolume(AudioManager.STREAM_ALARM,restoreVolume,0);if(focus!=null)am.abandonAudioFocusRequest(focus);}catch(RuntimeException ignored){}
    restoreVolume=-1;focus=null;
    refreshNotification();publish(state,code,ownerConfirmed);
  }

  // ---------------- State ----------------

  /** Worker: works out the state from the links and tells the UI and the notification. */
  void publishState(){
    if(instance!=this)return;
    State s;String c=null;boolean confirmed=false;
    if(!permitted(this))s=State.NO_PERMISSION;
    else if(!bluetoothOn())s=State.NO_BLUETOOTH;
    else{
      s=State.ADVERTISING;
      for(Peer p:peers.values()){
        String pc=p.conn.code();
        if(pc!=null){s=State.PAIRING;c=pc;confirmed=p.conn.ownerConfirmed();break;}
        if(p.conn.secure())s=State.PAIRED;
        else if(s==State.ADVERTISING)s=State.CONNECTED;
      }
    }
    boolean changed=s!=state||!Objects.equals(c,code)||confirmed!=ownerConfirmed;
    if(!changed)return;
    if(s!=state)Log.i(TAG,"Watch link: "+s);
    publish(s,c,confirmed);
    MAIN.post(this::refreshNotification);
  }

  /** What the watch shows as this phone's name: the model, never the owner-given device name. */
  static String shortName(){
    String m=Build.MODEL==null?"":Build.MODEL.trim().toUpperCase(Locale.ROOT);
    if(m.startsWith("SM-S938"))return "S25 Ultra";
    if(m.startsWith("SM-S937"))return "S25 Edge";
    if(m.startsWith("SM-S936"))return "S25+";
    if(m.startsWith("SM-S931"))return "S25";
    String raw=Build.MODEL==null?"":Build.MODEL.trim();
    if(raw.isEmpty())return "Android";
    return raw.length()>20?raw.substring(0,20):raw;
  }
}
