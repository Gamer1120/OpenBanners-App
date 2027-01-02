# OpenBanners app v0.2 — website → app checklist

Website inventory: Gamer1120/OpenBanners `origin/main` (ae81c2c, 2026-12-09): every route in `src/App.jsx`, navigation in
`AppNav.jsx`/`TopMenu.jsx`, the components under `src/components` and their API calls. Every row says done / partial / not, and why.

Legend: ✅ done · 🟡 partial (what's missing) · ⏳ not done (reason) · — not applicable in a native app

All screens are native Compose (Material 3); no WebView anywhere. Custom Tabs are only used for the Bannergress sign-in
and for pages of other sites (Bannergress, Google Maps, GitHub).

## Navigation, look, language
| Website | App | Status |
|---|---|---|
| Nav: Banners / Search / Map / Lists + ⋮ menu | Bottom bar (phone) / navigation rail (unfolded Fold, tablet): Banners · Map · Search · Lists · You | ✅ |
| Dark/light theme (System/Light/Dark) | Same three choices + dynamic colour (Android 12+) | ✅ |
| Responsive layout | List + detail side by side when unfolded (Banners, Search, Lists, places, agents, Map, Banner Together), with a divider you can drag to any ratio (it stays where you let go, each pane at least 15 %; kept per Browse / Map / Banner Together across banners and app restarts): left edge = banner full screen, right edge = list full width, Back restores the split; map side panel | ✅ |
| Translations (15 languages, `src/i18n/locales`) | The website's locale files are bundled and used with the same English keys (`t()`/`tn()`, CLDR plural forms); the 62 app-only texts + 3 plurals are translated into all 15 languages (`assets/i18n-app`, `tools/i18n_app_translations.py`); approved translation-editor overrides are fetched like on the site | ✅ (app-only texts were machine-translated by Ember, not reviewed by native speakers) |
| Language setting (Automatic (browser) + 15) | Automatic (phone language) + 15, synced with settings sync | ✅ |
| First-visit intro | "New to OpenBanners?" card on Banners | ✅ |
| PWA offline | Room cache of every banner list/detail seen, Coil disk cache, map tile cache | ✅ |
| Install web app / In-app-browser warning | — | — (native app) |
| Not-found page, error boundary | Unknown openbanners.org paths aren't claimed by the app (they stay in the browser); errors show inline with Try again | ✅ |

## Browse
| Website | App | Status |
|---|---|---|
| `/` start page: near you, all countries, your country / province / city, more near you | Banners tab: All countries + your country / province / city tiles on top, Recently viewed (app extra), then banners near you, closest first, loading as you scroll | ✅ |
| `/near` with filters (missions, km, status) | Same list with the filter sheet | ✅ |
| `/browse`, `/browse/:placeId` (PlaceCloud, regions/cities, sort, filters) | Place screen: sub-places, sort (incl. missions per km), filters, Online only | ✅ |
| Wall / List view toggle | Wall only (decided 2026-12-13: the List view was dropped in the app); offline banners are opt-in in the filters | — (by choice) |
| `/agent/:agentName` | Agent screen (banners by an agent), linked from banner pages | ✅ |
| "Fetched x of y" counter, "Show all N countries" | "N banners in M countries" summary, place chips folded to 5 rows with Show all / Show fewer and a filter field, like the website's PlaceCloud | ✅ |

## Search
| Website | App | Status |
|---|---|---|
| `/search/:query` banners + places, search as you type | Search tab like the website's search page: Places on top (same `/places` query, `limit=100`, same ranking: name starts with the query, then a word, then inside a name; your last city's country, cities, banner count), all of them as chips with flag/city icon, short name and count, then Banners (paged, sort, filters); searches from 2 characters, 300 ms after the last key; Keep typing… / Searching… / Loading places... / No matching places found. / retry, old results stay while the next query loads; accent-insensitive ranking, same-named places get their kind (The Hague (City) / (Municipality)), "Did you mean X?" for a finished search without a good place (typo match on Bannergress places, else OSM Nominatim: 1 req/s, cached, never while typing, the Bannergress place containing the answer); nothing found at all: one message, no sort/filters | ✅ (app: no Wall/List switch; recent searches also drop a shorter prefix of the newer one) |
| Recent searches | Kept on device, clearable; added on Search, after 1.5 s without typing and when a result is opened, like the website | ✅ |

## Map (`/map`)
| Website | App | Status |
|---|---|---|
| Discovery map: banners in view, closest first, banner rows | osmdroid map (the 100 closest banners in view; zoomed out past a country, website MIN_LOAD_TILE_LEVEL 6, the 100 with the most missions and "Only the biggest banners – zoom in to see all" instead of an empty map) with the website's status dots (To do / Done / other colours) and count clusters that zoom in until they split, or list their banners ("N banners here" + "Show all in view") when no zoom can split them (website openCluster); draggable sheet / side panel; cards show length, missions and ~walk time (4.5 km/h) | ✅ |
| My location | Location FAB + the website's light-blue dot (.mv-me: white border, soft halo, no accuracy circle, under the banner dots) | ✅ |
| Map layers (Dark, OpenStreetMap, Streets, Satellite) | Map layers menu with the same four layers (+ Automatic) | ✅ |
| Map filters (missions, km, online) | One Filters button in the map's bottom-right corner (tune icon, 48 dp, badge with how many are on; website FilterButton), opening the filter sheet with status, distance and missions; above it location, layers and share, always above the banner sheet's current top edge (side by side when the map is too short to stack them) | ✅ |
| Route preview of the selected banner | Rainbow route (one colour per mission, dark casing, grey connectors), numbered starts and finish flag | ✅ |
| Selected banner's card (website RowCard: highlighted, "Details" in its bottom-right corner) | Shown once: its own row in the list is highlighted with "Banner page" at its bottom-right; a tapped dot scrolls that row to the top, under the sheet's peek (no separate copy above the list). Windows with little height (phone landscape, map beside a banner): slimmer handle, one-line header and a compact row with "Banner page" at the end of its stats line, so about half of the map stays visible | ✅ |

## Banner page (`/banner/:id`)
| Website | App | Status |
|---|---|---|
| Picture, title, place, author (→ agent page) | ✅ | ✅ |
| Phone layout: Overview · Missions · Map tabs | Same three tabs; Overview in the website's order (about, notices, lists, notes, Navigate / Overlay / Share tiles, six key numbers, details list, View on Bannergress); Missions with summary, passphrases and mission rows (picture with rainbow number, distance · time · waypoints, Ingress and maps buttons); Map tab with the interactive route map | ✅ |
| Key numbers incl. start to finish, last checked, missions/km | ✅ | ✅ |
| Warnings (offline missions, event, planned offline, Bannergress warning) | ✅ | ✅ |
| Route map, missions with waypoints, Open in Ingress, Navigate to start | Rainbow route, stacked same-portal starts, start clusters (website startMarkers.js port + its tests), waypoints from zoom 15; tapping a start shows the mission (Navigate, Open in Ingress), tapping a waypoint or the finish shows the portal (Navigate, Open in maps app) | ✅ |
| Art viewer (enlarge artwork, mission numbers) | Full-screen zoomable art viewer | ✅ |
| Share, copy link, View on Bannergress, open on openbanners.org | Share sheet + menu | ✅ |
| To do / Done / Hide | Website-style buttons (tinted in dark, outlined pills in light; signed in) | ✅ (signed in; not exercised live, see below) |
| Personal note | Note card | ✅ (same) |
| Start with Overlay / from mission N | Always shown; without the Overlay app it opens the website's download dialog (Play / F-Droid / GitHub) | ✅ |
| Mark done from a link (`?markDone=1`) and "Ask after I mark a banner done" | ✅ | ✅ |
| Walk mode (`/banner/:id/walk`) | Banner page ⋮ menu → Walk mode (always), and the start tile instead of "Start with Overlay" when the Overlay isn't installed (UX audit 2027-01-02, replaces the 2026-12-13 removal); also `/banner/:id/walk` links: native walk mode: big button opens each mission in Ingress and copies its passphrase, progress, Navigate when far away | ✅ |
| BannerGuider (`/bannerguider/:id`, `/bannerguiderwithoutlocation/:id`) | Native guider with and without location, `currentMission` from links | ✅ |
| BannerGuider debug page (`/bannerguider/:id/debug`) | — | ⏳ developer-only page, not ported |
| Reroute this banner | Banner menu → Rerouter with this banner as the portal pool | ✅ |

## Passphrases
| Website | App | Status |
|---|---|---|
| Known answers per waypoint (source, in review) | ✅ (no sign-in needed) | ✅ |
| Suggest a different answer, withdraw own answer (per-answer right/wrong votes removed 2026-12-23, as on the website) | ✅ (signed in) | ✅ (not exercised live) |
| Whole-banner verification: 🥉 bronze / 🥈 silver / 🥇 gold badge from the server's `confirmations.level` and "What do the medals mean?" on the passphrase card and in the after-Done popup | ✅ | ✅ |
| After Done: "Were these passphrases correct?" (Yes confirms the answer set, Undo; No opens the waypoints to suggest another), or the mission-number question when no answers are known | ✅ (signed in) | ✅ (not exercised live) |
| Verified author: "Verify these answers as the author" (gold) + Undo | ✅ (signed in) | ✅ (not exercised live) |
| "All are the mission number" bulk fill + undo, "Fill in the rest" | ✅ | ✅ (not exercised live) |
| Author tools: publish / don't publish / never allow passphrases, pending-answers notice | Banner page + You tab notice + Settings | ✅ (not exercised live) |

## Lists (`/lists`)
| Website | App | Status |
|---|---|---|
| To do / Done / Hidden / Yours | Tabs (signed in) | ✅ |
| Sort, status filter, Wall/List | ✅ | ✅ |
| Search this list | Sent to Bannergress with the list, like the website, so it covers the whole list (it used to filter only the loaded page) | ✅ |
| Banner Together (`/lists/together`, `/lists/together/:place`, `…/live/:room`, old `/together/…`) | Lists → Together and You tab: place search, live rooms (create / join / rejoin, share lists, share while offline, group comparison presets + custom alternatives, matching banners with sort and offline filter), snapshot invite links (guest view, copy result link). Same invite format, HKDF + AES-GCM crypto, signalling API and WebRTC data-channel messages as the site (`io.getstream:stream-webrtc-android`) | 🟡 no mission/km result filters; "your places" shown as "your live rooms"; live rooms with real other people not tested (unit tests + Node interop vectors + a local two-peer mesh test only) |

## Tools
| Website | App | Status |
|---|---|---|
| Mission Day planner (`/planner`, `/planner/:id`) | Native start page (your plans, active Mission Days, banner search), plan screen (add banners/missions, drag order, reverse, mark done, map, edit/read-only links, delete) | ✅ (plan create/edit/delete not exercised live: no test writes) |
| Banner Rerouter (`/rerouter`) | Native port of the website's rerouter (UMM import/export via the document picker, banner as portal pool, start/end/required/excluded portals, distance windows, loop/path, parallel search with progress and cancel, saved workspace). JUnit parity tests require the same routes as the website's JS on real banners | ✅ |
| Translation editor (`/translate`) | Native editor (search, plural forms, suggest) | ✅ (suggest not exercised live) |
| Privacy (`/privacy`) | Native page, wording adapted to the app's storage | ✅ |
| Settings: sync between devices, download my data, Overlay backup (view/delete/block), passphrase settings, map layer | Settings screen | ✅ (writes not exercised live) |
| Overlay connect (`/overlay/connect`) | Native consent screen for the Overlay's settings-backup request | ✅ (not exercised live) |
| Download Overlay dialog, Join on Telegram | You tab (Play Store / GitHub), Telegram join dialog | ✅ |
| Install web app | — | — |

## Account
| Website | App | Status |
|---|---|---|
| Sign in with Bannergress (Keycloak, client `openbanners`, PKCE) | Same client in a Custom Tab; redirect `https://openbanners.org/app/signin` caught by the verified App Link | ✅ (no real sign-in was done in testing) |
| Agent name, Verify your agent name link, Sign out | ✅ | ✅ |

## Deep links
All openbanners.org paths the app has natively open in it (`data/AppLinks.kt`, `android:autoVerify` filter for openbanners.org and
www.openbanners.org; assetlinks.json is published for the test key): `/`, `/browse[/…]`, `/agent/…`, `/search[/…]`, `/near`, `/map`, `/lists`, `/lists/together…`, `/together/…`, `/banner/…` (+ `/walk`, `?markDone=1`), `/bannerguider/…`, `/bannerguiderwithoutlocation/…`, `/planner[/…]`, `/rerouter`, `/translate`, `/privacy`, `/overlay/connect`; bannergress.com banner links shared to the app too.
Opt-in, like OpenBanners Overlay: Settings → Links → "Open Bannergress links on OpenBanners" (off by default) enables
`BannergressLinkActivity` for `https://(www.)bannergress.com/banner/…` (no autoVerify; Android 12+ needs the user's OK
under "Open by default", the settings card leads there and shows the status). Links from other apps open the banner in
the app; links tapped in a browser stay on Bannergress.

## What is not exercised live (by rule: no test writes on Michael's account or real Bannergress data)
To do/Done/Hide, notes, passphrase confirmations/suggestions/bulk fill/author choices, settings sync writes, data download,
Overlay backup delete/block, planner create/edit/delete, translation suggestions, Banner Together live rooms with other
people. These follow the website's request code and are covered by JVM unit tests against MockWebServer (and, for
Banner Together, crypto/invite vectors produced by the website's own JS in Node plus a local two-peer mesh test).

## Side-by-side check (2026-12-13)
The app on the emulator next to openbanners.org (phone viewport): Banners home, All countries, a city place page, search,
banner page (all three tabs), map, lists, You, settings, planner, rerouter, Banner Together, in light and dark mode.
Gaps found and fixed in that pass: All countries listed no banners; place chips; missions per km on cards; banner page
tabs and order; mission rows; map filter chips and walk time; status bar icons stayed dark in dark mode; an ANR when
opening a 48-mission banner (osmdroid zoomToBoundingBox on a 0×0 map). A map that showed a grey grid with no tiles
or markers (first seen after ~40 idle minutes) was found and fixed on 2026-12-13: osmdroid's onDetach ran when the
screen's lifecycle owner changed while the map stayed on screen. Same day: tapping the tab you're in now goes back to
its first screen (it used to bring the same banner page back), banner pages highlight the tab they came from, and map
clusters are recomputed once the map has a size.

## How v0.2 was checked (2026-12-09)
- 141 JVM unit tests (`:app:testDebugUnitTest`), all passing: API parsing and client (MockWebServer), passphrases, walk mode,
  BannerGuider, planner, v0.2 features, rerouter parity with the website's JS on real banners, Banner Together crypto /
  invites / signalling / local peer mesh against vectors from the website's code.
- Install as update: v0.1 (versionCode 1) installed in the emulator, then v0.2 (versionCode 2) installed over it with
  `adb install -r` (same signing key, SHA-256 42:ED:88:…:CA:27).
- Headless emulator (AVD ob36, Android 16, 1.5 GB) with the release build, phone size and unfolded-Fold size
  (1968×2184, 356 dpi). Screens in `dist/screens/v2-*.png` (v0.1 screens moved to `dist/screens/v0.1/`). Opened: Banners,
  place, map (layers, filters), search, agent page, banner pages, walk mode, BannerGuider, planner, rerouter, Banner
  Together (launcher + place room), lists, You, settings, translation editor, privacy, Dutch UI, light theme; on the Fold
  size: map with side panel, banner page, rerouter, Banner Together with the navigation rail.
- Logcat of the first pass: no crash of the app (the only fatal exceptions were 3 from the uiautomator test tool). The
  second, slower pass was cut short by the memory watchdog (emulator stopped when the laptop had < 2 GB free); all its
  screens showed the app running, but its logcat was lost with the emulator.
- After the emulator check two small changes went in (not seen in the emulator): banners-by-agent without sign-in now
  says "Authenticate with Bannergress first." instead of "sign-in expired" (Bannergress needs a token for author
  queries; new unit test), and dates follow the in-app language instead of the phone's (default locale of the date formatters).
- Known left: the slow emulator showed "System UI isn't responding" (emulator, not the app); live writes and live
  Banner Together rooms are untested (see above); the BannerGuider debug page isn't ported.
