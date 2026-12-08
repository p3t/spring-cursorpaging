package io.vigier.cursorpaging.jpa.filter;

import io.vigier.cursorpaging.jpa.Attribute;
import io.vigier.cursorpaging.jpa.Filter;
import jakarta.persistence.metamodel.SingularAttribute;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class FilterBuilder {

    private FilterType filterType;
    private Attribute attribute;
    private List<Comparable<?>> values = new ArrayList<>();

    public FilterBuilder attribute( final SingularAttribute<?, ? extends Comparable<?>> attribute ) {
        this.attribute = Attribute.of( attribute );
        return this;
    }

    public FilterBuilder attribute( final Attribute attribute ) {
        this.attribute = attribute;
        return this;
    }

    /**
     * Creates an attribute as path to an embedded/related entity's property.
     *
     * @param attributes the of to the property
     * @return the builder
     */
    @SafeVarargs
    public final FilterBuilder path(
            final jakarta.persistence.metamodel.Attribute<?, ? extends Comparable<?>>... attributes ) {
        this.attribute = Attribute.of( attributes );
        return this;
    }

    public FilterBuilder equalTo( final Comparable<?> value ) {
        this.values( value );
        this.filterType = FilterType.EQUAL_TO;
        return this;
    }

    /**
     * Same as {@linkplain #in(List)} }
     *
     * @param values List of allowed values to be equal to
     * @return the builder
     */
    public FilterBuilder equalTo( final List<? extends Comparable<?>> values ) {
        return in( values );
    }

    public FilterBuilder in( final Comparable<?>... values ) {
        return in( Arrays.asList( values ) );
    }

    public FilterBuilder in( final List<? extends Comparable<?>> values ) {
        values( values );
        this.filterType = FilterType.EQUAL_TO;
        return this;
    }

    public FilterBuilder notEqualTo( final Comparable<?> value ) {
        this.values( value );
        this.filterType = FilterType.NOT_EQUAL_TO;
        return this;
    }

    /**
     * Same as {@linkplain #notIn(List)}
     *
     * @param values List of values the attribute must not be equal to
     * @return the builder
     */
    public FilterBuilder notEqualTo( final List<? extends Comparable<?>> values ) {
        return notIn( values );
    }

    public FilterBuilder notIn( final Comparable<?>... values ) {
        return notIn( Arrays.asList( values ) );
    }

    public FilterBuilder notIn( final List<? extends Comparable<?>> values ) {
        values( values );
        this.filterType = FilterType.NOT_EQUAL_TO;
        return this;
    }

    public FilterBuilder notLike( final Comparable<?>... values ) {
        return notLike( Arrays.asList( values ) );
    }

    public FilterBuilder notLike( final List<? extends Comparable<?>> values ) {
        this.values( values );
        this.filterType = FilterType.NOT_LIKE;
        return this;
    }

    public FilterBuilder like( final Comparable<?>... values ) {
        return like( Arrays.asList( values ) );
    }

    public FilterBuilder like( final List<? extends Comparable<?>> values ) {
        this.values( values );
        this.filterType = FilterType.LIKE;
        return this;
    }

    public FilterBuilder greaterThan( final Comparable<?>... values ) {
        return greaterThan( Arrays.asList( values ) );
    }

    public FilterBuilder greaterThan( final List<? extends Comparable<?>> values ) {
        this.values( values );
        this.filterType = FilterType.GREATER_THAN;
        return this;
    }

    public FilterBuilder greaterThanOrEqualTo( final Comparable<?>... values ) {
        return greaterThanOrEqualTo( Arrays.asList( values ) );
    }

    public FilterBuilder greaterThanOrEqualTo( final List<? extends Comparable<?>> values ) {
        this.values( values );
        this.filterType = FilterType.GREATER_THAN_OR_EQUAL_TO;
        return this;
    }

    public FilterBuilder lessThan( final Comparable<?>... values ) {
        return lessThan( Arrays.asList( values ) );
    }

    public FilterBuilder lessThan( final List<? extends Comparable<?>> values ) {
        this.values( values );
        this.filterType = FilterType.LESS_THAN;
        return this;
    }

    public FilterBuilder lessThanOrEqualTo( final Comparable<?>... values ) {
        return lessThanOrEqualTo( Arrays.asList( values ) );
    }

    public FilterBuilder lessThanOrEqualTo( final List<? extends Comparable<?>> values ) {
        this.values( values );
        this.filterType = FilterType.LESS_THAN_OR_EQUAL_TO;
        return this;
    }

    public FilterBuilder always() {
        this.filterType = FilterType.ALWAYS;
        this.attribute = Attribute.of( "", Boolean.class );
        return this;
    }

    public FilterBuilder values( final Comparable<?>... values ) {
        return values( Arrays.asList( values ) );
    }

    public FilterBuilder values( final List<? extends Comparable<?>> values ) {
        this.values = (values != null ? new ArrayList<>( values ) : List.of());
        return this;
    }

    public FilterBuilder type( final FilterType filterType ) {
        this.filterType = filterType;
        return this;
    }

    /**
     * @return The newly created filter
     * @throws IllegalStateException when no operation (filter-type) has been specified
     */
    // Throwing is the documented contract for a builder without operation; the data-flow analysis cannot see that the
    // consumer passed to Filter.create(..) sets the operation, so it reports a false positive there.
    @SuppressWarnings( "javabugs:S6416" )
    public Filter build() {
        if ( filterType == null ) {
            throw new IllegalStateException( "No operation/value specified" );
        }
        return new Filter( attribute, filterType, values );
    }
}
