package com.atlantic.crm.opportunity;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
public final class OpportunityModel {
    private OpportunityModel(){}
    public enum Scope { GLOBAL,TEAM,OWN }
    public enum Outcome { OPEN,WON,LOST }
    public record Data(String title,BigDecimal estimatedValue,LocalDate expectedCloseDate,String nextAction,LocalDate nextActionDate){}
    public record Create(Data data,String stage,UUID assigneeId,UUID customerId,UUID leadId){}
    public record Patch(long expectedVersion,Map<String,Object> changes){
        public Patch{changes=Collections.unmodifiableMap(new TreeMap<>(changes));}
    }
    public record Assign(long expectedVersion,UUID assigneeId){}
    public record Links(long expectedVersion,UUID customerId,UUID leadId){}
    public record Move(long expectedVersion,String fromStage,String toStage){}
    public record Close(long expectedVersion,String fromStage,Outcome outcome,String lossReason){}
    public record Filter(String q,String stage,Outcome outcome,int limit,String cursor){}
    public record View(UUID id,String title,String stage,Outcome outcome,String lossReason,UUID assigneeId,UUID teamId,
        UUID customerId,UUID leadId,BigDecimal estimatedValue,LocalDate expectedCloseDate,String nextAction,LocalDate nextActionDate,
        long version,Instant createdAt,Instant updatedAt,Instant closedAt){
        Data data(){return new Data(title,estimatedValue,expectedCloseDate,nextAction,nextActionDate);}
    }
    public record Movement(UUID id,long version,String fromStage,String toStage,Outcome fromOutcome,Outcome toOutcome,
        String lossReason,UUID actorId,Instant occurredAt){}
    public record Mutation(UUID id,long version){}
    public record Page<T>(List<T> items,String nextCursor){public Page{items=List.copyOf(items);}}
}
