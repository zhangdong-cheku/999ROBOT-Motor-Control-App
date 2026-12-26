package com.robot999.xiaomotest;

import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

/** The only class that can produce a motion command. All times are monotonic milliseconds. */
final class Drive {
    static final int UP=1, DOWN=2, LEFT=3, RIGHT=4, HALT=5;
    static final String STOP=cmd("stop"), LOCK=cmd("estop"), CLEAR=cmd("estop_clear"),
            PING=cmd("ping"), STATUS=cmd("status"), MAP="@MDBG "+cmd("mapping.get");
    static final int LEASE=300, PERIOD=95, MAX_AGE=650;
    static String cmd(String action) { return "{\"action\":\""+action+"\"}\n"; }
    static String debug(String action,String fields) {
        return "@MDBG {\"action\":\"debug."+action+"\","+fields+"}\n";
    }
    static String save(int session,int l,int r) {
        if (session<=0 || Math.abs(l)!=1 || Math.abs(r)!=2) throw new IllegalArgumentException();
        return "@MDBG {\"action\":\"mapping.set\",\"session\":"+session+
                ",\"left\":"+l+",\"right\":"+r+",\"save\":1}\n";
    }
    static boolean isDrive(String line) { return line!=null && line.startsWith("{\"action\":\"robot.drive\""); }
    static boolean safety(String line) { return LOCK.equals(line) || STOP.equals(line); }

    static final class Lines {
        final byte[] buf=new byte[4096];
        int pos;
        boolean overflow;
        void feed(byte[] chunk,Consumer<String> consumer) {
            for (byte b:chunk) {
                if (b=='\n' || b=='\r') {
                    if (!overflow && pos>0) consumer.accept(new String(buf,0,pos,StandardCharsets.UTF_8));
                    pos=0; overflow=false;
                } else if (pos<buf.length) buf[pos++]=b;
                else overflow=true;
            }
        }
    }

    boolean seen,locked=true,ready,mapped,idle,maintenance,channels;
    // Six-channel board: M1/M2 are the wheels and keep every rule above. M3..M6 are
    // the arm axes. A fault on an arm axis only disables that axis (bit0=M3..bit3=M6).
    boolean six;
    int armBad;
    boolean armed,pending,cleared,dual,recovering,stopped,afterStop;
    int isolatedMask,tripMask,coastMask,initialFault;
    static final long RECOVERY_MS=4000;
    long recoveryAt;
    long lastMot=-1,requestedAt,nextDrive,lastDrive=-1;
    int held,sequence,awaiting;
    // A new gesture may overlap the previous STOP's round trip. Never reuse
    // the idle snapshot from before STOP, nor replay a finger that has lifted.
    private boolean stopping,stopAck,zeroAfterStop;
    private int previousKey;
    private long pressedAt;
    static final int FIRST_WRITE_MS=245;
    boolean stopping() { return stopping; }
    boolean waitingForStop() { return stopping && !stopAck; }
    // Only the continuous mode can resume a same-direction press while coasting.
    // A timed hold has one deadline anchored to DOWN, independent of renewals.
    static final int TAP_MS=65, MAX_TAP_MS=1000;
    private boolean single;
    private int duration=TAP_MS;
    int tapMs(){return duration;}
    int firstWriteMs(){return single ? Math.min(FIRST_WRITE_MS,duration) : FIRST_WRITE_MS;}
    private long generation;
    // No strength preference survives a reconnection. Keep the selected level
    // separate from the immutable one assigned to a particular gesture.
    private static final int[] FORWARD_PWM={64,70,76,90,100};
    private boolean forwardAck,capAdvertised;
    private int fifthCap=100,pressCap=64;
    private int forwardLimit=1,forwardLevel=1,pressLevel=1,peakL=-1,peakR=-1;
    boolean forwardSupported(){return forwardLimit>1;}
    int forwardLimit(){return forwardLimit;}
    int forwardLevel(){return forwardLevel;}
    static int ceiling(int level){
        if(level<1 || level>FORWARD_PWM.length)throw new IllegalArgumentException();
        return FORWARD_PWM[level-1];
    }
    int forwardCeiling(int level){
        return level==5 ? fifthCap : ceiling(level);
    }
    private boolean pressSupported(){
        return pressLevel<=forwardLimit && pressCap==forwardCeiling(pressLevel);
    }
    private static int percent(Object value){
        if(!(value instanceof Integer || value instanceof Long))return -1;
        long n=((Number)value).longValue();
        return n>=0 && n<=100?(int)n:-1;
    }
    // ble.12 reports fwd_v=1 without a maximum. Only an explicit integer 5
    // on a valid motor report unlocks levels 4 and 5 on ble.13.
    boolean forwardReport(boolean d802,Object version,Object left,Object right){
        return forwardReport(d802,version,null,left,right);
    }
    boolean forwardReport(boolean d802,Object version,Object max,Object left,Object right){
        return forwardReport(d802,version,max,null,left,right);
    }
    // A legacy ble.13/.14 board never sends fwd_cap. A capped board cannot
    // silently become uncapped on a missing field during the same connection.
    boolean forwardReport(boolean d802,Object version,Object max,Object cap,Object left,Object right){
        int limit=max==null?3:percent(max);
        forwardLimit=d802 && percent(version)==1 && (limit==3 || limit==5)?limit:1;
        int previous=fifthCap;
        if(forwardLimit==5){
            if(cap!=null)capAdvertised=true;
            int reported=percent(cap);
            if(!capAdvertised)fifthCap=100;
            else if(reported==96 || reported==98 || reported==100)fifthCap=reported;
            else forwardLimit=4;
        }
        if(forwardLevel>forwardLimit || (forwardLevel==5 && previous!=fifthCap))forwardLevel=1;
        // Never downshift or renew an unsupported gesture. CarLink sends STOP.
        if(held==UP && !pressSupported())return true;
        if(!forwardSupported())return false;
        if(held==UP && forwardAck && lastDrive>=0 && !idle && armed && !locked){
            int l=percent(left),r=percent(right);
            if(l>=0 && r>=0){peakL=Math.max(peakL,l);peakR=Math.max(peakR,r);}
        }
        return false;
    }
    boolean selectForward(int level,long now,int payload){
        if(!canPrepare(now) || held!=0 || stopping || !forwardSupported() ||
           level<1 || level>forwardLimit || (level>1 && !enhancedFits(payload)))return false;
        forwardLevel=level;
        return true;
    }
    String pressDescription(){
        return "前进 "+pressLevel+" 档"+(pressLevel==5?" · 上限 "+pressCap+"%":"");
    }
    String forwardSummary(){
        return pressDescription()+" · "+(peakL<0?"未收到有效双轮 PWM":
            "上报 PWM 最高值 左 "+peakL+"% / 右 "+peakR+"%");
    }
    boolean single(){return single;}
    long token(){return generation;}
    static boolean isD802(String name,String address){
        return "999ROBOT-Motor-D802".equalsIgnoreCase(name) ||
                (address!=null && address.toUpperCase(java.util.Locale.ROOT).endsWith(":D8:02"));
    }
    boolean selectSingle(boolean value){return selectSingle(value,duration);}
    boolean selectSingle(boolean value,int ms){
        if(ms<TAP_MS || ms>MAX_TAP_MS || !locked || pending || recovering || held!=0 || stopping || armed)return false;
        single=value;
        duration=ms;
        return true;
    }
    boolean acceptsPress() { return held==0 && (single ? idle && !stopping : idle || stopping); }
    boolean liveTap(long id){return single && id==generation && held!=0;}
    boolean tapDue(long id,long now){
        return liveTap(id) && (now<pressedAt || now-pressedAt>=duration);
    }
    long elapsed(long now){return Math.max(0,now-pressedAt);}
    // Keep the entire drive message in one acknowledged ATT transaction.
    private static final int BASE_BYTES=packet(0,-100,65535,1).length();
    private static final int FORWARD_BYTES=packet(100,0,65535,FORWARD_PWM.length).length();
    static boolean enhancedFits(int payload){return payload>=FORWARD_BYTES;}
    boolean tapFits(int payload){return tapFits(UP,payload);}
    boolean tapFits(int key,int payload){
        return key==UP && forwardLevel>1 ? enhancedFits(payload) : payload>=BASE_BYTES;
    }
    boolean waitingForMotion() { return held!=0 && lastDrive<0; }
    private void forgetStop() {
        stopping=stopAck=zeroAfterStop=false; previousKey=0;
    }
    // Called only when a user requests ordinary STOP, never for emergency lock.
    String stopGesture(boolean explicit) {
        if (!explicit && held==0) return null;
        boolean started=lastDrive>=0;
        int key=held;
        release();
        // A second tap lifted before the first STOP was confirmed never
        // submitted a motion. Keep the original STOP at the front of the queue.
        if (!explicit && !started && stopping) return null;
        if (armed) {
            stopping=true; stopAck=zeroAfterStop=false;
            previousKey=started && !explicit && !single ? key : 0;
        }
        return STOP;
    }
    // Compact status lacks duty. In that case require full idle. Only a fresh
    // same-direction gesture can follow confirmed coasting on full telemetry.
    private static boolean isZero(Object n) {
        return (n instanceof Integer || n instanceof Long) && ((Number)n).longValue()==0;
    }
    // Full telemetry must be coherent even if the idle mask claims both
    // wheels are idle. Compact telemetry can prove idle, never early coasting.
    static int stopMask(Object raw,boolean full,Object l,Object r,Object turnL,Object turnR) {
        if (!(raw instanceof Integer || raw instanceof Long)) return -1;
        long mask=((Number)raw).longValue();
        if(mask<0 || mask>3)return -1;
        if(!full)return mask==3 ? 3 : -1;
        return isZero(l) && isZero(r) && isZero(turnL) && isZero(turnR) ? (int)mask : -1;
    }
    int writeLimit(boolean initial) {
        return writeLimit(initial,false);
    }
    int writeLimit(boolean initial,boolean driveWriteInFlight) {
        // A press waiting behind a ping must not retroactively shorten that
        // GATT transaction's deadline and disconnect before issuing any drive.
        return driveWriteInFlight || (held!=0 && lastDrive>=0) ? 240 : initial ? 3000 : 1500;
    }
    boolean canStart() {
        if (!stopping) return idle;
        if (held==UP && pressLevel>1) return false; // no coasting restart at higher power
        return !single && stopAck && zeroAfterStop && held!=0 && held==previousKey;
    }
    boolean firstExpired(long now) {
        return waitingForMotion() && (now<pressedAt || now-pressedAt>=firstWriteMs());
    }
    String reason="";
    boolean fresh(long now) { return seen && now>=lastMot && now-lastMot<=MAX_AGE; }
    boolean canPrepare(long now) {
        return canRecover(now) && ready && idle && channels;
    }
    boolean canRecover(long now) {
        return fresh(now) && dual && locked && !maintenance && !armed && !pending && !recovering;
    }
    String beginRecovery(long now) {
        if(!canRecover(now))return null;
        release();
        recovering=true; stopped=afterStop=false; recoveryAt=now;
        initialFault=isolatedMask|tripMask;
        return STOP;
    }
    void stopConfirmed() {
        if(recovering && !stopped){stopped=true;afterStop=false;}
        else if(stopping && armed) stopAck=true;
    }
    // This is called only on a subsequent motor frame. A latched coast OCP
    // needs estop_clear itself, which rechecks both sensors at rest on the board.
    String recoveryCommand(long now) {
        if(!recovering || !afterStop || timedOut(now) || !locked || !dual || maintenance ||
           !ready || !idle || tripMask!=0 || (isolatedMask & ~coastMask)!=0)return null;
        recovering=stopped=afterStop=false;
        if(!mapped)return null;
        requestedAt=now; pending=true; cleared=false;
        return CLEAR;
    }
    boolean allowed(long now) {
        return armed && !locked && ready && !maintenance && mapped && channels && fresh(now);
    }
    void disarm() {
        pending=cleared=armed=recovering=stopped=afterStop=false;
        forgetStop();
        release();
    }
    void release() { held=0; awaiting=0; lastDrive=-1; }
    void clearConfirmed() { if (pending) cleared=true; }
    // Only a new motor frame after the board's explicit acknowledgement permits movement.
    boolean motor(long now,int lock,int ok,int maint,int driveMask,int sensorMask,int isolated,
                  int tripped,int rest,int l,int r,String why) {
        return motor(now,lock,ok,maint,driveMask,sensorMask,isolated,tripped,rest,l,r,why,0);
    }
    boolean motor(long now,int lock,int ok,int maint,int driveMask,int sensorMask,int isolated,
                  int tripped,int rest,int l,int r,String why,int coast) {
        boolean active=armed || held!=0;
        if ((active || recovering || pending) && timedOut(now)) { disarm(); return true; }
        seen=true; lastMot=now; locked=lock!=0; ready=ok==1; maintenance=maint!=0;
        six=driveMask==63 && sensorMask==63;
        dual=((driveMask==3 && sensorMask==3) || six) && isolated>=0 && tripped>=0 && (lock==0 || lock==1);
        armBad=dual && six ? ((isolated|tripped|Math.max(coast,0))>>2)&15 : 0;
        isolatedMask=isolated&3; tripMask=tripped&3; coastMask=coast>=0 ? coast&3 : 0;
        channels=dual && isolatedMask==0 && tripMask==0 && coastMask==0;
        mapped=l==1 && r==2;
        idle=rest==3;
        reason=why;
        zeroAfterStop=stopping && stopAck && rest>=0 && rest<3;
        if (stopping && stopAck && rest==3) forgetStop();
        if(recovering){
            if(!dual || !locked || maintenance || ((isolatedMask|tripMask)&~initialFault)!=0){
                disarm();return true;
            }
            afterStop=stopped;
        }
        if(pending && (!dual || maintenance || !ready || !idle || !mapped || tripMask!=0 ||
                (isolatedMask & ~coastMask)!=0 || (!locked && !channels))){
            disarm();return true;
        }
        if (pending && cleared && !locked && !maintenance && ready && mapped && channels && idle) {
            pending=false; armed=true;
        }
        if (armed && !allowed(now)) { disarm(); return active; }
        return false;
    }
    boolean hold(int key,long now) {
        return hold(key,now,0);
    }
    boolean hold(int key,long now,long age) {
        if (key<UP || key>RIGHT || !allowed(now) || !acceptsPress()) return false;
        if(age<0 || age>now || age>=firstWriteMs())return false;
        pressLevel=key==UP ? forwardLevel : 1;
        pressCap=forwardCeiling(pressLevel);
        forwardAck=false;peakL=peakR=-1;
        generation++;
        held=key; pressedAt=now-age;nextDrive=now; return true;
    }
    String next(long now) {
        if(tapDue(generation,now))return null;
        if (held==0 || !allowed(now) || now<nextDrive || awaiting!=0 || timedOut(now)) return null;
        if (!pressSupported()) return null;
        if (lastDrive<0) {
            if (firstExpired(now) || !canStart()) return null;
            forgetStop();
        }
        int linear=held==UP ? 100 : held==DOWN ? -100 : 0;
        int turn=held==RIGHT ? 100 : held==LEFT ? -100 : 0;
        sequence=sequence%65535+1; awaiting=sequence;
        lastDrive=now; nextDrive=now+PERIOD;
        return packet(linear,turn,sequence,pressLevel);
    }
    private static String packet(int linear,int turn,int seq,int level){
        return "{\"action\":\"robot.drive\",\"linear\":"+linear+",\"turn\":"+turn+
                ",\"lease\":"+LEASE+",\"seq\":"+seq+(level>1?",\"fwd\":"+level:"")+"}\n";
    }
    boolean timedOut(long now) {
        return (recovering && now-recoveryAt>=RECOVERY_MS) || (pending && now-requestedAt>=1800) ||
                ((armed || recovering || pending) && !fresh(now)) ||
                (held!=0 && lastDrive>=0 && now-lastDrive>=245);
    }
    boolean ack(int seq,int status) {
        if (awaiting==0 || seq!=awaiting) return false;
        awaiting=0;
        if (status!=0) { disarm(); return true; }
        if(held==UP)forwardAck=true;
        return false;
    }
}
