# 100 — Share cards, spruced up

Build spec, written 2026-12-24. Build on the same branch as
`specs/98-trophy-case-counts.md` and `specs/99-badge-window.md`, after them.
Mockup ("Share cards, spruced up"):
https://claude.ai/artifact/GrcT6d2yMkcMCYJENxXY7x

## Why

Every card today is plain paper with small type drawn from the top down, so
the bottom half is often empty. Shared images are mostly seen as thumbnails
in a chat, where that type can't be read.

## Decisions already made (don't relitigate)

1. Two styles, like a well-kept book:
   - **The page** (paper, double brass frame): talk, Talk of the Day, Your
     FindATalk.
   - **The cover** (cloth in the palette's button colour, gilt double frame):
     badge, streak, My Year, finished conference, study plan, Supporter.
2. Cards keep following the sender's palette and appearance, including the
   hidden palette (DECISIONS.md, 2026-09-22).
3. All cards ship together with ideas 98 and 99.
4. What gets shared doesn't change: no most-read talk, no donation ask, and
   the same share messages and links except where noted below.

## Shared drawing

Still 1080 × 1080 canvas PNGs, using the existing helpers in the "Generated
share-card images" block (`fitCanvasText()`, `ellipsizeCanvasText()`,
`readCardPalette()`, `canvasToPngBlob()`). The mockup boards are 540px, so
double their measurements.

- **Frame:** outer line 36px in from the edge, 4px thick; inner line 50px in,
  2px thick. Page frame uses `--brass`; cover frame uses gilt.
- **Footer:** FindATalk in Lora on the left, findatalk.com on the right,
  inside the frame. Page cards have a thin `--line` rule above it. It replaces
  the centered masthead, star and URL on every card.
- **Smallest text:** 30px on the 1080 canvas.
- Center or fill the space between frame and footer. Nothing hugs the top.
- **Cover colours.** Background is `--accent-fill`, main text `--on-accent`.
  Add two tokens per palette, the same in light and dark:

| Palette | `--card-gilt` (frame, small text, medal) | `--card-gilt-ink` (number on the medal) |
|---|---|---|
| Brass | `#d9b765` | `#4a1a21` |
| Rose | `#fdf1e6` | `#5a3f12` |
| Slate | `#d9c28f` | `#3b1f33` |
| Sage | `#ecdcb6` | `#4a2616` |
| Hidden palette | `#e8d38a` | `#241f4d` |

  Each pair is above 4.5:1 on its background.

Draw medals from one shape definition used by both the badge window (SVG) and
the cards (canvas `Path2D`), so they can't drift apart.

## The page cards

**Talk, with a quote** (`talkKicker()` returns one):
- Quote in Lora italic, up to 82px, shrinking to fit (the longest is 233
  characters). Then the title in bold, then "Speaker, April 2009".
- Drop the church role line. Keep the source label for devotionals and
  magazines (`talkEventLabel()`).

**Talk, no quote.** 4,978 of the 7,163 talks and articles have none. Today
the title is shown in quotation marks as if it were a quote, and again above
it. Instead:
- The title is the centerpiece, in Lora upright (not italic), up to 96px,
  **with no quotation marks**, and appears once. Longest is 106 characters.
- Then speaker in bold and the conference or source below.

**Talk of the Day:** the same two layouts, with a button-colour bookmark
hanging from the frame's top edge: "Talk of the Day · December 24". If idea 97
is on the branch by then, its "My Talk of the Day" shares use that wording.

**Your FindATalk:**
- Conference talks read as a very large number in `--burgundy`, "conference
  talks read", and the progress bar from idea 98.
- Two smaller numbers: conferences finished and days in a row. If no
  conference is finished, use badges earned. If there's no streak, use total
  days studied.
- Share message: "My FindATalk journey so far: 388 conference talks read,
  23 days in a row. 📖 [link]", leaving out the streak when it's 0. This
  replaces the note in spec 98 about the share card's talk count.

## The cover cards

- **Badge:** the badge's own medal, large, number and shape matching the badge
  window; name; "Earned September 14, 2026". No date line when the date is
  unknown. The Whole Library and the hidden badge have no number, so draw
  their emoji inside the round medal.
- **Streak:** scalloped medal with the current streak, "days in a row" ("day
  in a row" at 1), then "231 days of study in all".
- **My Year:** "My year of study", the year very large, then talks read and
  days studied. Keep the "290+" form for a partly recorded year.
- **Finished conference (new):** "I finished", "October 2023", "All 32
  General Conference talks". Add a Share button to the pop-up for finishing a
  conference and to the page of any completed conference. Message: "I just
  finished every talk from October 2023 General Conference! 🎉 [link]"; from
  the conference's page, leave out "just".
- **Study plan:** the existing open-book medal in gilt, plan name (up to two
  lines, shrinking), "12 talks in 3 weeks", finish date.
- **Supporter:** the star cluster in gilt, "Supporter", its status line.

Study plan and Supporter aren't in the mockup; follow the badge card.

## Out of scope

- Tall 9:16 images for stories.
- Choosing a style or colour before sharing.
- The website's own link preview image.

## Processes

Same branch and rules as 98 and 99. `CHANGELOG.md` (Changed; needs new app
builds), `DECISIONS.md` (page/cover styles; titles are never shown in
quotation marks), `IDEAS.md` (100; check numbers on every branch).

## Test

Save real PNGs from the preview and look at each one, full size and at 150px:
- Quotes: shortest, longest (233 characters), and none.
- Longest title (106) and longest speaker (71); a devotional; a magazine
  article.
- Badges: 3, 25, 100, 4,000, Whole Library, a "date unknown" badge.
- Streak at 1, 23 and 1,000. Year with and without "+".
- Recap with no finished conference and no streak.
- Every palette, light and dark: frame, footer and medal numbers readable.
- Lora and Inter loaded before the first card is drawn, on a cold start.
