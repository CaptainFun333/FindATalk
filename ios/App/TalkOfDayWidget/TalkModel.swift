import Foundation

/// Mirrors the `[title, speaker, year, month, urlSlug]` tuple shape used by
/// docs/data.json / docs/index.html's TALKS array, and the Android widget's
/// TalkOfDayWidgetProvider.Talk — keep all three in sync.
struct Talk {
    let title: String
    let speaker: String
    let year: Int
    let month: String
    let urlSlug: String
    /// Official Church topic tags for this talk (TOPIC_LOOKUP in
    /// docs/index.html) — only used to find each CURATED_HOLIDAYS
    /// entry's eligible pool (e.g. "christmas", "easter").
    let topics: Set<String>

    var key: String { "\(year)|\(month)|\(urlSlug)" }

    var url: URL? {
        URL(string: "https://www.churchofjesuschrist.org/study/general-conference/\(year)/\(month)/\(urlSlug)?lang=eng")
    }
}

/// One curated-holiday rule — port of a CURATED_HOLIDAYS entry in
/// docs/index.html. `topic` is an official Church topic tag; `matches`
/// decides whether a given date is that holiday this year.
private struct Holiday {
    let topic: String
    let matches: (Date, Calendar) -> Bool
}

/// Loads talks from the widget extension's own bundled copy of data.json
/// and picks the same deterministic "Talk of the Day" as the web app and
/// the Android widget. This is a straight port of talkOfTheDay()/
/// cyclePick()/CURATED_HOLIDAYS/localDayNumber()/splitmix32() in
/// docs/index.html — don't let the three drift apart.
enum TalkStore {
    /// Port of CURATED_HOLIDAYS in docs/index.html — keep in sync. New
    /// Year's Day maps to "hope" rather than something more on-the-nose
    /// like "repentance" — both fit, but "hope" reads better for a
    /// first-of-the-year pick.
    private static let curatedHolidays: [Holiday] = [
        Holiday(topic: "hope", matches: { date, cal in fixedDate(date, cal, month: 1, day: 1) }),
        Holiday(topic: "love", matches: { date, cal in fixedDate(date, cal, month: 2, day: 14) }),
        Holiday(topic: "relief-society", matches: { date, cal in fixedDate(date, cal, month: 3, day: 17) }),
        Holiday(topic: "easter", matches: { date, cal in isEasterSunday(date, cal) }),
        Holiday(topic: "restoration", matches: { date, cal in fixedDate(date, cal, month: 4, day: 6) }),
        Holiday(topic: "motherhood", matches: { date, cal in isNthWeekdayOfMonth(date, cal, month: 5, weekday: 1, n: 2) }),
        Holiday(topic: "priesthood", matches: { date, cal in fixedDate(date, cal, month: 5, day: 15) }),
        Holiday(topic: "fatherhood", matches: { date, cal in isNthWeekdayOfMonth(date, cal, month: 6, weekday: 1, n: 3) }),
        Holiday(topic: "freedom", matches: { date, cal in fixedDate(date, cal, month: 7, day: 4) }),
        Holiday(topic: "pioneers", matches: { date, cal in fixedDate(date, cal, month: 7, day: 24) }),
        Holiday(topic: "gratitude", matches: { date, cal in isNthWeekdayOfMonth(date, cal, month: 11, weekday: 5, n: 4) }),
        Holiday(topic: "christmas", matches: { date, cal in fixedDate(date, cal, month: 12, day: 25) }),
    ]

    /// True when `date` falls on `month`/`day` (1-indexed, as Calendar
    /// components use) regardless of year.
    private static func fixedDate(_ date: Date, _ cal: Calendar, month: Int, day: Int) -> Bool {
        let c = cal.dateComponents([.month, .day], from: date)
        return c.month == month && c.day == day
    }

    /// Port of isNthWeekdayOfMonth() in docs/index.html — keep in sync.
    /// True when `date` is the n-th occurrence of `weekday` (Calendar's
    /// 1=Sunday..7=Saturday) in `month` (1=January..12=December) — e.g.
    /// Thanksgiving is the 4th Thursday of November.
    private static func isNthWeekdayOfMonth(_ date: Date, _ cal: Calendar, month: Int, weekday: Int, n: Int) -> Bool {
        let c = cal.dateComponents([.month, .day, .weekday], from: date)
        guard c.month == month, c.weekday == weekday, let day = c.day else { return false }
        return ((day - 1) / 7) + 1 == n
    }

    /// The bundled copy only changes with an App Store build, so the app
    /// also mirrors the live talk list into the App Group (see
    /// StreakBridgePlugin.setTalks). Adding a conference changes the talk
    /// count, which re-partitions cyclePick(), so a stale list here makes
    /// the widget disagree with the app. Whichever list has more talks is
    /// the newer one (talks are only ever added).
    static func loadTalks() -> [Talk] {
        let bundled = bundledTalks()
        let mirrored = mirroredTalks()
        return mirrored.count > bundled.count ? mirrored : bundled
    }

    static func bundledTalks() -> [Talk] {
        guard let url = Bundle.main.url(forResource: "data", withExtension: "json"),
              let data = try? Data(contentsOf: url),
              let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            return []
        }
        return parseTalks(root)
    }

    /// Must match StreakBridgePlugin.appGroupID / .talksFileName.
    static func mirroredTalks() -> [Talk] {
        guard let dir = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: "group.com.captainfun333.findatalk"),
              let data = try? Data(contentsOf: dir.appendingPathComponent("talks.json")),
              let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            return []
        }
        return parseTalks(root)
    }

    /// The published Talk of the Day schedule ("yyyy-mm-dd" -> talk key)
    /// the app mirrors alongside the talk list. The app, widget and Siri
    /// shortcut all look the day up here so they can't disagree however
    /// the talk list changes; the algorithm below only fills dates it
    /// doesn't cover. Empty until the app has run once.
    static func mirroredSchedule() -> [String: String] {
        guard let dir = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: "group.com.captainfun333.findatalk"),
              let data = try? Data(contentsOf: dir.appendingPathComponent("talks.json")),
              let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            return [:]
        }
        return root["totdSchedule"] as? [String: String] ?? [:]
    }

    /// A talk the schedule names that isn't in the talk list — from 2027,
    /// December 1-25 can name Christmas devotional talks (christmasSeasonPick
    /// in docs/index.html). The app mirrors just their title and speaker as
    /// `scheduleTalks` ("year|month|slug" -> [title, speaker]); the widget
    /// and Siri shortcut only show those two and open the app on tap.
    static func mirroredScheduleTalk(_ key: String) -> Talk? {
        guard let dir = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: "group.com.captainfun333.findatalk"),
              let data = try? Data(contentsOf: dir.appendingPathComponent("talks.json")),
              let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let extras = root["scheduleTalks"] as? [String: [String]],
              let row = extras[key], row.count >= 2 else {
            return nil
        }
        let parts = key.split(separator: "|", maxSplits: 2).map(String.init)
        guard parts.count == 3, let year = Int(parts[0]) else { return nil }
        return Talk(title: row[0], speaker: row[1], year: year, month: parts[1], urlSlug: parts[2], topics: [])
    }

    static func parseTalks(_ root: [String: Any]) -> [Talk] {
        guard let talksRaw = root["talks"] as? [[Any]] else { return [] }

        let topicLookup = root["topicLookup"] as? [String: [String]] ?? [:]

        return talksRaw.compactMap { row -> Talk? in
            guard row.count >= 5,
                  let title = row[0] as? String,
                  let speaker = row[1] as? String,
                  let month = row[3] as? String,
                  let urlSlug = row[4] as? String else { return nil }

            let year: Int
            if let y = row[2] as? Int {
                year = y
            } else if let y = row[2] as? String, let parsed = Int(y) {
                year = parsed
            } else {
                return nil
            }

            let topics = Set(topicLookup["\(year)|\(month)|\(urlSlug)"] ?? [])
            return Talk(title: title, speaker: speaker, year: year, month: month, urlSlug: urlSlug, topics: topics)
        }
    }

    /// Must match StreakBridgePlugin.myTotdKey and MY_TOTD_NATIVE_KEY in
    /// docs/index.html.
    static let myTotdKey = "findATalkMyTotd"

    /// Idea 97 — today's My Talk of the Day, or nil to show everyone's.
    /// The app works out the next 30 days itself and mirrors them as
    /// `{mode: "mine"|"official", days: {"yyyy-mm-dd": [key, title, speaker]}}`
    /// (mirrorMyTotdToNative() in docs/index.html) — this never re-implements
    /// the pick. nil when the person chose everyone's talk for the widget
    /// and Siri, on special days (the app leaves them out of `days`), past
    /// the end of the map, or before the app has mirrored one. The Talk it
    /// returns carries only title and speaker (keys can be devotionals,
    /// which have no Gospel Library conference URL); tapping opens the app.
    static func myTalkOfTheDay(date: Date = Date()) -> Talk? {
        guard let raw = UserDefaults(suiteName: "group.com.captainfun333.findatalk")?.string(forKey: myTotdKey),
              let data = raw.data(using: .utf8),
              let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              root["mode"] as? String == "mine",
              let days = root["days"] as? [String: [String]] else {
            return nil
        }
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone.current
        let c = calendar.dateComponents([.year, .month, .day], from: date)
        let dateKey = String(format: "%04d-%02d-%02d", c.year ?? 0, c.month ?? 0, c.day ?? 0)
        guard let row = days[dateKey], row.count >= 3 else { return nil }
        let parts = row[0].split(separator: "|", maxSplits: 2).map(String.init)
        guard parts.count == 3, let year = Int(parts[0]) else { return nil }
        return Talk(title: row[1], speaker: row[2], year: year, month: parts[1], urlSlug: parts[2], topics: [])
    }

    /// Port of isConferenceDay() in docs/index.html — keep in sync (and
    /// with ConferenceWeekend.java and functions/totd.js). General
    /// Conference is the first Sunday of April and of October plus the
    /// Saturday before it, which can land on the last day of March or
    /// September. On those days there is no Talk of the Day: the app
    /// shows a "Are you participating in General Conference today?" card
    /// instead (idea 87), and the widget and Siri shortcut follow suit.
    static func isConferenceDay(_ date: Date = Date()) -> Bool {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone.current
        let weekday = calendar.component(.weekday, from: date) // 1 = Sunday ... 7 = Saturday
        let sunday: Date
        if weekday == 1 {
            sunday = date
        } else if weekday == 7, let next = calendar.date(byAdding: .day, value: 1, to: date) {
            sunday = next
        } else {
            return false
        }
        let c = calendar.dateComponents([.month, .day], from: sunday)
        guard let month = c.month, let day = c.day else { return false }
        return (month == 4 || month == 10) && day <= 7
    }

    /// Port of talkOfTheDay() in docs/index.html — keep in sync. Checks
    /// today's curated holidays first, then falls back to the no-repeat
    /// cycle shuffle. Returns nil on a General Conference day (see
    /// isConferenceDay above) — callers that need to tell that apart from
    /// "the data didn't load" check isConferenceDay themselves.
    static func talkOfTheDay(from talks: [Talk], date: Date = Date()) -> Talk? {
        guard !talks.isEmpty else { return nil }
        if isConferenceDay(date) { return nil }

        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone.current

        // TEMPORARY hold — mirror of TOTD_HELD_BACK in docs/index.html (see
        // DECISIONS.md, 2026-10-08): until Jan 8 2027 the October 2026
        // conference stays out of the daily pool so every installed
        // widget/app build agrees. Remove together with the JS copy.
        let c = calendar.dateComponents([.year, .month, .day], from: date)

        // The published schedule wins over the algorithm (see
        // mirroredSchedule above).
        let dateKey = String(format: "%04d-%02d-%02d", c.year ?? 0, c.month ?? 0, c.day ?? 0)
        if let scheduledKey = mirroredSchedule()[dateKey] {
            if let scheduled = talks.first(where: { $0.key == scheduledKey }) {
                return scheduled
            }
            // Christmas season: the schedule can name a Christmas devotional
            // talk, which isn't in the talk list (see scheduleTalks above).
            if let extra = mirroredScheduleTalk(scheduledKey) {
                return extra
            }
        }

        let held = (c.year ?? 0, c.month ?? 0, c.day ?? 0) < (2027, 1, 8)
        let sorted = talks
            .filter { !(held && $0.key.hasPrefix("2026|10|")) }
            .sorted { $0.key < $1.key }

        for holiday in curatedHolidays where holiday.matches(date, calendar) {
            let year = calendar.component(.year, from: date)
            if let pick = curatedHolidayPick(holiday, sorted, year) {
                return pick
            }
            break // no talk carries that topic yet — fall through to the cycle
        }

        return cyclePick(sorted, localDayNumber(date))
    }

    /// Port of cyclePick() in docs/index.html — keep in sync. Groups days
    /// into cycles of exactly `sorted.count` consecutive days, each with
    /// its own seeded shuffle, so every talk airs once before any talk
    /// repeats.
    private static func cyclePick(_ sorted: [Talk], _ dayNumber: Int) -> Talk {
        let cycleLength = sorted.count
        let cycleNumber = Int(floor(Double(dayNumber) / Double(cycleLength)))
        let positionInCycle = ((dayNumber % cycleLength) + cycleLength) % cycleLength
        let order = seededShuffledIndices(cycleLength, splitmix32(UInt32(truncatingIfNeeded: cycleNumber)))
        return sorted[order[positionInCycle]]
    }

    /// Port of seededShuffledIndices() in docs/index.html — keep in sync.
    /// Deterministic Fisher-Yates shuffle of [0, count) seeded by `seed`,
    /// re-mixing through splitmix32 on every draw.
    private static func seededShuffledIndices(_ count: Int, _ seed: UInt32) -> [Int] {
        var idx = Array(0..<count)
        var state = seed
        var i = count - 1
        while i > 0 {
            state = splitmix32(state)
            let j = Int(state % UInt32(i + 1))
            idx.swapAt(i, j)
            i -= 1
        }
        return idx
    }

    /// Port of curatedHolidayPick() in docs/index.html — keep in sync.
    /// Returns nil if no talk in the current data carries this holiday's
    /// topic yet.
    private static func curatedHolidayPick(_ holiday: Holiday, _ sorted: [Talk], _ year: Int) -> Talk? {
        let eligible = sorted.filter { $0.topics.contains(holiday.topic) }
        guard !eligible.isEmpty else { return nil }
        let seed = UInt32(truncatingIfNeeded: year) ^ 0x5a5a5a5a
        let index = Int(splitmix32(seed) % UInt32(eligible.count))
        return eligible[index]
    }

    /// Port of isEasterSunday()/easterSunday() in docs/index.html — keep
    /// in sync. Anonymous Gregorian algorithm (Computus).
    private static func isEasterSunday(_ date: Date, _ calendar: Calendar) -> Bool {
        let year = calendar.component(.year, from: date)
        let a = year % 19
        let b = year / 100
        let c = year % 100
        let d = b / 4
        let e = b % 4
        let f = (b + 8) / 25
        let g = (b - f + 1) / 3
        let h = (19 * a + b - d - g + 15) % 30
        let i = c / 4
        let k = c % 4
        let l = (32 + 2 * e + 2 * i - h - k) % 7
        let m = (a + 11 * h + 22 * l) / 451
        let month = (h + l - 7 * m + 114) / 31 // 3=March, 4=April
        let day = ((h + l - 7 * m + 114) % 31) + 1
        let comps = calendar.dateComponents([.month, .day], from: date)
        return comps.month == month && comps.day == day
    }

    /// Days since epoch on the device's local calendar (not UTC) — a
    /// straight port of localDayNumber() in docs/index.html. Must use the
    /// same "local midnight, floor(ms/86400000)" arithmetic as the JS
    /// version, not a timezone-independent day count, so it lines up
    /// exactly with what the web app computes on the same device.
    static func localDayNumber(_ date: Date) -> Int {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone.current
        let startOfDay = calendar.startOfDay(for: date)
        let ms = startOfDay.timeIntervalSince1970 * 1000
        return Int(floor(ms / 86400000))
    }

    /// Integer mixing hash (splitmix32), bit-for-bit match of the JS
    /// splitmix32() in docs/index.html — replaced a prior DJB2-on-string
    /// version that didn't avalanche for adjacent dates. UInt32's `&+`/`&*`
    /// overflow operators give the same mod 2^32 truncation as JS's
    /// `>>> 0` coercions and Math.imul.
    static func splitmix32(_ seed: UInt32) -> UInt32 {
        let h = seed &+ 0x9e3779b9
        var z = h
        z = (z ^ (z >> 16)) &* 0x21f0aaad
        z = (z ^ (z >> 15)) &* 0x735a2d97
        z = z ^ (z >> 15)
        return z
    }
}
