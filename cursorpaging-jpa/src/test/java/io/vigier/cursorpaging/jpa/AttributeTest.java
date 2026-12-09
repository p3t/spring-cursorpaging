package io.vigier.cursorpaging.jpa;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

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
