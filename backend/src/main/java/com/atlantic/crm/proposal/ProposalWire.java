package com.atlantic.crm.proposal;
import java.time.*;
import java.util.*;
import static com.atlantic.crm.proposal.ProposalModel.*;

/** Decimal strings preserve all 18 digits across JSON/JavaScript; domain remains BigDecimal. */
public final class ProposalWire {
    private ProposalWire(){}
    public record Line(String description,String quantity,String unitValue,String subtotal){}
    public record Terms(String title,LocalDate validUntil,List<Line> items,String subtotal,String discount,String total,Payment payment){}
    public record Revision(int revision,Terms terms,Instant createdAt,UUID createdBy,String commercialNumber){}
    public record View(UUID id,UUID assigneeId,UUID teamId,UUID customerId,UUID opportunityId,State state,long version,
      Revision currentRevision,Integer sentRevision,Instant sentAt,Integer acceptedRevision,Instant acceptedAt,UUID acceptedBy,Instant createdAt,Instant updatedAt){}
    static Revision revision(ProposalModel.Revision r){
        var t=r.terms();
        var items=t.items().stream().map(i->new Line(i.description(),i.quantity().toPlainString(),i.unitValue().toPlainString(),i.subtotal().toPlainString())).toList();
        return new Revision(r.revision(),new Terms(t.title(),t.validUntil(),items,t.subtotal().toPlainString(),t.discount().toPlainString(),t.total().toPlainString(),t.payment()),r.createdAt(),r.createdBy(),r.commercialNumber()==null?null:r.commercialNumber().toString());
    }
    static View view(ProposalModel.View v){
        return new View(v.id(),v.assigneeId(),v.teamId(),v.customerId(),v.opportunityId(),v.state(),v.version(),revision(v.currentRevision()),
            v.sentRevision(),v.sentAt(),v.acceptedRevision(),v.acceptedAt(),v.acceptedBy(),v.createdAt(),v.updatedAt());
    }
}
