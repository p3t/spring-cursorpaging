package io.vigier.cursorpaging.jpa.rsql.filter.model;

import java.util.UUID;

/**
 * Simple entity model class for testing RSQL filter factory.
 */
public class TestEntity {

    private UUID id;
    private String name;
    private Integer age;
    private AuditInfo auditInfo;
    private java.util.Map<String, String> labels;
}

