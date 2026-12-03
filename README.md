# Dracolich Forge

**Dracolich Forge** is the shared Java library behind every Dracolich service. The `common` module
carries the platform's cross-cutting infrastructure — response envelope, error framework, and
identity/authorization primitives. The `roller` module provides provably-fair random number
generation for dice rolls, loot drops, and weighted item selection; it is a legacy of forge's origin
as a general online-RPG toolkit and is **not currently used by any MTG service**.

Consumed by `dracolich-user-api`, `dracolich-mtg-library-api`, `dracolich-ai-api` and
`dracolich-mtg-deck-builder-api`.

## Features

### Common
- **Response Wrapping**: Automatic `DmdResponse` envelope for all controller returns
- **Error Framework**: Typed error codes, `ApiError`, and `ResponseException` with global `ControllerAdvice`
- **Security**: Unified `Principal` abstraction across `JwtAuthenticationWebFilter` (authenticated) and `AnonCookieFilter` (anonymous users with signed cookies), plus reactive helpers for reading the current identity and enforcing ownership

### Roller
- **Provably-Fair RNG**: HMAC-SHA256-based deterministic random selection that can be independently verified
- **Flexible Weighted Selection**: Generic weighted choice algorithm for any type of item
- **Dice Rolling**: Simple API for rolling dice (D20, D6, etc.) with cryptographic guarantees
- **Seed Chain Advancement**: SHA-256-based seed progression for sequential rolls
- **Debug Information**: Complete audit trail with HMAC values, messages, and intermediate computations
- **Generic Primitives**: Reusable building blocks (`Prf`, `Select`, `RollContext`) for custom use cases

## Modules

| Module | Description |
|---|---|
| `common` | Shared infrastructure — response wrappers, error handling, JWT security filter |
| `roller` | Provably-fair RNG — HMAC-SHA256 dice rolls, weighted selection |

## Requirements

- Java 25+
- Lombok (annotation processing enabled)

## Quick Start

### Rolling a D20

```java
import dm.dracolich.forge.Roll;

String serverSeed = "secret-server-seed";
String clientSeed = "player-chosen-seed";
long nonce = 1;

// Roll a D20 (returns index 0-19)
int result = Roll.drawIndex(serverSeed, clientSeed, nonce, "dice", 20);
System.out.println("D20 roll: " + (result + 1)); // Convert to 1-20
```

### Weighted Item Selection

```java
import dm.dracolich.forge.Roll;
import dm.dracolich.forge.to.Value;
import java.util.List;

Value common = Value.builder().id("Common").weight(70).count(10).build();
Value rare = Value.builder().id("Rare").weight(25).count(5).build();
Value legendary = Value.builder().id("Legendary").weight(5).count(2).build();

List<Value> rarities = List.of(common, rare, legendary);

Value chosen = Roll.drawWeighted(
    serverSeed, 
    clientSeed, 
    nonce, 
    "rarity", 
    rarities, 
    v -> v.getWeight()
);

System.out.println("Selected rarity: " + chosen.getId());
```

### Full Provably-Fair Roll with Debug Info

```java
import dm.dracolich.forge.Roll;
import dm.dracolich.forge.to.Value;
import java.util.List;
import java.util.Map;

Value common = Value.builder().id("Common").weight(70).count(10).build();
Value rare = Value.builder().id("Rare").weight(25).count(5).build();
Value legendary = Value.builder().id("Legendary").weight(5).count(2).build();

Roll.FairRoll result = Roll.fairRoll(
    serverSeed,
    clientSeed,
    nonce,
    List.of(common, rare, legendary),
    true  // advance server seed
);

Map<String, Object> rollResult = result.result();
System.out.println("Rarity: " + rollResult.get("value"));
System.out.println("Item index: " + rollResult.get("item"));
System.out.println("Next server seed: " + result.nextServerSeed());

// Access debug information for verification
Map<String, Object> debug = (Map<String, Object>) rollResult.get("debug");
System.out.println("Value HMAC: " + debug.get("value_hmac_hex"));
System.out.println("Item HMAC: " + debug.get("item_hmac_hex"));
```

## API Reference

### Core Classes

#### `Roll`

Main entry point for all rolling operations.

**Static Methods:**

- `drawIndex(serverSeed, clientSeed, nonce, category, size)` - Select an index from 0 to size-1
- `drawWeighted(serverSeed, clientSeed, nonce, category, items, weightFn)` - Select item by weight
- `fairRoll(serverSeed, clientSeed, nonce, values, advanceServerSeed)` - Full two-stage roll with debug info
- `seedChainAdvance(serverSeed)` - Compute SHA-256 of seed for next roll
- `validateHmac(secretKey, message, expectedHmacHex)` - Verify HMAC (constant-time)
- `buildMessage(clientSeed, nonce, category)` - Build message for HMAC computation

#### `Roll.RollContext`

Record holding roll parameters:

```java
public record RollContext(String serverSeed, String clientSeed, long nonce) { }
```

#### `Roll.Prf`

Pseudo-random function primitives:

- `drawInt(RollContext ctx, String category)` - Get deterministic int from HMAC
- `drawHex(RollContext ctx, String category)` - Get HMAC as hex string

#### `Roll.Select`

Generic selection algorithms:

- `weightedChoice(items, weightFn, draw)` - Pick item by weight
- `indexChoice(size, draw)` - Map draw to index (returns -1 if size ≤ 0)

#### `Value`

Represents a rollable value (dice face, item rarity, etc.):

```java
public class Value {
    private String id;       // Identifier (e.g., "Common", "D20")
    private Integer weight;  // Weight for selection (null/0 = not chosen)
    private Integer count;   // Number of items in this value
}
```

### `FairRoll` Result Structure

```java
public record FairRoll(Map<String, Object> result, String nextServerSeed) { }
```

**Result Map Keys:**

- `"value"` - Selected value ID
- `"item"` - Selected item index (or null if count is 0/null)
- `"debug"` - Map with verification data:
  - `"server_seed_used"`, `"client_seed"`, `"nonce"`
  - `"value_msg"`, `"value_hmac_hex"`, `"value_value"`, `"value_roll"`
  - `"item_msg"`, `"item_hmac_hex"`, `"item_value"`, `"item_index"`
  - `"selected_value_weight"`, `"items_in_value"`, `"total_weight"`

## How Provably-Fair Works

1. **Server Seed**: Secret value known only to the server
2. **Client Seed**: Public value chosen by the player
3. **Nonce**: Counter incremented for each roll
4. **Category**: Distinguishes different draws ("value", "item", "dice")

### Algorithm

```
HMAC = HMAC-SHA256(serverSeed, "clientSeed:nonce:category")
value = first 4 bytes of HMAC as unsigned int
result = value % poolSize
```

### Verification

Players can verify rolls by:

1. Obtaining the server seed (revealed after roll or session end)
2. Computing HMAC with their client seed and nonce
3. Comparing with the published HMAC hex in debug info
4. Verifying the selection matches the computed value

### Seed Chain

Server seeds advance via SHA-256 hashing:

```
nextServerSeed = SHA-256(currentServerSeed)
```

This allows pre-commitment: server publishes future seed hashes, then reveals seeds later for verification.

## Testing

```bash
# Run all tests
mvn test

# Run only roller module tests
mvn test -pl roller

# Run with coverage
mvn clean verify
```

### Example Test

```java
@Test
void d20_deterministic_roll() {
    Value d20 = Value.builder().id("D20").weight(1).count(20).build();
    
    Roll.FairRoll result = Roll.fairRoll(
        "server-seed",
        "client-seed",
        42L,
        List.of(d20),
        true
    );
    
    Integer itemIndex = (Integer) result.result().get("item");
    assertTrue(itemIndex >= 0 && itemIndex < 20);
}
```

## Use Cases

- **Online Casinos**: Provably-fair dice games, slot machines
- **RPG Loot Systems**: Weighted rarity selection with item drops
- **Gacha Games**: Transparent pull mechanics
- **Tabletop RPG Tools**: Verifiable dice rolling for online play
- **Randomized Rewards**: Any system requiring transparent RNG

## Building from Source

```bash
git clone https://github.com/Ixian-Works/dracolich-forge.git
cd dracolich-forge
mvn clean install
```

## Common Module

The `common` module provides shared infrastructure for all Dracolich services.

### Response Handling

Standardized response wrapper used across all APIs:

```java
import dm.dracolich.forge.response.DmdResponse;

// Success
new DmdResponse<>(payload);
new DmdResponse<>(payload, "Custom message");

// Error
DmdResponse.of(errors, HttpStatus.BAD_REQUEST, "Validation failed");
```

**Reading another service's envelope:** judge the call by the response's status, and treat `success` as a
convenience. Read back from JSON it is what the other service wrote.

**`DmdResponseWrapper`** automatically wraps all controller returns from `dm.dracolich.*` packages in `DmdResponse`. Controllers return raw `Mono<T>` / `Flux<T>` — the wrapper handles the envelope.

### Error Handling

```java
import dm.dracolich.forge.error.ApiError;
import dm.dracolich.forge.error.ErrorCode;
import dm.dracolich.forge.exception.ResponseException;

// Throw from service layer — ControllerAdvice handles the rest
throw new ResponseException(
    "Something went wrong",
    List.of(new ApiError(myErrorCode)),
    HttpStatus.BAD_REQUEST
);
```

- **`ErrorCode`** — interface with `getCode()` and `getMessage()`. Each service implements its own enum.
- **`ApiError`** — wraps an `ErrorCode` with optional `severity` and `field`.
- **`ControllerAdvice`** — turns every failure into `ResponseEntity<DmdResponse<?>>`:

| What failed | Status | Errors |
|---|---|---|
| A `ResponseException` thrown by a service | the one it carries | the ones it carries |
| forge's `ValidationException` | 400 | one per error code |
| A request body that fails validation (`WebExchangeBindException`) | 400 | `DMD043` once per rejected field, with `field` set |
| A parameter that is missing or can't be converted, such as `?format=NOPE` | 400 | `DMD043`, with `field` set to the parameter's name |
| A body that can't be read, such as malformed JSON | 400 | `DMD043` |
| The wrong method or content type, and any other `ResponseStatusException` below 500 | the one Spring chose (405, 415, …), with its headers | `DMD043` |
| Anything else, including a `ResponseStatusException` of 500 or above | 500, or the status it carries | `DMD001`, and a message that says nothing of the cause |

`DMD043` means the caller sent something the service could not take. `DMD001` means the service
failed. An alert on 5xx should never fire on the first.

### Security

Unified identity and authorization primitives for all Dracolich services. Supports authenticated users (JWT) and anonymous users (signed cookie), behind a single `Principal` abstraction so services don't need to care which mechanism produced the identity.

#### Identity types

| Class | Role |
|---|---|
| `Principal` | Immutable record `(type, id)` representing the current caller. Factories: `Principal.user(userId)`, `Principal.anon(anonId)`. Convenience: `isUser()`, `isAnon()`. |
| `PrincipalType` | Enum: `USER` \| `ANON`. |

Services never construct a `Principal` — filters do. Services only read the current one.

#### Reading the current identity

```java
import dm.dracolich.forge.security.ReactiveSecurityContextUtil;

ReactiveSecurityContextUtil.getPrincipal()
    .switchIfEmpty(Mono.error(unauthorized()))
    .flatMap(principal -> { /* ... */ });
```

Returns `Mono<Principal>`. Empty means no identity present in the security context.

#### Ownership checks

```java
import dm.dracolich.forge.security.OwnershipResolver;

boolean owns = OwnershipResolver.ownedBy(principal, resource.getUserId(), resource.getAnonId());
```

Matches strictly by `PrincipalType`: a `USER` principal is only checked against `ownerUserId`, an `ANON` principal only against `ownerAnonId`. Cross-type ID collisions cannot grant access.

#### JWT authentication

`JwtTokenValidator` — interface each service implements with its own validation:

```java
public interface JwtTokenValidator {
    Mono<Claims> validate(String token);
}
```

`JwtAuthenticationWebFilter` — reactive `WebFilter` that reads `Authorization: Bearer <token>`, validates via `JwtTokenValidator`, and populates `Principal.user(subject)` with `ROLE_<accessLevel>` authority.

```java
@Bean
public JwtAuthenticationWebFilter jwtFilter(JwtTokenValidator validator) {
    return new JwtAuthenticationWebFilter(validator);
}
```

- No `Authorization` header, or a scheme other than `Bearer`: the request passes through with no principal, so `AnonCookieFilter` can identify it.
- A `Bearer` token that is invalid, expired or has no subject: the filter answers **401** with `WWW-Authenticate: Bearer error="invalid_token"` and a `DmdResponse` body with `DMD055`, and logs a WARN. The body is written by the application's own codecs (`DmdResponseWriter`), so it reads back like every other envelope. A service's own filter can answer through `DmdResponseWriter` too. It never downgrades the caller to anonymous, so a client with an expired token refreshes and retries instead of acting as a visitor.
- Endpoints that must work with a stale token, such as login and token refresh, are listed with the second constructor argument. The token is ignored on those requests, as if no header had been sent:

  ```java
  new JwtAuthenticationWebFilter(validator,
          exchange -> exchange.getRequest().getPath().pathWithinApplication().value().startsWith("/auth/"));
  ```

- Only validation is guarded. An error from the rest of the chain reaches the caller unchanged, and the handler runs once.
- Filter order: `10`.

For verifier-only services (everyone except `dracolich-user-api`), use the bundled `EcPublicKeyJwtValidator` — no need to write your own implementation:

```java
@Bean
public JwtTokenValidator jwtTokenValidator(@Value("${dracolich.jwt.public-key}") Resource pem) {
    return EcPublicKeyJwtValidator.fromResource(pem);
}
```

Property:

```yaml
dracolich:
  jwt:
    public-key: classpath:keys/ec-public.pem  # dev: bundled
    # public-key: file:/etc/dracolich/keys/ec-public.pem  # prod: mounted secret
```

Factory methods:
- `fromResource(Resource)` — load from a Spring `Resource` (classpath or file path)
- `fromPem(String)` — parse a PEM string directly
- `new EcPublicKeyJwtValidator(ECPublicKey)` — pass an already-parsed key

For services that **issue** tokens (just `dracolich-user-api` today), implement `JwtTokenValidator` yourself alongside the signing logic — see `user-api`'s `JwtServiceImpl` for the pattern.

#### Anonymous identity (signed cookies)

For flows where anonymous users need persistent identity across requests — e.g. editing a draft deck before signing up. Two components:

**`AnonCookieSigner`** — HMAC-SHA256 signer/verifier for `anon_id.expiresAtMillis.hmac` cookies. Constant-time comparison on verify.

```java
@Bean
public AnonCookieSigner anonCookieSigner(@Value("${dracolich.cookie.secret}") String secret) {
    return new AnonCookieSigner(secret);  // secret must be >= 32 chars
}
```

**`AnonCookieFilter`** — web filter that reads the cookie, sets `Principal.anon(id)` when valid, or mints a new id when absent/invalid.

```java
@Bean
public AnonCookieFilter anonCookieFilter(AnonCookieSigner signer,
                                          @Value("${dracolich.cookie.lifetime:PT24H}") Duration lifetime,
                                          @Value("${dracolich.cookie.secure:false}") boolean secure) {
    return new AnonCookieFilter(signer, lifetime, secure);
}
```

Behavior:
- If a `Principal` is already in the context (e.g. JWT filter ran first): **skips**. JWT wins.
- Valid signed cookie present: reads `anon_id`, sets `Principal.anon(anonId)`.
- No cookie or tampered/expired: mints a new `anon_id`, signs + adds to response, sets `Principal.anon(newId)`.

Response cookie attributes: `HttpOnly`, `SameSite=Lax`, `Secure` configurable, `Path=/`. Filter order: `20` (after JWT).

**Reading the anon cookie directly** (for flows like `/claim` that need to verify the cookie matches a resource — not just that the caller is authed):

```java
Optional<String> anonId = AnonCookieFilter.readAnonIdCookie(exchange, signer);
```

#### Typical wiring (services using both)

```java
@Bean
public SecurityWebFilterChain securityFilterChain(ServerHttpSecurity http,
                                                   JwtAuthenticationWebFilter jwtFilter,
                                                   AnonCookieFilter anonFilter) {
    return http
        .csrf(ServerHttpSecurity.CsrfSpec::disable)
        .addFilterAt(jwtFilter, SecurityWebFiltersOrder.AUTHENTICATION)
        .addFilterAfter(anonFilter, SecurityWebFiltersOrder.AUTHENTICATION)
        .authorizeExchange(ex -> ex.anyExchange().permitAll())  // filters don't reject; services enforce via Principal
        .build();
}
```

Services then call `getPrincipal()` + `OwnershipResolver` per endpoint to decide 401/403/200.

#### Required properties

```yaml
dracolich:
  cookie:
    secret: ${ANON_COOKIE_SECRET}   # >= 32 chars, HMAC signing key
    lifetime: PT24H                 # ISO-8601 Duration, default PT24H
    secure: false                   # true in prod (HTTPS only)
```

### Installation

Published to GitHub Packages — consumers need `-s ~/.m2/settings-personal.xml` (or equivalent
credentials) to resolve it. Pin the version in a property so it is bumped in one place:

```xml
<properties>
    <dracolich.forge.version>8.1.3</dracolich.forge.version>
</properties>

<!-- Response handling, error framework, security -->
<dependency>
    <groupId>dm.dracolich.forge</groupId>
    <artifactId>common</artifactId>
    <version>${dracolich.forge.version}</version>
</dependency>

<!-- Provably-fair RNG (optional — not used by any MTG service) -->
<dependency>
    <groupId>dm.dracolich.forge</groupId>
    <artifactId>roller</artifactId>
    <version>${dracolich.forge.version}</version>
</dependency>
```

Use 8.1.3 or later: it answers 401 to an invalid or expired bearer token instead of treating the caller
as anonymous, and 400 to a malformed request instead of 500. Versions up to 8.1.2 do neither, so pin 8.1.3 or later.

Note the major version moves fast: CI bumps **major** on any commit whose subject starts with
`feature`, so 8.x reflects the number of feature commits, not breaking-change intent.

## Project Structure

```
forge/
├── pom.xml                 # Parent POM
├── common/                 # Shared infrastructure
│   └── src/main/java/dm/dracolich/forge/
│       ├── controller/
│       │   └── ControllerAdvice.java
│       ├── error/
│       │   ├── ApiError.java
│       │   ├── ErrorCode.java
│       │   ├── ErrorCodes.java
│       │   ├── ErrorSeverity.java
│       │   └── DmdError.java
│       ├── exception/
│       │   ├── ResponseException.java
│       │   └── ValidationException.java
│       ├── response/
│       │   ├── DmdResponse.java
│       │   └── DmdResponseWrapper.java
│       └── security/
│           ├── AnonCookieFilter.java
│           ├── AnonCookieSigner.java
│           ├── EcPublicKeyJwtValidator.java
│           ├── JwtAuthenticationWebFilter.java
│           ├── JwtTokenValidator.java
│           ├── OwnershipResolver.java
│           ├── Principal.java
│           ├── PrincipalType.java
│           └── ReactiveSecurityContextUtil.java
└── roller/                 # Provably-fair RNG
    └── src/main/java/dm/dracolich/forge/
        ├── Roll.java
        └── to/
            └── Value.java
```

---

Part of the [Dracolich](https://github.com/orgs/Ixian-Works/repositories?q=dracolich) platform. For the
cross-repo picture — service topology, release pipeline, shared conventions — see the workspace guide
at `~/Dev/Dracolich/CLAUDE.md`.
