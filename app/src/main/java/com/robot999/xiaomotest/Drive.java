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
    boolean armed,pending,cleared,dual,recovering,stopped,afterStop;
    int isolatedMask,tripMask,coastMask,initialFault;
    static final long RECOVERY_MS=4000;
    long recoveryAt;
    long lastMot=-1,requestedAt,nextDrive,lastDrive=-1;
    int held,sequence,awaiting;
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
        dual=driveMask==3 && sensorMask==3 && isolated>=0 && tripped>=0 && (lock==0 || lock==1);
        isolatedMask=isolated&3; tripMask=tripped&3; coastMask=coast>=0 ? coast&3 : 0;
        channels=dual && isolatedMask==0 && tripMask==0 && coastMask==0;
        mapped=l==1 && r==2;
        idle=(rest&3)==3 && rest>=0;
        reason=why;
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
        if (key<UP || key>RIGHT || !allowed(now) || held!=0 || !idle) return false;
        held=key; nextDrive=now; return true;
    }
    String next(long now) {
        if (held==0 || !allowed(now) || now<nextDrive || awaiting!=0 || timedOut(now)) return null;
        int linear=held==UP ? 100 : held==DOWN ? -100 : 0;
        int turn=held==RIGHT ? 100 : held==LEFT ? -100 : 0;
        sequence=sequence%65535+1; awaiting=sequence;
        lastDrive=now; nextDrive=now+PERIOD;
        return "{\"action\":\"robot.drive\",\"linear\":"+linear+",\"turn\":"+turn+
                ",\"lease\":"+LEASE+",\"seq\":"+sequence+"}\n";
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
        return false;
    }
}
