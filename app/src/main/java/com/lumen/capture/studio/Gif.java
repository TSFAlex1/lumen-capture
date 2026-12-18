package com.lumen.capture.studio;

import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** A small animated GIF writer: a palette chosen for each frame, with error-diffusion dithering. */
public final class Gif {
    private final OutputStream out;
    private final int width, height;
    private final int[] counts = new int[32768];
    private final int[] nearest = new int[32768];

    public Gif(OutputStream out, int width, int height) throws IOException {
        this.out = out;
        this.width = width;
        this.height = height;
        write('G', 'I', 'F', '8', '9', 'a');
        shortValue(width);
        shortValue(height);
        write(0x70, 0, 0); // no global palette
        // Loop forever.
        write(0x21, 0xff, 11, 'N', 'E', 'T', 'S', 'C', 'A', 'P', 'E', '2', '.', '0', 3, 1, 0, 0, 0);
    }

    /** Pixels are 0xRRGGBB, top row first. The delay is in hundredths of a second. */
    public void add(int[] pixels, int delay) throws IOException {
        int[] palette = palette(pixels);
        byte[] indexed = dither(pixels, palette);
        write(0x21, 0xf9, 4, 0x04);
        shortValue(delay);
        write(0, 0);
        write(0x2c, 0, 0, 0, 0);
        shortValue(width);
        shortValue(height);
        write(0x87); // local palette of 256 colours
        for (int i = 0; i < 256; i++) {
            int c = i < palette.length ? palette[i] : 0;
            write(c >> 16 & 0xff, c >> 8 & 0xff, c & 0xff);
        }
        compress(indexed);
    }

    public void finish() throws IOException {
        write(0x3b);
        out.flush();
    }

    private static int key(int r, int g, int b) {
        return (r >> 3) << 10 | (g >> 3) << 5 | b >> 3;
    }

    private static int channel(int key, int which) {
        int v = key >> (10 - which * 5) & 31;
        return v << 3 | v >> 2;
    }

    /** Median cut over a 15-bit histogram. */
    private int[] palette(int[] pixels) {
        Arrays.fill(counts, 0);
        for (int p : pixels) counts[key(p >> 16 & 0xff, p >> 8 & 0xff, p & 0xff)]++;
        List<Integer> used = new ArrayList<>();
        for (int k = 0; k < counts.length; k++) if (counts[k] > 0) used.add(k);
        List<List<Integer>> boxes = new ArrayList<>();
        boxes.add(used);
        while (boxes.size() < 256) {
            int best = -1, axis = 0;
            long score = 0;
            for (int i = 0; i < boxes.size(); i++) {
                List<Integer> box = boxes.get(i);
                if (box.size() < 2) continue;
                long total = 0;
                for (int k : box) total += counts[k];
                for (int c = 0; c < 3; c++) {
                    int low = 255, high = 0;
                    for (int k : box) {
                        low = Math.min(low, channel(k, c));
                        high = Math.max(high, channel(k, c));
                    }
                    long s = (high - low) * total;
                    if (s > score) {
                        score = s;
                        best = i;
                        axis = c;
                    }
                }
            }
            if (best < 0) break;
            List<Integer> box = boxes.get(best);
            final int sortAxis = axis;
            box.sort(Comparator.comparingInt(k -> channel(k, sortAxis)));
            long total = 0, seen = 0;
            for (int k : box) total += counts[k];
            int cut = 1;
            for (int i = 0; i < box.size() - 1; i++) {
                seen += counts[box.get(i)];
                cut = i + 1;
                if (seen * 2 >= total) break;
            }
            boxes.set(best, new ArrayList<>(box.subList(0, cut)));
            boxes.add(new ArrayList<>(box.subList(cut, box.size())));
        }
        int[] palette = new int[boxes.size()];
        for (int i = 0; i < palette.length; i++) {
            long r = 0, g = 0, b = 0, n = 0;
            for (int k : boxes.get(i)) {
                long weight = counts[k];
                r += channel(k, 0) * weight;
                g += channel(k, 1) * weight;
                b += channel(k, 2) * weight;
                n += weight;
            }
            if (n > 0) palette[i] = (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (b / n);
        }
        return palette;
    }

    private int closest(int[] palette, int key) {
        if (nearest[key] >= 0) return nearest[key];
        int r = channel(key, 0), g = channel(key, 1), b = channel(key, 2), best = 0, distance = Integer.MAX_VALUE;
        for (int i = 0; i < palette.length; i++) {
            int dr = r - (palette[i] >> 16 & 0xff), dg = g - (palette[i] >> 8 & 0xff), db = b - (palette[i] & 0xff);
            int d = dr * dr * 3 + dg * dg * 4 + db * db * 2;
            if (d < distance) {
                distance = d;
                best = i;
            }
        }
        return nearest[key] = best;
    }

    private static int clamp(int v) {
        return v < 0 ? 0 : v > 255 ? 255 : v;
    }

    /** Floyd-Steinberg. Errors are kept in sixteenths. */
    private byte[] dither(int[] pixels, int[] palette) {
        Arrays.fill(nearest, -1);
        byte[] result = new byte[width * height];
        int[] here = new int[(width + 2) * 3], below = new int[(width + 2) * 3];
        int[] want = new int[3];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int p = pixels[y * width + x], at = (x + 1) * 3;
                for (int c = 0; c < 3; c++) want[c] = clamp((p >> (16 - c * 8) & 0xff) + here[at + c] / 16);
                int index = closest(palette, key(want[0], want[1], want[2]));
                result[y * width + x] = (byte) index;
                for (int c = 0; c < 3; c++) {
                    int error = want[c] - (palette[index] >> (16 - c * 8) & 0xff);
                    here[at + 3 + c] += error * 7;
                    below[at - 3 + c] += error * 3;
                    below[at + c] += error * 5;
                    below[at + 3 + c] += error;
                }
            }
            int[] swap = here;
            here = below;
            below = swap;
            Arrays.fill(below, 0);
        }
        return result;
    }

    private final byte[] block = new byte[255];
    private int blockLength, bits, bitCount;

    private void code(int value, int size) throws IOException {
        bits |= value << bitCount;
        bitCount += size;
        while (bitCount >= 8) {
            block[blockLength++] = (byte) bits;
            bits >>>= 8;
            bitCount -= 8;
            if (blockLength == 255) flushBlock();
        }
    }

    private void flushBlock() throws IOException {
        if (blockLength == 0) return;
        out.write(blockLength);
        out.write(block, 0, blockLength);
        blockLength = 0;
    }

    /** GIF's variable-width LZW. */
    private void compress(byte[] data) throws IOException {
        final int clear = 256, end = 257;
        int[] keys = new int[8192], codes = new int[8192];
        Arrays.fill(keys, -1);
        int next = 258, size = 9;
        write(8);
        code(clear, size);
        int prefix = data[0] & 0xff;
        for (int i = 1; i < data.length; i++) {
            int value = data[i] & 0xff, key = prefix << 8 | value;
            int slot = (key ^ key >>> 7) & 8191;
            while (keys[slot] >= 0 && keys[slot] != key) slot = slot + 1 & 8191;
            if (keys[slot] == key) {
                prefix = codes[slot];
                continue;
            }
            code(prefix, size);
            if (next > (1 << size) - 1 && size < 12) size++;
            if (next < 4096) {
                keys[slot] = key;
                codes[slot] = next++;
            } else {
                code(clear, size);
                Arrays.fill(keys, -1);
                next = 258;
                size = 9;
            }
            prefix = value;
        }
        code(prefix, size);
        if (next > (1 << size) - 1 && size < 12) size++;
        code(end, size);
        if (bitCount > 0) {
            block[blockLength++] = (byte) bits;
            bits = bitCount = 0;
        }
        flushBlock();
        write(0);
    }

    private void write(int... values) throws IOException {
        for (int v : values) out.write(v);
    }

    private void shortValue(int v) throws IOException {
        write(v & 0xff, v >> 8 & 0xff);
    }
}
