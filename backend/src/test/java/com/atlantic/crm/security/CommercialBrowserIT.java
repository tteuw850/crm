package com.atlantic.crm.security;

import com.atlantic.crm.CrmApplication;
import java.nio.file.*;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.junit.jupiter.api.Assertions.*;

/** Explicit opt-in IT (not part of Surefire default suite). Real browser, Next BFF, HTTP and disposable PG. */
@Testcontainers
@SpringBootTest(classes={CrmApplication.class,CommercialHttpPostgresTest.Beans.class},webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,
 properties={"crm.api.enabled=true","crm.auth.enabled=true","crm.identity.enabled=true","crm.commercial.enabled=true","crm.customer.enabled=true","crm.opportunity.enabled=true","crm.task.enabled=true","crm.importcsv.enabled=true","crm.visit.enabled=true","crm.aftersales.enabled=true","crm.aftersales.synthetic.enabled=true","crm.campaign.audience.enabled=true","crm.routing.admin.enabled=true","crm.commercial.read-workspaces.enabled=true","crm.api.browser-origin=http://localhost:3000","crm.api.dev-loopback=true","spring.flyway.enabled=false","spring.sql.init.mode=never"})
class CommercialBrowserIT extends CommercialHttpPostgresTest {
 @Test void customerPortfolioCreation()throws Exception{
   j.execute("""
     alter table customers add column kind text not null default 'PERSON',add column email text,add column document text,add column city text,add column uf text,add column version bigint not null default 0,add column created_at timestamptz not null default now(),add column updated_at timestamptz not null default now();
     create table customer_favorites(user_id uuid not null,customer_id uuid not null,created_at timestamptz not null,primary key(user_id,customer_id));
     create table customer_history(id uuid primary key,customer_id uuid not null references customers,version bigint not null,changed_fields text not null,actor_id uuid not null references users,occurred_at timestamptz not null,action text not null,unique(customer_id,version));
     """);
   try{
     String m=login("master"),s=login("supervisor"),i=login("internal"),e=login("external");
     var d=new java.util.HashMap<String,Object>(java.util.Map.of("kind","PERSON","name","Portfolio customer","phone","+12025550105","email","portfolio@example.test","ownerId",external,"teamId",B));
     assertEquals(401,req("POST","/api/v1/customers",null,null,JSON.writeValueAsString(d),"anon").statusCode());
     assertEquals(403,req("POST","/api/v1/customers",m,null,JSON.writeValueAsString(d),"csrf").statusCode());
     for(String session:java.util.List.of(s,i,e))assertEquals(403,mutate("POST","customers",session,d,"denied").statusCode());
     var invalid=new java.util.HashMap<>(d);invalid.put("teamId",A);assertEquals(404,mutate("POST","customers",m,invalid,"team").statusCode());
     invalid=new java.util.HashMap<>(d);invalid.remove("ownerId");invalid.remove("teamId");assertEquals(403,mutate("POST","customers",m,invalid,"missing").statusCode());
     var created=mutate("POST","customers",m,d,"create");assertEquals(201,created.statusCode(),created.body());String id=JSON.readTree(created.body()).get("id").asText();
     assertEquals(created.body(),mutate("POST","customers",m,d,"create").body());
     assertEquals(409,mutate("POST","customers",m,d,"duplicate").statusCode());
     assertEquals(200,get("customers/"+id,e).statusCode());assertEquals(404,get("customers/"+id,i).statusCode());assertEquals(404,get("customers/"+id,s).statusCode());
     assertEquals(external,j.queryForObject("select owner_user_id from customers where id=?",java.util.UUID.class,java.util.UUID.fromString(id)));
     assertEquals(master,j.queryForObject("select actor_id from customer_history where customer_id=?",java.util.UUID.class,java.util.UUID.fromString(id)));
     assertEquals(1,j.queryForObject("select count(*) from audit_events where target_type='CUSTOMER' and outcome='SUCCESS' and target_id=?",Integer.class,java.util.UUID.fromString(id)));
     var other=new java.util.HashMap<>(d);other.put("ownerId",internal);other.put("teamId",A);
     assertEquals(201,mutate("POST","customers",m,other,"different-portfolio").statusCode());
     assertEquals(409,mutate("POST","customers",m,other,"create").statusCode());
     j.update("insert into leads(id,team_id,assignee_id,name,phone,state,version,created_at,updated_at) values(?,?,?,?,?,'WAITING',0,?,?)",java.util.UUID.randomUUID(),A,internal,"Existing lead","+12025550106",ts(),ts());
     other.put("phone","+12025550106");other.remove("email");assertEquals(409,mutate("POST","customers",m,other,"lead-conflict").statusCode());
     assertEquals(200,get("commercial/assignees?module=customers",m).statusCode());assertEquals(403,get("commercial/assignees?module=customers",e).statusCode());
     j.update("update seller_profiles set active=false where user_id=?",external);assertEquals(404,mutate("POST","customers",m,d,"create").statusCode());
   }finally{j.execute("drop table customer_history; drop table customer_favorites; alter table customers drop column kind,drop column email,drop column document,drop column city,drop column uf,drop column version,drop column created_at,drop column updated_at");}
 }
 @Test void customerFormBrowser()throws Exception{
   j.execute("""
     alter table customers add column kind text not null default 'PERSON',add column email text,add column document text,add column city text,add column uf text,add column version bigint not null default 0,add column created_at timestamptz not null default now(),add column updated_at timestamptz not null default now();
     create table customer_favorites(user_id uuid not null,customer_id uuid not null,created_at timestamptz not null,primary key(user_id,customer_id));
     create table customer_history(id uuid primary key,customer_id uuid not null references customers,version bigint not null,changed_fields text not null,actor_id uuid not null references users,occurred_at timestamptz not null,action text not null,unique(customer_id,version));
     """);
   try{
     j.update("update customers set name='Synthetic Customer A',email='a@example.test' where id=?",CUSTOMER);
     j.update("update customers set name='Synthetic Customer B',email='b@example.test' where id=?",OTHER);
     var frontend=Path.of("..","frontend").toAbsolutePath().normalize();
     var log=Path.of("target","customer-browser-e2e.log").toAbsolutePath();
     assertTrue(Files.exists(frontend.resolve(".next/BUILD_ID")));
     var proc=new ProcessBuilder("node","features/commercial-live/browser-customer-e2e.mjs","http://127.0.0.1:"+port).directory(frontend.toFile()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
     int result;
     try{assertTrue(proc.waitFor(180,TimeUnit.SECONDS),"Browser timed out");result=proc.exitValue();assertTrue(result==0||result==2,()->{try{return Files.readString(log);}catch(Exception e){return "Browser log unavailable";}});}
     finally{if(proc.isAlive()){proc.descendants().forEach(ProcessHandle::destroy);proc.destroyForcibly();}}
     var id=j.queryForObject("select id from customers where name='Browser portfolio customer' and owner_user_id=? and team_id=?",java.util.UUID.class,external,B);
     assertNotNull(id);assertEquals(1,j.queryForObject("select count(*) from customer_history where customer_id=? and actor_id=? and action='CREATED'",Integer.class,id,master));
     assertEquals(1,j.queryForObject("select count(*) from audit_events where target_id=? and actor_user_id=? and target_type='CUSTOMER' and outcome='SUCCESS'",Integer.class,id,master));
     assertEquals(1,j.queryForObject("select count(*) from idempotency_records where principal_id=? and canonical_route='/api/v1/customers' and response_status=201",Integer.class,master));
     System.out.println("CUSTOMER BROWSER DATABASE ASSERTIONS PASS");assertEquals(0,result,"Browser cleanup failed");
   }finally{j.execute("drop table customer_history; drop table customer_favorites; alter table customers drop column kind,drop column email,drop column document,drop column city,drop column uf,drop column version,drop column created_at,drop column updated_at");}
 }
 @Test void browserToDatabase() throws Exception {
   j.execute("""
    alter table customers add column kind text not null default 'PERSON',add column email text,add column document text,add column city text,add column uf text,add column version bigint not null default 0,add column created_at timestamptz not null default now(),add column updated_at timestamptz not null default now();
    create table customer_favorites(user_id uuid not null,customer_id uuid not null,created_at timestamptz not null,primary key(user_id,customer_id));
    """);
   try {
     j.update("update customers set name='Synthetic Customer A',email='a@example.test' where id=?",CUSTOMER);
     j.update("update customers set name='Synthetic Customer B',email='b@example.test' where id=?",OTHER);
     for(var team:java.util.List.of(A,B)){var c=java.util.UUID.randomUUID();var ep=java.util.UUID.randomUUID();j.update("insert into routing_cycles values(?,?,?,\'ESCALATED\',null)",c,ep,team);j.update("insert into routing_alerts values(?,?,?,?)",c,ep,team,ts());}
     var frontend=Path.of("..","frontend").toAbsolutePath().normalize();
     assertTrue(Files.exists(frontend.resolve(".next/BUILD_ID")));
     var proc=new ProcessBuilder("node","features/commercial-live/browser-e2e.mjs","http://127.0.0.1:"+port)
       .directory(frontend.toFile()).redirectErrorStream(true).redirectOutput(Path.of("target","commercial-browser-e2e.log").toFile()).start();
     int browserExit;
     try{assertTrue(proc.waitFor(360,TimeUnit.SECONDS),"Browser test timed out");browserExit=proc.exitValue();assertTrue(browserExit==0||browserExit==2,()->{try{return Files.readString(Path.of("target","commercial-browser-e2e.log"));}catch(java.io.IOException e){return "Browser log unavailable";}});}
     finally{if(proc.isAlive()){proc.descendants().forEach(ProcessHandle::destroy);proc.destroyForcibly();}}
     assertEquals(1,j.queryForObject("select count(*) from opportunities where title='Browser synthetic opportunity' and stage='QUALIFICATION' and outcome='LOST' and loss_reason is null",Integer.class));
     assertEquals(4,j.queryForObject("select count(*) from opportunity_stage_history h join opportunities o on o.id=h.opportunity_id where o.title='Browser synthetic opportunity'",Integer.class));
     assertEquals(1,j.queryForObject("select count(*) from tasks where title='Browser synthetic task' and status='COMPLETED'",Integer.class));
     assertEquals(2,j.queryForObject("select count(*) from task_history h join tasks t on t.id=h.task_id where t.title='Browser synthetic task'",Integer.class));
     assertEquals(1,j.queryForObject("select count(*) from opportunities where title='Browser win edited' and outcome='WON' and assignee_id=?",Integer.class,internal));
     assertEquals(1,j.queryForObject("select count(*) from tasks where title='Browser cancel edited' and status='CANCELLED' and assignee_id=?",Integer.class,sup));
     assertEquals(1,j.queryForObject("select count(*) from commercial_visits where notes='Browser synthetic visit' and version=1 and assignee_id=? and customer_id=? and starts_at=? and state='SCHEDULED'",Integer.class,external,OTHER,java.sql.Timestamp.from(java.time.Instant.parse("2026-11-30T18:00:00Z"))));
     System.out.println("VISIT_DATABASE_PROOF version=1 customer=B startsAt=2026-11-30T18:00:00Z");
     assertEquals(1,j.queryForObject("select count(*) from leads where name='Browser import' and assignee_id=?",Integer.class,internal));
     assertEquals(1,j.queryForObject("select count(*) from importcsv_portfolio_rows",Integer.class));
     assertEquals(7,j.queryForObject("select count(*) from audit_events where target_type='OPPORTUNITY' and outcome='SUCCESS'",Integer.class));
     assertEquals(5,j.queryForObject("select count(*) from audit_events where target_type='TASK' and outcome='SUCCESS'",Integer.class));
     assertEquals(2,j.queryForObject("select count(*) from audit_events where target_type='VISIT' and outcome='SUCCESS'",Integer.class));
     assertEquals(1,j.queryForObject("select count(*) from aftersales_cases where title='Browser synthetic aftersales' and state='IN_PROGRESS' and owner_id=?",Integer.class,external));
     assertEquals(2,j.queryForObject("select count(*) from audit_events where target_type='AFTERSALES' and outcome='SUCCESS'",Integer.class));
     assertEquals(1,j.queryForObject("select count(*) from internal_notices where title='Synthetic browser notice'",Integer.class));
     assertEquals(1,j.queryForObject("select count(*) from audit_events where action='NOTICE_PUBLISH' and outcome='SUCCESS'",Integer.class));
     assertEquals(1,j.queryForObject("select count(*) from commercial_campaign_opportunities l join commercial_campaigns c on c.id=l.campaign_id join opportunities o on o.id=l.opportunity_id where c.title='Browser synthetic campaign' and o.outcome='WON'",Integer.class));
     assertEquals(2,j.queryForObject("select count(*) from audit_events where target_type='CAMPAIGN' and outcome='SUCCESS'",Integer.class));
     assertEquals(1,j.queryForObject("select count(*) from routing_calendar_settings where version=1 and holidays='2026-12-07'",Integer.class));
     assertEquals(1,j.queryForObject("select count(*) from audit_events where target_type='ROUTING_CALENDAR' and outcome='SUCCESS'",Integer.class));
     System.out.println("BROWSER DATABASE ASSERTIONS PASS");assertEquals(0,browserExit,"Browser scenario and DB passed but profile cleanup failed");
   }finally{j.execute("drop table customer_favorites; alter table customers drop column kind,drop column email,drop column document,drop column city,drop column uf,drop column version,drop column created_at,drop column updated_at");}
 }

 @Test void workspaceBrowserToDatabase()throws Exception{
   workspaceGrants();
   for(String c:java.util.List.of("identity.user.read","identity.team.read","identity.role.read","identity.seller.read"))grantWorkspace(c,"MASTER");
   j.execute("""
     alter table customers add column kind text not null default 'PERSON',add column email text,add column document text,add column city text,add column uf text,add column version bigint not null default 0,add column created_at timestamptz not null default now(),add column updated_at timestamptz not null default now();
     create table customer_favorites(user_id uuid not null,customer_id uuid not null,created_at timestamptz not null,primary key(user_id,customer_id));
     create table customer_history(id uuid primary key,customer_id uuid not null references customers,version bigint not null,changed_fields text not null,actor_id uuid not null references users,occurred_at timestamptz not null,action text not null,unique(customer_id,version));
     """);
   try{
    j.update("update customers set name='Synthetic Customer A',email='a@example.test' where id=?",CUSTOMER);
    j.update("update customers set name='Synthetic Customer B',email='b@example.test' where id=?",OTHER);
    var id=waitingLead(B,"+12025550199");j.update("update leads set name='Synthetic workspace lead' where id=?",id);
    var frontend=Path.of("..","frontend").toAbsolutePath().normalize();
    var log=Path.of("target","workspaces-browser-e2e.log").toAbsolutePath();
    assertTrue(Files.exists(frontend.resolve(".next/BUILD_ID")));
    var proc=new ProcessBuilder("node","features/commercial-live/browser-workspaces-e2e.mjs","http://127.0.0.1:"+port).directory(frontend.toFile()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
    int result;
    try{assertTrue(proc.waitFor(240,TimeUnit.SECONDS),"Browser timed out");result=proc.exitValue();assertTrue(result==0||result==2,()->{try{return Files.readString(log);}catch(Exception e){return "Browser log unavailable";}});}
    finally{if(proc.isAlive()){proc.descendants().forEach(ProcessHandle::destroy);proc.destroyForcibly();}}
    var equipment=j.queryForObject("select id from equipment where customer_id=? and model='Browser workspace edited' and serial='BROWSER-S-002' and version=1",java.util.UUID.class,CUSTOMER);
    assertNotNull(equipment);
    assertEquals(2,j.queryForObject("select count(*) from equipment_history where equipment_id=? and actor_id=?",Integer.class,equipment,master));
    assertEquals(1,j.queryForObject("select count(*) from equipment_history where equipment_id=? and before_model='Browser workspace drone' and after_model='Browser workspace edited' and before_serial='BROWSER-S-001' and after_serial='BROWSER-S-002'",Integer.class,equipment));
    assertEquals(1,j.queryForObject("select count(*) from leads where id=? and assignee_id=? and team_id=? and classification='HOT' and state='WAITING' and version=3",Integer.class,id,internal,A));
    assertEquals(3,j.queryForObject("select count(*) from lead_change_history where lead_id=? and actor_id=?",Integer.class,id,master));
    assertEquals(5,j.queryForObject("select count(*) from audit_events where target_type in ('EQUIPMENT','LEAD') and outcome='SUCCESS' and actor_user_id=?",Integer.class,master));
    System.out.println("WORKSPACE_BROWSER_DATABASE_ASSERTIONS_PASS");assertEquals(0,result,"Browser cleanup failed");
   }finally{j.execute("drop table customer_history; drop table customer_favorites; alter table customers drop column kind,drop column email,drop column document,drop column city,drop column uf,drop column version,drop column created_at,drop column updated_at");}
 }}

