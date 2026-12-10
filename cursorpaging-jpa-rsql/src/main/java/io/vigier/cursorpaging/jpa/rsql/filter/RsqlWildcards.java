package io.vigier.cursorpaging.jpa.rsql.filter;

/**
 * Wildcard handling of RSQL arguments: an unescaped {@code *} is a wildcard, {@code \*} is a literal {@code *}.
 */
final class RsqlWildcards {

    private static final char WILDCARD = '*';
    private static final char ESCAPE = '\\';
    private static final char SQL_WILDCARD = '%';
    private static final char SQL_SINGLE_CHAR_WILDCARD = '_';
    private static final String ESCAPED_WILDCARD = "" + ESCAPE + WILDCARD;

    private RsqlWildcards() {
    }

    /**
     * Checks whether the argument contains at least one unescaped {@code *}.
     */
    @SuppressWarnings( "java:S127" ) // increment in loop unavoidable
    static boolean containsWildcard( final String argument ) {
        for ( int i = 0; i < argument.length(); i++ ) {
            final var c = argument.charAt( i );
            if ( c == ESCAPE && i + 1 < argument.length() && argument.charAt( i + 1 ) == WILDCARD ) {
                i++; // skip the escaped wildcard
            } else if ( c == WILDCARD ) {
                return true;
            }
        }
        return false;
    }

    /**
     * Replaces the escape sequence {@code \*} by a literal {@code *}. All other backslashes are left untouched.
     *
     * @param argument the RSQL argument
     * @return the argument without wildcard escapes
     */
    static String unescapeWildcard( final String argument ) {
        return argument.contains( ESCAPED_WILDCARD ) ? argument.replace( ESCAPED_WILDCARD, String.valueOf( WILDCARD ) )
                                                     : argument;
    }

    /**
     * Translates an RSQL argument into an SQL {@code LIKE} pattern: an unescaped {@code *} becomes {@code %}, a
     * {@code \*} becomes a literal {@code *}. The SQL special characters {@code %}, {@code _} and {@code \} are
     * escaped with {@code \} (the escape character of
     * {@link io.vigier.cursorpaging.jpa.filter.FilterType#LIKE_ESCAPED}), so they match literally.
     *
     * @param argument the RSQL argument
     * @return the LIKE pattern
     */
    @SuppressWarnings( "java:S127" ) // increment in loop unavoidable
    static String toLikePattern( final String argument ) {
        final var pattern = new StringBuilder( argument.length() );
        for ( int i = 0; i < argument.length(); i++ ) {
            final var c = argument.charAt( i );
            if ( c == ESCAPE && i + 1 < argument.length() && argument.charAt( i + 1 ) == WILDCARD ) {
                pattern.append( argument.charAt( ++i ) );
            } else if ( c == WILDCARD ) {
                pattern.append( SQL_WILDCARD );
            } else if ( c == SQL_WILDCARD || c == SQL_SINGLE_CHAR_WILDCARD || c == ESCAPE ) {
                pattern.append( ESCAPE ).append( c );
            } else {
                pattern.append( c );
            }
        }
        return pattern.toString();
    }
}
