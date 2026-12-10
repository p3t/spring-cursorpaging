package io.vigier.cursorpaging.jpa.filter;

import io.vigier.cursorpaging.jpa.FilterRule;
import io.vigier.cursorpaging.jpa.QueryBuilder;
import io.vigier.cursorpaging.jpa.QueryElement;
import jakarta.persistence.criteria.From;
import jakarta.persistence.criteria.Predicate;
import java.util.Objects;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;
import lombok.experimental.Accessors;

/**
 * Matches the entities which have at least one element in a collection (one-to-many or many-to-many association)
 * which matches the element filter, or, if negated, which have no such element.
 * <p>
 * The element filter is evaluated in a correlated {@code EXISTS} subquery, so all of its conditions apply to the same
 * element, and the result contains each entity only once (unlike a join of the collection):
 * <pre>{@code
 * exists ( select 1 from Element e, Entity o join o.collection c where o = root and c = e and <element filter on e> )
 * }</pre>
 * The collection can also be reached through to-one associations, e.g. {@code customer.orders}.
 * <p>
 * The filter is a {@link FilterRule} without parameters, i.e. it is not restored from a serialized cursor on its own.
 *
 * @param <C> the element type
 */
@Getter
@Accessors( fluent = true )
@EqualsAndHashCode
@ToString
public final class ExistsFilter<C> implements FilterRule {

    private final String collection;
    private final Class<C> elementType;
    private final QueryElement elementFilter;
    private final boolean negated;

    private ExistsFilter( final String collection, final Class<C> elementType, final QueryElement elementFilter,
            final boolean negated ) {
        this.collection = Objects.requireNonNull( collection, "collection must not be null" );
        this.elementType = Objects.requireNonNull( elementType, "elementType must not be null" );
        this.elementFilter = Objects.requireNonNull( elementFilter, "elementFilter must not be null" );
        this.negated = negated;
    }

    /**
     * Create a filter which matches the entities with at least one matching element.
     *
     * @param collection    the name of the collection attribute of the entity, e.g. {@code items}, or a path through
     *                      to-one associations, e.g. {@code customer.orders}
     * @param elementType   the element type of the collection
     * @param elementFilter the filter of the element; an empty filter matches every element
     * @param <C>           the element type
     * @return the filter
     */
    public static <C> ExistsFilter<C> exists( final String collection, final Class<C> elementType,
            final QueryElement elementFilter ) {
        return new ExistsFilter<>( collection, elementType, elementFilter, false );
    }

    /**
     * Create a filter which matches the entities without a matching element.
     *
     * @param collection    the name of the collection attribute of the entity, e.g. {@code items}, or a path through
     *                      to-one associations, e.g. {@code customer.orders}
     * @param elementType   the element type of the collection
     * @param elementFilter the filter of the element; an empty filter matches every element
     * @param <C>           the element type
     * @return the filter
     */
    public static <C> ExistsFilter<C> notExists( final String collection, final Class<C> elementType,
            final QueryElement elementFilter ) {
        return new ExistsFilter<>( collection, elementType, elementFilter, true );
    }

    /**
     * @return the negated filter
     */
    public ExistsFilter<C> negate() {
        return new ExistsFilter<>( collection, elementType, elementFilter, !negated );
    }

    @Override
    public Predicate toPredicate( final QueryBuilder cqb ) {
        final var cb = cqb.cb();
        final var subquery = cqb.subquery( Integer.class );
        final var element = subquery.from( elementType );
        From<?, ?> joined = subquery.correlate( cqb.root() );
        for ( final var segment : collection.split( "\\." ) ) {
            joined = joined.join( segment );
        }
        final var conditions = elementFilter.isEmpty()
                               ? cb.equal( joined, element )
                               : cb.and( cb.equal( joined, element ),
                                       elementFilter.toPredicate( cqb.forSubquery( subquery, element ) ) );
        subquery.select( cb.literal( 1 ) )
                .where( conditions );
        final var exists = cb.exists( subquery );
        return negated ? cb.not( exists ) : exists;
    }
}
