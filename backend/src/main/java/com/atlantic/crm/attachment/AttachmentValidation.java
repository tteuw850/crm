package com.atlantic.crm.attachment;
import com.atlantic.crm.identity.IdentityException;
import java.io.*;
import java.text.Normalizer;
import java.util.*;
import java.security.*;
import static com.atlantic.crm.attachment.AttachmentPorts.*;
final class AttachmentValidation {
    private static final Set<String> EXEC=Set.of("exe","dll","com","bat","cmd","ps1","msi","scr","jar","vbs","js","jse","wsf","hta","sh","app","apk","lnk","reg","html","htm","svg","php","py");
    static IdentityException bad(){return new IdentityException(400,"INVALID_ATTACHMENT");}
    static IdentityException media(){return new IdentityException(415,"UNSUPPORTED_MEDIA");}
    static String name(String raw){
        if(raw==null||raw.isBlank()||raw.length()>255)throw bad();
        String n=Normalizer.normalize(raw,Normalizer.Form.NFKC);
        if(n.length()>255||n.contains("/")||n.indexOf(92)>=0||n.contains(":")||n.contains("..")||
            n.chars().anyMatch(c->Character.isISOControl(c)||Character.getType(c)==Character.FORMAT))throw bad();
        n=n.strip().replaceAll("[^A-Za-z0-9._-]","_");
        if(n.isBlank()||n.startsWith(".")||n.endsWith(".")||n.length()>255)throw bad();
        String[] parts=n.toLowerCase(Locale.ROOT).split("[.]");
        if(parts.length<2||parts[0].matches("con|prn|aux|nul|com[1-9]|lpt[1-9]"))throw bad();
        for(int i=1;i<parts.length;i++)if(EXEC.contains(parts[i]))throw media();
        return n;
    }
    static String key(String k){
        if(k==null||k.isBlank()||k.length()>128||k.chars().anyMatch(c->c<33||c>126))throw bad();return k;
    }
    static byte[] bytes(InputStream input,Rules rules){
        if(input==null)throw bad();
        try(InputStream in=input){
            byte[] b=in.readNBytes(Math.toIntExact(rules.maxBytes()+1));
            if(b.length>rules.maxBytes())throw new IdentityException(413,"ATTACHMENT_TOO_LARGE");
            if(b.length==0)throw bad();return b;
        }catch(IOException e){throw new IdentityException(503,"ATTACHMENT_READ_FAILED");}
    }
    static String type(byte[] bytes,String name,String declared,Rules rules,ContentInspector inspector){
        if(bytes.length>=2&&((bytes[0]=='M'&&bytes[1]=='Z')||(bytes[0]=='#'&&bytes[1]=='!'))||
            bytes.length>=4&&bytes[0]==0x7f&&bytes[1]=='E'&&bytes[2]=='L'&&bytes[3]=='F')throw media();
        String mime=inspector.inspect(bytes.clone()).orElseThrow(AttachmentValidation::media);
        String ext=name.substring(name.lastIndexOf('.')+1).toLowerCase(Locale.ROOT);
        if(!rules.extensions().getOrDefault(mime,Set.of()).contains(ext))throw media();
        if(declared!=null&&!declared.isBlank()&&!declared.equalsIgnoreCase("application/octet-stream")&&!declared.equalsIgnoreCase(mime))throw media();
        return mime;
    }
    static String sha(byte[] b){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));}
        catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
}
