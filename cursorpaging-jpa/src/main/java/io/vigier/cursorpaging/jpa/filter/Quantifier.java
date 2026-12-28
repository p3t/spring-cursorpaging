package io.vigier.cursorpaging.jpa.filter;

import io.vigier.cursorpaging.jpa.Attribute;
import io.vigier.cursorpaging.jpa.QueryBuilder;
import jakarta.persistence.criteria.Predicate;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.function.Function;

/**
 * How many elements of a collection must fulfill the condition of an {@link ElementFilter}. Each quantifier
 * delegates to its {@link QueryBuilder} operation.
 */
@RequiredArgsConstructor
@Getter
public enum Quantifier {
    /**
     * At least one element fulfills the condition: {@code EXISTS (element: condition)}.
     */
    ANY( QueryBuilder::anyElementMatch ),
    /**
     * No element fulfills the condition: {@code NOT EXISTS (element: condition)}. Entities with an empty collection
     * match.
     */
    NONE( QueryBuilder::noneElementMatch ),
    /**
     * Every element fulfills the condition: {@code NOT EXISTS (element: NOT condition)}. Entities with an empty
     * collection match.
     */
    ALL( QueryBuilder::allElementMatch );

    private final ElementOperation operation;

    public Predicate apply( QueryBuilder cqb, Attribute collection, Function<QueryBuilder, Predicate> toPredicate ) {
        return operation.apply( cqb, collection, toPredicate );
    }
}
