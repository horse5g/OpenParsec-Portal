package com.example.parsecdemo;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import java.security.*;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.security.spec.ECGenParameterSpec;
import java.util.Locale;
import javax.net.ssl.*;

/** Self-signed, mutually authenticated device identities. Pairing requires a visual match. */
final class DualSenseTls {
    private static final String KEY = "portal-controller-tls";

    static synchronized SSLContext context(String pin, boolean pairing) throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (!store.containsAlias(KEY)) {
            KeyPairGenerator keys = KeyPairGenerator.getInstance("EC", "AndroidKeyStore");
            keys.initialize(new KeyGenParameterSpec.Builder(KEY, KeyProperties.PURPOSE_SIGN |
                    KeyProperties.PURPOSE_VERIFY).setAlgorithmParameterSpec(new ECGenParameterSpec("secp256r1"))
                    // Android Conscrypt supplies its own TLS handshake digest to KeyStore.
                    .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA384,
                            KeyProperties.DIGEST_SHA512).build());
            keys.generateKeyPair();
        }
        KeyManagerFactory km = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        km.init(store, null);
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(km.getKeyManagers(), new TrustManager[]{new X509TrustManager() {
            public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
            public void checkServerTrusted(X509Certificate[] c, String type) throws CertificateException {
                throw new CertificateException();
            }
            public void checkClientTrusted(X509Certificate[] c, String type) throws CertificateException {
                if (c == null || c.length != 1 || (!pairing && !digest(c[0].getEncoded()).equals(pin)))
                    throw new CertificateException("PC not paired");
            }
        }}, null);
        return ctx;
    }

    static String digest(byte[]... parts) {
        try {
            MessageDigest hash = MessageDigest.getInstance("SHA-256");
            for (byte[] p : parts) hash.update(p);
            StringBuilder s = new StringBuilder();
            for (byte b : hash.digest()) s.append(String.format(Locale.ROOT, "%02X", b & 255));
            return s.toString();
        } catch (NoSuchAlgorithmException e) { throw new AssertionError(e); }
    }
}
