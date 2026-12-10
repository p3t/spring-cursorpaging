# RSQL / FIQL Filtering (`cursorpaging-jpa-rsql`)

The `cursorpaging-jpa-rsql` module lets clients pass filter expressions as compact,
URL-friendly [RSQL / FIQL](https://github.com/jirutka/rsql-parser) query strings.

## Dependency

```xml

<dependency>
  <groupId>io.vigier.cursorpaging</groupId>
  <artifactId>cursorpaging-jpa-rsql</artifactId>
  <version>${cursorpaging.version}</version>
</dependency>
```

## Setup

Create an `RsqlFilterFactory` bean for each entity. It needs an `EntityManager` so that attribute types (including
embedded/related paths) are resolved automatically via the JPA metamodel:

```java

@Configuration
public class RsqlConfig {

    @Bean
    public RsqlFilterFactory<DataRecord> dataRecordRsqlFilterFactory( final EntityManager entityManager ) {
        return RsqlFilterFactory.of( entityManager, DataRecord.class );
    }

    // restore the RSQL filter rules of a cursor (see "Filters in a Cursor")
    @Bean
    public RequestSerializer<DataRecord> dataRecordRequestSerializer( final RequestSerializerFactory serializerFactory,
            final RsqlFilterFactory<DataRecord> rsqlFilterFactory ) {
        return serializerFactory.configure( DataRecord.class,
                        b -> b.filterRuleFactory( rsqlFilterFactory.filterRuleName(),
                                rsqlFilterFactory::fromFilterRuleParameters ) )
                .forEntity( DataRecord.class );
    }
}
```

> **API change:** the public constructor `new RsqlFilterFactory<>( entityManager, managedType )` was replaced by the
> factory methods `RsqlFilterFactory.of( entityManager, DataRecord.class )` and
> `RsqlFilterFactory.of( entityManager, managedType )`.

## Using RSQL Filters in a Controller

Accept the RSQL expression as a query parameter and convert it with the factory:

```java

@RestController
@RequestMapping( "/api/v1/datarecord" )
@RequiredArgsConstructor
public class DataRecordController {

    private final DataRecordRepository dataRecordRepository;
    private final RequestSerializer<DataRecord> serializer;
    private final RsqlFilterFactory<DataRecord> rsqlFilterFactory;

    @GetMapping( path = "/rsql", produces = MediaType.APPLICATION_JSON_VALUE )
    public CollectionModel<DtoDataRecord> queryDataRecords( @RequestParam( "q" ) final String rsqlQuery,
            @RequestParam @MaxSize( 20 ) final Optional<Integer> pageSize,
            @RequestParam( value = "sort", required = false ) final Optional<List<String>> sort,
            @RequestParam( value = "cursor", required = false ) final Optional<Base64String> cursor ) {

        // a filter rule keeps the RSQL expression, so it can be restored from the cursor
        final var filter = rsqlFilterFactory.toFilterRule( rsqlQuery );

        PageRequest<DataRecord> request = cursor.map( serializer::toPageRequest )
                .orElseGet( () -> PageRequest.<DataRecord>builder()
                        .filter( filter )
                        .apply( b -> applySort( sort.orElse( List.of() ), b ) )
                        .build() )
                .withPageSize( pageSize.orElse( 10 ) );

        final var page = dataRecordRepository.loadPage( request );
        // … build response with self/next links
    }
}
```

## RSQL Syntax Quick Reference

The complete default operator set of `rsql-parser` is supported:

| Operator      | Meaning                  | Example                             |
|---------------|--------------------------|-------------------------------------|
| `==`          | equal                    | `name==John`                        |
| `!=`          | not equal                | `name!=John`                        |
| `=in=`        | in (multi-value)         | `name=in=(Alice,Bob,Charlie)`       |
| `=out=`       | not in (multi-value)     | `name=out=(Alice,Bob)`              |
| `=gt=` / `>`  | greater than             | `age=gt=30`, `age>30`               |
| `=ge=` / `>=` | greater than or equal to | `age=ge=18`, `age>=18`              |
| `=lt=` / `<`  | less than                | `age=lt=50`, `age<50`               |
| `=le=` / `<=` | less than or equal to    | `age=le=65`, `age<=65`              |
| `;`           | AND                      | `name==John;age=gt=25`              |
| `,`           | OR                       | `name==Alice,name==Bob`             |
| `()`          | grouping                 | `(name==Alice,name==Bob);age=gt=20` |

### Wildcards

In the arguments of `==` and `!=` on **string** attributes, `*` acts as a wildcard and is translated into an SQL
`LIKE` / `NOT LIKE` condition:

| Expression      | Resulting condition          |
|-----------------|------------------------------|
| `name==Jo*`     | `name LIKE 'Jo%'`            |
| `name==*ohn*`   | `name LIKE '%ohn%'`          |
| `name!=Jo*`     | `name NOT LIKE 'Jo%'`        |
| `name==Jo\*hn`  | `name = 'Jo*hn'` (escaped)   |
| `name==10%_*`   | `name LIKE '10\%\_%' ESCAPE '\'` |

Notes:

- Wildcards are only interpreted for `==` and `!=`, not for `=in=` / `=out=`, and only for `String` attributes.
- In `LIKE` patterns, `%`, `_` and `\` are escaped (with `\` as `LIKE` escape character) and therefore match literally.

### Semantics of the negating operators

`!=` and `=out=` map to the `NOT_EQUAL_TO` filter type, which mirrors the `EQUAL_TO` / `=in=` handling: with a single
value it becomes `<> value`, with several values a `not in (…)` condition. As in SQL, rows where the attribute is
`NULL` do **not** match a negated condition.

On a path through a collection (e.g. `tags.name`), a negated condition means "no element matches": `tags.name!=red`
and `tags.name=out=(red,blue)` match the entities without such a tag, including entities without any tag (see
[Filtering](filtering.md#to-many-relationships)). The same applies to `!=` with a wildcard (`tags.name!=re*`).

### Dotted Paths

Paths are resolved through the JPA metamodel, e.g.:

```
auditInfo.createdAt=gt=2024-01-01T00:00:00Z
```

A segment after a collection attribute addresses an attribute of its elements, e.g. `tags.name==red`.

### Map Entries

The segments after a map attribute with basic values are the key of a map entry. All remaining segments form the key,
so keys may contain dots:

```
labels.color==red
labels.color=out=(red,blue)
labels.app.kubernetes.io==web    # key "app.kubernetes.io"
```

See [Filtering](filtering.md#map-entries) for the semantics. A negated condition (`!=`, `=out=`) does not match
entities without the entry.

### Paths through Collections

A path through a collection of entities (one-to-many or many-to-many association) compares the elements of the
collection in an `EXISTS` subquery, so each entity is returned once:

| Expression            | Matches the entities …                                 |
|-----------------------|--------------------------------------------------------|
| `tags.name==red`      | with a tag `red`                                       |
| `tags.name=in=(a,b)`  | with a tag `a` or `b`                                  |
| `tags.name!=red`      | without a tag `red` (also the entities without tags)   |
| `tags.name=out=(a,b)` | with neither tag `a` nor tag `b`                       |
| `tags.name==r*`       | with a tag starting with `r`                           |

A negated comparison is the `NOT EXISTS` of the positive comparison, i.e. `tags.name!=red` does **not** match an
entity with the tags `red` and `blue`. Each comparison uses its own subquery: `tags.name==red;tags.name==blue` matches
the entities with both tags. To apply several conditions to the same element, use a
[collection scope](#scopes).

The collection can be reached through to-one associations (`customer.orders.total=gt=100`), and the path after the
collection can contain another collection (`orders.items.sku==A`).

The `EXISTS` subquery is used for collections of entities. A path through a collection of embeddable values, or any
path through a collection if the factory has a customized attribute resolver (`withAttributeResolver`) and no
`withSelectors` (so the customized resolver is not bypassed), is resolved by the attribute resolver instead. It creates
a plain filter on the joined collection with the same semantics: a positive comparison matches entities with at least
one matching element, a negated one is a `NOT EXISTS` (see [Filtering](filtering.md#to-many-relationships)). Maps are
addressed by entry (see [Map Entries](#map-entries)).

### Value Converter

A `RsqlValueConverter` converts the raw arguments before they are converted to the attribute type, e.g. to normalize
values in the same way as the stored data. It is not called for arguments with a `*` wildcard, because these are
`LIKE` patterns:

```java
@Bean
public RsqlFilterFactory<DataRecord> dataRecordRsqlFilterFactory( final EntityManager entityManager ) {
    return RsqlFilterFactory.of( entityManager, DataRecord.class )
            .withValueConverter( ( attribute, value ) -> attribute.name().startsWith( "labels." )
                                                         ? value.toLowerCase()
                                                         : value );
}
```

`RsqlValueConverters` provides common converters, which can be combined with `andThen`:

```java
return RsqlFilterFactory.of( entityManager, DataRecord.class )
        .withValueConverter( RsqlValueConverters.caseInsensitiveEnums()                 // status==active
                .andThen( RsqlValueConverters.dateAsStartOfDay( ZoneOffset.UTC ) )       // created=ge=2024-11-01
                .andThen( RsqlValueConverters.relativeTime() ) );                        // created=ge=-7d
```

| Converter                  | Attributes | Example                                                                     |
|----------------------------|------------|-----------------------------------------------------------------------------|
| `caseInsensitiveEnums()`   | enums      | `active` → `ACTIVE`; an unknown value is rejected with the supported values |
| `dateAsStartOfDay( zone )` | `Instant`  | `2024-11-01` → start of the day in the zone                                 |
| `relativeTime()`           | `Instant`  | `-7d`, `+12h`: sign, number and unit `s`, `m`, `h`, `d` or `w`              |

To reject a value, a converter throws an `IllegalArgumentException` with a message for the client. It becomes a
`RsqlInvalidValueException`, e.g. `Invalid value 'green' for selector 'color': Supported values: red, blue`.

### Restricting and Mapping Selectors

By default, every attribute path of the root entity can be used as selector, including paths to related entities.
For a public API, allow only some selectors (and map aliases to attribute paths) with `withSelectors`:

```java
@Bean
public RsqlFilterFactory<DataRecord> dataRecordRsqlFilterFactory( final EntityManager entityManager ) {
    return RsqlFilterFactory.of( entityManager, DataRecord.class )
            .withSelectors( s -> s
                    .attribute( "name" )                               // name -> name
                    .attribute( "created", "auditInfo.createdAt" )     // alias
                    .attributeIgnoreCase( "owner", "auditInfo.createdBy" )
                    .attribute( "tag", "tags.name" )                   // path through a collection (EXISTS)
                    .anyOf( "contact", "email", "phone" )              // matches any of the paths
                    .prefix( "labels." ) );                            // labels.<key>
}
```

A negated comparison of an `anyOf` selector (`contact!=x`) matches if no path matches and at least one path is not
`NULL`. The paths of `anyOf` cannot go through a collection.

A selector which is not allowed causes a `RsqlUnsupportedSelectorException` with the list of the supported selectors,
e.g. `Unsupported selector 'age'. Supported selectors: contact, created, labels.<key>, name, owner, tag`. The selectors of handlers
(`withSelector`, or `handler( … )` of `withSelectors`) and of scopes are always allowed; the selectors of a scope are
listed with its prefix (or as `item.*` if the factory of the scope does not restrict its selectors).

For other mappings, `withAttributeResolver` customizes the resolver of the selectors.

### Limiting the Number of Comparisons

`withMaxComparisons( n )` rejects expressions with more than `n` comparisons with a `RsqlLimitExceededException`. The
limit of the factory of a scope applies to all comparisons of the scope, e.g. to limit the joins of an `EXISTS`
subquery:

```java
return RsqlFilterFactory.of( entityManager, Order.class )
        .withMaxComparisons( 50 )
        .withCollectionScope( "item.", "items", itemFactory -> itemFactory.withMaxComparisons( 10 ),
                RsqlScopeGrouping.SHARED );
```

### Errors

All exceptions for an invalid expression extend `RsqlException` (an `IllegalArgumentException`), so they can be mapped
to one `400 Bad Request` response. The messages are meant for the client and do not contain internal details (these
are available as cause):

| Exception                          | Example message                                                     |
|------------------------------------|---------------------------------------------------------------------|
| `RsqlSyntaxException`              | `Invalid RSQL expression 'name==': Encountered …`                     |
| `RsqlUnsupportedSelectorException` | `Unsupported selector 'age'. Supported selectors: …`               |
| `RsqlUnsupportedOperatorException` | `Operator =x= is not supported for selector 'name'`                 |
| `RsqlInvalidValueException`        | `Invalid value 'abc' for selector 'age'`                            |
| `RsqlLimitExceededException`       | `The expression has 12 comparisons, the maximum is 10`              |

```java
@ExceptionHandler( RsqlException.class )
ResponseEntity<ProblemDetail> invalidQuery( final RsqlException e ) {
    return ResponseEntity.badRequest().body( ProblemDetail.forStatusAndDetail( HttpStatus.BAD_REQUEST, e.getMessage() ) );
}
```

### Filters in a Cursor

The filter of a plain attribute comparison is serialized into the cursor. A `FilterRule` (e.g. of a selector handler,
a scope, a path through a collection or an `anyOf` selector) is not serialized on its own: restoring a cursor with
such a rule fails. Therefore, use `toFilterRule` if the page request is serialized into a cursor. It creates a rule
which keeps the RSQL expression as parameter `q`, so the next page parses the expression again:

```java
final var rule = rsqlFilterFactory.toFilterRule( rsqlQuery );   // empty rule for a blank expression

// register the factory of the rule with the serializer
RequestSerializer.create( b -> b.filterRuleFactory( rsqlFilterFactory.filterRuleName(),
        rsqlFilterFactory::fromFilterRuleParameters ) );
```

The default rule name is `RSQL`; `withFilterRuleName( … )` sets another name.

## Custom Selectors

Some selectors do not map to one attribute path, e.g. a condition on a collection that needs a subquery, or an OR
over two paths. Register a `RsqlSelectorHandler` for such a selector. The handler gets the `RsqlComparison`
(selector, operator, raw arguments) and returns any `QueryElement`, e.g. a `FilterRule`.

`comparison.toFilter( attribute )` creates the filter of the comparison on any attribute, with the same semantics as a
normal selector (operator mapping, `*` wildcards, value conversion). With `Filters.exists` / `Filters.notExists`, a
selector `tag` can match "has one of the tags" and, if negated, "has none of the tags":

```java
private static final Attribute TAG_NAME = Attribute.of( "name", String.class );

return RsqlFilterFactory.of( entityManager, DataRecord.class )
        .withSelector( "tag", comparison -> comparison.isNegated()
            ? Filters.notExists( "tags", Tag.class, comparison.negate().toFilter( TAG_NAME ) )
            : Filters.exists( "tags", Tag.class, comparison.toFilter( TAG_NAME ) ) );
```

`RsqlComparison` also provides `isNegated()`, `isEquality()`, `hasWildcard()`, `values()` (wildcard escapes resolved),
`likePatterns()` and `negate()` (swaps `==`/`!=` and `=in=`/`=out=`). The value converter of the factory is not applied
to the arguments of a handler; pass one to `toFilter( attribute, valueConverter )` if needed.

## Scopes

A scope parses all comparisons with a selector prefix with the factory of another entity, and wraps the result. Use
it if several conditions must apply to the same element of a collection.

For a collection attribute (one-to-many or many-to-many association), `withCollectionScope` creates the factory of the
element type and wraps the result into an `EXISTS` subquery (see `Filters.exists`), so each entity is returned once:

```java
return RsqlFilterFactory.of( entityManager, Order.class )
        .withCollectionScope( "item.", "items" );    // item.sku==A;item.qty=gt=2
```

The element factory uses the value converter of the factory. A customizer can restrict or extend it:

```java
return RsqlFilterFactory.of( entityManager, Order.class )
        .withCollectionScope( "item.", "items",
                itemFactory -> itemFactory.withAttributeResolver( resolver -> selector -> {
                    if ( !Set.of( "sku", "qty" ).contains( selector ) ) {
                        throw new IllegalArgumentException( "Unsupported selector: item." + selector );
                    }
                    return resolver.resolve( selector );
                } ),
                RsqlScopeGrouping.SHARED );
```

For other cases, `withScope` takes any factory and a wrapper which creates the filter of the root entity:

```java
final var itemFactory = RsqlFilterFactory.of( entityManager, Item.class );
return RsqlFilterFactory.of( entityManager, Order.class )
        .withScope( "item.", itemFactory, ItemExistsRule::new );
```

Within an AND, all operands which only contain comparisons of the scope form **one** scope filter:

| Expression                                       | Filter                                                  |
|--------------------------------------------------|---------------------------------------------------------|
| `status==OPEN;item.sku==A;item.qty=gt=2`         | `status = OPEN` and one scope filter `sku==A;qty=gt=2`  |
| `(item.sku==A;item.qty=gt=2),item.sku==B`        | one scope filter for the complete expression            |
| `item.sku==A;(status==OPEN,item.qty=gt=2)`       | `sku==A` and `qty=gt=2` are two separate scope filters  |

### One Scope Filter per AND Group

With the default grouping, a query cannot ask for several elements, e.g. "an order with an item like A **and** an
item like B": `(item.sku==A;item.qty=gt=2);(item.sku==B;item.qty=gt=5)` forms one scope filter, which no single item
can match. With `RsqlScopeGrouping.PER_AND_GROUP`, each AND group in parentheses which only contains comparisons of the
scope forms its own scope filter:

```java
return RsqlFilterFactory.of( entityManager, Order.class )
        .withCollectionScope( "item.", "items", itemFactory -> itemFactory, RsqlScopeGrouping.PER_AND_GROUP );
```

| Expression                                                   | Scope filters                                     |
|--------------------------------------------------------------|---------------------------------------------------|
| `item.sku==A;item.qty=gt=2`                                  | one (unchanged)                                   |
| `(item.sku==A;item.qty=gt=2);(item.sku==B;item.qty=gt=5)`    | two: an item like A and an item like B            |
| `item.sku==A;(item.qty=gt=2;item.price=lt=10)`               | two: `sku==A` and `qty=gt=2;price=lt=10`          |
| `item.sku==A;(item.qty==1,item.qty==2)`                      | one: an OR group stays in the shared scope filter |
| `(item.sku==A;(item.qty=gt=2;item.price=lt=10));item.sku==B` | two: only the outermost groups are separated      |

Notes:

- Scope comparisons outside of parentheses and OR groups in parentheses still form one shared scope filter.
- Parentheses around an AND group of the scope change the meaning: drop them to get one scope filter.
- Parentheses around a single comparison or around the complete expression have no effect: `(item.sku==A)` is the
  same as `item.sku==A`.
- Two scope filters can be matched by the same element, e.g. `(item.sku==A;item.qty=gt=2);(item.sku==A;item.price=lt=10)`
  matches an order with one item `A` with a quantity of 3 and a price of 5.

## Credits

This module uses the open-source [`rsql-parser`](https://github.com/jirutka/rsql-parser)
library by Jakub Jirutka to parse RSQL/FIQL query strings.

---

Back: [Filtering](filtering.md) · [Serialization & API](serialization.md)

