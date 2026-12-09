package com.atlantic.crm.message;
import java.util.*;
import com.atlantic.crm.identity.IdentityException;

/** Internal immutable reference only. Never deserialized as a public send command. */
public record ProposalDocumentRef(UUID proposalId,long expectedVersion,int revision,UUID attachmentId,String sha256){
 public ProposalDocumentRef{
  if(proposalId==null||expectedVersion<0||revision<1||attachmentId==null||sha256==null||!sha256.matches("[0-9a-f]{64}"))
   throw new IdentityException(400,"INVALID_PROPOSAL_DOCUMENT");
 }
 public String canonical(){return "proposal:"+proposalId+":"+expectedVersion+":"+revision+":"+attachmentId+":"+sha256;}
 public static ProposalDocumentRef parse(String value){
  try{String[] p=value.split(":",-1);if(p.length!=6||!p[0].equals("proposal"))throw new IllegalArgumentException();
   var r=new ProposalDocumentRef(UUID.fromString(p[1]),Long.parseLong(p[2]),Integer.parseInt(p[3]),UUID.fromString(p[4]),p[5]);
   if(!r.canonical().equals(value))throw new IllegalArgumentException();return r;
  }catch(RuntimeException e){throw new IdentityException(409,"DOCUMENT_REFERENCE_CONFLICT");}
 }
}
