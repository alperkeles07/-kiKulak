package com.ikikulak;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.package com.ikikulak;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.*;
import android.speech.*;
import android.speech.tts.*;
import android.view.WindowManager;
import android.widget.*;
import com.google.mlkit.nl.translate.*;
import java.util.*;

public class MainActivity extends Activity {
    final String[] names = {"İngilizce", "Almanca", "Rusça", "Arapça", "Fransızca", "İspanyolca"};
    final String[] codes = {"en", "de", "ru", "ar", "fr", "es"};
    final String[] tags  = {"en-US", "de-DE", "ru-RU", "ar-SA", "fr-FR", "es-ES"};

    final Handler handler = new Handler(Looper.getMainLooper());
    Spinner spinner;
    Button button;
    TextView log;
    TextToSpeech tts;
    SpeechRecognizer recognizer;
    Translator toForeign, toTurkish;
    boolean running, turkishTurn = true;
    String detected;
    int session, errors;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(40, 100, 40, 60);
        spinner = new Spinner(this);
        spinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, names));
        root.addView(spinner);
        button = new Button(this);
        button.setText("BAŞLAT");
        root.addView(button, new LinearLayout.LayoutParams(-1, 300));
        log = new TextView(this);
        log.setTextSize(18);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(log);
        root.addView(scroll);
        setContentView(root);

        tts = new TextToSpeech(this, s -> {});
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            public void onStart(String id) {}
            public void onDone(String id) { next(id); }
            public void onError(String id) { next(id); }
        });
        button.setOnClickListener(v -> { if (running) stop(); else start(); });
        requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1);
    }

    // Çeviri okunduktan sonra tekrar dinle (kendi sesini duymasın)
    void next(String id) {
        handler.post(() -> { if (running && id.equals("" + session)) listen(); });
    }

    void say(String line) { log.setText(line + "\n\n" + log.getText()); }

    Translator make(String from, String to) {
        return Translation.getClient(new TranslatorOptions.Builder()
                .setSourceLanguage(from).setTargetLanguage(to).build());
    }

    void start() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1);
            return;
        }
        int n = spinner.getSelectedItemPosition();
        closeTranslators();
        toForeign = make("tr", codes[n]);
        toTurkish = make(codes[n], "tr");
        running = true;
        turkishTurn = true;
        errors = 0;
        int mine = ++session;
        button.setText("DURDUR");
        spinner.setEnabled(false);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        say("Hazırlanıyor...");
        toForeign.downloadModelIfNeeded()
            .onSuccessTask(x -> toTurkish.downloadModelIfNeeded())
            .addOnSuccessListener(x -> { if (running && mine == session) listen(); })
            .addOnFailureListener(e -> { if (mine == session) { say("Dil paketi inmedi: " + e.getMessage()); stop(); } });
    }

    void stop() {
        running = false;
        session++;
        handler.removeCallbacksAndMessages(null);
        if (recognizer != null) { recognizer.destroy(); recognizer = null; }
        tts.stop();
        button.setText("BAŞLAT");
        spinner.setEnabled(true);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    void listen() {
        if (!running) return;
        if (recognizer != null) recognizer.destroy();
        detected = null;
        final int mine = ++session;
        String foreign = tags[spinner.getSelectedItemPosition()];
        recognizer = SpeechRecognizer.createSpeechRecognizer(this);
        recognizer.setRecognitionListener(new RecognitionListener() {
            public void onResults(Bundle b) {
                if (mine != session) return;
                ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (r == null || r.isEmpty() || r.get(0).isEmpty()) { listen(); return; }
                errors = 0;
                translate(r.get(0), mine);
            }
            public void onError(int e) {
                if (mine != session) return;
                boolean silence = e == SpeechRecognizer.ERROR_NO_MATCH || e == SpeechRecognizer.ERROR_SPEECH_TIMEOUT;
                if (!silence && ++errors >= 5) { say("Dinleme durdu (hata " + e + ")"); stop(); return; }
                handler.postDelayed(() -> { if (mine == session) listen(); }, silence ? 100 : 700);
            }
            @Override
            public void onLanguageDetection(Bundle b) {
                if (mine == session) detected = b.getString(SpeechRecognizer.DETECTED_LANGUAGE);
            }
            public void onReadyForSpeech(Bundle b) { button.setText("DURDUR\n(dinliyorum...)"); }
            public void onBeginningOfSpeech() {}
            public void onRmsChanged(float v) {}
            public void onBufferReceived(byte[] b) {}
            public void onEndOfSpeech() { button.setText("DURDUR\n(çeviriyorum...)"); }
            public void onPartialResults(Bundle b) {}
            public void onEvent(int t, Bundle b) {}
        });
        ArrayList<String> both = new ArrayList<>(Arrays.asList("tr-TR", foreign));
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, turkishTurn ? "tr-TR" : foreign);
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 700L);
        if (Build.VERSION.SDK_INT >= 34) {
            i.putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_DETECTION, true);
            i.putStringArrayListExtra(RecognizerIntent.EXTRA_LANGUAGE_DETECTION_ALLOWED_LANGUAGES, both);
            i.putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_SWITCH, RecognizerIntent.LANGUAGE_SWITCH_QUICK_RESPONSE);
            i.putStringArrayListExtra(RecognizerIntent.EXTRA_LANGUAGE_SWITCH_ALLOWED_LANGUAGES, both);
        }
        recognizer.startListening(i);
    }

    void translate(String text, int mine) {
        // Telefon dili algılayamazsa sırayla konuşulduğu varsayılır
        boolean turkish = detected != null ? detected.startsWith("tr") : turkishTurn;
        String mode = detected != null ? "otomatik" : "sırayla";
        (turkish ? toForeign : toTurkish).translate(text)
            .addOnSuccessListener(result -> {
                if (mine != session) return;
                turkishTurn = !turkish;
                say("[" + mode + "] " + text + "\n→ " + result);
                String tag = turkish ? tags[spinner.getSelectedItemPosition()] : "tr-TR";
                if (tts.setLanguage(Locale.forLanguageTag(tag)) < 0) {
                    say("Bu dilin sesi telefonda yüklü değil.");
                    listen();
                    return;
                }
                tts.setSpeechRate(1.15f);
                Bundle p = new Bundle();
                p.putFloat(TextToSpeech.Engine.KEY_PARAM_PAN, turkish ? -1f : 1f);
                tts.speak(result, TextToSpeech.QUEUE_FLUSH, p, "" + mine);
            })
            .addOnFailureListener(e -> { if (mine == session) { say("Çeviri hatası: " + e.getMessage()); listen(); } });
    }

    void closeTranslators() {
        if (toForeign != null) toForeign.close();
        if (toTurkish != null) toTurkish.close();
    }

    @Override
    protected void onStop() { if (running) stop(); super.onStop(); }

    @Override
    protected void onDestroy() {
        closeTranslators();
        tts.shutdown();
        super.onDestroy();
    }
}
PackageManager;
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
