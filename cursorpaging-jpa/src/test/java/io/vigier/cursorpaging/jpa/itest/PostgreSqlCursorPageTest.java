package io.vigier.cursorpaging.jpa.itest;


import io.vigier.cursorpaging.jpa.*;
import io.vigier.cursorpaging.jpa.bootstrap.CursorPageRepositoryFactoryBean;
import io.vigier.cursorpaging.jpa.filter.FilterBuilder;
import io.vigier.cursorpaging.jpa.impl.JpaMetamodelAttributeResolver;
import io.vigier.cursorpaging.jpa.filter.FilterType;
import io.vigier.cursorpaging.jpa.itest.config.JpaConfig;
import io.vigier.cursorpaging.jpa.itest.model.*;
import io.vigier.cursorpaging.jpa.itest.repository.DataRecordRepository;
import io.vigier.cursorpaging.jpa.itest.repository.NoTagFilterRule;
import io.vigier.cursorpaging.jpa.itest.repository.SecurityClassRepository;
import io.vigier.cursorpaging.jpa.itest.repository.TagRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import jakarta.transaction.Transactional;
import lombok.Builder;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;

import java.time.Instant;
import java.util.*;
import java.util.function.Function;

import static io.vigier.cursorpaging.jpa.Filters.attribute;
import static io.vigier.cursorpaging.jpa.itest.TestData.*;
import static io.vigier.cursorpaging.jpa.itest.model.AccessEntry.Action.READ;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;


@SpringBootTest
@Slf4j
@Import( { PostgreSqlTestConfiguration.class, JpaConfig.class } )
class PostgreSqlCursorPageTest {

    public static final String SUBJECT_READ_STANDARD = "read_standard";

    @Autowired
    ApplicationContext applicationContext;
    @Autowired
    private DataRecordRepository dataRecordRepository;
    @Autowired
    private SecurityClassRepository securityClassRepository;
    @Autowired
    private TestDataPersister testDataPersister;
    @Autowired
    private TagRepository tagRepository;
    @Autowired
    private EntityManager entityManager;

    @Test
    void contextLoads() {
        final var factoryBeans = applicationContext.getBeansOfType( CursorPageRepositoryFactoryBean.class );
        assertThat( factoryBeans ).isNotEmpty(); // I.e. one per repository
    }


    @AfterEach
    @Transactional
    void cleanup() {
        testDataPersister.deleteAll();
    }

    @BeforeEach
    @Transactional
    void beforeEach() {
        testDataPersister.deleteAll();
    }

    private void defaultData() {
        testDataPersister.persist( TestData.create( td -> td.recordCount( 100 ) ) );
    }

    private TestData defaultData( final int count ) {
        return testDataPersister.persist( TestData.create( td -> td.recordCount( count ) ) );
    }

    @Test
    void shouldFetchFirstPage() {
        defaultData();
        final var all = dataRecordRepository.findAll();

        final PageRequest<DataRecord> request = PageRequest.create( b -> b.pageSize( 10 ).asc( DataRecord_.id ) );

        final var firstPage = dataRecordRepository.loadPage( request );
        assertThat( firstPage ).isNotNull();
        assertThat( firstPage.getContent() ).hasSize( 10 );
        // Result should be sorted by ID...
        final var resultIdList = firstPage.getContent().stream().map( DataRecord::getId ).toList();
        final var allIdsSorted = all.stream().map( DataRecord::getId ).sorted( Comparator.comparing( UUID::toString ) )
                .limit( 10 ).toList();
        assertThat( resultIdList ).containsExactlyElementsOf( allIdsSorted );
    }

    @Test
    void shouldFetchNextPage() {
        defaultData( 30 );
        final PageRequest<DataRecord> request = PageRequest.create(
                b -> b.pageSize( 10 ).asc( Attribute.of( DataRecord.Fields.id, UUID.class ) ) );

        final var firstPage = dataRecordRepository.loadPage( request );
        assertThat( firstPage ).isNotNull().hasSize( 10 );

        final var next = firstPage.next();
        assertThat( next ).isPresent();

        final var nextPage = dataRecordRepository.loadPage( next.get().withPageSize( 20 ) );
        assertThat( nextPage ).isNotNull().hasSize( 20 ).doesNotContainAnyElementsOf( firstPage );
        assertThat( nextPage.next() ).isEmpty();
    }

    @Test
    void shouldFetchPagesOrderedByCreatedDesc() {
        defaultData( 15 );

        final PageRequest<DataRecord> request = PageRequest.create(
                b -> b.pageSize( 5 ).desc( Attribute.of( DataRecord_.auditInfo, AuditInfo_.createdAt ) )
                        .asc( Attribute.of( DataRecord_.auditInfo, AuditInfo_.modifiedAt ) ).asc( DataRecord_.id ) );

        final var firstPage = dataRecordRepository.loadPage( request );
        final var secondPage = dataRecordRepository.loadPage( firstPage.next().orElseThrow().withPageSize( 10 ) );

        assertThat( firstPage ).isNotNull();
        assertThat( secondPage ).isNotNull();

        final var all = dataRecordRepository.findAll().stream().sorted(
                        Comparator.comparing( DataRecord::getAuditInfo ).reversed().thenComparing( r -> r.getId().toString() ) )
                .toList();

        log.debug( "First page: {}",
                firstPage.content().stream().map( r -> r.getName() + " -> " + r.getAuditInfo().getCreatedAt() )
                        .toList() );
        log.debug( "Second page: {}",
                secondPage.content().stream().map( r -> r.getName() + " -> " + r.getAuditInfo().getCreatedAt() )
                        .toList() );
        log.debug( "All : {}",
                all.stream().map( r -> r.getName() + " -> " + r.getAuditInfo().getCreatedAt() ).toList() );

        assertThat( firstPage.getContent() ).hasSize( 5 );
        assertThat( secondPage.getContent() ).hasSize( 10 );

        assertThat( firstPage.getContent() ).containsExactlyElementsOf( all.subList( 0, 5 ) );
        assertThat( secondPage.getContent() ).containsExactlyElementsOf( all.subList( 5, 15 ) );
        assertThat( secondPage.next() ).isEmpty();
    }

    @Test
    void shouldFetchPagesOrderedByNameAsc() {
        final TestData testData = defaultData( 5 );
        // duplicate names
        testDataPersister.persist( testData.generateRecords( 10 ) );

        final PageRequest<DataRecord> request = PageRequest.create(
                b -> b.pageSize( 5 ).asc( DataRecord_.name ).asc( DataRecord_.id ) );

        final var firstPage = dataRecordRepository.loadPage( request );
        final var secondPage = dataRecordRepository.loadPage( firstPage.next( 10 ).orElseThrow() );
        final var all = dataRecordRepository.findAll().stream()
                .sorted( Comparator.comparing( DataRecord::getName ).thenComparing( r -> r.getId().toString() ) )
                .toList();

        assertThat( firstPage ).isNotNull();
        assertThat( secondPage ).isNotNull();

        log.debug( "First page: {}", firstPage.content().stream().map( DataRecord::getName ).toList() );
        log.debug( "Second page: {}", secondPage.content().stream().map( DataRecord::getName ).toList() );
        log.debug( "All : {}", all.stream().map( DataRecord::getName ).toList() );

        final var firstPageContent = firstPage.getContent();
        assertThat( firstPageContent ).hasSize( 5 );
        final var secondPageContent = secondPage.getContent();
        assertThat( secondPageContent ).hasSize( 10 );

        final var lastOnFirstPage = firstPageContent.getLast();
        final var firstOnSecondPage = secondPageContent.getFirst();

        assertThat( lastOnFirstPage ).extracting( DataRecord::getName ).isEqualTo( "Charlie" );
        assertThat( firstOnSecondPage ).extracting( DataRecord::getName ).isEqualTo( "Charlie" );
        assertThat( lastOnFirstPage.getId() ).isNotEqualTo( firstOnSecondPage.getId() );

        assertThat( firstPageContent ).containsExactlyElementsOf( all.subList( 0, 5 ) );
        assertThat( secondPageContent ).containsExactlyElementsOf( all.subList( 5, 15 ) );
        assertThat( secondPage.next() ).isEmpty();
    }

    @Test
    void shouldOrderRecordsDescAlsoWhenSomePropertiesContainNullValues() {
        final TestData testData = defaultData( 4 );
        testData.generateRecords( 6, td -> td.auditInfo( AuditInfo.create( Instant.now(), null ) ) );
        testData.generateRecords( 1 );

        testDataPersister.persist( testData );

        final PageRequest<DataRecord> request = PageRequest.create(
                b -> b.pageSize( 5 ).desc( Attribute.of( DataRecord_.auditInfo, AuditInfo_.modifiedAt ) )
                        .asc( DataRecord_.id ) );

        final var pages = loadAll( request, 5, 5, 1 );

        assertThat( pages.get( 0 ).getContent() ).allMatch( r -> r.getAuditInfo().getModifiedAt() == null );

        assertThat( pages.get( 1 ).getContent().getFirst() ).extracting( r -> r.getAuditInfo().getModifiedAt() )
                .isNull();
        assertThat( pages.get( 1 ).getContent().subList( 1, 5 ) ).allMatch(
                r -> r.getAuditInfo().getModifiedAt() != null );

        assertThat( pages.get( 2 ).getContent() ).allMatch( r -> r.getAuditInfo().getModifiedAt() != null );
    }

    @Test
    void shouldOrderRecordsAscendingAlsoWhenSomePropertiesContainNullValues() {
        final TestData testData = defaultData( 4 );
        testData.generateRecords( 6, td -> td.auditInfo( AuditInfo.create( Instant.now(), null ) ) );
        testData.generateRecords( 1 );

        testDataPersister.persist( testData );

        final PageRequest<DataRecord> request = PageRequest.create(
                b -> b.pageSize( 5 ).asc( Attribute.of( DataRecord_.auditInfo, AuditInfo_.modifiedAt ) )
                        .asc( DataRecord_.id ) );

        final var pages = loadAll( request, 5, 5, 1 );

        assertThat( pages.get( 0 ).getContent() ).allMatch( r -> r.getAuditInfo().getModifiedAt() != null );

        assertThat( pages.get( 1 ).getContent() ).allMatch( r -> r.getAuditInfo().getModifiedAt() == null );

        assertThat( pages.get( 2 ).getContent().getFirst() ).extracting( r -> r.getAuditInfo().getModifiedAt() )
                .isNull();
    }

    @Test
    void shouldOrderRecordsAscendingWith3AttributesAlsoWhenSomePropertiesContainNullValues() {
        final TestData testData = defaultData( 40 );
        testData.generateRecords( 50, td -> td.auditInfo( AuditInfo.create( Instant.now(), null ) ) );
        testData.generateRecords( 10, td -> td.auditInfo( AuditInfo.create( null, null ) ) );
        testData.generateRecords( 10 );

        testDataPersister.persist( testData );

        final PageRequest<DataRecord> request = PageRequest.create(
                b -> b.pageSize( 50 ).asc( Attribute.of( DataRecord_.auditInfo, AuditInfo_.modifiedAt ) )
                        .asc( Attribute.of( DataRecord_.auditInfo, AuditInfo_.createdAt ) ).asc( DataRecord_.id ) );

        final var pages = loadAll( request, 50, 50, 10 );

        assertThat( pages.get( 0 ).getContent() ).allMatch( r -> r.getAuditInfo().getModifiedAt() != null );

        assertThat( pages.get( 1 ).getContent() ).allMatch( r -> r.getAuditInfo().getModifiedAt() == null );

        assertThat( pages.get( 2 ).getContent().getFirst() ).extracting( r -> r.getAuditInfo().getModifiedAt() )
                .isNull();
    }

    @Test
    void shouldOrderRecordsDescendingWith3AttributesAlsoWhenSomePropertiesContainNullValues() {
        final TestData testData = defaultData( 4 );
        testData.generateRecords( 5, td -> td.auditInfo( AuditInfo.create( TestData.randomInstant(), null ) ) );
        testData.generateRecords( 1, td -> td.auditInfo( AuditInfo.create( null, null ) ) );
        testData.generateRecords( 1 );

        testDataPersister.persist( testData );

        final PageRequest<DataRecord> request = PageRequest.create(
                b -> b.pageSize( 5 ).desc( Attribute.of( DataRecord_.auditInfo, AuditInfo_.modifiedAt ) )
                        .desc( Attribute.of( DataRecord_.auditInfo, AuditInfo_.createdAt ) ).asc( DataRecord_.id ) );

        final var pages = loadAll( request, 5, 5, 1 );

        assertThat( pages.get( 0 ).getContent() ).allSatisfy(
                r -> assertThat( r.getAuditInfo().getModifiedAt() ).isNull() );
        assertThat( pages.get( 0 ).getContent().getFirst() ).satisfies(
                r -> assertThat( r.getAuditInfo().getCreatedAt() ).isNull() );

        assertThat( pages.get( 1 ).getContent().getFirst() ).extracting( r -> r.getAuditInfo().getModifiedAt() )
                .isNull();
        assertThat( pages.get( 1 ).getContent().subList( 1, 5 ) ).allMatch(
                r -> r.getAuditInfo().getModifiedAt() != null );

        assertThat( pages.get( 2 ).getContent().getFirst() ).extracting( r -> r.getAuditInfo().getModifiedAt() )
                .isNotNull();
    }

    private List<Page<DataRecord>> loadAll( final PageRequest<DataRecord> request, final int... expectedSizes ) {
        final var pages = new LinkedList<Page<DataRecord>>();
        int i = 0;
        for ( var nextRequest = Optional.of( request ); nextRequest.isPresent(); ++i ) {
            final var page = dataRecordRepository.loadPage( nextRequest.orElseThrow() );
            final var pageNum = i;
            assertThat( page.getContent() ).withFailMessage(
                            () -> String.format( "Page #%s should have size %s, but has size of %s. Content: %s", pageNum,
                                    expectedSizes[pageNum], page.size(), page.getContent() ) )
                    .hasSize( expectedSizes[pageNum] );
            pages.add( page );
            nextRequest = page.next();
        }
        assertThat( pages ).withFailMessage(
                () -> String.format( "Expected to find %s pages, but found only %s", expectedSizes.length,
                        pages.size() ) ).hasSize( expectedSizes.length );
        return pages;
    }

    @Test
    void shouldOrderRecordsAlsoWhenCompleteEmbeddedEntityIsNull() {
        final TestData testData = defaultData( 4 );
        testData.generateRecords( 5, td -> td.auditInfo( null ) );
        testData.generateRecords( 1 );

        testDataPersister.persist( testData );

        final PageRequest<DataRecord> request = PageRequest.create(
                b -> b.pageSize( 10 ).asc( Attribute.of( DataRecord_.auditInfo, AuditInfo_.modifiedAt ) )
                        .asc( DataRecord_.id ) );

        final var page = dataRecordRepository.loadPage( request );

        assertThat( page ).hasSize( 10 );
        assertThat( page.getContent().subList( 0, 5 ) ).allMatch( r -> r.getAuditInfo().getModifiedAt() != null );
        assertThat( page.getContent().subList( 5, 10 ) ).allMatch( r -> r.getAuditInfo() == null );
    }

    @Test
    void shouldOrderRecordsAlsoWhenCompleteEmbeddedEntityIsNullWithinMultipleRequests() {
        final TestData testData = defaultData( 4 );
        testData.generateRecords( 10, td -> td.auditInfo( null ) );
        testData.generateRecords( 1 );

        testDataPersister.persist( testData );

        final PageRequest<DataRecord> request = PageRequest.create(
                b -> b.pageSize( 10 ).asc( Attribute.of( DataRecord_.auditInfo, AuditInfo_.modifiedAt ) )
                        .asc( DataRecord_.id ).pageSize( 10 ) );

        final var page1 = dataRecordRepository.loadPage( request );
        final var page2 = dataRecordRepository.loadPage( page1.next().orElseThrow() );

        assertThat( page1 ).hasSize( 10 );
        assertThat( page1.getContent().subList( 0, 5 ) ).allMatch( r -> r.getAuditInfo() != null );
        assertThat( page1.getContent().subList( 5, 10 ) ).allMatch( r -> r.getAuditInfo() == null );

        assertThat( page2 ).hasSize( 5 );
        assertThat( page2.getContent() ).allMatch( r -> r.getAuditInfo() == null );
    }

    @Test
    void shouldOrderRecordsAlsoWhenOrderedEmbeddedEntityIsNull() {
        final TestData testData = defaultData( 4 );
        testData.generateRecords( 5, td -> td.auditInfo( null ) );
        testData.generateRecords( 1 );

        testDataPersister.persist( testData );

        final PageRequest<DataRecord> request = PageRequest.create(
                b -> b.pageSize( 10 ).desc( Attribute.of( DataRecord_.auditInfo ) ).asc( DataRecord_.id ) );

        final var page = dataRecordRepository.loadPage( request );

        assertThat( page ).hasSize( 10 );
        assertThat( page.getContent().subList( 0, 5 ) ).allMatch( r -> r.getAuditInfo() == null );
        assertThat( page.getContent().subList( 5, 10 ) ).allMatch(
                r -> r.getAuditInfo() != null && r.getAuditInfo().getModifiedAt() != null );
    }

    @Test
    void shouldPageDescThroughNullValuesNullsFirst() {
        final var now = Instant.parse( "2026-01-01T00:00:00Z" );
        final TestData testData = TestData.create( td -> td.recordCount( 0 ) );
        testData.generateRecords( 1,
                b -> b.name( "r1" ).auditInfo( AuditInfo.create( now, now.minusSeconds( 172_800 ) ) ) );
        testData.generateRecords( 1,
                b -> b.name( "r2" ).auditInfo( AuditInfo.create( now, now.minusSeconds( 86_400 ) ) ) );
        testData.generateRecords( 1, b -> b.name( "r3" ).auditInfo( AuditInfo.create( now, null ) ) );
        testData.generateRecords( 1, b -> b.name( "r4" ).auditInfo( AuditInfo.create( now, now ) ) );
        testDataPersister.persist( testData );

        final PageRequest<DataRecord> request = PageRequest.create(
                b -> b.pageSize( 1 ).desc( Attribute.of( DataRecord_.auditInfo, AuditInfo_.modifiedAt ) )
                        .desc( DataRecord_.id ) );

        // DESC => NULLS FIRST (PostgreSQL default), then newest to oldest
        assertThat( loadAllNames( request ) ).containsExactly( "r3", "r4", "r2", "r1" );
    }

    @Test
    void shouldPageDescThroughNullValuesNullsFirstWithMixedOrders() {
        final var now = Instant.parse( "2026-01-01T00:00:00Z" );
        final TestData testData = TestData.create( td -> td.recordCount( 0 ) );
        testData.generateRecords( 1,
                b -> b.name( "r1" ).auditInfo( AuditInfo.create( now, now.minusSeconds( 172_800 ) ) ) );
        testData.generateRecords( 1,
                b -> b.name( "r2" ).auditInfo( AuditInfo.create( now, now.minusSeconds( 86_400 ) ) ) );
        testData.generateRecords( 1, b -> b.name( "r3" ).auditInfo( AuditInfo.create( now, null ) ) );
        testData.generateRecords( 1, b -> b.name( "r4" ).auditInfo( AuditInfo.create( now, now ) ) );
        testDataPersister.persist( testData );

        final PageRequest<DataRecord> request = PageRequest.create(
                b -> b.pageSize( 1 ).desc( Attribute.of( DataRecord_.auditInfo, AuditInfo_.modifiedAt ) )
                        .asc( DataRecord_.id ) );

        assertThat( loadAllNames( request ) ).containsExactly( "r3", "r4", "r2", "r1" );
    }

    @Test
    void shouldPageDescThroughNullValuesOfSecondaryAttribute() {
        final var now = Instant.parse( "2026-01-01T00:00:00Z" );
        final TestData testData = TestData.create( td -> td.recordCount( 0 ) );
        testData.generateRecords( 1, b -> b.name( "a" ).auditInfo( AuditInfo.create( now, null ) ) );
        testData.generateRecords( 1, b -> b.name( "a" ).auditInfo( AuditInfo.create( now, now ) ) );
        testData.generateRecords( 1, b -> b.name( "b" ).auditInfo( AuditInfo.create( now, null ) ) );
        testData.generateRecords( 1, b -> b.name( "b" ).auditInfo( AuditInfo.create( now, now ) ) );
        testDataPersister.persist( testData );

        final PageRequest<DataRecord> request = PageRequest.create( b -> b.pageSize( 1 ).asc( DataRecord_.name )
                .desc( Attribute.of( DataRecord_.auditInfo, AuditInfo_.modifiedAt ) ).asc( DataRecord_.id ) );

        // within each name: DESC => NULLS FIRST (PostgreSQL default)
        assertThat( loadAll( request, r -> r.getName() + ":" + (r.getAuditInfo().getModifiedAt() == null ? "null"
                                                                                                         : "set") ) ).containsExactly(
                "a:null", "a:set", "b:null", "b:set" );
    }

    private List<String> loadAllNames( final PageRequest<DataRecord> request ) {
        return loadAll( request, DataRecord::getName );
    }

    private List<String> loadAll( final PageRequest<DataRecord> request, final Function<DataRecord, String> label ) {
        var next = Optional.of( request );
        final List<String> names = new ArrayList<>();
        // guard against endless loops if the cursor never advances past the null value
        for ( int i = 0; next.isPresent() && i < 10; ++i ) {
            final var page = dataRecordRepository.loadPage( next.get() );
            if ( page.getContent().isEmpty() ) {
                break;
            }
            page.getContent().forEach( r -> names.add( label.apply( r ) ) );
            next = page.next();
        }
        return names;
    }

    @Test
    void shouldUseDefaultPageSize() {
        final PageRequest<DataRecord> request = PageRequest.create( b -> b.asc( DataRecord_.id ) );
        assertThat( request.pageSize() ).isEqualTo( PageRequest.DEFAULT_PAGE_SIZE );
    }

    @Test
    void shouldFilterResults() {
        defaultData();
        final PageRequest<DataRecord> request = PageRequest.create(
                b -> b.pageSize( 100 ).desc( Attribute.of( DataRecord_.auditInfo, AuditInfo_.createdAt ) )
                        .asc( DataRecord_.id ).filter( attribute( DataRecord_.name ).equalTo( "Alpha" ) ) );

        final var firstPage = dataRecordRepository.loadPage( request );

        assertThat( firstPage ).isNotNull();

        assertThat( firstPage.getContent() ).allMatch( e -> e.getName().equals( "Alpha" ) );
    }

    @Test
    void shouldFilterResultsWithInPredicate() {
        defaultData();
        final Filter nameIsAlphaOrBravo = Filter.create( b -> b.attribute( DataRecord_.name ).in( "Alpha", "Bravo" ) );
        final PageRequest<DataRecord> request = PageRequest.create(
                b -> b.pageSize( 100 ).desc( Attribute.of( DataRecord_.auditInfo, AuditInfo_.createdAt ) )
                        .asc( DataRecord_.id ).filter( nameIsAlphaOrBravo ) );

        final var firstPage = dataRecordRepository.loadPage( request );

        assertThat( firstPage ).isNotNull();

        assertThat( firstPage.getContent() ).allMatch(
                e -> e.getName().equals( "Alpha" ) || e.getName().equals( "Bravo" ) );
    }

    @Test
    void shouldFilterResultsWithLikeExpression() {
        defaultData( TestData.NAMES.length * 2 );
        final Filter nameLikeAlp = Filter.create( b -> b.attribute( DataRecord_.name ).like( "Alp%" ) );
        final PageRequest<DataRecord> request = PageRequest.create(
                b -> b.pageSize( 100 ).asc( DataRecord_.id ).filter( nameLikeAlp ) );

        final var firstPage = dataRecordRepository.loadPage( request );

        assertThat( firstPage ).isNotNull();

        assertThat( firstPage.getContent() ).allMatch( e -> e.getName().startsWith( "Alp" ) );
    }

    @Test
    void shouldFilterResultsWithLikeExpression2() {
        defaultData( TestData.NAMES.length * 2 );
        final Filter nameLike = Filter.create( b -> b.attribute( DataRecord_.name ).like( "%r%" ) );
        final PageRequest<DataRecord> request = PageRequest.create(
                b -> b.pageSize( 100 ).asc( DataRecord_.id ).filter( nameLike ) );

        final var firstPage = dataRecordRepository.loadPage( request );

        assertThat( firstPage ).isNotNull();

        assertThat( firstPage.getContent() ).allMatch( e -> e.getName().indexOf( 'r' ) > 0 );
    }

    @Test
    void shouldFilterResultsWithMultipleLikeExpressions() {
        defaultData( TestData.NAMES.length * 2 );
        final Filter nameLike = Filter.create( b -> b.attribute( DataRecord_.name ).like( "A%", "B%" ) );
        final PageRequest<DataRecord> request = PageRequest.create(
                b -> b.pageSize( 100 ).asc( DataRecord_.id ).filter( nameLike ) );

        final var firstPage = dataRecordRepository.loadPage( request );

        assertThat( firstPage ).isNotNull();

        assertThat( firstPage.getContent() ).allMatch(
                e -> e.getName().startsWith( "A" ) || e.getName().startsWith( "B" ) );
    }

    @Test
    void shouldFilterByGreaterAndLowerThan() {
        final var count = TestData.NAMES.length;
        defaultData( count );
        final var all = dataRecordRepository.loadPage( PageRequest.create(
                        r -> r.asc( Attribute.of( DataRecord_.auditInfo, AuditInfo_.createdAt ) ).pageSize( count ) ) )
                .content();

        final var createdAt = Attribute.of( DataRecord_.auditInfo, AuditInfo_.createdAt );
        final var firstCreatedAt = all.getFirst().getAuditInfo().getCreatedAt();
        final var lastCreatedAt = all.getLast().getAuditInfo().getCreatedAt();
        assertThat( dataRecordRepository.loadPage( PageRequest.create( r -> r.desc( DataRecord_.id )
                .filter( Filter.create( f -> f.attribute( createdAt ).greaterThan( firstCreatedAt ) ) ) ) ) ) //
                .hasSize( all.size() - 1 );
        assertThat( dataRecordRepository.loadPage( PageRequest.create( r -> r.desc( DataRecord_.id )
                .filter( Filter.create( f -> f.attribute( createdAt ).greaterThan( lastCreatedAt ) ) ) ) ) ) //
                .isEmpty();
        assertThat( dataRecordRepository.loadPage( PageRequest.create( r -> r.desc( DataRecord_.id )
                .filter( Filter.create( f -> f.attribute( createdAt ).lessThan( firstCreatedAt ) ) ) ) ) ) //
                .isEmpty();
        assertThat( dataRecordRepository.loadPage( PageRequest.create( r -> r.desc( DataRecord_.id )
                .filter( Filter.create( f -> f.attribute( createdAt ).lessThan( lastCreatedAt ) ) ) ) ) ) //
                .hasSize( all.size() - 1 );
    }

    @Test
    void shouldFilterAndFetchNextWithAndFilter() {
        defaultData();
        final var names = List.of( NAME_ALPHA, NAME_BRAVO, "Charlie", "Delta", "Echo" );
        final var status = List.of( Status.DRAFT, Status.ACTIVE );

        final var page1 = dataRecordRepository.loadPage( PageRequest.create(
                r -> r.asc( Attribute.of( DataRecord_.auditInfo, AuditInfo_.createdAt ) ).pageSize( 5 ).filter(
                        Filters.and( attribute( DataRecord_.name ).in( names ),
                                attribute( DataRecord_.status ).in( status ) ) ) ) );
        assertThat( page1 ).allMatch( r -> names.contains( r.getName() ) && status.contains( r.getStatus() ) );

        final var nextRequest = page1.next().orElseThrow();
        assertThat( nextRequest.filters() ).hasSize( 1 );

        final var page2 = dataRecordRepository.loadPage( nextRequest );
        assertThat( page2 ).hasSize( 5 )
                .allMatch( r -> names.contains( r.getName() ) && status.contains( r.getStatus() ) );
    }

    private Attribute label( final String key ) {
        return JpaMetamodelAttributeResolver.of( entityManager.getMetamodel(), DataRecord.class )
                .resolve( "labels." + key );
    }

    private List<DataRecord> loadAll( final QueryElement filter ) {
        return dataRecordRepository.loadPage(
                PageRequest.create( r -> r.asc( DataRecord_.id ).pageSize( 1000 ).filter( filter ) ) ).content();
    }

    private List<UUID> idsOf( final List<DataRecord> records ) {
        return records.stream().map( DataRecord::getId ).toList();
    }

    @Test
    void shouldFilterByMapEntry() {
        final var all = defaultData( 30 ).records();

        final var red = loadAll( Filter.create( f -> f.attribute( label( TestData.LABEL_COLOR ) ).equalTo( "red" ) ) );

        assertThat( idsOf( red ) ).doesNotHaveDuplicates()
                .containsExactlyInAnyOrderElementsOf( idsOf(
                        all.stream().filter( r -> "red".equals( r.getLabels().get( TestData.LABEL_COLOR ) ) ).toList() ) );
    }

    @Test
    void shouldFilterByEntriesOfSameMapWithOrWithoutDuplicates() {
        final var all = defaultData( 30 ).records();

        final var redOrLarge = loadAll( Filters.or(
                Filter.create( f -> f.attribute( label( TestData.LABEL_COLOR ) ).equalTo( "red" ) ),
                Filter.create( f -> f.attribute( label( TestData.LABEL_SIZE ) ).equalTo( "L" ) ) ) );

        assertThat( idsOf( redOrLarge ) ).doesNotHaveDuplicates()
                .containsExactlyInAnyOrderElementsOf( idsOf( all.stream()
                        .filter( r -> "red".equals( r.getLabels().get( TestData.LABEL_COLOR ) ) || "L".equals(
                                r.getLabels().get( TestData.LABEL_SIZE ) ) )
                        .toList() ) );
    }

    @Test
    void shouldNotMatchMissingMapEntryWithNegatedFilter() {
        final var all = defaultData( 30 ).records();

        final var notLarge = loadAll(
                Filter.create( f -> f.attribute( label( TestData.LABEL_SIZE ) ).notEqualTo( "L" ) ) );

        assertThat( idsOf( notLarge ) ).containsExactlyInAnyOrderElementsOf(
                idsOf( all.stream().filter( r -> "S".equals( r.getLabels().get( TestData.LABEL_SIZE ) ) ).toList() ) );
    }

    @Test
    void shouldRejectOrderingByMapEntry() {
        defaultData( 3 );
        final var request = PageRequest.<DataRecord>create(
                r -> r.asc( label( TestData.LABEL_COLOR ) ).asc( DataRecord_.id ) );

        assertThatThrownBy( () -> dataRecordRepository.loadPage( request ) ).rootCause()
                .isInstanceOf( IllegalArgumentException.class )
                .hasMessageContaining( "labels.color" );
    }

    @Test
    void shouldCountWhereFilterWithLikeExpressions() {
        defaultData( TestData.NAMES.length );
        final Filter nameLike = Filter.create( b -> b.attribute( DataRecord_.name ).like( "A%", "B%" ) );
        final PageRequest<DataRecord> request = PageRequest.create(
                b -> b.pageSize( 100 ).asc( DataRecord_.id ).filter( nameLike ) );

        final var count = dataRecordRepository.count( request );

        assertThat( count ).isEqualTo( 2 );
    }

    @Test
    void shouldAddCountInPageRequestWhenRequested() {
        // Given
        final TestData testData = defaultData( NAMES.length );
        final PageRequest<DataRecord> request = PageRequest.create(
                b -> b.pageSize( 5 ).enableTotalCount( true ).asc( DataRecord_.id ) );

        // When
        final var page = dataRecordRepository.loadPage( request );

        assertThat( page ).isNotNull();
        assertThat( page.getTotalCount() ).isPresent().get().isEqualTo( (long) NAMES.length );

        testDataPersister.persist( testData.generateRecords( 1 ) );
        final var secondPage = dataRecordRepository.loadPage( page.next().orElseThrow() );

        // THEN the totalCount should not be re-calculated
        assertThat( secondPage.getTotalCount() ).isPresent().get().isEqualTo( (long) NAMES.length );

        final var thirdPage = dataRecordRepository.loadPage(
                secondPage.next().orElseThrow().withEnableTotalCount( true ) );
        assertThat( thirdPage.getTotalCount() ).isPresent().get().isEqualTo( NAMES.length + 1L );
    }

    @Test
    void shouldReturnTotalCountWhenNoFilterPresent() {
        defaultData( 42 );
        final PageRequest<DataRecord> request = PageRequest.create(
                b -> b.pageSize( 5 ).desc( Attribute.of( DataRecord_.auditInfo, AuditInfo_.createdAt ) )
                        .asc( DataRecord_.id ) );

        final var count = dataRecordRepository.count( request );

        assertThat( count ).isEqualTo( 42L );
    }

    @Test
    void shouldReturnZeroCountWhenNoRecordsMatches() {
        defaultData( 42 );
        final PageRequest<DataRecord> request = PageRequest.create(
                b -> b.pageSize( 5 ).desc( Attribute.of( DataRecord_.auditInfo, AuditInfo_.createdAt ) )
                        .asc( DataRecord_.id )
                        .filter( attribute( DataRecord_.name ).equalTo( "name-does-not-exist" ) ) );

        final var count = dataRecordRepository.count( request );

        assertThat( count ).isZero();
    }

    private static class OnlyPublicFilterRule implements FilterRule {

        @Override
        public Predicate toPredicate( final QueryBuilder cqb ) {
            final var builder = cqb.cb();
            final var root = cqb.root();
            root.join( DataRecord_.SECURITY_CLASS, JoinType.LEFT );
            return builder.equal( root.get( DataRecord_.SECURITY_CLASS ).get( SecurityClass_.LEVEL ), 0 );
        }

        @Override
        public List<Attribute> attributes() {
            return List.of( Attribute.of( DataRecord_.securityClass, SecurityClass_.level ) );
        }
    }

    @Test
    void shouldReturnFilteredEntityCountWhenFilterPresent() {
        final List<DataRecord> all = defaultData( TestData.NAMES.length ).records();
        final long countPublicAccess = all.stream().filter( r -> r.getSecurityClass().getLevel() == 0 ).count();
        final PageRequest<DataRecord> request = PageRequest.create(
                b -> b.pageSize( 5 ).asc( DataRecord_.id ).filter( new OnlyPublicFilterRule() ) );

        final var page = dataRecordRepository.loadPage( request.withPageSize( 200 ) );
        final var count = dataRecordRepository.count( request );

        assertThat( page.size() ).isEqualTo( countPublicAccess );
        assertThat( count ).isEqualTo( countPublicAccess );
    }

    @Test
    void shouldFilterWithOrCondition() {
        final var data = defaultData( 100 );
        final long countPublicAccess = data.records().stream().filter( r -> r.getSecurityClass().getLevel() == 0 )
                .count();
        final var request = PageRequest.<DataRecord>create( b -> b.pageSize( 5 ).asc( DataRecord_.id ).filter(
                Filters.or( attribute( DataRecord_.securityClass, SecurityClass_.level ).equalTo( 0 ),
                        attribute( DataRecord_.integrityClass, SecurityClass_.level ).equalTo( 0 ) ) ) );

        final var page = dataRecordRepository.loadPage( request.withPageSize( 200 ) );

        assertThat( page ).hasSize( (int) countPublicAccess );
    }

    @Test
    void shouldFilterByEnumAttribute() {
        final List<DataRecord> all = defaultData( 99 ).records();
        final int countDraft = (int) all.stream().filter( r -> r.getStatus() == Status.DRAFT ).count();
        final int countActive = (int) all.stream().filter( r -> r.getStatus() == Status.ACTIVE ).count();

        final var page = dataRecordRepository.loadPage( PageRequest.create( b -> b.pageSize( 99 ).asc( DataRecord_.id )
                .filter( attribute( DataRecord_.status ).equalTo( Status.DRAFT ) ) ) );

        assertThat( page ).hasSize( countDraft );

        final var page2 = dataRecordRepository.loadPage( PageRequest.create( b -> b.pageSize( 99 ).asc( DataRecord_.id )
                .filter( attribute( DataRecord_.status ).in( Status.DRAFT, Status.ACTIVE ) ) ) );

        assertThat( page2 ).hasSize( countDraft + countActive );
    }

    @Test
    void shouldNotIgnoreCaseInEqualFilter() {
        defaultData( TestData.NAMES.length );

        assertThat( dataRecordRepository.loadPage( PageRequest.create(
                r -> r.filter( attribute( DataRecord_.name ).equalTo( NAME_ALPHA.toUpperCase() ) )
                        .asc( DataRecord_.id ) ) ) ) //
                .isEmpty();
        assertThat( dataRecordRepository.loadPage( PageRequest.create(
                r -> r.filter( attribute( DataRecord_.name ).equalTo( "alPHa" ) ).asc( DataRecord_.id ) ) ) ) //
                .isEmpty();
        assertThat( dataRecordRepository.loadPage( PageRequest.create(
                r -> r.filter( attribute( DataRecord_.name ).in( "alPHa", "BRAVO" ) ).asc( DataRecord_.id ) ) ) ) //
                .isEmpty();
    }

    @Test
    void shouldIgnoreCaseInEqualFilter() {
        defaultData( TestData.NAMES.length );

        // equal
        assertThat( dataRecordRepository.loadPage( PageRequest.create(
                r -> r.filter( Filters.ignoreCase( DataRecord_.name ).equalTo( NAME_ALPHA.toUpperCase() ) )
                        .asc( DataRecord_.id ) ) ) ) //
                .hasSize( 1 ).first().extracting( DataRecord::getName ).isEqualTo( NAME_ALPHA );

        assertThat( dataRecordRepository.loadPage( PageRequest.create(
                r -> r.filter( Filters.ignoreCase( DataRecord_.name ).equalTo( "alPHa" ) )
                        .asc( DataRecord_.id ) ) ) ) //
                .hasSize( 1 ).first().extracting( DataRecord::getName ).isEqualTo( NAME_ALPHA );
    }

    @Test
    void shouldIgnoreCaseInWithInFilter() {
        defaultData( TestData.NAMES.length );

        // in operation
        assertThat( dataRecordRepository.loadPage( PageRequest.create(
                r -> r.filter( Filters.ignoreCase( DataRecord_.name ).in( "alPHa", NAME_BRAVO.toUpperCase() ) )
                        .asc( DataRecord_.id ) ) ) ) //
                .hasSize( 2 ).first().extracting( DataRecord::getName ).isIn( NAME_ALPHA, NAME_BRAVO );
    }

    @Test
    void shouldIgnoreCaseWithLikeFilter() {
        defaultData( TestData.NAMES.length );

        // Like operation
        assertThat( dataRecordRepository.loadPage( PageRequest.create( //
                r -> r.filter( Filters.ignoreCase( DataRecord_.name ).like( "ALPH%" ) ) //
                        .asc( DataRecord_.id ) ) ) ) //
                .hasSize( 1 ).first().extracting( DataRecord::getName ).isEqualTo( NAME_ALPHA );

        // like-in operation
        assertThat( dataRecordRepository.loadPage( PageRequest.create(
                r -> r.filter( Filters.ignoreCase( DataRecord_.name ).like( "ALPH%", "BRA%" ) )
                        .asc( DataRecord_.id ) ) ) )  //
                .hasSize( 2 ).first().extracting( DataRecord::getName ).isIn( NAME_ALPHA, NAME_BRAVO );
    }

    @Test
    void shouldFilterWithGreaterAndLessThan() {
        defaultData( TestData.NAMES.length );

        final var all = dataRecordRepository.findAllOrderedByAuditInfoCreatedAtAsc();

        final var createdAt = Attribute.of( DataRecord_.auditInfo, AuditInfo_.createdAt );
        final var firstCreatedAt = all.getFirst().getAuditInfo().getCreatedAt();
        final var lastCreatedAt = all.getLast().getAuditInfo().getCreatedAt();

        assertThat( dataRecordRepository.loadPage( PageRequest.create( r -> r.desc( DataRecord_.id )
                .filter( Filters.attribute( createdAt ).greaterThan( firstCreatedAt ) ) ) ) ) //
                .hasSize( all.size() - 1 );
        assertThat( dataRecordRepository.loadPage( PageRequest.create( r -> r.desc( DataRecord_.id )
                .filter( Filters.attribute( createdAt ).greaterThan( lastCreatedAt ) ) ) ) ) //
                .isEmpty();
        assertThat( dataRecordRepository.loadPage( PageRequest.create( r -> r.desc( DataRecord_.id )
                .filter( Filters.attribute( createdAt ).greaterThanOrEqualTo( lastCreatedAt ) ) ) ) ) //
                .hasSize( 1 );
        assertThat( dataRecordRepository.loadPage( PageRequest.create( r -> r.desc( DataRecord_.id )
                .filter( Filters.attribute( createdAt ).lessThanOrEqualTo( firstCreatedAt ) ) ) ) ) //
                .hasSize( 1 );
    }

    @Test
    void shouldFilterByEntryInManyToOneRelationship() {
        final List<DataRecord> all = defaultData( 99 ).records();
        final int countPublic = (int) all.stream().filter( r -> r.getSecurityClass().getLevel() == 0 ).count();
        final int countStandard = (int) all.stream().filter( r -> r.getSecurityClass().getLevel() == 1 ).count();

        final var page = dataRecordRepository.loadPage( PageRequest.create( b -> b.pageSize( 99 ).asc( DataRecord_.id )
                .filter( attribute( DataRecord_.securityClass ).equalTo(
                        securityClassRepository.findByName( "public" ) ) ) ) );

        assertThat( page ).hasSize( countPublic );

        final var page2 = dataRecordRepository.loadPage( PageRequest.create( b -> b.pageSize( 99 ).asc( DataRecord_.id )
                .filter( attribute( DataRecord_.securityClass ).in( securityClassRepository.findByName( "public" ),
                        securityClassRepository.findByName( "standard" ) ) ) ) );

        assertThat( page2 ).hasSize( countPublic + countStandard );
    }

    @Test
    void shouldFilterByAttributeOfEntryInManyToOneRelationship() {
        final List<DataRecord> all = defaultData( 99 ).records();
        final int countPublic = (int) all.stream().filter( r -> r.getSecurityClass().getLevel() == 0 ).count();
        final int countStandard = (int) all.stream().filter( r -> r.getSecurityClass().getLevel() == 1 ).count();

        final var attributeSecurityClassLevel = Attribute.of( DataRecord_.securityClass, SecurityClass_.level );
        final var page = dataRecordRepository.loadPage( PageRequest.create( b -> b.pageSize( 99 ).asc( DataRecord_.id )
                .filter( attribute( attributeSecurityClassLevel ).equalTo( 0 ) ) ) );

        assertThat( page ).hasSize( countPublic );

        final var page2 = dataRecordRepository.loadPage( PageRequest.create( b -> b.pageSize( 99 ).asc( DataRecord_.id )
                .filter( attribute( attributeSecurityClassLevel ).in( 0, 1 ) ) ) );

        assertThat( page2 ).hasSize( countPublic + countStandard );
    }

    @Test
    void shouldFilterByAttributeOfEntryInManyToManyRelationship() {
        final List<DataRecord> all = defaultData( 99 ).records();
        final var redTag = tagRepository.findByName( "red" );
        final var greenTag = tagRepository.findByName( "green" );
        final int redOrGreenCount = (int) all.stream()
                .filter( r -> r.getTags().contains( greenTag ) || r.getTags().contains( redTag ) ).count();

        final var page = dataRecordRepository.loadPage( PageRequest.create( b -> b.pageSize( 99 ).asc( DataRecord_.id )
                .filter( attribute( DataRecord_.tags, Tag_.name ).in( "green", "red" ) ) ) );

        assertThat( page ).hasSize( redOrGreenCount );
    }

    @Test
    void shouldFilterRecordsWithoutTagForNotEqualToOnCollection() {
        final List<DataRecord> all = defaultData( 30 ).records();
        final var redTag = tagRepository.findByName( TAG_RED );
        final var expected = all.stream()
                .filter( r -> !r.getTags().contains( redTag ) )
                .map( DataRecord::getId )
                .toList();
        assertThat( all ).anySatisfy( r -> assertThat( r.getTags() ).isEmpty() )
                .anySatisfy( r -> assertThat( r.getTags() ).contains( redTag ).hasSizeGreaterThan( 1 ) );

        final var page = dataRecordRepository.loadPage( PageRequest.create( b -> b.pageSize( 99 ).asc( DataRecord_.id )
                .filter( attribute( DataRecord_.tags, Tag_.name ).notEqualTo( TAG_RED ) )
                .enableTotalCount( true ) ) );

        assertThat( page.content() ).map( DataRecord::getId ).containsExactlyInAnyOrderElementsOf( expected );
        assertThat( page.getTotalCount() ).contains( (long) expected.size() );
    }

    @Test
    void shouldFilterRecordsWithoutAnyOfTheTagsForNotInOnCollection() {
        final List<DataRecord> all = defaultData( 30 ).records();
        final var tags = List.of( tagRepository.findByName( TAG_RED ), tagRepository.findByName( TAG_BLUE ) );
        final var expected = all.stream()
                .filter( r -> r.getTags().stream().noneMatch( tags::contains ) )
                .map( DataRecord::getId )
                .toList();

        final var page = dataRecordRepository.loadPage( PageRequest.create( b -> b.pageSize( 99 ).asc( DataRecord_.id )
                .filter( attribute( DataRecord_.tags, Tag_.name ).notIn( TAG_RED, TAG_BLUE ) ) ) );

        assertThat( page.content() ).map( DataRecord::getId ).containsExactlyInAnyOrderElementsOf( expected );
    }

    @Test
    void shouldFilterRecordsWithoutMatchingTagForNotLikeOnCollection() {
        final List<DataRecord> all = defaultData( 30 ).records();
        final var expected = all.stream()
                .filter( r -> r.getTags().stream().noneMatch( t -> t.getName().startsWith( "b" ) ) )
                .map( DataRecord::getId )
                .toList();

        final var page = dataRecordRepository.loadPage( PageRequest.create( b -> b.pageSize( 99 ).asc( DataRecord_.id )
                .filter( attribute( DataRecord_.tags, Tag_.name ).notLike( "b%" ) ) ) );

        assertThat( page.content() ).map( DataRecord::getId ).containsExactlyInAnyOrderElementsOf( expected );
    }

    @Test
    void shouldFilterRecordsWithoutTagOnAllPagesWithResolvedAttribute() {
        final List<DataRecord> all = defaultData( 30 ).records();
        final var redTag = tagRepository.findByName( TAG_RED );
        final var expected = all.stream()
                .filter( r -> !r.getTags().contains( redTag ) )
                .map( DataRecord::getId )
                .toList();
        final var tagName = Attribute.of( DataRecord_.tags, Tag_.name );

        final var loaded = new ArrayList<UUID>();
        var request = PageRequest.<DataRecord>create( b -> b.pageSize( 5 ).asc( DataRecord_.id )
                .filter( attribute( tagName ).notEqualTo( TAG_RED ) ) );
        while ( request != null ) {
            final var page = dataRecordRepository.loadPage( request );
            page.forEach( r -> loaded.add( r.getId() ) );
            request = page.next().orElse( null );
        }

        assertThat( loaded ).doesNotHaveDuplicates().containsExactlyInAnyOrderElementsOf( expected );
    }

    @RequiredArgsConstructor
    @Builder
    private static class AclCheckFilterRule implements FilterRule {

        private final String subject;
        private final AccessEntry.Action action;

        @Override
        public Predicate toPredicate( final QueryBuilder cqb ) {
            final var builder = cqb.cb();
            final var root = cqb.root();
            root.join( DataRecord_.SECURITY_CLASS, JoinType.LEFT );

            final var subquery = cqb.query().subquery( Long.class );
            final var ae = subquery.from( AccessEntry.class );
            subquery.select( builder.max( ae.get( AccessEntry_.SECURITY_CLASS ).get( SecurityClass_.LEVEL ) ) )
                    .where( builder.equal( ae.get( AccessEntry_.SUBJECT ), subject ),
                            builder.equal( ae.get( AccessEntry_.ACTION ), action ) );
            return builder.equal( root.get( DataRecord_.SECURITY_CLASS ).get( SecurityClass_.LEVEL ), subquery );
        }

    }

    @Test
    void shouldUseMoreComplicateFilterRulesForAclChecks() {
        defaultData();
        final PageRequest<DataRecord> request = PageRequest.create(
                b -> b.pageSize( 100 ).desc( Attribute.of( DataRecord_.auditInfo, AuditInfo_.createdAt ) )
                        .asc( DataRecord_.id ).filter( new AclCheckFilterRule( SUBJECT_READ_STANDARD, READ ) ) );

        final var firstPage = dataRecordRepository.loadPage( request );

        assertThat( firstPage ).isNotNull();
        assertThat( firstPage.getContent() ).allMatch( e -> e.getSecurityClass().getLevel() <= 1 );

        final PageRequest<DataRecord> request2 = PageRequest.create(
                b -> b.pageSize( 100 ).desc( Attribute.of( DataRecord_.auditInfo, AuditInfo_.createdAt ) )
                        .asc( DataRecord_.id ).filter( new AclCheckFilterRule( "does not exist", READ ) ) );

        final var shouldBeEmpty = dataRecordRepository.loadPage( request2 );
        assertThat( shouldBeEmpty ).isNotNull();
        assertThat( shouldBeEmpty.getContent() ).isEmpty();
        assertThat( dataRecordRepository.count( request2 ) ).isZero();
    }

    @Test
    void shouldFilterByNotExists() {
        defaultData( NAMES.length * 2 );
        final var allWithoutTag = dataRecordRepository.findAll().stream().filter( r -> r.getTags().isEmpty() ).toList();

        final var page = dataRecordRepository.loadPage( PageRequest.create( b -> b.pageSize( 99 ).asc( DataRecord_.id )
                .filter( Rules.withParameter( "do-it", "true" ).where( DataRecord_.tags )
                        .withParameter( "yet-another", List.of( "parameter" ) ).isEmpty() ) ) );

        assertThat( page ).containsExactlyInAnyOrderElementsOf( allWithoutTag );
    }

    @Test
    void shouldFilterByExists() {
        defaultData( NAMES.length * 2 );
        final var allWithTag = dataRecordRepository.findAll().stream().filter( r -> !r.getTags().isEmpty() ).toList();

        final var page = dataRecordRepository.loadPage( PageRequest.create(
                b -> b.pageSize( 99 ).asc( DataRecord_.id ).filter( Rules.where( DataRecord_.tags ).isNotEmpty() ) ) );

        assertThat( page ).containsExactlyInAnyOrderElementsOf( allWithTag );
    }

    @Test
    void shouldCombineFilterByOrCondition() {
        final var all = defaultData( 99 ).records();
        final int expectedSize = (int) all.stream()
                .filter( r -> r.getName().equals( NAME_ALPHA ) || r.getName().equals( NAME_BRAVO ) ).count();
        final var nameIsAlpha = attribute( DataRecord_.name ).equalTo( NAME_ALPHA );
        final var nameIsBravo = attribute( DataRecord_.name ).equalTo( NAME_BRAVO );
        final var request = PageRequest.<DataRecord>create(
                r -> r.desc( DataRecord_.id ).filter( Filters.or( nameIsAlpha, nameIsBravo ) ) );

        final var result = dataRecordRepository.loadPage( request );

        assertThat( result ).hasSize( expectedSize )
                .allSatisfy( r -> assertThat( r ).extracting( DataRecord::getName ).isIn( NAME_ALPHA, NAME_BRAVO ) );
    }


    @Test
    void shouldCombineAndWithOrFilter() {
        final var all = defaultData( 99 ).records();
        final Tag red = tagRepository.findByName( "red" );
        final Tag green = tagRepository.findByName( "green" );
        final int expectedSize = (int) all.stream()
                .filter( r -> (r.getName().equals( NAME_ALPHA ) && r.getTags().contains( red )) //
                        || (r.getName().equals( NAME_BRAVO ) && r.getTags().contains( green )) ).count();
        final var redAlpha = Filters.and( attribute( DataRecord_.name ).equalTo( NAME_ALPHA ),
                attribute( DataRecord_.tags, Tag_.name ).equalTo( red.getName() ) );
        final var greenBravo = Filters.and( attribute( DataRecord_.name ).equalTo( NAME_BRAVO ),
                attribute( DataRecord_.tags, Tag_.name ).equalTo( green.getName() ) );
        final var request = PageRequest.<DataRecord>create(
                r -> r.desc( DataRecord_.id ).filter( Filters.or( redAlpha, greenBravo ) ) );

        final var result = dataRecordRepository.loadPage( request );

        assertThat( result ).hasSize( expectedSize ).allSatisfy( r -> {
            if ( r.getName().equals( NAME_ALPHA ) ) {
                assertThat( r.getTags() ).contains( red );
            } else if ( r.getName().equals( NAME_BRAVO ) ) {
                assertThat( r.getTags() ).contains( green );
            } else {
                throw new AssertionError( "Unexpected name: " + r.getName() );
            }
        } );
    }

    @Test
    void shouldReverseDirectionOfCursors() {
        defaultData( 10 );
        final PageRequest<DataRecord> request = PageRequest.create(
                b -> b.pageSize( 5 ).asc( DataRecord_.name ).asc( DataRecord_.id ) );

        final var allRecords = dataRecordRepository.loadPage( request.withPageSize( 10 ) );
        final var firstPage = dataRecordRepository.loadPage( request );
        final var secondPage = dataRecordRepository.loadPage( firstPage.next().orElseThrow() );
        final var reversedFirstPage = dataRecordRepository.loadPage( secondPage.self().toReversed() );
        logNames( "First", firstPage );
        logNames( "Second", secondPage );
        logNames( "First/reversed", reversedFirstPage );
        logNames( "All", allRecords );

        assertThat( firstPage ).isNotNull();
        assertThat( firstPage.getContent() ).hasSize( 5 );
        assertThat( secondPage ).isNotNull();
        assertThat( secondPage.getContent() ).hasSize( 5 );

        assertThat( reversedFirstPage ).isNotNull().containsExactlyElementsOf( firstPage );
        assertThat( reversedFirstPage.next() ).isNotPresent();
    }

    @Test
    void shouldReverseDirectionOfCursorsWithNullValues() {
        final var now = Instant.parse( "2026-01-01T00:00:00Z" );
        final TestData testData = TestData.create( td -> td.recordCount( 0 ) );
        final int recordCount = 9;
        for ( int i = 1; i <= recordCount / 3; ++i ) {
            final int n = i;
            testData.generateRecords( 1,
                    b -> b.name( "v" + n ).auditInfo( AuditInfo.create( now, now.plusSeconds( n ) ) ) );
            testData.generateRecords( 1, b -> b.name( "n" + n ).auditInfo( AuditInfo.create( now, null ) ) );
            testData.generateRecords( 1, b -> b.name( "n" + n ).auditInfo( AuditInfo.create( null, null ) ) );
        }
        testDataPersister.persist( testData );

        for ( int pageSize = 1; pageSize <= 4; ++pageSize ) {
            final int size = pageSize;
            assertReversedPagesMatchPreviousPages( PageRequest.create(
                    b -> b.pageSize( size ).asc( Attribute.of( DataRecord_.auditInfo, AuditInfo_.modifiedAt ) )
                            .asc( DataRecord_.id ) ), recordCount );
            assertReversedPagesMatchPreviousPages( PageRequest.create(
                    b -> b.pageSize( size ).desc( Attribute.of( DataRecord_.auditInfo, AuditInfo_.modifiedAt ) )
                            .asc( DataRecord_.id ) ), recordCount );
            // nulls within a secondary attribute (createdAt is the same for all records)
            assertReversedPagesMatchPreviousPages( PageRequest.create(
                    b -> b.pageSize( size ).desc( Attribute.of( DataRecord_.auditInfo, AuditInfo_.createdAt ) )
                            .desc( Attribute.of( DataRecord_.auditInfo, AuditInfo_.modifiedAt ) )
                            .desc( DataRecord_.id ) ), recordCount );
        }
    }

    private void assertReversedPagesMatchPreviousPages( final PageRequest<DataRecord> request, final int recordCount ) {
        final List<Page<DataRecord>> pages = new ArrayList<>();
        final int expectedPageCount = (int) Math.ceil( (double) recordCount / request.pageSize() );
        for ( var next = Optional.of( request ); next.isPresent() && pages.size() < expectedPageCount; ) {
            final var page = dataRecordRepository.loadPage( next.get() );
            pages.add( page );
            next = page.next();
        }
        assertThat( pages.stream().mapToInt( Page::size ).sum() ).as( "all records forward with %s", request )
                .isEqualTo( recordCount );

        for ( int i = 1; i < pages.size(); ++i ) {
            final var reversed = dataRecordRepository.loadPage( pages.get( i ).self().toReversed() );
            assertThat( reversed.getContent() ).as( "page #%s reversed with %s", i, request )
                    .containsExactlyElementsOf( pages.get( i - 1 ).getContent() );
        }
    }

    @Test
    void shouldMixRulesWithFilters() {
        final var data = testDataPersister.persist( td -> td.recordCount( 10 ).recordNames( NAME_ALPHA, NAME_BRAVO ) )
                .records();
        final var recordsWithSecClass0 = data.stream()
                .filter( r -> r.getSecurityClass().getLevel() == 0 && r.getName().startsWith( "A" ) ).toList();

        final PageRequest<DataRecord> request = PageRequest.create(
                b -> b.pageSize( 5 ).asc( DataRecord_.name ).asc( DataRecord_.id ).filter(
                        Filters.and( Filters.attribute( DataRecord_.name ).like( "A%" ),
                                new OnlyPublicFilterRule() ) ) );
        final var page = dataRecordRepository.loadPage( request );
        assertThat( page ).hasSize( recordsWithSecClass0.size() )
                .allSatisfy( r -> assertThat( r.getName() ).startsWith( "A" ) )
                .allSatisfy( r -> assertThat( r.getSecurityClass().getLevel() ).isZero() );
    }

    @Test
    void shouldFilterDataRecordsWithNoTags() {
        final var recordCount = 1000;
        final TestData data = testDataPersister.persist(
                td -> td.recordCount( recordCount ).tagNames( TestData.TAG_RED, TestData.TAG_BLUE ) );
        final var redTag = tagRepository.findByName( TestData.TAG_RED );
        final var recordsWithoutRedTag = new LinkedList<DataRecord>();
        final var recordsWithoutAnyTag = new LinkedList<DataRecord>();
        final var recordsWithRedTag = new LinkedList<DataRecord>();
        final var alphaBravoRecordsWithoutRedTag = new LinkedList<DataRecord>();

        data.records().forEach( r -> {
            if ( r.getTags().isEmpty() ) {
                recordsWithoutAnyTag.add( r );
            }
            if ( r.getTags().contains( redTag ) ) {
                recordsWithRedTag.add( r );
            } else {
                recordsWithoutRedTag.add( r );
                if ( List.of( NAME_ALPHA, NAME_BRAVO ).contains( r.getName() ) ) {
                    alphaBravoRecordsWithoutRedTag.add( r );
                }
            }
        } );
        assertThat( recordsWithoutAnyTag ).isNotEmpty();
        assertThat( recordsWithoutRedTag ).isNotEmpty();
        assertThat( recordsWithRedTag ).isNotEmpty();

        final var request = PageRequest.<DataRecord>create(
                b -> b.pageSize( recordCount ).asc( DataRecord_.name ).asc( DataRecord_.id )
                        .filter( NoTagFilterRule.of( List.of( TAG_RED ) ) ).enableTotalCount( true ) );
        final var page = dataRecordRepository.loadPage( request );

        final long expectedSize1 = recordsWithoutRedTag.size();
        assertThat( page ).hasSize( recordsWithoutRedTag.size() ).allSatisfy( r -> {
            assertThat( redTag ).isNotIn( r.getTags() );
            assertThat( r.getName() ).isNotEqualTo( TAG_RED );
        } );
        assertThat( page.getTotalCount() ).isPresent().get().isEqualTo( expectedSize1 );

        final var requestForNoTags = PageRequest.<DataRecord>create(
                b -> b.pageSize( recordCount ).asc( DataRecord_.name ).asc( DataRecord_.id )
                        .filter( NoTagFilterRule.of( List.of() ) ).enableTotalCount( true ) );
        final var page2 = dataRecordRepository.loadPage( requestForNoTags );

        final long expectedSize2 = recordsWithoutAnyTag.size();
        assertThat( page2 ).hasSize( recordsWithoutAnyTag.size() );
        assertThat( page2.getTotalCount() ).isPresent().get().isEqualTo( expectedSize2 );

        // now we mix filters with rules
        final var request3 = PageRequest.<DataRecord>create(
                b -> b.pageSize( recordCount ).asc( DataRecord_.name ).asc( DataRecord_.id ).filter(
                                Filters.and( NoTagFilterRule.of( List.of( TAG_RED ) ),
                                        Filters.attribute( DataRecord_.name ).in( NAME_ALPHA, NAME_BRAVO ) ) )
                        .enableTotalCount( true ) );
        final var page3 = dataRecordRepository.loadPage( request3 );
        assertThat( page3 ).hasSize( alphaBravoRecordsWithoutRedTag.size() )
                .allSatisfy( r -> assertThat( redTag ).isNotIn( r.getTags() ) )
                .allSatisfy( r -> assertThat( r.getName() ).isIn( NAME_ALPHA, NAME_BRAVO ) );
        final long expectedSize3 = alphaBravoRecordsWithoutRedTag.size();
        assertThat( page3.getTotalCount() ).isPresent().get().isEqualTo( expectedSize3 );
    }

    private static void logNames( final String message, final Page<DataRecord> allRecords ) {
        if ( log.isDebugEnabled() ) {
            log.debug( message + ": {}", allRecords.content().stream().map( DataRecord::getName ).toList() );
        }
    }

    @Test
    void shouldFilterAllResults() {
        defaultData();
        final var all = dataRecordRepository.findAll();

        final var result1 = dataRecordRepository.loadPage( PageRequest.create(
                b -> b.pageSize( 10 ).asc( DataRecord_.id ).filter( Filters.filterAll() ).enableTotalCount( true ) ) );
        assertThat( result1.getContent() ).isEmpty();
        assertThat( result1.getTotalCount() ).isPresent().get().isEqualTo( 0L );

        final var result2 = dataRecordRepository.loadPage( PageRequest.create(
                b -> b.pageSize( 10 ).asc( DataRecord_.id ).filter( Filter.create( FilterBuilder::always ) )
                        .enableTotalCount( true ) ) );
        assertThat( result2.getContent() ).isEmpty();
        assertThat( result2.getTotalCount() ).isPresent().get().isEqualTo( 0L );

        final var result3 = dataRecordRepository.loadPage( PageRequest.create(
                b -> b.pageSize( 10 ).asc( DataRecord_.id ).filter( Filter.create( f -> f.always().values( true ) ) )
                        .enableTotalCount( true ) ) );
        assertThat( result3.getContent() ).isNotEmpty();
        assertThat( result3.getTotalCount() ).isPresent().get().isEqualTo( (long) all.size() );
    }

    // -- exists filter --

    private static QueryElement tagName( final String name ) {
        return attribute( Tag_.name ).equalTo( name );
    }

    private static long countWithTags( final List<DataRecord> records, final String... names ) {
        return records.stream()
                .filter( r -> r.getTags()
                        .stream()
                        .map( Tag::getName )
                        .toList()
                        .containsAll( List.of( names ) ) )
                .count();
    }

    private List<DataRecord> loadAllPages( final QueryElement filter ) {
        final var all = new ArrayList<DataRecord>();
        Optional<PageRequest<DataRecord>> request = Optional.of(
                PageRequest.create( b -> b.pageSize( 7 ).asc( DataRecord_.id ).filter( filter ) ) );
        while ( request.isPresent() ) {
            final var page = dataRecordRepository.loadPage( request.get() );
            all.addAll( page.getContent() );
            request = page.next();
        }
        return all;
    }

    @Test
    void shouldFilterByExistingElementOfCollectionWithoutDuplicates() {
        final var data = defaultData( 50 ).records();

        final var result = loadAllPages( Filters.exists( DataRecord_.TAGS, Tag.class,
                Filters.or( tagName( TAG_RED ), tagName( TestData.TAG_BLUE ) ) ) );

        final long expected = data.stream()
                .filter( r -> r.getTags()
                        .stream()
                        .anyMatch( t -> t.getName().equals( TAG_RED ) || t.getName().equals( TestData.TAG_BLUE ) ) )
                .count();
        assertThat( expected ).isPositive();
        assertThat( result ).map( DataRecord::getId )
                .hasSize( (int) expected )
                .doesNotHaveDuplicates();
    }

    @Test
    void shouldApplyAllConditionsOfExistsFilterToTheSameElement() {
        final var data = defaultData( 50 ).records();
        final var pair = data.stream()
                .filter( r -> r.getTags().size() == 2 )
                .findFirst()
                .orElseThrow()
                .getTags()
                .stream()
                .map( Tag::getName )
                .toList();
        final var first = pair.get( 0 );
        final var second = pair.get( 1 );

        final var sameElement = loadAllPages( Filters.exists( DataRecord_.TAGS, Tag.class,
                Filters.and( tagName( first ), tagName( second ) ) ) );
        final var twoElements = loadAllPages(
                Filters.and( Filters.exists( DataRecord_.TAGS, Tag.class, tagName( first ) ),
                        Filters.exists( DataRecord_.TAGS, Tag.class, tagName( second ) ) ) );

        assertThat( sameElement ).isEmpty();
        assertThat( twoElements ).hasSize( (int) countWithTags( data, first, second ) )
                .isNotEmpty();
    }

    @Test
    void shouldFilterByMissingElementOfCollection() {
        final var data = defaultData( 50 ).records();

        final var withoutRed = loadAllPages( Filters.notExists( DataRecord_.TAGS, Tag.class, tagName( TAG_RED ) ) );
        final var withoutTags = loadAllPages( Filters.notExists( DataRecord_.TAGS, Tag.class, Filters.and() ) );

        assertThat( withoutRed ).hasSize( (int) (data.size() - countWithTags( data, TAG_RED )) );
        assertThat( withoutTags ).hasSize( (int) data.stream()
                .filter( r -> r.getTags().isEmpty() )
                .count() );
    }

    @Test
    void shouldCountWithExistsFilterAndFilterRuleOfFunction() {
        final var data = defaultData( 50 ).records();
        final var request = PageRequest.<DataRecord>create( b -> b.pageSize( 5 ).asc( DataRecord_.id )
                .filter( Filters.exists( DataRecord_.TAGS, Tag.class,
                        FilterRule.of( qb -> qb.cb().equal( qb.root().get( Tag_.NAME ), TAG_RED ) ) ) ) );

        assertThat( dataRecordRepository.count( request ) ).isEqualTo( countWithTags( data, TAG_RED ) );
    }

    @Test
    void shouldFilterWithAnyMatchAndNoneMatchRules() {
        final var data = defaultData( 50 ).records();

        final var anyRed = loadAllPages( Rules.where( DataRecord_.tags ).anyMatch( tagName( TAG_RED ) ) );
        final var noneRed = loadAllPages( Rules.where( DataRecord_.tags ).noneMatch( tagName( TAG_RED ) ) );

        assertThat( anyRed ).hasSize( (int) countWithTags( data, TAG_RED ) );
        assertThat( noneRed ).hasSize( data.size() - anyRed.size() );
    }

    @Test
    void shouldFilterByElementOfCollectionReachedThroughToOneAssociation() {
        final var data = defaultData( 30 );
        final var levels = data.accessEntries()
                .stream()
                .filter( ae -> ae.getSubject().equals( TestData.SUBJECT_READ_STANDARD ) )
                .map( ae -> ae.getSecurityClass().getLevel() )
                .toList();

        final var result = loadAllPages( Filters.exists( "securityClass.accessEntries", AccessEntry.class,
                attribute( AccessEntry_.subject ).equalTo( TestData.SUBJECT_READ_STANDARD ) ) );

        final long expected = data.records()
                .stream()
                .filter( r -> levels.contains( r.getSecurityClass().getLevel() ) )
                .count();
        assertThat( expected ).isPositive();
        assertThat( result ).map( DataRecord::getId )
                .hasSize( (int) expected )
                .doesNotHaveDuplicates();
    }

    @Test
    void shouldApplyRuleWithOwnSubqueryWithinSubquery() {
        defaultData( NAMES.length * 2 );
        final var allWithoutTag = dataRecordRepository.findAll()
                .stream()
                .filter( r -> r.getTags().isEmpty() )
                .toList();
        final var isEmpty = Rules.where( DataRecord_.tags ).isEmpty();
        // EXISTS ( select 1 from DataRecord d where d = root and <tags of d are empty> )
        final var nested = FilterRule.of( qb -> {
            final var subquery = qb.subquery( Long.class );
            final var subRoot = subquery.from( DataRecord.class );
            final var subPredicate = isEmpty.toPredicate( qb.forSubquery( subquery, subRoot ) );
            subquery.select( qb.cb().literal( 1L ) ).where( qb.cb().equal( subRoot, qb.root() ), subPredicate );
            return qb.cb().exists( subquery );
        } );

        assertThat( loadAllPages( nested ) ).containsExactlyInAnyOrderElementsOf( allWithoutTag );
    }

    @Test
    void shouldFilterWithEscapedLikePattern() {
        defaultData( NAMES.length );
        final var plain = loadAllPages( Filter.create( b -> b.attribute( DataRecord_.name ).like( "Alp%" ) ) );

        final var escaped = loadAllPages( Filter.create( b -> b.attribute( Attribute.of( DataRecord_.name ) )
                .type( FilterType.LIKE_ESCAPED )
                .values( List.of( "Alp%" ) ) ) );
        final var literalPercent = loadAllPages( Filter.create( b -> b.attribute( Attribute.of( DataRecord_.name ) )
                .type( FilterType.LIKE_ESCAPED )
                .values( List.of( "Alp\\%" ) ) ) );

        assertThat( plain ).isNotEmpty();
        assertThat( escaped ).containsExactlyInAnyOrderElementsOf( plain );
        assertThat( literalPercent ).isEmpty();
    }

    @Test
    void shouldApplyNegatedFilterOnCollectionPathWithinExistsSubquery() {
        final var data = defaultData( 30 );
        final var levelsWithStandard = data.accessEntries()
                .stream()
                .filter( ae -> ae.getSubject().equals( TestData.SUBJECT_READ_STANDARD ) )
                .map( ae -> ae.getSecurityClass().getLevel() )
                .toList();
        final var levelsWithEntries = data.accessEntries()
                .stream()
                .map( ae -> ae.getSecurityClass().getLevel() )
                .toList();

        // records with an access entry whose security class has no entry for the subject: the negated filter on the
        // collection path creates a NOT EXISTS nested into the EXISTS subquery
        final var result = loadAllPages( Filters.exists( "securityClass.accessEntries", AccessEntry.class,
                attribute( AccessEntry_.securityClass, SecurityClass_.accessEntries, AccessEntry_.subject ).notEqualTo(
                        TestData.SUBJECT_READ_STANDARD ) ) );

        final long expected = data.records()
                .stream()
                .map( r -> r.getSecurityClass().getLevel() )
                .filter( level -> levelsWithEntries.contains( level ) && !levelsWithStandard.contains( level ) )
                .count();
        assertThat( expected ).isPositive();
        assertThat( result ).map( DataRecord::getId )
                .hasSize( (int) expected )
                .doesNotHaveDuplicates();
    }
}
