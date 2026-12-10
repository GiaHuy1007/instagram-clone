package cntt.dev.backend.common.event;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;

@Repository
public interface OutboxEventRepository extends JpaRepository<OutboxEventEntity, String> {

    @Query(
            value = """
                    select * from outbox_events
                    where status = 'PENDING'
                      and (next_retry_at is null or next_retry_at <= now())
                    order by created_at asc
                    limit :limit
                    for update skip locked
                    """,
            nativeQuery = true
    )
    List<OutboxEventEntity> claimPendingBatch(@Param("limit") int limit);

    @Modifying
    @Query(
            value = """
                    delete from outbox_events
                    where status = 'PUBLISHED'
                      and published_at < :cutoff
                    """,
            nativeQuery = true
    )
    int deletePublishedBefore(@Param("cutoff") Instant cutoff);
}
