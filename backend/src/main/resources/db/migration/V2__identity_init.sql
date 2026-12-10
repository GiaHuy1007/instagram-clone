create table if not exists roles (
    id          varchar(36)  not null default uuidv7()::text,
    code        varchar(30)  not null,
    name        varchar(60)  not null,
    description varchar(255),
    is_default  boolean      not null default false,
    created_at  timestamptz  not null default now(),
    updated_at  timestamptz  not null default now(),

    constraint pk_roles primary key (id),
    constraint uq_roles_code unique (code),
    constraint chk_roles_code check (code ~ '^[A-Z0-9_]{2,30}$')
);

create unique index if not exists uq_roles_default on roles (is_default) where is_default = true;

insert into roles (code, name, description, is_default)
values
    ('USER', 'User', 'Default Instagram user account', true),
    ('MODERATOR', 'Moderator', 'Content and community moderator', false),
    ('ADMIN', 'Administrator', 'System administrator', false)
on conflict (code) do nothing;

create table if not exists users (
    id                  varchar(36)  not null default uuidv7()::text,

    -- Identity & authentication (Instagram supports email or phone + username)
    username            varchar(30)  not null,
    email               varchar(255),
    phone               varchar(20),
    password_hash       varchar(255) not null,
    email_verified_at   timestamptz,
    phone_verified_at   timestamptz,
    username_changed_at timestamptz,   -- enforces 14-day username change cooldown
    last_login_at       timestamptz,

    -- Private demographics (not exposed on public profile)
    gender              varchar(25),
    date_of_birth       date,

    -- Account status & lifecycle
    status              varchar(25)  not null default 'ACTIVE',
    deactivated_at      timestamptz,
    deleted_at          timestamptz,   -- grace period before permanent deletion
    created_at          timestamptz  not null default now(),
    updated_at          timestamptz  not null default now(),

    constraint pk_users primary key (id),
    constraint chk_users_contact check (email is not null or phone is not null),
    constraint chk_users_username_format check (
        username ~ '^[a-z0-9._]{1,30}$' and username !~ '^\.|\.\.|\.$'
    ),
    constraint chk_users_gender check (
        gender in ('MALE', 'FEMALE', 'CUSTOM', 'PREFER_NOT_TO_SAY')
    ),
    constraint chk_users_status check (
        status in ('ACTIVE', 'DEACTIVATED', 'SUSPENDED', 'PENDING_DELETION')
    )
);

create unique index if not exists uq_users_username on users (lower(username));
create unique index if not exists uq_users_email on users (lower(email)) where email is not null;
create unique index if not exists uq_users_phone on users (phone) where phone is not null;
create index if not exists idx_users_status on users (status);
create index if not exists idx_users_deleted_at on users (deleted_at) where deleted_at is not null;

create table if not exists user_roles (
    user_id     varchar(36) not null,
    role_id     varchar(36) not null,
    assigned_at timestamptz not null default now(),
    assigned_by varchar(36),

    constraint pk_user_roles primary key (user_id, role_id),
    constraint fk_user_roles_user foreign key (user_id) references users (id) on delete cascade,
    constraint fk_user_roles_role foreign key (role_id) references roles (id) on delete restrict,
    constraint fk_user_roles_assigned_by foreign key (assigned_by) references users (id) on delete set null
);

create index if not exists idx_user_roles_role_id on user_roles (role_id);

create table if not exists user_profiles (
    user_id         varchar(36)  not null,
    full_name       varchar(64),
    bio             varchar(150),
    website         varchar(255),
    avatar_url      varchar(500),
    pronouns        varchar(40),
    account_type    varchar(20)  not null default 'PERSONAL',
    category        varchar(60),
    is_private      boolean      not null default false,
    is_verified     boolean      not null default false,
    posts_count     integer      not null default 0,
    followers_count integer      not null default 0,
    following_count integer      not null default 0,
    created_at      timestamptz  not null default now(),
    updated_at      timestamptz  not null default now(),

    constraint pk_user_profiles primary key (user_id),
    constraint fk_user_profiles_user foreign key (user_id) references users (id) on delete cascade,
    constraint chk_user_profiles_account_type check (
        account_type in ('PERSONAL', 'CREATOR', 'BUSINESS')
    ),
    constraint chk_user_profiles_counts check (
        posts_count >= 0 and followers_count >= 0 and following_count >= 0
    )
);