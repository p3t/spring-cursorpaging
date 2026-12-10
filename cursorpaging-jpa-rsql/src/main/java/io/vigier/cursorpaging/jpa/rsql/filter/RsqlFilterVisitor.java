package io.vigier.cursorpaging.jpa.rsql.filter;

import cz.jirutka.rsql.parser.ast.AndNode;
import cz.jirutka.rsql.parser.ast.ComparisonNode;
import cz.jirutka.rsql.parser.ast.LogicalNode;
import cz.jirutka.rsql.parser.ast.Node;
import cz.jirutka.rsql.parser.ast.OrNode;
import cz.jirutka.rsql.parser.ast.RSQLVisitor;
import io.vigier.cursorpaging.jpa.Attribute;
import io.vigier.cursorpaging.jpa.AttributeResolver;
import io.vigier.cursorpaging.jpa.Filters;
import io.vigier.cursorpaging.jpa.QueryElement;
import io.vigier.cursorpaging.jpa.filter.FilterType;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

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
 * Values are converted to the attribute's target type (see {@link RsqlComparison#toFilter(Attribute, RsqlValueConverter)}).
 * <p>
 * Comparisons of a selector with a {@link RsqlSelectorHandler} are created by the handler. Comparisons of a
 * {@link RsqlScope} are grouped (see {@link RsqlFilterFactory#withScope}) and created by the factory of the scope.
 */
class RsqlFilterVisitor implements RSQLVisitor<QueryElement, Void> {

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
        final var comparison = new RsqlComparison( node.getSelector(), node.getOperator(), node.getArguments() );
        RsqlComparisonFilters.requireSupported( comparison );
        return RsqlComparisonFilters.toFilter( comparison, resolver.resolve( node.getSelector() ), valueConverter );
    }
}
