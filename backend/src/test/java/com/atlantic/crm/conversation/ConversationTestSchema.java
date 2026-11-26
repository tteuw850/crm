package com.atlantic.crm.conversation;
import org.springframework.jdbc.core.JdbcTemplate;
/** Only used in the disposable Testcontainers database. */
final class ConversationTestSchema {
    static void create(JdbcTemplate jdbc) {
        jdbc.execute("""
            drop table if exists conversation_events,conversation_episodes,conversations,conversation_test_receipts,conversation_test_audit,
            channel_identities,channel_teams,channels,customers,team_members,seller_profiles,role_permissions,permissions,user_roles,roles,teams,users cascade;
            create table users(id uuid primary key,status text not null,authz_version bigint not null,password_hash text);
            create table roles(id uuid primary key,code text unique not null,active boolean not null);
            create table user_roles(user_id uuid references users,role_id uuid references roles,revoked_at timestamptz);
            create table permissions(id uuid primary key,code text unique not null);
            create table role_permissions(role_id uuid references roles,permission_id uuid references permissions,revoked_at timestamptz);
            create table teams(id uuid primary key,active boolean not null);
            create table team_members(team_id uuid references teams,user_id uuid references users,left_at timestamptz);
            create table seller_profiles(user_id uuid references users,active boolean not null);
            create table channels(id uuid primary key,kind text not null,mode text not null,owner_user_id uuid references users);
            create table channel_teams(channel_id uuid references channels,team_id uuid references teams,primary key(channel_id,team_id));
            create table customers(id uuid primary key,team_id uuid references teams,active boolean not null);
            create table channel_identities(id uuid primary key,channel_id uuid references channels,contact_id uuid,
                external_identity_ref text not null,unique(channel_id,id),unique(channel_id,external_identity_ref));
            create table conversations(id uuid primary key,channel_id uuid not null references channels,channel_identity_id uuid not null,
                contact_id uuid references customers,lead_id uuid,team_id uuid not null references teams,assignee_id uuid references users,
                state text not null,version bigint not null,episode_id uuid not null,
                created_at timestamptz not null,updated_at timestamptz not null,last_activity_at timestamptz not null,
                waiting_since timestamptz,first_human_response_at timestamptz,closed_at timestamptz,
                foreign key(channel_id,channel_identity_id) references channel_identities(channel_id,id),
                check(state in ('WAITING','IN_PROGRESS','ESCALATED','CLOSED')),
                check((state='CLOSED')=(closed_at is not null)),check(state<>'IN_PROGRESS' or assignee_id is not null),check(version>=0));
            create unique index active_identity on conversations(channel_id,channel_identity_id) where state<>'CLOSED';
            create table conversation_episodes(id uuid primary key,conversation_id uuid not null references conversations,
                opened_at timestamptz not null,closed_at timestamptz,first_inbound_at timestamptz,
                first_human_response_at timestamptz,waiting_since timestamptz,unique(conversation_id,id));
            alter table conversations add constraint current_episode foreign key(id,episode_id)
                references conversation_episodes(conversation_id,id) deferrable initially deferred;
            create table conversation_events(id uuid primary key,conversation_id uuid not null references conversations,
                episode_id uuid not null references conversation_episodes,event_type text not null,aggregate_version bigint not null,
                channel_id uuid not null references channels,actor_id uuid not null references users,correlation_id uuid not null,
                occurred_at timestamptz not null,previous_state text,next_state text not null,unique(conversation_id,aggregate_version));
            create table conversation_test_receipts(principal_id uuid,method text,route text,idem_key text,hash text not null,
                status integer,body text,primary key(principal_id,method,route,idem_key));
            create table conversation_test_audit(actor uuid,action text,target uuid,outcome text,reason text,correlation uuid not null,metadata text);
            """);
    }
}
