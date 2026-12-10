package io.vigier.cursorpaging.jpa.rsql.filter;

import cz.jirutka.rsql.parser.ast.AndNode;
import cz.jirutka.rsql.parser.ast.ComparisonNode;
import cz.jirutka.rsql.parser.ast.ComparisonOperator;
import cz.jirutka.rsql.parser.ast.LogicalNode;
import cz.jirutka.rsql.parser.ast.Node;
import cz.jirutka.rsql.parser.ast.OrNode;
import cz.jirutka.rsql.parser.ast.RSQLOperators;
import cz.jirutka.rsql.parser.ast.RSQLVisitor;
import io.vigier.cursorpaging.jpa.Attribute;
import io.vigier.cursorpaging.jpa.AttributeResolver;
import io.vigier.cursorpaging.jpa.Filter;
import io.vigier.cursorpaging.jpa.Filters;
import io.vigier.cursorpaging.jpa.QueryElement;
import io.vigier.cursorpaging.jpa.filter.FilterType;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.springframework.core.convert.support.DefaultConversionService;

/**
 * Visitor that converts an RSQL AST into a {@link QueryElement} tree (using {@link Filters}).
 * <p>
 * All comparison operators of the default RSQL/FIQL operator set are supported: {@code ==}, {@code !=}, {@code =gt=} /
 * {@code >}, {@code =ge=} / {@code >=}, {@code =lt=} / {@code <}, {@code =le=} / {@code <=}, {@code =in=} and
 * {@code =out=}, combined with {@code ;} (and), {@code ,} (or) and parentheses for grouping.
 * <p>
 * Arguments of {@code ==} and {@code !=} on string attributes may contain {@code *} wildcards, which are translated
 * into a {@link FilterType#LIKE} / {@link FilterType#NOT_LIKE} condition (see {@link RsqlWildcards#toLikePattern(String)}).
 * <p>
 * Values are converted to the attribute's target type via {@link DefaultConversionService} (extended with common
 * temporal converters).
 * <p>
 * Comparisons of a selector with a {@link RsqlSelectorHandler} are created by the handler. Comparisons of a
 * {@link RsqlScope} are grouped (see {@link RsqlFilterFactory#withScope}) and created by the factory of the scope.
 */
class RsqlFilterVisitor implements RSQLVisitor<QueryElement, Void> {

    private static final DefaultConversionService CONVERSION_SERVICE = createConversionService();

    private static final Map<ComparisonOperator, FilterType> OPERATOR_MAP = Map.of( //
            RSQLOperators.EQUAL, FilterType.EQUAL_TO, //
            RSQLOperators.NOT_EQUAL, FilterType.NOT_EQUAL_TO, //
            RSQLOperators.IN, FilterType.EQUAL_TO, //
            RSQLOperators.NOT_IN, FilterType.NOT_EQUAL_TO, //
            RSQLOperators.GREATER_THAN, FilterType.GREATER_THAN, //
            RSQLOperators.GREATER_THAN_OR_EQUAL, FilterType.GREATER_THAN_OR_EQUAL_TO, //
            RSQLOperators.LESS_THAN, FilterType.LESS_THAN, //
            RSQLOperators.LESS_THAN_OR_EQUAL, FilterType.LESS_THAN_OR_EQUAL_TO );

    /**
     * Operators for which a {@code *} in the argument is interpreted as a wildcard.
     */
    private static final Map<ComparisonOperator, FilterType> WILDCARD_OPERATOR_MAP = Map.of( //
            RSQLOperators.EQUAL, FilterType.LIKE, //
            RSQLOperators.NOT_EQUAL, FilterType.NOT_LIKE );

    private final AttributeResolver resolver;
    private final RsqlValueConverter valueConverter;
    private final Map<String, RsqlSelectorHandler> selectorHandlers;
    private final List<RsqlScope> scopes;

    RsqlFilterVisitor( final AttributeResolver resolver ) {
        this( resolver, RsqlValueConverter.IDENTITY, Map.of(), List.of() );
    }

    RsqlFilterVisitor( final AttributeResolver resolver, final RsqlValueConverter valueConverter,
            final Map<String, RsqlSelectorHandler> selectorHandlers, final List<RsqlScope> scopes ) {
        this.resolver = resolver;
        this.valueConverter = valueConverter;
        this.selectorHandlers = selectorHandlers;
        this.scopes = scopes;
    }

    @Override
    public QueryElement visit( final AndNode node, final Void unused ) {
        return scopeOf( node ).filter( scope -> !hasSeparateGroup( scope, node ) )
                .map( scope -> toScopeFilter( scope, node ) )
                .orElseGet( () -> toAndFilter( node ) );
    }

    @Override
    public QueryElement visit( final OrNode node, final Void unused ) {
        return scopeOf( node ).map( scope -> toScopeFilter( scope, node ) )
                .orElseGet( () -> Filters.or( node.getChildren()
                        .stream()
                        .map( n -> n.accept( this ) )
                        .toList() ) );
    }

    @Override
    public QueryElement visit( final ComparisonNode node, final Void unused ) {
        final var scope = scopeOf( node );
        if ( scope.isPresent() ) {
            return toScopeFilter( scope.get(), node );
        }
        final var handler = selectorHandlers.get( node.getSelector() );
        return handler != null
               ? handler.toFilter( new RsqlComparison( node.getSelector(), node.getOperator(), node.getArguments() ) )
               : toAttributeFilter( node );
    }

    /**
     * Combines the operands of the AND which only contain comparisons of one scope into one filter of the scope. With
     * {@link RsqlScopeGrouping#PER_AND_GROUP}, an AND group of the scope gets its own filter of the scope.
     */
    private QueryElement toAndFilter( final AndNode node ) {
        final var elements = new ArrayList<QueryElement>();
        final var scoped = new LinkedHashMap<RsqlScope, List<Node>>();
        for ( final var child : node.getChildren() ) {
            final var scope = scopeOf( child );
            if ( scope.isEmpty() ) {
                elements.add( child.accept( this ) );
            } else if ( isSeparateGroup( scope.get(), child ) ) {
                elements.add( toScopeFilter( scope.get(), child ) );
            } else {
                scoped.computeIfAbsent( scope.get(), s -> new ArrayList<>() )
                        .add( child );
            }
        }
        scoped.forEach( ( scope, nodes ) -> elements.add(
                toScopeFilter( scope, nodes.size() == 1 ? nodes.getFirst() : new AndNode( nodes ) ) ) );
        return Filters.and( elements );
    }

    private static boolean hasSeparateGroup( final RsqlScope scope, final AndNode node ) {
        return node.getChildren()
                .stream()
                .anyMatch( child -> isSeparateGroup( scope, child ) );
    }

    /**
     * An operand of an AND (of the scope) which is an AND itself, i.e. a group in parentheses.
     */
    private static boolean isSeparateGroup( final RsqlScope scope, final Node child ) {
        return scope.separatesAndGroups() && child instanceof AndNode;
    }

    /**
     * Find the scope which contains all comparisons of the node.
     */
    private Optional<RsqlScope> scopeOf( final Node node ) {
        final var selectors = selectors( node ).toList();
        return scopes.stream()
                .filter( scope -> selectors.stream()
                        .allMatch( scope::contains ) )
                .findFirst();
    }

    private static Stream<String> selectors( final Node node ) {
        return node instanceof final LogicalNode logical ? logical.getChildren()
                .stream()
                .flatMap( RsqlFilterVisitor::selectors )
                                                         : Stream.of( ((ComparisonNode) node).getSelector() );
    }

    private static QueryElement toScopeFilter( final RsqlScope scope, final Node node ) {
        return scope.wrapper()
                .apply( scope.factory()
                        .toFilter( stripPrefix( scope, node ) ) );
    }

    private static Node stripPrefix( final RsqlScope scope, final Node node ) {
        if ( node instanceof final AndNode and ) {
            return new AndNode( and.getChildren()
                    .stream()
                    .map( n -> stripPrefix( scope, n ) )
                    .toList() );
        }
        if ( node instanceof final OrNode or ) {
            return new OrNode( or.getChildren()
                    .stream()
                    .map( n -> stripPrefix( scope, n ) )
                    .toList() );
        }
        final var comparison = (ComparisonNode) node;
        return new ComparisonNode( comparison.getOperator(), scope.strip( comparison.getSelector() ),
                comparison.getArguments() );
    }

    private QueryElement toAttributeFilter( final ComparisonNode node ) {
        final var filterType = OPERATOR_MAP.get( node.getOperator() );
        if ( filterType == null ) {
            throw new UnsupportedOperationException( "Operator not supported: " + node.getOperator()
                    .getSymbol() );
        }
        final var attribute = resolver.resolve( node.getSelector() );

        if ( attribute.type() == String.class && WILDCARD_OPERATOR_MAP.containsKey( node.getOperator() ) ) {
            return wildcardAwareFilter( node, attribute, filterType );
        }

        final var arguments = node.getArguments()
                .stream()
                .map( argument -> valueConverter.convert( attribute, argument ) )
                .toList();
        final var values = convertValues( arguments, attribute.type() );
        return Filter.create( b -> b.attribute( attribute )
                .type( filterType )
                .values( values ) );
    }

    /**
     * Creates the filter for an {@code ==} / {@code !=} comparison on a string attribute: if any argument contains an
     * unescaped {@code *}, a {@code LIKE} / {@code NOT LIKE} filter is created, otherwise the plain comparison is kept
     * and only the {@code \*} escape sequences are resolved.
     */
    private QueryElement wildcardAwareFilter( final ComparisonNode node, final Attribute attribute,
            final FilterType filterType ) {
        final var arguments = node.getArguments();
        if ( arguments.stream()
                .anyMatch( RsqlWildcards::containsWildcard ) ) {
            final var patterns = arguments.stream()
                    .map( RsqlWildcards::toLikePattern )
                    .toList();
            return Filter.create( b -> b.attribute( attribute )
                    .type( WILDCARD_OPERATOR_MAP.get( node.getOperator() ) )
                    .values( patterns ) );
        }
        final var values = arguments.stream()
                .map( RsqlWildcards::unescapeWildcard )
                .map( argument -> valueConverter.convert( attribute, argument ) )
                .toList();
        return Filter.create( b -> b.attribute( attribute )
                .type( filterType )
                .values( values ) );
    }

    private static List<? extends Comparable<?>> convertValues( final List<String> arguments,
            final Class<? extends Comparable<?>> targetType ) {
        if ( targetType == String.class ) {
            return arguments;
        }
        return arguments.stream()
                .map( v -> (Comparable<?>) CONVERSION_SERVICE.convert( v, (Class<?>) targetType ) )
                .toList();
    }

    private static DefaultConversionService createConversionService() {
        final var service = new DefaultConversionService();
        service.addConverter( String.class, Instant.class, Instant::parse );
        return service;
    }
}
