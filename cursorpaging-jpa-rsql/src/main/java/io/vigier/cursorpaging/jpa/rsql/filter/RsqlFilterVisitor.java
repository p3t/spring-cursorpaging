package io.vigier.cursorpaging.jpa.rsql.filter;

import cz.jirutka.rsql.parser.ast.AndNode;
import cz.jirutka.rsql.parser.ast.ComparisonNode;
import cz.jirutka.rsql.parser.ast.LogicalNode;
import cz.jirutka.rsql.parser.ast.Node;
import cz.jirutka.rsql.parser.ast.OrNode;
import cz.jirutka.rsql.parser.ast.RSQLVisitor;
import io.vigier.cursorpaging.jpa.Attribute;
import io.vigier.cursorpaging.jpa.AttributeResolver;
import io.vigier.cursorpaging.jpa.FilterRule;
import io.vigier.cursorpaging.jpa.Filters;
import io.vigier.cursorpaging.jpa.QueryElement;
import io.vigier.cursorpaging.jpa.filter.FilterType;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Visitor that converts an RSQL AST into a {@link QueryElement} tree (using {@link Filters}).
 * <p>
 * All comparison operators of the default RSQL/FIQL operator set are supported: {@code ==}, {@code !=}, {@code =gt=} /
 * {@code >}, {@code =ge=} / {@code >=}, {@code =lt=} / {@code <}, {@code =le=} / {@code <=}, {@code =in=} and
 * {@code =out=}, combined with {@code ;} (and), {@code ,} (or) and parentheses for grouping.
 * <p>
 * Arguments of {@code ==} and {@code !=} on string attributes may contain {@code *} wildcards, which are translated
 * into a {@link FilterType#LIKE_ESCAPED} / {@link FilterType#NOT_LIKE_ESCAPED} condition (see {@link RsqlWildcards#toLikePattern(String)}).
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
    /**
     * The allowed selectors, or {@code null} if all attribute paths are allowed.
     */
    private final RsqlSelectors selectors;
    private final Supplier<List<String>> supportedSelectors;
    /**
     * Creates the filters of paths through collections, or {@code null} if not supported.
     */
    private final RsqlCollectionPaths collectionPaths;

    RsqlFilterVisitor( final AttributeResolver resolver ) {
        this( resolver, RsqlValueConverter.IDENTITY, Map.of(), List.of(), null, List::of, null );
    }

    RsqlFilterVisitor( final AttributeResolver resolver, final RsqlValueConverter valueConverter,
            final Map<String, RsqlSelectorHandler> selectorHandlers, final List<RsqlScope> scopes,
            final RsqlSelectors selectors, final Supplier<List<String>> supportedSelectors,
            final RsqlCollectionPaths collectionPaths ) {
        this.collectionPaths = collectionPaths;
        this.resolver = resolver;
        this.valueConverter = valueConverter;
        this.selectorHandlers = selectorHandlers;
        this.scopes = scopes;
        this.selectors = selectors;
        this.supportedSelectors = supportedSelectors;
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
        return handler != null ? toHandlerFilter( handler, node ) : toAttributeFilter( node );
    }

    /**
     * The filter of the handler. An {@link IllegalArgumentException} of the handler becomes a
     * {@link RsqlInvalidValueException}.
     */
    private static QueryElement toHandlerFilter( final RsqlSelectorHandler handler, final ComparisonNode node ) {
        final var comparison = new RsqlComparison( node.getSelector(), node.getOperator(), node.getArguments() );
        try {
            return handler.toFilter( comparison );
        } catch ( final RsqlException e ) {
            throw e;
        } catch ( final IllegalArgumentException e ) {
            throw new RsqlInvalidValueException( comparison.selector(), String.join( ",", comparison.arguments() ),
                    e.getMessage(), e );
        }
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

    /**
     * The selectors of all comparisons of the node.
     */
    static Stream<String> selectors( final Node node ) {
        return node instanceof final LogicalNode logical ? logical.getChildren()
                .stream()
                .flatMap( RsqlFilterVisitor::selectors )
                                                         : Stream.of( ((ComparisonNode) node).getSelector() );
    }

    private QueryElement toScopeFilter( final RsqlScope scope, final Node node ) {
        final QueryElement filter;
        try {
            filter = scope.factory()
                    .toFilter( stripPrefix( scope, node ) );
        } catch ( final RsqlUnsupportedSelectorException e ) {
            throw e.withPrefix( scope.prefix(), supportedSelectors.get() );
        } catch ( final RsqlInvalidValueException e ) {
            throw e.withPrefix( scope.prefix() );
        } catch ( final RsqlUnsupportedOperatorException e ) {
            throw e.withPrefix( scope.prefix() );
        }
        return scope.wrapper()
                .apply( filter );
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
        final var selector = node.getSelector();
        final var comparison = new RsqlComparison( selector, node.getOperator(), node.getArguments() );
        RsqlComparisonFilters.requireSupported( comparison );
        final var target = target( selector );
        if ( target.paths()
                .size() > 1 ) {
            return toAnyOfFilter( comparison, target );
        }
        final var collectionFilter = toCollectionFilter( comparison, target );
        if ( collectionFilter.isPresent() ) {
            return collectionFilter.get();
        }
        return RsqlComparisonFilters.toFilter( comparison, resolve( selector, target.path(), target.ignoreCase() ),
                valueConverter );
    }

    /**
     * The target of the selector: the allowed selector, if the selectors are restricted, otherwise the attribute path
     * with the name of the selector.
     */
    private RsqlSelectors.Target target( final String selector ) {
        if ( selectors == null ) {
            return new RsqlSelectors.Target( selector, false );
        }
        return selectors.target( selector )
                .orElseThrow( () -> new RsqlUnsupportedSelectorException( selector, supportedSelectors.get() ) );
    }

    /**
     * The filter of a path through a collection, see {@link RsqlCollectionPaths}.
     */
    private Optional<QueryElement> toCollectionFilter( final RsqlComparison comparison,
            final RsqlSelectors.Target target ) {
        if ( collectionPaths == null ) {
            return Optional.empty();
        }
        try {
            return collectionPaths.toFilter( comparison, target.path(), target.ignoreCase(), valueConverter );
        } catch ( final RsqlException e ) {
            throw e;
        } catch ( final IllegalArgumentException e ) {
            throw new RsqlUnsupportedSelectorException( comparison.selector(), supportedSelectors.get(), e );
        }
    }

    /**
     * The filter of a selector with several paths (see {@link RsqlSelectors#anyOf(String, String...)}): any path
     * matches; negated: no path matches, and at least one path is not {@code null}. The matches of the paths are
     * guarded by a not-{@code null} condition, so they are never {@code null} in SQL and can be negated.
     */
    private QueryElement toAnyOfFilter( final RsqlComparison comparison, final RsqlSelectors.Target target ) {
        final var positive = comparison.isNegated() ? comparison.negate() : comparison;
        final var notNull = new ArrayList<QueryElement>();
        final var matches = new ArrayList<QueryElement>();
        for ( final var path : target.paths() ) {
            final var attribute = resolve( comparison.selector(), path, target.ignoreCase() );
            final var isNotNull = FilterRule.of( qb -> qb.cb()
                    .not( qb.isNull( attribute ) ) );
            notNull.add( isNotNull );
            matches.add( Filters.and( isNotNull, positive.toFilter( attribute, valueConverter ) ) );
        }
        final var anyMatch = Filters.or( matches );
        if ( !comparison.isNegated() ) {
            return anyMatch;
        }
        return Filters.and( Filters.or( notNull ), FilterRule.of( qb -> qb.cb()
                .not( anyMatch.toPredicate( qb ) ) ) );
    }

    /**
     * Resolve the attribute path of the selector. An {@link IllegalArgumentException} of the resolver (e.g. of the JPA
     * metamodel) becomes a {@link RsqlUnsupportedSelectorException}.
     */
    private Attribute resolve( final String selector, final String path, final boolean ignoreCase ) {
        final Attribute attribute;
        try {
            attribute = resolver.resolve( path );
        } catch ( final RsqlException e ) {
            throw e;
        } catch ( final IllegalArgumentException e ) {
            throw new RsqlUnsupportedSelectorException( selector, supportedSelectors.get(), e );
        }
        return ignoreCase ? attribute.withIgnoreCase() : attribute;
    }
}
