package com.atlantic.crm.importcsv;
import java.util.*;
import java.util.function.Supplier;
import com.atlantic.crm.identity.IdentityException;
import com.atlantic.crm.identity.IdentityPorts.Receipt;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;
import static com.atlantic.crm.importcsv.ImportModel.*;
@RestController
@RequestMapping("/api/v1/lead-imports")
@ConditionalOnProperty(name="crm.importcsv.enabled",havingValue="true")
public final class ImportController {
    private final ImportService service;
    public ImportController(ImportService service){this.service=Objects.requireNonNull(service);}
    private <T>T parse(Supplier<T> f){try{return f.get();}catch(IdentityException e){throw service.rejectInput(e);}}
    private String string(Map<String,Object> body,String name,Set<String> fields){
        if(body==null||!body.keySet().equals(fields)||!(body.get(name) instanceof String s))throw ImportErrors.bad();return s;
    }
    @PostMapping("/preview") public ResponseEntity<Preview> preview(@RequestBody Map<String,Object> body){
        var fields=body!=null&&body.containsKey("ownerId")?Set.of("csv","ownerId"):Set.of("csv");
        String csv=parse(()->string(body,"csv",fields));UUID owner=parse(()->owner(body));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.preview(csv,owner));
    }
    @PostMapping public ResponseEntity<String> commit(@RequestBody Map<String,Object> body,@RequestHeader(value="Idempotency-Key",required=false) String k){
        var fields=body!=null&&body.containsKey("ownerId")?Set.of("csv","token","ownerId"):Set.of("csv","token");
        String csv=parse(()->string(body,"csv",fields));String token=parse(()->string(body,"token",fields));UUID owner=parse(()->owner(body));
        Receipt r=service.commit(csv,token,k,owner);return ResponseEntity.status(r.status()).contentType(MediaType.APPLICATION_JSON).cacheControl(CacheControl.noStore()).body(r.json());
    }
    private UUID owner(Map<String,Object> b){
        if(!b.containsKey("ownerId"))return null;
        try{if(!(b.get("ownerId") instanceof String s))throw ImportErrors.bad();UUID id=UUID.fromString(s);if(!id.toString().equalsIgnoreCase(s))throw ImportErrors.bad();return id;}catch(IllegalArgumentException e){throw ImportErrors.bad();}
    }
    @ExceptionHandler(IdentityException.class) public ResponseEntity<ProblemDetail> error(IdentityException e){
        ProblemDetail p=ProblemDetail.forStatus(HttpStatusCode.valueOf(e.status()));p.setTitle(e.code());p.setDetail("Importacao nao concluida.");
        return ResponseEntity.status(e.status()).contentType(MediaType.APPLICATION_PROBLEM_JSON).cacheControl(CacheControl.noStore()).body(p);
    }
    @ExceptionHandler(HttpMessageNotReadableException.class) public ResponseEntity<ProblemDetail> invalid(HttpMessageNotReadableException ignored){return error(service.rejectInput(ImportErrors.bad()));}
}
