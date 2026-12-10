package io.vigier.cursorpaging.jpa.rsql.filter;

import io.vigier.cursorpaging.jpa.FilterRule;
import io.vigier.cursorpaging.jpa.QueryBuilder;
import io.vigier.cursorpaging.jpa.QueryElement;
import jakarta.persistence.criteria.Predicate;
import java.util.List;
import java.util.Map;
import lombok.EqualsAndHashCode;
import lombok.ToString;

/**
 * A filter rule of an RSQL expression (see {@link RsqlFilterFactory#toFilterRule(String)}). The rule keeps the
 * expression as parameter {@value #QUERY_PARAMETER}, so a serialized cursor contains the expression, and
 * {@link RsqlFilterFactory#fromFilterRuleParameters(Map)} parses it again for the next page.
 */
@EqualsAndHashCode( of = { "name", "query" } )
@ToString( of = { "name", "query" } )
public final class RsqlFilterRule implements FilterRule {

    /**
     * The name of the parameter with the RSQL expression.
     */
    public static final String QUERY_PARAMETER = "q";

    private final String name;
    private final String query;
    private final QueryElement filter;

    RsqlFilterRule( final String name, final String query, final QueryElement filter ) {
        this.name = name;
        this.query = query;
        this.filter = filter;
    }

    /**
     * @return the RSQL expression, empty for an empty rule
     */
    public String query() {
        return query;
    }

    @Override
    public Predicate toPredicate( final QueryBuilder cqb ) {
        return filter != null ? filter.toPredicate( cqb ) : cqb.cb()
                .and();
    }

    @Override
    public boolean isEmpty() {
        return filter == null;
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public Map<String, List<String>> parameters() {
        return Map.of( QUERY_PARAMETER, List.of( query ) );
    }
}
