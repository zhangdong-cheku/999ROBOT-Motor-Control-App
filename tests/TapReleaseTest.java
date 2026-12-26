package com.robot999.xiaomotest;

/** Simulated Android event order. No Bluetooth, sleeps or real motor actions. */
public final class TapReleaseTest {
    static void coasting(Drive d,long t) {
        assert !d.motor(t,0,1,0,3,3,0,0,Drive.stopMask(0,false,null,null,null,null),1,2,"ok");
    }
    static void zero(Drive d,long t,Object l,Object r,Object a,Object b){
        int mask=Drive.stopMask(0,true,l,r,a,b);
        assert !d.motor(t,0,1,0,3,3,0,0,mask,1,2,"ok");
    }
    static Drive tap(int key,long ms) {
        Drive d=DriveTest.ready();
        assert d.hold(key,30);
        assert Drive.isDrive(d.next(30));
        assert d.awaiting==1;
        assert Drive.STOP.equals(d.stopGesture(false));
        assert d.stopping() && d.waitingForStop() && d.armed && !d.locked;
        assert !d.ack(1,3) && d.held==0 && d.next(30+ms)==null;
        return d;
    }
    public static void main(String[] args) {
        for(Object raw:new Object[]{-1,4,7,"3",3.0,null,0x100000003L})
            assert Drive.stopMask(raw,true,0,0,0,0)==-1;
        assert Drive.stopMask(3,true,1,0,0,0)==-1;
        assert Drive.stopMask(3,true,0,0,null,null)==-1;
        assert Drive.stopMask(3,true,0,0,0,1)==-1;
        assert Drive.stopMask(3,false,null,null,null,null)==3;
        assert Drive.stopMask(3,true,0,0,0,0)==3;
        Drive queued=DriveTest.ready();
        assert queued.hold(1,33) && queued.writeLimit(false)==1500;
        assert queued.firstExpired(278) && queued.next(278)==null && !queued.timedOut(278);
        queued.release();assert queued.armed;
        assert queued.hold(1,279) && Drive.isDrive(queued.next(279));
        assert queued.writeLimit(false)==240 && queued.timedOut(524);
        for(int key=1;key<=4;++key){
            for(int ms=0;ms<=200;++ms){
                long up=30+ms;
                Drive d=DriveTest.ready();
                assert d.hold(key,30) && Drive.isDrive(d.next(30));
                assert !d.ack(1,0);
                for(int elapsed=1;elapsed<ms;++elapsed){
                    String packet=d.next(30+elapsed);
                    if(packet!=null) {
                        assert elapsed%Drive.PERIOD==0 && Drive.isDrive(packet);
                        assert !d.ack(d.awaiting,0);
                    }
                }
                assert Drive.STOP.equals(d.stopGesture(false));
                assert d.stopGesture(false)==null;
                assert d.armed && !d.locked && !d.timedOut(up);
                assert d.next(up+1)==null;
                d.stopConfirmed();coasting(d,up+30);
                assert !d.stopping() || !d.waitingForStop();
                DriveTest.frame(d,up+200,0);
                assert d.allowed(up+201) && !d.stopping() && d.next(up+201)==null;
                assert d.hold(key,up+201) && Drive.isDrive(d.next(up+201));
            }
            for(int following=1;following<=4;++following){
                Drive d=tap(key,12);
                assert d.hold(following,43);
                assert d.next(43)==null; // cached idle cannot start a second action
                DriveTest.frame(d,44,0); // pre-STOP telemetry delivered late
                assert d.next(44)==null;
                d.stopConfirmed();
                assert d.next(45)==null;
                coasting(d,46);
                assert d.next(46)==null; // compact status
                zero(d,47,0,1,0,0);assert d.next(47)==null;
                zero(d,48,0,0,0,1);assert d.next(48)==null;
                for(Object malformed:new Object[]{null, false, "0", 0.0, 0.2, -1, 4294967296L}){
                    zero(d,49,0,malformed,0,0);assert d.next(49)==null;
                }
                zero(d,50,0,0L,0,0);
                if(following==key){
                    assert Drive.isDrive(d.next(50));
                }else{
                    assert d.next(50)==null;
                    DriveTest.frame(d,209,0);
                    assert Drive.isDrive(d.next(209));
                }
                assert d.awaiting==2 && !d.ack(1,2) && d.awaiting==2;
                assert Drive.STOP.equals(d.stopGesture(false));
                assert d.armed;
                d=tap(key,12);
                assert d.hold(following,43) && d.next(44)==null;
                assert d.stopGesture(false)==null; // no second drive, first STOP still active
                d.stopConfirmed();DriveTest.frame(d,220,0);
                assert d.next(221)==null && d.held==0 && d.armed;
            }
            Drive d=tap(key,15);
            d.stopConfirmed();coasting(d,51);zero(d,51,0,0,0,0);
            coasting(d,60); // a later frame invalidates the former zero proof
            assert d.hold(key,61) && d.next(62)==null;
            DriveTest.frame(d,306,0);
            assert d.firstExpired(306) && d.next(306)==null;
            d.release();assert d.next(310)==null && d.armed;
            d=tap(key,20);d.stopConfirmed();
            assert d.hold(key,55);
            assert d.motor(56,1,1,0,3,3,0,0,3,1,2,"ok");
            assert !d.armed && !d.stopping() && d.next(57)==null;
            d=tap(key,20);
            assert d.hold(key,53);
            assert d.motor(54,0,0,0,3,3,2,2,0,1,2,"channels_isolated");
            assert !d.armed && d.held==0;
            d=tap(key,20);assert d.timedOut(671);d.disarm();
            d.stopConfirmed();DriveTest.frame(d,690,0);
            assert !d.armed && !d.stopping() && d.next(691)==null;
            d=DriveTest.ready();assert d.hold(key,36);
            assert Drive.STOP.equals(d.stopGesture(true)) && d.next(40)==null;
            d.stopConfirmed();DriveTest.frame(d,45,0);assert d.armed;
            d=DriveTest.ready();assert d.hold(key,30) && Drive.isDrive(d.next(30));
            assert d.timedOut(275);d.disarm();assert !d.armed;
        }
        System.out.println("PASS: 804 immediate taps, 16 direction pairs, cancellation, stale ACK, zero output, idle, timeout and trips.");
    }
}
