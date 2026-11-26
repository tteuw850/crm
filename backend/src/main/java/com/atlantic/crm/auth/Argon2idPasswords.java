package com.atlantic.crm.auth;

import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import java.util.Base64;
import java.util.regex.Pattern;

/** No alternative algorithm or production fake. Requires approved Bouncy Castle provider. */
public final class Argon2idPasswords {
    public static final int MEMORY_KIB=65536, ITERATIONS=3, PARALLELISM=1;
    private static final Pattern PHC=Pattern.compile("^\\$argon2id\\$v=19\\$m=([0-9]{1,6}),t=([0-9]{1,2}),p=1\\$([A-Za-z0-9+/]{22})\\$([A-Za-z0-9+/]{43})$");
    private final Argon2PasswordEncoder encoder;
    private final String dummyHash;
    public Argon2idPasswords() {
        // Eager self-test: module cannot start without its real dependency.
        try {
            encoder=new Argon2PasswordEncoder(16,32,PARALLELISM,MEMORY_KIB,ITERATIONS);
            String probe=AuthSecrets.token(); dummyHash=encoder.encode(probe);
            if(!accepted(dummyHash)||!encoder.matches(probe,dummyHash)) throw AuthException.unavailable();
        } catch(LinkageError e) { throw AuthException.unavailable(); }
    }
    public String encode(String password) {
        AuthSecrets.passwordInput(password); return encoder.encode(password);
    }
    public boolean matches(String password,String hash) {
        AuthSecrets.passwordInput(password);
        boolean valid=accepted(hash);
        boolean match=encoder.matches(password,valid?hash:dummyHash);
        return valid&&match;
    }
    public boolean needsUpgrade(String hash) { return accepted(hash)&&encoder.upgradeEncoding(hash); }
    static boolean accepted(String hash) {
        if(hash==null||hash.length()>160) return false;
        var m=PHC.matcher(hash); if(!m.matches()) return false;
        try {
            int memory=Integer.parseInt(m.group(1)),iterations=Integer.parseInt(m.group(2));
            return memory>=19456&&memory<=MEMORY_KIB&&iterations>=2&&iterations<=ITERATIONS
                &&Base64.getDecoder().decode(m.group(3)).length==16
                &&Base64.getDecoder().decode(m.group(4)).length==32;
        } catch(IllegalArgumentException e) { return false; }
    }
}
