package com.lumen.capture.adb;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.X509Certificate;
import java.security.spec.MGF1ParameterSpec;
import java.security.spec.PSSParameterSpec;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Just enough of a TLS 1.3 client for wireless-debugging pairing (RFC 8446, X25519,
 * AES-128-GCM-SHA256, RSA client certificate). It exists because pairing needs exported
 * keying material, which Android does not offer to apps. The server certificate is not
 * checked: SPAKE2 over the exported material is what proves who is at the other end.
 */
final class Tls13 {
    private static final int ALERT = 21, HANDSHAKE = 22, DATA = 23, CHANGE_CIPHER = 20;

    private final DataInputStream in;
    private final OutputStream out;
    private final ByteArrayOutputStream transcript = new ByteArrayOutputStream();
    private Keys readKeys, writeKeys;
    private byte[] exporterSecret;
    private byte[] pending = new byte[0];
    private int pendingAt;
    private byte[] handshakeBuffer = new byte[0];
    private int recordType;

    /** One direction's traffic secret and the key, IV and record counter made from it. */
    private static final class Keys {
        final byte[] secret, key, iv;
        long sequence;

        Keys(byte[] secret) throws GeneralSecurityException {
            this.secret = secret;
            key = expandLabel(secret, "key", new byte[0], 16);
            iv = expandLabel(secret, "iv", new byte[0], 12);
        }

        byte[] crypt(int mode, byte[] aad, byte[] input, int offset, int length) throws GeneralSecurityException {
            byte[] nonce = iv.clone();
            for (int i = 0; i < 8; i++) nonce[11 - i] ^= (byte) (sequence >>> (8 * i));
            sequence++;
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
            cipher.updateAAD(aad);
            return cipher.doFinal(input, offset, length);
        }
    }

    private Tls13(InputStream in, OutputStream out) {
        this.in = new DataInputStream(in);
        this.out = out;
    }

    static Tls13 connect(InputStream in, OutputStream out, X509Certificate certificate, PrivateKey key)
            throws IOException, GeneralSecurityException {
        Tls13 tls = new Tls13(in, out);
        tls.handshake(certificate, key);
        return tls;
    }

    private void handshake(X509Certificate certificate, PrivateKey key) throws IOException, GeneralSecurityException {
        SecureRandom random = new SecureRandom();
        byte[] scalar = new byte[32];
        random.nextBytes(scalar);
        byte[] basePoint = new byte[32];
        basePoint[0] = 9;
        sendClientHello(random, x25519(scalar, basePoint));

        byte[] serverHello = nextHandshake(2);
        byte[] serverShare = readServerHello(serverHello);
        byte[] zero = new byte[32];
        byte[] early = hmac(zero, zero);
        byte[] shared = hmac(deriveSecret(early, "derived", new byte[0]), x25519(scalar, serverShare));
        byte[] hello = transcript.toByteArray();
        Keys clientHandshake = new Keys(deriveSecret(shared, "c hs traffic", hello));
        Keys serverHandshake = new Keys(deriveSecret(shared, "s hs traffic", hello));
        readKeys = serverHandshake;

        byte[] requestContext = null;
        while (true) {
            byte[] before = transcript.toByteArray();
            byte[] message = nextHandshake(-1);
            int type = message[0] & 0xff;
            if (type == 13) { // CertificateRequest
                requestContext = Arrays.copyOfRange(message, 5, 5 + (message[4] & 0xff));
            } else if (type == 20) { // Finished
                byte[] expected = finished(serverHandshake.secret, before);
                if (!MessageDigest.isEqual(expected, Arrays.copyOfRange(message, 4, message.length))) {
                    throw new IOException("TLS check failed");
                }
                break;
            } else if (type != 8 && type != 11 && type != 15) { // EncryptedExtensions, Certificate, Verify
                throw new IOException("Unexpected TLS message " + type);
            }
        }

        byte[] master = hmac(deriveSecret(shared, "derived", new byte[0]), zero);
        byte[] toServerFinished = transcript.toByteArray();
        Keys serverData = new Keys(deriveSecret(master, "s ap traffic", toServerFinished));
        Keys clientData = new Keys(deriveSecret(master, "c ap traffic", toServerFinished));
        exporterSecret = deriveSecret(master, "exp master", toServerFinished);

        writeKeys = clientHandshake;
        if (requestContext != null) {
            sendCertificate(requestContext, certificate);
            sendCertificateVerify(key);
        }
        sendHandshake(20, finished(clientHandshake.secret, transcript.toByteArray()));
        readKeys = serverData;
        writeKeys = clientData;
    }

    private void sendClientHello(SecureRandom random, byte[] share) throws IOException, GeneralSecurityException {
        byte[] nonce = new byte[32];
        random.nextBytes(nonce);
        ByteArrayOutputStream extensions = new ByteArrayOutputStream();
        extension(extensions, 43, new byte[] {2, 3, 4});                       // TLS 1.3 only
        extension(extensions, 10, new byte[] {0, 2, 0, 29});                   // x25519
        extension(extensions, 13, new byte[] {0, 8, 8, 4, 8, 5, 8, 6, 4, 1});  // RSA (4,1: certificates only)
        ByteArrayOutputStream keyShare = new ByteArrayOutputStream();
        number(keyShare, 36, 2);
        number(keyShare, 29, 2);
        number(keyShare, 32, 2);
        keyShare.write(share);
        extension(extensions, 51, keyShare.toByteArray());

        ByteArrayOutputStream body = new ByteArrayOutputStream();
        number(body, 0x0303, 2);
        body.write(nonce);
        body.write(0);              // no legacy session id
        number(body, 2, 2);
        number(body, 0x1301, 2);    // TLS_AES_128_GCM_SHA256
        body.write(1);
        body.write(0);              // no compression
        number(body, extensions.size(), 2);
        body.write(extensions.toByteArray());
        sendHandshake(1, body.toByteArray());
    }

    private byte[] readServerHello(byte[] message) throws IOException {
        DataInputStream data = new DataInputStream(new ByteArrayInputStream(message, 4, message.length - 4));
        data.readUnsignedShort();
        byte[] nonce = new byte[32];
        data.readFully(nonce);
        data.readFully(new byte[data.readUnsignedByte()]);
        if (data.readUnsignedShort() != 0x1301) throw new IOException("Unsupported TLS cipher");
        data.readUnsignedByte();
        int left = data.readUnsignedShort();
        while (left >= 4) {
            int type = data.readUnsignedShort();
            byte[] value = new byte[data.readUnsignedShort()];
            data.readFully(value);
            left -= 4 + value.length;
            if (type == 51 && value.length == 36 && value[1] == 29) return Arrays.copyOfRange(value, 4, 36);
        }
        throw new IOException("The headset did not offer a usable TLS key");
    }

    private void sendCertificate(byte[] context, X509Certificate certificate)
            throws IOException, GeneralSecurityException {
        byte[] der = certificate.getEncoded();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(context.length);
        body.write(context);
        number(body, der.length + 5, 3);
        number(body, der.length, 3);
        body.write(der);
        number(body, 0, 2);
        sendHandshake(11, body.toByteArray());
    }

    private void sendCertificateVerify(PrivateKey key) throws IOException, GeneralSecurityException {
        ByteArrayOutputStream content = new ByteArrayOutputStream();
        for (int i = 0; i < 64; i++) content.write(32);
        content.write("TLS 1.3, client CertificateVerify\0".getBytes(StandardCharsets.US_ASCII));
        content.write(sha256(transcript.toByteArray()));
        Signature signature;
        try {
            signature = Signature.getInstance("SHA256withRSA/PSS"); // Android's name
        } catch (GeneralSecurityException e) {
            signature = Signature.getInstance("RSASSA-PSS");        // desktop Java's name
            signature.setParameter(new PSSParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, 32, 1));
        }
        signature.initSign(key);
        signature.update(content.toByteArray());
        byte[] signed = signature.sign();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        number(body, 0x0804, 2);
        number(body, signed.length, 2);
        body.write(signed);
        sendHandshake(15, body.toByteArray());
    }

    /** RFC 8446 section 7.5, with an empty context. */
    byte[] exportKeyingMaterial(String label, int length) throws GeneralSecurityException {
        byte[] secret = deriveSecret(exporterSecret, label, new byte[0]);
        return expandLabel(secret, "exporter", sha256(new byte[0]), length);
    }

    void write(byte[] data) throws IOException, GeneralSecurityException {
        for (int at = 0; at < data.length; at += 16384) {
            writeRecord(DATA, Arrays.copyOfRange(data, at, Math.min(data.length, at + 16384)));
        }
        out.flush();
    }

    void readFully(byte[] target) throws IOException, GeneralSecurityException {
        int filled = 0;
        while (filled < target.length) {
            if (pendingAt == pending.length) {
                byte[] record = readRecord();
                if (recordType == HANDSHAKE) continue; // session tickets
                if (recordType != DATA) throw new IOException("Unexpected TLS record");
                pending = record;
                pendingAt = 0;
            }
            int n = Math.min(target.length - filled, pending.length - pendingAt);
            System.arraycopy(pending, pendingAt, target, filled, n);
            pendingAt += n;
            filled += n;
        }
    }

    /** Returns the next whole handshake message, header included, and adds it to the transcript. */
    private byte[] nextHandshake(int wanted) throws IOException, GeneralSecurityException {
        while (handshakeBuffer.length < 4 || handshakeBuffer.length < 4 + length(handshakeBuffer)) {
            byte[] record = readRecord();
            if (recordType != HANDSHAKE) throw new IOException("Unexpected TLS record");
            byte[] joined = Arrays.copyOf(handshakeBuffer, handshakeBuffer.length + record.length);
            System.arraycopy(record, 0, joined, handshakeBuffer.length, record.length);
            handshakeBuffer = joined;
        }
        int size = 4 + length(handshakeBuffer);
        byte[] message = Arrays.copyOf(handshakeBuffer, size);
        handshakeBuffer = Arrays.copyOfRange(handshakeBuffer, size, handshakeBuffer.length);
        if (wanted >= 0 && (message[0] & 0xff) != wanted) throw new IOException("Unexpected TLS message");
        transcript.write(message);
        return message;
    }

    private static int length(byte[] header) {
        return (header[1] & 0xff) << 16 | (header[2] & 0xff) << 8 | (header[3] & 0xff);
    }

    private void sendHandshake(int type, byte[] body) throws IOException, GeneralSecurityException {
        ByteArrayOutputStream message = new ByteArrayOutputStream();
        message.write(type);
        number(message, body.length, 3);
        message.write(body);
        transcript.write(message.toByteArray());
        writeRecord(HANDSHAKE, message.toByteArray());
        out.flush();
    }

    private void writeRecord(int type, byte[] data) throws IOException, GeneralSecurityException {
        boolean protect = writeKeys != null;
        ByteArrayOutputStream record = new ByteArrayOutputStream();
        record.write(protect ? DATA : type);
        number(record, protect ? 0x0303 : 0x0301, 2);
        if (protect) {
            byte[] inner = Arrays.copyOf(data, data.length + 1);
            inner[data.length] = (byte) type;
            number(record, inner.length + 16, 2);
            record.write(writeKeys.crypt(Cipher.ENCRYPT_MODE, record.toByteArray(), inner, 0, inner.length));
        } else {
            number(record, data.length, 2);
            record.write(data);
        }
        out.write(record.toByteArray());
    }

    /** Reads one record, decrypting it once keys are in place; sets recordType. */
    private byte[] readRecord() throws IOException, GeneralSecurityException {
        while (true) {
            byte[] header = new byte[5];
            in.readFully(header);
            int size = (header[3] & 0xff) << 8 | (header[4] & 0xff);
            if (size > 16384 + 256) throw new IOException("Oversized TLS record");
            byte[] body = new byte[size];
            in.readFully(body);
            int type = header[0] & 0xff;
            if (type == CHANGE_CIPHER) continue;
            if (type == DATA && readKeys != null) {
                byte[] inner = readKeys.crypt(Cipher.DECRYPT_MODE, header, body, 0, body.length);
                int end = inner.length - 1;
                while (end >= 0 && inner[end] == 0) end--;
                if (end < 0) throw new IOException("Empty TLS record");
                type = inner[end] & 0xff;
                body = Arrays.copyOf(inner, end);
            }
            if (type == ALERT) {
                if (body.length == 2 && body[1] == 0) throw new EOFException("The headset closed the connection");
                throw new IOException("TLS alert " + (body.length == 2 ? body[1] & 0xff : -1));
            }
            recordType = type;
            return body;
        }
    }

    private byte[] finished(byte[] secret, byte[] messages) throws GeneralSecurityException {
        return hmac(expandLabel(secret, "finished", new byte[0], 32), sha256(messages));
    }

    private static void extension(ByteArrayOutputStream out, int type, byte[] value) throws IOException {
        number(out, type, 2);
        number(out, value.length, 2);
        out.write(value);
    }

    private static void number(ByteArrayOutputStream out, int value, int bytes) {
        for (int i = bytes - 1; i >= 0; i--) out.write(value >>> (8 * i) & 0xff);
    }

    static byte[] sha256(byte[] data) throws GeneralSecurityException {
        return MessageDigest.getInstance("SHA-256").digest(data);
    }

    static byte[] hmac(byte[] key, byte[] data) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(data);
    }

    private static byte[] deriveSecret(byte[] secret, String label, byte[] messages) throws GeneralSecurityException {
        return expandLabel(secret, label, sha256(messages), 32);
    }

    private static byte[] expandLabel(byte[] secret, String label, byte[] context, int length)
            throws GeneralSecurityException {
        byte[] name = ("tls13 " + label).getBytes(StandardCharsets.US_ASCII);
        ByteArrayOutputStream info = new ByteArrayOutputStream();
        number(info, length, 2);
        info.write(name.length);
        info.write(name, 0, name.length);
        info.write(context.length);
        info.write(context, 0, context.length);
        return expand(secret, info.toByteArray(), length);
    }

    /** HKDF-Expand (RFC 5869). */
    static byte[] expand(byte[] secret, byte[] info, int length) throws GeneralSecurityException {
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        byte[] block = new byte[0];
        for (int i = 1; result.size() < length; i++) {
            byte[] input = Arrays.copyOf(block, block.length + info.length + 1);
            System.arraycopy(info, 0, input, block.length, info.length);
            input[input.length - 1] = (byte) i;
            block = hmac(secret, input);
            result.write(block, 0, block.length);
        }
        return Arrays.copyOf(result.toByteArray(), length);
    }

    /** X25519 (RFC 7748). Keys here are used for one handshake only. */
    static byte[] x25519(byte[] scalar, byte[] point) {
        BigInteger p = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19));
        byte[] k = scalar.clone();
        k[0] &= (byte) 248;
        k[31] &= 127;
        k[31] |= 64;
        BigInteger n = Spake2.littleEndian(k);
        byte[] u = point.clone();
        u[31] &= 127;
        BigInteger x1 = Spake2.littleEndian(u).mod(p);
        BigInteger x2 = BigInteger.ONE, z2 = BigInteger.ZERO, x3 = x1, z3 = BigInteger.ONE;
        BigInteger a24 = BigInteger.valueOf(121665);
        boolean swapped = false;
        for (int t = 254; t >= 0; t--) {
            if (n.testBit(t) != swapped) {
                BigInteger hold = x2; x2 = x3; x3 = hold;
                hold = z2; z2 = z3; z3 = hold;
                swapped = !swapped;
            }
            BigInteger a = x2.add(z2), aa = a.multiply(a).mod(p);
            BigInteger b = x2.subtract(z2), bb = b.multiply(b).mod(p);
            BigInteger e = aa.subtract(bb);
            BigInteger da = x3.subtract(z3).multiply(a), cb = x3.add(z3).multiply(b);
            x3 = da.add(cb).pow(2).mod(p);
            z3 = x1.multiply(da.subtract(cb).pow(2)).mod(p);
            x2 = aa.multiply(bb).mod(p);
            z2 = e.multiply(aa.add(a24.multiply(e))).mod(p);
        }
        if (swapped) {
            x2 = x3;
            z2 = z3;
        }
        BigInteger result = x2.multiply(z2.modPow(p.subtract(BigInteger.valueOf(2)), p)).mod(p);
        byte[] out = new byte[32];
        byte[] big = result.toByteArray();
        for (int i = 0; i < big.length && i < 32; i++) out[i] = big[big.length - 1 - i];
        return out;
    }
}
