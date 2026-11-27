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
    public record Terms(String title,LocalDate validUntil,List<LineInput> items,BigDecimal discount){
        public Terms{items=items==null?null:Collections.unmodifiableList(new ArrayList<>(items));}
    }
    public record Calculated(String title,LocalDate validUntil,List<Item> items,BigDecimal subtotal,BigDecimal discount,BigDecimal total){
        public Calculated{items=List.copyOf(items);}
    }
    public record Create(Terms terms,UUID assigneeId,UUID customerId,UUID opportunityId){}
    public record Revise(long expectedVersion,int expectedRevision,State fromState,Terms terms){}
    public record ChangeState(long expectedVersion,int expectedRevision,State fromState,State toState){}
    public record Accept(long expectedVersion,int expectedRevision){}
    public record Filter(String q,State state,UUID assigneeId,int limit,String cursor){}
    public record Revision(int revision,Calculated terms,Instant createdAt,UUID createdBy){}
    public record View(UUID id,UUID assigneeId,UUID teamId,UUID customerId,UUID opportunityId,State state,long version,
        Revision currentRevision,Integer sentRevision,Instant sentAt,Integer acceptedRevision,Instant acceptedAt,UUID acceptedBy,Instant createdAt,Instant updatedAt){}
    public record History(UUID id,long version,int revision,String action,State fromState,State toState,UUID actorId,Instant occurredAt){}
    public record Mutation(UUID id,long version,int revision){}
    public record Page<T>(List<T> items,String nextCursor){public Page{items=List.copyOf(items);}}
}
