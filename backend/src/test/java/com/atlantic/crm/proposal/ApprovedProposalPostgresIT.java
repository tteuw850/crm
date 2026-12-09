package com.atlantic.crm.proposal;
import com.atlantic.crm.identity.IdentityException;
import com.atlantic.crm.shared.JdbcIdempotency;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static com.atlantic.crm.proposal.ProposalModel.*;

class ApprovedProposalPostgresIT extends ProposalPostgresTest {
    static final ZoneId ZONE=ZoneId.of("America/Sao_Paulo");
    static final ApprovedProposalPolicy APPROVED=new ApprovedProposalPolicy(15,ZONE);
    void activate(){service=new ProposalService(new JdbcProposalRepository(j),sessions,APPROVED,new JdbcIdempotency(j),audit,new com.atlantic.crm.identity.IdentityCursor(key()),JSON,CLOCK,manager);}
    Terms approved(String title,String discount,Payment payment,LocalDate validity){
        return new Terms(title,validity,List.of(new LineInput("Produto Ω",BigDecimal.ONE,new BigDecimal("100.00"))),new BigDecimal(discount),payment);
    }
    static Payment cash(){return new Payment(PaymentKind.CASH,null,null);}
    UUID createApproved(Session actor,UUID owner,UUID client,String discount,String key){
        return as(actor,()->id(service.create(new Create(approved("Proposta "+key,discount,cash(),null),owner,client,null),key)));
    }
    @Test void approvedDiscountBoundariesAndInitialDesignation(){
        activate();Session internal=signIn(seller),ext=signIn(external),sup=signIn(supervisor),m=signIn(master);
        UUID c=customer(seller,teamA,true),e=customer(external,teamA,true),b=customer(outsider,teamB,true);
        createApproved(internal,null,c,"10.00","seller-exact");status(403,()->createApproved(internal,null,c,"10.01","seller-over"));
        createApproved(ext,null,e,"10.00","external-exact");status(403,()->createApproved(ext,null,e,"10.01","external-over"));
        createApproved(sup,seller,c,"20.00","supervisor-exact");status(403,()->createApproved(sup,seller,c,"20.01","supervisor-over"));
        status(404,()->createApproved(sup,outsider,b,"0.00","outside-team"));
        UUID global=createApproved(m,outsider,b,"99.99","master-global");
        assertThat(as(m,()->service.get(global)).teamId()).isEqualTo(teamB);
        status(403,()->createApproved(m,seller,c,"100.00","master-100"));
        status(400,()->createApproved(m,seller,c,"100.01","above-subtotal"));
        status(400,()->createApproved(m,seller,c,"-0.01","negative"));
        status(403,()->as(m,()->service.simulate(global,new Simulate(0,1),"no-master-send")));
        assertThat(count("select count(*) from proposals")).isEqualTo(4);
    }
    @Test void versionedPaymentDefaultValidityAndCommercialNumber(){
        activate();Session s=signIn(seller);UUID c=customer(seller,teamA,true);
        UUID proposal=createApproved(s,null,c,"10.00","default-validity");
        var first=as(s,()->service.get(proposal)).currentRevision();
        assertThat(first.commercialNumber()).isPositive();assertThat(first.terms().validUntil()).isEqualTo(LocalDate.ofInstant(CLOCK.instant(),ZONE).plusDays(15));
        assertThat(first.terms().payment()).isEqualTo(cash());
        byte[] old=as(s,()->service.document(proposal,1));
        var installments=new Payment(PaymentKind.INSTALLMENTS,3,null);
        as(s,()->service.revise(proposal,new Revise(0,1,State.DRAFT,approved("Pagamento em parcelas","5.00",installments,null)),"revise"));
        var second=as(s,()->service.get(proposal)).currentRevision();
        assertThat(second.commercialNumber()).isEqualTo(first.commercialNumber());assertThat(second.terms().payment()).isEqualTo(installments);
        assertThat(as(s,()->service.revision(proposal,1))).isEqualTo(first);
        assertThat(as(s,()->service.document(proposal,1))).isEqualTo(old);
        assertThat(as(s,()->service.document(proposal,2))).isNotEqualTo(old);
        var custom=new Payment(PaymentKind.CUSTOM,null,"Condição específica confirmada");
        as(s,()->service.revise(proposal,new Revise(1,2,State.DRAFT,approved("Personalizado","0.00",custom,null)),"custom"));
        assertThat(as(s,()->service.get(proposal)).currentRevision().terms().payment()).isEqualTo(custom);
        status(400,()->as(s,()->service.revise(proposal,new Revise(2,3,State.DRAFT,approved("Sem pagamento","0.00",null,null)),"missing")));
        status(403,()->as(s,()->service.revise(proposal,new Revise(2,3,State.DRAFT,approved("Expirada","0.00",cash(),LocalDate.of(2020,1,1))),"expired")));
        status(400,()->ProposalInput.payment(new Payment(PaymentKind.INSTALLMENTS,1,null)));
        status(400,()->ProposalInput.payment(new Payment(PaymentKind.CASH,2,null)));
        status(400,()->ProposalInput.payment(new Payment(PaymentKind.CUSTOM,null,null)));
        status(400,()->ProposalInput.create(Map.of("total","0.00")));
        status(400,()->ProposalInput.calculate(new Terms("Fração",null,List.of(new LineInput("x",new BigDecimal("0.001"),new BigDecimal("0.01"))),BigDecimal.ZERO,cash())));
    }
    @Test void sequenceConcurrentAndReceiptReplay()throws Exception{
        activate();Session a=signIn(seller),b=signIn(outsider);UUID c=customer(seller,teamA,true),d=customer(outsider,teamB,true);
        var pool=Executors.newFixedThreadPool(2);var gate=new CyclicBarrier(2);
        UUID x,y;try{
            var f=pool.submit(()->{gate.await();return createApproved(a,null,c,"0.00","concurrent-a");});
            var g=pool.submit(()->{gate.await();return createApproved(b,null,d,"0.00","concurrent-b");});
            x=f.get(30,TimeUnit.SECONDS);y=g.get(30,TimeUnit.SECONDS);
        }finally{pool.shutdownNow();}
        assertThat(as(a,()->service.get(x)).currentRevision().commercialNumber()).isNotEqualTo(as(b,()->service.get(y)).currentRevision().commercialNumber());
        assertThat(createApproved(a,null,c,"0.00","concurrent-a")).isEqualTo(x);
        assertThat(count("select count(*) from proposals")).isEqualTo(2);
        status(404,()->as(a,()->service.get(y)));
    }
    @Test void evidenceRequiredAndExpiryBlocksAcceptance(){
        activate();Session s=signIn(seller),m=signIn(master);UUID c=customer(seller,teamA,true);
        UUID id=createApproved(s,null,c,"10.00","acceptance");
        status(400,()->as(s,()->service.state(id,new ChangeState(0,1,State.DRAFT,State.WAITING),"state")));
        // Existing WAITING snapshot fixture, not a newly authorized transition.
        j.update("update proposals set state='WAITING',sent_revision=1,sent_at=? where id=?",java.sql.Timestamp.from(CLOCK.instant()),id);
        status(400,()->as(s,()->service.accept(id,new Accept(0,1),"no-evidence")));
        as(m,()->service.accept(id,new Accept(0,1,"Confirmação sintética do cliente por registro interno"),"accept"));
        assertThat(as(m,()->service.get(id)).state()).isEqualTo(State.ACCEPTED);
        assertThat(j.queryForObject("select acceptance_evidence from proposals where id=?",String.class,id)).startsWith("Confirmação");
        assertThat(count("select count(*) from proposal_history where proposal_id=? and action='ACCEPT'",id)).isEqualTo(1);
        UUID expired=createApproved(s,null,c,"0.00","expired-accept");
        j.update("update proposals set state='WAITING',sent_revision=1,sent_at=? where id=?",java.sql.Timestamp.from(CLOCK.instant()),expired);
        j.update("update proposal_revisions set valid_until='2020-01-01' where proposal_id=?",expired);
        status(403,()->as(s,()->service.accept(expired,new Accept(0,1,"Confirmação"),"expired-evidence")));
        assertThat(as(s,()->service.get(expired)).state()).isEqualTo(State.WAITING);
    }

    @Test void approvedTransitionMatrixAndSyntheticEvidence(){
        activate();Session s=signIn(seller),m=signIn(master);UUID c=customer(seller,teamA,true);
        var terms=ProposalInput.calculate(approved("matrix","0.00",cash(),LocalDate.of(2027,1,1)));
        for(State from:State.values())for(State to:State.values()){
            boolean expected=(from==State.DRAFT&&to==State.WAITING)||(from==State.WAITING&&(to==State.COUNTEROFFER||to==State.REJECTED))||(from==State.COUNTEROFFER&&to==State.REJECTED);
            assertThat(APPROVED.transitionApproved("MASTER",from,to,terms,CLOCK.instant())).as(from+" -> "+to).isEqualTo(expected);
        }
        UUID id=createApproved(s,null,c,"10.00","state-all");
        status(400,()->as(s,()->service.state(id,new ChangeState(0,1,State.DRAFT,State.WAITING),"no-evidence")));
        status(400,()->as(s,()->service.state(id,new ChangeState(0,1,State.DRAFT,State.WAITING,"Confirmação",false),"not-synthetic")));
        var send=new ChangeState(0,1,State.DRAFT,State.WAITING,"Simulação registro comercial",true);
        var receipt=as(s,()->service.state(id,send,"commercial-send"));
        assertThat(as(s,()->service.state(id,send,"commercial-send"))).isEqualTo(receipt);
        status(409,()->as(s,()->service.state(id,send,"different")));
        as(m,()->service.state(id,new ChangeState(1,1,State.WAITING,State.COUNTEROFFER,"Simulação pedido cliente",true),"counter"));
        as(s,()->service.revise(id,new Revise(2,1,State.COUNTEROFFER,approved("nova","0.00",cash(),null)),"counter-revise"));
        as(s,()->service.state(id,new ChangeState(3,2,State.DRAFT,State.WAITING,"Simulação",true),"waiting2"));
        as(s,()->service.revise(id,new Revise(4,2,State.WAITING,approved("nova2","0.00",cash(),null)),"waiting-revise"));
        as(s,()->service.revise(id,new Revise(5,3,State.DRAFT,approved("nova3","0.00",cash(),null)),"draft-revise"));
        as(s,()->service.state(id,new ChangeState(6,4,State.DRAFT,State.WAITING,"Simulação",true),"waiting3"));
        as(s,()->service.state(id,new ChangeState(7,4,State.WAITING,State.COUNTEROFFER,"Simulação",true),"counter2"));
        as(s,()->service.state(id,new ChangeState(8,4,State.COUNTEROFFER,State.REJECTED,"Simulação recusa",true),"reject"));
        assertThat(as(s,()->service.get(id)).state()).isEqualTo(State.REJECTED);
        status(403,()->as(s,()->service.revise(id,new Revise(9,4,State.REJECTED,approved("não","0.00",cash(),null)),"terminal")));
        status(403,()->as(s,()->service.state(id,new ChangeState(9,4,State.REJECTED,State.WAITING,"Simulação",true),"reopen")));
        assertThat(as(s,()->service.history(id,50,null)).items()).filteredOn(x->x.action().equals("STATE")).allMatch(x->x.synthetic()&&x.evidence()!=null);
        UUID r=createApproved(s,null,c,"0.00","reject-waiting");
        as(s,()->service.state(r,new ChangeState(0,1,State.DRAFT,State.WAITING,"Simulação",true),"r1"));
        as(s,()->service.state(r,new ChangeState(1,1,State.WAITING,State.REJECTED,"Simulação recusa",true),"r2"));
        assertThat(as(s,()->service.get(r)).state()).isEqualTo(State.REJECTED);
        UUID noClient=createApproved(s,null,null,"0.00","no-client");
        status(400,()->as(s,()->service.state(noClient,new ChangeState(0,1,State.DRAFT,State.WAITING,"Simulação",true),"nc")));
    }
}
