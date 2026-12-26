package com.robot999.xiaomotest;

import android.app.AlertDialog;
import android.bluetooth.BluetoothGattCharacteristic;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Locale;
import org.json.JSONArray;

import static com.robot999.xiaomotest.MainActivity.*;

/** Passive diagnostics on CarLink's main-thread callbacks. Never owns a GATT or issues an operation. */
final class BleDiagnostics {
    private static final String KEY="last_report_v1";
    private static final int AMBER=0xff865000;
    private final LinkedHashMap<String,long[]> scanResults=new LinkedHashMap<>();
    private SharedPreferences prefs;
    private BleReport current;
    private boolean mapSaved,phySaved,saveError;
    private JSONArray memory;

    BleDiagnostics(Context context){
        try{prefs=context.getSharedPreferences("xm_ble_diagnostics",Context.MODE_PRIVATE);}
        catch(RuntimeException e){saveError=true;}
    }
    private static long now(){return SystemClock.elapsedRealtime();}
    private boolean active(){return current!=null && !current.ended;}

    // Addresses are transient scan keys and are never written to the report.
    void scan(String address,int rssi){
        if(address==null || !BleReport.validRssi(rssi))return;
        if(scanResults.size()>=32 && !scanResults.containsKey(address))
            scanResults.remove(scanResults.keySet().iterator().next());
        scanResults.put(address,new long[]{now(),rssi});
    }
    void start(String address,String name){
        long t=now();
        long[] scan=scanResults.get(address);
        int rssi=scan!=null && t-scan[0]<=15000?(int)scan[1]:127;
        scanResults.clear();
        current=new BleReport(name,rssi,t);
        mapSaved=phySaved=false;
    }
    void stage(String phase,String message){
        if(!active())return;
        current.stage(phase,message,now());
        if(current.ended || "ONLINE".equals(phase))save();
    }
    void retry(int code){if(active()){current.retries++;current.retryCode=code;}}
    void setupRetry(){if(active())current.setupRetries++;}
    void samples(SampleQuality value){if(active())current.samples=value;}
    void transport(int payload,boolean fallback){
        if(active()){current.transportBytes=payload;current.mtuFallback=fallback;}
    }
    void error(int code){if(active())current.statusCode=code;}
    void profile(int code,boolean service,BluetoothGattCharacteristic rx,BluetoothGattCharacteristic tx){
        if(!active())return;
        current.profile(code,service,
            rx!=null,rx!=null && (rx.getProperties()&BluetoothGattCharacteristic.PROPERTY_WRITE)!=0,
            tx!=null,tx!=null && (tx.getProperties()&BluetoothGattCharacteristic.PROPERTY_NOTIFY)!=0,
            tx!=null && tx.getDescriptor(java.util.UUID.fromString("00002902-0000-1000-8000-00805f9b34fb"))!=null);
    }
    void mtu(int value,int code){if(active()){current.mtu=value;current.mtuCode=code;}}
    void subscribed(int code){if(active())current.subscribeCode=code;}
    void reconfirm(){if(active())current.reconfirmed=true;}
    void write(int code,long delayMs){if(active())current.written(code,delayMs);}
    void motor(){if(active())current.motor(now());}
    void ack(){ack(-1);}
    void ack(long delayMs){if(active())current.ack(delayMs);}
    void timeout(String message){
        if(!active())return;
        current.timeoutMessage=message;
        if(++current.timeoutCount==1)save();
    }
    void channelMap(String hex,int rssi,int interval,int latency,int timeout,int mtu){
        if(!active())return;
        current.map(hex,rssi,interval,latency,timeout);
        if(BleCompat.validMtu(mtu))current.boardMtu=mtu;
        if(current.online && !mapSaved){mapSaved=true;save();}
    }
    void phy(int tx,int rx){
        if(!active())return;
        current.txPhy=tx;current.rxPhy=rx;
        if(current.online && !phySaved){phySaved=true;save();}
    }

    // One bounded, device-local summary. No payloads, addresses, sensor samples or per-packet writes.
    private static final int TIME=0, NAME=1, LEVEL=2, TITLE=3, TIP=4, MASK=5, RADIO=6, LINK=7,
            PROFILE=8, TIMING=9, CONNECTION=10;
    private void save(){
        if(current==null)return;
        long t=now();
        BleReport r=current;
        String label=r.checked()?r.name.replace("（待核验）","（已核验）"):r.name;
        memory=new JSONArray().put(System.currentTimeMillis()).put(label).put(r.level(t))
            .put(r.title(t)).put(r.advice(t)).put(r.channels).put(r.radioLabel()).put(r.linkLabel())
            .put(r.profileLabel()).put(r.timing(t)).put(r.connection());
        mapSaved|=r.channels!=BleReport.NO_MAP;
        phySaved|=r.txPhy>0 || r.rxPhy>0;
        if(prefs!=null)try{
            prefs.edit().putString(KEY,memory.toString()).apply();
            saveError=false;
        }catch(RuntimeException e){saveError=true;}
    }
    private JSONArray latest(){
        if(active())save();
        if(memory!=null || prefs==null)return memory;
        try{
            String value=prefs.getString(KEY,null);
            if(value==null)return null;
            JSONArray saved=new JSONArray(value);
            if(saved.length()==CONNECTION+1 && saved.optLong(TIME)>0)memory=saved;
            else saveError=true;
        }catch(Exception e){saveError=true;}
        return memory;
    }

    void show(MainActivity a){
        ScrollView scroll=new ScrollView(a);
        scroll.setBackgroundColor(BG);
        LinearLayout page=a.column();
        page.setPadding(a.dp(14),a.dp(12),a.dp(14),a.dp(4));
        scroll.addView(page);
        bind(a,page);
        AlertDialog.Builder b=new AlertDialog.Builder(a).setTitle("蓝牙信道兼容性").setView(scroll)
            .setPositiveButton("关闭",null);
        if(active())b.setNeutralButton("刷新快照",null);
        AlertDialog dialog=b.create();
        dialog.show();
        if(dialog.getButton(AlertDialog.BUTTON_NEUTRAL)!=null)
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{
                int y=scroll.getScrollY();
                bind(a,page);
                scroll.post(()->scroll.scrollTo(0,y));
            });
    }
    private static LinearLayout card(MainActivity a,LinearLayout page,int color){
        LinearLayout box=a.column();
        box.setBackground(a.fill(color,16));
        box.setPadding(a.dp(14),a.dp(12),a.dp(14),a.dp(12));
        page.addView(box,a.lp(-1,-2,0));a.gap(page,9);
        return box;
    }
    private static void line(MainActivity a,LinearLayout box,String text,int size,int color,boolean bold){
        if(text.isEmpty())return;
        if(box.getChildCount()>0)a.gap(box,6);
        TextView v=a.text(text,size,color,bold);
        v.setLineSpacing(a.dp(3),1f);
        box.addView(v,a.lp(-1,-2,0));
    }
    private static void detail(MainActivity a,LinearLayout page,String title,String body){
        LinearLayout box=card(a,page,WHITE);
        line(a,box,title,15,INK,true);
        line(a,box,body,14,GRAY,false);
    }
    private void bind(MainActivity a,LinearLayout page){
        page.removeAllViews();
        JSONArray data=latest();
        if(data==null){
            detail(a,page,saveError?"无法读取上次诊断":"暂无蓝牙诊断",
                "连接小车并等到状态回传即可自动检查，不必启用遥控。下次断开蓝牙，仍可在这里查看最近一次的结果。");
            detail(a,page,"会检查哪些项目",
                "小墨蓝牙服务、配对和通知、信号强度、写入耗时及状态间隔。使用支持上报的 ble.5 或更新固件还可查看 37 个数据信道的启用情况。");
            return;
        }
        int level=data.optInt(LEVEL,BleReport.NONE);
        int fg=level==BleReport.GOOD?GREEN:level==BleReport.BAD?RED:level==BleReport.WATCH?AMBER:GRAY;
        int bg=level==BleReport.GOOD?AQUA:level==BleReport.BAD?0xffffeff0:level==BleReport.WATCH?0xfffff4df:WHITE;
        LinearLayout head=card(a,page,bg);
        String stamp=new SimpleDateFormat("yyyy-MM-dd HH:mm:ss",Locale.CHINA).format(new Date(data.optLong(TIME)));
        line(a,head,(active()?"本次快照":"上次快照")+"  ·  "+stamp,12,GRAY,false);
        line(a,head,data.optString(NAME),14,INK,true);
        line(a,head,data.optString(TITLE),19,fg,true);
        line(a,head,data.optString(TIP),14,INK,false);
        if(saveError)line(a,head,"仅保留本次内存快照，未能写入手机。",13,RED,false);
        long mask=data.optLong(MASK,BleReport.NO_MAP);
        LinearLayout channels=card(a,page,WHITE);
        if(mask>0 && (mask>>>37)==0 && Long.bitCount(mask)>=2){
            line(a,channels,"数据信道  ·  启用 "+Long.bitCount(mask)+" / 37",16,INK,true);
            a.gap(channels,8);
            channels.addView(new ChannelGrid(a,mask),a.lp(-1,116,0));
            line(a,channels,"绿色已启用，灰色未启用。车板上报的是连接时的信道图，不能据此判断单个频点的干扰或丢包。",12,GRAY,false);
        }else{
            line(a,channels,"数据信道  ·  暂无有效信道图",15,INK,true);
            line(a,channels,mask==BleReport.INVALID_MAP?"收到的信道图格式异常，已忽略。":
                "需支持信道图上报的 ble.5 或更新固件。没有信道图时，仍可核对服务和收发状态。",13,GRAY,false);
        }
        line(a,channels,data.optString(RADIO),13,INK,false);
        line(a,channels,data.optString(LINK),13,INK,false);
        detail(a,page,"通信表现",data.optString(TIMING));
        detail(a,page,"协议与配对",data.optString(PROFILE));
        detail(a,page,"连接记录",data.optString(CONNECTION));
        line(a,page,"刷新仅重读已收到的数据。写入耗时包含手机调度时间，控制回执只在对应操作后出现。断开后只保留最近一次诊断快照。",12,GRAY,false);
        a.gap(page,10);
    }

    /** 0..36 are LE data-channel indices, not advertising channels or inferred radio quality. */
    private static final class ChannelGrid extends View {
        final long mask;
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        ChannelGrid(MainActivity a,long mask){
            super(a);this.mask=mask;
            p.setTextAlign(Paint.Align.CENTER);
            setContentDescription("已启用数据信道 "+BleReport.range(mask));
        }
        @Override protected void onDraw(Canvas c){
            float w=getWidth()/10f,h=getHeight()/4f;
            float g=Math.min(w,h)*0.07f;
            p.setTextSize(Math.min(w*.49f,h*.46f));
            float mid=(p.ascent()+p.descent())/2f;
            for(int i=0;i<37;i++){
                float x=i%10*w,y=i/10*h;
                boolean used=(mask&(1L<<i))!=0;
                p.setColor(used?GREEN:0xffe6ecf0);
                c.drawRoundRect(x+g,y+g,x+w-g,y+h-g,g*3,g*3,p);
                p.setColor(used?WHITE:GRAY);
                c.drawText(Integer.toString(i),x+w/2,y+h/2-mid,p);
            }
        }
    }
}
