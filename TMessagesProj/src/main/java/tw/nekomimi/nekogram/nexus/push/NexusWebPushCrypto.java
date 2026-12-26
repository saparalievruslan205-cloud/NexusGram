package tw.nekomimi.nekogram.nexus.push;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;
import android.util.Base64;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import org.json.JSONException;
import org.json.JSONObject;
import org.telegram.messenger.ApplicationLoader;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPublicKeySpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Arrays;
import java.util.Locale;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Pure-JCA WebPush (RFC 8291 {@code aes128gcm} and draft-04 {@code aesgcm}) key manager and
 * end-to-end decryptor for Telegram {@code account.registerDevice(token_type = 10)}.
 *
 * <p>The P-256 private key and 16-byte {@code auth} secret are generated locally on the device
 * and persisted only in private app storage. Neither the push relay nor Firebase Cloud Messaging
 * ever receives the private key, so notification payloads remain end-to-end encrypted between
 * Telegram's servers and this device.
 */
public final class NexusWebPushCrypto {

    private static final String PREF_PRIVATE_KEY_PKCS8 = "webpush_ec_priv_pkcs8";
    private static final String PREF_PUBLIC_KEY_RAW = "webpush_ec_pub_raw";
    private static final String PREF_AUTH_SECRET = "webpush_auth_secret";

    private static final int P256_COORD_SIZE = 32;
    private static final int P256_UNCOMPRESSED_SIZE = 65;
    private static final int AUTH_SECRET_SIZE = 16;
    private static final int SALT_SIZE = 16;
    private static final int CEK_SIZE = 16;
    private static final int NONCE_SIZE = 12;
    private static final int GCM_TAG_BITS = 128;
    private static final int GCM_TAG_BYTES = 16;
    private static final int DEFAULT_RECORD_SIZE = 4096;
    private static final int MAX_CIPHERTEXT_BYTES = 64 * 1024;

    private static final byte[] INFO_AUTH = "Content-Encoding: auth\0".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] INFO_AESGCM_PREFIX = "Content-Encoding: aesgcm\0".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] INFO_AES128GCM = "Content-Encoding: aes128gcm\0".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] INFO_NONCE = "Content-Encoding: nonce\0".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] INFO_WEBPUSH_PREFIX = "WebPush: info\0".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] CONTEXT_P256_PREFIX = "P-256\0".getBytes(StandardCharsets.US_ASCII);

    private static final Object KEY_LOCK = new Object();
    private static volatile KeyMaterial cachedKeys;

    private NexusWebPushCrypto() {
    }

    public static final class KeyMaterial {
        public final byte[] privateKeyPkcs8;
        public final byte[] publicKeyUncompressed;
        public final byte[] authSecret;
        public final String p256dhBase64Url;
        public final String authBase64Url;

        public KeyMaterial(
                @NonNull byte[] privateKeyPkcs8,
                @NonNull byte[] publicKeyUncompressed,
                @NonNull byte[] authSecret
        ) {
            if (publicKeyUncompressed.length != P256_UNCOMPRESSED_SIZE || publicKeyUncompressed[0] != 0x04) {
                throw new IllegalArgumentException("Expected 65-byte uncompressed P-256 public key");
            }
            if (authSecret.length != AUTH_SECRET_SIZE) {
                throw new IllegalArgumentException("Expected 16-byte WebPush auth secret");
            }
            this.privateKeyPkcs8 = Arrays.copyOf(privateKeyPkcs8, privateKeyPkcs8.length);
            this.publicKeyUncompressed = Arrays.copyOf(publicKeyUncompressed, publicKeyUncompressed.length);
            this.authSecret = Arrays.copyOf(authSecret, authSecret.length);
            this.p256dhBase64Url = base64UrlEncode(this.publicKeyUncompressed);
            this.authBase64Url = base64UrlEncode(this.authSecret);
        }
    }

    @Nullable
    public static KeyMaterial getOrCreateKeyMaterial(@Nullable Context context) {
        KeyMaterial cached = cachedKeys;
        if (cached != null) {
            return cached;
        }
        synchronized (KEY_LOCK) {
            if (cachedKeys != null) {
                return cachedKeys;
            }
            Context appContext = context != null ? context.getApplicationContext() : ApplicationLoader.applicationContext;
            SharedPreferences prefs = null;
            if (appContext != null) {
                try {
                    prefs = appContext.getSharedPreferences(NexusPushConfig.PREFS_NAME, Context.MODE_PRIVATE);
                } catch (Throwable ignored) {
                    return null;
                }
            }
            if (prefs != null) {
                KeyMaterial loaded = loadFromPreferences(prefs);
                if (loaded != null) {
                    cachedKeys = loaded;
                    return loaded;
                }
            }
            try {
                KeyMaterial generated = generateKeyMaterial();
                if (prefs != null) {
                    prefs.edit()
                            .putString(PREF_PRIVATE_KEY_PKCS8, base64UrlEncode(generated.privateKeyPkcs8))
                            .putString(PREF_PUBLIC_KEY_RAW, generated.p256dhBase64Url)
                            .putString(PREF_AUTH_SECRET, generated.authBase64Url)
                            .apply();
                }
                cachedKeys = generated;
                return generated;
            } catch (Throwable ignored) {
                return null;
            }
        }
    }

    @VisibleForTesting
    static void resetCacheForTests() {
        synchronized (KEY_LOCK) {
            cachedKeys = null;
        }
    }

    @NonNull
    public static KeyMaterial generateKeyMaterial() throws GeneralSecurityException {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("EC");
        kpg.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair pair = kpg.generateKeyPair();
        ECPublicKey ecPublic = (ECPublicKey) pair.getPublic();
        byte[] uncompressed = encodeUncompressedPoint(ecPublic);
        byte[] auth = new byte[AUTH_SECRET_SIZE];
        new SecureRandom().nextBytes(auth);
        return new KeyMaterial(pair.getPrivate().getEncoded(), uncompressed, auth);
    }

    /**
     * Builds the JSON subscription string expected by Telegram's
     * {@code account.registerDevice(token_type = 10)}.
     */
    @NonNull
    public static String buildSubscriptionJson(@NonNull String endpointUrl, @NonNull KeyMaterial keys) throws JSONException {
        JSONObject keyObj = new JSONObject();
        keyObj.put("p256dh", keys.p256dhBase64Url);
        keyObj.put("auth", keys.authBase64Url);

        JSONObject root = new JSONObject();
        root.put("endpoint", endpointUrl);
        root.put("keys", keyObj);
        return root.toString();
    }

    /**
     * Decrypts a WebPush payload in either RFC 8291 {@code aes128gcm} or draft-04 {@code aesgcm} format.
     */
    @NonNull
    public static byte[] decrypt(
            @NonNull KeyMaterial keys,
            @Nullable String contentEncoding,
            @Nullable String encryptionHeader,
            @Nullable String cryptoKeyHeader,
            @NonNull byte[] ciphertextBody
    ) throws GeneralSecurityException {
        if (ciphertextBody.length == 0 || ciphertextBody.length > MAX_CIPHERTEXT_BYTES) {
            throw new GeneralSecurityException("Invalid WebPush ciphertext length: " + ciphertextBody.length);
        }
        String normalizedEncoding = contentEncoding != null
                ? contentEncoding.trim().toLowerCase(Locale.US)
                : "";
        if ("aes128gcm".equals(normalizedEncoding)) {
            return decryptAes128Gcm(keys, ciphertextBody);
        }
        if ("aesgcm".equals(normalizedEncoding)) {
            return decryptAesGcm(keys, encryptionHeader, cryptoKeyHeader, ciphertextBody);
        }
        // Auto-detect when Content-Encoding header is omitted by an intermediary.
        if (!TextUtils.isEmpty(encryptionHeader) && !TextUtils.isEmpty(cryptoKeyHeader)) {
            return decryptAesGcm(keys, encryptionHeader, cryptoKeyHeader, ciphertextBody);
        }
        return decryptAes128Gcm(keys, ciphertextBody);
    }

    /**
     * Decrypts legacy WebPush draft-04 ({@code Content-Encoding: aesgcm}) used by Telegram's
     * {@code token_type = 10} backend.
     */
    @NonNull
    public static byte[] decryptAesGcm(
            @NonNull KeyMaterial keys,
            @Nullable String encryptionHeader,
            @Nullable String cryptoKeyHeader,
            @NonNull byte[] ciphertext
    ) throws GeneralSecurityException {
        String saltB64 = parseHeaderParam(encryptionHeader, "salt");
        String dhB64 = parseHeaderParam(cryptoKeyHeader, "dh");
        if (TextUtils.isEmpty(saltB64) || TextUtils.isEmpty(dhB64)) {
            throw new GeneralSecurityException("Missing WebPush aesgcm Encryption/Crypto-Key headers");
        }
        byte[] salt = base64UrlDecode(saltB64);
        byte[] senderPublic = base64UrlDecode(dhB64);
        if (salt.length != SALT_SIZE) {
            throw new GeneralSecurityException("Invalid aesgcm salt length: " + salt.length);
        }
        if (senderPublic.length != P256_UNCOMPRESSED_SIZE || senderPublic[0] != 0x04) {
            throw new GeneralSecurityException("Invalid aesgcm sender dh key length: " + senderPublic.length);
        }

        int recordSize = DEFAULT_RECORD_SIZE;
        String rsParam = parseHeaderParam(encryptionHeader, "rs");
        if (!TextUtils.isEmpty(rsParam)) {
            try {
                int parsedRs = Integer.parseInt(rsParam);
                if (parsedRs >= 3) {
                    recordSize = parsedRs;
                }
            } catch (NumberFormatException ignored) {
            }
        }

        byte[] sharedSecret = computeEcdhSharedSecret(keys.privateKeyPkcs8, senderPublic);
        byte[] prkAuth = hkdfExpand(hkdfExtract(keys.authSecret, sharedSecret), INFO_AUTH, 32);
        byte[] context = buildAesGcmContext(keys.publicKeyUncompressed, senderPublic);
        byte[] prk = hkdfExtract(salt, prkAuth);
        byte[] cek = hkdfExpand(prk, concat(INFO_AESGCM_PREFIX, context), CEK_SIZE);
        byte[] baseNonce = hkdfExpand(prk, concat(INFO_NONCE, context), NONCE_SIZE);

        int maxCipherChunk = recordSize + GCM_TAG_BYTES;
        ByteArrayOutputStream out = new ByteArrayOutputStream(ciphertext.length);
        int offset = 0;
        long seq = 0L;
        while (offset < ciphertext.length) {
            int chunkLen = Math.min(maxCipherChunk, ciphertext.length - offset);
            if (chunkLen < 2 + GCM_TAG_BYTES) {
                throw new GeneralSecurityException("Truncated aesgcm record");
            }
            byte[] recordNonce = xorNonce(baseNonce, seq);
            byte[] plain = aesGcmDecrypt(cek, recordNonce, ciphertext, offset, chunkLen);
            if (plain.length < 2) {
                throw new GeneralSecurityException("Invalid aesgcm plaintext record");
            }
            int padLen = ((plain[0] & 0xFF) << 8) | (plain[1] & 0xFF);
            if (2 + padLen > plain.length) {
                throw new GeneralSecurityException("Invalid aesgcm padding length: " + padLen);
            }
            for (int i = 2; i < 2 + padLen; i++) {
                if (plain[i] != 0) {
                    throw new GeneralSecurityException("Non-zero aesgcm padding byte");
                }
            }
            out.write(plain, 2 + padLen, plain.length - (2 + padLen));
            offset += chunkLen;
            seq++;
        }
        return out.toByteArray();
    }

    /**
     * Decrypts modern RFC 8291 / RFC 8188 ({@code Content-Encoding: aes128gcm}) payloads.
     */
    @NonNull
    public static byte[] decryptAes128Gcm(
            @NonNull KeyMaterial keys,
            @NonNull byte[] body
    ) throws GeneralSecurityException {
        if (body.length < SALT_SIZE + 4 + 1 + P256_UNCOMPRESSED_SIZE + 1 + GCM_TAG_BYTES) {
            throw new GeneralSecurityException("Truncated aes128gcm body: " + body.length);
        }
        byte[] salt = Arrays.copyOfRange(body, 0, SALT_SIZE);
        long rsUnsigned = ((long) (body[16] & 0xFF) << 24)
                | ((long) (body[17] & 0xFF) << 16)
                | ((long) (body[18] & 0xFF) << 8)
                | (long) (body[19] & 0xFF);
        int idLen = body[20] & 0xFF;
        if (idLen != P256_UNCOMPRESSED_SIZE) {
            throw new GeneralSecurityException("Unexpected aes128gcm keyid length: " + idLen);
        }
        int headerEnd = 21 + idLen;
        if (rsUnsigned < 18L || rsUnsigned > Integer.MAX_VALUE) {
            throw new GeneralSecurityException("Invalid aes128gcm record size: " + rsUnsigned);
        }
        int recordSize = (int) rsUnsigned;
        byte[] senderPublic = Arrays.copyOfRange(body, 21, headerEnd);
        if (senderPublic[0] != 0x04) {
            throw new GeneralSecurityException("Invalid aes128gcm sender public key prefix");
        }

        byte[] sharedSecret = computeEcdhSharedSecret(keys.privateKeyPkcs8, senderPublic);
        byte[] prkKey = hkdfExtract(keys.authSecret, sharedSecret);
        byte[] keyInfo = concat(INFO_WEBPUSH_PREFIX, keys.publicKeyUncompressed, senderPublic);
        byte[] ikm = hkdfExpand(prkKey, keyInfo, 32);
        byte[] prk = hkdfExtract(salt, ikm);
        byte[] cek = hkdfExpand(prk, INFO_AES128GCM, CEK_SIZE);
        byte[] baseNonce = hkdfExpand(prk, INFO_NONCE, NONCE_SIZE);

        ByteArrayOutputStream out = new ByteArrayOutputStream(body.length - headerEnd);
        int offset = headerEnd;
        long seq = 0L;
        while (offset < body.length) {
            int remaining = body.length - offset;
            int chunkLen = Math.min(recordSize, remaining);
            boolean isFinal = (offset + chunkLen) >= body.length;
            if (chunkLen < 1 + GCM_TAG_BYTES) {
                throw new GeneralSecurityException("Truncated aes128gcm record");
            }
            byte[] recordNonce = xorNonce(baseNonce, seq);
            byte[] plain = aesGcmDecrypt(cek, recordNonce, body, offset, chunkLen);
            int delimIndex = plain.length - 1;
            while (delimIndex >= 0 && plain[delimIndex] == 0) {
                delimIndex--;
            }
            if (delimIndex < 0) {
                throw new GeneralSecurityException("Missing aes128gcm record delimiter");
            }
            byte expectedDelim = isFinal ? (byte) 0x02 : (byte) 0x01;
            if (plain[delimIndex] != expectedDelim) {
                throw new GeneralSecurityException("Unexpected aes128gcm delimiter: " + (plain[delimIndex] & 0xFF));
            }
            out.write(plain, 0, delimIndex);
            offset += chunkLen;
            seq++;
        }
        return out.toByteArray();
    }

    @Nullable
    private static KeyMaterial loadFromPreferences(@NonNull SharedPreferences prefs) {
        String priv = prefs.getString(PREF_PRIVATE_KEY_PKCS8, null);
        String pub = prefs.getString(PREF_PUBLIC_KEY_RAW, null);
        String auth = prefs.getString(PREF_AUTH_SECRET, null);
        if (TextUtils.isEmpty(priv) || TextUtils.isEmpty(pub) || TextUtils.isEmpty(auth)) {
            return null;
        }
        try {
            byte[] privBytes = base64UrlDecode(priv);
            byte[] pubBytes = base64UrlDecode(pub);
            byte[] authBytes = base64UrlDecode(auth);
            // Verify private key parses cleanly before accepting cached material.
            KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(privBytes));
            return new KeyMaterial(privBytes, pubBytes, authBytes);
        } catch (Throwable ignored) {
            return null;
        }
    }

    @NonNull
    static byte[] computeEcdhSharedSecret(@NonNull byte[] localPrivPkcs8, @NonNull byte[] remotePubUncompressed)
            throws GeneralSecurityException {
        KeyFactory kf = KeyFactory.getInstance("EC");
        PrivateKey privateKey = kf.generatePrivate(new PKCS8EncodedKeySpec(localPrivPkcs8));
        PublicKey remotePublic = decodeUncompressedPoint(kf, remotePubUncompressed);
        KeyAgreement ka = KeyAgreement.getInstance("ECDH");
        ka.init(privateKey);
        ka.doPhase(remotePublic, true);
        return toFixedLength(ka.generateSecret(), P256_COORD_SIZE);
    }

    @NonNull
    static byte[] encodeUncompressedPoint(@NonNull ECPublicKey publicKey) {
        ECPoint w = publicKey.getW();
        byte[] x = toFixedLength(w.getAffineX().toByteArray(), P256_COORD_SIZE);
        byte[] y = toFixedLength(w.getAffineY().toByteArray(), P256_COORD_SIZE);
        byte[] result = new byte[P256_UNCOMPRESSED_SIZE];
        result[0] = 0x04;
        System.arraycopy(x, 0, result, 1, P256_COORD_SIZE);
        System.arraycopy(y, 0, result, 1 + P256_COORD_SIZE, P256_COORD_SIZE);
        return result;
    }

    @NonNull
    private static PublicKey decodeUncompressedPoint(@NonNull KeyFactory kf, @NonNull byte[] uncompressed)
            throws GeneralSecurityException {
        if (uncompressed.length != P256_UNCOMPRESSED_SIZE || uncompressed[0] != 0x04) {
            throw new GeneralSecurityException("Invalid uncompressed P-256 point");
        }
        BigInteger x = new BigInteger(1, Arrays.copyOfRange(uncompressed, 1, 1 + P256_COORD_SIZE));
        BigInteger y = new BigInteger(1, Arrays.copyOfRange(uncompressed, 1 + P256_COORD_SIZE, P256_UNCOMPRESSED_SIZE));
        ECParameterSpec params = getP256Params();
        return kf.generatePublic(new ECPublicKeySpec(new ECPoint(x, y), params));
    }

    private static volatile ECParameterSpec cachedP256Params;

    @NonNull
    private static ECParameterSpec getP256Params() throws GeneralSecurityException {
        ECParameterSpec params = cachedP256Params;
        if (params != null) {
            return params;
        }
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("EC");
        kpg.initialize(new ECGenParameterSpec("secp256r1"));
        ECPublicKey pub = (ECPublicKey) kpg.generateKeyPair().getPublic();
        params = pub.getParams();
        cachedP256Params = params;
        return params;
    }

    @NonNull
    static byte[] buildAesGcmContext(@NonNull byte[] receiverPub65, @NonNull byte[] senderPub65) {
        byte[] out = new byte[CONTEXT_P256_PREFIX.length + 2 + receiverPub65.length + 2 + senderPub65.length];
        int pos = 0;
        System.arraycopy(CONTEXT_P256_PREFIX, 0, out, pos, CONTEXT_P256_PREFIX.length);
        pos += CONTEXT_P256_PREFIX.length;
        out[pos++] = (byte) ((receiverPub65.length >>> 8) & 0xFF);
        out[pos++] = (byte) (receiverPub65.length & 0xFF);
        System.arraycopy(receiverPub65, 0, out, pos, receiverPub65.length);
        pos += receiverPub65.length;
        out[pos++] = (byte) ((senderPub65.length >>> 8) & 0xFF);
        out[pos++] = (byte) (senderPub65.length & 0xFF);
        System.arraycopy(senderPub65, 0, out, pos, senderPub65.length);
        return out;
    }

    @NonNull
    static byte[] hkdfExtract(@Nullable byte[] salt, @NonNull byte[] ikm) throws GeneralSecurityException {
        byte[] effectiveSalt = (salt == null || salt.length == 0) ? new byte[32] : salt;
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(effectiveSalt, "HmacSHA256"));
        return mac.doFinal(ikm);
    }

    @NonNull
    static byte[] hkdfExpand(@NonNull byte[] prk, @NonNull byte[] info, int length) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(prk, "HmacSHA256"));
        byte[] result = new byte[length];
        byte[] previous = new byte[0];
        int offset = 0;
        int counter = 1;
        while (offset < length) {
            mac.reset();
            mac.update(previous);
            mac.update(info);
            mac.update((byte) counter);
            previous = mac.doFinal();
            int copy = Math.min(previous.length, length - offset);
            System.arraycopy(previous, 0, result, offset, copy);
            offset += copy;
            counter++;
        }
        return result;
    }

    @NonNull
    private static byte[] aesGcmDecrypt(
            @NonNull byte[] cek,
            @NonNull byte[] nonce,
            @NonNull byte[] input,
            int offset,
            int length
    ) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(cek, "AES"), new GCMParameterSpec(GCM_TAG_BITS, nonce));
        return cipher.doFinal(input, offset, length);
    }

    @NonNull
    static byte[] xorNonce(@NonNull byte[] baseNonce, long seq) {
        byte[] nonce = Arrays.copyOf(baseNonce, baseNonce.length);
        for (int i = 0; i < 6; i++) {
            int shift = (5 - i) * 8;
            nonce[nonce.length - 6 + i] ^= (byte) ((seq >>> shift) & 0xFF);
        }
        return nonce;
    }

    @Nullable
    static String parseHeaderParam(@Nullable String header, @NonNull String key) {
        if (TextUtils.isEmpty(header)) {
            return null;
        }
        String[] parts = header.split("[,;]");
        for (String rawPart : parts) {
            String part = rawPart.trim();
            int eq = part.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String name = part.substring(0, eq).trim();
            if (key.equalsIgnoreCase(name)) {
                String value = part.substring(eq + 1).trim();
                if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
                    value = value.substring(1, value.length() - 1);
                }
                return value;
            }
        }
        return null;
    }

    @NonNull
    public static String base64UrlEncode(@NonNull byte[] data) {
        return Base64.encodeToString(data, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
    }

    @NonNull
    public static byte[] base64UrlDecode(@NonNull String input) {
        String normalized = input.trim();
        // Accept standard base64 or base64url interchangeably.
        int flags = (normalized.indexOf('+') >= 0 || normalized.indexOf('/') >= 0)
                ? Base64.DEFAULT
                : Base64.URL_SAFE;
        return Base64.decode(normalized, flags);
    }

    @NonNull
    private static byte[] toFixedLength(@NonNull byte[] input, int targetLen) {
        if (input.length == targetLen) {
            return input;
        }
        byte[] out = new byte[targetLen];
        if (input.length > targetLen) {
            System.arraycopy(input, input.length - targetLen, out, 0, targetLen);
        } else {
            System.arraycopy(input, 0, out, targetLen - input.length, input.length);
        }
        return out;
    }

    @NonNull
    private static byte[] concat(@NonNull byte[]... arrays) {
        int total = 0;
        for (byte[] a : arrays) {
            total += a.length;
        }
        byte[] out = new byte[total];
        int pos = 0;
        for (byte[] a : arrays) {
            System.arraycopy(a, 0, out, pos, a.length);
            pos += a.length;
        }
        return out;
    }
}
