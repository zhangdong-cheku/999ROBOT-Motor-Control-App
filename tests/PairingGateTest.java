package com.robot999.xiaomotest;
import static com.robot999.xiaomotest.PairingGate.Result.*;

public class PairingGateTest {
    public static void main(String[] args){
        assert PairingGate.pairFirst(29,false);
        assert PairingGate.pairFirst(30,false);
        assert !PairingGate.pairFirst(29,true) && !PairingGate.pairFirst(31,false);
        PairingGate g=new PairingGate(0,false);
        assert g.check(250,false,false,true)==WAIT;
        assert g.check(1200,false,true,false)==WAIT;
        assert g.check(16400,false,true,false)==WAIT;
        assert g.check(16900,true,false,false)==WAIT;
        assert g.check(17240,true,false,true)==WAIT;
        assert g.check(17320,true,false,false)==WAIT;
        assert g.check(17700,true,false,true)==OPEN;
        g=new PairingGate(1000,true);
        assert g.check(1200,false,false,true)==CANCELLED;
        g=new PairingGate(0,false);
        assert g.check(3500,false,false,true)==NOT_STARTED;
        assert new PairingGate(0,true).check(44000,false,true,false)==TIMEOUT;
        g=new PairingGate(0,true);
        assert g.check(32000,false,true,false)==WAIT;
        assert g.check(33735,true,false,true)==WAIT;
        assert g.check(34100,true,false,true)==OPEN;
        g=new PairingGate(0,true);
        assert g.check(5000,true,false,false)==WAIT;
        assert g.check(17001,true,false,false)==TIMEOUT;
        g=new PairingGate(0,true);
        assert g.check(5000,true,false,true)==WAIT;
        assert g.check(5200,false,false,true)==CANCELLED;
        SubscriptionCheck sub=new SubscriptionCheck();
        assert sub.written(0,true)==SubscriptionCheck.Action.READY;
        assert new SubscriptionCheck().written(8,false)==SubscriptionCheck.Action.STOP;
        for(int status:new int[]{5,15,133})
            assert new SubscriptionCheck().written(status,true)==SubscriptionCheck.Action.STOP;
        for(byte[] invalid:new byte[][]{null,{}, {1}, {0,0}, {2,0}, {1,1}, {1,0,0}}){
            sub=new SubscriptionCheck();
            assert sub.written(8,true)==SubscriptionCheck.Action.READ;
            assert sub.read(0,true,invalid)==SubscriptionCheck.Action.STOP;
        }
        for(int code:new int[]{0,8}){
            sub=new SubscriptionCheck();
            assert sub.written(8,true)==SubscriptionCheck.Action.READ;
            assert sub.read(0,true,new byte[]{1,0})==SubscriptionCheck.Action.CONFIRM;
            assert sub.written(code,true)==(code==0?SubscriptionCheck.Action.READY:SubscriptionCheck.Action.STOP);
            assert sub.written(8,true)==SubscriptionCheck.Action.STOP;
        }
        System.out.println("PairingGateTest passed");
    }
}
