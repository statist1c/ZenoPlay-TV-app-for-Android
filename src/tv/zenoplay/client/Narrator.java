package tv.zenoplay.client;

import android.app.Activity;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;
import android.speech.tts.TextToSpeech.Engine;
import android.widget.Toast;

final class Narrator {
    private TextToSpeech tts;
    private String previous="";
    private boolean ready;
    private int generation;

    void start(Activity activity,Smart smart) {
        if(tts!=null)return;
        int ticket=++generation;
        try {
            tts=new TextToSpeech(activity.getApplicationContext(),status->activity.runOnUiThread(()->{
                if(ticket!=generation)return;
                try {
                    if(status==TextToSpeech.SUCCESS && tts!=null && tts.getVoices()!=null){
                        for(Voice voice:tts.getVoices()){
                            if(!voice.getLocale().getLanguage().equals("bg") || voice.isNetworkConnectionRequired()
                                    || voice.getFeatures().contains(Engine.KEY_FEATURE_NOT_INSTALLED))continue;
                            if(tts.setVoice(voice)==TextToSpeech.SUCCESS && voice.equals(tts.getVoice())) {
                                ready=true;
                                smart.learned.edit().putString("voice",voice.getName()).apply();
                                Toast.makeText(activity,"Офлайн глас · "+voice.getName(),Toast.LENGTH_SHORT).show();
                                return;
                            }
                        }
                    }
                } catch(RuntimeException ignored) {}
                smart.event("Липсва потвърден офлайн български глас",-1);
                Toast.makeText(activity,"Няма достъпен офлайн български глас. Субтитрите остават видими.",Toast.LENGTH_LONG).show();
                release();
            }));
        } catch(RuntimeException failed) {
            Toast.makeText(activity,"Синтезът на реч е недостъпен.",Toast.LENGTH_LONG).show();
        }
    }

    void cue(String text,float speed) {
        if(!ready || text.equals(previous))return;
        if(text.isEmpty()){stop();return;}
        previous=text;
        String clean=text.replaceAll("(?s)<[^>]*>|\\[[^\\]]*\\]|\\([^)]*\\)|♪[^♪]*♪"," ").trim();
        try {
            tts.stop();
            if(clean.matches("(?s).*\\p{IsCyrillic}.*") && tts.getVoice()!=null && !tts.getVoice().isNetworkConnectionRequired()){
                tts.setSpeechRate(Math.max(.75f,Math.min(1.6f,speed)));
                tts.speak(clean,TextToSpeech.QUEUE_FLUSH,null,"cue");
            }
        } catch(RuntimeException unsupported){release();}
    }
    void stop(){
        previous="";
        try {if(tts!=null)tts.stop();}catch(RuntimeException ignored){}
    }
    void release(){
        generation++; ready=false; stop();
        try {if(tts!=null)tts.shutdown();}catch(RuntimeException ignored){}
        tts=null;
    }
}
