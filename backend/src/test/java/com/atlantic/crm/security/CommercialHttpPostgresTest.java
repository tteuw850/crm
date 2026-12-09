package com.atlantic.crm.security;

import com.atlantic.crm.CrmApplication;
import com.atlantic.crm.auth.Argon2idPasswords;
import com.atlantic.crm.bling.*;
import java.net.URI;
import java.net.http.*;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
@SpringBootTest(classes={CrmApplication.class,CommercialHttpPostgresTest.Beans.class},webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,
 properties={"crm.api.enabled=true","crm.auth.enabled=true","crm.identity.enabled=true","crm.commercial.enabled=true","crm.opportunity.enabled=true","crm.task.enabled=true","crm.importcsv.enabled=true","crm.visit.enabled=true","crm.aftersales.enabled=true","crm.aftersales.synthetic.enabled=true","crm.campaign.audience.enabled=true","crm.routing.admin.enabled=true","crm.commercial.read-workspaces.enabled=true","crm.api.browser-origin=http://localhost:3000","crm.api.dev-loopback=true","spring.flyway.enabled=false","spring.sql.init.mode=never"})
class CommercialHttpPostgresTest {
 @Container static final PostgreSQLContainer DB=new PostgreSQLContainer("postgres:17-alpine").withDatabaseName("commercial_http_test");
 static final Instant NOW=Instant.parse("2026-11-30T13:00:00Z");
 static final java.util.concurrent.atomic.AtomicReference<Instant> RATE_NOW=new java.util.concurrent.atomic.AtomicReference<>(NOW);
 static final String ORIGIN="http://localhost:3000",PASSWORD="Synthetic-Commercial-Test-Password";
 static final UUID A=UUID.randomUUID(),B=UUID.randomUUID(),CUSTOMER=UUID.randomUUID(),OTHER=UUID.randomUUID();
 static final UUID SALE_A=UUID.randomUUID(),SALE_B=UUID.randomUUID();
 static final JsonMapper JSON=JsonMapper.builder().build();
 static final HttpClient HTTP=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
 @DynamicPropertySource static void keys(DynamicPropertyRegistry r){
   for(String k:List.of("csrf","rate","cursor")){byte[] b=new byte[32];new java.security.SecureRandom().nextBytes(b);String v=Base64.getEncoder().encodeToString(b);r.add("crm.api."+k+"-key",()->v);}
   byte[] key=new byte[32];new java.security.SecureRandom().nextBytes(key);String encoded=Base64.getEncoder().encodeToString(key);r.add("crm.importcsv.preview-key",()->encoded);
 }
 @TestConfiguration(proxyBeanMethods=false) static class Beans{
   @Bean DataSource dataSource(){
      if(!DB.isRunning()||DB.getMappedPort(5432)==5434||!DB.getJdbcUrl().split("[?]",2)[0].endsWith("/commercial_http_test"))throw new IllegalStateException("Disposable database required");
      var ds=new DriverManagerDataSource(DB.getJdbcUrl(),DB.getUsername(),DB.getPassword());A108TestSchema.create(ds);
      new JdbcTemplate(ds).execute("""
       create table customers(id uuid primary key,owner_user_id uuid not null references users,team_id uuid not null references teams,active boolean not null,phone varchar(16),name varchar(120) not null default 'Synthetic');
       create table synthetic_confirmed_sales(id uuid primary key,customer_id uuid not null references customers,owner_id uuid not null references users,team_id uuid not null references teams,confirmed boolean not null,order_reference varchar(120));
       create table aftersales_cases(id uuid primary key,sale_id uuid not null references synthetic_confirmed_sales,customer_id uuid not null references customers,owner_id uuid not null references users,team_id uuid not null references teams,responsible_id uuid not null references users,order_reference varchar(120),title varchar(120) not null,state text not null check(state in ('PENDING','IN_PROGRESS','COMPLETED')),carrier varchar(120),tracking_code varchar(120),tracking_status varchar(64),version bigint not null check(version>=0),created_at timestamptz not null,updated_at timestamptz not null,check(order_reference is not null or (carrier is null and tracking_code is null and tracking_status is null)));
       create table aftersales_history(id uuid primary key,case_id uuid not null references aftersales_cases,version bigint not null,action text not null,from_state text,to_state text not null,responsible_id uuid not null references users,tracking_status varchar(64),actor_id uuid not null references users,occurred_at timestamptz not null,unique(case_id,version));
       create table routing_calendar_settings(singleton boolean primary key check(singleton),version bigint not null check(version>=0),holidays text not null);
       create table routing_cycles(conversation_id uuid not null,episode_id uuid not null,team_id uuid not null references teams,state text not null,next_check_at timestamptz,primary key(conversation_id,episode_id),unique(conversation_id,episode_id,team_id));
       create table routing_alerts(conversation_id uuid not null,episode_id uuid not null,team_id uuid not null,created_at timestamptz not null,primary key(conversation_id,episode_id),foreign key(conversation_id,episode_id,team_id) references routing_cycles(conversation_id,episode_id,team_id));
       create extension if not exists btree_gist;
       create table commercial_visits(id uuid primary key,customer_id uuid not null references customers,assignee_id uuid not null references users,team_id uuid not null references teams,starts_at timestamptz not null,ends_at timestamptz not null,duration_minutes integer not null check(duration_minutes between 1 and 1440),notes varchar(4000),state text not null check(state in ('SCHEDULED','COMPLETED','CANCELLED','NO_SHOW')),version bigint not null check(version>=0),created_at timestamptz not null,updated_at timestamptz not null,check(ends_at=starts_at+duration_minutes*interval '1 minute'),exclude using gist(assignee_id with =,tstzrange(starts_at,ends_at,'[)') with &&) where(state='SCHEDULED'));
       create table commercial_visit_history(id uuid primary key,visit_id uuid not null references commercial_visits,version bigint not null,action text not null,old_start timestamptz,new_start timestamptz not null,old_duration integer,new_duration integer not null,old_state text,new_state text not null,actor_id uuid not null references users,occurred_at timestamptz not null,unique(visit_id,version));
       create table internal_notices(id uuid primary key,actor_id uuid not null references users,command_id uuid not null,title text not null,content text not null,audience text not null check(audience in ('GLOBAL','TEAMS')),valid_from timestamptz not null,valid_until timestamptz not null,created_at timestamptz not null,unique(actor_id,command_id),check(valid_until>valid_from));
       create table internal_notice_teams(notice_id uuid not null references internal_notices,team_id uuid not null references teams,primary key(notice_id,team_id));
       create table leads(id uuid primary key,team_id uuid not null references teams,assignee_id uuid references users,customer_id uuid references customers,name varchar(120) not null,phone varchar(16) not null,email varchar(254),interest varchar(120),origin varchar(120),state text not null check(state in ('WAITING','IN_PROGRESS','FINISHED')),version bigint not null,created_at timestamptz not null,updated_at timestamptz not null);
       create table importcsv_portfolio_rows(team_id uuid not null references teams,owner_user_id uuid not null references users,principal_id uuid not null references users,phone varchar(16) not null,row_hash char(64) not null,lead_id uuid not null unique references leads,batch_id uuid not null,created_at timestamptz not null,primary key(team_id,owner_user_id,phone));
       create table opportunities(id uuid primary key,title varchar(120) not null,stage varchar(64) not null check(stage in ('QUALIFICATION','NEEDS_ASSESSMENT','PROPOSAL_SENT','NEGOTIATION')),outcome text not null,loss_reason varchar(64),assignee_id uuid not null references users,team_id uuid not null references teams,customer_id uuid references customers,lead_id uuid references leads,estimated_value numeric(18,2),expected_close_date date,next_action varchar(240),next_action_date date,version bigint not null check(version>=0),created_at timestamptz not null,updated_at timestamptz not null,closed_at timestamptz,
       check((outcome='OPEN' and closed_at is null and loss_reason is null) or (outcome='WON' and closed_at is not null and loss_reason is null) or (outcome='LOST' and closed_at is not null)));
       create table opportunity_stage_history(id uuid primary key,opportunity_id uuid not null references opportunities,version bigint not null,from_stage varchar(64),to_stage varchar(64) not null,from_outcome text,to_outcome text not null,loss_reason varchar(64),actor_id uuid not null references users,occurred_at timestamptz not null,unique(opportunity_id,version));
       create table commercial_campaigns(id uuid primary key,title varchar(120) not null,description varchar(4000),starts_on date not null,ends_on date not null,audience text not null check(audience in ('GLOBAL','TEAMS')),version bigint not null check(version>=0),created_by uuid not null references users,created_at timestamptz not null,updated_at timestamptz not null,check(ends_on>=starts_on));
       create table commercial_campaign_teams(campaign_id uuid not null references commercial_campaigns,team_id uuid not null references teams,primary key(campaign_id,team_id));
       create table commercial_campaign_opportunities(campaign_id uuid not null references commercial_campaigns,opportunity_id uuid not null references opportunities,actor_id uuid not null references users,linked_at timestamptz not null,primary key(campaign_id,opportunity_id));
       create table tasks(id uuid primary key,title varchar(120) not null,description varchar(4000),assignee_id uuid not null references users,team_id uuid not null references teams,priority text not null check(priority in ('NORMAL','URGENT')),due_at timestamptz not null,status text not null check(status in ('OPEN','COMPLETED','CANCELLED')),customer_id uuid references customers,version bigint not null check(version>=0),created_at timestamptz not null,updated_at timestamptz not null);
       create table task_history(id uuid primary key,task_id uuid not null references tasks,version bigint not null,changed_fields text not null,actor_id uuid not null references users,occurred_at timestamptz not null,action text not null,unique(task_id,version));

       """);CommercialWorkspaceTestSchema.create(new JdbcTemplate(ds));return ds;
   }
   @Bean @Primary Clock clock(){return Clock.fixed(NOW,ZoneOffset.UTC);}
   @Bean @Primary com.atlantic.crm.auth.AuthRateLimiter testRateLimiter(){
      byte[] key=new byte[32];new java.security.SecureRandom().nextBytes(key);
      Clock rateClock=new Clock(){
        public ZoneId getZone(){return ZoneOffset.UTC;}
        public Clock withZone(ZoneId zone){return Clock.fixed(instant(),zone);}
        public Instant instant(){return RATE_NOW.get();}
      };
      return new com.atlantic.crm.auth.AuthRateLimiter(rateClock,key);
   }
 }
 @Autowired JdbcTemplate j;@Autowired Argon2idPasswords passwords;@LocalServerPort int port;
 UUID master,sup,internal,external;
 @BeforeEach void reset(){
   RATE_NOW.updateAndGet(t->t.plusSeconds(900));
   j.execute("truncate equipment_history,equipment,lead_change_history,routing_alerts,routing_cycles,routing_calendar_settings,commercial_campaign_opportunities,commercial_campaign_teams,commercial_campaigns,aftersales_history,aftersales_cases,synthetic_confirmed_sales,commercial_visit_history,commercial_visits,importcsv_portfolio_rows,task_history,tasks,opportunity_stage_history,opportunities,leads,internal_notice_teams,internal_notices,customers,audit_events,idempotency_records,sessions,team_members,seller_profiles,user_roles,role_permissions,permissions,teams,roles,users");
   j.update("insert into routing_calendar_settings values(true,0,'')");
   for(String role:List.of("MASTER","SUPERVISOR","SELLER_INTERNAL","SELLER_EXTERNAL"))j.update("insert into roles values (?,?,?,true,0,?,?)",UUID.randomUUID(),role,role,ts(),ts());
   for(UUID team:List.of(A,B))j.update("insert into teams values (?, 'Synthetic',true,0,?,?)",team,ts(),ts());
   String hash=passwords.encode(PASSWORD);
   master=user("master","MASTER",A,hash);sup=user("supervisor","SUPERVISOR",A,hash);internal=user("internal","SELLER_INTERNAL",A,hash);external=user("external","SELLER_EXTERNAL",B,hash);
   j.update("insert into seller_profiles values(?,?,'INTERNAL',true,'PARTICIPATING',null,0,?,?),(?,?,'EXTERNAL',true,'PAUSED',null,0,?,?)",UUID.randomUUID(),internal,ts(),ts(),UUID.randomUUID(),external,ts(),ts());
   for(String cap:List.of("opportunity.read","opportunity.create","opportunity.update","opportunity.link","opportunity.stage.change","opportunity.outcome.change","opportunity.history.read","opportunity.assign","task.read","task.create","task.update","task.complete","task.cancel","task.history.read","task.assign","task.customer.link","customer.read","customer.create","customer.purchase.read","notice.read","notice.publish","notice.publish.global","notice.publish.team","notice.history.read","campaign.read","campaign.create","campaign.update","campaign.publish.global","campaign.opportunity.link","campaign.conversion.read","sale.read","aftersales.read","aftersales.create","aftersales.update","aftersales.state.change","aftersales.tracking.update","aftersales.history.read","aftersales.assign","visit.read","visit.create","visit.update","visit.cancel","visit.assign","importcsv.preview","importcsv.commit","lead.create","lead.queue.read","routing.participate","routing.calendar.manage","alert.read")){
     UUID p=UUID.randomUUID();j.update("insert into permissions values (?,?,?)",p,cap,cap);
     // Deliberately over-grant all roles: approved ceiling must still deny escalation.
     j.update("insert into role_permissions select gen_random_uuid(),id,?,?,null from roles",p,ts());
   }
   j.update("insert into customers(id,owner_user_id,team_id,active) values (?,?,?,true),(?,?,?,true)",CUSTOMER,internal,A,OTHER,external,B);
   j.update("insert into synthetic_confirmed_sales values(?,?,?,?,true,?),(?,?,?,?,true,?)",SALE_A,CUSTOMER,internal,A,"SYNTHETIC-A",SALE_B,OTHER,external,B,"SYNTHETIC-B");
 }
 Timestamp ts(){return Timestamp.from(NOW);}
 UUID user(String name,String role,UUID team,String hash){
   UUID id=UUID.randomUUID();String mail=name+"@example.test";
   j.update("insert into users values (?,?,?,?,?,?,0,0,?,?,null)",id,name,mail,mail,hash,"ACTIVE",ts(),ts());
   j.update("insert into user_roles values (?,?,(select id from roles where code=?),?,null,null,null)",UUID.randomUUID(),id,role,ts());
   j.update("insert into team_members values (?,?,?,?,null,null)",UUID.randomUUID(),team,id,ts());return id;
 }
 HttpResponse<String> req(String method,String path,String cookie,String csrf,String body,String key)throws Exception{
   var b=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path)).timeout(Duration.ofSeconds(20));
   if(cookie!=null)b.header("Cookie",cookie);
   if(csrf!=null)b.header("X-CSRF-Token",csrf);
   if(!method.equals("GET"))b.header("Origin",ORIGIN);
   if(key!=null)b.header("Idempotency-Key",key);
   if(body!=null)b.header("Content-Type","application/json");
   return HTTP.send(b.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());
 }
 String cookie(HttpResponse<String> r,String name){return r.headers().allValues("Set-Cookie").stream().filter(x->x.startsWith(name+"=")).findFirst().orElseThrow().split(";",2)[0];}
 String login(String name)throws Exception{
   var pre=req("GET","/api/v1/auth/csrf",null,null,null,null);
   var response=req("POST","/api/v1/auth/login",cookie(pre,"crm_dev_pre"),JSON.readTree(pre.body()).get("csrfToken").asText(),JSON.writeValueAsString(Map.of("email",name+"@example.test","password",PASSWORD)),null);
   assertEquals(200,response.statusCode());return cookie(response,"crm_dev_session");
 }
 String csrf(String session)throws Exception{return JSON.readTree(req("GET","/api/v1/auth/csrf",session,null,null,null).body()).get("csrfToken").asText();}
 HttpResponse<String> get(String path,String session)throws Exception{return req("GET","/api/v1/"+path,session,null,null,null);}
 String draft(String title,String audience,List<UUID> teams){return JSON.writeValueAsString(Map.of("title",title,"content","Synthetic text","audience",audience,"teamIds",teams,"validFrom",NOW.toString(),"validUntil",NOW.plusSeconds(600).toString()));}
 HttpResponse<String> publish(String session,String body,String key)throws Exception{return req("POST","/api/v1/notices",session,csrf(session),body,key);}
 @Test void purchaseEnforcesPortfolioTeamAndGlobalWithFakeStatus()throws Exception{
   String m=login("master"),s=login("supervisor"),i=login("internal"),e=login("external");
   assertEquals(401,get("customers/"+CUSTOMER+"/last-purchase",null).statusCode());
   for(String session:List.of(m,s,i)){
     var r=get("customers/"+CUSTOMER+"/last-purchase",session);assertEquals(200,r.statusCode());assertEquals("FAKE",JSON.readTree(r.body()).get("quality").asText());assertEquals("UNMAPPED",JSON.readTree(r.body()).get("status").asText());
   }
   assertEquals(404,get("customers/"+CUSTOMER+"/last-purchase",e).statusCode());
   assertEquals(404,get("customers/"+OTHER+"/last-purchase",s).statusCode());
   assertEquals(404,get("customers/"+OTHER+"/last-purchase",i).statusCode());
   assertEquals(200,get("customers/"+OTHER+"/last-purchase",e).statusCode());
   j.update("update role_permissions set revoked_at=? where permission_id=(select id from permissions where code='customer.purchase.read') and role_id=(select id from roles where code='MASTER')",ts());
   assertEquals(404,get("customers/"+OTHER+"/last-purchase",m).statusCode());
 }
 @Test void noticesUseActualSessionCsrfScopeReplayAndMasterHistory()throws Exception{
   String m=login("master"),s=login("supervisor"),e=login("external");
   String key=UUID.randomUUID().toString(),body=draft("Team A","TEAMS",List.of(A));
   assertEquals(403,req("POST","/api/v1/notices",m,null,body,key).statusCode());
   assertEquals(403,publish(s,body,key).statusCode());
   var first=publish(m,body,key);assertEquals(201,first.statusCode());
   assertEquals(first.body(),publish(m,body,key).body());
   assertEquals(409,publish(m,draft("Changed","TEAMS",List.of(A)),key).statusCode());
   assertEquals(201,publish(m,draft("Global","GLOBAL",List.of()),UUID.randomUUID().toString()).statusCode());
   assertEquals(2,JSON.readTree(get("notices",s).body()).get("items").size());
   var externalPage=get("notices",e);assertEquals(200,externalPage.statusCode());assertFalse(externalPage.body().contains("Team A"));
   assertEquals(403,get("notices/history",s).statusCode());
   assertEquals(200,get("notices/history",m).statusCode());
   assertEquals(2,j.queryForObject("select count(*) from internal_notices",Integer.class));
   assertEquals(2,j.queryForObject("select count(*) from audit_events where action='NOTICE_PUBLISH' and outcome='SUCCESS'",Integer.class));
   j.update("update internal_notices set valid_from=?,valid_until=?",Timestamp.from(NOW.minusSeconds(2)),ts());
   assertEquals(0,JSON.readTree(get("notices",m).body()).get("items").size());
   assertEquals(2,JSON.readTree(get("notices/history",m).body()).get("items").size());
 }
 @Test void funnelHttpLifecycleScopeAndReplay()throws Exception{
   String m=login("master"),s=login("supervisor"),i=login("internal"),e=login("external");
   var a=Map.of("title","Synthetic opportunity A","stage","QUALIFICATION","customerId",CUSTOMER);
   assertEquals(401,get("opportunities",null).statusCode());
   assertEquals(403,req("POST","/api/v1/opportunities",i,null,JSON.writeValueAsString(a),"csrf").statusCode());
   assertEquals(403,mutate("POST","opportunities",i,Map.of("title","Invalid","stage","A"),"invalid").statusCode());
   var created=mutate("POST","opportunities",i,a,"create-a");assertEquals(201,created.statusCode(),created.body());
   String id=JSON.readTree(created.body()).get("id").asText();
   assertEquals(created.body(),mutate("POST","opportunities",i,a,"create-a").body());
   assertEquals(409,mutate("POST","opportunities",i,Map.of("title","changed","stage","QUALIFICATION"),"create-a").statusCode());
   var b=mutate("POST","opportunities",m,Map.of("title","Synthetic opportunity B","stage","QUALIFICATION","assigneeId",external,"customerId",OTHER),"master-b");
   assertEquals(201,b.statusCode(),b.body());String other=JSON.readTree(b.body()).get("id").asText();
   assertEquals(B.toString(),JSON.readTree(get("opportunities/"+other,m).body()).get("teamId").asText());
   assertEquals(404,get("opportunities/"+other,s).statusCode());assertEquals(404,get("opportunities/"+id,e).statusCode());
   assertEquals(403,mutate("PUT","opportunities/"+id+"/assignee",i,Map.of("expectedVersion",0,"assigneeId",external),"assign").statusCode());
   assertEquals(404,mutate("PUT","opportunities/"+id+"/assignee",s,Map.of("expectedVersion",0,"assigneeId",external),"assign").statusCode());
   assertEquals(200,mutate("PATCH","opportunities/"+id,i,Map.of("expectedVersion",0,"title","Edited opportunity"),"edit").statusCode());
   var move=Map.of("expectedVersion",1,"fromStage","QUALIFICATION","toStage","NEEDS_ASSESSMENT");
   assertEquals(200,mutate("PUT","opportunities/"+id+"/stage",i,move,"advance").statusCode());
   assertEquals(409,mutate("PUT","opportunities/"+id+"/stage",i,move,"stale").statusCode());
   assertEquals(200,mutate("PUT","opportunities/"+id+"/stage",i,Map.of("expectedVersion",2,"fromStage","NEEDS_ASSESSMENT","toStage","QUALIFICATION"),"return").statusCode());
   assertEquals(200,mutate("PUT","opportunities/"+id+"/outcome",i,Map.of("expectedVersion",3,"fromStage","QUALIFICATION","outcome","LOST"),"lost").statusCode());
   var v=JSON.readTree(get("opportunities/"+id,i).body());assertEquals("LOST",v.get("outcome").asText());assertEquals("QUALIFICATION",v.get("stage").asText());assertTrue(v.get("lossReason").isNull());
   assertEquals(409,mutate("PATCH","opportunities/"+id,i,Map.of("expectedVersion",4,"title","Forbidden terminal edit"),"terminal").statusCode());
   assertEquals(4,JSON.readTree(get("opportunities/"+id+"/history",i).body()).get("items").size());
   assertEquals(404,get("opportunities/"+id+"/history",e).statusCode());
   j.update("update role_permissions set revoked_at=? where role_id=(select id from roles where code='MASTER') and permission_id=(select id from permissions where code='opportunity.read')",ts());
   assertEquals(403,get("opportunities",m).statusCode());
 }
 @Test void tasksHttpLifecycleScopeOverdueAndAudit()throws Exception{
   String m=login("master"),s=login("supervisor"),i=login("internal"),e=login("external");
   var d=new HashMap<String,Object>();d.put("title","Synthetic task");d.put("description","Fixture");d.put("assigneeId",external);d.put("priority","URGENT");d.put("dueAt",NOW.minusSeconds(60).toString());d.put("customerId",OTHER);
   assertEquals(403,mutate("POST","tasks",i,d,"foreign").statusCode());
   assertEquals(404,mutate("POST","tasks",s,d,"foreign").statusCode());
   var r=mutate("POST","tasks",m,d,"master-task");assertEquals(201,r.statusCode(),r.body());
   assertEquals(r.body(),mutate("POST","tasks",m,d,"master-task").body());
   String id=JSON.readTree(r.body()).get("id").asText();assertEquals(404,get("tasks/"+id,s).statusCode());
   assertEquals(404,get("tasks/"+id,i).statusCode());assertTrue(JSON.readTree(get("tasks/"+id,e).body()).get("overdue").asBoolean());
   assertEquals(1,JSON.readTree(get("tasks?overdue=true&priority=URGENT",e).body()).get("items").size());
   d.put("expectedVersion",0);d.put("title","Updated task");d.put("dueAt",NOW.plusSeconds(600).toString());
   assertEquals(200,mutate("PUT","tasks/"+id,e,d,"edit").statusCode());
   assertEquals(409,mutate("PUT","tasks/"+id,e,d,"stale").statusCode());
   assertEquals(200,mutate("POST","tasks/"+id+"/complete",e,Map.of("expectedVersion",1),"done").statusCode());
   assertEquals(409,mutate("POST","tasks/"+id+"/cancel",e,Map.of("expectedVersion",2),"cancel").statusCode());
   assertEquals(3,JSON.readTree(get("tasks/"+id+"/history",e).body()).get("items").size());
   assertEquals(3,j.queryForObject("select count(*) from audit_events where target_type='TASK' and outcome='SUCCESS' and target_id=?",Integer.class,UUID.fromString(id)));
   assertEquals(404,get("tasks/"+id+"/history",s).statusCode());
 }
 HttpResponse<String> mutate(String method,String path,String session,Map<String,?> body,String key)throws Exception{
   return req(method,"/api/v1/"+path,session,csrf(session),JSON.writeValueAsString(body),key);
 }
 @Test void importPortfolioHttpAndDedupAcrossActors()throws Exception{
   String m=login("master"),s=login("supervisor"),i=login("internal"),e=login("external");
   String csv="name,phone\nSynthetic import,+5537999991234\n";
   var input=Map.of("csv",csv,"ownerId",internal);
   assertEquals(401,req("POST","/api/v1/lead-imports/preview",null,null,JSON.writeValueAsString(input),null).statusCode());
   assertEquals(403,mutate("POST","lead-imports/preview",i,input,"no").statusCode());
   assertEquals(403,mutate("POST","lead-imports/preview",e,input,"no").statusCode());
   assertEquals(404,mutate("POST","lead-imports/preview",s,Map.of("csv",csv,"ownerId",external),"outside").statusCode());
   assertEquals(400,mutate("POST","lead-imports/preview",m,Map.of("csv",csv),"missing").statusCode());
   var p=mutate("POST","lead-imports/preview",s,input,"preview");assertEquals(200,p.statusCode(),p.body());
   var preview=JSON.readTree(p.body());assertEquals(1,preview.get("ready").asInt());assertEquals(0,j.queryForObject("select count(*) from leads",Integer.class));
   var commit=Map.of("csv",csv,"ownerId",internal,"token",preview.get("token").asText());
   assertEquals(409,mutate("POST","lead-imports",m,commit,"wrong-actor").statusCode());
   var r=mutate("POST","lead-imports",s,commit,"commit");assertEquals(201,r.statusCode(),r.body());
   assertEquals(r.body(),mutate("POST","lead-imports",s,commit,"commit").body());
   assertEquals(1,j.queryForObject("select count(*) from leads where assignee_id=? and team_id=? and state='WAITING'",Integer.class,internal,A));
   var again=JSON.readTree(mutate("POST","lead-imports/preview",m,input,"again").body());assertEquals(1,again.get("duplicates").asInt());
   var another=JSON.readTree(mutate("POST","lead-imports/preview",m,Map.of("csv",csv,"ownerId",external),"another").body());assertEquals(1,another.get("ready").asInt());
   var changed=JSON.readTree(mutate("POST","lead-imports/preview",m,Map.of("csv",csv.replace("Synthetic import","Changed"),"ownerId",internal),"changed").body());assertEquals(1,changed.get("blocked").asInt());
   j.update("update customers set phone='+12025550101' where id=?",CUSTOMER);
   var existing=JSON.readTree(mutate("POST","lead-imports/preview",s,Map.of("csv","name,phone\nExisting,+12025550101\n","ownerId",internal),"existing").body());assertEquals(1,existing.get("blocked").asInt());
   var invalid=JSON.readTree(mutate("POST","lead-imports/preview",m,Map.of("csv","name,phone\nGood,+12025550102\nBad,123\n","ownerId",internal),"invalid").body());assertEquals(1,invalid.get("blocked").asInt());
   assertEquals(1,j.queryForObject("select count(*) from importcsv_portfolio_rows",Integer.class));
   assertEquals(1,j.queryForObject("select count(*) from audit_events where target_type='LEAD' and outcome='SUCCESS'",Integer.class));
 }
 @Test void visitsHttpLifecycleAndScope()throws Exception{
   String m=login("master"),s=login("supervisor"),i=login("internal"),e=login("external");
   var d=new HashMap<String,Object>(Map.of("customerId",OTHER,"assigneeId",external,"startsAt",NOW.plusSeconds(3600).toString(),"durationMinutes",60,"notes","Synthetic visit"));
   assertEquals(401,get("visits",null).statusCode());
   assertEquals(404,mutate("POST","visits",s,d,"foreign").statusCode());assertEquals(404,mutate("POST","visits",i,d,"foreign").statusCode());
   var r=mutate("POST","visits",e,d,"create");assertEquals(201,r.statusCode(),r.body());String id=JSON.readTree(r.body()).get("id").asText();
   assertEquals(r.body(),mutate("POST","visits",e,d,"create").body());
   assertEquals(404,get("visits/"+id,s).statusCode());assertEquals(404,get("visits/"+id,i).statusCode());assertEquals(200,get("visits/"+id,m).statusCode());
   assertEquals(409,mutate("POST","visits",m,d,"overlap").statusCode());
   var other=new HashMap<>(d);other.put("startsAt",NOW.plusSeconds(7200).toString());assertEquals(201,mutate("POST","visits",e,other,"adjacent").statusCode());
   d.put("expectedVersion",0);d.put("startsAt",NOW.plusSeconds(10800).toString());
   assertEquals(200,mutate("PUT","visits/"+id,e,d,"reschedule").statusCode());
   assertEquals(409,mutate("PUT","visits/"+id,e,d,"stale").statusCode());
   assertEquals(200,mutate("PUT","visits/"+id+"/state",e,Map.of("expectedVersion",1,"state","COMPLETED"),"done").statusCode());
   assertEquals(409,mutate("PUT","visits/"+id+"/state",e,Map.of("expectedVersion",2,"state","CANCELLED"),"terminal").statusCode());
   var history=JSON.readTree(get("visits/"+id+"/history",e).body()).get("items");assertEquals(3,history.size());assertEquals("RESCHEDULED",history.get(1).get("action").asText());
   assertEquals(404,get("visits/"+id+"/history",s).statusCode());
   assertEquals(3,j.queryForObject("select count(*) from audit_events where target_type='VISIT' and outcome='SUCCESS' and target_id=?",Integer.class,UUID.fromString(id)));
   assertEquals(1,JSON.readTree(get("commercial/visit-customers?assigneeId="+external,e).body()).get("items").size());
   assertEquals(404,get("commercial/visit-customers?assigneeId="+external,s).statusCode());
   j.update("update role_permissions set revoked_at=? where role_id=(select id from roles where code='MASTER') and permission_id=(select id from permissions where code='visit.read')",ts());assertEquals(403,get("visits",m).statusCode());
 }
 @Test void concurrentVisitsCannotOverlap()throws Exception{
   String m=login("master"),e=login("external");
   var d=Map.of("customerId",OTHER,"assigneeId",external,"startsAt",NOW.plusSeconds(3600).toString(),"durationMinutes",30);
   try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)){
       var go=new java.util.concurrent.CountDownLatch(1);
       var a=pool.submit(()->{go.await();return mutate("POST","visits",m,d,"a").statusCode();});
       var b=pool.submit(()->{go.await();return mutate("POST","visits",e,d,"b").statusCode();});
       go.countDown();assertEquals(Set.of(201,409),Set.of(a.get(30,java.util.concurrent.TimeUnit.SECONDS),b.get(30,java.util.concurrent.TimeUnit.SECONDS)));
   }
   assertEquals(1,j.queryForObject("select count(*) from commercial_visits",Integer.class));
   assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->j.update("insert into commercial_visits select gen_random_uuid(),customer_id,assignee_id,team_id,starts_at,ends_at,duration_minutes,notes,state,version,created_at,updated_at from commercial_visits"));
 }
 @Test void afterSalesConfirmedSaleLifecycleAndIsolation()throws Exception{
   String m=login("master"),s=login("supervisor"),i=login("internal"),e=login("external");
   assertEquals(401,get("aftersales",null).statusCode());
   var options=JSON.readTree(get("commercial/synthetic-sales",e).body()).get("items");assertEquals(1,options.size());assertEquals("SYNTHETIC",options.get(0).get("quality").asText());
   var d=new HashMap<String,Object>(Map.of("saleId",SALE_B,"customerId",OTHER,"ownerId",external,"responsibleId",external,"title","Synthetic followup","orderReference","SYNTHETIC-B"));
   assertEquals(403,mutate("POST","aftersales",i,d,"foreign").statusCode());assertEquals(404,mutate("POST","aftersales",s,d,"foreign").statusCode());
   var invalid=new HashMap<>(d);invalid.put("saleId",UUID.randomUUID());assertEquals(404,mutate("POST","aftersales",m,invalid,"unknown").statusCode());
   invalid.put("saleId",SALE_A);assertEquals(404,mutate("POST","aftersales",m,invalid,"mismatch").statusCode());
   var created=mutate("POST","aftersales",m,d,"create");assertEquals(201,created.statusCode(),created.body());String id=JSON.readTree(created.body()).get("id").asText();
   assertEquals(created.body(),mutate("POST","aftersales",m,d,"create").body());assertEquals(404,get("aftersales/"+id,s).statusCode());assertEquals(404,get("aftersales/"+id,i).statusCode());assertEquals(200,get("aftersales/"+id,e).statusCode());
   assertEquals(200,mutate("PATCH","aftersales/"+id,e,Map.of("expectedVersion",0,"title","Updated synthetic"),"edit").statusCode());
   assertEquals(409,mutate("PATCH","aftersales/"+id,e,Map.of("expectedVersion",0,"title","Stale"),"stale").statusCode());
   assertEquals(200,mutate("PUT","aftersales/"+id+"/tracking",e,Map.of("expectedVersion",1,"carrier","SYNTHETIC","trackingCode","SYNTHETIC-CODE","trackingStatus","MANUAL"),"track").statusCode());
   assertEquals(409,mutate("PUT","aftersales/"+id+"/state",e,Map.of("expectedVersion",2,"fromState","PENDING","toState","COMPLETED"),"skip").statusCode());
   var state=Map.of("expectedVersion",2,"fromState","PENDING","toState","IN_PROGRESS");
   var progressed=mutate("PUT","aftersales/"+id+"/state",e,state,"start");assertEquals(200,progressed.statusCode());assertEquals(progressed.body(),mutate("PUT","aftersales/"+id+"/state",e,state,"start").body());
   assertEquals(200,mutate("PUT","aftersales/"+id+"/state",e,Map.of("expectedVersion",3,"fromState","IN_PROGRESS","toState","COMPLETED"),"complete").statusCode());
   assertEquals(5,JSON.readTree(get("aftersales/"+id+"/history",e).body()).get("items").size());
   assertEquals(5,j.queryForObject("select count(*) from audit_events where target_type='AFTERSALES' and outcome='SUCCESS' and target_id=?",Integer.class,UUID.fromString(id)));
   j.update("update synthetic_confirmed_sales set confirmed=false where id=?",SALE_B);assertEquals(404,get("aftersales/"+id,e).statusCode());assertEquals(404,mutate("POST","aftersales",m,d,"create").statusCode());
 }
 @Test void campaignsAudienceExplicitConversionsAndScope()throws Exception{
   String m=login("master"),s=login("supervisor"),i=login("internal"),e=login("external");
   var d=new HashMap<String,Object>(Map.of("title","Synthetic campaign","description","Synthetic fixture","startsOn","2026-11-29","endsOn","2026-12-02","audience","TEAMS","teamIds",List.of(A)));
   assertEquals(401,get("campaigns",null).statusCode());assertEquals(403,mutate("POST","campaigns",i,d,"seller").statusCode());
   var foreign=new HashMap<>(d);foreign.put("teamIds",List.of(B));assertEquals(403,mutate("POST","campaigns",s,foreign,"foreign").statusCode());
   var global=new HashMap<>(d);global.put("audience","GLOBAL");global.put("teamIds",List.of());global.put("title","Synthetic global");
   assertEquals(403,mutate("POST","campaigns",s,global,"global").statusCode());
   var g=mutate("POST","campaigns",m,global,"global");assertEquals(201,g.statusCode(),g.body());String gid=JSON.readTree(g.body()).get("id").asText();assertEquals(200,get("campaigns/"+gid,e).statusCode());assertEquals(403,get("campaigns/"+gid+"/conversions",s).statusCode());
   var r=mutate("POST","campaigns",s,d,"team");assertEquals(201,r.statusCode(),r.body());String id=JSON.readTree(r.body()).get("id").asText();
   assertEquals(r.body(),mutate("POST","campaigns",s,d,"team").body());assertEquals(200,get("campaigns/"+id,i).statusCode());assertEquals(404,get("campaigns/"+id,e).statusCode());
   d.put("expectedVersion",0);d.put("title","Updated campaign");assertEquals(200,mutate("PATCH","campaigns/"+id,s,d,"edit").statusCode());assertEquals(409,mutate("PATCH","campaigns/"+id,s,d,"stale").statusCode());
   var won=mutate("POST","opportunities",i,Map.of("title","Explicit won","stage","QUALIFICATION"),"opp");assertEquals(201,won.statusCode(),won.body());String oid=JSON.readTree(won.body()).get("id").asText();
   assertEquals(200,mutate("PUT","opportunities/"+oid+"/outcome",i,Map.of("expectedVersion",0,"fromStage","QUALIFICATION","outcome","WON"),"won").statusCode());
   var outsider=mutate("POST","opportunities",e,Map.of("title","Other opportunity","stage","QUALIFICATION"),"opp");String otherId=JSON.readTree(outsider.body()).get("id").asText();
   assertEquals(404,mutate("PUT","campaigns/"+id+"/opportunities/"+otherId,s,Map.of("expectedVersion",1),"outside").statusCode());
   assertEquals(0,JSON.readTree(get("campaigns/"+id+"/conversions",s).body()).get("wonOpportunities").asInt());
   var link=mutate("PUT","campaigns/"+id+"/opportunities/"+oid,s,Map.of("expectedVersion",1),"link");assertEquals(200,link.statusCode(),link.body());
   assertEquals(link.body(),mutate("PUT","campaigns/"+id+"/opportunities/"+oid,s,Map.of("expectedVersion",1),"link").body());
   assertEquals(200,mutate("PUT","campaigns/"+id+"/opportunities/"+oid,s,Map.of("expectedVersion",2),"duplicate").statusCode());
   assertEquals(1,JSON.readTree(get("campaigns/"+id+"/conversions",s).body()).get("wonOpportunities").asInt());assertEquals(403,get("campaigns/"+id+"/conversions",i).statusCode());
   assertEquals(1,j.queryForObject("select count(*) from commercial_campaign_opportunities",Integer.class));assertEquals(3,j.queryForObject("select count(*) from audit_events where target_type='CAMPAIGN' and outcome='SUCCESS' and target_id=?",Integer.class,UUID.fromString(id)));
 }
 @Test void calendarConcurrentEditsAndCapacityAreAtomic()throws Exception{
   String m=login("master");
   try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)){
     var start=new java.util.concurrent.CountDownLatch(1);
     var x=pool.submit(()->{start.await();return mutate("PUT","routing/calendar",m,Map.of("expectedVersion",0,"holidays",List.of("2026-12-07")),"race1").statusCode();});
     var y=pool.submit(()->{start.await();return mutate("PUT","routing/calendar",m,Map.of("expectedVersion",0,"holidays",List.of("2026-12-08")),"race2").statusCode();});
     start.countDown();assertEquals(Set.of(200,409),Set.of(x.get(30,java.util.concurrent.TimeUnit.SECONDS),y.get(30,java.util.concurrent.TimeUnit.SECONDS)));
   }
   var saved=get("routing/calendar",m).body();
   j.update("insert into routing_cycles select gen_random_uuid(),gen_random_uuid(),?,'WAITING',? from generate_series(1,1001)",A,ts());
   var blocked=mutate("PUT","routing/calendar",m,Map.of("expectedVersion",1,"holidays",List.of()),"cap");
   assertEquals(409,blocked.statusCode());assertTrue(blocked.body().contains("CALENDAR_ACTIVE_CYCLE_LIMIT"));
   assertEquals(saved,get("routing/calendar",m).body());
   assertEquals(1001,j.queryForObject("select count(*) from routing_cycles where next_check_at=?",Integer.class,ts()));
   assertEquals(1,j.queryForObject("select count(*) from audit_events where target_type='ROUTING_CALENDAR' and outcome='SUCCESS'",Integer.class));
 }
 @Test void routingAdminCalendarVersionAndScopedAlerts()throws Exception{
   String m=login("master"),s=login("supervisor"),i=login("internal");
   assertEquals(403,get("routing/calendar",s).statusCode());assertEquals(403,get("routing/alerts",i).statusCode());
   var data=Map.of("expectedVersion",0,"holidays",List.of("2026-12-07"));assertEquals(403,mutate("PUT","routing/calendar",s,data,"no").statusCode());
   var changed=mutate("PUT","routing/calendar",m,data,"change");assertEquals(200,changed.statusCode(),changed.body());assertEquals(changed.body(),mutate("PUT","routing/calendar",m,data,"change").body());
   assertEquals(409,mutate("PUT","routing/calendar",m,Map.of("expectedVersion",0,"holidays",List.of()),"stale").statusCode());
   assertEquals("2026-12-07",JSON.readTree(get("routing/calendar",m).body()).get("holidays").get(0).asText());
   for(UUID t:List.of(A,B)){UUID c=UUID.randomUUID(),ep=UUID.randomUUID();j.update("insert into routing_cycles values(?,?,?,'ESCALATED',null)",c,ep,t);j.update("insert into routing_alerts values(?,?,?,?)",c,ep,t,ts());}
   assertEquals(2,JSON.readTree(get("routing/alerts",m).body()).get("items").size());assertEquals(1,JSON.readTree(get("routing/alerts",s).body()).get("items").size());
   assertEquals(1,j.queryForObject("select count(*) from audit_events where target_type='ROUTING_CALENDAR' and outcome='SUCCESS'",Integer.class));
 }
 @Test void sessionProjectionNeverPromotesRoleOrUnknownGrant()throws Exception{
   String s=login("supervisor"),e=login("external"),i=login("internal");
   var supervisor=get("auth/me",s).body();assertTrue(supervisor.contains("importcsv.commit"));assertFalse(supervisor.contains("notice.publish"));
   var external=get("auth/me",e).body();assertFalse(external.contains("importcsv.commit"));assertFalse(external.contains("routing.participate"));
   assertTrue(get("auth/me",i).body().contains("routing.participate"));
   j.update("update users set authz_version=authz_version+1 where id=?",internal);
   assertEquals(401,get("notices",i).statusCode());
 }

 void grantWorkspace(String cap,String role){
  var existing=j.queryForList("select id from permissions where code=?",UUID.class,cap);UUID p=existing.isEmpty()?UUID.randomUUID():existing.getFirst();
  if(existing.isEmpty())j.update("insert into permissions values(?,?,?)",p,cap,cap);
  if(!Boolean.TRUE.equals(j.queryForObject("select exists(select 1 from role_permissions rp join roles r on r.id=rp.role_id where rp.permission_id=? and r.code=? and rp.revoked_at is null)",Boolean.class,p,role)))j.update("insert into role_permissions select gen_random_uuid(),id,?,?,null from roles where code=?",p,ts(),role);
 }
 void workspaceGrants(){
  for(String role:List.of("MASTER","SUPERVISOR","SELLER_INTERNAL","SELLER_EXTERNAL"))for(String cap:List.of("equipment.create","equipment.update","equipment.history.read","lead.read","lead.classify","lead.history.read","lead.queue.read","lead.claim","lead.assign","lead.transfer"))if(CommercialPermissions.ceiling(role,cap).isPresent())grantWorkspace(cap,role);
 }
 UUID waitingLead(UUID team,String phone){UUID id=UUID.randomUUID();j.update("insert into leads(id,team_id,name,phone,state,version,created_at,updated_at) values(?,?, 'Synthetic lead',?,'WAITING',0,?,?)",id,team,phone,ts(),ts());return id;}
 @Test void workspaceEquipmentHistoryScopeReplayAndRevocation()throws Exception{
  workspaceGrants();String m=login("master"),s=login("supervisor"),i=login("internal"),e=login("external");String path="customers/"+CUSTOMER+"/equipment";
  assertEquals(401,get(path,null).statusCode());assertEquals(404,get(path,e).statusCode());
  var draft=Map.of("model","Drone A","serial","S-001");
  assertEquals(404,mutate("POST",path,e,draft,"denied-equipment").statusCode());
  var created=mutate("POST",path,i,draft,"eq-create");assertEquals(201,created.statusCode(),created.body());String id=JSON.readTree(created.body()).get("id").asText();
  assertEquals(created.body(),mutate("POST",path,i,draft,"eq-create").body());assertEquals(409,mutate("POST",path,i,Map.of("model","different","serial","S-001"),"eq-create").statusCode());
  assertEquals(1,j.queryForObject("select count(*) from equipment where id=?",Integer.class,UUID.fromString(id)));
  var edit=Map.of("model","Drone B","serial","S-002","expectedVersion",0);
  var updated=mutate("PUT",path+"/"+id,s,edit,"eq-edit");assertEquals(200,updated.statusCode(),updated.body());
  assertEquals(updated.body(),mutate("PUT",path+"/"+id,s,edit,"eq-edit").body());assertEquals(409,mutate("PUT",path+"/"+id,m,edit,"eq-stale").statusCode());
  var hist=get(path+"/"+id+"/history",m);assertEquals(200,hist.statusCode(),hist.body());assertEquals(2,JSON.readTree(hist.body()).get("items").size());
  assertEquals(1,j.queryForObject("select count(*) from equipment_history where equipment_id=? and version=1 and before_model='Drone A' and before_serial='S-001' and after_model='Drone B' and after_serial='S-002' and actor_id=?",Integer.class,UUID.fromString(id),sup));
  assertEquals(1,JSON.readTree(get(path+"?model=drone&serial=S-002",i).body()).get("items").size());assertEquals(404,get(path+"/"+id+"/history",e).statusCode());
  j.update("update role_permissions set revoked_at=? where permission_id=(select id from permissions where code='equipment.update') and role_id=(select id from roles where code='SUPERVISOR')",ts());
  assertEquals(403,mutate("PUT",path+"/"+id,s,edit,"eq-edit").statusCode());assertEquals(2,j.queryForObject("select count(*) from equipment_history",Integer.class));
  assertEquals(201,mutate("POST",path,m,Map.of("model","Duplicate serial permitted by contract","serial","S-002"),"eq-distinct").statusCode());
 }
 @Test void workspaceLeadClassificationTransferAndConcurrentAssignment()throws Exception{
  workspaceGrants();String m=login("master"),s=login("supervisor"),i=login("internal"),e=login("external");UUID lead=waitingLead(B,"+12025550187"),second=waitingLead(A,"+12025550188");
  var queue=get("leads/queue",m);assertEquals(200,queue.statusCode(),queue.body());assertEquals(2,JSON.readTree(queue.body()).get("items").size());assertFalse(queue.body().contains("phone"));
  assertEquals(1,JSON.readTree(get("leads/queue",s).body()).get("items").size());
  assertEquals(404,mutate("PUT","leads/"+lead+"/assignee",s,Map.of("expectedVersion",0,"assigneeId",internal),"wrong-team").statusCode());
  var assigned=mutate("PUT","leads/"+lead+"/assignee",m,Map.of("expectedVersion",0,"assigneeId",external),"lead-assign");assertEquals(200,assigned.statusCode(),assigned.body());
  assertEquals(404,get("leads/"+lead,i).statusCode());assertEquals(200,get("leads/"+lead,e).statusCode());
  var classified=mutate("PUT","leads/"+lead+"/classification",e,Map.of("expectedVersion",1,"classification","HOT"),"lead-hot");assertEquals(200,classified.statusCode(),classified.body());
  assertEquals("WAITING",j.queryForObject("select state from leads where id=?",String.class,lead));
  assertEquals(400,mutate("PUT","leads/"+lead+"/classification",e,Map.of("expectedVersion",2,"classification","UNKNOWN"),"bad-code").statusCode());
  assertEquals(403,mutate("PUT","leads/"+lead+"/transfer",e,Map.of("expectedVersion",2,"assigneeId",internal),"denied-transfer").statusCode());
  assertEquals(200,mutate("PUT","leads/"+lead+"/transfer",m,Map.of("expectedVersion",2,"assigneeId",internal),"transfer").statusCode());
  assertEquals(404,get("leads/"+lead,e).statusCode());assertEquals(200,get("leads/"+lead,i).statusCode());assertEquals("HOT",j.queryForObject("select classification from leads where id=?",String.class,lead));
  assertEquals(1,j.queryForObject("select count(*) from lead_change_history where lead_id=? and action='TRANSFER' and before_assignee=? and after_assignee=? and before_team=? and after_team=? and actor_id=?",Integer.class,lead,external,internal,B,A,master));
  assertEquals(3,JSON.readTree(get("leads/"+lead+"/history",m).body()).get("items").size());
  var pool=java.util.concurrent.Executors.newFixedThreadPool(2);try{
   var a=pool.submit(()->mutate("PUT","leads/"+second+"/claim",i,Map.of("expectedVersion",0),"claim-race").statusCode());
   var b=pool.submit(()->mutate("PUT","leads/"+second+"/assignee",s,Map.of("expectedVersion",0,"assigneeId",internal),"assign-race").statusCode());
   assertEquals(List.of(200,409),java.util.stream.Stream.of(a.get(),b.get()).sorted().toList());
  }finally{pool.shutdownNow();}
  assertEquals(1,j.queryForObject("select count(*) from lead_change_history where lead_id=?",Integer.class,second));
 }
 @Test void workspaceAdministrativeReadAndDeniedAccess()throws Exception{
  for(String c:List.of("identity.user.read","identity.team.read","identity.role.read","identity.seller.read"))grantWorkspace(c,"MASTER");
  String m=login("master"),s=login("supervisor"),i=login("internal");
  for(String path:List.of("users?q=internal","teams","roles","sellers")){
   assertEquals(200,get(path,m).statusCode(),path);assertEquals(403,get(path,s).statusCode(),path);assertEquals(403,get(path,i).statusCode(),path);
  }
  var users=JSON.readTree(get("users?q=internal",m).body()).get("items");assertEquals(1,users.size());assertEquals(internal.toString(),users.get(0).get("id").asText());
  long before=j.queryForObject("select version from users where id=?",Long.class,internal);
  assertEquals(404,mutate("PUT","users/"+internal+"/role",i,Map.of("expectedVersion",before,"roleCode","MASTER"),"escalation").statusCode());
  assertEquals(403,mutate("PATCH","users/"+internal,m,Map.of("expectedVersion",before,"name","Forbidden rename"),"no-manage-grant").statusCode());
  assertEquals("SELLER_INTERNAL",j.queryForObject("select r.code from user_roles ur join roles r on r.id=ur.role_id where ur.user_id=? and ur.revoked_at is null",String.class,internal));
  assertEquals(before,j.queryForObject("select version from users where id=?",Long.class,internal));
  assertEquals("internal",j.queryForObject("select name from users where id=?",String.class,internal));
  assertEquals(0,j.queryForObject("select count(*) from idempotency_records where idem_key in ('escalation','no-manage-grant')",Integer.class));
  grantWorkspace("identity.user.manage","MASTER");grantWorkspace("identity.team.manage","MASTER");grantWorkspace("identity.seller.manage","MASTER");
  var renamed=mutate("PATCH","users/"+internal,m,Map.of("expectedVersion",before,"name","Internal renamed"),"admin-rename");assertEquals(200,renamed.statusCode(),renamed.body());
  assertEquals("Internal renamed",j.queryForObject("select name from users where id=?",String.class,internal));
  assertEquals(404,mutate("PATCH","users/"+external,s,Map.of("expectedVersion",0,"name","Forbidden"),"cross-team-rename").statusCode());
  var team=j.queryForObject("select version from teams where id=?",Long.class,A);
  assertEquals(200,mutate("PATCH","teams/"+A,m,Map.of("expectedVersion",team,"name","Synthetic Team Renamed"),"admin-team").statusCode());
  UUID seller=j.queryForObject("select id from seller_profiles where user_id=?",UUID.class,internal);long sv=j.queryForObject("select version from seller_profiles where id=?",Long.class,seller);
  var paused=mutate("PATCH","sellers/"+seller,m,Map.of("expectedVersion",sv,"routingStatus","PAUSED"),"admin-pause");assertEquals(200,paused.statusCode(),paused.body());
  assertEquals("PAUSED",j.queryForObject("select routing_status from seller_profiles where id=?",String.class,seller));
  assertEquals(409,mutate("PATCH","sellers/"+seller,m,Map.of("expectedVersion",sv+1,"routingStatus","PARTICIPATING"),"admin-resume-policy").statusCode());
  assertEquals(3,j.queryForObject("select count(*) from audit_events where actor_user_id=? and outcome='SUCCESS' and action in ('PATCH /api/v1/users/{id}','PATCH /api/v1/teams/{id}','PATCH /api/v1/sellers/{id}')",Integer.class,master));
 }
 @Test void workspaceAuditFailureRollsBackEquipmentAndLead()throws Exception{
  workspaceGrants();String m=login("master");UUID lead=waitingLead(A,"+12025550189");
  j.execute("create function workspace_reject_audit() returns trigger language plpgsql as $$ begin if NEW.outcome='SUCCESS' and NEW.target_type in ('EQUIPMENT','LEAD') then raise exception 'synthetic audit failure'; end if; return NEW; end $$");
  j.execute("create trigger workspace_audit_failure before insert on audit_events for each row execute function workspace_reject_audit()");
  try{
   assertEquals(503,mutate("POST","customers/"+CUSTOMER+"/equipment",m,Map.of("model","Rollback"),"rollback-eq").statusCode());
   assertEquals(503,mutate("PUT","leads/"+lead+"/assignee",m,Map.of("expectedVersion",0,"assigneeId",internal),"rollback-lead").statusCode());
   assertEquals(0,j.queryForObject("select count(*) from equipment",Integer.class));assertEquals(0,j.queryForObject("select count(*) from equipment_history",Integer.class));assertEquals(0,j.queryForObject("select count(*) from lead_change_history",Integer.class));assertEquals(0L,j.queryForObject("select version from leads where id=?",Long.class,lead));assertEquals(0,j.queryForObject("select count(*) from idempotency_records where idem_key in ('rollback-eq','rollback-lead')",Integer.class));
  }finally{j.execute("drop trigger workspace_audit_failure on audit_events; drop function workspace_reject_audit()");}
 }
}

