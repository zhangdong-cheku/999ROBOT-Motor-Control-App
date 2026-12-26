package com.robot999.xiaomotest;

/** Virtual button, ACK and motor events. No Android, Bluetooth or motor access. */
public final class TimedDriveTest {
    private static final int[][] AXES={{0,0},{100,0},{-100,0},{0,-100},{0,100}};

    private static Drive ready(int ms,Object cap){
        Drive d=new Drive();
        assert !d.single() && d.tapMs()==65 && d.forwardLevel()==1 && d.firstWriteMs()==245;
        DriveTest.frame(d,1,1);
        assert !d.forwardReport(true,1,5,cap,0,0);
        assert d.selectSingle(true,ms) && d.selectForward(5,2,244);
        assert d.forwardCeiling(5)==(cap==null?100:((Number)cap).intValue());
        assert d.selectSingle(false) && d.tapMs()==ms && d.firstWriteMs()==245;
        assert d.selectSingle(true) && d.tapMs()==ms && d.forwardLevel()==5;
        assert d.locked && d.sequence==0 && d.next(3)==null;
        assert Drive.STOP.equals(d.beginRecovery(4)) && !d.selectSingle(false,65);
        d.stopConfirmed();DriveTest.frame(d,5,1);
        assert Drive.CLEAR.equals(d.recoveryCommand(6)) && !d.selectSingle(true,300);
        d.clearConfirmed();DriveTest.frame(d,10,0);
        assert d.allowed(11) && !d.selectSingle(false,65) && d.single() && d.tapMs()==ms;
        return d;
    }

    private static void rangeAndAge(){
        Drive d=new Drive();DriveTest.frame(d,1,1);
        assert d.selectSingle(true,731);
        for(int ms:new int[]{Integer.MIN_VALUE,-1,0,64,1001,Integer.MAX_VALUE}){
            assert !d.selectSingle(true,ms) && d.single() && d.tapMs()==731;
        }
        for(int ms:new int[]{65,94,95,96,244,245,246,300,600,731,1000}){
            d=ready(ms,100);
            int limit=Math.min(ms,245);
            assert d.firstWriteMs()==limit;
            assert !d.hold(Drive.UP,300,limit) && !d.hold(Drive.UP,300,-1);
            assert d.hold(Drive.UP,300,limit-1) && !d.firstExpired(300);
            assert d.firstExpired(301) && d.next(301)==null;
            d.release();
            assert d.sequence==0 && d.next(305)==null;
            assert d.hold(Drive.UP,310,20) && Drive.isDrive(d.next(310));
            assert !d.tapDue(d.token(),290+ms-1) && d.tapDue(d.token(),290+ms);
        }
    }

    private static int fullPress(int key,int ms){
        Drive d=ready(ms,100);
        assert d.hold(key,100) && !d.selectSingle(true,65) && !d.selectForward(1,100,244);
        long id=d.token();
        int packets=0;
        for(int dt=0;dt<=ms;dt++){
            int now=100+dt;
            if(dt>0 && dt%100==0){
                assert !d.motor(now,0,1,0,3,3,0,0,0,1,2,"ok");
                assert !d.forwardReport(true,1,5,100,52,46);
            }
            if(dt%95==20)assert d.awaiting==packets && !d.ack(packets,0);
            assert !d.timedOut(now) && d.tapDue(id,now)==(dt==ms);
            String cmd=d.next(now);
            if(dt<ms && dt%95==0){
                packets++;
                String expected="{\"action\":\"robot.drive\",\"linear\":"+AXES[key][0]+
                    ",\"turn\":"+AXES[key][1]+",\"lease\":300,\"seq\":"+packets+
                    (key==Drive.UP?",\"fwd\":5":"")+"}\n";
                assert expected.equals(cmd) : "key="+key+" duration="+ms+" elapsed="+dt;
            }else assert cmd==null;
        }
        assert packets==1+(ms-1)/95 && d.forwardLevel()==5;
        assert Drive.STOP.equals(d.stopGesture(false)) && d.armed && !d.locked;
        assert !d.liveTap(id) && !d.ack(packets,0) && d.next(101+ms)==null;
        d.stopConfirmed();DriveTest.frame(d,102+ms,0);
        assert !d.stopping() && d.allowed(103+ms) && d.next(103+ms)==null;
        return packets;
    }

    private static void interruptAndRepeat(){
        // Release, sliding out and cancellation share stopGesture(false).
        // A central STOP uses true. Neither may replay the pending renewal.
        for(boolean explicit:new boolean[]{false,true}){
            Drive d=ready(1000,null);
            assert d.hold(Drive.UP,100) && Drive.isDrive(d.next(100));
            long old=d.token();
            assert !d.ack(1,0) && Drive.isDrive(d.next(195));
            assert Drive.STOP.equals(d.stopGesture(explicit)) && d.waitingForStop();
            assert !d.ack(2,0) && d.stopGesture(false)==null;
            DriveTest.frame(d,197,0); // an idle report before the STOP acknowledgement
            assert !d.hold(Drive.UP,198) && d.next(198)==null;
            d.stopConfirmed();TapReleaseTest.zero(d,199,0,0,0,0);
            assert !d.hold(Drive.UP,200);
            DriveTest.frame(d,201,0);
            assert d.hold(Drive.UP,202) && d.next(202).contains("\"fwd\":5");
            assert d.token()!=old && !d.tapDue(old,1100) && !d.tapDue(d.token(),1100);
            assert !d.ack(2,0) && d.awaiting==3 && d.next(297)==null;
            assert !d.ack(3,0) && Drive.isDrive(d.next(298));
            assert Drive.STOP.equals(d.stopGesture(false));
        }
    }

    private static void interlocks(){
        Drive d=ready(1000,100);
        assert d.hold(Drive.UP,100) && Drive.isDrive(d.next(100));
        assert !d.ack(2,0) && d.next(195)==null && !d.timedOut(344) && d.timedOut(345);
        assert !d.ack(1,0) && d.next(345)==null;
        assert d.motor(346,0,1,0,3,3,0,0,3,1,2,"ok") && !d.armed;
        d=ready(1000,100);
        assert d.hold(Drive.UP,100) && Drive.isDrive(d.next(100));
        assert d.ack(1,3) && !d.armed && !d.liveTap(d.token()) && d.next(195)==null;
        for(String fault:new String[]{"adc_clip","start_unstable","bus_ocp"}){
            d=ready(1000,100);
            assert d.hold(Drive.UP,100) && Drive.isDrive(d.next(100));
            assert !d.ack(1,0) && Drive.isDrive(d.next(195));
            assert d.motor(210,1,0,0,3,3,0,0,3,1,2,fault);
            assert d.locked && !d.armed && !d.liveTap(d.token()) && !d.ack(2,0);
            DriveTest.frame(d,250,1);
            assert !d.hold(Drive.UP,255) && d.next(290)==null && d.recoveryCommand(300)==null;
        }
        for(Object cap:new Object[]{null,96,98,100L}){
            d=ready(1000,cap);
            assert d.hold(Drive.UP,100) && d.next(100).contains("\"fwd\":5") && !d.ack(1,0);
            assert !d.forwardReport(true,1,5,cap,34,34) && d.next(195).contains("\"fwd\":5");
            assert !d.ack(2,0);
            // Losing an explicit cap must not silently promote a limited board to 100%.
            Object changed=cap==null?Integer.valueOf(98):null;
            assert d.forwardReport(true,1,5,changed,40,40) && d.forwardLevel()==1;
            assert d.next(290)==null && Drive.STOP.equals(d.stopGesture(false));
        }
    }

    public static void main(String[] args){
        assert Drive.TAP_MS==65 && Drive.MAX_TAP_MS==1000 && Drive.PERIOD==95 && Drive.LEASE==300;
        rangeAndAge();interruptAndRepeat();interlocks();
        int packets=0;
        for(int ms=65;ms<=1000;ms++)
            for(int key=Drive.UP;key<=Drive.RIGHT;key++)packets+=fullPress(key,ms);
        System.out.println("PASS: 3744 timed presses (65-1000 ms, 4 directions), "+packets+
            " packets, 5th gear, release, repeat, ACK, caps and faults.");
    }
}
