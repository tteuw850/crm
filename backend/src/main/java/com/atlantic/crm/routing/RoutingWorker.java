package com.atlantic.crm.routing;

import java.util.*;
import static com.atlantic.crm.routing.RoutingLifecycle.*;

/**
 * A217 bounded worker tick. No scheduler or production bean. Durable due rows
 * are the source of truth; each key is reauthorized and rechecked under lock.
 */
public final class RoutingWorker {
    public record Item(Key key,Outcome outcome,String errorCode){}
    public record Batch(List<Item> items,Due nextCursor){
        public Batch {items=List.copyOf(items);}
    }
    private final RoutingCoordinator coordinator;
    public RoutingWorker(RoutingCoordinator coordinator){this.coordinator=Objects.requireNonNull(coordinator);}
    public Batch runBatch(int limit,Due after){
        var due=coordinator.due(limit,after);
        var items=new ArrayList<Item>();
        for(var item:due){
            try{
                var result=coordinator.processDue(item);
                items.add(new Item(item.key(),result.outcome(),null));
            }catch(RuntimeException e){
                // One failed transaction never prevents processing the other keys.
                items.add(new Item(item.key(),null,"ROUTING_PROCESS_FAILED"));
            }
        }
        return new Batch(items,due.size()==limit?due.getLast():null);
    }
}

