package io.vigier.cursorpaging.jpa.rsql.filter;

import io.vigier.cursorpaging.jpa.QueryElement;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/**
 * A scope of an RSQL expression: comparisons whose selector starts with the prefix are parsed with the factory of
 * another entity, and the resulting filter is wrapped (e.g. into an {@code EXISTS} subquery).
 *
 * @param prefix   the selector prefix, e.g. {@code item.}
 * @param factory  the factory for the selectors without the prefix
 * @param wrapper  creates the filter of the root entity from the filter of the scope
 * @param grouping how the operands of the scope within an AND are combined into scope filters
 * @param factoryCreator creates the factory with the value converter of the factory with the scope, or {@code null} if
 *                 the factory does not use that value converter
 */
record RsqlScope( String prefix, RsqlFilterFactory<?> factory, UnaryOperator<QueryElement> wrapper,
                  RsqlScopeGrouping grouping, Function<RsqlValueConverter, RsqlFilterFactory<?>> factoryCreator ) {

    RsqlScope( final String prefix, final RsqlFilterFactory<?> factory, final UnaryOperator<QueryElement> wrapper,
            final RsqlScopeGrouping grouping ) {
        this( prefix, factory, wrapper, grouping, null );
    }

    /**
     * The scope with the value converter of the factory with the scope, if the factory of the scope uses it.
     */
    RsqlScope withValueConverter( final RsqlValueConverter valueConverter ) {
        return factoryCreator == null ? this : new RsqlScope( prefix, factoryCreator.apply( valueConverter ), wrapper,
                grouping, factoryCreator );
    }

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
