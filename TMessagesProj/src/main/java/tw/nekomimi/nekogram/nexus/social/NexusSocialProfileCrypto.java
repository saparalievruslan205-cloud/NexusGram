package tw.nekomimi.nekogram.nexus.social;

import android.util.Base64;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;

/**
 * Pure JCA P-256 ECDSA identity and request signing helper for Nexus Social Profile Sync.
 * Matches {@code profile-sync/vercel/lib/auth.js} canonical signature format.
 */
public final class NexusSocialProfileCrypto {

    private static final char[] HEX = "0123456789abcdef".toCharArray();

    public static final class DeviceIdentity {
        @NonNull public final String publicKeySpkiB64u;
        @NonNull public final String privateKeyPkcs8B64u;

        public DeviceIdentity(@NonNull String publicKeySpkiB64u, @NonNull String privateKeyPkcs8B64u) {
            this.publicKeySpkiB64u = publicKeySpkiB64u;
            this.privateKeyPkcs8B64u = privateKeyPkcs8B64u;
        }
    }

    private NexusSocialProfileCrypto() {
    }

    @NonNull
    public static DeviceIdentity generateIdentity() throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("EC");
        kpg.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair kp = kpg.generateKeyPair();
        String pub = base64UrlEncode(kp.getPublic().getEncoded());
        String priv = base64UrlEncode(kp.getPrivate().getEncoded());
        return new DeviceIdentity(pub, priv);
    }

    @NonNull
    public static byte[] sha256(@Nullable byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            if (data != null && data.length > 0) {
                md.update(data);
            }
            return md.digest();
        } catch (Throwable e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    @NonNull
    public static String sha256Hex(@Nullable byte[] data) {
        return toHex(sha256(data));
    }

    @NonNull
    public static String shortSha256Hex(@Nullable byte[] data) {
        String full = sha256Hex(data);
        return full.length() >= 24 ? full.substring(0, 24) : full;
    }

    @NonNull
    public static String buildCanonicalMessage(
            @NonNull String method,
            @NonNull String canonicalPath,
            long userId,
            long timestampSec,
            @Nullable byte[] bodyBytes) {
        return method.toUpperCase(java.util.Locale.US)
                + "\n" + canonicalPath
                + "\n" + userId
                + "\n" + timestampSec
                + "\n" + sha256Hex(bodyBytes);
    }

    @NonNull
    public static String signRequest(
            @NonNull DeviceIdentity identity,
            @NonNull String method,
            @NonNull String canonicalPath,
            long userId,
            long timestampSec,
            @Nullable byte[] bodyBytes) throws Exception {
        byte[] pkcs8 = base64UrlDecode(identity.privateKeyPkcs8B64u);
        PrivateKey privateKey = KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(pkcs8));
        String message = buildCanonicalMessage(method, canonicalPath, userId, timestampSec, bodyBytes);
        Signature sig = Signature.getInstance("SHA256withECDSA");
        sig.initSign(privateKey);
        sig.update(message.getBytes(StandardCharsets.UTF_8));
        return base64UrlEncode(sig.sign());
    }

    @NonNull
    public static String base64UrlEncode(@NonNull byte[] bytes) {
        return Base64.encodeToString(bytes, Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP);
    }

    @NonNull
    public static byte[] base64UrlDecode(@NonNull String s) {
        return Base64.decode(s, Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP);
    }

    @NonNull
    private static String toHex(@NonNull byte[] bytes) {
        char[] out = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            int v = bytes[i] & 0xFF;
            out[i * 2] = HEX[v >>> 4];
            out[i * 2 + 1] = HEX[v & 0x0F];
        }
        return new String(out);
    }
}
