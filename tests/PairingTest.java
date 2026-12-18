package com.lumen.capture.adb;

import java.io.DataInputStream;
import java.io.File;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.Arrays;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/** Checks the pieces of wireless pairing that can be checked without a headset. */
public final class PairingTest {
    private static int checks;

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        checks++;
    }

    private static byte[] hex(String text) {
        byte[] out = new byte[text.length() / 2];
        for (int i = 0; i < out.length; i++) out[i] = (byte) Integer.parseInt(text.substring(2 * i, 2 * i + 2), 16);
        return out;
    }

    private static String hex(byte[] data) {
        return String.format("%0" + data.length * 2 + "x", new BigInteger(1, data));
    }

    public static void main(String[] args) throws Exception {
        // RFC 7748, section 5.2
        byte[] out = Tls13.x25519(
                hex("a546e36bf0527c9d3b16154b82465edd62144c0ac1fc5a18506a2244ba449ac4"),
                hex("e6db6867583030db3594c1a424b15f7c726624ec26b3353b10a903a6d0ab1c4c"));
        check(hex(out).equals("c3da55379de9c6908e94ea4df28d084f32eccf03491c71f754b4075577a28552"), "X25519 vector");

        // The fixed points must be the ones BoringSSL, and so adbd, uses.
        check(hex(Spake2.M.encode()).equals("5ada7e4bf6ddd9adb6626d32131c6b5c51a1e347a3478f53cfcf441b88eed12e"),
                "point M " + hex(Spake2.M.encode()));
        check(hex(Spake2.N.encode()).equals("10e3df0ae37d8e7a99b5fe74b44672103dbddcbd06af680d71329a11693bc778"),
                "point N " + hex(Spake2.N.encode()));

        SecureRandom random = new SecureRandom();
        for (int i = 0; i < 4; i++) {
            byte[] password = ("12345" + i).getBytes(StandardCharsets.US_ASCII);
            Spake2 client = new Spake2(true, password, random);
            Spake2 server = new Spake2(false, password, random);
            check(Arrays.equals(client.process(server.message()), server.process(client.message())), "same code");
        }
        Spake2 right = new Spake2(true, "111111".getBytes(), random);
        Spake2 wrong = new Spake2(false, "111112".getBytes(), random);
        check(!Arrays.equals(right.process(wrong.message()), wrong.process(right.message())), "different code");

        tls();
        System.out.println("Pairing: " + checks + " checks passed");
    }

    /** Handshake, client certificate and data in both directions against Java's own TLS server. */
    private static void tls() throws Exception {
        File dir = new File(System.getProperty("java.io.tmpdir"), "lumen-pairing-test");
        dir.mkdirs();
        AdbKey serverKey = AdbKey.loadOrCreate(new File(dir, "server.pk8"));
        final AdbKey clientKey = AdbKey.loadOrCreate(new File(dir, "client.pk8"));

        KeyStore store = KeyStore.getInstance("PKCS12");
        store.load(null, null);
        store.setKeyEntry("server", serverKey.privateKey, new char[0],
                new Certificate[] {serverKey.certificate()});
        KeyManagerFactory keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        keys.init(store, new char[0]);
        final X509Certificate[][] seen = new X509Certificate[1][];
        TrustManager trust = new X509TrustManager() {
            @Override public void checkClientTrusted(X509Certificate[] chain, String type) { seen[0] = chain; }
            @Override public void checkServerTrusted(X509Certificate[] chain, String type) { }
            @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
        };
        SSLContext context = SSLContext.getInstance("TLSv1.3");
        context.init(keys.getKeyManagers(), new TrustManager[] {trust}, null);

        final byte[] big = new byte[50000];
        new SecureRandom().nextBytes(big);
        try (SSLServerSocket server = (SSLServerSocket) context.getServerSocketFactory()
                .createServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            server.setNeedClientAuth(true);
            final Throwable[] failed = new Throwable[1];
            Thread echo = new Thread(() -> {
                try (SSLSocket socket = (SSLSocket) server.accept()) {
                    socket.setSoTimeout(10000);
                    byte[] received = new byte[big.length];
                    new DataInputStream(socket.getInputStream()).readFully(received);
                    OutputStream reply = socket.getOutputStream();
                    reply.write(received);
                    reply.flush();
                } catch (Throwable e) {
                    failed[0] = e;
                }
            });
            echo.start();
            try (Socket socket = new Socket("127.0.0.1", server.getLocalPort())) {
                socket.setSoTimeout(10000);
                Tls13 tls = Tls13.connect(socket.getInputStream(), socket.getOutputStream(),
                        clientKey.certificate(), clientKey.privateKey);
                tls.write(big);
                byte[] back = new byte[big.length];
                tls.readFully(back);
                check(Arrays.equals(big, back), "TLS data round trip");
                check(tls.exportKeyingMaterial("adb-label\0", 64).length == 64, "exporter length");
            }
            echo.join(10000);
            check(failed[0] == null, "TLS server: " + failed[0]);
            check(seen[0] != null && seen[0][0].equals(clientKey.certificate()), "client certificate sent");
        }
    }
}
