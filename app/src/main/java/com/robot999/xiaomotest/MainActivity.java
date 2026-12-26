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
import android.location.LocationManager;
import android.os.*;
import android.provider.Settings;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.*;
import android.widget.*;
import java.util.*;

@SuppressWarnings("deprecation")
@SuppressLint({"MissingPermission","ClickableViewAccessibility","SetTextI18n"})
public final class MainActivity extends Activity implements CarLink.View {
    static final int BG=0xfff1f5f8, INK=0xff112a40, GRAY=0xff587086, GREEN=0xff00776c,
            AQUA=0xffd8f5ee, RED=0xffcf3846, WHITE=Color.WHITE;
    CarLink link;
    TextView name,state,hint,connect,arm,map,scanHelp,pairHelp,mode,power,armBtn,heading;
    LinearLayout list;
    AlertDialog chooser;
    final Map<String,TextView> options=new LinkedHashMap<>();
    Pad pad;
    ArmPad armPad;
    Speaker speaker;
    Spinner talkBox;
    TextView talkBtn;
    boolean armMode;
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
    private CharSequence appHeading(){
        PackageManager pm=getPackageManager();
        String label=getApplicationInfo().loadLabel(pm).toString();
        try{
            String version=pm.getPackageInfo(getPackageName(),0).versionName;
            if(version==null || version.isEmpty())return label;
            SpannableString title=new SpannableString(label+"  v"+version);
            int at=label.length(),end=title.length();
            title.setSpan(new RelativeSizeSpan(.61f),at,end,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            title.setSpan(new ForegroundColorSpan(GRAY),at,end,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            return title;
        }catch(PackageManager.NameNotFoundException missing){return label;}
    }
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
        TextView title=text("",23,INK,true);
        title.setText(appHeading());title.setPadding(dp(12),0,dp(6),0);title.setMaxLines(1);
        title.setAutoSizeTextTypeUniformWithConfiguration(12,23,1,android.util.TypedValue.COMPLEX_UNIT_SP);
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
        gap(page,compact?4:8);
        LinearLayout tools=row();
        tools.addView(tool("运行历史",R.drawable.history,v->{
            if(canInspect())RunHistory.show(this);
        }),lp(0,-1,1));
        tools.addView(new Space(this),lp(10,1,0));
        tools.addView(tool("蓝牙信道分析",R.drawable.signal,v->{
            if(canInspect())link.ble.show(this);
        }),lp(0,-1,1));
        page.addView(tools,lp(-1,compact?40:46,0));
        gap(page,compact?4:10);
        int height=getResources().getConfiguration().screenHeightDp;
        scope=new SensorPanel(this,compact);
        int chartHeight=compact?144:Math.min(224,Math.max(162,height-640));
        page.addView(scope,lp(-1,chartHeight,0));
        pairHelp=text("",15,INK,false);
        pairHelp.setPadding(dp(16),dp(8),dp(16),dp(8));
        pairHelp.setBackground(fill(AQUA,16));pairHelp.setVisibility(View.GONE);
        page.addView(pairHelp,lp(-1,chartHeight,0));
        LinearLayout lab=row();
        heading=text("方向控制",17,INK,true);
        heading.setSingleLine();heading.setAutoSizeTextTypeUniformWithConfiguration(11,17,1,2);
        lab.addView(heading,lp(0,-1,1));
        mode=action("");mode.setSingleLine();mode.setPadding(dp(4),0,dp(4),0);
        mode.setAutoSizeTextTypeUniformWithConfiguration(10,14,1,2);
        mode.setOnClickListener(v->chooseMode());
        lab.addView(mode,lp(0,compact?28:32,1.26f));
        power=action("");power.setSingleLine();power.setPadding(dp(3),0,dp(3),0);
        power.setAutoSizeTextTypeUniformWithConfiguration(10,14,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        power.setOnClickListener(v->chooseForward());
        LinearLayout.LayoutParams powerSize=lp(0,compact?28:32,1.58f);powerSize.setMarginStart(dp(5));
        lab.addView(power,powerSize);
        armBtn=action("");armBtn.setSingleLine();armBtn.setPadding(dp(3),0,dp(3),0);
        armBtn.setAutoSizeTextTypeUniformWithConfiguration(10,14,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        armBtn.setOnClickListener(v->toggleArm());
        LinearLayout.LayoutParams armSize=lp(0,compact?28:32,1.5f);armSize.setMarginStart(dp(5));
        lab.addView(armBtn,armSize);
        map=text("",13,GREEN,false);map.setGravity(Gravity.CENTER_VERTICAL|Gravity.END);map.setSingleLine();
        map.setAutoSizeTextTypeUniformWithConfiguration(10,13,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        map.setOnClickListener(v->{if(link.canEnable())wheels();});lab.addView(map,lp(0,-1,1f));
        page.addView(lab,lp(-1,compact?32:40,0));
        speaker=new Speaker(this,this::toast);
        LinearLayout talk=row();
        TextView talkLabel=text("说话",16,INK,true);
        talk.addView(talkLabel,lp(46,-1,0));
        talkBox=new Spinner(this,Spinner.MODE_DROPDOWN);
        talkBox.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_spinner_item,SpeechPhrases.TEXT){
            @Override public View getView(int position,View convert,ViewGroup parent){
                TextView v=(TextView)super.getView(position,convert,parent);
                v.setTextColor(INK);v.setTextSize(15);v.setSingleLine();return v;
            }
            @Override public View getDropDownView(int position,View convert,ViewGroup parent){
                TextView v=(TextView)super.getDropDownView(position,convert,parent);
                v.setTextColor(INK);v.setTextSize(16);v.setPadding(dp(14),dp(12),dp(14),dp(12));return v;
            }
        });
        talkBox.setBackground(fill(WHITE,12));
        talkBox.setContentDescription("选择要说的话");
        talk.addView(talkBox,lp(0,compact?36:40,1));
        talkBtn=action("");button(talkBtn,"▶ 播放",GREEN,WHITE);
        talkBtn.setContentDescription("播放所选语句");
        talkBtn.setOnClickListener(v->speaker.say(talkBox.getSelectedItemPosition()));
        LinearLayout.LayoutParams talkSize=lp(84,compact?36:40,0);talkSize.setMarginStart(dp(8));
        talk.addView(talkBtn,talkSize);
        page.addView(talk,lp(-1,compact?40:46,0));
        pad=new Pad();page.addView(pad,lp(-1,0,1));
        armPad=new ArmPad();armPad.setVisibility(View.GONE);page.addView(armPad,lp(-1,0,1));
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
    private void toggleArm(){
        if(!link.isSix() || link.jog.held() || link.drive.held!=0)return;
        pad.cancel();armPad.cancel();
        armMode=!armMode;render();
    }
    private void chooseMode(){
        if(!link.isD802())return;
        if(!link.canEnable()){toast("请先停车并锁定，确认双轮空闲后切换");return;}
        final Drive owner=link.drive;
        LinearLayout body=column();body.setPadding(dp(22),dp(8),dp(22),dp(8));
        RadioGroup modes=new RadioGroup(this);modes.setOrientation(RadioGroup.VERTICAL);
        RadioButton hold=new RadioButton(this),timed=new RadioButton(this);
        hold.setText("长按续发 · 按住持续行驶");
        timed.setText("限时点动 · 到时自动停车");
        for(RadioButton option:new RadioButton[]{hold,timed}){
            option.setId(View.generateViewId());option.setMinHeight(dp(48));
            option.setTextColor(INK);option.setTextSize(16);
            modes.addView(option,new RadioGroup.LayoutParams(-1,-2));
        }
        modes.check(owner.single()?timed.getId():hold.getId());
        body.addView(modes,lp(-1,-2,0));
        SeekBar time=new SeekBar(this);
        time.setMin(Drive.TAP_MS);time.setMax(Drive.MAX_TAP_MS);time.setKeyProgressIncrement(1);
        time.setProgress(owner.tapMs());time.setContentDescription("点动时长，单位毫秒");
        LinearLayout adjust=row();
        TextView shorter=action(""),longer=action(""),value=text("",22,GREEN,true);
        button(shorter,"−1",BG,INK);button(longer,"+1",BG,INK);
        shorter.setContentDescription("减少一毫秒");longer.setContentDescription("增加一毫秒");
        value.setGravity(Gravity.CENTER);value.setSingleLine();
        value.setAutoSizeTextTypeUniformWithConfiguration(14,22,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        adjust.addView(shorter,lp(48,48,0));adjust.addView(value,lp(0,48,1));adjust.addView(longer,lp(48,48,0));
        body.addView(adjust,lp(-1,-2,0));body.addView(time,lp(-1,48,0));
        value.setText(time.getProgress()+" ms");
        time.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            @Override public void onProgressChanged(SeekBar bar,int ms,boolean user){
                value.setText(ms+" ms");modes.check(timed.getId());
            }
            @Override public void onStartTrackingTouch(SeekBar bar){modes.check(timed.getId());}
            @Override public void onStopTrackingTouch(SeekBar bar){}
        });
        shorter.setOnClickListener(v->{modes.check(timed.getId());time.setProgress(time.getProgress()-1);});
        longer.setOnClickListener(v->{modes.check(timed.getId());time.setProgress(time.getProgress()+1);});
        LinearLayout presets=row();
        for(int ms:new int[]{Drive.TAP_MS,300,600,Drive.MAX_TAP_MS}){
            TextView preset=action("");button(preset,String.valueOf(ms),AQUA,GREEN);
            preset.setContentDescription("点动 "+ms+" 毫秒");preset.setSingleLine();
            preset.setAutoSizeTextTypeUniformWithConfiguration(11,15,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            preset.setOnClickListener(v->{modes.check(timed.getId());time.setProgress(ms);});
            if(presets.getChildCount()>0)presets.addView(new Space(this),lp(5,1,0));
            presets.addView(preset,lp(0,48,1));
        }
        body.addView(presets,lp(-1,-2,0));gap(body,12);
        body.addView(text("点动时长 "+Drive.TAP_MS+"～"+Drive.MAX_TAP_MS+" ms，从按下开始计时。到时、松手或滑出按键立即请求停车。两种模式共用前进档位。",15,GRAY,false),lp(-1,-2,0));
        gap(body,8);
        body.addView(text("若出现采样触底或起步失稳，请先排除故障。",15,RED,true),lp(-1,-2,0));
        ScrollView scroll=new ScrollView(this);scroll.addView(body,new ScrollView.LayoutParams(-1,-2));
        new AlertDialog.Builder(this).setTitle("方向模式与点动时长").setView(scroll)
            .setNegativeButton("取消",null)
            .setPositiveButton("确认",(dialog,w)->{
                boolean single=modes.getCheckedRadioButtonId()==timed.getId();
                int ms=time.getProgress();
                if(owner!=link.drive || !link.changeMode(single,ms))toast("连接或车板状态已变化，未修改模式");
                else toast(single?"限时点动 "+ms+" ms，松手提前停车":"已选择长按续发，松手停车");
            }).show();
    }
    private void chooseForward(){
        if(!link.isD802())return;
        final Drive owner=link.drive;
        if(!owner.forwardSupported()){toast("当前仅支持原档，请升级 D802 固件后再调节前进力度");return;}
        if(!link.canEnable()){toast("请先停车并锁定，确认双轮空闲后再选前进力度");return;}
        if(!link.powerFits() && owner.forwardLevel()==1){toast("当前蓝牙包过小，仅可使用 1 档");return;}
        LinearLayout body=column();body.setPadding(dp(22),dp(10),dp(22),dp(6));
        body.addView(text("两种模式共用此档位，仅影响前进。连接后默认 5 档（100%），可随时切回 1～5 档。",15,GRAY,false),lp(-1,-2,0));
        RadioGroup levels=new RadioGroup(this);levels.setOrientation(RadioGroup.VERTICAL);
        final int shownMax=owner.forwardLimit(),shownCap=owner.forwardCeiling(5);
        for(int i=1;i<=shownMax;i++){
            RadioButton option=new RadioButton(this);option.setId(i);
            option.setText(i+" 档     PWM 上限 "+owner.forwardCeiling(i)+"%"+(i==1?"   ·   原档":""));
            option.setTextColor(INK);option.setTextSize(16);option.setMinHeight(dp(48));
            option.setEnabled(i==1 || link.powerFits());
            levels.addView(option,new RadioGroup.LayoutParams(-1,-2));
        }
        levels.check(owner.forwardLevel());body.addView(levels,lp(-1,-2,0));
        if(shownMax==3)
            body.addView(text("当前固件支持 1～3 档。升级至 ble.13 后可选 4、5 档。",15,GRAY,false),lp(-1,-2,0));
        else if(shownMax==4)
            body.addView(text("未收到有效的 5 档上限，暂时只能选择 1～4 档。",15,GRAY,false),lp(-1,-2,0));
        body.addView(text("若电机只响不转，请立即松手，断电检查卡滞和供电。不要连续加档。",15,RED,true),lp(-1,-2,0));
        ScrollView scroll=new ScrollView(this);
        scroll.addView(body,new ScrollView.LayoutParams(-1,-2));
        new AlertDialog.Builder(this).setTitle("前进力度").setView(scroll)
            .setNegativeButton("取消",null)
            .setPositiveButton("确认",(dialog,w)->{
                int level=levels.getCheckedRadioButtonId();
                if(owner!=link.drive || shownMax!=owner.forwardLimit() ||
                    (level==5 && shownCap!=owner.forwardCeiling(5)) || !link.changeForward(level))
                    toast("连接或车板状态已变化，未切换档位");
                else toast("前进 "+level+" 档 · PWM 上限 "+owner.forwardCeiling(level)+"%");
            }).show();
    }
    private TextView tool(String title,int icon,View.OnClickListener click){
        TextView v=action(title);
        button(v,title,WHITE,INK);
        v.setPadding(dp(12),0,dp(10),0);
        v.setCompoundDrawablesRelativeWithIntrinsicBounds(icon,0,0,0);
        v.setCompoundDrawablePadding(dp(4));
        v.setSingleLine();
        v.setAutoSizeTextTypeUniformWithConfiguration(11,15,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        v.setOnClickListener(click);
        return v;
    }
    private boolean canInspect(){
        if(!link.active())return true;
        Drive d=link.drive;
        if(!link.online()){toast("请等待连接操作完成");return false;}
        if(d.armed || !d.locked || d.pending || d.recovering || link.setting() || d.held!=0){
            toast("请先停车并锁定急停，再打开诊断");return false;
        }
        return true;
    }
    @Override public boolean foreground(){return visible && hasWindowFocus();}
    @Override public void render(){
        if(pad==null || isDestroyed())return;
        boolean on=link.online(),busy=link.active()&&!on,can=link.canHold();
        boolean pairing=link.pairingNow();
        scope.setVisibility(pairing?View.GONE:View.VISIBLE);
        pairHelp.setVisibility(pairing?View.VISIBLE:View.GONE);
        if(pairing)pairHelp.setText("请在系统提示中点「配对」\n没有弹窗时，从屏幕顶部下拉，点「蓝牙配对请求」。\n"+
            "配对码请输入 000000（六个 0），请勿只输四位。"+
            "配对后返回小墨，自动继续连接。");
        scope.update(link);
        Drive d=link.drive;
        button(connect,on?"断开":busy?"取消":"连接",on||busy?BG:GREEN,on||busy?INK:WHITE);
        String device=link.active()?link.deviceName:"选择小车";
        if(!device.contentEquals(name.getText()))name.setText(device);
        String chip=can?(d.stopping()?"●  停车中":"●  可遥控"):on?(d.recovering||d.pending?"●  恢复中":d.dual&&!d.channels?"●  已隔离":d.locked?"●  已锁定":"●  已连接"):pairing?"●  待配对":busy?"●  连接中":"●  未连接";
        if(!chip.contentEquals(state.getText())){
            state.setText(chip);state.setTextColor(can?GREEN:on?0xff925900:GRAY);
            state.setBackground(fill(can?AQUA:on?0xffffecd0:0xffe0e8ef,18));
        }
        map.setEnabled(link.canEnable());
        map.setVisibility(link.canEnable()?View.VISIBLE:View.GONE);
        map.setText(d.mapped?"轮向  ›":"确认轮向");
        map.setContentDescription(d.mapped?"左右轮方向":"确认左右轮方向");
        mode.setVisibility(link.isD802()?View.VISIBLE:View.GONE);
        power.setVisibility(link.isD802()?View.VISIBLE:View.GONE);
        if(link.isD802()){
            boolean enhanced=d.forwardLevel()>1;
            String caption=d.forwardSupported()?"前进 "+d.forwardLevel()+"档 "+d.forwardCeiling(d.forwardLevel())+"%":"前进力度 1档";
            button(power,caption,enhanced?0xffffecd0:AQUA,enhanced?0xff925900:GREEN);
            button(mode,d.single()?"点动 "+d.tapMs()+" ms":"长按续发 ▾",d.single()?AQUA:0xffffecd0,d.single()?GREEN:0xff925900);
            String modeHelp="设置方向模式与点动时长，当前"+(d.single()?"点动 "+d.tapMs()+" 毫秒":"长按续发");
            if(!modeHelp.equals(mode.getContentDescription()))mode.setContentDescription(modeHelp);
        }
        String padHelp=d.single()?"方向控制，按住点动最多 "+d.tapMs()+" 毫秒，松开提前停车":"方向控制，长按续发，松开停车";
        if(!padHelp.contentEquals(pad.getContentDescription()))pad.setContentDescription(padHelp);
        pad.update(can && (d.held!=0 || d.acceptsPress()),on);
        boolean six=link.isSix();
        if(!six)armMode=false;
        armBtn.setVisibility(six?View.VISIBLE:View.GONE);
        button(armBtn,armMode?"返回底盘":"机械臂 ›",armMode?AQUA:0xffffecd0,armMode?GREEN:0xff925900);
        armBtn.setContentDescription(armMode?"返回底盘方向控制":"打开机械臂控制");
        String headText=armMode?"机械臂控制":"方向控制";
        if(!headText.contentEquals(heading.getText()))heading.setText(headText);
        pad.setVisibility(armMode?View.GONE:View.VISIBLE);
        armPad.setVisibility(armMode?View.VISIBLE:View.GONE);
        if(armMode)armPad.update(can && six && (link.jog.held() || link.armReady()),six);
        String desc=link.active()?link.hint():("请先连接小车".equals(link.status)?"按住方向键行驶，松开即停车":link.status);
        if(!desc.contentEquals(hint.getText()))hint.setText(desc);
        boolean urgent=on && (d.armed || d.pending || d.recovering || !d.locked || link.setting());
        boolean recover=link.canRecover();
        arm.setEnabled(urgent || recover);
        if(urgent)button(arm,link.setting()?"取消设置并锁定":d.pending||d.recovering?"取消恢复并锁定":"急停并锁定",RED,WHITE);
        else if(recover)button(arm,link.canEnable()&&!d.mapped?"确认左右轮方向":"恢复遥控",GREEN,WHITE);
        else button(arm,on?"等待小车就绪":busy?"正在连接小车":"连接后启用遥控",0xffdce5eb,0xff617589);
        pad.setKeepScreenOn(can || d.recovering || d.pending || pairing);
    }
    private boolean locationOff(){
        if(Build.VERSION.SDK_INT>=31)return false;
        try{
            if(Build.VERSION.SDK_INT>=28){
                LocationManager manager=getSystemService(LocationManager.class);
                return manager!=null && !manager.isLocationEnabled();
            }
            return Settings.Secure.getInt(getContentResolver(),Settings.Secure.LOCATION_MODE,-1)==Settings.Secure.LOCATION_MODE_OFF;
        }catch(RuntimeException ignored){return false;}
    }
    private void search(){
        if(!granted()){requestPermissions(perms(),10);return;}
        if(link.radio==null){link.scanIssue("手机不支持低功耗蓝牙");toast("手机不支持低功耗蓝牙");return;}
        try{
            if(!link.radio.isEnabled()){startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE),11);return;}
        }catch(RuntimeException e){link.scanIssue("蓝牙未开启或权限受限");toast("请先在系统设置中开启蓝牙");return;}
        if(locationOff()){
            new AlertDialog.Builder(this).setTitle("手机定位已关闭")
                .setMessage("Android 8–11 关闭系统定位时，可能收不到蓝牙扫描结果。小墨只扫描附近蓝牙设备。")
                .setPositiveButton("打开设置",(d,w)->{
                    try{startActivityForResult(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS),12);}
                    catch(RuntimeException e){toast("请在系统设置中开启定位后重试");}
                }).setNeutralButton("继续扫描",(d,w)->choose()).setNegativeButton("取消",null).show();
            return;
        }
        choose();
    }
    private void choose(){
        list=column();list.setPadding(dp(18),dp(8),dp(18),dp(8));
        list.setGravity(Gravity.TOP);
        scanHelp=text("正在搜索附近的小车…",14,GRAY,false);
        scanHelp.setPadding(dp(4),dp(8),dp(4),dp(12));list.addView(scanHelp,lp(-1,-2,0));
        ScrollView scroll=new ScrollView(this);scroll.addView(list);options.clear();
        chooser=new AlertDialog.Builder(this).setTitle("连接小车").setView(scroll)
             .setNegativeButton("取消",null).setNeutralButton("重新扫描",null).create();
        chooser.setOnDismissListener(v->link.stopScan());chooser.show();
        chooser.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{
            if(link.scanning()){scanHelp.setText("仍在搜索，请稍候…");return;}
            list.removeViews(1,list.getChildCount()-1);options.clear();
            scanHelp.setText("正在重新扫描…");link.scan();
        });
        link.scan();
    }
    @Override public void found(BluetoothDevice device,String label,int rssi){
        if(chooser==null || !chooser.isShowing())return;
        String address=device.getAddress();
        if(label==null){
            TextView old=options.remove(address);
            if(old!=null)list.removeView(old);
            return;
        }
        link.ble.scan(address,rssi);
        TextView entry=options.get(address);
        if(entry==null){
            entry=action(label);entry.setGravity(Gravity.CENTER_VERTICAL);
            entry.setBackground(fill(AQUA,12));entry.setTextColor(INK);
            entry.setPadding(dp(12),0,dp(8),0);entry.setTextSize(14);
            LinearLayout.LayoutParams p=lp(-1,60,0);p.bottomMargin=dp(8);list.addView(entry,p);
            options.put(address,entry);
            scanHelp.setText("首次连接时下拉通知栏，点「配对和连接」。配对码输入 000000（六个 0）。");
        }
        entry.setOnClickListener(v->{
            if(BleCompat.motorName(label)){chooser.dismiss();link.connect(device,label);return;}
            link.stopScan();
            new AlertDialog.Builder(this).setTitle(label)
                .setMessage("只收到短名称和串口服务。请核对车板地址末四位，确认这是你的 999ROBOT 电机板后再连接。")
                .setNegativeButton("取消",null)
                .setPositiveButton("确认并连接",(d,w)->{
                    if(chooser!=null && chooser.isShowing() && options.get(address)==v){
                        chooser.dismiss();link.connect(device,label);
                    }
                }).show();
        });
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
        if(code==10){if(granted())search();else {
            String msg=Build.VERSION.SDK_INT>=31?"请允许附近设备权限后重试":"请允许定位权限后重试";
            link.scanIssue(msg);toast(msg);
        }}
    }
    @Override protected void onActivityResult(int req,int code,Intent data){
        super.onActivityResult(req,code,data);
        if(req==11 && code==RESULT_OK)search();
        if(req==12 && !locationOff())search();
    }
    @Override protected void onResume(){super.onResume();visible=true;}
    @Override protected void onPause(){visible=false;pad.cancel();armPad.cancel();link.pauseConnect();link.background();super.onPause();}
    @Override public void onWindowFocusChanged(boolean focus){
        super.onWindowFocusChanged(focus);
        if(!focus && pad!=null){pad.cancel();armPad.cancel();link.background();}
    }
    @Override protected void onStop(){
        speaker.stop();
        if(chooser!=null && chooser.isShowing())chooser.dismiss();
        link.stopScan();
        if(link.online())link.close();
        super.onStop();
    }
    @Override protected void onDestroy(){speaker.destroy();link.destroy();super.onDestroy();}
    /** Four hold-to-jog rows for the arm of a six-channel board. Release or leaving a key stops it. */
    final class ArmPad extends View {
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF[][] keys=new RectF[ArmJog.AXES][2];
        final String[][] captions={{"▼ 下降","▲ 上升"},{"− 大臂","大臂 +"},{"− 小臂","小臂 +"},{"闭合","张开"}};
        int finger=-1,downAxis=-1,downDir;
        boolean allowed,connected;
        ArmPad(){
            super(MainActivity.this);setContentDescription("机械臂控制，按住动作，松开停止");setClickable(true);
            for(RectF[] row:keys){row[0]=new RectF();row[1]=new RectF();}
        }
        void update(boolean ready,boolean on){
            if(downAxis>=0 && !link.jog.held()){finger=-1;downAxis=-1;}
            allowed=ready;connected=on;invalidate();
        }
        @Override protected void onSizeChanged(int w,int h,int ow,int oh){
            float rowH=h/(float)ArmJog.AXES,pad=dp(5);
            for(int r=0;r<ArmJog.AXES;r++){
                float top=r*rowH+pad,bottom=(r+1)*rowH-pad;
                keys[r][0].set(w*.37f,top,w*.67f,bottom);
                keys[r][1].set(w*.69f,top,w*.99f,bottom);
            }
        }
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);
            for(int r=0;r<ArmJog.AXES;r++){
                boolean bad=(link.drive.armBad&(1<<r))!=0;
                boolean rowOk=allowed && !bad;
                RectF a=keys[r][0];
                p.setStyle(Paint.Style.FILL);p.setTextAlign(Paint.Align.LEFT);p.setTypeface(Typeface.DEFAULT_BOLD);
                p.setColor(INK);p.setTextSize(dp(17));
                c.drawText(ArmJog.NAMES[r]+"  M"+ArmJog.CHANNEL[r],dp(2),a.centerY()-dp(2),p);
                p.setTypeface(Typeface.DEFAULT);p.setTextSize(dp(13));p.setColor(bad?RED:GRAY);
                int ma=link.armMa[r];
                String sub=bad?"通道已隔离":connected&&ma>=0?String.format(Locale.US,"%.2f A",ma/1000f):"—";
                c.drawText(sub,dp(2),a.centerY()+dp(18),p);
                for(int d=0;d<2;d++){
                    RectF k=keys[r][d];
                    boolean press=r==downAxis && (d==1?1:-1)==downDir;
                    float rad=dp(14),lift=press?0:dp(4);
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(rowOk?0xff0a2035:0xffc9d6e1);
                    c.drawRoundRect(k.left,k.top+lift,k.right,k.bottom+lift,rad,rad,p);
                    p.setColor(press?GREEN:rowOk?0xff1c3851:WHITE);
                    c.drawRoundRect(k.left,k.top,k.right,k.bottom,rad,rad,p);
                    p.setColor(rowOk?WHITE:0xff697f92);p.setTextAlign(Paint.Align.CENTER);
                    p.setTypeface(Typeface.DEFAULT_BOLD);p.setTextSize(Math.min(dp(18),k.height()*.36f));
                    c.drawText(captions[r][d],k.centerX(),k.centerY()+p.getTextSize()*.35f,p);
                }
            }
        }
        void cancel(){
            boolean was=downAxis>=0;
            finger=-1;downAxis=-1;link.armRelease();
            if(was)invalidate();
        }
        private boolean hit(float x,float y,int[] out){
            for(int r=0;r<ArmJog.AXES;r++)for(int d=0;d<2;d++)
                if(keys[r][d].contains(x,y)){out[0]=r;out[1]=d==1?1:-1;return true;}
            return false;
        }
        @Override public boolean onTouchEvent(MotionEvent e){
            int kind=e.getActionMasked();
            if(kind==MotionEvent.ACTION_POINTER_DOWN){cancel();return true;}
            if(kind==MotionEvent.ACTION_DOWN){
                int[] key=new int[2];
                if(!hit(e.getX(),e.getY(),key) || !visible || !hasWindowFocus() || !allowed)return true;
                if(!link.armPress(key[0],key[1],e.getEventTime()))return true;
                finger=e.getPointerId(0);downAxis=key[0];downDir=key[1];
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);invalidate();
            }else if(kind==MotionEvent.ACTION_MOVE){
                int i=e.findPointerIndex(finger);
                if(i<0 || downAxis<0 || !keys[downAxis][downDir>0?1:0].contains(e.getX(i),e.getY(i)))cancel();
            }else if(kind==MotionEvent.ACTION_UP || kind==MotionEvent.ACTION_CANCEL ||
                    kind==MotionEvent.ACTION_OUTSIDE || kind==MotionEvent.ACTION_POINTER_UP){
                cancel();
            }
            return true;
        }
    }
    final class Pad extends View {
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF[] keys={new RectF(),new RectF(),new RectF(),new RectF(),new RectF(),new RectF()};
        final String[] captions={"","前进","后退","左转","右转","停车"};
        final int[] angles={0,0,180,-90,90};
        int finger=-1,down;
        // Preserve the accepted contact independently of the output timer or a board trip.
        private long contactAt=-1;
        private String contactDevice,contactKey;
        boolean allowed,connected;
        float side,cx,cy;
        Pad(){super(MainActivity.this);setContentDescription("方向控制，长按续发，松开停车");setClickable(true);}
        void update(boolean ready,boolean on){
            if(down>=Drive.UP && down<=Drive.RIGHT && link.drive.held==0){
                finger=-1;down=0;invalidate();
            }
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
                contactAt=-1;
                int n=e.getActionIndex();cancel();
                if(connected && hit(e.getX(n),e.getY(n))==Drive.HALT)link.lock("已请求急停");
                return true;
            }
            if(kind==MotionEvent.ACTION_DOWN){
                contactAt=-1;
                int k=hit(e.getX(),e.getY());
                if(k==0 || !visible || !hasWindowFocus())return true;
                if(k==Drive.HALT && connected){
                    if(link.drive.pending || link.drive.recovering || link.setting())link.lock("已锁定");
                    else link.stopNow();
                }else if(!allowed || k==Drive.HALT || !link.press(k,e.getEventTime()))return true;
                finger=e.getPointerId(0);down=k;
                if(k!=Drive.HALT){
                    contactAt=e.getEventTime();contactDevice=link.deviceName;
                    String direction=k==Drive.UP && link.isD802()?link.drive.pressDescription():captions[k];
                    contactKey=direction+" · 触摸 "+link.drive.token();
                }
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);invalidate();
            }else if(kind==MotionEvent.ACTION_MOVE){
                int i=e.findPointerIndex(finger);
                if(i<0 || down==0 || !keys[down].contains(e.getX(i),e.getY(i)))cancel();
            }else if(kind==MotionEvent.ACTION_UP || kind==MotionEvent.ACTION_CANCEL ||
                    kind==MotionEvent.ACTION_OUTSIDE || kind==MotionEvent.ACTION_POINTER_UP){
                cancel();
                if(contactAt>=0){
                    long duration=Math.max(0,e.getEventTime()-contactAt);
                    RunHistory.record(MainActivity.this,contactDevice,"触摸",contactKey+
                        (kind==MotionEvent.ACTION_UP?" · 按下至抬手 ":" · 按下至取消 ")+duration+" ms（手机触摸计时）",false);
                    contactAt=-1;
                }
            }
            return true;
        }
    }
}
