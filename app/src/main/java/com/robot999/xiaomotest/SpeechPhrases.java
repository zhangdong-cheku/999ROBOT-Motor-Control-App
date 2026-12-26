package com.robot999.xiaomotest;

/** Fixed phrase list for the talk box. Pure data, no Android. */
final class SpeechPhrases {
    static final String[] TEXT={
        "您好，请问有什么可以帮您？",
        "好的。",
        "没问题。",
        "请稍等。",
        "我明白了。",
        "谢谢您。",
        "不客气。",
        "对不起。",
        "请让一让，我要过去了。",
        "请跟我来。",
        "我来了。",
        "再见，欢迎下次再来。"
    };
    // Child-like delivery for the phone's speech engine: higher pitch, a little faster.
    static final float PITCH=1.6f, RATE=1.05f;
    /** Optional pre-recorded clip res/raw/voice_N.* (N from 1). It wins over the speech engine. */
    static String clipName(int index){
        if(index<0 || index>=TEXT.length)throw new IllegalArgumentException();
        return "voice_"+(index+1);
    }
}
