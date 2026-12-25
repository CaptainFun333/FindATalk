# Decisions

A short log of the *why* behind choices that aren't obvious from the code or
the changelog. This is not a changelog (see `CHANGELOG.md` for user-facing
changes) and not the full architecture history (see `PROJECT_HANDOFF.md`) —
it's the middle layer: enough context that a future session (or future you)
doesn't re-litigate a call that was already made on purpose.

Grouped by how much it matters — business/strategic calls first, then
feature-scope tradeoffs, then minor/cosmetic tuning — newest first within
each group. See `CLAUDE.md` for when to add to this file; add a new entry
under whichever group it belongs in, not just at the top.

---

## Strategic / business

- **2026-09-30** — Uptime monitoring runs as a GitHub Action in this repo
  (every 10 minutes, alerts by opening a GitHub issue) rather than a
  third-party service like UptimeRobot, because the failure that prompted
  it — one of two nameservers serving a stale zone — is only caught by
  asking each nameserver directly, which hosted HTTP monitors don't do.
  Two failures 90 seconds apart are required before alerting, and the
  run stays green so GitHub doesn't also email on every failed run.
  Moving DNS hosting off GoDaddy's nameservers to Cloudflare (free,
  DNS-only / not proxied, GoDaddy staying the registrar) was considered
  and deliberately deferred: the stale nameserver was fixed by
  republishing the zone, and the monitor now catches a recurrence within
  minutes. Revisit the Cloudflare move only if GoDaddy's nameservers
  cause another problem.
- **2026-09-14** — Monetization model is "free forever" with optional
  donations, not a paywall or subscription — a native IAP tip jar was
  added as one more way to give, not a gate on features. This reverses an
  earlier same-session plan to relaunch Android as a separate paid app,
  rejected because Google Play doesn't allow converting an already-free
  listing to paid, it would have restarted the 14-day closed-testing
  period, and it would have fragmented the install base across two
  listings. Kept here for context in case a paid model is ever
  reconsidered.
- **2026-09-17** — Idea 67's original donation plan (external Stripe
  Payment Links opened from Settings) was built, then abandoned mid-build
  once App Store/Play Store review research suggested it likely wouldn't
  pass compliance. Redirected to native in-app purchase (StoreKit 2 / Play
  Billing) for in-app tipping; the Stripe webhook/Payment Links work was
  repurposed instead as a separate, web-only `donate.html` page that isn't
  part of the bundled native app.
- **2026-09-17** — Only the 5 one-time tip tiers ($2–$25) were wired into
  the native IAP tip jar; the 5 annual-subscription tiers were
  intentionally left unbuilt for a later pass, since subscriptions need
  materially different handling (renewal/status tracking, a different
  verification path, a separate Play Billing product type) rather than
  being a drop-in extension of the one-time flow.
- **2026-09-19** — Donation-ask prompts (reading-count milestones + New
  Year nudge) were built and committed, but held locally rather than pushed
  to `main`, until a version past 1.7.1 ships — so the asks don't land on
  users mid-cycle of an already-shipped version's bug fixes.
- **2026-09-18** — iOS 1.7 was fully pre-flighted and version-bumped, but
  the actual App Store submission and IAP review request were deliberately
  left for a later, deliberate step rather than auto-submitted.
- **2026-09-18** — The Android APK build for the native IAP tip jar is
  being held back deliberately until other in-progress work is ready to
  ship in the same build, so the app isn't submitted piecemeal.
- **Earlier** — Domain migration: Phase 1 (web app live on FindATalk.com)
  shipped; Phase 2 (transferring the registrar itself to Bluehost) was
  cancelled — staying on GoDaddy for the registrar going forward.

## Feature scope & UX tradeoffs

- **2026-10-02** — The ledger's daily-readers calendar publishes raw
  per-day counts (even 1 or 2) rather than applying the 5-person minimum
  the "Loved by the community" stats use. That minimum exists so a small
  group's reading taste isn't exposed; here the talk is the publicly
  featured Talk of the Day and the count names no one, and with ~24
  accounts a minimum would blank almost every day of a calendar whose
  whole purpose is tracking growth. Each day's featured talk is stored
  the first time it's computed and never recomputed, because the pick
  depends on how many talks `data.json` holds — a data update would
  otherwise silently rewrite which talk past days show. The counts cover
  signed-in accounts only; an anonymous per-day counter in the app (idea
  84) is queued for the release after 1.7.7 rather than rushed into a
  build already in Apple review.
- **2026-09-23** — The ledger's cloud stats are computed server-side by a
  Cloud Function (Admin SDK) into one public-read `stats/ledger` doc,
  rather than by a scheduled GitHub Action, because the Action would need
  a Firebase service-account key and this project's org policy is already
  hostile to public/keyed access (see the Domain Restricted Sharing notes
  in `PROJECT_HANDOFF.md`). Deliberately aggregate-only — counts of
  accounts, reads, and supporters, never per-user data and never dollar
  amounts — since the ledger URL is public even though it's unlinked and
  `noindex`. Recalculated daily, plus a throttled on-demand refresh
  (once per 10 minutes) so a button-mashing visitor can't run up
  Firestore reads.
- **2026-09-22** — My Stats' standalone modal was retired the same day it
  shipped: once its content sat one tap behind the new "Your FindATalk"
  panel (below), almost every number it revealed was already visible at
  the panel's own root, making the extra tap-through pure friction. All
  six numbers now render directly in the trophy panel instead. This also
  surfaced a real duplicate: the panel's "My Badges" button and My Stats'
  own "N badges earned — View My Badges" link both opened the identical
  modal from the same screen — resolved by keeping only the informative
  summary link and dropping the bare button. Reads & Rereads was demoted
  from its own big-number cell to a `.stats-context-row` paired directly
  with Most-Read Talk, under a shared "Reading Activity" label — both are
  about *what/how much* was read, distinct from the toggle cells above
  (*how many different* talks, *how consistently*).
- **2026-09-22** — Split Settings: My Badges, My Stats, and Support the
  App moved to a new "Your FindATalk" panel behind a new top-left button,
  leaving Account/Appearance/Notifications/Help/Account & Data/Backup in
  Settings. Settings had grown to 9-10 sections and mixed two different
  kinds of content — set-once preferences vs. things worth revisiting —
  so the split follows that real seam. Only the new button gets visual
  weight (filled accent-fill circle); the Settings gear stays exactly as
  subtle as before, per explicit direction not to make Settings itself
  more prominent. (My Stats was later folded directly into this same
  panel the same day — see the entry above.)
- **2026-09-22** — The support-ask that used to fire once every January
  ("Happy New Year!") now fires December 18–31 instead ("Merry
  Christmas!") — the read is that people are more generous around
  Christmas than New Year's Day. The window runs through Dec 31, not just
  to Christmas Day, since the actual deadline being urged is "before the
  year is out" and the days between Christmas and New Year's are
  themselves a real second wave of year-end giving. A window (not a
  single date) was kept deliberately, same reasoning as the original
  all-of-January range: this only fires from a foreground check, never a
  push notification, so a single fixed day risks missing anyone who
  doesn't happen to open the app that exact day. A related idea — pinging
  someone who's *already* given this year to buy next year's badge early,
  as a "Christmas gift" — was considered and explicitly rejected: it would
  need a new exception to the "one star per real calendar year" badge
  rule and risked colliding with the existing annual-renewal webhook
  trigger, for a segment `isActiveSupporter()` already correctly mutes.
- **2026-09-22** — The "don't lose your streak" nudge notification is now
  cancelled the instant a talk is opened, instead of after a short
  read-confirmation delay — Android can suspend JS timers the moment the
  app backgrounds, so a delay-based cancel wasn't reliable. Accepted
  tradeoff: a stray accidental tap can suppress that night's reminder;
  judged cheaper than the false-alarm problem it replaces.
- **2026-09-22** — Recently Viewed history and earned badges are
  deliberately excluded from cloud sync and backup, confirmed as a
  preference rather than a gap to close — re-earning a badge on each new
  device is wanted, not something to fix.
- **2026-09-16** — Badge celebration modals no longer replay for badges
  already earned when signing into a new device with existing cloud data —
  new devices now silently backfill already-met thresholds instead of
  celebrating them as "new," since replaying old achievements adds no
  value.
- **2026-09-15** — Renamed Home's "Find Another" / "Show a List" buttons to
  "Find a Talk" / "Show Matches" — the onboarding tour already said "Find a
  Talk" (mismatching the live button), and "Show a List" collided with the
  unrelated My Lists (saved collections) feature. Reused existing in-app
  vocabulary ("draw," "matches") instead of inventing new terms.
- **2026-09-15** — Shared talk links now route through
  `findatalk.com/?talk=<key>` instead of linking straight to Gospel
  Library, so a shared link carries FindATalk attribution — Gospel Library
  stays one tap away via "Open This Talk."
- **2026-09-15** — The "today done" lit/checkmark treatment was
  deliberately kept off the Android/iOS home-screen widgets, staying
  text-only. Beyond the build cost (three separate surfaces — CSS,
  Android XML/Java, iOS SwiftUI), it was rejected partly on principle: a
  widget-only checkmark would nudge people to open the app just to check,
  which is an engagement-driving withholding pattern nothing else in the
  app uses.
- **2026-09-09** — The "Most Read" sort deliberately reads from the
  unbounded `visitCounts` map rather than the capped `recentKeys` list, so
  a talk read many times but not opened recently still surfaces — a scope
  choice to make "most read" reflect true lifetime reads, not recent
  activity.
- **2026-09-08** — Of several layout options considered for long list
  names truncating on phone width (My Lists), only the simplest — stack
  the name onto its own full-width line — was shipped; the alternatives
  were deliberately left on the table for later, even though the shipped
  fix alone doesn't fully solve the longest names. Scope was narrowed to
  ship the simple fix first and revisit only if needed.
- **2026-09-08** — Android's hardware/gesture back button was shipped as
  its own scoped fix (idea 59) rather than being blocked on solving iOS
  too: iOS has no equivalent OS-level back-button convention, and enabling
  WKWebView's edge-swipe-back gesture alone wouldn't help since the app
  doesn't create real browser history entries. iOS edge-swipe was split
  off as a separate, still-open idea — noting that a future move to
  real `history.pushState`/`popstate`-based navigation could solve both
  platforms at once instead of two one-off fixes.
- **2026-09-22** — Streak "salvage" (missing exactly one day) continues
  the consecutive-day count on a second credited read the same day rather
  than literally backdating yesterday into the streak's `activeDays`
  history — `activeDays` also drives the "days active out of the last
  365" stat and gets unioned across devices on sign-in, so fabricating a
  day in it would have silently propagated a false activity record
  everywhere it syncs. Capped at once per rolling week and only for a
  single missed day (never two or more), so it stays a genuine save
  rather than a quietly looser definition of "daily." The standing
  recurring 8am reminder was deliberately left untouched — a second,
  purpose-built one-off notification (scheduled only at the moment a
  salvage is actually available) avoids the risk of the recurring
  reminder firing with stale copy or promising a save no longer on offer.
- **2026-09-22** — My Stats deliberately does not absorb My Badges — it
  shows exactly six numbers (unique reads, total reads, current streak,
  longest streak, days active, most-read talk) and links out to the
  existing My Badges modal via a single summary row instead of
  duplicating the badge list, so there's one authoritative badge display
  rather than two that could drift out of sync with each other. List and
  favorites counts were considered and deliberately left out of scope —
  spun into their own idea (showing a count on the Favorites/My Lists
  pages themselves) rather than folded in here, since those are page-
  level counts, not personal stats collected into a dashboard.

## Minor / cosmetic / secrecy

- **2026-09-18** — The hidden badge/palette unlocked by the star easter egg
  is deliberately never named in changelog, store listing, or email copy —
  keeping it vague is the point; naming it would spoil the discovery. Tip
  jar product icon colors follow the same rule: mapped only to the four
  public palettes (Brass, Rose, Slate, Sage), deliberately excluding
  Celestial so the secret palette's color doesn't leak outside the app.
- **2026-09-16** — The secret star easter egg's discovery threshold was
  lowered from 12 clicks to 5 — tuned so it still reads as a deliberate
  discovery rather than something an accidental double-tap could trigger.
- **2026-09-15** — Google Sign-In's consent screen showing the raw
  Firebase-generated domain (`findatalk-28e26.firebaseapp.com`) instead of
  "FindATalk" was deliberately not fixed — the real fix needs a custom
  Firebase Auth domain (DNS + config changes) and was judged low priority.
  Logged as a future idea rather than acted on.
- **2026-09-22** — Generated share-card images (talk, badge, Supporter,
  streak) render in whatever Appearance x Palette the sender's own device
  currently has set, **including the secret Celestial palette** — a
  deliberate exception to the 2026-09-18 rule keeping Celestial's colors
  off public-facing surfaces like the tip jar icons. Judged different here
  because a share card is personal (chosen by the person sharing it, not a
  neutral store asset) and the "why does hers look different" curiosity is
  the intended effect, not a leak to guard against.
- **2026-09-22** — The new share-compose review modal (edit-before-sharing,
  idea 71) is scoped to talk shares only, not badge/Supporter/streak
  shares — those three now attach a generated image too, but stay a
  single-tap instant share exactly as before, to avoid adding the modal's
  extra step everywhere at once. Could be extended later as its own call.
- **2026-09-22** — Share-card images have no "long-press to save" or other
  affordance on a platform/browser that can't attach a file to a share —
  they silently fall back to the existing text-only share instead. Chosen
  over a save-image fallback to keep the share flow's behavior simple and
  predictable across platforms, at the cost of some shares carrying no
  image at all on older/unsupported browsers.
- **2026-09-22** — Idea 74's page-title count only shipped on My Lists, not
  Favorites — Favorites already shows a real count ("Showing all 34
  talks") via its existing search/filter row, so a second number in the
  title would be redundant there. My Lists counts the number of lists
  themselves, not a sum of each list's own talk count — a talk can belong
  to more than one list, so summing would double-count it and show a
  number that doesn't correspond to anything real.
- **2026-09-23** — Idea 76's rating ask can't know whether someone already rated: neither Apple's nor Google's review API reveals that (or even whether the sheet appeared). So "stop asking once rated" is approximated locally — tapping Rate stops asks for good, Not now starts a 90-day cooldown, and there's a lifetime cap of 3 asks (matching Apple's own 3-per-year limit). The ask is shown to everyone, not only happy users, since Google discourages gating it and Apple forbids custom star forms. It skips any day another popup already showed; support asks and badge celebrations don't check that flag, so they win the day.
- **2026-09-23** — Adopted the mission/vision/values in `MISSION.md`. Statements stay open and inviting rather than naming the Church, though the app never hides its connection to it; they name "prophets, apostles, and leaders" because any inspired message is worth hearing. Deep-dive study and advanced search stay out of scope on purpose — FindATalk is the concierge to the Gospel Library, not a competitor to it.
- **2026-09-23** — Locked the final mission wording in `MISSION.md`: "FindATalk helps you draw nearer to Jesus Christ by hearing His voice through His inspired leaders, removing barriers to daily study so that a healthy habit becomes a joy and not a burden." Chosen over softer "ordinary day / without pressure" drafts because it leads with Christ (the stated measure of success) and names both accessibility and the daily habit.
- **2026-09-23** — Locked the final vision wording in `MISSION.md`: "A worldwide community of believers and friends hearing the Lord's servants daily, easily, and joyfully — rediscovering a talk they love or finding one they never knew — and coming back each day to be inspired by God's word." Says "believers and friends" (not "devoted members") so the person who does not yet feel devoted, who the app is built for, is included.
- **2026-09-23** — Shortlisted three taglines in `MISSION.md` (kept together rather than picking one): "Your daily word from the Lord's servants," "The message you didn't know you needed," and "Every day, something inspired." Each is meant for a different space, so the choice is deferred until adapting store, website, and About copy.
- **2026-09-23** — Recorded the four values (Simplicity, Accomplishment, Joy in being inspired, Open to all) with their reasoning in `MISSION.md` as the test for every future feature. Anything that pushes toward rigorous deep-dive study, intimidates the everyday member, adds guilt/comparison/pressure, or gates access is "not FindATalk" — this is also why an advanced search was held back.
- **2026-09-23** — Added a Mission tab (first tab, default view) to the ledger page that reads `MISSION.md` live, so the compass stays visible next to the changelog and decisions. `MISSION.md` is public via the repo, so it deliberately describes in-app surprises only vaguely.
- **2026-09-24** — Idea 77's store badges ship with the App Store side as plain "coming soon" text rather than waiting for Apple's approval or showing a lookalike Apple badge: Google Play is live now, and the Apple badge flips on later by filling in one constant (`APP_STORE_URL`) plus Apple's official badge file.
- **2026-09-26** — The rating ask's Rate button now opens the store listing directly instead of calling the in-app review API. A user reported tapping Rate and nothing happening, and neither store tells us whether its sheet appeared, so a guaranteed redirect beats a nicer sheet that can silently fail. iOS keeps the in-app sheet as a fallback only until `APP_STORE_URL` is set.
- **2026-09-27** — Apple rejected iOS 1.7.2 (Guideline 3.1.1) because the
  in-app Support modal's Yearly option sent people to the website's donate
  page. Store builds now hide the Frequency toggle entirely (one-time IAP
  tips only) and never reference the donate page, including in the
  Supporter badge share text; yearly giving stays web-only until annual
  IAP products are wired in.
- **2026-09-28** — The "Your FindATalk" share card deliberately leaves out
  Most-Read Talk: a streak or a read count says how much someone studies,
  but a most-read talk says what they're drawn to, which could be a
  sensitive subject — not something to broadcast by default. It's a new
  grid layout (`buildStatsShareCardBlob()`), not a reuse of the existing
  one-centerpiece badge/streak card function, since four numbers at once
  doesn't fit that shape.
- **2026-09-28** — The four personal-collection pages (Recently Viewed,
  Favorites, My Notes, a List's own page) get two independently-flippable
  sort buttons instead of four separate ones, since they cover two real,
  distinct orderings (when you added/favorited/noted it, vs. the talk's
  own conference date) that both deserve a reverse. "Conference Date"
  keeps its name with a flipping arrow rather than a full label swap, to
  avoid renaming a label already used identically across four pages;
  the activity-axis button does a full label swap ("Recently Favorited"
  ↔ "Oldest Favorited") instead, matching the tap-to-flip convention
  "Your FindATalk"'s own stat cells already use.
- **2026-09-28** — Idea 79's conference range is an explicit "Select a range" button that fills in checkboxes, not "two checked boxes means a range": the Conference filter is a real multi-select, and someone who wants just April 2024 and April 2026 would be silently surprised. The range fills from every conference, not only the ones currently shown, so it stays a true range when other filters change. The button label uses two-digit years ("Oct ’24 – Apr ’26"), falling back to years only on phones, because the half-width Conference field can't fit more.
- **2026-09-28** — Removed the `EdgeToEdge.enable()` call added in 1.7.6 and accepted Play Console's "Edge-to-edge may not display for all users" recommendation as a false positive: the call didn't clear that warning (R8 inlines it) and caused a new deprecated-APIs one, while the real layout is already correct. Play's "bitmap downsampling" note is also left alone because it points at library code. These changes plus optimized resource shrinking are held for a 1.7.7 build rather than cutting a release just for them.
- **2026-09-30** — Started recording the date of every credited read (idea 80) before any screen uses it, because read dates can't be recovered later: a "this year" count or a December year-in-review is only possible for reads logged from now on. No changelog entry until something visible ships, same as idea 68's counter.
- **2026-09-30** — Repointed the chastity-related search synonyms (chastity, adultery, affair, lust, etc.) from the Sexual purity topic to Morality: Sexual purity has only about 1 tagged talk against Morality's 169, so the old "did you mean" led almost nowhere. New synonym batches are also now checked so no new term makes an existing partial search ambiguous; "baptisms for the dead" and "member missionary" were dropped for that reason.
- **2026-09-30** — Backfilled read dates (idea 80) only where a day is in the streak's active days AND that day's Talk of the Day is marked read — not from the Talk of the Day calendar's checkmark alone, which only means the talk was read at some point and can appear on days the person never saw. Estimates are stored separately from real read dates so a future year-in-review can say "about," and the backfill runs once per device since active days only reach back 365 days.
- **2026-09-30** — Repointed the mental-health search synonyms (self-harm, PTSD, OCD, bipolar, eating disorder, self injury, counseling, therapy) from Mental illness / Mental health (2–3 tagged talks each) to Healing (~74), which those talks are already co-tagged with and where "trauma" and "illness" already pointed.
- **2026-09-30** — Repointed the anxiety and stress search synonyms (worry, worrying, anxious, social anxiety, panic attacks, burnout, overwhelmed) to Peace (~131 talks) and the depression ones (sadness, postpartum depression) to Hope (~80), since Anxiety, Stress, and Depression each have only 1–2 tagged talks; Balance (2 talks) was too thin for the stress terms. Suicide synonyms were deliberately left on the Suicide topic pending a more careful call.
- **2026-09-30** — Idea 80 shipped only the two yearly numbers (talks read, days studied) in a collapsed "Your Journey" section with a ‹ year › switcher, chosen by Brad over the other candidates (speakers heard, scriptures cited, topics, eras, rhythm, Talk of the Day follow-through) to keep Your FindATalk small. Brad chose to keep the whole section hidden until December 31, 2026 (moved from December 1 so the year-end reveal, idea 81, introduces it), while the data keeps collecting in the background. The December year-in-review card was deferred to idea 81. The year of tracking's start reads "At least N" talks, and earlier years are marked as estimates, because dates before tracking began are only partly recoverable. Pre-tracking active days are saved permanently so a past year's "days studied" doesn't shrink once the streak's 365-day history moves past it.
- **2026-09-30** — Idea 81's yearly "Check on your journey in [YEAR]" reveal will show only to people with at least 14 days studied that year, and only from December 31 through January 14. A reveal of tiny numbers would feel like a report card, and a recap of last year feels stale weeks into the new one. Anyone outside either still has Your Journey and its year arrows. Chosen by Brad.
- **2026-09-30** — Idea 82's reading pace divides total reads (rereads included) by calendar days since the first dated read, counting days without a read — the honest pace. It opens on the first average that's 1 or more ("About 1.4 a week," not "About 0.2 a day") and shows the year as "On pace for N a year" so it can't be read as a count already reached; both keep it a habit-building pace tracker rather than something that feels like a grade. Wording chosen after four mockups: "About" and "a day" (plain and warm), no subtitles.
- **2026-09-30** — Idea 82's start date is the earliest dated thing on record (read log and its backfill, estimated study days, streak days, badge/note/favorite timestamps), since no first-read date was ever stored. For long-time readers with nothing older than the 365-day streak window, it lands late and the average reads a little high — accepted for a fun pace tracker. Averages stay hidden until that span reaches 14 days.
- **2026-09-30** — Shared lists (idea 57) are one Firestore document per list that every member listens to, and every change goes through a Cloud Function; the app can only read them. That makes "Added by" impossible to fake, keeps two people editing at once from overwriting each other, and makes ownership hand-off atomic, at the cost of needing a connection to add or remove a talk.
- **2026-09-30** — Shared-list choices made at build time (user said "build it" without picking): any member can add or remove any talk (it's for families); sharing a list moves it rather than copying it, so there aren't two versions drifting apart; when the owner leaves, the longest-standing member takes over, and the last person out deletes the list. Invite links work once and expire after 7 days, since a forwarded link is the main abuse risk. The owner row says "List owner," not "Created this list," because ownership can move.
- **2026-09-30** — Shared lists require sign-in for everyone in them, because "Added by" needs to know who each person is. Notes, read checkmarks, and streaks stay private; only which talks are on the list, who added them, and each member's chosen display name (never email) are shared.
- **2026-09-30** — Leaving a shared list can keep the talks (per user request): the last person out chooses "Stop Sharing" (keeps it as their own list) or "Delete List," and anyone leaving a list others are still in can "Leave & Keep a Copy." Keeping the talks is the highlighted choice. The app leaves first and only then saves the personal copy, so a failed leave never leaves a duplicate behind.
- **2026-10-01** — 1.7.7 (both platforms, including shared lists) is built from a `release-1.7.7` branch and kept off `main`, because pushing `main` publishes the website immediately. iOS 1.7.4 was pulled from App Review (the five tip products were never attached to it) and 1.7.7 goes to Apple in its place; the Android release and the website update wait for Apple's approval so all three go out close together and nobody gets a shared-list invite their app can't open.
- **2026-10-02** — Added "most read" and "most favorited" talk to the ledger Stats tab as a trial run for the "Loved by the community" feature (idea 77). Counted by distinct signed-in members, not total reads, and hidden until 5+ people share a top talk, so no individual is identifiable. Computed in the daily stats function; takes effect after `firebase deploy`.
- **2026-10-02** — Extended the ledger "Loved by the community" block with most-read speaker, most-read topic, most-cited scripture book, most-added-to-lists talk, and total community study days. Same rule: distinct signed-in members, hidden below 5 people, aggregates only; takes effect after `firebase deploy`.
- **2026-10-02** — Ledger topic/scripture stats now include a "popularity vs. supply" version (how much more of members' reading goes to a topic or scripture chapter than its share of the library), because the raw "most-read topic" mostly reflects which tags the Gospel Library applies, not what members seek out. Scripture is shown by chapter, not book or verse (verses are too sparse at this size). Searches and filters are not tracked, so this is still inferred from reads.
- **2026-10-04** — Dropped the once-a-week cap on the streak salvage (reverses part of the 2026-09-22 entry): any single missed day can now be saved by reading 2 talks the day it's noticed. The streak exists to build a habit, not to cause anxiety, and a weekly limit punished exactly the people trying to get back on track. Accepted trade-off: a streak can now survive on every-other-day reading; "days studied" still only counts real days, so that number stays honest. Still one missed day only, never two or more.
- **2026-10-04** — Added a private Admin tab to the ledger (open `ledger.html#admin`, Google sign-in) for looking up one account's streak by email and forgiving missed days. It writes forgiven days to `streak.bridgedDays` rather than adding fake reading days, for the same reason the salvage does — the streak continues but "days studied" isn't inflated. The catch: app builds from before the salvage-sync fix ignore `bridgedDays`, so a forgiven streak only shows on the website until that person updates. The ledger's "aggregate-only, no per-user data" rule still applies to everything public; the admin functions check the caller server-side and log each change to `adminActions`.
- **2026-10-04** — General Conference weekend (idea 87): on conference Saturday and Sunday the Talk of the Day is replaced by an "Are you participating in General Conference today?" card, and **no Talk of the Day is assigned or recorded for those days at all**. Brad's reasoning: most people will earn the day by watching conference, the community should stay unified, and nobody should feel they have to go back through the calendar to catch up on a talk they "missed". "No" therefore draws a plain random talk, not a hidden Talk of the Day.
- **2026-10-04** — Conference days are worked out from the calendar (first Sunday of April and October, plus the Saturday before) rather than kept as a list of dates, so nothing has to be updated twice a year. If the Church ever moves a conference off that weekend, the rule has to change in four places (see ENGINEERING_NOTES.md).
- **2026-10-04** — The conference card's "Yes" counts as a study day for the streak (and as one of the two credits a streak salvage needs) but is not a "read": no talk is marked read and read counts, pace and journey totals don't move. "No" is not remembered — the question stays on the card all day so someone who watches a later session can still say Yes.
- **2026-10-04** — On the small iPhone widget the "GENERAL CONFERENCE" eyebrow is left off on conference days: at that size it wraps to two lines and the question gets cut off. The question itself names General Conference, so nothing is lost. The medium widget and Android keep the eyebrow.
- **2026-10-04** — The daily reminder's conference wording is done by temporarily swapping the single repeating reminder for a weekday-repeating set plus individually dated weekend reminders, starting 28 days before conference. Someone who doesn't open the app at all in those 28 days gets the ordinary wording on conference weekend; accepted, since the only alternatives were dropping the reminder on those days or a server push.
- **2026-10-04** — Reversed the 2026-10-01 hold: 1.7.8 (shared lists plus everything built since) goes to Android and `main`/findatalk.com now, without waiting for Apple to approve 1.7.7; iOS 1.7.8 gets queued behind it. Brad preferred getting the work live over keeping the three platforms in lockstep.
- **2026-10-08** — Held the October 2026 conference talks out of the Talk of the Day pool until 2027-01-08 (`TOTD_HELD_BACK` in `docs/index.html`, mirrored in `functions/totd.js`). Installed widgets only know their bundled talk list and iOS review is slow, and adding talks re-partitions the daily cycle, so the app and widgets disagreed. Remove the hold once builds with the talk-list mirror are live.
- **2026-10-19** — Study plans (idea 88): a talk counts toward a plan only if it was already in the plan, and the plan had started, when it was read. A separate brass "Plan" chip tracks that; "Read ×N" is untouched. Reads before joining simply aren't credited until the talk is read again, so adding talks you've read before never fakes progress.
- **2026-10-19** — Study plans: the question about added talks ("keep your finish date or your pace?") is asked on the plan's own page the next time it's opened, not at the moment of adding, so adding stays one tap and several adds give one question. It only appears when the rounded pace label would change; otherwise the plan quietly re-anchors. Progress copy never says "behind" and is never red; a plan that has slipped shows "Adjust your pace?" instead.
- **2026-10-19** — Study plans: pace-per-week plans count weeks from Sunday (matches the Sabbath-week rhythm of Come Follow Me). Stopping a plan leaves a small "stopped" record rather than deleting it, so the stop syncs to other devices and old progress can't come back if the plan is started again.
- **2026-10-19** — Study plans: the finish badge lives on the list's page, not in the trophy drawer, and isn't counted in the stats card. It belongs to the list (delete the list and it goes), and finishing shows no celebration popup so it never stacks with other modals — the list header simply becomes the badge, with Share and Start it again.
- **2026-10-19** — Study plans: the plan reminder replaces the Talk of the Day reminder instead of adding a second ping (one notification a day). A day where no reminder plan needs a read, and conference days, keep the usual wording. The cost is that plan reminders are dated one-shots that run out after 40 days if the app is never opened; no cross-platform generic fallback exists (see ENGINEERING_NOTES), same trade as idea 87.
- **2026-10-19** — Shared study plans: each member's finished-talk count is stored server-side in a doc no client can read, and the list only ever shows the group's combined total ("Together: N reads"), never who is ahead. Members' own progress and badges stay in their private data; only the owner can change order, pace, or start the plan again. Leaving with a copy turns the plan into a personal one (same goal, chips, badges) so nobody loses their progress by leaving.
- **2026-10-20** — My Lists gets a "My order" sort that is opt-in (the default sort doesn't change) and is remembered once chosen. Shared lists stay in their own group above personal ones, since a shared list's position is one person's preference and shouldn't be synced or imposed on others.
- **2026-10-23** — Study plans are switched off everywhere (`STUDY_PLANS_ENABLED = false` in `docs/index.html`) until the feature is better developed, rather than removed: saved plan data, syncing and the My order sort stay, so turning it back on restores everything. Brad wants the whole feature, including accountability sharing (idea 89), ready before it returns.
- **2026-10-23** — Idea 89: parents and class leaders may see a member's plan progress only through opt-in, one-to-one sharing that the member grants and can stop at any time (just done/total and last-read day, never a ranking). This relaxes idea 88's "combined number only" rule for consented viewers; it stays no-guilt because a leader never sees who hasn't shared.
- **2026-10-23** — Idea 90 (sign-in nudge): at a Talks Read badge the pitch is a box inside the badge celebration that's already open, not its own pop-up, so it never stacks with the celebration or the support ask that follows it (tapping its Sign In skips that support ask once; it comes at a later milestone).
- **2026-10-23** — Idea 90: "Don't ask again" appears only from the second ask on, since someone seeing the first ask may still be exploring; asks are at least 30 days apart with a lifetime cap of 3, and the reminder row in Your FindATalk only appears after the first ask, so nobody can opt out before seeing the pitch once.
- **2026-10-23** — Idea 89 age model: full buddy sharing for 13+ (including teachers and leaders viewing teens); under-13 sharing is parent-initiated only, with the parent as the only viewer; under-13 sharing with teachers/leaders is out until verifiable parental consent is sorted with a lawyer. Brad's under-13 children already have accounts, which counts as COPPA "actual knowledge", so the privacy policy's "we do not knowingly collect children's information" has to be rewritten before the next release. We store an age band, never a birthdate.
- **2026-10-23** — The new children's-privacy text is held until the whole idea-89 build ships. Brad's two under-13 children deleted their accounts so the current policy ("we do not knowingly collect children's information") is accurate in the meantime; they sign back in only after the age screen and parent-linked accounts exist. Publishing the new text early would describe under-13 accounts the app can't yet support properly and could prompt store-form questions.
- **2026-10-23** — Study plans ship in two parts: Part 1 (the plans themselves, already built) goes out first once tested, and Part 2 (opt-in oversight of someone else's progress) follows after the age-permissions plan is settled. Part 1 doesn't depend on the children's-privacy questions, so it shouldn't wait for them.
- **2026-10-23** — Tabled idea 89 (watching someone else's study-plan progress). Study plans stay as built: personal progress plus the shared-list combined "Together" number, nothing per-person. Reason: after the children's-privacy research (and an online AI lawyer's reply), anything involving under-13s needs a real COPPA verifiable-parental-consent method, which is more cost and friction than a free hobby app should take on; the 13+-only version wasn't worth shipping without it. The specs stay in `specs/` for later. Brad's children's accounts remain deleted; revisit the privacy policy's children's section only if accounts for under-13s are ever supported.
- **2026-10-23** — Talk of the Day is now a published schedule (`totdSchedule` in `data.json`, one talk per date) that the app, both widgets, the Siri shortcut and the ledger look up, instead of each recomputing it. The old algorithm depends on the talk count, so every new conference changed picks and the widgets (which only know a mirrored/bundled list) drifted from the app. Days before today+7 are frozen when the schedule is regenerated, so a conference only affects dates a week or more out. Ships in 1.8; the 2026-10-08 hold stays as the fallback for builds before that.
- **2026-10-23** — Accepted that builds before 1.8 can still show mismatched Talk of the Day. Builds 1.7.8 and earlier keep mismatching until users update (the schedule doesn't reach them). 1.7.9 matches through the 2027-01-08 hold, but has a timing gap (it mirrors freshly fetched talks to the widgets a launch before the app uses them) that only bites if a conference is added before 1.8 is live. 1.8 (the published schedule) is committed to ship before April 2027, so that gap should never be hit.
- **2026-11-06** — Talk of the Day and Study plan reminders are now two independent notifications (own switch and time), reached from a second-tier Notifications screen in Settings. Before, a plan's reminder silently replaced the Talk of the Day text on one schedule, so nobody could tell which they'd get and nobody could have both (say, morning Talk of the Day and an evening plan nudge).
- **2026-11-06** — One study plan reminder covering every included plan, not one per plan. Per-plan schedules would burn through iOS's 64 pending-notification cap and make Settings far busier; the existing combined wording ("furthest behind, plus N more") already fits a few plans. The plan reminder offers three cadences: days a talk is due (default), only when behind, and a weekly summary.
- **2026-11-06** — Plan reminders now say nothing on days with nothing to say, instead of falling back to the Talk of the Day text, since the separate Talk of the Day reminder already covers that. Existing users who had plan reminders replacing Talk of the Day are migrated to plan-on, Talk-of-the-Day-off at their old time, so what they receive doesn't change.
- **2026-11-16** — Packed list links use a URL-safe 64-character alphabet (A-Z a-z 0-9 - _) rather than strict base-62, with a leading width digit. The library is now ~4,091 talks, just over 62^2 = 3,844, so base-62 would need 3 characters per talk; base-64 fits 2 until 4,096 and then moves to 3 automatically. Packed links don't open a list in app builds from before this change, so hold shared campaign links in the old `list=` form until the new build is out.
- **2026-11-16** — Manual read marks: a user who played a whole Gospel Library session only got credit for the first talk, so people can now mark talks read or unread themselves (long press / right-click, or tick boxes and "Mark Read"). The split is "study record vs. earned": manual marks show the Read checkmark and count for lists, plans and Unique Talks Read, but never touch the streak, visit counts, read log, badges, the community counter or the Talk of the Day calendar. That keeps the streak honest without limiting how people study. Unreading never reverses credit already earned.
- **2026-11-16** — One 60-second rule replaces the 10-second Read and 60-second streak thresholds. A talk stays "Opened" until it counts, so a Read checkmark always means the streak counted. The old 10-second Read credit was the source of "it says Read but my streak didn't move".
- **2026-11-16** — Rejected for manual marking: a "did you finish these too?" prompt on return, an optional date picker, and a second checkmark style for manual reads. Marking is already deliberate (long press or ticking boxes), so the extra UI wasn't worth it. A manual mark stores the day it was made, silently. Streak rules are unchanged.
- **2026-11-16** — Manually marked talks count toward "talks read" in Your Journey (dated the day they were marked) but not "days studied", which is a streak-side number built from credited reads. Marking a talk read doesn't mean you studied on that day, and counting it would let the "days studied" figure be padded.
- **2026-11-18** — A shared list that is a study plan is shared as a plan automatically (no toggle): sharing a plan means sharing the plan. The link carries the goal, either the finish date or the pace, and never progress. Both are carried so a date plan can be offered as-is; a past date is preset anyway and the receiver is asked to pick a new one. "Add as a Plan" makes the list first, so cancelling the plan dialog keeps the list.
- **2026-11-25** — Search Citations (idea 91): suggestion chips were tried in the mockup and dropped on purpose — the placeholder hint does the teaching. Cited talks are searchable by title and speaker. A first name alone ("Alice") can match a different footnote that contains it; accepted because the matching footnote is always shown highlighted in the badge panel. Placeholder uses the shorter "Scripture, hymn, book, author, talk" at 14px because the longer hint clipped on a phone-width input.
- **2026-12-08** — Devotional messages (idea 93, planned, not built) get their own "Source" checkbox filter, not a Session choice or an advanced search window: they are not conference sessions, and a hidden window would go unfound. Menu labels follow the ticked sources, and they are stored apart from conference talks so installed apps and shared links keep working.
- **2026-12-08** — Remote pop-ups (idea 92) ship first in their own build, ahead of devotional sources: they are small, and shipping early gives a chance of offering a New Year study plan.
- **2026-12-08** — Devotional sources (idea 93) were built into 1.8.5 before it shipped, at Brad's call. Devotionals live in their own `devotionals` array, not `talks`, so Talk of the Day, widgets, Siri, shared-list positions and the Whole Library badge stay conference-only. Talks whose speaker could not be found (9 early Young Adult talks) were left out rather than shown unattributed.
- **2026-12-15** — Talk of the Day stays General Conference-only, and Source still defaults to General Conference. The one exception, at Brad's call, is December 1–25 from 2027 on, which draws from the Christmas Devotional talks plus conference talks tagged "christmas". It skips 2026 because that season is already underway and published days are frozen.
- **2026-12-15** — New talks are found automatically by a weekly GitHub Action (Mondays), but they go live only when Brad merges its pull request, never straight to main. A bad scrape would otherwise reach every user at once, published Talk of the Day days are frozen, and callings need a human check: each is carried forward from the speaker's last talk, and first-time speakers are left for Brad to set. Topics, kicker quotes and citations are not added for now (Brad's call).
- **2026-12-15** — Church magazines (idea 94) are added as five more Sources: Ensign through 2020, Liahona from 2021 only (the older English Liahona mostly reprinted the Ensign), New Era through 2020, For the Strength of Youth from 2021, and Friend. Only articles by General Authorities, general officers and BYU presidents are kept. Anything adapted from General Conference, from a source the app already has, or from another Church-magazine article is left out so nothing appears twice. Articles signed by a whole presidency or by magazine staff are left out because there is no one speaker to show.
- **2026-12-15** — Magazine articles adapted from BYU (Provo) devotionals are left out (Brad's call), but ones adapted from BYU–Idaho, BYU–Hawaii, BYU–Pathway, area conferences or other events stay in, since the app has those nowhere else.
- **2026-12-15** — BYU devotionals (speeches.byu.edu) will become their own Source, the first exception to linking only to churchofjesuschrist.org. They're on hold until BYU Speeches answers Brad's email asking whether linking and listing titles is OK. Scope when built: General Authorities, general officers and all BYU presidents (including talks given before a General Authority calling); joint talks with a spouse are fine. Links go to speeches.byu.edu (no text is copied), and the entries must stay out of older app builds, which would build broken Church-site links for them.
- **2026-12-16** — The anonymous daily read counter (idea 84) goes through a Cloud Function (`countDailyRead`, via a Hosting rewrite) rather than a Firestore rule, because unauthenticated Firestore writes can't be limited to +1 the way `stats/global` is for signed-in users. It sends only the device's date, a first-read-of-the-day flag and, once a day, the Talk of the Day key (checked against the published schedule). Nothing stops someone replaying the request to inflate a day's totals; accepted because the counts are aggregate-only and low-stakes. The same counter shows that the older "reads by everyone" figure was signed-in accounts only, so the ledger now labels it "reads by accounts".
- **2026-12-16** — The iOS app is built with the Firebase sign-in plugin's "Google" trait only (`packageTraits` in `capacitor.config.json`), which drops the Facebook SDK the plugin includes by default. FindATalk never offered Facebook sign-in, so the SDK was dormant dead weight, and its privacy manifest put a Facebook tracking domain into the app's privacy report next to our "not used for tracking" answers. Android never included it (the plugin's Gradle default is off).
- **2026-12-24** — My Talk of the Day (idea 97) is a personal second pick next to everyone's Talk of the Day, never a replacement: `talkForDate()`, `totdSchedule`, `functions/totd.js`, the ledger and the daily read counter are untouched, so the shared talk stays shared. On special days (General Conference weekend, the Christmas season pick and curated holidays such as Easter) My Talks shows everyone's talk with a note, because those days are meant to be read together.
- **2026-12-24** — The widgets and Siri don't port the My Talk of the Day pick. The app writes the next 30 days of picks (special days left out) to the same native storage the streak uses, and the widget shows today's row or falls back to everyone's talk. This keeps the pick in one place (`docs/index.html`) instead of a fifth copy to keep in step. The cost: a person who doesn't open the app for 30 days sees everyone's talk until they do.
- **2026-12-24** — My Talk of the Day's setup sheet reuses Home's actual filter grid (moved into the sheet while it's open), not a copy, so it gets the conference range picker, cascading counts and Source rules for free. Session rides along as part of the Conference filter. The "Widget and Siri show" choice is hidden on the website, where there's no widget.
- **2026-12-24** — Your FindATalk's top number counts General Conference talks only (idea 98), so it can be set against the 4,091-talk library; everything else read is counted in a separate All Your Reading row that appears only when it would differ. Marking the last talk of a conference read by hand completes the conference but isn't celebrated, the same line drawn for badges: hand marks are bookkeeping, not reading done in the app.
- **2026-12-24** — Total Days badges sit beside Days in a Row (idea 99) because a missed day wipes out a streak. A count that never goes down fits the no-guilt value in `MISSION.md`.
- **2026-12-24** — Badge tiers someone had already passed when they were added are awarded silently and marked "Earned before this badge was added", with no date. We don't know the real day, and today's would be false. Badges found after a sign-in merge or backup import are treated the same way ("Earned earlier"), where they used to be stamped with the day of the merge.
- **2026-12-24** — One read shows one celebration pop-up and sends one notification, however many badges it earns. With this many tiers, a chain of pop-ups would have been common.
- **2026-12-24** — Share cards (idea 100) come in two styles, like a well-kept book: the page (paper, brass frame) for talks and the Your FindATalk recap, and the cover (the palette's button colour, gilt frame) for things someone achieved. Shared images are mostly seen as chat thumbnails, so type is large and nothing is under 30px on the 1080px card.
- **2026-12-24** — A talk's title is never shown in quotation marks on a share card. Most talks have no featured quote, and the old card put the title in quotes in its place, which read as if someone had said it.
- **2026-12-24** — The release with ideas 97–100 waits for larger text (idea 64). People with larger text already see overlapping and cut-off layouts, and iPhone users who raise their text size get nothing from it in the app.
- **2026-12-24** — Text Size (idea 64) defaults to Match Phone, so some iPhone users will see bigger text after updating. That is what they asked their phone for, and Standard puts it back.
- **2026-12-24** — Not everything grows at the same rate: icons stay put, the tab bar stops at 1.25x, and page headings and talk titles stop at 1.5x. They are already large or have fixed room, and letting them double pushed the talk itself off the screen.
- **2026-12-24** — The iPad app now asks for the mobile version of its page instead of the desktop one, because iPad ignores the text size setting in desktop mode. The iPad website in Safari stays in desktop mode, so the Text Size setting is hidden there; Safari has its own zoom.
- **2026-12-24** — Android widget text grows with the phone only as far as the widget's own height allows. Making the widget taller gives bigger text.
- **2026-12-25** — My Talk of the Day now syncs each day's pick as well as the filters, and the earliest pick of the day wins. "Prefer unread" depends on what a device knows has been read, so two devices could otherwise settle on different talks. A pick can still change once in the morning if another device chose first.
- **2026-12-25** — A device that couldn't check the cloud first (offline, say) no longer sends its My Talk of the Day setup. The newest setup replaces the older one instead of combining with it, so sending it unchecked could erase a newer setup from another device.
