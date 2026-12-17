package at.esoren.vystormboards;

import java.awt.image.BufferedImage;

/** The 128x128 editor preview pictures: one tile of a board, or the whole page scaled down with its click areas. Any thread (no server state). */
final class PreviewImages {
    private PreviewImages() {}

    static BufferedImage tileImage(Board board, int[] pixels, int tile) {
        var image = new BufferedImage(128, 128, BufferedImage.TYPE_INT_RGB);
        int start = tile % board.width * 128 + tile / board.width * 128 * board.pixelWidth();
        image.setRGB(0, 0, 128, 128, pixels, start, board.pixelWidth());
        return image;
    }

    static BufferedImage previewImage(Board board, int[] pixels, int page) {
        int width = board.pixelWidth(), height = board.pixelHeight();
        BufferedImage image = thumbnail(pixels, width, height);
        double scale = 128.0 / Math.max(width, height);
        int dx = (128 - (int)(width * scale)) / 2, dy = (128 - (int)(height * scale)) / 2;
        var graphics = image.createGraphics();
        try {
            graphics.setColor(java.awt.Color.YELLOW);
            for (Board.Click area : board.clicks) {
                if (area.page() > 0 && area.page() != page + 1) continue;
                int left = Math.max(0, area.x()), top = Math.max(0, area.y());
                long right = Math.min(width, (long)area.x() + area.w()), bottom = Math.min(height, (long)area.y() + area.h());
                if (right <= left || bottom <= top) continue;
                int x = (int)(left * scale), y = (int)(top * scale);
                graphics.drawRect(dx + x, dy + y, (int)Math.ceil(right * scale) - x - 1, (int)Math.ceil(bottom * scale) - y - 1);
            }
        } finally { graphics.dispose(); }
        return image;
    }

    static BufferedImage thumbnail(int[] pixels, int width, int height) {
        BufferedImage source = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB); source.setRGB(0, 0, width, height, pixels, 0, width);
        BufferedImage out = new BufferedImage(128, 128, BufferedImage.TYPE_INT_RGB); var g = out.createGraphics();
        try { double scale = Math.min(128.0 / width, 128.0 / height); int w = Math.max(1, (int) (width * scale)), h = Math.max(1, (int) (height * scale));
            g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR); g.drawImage(source, (128 - w) / 2, (128 - h) / 2, w, h, null);
        } finally { g.dispose(); } return out;
    }
}
