package io.vigier.cursorpaging.jpa.serializer;

import io.vigier.cursorpaging.jpa.*;
import io.vigier.cursorpaging.jpa.filter.AndFilter;
import io.vigier.cursorpaging.jpa.filter.ElementFilter;
import io.vigier.cursorpaging.jpa.filter.FilterList;
import io.vigier.cursorpaging.jpa.filter.FilterType;
import io.vigier.cursorpaging.jpa.filter.OrFilter;
import io.vigier.cursorpaging.jpa.filter.OuterFilter;
import io.vigier.cursorpaging.jpa.filter.Quantifier;
import io.vigier.cursorpaging.jpa.serializer.dto.Cursor;
import io.vigier.cursorpaging.jpa.serializer.dto.Cursor.Value;
import lombok.Builder;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.convert.ConversionService;
import org.springframework.core.convert.ConverterNotFoundException;

import java.util.*;
import java.util.function.Consumer;

@Slf4j
@Builder
@RequiredArgsConstructor( staticName = "of" )
class FromDtoMapper<E> {

    private static final Map<Cursor.FilterType, FilterType> FILTER_TYPE_MAP = Map.ofEntries( //
            Map.entry( Cursor.FilterType.EQ, FilterType.EQUAL_TO ), //
            Map.entry( Cursor.FilterType.NE, FilterType.NOT_EQUAL_TO ), //
            Map.entry( Cursor.FilterType.GT, FilterType.GREATER_THAN ), //
            Map.entry( Cursor.FilterType.LT, FilterType.LESS_THAN ), //
            Map.entry( Cursor.FilterType.LIKE, FilterType.LIKE ), //
            Map.entry( Cursor.FilterType.NOT_LIKE, FilterType.NOT_LIKE ), //
            Map.entry( Cursor.FilterType.GE, FilterType.GREATER_THAN_OR_EQUAL_TO ), //
            Map.entry( Cursor.FilterType.LE, FilterType.LESS_THAN_OR_EQUAL_TO ), //
            Map.entry( Cursor.FilterType.UNRECOGNIZED, FilterType.EQUAL_TO ), //
            Map.entry( Cursor.FilterType.ALWAYS, FilterType.ALWAYS ) //
    );

    private final Cursor.PageRequest request;
    @Builder.Default
    private final Map<String, Attribute> attributesByName = new HashMap<>();
    private final ConversionService conversionService;
    private final Map<String, RuleFactory> ruleFactories;
    private final AttributeResolver attributeResolver;

    public static <T> FromDtoMapper<T> create( final Consumer<FromDtoMapperBuilder<T>> c ) {
        final var builder = FromDtoMapper.<T>builder();
        c.accept( builder );
        return builder.build();
    }

    public PageRequest<E> map() {
        return PageRequest.<E>builder().positions( positions() ).filters( filters() ) //
                .pageSize( request.getPageSize() ).enableTotalCount( request.hasTotalCount() )
                .totalCount( request.hasTotalCount() ? request.getTotalCount() : null ) //
                .firstPage( request.getFirstPage() ) //
                .build();
    }

    private FilterRule filterRuleOf( final Cursor.Rule rule ) {
        final var factory = ruleFactories.get( rule.getName() );
        if ( factory != null ) {
            final Map<String, List<String>> parameters = new HashMap<>();
            rule.getParametersList().forEach(
                    p -> parameters.put( p.getName(), p.getValuesList().stream().map( Value::getValue ).toList() ) );
            return factory.apply( parameters );
        }
        return null;
    }

    private Collection<Position> positions() {
        return request.getPositionsList().stream().map( this::positionOf ).toList();
    }

    private FilterList filters() {
        return fromFilterListDto( request.getFilters(), Scopes.ROOT );
    }

    /**
     * The scopes of the element filters, as in the {@code CriteriaQueryBuilder}: the paths of the bases (from the root
     * entity, the empty path is the root) and the index of the current base. Each element filter adds its element on
     * top of the <b>whole</b> stack, also within an outer filter, and the levels of an outer filter are counted from
     * the innermost scope.
     *
     * @param paths the paths of the scopes, from the root to the innermost one
     * @param base  the index of the current base
     */
    private record Scopes( List<String> paths, int base ) {

        static final Scopes ROOT = new Scopes( List.of( "" ), 0 );

        String basePath() {
            return paths.get( base );
        }

        Scopes outer( final int levels ) {
            final var index = paths.size() - 1 - levels;
            if ( index < 0 ) {
                throw new SerializerException( "Invalid outer filter: no enclosing scope " + levels + " levels up" );
            }
            return new Scopes( paths, index );
        }

        Scopes withElement( final String path ) {
            final List<String> extended = new ArrayList<>( paths );
            extended.add( path );
            return new Scopes( List.copyOf( extended ), extended.size() - 1 );
        }
    }

    private FilterList fromFilterListDto( final Cursor.FilterList dto, final Scopes scopes ) {
        final List<QueryElement> filters = new LinkedList<>();

        filters.addAll( dto.getFiltersList().stream().map( f -> fromFilterDto( f, scopes.basePath() ) ).toList() );
        filters.addAll( dto.getFilterListsList().stream().map( l -> fromNestedListDto( l, scopes ) ).toList() );
        filters.addAll( dto.getRulesList().stream().map( this::filterRuleOf ).toList() );
        filters.addAll( dto.getElementFiltersList().stream().map( e -> fromElementFilterDto( e, scopes ) ).toList() );

        return switch ( dto.getType() ) {
            case AND, UNRECOGNIZED -> AndFilter.of( filters );
            case OR -> OrFilter.of( filters );
        };
    }

    private QueryElement fromNestedListDto( final Cursor.FilterList dto, final Scopes scopes ) {
        final var levels = dto.getOuter();
        if ( levels <= 0 ) {
            return fromFilterListDto( dto, scopes );
        }
        return OuterFilter.of( levels, unwrap( fromFilterListDto( dto, scopes.outer( levels ) ) ) );
    }

    private ElementFilter fromElementFilterDto( final Cursor.ElementFilter dto, final Scopes scopes ) {
        final var base = scopes.basePath();
        final var collection = relativeAttributeOf( dto.getCollection(), base );
        final var nestedScopes = scopes.withElement( fullName( base, dto.getCollection().getName() ) );
        final var filter = unwrap( fromFilterListDto( dto.getFilter(), nestedScopes ) );
        return ElementFilter.of( collection, quantifierOf( dto.getQuantifier() ), filter );
    }

    /**
     * A single query element is serialized as AND list with this element (see {@code ToDtoMapper}).
     */
    private static QueryElement unwrap( final FilterList list ) {
        return list instanceof AndFilter && list.size() == 1 ? list.filters().getFirst() : list;
    }

    private static Quantifier quantifierOf( final Cursor.ElementFilter.Quantifier quantifier ) {
        return switch ( quantifier ) {
            case ANY -> Quantifier.ANY;
            case NONE -> Quantifier.NONE;
            case ALL -> Quantifier.ALL;
            case UNRECOGNIZED -> throw new SerializerException( "Unrecognized quantifier of an element filter" );
        };
    }

    private Filter fromFilterDto( final Cursor.Filter dto, final String base ) {
        final var attribute = relativeAttributeOf( dto.getAttribute(), base );
        final var values = valueListOf( attribute, dto.getValuesList() );
        return Filter.builder().attribute( attribute ).values( values ).type( getFilterType( dto ) ).build();
    }

    private static String fullName( final String base, final String name ) {
        if ( base.isEmpty() ) {
            return name;
        }
        return name.isEmpty() ? base : base + "." + name;
    }

    /**
     * Resolves an attribute which is relative to the given base: the full path is resolved (so the configured
     * resolver and its restrictions apply), and the segments of the base are removed.
     */
    private Attribute relativeAttributeOf( final Cursor.Attribute attribute, final String base ) {
        if ( base.isEmpty() ) {
            return attributeOf( attribute );
        }
        final var full = attributeOf( attribute.toBuilder().setName( fullName( base, attribute.getName() ) ).build() );
        final var baseSize = resolve( base ).size();
        try {
            return full.subPath( baseSize );
        } catch ( final IllegalArgumentException e ) {
            throw new SerializerException( "Cannot resolve attribute %s relative to %s".formatted( attribute.getName(),
                    base ), e );
        }
    }

    private FilterType getFilterType( final Cursor.Filter dto ) {
        return FILTER_TYPE_MAP.get( dto.getType() );
    }

    private List<? extends Comparable<?>> valueListOf( final Attribute attribute,
            final List<Cursor.Value> valuesList ) {
        return valuesList.stream().map( v -> {
            final Comparable<?> converted = valueOf( attribute, v );
            log.trace( "Converted: {} into {} (value={})", v.getClass().getSimpleName(),
                    (converted != null ? converted.getClass().getSimpleName() : null), converted );
            return converted;
        } ).toList();
    }

    private <T extends Comparable<? super T>> T valueOf( final Attribute attribute, final Cursor.Value value ) {
        if ( value.getValue().isEmpty() ) {
            return null;
        }
        try {
            return conversionService.<T>convert( value.getValue(), attribute.type() );
        } catch ( final ConverterNotFoundException e ) {
            throw new SerializerException(
                    "Cannot convert value: '%s' (type: %s) to type: '%s' for attribute: %s".formatted( value.getValue(),
                            value.getValue().getClass().getName(), attribute.type(), attribute.name() ), e );
        }
    }

    private Position positionOf( final Cursor.Position position ) {
        final var attribute = attributeOf( position.getAttribute() );

        return Position.create( b -> b.attribute( attribute ).value( valueOf( attribute, position.getValue() ) )
                .nextValue( valueOf( attribute, position.getNextValue() ) ).order( switch ( position.getOrder() ) {
                    case ASC -> Order.ASC;
                    case DESC -> Order.DESC;
                    case UNRECOGNIZED -> throw new IllegalArgumentException( "Unrecognized order" );
                } ).reversed( position.getReversed() ) );
    }

    private Attribute resolve( final String name ) {
        final var resolved = attributesByName.computeIfAbsent( name, attributeResolver::resolve );
        if ( resolved == null ) {
            throw new SerializerException( "No attribute found for name: " + name );
        }
        return resolved;
    }

    private Attribute attributeOf( final Cursor.Attribute attribute ) {
        final var resolved = resolve( attribute.getName() );
        // The cached or resolved attribute does not know the case flag of this request
        return resolved.ignoreCase() == attribute.getIgnoreCase() ? resolved
                : resolved.ignoreCase( attribute.getIgnoreCase() );
    }

}
