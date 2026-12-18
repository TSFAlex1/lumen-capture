package com.lumen.capture.adb;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;

/**
 * SPAKE2 over edwards25519, byte for byte as BoringSSL does it, which is what adbd speaks
 * during wireless-debugging pairing. One instance serves one exchange.
 */
final class Spake2 {
    private static final BigInteger P = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19));
    private static final BigInteger L = BigInteger.ONE.shiftLeft(252)
            .add(new BigInteger("27742317777372353535851937790883648493"));
    private static final BigInteger D = BigInteger.valueOf(-121665)
            .multiply(BigInteger.valueOf(121666).modInverse(P)).mod(P);
    private static final BigInteger SQRT_M1 = BigInteger.valueOf(2)
            .modPow(P.subtract(BigInteger.ONE).shiftRight(2), P);
    private static final Point BASE = decode(encodeY(BigInteger.valueOf(4)
            .multiply(BigInteger.valueOf(5).modInverse(P)).mod(P)));
    static final Point M = hashToPoint("edwards25519 point generation seed (M)");
    static final Point N = hashToPoint("edwards25519 point generation seed (N)");

    private static final byte[] CLIENT = "adb pair client\0".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] SERVER = "adb pair server\0".getBytes(StandardCharsets.US_ASCII);

    /** A point in extended coordinates. */
    static final class Point {
        final BigInteger x, y, z, t;

        Point(BigInteger x, BigInteger y, BigInteger z, BigInteger t) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.t = t;
        }

        Point add(Point o) {
            BigInteger a = y.subtract(x).multiply(o.y.subtract(o.x)).mod(P);
            BigInteger b = y.add(x).multiply(o.y.add(o.x)).mod(P);
            BigInteger c = t.multiply(o.t).shiftLeft(1).multiply(D).mod(P);
            BigInteger d = z.multiply(o.z).shiftLeft(1).mod(P);
            BigInteger e = b.subtract(a), f = d.subtract(c), g = d.add(c), h = b.add(a);
            return new Point(e.multiply(f).mod(P), g.multiply(h).mod(P), f.multiply(g).mod(P), e.multiply(h).mod(P));
        }

        Point negate() {
            return new Point(P.subtract(x).mod(P), y, z, P.subtract(t).mod(P));
        }

        Point times(BigInteger k) {
            Point r = new Point(BigInteger.ZERO, BigInteger.ONE, BigInteger.ONE, BigInteger.ZERO);
            for (int i = k.bitLength() - 1; i >= 0; i--) {
                r = r.add(r);
                if (k.testBit(i)) r = r.add(this);
            }
            return r;
        }

        byte[] encode() {
            BigInteger inverse = z.modInverse(P);
            byte[] out = encodeY(y.multiply(inverse).mod(P));
            if (x.multiply(inverse).mod(P).testBit(0)) out[31] |= (byte) 0x80;
            return out;
        }
    }

    private final boolean client;
    private final BigInteger privateKey, passwordScalar;
    private final byte[] passwordHash;
    private final byte[] message;

    Spake2(boolean client, byte[] password, SecureRandom random) throws GeneralSecurityException {
        this.client = client;
        byte[] seed = new byte[64];
        random.nextBytes(seed);
        privateKey = littleEndian(seed).mod(L).shiftLeft(3);
        passwordHash = MessageDigest.getInstance("SHA-512").digest(password);
        // BoringSSL adds multiples of the group order until the low three bits are clear.
        BigInteger w = littleEndian(passwordHash).mod(L);
        for (int bit = 0; bit < 3; bit++) {
            if (w.testBit(bit)) w = w.add(L.shiftLeft(bit));
        }
        passwordScalar = w;
        message = BASE.times(privateKey).add((client ? M : N).times(passwordScalar)).encode();
    }

    byte[] message() {
        return message.clone();
    }

    /** Returns the 64-byte shared key. It only matches the peer's if both knew the password. */
    byte[] process(byte[] peer) throws GeneralSecurityException {
        if (peer.length != 32) throw new GeneralSecurityException("Bad pairing message");
        Point q = decode(peer);
        if (q == null) throw new GeneralSecurityException("Bad pairing message");
        byte[] shared = q.add((client ? N : M).times(passwordScalar).negate()).times(privateKey).encode();
        ByteArrayOutputStream transcript = new ByteArrayOutputStream();
        append(transcript, CLIENT);
        append(transcript, SERVER);
        append(transcript, client ? message : peer);
        append(transcript, client ? peer : message);
        append(transcript, shared);
        append(transcript, passwordHash);
        return MessageDigest.getInstance("SHA-512").digest(transcript.toByteArray());
    }

    private static void append(ByteArrayOutputStream out, byte[] part) {
        for (int i = 0; i < 8; i++) out.write((int) ((long) part.length >>> (8 * i)) & 0xff);
        out.write(part, 0, part.length);
    }

    static BigInteger littleEndian(byte[] bytes) {
        byte[] big = new byte[bytes.length];
        for (int i = 0; i < bytes.length; i++) big[i] = bytes[bytes.length - 1 - i];
        return new BigInteger(1, big);
    }

    private static byte[] encodeY(BigInteger y) {
        byte[] out = new byte[32];
        byte[] big = y.toByteArray();
        for (int i = 0; i < big.length && i < 32; i++) out[i] = big[big.length - 1 - i];
        return out;
    }

    /** Returns null when the bytes are not a point on the curve. */
    static Point decode(byte[] encoded) {
        boolean sign = (encoded[31] & 0x80) != 0;
        byte[] copy = encoded.clone();
        copy[31] &= 0x7f;
        BigInteger y = littleEndian(copy).mod(P);
        BigInteger y2 = y.multiply(y).mod(P);
        BigInteger u = y2.subtract(BigInteger.ONE).mod(P);
        BigInteger v = D.multiply(y2).add(BigInteger.ONE).mod(P);
        BigInteger x2 = u.multiply(v.modInverse(P)).mod(P);
        BigInteger x = x2.modPow(P.add(BigInteger.valueOf(3)).shiftRight(3), P);
        if (!x.multiply(x).mod(P).equals(x2)) x = x.multiply(SQRT_M1).mod(P);
        if (!x.multiply(x).mod(P).equals(x2)) return null;
        if (x.testBit(0) != sign) x = P.subtract(x).mod(P);
        return new Point(x, y, BigInteger.ONE, x.multiply(y).mod(P));
    }

    /** How BoringSSL chose M and N: hash the seed until the digest is a curve point. */
    private static Point hashToPoint(String seed) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            byte[] value = sha.digest(seed.getBytes(StandardCharsets.US_ASCII));
            Point point;
            while ((point = decode(value)) == null) value = sha.digest(value);
            return point;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
