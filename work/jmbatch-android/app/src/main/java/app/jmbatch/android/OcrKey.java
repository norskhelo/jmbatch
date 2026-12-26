package app.jmbatch.android;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** No OCR credentials in Store.Settings, which is copied into tasks and reports. */
final class OcrKey {
    private static final String ALIAS="app.jmbatch.android.ocr.key.v1";
    private final SharedPreferences prefs;
    interface Secrets { SecretKey get(boolean create) throws Exception; }
    private final Secrets secrets;
    OcrKey(Context context) { this(context,OcrKey::secret); }
    OcrKey(Context context,Secrets secrets) {
        prefs=context.getSharedPreferences("ocr_private",Context.MODE_PRIVATE);
        this.secrets=secrets;
    }
    boolean saved() { return prefs.contains("ciphertext") && prefs.contains("iv"); }
    boolean enabled() { return saved() && prefs.getBoolean("backup",false); }
    static boolean valid(String key) { return key!=null && key.matches("[!-~]{1,512}"); }

    private static SecretKey secret(boolean create) throws Exception {
        return appKey(ALIAS,create);
    }

    static SecretKey appKey(String alias,boolean create) throws Exception {
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        SecretKey key=(SecretKey)store.getKey(alias,null);
        if(key!=null || !create) return key;
        KeyGenerator generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(alias,
                KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return generator.generateKey();
    }

    String read() throws Exception {
        if(!enabled()) throw new IllegalStateException();
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,secrets.get(false),
                new GCMParameterSpec(128,Base64.decode(prefs.getString("iv",""),Base64.NO_WRAP)));
        byte[] clear=cipher.doFinal(Base64.decode(prefs.getString("ciphertext",""),Base64.NO_WRAP));
        return new String(clear,StandardCharsets.UTF_8);
    }

    void save(String replacement,boolean enabled) throws Exception {
        SharedPreferences.Editor editor=prefs.edit();
        if(!replacement.isEmpty()) {
            if(!valid(replacement)) throw new IllegalArgumentException();
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE,secrets.get(true));
            byte[] encrypted=cipher.doFinal(replacement.getBytes(StandardCharsets.UTF_8));
            editor.putString("iv",Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP))
                    .putString("ciphertext",Base64.encodeToString(encrypted,Base64.NO_WRAP));
        } else if(enabled && !saved()) throw new IllegalArgumentException();
        editor.putBoolean("backup",enabled).apply();
    }

    void setEnabled(boolean on) {
        prefs.edit().putBoolean("backup",on && saved()).apply();
    }

    void clear() { prefs.edit().clear().apply(); }
}
