# 07. Module `post` — Bài Viết, Carousel, Reels, Collaborators, Likes, Comments & Saved Collections

> [!IMPORTANT]
> Module `post` áp dụng **Polyglot Persistence chuẩn thực tế**: dữ liệu cốt lõi & quan hệ chặt (`posts`, `post_media_items`, `post_collaborators`, `post_user_tags`, `hashtags`, `post_likes`, `saved_collections`, `saved_posts`) lưu tại **PostgreSQL 18**, trong khi **bình luận & thích bình luận** (`comments`, `comment_likes` ghi lớn & cần lọc Restrict/Pin linh hoạt) lưu tại **MongoDB 8**. Module giải quyết trực tiếp: **Carousel 10 ảnh chống IDOR**, **Đồng tác giả phải Accept**, **Diff Hashtag/Mention khi sửa caption**, **Bình luận 2 cấp có Pin 3 & ẩn Restrict**, và **Lọc quyền riêng tư bài đã lưu**.

---

## 1. Cây Thư Mục Riêng Của Module `post`

```text
cntt.dev.backend.post/
├── api/                                                    # CONTRACT CÔNG KHAI CHO FEED / CHAT / SEARCH
│   ├── [I] IPostQueryFacade.java
│   ├── [R] PostHydratedCardView.java
│   └── [R] PostSharePreviewView.java
├── event/                                                  # SỰ KIỆN PHÁT QUA OUTBOX -> KAFKA
│   ├── [A] BasePostEvent.java
│   ├── [C] PostPublishedEvent.java
│   ├── [C] PostDeletedOrArchivedEvent.java
│   ├── [C] PostLikedEvent.java
│   ├── [C] PostUnlikedEvent.java
│   ├── [C] CommentCreatedEvent.java
│   ├── [C] CommentDeletedEvent.java
│   ├── [C] UserMentionedInPostEvent.java
│   └── [C] CollaboratorInvitedEvent.java
└── internal/
    ├── config/
    │   └── [C] PostSecurityRouteProvider.java
    ├── controller/
    │   ├── [C] PostController.java
    │   ├── [C] PostCollaboratorController.java
    │   ├── [C] PostLikeController.java
    │   ├── [C] CommentController.java
    │   ├── [C] SavedCollectionController.java
    │   └── [C] HashtagController.java
    ├── counter/
    │   ├── [I] IPostEngagementCounterPort.java
    │   └── [C] AtomicSqlPostCounterAdapter.java
    ├── document/                                           # MONGODB 8 (HIGH-WRITE COMMENTS)
    │   ├── [C] CommentDocument.java
    │   └── [C] CommentLikeDocument.java
    ├── dto/
    │   ├── [R] CreatePostRequest.java
    │   ├── [R] PostMediaItemRequest.java
    │   ├── [R] PhotoUserTagRequest.java
    │   ├── [R] UpdatePostRequest.java
    │   ├── [R] CreateCommentRequest.java
    │   ├── [R] CreateCollectionRequest.java
    │   ├── [R] PostDetailResponse.java
    │   ├── [R] CommentResponse.java
    │   ├── [R] SavedCollectionResponse.java
    │   └── [R] HashtagSummaryResponse.java
    ├── entity/                                             # POSTGRESQL 18 (ACID CORE)
    │   ├── [C] PostEntity.java
    │   ├── [C] PostMediaItemEntity.java
    │   ├── [C] PostCollaboratorEntity.java
    │   ├── [R] PostCollaboratorId.java
    │   ├── [C] PostUserTagEntity.java
    │   ├── [C] HashtagEntity.java
    │   ├── [C] PostHashtagEntity.java
    │   ├── [R] PostHashtagId.java
    │   ├── [C] PostLikeEntity.java
    │   ├── [R] PostLikeId.java
    │   ├── [C] SavedCollectionEntity.java
    │   ├── [C] SavedPostEntity.java
    │   ├── [R] SavedPostId.java
    │   ├── [E] PostType.java
    │   ├── [E] PostStatus.java
    │   └── [E] CollaboratorStatus.java
    ├── exception/
    │   ├── [E] PostErrorCode.java
    │   ├── [A] PostDomainException.java
    │   ├── [C] PostNotFoundException.java
    │   ├── [C] PostAccessDeniedException.java
    │   ├── [C] CommentsDisabledException.java
    │   ├── [C] MaxPinnedCommentsExceededException.java
    │   └── [C] InvalidPostMediaException.java
    ├── parser/
    │   ├── [I] ICaptionEntityExtractor.java
    │   ├── [R] ExtractedCaptionEntities.java
    │   └── [C] RegexCaptionEntityExtractor.java
    ├── policy/
    │   ├── [I] IPostVisibilityGuard.java
    │   ├── [I] ICommentPermissionPolicy.java
    │   ├── [C] PostVisibilityGuardImpl.java
    │   └── [C] CommentPermissionPolicyImpl.java
    ├── repository/
    │   ├── [I] PostRepository.java
    │   ├── [I] PostCollaboratorRepository.java
    │   ├── [I] HashtagRepository.java
    │   ├── [I] PostHashtagRepository.java
    │   ├── [I] PostLikeRepository.java
    │   ├── [I] SavedCollectionRepository.java
    │   ├── [I] SavedPostRepository.java
    │   ├── [I] CommentMongoRepository.java
    │   └── [I] CommentLikeMongoRepository.java
    └── service/
        ├── [I] IPostLifecycleUseCase.java
        ├── [C] PostLifecycleService.java
        ├── [I] IPostInteractionUseCase.java
        ├── [C] PostInteractionService.java
        ├── [I] ICommentUseCase.java
        ├── [C] CommentService.java
        ├── [I] ISavedCollectionUseCase.java
        ├── [C] SavedCollectionService.java
        └── [C] PostQueryFacadeAdapter.java
```

---

## 2. Phân Tích Thiết Kế SOLID & Giải Thích Toàn Bộ 81 Class/Interface Trong `post`

### 2.1. Tổng Quan Thiết Kế SOLID Của Module `post`

- **SRP + ISP**: Tách **4 UseCase** (`IPostLifecycleUseCase`, `IPostInteractionUseCase`, `ICommentUseCase`, `ISavedCollectionUseCase`) và **6 Controller** chuyên biệt; tách riêng lớp bóc tách caption (`ICaptionEntityExtractor`), kiểm tra hiển thị (`IPostVisibilityGuard`) và luật bình luận (`ICommentPermissionPolicy`).
- **OCP + DIP**: `IPostEngagementCounterPort` dùng `AtomicSqlPostCounterAdapter` ở V1 (`GREATEST(0, count + delta)`) và dễ nâng cấp sang `RedisWriteBehindPostCounterAdapter` khi gặp bài viral mà không sửa một dòng trong các service tương tác.
- **Polyglot Persistence**: Giữ lõi ACID (`posts`, `post_media_items`, `post_likes`, `saved_posts`, `hashtags`) trên PostgreSQL 18 và tách nhánh bình luận ghi lớn (`comments`, `comment_likes`) sang MongoDB 8 phía sau các repository chuyên biệt.

### 2.2. Giải Thích Chi Tiết Từng Package & File (81/81)

#### `post.api` — Public Contract Cho `feed`, `chat`, `search` (3 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `IPostQueryFacade` | `[I]` Interface | **ISP + DIP** | Facade chỉ-đọc cho `feed` và `chat`: hydrate hàng loạt danh sách `postIds` có lọc quyền xem (`hydrateVisiblePosts`), lấy thẻ xem trước chia sẻ vào DM (`getSharePreview`) và truy vấn bài gần đây của tập tác giả (dùng cho celebrity pull-on-read trên Feed). |
| `PostHydratedCardView` | `[R]` Record | **SRP** | Ảnh chụp đầy đủ một thẻ bài viết đã hydrate cho Feed (thông tin bài, media variants, tác giả + collaborator đã accept, số like đã xét cờ `hideLikeCount`, trạng thái `likedByMe`/`savedByMe`). |
| `PostSharePreviewView` | `[R]` Record | **SRP** | Thẻ xem trước gọn nhẹ (`postId`, `authorUsername`, `thumbnailUrl`, `captionExcerpt`, `postType`, `available`) dùng để nhúng khi chia sẻ bài viết vào tin nhắn Direct (`chat`). |

#### `post.event` — Domain Events Phát Qua Outbox → Kafka (9 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `BasePostEvent` | `[A]` Abstract | **LSP + DRY** | Kế thừa `BaseDomainEvent`, gắn sẵn `aggregateType = "POST"`, `postId`, `authorId` và định tuyến topic Kafka bài viết. |
| `PostPublishedEvent` | `[C]` Class | **OCP** | Phát khi đăng bài viết/Carousel/Reel mới (kèm danh sách hashtags, mentions, collaborators) để `feed` chạy fan-out và `notification` gửi thông báo. |
| `PostDeletedOrArchivedEvent` | `[C]` Class | **OCP** | Phát khi bài viết bị xóa mềm hoặc đưa vào kho lưu trữ (`ARCHIVED`) để `feed` rút bài khỏi timeline và `media` dọn tài nguyên khi cần. |
| `PostLikedEvent` | `[C]` Class | **OCP** | Phát khi người dùng thích bài viết để `notification` gom nhóm thông báo *"A, B và N người khác đã thích bài viết của bạn"*. |
| `PostUnlikedEvent` | `[C]` Class | **OCP** | Phát khi bỏ thích bài viết để `notification` rút lại hoặc cập nhật nhóm thông báo thích nếu cần. |
| `CommentCreatedEvent` | `[C]` Class | **OCP** | Phát khi có bình luận mới (kèm cờ `restrictedPendingApproval` để không gửi thông báo nếu tác giả đang bị chủ bài Restrict). |
| `CommentDeletedEvent` | `[C]` Class | **OCP** | Phát khi bình luận bị xóa để đồng bộ dọn thông báo liên quan. |
| `UserMentionedInPostEvent` | `[C]` Class | **OCP** | Phát cho các `@username` được nhắc trong caption (khi sửa caption chỉ phát cho **diff người mới được thêm**, tránh spam nhắc lại). |
| `CollaboratorInvitedEvent` | `[C]` Class | **OCP** | Phát khi tác giả mời đồng tác giả (`POST_COLLABORATORS` trạng thái `PENDING`) để `notification` gửi lời mời chấp nhận. |

#### `post.internal.config` (1 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `PostSecurityRouteProvider` | `[C]` Class | **OCP** | Thực thi `ISecurityRouteProvider`: mở endpoint đọc công khai (nếu cho phép xem bài/hashtag public) và khóa toàn bộ endpoint tạo/sửa/xóa/like/comment/save ở mức Authenticated. |

#### `post.internal.controller` (6 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `PostController` | `[C]` Class | **SRP** | REST Controller (`/api/v1/posts/**`, `/api/v1/users/{id}/posts|reels|tagged`) xử lý đăng bài kèm `Idempotency-Key`, xem chi tiết, sửa caption/cài đặt, archive/unarchive, xóa mềm và lưới bài trên profile. |
| `PostCollaboratorController` | `[C]` Class | **SRP** | REST Controller (`/api/v1/posts/{postId}/collaborators/**`) xử lý chấp nhận (`accept`) hoặc từ chối (`decline`) lời mời đồng tác giả. |
| `PostLikeController` | `[C]` Class | **SRP** | REST Controller (`/api/v1/posts/{postId}/likes`) xử lý thích, bỏ thích và phân trang danh sách người đã thích bài viết. |
| `CommentController` | `[C]` Class | **SRP** | REST Controller (`/api/v1/posts/{postId}/comments/**`, `/api/v1/comments/{id}/likes`) phục vụ viết comment/reply 2 cấp, xem danh sách, xóa, ghim/bỏ ghim (tối đa 3), duyệt comment bị Restrict và like comment. |
| `SavedCollectionController` | `[C]` Class | **SRP** | REST Controller (`/api/v1/saved-collections/**`, `/api/v1/posts/{id}/save`) xử lý tạo bộ sưu tập, lưu/bỏ lưu bài viết và xem bài đã lưu (tự lọc quyền riêng tư). |
| `HashtagController` | `[C]` Class | **SRP** | REST Controller (`/api/v1/hashtags/**`) xử lý xem bài viết công khai theo `#hashtag` (`top`/`recent`) và tìm kiếm autocomplete hashtag. |

#### `post.internal.counter` (2 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `IPostEngagementCounterPort` | `[I]` Interface | **OCP + DIP** | Port cập nhật delta cho `likesCount`, `commentsCount`, `savesCount`, giúp hoán đổi từ SQL atomic (V1) sang Redis write-behind (V2) mà không đụng tầng Service. |
| `AtomicSqlPostCounterAdapter` | `[C]` Class | **DIP + SRP** | Implementation V1 chạy câu lệnh SQL `UPDATE posts SET ... = GREATEST(0, ... + :delta)` nguyên tử, tránh race condition mất lượt đếm và không bao giờ âm. |

#### `post.internal.document` — MongoDB 8 Collections (2 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `CommentDocument` | `[C]` Class | **SRP** | Document MongoDB collection `comments`: lưu cấu trúc bình luận 2 cấp (`postId`, `authorId`, `rootCommentId`, `replyToUserId`, `content`, `mentions`, `pinned`, `pinnedAt`, `restrictedPendingApproval`, `likesCount`, `repliesCount`, `deleted`). |
| `CommentLikeDocument` | `[C]` Class | **SRP** | Document MongoDB collection `comment_likes` với unique index `(commentId, userId)` đảm bảo mỗi user chỉ like 1 bình luận tối đa một lần. |

#### `post.internal.dto` (10 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `CreatePostRequest` | `[R]` Record | **SRP** | Request đăng bài viết/Carousel/Reel gồm `PostType`, `caption` (≤ 2200 ký tự), `locationName`, `aspectRatio`, danh sách 1–10 `PostMediaItemRequest`, danh sách `collaboratorIds`, `hideLikeCount`, `commentsDisabled`. |
| `PostMediaItemRequest` | `[R]` Record | **SRP** | Mô tả từng slide media trong bài/Carousel gồm `mediaId`, `displayOrder`, `altText` hỗ trợ accessibility và danh sách `PhotoUserTagRequest`. |
| `PhotoUserTagRequest` | `[R]` Record | **SRP** | Tọa độ gắn thẻ người dùng trên ảnh gồm `taggedUserId`, `xCoord` (`0.0..1.0`) và `yCoord` (`0.0..1.0`). |
| `UpdatePostRequest` | `[R]` Record | **SRP** | Request chỉnh sửa bài viết đã đăng (`caption`, `locationName`, `hideLikeCount`, `commentsDisabled`, `altText` của media). |
| `CreateCommentRequest` | `[R]` Record | **SRP** | Request gửi bình luận mới gồm `content` (≤ 2200 ký tự) và `parentCommentId` (tùy chọn; service tự chuẩn hóa về `rootCommentId` cấp 1). |
| `CreateCollectionRequest` | `[R]` Record | **SRP** | Request tạo bộ sưu tập bài đã lưu mới (`name` tối đa 60 ký tự, `coverPostId` tùy chọn). |
| `PostDetailResponse` | `[R]` Record | **SRP** | Response chi tiết bài viết đầy đủ: tác giả, collaborators đã accept, danh sách media + user tags theo thứ tự, caption, location, thống kê (ẩn `likesCount` nếu bật `hideLikeCount` và viewer ≠ author), trạng thái tương tác của viewer. |
| `CommentResponse` | `[R]` Record | **SRP** | Response một bình luận kèm tác giả rút gọn, `pinned`, `likesCount`, `repliesCount`, cờ `likedByMe` và `restrictedPendingApproval` (chỉ hiển thị cho chủ bài). |
| `SavedCollectionResponse` | `[R]` Record | **SRP** | Response bộ sưu tập đã lưu (`id`, `name`, `defaultCollection`, ảnh bìa `coverUrl`, tổng số bài viết). |
| `HashtagSummaryResponse` | `[R]` Record | **SRP** | Response gợi ý/tóm tắt hashtag (`tag`, `postsCount`) trả về cho tìm kiếm autocomplete và trang đầu hashtag. |

#### `post.internal.entity` — PostgreSQL 18 Entities, Composite Keys & Enums (16 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `PostEntity` | `[C]` Class | **SRP + LSP** | Aggregate root bảng `posts` (kế thừa `SoftDeletableEntity`): lưu `authorId`, `idempotencyKey`, `postType`, `status`, `caption`, `locationName`, `aspectRatio`, cờ `hideLikeCount`/`commentsDisabled` và các bộ đếm tương tác. |
| `PostMediaItemEntity` | `[C]` Class | **SRP** | Entity bảng `post_media_items`: ánh xạ từng slide (1–10 item) của bài viết tới `mediaId` của module `media` kèm `displayOrder` và `altText`. |
| `PostCollaboratorEntity` | `[C]` Class | **SRP** | Entity bảng `post_collaborators`: quản lý đồng tác giả của bài viết cùng trạng thái `CollaboratorStatus`, `invitedAt` và `respondedAt`. |
| `PostCollaboratorId` | `[R]` Record | **SRP** | `@Embeddable` khóa chính phức hợp `(postId, collaboratorUserId)` ngăn mời trùng cùng một đồng tác giả. |
| `PostUserTagEntity` | `[C]` Class | **SRP** | Entity bảng `post_user_tags`: lưu người được gắn thẻ trên từng `PostMediaItemEntity` kèm tọa độ `(xCoord, yCoord)` phục vụ tab *Tagged* trên profile. |
| `HashtagEntity` | `[C]` Class | **SRP** | Entity bảng `hashtags`: lưu tên hashtag đã chuẩn hóa chữ thường (`tag` duy nhất) và tổng `postsCount` công khai. |
| `PostHashtagEntity` | `[C]` Class | **SRP** | Entity bảng nối `post_hashtags` liên kết bài viết với các `HashtagEntity` được trích từ caption. |
| `PostHashtagId` | `[R]` Record | **SRP** | `@Embeddable` khóa chính phức hợp `(postId, hashtagId)` của `PostHashtagEntity`. |
| `PostLikeEntity` | `[C]` Class | **SRP** | Entity bảng `post_likes` lưu lịch sử thích bài viết (`createdAt`) chống double-like ở mức DB. |
| `PostLikeId` | `[R]` Record | **SRP** | `@Embeddable` khóa chính phức hợp `(postId, userId)` của `PostLikeEntity`. |
| `SavedCollectionEntity` | `[C]` Class | **SRP** | Entity bảng `saved_collections` đại diện thư mục bookmark của người dùng (`ownerId`, `name`, cờ `isDefault` cho *"All Posts"*, `coverPostId`). |
| `SavedPostEntity` | `[C]` Class | **SRP** | Entity bảng `saved_posts` ghi nhận bài viết được lưu vào bộ sưu tập cụ thể kèm `ownerId` (đánh index kiểm tra `isSavedByViewer` cực nhanh) và `savedAt`. |
| `SavedPostId` | `[R]` Record | **SRP** | `@Embeddable` khóa chính phức hợp `(collectionId, postId)` của `SavedPostEntity`. |
| `PostType` | `[E]` Enum | **SRP** | Loại nội dung đăng tải chuẩn Instagram: `SINGLE_IMAGE`, `CAROUSEL` (2–10 item), `REEL` (video dọc 9:16). |
| `PostStatus` | `[E]` Enum | **SRP** | Vòng đời hiển thị bài viết: `PUBLISHED`, `ARCHIVED` (chỉ chính chủ thấy trong kho lưu trữ), `DELETED`. |
| `CollaboratorStatus` | `[E]` Enum | **SRP** | Trạng thái lời mời đồng tác giả: `PENDING` (chưa hiện lên profile người được mời), `ACCEPTED` (hiện đồng thời trên cả 2 profile), `DECLINED`. |

#### `post.internal.exception` (7 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `PostErrorCode` | `[E]` Enum | **OCP** | Thực thi `IErrorCode` khai báo toàn bộ mã lỗi của module `post` (`POST_NOT_FOUND`, `POST_ACCESS_DENIED`, `POST_COMMENTS_DISABLED`, `POST_MAX_PINNED_COMMENTS`, `POST_INVALID_MEDIA`...). |
| `PostDomainException` | `[A]` Abstract | **LSP + OCP** | Exception nền của module `post` kế thừa `BaseDomainException`. |
| `PostNotFoundException` | `[C]` Class | **LSP** | Ném `404` khi bài viết hoặc bình luận không tồn tại / đã bị xóa. |
| `PostAccessDeniedException` | `[C]` Class | **LSP** | Ném `403` khi viewer không đủ quyền xem/sửa/xóa (bị block 2 chiều, bài của tài khoản Private chưa follow, hoặc không phải chính chủ). |
| `CommentsDisabledException` | `[C]` Class | **LSP** | Ném `403` khi cố đăng bình luận vào bài viết đã tắt tính năng bình luận hoặc không thuộc phạm vi `allowCommentsFrom` của tác giả. |
| `MaxPinnedCommentsExceededException` | `[C]` Class | **LSP** | Ném `400` khi chủ bài viết cố ghim bình luận thứ 4 (vượt trần 3 bình luận ghim chuẩn Instagram). |
| `InvalidPostMediaException` | `[C]` Class | **LSP** | Ném `400` khi vi phạm quy tắc media theo `PostType` (ví dụ Carousel < 2 hoặc > 10 item, Reel không phải video, thiếu media). |

#### `post.internal.parser` — Bóc Tách & Diff Hashtag / Mention (3 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `ICaptionEntityExtractor` | `[I]` Interface | **SRP + DIP** | Hợp đồng trích xuất tập `#hashtag` (chuẩn hóa chữ thường, tối đa 30 tag) và `@username` từ chuỗi caption. |
| `ExtractedCaptionEntities` | `[R]` Record | **SRP** | Kết quả trích xuất gồm `Set<String> hashtags` và `Set<String> mentionedUsernames` kèm tiện ích tính diff khi chỉnh sửa caption. |
| `RegexCaptionEntityExtractor` | `[C]` Class | **SRP + DIP** | Implementation dùng biểu thức chính quy hỗ trợ Unicode trích xuất chính xác `#hashtag` (giới hạn 30 tag) và `@mention` hợp lệ chuẩn Instagram. |

#### `post.internal.policy` — Bảo Vệ Quyền Xem & Luật Bình Luận (4 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `IPostVisibilityGuard` | `[I]` Interface | **SRP + DIP** | Hợp đồng kiểm tra tập trung xem `viewerId` có được phép xem một `PostEntity` hay không (`assertCanView`, `isVisible`). |
| `ICommentPermissionPolicy` | `[I]` Interface | **SRP + DIP** | Hợp đồng kiểm tra người dùng có được phép bình luận lên bài viết không dựa trên `commentsDisabled`, `allowCommentsFrom` và quan hệ block. |
| `PostVisibilityGuardImpl` | `[C]` Class | **SRP + DIP** | Kiểm tra `status == PUBLISHED` (trừ chính chủ), kiểm tra không bị Block 2 chiều và thỏa Private/Follow qua `ISocialVisibilityFacade`. |
| `CommentPermissionPolicyImpl` | `[C]` Class | **SRP + DIP** | Kiểm tra `post.commentsDisabled`, tra `IUserPrivacyFacade.getPrivacyRules(authorId)` (`allowCommentsFrom`) kết hợp `ISocialVisibilityFacade` để quyết định cho phép bình luận. |

#### `post.internal.repository` — PostgreSQL & MongoDB Repositories (9 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `PostRepository` | `[I]` Interface | **DIP** | JPA repository bảng `posts`: tìm theo `(authorId, idempotencyKey)`, phân trang Cursor lưới bài viết (bao gồm cả bài `ACCEPTED` Collaborator), Reels, ảnh Tagged và lấy bài gần đây cho Feed pull-on-read. |
| `PostCollaboratorRepository` | `[I]` Interface | **DIP** | JPA repository bảng `post_collaborators`: tra cứu lời mời theo `(postId, userId)` và danh sách đồng tác giả đã `ACCEPTED` của tập bài viết. |
| `HashtagRepository` | `[I]` Interface | **DIP** | JPA repository bảng `hashtags`: tìm/upsert hashtag theo `tag`, cập nhật nguyên tử `postsCount` và tìm kiếm autocomplete theo tiền tố. |
| `PostHashtagRepository` | `[I]` Interface | **DIP** | JPA repository bảng `post_hashtags`: thêm/xóa liên kết diff khi sửa caption và truy vấn bài viết công khai theo `#hashtag` (`top`/`recent`). |
| `PostLikeRepository` | `[I]` Interface | **DIP** | JPA repository bảng `post_likes`: chèn idempotent, kiểm tra tập `postIds` đã like bởi viewer (`findLikedPostIds`) và phân trang danh sách người đã like. |
| `SavedCollectionRepository` | `[I]` Interface | **DIP** | JPA repository bảng `saved_collections`: tìm/tạo bộ sưu tập mặc định *"All Posts"* và liệt kê các bộ sưu tập của chính chủ. |
| `SavedPostRepository` | `[I]` Interface | **DIP** | JPA repository bảng `saved_posts`: lưu/gỡ bài khỏi bộ sưu tập, kiểm tra hàng loạt `isSavedByViewer` cho Feed và phân trang bài đã lưu theo `savedAt DESC`. |
| `CommentMongoRepository` | `[I]` Interface | **DIP** | Spring Data MongoDB repository collection `comments`: truy vấn bình luận gốc (sắp xếp `pinned DESC, likesCount DESC, createdAt DESC`), truy vấn replies cấp 1 theo `rootCommentId`, đếm số comment đã ghim (≤ 3) và lọc comment bị Restrict. |
| `CommentLikeMongoRepository` | `[I]` Interface | **DIP** | Spring Data MongoDB repository collection `comment_likes`: thêm/xóa like bình luận và kiểm tra hàng loạt danh sách comment viewer đã thích. |

#### `post.internal.service` (9 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `IPostLifecycleUseCase` | `[I]` Interface | **ISP + DIP** | UseCase đăng bài idempotent, xem chi tiết, chỉnh sửa (diff hashtag/mention), lưu trữ/khôi phục, xóa mềm và xem lưới Profile/Reels/Tagged. |
| `PostLifecycleService` | `[C]` Class | **SRP** | Thực thi `IPostLifecycleUseCase`: gọi `IMediaAssetFacade.attachOwnedReadyMedia(...)` chống IDOR, xác thực `allowTagsFrom` của người được tag, cập nhật `IUserStatsCounterFacade`, tính diff hashtag/mention qua `ICaptionEntityExtractor` và phát các event qua Outbox. |
| `IPostInteractionUseCase` | `[I]` Interface | **ISP + DIP** | UseCase thích/bỏ thích bài viết, xem danh sách người thích và chấp nhận/từ chối lời mời Collaborator. |
| `PostInteractionService` | `[C]` Class | **SRP** | Thực thi `IPostInteractionUseCase`: kiểm tra quyền xem qua `IPostVisibilityGuard`, ghi/xóa `PostLikeEntity` idempotent, cập nhật bộ đếm qua `IPostEngagementCounterPort` và phát `PostLikedEvent`/`PostUnlikedEvent`. |
| `ICommentUseCase` | `[I]` Interface | **ISP + DIP** | UseCase bình luận 2 cấp: thêm comment/reply, xóa, ghim/bỏ ghim (tối đa 3), duyệt comment bị Restrict, like/unlike comment và phân trang danh sách comment/reply. |
| `CommentService` | `[C]` Class | **SRP** | Thực thi `ICommentUseCase` trên MongoDB: kiểm tra `ICommentPermissionPolicy`, gắn `restrictedPendingApproval = true` nếu tác giả bị Restrict (chỉ chủ bài và tác giả thấy), cập nhật `commentsCount` qua `IPostEngagementCounterPort` và phát `CommentCreatedEvent`/`CommentDeletedEvent`. |
| `ISavedCollectionUseCase` | `[I]` Interface | **ISP + DIP** | UseCase tạo/xem bộ sưu tập, lưu/bỏ lưu bài viết và xem danh sách bài đã lưu. |
| `SavedCollectionService` | `[C]` Class | **SRP** | Thực thi `ISavedCollectionUseCase`: tự động tạo bộ sưu tập mặc định *"All Posts"*, cập nhật `savesCount`, và khi đọc luôn lọc lại qua `IPostVisibilityGuard` để ẩn bài đã bị xóa, block hoặc chuyển sang Private. |
| `PostQueryFacadeAdapter` | `[C]` Class | **ISP + Facade** | Thực thi `IPostQueryFacade` công khai: lọc hàng loạt qua `IPostVisibilityGuard`, hydrate batch tác giả (`IUserQueryFacade`), media (`IMediaAssetFacade`), `likedByMe`, `savedByMe` theo đúng thứ tự `postIds` trả về cho `feed` và `chat`. |

---

## 3. Sơ Đồ Class UML (`classDiagram`) Của Module `post`

```mermaid
classDiagram
    class IPostQueryFacade {
        <<interface>>
        +hydrateVisiblePosts(UUID viewerId, List~UUID~ postIds) List~PostHydratedCardView~
        +getSharePreview(UUID viewerId, UUID postId) Optional~PostSharePreviewView~
        +findRecentPublicPostIdsByAuthors(Set~UUID~ authorIds, Instant since, int limit) List~UUID~
    }

    class IPostLifecycleUseCase {
        <<interface>>
        +publishPost(UUID authorId, String idempotencyKey, CreatePostRequest req) PostDetailResponse
        +getPostDetail(UUID viewerId, UUID postId) PostDetailResponse
        +updatePost(UUID authorId, UUID postId, UpdatePostRequest req) PostDetailResponse
        +archivePost(UUID authorId, UUID postId) void
        +unarchivePost(UUID authorId, UUID postId) void
        +deletePost(UUID authorId, UUID postId) void
        +listUserGridPosts(UUID viewerId, UUID targetUserId, PostType filter, String cursor, int limit) CursorPageResult~PostDetailResponse~
    }

    class ICommentUseCase {
        <<interface>>
        +addComment(UUID actorId, UUID postId, CreateCommentRequest req) CommentResponse
        +deleteComment(UUID actorId, UUID postId, String commentId) void
        +pinComment(UUID postOwnerId, UUID postId, String commentId) void
        +unpinComment(UUID postOwnerId, UUID postId, String commentId) void
        +approveRestrictedComment(UUID postOwnerId, UUID postId, String commentId) void
        +likeComment(UUID actorId, String commentId) void
        +unlikeComment(UUID actorId, String commentId) void
        +listRootComments(UUID viewerId, UUID postId, String cursor, int limit) CursorPageResult~CommentResponse~
        +listReplies(UUID viewerId, UUID postId, String rootCommentId, String cursor, int limit) CursorPageResult~CommentResponse~
    }

    class IPostEngagementCounterPort {
        <<interface>>
        +adjustLikes(UUID postId, int delta) void
        +adjustComments(UUID postId, int delta) void
        +adjustSaves(UUID postId, int delta) void
    }

    class ICaptionEntityExtractor {
        <<interface>>
        +extract(String caption) ExtractedCaptionEntities
    }

    class IPostVisibilityGuard {
        <<interface>>
        +assertCanView(UUID viewerId, PostEntity post) void
        +isVisible(UUID viewerId, PostEntity post) boolean
    }

    class PostLifecycleService {
        -PostRepository postRepository
        -IMediaAssetFacade mediaFacade
        -IUserQueryFacade userQueryFacade
        -IUserStatsCounterFacade userStatsFacade
        -ICaptionEntityExtractor captionExtractor
        -IPostVisibilityGuard visibilityGuard
        -IDomainEventPublisher eventPublisher
    }

    class CommentService {
        -CommentMongoRepository commentRepository
        -CommentLikeMongoRepository commentLikeRepository
        -PostRepository postRepository
        -IPostVisibilityGuard visibilityGuard
        -ICommentPermissionPolicy commentPolicy
        -ISocialVisibilityFacade socialVisibilityFacade
        -IPostEngagementCounterPort counterPort
        -IDomainEventPublisher eventPublisher
    }

    class PostController
    class PostCollaboratorController
    class PostLikeController
    class CommentController
    class SavedCollectionController
    class HashtagController
    class PostSecurityRouteProvider
    class ISecurityRouteProvider {
        <<interface>>
    }
    class IPostInteractionUseCase {
        <<interface>>
        +likePost(UUID actorId, UUID postId) void
        +unlikePost(UUID actorId, UUID postId) void
        +acceptCollaboration(UUID userId, UUID postId) void
        +declineCollaboration(UUID userId, UUID postId) void
    }
    class PostInteractionService
    class ISavedCollectionUseCase {
        <<interface>>
        +createCollection(UUID ownerId, CreateCollectionRequest req) SavedCollectionResponse
        +savePost(UUID ownerId, UUID postId, UUID collectionId) void
        +unsavePost(UUID ownerId, UUID postId) void
    }
    class SavedCollectionService
    class CommentPermissionPolicyImpl
    class ICommentPermissionPolicy {
        <<interface>>
    }
    class PostQueryFacadeAdapter
    class AtomicSqlPostCounterAdapter
    class RegexCaptionEntityExtractor
    class PostVisibilityGuardImpl
    class CreateCollectionRequest {
        <<record>>
    }
    class SavedCollectionResponse {
        <<record>>
    }
    class HashtagSummaryResponse {
        <<record>>
    }
    class PostMediaItemRequest {
        <<record>>
    }
    class PhotoUserTagRequest {
        <<record>>
    }
    class IMediaAssetFacade {
        <<interface>>
    }
    class IUserQueryFacade {
        <<interface>>
    }
    class IUserStatsCounterFacade {
        <<interface>>
    }
    class ISocialVisibilityFacade {
        <<interface>>
    }

    PostController --> IPostLifecycleUseCase : injects
    PostController ..> PostMediaItemRequest : receives
    PostController ..> PhotoUserTagRequest : receives
    PostCollaboratorController --> IPostInteractionUseCase : injects
    PostLikeController --> IPostInteractionUseCase : injects
    CommentController --> ICommentUseCase : injects
    SavedCollectionController --> ISavedCollectionUseCase : injects
    SavedCollectionController ..> CreateCollectionRequest : receives
    SavedCollectionController ..> SavedCollectionResponse : returns
    HashtagController ..> HashtagSummaryResponse : returns
    PostSecurityRouteProvider ..|> ISecurityRouteProvider : implements (common)
    PostQueryFacadeAdapter ..|> IPostQueryFacade : implements
    PostLifecycleService ..|> IPostLifecycleUseCase : implements
    PostInteractionService ..|> IPostInteractionUseCase : implements
    CommentService ..|> ICommentUseCase : implements
    SavedCollectionService ..|> ISavedCollectionUseCase : implements
    AtomicSqlPostCounterAdapter ..|> IPostEngagementCounterPort : implements
    RegexCaptionEntityExtractor ..|> ICaptionEntityExtractor : implements
    PostVisibilityGuardImpl ..|> IPostVisibilityGuard : implements
    CommentPermissionPolicyImpl ..|> ICommentPermissionPolicy : implements
    PostLifecycleService --> ICaptionEntityExtractor : injects
    PostLifecycleService --> IPostVisibilityGuard : injects
    PostLifecycleService ..> IMediaAssetFacade : imports (media.api)
    PostLifecycleService ..> IUserQueryFacade : imports (user.api)
    PostLifecycleService ..> IUserStatsCounterFacade : imports (user.api)
    PostInteractionService --> IPostVisibilityGuard : injects
    PostInteractionService --> IPostEngagementCounterPort : injects
    SavedCollectionService --> IPostVisibilityGuard : injects
    SavedCollectionService --> IPostEngagementCounterPort : injects
    CommentService --> IPostVisibilityGuard : injects
    CommentService --> ICommentPermissionPolicy : injects
    CommentService --> IPostEngagementCounterPort : injects
    CommentService ..> ISocialVisibilityFacade : imports (social.api)
```

### 3.2. Sơ đồ Entities (PostgreSQL), Documents (MongoDB), Repositories, Events & Exceptions

```mermaid
classDiagram
    class PostEntity
    class PostStatus {
        <<enumeration>>
        PUBLISHED
        ARCHIVED
        DELETED
    }
    class PostMediaItemEntity
    class PostUserTagEntity
    class PostCollaboratorEntity
    class PostCollaboratorId {
        <<record>>
    }
    class CollaboratorStatus {
        <<enumeration>>
        PENDING
        ACCEPTED
        DECLINED
    }
    class HashtagEntity
    class PostHashtagEntity
    class PostHashtagId {
        <<record>>
    }
    class PostLikeEntity
    class PostLikeId {
        <<record>>
    }
    class SavedCollectionEntity
    class SavedPostEntity
    class SavedPostId {
        <<record>>
    }
    class CommentDocument
    class CommentLikeDocument

    class PostCollaboratorRepository {
        <<interface>>
    }
    class HashtagRepository {
        <<interface>>
    }
    class PostHashtagRepository {
        <<interface>>
    }
    class PostLikeRepository {
        <<interface>>
    }
    class SavedCollectionRepository {
        <<interface>>
    }
    class SavedPostRepository {
        <<interface>>
    }

    class BaseDomainEvent {
        <<abstract>>
    }
    class BasePostEvent {
        <<abstract>>
    }
    class PostPublishedEvent
    class PostDeletedOrArchivedEvent
    class PostLikedEvent
    class PostUnlikedEvent
    class CommentCreatedEvent
    class CommentDeletedEvent
    class UserMentionedInPostEvent
    class CollaboratorInvitedEvent

    class BaseDomainException {
        <<abstract>>
    }
    class IErrorCode {
        <<interface>>
    }
    class PostErrorCode {
        <<enumeration>>
    }
    class PostDomainException {
        <<abstract>>
    }
    class PostNotFoundException
    class PostAccessDeniedException
    class CommentsDisabledException
    class MaxPinnedCommentsExceededException
    class InvalidPostMediaException

    PostEntity --> PostStatus : uses
    PostEntity "1" *-- "1..10" PostMediaItemEntity : owns
    PostMediaItemEntity "1" *-- "0..*" PostUserTagEntity : owns
    PostEntity "1" *-- "0..*" PostCollaboratorEntity : owns
    PostCollaboratorEntity *-- PostCollaboratorId : embeddedId
    PostCollaboratorEntity --> CollaboratorStatus : uses
    PostEntity "1" *-- "0..*" PostHashtagEntity : owns
    PostHashtagEntity *-- PostHashtagId : embeddedId
    PostHashtagEntity --> HashtagEntity : references
    PostEntity "1" *-- "0..*" PostLikeEntity : owns
    PostLikeEntity *-- PostLikeId : embeddedId
    SavedCollectionEntity "1" *-- "0..*" SavedPostEntity : owns
    SavedPostEntity *-- SavedPostId : embeddedId
    PostCollaboratorRepository ..> PostCollaboratorEntity : persists
    HashtagRepository ..> HashtagEntity : persists
    PostHashtagRepository ..> PostHashtagEntity : persists
    PostLikeRepository ..> PostLikeEntity : persists
    SavedCollectionRepository ..> SavedCollectionEntity : persists
    SavedPostRepository ..> SavedPostEntity : persists
    CommentLikeDocument --> CommentDocument : references
    BasePostEvent --|> BaseDomainEvent : extends (common)
    PostPublishedEvent --|> BasePostEvent : extends
    PostDeletedOrArchivedEvent --|> BasePostEvent : extends
    PostLikedEvent --|> BasePostEvent : extends
    PostUnlikedEvent --|> BasePostEvent : extends
    CommentCreatedEvent --|> BasePostEvent : extends
    CommentDeletedEvent --|> BasePostEvent : extends
    UserMentionedInPostEvent --|> BasePostEvent : extends
    CollaboratorInvitedEvent --|> BasePostEvent : extends
    PostDomainException --|> BaseDomainException : extends (common)
    PostNotFoundException --|> PostDomainException : extends
    PostAccessDeniedException --|> PostDomainException : extends
    CommentsDisabledException --|> PostDomainException : extends
    MaxPinnedCommentsExceededException --|> PostDomainException : extends
    InvalidPostMediaException --|> PostDomainException : extends
    PostErrorCode ..|> IErrorCode : implements (common)
    PostDomainException --> PostErrorCode : uses
```

### 3.3. Sơ đồ Core Repositories, API Views, DTOs & Domain Enums Của Module `post`

```mermaid
classDiagram
    class PostRepository {
        <<interface>>
    }
    class CommentMongoRepository {
        <<interface>>
    }
    class CommentLikeMongoRepository {
        <<interface>>
    }
    class PostHydratedCardView {
        <<record>>
    }
    class PostSharePreviewView {
        <<record>>
    }
    class CreatePostRequest {
        <<record>>
    }
    class UpdatePostRequest {
        <<record>>
    }
    class CreateCommentRequest {
        <<record>>
    }
    class PostDetailResponse {
        <<record>>
    }
    class CommentResponse {
        <<record>>
    }
    class ExtractedCaptionEntities {
        <<record>>
    }
    class PostType {
        <<enumeration>>
    }

    PostRepository ..> PostEntity : persists
    CommentMongoRepository ..> CommentDocument : persists
    CommentLikeMongoRepository ..> CommentLikeDocument : persists
    PostLifecycleService --> PostRepository : injects
    CommentService --> CommentMongoRepository : injects
    CommentService --> CommentLikeMongoRepository : injects
    IPostQueryFacade ..> PostHydratedCardView : returns
    IPostQueryFacade ..> PostSharePreviewView : returns
    PostController ..> CreatePostRequest : receives
    PostController ..> UpdatePostRequest : receives
    PostController ..> PostDetailResponse : returns
    CommentController ..> CreateCommentRequest : receives
    CommentController ..> CommentResponse : returns
    ICaptionEntityExtractor ..> ExtractedCaptionEntities : returns
    PostEntity --> PostType : uses
```

---

## 4. Database Schema Đa Công Nghệ (PostgreSQL 9 Bảng + MongoDB 2 Collections)

### 4.1. PostgreSQL ERD (`V6__posts_reels_saves_hashtags_init.sql`)

```mermaid
erDiagram
    POSTS ||--o{ POST_MEDIA_ITEMS : "ordered_1_to_10"
    POST_MEDIA_ITEMS ||--o{ POST_USER_TAGS : "tagged_people_xy"
    POSTS ||--o{ POST_COLLABORATORS : "invited_coauthors"
    POSTS ||--o{ POST_HASHTAGS : "tagged_with"
    HASHTAGS ||--o{ POST_HASHTAGS : "referenced_in"
    POSTS ||--o{ POST_LIKES : "liked_by"
    SAVED_COLLECTIONS ||--o{ SAVED_POSTS : "groups"
    POSTS ||--o{ SAVED_POSTS : "bookmarked_in"

    POSTS {
        uuid id PK "UUIDv7"
        uuid author_id "indexed"
        varchar idempotency_key UK "nullable, unique (author_id, idempotency_key)"
        varchar post_type "SINGLE_IMAGE, CAROUSEL, REEL"
        varchar status "PUBLISHED, ARCHIVED, DELETED"
        text caption "max 2200 chars like Instagram"
        varchar location_name "len 120, nullable"
        float aspect_ratio "e.g. 1.0, 0.8 (4:5), 0.5625 (9:16)"
        boolean hide_like_count "not null, default false"
        boolean comments_disabled "not null, default false"
        int likes_count "not null, default 0"
        int comments_count "not null, default 0"
        int saves_count "not null, default 0"
        bigint views_count "not null, default 0 (for REEL)"
        timestamptz created_at "not null"
        timestamptz updated_at "not null"
        timestamptz deleted_at "nullable"
        bigint version "not null"
    }

    POST_MEDIA_ITEMS {
        uuid id PK "UUIDv7"
        uuid post_id FK "FK -> posts.id ON DELETE CASCADE"
        uuid media_id "ref media_assets.id"
        smallint display_order "0..9, unique (post_id, display_order)"
        varchar alt_text "len 500, accessibility alt text"
    }

    POST_USER_TAGS {
        uuid id PK "UUIDv7"
        uuid post_media_item_id FK "FK -> post_media_items.id ON DELETE CASCADE"
        uuid tagged_user_id "indexed (for Profile Tagged Tab!)"
        float x_coord "0.0..1.0"
        float y_coord "0.0..1.0"
        timestamptz created_at "not null"
    }

    POST_COLLABORATORS {
        uuid post_id PK "FK -> posts.id ON DELETE CASCADE"
        uuid collaborator_user_id PK "co-author userId"
        varchar status "PENDING, ACCEPTED, DECLINED"
        timestamptz invited_at "not null"
        timestamptz responded_at "nullable"
    }

    HASHTAGS {
        uuid id PK "UUIDv7"
        varchar tag UK "lowercase normalized, max 100"
        bigint posts_count "not null, default 0"
        timestamptz created_at "not null"
    }

    POST_HASHTAGS {
        uuid post_id PK "FK -> posts.id ON DELETE CASCADE"
        uuid hashtag_id PK "FK -> hashtags.id ON DELETE CASCADE"
    }

    POST_LIKES {
        uuid post_id PK "FK -> posts.id ON DELETE CASCADE"
        uuid user_id PK "unique prevents double-like!"
        timestamptz created_at "not null"
    }

    SAVED_COLLECTIONS {
        uuid id PK "UUIDv7"
        uuid owner_id "indexed"
        varchar name "len 60, e.g. All Posts, Travel"
        boolean is_default "not null, default false"
        uuid cover_post_id "nullable"
        timestamptz created_at "not null"
        timestamptz updated_at "not null"
    }

    SAVED_POSTS {
        uuid collection_id PK "FK -> saved_collections.id ON DELETE CASCADE"
        uuid post_id PK "FK -> posts.id ON DELETE CASCADE"
        uuid owner_id "indexed for fast isSavedByViewer lookup"
        timestamptz saved_at "not null"
    }
```

### 4.2. MongoDB Collections Cho Bình Luận (`comments` & `comment_likes`)

- **Collection `comments`**:
  - Fields: `_id (UUID string)`, `postId`, `authorId`, `rootCommentId` (`null` nếu là comment gốc; luôn trỏ tới comment gốc ở tầng reply 1 → giữ đúng cấu trúc **2 cấp Instagram**), `replyToUserId`, `content` (max 2200 ký tự), `mentions[]`, `pinned` (boolean, tối đa 3/bài), `pinnedAt`, `restrictedPendingApproval` (boolean — đặt `true` nếu tác giả đang bị chủ bài `Restrict`!), `likesCount`, `repliesCount`, `deleted`, `createdAt`.
  - Indexes: `{ postId: 1, rootCommentId: 1, pinned: -1, likesCount: -1, createdAt: -1 }` và `{ rootCommentId: 1, createdAt: 1 }`.
- **Collection `comment_likes`**:
  - Unique Index `{ commentId: 1, userId: 1 }` chống like trùng bình luận.

---

## 5. Đặc Tả 22 REST API Của Module `post`

| Nhóm | # | Method & Path | Nghiệp vụ chính |
|---|---|---|---|
| **Bài viết** | 1 | `POST /api/v1/posts` | Đăng ảnh / Carousel (≤ 10 media) / Reel kèm header `Idempotency-Key`, tags, collaborators. |
| | 2 | `GET /api/v1/posts/{postId}` | Xem chi tiết bài viết (tự ẩn `likesCount` nếu tác giả bật `hideLikeCount` và viewer ≠ author). |
| | 3 | `PATCH /api/v1/posts/{postId}` | Sửa caption (tự diff hashtag & mention), sửa location, bật/tắt `hideLikeCount`, `commentsDisabled`. |
| | 4 | `POST /api/v1/posts/{postId}/archive` & `.../unarchive` | Ẩn bài vào kho lưu trữ / khôi phục ra lại Profile Grid. |
| | 5 | `DELETE /api/v1/posts/{postId}` | Soft-delete bài viết, giảm `posts_count`, phát `PostDeletedOrArchivedEvent`. |
| | 6 | `GET /api/v1/users/{userId}/posts` | Lấy lưới bài viết (gồm cả bài `ACCEPTED` Collaborator!) phân trang cursor. |
| | 7 | `GET /api/v1/users/{userId}/reels` & `.../tagged` | Tab Reels & tab Ảnh được gắn thẻ trên Profile. |
| **Collab** | 8 | `POST /api/v1/posts/{postId}/collaborators/accept` & `.../decline` | Đồng ý hoặc từ chối lời mời đồng tác giả. |
| **Like** | 9 | `POST /api/v1/posts/{postId}/likes` & `DELETE .../likes` | Thích / bỏ thích bài viết (Idempotent, kiểm tra quyền xem). |
| | 10 | `GET /api/v1/posts/{postId}/likes` | Danh sách người đã thích bài (ẩn nếu tác giả bật `hideLikeCount` & viewer ≠ author). |
| **Comment** | 11 | `POST /api/v1/posts/{postId}/comments` | Viết comment gốc hoặc reply (`rootCommentId`); tự gắn `restrictedPendingApproval=true` nếu tác giả bị Restrict. |
| | 12 | `GET /api/v1/posts/{postId}/comments` | Lấy comment gốc (Pinned lên đầu → lọc bỏ Blocked + ẩn comment Restrict với người thứ 3). |
| | 13 | `GET /api/v1/posts/{postId}/comments/{rootId}/replies` | Lấy danh sách phản hồi cấp 1 của 1 comment gốc. |
| | 14 | `DELETE /api/v1/posts/{postId}/comments/{commentId}` | Tác giả comment hoặc chủ bài xóa comment. |
| | 15 | `POST /api/v1/posts/{postId}/comments/{commentId}/pin` & `DELETE .../pin` | Ghim / bỏ ghim bình luận (chặn tối đa 3 ghim). |
| | 16 | `POST /api/v1/posts/{postId}/comments/{commentId}/approve` | Chủ bài duyệt công khai bình luận của người đang bị Restrict. |
| | 17 | `POST /api/v1/comments/{commentId}/likes` & `DELETE .../likes` | Thích / bỏ thích bình luận. |
| **Saved** | 18 | `POST /api/v1/saved-collections` & `GET /api/v1/saved-collections` | Tạo & xem danh sách Bộ sưu tập đã lưu của chính mình. |
| | 19 | `POST /api/v1/posts/{postId}/save` & `DELETE .../save` | Lưu / bỏ lưu bài viết (mặc định vào collection *"All Posts"* hoặc chỉ định `collectionId`). |
| | 20 | `GET /api/v1/saved-collections/{collectionId}/posts` | Xem bài đã lưu (tự lọc bỏ bài đã xóa, bị block hoặc chủ bài chuyển sang Private!). |
| **Hashtag** | 21 | `GET /api/v1/hashtags/{tag}/posts` | Lấy danh sách bài viết công khai theo `#hashtag` (`?tab=top|recent&cursor=`). |
| | 22 | `GET /api/v1/hashtags/search?q=...` | Gợi ý autocomplete hashtag kèm `postsCount`. |

---

## 6. Sơ Đồ Tuần Tự (`sequenceDiagram`) Chỉnh Sửa Caption Với Hashtag/Mention Diff & Đăng Bình Luận Restrict

```mermaid
sequenceDiagram
    participant Author
    participant Ctrl as PostController
    participant Svc as PostLifecycleService
    participant Extractor as ICaptionEntityExtractor
    participant DB as PostgreSQL (posts & hashtags)
    participant Outbox as IDomainEventPublisher

    Author->>Ctrl: PATCH /api/v1/posts/{id} (newCaption)
    Ctrl->>Svc: updatePost(authorId, postId, req)
    Svc->>Extractor: extract(oldCaption) & extract(newCaption)
    Svc->>Svc: Tính addedTags, removedTags & newlyAddedMentions
    Svc->>DB: UPDATE posts caption + INSERT added post_hashtags (+1 count) + DELETE removed (-1 count)
    alt newlyAddedMentions không rỗng
        Svc->>Outbox: publish(UserMentionedInPostEvent CHỈ cho người mới thêm!)
    end
    Svc-->>Author: 200 OK PostDetailResponse
```
