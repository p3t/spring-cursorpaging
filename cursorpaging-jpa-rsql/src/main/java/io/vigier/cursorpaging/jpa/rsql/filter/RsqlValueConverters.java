package io.vigier.cursorpaging.jpa.rsql.filter;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Common {@link RsqlValueConverter}s, which can be combined with {@link RsqlValueConverter#andThen}:
 * <pre>{@code
 * factory.withValueConverter( RsqlValueConverters.caseInsensitiveEnums()
 *         .andThen( RsqlValueConverters.dateAsStartOfDay( ZoneOffset.UTC ) )
 *         .andThen( RsqlValueConverters.relativeTime() ) );
 * }</pre>
 */
public final class RsqlValueConverters {

    private static final Pattern DATE = Pattern.compile( "^\\d{4}-\\d{2}-\\d{2}$" );
    private static final Pattern RELATIVE_TIME = Pattern.compile( "^([+-])(\\d{1,9})([smhdw])$" );
    private static final Map<String, ChronoUnit> TIME_UNITS = Map.of( //
            "s", ChronoUnit.SECONDS, //
            "m", ChronoUnit.MINUTES, //
            "h", ChronoUnit.HOURS, //
            "d", ChronoUnit.DAYS, //
            "w", ChronoUnit.WEEKS );

    private RsqlValueConverters() {
    }

    /**
     * Values of enum attributes are case-insensitive, e.g. {@code active} for {@code ACTIVE}. An unknown value is
     * rejected with the list of the supported values (in lower case).
     *
     * @return the converter
     */
    public static RsqlValueConverter caseInsensitiveEnums() {
        return ( attribute, value ) -> {
            if ( !attribute.type()
                    .isEnum() ) {
                return value;
            }
            final var constants = (Enum<?>[]) attribute.type()
                    .getEnumConstants();
            return Arrays.stream( constants )
                    .map( Enum::name )
                    .filter( name -> name.equalsIgnoreCase( value ) )
                    .findFirst()
                    .orElseThrow( () -> new IllegalArgumentException( "Supported values: " + Arrays.stream( constants )
                            .map( c -> c.name()
                                    .toLowerCase( Locale.ROOT ) )
                            .collect( Collectors.joining( ", " ) ) ) );
        };
    }

    /**
     * A date (e.g. {@code 2024-11-01}) for an {@link Instant} attribute is the start of the day in the zone, e.g.
     * {@code created=ge=2024-11-01}.
     *
     * @param zone the zone of the dates
     * @return the converter
     */
    public static RsqlValueConverter dateAsStartOfDay( final ZoneId zone ) {
        return ( attribute, value ) -> attribute.type() == Instant.class && DATE.matcher( value )
                .matches() ? LocalDate.parse( value )
                .atStartOfDay( zone )
                .toInstant()
                .toString() : value;
    }

    /**
     * A time relative to now for an {@link Instant} attribute: a sign, a number and a unit ({@code s}, {@code m},
     * {@code h}, {@code d} or {@code w}), e.g. {@code lastSeen=lt=-7d} (more than seven days ago) or
     * {@code dueAt=lt=+12h}.
     *
     * @return the converter, with the system clock
     */
    public static RsqlValueConverter relativeTime() {
        return relativeTime( Clock.system( ZoneOffset.UTC ) );
    }

    /**
     * A time relative to the clock for an {@link Instant} attribute, see {@link #relativeTime()}.
     *
     * @param clock the clock for the current time
     * @return the converter
     */
    public static RsqlValueConverter relativeTime( final Clock clock ) {
        return ( attribute, value ) -> {
            if ( attribute.type() != Instant.class ) {
                return value;
            }
            final var matcher = RELATIVE_TIME.matcher( value );
            if ( !matcher.matches() ) {
                return value;
            }
            final var amount = Long.parseLong( matcher.group( 2 ) );
            final var unit = TIME_UNITS.get( matcher.group( 3 ) );
            final var now = clock.instant();
            final var time = "-".equals( matcher.group( 1 ) ) ? now.minus( unit.getDuration()
                    .multipliedBy( amount ) ) : now.plus( unit.getDuration()
                    .multipliedBy( amount ) );
            return time.toString();
        };
    }
}
