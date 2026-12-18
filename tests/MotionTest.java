import com.lumen.capture.studio.Motion;
import java.util.Random;

/** Run with tools/test.ps1. */
public class MotionTest {
    static final int W = 192, H = 108;
    static double[][] scene = new double[64][];

    static double sample(double x, double y) {
        double v = 128;
        for (double[] s : scene) v += s[3] * Math.sin(s[0] * x + s[1] * y + s[2]);
        return v;
    }

    static byte[] frame(double dx, double dy, double angle) {
        byte[] out = new byte[W * H];
        double c = Math.cos(-angle), s = Math.sin(-angle);
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                double px = x - W / 2.0 - dx, py = y - H / 2.0 - dy;
                double v = sample(c * px - s * py, s * px + c * py);
                out[y * W + x] = (byte) Math.max(0, Math.min(255, v));
            }
        }
        return out;
    }

    static void expect(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        System.out.println("  ok  " + what);
    }

    public static void main(String[] args) {
        Random r = new Random(7);
        for (int i = 0; i < scene.length; i++) {
            scene[i] = new double[] {r.nextDouble() * 1.4 - 0.7, r.nextDouble() * 1.4 - 0.7, r.nextDouble() * 6.3, 9};
        }
        byte[] base = frame(0, 0, 0);
        for (double[] m : new double[][] {{5, -3, 0}, {-7.5, 2.25, 0}, {0, 0, 0.012}, {3, 4, -0.01}}) {
            Motion.Step s = Motion.estimate(base, frame(m[0], m[1], m[2]), W, H);
            expect(Math.abs(s.dx - m[0]) < 0.4 && Math.abs(s.dy - m[1]) < 0.4 && Math.abs(s.angle - m[2]) < 0.004,
                    String.format("finds shift (%.2f, %.2f) angle %.3f, got (%.2f, %.2f) %.4f",
                            m[0], m[1], m[2], s.dx, s.dy, s.angle));
        }
        Motion.Step flat = Motion.estimate(new byte[W * H], new byte[W * H], W, H);
        expect(flat.dx == 0 && flat.dy == 0 && flat.angle == 0, "blank frames give no motion");

        // A shaky path: the corrected path must be much steadier than the original.
        Motion.Step[] steps = new Motion.Step[180];
        double px = 0;
        for (int i = 0; i < steps.length; i++) {
            double next = 1.5 * i + (r.nextDouble() - 0.5) * 24;
            steps[i] = new Motion.Step(next - px, 0, 0);
            px = next;
        }
        for (String strength : new String[] {"low", "medium", "high"}) {
            Motion.Profile p = Motion.Profile.of(strength);
            Motion.Step[] fix = Motion.corrections(steps, 30, 1920, 1080, p);
            double x = 0, before = 0, after = 0, previous = 0;
            for (int i = 0; i < steps.length; i++) {
                x += steps[i].dx;
                double out = x + fix[i].dx;
                if (i > 0) {
                    before += Math.pow(steps[i].dx - 1.5, 2);
                    after += Math.pow(out - previous - 1.5, 2);
                }
                previous = out;
                if (Math.abs(fix[i].dx) > p.crop * 1920) throw new AssertionError("correction exceeds crop");
            }
            expect(after < before * 0.35, strength + " removes most jitter: " + Math.round(100 - 100 * after / before) + "%");
        }
        System.out.println("Motion tests passed");
    }
}
