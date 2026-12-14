package pl.bartek.aurishud;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.util.Log;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/**
 * Lightweight zero-dependency Android USB Host serial transport for ELM327 / OBDLink / vLinker adapters.
 * Supports FTDI (0x0403), CH340/CH341 (0x1A86), CP210x (0x10C4), PL2303 (0x067B), and CDC-ACM.
 */
final class UsbElmTransport {
    private static final String TAG = "AurisUSB";
    static final String ACTION_USB_PERM = "pl.bartek.aurishud.USB_PERMISSION";

    private static final int VID_FTDI   = 0x0403;
    private static final int VID_CH340  = 0x1A86;
    private static final int VID_CP210X = 0x10C4;
    private static final int VID_PL2303 = 0x067B;

    private final UsbDevice device;
    private final UsbDeviceConnection conn;
    private final UsbInterface iface;
    private final UsbEndpoint epIn;
    private final UsbEndpoint epOut;
    private final boolean isFtdi;
    private volatile boolean closed = false;

    private UsbElmTransport(UsbDevice dev, UsbDeviceConnection c, UsbInterface inf, UsbEndpoint in, UsbEndpoint out) {
        this.device = dev;
        this.conn = c;
        this.iface = inf;
        this.epIn = in;
        this.epOut = out;
        this.isFtdi = (dev.getVendorId() == VID_FTDI);
    }

    static boolean isSupportedElmUsb(UsbDevice d) {
        if (d == null) return false;
        int vid = d.getVendorId();
        if (vid == VID_FTDI || vid == VID_CH340 || vid == VID_CP210X || vid == VID_PL2303) return true;
        if (d.getDeviceClass() == UsbConstants.USB_CLASS_COMM) return true;
        for (int i = 0; i < d.getInterfaceCount(); i++) {
            int cls = d.getInterface(i).getInterfaceClass();
            if (cls == UsbConstants.USB_CLASS_CDC_DATA || cls == UsbConstants.USB_CLASS_COMM) return true;
        }
        return false;
    }

    static List<UsbDevice> listDevices(Context ctx) {
        List<UsbDevice> out = new ArrayList<UsbDevice>();
        try {
            UsbManager um = (UsbManager) ctx.getSystemService(Context.USB_SERVICE);
            if (um == null) return out;
            HashMap<String, UsbDevice> map = um.getDeviceList();
            if (map != null) {
                for (UsbDevice d : map.values()) {
                    if (isSupportedElmUsb(d)) out.add(d);
                }
            }
        } catch (Exception ignored) {}
        return out;
    }

    static String deviceId(UsbDevice d) {
        return String.format("USB:%04X:%04X", d.getVendorId(), d.getProductId());
    }

    static String deviceLabel(UsbDevice d) {
        String prod = Build.VERSION.SDK_INT >= 21 ? d.getProductName() : null;
        if (prod == null || prod.trim().isEmpty()) {
            int v = d.getVendorId();
            if (v == VID_FTDI) prod = "FTDI ELM327";
            else if (v == VID_CH340) prod = "CH340 ELM327";
            else if (v == VID_CP210X) prod = "CP210x ELM327";
            else if (v == VID_PL2303) prod = "PL2303 ELM327";
            else prod = "USB Serial ELM327";
        }
        return prod.trim();
    }

    static void requestPermission(Context ctx, UsbDevice d) {
        try {
            UsbManager um = (UsbManager) ctx.getSystemService(Context.USB_SERVICE);
            if (um == null || um.hasPermission(d)) return;
            int flags = Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0;
            PendingIntent pi = PendingIntent.getBroadcast(
                ctx.getApplicationContext(), 0, new Intent(ACTION_USB_PERM), flags);
            um.requestPermission(d, pi);
        } catch (Exception e) {
            Log.w(TAG, "requestPermission failed", e);
        }
    }

    static UsbElmTransport open(Context ctx, UsbDevice d, int baud) {
        try {
            UsbManager um = (UsbManager) ctx.getSystemService(Context.USB_SERVICE);
            if (um == null || !um.hasPermission(d)) return null;
            UsbInterface chosen = null;
            UsbEndpoint in = null, out = null;
            for (int i = 0; i < d.getInterfaceCount(); i++) {
                UsbInterface inf = d.getInterface(i);
                UsbEndpoint eIn = null, eOut = null;
                for (int e = 0; e < inf.getEndpointCount(); e++) {
                    UsbEndpoint ep = inf.getEndpoint(e);
                    if (ep.getType() == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                        if (ep.getDirection() == UsbConstants.USB_DIR_IN) eIn = ep;
                        else eOut = ep;
                    }
                }
                if (eIn != null && eOut != null) {
                    chosen = inf; in = eIn; out = eOut;
                    break;
                }
            }
            if (chosen == null) return null;
            UsbDeviceConnection c = um.openDevice(d);
            if (c == null) return null;
            if (!c.claimInterface(chosen, true)) {
                c.close();
                return null;
            }
            UsbElmTransport t = new UsbElmTransport(d, c, chosen, in, out);
            t.configureSerial(baud);
            Log.i(TAG, "Opened USB ELM " + deviceId(d) + " @ " + baud + " baud");
            return t;
        } catch (Exception e) {
            Log.w(TAG, "open USB failed", e);
            return null;
        }
    }

    private void configureSerial(int baud) {
        int vid = device.getVendorId();
        if (vid == VID_FTDI) {
            conn.controlTransfer(0x40, 0x00, 0x0000, 0, null, 0, 500); // reset
            conn.controlTransfer(0x40, 0x01, 0x0303, 0, null, 0, 500); // DTR + RTS
            conn.controlTransfer(0x40, 0x04, 0x0008, 0, null, 0, 500); // 8N1
            int div = Math.max(1, 3000000 / baud);
            conn.controlTransfer(0x40, 0x03, div & 0xFFFF, 0, null, 0, 500);
        } else if (vid == VID_CH340) {
            conn.controlTransfer(0x40, 0xA1, 0, 0, null, 0, 500);
            int factor, div;
            if (baud == 115200) { factor = 0xCC; div = 0x03; }
            else if (baud == 500000) { factor = 0xF3; div = 0x03; }
            else { factor = 0x64; div = 0x02; } // 38400
            conn.controlTransfer(0x40, 0x9A, 0x1312, (factor << 8) | div, null, 0, 500);
            conn.controlTransfer(0x40, 0x9A, 0x2518, 0x00C3, null, 0, 500); // 8N1
            conn.controlTransfer(0x40, 0xA4, 0x009F, 0, null, 0, 500); // DTR+RTS
        } else if (vid == VID_CP210X) {
            conn.controlTransfer(0x41, 0x00, 0x0001, 0, null, 0, 500); // UART enable
            byte[] b = { (byte)(baud & 0xFF), (byte)((baud >> 8) & 0xFF),
                         (byte)((baud >> 16) & 0xFF), (byte)((baud >> 24) & 0xFF) };
            conn.controlTransfer(0x41, 0x1E, 0, 0, b, 4, 500); // set baud
            conn.controlTransfer(0x41, 0x03, 0x0800, 0, null, 0, 500); // 8N1
            conn.controlTransfer(0x41, 0x07, 0x0303, 0, null, 0, 500); // DTR+RTS
        } else if (vid == VID_PL2303) {
            byte[] lc = { (byte)(baud & 0xFF), (byte)((baud >> 8) & 0xFF),
                          (byte)((baud >> 16) & 0xFF), (byte)((baud >> 24) & 0xFF), 0, 0, 8 };
            conn.controlTransfer(0x21, 0x20, 0, 0, lc, 7, 500);
            conn.controlTransfer(0x21, 0x22, 0x03, 0, null, 0, 500);
        } else {
            // Standard CDC-ACM
            byte[] lc = { (byte)(baud & 0xFF), (byte)((baud >> 8) & 0xFF),
                          (byte)((baud >> 16) & 0xFF), (byte)((baud >> 24) & 0xFF), 0, 0, 8 };
            conn.controlTransfer(0x21, 0x20, 0, 0, lc, 7, 500);
            conn.controlTransfer(0x21, 0x22, 0x03, 0, null, 0, 500);
        }
    }

    InputStream getInputStream() {
        return new InputStream() {
            private final byte[] buf = new byte[512];
            private int pos = 0, len = 0;

            @Override public int read() throws IOException {
                byte[] one = new byte[1];
                int n = read(one, 0, 1);
                return n <= 0 ? -1 : (one[0] & 0xFF);
            }

            @Override public int read(byte[] dst, int off, int count) throws IOException {
                while (!closed) {
                    if (pos < len) {
                        int n = Math.min(count, len - pos);
                        System.arraycopy(buf, pos, dst, off, n);
                        pos += n;
                        return n;
                    }
                    int r = conn.bulkTransfer(epIn, buf, buf.length, 300);
                    if (r > 0) {
                        int start = isFtdi ? 2 : 0; // FTDI prepends 2 modem-status bytes per USB packet
                        if (r > start) {
                            pos = start;
                            len = r;
                        }
                    } else if (closed) {
                        return -1;
                    }
                }
                return -1;
            }
        };
    }

    OutputStream getOutputStream() {
        return new OutputStream() {
            @Override public void write(int b) throws IOException {
                write(new byte[]{(byte) b}, 0, 1);
            }

            @Override public void write(byte[] src, int off, int len) throws IOException {
                if (closed) throw new IOException("USB closed");
                byte[] chunk = (off == 0 && len == src.length) ? src : java.util.Arrays.copyOfRange(src, off, off + len);
                int w = conn.bulkTransfer(epOut, chunk, chunk.length, 1000);
                if (w < 0) throw new IOException("USB bulkTransfer write failed");
            }
        };
    }

    void close() {
        closed = true;
        try { conn.releaseInterface(iface); } catch (Exception ignored) {}
        try { conn.close(); } catch (Exception ignored) {}
    }
}
