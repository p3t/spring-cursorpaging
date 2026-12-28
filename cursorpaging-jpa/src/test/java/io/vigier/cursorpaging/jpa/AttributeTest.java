package io.vigier.cursorpaging.jpa;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AttributeTest {

    static class Tag {
    }

    @Test
    void shouldDetectCollectionSegments() {
        assertThat( EntitySegment.of( "tags", Set.class ).isCollection() ).isTrue();
        assertThat( EntitySegment.of( "tags", List.class ).isCollection() ).isTrue();
        assertThat( EntitySegment.of( "tagsByKey", Map.class ).isCollection() ).isTrue();
        assertThat( EntitySegment.of( "name", String.class ).isCollection() ).isFalse();
        assertThat( EntitySegment.of( "owner", null ).isCollection() ).isFalse();
        assertThat( MapEntrySegment.of( "labels", "color", String.class ).isCollection() ).isFalse();
    }

    @Test
    void shouldHaveCollectionInPathForSetSegment() {
        assertThat( Attribute.of( "tags", Set.class, "name", String.class )
                .hasCollectionInPath() ).isTrue();
    }

    @Test
    void shouldHaveCollectionInPathForListSegmentInLongerPath() {
        assertThat( Attribute.of( "owner", Object.class, "tags", List.class, "name", String.class )
                .hasCollectionInPath() ).isTrue();
    }

    @Test
    void shouldHaveCollectionInPathForMapSegment() {
        assertThat( Attribute.of( "tagsByKey", Map.class, "name", String.class )
                .hasCollectionInPath() ).isTrue();
    }

    @Test
    void shouldNotHaveCollectionInPathForSingularPath() {
        assertThat( Attribute.of( "name", String.class )
                .hasCollectionInPath() ).isFalse();
        assertThat( Attribute.of( "securityClass", Tag.class, "level", Integer.class )
                .hasCollectionInPath() ).isFalse();
    }

    @Test
    void shouldNotHaveCollectionInPathForCollectionAsLastSegment() {
        assertThat( Attribute.of( "owner", Tag.class, "tags", Set.class )
                .hasCollectionInPath() ).isFalse();
    }

    @Test
    void shouldHaveCollectionInPathForCollectionOfBasicValuesAsLastSegment() {
        assertThat( Attribute.of( CollectionElementSegment.of( "keywords", String.class ) )
                .hasCollectionInPath() ).isTrue();
        assertThat( Attribute.element( String.class )
                .hasCollectionInPath() ).isFalse();
    }

    @Test
    void shouldAppendRelativeAttribute() {
        final var items = Attribute.of( EntitySegment.of( "items", Set.class ) );
        final var tags = Attribute.of( CollectionElementSegment.of( "tags", String.class ) );

        final var sku = items.append( Attribute.of( "sku", String.class ).withIgnoreCase() );
        assertThat( sku.name() ).isEqualTo( "items.sku" );
        assertThat( sku.ignoreCase() ).isTrue();
        assertThat( items.append( tags ).append( Attribute.element( String.class ) ) ).isEqualTo(
                items.append( tags ) );
    }

    @Test
    void shouldCreateSubPath() {
        final var sku = Attribute.of( "items", Set.class, "sku", String.class ).withIgnoreCase();
        final var keywords = Attribute.of( CollectionElementSegment.of( "keywords", String.class ) );

        assertThat( sku.subPath( 1 ) ).isEqualTo( Attribute.of( "sku", String.class ).withIgnoreCase() );
        assertThat( keywords.subPath( 1 ) ).isEqualTo( Attribute.element( String.class ) );
        assertThat( keywords.subPath( 1 ).isElement() ).isTrue();
        assertThat( keywords.subPath( 1 ).name() ).isEmpty();
        assertThatThrownBy( () -> sku.subPath( 2 ) ).isInstanceOf( IllegalArgumentException.class );
    }

    @Test
    void shouldNotHaveCollectionInPathForMapEntry() {
        assertThat( Attribute.of( MapEntrySegment.of( "labels", "color", String.class ) )
                .hasCollectionInPath() ).isFalse();
    }

    @Test
    void shouldNotHaveCollectionInPathForSegmentWithoutType() {
        assertThat( Attribute.of( EntitySegment.of( "owner", null ), EntitySegment.of( "name", String.class ) )
                .hasCollectionInPath() ).isFalse();
    }
}
