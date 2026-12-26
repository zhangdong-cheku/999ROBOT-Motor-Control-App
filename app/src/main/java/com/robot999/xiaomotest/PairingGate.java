package com.robot999.xiaomotest;

/** First pairing on Android 8–11. No GATT until the OS reports a stable bond. */
final class PairingGate {
    enum Result { WAIT, OPEN, CANCELLED, NOT_STARTED, TIMEOUT }
    // On AWM-A0 a PIN accepted after 28.5s took another 5.2s to commit.
    // Android will normally report BOND_NONE itself at the 30s SMP timeout.
    static final int LIMIT_MS=44000;
    private final long start;
    private long ready=-1;
    private boolean sawPairing;
    PairingGate(long start,boolean alreadyPairing){
        this.start=start;
        sawPairing=alreadyPairing;
    }
    static boolean pairFirst(int api,boolean bonded){
        return api<=30 && !bonded;
    }
    Result check(long t,boolean paired,boolean pairing,boolean foreground){
        if(paired){
            if(ready<0)ready=t;
            if(t-ready>=350 && foreground)return Result.OPEN;
            if(t-ready>=12000)return Result.TIMEOUT;
            return Result.WAIT;
        }
        if(ready>=0)return Result.CANCELLED;
        if(pairing)sawPairing=true;
        if(!pairing && sawPairing)return Result.CANCELLED;
        if(!pairing && t-start>=3500)return Result.NOT_STARTED;
        return t-start>=LIMIT_MS?Result.TIMEOUT:Result.WAIT;
    }
}

/** A confirmed active CCCD may have failed to persist. Reconfirm it at most once. */
final class SubscriptionCheck {
    enum Action { READ, CONFIRM, READY, STOP }
    private boolean requested,reading,done;
    Action written(int status,boolean bonded){
        if(done || reading || !bonded){done=true;return Action.STOP;}
        if(status==0){done=true;return Action.READY;}
        if(status==8 && !requested){requested=true;reading=true;return Action.READ;}
        done=true;return Action.STOP;
    }
    Action read(int status,boolean bonded,byte[] value){
        if(done || !reading || !bonded || status!=0 || value==null || value.length!=2 ||
           value[0]!=1 || value[1]!=0){done=true;return Action.STOP;}
        reading=false;
        return Action.CONFIRM;
    }
}
