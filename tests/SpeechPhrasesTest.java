package com.robot999.xiaomotest;

import java.util.HashSet;
import java.util.Set;

public final class SpeechPhrasesTest {
    public static void main(String[] args){
        assert SpeechPhrases.TEXT.length>=10 && SpeechPhrases.TEXT.length<=30;
        assert SpeechPhrases.TEXT[0].contains("您好") && SpeechPhrases.TEXT[0].contains("可以帮您");
        assert "好的。".equals(SpeechPhrases.TEXT[1]);
        Set<String> seen=new HashSet<>();
        for(int i=0;i<SpeechPhrases.TEXT.length;i++){
            String s=SpeechPhrases.TEXT[i];
            assert s!=null && !s.isEmpty() && s.equals(s.trim()) && s.length()<=30 && seen.add(s);
            assert SpeechPhrases.clipName(i).equals("voice_"+(i+1));
        }
        for(int bad:new int[]{-1,SpeechPhrases.TEXT.length,Integer.MAX_VALUE}){
            try{SpeechPhrases.clipName(bad);throw new AssertionError("accepted "+bad);}
            catch(IllegalArgumentException expected){}
        }
        // Android TextToSpeech accepts 0.5 .. 2.0. A child voice is clearly higher than normal.
        assert SpeechPhrases.PITCH>=1.3f && SpeechPhrases.PITCH<=2.0f;
        assert SpeechPhrases.RATE>=0.8f && SpeechPhrases.RATE<=1.3f;
        System.out.println("PASS: "+SpeechPhrases.TEXT.length+" talk phrases, clip names, child pitch range.");
    }
}
