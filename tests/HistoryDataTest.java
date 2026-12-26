package com.robot999.xiaomotest;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;

/** Run with assertions enabled on the host JDK, no Android device required. */
public final class HistoryDataTest {
    private static void mustReject(byte[] bytes){
        try{HistoryData.decode(bytes);throw new AssertionError("Accepted damaged data");}
        catch(IOException expected){}
    }
    public static void main(String[] args) throws Exception {
        HistoryData h=new HistoryData();
        assert HistoryData.decode(h.encode()).snapshot().isEmpty();
        h.add(5000,null,null,"  \n ",true);
        assert h.snapshot().isEmpty();

        // Bursts can interleave two wheel alerts. One new entry per distinct fault.
        final String car="999ROBOT-Motor-D802";
        h.add(10000,car,"保护","M1 采样触底",true);
        h.add(10100,car,"保护","M2 采样触底",true);
        List<HistoryData.Entry> first=h.snapshot();
        h.add(10200,"999ROBOT-Motor-6BE6","保护","M1 采样触底",true);
        h.add(10300,car,"保护","M1 采样触底",true);
        assert h.snapshot().size()==3 && h.snapshot().get(0).count==2;
        assert first.get(1).count==1;  // pre-existing viewer snapshot is immutable
        HistoryData.Entry latest=h.snapshot().get(0);
        assert latest.first==10000 && latest.last==10300 && latest.error;
        assert latest.device.equals(car) && latest.type.equals("保护");
        h.add(10400,car,"控制","已恢复",false);
        h.add(10500,car,"保护","M1 采样触底",true);
        assert h.snapshot().size()==5 && h.snapshot().get(0).count==1;
        h.add(15501,car,"保护","M1 采样触底",true);
        assert h.snapshot().size()==6;
        h.add(15401,car,"保护","M1 采样触底",true);
        assert h.snapshot().size()==7; // clock moved backwards

        // Redact full addresses and remove controls from all stored fields.
        h.add(16000,"aa:bb:cc:dd:ee:ff",null,"断开 aa:bb:cc:dd:ee:ff\n重试",true);
        HistoryData.Entry clean=h.snapshot().get(0);
        assert clean.device.equals("…eeff") && clean.message.equals("断开 …eeff 重试");
        assert clean.type.equals("故障");
        assert !clean.message.contains("\n");
        char[] large=new char[350];
        Arrays.fill(large,'中');
        h.add(17000,null,"状态",new String(large),false);
        assert h.snapshot().get(0).message.length()<=300 && h.snapshot().get(0).device.equals("本机");

        // A flood of healthy operations cannot squeeze out all earlier failures.
        h=new HistoryData();
        for(int i=0;i<400;i++)h.add(20000+i,car,"保护","故障 "+i,true);
        assert h.snapshot().size()==HistoryData.LIMIT;
        for(int i=0;i<400;i++)h.add(21000+i,car,"运行","操作 "+i,false);
        assert h.snapshot().size()==HistoryData.LIMIT;
        int errors=0;
        for(HistoryData.Entry entry:h.snapshot())if(entry.error)errors++;
        assert errors==HistoryData.LIMIT-HistoryData.INFO_LIMIT;
        h.add(22000,car,"蓝牙","GATT 133",true);
        for(int n=1;n<1000;n++)h.add(22000+n,car,"蓝牙","GATT 133",true);
        assert h.snapshot().size()==HistoryData.LIMIT && h.snapshot().get(0).count==1000;

        byte[] file=h.encode();
        HistoryData reopened=HistoryData.decode(file);
        assert Arrays.equals(file,reopened.encode());
        assert reopened.snapshot().get(0).count==1000 && reopened.snapshot().get(0).error;
        assert reopened.snapshot().get(1).message.equals("操作 399");
        mustReject(new byte[0]);
        mustReject(Arrays.copyOf(file,file.length-1));
        mustReject(Arrays.copyOf(file,file.length+1));
        file[file.length/2]^=1;
        mustReject(file);
        mustReject(new byte[400001]);
        System.out.println("HistoryDataTest passed: grouping, retention, privacy, offline reload, corruption");
    }
}
