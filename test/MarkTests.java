package dev.softhome;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Tests for what bookmarks are made of: addresses, links into apps, and answers from the web. */
final class MarkTests {
    private MarkTests() {
    }

    static void run() throws Exception {
        addresses();
        links();
        wikipedia();
        sites();
        saved();
    }

    private static void same(String what, Object is, Object should) {
        Tests.check(what + ": " + is, should == null ? is == null : should.equals(is));
    }

    private static void addresses() {
        same("a name alone", Links.address("espn"), "https://espn.com");
        same("a full name", Links.address(" ESPN.com "), "https://espn.com");
        same("other endings stay", Links.address("wikipedia.org"), "https://wikipedia.org");
        same("a page", Links.address("reddit.com/r/Movies"), "https://reddit.com/r/Movies");
        same("a name with a page", Links.address("espn/nba"), "https://espn.com/nba");
        same("a whole address", Links.address("http://Example.org/A?b=C"), "http://example.org/A?b=C");
        same("a server at home", Links.address("192.168.1.10:8096"), "http://192.168.1.10:8096");
        same("nothing", Links.address("  "), null);
        same("not an address", Links.address("what is this"), null);
        same("dots only", Links.address(".."), null);
        same("no other kinds", Links.address("javascript:alert(1)"), null);
        same("nor files", Links.address("file:///data"), null);
        same("shown short", Links.shown("https://www.reddit.com/r/movies/"), "reddit.com/r/movies");
        same("shown short", Links.shown("http://192.168.1.10:8096"), "192.168.1.10:8096");
        same("host", Links.host("https://www.espn.com/nba?x=1"), "espn.com");
        same("found in shared text", Links.inText("Look at this https://a.example/b?c=d, nice"), "https://a.example/b?c=d");
        same("found at the end", Links.inText("Title\nhttps://a.example/b."), "https://a.example/b");
        same("nothing to find", Links.inText("no link here"), null);
        same("guesses", Links.guesses("you").get(0), "youtube.com");
        same("no guess for nothing", Links.guesses("").size(), 0);
        same("no guess for what is typed in full", Links.guesses("youtube.com").size(), 0);
    }

    private static App app(String pkg, boolean searchable) {
        App a = new App();
        a.pkg = pkg;
        a.label = pkg;
        a.searchable = searchable;
        return a;
    }

    private static Mark movie(String label, String link) {
        Mark m = new Mark();
        m.movie = true;
        m.label = label;
        m.link = link;
        return m;
    }

    private static void links() {
        App netflix = app("com.netflix.ninja", false), hbo = app("com.hbo.hbonow", true), peacock = app("com.peacock.peacockfiretv", false);
        App youtube = app("com.amazon.firetv.youtube", false);
        same("a known page is opened", Links.how(netflix, movie("Shrek", "https://www.netflix.com/title/60020686")), Links.PAGE);
        same("else the app is searched", Links.how(hbo, movie("Dune", "")), Links.SEARCH);
        same("YouTube takes no searches", Links.how(youtube, movie("Dune", "")), Links.OPEN);
        same("or just opened", Links.how(peacock, movie("Shrek", "")), Links.OPEN);
        same("Netflix pages", Links.page("com.netflix.ninja", "P1874", "60020686"), "https://www.netflix.com/title/60020686");
        same("what to ask Wikidata for Netflix", Links.properties("com.netflix.ninja"), Arrays.asList("P1874"));
        same("and Hulu", Links.properties("com.hulu.plus").size(), 2);
        same("nothing for others", Links.properties("com.peacock.peacockfiretv").size(), 0);
        same("numbers that aren't one", Links.page("com.netflix.ninja", "P1874", "../x y"), "");
        same("browsers aren't for movies", Links.watchable(app("com.android.chrome", false)), false);
        same("nor the Appstore", Links.watchable(app("com.amazon.venezia", false)), false);
        same("Netflix is", Links.watchable(netflix), true);
    }

    private static Mark called(String name, String about) {
        Mark m = new Mark();
        m.label = name;
        m.about = about;
        return m;
    }

    private static void shows() throws Exception {
        for (String about : new String[]{"American television series (2016–2025)", "British TV series or programme", "American sitcom", "2024 Indian web series", "American TV show"}) {
            same("a show: " + about, Maze.show(called("x", about)), true);
        }
        for (String about : new String[]{"2008 film by Christopher Nolan", "2007 television film", "Film series", "", "1931 film"}) {
            same("not a show: " + about, Maze.show(called("x", about)), false);
        }
        same("asks by name", Maze.search("Q&A"), "https://api.tvmaze.com/search/shows?q=Q%26A");
        String all = "[";
        for (String[] s : new String[][]{{"The Office Movers", "2020-01-01", "m"}, {"The Office", "2001-07-09", "uk"}, {"The Office", "2005-03-24", "us"}, {"The Office", "null", "x"}}) {
            all += (all.length() > 1 ? "," : "") + "{\"score\":1,\"show\":{\"name\":\"" + s[0] + "\",\"premiered\":" + (s[1].equals("null") ? "null" : "\"" + s[1] + "\"")
                    + ",\"image\":" + (s[2].equals("x") ? "null" : "{\"medium\":\"https://static.tvmaze.com/" + s[2] + "\",\"original\":\"https://static.tvmaze.com/" + s[2] + "2\"}") + "}}";
        }
        all += "]";
        same("the year tells shows with one name apart", Maze.posters(all, called("The Office", "American television sitcom (2005–2013)"))[1], "https://static.tvmaze.com/us2");
        same("and the other one", Maze.posters(all, called("The Office", "British sitcom (2001–2003)"))[0], "https://static.tvmaze.com/uk");
        same("without a year it is the best known", Maze.posters(all, called("Office", "TV series"))[0], "https://static.tvmaze.com/uk");
        same("nothing by that name", Maze.posters(all, called("Office Space", "TV series")), null);
        same("no posters from elsewhere", Maze.posters(all.replace("https://static.tvmaze.com/", "http://a.example/"), called("The Office", "TV series")), null);
        same("no shows at all", Maze.posters("[]", called("x", "TV series")), null);
    }

    /** An answer with these titles, in this order. */
    private static List<Mark> titles(String... all) throws Exception {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < all.length; i++) s.append(i == 0 ? "" : ",").append("{\"index\":").append(i + 1).append(",\"title\":\"").append(all[i]).append("\"}");
        return Wiki.found("{\"query\":{\"pages\":[" + s + "]}}");
    }

    private static void picks(String typed, List<Mark> from, boolean exactly, String... want) {
        StringBuilder got = new StringBuilder(), wanted = new StringBuilder();
        for (Mark m : Wiki.pick(from, typed, exactly)) got.append(m.id.substring(6)).append(" / ");
        for (String w : want) wanted.append(w).append(" / ");
        same("typing " + typed, got.toString(), wanted.toString());
    }

    /** What Wikipedia really answers, cut short. It also finds other names, so The Simpsons are among "up". */
    private static void picks() throws Exception {
        List<Mark> it = titles("It's a Wonderful Life", "Eetha", "Percy Jackson and the Olympians (TV series)", "Itllu Arjuna", "Black Doves", "It's Always Sunny in Philadelphia",
                "Ted Lasso", "It (2017 film)", "It – Welcome to Derry", "It Follows", "Wreck-It Ralph");
        picks("it", it, true, "It (2017 film)", "It's a Wonderful Life", "Itllu Arjuna", "It's Always Sunny in Philadelphia", "It – Welcome to Derry", "It Follows");
        picks("its", it, false, "It's a Wonderful Life", "It's Always Sunny in Philadelphia");
        picks("it f", it, false, "It Follows");
        picks("up", titles("The Simpsons", "Once Upon a Time in Hollywood", "Uptown Girls", "Up (2009 film)"), true, "Up (2009 film)", "Uptown Girls", "Once Upon a Time in Hollywood");
        List<Mark> office = titles("The Avengers (2012 film)", "The Office (American TV series)", "Office Space", "The Office (British TV series)", "The Officer's Swordknot");
        picks("the office", office, true, "The Office (American TV series)", "The Office (British TV series)", "Office Space", "The Officer's Swordknot", "The Avengers (2012 film)");
        picks("office", office, false, "The Office (American TV series)", "The Office (British TV series)", "Office Space", "The Officer's Swordknot");
        picks("the", titles("Up (2009 film)", "The Bear", "Theory (film)", "Into the Wild (film)"), true, "The Bear", "Theory (film)", "Into the Wild (film)");
        picks("oceans ele", titles("Melrose Place (2009 TV series)", "Ocean's Eleven", "Ocean's 11"), true, "Ocean's Eleven", "Melrose Place (2009 TV series)", "Ocean's 11");
        picks("fast and furious", titles("Furious 7", "The Fast and the Furious (2001 film)", "Fast & Furious 6"), true, "The Fast and the Furious (2001 film)", "Fast & Furious 6", "Furious 7");
        picks("a new hope", titles("Star Wars (film)", "The Croods: A New Age"), true, "Star Wars (film)", "The Croods: A New Age");
        picks("a new hope", titles("Star Wars (film)", "The Croods: A New Age"), false);
        picks("amelie", titles("Amélie"), true, "Amélie");
        picks("list", titles("List of Star Wars films", "Schindler's List"), true, "Schindler's List");
        List<Mark> dune = titles("Dune (2021 film)", "Dune (1984 film)");
        dune.get(0).about = "2021 film by Denis Villeneuve";
        dune.get(1).about = "1984 film by David Lynch";
        picks("dune 1984", dune, true, "Dune (1984 film)", "Dune (2021 film)");
        List<Mark> many = new ArrayList<>();
        for (int i = 0; i < 9; i++) many.addAll(titles("Star " + i));
        same("no more than fit", Wiki.pick(many, "st", true).size(), Wiki.SHOWN);
    }

    private static void wikipedia() throws Exception {
        String ask = Wiki.search("dark kni", true);
        Tests.check("asks for titles with these words: " + ask, ask.startsWith("https://en.wikipedia.org/w/api.php?")
                && ask.contains("intitle%3Adark+intitle%3Akni*") && ask.contains("Infobox+film"));
        same("nothing to ask", Wiki.search(" ' ", true), null);
        same("signs are left out", Wiki.search("spider-man: no", true).contains("intitle%3Aspider+intitle%3Aman+intitle%3Ano*"), true);

        String answer = "{\"query\":{\"pages\":["
                + "{\"index\":3,\"title\":\"The Dark Knight Rises\",\"description\":\"2012 film by Christopher Nolan\"},"
                + "{\"index\":1,\"title\":\"The Dark Knight\",\"description\":\"2008 film by Christopher Nolan\","
                + "\"thumbnail\":{\"source\":\"https://upload.wikimedia.org/a.jpg\",\"width\":259,\"height\":383},\"pageprops\":{\"wikibase_item\":\"Q163872\"}},"
                + "{\"index\":2,\"title\":\"Moana (2016 film)\"},"
                + "{\"index\":4,\"title\":\"M (1931 film)\",\"thumbnail\":{\"source\":\"http://elsewhere.example/a.jpg\"}},"
                + "{\"index\":5,\"title\":\"Fargo (TV series)\"},{\"index\":6,\"title\":\"(500) Days of Summer\"}]}}";
        same("it can do without the ranking", Wiki.search("a", true).replace("&gsrqiprofile=popular_inclinks_pv", ""), Wiki.search("a", false));
        List<Mark> found = Wiki.found(answer);
        same("all of them", found.size(), 6);
        Mark first = found.get(0);
        same("best first", first.label, "The Dark Knight");
        same("what it is", first.about, "2008 film by Christopher Nolan");
        same("its poster", first.picture, "https://upload.wikimedia.org/a.jpg");
        same("its number", first.entry, "Q163872");
        same("it is a movie", first.movie, true);
        same("a name without the note", found.get(1).label, "Moana");
        same("pictures from Wikipedia only", found.get(3).picture, "");
        same("shows too", found.get(4).label, "Fargo");
        same("but not names that start that way", found.get(5).label, "(500) Days of Summer");
        same("no results", Wiki.found("{\"batchcomplete\":true}").size(), 0);
        for (String[] wrong : new String[][]{{"cirrussearch-too-busy-error", "Busy"}, {"ratelimited", "Busy"}, {"badvalue", "Refused"}}) {
            String got = "", said = "{\"error\":{\"code\":\"" + wrong[0] + "\"}}";
            for (int i = 0; i < 2; i++) {
                try {
                    if (i == 0) Wiki.found(said);
                    else Wiki.value(said);
                } catch (Net.Busy | Net.Refused e) {
                    got += e.getClass().getSimpleName();
                }
            }
            same(wrong[0] + " is not an empty answer", got, wrong[1] + wrong[1]);
        }
        picks();

        shows();

        String claim = Wiki.claim("Q163872", "P1874");
        same("asks for one number", claim, "https://www.wikidata.org/w/api.php?action=wbgetclaims&entity=Q163872&property=P1874&format=json&formatversion=2");
        same("reads it", Wiki.value("{\"claims\":{\"P1874\":[{\"mainsnak\":{\"datavalue\":{\"value\":\"70079583\"}},\"rank\":\"normal\"}]}}"), "70079583");
        same("the preferred one", Wiki.value("{\"claims\":{\"P1\":[{\"mainsnak\":{\"datavalue\":{\"value\":\"a\"}},\"rank\":\"deprecated\"},"
                + "{\"mainsnak\":{\"datavalue\":{\"value\":\"b\"}},\"rank\":\"normal\"},{\"mainsnak\":{\"datavalue\":{\"value\":\"c\"}},\"rank\":\"preferred\"}]}}"), "c");
        same("none", Wiki.value("{\"claims\":{}}"), "");
        same("unknown", Wiki.value("{\"claims\":{\"P1\":[{\"mainsnak\":{\"snaktype\":\"somevalue\"},\"rank\":\"normal\"}]}}"), "");
    }

    private static void sites() {
        String page = "<!doctype html><html><head><meta charset=utf-8><title>\n ESPN - Serving Sports Fans. Anytime. </title>"
                + "<link rel=\"shortcut icon\" href=\"/favicon.ico\"><link rel='icon' sizes='192x192' type='image/png' href='https://a.espncdn.com/192.png'>"
                + "<link href=\"/apple.png\" rel=\"apple-touch-icon\" sizes=\"180x180\"><link rel=icon type=image/svg+xml href=/a.svg></head>";
        same("the part of the title that is the name", Site.name(page, "https://espn.example"), "ESPN");
        same("well-known names are known", Site.name("", "https://nytimes.com"), "The New York Times");
        same("capitals from the title", Site.name("<title>TheAthletic.com - Sports news, stories, scores and more</title>", "https://theathletic.com"), "TheAthletic.com");
        same("the size in a file's name counts", Site.icons("<link rel=apple-touch-icon href=/i-57x57.png><link rel=apple-touch-icon href=/i-152x152.png>", "https://a.example/").get(0), "https://a.example/i-152x152.png");
        List<String> icons = Site.icons(page, "https://www.espn.com/index");
        same("the touch icon first", icons.get(0), "https://www.espn.com/apple.png");
        same("then the biggest", icons.get(1), "https://a.espncdn.com/192.png");
        same("the small one last", icons.get(icons.size() - 1), "https://www.espn.com/favicon.ico");
        Tests.check("no drawings, which can't be read", !icons.toString().contains(".svg"));

        same("the name a site gives itself", Site.name("<meta property=\"og:site_name\" content=\"The Daily Planet\"><title>Breaking News</title>", "https://dailyplanet.example"), "The Daily Planet");
        same("either way round", Site.name("<meta content='Vimeo' property='og:site_name'>", "https://vimeo.example"), "Vimeo");
        same("signs", Site.name("<title>Tom &amp; Jerry&#39;s | tomandjerry.com</title>", "https://tomandjerry.com"), "Tom & Jerry's");
        same("a long title falls back on the address", Site.name("<title>Watch thousands of movies and shows online for free today</title>", "https://movies.example"), "movies.example");
        same("a page inside a site is named after the page", Site.name("<meta property=og:site_name content=IMDb><title>The Dark Knight (2008) - IMDb</title>", "https://www.imdb.com/title/tt0468569/"), "The Dark Knight (2008)");
        same("unless only the site is named", Site.name("<title>Reddit - The heart of the internet, and of everything on it</title>", "https://www.reddit.com/r/movies"), "Reddit");
        same("no title", Site.name("<html>", "https://example.org"), "example.org");
        same("guessed when nothing is said", Site.icons("<html>", "https://example.org/a/b").get(0), "https://example.org/apple-touch-icon.png");
        same("next to the page", Site.icons("<link rel=\"apple-touch-icon\" href=\"i/t.png\">", "https://example.org/a/b").get(0), "https://example.org/a/i/t.png");
        same("another host", Site.icons("<link rel=\"apple-touch-icon\" href=\"//cdn.example/t.png\">", "https://example.org/").get(0), "https://cdn.example/t.png");
        same("pictures in the page are skipped", Site.icons("<link rel=icon href=\"data:image/png;base64,AAAA\">", "https://example.org/").get(0), "https://example.org/apple-touch-icon.png");
    }

    private static void saved() {
        Mark m = movie("Tom \"&\" Jerry", "https://a.example/?b=1");
        m.id = "mark1";
        m.about = "1992 film";
        m.pkg = "com.netflix.ninja";
        m.picture = "https://upload.wikimedia.org/a.jpg";
        m.entry = "Q1";
        m.code = 3;
        m.todo = true;
        List<Mark> back = Mark.read(Mark.text(new ArrayList<>(Arrays.asList(m, Mark.incognito()))));
        same("both come back", back.size(), 2);
        Mark b = back.get(0);
        same("just as they were", Arrays.asList(b.id, b.movie, b.label, b.about, b.pkg, b.link, b.picture, b.entry, b.code, b.todo),
                Arrays.asList(m.id, m.movie, m.label, m.about, m.pkg, m.link, m.picture, m.entry, m.code, m.todo));
        same("Incognito is still Incognito", back.get(1).secret(), true);
        same("a broken file is no bookmarks", Mark.read("oops").size(), 0);
        same("and one broken entry doesn't take the rest along", Mark.read("[{\"x\":1},7,{\"id\":\"a\",\"label\":\"A\"}]").size(), 1);
    }
}
