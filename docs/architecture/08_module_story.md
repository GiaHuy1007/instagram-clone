# 08. Module `story` — Story 24 Giờ, Close Friends, Stickers, Lượt Xem & Highlights

> [!IMPORTANT]
> Module `story` giải quyết 4 bài toán đặc thù nhất của Instagram Stories: (1) **Hết hạn chính xác sau 24 giờ** nhưng vẫn sống trong **Highlights**, (2) **Hiển thị thanh Story Ring siêu tốc** phân biệt vòng cầu vồng chưa xem / vòng xanh lá *Close Friends* / vòng xám đã xem trên **Redis**, (3) **Chống rò rỉ quyền Close Friends** ngay cả khi đã lưu vào Highlight, và (4) **Khử trùng lặp bão ghi lượt xem Story** trên **MongoDB**.

---

## 1. Cây Thư Mục Riêng Của Module `story`

```text
cntt.dev.backend.story/
├── api/                                                    # CONTRACT CÔNG KHAI CHO PROFILE & FEED
│   ├── [I] IStoryRingFacade.java
│   └── [R] UserStoryRingView.java
├── event/
│   ├── [A] BaseStoryEvent.java
│   ├── [C] StoryPublishedEvent.java
│   ├── [C] StoryLikedEvent.java
│   └── [C] StoryMentionedEvent.java
└── internal/
    ├── cache/
    │   ├── [I] IStoryRingCacheStore.java
    │   └── [C] RedisStoryRingCacheStore.java
    ├── config/
    │   └── [C] StorySecurityRouteProvider.java
    ├── controller/
    │   ├── [C] StoryController.java
    │   ├── [C] StoryInteractionController.java
    │   └── [C] StoryHighlightController.java
    ├── document/                                           # MONGODB 8 (HIGH-WRITE STORY VIEWS & POLLS)
    │   ├── [C] StoryViewDocument.java
    │   └── [C] StoryStickerResponseDocument.java
    ├── dto/
    │   ├── [R] PublishStoryRequest.java
    │   ├── [R] StoryStickerRequest.java
    │   ├── [R] VoteStickerRequest.java
    │   ├── [R] CreateHighlightRequest.java
    │   ├── [R] UpdateHighlightRequest.java
    │   ├── [R] StoryTrayItemResponse.java
    │   ├── [R] StoryItemResponse.java
    │   ├── [R] StoryViewerResponse.java
    │   └── [R] StoryHighlightResponse.java
    ├── entity/                                             # POSTGRESQL 18
    │   ├── [C] StoryEntity.java
    │   ├── [C] StoryStickerEntity.java
    │   ├── [C] StoryHighlightEntity.java
    │   ├── [C] StoryHighlightItemEntity.java
    │   ├── [R] StoryHighlightItemId.java
    │   ├── [E] StoryAudience.java
    │   ├── [E] StoryRingState.java
    │   └── [E] StickerType.java
    ├── exception/
    │   ├── [E] StoryErrorCode.java
    │   ├── [A] StoryDomainException.java
    │   ├── [C] StoryNotFoundException.java
    │   ├── [C] StoryExpiredOrHiddenException.java
    │   └── [C] InvalidStickerPayloadException.java
    ├── policy/
    │   ├── [I] IStoryVisibilityGuard.java
    │   ├── [C] StoryVisibilityGuardImpl.java
    │   ├── [I] IStickerPayloadValidator.java
    │   ├── [C] PollStickerValidator.java
    │   ├── [C] MentionStickerValidator.java
    │   └── [C] LinkStickerValidator.java
    ├── repository/
    │   ├── [I] StoryRepository.java
    │   ├── [I] StoryHighlightRepository.java
    │   ├── [I] StoryViewMongoRepository.java
    │   └── [I] StoryStickerResponseMongoRepository.java
    └── service/
        ├── [I] IStoryUseCase.java
        ├── [C] StoryService.java
        ├── [I] IStoryInteractionUseCase.java
        ├── [C] StoryInteractionService.java
        ├── [I] IStoryHighlightUseCase.java
        ├── [C] StoryHighlightService.java
        └── [C] StoryRingFacadeAdapter.java
```

---

## 2. Phân Tích Thiết Kế SOLID & Giải Thích Toàn Bộ 53 Class/Interface Trong `story`

### 2.1. Tổng Quan Thiết Kế SOLID Của Module `story`

- **SRP**: Tách thành **3 UseCase & Controller** độc lập theo vòng đời: Đăng/Xem Story 24h & Tray (`StoryService`), Tương tác View/Like/Sticker trên MongoDB (`StoryInteractionService`) và Quản lý Highlights trên Profile (`StoryHighlightService`).
- **OCP**: `IStickerPayloadValidator` (`PollStickerValidator`, `MentionStickerValidator`, `LinkStickerValidator`) cho phép bổ sung các loại sticker mới (*Quiz*, *Slider*, *Countdown*, *Add Yours*) bằng cách thêm bean mới mà không sửa `StoryService`.
- **ISP**: `story.api` chỉ công khai `IStoryRingFacade` trả `UserStoryRingView` tối gọn cho `user` (avatar profile) và `feed` (avatar tác giả) tô màu vòng tròn Story mà không phơi bày chi tiết nội bộ.
- **DIP & Bảo mật realtime**: `IStoryVisibilityGuard` dùng chung ở cả Story 24h, Archive và Highlights, luôn gọi `ISocialVisibilityFacade.isCloseFriendOf(...)` tại thời điểm xem để chống rò rỉ Story Bạn thân khi đã gỡ khỏi danh sách.

### 2.2. Giải Thích Chi Tiết Từng Package & File (53/53)

#### `story.api` — Public Contract Cho `user` & `feed` (2 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `IStoryRingFacade` | `[I]` Interface | **ISP + DIP** | Facade gọn nhẹ truy vấn hàng loạt trạng thái vòng tròn Story (`getStoryRingStates(viewerId, ownerIds)`) để hiển thị viền avatar cầu vồng/xanh lá/xám ở Profile và Feed. |
| `UserStoryRingView` | `[R]` Record | **SRP** | View trả về cho mỗi `ownerId` gồm `StoryRingState state` (`UNSEEN_CLOSE_FRIENDS`, `UNSEEN_STANDARD`, `SEEN`, `NONE`) và `latestStoryAt`. |

#### `story.event` — Domain Events Phát Qua Outbox → Kafka (4 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `BaseStoryEvent` | `[A]` Abstract | **LSP + DRY** | Kế thừa `BaseDomainEvent`, gắn sẵn `aggregateType = "STORY"`, `storyId`, `authorId` và định tuyến topic Kafka Story. |
| `StoryPublishedEvent` | `[C]` Class | **OCP** | Phát khi đăng Story mới (kèm `audience` và `expiresAt`) phục vụ đồng bộ thông báo/analytics. |
| `StoryLikedEvent` | `[C]` Class | **OCP** | Phát khi người xem bấm tim Story để `notification` gửi thông báo cho tác giả. |
| `StoryMentionedEvent` | `[C]` Class | **OCP** | Phát khi tác giả gắn Mention Sticker cho người khác để `notification` báo và `chat` tạo tin nhắn thẻ chia sẻ Story vào DM. |

#### `story.internal.cache` (2 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `IStoryRingCacheStore` | `[I]` Interface | **DIP** | Hợp đồng quản lý trạng thái Story đang sống 24h và mốc đã xem cuối của từng người dùng với độ trễ siêu thấp. |
| `RedisStoryRingCacheStore` | `[C]` Class | **SRP + DIP** | Thực thi trên Redis bằng `story:active:{ownerId}` (`ZSET` lưu `{storyId}:{audience}` theo timestamp, TTL 24h) và `story:seen:{viewerId}` (`HASH` lưu `lastSeenStoryEpochMs`, TTL 25h), dựng toàn bộ Story Tray cho 500 bạn bè chỉ trong 1 pipeline. |

#### `story.internal.config` (1 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `StorySecurityRouteProvider` | `[C]` Class | **OCP** | Thực thi `ISecurityRouteProvider`: bảo vệ toàn bộ endpoint Story, Tray, Archive, tương tác và Highlights ở mức Authenticated. |

#### `story.internal.controller` (3 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `StoryController` | `[C]` Class | **SRP** | REST Controller (`/api/v1/stories/**`, `/api/v1/users/{id}/stories`) xử lý đăng Story 24h, lấy thanh Story Tray, xem Story active của 1 user, xem Archive của chính mình và xóa Story. |
| `StoryInteractionController` | `[C]` Class | **SRP** | REST Controller (`/api/v1/stories/{id}/view|like|stickers|viewers`) xử lý đánh dấu đã xem, bấm/bỏ tim, bình chọn/trả lời sticker và xem danh sách người đã xem Story. |
| `StoryHighlightController` | `[C]` Class | **SRP** | REST Controller (`/api/v1/story-highlights/**`, `/api/v1/users/{id}/story-highlights`) xử lý tạo, cập nhật, xóa và xem các mục Story Highlight ghim trên trang cá nhân. |

#### `story.internal.document` — MongoDB 8 High-Write Collections (2 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `StoryViewDocument` | `[C]` Class | **SRP** | Document MongoDB collection `story_views` có unique index `(storyId, viewerId)` phục vụ upsert khử trùng lượt xem, lưu cờ `liked`, `viewedAt`, `likedAt` và sắp xếp danh sách người xem (người bấm tim lên đầu). |
| `StoryStickerResponseDocument` | `[C]` Class | **SRP** | Document MongoDB collection `story_sticker_responses` lưu phiếu bầu Poll (unique `(stickerId, responderId)` chống vote trùng) hoặc câu trả lời Question sticker. |

#### `story.internal.dto` (9 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `PublishStoryRequest` | `[R]` Record | **SRP** | Request đăng Story gồm `mediaId` (ảnh hoặc video ≤ 60s), `StoryAudience` (`STANDARD`/`CLOSE_FRIENDS`), cờ `repliesAllowed` và danh sách `StoryStickerRequest`. |
| `StoryStickerRequest` | `[R]` Record | **SRP** | Request mô tả một sticker gắn trên Story gồm `StickerType`, vị trí chuẩn hóa `(xCoord, yCoord)`, `scale`, `rotation` và `Map<String, Object> payload`. |
| `VoteStickerRequest` | `[R]` Record | **SRP** | Request tương tác sticker từ người xem (chỉ số lựa chọn `optionIndex` cho Poll hoặc chuỗi `answerText` cho Question). |
| `CreateHighlightRequest` | `[R]` Record | **SRP** | Request tạo mục Highlight mới gồm `title` (≤ 30 ký tự), `coverMediaId` tùy chọn và danh sách `storyIds` chọn từ Archive của chính mình. |
| `UpdateHighlightRequest` | `[R]` Record | **SRP** | Request chỉnh sửa tên, ảnh bìa, thứ tự hiển thị hoặc thêm/gỡ Story khỏi một Highlight sẵn có. |
| `StoryTrayItemResponse` | `[R]` Record | **SRP** | Một vòng tròn tác giả trên thanh Story Tray đầu Home Feed gồm tác giả rút gọn, `StoryRingState`, `latestStoryAt` và tổng số Story đang hoạt động. |
| `StoryItemResponse` | `[R]` Record | **SRP** | Chi tiết một khung Story đang phát gồm `storyId`, media variants, `audience`, danh sách stickers (kèm tỷ lệ phần trăm Poll nếu đã bình chọn), `viewedByMe`, `likedByMe`, `expiresAt`. |
| `StoryViewerResponse` | `[R]` Record | **SRP** | Một dòng trong danh sách người đã xem (chỉ hiển thị cho tác giả) gồm thông tin người xem, thời điểm `viewedAt` và cờ `liked`. |
| `StoryHighlightResponse` | `[R]` Record | **SRP** | Thẻ một mục Story Highlight trên trang cá nhân (`id`, `title`, `coverUrl`, `displayOrder`, `itemsCount`). |

#### `story.internal.entity` — PostgreSQL 18 Entities, Composite Key & Enums (8 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `StoryEntity` | `[C]` Class | **SRP** | Aggregate root bảng `stories`: lưu `authorId`, `mediaId`, `audience`, `repliesAllowed`, `viewsCount`, `likesCount`, `createdAt`, `expiresAt` (`createdAt + 24h`) và `deletedAt` (quá 24h vẫn lưu để dùng trong Archive & Highlights). |
| `StoryStickerEntity` | `[C]` Class | **SRP** | Entity bảng `story_stickers`: lưu loại sticker, tọa độ/tỉ lệ/góc xoay và cột `payload` kiểu JSONB lưu dữ liệu đặc thù từng loại sticker. |
| `StoryHighlightEntity` | `[C]` Class | **SRP** | Entity bảng `story_highlights`: lưu mục Highlight ghim vĩnh viễn trên trang cá nhân (`ownerId`, `title`, `coverMediaId`, `displayOrder`). |
| `StoryHighlightItemEntity` | `[C]` Class | **SRP** | Entity bảng nối `story_highlight_items` ghim một `StoryEntity` vào một `StoryHighlightEntity` kèm `displayOrder` và `addedAt`. |
| `StoryHighlightItemId` | `[R]` Record | **SRP** | `@Embeddable` khóa chính phức hợp `(highlightId, storyId)` tránh ghim trùng 1 Story 2 lần vào cùng Highlight. |
| `StoryAudience` | `[E]` Enum | **SRP** | Phạm vi đối tượng xem Story: `STANDARD` (mọi người được phép xem tài khoản) hoặc `CLOSE_FRIENDS` (chỉ vòng xanh lá Bạn thân). |
| `StoryRingState` | `[E]` Enum | **SRP** | Trạng thái hiển thị vòng tròn quanh avatar theo mức ưu tiên: `UNSEEN_CLOSE_FRIENDS` > `UNSEEN_STANDARD` > `SEEN` > `NONE`. |
| `StickerType` | `[E]` Enum | **SRP** | Các loại sticker tương tác hỗ trợ: `MENTION`, `LINK`, `LOCATION`, `HASHTAG`, `POLL`, `QUESTION`. |

#### `story.internal.exception` (5 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `StoryErrorCode` | `[E]` Enum | **OCP** | Thực thi `IErrorCode` khai báo toàn bộ mã lỗi module `story` (`STORY_NOT_FOUND`, `STORY_EXPIRED_OR_HIDDEN`, `STORY_INVALID_STICKER`, `STORY_HIGHLIGHT_NOT_FOUND`...). |
| `StoryDomainException` | `[A]` Abstract | **LSP + OCP** | Exception nền của module `story` kế thừa `BaseDomainException`. |
| `StoryNotFoundException` | `[C]` Class | **LSP** | Ném `404` khi Story hoặc Highlight không tồn tại / đã bị xóa. |
| `StoryExpiredOrHiddenException` | `[C]` Class | **LSP** | Ném `403 / 410` khi Story đã quá 24h (không truy cập qua Highlight) hoặc viewer không thỏa quyền Private / Close Friends / bị Block. |
| `InvalidStickerPayloadException` | `[C]` Class | **LSP** | Ném `400` khi cấu trúc `payload` JSON của sticker vi phạm ràng buộc (ví dụ Poll có < 2 hoặc > 4 đáp án, Link không phải HTTP/HTTPS hợp lệ, Mention user không tồn tại). |

#### `story.internal.policy` — Kiểm Tra Quyền Xem & Validate Sticker (6 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `IStoryVisibilityGuard` | `[I]` Interface | **SRP + DIP** | Hợp đồng kiểm tra quyền xem một Story (`canViewStory(viewerId, story, viaHighlight)`), tái sử dụng thống nhất ở Story 24h, tương tác và Highlights. |
| `StoryVisibilityGuardImpl` | `[C]` Class | **SRP + DIP** | Thực thi kiểm tra: từ chối nếu đã xóa hoặc quá 24h (khi `viaHighlight = false`), kiểm tra Block 2 chiều & Private qua `ISocialVisibilityFacade`, và nếu `audience == CLOSE_FRIENDS` bắt buộc kiểm tra `isCloseFriendOf` realtime. |
| `IStickerPayloadValidator` | `[I]` Interface | **OCP + Strategy** | Hợp đồng validate `payload` theo từng `StickerType` (`supportedType()`, `validate(Map payload)`). |
| `PollStickerValidator` | `[C]` Class | **OCP + SRP** | Kiểm tra Poll sticker phải có câu hỏi không rỗng và từ 2 đến 4 phương án chọn hợp lệ. |
| `MentionStickerValidator` | `[C]` Class | **OCP + SRP** | Kiểm tra Mention sticker chứa `mentionedUserId` hợp lệ và xác minh quyền `allowMentionsFrom` của người được gắn thẻ. |
| `LinkStickerValidator` | `[C]` Class | **OCP + SRP** | Kiểm tra Link sticker có URL `http://` hoặc `https://` hợp lệ, chặn các scheme nguy hiểm (`javascript:`, `data:`) và kiểm tra độ dài nhãn hiển thị. |

#### `story.internal.repository` — PostgreSQL & MongoDB Repositories (4 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `StoryRepository` | `[I]` Interface | **DIP** | JPA repository bảng `stories`: lấy Story còn hạn 24h theo `authorId`, phân trang Archive của chính chủ và cập nhật nguyên tử `viewsCount`/`likesCount`. |
| `StoryHighlightRepository` | `[I]` Interface | **DIP** | JPA repository bảng `story_highlights`: lấy danh sách Highlight của user theo `displayOrder ASC` và tải kèm `items` + `StoryEntity`. |
| `StoryViewMongoRepository` | `[I]` Interface | **DIP** | MongoDB repository collection `story_views`: upsert nguyên tử khử trùng lượt xem, cập nhật cờ `liked` và truy vấn danh sách người xem phân trang theo `(liked DESC, viewedAt DESC)`. |
| `StoryStickerResponseMongoRepository` | `[I]` Interface | **DIP** | MongoDB repository collection `story_sticker_responses`: lưu phản hồi Poll/Question và tổng hợp kết quả bình chọn theo từng phương án. |

#### `story.internal.service` (7 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `IStoryUseCase` | `[I]` Interface | **ISP + DIP** | UseCase đăng Story, dựng thanh Story Tray, xem Story đang hoạt động của 1 user, xem Archive cá nhân và xóa Story. |
| `StoryService` | `[C]` Class | **SRP** | Thực thi `IStoryUseCase`: gắn media qua `IMediaAssetFacade`, chạy danh sách `IStickerPayloadValidator`, ghi `story:active` lên `IStoryRingCacheStore`, dựng Tray lọc Block/Mute/Close Friends và phát `StoryPublishedEvent`/`StoryMentionedEvent`. |
| `IStoryInteractionUseCase` | `[I]` Interface | **ISP + DIP** | UseCase ghi nhận lượt xem, bấm/bỏ tim, trả lời sticker và xem danh sách người đã xem Story. |
| `StoryInteractionService` | `[C]` Class | **SRP** | Thực thi `IStoryInteractionUseCase`: xác minh quyền qua `IStoryVisibilityGuard`, upsert `StoryViewDocument` (chỉ tăng `viewsCount` khi thực sự là lần xem đầu tiên), cập nhật `story:seen` trên Redis và phát `StoryLikedEvent`. |
| `IStoryHighlightUseCase` | `[I]` Interface | **ISP + DIP** | UseCase tạo, sửa, xóa, liệt kê Highlight và mở xem các Story bên trong một Highlight. |
| `StoryHighlightService` | `[C]` Class | **SRP** | Thực thi `IStoryHighlightUseCase`: xác minh mọi Story đưa vào Highlight thuộc đúng `ownerId`, và khi người khác mở Highlight luôn lọc lại từng Story bằng `IStoryVisibilityGuard(..., viaHighlight = true)` để không lộ Story Close Friends. |
| `StoryRingFacadeAdapter` | `[C]` Class | **ISP + Facade** | Thực thi `IStoryRingFacade`: đọc batch `story:active` và `story:seen` từ `IStoryRingCacheStore`, đối chiếu quyền Close Friends cho `viewerId` và trả về `Map<UUID, UserStoryRingView>` cho `user` và `feed`. |

---

## 3. Sơ Đồ Class UML (`classDiagram`) Của Module `story`

```mermaid
classDiagram
    class IStoryRingFacade {
        <<interface>>
        +getStoryRingStates(UUID viewerId, Set~UUID~ ownerIds) Map~UUID,UserStoryRingView~
    }

    class IStoryUseCase {
        <<interface>>
        +publishStory(UUID authorId, PublishStoryRequest req) StoryItemResponse
        +getStoryTray(UUID viewerId) List~StoryTrayItemResponse~
        +getActiveStoriesByUser(UUID viewerId, UUID ownerId) List~StoryItemResponse~
        +getMyArchivedStories(UUID authorId, String cursor, int limit) CursorPageResult~StoryItemResponse~
        +deleteStory(UUID authorId, UUID storyId) void
    }

    class IStoryInteractionUseCase {
        <<interface>>
        +markStoryViewed(UUID viewerId, UUID storyId) void
        +toggleStoryLike(UUID viewerId, UUID storyId, boolean liked) void
        +respondToSticker(UUID viewerId, UUID storyId, UUID stickerId, VoteStickerRequest req) void
        +listStoryViewers(UUID authorId, UUID storyId, String cursor, int limit) CursorPageResult~StoryViewerResponse~
    }

    class IStoryHighlightUseCase {
        <<interface>>
        +createHighlight(UUID ownerId, CreateHighlightRequest req) StoryHighlightResponse
        +updateHighlight(UUID ownerId, UUID highlightId, UpdateHighlightRequest req) StoryHighlightResponse
        +deleteHighlight(UUID ownerId, UUID highlightId) void
        +listUserHighlights(UUID viewerId, UUID ownerId) List~StoryHighlightResponse~
        +getHighlightStories(UUID viewerId, UUID highlightId) List~StoryItemResponse~
    }

    class IStoryVisibilityGuard {
        <<interface>>
        +canViewStory(UUID viewerId, StoryEntity story, boolean viaHighlight) boolean
    }

    class IStickerPayloadValidator {
        <<interface>>
        +supportedType() StickerType
        +validate(Map payload) void
    }

    class IStoryRingCacheStore {
        <<interface>>
        +registerActiveStory(UUID ownerId, UUID storyId, StoryAudience audience, Instant expiresAt) void
        +markSeenUpTo(UUID viewerId, UUID ownerId, Instant storyCreatedAt) void
        +getActiveMetadataBatch(Set~UUID~ ownerIds) Map
    }

    class StoryController
    class StoryInteractionController
    class StoryHighlightController
    class StorySecurityRouteProvider
    class ISecurityRouteProvider {
        <<interface>>
    }
    class StoryStickerRequest {
        <<record>>
    }
    class StoryRingState {
        <<enumeration>>
        UNSEEN_CLOSE_FRIENDS
        UNSEEN_STANDARD
        SEEN
        NONE
    }
    class StoryRingFacadeAdapter
    class StoryService
    class StoryInteractionService
    class StoryHighlightService
    class StoryVisibilityGuardImpl
    class RedisStoryRingCacheStore
    class PollStickerValidator
    class MentionStickerValidator
    class LinkStickerValidator
    class ISocialVisibilityFacade {
        <<interface>>
    }
    class IMediaAssetFacade {
        <<interface>>
    }

    StoryController --> IStoryUseCase : injects
    StoryController ..> StoryStickerRequest : receives
    StoryInteractionController --> IStoryInteractionUseCase : injects
    StoryHighlightController --> IStoryHighlightUseCase : injects
    StorySecurityRouteProvider ..|> ISecurityRouteProvider : implements (common)
    StoryRingFacadeAdapter ..|> IStoryRingFacade : implements
    StoryRingFacadeAdapter ..> StoryRingState : returns
    StoryService ..|> IStoryUseCase : implements
    StoryInteractionService ..|> IStoryInteractionUseCase : implements
    StoryHighlightService ..|> IStoryHighlightUseCase : implements
    StoryVisibilityGuardImpl ..|> IStoryVisibilityGuard : implements
    RedisStoryRingCacheStore ..|> IStoryRingCacheStore : implements
    PollStickerValidator ..|> IStickerPayloadValidator : implements
    MentionStickerValidator ..|> IStickerPayloadValidator : implements
    LinkStickerValidator ..|> IStickerPayloadValidator : implements
    StoryService --> IStoryVisibilityGuard : injects
    StoryService --> IStoryRingCacheStore : injects
    StoryService o-- IStickerPayloadValidator : injects List
    StoryService ..> IMediaAssetFacade : imports (media.api)
    StoryHighlightService --> IStoryVisibilityGuard : injects
    StoryVisibilityGuardImpl ..> ISocialVisibilityFacade : imports (social.api)
```

### 3.2. Sơ đồ Entities, Documents, Repositories, Events & Exceptions Của Module `story`

```mermaid
classDiagram
    class StoryEntity
    class StoryStickerEntity
    class StoryHighlightEntity
    class StoryHighlightItemEntity
    class StoryHighlightItemId {
        <<record>>
    }
    class StoryViewDocument
    class StoryStickerResponseDocument

    class StoryRepository {
        <<interface>>
    }
    class StoryHighlightRepository {
        <<interface>>
    }
    class StoryViewMongoRepository {
        <<interface>>
    }
    class StoryStickerResponseMongoRepository {
        <<interface>>
    }

    class BaseDomainEvent {
        <<abstract>>
    }
    class BaseStoryEvent {
        <<abstract>>
    }
    class StoryPublishedEvent
    class StoryLikedEvent
    class StoryMentionedEvent

    class BaseDomainException {
        <<abstract>>
    }
    class IErrorCode {
        <<interface>>
    }
    class StoryErrorCode {
        <<enumeration>>
    }
    class StoryDomainException {
        <<abstract>>
    }
    class StoryNotFoundException
    class StoryExpiredOrHiddenException
    class InvalidStickerPayloadException

    StoryEntity "1" *-- "0..*" StoryStickerEntity : owns
    StoryHighlightEntity "1" *-- "0..*" StoryHighlightItemEntity : owns
    StoryHighlightItemEntity *-- StoryHighlightItemId : embeddedId
    StoryHighlightItemEntity --> StoryEntity : references
    StoryRepository ..> StoryEntity : persists
    StoryHighlightRepository ..> StoryHighlightEntity : persists
    StoryViewMongoRepository ..> StoryViewDocument : persists
    StoryStickerResponseMongoRepository ..> StoryStickerResponseDocument : persists
    BaseStoryEvent --|> BaseDomainEvent : extends (common)
    StoryPublishedEvent --|> BaseStoryEvent : extends
    StoryLikedEvent --|> BaseStoryEvent : extends
    StoryMentionedEvent --|> BaseStoryEvent : extends
    StoryDomainException --|> BaseDomainException : extends (common)
    StoryNotFoundException --|> StoryDomainException : extends
    StoryExpiredOrHiddenException --|> StoryDomainException : extends
    InvalidStickerPayloadException --|> StoryDomainException : extends
    StoryErrorCode ..|> IErrorCode : implements (common)
    StoryDomainException --> StoryErrorCode : uses
```

### 3.3. Sơ đồ API Views, Request/Response DTOs & Domain Enums Của Module `story`

```mermaid
classDiagram
    class UserStoryRingView {
        <<record>>
    }
    class PublishStoryRequest {
        <<record>>
    }
    class VoteStickerRequest {
        <<record>>
    }
    class CreateHighlightRequest {
        <<record>>
    }
    class UpdateHighlightRequest {
        <<record>>
    }
    class StoryTrayItemResponse {
        <<record>>
    }
    class StoryItemResponse {
        <<record>>
    }
    class StoryViewerResponse {
        <<record>>
    }
    class StoryHighlightResponse {
        <<record>>
    }
    class StoryAudience {
        <<enumeration>>
    }
    class StickerType {
        <<enumeration>>
    }

    IStoryRingFacade ..> UserStoryRingView : returns
    StoryController ..> PublishStoryRequest : receives
    StoryController ..> StoryTrayItemResponse : returns
    StoryController ..> StoryItemResponse : returns
    StoryInteractionController ..> VoteStickerRequest : receives
    StoryInteractionController ..> StoryViewerResponse : returns
    StoryHighlightController ..> CreateHighlightRequest : receives
    StoryHighlightController ..> UpdateHighlightRequest : receives
    StoryHighlightController ..> StoryHighlightResponse : returns
    StoryEntity --> StoryAudience : uses
    StoryStickerEntity --> StickerType : uses
```

---

## 4. Database Schema (PostgreSQL 4 Bảng + MongoDB + Redis Story Ring)

### 4.1. PostgreSQL ERD (`V7__stories_and_highlights_init.sql`)

```mermaid
erDiagram
    STORIES ||--o{ STORY_STICKERS : "contains"
    STORY_HIGHLIGHTS ||--o{ STORY_HIGHLIGHT_ITEMS : "pins"
    STORIES ||--o{ STORY_HIGHLIGHT_ITEMS : "featured_in"

    STORIES {
        uuid id PK "UUIDv7"
        uuid author_id "indexed"
        uuid media_id "ref media_assets.id (IMAGE or VIDEO <= 60s)"
        varchar audience "STANDARD, CLOSE_FRIENDS"
        boolean replies_allowed "not null, default true"
        int views_count "not null, default 0"
        int likes_count "not null, default 0"
        timestamptz created_at "not null"
        timestamptz expires_at "not null, created_at + 24h"
        timestamptz deleted_at "nullable"
    }

    STORY_STICKERS {
        uuid id PK "UUIDv7"
        uuid story_id FK "FK -> stories.id ON DELETE CASCADE"
        varchar sticker_type "MENTION, LINK, LOCATION, HASHTAG, POLL, QUESTION"
        float x_coord "0.0..1.0"
        float y_coord "0.0..1.0"
        float scale "default 1.0"
        float rotation "default 0.0"
        jsonb payload "type-specific structured data"
    }

    STORY_HIGHLIGHTS {
        uuid id PK "UUIDv7"
        uuid owner_id "indexed"
        varchar title "len 30, not null"
        uuid cover_media_id "nullable"
        smallint display_order "not null"
        timestamptz created_at "not null"
        timestamptz updated_at "not null"
    }

    STORY_HIGHLIGHT_ITEMS {
        uuid highlight_id PK "FK -> story_highlights.id ON DELETE CASCADE"
        uuid story_id PK "FK -> stories.id ON DELETE CASCADE"
        smallint display_order "not null"
        timestamptz added_at "not null"
    }
```

### 4.2. MongoDB Collections & Redis Story Ring Keys

- **MongoDB `story_views`**:
  - Fields: `_id`, `storyId`, `storyAuthorId`, `viewerId`, `liked` (boolean), `viewedAt`, `likedAt`.
  - Unique Index `{ storyId: 1, viewerId: 1 }` → **Upsert nguyên tử** (`$setOnInsert: { viewedAt }`), chỉ cộng `views_count` khi là bản ghi mới (`upsertedId != null`), chống 1 người mở lại 10 lần thành 10 lượt xem!
  - Index truy vấn danh sách người xem cho chủ Story: `{ storyId: 1, liked: -1, viewedAt: -1 }`.
- **MongoDB `story_sticker_responses`**: lưu phiếu bầu Poll (`unique { stickerId: 1, responderId: 1 }`) hoặc câu trả lời Question sticker.
- **Redis Keys cho thanh Story Ring siêu tốc**:
  - `story:active:{ownerId}` (`ZSET`): `member = "{storyId}:{audience}"`, `score = createdAtEpochMs`, TTL tự động cập nhật theo Story mới nhất (`24h`).
  - `story:seen:{viewerId}` (`HASH`): `field = ownerId`, `value = lastSeenStoryEpochMs`, TTL 25 giờ → chỉ cần **1 lần `HGETALL` + pipeline `ZRANGEBYSCORE`** để tô màu vòng tròn Unseen / Close Friends / Seen cho toàn bộ 500 bạn bè!

---

## 5. Đặc Tả 13 REST API Của Module `story`

| # | Method & Path | Quyền | Nghiệp vụ chính |
|---|---|---|---|
| 1 | `POST /api/v1/stories` | Authenticated | Đăng Story 24h (`mediaId`, `audience: STANDARD|CLOSE_FRIENDS`, `stickers[]`). |
| 2 | `GET /api/v1/stories/tray` | Authenticated | Lấy thanh Story ở đầu Home Feed: sắp xếp Story chưa xem (Close Friends / thân thiết lên đầu) → đã xem (xám), tự lọc người bị Mute Stories & Block. |
| 3 | `GET /api/v1/users/{userId}/stories` | Authenticated | Lấy danh sách Story còn hạn 24h của 1 user (lọc quyền Private & Close Friends). |
| 4 | `GET /api/v1/stories/archive` | Authenticated | Kho lưu trữ toàn bộ Story cũ (quá 24h) của chính mình để tạo Highlights. |
| 5 | `DELETE /api/v1/stories/{storyId}` | Authenticated (Author) | Xóa Story (xóa luôn khỏi Redis `story:active` và Highlight items). |
| 6 | `POST /api/v1/stories/{storyId}/view` | Authenticated | Đánh dấu đã xem (Upsert MongoDB khử trùng + cập nhật `story:seen` trên Redis). |
| 7 | `POST /api/v1/stories/{storyId}/like` & `DELETE .../like` | Authenticated | Bấm tim / bỏ tim Story (bắn `StoryLikedEvent` cho tác giả). |
| 8 | `POST /api/v1/stories/{storyId}/stickers/{stickerId}/respond` | Authenticated | Bình chọn Poll hoặc trả lời Question sticker. |
| 9 | `GET /api/v1/stories/{storyId}/viewers` | Authenticated (Author) | Danh sách người đã xem Story (ai bấm tim lên đầu + cursor pagination). |
| 10 | `POST /api/v1/story-highlights` | Authenticated | Tạo 1 mục Story Highlight trên Profile (chọn từ Story Archive của chính mình). |
| 11 | `PATCH /api/v1/story-highlights/{highlightId}` | Authenticated (Owner) | Đổi tên, ảnh bìa, thêm/xóa Story trong Highlight. |
| 12 | `DELETE /api/v1/story-highlights/{highlightId}` | Authenticated (Owner) | Xóa Highlight (không xóa bản gốc trong Archive). |
| 13 | `GET /api/v1/users/{userId}/story-highlights` & `GET /api/v1/story-highlights/{highlightId}` | Authenticated | Xem danh sách Highlight & chi tiết các Story bên trong (vẫn lọc realtime `CLOSE_FRIENDS`!). |

---

## 6. Sơ Đồ Tuần Tự (`sequenceDiagram`) Dựng Thanh Story Tray Siêu Tốc

```mermaid
sequenceDiagram
    participant Client
    participant Ctrl as StoryController
    participant Svc as StoryService
    participant Social as ISocialGraphFacade
    participant Cache as IStoryRingCacheStore (Redis)
    participant UserQ as IUserQueryFacade

    Client->>Ctrl: GET /api/v1/stories/tray
    Ctrl->>Svc: getStoryTray(viewerId)
    Svc->>Social: getFollowingIds(viewerId) & getFilterSetForViewer(viewerId)
    Note right of Svc: Loại bỏ các userId bị Block hoặc Mute Stories
    Svc->>Cache: Pipeline ZRANGEBYSCORE story:active:{id} (từ now-24h) & HGETALL story:seen:{viewerId}
    Cache-->>Svc: Active stories + lastSeen timestamps
    Svc->>Svc: Lọc story CLOSE_FRIENDS (kiểm tra viewerId thuộc close_friends của từng owner)
    Svc->>Svc: Tính StoryRingState (UNSEEN_CLOSE_FRIENDS > UNSEEN_STANDARD > SEEN) & sắp xếp
    Svc->>UserQ: getSummariesByIds(activeOwnerIds)
    UserQ-->>Svc: Map~UUID,UserSummaryView~
    Svc-->>Client: 200 OK List~StoryTrayItemResponse~
```
