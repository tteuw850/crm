package com.atlantic.crm.opportunity;
import java.util.*;
import java.util.function.Supplier;
import com.atlantic.crm.identity.IdentityException;
import com.atlantic.crm.identity.IdentityPorts.Receipt;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;
import static com.atlantic.crm.opportunity.OpportunityModel.*;

@RestController
@RequestMapping("/api/v1/opportunities")
@ConditionalOnProperty(name="crm.opportunity.enabled",havingValue="true")
public final class OpportunityController {
    private final OpportunityService service;
    public OpportunityController(OpportunityService service){this.service=Objects.requireNonNull(service);}
    private <T>T parse(Supplier<T> f){try{return f.get();}catch(IdentityException e){throw service.rejectInput(e);}}
    private UUID id(String id){return parse(()->OpportunityInput.uuid(id,true));}
    private static ResponseEntity<String> response(Receipt r){return ResponseEntity.status(r.status()).contentType(MediaType.APPLICATION_JSON).cacheControl(CacheControl.noStore()).body(r.json());}
    @GetMapping public Page<View> list(@RequestParam Map<String,String> q){return service.list(parse(()->OpportunityInput.filter(q)));}
    @GetMapping("/{id}") public View get(@PathVariable String id){return service.get(id(id));}
    @GetMapping("/{id}/history") public Page<Movement> history(@PathVariable String id,@RequestParam Map<String,String> q){
        int limit=parse(()->{OpportunityInput.keys(q,Set.of("limit","cursor"));return OpportunityInput.limit(q.get("limit"));});return service.history(id(id),limit,q.get("cursor"));
    }
    @PostMapping public ResponseEntity<String> create(@RequestBody Map<String,Object> b,@RequestHeader(value="Idempotency-Key",required=false) String k){return response(service.create(parse(()->OpportunityInput.create(b)),k));}
    @PatchMapping("/{id}") public ResponseEntity<String> patch(@PathVariable String id,@RequestBody Map<String,Object> b,@RequestHeader(value="Idempotency-Key",required=false) String k){return response(service.patch(id(id),parse(()->OpportunityInput.patch(b)),k));}
    @PutMapping("/{id}/assignee") public ResponseEntity<String> assign(@PathVariable String id,@RequestBody Map<String,Object> b,@RequestHeader(value="Idempotency-Key",required=false) String k){return response(service.assign(id(id),parse(()->OpportunityInput.assign(b)),k));}
    @PutMapping("/{id}/links") public ResponseEntity<String> links(@PathVariable String id,@RequestBody Map<String,Object> b,@RequestHeader(value="Idempotency-Key",required=false) String k){return response(service.links(id(id),parse(()->OpportunityInput.links(b)),k));}
    @PutMapping("/{id}/stage") public ResponseEntity<String> move(@PathVariable String id,@RequestBody Map<String,Object> b,@RequestHeader(value="Idempotency-Key",required=false) String k){return response(service.move(id(id),parse(()->OpportunityInput.move(b)),k));}
    @PutMapping("/{id}/outcome") public ResponseEntity<String> close(@PathVariable String id,@RequestBody Map<String,Object> b,@RequestHeader(value="Idempotency-Key",required=false) String k){return response(service.close(id(id),parse(()->OpportunityInput.close(b)),k));}
    @ExceptionHandler(IdentityException.class) public ResponseEntity<ProblemDetail> error(IdentityException e){
        ProblemDetail p=ProblemDetail.forStatus(HttpStatusCode.valueOf(e.status()));p.setTitle(e.code());p.setDetail("Operacao de oportunidade nao concluida.");
        return ResponseEntity.status(e.status()).contentType(MediaType.APPLICATION_PROBLEM_JSON).cacheControl(CacheControl.noStore()).body(p);
    }
    @ExceptionHandler(HttpMessageNotReadableException.class) public ResponseEntity<ProblemDetail> invalid(HttpMessageNotReadableException ignored){return error(service.rejectInput(OpportunityErrors.bad()));}
}
