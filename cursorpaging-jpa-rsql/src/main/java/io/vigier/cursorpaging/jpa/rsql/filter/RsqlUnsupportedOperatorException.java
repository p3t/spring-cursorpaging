package io.vigier.cursorpaging.jpa.rsql.filter;

import lombok.Getter;
import lombok.experimental.Accessors;

/**
 * Thrown for a comparison operator which is not supported (for the selector).
 */
@Getter
@Accessors( fluent = true )
public class RsqlUnsupportedOperatorException extends RsqlException {

    /**
     * The selector of the comparison.
     */
    private final String selector;

    /**
     * The symbol of the unsupported operator, e.g. {@code =gt=}.
     */
    private final String operator;

    public RsqlUnsupportedOperatorException( final String selector, final String operator, final String message ) {
        super( message );
        this.selector = selector;
        this.operator = operator;
    }

    public RsqlUnsupportedOperatorException( final String selector, final String operator ) {
        this( selector, operator, "Operator %s is not supported for selector '%s'".formatted( operator, selector ) );
    }
}
