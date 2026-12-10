# 02. Module `security` — Hạ Tầng Xác Thực JWT, Thu Hồi Tức Thì & Phân Quyền Động

> [!IMPORTANT]
> Module `security` chỉ chứa **cơ chế bảo mật hạ tầng (Stateless Bearer Filter, ký/xác minh JWT, thu hồi token thời gian thực trên Redis, đánh giá quyền RBAC)**. Module này **chỉ phụ thuộc `common`**, hoàn toàn không biết bảng `users` hay luồng đăng nhập của `auth`.

---

## 1. Cây Thư Mục Riêng Của Module `security`

```text
cntt.dev.backend.security/
├── config/
│   ├── [R] JwtProperties.java
│   ├── [R] CorsProperties.java
│   └── [C] SecurityFilterChainConfig.java
├── context/
│   └── [C] SpringSecurityCurrentUserProvider.java
├── filter/
│   ├── [C] BearerTokenAuthenticationFilter.java
│   ├── [C] JsonAuthenticationEntryPoint.java
│   └── [C] JsonAccessDeniedHandler.java
├── permission/
│   ├── [I] IPermissionLookupPort.java
│   └── [C] CustomPermissionEvaluator.java
├── revocation/
│   ├── [I] IAccessTokenRevocationStore.java
│   └── [C] RedisAccessTokenRevocationStore.java
└── token/
    ├── [I] IAccessTokenIssuer.java
    ├── [I] IAccessTokenVerifier.java
    ├── [I] IRefreshTokenGenerator.java
    ├── [I] IJwtKeyRingProvider.java
    ├── [R] AccessTokenClaims.java
    ├── [R] IssuedAccessToken.java
    ├── [R] IssuedRefreshToken.java
    ├── [C] ConfigJwtKeyRingProvider.java
    ├── [C] JjwtAccessTokenAdapter.java
    └── [C] SecureRandomRefreshTokenGenerator.java
```

---

## 2. Phân Tích Vai Trò SOLID & Giải Thích Toàn Bộ 21 Class/Interface Trong `security`

### 2.1. Tổng Quan Thiết Kế SOLID Của Module `security`

- **SRP**: Chỉ chịu trách nhiệm bảo mật hạ tầng (Filter Chain, ký/xác minh JWT, xoay khóa `kid`, thu hồi token trên Redis, đánh giá RBAC) — tuyệt đối không dính nghiệp vụ login/register/OTP của `auth` hay bảng `users`.
- **OCP**: `SecurityFilterChainConfig` thu thập tự động `List<ISecurityRouteProvider>` từ tất cả module nghiệp vụ; `IJwtKeyRingProvider` hỗ trợ xoay khóa ký JWT không downtime (`kid`).
- **ISP**: Tách rạch ròi `IAccessTokenIssuer` (chỉ `auth` được quyền phát hành) và `IAccessTokenVerifier` (chỉ Filter được quyền đọc & xác minh).
- **DIP**: Định nghĩa port `IPermissionLookupPort` ngay trong `security` để `user` cung cấp adapter đảo chiều phụ thuộc; triển khai `ICurrentUserProvider` của `common`.

### 2.2. Giải Thích Chi Tiết Từng Package & File (21/21)

#### `security.config` (3 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `JwtProperties` | `[R]` Record | **SRP** | `@ConfigurationProperties` nạp cấu hình JWT từ `application.yaml`: `issuer`, `accessTokenExpiration`, `refreshTokenExpiration`, `activeKeyId` và bản đồ khóa `keys` (`kid -> secret`) phục vụ key rotation. |
| `CorsProperties` | `[R]` Record | **SRP** | `@ConfigurationProperties` nạp cấu hình CORS (`allowedOrigins`, `allowedMethods`, `allowedHeaders`, `exposedHeaders`, `allowCredentials`, `maxAge`) cho phép cấu hình riêng từng môi trường dev/staging/prod. |
| `SecurityFilterChainConfig` | `[C]` Class | **OCP + SRP** | Khai báo bean `SecurityFilterChain` (Stateless, tắt CSRF/formLogin/httpBasic, bật CORS & security headers), gắn `BearerTokenAuthenticationFilter`, `JsonAuthenticationEntryPoint`, `JsonAccessDeniedHandler` và tự động gom toàn bộ `List<ISecurityRouteProvider>` từ các module nghiệp vụ. |

#### `security.context` (1 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `SpringSecurityCurrentUserProvider` | `[C]` Class | **DIP + SRP** | Thực thi `ICurrentUserProvider` của `common`: trích xuất `AuthenticatedPrincipal` từ `SecurityContextHolder` để các module nghiệp vụ lấy thông tin người dùng hiện tại mà không import Spring Security. |

#### `security.filter` (3 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `BearerTokenAuthenticationFilter` | `[C]` Class | **SRP + ISP** | `OncePerRequestFilter` đọc header `Authorization: Bearer <jwt>`, gọi `IAccessTokenVerifier` kiểm tra chữ ký & hạn, gọi `IAccessTokenRevocationStore` kiểm tra thu hồi 3 tầng trên Redis rồi nạp `AuthenticatedPrincipal` vào `SecurityContextHolder`. |
| `JsonAuthenticationEntryPoint` | `[C]` Class | **SRP** | Thực thi Spring `AuthenticationEntryPoint`: khi request thiếu token, token hết hạn, sai chữ ký hoặc đã bị thu hồi, trả JSON `ApiResponse` chuẩn HTTP `401 Unauthorized` thay vì trang lỗi mặc định. |
| `JsonAccessDeniedHandler` | `[C]` Class | **SRP** | Thực thi Spring `AccessDeniedHandler`: khi người dùng đã xác thực nhưng thiếu Role/Permission ở endpoint hoặc `@PreAuthorize`, trả JSON `ApiResponse` chuẩn HTTP `403 Forbidden`. |

#### `security.permission` (2 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `IPermissionLookupPort` | `[I]` Interface | **DIP (Hexagonal Port)** | Port do `security` định nghĩa để tra cứu tập mã quyền (`Set<String>`) từ tập `roleCodes`; module `user` cung cấp adapter (`UserPermissionLookupAdapter`) nhằm đảo chiều phụ thuộc, giúp `security` không phụ thuộc ngược vào `user`. |
| `CustomPermissionEvaluator` | `[C]` Class | **SRP + DIP** | Thực thi Spring `PermissionEvaluator` kết nối với `@PreAuthorize("hasPermission(...)")`: lấy `roles` từ `Authentication`, tra quyền qua `IPermissionLookupPort` (được cache Redis) và quyết định cho phép hay từ chối. |

#### `security.revocation` (2 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `IAccessTokenRevocationStore` | `[I]` Interface | **DIP + LSP** | Hợp đồng thu hồi Access Token tức thì theo **3 cấp độ**: theo `jti` (logout 1 token), theo `sessionId` (đá 1 thiết bị từ xa), và theo `userRevokedBefore` (đổi mật khẩu / khóa tài khoản / logout tất cả thiết bị). |
| `RedisAccessTokenRevocationStore` | `[C]` Class | **SRP + DIP** | Thực thi `IAccessTokenRevocationStore` bằng `StringRedisTemplate`: ghi key với TTL đúng bằng thời gian sống còn lại của JWT và kiểm tra cả 3 cấp độ chỉ bằng **1 lệnh `MGET` duy nhất (< 1ms)** trên mỗi request. |

#### `security.token` (10 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `IAccessTokenIssuer` | `[I]` Interface | **ISP + DIP** | Hợp đồng phát hành Access Token JWT từ `AuthenticatedPrincipal`; chỉ module `auth` được inject để ký tạo token mới khi login/refresh. |
| `IAccessTokenVerifier` | `[I]` Interface | **ISP + DIP** | Hợp đồng xác minh chữ ký, `issuer`, hạn dùng `exp` và giải mã chuỗi JWT sang `AccessTokenClaims`; `BearerTokenAuthenticationFilter` chỉ được inject interface chỉ-đọc này. |
| `IRefreshTokenGenerator` | `[I]` Interface | **SRP + DIP** | Hợp đồng sinh chuỗi Refresh Token ngẫu nhiên mật mã học (opaque token) tách biệt hoàn toàn với JWT để module `auth` băm SHA-256 và quản lý vòng đời trong DB. |
| `IJwtKeyRingProvider` | `[I]` Interface | **OCP + DIP** | Cung cấp active signing key kèm header `kid` (Key ID) và tra cứu verification key theo `kid` → cho phép **xoay khóa ký JWT zero-downtime** (khóa cũ & mới xác minh song song trong cửa sổ 15 phút). |
| `AccessTokenClaims` | `[R]` Record | **SRP** | Record bất biến chứa các claim đã xác minh từ JWT (`jti`, `userId`, `sessionId`, `username`, `roles`, `issuedAt`, `expiresAt`) phục vụ kiểm tra thu hồi và dựng `AuthenticatedPrincipal`. |
| `IssuedAccessToken` | `[R]` Record | **SRP** | Kết quả trả về từ `IAccessTokenIssuer.issue(...)` gồm chuỗi JWT đã ký (`tokenValue`), `jti`, `issuedAt`, `expiresAt`. |
| `IssuedRefreshToken` | `[R]` Record | **SRP** | Kết quả trả về từ `IRefreshTokenGenerator.generate()` gồm chuỗi token thô trả client (`rawToken`, chỉ xuất hiện 1 lần) và thời điểm hết hạn `expiresAt`. |
| `ConfigJwtKeyRingProvider` | `[C]` Class | **SRP + DIP** | Thực thi `IJwtKeyRingProvider` đọc tập khóa HMAC/RSA từ `JwtProperties` (`application.yaml` / env), giải mã sẵn `SecretKey` theo từng `kid` để tra cứu O(1). |
| `JjwtAccessTokenAdapter` | `[C]` Class | **DIP + ISP** | Adapter duy nhất phụ thuộc thư viện `jjwt`: thực thi đồng thời `IAccessTokenIssuer` và `IAccessTokenVerifier`, gắn header `kid` khi ký và tra khóa theo `kid` qua `IJwtKeyRingProvider` khi xác minh, dùng `IClockProvider` để kiểm soát thời gian. |
| `SecureRandomRefreshTokenGenerator` | `[C]` Class | **SRP + DIP** | Thực thi `IRefreshTokenGenerator` dùng `SecureRandom` sinh 32 byte (256-bit entropy) mã hóa Base64URL không padding và tính `expiresAt` từ `JwtProperties` + `IClockProvider`. |

---

## 3. Sơ Đồ Class UML (`classDiagram`) Của Module `security`

```mermaid
classDiagram
    class IAccessTokenIssuer {
        <<interface>>
        +issue(AuthenticatedPrincipal principal) IssuedAccessToken
    }

    class IAccessTokenVerifier {
        <<interface>>
        +verifyAndParse(String rawJwt) AccessTokenClaims
    }

    class IRefreshTokenGenerator {
        <<interface>>
        +generate() IssuedRefreshToken
    }

    class IJwtKeyRingProvider {
        <<interface>>
        +activeKeyId() String
        +activeSigningKey() SecretKey
        +findVerificationKey(String keyId) Optional~SecretKey~
    }

    class JjwtAccessTokenAdapter {
        -JwtProperties properties
        -IJwtKeyRingProvider keyRingProvider
        -IClockProvider clockProvider
        +issue(AuthenticatedPrincipal principal) IssuedAccessToken
        +verifyAndParse(String rawJwt) AccessTokenClaims
    }

    class SecureRandomRefreshTokenGenerator {
        -JwtProperties properties
        -IClockProvider clockProvider
        +generate() IssuedRefreshToken
    }

    class IAccessTokenRevocationStore {
        <<interface>>
        +revokeToken(String jti, Instant expiresAt) void
        +revokeSession(UUID sessionId, Duration ttl) void
        +revokeAllUserTokensIssuedBefore(UUID userId, Instant timestamp, Duration ttl) void
        +isRevoked(AccessTokenClaims claims) boolean
    }

    class RedisAccessTokenRevocationStore {
        -StringRedisTemplate redisTemplate
    }

    class IPermissionLookupPort {
        <<interface>>
        +getPermissionsForRoles(Set~String~ roleCodes) Set~String~
    }

    class CustomPermissionEvaluator {
        -IPermissionLookupPort permissionLookupPort
        +hasPermission(Authentication auth, Object target, Object permission) boolean
    }

    class BearerTokenAuthenticationFilter {
        -IAccessTokenVerifier tokenVerifier
        -IAccessTokenRevocationStore revocationStore
        #doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain) void
    }

    class SecurityFilterChainConfig {
        -List~ISecurityRouteProvider~ routeProviders
        -BearerTokenAuthenticationFilter bearerFilter
        -JsonAuthenticationEntryPoint entryPoint
        -JsonAccessDeniedHandler accessDeniedHandler
        +securityFilterChain(HttpSecurity http) SecurityFilterChain
    }

    class AccessTokenClaims {
        <<record>>
        +String jti
        +UUID userId
        +UUID sessionId
        +String username
        +Set~String~ roles
        +Instant issuedAt
        +Instant expiresAt
    }

    class JwtProperties {
        <<record>>
    }
    class CorsProperties {
        <<record>>
        +List~String~ allowedOrigins
    }
    class JsonAuthenticationEntryPoint
    class JsonAccessDeniedHandler
    class IssuedAccessToken {
        <<record>>
    }
    class IssuedRefreshToken {
        <<record>>
    }

    class ConfigJwtKeyRingProvider {
        -JwtProperties properties
    }

    class SpringSecurityCurrentUserProvider {
        +requireCurrentUser() AuthenticatedPrincipal
        +findCurrentUser() Optional~AuthenticatedPrincipal~
    }

    class ICurrentUserProvider {
        <<interface>>
    }

    class ISecurityRouteProvider {
        <<interface>>
    }

    JjwtAccessTokenAdapter ..|> IAccessTokenIssuer : implements
    JjwtAccessTokenAdapter ..|> IAccessTokenVerifier : implements
    JjwtAccessTokenAdapter --> IJwtKeyRingProvider : injects
    JjwtAccessTokenAdapter --> JwtProperties : injects
    IAccessTokenIssuer ..> IssuedAccessToken : returns
    ConfigJwtKeyRingProvider ..|> IJwtKeyRingProvider : implements
    ConfigJwtKeyRingProvider --> JwtProperties : injects
    SecureRandomRefreshTokenGenerator ..|> IRefreshTokenGenerator : implements
    SecureRandomRefreshTokenGenerator --> JwtProperties : injects
    IRefreshTokenGenerator ..> IssuedRefreshToken : returns
    RedisAccessTokenRevocationStore ..|> IAccessTokenRevocationStore : implements
    SpringSecurityCurrentUserProvider ..|> ICurrentUserProvider : implements (common)
    CustomPermissionEvaluator --> IPermissionLookupPort : injects
    BearerTokenAuthenticationFilter --> IAccessTokenVerifier : injects
    BearerTokenAuthenticationFilter --> IAccessTokenRevocationStore : injects
    BearerTokenAuthenticationFilter ..> AccessTokenClaims : parses
    SecurityFilterChainConfig --> BearerTokenAuthenticationFilter : injects
    SecurityFilterChainConfig --> JsonAuthenticationEntryPoint : injects
    SecurityFilterChainConfig --> JsonAccessDeniedHandler : injects
    SecurityFilterChainConfig --> CorsProperties : injects
    SecurityFilterChainConfig o-- ISecurityRouteProvider : injects List (common)
```

---

## 4. Thiết Kế Redis Schema Của Module `security` (Thu Hồi JWT Stateless 3 Tầng)

> [!TIP]
> Điểm yếu kinh điển của Stateless JWT là khi người dùng bấm *"Đăng xuất thiết bị khác"* hoặc *"Đổi mật khẩu"*, Access Token trên máy bị đá vẫn sống thêm 15 phút. Thiết kế **3 tầng khóa Redis** dưới đây triệt tiêu hoàn toàn lỗ hổng đó chỉ với **1 lệnh `MGET` duy nhất (< 1ms)** trên mỗi request.

| Key Pattern | Kiểu Redis | Giá trị | TTL | Kịch bản kích hoạt |
|---|---|---|---|---|
| `sec:revoked:jti:{jti}` | `STRING` | `"1"` | `expiresAt - now()` (≤ 15 phút) | Người dùng bấm Logout trên thiết bị hiện tại. |
| `sec:revoked:session:{sessionId}` | `STRING` | `"1"` | Bằng `accessTokenExpiration` (15 phút) | Người dùng vào *"Where you're logged in"* đá 1 thiết bị khác từ xa (không cần biết `jti` của máy kia). |
| `sec:revoked:user-before:{userId}` | `STRING` | `epochMillis` | Bằng `accessTokenExpiration` (15 phút) | Đổi mật khẩu, Logout tất cả thiết bị, tạm khóa tài khoản hoặc Admin ban user: mọi JWT có `issuedAt < timestamp` lập tức bị từ chối. |
| `sec:role-perms:{roleCode}` | `SET` | Các mã quyền (`USER_SUSPEND`, `POST_REMOVE`...) | 1 giờ | Cache danh sách quyền của từng Role để `@PreAuthorize` không chạm PostgreSQL. |

---

## 5. Sơ Đồ Tuần Tự (`sequenceDiagram`) Xác Thực Mỗi Request Qua Filter Chain

```mermaid
sequenceDiagram
    participant Client
    participant Filter as BearerTokenAuthenticationFilter
    participant Verifier as IAccessTokenVerifier
    participant RevStore as IAccessTokenRevocationStore (Redis)
    participant SecCtx as SecurityContextHolder
    participant EntryPoint as JsonAuthenticationEntryPoint
    participant Controller

    Client->>Filter: HTTP Request + Authorization: Bearer <jwt>
    Filter->>Verifier: verifyAndParse(jwt)
    alt Chữ ký sai hoặc hết hạn exp
        Verifier-->>Filter: throw JwtVerificationException
        Filter->>EntryPoint: commence(401 COMMON_UNAUTHORIZED)
        EntryPoint-->>Client: JSON ApiResponse Error 401
    else Chữ ký & hạn hợp lệ
        Verifier-->>Filter: AccessTokenClaims (jti, userId, sessionId, issuedAt, roles)
        Filter->>RevStore: isRevoked(claims) via single Redis MGET (jti, sessionId, user-before)
        alt Token hoặc Session đã bị thu hồi
            RevStore-->>Filter: true
            Filter->>EntryPoint: commence(401 AUTH_TOKEN_REVOKED)
            EntryPoint-->>Client: JSON ApiResponse Error 401
        else Còn hiệu lực
            RevStore-->>Filter: false
            Filter->>SecCtx: setAuthentication(AuthenticatedPrincipal)
            Filter->>Controller: chain.doFilter(request, response)
            Controller-->>Client: JSON ApiResponse 200 OK
        end
    end
```

---

## 6. Cấu Trúc API Của Module `security`

Module `security` là **hạ tầng thuần túy (Infrastructure Module)** nên **không mở REST Controller riêng**. Toàn bộ giao diện lập trình của nó phục vụ nội bộ qua các Java Port (`IAccessTokenIssuer`, `IRefreshTokenGenerator`, `IAccessTokenRevocationStore`, `@PreAuthorize`).
