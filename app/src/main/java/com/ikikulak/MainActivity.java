package com.ikikulak;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.speech.*;
import android.speech.tts.TextToSpeech;
import android.widget.*;
import com.google.mlkit.nl.translate.*;
import java.util.*;

public class MainActivity extends Activity {
    final String[] names = {"İngilizce", "Almanca", "Rusça", "Arapça", "Fransızca", "İspanyolca"};
    final String[] codes = {"en", "de", "ru", "ar", "fr", "es"};
    final String[] tags  = {"en-US", "de-DE", "ru-RU", "ar-SA", "fr-FR", "es-ES"};

    Spinner spinner;
    TextView log;
    TextToSpeech tts;
    SpeechRecognizer recognizer;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(40, 100, 40, 60);

        spinner = new Spinner(this);
        spinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, names));
        root.addView(spinner);

        Button me = new Button(this);
        me.setText("BEN KONUŞUYORUM (Türkçe)\nArkadaş duyar: SOL");
        root.addView(me, new LinearLayout.LayoutParams(-1, 260));

        Button friend = new Button(this);
        friend.setText("ARKADAŞIM KONUŞUYOR\nBen duyarım: SAĞ");
        root.addView(friend, new LinearLayout.LayoutParams(-1, 260));

        log = new TextView(this);
        log.setTextSize(18);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(log);
        root.addView(scroll);
        setContentView(root);

        tts = new TextToSpeech(this, s -> {});
        requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1);

        // Sol kulak = -1, sağ kulak = +1
        me.setOnClickListener(v -> listen("tr-TR", "tr", code(), tag(), -1f));
        friend.setOnClickListener(v -> listen(tag(), code(), "tr", "tr-TR", 1f));
    }

    String code() { return codes[spinner.getSelectedItemPosition()]; }
    String tag()  { return tags[spinner.getSelectedItemPosition()]; }

    void say(String line) { log.setText(line + "\n\n" + log.getText()); }

    void listen(String fromTag, String from, String to, String toTag, float pan) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1);
            return;
        }
        tts.stop();
        if (recognizer != null) recognizer.destroy();
        recognizer = SpeechRecognizer.createSpeechRecognizer(this);
        recognizer.setRecognitionListener(new RecognitionListener() {
            public void onResults(Bundle b) {
                ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (r != null && !r.isEmpty()) translate(r.get(0), from, to, toTag, pan);
            }
            public void onError(int e) { say("Duyamadım, tekrar dene (hata " + e + ")"); }
            public void onReadyForSpeech(Bundle b) { say("Dinliyorum..."); }
            public void onBeginningOfSpeech() {}
            public void onRmsChanged(float v) {}
            public void onBufferReceived(byte[] b) {}
            public void onEndOfSpeech() {}
            public void onPartialResults(Bundle b) {}
            public void onEvent(int t, Bundle b) {}
        });
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, fromTag);
        recognizer.startListening(i);
    }

    void translate(String text, String from, String to, String toTag, float pan) {
        Translator t = Translation.getClient(new TranslatorOptions.Builder()
                .setSourceLanguage(from).setTargetLanguage(to).build());
        say("Çevriliyor (ilk seferde dil paketi iner, bekle)...");
        t.downloadModelIfNeeded()
            .onSuccessTask(x -> t.translate(text))
            .addOnSuccessListener(result -> {
                say(text + "\n→ " + result);
                if (tts.setLanguage(Locale.forLanguageTag(toTag)) < 0) {
                    say("Bu dilin sesi telefonda yüklü değil.");
                    return;
                }
                Bundle p = new Bundle();
                p.putFloat(TextToSpeech.Engine.KEY_PARAM_PAN, pan);
                tts.speak(result, TextToSpeech.QUEUE_FLUSH, p, "c");
            })
            .addOnFailureListener(e -> say("Çeviri hatası: " + e.getMessage()))
            .addOnCompleteListener(x -> t.close());
    }

    @Override
    protected void onDestroy() {
        if (recognizer != null) recognizer.destroy();
        tts.shutdown();
        super.onDestroy();
    }
}
