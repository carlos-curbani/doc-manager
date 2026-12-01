package br.com.curbanisoftware.docmanager;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

final class Markers {
    private static final String NAME = "[\\p{L}\\p{M}\\p{N}_.-]+";
    private static final Pattern HEADER = Pattern.compile(NAME);
    private static final Pattern MARKER = Pattern.compile("\\[(" + NAME + ")\\]");

    record Match(String text, String key, int start, int end) {}

    static boolean isName(String text) {
        return HEADER.matcher(text).matches();
    }

    static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    static List<Match> findIn(String text) {
        var matcher = MARKER.matcher(text);
        List<Match> matches = new ArrayList<>();
        while (matcher.find()) {
            matches.add(new Match(matcher.group(), key(matcher.group(1)), matcher.start(), matcher.end()));
        }
        return matches;
    }
}
