package com.atlantic.crm.customer;

import java.util.*;
import java.util.function.Supplier;
import com.atlantic.crm.identity.IdentityException;
import com.atlantic.crm.identity.IdentityPorts.Receipt;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;
import static com.atlantic.crm.customer.CustomerDtos.*;

@RestController
@RequestMapping("/api/v1/customers")
@ConditionalOnProperty(name="crm.customer.enabled",havingValue="true")
public final class CustomerController {
    private final CustomerService service;
    public CustomerController(CustomerService service){this.service=Objects.requireNonNull(service);}
    private <T>T parse(Supplier<T> input){
        try{return input.get();}catch(IdentityException e){throw service.rejectInput(e);}
    }
    private static ResponseEntity<String> response(Receipt r){
        return ResponseEntity.status(r.status()).contentType(MediaType.APPLICATION_JSON).cacheControl(CacheControl.noStore()).body(r.json());
    }
    @GetMapping
    public Page<View> list(@RequestParam Map<String,String> query){return service.list(parse(()->CustomerInput.filter(query)));}
    @GetMapping("/{id}")
    public View get(@PathVariable String id){return service.get(parse(()->CustomerInput.uuid(id)));}
    @PostMapping
    public ResponseEntity<String> create(@RequestBody Map<String,Object> body,@RequestHeader(value="Idempotency-Key",required=false) String key){
        var d=parse(()->CustomerInput.destination(body));return response(service.create(d.data(),d.ownerId(),d.teamId(),key));
    }
    @PatchMapping("/{id}")
    public ResponseEntity<String> patch(@PathVariable String id,@RequestBody Map<String,Object> body,@RequestHeader(value="Idempotency-Key",required=false) String key){
        return response(service.patch(parse(()->CustomerInput.uuid(id)),parse(()->CustomerInput.patch(body)),key));
    }
    @PutMapping("/{id}/favorite")
    public ResponseEntity<String> favorite(@PathVariable String id,@RequestBody Map<String,Object> body,@RequestHeader(value="Idempotency-Key",required=false) String key){
        return response(service.favorite(parse(()->CustomerInput.uuid(id)),parse(()->CustomerInput.favorite(body)),key));
    }
    @GetMapping("/{id}/history")
    public Page<History> history(@PathVariable String id,@RequestParam Map<String,String> q){
        UUID customer=parse(()->CustomerInput.uuid(id));int limit=parse(()->{CustomerInput.keys(q,Set.of("limit","cursor"));return CustomerInput.limit(q.get("limit"));});
        return service.history(customer,limit,q.get("cursor"));
    }
    @ExceptionHandler(IdentityException.class)
    public ResponseEntity<ProblemDetail> error(IdentityException e){
        ProblemDetail p=ProblemDetail.forStatus(HttpStatusCode.valueOf(e.status()));p.setTitle(e.code());p.setDetail("Operacao de cliente nao concluida.");
        return ResponseEntity.status(e.status()).contentType(MediaType.APPLICATION_PROBLEM_JSON).cacheControl(CacheControl.noStore()).body(p);
    }
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ProblemDetail> invalid(HttpMessageNotReadableException ignored){return error(service.rejectInput(CustomerErrors.bad()));}
}
