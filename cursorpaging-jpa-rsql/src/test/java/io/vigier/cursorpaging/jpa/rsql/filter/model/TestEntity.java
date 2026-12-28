package io.vigier.cursorpaging.jpa.rsql.filter.model;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Simple entity model class for testing RSQL filter factory.
 */
@SuppressWarnings( "unused" )
public class TestEntity {
    private UUID id;
    private String name;
    private Integer age;
    private AuditInfo auditInfo;
    private Map<String, String> labels;
    private Set<Item> items;
    private Set<String> keywords;
}

