package com.robot999.xiaomotest;

public final class BleReportTest {
    private static BleReport ready(){
        BleReport r=new BleReport("999ROBOT-Motor-D802",-52,50);
        r.stage("DISCOVER","",100);
        r.profile(0,true,true,true,true,true,true);
        r.stage("BOND","",115);
        r.stage("MTU","",500);
        r.stage("SUBSCRIBE","",600);
        r.subscribeCode=0;
        r.stage("CHECK","",620);
        r.written(0,11);
        r.motor(700);
        r.stage("ONLINE","",700);
        return r;
    }
    public static void main(String[] args){
        // Octets are little endian. Invalid and absent reports must remain distinguishable.
        assert BleReport.decode(null)==BleReport.NO_MAP;
        assert BleReport.decode("")==BleReport.NO_MAP;
        assert BleReport.decode("ffffffff1f")==((1L<<37)-1);
        assert BleReport.range(BleReport.decode("FFFFFFFF1F")).equals("0–36");
        assert BleReport.range(BleReport.decode("0100000010")).equals("0、36");
        assert BleReport.range(BleReport.decode("8003000000")).equals("7–9");
        assert BleReport.range(BleReport.decode("A4DE000001")).equals("2、5、7、9–12、14–15、32");
        for(String s:new String[]{"ffffffff20","0100000000","0000000000","ffffffff7f",
                "ffffffffff","0000","ffffffffff0","0x00000000","00000000zz","０３００００００００"})
            assert BleReport.decode(s)==BleReport.INVALID_MAP:s;
        for(int i=0;i<37;i++){
            long set=(1L<<i) | (1L<<((i+1)%37));
            StringBuilder hex=new StringBuilder();
            for(int k=0;k<5;k++)hex.append(String.format("%02x", (set>>>(k*8))&255));
            assert BleReport.decode(hex.toString())==set;
        }
        assert BleReport.intervalMs(6).equals("7.5 ms");
        assert BleReport.intervalMs(7).equals("8.75 ms");
        assert BleReport.intervalMs(9).equals("11.25 ms");
        assert BleReport.intervalMs(3200).equals("4000 ms");
        assert BleReport.intervalMs(-1).equals("未测");
        assert BleReport.phy(1).equals("LE 1M") && BleReport.phy(2).equals("LE 2M");
        assert BleReport.phy(3).equals("LE Coded") && BleReport.phy(0).equals("未测");
        assert !BleReport.validRssi(127) && !BleReport.validRssi(-128);
        BleReport r=ready();
        assert r.checked() && r.level(710)==BleReport.GOOD;
        assert r.acks==0 && r.channels==BleReport.NO_MAP;
        assert r.mtuLabel().contains("20 字节");
        r.mtu=517;r.mtuCode=0;
        assert r.mtuLabel().contains("244 字节");
        r.mtu=23;assert r.mtuLabel().contains("20 字节");
        r.map("0100000010",127,12,0,300);
        assert Long.bitCount(r.channels)==2 && !r.weak();
        assert r.level(710)==BleReport.GOOD;
        assert r.linkLabel().contains("15 ms") && r.linkLabel().contains("3000 ms");
        r.map("",-81,0,-1,0);
        assert r.weak() && r.level(710)==BleReport.WATCH && r.linkLabel().isEmpty();
        r.map("ffffffff1f",-65,12,0,300);
        r.motor(800); r.written(0,19);
        assert r.maxGap==100 && r.slowest==19 && r.timing(801).contains("平均 15 ms");
        r.ack(-1);r.ack(19);r.ack(25);
        assert r.acks==3 && r.timedAcks==2 && r.timing(802).contains("往返平均 22 ms");
        assert r.level(1450)==BleReport.GOOD && r.level(1451)==BleReport.WATCH;
        r.motor(1499);assert r.level(1499)==BleReport.WATCH && r.maxGap==699;
        r=ready();
        r.retries=1;r.retryCode=133;
        assert r.level(720)==BleReport.WATCH && r.connection().contains("133");
        r.written(5,100);assert r.level(720)==BleReport.BAD && r.title(720).contains("写入");
        r=ready();
        r.stage("CLOSING","",800);r.stage("OFF","已断开连接",850);
        assert r.level(9900)==BleReport.GOOD;
        r.stage("OFF","连接已断开，请重新连接",9901);
        assert !r.unexpectedEnd();
        r=ready();
        r.stage("OFF","小车状态超时，请重连",3900);
        assert r.level(3900)==BleReport.BAD && r.unexpectedEnd();
        r=new BleReport(null,127,500);
        assert !r.checked() && r.level(500)==BleReport.NONE;
        r.profile(0,true,true,true,true,true,false);
        assert !r.profileOk() && r.title(501).contains("不匹配") && r.txCheck().contains("缺少 CCCD");
        r.profile(0,true,true,false,true,true,true);
        assert r.rxCheck().contains("不支持");
        r.profile(133,false,false,false,false,false,false);
        assert r.title(501).contains("发现失败") && !r.title(501).contains("不匹配");
        r=ready();r.subscribeCode=5;
        assert !r.checked() && r.level(730)==BleReport.BAD && r.title(730).contains("订阅");
        r=ready();r.timeoutCount=1;
        assert r.level(730)==BleReport.WATCH && r.connection().contains("超时");
        r=new BleReport("D802",-53,10);
        r.stage("PAIR","",15);r.stage("OFF","配对超时",30015);
        assert r.title(30015).contains("配对") && r.advice(30015).contains("通知栏");
        assert r.connection().contains("30000 ms") && !r.bond;
        r=new BleReport("D802",-53,10);
        r.stage("PAIR","",15);r.stage("CONNECT","",2300);
        assert r.bond && r.connection().contains("2285 ms") && !r.checked();
        System.out.println("BleReportTest passed");
    }
}
