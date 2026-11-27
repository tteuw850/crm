package com.atlantic.crm.campaign;
import java.time.*;
import java.util.*;
public final class CampaignModel {
    private CampaignModel(){}
    public enum Scope {GLOBAL,TEAM,OWN}
    public record Data(String name,String channel,String status,LocalDate startsOn,LocalDate endsOn){}
    public record Create(Data data,UUID assigneeId){}
    public record Patch(long expectedVersion,Data data){}
    public record Link(long expectedVersion,String origin){}
    public record Filter(String q,String channel,String status,LocalDate activeOn,int limit,String cursor){}
    public record View(UUID id,Data data,UUID assigneeId,UUID teamId,long version,Instant createdAt,Instant updatedAt){}
    public record Attribution(UUID id,UUID leadId,String origin,Instant attributedAt){}
    public record Conversions(long attributedLeads,long wonOpportunities){}
    public record Mutation(UUID id,long version){}
    public record Page<T>(List<T> items,String nextCursor){public Page{items=List.copyOf(items);}}
}
