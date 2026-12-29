package io.vigier.cursorpaging.jpa;

import jakarta.annotation.Nullable;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.From;
import jakarta.persistence.criteria.JoinType;
import lombok.EqualsAndHashCode;
import org.springframework.data.util.DirectFieldAccessFallbackBeanWrapper;

/**
 * A collection of basic values (e.g. an {@code @ElementCollection Set<String> keywords}): {@link #name()} is the name
 * of the collection attribute, {@link #type()} the type of its elements. As last segment of an {@link Attribute} it
 * addresses the values of the elements, so the attribute has several values per entity (see
 * {@link Attribute#hasCollectionInPath()}).
 */
@EqualsAndHashCode( callSuper = true )
public final class CollectionElementSegment extends AttributeSegment {

    private CollectionElementSegment( final String name, final Class<?> elementType ) {
        super( name, elementType );
    }

    /**
     * Create a new segment for a collection of basic values.
     *
     * @param name        the name of the collection attribute
     * @param elementType the type of the elements
     * @return the new instance
     */
    public static CollectionElementSegment of( final String name, final Class<?> elementType ) {
        return new CollectionElementSegment( name, elementType );
    }

    /**
     * A collection of basic values is always a collection, although {@link #type()} is the element type.
     *
     * @return {@code true}
     */
    @Override
    public boolean isCollection() {
        return true;
    }

    @Override
    public String pathName() {
        return name();
    }

    /**
     * Joins the collection ({@code LEFT JOIN}) and returns the element value.
     */
    @Override
    <V extends Comparable<? super V>> Expression<V> path( final From<?, ?> from, final CriteriaBuilder cb ) {
        return from.join( name(), JoinType.LEFT );
    }

    @Override
    @Nullable
    Object valueOf( @Nullable final Object entity ) {
        return entity != null ? new DirectFieldAccessFallbackBeanWrapper( entity ).getPropertyValue( name() ) : null;
    }
}
