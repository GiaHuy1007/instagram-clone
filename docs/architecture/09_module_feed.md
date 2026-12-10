# 09. Module `feed` — Bảng Tin Home (Hybrid Fan-Out), Following, Reels & Explore

> [!IMPORTANT]
> Module `feed` là một **CQRS Read-Model thuần túy** (không sở hữu bảng bài viết gốc trong PostgreSQL) được nuôi bằng sự kiện Kafka từ `post` và `social`, lưu chỉ mục siêu nhanh trên **Redis**. Thiết kế giải quyết triệt để 5 bài toán cốt lõi của Newsfeed Instagram: **Hybrid Fan-out chống sập hệ thống khi Celebrity đăng bài**, **Lọc hậu kỳ (Post-Filter) chống rò rỉ bài đã xóa/Block/Mute**, **Cold Start cho tài khoản mới**, **Chống lặp video trên Reels/Explore**, và **Tách bạch Ranking thuật toán vs Chronological**.

---

## 1. Cây Thư Mục Riêng Của Module `feed`

```text
cntt.dev.backend.feed/
└── internal/                                               # MODULE ĐỌC CUỐI LUỒNG (KHÔNG CẦN api/ CHO MODULE KHÁC)
    ├── config/
    │   ├── [R] FeedProperties.java                         # celebrityThreshold=10000, maxTimelineSize=500
    │   └── [C] FeedSecurityRouteProvider.java
    ├── controller/
    │   └── [C] FeedController.java
    ├── dto/
    │   ├── [R] FeedItemResponse.java
    │   ├── [R] MarkSeenItemsRequest.java
    │   └── [E] FeedTabMode.java                            # HOME_RANKED, FOLLOWING_CHRONO, REELS, EXPLORE
    ├── fanout/
    │   ├── [I] IFeedFanoutStrategy.java
    │   ├── [C] PushFollowersFanoutStrategy.java            # < 10.000 followers
    │   ├── [C] CelebrityOutboxOnlyStrategy.java            # >= 10.000 followers
    │   └── [C] FeedFanoutDispatcher.java
    ├── listener/
    │   ├── [C] PostFeedEventListener.java
    │   └── [C] SocialFeedEventListener.java
    ├── ranker/
    │   ├── [I] IFeedRankingScorer.java
    │   ├── [R] RankingContext.java
    │   ├── [C] ChronologicalFeedScorer.java
    │   └── [C] EngagementRecencyFeedScorer.java
    ├── service/
    │   ├── [I] IHomeFeedUseCase.java
    │   ├── [C] HomeFeedService.java
    │   ├── [I] IDiscoveryFeedUseCase.java
    │   └── [C] DiscoveryFeedService.java
    └── store/
        ├── [I] IFeedTimelineStore.java
        ├── [I] ISeenContentStore.java
        ├── [C] RedisFeedTimelineStore.java
        └── [C] RedisSeenContentStore.java
```

---

## 2. Phân Tích Thiết Kế SOLID & Giải Thích Toàn Bộ 24 Class/Interface Trong `feed`

### 2.1. Tổng Quan Thiết Kế SOLID Của Module `feed`

- **SRP + ISP**: Tách rạch ròi `IHomeFeedUseCase` (Home/Following dùng Hybrid Fan-out) khỏi `IDiscoveryFeedUseCase` (Explore/Reels dùng Trending công khai & lọc Seen), tách riêng tầng fan-out, tầng ranking và tầng lưu trữ Redis.
- **OCP + Strategy**: `IFeedFanoutStrategy` (`PushFollowersFanoutStrategy` vs `CelebrityOutboxOnlyStrategy`) và `IFeedRankingScorer` (`ChronologicalFeedScorer` vs `EngagementRecencyFeedScorer`) cho phép cắm thêm chiến lược Push chọn lọc hoặc AI/ML gRPC Ranking ở V2 mà không sửa một dòng trong listener hay service.
- **DIP**: Cô lập toàn bộ Redis ZSET/SET sau `IFeedTimelineStore` và `ISeenContentStore` (V2 có thể đổi `RedisSeenContentStore` sang Redis Bloom Filter hoàn toàn trong suốt), đồng thời chỉ đọc dữ liệu nghiệp vụ qua `ISocialGraphFacade` và `IPostQueryFacade`.

### 2.2. Giải Thích Chi Tiết Từng Package & File (24/24)

#### `feed.internal.config` (2 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `FeedProperties` | `[R]` Record | **SRP** | `@ConfigurationProperties` nạp các tham số tinh chỉnh Newsfeed: `celebrityThreshold` (mặc định 10.000 followers), `maxTimelineSize` (500 bài/user), `celebrityOutboxSize` (50), `overFetchMultiplier` (3x bù bài bị hậu lọc) và TTL các key Redis. |
| `FeedSecurityRouteProvider` | `[C]` Class | **OCP** | Thực thi `ISecurityRouteProvider`: yêu cầu Authenticated cho toàn bộ 5 endpoint đọc bảng tin và đánh dấu đã xem của module `feed`. |

#### `feed.internal.controller` (1 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `FeedController` | `[C]` Class | **SRP** | REST Controller (`/api/v1/feed/**`) mở 5 API: `GET /home`, `GET /following`, `GET /reels`, `GET /explore` (phân trang Cursor) và `POST /seen`. |

#### `feed.internal.dto` (3 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `FeedItemResponse` | `[R]` Record | **SRP** | Thẻ bài viết hiển thị trên bảng tin (bọc `PostHydratedCardView` kèm trạng thái Story Ring tác giả, lý do gợi ý nếu thuộc Cold Start/Explore và điểm/mốc sắp xếp). |
| `MarkSeenItemsRequest` | `[R]` Record | **SRP** | Request client gửi theo lô danh sách `List<UUID> postIds` đã xuất hiện trên màn hình > 1,5 giây để lưu vào `feed:seen:{userId}` chống lặp lại. |
| `FeedTabMode` | `[E]` Enum | **SRP** | Chế độ bảng tin dùng làm khóa chọn `IFeedRankingScorer`: `HOME_RANKED`, `FOLLOWING_CHRONO`, `REELS`, `EXPLORE`. |

#### `feed.internal.fanout` — Chiến Lược Hybrid Fan-Out (4 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `IFeedFanoutStrategy` | `[I]` Interface | **OCP + Strategy** | Hợp đồng chiến lược phân phối bài viết mới (`supports(authorFollowersCount)`, `fanout(PostPublishedEvent)`). |
| `PushFollowersFanoutStrategy` | `[C]` Class | **OCP + SRP** | Áp dụng cho tài khoản thường (`< 10.000` followers): đọc `followerIds` theo từng lô qua `ISocialGraphFacade.getFollowerIdsBatch(...)` và đẩy `postId` vào `feed:home:{followerId}` trên Redis (giữ tối đa 500 bài). |
| `CelebrityOutboxOnlyStrategy` | `[C]` Class | **OCP + SRP** | Áp dụng cho Celebrity (`≥ 10.000` followers): tuyệt đối không fan-out tới hàng triệu timeline mà chỉ ghi duy nhất 1 bản ghi vào `feed:celeb-outbox:{authorId}` để follower tự pull-merge lúc đọc. |
| `FeedFanoutDispatcher` | `[C]` Class | **OCP + Registry** | Inject `List<IFeedFanoutStrategy>` và `FeedProperties`: chọn đúng chiến lược theo số lượng follower hiện tại của tác giả rồi điều phối fan-out. |

#### `feed.internal.listener` — Kafka CQRS Consumers (2 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `PostFeedEventListener` | `[C]` Class | **SRP (Event-Driven)** | Lắng nghe `PostPublishedEvent` (gọi `FeedFanoutDispatcher` và đẩy ứng viên công khai vào `feed:explore:trending` / `feed:reels:trending`) và `PostDeletedOrArchivedEvent` (xóa ngay khỏi outbox/trending). |
| `SocialFeedEventListener` | `[C]` Class | **SRP (Event-Driven)** | Lắng nghe `UserFollowedEvent` (backfill 5 bài gần nhất của người vừa follow vào `feed:home:{followerId}`), `UserUnfollowedEvent` và `UserBlockedEvent` (dọn bài liên quan khỏi timeline). |

#### `feed.internal.ranker` — Chiến Lược Chấm Điểm & Xếp Hạng (4 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `IFeedRankingScorer` | `[I]` Interface | **OCP + LSP** | Hợp đồng chấm điểm từng ứng viên bài viết (`mode()`, `score(PostHydratedCardView, RankingContext)`) để sắp xếp danh sách trước khi cắt trang. |
| `RankingContext` | `[R]` Record | **SRP** | Ngữ cảnh đầu vào cho bộ chấm điểm: `viewerId`, `now`, tập tác giả là Close Friends / tương tác gần đây và trạng thái đã xem hay chưa. |
| `ChronologicalFeedScorer` | `[C]` Class | **OCP + SRP** | Scorer cho chế độ `FOLLOWING_CHRONO`: chấm điểm thuần theo `createdAt` giảm dần để hiển thị đúng thứ tự thời gian thực, không can thiệp thuật toán. |
| `EngagementRecencyFeedScorer` | `[C]` Class | **OCP + SRP** | Scorer V1 cho `HOME_RANKED`, `EXPLORE`, `REELS`: kết hợp suy giảm theo thời gian (time decay), vận tốc tương tác (like/comment/save) và hệ số ưu tiên quan hệ gần gũi. |

#### `feed.internal.service` (4 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `IHomeFeedUseCase` | `[I]` Interface | **ISP + DIP** | UseCase đọc bảng tin Home/Following (`getHomeFeed`) và ghi nhận danh sách bài đã lướt qua (`markItemsSeen`). |
| `HomeFeedService` | `[C]` Class | **SRP** | Thực thi `IHomeFeedUseCase`: lấy dư 3x ứng viên từ `feed:home` + merge `feed:celeb-outbox`, fallback `explore:trending` khi Cold Start, hậu lọc & hydrate qua `IPostQueryFacade.hydrateVisiblePosts(...)` (tự loại bài xóa/block/mute/private), chấm điểm bằng `IFeedRankingScorer` và tạo `nextCursor`. |
| `IDiscoveryFeedUseCase` | `[I]` Interface | **ISP + DIP** | UseCase đọc lưới khám phá `getExploreFeed` và luồng video `getReelsFeed`. |
| `DiscoveryFeedService` | `[C]` Class | **SRP** | Thực thi `IDiscoveryFeedUseCase`: đọc ứng viên từ `feed:explore:trending` / `feed:reels:trending`, lọc bỏ toàn bộ `postId` đã xem qua `ISeenContentStore`, lọc tuyệt đối tài khoản Private/Block/Mute qua `IPostQueryFacade` rồi xếp hạng trả về client. |

#### `feed.internal.store` — Lưu Trữ Read-Model Trên Redis (4 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `IFeedTimelineStore` | `[I]` Interface | **DIP** | Port thao tác với timeline người dùng, hộp thư đi Celebrity và bảng xếp hạng Explore/Reels (push, remove, fetch theo score cursor). |
| `ISeenContentStore` | `[I]` Interface | **DIP** | Port ghi nhận (`markSeen`) và lọc bỏ bài/video đã xem (`filterOutSeen`) giúp nâng cấp từ Redis Set sang Bloom Filter mà không đổi Service. |
| `RedisFeedTimelineStore` | `[C]` Class | **SRP + DIP** | Thực thi `IFeedTimelineStore` bằng Redis pipeline trên các `ZSET` (`feed:home:{userId}`, `feed:celeb-outbox:{authorId}`, `feed:explore:trending`, `feed:reels:trending`) kèm cắt giới hạn `ZREMRANGEBYRANK` kiểm soát RAM. |
| `RedisSeenContentStore` | `[C]` Class | **SRP + DIP** | Thực thi `ISeenContentStore` bằng Redis `SET` `feed:seen:{userId}` (TTL 7 ngày) dùng `SADD` và `SMISMEMBER` kiểm tra hàng loạt trong 1 round-trip. |

---

## 3. Sơ Đồ Class UML (`classDiagram`) Của Module `feed`

```mermaid
classDiagram
    class IHomeFeedUseCase {
        <<interface>>
        +getHomeFeed(UUID viewerId, FeedTabMode mode, String cursor, int limit) CursorPageResult~FeedItemResponse~
        +markItemsSeen(UUID viewerId, MarkSeenItemsRequest req) void
    }

    class IDiscoveryFeedUseCase {
        <<interface>>
        +getExploreFeed(UUID viewerId, String cursor, int limit) CursorPageResult~FeedItemResponse~
        +getReelsFeed(UUID viewerId, String cursor, int limit) CursorPageResult~FeedItemResponse~
    }

    class IFeedFanoutStrategy {
        <<interface>>
        +supports(int authorFollowersCount) boolean
        +fanout(PostPublishedEvent event) void
    }

    class FeedFanoutDispatcher {
        -List~IFeedFanoutStrategy~ strategies
        +dispatch(PostPublishedEvent event, int authorFollowersCount) void
    }

    class IFeedRankingScorer {
        <<interface>>
        +mode() FeedTabMode
        +score(PostHydratedCardView post, RankingContext ctx) double
    }

    class IFeedTimelineStore {
        <<interface>>
        +pushToFollowerTimelines(List~UUID~ followerIds, UUID postId, long epochMs) void
        +pushToCelebrityOutbox(UUID celebrityId, UUID postId, long epochMs) void
        +removePostFromTimelines(List~UUID~ followerIds, UUID postId) void
        +fetchTimelinePostIds(UUID viewerId, long maxScore, int limit) List~UUID~
        +fetchCelebrityOutboxPostIds(Set~UUID~ celebrityIds, long maxScore, int limit) List~UUID~
        +fetchExploreTrendingPostIds(int offset, int limit) List~UUID~
    }

    class ISeenContentStore {
        <<interface>>
        +markSeen(UUID viewerId, Set~UUID~ postIds) void
        +filterOutSeen(UUID viewerId, List~UUID~ postIds) List~UUID~
    }

    class HomeFeedService {
        -IFeedTimelineStore timelineStore
        -ISeenContentStore seenStore
        -ISocialGraphFacade socialGraphFacade
        -IPostQueryFacade postQueryFacade
        -List~IFeedRankingScorer~ scorers
    }

    class FeedController
    class FeedProperties {
        <<record>>
    }
    class FeedSecurityRouteProvider
    class ISecurityRouteProvider {
        <<interface>>
    }
    class PostFeedEventListener
    class SocialFeedEventListener
    class DiscoveryFeedService
    class PushFollowersFanoutStrategy
    class CelebrityOutboxOnlyStrategy
    class ChronologicalFeedScorer
    class EngagementRecencyFeedScorer
    class RedisFeedTimelineStore
    class RedisSeenContentStore
    class ISocialGraphFacade {
        <<interface>>
    }
    class IPostQueryFacade {
        <<interface>>
    }

    class FeedItemResponse {
        <<record>>
    }
    class MarkSeenItemsRequest {
        <<record>>
    }
    class FeedTabMode {
        <<enumeration>>
    }
    class RankingContext {
        <<record>>
    }

    FeedController --> IHomeFeedUseCase : injects
    FeedController --> IDiscoveryFeedUseCase : injects
    FeedController ..> MarkSeenItemsRequest : receives
    FeedController ..> FeedItemResponse : returns
    FeedController ..> FeedTabMode : selects
    FeedSecurityRouteProvider ..|> ISecurityRouteProvider : implements (common)
    PostFeedEventListener --> FeedFanoutDispatcher : injects
    SocialFeedEventListener --> IFeedTimelineStore : injects
    FeedFanoutDispatcher --> FeedProperties : injects
    HomeFeedService ..|> IHomeFeedUseCase : implements
    DiscoveryFeedService ..|> IDiscoveryFeedUseCase : implements
    PushFollowersFanoutStrategy ..|> IFeedFanoutStrategy : implements
    CelebrityOutboxOnlyStrategy ..|> IFeedFanoutStrategy : implements
    FeedFanoutDispatcher o-- IFeedFanoutStrategy : injects List
    ChronologicalFeedScorer ..|> IFeedRankingScorer : implements
    EngagementRecencyFeedScorer ..|> IFeedRankingScorer : implements
    IFeedRankingScorer ..> RankingContext : uses
    IFeedRankingScorer ..> FeedTabMode : matches
    RedisFeedTimelineStore ..|> IFeedTimelineStore : implements
    RedisSeenContentStore ..|> ISeenContentStore : implements
    HomeFeedService --> IFeedTimelineStore : injects
    HomeFeedService --> ISeenContentStore : injects
    HomeFeedService o-- IFeedRankingScorer : injects List
    HomeFeedService ..> ISocialGraphFacade : imports (social.api)
    HomeFeedService ..> IPostQueryFacade : imports (post.api)
    DiscoveryFeedService --> IFeedTimelineStore : injects
    DiscoveryFeedService --> ISeenContentStore : injects
    DiscoveryFeedService ..> IPostQueryFacade : imports (post.api)
```

---

## 4. Kiến Trúc Dữ Liệu Redis CQRS Của Module `feed`

> [!NOTE]
> Module `feed` **chỉ lưu `postId` và `score` trên Redis** (không nhân bản caption/likes/ảnh vào 1 triệu timeline → tiết kiệm 95% RAM và luôn lấy dữ liệu tương tác mới nhất khi hydrate từ `post.api`).

| Redis Key Pattern | Kiểu Redis | Cấu trúc phần tử | Giới hạn / TTL | Vai trò |
|---|---|---|---|---|
| `feed:home:{userId}` | `ZSET` | `member = postId`, `score = publishedEpochMs` | Tối đa `500` bài gần nhất (`ZREMRANGEBYRANK`), TTL 14 ngày | Timeline đẩy sẵn cho các tác giả thường mà `userId` đang follow. |
| `feed:celeb-outbox:{authorId}` | `ZSET` | `member = postId`, `score = publishedEpochMs` | Tối đa `50` bài gần nhất, TTL 30 ngày | Hộp thư đi của Celebrity (≥ 10k followers) phục vụ Pull-Merge khi follower mở app. |
| `feed:explore:trending` | `ZSET` | `member = postId`, `score = engagementVelocityScore` | Tối đa `2000` bài công khai nóng nhất | Nguồn cho màn hình Explore & nhánh **Cold Start Fallback** cho user mới. |
| `feed:reels:trending` | `ZSET` | `member = postId`, `score = engagementVelocityScore` | Tối đa `2000` Reels công khai | Nguồn cho tab Reels cuộn vô tận. |
| `feed:seen:{userId}` | `SET` | Các `postId` người dùng đã lướt qua | TTL 7 ngày | Chống lặp bài/video đã xem trên Explore & Reels. |

- **Kafka Consumers của `feed`**:
  - Lắng nghe `instagram.post.published` → gọi `FeedFanoutDispatcher` (Push hoặc Celebrity Outbox) + nếu tác giả Public thì đưa vào ứng viên `explore/reels`.
  - Lắng nghe `instagram.post.deleted-or-archived` → xóa ngay khỏi `explore/reels/celeb-outbox` (còn các timeline cá nhân sẽ bị loại bỏ tự động ở bước Post-Filter!).
  - Lắng nghe `instagram.social.followed` → bơm 5 bài gần nhất của người vừa follow vào `feed:home:{followerId}` để user thấy ngay nội dung mới.

---

## 5. Đặc Tả 5 REST API Của Module `feed`

| # | Method & Path | Quyền | Query / Body | Response | Nghiệp vụ chính |
|---|---|---|---|---|---|
| 1 | `GET /api/v1/feed/home` | Authenticated | `?cursor=&limit=15` | `CursorPageResult<FeedItemResponse>` | Hybrid Fan-out (Push + Celebrity Pull Merge) + Ranking (`HOME_RANKED`) + Post-Filter Block/Mute/Deleted + Cold Start Fallback nếu rỗng. |
| 2 | `GET /api/v1/feed/following` | Authenticated | `?cursor=&limit=15` | `CursorPageResult<FeedItemResponse>` | Tab *"Following"* thuần thời gian thực (`createdAt DESC`), không trộn bài gợi ý. |
| 3 | `GET /api/v1/feed/reels` | Authenticated | `?cursor=&limit=10` | `CursorPageResult<FeedItemResponse>` | Luồng video Reels công khai, loại trừ video đã xem (`feed:seen`) & người bị Block/Mute. |
| 4 | `GET /api/v1/feed/explore` | Authenticated | `?cursor=&limit=24` | `CursorPageResult<FeedItemResponse>` | Lưới khám phá các bài viết công khai nổi bật (tuyệt đối không lộ bài của tài khoản Private!). |
| 5 | `POST /api/v1/feed/seen` | Authenticated | `MarkSeenItemsRequest` (`List<UUID> postIds`) | `Void` | Client gửi lô `postIds` đã hiển thị trên viewport > 1.5s để tránh lặp lại. |

---

## 6. Sơ Đồ Tuần Tự (`sequenceDiagram`) Đọc Home Feed Hybrid Fan-out & Post-Filtering

```mermaid
sequenceDiagram
    participant Client
    participant Ctrl as FeedController
    participant Svc as HomeFeedService
    participant Social as ISocialGraphFacade
    participant Redis as IFeedTimelineStore
    participant PostApi as IPostQueryFacade
    participant Scorer as IFeedRankingScorer

    Client->>Ctrl: GET /api/v1/feed/home?cursor=...&limit=15
    Ctrl->>Svc: getHomeFeed(viewerId, HOME_RANKED, cursor, 15)
    Svc->>Social: getFilterSetForViewer(viewerId) & getFollowedCelebrityIds(viewerId)
    Svc->>Redis: fetchTimelinePostIds(viewerId, cursorScore, 45)
    Svc->>Redis: fetchCelebrityOutboxPostIds(celebrityIds, cursorScore, 20)
    Svc->>Svc: Hợp nhất + loại trùng candidatePostIds (lấy dư 3x để bù bài bị lọc)
    alt Danh sách ứng viên rỗng (User mới chưa follow ai - Cold Start)
        Svc->>Redis: fetchExploreTrendingPostIds(0, 30)
    end
    Svc->>PostApi: hydrateVisiblePosts(viewerId, candidatePostIds)
    Note right of PostApi: Tự lọc bài đã xóa/Archive, bài Private, tác giả bị Block/Mute!
    PostApi-->>Svc: List~PostHydratedCardView~ (dữ liệu mới nhất + likes/comments/author)
    Svc->>Scorer: score & sort visible cards -> cắt đúng limit 15 + tạo nextCursor
    Svc-->>Client: 200 OK CursorPageResult~FeedItemResponse~
```
