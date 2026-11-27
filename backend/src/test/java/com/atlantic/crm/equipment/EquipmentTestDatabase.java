package com.atlantic.crm.equipment;

import com.atlantic.crm.identity.*;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Disposable schema and test-only implementations of the pending shared ports. */
final class EquipmentTestDatabase {
    static void create(JdbcTemplate j){
        j.execute("""
            create table users(id uuid primary key,name text not null,email text not null,email_normalized text unique not null,
                password_hash text,status text not null,authz_version bigint not null,version bigint not null);
            create table roles(id uuid primary key,code text unique not null,active boolean not null);
            create table permissions(id uuid primary key,code text unique not null);
            create table user_roles(id uuid primary key,user_id uuid not null references users(id),role_id uuid not null references roles(id),revoked_at timestamptz);
            create unique index one_role on user_roles(user_id) where revoked_at is null;
            create table role_permissions(id uuid primary key,role_id uuid not null references roles(id),permission_id uuid not null references permissions(id),revoked_at timestamptz);
            create table teams(id uuid primary key,name text not null,active boolean not null);
            create table team_members(id uuid primary key,team_id uuid not null references teams(id),user_id uuid not null references users(id),left_at timestamptz);
            create table sessions(id uuid primary key,user_id uuid not null references users(id),token_hash bytea unique not null,
                authz_version bigint not null,created_at timestamptz not null,last_seen_at timestamptz not null,idle_expires_at timestamptz not null,
                absolute_expires_at timestamptz not null,revoked_at timestamptz,revoke_reason text,token_version bigint not null,
                check(octet_length(token_hash)=32 and idle_expires_at<=absolute_expires_at));
            create table customers(id uuid primary key,kind varchar(20) not null,name varchar(120) not null,email varchar(254),
                phone varchar(16),document varchar(14),city varchar(100),uf varchar(2),active boolean not null,
                owner_user_id uuid not null references users(id),team_id uuid not null references teams(id),version bigint not null check(version>=0),
                created_at timestamptz not null,updated_at timestamptz not null,
                check(kind in ('PERSON','COMPANY')),check(email is not null or phone is not null or document is not null));
            create unique index uq_customer_email on customers(team_id,owner_user_id,email) where active and email is not null;
            create unique index uq_customer_phone on customers(team_id,owner_user_id,phone) where active and phone is not null;
            create unique index uq_customer_document on customers(team_id,owner_user_id,document) where active and document is not null;
            create index ix_customer_scope on customers(team_id,owner_user_id,active,id);
            create table equipment(id uuid primary key, customer_id uuid not null references customers(id), model varchar(120) not null, serial varchar(128), created_at timestamptz not null, check(length(trim(model))>0), check(serial is null or length(trim(serial))>0));
            create index ix_equipment_customer on equipment(customer_id,id);
            create index ix_equipment_serial on equipment(serial,id);
            create table equipment_receipts(principal_id uuid not null references users(id), idem_key varchar(128) not null, request_hash varchar(64) not null, equipment_id uuid references equipment(id), primary key(principal_id,idem_key));
            create table customer_favorites(user_id uuid not null references users(id),customer_id uuid not null references customers(id),
                created_at timestamptz not null,primary key(user_id,customer_id));
            create table customer_history(id uuid primary key,customer_id uuid not null references customers(id),version bigint not null,
                changed_fields text not null,actor_id uuid not null references users(id),occurred_at timestamptz not null,action text not null,unique(customer_id,version));
            create table audit_events(id uuid primary key,actor_user_id uuid,action text not null,target_type text not null,target_id uuid,
                outcome text not null,reason_code text,correlation_id uuid not null,created_at timestamptz not null);
            create table idempotency_records(principal_id uuid not null references users(id),method text not null,canonical_route text not null,
                idem_key text not null,request_hash text not null,response_status integer,response_body text,expires_at timestamptz not null,
                primary key(principal_id,method,canonical_route,idem_key));
            """);
    }
    static void tx(JdbcTemplate j){
        if(!TransactionSynchronizationManager.isActualTransactionActive()||
            !TransactionSynchronizationManager.hasResource(Objects.requireNonNull(j.getDataSource())))throw new IllegalStateException("test transaction required");
    }
    static final class Audit implements IdentityPorts.Audit {
        final JdbcTemplate j;final AtomicBoolean fail=new AtomicBoolean();
        Audit(JdbcTemplate j){this.j=j;}
        public void success(IdentityPorts.Event e){write(e);if(fail.getAndSet(false))throw new IllegalStateException("synthetic audit rollback");}
        public void deniedOrFailed(IdentityPorts.Event e){if(e.targetId()!=null)throw new IllegalStateException("hidden target");write(e);}
        private void write(IdentityPorts.Event e){
            tx(j);j.update("insert into audit_events values(?,?,?,?,?,?,?,?,?)",UUID.randomUUID(),e.actorId(),e.action(),e.targetType(),
                e.targetId(),e.outcome(),e.reasonCode(),e.correlationId(),Timestamp.from(e.at()));
        }
    }
    static final class Receipts implements RegistrationReceipts {
        final JdbcTemplate j;
        Receipts(JdbcTemplate j){this.j=j;}
        record Row(String hash,UUID id){}
        public UUID execute(UUID principal,String key,String hash,Instant now,Supplier<UUID> effect){
            tx(j);
            if(j.update("insert into equipment_receipts(principal_id,idem_key,request_hash) values(?,?,?) on conflict do nothing",principal,key,hash)==0){
                var row=j.query("select request_hash,equipment_id from equipment_receipts where principal_id=? and idem_key=?",
                    (rs,n)->new Row(rs.getString(1),rs.getObject(2,UUID.class)),principal,key).getFirst();
                if(!hash.equals(row.hash()))throw EquipmentErrors.conflict("IDEMPOTENCY_CONFLICT");
                if(row.id()==null)throw EquipmentErrors.conflict("IDEMPOTENCY_PENDING");
                return row.id();
            }
            UUID id=effect.get();
            if(j.update("update equipment_receipts set equipment_id=? where principal_id=? and idem_key=?",id,principal,key)!=1)
                throw EquipmentErrors.unavailable();
            return id;
        }
    }
}
