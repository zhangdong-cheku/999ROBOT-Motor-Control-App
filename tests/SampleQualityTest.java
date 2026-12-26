package com.robot999.xiaomotest;

import java.util.ArrayList;
import java.util.List;

public final class SampleQualityTest {
    private static final class Trace implements SampleQuality.Log {
        final SampleQuality quality=new SampleQuality();
        final List<String> starts=new ArrayList<>(),ends=new ArrayList<>();
        @Override public void record(String s,boolean fault){(fault?starts:ends).add(s);}
        void frame(long now,int mask,int duration){
            quality.frame(now,now,17,750,mask,0,0,1,duration,2,duration,this);
        }
        void legacy(long now,int mask){
            quality.frame(now,-1,-1,380,mask,0,0,-1,-1,-1,-1,this);
        }
    }
    public static void main(String[] args){
        transientSamples();
        continuous();
        diagnostics();
        legacy();
        interruptions();
        protection();
        System.out.println("PASS: per-channel 300ms threshold, real gaps, ADC/DMA evidence, recovery, stale/legacy and protection.");
    }
    private static void transientSamples(){
        Trace t=new Trace();
        t.frame(0,3,2);
        assert t.quality.mask()==0 && t.quality.summary().isEmpty();
        // Independent short invalid windows 500ms apart do not prove a continuous fault.
        for(int n=1;n<=50;n++)t.frame(n*500,3,2);
        t.frame(25500,0,0);
        assert t.starts.isEmpty() && t.ends.isEmpty();
        ScopeData d=new ScopeData();
        d.push(100,9000,9000,142,140,500,500,3,1350,-1,0,3,3);
        for(int i=0;i<2;i++){
            assert d.sample(ScopeData.CURRENT,i,0)==ScopeData.MISSING;
            assert d.sample(ScopeData.RIPPLE,i,0)==ScopeData.MISSING;
        }
        assert d.sample(ScopeData.VOLTAGE,0,0)==142 && d.sample(ScopeData.PEAK,0,0)==1350;
        assert d.sample(ScopeData.PEAK,1,0)==ScopeData.MISSING && d.alarm.isEmpty();
        d.push(200,0,-5,2100,2105,15,21,3,0,8,0,0,0);
        assert d.sample(ScopeData.CURRENT,0,0)==0 && d.sample(ScopeData.CURRENT,0,1)==ScopeData.MISSING;
        assert d.sample(ScopeData.CURRENT,1,0)==-5 && d.sample(ScopeData.PEAK,0,0)==0;
        assert SampleQuality.counter(4294967295L)==4294967295L;
        assert SampleQuality.counter(4294967296L)==-1 && SampleQuality.counter(-1)==-1;
        assert SampleQuality.counter("2")==-1 && SampleQuality.counter(1.1)==-1;
    }
    private static void continuous(){
        Trace t=new Trace();
        t.frame(0,3,299);
        assert t.quality.mask()==0;
        t.quality.frame(1,1,17,750,3,0,0,1,300,2,299,t);
        assert t.quality.mask()==1 && t.starts.size()==1 && t.quality.summary().contains("ADC");
        t.quality.frame(2,2,18,750,3,0,0,1,301,2,300,t);
        assert t.quality.mask()==3 && t.starts.size()==2 && t.quality.summary().contains("M2 DMA");
        assert t.starts.get(1).contains("300 ms") && t.starts.get(1).contains("18 次");
        t.frame(102,2,400);
        assert t.quality.mask()==2 && t.ends.size()==1 && t.ends.get(0).contains("M1 采样已恢复");
        t.frame(202,2,500);t.frame(302,0,0);
        assert t.ends.size()==2 && t.ends.get(1).contains("500 ms") && t.starts.size()==2;
        t.frame(802,1,301);
        assert t.starts.size()==3 && t.starts.get(2).contains("第 2 次");
        t.frame(1302,1,10);
        assert t.ends.size()==3 && t.ends.get(2).contains("重置") && t.quality.mask()==0;
        t.frame(1802,1,65535);t.frame(2302,1,65535);
        assert t.quality.mask()==1 && t.quality.summary().contains("≥65535") && t.starts.size()==4;
        assert SampleQuality.reason(3).contains("采样窗") && SampleQuality.reason(4).contains("传感器");
        assert SampleQuality.reason(0).equals(SampleQuality.reason(-1));
    }
    private static void legacy(){
        Trace t=new Trace();
        t.legacy(0,1);t.legacy(100,1);t.legacy(200,1);t.legacy(299,1);
        assert t.starts.isEmpty();
        t.legacy(300,1);
        assert t.starts.size()==1 && t.starts.get(0).contains("连续观测 300 ms");
        t.legacy(400,0);
        assert t.ends.size()==1 && t.ends.get(0).contains("采样已恢复");
        t.legacy(500,2);t.legacy(900,2);
        assert t.quality.mask()==0;
        t.legacy(1200,2);t.legacy(1600,2);
        assert t.quality.mask()==0 && t.ends.size()==2 && t.ends.get(1).contains("采样不连续");
        Trace older=new Trace();
        older.quality.frame(0,0xffffffc0L,-1,380,-1,2,0,0,-1,0,-1,older);
        older.quality.frame(300,236,-1,380,-1,2,0,0,-1,0,-1,older);
        assert older.quality.mask()==2 && older.quality.cause(1).contains("校准");
        older.legacy(400,-1);
        assert older.ends.size()==1;
    }
    private static void diagnostics(){
        Trace t=new Trace();
        BleReport report=new BleReport("D802",-60,0);
        report.samples=t.quality;
        assert !report.timing(0).contains("DMA");
        t.frame(0,1,151);
        t.quality.frame(150,150,20,380,1,0,0,3,301,0,0,t);
        t.quality.frame(250,250,22,380,1,0,0,2,401,0,0,t);
        assert t.quality.cause(0).contains("DMA") && t.starts.size()==1 && t.ends.isEmpty();
        assert report.timing(250).contains("首帧后新增 5 次") && report.timing(250).contains("M1 1");
        t.quality.frame(350,350,2,380,0,0,1,0,-1,0,-1,t);
        assert t.ends.size()==1 && t.ends.get(0).contains("未确认恢复") && t.ends.get(0).contains("401 ms");
        assert report.timing(350).contains("增量未知");
    }
    private static void interruptions(){
        Trace t=new Trace();
        t.frame(10,1,350);
        assert !t.quality.expire(810,t) && t.quality.expire(811,t);
        assert !t.quality.expire(1000,t) && t.quality.mask()==0 && t.ends.size()==1;
        assert t.ends.get(0).contains("未确认恢复") && t.ends.get(0).contains("350 ms");
        t.frame(1100,3,1);t.quality.disconnected(t);
        assert t.starts.size()==1 && t.ends.size()==1;
        t.frame(2100,2,480);t.quality.disconnected(t);t.quality.disconnected(t);
        assert t.ends.size()==2 && t.ends.get(1).contains("连接结束");
        Trace late=new Trace();
        late.legacy(1,3);late.legacy(1000,3);
        assert late.starts.isEmpty() && late.ends.isEmpty();
    }
    private static void protection(){
        RailEvidence rail=new RailEvidence();
        assert rail.beginClip(1,0,false) && !rail.beginClip(1,10,true);
        assert rail.beginClip(3,20,false) && !rail.beginClip(3,520,true);
        assert !rail.beginClip(3,1020,true) && !rail.beginClip(0,1520,true);
        assert rail.beginClip(1,1550,false);
        rail.reset();assert rail.beginClip(1,1560,true);
        Trace t=new Trace();
        t.frame(100,3,6);
        ScopeData scope=new ScopeData();
        scope.push(100,9,0,142,141,5,6,3,98,33,3,3,0);
        scope.event(100,"双路触底");
        assert t.quality.mask()==0 && scope.alarmAt==100 && scope.snapshot.clipped==3;
        scope.event(105,"总线过流急停");
        assert scope.alarmAt==105 && scope.alarm.contains("急停") && t.starts.isEmpty();
        t.frame(400,3,306);
        assert t.quality.mask()==3 && scope.snapshot.alarm.equals("总线过流急停");
    }
}
