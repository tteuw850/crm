package com.atlantic.crm.channel;

import java.time.Clock;
import java.util.*;
import static com.atlantic.crm.channel.ChannelModel.*;

/** In-process deterministic transport simulator. No network clients or credentials. */
public final class FakeCommunicationAdapter implements CommunicationAdapter {
    public enum Outcome { ACCEPTED, RETRYABLE_REJECTED, PERMANENT_REJECTED, ACCEPTED_THEN_TIMEOUT }
    private record Token(UUID channelId,String token) {}
    private record Stored(SendCommand command,Accepted acceptance,boolean ambiguous) {}
    private final Clock clock;
    private final Map<String,ArrayDeque<Outcome>> script=new HashMap<>();
    private final Map<Token,Stored> accepted=new HashMap<>();
    private int calls;
    public FakeCommunicationAdapter(Clock clock,Map<String,List<Outcome>> script) {
        this.clock=Objects.requireNonNull(clock);
        script.forEach((k,v)->this.script.put(k,new ArrayDeque<>(v)));
    }
    @Override public Capabilities capabilities() { return new Capabilities(EnumSet.allOf(Kind.class),true,false); }
    @Override public List<NormalizedEvent> normalizeInbound(VerifiedEnvelope envelope) {
        Objects.requireNonNull(envelope);
        if(envelope.schemaVersion()!=1||envelope.channelId()==null)throw new IllegalArgumentException("Invalid envelope");
        for(NormalizedEvent event:envelope.events()) {
            if(!envelope.channelId().equals(event.channelId())||event.providerMessageId()==null
                ||event.providerMessageId().isBlank()||event.occurredAt()==null)throw new IllegalArgumentException("Invalid event");
            if(event instanceof Inbound m && (m.externalIdentityRef()==null||m.externalIdentityRef().isBlank()||m.type()==null))
                throw new IllegalArgumentException("Invalid inbound");
            if(event instanceof Delivery d && d.providerStatus()==null)throw new IllegalArgumentException("Invalid receipt");
        }
        return envelope.events(); // Deliberately preserve duplicates and arrival order for A209.
    }
    @Override public synchronized SendResult send(SendCommand c) {
        Objects.requireNonNull(c); calls++;
        if(c.channelId()==null||c.identityId()==null||c.outboundMessageId()==null||c.correlationId()==null||
            c.type()==null||c.type()==MessageType.UNSUPPORTED||c.contentRef()==null||c.contentRef().isBlank()||
            c.idempotencyToken()==null||c.idempotencyToken().isBlank())return new Rejected("INVALID_COMMAND",false);
        Token token=new Token(c.channelId(),c.idempotencyToken()); Stored previous=accepted.get(token);
        if(previous!=null) {
            SendCommand p=previous.command();
            if(!p.outboundMessageId().equals(c.outboundMessageId())||!p.identityId().equals(c.identityId())||
               p.type()!=c.type()||!p.contentRef().equals(c.contentRef()))return new Rejected("TOKEN_CONFLICT",false);
            return previous.ambiguous()?new Unknown("SIMULATED_TIMEOUT"):previous.acceptance();
        }
        var q=script.get(c.idempotencyToken()); Outcome outcome=q==null||q.isEmpty()?Outcome.ACCEPTED:q.removeFirst();
        if(outcome==Outcome.RETRYABLE_REJECTED)return new Rejected("SIMULATED_TRANSIENT",true);
        if(outcome==Outcome.PERMANENT_REJECTED)return new Rejected("SIMULATED_PERMANENT",false);
        Accepted a=new Accepted("fake-"+c.channelId()+"-"+c.outboundMessageId(),clock.instant());
        boolean ambiguous=outcome==Outcome.ACCEPTED_THEN_TIMEOUT;
        accepted.put(token,new Stored(c,a,ambiguous));
        return ambiguous?new Unknown("SIMULATED_TIMEOUT"):a;
    }
    @Override public synchronized DeliveryLookup queryDelivery(ProviderRef r) {
        if(r==null||r.channelId()==null)return new NotFound();
        Stored s=r.idempotencyToken()==null?null:accepted.get(new Token(r.channelId(),r.idempotencyToken()));
        if(s!=null && (r.providerMessageId()==null||s.acceptance().providerMessageId().equals(r.providerMessageId())))
            return new Found(s.acceptance());
        if(r.idempotencyToken()!=null)return new NotFound();
        return accepted.entrySet().stream().filter(e->e.getKey().channelId().equals(r.channelId())
            &&e.getValue().acceptance().providerMessageId().equals(r.providerMessageId()))
            .<DeliveryLookup>map(e->new Found(e.getValue().acceptance())).findFirst().orElseGet(NotFound::new);
    }
    @Override public MediaResult fetchMedia(ProviderRef r) { return MediaResult.UNSUPPORTED; }
    public synchronized int dispatchCalls() { return calls; }
    public synchronized int acceptedCount() { return accepted.size(); }
}
