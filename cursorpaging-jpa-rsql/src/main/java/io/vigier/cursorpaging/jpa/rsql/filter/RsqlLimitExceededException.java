package io.vigier.cursorpaging.jpa.rsql.filter;

import lombok.Getter;
import lombok.experimental.Accessors;

/**
 * Thrown if an RSQL expression contains more comparisons than allowed (see
 * {@link RsqlFilterFactory#withMaxComparisons(int)}).
 */
@Getter
@Accessors( fluent = true )
public class RsqlLimitExceededException extends RsqlException {

    /**
     * The maximum number of comparisons.
     */
    private final int limit;

    /**
     * The number of comparisons of the expression (or of the scope).
     */
    private final int count;

    /**
     * The prefix of the scope whose limit is exceeded, or an empty string for the limit of the complete expression.
     */
    private final String scope;

    public RsqlLimitExceededException( final int limit, final int count, final String scope ) {
        super( scope.isEmpty() ? "The expression has %d comparisons, the maximum is %d".formatted( count, limit )
                               : "The expression has %d comparisons of '%s', the maximum is %d".formatted( count,
                                       scope, limit ) );
        this.limit = limit;
        this.count = count;
        this.scope = scope;
    }
}
