package io.vigier.cursorpaging.jpa.rsql.filter;

/**
 * Defines how the operands of an AND which only contain comparisons of a scope are combined into scope filters (see
 * {@link RsqlFilterFactory#withScope(String, RsqlFilterFactory, java.util.function.UnaryOperator, RsqlScopeGrouping)}).
 */
public enum RsqlScopeGrouping {

    /**
     * All operands of the scope within an AND form one scope filter, e.g. with the scope {@code item.} the expression
     * {@code (item.sku==A;item.qty=gt=2);(item.sku==B;item.qty=gt=5)} creates one scope filter (which requires one
     * item with both SKUs).
     */
    SHARED,

    /**
     * Each AND group in parentheses which only contains comparisons of the scope forms its own scope filter. The other
     * operands of the scope (comparisons and OR groups) form one shared scope filter. E.g. with the scope
     * {@code item.} the expression {@code (item.sku==A;item.qty=gt=2);(item.sku==B;item.qty=gt=5)} creates two scope
     * filters (one item like A and one item like B), but {@code item.sku==A;(item.qty==1,item.qty==2)} creates one.
     * <p>
     * Only the outermost groups are separated: within a group, all comparisons form one scope filter. Two scope
     * filters can be matched by the same element.
     */
    PER_AND_GROUP
}
