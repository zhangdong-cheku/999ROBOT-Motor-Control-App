package com.robot999.xiaomotest;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
public final class DriveTest {
    static void frame(Drive d,long when,int locked) {
        assert !d.motor(when,locked,1,0,3,3,0,0,3,1,2,"ok");
    }
    static Drive ready(){
        Drive d=new Drive();frame(d,5,1);
        assert !d.hold(Drive.UP,6);
        assert Drive.STOP.equals(d.beginRecovery(7));d.stopConfirmed();frame(d,8,1);
        assert Drive.CLEAR.equals(d.recoveryCommand(8));frame(d,9,0);assert !d.allowed(9);
        d.clearConfirmed();frame(d,20,0);
        assert d.allowed(21);
        return d;
    }
    public static void main(String[] args){
        assert Drive.cmd("stop").equals("{\"action\":\"stop\"}\n");
        assert Drive.save(7,1,-2).equals("@MDBG {\"action\":\"mapping.set\",\"session\":7,\"left\":1,\"right\":-2,\"save\":1}\n");
        int[][] axis={{0,0},{100,0},{-100,0},{0,-100},{0,100}};
        for(int key=1;key<=4;key++){
            Drive d=ready();
            assert d.hold(key,35);assert !d.hold(1,36);
            String cmd=d.next(35);
            assert cmd.equals("{\"action\":\"robot.drive\",\"linear\":"+axis[key][0]+",\"turn\":"+axis[key][1]+",\"lease\":300,\"seq\":1}\n");
            assert d.next(137)==null;assert !d.ack(2,0);assert d.next(138)==null;
            assert !d.ack(1,0);assert d.next(140)!=null;
            d.release();assert d.next(250)==null && d.held==0;
        }
        Drive d=ready();assert d.hold(1,33);d.next(33);assert d.ack(1,3);assert !d.allowed(40);
        d=ready();assert d.hold(1,31);d.next(31);assert d.timedOut(280);assert d.next(280)==null;
        d=ready();assert !d.hold(1,730);assert d.motor(750,0,1,0,3,3,0,0,3,1,2,"ok");
        d=ready();assert d.motor(30,0,1,0,3,3,2,0,3,1,2,"ok");assert !d.hold(1,31);
        d=ready();assert d.motor(30,0,1,1,3,3,0,0,3,1,2,"ok");
        d=ready();assert d.motor(30,1,1,0,3,3,0,0,3,1,2,"ok");assert !d.allowed(35);
        d=new Drive();assert d.beginRecovery(1)==null;
        d.motor(10,1,1,0,3,3,0,0,3,0,0,"ok");assert d.canPrepare(11);assert Drive.STOP.equals(d.beginRecovery(12));
        d.stopConfirmed();d.motor(13,1,1,0,3,3,0,0,3,0,0,"ok");
        assert d.recoveryCommand(13)==null && !d.pending && !d.recovering;
        // Only the two-channel (3) and full six-channel (63) boards are accepted. A partial mask is not.
        d.motor(20,1,1,0,15,15,0,0,15,1,2,"ok");assert !d.dual && !d.six && !d.canPrepare(21);
        assert d.beginRecovery(22)==null;
        frame(d,30,1);assert Drive.STOP.equals(d.beginRecovery(31));d.stopConfirmed();
        frame(d,32,1);assert Drive.CLEAR.equals(d.recoveryCommand(32));assert d.timedOut(1900);
        d.disarm();d.clearConfirmed();frame(d,1950,0);assert !d.allowed(1951);
        // A stopped but isolated chassis can acknowledge a trip. No clear until a new, healthy frame.
        for(int bad=1;bad<=3;bad++){
            d=new Drive();d.motor(1,1,0,0,3,3,bad,bad,3,1,2,"channels_isolated");
            assert !d.canPrepare(2) && d.canRecover(2);
            assert Drive.STOP.equals(d.beginRecovery(3)) && d.beginRecovery(4)==null;
            assert d.recoveryCommand(5)==null && !d.hold(Drive.UP,6);
            frame(d,7,1);assert d.recoveryCommand(7)==null;
            d.stopConfirmed();assert d.recoveryCommand(8)==null;
            d.motor(50,1,1,0,3,3,bad,bad,3,1,2,"ok");assert d.recoveryCommand(50)==null;
            d.motor(170,1,1,0,3,3,bad,0,3,1,2,"ok");assert d.recoveryCommand(170)==null;
            d.motor(300,1,1,0,3,3,0,0,1,1,2,"ok");assert d.recoveryCommand(300)==null;
            frame(d,550,1);assert Drive.CLEAR.equals(d.recoveryCommand(550));
            assert d.recoveryCommand(551)==null && !d.allowed(551);
            d.clearConfirmed();assert !d.allowed(552);
            frame(d,600,0);assert d.allowed(601) && d.next(601)==null && d.held==0;
        }
        // Sustained sensor faults time out, including when reports keep arriving.
        d=new Drive();d.motor(1,1,0,0,3,3,3,0,3,1,2,"channels_isolated");
        d.beginRecovery(2);d.stopConfirmed();
        for(int t=100;t<=4000;t+=100){
            assert !d.motor(t,1,0,0,3,3,3,0,3,1,2,"channels_isolated");
            assert d.recoveryCommand(t)==null;
        }
        assert d.timedOut(4002);d.disarm();frame(d,4010,1);assert d.recoveryCommand(4011)==null;
        d.beginRecovery(4012);d.stopConfirmed();d.disarm();frame(d,4020,1);assert d.recoveryCommand(4021)==null;
        d.beginRecovery(4022);d.stopConfirmed();assert d.motor(4100,1,1,0,3,3,2,2,3,1,2,"ok");
        assert d.recoveryCommand(4101)==null;
        frame(d,4120,1);d.beginRecovery(4121);d.stopConfirmed();
        assert d.motor(4900,1,1,0,3,3,0,0,3,1,2,"ok") && d.recoveryCommand(4900)==null;
        d.motor(5000,1,1,1,3,3,0,0,3,1,2,"ok");assert d.beginRecovery(5001)==null;
        d.motor(5010,1,1,0,3,3,1,0,3,1,2,"ok",1);d.beginRecovery(5011);d.stopConfirmed();
        d.motor(5012,1,1,0,3,3,1,0,3,1,2,"ok",1);assert Drive.CLEAR.equals(d.recoveryCommand(5012));
        d.clearConfirmed();assert d.motor(5013,0,1,0,3,3,1,0,3,1,2,"ok",1);assert !d.allowed(5014);
        System.out.println("PASS: stop acknowledgement, recovery, persistent isolation, cooldown, cancellation, interlocks.");
        assert ConnectRetry.delay(true,133,0,10000)==550 && ConnectRetry.delay(true,133,2,8800)==1450;
        assert ConnectRetry.delay(true,133,3,9000)<0 && ConnectRetry.delay(true,133,1,1200)<0;
        assert ConnectRetry.delay(false,133,0,10000)<0 && ConnectRetry.delay(true,8,0,10000)<0;
        ScopeData sc=new ScopeData();
        assert !sc.fresh(0) && sc.sample(0,0,0)==ScopeData.MISSING;
        sc.push(20,-355,381,1540,1700,10,20,3,2020,880);
        assert sc.sample(0,0,0)==-355 && sc.sample(3,0,0)==2020 && sc.fresh(820) && !sc.fresh(821);
        sc.setThresholds(4000,4200,1000,1250);
        sc.event(21,"M1 过流");sc.event(30,"单路过流");
        assert sc.snapshot!=null && sc.snapshot.alarmAt==21 && sc.snapshot.hold[1]==1250;
        for(int i=1;i<=1500;i++)sc.push(20+10*i,i,i,1500,1670,42,96,1,99,424);
        assert sc.count==ScopeData.CAP && sc.sample(0,0,0)==1500 && sc.sample(0,0,1279)==221;
        assert sc.sample(0,1,0)==ScopeData.MISSING && sc.sample(3,1,0)==ScopeData.MISSING;
        assert sc.sample(1,1,0)==1670 && sc.sample(2,0,0)==42 && sc.snapshot.sample(0,0,0)==-355;
        sc.event(15999,"M2 堵转");assert sc.snapshot.alarm.equals("M2 堵转");
        System.out.println("PASS: bounded GATT retries, signed current, board peaks, invalid samples, ring buffer, trip replay.");
        Drive.Lines reader=new Drive.Lines(); ArrayList<String> lines=new ArrayList<>();
        for(byte b:"DATA|{\"ev\":\"mot\"}\r\nMA|3|0|0|1\n".getBytes(StandardCharsets.US_ASCII))
            reader.feed(new byte[]{b},lines::add);
        assert lines.size()==2 && lines.get(1).equals("MA|3|0|0|1");
        reader.feed(new byte[5000],lines::add);reader.feed("\nOK\n".getBytes(StandardCharsets.US_ASCII),lines::add);
        assert lines.size()==3 && lines.get(2).equals("OK");
        System.out.println("PASS: directions, stop, lease, sequence, lock, stale state, mapping, faults, fragmented BLE.");
    }
}
