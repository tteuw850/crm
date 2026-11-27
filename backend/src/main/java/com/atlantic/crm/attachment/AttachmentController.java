package com.atlantic.crm.attachment;
import com.atlantic.crm.identity.IdentityException;
import com.atlantic.crm.shared.ApiProblems;
import java.io.*;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;

@RestController
@RequestMapping("/api/v1/conversations/{id}/attachments")
@ConditionalOnProperty(name="crm.attachment.enabled",havingValue="true")
public final class AttachmentController {
    private final AttachmentService service;
    public AttachmentController(AttachmentService service){this.service=java.util.Objects.requireNonNull(service);}
    @PostMapping(consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<String> upload(@PathVariable String id,@RequestHeader(value="Idempotency-Key",required=false) String key,MultipartHttpServletRequest request){
        if(!request.getParameterMap().isEmpty()||request.getMultiFileMap().size()!=1||request.getFiles("file").size()!=1)
            throw AttachmentValidation.bad();
        MultipartFile file=request.getFile("file");
        if(file==null)throw AttachmentValidation.bad();
        var result=service.upload(uuid(id),key,file.getOriginalFilename(),file.getContentType(),()->{
            try{return file.getInputStream();}catch(IOException e){throw new IdentityException(503,"ATTACHMENT_READ_FAILED");}
        });
        return ResponseEntity.status(result.status()).contentType(MediaType.APPLICATION_JSON).cacheControl(CacheControl.noStore()).body(result.json());
    }
    @GetMapping("/{attachmentId}")
    public ResponseEntity<byte[]> download(@PathVariable String id,@PathVariable String attachmentId){
        var result=service.download(uuid(id),uuid(attachmentId));
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(result.attachment().mimeType()))
            .contentLength(result.attachment().sizeBytes()).cacheControl(CacheControl.noStore())
            .header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment().filename(result.attachment().fileName()).build().toString())
            .header("X-Content-Type-Options","nosniff").header("Content-Security-Policy","sandbox; default-src 'none'").body(result.bytes());
    }
    private static UUID uuid(String id){
        if(id==null||!id.matches("[0-9a-fA-F]{8}-(?:[0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12}"))throw AttachmentValidation.bad();
        return UUID.fromString(id);
    }
    @ExceptionHandler(IdentityException.class)
    public ResponseEntity<ProblemDetail> error(IdentityException e){
        return ResponseEntity.status(e.status()).contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .cacheControl(CacheControl.noStore()).body(ApiProblems.body(e.status(),e.code()));
    }
}
