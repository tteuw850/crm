package com.atlantic.crm.proposal;

import com.atlantic.crm.identity.*;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Disposable schema and test-only implementations of the pending shared ports. */
final class ProposalTestDatabase {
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
            create table customer_favorites(user_id uuid not null references users(id),customer_id uuid not null references customers(id),
                created_at timestamptz not null,primary key(user_id,customer_id));
            create table customer_history(id uuid primary key,customer_id uuid not null references customers(id),version bigint not null,
                changed_fields text not null,actor_id uuid not null references users(id),occurred_at timestamptz not null,action text not null,unique(customer_id,version));
            create table seller_profiles(id uuid primary key,user_id uuid unique not null references users(id),
                type text not null,active boolean not null,routing_status text not null);
            create table leads(id uuid primary key,name varchar(120) not null,phone varchar(16) not null,email varchar(254),
                interest varchar(120),origin varchar(120),state varchar(20) not null,classification varchar(64),
                assignee_id uuid references users(id),team_id uuid not null references teams(id),customer_id uuid references customers(id),
                version bigint not null check(version>=0),created_at timestamptz not null,updated_at timestamptz not null,
                check(state in ('WAITING','IN_PROGRESS','FINISHED')),check(assignee_id is not null or (state='WAITING' and customer_id is null)));
            create index ix_lead_scope on leads(team_id,assignee_id,state,id);
            create table opportunities(id uuid primary key,title varchar(120) not null,stage varchar(64) not null,
                outcome varchar(10) not null,loss_reason varchar(64),assignee_id uuid not null references users(id),
                team_id uuid not null references teams(id),customer_id uuid references customers(id),lead_id uuid references leads(id),
                estimated_value numeric(18,2) check(estimated_value>=0),expected_close_date date,next_action varchar(240),next_action_date date,
                version bigint not null check(version>=0),created_at timestamptz not null,updated_at timestamptz not null,closed_at timestamptz,
                check(next_action is not null or next_action_date is null),
                check((outcome='OPEN' and closed_at is null and loss_reason is null) or
                (outcome='WON' and closed_at is not null and loss_reason is null) or
                (outcome='LOST' and closed_at is not null and loss_reason is not null)));
            create index ix_opportunity_scope on opportunities(team_id,assignee_id,outcome,stage,id);
            create table opportunity_stage_history(id uuid primary key,opportunity_id uuid not null references opportunities(id),
                version bigint not null,from_stage varchar(64),to_stage varchar(64) not null,from_outcome varchar(10),to_outcome varchar(10) not null,
                loss_reason varchar(64),actor_id uuid not null references users(id),occurred_at timestamptz not null,unique(opportunity_id,version));
            create table proposals(id uuid primary key,commercial_number bigint generated always as identity unique not null,acceptance_evidence varchar(500),assignee_id uuid not null references users(id),team_id uuid not null references teams(id),
                customer_id uuid references customers(id),opportunity_id uuid references opportunities(id),
                state varchar(16) not null check(state in ('DRAFT','WAITING','COUNTEROFFER','ACCEPTED','REJECTED')),
                version bigint not null check(version>=0),revision integer not null check(revision>=1),
                sent_revision integer,sent_at timestamptz,accepted_revision integer,accepted_at timestamptz,accepted_by uuid references users(id),
                created_at timestamptz not null,updated_at timestamptz not null,
                check((sent_revision is null and sent_at is null) or (sent_revision is not null and sent_revision=revision and sent_at is not null)),
                check(state<>'WAITING' or sent_revision is not null),
                check((state='ACCEPTED' and accepted_revision=revision and accepted_revision is not null and sent_revision is not null and accepted_at is not null and accepted_by is not null)
                    or (state<>'ACCEPTED' and accepted_revision is null and accepted_at is null and accepted_by is null)));
            create index ix_proposal_scope on proposals(team_id,assignee_id,state,id);
            create table proposal_revisions(proposal_id uuid not null references proposals(id),revision integer not null check(revision>=1),
                title varchar(120) not null,valid_until date,subtotal numeric(18,2) not null check(subtotal>=0),
                discount numeric(18,2) not null check(discount>=0 and discount<=subtotal),
                total numeric(18,2) not null check(total=subtotal-discount),created_at timestamptz not null,
                created_by uuid not null references users(id),document_format text not null default 'LEGACY_V1' check(document_format in ('LEGACY_V1','UNICODE_V2','COMMERCIAL_V3')),payment_kind text,payment_installments integer,payment_details varchar(240),check((payment_kind is null and payment_installments is null and payment_details is null) or (payment_kind='CASH' and payment_installments is null and payment_details is null) or (payment_kind='INSTALLMENTS' and payment_installments>=2 and payment_details is null) or (payment_kind='CUSTOM' and payment_installments is null and payment_details is not null)),check(document_format<>'COMMERCIAL_V3' or (valid_until is not null and payment_kind is not null)),primary key(proposal_id,revision));
            alter table proposals add foreign key(id,revision) references proposal_revisions(proposal_id,revision) deferrable initially deferred;
            create table proposal_items(proposal_id uuid not null,revision integer not null,position integer not null check(position between 1 and 100),
                description varchar(240) not null,quantity numeric(12,3) not null check(quantity>0),
                unit_value numeric(18,2) not null check(unit_value>=0),subtotal numeric(18,2) not null check(subtotal=quantity*unit_value),
                primary key(proposal_id,revision,position),foreign key(proposal_id,revision) references proposal_revisions(proposal_id,revision));
            create table proposal_history(id uuid primary key,proposal_id uuid not null references proposals(id),version bigint not null,
                revision integer not null,action varchar(12) not null,evidence varchar(500),synthetic boolean not null default false,from_state varchar(16),to_state varchar(16) not null,
                actor_id uuid not null references users(id),occurred_at timestamptz not null,unique(proposal_id,version),
                foreign key(proposal_id,revision) references proposal_revisions(proposal_id,revision));
            create table proposal_documents(proposal_id uuid not null,revision integer not null,format text not null check(format in ('LEGACY_V1','UNICODE_V2','COMMERCIAL_V3')),sha256 char(64) not null check(sha256 ~ '^[0-9a-f]{64}$'),pdf_bytes bytea not null check(octet_length(pdf_bytes) between 5 and 4000000),primary key(proposal_id,revision),foreign key(proposal_id,revision) references proposal_revisions(proposal_id,revision));
            create table proposal_fake_dispatches(id uuid primary key,proposal_id uuid not null references proposals(id),revision integer not null,document_sha256 char(64) not null check(document_sha256 ~ '^[0-9a-f]{64}$'),actor_id uuid not null references users(id),occurred_at timestamptz not null,status text not null check(status='SIMULATED'),foreign key(proposal_id,revision) references proposal_revisions(proposal_id,revision));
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
    static final class Receipts implements IdentityPorts.Idempotency {
        final JdbcTemplate j;
        Receipts(JdbcTemplate j){this.j=j;}
        record Row(String hash,Integer status,String body){}
        public IdentityPorts.Receipt execute(IdentityPorts.Key k,String hash,Instant now,Supplier<IdentityPorts.Receipt> effect){
            tx(j);if(!k.route().matches("/api/v1/proposals(/[0-9a-f-]{36}/(revisions|state|acceptance|simulations))?"))throw new IllegalStateException("test proposal route only");
            String where=" where principal_id=? and method=? and canonical_route=? and idem_key=?";
            Object[] args={k.principalId(),k.method(),k.route(),k.key()};
            j.update("delete from idempotency_records"+where+" and expires_at<=?",k.principalId(),k.method(),k.route(),k.key(),Timestamp.from(now));
            int inserted=j.update("insert into idempotency_records(principal_id,method,canonical_route,idem_key,request_hash,expires_at) values(?,?,?,?,?,?) on conflict do nothing",
                k.principalId(),k.method(),k.route(),k.key(),hash,Timestamp.from(now.plus(Duration.ofHours(24))));
            if(inserted==0){
                Row row=j.query("select request_hash,response_status,response_body from idempotency_records"+where,(rs,n)->new Row(rs.getString(1),rs.getObject(2,Integer.class),rs.getString(3)),args).getFirst();
                if(!hash.equals(row.hash()))throw ProposalErrors.conflict("IDEMPOTENCY_CONFLICT");
                if(row.status()==null)throw ProposalErrors.conflict("IDEMPOTENCY_PENDING");
                return new IdentityPorts.Receipt(row.status(),row.body());
            }
            var receipt=effect.get();j.update("update idempotency_records set response_status=?,response_body=?"+where,
                receipt.status(),receipt.json(),k.principalId(),k.method(),k.route(),k.key());return receipt;
        }
    }
}
