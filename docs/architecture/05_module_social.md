# 05. Module `social` — Đồ Thị Xã Hội (Follow, Request, Block, Restrict, Mute & Close Friends)

> [!IMPORTANT]
> Module `social` là **nguồn chân lý duy nhất về mọi mối quan hệ giữa hai người dùng** trên Instagram. Toàn bộ các module `post`, `story`, `feed`, `chat`, `notification` đều hỏi quyền hiển thị qua `social.api` thay vì tự query chéo bảng. Thiết kế giải quyết trực tiếp 5 bài toán thực tế: **Chặn 2 chiều tuyệt đối**, **Restrict (shadowban cục bộ)**, **Batch duyệt yêu cầu theo dõi khi tắt Private**, **Giới hạn 7.500 following chống bot**, và **Bạn chung (Mutual Followers)**.

---

## 1. Cây Thư Mục Riêng Của Module `social`

```text
cntt.dev.backend.social/
├── api/                                                    # CONTRACT CÔNG KHAI CHO MODULE KHÁC
│   ├── [I] ISocialGraphFacade.java
│   ├── [I] ISocialVisibilityFacade.java
│   ├── [R] RelationshipView.java
│   ├── [R] SocialFilterSetView.java
│   └── [R] MutualFollowersPreviewView.java
├── event/                                                  # SỰ KIỆN PHÁT QUA OUTBOX -> KAFKA
│   ├── [A] BaseSocialEvent.java
│   ├── [C] UserFollowedEvent.java
│   ├── [C] UserUnfollowedEvent.java
│   ├── [C] FollowRequestSentEvent.java
│   ├── [C] FollowRequestAcceptedEvent.java
│   ├── [C] UserBlockedEvent.java
│   └── [C] CloseFriendUpdatedEvent.java
└── internal/
    ├── cache/
    │   ├── [I] ISocialCacheStore.java
    │   └── [C] RedisSocialCacheStore.java
    ├── config/
    │   └── [C] SocialSecurityRouteProvider.java
    ├── controller/
    │   ├── [C] FollowController.java
    │   ├── [C] FollowRequestController.java
    │   ├── [C] BlockRestrictController.java
    │   ├── [C] MuteController.java
    │   └── [C] CloseFriendController.java
    ├── dto/
    │   ├── [R] FollowActionResponse.java
    │   ├── [R] FollowRequestItemResponse.java
    │   ├── [R] SocialUserItemResponse.java
    │   ├── [R] UpdateMuteRequest.java
    │   └── [R] MuteSettingResponse.java
    ├── entity/
    │   ├── [C] FollowEntity.java
    │   ├── [R] FollowId.java
    │   ├── [C] FollowRequestEntity.java
    │   ├── [C] UserBlockEntity.java
    │   ├── [R] UserBlockId.java
    │   ├── [C] UserRestrictEntity.java
    │   ├── [R] UserRestrictId.java
    │   ├── [C] UserMuteEntity.java
    │   ├── [R] UserMuteId.java
    │   ├── [C] CloseFriendEntity.java
    │   ├── [R] CloseFriendId.java
    │   └── [E] FollowRequestStatus.java
    ├── exception/
    │   ├── [E] SocialErrorCode.java
    │   ├── [A] SocialDomainException.java
    │   ├── [C] SelfRelationshipNotAllowedException.java
    │   ├── [C] BlockedRelationshipException.java
    │   ├── [C] FollowingLimitExceededException.java
    │   └── [C] FollowRequestNotFoundException.java
    ├── listener/
    │   └── [C] PrivacyOpenedFollowRequestListener.java
    ├── policy/
    │   ├── [I] IFollowEligibilityRule.java
    │   ├── [C] CompositeFollowEligibilityValidator.java
    │   ├── [C] SelfActionGuardRule.java
    │   ├── [C] BidirectionalBlockGuardRule.java
    │   └── [C] MaxFollowingLimitRule.java
    ├── repository/
    │   ├── [I] FollowRepository.java
    │   ├── [I] FollowRequestRepository.java
    │   ├── [I] UserBlockRepository.java
    │   ├── [I] UserRestrictRepository.java
    │   ├── [I] UserMuteRepository.java
    │   └── [I] CloseFriendRepository.java
    └── service/
        ├── [I] IFollowUseCase.java
        ├── [C] FollowService.java
        ├── [I] IFollowRequestUseCase.java
        ├── [C] FollowRequestService.java
        ├── [I] IBlockRestrictUseCase.java
        ├── [C] BlockRestrictService.java
        ├── [I] IMuteUseCase.java
        ├── [C] MuteService.java
        ├── [I] ICloseFriendUseCase.java
        ├── [C] CloseFriendService.java
        └── [C] SocialGraphFacadeAdapter.java
```

---

## 2. Phân Tích Thiết Kế SOLID & Giải Thích Toàn Bộ 66 Class/Interface Trong `social`

### 2.1. Tổng Quan Thiết Kế SOLID Của Module `social`

- **SRP**: Tách rạch ròi **5 trục UseCase & Controller** tương ứng 5 loại quan hệ có tác động phụ hoàn toàn khác nhau: `Follow`, `FollowRequest`, `BlockRestrict`, `Mute` và `CloseFriend`.
- **OCP**: Chuỗi `IFollowEligibilityRule` (`SelfActionGuardRule`, `BidirectionalBlockGuardRule`, `MaxFollowingLimitRule`) kết hợp `CompositeFollowEligibilityValidator` cho phép bổ sung điều kiện chống bot/spam mà không sửa `FollowService`.
- **ISP**: `social.api` tách thành `ISocialGraphFacade` (dành cho `feed`, `user` lấy tập quan hệ/filter set) và `ISocialVisibilityFacade` (dành cho `post`, `story`, `chat` kiểm tra quyền xem, block 2 chiều, restrict, close friend).
- **DIP & Event-Driven**: Giao tiếp `user` qua `IUserPrivacyFacade` & `IUserStatsCounterFacade`; `PrivacyOpenedFollowRequestListener` lắng nghe `UserPrivacyChangedEvent` để batch duyệt Follow Request khi tắt tài khoản Private mà không làm timeout API của `user`.

### 2.2. Giải Thích Chi Tiết Từng Package & File (66/66)

#### `social.api` — Public Contract Cho Module Khác (5 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `ISocialGraphFacade` | `[I]` Interface | **ISP + DIP** | Facade cung cấp dữ liệu đồ thị quan hệ: trạng thái quan hệ giữa 2 user (`RelationshipView`), tập `followingIds`, đọc theo lô `followerIdsBatch` cho fan-out, `SocialFilterSetView` và danh sách bạn chung (`MutualFollowersPreviewView`). |
| `ISocialVisibilityFacade` | `[I]` Interface | **ISP + DIP** | Facade chuyên kiểm tra quyền hiển thị nội dung cho `post`/`story`/`chat`: `isBlockedEitherWay`, `canViewPrivateUserContent`, `isRestrictedBy`, `isCloseFriendOf` và lọc hàng loạt `filterVisibleAuthorIds`. |
| `RelationshipView` | `[R]` Record | **SRP** | Ảnh chụp đầy đủ quan hệ từ góc nhìn `viewerId` tới `targetId` (`following`, `followedBy`, `followRequestPending`, `blockedByMe`, `blockingMe`, `restricted`, `mutedPosts`, `mutedStories`, `closeFriend`). |
| `SocialFilterSetView` | `[R]` Record | **SRP** | Tập ID cần loại bỏ nhanh trên Feed/Story (`blockedEitherWayIds`, `mutedPostAuthorIds`, `mutedStoryAuthorIds`) lấy trực tiếp từ Redis để hậu lọc ở O(1). |
| `MutualFollowersPreviewView` | `[R]` Record | **SRP** | Dữ liệu hiển thị dòng *"Được theo dõi bởi @a, @b và N người khác"* trên trang cá nhân gồm `sampleUserIds` và `totalMutualCount`. |

#### `social.event` — Domain Events Phát Qua Outbox → Kafka (7 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `BaseSocialEvent` | `[A]` Abstract | **LSP + DRY** | Kế thừa `BaseDomainEvent`, gắn sẵn `aggregateType = "SOCIAL"`, `actorId`, `targetId` và chuẩn hóa routing topic Kafka. |
| `UserFollowedEvent` | `[C]` Class | **OCP** | Phát khi tạo quan hệ follow thành công để `notification` báo tin và `feed` có thể backfill bài viết mới của người vừa follow. |
| `UserUnfollowedEvent` | `[C]` Class | **OCP** | Phát khi hủy follow hoặc gỡ follower để `feed` cập nhật/dọn timeline khi cần. |
| `FollowRequestSentEvent` | `[C]` Class | **OCP** | Phát khi gửi yêu cầu theo dõi tới tài khoản Private để `notification` tạo thông báo chờ duyệt. |
| `FollowRequestAcceptedEvent` | `[C]` Class | **OCP** | Phát khi chủ tài khoản Private chấp nhận Follow Request để thông báo cho người gửi và đồng bộ feed. |
| `UserBlockedEvent` | `[C]` Class | **OCP** | Phát khi A chặn B để `feed` xóa bài của nhau khỏi timeline, `chat` khóa luồng nhắn tin và `story` ẩn vòng tròn story ngay lập tức. |
| `CloseFriendUpdatedEvent` | `[C]` Class | **OCP** | Phát khi thêm/bớt thành viên danh sách Bạn thân để `story` và cache quyền xem Story vòng xanh lá đồng bộ tức thì. |

#### `social.internal.cache` (2 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `ISocialCacheStore` | `[I]` Interface | **DIP** | Hợp đồng đọc/ghi/xóa cache Redis cho tập block 2 chiều, tập mute bài viết/story và danh sách Close Friends. |
| `RedisSocialCacheStore` | `[C]` Class | **SRP + DIP** | Thực thi `ISocialCacheStore` với các key Redis `SET` (`social:blocks:either:{userId}`, `social:mutes:posts:{userId}`, `social:close-friends:{ownerId}`), đảm bảo kiểm tra `SISMEMBER` dưới 1ms và invalidate ngay khi thay đổi. |

#### `social.internal.config` (1 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `SocialSecurityRouteProvider` | `[C]` Class | **OCP** | Thực thi `ISecurityRouteProvider`: khai báo quyền truy cập cho các API xem danh sách followers/following (tôn trọng tài khoản public/private) và bảo vệ toàn bộ API ghi quan hệ ở mức Authenticated. |

#### `social.internal.controller` (5 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `FollowController` | `[C]` Class | **SRP** | REST Controller quản lý follow/unfollow, gỡ follower khỏi danh sách của mình và phân trang Cursor danh sách followers/following/mutuals. |
| `FollowRequestController` | `[C]` Class | **SRP** | REST Controller cho tài khoản Private xem danh sách yêu cầu đang chờ (`PENDING`), chấp nhận (`accept`), từ chối (`reject`) hoặc hủy yêu cầu đã gửi. |
| `BlockRestrictController` | `[C]` Class | **SRP** | REST Controller xử lý chặn/bỏ chặn (`block`/`unblock`), hạn chế bóng (`restrict`/`unrestrict`) và xem danh sách tài khoản đang bị chặn/hạn chế. |
| `MuteController` | `[C]` Class | **SRP** | REST Controller bật/tắt chế độ im lặng (mute posts, mute stories, mute notes) mà không hủy follow và không báo cho đối phương biết. |
| `CloseFriendController` | `[C]` Class | **SRP** | REST Controller thêm, gỡ và liệt kê thành viên trong danh sách Bạn thân (Close Friends — vòng xanh lá). |

#### `social.internal.dto` (5 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `FollowActionResponse` | `[R]` Record | **SRP** | Kết quả sau khi bấm nút Follow: cho client biết ngay đã trở thành `FOLLOWING` (tài khoản Public) hay đang ở trạng thái `REQUESTED` (tài khoản Private) cùng bộ đếm mới nhất. |
| `FollowRequestItemResponse` | `[R]` Record | **SRP** | Item hiển thị trong màn hình duyệt Follow Requests (`requestId`, thông tin rút gọn `requester`, `createdAt`). |
| `SocialUserItemResponse` | `[R]` Record | **SRP** | Item người dùng kèm trạng thái quan hệ đối với người xem (nút Follow / Following / Requested) dùng chung cho danh sách Followers, Following, Blocked, Restricted và Close Friends. |
| `UpdateMuteRequest` | `[R]` Record | **SRP** | Request cập nhật chi tiết 3 cờ mute độc lập: `mutePosts`, `muteStories`, `muteNotes`. |
| `MuteSettingResponse` | `[R]` Record | **SRP** | Response trả về cấu hình mute hiện tại của người dùng đối với một `mutedUserId`. |

#### `social.internal.entity` — Domain Entities, Composite Keys & Enum (12 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `FollowEntity` | `[C]` Class | **SRP** | Entity bảng `follows` đại diện cạnh có hướng `followerId -> followingId` kèm `createdAt` (đánh index phục vụ Cursor Pagination). |
| `FollowId` | `[R]` Record | **SRP** | `@Embeddable` khóa chính phức hợp `(followerId, followingId)` đảm bảo một người không thể follow trùng một người 2 lần. |
| `FollowRequestEntity` | `[C]` Class | **SRP** | Entity bảng `follow_requests` lưu yêu cầu theo dõi tới tài khoản Private (`requesterId`, `targetId`, `status`, `createdAt`, `respondedAt`). |
| `UserBlockEntity` | `[C]` Class | **SRP** | Entity bảng `user_blocks` lưu trạng thái chặn từ `blockerId` tới `blockedId` (tác dụng vô hiệu hóa tương tác cả 2 chiều). |
| `UserBlockId` | `[R]` Record | **SRP** | `@Embeddable` khóa chính phức hợp `(blockerId, blockedId)` của `UserBlockEntity`. |
| `UserRestrictEntity` | `[C]` Class | **SRP** | Entity bảng `user_restricts` lưu trạng thái Restrict (shadowban cục bộ: comment của người bị restrict chỉ mình họ thấy, tin nhắn đẩy vào Message Request). |
| `UserRestrictId` | `[R]` Record | **SRP** | `@Embeddable` khóa chính phức hợp `(ownerId, restrictedId)` của `UserRestrictEntity`. |
| `UserMuteEntity` | `[C]` Class | **SRP** | Entity bảng `user_mutes` lưu 3 cờ độc lập `mutePosts`, `muteStories`, `muteNotes` và `updatedAt`. |
| `UserMuteId` | `[R]` Record | **SRP** | `@Embeddable` khóa chính phức hợp `(muterId, mutedId)` của `UserMuteEntity`. |
| `CloseFriendEntity` | `[C]` Class | **SRP** | Entity bảng `close_friends` đánh dấu `friendId` nằm trong danh sách Bạn thân của `ownerId`. |
| `CloseFriendId` | `[R]` Record | **SRP** | `@Embeddable` khóa chính phức hợp `(ownerId, friendId)` của `CloseFriendEntity`. |
| `FollowRequestStatus` | `[E]` Enum | **SRP** | Trạng thái của `FollowRequestEntity`: `PENDING`, `ACCEPTED`, `REJECTED`, `CANCELED`. |

#### `social.internal.exception` (6 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `SocialErrorCode` | `[E]` Enum | **OCP** | Thực thi `IErrorCode` khai báo toàn bộ mã lỗi của đồ thị xã hội (`SOCIAL_SELF_ACTION`, `SOCIAL_BLOCKED`, `SOCIAL_FOLLOWING_LIMIT`, `SOCIAL_FOLLOW_REQUEST_NOT_FOUND`...). |
| `SocialDomainException` | `[A]` Abstract | **LSP + OCP** | Exception nền của module `social` kế thừa `BaseDomainException`. |
| `SelfRelationshipNotAllowedException` | `[C]` Class | **LSP** | Ném `400` khi người dùng cố tự follow, tự block, tự restrict hoặc tự thêm mình vào Close Friends. |
| `BlockedRelationshipException` | `[C]` Class | **LSP** | Ném `403` khi tồn tại quan hệ chặn theo bất kỳ chiều nào giữa hai người dùng. |
| `FollowingLimitExceededException` | `[C]` Class | **LSP** | Ném `400 / 429` khi tài khoản đã đạt trần **7.500 following** chuẩn Instagram chống spam bot. |
| `FollowRequestNotFoundException` | `[C]` Class | **LSP** | Ném `404` khi duyệt/từ chối/hủy một `followRequestId` không tồn tại hoặc không thuộc quyền sở hữu của người gọi. |

#### `social.internal.listener` (1 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `PrivacyOpenedFollowRequestListener` | `[C]` Class | **OCP (Event-Driven)** | Kafka Consumer lắng nghe `UserPrivacyChangedEvent`: khi tài khoản chuyển từ Private → Public, tự động gọi `IFollowRequestUseCase` duyệt toàn bộ yêu cầu `PENDING` theo **từng chunk 500 bản ghi** tránh lock bảng dài và timeout API. |

#### `social.internal.policy` — Chuỗi Rule Kiểm Tra Điều Kiện Follow (5 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `IFollowEligibilityRule` | `[I]` Interface | **OCP + SRP** | Contract định nghĩa một điều kiện bắt buộc trước khi thực hiện hành động follow (`validate(actorId, targetId)`). |
| `CompositeFollowEligibilityValidator` | `[C]` Class | **OCP + Composite** | Inject toàn bộ `List<IFollowEligibilityRule>` và chạy tuần tự, đảm bảo thêm luật mới không cần chạm `FollowService`. |
| `SelfActionGuardRule` | `[C]` Class | **SRP + OCP** | Kiểm tra `actorId.equals(targetId)` → ném `SelfRelationshipNotAllowedException`. |
| `BidirectionalBlockGuardRule` | `[C]` Class | **SRP + OCP** | Kiểm tra xem A có đang chặn B hoặc B có đang chặn A không → ném `BlockedRelationshipException`. |
| `MaxFollowingLimitRule` | `[C]` Class | **SRP + OCP** | Kiểm tra số lượng following hiện tại của `actorId` không vượt quá 7.500 tài khoản → ném `FollowingLimitExceededException`. |

#### `social.internal.repository` (6 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `FollowRepository` | `[I]` Interface | **DIP** | JPA repository bảng `follows`: kiểm tra `exists`, phân trang Keyset Cursor cho followers/following, lấy batch `followerIds` cho fan-out, truy vấn giao tập hợp tìm Mutual Followers và xóa theo cặp. |
| `FollowRequestRepository` | `[I]` Interface | **DIP** | JPA repository bảng `follow_requests`: tìm yêu cầu `PENDING`, phân trang yêu cầu đến, lấy lô 500 bản ghi khi tắt Private và hủy các request treo khi block. |
| `UserBlockRepository` | `[I]` Interface | **DIP** | JPA repository bảng `user_blocks`: kiểm tra chặn 2 chiều (`existsEitherDirection`), lấy toàn bộ ID liên quan để nạp cache Redis và phân trang danh sách đã chặn. |
| `UserRestrictRepository` | `[I]` Interface | **DIP** | JPA repository bảng `user_restricts`: kiểm tra `existsById` và phân trang danh sách tài khoản đang bị restrict. |
| `UserMuteRepository` | `[I]` Interface | **DIP** | JPA repository bảng `user_mutes`: đọc/lưu cờ mute và truy vấn danh sách ID đang bị mute theo từng loại (posts/stories) để nạp Redis. |
| `CloseFriendRepository` | `[I]` Interface | **DIP** | JPA repository bảng `close_friends`: kiểm tra tư cách Bạn thân, lấy toàn bộ `friendId` của `ownerId` và xóa khỏi Close Friends khi unfollow/block. |

#### `social.internal.service` (11 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `IFollowUseCase` | `[I]` Interface | **ISP + DIP** | UseCase follow, unfollow, gỡ follower và phân trang danh sách followers/following. |
| `FollowService` | `[C]` Class | **SRP** | Thực thi `IFollowUseCase`: chạy `CompositeFollowEligibilityValidator`, kiểm tra `IUserPrivacyFacade` (Public → tạo `FollowEntity` + tăng counter qua `IUserStatsCounterFacade` + phát `UserFollowedEvent`; Private → tạo `FollowRequestEntity` + phát `FollowRequestSentEvent`) và xử lý idempotent. |
| `IFollowRequestUseCase` | `[I]` Interface | **ISP + DIP** | UseCase liệt kê yêu cầu theo dõi đến, chấp nhận, từ chối và batch duyệt khi tài khoản chuyển sang Public. |
| `FollowRequestService` | `[C]` Class | **SRP** | Thực thi `IFollowRequestUseCase`: chuyển trạng thái `ACCEPTED`, chèn `FollowEntity` trong cùng transaction, tăng bộ đếm follower/following và phát `FollowRequestAcceptedEvent`. |
| `IBlockRestrictUseCase` | `[I]` Interface | **ISP + DIP** | UseCase chặn/bỏ chặn, hạn chế/bỏ hạn chế và liệt kê danh sách tương ứng. |
| `BlockRestrictService` | `[C]` Class | **SRP** | Thực thi `IBlockRestrictUseCase`: khi block sẽ nguyên tử hóa việc ghi `UserBlockEntity`, cắt quan hệ `follows` cả 2 chiều, hủy `follow_requests` treo, gỡ khỏi `close_friends`, điều chỉnh counter, xóa cache Redis và phát `UserBlockedEvent`. |
| `IMuteUseCase` | `[I]` Interface | **ISP + DIP** | UseCase cập nhật và đọc cấu hình mute (posts/stories/notes) đối với một tài khoản. |
| `MuteService` | `[C]` Class | **SRP** | Thực thi `IMuteUseCase`: lưu/xóa `UserMuteEntity` (nếu cả 3 cờ đều `false` thì dọn dòng) và xóa cache `ISocialCacheStore` ngay lập tức. |
| `ICloseFriendUseCase` | `[I]` Interface | **ISP + DIP** | UseCase thêm, gỡ và liệt kê danh sách Bạn thân của người dùng. |
| `CloseFriendService` | `[C]` Class | **SRP** | Thực thi `ICloseFriendUseCase`: kiểm tra không bị block, cập nhật `CloseFriendEntity`, làm mới cache Redis và phát `CloseFriendUpdatedEvent`. |
| `SocialGraphFacadeAdapter` | `[C]` Class | **ISP + Facade** | Adapter công khai triển khai đồng thời `ISocialGraphFacade` và `ISocialVisibilityFacade`, ưu tiên đọc nóng từ `ISocialCacheStore` rồi fallback sang các repository nội bộ để phục vụ mọi module khác với độ trễ tối thiểu. |

---

## 3. Sơ Đồ Class UML (`classDiagram`) Của Module `social`

```mermaid
classDiagram
    class ISocialGraphFacade {
        <<interface>>
        +getRelationship(UUID viewerId, UUID targetId) RelationshipView
        +getFollowingIds(UUID userId) Set~UUID~
        +getFollowerIdsBatch(UUID userId, UUID lastFollowerId, int limit) List~UUID~
        +getFilterSetForViewer(UUID viewerId) SocialFilterSetView
        +getMutualFollowersPreview(UUID viewerId, UUID targetId, int limit) MutualFollowersPreviewView
    }

    class ISocialVisibilityFacade {
        <<interface>>
        +isBlockedEitherWay(UUID userA, UUID userB) boolean
        +canViewPrivateUserContent(UUID viewerId, UUID ownerId) boolean
        +isRestrictedBy(UUID authorId, UUID ownerId) boolean
        +isCloseFriendOf(UUID viewerId, UUID ownerId) boolean
        +filterVisibleAuthorIds(UUID viewerId, Set~UUID~ authorIds) Set~UUID~
    }

    class SocialGraphFacadeAdapter {
        -FollowRepository followRepository
        -UserBlockRepository blockRepository
        -UserRestrictRepository restrictRepository
        -UserMuteRepository muteRepository
        -CloseFriendRepository closeFriendRepository
        -IUserPrivacyFacade userPrivacyFacade
        -ISocialCacheStore socialCacheStore
    }

    class IFollowUseCase {
        <<interface>>
        +follow(UUID actorId, UUID targetId) FollowActionResponse
        +unfollow(UUID actorId, UUID targetId) void
        +removeFollower(UUID ownerId, UUID followerId) void
        +listFollowers(UUID viewerId, UUID targetId, String cursor, int limit) CursorPageResult~SocialUserItemResponse~
        +listFollowing(UUID viewerId, UUID targetId, String cursor, int limit) CursorPageResult~SocialUserItemResponse~
    }

    class IFollowEligibilityRule {
        <<interface>>
        +validate(UUID actorId, UUID targetId) void
    }

    class CompositeFollowEligibilityValidator {
        -List~IFollowEligibilityRule~ rules
    }

    class IBlockRestrictUseCase {
        <<interface>>
        +blockUser(UUID blockerId, UUID targetId) void
        +unblockUser(UUID blockerId, UUID targetId) void
        +listBlockedUsers(UUID userId, String cursor, int limit) CursorPageResult~SocialUserItemResponse~
        +restrictUser(UUID ownerId, UUID targetId) void
        +unrestrictUser(UUID ownerId, UUID targetId) void
        +listRestrictedUsers(UUID userId, String cursor, int limit) CursorPageResult~SocialUserItemResponse~
    }

    class FollowService {
        -FollowRepository followRepository
        -FollowRequestRepository followRequestRepository
        -CompositeFollowEligibilityValidator validator
        -IUserPrivacyFacade userPrivacyFacade
        -IUserStatsCounterFacade counterFacade
        -ISocialCacheStore cacheStore
        -IDomainEventPublisher eventPublisher
    }

    class BlockRestrictService {
        -UserBlockRepository blockRepository
        -UserRestrictRepository restrictRepository
        -FollowRepository followRepository
        -FollowRequestRepository followRequestRepository
        -CloseFriendRepository closeFriendRepository
        -IUserStatsCounterFacade counterFacade
        -ISocialCacheStore cacheStore
        -IDomainEventPublisher eventPublisher
    }

    class FollowController
    class FollowRequestController
    class BlockRestrictController
    class MuteController
    class CloseFriendController
    class IFollowRequestUseCase {
        <<interface>>
        +listIncoming(UUID targetId, String cursor, int limit) CursorPageResult~FollowRequestItemResponse~
        +accept(UUID targetId, UUID requestId) void
        +reject(UUID targetId, UUID requestId) void
    }
    class FollowRequestService
    class IMuteUseCase {
        <<interface>>
        +updateMute(UUID muterId, UUID mutedId, UpdateMuteRequest req) MuteSettingResponse
    }
    class MuteService
    class ICloseFriendUseCase {
        <<interface>>
        +add(UUID ownerId, UUID friendId) void
        +remove(UUID ownerId, UUID friendId) void
    }
    class CloseFriendService
    class FollowRequestItemResponse {
        <<record>>
    }
    class UpdateMuteRequest {
        <<record>>
    }
    class MuteSettingResponse {
        <<record>>
    }
    class SocialSecurityRouteProvider
    class ISecurityRouteProvider {
        <<interface>>
    }
    class PrivacyOpenedFollowRequestListener
    class IUserPrivacyFacade {
        <<interface>>
    }
    class IUserStatsCounterFacade {
        <<interface>>
    }
    class ISocialCacheStore {
        <<interface>>
    }
    class RedisSocialCacheStore
    class SelfActionGuardRule
    class BidirectionalBlockGuardRule
    class MaxFollowingLimitRule

    FollowController --> IFollowUseCase : injects
    FollowRequestController --> IFollowRequestUseCase : injects
    FollowRequestController ..> FollowRequestItemResponse : returns
    BlockRestrictController --> IBlockRestrictUseCase : injects
    MuteController --> IMuteUseCase : injects
    MuteController ..> UpdateMuteRequest : receives
    MuteController ..> MuteSettingResponse : returns
    CloseFriendController --> ICloseFriendUseCase : injects
    SocialSecurityRouteProvider ..|> ISecurityRouteProvider : implements (common)
    PrivacyOpenedFollowRequestListener --> IFollowRequestUseCase : injects
    SocialGraphFacadeAdapter ..|> ISocialGraphFacade : implements
    SocialGraphFacadeAdapter ..|> ISocialVisibilityFacade : implements
    SocialGraphFacadeAdapter --> ISocialCacheStore : injects
    SocialGraphFacadeAdapter ..> IUserPrivacyFacade : imports (user.api)
    RedisSocialCacheStore ..|> ISocialCacheStore : implements
    FollowService ..|> IFollowUseCase : implements
    FollowRequestService ..|> IFollowRequestUseCase : implements
    BlockRestrictService ..|> IBlockRestrictUseCase : implements
    MuteService ..|> IMuteUseCase : implements
    CloseFriendService ..|> ICloseFriendUseCase : implements
    FollowService --> CompositeFollowEligibilityValidator : injects
    FollowService --> ISocialCacheStore : injects
    FollowService ..> IUserPrivacyFacade : imports (user.api)
    FollowService ..> IUserStatsCounterFacade : imports (user.api)
    BlockRestrictService --> ISocialCacheStore : injects
    BlockRestrictService ..> IUserStatsCounterFacade : imports (user.api)
    CompositeFollowEligibilityValidator o-- IFollowEligibilityRule : injects List
    SelfActionGuardRule ..|> IFollowEligibilityRule : implements
    BidirectionalBlockGuardRule ..|> IFollowEligibilityRule : implements
    MaxFollowingLimitRule ..|> IFollowEligibilityRule : implements
```

### 3.2. Sơ đồ Entities, Composite Keys, Events & Exceptions Của Module `social`

```mermaid
classDiagram
    class FollowEntity
    class FollowId {
        <<record>>
    }
    class FollowRequestEntity
    class FollowRequestStatus {
        <<enumeration>>
        PENDING
        ACCEPTED
        REJECTED
        CANCELED
    }
    class UserBlockEntity
    class UserBlockId {
        <<record>>
    }
    class UserRestrictEntity
    class UserRestrictId {
        <<record>>
    }
    class UserMuteEntity
    class UserMuteId {
        <<record>>
    }
    class CloseFriendEntity
    class CloseFriendId {
        <<record>>
    }

    class BaseDomainEvent {
        <<abstract>>
    }
    class BaseSocialEvent {
        <<abstract>>
    }
    class UserFollowedEvent
    class UserUnfollowedEvent
    class FollowRequestSentEvent
    class FollowRequestAcceptedEvent
    class UserBlockedEvent
    class CloseFriendUpdatedEvent

    class BaseDomainException {
        <<abstract>>
    }
    class IErrorCode {
        <<interface>>
    }
    class SocialErrorCode {
        <<enumeration>>
    }
    class SocialDomainException {
        <<abstract>>
    }
    class SelfRelationshipNotAllowedException
    class BlockedRelationshipException
    class FollowingLimitExceededException
    class FollowRequestNotFoundException

    FollowEntity *-- FollowId : embeddedId
    FollowRequestEntity --> FollowRequestStatus : uses
    UserBlockEntity *-- UserBlockId : embeddedId
    UserRestrictEntity *-- UserRestrictId : embeddedId
    UserMuteEntity *-- UserMuteId : embeddedId
    CloseFriendEntity *-- CloseFriendId : embeddedId
    BaseSocialEvent --|> BaseDomainEvent : extends (common)
    UserFollowedEvent --|> BaseSocialEvent : extends
    UserUnfollowedEvent --|> BaseSocialEvent : extends
    FollowRequestSentEvent --|> BaseSocialEvent : extends
    FollowRequestAcceptedEvent --|> BaseSocialEvent : extends
    UserBlockedEvent --|> BaseSocialEvent : extends
    CloseFriendUpdatedEvent --|> BaseSocialEvent : extends
    SocialDomainException --|> BaseDomainException : extends (common)
    SelfRelationshipNotAllowedException --|> SocialDomainException : extends
    BlockedRelationshipException --|> SocialDomainException : extends
    FollowingLimitExceededException --|> SocialDomainException : extends
    FollowRequestNotFoundException --|> SocialDomainException : extends
    SocialErrorCode ..|> IErrorCode : implements (common)
    SocialDomainException --> SocialErrorCode : uses
```

### 3.3. Sơ đồ Repositories, API Views & DTOs Của Module `social`

```mermaid
classDiagram
    class FollowRepository {
        <<interface>>
    }
    class FollowRequestRepository {
        <<interface>>
    }
    class UserBlockRepository {
        <<interface>>
    }
    class UserRestrictRepository {
        <<interface>>
    }
    class UserMuteRepository {
        <<interface>>
    }
    class CloseFriendRepository {
        <<interface>>
    }
    class RelationshipView {
        <<record>>
    }
    class SocialFilterSetView {
        <<record>>
    }
    class MutualFollowersPreviewView {
        <<record>>
    }
    class FollowActionResponse {
        <<record>>
    }
    class SocialUserItemResponse {
        <<record>>
    }

    FollowRepository ..> FollowEntity : persists
    FollowRequestRepository ..> FollowRequestEntity : persists
    UserBlockRepository ..> UserBlockEntity : persists
    UserRestrictRepository ..> UserRestrictEntity : persists
    UserMuteRepository ..> UserMuteEntity : persists
    CloseFriendRepository ..> CloseFriendEntity : persists
    FollowService --> FollowRepository : injects
    FollowRequestService --> FollowRequestRepository : injects
    BlockRestrictService --> UserBlockRepository : injects
    BlockRestrictService --> UserRestrictRepository : injects
    MuteService --> UserMuteRepository : injects
    CloseFriendService --> CloseFriendRepository : injects
    ISocialGraphFacade ..> RelationshipView : returns
    ISocialGraphFacade ..> SocialFilterSetView : returns
    ISocialGraphFacade ..> MutualFollowersPreviewView : returns
    FollowController ..> FollowActionResponse : returns
    FollowController ..> SocialUserItemResponse : returns
```

---

## 4. Database Schema 6 Bảng (`V4__social_graph_init.sql`) & Redis / Kafka

### 4.1. PostgreSQL ERD

```mermaid
erDiagram
    FOLLOWS {
        uuid follower_id PK "who follows"
        uuid following_id PK "who is followed, CHECK follower_id != following_id"
        timestamptz created_at "not null, indexed for cursor pagination"
    }

    FOLLOW_REQUESTS {
        uuid id PK "UUIDv7"
        uuid requester_id "indexed, unique with target_id where PENDING"
        uuid target_id "indexed"
        varchar status "PENDING, ACCEPTED, REJECTED, CANCELED"
        timestamptz created_at "not null"
        timestamptz responded_at "nullable"
    }

    USER_BLOCKS {
        uuid blocker_id PK "user initiating block"
        uuid blocked_id PK "blocked user, CHECK blocker_id != blocked_id"
        timestamptz created_at "not null"
    }

    USER_RESTRICTS {
        uuid owner_id PK "user restricting"
        uuid restricted_id PK "shadow-restricted user"
        timestamptz created_at "not null"
    }

    USER_MUTES {
        uuid muter_id PK "user muting"
        uuid muted_id PK "muted account"
        boolean mute_posts "not null, default true"
        boolean mute_stories "not null, default true"
        boolean mute_notes "not null, default false"
        timestamptz updated_at "not null"
    }

    CLOSE_FRIENDS {
        uuid owner_id PK "list owner"
        uuid friend_id PK "must be follower or mutual"
        timestamptz created_at "not null"
    }
```

- **Indexes sống còn cho hiệu năng Instagram**:
  - `idx_follows_following_created` trên `follows (following_id, created_at DESC, follower_id)` — phân trang Followers & tìm Mutual Followers.
  - `idx_follows_follower_created` trên `follows (follower_id, created_at DESC, following_id)` — phân trang Following.
  - `uq_follow_requests_pending` trên `follow_requests (requester_id, target_id) WHERE status = 'PENDING'`.
  - `idx_user_blocks_blocked` trên `user_blocks (blocked_id, blocker_id)` — kiểm tra Block 2 chiều cực nhanh.

### 4.2. Redis Keys & Kafka Topics Của `social`

| Redis Key | Kiểu | Nội dung | TTL | Mục đích |
|---|---|---|---|---|
| `social:blocks:either:{userId}` | `SET` | Tập `userId` mà mình block HOẶC đang block mình | 15 phút (xóa ngay khi block/unblock) | Lọc post-filter cực nhanh ở `feed`, `search`, `post`, `story`. |
| `social:mutes:posts:{userId}` | `SET` | Tập `mutedId` đang bị tắt bài viết | 15 phút | Lọc nhanh trên Home Feed. |
| `social:close-friends:{ownerId}` | `SET` | Tập `friendId` trong danh sách Bạn thân | 30 phút | Kiểm tra quyền xem Story vòng xanh lá không cần chạm DB. |

- **Kafka Topics**: `instagram.social.followed`, `instagram.social.unfollowed`, `instagram.social.follow-requested`, `instagram.social.follow-request-accepted`, `instagram.social.blocked`.

---

## 5. Đặc Tả 17 REST API Của Module `social`

| # | Method & Path | Quyền | Request / Query | Response |
|---|---|---|---|---|
| 1 | `POST /api/v1/social/users/{targetId}/follow` | Authenticated (`@RateLimited`) | — | `FollowActionResponse` (`status: FOLLOWING` nếu Public, `REQUESTED` nếu Private) |
| 2 | `DELETE /api/v1/social/users/{targetId}/follow` | Authenticated | — | `Void` (hủy follow hoặc hủy follow request đang chờ) |
| 3 | `DELETE /api/v1/social/followers/{followerId}` | Authenticated | — | `Void` (gỡ 1 người ra khỏi danh sách follower của mình) |
| 4 | `GET /api/v1/social/users/{targetId}/followers` | Authenticated | `?q=&cursor=&limit=20` | `CursorPageResult<SocialUserItemResponse>` (chặn nếu target Private & viewer chưa follow) |
| 5 | `GET /api/v1/social/users/{targetId}/following` | Authenticated | `?q=&cursor=&limit=20` | `CursorPageResult<SocialUserItemResponse>` |
| 6 | `GET /api/v1/social/users/{targetId}/mutual-followers` | Authenticated | `?cursor=&limit=20` | `CursorPageResult<SocialUserItemResponse>` |
| 7 | `GET /api/v1/social/follow-requests/incoming` | Authenticated | `?cursor=&limit=20` | `CursorPageResult<FollowRequestItemResponse>` |
| 8 | `POST /api/v1/social/follow-requests/{requestId}/accept` | Authenticated | — | `Void` |
| 9 | `POST /api/v1/social/follow-requests/{requestId}/reject` | Authenticated | — | `Void` |
| 10 | `POST /api/v1/social/users/{targetId}/block` | Authenticated | — | `Void` (chặn 2 chiều & cắt sạch mọi follow/request/close-friend) |
| 11 | `DELETE /api/v1/social/users/{targetId}/block` | Authenticated | — | `Void` |
| 12 | `GET /api/v1/social/blocks` | Authenticated | `?cursor=&limit=20` | `CursorPageResult<SocialUserItemResponse>` |
| 13 | `POST /api/v1/social/users/{targetId}/restrict` | Authenticated | — | `Void` |
| 14 | `DELETE /api/v1/social/users/{targetId}/restrict` | Authenticated | — | `Void` |
| 15 | `PUT /api/v1/social/users/{targetId}/mute` | Authenticated | `UpdateMuteRequest` (`mutePosts`, `muteStories`, `muteNotes`) | `MuteSettingResponse` |
| 16 | `POST /api/v1/social/close-friends/{friendId}` | Authenticated | — | `Void` |
| 17 | `DELETE /api/v1/social/close-friends/{friendId}` & `GET /api/v1/social/close-friends` | Authenticated | `?cursor=&limit=50` | `Void` / `CursorPageResult<SocialUserItemResponse>` |

---

## 6. Sơ Đồ Tuần Tự (`sequenceDiagram`) Chặn 2 Chiều Nguyên Tử

```mermaid
sequenceDiagram
    participant Client
    participant Ctrl as BlockRestrictController
    participant Svc as BlockRestrictService
    participant DB as PostgreSQL (Social Tables)
    participant UserCounter as IUserStatsCounterFacade
    participant Cache as ISocialCacheStore (Redis)
    participant Outbox as IDomainEventPublisher

    Client->>Ctrl: POST /api/v1/social/users/{B}/block (actor = A)
    Ctrl->>Svc: blockUser(A, B)
    Svc->>DB: INSERT user_blocks(A, B) ON CONFLICT DO NOTHING
    Svc->>DB: DELETE follows WHERE (A->B) -> wasAFollowingB
    Svc->>DB: DELETE follows WHERE (B->A) -> wasBFollowingA
    Svc->>DB: CANCEL follow_requests cả 2 chiều & DELETE close_friends(A, B), (B, A)
    alt wasAFollowingB == true
        Svc->>UserCounter: incrementFollowing(A, -1) & incrementFollowers(B, -1)
    end
    alt wasBFollowingA == true
        Svc->>UserCounter: incrementFollowing(B, -1) & incrementFollowers(A, -1)
    end
    Svc->>Cache: evictBlockAndCloseFriendsCache(A, B)
    Svc->>Outbox: publish(UserBlockedEvent A -> B)
    Svc-->>Client: 200 OK
```
