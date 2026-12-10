package io.vigier.cursorpaging.jpa.rsql.filter;

import cz.jirutka.rsql.parser.ast.ComparisonOperator;
import cz.jirutka.rsql.parser.ast.RSQLOperators;
import io.vigier.cursorpaging.jpa.Attribute;
import io.vigier.cursorpaging.jpa.Filter;
import io.vigier.cursorpaging.jpa.FilterRule;
import io.vigier.cursorpaging.jpa.Filters;
import io.vigier.cursorpaging.jpa.QueryBuilder;
import io.vigier.cursorpaging.jpa.QueryElement;
import io.vigier.cursorpaging.jpa.filter.AndFilter;
import io.vigier.cursorpaging.jpa.filter.ExistsFilter;
import io.vigier.cursorpaging.jpa.filter.FilterType;
import io.vigier.cursorpaging.jpa.filter.OrFilter;
import io.vigier.cursorpaging.jpa.rsql.filter.model.TestEntity;
import io.vigier.cursorpaging.jpa.rsql.filter.model.TestItem;
import io.vigier.cursorpaging.jpa.rsql.filter.model.TestMetaModel;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import jakarta.persistence.criteria.Predicate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.convert.ConversionFailedException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith( MockitoExtension.class )
class RsqlFilterFactoryTest {

    private RsqlFilterFactory<TestEntity> factory;

    @BeforeEach
    void setUp() {
        final var metaModel = TestMetaModel.init();
        factory = RsqlFilterFactory.of( metaModel.entityManager(), metaModel.entityType() );
    }

    // -- parameterized: RSQL expression → expected attribute name, type, operation, values ---------

    static Stream<Arguments> rsqlExpressions() {
        return Stream.of( //
                // simple comparisons
                Arguments.of( "name==John", "name", String.class, FilterType.EQUAL_TO, List.of( "John" ) ),
                Arguments.of( "age=gt=30", "age", Integer.class, FilterType.GREATER_THAN, List.of( 30 ) ),
                Arguments.of( "age=ge=18", "age", Integer.class, FilterType.GREATER_THAN_OR_EQUAL_TO, List.of( 18 ) ),
                Arguments.of( "age=lt=50", "age", Integer.class, FilterType.LESS_THAN, List.of( 50 ) ),
                Arguments.of( "age=le=65", "age", Integer.class, FilterType.LESS_THAN_OR_EQUAL_TO, List.of( 65 ) ),
                // negated comparisons
                Arguments.of( "name!=John", "name", String.class, FilterType.NOT_EQUAL_TO, List.of( "John" ) ),
                Arguments.of( "age!=42", "age", Integer.class, FilterType.NOT_EQUAL_TO, List.of( 42 ) ),
                // alternative (FIQL) symbols for the comparison operators
                Arguments.of( "age>30", "age", Integer.class, FilterType.GREATER_THAN, List.of( 30 ) ),
                Arguments.of( "age>=18", "age", Integer.class, FilterType.GREATER_THAN_OR_EQUAL_TO, List.of( 18 ) ),
                Arguments.of( "age<50", "age", Integer.class, FilterType.LESS_THAN, List.of( 50 ) ),
                Arguments.of( "age<=65", "age", Integer.class, FilterType.LESS_THAN_OR_EQUAL_TO, List.of( 65 ) ),
                // in operator
                Arguments.of( "name=in=(Alice,Bob,Charlie)", "name", String.class, FilterType.EQUAL_TO,
                        List.of( "Alice", "Bob", "Charlie" ) ),
                // out (not-in) operator
                Arguments.of( "name=out=(Alice,Bob)", "name", String.class, FilterType.NOT_EQUAL_TO,
                        List.of( "Alice", "Bob" ) ),
                // wildcards are translated into LIKE patterns
                Arguments.of( "name==Jo*", "name", String.class, FilterType.LIKE_ESCAPED, List.of( "Jo%" ) ),
                Arguments.of( "name==*ohn*", "name", String.class, FilterType.LIKE_ESCAPED, List.of( "%ohn%" ) ),
                Arguments.of( "name!=Jo*", "name", String.class, FilterType.NOT_LIKE_ESCAPED, List.of( "Jo%" ) ),
                // an escaped asterisk stays a literal one
                Arguments.of( "name==Jo\\*hn", "name", String.class, FilterType.EQUAL_TO, List.of( "Jo*hn" ) ),
                // SQL LIKE special characters are escaped
                Arguments.of( "name==10%_off\\path*", "name", String.class, FilterType.LIKE_ESCAPED,
                        List.of( "10\\%\\_off\\\\path%" ) ),
                Arguments.of( "name==Jo\\*hn*", "name", String.class, FilterType.LIKE_ESCAPED, List.of( "Jo*hn%" ) ),
                // map entries
                Arguments.of( "labels.color==red", "labels.color", String.class, FilterType.EQUAL_TO,
                        List.of( "red" ) ),
                Arguments.of( "labels.color=out=(red,blue)", "labels.color", String.class, FilterType.NOT_EQUAL_TO,
                        List.of( "red", "blue" ) ),
                Arguments.of( "labels.color==re*", "labels.color", String.class, FilterType.LIKE_ESCAPED,
                        List.of( "re%" ) ),
                // integer type conversion
                Arguments.of( "age==42", "age", Integer.class, FilterType.EQUAL_TO, List.of( 42 ) ),
                // dotted / embedded attribute paths
                Arguments.of( "auditInfo.createdAt=gt=2024-01-01T00:00:00Z", "auditInfo.createdAt", Instant.class,
                        FilterType.GREATER_THAN, List.of( Instant.parse( "2024-01-01T00:00:00Z" ) ) ),
                Arguments.of( "auditInfo.modifiedAt=le=2025-06-15T12:00:00Z", "auditInfo.modifiedAt", Instant.class,
                        FilterType.LESS_THAN_OR_EQUAL_TO, List.of( Instant.parse( "2025-06-15T12:00:00Z" ) ) ) );
    }

    @ParameterizedTest
    @MethodSource( "rsqlExpressions" )
    void shouldParseSimpleRsqlExpression( final String rsql, final String expectedName, final Class<?> expectedType,
            final FilterType expectedOp, final List<Object> expectedValues ) {
        final QueryElement result = factory.toFilter( rsql );

        assertThat( result ).isInstanceOf( Filter.class );
        final Filter filter = (Filter) result;
        assertThat( filter.attribute()
                .name() ).isEqualTo( expectedName );
        assertThat( filter.attribute()
                .type() ).isEqualTo( expectedType );
        assertThat( filter.operation() ).isEqualTo( expectedOp );
        assertThat( values( filter ) ).isEqualTo( expectedValues );
    }

    // -- value converter --

    @Test
    void shouldConvertValuesButNotWildcardPatterns() {
        final var converting = factory.withValueConverter(
                ( attribute, value ) -> "labels.version".equals( attribute.name() ) ? "v" + value : value );

        final AndFilter result = (AndFilter) converting.toFilter(
                "labels.version=in=(1,2);labels.version!=3*;name==1" );

        assertThat( result.filters() ).map( f -> values( (Filter) f ) )
                .containsExactly( List.of( "v1", "v2" ), List.of( "3%" ), List.of( "1" ) );
    }

    // -- attribute resolver customization --

    @Test
    void shouldUseCustomizedAttributeResolver() {
        final var restricted = factory.withAttributeResolver( jpa -> selector -> {
            if ( "age".equals( selector ) ) {
                throw new IllegalArgumentException( "Selector not allowed: " + selector );
            }
            return jpa.resolve( "nick".equals( selector ) ? "name" : selector );
        } );

        final Filter nickFilter = (Filter) restricted.toFilter( "nick==Jo" );

        assertThat( nickFilter.attribute()
                .name() ).isEqualTo( "name" );
        assertThatThrownBy( () -> restricted.toFilter( "age==1" ) ).isInstanceOf( IllegalArgumentException.class );
    }

    // -- selector handlers --

    @Test
    void shouldCreateFilterOfSelectorWithHandler() {
        final var comparison = new AtomicReference<RsqlComparison>();
        final var withHandler = factory.withSelector( "nick", c -> {
            comparison.set( c );
            return Filters.attribute( Attribute.of( "name", String.class ) )
                    .notEqualTo( c.values() );
        } );

        final AndFilter result = (AndFilter) withHandler.toFilter( "nick=out=(Jo\\*,Al);age==1" );

        assertThat( result.filters() ).map( f -> ((Filter) f).attribute()
                .name() ).containsExactly( "name", "age" );
        assertThat( comparison.get()
                .selector() ).isEqualTo( "nick" );
        assertThat( comparison.get()
                .isNegated() ).isTrue();
        assertThat( comparison.get()
                .hasWildcard() ).isFalse();
        assertThat( comparison.get()
                .values() ).containsExactly( "Jo*", "Al" );
    }

    @Test
    void shouldProvideLikePatternsOfComparisonWithWildcard() {
        final var comparison = new RsqlComparison( "nick", RSQLOperators.EQUAL, List.of( "Jo*" ) );

        assertThat( comparison.hasWildcard() ).isTrue();
        assertThat( comparison.isEquality() ).isTrue();
        assertThat( comparison.likePatterns() ).containsExactly( "Jo%" );
    }

    // -- scopes --

    @Test
    void shouldCombineComparisonsOfScopeWithinAnd() {
        final AndFilter result = (AndFilter) scoped().toFilter( "age==1;sub.name==A;sub.age=gt=2" );

        assertThat( result.filters() ).hasSize( 2 );
        assertThat( result.filters()
                .getFirst() ).isInstanceOf( Filter.class );
        final var scope = (AndFilter) ((ScopeFilter) result.filters()
                .get( 1 )).inner();
        assertThat( scope.filters() ).map( f -> ((Filter) f).attribute()
                .name() ).containsExactly( "name", "age" );
    }

    @Test
    void shouldCreateOneScopeFilterForExpressionOfScopeOnly() {
        final var result = (ScopeFilter) scoped().toFilter( "(sub.name==A;sub.age==1),sub.name==B" );

        assertThat( result.inner() ).isInstanceOf( OrFilter.class );
        assertThat( ((OrFilter) result.inner()).filters() ).hasSize( 2 );
    }

    @Test
    void shouldCreateSeparateScopeFilterInMixedOperand() {
        final AndFilter result = (AndFilter) scoped().toFilter( "sub.name==A;(age==1,sub.age==2)" );

        assertThat( result.filters() ).hasSize( 2 );
        final var mixed = (OrFilter) result.filters()
                .getFirst();
        assertThat( mixed.filters()
                .get( 1 ) ).isInstanceOf( ScopeFilter.class );
        assertThat( ((Filter) ((ScopeFilter) result.filters()
                .get( 1 )).inner()).attribute()
                .name() ).isEqualTo( "name" );
    }

    @Test
    void shouldCombineAndGroupsOfScopeWithSharedGrouping() {
        final var result = (ScopeFilter) scoped().toFilter( "(sub.name==A;sub.age==1);(sub.name==B;sub.age==2)" );

        assertThat( result.inner() ).isInstanceOf( AndFilter.class );
    }

    @Test
    void shouldCreateScopeFilterPerAndGroup() {
        final AndFilter result = (AndFilter) perAndGroup().toFilter(
                "(sub.name==A;sub.age==1);(sub.name==B;sub.age==2)" );

        assertThat( result.filters() ).hasSize( 2 )
                .allSatisfy( f -> assertThat( ((ScopeFilter) f).inner() ).isInstanceOf( AndFilter.class ) );
        assertThat( result.filters() ).map( f -> names( ((ScopeFilter) f).inner() ) )
                .containsExactly( List.of( "name", "age" ), List.of( "name", "age" ) );
    }

    @Test
    void shouldSeparateAndGroupFromComparisonsOfScope() {
        final AndFilter result = (AndFilter) perAndGroup().toFilter(
                "age==1;sub.name==A;(sub.age==1;sub.name==B);sub.age==3" );

        assertThat( result.filters() ).hasSize( 3 );
        assertThat( result.filters()
                .getFirst() ).isInstanceOf( Filter.class );
        assertThat( names( ((ScopeFilter) result.filters()
                .get( 1 )).inner() ) ).containsExactly( "age", "name" );
        assertThat( names( ((ScopeFilter) result.filters()
                .get( 2 )).inner() ) ).containsExactly( "name", "age" );
    }

    @Test
    void shouldKeepOrGroupInSharedScopeFilter() {
        final var result = (ScopeFilter) perAndGroup().toFilter( "sub.name==A;(sub.age==1,sub.age==2)" );

        final var inner = (AndFilter) result.inner();
        assertThat( inner.filters() ).hasSize( 2 );
        assertThat( inner.filters()
                .get( 1 ) ).isInstanceOf( OrFilter.class );
    }

    @Test
    void shouldCreateScopeFilterPerAndGroupWithinOr() {
        final OrFilter result = (OrFilter) perAndGroup().toFilter(
                "age==1,((sub.name==A;sub.age==1);(sub.name==B;sub.age==2))" );

        assertThat( result.filters()
                .getFirst() ).isInstanceOf( Filter.class );
        assertThat( ((AndFilter) result.filters()
                .get( 1 )).filters() ).hasSize( 2 )
                .allSatisfy( f -> assertThat( f ).isInstanceOf( ScopeFilter.class ) );
    }

    @Test
    void shouldNotSeparateNestedGroupsWithinAndGroup() {
        final AndFilter result = (AndFilter) perAndGroup().toFilter(
                "(sub.name==A;(sub.age==1;sub.age=lt=5));sub.name==B" );

        assertThat( result.filters() ).hasSize( 2 );
        final var group = (AndFilter) ((ScopeFilter) result.filters()
                .getFirst()).inner();
        assertThat( group.filters()
                .get( 1 ) ).isInstanceOf( AndFilter.class );
    }

    @Test
    void shouldCreateOneScopeFilterPerAndGroupForSingleExpression() {
        final var result = (ScopeFilter) perAndGroup().toFilter( "sub.name==A;sub.age==1" );

        assertThat( names( result.inner() ) ).containsExactly( "name", "age" );
    }

    @Test
    void shouldNotSeparateSingleComparisonInParentheses() {
        final var result = (ScopeFilter) perAndGroup().toFilter( "(sub.name==A);(sub.age==1)" );

        assertThat( names( result.inner() ) ).containsExactly( "name", "age" );
    }

    // -- collection scopes --

    @Test
    void shouldCreateExistsFilterForCollectionScope() {
        final AndFilter result = (AndFilter) factory.withCollectionScope( "item.", "items" )
                .toFilter( "name==A;item.sku==X;item.qty=gt=2" );

        assertThat( result.filters() ).hasSize( 2 );
        final var exists = (ExistsFilter<?>) result.filters()
                .get( 1 );
        assertThat( exists.collection() ).isEqualTo( "items" );
        assertThat( exists.elementType() ).isEqualTo( TestItem.class );
        assertThat( exists.negated() ).isFalse();
        assertThat( names( exists.elementFilter() ) ).containsExactly( "sku", "qty" );
        assertThat( values( (Filter) ((AndFilter) exists.elementFilter()).filters()
                .get( 1 ) ) ).containsExactly( 2 );
    }

    @Test
    void shouldCreateExistsFilterPerAndGroupForCollectionScope() {
        final AndFilter result = (AndFilter) factory.withCollectionScope( "item.", "items", f -> f,
                        RsqlScopeGrouping.PER_AND_GROUP )
                .toFilter( "(item.sku==X;item.qty=gt=2);(item.sku==Y;item.qty=gt=5)" );

        assertThat( result.filters() ).hasSize( 2 )
                .allSatisfy( f -> assertThat( f ).isInstanceOf( ExistsFilter.class ) );
    }

    @Test
    void shouldCustomizeFactoryOfCollectionScopeAndInheritValueConverter() {
        final var scoped = factory.withValueConverter( ( attribute, value ) -> value.toUpperCase() )
                .withCollectionScope( "item.", "items", f -> f.withAttributeResolver( resolver -> selector -> {
                    if ( !"sku".equals( selector ) ) {
                        throw new IllegalArgumentException( "Unsupported selector: item." + selector );
                    }
                    return resolver.resolve( selector );
                } ), RsqlScopeGrouping.SHARED );

        final var exists = (ExistsFilter<?>) scoped.toFilter( "item.sku==x" );

        assertThat( values( (Filter) exists.elementFilter() ) ).containsExactly( "X" );
        assertThatThrownBy( () -> scoped.toFilter( "item.qty==1" ) ).isInstanceOf(
                        RsqlUnsupportedSelectorException.class )
                .hasMessage( "Unsupported selector 'item.qty'" )
                .cause()
                .hasMessage( "Unsupported selector: item.qty" );
    }

    @Test
    void shouldInheritValueConverterWhichIsSetAfterCollectionScope() {
        final var scoped = factory.withCollectionScope( "item.", "items" )
                .withValueConverter( ( attribute, value ) -> value.toUpperCase() );

        final var exists = (ExistsFilter<?>) scoped.toFilter( "item.sku==x" );

        assertThat( values( (Filter) exists.elementFilter() ) ).containsExactly( "X" );
    }

    @Test
    void shouldReportInvalidValueOfScopeWithPrefix() {
        final var scoped = factory.withCollectionScope( "item.", "items" );

        assertThatThrownBy( () -> scoped.toFilter( "item.qty==abc" ) ).isInstanceOf(
                        RsqlInvalidValueException.class )
                .hasMessage( "Invalid value 'abc' for selector 'item.qty'" )
                .satisfies( e -> assertThat( ((RsqlInvalidValueException) e).selector() ).isEqualTo( "item.qty" ) );
    }

    @Test
    void shouldReportUnsupportedOperatorOfScopeWithPrefix() {
        final var scoped = factory.withScope( "s.", factory.withSelector( "tag", c -> {
            throw new RsqlUnsupportedOperatorException( c.selector(), c.operator()
                    .getSymbol() );
        } ), f -> f );

        assertThatThrownBy( () -> scoped.toFilter( "s.tag=gt=x" ) ).isInstanceOf(
                        RsqlUnsupportedOperatorException.class )
                .hasMessage( "Operator =gt= is not supported for selector 's.tag'" );
    }

    @Test
    void shouldRejectCollectionScopeOfNonCollectionAttribute() {
        assertThatThrownBy( () -> factory.withCollectionScope( "x.", "name" ) ).isInstanceOf(
                        IllegalArgumentException.class )
                .hasMessage( "Not a collection of entities: TestEntity.name" );
        assertThatThrownBy( () -> factory.withCollectionScope( "x.", "labels" ) ).isInstanceOf(
                IllegalArgumentException.class );
    }

    // -- comparison filters for handlers --

    @Test
    void shouldCreateFilterOfComparisonOnAttribute() {
        final var name = Attribute.of( "name", String.class );
        final var age = Attribute.of( "age", Integer.class );

        final var like = (Filter) new RsqlComparison( "n", RSQLOperators.NOT_EQUAL, List.of( "Jo*" ) ).toFilter(
                name );
        final var escaped = (Filter) new RsqlComparison( "n", RSQLOperators.EQUAL, List.of( "a\\*b" ) ).toFilter(
                name );
        final var in = (Filter) new RsqlComparison( "a", RSQLOperators.IN, List.of( "1", "2" ) ).toFilter( age );
        final var converted = (Filter) new RsqlComparison( "a", RSQLOperators.GREATER_THAN, List.of( "x" ) ).toFilter(
                age, ( attribute, value ) -> "7" );

        assertThat( like.operation() ).isEqualTo( FilterType.NOT_LIKE_ESCAPED );
        assertThat( values( like ) ).containsExactly( "Jo%" );
        assertThat( escaped.operation() ).isEqualTo( FilterType.EQUAL_TO );
        assertThat( values( escaped ) ).containsExactly( "a*b" );
        assertThat( values( in ) ).containsExactly( 1, 2 );
        assertThat( values( converted ) ).containsExactly( 7 );
    }

    @Test
    void shouldNegateEqualityComparison() {
        final var comparison = new RsqlComparison( "tag", RSQLOperators.NOT_IN, List.of( "a", "b" ) );

        assertThat( comparison.negate() ).isEqualTo( new RsqlComparison( "tag", RSQLOperators.IN, List.of( "a", "b" ) ) );
        assertThat( comparison.negate()
                .negate() ).isEqualTo( comparison );
        assertThatThrownBy( () -> new RsqlComparison( "a", RSQLOperators.GREATER_THAN, List.of( "1" ) ).negate() )
                .isInstanceOf( UnsupportedOperationException.class );
    }

    // -- errors --

    @Test
    void shouldReportSyntaxErrorInOneLine() {
        assertThatThrownBy( () -> factory.toFilter( "name==" ) ).isInstanceOf( RsqlSyntaxException.class )
                .isInstanceOf( RsqlException.class )
                .hasMessageStartingWith( "Invalid RSQL expression 'name==': " )
                .satisfies( e -> assertThat( e.getMessage() ).doesNotContain( "\n" ) );
    }

    @Test
    void shouldReportUnsupportedOperatorOfComparison() {
        final var comparison = new RsqlComparison( "name", new ComparisonOperator( "=x=" ), List.of( "a" ) );

        assertThatThrownBy( () -> comparison.toFilter( Attribute.of( "name", String.class ) ) ).isInstanceOf(
                        RsqlUnsupportedOperatorException.class )
                .hasMessage( "Operator =x= is not supported for selector 'name'" );
    }

    @Test
    void shouldReportIllegalArgumentOfSelectorHandlerAsInvalidValue() {
        final var handled = factory.withSelector( "tag", c -> {
            throw new IllegalArgumentException( "only == supported" );
        } );

        assertThatThrownBy( () -> handled.toFilter( "tag=gt=x" ) ).isInstanceOf( RsqlInvalidValueException.class )
                .hasMessage( "Invalid value 'x' for selector 'tag': only == supported" );
    }

    @Test
    void shouldResolveWildcardEscapesOfInArguments() {
        final var filter = (Filter) factory.toFilter( "name=in=(a\\*b,c)" );

        assertThat( values( filter ) ).containsExactly( "a*b", "c" );
    }

    @Test
    void shouldReportInvalidValueOfValueConverter() {
        final var converting = factory.withValueConverter( ( attribute, value ) -> {
            throw new IllegalStateException( "internal" );
        } );

        assertThatThrownBy( () -> converting.toFilter( "name==x" ) ).isInstanceOf( RsqlInvalidValueException.class )
                .hasMessage( "Invalid value 'x' for selector 'name'" );
    }

    // -- allowed selectors --

    private RsqlFilterFactory<TestEntity> restricted() {
        return factory.withSelectors( s -> s.attribute( "name" )
                        .attributeIgnoreCase( "title", "name" )
                        .attribute( "created", "auditInfo.createdAt" )
                        .prefix( "labels." )
                        .handler( "older", c -> Filters.attribute( Attribute.of( "age", Integer.class ) )
                                .greaterThan( Integer.parseInt( c.arguments()
                                        .getFirst() ) ) ) )
                .withCollectionScope( "item.", "items", f -> f.withSelectors( s -> s.attribute( "sku" ) ),
                        RsqlScopeGrouping.SHARED );
    }

    @Test
    void shouldResolveAllowedSelectors() {
        final AndFilter result = (AndFilter) restricted().toFilter(
                "name==a;title==b;created=gt=2024-01-01T00:00:00Z;labels.color==red;older==3;item.sku==X" );

        final var title = (Filter) result.filters()
                .get( 1 );
        assertThat( title.attribute()
                .name() ).isEqualTo( "name" );
        assertThat( title.attribute()
                .ignoreCase() ).isTrue();
        assertThat( ((Filter) result.filters()
                .get( 2 )).attribute()
                .name() ).isEqualTo( "auditInfo.createdAt" );
        assertThat( ((Filter) result.filters()
                .get( 3 )).attribute()
                .name() ).isEqualTo( "labels.color" );
        assertThat( result.filters()
                .get( 5 ) ).isInstanceOf( ExistsFilter.class );
    }

    @Test
    void shouldRejectSelectorWhichIsNotAllowed() {
        assertThatThrownBy( () -> restricted().toFilter( "age==1" ) ).isInstanceOf(
                        RsqlUnsupportedSelectorException.class )
                .hasMessage( "Unsupported selector 'age'. Supported selectors: created, item.sku, labels.<key>, name, "
                        + "older, title" )
                .satisfies( e -> assertThat( ((RsqlUnsupportedSelectorException) e).selector() ).isEqualTo( "age" ) );
        assertThatThrownBy( () -> restricted().toFilter( "labels.==1" ) ).isInstanceOf(
                RsqlUnsupportedSelectorException.class );
    }

    @Test
    void shouldRejectSelectorOfScopeWhichIsNotAllowed() {
        assertThatThrownBy( () -> restricted().toFilter( "name==a;item.qty==1" ) ).isInstanceOf(
                        RsqlUnsupportedSelectorException.class )
                .hasMessage( "Unsupported selector 'item.qty'. Supported selectors: created, item.sku, labels.<key>, "
                        + "name, older, title" );
    }

    @Test
    void shouldListScopeWithoutRestrictionAsPrefix() {
        final var restrictedRoot = factory.withSelectors( s -> s.attribute( "name" ) )
                .withCollectionScope( "item.", "items" );

        assertThatThrownBy( () -> restrictedRoot.toFilter( "age==1" ) ).hasMessage(
                "Unsupported selector 'age'. Supported selectors: item.*, name" );
    }

    // -- limits --

    @Test
    void shouldLimitNumberOfComparisons() {
        final var limited = factory.withMaxComparisons( 2 );

        assertThatCode( () -> limited.toFilter( "name==a;age==1" ) ).doesNotThrowAnyException();
        assertThatThrownBy( () -> limited.toFilter( "name==a;(age==1,age==2)" ) ).isInstanceOf(
                        RsqlLimitExceededException.class )
                .hasMessage( "The expression has 3 comparisons, the maximum is 2" );
    }

    @Test
    void shouldLimitNumberOfComparisonsOfScopeOverAllGroups() {
        final var limited = factory.withCollectionScope( "item.", "items", f -> f.withMaxComparisons( 2 ),
                RsqlScopeGrouping.PER_AND_GROUP );

        assertThatCode( () -> limited.toFilter( "name==a;age==1;(item.sku==A);(item.qty==1)" ) )
                .doesNotThrowAnyException();
        assertThatThrownBy( () -> limited.toFilter( "(item.sku==A;item.qty==1);(item.sku==B)" ) ).isInstanceOf(
                        RsqlLimitExceededException.class )
                .hasMessage( "The expression has 3 comparisons of 'item.', the maximum is 2" )
                .satisfies( e -> assertThat( ((RsqlLimitExceededException) e).scope() ).isEqualTo( "item." ) );
    }

    @Test
    void shouldLimitNumberOfComparisonsOfNestedScope() {
        final var nested = factory.withCollectionScope( "item.", "items", f -> f.withMaxComparisons( 2 ),
                RsqlScopeGrouping.SHARED );
        final var limited = factory.withScope( "self.", nested, f -> f );

        assertThatCode( () -> limited.toFilter( "self.item.sku==A;self.item.qty==1" ) ).doesNotThrowAnyException();
        assertThatThrownBy( () -> limited.toFilter( "self.item.sku==A;self.item.qty==1;self.item.sku==B" ) )
                .isInstanceOf( RsqlLimitExceededException.class )
                .hasMessage( "The expression has 3 comparisons of 'self.item.', the maximum is 2" );
    }

    // -- filter rules --

    @Test
    void shouldCreateFilterRuleWithQueryParameter() {
        final var rule = factory.toFilterRule( " name==a;age=gt=1 " );

        assertThat( rule.name() ).isEqualTo( RsqlFilterFactory.DEFAULT_FILTER_RULE_NAME );
        assertThat( rule.isEmpty() ).isFalse();
        assertThat( rule.parameters() ).isEqualTo( Map.of( "q", List.of( "name==a;age=gt=1" ) ) );
        assertThat( factory.fromFilterRuleParameters( rule.parameters() ) ).isEqualTo( rule );
    }

    @Test
    void shouldCreateEmptyFilterRuleForBlankQuery() {
        final var named = factory.withFilterRuleName( "ITEM_QUERY" );

        assertThat( named.toFilterRule( "  " )
                .isEmpty() ).isTrue();
        assertThat( named.toFilterRule( null )
                .name() ).isEqualTo( "ITEM_QUERY" );
        assertThat( named.fromFilterRuleParameters( Map.of() )
                .isEmpty() ).isTrue();
        assertThatThrownBy( () -> named.toFilterRule( "name=" ) ).isInstanceOf( RsqlSyntaxException.class );
    }

    // -- paths through collections --

    @Test
    void shouldCreateExistsFilterForPathThroughCollection() {
        final var exists = (ExistsFilter<?>) factory.toFilter( "items.qty=gt=2" );

        assertThat( exists.collection() ).isEqualTo( "items" );
        assertThat( exists.elementType() ).isEqualTo( TestItem.class );
        assertThat( exists.negated() ).isFalse();
        final var elementFilter = (Filter) exists.elementFilter();
        assertThat( elementFilter.attribute()
                .name() ).isEqualTo( "qty" );
        assertThat( elementFilter.operation() ).isEqualTo( FilterType.GREATER_THAN );
        assertThat( values( elementFilter ) ).containsExactly( 2 );
    }

    static Stream<Arguments> negatedCollectionComparisons() {
        return Stream.of( //
                Arguments.of( "items.sku!=X", FilterType.EQUAL_TO, List.of( "X" ) ),
                Arguments.of( "items.sku=out=(X,Y)", FilterType.EQUAL_TO, List.of( "X", "Y" ) ),
                Arguments.of( "items.sku!=X*", FilterType.LIKE_ESCAPED, List.of( "X%" ) ) );
    }

    @ParameterizedTest
    @MethodSource( "negatedCollectionComparisons" )
    void shouldCreateNotExistsFilterOfPositiveComparisonForNegatedPathThroughCollection( final String rsql,
            final FilterType expectedType, final List<Object> expectedValues ) {
        final var exists = (ExistsFilter<?>) factory.toFilter( rsql );

        assertThat( exists.negated() ).isTrue();
        final var elementFilter = (Filter) exists.elementFilter();
        assertThat( elementFilter.operation() ).isEqualTo( expectedType );
        assertThat( values( elementFilter ) ).isEqualTo( expectedValues );
    }

    @Test
    void shouldNotBypassCustomizedResolverForPathThroughCollection() {
        final var customized = factory.withAttributeResolver(
                resolver -> selector -> Attribute.of( selector, String.class ) );

        final var result = customized.toFilter( "items.sku==X" );

        assertThat( result ).isInstanceOf( Filter.class );
        assertThat( customized.withSelectors( s -> s.attributeIgnoreCase( "sku", "items.sku" ) )
                .toFilter( "sku==X" ) ).isInstanceOfSatisfying( ExistsFilter.class,
                exists -> assertThat( ((Filter) exists.elementFilter()).attribute()
                        .ignoreCase() ).isTrue() );
    }

    // -- selector for several paths --

    @Test
    void shouldMatchAnyPathOfSelector() {
        final var result = (OrFilter) factory.withSelectors( s -> s.anyOf( "text", "name", "labels.note" ) )
                .toFilter( "text==a*" );

        assertThat( result.filters() ).hasSize( 2 )
                .allSatisfy( f -> {
                    final var and = (AndFilter) f;
                    assertThat( and.filters()
                            .getFirst() ).isInstanceOf( FilterRule.class );
                    assertThat( ((Filter) and.filters()
                            .get( 1 )).operation() ).isEqualTo( FilterType.LIKE_ESCAPED );
                } );
    }

    @Test
    void shouldMatchNoPathOfNegatedSelector() {
        final var result = (AndFilter) factory.withSelectors( s -> s.anyOf( "text", "name", "labels.note" ) )
                .toFilter( "text!=a" );

        assertThat( result.filters() ).hasSize( 2 );
        assertThat( ((OrFilter) result.filters()
                .getFirst()).filters() ).hasSize( 2 )
                .allSatisfy( f -> assertThat( f ).isInstanceOf( FilterRule.class ) );
        assertThat( result.filters()
                .get( 1 ) ).isInstanceOf( FilterRule.class );
    }

    // -- value converters --

    private enum Color {
        RED, DARK_BLUE
    }

    @Test
    void shouldConvertEnumValuesCaseInsensitive() {
        final var converter = RsqlValueConverters.caseInsensitiveEnums();
        final var color = Attribute.of( "color", Color.class );

        assertThat( converter.convert( color, "dark_blue" ) ).isEqualTo( "DARK_BLUE" );
        assertThat( converter.convert( Attribute.of( "name", String.class ), "red" ) ).isEqualTo( "red" );
        assertThatThrownBy( () -> converter.convert( color, "green" ) ).isInstanceOf( IllegalArgumentException.class )
                .hasMessage( "Supported values: red, dark_blue" );
    }

    @Test
    void shouldAppendMessageOfRejectedValueToInvalidValueException() {
        final var converting = factory.withValueConverter( ( attribute, value ) -> {
            throw new IllegalArgumentException( "Supported values: a, b" );
        } );

        assertThatThrownBy( () -> converting.toFilter( "name==x" ) ).isInstanceOf( RsqlInvalidValueException.class )
                .hasMessage( "Invalid value 'x' for selector 'name': Supported values: a, b" );
    }

    @Test
    void shouldConvertDatesAndRelativeTimesOfInstants() {
        final var clock = Clock.fixed( Instant.parse( "2024-06-15T12:00:00Z" ), ZoneOffset.UTC );
        final var converter = RsqlValueConverters.dateAsStartOfDay( ZoneOffset.ofHours( 2 ) )
                .andThen( RsqlValueConverters.relativeTime( clock ) );
        final var instant = Attribute.of( "createdAt", Instant.class );

        assertThat( converter.convert( instant, "2024-06-01" ) ).isEqualTo( "2024-05-31T22:00:00Z" );
        assertThat( converter.convert( instant, "-7d" ) ).isEqualTo( "2024-06-08T12:00:00Z" );
        assertThat( converter.convert( instant, "+90m" ) ).isEqualTo( "2024-06-15T13:30:00Z" );
        assertThat( converter.convert( instant, "-1w" ) ).isEqualTo( "2024-06-08T12:00:00Z" );
        assertThat( converter.convert( instant, "2024-06-01T10:00:00Z" ) ).isEqualTo( "2024-06-01T10:00:00Z" );
        assertThat( converter.convert( Attribute.of( "name", String.class ), "-7d" ) ).isEqualTo( "-7d" );
    }

    @Test
    void shouldFilterWithRelativeTime() {
        final var clock = Clock.fixed( Instant.parse( "2024-06-15T12:00:00Z" ), ZoneOffset.UTC );
        final var filter = (Filter) factory.withValueConverter( RsqlValueConverters.relativeTime( clock ) )
                .toFilter( "auditInfo.createdAt=lt=-2h" );

        assertThat( values( filter ) ).containsExactly( Instant.parse( "2024-06-15T10:00:00Z" ) );
    }

    private static List<String> names( final QueryElement element ) {
        return ((AndFilter) element).filters()
                .stream()
                .map( f -> ((Filter) f).attribute()
                        .name() )
                .toList();
    }

    private RsqlFilterFactory<TestEntity> scoped() {
        return factory.withScope( "sub.", factory, ScopeFilter::new );
    }

    private RsqlFilterFactory<TestEntity> perAndGroup() {
        return factory.withScope( "sub.", factory, ScopeFilter::new, RsqlScopeGrouping.PER_AND_GROUP );
    }

    private record ScopeFilter( QueryElement inner ) implements FilterRule {

        @Override
        public Predicate toPredicate( final QueryBuilder cqb ) {
            throw new UnsupportedOperationException();
        }
    }

    // -- AND combination --

    @Test
    void shouldCreateAndFilter() {
        final QueryElement result = factory.toFilter( "name==John;age=gt=25" );

        assertThat( result ).isInstanceOf( AndFilter.class );
        final AndFilter andFilter = (AndFilter) result;
        assertThat( andFilter.filters() ).hasSize( 2 );

        final Filter nameFilter = (Filter) andFilter.filters()
                .getFirst();
        assertThat( nameFilter.attribute()
                .name() ).isEqualTo( "name" );
        assertThat( nameFilter.operation() ).isEqualTo( FilterType.EQUAL_TO );
        assertThat( values( nameFilter ) ).containsExactly( "John" );

        final Filter ageFilter = (Filter) andFilter.filters()
                .get( 1 );
        assertThat( ageFilter.attribute()
                .name() ).isEqualTo( "age" );
        assertThat( ageFilter.operation() ).isEqualTo( FilterType.GREATER_THAN );
        assertThat( values( ageFilter ) ).containsExactly( 25 );
    }

    // -- OR combination --

    @Test
    void shouldCreateOrFilter() {
        final QueryElement result = factory.toFilter( "name==Alice,name==Bob" );

        assertThat( result ).isInstanceOf( OrFilter.class );
        final OrFilter orFilter = (OrFilter) result;
        assertThat( orFilter.filters() ).hasSize( 2 );

        final Filter first = (Filter) orFilter.filters()
                .getFirst();
        assertThat( first.attribute()
                .name() ).isEqualTo( "name" );
        assertThat( values( first ) ).containsExactly( "Alice" );

        final Filter second = (Filter) orFilter.filters()
                .get( 1 );
        assertThat( second.attribute()
                .name() ).isEqualTo( "name" );
        assertThat( values( second ) ).containsExactly( "Bob" );
    }

    // -- Nested AND / OR --

    @Test
    void shouldCreateNestedAndOrFilter() {
        // (name==Alice OR name==Bob) AND age=gt=20
        final QueryElement result = factory.toFilter( "(name==Alice,name==Bob);age=gt=20" );

        assertThat( result ).isInstanceOf( AndFilter.class );
        final AndFilter andFilter = (AndFilter) result;
        assertThat( andFilter.filters() ).hasSize( 2 );

        assertThat( andFilter.filters()
                .getFirst() ).isInstanceOf( OrFilter.class );
        final OrFilter orPart = (OrFilter) andFilter.filters()
                .getFirst();
        assertThat( orPart.filters() ).hasSize( 2 );

        assertThat( andFilter.filters()
                .get( 1 ) ).isInstanceOf( Filter.class );
        final Filter agePart = (Filter) andFilter.filters()
                .get( 1 );
        assertThat( agePart.attribute()
                .name() ).isEqualTo( "age" );
        assertThat( agePart.operation() ).isEqualTo( FilterType.GREATER_THAN );
    }

    // -- Complex expression: AND of multiple conditions with type conversion --

    @Test
    void shouldHandleComplexAndExpression() {
        final QueryElement result = factory.toFilter(
                "name==John;age=ge=18;auditInfo.createdAt=gt=2024-01-01T00:00:00Z" );

        assertThat( result ).isInstanceOf( AndFilter.class );
        final AndFilter andFilter = (AndFilter) result;
        assertThat( andFilter.filters() ).hasSize( 3 );

        final Filter nameFilter = (Filter) andFilter.filters()
                .getFirst();
        assertThat( nameFilter.attribute()
                .name() ).isEqualTo( "name" );
        assertThat( nameFilter.operation() ).isEqualTo( FilterType.EQUAL_TO );
        assertThat( values( nameFilter ) ).containsExactly( "John" );

        final Filter ageFilter = (Filter) andFilter.filters()
                .get( 1 );
        assertThat( ageFilter.attribute()
                .name() ).isEqualTo( "age" );
        assertThat( ageFilter.operation() ).isEqualTo( FilterType.GREATER_THAN_OR_EQUAL_TO );
        assertThat( values( ageFilter ) ).containsExactly( 18 );

        final Filter auditFilter = (Filter) andFilter.filters()
                .get( 2 );
        assertThat( auditFilter.attribute()
                .name() ).isEqualTo( "auditInfo.createdAt" );
        assertThat( auditFilter.attribute()
                .type() ).isEqualTo( Instant.class );
        assertThat( auditFilter.operation() ).isEqualTo( FilterType.GREATER_THAN );
        assertThat( values( auditFilter ) ).containsExactly( Instant.parse( "2024-01-01T00:00:00Z" ) );
    }

    // -- Unsupported / invalid RSQL --

    @Test
    void shouldSupportAllDefaultOperators() {
        assertThat( RSQLOperators.defaultOperators() ).isNotEmpty()
                .allSatisfy( //
                        op -> assertThatCode( () -> factory.toFilter( "name" + op.getSymbol() //
                                + (op.isMultiValue() ? "(A,B)" : "A") ) ).doesNotThrowAnyException() );
    }

    @Test
    void shouldNotTreatWildcardsOnNonStringAttributesAsPattern() {
        assertThatThrownBy( () -> factory.toFilter( "age==4*2" ) ).isInstanceOf( RsqlInvalidValueException.class )
                .hasMessage( "Invalid value '4*2' for selector 'age'" )
                .hasCauseInstanceOf( ConversionFailedException.class );
    }

    @Test
    void shouldRejectInvalidRsql() {
        assertThatThrownBy( () -> factory.toFilter( "==invalid" ) ).isInstanceOf( RsqlSyntaxException.class );
    }

    // -- Helpers --

    /**
     * Narrows the wildcard-typed value list so that AssertJ's {@code containsExactly} can infer types.
     */
    private static List<Object> values( final Filter filter ) {
        return filter.values()
                .stream()
                .map( v -> (Object) v )
                .toList();
    }

}

