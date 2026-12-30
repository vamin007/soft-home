package dev.softhome;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import javax.imageio.ImageIO;

/** Draws every app's tile and cover on one sheet: ArtSheet <art folder> <out.png> <dark|light> <tiles|covers> */
final class ArtSheet {
    public static void main(String[] args) throws Exception {
        final boolean dark = args[2].equals("dark"), covers = args[3].equals("covers");
        final Palette p = new Palette(dark);
        List<File> files = sources(new File(args[0]));
        ExecutorService pool = Executors.newFixedThreadPool(4);
        List<Future<BufferedImage>> jobs = new ArrayList<>();
        for (final File f : files) {
            jobs.add(pool.submit(() -> {
                Art a = read(f);
                return covers ? image(a.cover(dark, p.base), Art.COVER_W, Art.COVER_H, BufferedImage.TYPE_INT_RGB)
                        : image(a.tile(dark, p.panel, 20), Art.TILE_W, Art.TILE_H, BufferedImage.TYPE_INT_ARGB);
            }));
        }
        int cols = covers ? 4 : 6, w = covers ? 480 : 352, h = covers ? 270 : 198, gap = covers ? 6 : 20;
        int rows = (files.size() + cols - 1) / cols;
        BufferedImage out = new BufferedImage(cols * (w + gap) + gap, rows * (h + gap) + gap, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setColor(new Color(covers ? 0x808080 : p.base));
        g.fillRect(0, 0, out.getWidth(), out.getHeight());
        for (int i = 0; i < files.size(); i++) {
            g.drawImage(jobs.get(i).get(), gap + i % cols * (w + gap), gap + i / cols * (h + gap), w, h, null);
        }
        pool.shutdown();
        ImageIO.write(out, "png", new File(args[1]));
    }

    /** One picture per app: its banner, or its icon when it has none. */
    static List<File> sources(File dir) {
        List<File> out = new ArrayList<>();
        File[] all = dir.listFiles();
        Arrays.sort(all);
        for (File f : all) {
            String n = f.getName();
            if (n.startsWith("dev.softhome")) continue;
            if (n.endsWith(".banner.png")) out.add(f);
            if (n.endsWith(".icon.png") && !new File(dir, n.replace(".icon.", ".banner.")).exists()) out.add(f);
        }
        return out;
    }

    static Art read(File f) throws Exception {
        BufferedImage b = ImageIO.read(f);
        int w = b.getWidth(), h = b.getHeight();
        return new Art(b.getRGB(0, 0, w, h, null, 0, w), w, h);
    }

    static BufferedImage image(int[] px, int w, int h, int type) {
        BufferedImage b = new BufferedImage(w, h, type);
        b.setRGB(0, 0, w, h, px, 0, w);
        return b;
    }
}
