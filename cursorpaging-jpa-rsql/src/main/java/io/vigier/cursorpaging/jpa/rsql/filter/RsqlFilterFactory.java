package io.vigier.cursorpaging.jpa.rsql.filter;

import cz.jirutka.rsql.parser.RSQLParser;
import cz.jirutka.rsql.parser.RSQLParserException;
import cz.jirutka.rsql.parser.ast.Node;
import io.vigier.cursorpaging.jpa.AttributeResolver;
import io.vigier.cursorpaging.jpa.Filters;
import io.vigier.cursorpaging.jpa.QueryElement;
import io.vigier.cursorpaging.jpa.impl.JpaMetamodelAttributeResolver;
import jakarta.persistence.EntityManager;
import jakarta.persistence.metamodel.ManagedType;
import jakarta.persistence.metamodel.Metamodel;
import jakarta.persistence.metamodel.PluralAttribute;
import jakarta.persistence.metamodel.Type;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import lombok.AccessLevel;
import lombok.Builder;

/**
 * Factory for creating a filter from an RSQL/FIQL expression.
 * <p>
 * The complete default operator set of the underlying rsql-parser is supported: {@code ==}, {@code !=},
 * {@code =gt=} / {@code >}, {@code =ge=} / {@code >=}, {@code =lt=} / {@code <}, {@code =le=} / {@code <=},
 * {@code =in=} and {@code =out=}, combined with {@code ;} (and), {@code ,} (or) and parentheses for grouping.
 * Additionally, {@code *} wildcards in the arguments of {@code ==} and {@code !=} on string attributes are
 * translated into {@code LIKE} / {@code NOT LIKE} conditions.
 * <p>
 * Selectors are resolved via the JPA metamodel: dotted paths follow embedded and related attributes, and the segments
 * after a map attribute with basic values address the value of a map entry (e.g. {@code labels.color==red}).
 * A {@link RsqlValueConverter} (see {@link #withValueConverter(RsqlValueConverter)}) can normalize the arguments, and
 * {@link #withAttributeResolver(UnaryOperator)} can restrict or map the selectors.
 * <p>
 * Selectors which do not map to one attribute path can be added with
 * {@link #withSelector(String, RsqlSelectorHandler)} (e.g. a subquery), and
 * {@link #withScope(String, RsqlFilterFactory, UnaryOperator)} parses the comparisons with a prefix for another
 * entity. {@link #withCollectionScope(String, String)} does this for the elements of a collection attribute, with an
 * {@code EXISTS} subquery (all conditions on one element of the collection).
 *
 * @see <a href="https://github.com/jirutka/rsql-parser">rsql-parser</a>
 */
@Builder( toBuilder = true, access = AccessLevel.PRIVATE )
public final class RsqlFilterFactory<T> {

    /**
     * The default name of the filter rules (see {@link #toFilterRule(String)}).
     */
    public static final String DEFAULT_FILTER_RULE_NAME = "RSQL";

    private static final RSQLParser PARSER = new RSQLParser();

    private final Metamodel metamodel;
    private final ManagedType<T> rootType;
    private final AttributeResolver attributeResolver;
    private final RsqlValueConverter valueConverter;
    private final Map<String, RsqlSelectorHandler> selectorHandlers;
    private final List<RsqlScope> scopes;
    /**
     * The allowed selectors, or {@code null} if all attribute paths are allowed.
     */
    private final RsqlSelectors selectors;
    /**
     * The maximum number of comparisons, {@code 0} for no limit.
     */
    private final int maxComparisons;
    private final String filterRuleName;

    public static <T> RsqlFilterFactory<T> of( final EntityManager entityManager, final ManagedType<T> rootType ) {
        return of( entityManager.getMetamodel(), rootType );
    }

    private static <T> RsqlFilterFactory<T> of( final Metamodel metamodel, final ManagedType<T> rootType ) {
        return RsqlFilterFactory.<T>builder()
                .metamodel( metamodel )
                .rootType( rootType )
                .attributeResolver( new JpaMetamodelAttributeResolver( metamodel, rootType ) )
                .valueConverter( RsqlValueConverter.IDENTITY )
                .selectorHandlers( Map.of() )
                .scopes( List.of() )
                .filterRuleName( DEFAULT_FILTER_RULE_NAME )
                .build();
    }

    public static <T> RsqlFilterFactory<T> of( final EntityManager entityManager, final Class<T> entityType ) {
        return  RsqlFilterFactory.of( entityManager, entityManager.getMetamodel().managedType( entityType ) );
    }

    /**
     * Create a copy of this factory which converts the arguments of comparisons with the given converter.
     *
     * @param valueConverter the converter for the raw arguments
     * @return a new factory
     */
    public RsqlFilterFactory<T> withValueConverter( final RsqlValueConverter valueConverter ) {
        return toBuilder().valueConverter( valueConverter )
                .scopes( scopes.stream()
                        .map( scope -> scope.withValueConverter( valueConverter ) )
                        .toList() )
                .build();
    }

    /**
     * Create a copy of this factory with a customized attribute resolver, e.g. to allow only some selectors or to map
     * aliases to attribute paths. The customizer gets the current resolver (by default a
     * {@link JpaMetamodelAttributeResolver}) and returns the resolver to use.
     *
     * @param customizer function which creates the new resolver from the current one
     * @return a new factory
     */
    public RsqlFilterFactory<T> withAttributeResolver( final UnaryOperator<AttributeResolver> customizer ) {
        return toBuilder().attributeResolver( customizer.apply( attributeResolver ) )
                .build();
    }

    /**
     * Create a copy of this factory which creates the filter of a selector with the given handler, instead of
     * resolving the selector to an attribute. The value converter is not applied to the arguments.
     *
     * @param selector the selector, e.g. {@code tag}
     * @param handler  creates the filter for a comparison of the selector
     * @return a new factory
     */
    public RsqlFilterFactory<T> withSelector( final String selector, final RsqlSelectorHandler handler ) {
        final var handlers = new HashMap<>( selectorHandlers );
        handlers.put( selector, handler );
        return toBuilder().selectorHandlers( Map.copyOf( handlers ) )
                .build();
    }

    /**
     * Create a copy of this factory with a scope: comparisons whose selector starts with the prefix are parsed (without
     * the prefix) with the given factory, e.g. the factory of a related entity.
     * <p>
     * Within an AND, all operands which only contain comparisons of the scope are combined into one filter of the
     * scope. An operand which also contains other comparisons gets its own scope filters. For example, with the scope
     * {@code item.}, the expression {@code status==OPEN;item.sku==A;item.qty=gt=2} creates the filter of
     * {@code status} and one scope filter for {@code sku==A;qty=gt=2}.
     * <p>
     * Same as {@link #withScope(String, RsqlFilterFactory, UnaryOperator, RsqlScopeGrouping)} with
     * {@link RsqlScopeGrouping#SHARED}.
     *
     * @param prefix       the selector prefix, e.g. {@code item.}
     * @param scopeFactory the factory for the selectors without the prefix
     * @param wrapper      creates the filter of this factory's entity from the filter of the scope, e.g. an
     *                     {@code EXISTS} subquery
     * @return a new factory
     */
    public RsqlFilterFactory<T> withScope( final String prefix, final RsqlFilterFactory<?> scopeFactory,
            final UnaryOperator<QueryElement> wrapper ) {
        return withScope( prefix, scopeFactory, wrapper, RsqlScopeGrouping.SHARED );
    }

    /**
     * Create a copy of this factory with a scope: comparisons whose selector starts with the prefix are parsed (without
     * the prefix) with the given factory, e.g. the factory of a related entity.
     * <p>
     * The grouping defines how the operands of the scope within an AND are combined into scope filters. With
     * {@link RsqlScopeGrouping#PER_AND_GROUP}, each AND group in parentheses gets its own scope filter, e.g. with the
     * scope {@code item.}, the expression {@code (item.sku==A;item.qty=gt=2);(item.sku==B;item.qty=gt=5)} creates two
     * scope filters (one item like A and one item like B).
     *
     * @param prefix       the selector prefix, e.g. {@code item.}
     * @param scopeFactory the factory for the selectors without the prefix
     * @param wrapper      creates the filter of this factory's entity from the filter of the scope, e.g. an
     *                     {@code EXISTS} subquery
     * @param grouping     how the operands of the scope within an AND are combined into scope filters
     * @return a new factory
     */
    public RsqlFilterFactory<T> withScope( final String prefix, final RsqlFilterFactory<?> scopeFactory,
            final UnaryOperator<QueryElement> wrapper, final RsqlScopeGrouping grouping ) {
        final var newScopes = new ArrayList<>( scopes );
        newScopes.add( new RsqlScope( prefix, scopeFactory, wrapper, grouping ) );
        return toBuilder().scopes( List.copyOf( newScopes ) )
                .build();
    }

    /**
     * Create a copy of this factory with a scope for the elements of a collection attribute (one-to-many or
     * many-to-many association): comparisons whose selector starts with the prefix address the attributes of the
     * element, e.g. with {@code withCollectionScope( "item.", "items" )} the expression
     * {@code item.sku==A;item.qty=gt=2} selects the entities with one item with SKU {@code A} and a quantity greater
     * than 2. The scope filter is an {@code EXISTS} subquery (see {@link Filters#exists}), so each entity is returned
     * once.
     * <p>
     * The comparisons are parsed with a factory of the element type, which uses the value converter of this factory
     * (also if it is set later with {@link #withValueConverter(RsqlValueConverter)}).
     * Same as {@link #withCollectionScope(String, String, UnaryOperator, RsqlScopeGrouping)} without customizer and with
     * {@link RsqlScopeGrouping#SHARED}.
     *
     * @param prefix     the selector prefix, e.g. {@code item.}
     * @param collection the name of the collection attribute of this factory's entity, e.g. {@code items}
     * @return a new factory
     * @throws IllegalArgumentException if the attribute is not a collection of entities
     */
    public RsqlFilterFactory<T> withCollectionScope( final String prefix, final String collection ) {
        return withCollectionScope( prefix, collection, UnaryOperator.identity(), RsqlScopeGrouping.SHARED );
    }

    /**
     * Create a copy of this factory with a scope for the elements of a collection attribute, see
     * {@link #withCollectionScope(String, String)}.
     *
     * @param prefix     the selector prefix, e.g. {@code item.}
     * @param collection the name of the collection attribute of this factory's entity, e.g. {@code items}
     * @param customizer customizes the factory of the element type, e.g. to restrict its selectors; it is applied
     *                   again if the value converter of this factory changes
     * @param grouping   how the operands of the scope within an AND are combined into scope filters
     * @return a new factory
     * @throws IllegalArgumentException if the attribute is not a collection of entities
     */
    public RsqlFilterFactory<T> withCollectionScope( final String prefix, final String collection,
            final UnaryOperator<RsqlFilterFactory<?>> customizer, final RsqlScopeGrouping grouping ) {
        final var elementType = elementTypeOf( collection );
        final Function<RsqlValueConverter, RsqlFilterFactory<?>> factoryCreator = converter -> customizer.apply(
                of( metamodel, elementType ).withValueConverter( converter ) );
        final Class<?> elementClass = elementType.getJavaType();
        final var newScopes = new ArrayList<>( scopes );
        newScopes.add( new RsqlScope( prefix, factoryCreator.apply( valueConverter ),
                filter -> Filters.exists( collection, elementClass, filter ), grouping, factoryCreator ) );
        return toBuilder().scopes( List.copyOf( newScopes ) )
                .build();
    }

    private ManagedType<?> elementTypeOf( final String collection ) {
        if ( !(rootType.getAttribute( collection ) instanceof final PluralAttribute<?, ?, ?> plural)
                || plural.getCollectionType() == PluralAttribute.CollectionType.MAP
                || plural.getElementType()
                .getPersistenceType() != Type.PersistenceType.ENTITY ) {
            throw new IllegalArgumentException(
                    "Not a collection of entities: %s.%s".formatted( rootType.getJavaType()
                            .getSimpleName(), collection ) );
        }
        return metamodel.managedType( plural.getElementType()
                .getJavaType() );
    }

    /**
     * Create a copy of this factory which only allows the given selectors: the attribute paths and aliases of the
     * {@link RsqlSelectors}, the selectors with a handler and the selectors of the scopes. Another selector causes a
     * {@link RsqlUnsupportedSelectorException} which lists the supported selectors. Calling it again extends the
     * allowed selectors.
     *
     * @param customizer adds the allowed selectors, e.g. {@code s -> s.attribute( "name" ).prefix( "labels." )}
     * @return a new factory
     */
    public RsqlFilterFactory<T> withSelectors( final UnaryOperator<RsqlSelectors> customizer ) {
        final var newSelectors = customizer.apply( selectors != null ? selectors : RsqlSelectors.empty() );
        final var handlers = new HashMap<>( selectorHandlers );
        handlers.putAll( newSelectors.handlers() );
        return toBuilder().selectors( newSelectors )
                .selectorHandlers( Map.copyOf( handlers ) )
                .build();
    }

    /**
     * Create a copy of this factory which allows at most the given number of comparisons in an expression, e.g. to
     * protect a public API against expensive queries. Otherwise, {@link #toFilter(String)} throws a
     * {@link RsqlLimitExceededException}.
     * <p>
     * The limit of the factory of a scope applies to the comparisons of the scope (with all its groups), e.g. to limit
     * the conditions on the elements of a collection.
     *
     * @param maxComparisons the maximum number of comparisons, {@code 0} for no limit
     * @return a new factory
     */
    public RsqlFilterFactory<T> withMaxComparisons( final int maxComparisons ) {
        if ( maxComparisons < 0 ) {
            throw new IllegalArgumentException( "maxComparisons must not be negative: " + maxComparisons );
        }
        return toBuilder().maxComparisons( maxComparisons )
                .build();
    }

    /**
     * Create a copy of this factory which creates filter rules with the given name (see
     * {@link #toFilterRule(String)}), e.g. if a serializer restores the rules of several factories.
     *
     * @param name the name of the filter rules, default {@value #DEFAULT_FILTER_RULE_NAME}
     * @return a new factory
     */
    public RsqlFilterFactory<T> withFilterRuleName( final String name ) {
        return toBuilder().filterRuleName( name )
                .build();
    }

    /**
     * Create the filter of the RSQL expression.
     *
     * @param rsql the RSQL expression
     * @return the filter
     * @throws RsqlException if the expression is invalid, e.g. {@link RsqlSyntaxException},
     *                       {@link RsqlUnsupportedSelectorException}, {@link RsqlUnsupportedOperatorException},
     *                       {@link RsqlInvalidValueException} or {@link RsqlLimitExceededException}
     */
    public QueryElement toFilter( final String rsql ) {
        final var node = parse( rsql );
        checkLimits( RsqlFilterVisitor.selectors( node )
                .toList(), "" );
        return toFilter( node );
    }

    /**
     * Create a filter rule for the RSQL expression, which keeps the expression as parameter (see
     * {@link RsqlFilterRule}). If the page request is serialized into a cursor, the rule is restored with
     * {@link #fromFilterRuleParameters(Map)}, e.g.:
     * <pre>{@code
     * RequestSerializer.create( b -> b.filterRuleFactory( factory.filterRuleName(), factory::fromFilterRuleParameters ) );
     * }</pre>
     * A blank expression creates an empty rule.
     *
     * @param rsql the RSQL expression, may be {@code null} or blank
     * @return the filter rule
     * @throws RsqlException if the expression is invalid
     */
    public RsqlFilterRule toFilterRule( final String rsql ) {
        final var query = rsql == null ? "" : rsql.strip();
        return new RsqlFilterRule( filterRuleName, query, query.isEmpty() ? null : toFilter( query ) );
    }

    /**
     * Restore a filter rule from its parameters (see {@link #toFilterRule(String)}).
     *
     * @param parameters the parameters of the rule
     * @return the filter rule
     * @throws RsqlException if the expression is invalid
     */
    public RsqlFilterRule fromFilterRuleParameters( final Map<String, List<String>> parameters ) {
        final var values = parameters.getOrDefault( RsqlFilterRule.QUERY_PARAMETER, List.of() );
        return toFilterRule( values.isEmpty() ? "" : values.getFirst() );
    }

    /**
     * @return the name of the filter rules of this factory
     */
    public String filterRuleName() {
        return filterRuleName;
    }

    private static Node parse( final String rsql ) {
        try {
            return PARSER.parse( rsql );
        } catch ( final RSQLParserException e ) {
            throw new RsqlSyntaxException( "Invalid RSQL expression '%s': %s".formatted( rsql, syntaxError( e ) ),
                    e );
        }
    }

    /**
     * The first line of the message of the innermost cause, e.g. {@code Encountered "<EOF>" at line 1, column 6.}
     */
    private static String syntaxError( final RSQLParserException e ) {
        Throwable cause = e;
        while ( cause.getCause() != null && cause.getCause() != cause ) {
            cause = cause.getCause();
        }
        final var message = cause.getMessage();
        return message == null ? "syntax error" : message.lines()
                .findFirst()
                .orElse( message )
                .strip();
    }

    /**
     * Check the limit of this factory and (recursively) the limits of the factories of the scopes.
     *
     * @param selectors the selectors of the comparisons of this factory
     * @param prefix    the prefix of the scope of this factory, or an empty string for the root factory
     */
    private void checkLimits( final List<String> selectors, final String prefix ) {
        if ( maxComparisons > 0 && selectors.size() > maxComparisons ) {
            throw new RsqlLimitExceededException( maxComparisons, selectors.size(), prefix );
        }
        for ( final var scope : scopes ) {
            final var scoped = selectors.stream()
                    .filter( selector -> scopeOf( selector ) == scope )
                    .map( scope::strip )
                    .toList();
            if ( !scoped.isEmpty() ) {
                scope.factory()
                        .checkLimits( scoped, prefix + scope.prefix() );
            }
        }
    }

    /**
     * The first scope which contains the selector, or {@code null}.
     */
    private RsqlScope scopeOf( final String selector ) {
        return scopes.stream()
                .filter( scope -> scope.contains( selector ) )
                .findFirst()
                .orElse( null );
    }

    QueryElement toFilter( final Node node ) {
        return node.accept( new RsqlFilterVisitor( attributeResolver, valueConverter, selectorHandlers, scopes,
                selectors, this::supportedSelectors, collectionPaths() ) );
    }

    /**
     * Paths through collections are supported if the selectors are restricted (see
     * {@link #withSelectors(UnaryOperator)}) or resolved by the JPA metamodel. A customized attribute resolver (see
     * {@link #withAttributeResolver(UnaryOperator)}) might restrict the selectors, so it is not bypassed.
     */
    private RsqlCollectionPaths collectionPaths() {
        return selectors != null || attributeResolver instanceof JpaMetamodelAttributeResolver
               ? new RsqlCollectionPaths( metamodel, rootType ) : null;
    }

    /**
     * The supported selectors, if this factory restricts the selectors (see {@link #withSelectors(UnaryOperator)}),
     * otherwise an empty list.
     */
    List<String> supportedSelectors() {
        if ( selectors == null ) {
            return List.of();
        }
        final var supported = new TreeSet<>( selectors.names() );
        supported.addAll( selectorHandlers.keySet() );
        for ( final var scope : scopes ) {
            final var scopeSelectors = scope.factory()
                    .supportedSelectors();
            if ( scopeSelectors.isEmpty() ) {
                supported.add( scope.prefix() + "*" );
            } else {
                scopeSelectors.forEach( s -> supported.add( scope.prefix() + s ) );
            }
        }
        return List.copyOf( supported );
    }
}
