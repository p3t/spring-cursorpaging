package io.vigier.cursorpaging.jpa.itest;

import io.vigier.cursorpaging.jpa.Attribute;
import io.vigier.cursorpaging.jpa.PageRequest;
import io.vigier.cursorpaging.jpa.QueryElement;
import io.vigier.cursorpaging.jpa.itest.config.JpaConfig;
import io.vigier.cursorpaging.jpa.itest.model.DataRecord;
import io.vigier.cursorpaging.jpa.itest.model.DataRecord_;
import io.vigier.cursorpaging.jpa.itest.model.LineItem;
import io.vigier.cursorpaging.jpa.itest.model.LineItem_;
import io.vigier.cursorpaging.jpa.itest.repository.DataRecordRepository;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import static io.vigier.cursorpaging.jpa.Filters.allMatch;
import static io.vigier.cursorpaging.jpa.Filters.and;
import static io.vigier.cursorpaging.jpa.Filters.anyMatch;
import static io.vigier.cursorpaging.jpa.Filters.attribute;
import static io.vigier.cursorpaging.jpa.Filters.noneMatch;
import static io.vigier.cursorpaging.jpa.Filters.or;
import static io.vigier.cursorpaging.jpa.Filters.outer;
import static io.vigier.cursorpaging.jpa.itest.TestData.NAME_ALPHA;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Element filters: conditions on the same element of a collection ({@code EXISTS} / {@code NOT EXISTS} subqueries).
 */
@SpringBootTest
@Import( { PostgreSqlTestConfiguration.class, JpaConfig.class } )
class PostgreSqlElementFilterTest {

    private static final Attribute KEYWORD = Attribute.element( String.class );

    @Autowired
    private DataRecordRepository dataRecordRepository;
    @Autowired
    private TestDataPersister testDataPersister;

    private List<DataRecord> all;

    @BeforeEach
    void setUp() {
        testDataPersister.deleteAll();
        all = new ArrayList<>( testDataPersister.persist( TestData.create( td -> td.recordCount( 60 ) ) ).records() );
    }

    @AfterEach
    void cleanup() {
        testDataPersister.deleteAll();
    }

    private static Predicate<LineItem> itemA( final int minQty ) {
        return i -> "A".equals( i.getSku() ) && i.getQty() > minQty;
    }

    @Test
    void shouldApplyConditionsOfAnyMatchToTheSameElement() {
        final var sameElement = ids( r -> r.getItems().stream().anyMatch( itemA( 2 ) ) );
        final var differentElements = ids( r -> r.getItems().stream().anyMatch( i -> "A".equals( i.getSku() ) )
                && r.getItems().stream().anyMatch( i -> i.getQty() > 2 ) );
        assertThat( sameElement ).isNotEmpty().hasSizeLessThan( differentElements.size() );

        assertThat( load( anyMatch( DataRecord_.items, and( attribute( LineItem_.sku ).equalTo( "A" ),
                attribute( LineItem_.qty ).greaterThan( 2 ) ) ) ) ).containsExactlyInAnyOrderElementsOf( sameElement );
        // without an element filter, each condition joins the collection: different elements
        assertThat( load( and( attribute( DataRecord_.items, LineItem_.sku ).equalTo( "A" ),
                attribute( DataRecord_.items, LineItem_.qty ).greaterThan( 2 ) ) ) ) //
                .containsExactlyInAnyOrderElementsOf( differentElements );
    }

    @Test
    void shouldMatchRecordsWithoutSuchElementForNoneMatch() {
        final var expected = ids( r -> r.getItems().stream().noneMatch( itemA( 2 ) ) );
        assertThat( all ).anySatisfy( r -> assertThat( r.getItems() ).isEmpty() );

        assertThat( load( noneMatch( DataRecord_.items, and( attribute( LineItem_.sku ).equalTo( "A" ),
                attribute( LineItem_.qty ).greaterThan( 2 ) ) ) ) ).containsExactlyInAnyOrderElementsOf( expected );
    }

    @Test
    void shouldMatchRecordsWhoseElementsAllFulfillTheConditionForAllMatch() {
        final var expected = ids( r -> r.getItems().stream().allMatch( i -> i.getQty() > 0 ) );
        assertThat( expected ).anySatisfy( id -> assertThat( record( id ).getItems() ).isEmpty() );

        assertThat( load( allMatch( DataRecord_.items, attribute( LineItem_.qty ).greaterThan( 0 ) ) ) ) //
                .containsExactlyInAnyOrderElementsOf( expected );
    }

    @Test
    void shouldApplyConditionsToTheSameValueOfACollectionOfBasicValues() {
        final var expected = ids( r -> r.getKeywords().stream().anyMatch( k -> k.compareTo( "k0" ) > 0 && k.compareTo( "k2" ) < 0 ) );
        assertThat( expected ).isNotEmpty();

        assertThat( load( anyMatch( DataRecord_.keywords, and( attribute( KEYWORD ).greaterThan( "k0" ),
                attribute( KEYWORD ).lessThan( "k2" ) ) ) ) ).containsExactlyInAnyOrderElementsOf( expected );
    }

    @Test
    void shouldMatchNoValueOfACollectionOfBasicValuesForNotEqualTo() {
        final var expected = ids( r -> !r.getKeywords().contains( "k1" ) );

        assertThat( load( attribute( Attribute.of( DataRecord_.keywords ) ).notEqualTo( "k1" ) ) ) //
                .containsExactlyInAnyOrderElementsOf( expected );
    }

    @Test
    void shouldEvaluateOuterFilterOnTheRootWithinTheSubexpressionOfTheElement() {
        // an Alpha record with an item A, but none with a quantity > 2: matches only because of the outer condition
        addAlphaRecordWithItemA1( Set.of() );
        // an item A, which also has a quantity > 2 unless the record is named Alpha
        final var expected = ids( r -> r.getItems().stream().anyMatch( i -> "A".equals( i.getSku() ) //
                && ( i.getQty() > 2 || NAME_ALPHA.equals( r.getName() ) ) ) );
        assertThat( expected ).anySatisfy( id -> assertThat( record( id ) ).satisfies(
                r -> assertThat( r.getName() ).isEqualTo( NAME_ALPHA ),
                r -> assertThat( r.getItems() ).noneMatch( itemA( 2 ) ) ) );

        assertThat( load( anyMatch( DataRecord_.items, and( attribute( LineItem_.sku ).equalTo( "A" ),
                or( attribute( LineItem_.qty ).greaterThan( 2 ),
                        outer( 1, attribute( DataRecord_.name ).equalTo( NAME_ALPHA ) ) ) ) ) ) ) //
                .containsExactlyInAnyOrderElementsOf( expected );
    }

    @Test
    void shouldRequireAnElementForAnOuterFilterWithinAnyMatch() {
        // EXISTS requires an element: an Alpha record without items does not match
        final var expected = ids( r -> r.getItems().stream().anyMatch( i -> "A".equals( i.getSku() ) //
                || NAME_ALPHA.equals( r.getName() ) ) );
        final var outside = ids( r -> NAME_ALPHA.equals( r.getName() ) //
                || r.getItems().stream().anyMatch( i -> "A".equals( i.getSku() ) ) );
        assertThat( outside ).anySatisfy( id -> assertThat( record( id ) ).satisfies(
                r -> assertThat( r.getName() ).isEqualTo( NAME_ALPHA ),
                r -> assertThat( r.getItems() ).isEmpty() ) );

        assertThat( load( anyMatch( DataRecord_.items, or( attribute( LineItem_.sku ).equalTo( "A" ),
                outer( 1, attribute( DataRecord_.name ).equalTo( NAME_ALPHA ) ) ) ) ) ) //
                .containsExactlyInAnyOrderElementsOf( expected );
        assertThat( load( or( attribute( DataRecord_.name ).equalTo( NAME_ALPHA ),
                anyMatch( DataRecord_.items, attribute( LineItem_.sku ).equalTo( "A" ) ) ) ) ) //
                .containsExactlyInAnyOrderElementsOf( outside );
    }

    @Test
    void shouldNestElementFilters() {
        // an item A, and within its scope: every keyword of the record is not k1
        final var expected = ids( r -> r.getItems().stream().anyMatch( i -> "A".equals( i.getSku() ) )
                && !r.getKeywords().contains( "k1" ) );

        assertThat( load( anyMatch( DataRecord_.items, and( attribute( LineItem_.sku ).equalTo( "A" ),
                outer( 1, allMatch( DataRecord_.keywords, attribute( KEYWORD ).notEqualTo( "k1" ) ) ) ) ) ) ) //
                .containsExactlyInAnyOrderElementsOf( expected );
    }

    @Test
    void shouldCountOuterLevelsOnTheStackOfElementFilters() {
        // an Alpha record with an item A, but no keyword k1 and no item with a quantity > 2: matches only by outer(2)
        addAlphaRecordWithItemA1( Set.of( "k2" ) );
        // stack within keywords: root, item, keyword (although keywords is joined from the root)
        // an item A and a keyword k1, unless the item has a quantity > 2 or the record is named Alpha
        final var expected = ids( r -> r.getItems().stream().anyMatch( i -> "A".equals( i.getSku() ) //
                && r.getKeywords().stream().anyMatch( k -> "k1".equals( k ) || i.getQty() > 2 //
                || NAME_ALPHA.equals( r.getName() ) ) ) );
        // each of the outer conditions makes a difference
        assertThat( expected ).anySatisfy( id -> assertThat( record( id ) ).satisfies(
                r -> assertThat( r.getKeywords() ).doesNotContain( "k1" ),
                r -> assertThat( r.getName() ).isNotEqualTo( NAME_ALPHA ) ) );
        assertThat( expected ).anySatisfy( id -> assertThat( record( id ) ).satisfies(
                r -> assertThat( r.getKeywords() ).doesNotContain( "k1" ),
                r -> assertThat( r.getItems() ).noneMatch( itemA( 2 ) ) ) );

        assertThat( load( anyMatch( DataRecord_.items, and( attribute( LineItem_.sku ).equalTo( "A" ),
                outer( 1, anyMatch( DataRecord_.keywords, or( attribute( KEYWORD ).equalTo( "k1" ),
                        outer( 1, attribute( LineItem_.qty ).greaterThan( 2 ) ),
                        outer( 2, attribute( DataRecord_.name ).equalTo( NAME_ALPHA ) ) ) ) ) ) ) ) ) //
                .containsExactlyInAnyOrderElementsOf( expected );
    }

    @Test
    void shouldLoadAllPagesWithElementFilter() {
        final var expected = ids( r -> r.getItems().stream().anyMatch( itemA( 1 ) ) );
        final var filter = anyMatch( DataRecord_.items,
                and( attribute( LineItem_.sku ).equalTo( "A" ), attribute( LineItem_.qty ).greaterThan( 1 ) ) );

        final var loaded = new ArrayList<UUID>();
        var request = PageRequest.<DataRecord>create( b -> b.pageSize( 3 ).asc( DataRecord_.id ).filter( filter )
                .enableTotalCount( true ) );
        while ( request != null ) {
            final var page = dataRecordRepository.loadPage( request );
            assertThat( page.getTotalCount() ).contains( (long) expected.size() );
            page.forEach( r -> loaded.add( r.getId() ) );
            request = page.next().orElse( null );
        }

        assertThat( loaded ).doesNotHaveDuplicates().containsExactlyInAnyOrderElementsOf( expected );
    }

    /**
     * Adds a record named Alpha with the item A (quantity 1) and the given keywords.
     */
    private void addAlphaRecordWithItemA1( final Set<String> keywords ) {
        all.add( dataRecordRepository.save( DataRecord.builder()
                .name( NAME_ALPHA )
                .securityClass( all.getFirst().getSecurityClass() )
                .items( new HashSet<>( Set.of( new LineItem( "A", 1 ) ) ) )
                .keywords( new HashSet<>( keywords ) )
                .build() ) );
    }

    private List<UUID> ids( final Predicate<DataRecord> condition ) {
        return all.stream().filter( condition ).map( DataRecord::getId ).toList();
    }

    private DataRecord record( final UUID id ) {
        return all.stream().filter( r -> r.getId().equals( id ) ).findFirst().orElseThrow();
    }

    private List<UUID> load( final QueryElement filter ) {
        final var page = dataRecordRepository.loadPage(
                PageRequest.create( b -> b.pageSize( 100 ).asc( DataRecord_.id ).filter( filter ) ) );
        return page.content().stream().map( DataRecord::getId ).toList();
    }
}
