package io.vigier.cursorpaging.jpa.rsql.filter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The allowed selectors of a {@link RsqlFilterFactory} (see
 * {@link RsqlFilterFactory#withSelectors(java.util.function.UnaryOperator)}): a selector is the name of an attribute
 * path, or an alias of it, or starts with an allowed prefix. Instances are immutable, each method returns a new
 * instance.
 * <pre>{@code
 * factory.withSelectors( s -> s
 *         .attribute( "name" )                         // name -> name
 *         .attribute( "status", "lifecycleStatus" )    // alias
 *         .attributeIgnoreCase( "id", "externalId" )   // alias with case-insensitive comparison
 *         .prefix( "labels." )                         // labels.<key> -> labels.<key>
 *         .anyOf( "contact", "email", "phone" )        // matches any of the paths
 *         .handler( "tag", tagHandler ) );             // see RsqlSelectorHandler
 * }</pre>
 */
public final class RsqlSelectors {

    private static final RsqlSelectors EMPTY = new RsqlSelectors( Map.of(), List.of(), Map.of() );

    /**
     * The attribute paths of a selector.
     *
     * @param paths      the attribute paths, more than one for {@link #anyOf(String, String...)}
     * @param ignoreCase compare strings case-insensitive
     */
    record Target( List<String> paths, boolean ignoreCase ) {

        Target( final String path, final boolean ignoreCase ) {
            this( List.of( path ), ignoreCase );
        }

        String path() {
            return paths.getFirst();
        }
    }

    private final Map<String, Target> attributes;
    private final List<String> prefixes;
    private final Map<String, RsqlSelectorHandler> handlers;

    private RsqlSelectors( final Map<String, Target> attributes, final List<String> prefixes,
            final Map<String, RsqlSelectorHandler> handlers ) {
        this.attributes = attributes;
        this.prefixes = prefixes;
        this.handlers = handlers;
    }

    static RsqlSelectors empty() {
        return EMPTY;
    }

    /**
     * Allow the selector for the attribute path with the same name.
     *
     * @param selector the selector and attribute path, e.g. {@code name} or {@code auditInfo.createdAt}
     * @return the new selectors
     */
    public RsqlSelectors attribute( final String selector ) {
        return attribute( selector, selector );
    }

    /**
     * Allow the selector as alias of the attribute path.
     *
     * @param selector the selector, e.g. {@code created}
     * @param path     the attribute path, e.g. {@code auditInfo.createdAt}
     * @return the new selectors
     */
    public RsqlSelectors attribute( final String selector, final String path ) {
        return withAttribute( selector, new Target( path, false ) );
    }

    /**
     * Allow the selector as alias of the attribute path, with case-insensitive comparisons of string values.
     *
     * @param selector the selector, e.g. {@code id}
     * @param path     the attribute path, e.g. {@code externalId}
     * @return the new selectors
     */
    public RsqlSelectors attributeIgnoreCase( final String selector, final String path ) {
        return withAttribute( selector, new Target( path, true ) );
    }

    /**
     * Allow the selector for several attribute paths: a comparison matches if it matches any of the paths, e.g.
     * {@code anyOf( "contact", "billingAddress.email", "shippingAddress.email" )}. A negated comparison ({@code !=},
     * {@code =out=}) matches if it matches none of the paths and at least one path is not {@code null} (as for one
     * attribute, a {@code null} value never matches a negated comparison). The paths cannot go through a collection.
     *
     * @param selector the selector
     * @param paths    the attribute paths
     * @return the new selectors
     */
    public RsqlSelectors anyOf( final String selector, final String... paths ) {
        if ( paths.length == 0 ) {
            throw new IllegalArgumentException( "anyOf requires at least one path" );
        }
        return withAttribute( selector, new Target( List.of( paths ), false ) );
    }

    /**
     * Allow all selectors with the prefix, as attribute paths with the same name, e.g. the entries of a map attribute
     * ({@code labels.}).
     *
     * @param prefix the prefix, e.g. {@code labels.}
     * @return the new selectors
     */
    public RsqlSelectors prefix( final String prefix ) {
        final var newPrefixes = new ArrayList<>( prefixes );
        newPrefixes.add( prefix );
        return new RsqlSelectors( attributes, List.copyOf( newPrefixes ), handlers );
    }

    /**
     * Allow the selector with a handler (see {@link RsqlFilterFactory#withSelector(String, RsqlSelectorHandler)}).
     *
     * @param selector the selector
     * @param handler  creates the filter of a comparison of the selector
     * @return the new selectors
     */
    public RsqlSelectors handler( final String selector, final RsqlSelectorHandler handler ) {
        final var newHandlers = new HashMap<>( handlers );
        newHandlers.put( selector, handler );
        return new RsqlSelectors( attributes, prefixes, Map.copyOf( newHandlers ) );
    }

    private RsqlSelectors withAttribute( final String selector, final Target target ) {
        final var newAttributes = new LinkedHashMap<>( attributes );
        newAttributes.put( selector, target );
        return new RsqlSelectors( Collections.unmodifiableMap( newAttributes ), prefixes, handlers );
    }

    Map<String, RsqlSelectorHandler> handlers() {
        return handlers;
    }

    Optional<Target> target( final String selector ) {
        final var target = attributes.get( selector );
        if ( target != null ) {
            return Optional.of( target );
        }
        return prefixes.stream()
                .filter( prefix -> selector.length() > prefix.length() && selector.startsWith( prefix ) )
                .findFirst()
                .map( prefix -> new Target( selector, false ) );
    }

    /**
     * The allowed selectors (without handlers), with {@code <key>} for a prefix.
     */
    List<String> names() {
        final var names = new ArrayList<>( attributes.keySet() );
        prefixes.forEach( prefix -> names.add( prefix + "<key>" ) );
        return names;
    }
}
