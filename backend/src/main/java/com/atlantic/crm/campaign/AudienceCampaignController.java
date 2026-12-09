package com.atlantic.crm.campaign;
import java.time.*;
import java.util.*;
import java.util.function.Supplier;
import com.atlantic.crm.identity.IdentityException;
import com.atlantic.crm.identity.IdentityPorts.Receipt;
import com.atlantic.crm.shared.ApiProblems;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;
import static com.atlantic.crm.campaign.AudienceCampaignService.*;
@RestController
@RequestMapping("/api/v1/campaigns")
@ConditionalOnProperty(name={"crm.api.enabled","crm.commercial.enabled","crm.campaign.audience.enabled"},havingValue="true")
public final class AudienceCampaignController {
 private final AudienceCampaignService service;
 public AudienceCampaignController(AudienceCampaignService s){service=s;}
 private <T>T parse(Supplier<T> f){try{return f.get();}catch(IdentityException e){throw service.reject(e);}catch(IllegalArgumentException|DateTimeException e){throw service.reject(bad());}}
 private static String text(Object o){if(!(o instanceof String s))throw bad();return s;}
 private static UUID id(Object o){String s=text(o);UUID id=UUID.fromString(s);if(!id.toString().equalsIgnoreCase(s))throw bad();return id;}
 private static long version(Object v){if(!(v instanceof Integer||v instanceof Long)||((Number)v).longValue()<0)throw bad();return ((Number)v).longValue();}
 private static void keys(Map<String,?> m,Set<String> allowed){if(m==null||!allowed.containsAll(m.keySet()))throw bad();}
 private static Draft draft(Map<String,?> m,boolean edit){var allowed=new HashSet<>(Set.of("title","description","startsOn","endsOn","audience","teamIds"));if(edit)allowed.add("expectedVersion");keys(m,allowed);if(!(m.get("teamIds") instanceof List<?> teams)||teams.size()>10)throw bad();return new Draft(text(m.get("title")),m.get("description")==null?null:text(m.get("description")),LocalDate.parse(text(m.get("startsOn"))),LocalDate.parse(text(m.get("endsOn"))),Audience.valueOf(text(m.get("audience"))),teams.stream().map(AudienceCampaignController::id).toList());}
 private static int limit(String v){if(v==null)return 50;if(!v.matches("[0-9]{1,3}"))throw bad();return Integer.parseInt(v);}
 private static <T>ResponseEntity<T> ok(T v){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(v);}
 private static ResponseEntity<String> result(Receipt r){return ResponseEntity.status(r.status()).cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_JSON).body(r.json());}
 @GetMapping public ResponseEntity<Page<View>> list(@RequestParam Map<String,String> q){return ok(service.list(parse(()->{keys(q,Set.of("q","activeOn","audience","limit","cursor"));return new Filter(q.get("q"),q.containsKey("activeOn")?LocalDate.parse(q.get("activeOn")):null,q.containsKey("audience")?Audience.valueOf(q.get("audience")):null,limit(q.get("limit")),q.get("cursor"));})));}
 @GetMapping("/teams") public ResponseEntity<Page<Team>> teams(@RequestParam Map<String,String> q){parse(()->{keys(q,Set.of("cursor"));return true;});return ok(service.teams(q.get("cursor")));}
 @GetMapping("/{id}") public ResponseEntity<View> get(@PathVariable String id){return ok(service.get(parse(()->id(id))));}
 @PostMapping public ResponseEntity<String> create(@RequestBody Map<String,Object> b,@RequestHeader(value="Idempotency-Key",required=false) String k){return result(service.create(parse(()->draft(b,false)),k));}
 @PatchMapping("/{id}") public ResponseEntity<String> update(@PathVariable String id,@RequestBody Map<String,Object> b,@RequestHeader(value="Idempotency-Key",required=false) String k){return result(service.update(parse(()->id(id)),parse(()->{Draft d=draft(b,true);return new Update(version(b.get("expectedVersion")),d);}),k));}
 @PutMapping("/{id}/opportunities/{opportunity}") public ResponseEntity<String> link(@PathVariable String id,@PathVariable String opportunity,@RequestBody Map<String,Object> b,@RequestHeader(value="Idempotency-Key",required=false) String k){return result(service.link(parse(()->id(id)),parse(()->id(opportunity)),parse(()->{keys(b,Set.of("expectedVersion"));return new Link(version(b.get("expectedVersion")));}),k));}
 @GetMapping("/{id}/opportunities") public ResponseEntity<Page<Linked>> linked(@PathVariable String id,@RequestParam Map<String,String> q){return ok(service.linked(parse(()->id(id)),parse(()->{keys(q,Set.of("limit","cursor"));return limit(q.get("limit"));}),q.get("cursor")));}
 @GetMapping("/{id}/conversions") public ResponseEntity<Metric> metric(@PathVariable String id){return ok(service.conversions(parse(()->id(id))));}
 @ExceptionHandler(IdentityException.class) public ResponseEntity<ProblemDetail> error(IdentityException e){return ResponseEntity.status(e.status()).cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(ApiProblems.body(e.status(),e.code()));}
 @ExceptionHandler(HttpMessageNotReadableException.class) public ResponseEntity<ProblemDetail> invalid(HttpMessageNotReadableException ignored){return error(service.reject(bad()));}
}

