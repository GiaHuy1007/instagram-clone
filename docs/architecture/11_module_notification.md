# 11. Module `notification` — Gom Nhóm Thông Báo (Aggregation), Xóa Thông Báo Ma & Đẩy Đa Kênh

> [!IMPORTANT]
> Module `notification` là **Event Consumer trung tâm** lắng nghe sự kiện Kafka từ `auth`, `social`, `post`, `story`, `chat` và giải quyết triệt để 4 bài toán thực tế: **Chống bão thông báo bằng Aggregation** (*"A, B và 12.340 người khác đã thích bài viết của bạn"*), **Xóa thông báo "ma" khi người dùng hoàn tác (Unlike/Unfollow)**, **Khử trùng lặp sự kiện Kafka (At-Least-Once Idempotency)**, và **Đẩy đa kênh tôn trọng Cài đặt thông báo + Quiet Mode**.

---

## 1. Cây Thư Mục Riêng Của Module `notification`

```text
cntt.dev.backend.notification/
└── internal/                                               # MODULE TIÊU THỤ SỰ KIỆN (KHÔNG CẦN api/)
    ├── aggregator/
    │   ├── [I] INotificationAggregationStrategy.java
    │   ├── [R] NotificationGroupDecision.java
    │   ├── [C] GroupedEngagementAggregationStrategy.java   # POST_LIKED, COMMENT_LIKED, FOLLOWED, STORY_LIKED
    │   └── [C] SingleEventNotificationStrategy.java        # COMMENT, MENTION, FOLLOW_REQUEST, COLLAB, SECURITY
    ├── channel/
    │   ├── [I] INotificationDeliveryChannel.java
    │   ├── [C] WebSocketRealtimeNotificationChannel.java   # Đẩy badge & toast qua WS / Redis PubSub
    │   ├── [C] PushNotificationChannelStub.java            # Điểm cắm FCM / APNs (OCP cho V2)
    │   └── [C] SecurityAlertEmailChannel.java              # Gửi email khi phát hiện đăng nhập lạ / trộm token
    ├── config/
    │   └── [C] NotificationSecurityRouteProvider.java
    ├── controller/
    │   ├── [C] NotificationInboxController.java
    │   └── [C] NotificationPreferenceController.java
    ├── document/                                           # MONGODB 8 (HIGH-WRITE AGGREGATED INBOX)
    │   ├── [C] NotificationDocument.java
    │   ├── [E] NotificationType.java
    │   └── [E] NotificationTargetType.java
    ├── dto/
    │   ├── [R] NotificationItemResponse.java
    │   ├── [R] NotificationUnreadCountResponse.java
    │   ├── [R] UpdateNotificationPreferencesRequest.java
    │   └── [R] NotificationPreferencesResponse.java
    ├── entity/                                             # POSTGRESQL 18 (V8)
    │   ├── [C] NotificationPreferenceEntity.java
    │   └── [E] NotificationAudienceRule.java               # OFF, FROM_PEOPLE_I_FOLLOW, FROM_EVERYONE
    ├── exception/
    │   ├── [E] NotificationErrorCode.java
    │   └── [A] NotificationDomainException.java
    ├── idempotency/
    │   ├── [I] IProcessedEventStore.java
    │   └── [C] RedisProcessedEventStore.java
    ├── listener/
    │   ├── [C] PostNotificationListener.java
    │   ├── [C] SocialNotificationListener.java
    │   ├── [C] StoryNotificationListener.java
    │   └── [C] AuthSecurityAlertListener.java
    ├── repository/
    │   ├── [I] NotificationMongoRepository.java
    │   └── [I] NotificationPreferenceRepository.java
    └── service/
        ├── [I] INotificationDispatchService.java
        ├── [C] NotificationDispatchService.java
        ├── [I] INotificationInboxUseCase.java
        ├── [C] NotificationInboxService.java
        ├── [I] INotificationPreferenceUseCase.java
        └── [C] NotificationPreferenceService.java
```

---

## 2. Phân Tích Thiết Kế SOLID & Giải Thích Toàn Bộ 36 Class/Interface Trong `notification`

### 2.1. Tổng Quan Thiết Kế SOLID Của Module `notification`

- **SRP + ISP**: Tách **3 tầng dịch vụ** độc lập (`INotificationDispatchService` cho luồng tiêu thụ Kafka, `INotificationInboxUseCase` cho REST đọc hộp thư, `INotificationPreferenceUseCase` cho cài đặt thông báo/Quiet Mode) và tách **4 Kafka Listener** theo đúng từng module nguồn (`Post`, `Social`, `Story`, `AuthSecurity`).
- **OCP**: `INotificationAggregationStrategy` (tùy biến luật gom nhóm theo `NotificationType`) và `INotificationDeliveryChannel` (cắm thêm FCM, APNs, Email Digest) cho phép mở rộng hành vi mà không sửa `NotificationDispatchService`.
- **DIP**: Cô lập cơ chế chống xử lý trùng sự kiện Kafka sau `IProcessedEventStore`, chỉ đọc dữ liệu bên ngoài qua `ISocialVisibilityFacade` và `IUserQueryFacade`.

### 2.2. Giải Thích Chi Tiết Từng Package & File (36/36)

#### `notification.internal.aggregator` — Chiến Lược Gom Nhóm Chống Bão Thông Báo (4 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `INotificationAggregationStrategy` | `[I]` Interface | **OCP + Strategy** | Hợp đồng quyết định thông báo có được gom nhóm hay tách riêng (`supports(type)`, `buildGroupDecision(recipientId, type, targetId, now)`). |
| `NotificationGroupDecision` | `[R]` Record | **SRP** | Kết quả quyết định gom nhóm gồm `groupKey` duy nhất trên MongoDB, cờ `aggregatable` và giới hạn `maxRecentActors` (mặc định 3 avatar chồng nhau). |
| `GroupedEngagementAggregationStrategy` | `[C]` Class | **OCP + SRP** | Áp dụng cho tương tác số lượng lớn (`POST_LIKED`, `COMMENT_LIKED`, `USER_FOLLOWED`, `STORY_LIKED`): tạo `groupKey = "{type}:{targetId}:{yyyy-MM-dd}"` gom hàng nghìn lượt thích cùng ngày thành 1 dòng *"A, B và N người khác..."*. |
| `SingleEventNotificationStrategy` | `[C]` Class | **OCP + SRP** | Áp dụng cho sự kiện cần đọc từng mục (`COMMENT_CREATED`, `USER_MENTIONED`, `FOLLOW_REQUEST_SENT`, `COLLAB_INVITED`, cảnh báo bảo mật): tạo `groupKey = "{type}:{eventId}"` để không gộp mất nội dung. |

#### `notification.internal.channel` — Kênh Đẩy Thông Báo Đa Phương Tiện (4 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `INotificationDeliveryChannel` | `[I]` Interface | **OCP + DIP** | Hợp đồng kênh phát thông báo (`supports(type)`, `deliver(notification, preference)`), giúp thêm/bớt kênh mà không đổi service điều phối. |
| `WebSocketRealtimeNotificationChannel` | `[C]` Class | **OCP + SRP** | Đẩy badge chấm đỏ và toast realtime qua STOMP/Redis Pub/Sub tới phiên đang mở app (tôn trọng Quiet Mode, ngoại trừ cảnh báo bảo mật khẩn). |
| `PushNotificationChannelStub` | `[C]` Class | **OCP + DIP** | Điểm cắm chuẩn hóa cho Mobile Push (Firebase FCM / Apple APNs ở V2), tích hợp khóa throttle `notif:push-throttle:{recipientId}:{groupKey}` TTL 5 phút tránh rung máy liên tục khi bài viral. |
| `SecurityAlertEmailChannel` | `[C]` Class | **OCP + SRP** | Kênh gửi email bảo mật khẩn cấp cho `SECURITY_NEW_DEVICE` và `SECURITY_TOKEN_THEFT` (bỏ qua Quiet Mode để bảo vệ tài khoản ngay lập tức). |

#### `notification.internal.config` (1 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `NotificationSecurityRouteProvider` | `[C]` Class | **OCP** | Thực thi `ISecurityRouteProvider`: bảo vệ toàn bộ 7 endpoint hộp thư thông báo và cài đặt thông báo ở mức Authenticated. |

#### `notification.internal.controller` (2 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `NotificationInboxController` | `[C]` Class | **SRP** | REST Controller (`/api/v1/notifications/**`) phục vụ xem danh sách thông báo đã gom nhóm, đếm số chưa đọc, đánh dấu đã đọc đơn lẻ/tất cả và xóa 1 thông báo. |
| `NotificationPreferenceController` | `[C]` Class | **SRP** | REST Controller (`/api/v1/notifications/preferences`) cho phép người dùng đọc và cập nhật cài đặt từng nhóm thông báo cùng lịch Quiet Mode. |

#### `notification.internal.document` — MongoDB 8 Collection & Enums (3 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `NotificationDocument` | `[C]` Class | **SRP** | Document collection `notifications` (unique `(recipientId, groupKey)`): lưu `type`, `targetType`, `targetId`, `targetThumbnailUrl`, `previewText`, `recentActorIds` (≤ 3), `actorCount`, `read`, `createdAt`, `updatedAt`. |
| `NotificationType` | `[E]` Enum | **SRP** | Toàn bộ 11 loại thông báo chuẩn Instagram (`POST_LIKED`, `COMMENT_CREATED`, `COMMENT_LIKED`, `USER_MENTIONED`, `USER_FOLLOWED`, `FOLLOW_REQUEST_SENT`, `FOLLOW_REQUEST_ACCEPTED`, `STORY_LIKED`, `COLLAB_INVITED`, `SECURITY_NEW_DEVICE`, `SECURITY_TOKEN_THEFT`). |
| `NotificationTargetType` | `[E]` Enum | **SRP** | Loại đích điều hướng deep-link khi người dùng chạm vào thông báo (`POST`, `COMMENT`, `STORY`, `USER`, `SESSION`). |

#### `notification.internal.dto` (4 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `NotificationItemResponse` | `[R]` Record | **SRP** | Response một dòng thông báo trong tab Activity đã hydrate `recentActors` (`List<UserSummaryView>`), `actorCount`, `type`, `targetType`, `targetId`, `targetThumbnailUrl`, `previewText`, `read`, `updatedAt`. |
| `NotificationUnreadCountResponse` | `[R]` Record | **SRP** | Response gọn trả về `unreadCount` cho huy hiệu chấm đỏ trên thanh điều hướng. |
| `UpdateNotificationPreferencesRequest` | `[R]` Record | **SRP** | Request cập nhật `NotificationAudienceRule` cho từng loại (`likes`, `comments`, `mentions`, `followers`, `directMessages`) và cấu hình Quiet Mode (`quietModeEnabled`, `quietStartTime`, `quietEndTime`, `timezone`). |
| `NotificationPreferencesResponse` | `[R]` Record | **SRP** | Response hiển thị toàn bộ cấu hình nhận thông báo & khung giờ yên lặng hiện hành của người dùng. |

#### `notification.internal.entity` — PostgreSQL 18 Entity & Enum (2 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `NotificationPreferenceEntity` | `[C]` Class | **SRP** | Entity bảng `notification_preferences` (PostgreSQL `V8`, 1-1 theo `user_id`, có `@Version`): lưu quy tắc nhận thông báo từng mục, cấu hình Quiet Mode theo múi giờ IANA (`Asia/Ho_Chi_Minh`) và phương thức domain `isInQuietHours(Instant now)`. |
| `NotificationAudienceRule` | `[E]` Enum | **SRP** | Mức lọc người gửi cho từng loại thông báo chuẩn Instagram: `OFF`, `FROM_PEOPLE_I_FOLLOW`, `FROM_EVERYONE`. |

#### `notification.internal.exception` (2 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `NotificationErrorCode` | `[E]` Enum | **OCP** | Thực thi `IErrorCode` khai báo mã lỗi của module `notification` (`NOTIFICATION_NOT_FOUND`, `NOTIFICATION_INVALID_QUIET_HOURS`, `NOTIFICATION_INVALID_TIMEZONE`...). |
| `NotificationDomainException` | `[A]` Abstract | **LSP + OCP** | Exception nền của module `notification` kế thừa `BaseDomainException`. |

#### `notification.internal.idempotency` — Chống Trùng Lặp Kafka At-Least-Once (2 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `IProcessedEventStore` | `[I]` Interface | **DIP + SRP** | Hợp đồng đánh dấu nguyên tử một `eventId` đã được xử lý (`tryMarkProcessed(UUID eventId) -> boolean`). |
| `RedisProcessedEventStore` | `[C]` Class | **SRP + DIP** | Thực thi bằng lệnh `SETNX notif:processed:{eventId} "1" EX 86400` trên Redis để bảo vệ tuyệt đối không đếm trùng `actorCount` hay gửi lặp push khi Kafka redeliver. |

#### `notification.internal.listener` — Kafka Consumers Theo Từng Module Nguồn (4 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `PostNotificationListener` | `[C]` Class | **SRP** | Tiêu thụ `PostLikedEvent`, `PostUnlikedEvent` (gọi `revertActorAction` dọn thông báo ma), `CommentCreatedEvent` (bỏ qua nếu bị Restrict), `CommentDeletedEvent`, `UserMentionedInPostEvent`, `CollaboratorInvitedEvent`. |
| `SocialNotificationListener` | `[C]` Class | **SRP** | Tiêu thụ `UserFollowedEvent`, `UserUnfollowedEvent` (hoàn tác thông báo follow ma), `FollowRequestSentEvent` và `FollowRequestAcceptedEvent`. |
| `StoryNotificationListener` | `[C]` Class | **SRP** | Tiêu thụ `StoryLikedEvent` và `StoryMentionedEvent` để chuyển tiếp sang `INotificationDispatchService`. |
| `AuthSecurityAlertListener` | `[C]` Class | **SRP** | Tiêu thụ `NewDeviceLoginDetectedEvent` và `RefreshTokenReuseDetectedEvent` phát cảnh báo bảo mật độ ưu tiên cao (gửi cả In-App lẫn `SecurityAlertEmailChannel`). |

#### `notification.internal.repository` — MongoDB & PostgreSQL Repositories (2 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `NotificationMongoRepository` | `[I]` Interface | **DIP** | MongoDB repository collection `notifications`: upsert nguyên tử theo `(recipientId, groupKey)` (cập nhật `recentActorIds` tối đa 3 & `$inc actorCount`), gỡ actor khi hoàn tác (tự xóa document nếu `actorCount <= 0`), phân trang Cursor hộp thư và cập nhật `read`. |
| `NotificationPreferenceRepository` | `[I]` Interface | **DIP** | JPA repository bảng `notification_preferences` đọc/lưu cấu hình thông báo và Quiet Mode theo `userId`. |

#### `notification.internal.service` (6 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `INotificationDispatchService` | `[I]` Interface | **ISP + DIP** | Hợp đồng điều phối nội bộ cho các Kafka Listener gọi `recordOrAggregate(...)` (tạo/gom thông báo) và `revertActorAction(...)` (xóa thông báo ma khi Unlike/Unfollow). |
| `NotificationDispatchService` | `[C]` Class | **SRP** | Thực thi `INotificationDispatchService`: chặn tự thông báo (`actorId == recipientId`), khử trùng qua `IProcessedEventStore`, lọc Block/Restrict qua `ISocialVisibilityFacade`, kiểm `NotificationPreferenceEntity`, chọn `INotificationAggregationStrategy` lưu MongoDB và phát qua tất cả `INotificationDeliveryChannel` phù hợp. |
| `INotificationInboxUseCase` | `[I]` Interface | **ISP + DIP** | UseCase đọc danh sách hộp thư thông báo, đếm chưa đọc, đánh dấu đã đọc (đơn lẻ/toàn bộ) và xóa thông báo. |
| `NotificationInboxService` | `[C]` Class | **SRP** | Thực thi `INotificationInboxUseCase`: truy vấn `NotificationMongoRepository` phân trang Cursor và hydrate toàn bộ `recentActorIds` trong **1 lần gọi batch duy nhất** tới `IUserQueryFacade.getSummariesByIds(...)`. |
| `INotificationPreferenceUseCase` | `[I]` Interface | **ISP + DIP** | UseCase xem và cập nhật tùy chọn nhận thông báo & khung giờ Quiet Mode. |
| `NotificationPreferenceService` | `[C]` Class | **SRP** | Thực thi `INotificationPreferenceUseCase`: khởi tạo giá trị mặc định chuẩn Instagram nếu user chưa tùy biến, xác thực định dạng giờ `HH:mm` và múi giờ IANA `ZoneId` trước khi lưu PostgreSQL. |

---

## 3. Sơ Đồ Class UML (`classDiagram`) Của Module `notification`

```mermaid
classDiagram
    class INotificationDispatchService {
        <<interface>>
        +recordOrAggregate(UUID eventId, UUID recipientId, UUID actorId, NotificationType type, NotificationTargetType targetType, UUID targetId, Map metadata) void
        +revertActorAction(UUID eventId, UUID recipientId, UUID actorId, NotificationType type, UUID targetId) void
    }

    class INotificationAggregationStrategy {
        <<interface>>
        +supports(NotificationType type) boolean
        +buildGroupDecision(UUID recipientId, NotificationType type, UUID targetId, Instant now) NotificationGroupDecision
    }

    class INotificationDeliveryChannel {
        <<interface>>
        +supports(NotificationType type) boolean
        +deliver(NotificationDocument notification, NotificationPreferenceEntity pref) void
    }

    class IProcessedEventStore {
        <<interface>>
        +tryMarkProcessed(UUID eventId) boolean
    }

    class INotificationInboxUseCase {
        <<interface>>
        +listNotifications(UUID userId, String cursor, int limit) CursorPageResult~NotificationItemResponse~
        +getUnreadCount(UUID userId) NotificationUnreadCountResponse
        +markAsRead(UUID userId, String notificationId) void
        +markAllAsRead(UUID userId) void
    }

    class NotificationDispatchService {
        -IProcessedEventStore processedEventStore
        -List~INotificationAggregationStrategy~ aggregationStrategies
        -List~INotificationDeliveryChannel~ deliveryChannels
        -NotificationMongoRepository notificationRepo
        -NotificationPreferenceRepository preferenceRepo
        -ISocialVisibilityFacade socialVisibilityFacade
    }

    class NotificationInboxController
    class NotificationPreferenceController
    class NotificationSecurityRouteProvider
    class ISecurityRouteProvider {
        <<interface>>
    }
    class INotificationPreferenceUseCase {
        <<interface>>
        +getPreferences(UUID userId) NotificationPreferencesResponse
        +updatePreferences(UUID userId, UpdateNotificationPreferencesRequest req) NotificationPreferencesResponse
    }
    class NotificationPreferenceService
    class UpdateNotificationPreferencesRequest {
        <<record>>
    }
    class NotificationPreferencesResponse {
        <<record>>
    }
    class NotificationAudienceRule {
        <<enumeration>>
        OFF
        FROM_PEOPLE_I_FOLLOW
        FROM_EVERYONE
    }
    class PostNotificationListener
    class SocialNotificationListener
    class StoryNotificationListener
    class AuthSecurityAlertListener
    class NotificationInboxService
    class GroupedEngagementAggregationStrategy
    class SingleEventNotificationStrategy
    class WebSocketRealtimeNotificationChannel
    class PushNotificationChannelStub
    class SecurityAlertEmailChannel
    class RedisProcessedEventStore
    class BaseDomainException {
        <<abstract>>
    }
    class IErrorCode {
        <<interface>>
    }
    class NotificationErrorCode {
        <<enumeration>>
    }
    class NotificationDomainException {
        <<abstract>>
    }
    class ISocialVisibilityFacade {
        <<interface>>
    }
    class IUserQueryFacade {
        <<interface>>
    }

    NotificationInboxController --> INotificationInboxUseCase : injects
    NotificationPreferenceController --> INotificationPreferenceUseCase : injects
    NotificationPreferenceController ..> UpdateNotificationPreferencesRequest : receives
    NotificationPreferenceController ..> NotificationPreferencesResponse : returns
    NotificationSecurityRouteProvider ..|> ISecurityRouteProvider : implements (common)
    NotificationPreferenceService ..|> INotificationPreferenceUseCase : implements
    NotificationPreferenceEntity --> NotificationAudienceRule : uses
    PostNotificationListener --> INotificationDispatchService : injects
    SocialNotificationListener --> INotificationDispatchService : injects
    StoryNotificationListener --> INotificationDispatchService : injects
    AuthSecurityAlertListener --> INotificationDispatchService : injects
    NotificationDispatchService ..|> INotificationDispatchService : implements
    NotificationInboxService ..|> INotificationInboxUseCase : implements
    GroupedEngagementAggregationStrategy ..|> INotificationAggregationStrategy : implements
    SingleEventNotificationStrategy ..|> INotificationAggregationStrategy : implements
    WebSocketRealtimeNotificationChannel ..|> INotificationDeliveryChannel : implements
    PushNotificationChannelStub ..|> INotificationDeliveryChannel : implements
    SecurityAlertEmailChannel ..|> INotificationDeliveryChannel : implements
    RedisProcessedEventStore ..|> IProcessedEventStore : implements
    NotificationDispatchService --> IProcessedEventStore : injects
    NotificationDispatchService o-- INotificationAggregationStrategy : injects List
    NotificationDispatchService o-- INotificationDeliveryChannel : injects List
    NotificationDispatchService ..> ISocialVisibilityFacade : imports (social.api)
    NotificationInboxService ..> IUserQueryFacade : imports (user.api)
    NotificationDomainException --|> BaseDomainException : extends (common)
    NotificationErrorCode ..|> IErrorCode : implements (common)
    NotificationDomainException --> NotificationErrorCode : uses
```

### 3.2. Sơ đồ Documents, Entities, Repositories, Aggregation Value & DTOs Của Module `notification`

```mermaid
classDiagram
    class NotificationDocument
    class NotificationPreferenceEntity
    class NotificationMongoRepository {
        <<interface>>
    }
    class NotificationPreferenceRepository {
        <<interface>>
    }
    class NotificationGroupDecision {
        <<record>>
    }
    class NotificationType {
        <<enumeration>>
    }
    class NotificationTargetType {
        <<enumeration>>
    }
    class NotificationItemResponse {
        <<record>>
    }
    class NotificationUnreadCountResponse {
        <<record>>
    }

    NotificationMongoRepository ..> NotificationDocument : persists
    NotificationPreferenceRepository ..> NotificationPreferenceEntity : persists
    NotificationDispatchService --> NotificationMongoRepository : injects
    NotificationDispatchService --> NotificationPreferenceRepository : injects
    NotificationInboxService --> NotificationMongoRepository : injects
    NotificationPreferenceService --> NotificationPreferenceRepository : injects
    INotificationAggregationStrategy ..> NotificationGroupDecision : returns
    NotificationDocument --> NotificationType : uses
    NotificationDocument --> NotificationTargetType : uses
    NotificationInboxController ..> NotificationItemResponse : returns
    NotificationInboxController ..> NotificationUnreadCountResponse : returns
```

---

## 4. Database Schema (PostgreSQL `V8` + MongoDB `notifications` + Redis Keys)

### 4.1. PostgreSQL ERD (`V8__notification_preferences_init.sql`)

```mermaid
erDiagram
    NOTIFICATION_PREFERENCES {
        uuid user_id PK "1-1 per user"
        varchar likes_rule "OFF, FROM_PEOPLE_I_FOLLOW, FROM_EVERYONE"
        varchar comments_rule "OFF, FROM_PEOPLE_I_FOLLOW, FROM_EVERYONE"
        varchar mentions_rule "OFF, FROM_PEOPLE_I_FOLLOW, FROM_EVERYONE"
        varchar followers_rule "OFF, FROM_EVERYONE"
        varchar direct_messages_rule "OFF, FROM_PEOPLE_I_FOLLOW, FROM_EVERYONE"
        boolean quiet_mode_enabled "not null, default false"
        varchar quiet_start_time "HH:mm, e.g. 23:00"
        varchar quiet_end_time "HH:mm, e.g. 07:00"
        varchar timezone "IANA tz, e.g. Asia/Ho_Chi_Minh"
        timestamptz updated_at "not null"
        bigint version "not null"
    }
```

### 4.2. MongoDB Collection `notifications` (Thiết kế chuẩn Aggregation)
- Fields:
  - `_id`: `UUID string`
  - `recipientId`: `UUID string`
  - `groupKey`: `String` (Unique Index `{ recipientId: 1, groupKey: 1 }`! Với loại gom nhóm: `"{type}:{targetId}:{yyyy-MM-dd}"`; với loại đơn lẻ: `"{type}:{eventId}"`)
  - `type`: `POST_LIKED | COMMENT_CREATED | COMMENT_LIKED | USER_MENTIONED | USER_FOLLOWED | FOLLOW_REQUEST_SENT | FOLLOW_REQUEST_ACCEPTED | STORY_LIKED | COLLAB_INVITED | SECURITY_NEW_DEVICE | SECURITY_TOKEN_THEFT`
  - `targetType`: `POST | COMMENT | STORY | USER | SESSION`
  - `targetId`: `UUID string`
  - `targetThumbnailUrl`: `String` (hiển thị ảnh thu nhỏ bên phải thông báo giống Instagram)
  - `previewText`: `String` (ví dụ đoạn trích bình luận)
  - `recentActorIds`: `List<UUID>` (tối đa 3 người mới nhất để render avatar chồng nhau)
  - `actorCount`: `int` (tổng số người đã tương tác trong nhóm)
  - `read`: `boolean` (`false` mỗi khi có tương tác mới chập vào nhóm)
  - `createdAt`, `updatedAt`: `Instant`
- Indexes: `{ recipientId: 1, updatedAt: -1 }`, `{ recipientId: 1, read: 1 }`, Unique `{ recipientId: 1, groupKey: 1 }`.

### 4.3. Redis Keys Của Module `notification`
- `notif:processed:{eventId}` (`STRING` = `"1"`, TTL 24 giờ): `SETNX` khử trùng lặp Kafka at-least-once.
- `notif:push-throttle:{recipientId}:{groupKey}` (`STRING` = `"1"`, TTL 5 phút): chống spam Mobile Push khi bài viết viral nhận hàng nghìn like liên tục (In-App Inbox vẫn cập nhật `actorCount` theo thời gian thực, nhưng Mobile Push chỉ rung tối đa 1 lần / 5 phút cho cùng nhóm!).

---

## 5. Đặc Tả 7 REST API Của Module `notification`

| # | Method & Path | Quyền | Nghiệp vụ chính |
|---|---|---|---|
| 1 | `GET /api/v1/notifications?cursor=&limit=20` | Authenticated | Lấy hộp thư thông báo đã gom nhóm (tự hydrate `recentActors` qua `IUserQueryFacade.getSummariesByIds` trong 1 batch). |
| 2 | `GET /api/v1/notifications/unread-count` | Authenticated | Đếm số thông báo chưa đọc (chấm đỏ trên biểu tượng hình trái tim). |
| 3 | `POST /api/v1/notifications/{notificationId}/read` | Authenticated | Đánh dấu 1 thông báo đã đọc. |
| 4 | `POST /api/v1/notifications/read-all` | Authenticated | Đánh dấu toàn bộ thông báo đã đọc khi mở tab Activity. |
| 5 | `DELETE /api/v1/notifications/{notificationId}` | Authenticated | Ẩn/xóa 1 thông báo khỏi hộp thư cá nhân. |
| 6 | `GET /api/v1/notifications/preferences` | Authenticated | Xem cấu hình thông báo & Quiet Mode. |
| 7 | `PATCH /api/v1/notifications/preferences` | Authenticated | Bật/tắt từng loại thông báo và thiết lập khung giờ yên lặng Quiet Mode. |

---

## 6. Sơ Đồ Tuần Tự (`sequenceDiagram`) Gom Nhóm Like, Chống Bão Push & Dọn Thông Báo Ma Khi Unlike

```mermaid
sequenceDiagram
    participant Kafka as Kafka Topic (post.liked / post.unliked)
    participant Listener as PostNotificationListener
    participant Svc as NotificationDispatchService
    participant Redis as Redis (Idempotency & Throttle)
    participant Mongo as MongoDB (notifications)
    participant Channels as INotificationDeliveryChannel (WS / Push)

    Kafka->>Listener: PostLikedEvent (eventId, postId, authorId, actorId)
    Listener->>Svc: recordOrAggregate(eventId, recipient=authorId, actorId, POST_LIKED, postId)
    Svc->>Redis: SETNX notif:processed:{eventId} TTL 24h
    alt Event đã xử lý trước đó (Kafka retry)
        Redis-->>Svc: false -> Bỏ qua ngay (Idempotent!)
    else Event mới (và actorId != authorId, không bị Block/Restrict)
        Svc->>Mongo: Upsert theo groupKey="POST_LIKED:{postId}:{today}" (cập nhật recentActorIds<=3, $inc actorCount, read=false)
        Svc->>Channels: WebSocketRealtimeChannel đẩy badge & toast (trừ khi Quiet Mode)
        Svc->>Redis: SETNX notif:push-throttle:{recipient}:{groupKey} TTL 5m
        alt Chưa bị throttle trong 5 phút qua
            Svc->>Channels: MobilePushChannel gửi Push Notification
        end
    end

    Note over Kafka,Mongo: 3 giây sau người dùng bấm Unlike (hoàn tác)
    Kafka->>Listener: PostUnlikedEvent (eventId2, postId, authorId, actorId)
    Listener->>Svc: revertActorAction(eventId2, authorId, actorId, POST_LIKED, postId)
    Svc->>Mongo: Gỡ actorId khỏi recentActorIds & $inc actorCount -1 (nếu actorCount <= 0 -> DELETE document tránh thông báo ma!)
```
