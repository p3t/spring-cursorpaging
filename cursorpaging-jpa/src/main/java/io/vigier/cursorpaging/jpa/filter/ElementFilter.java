package io.vigier.cursorpaging.jpa.filter;

import io.vigier.cursorpaging.jpa.Attribute;
import io.vigier.cursorpaging.jpa.QueryBuilder;
import io.vigier.cursorpaging.jpa.QueryElement;
import jakarta.persistence.criteria.Predicate;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;
import lombok.experimental.Accessors;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Applies a filter to the elements of a collection: the collection is joined once in a correlated subquery, so all
 * conditions of the filter apply to the <b>same</b> element (see
 * {@link Quantifier} and {@link QueryBuilder#anyElementMatch(Attribute, java.util.function.Function)}).
 * <p>
 * The attributes of the nested filter are <b>relative to the element</b>, e.g. {@code sku} for the collection
 * {@code items}. For a collection of basic values the element itself is addressed with
 * {@link Attribute#element(Class)}. Conditions on an enclosing scope (e.g. the root entity) can be nested with an
 * {@link OuterFilter}.
 */
@Getter
@Accessors( fluent = true )
@EqualsAndHashCode
@ToString
public final class ElementFilter implements QueryElement {

    /**
     * The path to the collection, relative to the current base.
     */
    private final Attribute collection;

    private final Quantifier quantifier;

    /**
     * The filter applied to the element, its attributes are relative to the element.
     */
    private final QueryElement filter;

    private ElementFilter( final Attribute collection, final Quantifier quantifier, final QueryElement filter ) {
        this.collection = Objects.requireNonNull( collection, "Collection must not be null" );
        this.quantifier = Objects.requireNonNull( quantifier, "Quantifier must not be null" );
        this.filter = Objects.requireNonNull( filter, "Filter must not be null" );
    }

    /**
     * Create a new element filter.
     *
     * @param collection the path to the collection
     * @param quantifier how many elements must fulfill the filter
     * @param filter     the filter for the element (attributes relative to the element)
     * @return the new element filter
     */
    public static ElementFilter of( final Attribute collection, final Quantifier quantifier,
            final QueryElement filter ) {
        return new ElementFilter( collection, quantifier, filter );
    }

    @Override
    public Predicate toPredicate( final QueryBuilder cqb ) {
        return quantifier.apply( cqb, collection, filter::toPredicate );
    }

    /**
     * The attributes of the collection and of the nested filter, as path from the base of this filter (e.g.
     * {@code items} and {@code items.sku}). Attributes within an {@link OuterFilter} which leaves this element filter
     * are not included, because their base is not known here.
     *
     * @return the attributes
     */
    @Override
    public List<Attribute> attributes() {
        final List<Attribute> result = new ArrayList<>();
        result.add( collection );
        final List<Attribute> prefixes = new ArrayList<>();
        prefixes.add( null ); // the base of this filter
        prefixes.add( collection );
        collectAttributes( filter, prefixes, 1, result );
        return result;
    }

    /**
     * Collects the attributes of the element as absolute paths. {@code prefixes} are the paths of the scopes relative
     * to the base of this filter ({@code null} for the base itself), {@code current} is the index of the current
     * scope. As in the query builder, a nested element filter adds its element on top of the <b>whole</b> stack (also
     * within an outer filter), and the levels of an outer filter are counted from the innermost scope.
     */
    private static void collectAttributes( final QueryElement element, final List<Attribute> prefixes,
            final int current, final List<Attribute> result ) {
        switch ( element ) {
            case final ElementFilter ef -> {
                final var collection = prefixed( prefixes.get( current ), ef.collection() );
                result.add( collection );
                final var nested = new ArrayList<>( prefixes );
                nested.add( collection );
                collectAttributes( ef.filter(), nested, nested.size() - 1, result );
            }
            case final OuterFilter of -> {
                final var index = prefixes.size() - 1 - of.levels();
                if ( index >= 0 ) {
                    collectAttributes( of.filter(), prefixes, index, result );
                }
            }
            case final FilterList fl -> fl.forEach( e -> collectAttributes( e, prefixes, current, result ) );
            default -> element.attributes().forEach( a -> result.add( prefixed( prefixes.get( current ), a ) ) );
        }
    }

    private static Attribute prefixed( final Attribute prefix, final Attribute attribute ) {
        return prefix != null ? prefix.append( attribute ) : attribute;
    }

    /**
     * An element filter is never empty: with an empty nested filter it tests whether there is an element.
     *
     * @return {@code false}
     */
    @Override
    public boolean isEmpty() {
        return false;
    }
}
