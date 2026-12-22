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

@SuppressLint("MissingPermission")
@SuppressWarnings("deprecation")
final class CarLink {
    interface View {
        void render();
        void found(BluetoothDevice device, String name, int rssi);
        void scanEnded(String status);
    }
    private static final UUID SERVICE=UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e"),
            RX=UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e"),
            TX=UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e"),
            CCCD=UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    enum Phase { OFF, CONNECT, DISCOVER, BOND, MTU, SUBSCRIBE, CHECK, ONLINE, CLOSING }
    private final Context context;
    private final View view;
    final BluetoothAdapter radio;
    final Handler main=new Handler(Looper.getMainLooper());
    private BluetoothLeScanner scanner;
    private ScanCallback scan;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic rx,tx;
    Phase phase=Phase.OFF;
    String deviceName="",status="请先连接小车",notice="";
    Drive drive=new Drive();
    ScopeData scope=new ScopeData();
    int retries;
    private Runnable retryTask;
    private String lastScopeDevice="";
    private long expectedNext, traceUntil;
    private Drive.Lines lines;
    private int payload,mappingStep,request,session,left,right;
    private long deadline,started,writeAt,pingAt,mapDeadline,keepAt,noticeUntil;
    private boolean bonding,writing;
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
        BluetoothManager manager=context.getSystemService(BluetoothManager.class);
        radio=manager==null ? null : manager.getAdapter();
    }
    boolean online(){return phase==Phase.ONLINE;}
    boolean setting(){return mappingStep!=0;}
    boolean active(){return phase!=Phase.OFF;}
    boolean canHold(){return online() && !setting() && drive.allowed(now());}
    boolean canRecover(){return online() && !setting() && drive.canRecover(now());}
    boolean canEnable(){return online() && !setting() && drive.canPrepare(now());}
    void scan() {
        stopScan();
        ScanCallback cb=new ScanCallback(){
            @Override public void onScanResult(int t,ScanResult r) {
                main.post(()->{
                    if (scan!=this || r==null) return;
                    try {
                        String n=r.getScanRecord()==null ? null : r.getScanRecord().getDeviceName();
                        if (n==null) n=r.getDevice().getName();
                        if (n!=null && n.startsWith("999ROBOT-Motor")) view.found(r.getDevice(),n,r.getRssi());
                    } catch(SecurityException e){stopScan(); view.scanEnded("请允许附近设备权限");}
                });
            }
            @Override public void onScanFailed(int code){
                main.post(()->{if(scan==this){stopScan();view.scanEnded("扫描失败 "+code+"，请稍后重试");}});
            }
        };
        try {
            scanner=radio.getBluetoothLeScanner();
            if(scanner==null){view.scanEnded("请开启手机蓝牙");return;}
            scan=cb;
            scanner.startScan(null,new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),cb);
            main.postDelayed(()->{if(scan==cb){stopScan();view.scanEnded("扫描结束");}},12000);
        } catch(RuntimeException e){stopScan(); view.scanEnded("无法扫描，请检查蓝牙和附近设备权限");}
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
        payload=20; bonding=false; notice=""; deviceName=name; wheelLeft=wheelRight=cool=lastBad=invalidMask=driftMask=0;mv1=mv2=-1;voltsAt=0;
        if(!name.equals(lastScopeDevice))scope=new ScopeData();
        lastScopeDevice=name;
        retries=0;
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
        status="正在重试蓝牙连接 "+retries+"/3…";
        android.util.Log.i("XmWheels","initial GATT 133 retry "+retries);
        view.render();
        retryTask=()->{retryTask=null;if(phase==Phase.CONNECT && gatt==null)openGatt(device);};
        main.postDelayed(retryTask,delay);
        return true;
    }
    void pauseConnect(){if(phase==Phase.CONNECT)fail("已取消连接");}
    private void stage(Phase p,String msg,int ms){
        phase=p; status=msg; started=now(); deadline=started+ms; view.render();
    }
    void close(){
        if(online() || phase==Phase.CHECK){
            lock("");
            if(gatt!=null) stage(Phase.CLOSING,"正在断开…",400);
        } else fail("已断开连接");
    }
    void destroy(){
        stopScan(); fail("已断开连接"); main.removeCallbacksAndMessages(null);
    }
    private void fail(String msg){
        main.removeCallbacks(tick);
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
                if(code!=0 || state==BluetoothProfile.STATE_DISCONNECTED){
                    fail(phase==Phase.CLOSING ? "已断开连接" : "连接已断开，请重新连接"+(code==0?"":" · "+code));return;
                }
                if(state==BluetoothProfile.STATE_CONNECTED && phase==Phase.CONNECT){
                    stage(Phase.DISCOVER,"正在识别电机板…",8500);
                    if(!src.discoverServices())fail("无法读取小车服务");
                }
            });
        }
        @Override public void onServicesDiscovered(BluetoothGatt src,int code){
            dispatch(src,()->{
                if(phase!=Phase.DISCOVER)return;
                BluetoothGattService s=src.getService(SERVICE);
                if(s!=null){rx=s.getCharacteristic(RX); tx=s.getCharacteristic(TX);}
                if(code!=0 || rx==null || tx==null || tx.getDescriptor(CCCD)==null ||
                  (rx.getProperties() & BluetoothGattCharacteristic.PROPERTY_WRITE)==0 ||
                  (tx.getProperties() & BluetoothGattCharacteristic.PROPERTY_NOTIFY)==0){
                    fail("设备不支持小墨电机协议");return;
                }
                stage(Phase.BOND,"D802 配对码 0000，要求六位时输入 000000",44000);
            });
        }
        @Override public void onMtuChanged(BluetoothGatt src,int mtu,int code){
            dispatch(src,()->{
                if(phase!=Phase.MTU)return;
                if(code==0) payload=Math.min(244,Math.max(20,mtu-3));
                subscribe();
            });
        }
        @Override public void onDescriptorWrite(BluetoothGatt src,BluetoothGattDescriptor d,int code){
            dispatch(src,()->{
                if(phase!=Phase.SUBSCRIBE || !CCCD.equals(d.getUuid()))return;
                if(code!=0){fail("订阅失败，请确认已配对后重连");return;}
                ScopeData prior=scope;
                scope=new ScopeData();
                scope.snapshot=prior.snapshot;
                scope.alarm=prior.alarm;scope.alarmAt=prior.alarmAt;
                expectedNext=0;
                stage(Phase.CHECK,"正在核对小车状态…",5500);
                pingAt=now()+250;
                send(Drive.STATUS);
                send(Drive.MAP);
            });
        }
        @Override public void onCharacteristicWrite(BluetoothGatt src,BluetoothGattCharacteristic c,int code){
            if(!RX.equals(c.getUuid()))return;
            dispatch(src,()->{
                if(!writing)return;
                writing=false;
                if(code!=0){fail("小车未接受写入，请重新连接 · "+code);return;}
                if(current!=null && offset>=current.length){current=null;active="";}
                if(phase==Phase.CLOSING && current==null && queue.isEmpty()){fail("已断开连接");return;}
                pump();
            });
        }
        @Override public void onCharacteristicChanged(BluetoothGatt src,BluetoothGattCharacteristic c,byte[] b){
            if(!TX.equals(c.getUuid()) || b==null)return;
            byte[] copy=b.clone();
            dispatch(src,()->{if(online() || phase==Phase.CHECK)lines.feed(copy,CarLink.this::line);});
        }
        @Override public void onCharacteristicChanged(BluetoothGatt src,BluetoothGattCharacteristic c){
            onCharacteristicChanged(src,c,c.getValue());
        }
    };
    private void bond(long t){
        BluetoothDevice dev=gatt.getDevice();
        int state=dev.getBondState();
        if(state==BluetoothDevice.BOND_BONDED && t-started>350){
            stage(Phase.MTU,"正在协商蓝牙连接…",4000);
            if(!gatt.requestMtu(247))subscribe();
        }else if(state==BluetoothDevice.BOND_NONE && !bonding && t-started>850){
            bonding=true;
            if(!dev.createBond() && dev.getBondState()==BluetoothDevice.BOND_NONE)fail("请重新连接并完成系统配对");
        }else if(state==BluetoothDevice.BOND_BONDING)bonding=true;
        else if(state==BluetoothDevice.BOND_NONE && bonding && t-started>2200)fail("未完成配对，请重新连接");
    }
    private void subscribe(){
        stage(Phase.SUBSCRIBE,"正在订阅小车状态…",4500);
        BluetoothGattDescriptor c=tx.getDescriptor(CCCD);
        boolean ok=gatt.setCharacteristicNotification(tx,true);
        if(Build.VERSION.SDK_INT>=33)ok=ok && gatt.writeDescriptor(c,BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)==0;
        else { c.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE); ok=ok && gatt.writeDescriptor(c); }
        if(!ok)fail("蓝牙通知未启用，请重连");
    }
    private void send(String cmd){
        if(cmd==null || gatt==null || rx==null)return;
        if(Drive.safety(cmd)){
            if(Drive.STOP.equals(cmd) && (Drive.LOCK.equals(active)||queue.contains(Drive.LOCK)))return;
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
        }catch(RuntimeException e){fail("蓝牙写入失败，请重连");}
    }
    private void message(String msg){notice=msg;noticeUntil=now()+3100;}
    void lock(String msg){
        drive.disarm();mappingStep=0;session=0;
        message(msg);
        if(online() || phase==Phase.CHECK)send(Drive.LOCK);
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
        send(Drive.STATUS);
        view.render();
    }
    boolean press(int key){
        if(!canHold() || !drive.hold(key,now()))return false;
        traceUntil=now()+1250;
        android.util.Log.i("XmScope","press="+key);
        sendMotion(now()); view.render(); return drive.held!=0;
    }
    private void sendMotion(long t){
        if(!writing && current==null && queue.isEmpty())send(drive.next(t));
    }
    void stopNow(){
        drive.release();
        if(online())send(Drive.STOP);
        view.render();
    }
    void release(){
        if(drive.held==0)return;
        drive.release();send(Drive.STOP);traceUntil=now()+850;
        android.util.Log.i("XmScope","released; STOP requested");view.render();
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
                    mappingStep=0;session=0;message("已核对左右轮，请点恢复遥控");
                }
            }
        }else if("debug_end".equals(event) && session!=0 && j.optInt("session")==session){
            if(mappingStep!=4 || !"closed".equals(j.optString("reason"))){lock("左右轮设置已中断");return;}
            mappingStep=5;session=0;send(Drive.MAP);send(Drive.STATUS);
        }
    }
    private static int item(JSONObject j,String key,int channel,int lo,int hi){
        org.json.JSONArray a=j.optJSONArray(key);
        if(a==null || !(a.opt(channel) instanceof Number))return ScopeData.MISSING;
        double v=a.optDouble(channel,Double.NaN);
        return v>=lo && v<=hi && v==Math.rint(v)?(int)v:ScopeData.MISSING;
    }
    private void sensors(JSONObject j){
        long t=now();
        int v1=item(j,"mv",0,0,5000),v2=item(j,"mv",1,0,5000);
        if(v1==ScopeData.MISSING && v2==ScopeData.MISSING)return;
        int valid=(item(j,"z",0,0,1)==1?1:0)|(item(j,"z",1,0,1)==1?2:0);
        int pk1=item(j,"pk",0,0,150000),pk2=item(j,"pk",1,0,150000);
        int a1=item(j,"a",0,-100000,100000),a2=item(j,"a",1,-100000,100000);
        scope.setThresholds(item(j,"lim",0,400,9000),item(j,"lim",1,400,9000),
                item(j,"hold",0,200,5000),item(j,"hold",1,200,5000));
        scope.boardMs=j.optLong("ms",-1);
        scope.push(t,a1,a2,v1,v2,item(j,"pp",0,0,150000),item(j,"pp",1,0,150000),valid,pk1,pk2);
        if(t>=expectedNext || t<traceUntil || drive.held!=0){
            android.util.Log.i("XmScope","frames="+scope.frames+" valid="+valid+" mA="+a1+","+a2+
                " mV="+v1+","+v2+" peak="+pk1+","+pk2+" limit="+scope.limit[0]+","+scope.limit[1]+
                " hold="+scope.hold[0]+","+scope.hold[1]+" uptime="+scope.boardMs);
            expectedNext=t+5000;
        }
        view.render();
    }
    private static String amp(int ma){return String.format(Locale.ROOT,"%.2f A",ma/1000.0);}
    private void evidence(JSONObject j,String ev){
        int ch=j.optInt("ch",0);
        String why=j.optString("reason","");
        String event="";
        if("stall_stop".equals(ev) && (ch==1 || ch==2)){
            String kind="slow_stall".equals(why)?"堵转":"bus_load_shed".equals(why)?"总线减载":
                        "fast_ocp".equals(why)?(j.optInt("lim_ma")>=12500?"短路保护":"过流"):"保护";
            event="M"+ch+" "+kind;
            if(j.has("ia"))event+="  "+amp(j.optInt("ia"));
            if(j.has("ms"))event+="  "+j.optInt("held_ms",j.optInt("ms"))+" ms";
            org.json.JSONArray uv=j.optJSONArray("win_uv");
            if(uv!=null && uv.length()>0)event+="  "+Math.round(uv.optDouble(uv.length()-1)/1000)+" mV";
        }else if("acs_fault".equals(ev) && (ch==1 || ch==2)){
            event="M"+ch+" 采样异常  "+j.optInt("mv")+" mV";
        }else if("estop".equals(ev) && j.optInt("latched",0)==1){
            switch(why){
                case "bus_ocp":event="总线过流  "+amp(j.optInt("total_ma"));break;
                case "ch_ocp":event="单路过流";break;
                case "acs_channel_fault":event="电流反馈异常";break;
                case "adc_fault":event="ADC 采样中断";break;
                case "loop_stall":event="主循环超时";break;
                case "timeout":case "lease_expired":event="控制通信超时";break;
            }
        }
        if(!event.isEmpty()){
            scope.event(now(),event);
            android.util.Log.i("XmScope","board event "+event);
            view.render();
        }
    }
    private void line(String value){
        if(!online() && phase!=Phase.CHECK)return;
        if(value.startsWith("ERROR|")){
            String msg=value.contains("MAPPING_REQUIRED")?"请设置左右轮":value.contains("BUSY")?"请等车轮停稳后重试":
                   value.contains("estop_clear")?"小车保护尚未就绪":"指令被拒绝，请检查小车";
            if(setting() || drive.armed || drive.pending || drive.recovering)lock(msg);
            else {message(msg);view.render();}
            return;
        }
        if(value.startsWith("MA|")){
            String[] a=value.split("\\|");
            try{
                if(a.length>=5 && "0".equals(a[1]) && "0".equals(a[2]) && "4".equals(a[3])){
                    if(drive.recovering)android.util.Log.i("XmWheels","Recovery stop confirmed");
                    if(now()<traceUntil)android.util.Log.i("XmScope","STOP acknowledged run="+a[4]);
                    drive.stopConfirmed();
                    return;
                }
                if(a.length>=4 && drive.ack(Integer.parseInt(a[1]),Integer.parseInt(a[3])))lock("小车拒绝运动，请检查状态");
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
            if("start_peak".equals(ev))android.util.Log.i("XmScope","peak M"+j.optInt("ch")+" "+j.optInt("peak_ma")+" mA end="+j.optString("end"));
            if("mot".equals(ev) && now()<traceUntil)android.util.Log.i("XmScope",
                "idle="+j.optInt("idle")+" duty="+j.optString("du")+" pulses="+j.optString("cnt")+
                " trip="+j.optInt("trip")+" isolated="+j.optInt("isolated")+" estop="+j.optInt("estop"));
            evidence(j,ev);
            if("acs_diag".equals(ev)){
                int ch=j.optInt("ch"),bit=ch==1?1:ch==2?2:0;
                if(bit==0)return;
                int measured=j.optInt("mv",-1),zero=j.optInt("zero_mv",-1);
                if(ch==1)mv1=measured;else mv2=measured;
                voltsAt=now();
                boolean drift="zero_drift".equals(j.optString("reason")) &&
                    (j.optInt("valid")==0 || (zero>0 && measured>=0 && Math.abs(measured-zero)>600));
                if(drift && (driftMask&bit)==0)scope.event(now(),"M"+ch+" 零点漂移  "+measured+" mV");
                driftMask=drift?driftMask|bit:driftMask&~bit;
                invalidMask=j.optInt("valid")==0?invalidMask|bit:invalidMask&~bit;
                android.util.Log.i("XmWheels","M"+j.optInt("ch")+" mv="+j.optInt("mv")+
                    " valid="+j.optInt("valid")+" zero="+j.optInt("zero_mv")+
                    " fault="+j.optString("reason")+" boot="+j.optString("boot_reason"));
                return;
            }
            if("mot".equals(ev)){
                if(!j.has("estop") || !j.has("motion_ready") || !j.has("drive_mask"))return;
                org.json.JSONArray ms=j.optJSONArray("cool_ms");
                cool=ms==null?0:Math.max(ms.optInt(0),ms.optInt(1));
                boolean waitingForClear=drive.pending;
                boolean danger=drive.motor(now(),j.optInt("estop",-1),j.optInt("motion_ready"),j.optInt("maintenance",1),
                        j.optInt("drive_mask"),j.optInt("sensor_mask"),j.optInt("isolated",-1),j.optInt("trip",-1),
                        j.optInt("idle",-1),j.optInt("drive_lch"),j.optInt("drive_rch"),j.optString("motion_reason",""),j.optInt("coast_ocp",0));
                if(waitingForClear && drive.armed)android.util.Log.i("XmWheels","Recovery confirmed at rest");
                if(phase==Phase.CHECK){
                    android.util.Log.i("XmWheels","locked="+drive.locked+" dual="+drive.dual+
                            " mapped="+drive.mapped+" isolated="+drive.isolatedMask+" trip="+drive.tripMask+
                            " idle="+drive.idle+" reason="+drive.reason);
                    stage(Phase.ONLINE,"已连接",0);
                    if(!drive.locked){lock("已连接，正在锁定急停");return;}
                }
                int bad=drive.isolatedMask|drive.tripMask;
                if(bad!=0 && lastBad!=bad)scope.event(now(),"通道隔离");
                if(danger){lock("恢复或遥控已中断，请检查小车");return;}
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
                if(phase==Phase.BOND)bond(t);
                if(gatt==null)return;
                if(phase!=Phase.ONLINE && t>deadline){
                    if(phase==Phase.MTU)subscribe();
                    else {fail(phase==Phase.CLOSING?"已断开连接":phase==Phase.BOND?"配对超时，请重新连接":"连接超时，请重试");return;}
                }
                if(writing && t-writeAt>(drive.held!=0 ? 240 : 1500)){fail("写入超时，请重连");return;}
                if(phase==Phase.CHECK || online()){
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
                    if(drive.held!=0)sendMotion(t);
                    else if(!setting() && !drive.pending && t>=pingAt && !writing && queue.isEmpty()){
                        pingAt=t+250;send(Drive.PING);
                    }
                    if(online() && !drive.fresh(t))view.render();
                }
            }catch(RuntimeException e){ fail("蓝牙不可用，请检查系统设置");return; }
            if(gatt!=null)main.postDelayed(this,drive.held!=0?15:45);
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
        if(drive.held!=0)return "松开或滑出按键即可停车";
        if(!drive.idle)return "请等待车轮停稳";
        if(drive.locked)return "已锁定，点下方按钮恢复遥控";
        return drive.armed?"按住方向键行驶，松开即停车":"请先锁定急停，再启用遥控";
    }
}
