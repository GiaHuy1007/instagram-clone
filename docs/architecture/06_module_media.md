# 06. Module `media` — Upload Presigned S3/MinIO, Xử Lý Ảnh/Video & Bảo Vệ File Chuẩn Instagram

> [!IMPORTANT]
> Module `media` tách hoàn toàn luồng lưu trữ tệp nặng khỏi các module nghiệp vụ (`user`, `post`, `story`, `chat`). Thiết kế giải quyết trực tiếp 4 bài toán sống còn: **Không đẩy file 100MB qua RAM của Spring Boot (Presigned URL)**, **Xóa tọa độ GPS EXIF & nén đa phân giải**, **Kiểm tra Magic Bytes chống file độc hại giả đuôi**, **Chống IDOR (không ai gắn được media của người khác)**, và **Dọn rác file mồ côi sau 24 giờ**.

---

## 1. Cây Thư Mục Riêng Của Module `media`

```text
cntt.dev.backend.media/
├── api/                                                    # CONTRACT CÔNG KHAI CHO USER/POST/STORY/CHAT
│   ├── [I] IMediaAssetFacade.java
│   ├── [R] MediaAssetView.java
│   ├── [R] MediaVariantView.java
│   └── [R] AttachMediaCommand.java
├── event/
│   ├── [A] BaseMediaEvent.java
│   ├── [C] MediaReadyEvent.java
│   └── [C] MediaProcessingFailedEvent.java
└── internal/
    ├── adapter/
    │   ├── [C] S3MinioObjectStorageAdapter.java
    │   └── [C] TikaMagicByteInspector.java
    ├── config/
    │   ├── [R] MediaStorageProperties.java
    │   └── [C] MediaSecurityRouteProvider.java
    ├── controller/
    │   └── [C] MediaUploadController.java
    ├── dto/
    │   ├── [R] InitiateUploadRequest.java
    │   ├── [R] InitiateUploadResponse.java
    │   ├── [R] CompleteUploadRequest.java
    │   └── [R] MediaStatusResponse.java
    ├── entity/
    │   ├── [C] MediaAssetEntity.java
    │   ├── [C] MediaVariantEntity.java
    │   ├── [E] MediaType.java
    │   ├── [E] MediaPurpose.java
    │   ├── [E] MediaStatus.java
    │   └── [E] VariantProfile.java
    ├── exception/
    │   ├── [E] MediaErrorCode.java
    │   ├── [A] MediaDomainException.java
    │   ├── [C] MediaNotFoundException.java
    │   ├── [C] MediaOwnershipViolationException.java
    │   ├── [C] UnsupportedMediaFormatException.java
    │   └── [C] MediaNotReadyException.java
    ├── job/
    │   └── [C] OrphanMediaCleanupScheduler.java
    ├── port/
    │   ├── [I] IObjectStoragePort.java
    │   ├── [I] IMediaMagicByteInspector.java
    │   ├── [I] IMediaProcessorStrategy.java
    │   └── [R] PresignedUploadTicket.java
    ├── processor/
    │   ├── [C] ImageVariantProcessorStrategy.java
    │   ├── [C] VideoFaststartProcessorStrategy.java
    │   ├── [C] MediaProcessorRegistry.java
    │   └── [C] MediaProcessingWorker.java
    ├── repository/
    │   ├── [I] MediaAssetRepository.java
    │   └── [I] MediaVariantRepository.java
    └── service/
        ├── [I] IMediaUploadUseCase.java
        ├── [C] MediaUploadService.java
        └── [C] MediaFacadeAdapter.java
```

---

## 2. Phân Tích Thiết Kế SOLID & Giải Thích Toàn Bộ 42 Class/Interface Trong `media`

### 2.1. Tổng Quan Thiết Kế SOLID Của Module `media`

- **SRP**: Tách luồng cấp Presigned URL & xác nhận upload (`MediaUploadService`) khỏi luồng xử lý nén ảnh/video nặng bất đồng bộ (`MediaProcessingWorker`) và job dọn file mồ côi (`OrphanMediaCleanupScheduler`).
- **OCP**: `IMediaProcessorStrategy` + `MediaProcessorRegistry` cho phép thêm chiến lược xử lý Audio Voice Note hay HLS Adaptive Bitrate mà không sửa worker cốt lõi.
- **ISP + Security**: `IMediaAssetFacade` cung cấp cổng duy nhất `attachOwnedReadyMedia(...)` giúp `post`/`story`/`chat`/`user` vừa kiểm ownership chống IDOR vừa chuyển trạng thái `READY -> ATTACHED` nguyên tử.
- **DIP**: Cô lập toàn bộ AWS S3/MinIO SDK sau `IObjectStoragePort` và Apache Tika sau `IMediaMagicByteInspector`.

### 2.2. Giải Thích Chi Tiết Từng Package & File (42/42)

#### `media.api` — Public Contract Cho `user`, `post`, `story`, `chat` (4 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `IMediaAssetFacade` | `[I]` Interface | **ISP + DIP** | Facade duy nhất để các module khác gắn media chính chủ đang `READY` (`attachOwnedReadyMedia`), lấy hàng loạt metadata + biến thể (`getAssetsWithVariants`), cấp Signed Read URL cho media riêng tư và lên lịch xóa media khi bài/story bị xóa. |
| `MediaAssetView` | `[R]` Record | **SRP** | Ảnh chụp công khai của một tài nguyên media (`mediaId`, `mediaType`, `status`, `width`, `height`, `durationMs`, `blurhash`, `List<MediaVariantView> variants`). |
| `MediaVariantView` | `[R]` Record | **SRP** | Mô tả một phiên bản đã xử lý (`VariantProfile profile`, `url`, `mimeType`, `width`, `height`, `sizeBytes`) để client chọn đúng độ phân giải (thumbnail 320px hay feed 1080px). |
| `AttachMediaCommand` | `[R]` Record | **SRP** | Command chứa `ownerId`, tập `mediaIds`, `attachedEntityType` (`POST`, `STORY`, `USER_AVATAR`, `CHAT_MSG`) và `attachedEntityId` gửi sang `IMediaAssetFacade` để gắn nguyên tử chống IDOR. |

#### `media.event` — Sự Kiện Xử Lý Media Qua Outbox → Kafka (3 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `BaseMediaEvent` | `[A]` Abstract | **LSP + DRY** | Kế thừa `BaseDomainEvent`, gắn sẵn `aggregateType = "MEDIA"`, `mediaId`, `ownerId` và topic `instagram.media.events`. |
| `MediaReadyEvent` | `[C]` Class | **OCP** | Phát khi `MediaProcessingWorker` nén xong toàn bộ variant và chuyển trạng thái `READY` (dùng đẩy thông báo realtime cho client mở nút Đăng bài). |
| `MediaProcessingFailedEvent` | `[C]` Class | **OCP** | Phát khi file lỗi/hỏng codec trong quá trình transcode để client hiển thị thông báo tải lại file khác. |

#### `media.internal.adapter` — Infrastructure Adapters (2 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `S3MinioObjectStorageAdapter` | `[C]` Class | **DIP + SRP** | Adapter duy nhất làm việc với AWS S3 SDK v2 (tương thích MinIO local, AWS S3, Cloudflare R2): sinh Presigned PUT/GET URL, gọi `HeadObject` kiểm kích thước, đọc 32 byte đầu, upload variant và xóa object. |
| `TikaMagicByteInspector` | `[C]` Class | **DIP + SRP** | Thực thi `IMediaMagicByteInspector` bằng Apache Tika: phân tích chữ ký nhị phân (Magic Bytes) để xác định MIME thật, chặn tuyệt đối file độc hại đổi đuôi (`.html`/`.exe` giả `.jpg`). |

#### `media.internal.config` (2 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `MediaStorageProperties` | `[R]` Record | **SRP** | `@ConfigurationProperties` nạp cấu hình S3/MinIO (`endpoint`, `bucket`, `cdnBaseUrl`, `presignedPutTtl`, `presignedGetTtl`, hạn mức dung lượng tối đa theo từng `MediaPurpose`, thời hạn dọn rác 24h). |
| `MediaSecurityRouteProvider` | `[C]` Class | **OCP** | Thực thi `ISecurityRouteProvider`: yêu cầu Authenticated cho toàn bộ endpoint upload/status/signed-url/delete của module `media`. |

#### `media.internal.controller` (1 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `MediaUploadController` | `[C]` Class | **SRP** | REST Controller (`/api/v1/media/**`) mở 6 API: initiate đơn lẻ, batch-initiate tối đa 10 item cho Carousel, confirm upload, kiểm tra trạng thái xử lý, cấp Signed URL đọc riêng tư và hủy media chưa gắn. |

#### `media.internal.dto` (4 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `InitiateUploadRequest` | `[R]` Record | **SRP** | Request xin vé upload gồm `MediaPurpose`, `MediaType`, `declaredMimeType` và `fileSizeBytes` để kiểm tra hạn mức trước khi cấp URL. |
| `InitiateUploadResponse` | `[R]` Record | **SRP** | Response trả về `mediaId`, `presignedPutUrl`, `requiredHeaders` và `expiresAt` để client đẩy binary thẳng lên S3/MinIO không qua RAM backend. |
| `CompleteUploadRequest` | `[R]` Record | **SRP** | Request xác nhận client đã hoàn tất PUT file lên S3 kèm `etag` trả về từ S3. |
| `MediaStatusResponse` | `[R]` Record | **SRP** | Response trạng thái xử lý media (`mediaId`, `status`, `blurhash`, kích thước/thời lượng và danh sách `variants` khi đã `READY`). |

#### `media.internal.entity` — Domain Entities & Enums (6 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `MediaAssetEntity` | `[C]` Class | **SRP + LSP** | Aggregate root bảng `media_assets` (kế thừa `AuditableEntity`): quản lý `ownerId`, `mediaType`, `purpose`, `status`, `rawObjectKey`, `detectedMimeType`, `fileSizeBytes`, kích thước/thời lượng, `blurhash`, liên kết entity đã gắn và mốc `expiresIfUnattachedAt` (+24h). |
| `MediaVariantEntity` | `[C]` Class | **SRP** | Entity bảng `media_variants`: lưu từng phiên bản đã xử lý thuộc một `MediaAssetEntity` (`profile`, `objectKey`, `mimeType`, `width`, `height`, `sizeBytes`). |
| `MediaType` | `[E]` Enum | **SRP** | Chủng loại tệp media: `IMAGE`, `VIDEO`, `AUDIO` dùng làm khóa chọn `IMediaProcessorStrategy`. |
| `MediaPurpose` | `[E]` Enum | **SRP** | Ngữ cảnh sử dụng (`POST`, `REEL`, `STORY`, `AVATAR`, `CHAT`) quyết định hạn mức dung lượng, đường dẫn S3, tập variant cần sinh và chính sách Signed URL. |
| `MediaStatus` | `[E]` Enum | **SRP** | Máy trạng thái vòng đời media: `INITIATED` → `UPLOADED` → `PROCESSING` → `READY` → `ATTACHED` (hoặc `FAILED` / `EXPIRED`). |
| `VariantProfile` | `[E]` Enum | **SRP** | Các cấu hình đầu ra chuẩn Instagram: `THUMBNAIL_320`, `FEED_1080`, `ORIGINAL_STRIPPED`, `VIDEO_720P_MP4`, `VIDEO_POSTER`. |

#### `media.internal.exception` (6 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `MediaErrorCode` | `[E]` Enum | **OCP** | Thực thi `IErrorCode` khai báo các mã lỗi chuẩn hóa cho module `media` (`MEDIA_NOT_FOUND`, `MEDIA_OWNERSHIP_VIOLATION`, `MEDIA_UNSUPPORTED_FORMAT`, `MEDIA_NOT_READY`, `MEDIA_SIZE_EXCEEDED`...). |
| `MediaDomainException` | `[A]` Abstract | **LSP + OCP** | Exception nền của module `media` kế thừa `BaseDomainException`. |
| `MediaNotFoundException` | `[C]` Class | **LSP** | Ném `404` khi `mediaId` không tồn tại hoặc đã bị dọn rác `EXPIRED`. |
| `MediaOwnershipViolationException` | `[C]` Class | **LSP** | Ném `403` khi user cố xác nhận, xem trạng thái, xóa hoặc gắn `mediaId` thuộc quyền sở hữu của người khác (phòng thủ IDOR). |
| `UnsupportedMediaFormatException` | `[C]` Class | **LSP** | Ném `400` khi MIME khai báo không được phép hoặc Magic Bytes thực tế trên S3 không khớp định dạng ảnh/video hợp lệ. |
| `MediaNotReadyException` | `[C]` Class | **LSP** | Ném `409` khi user bấm đăng bài/story nhưng media vẫn đang `INITIATED`/`PROCESSING`, đã `FAILED` hoặc đã `ATTACHED` vào thực thể khác. |

#### `media.internal.job` (1 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `OrphanMediaCleanupScheduler` | `[C]` Class | **SRP** | Cronjob chạy mỗi giờ quét các bản ghi chưa gắn đã quá hạn `expiresIfUnattachedAt < now()` (user chọn ảnh lên rồi thoát app), xóa cả file raw lẫn variant trên S3/MinIO và đánh dấu `EXPIRED`. |

#### `media.internal.port` — Hexagonal Ports & Value Object (4 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `IObjectStoragePort` | `[I]` Interface | **DIP (Hexagonal Port)** | Port trừu tượng hóa mọi thao tác Object Storage (tạo Presigned PUT/GET URL, kiểm tra tồn tại & kích thước, đọc header bytes, ghi processed object và xóa object). |
| `IMediaMagicByteInspector` | `[I]` Interface | **DIP + SRP** | Port nhận mảng byte đầu tiên của file và trả về MIME type thực sự dựa trên cấu trúc nhị phân. |
| `IMediaProcessorStrategy` | `[I]` Interface | **OCP + Strategy** | Hợp đồng chiến lược xử lý media nền (`supports(mediaType)`, `process(asset) -> List<MediaVariantEntity>`). |
| `PresignedUploadTicket` | `[R]` Record | **SRP** | Value object trả về từ `IObjectStoragePort.createPresignedPutUrl(...)` gồm `objectKey`, `uploadUrl`, `requiredHeaders` và `expiresAt`. |

#### `media.internal.processor` — Chiến Lược & Worker Xử Lý Nền (4 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `ImageVariantProcessorStrategy` | `[C]` Class | **OCP + SRP** | Xử lý `MediaType.IMAGE`: xóa toàn bộ metadata nhạy cảm **EXIF GPS/camera**, tự xoay theo orientation, tạo mã **Blurhash** và xuất các biến thể WebP (`THUMBNAIL_320`, `FEED_1080`, `ORIGINAL_STRIPPED`). |
| `VideoFaststartProcessorStrategy` | `[C]` Class | **OCP + SRP** | Xử lý `MediaType.VIDEO`: kiểm tra thời lượng/codec qua FFmpeg, xuất khung ảnh bìa (`VIDEO_POSTER`), chuyển mã MP4 H.264 đặt `moov atom` lên đầu (`-movflags +faststart`) giúp phát tức thì trên mobile. |
| `MediaProcessorRegistry` | `[C]` Class | **OCP + Registry** | Thu thập toàn bộ `List<IMediaProcessorStrategy>` và tìm đúng strategy xử lý theo `MediaType` mà không dùng câu lệnh `if/else` cứng. |
| `MediaProcessingWorker` | `[C]` Class | **SRP** | Worker bất đồng bộ nhận job sau khi upload xác nhận hợp lệ, điều phối `MediaProcessorRegistry`, lưu `MediaVariantEntity`, cập nhật `MediaAssetEntity` sang `READY` (hoặc `FAILED`) và phát `MediaReadyEvent` / `MediaProcessingFailedEvent`. |

#### `media.internal.repository` (2 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `MediaAssetRepository` | `[I]` Interface | **DIP** | JPA repository bảng `media_assets`: tìm theo ID/ownerId, khóa/kiểm tra hàng loạt danh sách `mediaIds` khi attach và truy vấn batch file mồ côi quá hạn cho scheduler. |
| `MediaVariantRepository` | `[I]` Interface | **DIP** | JPA repository bảng `media_variants`: lưu hàng loạt biến thể sau khi xử lý và truy vấn tất cả variant theo tập `mediaIds` chống N+1. |

#### `media.internal.service` (3 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `IMediaUploadUseCase` | `[I]` Interface | **ISP + DIP** | UseCase cho luồng client upload: khởi tạo upload (đơn/batch), xác nhận đã upload lên S3, xem trạng thái xử lý và hủy file chưa gắn. |
| `MediaUploadService` | `[C]` Class | **SRP** | Thực thi `IMediaUploadUseCase`: kiểm hạn mức kích thước theo `MediaPurpose`, sinh key UUIDv7 và Presigned URL, xác minh file tồn tại + Magic Bytes thật trên S3 (xóa ngay file giả mạo), rồi kích hoạt `MediaProcessingWorker`. |
| `MediaFacadeAdapter` | `[C]` Class | **ISP + Facade** | Thực thi `IMediaAssetFacade` phục vụ các module nghiệp vụ khác: kiểm tra ownership & `READY` cho danh sách media, chuyển `ATTACHED` nguyên tử, tổng hợp `MediaAssetView` kèm URL CDN/Signed URL và đánh dấu xóa media khi bài viết bị gỡ. |

---

## 3. Sơ Đồ Class UML (`classDiagram`) Của Module `media`

```mermaid
classDiagram
    class IMediaAssetFacade {
        <<interface>>
        +attachOwnedReadyMedia(AttachMediaCommand cmd) List~MediaAssetView~
        +getAssetsWithVariants(Set~UUID~ mediaIds) Map~UUID,MediaAssetView~
        +generateSignedReadUrl(UUID mediaId, Duration ttl) String
        +scheduleMediaDeletion(Set~UUID~ mediaIds) void
    }

    class IMediaUploadUseCase {
        <<interface>>
        +initiateUpload(UUID ownerId, InitiateUploadRequest req) InitiateUploadResponse
        +confirmUploaded(UUID ownerId, UUID mediaId, CompleteUploadRequest req) MediaStatusResponse
        +getStatus(UUID ownerId, UUID mediaId) MediaStatusResponse
        +deleteUnattached(UUID ownerId, UUID mediaId) void
    }

    class IObjectStoragePort {
        <<interface>>
        +createPresignedPutUrl(String objectKey, String mimeType, long maxBytes, Duration ttl) PresignedUploadTicket
        +createPresignedGetUrl(String objectKey, Duration ttl) String
        +verifyObjectExistsAndSize(String objectKey) long
        +readHeaderBytes(String objectKey, int numBytes) byte[]
        +putProcessedObject(String objectKey, InputStream data, String mimeType) void
        +deleteObject(String objectKey) void
    }

    class IMediaProcessorStrategy {
        <<interface>>
        +supports(MediaType mediaType) boolean
        +process(MediaAssetEntity asset) List~MediaVariantEntity~
    }

    class MediaProcessorRegistry {
        -List~IMediaProcessorStrategy~ strategies
        +resolve(MediaType type) IMediaProcessorStrategy
    }

    class MediaUploadService {
        -MediaAssetRepository assetRepository
        -IObjectStoragePort storagePort
        -IMediaMagicByteInspector magicByteInspector
        -IDomainEventPublisher eventPublisher
    }

    class MediaProcessingWorker {
        -MediaAssetRepository assetRepository
        -MediaVariantRepository variantRepository
        -MediaProcessorRegistry processorRegistry
        -IDomainEventPublisher eventPublisher
    }

    class MediaAssetEntity {
        -UUID ownerId
        -MediaType mediaType
        -MediaPurpose purpose
        -MediaStatus status
        -String rawObjectKey
        -String detectedMimeType
        -long fileSizeBytes
        -Integer width
        -Integer height
        -Integer durationMs
        -String blurhash
        -Instant expiresIfUnattachedAt
    }

    class MediaVariantEntity {
        -VariantProfile profile
        -String objectKey
        -String mimeType
        -int width
        -int height
        -long sizeBytes
    }

    class MediaUploadController
    class MediaStorageProperties {
        <<record>>
    }
    class MediaSecurityRouteProvider
    class ISecurityRouteProvider {
        <<interface>>
    }
    class OrphanMediaCleanupScheduler
    class MediaAssetView {
        <<record>>
    }
    class MediaVariantView {
        <<record>>
    }
    class MediaFacadeAdapter
    class S3MinioObjectStorageAdapter
    class ImageVariantProcessorStrategy
    class VideoFaststartProcessorStrategy
    class IMediaMagicByteInspector {
        <<interface>>
    }
    class TikaMagicByteInspector
    class IDomainEventPublisher {
        <<interface>>
    }

    MediaUploadController --> IMediaUploadUseCase : injects
    MediaSecurityRouteProvider ..|> ISecurityRouteProvider : implements (common)
    MediaFacadeAdapter ..|> IMediaAssetFacade : implements
    MediaAssetView "1" *-- "0..*" MediaVariantView : contains
    MediaFacadeAdapter ..> MediaAssetView : returns
    MediaUploadService ..|> IMediaUploadUseCase : implements
    MediaUploadService --> MediaStorageProperties : injects
    S3MinioObjectStorageAdapter ..|> IObjectStoragePort : implements
    S3MinioObjectStorageAdapter --> MediaStorageProperties : injects
    TikaMagicByteInspector ..|> IMediaMagicByteInspector : implements
    ImageVariantProcessorStrategy ..|> IMediaProcessorStrategy : implements
    VideoFaststartProcessorStrategy ..|> IMediaProcessorStrategy : implements
    MediaProcessorRegistry o-- IMediaProcessorStrategy : injects List
    MediaUploadService --> IObjectStoragePort : injects
    MediaUploadService --> IMediaMagicByteInspector : injects
    MediaUploadService ..> IDomainEventPublisher : imports (common)
    MediaProcessingWorker --> MediaProcessorRegistry : injects
    MediaProcessingWorker ..> IDomainEventPublisher : imports (common)
    OrphanMediaCleanupScheduler --> IObjectStoragePort : injects
    MediaAssetEntity "1" *-- "0..*" MediaVariantEntity : owns
```

### 3.2. Sơ đồ Events & Exceptions Của Module `media`

```mermaid
classDiagram
    class BaseDomainEvent {
        <<abstract>>
    }
    class BaseMediaEvent {
        <<abstract>>
    }
    class MediaReadyEvent
    class MediaProcessingFailedEvent

    class BaseDomainException {
        <<abstract>>
    }
    class IErrorCode {
        <<interface>>
    }
    class MediaErrorCode {
        <<enumeration>>
    }
    class MediaDomainException {
        <<abstract>>
    }
    class MediaNotFoundException
    class MediaOwnershipViolationException
    class UnsupportedMediaFormatException
    class MediaNotReadyException

    BaseMediaEvent --|> BaseDomainEvent : extends (common)
    MediaReadyEvent --|> BaseMediaEvent : extends
    MediaProcessingFailedEvent --|> BaseMediaEvent : extends
    MediaDomainException --|> BaseDomainException : extends (common)
    MediaNotFoundException --|> MediaDomainException : extends
    MediaOwnershipViolationException --|> MediaDomainException : extends
    UnsupportedMediaFormatException --|> MediaDomainException : extends
    MediaNotReadyException --|> MediaDomainException : extends
    MediaErrorCode ..|> IErrorCode : implements (common)
    MediaDomainException --> MediaErrorCode : uses
```

### 3.3. Sơ đồ Repositories, DTOs, Port Value Objects & Enums Của Module `media`

```mermaid
classDiagram
    class MediaAssetRepository {
        <<interface>>
    }
    class MediaVariantRepository {
        <<interface>>
    }
    class AttachMediaCommand {
        <<record>>
    }
    class InitiateUploadRequest {
        <<record>>
    }
    class InitiateUploadResponse {
        <<record>>
    }
    class CompleteUploadRequest {
        <<record>>
    }
    class MediaStatusResponse {
        <<record>>
    }
    class PresignedUploadTicket {
        <<record>>
    }
    class MediaType {
        <<enumeration>>
    }
    class MediaPurpose {
        <<enumeration>>
    }
    class MediaStatus {
        <<enumeration>>
    }
    class VariantProfile {
        <<enumeration>>
    }

    MediaAssetRepository ..> MediaAssetEntity : persists
    MediaVariantRepository ..> MediaVariantEntity : persists
    MediaUploadService --> MediaAssetRepository : injects
    MediaProcessingWorker --> MediaAssetRepository : injects
    MediaProcessingWorker --> MediaVariantRepository : injects
    IMediaAssetFacade ..> AttachMediaCommand : accepts
    MediaUploadController ..> InitiateUploadRequest : receives
    MediaUploadController ..> InitiateUploadResponse : returns
    MediaUploadController ..> CompleteUploadRequest : receives
    MediaUploadController ..> MediaStatusResponse : returns
    IObjectStoragePort ..> PresignedUploadTicket : returns
    MediaAssetEntity --> MediaType : uses
    MediaAssetEntity --> MediaPurpose : uses
    MediaAssetEntity --> MediaStatus : uses
    MediaVariantEntity --> VariantProfile : uses
```

---

## 4. Database Schema (`V5__media_assets_init.sql`) & Quy Ước S3 Object Key

```mermaid
erDiagram
    MEDIA_ASSETS ||--o{ MEDIA_VARIANTS : "produces"

    MEDIA_ASSETS {
        uuid id PK "UUIDv7"
        uuid owner_id "indexed, anti-IDOR owner check"
        varchar media_type "IMAGE, VIDEO, AUDIO"
        varchar purpose "POST, REEL, STORY, AVATAR, CHAT"
        varchar status "INITIATED, UPLOADED, PROCESSING, READY, ATTACHED, FAILED, EXPIRED"
        varchar raw_object_key UK "raw/{purpose}/{yyyy}/{MM}/{mediaId}"
        varchar detected_mime_type "verified via magic bytes"
        bigint file_size_bytes "not null"
        int width "nullable until processed"
        int height "nullable until processed"
        int duration_ms "for VIDEO/AUDIO, nullable"
        varchar blurhash "len 64, instant placeholder blur like Instagram"
        varchar attached_entity_type "POST, STORY, USER_AVATAR, CHAT_MSG"
        uuid attached_entity_id "nullable"
        timestamptz expires_if_unattached_at "created_at + 24h"
        timestamptz created_at "not null"
        timestamptz updated_at "not null"
        bigint version "not null"
    }

    MEDIA_VARIANTS {
        uuid id PK "UUIDv7"
        uuid media_id FK "FK -> media_assets.id ON DELETE CASCADE"
        varchar profile "THUMBNAIL_320, FEED_1080, ORIGINAL_STRIPPED, VIDEO_720P_MP4, VIDEO_POSTER"
        varchar object_key UK "processed/{mediaId}/{profile}.{ext}"
        varchar mime_type "image/webp, video/mp4..."
        int width "not null"
        int height "not null"
        bigint size_bytes "not null"
        timestamptz created_at "not null"
    }
```

- **Quy tắc bảo vệ file riêng tư & dọn rác**:
  - Đường dẫn S3 dùng hoàn toàn `UUIDv7` ngẫu nhiên (không bao giờ dùng tên file gốc hay `userId` tuần tự). Với `purpose = CHAT` hoặc tài khoản Private, trả **Signed CDN/S3 URL** có hạn ngắn (15–60 phút).
  - `OrphanMediaCleanupScheduler` chạy mỗi 1 giờ quét `idx_media_orphan` (`WHERE status IN ('INITIATED', 'UPLOADED', 'READY') AND expires_if_unattached_at < now()`), xóa file trên S3 và chuyển trạng thái `EXPIRED`.

---

## 5. Đặc Tả 6 REST API Của Module `media`

| # | Method & Path | Quyền | Request | Response | Nghiệp vụ chính |
|---|---|---|---|---|---|
| 1 | `POST /api/v1/media/uploads/initiate` | Authenticated (`@RateLimited`) | `InitiateUploadRequest` (`purpose`, `mediaType`, `declaredMimeType`, `fileSizeBytes`) | `201 Created` — `InitiateUploadResponse` (`mediaId`, `presignedPutUrl`, `requiredHeaders`, `expiresAt`) | Kiểm tra hạn mức dung lượng (Ảnh ≤ 20MB, Reel ≤ 200MB, Story ≤ 50MB), tạo bản ghi `INITIATED`, cấp Presigned PUT URL 10 phút. |
| 2 | `POST /api/v1/media/uploads/{mediaId}/complete` | Authenticated | `CompleteUploadRequest` (`etag`) | `202 Accepted` — `MediaStatusResponse` | Xác nhận file đã có trên S3, kiểm tra **Magic Bytes**, chuyển `PROCESSING` và đẩy job xử lý nền. |
| 3 | `GET /api/v1/media/{mediaId}/status` | Authenticated (Owner) | Path `mediaId` | `MediaStatusResponse` (`status`, `blurhash`, `variants`) | Client polling (hoặc nhận WS event `MediaReadyEvent`) trước khi cho bấm "Đăng bài". |
| 4 | `GET /api/v1/media/{mediaId}/signed-url` | Authenticated | `?profile=FEED_1080` | `{ url, expiresAt }` | Cấp Signed URL ngắn hạn cho media riêng tư sau khi xác minh quyền truy cập. |
| 5 | `DELETE /api/v1/media/{mediaId}` | Authenticated (Owner) | Path `mediaId` | `Void` | Hủy upload dở dang (chỉ cho xóa khi chưa `ATTACHED`). |
| 6 | `POST /api/v1/media/uploads/batch-initiate` | Authenticated (`@RateLimited`) | `List<InitiateUploadRequest>` (tối đa 10 item cho Carousel) | `List<InitiateUploadResponse>` | Cấp cùng lúc tối đa 10 Presigned URL cho 1 bài Carousel Instagram. |

---

## 6. Sơ Đồ Tuần Tự (`sequenceDiagram`) Upload Presigned & Gắn Vào Bài Viết

```mermaid
sequenceDiagram
    participant Client
    participant Ctrl as MediaUploadController
    participant Svc as MediaUploadService
    participant S3 as IObjectStoragePort (S3/MinIO)
    participant Inspector as IMediaMagicByteInspector
    participant Worker as MediaProcessingWorker
    participant Outbox as IDomainEventPublisher

    Client->>Ctrl: POST /api/v1/media/uploads/initiate (IMAGE, POST, 4MB)
    Ctrl->>Svc: initiateUpload(userId, req)
    Svc->>S3: createPresignedPutUrl(key, mime, 20MB, 10m)
    S3-->>Svc: PresignedUploadTicket
    Svc-->>Client: 201 (mediaId, presignedPutUrl)
    Client->>S3: HTTP PUT binary trực tiếp lên S3 (không qua Spring Boot!)
    S3-->>Client: 200 OK (ETag)
    Client->>Ctrl: POST /api/v1/media/uploads/{mediaId}/complete
    Ctrl->>Svc: confirmUploaded(userId, mediaId)
    Svc->>S3: verifyObjectExistsAndSize & readHeaderBytes(32)
    Svc->>Inspector: detectTrueMimeType(bytes)
    alt File giả mạo định dạng (ví dụ .exe đổi thành .jpg)
        Svc->>S3: deleteObject(rawKey)
        Svc-->>Client: 400 MEDIA_UNSUPPORTED_FORMAT
    else Hợp lệ
        Svc->>Worker: Dispatch async processing job (status = PROCESSING)
        Svc-->>Client: 202 Accepted
        Worker->>Worker: Strip EXIF GPS + tạo Blurhash + nén WebP 320px/1080px
        Worker->>S3: putProcessedObject(variants)
        Worker->>Outbox: publish(MediaReadyEvent -> status = READY)
    end
```
