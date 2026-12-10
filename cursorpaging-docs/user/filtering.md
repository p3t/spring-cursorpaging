# Filtering

Filters restrict the result set of a page request.
They are applied as additional `WHERE` conditions to the underlying JPA criteria query.

## Simple Equality / In

```java
void example() {
    PageRequest.create( b -> b.asc( DataRecord_.id )
            .filter( Filters.attribute( DataRecord_.name )
                    .equalTo( "Alpha" ) ) );
}
```

When multiple values are given, an `IN` clause is used:

```java
void example() {
    PageRequest.create( b -> b.asc( DataRecord_.id )
            .filter( Filters.attribute( DataRecord_.name )
                    .in( "Alpha", "Bravo" ) ) );
}
```

## Like (Pattern Matching)

```java
void example() {
    Filter nameLike = Filters.attribute( DataRecord_.name )
            .like( "%lpha%" );

    // Multiple patterns result in an OR-like condition
    Filter multiLike = Filters.attribute( DataRecord_.name )
            .like( "Alph%", "Bra%" );
}
```

## Ignore Case

Enable case-insensitive comparison with `ignoreCase(…)` or `withIgnoreCase()`:

```java
void example() {
    Filter f = Filters.ignoreCase( DataRecord_.name )
            .like( "%ALPHA%" );
    // Also works with equalTo / in
    Filter eq = Filters.ignoreCase( DataRecord_.name )
            .equalTo( "alpha" );
}
```

## Comparison Operators

```java
void example() {
    Filters.attribute( createdAt )
            .greaterThan( someInstant );
    Filters.attribute( createdAt )
            .greaterThanOrEqualTo( someInstant );
    Filters.attribute( createdAt )
            .lessThan( someInstant );
    Filters.attribute( createdAt )
            .lessThanOrEqualTo( someInstant );
}
```

## Filtering by Related Entity Attributes

### To-One Relationships

```java
void example() {
    PageRequest.create( b -> b.asc( DataRecord_.id )
            .filter( Filters.attribute( DataRecord_.securityClass, SecurityClass_.level )
                    .equalTo( 0 ) ) );
}
```

### To-Many Relationships

```java
void example() {
    PageRequest.create( b -> b.asc( DataRecord_.id )
            .filter( Filters.attribute( DataRecord_.tags, Tag_.name )
                    .in( "green", "red" ) ) );
}
```

A positive condition (`equalTo`, `in`, `like`) matches entities with **at least one** element which fulfills the
condition. A negated condition (`notEqualTo`, `notIn`, `notLike`) matches entities with **no** element which fulfills
the positive condition, including entities with an empty collection. It is created as a correlated subquery:

```java
void example() {
    // records which are not tagged "red" (also records without any tag)
    PageRequest.create( b -> b.asc( DataRecord_.id )
            .filter( Filters.attribute( DataRecord_.tags, Tag_.name )
                    .notEqualTo( "red" ) ) );
}
```

```sql
WHERE NOT EXISTS ( SELECT 1 FROM datarecord_tag dt JOIN tag t ON … WHERE dt.datarecord_id = r.id AND t.name = 'red' )
```

A plain `NOT` on the joined collection would instead match records with *some* other tag (e.g. `{red, blue}`), and no
record without tags. This applies to every attribute path with a segment (except the last one) of a `Collection` or
`Map` type, see `Attribute.hasCollectionInPath()`. The segments created from the JPA metamodel (e.g.
`DataRecord_.tags`) or by the `JpaMetamodelAttributeResolver` have this type for `@OneToMany`, `@ManyToMany` and
`@ElementCollection` attributes. Declare the collection type when creating a segment by name, e.g.
`Attribute.of( "tags", Set.class, "name", String.class )`.

### Conditions on One Element of a Collection (EXISTS)

`Filters.exists` applies a filter of the element type in a correlated `EXISTS` subquery. All conditions of the element
filter apply to the **same** element, and each entity is returned only once:

```java
void example() {
    // records with a tag named "red" or "blue"
    PageRequest.create( b -> b.asc( DataRecord_.id )
            .filter( Filters.exists( DataRecord_.TAGS, Tag.class,
                    Filters.attribute( Tag_.name ).in( "red", "blue" ) ) ) );

    // records with a tag "red" and a (different) tag "green": two EXISTS filters
    PageRequest.create( b -> b.asc( DataRecord_.id )
            .filter( Filters.and(
                    Filters.exists( DataRecord_.TAGS, Tag.class, Filters.attribute( Tag_.name ).equalTo( "red" ) ),
                    Filters.exists( DataRecord_.TAGS, Tag.class, Filters.attribute( Tag_.name ).equalTo( "green" ) ) ) ) );
}
```

The collection can also be reached through to-one associations, e.g. `Filters.exists( "customer.orders", Order.class,
… )`. `Filters.notExists` matches the entities without a matching element (an empty element filter, e.g. `Filters.and()`,
matches every element). The filter is a `FilterRule` without parameters: use `Rules.where( DataRecord_.tags )
.anyMatch( … )` / `.noneMatch( … )` for a named rule which can be restored from a cursor (see
[Filter Rules](filter-rules.md)).

### Map Entries

An entry of a map attribute with basic values (e.g. `@ElementCollection Map<String, String> labels`) is addressed with
`MapEntrySegment.of( mapAttributeName, key, valueType )`:

```java
void example() {
  final var color = Attribute.of(MapEntrySegment.of("labels", "color", String.class));
    PageRequest.create( b -> b.asc( DataRecord_.id )
            .filter( Filters.attribute( color ).equalTo( "red" ) ) );
}
```

The map is joined with `LEFT JOIN … ON KEY(labels) = 'color'` and the condition applies to the value of this entry.
Each filter on a map entry uses its own join, so a filter matches at most one entry per entity and does not create
duplicate rows. An entity without the entry has a `NULL` value: it does not match `equalTo`, `notEqualTo`, `like`
or a comparison. Map entries can be used in filters only: ordering a page by a map entry is not supported.

## Combining Filters — AND / OR

Use `Filters.and(…)` and `Filters.or(…)` to combine multiple filters:

```java
void example() {
    var redAlpha = Filters.and( Filters.attribute( DataRecord_.name )
            .equalTo( "Alpha" ), Filters.attribute( DataRecord_.tags, Tag_.name )
            .equalTo( "red" ) );

    var greenBravo = Filters.and( Filters.attribute( DataRecord_.name )
            .equalTo( "Bravo" ), Filters.attribute( DataRecord_.tags, Tag_.name )
            .equalTo( "green" ) );

    PageRequest.create( b -> b.desc( DataRecord_.id )
            .filter( Filters.or( redAlpha, greenBravo ) ) );
}
```

## Adding Filters to an Existing Request

`PageRequest.copy(…)` lets you derive a new request while preserving positions and other settings:

```java
void example() {
    PageRequest<DataRecord> withFilter = request.copy( b -> b.filter( Filters.attribute( DataRecord_.name )
            .equalTo( "Alpha" ) ) );
}
```

## The `Filter.create` Builder

For fine-grained control you can build a `Filter` directly:

```java
void example() {
    Filter f = Filter.create( b -> b.attribute( DataRecord_.name )
            .withIgnoreCase()
            .like( "%r%" ) );
}
```

---

Next: [Custom Filter Rules](filter-rules.md) · [RSQL Filtering](rsql.md)
