package com.lumen.capture.studio;

import java.util.Arrays;

/**
 * Camera-shake maths, free of Android classes so it can be tested on a computer.
 * Images are small grayscale frames, row 0 at the top, x to the right and y down.
 */
public final class Motion {
    private Motion() { }

    /** How far the picture moved between two frames: pixels and radians. */
    public static final class Step {
        public final double dx, dy, angle;

        public Step(double dx, double dy, double angle) {
            this.dx = dx;
            this.dy = dy;
            this.angle = angle;
        }
    }

    private static final int BLOCK = 24, RANGE = 12, COLS = 5, ROWS = 3;

    /** Tracks a grid of blocks and fits one shift plus a small rotation to them. */
    public static Step estimate(byte[] prev, byte[] cur, int w, int h) {
        double[][] hits = new double[COLS * ROWS][];
        int count = 0;
        int spanX = w - BLOCK - 2 * RANGE, spanY = h - BLOCK - 2 * RANGE;
        for (int row = 0; row < ROWS; row++) {
            for (int col = 0; col < COLS; col++) {
                int x = RANGE + spanX * col / (COLS - 1);
                int y = RANGE + spanY * row / (ROWS - 1);
                if (!textured(prev, w, x, y)) continue;
                double[] move = match(prev, cur, w, x, y);
                if (move == null) continue;
                hits[count++] = new double[] {x + BLOCK / 2.0 - w / 2.0, y + BLOCK / 2.0 - h / 2.0, move[0], move[1]};
            }
        }
        if (count < 3) return new Step(0, 0, 0);

        double[] xs = new double[count], ys = new double[count];
        for (int i = 0; i < count; i++) {
            xs[i] = hits[i][2];
            ys[i] = hits[i][3];
        }
        double tx = median(xs), ty = median(ys);

        // Fit translation and rotation, ignoring blocks that belong to moving objects.
        double angle = 0;
        for (int pass = 0; pass < 3; pass++) {
            double sx = 0, sy = 0, cross = 0, radius = 0;
            int used = 0;
            double limit = pass == 0 ? 4.0 : pass == 1 ? 2.0 : 1.2;
            for (int i = 0; i < count; i++) {
                double px = hits[i][0], py = hits[i][1];
                double rx = hits[i][2] - (tx - angle * py), ry = hits[i][3] - (ty + angle * px);
                if (Math.hypot(rx, ry) > limit) continue;
                used++;
                sx += hits[i][2] + angle * py;
                sy += hits[i][3] - angle * px;
                cross += px * (hits[i][3] - ty) - py * (hits[i][2] - tx);
                radius += px * px + py * py;
            }
            if (used < 3 || radius == 0) break;
            tx = sx / used;
            ty = sy / used;
            angle = cross / radius;
        }
        return new Step(tx, ty, angle);
    }

    private static boolean textured(byte[] img, int w, int x, int y) {
        long gradient = 0;
        for (int j = y; j < y + BLOCK; j += 2) {
            for (int i = x; i < x + BLOCK; i += 2) {
                int c = img[j * w + i] & 0xff;
                gradient += Math.abs(c - (img[j * w + i + 1] & 0xff)) + Math.abs(c - (img[(j + 1) * w + i] & 0xff));
            }
        }
        return gradient > BLOCK * BLOCK / 4 * 4;
    }

    private static long difference(byte[] prev, byte[] cur, int w, int x, int y, int dx, int dy, long stop) {
        long sum = 0;
        // Keep going while sum equals stop: an unfinished sum must never tie with the best match.
        for (int j = 0; j < BLOCK && sum <= stop; j++) {
            int a = (y + j) * w + x, b = (y + j + dy) * w + x + dx;
            for (int i = 0; i < BLOCK; i++) sum += Math.abs((prev[a + i] & 0xff) - (cur[b + i] & 0xff));
        }
        return sum;
    }

    private static double[] match(byte[] prev, byte[] cur, int w, int x, int y) {
        long best = Long.MAX_VALUE;
        int bx = 0, by = 0;
        for (int dy = -RANGE; dy <= RANGE; dy++) {
            for (int dx = -RANGE; dx <= RANGE; dx++) {
                long d = difference(prev, cur, w, x, y, dx, dy, best);
                if (d < best || (d == best && dx * dx + dy * dy < bx * bx + by * by)) {
                    best = d;
                    bx = dx;
                    by = dy;
                }
            }
        }
        // A match on the edge of the window is unreliable.
        if (Math.abs(bx) == RANGE || Math.abs(by) == RANGE) return null;
        double fx = refine(difference(prev, cur, w, x, y, bx - 1, by, Long.MAX_VALUE), best,
                difference(prev, cur, w, x, y, bx + 1, by, Long.MAX_VALUE));
        double fy = refine(difference(prev, cur, w, x, y, bx, by - 1, Long.MAX_VALUE), best,
                difference(prev, cur, w, x, y, bx, by + 1, Long.MAX_VALUE));
        return new double[] {bx + fx, by + fy};
    }

    private static double refine(long left, long mid, long right) {
        long curve = left - 2 * mid + right;
        if (curve <= 0) return 0;
        return Math.max(-0.5, Math.min(0.5, 0.5 * (left - right) / curve));
    }

    private static double median(double[] values) {
        double[] copy = values.clone();
        Arrays.sort(copy);
        int n = copy.length;
        return n % 2 == 1 ? copy[n / 2] : (copy[n / 2 - 1] + copy[n / 2]) / 2;
    }

    /** Strength presets: smoothing window in seconds and the share of each edge given up to it. */
    public static final class Profile {
        public final double seconds, crop;

        private Profile(double seconds, double crop) {
            this.seconds = seconds;
            this.crop = crop;
        }

        public static Profile of(String strength) {
            switch (strength) {
                case "low": return new Profile(0.2, 0.05);
                case "medium": return new Profile(0.45, 0.09);
                case "high": return new Profile(1.0, 0.15);
                default: throw new IllegalArgumentException("Unknown strength: " + strength);
            }
        }

        public double zoom() {
            return 1.0 / (1.0 - 2 * crop);
        }
    }

    /**
     * Turns per-frame motion into the offset to apply to each frame so the camera follows a
     * smoothed path. Offsets never exceed what the crop can hide.
     */
    public static Step[] corrections(Step[] steps, double fps, int w, int h, Profile profile) {
        int n = steps.length;
        double[][] path = new double[3][n];
        double x = 0, y = 0, a = 0;
        for (int i = 0; i < n; i++) {
            x += steps[i].dx;
            y += steps[i].dy;
            a += steps[i].angle;
            path[0][i] = x;
            path[1][i] = y;
            path[2][i] = a;
        }
        double sigma = Math.max(1, profile.seconds * fps);
        double[][] smooth = new double[3][];
        for (int k = 0; k < 3; k++) smooth[k] = gaussian(path[k], sigma);

        double maxX = profile.crop * w * 0.8, maxY = profile.crop * h * 0.8;
        double maxAngle = profile.crop * 0.3 * Math.min(w, h) / Math.max(w, h);
        Step[] out = new Step[n];
        for (int i = 0; i < n; i++) {
            out[i] = new Step(
                    clamp(smooth[0][i] - path[0][i], maxX),
                    clamp(smooth[1][i] - path[1][i], maxY),
                    clamp(smooth[2][i] - path[2][i], maxAngle));
        }
        return out;
    }

    private static double[] gaussian(double[] v, double sigma) {
        int n = v.length, radius = (int) Math.ceil(sigma * 3);
        double[] weights = new double[radius + 1];
        for (int i = 0; i <= radius; i++) weights[i] = Math.exp(-(i * i) / (2 * sigma * sigma));
        double[] out = new double[n];
        for (int i = 0; i < n; i++) {
            double sum = 0, total = 0;
            for (int o = -radius; o <= radius; o++) {
                // Mirror about the end points so a steady pan is not bent at the start or finish.
                int j = i + o;
                double value;
                if (j < 0) value = 2 * v[0] - v[Math.min(n - 1, -j)];
                else if (j >= n) value = 2 * v[n - 1] - v[Math.max(0, 2 * (n - 1) - j)];
                else value = v[j];
                double weight = weights[Math.abs(o)];
                sum += value * weight;
                total += weight;
            }
            out[i] = sum / total;
        }
        return out;
    }

    private static double clamp(double v, double limit) {
        return Math.max(-limit, Math.min(limit, v));
    }
}
