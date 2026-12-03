package io.vigier.cursorpaging.jpa.rsql.filter;

import cz.jirutka.rsql.parser.ast.ComparisonOperator;
import cz.jirutka.rsql.parser.ast.RSQLOperators;
import java.util.List;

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
}
