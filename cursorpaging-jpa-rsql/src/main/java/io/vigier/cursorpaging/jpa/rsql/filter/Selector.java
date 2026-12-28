package io.vigier.cursorpaging.jpa.rsql.filter;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * The selector of an RSQL comparison, split into dot separated segments with an optional element variable in brackets,
 * e.g. {@code orders[o].items[].sku}.
 * <p>
 * A variable is a name ({@code [A-Za-z_][A-Za-z0-9_-]*}), empty ({@code []}, one implicit variable per collection path)
 * or {@code *} (every element). Numeric variables are rejected, because they would read like an index.
 *
 * @param selector the original selector
 * @param segments the segments of the selector
 */
record Selector( String selector, List<Segment> segments ) {

    /**
     * The variable for "every element" of a collection.
     */
    static final String EVERY = "*";

    private static final Pattern SEGMENT = Pattern.compile( "([^\\[\\]]*)(?:\\[([^\\[\\]]*)])?" );
    private static final Pattern VARIABLE_NAME = Pattern.compile( "[A-Za-z_][A-Za-z0-9_-]*" );
    private static final Pattern NUMERIC = Pattern.compile( "\\d+" );

    /**
     * A segment of the selector.
     *
     * @param name  the name of the attribute
     * @param variable the variable of the element, or {@code null} without brackets
     */
    record Segment( String name, String variable ) {

        boolean hasVariable() {
            return variable != null;
        }

        @Override
        public String toString() {
            return hasVariable() ? name + "[" + variable + "]" : name;
        }
    }

    /**
     * An element variable of the selector.
     *
     * @param key          identifies the variable: the selector up to the segment with the variable, including the
     *                     variables of the parent collections (e.g. {@code orders[o].items[i]})
     * @param segmentIndex the index of the segment with the variable (the collection)
     * @param parent       the variable of the parent collection, or {@code null} if the collection is not within an
     *                     element with a variable
     * @param every        {@code true} for {@code [*]}
     */
    record Variable( String key, int segmentIndex, Variable parent, boolean every ) {

        /**
         * The number of variables of this one and its parents.
         */
        int depth() {
            return parent == null ? 1 : parent.depth() + 1;
        }

        /**
         * The index of the first segment of the collection, relative to the parent element.
         */
        int collectionStart() {
            return parent == null ? 0 : parent.segmentIndex() + 1;
        }
    }

    /**
     * Parses a selector.
     *
     * @param selector the selector of the comparison
     * @return the parsed selector
     * @throws IllegalArgumentException if the brackets or a variable are invalid
     */
    static Selector parse( final String selector ) {
        final var parts = selector.split( "\\.", -1 );
        final List<Segment> segments = new ArrayList<>( parts.length );
        for ( final var part : parts ) {
            final var matcher = SEGMENT.matcher( part );
            if ( !matcher.matches() ) {
                throw new IllegalArgumentException( "Invalid selector %s: invalid brackets in %s".formatted( selector,
                        part ) );
            }
            final var variable = matcher.group( 2 );
            if ( variable != null ) {
                validateVariable( selector, variable );
            }
            segments.add( new Segment( matcher.group( 1 ), variable ) );
        }
        return new Selector( selector, List.copyOf( segments ) );
    }

    private static void validateVariable( final String selector, final String variable ) {
        if ( variable.isEmpty() || EVERY.equals( variable ) || VARIABLE_NAME.matcher( variable ).matches() ) {
            return;
        }
        if ( NUMERIC.matcher( variable ).matches() ) {
            throw new IllegalArgumentException(
                    "Invalid selector %s: numeric element variable [%s] is not supported, a variable names an element and is no index".formatted(
                            selector, variable ) );
        }
        throw new IllegalArgumentException(
                "Invalid selector %s: invalid element variable [%s], allowed are [], [*] and names like [a]".formatted( selector,
                        variable ) );
    }

    /**
     * Check if the selector contains an element variable.
     *
     * @return {@code true} if a segment has a variable
     */
    boolean hasVariables() {
        return segments.stream().anyMatch( Segment::hasVariable );
    }

    /**
     * The selector without variables, e.g. {@code orders.items.sku} for {@code orders[o].items[].sku}.
     *
     * @return the plain selector
     */
    String plain() {
        return String.join( ".", segments.stream().map( Segment::name ).toList() );
    }

    /**
     * The element variables of the selector, from the outermost to the innermost collection. Each variable has the
     * variable of the enclosing collection as parent. E.g. for {@code orders[o].items[*].sku}:
     * <ol>
     *     <li>key {@code orders[o]}, segment index 0, no parent</li>
     *     <li>key {@code orders[o].items[*]}, segment index 1, parent {@code orders[o]}, every element</li>
     * </ol>
     * The key contains the variables of the parents, so {@code items[]} within {@code orders[o]} and within
     * {@code orders[p]} are different variables.
     *
     * @return the variables
     */
    List<Variable> variables() {
        final List<Variable> result = new ArrayList<>();
        final var key = new StringBuilder();
        Variable parent = null;
        for ( int i = 0; i < segments.size(); i++ ) {
            final var segment = segments.get( i );
            if ( i > 0 ) {
                key.append( '.' );
            }
            key.append( segment );
            if ( segment.hasVariable() ) {
                parent = new Variable( key.toString(), i, parent, EVERY.equals( segment.variable() ) );
                result.add( parent );
            }
        }
        return result;
    }

    @Override
    public String toString() {
        return selector;
    }
}
