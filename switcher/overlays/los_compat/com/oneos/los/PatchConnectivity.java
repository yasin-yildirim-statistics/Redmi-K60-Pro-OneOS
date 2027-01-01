package com.oneos.los;

import java.io.ByteArrayOutputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.zip.Adler32;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * On-device DEX patcher for LineageOS 24's borrowed /apex/com.android.tethering/javalib/service-connectivity.jar.
 * NOPs invoke-virtual calls to LineageOS/QPR-newer void NetworkPolicyManager methods that older guest
 * framework.jar builds lack, using exact Dalvik instruction-boundary decoding.
 */
public final class PatchConnectivity {
    private static final Set<String> TARGETS = new HashSet<>();
    static {
        TARGETS.add("Landroid/net/NetworkPolicyManager;->notifyDenylistChanged([I[I)V");
        TARGETS.add("Landroid/net/NetworkPolicyManager;->registerAllowedTransportsCallback(Ljava/util/concurrent/Executor;Landroid/net/NetworkPolicyManager$AllowedTransportsCallback;)V");
    }

    private static final int[] OP_LEN = {
        1,1,2,3,1,2,3,1,2,3,1,1,1,1,1,1,
        1,1,1,2,3,2,2,3,5,2,2,3,2,1,1,2,
        2,1,2,2,3,3,3,1,1,2,3,3,3,2,2,2,
        2,2,2,2,2,2,2,2,2,2,2,2,2,2,1,1,
        1,1,1,1,2,2,2,2,2,2,2,2,2,2,2,2,
        2,2,2,2,2,2,2,2,2,2,2,2,2,2,2,2,
        2,2,2,2,2,2,2,2,2,2,2,2,2,2,3,3,
        3,3,3,1,3,3,3,3,3,1,1,1,1,1,1,1,
        1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,
        2,2,2,2,2,2,2,2,2,2,2,2,2,2,2,2,
        2,2,2,2,2,2,2,2,2,2,2,2,2,2,2,2,
        1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,
        1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,
        2,2,2,2,2,2,2,2,2,2,2,2,2,2,2,2,
        2,2,2,1,1,1,1,1,1,1,1,1,1,1,1,1,
        1,1,1,1,1,1,1,1,1,1,4,4,3,3,2,2
    };

    private static int u16(byte[] b, int o) {
        return (b[o] & 0xff) | ((b[o + 1] & 0xff) << 8);
    }

    private static int u32(byte[] b, int o) {
        return (b[o] & 0xff) | ((b[o + 1] & 0xff) << 8) | ((b[o + 2] & 0xff) << 16) | ((b[o + 3] & 0xff) << 24);
    }

    private static void putU32(byte[] b, int o, int v) {
        b[o] = (byte) (v & 0xff);
        b[o + 1] = (byte) ((v >>> 8) & 0xff);
        b[o + 2] = (byte) ((v >>> 16) & 0xff);
        b[o + 3] = (byte) ((v >>> 24) & 0xff);
    }

    private static int readUleb(byte[] b, int[] pos) {
        int val = 0, shift = 0;
        while (true) {
            int cur = b[pos[0]++] & 0xff;
            val |= (cur & 0x7f) << shift;
            if ((cur & 0x80) == 0) break;
            shift += 7;
        }
        return val;
    }

    private static String getStr(byte[] b, int strOff, int idx) {
        int[] p = new int[]{u32(b, strOff + idx * 4)};
        readUleb(b, p);
        int start = p[0], end = start;
        while (end < b.length && b[end] != 0) end++;
        return new String(b, start, end - start, StandardCharsets.UTF_8);
    }

    private static String getType(byte[] b, int strOff, int typeOff, int idx) {
        return getStr(b, strOff, u32(b, typeOff + idx * 4));
    }

    private static String getProto(byte[] b, int strOff, int typeOff, int protoOff, int idx) {
        int retIdx = u32(b, protoOff + idx * 12 + 4);
        int paramsOff = u32(b, protoOff + idx * 12 + 8);
        StringBuilder sb = new StringBuilder("(");
        if (paramsOff != 0) {
            int cnt = u32(b, paramsOff);
            for (int i = 0; i < cnt; i++) {
                sb.append(getType(b, strOff, typeOff, u16(b, paramsOff + 4 + i * 2)));
            }
        }
        sb.append(')').append(getType(b, strOff, typeOff, retIdx));
        return sb.toString();
    }

    private static int insnLen(byte[] b, int base, int pos) {
        int u0 = u16(b, base + pos * 2);
        if (u0 == 0x0100) return u16(b, base + (pos + 1) * 2) * 2 + 4;
        if (u0 == 0x0200) return u16(b, base + (pos + 1) * 2) * 4 + 2;
        if (u0 == 0x0300) {
            int ew = u16(b, base + (pos + 1) * 2);
            int sz = u32(b, base + (pos + 2) * 2);
            return (sz * ew + 1) / 2 + 4;
        }
        return OP_LEN[u0 & 0xff];
    }

    private static int patchDex(byte[] b) throws Exception {
        int strOff = u32(b, 60);
        int typeOff = u32(b, 68);
        int protoOff = u32(b, 76);
        int methSz = u32(b, 88);
        int methOff = u32(b, 92);
        int clsSz = u32(b, 96);
        int clsOff = u32(b, 100);

        Map<Integer, String> targetMids = new HashMap<>();
        for (int i = 0; i < methSz; i++) {
            int ci = u16(b, methOff + i * 8);
            int pi = u16(b, methOff + i * 8 + 2);
            int ni = u32(b, methOff + i * 8 + 4);
            String sig = getType(b, strOff, typeOff, ci) + "->" + getStr(b, strOff, ni) + getProto(b, strOff, typeOff, protoOff, pi);
            if (TARGETS.contains(sig)) targetMids.put(i, sig);
        }
        if (targetMids.isEmpty()) return 0;

        int patched = 0;
        for (int i = 0; i < clsSz; i++) {
            int dataOff = u32(b, clsOff + i * 32 + 24);
            if (dataOff == 0) continue;
            int[] p = new int[]{dataOff};
            int sfSz = readUleb(b, p);
            int ifSz = readUleb(b, p);
            int dmSz = readUleb(b, p);
            int vmSz = readUleb(b, p);
            for (int k = 0; k < sfSz + ifSz; k++) { readUleb(b, p); readUleb(b, p); }
            for (int pass = 0; pass < 2; pass++) {
                int cnt = (pass == 0) ? dmSz : vmSz;
                int mIdx = 0;
                for (int k = 0; k < cnt; k++) {
                    mIdx += readUleb(b, p);
                    readUleb(b, p);
                    int codeOff = readUleb(b, p);
                    if (codeOff == 0) continue;
                    int insnsSize = u32(b, codeOff + 12);
                    int insnsStart = codeOff + 16;
                    int pos = 0;
                    while (pos < insnsSize) {
                        int ln = insnLen(b, insnsStart, pos);
                        int op = b[insnsStart + pos * 2] & 0xff;
                        if ((op == 0x6e || op == 0x74) && pos + 2 < insnsSize) {
                            int mid = u16(b, insnsStart + (pos + 1) * 2);
                            if (targetMids.containsKey(mid)) {
                                for (int z = 0; z < 6; z++) b[insnsStart + pos * 2 + z] = 0;
                                patched++;
                            }
                        }
                        pos += ln;
                    }
                }
            }
        }
        if (patched > 0) {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            md.update(b, 32, b.length - 32);
            byte[] sha1 = md.digest();
            System.arraycopy(sha1, 0, b, 12, 20);
            Adler32 adler = new Adler32();
            adler.update(b, 12, b.length - 12);
            putU32(b, 8, (int) adler.getValue());
        }
        return patched;
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) >= 0) out.write(buf, 0, n);
        return out.toByteArray();
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            System.err.println("Usage: PatchConnectivity <in.jar> <out.jar>");
            System.exit(2);
        }
        int total = 0;
        try (ZipFile zin = new ZipFile(args[0]);
             ZipOutputStream zout = new ZipOutputStream(new FileOutputStream(args[1]))) {
            Enumeration<? extends ZipEntry> en = zin.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                byte[] data;
                try (InputStream is = zin.getInputStream(e)) {
                    data = readAll(is);
                }
                if (e.getName().endsWith(".dex")) {
                    total += patchDex(data);
                }
                ZipEntry ne = new ZipEntry(e.getName());
                ne.setMethod(ZipEntry.STORED);
                ne.setSize(data.length);
                ne.setCompressedSize(data.length);
                CRC32 crc = new CRC32();
                crc.update(data);
                ne.setCrc(crc.getValue());
                zout.putNextEntry(ne);
                zout.write(data);
                zout.closeEntry();
            }
        }
        System.out.println("PatchConnectivity: patched " + total + " call sites");
        System.exit(total > 0 ? 0 : 10);
    }
}
