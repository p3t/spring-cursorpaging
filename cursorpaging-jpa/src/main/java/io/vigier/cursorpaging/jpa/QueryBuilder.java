package io.vigier.cursorpaging.jpa;

import io.vigier.cursorpaging.jpa.filter.Quantifier;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.From;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.util.Collection;
import java.util.List;
import java.util.function.Function;

/**
 * Queries required by the cursor paging.
 */
public interface QueryBuilder {
    /**
     * Used to filter out not matching entities
     *
     * @param attribute the attribute to filter on
     * @param value     the value to filter on
     * @return the created predicate
     */
    Predicate isIn( Attribute attribute, Collection<?> value );

    /**
     * Low level access to the query for the root-entity
     *
     * @param <R> the return type
     * @return the query
     */
    <R> CriteriaQuery<R> query();

    /**
     * Low level access to the criteria builder
     *
     * @return the criteria builder
     */
    CriteriaBuilder cb();

    /**
     * Low level access to the root
     *
     * @param <E> the entity type
     * @return the root
     */
    <E> Root<E> root();

    /**
     * The base the attributes are resolved against: the root of the query, or within an element filter (see
     * {@link #anyElementMatch(Attribute, Function)}) the join of the collection element.
     *
     * @return the current base
     */
    default From<?, ?> from() {
        return root();
    }

    /**
     * Creates a predicate which matches if <b>at least one</b> element of the collection fulfills the condition (see
     * {@link Quantifier#ANY}): the collection is joined <b>once</b> in a correlated subquery, and the condition is
     * created with a query builder whose {@linkplain #from() base} is the join of the element. So all attributes of
     * the condition apply to the same element.
     * <p>
     * SQL (example): {@code EXISTS (SELECT 1 FROM <correlated root> JOIN items i WHERE i.sku = 'A' AND i.qty > 2)}
     *
     * @param collection the path to the collection, relative to the current {@linkplain #from() base}
     * @param condition  creates the condition with the given query builder (relative to the element)
     * @return the created predicate
     */
    default Predicate anyElementMatch( final Attribute collection, final Function<QueryBuilder, Predicate> condition ) {
        throw new UnsupportedOperationException( "Element filters are not supported by " + getClass().getName() );
    }

    /**
     * Creates a predicate which matches if <b>no</b> element of the collection fulfills the condition (see
     * {@link Quantifier#NONE}), also for an empty collection. The condition applies to the same element, as for
     * {@link #anyElementMatch(Attribute, Function)}.
     * <p>
     * SQL (example): {@code NOT EXISTS (SELECT 1 FROM <correlated root> JOIN items i WHERE i.sku = 'A')}
     *
     * @param collection the path to the collection, relative to the current {@linkplain #from() base}
     * @param condition  creates the condition with the given query builder (relative to the element)
     * @return the created predicate
     */
    default Predicate noneElementMatch( final Attribute collection, final Function<QueryBuilder, Predicate> condition ) {
        throw new UnsupportedOperationException( "Element filters are not supported by " + getClass().getName() );
    }

    /**
     * Creates a predicate which matches if <b>every</b> element of the collection fulfills the condition (see
     * {@link Quantifier#ALL}), also for an empty collection. The condition applies to the same element, as for
     * {@link #anyElementMatch(Attribute, Function)}.
     * <p>
     * SQL (example): {@code NOT EXISTS (SELECT 1 FROM <correlated root> JOIN items i WHERE NOT (i.qty > 0))}
     *
     * @param collection the path to the collection, relative to the current {@linkplain #from() base}
     * @param condition  creates the condition with the given query builder (relative to the element)
     * @return the created predicate
     */
    default Predicate allElementMatch( final Attribute collection, final Function<QueryBuilder, Predicate> condition ) {
        throw new UnsupportedOperationException( "Element filters are not supported by " + getClass().getName() );
    }

    /**
     * Get a query builder whose {@linkplain #from() base} is an enclosing scope. Each element filter adds a scope to a
     * stack which starts with the root entity; the levels are counted on this stack from the innermost scope (also
     * within an {@code outer} scope): 1 is the scope below the innermost element filter, 2 the one below, etc.
     *
     * @param levels the number of scopes to go up
     * @return the query builder for the enclosing scope
     * @throws IllegalArgumentException if there is no such scope
     */
    default QueryBuilder outer( final int levels ) {
        if ( levels == 0 ) {
            return this;
        }
        throw new IllegalArgumentException( "No enclosing scope " + levels + " levels up" );
    }

    /**
     * Low level access to the entity manager
     *
     * @return the entity manager
     */
    EntityManager entityManager();

    /**
     * Get an equal predicate for the given attribute and value
     *
     * @param attribute the attribute
     * @param value     the value to be compared
     * @return the created predicate
     */
    Predicate equalTo( Attribute attribute, Object value );

    /**
     * Get an "is-like" predicate
     *
     * @param attribute the attribute
     * @param value     the value to be used as char-sequence
     * @return the created predicate
     */
    Predicate isLike( final Attribute attribute, final String value );

    /**
     * Get a greater than predicate for the given attribute and value
     *
     * @param attribute the attribute
     * @param value     the value to be compared
     * @return the created predicate
     */
    Predicate greaterThan( Attribute attribute, Comparable<?> value );

    /**
     * Get a greater than or equal to predicate for the given attribute and value
     *
     * @param attribute the attribute
     * @param value     the value to be compared
     * @return the created predicate
     */
    Predicate greaterThanOrEqualTo( final Attribute attribute, final Comparable<?> value );

    /**
     * Get a less than predicate for the given attribute and value
     *
     * @param attribute the attribute
     * @param value     the value to be compared
     * @return the created predicate
     */
    Predicate lessThan( final Attribute attribute, final Comparable<?> value );

    /**
     * Get a less than or equal to predicate for the given attribute and value
     *
     * @param attribute the attribute
     * @param value     the value to be compared
     * @return the created predicate
     */
    Predicate lessThanOrEqualTo( final Attribute attribute, final Comparable<?> value );


    Predicate isNull( final Attribute attribute );

    /**
     * Get a predicate which matches if no value of the attribute matches the condition, i.e. the negation of the
     * condition for all values of the attribute.
     * <p>
     * If the attribute path traverses a collection (e.g. {@code tags.name}, see
     * {@link Attribute#hasCollectionInPath()}), the attribute has several values per entity, and a plain {@code NOT}
     * of the condition would match entities with <em>some</em> other value. In this
     * case the condition is evaluated in a correlated {@code NOT EXISTS} subquery, so that the predicate matches
     * entities without any matching value, including entities with an empty collection. Otherwise, it is
     * {@code NOT condition}.
     *
     * @param attribute the attribute the condition applies to
     * @param condition creates the (positive) condition with the given query builder, which must be used to create
     *                  the predicates of the attribute
     * @return the created predicate
     */
    default Predicate noneMatch( final Attribute attribute, final Function<QueryBuilder, Predicate> condition ) {
        return cb().not( condition.apply( this ) );
    }

    /**
     * Evaluated always to true or false depending on the given (boolean) value
     *
     * @param value defines if the condition should evaluate to true or false
     * @return a predicate evaluating to the given value
     */
    Predicate always( final boolean value );

    /**
     * Low level access to add custom filter rules.
     *
     * @param conditions the predicates to be added to the query with an AND semantic
     */
    void andWhere( final List<Predicate> conditions );

    /**
     * Low level access to add custom filter rules. This method modifies the query of the builder!
     *
     * @param conditions the predicates to be added to the query with an OR semantic
     */
    void orWhere( final List<Predicate> conditions );

    /**
     * Low level access to add custom filter rules. This method modifies the query of the builder!
     *
     * @param condition predicated to be added to the query with an OR semantic
     */
    void orWhere( final Predicate condition );

    /**
     * Low level access to add custom filter rules. This method modifies the query of the builder!
     *
     * @param predicate the predicate to be added to the query
     */
    void andWhere( final Predicate predicate );

    /**
     * Add an order by clause to the query
     *
     * @param attribute the attribute to order by
     * @param order     the order (ASC or DESC)
     */
    void orderBy( final Attribute attribute, final Order order );

}
