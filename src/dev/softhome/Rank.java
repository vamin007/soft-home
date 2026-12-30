package dev.softhome;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Works out which apps are used most.
 *
 * Every day an app is watched earns it points. Ten minutes earns one, and each further doubling adds
 * about one more, so a daily habit beats a single long film. Opening an app from Soft Home earns half
 * a point. Points lose half their value every two weeks, so the row follows what you watch now.
 */
final class Rank {
    static final double HALF_LIFE_DAYS = 14;
    static final double OPEN = 0.5;
    /** An app already in the front row counts for a little more, so near ties don't swap back and forth. */
    static final double STAY = 1.15;
    private static final double DAY = 86400000.0;

    /** Time an app spent in front, somewhere between two moments. */
    static final class Span {
        final String pkg;
        final long from, to;
        final double minutes;

        /** Android 5 gives the end of a record it has read back from disk as a length, not as a moment. */
        Span(String pkg, long from, long to, double minutes) {
            this.pkg = pkg;
            this.from = from;
            this.to = to < from ? from + to : to;
            this.minutes = minutes;
        }
    }

    private Rank() {
    }

    static double fade(double days) {
        return Math.pow(0.5, Math.max(0, days) / HALF_LIFE_DAYS);
    }

    /**
     * Points for some minutes somewhere in some days. Under three is only having a look. A record of many
     * days doesn't say on how many of them the app was used, so this takes it to be half an hour each time.
     */
    static double points(double minutes, double days, double age) {
        if (minutes < 3) return 0;
        days = Math.max(1, Math.min(days, minutes / 30));
        return days * Math.log(1 + minutes / days / 10) / Math.log(2) * fade(age);
    }

    /**
     * Adds up points. Android keeps the same time at several levels, days, then weeks, then months,
     * so give the finest level first: each coarser one only adds minutes the finer ones don't cover.
     */
    static Map<String, Double> score(List<List<Span>> levels, long now) {
        Map<String, Double> out = new HashMap<>();
        List<Span> finer = new ArrayList<>();
        for (List<Span> level : levels) {
            List<Span> added = new ArrayList<>();
            for (Span s : level) {
                double minutes = s.minutes;
                long until = Math.min(s.to, now);
                for (Span f : finer) {
                    if (f.to <= s.from || f.from >= s.to) continue;
                    if (f.pkg.equals(s.pkg)) minutes -= f.minutes;
                    until = Math.min(until, Math.max(s.from, f.from));
                }
                double days = (until - s.from) / DAY, age = (now - (s.from + until) / 2.0) / DAY;
                double p = points(minutes, days, age);
                if (p > 0) out.put(s.pkg, p + (out.containsKey(s.pkg) ? out.get(s.pkg) : 0));
                added.add(new Span(s.pkg, s.from, s.to, Math.max(0, minutes)));
            }
            finer.addAll(added);
        }
        return out;
    }

    /** A count of opens that fades like everything else, brought up to date. */
    static double opens(double count, long since, long now) {
        return count * fade((now - since) / DAY);
    }

    /** What is left of an app's points when some of them were taken back a while ago. Those have faded just as much. */
    static double left(double points, double taken, long since, long now) {
        double left = points - taken * fade((now - since) / DAY);
        return left < 0.05 ? 0 : left;                       // less than one short visit is only rounding
    }

    /** The most used apps, best first. Only apps with points are listed, so it can be shorter than n. */
    static List<String> front(Collection<String> apps, final Map<String, Double> scores, Collection<String> before, int n) {
        final Map<String, Double> own = new HashMap<>();
        for (String a : apps) {
            Double s = scores.get(a);
            if (s != null && s > 0) own.put(a, before.contains(a) ? s * STAY : s);
        }
        List<String> out = new ArrayList<>(own.keySet());
        Collections.sort(out, new Comparator<String>() {
            @Override
            public int compare(String a, String b) {
                int c = Double.compare(own.get(b), own.get(a));
                return c != 0 ? c : a.compareTo(b);
            }
        });
        return new ArrayList<>(out.subList(0, Math.min(n, out.size())));
    }
}
