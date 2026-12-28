package io.vigier.cursorpaging.jpa.filter;

import io.vigier.cursorpaging.jpa.Attribute;
import io.vigier.cursorpaging.jpa.QueryBuilder;
import jakarta.persistence.criteria.Predicate;
import java.util.function.Function;

/**
 * Creates the predicate of an {@link ElementFilter} for a {@link Quantifier}.
 */
@FunctionalInterface
public interface ElementOperation {

    /**
     * Creates the predicate.
     *
     * @param qb         the query builder
     * @param collection the path to the collection, relative to the current base of the query builder
     * @param condition  creates the condition for the element (relative to the element)
     * @return the created predicate
     */
    Predicate apply( QueryBuilder qb, Attribute collection, Function<QueryBuilder, Predicate> condition );
}
