package com.atlantic.crm.lead;

import java.time.Instant;
import java.util.*;

public final class LeadModel {
    private LeadModel(){}
    public enum State { WAITING, IN_PROGRESS, FINISHED }
    public enum Scope { GLOBAL, TEAM, OWN }
    public record Create(String name,String phone,String email,String interest,String origin){}
    public record Patch(long expectedVersion,Map<String,Object> changes){
        public Patch{changes=Collections.unmodifiableMap(new TreeMap<>(changes));}
    }
    public record Assign(long expectedVersion,UUID assigneeId){}
    public record Claim(long expectedVersion){}
    public record Classify(long expectedVersion,String classification){}
    public record ChangeState(long expectedVersion,State state){}
    public record Link(long expectedVersion,UUID customerId){}
    public record Filter(String q,State state,String classification,int limit,String cursor){}
    public record QueueFilter(int limit,String cursor){}
    public record View(UUID id,String name,String phone,String email,String interest,String origin,State state,
        String classification,UUID assigneeId,UUID teamId,UUID customerId,long version,Instant createdAt,Instant updatedAt){}
    public record QueueItem(UUID id,UUID teamId,long version,Instant createdAt){}
    public record Mutation(UUID id,long version){}
    public record Page<T>(List<T> items,String nextCursor){public Page{items=List.copyOf(items);}}
}
