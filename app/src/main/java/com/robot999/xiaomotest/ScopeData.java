package com.robot999.xiaomotest;

/** Only populated by board reports. Time is elapsedRealtime, values are mA or mV. */
final class ScopeData {
    static final int CURRENT=0, VOLTAGE=1, RIPPLE=2, PEAK=3, CAP=1280;
    static final long WIDTH_MS=12000, GAP_MS=380, STALE_MS=800;
    static final int MISSING=Integer.MIN_VALUE;
    final long[] at=new long[CAP];
    final int[][] y=new int[8][CAP];
    final int[] limit={0,0}, hold={0,0};
    int frames;
    long boardMs=-1;
    boolean peaks;
    static int safe(int v,int low,int high){return v>=low && v<=high?v:MISSING;}
    void setThresholds(int a,int b,int ta,int tb){
        if(a>=400 && b>=400 && a<=9000 && b<=9000 && ta>=200 && tb>=200 && ta<=5000 && tb<=5000){
            limit[0]=a;limit[1]=b;hold[0]=ta;hold[1]=tb;
        }
    }
    int head, count, valid;
    long alarmAt=-1;
    String alarm="";
    ScopeData snapshot;

    int index(int age) { return (head-1-age+CAP)%CAP; }
    long latest() { return count==0 ? -1 : at[index(0)]; }
    boolean fresh(long now){return count>0 && now>=latest() && now-latest()<=STALE_MS;}
    int sample(int mode,int ch,int age) {
        return age<0 || age>=count ? MISSING : y[2*mode+ch][index(age)];
    }
    void push(long t,int l,int r,int vl,int vr,int pl,int pr,int bits,int pk1,int pk2) {
        if(t<0 || t<latest())return;
        int k=head;
        valid=bits&3;
        at[k]=t;
        y[0][k]=(valid&1)!=0?l:MISSING; y[1][k]=(valid&2)!=0?r:MISSING;
        y[2][k]=vl; y[3][k]=vr;
        y[4][k]=(valid&1)!=0?pl:MISSING; y[5][k]=(valid&2)!=0?pr:MISSING;
        y[6][k]=(valid&1)!=0?pk1:MISSING; y[7][k]=(valid&2)!=0?pk2:MISSING;
        peaks|=pk1!=MISSING || pk2!=MISSING;
        frames++;
        head=(head+1)%CAP;
        count=Math.min(count+1,CAP);
    }
    void event(long t,String reason){
        if(reason.isEmpty())return;
        // A summary from estop must not overwrite a channel's more specific trip evidence.
        if(alarmAt>=0 && t-alarmAt<1000 && (reason.equals(alarm) ||
           reason.equals("单路过流") || reason.equals("电流反馈异常") || reason.equals("通道隔离")))return;
        alarm=reason;alarmAt=t;
        if(snapshot==null)snapshot=new ScopeData();
        snapshot.alarmAt=t;snapshot.alarm=reason;
        snapshot.peaks=peaks;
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
