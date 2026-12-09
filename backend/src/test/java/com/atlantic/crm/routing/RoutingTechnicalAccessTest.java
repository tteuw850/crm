package com.atlantic.crm.routing;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import com.atlantic.crm.identity.IdentityException;
import static org.junit.jupiter.api.Assertions.*;
import static com.atlantic.crm.routing.RoutingLifecycle.*;
class RoutingTechnicalAccessTest {
 final UUID A=UUID.randomUUID(),B=UUID.randomUUID();
 final Key own=new Key(UUID.randomUUID(),UUID.randomUUID(),A),other=new Key(UUID.randomUUID(),UUID.randomUUID(),B);
 final AtomicReference<RoutingTechnicalAccess.Grant> grant=new AtomicReference<>();
 final RoutingTechnicalAccess access=new RoutingTechnicalAccess(()->Optional.ofNullable(grant.get()));
 void allow(String code,long v,boolean active,Set<String> caps,Set<UUID> teams){grant.set(new RoutingTechnicalAccess.Grant(code,v,active,caps,teams));}
 @Test void absentHumanInactiveOrExcessiveGrantDenied(){
  assertThrows(IdentityException.class,access::scanTeams);
  allow("MASTER",0,true,RoutingTechnicalAccess.CAPABILITIES,Set.of(A));assertThrows(IdentityException.class,access::scanTeams);
  allow("routing-worker",0,false,RoutingTechnicalAccess.CAPABILITIES,Set.of(A));assertThrows(IdentityException.class,access::scanTeams);
  allow("routing-worker",0,true,Set.of("routing.due.read","identity.user.manage"),Set.of(A));assertThrows(IdentityException.class,access::scanTeams);
 }
 @Test void scanAndProcessAreIndependentAndTeamScoped(){
  allow("routing-worker",0,true,Set.of(RoutingTechnicalAccess.SCAN),Set.of(A));assertEquals(Set.of(A),access.scanTeams());assertThrows(IdentityException.class,()->access.requireProcess(own));
  allow("routing-worker",1,true,RoutingTechnicalAccess.CAPABILITIES,Set.of(A));assertEquals(1,access.requireProcess(own).version());assertThrows(IdentityException.class,()->access.requireProcess(other));
  allow("routing-worker",2,true,RoutingTechnicalAccess.CAPABILITIES,Set.of(B));assertThrows(IdentityException.class,()->access.requireProcess(own));assertEquals(Set.of(B),access.scanTeams());
 }
 @Test void auditIsNonHumanAndRevalidatesGrant(){
  allow("routing-worker",1,true,RoutingTechnicalAccess.CAPABILITIES,Set.of(A));var e=access.audit(own,UUID.randomUUID(),Instant.EPOCH,Outcome.EXPIRED);
  assertEquals("TECHNICAL",e.actorType());assertEquals("routing-worker",e.actorCode());assertEquals(A,e.teamId());assertEquals(1,e.version());
  grant.set(null);assertThrows(IdentityException.class,()->access.audit(own,UUID.randomUUID(),Instant.EPOCH,Outcome.EXPIRED));
 }
}

