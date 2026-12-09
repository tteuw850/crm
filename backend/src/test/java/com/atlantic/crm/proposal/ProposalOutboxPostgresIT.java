package com.atlantic.crm.proposal;

import com.atlantic.crm.attachment.*;
import com.atlantic.crm.attachment.AttachmentModel.Attachment;
import com.atlantic.crm.attachment.AttachmentPorts.*;
import com.atlantic.crm.channel.*;
import com.atlantic.crm.conversation.AttendanceReadAccess;
import com.atlantic.crm.conversation.ConversationModel.Conversation;
import com.atlantic.crm.identity.*;
import com.atlantic.crm.identity.IdentityPorts.*;
import com.atlantic.crm.message.*;
import com.atlantic.crm.shared.*;
import java.io.ByteArrayInputStream;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.assertj.core.api.Assertions.*;
import static com.atlantic.crm.proposal.ProposalModel.*;
import static com.atlantic.crm.proposal.ProposalService.*;

/** Concrete A119/A206/A210, disposable DB, explicit synthetic policies and scanner. */
@Testcontainers
class ProposalOutboxPostgresIT extends ProposalPostgresTest {
    private boolean combinedSchema;
    @org.junit.jupiter.api.AfterEach void dropCombinedFixture(){
        if(!combinedSchema)return;
        if(!DB.isRunning()||DB.getMappedPort(5432)==5434||!DB.getJdbcUrl().contains("/proposal_a119_test"))
            throw new IllegalStateException("Disposable PostgreSQL required");
        // Only tables created by this integration fixture. Preserve base fixture for inherited tests.
        j.execute("drop table if exists attachment_test_storage,attachment_test_receipts,attachment_test_audit,attachments,message_outbox_events,message_outbox,message_test_effects,message_test_audit,message_events,message_inbound_keys,messages,conversation_episodes,conversations,channel_identities,channel_teams,channels");
        j.execute("alter table audit_events drop column if exists actor_type,drop column if exists metadata");
        assertThat(j.queryForObject("select to_regclass('messages')::text",String.class)).isNull();
    }
    @Test void exactRevisionAttachmentOutboxWithRealServices() throws Exception {
        if(!DB.isRunning()||DB.getMappedPort(5432)==5434||!DB.getJdbcUrl().contains("/proposal_a119_test"))throw new IllegalStateException("Disposable PostgreSQL required");
        combinedSchema=true;
        j.execute(new ClassPathResource("proposal/outbox-composition-test.sql").getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
        j.execute(new ClassPathResource("message/outbox-test-schema.sql").getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
        for(String code:List.of("channel.read","conversation.read","message.read","message.send","attachment.create","attachment.read")){
            UUID p=UUID.randomUUID();j.update("insert into permissions values(?,?)",p,code);
            for(String role:List.of("SELLER_INTERNAL","SELLER_EXTERNAL","SUPERVISOR"))
                j.update("insert into role_permissions values(?,(select id from roles where code=?),?,null)",UUID.randomUUID(),role,p);
        }
        var delegate=new JdbcIdentityAudit(j,JSON);AtomicBoolean failLinkAudit=new AtomicBoolean(false);
        Audit realAudit=new Audit(){
            public void success(Event e){delegate.success(e);if(e.action().equals("ATTACHMENT_LINKED")&&failLinkAudit.getAndSet(false))throw new IllegalStateException("synthetic rollback");}
            public void deniedOrFailed(Event e){delegate.deniedOrFailed(e);}
        };
        var proposal=new ProposalService(new JdbcProposalRepository(j),sessions,policy(),new JdbcIdempotency(j),realAudit,new IdentityCursor(key()),JSON,CLOCK,manager);
        documentAllowed=true;simulationAllowed=true;revisionAllowed=true;referencesAllowed=Set.of(CUSTOMER,OPPORTUNITY);
        Session owner=signIn(seller),sameTeam=signIn(peer),other=signIn(outsider);
        UUID client=customer(seller,teamA,true),wrongClient=customer(seller,teamA,true),opp=opportunity(seller,teamA,client);
        UUID conv=conversation(teamA,seller,client),wrong=conversation(teamA,seller,wrongClient),
             peerConv=conversation(teamA,peer,customer(peer,teamA,true)),foreign=conversation(teamB,outsider,customer(outsider,teamB,true));
        UUID episode=episode(conv);
        UUID id=as(owner,()->id(proposal.create(new Create(terms("Proposta vinculada — ação Ω"),null,client,opp),"create-linked")));
        byte[] pdf=as(owner,()->proposal.document(id,1));String digest=ProposalPdf.digest(pdf);
        Set<String> generated=ConcurrentHashMap.newKeySet();generated.add(digest);
        var access=AttendanceReadAccess.approved(j,p->Set.of());
        AtomicBoolean destination=new AtomicBoolean(true),linkPolicy=new AtomicBoolean(true);
        AtomicReference<Verdict> scannerVerdict=new AtomicReference<>(Verdict.CLEAN);AtomicInteger scans=new AtomicInteger();
        Policy attachmentPolicy=new Policy(){
            public boolean create(Principal p,Conversation c){return p.userId().equals(c.assigneeId());}
            public boolean read(Principal p,Conversation c,AttachmentModel.Stored a){return access.read(p,c,a);}
            public boolean link(Principal p,Conversation c,AttachmentModel.Stored a,UUID m){return linkPolicy.get()&&p.userId().equals(c.assigneeId())&&p.userId().equals(a.creatorId());}
            public Optional<Rules> rules(Principal p,Conversation c){return Optional.of(new Rules(4_000_000,Map.of("application/pdf",Set.of("pdf"))));}
        };
        PrivateStorage storage=new PrivateStorage(){
            public void put(UUID a,byte[] b){j.update("insert into attachment_test_storage values(?,?)",a,b);}
            public Optional<byte[]> get(UUID a,long max){return j.query("select bytes from attachment_test_storage where id=? and octet_length(bytes)<=?",(r,n)->r.getBytes(1),a,max).stream().findFirst();}
        };
        // A206 test receipt; no global attachment HTTP allowlist. Inspector accepts ONLY exact generated fixture bytes.
        var attachment=new AttachmentService(new AttachmentRepository(j),access,access,access,attachmentPolicy,sessions,realAudit,
            this::attachmentReceipt,storage,b->generated.contains(ProposalPdf.digest(b))?Optional.of("application/pdf"):Optional.empty(),
            (b,m)->{scans.incrementAndGet();return scannerVerdict.get();},JSON,CLOCK,manager);
        var binding=new ProposalOutboxBinding(proposal,attachment,(p,v,c,ch)->destination.get()&&v.customerId()!=null&&v.customerId().equals(c.contactId())&&v.teamId().equals(c.teamId())&&p.userId().equals(c.assigneeId())&&"FAKE".equals(ch.mode()));
        var workerGrant=new AtomicReference<>(new FakeMessageOutbox.WorkerGrant(FakeMessageOutbox.WORKER,0,true,Set.of(teamA)));
        var adapter=new FakeCommunicationAdapter(CLOCK,Map.of());var outbox=outbox(binding,realAudit,workerGrant,adapter);
        Attachment a=upload(owner,attachment,conv,"attachment-one",pdf);
        assertThat(a.state()).isEqualTo(AttachmentModel.State.READY);assertThat(a.sha256()).isEqualTo(digest);
        assertThat(upload(owner,attachment,conv,"attachment-one",pdf)).isEqualTo(a);assertThat(scans.get()).isEqualTo(1);
        var ref=new ProposalDocumentRef(id,0,1,a.id(),digest);assertThat(ProposalDocumentRef.parse(ref.canonical())).isEqualTo(ref);
        status(403,()->as(sameTeam,()->outbox.enqueueProposalDocument(conv,episode,ref,"peer-denied")));
        status(403,()->as(other,()->outbox.enqueueProposalDocument(conv,episode,ref,"other-denied")));
        status(404,()->as(sameTeam,()->outbox.enqueueProposalDocument(peerConv,episode(peerConv),ref,"peer-proposal")));
        status(404,()->as(other,()->outbox.enqueueProposalDocument(foreign,episode(foreign),ref,"foreign-proposal")));
        status(403,()->as(owner,()->outbox.enqueueProposalDocument(conv,UUID.randomUUID(),ref,"wrong-episode")));
        status(409,()->as(owner,()->outbox.enqueueProposalDocument(conv,episode,new ProposalDocumentRef(id,0,1,a.id(),"0".repeat(64)),"wrong-digest")));
        var wrongAttachment=upload(owner,attachment,wrong,"wrong-dest-attachment",pdf);
        status(403,()->as(owner,()->outbox.enqueueProposalDocument(wrong,episode(wrong),new ProposalDocumentRef(id,0,1,wrongAttachment.id(),digest),"wrong-dest")));
        scannerVerdict.set(Verdict.MALICIOUS);var rejected=upload(owner,attachment,conv,"rejected",pdf);scannerVerdict.set(Verdict.CLEAN);
        assertThat(rejected.state()).isEqualTo(AttachmentModel.State.REJECTED);
        status(409,()->as(owner,()->outbox.enqueueProposalDocument(conv,episode,new ProposalDocumentRef(id,0,1,rejected.id(),digest),"rejected-doc")));
        assertThat(count("select count(*) from messages")).isZero();


        // Concurrent requests using the same authenticated session and idempotency key.
        var pool=Executors.newFixedThreadPool(2);var gate=new CyclicBarrier(2);Receipt receipt;
        try{
            var first=pool.submit(()->{gate.await();return as(owner,()->outbox.enqueueProposalDocument(conv,episode,ref,"same-key"));});
            var second=pool.submit(()->{gate.await();return as(owner,()->outbox.enqueueProposalDocument(conv,episode,ref,"same-key"));});
            receipt=first.get(45,TimeUnit.SECONDS);assertThat(second.get(45,TimeUnit.SECONDS)).isEqualTo(receipt);
        }finally{pool.shutdownNow();}
        UUID message=messageId(receipt);assertThat(receipt.status()).isEqualTo(202);
        assertThat(count("select count(*) from messages")).isEqualTo(1);assertThat(count("select count(*) from message_outbox")).isEqualTo(1);
        assertThat(j.queryForObject("select message_id from attachments where id=?",UUID.class,a.id())).isEqualTo(message);
        assertThat(j.queryForObject("select content_ref from messages where id=?",String.class,message)).isEqualTo(ref.canonical());
        assertThat(j.queryForObject("select type from messages where id=?",String.class,message)).isEqualTo("DOCUMENT");
        assertThat(j.queryForObject("select text from messages where id=?",String.class,message)).isNull();
        assertThat(as(owner,()->attachment.download(conv,a.id())).bytes()).isEqualTo(pdf);
        assertThat(count("select count(*) from audit_events where action='ATTACHMENT_LINKED' and outcome='SUCCESS' and target_id=?",a.id())).isEqualTo(1);
        status(409,()->as(owner,()->outbox.enqueueProposalDocument(conv,episode,ref,"different-key")));
        var secondAttachment=upload(owner,attachment,conv,"attachment-two",pdf);
        var secondRef=new ProposalDocumentRef(id,0,1,secondAttachment.id(),digest);
        status(409,()->as(owner,()->outbox.enqueueProposalDocument(conv,episode,secondRef,"same-key")));
        // Ambiguous FAKE acceptance and competing workers; no human session at processing time.
        var ambiguous=new FakeCommunicationAdapter(CLOCK,Map.of(message.toString(),List.of(FakeCommunicationAdapter.Outcome.ACCEPTED_THEN_TIMEOUT)));
        var processor=outbox(binding,realAudit,workerGrant,ambiguous);
        assertThat(sessions.current()).isNull();
        workerGrant.set(new FakeMessageOutbox.WorkerGrant(FakeMessageOutbox.WORKER,1,true,Set.of(teamB)));
        assertThat(processor.processNext()).isEmpty();
        workerGrant.set(new FakeMessageOutbox.WorkerGrant(FakeMessageOutbox.WORKER,2,true,Set.of(teamA)));
        var workers=Executors.newFixedThreadPool(2);var workerGate=new CyclicBarrier(2);
        try{
            var first=workers.submit(()->{workerGate.await();return processor.processNext();});
            var second=workers.submit(()->{workerGate.await();return processor.processNext();});
            var outcomes=List.of(first.get(45,TimeUnit.SECONDS),second.get(45,TimeUnit.SECONDS));
            assertThat(outcomes.stream().flatMap(Optional::stream).map(FakeMessageOutbox.Result::state).toList()).containsExactly("UNKNOWN");
        }finally{workers.shutdownNow();}
        assertThat(ambiguous.dispatchCalls()).isEqualTo(1);assertThat(ambiguous.acceptedCount()).isEqualTo(1);
        assertThat(processor.processNext()).isEmpty();revoke("attachment.read",true);
        status(403,()->as(owner,()->outbox.enqueueProposalDocument(conv,episode,ref,"same-key")));
        assertThat(processor.reconcile(message).orElseThrow().state()).isEqualTo("DONE");
        assertThat(processor.reconcile(message)).isEmpty();assertThat(processor.processNext()).isEmpty();
        assertThat(ambiguous.dispatchCalls()).isEqualTo(1);
        assertThat(j.queryForList("select action from message_outbox_events where message_id=? order by aggregate_version",String.class,message)).containsExactly("QUEUED","LEASED","LEASE_RENEWED","UNKNOWN","RECONCILED");
        assertThat(count("select count(*) from message_test_effects where message_id=? and kind='accepted'",message)).isEqualTo(1);
        revoke("attachment.read",false);
        // Audit failure after actual link rolls back link, message, outbox and receipt.
        failLinkAudit.set(true);
        status(503,()->as(owner,()->outbox.enqueueProposalDocument(conv,episode,secondRef,"rollback-link")));
        assertThat(count("select count(*) from messages")).isEqualTo(1);assertThat(count("select count(*) from message_outbox")).isEqualTo(1);
        assertThat(j.queryForObject("select message_id from attachments where id=?",UUID.class,secondAttachment.id())).isNull();
        assertThat(count("select count(*) from idempotency_records where idem_key='rollback-link'")).isZero();
        UUID revokedMessage=messageId(as(owner,()->outbox.enqueueProposalDocument(conv,episode,secondRef,"rollback-link")));
        revoke("message.send",true);
        status(403,()->as(owner,()->outbox.enqueueProposalDocument(conv,episode,secondRef,"rollback-link")));
        assertThat(outbox.processNext().orElseThrow().state()).isEqualTo("DEAD");assertThat(adapter.dispatchCalls()).isZero();
        assertThat(j.queryForObject("select failure_code from message_outbox where message_id=?",String.class,revokedMessage)).isEqualTo("AUTHORIZATION_REVOKED");
        revoke("message.send",false);
        var corrupt=upload(owner,attachment,conv,"corrupt",pdf);var corruptRef=new ProposalDocumentRef(id,0,1,corrupt.id(),digest);
        j.update("update attachment_test_storage set bytes=? where id=?",new byte[]{1,2,3},corrupt.id());
        status(503,()->as(owner,()->outbox.enqueueProposalDocument(conv,episode,corruptRef,"corrupt-key")));
        assertThat(count("select count(*) from idempotency_records where idem_key='corrupt-key'")).isZero();
        j.update("update attachment_test_storage set bytes=? where id=?",pdf,corrupt.id());
        UUID staleMessage=messageId(as(owner,()->outbox.enqueueProposalDocument(conv,episode,corruptRef,"stale")));
        as(owner,()->proposal.revise(id,new Revise(0,1,State.DRAFT,terms("Nova revisão — Ω")),"new-revision"));
        assertThat(outbox.processNext().orElseThrow().state()).isEqualTo("DEAD");
        assertThat(j.queryForObject("select state from message_outbox where message_id=?",String.class,staleMessage)).isEqualTo("DEAD");
        assertThat(adapter.dispatchCalls()).isZero();assertThat(as(owner,()->proposal.document(id,1))).isEqualTo(pdf);
        byte[] pdf2=as(owner,()->proposal.document(id,2));assertThat(pdf2).isNotEqualTo(pdf);generated.add(ProposalPdf.digest(pdf2));
        var fresh=upload(owner,attachment,conv,"new-revision-attachment",pdf2);var ref2=new ProposalDocumentRef(id,1,2,fresh.id(),ProposalPdf.digest(pdf2));
        linkPolicy.set(false);status(403,()->as(owner,()->outbox.enqueueProposalDocument(conv,episode,ref2,"link-denied")));
        linkPolicy.set(true);destination.set(false);status(403,()->as(owner,()->outbox.enqueueProposalDocument(conv,episode,ref2,"destination-denied")));
        destination.set(true);var sent=messageId(as(owner,()->outbox.enqueueProposalDocument(conv,episode,ref2,"revision-two")));
        assertThat(outbox.processNext().orElseThrow().state()).isEqualTo("DONE");assertThat(adapter.dispatchCalls()).isEqualTo(1);assertThat(outbox.processNext()).isEmpty();
        assertThat(j.queryForObject("select content_ref from messages where id=?",String.class,sent)).isEqualTo(ref2.canonical());
        assertThat(as(owner,()->proposal.get(id)).state()).isEqualTo(State.DRAFT);assertThat(as(owner,()->proposal.get(id)).sentRevision()).isNull();
        assertThat(count("select count(*) from audit_events where outcome in ('DENIED','FAILURE') and target_id is not null")).isZero();
        assertThat(count("select count(*) from message_outbox_events where actor_code='message-outbox-worker'")).isPositive();
        System.out.println("CONCRETE_PROPOSAL_A119_A206_A210_PASS revisions=2 dispatches=2 real_messages=0");
    }


    private FakeMessageOutbox outbox(ProposalOutboxBinding binding,Audit audit,AtomicReference<FakeMessageOutbox.WorkerGrant> grant,FakeCommunicationAdapter adapter){
        return new FakeMessageOutbox(j,p->Set.of(),sessions,audit,(p,c,ch)->true,()->Optional.ofNullable(grant.get()),
            (c,old,m)->j.update("insert into message_test_effects values(?, 'accepted')",m.id()),adapter,CLOCK,JSON,manager,binding);
    }
    private UUID conversation(UUID team,UUID owner,UUID contact){
        UUID ch=UUID.randomUUID(),identity=UUID.randomUUID(),c=UUID.randomUUID(),e=UUID.randomUUID();Timestamp now=Timestamp.from(CLOCK.instant());
        j.update("insert into channels(id,kind,mode,owner_user_id) values(?,'WHATSAPP_OFFICIAL','FAKE',null)",ch);
        j.update("insert into channel_teams values(?,?)",ch,team);
        j.update("insert into channel_identities values(?,?,?,?)",identity,ch,contact,"synthetic-"+identity);
        j.update("insert into conversations values(?,?,?,?,null,?,?,'IN_PROGRESS',0,?,?,?,?,null,null,null)",c,ch,identity,contact,team,owner,e,now,now,now);
        j.update("insert into conversation_episodes values(?,?)",e,c);return c;
    }
    private UUID episode(UUID c){return j.queryForObject("select episode_id from conversations where id=?",UUID.class,c);}
    private UUID messageId(Receipt r){return JSON.readValue(r.json(),FakeMessageOutbox.Queued.class).messageId();}
    private void revoke(String cap,boolean value){j.update("update role_permissions set revoked_at=? where role_id=(select id from roles where code='SELLER_INTERNAL') and permission_id=(select id from permissions where code=?)",value?Timestamp.from(CLOCK.instant()):null,cap);}
    private Attachment upload(Session s,AttachmentService svc,UUID conv,String key,byte[] bytes){
        return as(s,()->JSON.readValue(svc.upload(conv,key,"proposal.pdf","application/pdf",()->new ByteArrayInputStream(bytes)).json(),Attachment.class));
    }
    private Receipt attachmentReceipt(Key k,String hash,Instant now,Supplier<Receipt> effect){
        ProposalTestDatabase.tx(j);
        var old=j.query("select hash,status,body from attachment_test_receipts where principal_id=? and method=? and route=? and idem_key=?",
            (r,n)->Map.entry(r.getString(1),new Receipt(r.getInt(2),r.getString(3))),k.principalId(),k.method(),k.route(),k.key());
        if(!old.isEmpty()){if(!old.getFirst().getKey().equals(hash))throw new IdentityException(409,"IDEMPOTENCY_CONFLICT");return old.getFirst().getValue();}
        Receipt result=effect.get();j.update("insert into attachment_test_receipts values(?,?,?,?,?,?,?)",k.principalId(),k.method(),k.route(),k.key(),hash,result.status(),result.json());return result;
    }
}

