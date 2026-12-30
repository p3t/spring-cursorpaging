package io.vigier.cursorpaging.jpa.filter;

import io.vigier.cursorpaging.jpa.Attribute;
import io.vigier.cursorpaging.jpa.QueryBuilder;
import io.vigier.cursorpaging.jpa.QueryElement;
import jakarta.persistence.criteria.Predicate;
import java.util.List;
import java.util.Objects;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;
import lombok.experimental.Accessors;

/**
 * Evaluates a filter against an enclosing scope within an {@link ElementFilter} (see
 * {@link QueryBuilder#outer(int)}): e.g. a condition on the root entity within the condition of an element. The
 * levels are counted on the stack of the enclosing element filters from the innermost one: 1 is the scope below the
 * innermost element filter, 2 the one below, etc.
 */
@Getter
@Accessors( fluent = true )
@EqualsAndHashCode
@ToString
public final class OuterFilter implements QueryElement {

    private final int levels;
    private final QueryElement filter;

    private OuterFilter( final int levels, final QueryElement filter ) {
        if ( levels < 1 ) {
            throw new IllegalArgumentException( "Levels must be at least 1: " + levels );
        }
        this.levels = levels;
        this.filter = Objects.requireNonNull( filter, "Filter must not be null" );
    }

    /**
     * Create a new filter for an enclosing scope.
     *
     * @param levels the number of scopes to go up (at least 1)
     * @param filter the filter, its attributes are relative to the base of the enclosing scope
     * @return the new filter
     */
    public static OuterFilter of( final int levels, final QueryElement filter ) {
        return new OuterFilter( levels, filter );
    }

    @Override
    public Predicate toPredicate( final QueryBuilder cqb ) {
        return filter.toPredicate( cqb.outer( levels ) );
    }

    /**
     * The attributes of the nested filter, relative to the base of the enclosing scope.
     *
     * @return the attributes
     */
    @Override
    public List<Attribute> attributes() {
        return filter.attributes();
    }

    @Override
    public boolean isEmpty() {
        return filter.isEmpty();
    }
}
