package com.atlantic.crm.proposal;

import com.atlantic.crm.attachment.AttachmentService;
import com.atlantic.crm.conversation.ConversationModel.*;
import com.atlantic.crm.identity.IdentityPorts.Principal;
import com.atlantic.crm.message.*;
import java.util.*;

/** Explicit candidate composition. No bean, controller, default contact mapping or worker authority. */
public final class ProposalOutboxBinding implements FakeMessageOutbox.DocumentBinding {
 @FunctionalInterface public interface DestinationApproval {
  boolean approved(Principal origin,ProposalModel.View proposal,Conversation conversation,ChannelRef channel);
 }
 private final ProposalService proposals;private final AttachmentService attachments;private final DestinationApproval approval;
 public ProposalOutboxBinding(ProposalService proposals,AttachmentService attachments,DestinationApproval approval){
  this.proposals=Objects.requireNonNull(proposals);this.attachments=Objects.requireNonNull(attachments);this.approval=Objects.requireNonNull(approval);
 }
 @Override public void verify(Principal origin,Conversation c,ChannelRef channel,ProposalDocumentRef ref,UUID linkedMessage){
  var view=proposals.authorizeOutboxRevision(origin,ref,c.teamId());
  if(!approval.approved(origin,view,c,channel))throw ProposalErrors.forbidden();
  attachments.verifyOutboxDocument(origin,c.id(),ref.attachmentId(),linkedMessage,ref.sha256());
 }
 @Override public void link(Principal origin,Conversation c,ChannelRef channel,ProposalDocumentRef ref,UUID message,UUID correlation){
  verify(origin,c,channel,ref,null);
  attachments.linkToQueuedMessage(c.id(),ref.attachmentId(),message,correlation);
  verify(origin,c,channel,ref,message);
 }
}
