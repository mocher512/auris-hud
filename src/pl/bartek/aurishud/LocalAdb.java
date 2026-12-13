package pl.bartek.aurishud;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Minimal loopback ADB client (127.0.0.1:5555) for K2401 Android head unit split-screen control.
 * Sends CNXN -> OPEN shell:<cmd> on localhost only; no external network access.
 */
public class LocalAdb {
    private static final int A_CNXN = 0x4E584E43;
    private static final int A_OPEN = 0x4E45504F;
    private static final int A_OKAY = 0x59414B4F;
    private static final int A_WRTE = 0x45545257;
    private static final int A_CLSE = 0x45534C43;

    public static boolean runShellAsync(final String cmd, final Runnable onDone) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                runShell(cmd);
                if (onDone != null) onDone.run();
            }
        }).start();
        return true;
    }

    public static boolean runShell(String cmd) {
        Socket sock = null;
        try {
            sock = new Socket();
            sock.connect(new InetSocketAddress("127.0.0.1", 5555), 1200);
            sock.setSoTimeout(2500);
            OutputStream out = sock.getOutputStream();
            InputStream in = sock.getInputStream();

            sendMsg(out, A_CNXN, 0x01000000, 4096, "host::aurishud\0".getBytes("US-ASCII"));
            int[] hdr = readHeader(in);
            if (hdr == null || hdr[0] != A_CNXN) return false;
            skipBytes(in, hdr[3]);

            byte[] dest = ("shell:" + cmd + "\0").getBytes("UTF-8");
            sendMsg(out, A_OPEN, 1, 0, dest);
            // Stay connected until the shell itself closes the stream (CLSE). Closing the socket earlier
            // kills the shell; a fixed 250 ms wait was sometimes shorter than the time the radio needed
            // to start the command, and the tap then did nothing.
            long deadline = System.currentTimeMillis() + 6000L;
            boolean accepted = false;
            while (System.currentTimeMillis() < deadline) {
                int[] r;
                try {
                    r = readHeader(in);
                } catch (java.net.SocketTimeoutException slow) {
                    continue;   // still running
                }
                if (r == null) break;
                skipBytes(in, r[3]);
                if (r[0] == A_OKAY) accepted = true;
                else if (r[0] == A_WRTE) sendMsg(out, A_OKAY, 1, r[1], null);
                else if (r[0] == A_CLSE) return true;
            }
            if (!accepted) android.util.Log.w("AurisADB", "shell not accepted: " + cmd);
            return accepted;
        } catch (Exception e) {
            android.util.Log.w("AurisADB", "shell failed (" + e + "): " + cmd);
            return false;
        } finally {
            try { if (sock != null) sock.close(); } catch (Exception ignored) {}
        }
    }

    private static void sendMsg(OutputStream out, int cmd, int arg0, int arg1, byte[] data) throws Exception {
        int len = (data != null) ? data.length : 0;
        int sum = 0;
        if (data != null) {
            for (byte b : data) sum += (b & 0xFF);
        }
        ByteBuffer bb = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
        bb.putInt(cmd);
        bb.putInt(arg0);
        bb.putInt(arg1);
        bb.putInt(len);
        bb.putInt(sum);
        bb.putInt(cmd ^ 0xFFFFFFFF);
        out.write(bb.array());
        if (len > 0) out.write(data);
        out.flush();
    }

    private static int[] readHeader(InputStream in) throws Exception {
        byte[] buf = new byte[24];
        int got = 0;
        while (got < 24) {
            int n = in.read(buf, got, 24 - got);
            if (n <= 0) return null;
            got += n;
        }
        ByteBuffer bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN);
        return new int[]{bb.getInt(), bb.getInt(), bb.getInt(), bb.getInt(), bb.getInt(), bb.getInt()};
    }

    private static void skipBytes(InputStream in, int len) throws Exception {
        int rem = len;
        byte[] tmp = new byte[512];
        while (rem > 0) {
            int n = in.read(tmp, 0, Math.min(tmp.length, rem));
            if (n <= 0) break;
            rem -= n;
        }
    }
}
