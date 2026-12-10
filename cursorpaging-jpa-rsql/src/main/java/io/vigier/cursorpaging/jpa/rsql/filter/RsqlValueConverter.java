package io.vigier.cursorpaging.jpa.rsql.filter;

import io.vigier.cursorpaging.jpa.Attribute;

/**
 * Converts the raw argument of an RSQL comparison before it is converted to the type of the attribute.
 * <p>
 * Use it to normalize values in the same way as the stored data, e.g. version strings. The converter is not called
 * for arguments which contain a {@code *} wildcard, because these are {@code LIKE} patterns and not values.
 * <p>
 * To reject a value, throw an {@link IllegalArgumentException} with a message for the client (e.g. the supported
 * values): it becomes a {@link RsqlInvalidValueException} with this message as detail. See
 * {@link RsqlValueConverters} for common converters.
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

    /**
     * Combine this converter with another one, which converts the result of this converter.
     *
     * @param next the converter applied after this one
     * @return the combined converter
     */
    default RsqlValueConverter andThen( final RsqlValueConverter next ) {
        return ( attribute, value ) -> next.convert( attribute, convert( attribute, value ) );
    }
}
