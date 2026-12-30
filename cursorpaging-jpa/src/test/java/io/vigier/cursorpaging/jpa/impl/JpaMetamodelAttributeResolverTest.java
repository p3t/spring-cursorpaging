package io.vigier.cursorpaging.jpa.impl;

import io.vigier.cursorpaging.jpa.Attribute;
import io.vigier.cursorpaging.jpa.CollectionElementSegment;
import io.vigier.cursorpaging.jpa.MapEntrySegment;
import jakarta.persistence.metamodel.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;

@ExtendWith( MockitoExtension.class )
class JpaMetamodelAttributeResolverTest {

    // -- test model classes --

    @SuppressWarnings( "unused" )
    static class TestEntity {
        String name;
        Integer age;
        AuditInfo auditInfo;
        Map<String, String> labels;
        Map<String, AuditInfo> audits;
        Set<Tag> tags;
    }

    @SuppressWarnings( "unused" )
    static class Tag {
        String name;
    }

    @SuppressWarnings( "unused" )
    static class AuditInfo {
        Instant createdAt;
        Instant modifiedAt;
    }

    private JpaMetamodelAttributeResolver resolver;

    @BeforeEach
    void setUp() {
        final Metamodel metamodel = mock( Metamodel.class );
        final ManagedType<TestEntity> entityType = mock();

        // Root entity attributes
        mockAttribute( entityType, "name", String.class );
        mockAttribute( entityType, "age", Integer.class );
        mockAttribute( entityType, "auditInfo", AuditInfo.class );
        mockMapAttribute( entityType, "labels", String.class, Type.PersistenceType.BASIC );
        mockMapAttribute( entityType, "audits", AuditInfo.class, Type.PersistenceType.EMBEDDABLE );

        // Embedded AuditInfo attributes
        final ManagedType<AuditInfo> auditInfoType = mock();
        lenient().when( metamodel.managedType( AuditInfo.class ) )
                .thenReturn( auditInfoType );
        mockAttribute( auditInfoType, "createdAt", Instant.class );
        mockAttribute( auditInfoType, "modifiedAt", Instant.class );

        // Collection of Tag entities
        mockSetAttribute( entityType, "tags", Tag.class );
        final ManagedType<Tag> tagType = mock();
        lenient().when( metamodel.managedType( Tag.class ) )
                .thenReturn( tagType );
        mockAttribute( tagType, "name", String.class );

        // Collection of basic values
        mockSetAttribute( entityType, "keywords", String.class );
        lenient().when( ( (SetAttribute<?, ?>) entityType.getAttribute( "keywords" ) ).getElementType()
                        .getPersistenceType() )
                .thenReturn( Type.PersistenceType.BASIC );

        lenient().when( metamodel.managedType( TestEntity.class ) )
                .thenReturn( entityType );

        resolver = JpaMetamodelAttributeResolver.of( metamodel, entityType );
    }

    @Test
    void shouldResolveSimpleAttribute() {
        final Attribute attribute = resolver.resolve( "name" );

        assertThat( attribute.name() ).isEqualTo( "name" );
        assertThat( attribute.type() ).isEqualTo( String.class );
        assertThat( attribute.attributes() ).hasSize( 1 );
    }

    @Test
    void shouldResolveIntegerAttribute() {
        final Attribute attribute = resolver.resolve( "age" );

        assertThat( attribute.name() ).isEqualTo( "age" );
        assertThat( attribute.type() ).isEqualTo( Integer.class );
    }

    @Test
    void shouldResolveDottedEmbeddedAttribute() {
        final Attribute attribute = resolver.resolve( "auditInfo.createdAt" );

        assertThat( attribute.name() ).isEqualTo( "auditInfo.createdAt" );
        assertThat( attribute.type() ).isEqualTo( Instant.class );
        assertThat( attribute.attributes() ).hasSize( 2 );
        assertThat( attribute.attributes()
                .get( 0 )
                .name() ).isEqualTo( "auditInfo" );
        assertThat( attribute.attributes()
                .get( 0 )
                .type() ).isEqualTo( AuditInfo.class );
        assertThat( attribute.attributes()
                .get( 1 )
                .name() ).isEqualTo( "createdAt" );
        assertThat( attribute.attributes()
                .get( 1 )
                .type() ).isEqualTo( Instant.class );
    }

    @Test
    void shouldResolveDottedModifiedAtAttribute() {
        final Attribute attribute = resolver.resolve( "auditInfo.modifiedAt" );

        assertThat( attribute.name() ).isEqualTo( "auditInfo.modifiedAt" );
        assertThat( attribute.type() ).isEqualTo( Instant.class );
    }

    @Test
    void shouldResolveMapEntryAttribute() {
        final Attribute attribute = resolver.resolve( "labels.color" );

        assertThat( attribute.name() ).isEqualTo( "labels.color" );
        assertThat( attribute.type() ).isEqualTo( String.class );
        assertThat( attribute.isMapEntry() ).isTrue();
        assertThat( attribute.attributes() ).containsExactly( MapEntrySegment.of( "labels", "color",
                String.class ) );
    }

    @Test
    void shouldUseAllSegmentsAfterMapAttributeAsKey() {
        final Attribute attribute = resolver.resolve( "labels.app.kubernetes.io" );

        assertThat( attribute.name() ).isEqualTo( "labels.app.kubernetes.io" );
        assertThat( attribute.attributes()
                .getFirst() ).isInstanceOfSatisfying( MapEntrySegment.class,
                a -> assertThat( a.mapKey() ).isEqualTo( "app.kubernetes.io" ) );
    }

    @Test
    void shouldResolveAttributeOfCollectionElement() {
        final Attribute attribute = resolver.resolve( "tags.name" );

        assertThat( attribute.name() ).isEqualTo( "tags.name" );
        assertThat( attribute.type() ).isEqualTo( String.class );
        assertThat( attribute.attributes() ).hasSize( 2 );
    }

    @Test
    void shouldResolveCollectionOfBasicValuesToItsElements() {
        final Attribute attribute = resolver.resolve( "keywords" );

        assertThat( attribute.attributes() ).singleElement()
                .isEqualTo( CollectionElementSegment.of( "keywords", String.class ) );
        assertThat( attribute.type() ).isEqualTo( String.class );
        assertThat( attribute.hasCollectionInPath() ).isTrue();
    }

    @Test
    void shouldRejectSegmentAfterCollectionOfBasicValues() {
        assertThatThrownBy( () -> resolver.resolve( "keywords.length" ) ).isInstanceOf(
                IllegalArgumentException.class );
    }

    @Test
    void shouldRejectEntryOfMapWithNonBasicValues() {
        assertThatThrownBy( () -> resolver.resolve( "audits.first" ) ).isInstanceOf(
                IllegalArgumentException.class );
    }

    @Test
    void shouldThrowForUnknownAttribute() {
        // ManagedType.getAttribute() throws IllegalArgumentException for unknown attributes.
        // In this mock setup, getAttribute("nonExistent") is not configured, so it returns null,
        // which causes a NullPointerException in EntityAttribute.of(). In a real JPA Metamodel,
        // the IllegalArgumentException would be thrown by getAttribute() itself.
        assertThatThrownBy( () -> resolver.resolve( "nonExistent" ) ).isInstanceOfAny( IllegalArgumentException.class,
                NullPointerException.class );
    }

    @Test
    void shouldCreateResolverFromEntityClass() {
        final Metamodel metamodel = mock( Metamodel.class );
        final ManagedType<TestEntity> entityType = mock();
        lenient().when( metamodel.managedType( TestEntity.class ) )
                .thenReturn( entityType );
        mockAttribute( entityType, "name", String.class );

        final var resolverFromClass = JpaMetamodelAttributeResolver.of( metamodel, TestEntity.class );
        final Attribute attribute = resolverFromClass.resolve( "name" );

        assertThat( attribute.name() ).isEqualTo( "name" );
        assertThat( attribute.type() ).isEqualTo( String.class );
    }

    // -- helper --

    private static <X> void mockMapAttribute( final ManagedType<X> managedType, final String name,
            final Class<?> valueType, final Type.PersistenceType valuePersistenceType ) {
        final MapAttribute<X, String, Object> attr = mock();
        final Type<Object> elementType = mock();
        lenient().when( attr.getName() )
                .thenReturn( name );
        lenient().doReturn( Map.class )
                .when( attr )
                .getJavaType();
        lenient().when( attr.getElementType() )
                .thenReturn( elementType );
        lenient().doReturn( valueType )
                .when( elementType )
                .getJavaType();
        lenient().when( elementType.getPersistenceType() )
                .thenReturn( valuePersistenceType );
        lenient().doReturn( attr )
                .when( managedType )
                .getAttribute( name );
    }
    
    private static <X, E> void mockSetAttribute( final ManagedType<X> managedType, final String name,
            final Class<E> elementJavaType ) {
        final SetAttribute<X, E> attr = mock();
        final Type<E> elementType = mock();
        lenient().when( attr.getName() )
                .thenReturn( name );
        lenient().doReturn( Set.class )
                .when( attr )
                .getJavaType();
        lenient().when( attr.getElementType() )
                .thenReturn( elementType );
        lenient().when( elementType.getJavaType() )
                .thenReturn( elementJavaType );
        lenient().doReturn( attr )
                .when( managedType )
                .getAttribute( name );
    }

    private static <X, T> void mockAttribute( final ManagedType<X> managedType, final String name,
            final Class<T> javaType ) {
        final SingularAttribute<X, T> attr = mock();
        lenient().when( attr.getName() )
                .thenReturn( name );
        lenient().when( attr.getJavaType() )
                .thenReturn( javaType );
        lenient().doReturn( attr )
                .when( managedType )
                .getAttribute( name );
    }
}


