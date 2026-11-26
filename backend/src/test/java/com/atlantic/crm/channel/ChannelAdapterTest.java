package com.atlantic.crm.channel;

import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import static com.atlantic.crm.channel.ChannelModel.*;
import static com.atlantic.crm.channel.CommunicationAdapter.*;
import static com.atlantic.crm.channel.FakeCommunicationAdapter.Outcome.*;
import static org.assertj.core.api.Assertions.*;

class ChannelAdapterTest {
    static final UUID CHANNEL=UUID.fromString("00000000-0000-4000-8000-000000000021");
    static final UUID IDENTITY=UUID.fromString("00000000-0000-4000-8000-000000000031");
    static final UUID MESSAGE=UUID.fromString("00000000-0000-4000-8000-000000000071");
    static final UUID CORRELATION=UUID.fromString("00000000-0000-4000-8000-000000000072");
    static final Instant EPOCH=Instant.parse("2026-01-15T12:00:00Z");
    static final Clock CLOCK=Clock.fixed(EPOCH,ZoneOffset.UTC);
    SendCommand command(String key) { return new SendCommand(MESSAGE,CHANNEL,IDENTITY,MessageType.TEXT,"fixture: reply",key,CORRELATION); }
    @Test void deterministicAcceptanceAndTokenReplay() {
        var fake=new FakeCommunicationAdapter(CLOCK,Map.of());
        var first=fake.send(command("fixture-key"));
        assertThat(first).isInstanceOf(Accepted.class);
        assertThat(fake.send(command("fixture-key"))).isEqualTo(first);
        assertThat(((Accepted)first).acceptedAt()).isEqualTo(EPOCH);
        assertThat(fake.acceptedCount()).isEqualTo(1);
        assertThat(fake.dispatchCalls()).isEqualTo(2);
    }
    @Test void ambiguousAcceptanceF05CanReconcileWithoutSecondAcceptance() {
        var fake=new FakeCommunicationAdapter(CLOCK,Map.of("fixture-key",List.of(ACCEPTED_THEN_TIMEOUT)));
        assertThat(fake.send(command("fixture-key"))).isInstanceOf(Unknown.class);
        assertThat(fake.queryDelivery(new ProviderRef(CHANNEL,null,"fixture-key"))).isInstanceOf(Found.class);
        assertThat(fake.dispatchCalls()).isEqualTo(1);
        assertThat(fake.acceptedCount()).isEqualTo(1);
        assertThat(fake.queryDelivery(new ProviderRef(IDENTITY,null,"fixture-key"))).isInstanceOf(NotFound.class);
    }
    @Test void scriptedFailureAndRetry() {
        var fake=new FakeCommunicationAdapter(CLOCK,Map.of("retry",List.of(RETRYABLE_REJECTED,ACCEPTED),
            "permanent",List.of(PERMANENT_REJECTED)));
        assertThat(fake.send(command("retry"))).isEqualTo(new Rejected("SIMULATED_TRANSIENT",true));
        assertThat(fake.send(command("retry"))).isInstanceOf(Accepted.class);
        assertThat(fake.send(command("permanent"))).isEqualTo(new Rejected("SIMULATED_PERMANENT",false));
    }
    @Test void sameTokenDifferentContentRejected() {
        var fake=new FakeCommunicationAdapter(CLOCK,Map.of());
        fake.send(command("fixture-key"));
        var changed=new SendCommand(MESSAGE,CHANNEL,IDENTITY,MessageType.TEXT,"fixture: changed","fixture-key",CORRELATION);
        assertThat(fake.send(changed)).isEqualTo(new Rejected("TOKEN_CONFLICT",false));
        assertThat(fake.acceptedCount()).isEqualTo(1);
    }
    @Test void duplicatesAndOutOfOrderPreservedForInboundTask() {
        var fake=new FakeCommunicationAdapter(CLOCK,Map.of());
        var read=new Delivery(CHANNEL,"fake-out-1",null,EPOCH.plusSeconds(2),ReceiptStatus.READ);
        var sent=new Delivery(CHANNEL,"fake-out-1",null,EPOCH.plusSeconds(1),ReceiptStatus.SENT);
        var incoming=new Inbound(CHANNEL,"fake-msg-1","fake-event-1",EPOCH,"fake-contact-a",MessageType.TEXT,null,"fixture: inbound");
        assertThat(fake.normalizeInbound(new VerifiedEnvelope(CHANNEL,1,List.of(read,sent,incoming,incoming))))
            .containsExactly(read,sent,incoming,incoming);
        assertThatThrownBy(()->fake.normalizeInbound(new VerifiedEnvelope(IDENTITY,1,List.of(read))))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->fake.normalizeInbound(new VerifiedEnvelope(CHANNEL,2,List.of(read))))
            .isInstanceOf(IllegalArgumentException.class);
    }
    @Test void registryNeverFallsBackToRealOrUnavailable() {
        var fake=new FakeCommunicationAdapter(CLOCK,Map.of()); var reg=new AdapterRegistry(fake);
        for(Kind k:Kind.values()) {
            assertThat(reg.available(channel(k,Mode.FAKE,State.ENABLED))).isSameAs(fake);
            assertThatThrownBy(()->reg.available(channel(k,Mode.FAKE,State.UNAVAILABLE))).isInstanceOf(com.atlantic.crm.identity.IdentityException.class);
            assertThatThrownBy(()->reg.available(channel(k,Mode.FAKE,State.DISABLED))).isInstanceOf(com.atlantic.crm.identity.IdentityException.class);
            assertThatThrownBy(()->reg.available(channel(k,Mode.SANDBOX,State.ENABLED))).isInstanceOf(com.atlantic.crm.identity.IdentityException.class);
            assertThatThrownBy(()->reg.available(channel(k,Mode.DISABLED,State.ENABLED))).isInstanceOf(com.atlantic.crm.identity.IdentityException.class);
        }
        assertThat(fake.fetchMedia(new ProviderRef(CHANNEL,"fake",null))).isEqualTo(MediaResult.UNSUPPORTED);
    }
    Channel channel(Kind kind,Mode mode,State state) { return new Channel(CHANNEL,kind,"fixture",mode,state,List.of(IDENTITY),
        kind==Kind.WHATSAPP_PERSONAL?CORRELATION:null,0,EPOCH,EPOCH); }
}
