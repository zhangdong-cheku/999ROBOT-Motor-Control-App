package com.robot999.xiaomotest;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.AtomicFile;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import java.io.*;
import java.lang.ref.WeakReference;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;

/** Private, offline event history. No Bluetooth, sensor polling or network operations. */
final class RunHistory {
    private RunHistory(){}
    private static final ScheduledExecutorService IO=Executors.newSingleThreadScheduledExecutor(
            task->new Thread(task,"xiaomo-history"));
    private static final Handler UI=new Handler(Looper.getMainLooper());
    private static volatile WeakReference<Viewer> viewer=new WeakReference<>(null);

    // Worker-thread state only. No Activity is retained by the storage layer.
    private static HistoryData data;
    private static AtomicFile file;
    private static boolean unreadable,scheduled;
    private static long nextSave;
    private static String warning="";

    static void record(Context context,String device,String type,String message,boolean error) {
        if(context==null || message==null || message.isEmpty())return;
        Context app=context.getApplicationContext();
        long when=System.currentTimeMillis();
        IO.execute(()->{
            load(app);
            data.add(when,device,type,message,error);
            // Persist the first event immediately. Bound bursts of repeated status messages
            // to one follow-up write per second without blocking the control loop.
            if(!scheduled){
                scheduled=true;
                IO.schedule(()->{
                    scheduled=false;
                    if(!unreadable)save(app,data);
                    nextSave=SystemClock.elapsedRealtime()+1000L;
                    publish();
                },Math.max(0L,nextSave-SystemClock.elapsedRealtime()),TimeUnit.MILLISECONDS);
            }
        });
    }

    private static AtomicFile storage(Context app) throws IOException {
        if(file==null){
            File dir=app.getNoBackupFilesDir();
            if(dir==null)throw new IOException("Storage unavailable");
            file=new AtomicFile(new File(dir,"run-history.bin"));
        }
        return file;
    }

    private static void load(Context app) {
        if(data!=null)return;
        data=new HistoryData();
        try{
            AtomicFile store=storage(app);
            try(FileInputStream input=store.openRead()){
                long size=input.getChannel().size();
                if(size<12 || size>400000)throw new IOException("History size");
                byte[] bytes=new byte[(int)size];
                new DataInputStream(input).readFully(bytes);
                data=HistoryData.decode(bytes);
            }catch(FileNotFoundException missing){
                if(store.getBaseFile().exists())throw missing;
            }
        }catch(IOException | RuntimeException problem){
            // The original file is held for recovery. A deliberate clear can replace it.
            unreadable=true;
            warning="旧记录读取失败。新记录暂存内存，清空后可重新保存。";
        }
    }

    private static boolean save(Context app,HistoryData snapshot) {
        FileOutputStream stream=null;
        try{
            byte[] bytes=snapshot.encode();
            AtomicFile store=storage(app);
            stream=store.startWrite();
            stream.write(bytes);
            stream.getFD().sync();
            store.finishWrite(stream);
            warning="";
            return true;
        }catch(IOException | RuntimeException problem){
            if(stream!=null)try{file.failWrite(stream);}catch(RuntimeException ignored){}
            warning="写入失败，记录暂留内存。请检查手机剩余空间。";
            return false;
        }
    }

    private static void publish(){
        WeakReference<Viewer> target=viewer;
        if(target.get()==null)return;
        List<HistoryData.Entry> snapshot=data.snapshot();
        String notice=warning;
        UI.post(()->{
            Viewer screen=target.get();
            if(target==viewer && screen!=null && screen.visible())screen.showRows(snapshot,notice);
        });
    }

    static void show(Activity activity){
        if(activity.isFinishing() || activity.isDestroyed())return;
        Viewer current=viewer.get();
        if(current!=null && current.visible() && current.a==activity)return;
        Viewer screen=new Viewer(activity);
        viewer=new WeakReference<>(screen);
        screen.open();
        Context app=activity.getApplicationContext();
        IO.execute(()->{load(app);publish();});
    }

    private static final class Viewer extends BaseAdapter {
        static final int INK=0xff112a40, GRAY=0xff587086, GREEN=0xff00776c, RED=0xffb62e3b,
                BG=0xfff1f5f8, AQUA=0xffd8f5ee;
        final Activity a;
        final SimpleDateFormat time=new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS",Locale.CHINA);
        final ArrayList<HistoryData.Entry> visibleRows=new ArrayList<>();
        List<HistoryData.Entry> rows=Collections.emptyList();
        AlertDialog dialog,confirmation;
        TextView note,empty;
        Button errors,all;
        ListView list;
        boolean faultsOnly=true,loaded;

        Viewer(Activity activity){a=activity;}
        boolean visible(){return dialog!=null && dialog.isShowing() && !a.isFinishing() && !a.isDestroyed();}
        int dp(int size){return Math.round(a.getResources().getDisplayMetrics().density*size);}
        LinearLayout.LayoutParams line(){return new LinearLayout.LayoutParams(-1,-2);}
        TextView text(String s,int sp,int color,boolean bold){
            TextView t=new TextView(a);
            t.setText(s);t.setTextColor(color);t.setTextSize(sp);
            if(bold)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.BOLD));
            return t;
        }
        GradientDrawable fill(int color,int radius){
            GradientDrawable bg=new GradientDrawable();
            bg.setColor(color);bg.setCornerRadius(dp(radius));return bg;
        }
        Button tab(String caption,boolean filter){
            Button b=new Button(a);
            b.setText(caption);b.setTextSize(14);b.setPadding(dp(2),0,dp(2),0);
            b.setOnClickListener(v->{faultsOnly=filter;filterRows();list.setSelection(0);});
            return b;
        }
        void tint(Button tab,boolean selected){
            tab.setSelected(selected);
            tab.setTextColor(selected?Color.WHITE:GRAY);
            tab.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22000000),fill(selected?GREEN:BG,12),null));
        }
        void open(){
            LinearLayout panel=new LinearLayout(a);panel.setOrientation(LinearLayout.VERTICAL);
            panel.setPadding(dp(18),dp(8),dp(18),0);
            note=text("正在读取本机记录…",13,GRAY,false);
            panel.addView(note,line());
            LinearLayout tabs=new LinearLayout(a);
            tabs.setPadding(0,dp(10),0,dp(6));
            errors=tab("故障",true);all=tab("全部",false);
            tabs.addView(errors,new LinearLayout.LayoutParams(0,dp(46),1));
            tabs.addView(new Space(a),new LinearLayout.LayoutParams(dp(8),dp(1)));
            tabs.addView(all,new LinearLayout.LayoutParams(0,dp(46),1));
            panel.addView(tabs,line());
            tint(errors,true);tint(all,false);
            FrameLayout body=new FrameLayout(a);
            list=new ListView(a);
            list.setDivider(null);list.setDividerHeight(dp(7));
            list.setAdapter(this);
            empty=text("",15,GRAY,false);empty.setGravity(Gravity.CENTER);empty.setLineSpacing(dp(3),1);
            body.addView(list);body.addView(empty);list.setEmptyView(empty);
            int height=a.getResources().getConfiguration().screenHeightDp;
            panel.addView(body,new LinearLayout.LayoutParams(-1,dp(Math.max(140,Math.min(460,height-310)))));
            dialog=new AlertDialog.Builder(a).setTitle("运行历史").setView(panel)
                    .setNegativeButton("关闭",null).setNeutralButton("清空",null).create();
            dialog.setOnDismissListener(v->{
                if(viewer.get()==this)viewer.clear();
                if(confirmation!=null)confirmation.dismiss();
            });
            dialog.show();
            Button clear=dialog.getButton(DialogInterface.BUTTON_NEUTRAL);
            clear.setTextColor(RED);clear.setEnabled(false);clear.setOnClickListener(v->confirmClear());
        }

        void confirmClear(){
            confirmation=new AlertDialog.Builder(a).setTitle("清空全部运行历史？")
                    .setMessage("将删除本机所有设备的故障和运行记录，无法撤销。")
                    .setNegativeButton("取消",null)
                    .setPositiveButton("确认清空",(v,w)->{
                        Context app=a.getApplicationContext();
                        IO.execute(()->{
                            HistoryData blank=new HistoryData();
                            if(save(app,blank)){data=blank;unreadable=false;}
                            else warning="未能清空，原记录已保留。请检查手机剩余空间。";
                            publish();
                        });
                    }).create();
            confirmation.show();
            confirmation.getButton(DialogInterface.BUTTON_POSITIVE).setTextColor(RED);
        }

        void showRows(List<HistoryData.Entry> snapshot,String notice){
            rows=snapshot;
            int faults=0;
            for(HistoryData.Entry row:rows)if(row.error)faults++;
            if(!loaded){faultsOnly=faults>0;loaded=true;}
            note.setTextColor(notice.isEmpty()?GRAY:RED);
            note.setText(notice.isEmpty()?"本机离线保存，最多 300 组。5 秒内的相同故障合并显示。":notice);
            errors.setText("故障  "+faults);all.setText("全部  "+rows.size());
            dialog.getButton(DialogInterface.BUTTON_NEUTRAL).setEnabled(!rows.isEmpty() || !notice.isEmpty());
            filterRows();
        }
        void filterRows(){
            visibleRows.clear();
            for(HistoryData.Entry r:rows)if(!faultsOnly || r.error)visibleRows.add(r);
            tint(errors,faultsOnly);tint(all,!faultsOnly);
            empty.setText(!loaded?"":rows.isEmpty()?"暂无运行记录\n连接和保护事件将自动保存在这里": "暂无故障记录\n切换到「全部」可查看运行事件");
            notifyDataSetChanged();
        }
        @Override public int getCount(){return visibleRows.size();}
        @Override public HistoryData.Entry getItem(int position){return visibleRows.get(position);}
        @Override public long getItemId(int position){return position;}
        @Override public boolean areAllItemsEnabled(){return false;}
        @Override public boolean isEnabled(int position){return false;}
        @Override public View getView(int position,View recycled,ViewGroup parent){
            Card card=recycled==null?new Card():(Card)recycled;
            HistoryData.Entry r=getItem(position);
            card.category.setText((r.error?"故障 · ":"")+r.type+(r.count>1?"  ×"+r.count:""));
            card.category.setTextColor(r.error?RED:GREEN);
            card.event.setText(r.message);
            String device=r.device.startsWith("999ROBOT-Motor-")?"小墨 "+r.device.substring("999ROBOT-Motor-".length()):r.device;
            card.device.setText(device);
            card.when.setText((r.count>1?"最近 ":"")+time.format(new Date(r.last)));
            card.setBackground(fill(r.error?0xfffff2f2:BG,14));
            return card;
        }

        final class Card extends LinearLayout {
            final TextView category,device,event,when;
            Card(){
                super(a);
                setOrientation(VERTICAL);setPadding(dp(12),dp(10),dp(12),dp(10));
                LinearLayout heading=new LinearLayout(a);
                category=text("",13,GREEN,true);device=text("",12,GRAY,false);
                device.setGravity(Gravity.END);
                heading.addView(category,new LinearLayout.LayoutParams(0,-2,3));
                heading.addView(device,new LinearLayout.LayoutParams(0,-2,2));
                addView(heading,line());
                event=text("",15,INK,false);event.setPadding(0,dp(3),0,dp(4));
                addView(event,line());
                when=text("",12,GRAY,false);addView(when,line());
            }
        }
    }
}
