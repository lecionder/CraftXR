import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;

import javax.imageio.ImageIO;

/**
 * Draws android/app/src/main/assets/vr_splash.png: the image Horizon OS shows in VR while the game process boots
 * (until Vivecraft renders its first frame). Run: java tools/VrSplash.java android/app/src/main/assets/vr_splash.png
 * Transparent background, CraftXR wordmark only (no text to translate).
 */
public class VrSplash {
    public static void main(String[] args) throws Exception {
        int w = 1024, h = 512;
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);

        // Rounded dark card with a purple -> blue rim.
        RoundRectangle2D card = new RoundRectangle2D.Float(32, 96, w - 64, h - 192, 64, 64);
        g.setColor(new Color(0x0A, 0x0A, 0x12, 235));
        g.fill(card);
        g.setPaint(new GradientPaint(32, 0, new Color(0x8B5CF6), w - 32, 0, new Color(0x3B82F6)));
        g.setStroke(new BasicStroke(6f));
        g.draw(card);

        // Cube mark.
        int cx = 190, cy = h / 2, s = 70;
        int[][] top = {{cx, cy - s}, {cx + s, cy - s / 2}, {cx, cy}, {cx - s, cy - s / 2}};
        int[][] left = {{cx - s, cy - s / 2}, {cx, cy}, {cx, cy + s}, {cx - s, cy + s / 2}};
        int[][] right = {{cx + s, cy - s / 2}, {cx, cy}, {cx, cy + s}, {cx + s, cy + s / 2}};
        poly(g, top, new Color(0xC4B5FD));
        poly(g, left, new Color(0x8B5CF6));
        poly(g, right, new Color(0x3B82F6));

        // Wordmark: "Craft" white, "XR" purple -> blue.
        Font f = new Font(Font.SANS_SERIF, Font.BOLD, 150);
        g.setFont(f);
        int baseline = cy + 52;
        int x = 300;
        g.setColor(Color.WHITE);
        g.drawString("Craft", x, baseline);
        int craftW = g.getFontMetrics().stringWidth("Craft");
        g.setPaint(new GradientPaint(x + craftW, 0, new Color(0x8B5CF6), x + craftW + 200, 0, new Color(0x3B82F6)));
        g.drawString("XR", x + craftW, baseline);
        g.dispose();

        File out = new File(args.length > 0 ? args[0] : "vr_splash.png");
        if (out.getParentFile() != null) out.getParentFile().mkdirs();
        ImageIO.write(img, "png", out);
        System.out.println("wrote " + out + " (" + w + "x" + h + ")");
    }

    private static void poly(Graphics2D g, int[][] p, Color c) {
        int[] xs = new int[p.length], ys = new int[p.length];
        for (int i = 0; i < p.length; i++) {
            xs[i] = p[i][0];
            ys[i] = p[i][1];
        }
        g.setColor(c);
        g.fillPolygon(xs, ys, p.length);
    }
}
