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
        super( "Invalid value '%s' for selector '%s'".formatted( value, selector ), cause );
        this.selector = selector;
        this.value = value;
    }
}
