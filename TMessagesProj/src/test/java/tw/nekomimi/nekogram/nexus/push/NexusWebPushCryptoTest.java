package tw.nekomimi.nekogram.nexus.push;

import android.app.Application;
import android.content.Context;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.telegram.messenger.ApplicationLoader;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, manifest = Config.NONE, application = Application.class)
public class NexusWebPushCryptoTest {

    private Application app;

    @Before
    public void setUp() {
        app = RuntimeEnvironment.getApplication();
        ApplicationLoader.applicationContext = app;
        app.getSharedPreferences(NexusPushConfig.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit();
        NexusWebPushCrypto.resetCacheForTests();
    }

    @After
    public void tearDown() {
        NexusWebPushCrypto.resetCacheForTests();
    }

    @Test
    public void keyMaterialPersistsAcrossCacheResetAndBuildsValidSubscriptionJson() throws Exception {
        NexusWebPushCrypto.KeyMaterial first = NexusWebPushCrypto.getOrCreateKeyMaterial(app);
        assertNotNull(first);
        assertEquals(65, first.publicKeyUncompressed.length);
        assertEquals(0x04, first.publicKeyUncompressed[0] & 0xFF);
        assertEquals(16, first.authSecret.length);

        NexusWebPushCrypto.resetCacheForTests();
        NexusWebPushCrypto.KeyMaterial reloaded = NexusWebPushCrypto.getOrCreateKeyMaterial(app);
        assertNotNull(reloaded);
        assertEquals(first.p256dhBase64Url, reloaded.p256dhBase64Url);
        assertEquals(first.authBase64Url, reloaded.authBase64Url);
        assertArrayEquals(first.privateKeyPkcs8, reloaded.privateKeyPkcs8);

        String subJson = NexusWebPushCrypto.buildSubscriptionJson("https://relay.example.com/v1/fcm/abc", reloaded);
        JSONObject parsed = new JSONObject(subJson);
        assertEquals("https://relay.example.com/v1/fcm/abc", parsed.getString("endpoint"));
        JSONObject keys = parsed.getJSONObject("keys");
        assertEquals(reloaded.p256dhBase64Url, keys.getString("p256dh"));
        assertEquals(reloaded.authBase64Url, keys.getString("auth"));
    }

    @Test
    public void decryptsAesGcmDraft04TelegramPayloadWithPaddingAndComplexHeaders() throws Exception {
        NexusWebPushCrypto.KeyMaterial receiver = NexusWebPushCrypto.generateKeyMaterial();
        String originalJson = "{\"data\":{\"loc_key\":\"MESSAGE_TEXT\",\"loc_args\":[\"Alice\",\"Привет, мир!\"],\"user_id\":123456,\"custom\":{\"from_id\":987654,\"msg_id\":42}}}";
        byte[] plaintext = originalJson.getBytes(StandardCharsets.UTF_8);

        EncryptedAesGcm encrypted = encryptAesGcmDraft04(receiver, plaintext, 17);
        String encryptionHeader = "keyid=p256dh;salt=" + NexusWebPushCrypto.base64UrlEncode(encrypted.salt) + ";rs=4096";
        String cryptoKeyHeader = "keyid=p256dh;dh=" + NexusWebPushCrypto.base64UrlEncode(encrypted.senderPublic) + ",p256ecdsa=dummy";

        byte[] decrypted = NexusWebPushCrypto.decrypt(
                receiver,
                "aesgcm",
                encryptionHeader,
                cryptoKeyHeader,
                encrypted.ciphertext
        );
        assertEquals(originalJson, new String(decrypted, StandardCharsets.UTF_8));

        // Auto-detect without Content-Encoding header
        byte[] autoDecrypted = NexusWebPushCrypto.decrypt(
                receiver,
                null,
                encryptionHeader,
                cryptoKeyHeader,
                encrypted.ciphertext
        );
        assertEquals(originalJson, new String(autoDecrypted, StandardCharsets.UTF_8));
    }

    @Test
    public void rejectsTamperedAesGcmCiphertext() throws Exception {
        NexusWebPushCrypto.KeyMaterial receiver = NexusWebPushCrypto.generateKeyMaterial();
        EncryptedAesGcm encrypted = encryptAesGcmDraft04(receiver, "secret message".getBytes(StandardCharsets.UTF_8), 4);
        byte[] tampered = Arrays.copyOf(encrypted.ciphertext, encrypted.ciphertext.length);
        tampered[tampered.length - 1] ^= 0x01;

        try {
            NexusWebPushCrypto.decryptAesGcm(
                    receiver,
                    "salt=" + NexusWebPushCrypto.base64UrlEncode(encrypted.salt),
                    "dh=" + NexusWebPushCrypto.base64UrlEncode(encrypted.senderPublic),
                    tampered
            );
            fail("Expected GeneralSecurityException on tampered ciphertext");
        } catch (GeneralSecurityException expected) {
            assertTrue(expected.getMessage() == null || !expected.getMessage().isEmpty());
        }
    }

    @Test
    public void decryptsAes128GcmRfc8291RoundTrip() throws Exception {
        NexusWebPushCrypto.KeyMaterial receiver = NexusWebPushCrypto.generateKeyMaterial();
        String original = "{\"loc_key\":\"CHAT_MESSAGE_TEXT\",\"loc_args\":[\"Bob\",\"Group\",\"Hello RFC 8291\"],\"user_id\":999}";
        byte[] body = encryptAes128GcmRfc8291(receiver, original.getBytes(StandardCharsets.UTF_8), 11);

        byte[] decrypted = NexusWebPushCrypto.decrypt(receiver, "aes128gcm", null, null, body);
        assertEquals(original, new String(decrypted, StandardCharsets.UTF_8));
    }

    @Test
    public void decryptsRfc8291Section5TestVectorComponents() throws Exception {
        // Official RFC 8291 Appendix A test vector ("When I grow up, I want to be a watermelon").
        byte[] uaPublic = NexusWebPushCrypto.base64UrlDecode(
                "BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4");
        byte[] asPublic = NexusWebPushCrypto.base64UrlDecode(
                "BP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A8");
        byte[] authSecret = NexusWebPushCrypto.base64UrlDecode("BTBZMqHH6r4Tts7J_aSIgg");
        byte[] salt = NexusWebPushCrypto.base64UrlDecode("DGv6ra1nlYgDCS1FRnbzlw");
        byte[] sharedSecret = NexusWebPushCrypto.base64UrlDecode("kyrL1jIIOHEzg3sM2ZWRHDRB62YACZhhSlknJ672kSs");
        byte[] expectedPrkKey = NexusWebPushCrypto.base64UrlDecode("Snr3JMxaHVDXHWJn5wdC52WjpCtd2EIEGBykDcZW32k");
        byte[] expectedIkm = NexusWebPushCrypto.base64UrlDecode("S4lYMb_L0FxCeq0WhDx813KgSYqU26kOyzWUdsXYyrg");
        byte[] expectedPrk = NexusWebPushCrypto.base64UrlDecode("09_eUZGrsvxChDCGRCdkLiDXrReGOEVeSCdCcPBSJSc");
        byte[] expectedCek = NexusWebPushCrypto.base64UrlDecode("oIhVW04MRdy2XN9CiKLxTg");
        byte[] expectedNonce = NexusWebPushCrypto.base64UrlDecode("4h_95klXJ5E_qnoN");

        byte[] prkKey = NexusWebPushCrypto.hkdfExtract(authSecret, sharedSecret);
        assertArrayEquals(expectedPrkKey, prkKey);

        byte[] prefix = "WebPush: info\0".getBytes(StandardCharsets.US_ASCII);
        byte[] keyInfo = new byte[prefix.length + uaPublic.length + asPublic.length];
        System.arraycopy(prefix, 0, keyInfo, 0, prefix.length);
        System.arraycopy(uaPublic, 0, keyInfo, prefix.length, uaPublic.length);
        System.arraycopy(asPublic, 0, keyInfo, prefix.length + uaPublic.length, asPublic.length);

        byte[] ikm = NexusWebPushCrypto.hkdfExpand(prkKey, keyInfo, 32);
        assertArrayEquals(expectedIkm, ikm);

        byte[] prk = NexusWebPushCrypto.hkdfExtract(salt, ikm);
        assertArrayEquals(expectedPrk, prk);

        byte[] cek = NexusWebPushCrypto.hkdfExpand(prk, "Content-Encoding: aes128gcm\0".getBytes(StandardCharsets.US_ASCII), 16);
        byte[] nonce = NexusWebPushCrypto.hkdfExpand(prk, "Content-Encoding: nonce\0".getBytes(StandardCharsets.US_ASCII), 12);

        assertArrayEquals(expectedCek, cek);
        assertArrayEquals(expectedNonce, nonce);
    }

    private static final class EncryptedAesGcm {
        final byte[] salt;
        final byte[] senderPublic;
        final byte[] ciphertext;

        EncryptedAesGcm(byte[] salt, byte[] senderPublic, byte[] ciphertext) {
            this.salt = salt;
            this.senderPublic = senderPublic;
            this.ciphertext = ciphertext;
        }
    }

    private static EncryptedAesGcm encryptAesGcmDraft04(
            NexusWebPushCrypto.KeyMaterial receiver,
            byte[] plaintext,
            int paddingBytes
    ) throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("EC");
        kpg.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair senderPair = kpg.generateKeyPair();
        byte[] senderPub = NexusWebPushCrypto.encodeUncompressedPoint((ECPublicKey) senderPair.getPublic());
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);

        byte[] sharedSecret = NexusWebPushCrypto.computeEcdhSharedSecret(
                senderPair.getPrivate().getEncoded(),
                receiver.publicKeyUncompressed
        );
        byte[] prkAuth = NexusWebPushCrypto.hkdfExpand(
                NexusWebPushCrypto.hkdfExtract(receiver.authSecret, sharedSecret),
                "Content-Encoding: auth\0".getBytes(StandardCharsets.US_ASCII),
                32
        );
        byte[] context = NexusWebPushCrypto.buildAesGcmContext(receiver.publicKeyUncompressed, senderPub);
        byte[] prk = NexusWebPushCrypto.hkdfExtract(salt, prkAuth);

        byte[] aesInfo = concat("Content-Encoding: aesgcm\0".getBytes(StandardCharsets.US_ASCII), context);
        byte[] nonceInfo = concat("Content-Encoding: nonce\0".getBytes(StandardCharsets.US_ASCII), context);
        byte[] cek = NexusWebPushCrypto.hkdfExpand(prk, aesInfo, 16);
        byte[] nonce = NexusWebPushCrypto.hkdfExpand(prk, nonceInfo, 12);

        ByteArrayOutputStream record = new ByteArrayOutputStream();
        record.write((paddingBytes >>> 8) & 0xFF);
        record.write(paddingBytes & 0xFF);
        for (int i = 0; i < paddingBytes; i++) {
            record.write(0);
        }
        record.write(plaintext);

        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(cek, "AES"), new GCMParameterSpec(128, nonce));
        byte[] ciphertext = cipher.doFinal(record.toByteArray());
        return new EncryptedAesGcm(salt, senderPub, ciphertext);
    }

    private static byte[] encryptAes128GcmRfc8291(
            NexusWebPushCrypto.KeyMaterial receiver,
            byte[] plaintext,
            int trailingZeroPadding
    ) throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("EC");
        kpg.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair senderPair = kpg.generateKeyPair();
        byte[] senderPub = NexusWebPushCrypto.encodeUncompressedPoint((ECPublicKey) senderPair.getPublic());
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);

        byte[] sharedSecret = NexusWebPushCrypto.computeEcdhSharedSecret(
                senderPair.getPrivate().getEncoded(),
                receiver.publicKeyUncompressed
        );
        byte[] prkKey = NexusWebPushCrypto.hkdfExtract(receiver.authSecret, sharedSecret);
        byte[] keyInfo = concat("WebPush: info\0".getBytes(StandardCharsets.US_ASCII), receiver.publicKeyUncompressed, senderPub);
        byte[] ikm = NexusWebPushCrypto.hkdfExpand(prkKey, keyInfo, 32);
        byte[] prk = NexusWebPushCrypto.hkdfExtract(salt, ikm);
        byte[] cek = NexusWebPushCrypto.hkdfExpand(prk, "Content-Encoding: aes128gcm\0".getBytes(StandardCharsets.US_ASCII), 16);
        byte[] nonce = NexusWebPushCrypto.hkdfExpand(prk, "Content-Encoding: nonce\0".getBytes(StandardCharsets.US_ASCII), 12);

        ByteArrayOutputStream record = new ByteArrayOutputStream();
        record.write(plaintext);
        record.write(0x02);
        for (int i = 0; i < trailingZeroPadding; i++) {
            record.write(0);
        }

        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(cek, "AES"), new GCMParameterSpec(128, nonce));
        byte[] ciphertext = cipher.doFinal(record.toByteArray());

        int rs = 4096;
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(salt);
        body.write((rs >>> 24) & 0xFF);
        body.write((rs >>> 16) & 0xFF);
        body.write((rs >>> 8) & 0xFF);
        body.write(rs & 0xFF);
        body.write(senderPub.length);
        body.write(senderPub);
        body.write(ciphertext);
        return body.toByteArray();
    }

    private static byte[] concat(byte[]... parts) {
        int len = 0;
        for (byte[] p : parts) len += p.length;
        byte[] out = new byte[len];
        int pos = 0;
        for (byte[] p : parts) {
            System.arraycopy(p, 0, out, pos, p.length);
            pos += p.length;
        }
        return out;
    }
}
