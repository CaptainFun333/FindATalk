# 64 — Larger text

Build spec, written 2026-12-24. **Built 2026-12-24 on `test/ideas-97-100`,
not released.** Still to do: try it on a real iPhone and a real Android
phone. Target: the release that carries ideas 97–100.

**What's New wording:** "FindATalk now follows your phone's text size. Want
something different here? Choose Standard, Large or Extra Large under Text
Size in Settings."

Two changes from the plan: the iPad app needed a setting to use the mobile
version of its page (see `ENGINEERING_NOTES.md`), and Android widget text now
stops growing when the widget runs out of height.

## Why

- **iPhone and iPad:** someone who raises Text Size on their phone gets no
  bigger text in FindATalk. It looks the same at the default and the largest
  size.
- **iPhone, Display Zoom set to Larger Text:** the app gets a narrower
  screen (320px on many iPhones). The heading runs under the trophy and gear
  buttons and the match count is cut to "4091 m".
- **Android:** system text size does reach the app, up to 2x, but the
  layouts were never built for it. At 1.5x the match count is cut off; at 2x
  Settings runs off the screen.

## What people get

1. **It follows the phone.** Text in the app matches the phone's text size
   on iPhone, iPad and Android, with nothing to set up.
2. **A Text Size setting** for anyone who wants FindATalk different from
   the rest of the phone.
3. **Layouts that hold together** at every size we offer.

## The setting

Settings, directly under Appearance:

> **Text Size**
> Match Phone · Standard · Large · Extra Large
> *Match Phone uses the text size set on your phone.*

| Choice | Text size in the app |
|---|---|
| Match Phone (default) | The phone's own setting, from 1x to 2x |
| Standard | 1x, today's size |
| Large | 1.25x |
| Extra Large | 1.5x |

- Applies at once, with Settings still open, so the page is its own preview.
- Two rows of two buttons, so the labels still fit at the largest sizes.
- Saved on this device only, like Appearance and Color Palette. Not synced
  and not in backups: a phone and an iPad often need different sizes.
- On an iPad the label and note say "Match iPad" and "your iPad".
- **On the website,** show it only where the browser supports it (phones and
  tablets). Computers already have browser zoom.
- Match Phone never goes below 1x on iPhone. Our smallest text is already
  small. Android keeps whatever the phone gives it, as it does today.

**What people will notice after updating:** an iPhone user who already has
larger system text will see bigger text in FindATalk straight away. That is
the point, and Standard puts it back. Mention it in What's New.

## How it works

**No px to rem conversion.** The original idea assumed rewriting every font
size first. One CSS property, `text-size-adjust` (with the `-webkit-`
prefix), set on `<html>`, scales all `px` text at once. Tested 2026-12-24:

| Where | Result |
|---|---|
| iPhone app, iOS 26.5 simulator | Whole Home screen scaled at 130% and 160% |
| iPad app, iOS 26.5 simulator | Scaled at 160% |
| Android app, system text at 1x | 130% gave 1.3x, 200% gave 2x |
| Android app, system text at 2x | 130% **multiplied on top**: 34px became 88px |

- **Reading the iPhone's size:** an element styled `font:-apple-system-body`
  is 17px at the default setting and grew to 33px at a large accessibility
  size. Scale = that size / 17, held between 1 and 2.
- **Reading Android's size:** the computed size of a `font-size:100px`
  probe is 100 times the system scale (`getComputedStyle` includes it).
  Take the reading with `text-size-adjust` unset.
- **Avoiding double scaling on Android:** for Match Phone, set nothing. For
  the other three, set `text-size-adjust` to choice / system scale. So
  Large on a phone already at 2x is 62.5%, and lands on 1.25x.
- **First paint:** apply it in the small script in `<head>` that already
  applies theme and palette, so text never jumps on launch. Storage key
  `textSize`: missing means Match Phone, else `standard`, `large`, `xlarge`.
- **While the app is open:** read the phone's size again when the app comes
  back to the front.
- **For layouts:** set `data-text="large"` on `<html>` when the final scale
  is 1.25 or more. Media queries can't see text size, so rules that depend
  on it use this.

## Layout fixes

From an automated check of all six tabs and all 32 windows at 320px wide, at
1x, 1.3x, 1.5x and 2x, plus screenshots of the real apps.

| Where | Goes wrong from | Fix |
|---|---|---|
| Heading under the trophy and gear | 1x at 320px | Side padding the width of the buttons, so it wraps between them |
| "4091 matches" beside All / Unread / Read (Home and Come, Follow Me) | 1x at 320px | Let the switch drop to its own row |
| Conference and Session menus cut to "Any Co…" | 1x at 320px | One menu per row when space is tight |
| Clear data button in Settings | 1.3x | Let the label wrap |
| Notifications: title, close button, time and day pickers | 1.3x | Title wraps, close stays put, pickers go under their label |
| Study plan window: the switch runs off the edge | 1.3x | Let it wrap |
| Come, Follow Me: list size options and Next | 1.3x | Let the row wrap |
| Footer link | 1.3x | Let it break |
| Settings: Appearance and Color Palette buttons | 2x | Two per row |
| Tab bar labels | 2x | Hold tab labels at about 1.3x; the icons carry them |
| Streak button on Home | 2x | Let it wrap |
| Talk calendar switch, Conferences title, trophy window close | 2x | Wrap the text, pin the close button |

General rules for the pass:
- **Wrap first, cut off never** for buttons, labels and numbers. Ending in
  "…" stays fine for talk titles and list names in rows that open.
- Limit the FindATalk name and large numbers to about 1.5x. They are
  already big. Setting `text-size-adjust` on just those elements should do
  it, but that is not tested yet, and Android needs its own check.
- Tap targets don't shrink.

**The check has limits.** Most windows were nearly empty, and it can't see
overlaps. Every window needs a look with real content: badges and medals,
notes, a long list, a shared list, a study plan, onboarding, share screen.

## Not in this plan

- **Talks themselves.** They open on the Church's site or app, which have
  their own text size.
- **Share cards.** They are drawn as pictures at a fixed size. Just check
  they come out the same at every setting.
- **iPhone widgets** use fixed sizes and stay as they are. **Android
  widgets** already follow the phone; check them at 1.5x and 2x and fix
  anything cut off.
- **High contrast, bold text and screen reader work.** Separate ideas.

## Build order

Each step is its own commit on `test/ideas-97-100`.

1. **Layout fixes.** Useful even if the rest slips, since Android and
   Display Zoom users have these problems today.
2. **Follow the phone** on iPhone and iPad.
3. **The Text Size setting.**
4. **Full pass** through every window with real content; fix what turns up.
5. Changelog, decisions, engineering notes, What's New wording.

If the release has to go out early, stop after step 1. Don't ship step 2
without step 3: people need a way back to Standard.

## Done when

- Nothing overlaps, runs off the screen or cuts off a button, label or
  number at: 320px at 1x; a standard iPhone at 1.25x, 1.5x and 2x; a small
  iPhone at 1.5x and 2x; Android at 1.3x, 1.5x and 2x; an iPad at 2x.
- At 1x on a normal-width phone, the app looks exactly as it does now.
- All four choices give the right size on Android with the system at 1x
  and at 2x.
- Changing the phone's text size, then returning to the app, updates it.
- The choice survives closing the app, and there is no jump at launch.
- Light and dark both checked.
- Tried on a real iPhone and a real Android phone.

App changes need new iPhone and Android builds. The website gets them when
the branch reaches main.
