package com.atlantic.crm.proposal;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
public final class ProposalModel {
    private ProposalModel(){}
    public enum Scope { GLOBAL,TEAM,OWN }
    public enum State { DRAFT,WAITING,COUNTEROFFER,ACCEPTED,REJECTED }
    public record LineInput(String description,BigDecimal quantity,BigDecimal unitValue){}
    public record Item(String description,BigDecimal quantity,BigDecimal unitValue,BigDecimal subtotal){}
    public enum PaymentKind { CASH, INSTALLMENTS, CUSTOM }
    public record Payment(PaymentKind kind,Integer installments,String details){}
    public record Terms(String title,LocalDate validUntil,List<LineInput> items,BigDecimal discount,Payment payment){
        public Terms(String title,LocalDate validUntil,List<LineInput> items,BigDecimal discount){this(title,validUntil,items,discount,null);}
        public Terms{items=items==null?null:Collections.unmodifiableList(new ArrayList<>(items));}
    }
    public record Calculated(String title,LocalDate validUntil,List<Item> items,BigDecimal subtotal,BigDecimal discount,BigDecimal total,Payment payment){
        public Calculated(String title,LocalDate validUntil,List<Item> items,BigDecimal subtotal,BigDecimal discount,BigDecimal total){this(title,validUntil,items,subtotal,discount,total,null);}
        public Calculated{items=List.copyOf(items);}
    }
    public record Create(Terms terms,UUID assigneeId,UUID customerId,UUID opportunityId){}
    public record Revise(long expectedVersion,int expectedRevision,State fromState,Terms terms){}
    public record ChangeState(long expectedVersion,int expectedRevision,State fromState,State toState,String evidence,boolean synthetic){public ChangeState(long v,int r,State from,State to){this(v,r,from,to,null,false);}}
    public record Accept(long expectedVersion,int expectedRevision,String confirmationEvidence,boolean synthetic){public Accept(long v,int r){this(v,r,null,false);}public Accept(long v,int r,String evidence){this(v,r,evidence,true);}}
    public record Filter(String q,State state,UUID assigneeId,int limit,String cursor){}
    public record Revision(int revision,Calculated terms,Instant createdAt,UUID createdBy,Long commercialNumber){public Revision(int r,Calculated t,Instant at,UUID by){this(r,t,at,by,null);}}
    public record View(UUID id,UUID assigneeId,UUID teamId,UUID customerId,UUID opportunityId,State state,long version,
        Revision currentRevision,Integer sentRevision,Instant sentAt,Integer acceptedRevision,Instant acceptedAt,UUID acceptedBy,Instant createdAt,Instant updatedAt){}
    public record History(UUID id,long version,int revision,String action,State fromState,State toState,UUID actorId,Instant occurredAt,String evidence,boolean synthetic){public History(UUID id,long v,int r,String action,State from,State to,UUID actor,Instant at){this(id,v,r,action,from,to,actor,at,null,false);}}
    public record Mutation(UUID id,long version,int revision){}
    public record Send(long expectedVersion,int expectedRevision,UUID conversationId,UUID episodeId,UUID previousSendId,boolean intentionalResend){}
    public record Destination(UUID conversationId,UUID episodeId,UUID channelId){}
    public record DispatchQueued(UUID id,UUID proposalId,int revision,UUID messageId){}
    public record Dispatch(UUID id,UUID proposalId,int revision,UUID conversationId,UUID episodeId,UUID messageId,String documentSha256,UUID actorId,Instant occurredAt,String state,int attempts,String failureCode,UUID previousSendId){}
    public record Simulate(long expectedVersion,int expectedRevision){}
    public record Simulation(UUID id,UUID proposalId,int revision,String documentSha256,UUID actorId,Instant occurredAt,String status){}
    public record Page<T>(List<T> items,String nextCursor){public Page{items=List.copyOf(items);}}
}
