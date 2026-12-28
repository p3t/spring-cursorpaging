package io.vigier.cursorpaging.jpa.rsql.filter;

import cz.jirutka.rsql.parser.ast.AndNode;
import cz.jirutka.rsql.parser.ast.ComparisonNode;
import cz.jirutka.rsql.parser.ast.ComparisonOperator;
import cz.jirutka.rsql.parser.ast.LogicalNode;
import cz.jirutka.rsql.parser.ast.LogicalOperator;
import cz.jirutka.rsql.parser.ast.Node;
import cz.jirutka.rsql.parser.ast.OrNode;
import cz.jirutka.rsql.parser.ast.RSQLOperators;
import cz.jirutka.rsql.parser.ast.RSQLVisitor;
import io.vigier.cursorpaging.jpa.Attribute;
import io.vigier.cursorpaging.jpa.AttributeResolver;
import io.vigier.cursorpaging.jpa.CollectionElementSegment;
import io.vigier.cursorpaging.jpa.Filter;
import io.vigier.cursorpaging.jpa.Filters;
import io.vigier.cursorpaging.jpa.MapEntrySegment;
import io.vigier.cursorpaging.jpa.QueryElement;
import io.vigier.cursorpaging.jpa.filter.FilterType;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.core.convert.support.DefaultConversionService;

/**
 * Visitor that converts an RSQL AST into a {@link QueryElement} tree (using {@link Filters}).
 * <p>
 * All comparison operators of the default RSQL/FIQL operator set are supported: {@code ==}, {@code !=}, {@code =gt=} /
 * {@code >}, {@code =ge=} / {@code >=}, {@code =lt=} / {@code <}, {@code =le=} / {@code <=}, {@code =in=} and
 * {@code =out=}, combined with {@code ;} (and), {@code ,} (or) and parentheses for grouping.
 * <p>
 * Arguments of {@code ==} and {@code !=} on string attributes may contain {@code *} wildcards, which are translated
 * into a {@link FilterType#LIKE} / {@link FilterType#NOT_LIKE} condition (see {@link #toLikePattern(String)}).
 * <p>
 * Values are converted to the attribute's target type via {@link DefaultConversionService} (extended with common
 * temporal converters).
 */
class RsqlFilterVisitor implements RSQLVisitor<QueryElement, Void> {

    private static final DefaultConversionService CONVERSION_SERVICE = createConversionService();

    private static final char WILDCARD = '*';
    private static final char ESCAPE = '\\';
    private static final char SQL_WILDCARD = '%';
    private static final char SQL_SINGLE_CHAR_WILDCARD = '_';
    private static final String ESCAPED_WILDCARD = "" + ESCAPE + WILDCARD;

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

    RsqlFilterVisitor( final AttributeResolver resolver ) {
        this( resolver, RsqlValueConverter.IDENTITY );
    }

    RsqlFilterVisitor( final AttributeResolver resolver, final RsqlValueConverter valueConverter ) {
        this.resolver = resolver;
        this.valueConverter = valueConverter;
    }

    @Override
    public QueryElement visit( final AndNode node, final Void unused ) {
        return new Translation( node ).translate();
    }

    @Override
    public QueryElement visit( final OrNode node, final Void unused ) {
        return new Translation( node ).translate();
    }

    @Override
    public QueryElement visit( final ComparisonNode node, final Void unused ) {
        return new Translation( node ).translate();
    }

    /**
     * Creates the filter of a comparison.
     *
     * @param node      the comparison
     * @param full      the resolved attribute of the plain selector (from the root entity), used for the value
     *                  conversion
     * @param attribute the attribute of the filter (relative to the base of the comparison)
     * @return the filter
     */
    private QueryElement createFilter( final ComparisonNode node, final Attribute full, final Attribute attribute ) {
        final var filterType = OPERATOR_MAP.get( node.getOperator() );
        if ( filterType == null ) {
            throw new UnsupportedOperationException( "Operator not supported: " + node.getOperator()
                    .getSymbol() );
        }
        if ( attribute.type() == String.class && WILDCARD_OPERATOR_MAP.containsKey( node.getOperator() ) ) {
            return wildcardAwareFilter( node, full, attribute, filterType );
        }

        final var arguments = node.getArguments()
                .stream()
                .map( argument -> valueConverter.convert( full, argument ) )
                .toList();
        final var values = convertValues( arguments, attribute.type() );
        return Filter.create( b -> b.attribute( attribute )
                .type( filterType )
                .values( values ) );
    }

    /**
     * The translation of one expression: a pre-pass collects the element variables of the comparisons and the variables
     * used within each subtree, then the filters are created top down.
     * <p>
     * A variable is bound at the smallest subtree which contains all comparisons with the variable: the operands of
     * that subtree which use the variable are combined and wrapped into an element filter ({@code EXISTS}), the others
     * are kept outside. Within an element filter, the attributes are relative to the element; comparisons on an
     * enclosing scope (e.g. the root entity) are wrapped into {@link Filters#outer(int, QueryElement)}.
     */
    private final class Translation {

        private final Node root;
        private final Map<ComparisonNode, Comparison> comparisons = new IdentityHashMap<>();
        /**
         * The variables used within the subtree of a node, in the order of their first occurrence.
         */
        private final Map<Node, Set<Selector.Variable>> usages = new IdentityHashMap<>();

        private Translation( final Node root ) {
            this.root = root;
        }

        QueryElement translate() {
            collect( root );
            return build( root, List.of() );
        }

        // -- pre-pass --

        private Set<Selector.Variable> collect( final Node node ) {
            final Set<Selector.Variable> used = new LinkedHashSet<>();
            if ( node instanceof final ComparisonNode cn ) {
                final var comparison = Comparison.of( cn, resolver );
                comparisons.put( cn, comparison );
                used.addAll( comparison.selector().variables() );
            } else if ( node instanceof final LogicalNode ln ) {
                ln.getChildren().forEach( c -> used.addAll( collect( c ) ) );
            }
            usages.put( node, used );
            return used;
        }

        // -- creation of the filters --

        /**
         * Creates the query element of the node.
         *
         * @param node  the node
         * @param scope the variables bound by the enclosing element filters, from the outermost to the innermost
         * @return the query element
         */
        private QueryElement build( final Node node, final List<Selector.Variable> scope ) {
            final var toBind = variablesToBind( node, scope );
            if ( node instanceof final ComparisonNode cn ) {
                return bindLeaf( cn, toBind, scope );
            }
            final var logical = (LogicalNode) node;
            final var op = logical.getOperator();
            final var elements = bind( op, logical.getChildren(), toBind, scope );
            if ( elements.size() == 1 ) {
                return elements.getFirst(); // all operands are within one element filter
            }
            return op == LogicalOperator.AND ? Filters.and( elements ) : Filters.or( elements );
        }

        /**
         * The variables which are bound at the node: used in the subtree, not yet bound, and used by several operands
         * (or the node is a comparison). The parent variables come first.
         */
        private List<Selector.Variable> variablesToBind( final Node node, final List<Selector.Variable> scope ) {
            return usages.get( node )
                    .stream()
                    .filter( a -> !scope.contains( a ) )
                    .filter( a -> !( node instanceof final LogicalNode ln ) || ln.getChildren()
                            .stream()
                            .filter( c -> usages.get( c ).contains( a ) )
                            .count() > 1 )
                    .sorted( Comparator.comparingInt( Selector.Variable::depth ) )
                    .toList();
        }

        private QueryElement bindLeaf( final ComparisonNode node, final List<Selector.Variable> toBind,
                final List<Selector.Variable> scope ) {
            final List<Selector.Variable> innerScope = new ArrayList<>( scope );
            innerScope.addAll( toBind );
            QueryElement result = comparison( node, innerScope );
            for ( int i = toBind.size() - 1; i >= 0; i-- ) {
                result = wrap( toBind.get( i ), result, innerScope.subList( 0, scope.size() + i ) );
            }
            return result;
        }

        /**
         * Binds the variables to the operands of a logical node: the operands which use the first variable are combined
         * and wrapped into its element filter, the others stay outside. An operand which does not use the variable is
         * only moved into its element filter if it shares another variable with the operands within, and if this does
         * not change the meaning ({@code EXISTS} within AND, {@code ALL} within OR).
         *
         * @return the query elements to be combined with the operator, in the order of the operands
         */
        private List<QueryElement> bind( final LogicalOperator op, final List<Node> children,
                final List<Selector.Variable> variables, final List<Selector.Variable> scope ) {
            final Map<Node, QueryElement> results = new IdentityHashMap<>();
            bind( op, children, variables, scope, results );
            final List<QueryElement> elements = new ArrayList<>();
            // each group of operands is represented by its first operand
            children.stream().filter( results::containsKey ).forEach( c -> elements.add( results.get( c ) ) );
            return elements;
        }

        private void bind( final LogicalOperator op, final List<Node> children, final List<Selector.Variable> variables,
                final List<Selector.Variable> scope, final Map<Node, QueryElement> results ) {
            if ( variables.isEmpty() ) {
                children.forEach( c -> results.put( c, build( c, scope ) ) );
                return;
            }
            final var variable = variables.getFirst();
            final var rest = variables.subList( 1, variables.size() );
            final List<Node> group = new ArrayList<>( usersOf( children, variable ) );
            boolean changed = true;
            while ( changed ) {
                changed = false;
                for ( final var other : rest ) {
                    if ( isUsed( group, other ) && isUsed( others( children, group ), other ) ) {
                        if ( !isJoint( variable, op ) ) {
                            throw new IllegalArgumentException( ( "Element variables %s and %s cannot be bound "
                                    + "unambiguously within %s, use parentheses or other variables" ).formatted(
                                    variable.key(), other.key(), op ) );
                        }
                        usersOf( children, other ).stream()
                                .filter( c -> !group.contains( c ) )
                                .forEach( group::add );
                        changed = true;
                    }
                }
            }
            group.sort( Comparator.comparingInt( children::indexOf ) );
            final var inner = rest.stream().filter( a -> isUsed( group, a ) ).toList();
            final var outer = rest.stream().filter( a -> !inner.contains( a ) ).toList();

            final List<Selector.Variable> innerScope = new ArrayList<>( scope );
            innerScope.add( variable );
            final var innerElements = bind( op, group, inner, innerScope );
            final QueryElement combined = innerElements.size() == 1 ? innerElements.getFirst()
                    : op == LogicalOperator.AND ? Filters.and( innerElements ) : Filters.or( innerElements );
            results.put( group.getFirst(), wrap( variable, combined, scope ) );

            bind( op, others( children, group ), outer, scope, results );
        }

        /**
         * Can operands which do not use the variable be moved into its element filter without changing the meaning:
         * {@code EXISTS x (P(x) AND Q) = EXISTS x P(x) AND Q} and {@code ALL x (P(x) OR Q) = ALL x P(x) OR Q}.
         */
        private static boolean isJoint( final Selector.Variable variable, final LogicalOperator op ) {
            return variable.every() ? op == LogicalOperator.OR : op == LogicalOperator.AND;
        }

        private List<Node> usersOf( final List<Node> children, final Selector.Variable variable ) {
            return children.stream().filter( c -> usages.get( c ).contains( variable ) ).toList();
        }

        private boolean isUsed( final List<Node> nodes, final Selector.Variable variable ) {
            return nodes.stream().anyMatch( c -> usages.get( c ).contains( variable ) );
        }

        private static List<Node> others( final List<Node> children, final List<Node> group ) {
            return children.stream().filter( c -> !group.contains( c ) ).toList();
        }

        /**
         * Wraps the element into the element filter of the variable.
         *
         * @param variable the variable
         * @param element  the element, relative to the element of the variable
         * @param scope    the scope the element filter is created in (without the variable)
         * @return the element filter, wrapped into an outer filter if the parent of the variable is not the innermost
         * scope
         */
        private QueryElement wrap( final Selector.Variable variable, final QueryElement element,
                final List<Selector.Variable> scope ) {
            final var collection = collectionOf( variable );
            final QueryElement filter = variable.every() ? Filters.allMatch( collection, element )
                                                      : Filters.anyMatch( collection, element );
            return outer( levels( scope, variable.parent() ), filter );
        }

        /**
         * The collection of the variable, relative to the element of the parent variable (or the root).
         */
        private Attribute collectionOf( final Selector.Variable variable ) {
            final var full = comparisons.values()
                    .stream()
                    .filter( c -> c.selector().variables().contains( variable ) )
                    .findFirst()
                    .orElseThrow()
                    .attribute();
            return new Attribute(
                    List.copyOf( full.attributes().subList( variable.collectionStart(), variable.segmentIndex() + 1 ) ) );
        }

        private QueryElement comparison( final ComparisonNode node, final List<Selector.Variable> scope ) {
            final var comparison = comparisons.get( node );
            final var variables = comparison.selector().variables();
            final var base = variables.isEmpty() ? null : variables.getLast();
            final var attribute = base == null ? comparison.attribute()
                                               : comparison.attribute().subPath( base.segmentIndex() + 1 );
            return outer( levels( scope, base ), createFilter( node, comparison.attribute(), attribute ) );
        }

        /**
         * The number of scopes between the innermost scope and the base (a variable, or {@code null} for the root).
         */
        private static int levels( final List<Selector.Variable> scope, final Selector.Variable base ) {
            final var baseIndex = base == null ? 0 : scope.indexOf( base ) + 1;
            if ( base != null && baseIndex == 0 ) {
                throw new IllegalStateException( "Variable %s is not bound".formatted( base.key() ) );
            }
            return scope.size() - baseIndex;
        }

        private static QueryElement outer( final int levels, final QueryElement element ) {
            return levels > 0 ? Filters.outer( levels, element ) : element;
        }
    }

    /**
     * A comparison with its parsed selector and the resolved attribute of the plain selector.
     */
    private record Comparison( Selector selector, Attribute attribute ) {

        static Comparison of( final ComparisonNode node, final AttributeResolver resolver ) {
            final var selector = Selector.parse( node.getSelector() );
            if ( !selector.hasVariables() ) {
                return new Comparison( selector, resolver.resolve( node.getSelector() ) );
            }
            final var attribute = resolver.resolve( selector.plain() );
            selector.variables().forEach( a -> validate( selector, attribute, a ) );
            return new Comparison( selector, attribute );
        }

        /**
         * The resolved path must keep the segments of the selector up to the one with the variable, which must be a
         * collection.
         */
        private static void validate( final Selector selector, final Attribute attribute,
                final Selector.Variable variable ) {
            final var segments = attribute.attributes();
            final var index = variable.segmentIndex();
            for ( int i = 0; i <= index; i++ ) {
                if ( i >= segments.size() || segments.get( i ) instanceof MapEntrySegment || !segments.get( i )
                        .name()
                        .equals( selector.segments().get( i ).name() ) ) {
                    throw new IllegalArgumentException(
                            "Invalid selector %s: a variable is only allowed on a collection of the attribute path".formatted(
                                    selector ) );
                }
            }
            final var collection = segments.get( index );
            if ( !collection.isCollection() ) {
                throw new IllegalArgumentException(
                        "Invalid selector %s: %s is no collection, a variable is only allowed on a collection".formatted(
                                selector, collection.name() ) );
            }
            if ( index == segments.size() - 1 && !( collection instanceof CollectionElementSegment ) ) {
                throw new IllegalArgumentException(
                        "Invalid selector %s: an attribute of the element of %s is missing".formatted( selector,
                                collection.name() ) );
            }
        }
    }

    /**
     * Creates the filter for an {@code ==} / {@code !=} comparison on a string attribute: if any argument contains an
     * unescaped {@code *}, a {@code LIKE} / {@code NOT LIKE} filter is created, otherwise the plain comparison is kept
     * and only the {@code \*} escape sequences are resolved.
     */
    private QueryElement wildcardAwareFilter( final ComparisonNode node, final Attribute full,
            final Attribute attribute, final FilterType filterType ) {
        final var arguments = node.getArguments();
        if ( arguments.stream()
                .anyMatch( RsqlFilterVisitor::containsWildcard ) ) {
            final var patterns = arguments.stream()
                    .map( RsqlFilterVisitor::toLikePattern )
                    .toList();
            return Filter.create( b -> b.attribute( attribute )
                    .type( WILDCARD_OPERATOR_MAP.get( node.getOperator() ) )
                    .values( patterns ) );
        }
        final var values = arguments.stream()
                .map( RsqlFilterVisitor::unescapeWildcard )
                .map( argument -> valueConverter.convert( full, argument ) )
                .toList();
        return Filter.create( b -> b.attribute( attribute )
                .type( filterType )
                .values( values ) );
    }

    /**
     * Checks whether the argument contains at least one unescaped {@code *}.
     */
    @SuppressWarnings( "java:S127" ) // increment in loop unavoidable
    private static boolean containsWildcard( final String argument ) {
        for ( int i = 0; i < argument.length(); i++ ) {
            final var c = argument.charAt( i );
            if ( c == ESCAPE && i + 1 < argument.length() && argument.charAt( i + 1 ) == WILDCARD ) {
                i++; // skip the escaped wildcard
            } else if ( c == WILDCARD ) {
                return true;
            }
        }
        return false;
    }

    /**
     * Replaces the escape sequence {@code \*} by a literal {@code *}. All other backslashes are left untouched.
     *
     * @param argument the RSQL argument
     * @return the argument without wildcard escapes
     */
    private static String unescapeWildcard( final String argument ) {
        return argument.contains( ESCAPED_WILDCARD ) ? argument.replace( ESCAPED_WILDCARD, String.valueOf( WILDCARD ) )
                                                     : argument;
    }

    /**
     * Translates an RSQL argument into an SQL {@code LIKE} pattern: an unescaped {@code *} becomes {@code %}, a
     * {@code \*} becomes a literal {@code *}. The SQL special characters {@code %}, {@code _} and {@code \} are
     * escaped with {@code \} (the escape character used by {@code CriteriaQueryBuilder#isLike}), so they match
     * literally.
     *
     * @param argument the RSQL argument
     * @return the LIKE pattern
     */
    @SuppressWarnings( "java:S127" ) // increment in loop unavoidable
    private static String toLikePattern( final String argument ) {
        final var pattern = new StringBuilder( argument.length() );
        for ( int i = 0; i < argument.length(); i++ ) {
            final var c = argument.charAt( i );
            if ( c == ESCAPE && i + 1 < argument.length() && argument.charAt( i + 1 ) == WILDCARD ) {
                pattern.append( argument.charAt( ++i ) );
            } else if ( c == WILDCARD ) {
                pattern.append( SQL_WILDCARD );
            } else if ( c == SQL_WILDCARD || c == SQL_SINGLE_CHAR_WILDCARD || c == ESCAPE ) {
                pattern.append( ESCAPE ).append( c );
            } else {
                pattern.append( c );
            }
        }
        return pattern.toString();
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
