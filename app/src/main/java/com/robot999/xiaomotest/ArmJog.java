package com.robot999.xiaomotest;

/**
 * Hold-to-jog for the four arm axes of a six-channel board. Pure state machine:
 * monotonic milliseconds only, no Android and no radio. M3 lift, M4 large arm,
 * M5 small arm, M6 gripper. The board keeps a 300 ms lease per packet, so a
 * missing renewal stops the axis on its own. Release always requests STOP.
 */
final class ArmJog {
    static final int LIFT=0, BIG=1, SMALL=2, GRIP=3, AXES=4;
    static final String[] NAMES={"升降","大臂","小臂","夹爪"};
    // Measured wiring: lift M4, large arm M3, small arm M6, gripper M5. Display only;
    // the board maps axis to channel itself.
    static final int[] CHANNEL={4,3,6,5};
    static final int PERIOD=95, LEASE=300, FIRST_WRITE_MS=245;
    private static final int BASE_BYTES=packet(AXES-1,-100,65535).length();

    int axis=-1,dir,sequence,awaiting;
    private long pressedAt,lastSend=-1,nextSend;
    private boolean sent;
    String notice="";

    static String packet(int axis,int dir,int seq){
        if(axis<0 || axis>=AXES || (dir!=100 && dir!=-100) || seq<0 || seq>65535)throw new IllegalArgumentException();
        return "{\"action\":\"robot.rig.jog\",\"axis\":"+axis+",\"dir\":"+dir+",\"lease\":"+LEASE+",\"seq\":"+seq+"}\n";
    }
    static boolean isJog(String line){return line!=null && line.startsWith("{\"action\":\"robot.rig.jog\"");}
    static boolean fits(int payload){return payload>=BASE_BYTES;}
    boolean held(){return axis>=0;}
    boolean waitingForMotion(){return held() && !sent;}

    /** Only a fresh press on a healthy, idle, enabled six-channel board starts a jog. */
    boolean press(Drive d,long now,long age,int axisId,int direction,int payload){
        if(held() || axisId<0 || axisId>=AXES || (direction!=1 && direction!=-1))return false;
        if(!d.six || !d.allowed(now) || d.held!=0 || d.stopping() || !d.idle || !fits(payload)){notice="";return false;}
        if((d.armBad&(1<<axisId))!=0)return false;
        if(age<0 || age>now || age>=FIRST_WRITE_MS)return false;
        axis=axisId;dir=direction*100;pressedAt=now-age;nextSend=now;lastSend=-1;sent=false;awaiting=0;notice="";
        return true;
    }
    /** Returns the next packet or null. At most one unacknowledged packet is outstanding. */
    String next(Drive d,long now){
        if(!held() || awaiting!=0 || now<nextSend)return null;
        if(!d.six || !d.allowed(now) || d.held!=0)return null;
        if(!sent && (now<pressedAt || now-pressedAt>=FIRST_WRITE_MS)){release();return null;}
        sequence=sequence%65535+1;awaiting=sequence;
        lastSend=now;nextSend=now+PERIOD;sent=true;
        return packet(axis,dir,sequence);
    }
    boolean firstExpired(long now){
        return waitingForMotion() && (now<pressedAt || now-pressedAt>=FIRST_WRITE_MS);
    }
    boolean timedOut(long now){
        return held() && sent && lastSend>=0 && now-lastSend>=FIRST_WRITE_MS;
    }
    long elapsed(long now){return Math.max(0,now-pressedAt);}
    boolean submitted(){return sent;}
    void release(){axis=-1;dir=0;awaiting=0;lastSend=-1;sent=false;}

    /**
     * Result of a board acknowledgement. APPLIED keeps the jog alive. STOPPED means
     * the soft limit or a coupled-arm guard ended it, INVALID the axis is unavailable
     * (sensor, protection or startup), neither is an emergency. Anything else locks.
     */
    enum Ack {IGNORED, OK, ENDED, UNAVAILABLE, LOCK}
    Ack ack(int seq,int status){
        if(!held() || awaiting==0 || seq!=awaiting)return Ack.IGNORED;
        awaiting=0;
        if(status==0)return Ack.OK;
        String name=NAMES[axis];
        release();
        if(status==4){notice=name+"已到限位，已停止";return Ack.ENDED;}
        if(status==3){notice=name+"当前不可用，请检查该路传感器和保护状态";return Ack.UNAVAILABLE;}
        return Ack.LOCK;
    }
}
