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
    private java.util.function.Supplier<ProposalDispatchSupport> dispatchSupport=()->null;
    public ProposalController(ProposalService service){this.service=Objects.requireNonNull(service);}
    @org.springframework.beans.factory.annotation.Autowired void configureDispatch(org.springframework.beans.factory.ObjectProvider<ProposalDispatchSupport> support){this.dispatchSupport=support::getIfAvailable;}
    @GetMapping("/{id}/destinations") public Page<Destination> destinations(@PathVariable String id,@RequestParam Map<String,String> q){
        parse(()->{ProposalInput.keys(q,Set.of("cursor"));return true;});return service.destinations(id(id),q.get("cursor"),dispatchSupport.get());
    }
    @GetMapping("/{id}/dispatches") public Page<Dispatch> dispatches(@PathVariable String id,@RequestParam Map<String,String> q){
        int limit=parse(()->{ProposalInput.keys(q,Set.of("limit","cursor"));return ProposalInput.limit(q.get("limit"));});return service.dispatches(id(id),limit,q.get("cursor"),dispatchSupport.get());
    }
    @PostMapping("/{id}/dispatches") public ResponseEntity<String> dispatch(@PathVariable String id,@RequestBody Map<String,Object> b,@RequestHeader(value="Idempotency-Key",required=false) String k){
        return response(service.dispatch(id(id),parse(()->ProposalInput.send(b)),k,dispatchSupport.get()));
    }
    private <T>T parse(Supplier<T> f){try{return f.get();}catch(IdentityException e){throw service.rejectInput(e);}}
    private UUID id(String id){return parse(()->ProposalInput.uuid(id,true));}
    private static ResponseEntity<String> response(Receipt r){return ResponseEntity.status(r.status()).contentType(MediaType.APPLICATION_JSON).cacheControl(CacheControl.noStore()).body(r.json());}
    @GetMapping public Page<ProposalWire.View> list(@RequestParam Map<String,String> q){var p=service.list(parse(()->ProposalInput.filter(q)));return new Page<>(p.items().stream().map(ProposalWire::view).toList(),p.nextCursor());}
    @GetMapping("/{id}") public ProposalWire.View get(@PathVariable String id){return ProposalWire.view(service.get(id(id)));}
    @GetMapping("/{id}/revisions/{revision}") public ProposalWire.Revision revision(@PathVariable String id,@PathVariable String revision){return ProposalWire.revision(service.revision(id(id),parse(()->ProposalInput.revision(revision))));}
    @GetMapping("/{id}/history") public Page<History> history(@PathVariable String id,@RequestParam Map<String,String> q){
        int limit=parse(()->{ProposalInput.keys(q,Set.of("limit","cursor"));return ProposalInput.limit(q.get("limit"));});
        return service.history(id(id),limit,q.get("cursor"));
    }
    @GetMapping("/{id}/revisions/{revision}/document") public ResponseEntity<byte[]> document(@PathVariable String id,@PathVariable String revision){
        UUID proposal=id(id);int rev=parse(()->ProposalInput.revision(revision));byte[] body=service.document(proposal,rev);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_PDF)
            .header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\"proposal-"+proposal+"-r"+rev+".pdf\"")
            .header("X-Content-Type-Options","nosniff").body(body);
    }
    @PostMapping("/{id}/simulations") public ResponseEntity<String> simulate(@PathVariable String id,@RequestBody Map<String,Object> b,@RequestHeader(value="Idempotency-Key",required=false) String k){
        Simulate n=parse(()->ProposalInput.simulate(b));return response(service.simulate(id(id),n,k));
    }
    @GetMapping("/{id}/simulations") public Page<Simulation> simulations(@PathVariable String id,@RequestParam Map<String,String> q){
        int limit=parse(()->{ProposalInput.keys(q,Set.of("limit","cursor"));return ProposalInput.limit(q.get("limit"));});
        return service.simulations(id(id),limit,q.get("cursor"));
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
