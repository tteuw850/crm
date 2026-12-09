-- Disposable composition only; no official migration.
create table proposal_dispatches(
 id uuid primary key, dispatch_order bigint generated always as identity unique not null,
 proposal_id uuid not null references proposals(id),revision integer not null,proposal_version bigint not null,
 conversation_id uuid not null,episode_id uuid not null,message_id uuid not null unique references messages(id),
 attachment_id uuid not null unique references attachments(id),document_sha256 char(64) not null check(document_sha256 ~ '^[0-9a-f]{64}$'),
 actor_id uuid not null references users(id),idem_key varchar(128) not null,request_hash char(64) not null check(request_hash ~ '^[0-9a-f]{64}$'),
 occurred_at timestamptz not null,previous_send_id uuid unique references proposal_dispatches(id),
 unique(proposal_id,actor_id,idem_key),foreign key(proposal_id,revision) references proposal_revisions(proposal_id,revision),
 foreign key(conversation_id,episode_id) references conversation_episodes(conversation_id,id));
create unique index proposal_dispatch_first on proposal_dispatches(proposal_id,revision) where previous_send_id is null;
