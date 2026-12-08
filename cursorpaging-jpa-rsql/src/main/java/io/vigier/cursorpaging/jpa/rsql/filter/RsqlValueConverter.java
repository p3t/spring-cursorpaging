package io.vigier.cursorpaging.jpa.rsql.filter;

import io.vigier.cursorpaging.jpa.Attribute;

/**
 * Converts the raw argument of an RSQL comparison before it is converted to the type of the attribute.
 * <p>
 * Use it to normalize values in the same way as the stored data, e.g. version strings. The converter is not called
 * for arguments which contain a {@code *} wildcard, because these are {@code LIKE} patterns and not values.
 */
@FunctionalInterface
public interface RsqlValueConverter {

    /**
     * Converter which returns the value unchanged.
     */
    RsqlValueConverter IDENTITY = ( attribute, value ) -> value;

    /**
     * Convert the raw argument of a comparison.
     *
     * @param attribute the resolved attribute of the comparison
     * @param value     the raw argument (wildcard escapes are already resolved)
     * @return the converted argument
     */
    String convert( Attribute attribute, String value );
}
