# 00b. Phân Tích Các Bài Toán Thực Tế Của Toàn Dự Án & Từng Module (Chuẩn Instagram)

> [!IMPORTANT]
> Tài liệu này tổng hợp **những bài toán kỹ thuật & nghiệp vụ thực sự gây lỗi, sập hệ thống hoặc rò rỉ bảo mật trong một hệ thống Instagram thực tế** — chia làm **2 tầng**: (1) Bài toán xuyên suốt toàn dự án và (2) Bài toán đặc thù của từng module từ `01` đến `11`. Đây là căn cứ để mọi thiết kế từ `01` đến `11` giải quyết đúng vấn đề thật, không viết CRUD máy móc.

---

## Phần A. 8 Bài Toán Lớn Xuyên Suốt Toàn Dự Án (System-Wide Challenges)

```mermaid
flowchart TD
    P1["1. Read/Write Asymmetry (100:1 - 1000:1)"] --> S1["Polyglot DB + Redis Cache + Cursor Pagination + CDN"]
    P2["2. Celebrity / Hot Key (10M followers)"] --> S2["Hybrid Fan-out + Write-Behind Counters + Cache Stampede Guard"]
    P3["3. Dual-Write DB vs Kafka vs Redis"] --> S3["Transactional Outbox + Idempotent Consumers"]
    P4["4. Privacy & Block Leakage Matrix"] --> S4["Centralized Visibility Check + Post-Filtering on Cached Feeds"]
    P5["5. Mobile Retry & Race Conditions"] --> S5["Idempotency-Key + Unique DB Constraints + Atomic SQL / Lua"]
    P6["6. Abuse, Spam & Bot Pumping"] --> S6["Sliding-Window Rate Limit + Account Cooldowns + Anti-Enumeration"]
    P7["7. Massive Cascade Deletes & Lifecycle"] --> S7["Soft-Delete + 30-Day Grace Period + Async Batch Cleanup"]
    P8["8. Observability & Boundary Erosion"] --> S8["Correlation TraceId + ArchUnit Modular Monolith Tests"]
```

| # | Bài toán thực tế | Nếu làm theo kiểu CRUD thông thường sẽ hỏng ở đâu? | Hướng giải quyết chuẩn thực tế |
|---|---|---|---|
| **1** | **Mất cân bằng Đọc/Ghi cực đoan (Read-Heavy 100:1 → 1000:1)** | `SELECT COUNT(*)` cho followers/likes hoặc `OFFSET 10000` khi lướt Feed/Comment sẽ kéo CPU PostgreSQL lên 100% và gây lặp/mất bài khi có bài mới đăng. | Tách lưu trữ đúng sở trường (**PostgreSQL** cho ACID/quan hệ, **MongoDB** cho ghi lớn như Chat/Comment/Notification, **Redis** cho Feed/Session/Cache), dùng **Denormalized Counters** và **Cursor Pagination** theo `(created_at, id)`. |
| **2** | **Bài toán Người nổi tiếng (Celebrity / Hot Key)** | 1 KOL có 5 triệu follower đăng bài → push 5 triệu bản ghi làm nghẽn Kafka/Redis; 50.000 người bấm Like cùng lúc khóa cứng 1 dòng `posts` (Row Lock Contention); hết hạn cache profile gây **Thundering Herd** đập thẳng vào DB. | **Hybrid Fan-out** (Push cho user thường, Pull-merge cho Celebrity); **Buffer Counter trên Redis** rồi flush lô về DB cho bài/user nóng; chống Cache Stampede bằng TTL jitter / single-flight lock. |
| **3** | **Lệch dữ liệu khi ghi đa hạ tầng (Dual-Write Problem)** | Lưu Postgres xong mới gọi `kafkaTemplate.send()` → app crash giữa chừng → DB có bài viết nhưng Feed & Notification không bao giờ biết; hoặc DB rollback nhưng Kafka đã bắn event rồi! | **Transactional Outbox Pattern**: ghi bản ghi vào bảng `outbox_events` trong **cùng 1 DB Transaction** với nghiệp vụ, sau đó worker `OutboxRelayScheduler` đẩy lên Kafka + mọi Consumer xử lý **Idempotent** (không sao nếu nhận trùng). |
| **4** | **Ma trận Quyền riêng tư & Chặn (Privacy & Visibility Leakage)** | Quên kiểm tra `is_private`, `block 2 chiều`, `restrict`, `close_friends`, hoặc `deactivated` ở 1 trong các điểm vào (Profile, Search, Hashtag, Explore, Tag, Mention, Share Post vào Chat, Feed cache cũ) → **rò rỉ nội dung riêng tư nghiêm trọng**. | Mọi truy vấn đọc nội dung phải đi qua cổng kiểm tra quan hệ (`ISocialGraphFacade` + `IUserPrivacyFacade`) và **lọc hậu kỳ (post-filter)** sau khi lấy ID từ Redis Feed/Search cache. |
| **5** | **Đụng độ đồng thời & Mạng di động gửi lặp (Concurrency & Idempotency)** | User ở mạng 4G yếu bấm đăng bài/like/follow/gửi tin 2 lần → sinh 2 bài trùng, `likes_count` cộng 2 lần, hoặc `follow` song song gây âm counter khi unfollow. | Bắt buộc **Unique Constraint ở DB** (`(post_id, user_id)`, `(follower_id, following_id)`), **Idempotency-Key / `clientMessageId`** ở API tạo tài nguyên, và cập nhật counter nguyên tử (`GREATEST(0, count + :delta)`). |
| **6** | **Tấn công lạm dụng, Spam & Đốt chi phí (Abuse & Security)** | Bot spam gọi API gửi SMS OTP gây cháy ngân sách, brute-force mật khẩu, dò email/SĐT tồn tại, spam follow/comment hàng loạt, hoặc up file giả mạo `.jpg` chứa mã độc. | **Rate Limit Sliding Window** theo cả IP + UserId + Target; thông báo lỗi đồng nhất chống dò tài khoản; kiểm tra magic bytes file upload; tách quyền hạn rõ ràng. |
| **7** | **Xóa dữ liệu dây chuyền khối lượng lớn (Cascade Delete & Lifecycle)** | User có 10.000 bài viết và 2 triệu bình luận bấm xóa tài khoản → `DELETE CASCADE` đồng bộ khóa bảng nhiều phút và timeout HTTP. | **Soft-Delete + Grace Period 30 ngày** (`PENDING_DELETION`), ẩn lập tức khỏi bề mặt đọc, rồi chạy job nền xóa từng lô (chunk delete) kết hợp dọn file trên S3. |
| **8** | **Khó truy vết lỗi bất đồng bộ & Vỡ kiến trúc theo thời gian** | Lỗi xảy ra ở Kafka Consumer hoặc WebSocket không biết bắt nguồn từ HTTP request nào; developer mới vô tình import chéo `*.internal.*` biến Modular Monolith thành "Big Ball of Mud". | Lan truyền **`correlationId / traceId`** từ HTTP Header → Outbox → Kafka Header → Consumer/WS Log; viết **ArchUnit Test** chạy tự động mỗi lần build để chặn cứng import chéo `*.internal.*`. |

---

## Phần B. Bài Toán Thực Tế Của Từng Module (Từ `01` Đến `11`)

### Module `01. common` — Shared Kernel
1. **Đẩy Outbox trùng lặp & phình bảng `outbox_events`**: Khi chạy 2+ instance backend cùng poll bảng `outbox_events`, nếu chỉ `SELECT ... WHERE status = 'PENDING'` thì 2 máy bắn cùng 1 event lên Kafka. Phải dùng `SELECT ... FOR UPDATE SKIP LOCKED` và job dọn/partition dữ liệu `PUBLISHED` cũ kẻo bảng phình hàng chục triệu dòng.
2. **Race Condition trong Rate Limiter**: Nếu viết rời `INCR key` rồi mới `EXPIRE key`, server crash giữa 2 lệnh sẽ làm key sống vĩnh viễn (khóa vĩnh viễn user!). Fixed Window còn bị lỗ hổng burst gấp đôi ở giây thứ 59 và giây thứ 01 → phải dùng **Lua Script Sliding Window** nguyên tử trên Redis.
3. **Lệch đồng hồ & Khó kiểm thử logic thời gian**: Gọi trực tiếp `Instant.now()` trong domain khiến việc test cooldown 14 ngày, Story 24h, Grace Period 30 ngày trở nên mong manh → chuẩn hóa qua `IClockProvider`.

### Module `02. security` — JWT, Revocation & RBAC
1. **Khoảng mù thu hồi của Stateless JWT (15 phút sống sót)**: Khi user bị lộ token, đổi mật khẩu, hoặc đá thiết bị khác từ xa, Access Token cũ vẫn hợp lệ đến hết `exp` → giải quyết bằng **Revocation 3 tầng trên Redis** (`jti`, `sessionId`, `userRevokedBefore`) đọc gộp bằng **1 lệnh `MGET`** mỗi request.
2. **JWT phình to & Quyền bị lỗi thời (Stale Permissions)**: Nhồi toàn bộ danh sách permissions vào JWT làm tăng băng thông mọi HTTP request và không cập nhật ngay khi Admin thu hồi quyền → JWT chỉ giữ `roles` tối giản, quyền chi tiết tra từ Redis cache `sec:role-perms:{roleCode}`.
3. **Giả mạo IP nguồn (`X-Forwarded-For` Spoofing)**: Attacker tự chèn `X-Forwarded-For: 1.2.3.4` để qua mặt Rate Limit theo IP → chỉ tin cậy header forward từ dải Reverse Proxy đã khai báo.
4. **Xoay khóa ký JWT không đá toàn bộ người dùng (Key Rotation)**: Đổi secret key đột ngột khiến 100% user đang online nhận lỗi `401` cùng lúc → cần gắn header `kid` (Key ID) để xác minh song song khóa cũ và khóa mới trong cửa sổ 15 phút.

### Module `03. user` — Identity, RBAC, Profile, Bio Links & Settings
1. **Chiếm đoạt `username` cũ ngay lập tức (Username Hijacking / Squatting)**: User A đổi `@huy` sang `@huy_dev`, bot cướp ngay `@huy` trong tích tắc để giả mạo lừa bạn bè A → bảng `username_history` giữ chỗ `old_username` **14 ngày** chỉ cho chính chủ A lấy lại, sau 14 ngày mới nhả ra công cộng.
2. **Trùng lặp hoa/thường & Tên dành riêng**: `@Admin`, `@Support`, `@Explore`, `@Reels`, `@Huy` vs `@huy`, hay dấu chấm đầu/cuối `a..b` gây xung đột URL frontend `/explore` vs `/{username}` → cần `UNIQUE (lower(username))` + danh sách reserved words trong `InstagramUsernamePolicyValidator`.
3. **Xung đột giữa Loại tài khoản & Chế độ Riêng tư**: Trên Instagram, tài khoản `CREATOR` / `BUSINESS` **bắt buộc công khai** (`is_private = false`). Khi user chuyển từ Private → Public, hàng trăm yêu cầu theo dõi (`follow_requests`) đang treo phải được tự động xử lý qua `UserPrivacyChangedEvent`.
4. **Sai lệch Counter (Counter Drift) & Khóa dòng trên `user_profiles`**: Tăng/giảm `followers_count` trực tiếp khi có hàng nghìn follow/unfollow đồng thời dễ bị lệch hoặc lock → dùng cập nhật nguyên tử + job đối soát định kỳ (reconciliation).
5. **Chính chủ sửa Profile phải thấy ngay (Read-Your-Own-Writes)**: Profile được cache mạnh trên Redis (`user:summary:{id}`), nếu không xóa/cập nhật cache đúng thời điểm sau commit transaction (tránh xóa cache trước khi DB commit khiến thread khác đọc lại dữ liệu cũ nạp vào cache!), user sửa bio xong F5 lại thấy bio cũ!
6. **Chống XSS / Phishing trong 5 Bio Links**: User chèn link `javascript:...` hoặc link độc hại → chỉ cho phép giao thức `http://` / `https://`, chuẩn hóa URL và giới hạn chặt tối đa 5 links (`0..4`).

### Module `04. auth` — Signup OTP, Login, 2FA, OAuth2 & Sessions
1. **Đánh cắp Refresh Token (Replay Attack)**: Nếu kẻ xấu trộm được Refresh Token và dùng trước/sau nạn nhân, hệ thống không xoay vòng sẽ để cả hai cùng dùng song song suốt 7–30 ngày → bắt buộc **Refresh Token Rotation + Token Family Reuse Detection** (`previous_token_hash`): phát hiện dùng lại token đã xoay lập tức hủy toàn bộ họ phiên và cảnh báo bảo mật.
2. **Đụng độ Refresh đồng thời trên Mobile/Web (Concurrent Refresh Race)**: 1 màn hình mở lên gọi song song 4 API đúng lúc Access Token vừa hết hạn → cả 4 request tự động gọi `/auth/refresh` bằng **cùng 1 Refresh Token cũ**! Nếu kiểm tra reuse quá cứng nhắc mà không có cửa sổ ân hạn cực ngắn (ví dụ 5–10 giây cùng `sessionId`/`IP`) hoặc hàng đợi phía client, user thật sẽ bị đánh dấu bị hack và tự bị đá ra khỏi app!
3. **Tấn công đốt tiền SMS (OTP Pumping) & Brute-Force mã 6 số**: Bot gọi liên tục `send-otp` tới đầu số quốc tế đắt đỏ hoặc thử 1.000.000 tổ hợp 6 số → bắt buộc cooldown 60s, giới hạn lượt gửi/ngày theo cả SĐT + IP, tối đa **5 lần nhập sai** là hủy OTP ngay.
4. **Dò tài khoản tồn tại (Account Enumeration)**: Trả lời `"Email chưa đăng ký"` khác với `"Sai mật khẩu"` giúp hacker quét danh sách email/SĐT của người dùng → Login & Forgot Password phải trả thông điệp đồng nhất và chạy dummy hash verify khi user không tồn tại để chống đo thời gian phản hồi (Timing Attack).
5. **Chiếm đoạt tài khoản qua OAuth2 (Pre-Hijacking)**: Kẻ xấu đăng ký tài khoản chưa xác thực email bằng email của nạn nhân, sau đó nạn nhân bấm *"Login with Google"* → nếu tự động gộp vào tài khoản chưa verify sẽ để lộ mật khẩu/phiên cho kẻ xấu; phải kiểm tra `email_verified = true` và xử lý tách/xác nhận rõ ràng.
6. **Mất thiết bị 2FA bị khóa vĩnh viễn**: User bật TOTP rồi làm mất điện thoại sẽ không thể đăng nhập nếu thiếu cơ chế **8 Backup Codes dùng 1 lần** (lưu dưới dạng SHA-256 hash).

### Module `05. social` — Follow, Request, Block, Restrict, Mute & Close Friends
1. **Race Condition khi đổi trạng thái Private ↔ Public**: User A bấm Follow user B đúng lúc B vừa chuyển từ Public sang Private (hoặc ngược lại) → phải kiểm tra quyền nhất quán trong transaction / xử lý idempotent. Khi B tắt Private, có thể có tới hàng chục nghìn `follow_requests` đang chờ — không được duyệt đồng bộ trong 1 HTTP request mà phải xử lý bất đồng bộ theo batch!
2. **Chặn 2 chiều tuyệt đối (Bidirectional Block)**: Khi A block B, mọi chiều quan hệ phải bị cắt ngay lập tức: xóa A follow B, xóa B follow A, xóa `follow_requests` cả 2 chiều, gỡ B khỏi `close_friends` của A, cập nhật lại `followers_count` / `following_count` của cả 2 người, và ẩn 2 chiều trên toàn bộ hệ thống.
3. **Nghiệp vụ Restrict (Hạn chế — Shadowban cục bộ của Instagram)**: Khác hẳn Block! Người bị Restrict vẫn thấy bài viết và bình luận được, nhưng bình luận của họ chỉ hiển thị với chính họ và chủ bài viết (trừ khi chủ bài bấm duyệt), tin nhắn đẩy sang Message Request không báo "Seen" → đòi hỏi module `post` và `chat` phải hỏi được trạng thái `isRestricted`.
4. **Chống Bot Follow hàng loạt & Giới hạn đồ thị**: Bot follow/unfollow điên cuồng để spam thông báo → rate limit theo giờ/ngày + giới hạn tối đa `7.500 following` giống Instagram thật.
5. **Tính "Bạn chung" (Mutual Followers) tốc độ cao**: Hiển thị *"Followed by nam_dev, linh_tran and 8 others"* trên profile người có 500.000 followers không thể load toàn bộ 500.000 ID lên RAM → cần index hợp lý `(follower_id, following_id)` và truy vấn giao lấy giới hạn `LIMIT 3` + đếm xấp xỉ/cache.

### Module `06. media` — Upload, Storage & Transcoding
1. **Nghẽn cổ chai băng thông Backend (Upload Bottleneck)**: Upload ảnh/video trực tiếp qua Spring Boot làm đầy heap & nghẽn Tomcat thread pool → **bắt buộc dùng Presigned URL** để client upload thẳng lên S3/MinIO, backend chỉ cấp quyền và nhận webhook/confirm.
2. **File mồ côi tốn dung lượng (Orphaned Objects)**: User upload 10 ảnh lên S3 rồi đóng app không đăng bài → cần vòng đời `INITIATED → UPLOADED → PROCESSING → READY → ATTACHED` + cronjob dọn file chưa `ATTACHED` quá 24 giờ trên cả DB và S3.
3. **Ảnh quá nặng, Video không phát mượt & Lộ tọa độ GPS (EXIF Privacy Leak)**: Ảnh chụp điện thoại chứa siêu dữ liệu EXIF (tọa độ GPS nhà riêng, dòng máy) và nặng 8–15MB → pipeline xử lý nền phải **xóa sạch EXIF**, nén ra nhiều kích thước (`thumbnail 320px`, `feed 1080px`, WebP/AVIF) và transcode video Reels sang MP4/HLS chuẩn phát ngay (faststart moov atom).
4. **File độc hại giả mạo đuôi & Kiểm duyệt**: Không tin `Content-Type` hay đuôi `.jpg` từ client → kiểm tra **Magic Bytes** thực tế, giới hạn dung lượng chặt trong Presigned Policy (`content-length-range`), và chặn đường dẫn đoán trước đối với media của tài khoản Private / tin nhắn DM (dùng Signed CDN URL).

### Module `07. post` — Posts, Carousels, Reels, Likes, Comments, Saves & Hashtags
1. **Trạng thái dở dang khi đăng Carousel / Reel**: Bài viết gắn 5 media nhưng 1 video đang transcode hoặc bị lỗi → phải kiểm tra tất cả `media_ids` thuộc quyền sở hữu của tác giả (chống **IDOR** lấy media của người khác gắn vào bài mình!) và ở trạng thái `READY` trước khi `PUBLISHED`.
2. **Bão ghi Like trên bài Viral (Hot Post Contention)**: 1 bài đăng nhận 20.000 like/phút → `UPDATE posts SET likes_count = likes_count + 1` gây khóa dòng liên tục trên Postgres → phải đảm bảo `post_likes` có PK `(post_id, user_id)` chống like đúp và hỗ trợ gom đếm (Redis counter write-behind cho bài nóng ở V2).
3. **Bình luận lồng nhau, Đếm Reply & Lọc Restrict/Block**: Instagram giới hạn bình luận **2 cấp** (Comment gốc → Reply cấp 1), có **Pin tối đa 3 bình luận**, ẩn bình luận của user bị Block/Restrict, và tránh mất đồng bộ `replies_count` khi xóa comment gốc (soft-delete hoặc xóa nhánh con).
4. **Đồng bộ `#Hashtag` & `@Mention` khi chỉnh sửa Caption**: User sửa bài viết: xóa `#oldtag`, giữ `#keeptag`, thêm `#newtag` và thêm `@linh` → chỉ trừ counter của `#oldtag`, cộng `#newtag`, và chỉ bắn thông báo cho `@linh` (không spam lại người đã được tag trước đó!).
5. **Đăng bài Đồng tác giả (Collaborators) & Tag ảnh**: Không ai được phép ép bài viết của mình hiện lên profile người nổi tiếng nếu người đó chưa bấm **Accept Collab**; tương tự phải tôn trọng `allow_tags_from` & `allow_mentions_from` của `user_settings`.
6. **Save Collection & Quyền riêng tư bài đã lưu**: User A lưu bài của B vào bộ sưu tập, sau đó B xóa bài hoặc chuyển sang Private và gỡ follower A → khi A mở bộ sưu tập đã lưu, bài của B **phải tự biến mất/ẩn đi**, không được rò rỉ!

### Module `08. story` — 24h Ephemeral Stories, Views & Highlights
1. **Hết hạn chính xác 24h nhưng vẫn sống trong Highlights**: Story tự ẩn khỏi thanh Story sau `expires_at = created_at + 24h`, nhưng nếu nằm trong **Story Highlights** thì vẫn xem được trên Profile — nhưng **vẫn phải giữ đúng luật phân quyền** (nếu là Story Close Friends mà chủ tài khoản đã gỡ người xem khỏi Close Friends thì Highlight cũng không được lộ!).
2. **Hiển thị thanh Story Ring siêu tốc (Unseen vs Seen Ring)**: Mỗi lần mở app, client cần biết trong 500 người mình follow, ai đang có Story trong 24h qua và mình đã xem hết chưa (vòng hồng/cam chưa xem, vòng xanh lá Close Friends, vòng xám đã xem) → không thể `JOIN` 500 người với bảng `story_views` hàng trăm triệu dòng; cần Redis `ZSET` lưu danh sách Story đang hoạt động + key trạng thái xem theo user.
3. **Bão ghi lượt xem (Story View Write Storm)**: 1 triệu người xem Story trong 1 giờ → phải chống trùng lặp `(story_id, viewer_id)` để không đếm 1 người xem 10 lần thành 10 lượt xem, đồng thời gom ghi theo batch xuống MongoDB.
4. **Sắp xếp danh sách người xem Story**: Chủ Story mở danh sách người xem phải thấy những người đã bấm tim (Story Like) và bạn thân tương tác cao lên đầu, phân trang mượt theo cursor.

### Module `09. feed` — Home Feed, Reels Feed & Explore
1. **Fan-out Storm vs Slow Pull (Bài toán Hybrid Fan-out kinh điển)**:
   - User thường (< ngưỡng, vd 10.000 followers): **Fan-out on Write (Push)** đẩy `(postId, score)` vào Redis `ZSET` `feed:home:{followerId}` (giới hạn tối đa 500–1000 bài gần nhất để tiết kiệm RAM).
   - Celebrity (≥ 10.000 followers): **Không Push** để tránh nghẽn hệ thống! Khi đọc Feed, lấy bài mới nhất của các Celebrity mà user đang follow rồi **Merge & Sort** trên RAM với timeline Redis.
2. **Lọc bài "Ma" trong Feed Cache (Post-Filtering Stale Entries)**: Sau khi `postId` đã nằm trong Redis timeline của follower, tác giả có thể xóa bài, Archive bài, Block follower, hoặc follower Mute tác giả → khi hydrate chi tiết bài viết, **bắt buộc lọc lại trạng thái bài + danh sách Block/Mute** trước khi trả về client.
3. **Người dùng mới (Cold Start Problem)**: Tài khoản mới tạo chưa follow ai → Feed không được trống rỗng mà phải có nhánh fallback gợi ý bài viết công khai phổ biến / tài khoản gợi ý.
4. **Chống lặp bài đã xem trên Reels & Explore**: Lướt Reels vô tận rất dễ gặp lại clip vừa xem 5 phút trước → cần lưu cửa sổ `feed:seen:{userId}` (Redis Set / Bloom Filter có TTL 7 ngày) để loại trừ.
5. **Đổi Follow/Unfollow đột ngột**: User vừa Unfollow ai đó → bài của người đó phải biến mất khỏi Feed ngay lập tức (nhờ lọc tập `following` hoặc xóa bất đồng bộ trên timeline).

### Module `10. chat` — Direct Messages, Group Chat & WebSocket
1. **WebSocket đa Server Node (Horizontal Scaling)**: User A nối WS vào Pod 1, User B nối WS vào Pod 2 → gửi qua RAM cục bộ bị rớt tin! Bắt buộc phân phối sự kiện tin nhắn qua **Redis Pub/Sub hoặc Kafka** tới đúng node đang giữ kết nối của người nhận.
2. **Thứ tự tin nhắn, Chống gửi trùng & Đồng bộ khi mất mạng (Offline Reconnect)**: Trên điện thoại đi vào thang máy mất sóng → client gắn `clientMessageId` (UUID do client sinh để chống trùng khi retry), server cấp `seq` tăng dần liên tục trong mỗi `conversationId`, và khi mở lại app client gọi API kéo bù các tin có `seq > lastSyncedSeq`.
3. **Tin nhắn chờ chống quấy rối (Message Requests)**: Khi 2 người chưa follow nhau (tùy cài đặt `allow_message_requests` & trạng thái `Restrict`), tin nhắn rơi vào hộp *Message Requests*: người gửi **chỉ gửi được tối đa 1 tin nhắn text**, bị chặn gửi ảnh/video/audio và không thấy trạng thái "Đã xem" cho tới khi người nhận bấm **Accept**.
4. **Đếm số tin chưa đọc & "Seen" trong Group Chat lớn**: Gắn mảng `seenBy: [user1, user2, ...]` vào từng tin nhắn gây ghi đè xung đột liên tục ở nhóm 50 người → thay bằng lưu `lastReadSeq` trên từng `participant` trong `conversation`!
5. **Thu hồi tin nhắn (Unsend) & Quyền chia sẻ Bài viết/Story qua DM**: Thu hồi tin nhắn phải đồng bộ xóa realtime trên mọi thiết bị đang mở và cập nhật lại `lastMessagePreview` nếu đó là tin mới nhất; khi chia sẻ 1 bài viết từ tài khoản Private vào Chat, chỉ người nào có quyền xem bài viết đó mới thấy nội dung (người khác thấy *"Bài viết không khả dụng"*).
6. **Trạng thái Online (Presence Heartbeat) & Quyền riêng tư 2 chiều**: Tránh cập nhật DB mỗi giây; dùng Redis key `chat:presence:{userId}` TTL 60 giây kèm heartbeat từ WebSocket, và áp dụng luật 2 chiều của Instagram: nếu bạn tắt `show_activity_status`, bạn cũng không xem được trạng thái online của người khác.

### Module `11. notification` — Aggregated Inbox & Realtime Push
1. **Bão thông báo (Notification Storm)**: 1 bài viết nhận 50.000 like/phút → nếu insert 50.000 document và bắn 50.000 push notification sẽ treo DB & điện thoại! Bắt buộc có **Chiến lược Gom nhóm (Aggregation Strategy)**: gom theo `(recipientId, type, targetId)` trong cửa sổ thời gian thành 1 thông báo duy nhất (*"A, B và 49.998 người khác đã thích bài viết của bạn"*) kèm cơ chế gộp/giãn tần suất bắn push (Throttling).
2. **Thông báo "Ma" khi hoàn tác hành động (Like → Unlike / Follow → Unfollow)**: Người dùng bấm Like nhầm rồi Unlike ngay lập tức → cần loại bỏ actor khỏi nhóm thông báo (hoặc xóa thông báo nếu `actorCount == 0`) để khi chủ bài viết mở ra không bị hụt hẫng.
3. **Chống gửi trùng từ Kafka (At-Least-Once Idempotency)**: Kafka giao lại event khi consumer restart → phải deduplicate theo `eventId` (hoặc cặp `(notificationGroupKey, actorId)`) trước khi cộng `actorCount` và bắn WebSocket/Push.
4. **Cài đặt thông báo cá nhân & Quiet Mode**: Tôn trọng từng công tắc tắt/bật của người dùng (tắt push Like từ người lạ, chỉ nhận từ người mình follow, tắt toàn bộ trong khung giờ Quiet Mode) mà vẫn lưu đầy đủ vào hộp thư In-App Inbox.

---

## Phần C. Phân Tầng Giải Quyết: Mức V1 (Chuẩn Production Gọn) vs V2 (Scale Hàng Triệu User)

> [!TIP]
> Để dự án **chắc tay, đúng chuẩn Instagram thực tế nhưng vẫn khả thi để code và vận hành trọn vẹn**, khi viết tiếp đặc tả chi tiết các module `05` → `11`, ta nên phân định rõ 2 cấp độ cho các bài toán scale:

| Bài toán | Mức **V1 (Chuẩn Production — thiết kế mặc định)** | Mức **V2 (Hyper-Scale — mở rộng theo OCP không sửa Domain)** |
|---|---|---|
| **Counters (Like/Follow/Post)** | Cập nhật nguyên tử SQL (`GREATEST(0, count + delta)`) + Unique constraint chống đúp | Redis Write-Behind Counter + Scheduled Batch Flush + Reconciliation Job |
| **Home Feed** | Hybrid Fan-out: Redis `ZSET` Push cho user `< 10k` followers + Pull Merge cho Celebrity + Post-filter Block/Mute | Thêm ML Ranking Service + Bloom Filter Seen Deduplication |
| **Media Processing** | Presigned URL S3/MinIO + Validate Magic Bytes + Strip EXIF & tạo Thumbnail/1080p bằng worker nền | Pipeline FFmpeg transcode HLS Adaptive Bitrate đa phân giải + AI NSFW Moderation |
| **Story Views** | Deduplicate bằng Unique `(storyId, viewerId)` trên MongoDB + Redis `ZSET` cho Story Ring | Redis Buffer Batch Write + HyperLogLog ước lượng cho Celebrity |
| **Chat Scaling** | MongoDB + Spring WebSocket STOMP + Redis Pub/Sub định tuyến đa node + `clientMessageId` + `seq` | Dedicated Edge Gateway WebSocket + Sharded Kafka Partition theo `conversationId` |
| **Notification** | Aggregation theo `(recipientId, type, targetId)` trên MongoDB + Idempotent Kafka Consumer + WebSocket Push | Tích hợp FCM / APNs Mobile Push + Quiet Mode Scheduler + Push Throttling |
