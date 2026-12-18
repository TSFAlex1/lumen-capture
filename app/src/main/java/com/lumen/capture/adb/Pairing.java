package com.lumen.capture.adb;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * The client side of "Pair device with pairing code": it gives adbd this app's public key,
 * protected by the six digits shown in the headset's settings.
 */
public final class Pairing {
    private static final int SPAKE2_MESSAGE = 0, PEER_INFO = 1;
    private static final int PEER_INFO_SIZE = 8192;

    private Pairing() { }

    public static void pair(String host, int port, String code, AdbKey key)
            throws IOException, GeneralSecurityException {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), 3000);
            socket.setSoTimeout(10000);
            Tls13 tls = Tls13.connect(socket.getInputStream(), socket.getOutputStream(),
                    key.certificate(), key.privateKey);

            // The password is the code plus keying material only this TLS session has.
            byte[] digits = code.getBytes(StandardCharsets.US_ASCII);
            byte[] exported = tls.exportKeyingMaterial("adb-label\0", 64);
            byte[] password = Arrays.copyOf(digits, digits.length + exported.length);
            System.arraycopy(exported, 0, password, digits.length, exported.length);

            Spake2 spake = new Spake2(true, password, new SecureRandom());
            send(tls, SPAKE2_MESSAGE, spake.message());
            byte[] shared = spake.process(receive(tls, SPAKE2_MESSAGE));
            byte[] aes = Tls13.expand(Tls13.hmac(new byte[32], shared),
                    "adb pairing_auth aes-128-gcm key".getBytes(StandardCharsets.US_ASCII), 16);

            byte[] info = new byte[PEER_INFO_SIZE];
            byte[] publicKey = key.adbPublicKey();
            System.arraycopy(publicKey, 0, info, 1, publicKey.length); // info[0] = 0: an RSA public key
            send(tls, PEER_INFO, gcm(Cipher.ENCRYPT_MODE, aes, info));
            try {
                gcm(Cipher.DECRYPT_MODE, aes, receive(tls, PEER_INFO));
            } catch (IOException | GeneralSecurityException e) {
                throw new IOException("That code did not match. Check the six digits and try again", e);
            }
        }
    }

    /** Each direction sends one encrypted message, so its counter nonce is always zero. */
    private static byte[] gcm(int mode, byte[] key, byte[] data) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, new byte[12]));
        return cipher.doFinal(data);
    }

    private static void send(Tls13 tls, int type, byte[] payload) throws IOException, GeneralSecurityException {
        tls.write(ByteBuffer.allocate(6 + payload.length)
                .put((byte) 1).put((byte) type).putInt(payload.length).put(payload).array());
    }

    private static byte[] receive(Tls13 tls, int type) throws IOException, GeneralSecurityException {
        byte[] header = new byte[6];
        tls.readFully(header);
        int size = ByteBuffer.wrap(header, 2, 4).getInt();
        if (header[0] != 1 || header[1] != type || size <= 0 || size > PEER_INFO_SIZE * 2) {
            throw new IOException("Unexpected pairing reply");
        }
        byte[] payload = new byte[size];
        tls.readFully(payload);
        return payload;
    }
}
