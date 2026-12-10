package io.vigier.cursorpaging.jpa.rsql.filter;

import io.vigier.cursorpaging.jpa.Filters;
import io.vigier.cursorpaging.jpa.QueryElement;
import io.vigier.cursorpaging.jpa.impl.JpaMetamodelAttributeResolver;
import jakarta.persistence.metamodel.Attribute.PersistentAttributeType;
import jakarta.persistence.metamodel.ManagedType;
import jakarta.persistence.metamodel.Metamodel;
import jakarta.persistence.metamodel.PluralAttribute;
import jakarta.persistence.metamodel.SingularAttribute;
import jakarta.persistence.metamodel.Type;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;

/**
 * Creates the filter of a comparison on an attribute path through a collection of entities (one-to-many or
 * many-to-many association), e.g. {@code tags.name==red}: the comparison applies to the elements of the collection in
 * an {@code EXISTS} subquery (see {@link Filters#exists}).
 * <p>
 * A negated comparison ({@code !=}, {@code =out=}) matches the entities without an element which matches the positive
 * comparison, e.g. {@code tags.name!=red} selects the entities without the tag {@code red} (also the entities without
 * tags), and not the entities with any tag other than {@code red}.
 * <p>
 * The collection can be reached through to-one associations (e.g. {@code customer.orders.total}), and the path after
 * the collection can contain another collection (e.g. {@code orders.items.sku}).
 */
final class RsqlCollectionPaths {

    private static final Set<PersistentAttributeType> TO_ONE = EnumSet.of( PersistentAttributeType.MANY_TO_ONE,
            PersistentAttributeType.ONE_TO_ONE );

    private final Metamodel metamodel;
    private final ManagedType<?> rootType;

    RsqlCollectionPaths( final Metamodel metamodel, final ManagedType<?> rootType ) {
        this.metamodel = metamodel;
        this.rootType = rootType;
    }

    /**
     * The path of a collection and the attribute path of its element.
     */
    private record Split( String collection, ManagedType<?> elementType, String elementPath ) {
    }

    /**
     * Create the filter of the comparison on the path, if the path goes through a collection of entities.
     *
     * @param comparison     the comparison
     * @param path           the attribute path, e.g. {@code tags.name}
     * @param ignoreCase     compare strings case-insensitive
     * @param valueConverter the value converter
     * @return the filter, or empty if the path does not go through a collection of entities
     */
    Optional<QueryElement> toFilter( final RsqlComparison comparison, final String path, final boolean ignoreCase,
            final RsqlValueConverter valueConverter ) {
        return split( rootType, path ).map( split -> {
            final var positive = comparison.isNegated() ? comparison.negate() : comparison;
            final var elementFilter = elementFilter( split, positive, ignoreCase, valueConverter );
            final Class<?> elementClass = split.elementType()
                    .getJavaType();
            return comparison.isNegated() ? Filters.notExists( split.collection(), elementClass, elementFilter )
                                          : Filters.exists( split.collection(), elementClass, elementFilter );
        } );
    }

    private QueryElement elementFilter( final Split split, final RsqlComparison positive, final boolean ignoreCase,
            final RsqlValueConverter valueConverter ) {
        return new RsqlCollectionPaths( metamodel, split.elementType() ).toFilter( positive, split.elementPath(),
                ignoreCase, valueConverter ).orElseGet( () -> {
            final var attribute = new JpaMetamodelAttributeResolver( metamodel, split.elementType() ).resolve(
                    split.elementPath() );
            return positive.toFilter( ignoreCase ? attribute.withIgnoreCase() : attribute, valueConverter );
        } );
    }

    /**
     * Find the first collection of entities on the path, reached through to-one associations only.
     */
    private Optional<Split> split( final ManagedType<?> type, final String path ) {
        final var segments = path.split( "\\." );
        var current = type;
        for ( int i = 0; i < segments.length - 1; i++ ) {
            final jakarta.persistence.metamodel.Attribute<?, ?> attribute;
            try {
                attribute = current.getAttribute( segments[i] );
            } catch ( final IllegalArgumentException e ) {
                return Optional.empty(); // reported by the resolver of the attribute path
            }
            if ( attribute instanceof final PluralAttribute<?, ?, ?> plural ) {
                if ( plural.getCollectionType() == PluralAttribute.CollectionType.MAP || plural.getElementType()
                        .getPersistenceType() != Type.PersistenceType.ENTITY ) {
                    return Optional.empty();
                }
                return Optional.of( new Split( String.join( ".", Arrays.copyOfRange( segments, 0, i + 1 ) ),
                        metamodel.managedType( plural.getElementType()
                                .getJavaType() ),
                        String.join( ".", Arrays.copyOfRange( segments, i + 1, segments.length ) ) ) );
            }
            if ( !(attribute instanceof final SingularAttribute<?, ?> singular)
                    || !TO_ONE.contains( singular.getPersistentAttributeType() ) ) {
                return Optional.empty();
            }
            current = metamodel.managedType( singular.getJavaType() );
        }
        return Optional.empty();
    }
}
