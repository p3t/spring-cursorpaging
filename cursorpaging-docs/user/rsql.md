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
        return new RsqlFilterFactory<>( entityManager, entityManager.getMetamodel()
                .entity( DataRecord.class ) );
    }
}
```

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

        final var filter = rsqlFilterFactory.toFilter( rsqlQuery );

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

| Expression                                          | Resulting condition                                        |
|-----------------|------------------------------|
| `name==Jo*`                                         | `name LIKE 'Jo%'`                                          |
| `name==*ohn*`                                       | `name LIKE '%ohn%'`                                        |
| `name!=Jo*`                                         | `name NOT LIKE 'Jo%'`                                      |
| `name==Jo\*hn`                                      | `name = 'Jo*hn'` (escaped)                                 |
| `name==10%_*`                                       | `name LIKE '10\%\_%' ESCAPE '\'`                           |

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

A segment after a collection attribute addresses an attribute of its elements, e.g. `tags.name==red`. A collection of
basic values addresses the values of its elements, e.g. `keywords==urgent` or `keywords!=urgent` (no such keyword).
To apply several comparisons to the same element, see [Conditions on the Same Element](#conditions-on-the-same-element).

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

### Conditions on the Same Element

Every comparison on a path through a collection joins the collection on its own, so `items.sku==A;items.qty=gt=2`
means "an item with SKU `A`, and an item (maybe another one) with a quantity > 2". An **element variable** in brackets
after the collection attribute marks the comparisons which apply to the **same** element:

| Expression                                          | Meaning                                                    |
|-----------------------------------------------------|------------------------------------------------------------|
| `items[].sku==A;items[].qty=gt=2`                   | an item `A` with qty > 2 (`[]`: one element per path)      |
| `items[a].sku==A;items[a].qty=gt=2`                 | the same, with a named variable                            |
| `items[a].sku==A;items[a].qty=gt=2;items[b].sku==B` | an item `A` with qty > 2, and another item `B`             |
| `items[].sku==A;items[b].sku==B`                    | two items: `A` and `B`                                     |
| `items.sku==A;items.qty=gt=2`                       | no variable: unchanged, each comparison on its own element |
| `tags.name==red;tags.name==blue`                    | no variable: tagged red **and** blue (different elements)  |
| `items[].sku==A;items[].qty!=3`                     | an item `A` whose qty is not 3 (negation per element)      |
| `tags.name!=red`                                    | no variable: no tag red (`NOT EXISTS`)                     |
| `items[i].sku==A;items[i].parts[].no==7`            | nested: an item `A` with a part 7                          |
| `items[*].qty=gt=0`                                 | **every** item has qty > 0 (also records without items)    |
| `keywords[]=gt=a;keywords[]=lt=c`                   | collection of basic values: one keyword between a and c    |

Rules:

- A variable is a name (`[A-Za-z_][A-Za-z0-9_-]*`), empty (`[]`) or `*`. All `items[]` of an expression refer to the
  same element, as if they had the same name. Variables are scoped per collection path: `items[a]` and `tags[a]` are
  different variables, and the variable of a nested collection (`items[i].parts[p]`) is bound within its parent element.
- Numeric variables (`items[0]`) are rejected: a variable names an element, it is no index.
- Brackets are only allowed on collections (`@OneToMany`, `@ManyToMany`, `@ElementCollection`), not on other attributes
  or maps. For a collection of basic values, the collection with the variable is the last segment and addresses the
  element value: `keywords[]==red`. On an entity or embeddable collection, an attribute of the element must follow.
- The variables are removed before the selector is resolved (`items[a].sku` → `items.sku`), so the
  [attribute resolver](#restricting-and-mapping-selectors) and the [value converter](#value-converter) see the plain
  selector. A resolver must not map a selector with a variable to another path.
- `[*]` requires the conditions for **every** element; as in predicate logic, an entity with an empty collection
  fulfills it. To exclude empty collections, add a condition on an element: `items[*].qty=gt=0;items[].qty=gt=0`.

**Scope of a variable**: a variable is bound at the smallest subtree of the expression which contains all comparisons
with the variable. The operands of this subtree which use the variable form one subquery, the other operands stay
outside:

```
status==OPEN;items[].sku==A;items[].qty=gt=2
  ⇒  status = 'OPEN' AND EXISTS ( item i : i.sku = 'A' AND i.qty > 2 )

items[].sku==A,status==OPEN
  ⇒  EXISTS ( item i : i.sku = 'A' ) OR status = 'OPEN'

(items[].sku==A;items[].qty=gt=2),items[].sku==B
  ⇒  EXISTS ( item i : (i.sku = 'A' AND i.qty > 2) OR i.sku = 'B' )
```

A comparison without the variable which is nested deeper in that subtree is evaluated within the subquery (on the root
entity): in `items[].sku==A;(items[].qty=gt=2,status==OPEN)`, the condition `status==OPEN` only applies together
with an item `A`, i.e. `EXISTS ( item i : i.sku = 'A' AND (i.qty > 2 OR status = 'OPEN') )`.

If several variables are bound in the same subtree and share operands in a way that cannot be translated without
changing the meaning (e.g. `items[a].sku==A,(items[a].qty=gt=1;items[b].sku==B),items[b].qty=gt=2`), the expression
is rejected with an `IllegalArgumentException`; use parentheses or other variables.

The selectors with variables are valid RSQL, so generic RSQL tooling still parses them. Note that a key of a
[map entry](#map-entries) must not contain brackets.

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

### Restricting and Mapping Selectors

By default, every attribute path of the root entity can be used as selector, including paths to related entities.
For a public API, restrict the selectors (or map aliases) with a customized attribute resolver:

```java
private static final Set<String> SELECTORS = Set.of( "name", "status" );

@Bean
public RsqlFilterFactory<DataRecord> dataRecordRsqlFilterFactory( final EntityManager entityManager ) {
    return RsqlFilterFactory.of( entityManager, DataRecord.class )
            .withAttributeResolver( jpaResolver -> selector -> {
                if ( !SELECTORS.contains( selector ) && !selector.startsWith( "labels." ) ) {
                    throw new IllegalArgumentException( "Unsupported selector: " + selector );
                }
                return jpaResolver.resolve( selector );
            } );
}
```

## Credits

This module uses the open-source [`rsql-parser`](https://github.com/jirutka/rsql-parser)
library by Jakub Jirutka to parse RSQL/FIQL query strings.

---

Back: [Filtering](filtering.md) · [Serialization & API](serialization.md)

