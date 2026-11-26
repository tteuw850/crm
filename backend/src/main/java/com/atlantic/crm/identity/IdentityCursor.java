package com.atlantic.crm.identity;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.UUID;

/** Opaque API cursor: signed boundary, bound to current principal, authz version and filters. */
public final class IdentityCursor {
    private final byte[] key;
    public IdentityCursor(byte[] key) {
        if(key==null||key.length<32) throw new IllegalArgumentException("Cursor key must have at least 32 bytes");
        this.key=key.clone();
    }
    public String encode(String scope,UUID last) {
        return last+"."+Base64.getUrlEncoder().withoutPadding().encodeToString(mac(scope,last));
    }
    public UUID decode(String scope,String token) {
        if(token==null) return null;
        if(token.length()>128) throw IdentityException.bad();
        try {
            String[] parts=token.split("\\.",-1);
            if(parts.length!=2) throw IdentityException.bad();
            UUID id=IdentityInput.uuid(parts[0]);
            if(!MessageDigest.isEqual(mac(scope,id),Base64.getUrlDecoder().decode(parts[1]))) throw IdentityException.bad();
            return id;
        } catch(IllegalArgumentException e) { throw IdentityException.bad(); }
    }
    private byte[] mac(String scope,UUID id) {
        try { Mac mac=Mac.getInstance("HmacSHA256"); mac.init(new SecretKeySpec(key,"HmacSHA256"));
            return mac.doFinal((scope+"|"+id).getBytes(StandardCharsets.UTF_8));
        } catch(java.security.GeneralSecurityException e) { throw new IllegalStateException(e); }
    }
}
