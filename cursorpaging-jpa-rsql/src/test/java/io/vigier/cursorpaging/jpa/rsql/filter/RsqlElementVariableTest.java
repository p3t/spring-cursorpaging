package io.vigier.cursorpaging.jpa.rsql.filter;

import io.vigier.cursorpaging.jpa.*;
import io.vigier.cursorpaging.jpa.filter.FilterType;
import io.vigier.cursorpaging.jpa.rsql.filter.model.TestEntity;
import io.vigier.cursorpaging.jpa.rsql.filter.model.TestMetaModel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Set;

import static io.vigier.cursorpaging.jpa.Filters.*;
import static io.vigier.cursorpaging.jpa.filter.FilterType.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Element variables in selectors: conditions on the same element of a collection (see ADR
 * {@code 2026-12-11-rsql-same-element-conditions}).
 */
class RsqlElementVariableTest {

    private static final Attribute ITEMS = new Attribute( List.of( EntitySegment.of( "items", Set.class ) ) );
    private static final Attribute KEYWORDS = new Attribute(
            List.of( CollectionElementSegment.of( "keywords", String.class ) ) );
    private static final Attribute TAGS = new Attribute( List.of( CollectionElementSegment.of( "tags", String.class ) ) );
    private static final Attribute ELEMENT = Attribute.element( String.class );

    private RsqlFilterFactory<TestEntity> factory;

    @BeforeEach
    void setUp() {
        final var metaModel = TestMetaModel.init();
        factory = RsqlFilterFactory.of( metaModel.entityManager(), metaModel.entityType() );
    }

    @Test
    void shouldApplyConditionsWithShortcutVariableToTheSameElement() {
        assertThat( factory.toFilter( "items[].sku==A;items[].qty=gt=2" ) ).isEqualTo(
                anyMatch( ITEMS, and( sku( EQUAL_TO, "A" ), qty( GREATER_THAN, 2 ) ) ) );
    }

    @Test
    void shouldApplyConditionsWithNamedVariableToTheSameElement() {
        assertThat( factory.toFilter( "items[a].sku==A;items[a].qty=gt=2" ) ).isEqualTo(
                anyMatch( ITEMS, and( sku( EQUAL_TO, "A" ), qty( GREATER_THAN, 2 ) ) ) );
    }

    @Test
    void shouldApplyConditionsWithDifferentVariablesToDifferentElements() {
        assertThat( factory.toFilter( "items[a].sku==A;items[a].qty=gt=2;items[b].sku==B" ) ).isEqualTo( and( //
                anyMatch( ITEMS, and( sku( EQUAL_TO, "A" ), qty( GREATER_THAN, 2 ) ) ),
                anyMatch( ITEMS, sku( EQUAL_TO, "B" ) ) ) );
        assertThat( factory.toFilter( "items[].sku==A;items[b].sku==B" ) ).isEqualTo( and( //
                anyMatch( ITEMS, sku( EQUAL_TO, "A" ) ),
                anyMatch( ITEMS, sku( EQUAL_TO, "B" ) ) ) );
    }

    @Test
    void shouldKeepSelectorsWithoutVariableUnchanged() {
        assertThat( factory.toFilter( "items.sku==A;items.qty=gt=2" ) ).isEqualTo( and( //
                filter( "items.sku", EQUAL_TO, "A" ), filter( "items.qty", GREATER_THAN, 2 ) ) );
    }

    @Test
    void shouldKeepOperandsWithoutVariableOutsideOfTheElementFilter() {
        assertThat( factory.toFilter( "name==X;items[].sku==A;items[].qty=gt=2" ) ).isEqualTo( and( //
                name( "X" ),
                anyMatch( ITEMS, and( sku( EQUAL_TO, "A" ), qty( GREATER_THAN, 2 ) ) ) ) );
        assertThat( factory.toFilter( "items[].sku==A,name==X" ) ).isEqualTo( or( //
                anyMatch( ITEMS, sku( EQUAL_TO, "A" ) ), name( "X" ) ) );
    }

    @Test
    void shouldBindVariableAtTheSmallestSubtree() {
        assertThat( factory.toFilter( "(items[].sku==A;items[].qty=gt=2),items[].sku==B" ) ).isEqualTo(
                anyMatch( ITEMS, or( //
                        and( sku( EQUAL_TO, "A" ), qty( GREATER_THAN, 2 ) ),
                        sku( EQUAL_TO, "B" ) ) ) );
    }

    @Test
    void shouldEvaluateNestedOperandsWithoutVariableOnTheRoot() {
        assertThat( factory.toFilter( "items[].sku==A;(items[].qty=gt=2,name==X)" ) ).isEqualTo(
                anyMatch( ITEMS, and( //
                        sku( EQUAL_TO, "A" ),
                        or( qty( GREATER_THAN, 2 ), outer( 1, name( "X" ) ) ) ) ) );
    }

    @Test
    void shouldNegatePerElement() {
        assertThat( factory.toFilter( "items[].sku==A;items[].qty!=3" ) ).isEqualTo(
                anyMatch( ITEMS, and( sku( EQUAL_TO, "A" ), qty( NOT_EQUAL_TO, 3 ) ) ) );
    }

    @Test
    void shouldSupportWildcardsAndValueConverterWithVariable() {
        final var converting = factory.withValueConverter(
                ( attribute, value ) -> "items.sku".equals( attribute.name() ) ? value.toUpperCase() : value );

        assertThat( converting.toFilter( "items[].sku==a;items[].sku!=b*" ) ).isEqualTo( anyMatch( ITEMS, and( //
                sku( EQUAL_TO, "A" ), sku( FilterType.NOT_LIKE, "b%" ) ) ) );
    }

    @Test
    void shouldNestElementFiltersOfNestedCollections() {
        assertThat( factory.toFilter( "items[i].sku==A;items[i].tags[]==red" ) ).isEqualTo( anyMatch( ITEMS, and( //
                sku( EQUAL_TO, "A" ), anyMatch( TAGS, element( EQUAL_TO, "red" ) ) ) ) );
    }

    @Test
    void shouldReferToParentElementWithinNestedElementFilter() {
        assertThat( factory.toFilter( "items[i].tags[t]==red;(items[i].tags[t]==blue,items[i].qty=gt=1)" ) ) //
                .isEqualTo( anyMatch( ITEMS, anyMatch( TAGS, and( //
                        element( EQUAL_TO, "red" ), or( //
                                element( EQUAL_TO, "blue" ),
                                outer( 1, qty( GREATER_THAN, 1 ) ) ) ) ) ) );
    }

    @Test
    void shouldReferToTheRootTwoLevelsUpWithinNestedElementFilter() {
        assertThat( factory.toFilter(
                "items[i].tags[t]==red;(items[i].tags[t]==blue,items[i].qty=gt=1,name==X)" ) ) //
                .isEqualTo( anyMatch( ITEMS, anyMatch( TAGS, and( //
                        element( EQUAL_TO, "red" ), or( //
                                element( EQUAL_TO, "blue" ),
                                outer( 1, qty( GREATER_THAN, 1 ) ),
                                outer( 2, name( "X" ) ) ) ) ) ) );
    }

    @Test
    void shouldMoveOperandsSharingAnotherVariableIntoTheElementFilterWithinAnd() {
        assertThat( factory.toFilter( "items[a].sku==A;(items[a].qty=gt=1,items[b].sku==B);items[b].qty=gt=2" ) ) //
                .isEqualTo( anyMatch( ITEMS, and( //
                        sku( EQUAL_TO, "A" ), outer( 1, anyMatch( ITEMS, and( //
                                or( outer( 1, qty( GREATER_THAN, 1 ) ), sku( EQUAL_TO, "B" ) ),
                                qty( GREATER_THAN, 2 ) ) ) ) ) ) );
    }

    @Test
    void shouldRejectAmbiguousVariablesWithinOr() {
        assertThatThrownBy(
                () -> factory.toFilter( "items[a].sku==A,(items[a].qty=gt=1;items[b].sku==B),items[b].qty=gt=2" ) ) //
                .isInstanceOf( IllegalArgumentException.class )
                .hasMessageContaining( "items[a]" )
                .hasMessageContaining( "items[b]" );
    }

    @Test
    void shouldRequireEveryElementWithStar() {
        assertThat( factory.toFilter( "items[*].qty=gt=0" ) ).isEqualTo(
                Filters.allMatch( ITEMS, qty( GREATER_THAN, 0 ) ) );
        assertThat( factory.toFilter( "items[*].sku==A,items[*].qty=gt=2" ) ).isEqualTo( Filters.allMatch( ITEMS,
                or( sku( EQUAL_TO, "A" ), qty( GREATER_THAN, 2 ) ) ) );
        assertThat( factory.toFilter( "name==X;items[*].qty=gt=0;items[].qty=gt=0" ) ).isEqualTo( and( //
                name( "X" ), Filters.allMatch( ITEMS, qty( GREATER_THAN, 0 ) ),
                anyMatch( ITEMS, qty( GREATER_THAN, 0 ) ) ) );
    }

    @Test
    void shouldAddressTheValueOfACollectionOfBasicValues() {
        assertThat( factory.toFilter( "keywords[]==red" ) ).isEqualTo(
                anyMatch( KEYWORDS, element( EQUAL_TO, "red" ) ) );
        assertThat( factory.toFilter( "keywords[a]==red;keywords[b]==blue" ) ).isEqualTo( and( //
                anyMatch( KEYWORDS, element( EQUAL_TO, "red" ) ),
                anyMatch( KEYWORDS, element( EQUAL_TO, "blue" ) ) ) );
        assertThat( factory.toFilter( "keywords[]=gt=a;keywords[]=lt=c" ) ).isEqualTo( anyMatch( KEYWORDS, and( //
                element( GREATER_THAN, "a" ), element( FilterType.LESS_THAN, "c" ) ) ) );
        assertThat( factory.toFilter( "keywords!=red" ) ).isEqualTo(
                Filter.create( b -> b.attribute( KEYWORDS ).type( NOT_EQUAL_TO ).values( List.of( "red" ) ) ) );
    }

    @Test
    void shouldApplyTheAttributeResolverToThePlainSelector() {
        final var restricted = factory.withAttributeResolver( jpa -> selector -> {
            if ( "items.qty".equals( selector ) ) {
                throw new IllegalArgumentException( "Selector not allowed: " + selector );
            }
            return jpa.resolve( selector );
        } );

        assertThat( restricted.toFilter( "items[].sku==A" ) ).isEqualTo(
                anyMatch( ITEMS, sku( EQUAL_TO, "A" ) ) );
        assertThatThrownBy( () -> restricted.toFilter( "items[].qty==1" ) ) //
                .isInstanceOf( IllegalArgumentException.class )
                .hasMessage( "Selector not allowed: items.qty" );
    }

    @Test
    void shouldRejectVariableOnSelectorMappedToAnotherPath() {
        final var mapping = factory.withAttributeResolver(
                jpa -> selector -> jpa.resolve( selector.replace( "products", "items" ) ) );

        assertThatThrownBy( () -> mapping.toFilter( "products[].sku==A" ) ).isInstanceOf(
                IllegalArgumentException.class );
    }

    @ParameterizedTest
    @ValueSource( strings = { "items[0].sku==A", "items[1a].sku==A", "items[a.b].sku==A", "items[a$].sku==A",
            "items[a]x.sku==A", "auditInfo[].createdAt=gt=2024-01-01T00:00:00Z", "name[]==X", "labels[].color==red",
            "items[]==A", "keywords[].x==A" } )
    void shouldRejectInvalidVariables( final String rsql ) {
        assertThatThrownBy( () -> factory.toFilter( rsql ) ).isInstanceOf( IllegalArgumentException.class );
    }

    @Test
    void shouldExplainNumericVariable() {
        assertThatThrownBy( () -> factory.toFilter( "items[0].sku==A" ) ).hasMessageContaining( "numeric element variable" );
    }

    // -- helpers --

    private static Filter filter( final String path, final Class<? extends Comparable<?>> type, final FilterType op,
            final Comparable<?> value ) {
        return Filter.create( b -> b.attribute( Attribute.of( path, type ) ).type( op ).values( List.of( value ) ) );
    }

    private static QueryElement filter( final String fullPath, final FilterType op, final Comparable<?> value ) {
        final var segments = fullPath.split( "\\." );
        final var type = value instanceof Integer ? Integer.class : String.class;
        final var attribute = new Attribute(
                List.of( EntitySegment.of( segments[0], Set.class ), EntitySegment.of( segments[1], type ) ) );
        return Filter.create( b -> b.attribute( attribute ).type( op ).values( List.of( value ) ) );
    }

    private static Filter sku( final FilterType op, final String value ) {
        return filter( "sku", String.class, op, value );
    }

    private static Filter qty( final FilterType op, final Integer value ) {
        return filter( "qty", Integer.class, op, value );
    }

    private static Filter name( final String value ) {
        return filter( "name", String.class, EQUAL_TO, value );
    }

    private static Filter element( final FilterType op, final String value ) {
        return Filter.create( b -> b.attribute( ELEMENT ).type( op ).values( List.of( value ) ) );
    }
}
