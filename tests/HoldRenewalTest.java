package com.robot999.xiaomotest;

/** Virtual-clock checks for a default continuous press. No Android or radio required. */
public final class HoldRenewalTest {
    private static void sustained(int key,int linear,int turn) {
        Drive d=DriveTest.ready(); // new Drive, armed without any mode selection
        assert !d.single() && d.hold(key,100,12) && d.elapsed(100)==12;
        long gesture=d.token();
        int count=0;
        for(int ms=0;ms<=5320;ms++){
            long now=100+ms;
            if(ms>0 && ms%100==0)
                assert !d.motor(now,0,1,0,3,3,0,0,0,1,2,"ok");
            assert !d.tapDue(gesture,now) && !d.timedOut(now);
            if(ms%95==20){
                assert d.awaiting==count && !d.ack(count,0) && d.awaiting==0;
            }
            String cmd=d.next(now);
            if(ms%95!=0){
                assert cmd==null;
                continue;
            }
            count++;
            assert Drive.isDrive(cmd) && cmd.contains("\"linear\":"+linear+",\"turn\":"+turn+
                    ",\"lease\":300,\"seq\":"+count+"}");
            assert d.awaiting==count && !d.hold(key,now);
        }
        assert count==57 && d.awaiting==57;
        assert Drive.STOP.equals(d.stopGesture(false));
        assert d.held==0 && d.waitingForStop() && !d.ack(57,0);
        assert d.next(5421)==null && d.stopGesture(false)==null;
        d.stopConfirmed();
        DriveTest.frame(d,5600,0);
        assert d.allowed(5601) && !d.stopping() && d.next(5800)==null;
    }

    public static void main(String[] args){
        assert !new Drive().single() && Drive.PERIOD==95 && Drive.LEASE==300;
        int[][] axes={{0,0},{100,0},{-100,0},{0,-100},{0,100}};
        for(int key=Drive.UP;key<=Drive.RIGHT;key++){
            sustained(key,axes[key][0],axes[key][1]);
            Drive d=DriveTest.ready();
            assert !d.hold(key,300,-1) && !d.hold(key,300,Drive.FIRST_WRITE_MS);
            assert !d.hold(key,300,Drive.FIRST_WRITE_MS+1) && d.held==0;
            assert d.hold(key,300,Drive.FIRST_WRITE_MS-1);
            assert d.firstExpired(301) && d.next(301)==null;
            d.release();

            // Missing or wrong ACK must not renew a lease, even with fresh telemetry.
            d=DriveTest.ready();
            assert d.hold(key,100) && Drive.isDrive(d.next(100));
            assert !d.ack(2,0) && d.awaiting==1 && d.next(195)==null;
            assert !d.timedOut(344) && d.next(344)==null && d.timedOut(345);
            assert !d.ack(1,0) && d.next(345)==null;
            assert d.motor(346,0,1,0,3,3,0,0,3,1,2,"ok") && !d.armed;

            d=DriveTest.ready();
            assert d.hold(key,100) && Drive.isDrive(d.next(100)) && !d.ack(1,0);
            assert Drive.isDrive(d.next(195));
            assert d.motor(200,1,0,0,3,3,0,0,3,1,2,"adc_clip");
            assert d.locked && !d.armed && d.held==0 && !d.ack(2,0);
            DriveTest.frame(d,310,1);
            assert d.recoveryCommand(310)==null && !d.hold(key,311) && d.next(311)==null;
            DriveTest.frame(d,400,0);
            assert !d.allowed(401) && !d.hold(key,401) && d.next(401)==null;
        }
        System.out.println("PASS: 4 x 5.32 s holds, 228 drive packets, release, late/missing ACK, stale touches and ADC trips.");
    }
}
