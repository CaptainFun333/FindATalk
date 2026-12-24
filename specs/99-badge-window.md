# 99 — My Badges, redesigned

Build spec, written 2026-12-24. Build together with
`specs/98-trophy-case-counts.md`, on the same branch.
Mockup (screens 7–12): https://claude.ai/artifact/GrcT6d2yMkcMCYJENxXY7x

## Decisions already made (don't relitigate)

1. Two groups of medals replace the single long list: **Talks Read** and days.
2. The days group flips between **Days in a Row** and **Total Days** by
   tapping its heading (⇆, like the boxes in Your FindATalk). A missed day
   resets a streak; Total Days never goes down. Both have badges.
3. More badges, so the next one is never far off.
4. Ships in the same build as idea 98.

## Badges

Keep every existing id. Existing badges keep their earned dates.

| Group | kind | Tiers (bold = new) |
|---|---|---|
| Talks Read | `reading` | 10, **25**, 50, **75**, 100, **150**, **200**, 250, **300**, **400**, 500, **750**, 1000, **1500**, 2000, **2500**, 3000, **3500**, **4000**, then `whole-library` |
| Days in a Row | `streak` | **3**, 7, **14**, 30, **60**, 100, **150**, **200**, **250**, **300**, 365, **500**, **730**, **1000** |
| Total Days | `days` (new) | **10, 25, 50, 75, 100, 150, 200, 250, 300, 365, 500, 750, 1000, 1500, 2000** |

New ids follow the pattern: `reading-25`, `streak-3`, `days-10`.
Labels: "25 Talks Read", "14-Day Streak", "50 Total Days" (description
"Studied on 50 different days").

- Talks Read uses `verifiedReadCount()`; Whole Library uses
  `conferenceVerifiedReadCount()`; Days in a Row uses `streak.longest`. All
  as today.
- **Total Days** is every distinct day studied, all time: the union of
  `streak.activeDays`, `readLog`, `readLogEstimated`, `studyDaysEstimated`
  and `conferenceDays`. `journeyYearStats()` already does this for one year;
  share the code. Hand-marked reads don't add a day. `activeDays` only
  reaches back 365 days, so use the larger of this count and
  `streak.longest`: nobody can have a longer streak than total days.
- Total Days badges are never taken away.

`checkForNewBadges()`, `silentlyBackfillBadgesFromMerge()` and
`renderBadgesList()` each work out progress in their own copy of the same
line. Replace the three with one `badgeProgress(def)`.

## First run after the update

Many people will already be past many new tiers.

- Award those silently: no pop-ups, no notifications, and don't light the
  trophy-button dot (raise its saved "seen" count to match).
- We don't know when they were really reached, so don't store today's date
  as if it were. Mark them as "date unknown" and show "Earned before this
  badge was added". The marker must be truthy, and must be ignored by
  `firstReadDay()`, which reads badge dates to work out reading pace
  (a small number such as `1` does both). Check every other reader of
  `earnedBadges` that formats a date, including the badge share card.
- Do this before the first `checkForNewBadges()` call, once per device.

## Several badges from one read

With this many tiers, one read can cross several at once (someone who has
never missed a day reaches 100 in a row and 100 total together). Show **one
pop-up** listing them all, not a chain:

- One badge: as today, with its medal.
- Two or more: "You earned 3 badges!" with the medals side by side and their
  names. Include a finished conference (idea 98) as a line in the same pop-up.
- The sign-in nudge (idea 90) keeps its rules and appears at most once in it.
  Support and rating asks still wait until it closes.
- Send one phone notification for the set, not one per badge.
  `notifyMilestoneAchieved()` builds its id from the badge's index in
  `BADGE_DEFS`, which now shifts and grows; give it one fixed id and check it
  doesn't collide with the reminder ids.

## The window

Title "My Badges", Back to Your FindATalk, Close.

**Each group:** serif heading, "9 earned" on the right, one line of
progress, then medals four across, then "See what's ahead".

- **Progress line.**
  - Talks Read: "**12 more talks** to reach 400".
  - Days in a Row: "On day **23** now. Your best is 112." When the current
    streak is the best: "**5 more days** to reach 14". With no streak going:
    "Your best is 112. Read today to start a new one."
  - Total Days: "**19 more days** to reach 250. This never resets."
  - Everything earned: "You've earned every one."
- **Medals shown:** every earned one, the next one, then enough later ones to
  fill the row.
- **Earned:** solid medal, number in Lora. Round for Talks Read, scalloped
  for Days in a Row, eight-sided for Total Days. 100, 500 and 1,000 talks and
  100, 365 and 1,000 days use the button colour (`--accent-fill`); the rest
  use the brass accent. Draw as inline SVG from the palette tokens. The
  number must reach 4.5:1 contrast in every palette, light and dark.
- **Next:** pale medal with a ring that fills. For Days in a Row the ring
  follows the **current** streak, not the best. (Today a locked streak badge
  shows best ÷ target, which suggests someone on day 23 is at 112 of 365.)
- **Later:** dashed outline. No padlocks.
- **See what's ahead:** opens that group's full grid. The Whole Library sits
  at the end of Talks Read as a wide card: "Read every General Conference
  talk", with its count.

**Flip:** the days heading is a real button, "Days in a Row ⇆" / "Total
Days ⇆", with an accessible name saying what a tap does. Remember the last
choice on the device. Start on Days in a Row.

**Tap a medal:** large medal, name, "Earned September 14, 2026", Share this
badge, and links to the neighbours. An unearned medal shows its progress
instead of a date, and no Share button.

**Special:** Supporter, and the hidden badge once found, as rows with their
current text and share buttons. Hide the section when both are absent. Never
show or hint at the hidden badge before it's found, and never name it in the
changelog or any store text.

The count in Your FindATalk ("7 badges earned") covers both sides of the flip.

## Out of scope

- Redesigning the share cards (separate idea). Sharing a badge must keep
  working with today's card for every new badge.
- Badges for devotionals, magazines or conferences.
- Study plan finish badges, which stay on their list's page.

## Release and repo processes

- Same branch and rules as idea 98 (`trophy-case-counts`; no merge, no push).
- `CHANGELOG.md`, `DECISIONS.md` (Total Days beside the streak, for the
  no-guilt value in `MISSION.md`; passed tiers awarded silently with no
  date; one pop-up per read), `IDEAS.md` (99; check numbers on all branches).

## Test

- An account at 389 reads, best streak 112, current 23: many badges appear,
  no pop-ups, no dot, existing dates intact, reading pace unchanged.
- A brand-new account reading its first 10 talks over 3 days.
- One read that crosses three tiers and finishes a conference: one pop-up.
- Streak broken; streak at its best; every badge earned.
- Sign in on a second device: merged badges, no pop-ups.
- Badge share for a new badge, a "date unknown" badge, and Supporter.
- All public palettes, light and dark; 320px width; screen reader; keyboard.
