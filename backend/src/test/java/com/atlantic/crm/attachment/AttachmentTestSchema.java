package com.atlantic.crm.attachment;
import org.springframework.jdbc.core.JdbcTemplate;
/** Disposable PostgreSQL only; no migration or destructive reset. */
final class AttachmentTestSchema {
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
            create table conversations(id uuid primary key,channel_id uuid not null references channels,channel_identity_id uuid not null,
                contact_id uuid,lead_id uuid,team_id uuid not null references teams,assignee_id uuid references users,state text not null,
                version bigint not null,episode_id uuid not null,created_at timestamptz not null,updated_at timestamptz not null,
                last_activity_at timestamptz not null,waiting_since timestamptz,first_human_response_at timestamptz,closed_at timestamptz,
                unique(id,channel_id));
            create table messages(id uuid primary key,conversation_id uuid not null,channel_id uuid not null,episode_id uuid not null,
                direction text not null,actor_type text not null,actor_id uuid,status text not null,unique(id,conversation_id,channel_id),
                foreign key(conversation_id,channel_id) references conversations(id,channel_id));
            create table attachments(id uuid primary key,conversation_id uuid not null,channel_id uuid not null,message_id uuid,
                creator_id uuid not null references users,mime_type text not null,size_bytes bigint not null check(size_bytes>0),
                file_name text not null,sha256 text not null check(length(sha256)=64),state text not null check(state in ('PENDING','READY','REJECTED')),
                created_at timestamptz not null,foreign key(conversation_id,channel_id) references conversations(id,channel_id),
                foreign key(message_id,conversation_id,channel_id) references messages(id,conversation_id,channel_id),
                check(message_id is null or state='READY'));
            create table attachment_test_storage(id uuid primary key references attachments,bytes bytea not null);
            create table attachment_test_receipts(principal_id uuid,method text,route text,idem_key text,hash text not null,
                status integer,body text,primary key(principal_id,method,route,idem_key));
            create table attachment_test_audit(actor uuid,action text,target uuid,outcome text,reason text,correlation uuid not null);
            """);
    }
}
