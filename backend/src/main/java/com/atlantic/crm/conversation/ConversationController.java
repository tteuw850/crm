package com.atlantic.crm.conversation;
import java.util.*;
import com.atlantic.crm.identity.IdentityException;
import com.atlantic.crm.identity.IdentityPorts.Receipt;
import com.atlantic.crm.shared.ApiProblems;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import static com.atlantic.crm.conversation.ConversationModel.*;
import static com.atlantic.crm.conversation.ConversationInput.*;

@RestController
@RequestMapping("/api/v1/conversations")
@ConditionalOnProperty(name="crm.conversation.enabled",havingValue="true")
public final class ConversationController {
    private final ConversationService service;
    public ConversationController(ConversationService service){this.service=Objects.requireNonNull(service);}
    private static ResponseEntity<String> response(Receipt r){
        return ResponseEntity.status(r.status()).contentType(MediaType.APPLICATION_JSON).cacheControl(CacheControl.noStore()).body(r.json());
    }
    @GetMapping public Page list(@RequestParam Map<String,String> q){
        keys(q,"state","channelId","teamId","assigneeId","waiting","q","limit","cursor");
        try{
            Boolean waiting=null;
            if(q.containsKey("waiting")){
                if(!Set.of("true","false").contains(q.get("waiting")))throw bad();waiting=Boolean.valueOf(q.get("waiting"));
            }
            return service.list(new Filter(q.containsKey("state")?State.valueOf(q.get("state")):null,optional(q,"channelId"),
                optional(q,"teamId"),optional(q,"assigneeId"),waiting,q.get("q"),q.containsKey("limit")?Integer.parseInt(q.get("limit")):50,q.get("cursor")));
        }catch(IllegalArgumentException e){throw bad();}
    }
    @GetMapping("/{id}") public View get(@PathVariable String id){return service.get(uuid(id));}
    @PostMapping public ResponseEntity<String> create(@RequestBody Map<String,Object> body,
        @RequestHeader(value="Idempotency-Key",required=false) String key){
        keys(body,"channelId","channelIdentityId","contactId");
        return response(service.create(new Create(uuid(body.get("channelId")),uuid(body.get("channelIdentityId")),optional(body,"contactId")),key));
    }
    @PostMapping("/{id}/claim") public ResponseEntity<String> claim(@PathVariable String id,@RequestBody Map<String,Object> body,
        @RequestHeader(value="Idempotency-Key",required=false) String key){return change(id,Action.CLAIM,body,key);}
    @PostMapping("/{id}/transfer") public ResponseEntity<String> transfer(@PathVariable String id,@RequestBody Map<String,Object> body,
        @RequestHeader(value="Idempotency-Key",required=false) String key){return change(id,Action.TRANSFER,body,key);}
    @PostMapping("/{id}/close") public ResponseEntity<String> close(@PathVariable String id,@RequestBody Map<String,Object> body,
        @RequestHeader(value="Idempotency-Key",required=false) String key){return change(id,Action.CLOSE,body,key);}
    @PostMapping("/{id}/reopen") public ResponseEntity<String> reopen(@PathVariable String id,@RequestBody Map<String,Object> body,
        @RequestHeader(value="Idempotency-Key",required=false) String key){return change(id,Action.REOPEN,body,key);}
    private ResponseEntity<String> change(String id,Action a,Map<String,Object> b,String key){
        switch(a){case CLAIM->keys(b,"expectedVersion");case TRANSFER->keys(b,"expectedVersion","targetTeamId","targetAssigneeId","reason");
            case CLOSE,REOPEN->keys(b,"expectedVersion","reason");}
        return response(service.change(uuid(id),a,new Change(version(b),optional(b,"targetTeamId"),optional(b,"targetAssigneeId"),text(b,"reason",a!=Action.CLAIM)),key));
    }
    @ExceptionHandler(IdentityException.class)
    public ResponseEntity<ProblemDetail> error(IdentityException e){
        return ResponseEntity.status(e.status()).contentType(MediaType.APPLICATION_PROBLEM_JSON).cacheControl(CacheControl.noStore()).body(ApiProblems.body(e.status(),e.code()));
    }
    @ExceptionHandler({HttpMessageNotReadableException.class,MethodArgumentTypeMismatchException.class})
    public ResponseEntity<ProblemDetail> invalid(Exception ignored){return error(bad());}
}
