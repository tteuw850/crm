package com.atlantic.crm.routing;

import com.atlantic.crm.conversation.ConversationModel.State;
import com.atlantic.crm.identity.IdentityException;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import static com.atlantic.crm.routing.RoutingLifecycle.*;

/** A215/A216 isolated transaction coordinator. No Spring bean or public endpoint. */
public final class RoutingCoordinator {
    private final JdbcRoutingStore store;
    private final DomainPort domain;
    private final Clock clock;
    private final RoutingSelector selector=new RoutingSelector();
    private final TransactionTemplate tx;
    public RoutingCoordinator(JdbcRoutingStore store,DomainPort domain,Clock clock,PlatformTransactionManager manager){
        this.store=Objects.requireNonNull(store);this.domain=Objects.requireNonNull(domain);this.clock=Objects.requireNonNull(clock);
        tx=new TransactionTemplate(Objects.requireNonNull(manager));
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }
    private Instant now(){return clock.instant().truncatedTo(ChronoUnit.MICROS);}
    private static Result result(Outcome o){return new Result(o,null,null);}
    public Result automatic(Key k){return run(k,Operation.AUTOMATIC,null);}
    public Result recalculateCalendar(Key k){return run(k,Operation.CALENDAR_CHANGE,null);}
    public Result manual(Key k,UUID seller){return run(k,Operation.MANUAL,Objects.requireNonNull(seller));}
    public Result processDue(Key k){return run(k,Operation.WORKER,null);}
    Result processDue(Due due){Objects.requireNonNull(due);return Objects.requireNonNull(tx.execute(status->apply(due.key(),Operation.WORKER,null,due)));}
    /** Call from the trusted accepted-human-message transaction, after updating the episode. */
    public Result recordHumanResponse(Key k){return run(k,Operation.HUMAN_RESPONSE,null);}

    private Result run(Key key,Operation operation,UUID target){
        Objects.requireNonNull(key);
        return Objects.requireNonNull(tx.execute(status->apply(key,operation,target,null)));
    }
    private Result apply(Key k,Operation op,UUID target,Due expected){
        if(op==Operation.WORKER&&!domain.workerApproved())return result(Outcome.BLOCKED);
        var locked=domain.lock(k,op);
        if(locked.isEmpty())return result(Outcome.BLOCKED);
        var l=locked.get();var s=l.snapshot();var c=s.conversation();
        if(!s.operationApproved()||!k.conversationId().equals(c.id())||
            !k.episodeId().equals(c.episodeId())||!k.teamId().equals(c.teamId())||
            !Objects.equals(c.channelId(),s.channel().id())||!"FAKE".equals(s.channel().mode()))
            return result(Outcome.BLOCKED);
        // The domain lock precedes any routing locks; the adapter must hold identity
        // and conversation locks until the enclosing transaction commits.
        var existing=store.lockCycle(k);var now=now();
        if(existing.isPresent()&&!existing.get().key().equals(k))return result(Outcome.BLOCKED);
        var cycle=existing.orElse(null);
        if(expected!=null&&(cycle==null||cycle.state()!=expected.state()||cycle.expired()!=expected.expired()||!Objects.equals(cycle.nextCheck(),expected.at())))return result(Outcome.NOT_DUE);
        if(cycle!=null && (cycle.state()==CycleState.ANSWERED||cycle.state()==CycleState.ESCALATED||cycle.state()==CycleState.CANCELLED))
            return result(Outcome.ALREADY_TERMINAL);
        var active=cycle==null?Optional.<Attempt>empty():store.active(k);
        if(cycle!=null && (cycle.state()==CycleState.OFFERED)!=active.isPresent())
            throw new IllegalStateException("ROUTING_INVARIANT");
        if(c.firstHumanResponseAt()!=null){
            var first=c.firstHumanResponseAt();
            if(first.isAfter(now)||c.createdAt()==null||first.isBefore(c.createdAt()))return result(Outcome.BLOCKED);
            if(cycle==null)return result(Outcome.NOT_DUE);
            domain.recordFirstResponse(c,op,first,now);
            if(active.isPresent()){
                var a=active.get();
                store.finish(a,first.isBefore(a.assignedAt())?AttemptState.CANCELLED:AttemptState.ANSWERED,now);
            }
            store.update(cycle,CycleState.ANSWERED,cycle.expired(),first,null);
            return result(Outcome.ANSWERED);
        }
        if(op==Operation.HUMAN_RESPONSE)return result(Outcome.NOT_DUE);
        if(c.state()==State.CLOSED||c.closedAt()!=null||
            (active.isPresent()&&!Objects.equals(c.assigneeId(),active.get().sellerId()))||
            (cycle!=null&&cycle.state()==CycleState.WAITING&&c.assigneeId()!=null)){
            if(cycle==null)return result(Outcome.BLOCKED);
            active.ifPresent(a->store.finish(a,AttemptState.CANCELLED,now));
            store.update(cycle,CycleState.CANCELLED,cycle.expired(),null,null);
            return result(Outcome.CANCELLED);
        }
        if(!l.channelEnabled()||!s.teamActive())return result(Outcome.BLOCKED);
        if(active.isPresent()){
            var a=active.get();
            var saved=store.clock(a);
            boolean changed=!saved.calendar().holidays().equals(l.calendar().holidays());
            if(op==Operation.CALENDAR_CHANGE){
                if(!changed)return result(Outcome.NOT_DUE);
                var remaining=saved.calendar().remainingFrom(saved.checkpoint(),now,Duration.of(saved.remainingMicros(),ChronoUnit.MICROS));
                // An already consumed budget cannot be revived by adding a holiday.
                var deadline=remaining.isZero()?a.deadline():l.calendar().deadlineFrom(now,remaining);
                store.recalculate(a,now,remaining.toNanos()/1000,l.calendar(),deadline);
                store.update(cycle,CycleState.OFFERED,cycle.expired(),null,deadline);
                return new Result(Outcome.RECALCULATED,a.sellerId(),a.id());
            }
            // Calendar writer must recalculate at its effective change instant under lock.
            if(changed)return result(Outcome.BLOCKED);
            if(op!=Operation.WORKER||now.isBefore(a.deadline()))return result(Outcome.NOT_DUE);
            if(c.state()!=State.WAITING&&c.state()!=State.IN_PROGRESS)return result(Outcome.BLOCKED);
            int expired=cycle.expired()+1;
            if(expired!=a.number()||expired>3)throw new IllegalStateException("ROUTING_INVARIANT");
            boolean escalate=expired==3;
            // Domain CAS, expiry, cycle state and alert are one commit.
            domain.transition(c,op,escalate?Transition.ESCALATE:Transition.RELEASE,a.sellerId(),now);
            store.finish(a,AttemptState.EXPIRED,now);
            store.update(cycle,escalate?CycleState.ESCALATED:CycleState.WAITING,expired,null,escalate?null:now);
            if(escalate)store.alert(k,now);
            return new Result(escalate?Outcome.ESCALATED:Outcome.EXPIRED,a.sellerId(),a.id());
        }
        if(op==Operation.CALENDAR_CHANGE)return result(Outcome.NOT_DUE);
        if(op==Operation.WORKER&&(cycle==null||cycle.nextCheck()==null||now.isBefore(cycle.nextCheck())))
            return result(Outcome.NOT_DUE);
        if(c.state()!=State.WAITING||c.assigneeId()!=null)return result(Outcome.BLOCKED);
        if(!l.calendar().isOpen(now)){
            if(cycle!=null)store.update(cycle,CycleState.WAITING,cycle.expired(),null,l.calendar().nextOpen(now));
            return result(Outcome.OUTSIDE_HOURS);
        }
        if(cycle!=null&&cycle.expired()>=3)throw new IllegalStateException("ROUTING_INVARIANT");
        var cursor=store.lockCursor(k.teamId());
        var ordered=new ArrayList<>(s.orderedRoster());
        // Candidate retry policy: the seller who just timed out is not immediately reoffered automatically.
        if(cycle!=null&&cycle.expired()>0&&op!=Operation.MANUAL){
            var previous=store.lastExpiredSeller(k).orElseThrow(()->new IllegalStateException("ROUTING_INVARIANT"));
            ordered.removeIf(x->x.userId().equals(previous));
        }
        // Canonical UUID text ordering, independent of database/Java signed UUID comparison.
        ordered.sort(Comparator.comparing(x->x.userId().toString()));
        // Retain last cursor even if seller left the roster: successor by sorted key.
        UUID selectorCursor=cursor;
        if(cursor!=null&&ordered.stream().noneMatch(x->x.userId().equals(cursor))){
            int index=0;while(index<ordered.size()&&ordered.get(index).userId().toString().compareTo(cursor.toString())<=0)index++;
            Collections.rotate(ordered,-index);selectorCursor=null;
        }
        var normalized=new RoutingSelector.Snapshot(c,s.channel(),s.teamActive(),s.operationApproved(),s.portfolioOwner(),ordered,selectorCursor);
        var d=op==Operation.MANUAL?selector.manual(normalized,target):selector.automatic(normalized);
        if(d.outcome()!=RoutingSelector.Outcome.SELECTED){
            if(d.outcome()==RoutingSelector.Outcome.NO_COVERAGE){
                if(cycle!=null)store.update(cycle,CycleState.WAITING,cycle.expired(),null,now.plusSeconds(60));
                return result(Outcome.NO_COVERAGE);
            }
            return result(Outcome.BLOCKED);
        }
        if(cycle==null){
            store.create(k,now);
            cycle=store.lockCycle(k).orElseThrow();
        }
        var deadline=l.calendar().deadline(now);
        var attempt=new Attempt(UUID.randomUUID(),k,cycle.expired()+1,d.sellerId(),now,deadline,AttemptState.OFFERED,null);
        // Revalidated roster is held under the same domain locks until commit.
        domain.transition(c,op,Transition.OFFER,d.sellerId(),now);
        store.insert(attempt);
        store.initializeClock(attempt,l.calendar());
        if(d.reason()==RoutingSelector.Reason.ROUND_ROBIN)store.advance(k.teamId(),d.sellerId());
        store.update(cycle,CycleState.OFFERED,cycle.expired(),null,deadline);
        return new Result(Outcome.ASSIGNED,d.sellerId(),attempt.id());
    }
    public List<Alert> alerts(int limit){
        if(limit<1||limit>100)throw new IdentityException(400,"INVALID_ALERT_LIMIT");
        return Objects.requireNonNull(tx.execute(status->{
            var a=domain.alertAccess();
            if(a==null||!a.approved())throw new IdentityException(403,"FORBIDDEN");
            return store.alerts(a,limit);
        }));
    }
    List<Due> due(int limit,Due after){
        if(limit<1||limit>100)throw new IllegalArgumentException("INVALID_BATCH");
        return Objects.requireNonNull(tx.execute(status->{
            if(!domain.workerApproved())throw new IdentityException(403,"FORBIDDEN");
            return store.due(now(),limit,after);
        }));
    }
}

