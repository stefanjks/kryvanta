package net.kryvanta.survival.core;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.IsoFields;
import java.time.temporal.TemporalAdjusters;

/** Ключи периодов заданий по часовому поясу сервера (по умолчанию Москва). */
public final class Periods {
    private final ZoneId zone;

    public Periods(ZoneId zone) { this.zone = zone; }

    public ZoneId zone() { return zone; }

    public String day() { return day(Instant.now()); }

    public String day(Instant at) { return LocalDate.ofInstant(at, zone).toString(); }

    public String week() { return week(Instant.now()); }

    public String week(Instant at) {
        LocalDate d = LocalDate.ofInstant(at, zone);
        int y = d.get(IsoFields.WEEK_BASED_YEAR);
        int w = d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR);
        return y + "-W" + (w < 10 ? "0" : "") + w;
    }

    /** Сколько миллисекунд до полуночи. */
    public long millisToNextDay() {
        ZonedDateTime now = ZonedDateTime.now(zone);
        ZonedDateTime next = now.toLocalDate().plusDays(1).atStartOfDay(zone);
        return next.toInstant().toEpochMilli() - now.toInstant().toEpochMilli();
    }

    /** Сколько миллисекунд до понедельника 00:00. */
    public long millisToNextWeek() {
        ZonedDateTime now = ZonedDateTime.now(zone);
        LocalDate nextMon = now.toLocalDate().with(TemporalAdjusters.next(DayOfWeek.MONDAY));
        return nextMon.atStartOfDay(zone).toInstant().toEpochMilli() - now.toInstant().toEpochMilli();
    }

    public String yesterday() { return LocalDate.now(zone).minusDays(1).toString(); }

    public long startOfToday() {
        return LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli();
    }

    public int hour() { return ZonedDateTime.now(zone).getHour(); }

    public int minute() { return ZonedDateTime.now(zone).getMinute(); }
}
