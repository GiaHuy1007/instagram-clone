create table if not exists outbox_events (
    id             varchar(36)  not null default uuidv7()::text,
    aggregate_type varchar(60)  not null,
    aggregate_id   varchar(64)  not null,
    event_type     varchar(100) not null,
    topic          varchar(120) not null,
    payload        jsonb        not null,
    status         varchar(20)  not null default 'PENDING',
    retry_count    integer      not null default 0,
    next_retry_at  timestamptz,
    created_at     timestamptz  not null default now(),
    published_at   timestamptz,

    constraint pk_outbox_events primary key (id),
    constraint chk_outbox_events_status check (status in ('PENDING', 'PUBLISHED', 'FAILED')),
    constraint chk_outbox_events_retry_count check (retry_count >= 0)
);

create index if not exists idx_outbox_events_relay
    on outbox_events (status, next_retry_at, created_at)
    where status = 'PENDING';
