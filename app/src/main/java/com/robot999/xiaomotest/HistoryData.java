package com.robot999.xiaomotest;

import java.io.*;
import java.util.*;
import java.util.regex.Pattern;
import java.util.zip.CRC32;

/** Event groups only. All mutations are serialized by RunHistory, never the BLE callback. */
final class HistoryData {
    static final int LIMIT=300, INFO_LIMIT=100;
    static final long MERGE_MS=5000;
    private static final int MAGIC=0x584d4801; // XMH, version 1
    private static final Pattern MAC=Pattern.compile("(?i)(?:[0-9a-f]{2}[:-]){4}([0-9a-f]{2})[:-]([0-9a-f]{2})");
    private static final Pattern CONTROLS=Pattern.compile("[\\p{Cc}\\p{Cf}]+");
    private final ArrayList<Entry> rows=new ArrayList<>();
    private int infos;

    static final class Entry {
        final String device,type,message;
        final boolean error;
        final long first,last;
        final int count;
        private Entry(String d,String t,String m,boolean e,long start,long end,int n){
            device=d;type=t;message=m;error=e;first=start;last=end;count=n;
        }
    }

    private static String clean(String text,int max) {
        if(text==null)return "";
        String value=CONTROLS.matcher(text).replaceAll(" ").trim();
        value=MAC.matcher(value).replaceAll("…$1$2");
        if(value.length()<=max)return value;
        int cut=max-1;
        if(Character.isHighSurrogate(value.charAt(cut-1)))cut--;
        return value.substring(0,cut)+"…";
    }

    // A recovery/start event for this device separates two actual incidents.
    // Repeated diagnostic replies during a single incident share an entry.
    void add(long now,String device,String type,String message,boolean error){
        String d=clean(device,48),t=clean(type,20),m=clean(message,300);
        if(m.isEmpty())return;
        if(d.isEmpty())d="本机";
        if(t.isEmpty())t=error?"故障":"运行";
        Entry entry=new Entry(d,t,m,error,now,now,1);
        for(int i=0;i<rows.size();i++){
            Entry prev=rows.get(i);
            if(!prev.device.equals(d))continue;
            long gap=now-prev.last;
            if(gap<0 || gap>MERGE_MS || prev.error!=error)break;
            if(t.equals(prev.type) && m.equals(prev.message)){
                rows.remove(i);
                int n=prev.count==Integer.MAX_VALUE?prev.count:prev.count+1;
                rows.add(0,new Entry(d,t,m,error,prev.first,now,n));
                return;
            }
            if(!error)break;
        }
        rows.add(0,entry);
        if(!error && ++infos>INFO_LIMIT){
            for(int i=rows.size()-1;i>=0;i--)if(!rows.get(i).error){
                rows.remove(i);
                infos--;
                break;
            }
        }
        if(rows.size()>LIMIT && !rows.remove(rows.size()-1).error)infos--;
    }

    List<Entry> snapshot(){return new ArrayList<>(rows);}

    // The private file contains a bounded list of immutable records. Verify the
    // complete payload before returning any entries to the viewer.
    byte[] encode() throws IOException {
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        DataOutputStream out=new DataOutputStream(bytes);
        out.writeInt(MAGIC);
        out.writeInt(rows.size());
        for(Entry r:rows){
            out.writeLong(r.first);out.writeLong(r.last);out.writeInt(r.count);
            out.writeBoolean(r.error);
            out.writeUTF(r.device);out.writeUTF(r.type);out.writeUTF(r.message);
        }
        CRC32 crc=new CRC32();
        crc.update(bytes.toByteArray());
        out.writeInt((int)crc.getValue());
        return bytes.toByteArray();
    }

    static HistoryData decode(byte[] bytes) throws IOException {
        if(bytes.length<12 || bytes.length>400000)throw new IOException("History size");
        CRC32 crc=new CRC32();
        crc.update(bytes,0,bytes.length-4);
        DataInputStream in=new DataInputStream(new ByteArrayInputStream(bytes));
        if(in.readInt()!=MAGIC)throw new IOException("History version");
        int size=in.readInt();
        if(size<0 || size>LIMIT)throw new IOException("History count");
        HistoryData result=new HistoryData();
        for(int i=0;i<size;i++){
            long start=in.readLong(),end=in.readLong();
            int count=in.readInt();
            boolean error=in.readBoolean();
            String d=in.readUTF(),t=in.readUTF(),m=in.readUTF();
            if(start>end || count<1 || d.length()>48 || t.length()>20 || m.length()>300 ||
                    d.isEmpty() || t.isEmpty() || m.isEmpty())throw new IOException("History entry");
            if(!error && ++result.infos>INFO_LIMIT)throw new IOException("History information count");
            result.rows.add(new Entry(d,t,m,error,start,end,count));
        }
        if(in.readInt()!=(int)crc.getValue() || in.read()!=-1)throw new IOException("History checksum");
        return result;
    }
}
