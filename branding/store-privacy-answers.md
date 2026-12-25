# Store privacy answers (as of 1.8.6, 2026-12-16)

The full answers for Apple's **App Privacy** questionnaire and Google's
**Data safety** form, for the app as it is now: optional accounts, cloud
sync, shared lists, tips, and the anonymous daily read counter added in
1.8.6. Both forms should match `docs/privacy.html` (findatalk.com/privacy.html).

**1.9.0 (2026-12-25): no change to either form.** Signed-in people's My Talk of
the Day settings (chosen filters and that day's talk) now sync to their account.
That falls under **Other User Content** / **Other user-generated content**, which
both forms already list. privacy.html names it, and has to be live (this branch
merged) by the time 1.9.0 is.

**What's new in 1.8.6:** only the anonymous daily count. Every install, signed
in or not, sends the date, a first-read-of-the-day flag, and once a day
whether the read talk was the Talk of the Day. No account, device ID or talk
history goes with it, and only daily totals are kept. On both forms that is
**usage / app-interaction data used for analytics**. Everything else below
predates 1.8.6. If a form already says it, leave it.

Nothing in the app is used for tracking or advertising, and nothing is sold
or shared with third parties. From 1.8.6 the iOS app no longer carries the Facebook SDK
(it came bundled with the sign-in plugin and never ran), so the privacy report
lists no tracking domains. There is no analytics SDK on either platform. The data is stored with Google Firebase, which
counts as a service provider, not "sharing."

---

## Apple — App Store Connect → App Privacy

**Privacy Policy URL:** `https://findatalk.com/privacy.html` (unchanged)

**Do you or your third-party partners collect data from this app?** Yes

**Data types to select, and the answers for each:**

| Data type | What it is in FindATalk | Purposes | Linked to user? | Used for tracking? |
|---|---|---|---|---|
| Contact Info → **Email Address** | Sign-in email (Google, Apple or email sign-in) | App Functionality | Yes | No |
| Contact Info → **Name** | Name from Google/Apple sign-in, or the display name chosen for a shared list | App Functionality | Yes | No |
| Identifiers → **User ID** | The Firebase account ID that keys a person's synced data | App Functionality | Yes | No |
| Purchases → **Purchase History** | A record that a tip went through (amount and year) for the thank-you badge | App Functionality | Yes | No |
| User Content → **Other User Content** | Notes, lists, favorites, study plan settings, My Talk of the Day settings | App Functionality | Yes | No |
| Usage Data → **Product Interaction** | Reading history, read marks, streak and study days (signed in); **new: the anonymous daily read count** (everyone) | App Functionality, **Analytics (new)** | Yes | No |

Notes on the judgment calls:
- **Product Interaction is the only row that changes.** Add **Analytics** as
  a purpose. Apple asks "linked to the user?" once per data type, not per
  purpose. Synced reading history is linked to the account, so the answer
  stays **Yes**, even though the new count on its own isn't linked. If a
  reviewer asks, privacy.html explains both.
- **Don't add:** Payment Info (Apple and Google process tips, the app never
  sees card details), Device ID (none is sent), Crash Data, Performance
  Data, Diagnostics, Location, Contacts, Search History (searches stay on
  the device), Browsing History.
- **Optional disclosure** doesn't apply here: the count is sent regularly
  and isn't optional.

---

## Google Play — Play Console → App content → Data safety

**Does your app collect or share any of the required user data types?** Yes

**Is all of the user data collected by your app encrypted in transit?** Yes
(everything goes over HTTPS)

**Do you provide a way for users to request that their data is deleted?** Yes.
In the app: Settings → Delete My Account. Web link:
`https://findatalk.com/delete-account.html`

**Data types, and the answers for each:**

| Category → type | Collected | Shared | Processed ephemerally? | Required or optional | Purposes |
|---|---|---|---|---|---|
| Personal info → **Name** | Yes | No | No | Optional | App functionality, Account management |
| Personal info → **Email address** | Yes | No | No | Optional | App functionality, Account management |
| Personal info → **User IDs** | Yes | No | No | Optional | App functionality, Account management |
| Financial info → **Purchase history** | Yes | No | No | Optional | App functionality |
| App activity → **App interactions** | Yes | No | No | **Required (changed)** | App functionality, **Analytics (new)** |
| App activity → **Other user-generated content** | Yes | No | No | Optional | App functionality |

Notes on the judgment calls:
- **App interactions changes in two ways.** Add **Analytics**, and switch
  from Optional to **Required**. Accounts are optional, but the anonymous
  daily count has no off switch, so some app-interaction data is always
  collected. Google's form says Required when a person can't opt out of any
  part of it.
- **"Shared": No for every row.** Shared lists show other members a display
  name and who added which talk, but only because the person chose to share
  the list. Google doesn't count that as sharing, and neither do transfers
  to a service provider (Firebase).
- **Don't add:** Financial info → payment info (handled by Google Play
  Billing), Device or other IDs, Location, App info and performance (no crash
  logs or diagnostics), In-app search history (searches stay on the device),
  Web browsing.
- **Security practices:** don't claim an independent security review.

---

## Before submitting 1.8.6

1. Update both forms. On Google Play, Data safety is reviewed along with
   the release, so save it before you roll out.
2. privacy.html already describes the count (live since 2026-12-16), so the
   policy link stays the same.
