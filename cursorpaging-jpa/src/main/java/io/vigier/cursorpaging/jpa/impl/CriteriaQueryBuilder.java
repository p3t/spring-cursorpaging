package io.vigier.cursorpaging.jpa.impl;

import io.vigier.cursorpaging.jpa.Attribute;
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

    private final CriteriaQuery<R> query;
    private final CriteriaBuilder cb;
    private final Root<E> root;
    private final Class<E> entityType;
    private final EntityManager entityManager;
    /**
     * The subquery of {@link #root}, if this builder creates the predicates of a subquery (see
     * {@link #forSubquery(Subquery, Root)}), otherwise {@code null}.
     */
    @Getter( AccessLevel.NONE )
    private final Subquery<?> subquery;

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
    public <T> Subquery<T> subquery( final Class<T> type ) {
        return subquery != null ? subquery.subquery( type ) : query.subquery( type );
    }

    @Override
    public <C> QueryBuilder forSubquery( final Subquery<?> subquery, final Root<C> root ) {
        return CriteriaQueryBuilder.<C, R>builder()
                .query( query )
                .cb( cb )
                .root( root )
                .entityType( root.getModel().getJavaType() )
                .entityManager( entityManager )
                .subquery( subquery )
                .build();
    }

    @Override
    public Predicate lessThan( final Attribute attribute, final Comparable<?> value ) {
        return createLessThan( attribute, attribute.type().cast( value ) );
    }

    private <V extends Comparable<? super V>> Predicate createLessThan( final Attribute attribute, final V value ) {
        return cb.lessThan( attribute.path( root, cb ), value );
    }

    @Override
    public Predicate lessThanOrEqualTo( final Attribute attribute, final Comparable<?> value ) {
        return createLessThanOrEqualTo( attribute, attribute.type().cast( value ) );
    }

    private <V extends Comparable<? super V>> Predicate createLessThanOrEqualTo( final Attribute attribute,
            final V value ) {
        return cb.lessThanOrEqualTo( attribute.path( root, cb ), value );
    }

    @Override
    public Predicate greaterThan( final Attribute attribute, final Comparable<?> value ) {
        return createGreaterThan( attribute, attribute.type().cast( value ) );
    }

    private <V extends Comparable<? super V>> Predicate createGreaterThan( final Attribute attribute, final V value ) {
        return cb().greaterThan( attribute.path( root, cb ), value );
    }

    @Override
    public Predicate greaterThanOrEqualTo( final Attribute attribute, final Comparable<?> value ) {
        return createGreaterThanOrEqualTo( attribute, attribute.type().cast( value ) );
    }

    private <V extends Comparable<? super V>> Predicate createGreaterThanOrEqualTo( final Attribute attribute,
            final V value ) {
        return cb.greaterThanOrEqualTo( attribute.path( root, cb ), value );
    }

    @Override
    public Predicate isIn( final Attribute attribute, final Collection<?> values ) {
        if ( attribute.ignoreCase() && CharSequence.class.isAssignableFrom( attribute.type() ) ) {
            return cb.lower( attribute.path( root, cb ) )
                    .in( values.stream().map( v -> v.toString().toLowerCase() ).toList() );
        }
        return attribute.path( root, cb ).in( values );
    }

    @Override
    public Predicate equalTo( final Attribute attribute, final Object value ) {
        if ( value == null ) {
            return isNull( attribute );
        }
        if ( attribute.ignoreCase() && CharSequence.class.isAssignableFrom( attribute.type() ) ) {
            return cb.equal( cb.lower( attribute.path( root, cb ) ), value.toString().toLowerCase() );
        }
        return cb.equal( attribute.path( root, cb ), value );
    }

    @Override
    public Predicate isLike( final Attribute attribute, final String value ) {
        if ( attribute.ignoreCase() && CharSequence.class.isAssignableFrom( attribute.type() ) ) {
            return cb.like( cb.lower( attribute.path( root, cb ) ), value.toLowerCase() );
        }
        return cb.like( attribute.path( root, cb ), value );
    }

    @Override
    public Predicate isLike( final Attribute attribute, final String value, final char escape ) {
        if ( attribute.ignoreCase() && CharSequence.class.isAssignableFrom( attribute.type() ) ) {
            return cb.like( cb.lower( attribute.path( root, cb ) ), value.toLowerCase(), escape );
        }
        return cb.like( attribute.path( root, cb ), value, escape );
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
        return cb.isNull( attribute.path( root, cb ) );
    }

    /**
     * {@inheritDoc}
     * <p>
     * The subquery correlates the root of this query, so the joins of the attribute path are part of the subquery:
     * {@code NOT EXISTS (SELECT 1 FROM <joins of the attribute> WHERE <condition>)}.
     */
    @Override
    public Predicate noneMatch( final Attribute attribute, final Function<QueryBuilder, Predicate> condition ) {
        if ( !attribute.hasCollectionInPath() ) {
            return cb.not( condition.apply( this ) );
        }
        // SQL (example): `WHERE NOT EXISTS (SELECT 1 FROM Tag t WHERE t.record = r AND t.name = 'urgent')`
        // nested into the subquery of this builder, if any (see forSubquery)
        final Subquery<Integer> notExists = subquery( Integer.class );
        final var correlated = toBuilder().root( notExists.correlate( root ) )
                .subquery( notExists )
                .build();
        notExists.select( cb.literal( 1 ) )
                .where( condition.apply( correlated ) );
        return cb.not( cb.exists( notExists ) );
    }

    @Override
    public Predicate always( final boolean value ) {
        return value ? cb.and() : cb.disjunction();
    }
}
