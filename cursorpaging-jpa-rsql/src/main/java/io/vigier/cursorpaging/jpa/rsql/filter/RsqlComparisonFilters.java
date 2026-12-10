package io.vigier.cursorpaging.jpa.rsql.filter;

import cz.jirutka.rsql.parser.ast.ComparisonOperator;
import cz.jirutka.rsql.parser.ast.RSQLOperators;
import io.vigier.cursorpaging.jpa.Attribute;
import io.vigier.cursorpaging.jpa.Filter;
import io.vigier.cursorpaging.jpa.QueryElement;
import io.vigier.cursorpaging.jpa.filter.FilterType;
import java.time.Instant;
import java.util.Map;
import org.springframework.core.convert.support.DefaultConversionService;

/**
 * Creates the filter of a comparison on an attribute: maps the operator to a {@link FilterType}, translates
 * {@code *} wildcards into {@code LIKE} patterns and converts the values to the attribute type.
 */
final class RsqlComparisonFilters {

    private static final DefaultConversionService CONVERSION_SERVICE = createConversionService();

    private static final Map<ComparisonOperator, FilterType> OPERATOR_MAP = Map.of( //
            RSQLOperators.EQUAL, FilterType.EQUAL_TO, //
            RSQLOperators.NOT_EQUAL, FilterType.NOT_EQUAL_TO, //
            RSQLOperators.IN, FilterType.EQUAL_TO, //
            RSQLOperators.NOT_IN, FilterType.NOT_EQUAL_TO, //
            RSQLOperators.GREATER_THAN, FilterType.GREATER_THAN, //
            RSQLOperators.GREATER_THAN_OR_EQUAL, FilterType.GREATER_THAN_OR_EQUAL_TO, //
            RSQLOperators.LESS_THAN, FilterType.LESS_THAN, //
            RSQLOperators.LESS_THAN_OR_EQUAL, FilterType.LESS_THAN_OR_EQUAL_TO );

    /**
     * Operators for which a {@code *} in the argument is interpreted as a wildcard.
     */
    private static final Map<ComparisonOperator, FilterType> WILDCARD_OPERATOR_MAP = Map.of( //
            RSQLOperators.EQUAL, FilterType.LIKE_ESCAPED, //
            RSQLOperators.NOT_EQUAL, FilterType.NOT_LIKE_ESCAPED );

    private RsqlComparisonFilters() {
    }

    static void requireSupported( final RsqlComparison comparison ) {
        if ( !OPERATOR_MAP.containsKey( comparison.operator() ) ) {
            throw new RsqlUnsupportedOperatorException( comparison.selector(), comparison.operator()
                    .getSymbol() );
        }
    }

    static QueryElement toFilter( final RsqlComparison comparison, final Attribute attribute,
            final RsqlValueConverter valueConverter ) {
        requireSupported( comparison );
        final var filterType = OPERATOR_MAP.get( comparison.operator() );
        if ( attribute.type() == String.class && WILDCARD_OPERATOR_MAP.containsKey( comparison.operator() ) ) {
            return wildcardAwareFilter( comparison, attribute, filterType, valueConverter );
        }
        final var values = comparison.values()
                .stream()
                .map( argument -> convert( comparison, attribute, argument, valueConverter ) )
                .toList();
        return Filter.create( b -> b.attribute( attribute )
                .type( filterType )
                .values( values ) );
    }

    /**
     * Creates the filter for an {@code ==} / {@code !=} comparison on a string attribute: if any argument contains an
     * unescaped {@code *}, a {@code LIKE} / {@code NOT LIKE} filter is created, otherwise the plain comparison is kept
     * and only the {@code \*} escape sequences are resolved.
     */
    private static QueryElement wildcardAwareFilter( final RsqlComparison comparison, final Attribute attribute,
            final FilterType filterType, final RsqlValueConverter valueConverter ) {
        if ( comparison.hasWildcard() ) {
            final var patterns = comparison.likePatterns();
            return Filter.create( b -> b.attribute( attribute )
                    .type( WILDCARD_OPERATOR_MAP.get( comparison.operator() ) )
                    .values( patterns ) );
        }
        final var values = comparison.values()
                .stream()
                .map( argument -> convertString( comparison, attribute, argument, valueConverter ) )
                .toList();
        return Filter.create( b -> b.attribute( attribute )
                .type( filterType )
                .values( values ) );
    }

    /**
     * Convert the argument with the value converter, and then to the type of the attribute.
     */
    private static Comparable<?> convert( final RsqlComparison comparison, final Attribute attribute,
            final String argument, final RsqlValueConverter valueConverter ) {
        final var value = convertString( comparison, attribute, argument, valueConverter );
        if ( attribute.type() == String.class ) {
            return value;
        }
        try {
            return (Comparable<?>) CONVERSION_SERVICE.convert( value, (Class<?>) attribute.type() );
        } catch ( final RuntimeException e ) {
            throw new RsqlInvalidValueException( comparison.selector(), argument, e );
        }
    }

    private static String convertString( final RsqlComparison comparison, final Attribute attribute,
            final String argument, final RsqlValueConverter valueConverter ) {
        try {
            return valueConverter.convert( attribute, argument );
        } catch ( final RsqlException e ) {
            throw e;
        } catch ( final IllegalArgumentException e ) {
            throw new RsqlInvalidValueException( comparison.selector(), argument, e.getMessage(), e );
        } catch ( final RuntimeException e ) {
            throw new RsqlInvalidValueException( comparison.selector(), argument, e );
        }
    }

    private static DefaultConversionService createConversionService() {
        final var service = new DefaultConversionService();
        service.addConverter( String.class, Instant.class, Instant::parse );
        return service;
    }
}
