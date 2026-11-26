package com.atlantic.crm.channel;
import java.util.Objects;
import com.atlantic.crm.identity.IdentityException;
import static com.atlantic.crm.channel.ChannelModel.*;
/** A203 supports FAKE only. Never selects a real adapter or bypasses channel state. */
public final class AdapterRegistry {
    private final FakeCommunicationAdapter fake;
    public AdapterRegistry(FakeCommunicationAdapter fake) { this.fake=Objects.requireNonNull(fake); }
    public CommunicationAdapter available(Channel channel) {
        if(channel==null||!channel.sendAvailable()||!fake.capabilities().kinds().contains(channel.kind()))
            throw new IdentityException(503,"CHANNEL_UNAVAILABLE");
        return fake;
    }
}
