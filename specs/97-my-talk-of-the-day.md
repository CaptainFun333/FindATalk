# 97 — My Talk of the Day ("My Talks")

Build spec, written 2026-12-18 from the brainstorm session. Storyboard
(10 phone screens + a names board): https://claude.ai/artifact/Ef3axhc4iWa7TYFu95xMap

## What it is

Everyone's Talk of the Day stays exactly as it is. Alongside it, a person
can set up **My Talk of the Day**: a new random talk every day, drawn only
from talks matching filters they choose (years, callings, topics, speakers,
sources). A small toggle under the Home card switches between the two:

**Talk of the Day | My Talks**

A Settings choice decides which one the home-screen widget and Siri show.

## Decisions already made (don't relitigate)

1. **Setup = a snapshot of the Home filters.** An "Edit My Talk of the Day"
   sheet reuses the Home filter dropdowns (Source, Topic, Calling at the
   Time of the Talk, Speaker, Conference). It opens pre-filled with whatever
   the Home filters are set to right now. Search text and Read status are
   not part of it.
2. **Home uses a small toggle under the card**, labels exactly
   "Talk of the Day" and "My Talks". Small pill (about 26px tall buttons,
   11.5px Inter 600), centered directly under the Talk of the Day card. Keep
   a 44px tap area (an invisible padded hit area is fine). Screen-reader
   names: "Talk of the Day" / "My Talk of the Day". Default: Talk of the Day.
3. **Special days override.** On General Conference days (the conference
   card), Easter and the other `CURATED_HOLIDAYS` days, and the December
   Christmas-season days (`christmasSeasonPick()`), My Talks shows
   everyone's Talk of the Day (or the conference card) with a short note,
   e.g. "Easter Sunday: everyone reads the same talk today." Define one
   helper (e.g. `isSharedTotdDay(d)`) = conference day, OR Christmas season
   pick exists, OR a curated holiday matches and has a pick.
4. **Everyone's Talk of the Day stays the shared one.** The published
   `totdSchedule`, `functions/totd.js`, the ledger calendar and the
   anonymous daily read counter (idea 84) are unchanged and count only
   everyone's talk. Do not touch `talkForDate()`'s behavior.
5. **Widget and Siri: the app works out ~30 days ahead** (option W1). The
   app computes the next 30 days of My picks and mirrors them to native as
   a small dated map. Native code never reimplements the algorithm. Past
   the end of the map (app not opened for 30+ days), native falls back to
   everyone's Talk of the Day.
6. **Calendar follows the toggle.** The existing history calendar opens as
   "My Talks History" when My Talks is selected, with the same small toggle
   inside it to flip to "Talk of the Day History". Details below.
7. **The daily reminder is unchanged.** Its text never names a talk
   ("your talk of the day is ready"), so it works for both. The Settings
   choice is labelled "Widget and Siri show".
8. Reading either talk counts toward the streak, as any read already does.

## The pick

- **Pool:** `ALL_TALKS` filtered by the saved My filters with the same
  `matchesDim()` logic Home uses (so Source can include magazines etc.,
  whatever Home offers), sorted by `talkKey()`.
- **Algorithm:** the same no-repeat cycle as `cyclePick()`, but the shuffle
  seed also mixes in a hash of the filter signature (so two people with
  different filters don't walk the same order, and the same filters give
  the same pick on every device). Write it as a sibling of `cyclePick()`
  rather than changing `cyclePick()`.
- **Same all day:** today's pick is decided the first time it is shown and
  recorded in My history (append-only, like `totdHistory`). Changing
  filters re-decides **today only**; past days never change.
- **"Prefer talks I haven't read"** (switch in the sheet, on by default):
  if the cycle's pick for a day is already read, take the first unread talk
  in a second shuffled order (seeded by day + filter signature). When every
  talk in the pool is read, ignore the preference. Small repeats are
  acceptable here; document that in a comment.
- **Pool size:** live count in the sheet ("79 talks match. That's about
  11 weeks before any repeat."). 0 matches: Save disabled. 1–6 matches:
  warning ("Only 4 talks match, so they'll come up often. Try widening a
  filter.") but Save allowed.

## Home

- Toggle under the card (decision 2). Remember the choice per device.
- **My Talks, not set up yet:** a "Make it yours" card with a
  "Choose my filters" button that opens the sheet (see storyboard screen 2).
- **My Talks, set up:** eyebrow "My Talk of the Day"; one-line filter
  summary under the eyebrow (e.g. "Seventy · 1990–2010 · Faith", truncate
  sensibly) with an "Edit" link that opens the sheet; the card itself is
  the normal `buildListItemRow()` card. Share uses a new share context so
  the share card says "My Talk of the Day".
- **Special day:** eyebrow "Talk of the Day", note pill, everyone's card
  (decision 3). Conference days show the conference card as today.
- The calendar button beside the eyebrow opens the history for whichever
  side is selected.

## The sheet ("My Talk of the Day")

Bottom sheet/modal in the app's existing modal style. Intro line: "A new
random talk every day, drawn only from talks that match these filters."
Five dropdowns (reuse the Home `ms-trigger` components or a faithful
copy), the Prefer-unread switch, the live count/warning, Save, and the
footer "General Conference weekend, Easter, Christmas and other special
days still show everyone's Talk of the Day." Saving switches Home to My
Talks.

## Settings

New row group under a "Talk of the Day" heading: "Widget and Siri show"
with a two-way choice **Talk of the Day / My Talk of the Day** (default
Talk of the Day; choosing My before setup opens the sheet), and a
"My filters" row showing the summary that opens the sheet. Helper text:
"Home always lets you switch between the two."

## Calendar ("My Talks History")

- Separate append-only record, e.g. `findATalkMyTotdHistory`
  (date → talkKey), per device like `totdHistory` (not in backup).
- Days you were given a My talk are tappable and show the usual read
  check; the result row shows that talk.
- Days the app wasn't opened: fill from the last precomputed 30-day map
  (that's what the widget showed). Keep a local copy of the map for this.
- Days before the person first set up My Talks: greyed, never backfilled.
- Special days: show everyone's talk for that day with the note; conference
  days keep the existing conference marker.
- Same small toggle inside the modal flips between the two histories.
- Hint line: "Days before you started My Talks stay grey."

## Sync

My Talks settings (`filters`, `preferUnread`, `startedAt`, `updatedAt`)
go into `exportBackupData()` / `mergeBackupData()` (last write wins by
`updatedAt`), so every signed-in device draws the same talk. Today's pick
syncs too (`myTotdToday`; the earliest pick wins), because devices can
differ on what's been read. The Home
toggle and the widget/Siri choice stay per device. History stays per
device.

## Native (widget + Siri)

- Mirror a small payload alongside the existing talks mirror, but on its
  own key so it can update often without re-sending the talk list:
  `{ mode: 'mine' | 'official', days: { 'yyyy-mm-dd': [talkKey, title, speaker] } }`.
  Android: a new Preferences key (e.g. `findATalkMyTotd`) read by
  `TalkOfDayWidgetProvider.java`. iOS: a new `StreakBridge` method writing
  to the App Group (see `TalkModel.swift` / StreakBridgePlugin), read by
  `TalkOfDayWidget.swift` and `TalkOfDayIntent.swift`.
- Leave special days out of `days`, so native falls back to everyone's
  talk / the conference card on those days with no new native rules.
- When `mode` is `mine` and today is in `days`: widget eyebrow reads
  "My Talk of the Day" and shows that talk; Siri says "Your Talk of the
  Day is …". Tapping opens the app to that talk exactly as the widget does
  today (make sure non-General-Conference keys resolve, since My pools can
  include other sources).
- Re-mirror (then `refreshNativeWidget()`) when: filters or prefer-unread
  change, the widget/Siri choice changes, a read changes and prefer-unread
  is on, and on every `renderTalkOfTheDay()` (day rollover).
- Older builds ignore the new key, so nothing breaks for them.

## Out of scope

- Changing everyone's Talk of the Day, the published schedule,
  `functions/totd.js`, the ledger, or the read counter.
- Personal reminder wording, multiple saved My filter sets, sharing My
  filters with others.

## Release + repo processes

- Branch: `my-talk-of-the-day`. Don't merge to main or push without
  Brad's OK. `docs/index.html` changes reach the website on merge; the apps
  need new iOS and Android builds (native widget/Siri changes too).
- `CHANGELOG.md` (Unreleased → Added; plain language; note it needs new
  app builds), `DECISIONS.md` (special days override; everyone's talk
  stays the shared one; widget uses a 30-day precomputed map instead of
  porting the algorithm), `ENGINEERING_NOTES.md` for any surprises.
- `IDEAS.md`: add **96. CarPlay / Android Auto** — tabled 2026-12-18
  until Brad asks the Church for permission to play audio; a launcher-only
  car app (hand-off to Gospel Library) likely isn't allowed by Apple's
  CarPlay categories or Android Auto media rules. Add **97. My Talk of the
  Day** as in progress with a pointer to this spec. Check the highest
  number first; renumber if someone took 96/97.
- Test: Brass light + dark and one other palette; website and an iOS or
  Android simulator build for the widget/Siri; a special day (fake the
  date to Easter 2027-03-28 and a conference Saturday); a 1-talk pool; a
  filter change mid-day; sign-in sync between two browsers.
