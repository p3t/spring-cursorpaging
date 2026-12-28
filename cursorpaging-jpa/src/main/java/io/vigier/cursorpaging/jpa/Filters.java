package io.vigier.cursorpaging.jpa;

import io.vigier.cursorpaging.jpa.filter.AndFilter;
import io.vigier.cursorpaging.jpa.filter.ElementFilter;
import io.vigier.cursorpaging.jpa.filter.OrFilter;
import io.vigier.cursorpaging.jpa.filter.OuterFilter;
import io.vigier.cursorpaging.jpa.filter.Quantifier;
import jakarta.persistence.metamodel.SingularAttribute;
import java.util.List;
import lombok.RequiredArgsConstructor;

public final class Filters {

    @RequiredArgsConstructor( staticName = "create" )
    public static class FilterCreator {

        private final Attribute attribute;

        /**
         * equal expression
         *
         * @param value the value to compare to
         * @return the filter for the operation
         */
        public Filter equalTo( final Comparable<?> value ) {
            return Filter.create( f -> f.attribute( attribute )
                    .equalTo( attribute.verify( value ) ) );
        }

        /**
         * equal/in expression
         *
         * @param values the value to compare to
         * @return the filter for the operation
         */
        public Filter equalTo( final List<? extends Comparable<?>> values ) {
            return Filter.create( f -> f.attribute( attribute )
                    .equalTo( attribute.verify( values ) ) );
        }

        /**
         * in expression
         *
         * @param values the value to compare to
         * @return the filter for the operation
         */
        public Filter in( final List<? extends Comparable<?>> values ) {
            return Filter.create( f -> f.attribute( attribute )
                    .in( attribute.verify( values ) ) );
        }

        /**
         * in expression
         *
         * @param values the value to compare to
         * @return the filter for the operation
         */
        public Filter in( final Comparable<?>... values ) {
            return Filter.create( f -> f.attribute( attribute )
                    .in( attribute.verify( values ) ) );
        }

        /**
         * not-equal expression
         *
         * @param value the value to compare to
         * @return the filter for the operation
         */
        public Filter notEqualTo( final Comparable<?> value ) {
            return Filter.create( f -> f.attribute( attribute )
                    .notEqualTo( attribute.verify( value ) ) );
        }

        /**
         * not-equal/not-in expression
         *
         * @param values the values to compare to
         * @return the filter for the operation
         */
        public Filter notEqualTo( final List<? extends Comparable<?>> values ) {
            return Filter.create( f -> f.attribute( attribute )
                    .notEqualTo( attribute.verify( values ) ) );
        }

        /**
         * not-in expression
         *
         * @param values the values to compare to
         * @return the filter for the operation
         */
        public Filter notIn( final List<? extends Comparable<?>> values ) {
            return Filter.create( f -> f.attribute( attribute )
                    .notIn( attribute.verify( values ) ) );
        }

        /**
         * not-in expression
         *
         * @param values the values to compare to
         * @return the filter for the operation
         */
        public Filter notIn( final Comparable<?>... values ) {
            return Filter.create( f -> f.attribute( attribute )
                    .notIn( attribute.verify( values ) ) );
        }

        /**
         * not-like expression
         *
         * @param values the patterns which must not match
         * @return the filter for the operation
         */
        public Filter notLike( final String... values ) {
            return Filter.create( f -> f.attribute( attribute )
                    .notLike( attribute.verify( values ) ) );
        }

        /**
         * not-like expression
         *
         * @param values the patterns which must not match
         * @return the filter for the operation
         */
        public Filter notLike( final List<? extends Comparable<?>> values ) {
            return Filter.create( f -> f.attribute( attribute )
                    .notLike( attribute.verify( values ) ) );
        }

        /**
         * like-in expression
         *
         * @param values the value to compare to
         * @return the filter for the operation
         */
        public Filter like( final String... values ) {
            return Filter.create( f -> f.attribute( attribute )
                    .like( attribute.verify( values ) ) );
        }

        /**
         * like-in expression
         *
         * @param values the value to compare to
         * @return the filter for the operation
         */
        public Filter like( final List<? extends Comparable<?>> values ) {
            return Filter.create( f -> f.attribute( attribute )
                    .like( attribute.verify( values ) ) );
        }

        /**
         * Filter to select all values greater-than the given one.
         *
         * @param value The value to compare to
         * @return A filter for the operation
         */
        public Filter greaterThan( final Comparable<?> value ) {
            return Filter.create( f -> f.attribute( attribute )
                    .greaterThan( attribute.verify( value ) ) );
        }

        /**
         * Greater than with multiple values means greaterThan max of all values
         *
         * @param values values to compare
         * @return the filter
         */
        public Filter greaterThan( final List<? extends Comparable<?>> values ) {
            return Filter.create( f -> f.attribute( attribute )
                    .greaterThan( attribute.verify( values ) ) );
        }

        /**
         * Filter to select all values greater-than the given one.
         *
         * @param value The value to compare to
         * @return A filter for the operation
         */
        public Filter greaterThanOrEqualTo( final Comparable<?> value ) {
            return Filter.create( f -> f.attribute( attribute )
                    .greaterThanOrEqualTo( attribute.verify( value ) ) );
        }

        /**
         * Greater than with multiple values means greaterThan max of all values
         *
         * @param values values to compare
         * @return the filter
         */
        public Filter greaterThanOrEqualTo( final List<? extends Comparable<?>> values ) {
            return Filter.create( f -> f.attribute( attribute )
                    .greaterThanOrEqualTo( attribute.verify( values ) ) );
        }

        /**
         * Filter to select all values less-than the given one.
         *
         * @param value The value to compare to
         * @return A filter for the operation
         */
        public Filter lessThan( final Comparable<?> value ) {
            return Filter.create( f -> f.attribute( attribute )
                    .lessThan( attribute.verify( value ) ) );
        }

        /**
         * Less than with multiple values means lessThan the minimum of all values
         *
         * @param values values to compare
         * @return A filter for the operation
         */
        public Filter lessThan( final List<? extends Comparable<?>> values ) {
            return Filter.create( f -> f.attribute( attribute )
                    .lessThan( attribute.verify( values ) ) );
        }

        /**
         * Filter to select all values less-than or equal to the given one.
         *
         * @param value The value to compare to
         * @return A filter for the operation
         */
        public Filter lessThanOrEqualTo( final Comparable<?> value ) {
            return Filter.create( f -> f.attribute( attribute )
                    .lessThanOrEqualTo( attribute.verify( value ) ) );
        }

        /**
         * Less than or equal to with multiple values means lessThanOrEqualTo the minimum of all values
         *
         * @param values values to compare
         * @return A filter for the operation
         */
        public Filter lessThanOrEqualTo( final List<? extends Comparable<?>> values ) {
            return Filter.create( f -> f.attribute( attribute )
                    .lessThanOrEqualTo( attribute.verify( values ) ) );
        }
    }

    private Filters() {
    }

    /**
     * Starts a filter-creation for the provided attribute
     *
     * @param attribute to be filtered on
     * @return the filter creator for the operation
     */
    public static FilterCreator attribute( final Attribute attribute ) {
        return FilterCreator.create( attribute );
    }

    /**
     * Starts a filter-creation for the provided attribute
     *
     * @param name of the attribute to be filtered on
     * @param type of the attribute to be filtered on
     * @return the filter creator for the operation
     */
    public static FilterCreator attribute( final String name, final Class<? extends Comparable<?>> type ) {
        return FilterCreator.create( Attribute.of( name, type ) );
    }

    /**
     * Starts filter-creation for the provided nested attribute ("someProperty.nestedProperty")<br> Example:
     * <p><code>
     * Filter f = attribute( "auther", Auther.class, "name", String.class  ).equalTo( "Goethe" ) )
     * </code></p>
     *
     * @param name1 of the first attribute
     * @param type1 of the first attribute
     * @param name2 of the nested attribute
     * @param type2 of the nested attribute
     * @return the filter creator for defining the operation of the filter
     */
    public static FilterCreator attribute( final String name1, final Class<? extends Comparable<?>> type1,
            final String name2, final Class<? extends Comparable<?>> type2 ) {
        return FilterCreator.create( Attribute.of( name1, type1, name2, type2 ) );
    }

    /**
     * Starts filter-creation for the provided attribute-path
     *
     * @param path the attribute-path to filter on
     * @return the filter creator for the operation
     */
    public static FilterCreator attribute( final jakarta.persistence.metamodel.Attribute<?, ?>... path ) {
        return attribute( Attribute.of( path ) );
    }

    /**
     * Starts filter-creation for the provided attribute
     *
     * @param attribute the attribute to filter on
     * @return the filter creator for the operation
     */
    public static FilterCreator attribute( final SingularAttribute<?, ? extends Comparable<?>> attribute ) {
        return attribute( Attribute.of( attribute ) );
    }

    /**
     * Starts filter-creation for the provided attributes, ignoring the case in the subsequent operation.
     *
     * @param attribute the attribute to filter on (ignoring the case of the value)
     * @return the filter creator for the operation
     */
    public static FilterCreator ignoreCase( final Attribute attribute ) {
        return FilterCreator.create( attribute.withIgnoreCase() );
    }

    /**
     * Starts filter-creation for the provided attributes, ignoring the case in the subsequent operation.
     *
     * @param path the attribute-path to filter on (ignoring the case of the value)
     * @return the filter creator for the operation
     */
    public static FilterCreator ignoreCase( final jakarta.persistence.metamodel.Attribute<?, ?>... path ) {
        return ignoreCase( Attribute.of( path ) );
    }

    /**
     * Starts filter-creation for the provided attributes, ignoring the case in the subsequent operation.
     *
     * @param attribute the attribute to filter on (ignoring the case of the value)
     * @return the filter creator for the operation
     */
    public static FilterCreator ignoreCase( final SingularAttribute<?, ? extends Comparable<?>> attribute ) {
        return ignoreCase( Attribute.of( attribute ) );
    }

    /**
     * Create in filter combining the given filters by an 'or' condition
     *
     * @param filters the filters to combine
     * @return the combined filter
     */
    public static OrFilter or( final QueryElement... filters ) {
        return OrFilter.of( filters );
    }

    /**
     * Create in filter combining the given filters by an 'or' condition
     *
     * @param filters the filters to combine
     * @return the combined filter
     */
    public static OrFilter or( final List<QueryElement> filters ) {
        return OrFilter.of( filters );
    }

    /**
     * Create in filter combining the given filters by 'and'
     *
     * @param filters the filters to combine
     * @return the combined filter
     */
    public static AndFilter and( final QueryElement... filters ) {
        return AndFilter.of( filters );
    }

    /**
     * Create in filter combining the given filters by 'and'
     *
     * @param filters the filters to combine
     * @return the combined filter
     */
    public static AndFilter and( final List<QueryElement> filters ) {
        return AndFilter.of( filters );
    }

    /**
     * Creates a filter which matches the entities with at least one element of the collection which fulfills the
     * filter. The collection is joined once, so all conditions of the filter apply to the <b>same</b> element:
     * <pre>{@code
     * Filters.anyMatch( Attribute.of( Order_.items ), Filters.and(
     *         Filters.attribute( Item_.sku ).equalTo( "A" ),
     *         Filters.attribute( Item_.qty ).greaterThan( 2 ) ) );
     * }</pre>
     * The attributes of the filter are relative to the element. For a collection of basic values, the element itself
     * is addressed with {@link Attribute#element(Class)}. Use {@link #outer(int, QueryElement)} for conditions on the
     * root entity within the filter.
     *
     * @param collection the path to the collection (relative to the enclosing element, if nested)
     * @param filter     the filter for the element
     * @return the element filter
     */
    public static ElementFilter anyMatch( final Attribute collection, final QueryElement filter ) {
        return ElementFilter.of( collection, Quantifier.ANY, filter );
    }

    /**
     * Same as {@link #anyMatch(Attribute, QueryElement)} with the collection given as path of the JPA metamodel.
     *
     * @param collection the path to the collection
     * @param filter     the filter for the element
     * @return the element filter
     */
    public static ElementFilter anyMatch( final jakarta.persistence.metamodel.Attribute<?, ?> collection,
            final QueryElement filter ) {
        return anyMatch( Attribute.of( collection ), filter );
    }

    /**
     * Creates a filter which matches the entities without an element of the collection which fulfills the filter,
     * including entities with an empty collection (negation of {@link #anyMatch(Attribute, QueryElement)}).
     *
     * @param collection the path to the collection (relative to the enclosing element, if nested)
     * @param filter     the filter for the element
     * @return the element filter
     */
    public static ElementFilter noneMatch( final Attribute collection, final QueryElement filter ) {
        return ElementFilter.of( collection, Quantifier.NONE, filter );
    }

    /**
     * Same as {@link #noneMatch(Attribute, QueryElement)} with the collection given as path of the JPA metamodel.
     *
     * @param collection the path to the collection
     * @param filter     the filter for the element
     * @return the element filter
     */
    public static ElementFilter noneMatch( final jakarta.persistence.metamodel.Attribute<?, ?> collection,
            final QueryElement filter ) {
        return noneMatch( Attribute.of( collection ), filter );
    }

    /**
     * Creates a filter which matches the entities whose elements of the collection <b>all</b> fulfill the filter. As
     * in predicate logic, entities with an empty collection match.
     *
     * @param collection the path to the collection (relative to the enclosing element, if nested)
     * @param filter     the filter for the element
     * @return the element filter
     */
    public static ElementFilter allMatch( final Attribute collection, final QueryElement filter ) {
        return ElementFilter.of( collection, Quantifier.ALL, filter );
    }

    /**
     * Same as {@link #allMatch(Attribute, QueryElement)} with the collection given as path of the JPA metamodel.
     *
     * @param collection the path to the collection
     * @param filter     the filter for the element
     * @return the element filter
     */
    public static ElementFilter allMatch( final jakarta.persistence.metamodel.Attribute<?, ?> collection,
            final QueryElement filter ) {
        return allMatch( Attribute.of( collection ), filter );
    }

    /**
     * Evaluates the filter against an enclosing scope of an element filter. The levels are counted on the stack of the
     * enclosing element filters (starting with the root entity) from the innermost one: 1 is the scope below the
     * innermost element filter, 2 the one below, etc. An {@code outer} within an {@code outer} counts from the
     * innermost scope as well.
     *
     * @param levels the number of scopes to go up
     * @param filter the filter, relative to the enclosing scope
     * @return the filter
     */
    public static OuterFilter outer( final int levels, final QueryElement filter ) {
        return OuterFilter.of( levels, filter );
    }

    /**
     * Creates a filter evaluating to false, i.e. will lead to filtering all results.
     *
     * @return a filter when added filtering all results
     */
    public static Filter filterAll() {
        return Filter.create( b -> b.always()
                .values( false ) );
    }
}
