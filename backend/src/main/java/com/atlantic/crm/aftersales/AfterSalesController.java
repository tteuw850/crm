package com.atlantic.crm.aftersales;
import java.util.*;
import java.util.function.Supplier;
import com.atlantic.crm.identity.IdentityException;
import com.atlantic.crm.identity.IdentityPorts.Receipt;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;
import static com.atlantic.crm.aftersales.AfterSalesModel.*;
@RestController
@RequestMapping("/api/v1/aftersales")
@ConditionalOnProperty(name="crm.aftersales.enabled",havingValue="true")
public final class AfterSalesController {
    private final AfterSalesService service;
    public AfterSalesController(AfterSalesService service){this.service=Objects.requireNonNull(service);}
    private <T>T parse(Supplier<T> f){try{return f.get();}catch(IdentityException e){throw service.rejectInput(e);}}
    private UUID id(String s){return parse(()->AfterSalesInput.uuid(s,true));}
    private static ResponseEntity<String> response(Receipt r){return ResponseEntity.status(r.status()).contentType(MediaType.APPLICATION_JSON).cacheControl(CacheControl.noStore()).body(r.json());}
    @PostMapping public ResponseEntity<String> create(@RequestBody Map<String,Object> b,@RequestHeader(value="Idempotency-Key",required=false) String k){return response(service.create(parse(()->AfterSalesInput.create(b)),k));}
    @GetMapping public Page<View> list(@RequestParam Map<String,String> q){return service.list(parse(()->AfterSalesInput.filter(q)));}
    @GetMapping("/{id}") public View get(@PathVariable String id){return service.get(id(id));}
    @PatchMapping("/{id}") public ResponseEntity<String> patch(@PathVariable String id,@RequestBody Map<String,Object> b,@RequestHeader(value="Idempotency-Key",required=false) String k){return response(service.patch(id(id),parse(()->AfterSalesInput.patch(b)),k));}
    @PutMapping("/{id}/state") public ResponseEntity<String> state(@PathVariable String id,@RequestBody Map<String,Object> b,@RequestHeader(value="Idempotency-Key",required=false) String k){return response(service.state(id(id),parse(()->AfterSalesInput.change(b)),k));}
    @PutMapping("/{id}/responsible") public ResponseEntity<String> assign(@PathVariable String id,@RequestBody Map<String,Object> b,@RequestHeader(value="Idempotency-Key",required=false) String k){return response(service.assign(id(id),parse(()->AfterSalesInput.assign(b)),k));}
    @PutMapping("/{id}/tracking") public ResponseEntity<String> track(@PathVariable String id,@RequestBody Map<String,Object> b,@RequestHeader(value="Idempotency-Key",required=false) String k){return response(service.track(id(id),parse(()->AfterSalesInput.track(b)),k));}
    @GetMapping("/{id}/history") public Page<History> history(@PathVariable String id,@RequestParam Map<String,String> q){int limit=parse(()->{AfterSalesInput.keys(q,Set.of("limit","cursor"));return AfterSalesInput.limit(q.get("limit"));});return service.history(id(id),limit,q.get("cursor"));}
    @ExceptionHandler(IdentityException.class) public ResponseEntity<ProblemDetail> error(IdentityException e){ProblemDetail p=ProblemDetail.forStatus(HttpStatusCode.valueOf(e.status()));p.setTitle(e.code());p.setDetail("Operacao de pos-venda nao concluida.");return ResponseEntity.status(e.status()).contentType(MediaType.APPLICATION_PROBLEM_JSON).cacheControl(CacheControl.noStore()).body(p);}
    @ExceptionHandler(HttpMessageNotReadableException.class) public ResponseEntity<ProblemDetail> invalid(HttpMessageNotReadableException ignored){return error(service.rejectInput(AfterSalesErrors.bad()));}
}
