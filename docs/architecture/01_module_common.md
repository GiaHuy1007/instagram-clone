# 01. Module `common` — Shared Kernel Chuẩn SOLID

> [!IMPORTANT]
> Module `common` là **Shared Kernel** nằm ở đáy đồ thị phụ thuộc: **tuyệt đối không phụ thuộc bất kỳ module nghiệp vụ nào** (`user`, `auth`, `post`...). Mọi thành phần tại đây đóng vai trò khung xương kỹ thuật dùng chung cho toàn dự án.

---

## 1. Cây Thư Mục Riêng Của Module `common`

```text
cntt.dev.backend.common/
├── clock/
│   ├── [I] IClockProvider.java
│   └── [C] SystemUtcClockProvider.java
├── config/
│   ├── [C] JacksonConfig.java
│   ├── [C] JpaAuditingConfig.java
│   ├── [C] KafkaConfig.java
│   ├── [C] MongoConfig.java
│   ├── [C] RedisConfig.java
│   └── [C] WebSocketStompConfig.java
├── crypto/
│   ├── [I] IPasswordHasher.java
│   ├── [I] IPasswordVerifier.java
│   ├── [I] ISecretCipher.java
│   ├── [I] ITokenDigester.java
│   ├── [C] CryptoConfig.java
│   ├── [C] DelegatingPasswordCryptoAdapter.java
│   ├── [C] AesGcmSecretCipher.java
│   └── [C] Sha256TokenDigester.java
├── domain/
│   ├── [A] BaseEntity.java
│   ├── [A] AuditableEntity.java
│   └── [A] SoftDeletableEntity.java
├── event/
│   ├── [I] IDomainEvent.java
│   ├── [A] BaseDomainEvent.java
│   ├── [I] IDomainEventPublisher.java
│   ├── [E] OutboxStatus.java
│   ├── [C] OutboxEventEntity.java
│   ├── [I] OutboxEventRepository.java
│   ├── [C] TransactionalOutboxPublisher.java
│   └── [C] OutboxRelayScheduler.java
├── exception/
│   ├── [I] IErrorCode.java
│   ├── [A] BaseDomainException.java
│   ├── [E] CommonErrorCode.java
│   ├── [C] CommonException.java
│   └── [C] GlobalExceptionHandler.java
├── pagination/
│   ├── [I] ICursorCodec.java
│   ├── [C] Base64JsonCursorCodec.java
│   ├── [R] CursorPageQuery.java
│   ├── [R] CursorPageResult.java
│   ├── [R] OffsetPageQuery.java
│   └── [R] OffsetPageResult.java
├── ratelimit/
│   ├── [@] RateLimited.java
│   ├── [E] RateLimitKeyStrategy.java
│   ├── [R] RateLimitDecision.java
│   ├── [I] IRateLimiter.java
│   ├── [C] RedisSlidingWindowRateLimiter.java
│   └── [C] RateLimitAspect.java
├── response/
│   ├── [R] ApiResponse.java
│   └── [R] ValidationErrorDetail.java
├── security/
│   ├── [I] ISecurityRouteProvider.java
│   ├── [I] ICurrentUserProvider.java
│   ├── [R] AuthenticatedPrincipal.java
│   └── [R] EndpointRule.java
└── web/
    ├── [I] IClientContextResolver.java
    ├── [R] ClientContext.java
    ├── [C] ServletClientContextResolver.java
    └── [C] CorrelationTraceFilter.java
```

---

## 2. Phân Tích Vai Trò SOLID & Giải Thích Toàn Bộ 54 Class/Interface Trong `common`

### 2.1. Tổng Quan Thiết Kế SOLID Của Shared Kernel

- **SRP**: Mỗi sub-package chịu trách nhiệm đúng 1 hạ tầng cắt ngang (`clock`, `crypto`, `event`, `exception`, `pagination`, `ratelimit`, `response`, `security`, `web`, `config`, `domain`).
- **OCP**: `IErrorCode` + `BaseDomainException`, `IDomainEvent`, `ISecurityRouteProvider`, `@RateLimited` cho phép 10 module nghiệp vụ mở rộng mã lỗi, sự kiện, route bảo mật và giới hạn tốc độ mà **không sửa một dòng nào trong `common`**.
- **LSP**: Chuỗi kế thừa thực thể `BaseEntity` → `AuditableEntity` → `SoftDeletableEntity` phân tầng theo vòng đời dữ liệu, không ép bảng bất biến mang cột thừa.
- **ISP**: Tách nhỏ hợp đồng mật mã (`IPasswordHasher` vs `IPasswordVerifier`), tách phân trang Cursor vs Offset, tách đọc Principal (`ICurrentUserProvider`) khỏi đăng ký route (`ISecurityRouteProvider`).
- **DIP**: Toàn bộ nghiệp vụ phụ thuộc interface (`IClockProvider`, `IDomainEventPublisher`, `ISecretCipher`, `ITokenDigester`, `ICursorCodec`, `IRateLimiter`, `IClientContextResolver`) để dễ test và thay thế công nghệ hạ tầng.

### 2.2. Giải Thích Chi Tiết Từng Package & File (54/54)

#### `common.clock` (2 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `IClockProvider` | `[I]` Interface | **DIP** | Hợp đồng cung cấp thời gian UTC hiện tại (`now()`), cấm gọi thẳng `Instant.now()` trong domain để unit test kiểm soát chính xác cooldown 14 ngày đổi username, TTL OTP 5 phút, Story 24h. |
| `SystemUtcClockProvider` | `[C]` Class | **DIP + SRP** | Implementation mặc định trả về `Instant.now(Clock.systemUTC())` ở môi trường runtime production. |

#### `common.config` (6 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `JacksonConfig` | `[C]` Class | **SRP** | Cấu hình `ObjectMapper` / `JsonMapper` toàn cục (Jackson 3 trên Spring Boot 4): định dạng ISO-8601 UTC cho `Instant`, tắt ghi timestamp số, chuẩn hóa serialization cho API & Outbox. |
| `JpaAuditingConfig` | `[C]` Class | **SRP + DIP** | Kích hoạt `@EnableJpaAuditing` gắn `DateTimeProvider` dùng `IClockProvider` để tự động điền `created_at`, `updated_at` đồng nhất UTC cho các entity kế thừa `BaseEntity`. |
| `KafkaConfig` | `[C]` Class | **SRP** | Cấu hình Kafka Producer (bật `enable.idempotence=true`, `acks=all`), Consumer Factory (manual ack), `DefaultErrorHandler` kèm Dead-Letter Topic (DLT) cho toàn hệ thống. |
| `MongoConfig` | `[C]` Class | **SRP** | Cấu hình MongoDB auditing, custom converter cho `UUID`/`Instant` và cấu trúc collection cho các module NoSQL (`chat`, `notification`). |
| `RedisConfig` | `[C]` Class | **SRP** | Cấu hình `RedisTemplate` / `StringRedisTemplate` và serializer JSON/UTF-8 tối ưu cho cache, rate limit, session revocation và feed timeline. |
| `WebSocketStompConfig` | `[C]` Class | **SRP** | Cấu hình STOMP over WebSocket (endpoint `/ws`, prefix `/app`, broker `/topic` & `/queue`, tích hợp channel interceptor xác thực JWT) dùng chung cho `chat` và `notification`. |

#### `common.crypto` (8 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `IPasswordHasher` | `[I]` Interface | **ISP + DIP** | Chỉ cung cấp thao tác băm mật khẩu mới (`hash(rawPassword)`); chỉ các luồng tạo/đổi/reset mật khẩu (module `user`) mới được inject. |
| `IPasswordVerifier` | `[I]` Interface | **ISP + DIP** | Chỉ kiểm tra khớp mật khẩu (`verify`) và kiểm tra có cần nâng cấp thuật toán băm (`needsUpgrade`); module `auth` chỉ nhận interface này mà không có quyền tạo hash mới. |
| `ISecretCipher` | `[I]` Interface | **DIP + SRP** | Hợp đồng mã hóa/giải mã đối xứng cho dữ liệu bí mật cần đọc lại (như `totp_secret` 2FA hoặc OAuth provider token). |
| `ITokenDigester` | `[I]` Interface | **DIP + SRP** | Hợp đồng băm một chiều tất định (`sha256Hex`) cho Refresh Token, OTP, Reset Token trước khi lưu DB/Redis nhằm tránh lộ token gốc nếu rò rỉ database. |
| `CryptoConfig` | `[C]` Class | **SRP** | Khai báo bean `PasswordEncoder` (`DelegatingPasswordEncoder` mặc định Argon2id/BCrypt) và nạp khóa AES từ cấu hình ứng dụng. |
| `DelegatingPasswordCryptoAdapter` | `[C]` Class | **DIP + ISP** | Adapter bọc Spring `PasswordEncoder`, thực thi đồng thời `IPasswordHasher` và `IPasswordVerifier` để tách các module nghiệp vụ khỏi thư viện Spring Security Crypto. |
| `AesGcmSecretCipher` | `[C]` Class | **SRP + DIP** | Thực thi `ISecretCipher` bằng thuật toán **AES-256-GCM** với IV ngẫu nhiên 12-byte, tag xác thực 128-bit và tiền tố phiên bản khóa (`v1:`) chống giả mạo ciphertext. |
| `Sha256TokenDigester` | `[C]` Class | **SRP + DIP** | Thực thi `ITokenDigester` dùng SHA-256 xuất chuỗi hex 64 ký tự và hỗ trợ so sánh constant-time tránh timing attack. |

#### `common.domain` (3 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `BaseEntity` | `[A]` Abstract | **LSP + DRY** | `@MappedSuperclass` gốc chứa khóa chính `UUID id` (UUIDv7 sinh tăng dần theo thời gian) và `Instant createdAt`; dùng cho các bảng append-only/bất biến (như `username_history`, `auth_login_audit`). |
| `AuditableEntity` | `[A]` Abstract | **LSP + DRY** | Kế thừa `BaseEntity`, bổ sung `Instant updatedAt` và `@Version long version` (Optimistic Locking) chống ghi đè đồng thời cho các entity có thể chỉnh sửa. |
| `SoftDeletableEntity` | `[A]` Abstract | **LSP + DRY** | Kế thừa `AuditableEntity`, bổ sung `Instant deletedAt` cùng hành vi domain `isDeleted()`, `markDeleted(when)`, `restore()` cho các entity hỗ trợ xóa mềm/thùng rác (Post, Comment, User). |

#### `common.event` (8 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `IDomainEvent` | `[I]` Interface | **OCP + DIP** | Contract chuẩn cho mọi sự kiện domain (`eventId`, `aggregateType`, `aggregateId`, `eventType`, `topic`, `occurredAt`) giúp lớp phát sự kiện xử lý đồng nhất mọi module. |
| `BaseDomainEvent` | `[A]` Abstract | **LSP + DRY** | Lớp nền khởi tạo sẵn `eventId` (UUIDv7) và `occurredAt` để các event cụ thể của từng module kế thừa mà không lặp boilerplate. |
| `IDomainEventPublisher` | `[I]` Interface | **DIP** | Cổng phát sự kiện để service nghiệp vụ gọi `publish(event)` mà không phụ thuộc vào cơ chế bên dưới (Outbox DB, Kafka trực tiếp hay In-Memory Test Bus). |
| `OutboxStatus` | `[E]` Enum | **SRP** | Trạng thái vòng đời của bản ghi outbox: `PENDING` (chờ đẩy), `PUBLISHED` (đã gửi Kafka thành công), `FAILED` (quá số lần retry, cần xử lý thủ công). |
| `OutboxEventEntity` | `[C]` Class | **SRP** | Entity JPA ánh xạ bảng `outbox_events` (lưu `aggregateType`, `aggregateId`, `topic`, `payload` JSONB, `status`, `retryCount`, `nextRetryAt`, `publishedAt`). |
| `OutboxEventRepository` | `[I]` Interface | **DIP** | Spring Data JPA repository truy vấn bảng `outbox_events`, nổi bật với câu lệnh native `FOR UPDATE SKIP LOCKED` (`claimPendingBatch`) tránh xung đột khi chạy nhiều instance. |
| `TransactionalOutboxPublisher` | `[C]` Class | **SRP + DIP** | Thực thi `IDomainEventPublisher` với `@Transactional(MANDATORY)`: tuần tự hóa event sang JSON và ghi vào `outbox_events` trong **cùng transaction DB** với nghiệp vụ, đảm bảo tính nguyên tử DB + Kafka. |
| `OutboxRelayScheduler` | `[C]` Class | **SRP** | Job định kỳ quét các bản ghi `PENDING` đến hạn, đẩy message lên Kafka theo `topic` và `aggregateId` (partition key), đồng thời cập nhật `PUBLISHED` hoặc exponential backoff khi lỗi. |

#### `common.exception` (5 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `IErrorCode` | `[I]` Interface | **OCP + DIP** | Contract chuẩn hóa mã lỗi máy đọc được (`getCode()`), `HttpStatus` tương ứng và thông điệp mặc định; mỗi module tự khai báo enum riêng implement interface này. |
| `BaseDomainException` | `[A]` Abstract | **OCP + LSP** | Exception gốc cho mọi lỗi nghiệp vụ trong toàn hệ thống, mang `IErrorCode` và `Map<String, Object> metadata` để `GlobalExceptionHandler` xử lý thống nhất. |
| `CommonErrorCode` | `[E]` Enum | **OCP** | Tập mã lỗi hạ tầng dùng chung (`INTERNAL_ERROR`, `VALIDATION_ERROR`, `UNAUTHORIZED`, `ACCESS_DENIED`, `RATE_LIMITED`, `DATA_CONFLICT`, `INVALID_CURSOR`). |
| `CommonException` | `[C]` Class | **LSP** | Exception cụ thể kế thừa `BaseDomainException` cho các lỗi tầng hạ tầng/dùng chung trong `common` (ví dụ cursor sai định dạng, vượt rate limit). |
| `GlobalExceptionHandler` | `[C]` Class | **SRP + OCP** | `@RestControllerAdvice` bắt toàn bộ `BaseDomainException`, lỗi Bean Validation (`MethodArgumentNotValidException` / `BindException`), lỗi `OptimisticLockingFailureException` và lỗi không mong muốn, chuẩn hóa trả về `ApiResponse`. |

#### `common.pagination` (6 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `ICursorCodec` | `[I]` Interface | **SRP + DIP** | Hợp đồng mã hóa/giải mã payload con trỏ (keyset `(createdAt, id)` hoặc `(score, id)`) thành chuỗi opaque an toàn gửi cho client. |
| `Base64JsonCursorCodec` | `[C]` Class | **SRP + DIP** | Thực thi `ICursorCodec`: chuyển payload sang JSON rồi mã hóa Base64URL không padding; khi giải mã lỗi lập tức ném `CommonException(INVALID_CURSOR)`. |
| `CursorPageQuery` | `[R]` Record | **SRP** | Input chuẩn cho mọi API cuộn vô hạn (`cursor`, `limit` có chuẩn hóa min/max chống client yêu cầu `limit=10000`). |
| `CursorPageResult` | `[R]` Record | **SRP** | Output chuẩn phân trang Keyset/Cursor (`items`, `nextCursor`, `hasNext`) dùng cho Feed, Reels, Comments, Followers, Chat để không bị trùng/trượt item khi có dữ liệu mới chèn lên đầu. |
| `OffsetPageQuery` | `[R]` Record | **SRP** | Input phân trang theo số trang (`page`, `size`, `sort`) chỉ dùng cho trang quản trị Admin / báo cáo cần nhảy tới trang N. |
| `OffsetPageResult` | `[R]` Record | **SRP** | Output phân trang Offset (`items`, `page`, `size`, `totalElements`, `totalPages`) đi kèm `OffsetPageQuery`. |

#### `common.ratelimit` (6 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `RateLimited` | `[@]` Annotation | **OCP** | Annotation gắn trực tiếp lên method Controller/Service khai báo tên bucket, số request tối đa, cửa sổ thời gian và chiến lược khóa (`RateLimitKeyStrategy`). |
| `RateLimitKeyStrategy` | `[E]` Enum | **SRP** | Chiến lược xác định chủ thể bị giới hạn tốc độ: theo `IP`, theo `USER_ID`, hoặc kết hợp `IP_AND_TARGET` (chống brute-force đăng nhập / spam OTP vào 1 tài khoản). |
| `RateLimitDecision` | `[R]` Record | **SRP** | Kết quả kiểm tra hạn mức (`allowed`, `remaining`, `retryAfterSeconds`) trả về từ `IRateLimiter` để gắn header `Retry-After` khi trả `429`. |
| `IRateLimiter` | `[I]` Interface | **OCP + DIP** | Hợp đồng thuật toán giới hạn tốc độ (`tryAcquire(key, maxRequests, window)`), giúp dễ đổi giữa Redis Sliding Window, Token Bucket hoặc In-Memory mock trong test. |
| `RedisSlidingWindowRateLimiter` | `[C]` Class | **SRP + DIP** | Thực thi `IRateLimiter` bằng Redis Sorted Set (`ZSET`) + Lua script chạy nguyên tử để tránh race condition và tránh lỗi burst ở ranh giới cửa sổ cố định. |
| `RateLimitAspect` | `[C]` Class | **SRP + OCP** | Spring AOP Aspect chặn các method gắn `@RateLimited`, dựng subject key qua `IClientContextResolver` / `ICurrentUserProvider`, gọi `IRateLimiter` và ném `429 RATE_LIMITED` nếu vượt ngưỡng. |

#### `common.response` (2 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `ApiResponse` | `[R]` Record | **SRP** | Vỏ bọc JSON thống nhất cho mọi HTTP response thành công và lỗi (`success`, `code`, `message`, `data`, `errors`, `traceId`, `timestamp`). |
| `ValidationErrorDetail` | `[R]` Record | **SRP** | Mô tả chi tiết từng trường đầu vào vi phạm Bean Validation (`field`, `message`) đính trong danh sách `errors` của `ApiResponse`. |

#### `common.security` (4 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `ISecurityRouteProvider` | `[I]` Interface | **OCP + DIP** | Contract để mỗi module nghiệp vụ tự khai báo danh sách endpoint công khai (`publicEndpoints`) và endpoint giới hạn theo role (`roleProtectedEndpoints`) cho `security` tự động nạp. |
| `ICurrentUserProvider` | `[I]` Interface | **ISP + DIP** | Contract đọc người dùng hiện tại đang đăng nhập (`requireCurrentUser()`, `findCurrentUser()`) giúp tầng nghiệp vụ không phụ thuộc trực tiếp vào `SecurityContextHolder`. |
| `AuthenticatedPrincipal` | `[R]` Record | **SRP** | Đối tượng định danh bất biến chứa `userId`, `sessionId`, `username`, `roles` được trích từ JWT và lưu trong SecurityContext của mỗi request. |
| `EndpointRule` | `[R]` Record | **SRP** | Mô tả một quy tắc tuyến đường bảo mật (`httpMethod`, `pattern`, `requiredRoles`) trả về bởi `ISecurityRouteProvider`. |

#### `common.web` (4 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `IClientContextResolver` | `[I]` Interface | **DIP** | Hợp đồng trích xuất ngữ cảnh thiết bị và địa chỉ IP thực của client từ request (tính đến reverse proxy / load balancer). |
| `ClientContext` | `[R]` Record | **SRP** | Value object bất biến chứa `ipAddress`, `userAgent`, `deviceName`, `countryCode` phục vụ ghi nhận phiên đăng nhập (`auth`), rate limit và audit log. |
| `ServletClientContextResolver` | `[C]` Class | **SRP + DIP** | Thực thi `IClientContextResolver` cho Spring MVC Servlet: đọc `X-Forwarded-For` hợp lệ (tránh giả mạo header khi không đứng sau trusted proxy) và phân tích `User-Agent`. |
| `CorrelationTraceFilter` | `[C]` Class | **SRP** | `OncePerRequestFilter` chạy đầu tiên trong chuỗi filter: đọc hoặc sinh `X-Trace-Id`, đẩy vào SLF4J MDC để xuyên suốt log + gắn lại vào HTTP response header và `ApiResponse.traceId`. |

---

## 3. Sơ Đồ Class UML (`classDiagram`) Của Module `common`

### 3.1. Nhóm Domain Base, Exception & Transactional Outbox

```mermaid
classDiagram
    class BaseEntity {
        <<abstract>>
        #UUID id
        #Instant createdAt
        +getId() UUID
        +getCreatedAt() Instant
    }

    class AuditableEntity {
        <<abstract>>
        #Instant updatedAt
        #long version
        +getUpdatedAt() Instant
        +getVersion() long
    }

    class SoftDeletableEntity {
        <<abstract>>
        #Instant deletedAt
        +isDeleted() boolean
        +markDeleted(Instant when) void
        +restore() void
    }

    class IErrorCode {
        <<interface>>
        +getCode() String
        +getHttpStatus() HttpStatus
        +getDefaultMessage() String
    }

    class BaseDomainException {
        <<abstract>>
        -IErrorCode errorCode
        -Map metadata
        +getErrorCode() IErrorCode
        +getHttpStatus() HttpStatus
    }

    class CommonErrorCode {
        <<enumeration>>
        INTERNAL_ERROR
        VALIDATION_ERROR
        UNAUTHORIZED
        ACCESS_DENIED
        RATE_LIMITED
        DATA_CONFLICT
    }

    class GlobalExceptionHandler {
        +handleDomainException(BaseDomainException ex) ResponseEntity
        +handleValidation(BindException ex) ResponseEntity
        +handleOptimisticLock(OptimisticLockingFailureException ex) ResponseEntity
    }

    class IDomainEvent {
        <<interface>>
        +eventId() UUID
        +aggregateType() String
        +aggregateId() String
        +topic() String
        +occurredAt() Instant
    }

    class BaseDomainEvent {
        <<abstract>>
        -UUID eventId
        -Instant occurredAt
    }

    class IDomainEventPublisher {
        <<interface>>
        +publish(IDomainEvent event) void
    }

    class TransactionalOutboxPublisher {
        -OutboxEventRepository outboxRepository
        +publish(IDomainEvent event) void
    }

    class OutboxRelayScheduler {
        -OutboxEventRepository outboxRepository
        -KafkaOperations kafkaOperations
        +relayPendingEvents() void
    }

    class CommonException {
        +CommonException(CommonErrorCode code)
    }

    class OutboxStatus {
        <<enumeration>>
        PENDING
        PUBLISHED
        FAILED
    }

    class OutboxEventEntity {
        -UUID id
        -String topic
        -OutboxStatus status
    }

    class OutboxEventRepository {
        <<interface>>
        +claimPendingBatch(int limit) List~OutboxEventEntity~
    }

    AuditableEntity --|> BaseEntity : extends
    SoftDeletableEntity --|> AuditableEntity : extends
    CommonErrorCode ..|> IErrorCode : implements
    CommonException --|> BaseDomainException : extends
    BaseDomainException --> IErrorCode : holds
    GlobalExceptionHandler ..> BaseDomainException : handles
    BaseDomainEvent ..|> IDomainEvent : implements
    TransactionalOutboxPublisher ..|> IDomainEventPublisher : implements
    TransactionalOutboxPublisher --> OutboxEventRepository : injects
    TransactionalOutboxPublisher ..> IDomainEvent : serializes
    OutboxRelayScheduler --> OutboxEventRepository : injects
    OutboxEventRepository ..> OutboxEventEntity : persists
    OutboxEventEntity --> OutboxStatus : uses
```

### 3.2. Nhóm Crypto, Rate Limit, Pagination & Security Contracts

```mermaid
classDiagram
    class IPasswordHasher {
        <<interface>>
        +hash(String rawPassword) String
    }

    class IPasswordVerifier {
        <<interface>>
        +verify(String rawPassword, String passwordHash) boolean
        +needsUpgrade(String passwordHash) boolean
    }

    class DelegatingPasswordCryptoAdapter {
        -PasswordEncoder passwordEncoder
    }

    class ISecretCipher {
        <<interface>>
        +encrypt(String plaintext) String
        +decrypt(String ciphertext) String
    }

    class ITokenDigester {
        <<interface>>
        +sha256Hex(String rawToken) String
    }

    class IRateLimiter {
        <<interface>>
        +tryAcquire(String key, int maxRequests, Duration window) RateLimitDecision
    }

    class RedisSlidingWindowRateLimiter {
        -StringRedisTemplate redisTemplate
    }

    class ICursorCodec {
        <<interface>>
        +encode(Object cursorPayload) String
        +decode(String token, Class targetType) Object
    }

    class ISecurityRouteProvider {
        <<interface>>
        +publicEndpoints() List~EndpointRule~
        +roleProtectedEndpoints() List~EndpointRule~
    }

    class ICurrentUserProvider {
        <<interface>>
        +requireCurrentUser() AuthenticatedPrincipal
        +findCurrentUser() Optional~AuthenticatedPrincipal~
    }

    class AuthenticatedPrincipal {
        <<record>>
        +UUID userId
        +UUID sessionId
        +String username
        +Set~String~ roles
    }

    class CryptoConfig
    class RateLimited {
        <<annotation>>
    }
    class RateLimitKeyStrategy {
        <<enumeration>>
        IP
        USER_ID
        IP_AND_TARGET
    }
    class RateLimitDecision {
        <<record>>
        +boolean allowed
        +long retryAfterSeconds
    }
    class RateLimitAspect {
        -IRateLimiter rateLimiter
    }

    CryptoConfig ..> DelegatingPasswordCryptoAdapter : configures bean
    DelegatingPasswordCryptoAdapter ..|> IPasswordHasher : implements
    DelegatingPasswordCryptoAdapter ..|> IPasswordVerifier : implements
    AesGcmSecretCipher ..|> ISecretCipher : implements
    Sha256TokenDigester ..|> ITokenDigester : implements
    RedisSlidingWindowRateLimiter ..|> IRateLimiter : implements
    IRateLimiter ..> RateLimitDecision : returns
    RateLimitAspect --> IRateLimiter : injects
    RateLimitAspect ..> RateLimited : intercepts
    RateLimited --> RateLimitKeyStrategy : uses
    Base64JsonCursorCodec ..|> ICursorCodec : implements
    ICurrentUserProvider ..> AuthenticatedPrincipal : returns
    ISecurityRouteProvider ..> EndpointRule : returns
```

### 3.3. Nhóm Web Context, Pagination, Response, Clock & Infrastructure Config

```mermaid
classDiagram
    class IClockProvider {
        <<interface>>
        +now() Instant
    }
    class SystemUtcClockProvider

    class IClientContextResolver {
        <<interface>>
        +resolve(HttpServletRequest req) ClientContext
    }
    class ServletClientContextResolver
    class ClientContext {
        <<record>>
        +String ipAddress
        +String userAgent
    }
    class CorrelationTraceFilter

    class ApiResponse~T~ {
        <<record>>
        +boolean success
        +String code
        +String message
        +T data
        +List~ValidationErrorDetail~ errors
    }
    class ValidationErrorDetail {
        <<record>>
        +String field
        +String message
    }
    class CursorPageQuery {
        <<record>>
        +String cursor
        +int limit
    }
    class CursorPageResult~T~ {
        <<record>>
        +List~T~ items
        +String nextCursor
        +boolean hasNext
    }
    class OffsetPageQuery {
        <<record>>
        +int page
        +int size
    }
    class OffsetPageResult~T~ {
        <<record>>
        +List~T~ items
        +long totalElements
    }

    class JacksonConfig
    class JpaAuditingConfig
    class KafkaConfig
    class MongoConfig
    class RedisConfig
    class WebSocketStompConfig

    SystemUtcClockProvider ..|> IClockProvider : implements
    ServletClientContextResolver ..|> IClientContextResolver : implements
    ServletClientContextResolver ..> ClientContext : builds
    ApiResponse --> ValidationErrorDetail : contains
    CursorPageResult ..> CursorPageQuery : responds to
    OffsetPageResult ..> OffsetPageQuery : responds to
    JpaAuditingConfig ..> IClockProvider : uses
    CorrelationTraceFilter ..> ApiResponse : attaches traceId
    JacksonConfig ..> ApiResponse : configures JSON
    KafkaConfig ..> OutboxRelayScheduler : configures Kafka
    RedisConfig ..> RedisSlidingWindowRateLimiter : configures Redis
    MongoConfig ..> JpaAuditingConfig : complements NoSQL
    WebSocketStompConfig ..> CorrelationTraceFilter : shares STOMP pipeline
```

---

## 4. Database Schema (`V1__common_outbox_init.sql`) & Redis Keys Của `common`

### 4.1. PostgreSQL ERD — Bảng `outbox_events` (Đảm bảo Atomic DB + Kafka)

```mermaid
erDiagram
    OUTBOX_EVENTS {
        uuid id PK "UUIDv7"
        varchar aggregate_type "len 60: USER, AUTH, POST, SOCIAL, CHAT"
        varchar aggregate_id "len 64, Kafka message key"
        varchar event_type "len 100"
        varchar topic "len 120"
        jsonb payload "not null"
        varchar status "PENDING, PUBLISHED, FAILED"
        int retry_count "not null, default 0"
        timestamptz next_retry_at "nullable"
        timestamptz created_at "not null"
        timestamptz published_at "nullable"
    }
```

- **Index thực thi**:
  - `idx_outbox_events_relay` trên `(status, next_retry_at, created_at) WHERE status = 'PENDING'` — giúp `OutboxRelayScheduler` dùng `SELECT ... FOR UPDATE SKIP LOCKED` đẩy sự kiện lên Kafka không nghẽn cổ chai khi chạy nhiều instance.

### 4.2. Redis Keys Của `common.ratelimit`

| Key Pattern | Kiểu Redis | Cấu trúc | TTL | Giải thuật |
|---|---|---|---|---|
| `ratelimit:{bucketName}:{subjectKey}` | `ZSET` (Sorted Set) | `score = epochMillis`, `member = requestUUID` | Bằng độ rộng `window` | Lua script Sliding Window nguyên tử: xóa phần tử quá hạn, đếm `ZCARD`, nếu vượt ngưỡng trả `retryAfterSeconds` kèm HTTP `429 Too Many Requests`. |

---

## 5. Chuẩn Format Giao Tiếp Chung (Envelope & Cursor Pagination)

Module `common` không mở endpoint nghiệp vụ riêng mà định nghĩa **chuẩn đầu ra bắt buộc** cho toàn bộ 10 module còn lại:

- **Thành công đơn lẻ**: `ApiResponse<T>` gồm `success: true`, `code: "SUCCESS"`, `message`, `data: T`, `traceId`, `timestamp`.
- **Phân trang con trỏ chuẩn Instagram (`CursorPageResult<T>`)**: gồm `items: List<T>`, `nextCursor: String | null`, `hasNext: boolean` (dùng cho Feed, Reels, Comments, Followers, Chat messages để không bị trượt dòng khi có bài đăng mới chèn lên đầu).
- **Lỗi chuẩn hóa**: `success: false`, `code` (`USER_USERNAME_TAKEN`, `COMMON_RATE_LIMITED`...), `message`, `errors: List<ValidationErrorDetail>`, `traceId`, `timestamp`.
