create table routing_test_conversations(
 id uuid primary key, episode_id uuid not null unique, team_id uuid not null,
 channel_id uuid not null, channel_identity_id uuid not null, contact_id uuid,
 portfolio_owner uuid, assignee_id uuid, state text not null, version bigint not null,
 created_at timestamptz not null, first_human_response_at timestamptz,
 channel_enabled boolean not null default true,
 unique(id,episode_id,team_id)
);
create table routing_test_sellers(
 id uuid primary key, team_id uuid not null, status text not null,
 profile_active boolean not null, routing_status text not null, authorized boolean not null
);
create table routing_test_events(
 id uuid primary key, conversation_id uuid not null references routing_test_conversations(id),
 version bigint not null, transition text not null, seller_id uuid not null,
 unique(conversation_id,version)
);
create table routing_cursors(
 team_id uuid primary key, last_seller_id uuid
);
create table routing_cycles(
 conversation_id uuid not null, episode_id uuid not null, team_id uuid not null,
 state text not null check(state in ('WAITING','OFFERED','ANSWERED','ESCALATED','CANCELLED')),
 expired integer not null check(expired between 0 and 3),
 first_response_at timestamptz, next_check_at timestamptz,
 primary key(conversation_id,episode_id), unique(conversation_id,episode_id,team_id),
 foreign key(conversation_id,episode_id,team_id) references routing_test_conversations(id,episode_id,team_id),
 check((state in ('WAITING','OFFERED'))=(next_check_at is not null)),
 check((state='ANSWERED')=(first_response_at is not null)),
 check((state='ESCALATED')=(expired=3))
);
create index ix_routing_due on routing_cycles(next_check_at,conversation_id,episode_id,team_id)
 where state in ('WAITING','OFFERED');
create table routing_attempts(
 id uuid primary key, conversation_id uuid not null, episode_id uuid not null, team_id uuid not null,
 number integer not null check(number between 1 and 3),
 seller_id uuid not null references routing_test_sellers(id),
 assigned_at timestamptz not null, deadline timestamptz not null check(deadline>assigned_at),
 state text not null check(state in ('OFFERED','EXPIRED','ANSWERED','CANCELLED')),
 finished_at timestamptz, check((state='OFFERED')=(finished_at is null)),
 check(finished_at is null or finished_at>=assigned_at),
 check(state<>'EXPIRED' or finished_at>=deadline),
 unique(conversation_id,episode_id,number),
 foreign key(conversation_id,episode_id,team_id) references routing_cycles(conversation_id,episode_id,team_id)
);
create unique index uq_routing_active_attempt on routing_attempts(conversation_id,episode_id) where state='OFFERED';
create table routing_attempt_clocks(
 attempt_id uuid primary key references routing_attempts(id),
 checkpoint timestamptz not null, remaining_micros bigint not null check(remaining_micros between 0 and 300000000),
 holidays text not null
);
create table routing_alerts(
 conversation_id uuid not null, episode_id uuid not null, team_id uuid not null, created_at timestamptz not null,
 primary key(conversation_id,episode_id),
 foreign key(conversation_id,episode_id,team_id) references routing_cycles(conversation_id,episode_id,team_id)
);
create index ix_routing_alert_team on routing_alerts(team_id,created_at);

