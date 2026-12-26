package com.robot999.xiaomotest;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Only populated by board reports. Time is elapsedRealtime, values are mA or mV. */
final class ScopeData {
    static final int CURRENT=0, VOLTAGE=1, RIPPLE=2, PEAK=3, CAP=1280;
    static final long WIDTH_MS=12000, GAP_MS=380, STALE_MS=800;
    static final int MISSING=Integer.MIN_VALUE;
    final long[] at=new long[CAP];
    final int[][] y=new int[8][CAP];
    final int[] limit={0,0}, hold={0,0};
    final SampleQuality quality=new SampleQuality();
    int frames;
    long boardMs=-1;
    long graphGap=GAP_MS;
    boolean peaks;
    int clipped, bad=-1;
    private int skipped;
    private long skipAt=-1;
    static int safe(int v,int low,int high){return v>=low && v<=high?v:MISSING;}
    void setThresholds(int a,int b,int ta,int tb){
        if(a>=400 && b>=400 && a<=9000 && b<=9000 && ta>=200 && tb>=200 && ta<=5000 && tb<=5000){
            limit[0]=a;limit[1]=b;hold[0]=ta;hold[1]=tb;
        }
    }
    int head, count, valid;
    long alarmAt=-1;
    String alarm="", alarmTime="";
    boolean priorSession;
    ScopeData snapshot;

    int index(int age) { return (head-1-age+CAP)%CAP; }
    long latest() { return count==0 ? -1 : at[index(0)]; }
    boolean fresh(long now){return count>0 && now>=latest() && now-latest()<=STALE_MS;}
    int sample(int mode,int ch,int age) {
        return age<0 || age>=count ? MISSING : y[2*mode+ch][index(age)];
    }
    void push(long t,int l,int r,int vl,int vr,int pl,int pr,int bits,int pk1,int pk2) {
        push(t,l,r,vl,vr,pl,pr,bits,pk1,pk2,0);
    }
    void push(long t,int l,int r,int vl,int vr,int pl,int pr,int bits,int pk1,int pk2,int clipMask) {
        push(t,l,r,vl,vr,pl,pr,bits,pk1,pk2,clipMask,-1,0);
    }
    void push(long t,int l,int r,int vl,int vr,int pl,int pr,int bits,int pk1,int pk2,
              int clipMask,int badMask,int skipMask) {
        if(t<0 || t<latest())return;
        int k=head;
        valid=bits&3;
        clipped=clipMask&3;
        bad=badMask;
        // ble.6 classifies the latest sample separately from peaks over the whole interval.
        // Older boards can only mark an entire channel's interval unusable.
        int usable=valid & ~(bad>=0?bad:clipped);
        if(bad>=0 && skipMask!=0){skipped=skipMask&3;skipAt=t;}
        at[k]=t;
        y[0][k]=(usable&1)!=0?l:MISSING; y[1][k]=(usable&2)!=0?r:MISSING;
        y[2][k]=vl; y[3][k]=vr;
        y[4][k]=(usable&1)!=0?pl:MISSING; y[5][k]=(usable&2)!=0?pr:MISSING;
        y[6][k]=pk1>=0 && (bad>=0 || (usable&1)!=0)?pk1:MISSING;
        y[7][k]=pk2>=0 && (bad>=0 || (usable&2)!=0)?pk2:MISSING;
        peaks|=bad>=0 || pk1>=0 || pk2>=0;
        frames++;
        head=(head+1)%CAP;
        count=Math.min(count+1,CAP);
    }
    int skipHint(long t){
        if(skipAt<0 || t<skipAt || t-skipAt>=1800)return 0;
        return !priorSession && alarmAt>=0 && t-alarmAt<3000?0:skipped;
    }
    void inheritAlarm(ScopeData prior){
        snapshot=prior.snapshot;
        alarm=prior.alarm;alarmAt=prior.alarmAt;alarmTime=prior.alarmTime;
        priorSession=!alarm.isEmpty();
    }
    void event(long t,String reason){
        if(reason.isEmpty())return;
        // A summary from estop must not overwrite a channel's more specific trip evidence.
        if(!priorSession && alarmAt>=0 && t-alarmAt<1000 && (reason.equals(alarm) ||
           reason.equals("单路过流") || reason.equals("电流反馈异常") || reason.equals("通道隔离")))return;
        alarm=reason;alarmAt=t;priorSession=false;
        alarmTime=new SimpleDateFormat("HH:mm:ss",Locale.CHINA).format(new Date());
        if(snapshot==null)snapshot=new ScopeData();
        snapshot.alarmAt=t;snapshot.alarm=reason;snapshot.alarmTime=alarmTime;
        snapshot.peaks=peaks;snapshot.clipped=clipped;snapshot.bad=bad;
        snapshot.graphGap=graphGap;
        snapshot.setThresholds(limit[0],limit[1],hold[0],hold[1]);
        snapshot.head=head;snapshot.count=count;snapshot.valid=valid;
        System.arraycopy(at,0,snapshot.at,0,CAP);
        for(int i=0;i<y.length;i++)System.arraycopy(y[i],0,snapshot.y[i],0,CAP);
    }
}
final class ConnectRetry {
    private ConnectRetry(){}
    static int delay(boolean connecting,int status,int retries,long remaining){
        if(!connecting || status!=133 || retries<0 || retries>=3)return -1;
        int delay=550+450*retries;
        return remaining>=delay+1000?delay:-1;
    }
}
