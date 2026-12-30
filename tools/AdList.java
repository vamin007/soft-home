package dev.softhome;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.TreeSet;

/** Makes assets/ads.bin from a hosts file: java dev.softhome.AdList hosts.txt ads.bin */
public class AdList {
    public static void main(String[] a) throws Exception {
        TreeSet<String> hosts = new TreeSet<>();
        for (String l : Files.readAllLines(Paths.get(a[0]))) {
            String[] part = l.replaceFirst("#.*", "").trim().split("\\s+");
            if (part.length == 2 && part[0].equals("0.0.0.0") && part[1].matches("[A-Za-z0-9_.-]*[A-Za-z][A-Za-z0-9_.-]*") && part[1].indexOf('.') > 0) hosts.add(part[1]);
        }
        if (hosts.size() < 50000) throw new IllegalStateException("only " + hosts.size() + " names, so this isn't the right file");
        byte[] out = Blocker.pack(hosts);
        Files.write(Paths.get(a[1]), out);
        System.out.println(hosts.size() + " names, " + out.length + " bytes");
    }
}
