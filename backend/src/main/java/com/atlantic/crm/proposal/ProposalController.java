package com.atlantic.crm.proposal;
import java.util.*;
import java.util.function.Supplier;
import com.atlantic.crm.identity.IdentityException;
import com.atlantic.crm.identity.IdentityPorts.Receipt;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;
import static com.atlantic.crm.proposal.ProposalModel.*;

@RestController
@RequestMapping("/api/v1/proposals")
@ConditionalOnProperty(name="crm.proposal.enabled",havingValue="true")
public final class ProposalController {
    private final ProposalService service;
    public ProposalController(ProposalService service){this.service=Objects.requireNonNull(service);}
    private <T>T parse(Supplier<T> f){try{return f.get();}catch(IdentityException e){throw service.rejectInput(e);}}
    private UUID id(String id){return parse(()->ProposalInput.uuid(id,true));}
    private static ResponseEntity<String> response(Receipt r){return ResponseEntity.status(r.status()).contentType(MediaType.APPLICATION_JSON).cacheControl(CacheControl.noStore()).body(r.json());}
    @GetMapping public Page<View> list(@RequestParam Map<String,String> q){return service.list(parse(()->ProposalInput.filter(q)));}
    @GetMapping("/{id}") public View get(@PathVariable String id){return service.get(id(id));}
    @GetMapping("/{id}/revisions/{revision}") public Revision revision(@PathVariable String id,@PathVariable String revision){return service.revision(id(id),parse(()->ProposalInput.revision(revision)));}
    @GetMapping("/{id}/history") public Page<History> history(@PathVariable String id,@RequestParam Map<String,String> q){
        int limit=parse(()->{ProposalInput.keys(q,Set.of("limit","cursor"));return ProposalInput.limit(q.get("limit"));});
        return service.history(id(id),limit,q.get("cursor"));
    }
    @PostMapping public ResponseEntity<String> create(@RequestBody Map<String,Object> b,@RequestHeader(value="Idempotency-Key",required=false) String k){return response(service.create(parse(()->ProposalInput.create(b)),k));}
    @PostMapping("/{id}/revisions") public ResponseEntity<String> revise(@PathVariable String id,@RequestBody Map<String,Object> b,@RequestHeader(value="Idempotency-Key",required=false) String k){return response(service.revise(id(id),parse(()->ProposalInput.revise(b)),k));}
    @PutMapping("/{id}/state") public ResponseEntity<String> state(@PathVariable String id,@RequestBody Map<String,Object> b,@RequestHeader(value="Idempotency-Key",required=false) String k){return response(service.state(id(id),parse(()->ProposalInput.change(b)),k));}
    @PutMapping("/{id}/acceptance") public ResponseEntity<String> accept(@PathVariable String id,@RequestBody Map<String,Object> b,@RequestHeader(value="Idempotency-Key",required=false) String k){return response(service.accept(id(id),parse(()->ProposalInput.accept(b)),k));}
    @ExceptionHandler(IdentityException.class) public ResponseEntity<ProblemDetail> error(IdentityException e){
        ProblemDetail p=ProblemDetail.forStatus(HttpStatusCode.valueOf(e.status()));p.setTitle(e.code());p.setDetail("Operacao de proposta nao concluida.");
        return ResponseEntity.status(e.status()).contentType(MediaType.APPLICATION_PROBLEM_JSON).cacheControl(CacheControl.noStore()).body(p);
    }
    @ExceptionHandler(HttpMessageNotReadableException.class) public ResponseEntity<ProblemDetail> invalid(HttpMessageNotReadableException ignored){return error(service.rejectInput(ProposalErrors.bad()));}
}
