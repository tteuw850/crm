-- Review-only proposal core DDL; evaluated in independent backup restoration.
-- This is NOT a migration, installer for main, or an attendance substitute.
-- No grant, seed, channel, conversation, message, attachment or outbox operation.
BEGIN;
DO $guard$
BEGIN
 IF current_database() !~ '^crm_local_restore_test_[a-f0-9]{12}$' THEN
  RAISE EXCEPTION 'Only the disposable restoration laboratory is eligible';
 END IF;
 IF EXISTS (SELECT 1 FROM information_schema.tables WHERE table_schema='public' AND table_name IN ('proposals','proposal_revisions','proposal_items','proposal_history','proposal_documents','proposal_fake_dispatches','proposal_dispatches')) THEN
  RAISE EXCEPTION 'Proposal tables already present; independent fresh compatibility rehearsal required';
 END IF;
END
$guard$;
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
COMMIT;
