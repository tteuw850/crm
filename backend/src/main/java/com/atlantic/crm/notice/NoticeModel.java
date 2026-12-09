package com.atlantic.crm.notice;

import com.atlantic.crm.identity.IdentityDtos.RoleCode;
import java.time.Instant;
import java.util.*;

public final class NoticeModel {
    private NoticeModel(){}
    public enum Audience { GLOBAL, TEAMS }
    public record Publish(String title,String content,Audience audience,Set<UUID> teamIds,
                          Instant validFrom,Instant validUntil) {
        public Publish { teamIds=Set.copyOf(teamIds); }
    }
    public record View(UUID id,String title,String content,Audience audience,
                       Instant validFrom,Instant validUntil) {}
    public record Page(List<View> items,UUID nextCursor) {
        public Page { items=List.copyOf(items); }
    }
    /** Server-derived snapshot, never accepted from a browser. */
    public record Access(UUID actorId,RoleCode role,boolean readApproved,
                         boolean publishApproved,boolean globalPublishApproved,
                         Set<UUID> activeTeamIds,Set<UUID> publishableTeamIds,long authzVersion,boolean historyApproved) {
        public Access(UUID actorId,RoleCode role,boolean readApproved,boolean publishApproved,boolean globalPublishApproved,Set<UUID> activeTeamIds,Set<UUID> publishableTeamIds){
            this(actorId,role,readApproved,publishApproved,globalPublishApproved,activeTeamIds,publishableTeamIds,0,false);
        }
        public Access {
            Objects.requireNonNull(actorId); Objects.requireNonNull(role);
            activeTeamIds=Set.copyOf(activeTeamIds);
            publishableTeamIds=Set.copyOf(publishableTeamIds);
        }
    }
    /** Supplied by approved composition; no production defaults. */
    public record Limits(int title,int content,int targets,int page) {
        public Limits {
            if(title<1||content<1||targets<1||page<1||page>100)
                throw new IllegalArgumentException("INVALID_NOTICE_LIMITS");
        }
    }
    record Stored(UUID id,Publish command) {}
}

