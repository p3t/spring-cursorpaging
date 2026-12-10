package io.vigier.cursorpaging.jpa.rsql.filter;

import java.util.List;
import lombok.Getter;
import lombok.experimental.Accessors;

/**
 * Thrown for a selector which is not supported, e.g. not registered with
 * {@link RsqlFilterFactory#withSelectors(java.util.function.UnaryOperator)} or not resolvable to an attribute.
 */
@Getter
@Accessors( fluent = true )
public class RsqlUnsupportedSelectorException extends RsqlException {

    /**
     * The unsupported selector.
     */
    private final String selector;

    /**
     * The supported selectors, if the factory restricts the selectors, otherwise empty.
     */
    private final List<String> supportedSelectors;

    public RsqlUnsupportedSelectorException( final String selector, final List<String> supportedSelectors,
            final Throwable cause ) {
        super( message( selector, supportedSelectors ), cause );
        this.selector = selector;
        this.supportedSelectors = List.copyOf( supportedSelectors );
    }

    public RsqlUnsupportedSelectorException( final String selector, final List<String> supportedSelectors ) {
        this( selector, supportedSelectors, null );
    }

    private static String message( final String selector, final List<String> supportedSelectors ) {
        return supportedSelectors.isEmpty() ? "Unsupported selector '%s'".formatted( selector )
                                            : "Unsupported selector '%s'. Supported selectors: %s".formatted(
                                                    selector, String.join( ", ", supportedSelectors ) );
    }

    /**
     * The exception for the selector with the prefix of a scope, e.g. {@code item.qty} for {@code qty}.
     *
     * @param prefix             the prefix of the scope
     * @param supportedSelectors the supported selectors of the factory with the scope, or empty to use the supported
     *                           selectors of the scope with the prefix
     * @return the new exception
     */
    RsqlUnsupportedSelectorException withPrefix( final String prefix, final List<String> supportedSelectors ) {
        final var supported = supportedSelectors.isEmpty() ? this.supportedSelectors.stream()
                .map( s -> prefix + s )
                .toList() : supportedSelectors;
        return new RsqlUnsupportedSelectorException( prefix + selector, supported, getCause() );
    }
}
