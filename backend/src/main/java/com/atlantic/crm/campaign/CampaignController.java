package com.atlantic.crm.campaign;
import java.util.*;
import java.util.function.Supplier;
import com.atlantic.crm.identity.IdentityException;
import com.atlantic.crm.identity.IdentityPorts.Receipt;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;
import static com.atlantic.crm.campaign.CampaignModel.*;
@RestController
@RequestMapping("/api/v1/campaigns")
@ConditionalOnProperty(name="crm.campaign.enabled",havingValue="true")
public final class CampaignController {
    private final CampaignService service;
    public CampaignController(CampaignService service){this.service=Objects.requireNonNull(service);}
    private <T>T parse(Supplier<T> f){try{return f.get();}catch(IdentityException e){throw service.rejectInput(e);}}
    private UUID id(String s){return parse(()->CampaignInput.uuid(s,true));}
    private static ResponseEntity<String> response(Receipt r){return ResponseEntity.status(r.status()).contentType(MediaType.APPLICATION_JSON).cacheControl(CacheControl.noStore()).body(r.json());}
    @GetMapping public Page<View> list(@RequestParam Map<String,String> q){return service.list(parse(()->CampaignInput.filter(q)));}
    @GetMapping("/{id}") public View get(@PathVariable String id){return service.get(id(id));}
    @PostMapping public ResponseEntity<String> create(@RequestBody Map<String,Object> b,@RequestHeader(value="Idempotency-Key",required=false) String k){return response(service.create(parse(()->CampaignInput.create(b)),k));}
    @PatchMapping("/{id}") public ResponseEntity<String> patch(@PathVariable String id,@RequestBody Map<String,Object> b,@RequestHeader(value="Idempotency-Key",required=false) String k){return response(service.patch(id(id),parse(()->CampaignInput.patch(b)),k));}
    @PutMapping("/{id}/leads/{leadId}") public ResponseEntity<String> link(@PathVariable String id,@PathVariable String leadId,@RequestBody Map<String,Object> b,@RequestHeader(value="Idempotency-Key",required=false) String k){return response(service.link(id(id),id(leadId),parse(()->CampaignInput.link(b)),k));}
    @GetMapping("/{id}/leads") public Page<Attribution> leads(@PathVariable String id,@RequestParam Map<String,String> q){int limit=parse(()->{CampaignInput.keys(q,Set.of("limit","cursor"));return CampaignInput.limit(q.get("limit"));});return service.leads(id(id),limit,q.get("cursor"));}
    @GetMapping("/{id}/conversions") public Conversions conversions(@PathVariable String id,@RequestParam Map<String,String> q){parse(()->{CampaignInput.keys(q,Set.of());return true;});return service.conversions(id(id));}
    @ExceptionHandler(IdentityException.class) public ResponseEntity<ProblemDetail> error(IdentityException e){ProblemDetail p=ProblemDetail.forStatus(HttpStatusCode.valueOf(e.status()));p.setTitle(e.code());p.setDetail("Operacao de campanha nao concluida.");return ResponseEntity.status(e.status()).contentType(MediaType.APPLICATION_PROBLEM_JSON).cacheControl(CacheControl.noStore()).body(p);}
    @ExceptionHandler(HttpMessageNotReadableException.class) public ResponseEntity<ProblemDetail> invalid(HttpMessageNotReadableException ignored){return error(service.rejectInput(CampaignErrors.bad()));}
}
