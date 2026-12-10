package io.vigier.cursorpaging.jpa.rsql.filter;

import lombok.Getter;
import lombok.experimental.Accessors;

/**
 * Thrown for an argument which cannot be converted to the type of the attribute (or is rejected by the
 * {@link RsqlValueConverter}).
 */
@Getter
@Accessors( fluent = true )
public class RsqlInvalidValueException extends RsqlException {

    /**
     * The selector of the comparison.
     */
    private final String selector;

    /**
     * The invalid argument.
     */
    private final String value;

    public RsqlInvalidValueException( final String selector, final String value, final Throwable cause ) {
        this( selector, value, null, cause );
    }

    /**
     * @param selector the selector of the comparison
     * @param value    the invalid argument
     * @param detail   a message for the client which is appended to the message, or {@code null}
     * @param cause    the cause
     */
    public RsqlInvalidValueException( final String selector, final String value, final String detail,
            final Throwable cause ) {
        super( "Invalid value '%s' for selector '%s'%s".formatted( value, selector,
                detail == null || detail.isBlank() ? "" : ": " + detail ), cause );
        this.selector = selector;
        this.value = value;
    }
}
