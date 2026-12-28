package io.vigier.cursorpaging.jpa.rsql.filter.model;

import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;

import jakarta.persistence.EntityManager;
import jakarta.persistence.metamodel.ManagedType;
import jakarta.persistence.metamodel.MapAttribute;
import jakarta.persistence.metamodel.Metamodel;
import jakarta.persistence.metamodel.SetAttribute;
import jakarta.persistence.metamodel.SingularAttribute;
import jakarta.persistence.metamodel.Type;
import java.time.Instant;
import java.util.Set;

/**
 * Sets up a mocked JPA Metamodel for {@link TestEntity} (with embedded {@link AuditInfo}) that can be used in unit
 * tests.
 */
public class TestMetaModel {

    private final EntityManager entityManager;
    private final Metamodel metamodel;
    private final ManagedType<TestEntity> entityType;

    private TestMetaModel() {
        this.entityManager = mock( EntityManager.class );
        this.metamodel = mock( Metamodel.class );
        this.entityType = mock();

        lenient().when( entityManager.getMetamodel() )
                .thenReturn( metamodel );

        // Root entity attributes
        mockAttribute( entityType, "name", String.class );
        mockAttribute( entityType, "age", Integer.class );
        mockMapAttribute( entityType, "labels" );

        // Embedded 'auditInfo' and its nested attributes
        mockAttribute( entityType, "auditInfo", AuditInfo.class );
        final ManagedType<AuditInfo> auditInfoType = mock();
        lenient().when( metamodel.managedType( AuditInfo.class ) )
                .thenReturn( auditInfoType );
        mockAttribute( auditInfoType, "createdAt", Instant.class );
        mockAttribute( auditInfoType, "modifiedAt", Instant.class );

        // Collection of entities 'items' and collection of basic values 'keywords'
        final ManagedType<Item> itemType = mock();
        lenient().when( metamodel.managedType( Item.class ) )
                .thenReturn( itemType );
        mockSetAttribute( entityType, "items", Item.class, Type.PersistenceType.ENTITY );
        mockAttribute( itemType, "sku", String.class );
        mockAttribute( itemType, "qty", Integer.class );
        mockSetAttribute( itemType, "tags", String.class, Type.PersistenceType.BASIC );
        mockSetAttribute( entityType, "keywords", String.class, Type.PersistenceType.BASIC );
    }

    /**
     * Initializes and returns a new {@link TestMetaModel} with a fully mocked {@link EntityManager} and JPA
     * {@link Metamodel}.
     *
     * @return the initialized metamodel
     */
    public static TestMetaModel init() {
        return new TestMetaModel();
    }

    public EntityManager entityManager() {
        return entityManager;
    }

    public ManagedType<TestEntity> entityType() {
        return entityType;
    }

    public Metamodel metamodel() {
        return metamodel;
    }

    // -- internal helper --

    @SuppressWarnings({"unchecked", "rawtypes"}) // unchecked cast of attr to MapAttribute
    private static <X> void mockMapAttribute( final ManagedType<X> managedType, final String name ) {
        final MapAttribute<X, String, String> attr = mock();
        final Type<String> elementType = mock();
        lenient().when( attr.getName() )
                .thenReturn( name );
        lenient().when( attr.getElementType() )
                .thenReturn( elementType );
        lenient().when( elementType.getJavaType() )
                .thenReturn( String.class );
        lenient().when( elementType.getPersistenceType() )
                .thenReturn( Type.PersistenceType.BASIC );
        lenient().when( managedType.getAttribute( name ) )
                .thenReturn( (MapAttribute) attr );
    }

    @SuppressWarnings( { "unchecked", "rawtypes" } ) // unchecked cast of attr and javaType
    private static <X> void mockSetAttribute( final ManagedType<X> managedType, final String name,
            final Class<?> elementJavaType, final Type.PersistenceType persistenceType ) {
        final SetAttribute<X, ?> attr = mock( SetAttribute.class );
        final Type elementType = mock( Type.class );
        lenient().when( attr.getName() )
                .thenReturn( name );
        lenient().when( attr.getJavaType() )
                .thenReturn( (Class) Set.class );
        lenient().when( attr.getElementType() )
                .thenReturn( elementType );
        lenient().when( elementType.getJavaType() )
                .thenReturn( elementJavaType );
        lenient().when( elementType.getPersistenceType() )
                .thenReturn( persistenceType );
        lenient().when( managedType.getAttribute( name ) )
                .thenReturn( (SetAttribute) attr );
    }

    @SuppressWarnings({"unchecked", "rawtypes"}) // unchecked cast of attr and javaType
    private static <X> void mockAttribute( final ManagedType<X> managedType, final String name,
            final Class<?> javaType ) {
        final SingularAttribute<X, ?> attr = mock( SingularAttribute.class );
        lenient().when( attr.getName() )
                .thenReturn( name );
        lenient().when( attr.getJavaType() )
                .thenReturn( (Class) javaType );
        lenient().when( managedType.getAttribute( name ) )
                .thenReturn( (SingularAttribute) attr );
    }
}

