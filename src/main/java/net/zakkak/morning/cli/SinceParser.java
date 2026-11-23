package net.zakkak.morning.cli;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** {@code --since}: an ISO-8601 instant, a date (midnight UTC), or a relative {@code Nh}/{@code Nd}. */
public final class SinceParser {

    private static final Pattern RELATIVE = Pattern.compile("(\\d{1,4})([hd])");

    private SinceParser() {
    }

    public static Instant parse(String value, Clock clock) {
        String v = value.strip();
        Matcher m = RELATIVE.matcher(v);
        if (m.matches()) {
            long n = Long.parseLong(m.group(1));
            Duration d = m.group(2).equals("h") ? Duration.ofHours(n) : Duration.ofDays(n);
            return clock.instant().minus(d);
        }
        try {
            return Instant.parse(v);
        } catch (DateTimeParseException e) {
            // try a date
        }
        try {
            return LocalDate.parse(v).atStartOfDay(ZoneOffset.UTC).toInstant();
        } catch (DateTimeParseException e) {
            throw new MorningException(ExitCodes.USAGE,
                    "--since: cannot parse \"" + v + "\"; use an ISO-8601 time, a date, or 24h/3d");
        }
    }
}
