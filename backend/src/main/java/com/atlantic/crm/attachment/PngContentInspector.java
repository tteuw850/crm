package com.atlantic.crm.attachment;
import java.util.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.zip.CRC32;
import javax.imageio.*;
import javax.imageio.stream.MemoryCacheImageInputStream;
import static java.nio.charset.StandardCharsets.US_ASCII;
/** Narrow, opt-in candidate detector; not a MIME allowlist or malware scanner.
 * No disk cache, no URL, bounded dimensions and complete PNG framing. */
public final class PngContentInspector implements AttachmentPorts.ContentInspector {
    private static final byte[] SIGNATURE={(byte)137,80,78,71,13,10,26,10};
    private final long maxPixels;
    public PngContentInspector(long maxPixels){if(maxPixels<1||maxPixels>Integer.MAX_VALUE/4)throw new IllegalArgumentException("pixel budget");this.maxPixels=maxPixels;}
    @Override public Optional<String> inspect(byte[] bytes){
        if(bytes==null||bytes.length<45||!Arrays.equals(SIGNATURE,Arrays.copyOf(bytes,8)))return Optional.empty();
        try{
            ByteBuffer b=ByteBuffer.wrap(bytes);b.position(8);
            boolean header=false,data=false,end=false;
            while(b.remaining()>=12&&!end){
                int len=b.getInt();int start=b.position();
                if(len<0||len>b.remaining()-8)return Optional.empty();
                byte[] typeBytes=new byte[4];b.get(typeBytes);String type=new String(typeBytes,US_ASCII);
                int offset=b.position();
                if(!header){
                    if(!type.equals("IHDR")||len!=13)return Optional.empty();
                    int w=b.getInt(offset),h=b.getInt(offset+4);
                    if(w<1||h<1||(long)w*h>maxPixels)return Optional.empty();
                    header=true;
                }else if(type.equals("IHDR"))return Optional.empty();
                else if(type.equals("IDAT"))data=true;
                else if(type.equals("IEND")){if(len!=0||!data)return Optional.empty();end=true;}
                else if(!Set.of("PLTE","tRNS").contains(type)||data)return Optional.empty();
                b.position(offset+len);CRC32 crc=new CRC32();crc.update(bytes,start,4+len);
                if(Integer.toUnsignedLong(b.getInt())!=crc.getValue())return Optional.empty();
            }
            if(!end||b.hasRemaining())return Optional.empty();
            Iterator<ImageReader> readers=ImageIO.getImageReadersByFormatName("PNG");
            if(!readers.hasNext())return Optional.empty();
            ImageReader reader=readers.next();
            try(var stream=new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))){
                reader.setInput(stream,true,true);
                var image=reader.read(0);
                if(image==null||(long)image.getWidth()*image.getHeight()>maxPixels)return Optional.empty();
                return Optional.of("image/png");
            }finally{reader.dispose();}
        }catch(IOException|RuntimeException e){return Optional.empty();}
    }
}
