package com.atlantic.crm.security;
import com.atlantic.crm.CrmApplication;
import com.atlantic.crm.proposal.*;
import static com.atlantic.crm.proposal.ProposalModel.*;
import java.nio.file.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
@SpringBootTest(classes={CrmApplication.class,CommercialHttpPostgresTest.Beans.class,ProposalBrowserIT.PolicyBeans.class},webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,
 properties={"crm.api.enabled=true","crm.auth.enabled=true","crm.identity.enabled=true","crm.commercial.enabled=true","crm.customer.enabled=true","crm.opportunity.enabled=true","crm.task.enabled=true","crm.importcsv.enabled=true","crm.visit.enabled=true","crm.aftersales.enabled=true","crm.aftersales.synthetic.enabled=true","crm.campaign.audience.enabled=true","crm.routing.admin.enabled=true","crm.commercial.read-workspaces.enabled=true","crm.proposal.enabled=true","crm.api.browser-origin=http://localhost:3107","crm.api.dev-loopback=true","spring.flyway.enabled=false","spring.sql.init.mode=never"})
class ProposalBrowserIT extends CommercialHttpPostgresTest {
 @TestConfiguration(proxyBeanMethods=false) static class PolicyBeans{
  @Bean ProposalPolicy approvedProposalPolicy(){return new ApprovedProposalPolicy(15,ZoneId.of("America/Sao_Paulo"));}
  @Bean ProposalDispatchSupport proposalDispatchSupport(ProposalService service,org.springframework.jdbc.core.JdbcTemplate j,
      com.atlantic.crm.identity.IdentityPorts.Sessions sessions,com.atlantic.crm.identity.IdentityPorts.Audit audit,
      com.atlantic.crm.identity.IdentityPorts.Idempotency receipts,
      @org.springframework.beans.factory.annotation.Qualifier("crmApiJson") tools.jackson.databind.ObjectMapper json,
      Clock clock,org.springframework.transaction.PlatformTransactionManager tm){
    var access=com.atlantic.crm.conversation.AttendanceReadAccess.approved(j,p->Set.of());
    var storage=new com.atlantic.crm.attachment.AttachmentPorts.PrivateStorage(){
      public void put(UUID a,byte[] b){j.update("insert into attachment_test_storage values(?,?)",a,b);}
      public Optional<byte[]> get(UUID a,long max){return j.query("select bytes from attachment_test_storage where id=? and octet_length(bytes)<=?",(r,n)->r.getBytes(1),a,max).stream().findFirst();}
    };
    var policy=new com.atlantic.crm.attachment.AttachmentPorts.Policy(){
      public boolean create(com.atlantic.crm.identity.IdentityPorts.Principal p,com.atlantic.crm.conversation.ConversationModel.Conversation c){return p.userId().equals(c.assigneeId());}
      public boolean read(com.atlantic.crm.identity.IdentityPorts.Principal p,com.atlantic.crm.conversation.ConversationModel.Conversation c,com.atlantic.crm.attachment.AttachmentModel.Stored a){return access.read(p,c,a);}
      public boolean link(com.atlantic.crm.identity.IdentityPorts.Principal p,com.atlantic.crm.conversation.ConversationModel.Conversation c,com.atlantic.crm.attachment.AttachmentModel.Stored a,UUID m){return p.userId().equals(c.assigneeId())&&p.userId().equals(a.creatorId());}
      public Optional<com.atlantic.crm.attachment.AttachmentPorts.Rules> rules(com.atlantic.crm.identity.IdentityPorts.Principal p,com.atlantic.crm.conversation.ConversationModel.Conversation c){return Optional.of(new com.atlantic.crm.attachment.AttachmentPorts.Rules(4_000_000,Map.of("application/pdf",Set.of("pdf"))));}
    };
    // Test inspector/scanner only recognize the exact internal persisted PDF; no external inputs.
    java.util.function.Predicate<byte[]> internal=b->b.length>5&&b.length<=4_000_000&&new String(b,0,5,java.nio.charset.StandardCharsets.US_ASCII).equals("%PDF-")&&
       Boolean.TRUE.equals(j.queryForObject("select exists(select 1 from proposal_documents where pdf_bytes=?)",Boolean.class,b));
    var attachments=new com.atlantic.crm.attachment.AttachmentService(new com.atlantic.crm.attachment.AttachmentRepository(j),access,access,access,policy,sessions,audit,receipts,storage,
       b->internal.test(b)?Optional.of("application/pdf"):Optional.empty(),(b,m)->internal.test(b)&&"application/pdf".equals(m)?com.atlantic.crm.attachment.AttachmentPorts.Verdict.CLEAN:com.atlantic.crm.attachment.AttachmentPorts.Verdict.MALICIOUS,json,clock,tm);
    var binding=new ProposalOutboxBinding(service,attachments,(p,v,c,ch)->v.customerId()!=null&&v.customerId().equals(c.contactId())&&v.teamId().equals(c.teamId())&&p.userId().equals(c.assigneeId())&&"FAKE".equals(ch.mode()));
    var outbox=new com.atlantic.crm.message.FakeMessageOutbox(j,p->Set.of(),sessions,audit,(p,c,ch)->true,
       ()->Optional.of(new com.atlantic.crm.message.FakeMessageOutbox.WorkerGrant(com.atlantic.crm.message.FakeMessageOutbox.WORKER,0,true,Set.of(A))),
       (c,old,m)->j.update("insert into message_test_effects values(?, 'accepted')",m.id()),
       new com.atlantic.crm.channel.FakeCommunicationAdapter(clock,Map.of()),clock,json,tm,binding);
    return new ProposalDispatchSupport(attachments,outbox);
  }
 }
 @org.springframework.beans.factory.annotation.Autowired ProposalDispatchSupport dispatchSupport;
 private UUID fixtureConversation(UUID client,UUID owner,UUID team){
    UUID ch=UUID.randomUUID(),identity=UUID.randomUUID(),c=UUID.randomUUID(),e=UUID.randomUUID();
    j.update("insert into channels(id,kind,mode,owner_user_id) values(?,'WHATSAPP_OFFICIAL','FAKE',null)",ch);
    j.update("insert into channel_teams values(?,?)",ch,team);
    j.update("insert into channel_identities values(?,?,?,?)",identity,ch,client,"synthetic-"+identity);
    j.update("insert into conversations values(?,?,?,?,null,?,?,'IN_PROGRESS',0,?,?,?,?,null,null,null)",c,ch,identity,client,team,owner,e,ts(),ts(),ts());
    j.update("insert into conversation_episodes values(?,?)",e,c);return c;
 }

 @Test void proposalBrowserToDatabase()throws Exception{
  if(!DB.isRunning()||DB.getMappedPort(5432)==5434||!DB.getJdbcUrl().split("[?]",2)[0].endsWith("/commercial_http_test"))throw new IllegalStateException("Disposable database required");
  ProposalWorkspaceTestSchema.create(j);
  String ddl=new org.springframework.core.io.ClassPathResource("proposal/outbox-composition-test.sql").getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
  int auditAlter=ddl.indexOf("alter table audit_events add column");if(auditAlter<0)throw new IllegalStateException("fixture audit anchor");
  j.execute(ddl.substring(0,auditAlter));
  j.execute(new org.springframework.core.io.ClassPathResource("message/outbox-test-schema.sql").getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
  j.execute(new org.springframework.core.io.ClassPathResource("proposal/dispatch-test-schema.sql").getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
  j.execute("""
   alter table customers add column kind text not null default 'PERSON',add column email text,add column document text,add column city text,add column uf text,add column version bigint not null default 0,add column created_at timestamptz not null default now(),add column updated_at timestamptz not null default now();
   create table customer_favorites(user_id uuid not null,customer_id uuid not null,created_at timestamptz not null,primary key(user_id,customer_id));
   create table customer_history(id uuid primary key,customer_id uuid not null references customers,version bigint not null,changed_fields text not null,actor_id uuid not null references users,occurred_at timestamptz not null,action text not null,unique(customer_id,version));
   """);
  try{
   for(String role:List.of("SELLER_INTERNAL","SELLER_EXTERNAL","MASTER","SUPERVISOR"))
        for(String cap:ProposalLabConfig.CAPABILITIES)if(CommercialPermissions.ceiling(role,cap).isPresent())grantWorkspace(cap,role);
   for(String role:List.of("SELLER_INTERNAL","SELLER_EXTERNAL","SUPERVISOR"))for(String cap:List.of("channel.read","conversation.read","message.read","message.send","attachment.create","attachment.read"))grantWorkspace(cap,role);
   UUID conversation=fixtureConversation(CUSTOMER,internal,A);fixtureConversation(OTHER,external,B);
   j.update("update customers set name='Proposal Customer A',email='proposal-a@example.test' where id=?",CUSTOMER);
   j.update("update customers set name='Proposal Customer B',email='proposal-b@example.test' where id=?",OTHER);
   UUID opp=UUID.randomUUID();j.update("insert into opportunities(id,title,stage,outcome,assignee_id,team_id,customer_id,version,created_at,updated_at) values(?, 'Proposal linked opportunity','QUALIFICATION','OPEN',?,?,?,0,?,?)",opp,internal,A,CUSTOMER,ts(),ts());
   Path frontend=Path.of("..","frontend").toAbsolutePath().normalize(),log=Path.of("target","proposal-browser-e2e.log").toAbsolutePath();
   assertTrue(Files.exists(frontend.resolve(".next/BUILD_ID")));
   var proc=new ProcessBuilder("node","features/commercial-live/browser-proposal-e2e.mjs","http://127.0.0.1:"+port).directory(frontend.toFile()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
   int result;
   try{
    long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(240);
    // Explicit test-driver calls, outside any human session. Not a scheduler or runtime bean.
    while(proc.isAlive()&&System.nanoTime()<deadline){
      if(j.queryForObject("select count(*) from message_outbox where state='PENDING'",Integer.class)>0)dispatchSupport.outbox().processNext();
      Thread.sleep(150);
    }
    assertFalse(proc.isAlive(),"Browser timed out");result=proc.exitValue();assertTrue(result==0||result==2,()->{try{return Files.readString(log);}catch(Exception e){return "Browser log unavailable";}});}
   finally{if(proc.isAlive()){proc.descendants().forEach(ProcessHandle::destroy);proc.destroyForcibly();}}
   UUID proposal=j.queryForObject("select id from proposals where customer_id=? and opportunity_id=? and assignee_id=? and state='DRAFT' and revision=2 and version=3",UUID.class,CUSTOMER,opp,internal);
   assertNotNull(proposal);assertEquals(new BigDecimal("23.00"),j.queryForObject("select total from proposal_revisions where proposal_id=? and revision=1",BigDecimal.class,proposal));
   assertEquals(new BigDecimal("28.32"),j.queryForObject("select total from proposal_revisions where proposal_id=? and revision=2",BigDecimal.class,proposal));
   assertEquals(4,j.queryForObject("select count(*) from proposal_history where proposal_id=?",Integer.class,proposal));
      assertEquals(0,j.queryForObject("select count(*) from proposal_fake_dispatches where proposal_id=?",Integer.class,proposal));
   assertEquals(2,j.queryForObject("select count(*) from proposal_dispatches d join message_outbox o on o.message_id=d.message_id where d.proposal_id=? and d.revision=1 and o.state='DONE' and d.conversation_id=?",Integer.class,proposal,conversation));
   assertEquals(1,j.queryForObject("select count(*) from proposal_dispatches where proposal_id=? and previous_send_id is not null",Integer.class,proposal));
   assertEquals(2,j.queryForObject("select count(*) from proposal_dispatches d join attachments a on a.id=d.attachment_id join attachment_test_storage s on s.id=a.id join proposal_documents p on p.proposal_id=d.proposal_id and p.revision=d.revision join messages m on m.id=d.message_id where d.proposal_id=? and a.message_id=d.message_id and a.sha256=d.document_sha256 and p.sha256=d.document_sha256 and s.bytes=p.pdf_bytes and m.type='DOCUMENT' and m.text is null",Integer.class,proposal));
   assertEquals(2,j.queryForObject("select count(*) from message_test_effects where kind='accepted'",Integer.class));
   assertEquals(1,j.queryForObject("select count(*) from audit_events where action='PROPOSAL_FAKE_RESEND' and target_id=?",Integer.class,proposal));
   assertEquals(2,j.queryForObject("select count(*) from proposal_history where proposal_id=? and synthetic and evidence is not null",Integer.class,proposal));
   assertEquals(1,j.queryForObject("select count(*) from proposals where id=? and sent_revision is null and accepted_revision is null",Integer.class,proposal));
   System.out.println("PROPOSAL_BROWSER_DATABASE_ASSERTIONS_PASS");assertEquals(0,result,"Browser cleanup failed");
  }finally{j.execute("drop table proposal_dispatches,attachment_test_storage,attachment_test_receipts,attachment_test_audit,attachments,message_outbox_events,message_outbox,message_test_effects,message_test_audit,message_events,message_inbound_keys,messages,conversation_episodes,conversations,channel_identities,channel_teams,channels");j.execute("drop table proposal_documents,proposal_fake_dispatches,proposal_history,proposal_items; alter table proposals drop constraint proposals_id_revision_fkey; drop table proposal_revisions,proposals; drop table customer_history; drop table customer_favorites; alter table customers drop column kind,drop column email,drop column document,drop column city,drop column uf,drop column version,drop column created_at,drop column updated_at");}
 }
}
