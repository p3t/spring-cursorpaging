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

A collection of basic values (e.g. `@ElementCollection Set<String> keywords`) is addressed by the collection itself:
`Attribute.of( DataRecord_.keywords )` (a `CollectionElementSegment`) has the type of the elements, so
`Filters.attribute( Attribute.of( DataRecord_.keywords ) ).equalTo( "urgent" )` matches the records with the keyword,
and `notEqualTo( "urgent" )` those without it.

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

## Element Filters

### Conditions on the Same Element

Every condition on an attribute path through a collection joins the collection on its own. So two conditions on
`items` may be fulfilled by **different** elements:

```java
void example() {
  // records with an item with SKU "A", and an item (maybe another one) with a quantity > 2
  Filters.and( Filters.attribute( DataRecord_.items, LineItem_.sku ).equalTo( "A" ),
          Filters.attribute( DataRecord_.items, LineItem_.qty ).greaterThan( 2 ) );
}
```

An element filter joins the collection **once** in a correlated subquery and applies all conditions to the same
element. The attributes within an element filter are **relative to the element**:

```java
void example() {
  // records with an item with SKU "A" and a quantity > 2
  Filters.anyMatch( DataRecord_.items, Filters.and(
          Filters.attribute( LineItem_.sku ).equalTo( "A" ),
          Filters.attribute( LineItem_.qty ).greaterThan( 2 ) ) );
}
```

```sql
WHERE EXISTS ( SELECT 1 FROM datarecord_item i WHERE i.datarecord_id = r.id AND i.sku = 'A' AND i.qty > 2 )
```

| Filter                               | Matches the entities …                             | SQL                          |
|--------------------------------------|----------------------------------------------------|------------------------------|
| `Filters.anyMatch( collection, f )`  | with at least one element which fulfills `f`       | `EXISTS (… WHERE f)`         |
| `Filters.noneMatch( collection, f )` | without an element which fulfills `f` (also empty) | `NOT EXISTS (… WHERE f)`     |
| `Filters.allMatch( collection, f )`  | whose elements all fulfill `f` (also empty)        | `NOT EXISTS (… WHERE NOT f)` |

- As in predicate logic, an entity with an **empty** collection fulfills `allMatch`. Combine it with `anyMatch` to
  exclude empty collections.
- For a collection of basic values the element itself is addressed with `Attribute.element( type )`, e.g.
  `Filters.anyMatch( DataRecord_.keywords, Filters.and( Filters.attribute( Attribute.element( String.class ) )
  .greaterThan( "a" ), … ) )`.
- Element filters can be nested; the collection of a nested element filter is relative to the enclosing element.
- A condition which does not refer to the element belongs **outside** of the element filter, e.g.
  `Filters.or( Filters.attribute( DataRecord_.name ).equalTo( "Alpha" ), Filters.anyMatch( DataRecord_.items, … ) )`.
- Element filters are serialized in the cursor. Their attributes are resolved via the full path from the root entity
  (e.g. `items.sku`), so the `AttributeResolver` of the `RequestSerializer` must resolve these paths.

RSQL offers the same with element variables in the selector, see [RSQL](rsql.md#conditions-on-the-same-element).

### Conditions on an Enclosing Scope — `Filters.outer`

Within an element filter all attributes are relative to the element. `Filters.outer( levels, filter )` evaluates a
filter on an **enclosing** scope instead: the root entity, or the element of an enclosing element filter. The
attributes within `outer` are relative to that scope.

It is needed when a condition on an enclosing scope is part of a subexpression which also contains conditions on the
element. For records with an item with SKU "A", which also has a quantity > 2 unless the record is named "Alpha":

```java
void example() {
  Filters.anyMatch( DataRecord_.items, Filters.and(
          Filters.attribute( LineItem_.sku ).equalTo( "A" ),
          Filters.or( Filters.attribute( LineItem_.qty ).greaterThan( 2 ),
                  Filters.outer( 1, Filters.attribute( DataRecord_.name ).equalTo( "Alpha" ) ) ) ) );
}
```

```sql
WHERE EXISTS ( SELECT 1 FROM datarecord_item i WHERE i.datarecord_id = r.id
               AND i.sku = 'A' AND ( i.qty > 2 OR r.name = 'Alpha' ) )
```

The `OR` contains a condition on the same element as `sku`, so it must be part of the subquery, and with it the
condition on `name`. `outer( 1, … )` refers it to the record (`r.name`) instead of the element.

A condition which does not mix with conditions on the element belongs outside of the element filter. Moving it into
an element filter changes the meaning, because `EXISTS` requires an element:

| Filter                                                         | Record "Alpha" without items |
|----------------------------------------------------------------|------------------------------|
| `anyMatch( items, or( sku == A, outer( 1, name == Alpha ) ) )` | no match (no element)        |
| `or( name == Alpha, anyMatch( items, sku == A ) )`             | match                        |

#### Levels

Each element filter adds a scope to a stack, which starts with the root entity. The levels of `outer` are counted on
this stack from the innermost scope: 1 is the scope below the innermost element filter, 2 the one below, etc. Within
`anyMatch( Customer_.orders, anyMatch( Order_.items, … ) )`:

| Within `items`   | Refers to                      | Example attributes |
|------------------|--------------------------------|--------------------|
| (no `outer`)     | the item                       | `sku`, `qty`       |
| `outer( 1, … )`  | the order of the item          | `priority`         |
| `outer( 2, … )`  | the customer (the root entity) | `premium`          |

For customers with an order with an item A, which has a quantity > 2 unless the order has a high priority or the
customer is a premium customer:

```java
void example() {
    Filters.anyMatch( Customer_.orders, Filters.anyMatch( Order_.items, Filters.and(
            Filters.attribute( Item_.sku ).equalTo( "A" ),
            Filters.or( Filters.attribute( Item_.qty ).greaterThan( 2 ),
                    Filters.outer( 1, Filters.attribute( Order_.priority ).equalTo( Priority.HIGH ) ),
                    Filters.outer( 2, Filters.attribute( Customer_.premium ).equalTo( true ) ) ) ) ) );
}
```

- The stack does not follow the join path: an element filter within `outer` adds its scope on top of the whole stack.
  Within `anyMatch( items, outer( 1, anyMatch( keywords, … ) ) )` the stack is root, item, keyword, although
  `keywords` is joined from the root: `outer( 1, … )` within `keywords` refers to the item, `outer( 2, … )` to the
  root.
- `outer` does not compose: an `outer` within an `outer` counts from the innermost scope as well, so
  `outer( 1, outer( 1, f ) )` is `outer( 1, f )`. Use `outer( 2, f )` to go up two scopes.

RSQL creates `outer` filters automatically, see [RSQL](rsql.md#conditions-on-the-same-element).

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
