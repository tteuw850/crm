package com.atlantic.crm.message;
import java.util.*;
import com.atlantic.crm.identity.IdentityException;
import com.atlantic.crm.shared.ApiProblems;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import static com.atlantic.crm.message.MessageModel.*;

@RestController
@RequestMapping("/api/v1/conversations/{id}/messages")
@ConditionalOnProperty(name="crm.message.enabled",havingValue="true")
public final class MessageController {
    private final MessageHistoryService history;
    public MessageController(MessageHistoryService history){this.history=Objects.requireNonNull(history);}
    @GetMapping public ResponseEntity<Page> list(@PathVariable String id,@RequestParam Map<String,String> q){
        if(!Set.of("limit","cursor").containsAll(q.keySet()))throw bad();
        try{
            if(!id.matches("[0-9a-fA-F]{8}-(?:[0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12}"))throw bad();
            int limit=q.containsKey("limit")?Integer.parseInt(q.get("limit")):50;
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(history.list(UUID.fromString(id),limit,q.get("cursor")));
        }catch(IllegalArgumentException e){throw bad();}
    }
    private static IdentityException bad(){return new IdentityException(400,"INVALID_INPUT");}
    @ExceptionHandler(IdentityException.class)
    public ResponseEntity<ProblemDetail> error(IdentityException e){
        return ResponseEntity.status(e.status()).contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .cacheControl(CacheControl.noStore()).body(ApiProblems.body(e.status(),e.code()));
    }
}
