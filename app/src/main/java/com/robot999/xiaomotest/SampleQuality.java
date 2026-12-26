package com.robot999.xiaomotest;

/** Passive display and history only. This never gates protection, steering or recovery. */
final class SampleQuality {
    static final long LIMIT_MS=300;
    interface Log { void record(String message,boolean fault); }
    private final Channel[] lanes={new Channel(1),new Channel(2)};
    private long received=-1,boardTime=-1,overflows=-1,firstOverflows=-1;
    private boolean counterReset;

    static long counter(Object value){
        if(!(value instanceof Number))return -1;
        double n=((Number)value).doubleValue();
        return n>=0 && n<=0xffffffffL && n==Math.rint(n)?(long)n:-1;
    }
    static String reason(int code){
        switch(code){
            case 1:return "ADC 触底";
            case 2:return "DMA 溢出排空";
            case 3:return "采样窗不完整或切换";
            case 4:return "校准中或传感器不可用";
            default:return "原因未上报";
        }
    }
    void frame(long t,long boardMs,long ovf,long gap,int bad,int unavailable,int missing,
               int why1,int dur1,int why2,int dur2,Log log){
        if(t<0 || t<received)return;
        long elapsed=received<0?0:t-received;
        long boardGap=boardTime>=0 && boardMs>=0?(boardMs-boardTime)&0xffffffffL:0;
        if(elapsed>ScopeData.STALE_MS)end("采样中断，未确认恢复",log);
        boolean separated=elapsed>gap || boardGap>gap;
        received=t;boardTime=boardMs;
        if(ovf>=0){
            if(firstOverflows<0)firstOverflows=ovf;
            if(ovf<overflows)counterReset=true;
            overflows=ovf;
        }
        for(int i=0;i<2;i++){
            int bit=1<<i;
            boolean invalid=bad>=0 && (bad&bit)!=0;
            boolean uncalibrated=(unavailable&bit)!=0;
            Channel c=lanes[i];
            int ms=i==0?dur1:dur2;
            boolean timed=invalid && ms>=0 && ms<=65535;
            // A measured time belongs to the latest uninterrupted board episode.
            // On older firmware we can only count consecutive received frames.
            if(c.since>=0 && !c.measured && separated)c.finish("采样不连续，未确认恢复",log);
            if(!invalid && !uncalibrated){
                c.finish((missing&bit)!=0?"数据不完整，未确认恢复":"采样已恢复",log);
                continue;
            }
            if(c.since>=0 && (timed!=c.measured || timed && ms<c.duration))
                c.finish("板端连续计时已重置",log);
            if(c.since<0)c.since=t;
            c.measured=timed;
            c.duration=timed?ms:t-c.since;
            c.cause=invalid?(i==0?why1:why2):4;
            c.frames++;
            if(!c.warned && c.duration>=LIMIT_MS){
                c.warned=true;c.episodes++;
                log.record(c.message("持续采样无效"),true);
            }
        }
    }
    boolean expire(long now,Log log){
        if(received<0 || now-received<=ScopeData.STALE_MS)return false;
        end("采样中断，未确认恢复",log);
        return true;
    }
    void disconnected(Log log){end("连接结束，未确认恢复",log);}
    private void end(String text,Log log){
        for(Channel c:lanes)c.finish(text,log);
        received=boardTime=-1;
    }
    int mask(){return (lanes[0].warned?1:0)|(lanes[1].warned?2:0);}
    String cause(int index){return lanes[index].warned?reason(lanes[index].cause):"";}
    String diagnostics(){
        if(overflows<0 && lanes[0].episodes==0 && lanes[1].episodes==0)return "";
        String counters=overflows<0?"":"车板 ADC DMA 累计溢出 "+overflows+" 次"+
            (counterReset?"（计数已回退，增量未知）":"，首帧后新增 "+(overflows-firstOverflows)+" 次")+"\n";
        return counters+"本次连接持续无效次数   M1 "+lanes[0].episodes+"   M2 "+lanes[1].episodes;
    }
    String summary(){
        int mask=mask();
        if(mask==0)return "";
        if(mask==3){
            if(cause(0).equals(cause(1)))return "M1、M2 "+cause(0);
            return "M1 "+cause(0)+" · M2 "+cause(1);
        }
        Channel c=lanes[mask-1];
        return "M"+mask+" "+reason(c.cause)+" · "+c.time();
    }
    private final class Channel {
        final int number;
        int cause;
        long since=-1,duration,episodes,frames;
        boolean measured,warned;
        Channel(int number){this.number=number;}
        String time(){return (measured && duration==65535?"≥":"")+duration+" ms";}
        String message(String what){
            return "M"+number+" "+what+" · "+reason(cause)+" · "+
                (measured?"板端连续 ":"连续观测 ")+time()+" · 本次连接第 "+episodes+
                " 次，累计 "+frames+" 帧无效"+(overflows<0?"":" · DMA 累计溢出 "+overflows+" 次");
        }
        void finish(String why,Log log){
            if(warned)log.record(message(why),false);
            since=-1;duration=0;warned=measured=false;
        }
    }
}
