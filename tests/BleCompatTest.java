package com.robot999.xiaomotest;

import java.nio.charset.StandardCharsets;
import java.util.*;
import static com.robot999.xiaomotest.BleCompat.Setup.Op;

public final class BleCompatTest {
    public static void main(String[] args){
        String mac="AA:BB:CC:DD:D8:02",full="999ROBOT-Motor-D802";
        assert full.equals(BleCompat.scanLabel(full,null,false,null,mac));
        assert full.equals(BleCompat.scanLabel(null,full,true,null,mac));
        assert full.equals(BleCompat.scanLabel(null,null,true,full,mac));
        assert BleCompat.scanLabel("999ROBOT",null,true,null,mac).equals("999ROBOT · D802（待核验）");
        assert BleCompat.scanLabel(null,null,true,"999ROBOT · D802（已核验）",mac).contains("待核验");
        assert BleCompat.scanLabel("999ROBOT",null,false,null,mac)==null;
        assert BleCompat.scanLabel("999ROBOT","Speaker",true,null,mac)==null;
        assert BleCompat.scanLabel("Speaker",full,true,full,mac)==null;
        assert BleCompat.scanLabel("999ROBOT-Motorcycle",null,true,null,mac)==null;
        assert BleCompat.scanLabel(null,null,true,null,mac)==null;
        BleCompat.ScanBudget scans=new BleCompat.ScanBudget();
        for(int i=0;i<5;i++)assert scans.waitMs(i*1000)==0;
        assert scans.waitMs(5000)==26000 && scans.waitMs(30000)==1000;
        assert scans.waitMs(31000)==0 && scans.waitMs(31001)==999;

        BleCompat.Setup q=new BleCompat.Setup();
        q.queue(Op.DISCOVER,200);
        assert q.ready(199)==null && q.ready(200)==Op.DISCOVER;
        assert q.submitted(false,true,200) && q.ready(319)==null;
        assert !q.completed(Op.DISCOVER) && q.ready(320)==Op.DISCOVER;
        assert q.submitted(true,true,320) && q.ready(2000)==null;
        assert q.pending(Op.DISCOVER) && !q.pending(Op.WRITE_CCCD);
        assert !q.completed(Op.WRITE_CCCD) && q.completed(Op.DISCOVER);
        assert !q.completed(Op.DISCOVER);
        for(Op op:new Op[]{Op.WRITE_CCCD,Op.READ_CCCD,Op.WRITE_CCCD}){
            q.queue(op,2100);
            assert q.ready(2100)==op && q.submitted(true,false,2100);
            assert q.ready(4000)==null && !q.completed(Op.DISCOVER);
            assert q.completed(op) && !q.completed(op);
        }
        q.queue(Op.WRITE_CCCD,3000);
        assert q.submitted(false,true,3000) && q.submitted(false,true,3120);
        assert q.ready(3359)==null && q.ready(3360)==Op.WRITE_CCCD && !q.submitted(false,true,3360);
        q=new BleCompat.Setup();
        q.queue(Op.WRITE_CCCD,0);
        assert !q.submitted(false,false,1); // no retries for denied access

        String small="{\"action\":\"status\",\"xm\":1}\n";
        assert BleCompat.status(20).equals(small) && BleCompat.status(124).equals(small);
        assert BleCompat.status(125).equals(Drive.STATUS) && BleCompat.status(244).equals(Drive.STATUS);
        assert BleCompat.graphGap(20)>500 && BleCompat.graphGap(61)<ScopeData.STALE_MS;
        assert BleCompat.graphGap(62)>250 && BleCompat.graphGap(125)==ScopeData.GAP_MS;
        ScopeData scope=new ScopeData();scope.graphGap=BleCompat.graphGap(20);
        scope.event(1,"test");assert scope.snapshot.graphGap==scope.graphGap;
        for(int mtu:new int[]{-1,0,22,23,24,60,127,128,185,247,256,517,518,65535}){
            int payload=BleCompat.payload(mtu);
            assert payload==(mtu<23 || mtu>517?20:Math.min(mtu-3,244));
            assert BleCompat.status(payload).equals(mtu>=128 && mtu<=517?Drive.STATUS:small);
            roundTrip(payload,BleCompat.status(payload)+Drive.MAP+Drive.PING+Drive.LOCK);
            roundTrip(payload,"DATA|{\"ev\":\"mot\",\"drive_mask\":3,\"estop\":1,\"motion_ready\":1,\"cool_ms\":[0,0]}\n"+
                "DATA|{\"ev\":\"acs\",\"a\":[-1,0],\"z\":[1,1],\"mv\":[2110,2115],\"pp\":[5,6],\"pk\":[115,12],"+
                "\"lim\":[4000,4000],\"hold\":[1000,1000],\"bad\":0,\"skip\":1}\nMA|0|0|4|0\n");
        }
        BleReport report=new BleReport(full,-51,0);
        report.transportBytes=20;report.boardMtu=23;report.mtuFallback=true;report.setupRetries=1;
        assert report.connection().contains("车板 MTU 23") && report.connection().contains("紧凑");
        assert report.connection().contains("重新建链") && report.connection().contains("订阅重试 1");
        assert !report.checked();
        System.out.println("PASS: scan identity, bounded setup/CCCD, MTU 23..517, compact status and BLE fragmentation.");
    }
    static void roundTrip(int bytes,String wire){
        byte[] raw=wire.getBytes(StandardCharsets.US_ASCII);
        Drive.Lines lines=new Drive.Lines();
        List<String> decoded=new ArrayList<>();
        for(int i=0;i<raw.length;i+=bytes)
            lines.feed(Arrays.copyOfRange(raw,i,Math.min(raw.length,i+bytes)),decoded::add);
        assert decoded.equals(Arrays.asList(wire.split("\n")));
    }
}
