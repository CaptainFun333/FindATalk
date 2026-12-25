# Engineering notes

Not for users, not even really for Brad — this is for whichever Claude
session touches this codebase next. A running list of **surprising
technical discoveries**: platform quirks, gotchas, and non-obvious root
causes that were expensive to find once and would be expensive to
re-find. If a bug's real cause wasn't where you'd guess, or a platform
silently requires something undocumented, it belongs here.

This is not `CHANGELOG.md` (user-facing) and not `DECISIONS.md` (why a
product/design call was made) — it's implementation-level. See `CLAUDE.md`
for when to add to it. Never move this file under `docs/` — that folder is
served live at findatalk.com; this one should never be public.

---

## Cloud sync (Firestore / Firebase Auth)

- **Sync merge is additive/union-only by design — a deletion on one
  device does not propagate to others via sync**, and a conflicting note
  is queued for manual user resolution rather than auto-merged. If you
  touch the sync/merge code, preserve this; don't "fix" it into
  last-write-wins, that's what caused the data-loss bugs below in the
  first place.
- **Not everything syncs.** Only favorites, read state, visit counts,
  collections, notes, and streak sync (the field set in
  `exportBackupData()`). `recentKeys`, `earnedBadges`, Talk-of-the-Day
  history, and device prefs (theme/palette/reminders/onboarding/sort
  order) are local-storage-only and permanently lost if that device is
  lost, even for signed-in users.
- **A "successful" write can still be a silent data loss.** Pushing local
  data to Firestore via `setDoc()` without first pulling and merging the
  latest cloud state can silently overwrite another device's concurrent
  additions (e.g. favorites added on one device vanishing after another
  device's push overwrote the doc). Fix: `pushLocalDataToCloud` always
  pulls and merges the latest cloud state before saving.
- **One bad field can zero out an entire sync if the merge isn't
  fault-isolated.** A single malformed value in one part of the synced
  payload could throw and abort merging *everything* else in that sync
  too. Streak in particular now merges first and independently from
  favorites/notes/lists so one can't take the other down.
- **A failed background sync can look successful to the app.** A push
  failure must not set the same "sent" flag a real successful push sets —
  an earlier bug did exactly that, which silently blocked all future
  retries for that data with no visible error.
- **The old cross-device streak merge picked whichever device's
  `lastDate` was more recent and adopted that whole side's `count`** — so
  a freshly-opened device with a 1-day streak could silently overwrite
  another device's real 8-day streak, and a separate "stale streak"
  self-heal (`settleStreak()`) could then zero it out entirely. Fix:
  recompute the streak from the **union** of both devices' actual active
  days, never pick a "winning" side.
- **Firestore security rules default-deny.** A brand-new collection
  (e.g. `donations/{uid}`) is not automatically covered by existing
  per-user rules — it's blocked until an explicit rule is added.
  `firestore.rules` needs updating as a matching step whenever a new
  collection is introduced, not an afterthought discovered via a live
  `permission-denied` error at first real use.
- **`signInWithCredential()` can simply never resolve inside a WKWebView**
  — a known upstream Firebase JS SDK bug on iOS, not an app bug. Any code
  that awaits that promise directly hangs forever on iOS specifically;
  the correct pattern is to listen for `onAuthStateChanged` instead of
  awaiting the sign-in call. A retry-guard flag meant to stop
  double-listener-attachment has previously also blocked the legitimate
  delayed retry from this workaround — reset that guard properly in the
  *stop* path, not only on success, or the app ends up only half-syncing
  (pushes work, but nothing is ever pulled/listened for).
  - Native platforms used to bridge the native Sign in with Apple/Google
    credential into the Firebase **Web** SDK (`window.firebaseWeb`) via
    that same `signInWithCredential()` call, because Firestore access
    went through the web-SDK bridge — and that bridge only ran at the
    moment the sign-in button was tapped, so a normal relaunch with an
    already-signed-in native session never re-bridged it:
    `window.firebaseWeb.auth.currentUser` silently stayed `null` forever
    and sync just never started, with no error logged. This is why sync
    could appear to "randomly" break on iOS after any relaunch. Fixed by
    switching to the native `@capacitor-firebase/firestore` plugin
    (`skipNativeAuth: false`), which reuses the native Firebase Auth
    session directly — no web-SDK bridge needed at all.
- **When several iOS auth failures compound, they aren't necessarily one
  bug.** A debugging session once had the WKWebView promise-hang above,
  an SPM package name collision, and a missing Google URL scheme (a
  silent crash on Google sign-in) all hiding behind each other at once.
- **Apparent iOS-simulator sync failures can just be a stale, over-reused
  simulator**, not a real bug — after a dozen-plus install/relaunch
  cycles the WKWebView can carry stale state. If sync looks broken only
  on a heavily-reused simulator, try a fresh install or a real device
  before chasing more code.
- **There's no sandbox/test-account system for "Sign in with Apple"**
  (unlike StoreKit's sandbox testers) — testing multi-device sync
  genuinely requires a dedicated test Apple ID. iOS Simulator tip:
  Features → Face ID → Enrolled, then Features → Face ID → Matching Face
  instantly approves the biometric prompt without typing a password.
- **Google's OAuth consent screen shows the raw Firebase-generated
  domain** (`findatalk-28e26.firebaseapp.com`), not the app name — this
  is controlled entirely in Google Cloud Console (OAuth consent screen
  "App name" + a custom Firebase Auth domain like `auth.findatalk.com`),
  not fixable from app code at all.

## Data updates / caching

- **The app silently skips an update if its timestamp doesn't change.**
  The background data-refresh logic compares timestamps to decide if
  there's anything new — if a data file is edited but its stamped
  timestamp isn't bumped, the update ships to GitHub Pages but every
  existing install keeps serving stale cached data *indefinitely*, not
  just until next relaunch. Always bump the timestamp on any real data
  change, even one that looks trivial.
- **Talk data and personal data must cache separately.** Early on, both
  lived in one cache bucket — clearing/upgrading could wipe a user's
  favorites/notes/lists/streak along with just the talk database. Keep
  them in independent storage so one can be invalidated without touching
  the other.

## Store / platform requirements (not documented clearly by either store)

- **Play Console silently requires lowercase-only product IDs** for
  in-app purchases — mixed-case IDs that worked in testing get rejected
  (or need to be recreated) at submission time. IDs are effectively
  **permanent once created** — a typo can't be edited in place, only
  deleted and recreated under a new ID.
- **You can't create Play Console in-app products until *some* build has
  been uploaded** — but Play never checks that build's bundled product-ID
  strings against what you create; it only gates on "a build exists at
  all." So it's not really a chicken-and-egg problem: upload any build
  first, then create the real products, matching strings baked into a
  later build.
- **Play Console has a minimum Play Billing library version** (8.0+) that
  isn't obviously flagged until a submission is rejected for it — worth
  checking the current floor before every release, since Google moves it.
- **`play-services-auth` 22.0.0 deleted the legacy `GoogleSignIn` /
  `GoogleSignInClient` classes** that the Capacitor Firebase Auth plugin's
  Java code still references directly — the Android build breaks above
  that version. Cap at 21.6.0 (newest version that still has them) until
  the plugin itself updates.
- **`firebase-auth`'s Android SDK transitively re-pins `androidx.credentials`
  to a pre-release RC build even in its own latest published version** —
  bumping the version in `variables.gradle` alone doesn't override it,
  because firebase-auth keeps re-asserting its own pin. Needed a global
  `resolutionStrategy.force` block in `android/build.gradle`, confirmed
  with `./gradlew :app:dependencyInsight`.
- **Play App Signing re-signs the app with a certificate Google holds**,
  different from the upload certificate — Android App Links / deep
  linking (`assetlinks.json`) needs *that* certificate's fingerprint
  listed as trusted, not the one used to sign the upload, or verified
  links silently fall back to opening in the browser instead of the app.
- **A package name (`applicationId`) is permanently reserved on Play once
  published, even after unpublishing** — a "new paid version of the same
  app" needs a different package name; only the display title can be
  reused. Play also doesn't allow flipping an already-free app's base
  price to paid later (Apple does allow this for new downloads) — the
  workaround is gating features behind an in-app purchase with a local
  grandfathering flag, not trying to change the base price.
- **Android Developer Verification (2026) requires the package name +
  signing key to be registered against a verified developer identity**,
  separate from Play App Signing. If Google's registry shows a
  "conflict" for an app you legitimately own, it can be a false conflict
  from a cross-store package-name collision, not an actual problem —
  check the Identity tab and current account first. Resolution is by
  install-share: a key with >50% of installs gets automatic priority, one
  with 50+ installs is eligible to register itself, otherwise it needs
  manual approval with proof of ownership (a signed verification APK).
- **Xcode "Upload completed with warnings" about missing dSYMs for
  `FirebaseFirestoreInternal`, `grpc`, `grpcpp`, `absl`, `openssl_grpc` is
  expected and benign** — these ship as precompiled SwiftPM binary
  frameworks with no dSYMs available, there's no source-side fix, and it
  does not block App Store review. The only effect is unsymbolicated
  stack frames if a crash ever originates inside Firestore's native
  networking layer.
- **Sign in with Apple and Google sign-in share zero code on iOS** — the
  Apple path (`AppleAuthProviderHandler`, generic Firebase `OAuthProvider`
  + browser redirect) is entirely separate from the Google Credential
  Manager path. A fix to one never touches the other, even on the same
  platform.
- **Play Console's Data Safety declaration and Apple's App Privacy
  "nutrition label" are separate, structured forms**, not just the store
  listing text — adding a feature like accounts/cloud sync can make the
  listing copy accurate while these forms silently go stale, which is a
  rejection/flag risk both stores check independently of listing text.
- **Facebook will not render a pre-filled share caption**, regardless of
  what the Open Graph tags or share-sheet text say — this is a platform
  restriction on all link shares, not something fixable from this app's
  side. Don't spend time trying to work around it again.
- **Targeting SDK 35+ (Android 15+) makes the OS draw edge-to-edge
  unconditionally — no manifest flag or theme attribute opts out.**
  Capacitor 8's built-in `SystemBars` plugin (in `@capacitor/android`
  core, on by default with `insetsHandling: "css"`) already handles it: on
  WebView 140+ with `viewport-fit=cover` it passes the real insets through
  so `env(safe-area-inset-*)` works in CSS; on older WebViews it pads the
  WebView's *parent*. **Do not attach your own insets listener to the
  WebView itself** — the 1.7.3 attempt did (`setPadding` on
  `getBridge().getWebView()`), and it silently did nothing: Android's
  WebView ignores its own padding (viewport stayed full-screen), and
  intercepting the insets zeroed `env(safe-area-inset-*)` too. Verify with
  WebView remote debugging (`adb forward tcp:9333
  localabstract:webview_devtools_remote_<pid>`, then evaluate
  `innerHeight` and a probe element's computed `env()` top/bottom) —
  screenshots can mislead, because the header's `max(48px, …)` padding
  happens to roughly clear the status bar even with a 0 inset.
  Two follow-ons in `docs/index.html`: `SystemBars` picks status-bar icon
  color from the *OS* dark mode, so `updateThemeToggleUI()` calls
  `SystemBars.setStyle` from the app's own Appearance (`'DARK'` = light
  icons); and a fixed `body::after` strip of `env(safe-area-inset-top)`
  height fills in behind the status bar so scrolled content doesn't
  collide with the clock. Modal overlays live inside `.wrap`'s stacking
  context and can't paint over that strip, so it tints itself with
  `--overlay` via `body:has(.modal-overlay:not([hidden]))`.

- **Don't add `EdgeToEdge.enable()` to clear Play Console's "Edge-to-edge
  may not display for all users" recommendation — it backfires.** Tried in
  1.7.6: R8 inlines the call into `onCreate`, so Play's scan still doesn't
  see it and the warning stays, *and* the androidx `EdgeToEdgeApi23/26/29`
  classes it pulls in call `setStatusBarColor`/`setNavigationBarColor`/
  `LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES`, which adds a new "deprecated
  APIs for edge-to-edge" warning. Removed in 1.7.7. Capacitor's SystemBars
  already handles insets correctly, so treat that one warning as a known
  false positive. (If it's ever retried: call it after `super.onCreate()` —
  before it, the window picks up the launch theme and shows an action bar —
  and only on API 35+, since Android 8/9 are stuck on WebView 138 and
  SystemBars only passes insets through on WebView 140+.)
- **Play Console's "bitmap downsampling" recommendation points at library
  code** (Capacitor's `AssetUtil` / local-notifications icon loading), not
  ours — nothing to fix in this app.
- **R8 (`minifyEnabled true`) needs `-dontwarn com.facebook.**`.**
  `@capacitor-firebase/authentication` references every provider SDK as
  compileOnly, so R8 fails on the missing Facebook classes. Capacitor's own
  consumer rules keep all `Plugin` subclasses, so plugins survive shrinking.
  Release builds aren't WebView-debuggable, so check them on a device.

- **`@capacitor-community/in-app-review` 8.0.0 doesn't build on this project's Android Gradle Plugin 9.** Its
  `android/build.gradle` calls `getDefaultProguardFile('proguard-android.txt')`, which AGP 9 rejects ("no longer
  supported") while evaluating the project — so `./gradlew :app:assembleDebug` fails before compiling anything. Every
  other Capacitor plugin here already uses `proguard-android-optimize.txt`. Fix: the plugin is vendored at
  `packages/capacitor-in-app-review/` (MIT, license kept) with that one line changed, and root `package.json` points at it
  via `file:`. Don't switch back to the registry copy or run `npm update` on it without checking that line first — and
  a web-only test can't catch this; only a real Gradle build does.

- **In-app review APIs can silently show nothing, and you can't tell.** Play's `launchReviewFlow` completes
  successfully with no dialog when the user already reviewed, hit Google's quota, or installed outside a normal Play
  track; Apple's `requestReview` is a no-op in TestFlight and past 3 prompts/365 days, and the vendored iOS plugin resolves
  immediately regardless. Behind a custom "Rate" button this looks like the button just closes the popup. So the Rate
  button opens the store listing (`PLAY_STORE_URL`, or `APP_STORE_URL?action=write-review`) and uses the plugin only as
  the iOS fallback until `APP_STORE_URL` is set.

- **Android App Links: don't declare `www.findatalk.com`.** Play Console
  showed "Deep links not working / 1 domain failed validation" because
  `www` 301-redirects to the apex (GitHub Pages) and Android's verifier does
  not follow redirects for `/.well-known/assetlinks.json`. The manifest
  autoVerify filter lists only `findatalk.com`. (`applinks:www.findatalk.com`
  in the iOS entitlements has the same redirect problem; left as-is.)
- **Deadline: iOS builds need Xcode 27 / the iOS 27 SDK from April 2027.**
  App Store Connect emailed ITMS-90725 on 1.8.3 (build 20, built with the
  iOS 26.5 SDK): delivery succeeded, but from April 2027 uploads built with
  an older SDK are rejected. Before then, update Xcode and do a clean archive,
  checking that the Capacitor and Firebase Swift packages still compile.
  Releases before April 2027 are unaffected.

## In-app purchases (StoreKit / Play Billing)

- **"App Apple ID" (the numeric App Store Connect identifier, e.g.
  `6807210681`) is a completely different value from the developer's
  Apple ID login email** — easy to conflate; the purchase-verification
  code needs the numeric one specifically.
- **Purchase verification is done via offline signature checks**
  (StoreKit 2 / Play Billing signed receipts) rather than calling out to
  Apple/Google APIs — deliberate, avoids needing store API credentials in
  the Cloud Function.
- **Android Play Billing has no simulator/offline test path** equivalent
  to iOS's Simulator — real testing requires an actual Play Console
  internal test track.
- **StoreKit's `displayPrice` and Play Billing's `getFormattedPrice()`
  format the same price differently** ("$3.00" vs "$3") even from
  identical shared JS — swapping in the store's native formatted price
  string makes iPad and Android show visibly different-looking labels for
  the same tier. Fix: don't use native price formatting for the tier
  labels at all; hardcode static labels instead.
- **New IAP code once got accidentally nested inside `initApp()`'s
  closure instead of top-level**, which silently broke an unrelated
  function (`renderBadgesList()`, now `renderBadgesView()`) elsewhere in the file — a reminder that
  top-level function placement in this single-file app is easy to get
  wrong and can break features that have nothing to do with what you're
  adding. See "closure-scoping trap" below.
- **App Review treats *any* in-app pointer to an outside payment page for
  tips as a Guideline 3.1.1 violation — even a passive note, not just a
  link.** 1.7.2 was rejected because selecting "Yearly" in the native
  Support modal showed "check the donate page on the website." In a store
  build, never mention/link `donate.html` or Stripe (modal copy, share
  text, anywhere) — gate on `iapPlugin()`; hide unsupported options
  instead of explaining where else to get them.
- **`ios/App/App/Configuration.storekit` must list the same product ids as
  `TIP_TIERS.ios`.** The App scheme's Run action uses it, so Xcode/Simulator
  purchases hit this file, not App Store Connect — stale ids there give the
  same "Something went wrong starting that purchase" error as a real
  product problem. Archives/TestFlight ignore it.
- **Reviewers can only buy IAPs that are attached to the version being
  submitted** (App Store Connect → version page → "In-App Purchases and
  Subscriptions" → add them). Products sitting at "Ready to Submit" but not
  attached make `Product.products(for:)` return nothing in review, so
  `purchase()` rejects "Unknown product" → the generic "Something went
  wrong starting that purchase" error the reviewer screenshotted.

- **Promoted IAPs need their own unique, legible promotional image
  (Guideline 2.3.2).** 1.7.7 was rejected because the same image was
  uploaded for several promoted tip tiers and its text was too small.
  The promo image (1024x1024) is App Store Connect metadata only, so the
  fix needs no new build: give each promoted tier a distinct image with
  large text. App Store Connect's IAP "Image (Optional)" field can only
  be replaced, not deleted (no remove control exists), so replacing is
  the only route.
- **Never call `AppStore.sync()` outside a user-tapped "Restore" button.**
  It forces Apple's "Sign in to Apple Account" password prompt whenever the
  device's App Store login has lapsed. `restorePurchases` in the IAP bridge
  ran it on every launch (via `retryUnfinishedTips()`), so affected users got
  the prompt every time they opened the app — unrelated to how they sign in
  to FindATalk. `Transaction.unfinished` is local and needs no sync. Removed
  2026-12-16. (Similarly, `SKReceiptRefreshRequest` prompts.)

## Sharing a generated file (Capacitor Share vs. Web Share API)

- **`document.fonts.ready` doesn't mean a canvas can use a web font.** A face
  the page hasn't rendered yet never starts loading, so `ready` resolves and
  the canvas silently draws a fallback. Share cards ask for each face by name
  with `document.fonts.load()` (`ensureShareFontsReady()`); add any new
  weight or style a card uses to `CARD_FONT_FACES`.

- **Capacitor's native `Share` plugin has no `files` array parameter at
  all** — unlike the Web Share API, it only ever takes a `url` pointing at
  a real on-device file path. To attach a generated image (or any other
  file) to a native share, write it to disk first via the `Filesystem`
  plugin (`writeFile({..., directory:'CACHE'})`, base64-encoded), then pass
  the returned `uri` as `Share.share({url})` — the same pattern
  `saveBackupToFile()` already used for exporting the JSON backup, just
  for an image instead of a document. `navigator.share({files:[File]})`
  is a completely different, unrelated API shape that only applies on the
  plain-web path (`navigator.share`), gated behind
  `navigator.canShare({files})` since not every browser with
  `navigator.share` also supports file attachments.
- **A canvas `Blob` cannot be handed to either share path directly.** For
  Capacitor's `Filesystem.writeFile`, it needs to become a base64 string
  first (`FileReader.readAsDataURL`, strip the `data:...;base64,` prefix).
  For the Web Share API, it needs to become a `File` object
  (`new File([blob], filename, {type})`) — `Blob` alone doesn't satisfy
  `navigator.canShare({files})`.

## App architecture / code-organization gotchas

- **A badge check can run before `initBadgesUI()`.** `initApp()` calls
  `checkPendingRead()` early, and a talk left open before the restart gets
  credited there. Anything that must happen before the first badge check
  (awarding newly added tiers silently, for one) has to sit at the very top
  of `initApp()`, not in `initBadgesUI()`, or those people get a pop-up for
  every tier they passed long ago.

- **`earnedBadges` values aren't always dates.** `1` means "earned before
  this badge was added" and `2` "earned earlier" (merge or import). Both are
  truthy and ignored by `firstReadDay()`. Never pass a value straight to
  `new Date()` (it gives 1969/1970): use `badgeEarnedDate()` (null when
  unknown) or `badgeEarnedText()`. When adding tiers to an existing kind,
  also change the `findATalkBadgeTiersSeeded` key so they are seeded
  silently again.

- **`onCloudUserChanged` can run before later parts of `initApp()` exist.**
  If auth resolved before `initApp()` reached the line that assigns the
  slot, it's replayed immediately via `pendingCloudUser`, i.e. partway
  through `initApp()`. Anything it calls that touches a `const`/`let`
  declared further down in `initApp()` throws a TDZ ReferenceError and
  aborts the rest of startup. Defer such work (`setTimeout(..., 0)`, as
  the shared-list hook does) or keep the state top-level.

- **New markup inside a Your FindATalk row inherits the shared
  `.badge-row-text strong` (display:block) and `.badge-row-text span`
  (13px, soft color, top margin) rules.** They outrank a bare class
  selector, so a `display:grid` or a restyled span on its own silently
  loses — scope new rules under the row's own class (idea 82 uses
  `.stats-cycle-row .badge-row-text ...`).

- **Closure-scoping trap:** several long-standing helpers (e.g.
  `CHECK_ICON_SVG`) are defined *inside* `initApp()`'s closure, not at
  top level. A new top-level function that references them directly
  breaks silently (undefined reference) — this has happened more than
  once. The established fix pattern is an indirection slot (e.g.
  `onReadBadgeHtml`) assigned from inside `initApp()`, rather than
  referencing the closure-scoped constant directly from a top-level
  function.
  **Another concrete instance (idea 73, My Stats):** `TALKS_BY_KEY` (the
  O(1) key→talk lookup) is built inside `initApp()`, not top-level —
  despite being one of the most obviously-reusable-looking constants in
  the file. A new top-level feature needing "look up a talk by its key"
  either needs the indirection-slot pattern, or can fall back to a plain
  `TALKS.find(t => talkKey(t) === key)` linear scan (`TALKS` itself
  *is* top-level) when the lookup only runs on a rare user action (a
  modal open, a button click) rather than in a hot loop — cheap insurance
  that avoids a new slot for a one-off read.
- **Per-talk UI elements need a broadcast-refresh pattern, or they go
  stale.** Favorite-star buttons were originally built as isolated
  closures per view (`createFavoriteButton()`), so toggling a favorite
  only updated the button that was clicked (plus two hardcoded special
  cases) — any other view rendering the same talk (Talk of the Day,
  Recently Viewed, etc.) kept showing a stale star. The general fix
  already used elsewhere in the app: tag each instance with
  `data-talk-key`, stash a `_sync*Badge` function per instance, and
  broadcast a refresh to every on-screen copy by key whenever that talk's
  state changes. Check whether any *new* per-talk indicator (a badge,
  read state, a note) was wired up without this broadcast — it's an easy
  thing to miss.
- **`checkPendingRead()` runs synchronously at the very top of app
  startup and on every foreground event, ahead of anything else.** That
  strict serialization is what makes it safe to backdate streak credit to
  "the day the talk was opened" instead of "the day the app was
  reopened" — only a defensive backwards-guard (never move
  `activeDays`/`count` older than `streak.lastDate`) is needed for edge
  cases like manual localStorage edits or clock/timezone changes, not
  complex out-of-order handling for normal flow.
- **Adding a new color palette does not automatically reach the native
  widgets.** Both `TalkOfDayWidgetProvider.java` (Android) and
  `TalkOfDayWidget.swift`'s `paletteSet(for:)` (iOS) hold a hardcoded
  per-palette switch/case that must be updated explicitly for each new
  palette, or the widget silently falls back to a stale/wrong color set.
  This exact bug shape has recurred more than once.
- **A bare `.swift` plugin file dropped directly into `ios/App/App/` gets
  silently stripped from `packageClassList` by every `npx cap sync ios`**
  — a recurring, silent regression. The permanent fix is packaging it as
  a real (even if unpublished) local Capacitor plugin under
  `packages/<name>/` with its own `package.json` Capacitor manifest and
  `Package.swift`; `cap sync` then auto-registers it every time instead
  of needing a hand-edit of `project.pbxproj`/`packageClassList`. Already
  documented as a landmine in `PROJECT_HANDOFF.md` too.
- **`ios/App/App/capacitor.config.json` has repeatedly shown an
  unrelated, pre-existing local diff that removes `StreakBridgePlugin`
  from the plugin list.** Every session so far has correctly left it
  uncommitted as out-of-scope, but it keeps reappearing and has never
  actually been root-caused (possibly Xcode/Capacitor regenerating the
  file). Worth investigating properly before it accidentally gets
  committed and breaks native streak syncing.
- **`android/app/src/main/assets/public/`** (the `npx cap sync android`
  output) is git-ignored — it's rebuilt from `docs/` at build time, so
  there's never anything real to stage there after a sync.
- **iOS has no OS-level back-button convention.** The only analog,
  WKWebView's `allowsBackForwardNavigationGestures` (edge-swipe-to-go-
  back), only works on real `history.pushState`/`popstate` entries — and
  this app does all zone/list navigation via in-memory JS/CSS state, not
  real browser history, so turning that flag on alone does nothing. If
  the app ever moves to real history-based navigation, both the Android
  back button and iOS edge-swipe could be solved by the same underlying
  change, rather than two separate one-off fixes (Android's back button
  was solvable directly, via Capacitor's already-integrated `App` plugin
  `backButton` listener — no new native dependency needed).
- **System text size reaches the Android app but not the iPhone app.**
  Every `font-size` in `docs/index.html` is `px`. Android's WebView
  multiplies even `px` text by the system font size (seen at 1.5x and
  2x), while buttons and boxes keep their size, so text runs into them.
  WKWebView ignores Dynamic Type for `px` (default and the largest
  accessibility size render the same). What does change the iPhone app is
  Display Zoom > Larger Text, which makes the screen narrower (320px on
  many iPhones). Test layouts at 320px and at Android 1.5x or more.
- **`text-size-adjust` on `<html>` scales all `px` text at once; no rem
  conversion needed.** Works in the iPhone, iPad and Android apps (needs the
  `-webkit-` prefix on Apple). On Android it multiplies on top of the system
  text size, so divide that out. `font:-apple-system-body` gives the
  iPhone's own text size (17px is the default). See `applyTextSize()`.
- **iPad ignores `text-size-adjust` in desktop content mode, which is
  WKWebView's default on larger iPads** (the user agent says "Macintosh").
  `getComputedStyle` returns `auto` and nothing scales; an iPad mini in
  mobile mode does scale, so a test on one iPad proves nothing about another.
  Fixed with `ios.preferredContentMode: "mobile"` in `capacitor.config.json`;
  needs `npx cap copy ios` and a build. Safari on iPad stays unsupported.
- **`text-size-adjust` percentages don't compound.** A child's own value
  replaces the inherited one, which is how `--text-cap-*` holds icons and
  headings back. On Android each cap must also be divided by the system
  text size.
- **A pill button row can "fit" by total width and still visibly wrap
  each button's own text into two lines** (idea 78, adding a third
  button to `.sort-toggle`/`.list-size-options` rows): with no
  `white-space:nowrap` on `.sort-toggle-btn`/`.list-size-btn`, a flex
  child's default `flex-shrink:1` lets the browser compress a button
  below its natural content width, wrapping its label instead of
  shrinking the row — the sum of the *wrapped* button widths can look
  like it fits its container even though the row is actually too narrow.
  Adding `white-space:nowrap` fixes the in-button wrapping but can then
  reveal the row genuinely overflowing its container (confirmed live at
  a real 375px width, not assumed) — check both together, in that order:
  add `nowrap` first, then re-measure the row's real right edge against
  its container before deciding whether a dense-sizing override
  (`.narrow-box-header .sort-toggle-btn`'s existing pattern: reduced
  padding + font-size, scoped to just the row that needs it) is needed.

- **Every `.modal-overlay` has the same `z-index:200`, so which one is on
  top is decided by DOM order, not by which opened last.** E.g.
  `#signInModalOverlay` comes *before* `#trophyModalOverlay` in the
  markup, so opening sign-in from Your FindATalk renders it underneath
  the panel. Close the panel first (idea 90's reminder row does), or
  place a new overlay's markup after anything it must open on top of.

- **`talkForDate()` and `talkOfTheDay()` live inside `initApp()`'s closure,
  even though `talkForDate` sits at column 0 in the file.** Top-level code
  (`checkPendingRead()`, `reportDailyRead()`) can't call them directly; use
  the `onTalkForDate` slot. A direct call throws ReferenceError, which a
  try/catch would hide (idea 84 nearly shipped never counting Talk of the
  Day reads because of this).
- **`stats/global.totalTalksRead` only counts signed-in reads.** The rule
  needs `request.auth` and the client returns early without `cloudSyncUid`,
  so the ledger's day-over-day "reads" figure is accounts only. Everyone's
  counts come from `dailyReads/{date}` (idea 84, `countDailyRead`).

- **`@capacitor-firebase/authentication` bundles the Facebook SDK on iOS by
  default** (its SwiftPM default traits are Google + Facebook), even when
  `providers` lists no Facebook sign-in, and that SDK's privacy manifest adds
  `ep1.facebook.com` to `NSPrivacyTrackingDomains`. Fixed by
  `experimental.ios.spm.packageTraits: {"@capacitor-firebase/authentication":
  ["Google"]}` plus `swiftToolsVersion: "6.1"` (required for traits) in
  `capacitor.config.json`; `npx cap sync` writes `traits: ["Google"]` into
  `CapApp-SPM/Package.swift`. Drop "Google" too and Google sign-in breaks.
  Package.resolved still lists facebook-ios-sdk; that's normal. Check an
  archive with `ls FindATalk.app/Frameworks`: no `FBSDK*`.
- **Accepting the Xcode license gates `git` and `python3` too** on this Mac
  (both are Xcode shims). After a new Xcode installs, nothing works until
  `sudo xcodebuild -license accept`, which only Brad can run.

## Talk of the Day

- **The Talk of the Day is not the same worldwide: devices east of UTC
  show the talk U.S. devices showed the day before.** `localDayNumber()`
  takes the device's local midnight and floors its UTC milliseconds to a
  day number. West of UTC, local midnight is later the same UTC day, so
  the number matches the calendar date; east of UTC, local midnight is
  still the previous UTC day, so it's one lower. Verified by running the
  app's own `talkForDate()` under `TZ=Europe/Berlin` vs `America/Denver`.
  Not fixed (it would change what those users see mid-cycle); fixing it
  means building the day number from `Date.UTC(y, m, d)` instead.
- **`functions/totd.js` is a hand port of that algorithm** for the
  ledger calendar and must be kept identical to the app's. To re-verify
  after any change: extract `splitmix32` … `talkForDate` from
  `docs/index.html` into a scratch file, `eval` it in Node with `TALKS` /
  `TOPIC_LOOKUP` loaded from `docs/data.json`, and compare against
  `makeTotdPicker(data)` for every day of a few years (covers every
  curated holiday). It matched on all 1,095 days of 2025–2027 under U.S.
  time zones.
- **A past day's pick can't be reliably recomputed after a data update**
  — `cyclePick()` depends on the number of talks, so adding a conference
  re-partitions the cycle. The app protects itself with its stored
  `totdHistory`; the ledger does the same by storing each day's pick in
  `stats/ledger`'s `calendar` and never recomputing a stored day.
- **Widgets read a mirrored talk list, not just the bundled one.** Both widgets used to read only the `data.json` bundled at build time, so adding a conference (which changes the talk count and re-partitions `cyclePick()`) made them pick a different Talk of the Day than the app (seen Oct 2026). Now `mirrorTalksToNative()` in `docs/index.html` writes a compact list (talk rows + holiday-topic lookups only) — Android: Preferences key `findATalkTalks` in `CapacitorStorage`; iOS: `talks.json` in the App Group via `StreakBridge.setTalks`. Widgets and the Siri intent use whichever list (bundled vs mirrored) has more talks. Relies on talks only ever being added; if a talk is ever removed, drop the count comparison. Takes effect only after new native builds.
- **Talk of the Day is a published schedule; the algorithm is only a fallback (1.8+).** `docs/data.json` carries `totdSchedule` (`"yyyy-mm-dd"` → talk key, ~535 days ahead). `talkForDate()` in `docs/index.html`, `TalkStore.talkOfTheDay` (iOS widget + Siri) and `talkOfTheDay` in `TalkOfDayWidgetProvider.java` all look the date up first and only fall back to `cyclePick()` for uncovered dates; `functions/totd.js` does the same. The widgets read the schedule from the mirrored payload (`totdSchedule` next to the talks — Android `findATalkTalks` pref, iOS `talks.json` in the App Group), written by `mirrorTalksToNative()`. **After changing the talk list, run `node scripts/generate-totd-schedule.js`** (it also stamps `generatedAt`), commit `docs/data.json`, and redeploy functions. It freezes every date before today+7 and recomputes the rest, so a new conference can't change a day anyone has already seen. Conference days have no entry on purpose. `mirrorTalksToNative()` is called with the data the session actually applied, never a freshly fetched copy — otherwise the widget moves to new data a launch before the app does. The schedule is generated with `functions/totd.js`'s algorithm picker, including the 2026-10 hold, so it agrees with 1.7.9 builds through 2027-01-07. Builds before 1.8 ignore the schedule and keep drifting after each conference.

- **General Conference days have no Talk of the Day (idea 87).** `talkForDate()` returns null when `isConferenceDay(d)` is true, and nothing is written to the Talk of the Day history for that day. Anything that reads `talkForDate()` or the history must cope with a missing day. Days before this shipped can still have a recorded talk on a conference date; the calendar shows that talk rather than the conference marker.
- **The conference-day rule exists in four copies that must agree:** `isConferenceDay(d)` in `docs/index.html`, `TalkStore.isConferenceDay` in `ios/App/TalkOfDayWidget/TalkModel.swift`, `ConferenceWeekend.java` (Android widget), and `isConferenceDay(y, m, d)` in `functions/totd.js` (ledger calendar). Rule: the first Sunday of April or October, plus the Saturday before it — which can fall on March 31 / September 30, so "month is April or October" alone is wrong for the Saturday. Change one, change all four, and redeploy the functions.
- **The widgets learn about a conference "Yes" from the mirrored streak JSON**, not from their own storage: `mirrorStreakToNative()` adds `conferenceYes: "yyyy-mm-dd"` for today only. The field is not part of the saved streak and is never synced.

- **My Talk of the Day (idea 97) borrows Home's `.filters` grid.** `openMyTotdSheet()` moves the real DOM node into `#myTotdModalOverlay`, sets Home's `filterState` aside and restores it on close. Anything that hides modals wholesale must call `closeMyTotdSheet()` first or the grid is left stranded inside a hidden modal — `goToHomeScreen()` and `closeTopmostModal()` do. The sheet stacks over Settings, so its Escape handler runs in the capture phase and calls `stopImmediatePropagation()`; without that the same keypress also closed Settings underneath.
- **Widgets show My Talk of the Day from a precomputed map, not a port.** `mirrorMyTotdToNative()` writes `{mode, days:{"yyyy-mm-dd":[key,title,speaker]}}` for the next 30 days (Android: Preferences key `findATalkMyTotd` in `CapacitorStorage`; iOS: the same key in the App Group via `StreakBridge.setMyTotd`). Special days are left out, so a missing day means "show everyone's talk". The Android widget's tap carries the app's own URL `com.captainfun333.findatalk://my-talk` as an `ACTION_VIEW` intent (not an extra) so `@capacitor/app` delivers it on cold start (`getLaunchUrl`) as well as warm (`appUrlOpen`); an `evaluateJavascript` from `onCreate` would run before the page exists.
- **Never send `null` for an unset last-write-wins field in `exportBackupData()`.** The cloud write uses `merge:true`, so a missing key is left alone but a `null` overwrites it. Offline it's worse: the pre-push pull fails, the write is queued, and it lands later without ever having merged. `exportMyTotd()` leaves unset keys out, and `pushLocalDataToCloud()` drops `myTotd`/`myTotdToday` when its pull failed, then retries once.
- **An App Intent can send the page a link without opening a URL.** `TalkOfTheDayIntent` calls Capacitor's `ApplicationDelegateProxy.shared.application(_:open:)`; it reaches the page as `appUrlOpen` when running and through `getLaunchUrl()` on a cold start. Tapping the shortcut in the iOS 26.5 simulator fails with "Couldn't find AppShortcutsProvider" with or without this change, in Debug and Release, so test by calling `perform()` from a temporary launch hook, or on a real phone.

## Android widget / Doze

- **A widget update doesn't start from a fresh layout.** The launcher
  applies new `RemoteViews` onto the view already on screen when the
  layout is the same, so text and visibility set by one branch of
  `updateWidget()` stay until something sets them back. Through 1.8.6 the
  conference question stayed up on the Monday after conference, and a "My
  Talk of the Day" label stayed on everyone's talk. `updateWidget()` now
  resets the eyebrow and visibilities first; anything new that a branch
  changes needs a reset there too.
- **Testing the widget on an emulator:** `am force-stop` cancels the
  widget's tap (recent Android, every app), so it looks broken; use HOME
  then `am kill` to test a cold-start tap. The shell can't set the clock on
  a Play Store image; use Settings > Date & time.

- **`ACTION_DEVICE_IDLE_MODE_CHANGED` (Doze enter/exit) is broadcast with
  `FLAG_RECEIVER_REGISTERED_ONLY`** — a hard platform rule, not an OEM
  quirk — meaning it can *never* reach a manifest-declared
  `BroadcastReceiver` (like an app widget provider), only a receiver
  registered at runtime by a live process. Confirmed as dead code on a
  real emulator via `dumpsys activity broadcasts history` after a commit
  assumed otherwise; that commit was reverted.
- **The correct way to force a widget refresh across Doze is
  `AlarmManager.setAndAllowWhileIdle()`** targeting a manifest receiver
  directly, re-armed on every fire and on boot — confirmed via
  `dumpsys alarm` showing `device_idle=--` (no idle delay) vs. a normal
  alarm's real delay. Note `setExactAndAllowWhileIdle()` requires the
  `SCHEDULE_EXACT_ALARM` permission on Android 12+; the inexact
  `setAndAllowWhileIdle()` avoids that requirement entirely.
- **A freshly-installed Android app sits in the OS "stopped" state until
  first launched**, and stopped apps receive no broadcasts at all
  regardless of any exemptions — worth remembering before concluding a
  receiver is broken during fresh-install testing.
- **A stale midnight widget update was really two independent gaps
  stacking, not one bug:** the `DATE_CHANGED` broadcast can itself be
  deferred by Doze on an idle phone, and separately, opening the app
  wasn't forcing a widget redraw at all (it only fired on streak-value
  change) — so the natural fallback of "just open the app" did nothing
  either. Both needed fixing independently.

## Working across concurrent sessions (this repo specifically)

- **Multiple Claude Code sessions routinely edit `docs/index.html` and
  `CHANGELOG.md` concurrently, uncommitted, in the same working tree** —
  this is a normal, recurring occurrence in how this project gets worked
  on, not a one-off accident. Before staging or committing either file,
  check `git diff` for hunks that aren't yours (partial/patch-based
  staging, or a scratch-copy comparison against `HEAD`) rather than
  assuming the working tree only contains your own edits.
- **A real near-miss happened from this:** one session discarded its own
  uncommitted `docs/index.html` changes per user instruction; a different
  concurrent session had already read and built against that in-tree
  code, then found it "gone" and initially suspected corruption or an
  accidental revert. It was actually an intentional discard by a sibling
  session neither one knew about. Uncommitted work in this shared file is
  invisible and unrecoverable to other sessions the instant it's
  discarded — commit early, or don't assume another session's uncommitted
  state will still be there.
- **Idea numbers can collide between the brainstorm memory file and
  `IDEAS.md`.** Two sessions each assigned "81" to different ideas on the
  same day. Before assigning or building an idea by number, check
  `IDEAS.md` on `origin/main` for the highest number actually in use.

## Debugging tooling quirks (not app bugs)

- **`window.confirm()` returns `false` instantly in the Claude browser
  pane (and some other embedded browsers) without showing anything.** A
  button gated on `if (!confirm(...)) return;` silently does nothing
  there — it looked like "Leave this list isn't working." Stubbing
  `window.confirm = ()=> true` in tests hides it. New flows use an in-page
  confirmation instead (see the shared lists' `askLiveConfirm()`); older
  `confirm()` uses (e.g. deleting a personal list) still have this issue in
  such browsers.

- **The browser-pane JS-eval tool's context can see `window.*` bindings
  but not top-level `let`/`const` declarations from the page's own
  script.** An apparent "undefined variable" runtime error during live
  debugging has turned out to be this eval isolation, not an actual app
  bug — check this explanation before chasing a phantom bug when
  `javascript_tool` reports an undefined top-level `const`/`let`. When
  verifying UI changes live, driving the DOM directly with the actual
  production classnames/markup is more reliable than trusting
  synthetic JS-injected test data.
- **Testing `mergeBackupData()` live: go through the real Import Backup
  input, and include `favorites: []`, `collections: []`,
  `collectionMembers: {}` in the test file.** `mergeBackupData()` and
  `exportBackupData()` live inside `initApp()`'s closure, so the eval
  tool can't call them; and `importBackupFile()` silently rejects any
  file missing those three fields as "not a valid backup," so a
  hand-built fixture without them looks like a merge bug when the merge
  never ran. Also: clicking Export on the plain web build saves a real
  `find-a-talk-backup-*.json` into the repo root in the browser pane —
  stub `HTMLAnchorElement.prototype.click` or delete the file after.

## Cloud Functions / Firebase project

- **Shared lists (idea 57) are read-only to clients; all writes go through
  callables** (`createSharedList`, `setSharedListTalk`, `renameSharedList`,
  `setSharedListDisplayName`, `createSharedListInvite`,
  `previewSharedListInvite`, `joinSharedList`, `leaveSharedList`,
  `removeSharedListMember` in `functions/index.js`). Clients listen to
  `sharedListIndex/{uid}` (which lists I'm in) and each
  `sharedLists/{id}`. A client that loses read access to a list (removed,
  or list deleted) must drop it from the permission-denied error on the
  list listener — the `sharedListIndex` update is not a reliable signal:
  in the emulator, a `set(..., {merge:true})` with `FieldValue.delete()`
  on the index never reached the removed member's live listener, and the
  web SDK kept the stale map until reload.
- **Testing callables + rules end to end:** `firebase emulators:exec
  --only functions,firestore,auth --project demo-<anything>` with a config
  copy whose `emulators` block adds `auth` (port 9099). Run the test with
  the system `node` by absolute path — the standalone CLI's bundled Node 20
  can't run `.mjs`. Get ID tokens from the auth emulator's REST `signUp`,
  call functions at `http://127.0.0.1:5001/<project>/us-central1/<name>`
  with `{data: ...}`, and read Firestore REST with the user's bearer token
  to exercise rules (`Bearer owner` bypasses rules). For UI, serve a
  scratch copy of `docs/` whose Firebase module calls
  `connectAuthEmulator/connectFirestoreEmulator/connectFunctionsEmulator`
  with `projectId: "demo-..."`, on two origins (`127.0.0.1:PORT` and
  `localhost:PORT`) so two signed-in users don't share storage.

- **A function's Admin SDK access is per-service, not blanket.** The
  functions' runtime identity (`322287724872-compute@developer.gserviceaccount.com`)
  needed `roles/datastore.user` to write Firestore (Stripe webhook) and,
  separately, `roles/firebaseauth.viewer` before `getAuth().listUsers()`
  worked (`auth/insufficient-permission`). Any new function touching a new
  Firebase service should expect an IAM grant, done by the user in
  Console → IAM (no `gcloud` installed locally, and Claude shouldn't change
  IAM itself).
- **Deploy targeted, not `--only functions`.** `firebase deploy --only
  functions:<name>,...` redeploys just the named functions; a bare
  `--only functions` redeploys every function in the codebase, including
  `stripeWebhook` and `verifyIAPPurchase`.
  **While `release-1.7.7` is unmerged this is mandatory, not just tidy**:
  production already has the nine shared-list functions
  (`createSharedList`, `joinSharedList`, `setSharedListTalk`, etc.) that
  exist only on that branch, so a bare `--only functions` from `main`
  aborts ("found in your project but do not exist in your local source
  code") and, in an interactive terminal, offers to delete them. Never
  confirm that deletion. Deploy by name (e.g.
  `--only functions:ledgerStatsDaily,functions:ledgerStatsRefresh`); once
  1.7.7 is merged to `main` this stops being an issue.
- **Functions run on Node.js 22** (upgraded 2026-09-23; Node 20 was being
  decommissioned 2026-10-30, after which nothing can be deployed on it).
  The runtime lives in two places that must agree: `engines.node` in
  `functions/package.json` and `functions[].runtime` in `firebase.json`.
  Check the Node deprecation schedule roughly once a year — the first
  warning appears in `firebase deploy` output months ahead.
- **New public HTTP endpoints must go through a Hosting rewrite** (see
  `firebase.json`, e.g. `/ledgerStatsRefresh`), served from
  `https://findatalk-28e26.web.app/...` — see the org-policy notes in
  `PROJECT_HANDOFF.md`. A scheduled function (`onSchedule`) needs no
  public access; the first deploy auto-enables Cloud Scheduler.
- **`firebase emulators:exec` needs a config that lists the `auth`
  emulator** — this repo's `firebase.json` only configures functions and
  Firestore, so testing anything that calls `getAuth()` needs a temporary
  config passed with `--config` (use a `demo-...` project id so nothing
  touches production).

- **Don't format dates with a locale in Cloud Functions code that also
  runs under `firebase emulators:exec`.** The CLI's bundled Node has slim
  ICU, so `new Intl.DateTimeFormat('en-CA', …).format()` returns
  `10/2/2026` instead of `2026-10-02` there (and `Date.parse` of the
  result is `NaN`). Use `formatToParts()` and assemble the string.

## Domain / DNS

- **One of GoDaddy's two nameservers silently served a month-stale zone.**
  From roughly 2026-09-04 to 2026-09-30, `ns04.domaincontrol.com` kept
  answering with the pre-migration zone (SOA serial 2026082100, GoDaddy
  parking IPs `15.197.148.33` / `3.33.130.190`) while `ns03` served the
  correct one (serial 2026090302, GitHub Pages IPs). The GoDaddy DNS panel
  showed only the correct records, and any resolver that happened to ask
  `ns04` sent visitors to a "this domain is parked" page — so the site,
  `data.json` refreshes, and deep-link verification files were broken on
  some networks and fine on others. Diagnose by asking each nameserver
  directly and comparing serials:
  `dig @ns03.domaincontrol.com +norecurse findatalk.com SOA` vs `@ns04`.
  Fixed by making any trivial edit in the GoDaddy DNS panel (the `www`
  TTL), which published a new serial (2026093001) that both nameservers
  picked up within a minute. Public resolvers can disagree with each
  other briefly afterward while caches expire (600s TTL) — that part does
  clear on its own; a nameserver-level mismatch does not.
  `.github/workflows/uptime.yml` now checks every delegated nameserver
  individually every 10 minutes and opens a GitHub issue on a mismatch.
  `curl --resolve findatalk.com:443:185.199.108.153 https://findatalk.com/`
  confirms GitHub Pages itself is fine regardless of DNS.


## Streak salvage vs. cloud/backup merge
- `mergeStreakData()` never trusts a cached `count`; it rebuilds it by walking consecutive days in `activeDays`. A streak salvage (idea 70) intentionally leaves the missed day out of `activeDays`, so any sync pull recomputed the count as 1 and silently undid the salvage for signed-in users (reported: pill showed "Day 1" after a successful save). Fix: the streak object carries `bridgedDays` (the forgiven day), unioned in merges, and `recomputeStreakFromActiveDays()` walks through bridged days without counting them. Any new code that rebuilds streak count from `activeDays` must honor `bridgedDays`.

## Local notifications: wording can't change for one occurrence
- Capacitor LocalNotifications fixes a notification's text when it is scheduled, and a repeating `schedule.on` trigger can't skip or reword a single occurrence. There is no "decide the text at delivery" hook on either platform. To give the daily reminder different wording on General Conference days (idea 87), `dailyReminderPlan()` swaps the single repeating reminder (id 1) for a stand-in set from 28 days before conference Saturday until the app is next opened after conference Sunday: five weekly Monday–Friday repeats (ids 22–26) plus up to 40 individually dated weekend reminders (ids 200+, running 12 weeks past conference so a long absence doesn't go silent). The plan's `signature` is compared on every foreground so it is only rescheduled when it actually changes. Any code that cancels "the daily reminder" must cancel all of these ids — use `cancelDailyReminder()`, never id 1 directly.
- `setupDailyReminder()` used to schedule unconditionally at launch, which re-armed a reminder the user had switched off. It now checks the saved off switch first.

## iOS widget layout gotchas
- `widgetFamily` is a read-only environment value, so a widget view can't be forced into "small" from a test harness; and on iOS 17+ the system adds its own content margins (about 16pt a side), leaving a small widget roughly 110–125pt of usable width. `minimumScaleFactor` did not reliably shrink a multi-line `Text` there — it truncated instead. Size text explicitly per family. `ViewThatFits(in: .horizontal)` also did not drop a too-wide single-line `Text` in favor of an `EmptyView`; the text wrapped instead.

## Fresh git worktrees can't build native until Capacitor is synced
- A new worktree is missing the generated `capacitor-cordova-android-plugins` module and the iOS package symlinks, so `./gradlew assembleDebug` and `xcodebuild` fail with confusing missing-project errors. Run `npx cap sync android` / `npx cap sync ios` first; it changes no tracked files.

## Study plans / list order (idea 88)

- **`mergeBackupData()`'s member merge is a set union and silently drops
  order.** `collectionMembers[id]` is an ordered array, but the merge
  rebuilds it from a `Set`, so a reorder on one device never reached
  another. Order therefore has its own LWW timestamp,
  `collectionOrderUpdatedAt[id]`, bumped only by an explicit reorder
  (adds append and don't touch it). On merge: newer incoming order wins,
  with local-only talks appended in their local order; otherwise local
  order stands with incoming-only talks appended.

- **Plan reminders can't keep a generic daily fallback without
  double-firing on iOS.** Plan reminders are dated one-shot
  notifications (ids 300-339, one per day for the next 40 days, each
  worded assuming no further reads), so after the window they stop until
  the app is opened. Checked @capacitor/local-notifications for a
  recurring generic fallback that starts *after* the window: on iOS a
  repeating trigger is either `on` (a calendar trigger that begins
  matching immediately, so it would fire alongside the dated ones) or
  `at` (converted to a time-interval trigger; `every` is ignored, so it
  can't repeat daily). Only Android's `at` + `every: 'day'` would start
  late, and one platform-only fallback isn't worth the divergence. Same
  trade idea 87 accepted; the window is refilled on every foreground
  (`refreshDailyReminderPlan()` compares a signature of the bodies) and
  after every local save (`scheduleReminderRefresh()` off
  `onLocalDataChanged`).

- **A shared plan's per-member anchor is derived, not stored.** Date-plan
  math needs "talks done when the goal was set", which differs per member.
  `activePlan('live:<id>')` builds it from the owner's anchor date/total plus
  how many of *that member's* `planCredits` carry a date before the anchor
  date, so owner edits never make anyone behind. Only the member's reminder
  choice is kept in `collectionPlans['live:<id>']`. Because shared lists load
  asynchronously, `mergeBackupData()` accepts `live:` credits without needing
  the list loaded (it only rejects an older round).
- **`removeMemberInTx` needs the progress doc read first.** Firestore
  transactions require every read before any write, so callers
  `await tx.get(progressRef(listId))` and pass the snapshot in; the leaver's
  count is dropped and `planTogether` recomputed in the same transaction.

- **Don't move the dragged row's element in the DOM during a pointer
  drag.** `wireOrderDrag()` first reordered rows with `insertBefore()` while
  dragging; re-parenting the grip's ancestor drops its pointer capture in
  desktop browsers, so the drag died after one step (worked in no real
  browser test until Brad tried it). It now drags with `transform` and
  only reorders on release.

## Local notification budget (iOS caps pending notifications at 64)

iOS keeps only 64 pending local notifications and silently drops the rest; Android has no practical cap. Everything scheduled counts: the Talk of the Day reminder (1 repeating trigger normally, but ~5 weekday triggers plus dated weekend ones, about 25, through the General Conference lead-in and an 8-week tail), the Study plan reminder (up to `PLAN_REMINDER_ID_COUNT` = 14 dated ones, IDs 300+), Come, Follow Me (1), streak at-risk/salvage (0-2), plus transient new-conference and milestone ones. Talk of the Day and the plan reminder used to be one schedule that never stacked, with 40 plan days; once they became independent that stacked to ~88 in the conference stretch. Keep the sum of the worst cases under 64 if you add schedule length. Old builds scheduled 300-339, so `cancelPlanReminder()` still clears 40 IDs (`PLAN_REMINDER_CANCEL_COUNT`).

## Reminder code scoping

`scheduleWeeklyCfmReminder()` and the reminder helpers (`readPref`, `readTimePref`, `getCfmReminderTime`) sit in a different scope from the daily-reminder code that is a few thousand lines lower, so a helper declared with the daily code is a ReferenceError inside the Come, Follow Me scheduler. It threw inside a try/catch that swallows errors, so the switch kept working and the notification never scheduled. The helpers now live beside `WEEKLY_CFM_ENABLED_KEY`. The reminder switch handlers log swallowed errors with `console.warn`; check there first.

## Manual read marks (read vs. verified read)

`readKeys` still means "shows a Read checkmark" and now includes manual marks. A read is **verified** when `visitCounts[key] > 0` or it's in `readKeys` without a `manualReads` entry (old reads predate visit counts). Everything earned — badges, the support/rating milestone asks, the TOTD calendar check, the read-log backfill — must use `isVerifiedRead()` / `verifiedReadCount()`, never `readKeys.size`. Study-record displays (Conference Talks Read, All Your Reading, Read/Unread filters, plans) use `readKeys`.

Unreads sync through `readUpdatedAt` (a timestamp per key, same `mergeTimestampedSet()` as favorites). `markRead()` and `setManualRead()` both stamp it; without that, another device's union re-adds an unread. `manualReads` entries are pruned after a merge for keys no longer in `readKeys`.

Gotcha: `refreshCount()` → `resetListPaging()` clears `listSelection` (and the CFM equivalent) without unticking the boxes, so any action that calls `onNeedRefreshCount` leaves ticked boxes with an empty selection. The bulk Mark Read handlers call the bar's own clear function afterwards for that reason.

## Devotional sources (idea 93)

- **`TALKS` is conference-only; anything that looks up a talk someone
  opened needs `DEVO_TALKS` too.** `loadPendingRead()` searched only
  `TALKS` through 1.8.6, so a devotional or magazine read was silently
  dropped if the app was killed while the person was away reading.

- Data: `docs/data.json` has `devotionals` (`[title, speaker, year, month, key, sourceId, sitePath]`) and `devotionalSources`. `node scripts/gather-devotionals.js <cache-dir>` lists every devotional (titles/speakers only). **Don't use its merge mode (`... docs/data.json`) on live data:** it rewrites the array in sorted order, which breaks the append-only rule below. `scripts/watch-new-talks.js` appends only the new rows. Keys are `year|month|<source>.<slug>`, which passes the server's `cleanTalkKey` regex.
- Month `00` means "year only" (older Young Adult bundles). Christmas is stored as month 12 even though its URL path says 11 — always open `talk[6]`, never rebuild the URL.
- Shared-list links: devotional positions start at `DEVO_LINK_OFFSET` (200000) so conference positions never shift. `devotionals` is append-only for that reason; never reorder or delete entries.
- `cacheIsCurrent` requires `devotionals`, so a pre-1.8.5 IndexedDB cache is refetched. Older app builds ignore the new arrays and skip devotional entries in shared links.

## Automatic new-talk check (scripts/watch-new-talks.js)

- **The Church's study content API is gone.** `/study/api/v3/language-pages/type/content?uri=...` returns 404 for every URI as of Dec 2026. The public `/study/...?lang=eng` page HTML has the same fields: tiles are `<li data-content-type="...">` with the speaker in `...__meta--primary">` and the title in `...body__title">`. The author is in the page's JSON-LD (`mainEntity.author`). `gather-devotionals.js` now reads pages and still accepts the older `class="list-tile"` markup.
- **On a conference contents page the tile type does the filtering.** `general-conference-talk` is a talk; `general-conference-business` covers sustainings and reports, which the app never lists. `general-conference-session` tiles head each session, and their slug (`saturday-morning-session`, etc.) gives `sessionLookup`. Rebuilding October 2026 from the page reproduced the existing 37 talks and sessions exactly.
- **Callings are carried forward from the speaker's latest `roleLookup` entry, which can be stale.** In the October 2026 test, Clark G. Gilbert (newly an apostle) and Sean Douglas (newly in the Presiding Bishopric) came out wrong. First-time speakers get no role. The PR description flags both cases for a hand check.
- **The workflow (`.github/workflows/new-talks.yml`) can't open pull requests with this repo's default Actions settings.** "Allow GitHub Actions to create and approve pull requests" is off. When it's off, the workflow still pushes `auto/new-talks` and opens an issue labeled `new-talks` with a compare link. It never force-pushes over an open PR whose latest commit isn't the bot's, so hand edits survive.
- **Christmas-season Talk of the Day (Dec 1–25 from 2027) names devotional keys** (`2025|12|xm.13holland`) that the widgets' talk list doesn't hold. `mirrorTalksToNative()` therefore also sends `scheduleTalks` (`key -> [title, speaker]`) for every devotional key in the schedule, and both widgets (and Siri) fall back to it when a scheduled key isn't in their talk list. The widgets' own fallback algorithm (used only when there is no mirrored schedule) does not implement the Christmas season. Builds from before this change also fall back to it, so they show a conference talk on those days. `functions/totd.js` resolves devotional keys too, but the ledger only gets that after a `firebase deploy --only functions`.

## Church magazines (scripts/gather-magazines.js, idea 94)

- Run `node scripts/gather-magazines.js <cache-dir>` for a review report (`<cache-dir>/_report.json`, every kept and dropped article with the reason), or add `docs/data.json` to append. It only appends rows whose site path isn't already there, so rerunning it each month adds new issues safely. The current and future months are never cached, so new issues get picked up.
- Issue pages are `/study/{ensign|liahona|new-era|ftsoy|friend}/YYYY/MM`. FSY's path is `ftsoy`, not `for-the-strength-of-youth`, and the New Era has no `/study/magazines/` index page, though its issue pages work. Tiles are in the page's escaped RSC data (`<a href=... class=\"list-tile\"`); unescape first.
- **Issue tiles often leave the author blank, even for apostles** (every Liahona leader article since 2021; many older First Presidency messages). The byline is only on the article page: `<div class="byline">`, plus `author-name`/`author-role` in newer issues. So every untagged tile gets opened (about 20,000 pages for the full archive, about 2 hours at 3 requests at a time). The cache keeps each `<article>` gzipped, so changing a rule reruns in seconds without fetching again.
- Conference issues are spotted as five or more tile titles matching conference talks, not by month: 1971–73 Ensign conference reports weren't in May/November.
- "Adapted from" notes take many forms: "Taken from an address delivered in October 1993 general conference", "Adapted from “Family Councils,” Liahona, May 2016", or just a quoted title. A quoted title is checked against conference titles. The BYU check must exclude "Brigham Young University–Hawaii/–Idaho/–Pathway" in either word order, and "worldwide devotional" alone also matches "BYU–Pathway Worldwide devotional".
- A byline's calling decides first. With no calling, the author must have spoken in conference by that year, so Dallas N. Archibald's 1990 article (before his 1992 call) is out. Names come from scanning the byline for known conference speakers, which handles "From a personal interview by X with Elder Y" and "A Message from President Z".
