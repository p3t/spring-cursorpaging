package io.vigier.cursorpaging.jpa.rsql.filter;

import cz.jirutka.rsql.parser.RSQLParser;
import cz.jirutka.rsql.parser.RSQLParserException;
import io.vigier.cursorpaging.jpa.AttributeResolver;
import io.vigier.cursorpaging.jpa.QueryElement;
import io.vigier.cursorpaging.jpa.impl.JpaMetamodelAttributeResolver;
import jakarta.persistence.EntityManager;
import jakarta.persistence.metamodel.ManagedType;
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
 * Each comparison on a path through a collection joins the collection on its own. An <b>element variable</b> in
 * brackets after a collection attribute applies all comparisons with the same variable to the <b>same</b> element (a
 * correlated {@code EXISTS} subquery): {@code items[].sku==A;items[].qty=gt=2} matches the entities with an item
 * {@code A} with a quantity greater than 2. Variables are names ({@code items[a]}), empty ({@code items[]}, one
 * variable per collection path) or {@code *} (every element must fulfill the comparisons). A variable is bound at the
 * smallest subtree containing all its comparisons. The variables are removed before a selector is resolved, so the
 * attribute resolver and the value converter see the plain selector (e.g. {@code items.sku}).
 *
 * @see <a href="https://github.com/jirutka/rsql-parser">rsql-parser</a>
 */
@RequiredArgsConstructor( access = AccessLevel.PRIVATE )
public final class RsqlFilterFactory<T> {

    private static final RSQLParser PARSER = new RSQLParser();

    private final AttributeResolver attributeResolver;
    private final RsqlValueConverter valueConverter;

    public static <T> RsqlFilterFactory<T> of( final EntityManager entityManager, final ManagedType<T> rootType ) {
        return new RsqlFilterFactory<>( new JpaMetamodelAttributeResolver( entityManager.getMetamodel(), rootType ), RsqlValueConverter.IDENTITY );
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
        return new RsqlFilterFactory<>( attributeResolver, valueConverter );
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
        return new RsqlFilterFactory<>( customizer.apply( attributeResolver ), valueConverter );
    }

    public QueryElement toFilter( final String rsql ) {
        try {
            return PARSER.parse( rsql ).accept( new RsqlFilterVisitor( attributeResolver, valueConverter ) );
        } catch ( final RSQLParserException e ) {
            throw new RsqlSyntaxException( "Invalid RSQL expression: " + rsql, e );
        }
    }
}
