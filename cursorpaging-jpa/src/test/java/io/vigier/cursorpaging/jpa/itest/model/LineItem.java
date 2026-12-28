package io.vigier.cursorpaging.jpa.itest.model;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * An item of a {@link DataRecord}, used to test conditions on the same element of a collection.
 */
@Embeddable
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LineItem {

    @Column( name = "sku" )
    private String sku;

    @Column( name = "qty" )
    private Integer qty;
}
