# Gateway Security Fix Summary

## Changes Applied to `JwtAuthGatewayFilter.java`

### 1. **Header Extraction** ✅
- Already correctly using `exchange.getRequest().getHeaders().getFirst(HttpHeaders.AUTHORIZATION)`
- Enhanced with null-check before prefix validation

### 2. **Prefix Stripping** ✅
- **Fixed**: Changed from case-sensitive `startsWith(BEARER_PREFIX)` to **case-insensitive** `startsWith("bearer ")`
- Using `.toLowerCase()` on the header value before comparison
- Correctly using `.substring(7)` to isolate the token (skip "Bearer " = 7 chars)
- Added explicit token empty check

### 3. **Filter Chain** ✅
- Verified: After successful JWT validation, returns `chain.filter(mutated)` ✓
- Does NOT call `exchange.getResponse().setComplete()` on success ✓
- Only calls `setComplete()` on error responses

### 4. **Error Details** ✅
- **Missing Authorization header**: `"Missing Authorization header"`
- **Invalid prefix**: `"Invalid Authorization header prefix: must start with 'Bearer '"`
- **Empty token**: `"Token cannot be empty"`
- **JWT validation failure**: `"JWT validation failed: " + ex.getMessage()` (includes specific JWT exception)
- All errors include `X-Auth-Error` response header

## Removed Unused Code
- Removed `BEARER_PREFIX` constant (now using inline string)
- Removed empty `ignored` exception variable

## Architecture: WebFilter vs GlobalFilter

### **GlobalFilter** (Currently Used)
```
Request → [Spring Security] → [GlobalFilter Chain] → [Route] → Service
                ↓
        Applies to ALL routes
```

**Advantages:**
- Executes **after** Spring Security filter chain
- Can access Spring Security context and claims
- Single point of authentication for ALL routes
- Better visibility in error responses (custom headers)
- Cleaner integration with reactive WebFlux stack

**Current Implementation:**
- `JwtAuthGatewayFilter` implements `GlobalFilter, Ordered`
- Order: `-100` (runs early in filter chain)
- Permits `/auth/**` and `/actuator/**` paths
- Validates JWT for all other paths

### **WebFilter** (Deprecated in Gateway Context)
```
Request → [WebFilter Chain] → [Spring Security] → [GlobalFilter] → [Route] → Service
```

**Disadvantages:**
- Redundant when using `GlobalFilter` + `permitAll()` rules
- Would duplicate JWT validation logic
- Creates competing authentication mechanisms
- More complex ordering and coordination

## Why Single GlobalFilter Is Better

1. **DRY Principle**: One location for JWT validation logic
2. **Performance**: No redundant validation passes
3. **Maintainability**: Clear authentication flow
4. **Spring Security Integration**: Works seamlessly with `permitAll()` rules in `SecurityConfig`
5. **Error Handling**: Centralized error response formatting

## Security Config Integration

The `SecurityConfig` uses path-based authorization:
```java
.authorizeExchange(exchanges -> exchanges
    .pathMatchers("/auth/**", "/actuator/**").permitAll()
    .anyExchange().authenticated()
)
```

Combined with `JwtAuthGatewayFilter`:
- Public paths bypass GlobalFilter JWT check (early return)
- Protected paths require valid JWT token
- Consistent error responses with `X-Auth-Error` header

## Testing Checklist

- [x] Code compiles without errors
- [ ] Test public path access (should not require JWT):
  - `GET /auth/login` → 200 OK
  - `GET /actuator/health` → 200 OK
  
- [ ] Test protected path with valid JWT:
  - `GET /api/v1/loans` with `Authorization: Bearer <valid-jwt>` → 200 OK
  
- [ ] Test protected path without JWT:
  - `GET /api/v1/loans` → 401 Unauthorized
  - Response header `X-Auth-Error: Missing Authorization header`
  
- [ ] Test protected path with invalid prefix:
  - `GET /api/v1/loans` with `Authorization: Basic xyz` → 401 Unauthorized
  - Response header `X-Auth-Error: Invalid Authorization header prefix: must start with 'Bearer '`
  
- [ ] Test protected path with malformed JWT:
  - `GET /api/v1/loans` with `Authorization: Bearer invalid-token` → 401 Unauthorized
  - Response header includes JWT exception details

## JWT Secret Alignment

Verify that the JWT secret is synchronized across services:

**Gateway** (`services/api-gateway/src/main/resources/application.yml`):
```yaml
security:
  jwt:
    secret: ${JWT_SECRET:change-me-to-a-very-long-secret-key-at-least-32-bytes}
```

**Loan Processing** (must match):
```yaml
security:
  jwt:
    secret: ${JWT_SECRET:change-me-to-a-very-long-secret-key-at-least-32-bytes}
```

Ensure both services use the same `JWT_SECRET` environment variable value.

