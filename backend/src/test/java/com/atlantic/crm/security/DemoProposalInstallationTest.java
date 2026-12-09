package com.atlantic.crm.security;
import com.atlantic.crm.proposal.ProposalPolicy;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import static org.junit.jupiter.api.Assertions.*;

/** No database, seed execution, grants or network. */
class DemoProposalInstallationTest {
 @Test void initialDemoCapabilitiesNeverIncludeProposalsOrAttendance(){
  var caps=LocalCommercialDemo.initialDemoCapabilities();
  assertTrue(caps.contains("customer.read"));assertTrue(caps.contains("opportunity.read"));assertTrue(caps.contains("session.self.read"));
  assertFalse(caps.stream().anyMatch(x->x.startsWith("proposal.")));
  assertTrue(java.util.Collections.disjoint(caps,AttendancePermissions.CAPABILITIES));
 }
 @Test void demoProposalPolicyIsExplicitAndDefaultOff(){
  try(var context=new AnnotationConfigApplicationContext()){
   context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("installation-test",Map.of("crm.proposal.enabled","false")));
   context.register(LocalCommercialDemo.ProposalPolicyBeans.class);context.refresh();
   assertTrue(context.getBeansOfType(ProposalPolicy.class).isEmpty());
  }
 }
 @Test void explicitPolicyConfigurationUsesApprovedDefaultAndConfigurableDays(){
  for(int days:new int[]{15,21}){
   try(var context=new AnnotationConfigApplicationContext()){
    var props=new java.util.HashMap<String,Object>();props.put("crm.proposal.enabled","true");
    if(days!=15)props.put("crm.proposal.validity-days",Integer.toString(days));
    context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("installation-test",props));
    context.register(LocalCommercialDemo.ProposalPolicyBeans.class);context.refresh();
    var policy=context.getBean(ProposalPolicy.class);
    assertTrue(policy.approvedCommercialRules());
    assertEquals(LocalDate.of(2026,12,4).plusDays(days),policy.defaultValidity(Instant.parse("2026-12-04T12:00:00Z")));
    assertFalse(policy.approved("MASTER","proposal.send.fake",com.atlantic.crm.proposal.ProposalModel.Scope.GLOBAL));
    assertFalse(policy.approved("SUPERVISOR","proposal.transfer",com.atlantic.crm.proposal.ProposalModel.Scope.TEAM));
   }
  }
 }
}
