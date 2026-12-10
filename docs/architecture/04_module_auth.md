# 04. Module `auth` — Đăng Ký OTP, Đăng Nhập, 2FA, OAuth2 & Quản Lý Thiết Bị Chuẩn Instagram

> [!IMPORTANT]
> Module `auth` hoàn toàn độc lập với nội bộ của `user` (chỉ giao tiếp một chiều qua `IUserIdentityFacade` của `user.api` và các Port của `security` / `common`). Thiết kế chuẩn **Instagram hiện đại**: xác minh **OTP Email/SMS khi đăng ký**, đăng nhập bằng **`username` / `email` / `phone`**, **xác thực 2 lớp (2FA TOTP + 8 mã dự phòng Backup Codes)**, **OAuth2 (Google / Facebook mở rộng theo OCP)**, **khôi phục mật khẩu**, và **quản lý danh sách thiết bị đăng nhập (*"Where you're logged in"*) kèm phát hiện đánh cắp Refresh Token theo Token Family**.

---

## 1. Cây Thư Mục Riêng Của Module `auth`

```text
cntt.dev.backend.auth/
├── event/
│   ├── [A] BaseAuthEvent.java
│   ├── [C] NewDeviceLoginDetectedEvent.java
│   ├── [C] RefreshTokenReuseDetectedEvent.java
│   └── [C] AllSessionsRevokedEvent.java
└── internal/
    ├── config/
    │   ├── [R] AuthProperties.java
    │   └── [C] AuthSecurityRouteProvider.java
    ├── controller/
    │   ├── [C] AuthenticationController.java
    │   ├── [C] OAuth2AuthController.java
    │   ├── [C] TwoFactorAuthController.java
    │   ├── [C] PasswordRecoveryController.java
    │   └── [C] DeviceSessionController.java
    ├── dto/
    │   ├── [R] SendSignupOtpRequest.java
    │   ├── [R] CompleteSignupRequest.java
    │   ├── [R] LoginRequest.java
    │   ├── [R] VerifyTwoFactorLoginRequest.java
    │   ├── [R] OAuth2LoginRequest.java
    │   ├── [R] RefreshTokenRequest.java
    │   ├── [R] ForgotPasswordRequest.java
    │   ├── [R] ResetPasswordRequest.java
    │   ├── [R] SetupTotpResponse.java
    │   ├── [R] ConfirmTotpRequest.java
    │   ├── [R] AuthResultResponse.java
    │   └── [R] DeviceSessionResponse.java
    ├── entity/
    │   ├── [C] AuthSessionEntity.java
    │   ├── [C] UserOAuthAccountEntity.java
    │   ├── [C] UserTwoFactorEntity.java
    │   ├── [C] TwoFactorBackupCodeEntity.java
    │   ├── [E] OAuthProvider.java
    │   ├── [E] DeviceType.java
    │   ├── [E] OtpPurpose.java
    │   └── [E] SessionRevokeReason.java
    ├── exception/
    │   ├── [E] AuthErrorCode.java
    │   ├── [A] AuthDomainException.java
    │   ├── [C] InvalidCredentialsException.java
    │   ├── [C] AccountLoginBlockedException.java
    │   ├── [C] InvalidOrExpiredOtpException.java
    │   ├── [C] InvalidTwoFactorCodeException.java
    │   └── [C] CompromisedRefreshTokenException.java
    ├── guard/
    │   ├── [I] ILoginEligibilityGuard.java
    │   ├── [C] AccountStatusLoginGuard.java
    │   └── [C] BruteForceLockoutLoginGuard.java
    ├── listener/
    │   └── [C] UserStatusRevocationListener.java
    ├── oauth/
    │   ├── [I] IOAuth2IdentityStrategy.java
    │   ├── [R] OAuth2VerifiedProfile.java
    │   ├── [C] GoogleOAuth2Strategy.java
    │   ├── [C] FacebookOAuth2Strategy.java
    │   └── [C] OAuth2StrategyRegistry.java
    ├── otp/
    │   ├── [I] IOtpDeliveryChannel.java
    │   ├── [I] IOtpChallengeStore.java
    │   ├── [C] EmailOtpDeliveryChannel.java
    │   ├── [C] SmsOtpDeliveryChannel.java
    │   └── [C] RedisOtpChallengeStore.java
    ├── repository/
    │   ├── [I] AuthSessionRepository.java
    │   ├── [I] UserOAuthAccountRepository.java
    │   ├── [I] UserTwoFactorRepository.java
    │   └── [I] TwoFactorBackupCodeRepository.java
    ├── service/
    │   ├── [I] IAuthenticationUseCase.java
    │   ├── [C] AuthenticationService.java
    │   ├── [I] ISessionManagementUseCase.java
    │   ├── [C] SessionManagementService.java
    │   ├── [I] ITwoFactorAuthUseCase.java
    │   ├── [C] TwoFactorAuthService.java
    │   ├── [I] IPasswordRecoveryUseCase.java
    │   └── [C] PasswordRecoveryService.java
    └── twofactor/
        ├── [I] ITotpVerifierPort.java
        ├── [I] ITwoFactorChallengeStore.java
        ├── [C] Rfc6238TotpAdapter.java
        └── [C] RedisTwoFactorChallengeStore.java
```

---

## 2. Phân Tích Thiết Kế SOLID & Giải Thích Toàn Bộ 68 Class/Interface Trong `auth`

### 2.1. Tổng Quan Thiết Kế SOLID Của Module `auth`

- **SRP + ISP**: Tách thành **4 UseCase** (`IAuthenticationUseCase`, `ISessionManagementUseCase`, `ITwoFactorAuthUseCase`, `IPasswordRecoveryUseCase`) và **5 Controller** thay vì một `AuthService` nguyên khối.
- **OCP + LSP**: `IOAuth2IdentityStrategy` + `OAuth2StrategyRegistry` (mở rộng Apple/Meta ID không sửa code đăng nhập), `IOtpDeliveryChannel` (thêm WhatsApp/Zalo OTP dễ dàng), `ILoginEligibilityGuard` (xếp chuỗi quy tắc kiểm tra điều kiện đăng nhập).
- **DIP**: Chỉ phụ thuộc `IUserIdentityFacade` (`user.api`), `IPasswordVerifier`/`ISecretCipher`/`ITokenDigester` (`common`), `IAccessTokenIssuer`/`IRefreshTokenGenerator`/`IAccessTokenRevocationStore` (`security`) — hoàn toàn sẵn sàng tách thành Auth Microservice độc lập.
- **Event-Driven**: `UserStatusRevocationListener` lắng nghe `UserStatusChangedEvent` để thu hồi phiên tự động khi tài khoản bị khóa/xóa ở module `user`.

### 2.2. Giải Thích Chi Tiết Từng Package & File (68/68)

#### `auth.event` — Sự Kiện Bảo Mật Phát Qua Outbox → Kafka (4 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `BaseAuthEvent` | `[A]` Abstract | **LSP + DRY** | Kế thừa `BaseDomainEvent` của `common`, gán sẵn `aggregateType = "AUTH"`, `userId` và định tuyến topic sự kiện bảo mật. |
| `NewDeviceLoginDetectedEvent` | `[C]` Class | **OCP** | Phát khi user đăng nhập từ thiết bị/IP/vị trí lạ để module `notification` gửi email/push cảnh báo bảo mật chuẩn Instagram. |
| `RefreshTokenReuseDetectedEvent` | `[C]` Class | **OCP** | Phát khi phát hiện đánh cắp Refresh Token ngoài cửa sổ ân hạn 10s (`previous_token_hash` bị replay), kích hoạt cảnh báo bảo mật khẩn cấp. |
| `AllSessionsRevokedEvent` | `[C]` Class | **OCP** | Phát khi toàn bộ phiên đăng nhập của user bị thu hồi (đổi mật khẩu, reset password, logout-all hoặc tài khoản bị ban) để các kênh WebSocket (`chat`, `notification`) cắt kết nối tức thì. |

#### `auth.internal.config` (2 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `AuthProperties` | `[R]` Record | **SRP** | `@ConfigurationProperties` nạp các tham số bảo mật: TTL OTP (5 phút), số lần nhập sai tối đa trước khi lockout (5 lần/15 phút), TTL 2FA ticket (5 phút), cửa sổ ân hạn `refreshGraceWindow` (10 giây), issuer TOTP. |
| `AuthSecurityRouteProvider` | `[C]` Class | **OCP** | Thực thi `ISecurityRouteProvider` của `common`: mở công khai các endpoint đăng ký OTP, login, verify-2fa, oauth2, refresh, forgot/reset password; các endpoint logout, sessions, 2FA setup giữ bắt buộc Authenticated. |

#### `auth.internal.controller` (5 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `AuthenticationController` | `[C]` Class | **SRP** | REST Controller (`/api/v1/auth/**`) phục vụ gửi OTP đăng ký, hoàn tất đăng ký, đăng nhập mật khẩu, xác minh bước 2FA, xoay vòng Refresh Token và đăng xuất phiên hiện tại. |
| `OAuth2AuthController` | `[C]` Class | **SRP** | REST Controller (`/api/v1/auth/oauth2/login`) nhận ID/Access Token từ Google/Facebook để đăng nhập hoặc liên kết/tạo tài khoản mới. |
| `TwoFactorAuthController` | `[C]` Class | **SRP** | REST Controller (`/api/v1/auth/2fa/**`) quản lý thiết lập QR TOTP, xác nhận bật 2FA (nhận 8 backup codes), tạo mới backup codes và tắt 2FA. |
| `PasswordRecoveryController` | `[C]` Class | **SRP** | REST Controller (`/api/v1/auth/password/forgot`, `/reset`) xử lý luồng quên mật khẩu và đặt lại mật khẩu bằng token một lần. |
| `DeviceSessionController` | `[C]` Class | **SRP** | REST Controller (`/api/v1/auth/sessions/**`) phục vụ màn hình *"Where you're logged in"*: xem danh sách thiết bị đang hoạt động, đăng xuất từ xa 1 thiết bị hoặc thu hồi tất cả thiết bị khác. |

#### `auth.internal.dto` (12 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `SendSignupOtpRequest` | `[R]` Record | **SRP** | Request gửi mã OTP đăng ký tới địa chỉ đích (`email` hoặc `phone`). |
| `CompleteSignupRequest` | `[R]` Record | **SRP** | Request hoàn tất đăng ký gồm đích xác thực, mã `otpCode`, `username`, `password`, `fullName`, `dateOfBirth` và metadata thiết bị (`deviceName`, `deviceType`). |
| `LoginRequest` | `[R]` Record | **SRP** | Request đăng nhập đa định danh (`identifier` là username/email/phone), `password` và thông tin thiết bị. |
| `VerifyTwoFactorLoginRequest` | `[R]` Record | **SRP** | Request hoàn tất bước 2 đăng nhập 2FA gồm `mfaChallengeTicket`, mã `code` và cờ `isBackupCode` (TOTP 6 số hay Backup Code 8 số). |
| `OAuth2LoginRequest` | `[R]` Record | **SRP** | Request đăng nhập OAuth2 gồm `OAuthProvider provider`, chuỗi `token` từ SDK client và thông tin thiết bị. |
| `RefreshTokenRequest` | `[R]` Record | **SRP** | Request xoay vòng phiên mới chứa `refreshToken` hiện hành của client. |
| `ForgotPasswordRequest` | `[R]` Record | **SRP** | Request yêu cầu khôi phục mật khẩu qua `identifier` (email/phone/username); API luôn trả `200 OK` tránh account enumeration. |
| `ResetPasswordRequest` | `[R]` Record | **SRP** | Request đặt mật khẩu mới gồm `resetToken` dùng 1 lần và `newPassword`. |
| `SetupTotpResponse` | `[R]` Record | **SRP** | Response khởi tạo 2FA gồm khóa Base32 `secret` và đường dẫn `otpAuthUri` để frontend dựng mã QR cho Google Authenticator / Authy. |
| `ConfirmTotpRequest` | `[R]` Record | **SRP** | Request xác nhận mã TOTP 6 số hiện tại khi kích hoạt hoặc tắt 2FA. |
| `AuthResultResponse` | `[R]` Record | **SRP** | Response thống nhất cho các luồng đăng nhập/đăng ký/refresh: chứa `accessToken`, `refreshToken`, `expiresIn`, `sessionId` HOẶC `mfaRequired = true` + `mfaChallengeTicket`. |
| `DeviceSessionResponse` | `[R]` Record | **SRP** | Response mô tả từng phiên đăng nhập đang sống (`sessionId`, `deviceName`, `deviceType`, `ipAddress`, `locationLabel`, `lastActiveAt`, `currentDevice`). |

#### `auth.internal.entity` — Domain Entities & Enums (8 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `AuthSessionEntity` | `[C]` Class | **SRP** | Entity bảng `auth_sessions`: lưu `tokenFamilyId`, `refreshTokenHash` (SHA-256), `previousTokenHash`, `rotatedAt` (hỗ trợ cửa sổ ân hạn 10s), thông tin thiết bị/IP/vị trí, hạn dùng, `revokedAt` và `revokeReason`. |
| `UserOAuthAccountEntity` | `[C]` Class | **SRP** | Entity bảng `user_oauth_accounts`: ánh xạ liên kết giữa `userId` và `(provider, providerUserId)` kèm `providerEmail` và `linkedAt`. |
| `UserTwoFactorEntity` | `[C]` Class | **SRP** | Entity bảng `user_two_factor_auth` (1-1 theo `userId`): lưu trạng thái `totpEnabled`, `smsEnabled` và khóa bí mật `totpSecretCipher` đã mã hóa AES-256-GCM qua `ISecretCipher`. |
| `TwoFactorBackupCodeEntity` | `[C]` Class | **SRP** | Entity bảng `two_factor_backup_codes`: lưu 8 mã khôi phục dự phòng dạng `codeHash` (SHA-256) kèm `usedAt` đảm bảo mỗi mã chỉ dùng đúng 1 lần. |
| `OAuthProvider` | `[E]` Enum | **SRP** | Danh sách nhà cung cấp OAuth2 được hỗ trợ (`GOOGLE`, `FACEBOOK`, `APPLE`). |
| `DeviceType` | `[E]` Enum | **SRP** | Phân loại thiết bị phiên đăng nhập (`IOS`, `ANDROID`, `WEB`) để hiển thị biểu tượng trong màn hình quản lý thiết bị. |
| `OtpPurpose` | `[E]` Enum | **SRP** | Phân loại ngữ cảnh mã OTP (`SIGNUP`, `PASSWORD_RESET`, `TWO_FACTOR_SMS`) nhằm cô lập namespace key trên Redis tránh dùng chéo mã giữa các luồng. |
| `SessionRevokeReason` | `[E]` Enum | **SRP** | Lý do thu hồi phiên phục vụ audit & điều tra sự cố: `LOGOUT`, `REMOTE_REVOKE`, `PASSWORD_CHANGED`, `TOKEN_REUSE_THEFT`, `ACCOUNT_BANNED`. |

#### `auth.internal.exception` (7 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `AuthErrorCode` | `[E]` Enum | **OCP** | Thực thi `IErrorCode`, định nghĩa toàn bộ mã lỗi bảo mật của module `auth` (`AUTH_INVALID_CREDENTIALS`, `AUTH_ACCOUNT_BLOCKED`, `AUTH_INVALID_OTP`, `AUTH_INVALID_2FA_CODE`, `AUTH_COMPROMISED_REFRESH_TOKEN`...). |
| `AuthDomainException` | `[A]` Abstract | **LSP + OCP** | Exception nền của module `auth` kế thừa `BaseDomainException`. |
| `InvalidCredentialsException` | `[C]` Class | **LSP** | Ném `401` với thông điệp trung tính khi sai tài khoản hoặc mật khẩu (không tiết lộ tài khoản có tồn tại hay không). |
| `AccountLoginBlockedException` | `[C]` Class | **LSP** | Ném `403 / 423` khi tài khoản bị `SUSPENDED` hoặc đang bị khóa tạm thời do brute-force quá số lần cho phép. |
| `InvalidOrExpiredOtpException` | `[C]` Class | **LSP** | Ném `400` khi mã OTP sai, đã hết TTL 5 phút hoặc vượt quá 5 lần thử sai. |
| `InvalidTwoFactorCodeException` | `[C]` Class | **LSP** | Ném `401` khi mã TOTP 6 số, Backup Code 8 số sai hoặc `mfaChallengeTicket` đã hết hạn. |
| `CompromisedRefreshTokenException` | `[C]` Class | **LSP** | Ném `401 AUTH_COMPROMISED_REFRESH_TOKEN` khi phát hiện reuse token ngoài cửa sổ 10s, đồng thời báo client xóa toàn bộ phiên cục bộ và đăng nhập lại. |

#### `auth.internal.guard` — Chuỗi Guard Điều Kiện Đăng Nhập (3 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `ILoginEligibilityGuard` | `[I]` Interface | **OCP + SRP** | Contract định nghĩa 2 điểm kiểm tra trong luồng đăng nhập: `checkBeforePasswordVerify(...)` (trước khi tốn CPU verify Argon2/BCrypt) và `checkAfterUserLoaded(...)`. |
| `AccountStatusLoginGuard` | `[C]` Class | **SRP + OCP** | Kiểm tra `UserStatus` sau khi tải `UserIdentityView`: chặn nếu `SUSPENDED`/`DELETED`, cho phép tự động kích hoạt lại nếu `DEACTIVATED` hoặc hủy lịch xóa nếu đang trong 30 ngày `PENDING_DELETION`. |
| `BruteForceLockoutLoginGuard` | `[C]` Class | **SRP + OCP** | Kiểm tra và cập nhật bộ đếm `auth:login-fail:{identifierOrIp}` trên Redis: chặn ngay trước khi verify mật khẩu nếu vượt ngưỡng 5 lần sai/15 phút để chống credential stuffing. |

#### `auth.internal.listener` (1 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `UserStatusRevocationListener` | `[C]` Class | **OCP (Event-Driven)** | Kafka Consumer lắng nghe `UserStatusChangedEvent` từ module `user`: khi user chuyển sang `SUSPENDED` / `DEACTIVATED` / `DELETED`, lập tức gọi `ISessionManagementUseCase.revokeAllSessions(...)` và ghi cờ `user-before` lên Redis. |

#### `auth.internal.oauth` — Strategy OAuth2 Đa Nhà Cung Cấp (5 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `IOAuth2IdentityStrategy` | `[I]` Interface | **OCP + LSP** | Hợp đồng xác minh token OAuth2 với từng nhà cung cấp (`provider()`, `verifyToken(idOrAccessToken)`). |
| `OAuth2VerifiedProfile` | `[R]` Record | **SRP** | Hồ sơ đã được xác thực chữ ký từ nhà cung cấp OAuth2 (`provider`, `providerUserId`, `email`, `emailVerified`, `fullName`, `avatarUrl`). |
| `GoogleOAuth2Strategy` | `[C]` Class | **OCP + SRP** | Thực thi xác minh Google ID Token (kiểm tra chữ ký JWKS, `aud`, `iss`, `exp`) và trích xuất `OAuth2VerifiedProfile`. |
| `FacebookOAuth2Strategy` | `[C]` Class | **OCP + SRP** | Thực thi xác minh Facebook Access Token qua Graph API (`debug_token` + `/me`) và ánh xạ sang `OAuth2VerifiedProfile`. |
| `OAuth2StrategyRegistry` | `[C]` Class | **OCP + Registry** | Tự động thu thập `List<IOAuth2IdentityStrategy>` từ Spring Context lập thành `Map<OAuthProvider, IOAuth2IdentityStrategy>`, tra cứu chiến lược O(1) mà không cần `if/switch`. |

#### `auth.internal.otp` — Gửi & Lưu Trữ OTP Đa Kênh (5 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `IOtpDeliveryChannel` | `[I]` Interface | **OCP + DIP** | Hợp đồng kênh phát mã OTP (`supports(destination)`, `sendOtp(destination, rawOtpCode, purpose)`). |
| `IOtpChallengeStore` | `[I]` Interface | **DIP** | Hợp đồng lưu trữ, xác minh (kèm giới hạn số lần thử) và tiêu thụ mã OTP / reset token. |
| `EmailOtpDeliveryChannel` | `[C]` Class | **OCP + SRP** | Thực thi gửi OTP định dạng email (Mailpit ở dev / SMTP-SES ở prod) khi `destination` là địa chỉ email hợp lệ. |
| `SmsOtpDeliveryChannel` | `[C]` Class | **OCP + SRP** | Thực thi gửi OTP tin nhắn SMS (hoặc mock logger ở dev) khi `destination` là số điện thoại chuẩn E.164. |
| `RedisOtpChallengeStore` | `[C]` Class | **SRP + DIP** | Thực thi `IOtpChallengeStore` bằng Redis Hash `auth:otp:{purpose}:{target}` (lưu `codeHash` SHA-256, `attempts`, `resendAvailableAt`, TTL 5 phút) và key một lần `auth:pwd-reset:{tokenHash}` dùng `GETDEL` nguyên tử. |

#### `auth.internal.repository` (4 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `AuthSessionRepository` | `[I]` Interface | **DIP** | JPA repository bảng `auth_sessions`: tìm phiên theo `refreshTokenHash` hoặc `previousTokenHash`, liệt kê phiên còn hoạt động của user, và thu hồi hàng loạt toàn bộ `tokenFamilyId` hoặc toàn bộ phiên của user. |
| `UserOAuthAccountRepository` | `[I]` Interface | **DIP** | JPA repository bảng `user_oauth_accounts`: tra cứu liên kết theo `(provider, providerUserId)` hoặc liệt kê các provider đã liên kết với `userId`. |
| `UserTwoFactorRepository` | `[I]` Interface | **DIP** | JPA repository bảng `user_two_factor_auth` đọc/lưu cấu hình TOTP/SMS theo `userId`. |
| `TwoFactorBackupCodeRepository` | `[I]` Interface | **DIP** | JPA repository bảng `two_factor_backup_codes`: tìm mã backup chưa dùng khớp `codeHash`, đánh dấu `usedAt` và xóa bộ mã cũ khi regenerate. |

#### `auth.internal.service` (8 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `IAuthenticationUseCase` | `[I]` Interface | **ISP + DIP** | UseCase điều phối toàn bộ luồng vào/ra hệ thống: gửi OTP đăng ký, hoàn tất đăng ký, đăng nhập mật khẩu, xác minh bước 2FA, đăng nhập OAuth2, refresh token và logout phiên hiện tại. |
| `AuthenticationService` | `[C]` Class | **SRP** | Thực thi `IAuthenticationUseCase`: chạy chuỗi `ILoginEligibilityGuard`, gọi `IUserIdentityFacade` & `IPasswordVerifier`, kiểm tra 2FA tạo challenge ticket hoặc ủy quyền `ISessionManagementUseCase` phát hành cặp token. |
| `ISessionManagementUseCase` | `[I]` Interface | **ISP + DIP** | UseCase quản trị vòng đời phiên & token: khởi tạo phiên mới, xoay vòng Refresh Token (có phát hiện đánh cắp + grace window 10s), liệt kê thiết bị đang hoạt động và thu hồi đơn lẻ/hàng loạt. |
| `SessionManagementService` | `[C]` Class | **SRP** | Thực thi `ISessionManagementUseCase`: sinh JWT qua `IAccessTokenIssuer`, sinh opaque Refresh Token qua `IRefreshTokenGenerator`, băm SHA-256 lưu DB, xử lý `auth:refresh-grace` 10s, phát `NewDeviceLoginDetectedEvent` / `RefreshTokenReuseDetectedEvent` / `AllSessionsRevokedEvent` và đồng bộ thu hồi lên Redis. |
| `ITwoFactorAuthUseCase` | `[I]` Interface | **ISP + DIP** | UseCase thiết lập, kích hoạt, tắt TOTP và tạo lại 8 mã khôi phục dự phòng. |
| `TwoFactorAuthService` | `[C]` Class | **SRP** | Thực thi `ITwoFactorAuthUseCase`: sinh khóa TOTP qua `ITotpVerifierPort`, mã hóa bí mật bằng `ISecretCipher` (AES-256-GCM) trước khi lưu, băm SHA-256 8 backup codes và xác nhận mã 6 số khi bật/tắt. |
| `IPasswordRecoveryUseCase` | `[I]` Interface | **ISP + DIP** | UseCase khởi tạo yêu cầu quên mật khẩu và đặt lại mật khẩu mới. |
| `PasswordRecoveryService` | `[C]` Class | **SRP** | Thực thi `IPasswordRecoveryUseCase`: phát hành reset token một lần trên `IOtpChallengeStore`, gửi qua `IOtpDeliveryChannel`, gọi `IUserIdentityFacade.resetPasswordHash(...)` và thu hồi toàn bộ phiên cũ qua `ISessionManagementUseCase`. |

#### `auth.internal.twofactor` (4 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `ITotpVerifierPort` | `[I]` Interface | **DIP** | Port mật mã học TOTP (`generateBase32Secret`, `buildOtpAuthUri`, `verifyCode`) tách nghiệp vụ 2FA khỏi thư viện TOTP cụ thể. |
| `ITwoFactorChallengeStore` | `[I]` Interface | **DIP** | Port lưu trữ và tiêu thụ một lần `mfaChallengeTicket` giữa bước 1 (nhập mật khẩu đúng) và bước 2 (nhập mã TOTP/Backup Code). |
| `Rfc6238TotpAdapter` | `[C]` Class | **SRP + DIP** | Thực thi `ITotpVerifierPort` theo chuẩn RFC 6238 (HMAC-SHA1, chu kỳ 30 giây, 6 chữ số, cửa sổ trượt ±1 bước chấp nhận lệch đồng hồ nhẹ) và dùng `IClockProvider`. |
| `RedisTwoFactorChallengeStore` | `[C]` Class | **SRP + DIP** | Thực thi `ITwoFactorChallengeStore` dùng key Redis `auth:2fa-ticket:{ticketId}` (TTL 5 phút, gắn chặt `userId` + ngữ cảnh thiết bị/IP) và tiêu thụ nguyên tử bằng `GETDEL`. |

---

## 3. Sơ Đồ Class UML (`classDiagram`) Của Module `auth`

```mermaid
classDiagram
    class IAuthenticationUseCase {
        <<interface>>
        +sendSignupOtp(SendSignupOtpRequest req) void
        +completeSignup(CompleteSignupRequest req, ClientContext ctx) AuthResultResponse
        +login(LoginRequest req, ClientContext ctx) AuthResultResponse
        +verifyTwoFactorLogin(VerifyTwoFactorLoginRequest req, ClientContext ctx) AuthResultResponse
        +loginWithOAuth2(OAuth2LoginRequest req, ClientContext ctx) AuthResultResponse
        +refreshTokens(RefreshTokenRequest req, ClientContext ctx) AuthResultResponse
        +logoutCurrentSession(UUID sessionId, String rawAccessToken) void
    }

    class AuthenticationService {
        -IUserIdentityFacade userIdentityFacade
        -IPasswordVerifier passwordVerifier
        -List~ILoginEligibilityGuard~ loginGuards
        -OAuth2StrategyRegistry oauthRegistry
        -IOtpChallengeStore otpStore
        -ITwoFactorChallengeStore twoFactorChallengeStore
        -ISessionManagementUseCase sessionUseCase
    }

    class ISessionManagementUseCase {
        <<interface>>
        +issueSessionAndTokens(UserIdentityView user, ClientContext ctx, String deviceName, DeviceType type) AuthResultResponse
        +rotateSessionTokens(String rawRefreshToken, ClientContext ctx) AuthResultResponse
        +listActiveSessions(UUID userId, UUID currentSessionId) List~DeviceSessionResponse~
        +revokeSession(UUID userId, UUID targetSessionId) void
        +revokeAllSessions(UUID userId, SessionRevokeReason reason) void
    }

    class SessionManagementService {
        -AuthSessionRepository sessionRepository
        -IAccessTokenIssuer accessTokenIssuer
        -IRefreshTokenGenerator refreshTokenGenerator
        -ITokenDigester tokenDigester
        -IAccessTokenRevocationStore revocationStore
        -IDomainEventPublisher eventPublisher
    }

    class IOAuth2IdentityStrategy {
        <<interface>>
        +provider() OAuthProvider
        +verifyToken(String idOrAccessToken) OAuth2VerifiedProfile
    }

    class OAuth2StrategyRegistry {
        -Map~OAuthProvider,IOAuth2IdentityStrategy~ strategies
        +getStrategy(OAuthProvider provider) IOAuth2IdentityStrategy
    }

    class ILoginEligibilityGuard {
        <<interface>>
        +checkBeforePasswordVerify(String identifier, ClientContext ctx) void
        +checkAfterUserLoaded(UserIdentityView user) void
    }

    class IOtpDeliveryChannel {
        <<interface>>
        +supports(String destination) boolean
        +sendOtp(String destination, String rawOtpCode, OtpPurpose purpose) void
    }

    class ITotpVerifierPort {
        <<interface>>
        +generateBase32Secret() String
        +buildOtpAuthUri(String username, String base32Secret) String
        +verifyCode(String base32Secret, String sixDigitCode, Instant now) boolean
    }

    class AuthenticationController
    class OAuth2AuthController
    class TwoFactorAuthController
    class PasswordRecoveryController
    class DeviceSessionController
    class ITwoFactorAuthUseCase {
        <<interface>>
        +setupTotp(UUID userId) SetupTotpResponse
        +confirmTotp(UUID userId, ConfirmTotpRequest req) List~String~
        +regenerateBackupCodes(UUID userId) List~String~
        +disableTotp(UUID userId, ConfirmTotpRequest req) void
    }
    class TwoFactorAuthService
    class IPasswordRecoveryUseCase {
        <<interface>>
        +requestReset(ForgotPasswordRequest req) void
        +confirmReset(ResetPasswordRequest req) void
    }
    class PasswordRecoveryService
    class ForgotPasswordRequest {
        <<record>>
    }
    class ResetPasswordRequest {
        <<record>>
    }
    class SetupTotpResponse {
        <<record>>
    }
    class ConfirmTotpRequest {
        <<record>>
    }
    class IUserIdentityFacade {
        <<interface>>
    }
    class IPasswordVerifier {
        <<interface>>
    }
    class IAccessTokenIssuer {
        <<interface>>
    }
    class IAccessTokenRevocationStore {
        <<interface>>
    }
    class GoogleOAuth2Strategy
    class FacebookOAuth2Strategy
    class AccountStatusLoginGuard
    class BruteForceLockoutLoginGuard
    class EmailOtpDeliveryChannel
    class SmsOtpDeliveryChannel
    class Rfc6238TotpAdapter
    class RedisOtpChallengeStore
    class RedisTwoFactorChallengeStore
    class IOtpChallengeStore {
        <<interface>>
    }
    class ITwoFactorChallengeStore {
        <<interface>>
    }

    AuthenticationController --> IAuthenticationUseCase : injects
    OAuth2AuthController --> IAuthenticationUseCase : injects
    TwoFactorAuthController --> ITwoFactorAuthUseCase : injects
    TwoFactorAuthController ..> SetupTotpResponse : returns
    TwoFactorAuthController ..> ConfirmTotpRequest : receives
    PasswordRecoveryController --> IPasswordRecoveryUseCase : injects
    PasswordRecoveryController ..> ForgotPasswordRequest : receives
    PasswordRecoveryController ..> ResetPasswordRequest : receives
    DeviceSessionController --> ISessionManagementUseCase : injects
    AuthenticationService ..|> IAuthenticationUseCase : implements
    SessionManagementService ..|> ISessionManagementUseCase : implements
    TwoFactorAuthService ..|> ITwoFactorAuthUseCase : implements
    PasswordRecoveryService ..|> IPasswordRecoveryUseCase : implements
    AuthenticationService --> ISessionManagementUseCase : injects
    AuthenticationService --> OAuth2StrategyRegistry : injects
    AuthenticationService --> IOtpChallengeStore : injects
    AuthenticationService --> ITwoFactorChallengeStore : injects
    AuthenticationService o-- ILoginEligibilityGuard : injects List
    AuthenticationService ..> IUserIdentityFacade : imports (user.api)
    AuthenticationService ..> IPasswordVerifier : imports (common)
    TwoFactorAuthService --> ITotpVerifierPort : injects
    PasswordRecoveryService --> IOtpChallengeStore : injects
    PasswordRecoveryService --> ISessionManagementUseCase : injects
    PasswordRecoveryService ..> IUserIdentityFacade : imports (user.api)
    SessionManagementService ..> IAccessTokenIssuer : imports (security)
    SessionManagementService ..> IAccessTokenRevocationStore : imports (security)
    OAuth2StrategyRegistry o-- IOAuth2IdentityStrategy : injects List
    GoogleOAuth2Strategy ..|> IOAuth2IdentityStrategy : implements
    FacebookOAuth2Strategy ..|> IOAuth2IdentityStrategy : implements
    AccountStatusLoginGuard ..|> ILoginEligibilityGuard : implements
    BruteForceLockoutLoginGuard ..|> ILoginEligibilityGuard : implements
    EmailOtpDeliveryChannel ..|> IOtpDeliveryChannel : implements
    SmsOtpDeliveryChannel ..|> IOtpDeliveryChannel : implements
    Rfc6238TotpAdapter ..|> ITotpVerifierPort : implements
    RedisOtpChallengeStore ..|> IOtpChallengeStore : implements
    RedisTwoFactorChallengeStore ..|> ITwoFactorChallengeStore : implements
```

### 3.2. Sơ đồ Entities, Repositories, Events, Listeners, Config & Exceptions Của Module `auth`

```mermaid
classDiagram
    class AuthProperties {
        <<record>>
    }
    class AuthSecurityRouteProvider
    class ISecurityRouteProvider {
        <<interface>>
    }
    class UserStatusRevocationListener

    class AuthSessionRepository {
        <<interface>>
    }
    class UserOAuthAccountRepository {
        <<interface>>
    }
    class UserTwoFactorRepository {
        <<interface>>
    }
    class TwoFactorBackupCodeRepository {
        <<interface>>
    }
    class AuthSessionEntity
    class UserOAuthAccountEntity
    class UserTwoFactorEntity
    class TwoFactorBackupCodeEntity

    class BaseDomainEvent {
        <<abstract>>
    }
    class BaseAuthEvent {
        <<abstract>>
    }
    class NewDeviceLoginDetectedEvent
    class RefreshTokenReuseDetectedEvent
    class AllSessionsRevokedEvent

    class BaseDomainException {
        <<abstract>>
    }
    class IErrorCode {
        <<interface>>
    }
    class AuthErrorCode {
        <<enumeration>>
    }
    class AuthDomainException {
        <<abstract>>
    }
    class InvalidCredentialsException
    class AccountLoginBlockedException
    class InvalidOrExpiredOtpException
    class InvalidTwoFactorCodeException
    class CompromisedRefreshTokenException

    AuthSecurityRouteProvider ..|> ISecurityRouteProvider : implements (common)
    SessionManagementService --> AuthProperties : injects
    SessionManagementService --> AuthSessionRepository : injects
    AuthenticationService --> UserOAuthAccountRepository : injects
    TwoFactorAuthService --> UserTwoFactorRepository : injects
    TwoFactorAuthService --> TwoFactorBackupCodeRepository : injects
    UserStatusRevocationListener --> ISessionManagementUseCase : injects
    AuthSessionRepository ..> AuthSessionEntity : persists
    UserOAuthAccountRepository ..> UserOAuthAccountEntity : persists
    UserTwoFactorRepository ..> UserTwoFactorEntity : persists
    TwoFactorBackupCodeRepository ..> TwoFactorBackupCodeEntity : persists
    UserTwoFactorEntity "1" *-- "0..8" TwoFactorBackupCodeEntity : owns
    BaseAuthEvent --|> BaseDomainEvent : extends (common)
    NewDeviceLoginDetectedEvent --|> BaseAuthEvent : extends
    RefreshTokenReuseDetectedEvent --|> BaseAuthEvent : extends
    AllSessionsRevokedEvent --|> BaseAuthEvent : extends
    AuthDomainException --|> BaseDomainException : extends (common)
    InvalidCredentialsException --|> AuthDomainException : extends
    AccountLoginBlockedException --|> AuthDomainException : extends
    InvalidOrExpiredOtpException --|> AuthDomainException : extends
    InvalidTwoFactorCodeException --|> AuthDomainException : extends
    CompromisedRefreshTokenException --|> AuthDomainException : extends
    AuthErrorCode ..|> IErrorCode : implements (common)
    AuthDomainException --> AuthErrorCode : uses
```

### 3.3. Sơ đồ Request/Response DTOs, OAuth Profile & Domain Enums Của Module `auth`

```mermaid
classDiagram
    class SendSignupOtpRequest {
        <<record>>
    }
    class CompleteSignupRequest {
        <<record>>
    }
    class LoginRequest {
        <<record>>
    }
    class VerifyTwoFactorLoginRequest {
        <<record>>
    }
    class OAuth2LoginRequest {
        <<record>>
    }
    class RefreshTokenRequest {
        <<record>>
    }
    class AuthResultResponse {
        <<record>>
    }
    class DeviceSessionResponse {
        <<record>>
    }
    class OAuth2VerifiedProfile {
        <<record>>
    }
    class OAuthProvider {
        <<enumeration>>
    }
    class DeviceType {
        <<enumeration>>
    }
    class OtpPurpose {
        <<enumeration>>
    }
    class SessionRevokeReason {
        <<enumeration>>
    }

    AuthenticationController ..> SendSignupOtpRequest : receives
    AuthenticationController ..> CompleteSignupRequest : receives
    AuthenticationController ..> LoginRequest : receives
    AuthenticationController ..> VerifyTwoFactorLoginRequest : receives
    AuthenticationController ..> RefreshTokenRequest : receives
    AuthenticationController ..> AuthResultResponse : returns
    OAuth2AuthController ..> OAuth2LoginRequest : receives
    OAuth2AuthController ..> AuthResultResponse : returns
    DeviceSessionController ..> DeviceSessionResponse : returns
    IOAuth2IdentityStrategy ..> OAuth2VerifiedProfile : returns
    UserOAuthAccountEntity --> OAuthProvider : uses
    AuthSessionEntity --> DeviceType : uses
    AuthSessionEntity --> SessionRevokeReason : uses
    IOtpDeliveryChannel ..> OtpPurpose : uses
```

---

## 4. Database Schema (`V3__auth_sessions_2fa_oauth_init.sql`) & Redis Keys Của `auth`

### 4.1. PostgreSQL ERD (4 bảng bền vững của `auth`)

> [!NOTE]
> Lưu ý chuẩn Modular Monolith: các cột `user_id` trong bảng của module `auth` chỉ lưu `uuid` tham chiếu logic sang `users.id` (có đánh index), **không khai báo cứng Foreign Key vật lý sang bảng của module `user`** để giữ ranh giới dữ liệu độc lập — việc dọn dẹp đồng bộ qua sự kiện domain.

```mermaid
erDiagram
    USER_TWO_FACTOR_AUTH ||--o{ TWO_FACTOR_BACKUP_CODES : "has_recovery_codes"

    AUTH_SESSIONS {
        uuid id PK "sessionId (UUIDv7)"
        uuid user_id "indexed, owner user"
        uuid token_family_id "indexed, tracks rotation lineage"
        varchar refresh_token_hash UK "SHA-256 hex (len 64)"
        varchar previous_token_hash "nullable, detects replay/theft!"
        timestamptz rotated_at "nullable, supports 10s concurrent refresh grace window"
        varchar device_id "len 100, nullable"
        varchar device_name "len 120, e.g. iPhone 16 Pro / Chrome on Windows"
        varchar device_type "IOS, ANDROID, WEB"
        varchar ip_address "len 45"
        varchar user_agent "len 500"
        varchar location_label "len 120, nullable"
        timestamptz last_active_at "not null"
        timestamptz expires_at "not null"
        timestamptz revoked_at "nullable"
        varchar revoke_reason "LOGOUT, REMOTE_REVOKE, PASSWORD_CHANGED, TOKEN_REUSE_THEFT, ACCOUNT_BANNED"
        timestamptz created_at "not null"
    }

    USER_OAUTH_ACCOUNTS {
        uuid id PK "UUIDv7"
        uuid user_id "indexed"
        varchar provider "GOOGLE, FACEBOOK, APPLE"
        varchar provider_user_id "not null, unique with provider"
        varchar provider_email "len 255, nullable"
        timestamptz linked_at "not null"
    }

    USER_TWO_FACTOR_AUTH {
        uuid user_id PK "1-1 per user"
        boolean totp_enabled "not null, default false"
        varchar totp_secret_cipher "AES-256-GCM encrypted secret"
        boolean sms_enabled "not null, default false"
        timestamptz confirmed_at "nullable"
        timestamptz updated_at "not null"
    }

    TWO_FACTOR_BACKUP_CODES {
        uuid id PK "UUIDv7"
        uuid user_id FK "FK -> user_two_factor_auth.user_id ON DELETE CASCADE"
        varchar code_hash "SHA-256 hash of 8-digit backup code"
        timestamptz used_at "nullable, one-time use"
        timestamptz created_at "not null"
    }
```

### 4.2. Thiết kế Redis Schema Của Module `auth`

| Key Pattern | Kiểu Redis | Giá trị | TTL | Mục đích |
|---|---|---|---|---|
| `auth:otp:{purpose}:{target}` | `HASH` | `codeHash`, `attempts` (max 5), `resendAvailableAt` | 5 phút | Xác thực OTP đăng ký / quên mật khẩu / 2FA SMS, chống brute-force mã 6 số. |
| `auth:2fa-ticket:{ticketId}` | `VALUE (JSON)` | `{userId, ipAddress, userAgent, deviceName, deviceType}` | 5 phút | Ticket tạm thời trả về ở bước 1 khi user có bật 2FA (`mfaRequired = true`). |
| `auth:pwd-reset:{tokenHash}` | `STRING` | `userId` | 15 phút | Token đặt lại mật khẩu dùng 1 lần (`GETDEL` nguyên tử). |
| `auth:login-fail:{identifierOrIp}` | `STRING` (Counter) | Số lần nhập sai liên tiếp | 15 phút | Phục vụ `BruteForceLockoutLoginGuard` khóa tạm thời khi vượt ngưỡng. |
| `auth:refresh-grace:{previousTokenHash}` | `VALUE (JSON)` | `{issuedAccessToken, issuedRefreshToken, sessionId, ipAddress}` | 10 giây | Cửa sổ ân hạn chống **Concurrent Refresh Race**: khi mobile bắn 3-4 API song song lúc access token vừa hết hạn, request cùng phiên đến trong ≤ 10 giây nhận lại cặp token vừa xoay vòng thay vì bị đánh nhầm là bị trộm token! |

---

## 5. Đặc Tả Đầy Đủ 16 REST API Của Module `auth`

| # | Method & Path | Quyền | Request | Response | Nghiệp vụ Instagram chính |
|---|---|---|---|---|---|
| 1 | `POST /api/v1/auth/signup/send-otp` | Public (`@RateLimited`) | `SendSignupOtpRequest` (`email` hoặc `phone`) | `Void` | Kiểm tra chưa trùng định danh, sinh mã OTP 6 số, gửi qua `IOtpDeliveryChannel`. |
| 2 | `POST /api/v1/auth/signup/complete` | Public (`@RateLimited`) | `CompleteSignupRequest` (`email`/`phone`, `otpCode`, `username`, `password`, `fullName`, `dateOfBirth`, `deviceName`, `deviceType`) | `201 Created` — `AuthResultResponse` | Xác minh OTP, gọi `IUserIdentityFacade.registerUser`, mở phiên & cấp cặp token luôn. |
| 3 | `POST /api/v1/auth/login` | Public (`@RateLimited`) | `LoginRequest` (`identifier`, `password`, `deviceName`, `deviceType`) | `AuthResultResponse` | Nếu chưa bật 2FA → trả `issuedAccessToken` + `issuedRefreshToken`. Nếu đã bật 2FA → trả `mfaRequired = true` + `mfaChallengeTicket`. |
| 4 | `POST /api/v1/auth/login/verify-2fa` | Public (`@RateLimited`) | `VerifyTwoFactorLoginRequest` (`mfaChallengeTicket`, `code`, `isBackupCode`) | `AuthResultResponse` | Xác minh mã TOTP 6 số hoặc Backup Code 8 số → tiêu hủy ticket → cấp cặp token. |
| 5 | `POST /api/v1/auth/oauth2/login` | Public | `OAuth2LoginRequest` (`provider`, `token`, `deviceName`, `deviceType`) | `AuthResultResponse` | Xác thực token Google/Facebook qua `OAuth2StrategyRegistry`, liên kết hoặc tạo user mới và cấp phiên. |
| 6 | `POST /api/v1/auth/refresh` | Public | `RefreshTokenRequest` (`issuedRefreshToken`) | `AuthResultResponse` | Xoay vòng Refresh Token; nếu phát hiện dùng lại `previous_token_hash` đã xoay vòng → **thu hồi toàn bộ `token_family_id` ngay lập tức**. |
| 7 | `POST /api/v1/auth/logout` | Authenticated | Header Bearer | `Void` | Revoke `jti` hiện tại trên Redis + đánh dấu `revoked_at` cho `sessionId`. |
| 8 | `GET /api/v1/auth/sessions` | Authenticated | — | `List<DeviceSessionResponse>` | Màn hình *"Where you're logged in"*: thiết bị, vị trí, IP, lần hoạt động cuối, cờ `currentDevice`. |
| 9 | `DELETE /api/v1/auth/sessions/{sessionId}` | Authenticated | Path `sessionId` | `Void` | Đăng xuất từ xa 1 thiết bị cụ thể (ghi cả DB + `sec:revoked:session:{sessionId}`). |
| 10 | `POST /api/v1/auth/sessions/revoke-others` | Authenticated | — | `Void` | Thu hồi mọi phiên khác ngoại trừ thiết bị hiện tại. |
| 11 | `POST /api/v1/auth/password/forgot` | Public (`@RateLimited`) | `ForgotPasswordRequest` (`identifier`) | `Void` | Luôn trả `200 OK` (chống dò tài khoản tồn tại hay không); nếu tồn tại thì gửi OTP/link khôi phục. |
| 12 | `POST /api/v1/auth/password/reset` | Public (`@RateLimited`) | `ResetPasswordRequest` (`resetToken`, `newPassword`) | `Void` | Tiêu thụ token 1 lần, gọi `IUserIdentityFacade.resetPasswordHash`, thu hồi toàn bộ phiên cũ. |
| 13 | `POST /api/v1/auth/2fa/totp/setup` | Authenticated | — | `SetupTotpResponse` (`secret`, `otpAuthUri`) | Sinh secret TOTP mã hóa tạm để người dùng quét QR trên Google Authenticator. |
| 14 | `POST /api/v1/auth/2fa/totp/confirm` | Authenticated | `ConfirmTotpRequest` (`sixDigitCode`) | `List<String>` (8 Backup Codes) | Bật chính thức TOTP và trả về danh sách 8 mã dự phòng (chỉ hiện đúng 1 lần duy nhất). |
| 15 | `POST /api/v1/auth/2fa/backup-codes/regenerate` | Authenticated | — | `List<String>` | Hủy bộ mã dự phòng cũ và sinh mới 8 mã dự phòng. |
| 16 | `DELETE /api/v1/auth/2fa/totp` | Authenticated | `ConfirmTotpRequest` (`sixDigitCode`) | `Void` | Tắt xác thực 2 lớp sau khi xác nhận lại mã hiện tại. |

---

## 6. Sơ Đồ Tuần Tự (`sequenceDiagram`) Các Luồng Bảo Mật Nâng Cao

### 6.1. Luồng Đăng nhập có 2FA (Hai bước tách biệt qua Challenge Ticket)

```mermaid
sequenceDiagram
    participant Client
    participant Ctrl as AuthenticationController
    participant AuthSvc as AuthenticationService
    participant UserFacade as IUserIdentityFacade
    participant Verifier as IPasswordVerifier
    participant TwoFARepo as UserTwoFactorRepository
    participant TicketStore as ITwoFactorChallengeStore (Redis)
    participant Totp as ITotpVerifierPort
    participant SessionSvc as ISessionManagementUseCase

    Client->>Ctrl: POST /api/v1/auth/login (identifier, password)
    Ctrl->>AuthSvc: login(req, clientCtx)
    AuthSvc->>UserFacade: findByIdentifier(identifier)
    UserFacade-->>AuthSvc: UserIdentityView
    AuthSvc->>Verifier: verify(password, passwordHash)
    AuthSvc->>TwoFARepo: findById(userId)
    alt Đã bật 2FA (totpEnabled == true)
        AuthSvc->>TicketStore: saveChallengeTicket(userId, clientCtx, TTL 5m)
        AuthSvc-->>Ctrl: AuthResultResponse(mfaRequired=true, challengeTicket)
        Ctrl-->>Client: 200 OK (mfaRequired=true, challengeTicket)
        Client->>Ctrl: POST /api/v1/auth/login/verify-2fa (challengeTicket, code)
        Ctrl->>AuthSvc: verifyTwoFactorLogin(req, clientCtx)
        AuthSvc->>TicketStore: consumeTicket(challengeTicket)
        AuthSvc->>Totp: verifyCode(decryptedSecret, code, now)
        AuthSvc->>SessionSvc: issueSessionAndTokens(user, clientCtx)
        SessionSvc-->>Client: 200 OK (issuedAccessToken + issuedRefreshToken)
    else Chưa bật 2FA
        AuthSvc->>SessionSvc: issueSessionAndTokens(user, clientCtx)
        SessionSvc-->>Client: 200 OK (issuedAccessToken + issuedRefreshToken)
    end
```

### 6.2. Phát hiện Đánh Cắp Refresh Token Theo Họ Token (`token_family_id`)

```mermaid
sequenceDiagram
    participant AttackerOrClient
    participant SessionSvc as SessionManagementService
    participant Repo as AuthSessionRepository
    participant RevStore as IAccessTokenRevocationStore (Redis)
    participant Outbox as IDomainEventPublisher

    AttackerOrClient->>SessionSvc: rotateSessionTokens(rawRefreshToken)
    SessionSvc->>SessionSvc: hash = sha256(rawRefreshToken)
    SessionSvc->>Repo: findByRefreshTokenHashOrPreviousTokenHash(hash)
    alt Khớp với previous_token_hash (Token cũ đã xoay vòng!)
        alt Trong cửa sổ ân hạn <= 10s và trùng device/IP (auth:refresh-grace hit)
            SessionSvc-->>AttackerOrClient: 200 OK (trả lại cặp token mới đã cache cho concurrent mobile request)
        else Quá cửa sổ ân hạn hoặc khác ngữ cảnh thiết bị (Nghi vấn đánh cắp!)
            SessionSvc->>Repo: revokeEntireTokenFamily(tokenFamilyId, TOKEN_REUSE_THEFT)
            SessionSvc->>RevStore: revokeSession(sessionId)
            SessionSvc->>Outbox: publish(RefreshTokenReuseDetectedEvent)
            SessionSvc-->>AttackerOrClient: 401 AUTH_COMPROMISED_REFRESH_TOKEN
        end
    else Khớp với refresh_token_hash hiện hành & chưa hết hạn
        SessionSvc->>SessionSvc: Sinh newRefreshToken & newAccessToken
        SessionSvc->>Repo: update(previous_token_hash = hash, refresh_token_hash = newHash, rotated_at = now)
        SessionSvc->>RevStore: cacheRefreshGrace(hash, newTokens, TTL 10s)
        SessionSvc-->>AttackerOrClient: 200 OK (newAccessToken + newRefreshToken)
    end
```
