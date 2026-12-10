package io.vigier.cursorpaging.jpa;

import io.vigier.cursorpaging.jpa.filter.ExistsFilter;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.metamodel.PluralAttribute;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import lombok.experimental.Accessors;

/**
 * A set of rules to be used as {@link FilterRule}.
 */
public class Rules {

    @Getter
    @Setter( AccessLevel.PACKAGE )
    @Accessors( fluent = true )
    public static abstract class RuleCreator<T extends RuleCreator<T>> {
        private Map<String, List<String>> parameters = new HashMap<>();
        private String name;

        public T withParameter( final String key, final List<String> values ) {
            this.parameters.put( key, values );
            return self();
        }

        public T withParameters( final Map<String, List<String>> parameters ) {
            this.parameters.putAll( parameters );
            return self();
        }

        public T name( final String name ) {
            this.name = name;
            return self();
        }

        @SuppressWarnings( "unchecked" )
        private T self() {
            return (T) this;
        }
    }

    @RequiredArgsConstructor
    public static class CollectionRuleCreator extends RuleCreator<CollectionRuleCreator> {
        private final PluralAttribute<?, ?, ?> attribute;

        /**
         * Create a rule which matches the entities with at least one element of the collection which matches the
         * element filter. All conditions of the element filter apply to the same element (see {@link ExistsFilter}).
         * <p>
         * The element filter is not part of the {@link FilterRule#name() name} or the
         * {@link FilterRule#parameters() parameters} of the rule. To serialize the rule into a cursor, give it a name
         * (see {@link RuleCreator#name(String)}) which identifies the rule and its element filter, and register a rule
         * factory for this name which creates the rule again. A rule without name cannot be serialized.
         *
         * @param elementFilter the filter of the element, with attributes of the element type
         * @return the rule
         */
        public FilterRule anyMatch( final QueryElement elementFilter ) {
            return existsRule( ExistsFilter.exists( attribute.getName(), attribute.getElementType()
                    .getJavaType(), elementFilter ) );
        }

        /**
         * Create a rule which matches the entities without an element of the collection which matches the element
         * filter (see {@link ExistsFilter}).
         * <p>
         * The element filter is not part of the {@link FilterRule#name() name} or the
         * {@link FilterRule#parameters() parameters} of the rule. To serialize the rule into a cursor, give it a name
         * (see {@link RuleCreator#name(String)}) which identifies the rule and its element filter, and register a rule
         * factory for this name which creates the rule again. A rule without name cannot be serialized.
         *
         * @param elementFilter the filter of the element, with attributes of the element type
         * @return the rule
         */
        public FilterRule noneMatch( final QueryElement elementFilter ) {
            return existsRule( ExistsFilter.notExists( attribute.getName(), attribute.getElementType()
                    .getJavaType(), elementFilter ) );
        }

        private FilterRule existsRule( final ExistsFilter<?> filter ) {
            return new FilterRule() {
                @Override
                public Predicate toPredicate( final QueryBuilder cqb ) {
                    return filter.toPredicate( cqb );
                }

                @Override
                public Map<String, List<String>> parameters() {
                    return CollectionRuleCreator.this.parameters();
                }

                @Override
                public String name() {
                    return CollectionRuleCreator.this.name();
                }
            };
        }

        public FilterRule isEmpty() {
            return new FilterRule() {
                @Override
                public Predicate toPredicate( final QueryBuilder cqb ) {
                    final var subquery = cqb.subquery( Long.class );
                    final var subRoot = subquery.from( attribute.getDeclaringType().getJavaType() );
                    final var cb = cqb.cb();
                    subquery.select( cb.literal( 1L ) )
                            .where( cb.equal( subRoot, cqb.root() ),
                                    cb.isNotEmpty( subRoot.get( attribute.getName() ) ) );
                    return cb.not( cb.exists( subquery ) );
                }

                @Override
                public Map<String, List<String>> parameters() {
                    return CollectionRuleCreator.this.parameters();
                }

                @Override
                public String name() {
                    return CollectionRuleCreator.this.name();
                }
            };
        }

        public FilterRule isNotEmpty() {
            return new FilterRule() {
                @Override
                public Predicate toPredicate( final QueryBuilder cqb ) {
                    final var subquery = cqb.subquery( Long.class );
                    final var subRoot = subquery.from( attribute.getDeclaringType().getJavaType() );
                    final var cb = cqb.cb();
                    subquery.select( cb.literal( 1L ) )
                            .where( cb.equal( subRoot, cqb.root() ),
                                    cb.isNotEmpty( subRoot.get( attribute.getName() ) ) );
                    return cb.exists( subquery );
                }

                @Override
                public Map<String, List<String>> parameters() {
                    return CollectionRuleCreator.this.parameters();
                }

                @Override
                public String name() {
                    return CollectionRuleCreator.this.name();
                }
            };
        }

        public static CollectionRuleCreator where( final PluralAttribute<?, ?, ?> attribute ) {
            return new CollectionRuleCreator( attribute );
        }
    }

    @NoArgsConstructor
    @Accessors( fluent = true )
    public static class RuleFactory extends RuleCreator<RuleFactory> {
        public CollectionRuleCreator where( final PluralAttribute<?, ?, ?> attribute ) {
            return CollectionRuleCreator.where( attribute ).name( name() ).withParameters( parameters() );
        }
    }

    public static CollectionRuleCreator where( final PluralAttribute<?, ?, ?> attribute ) {
        return new RuleFactory().where( attribute );
    }

    public static RuleFactory withParameter( final String key, final List<String> values ) {
        return new RuleFactory().withParameter( key, values );
    }

    public static RuleFactory withParameter( final String key, final String value ) {
        return new RuleFactory().withParameter( key, List.of( value ) );
    }

    public static RuleFactory named( final String name ) {
        return new RuleFactory().name( name );
    }
}
