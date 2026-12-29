package io.vigier.cursorpaging.jpa.rsql.filter.model;

import java.util.Set;

/**
 * Element of the collection {@code items} of {@link TestEntity}.
 */
@SuppressWarnings( "unused" )
public class Item {
    private String sku;
    private Integer qty;
    private Set<String> tags;
}
