package io.vigier.cursorpaging.jpa.impl;

import io.vigier.cursorpaging.jpa.Attribute;
import io.vigier.cursorpaging.jpa.AttributeResolver;
import io.vigier.cursorpaging.jpa.AttributeSegment;
import io.vigier.cursorpaging.jpa.CollectionElementSegment;
import io.vigier.cursorpaging.jpa.EntitySegment;
import io.vigier.cursorpaging.jpa.MapEntrySegment;
import jakarta.persistence.metamodel.ManagedType;
import jakarta.persistence.metamodel.MapAttribute;
import jakarta.persistence.metamodel.Metamodel;
import jakarta.persistence.metamodel.PluralAttribute;
import jakarta.persistence.metamodel.Type;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * An {@link AttributeResolver} that uses the JPA {@link Metamodel} to look up attribute types.
 * <p>
 * Dotted selectors (e.g. {@code "auditInfo.modifiedAt"}) are resolved by walking through the metamodel, following
 * embedded and relational attributes to determine the correct Java type for each path segment.
 * <p>
 * The segments after a {@link MapAttribute} with basic values are the key of a map entry, e.g. {@code "labels.color"}
 * addresses the value of the entry with key {@code "color"} of the map attribute {@code labels}.
 * <p>
 * The segments after another collection attribute address an attribute of its elements, e.g. {@code "tags.name"}
 * addresses the name of the elements of the collection {@code tags}. A collection of basic values (e.g. an
 * {@code @ElementCollection Set<String> keywords}) is resolved to a {@link CollectionElementSegment}, which addresses
 * the values of the elements.
 * <p>
 * Example:
 * <pre>{@code
 *   var resolver = JpaMetamodelAttributeResolver.of( entityManager.getMetamodel(), DataRecord.class );
 *   Attribute attr = resolver.resolve( "auditInfo.createdAt" );
 * }</pre>
 */
public class JpaMetamodelAttributeResolver implements AttributeResolver {

    private final ManagedType<?> rootType;
    private final Metamodel metamodel;

    public JpaMetamodelAttributeResolver( final Metamodel metamodel, final ManagedType<?> rootType ) {
        this.metamodel = metamodel;
        this.rootType = rootType;
    }

    /**
     * Creates a new resolver for the given entity class.
     *
     * @param metamodel   the JPA metamodel
     * @param entityClass the root entity class
     * @return a new resolver instance
     */
    public static JpaMetamodelAttributeResolver of( final Metamodel metamodel, final Class<?> entityClass ) {
        return new JpaMetamodelAttributeResolver( metamodel, metamodel.managedType( entityClass ) );
    }

    /**
     * Creates a new resolver for the given managed type.
     *
     * @param metamodel the JPA metamodel
     * @param rootType  the root managed type
     * @return a new resolver instance
     */
    public static JpaMetamodelAttributeResolver of( final Metamodel metamodel, final ManagedType<?> rootType ) {
        return new JpaMetamodelAttributeResolver( metamodel, rootType );
    }

    @Override
    public Attribute resolve( final String name ) {
        final var segments = name.split( "\\." );
        final List<AttributeSegment> path = new ArrayList<>( segments.length );
        var currentType = rootType;

        for ( int i = 0; i < segments.length; i++ ) {
            final var jpaAttribute = currentType.getAttribute( segments[i] );
            if ( jpaAttribute instanceof final MapAttribute<?, ?, ?> mapAttribute && i < segments.length - 1 ) {
                path.add( toMapEntry( mapAttribute, segments, i + 1 ) );
                break;
            }
            if ( isBasicCollection( jpaAttribute ) ) {
                if ( i < segments.length - 1 ) {
                    throw new IllegalArgumentException(
                            "Collection %s has basic values, it cannot be followed by %s".formatted(
                                    jpaAttribute.getName(), segments[i + 1] ) );
                }
                path.add( CollectionElementSegment.of( jpaAttribute.getName(), targetType( jpaAttribute ) ) );
                break;
            }
            path.add( EntitySegment.of( jpaAttribute ) );

            if ( i < segments.length - 1 ) {
                currentType = metamodel.managedType( targetType( jpaAttribute ) );
            }
        }
        return Attribute.of( path.toArray( AttributeSegment[]::new ) );
    }

    /**
     * A collection (not a map) of basic values, e.g. an {@code @ElementCollection Set<String>}.
     */
    private static boolean isBasicCollection( final jakarta.persistence.metamodel.Attribute<?, ?> attribute ) {
        return attribute instanceof final PluralAttribute<?, ?, ?> plural && !( attribute instanceof MapAttribute )
                && plural.getElementType() != null
                && plural.getElementType().getPersistenceType() == Type.PersistenceType.BASIC;
    }

    /**
     * The type of the attribute, or the element type of a collection attribute.
     */
    private static Class<?> targetType( final jakarta.persistence.metamodel.Attribute<?, ?> attribute ) {
        return attribute instanceof final PluralAttribute<?, ?, ?> plural
               ? plural.getElementType().getJavaType()
               : attribute.getJavaType();
    }

    /**
     * The segments after a map attribute are the key of the map entry, so keys may contain dots.
     */
    private static MapEntrySegment toMapEntry( final MapAttribute<?, ?, ?> mapAttribute, final String[] segments,
            final int keyStart ) {
        if ( mapAttribute.getElementType().getPersistenceType() != Type.PersistenceType.BASIC ) {
            throw new IllegalArgumentException(
                    "Map attribute %s must have basic values to address an entry".formatted( mapAttribute.getName() ) );
        }
        final var mapKey = String.join( ".", Arrays.copyOfRange( segments, keyStart, segments.length ) );
        return MapEntrySegment.of( mapAttribute.getName(), mapKey,
                mapAttribute.getElementType().getJavaType() );
    }
}

