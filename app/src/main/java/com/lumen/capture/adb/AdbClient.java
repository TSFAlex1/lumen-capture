package com.lumen.capture.adb;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.Principal;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;

import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedKeyManager;
import javax.net.ssl.X509TrustManager;

/**
 * Minimal ADB host, enough to run shell commands on the headset's own adbd.
 * It only ever connects to the loopback interface.
 */
public final class AdbClient implements Closeable {
    private static final int CNXN = 0x4e584e43, AUTH = 0x48545541, OPEN = 0x4e45504f,
            OKAY = 0x59414b4f, WRTE = 0x45545257, CLSE = 0x45534c43, STLS = 0x534c5453;
    private static final int MAX_DATA = 256 * 1024;

    /** Told when adbd needs the user to approve this app's key. */
    public interface Listener {
        void onApprovalNeeded();
    }

    private static final class Message {
        int command, arg0, arg1;
        byte[] data;
    }

    private Socket socket;
    private DataInputStream in;
    private OutputStream out;
    private int nextId = 1;
    private boolean tls;

    public boolean isTls() {
        return tls;
    }

    public static AdbClient connect(int port, AdbKey key, Listener listener, int approvalTimeoutMs)
            throws IOException, GeneralSecurityException {
        AdbClient client = new AdbClient();
        try {
            client.handshake(port, key, listener, approvalTimeoutMs);
            return client;
        } catch (IOException | GeneralSecurityException | RuntimeException e) {
            client.close();
            throw e;
        }
    }

    private void handshake(int port, AdbKey key, Listener listener, int approvalTimeoutMs)
            throws IOException, GeneralSecurityException {
        socket = new Socket();
        socket.connect(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 2500);
        socket.setSoTimeout(8000);
        bind(socket);
        send(CNXN, 0x01000001, MAX_DATA, "host::\0".getBytes(StandardCharsets.UTF_8));

        boolean signed = false, offeredKey = false;
        while (true) {
            Message m = read();
            if (m.command == CNXN) {
                break;
            } else if (m.command == STLS) {
                send(STLS, 0x01000000, 0, new byte[0]);
                upgradeToTls(key);
            } else if (m.command == AUTH && m.arg0 == 1) {
                if (!signed) {
                    signed = true;
                    send(AUTH, 2, 0, key.signToken(m.data));
                } else if (!offeredKey) {
                    offeredKey = true;
                    send(AUTH, 3, 0, key.adbPublicKey());
                    socket.setSoTimeout(approvalTimeoutMs);
                    if (listener != null) listener.onApprovalNeeded();
                } else {
                    throw new IOException("The headset did not accept the debugging key");
                }
            } else {
                throw new IOException("Unexpected reply from adbd");
            }
        }
        socket.setSoTimeout(8000);
    }

    private void bind(Socket s) throws IOException {
        in = new DataInputStream(s.getInputStream());
        out = s.getOutputStream();
    }

    private void upgradeToTls(AdbKey key) throws IOException, GeneralSecurityException {
        final X509Certificate cert = key.certificate();
        final PrivateKey privateKey = key.privateKey;
        KeyManager keys = new X509ExtendedKeyManager() {
            @Override public String chooseClientAlias(String[] types, Principal[] issuers, Socket s) { return "lumen"; }
            @Override public String chooseEngineClientAlias(String[] types, Principal[] issuers, SSLEngine e) { return "lumen"; }
            @Override public String[] getClientAliases(String type, Principal[] issuers) { return new String[] {"lumen"}; }
            @Override public String[] getServerAliases(String type, Principal[] issuers) { return null; }
            @Override public String chooseServerAlias(String type, Principal[] issuers, Socket s) { return null; }
            @Override public X509Certificate[] getCertificateChain(String alias) { return new X509Certificate[] {cert}; }
            @Override public PrivateKey getPrivateKey(String alias) { return privateKey; }
        };
        // adbd presents a self-signed certificate. The socket is pinned to 127.0.0.1 above,
        // so the peer is this headset's own daemon.
        TrustManager trust = new X509TrustManager() {
            @Override public void checkClientTrusted(X509Certificate[] chain, String authType) { }
            @Override public void checkServerTrusted(X509Certificate[] chain, String authType) { }
            @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
        };
        SSLContext context = SSLContext.getInstance("TLSv1.3");
        context.init(new KeyManager[] {keys}, new TrustManager[] {trust}, new SecureRandom());
        SSLSocket secure = (SSLSocket) context.getSocketFactory()
                .createSocket(socket, "127.0.0.1", socket.getPort(), true);
        secure.setUseClientMode(true);
        secure.startHandshake();
        socket = secure;
        bind(secure);
        tls = true;
    }

    /** Runs a shell command and returns its output. Calls are serialised. */
    public String shell(String command) throws IOException {
        return service("shell:" + command);
    }

    /** Opens one adbd service and returns everything it sends before closing. */
    public synchronized String service(String name) throws IOException {
        int local = nextId++;
        send(OPEN, local, 0, (name + "\0").getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        int remote = 0;
        try {
            while (true) {
                Message m = read();
                if (m.arg1 != local) continue; // late packet from a finished stream
                if (m.command == OKAY) {
                    remote = m.arg0;
                } else if (m.command == WRTE) {
                    output.write(m.data, 0, m.data.length);
                    send(OKAY, local, m.arg0, new byte[0]);
                    if (output.size() > 1_000_000) throw new IOException("Command output too large");
                } else if (m.command == CLSE) {
                    if (remote == 0 && m.arg0 == 0) throw new IOException("The headset refused the command");
                    send(CLSE, local, m.arg0, new byte[0]);
                    return new String(output.toByteArray(), StandardCharsets.UTF_8);
                }
            }
        } catch (SocketTimeoutException e) {
            close();
            throw new IOException("The headset stopped responding", e);
        }
    }

    private void send(int command, int arg0, int arg1, byte[] data) throws IOException {
        int sum = 0;
        for (byte b : data) sum += b & 0xff;
        ByteBuffer packet = ByteBuffer.allocate(24 + data.length).order(ByteOrder.LITTLE_ENDIAN);
        packet.putInt(command).putInt(arg0).putInt(arg1).putInt(data.length).putInt(sum).putInt(~command).put(data);
        out.write(packet.array());
        out.flush();
    }

    private Message read() throws IOException {
        byte[] header = new byte[24];
        in.readFully(header);
        ByteBuffer h = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
        Message m = new Message();
        m.command = h.getInt();
        m.arg0 = h.getInt();
        m.arg1 = h.getInt();
        int length = h.getInt();
        h.getInt(); // checksum, unused since protocol 0x01000001
        if (h.getInt() != ~m.command || length < 0 || length > 1024 * 1024) {
            throw new IOException("Corrupt ADB packet");
        }
        m.data = new byte[length];
        in.readFully(m.data);
        return m;
    }

    @Override
    public void close() {
        try {
            if (socket != null) socket.close();
        } catch (IOException ignored) {
            // nothing useful to do
        }
    }
}
