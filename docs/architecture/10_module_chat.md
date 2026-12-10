# 10. Module `chat` — Direct Messages, Group Chat, Message Requests, WebSocket & Online Presence

> [!IMPORTANT]
> Module `chat` lưu lịch sử tin nhắn tốc độ ghi cao trên **MongoDB 8**, phân phối real-time đa server node qua **Spring WebSocket STOMP + Redis Pub/Sub**, và giải quyết đầy đủ 6 bài toán thực tế của Instagram DM: **Chống tạo trùng phòng 1-1 (`directPairKey`)**, **Chống gửi trùng & đồng bộ bù khi rớt mạng (`clientMessageId` + `seq`)**, **Hòm tin nhắn chờ chống quấy rối (*Message Requests*: tối đa 1 tin text, chặn ảnh/video & ẩn Seen)**, **Đếm chưa đọc không xung đột bằng `lastReadSeq`**, **Thu hồi tin nhắn (Unsend)**, và **Trạng thái Online tuân thủ quyền riêng tư 2 chiều**.

---

## 1. Cây Thư Mục Riêng Của Module `chat`

```text
cntt.dev.backend.chat/
├── event/
│   ├── [A] BaseChatEvent.java
│   ├── [C] DirectMessageSentEvent.java
│   ├── [C] MessageRequestReceivedEvent.java
│   └── [C] MessageReactedEvent.java
└── internal/
    ├── broker/
    │   ├── [I] IRealtimeChatBroadcaster.java
    │   ├── [R] ChatRealtimeEnvelope.java
    │   ├── [C] RedisPubSubChatBroadcaster.java             # Phát tán tới mọi Server Node
    │   └── [C] StompUserSessionDispatcher.java             # Đẩy xuống WebSocket socket cục bộ
    ├── config/
    │   ├── [C] ChatSecurityRouteProvider.java
    │   └── [C] WebSocketJwtChannelInterceptor.java
    ├── controller/
    │   ├── [C] ConversationRestController.java
    │   ├── [C] MessageRestController.java
    │   └── [C] ChatWebSocketController.java                # @MessageMapping STOMP
    ├── document/                                           # MONGODB 8
    │   ├── [C] ConversationDocument.java
    │   ├── [C] ParticipantSubdocument.java
    │   ├── [C] LastMessagePreviewSubdocument.java
    │   ├── [C] MessageDocument.java
    │   ├── [C] MessageReactionSubdocument.java
    │   ├── [E] ConversationType.java                       # DIRECT, GROUP
    │   ├── [E] InboxFolder.java                            # PRIMARY, REQUESTS
    │   ├── [E] MessageType.java                            # TEXT, MEDIA, SHARED_POST, SHARED_STORY, VOICE, SYSTEM
    │   └── [E] ParticipantRole.java                        # MEMBER, ADMIN
    ├── dto/
    │   ├── [R] CreateDirectConversationRequest.java
    │   ├── [R] CreateGroupConversationRequest.java
    │   ├── [R] SendMessageRequest.java
    │   ├── [R] ReactMessageRequest.java
    │   ├── [R] MarkReadRequest.java
    │   ├── [R] TypingIndicatorPayload.java
    │   ├── [R] ConversationResponse.java
    │   ├── [R] MessageResponse.java
    │   └── [R] UserPresenceResponse.java
    ├── exception/
    │   ├── [E] ChatErrorCode.java
    │   ├── [A] ChatDomainException.java
    │   ├── [C] ConversationNotFoundException.java
    │   ├── [C] MessageRequestLimitReachedException.java
    │   └── [C] ChatAccessDeniedException.java
    ├── policy/
    │   ├── [I] IMessageSendPolicy.java
    │   ├── [C] BlockChatGuardPolicy.java
    │   └── [C] MessageRequestRestrictionPolicy.java        # Giới hạn 1 tin TEXT trước khi Accept!
    ├── presence/
    │   ├── [I] IOnlinePresenceStore.java
    │   └── [C] RedisOnlinePresenceStore.java
    ├── repository/
    │   ├── [I] ConversationMongoRepository.java
    │   └── [I] MessageMongoRepository.java
    └── service/
        ├── [I] IConversationUseCase.java
        ├── [C] ConversationService.java
        ├── [I] IMessageUseCase.java
        ├── [C] MessageService.java
        ├── [I] IPresenceUseCase.java
        └── [C] PresenceService.java
```

---

## 2. Phân Tích Thiết Kế SOLID & Giải Thích Toàn Bộ 49 Class/Interface Trong `chat`

### 2.1. Tổng Quan Thiết Kế SOLID Của Module `chat`

- **SRP + ISP**: Tách **3 UseCase** (`IConversationUseCase`, `IMessageUseCase`, `IPresenceUseCase`) và **3 Controller** (REST phòng chat, REST tin nhắn & presence, STOMP WebSocket) để luồng quản trị hội thoại, luồng tin nhắn tốc độ cao và luồng heartbeat online thay đổi độc lập.
- **OCP**: Chuỗi `IMessageSendPolicy` (`BlockChatGuardPolicy`, `MessageRequestRestrictionPolicy`) cho phép bổ sung luật chống spam/lọc từ khóa độc hại mà không sửa `MessageService`.
- **DIP**: Tách hoàn toàn tầng nghiệp vụ khỏi cơ chế truyền tải WebSocket đa node qua `IRealtimeChatBroadcaster` (V1 Redis Pub/Sub → V2 Kafka/NATS) và tách trạng thái hoạt động qua `IOnlinePresenceStore`.

### 2.2. Giải Thích Chi Tiết Từng Package & File (49/49)

#### `chat.event` — Domain Events Phát Qua Outbox → Kafka (4 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `BaseChatEvent` | `[A]` Abstract | **LSP + DRY** | Kế thừa `BaseDomainEvent`, gắn sẵn `aggregateType = "CHAT"`, `conversationId`, `senderId` và topic Kafka cho sự kiện tin nhắn. |
| `DirectMessageSentEvent` | `[C]` Class | **OCP** | Phát khi gửi tin nhắn trong phòng `PRIMARY` để `notification` gửi push tới các thành viên đang offline/không mute phòng. |
| `MessageRequestReceivedEvent` | `[C]` Class | **OCP** | Phát khi có người lạ gửi tin nhắn vào thư mục `REQUESTS` để báo số lượng yêu cầu tin nhắn chờ. |
| `MessageReactedEvent` | `[C]` Class | **OCP** | Phát khi thành viên thả biểu tượng cảm xúc vào tin nhắn của người khác để gửi thông báo phản hồi. |

#### `chat.internal.broker` — Phát Tán Realtime Đa Server Node (4 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `IRealtimeChatBroadcaster` | `[I]` Interface | **DIP** | Hợp đồng phát tán sự kiện realtime tới tập `recipientIds` bất kể họ đang kết nối WebSocket vào server node nào. |
| `ChatRealtimeEnvelope` | `[R]` Record | **SRP** | Gói dữ liệu chuẩn đẩy qua Pub/Sub và `/user/queue/chat.events` gồm `eventType` (`NEW_MESSAGE`, `MESSAGE_UNSENT`, `MESSAGE_REACTED`, `READ_RECEIPT`, `TYPING`), `conversationId`, `payload` và `sentAt`. |
| `RedisPubSubChatBroadcaster` | `[C]` Class | **SRP + DIP** | Thực thi `IRealtimeChatBroadcaster`: tuần tự hóa `ChatRealtimeEnvelope` + danh sách đích đẩy lên kênh Redis Pub/Sub `chat:ws-fanout` để mọi backend instance cùng nhận. |
| `StompUserSessionDispatcher` | `[C]` Class | **SRP** | Subscriber lắng nghe kênh `chat:ws-fanout` trên từng node: kiểm tra các `recipientIds` nào đang giữ kết nối STOMP cục bộ tại node mình và gọi `SimpMessagingTemplate.convertAndSendToUser(...)`. |

#### `chat.internal.config` (2 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `ChatSecurityRouteProvider` | `[C]` Class | **OCP** | Thực thi `ISecurityRouteProvider`: bảo vệ toàn bộ `/api/v1/chat/**` ở mức Authenticated và mở handshake `/ws` để `WebSocketJwtChannelInterceptor` xác thực JWT ở frame `CONNECT`. |
| `WebSocketJwtChannelInterceptor` | `[C]` Class | **SRP** | STOMP `ChannelInterceptor` chặn frame `CONNECT`: trích Bearer JWT từ native header, xác minh qua `IAccessTokenVerifier` & `IAccessTokenRevocationStore` rồi gắn `AuthenticatedPrincipal` vào phiên WebSocket (đồng thời ngắt kết nối khi session bị thu hồi). |

#### `chat.internal.controller` (3 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `ConversationRestController` | `[C]` Class | **SRP** | REST Controller (`/api/v1/chat/conversations/**`) phục vụ tạo/lấy phòng 1-1, tạo nhóm ≤ 50 người, liệt kê Inbox `PRIMARY`/`REQUESTS`, accept/decline Message Request, mute, thêm/xóa thành viên và rời nhóm. |
| `MessageRestController` | `[C]` Class | **SRP** | REST Controller (`/api/v1/chat/conversations/{id}/messages/**`, `/unread-count`, `/presence/batch`) phục vụ gửi tin qua HTTP, cuộn lịch sử `beforeSeq`, đồng bộ bù `afterSeq`, Unsend, thả emoji, đánh dấu đã đọc và hỏi trạng thái online. |
| `ChatWebSocketController` | `[C]` Class | **SRP** | STOMP `@Controller` xử lý 4 đích gửi realtime từ client (`/app/chat.send`, `/app/chat.typing`, `/app/chat.read`, `/app/presence.heartbeat`) ủy quyền trực tiếp cho `IMessageUseCase` và `IPresenceUseCase`. |

#### `chat.internal.document` — MongoDB 8 Documents, Subdocuments & Enums (9 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `ConversationDocument` | `[C]` Class | **SRP** | Document collection `conversations`: lưu `type`, `directPairKey` (partial unique index chống tạo trùng phòng 1-1), `lastSeq` (tăng nguyên tử), mảng `participants`, `lastMessagePreview`, `title`/`avatarUrl` (nhóm) và `updatedAt`. |
| `ParticipantSubdocument` | `[C]` Class | **SRP** | Subdocument nhúng trong `ConversationDocument` mô tả trạng thái riêng của từng thành viên (`userId`, `role`, `folder`, `lastReadSeq`, `muted`, `hiddenBeforeSeq`, `joinedAt`, `leftAt`). |
| `LastMessagePreviewSubdocument` | `[C]` Class | **SRP** | Subdocument nhúng lưu xem trước tin nhắn mới nhất (`messageId`, `seq`, `senderId`, `messageType`, `snippet`, `sentAt`, `unsent`) giúp màn hình danh sách Inbox tải 1 query không cần join `messages`. |
| `MessageDocument` | `[C]` Class | **SRP** | Document collection `messages`: lưu `conversationId`, `seq` duy nhất tăng đều, `clientMessageId` (unique chống retry gửi trùng), `senderId`, `messageType`, nội dung/liên kết media/post/story, `replyToMessageId`, `reactions`, `unsent` và `createdAt`. |
| `MessageReactionSubdocument` | `[C]` Class | **SRP** | Subdocument nhúng trong `MessageDocument` ghi nhận từng biểu tượng cảm xúc (`userId`, `emoji`, `reactedAt`) của thành viên trên tin nhắn. |
| `ConversationType` | `[E]` Enum | **SRP** | Phân loại hội thoại: `DIRECT` (chat 1-1 có `directPairKey`) hoặc `GROUP` (nhóm tối đa 50 thành viên). |
| `InboxFolder` | `[E]` Enum | **SRP** | Thư mục hộp thư của từng thành viên trong cuộc hội thoại: `PRIMARY` (hộp thư chính) hoặc `REQUESTS` (hòm tin nhắn chờ từ người lạ/người bị Restrict). |
| `MessageType` | `[E]` Enum | **SRP** | Chủng loại tin nhắn hỗ trợ chuẩn Instagram DM: `TEXT`, `MEDIA`, `SHARED_POST`, `SHARED_STORY`, `VOICE`, `SYSTEM`. |
| `ParticipantRole` | `[E]` Enum | **SRP** | Vai trò thành viên trong nhóm chat: `MEMBER` hoặc `ADMIN` (có quyền thêm/xóa thành viên, đổi tên nhóm). |

#### `chat.internal.dto` (9 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `CreateDirectConversationRequest` | `[R]` Record | **SRP** | Request mở hoặc lấy phòng 1-1 sẵn có với một `targetUserId`. |
| `CreateGroupConversationRequest` | `[R]` Record | **SRP** | Request tạo nhóm chat mới gồm `title` (tùy chọn) và tập `Set<UUID> memberIds` (tối đa 50 thành viên). |
| `SendMessageRequest` | `[R]` Record | **SRP** | Request gửi tin nhắn (dùng chung REST & WebSocket) bắt buộc có `clientMessageId` idempotency, `MessageType`, `text`, `mediaId`, `sharedPostId`, `sharedStoryId` và `replyToMessageId`. |
| `ReactMessageRequest` | `[R]` Record | **SRP** | Request thả, đổi hoặc gỡ (`emoji = null`) biểu tượng cảm xúc lên một tin nhắn. |
| `MarkReadRequest` | `[R]` Record | **SRP** | Request xác nhận người dùng đã đọc đến số thứ tự `seq` trong hội thoại. |
| `TypingIndicatorPayload` | `[R]` Record | **SRP** | Payload WebSocket nhẹ báo trạng thái đang gõ (`conversationId`, `typing: boolean`), không lưu MongoDB mà phát thẳng qua Pub/Sub. |
| `ConversationResponse` | `[R]` Record | **SRP** | Response đại diện một cuộc hội thoại trong Inbox: thông tin thành viên, `folder`, `lastMessagePreview`, `unreadCount = lastSeq - lastReadSeq`, cờ `muted` và `updatedAt`. |
| `MessageResponse` | `[R]` Record | **SRP** | Response chi tiết một tin nhắn đã hydrate (kèm `PostSharePreviewView` nếu là `SHARED_POST`, Signed URL nếu là `MEDIA`, danh sách `reactions`, che nội dung nếu `unsent = true` hoặc mất quyền xem bài gốc). |
| `UserPresenceResponse` | `[R]` Record | **SRP** | Response trạng thái hoạt động của từng người dùng (`userId`, `online`, `lastActiveAt` — trả `null` nếu 1 trong 2 phía tắt `showActivityStatus`). |

#### `chat.internal.exception` (5 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `ChatErrorCode` | `[E]` Enum | **OCP** | Thực thi `IErrorCode` khai báo toàn bộ mã lỗi module `chat` (`CHAT_CONVERSATION_NOT_FOUND`, `CHAT_MESSAGE_REQUEST_LIMIT`, `CHAT_ACCESS_DENIED`, `CHAT_GROUP_LIMIT_EXCEEDED`...). |
| `ChatDomainException` | `[A]` Abstract | **LSP + OCP** | Exception nền của module `chat` kế thừa `BaseDomainException`. |
| `ConversationNotFoundException` | `[C]` Class | **LSP** | Ném `404` khi `conversationId` hoặc `messageId` không tồn tại. |
| `MessageRequestLimitReachedException` | `[C]` Class | **LSP** | Ném `403` khi người gửi đã nhắn 1 tin `TEXT` vào phòng đang ở `REQUESTS` hoặc cố gửi ảnh/video/voice trước khi người nhận bấm Accept. |
| `ChatAccessDeniedException` | `[C]` Class | **LSP** | Ném `403` khi không phải thành viên hội thoại, thiếu quyền `ADMIN` nhóm, bị Block 2 chiều hoặc đối phương tắt `allowMessageRequests`. |

#### `chat.internal.policy` — Luật Chống Quấy Rối Khi Gửi Tin (3 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `IMessageSendPolicy` | `[I]` Interface | **OCP + Strategy** | Hợp đồng kiểm tra tính hợp lệ trước khi lưu tin nhắn (`validate(senderId, conversation, req)`). |
| `BlockChatGuardPolicy` | `[C]` Class | **OCP + SRP** | Gọi `ISocialVisibilityFacade.isBlockedEitherWay(...)` chặn gửi tin nhắn trong phòng 1-1 ngay khi tồn tại quan hệ chặn theo bất kỳ chiều nào. |
| `MessageRequestRestrictionPolicy` | `[C]` Class | **OCP + SRP** | Thực thi chuẩn Instagram DM chống quấy rối: nếu người nhận đang để cuộc hội thoại ở `InboxFolder.REQUESTS` thì chỉ cho gửi tối đa **1 tin nhắn `TEXT`**, cấm gửi `MEDIA`/`VOICE` và chặn nếu người nhận đặt `allowMessageRequests = NO_ONE`. |

#### `chat.internal.presence` — Trạng Thái Online Trên Redis (2 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `IOnlinePresenceStore` | `[I]` Interface | **DIP** | Hợp đồng ghi nhịp tim online (`heartbeat`) và đọc hàng loạt thời điểm hoạt động cuối (`getLastActiveBatch`). |
| `RedisOnlinePresenceStore` | `[C]` Class | **SRP + DIP** | Thực thi trên Redis với `chat:presence:{userId}` (TTL 60 giây — tồn tại là *"Active now"*) và `chat:last-seen:{userId}` (TTL 7 ngày — *"Active 15m ago"*), truy vấn batch qua `MGET`. |

#### `chat.internal.repository` (2 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `ConversationMongoRepository` | `[I]` Interface | **DIP** | MongoDB repository collection `conversations`: tìm/upsert theo `directPairKey`, phân trang Inbox theo `(userId, folder, updatedAt DESC)`, tăng nguyên tử `lastSeq` (`findAndModify $inc`) và cập nhật `lastReadSeq`/`lastMessagePreview`. |
| `MessageMongoRepository` | `[I]` Interface | **DIP** | MongoDB repository collection `messages`: kiểm tra trùng `(conversationId, senderId, clientMessageId)`, truy vấn lịch sử `seq < beforeSeq`, đồng bộ bù `seq > afterSeq`, cập nhật `reactions` và cờ `unsent`. |

#### `chat.internal.service` (6 file)
| File / Kiểu | Loại | SOLID / Tầng | Giải thích chi tiết trách nhiệm |
|---|---|---|---|
| `IConversationUseCase` | `[I]` Interface | **ISP + DIP** | UseCase quản lý vòng đời hội thoại: mở phòng 1-1, tạo nhóm, liệt kê Inbox `PRIMARY`/`REQUESTS`, accept/decline Message Request, mute, thêm/gỡ thành viên và rời nhóm. |
| `ConversationService` | `[C]` Class | **SRP** | Thực thi `IConversationUseCase`: dựng `directPairKey` ổn định chống race condition, tự động xếp `InboxFolder.REQUESTS` dựa trên `ISocialVisibilityFacade` & `IUserPrivacyFacade` (người lạ hoặc bị Restrict), và kiểm tra quyền `ADMIN` nhóm. |
| `IMessageUseCase` | `[I]` Interface | **ISP + DIP** | UseCase gửi tin nhắn idempotent, cuộn lịch sử, sync bù khi mất mạng, Unsend, thả emoji, đánh dấu đã đọc (`lastReadSeq`) và tính tổng số hội thoại chưa đọc. |
| `MessageService` | `[C]` Class | **SRP** | Thực thi `IMessageUseCase`: chạy chuỗi `IMessageSendPolicy`, kiểm tra trùng `clientMessageId`, gắn media qua `IMediaAssetFacade` / lấy preview qua `IPostQueryFacade`, cấp `seq` nguyên tử, lưu MongoDB, phát `IRealtimeChatBroadcaster` (ẩn `READ_RECEIPT` khi đang ở `REQUESTS`) và phát Outbox events. |
| `IPresenceUseCase` | `[I]` Interface | **ISP + DIP** | UseCase ghi nhận heartbeat WebSocket, phát typing indicator và truy vấn trạng thái online hàng loạt. |
| `PresenceService` | `[C]` Class | **SRP** | Thực thi `IPresenceUseCase`: gọi `IOnlinePresenceStore` và áp đặt tuyệt đối luật **2 chiều `showActivityStatus`** qua `IUserPrivacyFacade` (tắt hiển thị của mình thì cũng không nhìn thấy trạng thái online của người khác). |

---

## 3. Sơ Đồ Class UML (`classDiagram`) Của Module `chat`

```mermaid
classDiagram
    class IConversationUseCase {
        <<interface>>
        +getOrCreateDirectConversation(UUID actorId, UUID targetUserId) ConversationResponse
        +createGroupConversation(UUID creatorId, CreateGroupConversationRequest req) ConversationResponse
        +listInbox(UUID userId, InboxFolder folder, String cursor, int limit) CursorPageResult~ConversationResponse~
        +acceptMessageRequest(UUID userId, String conversationId) ConversationResponse
        +declineMessageRequest(UUID userId, String conversationId) void
        +leaveGroup(UUID userId, String conversationId) void
    }

    class IMessageUseCase {
        <<interface>>
        +sendMessage(UUID senderId, String conversationId, SendMessageRequest req) MessageResponse
        +listMessages(UUID userId, String conversationId, Long beforeSeq, int limit) List~MessageResponse~
        +syncMissedMessages(UUID userId, String conversationId, long afterSeq, int limit) List~MessageResponse~
        +unsendMessage(UUID senderId, String conversationId, String messageId) void
        +reactToMessage(UUID userId, String conversationId, String messageId, String emoji) void
        +markReadUpTo(UUID userId, String conversationId, long seq) void
    }

    class IMessageSendPolicy {
        <<interface>>
        +validate(UUID senderId, ConversationDocument conversation, SendMessageRequest req) void
    }

    class IRealtimeChatBroadcaster {
        <<interface>>
        +broadcastToUsers(Set~UUID~ recipientIds, ChatRealtimeEnvelope envelope) void
    }

    class IOnlinePresenceStore {
        <<interface>>
        +heartbeat(UUID userId, Instant now) void
        +getLastActiveBatch(Set~UUID~ userIds) Map
    }

    class MessageService {
        -ConversationMongoRepository conversationRepo
        -MessageMongoRepository messageRepo
        -List~IMessageSendPolicy~ sendPolicies
        -IMediaAssetFacade mediaFacade
        -IPostQueryFacade postQueryFacade
        -IRealtimeChatBroadcaster broadcaster
        -IDomainEventPublisher eventPublisher
    }

    class ConversationRestController
    class MessageRestController
    class ChatWebSocketController
    class ChatSecurityRouteProvider
    class ISecurityRouteProvider {
        <<interface>>
    }
    class WebSocketJwtChannelInterceptor
    class StompUserSessionDispatcher
    class CreateDirectConversationRequest {
        <<record>>
    }
    class ReactMessageRequest {
        <<record>>
    }
    class MarkReadRequest {
        <<record>>
    }
    class TypingIndicatorPayload {
        <<record>>
    }
    class UserPresenceResponse {
        <<record>>
    }
    class ConversationService
    class PresenceService
    class BlockChatGuardPolicy
    class MessageRequestRestrictionPolicy
    class RedisPubSubChatBroadcaster
    class RedisOnlinePresenceStore
    class IMediaAssetFacade {
        <<interface>>
    }
    class IPostQueryFacade {
        <<interface>>
    }
    class IUserPrivacyFacade {
        <<interface>>
    }

    ConversationRestController --> IConversationUseCase : injects
    ConversationRestController ..> CreateDirectConversationRequest : receives
    MessageRestController --> IMessageUseCase : injects
    MessageRestController --> IPresenceUseCase : injects
    MessageRestController ..> ReactMessageRequest : receives
    MessageRestController ..> MarkReadRequest : receives
    MessageRestController ..> UserPresenceResponse : returns
    ChatWebSocketController --> IMessageUseCase : injects
    ChatWebSocketController --> IPresenceUseCase : injects
    ChatWebSocketController ..> TypingIndicatorPayload : receives
    ChatSecurityRouteProvider ..|> ISecurityRouteProvider : implements (common)
    WebSocketJwtChannelInterceptor ..> ChatWebSocketController : authenticates STOMP
    ConversationService ..|> IConversationUseCase : implements
    MessageService ..|> IMessageUseCase : implements
    PresenceService ..|> IPresenceUseCase : implements
    BlockChatGuardPolicy ..|> IMessageSendPolicy : implements
    MessageRequestRestrictionPolicy ..|> IMessageSendPolicy : implements
    RedisPubSubChatBroadcaster ..|> IRealtimeChatBroadcaster : implements
    RedisPubSubChatBroadcaster --> StompUserSessionDispatcher : dispatches via Redis PubSub
    RedisOnlinePresenceStore ..|> IOnlinePresenceStore : implements
    MessageService o-- IMessageSendPolicy : injects List
    MessageService --> IRealtimeChatBroadcaster : injects
    MessageService ..> IMediaAssetFacade : imports (media.api)
    MessageService ..> IPostQueryFacade : imports (post.api)
    PresenceService --> IOnlinePresenceStore : injects
    PresenceService ..> IUserPrivacyFacade : imports (user.api)
```

### 3.2. Sơ đồ MongoDB Documents, Events & Exceptions Của Module `chat`

```mermaid
classDiagram
    class ConversationDocument
    class ParticipantSubdocument
    class LastMessagePreviewSubdocument
    class ConversationType {
        <<enumeration>>
        DIRECT
        GROUP
    }
    class ParticipantRole {
        <<enumeration>>
        MEMBER
        ADMIN
    }
    class MessageDocument
    class MessageReactionSubdocument
    class MessageType {
        <<enumeration>>
        TEXT
        MEDIA
        SHARED_POST
        SHARED_STORY
        VOICE
        SYSTEM
    }

    class BaseDomainEvent {
        <<abstract>>
    }
    class BaseChatEvent {
        <<abstract>>
    }
    class DirectMessageSentEvent
    class MessageRequestReceivedEvent
    class MessageReactedEvent

    class BaseDomainException {
        <<abstract>>
    }
    class IErrorCode {
        <<interface>>
    }
    class ChatErrorCode {
        <<enumeration>>
    }
    class ChatDomainException {
        <<abstract>>
    }
    class ConversationNotFoundException
    class MessageRequestLimitReachedException
    class ChatAccessDeniedException

    ConversationDocument --> ConversationType : uses
    ConversationDocument "1" *-- "2..50" ParticipantSubdocument : embeds
    ParticipantSubdocument --> ParticipantRole : uses
    ConversationDocument "1" *-- "0..1" LastMessagePreviewSubdocument : embeds
    MessageDocument --> MessageType : uses
    MessageDocument "1" *-- "0..*" MessageReactionSubdocument : embeds
    MessageDocument --> ConversationDocument : belongs to
    BaseChatEvent --|> BaseDomainEvent : extends (common)
    DirectMessageSentEvent --|> BaseChatEvent : extends
    MessageRequestReceivedEvent --|> BaseChatEvent : extends
    MessageReactedEvent --|> BaseChatEvent : extends
    ChatDomainException --|> BaseDomainException : extends (common)
    ConversationNotFoundException --|> ChatDomainException : extends
    MessageRequestLimitReachedException --|> ChatDomainException : extends
    ChatAccessDeniedException --|> ChatDomainException : extends
    ChatErrorCode ..|> IErrorCode : implements (common)
    ChatDomainException --> ChatErrorCode : uses
```

### 3.3. Sơ đồ Repositories, Broker Envelope, DTOs & Inbox Enums Của Module `chat`

```mermaid
classDiagram
    class ConversationMongoRepository {
        <<interface>>
    }
    class MessageMongoRepository {
        <<interface>>
    }
    class ChatRealtimeEnvelope {
        <<record>>
    }
    class InboxFolder {
        <<enumeration>>
        PRIMARY
        REQUESTS
    }
    class CreateGroupConversationRequest {
        <<record>>
    }
    class SendMessageRequest {
        <<record>>
    }
    class ConversationResponse {
        <<record>>
    }
    class MessageResponse {
        <<record>>
    }

    ConversationMongoRepository ..> ConversationDocument : persists
    MessageMongoRepository ..> MessageDocument : persists
    ConversationService --> ConversationMongoRepository : injects
    MessageService --> ConversationMongoRepository : injects
    MessageService --> MessageMongoRepository : injects
    IRealtimeChatBroadcaster ..> ChatRealtimeEnvelope : publishes
    ParticipantSubdocument --> InboxFolder : uses
    ConversationRestController ..> CreateGroupConversationRequest : receives
    ConversationRestController ..> ConversationResponse : returns
    MessageRestController ..> SendMessageRequest : receives
    MessageRestController ..> MessageResponse : returns
```

---

## 4. Kiến Trúc Dữ Liệu MongoDB & Redis Của Module `chat`

### 4.1. MongoDB Collection `conversations`
- Fields:
  - `_id`: `UUID string`
  - `type`: `DIRECT | GROUP`
  - `directPairKey`: `min(u1, u2) + ":" + max(u1, u2)` (chỉ cho `DIRECT`, **Partial Unique Index** chống tạo 2 phòng 1-1 khi A và B cùng nhắn đồng thời!)
  - `title`, `avatarUrl` (cho `GROUP`)
  - `lastSeq`: `long` (tăng nguyên tử bằng MongoDB `findAndModify $inc: { lastSeq: 1 }`)
  - `participants`: mảng nhúng `{ userId, role, folder: PRIMARY|REQUESTS, lastReadSeq, muted, hiddenBeforeSeq, joinedAt, leftAt }`
  - `lastMessagePreview`: `{ messageId, seq, senderId, messageType, snippet, sentAt, unsent }`
  - `updatedAt`: `Instant`
- Indexes: `{ "participants.userId": 1, "participants.folder": 1, updatedAt: -1 }` và Unique `{ directPairKey: 1 }` (`partialFilterExpression: { type: "DIRECT" }`).

### 4.2. MongoDB Collection `messages`
- Fields:
  - `_id`: `UUID string`
  - `conversationId`: `UUID string`
  - `seq`: `long` (số thứ tự duy nhất tăng đều trong phòng → đảm bảo thứ tự tuyệt đối & hỗ trợ sync bù `seq > lastSyncedSeq`!)
  - `clientMessageId`: `UUID string` do client sinh (**Unique Index** `{ conversationId: 1, senderId: 1, clientMessageId: 1 }` chống gửi trùng khi mạng mobile retry!)
  - `senderId`: `UUID string`
  - `messageType`: `TEXT | MEDIA | SHARED_POST | SHARED_STORY | VOICE | SYSTEM`
  - `text`, `mediaId`, `sharedPostId`, `sharedStoryId`, `replyToMessageId`
  - `reactions`: mảng `{ userId, emoji, reactedAt }`
  - `unsent`: `boolean`, `unsentAt`
  - `createdAt`: `Instant`
- Indexes: Unique `{ conversationId: 1, seq: -1 }` và Unique `{ conversationId: 1, senderId: 1, clientMessageId: 1 }`.

### 4.3. Redis Keys Của Module `chat`
- `chat:ws-fanout` (Redis Pub/Sub Channel): định tuyến sự kiện `NEW_MESSAGE`, `MESSAGE_UNSENT`, `MESSAGE_REACTED`, `READ_RECEIPT`, `TYPING` tới toàn bộ server node.
- `chat:presence:{userId}` (`STRING` = `epochMillis`, TTL 60 giây): cập nhật mỗi 30 giây qua WebSocket heartbeat; nếu tồn tại key → *"Active now"*.
- `chat:last-seen:{userId}` (`STRING` = `epochMillis`, TTL 7 ngày): hiển thị *"Active 15m ago"* khi offline.

---

## 5. Đặc Tả 15 REST API & 4 Kênh WebSocket STOMP Của Module `chat`

### 5.1. REST APIs (`/api/v1/chat`)

| # | Method & Path | Nghiệp vụ chính |
|---|---|---|
| 1 | `POST /api/v1/chat/conversations/direct` | Lấy hoặc tạo nguyên tử phòng 1-1 (`directPairKey`); tự xếp `folder = REQUESTS` nếu chưa follow hoặc bị Restrict. |
| 2 | `POST /api/v1/chat/conversations/group` | Tạo nhóm chat (tối đa 50 thành viên, lọc người bị Block). |
| 3 | `GET /api/v1/chat/conversations?folder=PRIMARY\|REQUESTS&cursor=&limit=20` | Danh sách hội thoại kèm `unreadCount = lastSeq - participant.lastReadSeq`. |
| 4 | `POST /api/v1/chat/conversations/{id}/accept-request` | Chấp nhận Message Request → chuyển sang `PRIMARY` & mở khóa gửi media + Seen. |
| 5 | `DELETE /api/v1/chat/conversations/{id}/decline-request` | Từ chối & ẩn Message Request. |
| 6 | `PATCH /api/v1/chat/conversations/{id}/mute` & `.../leave` | Tắt thông báo phòng / rời nhóm chat. |
| 7 | `POST /api/v1/chat/conversations/{id}/messages` | Gửi tin nhắn qua HTTP (cùng logic với WS, bắt buộc `clientMessageId`, hỗ trợ chia sẻ Post/Story/Media). |
| 8 | `GET /api/v1/chat/conversations/{id}/messages?beforeSeq=&limit=30` | Tải lịch sử tin nhắn cuộn ngược lên trên (ẩn nội dung `SHARED_POST` nếu viewer không còn quyền xem bài gốc!). |
| 9 | `GET /api/v1/chat/conversations/{id}/messages/sync?afterSeq=&limit=100` | Kéo bù các tin nhắn bị lỡ sau khi rớt mạng/mở lại app. |
| 10 | `DELETE /api/v1/chat/conversations/{id}/messages/{msgId}` | Thu hồi tin nhắn (Unsend): đánh dấu `unsent=true`, xóa text/media, cập nhật `lastMessagePreview` nếu là tin mới nhất và phát WS realtime. |
| 11 | `PUT /api/v1/chat/conversations/{id}/messages/{msgId}/reactions` | Thả / đổi / gỡ biểu tượng cảm xúc emoji trên tin nhắn. |
| 12 | `POST /api/v1/chat/conversations/{id}/read` | Cập nhật `lastReadSeq = seq` (ẩn phát `READ_RECEIPT` nếu phòng vẫn đang ở `REQUESTS`!). |
| 13 | `GET /api/v1/chat/unread-count` | Tổng số hội thoại có tin chưa đọc hiển thị trên icon DM góc trên phải. |
| 14 | `POST /api/v1/chat/presence/batch` | Hỏi trạng thái online/last-active của tập user (tôn trọng luật 2 chiều `show_activity_status`). |
| 15 | `POST /api/v1/chat/conversations/{id}/members` & `DELETE .../members/{uid}` | Thêm / xóa thành viên nhóm (chỉ `ADMIN` nhóm). |

### 5.2. Kênh WebSocket STOMP (`/ws` — Xác thực JWT khi `CONNECT`)
- Client gửi lên: `/app/chat.send`, `/app/chat.typing`, `/app/chat.read`, `/app/presence.heartbeat`.
- Server đẩy về từng user: `/user/queue/chat.events` (envelope phân loại `NEW_MESSAGE`, `MESSAGE_UNSENT`, `MESSAGE_REACTED`, `READ_RECEIPT`, `TYPING`).

---

## 6. Sơ Đồ Tuần Tự (`sequenceDiagram`) Gửi Tin Nhắn Đa Node & Chống Trùng Lặp

```mermaid
sequenceDiagram
    participant UserA as User A (Node 1)
    participant Svc as MessageService (Node 1)
    participant Policy as IMessageSendPolicy
    participant Mongo as MongoDB (conversations & messages)
    participant Redis as Redis Pub/Sub (chat:ws-fanout)
    participant Node2 as StompDispatcher (Node 2)
    participant UserB as User B (Node 2)

    UserA->>Svc: SEND /app/chat.send (conversationId, clientMessageId, text)
    Svc->>Mongo: Tìm conversation & kiểm tra thành viên
    Svc->>Policy: Kiểm tra Block 2 chiều & luật Message Request (max 1 text)
    Svc->>Mongo: Kiểm tra trùng clientMessageId (nếu retry -> trả luôn bản ghi cũ!)
    Svc->>Mongo: Atomic $inc lastSeq trên conversation -> nhận seq = 42
    Svc->>Mongo: INSERT message (seq=42) & cập nhật lastMessagePreview
    Svc->>Redis: PUBLISH chat:ws-fanout (recipients=[A, B], NEW_MESSAGE seq=42)
    Redis-->>Node2: Deliver event tới Node 2 đang giữ socket của User B
    Node2-->>UserB: PUSH /user/queue/chat.events (NEW_MESSAGE seq=42)
```
