package com.atlantic.crm.customer;

import java.time.Instant;
import java.util.*;

public final class CustomerDtos {
    private CustomerDtos() {}
    public enum Kind { PERSON, COMPANY }
    public record Create(Kind kind,String name,String email,String phone,String document,String city,String uf) {}
    /** A validated change map preserves absent vs explicit null. */
    public record Patch(long expectedVersion,Map<String,Object> changes) {
        public Patch { changes=Collections.unmodifiableMap(new TreeMap<>(changes)); }
    }
    public record Favorite(long expectedVersion,boolean favorite) {}
    public record Filter(String q,String city,String uf,Kind kind,boolean favoriteOnly,boolean includeInactive,int limit,String cursor) {}
    public record View(UUID id,Kind kind,String name,String email,String phone,String document,String city,String uf,
        boolean active,UUID ownerUserId,UUID teamId,long version,Instant createdAt,Instant updatedAt,boolean favorite) {}
    public record Mutation(UUID id,long version) {}
    public record FavoriteView(UUID id,long version,boolean favorite) {}
    public record History(UUID id,long version,List<String> changedFields,UUID actorId,Instant occurredAt,String action) {}
    public record Page<T>(List<T> items,String nextCursor) { public Page { items=List.copyOf(items); } }
}
