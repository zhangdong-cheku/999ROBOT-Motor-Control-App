package com.robot999.xiaomotest;

import android.graphics.*;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import java.util.Locale;

import static com.robot999.xiaomotest.MainActivity.*;
import static com.robot999.xiaomotest.ScopeData.*;

/** All measurements come from BLE. Switching tabs and replay never write to the vehicle. */
final class SensorPanel extends LinearLayout {
    static final int BLUE=0xff2263bb, ORANGE=0xffad5107;
    final int[] colors={BLUE,ORANGE};
    final int[] order={CURRENT,PEAK,VOLTAGE,RIPPLE};
    final String[] titles={"电流","电压","纹波","峰值"};
    final MainActivity host;
    final TextView[] tabs=new TextView[4], legends=new TextView[2];
    final TextView info, replay, live;
    final Graph graph;
    ScopeData source, displayed;
    int mode=CURRENT, lastHead=-1, lastSkip;
    boolean reviewing, connected, fresh, lastUrgent;
    long lastFrame=-1;
    String lastEvent="";
    int dp(float f){return host.dp(f);}
    SensorPanel(MainActivity a,boolean compact){
        super(a);host=a;setOrientation(VERTICAL);
        setPadding(dp(12),dp(6),dp(12),dp(5));setBackground(a.fill(WHITE,20));
        LinearLayout head=a.row();
        live=a.text("传感器",14,INK,true);
        live.setSingleLine();live.setAutoSizeTextTypeUniformWithConfiguration(10,15,1,2);
        head.addView(live,a.lp(0,-1,1));
        LinearLayout group=a.row();
        group.setBackground(a.fill(BG,11));group.setPadding(dp(2),dp(2),dp(2),dp(2));
        for(int k:order){
            TextView tab=tabs[k]=a.action(titles[k]);tab.setPadding(0,0,0,0);
            tab.setTextSize(13);tab.setSingleLine();tab.setGravity(Gravity.CENTER);
            tab.setOnClickListener(v->{mode=k;lastHead=-1;selectMode();update(host.link);});
            group.addView(tab,a.lp(0,-1,1));
        }
        head.addView(group,a.lp(0,-1,2.5f));
        addView(head,a.lp(-1,compact?32:38,0));
        LinearLayout values=a.row();
        for(int k=0;k<2;k++){
            TextView label=legends[k]=a.text("",15,colors[k],true);
            label.setSingleLine();label.setAutoSizeTextTypeUniformWithConfiguration(10,compact?14:16,1,2);
            label.setGravity(Gravity.CENTER_VERTICAL|(k==0?Gravity.START:Gravity.END));
            values.addView(label,a.lp(0,-1,1));
        }
        addView(values,a.lp(-1,compact?26:32,0));
        graph=new Graph();
        addView(graph,a.lp(-1,0,1));
        LinearLayout bottom=a.row();
        info=a.text("",12,GRAY,false);
        info.setSingleLine();info.setAutoSizeTextTypeUniformWithConfiguration(9,12,1,2);
        bottom.addView(info,a.lp(0,-1,1));
        replay=a.action("回看");replay.setTextSize(13);replay.setTextColor(GREEN);
        replay.setPadding(dp(5),0,0,0);
        replay.setOnClickListener(v->{if(source!=null && source.snapshot!=null){
            reviewing=!reviewing;lastHead=-1;update(host.link);
        }});
        bottom.addView(replay,a.lp(-2,-1,0));
        addView(bottom,a.lp(-1,compact?27:34,0));
        selectMode();
    }
    void selectMode(){
        for(int k:order){
            boolean chosen=k==mode;
            tabs[k].setSelected(chosen);
            tabs[k].setBackground(host.fill(chosen?INK:BG,9));
            tabs[k].setTextColor(chosen?WHITE:GRAY);
        }
    }
    static String number(int v,boolean volts){
        if(v==MISSING)return "—";
        return volts?v+" mV":String.format(Locale.ROOT,"%.2f A",v/1000f);
    }
    String limits(ScopeData d){
        if(d.limit[0]==0)return "最近 12 秒";
        String a=number(d.limit[0],false)+" / "+d.hold[0]+" ms";
        if(d.limit[0]==d.limit[1] && d.hold[0]==d.hold[1])return "单路过流  "+a;
        return "M1 "+a+"   M2 "+number(d.limit[1],false)+" / "+d.hold[1]+" ms";
    }
    void update(CarLink link){
        long t=SystemClock.elapsedRealtime();
        if(source!=link.scope){source=link.scope;reviewing=false;lastHead=-1;}
        ScopeData d=reviewing?source.snapshot:source;
        boolean on=link.online(), current=reviewing || (on && d.fresh(t));
        int skip=!reviewing && current?d.skipHint(t):0;
        boolean urgent=reviewing || (!d.priorSession && d.alarmAt>=0 && t-d.alarmAt<3000);
        if(lastHead==d.frames && displayed==d && connected==on && current==fresh &&
           lastFrame==d.alarmAt && lastEvent.equals(d.alarm) && lastSkip==skip && urgent==lastUrgent)return;
        lastSkip=skip;lastUrgent=urgent;
        displayed=d;connected=on;fresh=current;lastHead=d.frames;lastFrame=d.alarmAt;lastEvent=d.alarm;
        int warning=current && !reviewing?d.quality.mask():0;
        boolean interrupted=on && !fresh && d.count>0;
        live.setText(reviewing?"保护回看":interrupted?"采样中断":warning!=0?"持续无效":"传感器曲线");
        live.setTextColor(warning!=0?RED:interrupted?GRAY:INK);
        boolean volts=mode==VOLTAGE;
        for(int k=0;k<2;k++){
            int v=fresh?d.sample(mode,k,0):MISSING;
            boolean affected=(warning&(1<<k))!=0;
            String label=(k==0?"●  M1 左轮   ":"◆  M2 右轮   ")+number(v,volts);
            if(affected && v==MISSING)label=(k==0?"● M1  ":"◆ M2  ")+d.quality.cause(k);
            legends[k].setTextColor(affected?RED:colors[k]);
            legends[k].setText(label);
        }
        replay.setVisibility(source.snapshot==null?GONE:VISIBLE);
        replay.setText(reviewing?"返回实时":"回看");
        String message=mode==PEAK?"每次上报间隔内的有效电流峰值":volts?"电流传感器输出端采样电压":
                mode==RIPPLE?"采样窗口内的电流峰峰值":limits(d);
        if(urgent)message=(reviewing?"触发 ":"保护 ")+d.alarmTime+"  "+d.alarm;
        else if(interrupted)message="采样数据中断，等待车板上报";
        else if(warning!=0)message=d.quality.summary();
        else if(skip!=0 && mode==PEAK)message="峰值只统计有效采样窗";
        else if(!d.alarm.isEmpty())message=(reviewing?"触发 ":"历史 ")+d.alarmTime+"  "+d.alarm;
        else if(!connected)message="连接小车后显示双路数据";
        else if(!fresh)message="等待电流采样…";
        info.setText(message);info.setTextColor(urgent || warning!=0?0xffb32c3e:GRAY);
        graph.setContentDescription(titles[mode]+"，"+legends[0].getText()+"，"+legends[1].getText());
        graph.invalidate();
    }
    final class Graph extends View {
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path path=new Path();
        final PathEffect dash=new DashPathEffect(new float[]{dp(4),dp(2.5f)},0);
        Graph(){super(host);}
        float nice(float target){
            float n=1;
            while(n*10<target)n*=10;
            for(float f:new float[]{1,2,2.5f,5,10})if(f*n>=target)return f*n;
            return n*10;
        }
        String tick(float v){
            if(mode==VOLTAGE)return Integer.toString(Math.round(v));
            if(v==0)return "0";
            return String.format(Locale.ROOT,Math.abs(v)>=1000 && v%1000==0?"%.0f":"%.2f",v/1000f);
        }
        @Override protected void onDraw(Canvas c){
            ScopeData d=displayed;
            if(d==null || getHeight()<dp(22))return;
            float left=dp(38),right=getWidth()-dp(6),top=dp(7),bottom=getHeight()-dp(18);
            if(bottom<top+dp(5))return;
            long end=reviewing?d.alarmAt:d.latest();
            float lo=Float.MAX_VALUE,hi=-Float.MAX_VALUE;
            int n=0;
            while(n<d.count && end-d.at[d.index(n)]<=WIDTH_MS){
                for(int k=0;k<2;k++){
                    int v=d.sample(mode,k,n);
                    if(v!=MISSING){lo=Math.min(lo,v);hi=Math.max(hi,v);}
                }
                n++;
            }
            boolean data=hi>=lo;
            if(!data){lo=0;hi=mode==VOLTAGE?3000:1000;}
            if(mode==CURRENT){
                hi=nice(Math.max(100,1.07f*Math.max(Math.abs(hi),Math.abs(lo))));lo=-hi;
            }else if(mode==VOLTAGE){
                float span=nice(Math.max(50,(hi-lo)*.70f));
                float mid=Math.round((lo+hi)/20)*10;
                lo=Math.max(0,mid-span);hi=lo+span*2;
            }else{lo=0;hi=nice(Math.max(100,hi*1.08f));}
            float sx=(right-left)/WIDTH_MS,sy=(bottom-top)/(hi-lo);
            p.setStyle(Paint.Style.FILL);p.setTextSize(dp(10));p.setStrokeWidth(Math.max(1,dp(.5f)));
            for(int k=0;k<=4;k++){
                float x=left+(right-left)*k/4;
                p.setColor(0xffedf2f5);c.drawLine(x,top,x,bottom,p);
                p.setColor(GRAY);p.setTextAlign(k==4?Paint.Align.RIGHT:k==0?Paint.Align.LEFT:Paint.Align.CENTER);
                String label=k==4?(reviewing?"触发":fresh?"现在":"末帧"):"−"+(12-k*3)+"s";
                c.drawText(label,x,bottom+dp(15),p);
            }
            for(int k=0;k<=2;k++){
                float y=bottom-(bottom-top)*k/2;
                p.setColor(k==1 && mode==CURRENT?0xffc5d5e0:0xffe1eaf0);
                c.drawLine(left,y,right,y,p);
                p.setColor(GRAY);p.setTextAlign(Paint.Align.RIGHT);
                if(data)c.drawText(tick(lo+(hi-lo)*k/2),left-dp(5),y+dp(3),p);
            }
            if(!data){
                p.setTextAlign(Paint.Align.CENTER);p.setTextSize(dp(12));p.setColor(GRAY);
                String message=!connected&&!reviewing?"尚未连接":d.count==0?"等待采样":
                    !fresh?"等待采样恢复":mode==PEAK && !d.peaks?"峰值需要新版 D802 固件":"—";
                c.drawText(message,(left+right)/2,(top+bottom)/2-dp(6),p);
                return;
            }
            if(mode==CURRENT || mode==PEAK){
                p.setColor(0xffd4858a);p.setPathEffect(dash);
                for(int k=0;k<2;k++){
                    int limit=d.limit[k];if(limit<=0 || (k==1 && limit==d.limit[0]))continue;
                    if(limit<hi)c.drawLine(left,bottom-(limit-lo)*sy,right,bottom-(limit-lo)*sy,p);
                    if(mode==CURRENT && -limit>lo)c.drawLine(left,bottom-(-limit-lo)*sy,right,bottom-(-limit-lo)*sy,p);
                }
                p.setPathEffect(null);
            }
            for(int k=0;k<2;k++){
                p.setColor(colors[k]);p.setAlpha(fresh?255:100);
                p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(dp(k==0?1.8f:1.6f));
                p.setStrokeJoin(Paint.Join.ROUND);p.setPathEffect(k==0?null:dash);
                path.reset();
                long prev=-1;
                float x=0,y=0;
                for(int i=n-1;i>=0;i--){
                    int v=d.sample(mode,k,i);
                    long ts=d.at[d.index(i)];
                    if(v==MISSING){prev=-1;continue;}
                    x=right-(end-ts)*sx;y=bottom-(v-lo)*sy;
                    if(prev<0 || ts-prev>d.graphGap){path.moveTo(x,y);c.drawPoint(x,y,p);}
                    else path.lineTo(x,y);
                    prev=ts;
                }
                c.drawPath(path,p);p.setPathEffect(null);p.setStyle(Paint.Style.FILL);
                if(prev>=0)c.drawCircle(x,y,dp(k==0?3.2f:2.2f),p);
            }
            if(!d.priorSession && d.alarmAt>=0 && d.alarmAt<=end && end-d.alarmAt<WIDTH_MS){
                float x=right-(end-d.alarmAt)*sx;p.setColor(RED);p.setStrokeWidth(dp(1.3f));
                c.drawLine(x,top,x,bottom,p);c.drawCircle(x,top,dp(3),p);
            }
        }
    }
}
