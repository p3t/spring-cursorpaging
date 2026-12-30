package io.vigier.cursorpaging.jpa;

import jakarta.annotation.Nullable;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.From;
import lombok.EqualsAndHashCode;

/**
 * Addresses the element of a collection of basic values itself, within an element filter (see
 * {@link Filters#anyMatch(Attribute, QueryElement)}). The {@code from} of the query builder is the join of the
 * element, so the segment returns it as value. The path name of this segment is empty.
 */
@EqualsAndHashCode( callSuper = true )
public final class ElementValueSegment extends AttributeSegment {

    private ElementValueSegment( final Class<?> type ) {
        super( "", type );
    }

    /**
     * Create a new segment for the element value.
     *
     * @param type the type of the element
     * @return the new instance
     */
    public static ElementValueSegment of( final Class<?> type ) {
        return new ElementValueSegment( type );
    }

    @Override
    public String pathName() {
        return "";
    }

    @Override
    @SuppressWarnings( "unchecked" )
    <V extends Comparable<? super V>> Expression<V> path( final From<?, ?> from, final CriteriaBuilder cb ) {
        return (Expression<V>) from;
    }

    @Override
    @Nullable
    Object valueOf( @Nullable final Object entity ) {
        return entity;
    }
}
