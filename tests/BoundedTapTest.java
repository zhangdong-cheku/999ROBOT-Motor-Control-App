package com.robot999.xiaomotest;

/** Host-only, injected clocks. Neither Bluetooth nor a connected motor is used. */
public final class BoundedTapTest {
    static Drive ready(){
        Drive d=new Drive();
        assert d.selectSingle(true);
        DriveTest.frame(d,5,1);
        assert Drive.STOP.equals(d.beginRecovery(7));
        assert !d.selectSingle(false);
        d.stopConfirmed();DriveTest.frame(d,8,1);
        assert Drive.CLEAR.equals(d.recoveryCommand(8));
        assert !d.selectSingle(false);
        d.clearConfirmed();DriveTest.frame(d,20,0);
        assert d.single() && d.allowed(21) && !d.selectSingle(false);
        return d;
    }
    public static void main(String[] args){
        assert Drive.isD802("999ROBOT-Motor-D802",null);
        assert Drive.isD802("999ROBOT · D802（待核验）","08:AD:0A:5B:d8:02");
        assert !Drive.isD802("999ROBOT-Motor-6BE6","08:AD:0A:5B:6B:E6");
        assert Drive.TAP_MS==65 && Drive.LEASE==300;
        for(int key=1;key<=4;key++){
            for(int elapsed=0;elapsed<=400;elapsed++){
                Drive d=ready();
                assert !d.tapFits(20) && !d.tapFits(62) && d.tapFits(244);
                assert d.hold(key,100);
                long old=d.token();
                String sent=d.next(100);
                assert Drive.isDrive(sent) && sent.contains("\"lease\":300");
                assert d.liveTap(old) && !d.tapDue(old,164) && d.tapDue(old,165);
                if(elapsed%2==0)assert !d.ack(d.awaiting,0);
                int stop=Math.min(elapsed,Drive.TAP_MS);
                for(int dt=1;dt<=stop;dt++)assert d.next(100+dt)==null;
                assert Drive.STOP.equals(d.stopGesture(false));
                assert d.writeLimit(false,true)==240 && d.writeLimit(false,false)==1500;
                assert !d.liveTap(old) && !d.tapDue(old,999) && d.stopGesture(false)==null;
                assert d.stopping() && d.waitingForStop() && d.armed;
                assert !d.hold(key,180) && !d.ack(1,0);
                DriveTest.frame(d,181,0); // idle predating stop ACK
                assert d.stopping() && !d.hold(key,182);
                d.stopConfirmed();
                TapReleaseTest.zero(d,190,0,0,0,0); // zero duty but not idle
                for(int n=1;n<=4;n++)assert !d.hold(n,191);
                DriveTest.frame(d,400,0);
                assert !d.stopping() && d.allowed(401) && d.next(401)==null;
                assert d.hold(key,402) && Drive.isDrive(d.next(402));
                assert !d.tapDue(old,467) && d.tapDue(d.token(),467);
                assert !d.ack(2,0) && d.next(497)==null && d.next(610)==null;
                assert Drive.STOP.equals(d.stopGesture(true));
                assert d.stopGesture(false)==null;
            }
            Drive d=ready();
            assert !d.hold(key,130,65) && !d.hold(key,130,-1);
            assert d.hold(key,130,50) && d.elapsed(130)==50;
            assert d.firstExpired(145) && d.next(145)==null;
            d.release();assert d.hold(key,200) && Drive.isDrive(d.next(200));
            assert d.motor(212,1,0,0,3,3,0,0,3,1,2,"adc_clip");
            assert !d.armed && !d.tapDue(d.token(),280) && d.next(280)==null;
            assert d.stopGesture(false)==null && !d.hold(key,400);
            d=ready();assert d.hold(key,100) && Drive.isDrive(d.next(100));
            assert d.motor(112,0,1,0,3,3,2,0,3,1,2,"channels_isolated");
            assert !d.armed && d.held==0;
            d=ready();assert d.hold(key,100) && Drive.isDrive(d.next(100));
            assert d.ack(1,3) && !d.armed && d.next(180)==null;
            d=ready();d.sequence=65534;assert d.hold(key,100);
            String txt=d.next(100);
            assert txt.contains("\"seq\":65535") && d.tapFits(txt.length()+1);
            assert d.timedOut(345);
        }
        System.out.println("PASS: 1604 bounded presses, late STOP/idle, repeat, gesture tokens, all 4 directions, ACK, faults and MTU.");
    }
}
