package io.vigier.cursorpaging.jpa;

import jakarta.persistence.criteria.Predicate;
import java.util.List;
import java.util.Map;
import java.util.function.Function;


/**
 * A custom rule to filter the query.
 */
public interface FilterRule extends QueryElement {

    /**
     * Create a filter rule from a function, e.g. for a condition which is built with the criteria API. The rule has no
     * stable {@link #name()} and no {@link #parameters()}, so it cannot be restored from a serialized cursor on its own.
     * Use it as part of another rule or filter which is created again for each request (e.g. from an RSQL query).
     *
     * @param predicate creates the predicate of the rule
     * @return the filter rule
     */
    static FilterRule of( final Function<QueryBuilder, Predicate> predicate ) {
        return predicate::apply;
    }

    @Override
    default List<Attribute> attributes() {
        return List.of();
    }

    @Override
    default boolean isEmpty() {
        return false;
    }

    default String name() {
        return this.getClass().getName();
    }

    default Map<String, List<String>> parameters() {
        return Map.of();
    }
}
