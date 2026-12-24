# 98 — Trophy case counts and Conferences Completed

Build spec, written 2026-12-24. Mockup (screens 1–6):
https://claude.ai/artifact/GrcT6d2yMkcMCYJENxXY7x

## Why

The library now holds devotionals and magazine articles as well as General
Conference. In "Your FindATalk" the left box flips between "Unique Talks
Read" (every source) and "Talks Remaining" (conference only). Both numbers
are correct, but they count different things and neither label says so:
389 read + 3,703 remaining is not 4,091.

## Decisions already made (don't relitigate)

1. The left box is **conference only**, on both sides of the tap.
2. A slim progress bar sits under the two boxes.
3. New **Conferences Completed** row, opening its own page.
4. New **All Your Reading** row with a breakdown by kind of source.
5. "Left" / "remaining" is shown for General Conference only, never for
   devotionals or magazines. Those are extras, not a backlog.
6. Tapping an unfinished conference lists the talks still left in it.
7. Finishing a conference gets a small celebration pop-up. It adds nothing
   to the badge list. Conferences already finished never set it off.

## Counting

Add one helper that everything below uses, so no two numbers can disagree:

- **Conference read:** talks in `TALKS` whose key is in `readKeys`. Count
  the matches directly. Don't subtract `DEVO_KEYS` from `readKeys.size`;
  a leftover key for a talk no longer in the data would count as conference.
- **Conference left:** `TALKS.length` minus conference read.
- **Devotionals / Church magazines:** `DEVO_TALKS` in `readKeys`, split by
  the talk's source having `kind: 'magazine'` in `devotionalSources`.
- **All your reading:** the sum of those three. Use it for the share card's
  "talks read" as well, so the card and the panel always match.

These use `readKeys`, so talks marked read by hand count, as they do today.
Reading badges keep using `verifiedReadCount()` (see DECISIONS.md,
2026-11-16) and keep counting every source.

## The panel, top to bottom

1. **Boxes.** Left: "Conference Talks Read" ⇆ "Conference Talks Left".
   Right: the streak box, unchanged. Same tap, tint and reset-on-open.
2. **Progress bar.** "388 of 4,091 conference talks" on the left, "9%" on
   the right. Round down; show "Less than 1%" for anything above 0 and
   under 1%. 100% only when every talk is read. Hidden from screen readers
   as a shape; the text carries it.
3. **Conferences Completed row.**
   - Some finished: "6 of 112 conferences" / "Next up: October 2023, 3 left".
   - None finished: "Your first is 13 talks away" / "October 2026: 24 of 37 read".
   - Nothing read yet: "112 conferences to explore", no second line.
   - All finished: "All 112 conferences".
   - "Next up" is the unfinished, already-started conference with the fewest
     talks left; ties go to the most recent.
4. **All Your Reading row.** "389 talks and articles" / "Conference,
   devotionals, magazines". Tapping expands three lines: General Conference,
   Devotionals, Church magazines. Show the row only when something outside
   General Conference has been read. Collapsed each time the panel opens.
5. Days Active, Reading Activity, badges link, Your Journey, Give Back:
   unchanged.

Use singular wording at 1 ("1 talk away", "1 talk or article").

## Conferences Completed page

Its own modal over the panel, with Back (returns to the panel) and Close.
Escape and the Android back button go back one step.

- Heading count: "6 of 112", then "Every talk read, April 1971 to October
  2026". Take the count and range from the data.
- **Closest to finishing:** up to 3 started, unfinished conferences, fewest
  left first, each with a bar and "3 left". Hide when there are none.
- **Completed:** most recent conference first, two shown, then "Show all 6".
  Hide when there are none.
- **By decade:** newest first. "6 of 14 completed" when at least one is
  done; otherwise just "20 conferences", never "0 of 20 completed". Tapping
  a decade expands its conferences.

**One conference:** tapping any conference opens its talks in the same modal,
using the normal talk rows (`buildListItemRow()`), "Left to read" first, then
"Read". Don't do this by changing the Home filters; it would wipe out
whatever the person had set there.

## Finishing a conference

- Fires when a credited read (`checkPendingRead()`) completes a conference:
  "You finished October 2023!" / "All 32 talks read".
- Marking talks read by hand can complete a conference in the count, but
  shows no pop-up. That follows the existing rule that hand marks are a study
  record, not something earned.
- Put it through the badge celebration, so it never overlaps the support,
  rating or sign-in asks. When the same read also earns a badge, both go in
  one pop-up (see `specs/99-badge-window.md`). Keep it out of `earnedBadges`, the badge count and the trophy-button dot.
- Don't call `notifyMilestoneAchieved()` for it: the notification id comes
  from the badge's position in `BADGE_DEFS`, and a conference has none.
- Remember which conferences have been celebrated on this device. On the
  first run, and after every sync merge or backup import, silently add every
  conference already complete.
- A later data correction may add a talk to a finished conference. It then
  shows as unfinished again, but is never celebrated twice.

## Also fix

The Whole Library badge already counts conference talks only, but says "Read
every talk in the app". Change it to "Read every General Conference talk".

## Out of scope

- The badge window and new badges: `specs/99-badge-window.md`, built on the
  same branch as this.
- Share cards, including one for a finished conference:
  `specs/100-share-cards.md`, built after this on the same branch. Also "completed" for devotionals or magazines.

## Release and repo processes

- Branch `trophy-case-counts`, cut from main. Don't merge or push without
  Brad's OK. `docs/index.html` only: live on the website on merge; the apps
  need new iOS and Android builds.
- `CHANGELOG.md` (Added/Changed, plain language, note the new builds),
  `DECISIONS.md` (no "remaining" outside conference; hand marks complete a
  conference without a pop-up), `IDEAS.md` (98; check the highest number on
  every branch first, since 96 and 97 are being added elsewhere).

## Test

- 388 conference + 1 devotional: 388 / 3,703 / 389.
- Conference-only reader: no All Your Reading row.
- Nothing read; one conference one talk short; every talk read.
- One read that earns a badge and finishes a conference: one pop-up with both.
- Finishing by hand mark: count goes up, no pop-up.
- First run on an account with finished conferences: no pop-ups.
- Brass light and dark, one other palette, 320px width, screen-reader labels.
