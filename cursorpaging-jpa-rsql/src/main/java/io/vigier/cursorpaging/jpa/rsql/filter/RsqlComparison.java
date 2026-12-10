package io.vigier.cursorpaging.jpa.rsql.filter;

import cz.jirutka.rsql.parser.ast.ComparisonOperator;
import cz.jirutka.rsql.parser.ast.RSQLOperators;
import io.vigier.cursorpaging.jpa.Attribute;
import io.vigier.cursorpaging.jpa.QueryElement;
import java.util.List;
import java.util.Map;

/**
 * A comparison of an RSQL expression, as passed to a {@link RsqlSelectorHandler}.
 *
 * @param selector  the selector, e.g. {@code tag}
 * @param operator  the comparison operator, e.g. {@link RSQLOperators#EQUAL}
 * @param arguments the raw arguments (with wildcards and wildcard escapes)
 */
public record RsqlComparison( String selector, ComparisonOperator operator, List<String> arguments ) {

    /**
     * Check if the operator is a negation ({@code !=} or {@code =out=}).
     *
     * @return {@code true} for {@code !=} and {@code =out=}
     */
    public boolean isNegated() {
        return RSQLOperators.NOT_EQUAL.equals( operator ) || RSQLOperators.NOT_IN.equals( operator );
    }

    /**
     * Check if the operator is an equality ({@code ==}, {@code !=}, {@code =in=}, {@code =out=}).
     *
     * @return {@code true} for an equality operator
     */
    public boolean isEquality() {
        return isNegated() || RSQLOperators.EQUAL.equals( operator ) || RSQLOperators.IN.equals( operator );
    }

    /**
     * Check if an argument of {@code ==} or {@code !=} contains an unescaped {@code *} wildcard.
     *
     * @return {@code true} if the comparison is a pattern match
     */
    public boolean hasWildcard() {
        return (RSQLOperators.EQUAL.equals( operator ) || RSQLOperators.NOT_EQUAL.equals( operator ))
                && arguments.stream().anyMatch( RsqlWildcards::containsWildcard );
    }

    /**
     * The arguments with resolved wildcard escapes ({@code \*} becomes {@code *}).
     *
     * @return the literal values
     */
    public List<String> values() {
        return arguments.stream().map( RsqlWildcards::unescapeWildcard ).toList();
    }

    /**
     * The arguments as SQL {@code LIKE} patterns ({@code *} becomes {@code %}).
     *
     * @return the patterns
     */
    public List<String> likePatterns() {
        return arguments.stream().map( RsqlWildcards::toLikePattern ).toList();
    }

    /**
     * Create the filter of this comparison on the given attribute, with the same semantics as the comparison of a
     * selector which is resolved to the attribute: the operator is mapped to a filter type, {@code *} wildcards of
     * {@code ==} / {@code !=} on string attributes become {@code LIKE} patterns, and the values are converted to the
     * attribute type. Use it in a {@link RsqlSelectorHandler}, e.g. as element filter of an {@code EXISTS} filter.
     *
     * @param attribute the attribute to compare
     * @return the filter
     * @throws RsqlUnsupportedOperatorException if the operator is not supported
     * @throws RsqlInvalidValueException        if an argument cannot be converted
     */
    public QueryElement toFilter( final Attribute attribute ) {
        return toFilter( attribute, RsqlValueConverter.IDENTITY );
    }

    /**
     * Create the filter of this comparison on the given attribute (see {@link #toFilter(Attribute)}), with the
     * arguments converted by the value converter first (except {@code LIKE} patterns).
     *
     * @param attribute      the attribute to compare
     * @param valueConverter converts the raw arguments
     * @return the filter
     * @throws RsqlUnsupportedOperatorException if the operator is not supported
     * @throws RsqlInvalidValueException        if an argument cannot be converted
     */
    public QueryElement toFilter( final Attribute attribute, final RsqlValueConverter valueConverter ) {
        return RsqlComparisonFilters.toFilter( this, attribute, valueConverter );
    }

    /**
     * The negated comparison: {@code ==} and {@code !=}, {@code =in=} and {@code =out=} are swapped. E.g. a handler
     * creates the filter "no element matches" for {@code tag!=red} as {@code NOT EXISTS} of the positive comparison
     * {@code tag==red}.
     *
     * @return the comparison with the negated operator
     * @throws UnsupportedOperationException if the operator is not an equality operator
     */
    public RsqlComparison negate() {
        final var negated = NEGATIONS.get( operator );
        if ( negated == null ) {
            throw new UnsupportedOperationException( "Operator cannot be negated: " + operator.getSymbol() );
        }
        return new RsqlComparison( selector, negated, arguments );
    }

    private static final Map<ComparisonOperator, ComparisonOperator> NEGATIONS = Map.of( //
            RSQLOperators.EQUAL, RSQLOperators.NOT_EQUAL, //
            RSQLOperators.NOT_EQUAL, RSQLOperators.EQUAL, //
            RSQLOperators.IN, RSQLOperators.NOT_IN, //
            RSQLOperators.NOT_IN, RSQLOperators.IN );
}
