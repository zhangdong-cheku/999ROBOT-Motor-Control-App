package com.robot999.xiaomotest;

/** Six-channel board: wheels unchanged, M3..M6 hold-to-jog arm. Virtual clock only. */
public final class ArmJogTest {
    static final int PAYLOAD=244;

    private static boolean frame(Drive d,long when,int locked,int mask,int isolated,int trip,int idle){
        return d.motor(when,locked,1,0,mask,mask,isolated,trip,idle,1,2,"ok",0);
    }
    /** Same recovery handshake as the two-channel board, using the six-channel masks. */
    private static Drive ready(){
        Drive d=new Drive();
        assert !frame(d,5,1,63,0,0,3);
        assert d.dual && d.six && d.channels && d.armBad==0;
        assert Drive.STOP.equals(d.beginRecovery(7));d.stopConfirmed();
        assert !frame(d,8,1,63,0,0,3);
        assert Drive.CLEAR.equals(d.recoveryCommand(8));
        assert !frame(d,9,0,63,0,0,3);
        d.clearConfirmed();
        assert !frame(d,20,0,63,0,0,3);
        assert d.allowed(21) && d.six;
        return d;
    }

    private static void protocol(){
        assert ArmJog.packet(0,100,1).equals("{\"action\":\"robot.rig.jog\",\"axis\":0,\"dir\":100,\"lease\":300,\"seq\":1}\n");
        assert ArmJog.packet(3,-100,65535).equals("{\"action\":\"robot.rig.jog\",\"axis\":3,\"dir\":-100,\"lease\":300,\"seq\":65535}\n");
        assert ArmJog.isJog(ArmJog.packet(2,100,9)) && !ArmJog.isJog(Drive.STOP) && !ArmJog.isJog(null);
        assert ArmJog.NAMES.length==4 && ArmJog.CHANNEL[0]==4 && ArmJog.CHANNEL[1]==3 &&
               ArmJog.CHANNEL[2]==6 && ArmJog.CHANNEL[3]==5;
        assert ArmJog.LEASE<=350 && ArmJog.PERIOD<ArmJog.LEASE;
        for(int[] bad:new int[][]{{-1,100,1},{4,100,1},{0,50,1},{0,0,1},{0,100,-1},{0,100,65536}}){
            try{ArmJog.packet(bad[0],bad[1],bad[2]);throw new AssertionError("accepted "+bad[0]+","+bad[1]+","+bad[2]);}
            catch(IllegalArgumentException expected){}
        }
        assert ArmJog.fits(ArmJog.packet(3,-100,65535).length()) && !ArmJog.fits(ArmJog.packet(3,-100,65535).length()-1);
    }

    private static void wheelsKeepTheirRules(){
        // The wheels still need M1/M2 mapping, idle and no isolation. Arm faults never gate them.
        Drive d=new Drive();
        assert !frame(d,1,1,63,0,0,3);           // CarLink reduces the six idle bits to M1/M2
        assert d.dual && d.six && d.channels;
        assert !frame(d,2,1,63,1<<0,0,3) && !d.channels && d.isolatedMask==1;
        assert !frame(d,3,1,63,1<<3,0,3) && d.channels && d.armBad==2; // M4 only
        assert !frame(d,4,1,63,0,1<<5,3) && d.channels && d.armBad==8;  // M6 trip
        assert !frame(d,5,1,63,(1<<2)|(1<<4),0,3) && d.armBad==5;
        // A two-channel board is still dual, never six, and has no arm.
        assert !frame(d,6,1,3,0,0,3) && d.dual && !d.six && d.armBad==0;
        // Mixed or partial masks are never accepted as either board.
        for(int[] m:new int[][]{{63,3},{3,63},{15,15},{31,31},{62,62},{0,0},{7,7}}){
            assert !d.motor(7,1,1,0,m[0],m[1],0,0,3,1,2,"ok",0) && !d.dual && !d.six;
        }
    }

    private static void jogLifecycle(){
        Drive d=ready();ArmJog j=new ArmJog();
        for(int axis=0;axis<ArmJog.AXES;axis++)for(int dir:new int[]{1,-1}){
            assert j.press(d,100,10,axis,dir,PAYLOAD) && j.held() && j.waitingForMotion();
            String first=j.next(d,100);
            assert first.equals(ArmJog.packet(axis,dir*100,j.sequence)) && j.awaiting==j.sequence && j.submitted();
            assert j.next(d,150)==null;                                  // one outstanding packet
            assert j.ack(j.sequence+1,0)==ArmJog.Ack.IGNORED && j.held();
            assert j.ack(j.sequence,0)==ArmJog.Ack.OK && j.awaiting==0;
            assert j.next(d,194)==null && ArmJog.isJog(j.next(d,195));    // renewals every 95 ms
            assert !j.timedOut(195+244) && j.timedOut(195+245);
            assert j.ack(j.sequence,0)==ArmJog.Ack.OK;
            j.release();assert !j.held() && j.next(d,400)==null;
        }
    }

    private static void refusals(){
        ArmJog j=new ArmJog();
        // Not enabled, locked, wrong board, stale touch, small packet.
        Drive locked=new Drive();
        assert !frame(locked,1,1,63,0,0,3);
        assert !j.press(locked,2,0,0,1,PAYLOAD) && !j.held();
        Drive d=ready();
        assert !j.press(d,100,ArmJog.FIRST_WRITE_MS,0,1,PAYLOAD) && !j.press(d,100,-1,0,1,PAYLOAD);
        assert !j.press(d,100,0,0,1,ArmJog.packet(0,100,65535).length()-1);
        assert !j.press(d,100,0,-1,1,PAYLOAD) && !j.press(d,100,0,4,1,PAYLOAD);
        assert !j.press(d,100,0,0,0,PAYLOAD) && !j.press(d,100,0,0,2,PAYLOAD);
        // A two-channel board has no arm.
        Drive two=new Drive();
        assert !two.motor(5,1,1,0,3,3,0,0,3,1,2,"ok",0) && two.dual && !two.six && two.armBad==0;
        assert !j.press(two,6,0,0,1,PAYLOAD);
        // Wheels busy: a held wheel key or a pending stop blocks the arm.
        Drive busy=ready();
        assert busy.hold(Drive.UP,100) && !j.press(busy,100,0,0,1,PAYLOAD);
        busy.release();
        // A faulted arm channel only blocks that axis.
        Drive fault=ready();
        assert !frame(fault,30,0,63,1<<4,0,3) && fault.armBad==4 && fault.channels && fault.allowed(31);
        assert !j.press(fault,31,0,2,1,PAYLOAD) && j.press(fault,31,0,0,1,PAYLOAD);
        j.release();
        // Wheels not idle: no arm start.
        Drive moving=ready();
        assert !frame(moving,32,0,63,0,0,1) && !moving.idle && !j.press(moving,33,0,3,-1,PAYLOAD);
        // Never a second jog while one is held.
        assert j.press(d,100,0,1,1,PAYLOAD) && !j.press(d,100,0,2,1,PAYLOAD) && j.axis==1;
    }

    private static void expiryAndAcks(){
        Drive d=ready();ArmJog j=new ArmJog();
        // A press waiting behind another write expires and never sends a late first packet.
        assert j.press(d,100,100,1,1,PAYLOAD) && !j.firstExpired(244);
        assert j.firstExpired(245) && j.next(d,245)==null && !j.held();
        // Release before the first write sends nothing.
        assert j.press(d,300,0,0,-1,PAYLOAD);j.release();assert j.next(d,300)==null && !j.submitted();
        // Soft limit, unavailable axis and rejection.
        for(int[] c:new int[][]{{4,0},{3,1},{1,2}}){
            assert j.press(d,400,0,2,1,PAYLOAD) && j.next(d,400)!=null;
            ArmJog.Ack a=j.ack(j.sequence,c[0]);
            assert a==(c[0]==4?ArmJog.Ack.ENDED:c[0]==3?ArmJog.Ack.UNAVAILABLE:ArmJog.Ack.LOCK) && !j.held();
            if(c[1]!=2)assert j.notice.startsWith("小臂");
        }
        // A late acknowledgement after release is ignored.
        assert j.press(d,500,0,0,1,PAYLOAD) && j.next(d,500)!=null;
        int seq=j.sequence;j.release();
        assert j.ack(seq,0)==ArmJog.Ack.IGNORED;
        // The board stopping the whole robot ends the jog through allowed().
        assert j.press(d,600,0,3,1,PAYLOAD) && j.next(d,600)!=null;
        assert frame(d,610,1,63,0,0,3) && !d.armed && !d.allowed(611) && j.next(d,700)==null;
        j.release();
        // A trip on any wheel disarms the drive, the jog then cannot continue.
        Drive t=ready();
        assert j.press(t,640,0,0,1,PAYLOAD) && j.next(t,640)!=null;
        assert t.motor(641,0,1,0,63,63,0,1,3,1,2,"ok",0) && !t.armed;
        assert j.next(t,645)==null;
        j.release();
        // Sequence rolls over without reusing zero.
        Drive r=ready();j.sequence=65535;
        assert j.press(r,640,0,0,1,PAYLOAD) && j.next(r,640).contains("\"seq\":1") && j.sequence==1;
        j.release();
    }

    public static void main(String[] args){
        protocol();wheelsKeepTheirRules();jogLifecycle();refusals();expiryAndAcks();
        System.out.println("PASS: six-channel masks, wheel isolation, 8 arm directions, hold/renew/release, ACK, limits, faults and refusals.");
    }
}
