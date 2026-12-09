-- Isolated candidate schema only; not a migration.
create table routing_worker_grants (
 identity_code text primary key check(identity_code='routing-worker'),
 version bigint not null check(version>=0),active boolean not null,may_scan boolean not null,may_process boolean not null
);
create table routing_worker_teams (
 identity_code text not null references routing_worker_grants(identity_code),
 team_id uuid not null references teams(id),revoked_at timestamptz,
 primary key(identity_code,team_id)
);
