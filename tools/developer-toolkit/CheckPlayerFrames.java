import java.awt.image.BufferedImage;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/** Check the on-screen H.264 test pattern, independently of the Media3 clock and view hierarchy. */
class CheckPlayerFrames {
    public static void main(String[] args) throws Exception {
        for (String name : args) {
            BufferedImage image = ImageIO.read(Path.of(name).toFile());
            int saturated = 0;
            // All three players show the test pattern near the center of the
            // top quarter. Avoid the controls, poster and recommendations below the player.
            for (int y = 10; y < 25; ++y) {
                for (int x = 40; x < 60; ++x) {
                    int rgb = image.getRGB(x * image.getWidth() / 100, y * image.getHeight() / 100);
                    int r = (rgb >> 16) & 255, g = (rgb >> 8) & 255, b = rgb & 255;
                    if (Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b)) >= 90) ++saturated;
                }
            }
            if (saturated < 30) throw new AssertionError("Missing color bars in " + name);
            System.out.println("PASS visible color bars in " + Path.of(name).getFileName());
        }
    }
}
