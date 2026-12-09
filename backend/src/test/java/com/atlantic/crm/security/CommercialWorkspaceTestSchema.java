package com.atlantic.crm.security;
import org.springframework.jdbc.core.JdbcTemplate;
/** Disposable HTTP tests and named local demo only. Never a production migration. */
final class CommercialWorkspaceTestSchema {
 static void create(JdbcTemplate j){
  j.execute("""
create table if not exists equipment(id uuid primary key,customer_id uuid not null references customers,model varchar(120) not null,serial varchar(128),created_at timestamptz not null,version bigint not null default 0 check(version>=0));
alter table leads add column if not exists classification varchar(64);
create table if not exists equipment_history(id uuid primary key,equipment_id uuid not null references equipment,version bigint not null,action text not null,before_model varchar(120),before_serial varchar(128),after_model varchar(120) not null,after_serial varchar(128),actor_id uuid not null references users,occurred_at timestamptz not null,unique(equipment_id,version));
create table if not exists lead_change_history(id uuid primary key,lead_id uuid not null references leads,version bigint not null,action text not null,before_assignee uuid references users,after_assignee uuid references users,before_team uuid not null references teams,after_team uuid not null references teams,before_classification varchar(64),after_classification varchar(64),actor_id uuid not null references users,occurred_at timestamptz not null,unique(lead_id,version));
  """);
 }
}
