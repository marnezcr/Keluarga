package id.keluarga.jaga;

import android.util.Base64;
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken;
import org.eclipse.paho.client.mqttv3.MqttCallbackExtended;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Kanal realtime lewat HiveMQ. Isi pesan dienkripsi AES-256-GCM dengan kunci per perangkat. */
final class Live {
    interface Listener { void onMessage(String text); }

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final String subTopic, pubTopic;
    private final byte[] key;
    private final Listener listener;
    private MqttClient client;
    private volatile boolean closed;

    Live(String deviceId, String secretHex, boolean isChild, Listener listener) {
        this.subTopic = "jaga/" + deviceId + (isChild ? "/down" : "/up");
        this.pubTopic = "jaga/" + deviceId + (isChild ? "/up" : "/down");
        this.key = new byte[32];
        for (int i = 0; i < 32; i++) key[i] = (byte) Integer.parseInt(secretHex.substring(i * 2, i * 2 + 2), 16);
        this.listener = listener;
        ensure();
    }

    /** Sambungkan bila belum tersambung (aman dipanggil berkala). */
    void ensure() {
        if (closed) return;
        io.execute(() -> {
            try {
                if (client == null) {
                    client = new MqttClient("ssl://" + BuildConfig.MQTT_HOST + ":8883",
                            "jaga-" + UUID.randomUUID().toString().substring(0, 18), new MemoryPersistence());
                    client.setTimeToWait(10000);
                    client.setCallback(new MqttCallbackExtended() {
                        @Override public void connectComplete(boolean reconnect, String uri) {
                            if (!closed) io.execute(() -> { try { client.subscribe(subTopic, 1); } catch (Exception ignored) { } });
                        }
                        @Override public void connectionLost(Throwable cause) { }
                        @Override public void messageArrived(String topic, MqttMessage m) {
                            try { listener.onMessage(open(new String(m.getPayload(), StandardCharsets.UTF_8))); }
                            catch (Exception ignored) { } // pesan palsu/rusak diabaikan
                        }
                        @Override public void deliveryComplete(IMqttDeliveryToken token) { }
                    });
                }
                if (!client.isConnected()) {
                    MqttConnectOptions o = new MqttConnectOptions();
                    o.setUserName(BuildConfig.MQTT_USER);
                    o.setPassword(BuildConfig.MQTT_PASS.toCharArray());
                    o.setCleanSession(true);
                    o.setAutomaticReconnect(true);
                    o.setKeepAliveInterval(60);
                    o.setConnectionTimeout(15);
                    client.connect(o);
                }
            } catch (Exception ignored) { }
        });
    }

    void send(String text) {
        if (closed) return;
        io.execute(() -> {
            try {
                if (client != null && client.isConnected())
                    client.publish(pubTopic, seal(text).getBytes(StandardCharsets.UTF_8), 0, false);
            } catch (Exception ignored) { }
        });
    }

    void close() {
        closed = true;
        io.execute(() -> {
            try { if (client != null) { client.disconnectForcibly(500, 500); client.close(true); } }
            catch (Exception ignored) { }
        });
        io.shutdown();
    }

    private String seal(String text) throws Exception {
        byte[] iv = new byte[12];
        new SecureRandom().nextBytes(iv);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
        c.updateAAD(pubTopic.getBytes(StandardCharsets.UTF_8));
        byte[] enc = c.doFinal(text.getBytes(StandardCharsets.UTF_8));
        byte[] all = new byte[12 + enc.length];
        System.arraycopy(iv, 0, all, 0, 12);
        System.arraycopy(enc, 0, all, 12, enc.length);
        return Base64.encodeToString(all, Base64.NO_WRAP);
    }

    private String open(String b64) throws Exception {
        byte[] all = Base64.decode(b64, Base64.NO_WRAP);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, all, 0, 12));
        c.updateAAD(subTopic.getBytes(StandardCharsets.UTF_8));
        return new String(c.doFinal(all, 12, all.length - 12), StandardCharsets.UTF_8);
    }
}
