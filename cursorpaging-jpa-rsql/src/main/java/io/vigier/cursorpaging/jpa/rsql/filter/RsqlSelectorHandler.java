package io.vigier.cursorpaging.jpa.rsql.filter;

import io.vigier.cursorpaging.jpa.QueryElement;

/**
 * Creates the filter for the comparisons of one selector, e.g. a subquery or an OR over several attribute paths. Use
 * it for selectors which do not map to one attribute path.
 */
@FunctionalInterface
public interface RsqlSelectorHandler {

    /**
     * Create the filter for a comparison.
     *
     * @param comparison the comparison of the selector
     * @return the filter
     * @throws RsqlException            e.g. a {@link RsqlUnsupportedOperatorException} or a
     *                                  {@link RsqlInvalidValueException}, if the operator or an argument is not
     *                                  supported
     * @throws IllegalArgumentException if the operator or an argument is not supported; it becomes a
     *                                  {@link RsqlInvalidValueException}
     */
    QueryElement toFilter( RsqlComparison comparison );
}
