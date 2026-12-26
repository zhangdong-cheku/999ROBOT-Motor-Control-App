package com.robot999.xiaomotest;

/** Pure BLE transport policy. No permission, pairing or motor operations here. */
final class BleCompat {
    private BleCompat(){}
    static final String SHORT_NAME="999ROBOT", PREFIX=SHORT_NAME+"-Motor";
    static final String SMALL_STATUS="{\"action\":\"status\",\"xm\":1}\n";
    static boolean shortName(String n){return n==null || n.isEmpty() || SHORT_NAME.equals(n);}
    static boolean motorName(String n){return PREFIX.equals(n) || n!=null && n.startsWith(PREFIX+"-");}
    static String scanLabel(String advertised,String cached,boolean uart,String verified,String address){
        if(motorName(advertised))return advertised;
        if(!shortName(advertised))return null;
        if(motorName(cached))return cached;
        if(!uart || !shortName(cached))return null;
        if(motorName(verified))return verified;
        if(verified!=null && verified.endsWith("（已核验）"))return verified.replace("（已核验）","（待核验）");
        // Generic Nordic UART devices are not sufficient evidence of a motor board.
        if(!SHORT_NAME.equals(advertised) && !SHORT_NAME.equals(cached))return null;
        String id=address==null?"":address.replace(":","");
        return id.length()==12?SHORT_NAME+" · "+id.substring(8)+"（待核验）":null;
    }
    static final class ScanBudget {
        private final long[] starts=new long[5];
        private int next,count;
        long waitMs(long now){
            if(count==starts.length && now-starts[next]<31000)return starts[next]+31000-now;
            starts[next]=now;
            next=(next+1)%starts.length;
            if(count<starts.length)count++;
            return 0;
        }
    }
    static boolean validMtu(int mtu){return mtu>=23 && mtu<=517;}
    static int payload(int mtu){return validMtu(mtu)?Math.min(244,mtu-3):20;}
    static String status(int payload){return payload<=124?SMALL_STATUS:Drive.STATUS;}
    static long graphGap(int payload){return payload<62?750:payload<=124?450:ScopeData.GAP_MS;}

    /** At most one outstanding setup operation. Only unsubmitted operations can be queued again. */
    static final class Setup {
        enum Op { DISCOVER, WRITE_CCCD, READ_CCCD }
        private Op op;
        private boolean waiting;
        private int attempts;
        private long due;
        void queue(Op next,long when){
            if(op!=null)throw new IllegalStateException("Pending GATT request");
            op=next;due=when;attempts=0;
        }
        Op ready(long t){return !waiting && t>=due?op:null;}
        boolean pending(Op expected){return waiting && expected==op;}
        boolean submitted(boolean ok,boolean transientFailure,long t){
            if(op==null || waiting)return false;
            if(ok){waiting=true;return true;}
            if(!transientFailure || ++attempts>2)return false;
            due=t+120L*attempts;
            return true;
        }
        boolean completed(Op expected){
            if(!waiting || expected!=op)return false;
            waiting=false;op=null;
            return true;
        }
    }
}
