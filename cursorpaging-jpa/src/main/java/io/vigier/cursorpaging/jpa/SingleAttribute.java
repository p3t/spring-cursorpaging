package io.vigier.cursorpaging.jpa;

import java.util.Objects;
import org.springframework.data.util.DirectFieldAccessFallbackBeanWrapper;

import jakarta.annotation.Nullable;

/**
 * Single attribute of an entity, i.e. not an embedded entity.
 * <p>
 * If a {@link #mapKey()} is set, the attribute addresses one entry of a {@link Map} attribute (e.g. an
 * {@code @ElementCollection Map<String, String>}): {@link #name()} is the name of the map attribute and
 * {@link #type()} the type of the map values. Map entries can be used in filters, but not to order a page.
 */
public record SingleAttribute(
        String name,
        Class<?> type,
        @Nullable String mapKey) {

    public SingleAttribute(final String name, final Class<?> type) {
        this(name, type, null);
    }

    /**
     * Create a new instance of SingleAttribute.
     *
     * @param name the name of the attribute.
     * @param type the type of the attribute.
     * @return the new instance.
     */
    public static SingleAttribute of(final String name, final Class<?> type) {
        return new SingleAttribute(name, type);
    }

    /**
     * Create a new instance of SingleAttribute.
     *
     * @param attribute the attribute from the JPA metamodel.
     * @return the new instance.
     */
    public static SingleAttribute of(final jakarta.persistence.metamodel.Attribute<?, ?> attribute) {
        Objects.requireNonNull(attribute, "Attribute must not be null: JPA metamodel might not be initialized, "
                + "make sure the entity manager is created.");
        return new SingleAttribute(attribute.getName(), attribute.getJavaType());
    }

    /**
     * Create a new instance of SingleAttribute, which addresses the value of one entry of a map attribute.
     *
     * @param name      the name of the map attribute.
     * @param mapKey    the key of the map entry.
     * @param valueType the type of the map values.
     * @return the new instance.
     */
    public static SingleAttribute ofMapEntry(final String name, final String mapKey, final Class<?> valueType) {
        Objects.requireNonNull(mapKey, "Map key must not be null");
        return new SingleAttribute(name, valueType, mapKey);
    }

    /**
     * Check if this attribute addresses an entry of a map attribute.
     *
     * @return {@code true} if a map key is set.
     */
    public boolean isMapEntry() {
        return mapKey != null;
    }

    /**
     * Get the name of this attribute as used in an attribute path, i.e. {@code name.mapKey} for a map entry.
     *
     * @return the path name of this attribute.
     */
    public String pathName() {
        return isMapEntry() ? name + "." + mapKey : name;
    }

    /**
     * Get the value of the attribute from the entity.
     *
     * @param entity entity which does have the attribute defined by this instance.
     * @return the value of the attribute if found, or {@code null} if entity is
     *         {@code null}.
     */
    Object valueOf(@Nullable final Object entity) {
        return entity != null ? new DirectFieldAccessFallbackBeanWrapper(entity).getPropertyValue(name) : null;
    }
}
