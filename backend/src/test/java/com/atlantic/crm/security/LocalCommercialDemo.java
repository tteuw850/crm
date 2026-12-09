package com.atlantic.crm.security;

import com.atlantic.crm.CrmApplication;
import com.atlantic.crm.auth.Argon2idPasswords;
import com.atlantic.crm.bling.*;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.MapPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import tools.jackson.databind.json.JsonMapper;

/** Standalone, explicit local demo only; never packaged with production sources. */
public final class LocalCommercialDemo {
 static UUID A=UUID.randomUUID(),B=UUID.randomUUID(),C=UUID.randomUUID(),D=UUID.randomUUID(),SALE_A=UUID.randomUUID(),SALE_B=UUID.randomUUID();
 static boolean restoring(){return "true".equals(System.getenv("CRM_DEMO_RESTORED"));}
 static final Instant NOW=Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
 static final ZoneId ZONE=ZoneId.of("America/Sao_Paulo");
 static final LocalDate TODAY=LocalDate.now(ZONE);
 static final JsonMapper JSON=JsonMapper.builder().build();
 static final String ORIGIN="http://localhost:3000", BASE="http://127.0.0.1:8181";
 static DataSource ds;static UUID master,internal,external,supervisor;
 static String password;
 static Timestamp ts(){return Timestamp.from(NOW);}
 static String env(String k){String v=System.getenv(k);if(v==null||v.isBlank())throw new IllegalStateException("Demo environment missing: "+k);return v;}
 static String secret(){byte[] b=new byte[32];new java.security.SecureRandom().nextBytes(b);return Base64.getEncoder().encodeToString(b);}
 @TestConfiguration(proxyBeanMethods=false)
 static class Beans {
  @Bean DataSource demoDataSource(){return ds;}
  @Bean @org.springframework.context.annotation.Primary PurchaseLookup demoPurchaseLookup(Clock clock){return new FakeBlingPurchaseLookup(List.of(
   new FakeBlingPurchaseLookup.Fixture(C,true,true,List.of(new FakeBlingPurchaseLookup.SyntheticPurchase("fake-demo-purchase-A",TODAY.minusDays(10)))),
   new FakeBlingPurchaseLookup.Fixture(D,true,true,List.of())),clock);}
 }
 /** Pure capability selection; no permission persistence or grant execution. */
 static Set<String> initialDemoCapabilities(){
  var caps=new TreeSet<>(CommercialPermissions.catalog());
  caps.removeIf(cap->cap.startsWith("proposal."));
  caps.removeAll(AttendancePermissions.CAPABILITIES);
  caps.removeAll(Set.of("equipment.create","equipment.update","equipment.history.read","lead.read","lead.classify","lead.history.read","lead.assign","lead.transfer","lead.claim"));
  caps.addAll(List.of("identity.team.read","identity.user.read","identity.role.read","identity.seller.read","session.self.read","session.self.revoke"));
  return Collections.unmodifiableSet(caps);
 }
 /** Prepared policy only. The demo launcher keeps the feature off pending complete runtime composition. */
 @TestConfiguration(proxyBeanMethods=false)
 @org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="crm.proposal.enabled",havingValue="true")
 static class ProposalPolicyBeans {
  @Bean com.atlantic.crm.proposal.ProposalPolicy approvedProposalPolicy(
    @org.springframework.beans.factory.annotation.Value("${crm.proposal.validity-days:15}") int days){
   return new com.atlantic.crm.proposal.ApprovedProposalPolicy(days,ZONE);
  }
 }
 static UUID user(JdbcTemplate j,String name,String mail,String role,UUID team,String hash){
  UUID id=UUID.randomUUID();j.update("insert into users values(?,?,?,?,?,?,0,0,?,?,null)",id,name,mail,mail,hash,"ACTIVE",ts(),ts());
  j.update("insert into user_roles values(?,?,(select id from roles where code=?),?,null,null,null)",UUID.randomUUID(),id,role,ts());
  j.update("insert into team_members values(?,?,?,?,null,null)",UUID.randomUUID(),team,id,ts());return id;
 }
 static void init()throws Exception{
  String url=env("CRM_DEMO_JDBC"),name=env("CRM_DEMO_DB");
  if(!name.matches("crm_local_demo_[a-f0-9]{12}")||!url.matches("jdbc:postgresql://127\\.0\\.0\\.1:[0-9]{4,5}/"+name)||url.contains(":5434/"))throw new IllegalStateException("Disposable loopback database required");
  ds=new DriverManagerDataSource(url,"crm_demo",env("CRM_DEMO_DB_PASSWORD"));
  JdbcTemplate j=new JdbcTemplate(ds);
  if(!name.equals(j.queryForObject("select current_database()",String.class)))throw new IllegalStateException("Demo database mismatch");
  if(restoring()){
   restoreReferences(j);CommercialWorkspaceTestSchema.create(j);return;
  }
  if(j.queryForObject("select count(*) from information_schema.tables where table_schema='public'",Integer.class)!=0)throw new IllegalStateException("Fresh demo database required");
  A108TestSchema.create(ds);
  // Reuse the exact fixture SQL, rather than introduce unofficial migrations.
  String source=Files.readString(Path.of("src/test/java/com/atlantic/crm/security/CommercialHttpPostgresTest.java"));
  String anchor="new JdbcTemplate(ds).execute("+"\"\"\"";int start=source.indexOf(anchor);
  if(start<0)throw new IllegalStateException("Fixture DDL missing");start+=anchor.length();int end=source.indexOf("\"\"\"",start);if(end<0)throw new IllegalStateException("Fixture DDL end missing");
  j.execute(source.substring(start,end));CommercialWorkspaceTestSchema.create(j);
  j.execute("""
   alter table customers add column kind text not null default 'PERSON',add column email text,add column document text,add column city text,add column uf text,add column version bigint not null default 0,add column created_at timestamptz not null default now(),add column updated_at timestamptz not null default now();
   create table customer_favorites(user_id uuid not null,customer_id uuid not null,created_at timestamptz not null,primary key(user_id,customer_id));
   create table customer_history(id uuid primary key,customer_id uuid not null references customers,version bigint not null,changed_fields text not null,actor_id uuid not null references users,occurred_at timestamptz not null,action text not null,unique(customer_id,version));
   """);
  var roles=List.of("MASTER","SUPERVISOR","SELLER_INTERNAL","SELLER_EXTERNAL");
  for(String role:roles)j.update("insert into roles values(?,?,?,true,0,?,?)",UUID.randomUUID(),role,role,ts(),ts());
  j.update("insert into teams values(?,?,true,0,?,?),(?,?,true,0,?,?)",A,"DEMO - Equipe Centro",ts(),ts(),B,"DEMO - Equipe Campo",ts(),ts());
  var encoder=new Argon2idPasswords();
  master=user(j,"Master DEMO","master.demo@example.test","MASTER",A,encoder.encode(password));
  supervisor=user(j,"Supervisor DEMO","supervisor.demo@example.test","SUPERVISOR",A,encoder.encode(env("CRM_DEMO_SUPERVISOR_PASSWORD")));
  internal=user(j,"Vendedor interno DEMO","interno.demo@example.test","SELLER_INTERNAL",A,encoder.encode(env("CRM_DEMO_INTERNAL_PASSWORD")));
  external=user(j,"Vendedor externo DEMO","externo.demo@example.test","SELLER_EXTERNAL",B,encoder.encode(env("CRM_DEMO_EXTERNAL_PASSWORD")));
  j.update("insert into seller_profiles values(?,?,'INTERNAL',true,'PARTICIPATING',null,0,?,?),(?,?,'EXTERNAL',true,'PAUSED',null,0,?,?)",UUID.randomUUID(),internal,ts(),ts(),UUID.randomUUID(),external,ts(),ts());
  var caps=initialDemoCapabilities();
  for(String cap:caps){UUID p=UUID.randomUUID();j.update("insert into permissions values(?,?,?)",p,cap,cap);
   for(String role:roles)if((CommercialPermissions.ceiling(role,cap).isPresent()&&(!cap.equals("lead.queue.read")||Set.of("MASTER","SUPERVISOR").contains(role)))||role.equals("MASTER")&&cap.startsWith("identity.")||cap.startsWith("session.self."))j.update("insert into role_permissions select gen_random_uuid(),id,?,?,null from roles where code=?",p,ts(),role);
  }
  j.update("insert into customers(id,owner_user_id,team_id,active,name,email,city,uf) values(?,?,?,true,?,?,?,?),(?,?,?,true,?,?,?,?)",C,internal,A,"DEMO - Fazenda Aurora","aurora@example.test","Dores do Indaia","MG",D,external,B,"DEMO - Fazenda Horizonte","horizonte@example.test","Luz","MG");
  j.update("insert into synthetic_confirmed_sales values(?,?,?,?,true,?),(?,?,?,?,true,?)",SALE_A,C,internal,A,"SYNTHETIC-DEMO-001",SALE_B,D,external,B,"SYNTHETIC-DEMO-002");
  j.update("insert into routing_calendar_settings values(true,0,'')");
  for(UUID team:List.of(A,B)){UUID c=UUID.randomUUID(),ep=UUID.randomUUID();j.update("insert into routing_cycles values(?,?,?,'ESCALATED',null)",c,ep,team);j.update("insert into routing_alerts values(?,?,?,?)",c,ep,team,ts());}
 }
 static void restoreReferences(JdbcTemplate j){
  if(j.queryForObject("select count(*) from users where email_normalized in ('master.demo@example.test','supervisor.demo@example.test','interno.demo@example.test','externo.demo@example.test') and status='ACTIVE'",Integer.class)!=4)throw new IllegalStateException("Restored demo identities missing");
  master=restoredUser(j,"master.demo@example.test","MASTER");supervisor=restoredUser(j,"supervisor.demo@example.test","SUPERVISOR");internal=restoredUser(j,"interno.demo@example.test","SELLER_INTERNAL");external=restoredUser(j,"externo.demo@example.test","SELLER_EXTERNAL");
  A=j.queryForObject("select team_id from team_members where user_id=? and left_at is null",UUID.class,internal);
  B=j.queryForObject("select team_id from team_members where user_id=? and left_at is null",UUID.class,external);
  C=j.queryForObject("select id from customers where email='aurora@example.test' and owner_user_id=? and team_id=?",UUID.class,internal,A);
  D=j.queryForObject("select id from customers where email='horizonte@example.test' and owner_user_id=? and team_id=?",UUID.class,external,B);
  if(!"true".equals(System.getenv("CRM_DEMO_RESUME"))&&j.queryForObject("select count(*) from sessions",Integer.class)!=0)throw new IllegalStateException("Restored session table must be empty");
  // This additive upgrade is confined to the restored disposable demo fixture, never an operational migration.
  j.execute("create table if not exists customer_history(id uuid primary key,customer_id uuid not null references customers,version bigint not null,changed_fields text not null,actor_id uuid not null references users,occurred_at timestamptz not null,action text not null,unique(customer_id,version))");
 }
 static UUID restoredUser(JdbcTemplate j,String email,String role){
  return j.queryForObject("select u.id from users u join user_roles ur on ur.user_id=u.id and ur.revoked_at is null join roles r on r.id=ur.role_id and r.active where u.email_normalized=? and u.status='ACTIVE' and r.code=?",UUID.class,email,role);
 }
 static final HttpClient HTTP=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
 static String cookie;
 static HttpResponse<String> call(String method,String path,Object body,String csrf,String key)throws Exception{
  var b=HttpRequest.newBuilder(URI.create(BASE+"/api/v1/"+path)).timeout(Duration.ofSeconds(20));
  if(cookie!=null)b.header("Cookie",cookie);if(!method.equals("GET"))b.header("Origin",ORIGIN);if(csrf!=null)b.header("X-CSRF-Token",csrf);if(key!=null)b.header("Idempotency-Key",key);if(body!=null)b.header("Content-Type","application/json");
  return HTTP.send(b.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body))).build(),HttpResponse.BodyHandlers.ofString());
 }
 static String token(HttpResponse<String> r){return JSON.readTree(r.body()).get("csrfToken").asText();}
 static String cookie(HttpResponse<String> r,String name){return r.headers().allValues("Set-Cookie").stream().filter(x->x.startsWith(name+"=")).findFirst().orElseThrow().split(";",2)[0];}
 static HttpResponse<String> expect(HttpResponse<String> r,int status,String step){if(r.statusCode()!=status)throw new IllegalStateException("DEMO step "+step+" expected "+status+" got "+r.statusCode()+" "+r.body());return r;}
 static String mutate(String method,String path,Object body,int status)throws Exception{
  String csrf=token(expect(call("GET","auth/csrf",null,null,null),200,"csrf"));
  return expect(call(method,path,body,csrf,UUID.randomUUID().toString()),status,path).body();
 }
 static String create(String path,Object body)throws Exception{return JSON.readTree(mutate("POST",path,body,201)).get("id").asText();}
 static Instant local(int day,int hour){return TODAY.plusDays(day).atTime(hour,0).atZone(ZONE).toInstant();}
 static void seed()throws Exception{
  var pre=expect(call("GET","auth/csrf",null,null,null),200,"pre csrf");cookie=cookie(pre,"crm_dev_pre");
  var login=expect(call("POST","auth/login",Map.of("email","master.demo@example.test","password",password),token(pre),null),200,"login");cookie=cookie(login,"crm_dev_session");
  String[] stages={"QUALIFICATION","NEEDS_ASSESSMENT","PROPOSAL_SENT","NEGOTIATION"};
  String[] titles={"DEMO - Novo contato agronegocio","DEMO - Diagnostico de pulverizacao","DEMO - Proposta de drone agricola","DEMO - Negociacao de equipamento"};
  for(int n=0;n<stages.length;n++)create("opportunities",Map.of("title",titles[n],"stage",stages[n],"assigneeId",n%2==0?internal:external,"customerId",n%2==0?C:D,"estimatedValue",String.valueOf(12000+n*4000),"nextAction","Contato de demonstracao"));
  String won=create("opportunities",Map.of("title","DEMO - Oportunidade ganha","stage","NEGOTIATION","assigneeId",internal,"customerId",C));
  mutate("PUT","opportunities/"+won+"/outcome",Map.of("expectedVersion",0,"fromStage","NEGOTIATION","outcome","WON"),200);
  String lost=create("opportunities",Map.of("title","DEMO - Oportunidade perdida","stage","PROPOSAL_SENT","assigneeId",external,"customerId",D));
  mutate("PUT","opportunities/"+lost+"/outcome",Map.of("expectedVersion",0,"fromStage","PROPOSAL_SENT","outcome","LOST"),200);
  create("tasks",Map.of("title","DEMO - Preparar proposta","description","Dados de teste","assigneeId",internal,"priority","NORMAL","dueAt",NOW.plusSeconds(86400).toString(),"customerId",C));
  create("tasks",Map.of("title","DEMO - Retornar cliente (atrasada)","assigneeId",external,"priority","URGENT","dueAt",NOW.minusSeconds(3600).toString(),"customerId",D));
  String task=create("tasks",Map.of("title","DEMO - Checklist concluido","assigneeId",internal,"priority","NORMAL","dueAt",NOW.plusSeconds(7200).toString()));
  mutate("POST","tasks/"+task+"/complete",Map.of("expectedVersion",0),200);
  // Current month is visible even when today's date is the last day.
  create("visits",Map.of("customerId",C,"assigneeId",internal,"startsAt",local(0,14).toString(),"durationMinutes",60,"notes","DEMO - Avaliacao de campo"));
  String visit=create("visits",Map.of("customerId",D,"assigneeId",external,"startsAt",local(0,10).toString(),"durationMinutes",45,"notes","DEMO - Visita tecnica"));
  mutate("PUT","visits/"+visit+"/state",Map.of("expectedVersion",0,"state","COMPLETED"),200);
  create("notices",Map.of("title","DEMO - Bem-vindo ao CRM","content","Ambiente descartavel. Todos os dados comerciais sao sinteticos.","audience","GLOBAL","teamIds",List.of(),"validFrom",NOW.minusSeconds(60).toString(),"validUntil",NOW.plusSeconds(604800).toString()));
  create("notices",Map.of("title","DEMO - Aviso exclusivo Equipe Centro","content","Aviso sintetico para testar isolamento entre equipes.","audience","TEAMS","teamIds",List.of(A),"validFrom",NOW.minusSeconds(60).toString(),"validUntil",NOW.plusSeconds(604800).toString()));
  String after=create("aftersales",Map.of("saleId",SALE_A,"customerId",C,"ownerId",internal,"responsibleId",internal,"orderReference","SYNTHETIC-DEMO-001","title","DEMO - Acompanhamento de entrega"));
  mutate("PUT","aftersales/"+after+"/state",Map.of("expectedVersion",0,"fromState","PENDING","toState","IN_PROGRESS"),200);
  mutate("PUT","aftersales/"+after+"/tracking",Map.of("expectedVersion",1,"carrier","SYNTHETIC","trackingCode","SYNTHETIC-DEMO-001","trackingStatus","MANUAL"),200);
  create("aftersales",Map.of("saleId",SALE_B,"customerId",D,"ownerId",external,"responsibleId",external,"orderReference","SYNTHETIC-DEMO-002","title","DEMO - Pos-venda pendente"));
  String campaign=create("campaigns",Map.of("title","DEMO - Campanha de safra","description","Campanha exclusivamente sintetica","startsOn",TODAY.minusDays(7).toString(),"endsOn",TODAY.plusDays(14).toString(),"audience","GLOBAL","teamIds",List.of()));
  mutate("PUT","campaigns/"+campaign+"/opportunities/"+won,Map.of("expectedVersion",0),200);
  create("campaigns",Map.of("title","DEMO - Equipe Centro","description","Acao regional sintetica","startsOn",TODAY.minusDays(2).toString(),"endsOn",TODAY.plusDays(7).toString(),"audience","TEAMS","teamIds",List.of(A)));
  String csv="name,phone\nDEMO Lead Teste,+12025550101\n";
  var preview=JSON.readTree(mutate("POST","lead-imports/preview",Map.of("csv",csv,"ownerId",internal),200));
  create("lead-imports",Map.of("csv",csv,"ownerId",internal,"token",preview.get("token").asText()));
  for(String path:List.of("auth/me","customers","opportunities","tasks","visits","aftersales","campaigns","notices","routing/calendar","routing/alerts","commercial/synthetic-sales","customers/"+C+"/last-purchase")){
    expect(call("GET",path,null,null,null),200,path);System.out.println("DEMO API OK "+path);
  }
  String csrf=token(expect(call("GET","auth/csrf",null,null,null),200,"logout csrf"));expect(call("POST","auth/logout",null,csrf,null),204,"logout");cookie=null;
 }
 public static void main(String[] args)throws Exception{
  password=env("CRM_DEMO_MASTER_PASSWORD");Path stop=Path.of(env("CRM_DEMO_STOP_FILE")),ready=stop.resolveSibling("ready.txt");
  init();
  Map<String,Object> p=new HashMap<>();
  for(String module:List.of("api","auth","identity","commercial","customer","opportunity","task","importcsv","visit","aftersales","aftersales.synthetic","campaign.audience","routing.admin","commercial.read-workspaces"))p.put("crm."+module+".enabled",true);
  p.put("crm.proposal.enabled",false); // Explicitly OFF until installation requirements are satisfied.
   p.put("crm.campaign.enabled",false);p.put("crm.api.dev-loopback",true);p.put("crm.api.browser-origin",ORIGIN);
  for(String k:List.of("csrf","rate","cursor"))p.put("crm.api."+k+"-key",secret());p.put("crm.importcsv.preview-key",secret());
  p.put("server.address","127.0.0.1");p.put("server.port",8181);p.put("spring.flyway.enabled",false);p.put("spring.sql.init.mode","never");p.put("spring.devtools.restart.enabled",false);p.put("spring.jpa.hibernate.ddl-auto","none");
  p.put("spring.datasource.url",env("CRM_DEMO_JDBC"));p.put("spring.datasource.username","crm_demo");p.put("spring.datasource.password",env("CRM_DEMO_DB_PASSWORD"));
  try(var ctx=new SpringApplicationBuilder(CrmApplication.class,Beans.class,ProposalPolicyBeans.class).initializers(c->c.getEnvironment().getPropertySources().addFirst(new MapPropertySource("explicit-local-demo",p))).run()){
   if(!restoring())seed();Files.writeString(ready,"READY\n");System.out.println("LOCAL DEMO READY");
   while(!Files.exists(stop))Thread.sleep(1000);
  }
 }
}

