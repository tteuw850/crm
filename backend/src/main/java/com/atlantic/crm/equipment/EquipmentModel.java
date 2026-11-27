package com.atlantic.crm.equipment;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
public final class EquipmentModel {
    private EquipmentModel() {}
    public record Register(UUID customerId,String model,String serial) {}
    public record Filter(UUID customerId,String model,String serial,int limit,String cursor) {}
    public record View(UUID id,UUID customerId,String model,String serial,Instant createdAt) {}
    public record Page(List<View> items,String nextCursor) {
        public Page { items=List.copyOf(items); }
    }
}