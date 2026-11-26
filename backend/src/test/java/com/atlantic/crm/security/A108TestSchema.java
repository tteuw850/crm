package com.atlantic.crm.security;

import org.springframework.jdbc.core.JdbcTemplate;
import javax.sql.DataSource;

/** Only a disposable PostgreSQL Testcontainers schema. No production migrations. */
final class A108TestSchema {
    private A108TestSchema() {}
    static void create(DataSource ds) {
        new JdbcTemplate(ds).execute("""
            create table users(id uuid primary key,name varchar(120) not null,email varchar(254) not null,
              email_normalized varchar(254) unique not null,password_hash varchar(255),status varchar(50) not null,
              authz_version bigint not null,version bigint not null,created_at timestamptz not null,updated_at timestamptz not null,disabled_at timestamptz);
            create table roles(id uuid primary key,code varchar(255) unique not null,name varchar(255) not null,
              active boolean not null,version bigint not null,created_at timestamptz not null,updated_at timestamptz not null);
            create table permissions(id uuid primary key,code varchar(255) unique not null,description varchar(255) not null);
            create table user_roles(id uuid primary key,user_id uuid not null references users(id),role_id uuid not null references roles(id),
              granted_at timestamptz not null,revoked_at timestamptz,granted_by uuid references users(id),revoked_by uuid references users(id));
            create unique index one_active_role on user_roles(user_id) where revoked_at is null;
            create table role_permissions(id uuid primary key,role_id uuid not null references roles(id),permission_id uuid not null references permissions(id),
              granted_at timestamptz not null,revoked_at timestamptz);
            create unique index one_active_permission on role_permissions(role_id,permission_id) where revoked_at is null;
            create table teams(id uuid primary key,name varchar(120) not null,active boolean not null,version bigint not null,
              created_at timestamptz not null,updated_at timestamptz not null);
            create table team_members(id uuid primary key,team_id uuid not null references teams(id),user_id uuid not null references users(id),
              joined_at timestamptz not null,left_at timestamptz,joined_by uuid references users(id));
            create unique index one_active_membership on team_members(team_id,user_id) where left_at is null;
            create table seller_profiles(id uuid primary key,user_id uuid unique not null references users(id),type varchar(50) not null,
              active boolean not null,routing_status varchar(50) not null,professional_phone varchar(255),
              version bigint not null,created_at timestamptz not null,updated_at timestamptz not null);
            create table sessions(id uuid primary key,user_id uuid not null references users(id),token_hash bytea unique not null,
              authz_version bigint not null,created_at timestamptz not null,last_seen_at timestamptz not null,
              idle_expires_at timestamptz not null,absolute_expires_at timestamptz not null,revoked_at timestamptz,
              revoke_reason varchar(255),token_version bigint not null,
              check(octet_length(token_hash)=32 and idle_expires_at<=absolute_expires_at and token_version>=0));
            create table audit_events(id uuid primary key,actor_user_id uuid,actor_type varchar(50) not null,action varchar(255) not null,
              target_type varchar(50) not null,target_id uuid,outcome varchar(50) not null,reason_code varchar(100),
              correlation_id uuid not null,created_at timestamptz not null,metadata jsonb not null);
            create table idempotency_records(principal_id uuid not null references users(id),method varchar(20) not null,
              canonical_route text not null,idem_key varchar(128) not null,request_hash varchar(64) not null,
              response_status integer,response_body text,expires_at timestamptz not null,
              primary key(principal_id,method,canonical_route,idem_key));
            """);
    }
}
