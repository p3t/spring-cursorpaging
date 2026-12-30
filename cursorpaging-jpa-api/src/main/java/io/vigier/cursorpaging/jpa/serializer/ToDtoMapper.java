package io.vigier.cursorpaging.jpa.serializer;

import io.vigier.cursorpaging.jpa.Attribute;
import io.vigier.cursorpaging.jpa.Filter;
import io.vigier.cursorpaging.jpa.FilterRule;
import io.vigier.cursorpaging.jpa.PageRequest;
import io.vigier.cursorpaging.jpa.QueryElement;
import io.vigier.cursorpaging.jpa.filter.AndFilter;
import io.vigier.cursorpaging.jpa.filter.ElementFilter;
import io.vigier.cursorpaging.jpa.filter.FilterList;
import io.vigier.cursorpaging.jpa.filter.FilterType;
import io.vigier.cursorpaging.jpa.filter.OrFilter;
import io.vigier.cursorpaging.jpa.filter.OuterFilter;
import io.vigier.cursorpaging.jpa.filter.Quantifier;
import io.vigier.cursorpaging.jpa.serializer.dto.Cursor;
import io.vigier.cursorpaging.jpa.serializer.dto.Cursor.FilterList.FilterListType;
import io.vigier.cursorpaging.jpa.serializer.dto.Cursor.Rule.Parameter;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import lombok.Builder;
import lombok.RequiredArgsConstructor;

@Builder
@RequiredArgsConstructor( staticName = "of" )
class ToDtoMapper<E> {

    private static final Map<FilterType, Cursor.FilterType> TYPE_MAP = Map.of( //
            FilterType.EQUAL_TO, Cursor.FilterType.EQ, //
            FilterType.NOT_EQUAL_TO, Cursor.FilterType.NE, //
            FilterType.GREATER_THAN, Cursor.FilterType.GT, //
            FilterType.LESS_THAN, Cursor.FilterType.LT, //
            FilterType.LIKE, Cursor.FilterType.LIKE, //
            FilterType.NOT_LIKE, Cursor.FilterType.NOT_LIKE, //
            FilterType.LESS_THAN_OR_EQUAL_TO, Cursor.FilterType.LE, //
            FilterType.GREATER_THAN_OR_EQUAL_TO, Cursor.FilterType.GE, //
            FilterType.ALWAYS, Cursor.FilterType.ALWAYS //
    );
    private static final Map<Class<? extends FilterList>, FilterListType> LISTTYPE_MAP = Map.of( //
            AndFilter.class, FilterListType.AND, //
            OrFilter.class, FilterListType.OR );

    private final PageRequest<E> pageRequest;

    public static <E> ToDtoMapper<E> create( final Consumer<ToDtoMapperBuilder<E>> c ) {
        final var builder = ToDtoMapper.<E>builder();
        c.accept( builder );
        return builder.build();
    }

    public Cursor.PageRequest map() {
        final var builder = Cursor.PageRequest.newBuilder()
                .addAllPositions( positions() )
                .setPageSize( pageRequest.pageSize() )
                .setFilters( filters() )
                .setFirstPage( pageRequest.isFirstPage() );
        pageRequest.totalCount()
                .ifPresent( builder::setTotalCount );
        return builder.build();
    }

    private List<Parameter> toDtoParameters( final FilterRule r ) {
        return r.parameters()
                .entrySet()
                .stream()
                .map( e -> Parameter.newBuilder()
                        .setName( e.getKey() )
                        .addAllValues( e.getValue()
                                .stream()
                                .map( this::valueOf )
                                .toList() )
                        .build() )
                .toList();
    }


    private Cursor.FilterList filters() {
        return toDto( pageRequest.filters() );
    }

    private Cursor.FilterList toDto( final FilterList list ) {
        final Cursor.FilterList.Builder b = Cursor.FilterList.newBuilder()
                .setType( typeOf( list ) );
        list.forEach( f -> addTo( b, f ) );
        return b.build();
    }

    /**
     * A query element which is not a list is serialized as a list with AND semantic which only contains the element.
     */
    private Cursor.FilterList toDtoList( final QueryElement element ) {
        if ( element instanceof final FilterList fl ) {
            return toDto( fl );
        }
        final Cursor.FilterList.Builder b = Cursor.FilterList.newBuilder()
                .setType( FilterListType.AND );
        addTo( b, element );
        return b.build();
    }

    private void addTo( final Cursor.FilterList.Builder b, final QueryElement f ) {
        switch ( f ) {
            case final Filter ff -> b.addFilters( Cursor.Filter.newBuilder()
                    .setAttribute( attributeOf( ff.attribute() ) )
                    .addAllValues( ff.values()
                            .stream()
                            .map( this::valueOf )
                            .toList() )
                    .setType( typeOf( ff ) )
                    .build() );
            case final FilterList fl -> b.addFilterLists( toDto( fl ) );
            case final FilterRule fr -> b.addRules( Cursor.Rule.newBuilder()
                    .setName( fr.name() )
                    .addAllParameters( toDtoParameters( fr ) )
                    .build() );
            case final ElementFilter ef -> b.addElementFilters( Cursor.ElementFilter.newBuilder()
                    .setCollection( attributeOf( ef.collection() ) )
                    .setQuantifier( quantifierOf( ef.quantifier() ) )
                    .setFilter( toDtoList( ef.filter() ) )
                    .build() );
            case final OuterFilter of -> b.addFilterLists( toDtoList( of.filter() ).toBuilder()
                    .setOuter( of.levels() )
                    .build() );
            // Skipping the element would load the following pages without its condition
            default -> throw new SerializerException(
                    "Cannot serialize query element of type %s, use a FilterRule with a registered RuleFactory instead".formatted(
                            f.getClass().getName() ) );
        }
    }

    private static Cursor.ElementFilter.Quantifier quantifierOf( final Quantifier quantifier ) {
        return switch ( quantifier ) {
            case ANY -> Cursor.ElementFilter.Quantifier.ANY;
            case NONE -> Cursor.ElementFilter.Quantifier.NONE;
            case ALL -> Cursor.ElementFilter.Quantifier.ALL;
        };
    }

    Cursor.FilterType typeOf( final Filter f ) {
        return TYPE_MAP.get( f.operation() );
    }

    FilterListType typeOf( final FilterList f ) {
        return LISTTYPE_MAP.get( f.getClass() );
    }

    private Iterable<Cursor.Position> positions() {
        return pageRequest.positions()
                .stream()
                .map( p -> Cursor.Position.newBuilder()
                        .setAttribute( attributeOf( p.attribute() ) )
                        .setValue( valueOf( p.value() ) )
                        .setNextValue( valueOf( p.nextValue() ) )
                        .setOrder( switch ( p.order() ) {
                            case ASC -> Cursor.Order.ASC;
                            case DESC -> Cursor.Order.DESC;
                        } )
                        .setReversed( p.reversed() )
                        .build() )
                .toList();
    }


    private static Cursor.Attribute attributeOf( final Attribute attribute ) {
        return Cursor.Attribute.newBuilder()
                .setName( attribute.name() )
                .setIgnoreCase( attribute.ignoreCase() )
                .build();
    }

    private Cursor.Value valueOf( final Comparable<?> value ) {
        if ( value == null ) {
            return Cursor.Value.newBuilder()
                    .setValue( "" )
                    .build();
        }
        return Cursor.Value.newBuilder()
                .setValue( value.toString() )
                .build();
    }
}
