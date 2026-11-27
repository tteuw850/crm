package com.atlantic.crm.aftersales;
import java.time.Instant;
import java.util.*;
public final class AfterSalesModel {
    private AfterSalesModel(){}
    public enum Scope {GLOBAL,TEAM,OWN}
    public enum State {PENDING,IN_PROGRESS,COMPLETED}
    public record Tracking(String carrier,String trackingCode,String trackingStatus){}
    public record Create(UUID saleId,UUID customerId,UUID ownerId,UUID responsibleId,String orderReference,String title){}
    public record Patch(long expectedVersion,String title){}
    public record ChangeState(long expectedVersion,State fromState,State toState){}
    public record Assign(long expectedVersion,UUID responsibleId){}
    public record Track(long expectedVersion,Tracking tracking){}
    public record Filter(String q,State state,UUID responsibleId,int limit,String cursor){}
    public record View(UUID id,UUID saleId,UUID customerId,UUID ownerId,UUID teamId,UUID responsibleId,String orderReference,String title,State state,Tracking tracking,long version,Instant createdAt,Instant updatedAt){}
    public record History(UUID id,long version,String action,State fromState,State toState,UUID responsibleId,String trackingStatus,UUID actorId,Instant occurredAt){}
    public record Mutation(UUID id,long version){}
    public record Page<T>(List<T> items,String nextCursor){public Page{items=List.copyOf(items);}}
}
