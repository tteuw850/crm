package com.atlantic.crm.message;
import org.springframework.jdbc.core.JdbcTemplate;
/** Creates a fresh schema in the disposable test database; no destructive SQL. */
final class MessageTestSchema {
    static void create(JdbcTemplate jdbc){
        jdbc.execute("""
            create table users(id uuid primary key,status text not null,authz_version bigint not null,password_hash text);
            create table roles(id uuid primary key,code text unique not null,active boolean not null);
            create table user_roles(user_id uuid references users,role_id uuid references roles,revoked_at timestamptz);
            create table permissions(id uuid primary key,code text unique not null);
            create table role_permissions(role_id uuid references roles,permission_id uuid references permissions,revoked_at timestamptz);
            create table teams(id uuid primary key,active boolean not null);
            create table team_members(team_id uuid references teams,user_id uuid references users,left_at timestamptz);
            create table seller_profiles(user_id uuid references users,active boolean not null);
            create table channels(id uuid primary key,kind text not null,mode text not null,owner_user_id uuid references users,state text not null default 'ENABLED');
            create table channel_teams(channel_id uuid references channels,team_id uuid references teams,primary key(channel_id,team_id));
            create table channel_identities(id uuid primary key,channel_id uuid references channels,contact_id uuid,external_identity_ref text not null,
                unique(channel_id,id),unique(channel_id,external_identity_ref));
            create table conversations(id uuid primary key,channel_id uuid not null references channels,channel_identity_id uuid not null,
                contact_id uuid,lead_id uuid,team_id uuid not null references teams,assignee_id uuid references users,state text not null,
                version bigint not null,episode_id uuid not null,created_at timestamptz not null,updated_at timestamptz not null,
                last_activity_at timestamptz not null,waiting_since timestamptz,first_human_response_at timestamptz,closed_at timestamptz,
                unique(id,channel_id),foreign key(channel_id,channel_identity_id) references channel_identities(channel_id,id));
            create table conversation_episodes(id uuid primary key,conversation_id uuid not null references conversations,unique(conversation_id,id));
            """);
        jdbc.execute("""
            create table messages(id uuid primary key,conversation_id uuid not null,episode_id uuid not null,channel_id uuid not null,
                sequence bigint not null check(sequence>0),direction text not null,actor_type text not null,actor_id uuid,
                type text not null,text text,content_ref text,status text not null,provider_message_id text,command_hash text not null,
                occurred_at timestamptz not null,received_at timestamptz,created_at timestamptz not null,accepted_at timestamptz,
                delivery_updated_at timestamptz,failure_code text,unique(conversation_id,sequence),unique(channel_id,id),
                unique(channel_id,provider_message_id,direction),
                foreign key(conversation_id,channel_id) references conversations(id,channel_id),
                foreign key(conversation_id,episode_id) references conversation_episodes(conversation_id,id),
                check(direction in ('INBOUND','OUTBOUND')),check(actor_type in ('CONTACT','HUMAN','AI','SYSTEM')),
                check(type in ('TEXT','IMAGE','AUDIO','VIDEO','DOCUMENT','TEMPLATE','UNSUPPORTED')),
                check(status in ('RECEIVED','QUEUED','SENDING','SENT','DELIVERED','READ','FAILED_RETRYABLE','FAILED_FINAL','UNKNOWN')),
                check((direction='INBOUND')=(status='RECEIVED')),check((direction='INBOUND')=(actor_type='CONTACT')),
                check((direction='INBOUND')=(received_at is not null)),check(direction<>'INBOUND' or provider_message_id is not null),
                check(actor_type<>'HUMAN' or actor_id is not null),check((status in ('SENT','DELIVERED','READ'))=(accepted_at is not null)));
            create table message_inbound_keys(channel_id uuid,source_event_id text,message_id uuid not null,
                primary key(channel_id,source_event_id),foreign key(channel_id,message_id) references messages(channel_id,id));
            create table message_events(id uuid primary key,message_id uuid not null references messages,conversation_id uuid not null,
                channel_id uuid not null,sequence bigint not null,event_type text not null,previous_status text,next_status text not null,
                correlation_id uuid not null,recorded_at timestamptz not null);
            create table message_test_effects(message_id uuid not null references messages,kind text not null);
            create table message_test_audit(actor uuid,action text,target uuid,outcome text,reason text,correlation uuid not null);
            """);
    }
}
