package com.lumen.capture.adb;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.util.Base64;

/** The app's ADB identity: one RSA-2048 key, kept in app-private storage. */
public final class AdbKey {
    private static final byte[] SHA1_PREFIX = {
        0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14
    };

    final PrivateKey privateKey;
    final RSAPublicKey publicKey;

    private AdbKey(PrivateKey key) throws GeneralSecurityException {
        privateKey = key;
        RSAPrivateCrtKey crt = (RSAPrivateCrtKey) key;
        publicKey = (RSAPublicKey) KeyFactory.getInstance("RSA")
                .generatePublic(new RSAPublicKeySpec(crt.getModulus(), crt.getPublicExponent()));
    }

    public static AdbKey loadOrCreate(File file) throws GeneralSecurityException, IOException {
        if (file.isFile()) {
            byte[] der = Files.readAllBytes(file.toPath());
            return new AdbKey(KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der)));
        }
        KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
        gen.initialize(2048);
        PrivateKey key = gen.generateKeyPair().getPrivate();
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(key.getEncoded());
        }
        return new AdbKey(key);
    }

    /** ADB treats the 20-byte token as an already computed SHA-1 digest. */
    byte[] signToken(byte[] token) throws GeneralSecurityException {
        Signature signature = Signature.getInstance("NONEwithRSA");
        signature.initSign(privateKey);
        signature.update(SHA1_PREFIX);
        signature.update(token);
        return signature.sign();
    }

    /** Android's binary RSA public key structure, base64 encoded and NUL terminated. */
    public byte[] adbPublicKey() {
        final int words = 64;
        BigInteger n = publicKey.getModulus();
        BigInteger r32 = BigInteger.ONE.shiftLeft(32);
        BigInteger n0inv = n.mod(r32).modInverse(r32).negate().mod(r32);
        BigInteger rr = BigInteger.ONE.shiftLeft(2048 * 2).mod(n);
        ByteBuffer buf = ByteBuffer.allocate(4 + 4 + words * 4 * 2 + 4).order(ByteOrder.LITTLE_ENDIAN);
        buf.putInt(words);
        buf.putInt(n0inv.intValue());
        buf.put(littleEndian(n, words * 4));
        buf.put(littleEndian(rr, words * 4));
        buf.putInt(publicKey.getPublicExponent().intValue());
        String encoded = Base64.getEncoder().encodeToString(buf.array()) + " lumen@quest\0";
        return encoded.getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] littleEndian(BigInteger value, int length) {
        byte[] big = value.toByteArray();
        byte[] out = new byte[length];
        for (int i = 0; i < length && i < big.length; i++) out[i] = big[big.length - 1 - i];
        return out;
    }

    /** Self-signed certificate for the TLS transport used by wireless debugging. */
    X509Certificate certificate() throws GeneralSecurityException, IOException {
        byte[] sha256Rsa = seq(oid(0x2a, 0x86, 0x48, 0x86, 0xf7, 0x0d, 0x01, 0x01, 0x0b), new byte[] {0x05, 0x00});
        byte[] name = seq(tlv(0x31, seq(oid(0x55, 0x04, 0x03), tlv(0x0c, "Lumen".getBytes(StandardCharsets.UTF_8)))));
        byte[] validity = seq(
                tlv(0x17, "200101000000Z".getBytes(StandardCharsets.US_ASCII)),
                tlv(0x17, "491231235959Z".getBytes(StandardCharsets.US_ASCII)));
        byte[] tbs = seq(tlv(0x02, new byte[] {1}), sha256Rsa, name, validity, name, publicKey.getEncoded());

        Signature signer = Signature.getInstance("SHA256withRSA");
        signer.initSign(privateKey);
        signer.update(tbs);
        byte[] sig = signer.sign();
        byte[] bitString = new byte[sig.length + 1];
        System.arraycopy(sig, 0, bitString, 1, sig.length);

        byte[] cert = seq(tbs, sha256Rsa, tlv(0x03, bitString));
        return (X509Certificate) CertificateFactory.getInstance("X.509")
                .generateCertificate(new java.io.ByteArrayInputStream(cert));
    }

    private static byte[] oid(int... bytes) {
        byte[] body = new byte[bytes.length];
        for (int i = 0; i < bytes.length; i++) body[i] = (byte) bytes[i];
        return tlv(0x06, body);
    }

    private static byte[] seq(byte[]... parts) {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        for (byte[] p : parts) body.write(p, 0, p.length);
        return tlv(0x30, body.toByteArray());
    }

    private static byte[] tlv(int tag, byte[] body) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(tag);
        int len = body.length;
        if (len < 128) {
            out.write(len);
        } else if (len < 256) {
            out.write(0x81);
            out.write(len);
        } else {
            out.write(0x82);
            out.write(len >> 8);
            out.write(len & 0xff);
        }
        out.write(body, 0, body.length);
        return out.toByteArray();
    }
}
