package at.esoren.vystormboards;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.image.BufferedImage;
import java.nio.file.Path;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GifTest {
    @TempDir Path folder;

    @Test void samplesThroughTheEndingAndKeepsTotalDuration() throws Exception {
        Path file = folder.resolve("long.gif");
        ImageWriter writer = ImageIO.getImageWritersByFormatName("gif").next();
        try (var out = ImageIO.createImageOutputStream(file.toFile())) {
            writer.setOutput(out);
            writer.prepareWriteSequence(null);
            for (int i = 0; i < 125; i++) {
                var image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
                image.setRGB(0, 0, i == 124 ? 0x00ff00 : 0xff0000);
                writer.writeToSequence(new IIOImage(image, null, null), null);
            }
            writer.endWriteSequence();
        } finally { writer.dispose(); }
        var cropped = Assets.read(file);
        var sampled = Assets.read(file, true, java.util.logging.Logger.getAnonymousLogger());
        assertEquals(120, sampled.frames().size());
        assertEquals(0x00ff00, sampled.frames().getLast().getRGB(0, 0) & 0xffffff);
        assertEquals(125 * cropped.delay(), sampled.delays().stream().mapToInt(Integer::intValue).sum());
    }

    @Test
    void readsEveryFrameOfAnAnimatedGif() throws Exception {
        Path file = folder.resolve("blink.gif");
        ImageWriter writer = ImageIO.getImageWritersByFormatName("gif").next();
        try (var out = ImageIO.createImageOutputStream(file.toFile())) {
            writer.setOutput(out);
            writer.prepareWriteSequence(null);
            for (int color : new int[]{0xFF0000, 0x00FF00, 0x0000FF}) {
                BufferedImage frame = new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB);
                for (int x = 0; x < 8; x++) for (int y = 0; y < 8; y++) frame.setRGB(x, y, color);
                writer.writeToSequence(new IIOImage(frame, null, null), null);
            }
            writer.endWriteSequence();
        }
        var loaded = Assets.read(file);
        assertEquals(3, loaded.frames().size());
        assertEquals(0x00FF00, loaded.frames().get(1).getRGB(4, 4) & 0xFFFFFF);
    }
}
