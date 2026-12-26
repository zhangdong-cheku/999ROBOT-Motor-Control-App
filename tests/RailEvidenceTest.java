package com.robot999.xiaomotest;

public final class RailEvidenceTest {
    public static void main(String[] args) {
        RailEvidence e=new RailEvidence();
        // Xiaomi 13 Ultra, 14:11:47.858. No explicit raw-ADC flag on ble.4.
        assert RailEvidence.mask(-1,3,142,142,-28873,-29012)==3;
        assert RailEvidence.mask(-1,3,2114,2119,125,70)==0;
        assert RailEvidence.mask(-1,3,142,142,ScopeData.MISSING,-29012)==0;
        assert RailEvidence.mask(-1,3,142,1950,-28873,-2283)==0;
        assert RailEvidence.mask(0,3,142,142,-28873,-29012)==0;
        assert RailEvidence.mask(1,3,2100,2111,40,-19)==1;
        assert RailEvidence.mask(-1,0,142,142,-28873,-29012)==0;
        e.observe(1,1000);
        assert e.recent(1,1399) && !e.recent(2,1001) && !e.recent(1,1401);
        e.reset();assert !e.recent(1,1001);
        ScopeData s=new ScopeData();
        s.push(1,-28873,34,142,2110,15,20,3,28873,40,1);
        s.event(2,"M1 ADC");
        assert s.snapshot.clipped==1 && s.sample(ScopeData.CURRENT,0,0)==ScopeData.MISSING;
        assert s.snapshot.sample(ScopeData.VOLTAGE,0,0)==142;
        assert s.snapshot.sample(ScopeData.PEAK,0,0)==ScopeData.MISSING;
        assert s.sample(ScopeData.PEAK,1,0)==40;
        s.push(10,-53,12,2100,2111,12,10,3,130,129,0);
        assert s.clipped==0 && s.sample(ScopeData.CURRENT,0,0)==-53 && s.snapshot.clipped==1;
        ble6Scope();
        ble6Protection();
        System.out.println("PASS: D802 legacy rail, ble.6 independent samples/peaks, startup notices, protection evidence and replay.");
    }
    static void ble6Scope(){
        ScopeData d=new ScopeData();
        // M1 latest is bad, M2 had an earlier confirmed clip but the latest sample is valid.
        d.push(10,-28400,20,142,2115,12000,23,3,4820,1650,2,1,1);
        assert d.sample(ScopeData.CURRENT,0,0)==ScopeData.MISSING;
        assert d.sample(ScopeData.RIPPLE,0,0)==ScopeData.MISSING;
        assert d.sample(ScopeData.VOLTAGE,0,0)==142;
        assert d.sample(ScopeData.PEAK,0,0)==4820;
        assert d.sample(ScopeData.CURRENT,1,0)==20 && d.sample(ScopeData.RIPPLE,1,0)==23;
        assert d.sample(ScopeData.PEAK,1,0)==1650 && d.clipped==2;
        assert d.alarm.isEmpty() && d.snapshot==null && d.skipHint(10)==1;
        // The period can have no valid peaks. A clean zero remains a real value.
        d.push(110,ScopeData.MISSING,0,142,2115,ScopeData.MISSING,8,3,-1,0,0,1,0);
        assert d.peaks && d.sample(ScopeData.PEAK,0,0)==ScopeData.MISSING;
        assert d.sample(ScopeData.PEAK,1,0)==0 && d.sample(ScopeData.CURRENT,1,0)==0;
        assert d.skipHint(1809)==1 && d.skipHint(1810)==0;
        d.push(1900,12,-4,2112,2114,30,20,3,4650,88,3,0,3);
        assert d.sample(ScopeData.CURRENT,0,0)==12 && d.sample(ScopeData.PEAK,0,0)==4650;
        assert d.skipHint(1901)==3;
        d.event(1902,"总线过流急停");
        assert d.skipHint(1902)==0 && d.snapshot.bad==0 && d.snapshot.clipped==3;
        assert d.alarmTime.length()==8 && d.snapshot.alarmTime.equals(d.alarmTime);
        ScopeData next=new ScopeData();
        next.inheritAlarm(d);
        assert next.priorSession && next.count==0 && next.alarmTime.equals(d.alarmTime);
        next.push(1910,0,0,140,141,0,0,3,-1,-1,0,3,2);
        assert next.skipHint(1911)==2 && next.peaks;
        assert next.sample(ScopeData.PEAK,1,0)==ScopeData.MISSING;
        assert next.snapshot.sample(ScopeData.PEAK,0,0)==4650;
        next.event(1912,"总线过流急停");
        assert !next.priorSession && next.alarmAt==1912 && next.snapshot.bad==3;
    }
    static void ble6Protection(){
        RailEvidence e=new RailEvidence();
        assert RailEvidence.badMask(null)==-1 && RailEvidence.badMask(0L)==0;
        assert RailEvidence.badMask(2)==2 && RailEvidence.badMask("0")==3;
        assert RailEvidence.badMask(0.5)==3 && RailEvidence.badMask(4)==3;
        assert RailEvidence.skipMask(2)==2 && RailEvidence.skipMask(null)==0;
        assert RailEvidence.skipMask(-1)==0 && RailEvidence.skipMask(3.5)==0;
        assert RailEvidence.integer(-2147483648,-100000,100000)==ScopeData.MISSING;
        assert RailEvidence.integer(-1,0,150000)==ScopeData.MISSING;
        // Events can arrive before or after adc_clip. The frame's own mask wins in both cases.
        assert e.branch(1,1,19410,-1,1).contains("失真") && !e.branch(1,1,null,-1,1).contains(" A");
        assert !e.bus(1,20000,1).contains(" A") && !e.bus(2,20000,1).contains(" A");
        assert !e.bus(3,null,1).contains(" A") && !e.bus(0,null,1).contains(" A");
        assert e.branch(2,1,2500,2000,1).contains("2.50 A");
        e.observe(3,100);
        assert e.branch(1,0,19410,142,101).contains("19.41 A");
        assert e.bus(0,20000,101).contains("20.00 A");
        assert !e.branch(1,-1,19410,142,101).contains(" A");
        assert !e.bus(-1,20000,101).contains(" A");
        assert e.bus(-1,20000,501).contains("20.00 A");
    }
}
