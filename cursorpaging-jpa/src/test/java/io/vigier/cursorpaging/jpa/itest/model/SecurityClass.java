package io.vigier.cursorpaging.jpa.itest.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import java.util.Set;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.FieldNameConstants;

@Entity
@Table( name = "securityclass" )
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Getter
@ToString
@EqualsAndHashCode( onlyExplicitlyIncluded = true )
@FieldNameConstants
public class SecurityClass implements Comparable<SecurityClass> {

    @EqualsAndHashCode.Include
    @Id
    private int level;

    @Column( name = "name" )
    private String name;

    /**
     * Inverse side of {@link AccessEntry#getSecurityClass()} (read-only, used in filters).
     */
    @OneToMany( mappedBy = "securityClass" )
    @ToString.Exclude
    private Set<AccessEntry> accessEntries;

    @Override
    public int compareTo( final SecurityClass o ) {
        return Integer.compare( level, o.level );
    }
}
