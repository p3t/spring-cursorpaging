package io.vigier.cursorpaging.jpa;

import jakarta.annotation.Nullable;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.From;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.metamodel.MapAttribute;
import jakarta.persistence.metamodel.PluralAttribute;
import jakarta.persistence.metamodel.SingularAttribute;
import jakarta.persistence.metamodel.Type;
import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.RequiredArgsConstructor;
import lombok.Singular;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.convert.ConversionService;
import org.springframework.core.convert.TypeDescriptor;
import org.springframework.core.convert.support.DefaultConversionService;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Attributes are used to describe a property of an entity which is used within
 * a {@linkplain Position}
 * <p>
 * The attribute uses a list of {@link AttributeSegment}s to address a certain value of
 * an entity. This "address" is later used
 * to generate queries.
 */
@Builder(toBuilder = true)
@RequiredArgsConstructor
@EqualsAndHashCode
@Slf4j
public class Attribute {

    private static final ConversionService CONVERSION_SERVICE = new DefaultConversionService();

    @Singular
    private final List<AttributeSegment> attributes;

    private final boolean ignoreCase;

    public Attribute(final List<AttributeSegment> attributes) {
        this.attributes = attributes;
        this.ignoreCase = false;
    }

    /**
     * Creates a new attribute from a name and a type.
     *
     * @param name the name of the attribute
     * @param type the type of the attribute
     * @return the attribute
     */
    public static Attribute of(final String name, final Class<? extends Comparable<?>> type) {
        return new Attribute(List.of(EntitySegment.of(name, type)));
    }

    /**
     * Creates a new attribute from a singular attribute.
     *
     * @param sa the property from the JPA metamodel
     * @return a new Attribute
     */
    public static Attribute of(final SingularAttribute<?, ? extends Comparable<?>> sa) {
        return new Attribute(List.of(EntitySegment.of(sa)));
    }

    /**
     * Creates a new attribute as path of single attributes. This is needed to
     * address properties of embedded entities
     *
     * @param path Path pointing to an attribute (of an embedded entity)
     * @return The attribute describing the path and the type of the single
     *         attributes
     */
    public static Attribute of(final jakarta.persistence.metamodel.Attribute<?, ?>... path) {
        return new Attribute( Arrays.stream( path ).map( Attribute::segmentOf ).toList() );
    }

    /**
     * A collection of basic values (not a map) becomes a {@link CollectionElementSegment}, all other attributes an
     * {@link EntitySegment}.
     */
    private static AttributeSegment segmentOf( final jakarta.persistence.metamodel.Attribute<?, ?> attribute ) {
        if ( attribute instanceof final PluralAttribute<?, ?, ?> plural && !(attribute instanceof MapAttribute)
                && plural.getElementType() != null
                && plural.getElementType().getPersistenceType() == Type.PersistenceType.BASIC ) {
            return CollectionElementSegment.of( attribute.getName(), plural.getElementType().getJavaType() );
        }
        return EntitySegment.of( attribute );
    }

    /**
     * Creates a new attribute with as path of single attributes. This is needed to
     * address properties of embedded
     * entities
     *
     * @param path Path pointing to an attribute (of an embedded entity)
     * @return The attribute describing the path and the type of the single
     *         attributes
     */
    public static Attribute of(final AttributeSegment... path) {
        return new Attribute(Arrays.asList(path));
    }

    /**
     * Creates an attribute as path of 2 attributes
     *
     * @param name1 Attribute name 1
     * @param type1 Type of attribute 1
     * @param name2 Attribute name 2
     * @param type2 Type of attribute 2
     * @return The attribute describing the path and type to the specified attribute
     */
    public static Attribute of(final String name1, final Class<?> type1, final String name2, final Class<?> type2) {
        return new Attribute(List.of(EntitySegment.of(name1, type1), EntitySegment.of(name2, type2)));
    }

    /**
     * Creates an attribute as path of 3 attributes
     *
     * @param name1 Attribute name 1
     * @param type1 Type of attribute 1
     * @param name2 Attribute name 2
     * @param type2 Type of attribute 2
     * @param name3 Attribute name 3
     * @param type3 Type of attribute 3
     * @return The attribute describing the path and type to the specified attribute
     */
    public static Attribute of(final String name1, final Class<?> type1, final String name2, final Class<?> type2,
            final String name3, final Class<?> type3) {
        return new Attribute(List.of(EntitySegment.of(name1, type1), EntitySegment.of(name2, type2),
                EntitySegment.of(name3, type3)));
    }

    @Nullable
    Comparable<?> valueOf(@Nullable final Object entity) {
        Object result = entity;
        for (final AttributeSegment a : attributes) {
            result = a.valueOf(result);
        }
        if (result == null || result instanceof Comparable<?>) {
            return (Comparable<?>) result;
        }
        throw new IllegalStateException("Attribute %s is not a comparable: %s".formatted(toString(), result));
    }

    public List<AttributeSegment> attributes() {
        return attributes;
    }

    @Override
    public String toString() {
        return name() + " : " + type().getSimpleName();
    }

    /**
     * Get the name/complete path-name of this attribute
     *
     * @return The attribute-path pointing the property of an entity
     */
    public String name() {
        return String.join( ".",
                attributes.stream().map( AttributeSegment::pathName ).filter( name -> !name.isEmpty() ).toList() );
    }

    /**
     * Generate a criteria expression/path using the given entity-root. All segments except the last one are
     * (left) joined, the last segment creates the expression for its value (see
     * {@link AttributeSegment#path(From, CriteriaBuilder)}). For a {@link MapEntrySegment}, the map is joined with
     * {@code LEFT JOIN ... ON KEY(map) = :mapKey} and the value of the entry is returned. So each condition matches
     * at most one map entry per entity and a missing entry evaluates to {@code null}.
     *
     * @param root The root of the entity, or the join of a collection element (see
     *             {@link Filters#anyMatch(Attribute, QueryElement)})
     * @param cb   The criteria builder, used e.g. for the join condition of a map entry
     * @param <V>  Value type
     * @return The path-expression to the attribute
     */
    public <V extends Comparable<? super V>> Expression<V> path( final From<?, ?> root, final CriteriaBuilder cb ) {
        log.trace("Generating path for attribute {} on root {}", this, root);
        From<?, ?> from = root;
        for (final var a : attributes.subList(0, attributes.size() - 1)) {
            from = from.join(a.name(), JoinType.LEFT);
        }
        return attributes.getLast().path(from, cb);
    }

    /**
     * Check if the path of this attribute traverses a collection, i.e. if a segment except the last one
     * {@linkplain AttributeSegment#isCollection() is a collection} (e.g. {@code tags} of {@code tags.name}), or if the
     * last segment is a {@linkplain CollectionElementSegment collection of basic values} (e.g. {@code keywords}). Such
     * an attribute can have several values per entity.
     *
     * @return {@code true} if the attribute path traverses a collection
     */
    public boolean hasCollectionInPath() {
        return attributes.getLast() instanceof CollectionElementSegment
                || attributes.subList( 0, attributes.size() - 1 ).stream().anyMatch( AttributeSegment::isCollection );
    }

    /**
     * Creates an attribute which addresses the element of a collection of basic values itself, to be used within an
     * element filter on such a collection (see {@link Filters#anyMatch(Attribute, QueryElement)}).
     *
     * @param type the type of the elements
     * @return the attribute
     */
    public static Attribute element( final Class<?> type ) {
        return new Attribute( List.of( ElementValueSegment.of( type ) ) );
    }

    /**
     * Check if this attribute addresses the element of a collection of basic values itself (see
     * {@link #element(Class)}).
     *
     * @return {@code true} if the attribute addresses the element value
     */
    public boolean isElement() {
        return attributes.size() == 1 && attributes.getFirst() instanceof ElementValueSegment;
    }

    /**
     * Get the number of segments of this attribute path.
     *
     * @return the number of segments
     */
    public int size() {
        return attributes.size();
    }

    /**
     * Creates the attribute with the segments of this attribute followed by those of the given one, e.g. {@code tags}
     * and {@code name} gives {@code tags.name}. The element value of a collection of basic values
     * ({@link #element(Class)}) adds no segment. The ignore-case flag is taken from the given attribute.
     *
     * @param relative the attribute which is relative to the value of this attribute
     * @return the combined attribute
     */
    public Attribute append( final Attribute relative ) {
        final List<AttributeSegment> segments = new ArrayList<>( attributes );
        relative.attributes.stream().filter( a -> !(a instanceof ElementValueSegment) ).forEach( segments::add );
        return new Attribute( List.copyOf( segments ), relative.ignoreCase );
    }

    /**
     * Creates the attribute which is relative to the first {@code fromSegment} segments of this attribute, e.g.
     * {@code name} for {@code tags.name} and 1. If no segment remains, and the last segment is a collection of basic
     * values, the result is the {@linkplain #element(Class) element value}. The ignore-case flag is kept.
     *
     * @param fromSegment the number of segments to remove
     * @return the relative attribute
     * @throws IllegalArgumentException if no segment remains and the last one is no collection of basic values
     */
    public Attribute subPath( final int fromSegment ) {
        if ( fromSegment == attributes.size() ) {
            if ( !(attributes.getLast() instanceof CollectionElementSegment) ) {
                throw new IllegalArgumentException(
                        "Attribute %s does not address the element of a collection of basic values".formatted(
                                name() ) );
            }
            return new Attribute( List.of( ElementValueSegment.of( type() ) ), ignoreCase );
        }
        return new Attribute( List.copyOf( attributes.subList( fromSegment, attributes.size() ) ), ignoreCase );
    }

    /**
     * Check if this attribute addresses an entry of a map attribute.
     *
     * @return {@code true} if the last segment is a {@link MapEntrySegment}
     */
    public boolean isMapEntry() {
        return attributes.getLast() instanceof MapEntrySegment;
    }

    /**
     * Get the type of the last attribute segment in the path
     *
     * @param <V> Expected Value type
     * @return the value type
     */
    @SuppressWarnings("unchecked")
    public <V extends Comparable<? super V>> Class<V> type() {
        return (Class<V>) attributes.getLast().type();
    }

    /**
     * Instructs equal, like and in-operations to ignore the case of the value. Is
     * ignored for not-character attributes
     * and for greater/lower than operations!
     *
     * @param ignoreCase instruction to ignore character case for comparison
     *                   operations.
     * @return New attribute with flag set.
     */
    public Attribute ignoreCase(final boolean ignoreCase) {
        return toBuilder().ignoreCase(ignoreCase)
                .build();
    }

    /**
     * Enables the ignore case flag for this attribute.
     *
     * @return New attribute with flag set to true.
     * @see #ignoreCase(boolean)
     */
    public Attribute withIgnoreCase() {
        return ignoreCase(true);
    }

    /**
     * Get the state of the ignore case flag.
     *
     * @return true when comparison should be case-insensitive
     * @see #ignoreCase(boolean)
     */
    public boolean ignoreCase() {
        return ignoreCase;
    }

    public Comparable<?> verify(final Comparable<?> value) {
        if (value == null || value.getClass() == type()) {
            return value;
        }
        if (CONVERSION_SERVICE.canConvert(value.getClass(), type())) {
            return (Comparable<?>) CONVERSION_SERVICE.convert(value, TypeDescriptor.valueOf(type()));
        }
        throw new IllegalArgumentException(
                "Value %s (%s) is not of type %s".formatted(value, value.getClass().getName(), type()));
    }

    public List<? extends Comparable<?>> verify(final List<? extends Comparable<?>> values) {
        return values != null ? values.stream().map(this::verify).toList() : List.of();
    }

    public Comparable<?>[] verify(final Comparable<?>... values) {
        return values != null ? Arrays.stream(values).map(this::verify).toArray(Comparable<?>[]::new) : null;
    }
}
