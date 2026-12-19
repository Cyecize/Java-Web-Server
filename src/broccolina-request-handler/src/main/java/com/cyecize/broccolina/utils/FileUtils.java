package com.cyecize.broccolina.utils;

import java.io.IOException;
import java.io.InputStream;

public class FileUtils {

    public static boolean filesMatch(InputStream firstFile, InputStream secondFile) throws IOException {
        final byte[] buf1 = new byte[4096];
        final byte[] buf2 = new byte[4096];
        while (true) {
            final int n1 = readFully(firstFile, buf1);
            final int n2 = readFully(secondFile, buf2);
            if (n1 != n2) {
                return false;
            }
            if (n1 == 0) {
                return true;
            }
            for (int i = 0; i < n1; i++) {
                if (buf1[i] != buf2[i]) {
                    return false;
                }
            }
        }
    }

    private static int readFully(InputStream in, byte[] buf) throws IOException {
        int total = 0;
        while (total < buf.length) {
            final int r = in.read(buf, total, buf.length - total);
            if (r == -1) {
                break;
            }
            total += r;
        }
        return total;
    }
}
