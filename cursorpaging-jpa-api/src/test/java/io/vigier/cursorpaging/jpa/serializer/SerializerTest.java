package io.vigier.cursorpaging.jpa.serializer;

import io.vigier.cursorpaging.jpa.*;
import io.vigier.cursorpaging.jpa.filter.FilterType;
import io.vigier.cursorpaging.jpa.serializer.dto.Cursor;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.metamodel.SingularAttribute;
import lombok.Data;
import org.assertj.core.api.Assertions;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.convert.ConversionService;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static io.vigier.cursorpaging.jpa.Filters.attribute;
import static io.vigier.cursorpaging.jpa.Position.create;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith( MockitoExtension.class )
class SerializerTest {

    @Data
    private static class ValueClass implements Comparable<ValueClass> {
        private final String theValue;

        @Override
        public int compareTo( final ValueClass o ) {
            return theValue.compareTo( o.theValue );
        }
    }

    @Data
    private static class TestEntity {
        private Long id;
        private String name;
        private ValueClass value;
        private Instant time;
    }

    private static class TestEntity_ {
        @SuppressWarnings( "unchecked" )
        public static volatile SingularAttribute<TestEntity, Long> id = mock( SingularAttribute.class );
        @SuppressWarnings( "unchecked" )
        public static volatile SingularAttribute<TestEntity, String> name = mock( SingularAttribute.class );
        @SuppressWarnings( "unchecked" )
        public static volatile SingularAttribute<TestEntity, ValueClass> value = mock( SingularAttribute.class );
        @SuppressWarnings( "unchecked" )
        public static volatile SingularAttribute<TestEntity, Instant> time = mock( SingularAttribute.class );
    }

    private static class ValueClass_ {
        @SuppressWarnings( "unchecked" )
        public static volatile SingularAttribute<ValueClass, String> theValue = mock( SingularAttribute.class );
    }

    @Mock
    private ConversionService conversionService;

    @BeforeAll
    static void setup() {
        when( TestEntity_.name.getJavaType() ).thenReturn( String.class );
        when( TestEntity_.name.getName() ).thenReturn( "name" );
        lenient().when( TestEntity_.value.getJavaType() ).thenReturn( ValueClass.class );
        lenient().when( TestEntity_.value.getName() ).thenReturn( "value" );
        lenient().when( TestEntity_.id.getJavaType() ).thenReturn( Long.class );
        lenient().when( TestEntity_.id.getName() ).thenReturn( "id" );
        lenient().when( ValueClass_.theValue.getJavaType() ).thenReturn( String.class );
        lenient().when( ValueClass_.theValue.getName() ).thenReturn( "theValue" );
        lenient().when( TestEntity_.time.getJavaType() ).thenReturn( Instant.class );
        lenient().when( TestEntity_.time.getName() ).thenReturn( "time" );
    }

    @Test
    void shouldSerializePageRequests() {
        final PageRequest<TestEntity> pageRequest = PageRequest.create( b -> b.desc( TestEntity_.name ) );

        final var deserializeRequest = serializeAndDeserialize( pageRequest );

        assertThat( deserializeRequest ).isEqualTo( pageRequest );
    }

    @Test
    void shouldSerializePageRequestsWithPosition() {
        final PageRequest<TestEntity> pageRequest = PageRequest.create( b -> b.position(
                create( p -> p.order( Order.ASC ).attribute( Attribute.of( TestEntity_.id ) ).value( 4711L )
                        .nextValue( 4712L ) ) ).firstPage( false ) );

        final var deserializeRequest = serializeAndDeserialize( pageRequest );

        assertThat( deserializeRequest ).isEqualTo( pageRequest );
        assertThat( deserializeRequest.isFirstPage() ).isFalse();
        assertThat( deserializeRequest.positions() ).first().satisfies( p -> {
            assertThat( p.value() ).isEqualTo( 4711L );
            assertThat( p.nextValue() ).isEqualTo( 4712L );
        } );
    }

    @Test
    void shouldSerializePageRequestsWithPositionWhereValueIsNull() {
        final PageRequest<TestEntity> pageRequest = PageRequest.create( b -> b.position(
                create( p -> p.order( Order.ASC ).attribute( Attribute.of( TestEntity_.name ) ).value( null )
                        .nextValue( "Bob" ) ) ).position(
                create( p -> p.order( Order.ASC ).attribute( Attribute.of( TestEntity_.id ) ).value( 4711L )
                        .nextValue( 4712L ) ) ).firstPage( false ) );

        final var deserializeRequest = serializeAndDeserialize( pageRequest );

        assertThat( deserializeRequest ).isEqualTo( pageRequest );
        assertThat( deserializeRequest.isFirstPage() ).isFalse();
        assertThat( deserializeRequest.positions() ).first().satisfies( p -> {
            assertThat( p.value() ).isNull();
            assertThat( p.nextValue() ).isEqualTo( "Bob" );
        } );
    }

    @Test
    void shouldThrowExceptionWhenNotDeserializable() {
        // The 'value' in the position of type ValueClass is can be serialized (via toString)
        // but not converted back (no converter configured)
        final var value = new ValueClass( "123" );
        final PageRequest<TestEntity> pageRequest = PageRequest.create( b -> b.position(
                        create( p -> p.order( Order.ASC ).attribute( Attribute.of( TestEntity_.value ) ).value( value ) ) )
                .firstPage( false ) );

        Assertions.assertThatThrownBy( () -> serializeAndDeserialize( pageRequest ) )
                .isInstanceOf( SerializerException.class );
    }

    @Test
    void shouldDeserializePositionsWithPathAttributes() {
        final PageRequest<TestEntity> request = PageRequest.create( r -> r.position(
                create( pos -> pos.attribute( Attribute.of( TestEntity_.value, ValueClass_.theValue ) ).value( "123" )
                        .order( Order.ASC ) ) ).firstPage( false ) );

        final var deserializeRequest = serializeAndDeserialize( request );

        assertThat( deserializeRequest.positions() ).hasSize( 1 );
        final var pos = deserializeRequest.positions().getFirst();
        assertThat( pos.attribute().attributes() ).hasSize( 2 );
    }

    @Test
    void shouldAcceptNullAsCursorString() {
        assertThat( getRequestSerializer().stringToPageRequest( null ) ).isEmpty();
    }

    @Test
    void shouldDeserializeFromCursorString() {
        final PageRequest<TestEntity> request = PageRequest.create( r -> r.asc( TestEntity_.id ).pageSize( 42 ) );
        final var requestSerializer = getRequestSerializer();
        final String cursor = requestSerializer.toBase64( request ).toString();
        assertThat( requestSerializer.stringToPageRequest( cursor ) ).isPresent().get().isEqualTo( request )
                .satisfies( r -> {
                    assertThat( r.pageSize() ).isEqualTo( 42 );
                    assertThat( r.positions() ).isNotEmpty();
                } );
    }

    private static PageRequest<TestEntity> serializeAndDeserialize( final PageRequest<TestEntity> pageRequest ) {
        final var serializer = getRequestSerializer();
        final var serializedRequest = serializer.toBase64( pageRequest );
        return serializer.toPageRequest( serializedRequest );
    }

    private static RequestSerializer<TestEntity> getRequestSerializer() {
        return RequestSerializer.create( TestEntity.class )
                .apply( b -> b.use( Attribute.of( TestEntity_.id ) ).use( Attribute.of( TestEntity_.name ) )
                        .use( Attribute.of( TestEntity_.value ) ).use( Attribute.of( ValueClass_.theValue ) ) );
    }

    @Test
    void shouldSerializePageRequestsWithOrFilter() {
        final PageRequest<TestEntity> pageRequest = PageRequest.create(
                b -> b.desc( TestEntity_.name ).filter( Filters.or( //
                        attribute( TestEntity_.name ).equalTo( "Name-1" ), //
                        attribute( TestEntity_.id ).greaterThan( 1L ) //
                ) ) );
        when( conversionService.convert( anyString(), eq( Long.class ) ) ).thenAnswer(
                i -> Long.valueOf( (String) i.getArguments()[0] ) );
        when( conversionService.convert( anyString(), eq( String.class ) ) ).thenAnswer( i -> i.getArguments()[0] );

        final RequestSerializer<TestEntity> serializer = RequestSerializer.create( TestEntity.class,
                b -> b.use( Attribute.of( TestEntity_.name ) ).use( Attribute.of( TestEntity_.id ) )
                        .conversionService( conversionService ) );
        final var serializedRequest = serializer.toBytes( pageRequest );
        final var deserializeRequest = serializer.toPageRequest( serializedRequest );

        assertThat( deserializeRequest ).isEqualTo( pageRequest );
    }

    @Test
    void shouldSerializePageRequestsWithMultipleAttributes() {
        final var attribute1 = Attribute.of( //
                EntitySegment.of( "one", TestEntity.class ), //
                EntitySegment.of( "two", Instant.class ) );
        final var attribute2 = Attribute.of( "three", Integer.class );
        final var pageRequest = PageRequest.<TestEntity>create(
                b -> b.pageSize( 42 ).asc( attribute1 ).desc( attribute2 ) );

        final var serializer = RequestSerializer.create( TestEntity.class, b -> b.use( attribute1 ).use( attribute2 ) );
        final var serializedRequest = serializer.toBytes( pageRequest );
        final var deserializeRequest = serializer.toPageRequest( serializedRequest );

        assertThat( deserializeRequest ).isEqualTo( pageRequest );
    }

    @Test
    void shouldSerializeReversedPageRequests() {
        final var request = PageRequest.create( r -> r.position( create( p -> p.reversed( true ).order( Order.ASC )
                .attribute( Attribute.of( "some_name", String.class ) ) ) ) );
        final RequestSerializer<Object> serializer = RequestSerializer.create( Object.class ).withDefaults();
        final var serializedRequest = serializer.toBase64( request );
        final var deserializedRequest = serializer.toPageRequest( serializedRequest );
        assertThat( deserializedRequest.isReversed() ).isTrue();
        assertThat( deserializedRequest ).isEqualTo( request );

    }

    @Test
    void shouldSerializeTotalCountIfPresent() {
        final var request = createPageRequest().copy( b -> b.enableTotalCount( true ).totalCount( 42L ) );
        final RequestSerializer<TestEntity> serializer = RequestSerializer.create( TestEntity.class ).withDefaults();
        final var serializedRequest = serializer.toBase64( request );
        final var deserializedRequest = serializer.toPageRequest( serializedRequest );
        assertThat( deserializedRequest ).isEqualTo( request ).satisfies( r -> {
            assertThat( r.totalCount() ).isPresent().get().isEqualTo( 42L );
            assertThat( r.enableTotalCount() ).isTrue();
        } );
    }

    @Test
    void shouldDeserializeAndFilter() {
        final PageRequest<TestEntity> request = PageRequest.create( r -> r.filter(
                Filters.and( attribute( TestEntity_.id ).equalTo( 123L ),
                        attribute( TestEntity_.name ).like( "%bumlux%" ) ) ).asc( TestEntity_.id ) );
        final RequestSerializer<TestEntity> serializer = RequestSerializer.create( TestEntity.class ).withDefaults();
        final var serializedRequest = serializer.toBytes( request );
        final var deserializedRequest = serializer.toPageRequest( serializedRequest );

        assertThat( deserializedRequest ).isEqualTo( request );
    }

    @Test
    void shouldSerializeParametersOfFilterRules() {
        final Map<String, List<String>> parameters = Map.of( "Test1", List.of( "Value1" ) );
        final var name = "rule-name";
        final var request = createPageRequest().copy( b -> b.filter( newTestRule( name, parameters ) ) );
        final RequestSerializer<TestEntity> serializer = RequestSerializer.create( TestEntity.class,
                c -> c.filterRuleFactory( name, p -> newTestRule( name, p ) ) );
        final var serializedRequest = serializer.toBase64( request );
        final var deserializedRequest = serializer.toPageRequest( serializedRequest );

        assertThat( deserializedRequest.filters() ).hasSize( 1 ).first()
                .asInstanceOf( InstanceOfAssertFactories.type( FilterRule.class ) ).satisfies( r -> {
                    assertThat( r.name() ).isEqualTo( name );
                    assertThat( r.parameters() ).containsEntry( "Test1", List.of( "Value1" ) );
                } );
    }

    private FilterRule newTestRule( final String name, final Map<String, List<String>> parameters ) {
        return new FilterRule() {
            @Override
            public Predicate toPredicate( final QueryBuilder cqb ) {
                return null;
            }

            @Override
            public String name() {
                return name;
            }

            @Override
            public Map<String, List<String>> parameters() {
                return parameters;
            }

            @Override
            public boolean equals( final Object obj ) {
                if ( this == obj ) {
                    return true;
                }
                if ( !(obj instanceof final FilterRule that) ) {
                    return false;
                }
                return name.equals( that.name() ) && parameters.equals( that.parameters() );
            }
        };
    }

    @Test
    void shouldLearnAttributesBySerializing() {
        final var request = createPageRequest();
        final RequestSerializer<TestEntity> serializer = RequestSerializer.create( TestEntity.class, _ -> {
        } );
        final var serializedRequest = serializer.toBase64( request );
        final var deserializedRequest = serializer.toPageRequest( serializedRequest );
        assertThat( deserializedRequest ).isEqualTo( request );
    }

    @Test
    void shouldSerializeAndDeserializeFiltersOnMapEntries() {
        final var color = Attribute.of( MapEntrySegment.of( "labels", "app.color", String.class ) );
        final var request = PageRequest.<TestEntity>create( b -> b.asc( TestEntity_.name )
                .filter( Filters.or( Filters.attribute( color ).equalTo( "red" ),
                        Filters.attribute( color ).notEqualTo( "blue" ) ) ) );
        final RequestSerializer<TestEntity> serializer = RequestSerializer.create( TestEntity.class, _ -> {
        } );

        final var deserializedRequest = serializer.toPageRequest( serializer.toBase64( request ) );

        assertThat( deserializedRequest ).isEqualTo( request );
    }

    private PageRequest<TestEntity> createPageRequest() {
        final var attribute1 = Attribute.of( //
                EntitySegment.of( "one", TestEntity.class ), //
                EntitySegment.of( "two", Instant.class ) );
        final var attribute2 = Attribute.of( "three", Integer.class );
        return PageRequest.create( b -> b.pageSize( 42 ).asc( attribute1 ).desc( attribute2 ) );
    }

    @Test
    void shouldSerializeAndDeserializeNanosOfInstants() {
        final var positionTime = "2022-01-01T12:34:56.123456789Z";
        final var request = PageRequest.<TestEntity>create( r -> r.filter( Filters.attribute( "time", Instant.class )
                .greaterThan( Instant.parse( "2021-01-01T12:34:56.123456789Z" ) ) ).position(
                create( p -> p.attribute( Attribute.of( TestEntity_.time ) ).order( Order.ASC )
                        .value( Instant.parse( positionTime ) ) ) ).firstPage( false ) );
        final RequestSerializer<TestEntity> serializer = RequestSerializer.create( TestEntity.class, _ -> {
        } );
        final var serializedRequest = serializer.toBase64( request );
        final var deserializedRequest = serializer.toPageRequest( serializedRequest );

        assertThat( deserializedRequest ).isEqualTo( request );
        assertThat( deserializedRequest.positions().getFirst().value() ).hasToString( positionTime );
    }

    @Test
    void shouldSerializeAndDeserializeRulesAddedAsFilters() {
        final var request = createPageRequest().copy( b -> b.filter(
                newTestRule( "TestRule", Map.of( "param1", List.of( "value1" ), "param2", List.of( "value2" ) ) ) ) );
        final RequestSerializer<TestEntity> serializer = RequestSerializer.create( TestEntity.class,
                c -> c.filterRuleFactory( "TestRule", p -> newTestRule( "TestRule", p ) ) );

        final var serializedRequest = serializer.toBase64( request );
        final var deserializedRequest = serializer.toPageRequest( serializedRequest );

        assertThat( deserializedRequest ).isEqualTo( request );
        assertThat( deserializedRequest.filters() ).hasSize( 1 ).first().satisfies( r -> {
            assertThat( r ).isInstanceOf( FilterRule.class );
            assertThat( ((FilterRule) r).parameters() ) //
                    .containsEntry( "param1", List.of( "value1" ) ) //
                    .containsEntry( "param2", List.of( "value2" ) );
        } );
    }

    @Test
    void shouldThrowExceptionWhenFilterRuleFactoryNotPresentButRuleIsDefinedInTheFilterList() {
        final var request = createPageRequest().copy( b -> b.filter(
                newTestRule( "TestRule", Map.of( "param1", List.of( "value1" ), "param2", List.of( "value2" ) ) ) ) );
        final RequestSerializer<TestEntity> serializer = RequestSerializer.create( TestEntity.class, _ -> {
            // No filter rule factory defined
        } );

        Assertions.setMaxStackTraceElementsDisplayed( 50 );
        Assertions.assertThatThrownBy( () -> serializer.toBase64( request ) ).isInstanceOf( SerializerException.class )
                .hasMessageContaining( "No factory registered for filter rule with name" );
    }

    /**
     * A query element which is neither a filter of the library nor a {@link FilterRule}.
     */
    private static class UnknownElement implements QueryElement {
        @Override
        public Predicate toPredicate( final QueryBuilder cqb ) {
            return null;
        }

        @Override
        public List<Attribute> attributes() {
            return List.of();
        }

        @Override
        public boolean isEmpty() {
            return false;
        }
    }

    static Stream<Arguments> filtersWithUnknownElement() {
        final var unknown = new UnknownElement();
        final var known = Filter.create( b -> b.attribute( Attribute.of( "name", String.class ) ).equalTo( "Name-1" ) );
        final var collection = Attribute.of( "items", String.class );
        return Stream.of( //
                Arguments.of( "top level", unknown ), //
                Arguments.of( "and", Filters.and( known, unknown ) ), //
                Arguments.of( "or", Filters.or( known, unknown ) ), //
                Arguments.of( "element filter", Filters.anyMatch( collection, unknown ) ), //
                Arguments.of( "outer filter", Filters.anyMatch( collection, Filters.outer( 1, unknown ) ) ) );
    }

    @ParameterizedTest( name = "{0}" )
    @MethodSource( "filtersWithUnknownElement" )
    void shouldRejectUnknownQueryElementsOnSerialization( final String description, final QueryElement filter ) {
        final PageRequest<TestEntity> request = PageRequest.create( b -> b.asc( TestEntity_.id ).filter( filter ) );
        final RequestSerializer<TestEntity> serializer = RequestSerializer.create( TestEntity.class, _ -> {
        } );

        Assertions.assertThatThrownBy( () -> serializer.toBase64( request ) )
                .isInstanceOf( SerializerException.class )
                .hasMessageContaining( UnknownElement.class.getName() )
                .hasMessageContaining( "RuleFactory" );
    }

    @Test
    void shouldSerializeAndDeserializeRequestsContainingAlwaysFilters() {
        final var request = createPageRequest().copy( b -> b.filter( Filters.and( //
                attribute( TestEntity_.name ).equalTo( "Name-1" ), //
                Filters.filterAll(), //
                attribute( TestEntity_.id ).greaterThan( 1L ) //
        ) ) );

        final RequestSerializer<TestEntity> serializer = RequestSerializer.create( TestEntity.class, _ -> {
        } );
        final var serializedRequest = serializer.toBase64( request );
        final var deserializedRequest = serializer.toPageRequest( serializedRequest );

        final var deserializedFilter = deserializedRequest.firstFilterWith(
                f -> f instanceof final Filter ff && ff.operation() == FilterType.ALWAYS );
        assertThat( deserializedFilter ).isPresent().get().satisfies( f -> {
            assertThat( f ).isInstanceOf( Filter.class );
            assertThat( ((Filter) f).values() ).hasSize( 1 ).first().isEqualTo( Boolean.FALSE );
        } );
    }

    @Test
    void shouldSerializeAndDeserializeRequestsContainingNegatedFilters() {
        final var request = createPageRequest().copy( b -> b.filter( Filters.and( //
                attribute( TestEntity_.name ).notEqualTo( "Name-1" ), //
                attribute( TestEntity_.name ).notIn( "Name-2", "Name-3" ), //
                attribute( TestEntity_.name ).notLike( "Name-%" ) //
        ) ) );

        final RequestSerializer<TestEntity> serializer = RequestSerializer.create( TestEntity.class, _ -> {
        } );
        final var serializedRequest = serializer.toBase64( request );
        final var deserializedRequest = serializer.toPageRequest( serializedRequest );

        assertThat( deserializedRequest ).isEqualTo( request );
        assertThat( deserializedRequest.firstFilterWith(
                f -> f instanceof final Filter ff && ff.operation() == FilterType.NOT_EQUAL_TO ) ).isPresent();
        assertThat( deserializedRequest.firstFilterWith(
                f -> f instanceof final Filter ff && ff.operation() == FilterType.NOT_LIKE ) ).isPresent();
    }

    @Test
    void shouldKeepIgnoreCaseWhenDeserializingWithAttributeResolver() {
        final var sharedEncrypter = Encrypter.getInstance( "1234567890ABCDEFGHIJKlmnopqrst--" );
        final var serializerA = RequestSerializer.create( TestEntity.class, b -> b.encrypter( sharedEncrypter ) );

        final var request = PageRequest.<TestEntity>create( r -> r.asc( TestEntity_.id )
                .filter( Filters.or( Filters.ignoreCase( TestEntity_.name ).like( "%abc%" ),
                        attribute( TestEntity_.name ).equalTo( "Abc" ) ) ) );
        final var serialized = serializerA.toBase64( request );

        // Instance B has never seen the attributes, the resolver creates them without the case flag
        final AttributeResolver resolver = name -> switch ( name ) {
            case "id" -> Attribute.of( TestEntity_.id );
            case "name" -> Attribute.of( TestEntity_.name );
            default -> throw new IllegalArgumentException( "Unknown attribute: " + name );
        };
        final var serializerB = RequestSerializer.create( TestEntity.class,
                b -> b.encrypter( sharedEncrypter ).attributeResolver( resolver ) );
        final var deserialized = serializerB.toPageRequest( serialized );

        assertThat( deserialized ).isEqualTo( request );
        assertThat( deserialized.filters().attributes() ).extracting( Attribute::ignoreCase )
                .containsExactlyInAnyOrder( true, false );
    }

    @Test
    void shouldNotTakeIgnoreCaseFromCachedAttribute() {
        final RequestSerializer<TestEntity> serializer = RequestSerializer.create( TestEntity.class, _ -> {
        } );
        // The first request puts the case-insensitive attribute into the cache
        serializer.toBase64( PageRequest.create( r -> r.asc( TestEntity_.id )
                .filter( Filters.ignoreCase( TestEntity_.name ).equalTo( "abc" ) ) ) );
        final var caseSensitive = PageRequest.<TestEntity>create( r -> r.asc( TestEntity_.id )
                .filter( attribute( TestEntity_.name ).equalTo( "abc" ) ) );

        final var deserialized = serializer.toPageRequest( serializer.toBase64( caseSensitive ) );

        assertThat( deserialized ).isEqualTo( caseSensitive );
        assertThat( deserialized.filters().attributes() ).singleElement()
                .satisfies( a -> assertThat( a.ignoreCase() ).isFalse() );
    }

    @Test
    void shouldDeserializeCursorsWithoutIgnoreCaseFlagAsCaseSensitive() {
        // A cursor written before the flag existed has no ignore_case field
        final var dto = Cursor.PageRequest.newBuilder()
                .setPageSize( 5 )
                .setFirstPage( true )
                .addPositions( Cursor.Position.newBuilder()
                        .setAttribute( Cursor.Attribute.newBuilder().setName( "id" ) ) )
                .setFilters( Cursor.FilterList.newBuilder()
                        .addFilters( Cursor.Filter.newBuilder()
                                .setAttribute( Cursor.Attribute.newBuilder().setName( "name" ) )
                                .addValues( Cursor.Value.newBuilder().setValue( "abc" ) ) ) )
                .build();
        final var encrypter = Encrypter.getInstance();
        final var serializer = RequestSerializer.create( TestEntity.class,
                b -> b.encrypter( encrypter )
                        .use( Attribute.of( TestEntity_.id ) )
                        .use( Attribute.of( TestEntity_.name ).withIgnoreCase() ) );

        final var deserialized = serializer.toPageRequest( encrypter.encrypt( dto.toByteArray() ) );

        assertThat( deserialized.filters().attributes() ).singleElement()
                .satisfies( a -> assertThat( a.ignoreCase() ).isFalse() );
    }

    @Test
    void shouldDeserializeUsingAttributeResolverWhenCacheIsEmpty() {
        // Shared secret simulates multi-instance deployment with shared encryption key
        final var sharedEncrypter = Encrypter.getInstance( "1234567890ABCDEFGHIJKlmnopqrst--" );

        // Simulate instance A: serialize with one serializer
        final var serializerA = RequestSerializer.create( TestEntity.class, b -> b.encrypter( sharedEncrypter ) );
        final var request = PageRequest.<TestEntity>create( r -> r.asc( TestEntity_.name ).pageSize( 10 ) );
        final var serialized = serializerA.toBase64( request );

        // Simulate instance B: different serializer with empty cache but with an AttributeResolver
        final AttributeResolver resolver = name -> {
            if ( "name".equals( name ) ) {
                return Attribute.of( "name", String.class );
            }
            throw new IllegalArgumentException( "Unknown attribute: " + name );
        };
        final var serializerB = RequestSerializer.create( TestEntity.class,
                b -> b.encrypter( sharedEncrypter ).attributeResolver( resolver ) );
        final var deserialized = serializerB.toPageRequest( serialized );

        assertThat( deserialized ).isEqualTo( request );
        assertThat( deserialized.positions() ).isNotEmpty();
        assertThat( deserialized.positions().getFirst().attribute().name() ).isEqualTo( "name" );
    }

    @Test
    void shouldPreferCachedAttributeOverResolver() {
        // Attribute registered via .use() should take precedence over the resolver
        final var nameAttribute = Attribute.of( TestEntity_.name );
        final AttributeResolver resolver = _ -> {
            throw new AssertionError( "Resolver should not be called when attribute is cached" );
        };

        final var serializer = RequestSerializer.create( TestEntity.class,
                b -> b.use( nameAttribute ).attributeResolver( resolver ) );

        final var request = PageRequest.<TestEntity>create( r -> r.asc( TestEntity_.name ).pageSize( 10 ) );
        final var serialized = serializer.toBase64( request );
        final var deserialized = serializer.toPageRequest( serialized );

        assertThat( deserialized ).isEqualTo( request );
    }

    @Test
    void shouldThrowSerializerExceptionWhenNoResolverAndNoCachedAttribute() {
        // Shared secret simulates multi-instance deployment with shared encryption key
        final var sharedEncrypter = Encrypter.getInstance( "1234567890ABCDEFGHIJKlmnopqrst--" );

        // Serialize on one serializer (so cache is populated there)
        final var serializerA = RequestSerializer.create( TestEntity.class, b -> b.encrypter( sharedEncrypter ) );
        final var request = PageRequest.<TestEntity>create( r -> r.asc( TestEntity_.name ).pageSize( 10 ) );
        final var serialized = serializerA.toBase64( request );

        // Deserialize on a different serializer with empty cache and no resolver
        final var serializerB = RequestSerializer.create( TestEntity.class, b -> b.encrypter( sharedEncrypter ) );

        Assertions.assertThatThrownBy( () -> serializerB.toPageRequest( serialized ) )
                .isInstanceOf( SerializerException.class ).hasMessageContaining( "No attribute found for name: name" );
    }

    @Test
    void shouldDeserializeFiltersUsingAttributeResolverWhenCacheIsEmpty() {
        // Shared secret simulates multi-instance deployment with shared encryption key
        final var sharedEncrypter = Encrypter.getInstance( "1234567890ABCDEFGHIJKlmnopqrst--" );

        // Serialize with one serializer that learns the attributes
        final var serializerA = RequestSerializer.create( TestEntity.class, b -> b.encrypter( sharedEncrypter ) );
        final var request = PageRequest.<TestEntity>create(
                r -> r.asc( TestEntity_.name ).filter( Filters.attribute( TestEntity_.id ).equalTo( 42L ) ) );
        final var serialized = serializerA.toBase64( request );

        // Deserialize on a different serializer with a resolver
        final AttributeResolver resolver = name -> switch ( name ) {
            case "name" -> Attribute.of( "name", String.class );
            case "id" -> Attribute.of( "id", Long.class );
            default -> throw new IllegalArgumentException( "Unknown: " + name );
        };
        final var serializerB = RequestSerializer.create( TestEntity.class,
                b -> b.encrypter( sharedEncrypter ).attributeResolver( resolver ) );
        final var deserialized = serializerB.toPageRequest( serialized );

        assertThat( deserialized ).isEqualTo( request );
    }
}
