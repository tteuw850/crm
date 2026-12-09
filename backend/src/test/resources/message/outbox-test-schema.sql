-- A210 isolated candidate schema, not a Flyway migration.
create table message_outbox (
 message_id uuid primary key references messages(id),event_id uuid unique not null,
 conversation_id uuid not null references conversations(id),channel_id uuid not null references channels(id),
 team_id uuid not null references teams(id),authz_version bigint not null check(authz_version>=0),
 state text not null check(state in ('PENDING','PROCESSING','DONE','DEAD','UNKNOWN')),
 attempts integer not null check(attempts between 0 and 5),version bigint not null check(version>=0),
 next_at timestamptz,lease_id uuid,lease_until timestamptz,failure_code text,
 foreign key(channel_id,message_id) references messages(channel_id,id),
 foreign key(conversation_id,channel_id) references conversations(id,channel_id),
 check((state='PENDING')=(next_at is not null)),
 check((state='PROCESSING')=(lease_id is not null and lease_until is not null)),
 check((lease_id is null)=(lease_until is null)),
 check(state<>'PROCESSING' or attempts>0),
 check(failure_code is null or failure_code ~ '^[A-Z0-9_]{1,80}$')
);
create index ix_message_outbox_pending on message_outbox(team_id,next_at,message_id) where state='PENDING';
create index ix_message_outbox_lease on message_outbox(team_id,lease_until,message_id) where state='PROCESSING';
create table message_outbox_events(
 id uuid primary key,message_id uuid not null references message_outbox(message_id),
 aggregate_version bigint not null,team_id uuid not null references teams(id),
 actor_code text not null check(actor_code in ('human-queue','message-outbox-worker')),
 grant_version bigint not null check(grant_version>=0),action text not null,state text not null,
 attempts integer not null,failure_code text,recorded_at timestamptz not null,
 unique(message_id,aggregate_version)
);
