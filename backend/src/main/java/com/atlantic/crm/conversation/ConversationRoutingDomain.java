package com.atlantic.crm.conversation;

import com.atlantic.crm.identity.IdentityException;
import com.atlantic.crm.identity.IdentityDtos.*;
import com.atlantic.crm.identity.IdentityPorts.Principal;
import com.atlantic.crm.identity.IdentityPorts.Audit;
import com.atlantic.crm.identity.IdentityPorts.Event;
import com.atlantic.crm.routing.*;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static com.atlantic.crm.conversation.ConversationModel.*;
import static com.atlantic.crm.routing.RoutingLifecycle.*;

/**
 * A215-A217 candidate bridge to the existing A204 repository.
 * Explicit authority is mandatory; never registered as a production bean.
 * All cooperating writers must acquire the shared identity invariant lock.
 */
public final class ConversationRoutingDomain implements DomainPort {
    public record Grant(Principal principal,String capability){
        public Grant{Objects.requireNonNull(principal);Objects.requireNonNull(capability);}
    }
    public record AlertGrant(Grant grant,boolean global,Set<UUID> teams){
        public AlertGrant{Objects.requireNonNull(grant);teams=Set.copyOf(teams);}
    }
    public interface Authority {
        /** Resolve current authenticated session/job and explicit conversation/channel/team scope. */
        Optional<Grant> operation(Key key,Operation operation,Conversation conversation,ChannelRef channel);
        /** Explicit authorization for internal queue scanning, not a browser session. */
        Optional<Grant> worker();
        Optional<AlertGrant> alerts();
        boolean sellerAllowed(Grant grant,Operation operation,Conversation conversation,ChannelRef channel,UUID seller);
        BusinessCalendar calendar(Grant grant,UUID team);
    }
    private record Authorized(Locked locked,Grant grant){}
    private final JdbcTemplate jdbc;
    private final ConversationRepository repo;
    private final Authority authority;
    private final Audit audit;
    private final RoutingTechnicalAccess technical;
    private final AttendanceReadAccess eligibility;
    private final java.util.function.Function<UUID,BusinessCalendar> technicalCalendar;
    public ConversationRoutingDomain(JdbcTemplate jdbc,Authority authority,Audit audit){
        this.jdbc=Objects.requireNonNull(jdbc);this.repo=new ConversationRepository(jdbc);
        this.authority=Objects.requireNonNull(authority);this.audit=Objects.requireNonNull(audit);
        technical=null;eligibility=null;technicalCalendar=null;
    }
    private ConversationRoutingDomain(JdbcTemplate jdbc,RoutingTechnicalAccess technical,AttendanceReadAccess.PersonalGrants grants,
            java.util.function.Function<UUID,BusinessCalendar> calendar){
        this.jdbc=Objects.requireNonNull(jdbc);repo=new ConversationRepository(jdbc);
        this.technical=Objects.requireNonNull(technical);eligibility=AttendanceReadAccess.approved(jdbc,grants);
        technicalCalendar=Objects.requireNonNull(calendar);authority=null;audit=null;
    }
    /** Explicit worker-only composition, not a human operation or scheduler. */
    public static ConversationRoutingDomain technical(JdbcTemplate jdbc,RoutingTechnicalAccess access,
            AttendanceReadAccess.PersonalGrants grants,java.util.function.Function<UUID,BusinessCalendar> calendar){
        return new ConversationRoutingDomain(jdbc,access,grants,calendar);
    }
    private boolean technicalSeller(Conversation c,ChannelRef ch,UUID seller){
        var versions=jdbc.queryForList("select authz_version from users where id=? and status='ACTIVE'",Long.class,seller);
        if(versions.size()!=1)return false;
        // Candidate authorization projection, never a session or worker actor.
        var p=new Principal(seller,versions.getFirst());
        return eligibility.eligible(p,seller,c.teamId(),ch)&&
            (c.contactId()==null||eligibility.contactVisible(p,c.contactId(),c.teamId()));
    }
    private void lockIdentity(){
        if(!TransactionSynchronizationManager.isActualTransactionActive()||
           !TransactionSynchronizationManager.hasResource(Objects.requireNonNull(jdbc.getDataSource())))
            throw new IllegalStateException("ROUTING_TRANSACTION_REQUIRED");
        if(jdbc.queryForList("select id from roles where code='MASTER' and active=true for update",UUID.class).size()!=1)
            throw new IdentityException(503,"IDENTITY_DEPENDENCY_UNAVAILABLE");
    }
    private Optional<RoleCode> role(Grant g){
        var p=g.principal();
        if(p.userId()==null||g.capability().isBlank())return Optional.empty();
        var roles=jdbc.queryForList("""
            select r.code from users u join user_roles ur on ur.user_id=u.id and ur.revoked_at is null
            join roles r on r.id=ur.role_id and r.active
            where u.id=? and u.status='ACTIVE' and u.authz_version=? and u.password_hash like '$argon2id$%'
            and (select count(*) from user_roles x where x.user_id=u.id and x.revoked_at is null)=1
            and exists(select 1 from role_permissions rp join permissions p on p.id=rp.permission_id
                where rp.role_id=r.id and rp.revoked_at is null and p.code=?)
            """,String.class,p.userId(),p.authzVersion(),g.capability());
        return roles.size()==1?Optional.of(RoleCode.valueOf(roles.getFirst())):Optional.empty();
    }
    private Set<UUID> teams(UUID user){
        return Set.copyOf(jdbc.queryForList("""
            select t.id from teams t join team_members m on m.team_id=t.id
            where t.active and m.user_id=? and m.left_at is null
            """,UUID.class,user));
    }
    private boolean hasClaim(UUID user){
        return Boolean.TRUE.equals(jdbc.queryForObject("""
            select count(distinct p.code)=2 from user_roles ur join roles r on r.id=ur.role_id and r.active
                join role_permissions rp on rp.role_id=r.id and rp.revoked_at is null
                join permissions p on p.id=rp.permission_id
                where ur.user_id=? and ur.revoked_at is null and p.code in ('conversation.claim','routing.participate')
            """,Boolean.class,user));
    }
    private List<RoutingSelector.Seller> roster(Grant grant,Operation op,Conversation c,ChannelRef ch){
        return jdbc.query("""
            select u.id,u.status,s.type,s.active,s.routing_status from users u
            join seller_profiles s on s.user_id=u.id
            join user_roles ur on ur.user_id=u.id and ur.revoked_at is null
            join roles r on r.id=ur.role_id and r.active
            where r.code='SELLER_INTERNAL' and s.type='INTERNAL' and u.status='ACTIVE'
            and u.password_hash like '$argon2id$%'
            and (select count(*) from user_roles x where x.user_id=u.id and x.revoked_at is null)=1
            and exists(select 1 from team_members m where m.user_id=u.id and m.team_id=? and m.left_at is null)
            order by u.id
            """,(r,n)->{
                UUID id=r.getObject("id",UUID.class);
                return new RoutingSelector.Seller(id,UserStatus.valueOf(r.getString("status")),
                    SellerType.valueOf(r.getString("type")),r.getBoolean("active"),
                    RoutingStatus.valueOf(r.getString("routing_status")),teams(id),
                    hasClaim(id)&&(technical==null?authority.sellerAllowed(grant,op,c,ch,id):technicalSeller(c,ch,id)));
            },c.teamId());
    }
    private Optional<Authorized> resolve(Key key,Operation op){
        lockIdentity();
        var old=repo.get(key.conversationId(),true);
        if(old.isEmpty())return Optional.empty();
        var c=old.get();
        if(!key.episodeId().equals(c.episodeId())||!key.teamId().equals(c.teamId()))return Optional.empty();
        var ch=repo.channel(c.channelId()).orElse(null);
        if(ch==null||!"FAKE".equals(ch.mode())||!ch.teams().contains(c.teamId()))return Optional.empty();
        Grant grant=null;
        if(technical!=null){
            if(op!=Operation.WORKER||!ch.teams().equals(List.of(c.teamId())))return Optional.empty();
            technical.requireProcess(key);
        }else{
            var requested=authority.operation(key,op,c,ch);
            if(requested.isEmpty()||role(requested.get()).isEmpty())return Optional.empty();
            grant=requested.get();
            if(op==Operation.CALENDAR_CHANGE&&(!"routing.calendar.manage".equals(grant.capability())||role(grant).orElse(null)!=RoleCode.MASTER))return Optional.empty();
            if(op!=Operation.HUMAN_RESPONSE&&op!=Operation.CALENDAR_CHANGE&&!"conversation.assign".equals(grant.capability()))
                return Optional.empty();
        }
        var id=repo.identity(c.channelId(),c.channelIdentityId()).orElse(null);
        if(id==null||!Objects.equals(id.contactId(),c.contactId()))return Optional.empty();
        UUID owner=null;
        if(c.contactId()!=null){
            var owners=jdbc.queryForList("select owner_user_id from customers where id=? and team_id=? and active",UUID.class,c.contactId(),c.teamId());
            if(owners.size()!=1||owners.getFirst()==null)return Optional.empty();
            owner=owners.getFirst();
        }
        boolean enabled=Boolean.TRUE.equals(jdbc.queryForObject("select state='ENABLED' from channels where id=?",Boolean.class,ch.id()));
        boolean teamActive=Boolean.TRUE.equals(jdbc.queryForObject("select active from teams where id=?",Boolean.class,c.teamId()));
        // The A205 persisted acceptance is evidence; do not trust a queued message
        // or a bare timestamp. Require a preceding inbound in the same episode.
        Timestamp proof=jdbc.queryForObject("""
            select min(m.accepted_at) from messages m where m.conversation_id=? and m.episode_id=? and m.channel_id=?
            and m.direction='OUTBOUND' and m.actor_type='HUMAN' and m.actor_id is not null
            and m.status in ('SENT','DELIVERED','READ') and m.provider_message_id is not null
            and m.accepted_at>=m.created_at
            and exists(select 1 from messages i where i.conversation_id=m.conversation_id and i.episode_id=m.episode_id
              and i.channel_id=m.channel_id and i.direction='INBOUND' and i.sequence<m.sequence and i.received_at<=m.created_at)
            """,Timestamp.class,c.id(),c.episodeId(),c.channelId());
        Instant accepted=proof==null?null:proof.toInstant();
        if(c.firstHumanResponseAt()!=null){
            if(accepted==null||accepted.isAfter(c.firstHumanResponseAt()))return Optional.empty();
            // Later-arriving older evidence must not restart or rewrite a completed SLA.
            accepted=c.firstHumanResponseAt();
        }
        var candidates=roster(grant,op,c,ch);
        var snapshot=accepted==null?c:new Conversation(c.id(),c.channelId(),c.channelIdentityId(),c.contactId(),c.leadId(),
            c.teamId(),c.assigneeId(),c.state(),c.version(),c.episodeId(),c.createdAt(),c.updatedAt(),c.lastActivityAt(),
            c.waitingSince(),accepted,c.closedAt());
        var locked=new Locked(new RoutingSelector.Snapshot(snapshot,ch,teamActive,true,owner,candidates,null),
            enabled,technical==null?authority.calendar(grant,c.teamId()):technicalCalendar.apply(c.teamId()));
        return Optional.of(new Authorized(locked,grant));
    }
    @Override public Optional<Locked> lock(Key key,Operation operation){return resolve(key,operation).map(Authorized::locked);}
    @Override public void transition(Conversation expected,Operation operation,Transition change,UUID seller,Instant now){
        var key=new Key(expected.id(),expected.episodeId(),expected.teamId());
        var a=resolve(key,operation).orElseThrow(()->new IdentityException(403,"FORBIDDEN"));
        var l=a.locked();var c=l.snapshot().conversation();
        if(!c.equals(expected)||!l.channelEnabled()||!l.snapshot().teamActive()||c.firstHumanResponseAt()!=null)
            throw new IdentityException(409,"ROUTING_CONFLICT");
        if(change==Transition.OFFER){
            var decision=new RoutingSelector().manual(l.snapshot(),seller);
            if(decision.outcome()!=RoutingSelector.Outcome.SELECTED)throw new IdentityException(409,"SELLER_NOT_ELIGIBLE");
        }else if(!Objects.equals(c.assigneeId(),seller)||(c.state()!=State.WAITING&&c.state()!=State.IN_PROGRESS)){
            throw new IdentityException(409,"ROUTING_CONFLICT");
        }
        if(change!=Transition.OFFER&&operation!=Operation.WORKER)throw new IdentityException(403,"FORBIDDEN");
        var next=new Conversation(c.id(),c.channelId(),c.channelIdentityId(),c.contactId(),c.leadId(),c.teamId(),
            change==Transition.OFFER?seller:null,change==Transition.ESCALATE?State.ESCALATED:State.WAITING,
            Math.addExact(c.version(),1),c.episodeId(),c.createdAt(),now,c.lastActivityAt(),c.waitingSince(),null,null);
        var event=switch(change){case OFFER->"assignment.offered";case RELEASE->"assignment.expired";case ESCALATE->"conversation.escalated";};
        UUID actor=technical==null?a.grant().principal().userId():null,correlation=UUID.randomUUID();
        repo.update(c,next);repo.event(c,next,event,actor,correlation);
        if(technical==null)audit.success(new Event(actor,event,"CONVERSATION",c.id(),"SUCCESS",null,correlation,now,Map.of()));
        else technical.requireProcess(key);
    }
    @Override public void recordFirstResponse(Conversation expected,Operation operation,Instant first,Instant now){
        var key=new Key(expected.id(),expected.episodeId(),expected.teamId());
        var a=resolve(key,operation).orElseThrow(()->new IdentityException(403,"FORBIDDEN"));
        var verified=a.locked().snapshot().conversation();
        if(!verified.equals(expected)||!Objects.equals(first,verified.firstHumanResponseAt())||first.isAfter(now))
            throw new IdentityException(409,"ROUTING_RESPONSE_CONFLICT");
        var c=repo.get(expected.id(),true).orElseThrow();
        // The closed episode is historical; never reopen it or change its waiting state.
        if(c.state()==State.CLOSED||c.closedAt()!=null)return;
        int episode=jdbc.update("""
            update conversation_episodes set first_human_response_at=?
            where conversation_id=? and id=? and closed_at is null and opened_at<=?
            and (first_human_response_at is null or first_human_response_at=?)
            """,Timestamp.from(first),c.id(),c.episodeId(),Timestamp.from(first),Timestamp.from(first));
        if(episode!=1)throw new IdentityException(409,"ROUTING_RESPONSE_CONFLICT");
        if(Objects.equals(c.firstHumanResponseAt(),first))return;
        if(c.firstHumanResponseAt()!=null)throw new IdentityException(409,"ROUTING_RESPONSE_CONFLICT");
        var next=new Conversation(c.id(),c.channelId(),c.channelIdentityId(),c.contactId(),c.leadId(),c.teamId(),
            c.assigneeId(),c.state(),Math.addExact(c.version(),1),c.episodeId(),c.createdAt(),now,
            c.lastActivityAt(),c.waitingSince(),first,c.closedAt());
        UUID actor=technical==null?a.grant().principal().userId():null,correlation=UUID.randomUUID();
        String event="routing.first_human_response";
        repo.update(c,next);repo.event(c,next,event,actor,correlation);
        if(technical==null)audit.success(new Event(actor,event,"CONVERSATION",c.id(),"SUCCESS",null,correlation,now,Map.of()));
        else technical.requireProcess(key);
    }
    @Override public boolean workerApproved(){
        lockIdentity();
        if(technical!=null){technical.requireProcessing();return true;}
        return authority.worker().filter(g->"conversation.assign".equals(g.capability())&&role(g).isPresent()).isPresent();
    }
    @Override public AlertAccess alertAccess(){
        lockIdentity();
        if(technical!=null)return new AlertAccess(false,false,Set.of());
        var candidate=authority.alerts();
        if(candidate.isEmpty())return new AlertAccess(false,false,Set.of());
        var a=candidate.get();var role=role(a.grant());
        if(role.isEmpty())return new AlertAccess(false,false,Set.of());
        if(role.get()==RoleCode.MASTER&&a.global())return new AlertAccess(true,true,Set.of());
        if(role.get()==RoleCode.SUPERVISOR&&!a.global()&&teams(a.grant().principal().userId()).containsAll(a.teams()))
            return new AlertAccess(true,false,a.teams());
        return new AlertAccess(false,false,Set.of());
    }
}

