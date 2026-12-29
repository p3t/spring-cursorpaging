package io.vigier.cursorpaging.jpa.impl;

import io.vigier.cursorpaging.jpa.Attribute;
import io.vigier.cursorpaging.jpa.AttributeSegment;
import io.vigier.cursorpaging.jpa.MapEntrySegment;
import io.vigier.cursorpaging.jpa.Order;
import io.vigier.cursorpaging.jpa.QueryBuilder;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.experimental.Accessors;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Wrapper of CriteriaQuery, CriteriaBuilder, Root and EntityType, and also adds some methods to build the
 * position-queries
 *
 * @param <E> EntityType
 * @param <R> ResultType
 */
@Getter
@Accessors( fluent = true )
@Builder( toBuilder = true )
@RequiredArgsConstructor
public class CriteriaQueryBuilder<E, R> implements QueryBuilder {

    private enum AppendMode {
        AND, OR
    }

    /**
     * Escape character used for {@code LIKE} patterns, i.e. {@code \%} and {@code \_} match literally.
     */
    public static final char LIKE_ESCAPE = '\\';

    private final CriteriaQuery<R> query;
    private final CriteriaBuilder cb;
    private final Root<E> root;
    private final Class<E> entityType;
    private final EntityManager entityManager;

    /**
     * The bases of the element filters (scopes), index 0 is the root. Within a subquery the bases of the enclosing
     * query are correlated on first use, so that joins created on them are part of the subquery. {@code null} means
     * only the root.
     */
    @Getter( AccessLevel.NONE )
    private final List<Supplier<From<?, ?>>> scopes;

    /**
     * Index of the current base within {@link #scopes}, {@code null} for the innermost one.
     */
    @Getter( AccessLevel.NONE )
    private final Integer base;

    /**
     * The query new subqueries are created from, {@code null} for {@link #query}.
     */
    @Getter( AccessLevel.NONE )
    private final AbstractQuery<?> subqueryParent;

    public static <T> CriteriaQueryBuilder<T, T> forEntity( final Class<T> entityType,
            final EntityManager entityManager ) {
        final var cb = entityManager.getCriteriaBuilder();
        final var query = cb.createQuery( entityType );
        final var root = query.from( entityType );
        query.select( root );
        return CriteriaQueryBuilder.<T, T>builder()
                .query( query )
                .cb( cb )
                .root( root )
                .entityType( entityType )
                .entityManager( entityManager )
                .build();
    }

    public static <E> CriteriaQueryBuilder<E, Long> forCount( final Class<E> entityType,
            final EntityManager entityManager ) {
        final var cb = entityManager.getCriteriaBuilder();
        final var query = cb.createQuery( Long.class );
        final var root = query.from( entityType );
        query.select( cb.count( root ) );
        return CriteriaQueryBuilder.<E, Long>builder()
                .query( query )
                .cb( cb )
                .root( root )
                .entityType( entityType )
                .entityManager( entityManager )
                .build();
    }

    @Override
    public Predicate lessThan( final Attribute attribute, final Comparable<?> value ) {
        return createLessThan( attribute, attribute.type().cast( value ) );
    }

    private <V extends Comparable<? super V>> Predicate createLessThan( final Attribute attribute, final V value ) {
        return cb.lessThan( attribute.path( from(), cb ), value );
    }

    @Override
    public Predicate lessThanOrEqualTo( final Attribute attribute, final Comparable<?> value ) {
        return createLessThanOrEqualTo( attribute, attribute.type().cast( value ) );
    }

    private <V extends Comparable<? super V>> Predicate createLessThanOrEqualTo( final Attribute attribute,
            final V value ) {
        return cb.lessThanOrEqualTo( attribute.path( from(), cb ), value );
    }

    @Override
    public Predicate greaterThan( final Attribute attribute, final Comparable<?> value ) {
        return createGreaterThan( attribute, attribute.type().cast( value ) );
    }

    private <V extends Comparable<? super V>> Predicate createGreaterThan( final Attribute attribute, final V value ) {
        return cb().greaterThan( attribute.path( from(), cb ), value );
    }

    @Override
    public Predicate greaterThanOrEqualTo( final Attribute attribute, final Comparable<?> value ) {
        return createGreaterThanOrEqualTo( attribute, attribute.type().cast( value ) );
    }

    private <V extends Comparable<? super V>> Predicate createGreaterThanOrEqualTo( final Attribute attribute,
            final V value ) {
        return cb.greaterThanOrEqualTo( attribute.path( from(), cb ), value );
    }

    @Override
    public Predicate isIn( final Attribute attribute, final Collection<?> values ) {
        if ( attribute.ignoreCase() && CharSequence.class.isAssignableFrom( attribute.type() ) ) {
            return cb.lower( attribute.path( from(), cb ) )
                    .in( values.stream().map( v -> v.toString().toLowerCase() ).toList() );
        }
        return attribute.path( from(), cb ).in( values );
    }

    @Override
    public Predicate equalTo( final Attribute attribute, final Object value ) {
        if ( value == null ) {
            return isNull( attribute );
        }
        if ( attribute.ignoreCase() && CharSequence.class.isAssignableFrom( attribute.type() ) ) {
            return cb.equal( cb.lower( attribute.path( from(), cb ) ), value.toString().toLowerCase() );
        }
        return cb.equal( attribute.path( from(), cb ), value );
    }

    @Override
    public Predicate isLike( final Attribute attribute, final String value ) {
        if ( attribute.ignoreCase() && CharSequence.class.isAssignableFrom( attribute.type() ) ) {
            return cb.like( cb.lower( attribute.path( from(), cb ) ), value.toLowerCase(), LIKE_ESCAPE );
        }
        return cb.like( attribute.path( from(), cb ), value, LIKE_ESCAPE );
    }

    private void addWhere( final List<Predicate> conditions, final AppendMode appendMode ) {
        final var restriction = query.getRestriction();
        if ( restriction == null ) {
            query.where( conditions.toArray( new Predicate[0] ) );
        } else {
            switch ( appendMode ) {
                case AND -> query.where( cb.and( listOf( restriction, conditions ).toArray( new Predicate[0] ) ) );
                case OR -> query.where( cb.or( restriction, cb.and( conditions.toArray( new Predicate[0] ) ) ) );
            }
        }
    }

    private static List<Predicate> listOf( final Predicate restriction, final List<Predicate> conditions ) {
        final List<Predicate> allConditions = new ArrayList<>( conditions.size() + 1 );
        allConditions.add( restriction );
        allConditions.addAll( conditions );
        return allConditions;
    }

    @Override
    public void andWhere( final List<Predicate> conditions ) {
        addWhere( conditions, AppendMode.AND );
    }

    @Override
    public void orWhere( final List<Predicate> conditions ) {
        addWhere( conditions, AppendMode.OR );
    }

    @Override
    public void orWhere( final Predicate condition ) {
        orWhere( List.of( condition ) );
    }

    @Override
    public void andWhere( final Predicate predicate ) {
        andWhere( List.of( predicate ) );
    }

    @Override
    public void orderBy( final Attribute attribute, final Order order ) {
        if ( attribute.isMapEntry() ) {
            throw new IllegalArgumentException(
                    "Ordering by the map entry %s is not supported, map entries can only be used in filters".formatted(
                            attribute.name() ) );
        }
        final List<jakarta.persistence.criteria.Order> orderSpecs = new LinkedList<>( query().getOrderList() );
        orderSpecs.add( switch ( order ) {
            case ASC -> cb().asc( attribute.path( root, cb ) );
            case DESC -> cb().desc( attribute.path( root, cb ) );
        } );
        query().orderBy( orderSpecs );
    }


    @Override
    public Predicate isNull( final Attribute attribute ) {
        return cb.isNull( attribute.path( from(), cb ) );
    }

    /**
     * {@inheritDoc}
     * <p>
     * The subquery correlates the current {@linkplain #from() base} of this query, so the joins of the attribute path
     * are part of the subquery: {@code NOT EXISTS (SELECT 1 FROM <joins of the attribute> WHERE <condition>)}.
     */
    @Override
    public Predicate noneMatch( final Attribute attribute, final Function<QueryBuilder, Predicate> condition ) {
        if ( !attribute.hasCollectionInPath() ) {
            return cb.not( condition.apply( this ) );
        }
        // SQL (example): `WHERE NOT EXISTS (SELECT 1 FROM Tag t WHERE t.record = r AND t.name = 'urgent')`
        final Subquery<Integer> subquery = subqueryParent().subquery( Integer.class );
        final var correlated = correlatedIn( subquery );
        subquery.select( cb.literal( 1 ) )
                .where( condition.apply( correlated ) );
        return cb.not( cb.exists( subquery ) );
    }

    @Override
    public Predicate anyElementMatch( final Attribute collection, final Function<QueryBuilder, Predicate> condition ) {
        return cb.exists( elementSubquery( collection, condition ) );
    }

    @Override
    public Predicate noneElementMatch( final Attribute collection,
            final Function<QueryBuilder, Predicate> condition ) {
        return cb.not( cb.exists( elementSubquery( collection, condition ) ) );
    }

    @Override
    public Predicate allElementMatch( final Attribute collection, final Function<QueryBuilder, Predicate> condition ) {
        // no element which does not fulfill the condition
        return cb.not( cb.exists( elementSubquery( collection, condition.andThen( this::negate ) ) ) );
    }

    /**
     * Creates the subquery of an element filter: it correlates the bases of this query, and joins the segments of the
     * collection path (inner join) to the current base. The condition is created with a builder whose base is the
     * element.
     */
    private Subquery<Integer> elementSubquery( final Attribute collection,
            final Function<QueryBuilder, Predicate> condition ) {
        final Subquery<Integer> subquery = subqueryParent().subquery( Integer.class );
        final var correlated = correlatedIn( subquery );
        // the base of the collection is the current base of this builder, correlated in the subquery
        final var element = joinCollection( correlated.from(), collection );
        return subquery.select( cb.literal( 1 ) )
                .where( condition.apply( correlated.withScope( element ) ) );
    }

    /**
     * {@code NOT predicate}, also if the predicate is already a negated comparison: Hibernate (7.4) negates a negated
     * comparison into a negated comparison again ({@code not(not(a = b))} is rendered as {@code a <> b}). A junction is
     * negated by wrapping it, so the predicate is wrapped into a conjunction first.
     */
    private Predicate negate( final Predicate predicate ) {
        return cb.not( cb.and( predicate, cb.conjunction() ) );
    }

    @Override
    public QueryBuilder outer( final int levels ) {
        final var index = scopes().size() - 1 - levels;
        if ( levels < 0 || index < 0 ) {
            throw new IllegalArgumentException( "No enclosing scope %d levels up".formatted( levels ) );
        }
        return levels == 0 && base == null ? this : toBuilder().base( index ).build();
    }

    @Override
    public From<?, ?> from() {
        return scopes == null ? root : scopes.get( currentIndex() ).get();
    }

    private List<Supplier<From<?, ?>>> scopes() {
        return scopes != null ? scopes : List.of( () -> root );
    }

    private int currentIndex() {
        return base != null ? base : scopes().size() - 1;
    }

    private AbstractQuery<?> subqueryParent() {
        return subqueryParent != null ? subqueryParent : query;
    }

    /**
     * Creates a builder for the given subquery: the root and all bases are correlated in the subquery (the bases on
     * first use). The current base stays the same.
     */
    private CriteriaQueryBuilder<E, R> correlatedIn( final Subquery<?> subquery ) {
        final Root<E> correlatedRoot = subquery.correlate( root );
        final var outerScopes = scopes();
        final List<Supplier<From<?, ?>>> correlated = new ArrayList<>( outerScopes.size() );
        correlated.add( () -> correlatedRoot );
        for ( final var outerScope : outerScopes.subList( 1, outerScopes.size() ) ) {
            correlated.add( new Memoized( () -> correlate( subquery, outerScope.get() ) ) );
        }
        return toBuilder().root( correlatedRoot )
                .scopes( List.copyOf( correlated ) )
                .subqueryParent( subquery )
                .build();
    }

    /**
     * Creates a builder with the given element as an additional, innermost scope, which becomes the current base.
     */
    private CriteriaQueryBuilder<E, R> withScope( final From<?, ?> element ) {
        final List<Supplier<From<?, ?>>> extended = new ArrayList<>( scopes() );
        extended.add( () -> element );
        return toBuilder().scopes( List.copyOf( extended ) ).base( null ).build();
    }

    @SuppressWarnings( { "unchecked", "rawtypes" } ) // correlate has no overload for From
    private static From<?, ?> correlate( final Subquery<?> subquery, final From<?, ?> from ) {
        return switch ( from ) {
            case final Root r -> subquery.correlate( r );
            case final Join j -> subquery.correlate( j );
            default -> throw new IllegalStateException( "Cannot correlate " + from );
        };
    }

    private static From<?, ?> joinCollection( final From<?, ?> base, final Attribute collection ) {
        From<?, ?> from = base;
        for ( final AttributeSegment segment : collection.attributes() ) {
            if ( segment instanceof MapEntrySegment ) {
                throw new IllegalArgumentException(
                        "Element filter on %s: a map entry is no collection".formatted( collection.name() ) );
            }
            from = from.join( segment.name(), JoinType.INNER );
        }
        if ( !collection.attributes().getLast().isCollection() ) {
            throw new IllegalArgumentException(
                    "Element filter on %s: the attribute is no collection".formatted( collection.name() ) );
        }
        return from;
    }

    /**
     * Supplier which creates the value on first use and returns the same value afterwards.
     */
    private static final class Memoized implements Supplier<From<?, ?>> {
        private final Supplier<From<?, ?>> factory;
        private From<?, ?> value;

        private Memoized( final Supplier<From<?, ?>> factory ) {
            this.factory = factory;
        }

        @Override
        public From<?, ?> get() {
            if ( value == null ) {
                value = factory.get();
            }
            return value;
        }
    }

    @Override
    public Predicate always( final boolean value ) {
        return value ? cb.and() : cb.disjunction();
    }
}
