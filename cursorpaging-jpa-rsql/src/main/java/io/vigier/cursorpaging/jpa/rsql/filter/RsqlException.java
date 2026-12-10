package io.vigier.cursorpaging.jpa.rsql.filter;

/**
 * Base class of the exceptions for an invalid RSQL expression, e.g. to map all of them to a {@code 400 Bad Request}
 * response. The message describes the problem for the client and does not contain internal details (e.g. of the JPA
 * metamodel); these are available as cause.
 */
public class RsqlException extends IllegalArgumentException {

    public RsqlException( final String message ) {
        super( message );
    }

    public RsqlException( final String message, final Throwable cause ) {
        super( message, cause );
    }
}
