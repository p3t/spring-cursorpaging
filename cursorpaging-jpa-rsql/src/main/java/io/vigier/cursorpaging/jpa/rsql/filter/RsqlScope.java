package io.vigier.cursorpaging.jpa.rsql.filter;

import io.vigier.cursorpaging.jpa.QueryElement;
import java.util.function.UnaryOperator;

/**
 * A scope of an RSQL expression: comparisons whose selector starts with the prefix are parsed with the factory of
 * another entity, and the resulting filter is wrapped (e.g. into an {@code EXISTS} subquery).
 *
 * @param prefix   the selector prefix, e.g. {@code item.}
 * @param factory  the factory for the selectors without the prefix
 * @param wrapper  creates the filter of the root entity from the filter of the scope
 * @param grouping how the operands of the scope within an AND are combined into scope filters
 */
record RsqlScope( String prefix, RsqlFilterFactory<?> factory, UnaryOperator<QueryElement> wrapper,
                  RsqlScopeGrouping grouping ) {

    boolean contains( final String selector ) {
        return selector.startsWith( prefix );
    }

    String strip( final String selector ) {
        return selector.substring( prefix.length() );
    }

    boolean separatesAndGroups() {
        return grouping == RsqlScopeGrouping.PER_AND_GROUP;
    }
}
