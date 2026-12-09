package com.atlantic.crm.proposal;

import com.atlantic.crm.attachment.AttachmentService;
import com.atlantic.crm.message.FakeMessageOutbox;
import java.util.Objects;

/** Explicit laboratory composition, never a default bean or worker grant. */
public record ProposalDispatchSupport(AttachmentService attachments,FakeMessageOutbox outbox){
    public ProposalDispatchSupport{Objects.requireNonNull(attachments);Objects.requireNonNull(outbox);}
}
