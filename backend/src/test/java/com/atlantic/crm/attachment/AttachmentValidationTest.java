package com.atlantic.crm.attachment;
import org.junit.jupiter.api.Test;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.io.*;
import java.util.*;
import com.atlantic.crm.identity.IdentityException;
import static org.assertj.core.api.Assertions.*;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static com.atlantic.crm.attachment.AttachmentPorts.*;
class AttachmentValidationTest {
    static byte[] png(int width,int height){
        try{
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            ImageWriter writer=ImageIO.getImageWritersByFormatName("PNG").next();
            try(var stream=new MemoryCacheImageOutputStream(out)){
                writer.setOutput(stream);writer.write(new BufferedImage(width,height,BufferedImage.TYPE_INT_RGB));stream.flush();
            }finally{writer.dispose();}
            return out.toByteArray();
        }catch(IOException e){throw new AssertionError(e);}
    }
    static Rules rules(long max){return new Rules(max,Map.of("image/png",Set.of("png")));}
    static void status(int code,Runnable task){assertThat(assertThrows(IdentityException.class,task::run).status()).isEqualTo(code);}
    @Test void safeNameAndExecutableExtensions(){
        assertThat(AttachmentValidation.name("foto de teste.png")).isEqualTo("foto_de_teste.png");
        for(String name:List.of("../foto.png","C:foto.png","a/b.png","a"+(char)92+"b.png","CON.png",".png","a"+(char)10+".png","a..png"))status(400,()->AttachmentValidation.name(name));
        status(415,()->AttachmentValidation.name("a.exe.png"));status(415,()->AttachmentValidation.name("a.svg"));
    }
    @Test void actualSizeNotClaimedLength(){
        status(413,()->AttachmentValidation.bytes(new ByteArrayInputStream(new byte[9]),rules(8)));
        status(400,()->AttachmentValidation.bytes(new ByteArrayInputStream(new byte[0]),rules(8)));
        assertThat(AttachmentValidation.bytes(new ByteArrayInputStream(new byte[8]),rules(8))).hasSize(8);
    }
    @Test void realPngTypeAndDeclaredMismatch(){
        byte[] data=png(2,2);var inspector=new PngContentInspector(100);
        assertThat(inspector.inspect(data)).contains("image/png");
        assertThat(AttachmentValidation.type(data,"a.png","application/octet-stream",rules(1024),inspector)).isEqualTo("image/png");
        status(415,()->AttachmentValidation.type(data,"a.png","application/pdf",rules(1024),inspector));
        status(415,()->AttachmentValidation.type(data,"a.jpg","image/png",rules(1024),inspector));
    }
    @Test void rejectCorruptedTrailingAndOversizedImage(){
        byte[] valid=png(2,2),broken=valid.clone();broken[broken.length-1]^=1;
        var inspector=new PngContentInspector(100);
        assertThat(inspector.inspect(broken)).isEmpty();
        assertThat(inspector.inspect(Arrays.copyOf(valid,valid.length+1))).isEmpty();
        assertThat(inspector.inspect(png(11,10))).isEmpty();
        assertThat(inspector.inspect(new byte[]{(byte)137,80,78,71,13,10,26,10})).isEmpty();
    }
    @Test void explicitRulesAndExecutableSignature(){
        assertThatThrownBy(()->new Rules(0,Map.of("image/png",Set.of("png")))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->new Rules(1024,Map.of())).isInstanceOf(IllegalArgumentException.class);
        status(415,()->AttachmentValidation.type(new byte[]{'M','Z'},"a.png",null,rules(1024),b->Optional.of("image/png")));
        status(400,()->AttachmentValidation.key("bad key"));
    }
}
