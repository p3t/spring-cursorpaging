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
        this( selector, operator, defaultMessage( selector, operator ) );
    }

    private static String defaultMessage( final String selector, final String operator ) {
        return "Operator %s is not supported for selector '%s'".formatted( operator, selector );
    }

    /**
     * The exception for the selector with the prefix of a scope, e.g. {@code item.qty} for {@code qty}. A custom
     * message is kept.
     *
     * @param prefix the prefix of the scope
     * @return the new exception
     */
    RsqlUnsupportedOperatorException withPrefix( final String prefix ) {
        final var message = defaultMessage( selector, operator ).equals( getMessage() ) ? defaultMessage(
                prefix + selector, operator ) : getMessage();
        final var exception = new RsqlUnsupportedOperatorException( prefix + selector, operator, message );
        if ( getCause() != null ) {
            exception.initCause( getCause() );
        }
        return exception;
    }
}
