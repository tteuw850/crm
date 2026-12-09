package com.atlantic.crm.routing;
import com.atlantic.crm.identity.IdentityException;
import com.atlantic.crm.shared.ApiProblems;
import java.time.LocalDate;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/v1/routing")
@ConditionalOnProperty(name={"crm.api.enabled","crm.commercial.enabled","crm.routing.admin.enabled"},havingValue="true")
public final class RoutingAdminController {
 private final RoutingAdminService service;
 public RoutingAdminController(RoutingAdminService s){service=s;}
 private static IdentityException bad(){return new IdentityException(400,"INVALID_INPUT");}
 @GetMapping("/calendar") public ResponseEntity<RoutingAdminService.CalendarView> calendar(){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.calendar());}
 @GetMapping("/alerts") public ResponseEntity<RoutingAdminService.AlertPage> alerts(@RequestParam Map<String,String> q){if(!Set.of("limit").containsAll(q.keySet()))throw bad();String v=q.getOrDefault("limit","50");if(!v.matches("[0-9]{1,3}"))throw bad();return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.alerts(Integer.parseInt(v)));}
 @PutMapping("/calendar") public ResponseEntity<String> change(@RequestBody Map<String,Object> b,@RequestHeader(value="Idempotency-Key",required=false) String key){
  if(b==null||!b.keySet().equals(Set.of("expectedVersion","holidays"))||!(b.get("expectedVersion") instanceof Integer||b.get("expectedVersion") instanceof Long)||!(b.get("holidays") instanceof List<?> dates)||dates.size()>500)throw bad();
  List<LocalDate> values;try{values=dates.stream().map(v->{if(!(v instanceof String s))throw bad();return LocalDate.parse(s);}).toList();}catch(java.time.DateTimeException e){throw bad();}
  var r=service.change(new RoutingAdminService.Change(((Number)b.get("expectedVersion")).longValue(),values),key);return ResponseEntity.status(r.status()).contentType(MediaType.APPLICATION_JSON).cacheControl(CacheControl.noStore()).body(r.json());
 }
 @ExceptionHandler(IdentityException.class) public ResponseEntity<ProblemDetail> error(IdentityException e){return ResponseEntity.status(e.status()).cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(ApiProblems.body(e.status(),e.code()));}
}

