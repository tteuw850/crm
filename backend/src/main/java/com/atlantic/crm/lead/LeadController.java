package com.atlantic.crm.lead;

import java.util.*;
import java.util.function.Supplier;
import com.atlantic.crm.identity.IdentityException;
import com.atlantic.crm.identity.IdentityPorts.Receipt;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;
import static com.atlantic.crm.lead.LeadModel.*;

@RestController
@RequestMapping("/api/v1/leads")
@ConditionalOnProperty(name="crm.lead.enabled",havingValue="true")
public final class LeadController {
    private final LeadService service;
    public LeadController(LeadService service){this.service=Objects.requireNonNull(service);}
    private <T>T parse(Supplier<T> f){try{return f.get();}catch(IdentityException e){throw service.rejectInput(e);}}
    private UUID id(String id){return parse(()->LeadInput.uuid(id));}
    private static ResponseEntity<String> response(Receipt r){return ResponseEntity.status(r.status()).contentType(MediaType.APPLICATION_JSON).cacheControl(CacheControl.noStore()).body(r.json());}
    @GetMapping public Page<View> list(@RequestParam Map<String,String> q){return service.list(parse(()->LeadInput.filter(q)));}
    @GetMapping("/queue") public Page<QueueItem> queue(@RequestParam Map<String,String> q){return service.queue(parse(()->LeadInput.queue(q)));}
    @GetMapping("/{id}") public View get(@PathVariable String id){return service.get(id(id));}
    @PostMapping public ResponseEntity<String> create(@RequestBody Map<String,Object> b,@RequestHeader(value="Idempotency-Key",required=false) String k){return response(service.create(parse(()->LeadInput.create(b)),k));}
    @PatchMapping("/{id}") public ResponseEntity<String> patch(@PathVariable String id,@RequestBody Map<String,Object> b,@RequestHeader(value="Idempotency-Key",required=false) String k){return response(service.patch(id(id),parse(()->LeadInput.patch(b)),k));}
    @PutMapping("/{id}/assignee") public ResponseEntity<String> assign(@PathVariable String id,@RequestBody Map<String,Object> b,@RequestHeader(value="Idempotency-Key",required=false) String k){return response(service.assign(id(id),parse(()->LeadInput.assign(b)),k));}
    @PutMapping("/{id}/claim") public ResponseEntity<String> claim(@PathVariable String id,@RequestBody Map<String,Object> b,@RequestHeader(value="Idempotency-Key",required=false) String k){return response(service.claim(id(id),parse(()->LeadInput.claim(b)),k));}
    @PutMapping("/{id}/classification") public ResponseEntity<String> classify(@PathVariable String id,@RequestBody Map<String,Object> b,@RequestHeader(value="Idempotency-Key",required=false) String k){return response(service.classify(id(id),parse(()->LeadInput.classify(b)),k));}
    @PutMapping("/{id}/state") public ResponseEntity<String> state(@PathVariable String id,@RequestBody Map<String,Object> b,@RequestHeader(value="Idempotency-Key",required=false) String k){return response(service.state(id(id),parse(()->LeadInput.changeState(b)),k));}
    @PutMapping("/{id}/customer") public ResponseEntity<String> link(@PathVariable String id,@RequestBody Map<String,Object> b,@RequestHeader(value="Idempotency-Key",required=false) String k){return response(service.link(id(id),parse(()->LeadInput.link(b)),k));}
    @ExceptionHandler(IdentityException.class) public ResponseEntity<ProblemDetail> error(IdentityException e){
        ProblemDetail p=ProblemDetail.forStatus(HttpStatusCode.valueOf(e.status()));p.setTitle(e.code());p.setDetail("Operacao de lead nao concluida.");
        return ResponseEntity.status(e.status()).contentType(MediaType.APPLICATION_PROBLEM_JSON).cacheControl(CacheControl.noStore()).body(p);
    }
    @ExceptionHandler(HttpMessageNotReadableException.class) public ResponseEntity<ProblemDetail> invalid(HttpMessageNotReadableException ignored){return error(service.rejectInput(LeadErrors.bad()));}
}
