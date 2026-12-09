package com.atlantic.crm.routing;

import com.atlantic.crm.conversation.ConversationModel.*;
import com.atlantic.crm.identity.IdentityDtos.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.atlantic.crm.routing.RoutingSelector.*;

class RoutingSelectorTest {
    static final UUID TEAM=UUID.randomUUID(), OTHER=UUID.randomUUID(), CHANNEL=UUID.randomUUID(),
        A=UUID.randomUUID(), B=UUID.randomUUID(), C=UUID.randomUUID();
    static final Instant NOW=Instant.parse("2026-11-30T13:00:00Z");
    final RoutingSelector selector=new RoutingSelector();
    Conversation conversation(State state,UUID assignee,Instant response) {
        return new Conversation(UUID.randomUUID(),CHANNEL,UUID.randomUUID(),null,null,TEAM,assignee,
            state,0,UUID.randomUUID(),NOW,NOW,NOW,NOW,response,null);
    }
    ChannelRef channel(String kind,String mode,UUID owner,List<UUID> teams) {
        return new ChannelRef(CHANNEL,kind,mode,owner,teams);
    }
    Seller seller(UUID id,UserStatus status,SellerType type,boolean active,RoutingStatus routing,
                  Set<UUID> teams,boolean authorized) {
        return new Seller(id,status,type,active,routing,teams,authorized);
    }
    Seller ok(UUID id){return seller(id,UserStatus.ACTIVE,SellerType.INTERNAL,true,
        RoutingStatus.PARTICIPATING,Set.of(TEAM),true);}
    Seller paused(UUID id){return seller(id,UserStatus.ACTIVE,SellerType.INTERNAL,true,
        RoutingStatus.PAUSED,Set.of(TEAM),true);}
    Snapshot snapshot(UUID owner,List<Seller> roster,UUID cursor) {
        return new Snapshot(conversation(State.WAITING,null,null),
            channel("WHATSAPP_OFFICIAL","FAKE",null,List.of(TEAM)),true,true,owner,roster,cursor);
    }
    @Test void portfolioHasPriorityWithoutMovingCursor(){
        var d=selector.automatic(snapshot(B,List.of(ok(A),ok(B),ok(C)),A));
        assertEquals(Reason.PORTFOLIO,d.reason());assertEquals(B,d.sellerId());assertEquals(A,d.nextCursor());
    }
    @Test void pausedPortfolioFallsBackToRoundRobin(){
        var d=selector.automatic(snapshot(B,List.of(ok(A),paused(B),ok(C)),A));
        assertEquals(Reason.ROUND_ROBIN,d.reason());assertEquals(C,d.sellerId());assertEquals(C,d.nextCursor());
    }
    @Test void roundRobinWrapsAndSkipsPaused(){
        var d=selector.automatic(snapshot(null,List.of(paused(A),ok(B),ok(C)),C));
        assertEquals(B,d.sellerId());
    }
    @Test void firstExplicitOrderUsedWithNoCursor(){
        assertEquals(C,selector.automatic(snapshot(null,List.of(ok(C),ok(B)),null)).sellerId());
    }
    @Test void noCoverageIsNotAssignment(){
        var d=selector.automatic(snapshot(A,List.of(paused(A)),null));
        assertEquals(Outcome.NO_COVERAGE,d.outcome());assertNull(d.sellerId());assertNull(d.nextCursor());
    }
    @Test void rejectsDisabledInactiveExternalWrongTeamMultipleTeamsAndUnauthorized(){
        var roster=List.of(
            seller(A,UserStatus.DISABLED,SellerType.INTERNAL,true,RoutingStatus.PARTICIPATING,Set.of(TEAM),true),
            seller(B,UserStatus.ACTIVE,SellerType.INTERNAL,false,RoutingStatus.PARTICIPATING,Set.of(TEAM),true),
            seller(C,UserStatus.ACTIVE,SellerType.EXTERNAL,true,RoutingStatus.PARTICIPATING,Set.of(TEAM),true),
            seller(UUID.randomUUID(),UserStatus.ACTIVE,SellerType.INTERNAL,true,RoutingStatus.PARTICIPATING,Set.of(OTHER),true),
            seller(UUID.randomUUID(),UserStatus.ACTIVE,SellerType.INTERNAL,true,RoutingStatus.PARTICIPATING,Set.of(TEAM,OTHER),true),
            seller(UUID.randomUUID(),UserStatus.ACTIVE,SellerType.INTERNAL,true,RoutingStatus.PARTICIPATING,Set.of(TEAM),false));
        assertEquals(Outcome.NO_COVERAGE,selector.automatic(snapshot(null,roster,null)).outcome());
    }
    @Test void preservesExistingAssignmentsAndAnsweredConversations(){
        var base=snapshot(null,List.of(ok(A)),null);
        for(var c:List.of(conversation(State.WAITING,B,null),conversation(State.IN_PROGRESS,A,null),
            conversation(State.CLOSED,null,null),conversation(State.ESCALATED,null,null),
            conversation(State.WAITING,null,NOW))){
            var s=new Snapshot(c,base.channel(),true,true,null,base.orderedRoster(),null);
            assertEquals(Outcome.NOT_ROUTABLE,selector.automatic(s).outcome());
        }
    }
    @Test void personalChannelCannotBeAssignedToDifferentSeller(){
        var base=snapshot(A,List.of(ok(A),ok(B)),null);
        var s=new Snapshot(base.conversation(),channel("WHATSAPP_PERSONAL","FAKE",B,List.of(TEAM)),
            true,true,A,base.orderedRoster(),null);
        assertEquals(B,selector.automatic(s).sellerId());
        assertEquals(Outcome.NO_COVERAGE,selector.manual(s,A).outcome());
    }
    @Test void deniedOperationInactiveTeamAndRealChannelFailClosed(){
        var base=snapshot(null,List.of(ok(A)),null);
        for(var s:List.of(
            new Snapshot(base.conversation(),base.channel(),true,false,null,base.orderedRoster(),null),
            new Snapshot(base.conversation(),base.channel(),false,true,null,base.orderedRoster(),null),
            new Snapshot(base.conversation(),channel("WHATSAPP_OFFICIAL","SANDBOX",null,List.of(TEAM)),true,true,null,base.orderedRoster(),null),
            new Snapshot(base.conversation(),channel("WHATSAPP_OFFICIAL","FAKE",null,List.of(OTHER)),true,true,null,base.orderedRoster(),null))){
            assertEquals(Outcome.POLICY_PENDING,selector.automatic(s).outcome());
            assertEquals(Outcome.POLICY_PENDING,selector.manual(s,A).outcome());
        }
    }
    @Test void malformedChannelAndMutableTeamListFailClosed(){
        var base=snapshot(null,List.of(ok(A)),null);
        var invalid=new Snapshot(base.conversation(),channel(null,"FAKE",null,List.of(TEAM)),true,true,null,base.orderedRoster(),null);
        assertEquals(Outcome.POLICY_PENDING,selector.automatic(invalid).outcome());
        var teams=new ArrayList<UUID>();teams.add(OTHER);
        var frozen=new Snapshot(base.conversation(),channel("WHATSAPP_OFFICIAL","FAKE",null,teams),true,true,null,base.orderedRoster(),null);
        teams.add(TEAM);
        assertEquals(Outcome.POLICY_PENDING,selector.automatic(frozen).outcome());
    }
    @Test void staleCursorAndDuplicateRosterFailClosed(){
        assertEquals(Outcome.POLICY_PENDING,selector.automatic(snapshot(null,List.of(ok(A)),B)).outcome());
        assertEquals(Outcome.POLICY_PENDING,selector.automatic(snapshot(null,List.of(ok(A),ok(A)),null)).outcome());
    }
    @Test void manualEligibleTargetDoesNotAdvanceRotation(){
        var d=selector.manual(snapshot(B,List.of(ok(A),ok(B)),B),A);
        assertEquals(Reason.MANUAL,d.reason());assertEquals(A,d.sellerId());assertEquals(B,d.nextCursor());
    }
    @Test void manualPausedOrUnknownDenied(){
        var s=snapshot(null,List.of(paused(A),ok(B)),null);
        assertEquals(Outcome.NO_COVERAGE,selector.manual(s,A).outcome());
        assertEquals(Outcome.NO_COVERAGE,selector.manual(s,C).outcome());
    }
}

