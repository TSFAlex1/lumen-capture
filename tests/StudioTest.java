import com.lumen.capture.studio.Gif;
import com.lumen.capture.studio.ShotStatus;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Random;
import java.util.TimeZone;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

/** GIF output is checked by decoding it with the JDK; recording detection with real headset headers. */
public class StudioTest {
    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) throws Exception {
        gif();
        status();
        System.out.println("Studio tests passed");
    }

    static void gif() throws Exception {
        int w = 160, h = 90;
        Random random = new Random(1);
        int[][] frames = new int[3][w * h];
        for (int f = 0; f < 3; f++) {
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    // Two smooth frames, then noise, which fills the code table and forces resets.
                    frames[f][y * w + x] = f < 2
                            ? (x * 255 / w) << 16 | (y * 255 / h) << 8 | f * 120
                            : random.nextInt(1 << 24);
                }
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Gif gif = new Gif(out, w, h);
        for (int[] frame : frames) gif.add(frame, 7);
        gif.finish();

        ImageReader reader = ImageIO.getImageReadersByFormatName("gif").next();
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(out.toByteArray()))) {
            reader.setInput(in);
            check(reader.getNumImages(true) == 3, "frame count");
            for (int f = 0; f < 3; f++) {
                BufferedImage image = reader.read(f);
                check(image.getWidth() == w && image.getHeight() == h, "size");
                double error = 0;
                for (int y = 0; y < h; y++) {
                    for (int x = 0; x < w; x++) {
                        int got = image.getRGB(x, y), want = frames[f][y * w + x];
                        for (int shift = 0; shift < 24; shift += 8) error += Math.abs((got >> shift & 255) - (want >> shift & 255));
                    }
                }
                error /= w * h * 3;
                check(error < (f < 2 ? 6 : 45), "frame " + f + " is off by " + error);
            }
        }
    }

    static ShotStatus read(String head, long age) {
        return ShotStatus.parse("name=com.example.game-20261218-104302-0.mp4\nsize=2174991\nmtime=1000\nnow=" + (1000 + age)
                + "\nhead=" + head + "\n", TimeZone.getTimeZone("UTC"));
    }

    static void status() {
        String start = "0000001c667479706d703431000002006d70343169736f366d703431" + "0000000866726565";
        // As read from a finished recording on a Quest 3.
        String done = start + "002117396d6461740000001c6674797000000000";
        String open = start + "000000006d6461740000001c6674797000000000";
        check(!read(done, 5).recording, "a finished file is not recording");
        check(read(open, 5).recording, "a placeholder length means recording");
        check(!read(open, 500).recording, "an abandoned file is not recording");
        check(read("", 1).recording, "an empty new file is recording");
        // In progress: placeholder boxes, then the movie box of a fragmented file.
        String live = start + "0000000866726565" + "0000001c667479706d703431000002006d70343169736f366d703431" + "000005686d6f6f76";
        check(read(live, 5).recording, "a fragmented file is still recording");
        check(read(live.substring(0, 144), 1).recording, "the first 72 bytes are recording");
        check(read(open, 5).startedMs == 1797590582000L, "start time from the name: " + read(open, 5).startedMs);
        ShotStatus none = ShotStatus.parse("", TimeZone.getTimeZone("UTC"));
        check(!none.recording && none.name.isEmpty(), "no files yet");
    }
}
