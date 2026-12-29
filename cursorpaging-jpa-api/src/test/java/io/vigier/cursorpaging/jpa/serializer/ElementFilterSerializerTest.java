package io.vigier.cursorpaging.jpa.serializer;

import io.vigier.cursorpaging.jpa.Attribute;
import io.vigier.cursorpaging.jpa.AttributeResolver;
import io.vigier.cursorpaging.jpa.CollectionElementSegment;
import io.vigier.cursorpaging.jpa.EntitySegment;
import io.vigier.cursorpaging.jpa.PageRequest;
import io.vigier.cursorpaging.jpa.QueryElement;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static io.vigier.cursorpaging.jpa.Filters.allMatch;
import static io.vigier.cursorpaging.jpa.Filters.and;
import static io.vigier.cursorpaging.jpa.Filters.anyMatch;
import static io.vigier.cursorpaging.jpa.Filters.attribute;
import static io.vigier.cursorpaging.jpa.Filters.noneMatch;
import static io.vigier.cursorpaging.jpa.Filters.or;
import static io.vigier.cursorpaging.jpa.Filters.outer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Serialization of element filters ({@code anyMatch}, {@code noneMatch}, {@code allMatch}) and outer filters: the
 * attributes within an element filter are relative to the element, they are resolved via their full path.
 */
class ElementFilterSerializerTest {

    private static final EntitySegment ITEMS_SEGMENT = EntitySegment.of( "items", Set.class );
    private static final Attribute ITEMS = Attribute.of( ITEMS_SEGMENT );
    private static final Attribute KEYWORDS = Attribute.of( CollectionElementSegment.of( "keywords", String.class ) );
    private static final Attribute TAGS = Attribute.of( CollectionElementSegment.of( "tags", String.class ) );
    private static final Attribute SKU = Attribute.of( "sku", String.class );
    private static final Attribute QTY = Attribute.of( "qty", Integer.class );
    private static final Attribute NAME = Attribute.of( "name", String.class );
    private static final Attribute ELEMENT = Attribute.element( String.class );

    /**
     * Resolves the full paths from the root entity, like the {@code JpaMetamodelAttributeResolver}.
     */
    private static final Map<String, Attribute> ATTRIBUTES = Map.of( //
            "name", NAME, //
            "items", ITEMS, //
            "items.sku", ITEMS.append( SKU ), //
            "items.qty", ITEMS.append( QTY ), //
            "items.tags", ITEMS.append( TAGS ), //
            "keywords", KEYWORDS );

    private static final AttributeResolver RESOLVER = name -> {
        final var attribute = ATTRIBUTES.get( name );
        if ( attribute == null ) {
            throw new IllegalArgumentException( "Unknown attribute: " + name );
        }
        return attribute;
    };

    private final Encrypter encrypter = Encrypter.getInstance();

    private static PageRequest<Object> requestWith( final QueryElement filter ) {
        return PageRequest.create( b -> b.pageSize( 10 ).asc( NAME ).filter( filter ) );
    }

    private static QueryElement complexFilter() {
        return and( attribute( NAME ).equalTo( "X" ), //
                anyMatch( ITEMS, and( //
                        attribute( SKU ).equalTo( "A" ), //
                        attribute( QTY ).greaterThan( 2 ), //
                        outer( 1, or( attribute( NAME ).equalTo( "Y" ), attribute( NAME ).equalTo( "Z" ) ) ), //
                        anyMatch( TAGS, attribute( ELEMENT ).equalTo( "red" ) ) ) ), //
                noneMatch( ITEMS, attribute( QTY ).lessThan( 0 ) ), //
                allMatch( KEYWORDS, attribute( ELEMENT ).notEqualTo( "k1" ) ) );
    }

    /**
     * An element filter within an outer filter: its scope is added on top of the whole stack (root, item, keyword),
     * although {@code keywords} is joined from the root. So {@code outer( 1 )} within {@code keywords} is the item.
     */
    private static QueryElement elementFilterWithinOuterFilter() {
        return anyMatch( ITEMS, and( attribute( SKU ).equalTo( "A" ), //
                outer( 1, anyMatch( KEYWORDS, or( attribute( ELEMENT ).equalTo( "k1" ), //
                        outer( 1, attribute( QTY ).greaterThan( 2 ) ), //
                        outer( 2, attribute( NAME ).equalTo( "Alpha" ) ) ) ) ) ) );
    }

    @Test
    void shouldResolveOuterFilterWithinElementFilterWithinOuterFilterOnTheStack() {
        final var request = requestWith( elementFilterWithinOuterFilter() );
        final var writer = RequestSerializer.create( Object.class,
                b -> b.encrypter( encrypter ).attributeResolver( RESOLVER ) );
        final var reader = RequestSerializer.create( Object.class,
                b -> b.encrypter( encrypter ).attributeResolver( RESOLVER ) );

        assertThat( reader.toPageRequest( writer.toBytes( request ) ) ).isEqualTo( request );
    }

    @Test
    void attributesOfOuterFilterWithinElementFilterWithinOuterFilterAreFullPaths() {
        assertThat( elementFilterWithinOuterFilter().attributes() ).extracting( Attribute::name )
                .containsExactly( "items", "items.sku", "keywords", "keywords", "items.qty", "name" );
    }

    @Test
    void shouldSerializeElementFiltersWithTheSameSerializer() {
        final var request = requestWith( complexFilter() );
        final var serializer = RequestSerializer.create( Object.class, b -> b.attributeResolver( RESOLVER ) );

        assertThat( serializer.toPageRequest( serializer.toBytes( request ) ) ).isEqualTo( request );
    }

    @Test
    void shouldResolveRelativeAttributesWithANewSerializer() {
        final var request = requestWith( complexFilter() );
        final var writer = RequestSerializer.create( Object.class,
                b -> b.encrypter( encrypter ).attributeResolver( RESOLVER ) );
        final var reader = RequestSerializer.create( Object.class,
                b -> b.encrypter( encrypter ).attributeResolver( RESOLVER ) );

        assertThat( reader.toPageRequest( writer.toBytes( request ) ) ).isEqualTo( request );
    }

    @Test
    void shouldKeepIgnoreCaseOfRelativeAttributes() {
        final var request = requestWith( anyMatch( ITEMS, attribute( SKU.withIgnoreCase() ).equalTo( "a" ) ) );
        final var serializer = RequestSerializer.create( Object.class, b -> b.attributeResolver( RESOLVER ) );

        assertThat( serializer.toPageRequest( serializer.toBytes( request ) ) ).isEqualTo( request );
    }

    @Test
    void shouldApplyTheResolverToTheFullPath() {
        final var request = requestWith( anyMatch( ITEMS, attribute( Attribute.of( "price", Integer.class ) ).equalTo( 1 ) ) );
        final var writer = RequestSerializer.create( Object.class,
                b -> b.encrypter( encrypter ).attributeResolver( RESOLVER ) );
        final var reader = RequestSerializer.create( Object.class,
                b -> b.encrypter( encrypter ).attributeResolver( RESOLVER ) );
        final var bytes = writer.toBytes( request );

        assertThatThrownBy( () -> reader.toPageRequest( bytes ) ).hasMessageContaining( "items.price" );
    }

    @Test
    void attributesOfElementFilterAreFullPaths() {
        assertThat( complexFilter().attributes() ).extracting( Attribute::name )
                .containsExactly( "name", "items", "items.sku", "items.qty", "name", "name", "items.tags", "items.tags",
                        "items", "items.qty", "keywords", "keywords" );
        assertThat( List.copyOf( complexFilter().attributes() ) ).contains( ITEMS.append( TAGS ) );
    }
}
