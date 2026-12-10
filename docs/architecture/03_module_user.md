# 03. Module `user` — Tài Khoản, RBAC, Hồ Sơ Instagram, Bio Links & Quyền Riêng Tư

> [!IMPORTANT]
> Module `user` được thiết kế chuẩn **Instagram hiện đại 100%**: hỗ trợ tối đa **5 Bio Links sắp xếp thứ tự**, **tài khoản Personal / Creator / Business**, **Pronouns**, **chế độ Riêng tư & Cài đặt tương tác (Tag / Mention / Comment / Message Request / Ẩn lượt thích)**, **lịch sử giữ chỗ `username` cũ 14 ngày chống chiếm đoạt**, **tạm khóa & xóa mềm 30 ngày**, cùng **RBAC đầy đủ (`roles` + `permissions`)**.

---

## 1. Cây Thư Mục Riêng Của Module `user`

```text
cntt.dev.backend.user/
├── api/                                                    # CONTRACT CÔNG KHAI CHO MODULE KHÁC
│   ├── [I] IUserIdentityFacade.java
│   ├── [I] IUserQueryFacade.java
│   ├── [I] IUserPrivacyFacade.java
│   ├── [I] IUserStatsCounterFacade.java
│   ├── [R] RegisterUserCommand.java
│   ├── [R] CreateOAuthUserCommand.java
│   ├── [R] UserIdentityView.java
│   ├── [R] UserSummaryView.java
│   └── [R] UserPrivacyRuleView.java
├── event/                                                  # SỰ KIỆN PHÁT QUA OUTBOX -> KAFKA
│   ├── [A] BaseUserEvent.java
│   ├── [C] UserRegisteredEvent.java
│   ├── [C] UserProfileUpdatedEvent.java
│   ├── [C] UserPrivacyChangedEvent.java
│   └── [C] UserStatusChangedEvent.java
└── internal/                                               # ĐÓNG GÓI NỘI BỘ (CẤM IMPORT CHÉO)
    ├── cache/
    │   ├── [I] IUserCacheStore.java
    │   └── [C] RedisUserCacheStore.java
    ├── config/
    │   ├── [C] UserSecurityRouteProvider.java
    │   └── [C] SystemAdminBootstrapRunner.java
    ├── controller/
    │   ├── [C] UserAccountController.java
    │   ├── [C] UserProfileController.java
    │   ├── [C] UserSettingsController.java
    │   └── [C] AdminUserController.java
    ├── dto/
    │   ├── [R] UpdateProfileRequest.java
    │   ├── [R] UpsertBioLinkRequest.java
    │   ├── [R] ReorderBioLinksRequest.java
    │   ├── [R] ChangeUsernameRequest.java
    │   ├── [R] ChangePasswordRequest.java
    │   ├── [R] UpdatePrivacySettingsRequest.java
    │   ├── [R] SwitchAccountTypeRequest.java
    │   ├── [R] AdminChangeUserStatusRequest.java
    │   ├── [R] AdminAssignRolesRequest.java
    │   ├── [R] MyAccountResponse.java
    │   ├── [R] PublicProfileResponse.java
    │   ├── [R] BioLinkResponse.java
    │   ├── [R] PrivacySettingsResponse.java
    │   └── [R] UserCardResponse.java
    ├── entity/
    │   ├── [C] UserEntity.java
    │   ├── [C] UserProfileEntity.java
    │   ├── [C] UserBioLinkEntity.java
    │   ├── [C] UserSettingsEntity.java
    │   ├── [C] UsernameHistoryEntity.java
    │   ├── [C] RoleEntity.java
    │   ├── [C] PermissionEntity.java
    │   ├── [C] RolePermissionEntity.java
    │   ├── [R] RolePermissionId.java
    │   ├── [C] UserRoleEntity.java
    │   ├── [R] UserRoleId.java
    │   ├── [E] UserStatus.java
    │   ├── [E] Gender.java
    │   ├── [E] AccountType.java
    │   ├── [E] BioLinkType.java
    │   ├── [E] AudienceScope.java
    │   └── [E] SystemRoleCode.java
    ├── exception/
    │   ├── [E] UserErrorCode.java
    │   ├── [A] UserDomainException.java
    │   ├── [C] UserNotFoundException.java
    │   ├── [C] IdentifierAlreadyTakenException.java
    │   ├── [C] UsernameCooldownException.java
    │   ├── [C] BioLinkLimitExceededException.java
    │   ├── [C] InvalidCurrentPasswordException.java
    │   └── [C] WeakPasswordException.java
    ├── mapper/
    │   └── [I] UserMapper.java
    ├── policy/
    │   ├── [I] IPasswordPolicyRule.java
    │   ├── [I] IPasswordPolicyValidator.java
    │   ├── [I] IBreachedPasswordPort.java
    │   ├── [I] IUsernamePolicyValidator.java
    │   ├── [C] CompositePasswordPolicyValidator.java
    │   ├── [C] PasswordLengthAndCharsetRule.java
    │   ├── [C] PasswordPersonalInfoRule.java
    │   ├── [C] PasswordBreachedRule.java
    │   ├── [C] LocalTopBreachedPasswordAdapter.java
    │   └── [C] InstagramUsernamePolicyValidator.java
    ├── repository/
    │   ├── [I] UserRepository.java
    │   ├── [I] UserProfileRepository.java
    │   ├── [I] UserBioLinkRepository.java
    │   ├── [I] UserSettingsRepository.java
    │   ├── [I] UsernameHistoryRepository.java
    │   ├── [I] RoleRepository.java
    │   └── [I] PermissionRepository.java
    └── service/
        ├── [I] IUserAccountUseCase.java
        ├── [C] UserAccountService.java
        ├── [I] IUserProfileUseCase.java
        ├── [C] UserProfileService.java
        ├── [I] IUserSettingsUseCase.java
        ├── [C] UserSettingsService.java
        ├── [I] IAdminUserUseCase.java
        ├── [C] AdminUserService.java
        ├── [C] UserPermissionLookupAdapter.java
        └── [C] UserFacadeAdapter.java
```

---

## 2. Phân Tích Thiết Kế SOLID & Giải Thích Toàn Bộ 89 Class/Interface Trong `user`

### 2.1. Tổng Quan Thiết Kế SOLID Của Module `user`

- **Single Responsibility (SRP)**: Thay vì dồn vào một `UserController` và `UserService` khổng lồ, nghiệp vụ được tách thành **4 trục UseCase & Controller độc lập**: Tài khoản (`UserAccount`), Hồ sơ & Bio Links (`UserProfile`), Quyền riêng tư (`UserSettings`) và Quản trị RBAC (`AdminUser`).
- **Open/Closed (OCP)**: Chuỗi `IPasswordPolicyRule` (`PasswordLengthAndCharsetRule`, `PasswordPersonalInfoRule`, `PasswordBreachedRule`) cho phép bổ sung quy tắc mật khẩu mới mà không sửa `CompositePasswordPolicyValidator`.
- **Interface Segregation (ISP)**: `user.api` chia thành **4 Facade chuyên biệt** (`IUserIdentityFacade`, `IUserQueryFacade`, `IUserPrivacyFacade`, `IUserStatsCounterFacade`) thay vì một Mega-Facade làm lộ `passwordHash` cho các module chỉ đọc.
- **Dependency Inversion (DIP)**: `UserPermissionLookupAdapter` triển khai `IPermissionLookupPort` của `security`; `PasswordBreachedRule` phụ thuộc `IBreachedPasswordPort` để dễ nâng cấp từ danh sách local sang HIBP k-Anonymity API.

### 2.2. Giải Thích Chi Tiết Từng Package & File (89/89)

#### `user.api` — Public Contract Cho Module Khác (9 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `IUserIdentityFacade` | `[I]` Interface | **ISP + DIP** | Facade chuyên dụng chỉ dành cho module `auth`: đăng ký user mới, tạo/tìm user OAuth, tìm theo identifier (email/phone/username) kèm `passwordHash` & `status`, đánh dấu xác thực email/phone, reset password và ghi nhận `lastLoginAt`. |
| `IUserQueryFacade` | `[I]` Interface | **ISP + DIP** | Facade chỉ đọc dữ liệu công khai dành cho `post`, `story`, `chat`, `social`, `notification`: lấy `UserSummaryView` đơn lẻ hoặc hàng loạt (batch theo `Set<UUID>` chống N+1) và tra `userId` từ `username`. |
| `IUserPrivacyFacade` | `[I]` Interface | **ISP + DIP** | Facade cung cấp cấu hình riêng tư (`UserPrivacyRuleView`) để `social`, `post`, `story`, `chat` quyết định có cần Follow Request, cho phép tag/mention/comment hay chặn tin nhắn người lạ hay không. |
| `IUserStatsCounterFacade` | `[I]` Interface | **ISP + DIP** | Facade cập nhật nguyên tử (atomic delta) các bộ đếm phi chuẩn hóa trên `user_profiles`: `postsCount`, `reelsCount`, `followersCount`, `followingCount`. |
| `RegisterUserCommand` | `[R]` Record | **SRP** | Command DTO truyền từ `auth` sang `user` khi đăng ký truyền thống (username, email/phone, mật khẩu thô, tên hiển thị, ngày sinh) để `user` chạy policy kiểm tra và lưu DB. |
| `CreateOAuthUserCommand` | `[R]` Record | **SRP** | Command DTO truyền từ `auth` khi người dùng đăng nhập lần đầu qua Google/Apple (email đã xác thực từ provider, tên hiển thị, avatar URL, gợi ý username). |
| `UserIdentityView` | `[R]` Record | **ISP + SRP** | View nội bộ chỉ trả cho `auth` chứa `userId`, `username`, `email`, `phone`, `passwordHash`, `status`, `roles`, `emailVerified`, `phoneVerified` phục vụ xác thực. |
| `UserSummaryView` | `[R]` Record | **ISP + SRP** | View công khai nhẹ (`userId`, `username`, `fullName`, `avatarUrl`, `verified`, `accountType`, `status`) không chứa dữ liệu nhạy cảm, dùng để hiển thị avatar/tác giả ở mọi module khác. |
| `UserPrivacyRuleView` | `[R]` Record | **ISP + SRP** | View chứa các cờ riêng tư (`privateAccount`, `showActivityStatus`, `allowTagsFrom`, `allowMentionsFrom`, `allowCommentsFrom`, `allowMessageRequests`, `hideLikeAndViewCounts`) được cache Redis để kiểm tra siêu nhanh. |

#### `user.event` — Domain Events Phát Qua Outbox → Kafka (5 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `BaseUserEvent` | `[A]` Abstract | **LSP + DRY** | Kế thừa `BaseDomainEvent` của `common`, gắn sẵn `aggregateType = "USER"`, `userId` và định tuyến topic `instagram.user.events`. |
| `UserRegisteredEvent` | `[C]` Class | **OCP** | Phát khi tài khoản mới được tạo để các module lắng nghe (gửi email chào mừng, khởi tạo chỉ mục tìm kiếm, gợi ý kết nối ban đầu). |
| `UserProfileUpdatedEvent` | `[C]` Class | **OCP** | Phát khi `username`, `fullName`, `avatarUrl` hoặc `verified` thay đổi để các module đồng bộ snapshot tác giả và xóa cache liên quan. |
| `UserPrivacyChangedEvent` | `[C]` Class | **OCP** | Phát khi user bật/tắt `privateAccount` (ví dụ chuyển Private → Public để module `social` tự động duyệt các Follow Request đang treo). |
| `UserStatusChangedEvent` | `[C]` Class | **OCP** | Phát khi trạng thái chuyển sang `DEACTIVATED`, `PENDING_DELETION` hoặc `SUSPENDED` để `auth`/`security` thu hồi toàn bộ phiên và `feed`/`post` ẩn nội dung. |

#### `user.internal.cache` (2 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `IUserCacheStore` | `[I]` Interface | **DIP** | Hợp đồng cache Read-Through / Invalidate cho `UserSummaryView`, `UserPrivacyRuleView` và hồ sơ công khai theo `userId`/`username`. |
| `RedisUserCacheStore` | `[C]` Class | **SRP + DIP** | Thực thi `IUserCacheStore` trên Redis hỗ trợ `MGET` hàng loạt cho `getSummariesByIds(...)` và tự động hủy cache ngay khi hồ sơ/quyền riêng tư/trạng thái cập nhật. |

#### `user.internal.config` (2 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `UserSecurityRouteProvider` | `[C]` Class | **OCP** | Thực thi `ISecurityRouteProvider` của `common`: đăng ký các route công khai (xem profile công khai, kiểm tra khả dụng username) và khóa toàn bộ `/api/v1/admin/users/**` cho `ROLE_ADMIN`. |
| `SystemAdminBootstrapRunner` | `[C]` Class | **SRP** | `ApplicationRunner` chạy idempotent khi khởi động: đảm bảo các Role/Permission hệ thống tồn tại và khởi tạo tài khoản Super Admin đầu tiên từ biến môi trường nếu chưa có. |

#### `user.internal.controller` (4 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `UserAccountController` | `[C]` Class | **SRP** | REST Controller (`/api/v1/users/me/account/**`) xử lý xem tài khoản cá nhân, đổi `username`, đổi mật khẩu, tạm khóa tài khoản (`deactivate`) và lên lịch/hủy xóa vĩnh viễn 30 ngày. |
| `UserProfileController` | `[C]` Class | **SRP** | REST Controller (`/api/v1/users/**`) xử lý xem profile công khai theo `username`, cập nhật hồ sơ, đổi loại tài khoản (Personal/Creator/Business), CRUD & sắp xếp tối đa 5 Bio Links và tìm kiếm người dùng. |
| `UserSettingsController` | `[C]` Class | **SRP** | REST Controller (`/api/v1/users/me/settings/privacy`) cho phép người dùng đọc và cập nhật toàn bộ cài đặt quyền riêng tư & phạm vi tương tác. |
| `AdminUserController` | `[C]` Class | **SRP** | REST Controller (`/api/v1/admin/users/**`, yêu cầu quyền RBAC quản trị) phục vụ khóa/mở tài khoản vi phạm, cấp/gỡ tích xanh và phân quyền Role cho người dùng. |

#### `user.internal.dto` (14 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `UpdateProfileRequest` | `[R]` Record | **SRP** | Request cập nhật thông tin hồ sơ (`fullName`, `bio`, `pronouns`, `avatarMediaId`, `gender`, `customGender`, `category`, `showCategoryLabel`, email/phone kinh doanh). |
| `UpsertBioLinkRequest` | `[R]` Record | **SRP** | Request thêm mới hoặc chỉnh sửa 1 liên kết Bio Link (`title`, `url`, `linkType`). |
| `ReorderBioLinksRequest` | `[R]` Record | **SRP** | Request sắp xếp lại thứ tự hiển thị (`List<UUID> orderedLinkIds`) của tối đa 5 Bio Links trên trang cá nhân. |
| `ChangeUsernameRequest` | `[R]` Record | **SRP** | Request đổi `username` mới, kích hoạt kiểm tra định dạng chuẩn Instagram, tính duy nhất, giữ chỗ 14 ngày và cooldown. |
| `ChangePasswordRequest` | `[R]` Record | **SRP** | Request đổi mật khẩu gồm `currentPassword` (xác minh chính chủ) và `newPassword` (chạy qua `IPasswordPolicyValidator`). |
| `UpdatePrivacySettingsRequest` | `[R]` Record | **SRP** | Request cập nhật chế độ `privateAccount`, `showActivityStatus`, `hideLikeAndViewCounts` và các `AudienceScope` cho tag/mention/comment/message. |
| `SwitchAccountTypeRequest` | `[R]` Record | **SRP** | Request chuyển đổi tài khoản giữa `PERSONAL`, `CREATOR` và `BUSINESS` kèm `category` hiển thị chuyên nghiệp. |
| `AdminChangeUserStatusRequest` | `[R]` Record | **SRP** | Request quản trị thay đổi `UserStatus` (`SUSPENDED`, `ACTIVE`, ...) kèm lý do xử lý kỷ luật để ghi audit. |
| `AdminAssignRolesRequest` | `[R]` Record | **SRP** | Request quản trị gán tập mã Role (`Set<String> roleCodes`) cho một người dùng cụ thể. |
| `MyAccountResponse` | `[R]` Record | **SRP** | Response chi tiết chỉ dành cho chính chủ (gồm email/phone đã che một phần, ngày sinh, thời điểm được đổi username kế tiếp, trạng thái xác thực và lịch xóa nếu có). |
| `PublicProfileResponse` | `[R]` Record | **SRP** | Response hồ sơ trang cá nhân hiển thị công khai (thông tin profile, tích xanh, danh sách Bio Links theo thứ tự, 4 bộ đếm, cờ `privateAccount` và ngữ cảnh người xem). |
| `BioLinkResponse` | `[R]` Record | **SRP** | Response đại diện một liên kết Bio Link (`id`, `title`, `url`, `linkType`, `displayOrder`). |
| `PrivacySettingsResponse` | `[R]` Record | **SRP** | Response trả về toàn bộ cấu hình quyền riêng tư hiện tại của người dùng trong màn hình Settings. |
| `UserCardResponse` | `[R]` Record | **SRP** | Response thẻ người dùng gọn nhẹ (`userId`, `username`, `fullName`, `avatarUrl`, `verified`) trả về trong danh sách tìm kiếm hoặc gợi ý. |

#### `user.internal.entity` — Domain Entities, Composite Keys & Enums (17 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `UserEntity` | `[C]` Class | **SRP + LSP** | Aggregate root bảng `users` (kế thừa `AuditableEntity`): quản lý định danh (`username`, `email`, `phone`, `passwordHash`), giới tính, ngày sinh, `status`, thời điểm đổi username/tạm khóa/lên lịch xóa cùng logic domain `canLogin()`, `changeUsername(...)`. |
| `UserProfileEntity` | `[C]` Class | **SRP** | Entity bảng `user_profiles` (quan hệ 1-1 chia sẻ PK `user_id`): lưu thông tin hiển thị công khai (`fullName`, `bio`, `pronouns`, avatar, `accountType`, `category`, tích xanh `verified`) và 4 bộ đếm phi chuẩn hóa. |
| `UserBioLinkEntity` | `[C]` Class | **SRP + LSP** | Entity bảng `user_bio_links` (kế thừa `AuditableEntity`): lưu tối đa 5 liên kết bên ngoài gắn trên hồ sơ với `title`, `url`, `linkType` và `displayOrder`. |
| `UserSettingsEntity` | `[C]` Class | **SRP** | Entity bảng `user_settings` (quan hệ 1-1 chia sẻ PK `user_id`): lưu chế độ tài khoản riêng tư, hiển thị trạng thái online, ẩn lượt thích/xem và 4 quy tắc `AudienceScope`. |
| `UsernameHistoryEntity` | `[C]` Class | **SRP + LSP** | Entity bảng `username_history` (kế thừa `BaseEntity` bất biến): ghi lịch sử `oldUsername` → `newUsername` kèm `reservedUntil` (14 ngày) chống người khác chiếm đoạt username cũ ngay lập tức. |
| `RoleEntity` | `[C]` Class | **SRP + LSP** | Entity bảng `roles` (kế thừa `AuditableEntity`): định nghĩa vai trò RBAC (`code`, `name`, `defaultRole`, `systemRole`) để gán cho người dùng. |
| `PermissionEntity` | `[C]` Class | **SRP** | Entity bảng `permissions`: định nghĩa từng quyền hạt mịn (`code`, `module`, mô tả) như `USER_SUSPEND`, `POST_REMOVE`, `ROLE_ASSIGN`. |
| `RolePermissionEntity` | `[C]` Class | **SRP** | Entity bảng nối `role_permissions` ánh xạ quan hệ nhiều-nhiều giữa `RoleEntity` và `PermissionEntity` kèm `grantedAt`. |
| `RolePermissionId` | `[R]` Record | **SRP** | `@Embeddable` khóa chính phức hợp `(roleId, permissionId)` của `RolePermissionEntity`. |
| `UserRoleEntity` | `[C]` Class | **SRP** | Entity bảng nối `user_roles` ánh xạ nhiều-nhiều giữa `UserEntity` và `RoleEntity` kèm audit `assignedAt`, `assignedBy`. |
| `UserRoleId` | `[R]` Record | **SRP** | `@Embeddable` khóa chính phức hợp `(userId, roleId)` của `UserRoleEntity`. |
| `UserStatus` | `[E]` Enum | **SRP** | Vòng đời trạng thái tài khoản: `ACTIVE`, `DEACTIVATED` (tự tạm khóa), `PENDING_DELETION` (chờ xóa sau 30 ngày), `SUSPENDED` (bị quản trị khóa), `DELETED`. |
| `Gender` | `[E]` Enum | **SRP** | Tùy chọn giới tính chuẩn Instagram: `MALE`, `FEMALE`, `CUSTOM`, `PREFER_NOT_TO_SAY`. |
| `AccountType` | `[E]` Enum | **SRP** | Phân loại tài khoản: `PERSONAL`, `CREATOR`, `BUSINESS` (mở khóa danh mục ngành nghề và thông tin liên hệ công khai). |
| `BioLinkType` | `[E]` Enum | **SRP** | Phân loại liên kết tiểu sử: `EXTERNAL`, `FACEBOOK`, `THREADS`, `YOUTUBE`, `TIKTOK`, `OTHER` để hiển thị icon đúng chuẩn. |
| `AudienceScope` | `[E]` Enum | **SRP** | Phạm vi đối tượng được phép tương tác (`EVERYONE`, `PEOPLE_YOU_FOLLOW`, `FOLLOWERS`, `NO_ONE`) áp dụng cho tag, mention, comment, message request. |
| `SystemRoleCode` | `[E]` Enum | **SRP** | Tập hằng mã vai trò mặc định của hệ thống (`USER`, `MODERATOR`, `ADMIN`) dùng cho seeding và kiểm tra bảo vệ không cho xóa system role. |

#### `user.internal.exception` (8 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `UserErrorCode` | `[E]` Enum | **OCP** | Thực thi `IErrorCode` của `common`, định nghĩa đầy đủ mã lỗi và HTTP status cho module `user` (`USER_NOT_FOUND`, `IDENTIFIER_TAKEN`, `USERNAME_COOLDOWN`, `BIO_LINK_LIMIT_EXCEEDED`, `WEAK_PASSWORD`...). |
| `UserDomainException` | `[A]` Abstract | **LSP + OCP** | Exception nền của module `user` kế thừa `BaseDomainException`, giúp tách ranh giới lỗi domain của `user`. |
| `UserNotFoundException` | `[C]` Class | **LSP** | Ném `404` khi không tìm thấy người dùng theo `userId` hoặc `username`. |
| `IdentifierAlreadyTakenException` | `[C]` Class | **LSP** | Ném `409 Conflict` khi `username`, `email` hoặc `phone` đã thuộc về tài khoản khác (hoặc username đang trong cửa sổ giữ chỗ 14 ngày của chủ cũ). |
| `UsernameCooldownException` | `[C]` Class | **LSP** | Ném `429 / 400` kèm metadata thời điểm được phép đổi tiếp khi user đổi username quá tần suất cho phép (chuẩn Instagram: tối đa 2 lần trong 14 ngày). |
| `BioLinkLimitExceededException` | `[C]` Class | **LSP** | Ném `400` khi người dùng cố thêm Bio Link thứ 6 (vượt trần 5 liên kết). |
| `InvalidCurrentPasswordException` | `[C]` Class | **LSP** | Ném `400 / 401` khi người dùng nhập sai mật khẩu hiện tại trong luồng đổi mật khẩu. |
| `WeakPasswordException` | `[C]` Class | **LSP** | Ném `400` kèm danh sách lý do vi phạm khi mật khẩu không vượt qua chuỗi `IPasswordPolicyRule`. |

#### `user.internal.mapper` (1 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `UserMapper` | `[I]` Interface | **SRP** | MapStruct mapper chuyển đổi gọn sạch giữa Entities (`UserEntity`, `UserProfileEntity`, `UserBioLinkEntity`, `UserSettingsEntity`) sang API Views và Response DTOs mà không làm bẩn tầng Service. |

#### `user.internal.policy` — Chuỗi Chính Sách Mật Khẩu & Username (10 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `IPasswordPolicyRule` | `[I]` Interface | **OCP + SRP** | Contract cho một quy tắc kiểm tra mật khẩu độc lập (`evaluate(rawPassword, username, email) -> Optional<String>`). |
| `IPasswordPolicyValidator` | `[I]` Interface | **DIP** | Cổng tổng hợp đánh giá độ mạnh mật khẩu, ném `WeakPasswordException` nếu có bất kỳ quy tắc nào không đạt. |
| `IBreachedPasswordPort` | `[I]` Interface | **DIP (Hexagonal Port)** | Port kiểm tra mật khẩu có nằm trong cơ sở dữ liệu mật khẩu bị lộ hay không, giúp thay đổi dễ dàng giữa danh sách nội bộ và dịch vụ ngoài (HIBP). |
| `IUsernamePolicyValidator` | `[I]` Interface | **DIP** | Hợp đồng xác thực định dạng, từ khóa cấm và quy tắc cooldown/reserved của `username`. |
| `CompositePasswordPolicyValidator` | `[C]` Class | **OCP + Composite** | Inject `List<IPasswordPolicyRule>` do Spring tự gom, chạy lần lượt tất cả các rule và gom mọi lỗi vi phạm trả về cùng lúc cho UX rõ ràng. |
| `PasswordLengthAndCharsetRule` | `[C]` Class | **SRP + OCP** | Kiểm tra độ dài tối thiểu (≥ 8 ký tự), giới hạn tối đa tránh DoS hashing và yêu cầu độ phức tạp ký tự (chữ hoa, chữ thường, số/ký tự đặc biệt). |
| `PasswordPersonalInfoRule` | `[C]` Class | **SRP + OCP** | Từ chối mật khẩu chứa hoặc quá giống `username` hay phần tiền tố `email` của chính người dùng. |
| `PasswordBreachedRule` | `[C]` Class | **SRP + DIP** | Gọi `IBreachedPasswordPort` để chặn các mật khẩu phổ biến/đã bị rò rỉ (`12345678`, `password`, `qwerty`...). |
| `LocalTopBreachedPasswordAdapter` | `[C]` Class | **DIP** | Implementation mặc định của `IBreachedPasswordPort` nạp tập từ điển top mật khẩu yếu/bị lộ vào `Set` trong bộ nhớ để kiểm tra O(1) không tốn network call ở V1. |
| `InstagramUsernamePolicyValidator` | `[C]` Class | **SRP + DIP** | Thực thi `IUsernamePolicyValidator` theo đúng chuẩn Instagram: dài 3–30 ký tự, chỉ gồm `a-z`, `0-9`, `.`, `_`; không bắt đầu/kết thúc bằng dấu `.`, không có `..` liên tiếp và không trùng từ khóa hệ thống (`admin`, `explore`, `reels`, `api`...). |

#### `user.internal.repository` (7 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `UserRepository` | `[I]` Interface | **DIP** | JPA repository bảng `users`: tìm theo `username`/`email`/`phone` (case-insensitive), kiểm tra tồn tại, tải kèm roles và tìm tài khoản quá hạn `PENDING_DELETION`. |
| `UserProfileRepository` | `[I]` Interface | **DIP** | JPA repository bảng `user_profiles`: truy vấn hàng loạt theo `Set<UUID>`, tìm kiếm full-text/trigram theo `username`/`fullName` và câu lệnh `UPDATE ... SET count = GREATEST(0, count + :delta)` nguyên tử. |
| `UserBioLinkRepository` | `[I]` Interface | **DIP** | JPA repository bảng `user_bio_links`: đếm số liên kết hiện có (chặn > 5), lấy danh sách theo `displayOrder ASC` và xóa theo `(id, userId)`. |
| `UserSettingsRepository` | `[I]` Interface | **DIP** | JPA repository bảng `user_settings` đọc/lưu cài đặt quyền riêng tư theo `userId`. |
| `UsernameHistoryRepository` | `[I]` Interface | **DIP** | JPA repository bảng `username_history`: kiểm tra `oldUsername` có đang trong thời gian giữ chỗ `reservedUntil > now` cho người dùng khác hay không và đếm số lần đổi trong 14 ngày gần nhất. |
| `RoleRepository` | `[I]` Interface | **DIP** | JPA repository bảng `roles`: tra cứu theo `code`, lấy role mặc định (`is_default = true`) khi đăng ký user mới. |
| `PermissionRepository` | `[I]` Interface | **DIP** | JPA repository bảng `permissions`: truy vấn tập mã quyền hiệu lực từ danh sách `roleCodes` phục vụ `UserPermissionLookupAdapter`. |

#### `user.internal.service` (10 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `IUserAccountUseCase` | `[I]` Interface | **ISP + DIP** | UseCase quản lý vòng đời tài khoản cá nhân: xem tài khoản, đổi username, đổi mật khẩu, tạm khóa, lên lịch xóa và hủy lịch xóa 30 ngày. |
| `UserAccountService` | `[C]` Class | **SRP** | Thực thi `IUserAccountUseCase`: điều phối `IUsernamePolicyValidator`, `IPasswordPolicyValidator`, `IPasswordHasher`, ghi `UsernameHistoryEntity`, hủy cache và phát `UserRegisteredEvent` / `UserStatusChangedEvent` qua Outbox. |
| `IUserProfileUseCase` | `[I]` Interface | **ISP + DIP** | UseCase quản lý hồ sơ công khai, chuyển đổi `AccountType`, CRUD & sắp xếp Bio Links và tìm kiếm người dùng theo Cursor Pagination. |
| `UserProfileService` | `[C]` Class | **SRP** | Thực thi `IUserProfileUseCase`: kiểm tra giới hạn 5 Bio Links, cập nhật profile, xóa cache `IUserCacheStore` và phát `UserProfileUpdatedEvent`. |
| `IUserSettingsUseCase` | `[I]` Interface | **ISP + DIP** | UseCase đọc và cập nhật cài đặt quyền riêng tư (`privateAccount`, các `AudienceScope`, ẩn lượt thích). |
| `UserSettingsService` | `[C]` Class | **SRP** | Thực thi `IUserSettingsUseCase`: lưu `UserSettingsEntity`, xóa cache `UserPrivacyRuleView` và phát `UserPrivacyChangedEvent` khi cờ `privateAccount` thay đổi. |
| `IAdminUserUseCase` | `[I]` Interface | **ISP + DIP** | UseCase dành riêng cho quản trị viên: thay đổi trạng thái kỷ luật (`SUSPENDED`/`ACTIVE`), cấp/thu hồi tích xanh và phân công vai trò RBAC. |
| `AdminUserService` | `[C]` Class | **SRP** | Thực thi `IAdminUserUseCase`: bảo vệ không cho tự hạ quyền Super Admin cuối cùng, cập nhật `user_roles`, hủy cache quyền và phát `UserStatusChangedEvent` để thu hồi JWT tức thì. |
| `UserPermissionLookupAdapter` | `[C]` Class | **DIP (Hexagonal Adapter)** | Thực thi `IPermissionLookupPort` của module `security`: tra cứu quyền của `roleCodes` từ `PermissionRepository` kết hợp cache Redis (`sec:role-perms:{roleCode}`). |
| `UserFacadeAdapter` | `[C]` Class | **ISP + Facade** | Adapter công khai của module `user`, thực thi cả 4 interface trong `user.api` (`IUserIdentityFacade`, `IUserQueryFacade`, `IUserPrivacyFacade`, `IUserStatsCounterFacade`) bằng cách ủy quyền cho các service nội bộ và `IUserCacheStore`. |

---

## 3. Sơ Đồ Class UML (`classDiagram`) Của Module `user`

### 3.1. Sơ đồ Public API Facades, UseCases & Policies

```mermaid
classDiagram
    class IUserIdentityFacade {
        <<interface>>
        +registerUser(RegisterUserCommand cmd) UserIdentityView
        +findOrCreateOAuthUser(CreateOAuthUserCommand cmd) UserIdentityView
        +findByIdentifier(String identifier) Optional~UserIdentityView~
        +findById(UUID userId) Optional~UserIdentityView~
        +markEmailVerified(UUID userId, Instant verifiedAt) void
        +markPhoneVerified(UUID userId, Instant verifiedAt) void
        +resetPasswordHash(UUID userId, String rawNewPassword) void
        +recordLoginSuccess(UUID userId, Instant loginAt) void
    }

    class IUserQueryFacade {
        <<interface>>
        +getSummary(UUID userId) Optional~UserSummaryView~
        +getSummariesByIds(Set~UUID~ userIds) Map~UUID,UserSummaryView~
        +findIdByUsername(String username) Optional~UUID~
    }

    class IUserPrivacyFacade {
        <<interface>>
        +getPrivacyRules(UUID userId) UserPrivacyRuleView
    }

    class IUserStatsCounterFacade {
        <<interface>>
        +incrementPosts(UUID userId, int delta) void
        +incrementReels(UUID userId, int delta) void
        +incrementFollowers(UUID userId, int delta) void
        +incrementFollowing(UUID userId, int delta) void
    }

    class UserFacadeAdapter {
        -IUserAccountUseCase accountUseCase
        -IUserProfileUseCase profileUseCase
        -IUserSettingsUseCase settingsUseCase
        -UserProfileRepository profileRepository
    }

    class IUserAccountUseCase {
        <<interface>>
        +getMyAccount(UUID userId) MyAccountResponse
        +changeUsername(UUID userId, ChangeUsernameRequest req) MyAccountResponse
        +changePassword(UUID userId, ChangePasswordRequest req) void
        +deactivateAccount(UUID userId) void
        +scheduleAccountDeletion(UUID userId) void
        +cancelAccountDeletion(UUID userId) void
    }

    class IUserProfileUseCase {
        <<interface>>
        +getPublicProfile(String username, UUID viewerId) PublicProfileResponse
        +updateProfile(UUID userId, UpdateProfileRequest req) PublicProfileResponse
        +switchAccountType(UUID userId, SwitchAccountTypeRequest req) PublicProfileResponse
        +addBioLink(UUID userId, UpsertBioLinkRequest req) BioLinkResponse
        +updateBioLink(UUID userId, UUID linkId, UpsertBioLinkRequest req) BioLinkResponse
        +deleteBioLink(UUID userId, UUID linkId) void
        +reorderBioLinks(UUID userId, ReorderBioLinksRequest req) List~BioLinkResponse~
        +searchUsers(String keyword, String cursor, int limit) CursorPageResult~UserCardResponse~
    }

    class IUserSettingsUseCase {
        <<interface>>
        +getPrivacySettings(UUID userId) PrivacySettingsResponse
        +updatePrivacySettings(UUID userId, UpdatePrivacySettingsRequest req) PrivacySettingsResponse
    }

    class IPasswordPolicyValidator {
        <<interface>>
        +validate(String rawPassword, String username, String email) void
    }

    class IPasswordPolicyRule {
        <<interface>>
        +evaluate(String rawPassword, String username, String email) Optional~String~
    }

    class CompositePasswordPolicyValidator {
        -List~IPasswordPolicyRule~ rules
    }

    class UserAccountService
    class UserProfileService
    class UserSettingsService
    class PasswordLengthAndCharsetRule
    class PasswordPersonalInfoRule
    class PasswordBreachedRule
    class IBreachedPasswordPort {
        <<interface>>
        +isBreached(String rawPassword) boolean
    }
    class LocalTopBreachedPasswordAdapter
    class IUsernamePolicyValidator {
        <<interface>>
        +validate(String username, UUID ownerId) void
    }
    class InstagramUsernamePolicyValidator
    class IPasswordHasher {
        <<interface>>
    }
    class IDomainEventPublisher {
        <<interface>>
    }

    UserFacadeAdapter ..|> IUserIdentityFacade : implements
    UserFacadeAdapter ..|> IUserQueryFacade : implements
    UserFacadeAdapter ..|> IUserPrivacyFacade : implements
    UserFacadeAdapter ..|> IUserStatsCounterFacade : implements
    UserFacadeAdapter --> IUserAccountUseCase : injects
    UserFacadeAdapter --> IUserProfileUseCase : injects
    UserFacadeAdapter --> IUserSettingsUseCase : injects
    UserAccountService ..|> IUserAccountUseCase : implements
    UserProfileService ..|> IUserProfileUseCase : implements
    UserSettingsService ..|> IUserSettingsUseCase : implements
    UserAccountService --> IPasswordPolicyValidator : injects
    UserAccountService --> IUsernamePolicyValidator : injects
    UserAccountService ..> IPasswordHasher : imports (common)
    UserAccountService ..> IDomainEventPublisher : imports (common)
    InstagramUsernamePolicyValidator ..|> IUsernamePolicyValidator : implements
    CompositePasswordPolicyValidator ..|> IPasswordPolicyValidator : implements
    CompositePasswordPolicyValidator o-- IPasswordPolicyRule : injects List
    PasswordLengthAndCharsetRule ..|> IPasswordPolicyRule : implements
    PasswordPersonalInfoRule ..|> IPasswordPolicyRule : implements
    PasswordBreachedRule ..|> IPasswordPolicyRule : implements
    PasswordBreachedRule --> IBreachedPasswordPort : injects
    LocalTopBreachedPasswordAdapter ..|> IBreachedPasswordPort : implements
```

### 3.2. Sơ đồ Domain Entities & Exceptions Của Module `user`

```mermaid
classDiagram
    class AuditableEntity {
        <<abstract>>
        #UUID id
        #Instant createdAt
        #Instant updatedAt
        #long version
    }

    class UserEntity {
        -String username
        -String email
        -String phone
        -String passwordHash
        -Instant emailVerifiedAt
        -Instant phoneVerifiedAt
        -Instant usernameChangedAt
        -Gender gender
        -String customGender
        -LocalDate dateOfBirth
        -UserStatus status
        -Instant deactivatedAt
        -Instant deletionScheduledAt
        +canLogin() boolean
        +changeUsername(String next, Instant now) UsernameHistoryEntity
    }

    class UserProfileEntity {
        -UUID userId
        -String fullName
        -String bio
        -String pronouns
        -UUID avatarMediaId
        -String avatarUrl
        -AccountType accountType
        -String category
        -boolean showCategoryLabel
        -String publicBusinessEmail
        -String publicBusinessPhone
        -boolean verified
        -int postsCount
        -int reelsCount
        -int followersCount
        -int followingCount
    }

    class UserBioLinkEntity {
        -String title
        -String url
        -BioLinkType linkType
        -short displayOrder
    }

    class UserSettingsEntity {
        -UUID userId
        -boolean privateAccount
        -boolean showActivityStatus
        -AudienceScope allowTagsFrom
        -AudienceScope allowMentionsFrom
        -AudienceScope allowCommentsFrom
        -AudienceScope allowMessageRequests
        -boolean hideLikeAndViewCounts
    }

    class UsernameHistoryEntity {
        -String oldUsername
        -String newUsername
        -Instant changedAt
        -Instant reservedUntil
    }

    class RoleEntity {
        -String code
        -String name
        -boolean defaultRole
        -boolean systemRole
    }

    class PermissionEntity {
        -String code
        -String module
    }

    class UserRoleEntity {
        -UserRoleId id
        -Instant assignedAt
        -UUID assignedBy
    }

    class RolePermissionEntity {
        -RolePermissionId id
        -Instant grantedAt
    }

    class UserDomainException {
        <<abstract>>
    }

    class BaseDomainException {
        <<abstract>>
    }
    class IErrorCode {
        <<interface>>
    }
    class UserErrorCode {
        <<enumeration>>
    }
    class SystemRoleCode {
        <<enumeration>>
        USER
        MODERATOR
        ADMIN
    }
    class UserNotFoundException
    class IdentifierAlreadyTakenException
    class UsernameCooldownException
    class BioLinkLimitExceededException
    class InvalidCurrentPasswordException
    class WeakPasswordException

    UserEntity --|> AuditableEntity : extends (common)
    UserBioLinkEntity --|> AuditableEntity : extends (common)
    RoleEntity --|> AuditableEntity : extends (common)
    UserEntity "1" *-- "1" UserProfileEntity : owns (1-1)
    UserEntity "1" *-- "1" UserSettingsEntity : owns (1-1)
    UserEntity "1" *-- "0..5" UserBioLinkEntity : owns (max 5)
    UserEntity "1" *-- "0..*" UsernameHistoryEntity : owns
    UserEntity "1" *-- "1..*" UserRoleEntity : owns
    UserRoleEntity "*" --> "1" RoleEntity : references
    RoleEntity "1" *-- "0..*" RolePermissionEntity : owns
    RoleEntity ..> SystemRoleCode : seeded with
    RolePermissionEntity "*" --> "1" PermissionEntity : references
    UserDomainException --|> BaseDomainException : extends (common)
    UserNotFoundException --|> UserDomainException : extends
    IdentifierAlreadyTakenException --|> UserDomainException : extends
    UsernameCooldownException --|> UserDomainException : extends
    BioLinkLimitExceededException --|> UserDomainException : extends
    InvalidCurrentPasswordException --|> UserDomainException : extends
    WeakPasswordException --|> UserDomainException : extends
    UserErrorCode ..|> IErrorCode : implements (common)
    UserDomainException --> UserErrorCode : uses
```

### 3.3. Sơ đồ Controllers, Admin, Repositories, Cache, Mapper, Events & Adapters

```mermaid
classDiagram
    class UserAccountController
    class UserProfileController
    class UserSettingsController
    class AdminUserController
    class IAdminUserUseCase {
        <<interface>>
        +changeUserStatus(UUID userId, AdminChangeUserStatusRequest req) void
        +assignRoles(UUID userId, AdminAssignRolesRequest req, UUID adminId) void
    }
    class AdminUserService
    class AdminChangeUserStatusRequest {
        <<record>>
    }
    class AdminAssignRolesRequest {
        <<record>>
    }
    class UserSecurityRouteProvider
    class SystemAdminBootstrapRunner
    class UserPermissionLookupAdapter
    class ISecurityRouteProvider {
        <<interface>>
    }
    class IPermissionLookupPort {
        <<interface>>
    }

    class IUserCacheStore {
        <<interface>>
    }
    class RedisUserCacheStore
    class UserMapper {
        <<interface>>
    }
    class UserRepository {
        <<interface>>
    }
    class UserProfileRepository {
        <<interface>>
    }
    class UserBioLinkRepository {
        <<interface>>
    }
    class UserSettingsRepository {
        <<interface>>
    }
    class UsernameHistoryRepository {
        <<interface>>
    }
    class RoleRepository {
        <<interface>>
    }
    class PermissionRepository {
        <<interface>>
    }

    class BaseDomainEvent {
        <<abstract>>
    }
    class BaseUserEvent {
        <<abstract>>
        -UUID userId
    }
    class UserRegisteredEvent
    class UserProfileUpdatedEvent
    class UserPrivacyChangedEvent
    class UserStatusChangedEvent

    UserAccountController --> IUserAccountUseCase : injects
    UserProfileController --> IUserProfileUseCase : injects
    UserSettingsController --> IUserSettingsUseCase : injects
    AdminUserController --> IAdminUserUseCase : injects
    AdminUserController ..> AdminChangeUserStatusRequest : receives
    AdminUserController ..> AdminAssignRolesRequest : receives
    AdminUserService ..|> IAdminUserUseCase : implements
    AdminUserService --> UserRepository : injects
    AdminUserService --> RoleRepository : injects
    AdminUserService --> IUserCacheStore : injects
    UserAccountService --> UserRepository : injects
    UserAccountService --> RoleRepository : injects
    UserAccountService --> UsernameHistoryRepository : injects
    UserAccountService --> IUserCacheStore : injects
    UserAccountService --> UserMapper : injects
    UserProfileService --> UserProfileRepository : injects
    UserProfileService --> UserBioLinkRepository : injects
    UserProfileService --> IUserCacheStore : injects
    UserProfileService --> UserMapper : injects
    UserSettingsService --> UserSettingsRepository : injects
    UserSettingsService --> IUserCacheStore : injects
    RedisUserCacheStore ..|> IUserCacheStore : implements
    UserSecurityRouteProvider ..|> ISecurityRouteProvider : implements (common)
    SystemAdminBootstrapRunner --> UserRepository : injects
    SystemAdminBootstrapRunner --> RoleRepository : injects
    UserPermissionLookupAdapter ..|> IPermissionLookupPort : implements (security)
    UserPermissionLookupAdapter --> PermissionRepository : injects
    BaseUserEvent --|> BaseDomainEvent : extends (common)
    UserRegisteredEvent --|> BaseUserEvent : extends
    UserProfileUpdatedEvent --|> BaseUserEvent : extends
    UserPrivacyChangedEvent --|> BaseUserEvent : extends
    UserStatusChangedEvent --|> BaseUserEvent : extends
```

### 3.4. Sơ đồ API Views, Commands, Request/Response DTOs, Composite Keys & Domain Enums

```mermaid
classDiagram
    class RegisterUserCommand {
        <<record>>
    }
    class CreateOAuthUserCommand {
        <<record>>
    }
    class UserIdentityView {
        <<record>>
    }
    class UserSummaryView {
        <<record>>
    }
    class UserPrivacyRuleView {
        <<record>>
    }

    class UpdateProfileRequest {
        <<record>>
    }
    class UpsertBioLinkRequest {
        <<record>>
    }
    class ReorderBioLinksRequest {
        <<record>>
    }
    class ChangeUsernameRequest {
        <<record>>
    }
    class ChangePasswordRequest {
        <<record>>
    }
    class UpdatePrivacySettingsRequest {
        <<record>>
    }
    class SwitchAccountTypeRequest {
        <<record>>
    }
    class MyAccountResponse {
        <<record>>
    }
    class PublicProfileResponse {
        <<record>>
    }
    class BioLinkResponse {
        <<record>>
    }
    class PrivacySettingsResponse {
        <<record>>
    }
    class UserCardResponse {
        <<record>>
    }

    class UserRoleId {
        <<record>>
    }
    class RolePermissionId {
        <<record>>
    }
    class UserStatus {
        <<enumeration>>
    }
    class Gender {
        <<enumeration>>
    }
    class AccountType {
        <<enumeration>>
    }
    class BioLinkType {
        <<enumeration>>
    }
    class AudienceScope {
        <<enumeration>>
    }

    IUserIdentityFacade ..> RegisterUserCommand : accepts
    IUserIdentityFacade ..> CreateOAuthUserCommand : accepts
    IUserIdentityFacade ..> UserIdentityView : returns
    IUserQueryFacade ..> UserSummaryView : returns
    IUserPrivacyFacade ..> UserPrivacyRuleView : returns
    UserAccountController ..> ChangeUsernameRequest : receives
    UserAccountController ..> ChangePasswordRequest : receives
    UserAccountController ..> MyAccountResponse : returns
    UserProfileController ..> UpdateProfileRequest : receives
    UserProfileController ..> UpsertBioLinkRequest : receives
    UserProfileController ..> ReorderBioLinksRequest : receives
    UserProfileController ..> SwitchAccountTypeRequest : receives
    UserProfileController ..> PublicProfileResponse : returns
    UserProfileController ..> BioLinkResponse : returns
    UserProfileController ..> UserCardResponse : returns
    UserSettingsController ..> UpdatePrivacySettingsRequest : receives
    UserSettingsController ..> PrivacySettingsResponse : returns
    UserRoleEntity *-- UserRoleId : embeddedId
    RolePermissionEntity *-- RolePermissionId : embeddedId
    UserEntity --> UserStatus : uses
    UserEntity --> Gender : uses
    UserProfileEntity --> AccountType : uses
    UserBioLinkEntity --> BioLinkType : uses
    UserSettingsEntity --> AudienceScope : uses
```

---

## 4. Sơ Đồ Database 9 Bảng Chuẩn Instagram (`V2__user_identity_rbac_profile_init.sql`)

```mermaid
erDiagram
    ROLES ||--o{ ROLE_PERMISSIONS : "contains"
    PERMISSIONS ||--o{ ROLE_PERMISSIONS : "assigned_to"
    ROLES ||--o{ USER_ROLES : "granted_in"
    USERS ||--o{ USER_ROLES : "has_role"
    USERS ||--|| USER_PROFILES : "owns_profile"
    USERS ||--|| USER_SETTINGS : "owns_settings"
    USERS ||--o{ USER_BIO_LINKS : "has_up_to_5"
    USERS ||--o{ USERNAME_HISTORY : "reserves_old_names"

    ROLES {
        uuid id PK "UUIDv7"
        varchar code UK "USER, MODERATOR, ADMIN"
        varchar name "not null"
        varchar description "nullable"
        boolean is_default "partial unique where true"
        boolean is_system "not null, default true"
        timestamptz created_at "not null"
        timestamptz updated_at "not null"
        bigint version "not null, default 0"
    }

    PERMISSIONS {
        uuid id PK "UUIDv7"
        varchar code UK "USER_SUSPEND, POST_DELETE, VERIFY_BADGE..."
        varchar module "USER, POST, SOCIAL, CHAT"
        varchar description "nullable"
        timestamptz created_at "not null"
    }

    ROLE_PERMISSIONS {
        uuid role_id PK "FK -> roles.id ON DELETE CASCADE"
        uuid permission_id PK "FK -> permissions.id ON DELETE CASCADE"
        timestamptz granted_at "not null"
    }

    USERS {
        uuid id PK "UUIDv7"
        varchar username UK "len 30, unique lower(username)"
        varchar email UK "len 255, nullable, unique lower(email)"
        varchar phone UK "len 20, nullable, partial unique"
        varchar password_hash "len 255, nullable for OAuth-only"
        timestamptz email_verified_at "nullable"
        timestamptz phone_verified_at "nullable"
        timestamptz username_changed_at "nullable"
        timestamptz last_login_at "nullable"
        varchar gender "MALE, FEMALE, CUSTOM, PREFER_NOT_TO_SAY"
        varchar custom_gender "len 50, nullable"
        date date_of_birth "nullable"
        varchar status "ACTIVE, DEACTIVATED, SUSPENDED, PENDING_DELETION"
        timestamptz deactivated_at "nullable"
        timestamptz deletion_scheduled_at "nullable, +30 days"
        timestamptz created_at "not null"
        timestamptz updated_at "not null"
        bigint version "not null, default 0"
    }

    USER_ROLES {
        uuid user_id PK "FK -> users.id ON DELETE CASCADE"
        uuid role_id PK "FK -> roles.id ON DELETE RESTRICT"
        timestamptz assigned_at "not null"
        uuid assigned_by FK "nullable, FK -> users.id ON DELETE SET NULL"
    }

    USER_PROFILES {
        uuid user_id PK "PK & FK -> users.id ON DELETE CASCADE"
        varchar full_name "len 64, nullable"
        varchar bio "len 150, nullable"
        varchar pronouns "len 40, nullable"
        uuid avatar_media_id "nullable, ref media module"
        varchar avatar_url "len 500, nullable"
        varchar account_type "PERSONAL, CREATOR, BUSINESS"
        varchar category "len 60, nullable"
        boolean show_category_label "not null, default false"
        varchar public_business_email "len 255, nullable"
        varchar public_business_phone "len 20, nullable"
        boolean is_verified "not null, default false"
        timestamptz verified_at "nullable"
        int posts_count "not null, default 0"
        int reels_count "not null, default 0"
        int followers_count "not null, default 0"
        int following_count "not null, default 0"
        timestamptz created_at "not null"
        timestamptz updated_at "not null"
        bigint version "not null, default 0"
    }

    USER_BIO_LINKS {
        uuid id PK "UUIDv7"
        uuid user_id FK "FK -> users.id ON DELETE CASCADE"
        varchar title "len 45, nullable"
        varchar url "len 500, not null"
        varchar link_type "EXTERNAL, FACEBOOK, THREADS"
        smallint display_order "0..4, unique (user_id, display_order)"
        timestamptz created_at "not null"
        timestamptz updated_at "not null"
        bigint version "not null, default 0"
    }

    USER_SETTINGS {
        uuid user_id PK "PK & FK -> users.id ON DELETE CASCADE"
        boolean is_private "not null, default false"
        boolean show_activity_status "not null, default true"
        varchar allow_tags_from "EVERYONE, PEOPLE_YOU_FOLLOW, NO_ONE"
        varchar allow_mentions_from "EVERYONE, PEOPLE_YOU_FOLLOW, NO_ONE"
        varchar allow_comments_from "EVERYONE, PEOPLE_YOU_FOLLOW, FOLLOWERS, OFF"
        varchar allow_message_requests "EVERYONE, NO_ONE"
        boolean hide_like_and_view_counts "not null, default false"
        timestamptz updated_at "not null"
        bigint version "not null, default 0"
    }

    USERNAME_HISTORY {
        uuid id PK "UUIDv7"
        uuid user_id FK "FK -> users.id ON DELETE CASCADE"
        varchar old_username "len 30, not null"
        varchar new_username "len 30, not null"
        timestamptz changed_at "not null"
        timestamptz reserved_until "not null, changed_at + 14 days"
    }
```

### Redis Keys & Kafka Topics Của Module `user`

- **Redis Cache Keys**:
  - `user:summary:{userId}` → JSON `UserSummaryView` (TTL 30 phút) — Batch `MGET` khi render Feed/Comment/Chat.
  - `user:privacy:{userId}` → JSON `UserPrivacyRuleView` (TTL 30 phút) — Xóa cache lập tức khi sửa `user_settings`.
  - `user:uname-id:{lowercaseUsername}` → `userId` (TTL 30 phút) — Tra cứu nhanh profile URL `/{username}`.
- **Kafka Topics**:
  - `instagram.user.registered` (`UserRegisteredEvent`)
  - `instagram.user.profile-updated` (`UserProfileUpdatedEvent`)
  - `instagram.user.privacy-changed` (`UserPrivacyChangedEvent` — khi `isPrivate` đổi từ `true → false`, module `social` lắng nghe để tự động duyệt toàn bộ `follow_requests` đang chờ giống hệt Instagram thật!)
  - `instagram.user.status-changed` (`UserStatusChangedEvent`)

---

## 5. Đặc Tả Đầy Đủ 18 REST API Của Module `user`

| # | Method & Path | Quyền | Request | Response | Nghiệp vụ Instagram chính |
|---|---|---|---|---|---|
| 1 | `GET /api/v1/users/me` | Authenticated | — | `MyAccountResponse` | Lấy đầy đủ thông tin tài khoản, profile, bio links, settings của chính mình. |
| 2 | `PATCH /api/v1/users/me/username` | Authenticated | `ChangeUsernameRequest` (`username`) | `MyAccountResponse` | Kiểm tra cooldown 14 ngày; giữ chỗ `old_username` 14 ngày trong `username_history` cho chính chủ (người khác không lấy được). |
| 3 | `POST /api/v1/users/me/password` | Authenticated | `ChangePasswordRequest` (`currentPassword`, `newPassword`) | `Void` | Kiểm tra `IPasswordPolicyValidator`, đổi hash, phát `UserStatusChangedEvent` / thu hồi các thiết bị khác. |
| 4 | `POST /api/v1/users/me/deactivate` | Authenticated | — | `Void` | Tạm ẩn tài khoản (`DEACTIVATED`), ẩn khỏi tìm kiếm & thu hồi phiên. |
| 5 | `DELETE /api/v1/users/me` | Authenticated | — | `Void` | Lên lịch xóa vĩnh viễn sau 30 ngày (`PENDING_DELETION`, `deletion_scheduled_at = now() + 30d`). |
| 6 | `POST /api/v1/users/me/cancel-deletion` | Authenticated | — | `MyAccountResponse` | Hủy lệnh xóa nếu đăng nhập lại trong vòng 30 ngày ân hạn. |
| 7 | `GET /api/v1/users/{username}` | Optional Auth | Path `username` | `PublicProfileResponse` | Trả hồ sơ công khai, bio links, counters (không lộ `email`, `phone`, `dateOfBirth`). |
| 8 | `PATCH /api/v1/users/me/profile` | Authenticated | `UpdateProfileRequest` (`fullName`, `bio`, `pronouns`, `avatarMediaId`, `gender`, `customGender`) | `PublicProfileResponse` | Cập nhật hồ sơ, xóa Redis cache, phát `UserProfileUpdatedEvent`. |
| 9 | `PUT /api/v1/users/me/account-type` | Authenticated | `SwitchAccountTypeRequest` (`accountType`, `category`, `showCategoryLabel`, `publicBusinessEmail`, `publicBusinessPhone`) | `PublicProfileResponse` | Chuyển đổi qua lại `PERSONAL`, `CREATOR`, `BUSINESS` (lưu ý: `CREATOR`/`BUSINESS` bắt buộc tắt `is_private` giống Instagram). |
| 10 | `POST /api/v1/users/me/bio-links` | Authenticated | `UpsertBioLinkRequest` (`title`, `url`, `linkType`) | `BioLinkResponse` | Thêm link mới vào bio (chặn tối đa **5 links** bằng `BioLinkLimitExceededException`). |
| 11 | `PUT /api/v1/users/me/bio-links/{linkId}` | Authenticated | `UpsertBioLinkRequest` | `BioLinkResponse` | Sửa tiêu đề / URL của link trong bio. |
| 12 | `DELETE /api/v1/users/me/bio-links/{linkId}` | Authenticated | — | `Void` | Xóa link và dồn lại `display_order`. |
| 13 | `PUT /api/v1/users/me/bio-links/reorder` | Authenticated | `ReorderBioLinksRequest` (`orderedLinkIds`) | `List<BioLinkResponse>` | Kéo thả sắp xếp thứ tự 5 link trên hồ sơ. |
| 14 | `GET /api/v1/users/me/settings` | Authenticated | — | `PrivacySettingsResponse` | Xem cấu hình quyền riêng tư & tương tác. |
| 15 | `PATCH /api/v1/users/me/settings` | Authenticated | `UpdatePrivacySettingsRequest` | `PrivacySettingsResponse` | Đổi Public/Private, Activity Status, Tag/Mention/Comment/DM scope; nếu tắt Private thì phát `UserPrivacyChangedEvent`. |
| 16 | `GET /api/v1/users/search` | Authenticated | `?q=keyword&cursor=...&limit=20` | `CursorPageResult<UserCardResponse>` | Tìm kiếm theo prefix `username` & `full_name` (loại trừ tài khoản `DEACTIVATED`/`SUSPENDED`). |
| 17 | `PATCH /api/v1/admin/users/{userId}/status` | Permission `USER_MODERATE` | `AdminChangeUserStatusRequest` (`status`, `reason`) | `Void` | Khóa hoặc mở khóa tài khoản vi phạm, bật/tắt tích xanh `is_verified`. |
| 18 | `PUT /api/v1/admin/users/{userId}/roles` | Permission `ROLE_ASSIGN` | `AdminAssignRolesRequest` (`roleCodes`) | `Void` | Gán nhiều Role cho người dùng qua bảng `user_roles`. |

---

## 6. Sơ Đồ Tuần Tự (`sequenceDiagram`) Đổi `username` Chuẩn Instagram (Giữ Chỗ 14 Ngày)

```mermaid
sequenceDiagram
    participant Client
    participant Ctrl as UserAccountController
    participant Svc as UserAccountService
    participant Policy as InstagramUsernamePolicyValidator
    participant HistRepo as UsernameHistoryRepository
    participant UserRepo as UserRepository
    participant Cache as IUserCacheStore
    participant Outbox as IDomainEventPublisher

    Client->>Ctrl: PATCH /api/v1/users/me/username (newUsername)
    Ctrl->>Svc: changeUsername(userId, req)
    Svc->>UserRepo: findById(userId)
    Svc->>Policy: validateSyntaxAndReservedWords(newUsername)
    Svc->>HistRepo: findActiveReservation(newUsername, now)
    alt newUsername đang được giữ chỗ 14 ngày bởi user KHÁC
        HistRepo-->>Svc: Reserved by otherUserId
        Svc-->>Client: 409 USER_USERNAME_TAKEN
    else Không bị user khác giữ chỗ (hoặc chính là tên cũ của chính mình)
        Svc->>Svc: Kiểm tra cooldown 14 ngày (trừ trường hợp quay lại tên cũ của chính mình trong 14 ngày!)
        Svc->>UserRepo: existsByUsernameIgnoreCase(newUsername)
        Svc->>HistRepo: save(UsernameHistoryEntity reservedUntil = now + 14d)
        Svc->>UserRepo: save(user with newUsername & usernameChangedAt = now)
        Svc->>Cache: evictUserAndOldUsername(userId, oldUsername, newUsername)
        Svc->>Outbox: publish(UserProfileUpdatedEvent)
        Svc-->>Ctrl: MyAccountResponse
        Ctrl-->>Client: 200 OK ApiResponse~MyAccountResponse~
    end
```
