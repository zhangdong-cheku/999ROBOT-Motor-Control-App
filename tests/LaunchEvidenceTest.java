package com.robot999.xiaomotest;

import java.util.HashMap;
import java.util.Map;

public final class LaunchEvidenceTest {
    public static void main(String[] args) throws Exception {
        Map<String,Object[]> sample=new HashMap<>();
        sample.put("pre_mv",new Object[]{2106,2115});
        sample.put("hit_mv",new Object[]{142,142});
        sample.put("post_mv",new Object[]{2089,2093});
        sample.put("duty",new Object[]{40,0});
        sample.put("run_ms",new Object[]{16,-1});
        LaunchEvidence.Channels read=(key,i)->sample.containsKey(key)?sample.get(key)[i]:null;
        String detail=LaunchEvidence.describe("adc_clip",123,3,0,read);
        assert detail.contains("双路触底，实际电流未知") && !detail.contains(" A");
        assert detail.contains("板端 123 ms，DMA 累计溢出 0 次");
        assert detail.contains("M1 2106→142→2089 mV，占空比 40%，已驱动 16 ms");
        assert detail.contains("M2 2115→142→2093 mV，占空比 0%，已驱动 —");
        assert LaunchEvidence.describe("adc_clip",1,1,0,read).startsWith("M1触底");
        assert LaunchEvidence.describe("adc_clip",1,2,0,read).startsWith("M2触底");
        assert LaunchEvidence.stop("adc_clip").contains("实际电流未知");
        assert LaunchEvidence.stop("start_unstable").contains("双轮锁停");
        assert LaunchEvidence.stop("unknown").isEmpty();
        assert LaunchEvidence.describe("other",0,3,0,read).isEmpty();

        assert !detail.contains("上一步");
        sample.put("prev_pct",new Object[]{99,101});
        sample.put("step_age_ms",new Object[]{7,-1});
        String steps=LaunchEvidence.describe("start_unstable",456,0,0,read);
        assert steps.contains("上一步 99%，升幅后 7 ms") && !steps.contains("101%");
        sample.remove("prev_pct");
        sample.put("pre_mv",new Object[]{-1,"2115"});
        sample.put("post_mv",new Object[]{null,5001});
        sample.put("duty",new Object[]{101,3.5});
        sample.put("run_ms",new Object[]{0,0xffffffffL});
        String incomplete=LaunchEvidence.describe("start_unstable",0xffffffffL,0,0xffffffffL,read);
        assert incomplete.contains("起步反馈未稳定") && !incomplete.contains("触底");
        assert incomplete.contains("板端 4294967295 ms，DMA 累计溢出 4294967295 次");
        assert incomplete.contains("M1 —→142→— mV，占空比 —，已驱动 0 ms");
        assert incomplete.contains("M2 —→142→— mV，占空比 —，已驱动 4294967295 ms");
        String absent=LaunchEvidence.describe("adc_clip",null,4,"0",(key,i)->null);
        assert absent.contains("通道未知") && !absent.contains("双路") && !absent.contains("0");
        // Round-trip through the existing bounded history codec and preserve event order.
        HistoryData log=new HistoryData();
        log.add(10,"D802","板端保护",LaunchEvidence.stop("adc_clip"),true);
        log.add(11,"D802","驱动快照",detail,true);
        log.add(12,"D802","驱动快照",detail,true);
        log.add(13,"D802","驱动快照",incomplete,true);
        HistoryData restored=HistoryData.decode(log.encode());
        assert restored.snapshot().size()==3;
        assert restored.snapshot().get(0).message.equals(incomplete);
        assert restored.snapshot().get(1).message.equals(detail) && restored.snapshot().get(1).count==2;
        assert restored.snapshot().get(2).message.equals(LaunchEvidence.stop("adc_clip"));
        System.out.println("PASS: D802 launch snapshots, stop reasons, invalid readings and history round-trip.");
    }
}
