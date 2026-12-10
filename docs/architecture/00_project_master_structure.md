# 00. Kiến Trúc Tổng Thể & Sơ Đồ Thư Mục Toàn Dự Án (Chuẩn Instagram + SOLID)

> [!IMPORTANT]
> Đây là **tiêu chuẩn kiến trúc chuẩn hóa từ đầu (Greenfield Standard)** cho dự án Instagram Clone quy mô thực tế, không bị ràng buộc bởi code cũ. Mỗi module được thiết kế độc lập trong **1 file đặc tả riêng biệt**, tuân thủ nghiêm ngặt **Modular Monolith + SOLID + Clean Hexagonal Ports/Adapters**.

---

## 1. Danh Sách 11 Module Độc Lập (Mỗi Module = 1 Tài Liệu Riêng)

```mermaid
flowchart TD
    subgraph Foundation["Tầng Nền Tảng Kỹ Thuật"]
        M01["01. common (Shared Kernel, Outbox, RateLimit, Base Entities, Exceptions)"]
        M02["02. security (JWT Engine, Filter Chain, Token Revocation, RBAC Evaluator)"]
    end

    subgraph CoreIdentity["Tầng Định Danh & Tài Khoản"]
        M03["03. user (Users, Profiles, 5 Bio Links, Privacy Settings, RBAC, Username History)"]
        M04["04. auth (Signup OTP, Login, 2FA TOTP/Backup, OAuth2 Strategy, Device Sessions)"]
    end

    subgraph CoreSocial["Tầng Mạng Xã Hội & Nội Dung"]
        M05["05. social (Follow, Private Follow Request, Block, Restrict, Mute, Close Friends)"]
        M06["06. media (Presigned S3 Upload, Image/Video Transcoding Pipeline, Variants)"]
        M07["07. post (Posts, Carousels, Reels, Collabs, Tags, Hashtags, Likes, Comments, Saves)"]
        M08["08. story (24h Stories, Close-Friends Audience, Stickers, Views, Highlights)"]
    end

    subgraph RealtimeDiscovery["Tầng Phân Phối & Thời Gian Thực"]
        M09["09. feed (Hybrid Fan-out Home Feed, Reels Feed, Explore Ranking)"]
        M10["10. chat (1-1 & Group DM, Message Requests, Reactions, Reply, Seen, Presence)"]
        M11["11. notification (Aggregated Inbox, Realtime WebSocket/Push, User Preferences)"]
    end

    M02 -->|"imports common"| M01
    M03 -->|"imports common"| M01
    M04 -->|"imports user.api"| M03
    M04 -->|"imports security"| M02
    M05 -->|"imports user.api"| M03
    M06 -->|"imports common"| M01
    M07 -->|"imports user.api + social.api"| M05
    M07 -->|"imports media.api"| M06
    M08 -->|"imports user.api + social.api"| M05
    M08 -->|"imports media.api"| M06
    M09 -.->|"consumes Kafka + imports post.api"| M07
    M09 -.->|"consumes Kafka + imports social.api"| M05
    M10 -->|"imports user.api + social.api + media.api"| M05
    M11 -.->|"consumes Kafka (post)"| M07
    M11 -.->|"consumes Kafka (social)"| M05
    M11 -.->|"consumes Kafka (chat)"| M10
```

> [!TIP]
> **Quy ước đọc mũi tên trong toàn bộ sơ đồ `classDiagram` (`01` → `11`)**:
> - `A --|> B : extends` → `A` kế thừa lớp trừu tượng/lớp cha `B`
> - `A ..|> B : implements` → `A` triển khai interface `B`
> - `A --> B : injects` → `A` được Spring inject 1 bean `B` qua constructor (DIP)
> - `A o-- B : injects List` → `A` inject tập `List<B>` (OCP Strategy / Policy / Rule chain)
> - `A ..> B : imports (<module>.api)` → `A` gọi sang contract công khai của module khác (tuyệt đối không gọi `*.internal.*`)
> - `A *-- B : owns` → Quan hệ hợp thành vòng đời (xóa `A` kéo theo xóa `B`)

| Mã tài liệu | Module | File đặc tả riêng biệt |
|---|---|---|
| `00b` | Phân tích bài toán thực tế (Toàn hệ thống & 11 Module) | [00b_real_world_problems_analysis.md](./00b_real_world_problems_analysis.md) |
| `01` | `common` (Shared Kernel, Outbox, Rate Limit, Base Entities) | [01_module_common.md](./01_module_common.md) |
| `02` | `security` (JWT + `kid` Rotation, 3-Tier Revocation, RBAC Evaluator) | [02_module_security.md](./02_module_security.md) |
| `03` | `user` (Users, RBAC, Profiles, 5 Bio Links, Privacy Settings, Username History) | [03_module_user.md](./03_module_user.md) |
| `04` | `auth` (Signup OTP, Login, 2FA TOTP/Backup, OAuth2, Device Sessions & Grace Rotation) | [04_module_auth.md](./04_module_auth.md) |
| `05` | `social` (Follow, Private Request Batch, Bidirectional Block, Restrict, Mute, Close Friends) | [05_module_social.md](./05_module_social.md) |
| `06` | `media` (Presigned S3/MinIO Upload, Magic-Byte, EXIF Strip, Variant Pipeline, Orphan Cleanup) | [06_module_media.md](./06_module_media.md) |
| `07` | `post` (Posts, Carousels, Reels, Collabs, Photo Tags, Likes, MongoDB 2-Level Comments, Saved) | [07_module_post.md](./07_module_post.md) |
| `08` | `story` (24h Stories, Close Friends Guard, Stickers, Redis Story Ring, Views, Highlights) | [08_module_story.md](./08_module_story.md) |
| `09` | `feed` (Hybrid Fan-out Home Feed, Following Chrono, Reels, Explore, Post-Filter, Cold Start) | [09_module_feed.md](./09_module_feed.md) |
| `10` | `chat` (1-1 & Group DM, Message Requests, Multi-Node WS + Redis PubSub, Presence) | [10_module_chat.md](./10_module_chat.md) |
| `11` | `notification` (Aggregated Inbox, Undo Ghost-Cleanup, Idempotent Kafka, Multi-Channel Push) | [11_module_notification.md](./11_module_notification.md) |

---

## 2. Tiêu Chuẩn Kiến Trúc Bắt Buộc Cho Mọi Module

1. **Đóng gói 3 vùng (`api` / `event` / `internal`)**:
   - `<module>.api`: Chỉ chứa `interface` Facade/Port và `record` View/Command bất biến. Module khác **chỉ được phép import `<module>.api` và `<module>.event`**.
   - `<module>.event`: Các sự kiện nghiệp vụ kế thừa `BaseDomainEvent` phát qua Transactional Outbox → Kafka.
   - `<module>.internal`: Toàn bộ Controller, UseCase/Service, Policy/Strategy, Entity/Document, Repository, Cache, Mapper, Exception nội bộ — **cấm tuyệt đối truy cập chéo** (kiểm soát tự động bằng ArchUnit test).
2. **Ký hiệu phân loại file trên cây thư mục**:
   - `[I]` = `interface` | `[A]` = `abstract class` | `[C]` = `class` | `[R]` = `record` | `[E]` = `enum` | `[@]` = `@interface` (Custom Annotation)
3. **Kiểu khóa chính chuẩn Instagram quy mô lớn**:
   - Dùng **`UUID` (UUIDv7 — chuẩn sắp xếp theo thời gian thực)** kiểu native `uuid` 16-byte của PostgreSQL 18 cho toàn bộ thực thể định danh.

---

## 3. Cây Thư Mục & Danh Sách Đầy Đủ Các File Toàn Dự Án

```text
instagram-clone/
├── docker-compose.yml
└── backend/
    ├── pom.xml
    └── src/
        ├── main/
        │   ├── java/cntt/dev/backend/
        │   │   ├── [C] InstagramCloneApplication.java
        │   │   │
        │   │   ├── common/                                                 # 01. MODULE COMMON
        │   │   │   ├── clock/
        │   │   │   │   ├── [I] IClockProvider.java
        │   │   │   │   └── [C] SystemUtcClockProvider.java
        │   │   │   ├── config/
        │   │   │   │   ├── [C] JacksonConfig.java
        │   │   │   │   ├── [C] JpaAuditingConfig.java
        │   │   │   │   ├── [C] KafkaConfig.java
        │   │   │   │   ├── [C] MongoConfig.java
        │   │   │   │   ├── [C] RedisConfig.java
        │   │   │   │   └── [C] WebSocketStompConfig.java
        │   │   │   ├── crypto/
        │   │   │   │   ├── [I] IPasswordHasher.java
        │   │   │   │   ├── [I] IPasswordVerifier.java
        │   │   │   │   ├── [I] ISecretCipher.java
        │   │   │   │   ├── [I] ITokenDigester.java
        │   │   │   │   ├── [C] CryptoConfig.java
        │   │   │   │   ├── [C] DelegatingPasswordCryptoAdapter.java
        │   │   │   │   ├── [C] AesGcmSecretCipher.java
        │   │   │   │   └── [C] Sha256TokenDigester.java
        │   │   │   ├── domain/
        │   │   │   │   ├── [A] BaseEntity.java
        │   │   │   │   ├── [A] AuditableEntity.java
        │   │   │   │   └── [A] SoftDeletableEntity.java
        │   │   │   ├── event/
        │   │   │   │   ├── [I] IDomainEvent.java
        │   │   │   │   ├── [A] BaseDomainEvent.java
        │   │   │   │   ├── [I] IDomainEventPublisher.java
        │   │   │   │   ├── [E] OutboxStatus.java
        │   │   │   │   ├── [C] OutboxEventEntity.java
        │   │   │   │   ├── [I] OutboxEventRepository.java
        │   │   │   │   ├── [C] TransactionalOutboxPublisher.java
        │   │   │   │   └── [C] OutboxRelayScheduler.java
        │   │   │   ├── exception/
        │   │   │   │   ├── [I] IErrorCode.java
        │   │   │   │   ├── [A] BaseDomainException.java
        │   │   │   │   ├── [E] CommonErrorCode.java
        │   │   │   │   ├── [C] CommonException.java
        │   │   │   │   └── [C] GlobalExceptionHandler.java
        │   │   │   ├── pagination/
        │   │   │   │   ├── [I] ICursorCodec.java
        │   │   │   │   ├── [C] Base64JsonCursorCodec.java
        │   │   │   │   ├── [R] CursorPageQuery.java
        │   │   │   │   ├── [R] CursorPageResult.java
        │   │   │   │   ├── [R] OffsetPageQuery.java
        │   │   │   │   └── [R] OffsetPageResult.java
        │   │   │   ├── ratelimit/
        │   │   │   │   ├── [@] RateLimited.java
        │   │   │   │   ├── [E] RateLimitKeyStrategy.java
        │   │   │   │   ├── [R] RateLimitDecision.java
        │   │   │   │   ├── [I] IRateLimiter.java
        │   │   │   │   ├── [C] RedisSlidingWindowRateLimiter.java
        │   │   │   │   └── [C] RateLimitAspect.java
        │   │   │   ├── response/
        │   │   │   │   ├── [R] ApiResponse.java
        │   │   │   │   └── [R] ValidationErrorDetail.java
        │   │   │   ├── security/
        │   │   │   │   ├── [I] ISecurityRouteProvider.java
        │   │   │   │   ├── [I] ICurrentUserProvider.java
        │   │   │   │   ├── [R] AuthenticatedPrincipal.java
        │   │   │   │   └── [R] EndpointRule.java
        │   │   │   └── web/
        │   │   │       ├── [I] IClientContextResolver.java
        │   │   │       ├── [R] ClientContext.java
        │   │   │       ├── [C] ServletClientContextResolver.java
        │   │   │       └── [C] CorrelationTraceFilter.java
        │   │   │
        │   │   ├── security/                                               # 02. MODULE SECURITY
        │   │   │   ├── config/
        │   │   │   │   ├── [R] JwtProperties.java
        │   │   │   │   ├── [R] CorsProperties.java
        │   │   │   │   └── [C] SecurityFilterChainConfig.java
        │   │   │   ├── context/
        │   │   │   │   └── [C] SpringSecurityCurrentUserProvider.java
        │   │   │   ├── filter/
        │   │   │   │   ├── [C] BearerTokenAuthenticationFilter.java
        │   │   │   │   ├── [C] JsonAuthenticationEntryPoint.java
        │   │   │   │   └── [C] JsonAccessDeniedHandler.java
        │   │   │   ├── permission/
        │   │   │   │   ├── [I] IPermissionLookupPort.java
        │   │   │   │   └── [C] CustomPermissionEvaluator.java
        │   │   │   ├── revocation/
        │   │   │   │   ├── [I] IAccessTokenRevocationStore.java
        │   │   │   │   └── [C] RedisAccessTokenRevocationStore.java
        │   │   │   └── token/
        │   │   │       ├── [I] IAccessTokenIssuer.java
        │   │   │       ├── [I] IAccessTokenVerifier.java
        │   │   │       ├── [I] IRefreshTokenGenerator.java
        │   │   │       ├── [R] AccessTokenClaims.java
        │   │   │       ├── [R] IssuedAccessToken.java
        │   │   │       ├── [R] IssuedRefreshToken.java
        │   │   │       ├── [C] JjwtAccessTokenAdapter.java
        │   │   │       └── [C] SecureRandomRefreshTokenGenerator.java
        │   │   │
        │   │   ├── user/                                                   # 03. MODULE USER
        │   │   │   ├── api/
        │   │   │   │   ├── [I] IUserIdentityFacade.java
        │   │   │   │   ├── [I] IUserQueryFacade.java
        │   │   │   │   ├── [I] IUserPrivacyFacade.java
        │   │   │   │   ├── [I] IUserStatsCounterFacade.java
        │   │   │   │   ├── [R] RegisterUserCommand.java
        │   │   │   │   ├── [R] CreateOAuthUserCommand.java
        │   │   │   │   ├── [R] UserIdentityView.java
        │   │   │   │   ├── [R] UserSummaryView.java
        │   │   │   │   └── [R] UserPrivacyRuleView.java
        │   │   │   ├── event/
        │   │   │   │   ├── [A] BaseUserEvent.java
        │   │   │   │   ├── [C] UserRegisteredEvent.java
        │   │   │   │   ├── [C] UserProfileUpdatedEvent.java
        │   │   │   │   ├── [C] UserPrivacyChangedEvent.java
        │   │   │   │   └── [C] UserStatusChangedEvent.java
        │   │   │   └── internal/
        │   │   │       ├── cache/
        │   │   │       │   ├── [I] IUserCacheStore.java
        │   │   │       │   └── [C] RedisUserCacheStore.java
        │   │   │       ├── config/
        │   │   │       │   ├── [C] UserSecurityRouteProvider.java
        │   │   │       │   └── [C] SystemAdminBootstrapRunner.java
        │   │   │       ├── controller/
        │   │   │       │   ├── [C] UserAccountController.java
        │   │   │       │   ├── [C] UserProfileController.java
        │   │   │       │   ├── [C] UserSettingsController.java
        │   │   │       │   └── [C] AdminUserController.java
        │   │   │       ├── dto/
        │   │   │       │   ├── [R] UpdateProfileRequest.java
        │   │   │       │   ├── [R] UpsertBioLinkRequest.java
        │   │   │       │   ├── [R] ReorderBioLinksRequest.java
        │   │   │       │   ├── [R] ChangeUsernameRequest.java
        │   │   │       │   ├── [R] ChangePasswordRequest.java
        │   │   │       │   ├── [R] UpdatePrivacySettingsRequest.java
        │   │   │       │   ├── [R] SwitchAccountTypeRequest.java
        │   │   │       │   ├── [R] AdminChangeUserStatusRequest.java
        │   │   │       │   ├── [R] AdminAssignRolesRequest.java
        │   │   │       │   ├── [R] MyAccountResponse.java
        │   │   │       │   ├── [R] PublicProfileResponse.java
        │   │   │       │   ├── [R] BioLinkResponse.java
        │   │   │       │   ├── [R] PrivacySettingsResponse.java
        │   │   │       │   └── [R] UserCardResponse.java
        │   │   │       ├── entity/
        │   │   │       │   ├── [C] UserEntity.java
        │   │   │       │   ├── [C] UserProfileEntity.java
        │   │   │       │   ├── [C] UserBioLinkEntity.java
        │   │   │       │   ├── [C] UserSettingsEntity.java
        │   │   │       │   ├── [C] UsernameHistoryEntity.java
        │   │   │       │   ├── [C] RoleEntity.java
        │   │   │       │   ├── [C] PermissionEntity.java
        │   │   │       │   ├── [C] RolePermissionEntity.java
        │   │   │       │   ├── [R] RolePermissionId.java
        │   │   │       │   ├── [C] UserRoleEntity.java
        │   │   │       │   ├── [R] UserRoleId.java
        │   │   │       │   ├── [E] UserStatus.java
        │   │   │       │   ├── [E] Gender.java
        │   │   │       │   ├── [E] AccountType.java
        │   │   │       │   ├── [E] BioLinkType.java
        │   │   │       │   ├── [E] AudienceScope.java
        │   │   │       │   └── [E] SystemRoleCode.java
        │   │   │       ├── exception/
        │   │   │       │   ├── [E] UserErrorCode.java
        │   │   │       │   ├── [A] UserDomainException.java
        │   │   │       │   ├── [C] UserNotFoundException.java
        │   │   │       │   ├── [C] IdentifierAlreadyTakenException.java
        │   │   │       │   ├── [C] UsernameCooldownException.java
        │   │   │       │   ├── [C] BioLinkLimitExceededException.java
        │   │   │       │   ├── [C] InvalidCurrentPasswordException.java
        │   │   │       │   └── [C] WeakPasswordException.java
        │   │   │       ├── mapper/
        │   │   │       │   └── [I] UserMapper.java
        │   │   │       ├── policy/
        │   │   │       │   ├── [I] IPasswordPolicyRule.java
        │   │   │       │   ├── [I] IPasswordPolicyValidator.java
        │   │   │       │   ├── [I] IBreachedPasswordPort.java
        │   │   │       │   ├── [I] IUsernamePolicyValidator.java
        │   │   │       │   ├── [C] CompositePasswordPolicyValidator.java
        │   │   │       │   ├── [C] PasswordLengthAndCharsetRule.java
        │   │   │       │   ├── [C] PasswordPersonalInfoRule.java
        │   │   │       │   ├── [C] PasswordBreachedRule.java
        │   │   │       │   ├── [C] LocalTopBreachedPasswordAdapter.java
        │   │   │       │   └── [C] InstagramUsernamePolicyValidator.java
        │   │   │       ├── repository/
        │   │   │       │   ├── [I] UserRepository.java
        │   │   │       │   ├── [I] UserProfileRepository.java
        │   │   │       │   ├── [I] UserBioLinkRepository.java
        │   │   │       │   ├── [I] UserSettingsRepository.java
        │   │   │       │   ├── [I] UsernameHistoryRepository.java
        │   │   │       │   ├── [I] RoleRepository.java
        │   │   │       │   └── [I] PermissionRepository.java
        │   │   │       └── service/
        │   │   │           ├── [I] IUserAccountUseCase.java
        │   │   │           ├── [C] UserAccountService.java
        │   │   │           ├── [I] IUserProfileUseCase.java
        │   │   │           ├── [C] UserProfileService.java
        │   │   │           ├── [I] IUserSettingsUseCase.java
        │   │   │           ├── [C] UserSettingsService.java
        │   │   │           ├── [I] IAdminUserUseCase.java
        │   │   │           ├── [C] AdminUserService.java
        │   │   │           ├── [C] UserPermissionLookupAdapter.java
        │   │   │           └── [C] UserFacadeAdapter.java
        │   │   │
        │   │   ├── auth/                                                   # 04. MODULE AUTH
        │   │   │   ├── event/
        │   │   │   │   ├── [A] BaseAuthEvent.java
        │   │   │   │   ├── [C] NewDeviceLoginDetectedEvent.java
        │   │   │   │   ├── [C] RefreshTokenReuseDetectedEvent.java
        │   │   │   │   └── [C] AllSessionsRevokedEvent.java
        │   │   │   └── internal/
        │   │   │       ├── config/
        │   │   │       │   ├── [R] AuthProperties.java
        │   │   │       │   └── [C] AuthSecurityRouteProvider.java
        │   │   │       ├── controller/
        │   │   │       │   ├── [C] AuthenticationController.java
        │   │   │       │   ├── [C] OAuth2AuthController.java
        │   │   │       │   ├── [C] TwoFactorAuthController.java
        │   │   │       │   ├── [C] PasswordRecoveryController.java
        │   │   │       │   └── [C] DeviceSessionController.java
        │   │   │       ├── dto/
        │   │   │       │   ├── [R] SendSignupOtpRequest.java
        │   │   │       │   ├── [R] CompleteSignupRequest.java
        │   │   │       │   ├── [R] LoginRequest.java
        │   │   │       │   ├── [R] VerifyTwoFactorLoginRequest.java
        │   │   │       │   ├── [R] OAuth2LoginRequest.java
        │   │   │       │   ├── [R] RefreshTokenRequest.java
        │   │   │       │   ├── [R] ForgotPasswordRequest.java
        │   │   │       │   ├── [R] ResetPasswordRequest.java
        │   │   │       │   ├── [R] SetupTotpResponse.java
        │   │   │       │   ├── [R] ConfirmTotpRequest.java
        │   │   │       │   ├── [R] AuthResultResponse.java
        │   │   │       │   └── [R] DeviceSessionResponse.java
        │   │   │       ├── entity/
        │   │   │       │   ├── [C] AuthSessionEntity.java
        │   │   │       │   ├── [C] UserOAuthAccountEntity.java
        │   │   │       │   ├── [C] UserTwoFactorEntity.java
        │   │   │       │   ├── [C] TwoFactorBackupCodeEntity.java
        │   │   │       │   ├── [E] OAuthProvider.java
        │   │   │       │   ├── [E] DeviceType.java
        │   │   │       │   ├── [E] OtpPurpose.java
        │   │   │       │   └── [E] SessionRevokeReason.java
        │   │   │       ├── exception/
        │   │   │       │   ├── [E] AuthErrorCode.java
        │   │   │       │   ├── [A] AuthDomainException.java
        │   │   │       │   ├── [C] InvalidCredentialsException.java
        │   │   │       │   ├── [C] AccountLoginBlockedException.java
        │   │   │       │   ├── [C] InvalidOrExpiredOtpException.java
        │   │   │       │   ├── [C] InvalidTwoFactorCodeException.java
        │   │   │       │   └── [C] CompromisedRefreshTokenException.java
        │   │   │       ├── guard/
        │   │   │       │   ├── [I] ILoginEligibilityGuard.java
        │   │   │       │   ├── [C] AccountStatusLoginGuard.java
        │   │   │       │   └── [C] BruteForceLockoutLoginGuard.java
        │   │   │       ├── listener/
        │   │   │       │   └── [C] UserStatusRevocationListener.java
        │   │   │       ├── oauth/
        │   │   │       │   ├── [I] IOAuth2IdentityStrategy.java
        │   │   │       │   ├── [R] OAuth2VerifiedProfile.java
        │   │   │       │   ├── [C] GoogleOAuth2Strategy.java
        │   │   │       │   ├── [C] FacebookOAuth2Strategy.java
        │   │   │       │   └── [C] OAuth2StrategyRegistry.java
        │   │   │       ├── otp/
        │   │   │       │   ├── [I] IOtpDeliveryChannel.java
        │   │   │       │   ├── [I] IOtpChallengeStore.java
        │   │   │       │   ├── [C] EmailOtpDeliveryChannel.java
        │   │   │       │   ├── [C] SmsOtpDeliveryChannel.java
        │   │   │       │   └── [C] RedisOtpChallengeStore.java
        │   │   │       ├── repository/
        │   │   │       │   ├── [I] AuthSessionRepository.java
        │   │   │       │   ├── [I] UserOAuthAccountRepository.java
        │   │   │       │   ├── [I] UserTwoFactorRepository.java
        │   │   │       │   └── [I] TwoFactorBackupCodeRepository.java
        │   │   │       ├── service/
        │   │   │       │   ├── [I] IAuthenticationUseCase.java
        │   │   │       │   ├── [C] AuthenticationService.java
        │   │   │       │   ├── [I] ISessionManagementUseCase.java
        │   │   │       │   ├── [C] SessionManagementService.java
        │   │   │       │   ├── [I] ITwoFactorAuthUseCase.java
        │   │   │       │   ├── [C] TwoFactorAuthService.java
        │   │   │       │   ├── [I] IPasswordRecoveryUseCase.java
        │   │   │       │   └── [C] PasswordRecoveryService.java
        │   │   │       └── twofactor/
        │   │   │           ├── [I] ITotpVerifierPort.java
        │   │   │           ├── [I] ITwoFactorChallengeStore.java
        │   │   │           ├── [C] Rfc6238TotpAdapter.java
        │   │   │           └── [C] RedisTwoFactorChallengeStore.java
        │   │   │
        │   │   ├── social/                                                 # 05. MODULE SOCIAL (Chi tiết tại file 05)
        │   │   │   ├── api/            ([I] ISocialGraphFacade, [R] RelationshipView, [R] SocialFilterSetView)
        │   │   │   ├── event/          ([A] BaseSocialEvent, [C] UserFollowedEvent, [C] FollowRequestSentEvent, [C] UserBlockedEvent)
        │   │   │   └── internal/       (controller, dto, entity [Follow, FollowRequest, UserBlock, UserRestrict, UserMute, CloseFriend], policy, repository, cache, service)
        │   │   │
        │   │   ├── media/                                                  # 06. MODULE MEDIA (Chi tiết tại file 06)
        │   │   │   ├── api/            ([I] IMediaAssetFacade, [R] MediaAssetView, [R] MediaVariantView)
        │   │   │   ├── event/          ([A] BaseMediaEvent, [C] MediaReadyEvent, [C] MediaProcessingFailedEvent)
        │   │   │   └── internal/       (controller, dto, entity [MediaAsset, MediaVariant], port/[I] IObjectStoragePort, [I] IMediaTranscoderPort, adapter, repository, service)
        │   │   │
        │   │   ├── post/                                                   # 07. MODULE POST (Chi tiết tại file 07)
        │   │   │   ├── api/            ([I] IPostQueryFacade, [R] PostCardView, [R] PostEngagementView)
        │   │   │   ├── event/          ([A] BasePostEvent, [C] PostPublishedEvent, [C] PostLikedEvent, [C] CommentCreatedEvent, [C] UserMentionedEvent)
        │   │   │   └── internal/       (controller, dto, entity [Post, PostMediaItem, PostCollaborator, PostUserTag, Hashtag, PostHashtag, PostLike, SavedCollection, SavedPost], document [CommentDocument, CommentLikeDocument], policy, repository, service)
        │   │   │
        │   │   ├── story/                                                  # 08. MODULE STORY (Chi tiết tại file 08)
        │   │   │   ├── api/            ([I] IStoryRingFacade, [R] UserStoryRingView)
        │   │   │   ├── event/          ([A] BaseStoryEvent, [C] StoryPublishedEvent, [C] StoryReactedEvent)
        │   │   │   └── internal/       (controller, dto, entity [Story, StorySticker, StoryHighlight, StoryHighlightItem], document [StoryViewDocument], repository, cache, service)
        │   │   │
        │   │   ├── feed/                                                   # 09. MODULE FEED (Chi tiết tại file 09)
        │   │   │   └── internal/       (controller, dto, strategy/[I] IFeedFanoutStrategy [PushFanoutStrategy, CelebrityPullMergeStrategy], ranker/[I] IFeedRankingScorer, store/[I] IFeedTimelineStore, listener, service)
        │   │   │
        │   │   ├── chat/                                                   # 10. MODULE CHAT (Chi tiết tại file 10)
        │   │   │   ├── event/          ([A] BaseChatEvent, [C] DirectMessageSentEvent, [C] MessageRequestCreatedEvent)
        │   │   │   └── internal/       (controller [REST + STOMP WS], dto, document [ConversationDocument, ParticipantSubdoc, MessageDocument], presence/[I] IOnlinePresenceStore, policy, repository, service)
        │   │   │
        │   │   └── notification/                                           # 11. MODULE NOTIFICATION (Chi tiết tại file 11)
        │   │       └── internal/       (controller, dto, document [NotificationDocument], entity [NotificationPreferenceEntity], aggregator/[I] INotificationAggregationStrategy, channel/[I] INotificationChannel, listener, repository, service)
        │   │
        │   └── resources/
        │       ├── application.yaml
        │       └── db/migration/
        │           ├── V1__common_outbox_init.sql
        │           ├── V2__user_identity_rbac_profile_init.sql
        │           ├── V3__auth_sessions_2fa_oauth_init.sql
        │           ├── V4__social_graph_init.sql
        │           ├── V5__media_assets_init.sql
        │           ├── V6__posts_reels_saves_hashtags_init.sql
        │           ├── V7__stories_and_highlights_init.sql
        │           └── V8__notification_preferences_init.sql
        │
        └── test/
            └── java/cntt/dev/backend/
                └── architecture/
                    └── [C] ModularMonolithSolidArchTest.java               # ArchUnit kiểm tra cấm import chéo *.internal.* & cấm vòng lặp phụ thuộc
```
