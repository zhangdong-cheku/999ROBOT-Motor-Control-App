package com.robot999.xiaomotest;

/** Formatting only. Never infer current or live motor state from a diagnostic snapshot. */
final class LaunchEvidence {
    private LaunchEvidence(){}
    interface Channels { Object read(String key,int index); }

    static String stop(String reason){
        if("adc_clip".equals(reason))return "确认采样触底，双轮锁停，实际电流未知";
        if("start_unstable".equals(reason))return "起步反馈未稳定，双轮锁停";
        return "";
    }

    private static String value(Object raw,long max,String unit){
        long n=SampleQuality.counter(raw);
        return n<0 || n>max?"—":n+unit;
    }

    static String describe(String reason,Object ms,Object mask,Object ovf,Channels channels){
        String headline;
        if("adc_clip".equals(reason)){
            int bits=RailEvidence.integer(mask,1,3);
            String wheels=bits==1?"M1":bits==2?"M2":bits==3?"双路":"通道未知，采样";
            headline=wheels+"触底，实际电流未知";
        }else if("start_unstable".equals(reason))headline="起步反馈未稳定";
        else return "";
        StringBuilder text=new StringBuilder(headline)
                .append("。板端 ").append(value(ms,0xffffffffL," ms"))
                .append("，DMA 累计溢出 ").append(value(ovf,0xffffffffL," 次"))
                .append("。采样端电压（故障前→故障时→故障后）");
        for(int i=0;i<2;i++){
            text.append("。M").append(i+1).append(' ')
                .append(value(channels.read("pre_mv",i),5000,"")).append('→')
                .append(value(channels.read("hit_mv",i),5000,"")).append('→')
                .append(value(channels.read("post_mv",i),5000,"")).append(" mV，占空比 ")
                .append(value(channels.read("duty",i),100,"%")).append("，已驱动 ")
                .append(value(channels.read("run_ms",i),0xffffffffL," ms"));
            // Optional on ble.11+. Keep old snapshots readable when absent.
            int previous=RailEvidence.integer(channels.read("prev_pct",i),0,100);
            long stepAge=SampleQuality.counter(channels.read("step_age_ms",i));
            if(previous>=0 && stepAge>=0 && stepAge<=0xffffffffL)
                text.append("，上一步 ").append(previous).append("%，升幅后 ").append(stepAge).append(" ms");
        }
        return text.toString();
    }
}
