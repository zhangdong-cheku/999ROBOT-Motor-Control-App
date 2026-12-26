package com.robot999.xiaomotest;

/** Virtual clocks and already decoded mot values only. No Android radio. */
public final class ForwardPowerTest {
    static final String base="{\"action\":\"robot.drive\",\"linear\":100,\"turn\":0,\"lease\":300,\"seq\":";
    static final int bytes=(base+"65535,\"fwd\":5}\n").length();
    private static Drive ready(int level){
        Drive d=new Drive();
        DriveTest.frame(d,1,1);
        assert !d.forwardReport(true,1,5,0,0) && d.forwardLimit()==5;
        assert d.selectForward(level,2,bytes);
        assert d.sequence==0 && d.next(2)==null && d.locked;
        assert Drive.STOP.equals(d.beginRecovery(3)) && !d.selectForward(1,4,bytes);
        d.stopConfirmed();DriveTest.frame(d,5,1);
        assert Drive.CLEAR.equals(d.recoveryCommand(6)) && !d.selectForward(1,7,bytes);
        d.clearConfirmed();DriveTest.frame(d,10,0);
        assert !d.selectForward(1,11,bytes) && d.forwardLevel()==level && d.allowed(11);
        return d;
    }
    private static void report(Drive d,long t,Object left,Object right){
        assert !d.motor(t,0,1,0,3,3,0,0,0,1,2,"ok");
        assert !d.forwardReport(true,1L,5L,left,right);
    }
    public static void main(String[] args){
        assert Drive.ceiling(1)==64 && Drive.ceiling(2)==70 && Drive.ceiling(3)==76;
        assert Drive.ceiling(4)==90 && Drive.ceiling(5)==100;
        for(int bad:new int[]{-1,0,6,Integer.MAX_VALUE}){
            try{Drive.ceiling(bad);throw new AssertionError("Invalid ceiling");}
            catch(IllegalArgumentException expected){}
        }
        Drive d=new Drive();
        assert !d.forwardSupported() && d.forwardLevel()==1 && d.forwardLimit()==1;
        DriveTest.frame(d,1,1);
        assert !d.forwardReport(false,1,5,0,0) && !d.selectForward(3,2,bytes);
        for(Object bad:new Object[]{null,"1",1.0,0,-1,2,true,4294967297L}){
            assert !d.forwardReport(true,bad,5,0,0);
            assert !d.forwardSupported() && !d.selectForward(2,2,bytes);
        }
        for(Object bad:new Object[]{"5",5.0,0,-1,2,4,6,true,4294967301L}){
            assert !d.forwardReport(true,1,bad,0,0);
            assert d.forwardLimit()==1 && !d.selectForward(4,2,bytes) && !d.selectForward(5,2,bytes);
        }
        assert !d.forwardReport(true,1,5,0,0) && d.forwardLimit()==5;
        assert !d.selectForward(6,2,bytes) && !d.selectForward(5,2,bytes-1);
        assert d.selectForward(5,2,bytes);
        assert !d.forwardReport(true,1,3,0,0) && d.forwardLimit()==3 && d.forwardLevel()==1;
        assert !d.forwardReport(true,1,0,0) && d.forwardLimit()==3; // ble.12
        assert !d.selectForward(0,2,bytes) && !d.selectForward(4,2,bytes) && !d.selectForward(5,2,bytes);
        assert !d.selectForward(2,2,bytes-1) && !d.selectForward(3,652,bytes);
        assert d.selectForward(3,2,bytes) && d.selectSingle(true);
        assert d.forwardLevel()==3 && d.selectForward(2,3,bytes);
        assert d.selectSingle(false) && d.forwardLevel()==2;
        assert d.selectForward(3,4,bytes);
        assert !d.forwardReport(true,null,null,null) && d.forwardLevel()==1;
        assert !d.forwardReport(true,1,0,0);
        assert !d.motor(5,1,1,0,3,3,0,0,0,1,2,"ok") && !d.selectForward(3,6,bytes);
        int[][] axes={{0,0},{100,0},{-100,0},{0,-100},{0,100}};
        for(int level=1;level<=5;level++){
            for(int key=1;key<=4;key++){
                d=ready(level);d.sequence=65534;
                boolean enhanced=key==Drive.UP && level>1;
                assert d.tapFits(key,bytes) && d.tapFits(key,bytes-1)==!enhanced;
                assert d.hold(key,50) && !d.selectForward(1,51,bytes);
                String header="{\"action\":\"robot.drive\",\"linear\":"+axes[key][0]+",\"turn\":"+axes[key][1]+",\"lease\":300,\"seq\":";
                String tail=(enhanced?",\"fwd\":"+level:"")+"}\n";
                assert d.next(50).equals(header+"65535"+tail);
                assert !d.ack(5,0) && d.next(145)==null;
                assert !d.ack(65535,0) && d.next(145).equals(header+"1"+tail);
                assert Drive.STOP.equals(d.stopGesture(false)) && d.next(300)==null;
            }
            d=ready(level);assert d.hold(Drive.UP,50) && Drive.isDrive(d.next(50));
            report(d,55,97,97); // before ACK
            assert !d.ack(2,0);report(d,57,96,96);
            assert !d.ack(1,0);DriveTest.frame(d,60,0);
            assert !d.forwardReport(true,1,5,93,94); // stale idle frame
            report(d,65,100.0,70);report(d,70,-1,72);report(d,75,101,73);report(d,80,71,"69");
            assert d.forwardSummary().contains("未收到");
            report(d,85,54L,50);report(d,90,48,55);
            assert d.forwardSummary().contains("左 54% / 右 55%");
            assert Drive.STOP.equals(d.stopGesture(false));
            d.stopConfirmed();TapReleaseTest.zero(d,95,0,0,0,0);
            assert d.hold(Drive.UP,100) && d.forwardSummary().contains("未收到");
            if(level==1)assert Drive.isDrive(d.next(100));
            else{
                assert d.next(100)==null;
                DriveTest.frame(d,130,0);assert Drive.isDrive(d.next(130));
                assert !d.ack(d.sequence,0);
                assert d.forwardReport(true,null,0,0) && d.forwardLevel()==1;
                assert d.next(225)==null && Drive.STOP.equals(d.stopGesture(false));
            }
        }
        for(int level=4;level<=5;level++){
            d=ready(level);assert d.hold(Drive.UP,100) && Drive.isDrive(d.next(100));
            assert !d.ack(1,0);
            report(d,105,Drive.ceiling(level),Drive.ceiling(level));
            assert d.forwardSummary().contains("左 "+Drive.ceiling(level)+"% / 右 "+Drive.ceiling(level)+"%");
            assert d.forwardReport(true,1,0,0) && d.forwardLevel()==1 && d.forwardLimit()==3;
            assert d.next(195)==null && Drive.STOP.equals(d.stopGesture(false));
            d=ready(level);assert d.hold(Drive.UP,100);
            assert d.forwardReport(true,1,"5",0,0) && d.next(100)==null;
            assert Drive.STOP.equals(d.stopGesture(false));
            d=new Drive();DriveTest.frame(d,1,1);
            assert !d.forwardReport(true,1,5,0,0) && d.selectForward(level,2,bytes);
            assert d.selectSingle(true) && d.forwardLevel()==level;
            assert !d.selectForward(level,3,bytes-1) && d.selectForward(level,3,bytes);
            assert d.selectSingle(false) && d.forwardLevel()==level;
        }
        d=ready(3);assert d.hold(Drive.UP,100) && Drive.isDrive(d.next(100));
        assert !d.forwardReport(true,1,0,0) && d.forwardLevel()==3;
        assert Drive.STOP.equals(d.stopGesture(false));d.stopConfirmed();
        TapReleaseTest.zero(d,110,0,0,0,0);
        assert d.hold(Drive.UP,111) && d.next(355)==null;
        DriveTest.frame(d,356,0);assert d.firstExpired(356) && d.next(356)==null;
        d=ready(5);assert d.hold(Drive.UP,30) && Drive.isDrive(d.next(30));
        assert d.motor(40,1,0,0,3,3,0,0,3,1,2,"adc_clip") && d.next(125)==null;
        System.out.println("PASS: ble.12 / ble.13 forward capability and downgrade, five levels, MTU, four directions, ACK, telemetry, coasting and lock.");
    }
}
