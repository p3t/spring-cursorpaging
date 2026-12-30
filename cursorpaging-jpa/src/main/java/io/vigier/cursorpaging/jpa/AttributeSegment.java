package io.vigier.cursorpaging.jpa;

import jakarta.annotation.Nullable;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.From;
import java.util.Collection;
import java.util.Map;
import java.util.Objects;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.experimental.Accessors;

/**
 * One segment of an {@link Attribute} path, e.g. {@code auditInfo} or {@code createdAt} of
 * {@code auditInfo.createdAt}.
 */
@Getter
@Accessors( fluent = true )
@EqualsAndHashCode
public abstract sealed class AttributeSegment permits EntitySegment, MapEntrySegment, CollectionElementSegment,
        ElementValueSegment {

    /**
     * The name of the attribute (property) of the entity.
     */
    private final String name;

    /**
     * The type of the value addressed by this segment.
     */
    private final Class<?> type;

    protected AttributeSegment( final String name, final Class<?> type ) {
        this.name = Objects.requireNonNull( name, "Name must not be null" );
        this.type = type;
    }

    /**
     * Check if this segment addresses a collection, i.e. if its type is a {@link Collection} or a {@link Map} (e.g.
     * {@code tags} with the type {@code Set}). A {@link MapEntrySegment} has the type of the map values, so it addresses
     * one value and is no collection.
     *
     * @return {@code true} if the type of this segment is a collection or map type
     */
    public boolean isCollection() {
        return type != null && ( Collection.class.isAssignableFrom( type ) || Map.class.isAssignableFrom( type ) );
    }

    /**
     * Get the name of this segment as used in an attribute path.
     *
     * @return the path name of this segment.
     */
    public abstract String pathName();

    /**
     * Get the value addressed by this segment from the given object.
     *
     * @param entity object which has the attribute defined by this segment.
     * @return the value, or {@code null} if the entity is {@code null}.
     */
    @Nullable
    abstract Object valueOf( @Nullable Object entity );

    /**
     * Create the criteria expression for the value addressed by this segment, when it is the last segment of an
     * {@link Attribute} path.
     *
     * @param from the root or join of the preceding segments
     * @param cb   the criteria builder
     * @param <V>  value type
     * @return the expression for the value
     */
    abstract <V extends Comparable<? super V>> Expression<V> path( From<?, ?> from, CriteriaBuilder cb );

    @Override
    public String toString() {
        return pathName() + " : " + ( type != null ? type.getSimpleName() : null );
    }
}
