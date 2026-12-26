package com.robot999.xiaomotest;

import android.annotation.SuppressLint;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.Context;
import android.os.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import org.json.JSONObject;
import org.json.JSONException;
import static com.robot999.xiaomotest.BleCompat.Setup.Op;

@SuppressLint("MissingPermission")
@SuppressWarnings("deprecation")
final class CarLink {
    interface View {
        void render();
        boolean foreground();
        void found(BluetoothDevice device, String name, int rssi);
        void scanEnded(String status);
    }
    private static final UUID SERVICE=UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e"),
            RX=UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e"),
            TX=UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e"),
            CCCD=UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    enum Phase { OFF, PAIR, CONNECT, DISCOVER, BOND, MTU, SUBSCRIBE, CHECK, ONLINE, CLOSING }
    private final Context context;
    private final View view;
    final BluetoothAdapter radio;
    final BleDiagnostics ble;
    final Handler main=new Handler(Looper.getMainLooper());
    private BluetoothLeScanner scanner;
    private ScanCallback scan;
    private static final BleCompat.ScanBudget scanBudget=new BleCompat.ScanBudget();
    private String verifiedAddress="",verifiedName="";
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic rx,tx;
    Phase phase=Phase.OFF;
    String deviceName="",status="请先连接小车",notice="";
    Drive drive=new Drive();
    ScopeData scope=new ScopeData();
    int retries;
    private Runnable retryTask;
    private Runnable tapTimer;
    private boolean driveWriteInFlight;
    private long queuedStopAt=-1;
    private int queuedStopSeq;
    private boolean d802;
    private boolean defaultForwardApplied;
    boolean isD802(){return d802 && online();}
    // Six-channel board: M1/M2 wheels as before, M3 lift, M4 large arm, M5 small arm, M6 gripper.
    final ArmJog jog=new ArmJog();
    final int[] armMa={-1,-1,-1,-1};
    boolean isSix(){return online() && drive.six;}
    boolean armReady(){return canHold() && drive.six && !jog.held() && drive.held==0;}
    private void armNotice(String why){
        message("机械臂未动作 · "+why);log("机械臂",notice,false);view.render();
    }
    boolean armPress(int axis,int direction,long eventTime){
        if(!canHold() || !drive.six || jog.held())return false;
        long age=SystemClock.uptimeMillis()-eventTime;
        if(age<0 || age>=ArmJog.FIRST_WRITE_MS){armNotice("触摸已过期");return false;}
        if(!ArmJog.fits(payload)){armNotice("蓝牙包过小");return false;}
        if(!jog.press(drive,now(),age,axis,direction,payload)){
            armNotice((drive.armBad&(1<<axis))!=0?ArmJog.NAMES[axis]+"通道被保护隔离":"请等车轮停稳并确认已恢复遥控");
            return false;
        }
        message("");sendArm(now());view.render();return true;
    }
    private void sendArm(long t){
        if(!jog.held() || writing || current!=null || !queue.isEmpty())return;
        send(jog.next(drive,t));
    }
    void armRelease(){endArm("松开或取消");}
    private void endArm(String why){
        if(!jog.held())return;
        int axis=jog.axis,dir=jog.dir,seq=jog.sequence;
        boolean submitted=jog.submitted();
        long elapsed=jog.elapsed(now());
        jog.release();
        // Never leave a lease running once the finger has gone.
        if(online() && submitted)send(Drive.STOP);
        if(submitted)log("机械臂",ArmJog.NAMES[axis]+(dir>0?" +":" −")+" · 末包 #"+seq+" · "+why+
            " · 按下至请求停止 "+elapsed+" ms（手机计时）",false);
        view.render();
    }
    boolean changeMode(boolean single,int duration){
        if(!isD802() || !canEnable() || !drive.selectSingle(single,duration))return false;
        log("方向模式",(single?"限时点动 "+drive.tapMs()+" ms":"长按续发")+" · 前进 "+drive.forwardLevel()+" 档",false);
        view.render();return true;
    }
    boolean powerFits(){return Drive.enhancedFits(payload);}
    boolean changeForward(int level){
        if(!isD802() || !canEnable() || !drive.selectForward(level,now(),payload))return false;
        log("前进力度","选择 "+level+" 档 · 前进 PWM 上限 "+drive.forwardCeiling(level)+"%",false);
        view.render();return true;
    }
    private String lastScopeDevice="";
    private final RailEvidence rail=new RailEvidence();
    private final SampleQuality.Log sampleLog=(msg,fault)->log("电流采样",msg,fault);
    private long lastProtection=-5000, lastClipLog=-5000;
    private String launchFault="";
    private boolean requestedPhy;
    private int previousBad;
    private Drive.Lines lines;
    private int payload,mappingStep,request,session,left,right;
    private BleCompat.Setup setup;
    private String statusQuery;
    private boolean mtuKnown,mtuFallback,initialWritten,discoveryRetried;
    private long connectedAt;
    private long deadline,started,writeAt,pingAt,mapDeadline,keepAt,noticeUntil;
    private boolean bonding,writing;
    private PairingGate pairing;
    private SubscriptionCheck subscription;
    private BluetoothDevice pairDevice;
    private long requestedAt,bondedAt;
    private static final String PAIR_HINT="请确认系统配对。如未弹窗，请下拉通知栏";
    private final ArrayDeque<String> queue=new ArrayDeque<>();
    private byte[] current;
    private int offset;
    private String active="";
    int wheelLeft,wheelRight;
    private int mv1=-1,mv2=-1,cool,driftMask,invalidMask;
    private int lastBad;
    private long voltsAt;
    private static final String DIAG="{\"action\":\"acs\",\"diag\":1,\"req\":1}\n";
    private static long now(){ return SystemClock.elapsedRealtime(); }
    CarLink(Context c,View v) {
        context=c.getApplicationContext(); view=v;
        ble=new BleDiagnostics(context);
        BluetoothManager manager=context.getSystemService(BluetoothManager.class);
        radio=manager==null ? null : manager.getAdapter();
    }
    boolean online(){return phase==Phase.ONLINE;}
    boolean setting(){return mappingStep!=0;}
    boolean active(){return phase!=Phase.OFF;}
    boolean canHold(){return online() && !setting() && drive.allowed(now());}
    boolean canRecover(){return online() && !setting() && drive.canRecover(now());}
    boolean canEnable(){return online() && !setting() && drive.canPrepare(now());}
    void scanIssue(String msg){RunHistory.record(context,"","蓝牙扫描",msg,true);}
    private void log(String type,String msg,boolean error){
        RunHistory.record(context,deviceName,type,msg,error);
    }
    private void scanFailed(String msg){stopScan();scanIssue(msg);view.scanEnded(msg);}
    boolean scanning(){return scan!=null;}
    void scan() {
        stopScan();
        ScanCallback cb=new ScanCallback(){
            final Map<String,String> names=new HashMap<>();
            final Set<String> rejected=new HashSet<>();
            @Override public void onBatchScanResults(List<ScanResult> results){
                if(results!=null)for(ScanResult r:results)onScanResult(0,r);
            }
            @Override public void onScanResult(int t,ScanResult r) {
                main.post(()->{
                    if (scan!=this || r==null) return;
                    try {
                        BluetoothDevice device=r.getDevice();
                        ScanRecord record=r.getScanRecord();
                        String address=device.getAddress(),n=record==null?null:record.getDeviceName();
                        if(!BleCompat.shortName(n)){
                            if(!BleCompat.motorName(n)){
                                rejected.add(address);
                                if(names.remove(address)!=null)view.found(device,null,0);
                                return;
                            }
                            rejected.remove(address);
                        }
                        if(rejected.contains(address))return;
                        boolean nus=record!=null && record.getServiceUuids()!=null &&
                            record.getServiceUuids().contains(new ParcelUuid(SERVICE));
                        String known=names.get(address);
                        if(known==null && address.equals(verifiedAddress))known=verifiedName;
                        String label=BleCompat.scanLabel(n,BleCompat.shortName(n)?device.getName():null,nus,known,address);
                        if(label!=null){
                            names.put(address,label);
                            view.found(device,label,r.getRssi());
                        }
                    } catch(SecurityException e){scanFailed("请允许附近设备权限");}
                });
            }
            @Override public void onScanFailed(int code){
                main.post(()->{if(scan==this)scanFailed("扫描失败 "+code+"，请稍后重试");});
            }
        };
        try {
            scanner=radio.getBluetoothLeScanner();
            if(scanner==null){scanFailed("请开启手机蓝牙");return;}
            long wait=scanBudget.waitMs(now());
            if(wait>0){view.scanEnded("扫描过于频繁，请 "+((wait+999)/1000)+" 秒后再试");return;}
            scan=cb;
            scanner.startScan(null,new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),cb);
            main.postDelayed(()->{if(scan==cb){stopScan();view.scanEnded("扫描结束");}},12000);
        } catch(RuntimeException e){scanFailed("无法扫描，请检查蓝牙和附近设备权限");}
    }
    void stopScan(){
        ScanCallback prior=scan; scan=null;
        try { if(prior!=null && scanner!=null) scanner.stopScan(prior); } catch(RuntimeException ignored){}
        scanner=null;
    }
    void connect(BluetoothDevice device,String name){
        stopScan();
        if(active()) return;
        drive=new Drive(); lines=new Drive.Lines();
        defaultForwardApplied=false;jog.release();java.util.Arrays.fill(armMa,-1);
        rail.reset();launchFault="";previousBad=0;lastProtection=lastClipLog=-5000;requestedPhy=false;
        try{
            String address=device.getAddress();
            d802=Drive.isD802(name,address);
            // A new Drive uses press-and-hold. The D802 mode button opts into a bounded tap.
            ble.start(address,name);
            if(!address.equals(lastScopeDevice))scope=new ScopeData();
            lastScopeDevice=address;
        }
        catch(SecurityException e){scanIssue("无法读取设备，请允许附近设备权限");view.scanEnded("蓝牙权限不足");return;}
        payload=20; bonding=false; notice=""; deviceName=name; wheelLeft=wheelRight=cool=lastBad=invalidMask=driftMask=0;mv1=mv2=-1;voltsAt=0;
        retries=0;mtuFallback=false;
        try{
            int state=device.getBondState();
            if(PairingGate.pairFirst(Build.VERSION.SDK_INT,state==BluetoothDevice.BOND_BONDED)){
                // Starting the bond locally makes the user-initiated pairing visible to Android.
                // No GATT client competes with the OS while the user answers the pairing request.
                pairDevice=device;
                boolean pending=state==BluetoothDevice.BOND_BONDING;
                pairing=new PairingGate(now(),pending);
                stage(Phase.PAIR,PAIR_HINT,PairingGate.LIMIT_MS);
                if(!pending && !device.createBond() && device.getBondState()==BluetoothDevice.BOND_NONE){
                    fail("手机未发起配对，请在系统蓝牙设置中配对后重试");return;
                }
                main.post(pairTick);
                return;
            }
        }catch(RuntimeException e){fail("无法发起系统配对，请检查蓝牙权限");return;}
        startGatt(device);
    }
    private final Runnable pairTick=new Runnable(){
        @Override public void run(){
            if(phase!=Phase.PAIR || pairing==null || pairDevice==null)return;
            try{
                int state=pairDevice.getBondState();
                boolean ready=state==BluetoothDevice.BOND_BONDED;
                switch(pairing.check(now(),ready,state==BluetoothDevice.BOND_BONDING,view.foreground())){
                    case OPEN:
                        BluetoothDevice device=pairDevice;
                        pairDevice=null;pairing=null;
                        startGatt(device);
                        return;
                    case NOT_STARTED: fail("未发起配对，请在系统蓝牙设置中配对后重试");return;
                    case TIMEOUT: fail(ready?"已配对，返回小墨后请重新连接":"配对超时，请下拉通知栏确认蓝牙配对");return;
                    case CANCELLED: fail("系统配对未完成，请重连并确认配对通知");return;
                    default: main.postDelayed(this,160);
                }
            }catch(RuntimeException e){fail("配对状态读取失败，请检查蓝牙权限");}
        }
    };
    boolean pairingNow(){return phase==Phase.PAIR || phase==Phase.BOND && bonding;}
    private void startGatt(BluetoothDevice device){
        setup=new BleCompat.Setup();rx=tx=null;
        payload=20;mtuKnown=initialWritten=discoveryRetried=false;statusQuery=null;
        stage(Phase.CONNECT,"正在连接小车…",10000);
        openGatt(device);
    }
    private void openGatt(BluetoothDevice device){
        if(phase!=Phase.CONNECT || now()>=deadline){fail("连接超时，请重试");return;}
        try {
            gatt=device.connectGatt(context,false,callbacks,BluetoothDevice.TRANSPORT_LE);
            if(gatt==null){fail("无法连接，请重试");return;}
            main.post(tick);
        } catch(RuntimeException e){ fail("连接失败，请检查蓝牙权限"); }
    }
    private boolean retryInitial(BluetoothGatt src,int code,int state){
        if(state!=BluetoothProfile.STATE_DISCONNECTED)return false;
        int delay=ConnectRetry.delay(phase==Phase.CONNECT,code,retries,deadline-now());
        if(delay<0)return false;
        BluetoothDevice device=src.getDevice();
        main.removeCallbacks(tick);
        gatt=null;
        try{src.close();}catch(RuntimeException ignored){}
        retries++;
        ble.retry(code);
        log("蓝牙重试","建链失败 GATT "+code+"，自动重试",true);
        status="正在重试蓝牙连接 "+retries+"/3…";
        android.util.Log.i("XmWheels","initial GATT 133 retry "+retries);
        view.render();
        retryTask=()->{retryTask=null;if(phase==Phase.CONNECT && gatt==null)openGatt(device);};
        main.postDelayed(retryTask,delay);
        return true;
    }
    void pauseConnect(){if(phase==Phase.CONNECT)fail("已取消连接");}
    private void stage(Phase p,String msg,int ms){
        phase=p; status=msg; started=now(); deadline=started+ms;
        ble.stage(p.name(),msg);
        view.render();
    }
    void close(){
        if(phase==Phase.PAIR){fail("已取消连接");return;}
        if(online() || phase==Phase.CHECK){
            lock("");
            if(gatt!=null) stage(Phase.CLOSING,"正在断开…",400);
        } else fail("已断开连接");
    }
    void destroy(){
        stopScan(); fail("已断开连接"); main.removeCallbacksAndMessages(null);
    }
    private void fail(String msg){
        cancelTimer();
        driveWriteInFlight=false;queuedStopAt=-1;
        d802=false;defaultForwardApplied=false;jog.release();
        scope.quality.disconnected(sampleLog);
        if(active()){
            boolean intended=msg.equals("已断开连接") || msg.equals("已取消连接");
            log(intended?"连接":"蓝牙故障",msg,!intended);
        }
        main.removeCallbacks(tick);
        main.removeCallbacks(pairTick);pairDevice=null;pairing=null;
        if(retryTask!=null){main.removeCallbacks(retryTask);retryTask=null;}
        if(online() && msg.contains("超时"))scope.event(now(),msg);
        BluetoothGatt old=gatt; gatt=null;
        drive=new Drive(); rx=tx=null; mappingStep=session=0;
        writing=false; current=null; queue.clear(); active=""; notice=""; offset=0;
        if(old!=null){
            try{old.disconnect();}catch(RuntimeException ignored){}
            try{old.close();}catch(RuntimeException ignored){}
        }
        stage(Phase.OFF,msg,0);
    }
    private void dispatch(BluetoothGatt src,Runnable r){
        main.post(()->{if(gatt==src) try{r.run();}catch(RuntimeException e){fail("蓝牙操作失败，请重连");}});
    }
    private final BluetoothGattCallback callbacks=new BluetoothGattCallback(){
        @Override public void onConnectionStateChange(BluetoothGatt src,int code,int state){
            dispatch(src,()->{
                if(retryInitial(src,code,state))return;
                if(code!=0 && phase!=Phase.CLOSING)ble.error(code);
                if(code!=0 || state==BluetoothProfile.STATE_DISCONNECTED){
                    if(phase==Phase.BOND && bonding){
                        fail("配对中断，请重连并确认系统配对通知"+(code==0?"":" · "+code));return;
                    }
                    fail(phase==Phase.CLOSING ? "已断开连接" : "连接已断开，请重新连接"+(code==0?"":" · "+code));return;
                }
                if(state==BluetoothProfile.STATE_CONNECTED && phase==Phase.CONNECT){
                    connectedAt=now();
                    stage(Phase.DISCOVER,"正在识别电机板…",8500);
                    setup.queue(Op.DISCOVER,connectedAt+200);
                }
            });
        }
        @Override public void onServicesDiscovered(BluetoothGatt src,int code){
            dispatch(src,()->{
                if((phase!=Phase.DISCOVER && phase!=Phase.BOND) || !setup.completed(Op.DISCOVER))return;
                if((code==133 || code==BluetoothGatt.GATT_FAILURE) && !discoveryRetried && deadline-now()>800){
                    discoveryRetried=true;
                    ble.setupRetry();
                    setup.queue(Op.DISCOVER,now()+350);
                    return;
                }
                BluetoothGattService s=src.getService(SERVICE);
                if(s!=null){rx=s.getCharacteristic(RX); tx=s.getCharacteristic(TX);}
                ble.profile(code,s!=null,rx,tx);
                if(code!=0){fail("蓝牙服务发现失败 · "+code+"，请重连");return;}
                if(rx==null || tx==null || tx.getDescriptor(CCCD)==null ||
                  (rx.getProperties() & BluetoothGattCharacteristic.PROPERTY_WRITE)==0 ||
                  (tx.getProperties() & BluetoothGattCharacteristic.PROPERTY_NOTIFY)==0){
                    fail("设备不支持小墨电机协议");return;
                }
                waitBond(src.getDevice().getBondState());
            });
        }
        @Override public void onPhyRead(BluetoothGatt src,int txPhy,int rxPhy,int code){
            if(code==0)dispatch(src,()->ble.phy(txPhy,rxPhy));
        }
        @Override public void onPhyUpdate(BluetoothGatt src,int txPhy,int rxPhy,int code){
            if(code==0)dispatch(src,()->ble.phy(txPhy,rxPhy));
        }
        @Override public void onMtuChanged(BluetoothGatt src,int mtu,int code){
            dispatch(src,()->{
                if(phase!=Phase.MTU && phase!=Phase.BOND && phase!=Phase.DISCOVER)return;
                if(code==0 && BleCompat.validMtu(mtu)){
                    payload=BleCompat.payload(mtu);mtuKnown=true;
                    ble.mtu(mtu,code);
                }else if(phase==Phase.MTU)ble.mtu(mtu,code);
                if(phase==Phase.MTU)subscribe();
            });
        }
        @Override public void onDescriptorWrite(BluetoothGatt src,BluetoothGattDescriptor d,int code){
            dispatch(src,()->{
                if(phase!=Phase.SUBSCRIBE || !ourDescriptor(d) || !setup.completed(Op.WRITE_CCCD))return;
                ble.subscribed(code);
                SubscriptionCheck.Action step=subscription.written(code,src.getDevice().getBondState()==BluetoothDevice.BOND_BONDED);
                if(step==SubscriptionCheck.Action.READ){
                    status="正在核对车板的通知订阅…";view.render();
                    setup.queue(Op.READ_CCCD,now());
                    return;
                }
                if(step!=SubscriptionCheck.Action.READY){fail("状态订阅失败 · "+code+"，请检查配对和主板订阅容量");return;}
                ScopeData prior=scope;
                scope=new ScopeData();
                scope.inheritAlarm(prior);
                scope.graphGap=BleCompat.graphGap(payload);
                ble.samples(scope.quality);
                statusQuery=BleCompat.status(payload);
                ble.transport(payload,mtuFallback);
                stage(Phase.CHECK,"正在核对小车状态…",5500);
                pingAt=now()+250;
                send(statusQuery);
                send(Drive.MAP);
            });
        }
        @Override public void onDescriptorRead(BluetoothGatt src,BluetoothGattDescriptor d,int code){
            onDescriptorRead(src,d,code,d.getValue());
        }
        @Override public void onDescriptorRead(BluetoothGatt src,BluetoothGattDescriptor d,int code,byte[] value){
            final byte[] bytes=value==null?null:value.clone();
            dispatch(src,()->{
                if(phase!=Phase.SUBSCRIBE || !ourDescriptor(d) || !setup.completed(Op.READ_CCCD))return;
                if(subscription.read(code,src.getDevice().getBondState()==BluetoothDevice.BOND_BONDED,bytes)
                        !=SubscriptionCheck.Action.CONFIRM){
                    fail("订阅返回 8，未能确认通知已启用 · 读取 "+code);return;
                }
                ble.reconfirm();
                android.util.Log.i("XmWheels","CCCD 8, verified 0100, confirming once");
                setup.queue(Op.WRITE_CCCD,now());
            });
        }
        @Override public void onCharacteristicWrite(BluetoothGatt src,BluetoothGattCharacteristic c,int code){
            if(!RX.equals(c.getUuid()))return;
            dispatch(src,()->{
                if(!writing || !sameCharacteristic(c,rx))return;
                writing=false;
                driveWriteInFlight=false;
                ble.write(code,Math.max(0,now()-writeAt));
                if(code!=0){fail("小车未接受写入，请重新连接 · "+code);return;}
                if(online() && drive.tapDue(drive.token(),now())){
                    endGesture(false,"限时");
                    return;
                }
                if(current!=null && offset>=current.length){
                    if(phase==Phase.CHECK && active.equals(statusQuery))initialWritten=true;
                    current=null;active="";
                }
                if(phase==Phase.CLOSING && current==null && queue.isEmpty()){fail("已断开连接");return;}
                pump();
                // If this press was waiting behind another GATT operation,
                // do not wait another UI tick. Release has already cleared held.
                if(canHold() && drive.waitingForMotion())sendMotion(now());
            });
        }
        @Override public void onCharacteristicChanged(BluetoothGatt src,BluetoothGattCharacteristic c,byte[] b){
            if(!TX.equals(c.getUuid()) || b==null)return;
            byte[] copy=b.clone();
            dispatch(src,()->{
                if((online() || phase==Phase.CHECK) && sameCharacteristic(c,tx))
                    lines.feed(copy,CarLink.this::line);
            });
        }
        @Override public void onCharacteristicChanged(BluetoothGatt src,BluetoothGattCharacteristic c){
            onCharacteristicChanged(src,c,c.getValue());
        }
    };
    private static boolean sameCharacteristic(BluetoothGattCharacteristic actual,BluetoothGattCharacteristic expected){
        if(actual==null || expected==null)return false;
        if(actual==expected)return true;
        BluetoothGattService a=actual.getService(),b=expected.getService();
        return a!=null && b!=null && SERVICE.equals(a.getUuid()) && a.getInstanceId()==b.getInstanceId() &&
            actual.getUuid().equals(expected.getUuid()) && actual.getInstanceId()==expected.getInstanceId();
    }
    private boolean ourDescriptor(BluetoothGattDescriptor d){
        return d!=null && CCCD.equals(d.getUuid()) && sameCharacteristic(d.getCharacteristic(),tx);
    }
    private void waitBond(int state){
        bondedAt=state==BluetoothDevice.BOND_BONDED?now():-1;
        requestedAt=-1;bonding=state==BluetoothDevice.BOND_BONDING;
        long remaining=connectedAt+PairingGate.LIMIT_MS-now();
        if(remaining<=0){fail("系统配对等待超时，请重连");return;}
        stage(Phase.BOND,bondedAt>=0?"正在确认配对…":PAIR_HINT,(int)remaining);
    }
    private void bond(long t){
        BluetoothDevice dev=gatt.getDevice();
        int state=dev.getBondState();
        if(state==BluetoothDevice.BOND_BONDED){
            if(bondedAt<0)bondedAt=t;
            if(t-bondedAt<350)return;
            if(rx==null){
                stage(Phase.DISCOVER,"正在识别已配对的电机板…",6500);
                return;
            }
            stage(Phase.MTU,"正在协商蓝牙连接…",3000);
            if(mtuKnown || mtuFallback){subscribe();return;}
            if(!gatt.requestMtu(247))subscribe();
            return;
        }
        bondedAt=-1;
        if(state==BluetoothDevice.BOND_BONDING){
            if(!bonding){bonding=true;status=PAIR_HINT;view.render();}
        }else if(state==BluetoothDevice.BOND_NONE && !bonding && t-started>850){
            bonding=true;requestedAt=t;status=PAIR_HINT;view.render();
            if(!dev.createBond() && dev.getBondState()==BluetoothDevice.BOND_NONE)fail("请重新连接并完成系统配对");
        }else if(state==BluetoothDevice.BOND_NONE && bonding && (requestedAt<0 || t-requestedAt>3500))
            fail("未完成配对，请重连并确认系统配对通知");
    }
    private void subscribe(){
        stage(Phase.SUBSCRIBE,"正在订阅小车状态…",4500);
        subscription=new SubscriptionCheck();
        if(!gatt.setCharacteristicNotification(tx,true)){fail("手机未启用蓝牙通知，请重连");return;}
        setup.queue(Op.WRITE_CCCD,now());
    }
    private void setupStep(long t){
        Op op=setup.ready(t);
        if(op==null){
            if(phase==Phase.DISCOVER && setup.pending(Op.DISCOVER) &&
                gatt.getDevice().getBondState()==BluetoothDevice.BOND_BONDING)
                waitBond(BluetoothDevice.BOND_BONDING);
            return;
        }
        boolean accepted,transientFailure=true;
        int code=-1;
        if(op==Op.DISCOVER){
            if(gatt.getDevice().getBondState()==BluetoothDevice.BOND_BONDING){
                waitBond(BluetoothDevice.BOND_BONDING);return;
            }
            accepted=gatt.discoverServices();
        }else{
            BluetoothGattDescriptor c=tx.getDescriptor(CCCD);
            if(gatt.getDevice().getBondState()!=BluetoothDevice.BOND_BONDED){
                fail("订阅前配对已断开，请检查系统配对");return;
            }
            if(op==Op.READ_CCCD){
                // Do not accept the previous local write buffer as a remote readback.
                if(Build.VERSION.SDK_INT<33)c.setValue(new byte[0]);
                accepted=gatt.readDescriptor(c);
            }else if(Build.VERSION.SDK_INT>=33){
                code=gatt.writeDescriptor(c,BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                accepted=code==BluetoothStatusCodes.SUCCESS;
                transientFailure=code==BluetoothStatusCodes.ERROR_GATT_WRITE_REQUEST_BUSY;
            }else{
                accepted=c.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) && gatt.writeDescriptor(c);
            }
        }
        if(!setup.submitted(accepted,transientFailure,t)){
            fail((op==Op.DISCOVER?"服务发现":op==Op.READ_CCCD?"订阅读回":"通知订阅")+"未提交"+(code<0?"":" · "+code)+"，请重连");
        }else if(!accepted)ble.setupRetry();
    }
    private void retryWithoutMtu(){
        // No second ATT transaction while Android may still own the MTU request.
        // The first status write has not been submitted yet. Discard this GATT before reopening.
        BluetoothGatt old=gatt;
        BluetoothDevice device=old.getDevice();
        if(mtuFallback || !view.foreground() || device.getBondState()!=BluetoothDevice.BOND_BONDED){
            fail("蓝牙 MTU 协商超时，请重连");return;
        }
        mtuFallback=true;gatt=null;
        try{old.disconnect();}catch(RuntimeException ignored){}
        try{old.close();}catch(RuntimeException ignored){}
        log("蓝牙重试","MTU 协商未回调，将重新连接一次并使用兼容分包",true);
        stage(Phase.CONNECT,"正在重新连接并使用兼容分包…",10000);
        retryTask=()->{
            retryTask=null;
            if(phase!=Phase.CONNECT || gatt!=null)return;
            if(!view.foreground()){fail("已取消连接");return;}
            startGatt(device);
        };
        main.postDelayed(retryTask,800);
    }
    private void send(String cmd){
        if(cmd==null || gatt==null || rx==null)return;
        if(Drive.safety(cmd)){
            if(Drive.STOP.equals(cmd) && (Drive.LOCK.equals(active)||queue.contains(Drive.LOCK)))return;
            if(Drive.LOCK.equals(cmd))queuedStopAt=-1;
            queue.clear(); current=null; active=""; offset=0;
            queue.addFirst(cmd);
        } else if(!queue.contains(cmd))queue.addLast(cmd);
        pump();
    }
    private void pump(){
        if(writing || gatt==null || rx==null)return;
        if(current==null){
            if(queue.isEmpty())return;
            active=queue.removeFirst();
            current=active.getBytes(StandardCharsets.US_ASCII); offset=0;
        }
        if(Drive.isDrive(active) && (!canHold() || drive.held==0 || drive.timedOut(now()))){
            lock("指令已过期，请重新启用");return;
        }
        if(ArmJog.isJog(active) && (!canHold() || !jog.held())){
            // A stale renewal must never reach the board after release or a fault.
            current=null;active="";offset=0;pump();return;
        }
        if(ArmJog.isJog(active) && current.length>payload){
            current=null;active="";offset=0;endArm("蓝牙包过小");return;
        }
        if(Drive.isDrive(active) && d802 && current.length>payload){
            current=null;active="";offset=0;
            endGesture(false,"蓝牙包过小");
            return;
        }
        if(Drive.isDrive(active) && drive.tapDue(drive.token(),now())){
            // A previous packet may already be driving. Cancel the pending
            // renewal and prioritize STOP, even if the timer callback is late.
            endGesture(false,"限时");return;
        }
        int end=Math.min(current.length,offset+payload);
        byte[] part=Arrays.copyOfRange(current,offset,end);
        try{
            boolean accepted;
            if(Build.VERSION.SDK_INT>=33) accepted=gatt.writeCharacteristic(rx,part,BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)==0;
            else {
                rx.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);rx.setValue(part);
                accepted=gatt.writeCharacteristic(rx);
            }
            if(!accepted){fail("写入中断，连接已关闭");return;}
            writeAt=now();offset=end;writing=true;
            driveWriteInFlight=Drive.isDrive(active);
            if(Drive.STOP.equals(active) && queuedStopAt>=0){
                long delay=writeAt-queuedStopAt;
                queuedStopAt=-1;
                log("停车写入","#"+queuedStopSeq+" · 手机在请求后 "+delay+" ms 受理停车写入，等待车板确认",false);
            }
        }catch(RuntimeException e){fail("蓝牙写入失败，请重连");}
    }
    private void message(String msg){notice=msg;noticeUntil=now()+3100;}
    void lock(String msg){
        cancelTimer();jog.release();
        drive.disarm();mappingStep=0;session=0;
        message(msg);
        if(online() || phase==Phase.CHECK)send(Drive.LOCK);
        if(msg.contains("应答超时") || msg.contains("未收到停车确认"))ble.timeout(msg);
        if(!msg.isEmpty()){
            boolean normal=msg.startsWith("已请求急停") || msg.startsWith("急停已请求") ||
                    msg.equals("已暂停遥控") || msg.equals("已锁定") || msg.startsWith("已连接");
            if(normal || now()-lastProtection>1200)log(normal?"遥控":"遥控中断",msg,!normal);
        }
        view.render();
    }
    void background(){
        if(online() && (drive.recovering || drive.pending || drive.armed || setting() || !drive.locked))lock("已暂停遥控");
    }
    void recover(){
        if(!canRecover())return;
        if(Drive.safety(active) || queue.contains(Drive.LOCK) || queue.contains(Drive.STOP)){
            message("请等停车确认后再点恢复");view.render();return;
        }
        String cmd=drive.beginRecovery(now());
        if(cmd==null)return;
        message("");send(cmd);
        if(!drive.channels)send(DIAG);
        send(statusQuery);
        view.render();
    }
    private void cancelTimer(){
        if(tapTimer!=null){main.removeCallbacks(tapTimer);tapTimer=null;}
    }
    private boolean missed(String why){
        message("上次点按未发车 · "+why);
        log(drive.single()?"点动":"长按续发",notice,false);view.render();return false;
    }
    private boolean samplesReady(long t){
        return scope.fresh(t) && scope.valid==3 && scope.bad==0 && scope.quality.mask()==0 &&
                scope.sample(ScopeData.CURRENT,0,0)!=ScopeData.MISSING &&
                scope.sample(ScopeData.CURRENT,1,0)!=ScopeData.MISSING;
    }
    boolean press(int key,long eventTime){
        if(!canHold() || jog.held())return false;
        Drive owner=drive;
        long age=SystemClock.uptimeMillis()-eventTime;
        if(age<0 || age>=owner.firstWriteMs())return missed("触摸已过期");
        if(d802 || owner.single()){
            if(!owner.tapFits(key,payload))return missed("蓝牙包过小");
            if(!samplesReady(now()))return missed("请检查双轮采样");
        }
        if(owner.single() && (writing || current!=null || !queue.isEmpty()))return missed("蓝牙忙，未排队");
        long t=now();
        if(!owner.hold(key,t,SystemClock.uptimeMillis()-eventTime))return false;
        message("");
        if(owner.single()){
            final long id=owner.token();
            tapTimer=()->{
                // Handler and MotionEvent share the uptime clock. Don't re-test that
                // deadline in elapsedRealtime (rounding could defer STOP by a tick).
                if(owner==drive && online() && owner.liveTap(id))endGesture(false,"限时");
            };
            if(!main.postAtTime(tapTimer,eventTime+owner.tapMs())){
                cancelTimer();owner.release();return missed("无法安排停车");
            }
            // Only the original DOWN may start a timed hold. Later ticks can renew it.
            String packet=owner.next(now());
            if(packet==null){cancelTimer();owner.release();return missed("点动已过期");}
            send(packet);
        }else sendMotion(now());
        view.render(); return owner==drive && owner.held!=0;
    }
    private void sendMotion(long t){
        if((drive.single() && drive.waitingForMotion()) || writing || current!=null || !queue.isEmpty())return;
        if(d802 && !drive.tapFits(drive.held,payload)){
            if(drive.waitingForMotion()){drive.release();missed("蓝牙包过小");}
            else endGesture(false,"蓝牙包过小");
            return;
        }
        // Recheck before the first write if the finger went down during a ping or STOP.
        if(d802 && drive.waitingForMotion() && !samplesReady(t)){
            drive.release();missed("请检查双轮采样");return;
        }
        send(drive.next(t));
    }
    void stopNow(){endGesture(true,"停车键");}
    void release(){endGesture(false,"松开或取消");}
    private void endGesture(boolean explicit,String why){
        if(!explicit && drive.held==0)return;
        cancelTimer();
        int key=drive.held,seq=drive.sequence;
        boolean submitted=drive.lastDrive>=0,single=drive.single(),busy=writing;
        long elapsed=drive.elapsed(now());
        String cmd=drive.stopGesture(explicit);
        if(submitted && busy && Drive.STOP.equals(cmd)){
            queuedStopAt=now();queuedStopSeq=seq;
        }
        if(online() && cmd!=null)send(cmd);
        if(key!=0 && submitted){
            String direction=key==Drive.UP?"前进":key==Drive.DOWN?"后退":key==Drive.LEFT?"左转":"右转";
            if(d802 && key==Drive.UP)direction=drive.forwardSummary();
            log(single?"点动":"长按续发",direction+(single?" · 限时 "+drive.tapMs()+" ms":"")+" · 触摸 "+drive.token()+" · 末包 #"+seq+" · "+why+" · 按下至请求停车 "+elapsed+
                " ms"+(busy?" · 等待在途写入回执":"")+"（手机计时）",false);
        }
        view.render();
    }
    void setWheels(int l,int r){
        if(!canEnable() || Math.abs(l)!=1 || Math.abs(r)!=2)return;
        left=l;right=r; mappingStep=1;session=0;
        request=ThreadLocalRandom.current().nextInt(1,1000000000);
        mapDeadline=now()+4500; message("");
        send(Drive.debug("open","\"level\":1,\"req\":"+request));
        view.render();
    }
    private void mapping(JSONObject j,String event){
        long t=now();
        if("debug_open".equals(event) && mappingStep==1 && j.optInt("req")==request &&
                j.optInt("level")==1 && j.optInt("session")>0){
            session=j.optInt("session");mappingStep=2;keepAt=t+200;
        }else if("mot".equals(event) && mappingStep==2 && drive.maintenance && drive.locked && drive.idle){
            mappingStep=3;send(Drive.save(session,left,right));
        }else if("mapping".equals(event)){
            wheelLeft=j.optInt("left");wheelRight=j.optInt("right");
            if(mappingStep==3 || mappingStep==5){
                if(wheelLeft!=left || wheelRight!=right || j.optInt("valid")!=1){lock("左右轮设置未生效");return;}
                if(mappingStep==3){
                    mappingStep=4;
                    send(Drive.debug("close","\"session\":"+session));
                }else{
                    mappingStep=0;session=0;log("配置","左右轮映射已保存并核对",false);message("已核对左右轮，请点恢复遥控");
                }
            }
        }else if("debug_end".equals(event) && session!=0 && j.optInt("session")==session){
            if(mappingStep!=4 || !"closed".equals(j.optString("reason"))){lock("左右轮设置已中断");return;}
            mappingStep=5;session=0;send(Drive.MAP);send(statusQuery);
        }
    }
    private static int item(JSONObject j,String key,int channel,int lo,int hi){
        org.json.JSONArray a=j.optJSONArray(key);
        return a==null?ScopeData.MISSING:RailEvidence.integer(a.opt(channel),lo,hi);
    }
    private void sensors(JSONObject j){
        long t=now();
        int v1=item(j,"mv",0,0,5000),v2=item(j,"mv",1,0,5000);
        if(v1==ScopeData.MISSING && v2==ScopeData.MISSING)return;
        int z1=item(j,"z",0,0,1),z2=item(j,"z",1,0,1);
        int valid=(z1==1?1:0)|(z2==1?2:0);
        int pk1=item(j,"pk",0,0,150000),pk2=item(j,"pk",1,0,150000);
        int a1=item(j,"a",0,-100000,100000),a2=item(j,"a",1,-100000,100000);
        scope.setThresholds(item(j,"lim",0,400,9000),item(j,"lim",1,400,9000),
                item(j,"hold",0,200,5000),item(j,"hold",1,200,5000));
        scope.boardMs=SampleQuality.counter(j.opt("ms"));
        int bad=RailEvidence.badMask(j.opt("bad")),skip=RailEvidence.skipMask(j.opt("skip"));
        int reported=j.optInt("clip",-1);
        int clip=bad>=0 && (reported<0 || reported>3)?0:RailEvidence.mask(reported,valid,v1,v2,a1,a2);
        scope.push(t,a1,a2,v1,v2,item(j,"pp",0,0,150000),item(j,"pp",1,0,150000),valid,pk1,pk2,clip,bad,skip);
        if(rail.beginClip(clip,t,true))clipEvent(clip,t,reported<0?"双路疑似触底 "+v1+"/"+v2+" mV":wheelName(clip)+" 采样区间触底");
        // The alarm above is independent of the display threshold. Never promote
        // a period-level clip, a skipped startup window or a DMA count into a new trip.
        int missing=(z1<0 || a1==ScopeData.MISSING || v1==ScopeData.MISSING?1:0) |
                    (z2<0 || a2==ScopeData.MISSING || v2==ScopeData.MISSING?2:0);
        scope.quality.frame(t,scope.boardMs,SampleQuality.counter(j.opt("ovf")),scope.graphGap,
            bad,(z1==0?1:0)|(z2==0?2:0),missing,item(j,"why",0,0,4),item(j,"dur",0,0,65535),
            item(j,"why",1,0,4),item(j,"dur",1,0,65535),sampleLog);
        view.render();
    }
    private void clipEvent(int mask,long t,String description){
        lastClipLog=t;
        log("采样触底",description+"，实际电流未知。保持锁定，检查供电、接地及负载。",true);
        if(t-lastProtection>500)scope.event(t,wheelName(mask)+" 采样异常，电流未知");
    }
    private void evidence(JSONObject j,String ev){
        int ch=j.optInt("ch",0);
        int bad=RailEvidence.badMask(j.opt("bad"));
        String why=j.optString("reason","");
        String event="";
        long t=now();
        if("launch_diag".equals(ev)){
            // Delayed diagnostic snapshots must not alter live samples, arming or replay time.
            String detail=LaunchEvidence.describe(why,j.opt("ms"),j.opt("mask"),j.opt("ovf"),(key,i)->{
                org.json.JSONArray pair=j.optJSONArray(key);
                return pair==null?null:pair.opt(i);
            });
            if(!detail.isEmpty())log("驱动快照",detail,true);
            return;
        }
        if("adc_clip".equals(ev) && "low_rail".equals(why)){
            int mask=j.optInt("mask",0);
            if(mask>0 && mask<=3 && rail.beginClip(mask,t,false)){
                clipEvent(mask,t,(mask==3?"双路同步":wheelName(mask))+"触底，连续 "+j.optInt("windows")+" 个窗口");
                view.render();
            }
            return;
        }
        if("stall_stop".equals(ev) && (ch==1 || ch==2)){
            String kind="slow_stall".equals(why)?"堵转":"bus_load_shed".equals(why)?"总线减载":
                        "fast_ocp".equals(why)?(j.optInt("lim_ma")>=12500?"短路保护":"过流"):"保护";
            org.json.JSONArray uv=j.optJSONArray("win_uv");
            int mv=uv!=null && uv.length()>0?(int)Math.round(uv.optDouble(uv.length()-1,-1000)/1000):-1;
            event="M"+ch+" "+kind+"停车"+rail.branch(ch,bad,j.opt("ia"),mv,t);
            if(j.has("ms") && !"bus_load_shed".equals(why))event+="  "+j.optInt("held_ms",j.optInt("ms"))+" ms";
            if(mv>=0)event+="  "+mv+" mV";
        }else if("acs_fault".equals(ev) && (ch==1 || ch==2)){
            event="M"+ch+" 采样异常  "+j.optInt("mv")+" mV";
        }else if("estop".equals(ev) && j.optInt("latched",0)==1){
            String launch=LaunchEvidence.stop(why);
            if(!launch.isEmpty())launchFault=launch;
            switch(why){
                case "bus_ocp":event="总线过流急停"+rail.bus(bad,j.opt("total_ma"),t);break;
                case "ch_ocp":event="单路过流";break;
                case "acs_channel_fault":event="电流反馈异常";break;
                case "adc_fault":event="ADC 采样中断";break;
                case "loop_stall":event="主循环超时";break;
                case "timeout":case "lease_expired":case "lease_timeout":event="控制通信超时";break;
                case "ble_disconnect":event="蓝牙断开保护";break;
                default:
                    event=LaunchEvidence.stop(why);
                    if(event.isEmpty() && !"estop".equals(why))
                        event="车板锁停 · "+(why.isEmpty()?"未提供原因":why);
                    break;
            }
            if(bad>0 && !"bus_ocp".equals(why) && !"adc_clip".equals(why) && !"start_unstable".equals(why))
                event=(event.isEmpty()?"保护":event)+"急停 · "+RailEvidence.distorted(bad);
        }
        if(!event.isEmpty()){
            boolean summary=event.equals("单路过流") || event.equals("电流反馈异常");
            if(!summary || t-lastProtection>1000)log("板端保护",event,true);
            lastProtection=t;
            scope.event(t,event);
            view.render();
        }
    }
    private void line(String value){
        if(!online() && phase!=Phase.CHECK)return;
        if(value.startsWith("ERROR|")){
            String msg=value.contains("MAPPING_REQUIRED")?"请设置左右轮":value.contains("BUSY")?"请等车轮停稳后重试":
                   value.contains("estop_clear")?"小车保护尚未就绪":"指令被拒绝，请检查小车";
            if(setting() || drive.armed || drive.pending || drive.recovering)lock(msg);
            else {log("指令拒绝",msg,true);message(msg);view.render();}
            return;
        }
        if(value.startsWith("MA|")){
            String[] a=value.split("\\|");
            try{
                if(a.length>=5 && "0".equals(a[1]) && "0".equals(a[2]) && "4".equals(a[3])){
                    ble.ack();
                    // STOPPED with no remaining RUN bits. This is never a
                    // clearance of a latched fault or permission to move by itself.
                    if(a.length==5 && "0".equals(a[4]))drive.stopConfirmed();
                    return;
                }
                if(a.length>=4){
                    int seq=Integer.parseInt(a[1]),code=Integer.parseInt(a[3]);
                    ArmJog.Ack armAck=jog.ack(seq,code);
                    if(armAck!=ArmJog.Ack.IGNORED){
                        ble.ack(-1L);
                        if(armAck==ArmJog.Ack.LOCK)lock("小车拒绝机械臂动作，请检查状态");
                        else if(armAck!=ArmJog.Ack.OK){
                            message(jog.notice);log("机械臂",jog.notice,false);view.render();
                        }
                        return;
                    }
                    ble.ack(seq!=0 && seq==drive.awaiting && drive.lastDrive>=0 ? now()-drive.lastDrive : -1L);
                    if(drive.ack(seq,code))lock("小车拒绝运动，请检查状态");
                }
            }catch(NumberFormatException ignored){}
            return;
        }
        if(!value.startsWith("DATA|{"))return;
        try{
            JSONObject j=new JSONObject(value.substring(5));
            String ev=j.optString("ev","");
            org.json.JSONArray mv=j.optJSONArray("mv");
            if(mv!=null && mv.length()>=2){
                mv1=mv.optInt(0,-1);mv2=mv.optInt(1,-1);voltsAt=now();
            }
            if("acs".equals(ev)){sensors(j);return;}
            if("ble_link".equals(ev)){
                ble.channelMap(j.optString("map",""),j.optInt("rssi",127),j.optInt("interval"),
                    j.optInt("latency"),j.optInt("timeout"),j.optInt("mtu"));
                return;
            }
            evidence(j,ev);
            if("acs_diag".equals(ev)){
                int ch=j.optInt("ch"),bit=ch==1?1:ch==2?2:0;
                if(bit==0)return;
                int measured=j.optInt("mv",-1),zero=j.optInt("zero_mv",-1);
                if(ch==1)mv1=measured;else mv2=measured;
                voltsAt=now();
                boolean drift="zero_drift".equals(j.optString("reason")) &&
                    (j.optInt("valid")==0 || (zero>0 && measured>=0 && Math.abs(measured-zero)>600));
                if(drift && (driftMask&bit)==0){
                    String fault="M"+ch+" 零点漂移  "+measured+" mV";
                    scope.event(now(),fault);log("电流采样",fault,true);
                }else if(j.optInt("valid")==0 && (invalidMask&bit)==0){
                    log("电流采样","M"+ch+" 采样无效 "+measured+" mV，检查接线和供电",true);
                }
                driftMask=drift?driftMask|bit:driftMask&~bit;
                invalidMask=j.optInt("valid")==0?invalidMask|bit:invalidMask&~bit;
                return;
            }
            if("mot".equals(ev)){
                if(!j.has("estop") || !j.has("motion_ready") || !j.has("drive_mask"))return;
                ble.motor();
                org.json.JSONArray ms=j.optJSONArray("cool_ms");
                cool=ms==null?0:Math.max(ms.optInt(0),ms.optInt(1));
                boolean waitingForClear=drive.pending;
                boolean finishing=drive.stopping() && !drive.waitingForStop();
                // Six-channel frames report one idle bit per motor. The wheel rules use M1/M2 only.
                boolean sixFrame=j.optInt("drive_mask")==63 && j.optInt("sensor_mask")==63;
                int rest=j.optInt("idle",-1);
                Object idleRaw=j.opt("idle");
                if(sixFrame && rest>=0)rest&=3;
                if(sixFrame && idleRaw instanceof Number)idleRaw=Integer.valueOf(((Number)idleRaw).intValue()&3);
                if(drive.stopping()){
                    org.json.JSONArray duty=j.optJSONArray("du"),turn=j.optJSONArray("ta");
                    rest=Drive.stopMask(idleRaw,j.has("du") || j.has("ta"),
                            duty==null?null:duty.opt(0),duty==null?null:duty.opt(1),
                            turn==null?null:turn.opt(0),turn==null?null:turn.opt(1));
                }
                boolean danger=drive.motor(now(),j.optInt("estop",-1),j.optInt("motion_ready"),j.optInt("maintenance",1),
                        j.optInt("drive_mask"),j.optInt("sensor_mask"),j.optInt("isolated",-1),j.optInt("trip",-1),
                        rest,j.optInt("drive_lch"),j.optInt("drive_rch"),j.optString("motion_reason",""),j.optInt("coast_ocp",0));
                org.json.JSONArray armIa=j.optJSONArray("ia");
                for(int k=0;k<ArmJog.AXES;k++)armMa[k]=drive.six && armIa!=null && armIa.length()>=6 ? armIa.optInt(k+2,-1) : -1;
                org.json.JSONArray pwm=j.optJSONArray("fpwm");
                boolean pair=pwm!=null && pwm.length()==2;
                if(drive.forwardReport(d802 && drive.dual,j.opt("fwd_v"),j.opt("fwd_max"),j.opt("fwd_cap"),
                        pair?pwm.opt(0):null,pair?pwm.opt(1):null)){
                    endGesture(false,"前进档位或上限已变化，已请求停车");
                }
                if(waitingForClear && drive.armed){
                    launchFault="";lastClipLog=-5000;
                    log("遥控","静止恢复通过，已启用遥控",false);
                }
                if(finishing && !drive.stopping() && drive.idle && drive.armed && !danger)
                    log("停车确认","#"+drive.sequence+" · 收到停车回执，随后双轮空闲",false);
                if(phase==Phase.CHECK){
                    if(!initialWritten){
                        if(!drive.locked)lock("已连接，正在锁定急停");
                        return;
                    }
                    if(drive.dual){
                        verifiedAddress=gatt.getDevice().getAddress();
                        if(!BleCompat.motorName(deviceName))deviceName=deviceName.replace("（待核验）","（已核验）");
                        verifiedName=deviceName;
                    }else if(!BleCompat.motorName(deviceName)){
                        fail("未核验为双路电机板，已停止连接");return;
                    }
                    stage(Phase.ONLINE,"已连接",0);
                    log("连接",drive.six?"蓝牙已连接，确认六路电机板（M1/M2 底盘，M3 升降，M4 大臂，M5 小臂，M6 夹爪）":
                        drive.dual?"蓝牙已连接，确认双路电机板":"已连接，板端通道不匹配",!drive.dual);
                    if(!drive.locked){lock("已连接，正在锁定急停");return;}
                }
                if(d802 && online() && !defaultForwardApplied && drive.forwardLimit()==5 && canEnable() && powerFits()){
                    defaultForwardApplied=drive.selectForward(5,now(),payload);
                }
                int bad=drive.isolatedMask|drive.tripMask;
                if(bad!=0 && bad!=previousBad && now()-lastProtection>1200){
                    scope.event(now(),"通道隔离");
                    log("通道隔离",wheelName(bad)+" 已隔离，请核对采样与供电",true);
                }
                previousBad=bad;
                if(danger){lock("恢复或遥控已中断，请检查小车");return;}
                if(canHold() && drive.waitingForMotion())sendMotion(now());
                if(drive.dual && drive.locked && bad!=lastBad){
                    lastBad=bad;driftMask&=bad;invalidMask&=bad;
                    if(bad!=0)send(DIAG);
                }
                if(drive.recovering){
                    String cmd=drive.recoveryCommand(now());
                    if(cmd!=null)send(cmd);
                    else if(!drive.recovering && !drive.mapped)message("请先确认左右轮方向");
                }
            }else if("estop".equals(ev)){
                if(j.optInt("latched",1)==1){
                    cancelTimer();
                    boolean cancelClear=drive.pending;
                    drive.locked=true;drive.disarm();
                    if(cancelClear)send(Drive.LOCK);
                    if(notice.startsWith("已请求急停"))message("小车已确认急停锁定");
                    if(Drive.isDrive(active))send(Drive.LOCK);
                }else if("estop_clear".equals(j.optString("reason")))drive.clearConfirmed();
            }else if(j.has("estop") && j.has("motion_ready")){
                if("estop_clear".equals(j.optString("reason")) && j.optInt("estop",1)==0)drive.clearConfirmed();
                if(drive.armed && (j.optInt("estop",1)!=0 || j.optInt("motion_ready")!=1)){
                    lock("小车已进入保护");return;
                }
            }else if(!"mapping".equals(ev) && !ev.startsWith("debug_"))return;
            mapping(j,ev);view.render();
        }catch(JSONException ignored){ /* malformed frames never refresh state */ }
    }
    private final Runnable tick=new Runnable(){
        @Override public void run(){
            if(gatt==null)return;
            long t=now();
            try{
                if(phase!=Phase.ONLINE && t>deadline){
                    if(phase==Phase.MTU){retryWithoutMtu();return;}
                    fail(phase==Phase.CLOSING?"已断开连接":phase==Phase.BOND?"配对超时，请下拉通知栏确认蓝牙配对":
                        phase==Phase.DISCOVER?"发现车板服务超时，请重连":phase==Phase.SUBSCRIBE?"订阅车板通知超时，请重连":
                        phase==Phase.CHECK?"等待车板状态超时，请重连":"蓝牙建链超时，请重试");
                    return;
                }
                if(phase==Phase.BOND)bond(t);
                if(phase==Phase.DISCOVER || phase==Phase.SUBSCRIBE)setupStep(t);
                if(gatt==null)return;
                boolean initial=phase==Phase.CHECK && active.equals(statusQuery);
                if(writing && t-writeAt>drive.writeLimit(initial,driveWriteInFlight)){
                    fail(initial?"首次状态写入超时，请重连":"写入超时，请重连");return;
                }
                if(phase==Phase.CHECK || online()){
                    // Optional PHY query only once, while parked, between GATT writes.
                    if(online() && !requestedPhy && drive.locked && drive.idle && !drive.pending &&
                       !drive.recovering && !setting() && !writing && current==null && queue.isEmpty()
                       && pingAt-t>90 && t-started>250){
                        requestedPhy=true;
                        try{gatt.readPhy();}catch(RuntimeException ignored){}
                    }
                    if(online() && t-drive.lastMot>3000){fail("小车状态超时，请重连");return;}
                    if(drive.timedOut(t)){
                        if(drive.recovering){
                            String why=!drive.stopped?"未收到停车确认，请重试":!drive.channels?faultHint():"请等小车停稳并检查保护状态";
                            lock(why);
                        }else lock("小车应答超时，遥控已暂停");
                    }
                    if(setting() && t>mapDeadline)lock("左右轮设置超时，请重新核对");
                    if(setting() && session>0 && mappingStep<4 && t>=keepAt){
                        keepAt=t+200;send(Drive.debug("keep","\"session\":"+session));
                    }
                    if(drive.tapDue(drive.token(),t))endGesture(false,"限时");
                    if(drive.firstExpired(t)){
                        // Nothing was issued. Discard the gesture, preserve an earlier STOP.
                        drive.release();
                        message("上次点按未发车，请重新按下");view.render();
                    }
                    if(jog.held()){
                        if(!canHold() || !drive.six){jog.release();view.render();}
                        else if(jog.timedOut(t)){jog.release();lock("小车应答超时，遥控已暂停");}
                        else if(jog.firstExpired(t)){
                            jog.release();message("上次点按未动作，请重新按下");view.render();
                        }else sendArm(t);
                    }
                    if(drive.held!=0)sendMotion(t);
                    else if(!setting() && !drive.pending && t>=pingAt && !writing && queue.isEmpty()){
                        pingAt=t+250;send(Drive.PING);
                    }
                    boolean expired=scope.quality.expire(t,sampleLog);
                    if(online() && (expired || !drive.fresh(t)))view.render();
                }
            }catch(RuntimeException e){ fail("蓝牙不可用，请检查系统设置");return; }
            if(gatt!=null)main.postDelayed(this,drive.held!=0 || jog.held()?15:45);
        }
    };
    private static String wheelName(int mask){
        return mask==1?"左轮 M1":mask==2?"右轮 M2":"M1、M2";
    }
    private String faultHint(){
        if(!drive.dual)return "请连接双路 D802 小车";
        int mask=drive.isolatedMask|drive.tripMask;
        String wheel=wheelName(mask);
        if((driftMask&mask)!=0)return wheelName(driftMask&mask)+" 电流零点漂移，保持锁定\n检查供电和接线，静止后重启车板";
        if((invalidMask&mask)!=0)return wheelName(invalidMask&mask)+" 电流采样异常\n请检查传感器供电和接线";
        if(cool>0)return wheel+" 保护冷却中，还需 "+cool+" 毫秒";
        if(drive.tripMask!=0 || drive.coastMask!=0)return wheel+" 保护已触发，请先排除堵转或过载";
        if(mv1>=0 && mv2>=0 && now()-voltsAt<1800){
            return wheel+" 已隔离，请检查传感器供电和接线\nM1 "+mv1+" mV    M2 "+mv2+" mV";
        }
        return wheel+" 已隔离，请检查传感器供电和接线";
    }
    String hint(){
        if(!online())return status;
        if(!drive.fresh(now()))return "正在等待小车状态…";
        if(setting())return "正在确认左右轮，车轮保持静止";
        if(drive.recovering){
            if(!drive.stopped)return "正在确认停车…";
            if(!drive.channels && cool>0)return faultHint();
            if(!drive.channels && (driftMask|invalidMask)!=0)return faultHint();
            return "正在检查双轮保护，车轮保持静止…";
        }
        if(drive.pending)return "正在等待小车解除急停…";
        if(drive.locked && !launchFault.isEmpty() && drive.channels && drive.ready)
            return launchFault+"\n请先检查供电、采样和负载";
        if(drive.locked && now()-lastClipLog<9000 && lastClipLog>=0)
            return "电流采样疑似触底，请保持锁定\n检查传感器供电、接地和电机负载";
        if(!notice.isEmpty() && now()<noticeUntil && !drive.armed)return notice;
        if(drive.maintenance)return "小车正在维护，请稍后重连";
        if(!drive.ready){
            switch(drive.reason){
                case "bus_overcurrent":return "总电流过高，请检查电机负载";
                case "adc_calibrating":return "正在校准电流传感器…";
                case "channels_isolated":return faultHint();
                case "adc_unavailable":return "未收到电流采样，请检查传感器";
                case "config_storage":return "小车配置读取失败，请检查电机板";
                default:return "电机保护未就绪，请检查小车";
            }
        }
        if(!drive.channels)return faultHint();
        if(!drive.mapped)return "首次遥控，请确认左右轮方向";
        if(jog.held())return "机械臂 "+ArmJog.NAMES[jog.axis]+(jog.dir>0?" +":" −")+"，松手即停";
        if(drive.waitingForMotion())return "等待确认，松手即取消本次操作";
        if(drive.held!=0)return drive.single()?"点动中 · 上限 "+drive.tapMs()+" ms，松手提前停车":"长按续发中，松开或滑出按键停车";
        if(drive.armed && now()<noticeUntil && (notice.startsWith("上次点按") || notice.startsWith("机械臂")))return notice;
        if(drive.stopping())return drive.waitingForStop()?"正在确认停车，未收到回执可再点停车":"正在停车，换向请等双轮停稳";
        if(!drive.idle)return "请等待车轮停稳";
        if(drive.locked)return "已锁定，点下方按钮恢复遥控";
        if(drive.armed && drive.single())return "按住点动最多 "+drive.tapMs()+" ms，松开或到时停车";
        return drive.armed?"按住方向键持续行驶，松开停车":"请先锁定急停，再启用遥控";
    }
}
