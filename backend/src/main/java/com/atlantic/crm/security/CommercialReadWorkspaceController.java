package com.atlantic.crm.security;
import com.atlantic.crm.equipment.*;
import com.atlantic.crm.lead.*;
import com.atlantic.crm.identity.IdentityException;
import com.atlantic.crm.identity.IdentityPorts.Receipt;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

/** Explicit endpoints, no generic DTO or state mutation. */
@RestController
@RequestMapping("/api/v1")
@ConditionalOnProperty(name={"crm.api.enabled","crm.commercial.enabled","crm.commercial.read-workspaces.enabled"},havingValue="true")
public final class CommercialReadWorkspaceController {
 private final ManagedEquipmentService equipment;private final ManagedLeadService leads;
 public CommercialReadWorkspaceController(ManagedEquipmentService e,ManagedLeadService l){equipment=e;leads=l;}
 private static IdentityException bad(){return new IdentityException(400,"INVALID_INPUT");}
 private static void keys(Map<String,?> q,Set<String> allowed){if(q==null||!allowed.containsAll(q.keySet()))throw bad();}
 private static int limit(Map<String,String> q,Set<String> allowed){keys(q,allowed);try{int n=Integer.parseInt(q.getOrDefault("limit","20"));if(n<1||n>100)throw bad();return n;}catch(NumberFormatException e){throw bad();}}
 private static UUID uuid(Object raw){if(!(raw instanceof String s))throw bad();try{UUID id=UUID.fromString(s);if(!id.toString().equalsIgnoreCase(s))throw bad();return id;}catch(IllegalArgumentException e){throw bad();}}
 private static String str(Map<String,Object> b,String key,boolean nullable){Object v=b.get(key);if(v==null&&nullable)return null;if(!(v instanceof String s))throw bad();return s;}
 private static long version(Map<String,Object> b){Object v=b.get("expectedVersion");if(!(v instanceof Integer||v instanceof Long)||((Number)v).longValue()<0)throw bad();return ((Number)v).longValue();}
 private static ResponseEntity<String> receipt(Receipt r){return ResponseEntity.status(r.status()).cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_JSON).body(r.json());}
 @GetMapping("/customers/{customerId}/equipment") public Object equipment(@PathVariable String customerId,@RequestParam Map<String,String> q){return equipment.list(new EquipmentModel.Filter(uuid(customerId),q.get("model"),q.get("serial"),limit(q,Set.of("model","serial","limit","cursor")),q.get("cursor")));}
 @PostMapping("/customers/{customerId}/equipment") public ResponseEntity<String> register(@PathVariable String customerId,@RequestBody Map<String,Object> b,@RequestHeader(value="Idempotency-Key",required=false) String key){keys(b,Set.of("model","serial"));UUID c=uuid(customerId);return receipt(equipment.register(c,new EquipmentModel.Register(c,str(b,"model",false),str(b,"serial",true)),key));}
 @PutMapping("/customers/{customerId}/equipment/{id}") public ResponseEntity<String> edit(@PathVariable String customerId,@PathVariable String id,@RequestBody Map<String,Object> b,@RequestHeader(value="Idempotency-Key",required=false) String key){keys(b,Set.of("model","serial","expectedVersion"));if(!b.containsKey("serial"))throw bad();return receipt(equipment.edit(uuid(customerId),uuid(id),new ManagedEquipmentService.Edit(version(b),str(b,"model",false),str(b,"serial",true)),key));}
 @GetMapping("/customers/{customerId}/equipment/{id}/history") public Object equipmentHistory(@PathVariable String customerId,@PathVariable String id,@RequestParam Map<String,String> q){return equipment.history(uuid(customerId),uuid(id),limit(q,Set.of("limit","cursor")),q.get("cursor"));}
 @GetMapping("/leads") public Object list(@RequestParam Map<String,String> q){int n=limit(q,Set.of("q","state","classification","limit","cursor"));LeadModel.State state=null;try{if(q.containsKey("state"))state=LeadModel.State.valueOf(q.get("state"));}catch(IllegalArgumentException e){throw bad();}return leads.list(new LeadModel.Filter(q.get("q"),state,q.get("classification"),n,q.get("cursor")));}
 @GetMapping("/leads/queue") public Object queue(@RequestParam Map<String,String> q){return leads.queue(new LeadModel.QueueFilter(limit(q,Set.of("limit","cursor")),q.get("cursor")));}
 @GetMapping("/leads/assignees") public Object destinations(@RequestParam Map<String,String> q){return leads.destinations(limit(q,Set.of("limit","cursor")),q.get("cursor"));}
 @GetMapping("/leads/{id}") public Object lead(@PathVariable String id){return leads.get(uuid(id));}
 @GetMapping("/leads/{id}/history") public Object leadHistory(@PathVariable String id,@RequestParam Map<String,String> q){return leads.history(uuid(id),limit(q,Set.of("limit","cursor")),q.get("cursor"));}
 @PutMapping("/leads/{id}/classification") public ResponseEntity<String> classify(@PathVariable String id,@RequestBody Map<String,Object> b,@RequestHeader(value="Idempotency-Key",required=false) String k){keys(b,Set.of("expectedVersion","classification"));if(!b.containsKey("classification"))throw bad();return receipt(leads.classify(uuid(id),new LeadModel.Classify(version(b),str(b,"classification",true)),k));}
 @PutMapping("/leads/{id}/assignee") public ResponseEntity<String> assign(@PathVariable String id,@RequestBody Map<String,Object> b,@RequestHeader(value="Idempotency-Key",required=false) String k){keys(b,Set.of("expectedVersion","assigneeId"));return receipt(leads.assign(uuid(id),new LeadModel.Assign(version(b),uuid(b.get("assigneeId"))),k));}
 @PutMapping("/leads/{id}/claim") public ResponseEntity<String> claim(@PathVariable String id,@RequestBody Map<String,Object> b,@RequestHeader(value="Idempotency-Key",required=false) String k){keys(b,Set.of("expectedVersion"));return receipt(leads.claim(uuid(id),new LeadModel.Claim(version(b)),k));}
 @PutMapping("/leads/{id}/transfer") public ResponseEntity<String> transfer(@PathVariable String id,@RequestBody Map<String,Object> b,@RequestHeader(value="Idempotency-Key",required=false) String k){keys(b,Set.of("expectedVersion","assigneeId"));return receipt(leads.transfer(uuid(id),new LeadModel.Assign(version(b),uuid(b.get("assigneeId"))),k));}
 @ExceptionHandler(IdentityException.class) public ResponseEntity<ProblemDetail> denied(IdentityException e){var p=ProblemDetail.forStatus(HttpStatusCode.valueOf(e.status()));p.setTitle(e.code());p.setDetail("Operacao nao concluida.");return ResponseEntity.status(e.status()).cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(p);}
}
