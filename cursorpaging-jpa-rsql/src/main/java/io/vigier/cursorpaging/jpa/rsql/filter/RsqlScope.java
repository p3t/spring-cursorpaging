package io.vigier.cursorpaging.jpa.rsql.filter;

import io.vigier.cursorpaging.jpa.QueryElement;
import java.util.function.UnaryOperator;

/**
 * A scope of an RSQL expression: comparisons whose selector starts with the prefix are parsed with the factory of
 * another entity, and the resulting filter is wrapped (e.g. into an {@code EXISTS} subquery).
 *
 * @param prefix  the selector prefix, e.g. {@code module.}
 * @param factory the factory for the selectors without the prefix
 * @param wrapper creates the filter of the root entity from the filter of the scope
 */
record RsqlScope( String prefix, RsqlFilterFactory<?> factory, UnaryOperator<QueryElement> wrapper ) {

    boolean contains( final String selector ) {
        return selector.startsWith( prefix );
    }

    String strip( final String selector ) {
        return selector.substring( prefix.length() );
    }
}
