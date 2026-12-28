package com.ikikulak;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.media.*;
import android.os.*;
import android.speech.tts.*;
import android.view.WindowManager;
import android.widget.*;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.nl.translate.*;
import org.json.*;
import org.vosk.Model;
import org.vosk.Recognizer;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.zip.*;

public class MainActivity extends Activity {
    final String[] names  = {"Türkçe", "İngilizce", "Almanca", "Rusça", "Fransızca", "İspanyolca"};
    final String[] codes  = {"tr", "en", "de", "ru", "fr", "es"};
    final String[] tags   = {"tr-TR", "en-US", "de-DE", "ru-RU", "fr-FR", "es-ES"};
    final String[] models = {"vosk-model-small-tr-0.3", "vosk-model-small-en-us-0.15",
            "vosk-model-small-de-0.15", "vosk-model-small-ru-0.22",
            "vosk-model-small-fr-0.22", "vosk-model-small-es-0.42"};

    final Handler ui = new Handler(Looper.getMainLooper());
    Spinner rightSpinner, leftSpinner;
    Button button;
    TextView status, log;
    TextToSpeech tts;
    volatile boolean running, speaking;
    volatile int session;

    // Bir dili dinleyen tanıyıcı ve o ana kadar duydukları
    static class Ear {
        Recognizer rec;
        StringBuilder text = new StringBuilder();
        String partial = "";
        double confidence;
        int words;

        void add(String json) throws JSONException {
            JSONObject o = new JSONObject(json);
            String t = o.optString("text");
            if (!t.isEmpty()) text.append(t).append(' ');
            JSONArray list = o.optJSONArray("result");
            if (list == null) return;
            for (int i = 0; i < list.length(); i++) {
                confidence += list.getJSONObject(i).optDouble("conf", 0);
                words++;
            }
        }
        double score() { return words == 0 ? 0 : confidence / words; }
        void clear() { text.setLength(0); partial = ""; confidence = 0; words = 0; }
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(40, 100, 40, 60);
        rightSpinner = picker(root, "SAĞ kulaklığı takanın dili:", 0);
        leftSpinner = picker(root, "SOL kulaklığı takanın dili:", 2);
        button = new Button(this);
        button.setText("BAŞLAT");
        root.addView(button, new LinearLayout.LayoutParams(-1, 250));
        status = new TextView(this);
        status.setTextSize(20);
        root.addView(status);
        log = new TextView(this);
        log.setTextSize(18);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(log);
        root.addView(scroll);
        setContentView(root);

        tts = new TextToSpeech(this, s -> {});
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            public void onStart(String id) {}
            public void onDone(String id) { speaking = false; }
            public void onError(String id) { speaking = false; }
            @Override
            public void onStop(String id, boolean interrupted) { speaking = false; }
        });
        button.setOnClickListener(v -> { if (running) stop(); else start(); });
        requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1);
    }

    Spinner picker(LinearLayout root, String title, int selected) {
        TextView label = new TextView(this);
        label.setText(title);
        label.setTextSize(18);
        root.addView(label);
        Spinner s = new Spinner(this);
        s.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, names));
        s.setSelection(selected);
        root.addView(s);
        return s;
    }

    void say(String line) { ui.post(() -> log.setText(line + "\n\n" + log.getText())); }

    void show(String line, int mine) { ui.post(() -> { if (mine == session) status.setText(line); }); }

    void start() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1);
            return;
        }
        int right = rightSpinner.getSelectedItemPosition();
        int left = leftSpinner.getSelectedItemPosition();
        if (right == left) { say("İki kulak için farklı dil seç."); return; }
        running = true;
        speaking = false;
        int mine = ++session;
        button.setText("DURDUR");
        rightSpinner.setEnabled(false);
        leftSpinner.setEnabled(false);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        new Thread(() -> work(right, left, mine)).start();
    }

    void stop() {
        running = false;
        session++;
        tts.stop();
        speaking = false;
        status.setText("");
        button.setText("BAŞLAT");
        rightSpinner.setEnabled(true);
        leftSpinner.setEnabled(true);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    boolean alive(int mine) { return running && mine == session; }

    // İlk seferde konuşma tanıma paketini indirir ve açar
    File model(String name, int mine) throws IOException {
        File target = new File(getFilesDir(), name);
        if (target.isDirectory()) return target;
        show("İndiriliyor: " + name + " (bir kerelik)", mine);
        File temp = new File(getFilesDir(), "tmp-" + mine);
        String root = temp.getCanonicalPath() + File.separator;
        HttpURLConnection c = (HttpURLConnection) new URL("https://alphacephei.com/vosk/models/" + name + ".zip").openConnection();
        c.setConnectTimeout(20000);
        c.setReadTimeout(30000);
        try (ZipInputStream zip = new ZipInputStream(new BufferedInputStream(c.getInputStream()))) {
            byte[] buffer = new byte[65536];
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                File out = new File(temp, entry.getName());
                if (!out.getCanonicalPath().startsWith(root)) throw new IOException("Bozuk paket");
                if (entry.isDirectory()) { out.mkdirs(); continue; }
                out.getParentFile().mkdirs();
                try (FileOutputStream f = new FileOutputStream(out)) {
                    int n;
                    while ((n = zip.read(buffer)) > 0) f.write(buffer, 0, n);
                }
            }
        }
        if (!new File(temp, name).renameTo(target)) throw new IOException("Paket açılamadı");
        temp.delete();
        return target;
    }

    Translator translator(String from, String to) throws Exception {
        Translator t = Translation.getClient(new TranslatorOptions.Builder()
                .setSourceLanguage(from).setTargetLanguage(to).build());
        Tasks.await(t.downloadModelIfNeeded());
        return t;
    }

    void work(int right, int left, int mine) {
        Model rightModel = null, leftModel = null;
        Ear r = new Ear(), l = new Ear();
        Translator rightToLeft = null, leftToRight = null;
        AudioRecord mic = null;
        try {
            File a = model(models[right], mine);
            File b = model(models[left], mine);
            show("Hazırlanıyor...", mine);
            rightModel = new Model(a.getAbsolutePath());
            leftModel = new Model(b.getAbsolutePath());
            r.rec = new Recognizer(rightModel, 16000f);
            l.rec = new Recognizer(leftModel, 16000f);
            r.rec.setWords(true);
            l.rec.setWords(true);
            rightToLeft = translator(codes[right], codes[left]);
            leftToRight = translator(codes[left], codes[right]);
            if (!alive(mine)) return;

            int min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            mic = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, 32000));
            // Kulaklık mikrofonu yerine telefonun mikrofonunu kullan
            AudioManager audio = (AudioManager) getSystemService(AUDIO_SERVICE);
            for (AudioDeviceInfo d : audio.getDevices(AudioManager.GET_DEVICES_INPUTS))
                if (d.getType() == AudioDeviceInfo.TYPE_BUILTIN_MIC) mic.setPreferredDevice(d);
            mic.startRecording();

            short[] sound = new short[1600]; // 0,1 saniye
            int quiet = 0, length = 0;
            show("Dinliyorum...", mine);
            while (alive(mine)) {
                int n = mic.read(sound, 0, sound.length);
                if (n <= 0) throw new IOException("Mikrofon okunamadı");
                if (speaking) continue; // kendi okuduğunu çevirmesin

                boolean changed = false;
                for (Ear e : new Ear[]{r, l}) {
                    if (e.rec.acceptWaveForm(sound, n)) {
                        e.add(e.rec.getResult());
                        e.partial = "";
                    } else {
                        String p = new JSONObject(e.rec.getPartialResult()).optString("partial");
                        if (!p.equals(e.partial)) { e.partial = p; changed = true; }
                    }
                }
                boolean heard = r.text.length() + l.text.length() + r.partial.length() + l.partial.length() > 0;
                if (!heard) continue;
                length++;
                quiet = changed ? 0 : quiet + 1;
                // 0,8 saniye yeni kelime gelmezse cümle bitti say
                if (quiet < 8 && length < 150) continue;

                r.add(r.rec.getFinalResult());
                l.add(l.rec.getFinalResult());
                boolean fromRight = r.score() >= l.score();
                Ear best = fromRight ? r : l;
                String text = best.text.toString().trim();
                if (!text.isEmpty() && best.score() >= 0.35) {
                    String from = names[fromRight ? right : left];
                    String result = Tasks.await((fromRight ? rightToLeft : leftToRight).translate(text));
                    say("[" + from + "  %" + Math.round(r.score() * 100) + " / %" + Math.round(l.score() * 100) + "]\n"
                            + text + "\n→ " + result);
                    if (alive(mine)) {
                        read(result, tags[fromRight ? left : right], fromRight ? -1f : 1f, mine);
                        show("Okuyorum...", mine);
                        long limit = SystemClock.elapsedRealtime() + 30000;
                        while (speaking && alive(mine) && SystemClock.elapsedRealtime() < limit) mic.read(sound, 0, sound.length);
                        speaking = false;
                        for (int i = 0; i < 3; i++) mic.read(sound, 0, sound.length); // yankıyı at
                    }
                }
                r.clear();
                l.clear();
                r.rec.reset();
                l.rec.reset();
                quiet = 0;
                length = 0;
                show("Dinliyorum...", mine);
            }
        } catch (Throwable e) {
            if (alive(mine)) {
                say("Hata: " + e);
                ui.post(() -> { if (mine == session) stop(); });
            }
        } finally {
            if (mic != null) mic.release();
            if (r.rec != null) r.rec.close();
            if (l.rec != null) l.rec.close();
            if (rightModel != null) rightModel.close();
            if (leftModel != null) leftModel.close();
            if (rightToLeft != null) rightToLeft.close();
            if (leftToRight != null) leftToRight.close();
        }
    }

    void read(String text, String tag, float pan, int mine) {
        if (tts.setLanguage(Locale.forLanguageTag(tag)) < 0) {
            say("Bu dilin sesi telefonda yüklü değil: " + tag);
            return;
        }
        tts.setSpeechRate(1.15f);
        Bundle p = new Bundle();
        p.putFloat(TextToSpeech.Engine.KEY_PARAM_PAN, pan);
        speaking = true;
        if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, p, "" + mine) != TextToSpeech.SUCCESS) speaking = false;
    }

    @Override
    protected void onStop() { if (running) stop(); super.onStop(); }

    @Override
    protected void onDestroy() {
        tts.shutdown();
        super.onDestroy();
    }
}
