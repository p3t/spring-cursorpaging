package io.vigier.cursorpaging.jpa.rsql.filter;

import cz.jirutka.rsql.parser.RSQLParser;
import cz.jirutka.rsql.parser.RSQLParserException;
import cz.jirutka.rsql.parser.ast.Node;
import io.vigier.cursorpaging.jpa.AttributeResolver;
import io.vigier.cursorpaging.jpa.QueryElement;
import io.vigier.cursorpaging.jpa.impl.JpaMetamodelAttributeResolver;
import jakarta.persistence.EntityManager;
import jakarta.persistence.metamodel.ManagedType;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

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
 * entity (e.g. all conditions on one element of a collection).
 *
 * @see <a href="https://github.com/jirutka/rsql-parser">rsql-parser</a>
 */
@RequiredArgsConstructor( access = AccessLevel.PRIVATE )
public final class RsqlFilterFactory<T> {

    private static final RSQLParser PARSER = new RSQLParser();

    private final AttributeResolver attributeResolver;
    private final RsqlValueConverter valueConverter;
    private final Map<String, RsqlSelectorHandler> selectorHandlers;
    private final List<RsqlScope> scopes;

    public static <T> RsqlFilterFactory<T> of( final EntityManager entityManager, final ManagedType<T> rootType ) {
        return new RsqlFilterFactory<>( new JpaMetamodelAttributeResolver( entityManager.getMetamodel(), rootType ),
                RsqlValueConverter.IDENTITY, Map.of(), List.of() );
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
        return new RsqlFilterFactory<>( attributeResolver, valueConverter, selectorHandlers, scopes );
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
        return new RsqlFilterFactory<>( customizer.apply( attributeResolver ), valueConverter, selectorHandlers,
                scopes );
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
        return new RsqlFilterFactory<>( attributeResolver, valueConverter, Map.copyOf( handlers ), scopes );
    }

    /**
     * Create a copy of this factory with a scope: comparisons whose selector starts with the prefix are parsed (without
     * the prefix) with the given factory, e.g. the factory of a related entity.
     * <p>
     * Within an AND, all operands which only contain comparisons of the scope are combined into one filter of the
     * scope. An operand which also contains other comparisons gets its own scope filters. For example, with the scope
     * {@code module.}, the expression {@code status==ERROR;module.type==A;module.version=ge=2} creates the filter of
     * {@code status} and one scope filter for {@code type==A;version=ge=2}.
     *
     * @param prefix       the selector prefix, e.g. {@code module.}
     * @param scopeFactory the factory for the selectors without the prefix
     * @param wrapper      creates the filter of this factory's entity from the filter of the scope, e.g. an
     *                     {@code EXISTS} subquery
     * @return a new factory
     */
    public RsqlFilterFactory<T> withScope( final String prefix, final RsqlFilterFactory<?> scopeFactory,
            final UnaryOperator<QueryElement> wrapper ) {
        final var newScopes = new ArrayList<>( scopes );
        newScopes.add( new RsqlScope( prefix, scopeFactory, wrapper ) );
        return new RsqlFilterFactory<>( attributeResolver, valueConverter, selectorHandlers, List.copyOf( newScopes ) );
    }

    public QueryElement toFilter( final String rsql ) {
        final Node node;
        try {
            node = PARSER.parse( rsql );
        } catch ( final RSQLParserException e ) {
            throw new RsqlSyntaxException( "Invalid RSQL expression: " + rsql, e );
        }
        return toFilter( node );
    }

    QueryElement toFilter( final Node node ) {
        return node.accept( new RsqlFilterVisitor( attributeResolver, valueConverter, selectorHandlers, scopes ) );
    }
}
