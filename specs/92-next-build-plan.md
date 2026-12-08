# Next build plan: remote pop-ups (92) and devotional sources (93)

Written 2026-12-08. 92 is prepped as 1.8.5 on branch `remote-popups` (tested in the iOS Simulator, not on Android; not merged or submitted). 93 is not started.

## Release order (agreed 2026-12-08: pop-ups first)

| Release | Contents | Why |
|---|---|---|
| 1.8.5 | Remote pop-ups | Small. Submitted by about Dec 15, it could carry a New Year study plan offer. |
| 1.9 | Devotional sources | Needs data gathering and touches filters, links and badges. |

One combined build also works, but then a New Year pop-up is very unlikely.

## 92. Remote pop-ups

**File:** `docs/announcement.json`, fetched from findatalk.com. Publishing a pop-up is a commit and push.

```json
{
  "id": "newyear-2027",
  "start": "2026-12-26",
  "end": "2027-01-10",
  "title": "Start the year with a study plan",
  "message": "Plain text only.",
  "button": "See the Plan",
  "link": "https://findatalk.com/?l=...&name=...&p=..."
}
```

An empty file (`{}`) means no pop-up.

**App behavior**
- Check on launch and on return to the foreground. Offline or a bad file: show nothing.
- Show once per `id`, only between `start` and `end` (device's local date).
- Defer if another pop-up is open or one already showed today (`celebrationSurfaceBusy()`, `popupShownToday()`); add the new overlay to both and to the back-button close list.
- Not during first-run onboarding.
- Accept only findatalk.com links carrying a list or plan. Set text with `textContent`.
- The button opens the existing shared-list dialog, worded as from FindATalk instead of "Someone shared".
- Never use it for donation asks (Apple 3.1.1).

**To publish:** build the plan on your own account, Share, paste the link into the file, push.

**Test:** new id, repeat launch, outside dates, offline, bad link, Christmas support ask the same day, iOS and Android.

## 93. Devotional sources

**Sources:** General Conference (default), Christmas Devotionals, Relief Society Devotionals, BYU Women's Conference, Devotionals for Young Adults.

**Filter**
- "Source" is a checkbox dropdown like the others, at the top of the filters. Nothing ticked means General Conference.
- Conference only: "Conference" and "Session" as today.
- Devotionals only: "Year" and "Month". Month is greyed when each ticked source has one event a year.
- Mixed: "Year" and "Session or month", grouped by source.
- Topic is greyed unless General Conference is ticked.
- No full-devotional recordings; list each entry with title and speaker.

**Data**
- A new `devotionals` array and `sources` list in `data.json`, separate from `talks`. Older apps ignore it.
- Each entry stores title, speaker, event year and month, key and its own URL path. The URL can't be derived: the 2025 Christmas Devotional (December) sits under `/2025/11/`, and 2015 uses another shape.
- Key: `year|month|source.slug` (for example `2025|02|ya.opening-remarks`). It stays unique and passes the server's `cleanTalkKey()` check, so shared lists need no functions deploy.
- Source names and event labels come from the data, so a later collection needs no build.
- Add speaker callings to `roleLookup`; match speaker spellings to conference talks.

**Code that assumes everything is General Conference**
- `talkUrl()`, `monthName()`, the ticket, list-row and share-image labels.
- `confKey` and the Conference filter: BYU Women's is April, so source must be part of the key.
- "The Whole Library" badge and the "remaining" count compare `readKeys.size` with `TALKS.length`; count conference keys only.
- `loadData()`: treat a cache without `devotionals` as out of date.
- Shared list links: keep conference positions unchanged and give devotionals a separate high range (200000 up, fits the 3-character packing). Older apps skip them.
- Single-talk links and lists need to look up both arrays.

**Stays conference only:** Talk of the Day, widgets, Siri, "New conference" notification, Come Follow Me, Search Citations, ledger popular stats.

**Assumed unless Brad says otherwise**
- Devotional reads count toward streaks and talks-read badges.
- Random picks follow the Source filter, so devotionals appear only when ticked.

**Known limit:** the website updates on merge; older apps keep devotional favorites and list entries but don't show them.

**Steps**
1. Script to gather entries from the Church site (titles, speakers, links; no talk text). Report the count per source and year, and anything without a text page.
2. Brad reviews the list, especially young adult events that are split into conversation segments.
3. Add data; update the app on a branch.
4. Christmas and Relief Society first if the other two prove messy.

**Test:** each source alone and mixed, shared links old and new (including the Christmas plan link), sign-in sync, Whole Library badge, offline, both platforms.

## Every release

- Work on a branch; merging `docs/index.html` to main publishes it to the website.
- `CHANGELOG.md`, `DECISIONS.md`, version bumps in Android and iOS. Brad uploads to the stores.
