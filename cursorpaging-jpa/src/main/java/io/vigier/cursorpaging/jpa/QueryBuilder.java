package io.vigier.cursorpaging.jpa;

import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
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
     * Create a subquery, e.g. for an {@code EXISTS} condition. Within the predicates of a subquery (see
     * {@link #forSubquery(Subquery, Root)}), the subquery is nested into that subquery.
     *
     * @param type the result type of the subquery
     * @param <T>  the result type
     * @return the new subquery
     */
    default <T> Subquery<T> subquery( final Class<T> type ) {
        return query().subquery( type );
    }

    /**
     * Create a query builder for the predicates of a subquery, e.g. to apply a {@link QueryElement} of another entity
     * in an {@code EXISTS} subquery. The predicates of the returned builder use the given root. The methods which modify
     * the query ({@code andWhere}, {@code orWhere}, {@code orderBy}) still modify the main query.
     *
     * @param subquery the subquery
     * @param root     the root of the subquery the predicates apply to
     * @param <C>      the entity type of the root
     * @return the query builder for the subquery
     */
    default <C> QueryBuilder forSubquery( final Subquery<?> subquery, final Root<C> root ) {
        throw new UnsupportedOperationException( "Subqueries are not supported by " + getClass().getName() );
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
     * Get an "is-like" predicate with an escape character, i.e. the escape character followed by {@code %}, {@code _}
     * or the escape character matches that character literally.
     *
     * @param attribute the attribute
     * @param value     the pattern
     * @param escape    the escape character of the pattern
     * @return the created predicate
     */
    default Predicate isLike( final Attribute attribute, final String value, final char escape ) {
        throw new UnsupportedOperationException( "LIKE with escape character is not supported by " + getClass().getName() );
    }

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
