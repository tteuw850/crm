-- Candidate fixture only; no official migration number allocated.
create table attendance_personal_grants (
 id uuid primary key,
 grantee_user_id uuid not null references users(id),
 channel_id uuid not null references channels(id),
 owner_user_id uuid not null references users(id),
 granted_at timestamptz not null,
 revoked_at timestamptz,
 check(revoked_at is null or revoked_at>=granted_at)
);
create unique index uq_attendance_personal_active on attendance_personal_grants(grantee_user_id,channel_id) where revoked_at is null;


-- Candidate invariants for the official persistence review; installed ONLY in disposable fixtures.
-- A grant is immutable except for the one-way transition to revoked.
create table attendance_personal_grant_history (
 grant_id uuid not null references attendance_personal_grants(id),
 action text not null check(action in ('GRANTED','REVOKED')),
 recorded_at timestamptz not null,
 primary key(grant_id,action)
);
create function fixture_personal_grant_guard() returns trigger language plpgsql as $$
begin
 if TG_OP='DELETE' then raise exception 'PERSONAL_GRANT_HISTORY_IMMUTABLE' using errcode='23514'; end if;
 if TG_OP='INSERT' then
   if NEW.revoked_at is not null or not exists(select 1 from channels c where c.id=NEW.channel_id and
     c.owner_user_id=NEW.owner_user_id and c.kind='WHATSAPP_PERSONAL' and c.mode='FAKE')
   then raise exception 'PERSONAL_GRANT_OWNER_MISMATCH' using errcode='23514'; end if;
   return NEW;
 end if;
 if NEW.id is distinct from OLD.id or NEW.grantee_user_id is distinct from OLD.grantee_user_id or
    NEW.channel_id is distinct from OLD.channel_id or NEW.owner_user_id is distinct from OLD.owner_user_id or
    NEW.granted_at is distinct from OLD.granted_at or
    (OLD.revoked_at is not null and NEW.revoked_at is distinct from OLD.revoked_at)
 then raise exception 'PERSONAL_GRANT_HISTORY_IMMUTABLE' using errcode='23514'; end if;
 return NEW;
end $$;
create trigger fixture_personal_grant_guard before insert or update or delete on attendance_personal_grants
 for each row execute function fixture_personal_grant_guard();
create function fixture_personal_grant_history() returns trigger language plpgsql as $$
begin
 if TG_OP='INSERT' then
   insert into attendance_personal_grant_history values(NEW.id,'GRANTED',NEW.granted_at);
 elsif OLD.revoked_at is null and NEW.revoked_at is not null then
   insert into attendance_personal_grant_history values(NEW.id,'REVOKED',NEW.revoked_at);
 end if;
 return NEW;
end $$;
create trigger fixture_personal_grant_history after insert or update on attendance_personal_grants
 for each row execute function fixture_personal_grant_history();
create function fixture_revoke_personal_on_owner_change() returns trigger language plpgsql as $$
begin
 if NEW.owner_user_id is distinct from OLD.owner_user_id or NEW.kind is distinct from OLD.kind or NEW.mode is distinct from OLD.mode then
   update attendance_personal_grants set revoked_at=greatest(granted_at,clock_timestamp())
    where channel_id=OLD.id and revoked_at is null;
 end if;
 return NEW;
end $$;
create trigger fixture_personal_owner_change after update of owner_user_id,kind,mode on channels
 for each row execute function fixture_revoke_personal_on_owner_change();
