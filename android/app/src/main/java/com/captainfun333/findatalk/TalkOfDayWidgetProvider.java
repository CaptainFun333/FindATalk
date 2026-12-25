package com.captainfun333.findatalk;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.TypedValue;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Home-screen widget that shows the same deterministic "Talk of the Day"
 * pick as the web app (see talkOfTheDay()/cyclePick()/CURATED_HOLIDAYS/
 * splitmix32() in docs/index.html). The algorithm here is a byte-for-byte
 * port of that JS so the widget and the app always agree on today's pick
 * — don't let them drift apart.
 *
 * Data comes from the exact same assets/public/data.json bundled for the
 * web view, read directly off disk (no WebView/JS involved), so the widget
 * works even if the app has never been opened.
 *
 * Tapping the widget opens the app rather than the talk's URL directly —
 * see updateWidget() below for why.
 */
public class TalkOfDayWidgetProvider extends AppWidgetProvider {

    private static final String TAG = "TalkOfDayWidget";

    // Custom action for the AlarmManager wake-up scheduled by
    // scheduleMidnightAlarm() below — an explicit Intent(context,
    // TalkOfDayWidgetProvider.class) delivers straight to this component
    // regardless of intent-filter, so this never needs to be (and isn't)
    // declared in AndroidManifest.xml.
    private static final String ACTION_MIDNIGHT_ALARM = "com.captainfun333.findatalk.action.MIDNIGHT_ALARM";

    private static class Talk {
        final String title;
        final String speaker;
        final String year;
        final String month;
        final String urlSlug;
        final Set<String> topics;

        Talk(String title, String speaker, String year, String month, String urlSlug, Set<String> topics) {
            this.title = title;
            this.speaker = speaker;
            this.year = year;
            this.month = month;
            this.urlSlug = urlSlug;
            this.topics = topics;
        }

        String key() {
            return year + "|" + month + "|" + urlSlug;
        }
    }

    /** One curated-holiday rule — port of a CURATED_HOLIDAYS entry in
        docs/index.html. `topic` is an official Church topic tag (see
        TOPIC_LOOKUP there); `matches` decides whether `cal` is that
        holiday this year. */
    private interface HolidayDateMatcher {
        boolean matches(Calendar cal);
    }

    private static class Holiday {
        final String topic;
        final HolidayDateMatcher matches;

        Holiday(String topic, HolidayDateMatcher matches) {
            this.topic = topic;
            this.matches = matches;
        }
    }

    /** Port of CURATED_HOLIDAYS in docs/index.html — keep in sync. New
        Year's Day maps to "hope" rather than something more on-the-nose
        like "repentance" — both fit, but "hope" reads better for a
        first-of-the-year pick. */
    private static final List<Holiday> CURATED_HOLIDAYS = java.util.Arrays.asList(
        new Holiday("hope", cal ->
            cal.get(Calendar.MONTH) == Calendar.JANUARY && cal.get(Calendar.DAY_OF_MONTH) == 1),
        new Holiday("love", cal ->
            cal.get(Calendar.MONTH) == Calendar.FEBRUARY && cal.get(Calendar.DAY_OF_MONTH) == 14),
        new Holiday("relief-society", cal ->
            cal.get(Calendar.MONTH) == Calendar.MARCH && cal.get(Calendar.DAY_OF_MONTH) == 17),
        new Holiday("easter", TalkOfDayWidgetProvider::isEasterSunday),
        new Holiday("restoration", cal ->
            cal.get(Calendar.MONTH) == Calendar.APRIL && cal.get(Calendar.DAY_OF_MONTH) == 6),
        new Holiday("motherhood", cal -> isNthWeekdayOfMonth(cal, Calendar.MAY, Calendar.SUNDAY, 2)),
        new Holiday("priesthood", cal ->
            cal.get(Calendar.MONTH) == Calendar.MAY && cal.get(Calendar.DAY_OF_MONTH) == 15),
        new Holiday("fatherhood", cal -> isNthWeekdayOfMonth(cal, Calendar.JUNE, Calendar.SUNDAY, 3)),
        new Holiday("freedom", cal ->
            cal.get(Calendar.MONTH) == Calendar.JULY && cal.get(Calendar.DAY_OF_MONTH) == 4),
        new Holiday("pioneers", cal ->
            cal.get(Calendar.MONTH) == Calendar.JULY && cal.get(Calendar.DAY_OF_MONTH) == 24),
        new Holiday("gratitude", cal -> isNthWeekdayOfMonth(cal, Calendar.NOVEMBER, Calendar.THURSDAY, 4)),
        new Holiday("christmas", cal ->
            cal.get(Calendar.MONTH) == Calendar.DECEMBER && cal.get(Calendar.DAY_OF_MONTH) == 25)
    );

    /** Port of isNthWeekdayOfMonth() in docs/index.html — keep in sync.
        True when `cal`'s date is the n-th occurrence of `weekday`
        (Calendar.SUNDAY..SATURDAY) in `month` (Calendar.JANUARY..
        DECEMBER) — e.g. Thanksgiving is the 4th Thursday of November. */
    private static boolean isNthWeekdayOfMonth(Calendar cal, int month, int weekday, int n) {
        return cal.get(Calendar.MONTH) == month
            && cal.get(Calendar.DAY_OF_WEEK) == weekday
            && ((cal.get(Calendar.DAY_OF_MONTH) - 1) / 7) + 1 == n;
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        // Runs at least once whenever a widget instance is (re)placed, and
        // also for existing instances right after an app update — the one
        // reliable place to (re-)arm the midnight alarm for someone who
        // already had the widget before this code shipped, since
        // onEnabled() only fires for a widget added AFTER it did.
        scheduleMidnightAlarm(context);
        for (int appWidgetId : appWidgetIds) {
            updateWidget(context, appWidgetManager, appWidgetId);
        }
    }

    @Override
    public void onDisabled(Context context) {
        // Last widget instance was removed — nothing left to wake up for.
        AlarmManager alarmManager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager != null) alarmManager.cancel(midnightAlarmPendingIntent(context));
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        super.onReceive(context, intent);
        String action = intent.getAction();
        // Force a refresh right at midnight (and after reboot / manual
        // clock changes) instead of waiting on the ~daily periodic update,
        // which the system is free to delay or batch. ACTION_MIDNIGHT_ALARM
        // is the belt-and-suspenders path for when DATE_CHANGED itself gets
        // deferred — e.g. the phone spent midnight asleep in Doze — see
        // scheduleMidnightAlarm() below for why this one still gets
        // through when a plain broadcast might not.
        if (Intent.ACTION_DATE_CHANGED.equals(action)
                || Intent.ACTION_TIME_CHANGED.equals(action)
                || Intent.ACTION_TIMEZONE_CHANGED.equals(action)
                || Intent.ACTION_BOOT_COMPLETED.equals(action)
                || ACTION_MIDNIGHT_ALARM.equals(action)) {
            AppWidgetManager manager = AppWidgetManager.getInstance(context);
            ComponentName provider = new ComponentName(context, TalkOfDayWidgetProvider.class);
            int[] ids = manager.getAppWidgetIds(provider);
            for (int id : ids) {
                updateWidget(context, manager, id);
            }
        }
        // Re-arm for the next midnight wherever the previously scheduled
        // alarm might now be stale or gone entirely: a reboot wipes all
        // AlarmManager state, a clock/timezone change can invalidate the
        // trigger time already queued, and the alarm firing obviously
        // needs a new one queued up for tomorrow.
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_TIME_CHANGED.equals(action)
                || Intent.ACTION_TIMEZONE_CHANGED.equals(action)
                || ACTION_MIDNIGHT_ALARM.equals(action)) {
            scheduleMidnightAlarm(context);
        }
    }

    private PendingIntent midnightAlarmPendingIntent(Context context) {
        Intent intent = new Intent(context, TalkOfDayWidgetProvider.class);
        intent.setAction(ACTION_MIDNIGHT_ALARM);
        return PendingIntent.getBroadcast(
            context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** Schedules (or re-schedules) a wake-up alarm for the next local
        midnight, using setAndAllowWhileIdle() so it can still fire while
        the device is in Doze. This is deliberately NOT the same idea as
        the DEVICE_IDLE_MODE_CHANGED broadcast attempted earlier (reverted
        — see git history): that broadcast is sent with
        FLAG_RECEIVER_REGISTERED_ONLY, which Android uses specifically to
        exclude manifest-declared receivers like this one, so it could
        never have worked here. AlarmManager's "while idle" variants are a
        completely different, OS-sanctioned mechanism for exactly this —
        breaking through Doze's normal alarm deferral — verified against
        real DEVICE_IDLE_MODE_CHANGED broadcast delivery, not just docs.
        Deliberately the *inexact* variant: setExactAndAllowWhileIdle()
        needs the SCHEDULE_EXACT_ALARM permission on Android 12+, which
        isn't worth requesting just to tighten up something already close
        enough — being a few minutes later than exact midnight is fine for
        a "what's today's talk" widget.
        Re-armed every time it fires (see onReceive() above), on every
        onUpdate() (covers a widget that already existed before this code
        shipped), and after a boot or clock/timezone change, since none of
        those carry AlarmManager state over on their own. */
    private void scheduleMidnightAlarm(Context context) {
        AlarmManager alarmManager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager == null) return;

        Calendar next = Calendar.getInstance();
        next.set(Calendar.HOUR_OF_DAY, 0);
        next.set(Calendar.MINUTE, 0);
        next.set(Calendar.SECOND, 5);
        next.set(Calendar.MILLISECOND, 0);
        next.add(Calendar.DAY_OF_MONTH, 1); // today's midnight already passed — always target tomorrow's

        alarmManager.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP, next.getTimeInMillis(), midnightAlarmPendingIntent(context));
    }

    @Override
    public void onAppWidgetOptionsChanged(Context context, AppWidgetManager appWidgetManager, int appWidgetId, Bundle newOptions) {
        // Resized: the room for larger text changed (see fitTextToHeight()).
        updateWidget(context, appWidgetManager, appWidgetId);
    }

    /**
     * Idea 64 — the rows follow the phone's text size, but the widget's
     * height doesn't, so at 2x a one-row widget cut off the speaker. Lets
     * text grow only as far as this widget's height has room for. At the
     * standard text size nothing changes: the layout's own sizes stand.
     */
    private void fitTextToHeight(Context context, AppWidgetManager manager, int appWidgetId, RemoteViews views, boolean hasStreak) {
        int height = manager.getAppWidgetOptions(appWidgetId).getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0);
        // Padding and row gaps, then the rows' line heights, from
        // widget_talk_of_day.xml at 1x. Keep in step with it.
        float gaps = hasStreak ? 25f : 23f;
        float rows = hasStreak ? 59f : 47f;
        float limit = height > 0 ? Math.max(1f, (height - gaps) / rows) : 1f;
        fitText(context, views, R.id.widget_eyebrow, 11f, limit);
        fitText(context, views, R.id.widget_title, 13f, limit);
        fitText(context, views, R.id.widget_speaker, 11f, limit);
        fitText(context, views, R.id.widget_streak, 10.5f, limit);
    }

    private static void fitText(Context context, RemoteViews views, int viewId, float sp, float limit) {
        DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        float wanted = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, metrics) / metrics.density;
        if (wanted > sp * limit) {
            views.setTextViewTextSize(viewId, TypedValue.COMPLEX_UNIT_DIP, sp * limit);
        } else {
            views.setTextViewTextSize(viewId, TypedValue.COMPLEX_UNIT_SP, sp);
        }
    }

    private void updateWidget(Context context, AppWidgetManager appWidgetManager, int appWidgetId) {
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_talk_of_day);
        Talk pick = null;
        try {
            pick = talkOfTheDay(context, loadTalks(context));
        } catch (Exception e) {
            Log.e(TAG, "Failed to compute Talk of the Day", e);
        }

        String[] myPick = myTalkOfTheDay(context);

        // The launcher applies each update onto the widget already on
        // screen, so anything a branch below changes stays changed until it
        // is set back. Start every update from the layout's own defaults,
        // or a "My Talk of the Day" label or the conference question
        // outlives its day.
        views.setTextViewText(R.id.widget_eyebrow, context.getString(R.string.widget_eyebrow));
        views.setViewVisibility(R.id.widget_title, android.view.View.VISIBLE);
        views.setViewVisibility(R.id.widget_speaker, android.view.View.VISIBLE);
        views.setViewVisibility(R.id.widget_conference_question, android.view.View.GONE);

        String streakText = streakText(context);
        if (streakText != null) {
            views.setTextViewText(R.id.widget_streak, streakText);
            views.setViewVisibility(R.id.widget_streak, android.view.View.VISIBLE);
        } else {
            views.setViewVisibility(R.id.widget_streak, android.view.View.GONE);
        }
        fitTextToHeight(context, appWidgetManager, appWidgetId, views, streakText != null);

        // Idea 87 — on a General Conference day there is no Talk of the
        // Day (talkOfTheDay() returns null by design). Show the same two
        // states, in the same words, as the card on the app's Home screen
        // (buildConferenceCard() in docs/index.html) — keep the wording in
        // sync with it and with TalkOfDayWidget.swift.
        if (ConferenceWeekend.isConferenceDay(Calendar.getInstance())) {
            views.setTextViewText(R.id.widget_eyebrow, context.getString(R.string.widget_eyebrow_conference));
            if (joinedConferenceToday(context)) {
                views.setTextViewText(R.id.widget_title, context.getString(R.string.widget_conference_joined));
                views.setTextViewText(R.id.widget_speaker, context.getString(R.string.widget_conference_joined_detail));
            } else {
                // The question doesn't fit on the title's single line, so
                // it has its own two-line, shrink-to-fit view (see the
                // layout). The title and the line under it are dropped to
                // make the room: this card can be as short as one launcher
                // row, and the streak row matters more here.
                views.setViewVisibility(R.id.widget_title, android.view.View.GONE);
                views.setViewVisibility(R.id.widget_speaker, android.view.View.GONE);
                views.setViewVisibility(R.id.widget_conference_question, android.view.View.VISIBLE);
            }
        } else if (myPick != null) {
            // Idea 97 — the person chose "My Talk of the Day" for the
            // widget in the app's Settings. Special days never get here:
            // the app leaves them out of the map, so the shared pick below
            // shows instead.
            views.setTextViewText(R.id.widget_eyebrow, context.getString(R.string.widget_eyebrow_mine));
            views.setTextViewText(R.id.widget_title, myPick[0]);
            views.setTextViewText(R.id.widget_speaker, myPick[1]);
        } else if (pick != null) {
            views.setTextViewText(R.id.widget_title, pick.title);
            views.setTextViewText(R.id.widget_speaker, pick.speaker);
        } else {
            views.setTextViewText(R.id.widget_title, context.getString(R.string.app_name));
            views.setTextViewText(R.id.widget_speaker, "");
        }

        applyAppearanceOverride(context, views);

        // Tapping opens the app (not the talk directly in a browser) so
        // the person taps "Open This Talk" from inside it — that's the
        // one place recordOpened()/touchStreak() actually run, so this is
        // what makes the streak advance at all. Going straight to the
        // browser bypassed the app entirely and the streak just never
        // moved.
        Intent launchIntent = new Intent(context, MainActivity.class);
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        // Tells MainActivity to reset the WebView back to Home instead of
        // resuming wherever it was left — see maybeGoHome() there.
        launchIntent.putExtra(MainActivity.EXTRA_OPEN_HOME, true);
        if (myPick != null) {
            // Lands the app on Home's My Talks side. Sent as a VIEW of the
            // app's own URL (not an extra) so @capacitor/app hands it to
            // the page both ways: getLaunchUrl() on a cold start and
            // appUrlOpen when the app is already running — see
            // checkForMyTalkLink() in docs/index.html.
            launchIntent.setAction(Intent.ACTION_VIEW);
            launchIntent.setData(android.net.Uri.parse(MY_TOTD_LINK));
        }
        PendingIntent pendingIntent = PendingIntent.getActivity(
            context,
            appWidgetId,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        views.setOnClickPendingIntent(R.id.widget_root, pendingIntent);

        appWidgetManager.updateAppWidget(appWidgetId, views);
    }

    // Written by mirrorStreakToNative() in docs/index.html via
    // @capacitor/preferences, whose Android implementation always uses a
    // SharedPreferences file named "CapacitorStorage" (its hardcoded
    // default) regardless of anything in capacitor.config.json — keep
    // both names in sync if that ever changes.
    private static final String STREAK_PREFS_NAME = "CapacitorStorage";
    private static final String STREAK_KEY = "findATalkStreak";

    // Idea 97 — written by mirrorMyTotdToNative() in docs/index.html:
    // {"mode":"mine"|"official","days":{"yyyy-MM-dd":[key,title,speaker]}},
    // the next 30 days of the person's own picks, worked out by the app so
    // the widget never has to port the pick algorithm.
    private static final String MY_TOTD_KEY = "findATalkMyTotd";
    private static final String MY_TOTD_LINK = "com.captainfun333.findatalk://my-talk";

    /** {title, speaker} of today's My Talk of the Day, or null when the
        widget should show everyone's Talk of the Day: the person didn't
        choose "mine", today isn't in the map (a special day, or the app
        hasn't been opened for 30 days), or nothing can be read. */
    private String[] myTalkOfTheDay(Context context) {
        try {
            SharedPreferences prefs = context.getSharedPreferences(STREAK_PREFS_NAME, Context.MODE_PRIVATE);
            String raw = prefs.getString(MY_TOTD_KEY, null);
            if (raw == null) return null;
            JSONObject obj = new JSONObject(raw);
            if (!"mine".equals(obj.optString("mode"))) return null;
            JSONObject days = obj.optJSONObject("days");
            if (days == null) return null;
            JSONArray row = days.optJSONArray(dateSeed(Calendar.getInstance()));
            if (row == null || row.length() < 3) return null;
            String title = row.optString(1, "");
            if (title.isEmpty()) return null;
            return new String[] { title, row.optString(2, "") };
        } catch (Exception e) {
            Log.e(TAG, "Failed to read My Talk of the Day", e);
            return null;
        }
    }

    /** Read-only mirror of renderStreak()'s text in docs/index.html —
        this only displays whatever the app last wrote, it never advances
        the streak itself (that only happens when the app is actually
        opened). Returns null if there's no streak yet, so the caller can
        hide the row entirely rather than show a "0-day" default. */
    /** The streak record the app last mirrored, or null if there isn't
        one (or it can't be read). */
    private JSONObject mirroredStreak(Context context) throws Exception {
        SharedPreferences prefs = context.getSharedPreferences(STREAK_PREFS_NAME, Context.MODE_PRIVATE);
        String raw = prefs.getString(STREAK_KEY, null);
        return raw == null ? null : new JSONObject(raw);
    }

    /** True once the person has answered Yes on the app's General
        Conference card today. The app tucks that day's date into the
        mirrored streak record as `conferenceYes` (see
        mirrorStreakToNative() in docs/index.html) — a stale value from an
        earlier conference day simply won't match today. */
    private boolean joinedConferenceToday(Context context) {
        try {
            JSONObject obj = mirroredStreak(context);
            if (obj == null || obj.isNull("conferenceYes")) return false;
            return dateSeed(Calendar.getInstance()).equals(obj.optString("conferenceYes", null));
        } catch (Exception e) {
            Log.e(TAG, "Failed to read conference answer", e);
            return false;
        }
    }

    private String streakText(Context context) {
        try {
            JSONObject obj = mirroredStreak(context);
            if (obj == null) return null;

            int count = obj.optInt("count", 0);
            if (count <= 0) return null;
            // Same staleness check as settleStreak() in docs/index.html:
            // `lastDate` neither today nor yesterday means a full calendar
            // day was missed entirely, so the streak is broken even though
            // `count` on disk hasn't been zeroed yet — that only happens
            // the next time a talk is actually opened. Duplicated here
            // (rather than relying on the app to write the zeroed value)
            // because onReceive() above already forces a redraw right at
            // local midnight — so the widget can show a break the moment
            // it happens, without the app ever being opened that day.
            String lastDate = obj.isNull("lastDate") ? null : obj.optString("lastDate", null);
            if (lastDate != null && isStale(lastDate)) return null;
            if (count == 1) return "🔥 Day 1 — come back tomorrow to start a streak";

            JSONArray activeDaysJson = obj.optJSONArray("activeDays");
            int activeDays = activeDaysJson != null ? activeDaysJson.length() : 0;
            return String.format(Locale.US, "🔥 %d of the last 365 — %d-day streak", activeDays, count);
        } catch (Exception e) {
            Log.e(TAG, "Failed to read streak", e);
            return null;
        }
    }

    /** True when `lastDate` (a "yyyy-MM-dd" string, same format as
        localDateSeed() in docs/index.html) is neither today nor
        yesterday — i.e. a full calendar day was missed. Calendar-based
        (not java.time) since minSdkVersion 24 predates java.time without
        desugaring. */
    private static boolean isStale(String lastDate) {
        Calendar cal = Calendar.getInstance();
        String today = dateSeed(cal);
        if (lastDate.equals(today)) return false;
        cal.add(Calendar.DAY_OF_MONTH, -1);
        String yesterday = dateSeed(cal);
        return !lastDate.equals(yesterday);
    }

    private static String dateSeed(Calendar cal) {
        return String.format(Locale.US, "%04d-%02d-%02d",
            cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH));
    }

    // Written by mirrorThemeToNative() in docs/index.html, same
    // SharedPreferences file as the streak — see the comment above
    // STREAK_PREFS_NAME. Value is "light"/"dark" if the person made an
    // explicit choice with the in-app toggle, or absent if they haven't
    // (still following the system setting).
    private static final String THEME_KEY = "findATalkTheme";

    // Literal hex values (not @color/widget_* resource references) for
    // both palettes — must match values/colors.xml (light) and
    // values-night/colors.xml (dark). A resource reference re-resolves
    // against whatever the device's CURRENT night mode is at render time,
    // which is exactly the auto-follow-system behavior an explicit
    // override needs to bypass; RemoteViews.setTextColor()/
    // setBackgroundResource() below only accept literal values/resource
    // ids anyway, not something that could re-resolve later.
    private static final int LIGHT_INK = Color.parseColor("#1C2C42");
    private static final int LIGHT_INK_SOFT = Color.parseColor("#3D4D64");
    private static final int LIGHT_BRASS = Color.parseColor("#A9822F");
    private static final int LIGHT_BURGUNDY = Color.parseColor("#6E2B34");
    private static final int DARK_INK = Color.parseColor("#FFFFFF");
    private static final int DARK_INK_SOFT = Color.parseColor("#B7BDCF");
    private static final int DARK_BRASS = Color.parseColor("#CAA550");
    private static final int DARK_BURGUNDY = Color.parseColor("#D98A93");

    // Written by mirrorPaletteToNative() in docs/index.html, same
    // SharedPreferences file as theme/streak. Value is 'rose'/'slate'/
    // 'sage'/'celestial' if the person picked a Color Palette in Settings,
    // or absent if they haven't (still Brass, the default — the
    // LIGHT_*/DARK_* constants above and their two drawables cover that
    // case already).
    private static final String PALETTE_KEY = "findATalkPalette";

    // One more literal color set per non-Brass palette, same reasoning as
    // LIGHT_*/DARK_* above — must match docs/index.html's
    // :root[data-palette="X"] / :root[data-theme="dark"][data-palette="X"]
    // --ink/--ink-soft/--brass/--burgundy.
    private static final int LIGHT_ROSE_INK = Color.parseColor("#3C2530");
    private static final int LIGHT_ROSE_INK_SOFT = Color.parseColor("#6B4C58");
    private static final int LIGHT_ROSE_ACCENT = Color.parseColor("#A45A72");
    private static final int LIGHT_ROSE_ACCENT2 = Color.parseColor("#A3792F");
    private static final int DARK_ROSE_INK = Color.parseColor("#FFFFFF");
    private static final int DARK_ROSE_INK_SOFT = Color.parseColor("#C9B3BA");
    private static final int DARK_ROSE_ACCENT = Color.parseColor("#D491A8");
    private static final int DARK_ROSE_ACCENT2 = Color.parseColor("#C9A35E");

    private static final int LIGHT_SLATE_INK = Color.parseColor("#202B3A");
    private static final int LIGHT_SLATE_INK_SOFT = Color.parseColor("#4C5A6C");
    private static final int LIGHT_SLATE_ACCENT = Color.parseColor("#4A6F92");
    private static final int LIGHT_SLATE_ACCENT2 = Color.parseColor("#6A3B5C");
    private static final int DARK_SLATE_INK = Color.parseColor("#FFFFFF");
    private static final int DARK_SLATE_INK_SOFT = Color.parseColor("#B3BDC9");
    private static final int DARK_SLATE_ACCENT = Color.parseColor("#7FA9C9");
    private static final int DARK_SLATE_ACCENT2 = Color.parseColor("#C98BB0");

    private static final int LIGHT_SAGE_INK = Color.parseColor("#28322A");
    private static final int LIGHT_SAGE_INK_SOFT = Color.parseColor("#5C645D");
    private static final int LIGHT_SAGE_ACCENT = Color.parseColor("#6F7C3F");
    private static final int LIGHT_SAGE_ACCENT2 = Color.parseColor("#8C4A2F");
    private static final int DARK_SAGE_INK = Color.parseColor("#FFFFFF");
    private static final int DARK_SAGE_INK_SOFT = Color.parseColor("#B9C2B5");
    private static final int DARK_SAGE_ACCENT = Color.parseColor("#9DB06A");
    private static final int DARK_SAGE_ACCENT2 = Color.parseColor("#D98A63");

    // Celestial — idea 54's secret sixth palette, only reachable in-app
    // once its own easter egg is found (see docs/index.html). No special
    // handling needed here beyond that: mirrorPaletteToNative() writes
    // whatever string setPalette() gives it regardless of which palette
    // it is, so this widget just needs its own literal color set like
    // every other non-Brass palette above.
    private static final int LIGHT_CELESTIAL_INK = Color.parseColor("#211F3D");
    private static final int LIGHT_CELESTIAL_INK_SOFT = Color.parseColor("#565285");
    private static final int LIGHT_CELESTIAL_ACCENT = Color.parseColor("#B4903A");
    private static final int LIGHT_CELESTIAL_ACCENT2 = Color.parseColor("#4A3F8F");
    private static final int DARK_CELESTIAL_INK = Color.parseColor("#FFFFFF");
    private static final int DARK_CELESTIAL_INK_SOFT = Color.parseColor("#C3BDF0");
    private static final int DARK_CELESTIAL_ACCENT = Color.parseColor("#E8D38A");
    private static final int DARK_CELESTIAL_ACCENT2 = Color.parseColor("#A9A0F5");

    /** True if the system is currently in night mode — used as the
        fallback when a palette is set but no explicit Light/Dark choice
        has been made, since a non-Brass palette can't rely on the
        layout's @color/widget_* (values/values-night) resources, which
        only know about Brass. */
    private boolean isSystemDark(Context context) {
        int mode = context.getResources().getConfiguration().uiMode
            & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
        return mode == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }

    /** No-op only in the one case that needs nothing extra: Brass (the
        default palette) with no explicit theme choice either — the
        layout's own @color/widget_* references (auto light/dark via
        values/values-night) already handle "follow the system setting"
        correctly with zero extra code, exactly as before palettes
        existed. Every other combination (an explicit theme choice, a
        non-Brass palette, or both) picks a literal color set instead,
        since @color/widget_* only ever resolves to Brass. */
    private void applyAppearanceOverride(Context context, RemoteViews views) {
        SharedPreferences prefs = context.getSharedPreferences(STREAK_PREFS_NAME, Context.MODE_PRIVATE);
        String theme = prefs.getString(THEME_KEY, null);
        String palette = prefs.getString(PALETTE_KEY, "brass");
        if ("brass".equals(palette) && theme == null) return;

        boolean dark = "dark".equals(theme) || (theme == null && isSystemDark(context));

        int backgroundRes;
        int ink, inkSoft, accent, accent2;
        switch (palette) {
            case "rose":
                backgroundRes = dark ? R.drawable.widget_background_rose_dark : R.drawable.widget_background_rose_light;
                ink = dark ? DARK_ROSE_INK : LIGHT_ROSE_INK;
                inkSoft = dark ? DARK_ROSE_INK_SOFT : LIGHT_ROSE_INK_SOFT;
                accent = dark ? DARK_ROSE_ACCENT : LIGHT_ROSE_ACCENT;
                accent2 = dark ? DARK_ROSE_ACCENT2 : LIGHT_ROSE_ACCENT2;
                break;
            case "slate":
                backgroundRes = dark ? R.drawable.widget_background_slate_dark : R.drawable.widget_background_slate_light;
                ink = dark ? DARK_SLATE_INK : LIGHT_SLATE_INK;
                inkSoft = dark ? DARK_SLATE_INK_SOFT : LIGHT_SLATE_INK_SOFT;
                accent = dark ? DARK_SLATE_ACCENT : LIGHT_SLATE_ACCENT;
                accent2 = dark ? DARK_SLATE_ACCENT2 : LIGHT_SLATE_ACCENT2;
                break;
            case "sage":
                backgroundRes = dark ? R.drawable.widget_background_sage_dark : R.drawable.widget_background_sage_light;
                ink = dark ? DARK_SAGE_INK : LIGHT_SAGE_INK;
                inkSoft = dark ? DARK_SAGE_INK_SOFT : LIGHT_SAGE_INK_SOFT;
                accent = dark ? DARK_SAGE_ACCENT : LIGHT_SAGE_ACCENT;
                accent2 = dark ? DARK_SAGE_ACCENT2 : LIGHT_SAGE_ACCENT2;
                break;
            case "celestial":
                backgroundRes = dark ? R.drawable.widget_background_celestial_dark : R.drawable.widget_background_celestial_light;
                ink = dark ? DARK_CELESTIAL_INK : LIGHT_CELESTIAL_INK;
                inkSoft = dark ? DARK_CELESTIAL_INK_SOFT : LIGHT_CELESTIAL_INK_SOFT;
                accent = dark ? DARK_CELESTIAL_ACCENT : LIGHT_CELESTIAL_ACCENT;
                accent2 = dark ? DARK_CELESTIAL_ACCENT2 : LIGHT_CELESTIAL_ACCENT2;
                break;
            default:
                backgroundRes = dark ? R.drawable.widget_background_dark : R.drawable.widget_background_light;
                ink = dark ? DARK_INK : LIGHT_INK;
                inkSoft = dark ? DARK_INK_SOFT : LIGHT_INK_SOFT;
                accent = dark ? DARK_BRASS : LIGHT_BRASS;
                accent2 = dark ? DARK_BURGUNDY : LIGHT_BURGUNDY;
        }

        views.setInt(R.id.widget_root, "setBackgroundResource", backgroundRes);
        views.setTextColor(R.id.widget_eyebrow, accent);
        views.setTextColor(R.id.widget_title, ink);
        views.setTextColor(R.id.widget_conference_question, ink);
        views.setTextColor(R.id.widget_speaker, inkSoft);
        views.setTextColor(R.id.widget_streak, accent2);
    }

    private static final String TALKS_KEY = "findATalkTalks";

    /** The bundled data.json only changes with a Play Store build, so the
        app also mirrors the live talk list into the same preferences file
        as the streak (mirrorTalksToNative() in docs/index.html). Adding a
        conference changes the talk count, which re-partitions cyclePick(),
        so a stale list makes the widget disagree with the app. Whichever
        list has more talks is the newer one (talks are only ever added). */
    private ArrayList<Talk> loadTalks(Context context) throws Exception {
        ArrayList<Talk> bundled = parseTalks(readBundledJson(context));
        ArrayList<Talk> mirrored = new ArrayList<>();
        try {
            String raw = context.getSharedPreferences(STREAK_PREFS_NAME, Context.MODE_PRIVATE)
                .getString(TALKS_KEY, null);
            if (raw != null) mirrored = parseTalks(raw);
        } catch (Exception e) {
            Log.e(TAG, "Failed to read mirrored talks", e);
        }
        return mirrored.size() > bundled.size() ? mirrored : bundled;
    }

    /** Today's talk key from the published schedule the app mirrored
        ("yyyy-mm-dd" -> "year|month|slug"), or null when the app hasn't
        mirrored one yet or the schedule doesn't cover this date. */
    private String loadScheduledKey(Context context, Calendar day) {
        try {
            String raw = context.getSharedPreferences(STREAK_PREFS_NAME, Context.MODE_PRIVATE)
                .getString(TALKS_KEY, null);
            if (raw == null) return null;
            JSONObject schedule = new JSONObject(raw).optJSONObject("totdSchedule");
            if (schedule == null) return null;
            String date = String.format(java.util.Locale.US, "%04d-%02d-%02d",
                day.get(Calendar.YEAR), day.get(Calendar.MONTH) + 1, day.get(Calendar.DAY_OF_MONTH));
            String key = schedule.optString(date, "");
            return key.isEmpty() ? null : key;
        } catch (Exception e) {
            Log.e(TAG, "Failed to read mirrored schedule", e);
            return null;
        }
    }

    /** A talk the schedule names that isn't in the talk list — from 2027,
        December 1-25 can name Christmas devotional talks (christmasSeasonPick
        in docs/index.html). The app mirrors just their title and speaker as
        `scheduleTalks` ("year|month|slug" -> [title, speaker]); the widget
        only shows those two and opens the app on tap. */
    private Talk loadScheduleTalk(Context context, String key) {
        try {
            String raw = context.getSharedPreferences(STREAK_PREFS_NAME, Context.MODE_PRIVATE)
                .getString(TALKS_KEY, null);
            if (raw == null) return null;
            JSONObject extras = new JSONObject(raw).optJSONObject("scheduleTalks");
            JSONArray row = extras == null ? null : extras.optJSONArray(key);
            String[] parts = key.split("\\|", 3);
            if (row == null || row.length() < 2 || parts.length != 3) return null;
            return new Talk(row.getString(0), row.getString(1), parts[0], parts[1], parts[2],
                Collections.<String>emptySet());
        } catch (Exception e) {
            Log.e(TAG, "Failed to read mirrored schedule talk", e);
            return null;
        }
    }

    private String readBundledJson(Context context) throws Exception {
        try (InputStream is = context.getAssets().open("public/data.json");
             BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[8192];
            int n;
            while ((n = reader.read(buf)) != -1) sb.append(buf, 0, n);
            return sb.toString();
        }
    }

    /** Reads talks and topicLookup ("year|month|slug" -> topic slugs, same
        shape as TOPIC_LOOKUP in docs/index.html) out of one data.json-shaped
        string, in a single parse. */
    private ArrayList<Talk> parseTalks(String json) throws Exception {
        ArrayList<Talk> talks = new ArrayList<>();
        {
            JSONObject root = new JSONObject(json);

            Map<String, Set<String>> topicLookup = new HashMap<>();
            JSONObject topicLookupJson = root.optJSONObject("topicLookup");
            if (topicLookupJson != null) {
                java.util.Iterator<String> keys = topicLookupJson.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    JSONArray topicsJson = topicLookupJson.optJSONArray(key);
                    Set<String> topics = new HashSet<>();
                    if (topicsJson != null) {
                        for (int i = 0; i < topicsJson.length(); i++) topics.add(topicsJson.getString(i));
                    }
                    topicLookup.put(key, topics);
                }
            }

            JSONArray talksJson = root.getJSONArray("talks");
            for (int i = 0; i < talksJson.length(); i++) {
                JSONArray t = talksJson.getJSONArray(i);
                // [title, speaker, year, month, urlSlug]
                String year = String.valueOf(t.get(2));
                String month = t.getString(3);
                String urlSlug = t.getString(4);
                Set<String> topics = topicLookup.get(year + "|" + month + "|" + urlSlug);
                talks.add(new Talk(
                    t.getString(0),
                    t.getString(1),
                    year,
                    month,
                    urlSlug,
                    topics != null ? topics : Collections.emptySet()
                ));
            }
        }
        return talks;
    }

    /** Port of talkOfTheDay()/cyclePick()/CURATED_HOLIDAYS/splitmix32()
        from docs/index.html — keep in sync. Checks today's curated
        holidays first, then falls back to the no-repeat cycle shuffle. */
    private Talk talkOfTheDay(Context context, ArrayList<Talk> talks) {
        if (talks.isEmpty()) return null;
        // No Talk of the Day on a General Conference day — see
        // ConferenceWeekend and updateWidget() above.
        if (ConferenceWeekend.isConferenceDay(Calendar.getInstance())) return null;

        // The published schedule wins over the algorithm: the app mirrors
        // data.json's totdSchedule next to the talk list (see
        // mirrorTalksToNative() in docs/index.html), and the app itself
        // reads the same one, so they can't disagree however the talk list
        // changes. Dates it doesn't cover fall through to the algorithm.
        Calendar nowCal = Calendar.getInstance();
        String scheduledKey = loadScheduledKey(context, nowCal);
        if (scheduledKey != null) {
            for (Talk t : talks) {
                if (t.key().equals(scheduledKey)) return t;
            }
            // Christmas season: the schedule can name a Christmas devotional
            // talk, which isn't in the talk list (see loadScheduleTalk()).
            Talk extra = loadScheduleTalk(context, scheduledKey);
            if (extra != null) return extra;
        }

        // TEMPORARY hold — mirror of TOTD_HELD_BACK in docs/index.html (see
        // DECISIONS.md, 2026-10-08): until Jan 8 2027 the October 2026
        // conference stays out of the daily pool so every installed
        // widget/app build agrees. Remove together with the JS copy.
        int ymd = nowCal.get(Calendar.YEAR) * 10000 + (nowCal.get(Calendar.MONTH) + 1) * 100
            + nowCal.get(Calendar.DAY_OF_MONTH);
        boolean held = ymd < 20270108;
        ArrayList<Talk> sorted = new ArrayList<>();
        for (Talk t : talks) {
            if (!(held && t.key().startsWith("2026|10|"))) sorted.add(t);
        }
        Collections.sort(sorted, new Comparator<Talk>() {
            @Override
            public int compare(Talk a, Talk b) {
                return a.key().compareTo(b.key());
            }
        });

        Calendar now = Calendar.getInstance();
        for (Holiday holiday : CURATED_HOLIDAYS) {
            if (holiday.matches.matches(now)) {
                Talk pick = curatedHolidayPick(holiday, sorted, now.get(Calendar.YEAR));
                if (pick != null) return pick;
                break; // no talk carries that topic yet — fall through to the cycle
            }
        }

        return cyclePick(sorted, localDayNumber(now));
    }

    /** Port of cyclePick() from docs/index.html — keep in sync. Groups
        days into cycles of exactly sorted.size() consecutive days, each
        with its own seeded shuffle, so every talk airs once before any
        talk repeats. */
    private Talk cyclePick(ArrayList<Talk> sorted, int dayNumber) {
        int cycleLength = sorted.size();
        int cycleNumber = Math.floorDiv(dayNumber, cycleLength);
        int positionInCycle = Math.floorMod(dayNumber, cycleLength);
        int[] order = seededShuffledIndices(cycleLength, splitmix32(cycleNumber));
        return sorted.get(order[positionInCycle]);
    }

    /** Port of seededShuffledIndices() from docs/index.html — keep in
        sync. Deterministic Fisher-Yates shuffle of [0, count) seeded by
        `seed`, re-mixing through splitmix32 on every draw. */
    private int[] seededShuffledIndices(int count, int seed) {
        int[] idx = new int[count];
        for (int i = 0; i < count; i++) idx[i] = i;
        int state = seed;
        for (int i = count - 1; i > 0; i--) {
            state = splitmix32(state);
            int j = (int) (Integer.toUnsignedLong(state) % (i + 1));
            int tmp = idx[i];
            idx[i] = idx[j];
            idx[j] = tmp;
        }
        return idx;
    }

    /** Port of curatedHolidayPick() from docs/index.html — keep in sync.
        Returns null if no talk in the current data carries this
        holiday's topic yet. */
    private Talk curatedHolidayPick(Holiday holiday, ArrayList<Talk> sorted, int year) {
        ArrayList<Talk> eligible = new ArrayList<>();
        for (Talk t : sorted) {
            if (t.topics.contains(holiday.topic)) eligible.add(t);
        }
        if (eligible.isEmpty()) return null;
        int hash = splitmix32(year ^ 0x5a5a5a5a);
        int index = (int) (Integer.toUnsignedLong(hash) % eligible.size());
        return eligible.get(index);
    }

    /** Port of isEasterSunday()/easterSunday() from docs/index.html —
        keep in sync. Anonymous Gregorian algorithm (Computus). */
    private static boolean isEasterSunday(Calendar cal) {
        int year = cal.get(Calendar.YEAR);
        int a = year % 19;
        int b = year / 100;
        int c = year % 100;
        int d = b / 4;
        int e = b % 4;
        int f = (b + 8) / 25;
        int g = (b - f + 1) / 3;
        int h = (19 * a + b - d - g + 15) % 30;
        int i = c / 4;
        int k = c % 4;
        int l = (32 + 2 * e + 2 * i - h - k) % 7;
        int m = (a + 11 * h + 22 * l) / 451;
        int month = (h + l - 7 * m + 114) / 31; // 3=March, 4=April (1-indexed)
        int day = ((h + l - 7 * m + 114) % 31) + 1;
        return cal.get(Calendar.MONTH) == (month - 1) && cal.get(Calendar.DAY_OF_MONTH) == day;
    }

    /** Days since epoch on the device's local calendar (not UTC) — a
        straight port of localDayNumber() in docs/index.html. Must use the
        same "local midnight, floor(ms/86400000)" arithmetic as the JS
        version, not a timezone-independent day count, so it lines up
        exactly with what the web app computes on the same device. */
    private int localDayNumber(Calendar cal) {
        Calendar midnight = (Calendar) cal.clone();
        midnight.set(Calendar.HOUR_OF_DAY, 0);
        midnight.set(Calendar.MINUTE, 0);
        midnight.set(Calendar.SECOND, 0);
        midnight.set(Calendar.MILLISECOND, 0);
        long ms = midnight.getTimeInMillis();
        return (int) Math.floorDiv(ms, 86400000L);
    }

    /** Integer mixing hash (splitmix32), bit-for-bit match of the JS
        splitmix32() in docs/index.html — replaced a prior DJB2-on-string
        version that didn't avalanche for adjacent dates. Java's `int`
        arithmetic already wraps mod 2^32 on overflow, matching JS's
        `>>> 0` coercions and Math.imul, as long as `>>>` (unsigned shift)
        is used everywhere the JS does. */
    private int splitmix32(int seed) {
        int h = seed + 0x9e3779b9;
        int z = h;
        z = (z ^ (z >>> 16)) * 0x21f0aaad;
        z = (z ^ (z >>> 15)) * 0x735a2d97;
        z = z ^ (z >>> 15);
        return z;
    }
}
