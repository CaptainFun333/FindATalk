import WidgetKit
import SwiftUI

/// What the widget shows on a General Conference day in place of the
/// Talk of the Day (idea 87) — the same two states, in the same words, as
/// the card on the app's Home screen (buildConferenceCard() in
/// docs/index.html). Keep the wording in sync with it.
enum ConferenceCard {
    /// "Are you participating in General Conference today?"
    case asking
    /// The person answered Yes in the app today.
    case joined
}

struct TalkEntry: TimelineEntry {
    let date: Date
    let talk: Talk?
    // Non-nil only on a General Conference day, when `talk` is nil by
    // design rather than because the data failed to load.
    let conference: ConferenceCard?
    let streakText: String?
    // "light" / "dark" if the person made an explicit choice with the
    // in-app toggle, nil if they haven't (still following the system
    // setting) — see ThemeStore below.
    let themeOverride: String?
    // "rose" / "slate" / "sage" / "celestial" if the person picked a
    // Color Palette in Settings, nil if they haven't (still Brass, the
    // default) — see PaletteStore below.
    let paletteOverride: String?
    // Idea 97 — true when `talk` is the person's My Talk of the Day (see
    // TalkStore.myTalkOfTheDay); the eyebrow then says so.
    var isMine: Bool = false
}

/// Read-only mirror of an explicit light/dark choice made with the in-app
/// toggle (see mirrorThemeToNative() in docs/index.html and
/// StreakBridgePlugin.setThemePreference). nil means no explicit choice
/// has ever been made (or the App Group isn't set up), in which case the
/// view falls back to the system's own colorScheme, same as before this
/// existed.
private enum ThemeStore {
    // Must match StreakBridgePlugin.appGroupID/.themeKey.
    static let appGroupID = "group.com.captainfun333.findatalk"
    static let themeKey = "findATalkTheme"

    static func currentOverride() -> String? {
        UserDefaults(suiteName: appGroupID)?.string(forKey: themeKey)
    }
}

/// Read-only mirror of a Color Palette choice made in Settings (see
/// mirrorPaletteToNative() in docs/index.html and
/// StreakBridgePlugin.setPalettePreference). nil means Brass, the
/// default.
private enum PaletteStore {
    // Must match StreakBridgePlugin.appGroupID/.paletteKey.
    static let appGroupID = "group.com.captainfun333.findatalk"
    static let paletteKey = "findATalkPalette"

    static func currentOverride() -> String? {
        UserDefaults(suiteName: appGroupID)?.string(forKey: paletteKey)
    }
}

/// Read-only mirror of renderStreak()'s text in docs/index.html — this
/// only displays whatever StreakBridgePlugin last wrote, it never
/// advances the streak itself (that only happens when the app is
/// actually opened). Returns nil if there's no streak yet, or if the App
/// Group isn't set up (see StreakBridgePlugin.swift), so the view can
/// just omit the row entirely rather than show a "0-day" default.
private enum StreakStore {
    // Must match StreakBridgePlugin.appGroupID and STREAK_KEY in
    // docs/index.html.
    static let appGroupID = "group.com.captainfun333.findatalk"
    static let streakKey = "findATalkStreak"

    private static func mirroredStreak() -> [String: Any]? {
        guard let raw = UserDefaults(suiteName: appGroupID)?.string(forKey: streakKey),
              let data = raw.data(using: .utf8),
              let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return nil }
        return obj
    }

    /// True once the person has answered Yes on the app's General
    /// Conference card today. The app tucks that day's date into the
    /// mirrored streak record as `conferenceYes` (see
    /// mirrorStreakToNative() in docs/index.html) — a stale value from an
    /// earlier conference day simply won't match today.
    static func joinedConferenceToday() -> Bool {
        guard let answered = mirroredStreak()?["conferenceYes"] as? String else { return false }
        return answered == dateSeed(Date())
    }

    static func currentText() -> String? {
        guard let obj = mirroredStreak() else { return nil }

        let count = obj["count"] as? Int ?? 0
        guard count > 0 else { return nil }
        // Same staleness check as settleStreak() in docs/index.html:
        // `lastDate` neither today nor yesterday means a full calendar day
        // was missed entirely, so the streak is broken even though `count`
        // on disk hasn't been zeroed yet — that only happens the next time
        // a talk is actually opened. Duplicated here (rather than relying
        // on the app to write the zeroed value) because getTimeline() above
        // already schedules a reload right after local midnight, so the
        // widget can show a break the moment it happens, without the app
        // ever being opened that day.
        if let lastDate = obj["lastDate"] as? String, isStale(lastDate) { return nil }
        if count == 1 { return "🔥 Day 1 — come back tomorrow to start a streak" }

        let activeDays = (obj["activeDays"] as? [Any])?.count ?? 0
        return "🔥 \(activeDays) of the last 365 — \(count)-day streak"
    }

    /// True when `lastDate` (a "yyyy-MM-dd" string, same format as
    /// localDateSeed() in docs/index.html) is neither today nor yesterday
    /// — i.e. a full calendar day was missed.
    private static func isStale(_ lastDate: String) -> Bool {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone.current

        let today = dateSeed(Date())
        if lastDate == today { return false }
        let yesterday = dateSeed(calendar.date(byAdding: .day, value: -1, to: Date()) ?? Date())
        return lastDate != yesterday
    }

    /// "yyyy-MM-dd" on the device's local calendar — same format as
    /// localDateSeed() in docs/index.html.
    private static func dateSeed(_ date: Date) -> String {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone.current
        let formatter = DateFormatter()
        formatter.calendar = calendar
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.timeZone = TimeZone.current
        formatter.dateFormat = "yyyy-MM-dd"
        return formatter.string(from: date)
    }
}

struct TalkOfDayProvider: TimelineProvider {
    func placeholder(in context: Context) -> TalkEntry {
        TalkEntry(
            date: Date(),
            talk: Talk(title: "Why Not Now?", speaker: "Neal A. Maxwell", year: 1974, month: "10", urlSlug: "why-not-now", topics: []),
            conference: nil,
            streakText: "🔥 122 of the last 365 — 10-day streak",
            themeOverride: ThemeStore.currentOverride(),
            paletteOverride: PaletteStore.currentOverride()
        )
    }

    /// nil on an ordinary day. On a General Conference day, which of the
    /// card's two states to show.
    private func conferenceCard(on date: Date) -> ConferenceCard? {
        guard TalkStore.isConferenceDay(date) else { return nil }
        return StreakStore.joinedConferenceToday() ? .joined : .asking
    }

    /// Idea 97 — My Talk of the Day when the person chose it for the widget
    /// and today is in the app's 30-day map; otherwise everyone's (special
    /// days are never in the map, so they fall through to this as well).
    private func entry(at now: Date) -> TalkEntry {
        let mine = TalkStore.myTalkOfTheDay(date: now)
        let pick = mine ?? TalkStore.talkOfTheDay(from: TalkStore.loadTalks(), date: now)
        return TalkEntry(date: now, talk: pick, conference: conferenceCard(on: now), streakText: StreakStore.currentText(), themeOverride: ThemeStore.currentOverride(), paletteOverride: PaletteStore.currentOverride(), isMine: mine != nil)
    }

    func getSnapshot(in context: Context, completion: @escaping (TalkEntry) -> Void) {
        completion(entry(at: Date()))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<TalkEntry>) -> Void) {
        let now = Date()
        let current = entry(at: now)

        // Reload right after local midnight so tomorrow's pick shows up
        // promptly, rather than waiting on WidgetKit's own daily budget.
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone.current
        let startOfToday = calendar.startOfDay(for: now)
        let startOfTomorrow = calendar.date(byAdding: .day, value: 1, to: startOfToday) ?? now.addingTimeInterval(86400)

        completion(Timeline(entries: [current], policy: .after(startOfTomorrow)))
    }
}

// Palette mirrors docs/index.html's :root custom properties (per
// data-palette, light and dark) — keep all four in sync with the web app's
// CSS "color palettes" block and Android's TalkOfDayWidgetProvider color
// constants. Unlike Android (values-night/colors.xml, resolved
// automatically by the OS for the no-override case), SwiftUI has no
// resource-qualifier system for plain Color values, so the view below
// always picks explicitly, folding in @Environment(\.colorScheme) only
// when there's no explicit theme override.
private enum TalkPalette {
    struct Scheme {
        let paperRaised: Color
        let ink: Color
        let inkSoft: Color
        let brass: Color
        let line: Color
        let burgundy: Color
    }

    struct PaletteSet {
        let light: Scheme
        let dark: Scheme
    }

    static let brass = PaletteSet(
        light: Scheme(
            paperRaised: Color(red: 0.980, green: 0.969, blue: 0.933),
            ink: Color(red: 0.110, green: 0.173, blue: 0.259),
            inkSoft: Color(red: 0.239, green: 0.302, blue: 0.392),
            brass: Color(red: 0.663, green: 0.510, blue: 0.184),
            line: Color(red: 0.788, green: 0.749, blue: 0.635),
            burgundy: Color(red: 0.431, green: 0.169, blue: 0.204)
        ),
        dark: Scheme(
            paperRaised: Color(red: 0.122, green: 0.149, blue: 0.208),
            // Pure white, not a tinted off-white — see the "dark palettes
            // use pure white ink" comment below the PaletteSet definitions.
            ink: Color(red: 1.0, green: 1.0, blue: 1.0),
            inkSoft: Color(red: 0.718, green: 0.741, blue: 0.812),
            brass: Color(red: 0.792, green: 0.647, blue: 0.314),
            line: Color(red: 0.200, green: 0.235, blue: 0.310),
            burgundy: Color(red: 0.851, green: 0.541, blue: 0.576)
        )
    )

    static let rose = PaletteSet(
        light: Scheme(
            // paperRaised/line pulled more saturated than a first draft
            // that read too close to Brass's own ivory — see the
            // "boosted Rose's light-mode saturation" comment below.
            paperRaised: Color(red: 0.984, green: 0.925, blue: 0.910),
            ink: Color(red: 0.235, green: 0.145, blue: 0.188),
            inkSoft: Color(red: 0.420, green: 0.298, blue: 0.345),
            brass: Color(red: 0.643, green: 0.353, blue: 0.447),
            line: Color(red: 0.878, green: 0.718, blue: 0.729),
            burgundy: Color(red: 0.639, green: 0.475, blue: 0.184)
        ),
        dark: Scheme(
            paperRaised: Color(red: 0.153, green: 0.102, blue: 0.125),
            ink: Color(red: 1.0, green: 1.0, blue: 1.0),
            inkSoft: Color(red: 0.788, green: 0.702, blue: 0.729),
            brass: Color(red: 0.831, green: 0.569, blue: 0.659),
            line: Color(red: 0.239, green: 0.173, blue: 0.200),
            burgundy: Color(red: 0.788, green: 0.639, blue: 0.369)
        )
    )

    static let slate = PaletteSet(
        light: Scheme(
            paperRaised: Color(red: 0.961, green: 0.969, blue: 0.980),
            ink: Color(red: 0.125, green: 0.169, blue: 0.227),
            inkSoft: Color(red: 0.298, green: 0.353, blue: 0.424),
            brass: Color(red: 0.290, green: 0.435, blue: 0.573),
            line: Color(red: 0.765, green: 0.796, blue: 0.831),
            burgundy: Color(red: 0.416, green: 0.231, blue: 0.361)
        ),
        dark: Scheme(
            paperRaised: Color(red: 0.106, green: 0.137, blue: 0.180),
            ink: Color(red: 1.0, green: 1.0, blue: 1.0),
            inkSoft: Color(red: 0.702, green: 0.741, blue: 0.788),
            brass: Color(red: 0.498, green: 0.663, blue: 0.788),
            line: Color(red: 0.173, green: 0.220, blue: 0.275),
            burgundy: Color(red: 0.788, green: 0.545, blue: 0.690)
        )
    )

    static let sage = PaletteSet(
        light: Scheme(
            // ink/inkSoft/brass/line pulled back toward neutral from a
            // first draft that saturated too many roles toward green,
            // which read as a color wash over the whole widget rather
            // than a palette — see the "rebalanced Sage" comment below.
            paperRaised: Color(red: 0.973, green: 0.969, blue: 0.925),
            ink: Color(red: 0.157, green: 0.196, blue: 0.165),
            inkSoft: Color(red: 0.361, green: 0.392, blue: 0.365),
            brass: Color(red: 0.435, green: 0.486, blue: 0.247),
            line: Color(red: 0.792, green: 0.780, blue: 0.729),
            burgundy: Color(red: 0.549, green: 0.290, blue: 0.184)
        ),
        dark: Scheme(
            paperRaised: Color(red: 0.125, green: 0.161, blue: 0.125),
            ink: Color(red: 1.0, green: 1.0, blue: 1.0),
            inkSoft: Color(red: 0.725, green: 0.761, blue: 0.710),
            brass: Color(red: 0.616, green: 0.690, blue: 0.416),
            line: Color(red: 0.200, green: 0.251, blue: 0.200),
            burgundy: Color(red: 0.851, green: 0.541, blue: 0.388)
        )
    )

    // Celestial — idea 54's secret sixth palette, only reachable in-app
    // once its own easter egg is found (see docs/index.html). No special
    // gating needed here: paletteSet(for:) below just adds one more case,
    // same as every other non-Brass palette.
    static let celestial = PaletteSet(
        light: Scheme(
            paperRaised: Color(red: 0.973, green: 0.965, blue: 1.0),
            ink: Color(red: 0.129, green: 0.122, blue: 0.239),
            inkSoft: Color(red: 0.337, green: 0.322, blue: 0.522),
            brass: Color(red: 0.706, green: 0.565, blue: 0.227),
            line: Color(red: 0.871, green: 0.831, blue: 0.949),
            burgundy: Color(red: 0.290, green: 0.247, blue: 0.561)
        ),
        dark: Scheme(
            paperRaised: Color(red: 0.086, green: 0.075, blue: 0.188),
            ink: Color(red: 1.0, green: 1.0, blue: 1.0),
            inkSoft: Color(red: 0.765, green: 0.741, blue: 0.941),
            brass: Color(red: 0.910, green: 0.827, blue: 0.541),
            line: Color(red: 0.200, green: 0.176, blue: 0.361),
            burgundy: Color(red: 0.663, green: 0.627, blue: 0.961)
        )
    )

    // Two fixes from user feedback after reviewing all four palettes live:
    // (1) every dark Scheme.ink above is now pure white (1,1,1), not a
    // tinted off-white — dark ink dominates the widget's visual weight
    // (the talk title), so any hue there read as "a color filter over the
    // whole thing," worst on Sage. (2) Rose's light paperRaised/line were
    // too close to Brass's own ivory to feel like a distinct palette;
    // Sage's light ink/inkSoft/brass/line were pulled back toward neutral
    // for the same reason (1) fixes in dark — only the brass/burgundy
    // accent roles should carry real saturation, matching how Brass
    // itself already works. Keep docs/index.html's CSS palette block and
    // Android's TalkOfDayWidgetProvider color constants in sync with
    // these exact values if either changes again.

    /// nil or any unrecognized string falls back to Brass, the default —
    /// same rule as setPalette()'s 'brass' case in docs/index.html.
    static func paletteSet(for palette: String?) -> PaletteSet {
        switch palette {
        case "rose": return rose
        case "slate": return slate
        case "sage": return sage
        case "celestial": return celestial
        default: return brass
        }
    }

    /// An explicit "light"/"dark" from entry.themeOverride wins over the
    /// system colorScheme; any other value (nil — no choice made yet, or
    /// unrecognized) falls back to following the system, same as before
    /// palettes existed. The palette override picks which of the four
    /// PaletteSets to resolve light/dark within, independent of that.
    static func resolve(paletteOverride: String?, themeOverride: String?, colorScheme: ColorScheme) -> Scheme {
        let set = paletteSet(for: paletteOverride)
        switch themeOverride {
        case "light": return set.light
        case "dark": return set.dark
        default: return colorScheme == .dark ? set.dark : set.light
        }
    }
}

struct TalkOfDayWidgetEntryView: View {
    var entry: TalkOfDayProvider.Entry
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.widgetFamily) private var widgetFamily

    var body: some View {
        let palette = TalkPalette.resolve(paletteOverride: entry.paletteOverride, themeOverride: entry.themeOverride, colorScheme: colorScheme)

        VStack(alignment: .leading, spacing: 4) {
            // "GENERAL CONFERENCE" is wider than "TALK OF THE DAY", and
            // the small widget can be under 90pt across once the system's
            // own margins come off — there it wraps to two lines and
            // pushes the question into truncating. So the small widget
            // leaves it out on conference days: the wording underneath
            // names General Conference anyway.
            let small = widgetFamily == .systemSmall
            if entry.conference == nil || !small {
                eyebrow(entry.conference != nil ? "GENERAL CONFERENCE" : entry.isMine ? "MY TALK OF THE DAY" : "TALK OF THE DAY", color: palette.brass)
            }

            if let conference = entry.conference {
                // Same words as the app's own conference card. The
                // question is far longer than a talk title, so on the
                // small widget it's set smaller and allowed to run to
                // five lines, and "Tap to answer." is left off — all so
                // the whole question shows instead of trailing off into
                // an ellipsis.
                Text(conference == .joined ? "Enjoy General Conference!" : "Are you participating in General Conference today?")
                    .font(.system(size: small ? (conference == .joined ? 15 : 12) : 16, weight: .bold, design: .serif))
                    .foregroundColor(palette.ink)
                    .lineLimit(small ? 5 : 3)
                    .minimumScaleFactor(0.8)
                if conference == .joined || !small {
                    Text(conference == .joined ? "Today counts toward your streak." : "Tap to answer.")
                        .font(.system(size: small ? 10.5 : 13, design: .serif))
                        .foregroundColor(palette.inkSoft)
                        .lineLimit(2)
                        .minimumScaleFactor(0.8)
                }
            } else if let talk = entry.talk {
                Text(talk.title)
                    .font(.system(size: 16, weight: .bold, design: .serif))
                    .foregroundColor(palette.ink)
                    .lineLimit(2)
                    .minimumScaleFactor(0.9)
                Text(talk.speaker)
                    .font(.system(size: 13, design: .serif))
                    .foregroundColor(palette.inkSoft)
                    .lineLimit(1)
            } else {
                Text("FindATalk")
                    .font(.system(size: 16, weight: .bold))
                    .foregroundColor(palette.ink)
            }

            if let streakText = entry.streakText {
                Text(streakText)
                    .font(.system(size: 10.5, weight: .bold))
                    .foregroundColor(palette.burgundy)
                    .lineLimit(1)
                    .minimumScaleFactor(0.8)
                    .padding(.top, 2)
            }

            Spacer(minLength: 0)
        }
        .padding(14)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        // Opens the app rather than the talk's URL directly, so the
        // person taps "Open This Talk" from inside it — that's the one
        // place recordOpened()/touchStreak() actually run in
        // docs/index.html, so this is what makes the streak advance at
        // all. Going straight to Safari bypassed the app entirely and
        // the streak just never moved. Requires the custom URL scheme
        // registered in App/Info.plist (CFBundleURLTypes).
        // Idea 97 — a My Talk of the Day opens the app on My Talks
        // (checkForMyTalkLink() in docs/index.html); older app builds just
        // open as before.
        .widgetURL(URL(string: entry.isMine ? "com.captainfun333.findatalk://my-talk" : "com.captainfun333.findatalk://"))
        .talkOfDayBackground(palette.paperRaised)
    }
}

private func eyebrow(_ text: String, color: Color) -> some View {
    Text(text)
        .font(.system(size: 11, weight: .bold))
        .tracking(1.1)
        .foregroundColor(color)
}

private extension View {
    /// containerBackground(for:) is required on iOS 17+ (and warns/behaves
    /// oddly without it); older OSes fall back to a plain background fill.
    @ViewBuilder
    func talkOfDayBackground(_ color: Color) -> some View {
        if #available(iOSApplicationExtension 17.0, *) {
            self.containerBackground(for: .widget) {
                color
            }
        } else {
            self.background(color)
        }
    }
}

struct TalkOfDayWidget: Widget {
    let kind: String = "TalkOfDayWidget"

    var body: some WidgetConfiguration {
        StaticConfiguration(kind: kind, provider: TalkOfDayProvider()) { entry in
            TalkOfDayWidgetEntryView(entry: entry)
        }
        .configurationDisplayName("Talk of the Day")
        .description("Shows today's Talk of the Day and your streak — tap to open the app.")
        .supportedFamilies([.systemSmall, .systemMedium])
    }
}
