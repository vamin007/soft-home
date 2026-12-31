# Soft Home

A home screen for older Fire TV Sticks. It was made for a Fire TV Stick (2nd gen, model AFTT, Fire OS 5, Android 5.1, 0.9 GB of memory), where Amazon's own home screen can't be replaced, only covered.

- The front row holds the four apps you use most and reorders itself. Next to them is the way onto the web.
- The app you're on fills the background with its own artwork, which fades out towards its name.
- Hold OK (or press Menu) on an app to add it to Live TV, hide it or see its details.
- Bookmarks has two rows: movies and shows, which open in the app you watch them in, and websites, which open in Soft Home's own browser. The first website is a private (Incognito) tab in Chrome.
- The browser has a cursor you steer with the arrows. Push it up past the top of a page and the search bar comes. It blocks ads and pop-ups, goes back with Back and closes the tab with the options button (☰).

## Build and install

    ./build.sh                      # runs the tests, writes build/SoftHome.apk
    ./install.sh 192.168.1.23       # shows the TV's name and asks before it changes anything

You need macOS or Linux with a JDK (17 or newer), adb, curl, zip and unzip. The first build downloads four files (84 MB) with `tools/get.sh`: the Android 5.1 classes, R8, aapt2 and apksig. There is no Android Studio or Gradle project.

The stick needs ADB debugging turned on (Settings, My Fire TV, Developer options). To go back to Amazon's home screen, remove the app: `adb -s 192.168.1.23:5555 uninstall dev.softhome`.

`build.sh` makes a signing key in `key/` the first time. Keep that folder private and keep a copy: without the same key, an update can't be installed over the app.

## How it works

### Catching the Home button (`HomeService`, `Watch`)

Fire OS always sends Home to Amazon's screen. Soft Home, in a way adapted from [FireFrame](https://github.com/dyascj/FireFrame), follows the system log, sees Amazon's screen being started, and covers it.

1. **Overlay.** A full-screen window goes up 20 to 110 ms after Fire OS starts its own screen. You see this at once and it takes key presses.
2. **Real screen.** Android makes every ordinary app wait five seconds after the Home button before it can open anything (`checkAppSwitchAllowedLocked`). Soft Home's own activity is queued for that moment. Then the overlay goes, without a visible change.

The same rule means an app picked right after pressing Home opens when those five seconds are over.

`Watch` reads the log lines and tells a Home press from a visit. On this firmware Settings, and Appstore searches, are pages inside Amazon's home screen. If someone chose to go there, Soft Home stays away until the next Home press.

### Staying alive

Fire OS 5 force-stops the app in front when Home is pressed and less than 70 MB of memory is free (`checkKillAppGoingIntoBg`, reason "mem pressure detected"). A force-stopped app loses its service and gets no start signal at the next boot, so the Home button went back to Amazon's screen. Apps that declare `com.amazon.metadata.CUSTOM_HOME` in their manifest are left out of that check. Soft Home declares it.

While another app is open, Soft Home drops every background except the one Home starts with. That alone frees little. The graphics driver keeps the memory of dropped pictures, 8 MB for each background seen, until it has something new to draw, and Soft Home draws nothing while it is covered. Android closes the drawing context of background apps when memory runs low, but doesn't ask a service that has to stay ready. So `HomeService.rest` asks for it itself (`WindowManagerGlobal.trimMemory`), four seconds after another app has come to the front, and not while something like the quick menu only covers a part of the screen. After looking at four apps, that is 19 MB instead of 83. The next Home press opens a new context, which takes about 0.06 s.

### Most used (`Rank`, `Store`)

Points come from Android's own usage history (`UsageStatsManager`), so the row is right from the first start.

| What | Points |
|---|---|
| A day with 10 minutes in an app | 1, and about 1 more for each doubling after that |
| Opening an app from Soft Home | 0.5 |
| Less than 3 minutes | 0 |
| Age | halves every 14 days |
| Already in the front row | counts for 15% more, so near ties don't swap back and forth |

The logarithm makes a daily habit beat one long film. Android keeps the same minutes in daily, weekly, monthly and yearly records, so each coarser record only adds what the finer ones don't cover. Android 5.1 also returns the end of older records as a length instead of a date, which `Rank.Span` corrects.

If fewer than four apps have points, the latest opened fill the row. Its last place is always the browser's. Tiles never move while someone is using the remote.

"Last opened" doesn't come from that history, because its times drift. The stick keeps no time while it has no power: it starts with an old time and gets the right one from the internet a little later. Android then takes the clock to have been changed and moves its whole history forward by the difference, so after a restart yesterday's apps seemed to have been opened minutes ago. All apps move by the same amount, so the ranking isn't affected. For the date, `Watch` sees each app come to the front, whoever opened it, and `Store.arrived` writes down the time itself.

Tests on the stick count as use. `adb shell am broadcast -a dev.softhome.FORGET --es pkg <package>` takes an app's points and date back, and `--ef keep <points>` leaves some. Only adb is allowed to send that. The log line "points" shows what every app has.

### Bookmarks (`Mark`, `Wiki`, `Maze`, `Site`, `Links`, `Web`)

Adding a movie or show asks for part of its name and for the app you watch it in. `Links` then decides how it opens:

| App | What happens |
|---|---|
| Netflix, Hulu, Disney+ | Opens its own page, if Wikidata knows its number in that app |
| HBO Max | Asks the app to search for its name. On Fire OS 5 the app itself no longer works: the server it signs in with answers every request with an error, and HBO Max now needs Fire OS 6 |
| Paramount+, YouTube | Opens the app. Both ignore searches from other apps |
| All others | Opens the app |

Names, descriptions and film posters come from Wikipedia, and posters of shows from [TVmaze](https://www.tvmaze.com), because Wikipedia mostly has their logos. Wikipedia lets an app without a contact address ask ten questions a minute, fewer than someone types letters. So one question fetches the 50 best known matches, and `Wiki.pick` narrows them down on the stick while you type. A new question is only sent when fewer than six fit, and never more than eight a minute.

A website is saved with the name and the largest icon from its page (`Site`). What can't be fetched is tried again at the next Home press. Chrome's Share can also send a page to the bookmarks (`ShareActivity`), but the arrows of a remote can't get into its share sheet, so that needs a mouse. In Soft Home's own browser, Bookmark in the bar does it.

An app is searched by naming its search screen. Most apps don't mark that screen as a default, and Android then finds nothing for a search that only names the app.

What leaves the stick: the letters typed on that page go to Wikipedia, a saved title is looked up on Wikidata (for its number in the streaming app) and, if it is a show, on TVmaze. A bookmarked website is visited for its name and icon. Words typed in the browser's address box go to DuckDuckGo, unless they are an address. Nothing else is sent, and nothing says who you are.

Chrome opens a private tab for another app only after its welcome screen has been answered once. Until then the Incognito tile opens that screen.

Chrome isn't made for a remote: its arrows only scroll. With `--enable-spatial-navigation` they jump from link to link, and OK opens one. Chrome reads such options from `/data/local/tmp/chrome-command-line`, but only while it is set as the debug app (`am set-debug-app --persistent com.android.chrome`). The Menu button opens Chrome's menu from any page, which is the way to a new tab. On Chrome's start page none of this helps: the arrows reach the buttons in the corners, but not the search box in the middle. That is why Soft Home's own browser has a tile on Home. In Chrome it helps to make `https://www.google.com` the homepage (Chrome's settings, Homepage): the house then leads to a page whose search box the arrows do reach, with Down twice.

### Browser (`BrowserActivity`, `Pointer`, `Blocker`)

| Button | What it does |
|---|---|
| Arrows | Steer the pointer. At an edge the page scrolls, and past the top of the page a bar comes: address and search, reload, bookmark, ads on or off, forget sites |
| OK | Clicks. Held down, it opens the bar from anywhere |
| Back | Leaves a full-screen video, else the previous page, else closes the tab |
| Options (☰) | Closes the tab at once, whatever the page tries. After the last tab, Soft Home is back |
| Rewind, forward | One screenful up or down. In a full-screen video, 10 seconds |
| Play | Plays or pauses the video. Right after a pop-up was blocked, it opens that instead |

**Why not Brave or DuckDuckGo.** This stick's own web engine is Chromium 108, while the newest Chrome for Android 5 is 95. Other browsers also don't let another app decide what Back and ☰ do. So this is Android's `WebView` with a different way to steer it, and adds under a megabyte.

**Pointer.** Console browsers map how far a stick is pushed to speed. An arrow key only knows down and up, so `Pointer` uses how long it is held: a tap moves 12 pixels, then the speed rises along a smooth curve from 240 to 1500 pixels a second within one second. Turning a corner keeps half of the build-up. OK sends a touch, movement sends mouse-hover events (so menus open), and pushing against an edge sends mouse-wheel events at the pointer, which also scrolls boxes inside a page.

**The bar.** Nobody guesses that OK can be held, but everybody looks for a search bar at the top. So it comes when the pointer is pushed past the top of the page: with a new press at the edge, or after 0.4 seconds of holding on (`Pointer.past`). While the page can still scroll up, it does that instead. The engine knows how far the page is. For a scrolling box on part of the page a small script asks, and if the page is too busy to answer, the bar comes after a quarter of a second anyway.

**Searching.** Words go to DuckDuckGo's page for browsers without JavaScript. On this stick its results are there 2.5 seconds after pressing Go, and those of the usual page after 8. Now and then the plain page wants a puzzle solved first; then the usual page takes its place.

**The TV's keyboard.** It has no Enter key, only a button that goes on to the next field, which in a search box does nothing anyone can see. So a script marks the search boxes of every page (`enterkeyhint`), and there that button searches. Back arrives as "go to the previous field", so the address field closes the keyboard then. And if it is asked for before the window has the focus, the keyboard never comes, so `type` waits for that.

**Ads.** `Blocker` knows 140,385 ad and tracker hosts from [StevenBlack/hosts](https://github.com/StevenBlack/hosts) and [EasyList](https://easylist.to/) (licences in `assets/ads-license.txt`). The first list has the big ad networks. The second has the throwaway names like `12ezo5v60.com` that streaming sites load their pop-ups from: only 1 in 50 of them was on the first. Each host is kept as 5 bytes of a hash in sorted order, 702 KB in all, and found by binary search in 18 steps. `shouldInterceptRequest` answers those requests with nothing, so they never leave the stick. The answer is empty rather than an error, because some pages look for failed ad requests and then ask to turn the ad blocker off. To renew the list: `java dev.softhome.AdList hosts.txt easylist.txt assets/ads.bin`.

**Pop-ups.** Streaming sites use new ad hosts every week, so a list isn't enough. A window that opens without a click is dropped. For one that opens after a click, an invisible web view finds out where it goes: the same website becomes a tab, anything else is blocked and offered on Play. For 1.5 seconds after that the page can't send itself to another website either (the "tab-under" trick).

A page can also turn itself into an ad after a click, and leave nothing for Back to return to. `Blocker.takeover` stops that: once a page has been clicked, it may only move to another website if the link under the pointer leads there (the engine's hit test knows that). What a followed link redirects to is fine, and so is a page that sends its visitor on before any click, because short links do that. A blocked jump is offered on Play, like a pop-up.

Links into other apps, downloads and message boxes are blocked, and the text of a message box is never shown, because in Soft Home's own style a fake warning would look real.

**Its own process.** The browser runs in `:web`. A page that crashes doesn't take the Home button with it, and when the last tab closes the process ends and all of its memory (50 to 145 MB, depending on the page) is free again. At most three tabs are kept.

Ads and trackers that aren't on the list still load. espn.com turns this browser away, as it does Chrome 95 and Amazon's Silk on this stick.

### Artwork (`Art`, `Pictures`)

App banners come in every shape and colour, so nothing is designed by hand, except the picture of the browser's own tile (`assets/web.jpg`):

- `Art` trims see-through edges, reads the colour at the rim and the strongest colour, and builds a tile and a 1920×1080 background from them. Movie posters get upright tiles, and hang in front of their own blurred colours as a background.
- Most banners are only 320×180, so logos are enlarged four times (`Art.enlarge`). Plain scaling makes that blurry, and sharpening alone makes it bumpy. So each pixel is first averaged along its edge, whose direction comes from a structure tensor of the small picture, and then the step across the edge is made about two pixels wide again. Corners, where the edges don't agree on a direction, are left alone. Also, the flat colour behind a logo is toned down so that it doesn't glare.
- The background blends the banner into its own colour (screen blend on dark, multiply on light), fades it towards the title and the rows, and dims the top until the clock has at least 4.5:1 contrast. A little noise stops banding.
- Finished pictures are kept as files. A tile takes about half a second to make and a background 6 to 18, so tiles go first, and whatever is on the page goes before what may be needed later. The first run takes a few minutes in the background. After that a background loads in about a quarter of a second.

### Drawing (`Ui`, `Pen`)

`Ui` is the whole screen: layout, focus, springs and fades. It knows nothing about Android and draws through the small `Pen` interface. `DroidPen` draws on the TV, `preview/Preview.java` draws the same screen to PNG files on a computer, and the tests press keys on it.

    java -cp <classes> dev.softhome.Preview <art folder> assets <out folder> dark "1500,save=home,R,130,save=mid"

## Measured on the stick (29 and 30 December 2026)

| | |
|---|---|
| Moving through tiles (version 4) | 126 of 126 frames at 60 fps |
| The same with 1920×1080 backgrounds (version 6) | 371 of 376 frames at 60 fps, the slowest 50 ms |
| Steering the browser's pointer over a long Wikipedia article | 231 of 252 frames at 60 fps, the slowest 133 ms |
| Scrolling that article with the pointer at the edge | 227 of 239 frames at 60 fps, the slowest 117 ms |
| Opening the browser for the first time | 3.6 s |
| Opening Incognito from its tile | 1.8 s |
| Memory with another app open | 19 to 24 MB (version 5: 27 MB, version 3.0: about 49 MB) |
| Home press to the first picture of Soft Home | about 0.75 s, of which 0.57 s is Fire OS |

## Files

| | |
|---|---|
| `src/` | the app, plain Java without libraries |
| `test/` | ranking, Home button, navigation, bookmarks, layout and artwork checks; many inputs are copied from the stick and from real answers |
| `preview/` | draws the screen on a computer |
| `tools/get.sh` | downloads what the build needs, and checks it |
| `tools/AdList.java` | turns a hosts file and a filter list into `assets/ads.bin` |
| `NOTICE.txt` | licences of FireFrame, the ad list and the two fonts |
