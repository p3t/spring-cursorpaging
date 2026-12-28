# ADR: Conditions on the Same Element of a Collection in RSQL

| Property     | Value                                               |
|--------------|-----------------------------------------------------|
| **Date**     | 2026-12-14                                          |
| **Status**   | Decided                                             |
| **Scope**    | `cursorpaging-jpa-rsql`, `cursorpaging-jpa`         |
| **Related**  | PR #311 (selector handlers and scopes), #318        |
| **Decision** | Option E: element variables for collection elements |

> [!NOTE]
> **Decision background:** Option E is the only option that provides all required capabilities
> without significant drawbacks or limitations on the query statements that can be expressed.

> [!NOTE]
> **Terminology (2026-12-28):** this ADR was decided under the name *element alias*. It was renamed to
> *element variable* during the implementation, because "alias" is reserved for user-defined selector aliases (a
> selector mapped to an attribute or a predefined condition, e.g. `outdated==true`), and because `[a]` is a variable
> bound by a quantifier (`EXISTS` / `[*]`).

## Context and Problem Statement

An entity `Order` has a collection `items` (`@OneToMany Set<Item>`). A client asks for:

> orders with an item with SKU `A` **and** a quantity greater than 2

and writes:

```
items.sku==A;items.qty=gt=2
```

Every comparison creates its own join (`Attribute.path(…)` joins each segment before the last one). So the expression
means "an item with SKU `A`, and an item (maybe a different one) with a quantity > 2":

```sql
SELECT DISTINCT o
  FROM "Order" o
  LEFT JOIN o.items i1
  LEFT JOIN o.items i2
 WHERE i1.sku = 'A' AND i2.qty > 2
```

An order with the items `{A, qty 1}` and `{B, qty 5}` matches, which is not what the client wanted. There is no way
in RSQL to say that the conditions must be fulfilled by **the same** element:

```sql
WHERE EXISTS ( SELECT 1 FROM Item i WHERE i.order = o AND i.sku = 'A' AND i.qty > 2 )
```

Both meanings are legitimate and needed:

| Query                                   | Meaning               | Conditions apply to |
|-----------------------------------------|-----------------------|---------------------|
| orders with an item `A` with qty > 2    | **same element**      | one item            |
| records tagged `red` **and** `blue`     | **different elements**| two tags            |

Since #318, a negated comparison on a collection (`tags.name!=red`) already means "no element matches" (`NOT EXISTS`).

PR #311 adds **scopes** (option D below) to express "same element". They need a lot of setup per collection: a
second `RsqlFilterFactory` for the element entity, a prefix, and a hand-written `FilterRule` which creates the
`EXISTS` subquery. The goal of this decision is an easier way to express "same element".

### Facts about the RSQL parser (`rsql-parser` 2.1.0)

These were checked against the parser and constrain the options:

| Expression                                       | Parsed tree                                         |
|--------------------------------------------------|-----------------------------------------------------|
| `x==1;(a==1;b==2)`                               | `AND[x==1, AND[a==1, b==2]]`: nested groups are kept |
| `(a==1;b==2)` and `a==1;b==2`                    | both `AND[a==1, b==2]`: outer parentheses are lost   |
| `(a==1;b==2);(a==3)`                             | `AND[AND[…], a==3]`: a group with one comparison is lost |
| `sub=has=(name==A;age=gt=2)`                     | `RSQLParserException`: `;`, `=`, `(` are reserved in arguments |
| `sub=has='name==A;age=gt=2'`                     | `sub =has= ["name==A;age=gt=2"]`: a quoted argument works |
| `orders=has='items=has="sku==A"'`                | works: two nesting levels with `'` and `"`          |
| `sub=has='name==\'O\'Brien'`                     | the parser removes the escapes, so the inner expression `name=='O'Brien` is invalid |
| `items[a].sku==A;items[b].sku==B`               | selectors `items[a].sku`, `items[b].sku`: `[`, `]` are allowed in selectors |
| `items[].sku==A;orders[].items[].sku==A`         | selectors with empty brackets parse as well          |

Custom comparison operators can be registered: `new RSQLParser( Set<ComparisonOperator> )`.

## Decision Drivers

* **Ease of use** — "same element" must not need code or configuration per collection.
* **Expressiveness** — both "same element" and "different elements" must be expressible, also combined with
  negation and OR.
* **Predictability** — an expression means the same as its boolean equivalent. Tools that create or rewrite RSQL
  (query builders, UI filter components) may add or remove parentheses.
* **Backward compatibility** — existing queries keep their meaning.
* **Security** — the allowlist of selectors (`withAttributeResolver`), the value converter and the selector handlers
  apply to the nested conditions as well.
* **Effort** — implementation and maintenance in `cursorpaging-jpa-rsql` and `cursorpaging-jpa`.

## Considered Options

### Option A — A new operator `=has=` with a nested expression

```
age==1;sub=has='name==A;age=gt=2'
```

The selector (`sub`) is a collection attribute. The argument is an RSQL expression, relative to the elements of the
collection. It matches the entities with **at least one** element which fulfills the complete nested expression
(`EXISTS`). The element type comes from the metamodel, so there is nothing to configure. A negated form (proposed
name `=none=`) matches the entities without such an element (`NOT EXISTS`).

```
items=has='sku==A;qty=gt=2'                         # an item A with qty > 2
items=none='sku==A;qty=gt=2'                        # no item A with qty > 2
tags.name==red;tags.name==blue                      # tagged red and blue (different elements, unchanged)
items=has='sku==A,sku==B'                           # = items.sku=in=(A,B)
orders=has='status==OPEN;items=has="sku==A"'        # nested collections
```

The nested selectors are resolved as `<selector>.<nested selector>` (e.g. `items.sku`) through the factory of the root
entity. So the allowlist, the value converter and the selector handlers keyed by the full selector apply as for any
other comparison.

#### Pros

* **Explicit** — the expression says what it means. Parentheses and the boolean structure keep their normal meaning.
* **Backward compatible** — without `=has=`, nothing changes.
* **Expressive** — "same element", "different elements", "no such element" (`=none=`) and nested collections can be
  combined freely.
* **No setup** — the element type is taken from the metamodel (`JpaMetamodelAttributeResolver` resolves collection
  element types since #318).
* Has the same meaning as `Filters.anyMatch(…)` / `QueryBuilder.noneMatch(…)` in the Java API (see Implementation
  Design), so RSQL and the Java API stay aligned.

#### Cons

* **Quoting** — the nested expression must be quoted. Only two nesting levels are practical (`'` and `"`). Quotes
  within values of a nested expression need double escaping.
* **Non-standard operator** — clients must know it. Generic RSQL tooling does not understand it (it is a valid RSQL
  comparison syntactically, so it does not break such tooling).
* The argument is parsed a second time, so error messages for the nested expression must point to the position in
  the argument.

### Option B — Parentheses mark a group of conditions on the same element

```
age==1;(sub.name==A;sub.age=gt=2)
```

The comparisons on the same collection within one parenthesized AND group apply to the same element. Without
parentheses they apply to different elements (as today).

#### Pros

* No new syntax, short expressions.
* Backward compatible for expressions without parentheses.

#### Cons

* **Changes boolean semantics** — `x;(a;b)` and `x;a;b` are equivalent in boolean logic and in every other RSQL
  implementation, but would mean different things here. Tools which normalize or generate RSQL break this silently.
* **Not expressible for the whole expression** — the parser drops parentheses around the whole expression:
  `(sub.name==A;sub.age=gt=2)` alone is the same tree as without parentheses. A rule "the top level is a group too"
  would contradict "without parentheses: different elements".
* **Ambiguous for groups with other conditions** — `(status==OPEN;sub.name==A;sub.age=gt=2)` needs a further rule.
* Negation inside a group (`(sub.name==A;sub.age!=3)`) needs a rule: "the same element with age ≠ 3", or "no element
  with age 3" (#318)?

### Option C — Conditions on the same collection in one AND always apply to the same element

```
sub.name==A;sub.age=gt=2                            # same element
(sub.name==B;sub.age=gt=3),(sub.name==C)            # different elements via OR
```

All comparisons with the same collection prefix within one AND node form one `EXISTS` subquery. The collection is
detected automatically (`Attribute.hasCollectionInPath()`, #318). This is the grouping rule of the scopes in #311,
without the setup.

#### Pros

* No new syntax, no setup. Probably what most users expect for the "item A with qty > 2" case.
* For OR the meaning doesn't change: `EXISTS(P ∨ Q) ≡ EXISTS(P) ∨ EXISTS(Q)`. Only AND changes.

#### Cons

* **"Different elements" cannot be expressed anymore** — `tags.name==red;tags.name==blue` ("tagged red and blue")
  becomes `EXISTS(t: t.name = 'red' AND t.name = 'blue')` and matches nothing. The proposed escape with OR does not
  help, because the condition is an AND. Parentheses don't help either: `tags.name==red;(tags.name==blue)` is the same
  tree (single-comparison groups are dropped, see the parser facts). A new operator (e.g. `=all=`) would be needed for
  this common query.
* **Breaking change** — existing queries with two conditions on the same collection change their meaning.
* **Negation is ambiguous** — `sub.name==A;sub.age!=3` can mean "an element A whose age is not 3" (same element) or
  "an element A, and no element with age 3" (#318). `tags.name!=red;tags.name!=blue` must stay "neither red nor blue",
  so negated comparisons would need different grouping rules from positive ones.
* Nested collections (`orders.items.sku`) need a rule for which prefix forms the group.

### Option D — Scopes registered per prefix (PR #311)

```java
final var itemFactory = RsqlFilterFactory.of( entityManager, Item.class );
return RsqlFilterFactory.of( entityManager, Order.class )
        .withScope( "item.", itemFactory, ItemExistsRule::new );
```

Comparisons with a registered prefix are parsed with the factory of the element entity. Within an AND, all operands
which only contain comparisons of the scope are wrapped by the given wrapper (option C's grouping rule, restricted to
registered prefixes).

#### Pros

* Already implemented (PR #311).
* **Flexible** — the wrapper can create any `QueryElement`, also for relations which are not mapped as a collection
  (e.g. a subquery on another entity via a foreign key).
* Only affects registered prefixes; other collections keep the default.

#### Cons

* **A lot of setup** — a factory per element entity, a prefix, and a hand-written `FilterRule` with the `EXISTS`
  subquery, for each collection.
* The grouping is implicit, with option C's disadvantages for the registered prefixes: "different elements" (`item.sku==A;item.sku==B`)
  cannot be expressed, and negation inside a scope means "per element", not "no element" as in #318.
* The prefix of a scope is a second naming scheme next to the attribute paths (`item.` vs. the attribute `items`).
* The allowlist and the value converter of the root factory do not apply to the scope; the scope factory needs its
  own configuration.

### Option E — Element variables in the selector

An element of a collection gets a variable in the attribute path, in brackets after the collection attribute. All
comparisons with **the same variable** apply to **the same element**. Comparisons with different variables, or without an
variable, apply to different elements. This is the concept of a correlation variable in SQL / JPQL (`JOIN o.items i`).

`items[]` (empty brackets) is a shortcut for one implicit variable per collection path: all `items[]` of an expression
refer to the same element, as if they were written `items[x]` with the same `x`, which is used nowhere else.

```
items[].sku==A;items[].qty=gt=2                    # one item: A with qty > 2 (shortcut)
items[a].sku==A;items[a].qty=gt=2                  # the same, with a named variable
items[a].sku==A;items[a].qty=gt=2;items[b].sku==B  # an item A with qty > 2, and another item B
items[].sku==A;items[b].sku==B                     # shortcut and named variable combined: two items
items.sku==A;items.qty=gt=2                        # no variable: unchanged, a separate join per comparison
tags.name!=red                                     # no variable: NOT EXISTS (#318), unchanged
items[].sku==A;items[].qty!=3                      # one item A whose qty is not 3 (negation per element)
orders[].status==OPEN;orders[].items[].sku==A      # nested: an open order with an item A
```

The variables are removed before the selector is resolved (`items[a].sku` → `items.sku`), so the allowlist
(`withAttributeResolver`), the value converter and the selector handlers apply unchanged.

**Scope of a variable**: the variable is an existentially quantified variable over the elements of the collection. It is
bound at the smallest subtree of the expression which contains all comparisons with the variable:
`EXISTS ( element a : subtree )`. Direct operands of this subtree which do not use the variable are kept outside the
subquery, so that `items[].sku==A,status==OPEN` means `EXISTS(item A) OR status = OPEN`, and also matches an open
order without items.

```
status==OPEN;items[].sku==A;items[].qty=gt=2
  ⇒  status = 'OPEN' AND EXISTS ( item i : i.sku = 'A' AND i.qty > 2 )

(items[].sku==A;items[].qty=gt=2),items[].sku==B
  ⇒  EXISTS ( item i : (i.sku = 'A' AND i.qty > 2) OR i.sku = 'B' )
```

The variable of a nested collection is bound within the variable of its parent (`orders[o].items[i]`): the subquery of `i`
is nested in the subquery of `o`. Variables are scoped per collection path: `items[a]` and `tags[a]` are different
variables.

**Variable names**: a variable is a name (`[A-Za-z_][A-Za-z0-9_-]*`), empty (`[]`) or `*` (see below). **Numeric variables
are rejected** (`items[0]`, `items[1]`): brackets read like an index, and a numeric variable would suggest a position in
the collection, which a variable does not address.

**Collections of basic values**: for a collection of basic values (e.g. `@ElementCollection Set<String> tags`), the
collection segment with a variable is the last segment and addresses the element value itself:

```
tags[]==red                                        # = tags==red: an element with the value red
tags[]=in=(red,blue)                               # = tags=in=(red,blue)
tags[a]==red;tags[b]==blue                         # two elements: red and blue
```

With a single positive comparison a variable makes no difference, so `tags[]==red` is equal to `tags==red`. A negated
comparison follows the general rules: `tags[]!=red` means "an element which is not red" (negation per element), while
`tags!=red` means "no element red" (`NOT EXISTS`, #318). For the latter, `Attribute.hasCollectionInPath()` must also
consider a last segment which is a collection of basic values.

**Alternative variable syntax**: `items#a.sku`, `items:a.sku` and `items@a.sku` parse with `rsql-parser` as well and
were considered. Brackets are kept: they are the usual notation for an element of a collection (e.g. `items[*]` in
JSONPath), and the forms without a name, `items[]` and `items[*]`, read naturally, whereas `items#.sku`, `items:.sku`
or `items@.sku` do not.

#### Possible extension: "every element" quantifier `items[*]`

`[*]` is a reserved variable: the comparisons with `items[*]` must be fulfilled by **every** element of the collection.
Like `[]`, all `items[*]` of an expression refer to the same (universally quantified) variable, and it is bound with
the same scope rule:

```
items[*].qty=gt=0                                  # every item has qty > 0
items[*].sku==A,items[*].qty=gt=2                  # every item is A or has qty > 2
status==OPEN;items[*].shipped==true                # open orders with all items shipped
```

```sql
NOT EXISTS ( SELECT 1 FROM <items i> WHERE NOT ( i.qty > 0 ) )
```

As in predicate logic and OData `all`, an entity with an **empty** collection fulfills an "every element" condition.
To exclude empty collections, combine it with a condition on an element, e.g. `items[*].qty=gt=0;items[].qty=gt=0`.
The extension uses the same core support as `[]` (one join of the element in the subquery), negated:
`Filters.noneMatch( items, NOT … )`. `[*]` parses with `rsql-parser`.

#### Pros

* **Explicit** without new operators: the selector says which comparisons share an element.
* **No quoting and no nesting limit** — unlike option A, nested collections need no nested quotes.
* **Expressive** — same element, different elements, several elements with several conditions each, and negation per
  element or "no such element" (#318, without variable) can be combined freely.
* **Short** — the `[]` shortcut covers the common case of a single element per collection.
* **Boolean equivalence preserved** — parentheses, `;` and `,` keep their meaning; tools which rewrite RSQL do not
  change the meaning of an expression.
* **Backward compatible** — without brackets, nothing changes.
* **No setup** — the collection is detected by the resolver (`AttributeSegment.isCollection()`, #318); brackets on a
  segment which is not a collection are rejected.

#### Cons

* **Non-standard selector syntax** — clients must know it. The selectors are syntactically valid RSQL, so generic
  tooling still parses them.
* **Scope rule** — the binding at the smallest subtree is precise, but not obvious in every case: a variable-free
  comparison nested deeper in that subtree is evaluated inside the subquery, e.g. in
  `items[].sku==A;(items[].qty=gt=2,status==OPEN)` the condition `status==OPEN` applies only together with an item A.
  This is the logically correct reading, but must be documented.
* The `[]` shortcut cannot express two different elements, each with several conditions; named variables are needed
  for that.
* An "every element" quantifier needs the `[*]` extension; an empty collection fulfills it, which must be
  documented.
* Brackets look like an index (`items[0]`), hence the rejection of numeric variables.

### Comparison

| Driver                         | A: `=has=`        | B: parentheses | C: implicit AND | D: scopes        | E: variables            |
|--------------------------------|-------------------|----------------|-----------------|------------------|-----------------------|
| No setup                       | ✅                | ✅             | ✅              | ❌               | ✅                    |
| Same element                   | ✅                | ⚠️ not at top level | ✅         | ✅ (registered)   | ✅                    |
| Different elements (AND)       | ✅                | ✅             | ❌              | ❌ (registered)   | ✅                    |
| Several elements, several conditions each | ✅     | ⚠️             | ❌              | ❌               | ✅ (named variables)    |
| Negation / "no such element"   | ✅ `=none=`       | ⚠️ needs rule  | ⚠️ ambiguous    | ⚠️ per element   | ✅ per element / #318 |
| Boolean equivalence preserved  | ✅                | ❌             | ✅              | ✅               | ✅                    |
| Backward compatible            | ✅                | ✅             | ❌              | ✅               | ✅                    |
| Short to write                 | ⚠️ quoting        | ✅             | ✅              | ✅               | ✅                    |
| Nested collections             | ⚠️ 2 quote levels | ⚠️             | ⚠️ needs rule   | ⚠️ per scope     | ✅                    |
| Non-collection subqueries      | ❌                | ❌             | ❌              | ✅               | ❌                    |
| Effort                         | medium            | medium         | medium          | done             | medium–high           |

## Decision

**Proposed: Option E — element variables in the selector, with the `[]` shortcut.**

It expresses every combination (same element, different elements, several elements with several conditions,
negation per element or "no such element", nested collections) without quoting, without changing the meaning of
existing expressions or of parentheses, and without setup. The common case stays short: `items[].sku==A;items[].qty=gt=2`.

Option A is the alternative if the scope rule of option E turns out to be too hard to explain; both need the same core
support (`anyMatch`, see below).

For PR #311 this means: keep the **selector handlers** (`withSelector`), since they cover other cases (an OR over
two paths, computed conditions, subqueries on unmapped relations). Remove **scopes** (`withScope`) before the PR is
merged, since variables cover their main use case without setup. They have not been released yet, so removing them is
not a breaking change. If a non-collection subquery is needed later, a selector handler can create it.

## Implementation Design

### 1. Core: `anyMatch` for the same element (`cursorpaging-jpa`)

Mirror `QueryBuilder.noneMatch(…)` (#318) with a filter which applies a group of conditions to one element of a
collection:

```java
// Java API
Filters.anyMatch( DataRecord_.tags, Filters.and(
        Filters.attribute( Tag_.name ).equalTo( "red" ),
        Filters.attribute( Tag_.color ).equalTo( "dark" ) ) );
```

```sql
EXISTS ( SELECT 1 FROM <root correlated> JOIN tags t WHERE t.name = 'red' AND t.color = 'dark' )
```

The subquery joins the collection **once**. The attributes of the nested filter are resolved relative to that join,
so all of them apply to the same element. `Filters.noneMatch( collection, filter )` is the negated form
(`NOT EXISTS`), used by the `[*]` extension. This needs a `QueryBuilder` whose root is the join of the element (`From`
instead of `Root`). A nested `anyMatch` creates a nested subquery. Comparisons of the nested filter on the root entity
(variable-free operands inside the subtree) use the correlated root.

The filter must be serializable in the cursor (`cursorpaging-jpa-api` protobuf: a new filter list type with the
collection attribute).

### 2. RSQL: variables (`cursorpaging-jpa-rsql`)

1. **Parse selectors**: split a selector into segments with an optional variable, `name` or `name[variable]` (variable:
   `[A-Za-z_][A-Za-z0-9_-]*`, empty for the shortcut, `*` for the extension). Numeric variables and brackets on a
   segment which does not resolve to a collection are rejected with an `IllegalArgumentException`. A collection of
   basic values with a variable as last segment addresses the element value (`tags[]==red`).
2. **Variable keys**: a variable is identified by the collection path including the variables of its parent collections,
   e.g. `orders[o].items[i]`; the shortcut `items[]` is the variable with the empty name of the path `items`.
3. **Binding**: a pre-pass over the AST finds, for each variable, the smallest subtree containing all its comparisons.
   Nested variables are bound inside the subtree of their parent variable.
4. **Filter creation**: at the binding node, the direct operands which don't use the variable are created as usual;
   the other operands are combined (with the node's AND / OR) and wrapped into `Filters.anyMatch( collection, … )`
   with the attributes relative to the element. For `[*]` the combined operands are negated and wrapped into
   `Filters.noneMatch( collection, … )`.
5. **Resolution**: the variables are removed before a selector is resolved (`items[a].sku` → `items.sku`), so the
   allowlist, the value converter and the selector handlers are applied to the plain selector. A selector handler
   for a selector with a variable is an error (its filter cannot be made relative to the element).

### 3. Documentation

`rsql.md`: a section "Conditions on the same element" with the table from the problem statement, the `[]` shortcut,
named variables and the scope rule with examples.

## Consequences

### Positive

* "Same element" queries work for every collection without configuration, and stay short with `[]`.
* Existing queries keep their meaning; parentheses keep their boolean meaning.
* The Java API gains `Filters.anyMatch`, independent of RSQL.
* PR #311 becomes smaller (no scopes).

### Negative

* A non-standard selector syntax, which clients have to learn.
* The scope rule of a variable must be documented with examples.
* A new filter type in the cursor serialization.
* The RSQL visitor needs a pre-pass over the expression (variable binding) in addition to the per-node translation.

### Neutral

* The default for several comparisons on the same collection without variable stays "different elements"; the
  `NOT EXISTS` semantics of #318 for a single negated comparison without variable stay unchanged.

## Open Questions

* ~~Should `[*]` be part of the first implementation, or added when there is a use case?~~ Answered: `[*]` is part
  of the first implementation (`Filters.allMatch`).
