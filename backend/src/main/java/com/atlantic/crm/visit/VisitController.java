package com.atlantic.crm.visit;

import com.atlantic.crm.identity.IdentityException;
import com.atlantic.crm.identity.IdentityPorts.Receipt;
import com.atlantic.crm.shared.ApiProblems;
import java.time.Instant;
import java.util.*;
import java.util.function.Supplier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;
import static com.atlantic.crm.visit.VisitModel.*;

@RestController
@RequestMapping("/api/v1/visits")
@ConditionalOnProperty(name="crm.visit.enabled",havingValue="true")
public final class VisitController {
    private final VisitService service;
    public VisitController(VisitService s){service=s;}
    private <T>T parse(Supplier<T> f){try{return f.get();}catch(IdentityException e){throw service.rejectInput(e);}catch(IllegalArgumentException|java.time.DateTimeException e){throw service.rejectInput(bad());}}
    private static String text(Object o){if(!(o instanceof String s))throw bad();return s;}
    private static UUID id(Object o){String s=text(o);UUID u=UUID.fromString(s);if(!u.toString().equalsIgnoreCase(s))throw bad();return u;}
    private static long number(Object o){if(!(o instanceof Integer||o instanceof Long))throw bad();return ((Number)o).longValue();}
    private static void keys(Map<String,?> m,Set<String> fields){if(m==null||!fields.containsAll(m.keySet()))throw bad();}
    private static Draft draft(Map<String,?> m,boolean update){
        var fields=new HashSet<>(Set.of("customerId","assigneeId","startsAt","durationMinutes","notes"));if(update)fields.add("expectedVersion");keys(m,fields);
        long duration=number(m.get("durationMinutes"));if(duration<1||duration>1440)throw bad();
        return new Draft(id(m.get("customerId")),id(m.get("assigneeId")),Instant.parse(text(m.get("startsAt"))),(int)duration,m.get("notes")==null?null:text(m.get("notes")));
    }
    private static int limit(String n){if(n==null)return 50;if(!n.matches("[0-9]{1,3}"))throw bad();return Integer.parseInt(n);}
    private static <T> ResponseEntity<T> ok(T body){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);}
    private static ResponseEntity<String> result(Receipt r){return ResponseEntity.status(r.status()).cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_JSON).body(r.json());}
    @GetMapping public ResponseEntity<Page<View>> list(@RequestParam Map<String,String> q){return ok(service.list(parse(()->{keys(q,Set.of("from","until","state","limit","cursor"));return new Filter(q.containsKey("from")?Instant.parse(q.get("from")):null,q.containsKey("until")?Instant.parse(q.get("until")):null,q.containsKey("state")?State.valueOf(q.get("state")):null,limit(q.get("limit")),q.get("cursor"));})));}
    @GetMapping("/{id}") public ResponseEntity<View> get(@PathVariable String id){return ok(service.get(parse(()->id(id))));}
    @PostMapping public ResponseEntity<String> create(@RequestBody Map<String,Object> b,@RequestHeader(value="Idempotency-Key",required=false) String key){return result(service.create(parse(()->draft(b,false)),key));}
    @PutMapping("/{id}") public ResponseEntity<String> update(@PathVariable String id,@RequestBody Map<String,Object> b,@RequestHeader(value="Idempotency-Key",required=false) String key){return result(service.update(parse(()->id(id)),parse(()->{Draft d=draft(b,true);return new Update(number(b.get("expectedVersion")),d);}),key));}
    @PutMapping("/{id}/state") public ResponseEntity<String> change(@PathVariable String id,@RequestBody Map<String,Object> b,@RequestHeader(value="Idempotency-Key",required=false) String key){return result(service.change(parse(()->id(id)),parse(()->{keys(b,Set.of("expectedVersion","state"));return new Change(number(b.get("expectedVersion")),State.valueOf(text(b.get("state"))));}),key));}
    @GetMapping("/{id}/history") public ResponseEntity<Page<History>> history(@PathVariable String id,@RequestParam Map<String,String> q){return ok(service.history(parse(()->id(id)),parse(()->{keys(q,Set.of("limit","cursor"));return limit(q.get("limit"));}),q.get("cursor")));}
    @ExceptionHandler(IdentityException.class) public ResponseEntity<ProblemDetail> error(IdentityException e){return ResponseEntity.status(e.status()).cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(ApiProblems.body(e.status(),e.code()));}
    @ExceptionHandler(HttpMessageNotReadableException.class) public ResponseEntity<ProblemDetail> invalid(HttpMessageNotReadableException ignored){return error(service.rejectInput(bad()));}
}

