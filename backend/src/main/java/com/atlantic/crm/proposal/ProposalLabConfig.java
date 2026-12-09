package com.atlantic.crm.proposal;
import com.atlantic.crm.identity.*;
import com.atlantic.crm.identity.IdentityPorts.*;
import java.time.Clock;
import java.util.*;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.ObjectMapper;

/** Opt-in isolated candidate; deliberately has no default commercial policy or DDL. */
@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="crm.proposal.enabled",havingValue="true")
public class ProposalLabConfig {
 public static final Set<String> CAPABILITIES=Set.of("proposal.read","proposal.create","proposal.assign","proposal.revise","proposal.state.change","proposal.accept","proposal.history.read","proposal.document.read","proposal.send.fake");
 public ProposalLabConfig(Environment env){
  if(!env.getProperty("crm.api.enabled",Boolean.class,false)||!env.getProperty("crm.commercial.enabled",Boolean.class,false)
     ||!env.getProperty("crm.api.dev-loopback",Boolean.class,false)||env.getProperty("crm.local-operational.enabled",Boolean.class,false)
     ||Arrays.asList(env.getActiveProfiles()).contains("local-operational"))
    throw new IllegalStateException("Proposal candidate requires isolated laboratory");
 }
 @Bean ProposalService proposalService(JdbcTemplate j,Sessions sessions,ProposalPolicy policy,Idempotency receipts,Audit audit,IdentityCursor cursor,@Qualifier("crmApiJson") ObjectMapper json,Clock clock,PlatformTransactionManager tm){
  return new ProposalService(new JdbcProposalRepository(j),sessions,policy,receipts,audit,cursor,json,clock,tm);
 }
 /** Session projection only of persisted candidates that the explicit laboratory policy allows. */
 public static boolean projected(ProposalPolicy policy,String role,String cap,int teams){
  if(policy==null||!CAPABILITIES.contains(cap)||teams>1)return false;
  var scope=switch(role){case "MASTER"->ProposalModel.Scope.GLOBAL;case "SUPERVISOR"->ProposalModel.Scope.TEAM;case "SELLER_INTERNAL","SELLER_EXTERNAL"->ProposalModel.Scope.OWN;default->null;};
  return scope!=null&&(scope==ProposalModel.Scope.GLOBAL||teams==1)&&policy.approved(role,cap,scope);
 }
}
