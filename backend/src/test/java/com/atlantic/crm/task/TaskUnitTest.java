package com.atlantic.crm.task;

import com.atlantic.crm.identity.IdentityException;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.atlantic.crm.task.TaskModel.*;

class TaskUnitTest {
    static final Instant NOW=Instant.parse("2026-11-26T15:00:00Z");
    static final UUID USER=UUID.randomUUID(),TEAM=UUID.randomUUID();
    @Test void overdueUsesStrictUtcBoundary(){
        assertFalse(overdue(Status.OPEN,NOW,NOW));
        assertTrue(overdue(Status.OPEN,NOW.minusSeconds(1),NOW));
        assertFalse(overdue(Status.COMPLETED,NOW.minusSeconds(1),NOW));
        assertFalse(overdue(Status.CANCELLED,NOW.minusSeconds(1),NOW));
    }
    @Test void draftValidation(){
        assertThrows(IdentityException.class,()->validate(new Draft(" ",null,USER,Priority.NORMAL,NOW,null)));
        assertThrows(IdentityException.class,()->validate(new Draft("Task",null,USER,Priority.NORMAL,null,null)));
        assertThrows(IdentityException.class,()->validate(new Draft("Task",null,USER,Priority.NORMAL,Instant.MAX,null)));
        assertThrows(IdentityException.class,()->validate(new Draft("Task","x".repeat(4001),USER,Priority.NORMAL,NOW,null)));
        assertEquals("Task",validate(new Draft(" Task ",null,USER,Priority.URGENT,NOW,null)).title());
    }
    @Test void terminalStatesDoNotReopen(){
        assertDoesNotThrow(()->transition(Status.OPEN,Status.COMPLETED));
        assertDoesNotThrow(()->transition(Status.OPEN,Status.CANCELLED));
        assertThrows(IdentityException.class,()->transition(Status.COMPLETED,Status.OPEN));
        assertThrows(IdentityException.class,()->transition(Status.CANCELLED,Status.COMPLETED));
    }
    @Test void unknownInputIsRejected(){
        var input=new HashMap<String,Object>();
        input.put("title","Task");input.put("assigneeId",USER.toString());input.put("priority","NORMAL");input.put("dueAt",NOW.toString());
        assertEquals(USER,TaskInput.create(input).assigneeId());
        input.put("leadId",UUID.randomUUID().toString());
        assertThrows(IdentityException.class,()->TaskInput.create(input));
        input.remove("leadId");input.put("dueAt","2026-11-26");
        assertThrows(IdentityException.class,()->TaskInput.create(input));
        assertThrows(IdentityException.class,()->TaskInput.filter(Map.of("limit","101")));
        assertThrows(IdentityException.class,()->TaskInput.transition(Map.of("expectedVersion",-1)));
    }
    @Test void exactPersistedCapabilityRequired(){
        var actor=new TaskPolicy.Actor(USER,0,"MASTER",TEAM,Set.of("customer.read"));
        TaskPolicy policy=new TaskPolicy(){
            public Optional<Grant> grant(Actor a,Operation op){return Optional.of(new Grant("customer.read",Scope.GLOBAL));}
            public boolean mayAssign(Actor a,UUID u,UUID t){return false;}
            public boolean mayLinkCustomer(Actor a,UUID c,UUID u,UUID t){return false;}
        };
        assertThrows(IdentityException.class,()->TaskPolicy.require(policy,actor,Operation.READ));
        assertFalse(TaskPolicy.visible(actor,Scope.OWN,UUID.randomUUID(),TEAM));
        assertFalse(TaskPolicy.visible(actor,Scope.TEAM,USER,UUID.randomUUID()));
    }
}
