package com.robot999.xiaomotest;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;
import java.util.Locale;

/**
 * Plays a phrase through the phone speaker. A bundled clip res/raw/voice_N wins;
 * otherwise the phone's Chinese speech engine reads it with a child-like pitch.
 * Main thread only. Never touches the motor link.
 */
final class Speaker implements TextToSpeech.OnInitListener {
    interface Notice{void show(String message);}
    private final Context context;
    private final Notice notice;
    private final TextToSpeech tts;
    private MediaPlayer player;
    private boolean ready,failed;
    private int pending=-1;

    Speaker(Context c,Notice n){
        context=c.getApplicationContext();notice=n;
        tts=new TextToSpeech(context,this);
    }
    @Override public void onInit(int status){
        if(status!=TextToSpeech.SUCCESS){failed=true;return;}
        int r=tts.setLanguage(Locale.SIMPLIFIED_CHINESE);
        if(r==TextToSpeech.LANG_MISSING_DATA || r==TextToSpeech.LANG_NOT_SUPPORTED){failed=true;return;}
        tts.setAudioAttributes(new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
        tts.setPitch(SpeechPhrases.PITCH);tts.setSpeechRate(SpeechPhrases.RATE);
        try{
            Voice best=null;
            for(Voice v:tts.getVoices()){
                Locale l=v.getLocale();
                if(l==null || !"zh".equals(l.getLanguage()) || v.isNetworkConnectionRequired())continue;
                String name=v.getName().toLowerCase(Locale.ROOT);
                if(name.contains("female"))continue;
                if(name.contains("male")){best=v;break;}
                if(best==null)best=v;
            }
            if(best!=null)tts.setVoice(best);
        }catch(RuntimeException ignored){}
        ready=true;
        if(pending>=0){int p=pending;pending=-1;say(p);}
    }
    boolean hasClip(int index){
        return context.getResources().getIdentifier(SpeechPhrases.clipName(index),"raw",context.getPackageName())!=0;
    }
    void say(int index){
        if(index<0 || index>=SpeechPhrases.TEXT.length)return;
        stop();
        int clip=context.getResources().getIdentifier(SpeechPhrases.clipName(index),"raw",context.getPackageName());
        if(clip!=0){
            try{
                MediaPlayer p=MediaPlayer.create(context,clip);
                if(p!=null){
                    player=p;
                    p.setOnCompletionListener(m->{if(player==m)player=null;m.release();});
                    p.start();return;
                }
            }catch(RuntimeException ignored){}
        }
        if(failed){notice.show("手机没有可用的中文语音，请在系统设置里安装或启用语音引擎");return;}
        if(!ready){pending=index;return;}
        if(tts.speak(SpeechPhrases.TEXT[index],TextToSpeech.QUEUE_FLUSH,null,"xm-"+index)==TextToSpeech.ERROR)
            notice.show("语音播放失败");
    }
    void stop(){
        pending=-1;
        if(player!=null){
            try{player.stop();}catch(RuntimeException ignored){}
            player.release();player=null;
        }
        if(ready)tts.stop();
    }
    void destroy(){
        stop();
        tts.shutdown();
    }
}
