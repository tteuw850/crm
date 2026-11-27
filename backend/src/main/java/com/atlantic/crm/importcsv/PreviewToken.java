package com.atlantic.crm.importcsv;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import static com.atlantic.crm.importcsv.ImportErrors.*;
final class PreviewToken {
    private final byte[] key;
    PreviewToken(byte[] key){if(key==null||key.length<32)throw new IllegalArgumentException("preview key required");this.key=key.clone();}
    record Claim(long expires,String plan){}
    String issue(String binding,String plan,Instant now){
        long expires=now.plus(Duration.ofMinutes(10)).getEpochSecond();
        String payload=expires+"."+plan;return payload+"."+sign(binding,payload);
    }
    Claim verify(String binding,String token){
        if(token==null||!token.matches("[0-9]{1,19}\\.[0-9a-f]{64}\\.[0-9a-f]{64}"))throw conflict("PREVIEW_INVALID");
        String[] p=token.split("\\.");String expected=sign(binding,p[0]+"."+p[1]);
        if(!MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII),p[2].getBytes(StandardCharsets.US_ASCII)))throw conflict("PREVIEW_INVALID");
        try{return new Claim(Long.parseLong(p[0]),p[1]);}catch(NumberFormatException e){throw conflict("PREVIEW_INVALID");}
    }
    private String sign(String binding,String payload){
        try{Mac mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(key,"HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(("importcsv-v1|"+binding+"|"+payload).getBytes(StandardCharsets.UTF_8)));
        }catch(GeneralSecurityException e){throw unavailable();}
    }
}
