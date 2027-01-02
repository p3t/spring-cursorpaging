# ADR: Selector Aliases in RSQL

| Property     | Value                                                                              |
|--------------|------------------------------------------------------------------------------------|
| **Date**     | 2026-12-30                                                                         |
| **Status**   | Proposed                                                                           |
| **Scope**    | `cursorpaging-jpa-rsql` (no change of the cursor format)                           |
| **Related**  | Issue #330, PR #319 (allowlist, `anyOf`, selector handlers), #325 / #339 (element variables) |
| **Proposal** | Option C: expand aliases in the parsed expression, before the filters are created  |

> [!NOTE]
> **Terminology:** a *selector alias* is a selector defined by the developer (`name`, `outdated`). An *element variable*
> is the name in brackets which a client writes after a collection (`items[a]`), see
> [Conditions on the Same Element](2026-12-11-rsql-same-element-conditions.dd.md). An *element alias* is a singular name
> for the elements of a collection (`item.sku` for `items[].sku`).

## Context and Problem Statement

A public query API should offer simple, stable selectors which do not reveal the entity model:

| Client writes     | Expanded to                                | Kind                             |
|-------------------|--------------------------------------------|----------------------------------|
| `name==A`         | `firstname==A,lastname==A`                 | one selector, several attributes |
| `name!=A`         | `firstname!=A;lastname!=A`                 | negation of the whole expansion  |
| `outdated==true`  | `lastPingTime=lt=<now - overdueTime>`      | computed condition               |
| `outdated==false` | `lastPingTime=ge=<now - overdueTime>`      | the opposite condition           |
| `item.sku==A`     | `items[].sku==A`                           | singular name for an element     |

Today, `RsqlFilterFactory.withAttributeResolver(…)` maps a selector to exactly **one** attribute, because
`AttributeResolver.resolve(…)` returns one `Attribute`. It sees neither the operator nor the arguments, so it can express
neither an OR over two attributes nor a computed condition.

### Facts which constrain the solution

Checked against the current code and `rsql-parser` 2.1.0:

| Fact | Consequence |
|------|-------------|
| `RsqlFilterVisitor.Translation` binds an element variable at the smallest subtree containing all its comparisons, in a pre-pass over the whole expression | Aliases must be expanded **before** this pre-pass, otherwise `items[a].label==X;items[a].qty=gt=2` cannot share an element |
| `ComparisonNode` can be copied with another selector, operator or arguments (`withSelector`, `withOperator`, `withArguments`) | Arguments are inserted into the tree and are never parsed again |
| `JpaMetamodelAttributeResolver` ignores trailing dots: `firstname.==A` is valid RSQL and resolves to `firstname` | Hidden attributes must be compared by the segments of the path, not by the text of the selector |
| On a collection path, `!=` / `=out=` mean "no element matches" (`NOT EXISTS`), but `=gt=` etc. mean "an element matches" | `=gt=` on a collection path cannot be negated by using `=le=`, so there is no generic negation of a subtree |
| The cursor contains the resulting filters (attribute, operator, **values**), not the RSQL expression | A computed value is fixed on the first page |
| `ToDtoMapper` rejects query elements of an unknown type with a `SerializerException` (#341) | A handler returning such an element fails when the cursor is written, it does not lose its condition on page 2 |
| `RsqlSyntaxException` extends `RuntimeException`, other errors are `IllegalArgumentException`, or a `ConversionFailedException` of Spring (`age==abc`) | There is no common type to map an invalid expression to `400 Bad Request` |

## Decision Drivers

* **Declarative** — the common cases need no Criteria API code.
* **Correct negation** — `!=` on an alias means "none of the expanded conditions".
* **Security** — client input can never become a selector or an additional condition; real attributes can be hidden.
* **Composition** — aliases work with AND / OR, parentheses, collection paths and element variables.
* **Stable paging** — an alias must not change the result set between two pages.
* **Effort** — reuse the existing translation, and avoid new filter types and changes of the cursor format.

## Considered Options

### Option A — Only selector handlers (`withSelector`, PR #319)

A handler gets the comparison and returns any `QueryElement`.

* ✅ Can express everything.
* ❌ Code for each selector, and each handler must implement negation, wildcards and value conversion correctly.
* ❌ A finished filter cannot take part in the binding of element variables.

### Option B — Textual replacement in the RSQL string

Replace `name==A` by `(firstname==A,lastname==A)` before parsing.

* ✅ Small.
* ❌ **Injection**: arguments must be quoted again correctly; a mistake lets a client add conditions.
* ❌ Finding comparisons in a string (quotes, escapes) duplicates the parser. Error messages show the expanded text.

### Option C — Expansion of the parsed expression

Parse the client expression, replace each comparison on an alias by a subtree, then run the existing translation.

* ✅ Element variables, wildcards, resolver and value converter apply to the expanded comparisons without further code.
* ✅ No injection: arguments stay arguments.
* ✅ Only existing filter types are created, so the cursor format does not change.
* ❌ Needs to track which comparison comes from which alias (for errors and variables).

### Option D — A new `AliasFilter` / `NotFilter` in the core

* ✅ Negation would be a generic `NOT (…)`.
* ❌ New filter type, cursor format and API for something only RSQL needs.
* ❌ Wrong on collection paths: `NOT (tag.prio > 5)` on a joined tag means "a tag which is not > 5", not "no tag > 5".

| Driver              | A: handlers         | B: text | C: expansion | D: core filter |
|---------------------|---------------------|---------|--------------|----------------|
| Declarative         | ❌                  | ✅      | ✅           | ✅             |
| Correct negation    | ⚠️ per handler      | ⚠️      | ✅           | ❌ collections |
| Security            | ✅                  | ❌      | ✅           | ✅             |
| Element variables   | ❌                  | ✅      | ✅           | ❌             |
| Cursor unchanged    | ✅                  | ✅      | ✅           | ❌             |

## Decision

**Proposed: Option C**, with a selector handler (option A) as programmatic hook for everything else.

The open questions of the issue are answered as follows:

1. **Aliases and allowlist share one configuration**, `withSelectors(…)`. Both answer the same question: "which selectors
   may a client use, and what do they mean?"
2. **Typed builder and a function, no RSQL templates.** `anyOf( "name", "firstname", "lastname" )` passes on every
   operator. A computed condition is a function which gets the parsed comparison and returns the translated subtree. A
   template such as `"firstname==$0,lastname==$0"` fixes the operator to `==`, and needs placeholders, suppliers and a
   generic negation, all of which a function makes unnecessary.

The function gets the **parsed** comparison, not the text `outdated==true`: with the text, each function would have to
parse operators and quotes again, and could build its result by concatenating strings (the injection problem of option B).

## Implementation Design

### 1. Configuration API

```java
RsqlFilterFactory.of( entityManager, Device.class )
        .withSelectors( s -> s
                .attribute( "status" )                              // exposed under its own name
                .attribute( "created", "auditInfo.createdAt" )      // exposed under another name
                .prefix( "labels." )                                // exposes all paths with this prefix
                .anyOf( "name", "firstname", "lastname" )           // OR
                .allOf( "approved", "techApproved", "bizApproved" ) // AND
                .element( "item", "items" )                         // item.sku = items[].sku (section 5)
                .expand( "outdated", c -> {                         // computed condition (section 4)
                    final var overdueBefore = clock.instant().minus( overdueTime );
                    return c.asBoolean() ? Rsql.lt( "lastPingTime", overdueBefore )
                                         : Rsql.ge( "lastPingTime", overdueBefore );
                } )
                .handler( "itemCount", new ItemCountHandler() ) );  // any QueryElement
```

* `withSelectors` creates an **allowlist**: a selector which is not listed is rejected. A factory without `withSelectors`
  behaves as today.
* An alias has precedence over an attribute with the same name.
* The right-hand side always refers to **real attribute paths**, never to other aliases. This excludes cycles and allows
  `anyOf( "name", "name", "nickname" )`.
* A name which is defined twice is a configuration error.

#### Expose everything except some attributes

`allAttributes()` exposes every attribute path, i.e. it only adds aliases to today's behaviour. `hide(…)` excludes
attributes from it:

```java
.withSelectors( s -> s
        .allAttributes()
        .hide( "firstname", "lastname", "auditInfo", "items.purchasePrice" )
        .attribute( "created", "auditInfo.createdAt" )
        .anyOf( "name", "firstname", "lastname" ) )
```

| Client writes                | Result                                                                  |
|------------------------------|-------------------------------------------------------------------------|
| `status==ACTIVE`             | allowed by `allAttributes()`                                            |
| `firstname==A`               | rejected: `Unsupported selector: firstname`                             |
| `auditInfo.modifiedAt=gt=…`  | rejected: `hide( "auditInfo" )` includes all paths below                |
| `created=gt=…`               | allowed: defined explicitly, although its path is hidden                |
| `name==A`                    | allowed: expands to the hidden attributes                               |
| `items[a].purchasePrice=lt=5`| rejected: variables are removed before the check                        |

* `hide` restricts what `allAttributes()` and `prefix(…)` expose, independent of the order of the calls. Explicit
  definitions (`attribute`, `anyOf`, `allOf`, `expand`, `handler`) are not affected.
* Paths are compared by segments, so `firstname.` is hidden as well, but `firstnameOrigin` is not.
* A path in `hide` which cannot be resolved is a configuration error. Otherwise, a typo would expose the attribute.
* A hidden and an unknown selector get the same message, so a client cannot detect hidden attributes.

> [!WARNING]
> `hide` hides a **path**, not an attribute of a class. With a bidirectional association, `firstname` is still reachable
> as `items.device.firstname`, and an attribute which is added to the entity later is exposed automatically. For a public
> API, list the allowed selectors instead of using `allAttributes()`.

This is **not possible today** in combination with aliases. `withAttributeResolver` can reject selectors, but it would
also reject the expanded path `firstname` of the alias `name`, because it is called for every resolved path. Without
aliases, the equivalent is:

```java
.withAttributeResolver( jpa -> selector -> {
    if ( HIDDEN.contains( selector ) ) {   // misses "firstname." and paths below a hidden one
        throw new IllegalArgumentException( "Unsupported selector: " + selector );
    }
    return jpa.resolve( selector );
} )
```

#### Validation at startup

`withSelectors` resolves the paths of `attribute`, `anyOf`, `allOf`, `element` and `hide`, so an unknown attribute
fails when the bean is created, not on the first request. Because the current resolver is used, `withAttributeResolver`
must be called first. The result of an `expand` function is only known per request and cannot be validated at startup; it
should be covered by a test of the application.

### 2. Processing

```
RSQL string
  → RSQLParser                      parsed expression
  → SelectorExpander (new)          1. replace element aliases: item.sku → items[].sku
                                    2. check the selector against the allowlist
                                    3. replace comparisons on aliases by their expansion
  → RsqlFilterVisitor.Translation   bind variables, resolve attributes, convert values (existing)
  → QueryElement
```

New package-private classes in `io.vigier.cursorpaging.jpa.rsql.filter`:

| Class              | Responsibility                                                                             |
|--------------------|--------------------------------------------------------------------------------------------|
| `SelectorExpander` | Walks through the expression, checks the allowlist, replaces the comparisons               |
| `Origin`           | The selector written by the client, the variable scope, and the filter of a handler if any |

The expander returns the new tree and a `Map<ComparisonNode, Origin>` (by identity, like the existing maps of
`Translation`). `Translation` uses it for error messages, variable scopes and handler results.

Public additions:

| Type                              | Purpose                                                                            |
|-----------------------------------|------------------------------------------------------------------------------------|
| `RsqlSelectors`                   | the builder of section 1                                                           |
| `RsqlComparison`                  | the parsed comparison: `selector()`, `operator()`, `arguments()`, and the helpers of section 4 |
| `RsqlExpansion`                   | functional interface `Node expand( RsqlComparison comparison )`                    |
| `RsqlSelectorHandler`             | functional interface which returns a `QueryElement`, taken over from PR #319       |
| `Rsql`                            | static methods which create nodes: `eq`, `ne`, `gt`, `ge`, `lt`, `le`, `in`, `out`, `and`, `or` |
| `IllegalRsqlExpressionException`  | an invalid expression of the client (section 8)                                    |

`Node` is the type of `rsql-parser`, which becomes part of the public API. A wrapper of its own would only
duplicate it.

### 3. Expansion to several attributes

The comparison is copied for each path of `anyOf` / `allOf` with operator and arguments unchanged, and combined with OR
(`anyOf`) or AND (`allOf`). For the negating operators `!=` and `=out=`, the combination is swapped:

| Client            | `anyOf( name, firstname, lastname )`              |
|-------------------|---------------------------------------------------|
| `name==Jo*`       | `firstname==Jo*,lastname==Jo*`                    |
| `name=in=(A,B)`   | `firstname=in=(A,B),lastname=in=(A,B)`            |
| `name=gt=M`       | `firstname=gt=M,lastname=gt=M`                    |
| `name!=A`         | `firstname!=A;lastname!=A`                        |
| `name=out=(A,B)`  | `firstname=out=(A,B);lastname=out=(A,B)`          |

Each path converts the argument to its own type. If one conversion fails, the comparison is rejected, so the paths of an
alias should have compatible types.

**`NULL` values** follow the SQL semantics of the module, where `NULL` matches neither a condition nor its negation. This
must be documented, because it is more visible with aliases: `name!=A` does **not** match an entity with
`firstname = 'B'` and `lastname = NULL`.

### 4. Computed conditions

An `expand` function gets the comparison with **any** operator and returns the subtree which replaces it. It is not
limited to `==`:

```java
// outdated==true, outdated!=true, outdated==false, outdated!=false
.expand( "outdated", c -> {
    final var overdueBefore = clock.instant().minus( overdueTime );
    return c.asBoolean() ? Rsql.lt( "lastPingTime", overdueBefore )
                         : Rsql.ge( "lastPingTime", overdueBefore );
} )

// sizeMb=gt=5 → sizeBytes=gt=5242880, for all operators
.expand( "sizeMb", c -> c.to( "sizeBytes", v -> Math.multiplyExact( Long.parseLong( v ), 1_048_576L ) ) )

// several attributes: overdue==true → dueDate=lt=<today>;status!=DONE
.expand( "overdue", c -> {
    final var today = LocalDate.now( clock );
    return c.asBoolean() ? Rsql.and( Rsql.lt( "dueDate", today ), Rsql.ne( "status", DONE ) )
                         : Rsql.or( Rsql.ge( "dueDate", today ), Rsql.eq( "status", DONE ) );
} )
```

Helpers of `RsqlComparison`:

| Method                 | Meaning                                                                                       |
|------------------------|-----------------------------------------------------------------------------------------------|
| `asBoolean()`          | The requested value: `true` for `==true` and `!=false`. Rejects other operators and values    |
| `to( path )`           | The same operator and arguments on another attribute                                          |
| `to( path, function )` | The same, with converted arguments. An exception of the function means "invalid value"        |

* **Negation is up to the function**, since only the function knows what the opposite is. `asBoolean()` includes `!=`, and
  `to(…)` keeps the operator. A function which reads `arguments()` directly must also check `operator()`; otherwise
  `outdated=gt=1` would be treated like `==`. There is deliberately no `Rsql.not( node )`: a negation by opposite
  operators is wrong on collection paths (see the facts above).
* **Values** are passed as text: enums by `name()`, others by `toString()`. They take the same path as a client argument
  (value converter, conversion to the attribute type), so the types which clients can use today are supported. In
  `eq` / `ne` on a string attribute, `*` is a wildcard as usual, and a literal one is written as `\*`.
* A function is called once per comparison. If an alias occurs twice in an expression, a clock is read twice; this only
  matters for conditions which must refer to exactly the same instant.
* **`NULL`**: an entity with `lastPingTime = NULL` is neither `outdated==true` nor `outdated==false`. RSQL has no null test
  here, so "never pinged counts as outdated" needs a handler.

**`handler`** — for conditions which RSQL cannot express (aggregates, null tests). The comparison stays in the tree as a
leaf, and `Translation` uses the element returned by the handler, relative to the root entity (wrapped with
`Filters.outer(…)` within an element filter). The handler is responsible for operators, negation and value conversion.

### 5. Collections and element variables

Paths of an alias may lead through collections. Without a variable, each comparison is independent, as today: for
`anyOf( "tag", "tags.name", "tags.color" )`, `tag==red` is "a tag with this name, or a tag with this color", and
`tag!=red` is "no tag with this name, and no tag with this color".

#### Singular names for elements

`element( "item", "items" )` defines `item` as the singular of the collection `items`. It is a shorthand for the
variable `[]`:

| Client writes                         | Expanded to                                 | Meaning                            |
|---------------------------------------|---------------------------------------------|------------------------------------|
| `item.tag==red`                       | `items[].tag==red`                          | an item with the tag red           |
| `item.sku==A;item.qty=gt=2`           | `items[].sku==A;items[].qty=gt=2`           | **one** item with both conditions  |
| `items.sku==A;items.qty=gt=2`         | unchanged                                   | maybe two different items          |
| `item.sku==A;item[b].sku==B`          | `items[].sku==A;items[b].sku==B`            | two items                          |
| `item[*].qty=gt=0`                    | `items[*].qty=gt=0`                         | every item                         |
| `item.sku!=A`                         | `items[].sku!=A`                            | an item which is not `A`           |
| `items.sku!=A`                        | unchanged                                   | no item `A`                        |

* The collection can be at any path, e.g. `element( "record.item", "record.items" )` for `record.item.tag==red`. Nested
  collections are defined separately, `element( "item.part", "items.parts" )`, and each collection on the path gets a
  variable: `item.part.no==7` → `items[].parts[].no==7`. The longest matching alias wins.
* Basic collections work as well: with `element( "keyword", "keywords" )`, `keyword==red` → `keywords[]==red`.
* Variables written by the client are kept. They are allowed on the last segment of the element alias, and on the other
  segments if alias and collection have the same number of segments.

**Does it require an exemption?** Not in the parser (`item.tag` is a plain selector), nor in `Translation`, because the
replacement happens first and `Translation` only sees `items[].tag`. It is an exception to two rules of this design:

1. *Aliases do not refer to other aliases*: an element alias is replaced first, and the result is looked up again. So
   `anyOf( "items.label", "items.sku", "items.name" )` also works as `item.label`.
2. *Variables of an expansion are local* (see below): the implied `[]` belongs to the scope of the **client**. Otherwise
   `item.sku==A;item.qty=gt=2` could not refer to one item, which is the purpose of the singular.

**Names are configured, not derived.** Removing an "s" fails for `categories`, `addresses` or `children`, and could
collide with a real attribute. An element alias with the name of an existing attribute, or an alias below an element alias
(`item.label` instead of `items.label`), is a configuration error.

Two differences to the plural must be documented, as they are easy to miss:

* `tag.name==red;tag.name==blue` never matches, because one tag cannot have two names. `tags.name==red;tags.name==blue`
  or `tag.name==red;tag[b].name==blue` finds entities with both tags.
* `!=` means "an element which is not …", while on the plural it means "no element is …".

#### Variables written by the client

They are supported if the alias lies "within" the collection. The alias is looked up by the selector without variables,
and the variable is transferred to each path:

```
anyOf( "items.label", "items.sku", "items.name" )

items[a].label==X;items[a].qty=gt=2
  ⇒  (items[a].sku==X,items[a].name==X);items[a].qty=gt=2       # one item
```

Up to the segment with the variable, every path must have the same segments as the alias. Otherwise, the variable is
rejected. `expand` and `handler` do not accept variables, neither explicit nor by an element alias.

#### Variables in an `expand` function

The returned subtree may contain variables, e.g. `Rsql.eq( "items[].state", OPEN )`. They are local to the expansion:
`items[]` of a function and `items[]` written by the client are different elements, otherwise the meaning of a query would
depend on hidden details of the alias. For this, `Selector.Variable` gets the scope of its `Origin` as an additional
component (client: `0`, each expansion: its own number). Renaming would not be sufficient, because `[*]` has no name: in
`items[*].qty=gt=0,allShipped==true`, both quantifiers would be merged into one, which changes the result.

### 6. Security

| Check               | Applies to                                                                        |
|---------------------|-----------------------------------------------------------------------------------|
| Allowlist and `hide` (`withSelectors`) | the selector **written by the client** (without variables)     |
| Attribute resolver (`withAttributeResolver`) | every resolved path, including the expanded ones         |
| Value converter     | every argument, with the real attribute; as today, not for wildcard patterns      |

The issue asks for expanded selectors to pass "the same allowlist" *and* for an allowlist which exposes only the aliases.
A single check cannot do both: if `firstname` is hidden, the expansion of `name` would be rejected. So the allowlist
checks what the client writes; expanded paths come from the developer's configuration and are trusted. An
allowlist implemented in `withAttributeResolver` still applies to expanded paths and must therefore contain them. This is
reported at startup, except for the paths of an `expand` function.

**Element aliases** expose all paths below the collection under the singular name, like a `prefix`. The plural is not
exposed by it. A `hide` *below* the collection applies to both names, otherwise `item.purchasePrice` would bypass
`hide( "items.purchasePrice" )`. `hide( "items" )` only hides the plural, so an API can offer only the singular.

Client input only ends up in the arguments of comparisons. An `expand` function builds nodes instead of text, so an
argument such as `x,status==SECRET` stays one argument. A function must not use an argument as the path of a comparison.

### 7. Cursor

* **No change of the format**: `anyOf`, `allOf`, `element` and `expand` only create existing filter types.
* **Computed values are fixed** when `toFilter(…)` creates the filter of the first page. The cursor contains the value, so
  all pages, the reversed direction and the total count refer to the same point in time. A request *without* a cursor
  calculates it again.
* **Recalculation per page** is possible with a handler which returns a named `FilterRule` and a `RuleFactory` in the
  `RequestSerializer`. It is not the default, since entities could be skipped between pages.
* Existing cursors stay valid if an alias is changed, but keep the old meaning.
* The cursor contains the real attribute names. It is encrypted by the `RequestSerializer`, so they are not revealed. The
  attribute resolver of the serializer must know the real attributes, not the aliases.
* **Handler results** must be serializable: `Filter`, AND / OR lists, element / outer filters, or a `FilterRule` with a
  registered factory. `ToDtoMapper` rejects other types with a `SerializerException` (#341).

### 8. Errors

Every error caused by the expression of the client is an `IllegalRsqlExpressionException`:

```java
/**
 * Thrown when an RSQL expression is invalid. The message is meant for the client, the cause may contain internal names.
 */
public class IllegalRsqlExpressionException extends IllegalArgumentException { … }

public class RsqlSyntaxException extends IllegalRsqlExpressionException { … }   // was: RuntimeException
```

So an application needs a single `@ExceptionHandler( IllegalRsqlExpressionException.class )` for `400 Bad Request`, and
does not have to treat every `IllegalArgumentException` as an error of the client. The message contains the selector
written by the client:

| Expression                    | Message                                                                       |
|-------------------------------|-------------------------------------------------------------------------------|
| `outdated==maybe`             | `Unsupported value 'maybe' for selector outdated, supported: true, false`     |
| `outdated=gt=1`               | `Unsupported operator =gt= for selector outdated, supported: ==, !=`          |
| `size==abc` (numeric paths)   | `Invalid value for selector size: abc`                                        |
| `firstname==A` (hidden)       | `Unsupported selector: firstname`                                             |

Who is responsible decides on the type:

| Cause                                                                        | Exception                                           |
|------------------------------------------------------------------------------|-----------------------------------------------------|
| Syntax error                                                                 | `RsqlSyntaxException`                               |
| Invalid selector, element variable, operator or value                        | `IllegalRsqlExpressionException`                    |
| The attribute resolver rejects a selector written by the client              | `IllegalRsqlExpressionException`, original as cause |
| `expand` function or handler throws an `IllegalRsqlExpressionException`      | passed on unchanged                                 |
| `expand` function or handler throws another exception                        | passed on unchanged (server error)                  |
| `expand` function returns a path which cannot be resolved                    | `IllegalStateException` (server error)              |
| Invalid configuration in `withSelectors`                                     | `IllegalArgumentException` at startup               |

The exception also replaces the existing ones in `Selector` and `RsqlFilterVisitor`, and wraps the
`ConversionFailedException` of Spring.

**Compatibility**: code which catches `IllegalArgumentException` or `RsqlSyntaxException` still works, but a
`catch ( IllegalArgumentException )` now also gets syntax errors and invalid values. Code which catches
`ConversionFailedException` must be changed. In PR #319, `IllegalRsqlExpressionException` takes the place of
`RsqlException`.

### 9. Tests

* **Expansion** (`RsqlFilterFactoryTest`): all operators for `anyOf` / `allOf`, wildcards, nesting in AND / OR.
* **Computed conditions**: `==` / `!=` with `asBoolean()`, all operators with `to(…)`, rejected operators and values.
* **Element aliases**: every row of the table in section 5, nested and basic collections, combination with `anyOf`.
* **Variables**: transfer from the client, local variables of a function, `[*]` next to a function with `[*]`.
* **Security**: hidden attributes (paths below, trailing dot, with variables, by an element alias), RSQL syntax in client
  arguments.
* **Configuration**: unknown paths (also in `hide`), duplicate names and colliding element aliases fail at startup.
* **Errors**: each row of the tables in section 8.
* **Cursor** (`cursorpaging-jpa-api`): round trip with a mutable `Clock`; the value stays the same.
* **PostgreSQL**: `name!=A` and `outdated` with `NULL` values, negated alias on a collection path, `item.sku!=A` compared
  to `items.sku!=A`.

### 10. Steps

1. `IllegalRsqlExpressionException` for the existing errors.
2. `SelectorExpander` with `attribute`, `prefix`, `allAttributes`, `hide`, `anyOf`, `allOf` and the allowlist.
3. `expand` with `RsqlComparison` and `Rsql`, including the scopes of variables.
4. `element`, and the transfer of variables written by the client.
5. `handler`.
6. `rsql.md`: a section "Selector aliases" with the examples `name`, `outdated` and `item`, `NULL` semantics and cursor
   behaviour; an alias and the exception handler in the example webapp.

Each step can be a separate pull request. Steps 2 and 3 cover both examples of the issue.

## Coverage of the Acceptance Criteria

| Criterion (#330)                 | Covered by                                                         |
|----------------------------------|--------------------------------------------------------------------|
| Expansion to several attributes  | `anyOf` / `allOf` (section 3)                                      |
| Negation                         | `anyOf` / `allOf` (section 3); by the function for computed conditions (section 4) |
| Computed conditions              | `expand` (section 4)                                               |
| Declarative                      | builder for several paths and elements; a short function without Criteria API for computed conditions; `handler` as hook (section 1) |
| Security                         | section 6; the allowlist checks the written selector only          |
| Composition                      | expansion before the variable binding (sections 2 and 5)           |
| Cursor                           | value fixed on the first page (section 7)                          |
| Errors                           | section 8                                                          |
| Documentation                    | step 6                                                             |

## Consequences

### Positive

* Both examples of the issue need no Criteria API code.
* Invalid expressions have a common exception type.
* Clients see stable names; the entity model can change without changing the API.
* Configuration errors are found at startup, except in `expand` functions.
* The core and the cursor format stay unchanged.

### Negative

* A second place to restrict selectors, next to `withAttributeResolver`. The documentation should recommend
  `withSelectors` for this purpose.
* The author of an `expand` function is responsible for operators and negation.
* `item.sku!=A` and `items.sku!=A` have different meanings.
* `Node` of `rsql-parser` becomes part of the public API.
* `Translation` must know the origin of a comparison.

### Neutral

* PR #319 overlaps with this proposal (`withSelectors`, `anyOf`, `withSelector`) and should be aligned with it: aliases and
  handlers move into `withSelectors`, and `anyOf` also supports collection paths.

## Open Questions

* Should `withSelectors` be an allowlist by default (proposed), or should it expose all attributes unless restricted?
* Should `name!=A` match entities where one of the attributes is `NULL`? Proposed: no, consistent with `!=` on a single
  attribute.
