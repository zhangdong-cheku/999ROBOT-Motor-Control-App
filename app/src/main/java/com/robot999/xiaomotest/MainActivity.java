package com.robot999.xiaomotest;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;

@SuppressWarnings("deprecation")
@SuppressLint({"MissingPermission","ClickableViewAccessibility","SetTextI18n"})
public final class MainActivity extends Activity implements CarLink.View {
    static final int BG=0xfff1f5f8, INK=0xff112a40, GRAY=0xff587086, GREEN=0xff00776c,
            AQUA=0xffd8f5ee, RED=0xffcf3846, WHITE=Color.WHITE;
    CarLink link;
    TextView name,state,hint,connect,arm,map,scanHelp;
    LinearLayout list;
    AlertDialog chooser;
    final Map<String,TextView> options=new LinkedHashMap<>();
    Pad pad;
    SensorPanel scope;
    boolean visible,locking;
    String[] perms(){
        if(Build.VERSION.SDK_INT>=31)return new String[]{Manifest.permission.BLUETOOTH_CONNECT,Manifest.permission.BLUETOOTH_SCAN};
        return new String[]{Manifest.permission.ACCESS_FINE_LOCATION};
    }
    boolean granted(){
        for(String p:perms())if(checkSelfPermission(p)!=PackageManager.PERMISSION_GRANTED)return false;
        return true;
    }
    int dp(float v){return Math.round(getResources().getDisplayMetrics().density*v);}
    GradientDrawable fill(int c,int rad){
        GradientDrawable d=new GradientDrawable();d.setColor(c);d.setCornerRadius(dp(rad));return d;
    }
    void button(TextView t,String text,int bg,int fg){
        String tag=text+":"+bg+":"+fg;
        if(tag.equals(t.getTag()))return;
        t.setTag(tag);t.setText(text);t.setTextColor(fg);
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x30000000),fill(bg,16),null));
    }
    TextView text(String s,int size,int color,boolean bold){
        TextView v=new TextView(this);v.setText(s);v.setTextSize(size);v.setTextColor(color);
        v.setGravity(Gravity.CENTER_VERTICAL);v.setIncludeFontPadding(false);
        if(bold)v.setTypeface(Typeface.create("sans-serif-medium",Typeface.BOLD));
        return v;
    }
    TextView action(String s){
        TextView v=text(s,15,WHITE,true);v.setGravity(Gravity.CENTER);v.setClickable(true);v.setFocusable(true);
        v.setPadding(dp(8),0,dp(8),0);
        v.setAccessibilityDelegate(new View.AccessibilityDelegate(){
            @Override public void onInitializeAccessibilityNodeInfo(View host,android.view.accessibility.AccessibilityNodeInfo info){
                super.onInitializeAccessibilityNodeInfo(host,info);info.setClassName("android.widget.Button");
            }
        });
        return v;
    }
    LinearLayout row(){LinearLayout r=new LinearLayout(this);r.setGravity(Gravity.CENTER_VERTICAL);return r;}
    LinearLayout column(){LinearLayout r=row();r.setOrientation(LinearLayout.VERTICAL);return r;}
    LinearLayout.LayoutParams lp(int w,int h,float weight){
        return new LinearLayout.LayoutParams(w>0?dp(w):w,h>0?dp(h):h,weight);
    }
    void gap(LinearLayout r,int height){r.addView(new Space(this),lp(1,height,0));}
    @Override public void onCreate(Bundle b){
        super.onCreate(b);link=new CarLink(this,this);
        boolean compact=getResources().getConfiguration().screenHeightDp<690;
        LinearLayout page=column(); page.setBackgroundColor(BG);
        FrameLayout host=new FrameLayout(this); host.setBackgroundColor(BG);
        int width=Math.min(getResources().getDisplayMetrics().widthPixels,dp(510));
        host.addView(page,new FrameLayout.LayoutParams(width,-1,Gravity.CENTER_HORIZONTAL));
        if(Build.VERSION.SDK_INT>=30)getWindow().setDecorFitsSystemWindows(false);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        page.setOnApplyWindowInsetsListener((v,insets)->{
            int top=Build.VERSION.SDK_INT>=30?insets.getSystemWindowInsetTop():0;
            int bot=Build.VERSION.SDK_INT>=30?insets.getSystemWindowInsetBottom():0;
            v.setPadding(dp(20),top+dp(compact?6:16),dp(20),bot+dp(compact?10:20));return insets;
        });
        LinearLayout head=row();
        ImageView logo=new ImageView(this);logo.setImageResource(R.drawable.robot);
        head.addView(logo,lp(40,40,0));
        TextView title=text("小墨测试",23,INK,true);title.setPadding(dp(12),0,0,0);
        head.addView(title,lp(0,-1,1));
        state=text("未连接",13,GRAY,true);state.setGravity(Gravity.CENTER);
        state.setPadding(dp(13),0,dp(13),0);head.addView(state,lp(-2,32,0));
        page.addView(head,lp(-1,46,0)); gap(page,compact?4:10);
        LinearLayout card=row();card.setPadding(dp(14),dp(10),dp(12),dp(10));card.setBackground(fill(WHITE,22));
        ImageView bluetooth=new ImageView(this);bluetooth.setImageResource(R.drawable.bluetooth);
        bluetooth.setPadding(dp(7),dp(7),dp(7),dp(7));bluetooth.setBackground(fill(AQUA,14));
        card.addView(bluetooth,lp(40,40,0));
        LinearLayout desc=column();desc.setGravity(Gravity.CENTER_VERTICAL);desc.setPadding(dp(10),0,dp(5),0);
        TextView label=text("蓝牙设备",12,GRAY,false);desc.addView(label,lp(-1,21,0));
        name=text("选择小车",16,INK,true);name.setSingleLine(true);name.setAutoSizeTextTypeUniformWithConfiguration(10,16,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        desc.addView(name,lp(-1,26,0));card.addView(desc,lp(0,-1,1));
        connect=action("连接"); connect.setOnClickListener(v->{if(link.active())link.close();else search();});
        card.addView(connect,lp(74,48,0)); page.addView(card,lp(-1,compact?62:72,0));
        gap(page,compact?6:12);
        int height=getResources().getConfiguration().screenHeightDp;
        scope=new SensorPanel(this,compact);
        page.addView(scope,lp(-1,compact?150:Math.min(240,Math.max(172,height-589)),0));
        LinearLayout lab=row();lab.addView(text("方向控制",18,INK,true),lp(0,-1,1));
        map=text("",13,GREEN,false);map.setGravity(Gravity.CENTER_VERTICAL|Gravity.END);map.setPadding(dp(8),0,0,0);
        map.setOnClickListener(v->{if(link.canEnable())wheels();});lab.addView(map,lp(-2,-1,0));
        page.addView(lab,lp(-1,compact?32:40,0));
        pad=new Pad();page.addView(pad,lp(-1,0,1));
        hint=text("",14,GRAY,false);hint.setGravity(Gravity.CENTER);hint.setMaxLines(2);
        page.addView(hint,lp(-1,compact?40:52,0));
        arm=action("");arm.setTextSize(17);
        arm.setOnTouchListener((v,event)->{
            int a=event.getActionMasked();
            if(a==MotionEvent.ACTION_DOWN){
                locking=link.online() && (link.drive.armed || !link.drive.locked || link.drive.pending || link.drive.recovering || link.setting());
                if(locking){link.lock("已请求急停，请等待小车确认");v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);}
            }
            if(!locking)return false;
            if(a==MotionEvent.ACTION_UP || a==MotionEvent.ACTION_CANCEL)locking=false;
            return true;
        });
        arm.setOnClickListener(v->{
            if(!link.online())return;
            if(link.drive.armed || !link.drive.locked || link.drive.pending || link.drive.recovering || link.setting())link.lock("急停已请求");
            else if(visible && hasWindowFocus()){
                if(link.canEnable() && !link.drive.mapped)wheels();
                else link.recover();
            }
        });
        page.addView(arm,lp(-1,compact?48:56,0));
        setContentView(host);render();
    }
    void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
    @Override public void render(){
        if(pad==null || isDestroyed())return;
        boolean on=link.online(),busy=link.active()&&!on,can=link.canHold();
        scope.update(link);
        Drive d=link.drive;
        button(connect,on?"断开":busy?"取消":"连接",on||busy?BG:GREEN,on||busy?INK:WHITE);
        String device=link.active()?link.deviceName:"选择小车";
        if(!device.contentEquals(name.getText()))name.setText(device);
        String chip=can?"●  可遥控":on?(d.recovering||d.pending?"●  恢复中":d.dual&&!d.channels?"●  已隔离":d.locked?"●  已锁定":"●  已连接"):busy?"●  连接中":"●  未连接";
        if(!chip.contentEquals(state.getText())){
            state.setText(chip);state.setTextColor(can?GREEN:on?0xff925900:GRAY);
            state.setBackground(fill(can?AQUA:on?0xffffecd0:0xffe0e8ef,18));
        }
        map.setEnabled(link.canEnable());
        map.setText(link.canEnable()?(d.mapped?"左右轮方向  ›":"确认左右轮  ›"):"");
        pad.update(can && (d.held!=0 || d.idle),on);
        String desc=link.active()?link.hint():("请先连接小车".equals(link.status)?"按住方向键行驶，松开即停车":link.status);
        if(!desc.contentEquals(hint.getText()))hint.setText(desc);
        boolean urgent=on && (d.armed || d.pending || d.recovering || !d.locked || link.setting());
        boolean recover=link.canRecover();
        arm.setEnabled(urgent || recover);
        if(urgent)button(arm,link.setting()?"取消设置并锁定":d.pending||d.recovering?"取消恢复并锁定":"急停并锁定",RED,WHITE);
        else if(recover)button(arm,link.canEnable()&&!d.mapped?"确认左右轮方向":"恢复遥控",GREEN,WHITE);
        else button(arm,on?"等待小车就绪":busy?"正在连接小车":"连接后启用遥控",0xffdce5eb,0xff617589);
        pad.setKeepScreenOn(can || d.recovering || d.pending);
    }
    private void search(){
        if(!granted()){requestPermissions(perms(),10);return;}
        if(link.radio==null){toast("手机不支持低功耗蓝牙");return;}
        try{
            if(!link.radio.isEnabled()){startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE),11);return;}
        }catch(RuntimeException e){toast("请先在系统设置中开启蓝牙");return;}
        list=column();list.setPadding(dp(18),dp(8),dp(18),dp(8));
        list.setGravity(Gravity.TOP);
        scanHelp=text("正在搜索附近的小车…",14,GRAY,false);
        scanHelp.setPadding(dp(4),dp(8),dp(4),dp(12));list.addView(scanHelp,lp(-1,-2,0));
        ScrollView scroll=new ScrollView(this);scroll.addView(list);options.clear();
        chooser=new AlertDialog.Builder(this).setTitle("连接小车").setView(scroll)
             .setNegativeButton("取消",null).setNeutralButton("重新扫描",null).create();
        chooser.setOnDismissListener(v->link.stopScan());chooser.show();
        chooser.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{
            list.removeViews(1,list.getChildCount()-1);options.clear();
            scanHelp.setText("正在重新扫描…");link.scan();
        });
        link.scan();
    }
    @Override public void found(BluetoothDevice device,String label,int rssi){
        if(chooser==null || !chooser.isShowing())return;
        String address=device.getAddress();
        TextView entry=options.get(address);
        if(entry==null){
            entry=action(label);entry.setGravity(Gravity.CENTER_VERTICAL);
            entry.setBackground(fill(AQUA,12));entry.setTextColor(INK);
            entry.setPadding(dp(12),0,dp(8),0);entry.setTextSize(14);
            LinearLayout.LayoutParams p=lp(-1,60,0);p.bottomMargin=dp(8);list.addView(entry,p);
            options.put(address,entry);
            entry.setOnClickListener(v->{chooser.dismiss();link.connect(device,label);});
            scanHelp.setText("D802 配对码 0000，要求六位时输入 000000。");
        }
        entry.setText(label+"   "+rssi+" dBm");
    }
    @Override public void scanEnded(String s){
        if(scanHelp!=null && chooser!=null && chooser.isShowing()){
            scanHelp.setText(options.isEmpty()?s+"。请确认小车已通电，且未被其他应用连接。":"请选择要遥控的小车。");
        }
    }
    private void wheels(){
        if(!link.canEnable())return;
        LinearLayout box=column(); box.setPadding(dp(24),dp(8),dp(24),0);
        box.addView(text("左轮接 M1，右轮接 M2。请架空车轮核对方向。反向时勾选对应车轮，保存后小车仍保持锁定。",15,GRAY,false),lp(-1,-2,0));
        CheckBox l=new CheckBox(this),r=new CheckBox(this);
        l.setText("左轮 M1 反向");r.setText("右轮 M2 反向");
        l.setChecked(link.wheelLeft<0);r.setChecked(link.wheelRight<0);
        box.addView(l,lp(-1,48,0));box.addView(r,lp(-1,48,0));
        new AlertDialog.Builder(this).setTitle("确认左右轮方向").setView(box)
          .setNegativeButton("取消",null).setPositiveButton("保存到小车",(v,w)->{
            if(link.canEnable())link.setWheels(l.isChecked()?-1:1,r.isChecked()?-2:2);
          }).show();
    }
    @Override public void onRequestPermissionsResult(int code,String[] p,int[] results){
        super.onRequestPermissionsResult(code,p,results);
        if(code==10){if(granted())search();else toast("请允许附近设备权限后重试");}
    }
    @Override protected void onActivityResult(int req,int code,Intent data){
        super.onActivityResult(req,code,data);
        if(req==11 && code==RESULT_OK)search();
    }
    @Override protected void onResume(){super.onResume();visible=true;}
    @Override protected void onPause(){visible=false;pad.cancel();link.pauseConnect();link.background();super.onPause();}
    @Override public void onWindowFocusChanged(boolean focus){
        super.onWindowFocusChanged(focus);
        if(!focus && pad!=null){pad.cancel();link.background();}
    }
    @Override protected void onStop(){
        if(chooser!=null && chooser.isShowing())chooser.dismiss();
        link.stopScan();
        if(link.online())link.close();
        super.onStop();
    }
    @Override protected void onDestroy(){link.destroy();super.onDestroy();}
    final class Pad extends View {
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF[] keys={new RectF(),new RectF(),new RectF(),new RectF(),new RectF(),new RectF()};
        final String[] captions={"","前进","后退","左转","右转","停车"};
        final int[] angles={0,0,180,-90,90};
        int finger=-1,down;
        boolean allowed,connected;
        float side,cx,cy;
        Pad(){super(MainActivity.this);setContentDescription("方向控制，按住行驶，松开停车");setClickable(true);}
        void update(boolean ready,boolean on){
            if(allowed!=ready || connected!=on){allowed=ready;connected=on;if(!ready)down=0;invalidate();}
        }
        @Override protected void onSizeChanged(int w,int h,int ow,int oh){
            cx=w/2f;cy=h/2f; side=Math.min(w,h)*.294f;
            float step=side*1.12f;
            for(int i=1;i<=5;i++){
                float x=cx+(i==3?-step:i==4?step:0),y=cy+(i==1?-step:i==2?step:0);
                keys[i].set(x-side/2,y-side/2,x+side/2,y+side/2);
            }
        }
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(dp(1));p.setColor(0xffdce6ed);
            c.drawCircle(cx,cy,1.43f*side,p);
            p.setStrokeWidth(dp(2));p.setStrokeCap(Paint.Cap.ROUND);
            for(int a=0;a<360;a+=10){
                if(Math.min(a%90,90-a%90)<27)continue;
                c.save();c.rotate(a,cx,cy);
                c.drawLine(cx,cy-side*1.32f,cx,cy-side*1.36f,p);c.restore();
            }
            for(int k=1;k<=5;k++){
                float s=side,r=k==5?.5f*s:.26f*s;
                boolean press=k==down;
                c.save();c.translate(keys[k].centerX(),keys[k].centerY()+(press?dp(3):0));
                p.setStyle(Paint.Style.FILL);
                p.setColor(k==5?(connected?0xffa92939:0xffdfbfc6):allowed?0xff0a2035:0xffc9d6e1);
                float extra=press?0:dp(4);
                c.drawRoundRect(-s/2,-s/2+extra,s/2,s/2+extra,r,r,p);
                p.setColor(k==5?(press?0xffa32937:connected?RED:0xfffae5e9):
                        press?GREEN:allowed?0xff1c3851:WHITE);
                c.drawRoundRect(-s/2,-s/2,s/2,s/2,r,r,p);
                p.setColor(k==5?(connected?WHITE:0xffb75260):(allowed?WHITE:0xff697f92));
                if(k==5)c.drawRoundRect(-.112f*s,-.285f*s,.112f*s,-.061f*s,.035f*s,.035f*s,p);
                else{
                    c.save();c.translate(0,-.16f*s);c.rotate(angles[k]);
                    p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(.047f*s);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
                    Path path=new Path();path.moveTo(-.126f*s,0);path.lineTo(0,-.128f*s);path.lineTo(.126f*s,0);
                    path.moveTo(0,-.128f*s);path.lineTo(0,.145f*s);c.drawPath(path,p);c.restore();
                }
                p.setStyle(Paint.Style.FILL);p.setTextSize(Math.min(dp(18),.185f*s));p.setTypeface(Typeface.DEFAULT_BOLD);
                p.setTextAlign(Paint.Align.CENTER);c.drawText(captions[k],0,s*.267f,p);
                c.restore();
            }
        }
        void cancel(){finger=-1;down=0;link.release();invalidate();}
        private int hit(float x,float y){
            for(int i=1;i<=5;i++)if(keys[i].contains(x,y))return i;
            return 0;
        }
        @Override public boolean onTouchEvent(MotionEvent e){
            int kind=e.getActionMasked();
            if(kind==MotionEvent.ACTION_POINTER_DOWN){
                int n=e.getActionIndex();cancel();
                if(connected && hit(e.getX(n),e.getY(n))==Drive.HALT)link.lock("已请求急停");
                return true;
            }
            if(kind==MotionEvent.ACTION_DOWN){
                int k=hit(e.getX(),e.getY());
                if(k==0 || !visible || !hasWindowFocus())return true;
                if(k==Drive.HALT && connected){
                    if(link.drive.pending || link.drive.recovering || link.setting())link.lock("已锁定");
                    else link.stopNow();
                }else if(!allowed || k==Drive.HALT || !link.press(k))return true;
                finger=e.getPointerId(0);down=k;
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);invalidate();
            }else if(kind==MotionEvent.ACTION_MOVE){
                int i=e.findPointerIndex(finger);
                if(i<0 || down==0 || !keys[down].contains(e.getX(i),e.getY(i)))cancel();
            }else if(kind==MotionEvent.ACTION_UP || kind==MotionEvent.ACTION_CANCEL ||
                    kind==MotionEvent.ACTION_OUTSIDE || kind==MotionEvent.ACTION_POINTER_UP)cancel();
            return true;
        }
    }
}
