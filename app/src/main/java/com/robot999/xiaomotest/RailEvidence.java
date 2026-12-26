package com.robot999.xiaomotest;

import java.util.Locale;

/** Display-only classification. Never participates in arming, driving or protection. */
final class RailEvidence {
    private final long[] last={-10000,-10000};
    private int activeClips;
    private long lastClipAt=-1;
    private static final long CORRELATE_MS=400;
    void reset(){last[0]=last[1]=-10000;activeClips=0;lastClipAt=-1;}
    static boolean nearFloor(int mv,int ma){
        // Legacy D802 Vref-calibrated ADC1 may report ~142 mV when raw input bottoms out.
        return mv>=0 && mv<=150 && ma!=ScopeData.MISSING && ma<=-15000;
    }
    static int mask(int reported,int valid,int v1,int v2,int a1,int a2){
        if(reported>=0 && reported<=3)return reported;
        // Don't infer clipping from peak current alone on older boards.
        return valid==3 && nearFloor(v1,a1) && nearFloor(v2,a2) && Math.abs(v1-v2)<=4 ? 3 : 0;
    }
    void observe(int mask,long t){
        for(int i=0;i<2;i++)if((mask&(1<<i))!=0)last[i]=t;
    }
    // A compact report can be 500 ms apart. The 400 ms correlation window
    // for older trip evidence must not turn a continuous clip into repeated alerts.
    boolean beginClip(int mask,long t,boolean interval){
        if(lastClipAt<0 || t-lastClipAt>ScopeData.STALE_MS)activeClips=0;
        boolean started=(mask&~activeClips)!=0;
        activeClips=interval?mask:activeClips|mask;
        lastClipAt=t;
        observe(mask,t);
        return started;
    }
    boolean recent(int ch,long t){
        return ch>=1 && ch<=2 && t>=last[ch-1] && t-last[ch-1]<=CORRELATE_MS;
    }

    static int integer(Object value,int lo,int hi){
        if(!(value instanceof Number))return ScopeData.MISSING;
        double n=((Number)value).doubleValue();
        return n>=lo && n<=hi && n==Math.rint(n)?(int)n:ScopeData.MISSING;
    }
    // JSONObject.opt returns null only for an absent key. A malformed flag
    // must never be interpreted as a board-confirmed, clean measurement.
    static int badMask(Object value){
        if(value==null)return -1;
        int mask=integer(value,0,3);
        return mask==ScopeData.MISSING?3:mask;
    }
    static int skipMask(Object value){
        return Math.max(0,integer(value,0,3));
    }
    private static String amp(int ma){
        return String.format(Locale.ROOT,"  %.2f A",ma/1000.0);
    }
    static String distorted(int mask){
        return (mask==1?"M1":mask==2?"M2":"双路")+"采样失真";
    }
    // Local arrival order is only a fallback for legacy frames. On ble.6
    // even bad=0 is authoritative for this particular protection event.
    String branch(int ch,int bad,Object reading,int mv,long t){
        int ma=integer(reading,-150000,150000);
        if(bad>=0 && (bad&(1<<(ch-1)))!=0)return " · 采样失真，电流未知";
        if(bad<0 && (recent(ch,t) || (mv>=0 && mv<=150 && ma!=ScopeData.MISSING && Math.abs(ma)>=15000)))
            return " · 疑似采样触底，电流未知";
        return (ma==ScopeData.MISSING?"":amp(ma))+(bad>0?" · "+distorted(bad):"");
    }
    String bus(int bad,Object reading,long t){
        if(bad>0)return " · "+distorted(bad)+"，总电流未知";
        if(bad<0 && (recent(1,t) || recent(2,t)))return " · 采样触底，电流未知";
        int ma=integer(reading,0,300000);
        return ma==ScopeData.MISSING?" · 总电流未知":amp(ma);
    }
}
