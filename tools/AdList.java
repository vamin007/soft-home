package dev.softhome;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Makes assets/ads.bin: java dev.softhome.AdList hosts.txt easylist.txt ads.bin
 *
 * hosts.txt is a hosts file. A filter list like EasyList has rules for single pictures and scripts too, but only
 * those for a whole server fit in here ("||ads.example.com^"). Servers it makes an exception for are left out,
 * because an exception can't be kept in a list of names, and without it a good page could break.
 */
public class AdList {
    private static final String HOST = "([a-z0-9-]+(?:\\.[a-z0-9-]+)+)";
    private static final Pattern RULE = Pattern.compile("\\|\\|" + HOST + "\\^(?:\\$(?:third-party|popup|document|all|,)+)?");
    private static final Pattern EXCEPTION = Pattern.compile("@@\\|\\|" + HOST + "[\\^/].*");

    public static void main(String[] a) throws Exception {
        TreeSet<String> hosts = new TreeSet<>();
        for (String l : Files.readAllLines(Paths.get(a[0]))) {
            String[] part = l.replaceFirst("#.*", "").trim().split("\\s+");
            if (part.length == 2 && part[0].equals("0.0.0.0") && part[1].matches("[A-Za-z0-9_.-]*[A-Za-z][A-Za-z0-9_.-]*") && part[1].indexOf('.') > 0) hosts.add(part[1]);
        }
        if (hosts.size() < 50000) throw new IllegalStateException("only " + hosts.size() + " names, so this isn't the right file");
        TreeSet<String> rules = rules(Files.readAllLines(Paths.get(a[1])));
        if (rules.size() < 30000) throw new IllegalStateException("only " + rules.size() + " rules, so this isn't the right file");
        rules.removeAll(hosts);
        System.out.println(hosts.size() + " names from the hosts file, " + rules.size() + " more from the filter list");
        hosts.addAll(rules);
        byte[] out = Blocker.pack(hosts);
        Files.write(Paths.get(a[2]), out);
        System.out.println(hosts.size() + " names, " + out.length + " bytes");
    }

    /** The servers a filter list blocks as a whole, without those it makes an exception for. */
    static TreeSet<String> rules(Iterable<String> lines) {
        TreeSet<String> block = new TreeSet<>(), allow = new TreeSet<>();
        for (String l : lines) {
            Matcher rule = RULE.matcher(l), exception = EXCEPTION.matcher(l);
            if (rule.matches()) block.add(rule.group(1));
            // an exception for a.b.com is also one to a rule for b.com
            else if (exception.matches()) for (String h = exception.group(1); h.indexOf('.') > 0; h = h.substring(h.indexOf('.') + 1)) allow.add(h);
        }
        block.removeAll(allow);
        return block;
    }
}
