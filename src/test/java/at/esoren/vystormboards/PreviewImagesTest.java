package at.esoren.vystormboards;

import static org.junit.jupiter.api.Assertions.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

class PreviewImagesTest {
    private static Board board(String yaml) throws Exception {
        var config = new YamlConfiguration();
        config.loadFromString(yaml);
        return Board.read("wall", config);
    }

    @Test void givenOneTileBoard_whenTakingTheTile_thenItIsThePixelsUnchanged() throws Exception {
        Board b = board("width: 1\nheight: 1\nfacing: north");
        int[] rgb = new int[128 * 128];
        rgb[5 * 128 + 7] = 0x123456;
        var tile = PreviewImages.tileImage(b, rgb, 0);
        assertEquals(128, tile.getWidth());
        assertEquals(0x123456, tile.getRGB(7, 5) & 0xffffff);
    }

    @Test void givenWideImage_whenMakingAThumbnail_thenItIsLetterboxedTo128() {
        var image = PreviewImages.thumbnail(new int[256 * 64], 256, 64);
        assertEquals(128, image.getWidth());
        assertEquals(128, image.getHeight());
        assertEquals(0, image.getRGB(64, 0) & 0xffffff, "black bar above the picture");
    }

    @Test void givenNoClickAreas_whenPreviewingAPage_thenNoYellowFrameIsDrawn() throws Exception {
        Board b = board("width: 1\nheight: 1\nfacing: north");
        var preview = PreviewImages.previewImage(b, new int[128 * 128], 0);
        for (int x = 0; x < 128; x++) assertNotEquals(0xffff00, preview.getRGB(x, 0) & 0xffffff);
    }
}
