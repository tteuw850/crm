package com.atlantic.crm.conversation;

import com.atlantic.crm.channel.*;
import com.atlantic.crm.identity.IdentityPorts.Principal;
import com.atlantic.crm.message.MessagePolicy;
import com.atlantic.crm.security.AttendancePermissions;
import com.atlantic.crm.attachment.AttachmentPorts;
import com.atlantic.crm.attachment.AttachmentModel.Stored;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import static com.atlantic.crm.conversation.ConversationModel.*;

/** Explicit read-only composition candidate. No Spring bean, grant seed, endpoint or implicit role authority. */
public final class AttendanceReadAccess implements ChannelAccess,ConversationPolicy,MessagePolicy,AttachmentPorts.Policy {
    private static final Set<String> READ=Set.of("channel.read","channel.personal.access","conversation.read","message.read","attachment.read");
    /** Trusted reviewed decision source, never populated from request or role alone. */
    public record Decision(Principal principal,UUID team,ReadScope scope,Set<String> capabilities,Set<UUID> personalOwners){
        public Decision{
            Objects.requireNonNull(principal);Objects.requireNonNull(team);Objects.requireNonNull(scope);
            capabilities=Set.copyOf(capabilities);personalOwners=Set.copyOf(personalOwners);
            if(!READ.containsAll(capabilities)||scope==ReadScope.NONE)throw new IllegalArgumentException("Read-only decision required");
        }
    }
    @FunctionalInterface public interface Decisions {Optional<Decision> current(Principal principal);}
    /** Trusted per-channel authorization; never populated from a request or a role alone. */
    @FunctionalInterface public interface PersonalGrants {
        Set<UUID> channels(Principal principal);
        default String binding(Principal p){return new TreeSet<>(channels(p)).toString();}
    }
    private final JdbcTemplate jdbc;private final Decisions decisions;private final JdbcChannelAccess projection;
    private final PersonalGrants personalGrants;
    public static AttendanceReadAccess approved(JdbcTemplate jdbc,PersonalGrants grants){
        return new AttendanceReadAccess(jdbc,Objects.requireNonNull(grants));
    }
    private AttendanceReadAccess(JdbcTemplate jdbc,PersonalGrants grants){
        this.jdbc=Objects.requireNonNull(jdbc);this.decisions=null;this.personalGrants=grants;
        projection=JdbcChannelAccess.forAttendance(jdbc,(p,caps,teams)->{
            String role=role(p);
            if(role==null||teams.isEmpty()||(!"MASTER".equals(role)&&teams.size()!=1))return empty();
            Set<String> effective=new HashSet<>();
            for(String cap:AttendancePermissions.CAPABILITIES)
                if(AttendancePermissions.effective(role,cap,caps,teams.size()))effective.add(cap);
            if(!effective.containsAll(Set.of("channel.read","conversation.read")))return empty();
            Set<UUID> owners=new HashSet<>();
            if(effective.contains("channel.personal.access")){
                for(UUID id:personalChannels(p)){
                    jdbc.queryForList("select owner_user_id from channels where id=? and kind='WHATSAPP_PERSONAL' and mode='FAKE' and owner_user_id is not null",UUID.class,id).forEach(owners::add);
                }
            }
            return new Scope(effective,teams,owners,Set.of());
        });
    }
    private boolean currentPolicy(){return personalGrants!=null;}
    @Override public boolean remoteSearchApproved(){return currentPolicy();}
    @Override public String authorizationBinding(Principal p){return currentPolicy()?personalGrants.binding(p):"";}
    private Set<UUID> personalChannels(Principal p){return Set.copyOf(Objects.requireNonNull(personalGrants.channels(p)));}
    private String role(Principal p){
        var rows=jdbc.queryForList("select r.code from user_roles ur join roles r on r.id=ur.role_id and r.active where ur.user_id=? and ur.revoked_at is null",String.class,p.userId());
        return rows.size()==1?rows.getFirst():null;
    }
    public AttendanceReadAccess(JdbcTemplate jdbc,Decisions decisions){
        this.jdbc=Objects.requireNonNull(jdbc);this.decisions=Objects.requireNonNull(decisions);this.personalGrants=null;
        projection=new JdbcChannelAccess(jdbc,(p,caps,teams)->{
            var d=decision(p).orElse(null);
            if(d==null||teams.size()!=1||!teams.contains(d.team()))return empty();
            var role=jdbc.queryForList("select r.code from user_roles ur join roles r on r.id=ur.role_id and r.active where ur.user_id=? and ur.revoked_at is null",String.class,p.userId());
            if(role.size()!=1||!Set.of("MASTER","SUPERVISOR","SELLER_INTERNAL","SELLER_EXTERNAL").contains(role.getFirst())||
                (d.scope()==ReadScope.TEAM&&role.getFirst().startsWith("SELLER_")))return empty();
            var effective=new HashSet<>(d.capabilities());effective.retainAll(caps);
            if(!effective.contains("channel.read"))return empty();
            Set<UUID> owners=effective.contains("channel.personal.access")?d.personalOwners():Set.of();
            return new Scope(effective,Set.of(d.team()),owners,Set.of());
        });
    }
    private static Scope empty(){return new Scope(Set.of(),Set.of(),Set.of(),Set.of());}
    private Optional<Decision> decision(Principal p){
        if(p==null||p.userId()==null)return Optional.empty();
        return Objects.requireNonNull(decisions.current(p)).filter(d->p.equals(d.principal()));
    }
    @Override public Scope lockAndResolve(Principal p){return projection.lockAndResolve(p);}
    @Override public boolean eligibleOwner(UUID owner,List<UUID> teams){return projection.eligibleOwner(owner,teams);}
    @Override public ReadScope readScope(Principal p,Scope scope){
        if(currentPolicy()){
            if(p==null||scope.teamIds().isEmpty()||!scope.has("channel.read")||!scope.has("conversation.read"))return ReadScope.NONE;
            String role=role(p);
            if("MASTER".equals(role)||"SUPERVISOR".equals(role)&&scope.teamIds().size()==1)return ReadScope.TEAM;
            if(AttendancePermissions.seller(role)&&scope.teamIds().size()==1)
                return scope.has("conversation.claim")?ReadScope.ELIGIBLE_QUEUE:ReadScope.OWN;
            return ReadScope.NONE;
        }
        var d=decision(p).orElse(null);
        if(d==null||scope.teamIds().size()!=1||!scope.teamIds().contains(d.team())||!scope.has("channel.read")||!scope.has("conversation.read"))return ReadScope.NONE;
        return d.scope();
    }
    private boolean channelVisible(Principal p,Scope scope,Conversation c){
        if(c==null||!scope.teamIds().contains(c.teamId()))return false;
        var channel=jdbc.query("""
            select kind,mode,owner_user_id from channels where id=?
            """,(r,n)->new ChannelRef(c.channelId(),r.getString(1),r.getString(2),r.getObject(3,UUID.class),
                jdbc.queryForList("select team_id from channel_teams where channel_id=?",UUID.class,c.channelId())),c.channelId());
        if(channel.size()!=1)return false;
        var ch=channel.getFirst();
        return "FAKE".equals(ch.mode())&&ch.teams().size()==1&&ch.teams().contains(c.teamId())&&
            (!"WHATSAPP_PERSONAL".equals(ch.kind())||(ch.owner()!=null&&scope.has("channel.personal.access")&&scope.personalReadOwners().contains(ch.owner())&&eligibleOwner(ch.owner(),List.of(c.teamId()))&&
                (!currentPolicy()||personalChannels(p).contains(ch.id()))));
    }
    @Override public boolean approved(Principal p,String capability,Conversation c){
        if(!"conversation.read".equals(capability)||c==null)return false;
        Scope s=lockAndResolve(p);ReadScope read=readScope(p,s);
        if(read==ReadScope.NONE||!channelVisible(p,s,c))return false;
        if(c.contactId()!=null&&!contactVisible(p,c.contactId(),c.teamId()))return false;
        return switch(read){
            case TEAM -> true;
            case OWN -> p.userId().equals(c.assigneeId());
            case ELIGIBLE_QUEUE -> p.userId().equals(c.assigneeId())||(c.assigneeId()==null&&(c.state()==State.WAITING||c.state()==State.ESCALATED)&&eligibleQueueOwner(p,c));
            case NONE -> false;
        };
    }
    private boolean eligibleQueueOwner(Principal p,Conversation c){
        if(currentPolicy()&&!lockAndResolve(p).has("conversation.claim"))return false;
        if(!eligibleOwner(p.userId(),List.of(c.teamId())))return false;
        // Even explicit queue decisions cannot expose another owner's unassigned personal-channel metadata.
        return Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from channels where id=? and (kind<>'WHATSAPP_PERSONAL' or owner_user_id=?))",Boolean.class,c.channelId(),p.userId()));
    }
    @Override public boolean contactVisible(Principal p,UUID contact,UUID team){
        if(contact==null||team==null)return false;
        Scope s=lockAndResolve(p);ReadScope read=readScope(p,s);
        if(read==ReadScope.NONE||!s.teamIds().contains(team)||(!currentPolicy()&&!decision(p).map(d->d.capabilities().contains("conversation.read")).orElse(false)))return false;
        // A109 authorization is separate; contact details never follow from conversation access alone.
        if(!Boolean.TRUE.equals(jdbc.queryForObject("""
            select exists(select 1 from users u join user_roles ur on ur.user_id=u.id and ur.revoked_at is null
            join roles r on r.id=ur.role_id and r.active join role_permissions rp on rp.role_id=r.id and rp.revoked_at is null
            join permissions p on p.id=rp.permission_id where u.id=? and p.code='customer.read')
            """,Boolean.class,p.userId())))return false;
        // TEAM grants still cannot widen the approved commercial customer ceiling.
        return Boolean.TRUE.equals(jdbc.queryForObject("""
            select exists(select 1 from customers c join user_roles ur on ur.user_id=? and ur.revoked_at is null
            join roles r on r.id=ur.role_id and r.active
            where c.id=? and c.team_id=? and c.active and
            (r.code in ('MASTER','SUPERVISOR') or (r.code in ('SELLER_INTERNAL','SELLER_EXTERNAL') and c.owner_user_id=?)))
            """,Boolean.class,p.userId(),contact,team,p.userId()));
    }
    @Override public boolean eligible(Principal p,UUID candidate,UUID team,ChannelRef ch){
        if(p==null||candidate==null||!candidate.equals(p.userId())||ch==null||!ch.teams().equals(List.of(team))||!"FAKE".equals(ch.mode()))return false;
        Scope s=lockAndResolve(p);
        if(currentPolicy()){
            String role=role(p);
            return s.has("conversation.claim")&&AttendancePermissions.manualRole(role)&&s.teamIds().contains(team)&&
                (!"WHATSAPP_PERSONAL".equals(ch.kind())||candidate.equals(ch.owner())&&s.personalReadOwners().contains(candidate)&&personalChannels(p).contains(ch.id()))&&
                ("SUPERVISOR".equals(role)||eligibleOwner(candidate,List.of(team)));
        }
        return readScope(p,s)==ReadScope.ELIGIBLE_QUEUE&&s.teamIds().contains(team)&&
            (!"WHATSAPP_PERSONAL".equals(ch.kind())||candidate.equals(ch.owner())&&s.personalReadOwners().contains(candidate))&&eligibleOwner(candidate,List.of(team));
    }
    @Override public boolean personalAction(Principal p,Action action,ChannelRef ch){return false;}
    @Override public boolean readContent(Principal p,Conversation c){
        if(c==null||!approved(p,"conversation.read",c))return false;
        if(metadataOnly(p,c))return false;
        if(!currentPolicy()&&c.assigneeId()==null)return false;
        return lockAndResolve(p).has("message.read");
    }
    @Override public boolean metadataOnly(Principal p,Conversation c){
        if(!AttendancePermissions.seller(role(p)))return false;
        if(!p.userId().equals(c.assigneeId())||c.state()==State.WAITING||c.state()==State.ESCALATED)return true;
        if(c.state()==State.CLOSED&&currentPolicy()){
            // An offer may be closed before it was accepted. Require the actual transition proof.
            return !Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select 1 from conversation_events where conversation_id=? and episode_id=?
                    and aggregate_version=? and event_type='conversation.closed'
                    and previous_state='IN_PROGRESS' and next_state='CLOSED')
                """,Boolean.class,c.id(),c.episodeId(),c.version()));
        }
        return false;
    }
    @Override public boolean read(Principal p,Conversation c,Stored a){
        return a!=null&&c!=null&&c.id().equals(a.conversationId())&&c.channelId().equals(a.channelId())&&
            readContent(p,c)&&lockAndResolve(p).has("attachment.read")&&
            (a.messageId()!=null||p.userId().equals(a.creatorId()));
    }
    @Override public boolean create(Principal p,Conversation c){return false;}
    @Override public boolean link(Principal p,Conversation c,Stored a,UUID messageId){return false;}
    @Override public Optional<AttachmentPorts.Rules> rules(Principal p,Conversation c){return Optional.empty();}
}

