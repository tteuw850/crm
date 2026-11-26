package com.atlantic.crm.auth;

import java.security.*;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.Locale;

final class AuthSecrets {
    private static final SecureRandom RANDOM=new SecureRandom();
    private AuthSecrets() {}
    static String token() {
        byte[] raw=new byte[32]; RANDOM.nextBytes(raw);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
    }
    static byte[] tokenHash(String token) {
        if(token==null||!token.matches("[A-Za-z0-9_-]{43}")) throw AuthException.unauthorized();
        try {
            byte[] raw=Base64.getUrlDecoder().decode(token);
            if(raw.length!=32||!Base64.getUrlEncoder().withoutPadding().encodeToString(raw).equals(token))
                throw AuthException.unauthorized();
            return MessageDigest.getInstance("SHA-256").digest(raw);
        } catch(IllegalArgumentException e) { throw AuthException.unauthorized(); }
        catch(NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    static byte[] mac(byte[] key,String message) {
        try { Mac m=Mac.getInstance("HmacSHA256"); m.init(new SecretKeySpec(key,"HmacSHA256"));
            return m.doFinal(message.getBytes(StandardCharsets.UTF_8));
        } catch(GeneralSecurityException e) { throw new IllegalStateException(e); }
    }
    static String fingerprint(byte[] hash) { return HexFormat.of().formatHex(hash); }
    static String normalizedEmail(String value) {
        if(value==null) throw AuthException.bad();
        String s=value.strip().toLowerCase(Locale.ROOT);
        if(s.length()>254||!s.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")) throw AuthException.bad();
        return s;
    }
    static void passwordInput(String password) {
        if(password==null||password.isEmpty()||password.length()>1024||
            password.getBytes(StandardCharsets.UTF_8).length>1024) throw AuthException.bad();
    }
}
