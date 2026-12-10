package io.vigier.cursorpaging.jpa.rsql.filter.model;

import java.time.Instant;

/**
 * Element entity of the collection {@code items} of {@link TestEntity}.
 */
@SuppressWarnings( "unused" )
public class TestItem {
    private String sku;
    private Integer qty;
    private Instant deliveredAt;
}
