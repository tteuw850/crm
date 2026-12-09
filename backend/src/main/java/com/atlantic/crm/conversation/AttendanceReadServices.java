package com.atlantic.crm.conversation;

import java.time.Clock;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.ObjectMapper;
import com.atlantic.crm.identity.IdentityException;
import com.atlantic.crm.identity.IdentityCursor;
import com.atlantic.crm.identity.IdentityPorts.*;
import com.atlantic.crm.message.*;
import com.atlantic.crm.attachment.*;
import com.atlantic.crm.attachment.AttachmentPorts.PrivateStorage;
import static com.atlantic.crm.conversation.ConversationModel.*;

/** Read-only composition of the actual repositories/services. No controller, automatic bean,
 * ingress, write port or default decision source. Only trusted callers in a reviewed composition. */
public final class AttendanceReadServices {
    private final ConversationService conversations;
    private final MessageHistoryService messages;
    private final AttachmentService attachments;
    public AttendanceReadServices(JdbcTemplate jdbc,AttendanceReadAccess.Decisions decisions,Sessions sessions,
           Audit audit,IdentityCursor cursor,PrivateStorage storage,Clock clock,ObjectMapper json,PlatformTransactionManager tm){
        this(jdbc,new AttendanceReadAccess(jdbc,decisions),sessions,audit,cursor,storage,clock,json,tm);
    }
    public static AttendanceReadServices approved(JdbcTemplate jdbc,AttendanceReadAccess.PersonalGrants grants,Sessions sessions,
           Audit audit,IdentityCursor cursor,PrivateStorage storage,Clock clock,ObjectMapper json,PlatformTransactionManager tm){
        return new AttendanceReadServices(jdbc,AttendanceReadAccess.approved(jdbc,grants),sessions,audit,cursor,storage,clock,json,tm);
    }
    private AttendanceReadServices(JdbcTemplate jdbc,AttendanceReadAccess access,Sessions sessions,
           Audit audit,IdentityCursor cursor,PrivateStorage storage,Clock clock,ObjectMapper json,PlatformTransactionManager tm){
        Objects.requireNonNull(storage);

        Idempotency denied=(k,h,n,e)->{throw new IdentityException(403,"ATTENDANCE_READ_ONLY");};
        var readonly=new PrivateStorage(){
            public void put(UUID id,byte[] bytes){throw new IdentityException(403,"ATTENDANCE_READ_ONLY");}
            public Optional<byte[]> get(UUID id,long max){return storage.get(id,max);}
        };
        conversations=new ConversationService(new ConversationRepository(jdbc),access,access,sessions,denied,audit,cursor,clock,json,tm);
        messages=new MessageHistoryService(new MessageRepository(jdbc),access,access,access,sessions,audit,cursor,clock,tm);
        attachments=new AttachmentService(new AttachmentRepository(jdbc),access,access,access,access,sessions,audit,denied,
            readonly,bytes->Optional.empty(),(bytes,mime)->AttachmentPorts.Verdict.UNAVAILABLE,json,clock,tm);
    }
    public Page list(Filter filter){return conversations.list(filter);}
    public ConversationService.InboxPage inbox(Filter filter){return conversations.listInbox(filter);}
    public ConversationService.InboxRow inboxDetail(UUID conversation){return conversations.getInbox(conversation);}
    public View detail(UUID conversation){return conversations.get(conversation);}
    public Optional<ConversationService.CustomerSummary> customer(UUID conversation){return conversations.customerSummary(conversation);}
    public Optional<ConversationService.RoutingSummary> routing(UUID conversation){return conversations.routingSummary(conversation);}
    public MessageModel.Page history(UUID conversation,int limit,String cursor){return messages.list(conversation,limit,cursor);}
    public AttachmentModel.Download download(UUID conversation,UUID attachment){return attachments.download(conversation,attachment);}
}

