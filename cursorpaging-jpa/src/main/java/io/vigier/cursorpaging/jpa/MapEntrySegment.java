package io.vigier.cursorpaging.jpa;

import jakarta.annotation.Nullable;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.From;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.MapJoin;
import java.util.Map;
import java.util.Objects;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.experimental.Accessors;
import org.springframework.core.convert.ConversionService;
import org.springframework.core.convert.support.DefaultConversionService;
import org.springframework.data.util.DirectFieldAccessFallbackBeanWrapper;

/**
 * Addresses the value of one entry of a {@link Map} attribute (e.g. an {@code @ElementCollection Map<String, String>}):
 * {@link #name()} is the name of the map attribute, {@link #mapKey()} the key of the entry and {@link #type()} the
 * type of the map values. Map entries can be used in filters, but not to order a page.
 */
@Getter
@Accessors( fluent = true )
@EqualsAndHashCode( callSuper = true )
public final class MapEntrySegment extends AttributeSegment {

    private static final ConversionService CONVERSION_SERVICE = new DefaultConversionService();

    /**
     * The key of the addressed map entry.
     */
    private final String mapKey;

    private MapEntrySegment( final String name, final String mapKey, final Class<?> valueType ) {
        super( name, valueType );
        this.mapKey = Objects.requireNonNull( mapKey, "Map key must not be null" );
    }

    /**
     * Create a new instance of MapEntryAttribute.
     *
     * @param name      the name of the map attribute.
     * @param mapKey    the key of the map entry.
     * @param valueType the type of the map values.
     * @return the new instance.
     */
    public static MapEntrySegment of( final String name, final String mapKey, final Class<?> valueType ) {
        return new MapEntrySegment( name, mapKey, valueType );
    }

    /**
     * Get the name of this segment as used in an attribute path, i.e. {@code name.mapKey}.
     *
     * @return the path name of this segment.
     */
    @Override
    public String pathName() {
        return name() + "." + mapKey;
    }

    /**
     * Joins the map with {@code LEFT JOIN ... ON KEY(map) = :mapKey} and returns the value of the entry.
     */
    @Override
    <V extends Comparable<? super V>> Expression<V> path( final From<?, ?> from, final CriteriaBuilder cb ) {
        final MapJoin<?, Object, V> join = from.joinMap( name(), JoinType.LEFT );
        join.on( cb.equal( join.key(), CONVERSION_SERVICE.convert( mapKey, join.key().getJavaType() ) ) );
        return join.value();
    }

    @Override
    @Nullable
    Object valueOf( @Nullable final Object entity ) {
        if ( entity == null ) {
            return null;
        }
        final var map = new DirectFieldAccessFallbackBeanWrapper( entity ).getPropertyValue( name() );
        return map instanceof final Map<?, ?> m ? m.get( mapKey ) : null;
    }
}
