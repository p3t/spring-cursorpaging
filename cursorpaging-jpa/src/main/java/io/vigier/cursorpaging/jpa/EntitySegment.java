package io.vigier.cursorpaging.jpa;

import jakarta.annotation.Nullable;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.From;
import java.util.Objects;
import lombok.EqualsAndHashCode;
import org.springframework.data.util.DirectFieldAccessFallbackBeanWrapper;

/**
 * Plain attribute (property) of an entity or embeddable, e.g. {@code name} or {@code auditInfo}.
 */
@EqualsAndHashCode( callSuper = true )
public final class EntitySegment extends AttributeSegment {

    private EntitySegment( final String name, final Class<?> type ) {
        super( name, type );
    }

    /**
     * Create a new instance of EntityAttribute.
     *
     * @param name the name of the attribute.
     * @param type the type of the attribute.
     * @return the new instance.
     */
    public static EntitySegment of( final String name, final Class<?> type ) {
        return new EntitySegment( name, type );
    }

    /**
     * Create a new instance of EntityAttribute.
     *
     * @param attribute the attribute from the JPA metamodel.
     * @return the new instance.
     */
    public static EntitySegment of( final jakarta.persistence.metamodel.Attribute<?, ?> attribute ) {
        Objects.requireNonNull( attribute, "Attribute must not be null: JPA metamodel might not be initialized, "
                + "make sure the entity manager is created." );
        return new EntitySegment( attribute.getName(), attribute.getJavaType() );
    }

    @Override
    public String pathName() {
        return name();
    }

    @Override
    <V extends Comparable<? super V>> Expression<V> path( final From<?, ?> from, final CriteriaBuilder cb ) {
        return from.get( name() );
    }

    @Override
    @Nullable
    Object valueOf( @Nullable final Object entity ) {
        return entity != null ? new DirectFieldAccessFallbackBeanWrapper( entity ).getPropertyValue( name() ) : null;
    }
}
