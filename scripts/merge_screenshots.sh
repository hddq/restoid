#!/usr/bin/env bash
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
OUT_DIR="${1:-$REPO_ROOT/build/merged-screenshots}"
SRC_DIR="${2:-$REPO_ROOT/fastlane/metadata/android/en-US/images/phoneScreenshots}"

mkdir -p "$OUT_DIR"

TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

cat > "$TMP_DIR/MergeScreenshots.java" <<'EOF'
import java.awt.*;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

public class MergeScreenshots {
    public static void main(String[] args) throws Exception {
        String srcDir = args[0];
        String outDir = args[1];

        int[][] groups = {
            {1, 2, 3},
            {4, 5, 6},
            {7, 8, 9}
        };

        for (int[] g : groups) {
            BufferedImage[] imgs = new BufferedImage[g.length];
            for (int i = 0; i < g.length; i++) {
                File f = new File(srcDir, g[i] + ".png");
                if (!f.exists()) {
                    throw new IllegalStateException("Missing screenshot: " + f.getAbsolutePath());
                }
                imgs[i] = ImageIO.read(f);
            }

            int w = imgs[0].getWidth();
            int h = imgs[0].getHeight();
            int padX = 120;
            int padY = 120;
            int gap = 80;
            int cornerRadius = 64;

            int canvasW = padX * 2 + w * g.length + gap * (g.length - 1);
            int canvasH = padY * 2 + h;

            BufferedImage canvas = new BufferedImage(canvasW, canvasH, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g2 = canvas.createGraphics();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);

            GradientPaint bg = new GradientPaint(
                0, 0, new Color(24, 38, 43),
                canvasW, canvasH, new Color(11, 17, 19)
            );
            g2.setPaint(bg);
            g2.fillRect(0, 0, canvasW, canvasH);

            for (int i = 0; i < g.length; i++) {
                int x = padX + i * (w + gap);
                int y = padY;

                for (int s = 28; s >= 2; s -= 2) {
                    float alpha = 0.025f * (1.0f - (float) s / 32.0f);
                    g2.setColor(new Color(0f, 0f, 0f, alpha));
                    g2.fill(new RoundRectangle2D.Float(
                        x - s / 2f, y - s / 2f + 16,
                        w + s, h + s,
                        cornerRadius + s / 2f, cornerRadius + s / 2f
                    ));
                }

                Shape oldClip = g2.getClip();
                RoundRectangle2D.Float clipShape = new RoundRectangle2D.Float(x, y, w, h, cornerRadius, cornerRadius);
                g2.setClip(clipShape);
                g2.drawImage(imgs[i], x, y, w, h, null);
                g2.setClip(oldClip);

                g2.setColor(new Color(255, 255, 255, 36));
                g2.setStroke(new BasicStroke(3f));
                g2.draw(clipShape);
            }

            g2.dispose();

            String outName = String.format("restoid_%d_%d_%d.png", g[0], g[1], g[2]);
            File outFile = new File(outDir, outName);
            ImageIO.write(canvas, "PNG", outFile);
            System.out.println("Wrote " + outFile.getAbsolutePath() + " (" + canvasW + "x" + canvasH + ")");
        }
    }
}
EOF

java -Djava.awt.headless=true "$TMP_DIR/MergeScreenshots.java" "$SRC_DIR" "$OUT_DIR"
