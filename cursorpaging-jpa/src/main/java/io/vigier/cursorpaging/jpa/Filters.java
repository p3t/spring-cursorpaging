package io.vigier.cursorpaging.jpa;

import io.vigier.cursorpaging.jpa.filter.AndFilter;
import io.vigier.cursorpaging.jpa.filter.ExistsFilter;
import io.vigier.cursorpaging.jpa.filter.OrFilter;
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
     * Creates a filter which matches the entities with at least one element in the collection which matches the
     * element filter. All conditions of the element filter apply to the same element (see {@link ExistsFilter}).
     *
     * @param collection    the name of the collection attribute, e.g. {@code items}
     * @param elementType   the element type of the collection
     * @param elementFilter the filter of the element, with attributes of the element type
     * @param <C>           the element type
     * @return the filter
     */
    public static <C> ExistsFilter<C> exists( final String collection, final Class<C> elementType,
            final QueryElement elementFilter ) {
        return ExistsFilter.exists( collection, elementType, elementFilter );
    }

    /**
     * Creates a filter which matches the entities without an element in the collection which matches the element
     * filter (see {@link ExistsFilter}).
     *
     * @param collection    the name of the collection attribute, e.g. {@code items}
     * @param elementType   the element type of the collection
     * @param elementFilter the filter of the element, with attributes of the element type
     * @param <C>           the element type
     * @return the filter
     */
    public static <C> ExistsFilter<C> notExists( final String collection, final Class<C> elementType,
            final QueryElement elementFilter ) {
        return ExistsFilter.notExists( collection, elementType, elementFilter );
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
