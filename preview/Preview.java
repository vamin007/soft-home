package dev.softhome;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.LinearGradientPaint;
import java.awt.RenderingHints;
import java.awt.font.FontRenderContext;
import java.awt.font.TextAttribute;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import org.json.JSONArray;

/**
 * Runs Soft Home on a computer with artwork copied from the stick, and saves what it draws.
 * Preview <art folder> <fonts folder> <out folder> <dark|light> <script>
 * A script is steps with commas between them: L U R D for the arrows, ok, hold, back, a number of
 * milliseconds to let pass, "type=net", or "save=name" to write name.png. A folder of posters with a
 * list.json (title, about, file) fills the Bookmarks page, and answers searches for movies.
 */
final class Preview implements Host {
    static final Map<String, String> LABELS = new HashMap<>();

    static {
        String[] all = {"com.amazon.cloud9", "Silk Browser", "com.android.chrome", "Chrome",
                "com.amazon.firebat", "Prime Video", "com.amazon.firetv.youtube", "YouTube", "com.amazon.venezia", "Appstore",
                "com.cbs.ott", "Paramount+", "com.disney.disneyplus", "Disney+", "com.espn.gtv", "ESPN",
                "com.foxsports.videogo", "FSGO", "com.fxnetworks.fxnow", "FXNOW", "com.hbo.hbonow", "HBO Max",
                "com.hulu.plus", "Hulu", "com.imdb.livingroom.firetv", "IMDb", "com.netflix.ninja", "Netflix",
                "com.peacock.peacockfiretv", "Peacock", "org.chromium.youtube_apk", "YouTube"};
        for (int i = 0; i < all.length; i += 2) LABELS.put(all[i], all[i + 1]);
    }

    static final FontRenderContext METRICS = new FontRenderContext(null, true, true);
    static Font[] fonts;
    final Map<String, Art> arts = new HashMap<>();
    final Map<String, Object> tiles = new HashMap<>(), covers = new HashMap<>();
    final List<String> log = new ArrayList<>();
    final List<Mark> known = new ArrayList<>();
    boolean dark;
    Ui ui;

    public static void main(String[] args) throws Exception {
        fonts(new File(args[1]));
        Preview host = new Preview();
        host.dark = args[3].equals("dark");
        host.ui = new Ui(host, host.dark);
        List<App> apps = new ArrayList<>();
        for (File f : ArtSheet.sources(new File(args[0]))) {
            String pkg = f.getName().replaceAll("\\.(banner|icon)\\.png$", "");
            if (!LABELS.containsKey(pkg)) continue;
            App a = new App();
            a.pkg = pkg;
            a.label = LABELS.get(pkg);
            a.version = "7.1.4";
            Art art = ArtSheet.read(f);
            host.arts.put(pkg, art);
            a.accent = art.accent;
            a.opened = pkg.hashCode() % 3 == 0 ? 0 : host.now() - (Math.abs(pkg.hashCode()) % 5000) * 60000L;
            a.searchable = pkg.contains("netflix") || pkg.contains("hulu");
            apps.add(a);
        }
        Collections.sort(apps, (a, b) -> a.label.compareToIgnoreCase(b.label));
        Art web = ArtSheet.read(new File(args[1], "web.jpg"));
        host.arts.put(host.ui.web.key(), web);
        host.ui.web.accent = web.accent;
        host.ui.setApps(apps);
        host.ui.setMarks(new ArrayList<>(Arrays.asList(Mark.incognito())));
        if (args.length > 5) host.bookmarks(new File(args[5]));
        long t = 0;
        for (String s : args[4].split(",")) {
            if (s.equals("L")) host.ui.move(Ui.LEFT);
            else if (s.equals("U")) host.ui.move(Ui.UP);
            else if (s.equals("R")) host.ui.move(Ui.RIGHT);
            else if (s.equals("D")) host.ui.move(Ui.DOWN);
            else if (s.equals("ok")) host.ui.ok();
            else if (s.equals("hold")) host.ui.hold();
            else if (s.equals("back")) host.ui.back();
            else if (s.startsWith("type=")) for (char c : s.substring(5).toCharArray()) host.ui.type("" + c);
            else if (s.startsWith("save=")) ImageIO.write(host.frame(), "png", new File(args[2], s.substring(5) + ".png"));
            else for (long end = t + Long.parseLong(s); t < end; ) host.ui.step(t = Math.min(end, t + 16));
        }
    }

    /** Bookmarks for the pictures in this folder: posters are movies, and the rest are websites' icons. */
    private void bookmarks(File dir) throws Exception {
        JSONArray all = new JSONArray(new String(Files.readAllBytes(new File(dir, "list.json").toPath()), "UTF-8"));
        for (int i = 0; i < all.length(); i++) {
            JSONArray one = all.getJSONArray(i);
            Mark m = new Mark();
            m.id = "mark" + i;
            m.label = one.getString(0);
            m.about = one.getString(1);
            m.link = one.length() > 3 ? one.getString(3) : "";
            m.movie = !m.link.startsWith("http") || m.link.contains("netflix.com/");
            m.pkg = m.link.isEmpty() ? "com.hbo.hbonow" : "com.netflix.ninja";
            m.entry = "Q" + i;
            if (!one.getString(2).isEmpty()) {
                Art art = ArtSheet.read(new File(dir, one.getString(2)));
                arts.put(m.id, art);
                m.code = 1;
                m.accent = Art.strongest(art.px, !m.movie);
            }
            if (m.movie) known.add(m);
            if (i % 9 < 8) ui.marks.add(m);
        }
        ui.refresh();
    }

    static void fonts(File dir) throws Exception {
        fonts = new Font[]{Font.createFont(Font.TRUETYPE_FONT, new File(dir, "light.ttf")),
                Font.createFont(Font.TRUETYPE_FONT, new File(dir, "regular.ttf")),
                Font.createFont(Font.TRUETYPE_FONT, new File(dir, "display.ttf")).deriveFont(Collections.singletonMap(TextAttribute.TRACKING, -0.024f))};
    }

    BufferedImage frame() {
        BufferedImage out = new BufferedImage(1920, 1080, BufferedImage.TYPE_INT_RGB);
        ui.draw(new Paper(out));
        return out;
    }

    @Override
    public long now() {
        return 1798578000000L;
    }

    @Override
    public String clock() {
        return "3:42 PM";
    }

    @Override
    public String date() {
        return "Tuesday, December 29";
    }

    @Override
    public float measure(String s, float size, int face) {
        return (float) fonts[face].deriveFont(size).getStringBounds(s, METRICS).getWidth();
    }

    @Override
    public void redraw() {
    }

    @Override
    public Object tile(Item a) {
        Art art = arts.get(a.key());
        if (art == null) return null;
        boolean movie = a instanceof Mark && ((Mark) a).movie;
        return tiles.computeIfAbsent(a.key() + dark, k -> movie
                ? ArtSheet.image(art.poster(dark, ui.p.panel, 20), Art.POSTER_W, Art.POSTER_H, BufferedImage.TYPE_INT_ARGB)
                : ArtSheet.image(a instanceof Mark ? art.badge(dark, 20) : art.tile(dark, ui.p.panel, 20), Art.TILE_W, Art.TILE_H, BufferedImage.TYPE_INT_ARGB));
    }

    @Override
    public Object cover(Item a) {
        Art art = arts.get(a.key());
        if (art == null) return page(a.accent);
        return covers.computeIfAbsent(a.key() + dark, k -> ArtSheet.image(
                art.cover(dark, ui.p.base), Art.COVER_W, Art.COVER_H, BufferedImage.TYPE_INT_RGB));
    }

    @Override
    public Object thumb(Mark movie) {
        return tile(movie);
    }

    @Override
    public void findMovies(String words) {
        List<Mark> out = new ArrayList<>();
        for (Mark m : known) if (m.label.toLowerCase().contains(words) && out.size() < 6) out.add(m);
        if (!words.isEmpty()) ui.found(words, out, "");
    }

    @Override
    public void keep(List<Mark> marks) {
        log.add("keep " + marks.size());
    }

    @Override
    public void open(Mark m, String browser) {
        log.add("open " + m.id);
    }

    @Override
    public void web() {
        log.add("web");
    }

    @Override
    public Object page(int accent) {
        return covers.computeIfAbsent("page" + accent + dark, k -> ArtSheet.image(
                Art.page(dark, ui.p.base, accent), Art.COVER_W, Art.COVER_H, BufferedImage.TYPE_INT_RGB));
    }

    @Override
    public List<App> mostUsed(List<App> apps, int n) {
        List<App> out = new ArrayList<>();
        for (String pkg : Arrays.asList("com.amazon.firetv.youtube", "com.hbo.hbonow", "com.peacock.peacockfiretv", "com.netflix.ninja", "com.hulu.plus")) {
            for (App a : apps) if (a.pkg.equals(pkg)) out.add(a);
        }
        return out.subList(0, Math.min(n, out.size()));
    }

    @Override
    public void open(App a) {
        log.add("open " + a.pkg);
    }

    @Override
    public void info(App a) {
        log.add("info " + a.pkg);
    }

    @Override
    public void settings() {
        log.add("settings");
    }

    @Override
    public void amazonHome() {
        log.add("amazon");
    }

    @Override
    public void searchIn(App a, String query) {
        log.add("search " + a.pkg + " " + query);
    }

    @Override
    public void searchStore(String query) {
        log.add("store " + query);
    }

    @Override
    public void setDark(boolean on) {
        dark = on;
    }

    @Override
    public void setHidden(App a, boolean on) {
    }

    @Override
    public void setLive(App a, boolean on) {
    }

    /** Draws on a picture. */
    static final class Paper implements Pen {
        private static BufferedImage light;
        private final Graphics2D g;

        Paper(BufferedImage out) {
            g = out.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        }

        private void ink(int color) {
            g.setPaint(new Color(color, true));
        }

        @Override
        public void clear(int color) {
            ink(color);
            g.fillRect(0, 0, 1920, 1080);
        }

        @Override
        public void box(float x, float y, float w, float h, float r, int color) {
            ink(color);
            g.fill(r <= 0 ? new Rectangle2D.Float(x, y, w, h) : new RoundRectangle2D.Float(x, y, w, h, 2 * r, 2 * r));
        }

        @Override
        public void frame(float x, float y, float w, float h, float r, float thick, int color) {
            ink(color);
            g.setStroke(new BasicStroke(thick));
            g.draw(new RoundRectangle2D.Float(x, y, w, h, 2 * r, 2 * r));
        }

        @Override
        public void line(float x0, float y0, float x1, float y1, float thick, int color) {
            ink(color);
            g.setStroke(new BasicStroke(thick, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(new Line2D.Float(x0, y0, x1, y1));
        }

        @Override
        public void ring(float x, float y, float r, float thick, int color) {
            ink(color);
            g.setStroke(new BasicStroke(thick));
            g.draw(new Ellipse2D.Float(x - r, y - r, 2 * r, 2 * r));
        }

        @Override
        public void text(String s, float x, float y, float size, int color, int face, int align) {
            Font f = fonts[face].deriveFont(size);
            float w = align == LEFT ? 0 : (float) f.getStringBounds(s, METRICS).getWidth();
            ink(color);
            g.setFont(f);
            g.drawString(s, align == LEFT ? x : align == CENTER ? x - w / 2 : x - w, y);
        }

        @Override
        public void image(Object image, float x, float y, float w, float h, float alpha) {
            if (image == null) return;
            BufferedImage b = (BufferedImage) image;
            java.awt.geom.AffineTransform at = java.awt.geom.AffineTransform.getTranslateInstance(x, y);
            at.scale(w / b.getWidth(), h / b.getHeight());
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, Math.max(0, Math.min(1, alpha))));
            g.drawImage(b, at, null);
            g.setComposite(AlphaComposite.SrcOver);
        }

        @Override
        public void glow(float x, float y, float w, float h, int color, float alpha) {
            boolean tall = h > w;
            int gw = Art.glowW(tall), gh = Art.glowH(tall);
            byte[] a = Art.glow(tall);
            int[] px = new int[a.length];
            for (int i = 0; i < a.length; i++) px[i] = (a[i] & 255) << 24 | color & 0xFFFFFF;
            float kx = w / (gw - 2 * Art.GLOW_PAD), ky = h / (gh - 2 * Art.GLOW_PAD);
            image(ArtSheet.image(px, gw, gh, BufferedImage.TYPE_INT_ARGB), x - Art.GLOW_PAD * kx, y - Art.GLOW_PAD * ky, gw * kx, gh * ky, alpha);
        }

        @Override
        public void shine(float x, float y, float w, float h, float r, float at) {
            float band = w * 0.55f, start = x - band + (w + band) * at;
            Color none = new Color(255, 255, 255, 0);
            g.setPaint(new LinearGradientPaint(new Point2D.Float(start, y), new Point2D.Float(start + band, y + band * 0.35f),
                    new float[]{0, 0.5f, 1}, new Color[]{none, new Color(255, 255, 255, 84), none}));
            g.fill(new RoundRectangle2D.Float(x, y, w, h, 2 * r, 2 * r));
        }
    }
}
