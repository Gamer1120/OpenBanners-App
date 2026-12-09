# OpenBanners app v0.1 — website → app checklist

Website inventory taken from Gamer1120/OpenBanners `origin/main` (ae81c2c, 2026-12-09): routes in `src/App.jsx`,
navigation in `AppNav.jsx`/`TopMenu.jsx`, data calls in `bannergressSync.js`, `passphraseApi.js`, `bannerNotes.js`,
`listSortFilter.js`, `discoveryMapData.js`.

Legend: ✅ done · 🟡 partial · ⏳ not yet (reason) · 🌐 opens the website page in a Custom Tab

## Navigation and look
| Website | App | Status |
|---|---|---|
| Nav: Banners / Search / Map / Lists + ⋮ menu | Bottom bar (phone) / navigation rail (unfolded, tablet): Explore · Map · Search · Lists · You | ✅ |
| Dark/light theme | Material 3, dynamic colour (Android 12+), System/Light/Dark switch | ✅ |
| Responsive layout | List + detail side by side on the unfolded Fold (`NavigableListDetailPaneScaffold`); map gets a side panel | ✅ |
| Back button | Predictive back (`enableOnBackInvokedCallback`, Navigation Compose + adaptive scaffold) | ✅ |
| PWA offline | Room cache of every banner list/detail seen + Coil disk cache for pictures + osmdroid tile cache | ✅ |
| Pull to refresh | On every list and the banner page | ✅ |
| Translations (15 languages) | English only | ⏳ the app has its own strings; porting the website's `locales/*.json` is mechanical but large |

## Browse
| Website | App | Status |
|---|---|---|
| `/` Near you (closest start points, needs location) | Explore → Near you (paged, distance shown) | ✅ |
| `/near` More banners near you, with filters | Same list, paged | 🟡 no mission-count / max-km filters |
| `/browse` countries → regions → cities (PlaceCloud, PlacesList) | Country chips, "All countries", sub-place chips on each place | ✅ |
| `/browse/:placeId` banners in a place, sort + filters, Wall/List view | Place screen: sort (newest/oldest/A–Z/Z–A/missions/length), Online only | 🟡 no mission-count/km filters, no Wall view |
| Recently viewed | Explore → Recently viewed (from the cache, works offline) | ✅ (app extra) |
| `/agent/:agentName` banners by an agent | Only "Yours" in Lists | ⏳ no agent search entry point yet |

## Search
| Website | App | Status |
|---|---|---|
| `/search/:query` banners (prefix query like `toPrefixQuery`) + places | Search tab: banners (paged, sort incl. Best match, Online only) + place chips | ✅ |
| Recent searches | Kept on device, clearable | ✅ |

## Map
| Website | App | Status |
|---|---|---|
| `/map` discovery map: banners in the visible area, closest first | Native osmdroid map, markers with mission count, draggable bottom sheet (peek = selected banner / count, expanded = all banners in view); side panel when unfolded | ✅ |
| My location | Location FAB + blue dot | ✅ |
| Online filter | Online only chip | ✅ |
| Map layers (OSM, Esri street, Esri imagery) | OSM only (darkened in dark mode) | ⏳ easy follow-up |
| Map filters (missions, km) | — | ⏳ |

## Banner page (`/banner/:id`)
| Website | App | Status |
|---|---|---|
| Banner picture, title, place (links to the place) | ✅ | ✅ |
| Key numbers: missions, distance, est. time, missions/km, order, waypoints, unique portals, offline | ✅ | 🟡 no "Start to finish" / "Last checked" |
| Warnings: offline missions, Bannergress warning, planned offline date, event, submitted | ✅ | ✅ |
| Description (Read more) | ✅ | ✅ |
| Route map with numbered mission starts, tap marker → mission | ✅ (lines per mission, dashed for any-order) | ✅ |
| Missions list → waypoints, objective, open portal in maps app, Open in Ingress | ✅ (expandable cards) | ✅ |
| View on Bannergress, share | ✅ (+ open on openbanners.org) | ✅ |
| Art viewer (enlarge the banner picture) | — | ⏳ |
| To do / Done / Hide (`POST /bnrs/:id/settings`) | Filter chips, toggle off = none | ✅ (signed in) |
| Personal note (`/notes/banners/:id`) | Note card, edit/save | ✅ (signed in) |
| Start with Overlay | Button when the Overlay app is installed (`openbanners-overlay://banner/<id>?start=1`) | ✅ |
| Walk mode (`/banner/:id/walk`), BannerGuider | — | ⏳ big feature; the Overlay app covers on-the-ground guidance |
| Mark done from a link (`markDoneFromLink`) | — | ⏳ |

## Passphrases
| Website | App | Status |
|---|---|---|
| See known answers per passphrase waypoint (source, confirms, wrongs, in review) | ✅ | ✅ (public, no sign-in needed) |
| Vote right / wrong (and clear vote) | 👍 / 👎 toggles | ✅ (signed in) |
| Add / suggest a different answer | Inline field | ✅ (signed in) |
| "All are the mission number" bulk fill, withdraw own answer | — | ⏳ |
| Author tools (publish / delete / never allow passphrases) | — | 🌐 via website |
| Author asked not to publish | Notice | ✅ |

## Lists (`/lists`)
| Website | App | Status |
|---|---|---|
| To do / Done / Hidden / Yours tabs | Tabs | ✅ (signed in) |
| Sort (added, closest, A–Z, missions, length, created …) | Sort menu (closest needs a location fix from Explore/Map) | ✅ |
| Status filter All / Online / Offline | Chips | ✅ |
| Banner Together (plan with friends, live rooms) | Lists → Together: place search, live peer rooms (create / join / rejoin, share lists, share while offline, group comparison presets and custom alternatives, matching banners with sort + offline filter), snapshot invites (guest view, copy result link); links /lists/together/… and /together/… open in the app. Same invite format, crypto (HKDF + AES-GCM) and WebRTC data-channel messages as the website (io.getstream:stream-webrtc-android) | ✅ (no mission-count/km result filters; "your places" replaced by "your live rooms") |

## Account and settings
| Website | App | Status |
|---|---|---|
| Sign in with Bannergress (Keycloak OIDC + PKCE, client `openbanners`) | Same client and flow in a Custom Tab; redirect `https://openbanners.org/app/signin` caught by the app (see "Sign-in" below) | 🟡 works only after openbanners.org links are allowed for the app |
| Agent name (`/user`) | Shown on the You tab, used for "Yours" | ✅ |
| Sign out | ✅ (clears tokens and list marks) | ✅ |
| Settings: language | — | ⏳ (translations) |
| Settings sync between devices, Download my data, Overlay backup, passphrase account settings | — | 🌐 |
| Mission Day planner, Rerouter, Translation editor, Privacy | — | 🌐 (You tab) |
| Install web app, Download Overlay, Join on Telegram | n/a in a native app | — |

## Deep links
| Website | App | Status |
|---|---|---|
| `https://openbanners.org/banner/<id>` | Intent filter (`autoVerify`), also bannergress-style ids; share a link to the app also works | 🟡 opens in the app after "Open by default → Add link → openbanners.org" (no assetlinks.json on the server yet) |

## Sign-in: what was checked and what's needed
- Keycloak (`login.bannergress.com`, client `openbanners`) accepts any `https://openbanners.org/...` redirect URI
  (checked: `/app-callback` → 303 to the login page). Custom schemes (`org.openbanners.app:/…`,
  `openbanners-overlay://…`) and loopback (`http://127.0.0.1`) are rejected (400). So no Bannergress-side change is needed.
- The app uses `https://openbanners.org/app/signin` and catches it with an App Link. Without
  `https://openbanners.org/.well-known/assetlinks.json` (currently 404) Android doesn't verify the link, so the user
  has to allow it once: app info → Open by default → Add link → openbanners.org (the You tab has a button and shows the state).
- To make it automatic: serve assetlinks.json on openbanners.org for package `org.openbanners.app` with the signing
  certificate's SHA-256 (test key below; a release key later). That's a website/server change, not done.
- Test key SHA-256: `42:ED:88:B4:AB:D1:5F:01:D2:DC:8E:DB:50:59:1D:62:53:D4:F9:07:8F:96:1F:E4:91:F8:81:EB:96:66:CA:27`.

## How v0.1 was checked
- 16 JVM unit tests (`app/src/test`): parsing of real `/bnrs`, `/bnrs/<id>`, `/places` responses saved on 2026-12-09, passphrase
  listings, mission ordering, link → banner id, query URLs vs the website's, PKCE (RFC 7636 vector), and the HTTP client
  against MockWebServer (token only on list requests, one retry on 503, 404 handling, list-type POST, vote = null).
- Release build (R8 minified, 2.3 MB) run in the local headless emulator (Android 16 image, AVD `ob36`, read-only) at
  phone size (1080×2400) and unfolded-Fold size (1968×2184, 356 dpi → navigation rail + two panes). Screens in
  `dist/screens/`. Checked: Explore (near you with distances, countries, recently viewed), Map (markers, sheet,
  dark/light tiles, side panel when unfolded), Search (places + banners), Place, banner page (stats, route preview,
  full-screen route, expanded mission with waypoints), Lists/You signed out, light theme, deep link
  `https://openbanners.org/banner/<id>` opening the app after the link was allowed.
- Not checked: an actual Bannergress sign-in (needs a real account; nothing was signed in), so To do/Done/Hide, votes,
  suggestions and notes are built against the website's API calls but not exercised end to end. Keycloak accepting
  the app's redirect URI was checked with a plain request (303 to the login page).
