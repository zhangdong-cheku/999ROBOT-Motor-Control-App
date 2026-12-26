package com.robot999.xiaomotest;

/**
 * One BLE connection attempt, including transparent Android GATT retries.
 * Times are elapsed milliseconds. Nothing here issues commands or changes drive eligibility.
 */
final class BleReport {
    static final long NO_MAP=-1, INVALID_MAP=-2;
    static final int NONE=0, GOOD=1, WATCH=2, BAD=3;
    // Same freshness boundary as Drive.MAX_AGE, used only to explain the data.
    static final long FRESH_MS=650;
    final String name;
    final long start;
    final int scanRssi;
    String phase="CONNECT", endMessage="", timeoutMessage="";
    boolean online, ended, closing, cancelled,reconfirmed;
    int retries, retryCode, statusCode, profileCode=-1, subscribeCode=-1;
    boolean service,rx,write,tx,notify,cccd,bond;
    int mtu,mtuCode=-1,txPhy,rxPhy,boardRssi=127,interval,latency=-1,supervision;
    int boardMtu,transportBytes,setupRetries;
    boolean mtuFallback;
    SampleQuality samples;
    long channels=NO_MAP;
    long onlineAt=-1, lastMotor=-1, maxGap, frames, acks, timeoutCount;
    long pairStart=-1,pairTime=-1;
    long writes, writeFailures, writeTotal, slowest, timedAcks, ackTotal, slowestAck;
    int writeCode;

    BleReport(String label,int scanRssi,long start){
        String n=label==null?"":label.replace('\n',' ').replace('\r',' ').trim();
        this.name=n.isEmpty()?"小墨电机板":n.substring(0,Math.min(48,n.length()));
        this.scanRssi=scanRssi;
        this.start=start;
    }

    /** Controller order, bit 0 of the first octet is channel 0. Do not invent missing channels. */
    static long decode(String hex){
        if(hex==null || hex.isEmpty())return NO_MAP;
        if(hex.length()!=10)return INVALID_MAP;
        long mask=0;
        for(int i=0;i<10;i+=2){
            int h=Character.digit(hex.charAt(i),16), l=Character.digit(hex.charAt(i+1),16);
            if(h<0 || l<0 || hex.charAt(i)>127 || hex.charAt(i+1)>127)return INVALID_MAP;
            mask|=(long)((h<<4)|l)<<(4*i);
        }
        return (mask>>>37)==0 && Long.bitCount(mask)>=2 ? mask : INVALID_MAP;
    }

    static String range(long mask){
        if(mask<0)return "未测";
        StringBuilder list=new StringBuilder();
        for(int i=0;i<37;i++){
            if((mask & (1L<<i))==0)continue;
            int end=i;
            while(end<36 && (mask & (1L<<(end+1)))!=0)end++;
            if(list.length()>0)list.append("、");
            list.append(i);
            if(end>i)list.append('–').append(end);
            i=end;
        }
        return list.toString();
    }

    void map(String hex,int rssi,int interval,int latency,int supervision){
        channels=decode(hex);
        boardRssi=rssi;
        this.interval=interval;
        this.latency=latency;
        this.supervision=supervision;
    }
    void profile(int code, boolean service, boolean rx, boolean write, boolean tx, boolean notify, boolean cccd){
        profileCode=code;
        this.service=service;this.rx=rx;this.write=write;this.tx=tx;this.notify=notify;this.cccd=cccd;
    }
    void stage(String phase,String message,long t){
        if(ended)return;
        if("PAIR".equals(phase))pairStart=t;
        if(pairStart>=0 && "PAIR".equals(this.phase) && !"PAIR".equals(phase)){
            pairTime=Math.max(0,t-pairStart);
            if("CONNECT".equals(phase))bond=true;
        }
        if("OFF".equals(phase)){
            ended=true;
            endMessage=message==null?"":message;
            cancelled="已取消连接".equals(endMessage) || "已断开连接".equals(endMessage);
            return;
        }
        this.phase=phase;
        if("MTU".equals(phase))bond=true;
        if("ONLINE".equals(phase)){online=true;onlineAt=t;}
        if("CLOSING".equals(phase))closing=true;
    }
    void motor(long t){
        if(lastMotor>=0)maxGap=Math.max(maxGap,t-lastMotor);
        lastMotor=t;frames++;
    }
    void written(int code,long duration){
        if(code!=0){writeFailures++;writeCode=code;return;}
        writes++;
        duration=Math.max(0,duration);
        writeTotal+=duration;
        slowest=Math.max(slowest,duration);
    }
    void ack(long delayMs){
        acks++;
        // Only a drive response matching the outstanding sequence can be timed.
        if(delayMs<0)return;
        timedAcks++;
        ackTotal+=delayMs;
        slowestAck=Math.max(slowestAck,delayMs);
    }
    boolean profileOk(){return profileCode==0 && service && rx && write && tx && notify && cccd;}
    boolean checked(){return profileOk() && bond && subscribeCode==0 && online && writes>0 && frames>0;}
    boolean unexpectedEnd(){return ended && !cancelled && !closing;}
    boolean weak(){return validRssi(scanRssi) && scanRssi<=-80 || validRssi(boardRssi) && boardRssi<=-80;}
    static boolean validRssi(int dbm){return dbm>=-127 && dbm<=126;}
    static String rssi(int dbm){return validRssi(dbm)?dbm+" dBm":"未测";}
    static String phy(int n){return n==1?"LE 1M":n==2?"LE 2M":n==3?"LE Coded":"未测";}
    static String intervalMs(int count){
        if(count<6 || count>3200)return "未测";
        return (count*5/4)+new String[]{"",".25",".5",".75"}[count%4]+" ms";
    }
    String mtuLabel(){
        if(mtuCode==0 && BleCompat.validMtu(mtu))
            return "手机 MTU "+mtu+"，每次最多写入 "+BleCompat.payload(mtu)+" 字节";
        if("SUBSCRIBE".equals(phase) || "CHECK".equals(phase) || online || mtuCode>=0)
            return (mtuCode>0?"MTU 协商返回 "+mtuCode:"MTU 未确认")+"，按 20 字节分片";
        return "MTU 未测";
    }

    int level(long now){
        if(profileCode==0 && !profileOk() || profileCode>0 || subscribeCode>0 || writeFailures>0
                || unexpectedEnd() || statusCode>0 && !closing)return BAD;
        if(!checked())return NONE;
        if(weak() || retries>0 || timeoutCount>0 || slowest>=240 || maxGap>FRESH_MS ||
           !ended && !closing && now-lastMotor>FRESH_MS)return WATCH;
        return GOOD;
    }
    String title(long now){
        if(unexpectedEnd() && ("PAIR".equals(phase) || "BOND".equals(phase)))return "系统配对未完成";
        if(profileCode==0 && !profileOk())return "蓝牙服务不匹配";
        if(profileCode>0)return "服务发现失败";
        if(subscribeCode>0)return "状态订阅失败";
        if(writeFailures>0)return "蓝牙写入失败";
        if(level(now)==BAD)return online?"连接异常中断":"未完成兼容性检查";
        if(!checked())return ended||closing?"未完成检查":"正在核对连接";
        return level(now)==WATCH?"协议兼容，链路需关注":"小墨蓝牙协议兼容";
    }
    String advice(long now){
        if(unexpectedEnd() && ("PAIR".equals(phase) || "BOND".equals(phase)))
            return "重连后确认系统配对。没有弹窗时，下拉通知栏点蓝牙配对请求。也可先在系统蓝牙设置中配对，再返回小墨。";
        if(profileCode==0 && !profileOk())
            return "请确认选择了小墨电机板，并检查固件是否支持下方列出的服务和特征。";
        if(subscribeCode>0 || writeCode==5 || writeCode==15 || statusCode==5 || statusCode==15 ||
                unexpectedEnd() && ("BOND".equals(phase) || "SUBSCRIBE".equals(phase)))
            return "请检查系统配对和设备授权。确认其他手机已断开，再重新连接。";
        if(unexpectedEnd() && "CHECK".equals(phase))
            return "未完成小墨状态核对。请检查板端协议版本、供电和通知订阅。";
        if(level(now)==BAD)return "请保持停车，检查车板供电、蓝牙权限及其他客户端是否占用，靠近后重连。";
        if(!checked())return ended||closing?"连接提前结束，可重新连接并等待收到状态帧。":"等待写入确认和板端状态，无需启动电机。";
        if(timeoutCount>0 || slowest>=240 || maxGap>FRESH_MS || !ended && !closing && now-lastMotor>FRESH_MS)
            return "出现较长等待。请保持停车，检查车板供电及手机后台限制，靠近后比较写入和状态间隔。";
        if(weak())return "信号样本偏弱（≤ −80 dBm 为经验提示）。请靠近车板，减少金属遮挡后复查。";
        if(retries>0)return "首次连接遇到错误，重试后成功。若常发生，请检查车板供电和其他客户端占用。";
        return "已确认带响应写入、通知订阅和小墨状态回传。能否行驶仍以电机板保护状态为准。";
    }
    String connection(){
        String s=onlineAt>=0?"首次收到状态用时 "+Math.max(0,onlineAt-start)+" ms":"尚未完成连接";
        if(pairTime>=0)s+="\n系统配对等待 "+pairTime+" ms";
        if(reconfirmed)s+="\n首次订阅返回 8，已读回启用状态并复核一次";
        if(setupRetries>0)s+="\n服务发现或订阅重试 "+setupRetries+" 次";
        if(mtuFallback)s+="\n首次 MTU 协商未回调，已重新建链";
        if(transportBytes>0)s+="\n"+(transportBytes<=124?"已请求双路紧凑状态":"使用常规状态")+"，写入分片上限 "+transportBytes+" 字节";
        if(boardMtu>0)s+="\n车板 MTU "+boardMtu;
        if(retries>0)s+="\n连接重试 "+retries+" 次，最近错误 "+retryCode;
        if(statusCode>0 && !closing)s+="\n连接状态码 "+statusCode;
        if(ended)s+="\n"+(endMessage.isEmpty()?"已结束":endMessage);
        if(timeoutCount>0)s+="\n应答超时 "+timeoutCount+" 次，最近一次为"+timeoutMessage;
        return s;
    }
    String rxCheck(){
        if(profileCode!=0 || !service)return "未核对";
        return !rx?"缺少 RX":write?"支持带响应写入":"不支持带响应写入";
    }
    String txCheck(){
        if(profileCode!=0 || !service)return "未核对";
        return (!tx?"缺少 TX":notify?"支持通知":"不支持通知")+"，"+(cccd?"有 CCCD":"缺少 CCCD");
    }
    String profileLabel(){
        String srv=profileCode>0?"发现失败 "+profileCode:profileCode<0?"未核对":service?"已发现":"缺少服务";
        String sub=subscribeCode>0?"订阅失败 "+subscribeCode:subscribeCode==0?"已订阅":"订阅未确认";
        return "NUS  6E400001    "+srv+"\nRX    6E400002    "+rxCheck()+"\nTX    6E400003    "+txCheck()
                +"\n"+(bond?"已配对":"配对未确认")+"  ·  "+sub+"\n"+mtuLabel();
    }
    String radioLabel(){
        return "手机扫描  "+rssi(scanRssi)+"    车板接收  "+rssi(boardRssi)+
               "\n手机发送  "+phy(txPhy)+"    手机接收  "+phy(rxPhy);
    }
    String linkLabel(){
        if(interval<6 || interval>3200)return "";
        return "连接间隔  "+intervalMs(interval)+"    从机延迟  "+(latency>=0 && latency<=499?latency+" 次":"未测")+
            "\n监督超时  "+(supervision>=10 && supervision<=3200?supervision*10+" ms":"未测");
    }
    String timing(long t){
        String a="GATT 写入成功 "+writes+" 次";
        if(writeFailures>0)a+="，失败 "+writeFailures+" 次（"+writeCode+"）";
        if(writes>0)a+="\n回调平均 "+Math.round((double)writeTotal/writes)+" ms，最慢 "+slowest+" ms";
        a+="\n状态帧 "+frames+" 条";
        if(frames>1)a+="，最长间隔 "+maxGap+" ms";
        if(lastMotor>=0)a+="\n快照距最近状态 "+Math.max(0,t-lastMotor)+" ms";
        a+="\n控制回执 "+acks+" 条";
        if(timedAcks>0)a+="\n运动指令匹配 "+timedAcks+" 条，往返平均 "+
            Math.round((double)ackTotal/timedAcks)+" ms，最慢 "+slowestAck+" ms";
        if(samples!=null){
            String info=samples.diagnostics();
            if(!info.isEmpty())a+="\n\n"+info;
        }
        return a;
    }
}
