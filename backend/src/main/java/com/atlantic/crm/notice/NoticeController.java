package com.atlantic.crm.notice;

import com.atlantic.crm.identity.*;
import com.atlantic.crm.shared.ApiProblems;
import java.time.Instant;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;
import static com.atlantic.crm.notice.NoticeModel.*;

@RestController
@RequestMapping("/api/v1/notices")
@ConditionalOnProperty(name={"crm.api.enabled","crm.commercial.enabled"},havingValue="true")
public final class NoticeController {
    private final NoticeService service;
    private final IdentityCursor cursor;
    public NoticeController(NoticeService service,IdentityCursor cursor){this.service=service;this.cursor=cursor;}
    @GetMapping public ResponseEntity<NoticeService.ApiPage> current(@RequestParam Map<String,String> q){return page(false,q);}
    @GetMapping("/history") public ResponseEntity<NoticeService.ApiPage> history(@RequestParam Map<String,String> q){return page(true,q);}
    private ResponseEntity<NoticeService.ApiPage> page(boolean history,Map<String,String> q){
        if(!Set.of("limit","cursor").containsAll(q.keySet()))throw new IdentityException(400,"INVALID_INPUT");
        int limit;
        try{limit=Integer.parseInt(q.getOrDefault("limit","20"));}catch(RuntimeException e){throw new IdentityException(400,"INVALID_INPUT");}
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.page(history,limit,q.get("cursor"),cursor));
    }
    private static UUID uuid(Object v){
        if(!(v instanceof String s))throw new IdentityException(400,"INVALID_INPUT");
        try{UUID id=UUID.fromString(s);if(!id.toString().equalsIgnoreCase(s))throw new IdentityException(400,"INVALID_INPUT");return id;}
        catch(IllegalArgumentException e){throw new IdentityException(400,"INVALID_INPUT");}
    }
    private static String str(Map<String,Object> b,String k){if(!(b.get(k) instanceof String s))throw new IdentityException(400,"INVALID_INPUT");return s;}
    @PostMapping public ResponseEntity<Map<String,UUID>> publish(@RequestBody Map<String,Object> b,
            @RequestHeader(value="Idempotency-Key",required=false) String command){
        if(!b.keySet().equals(Set.of("title","content","audience","teamIds","validFrom","validUntil"))||
            !(b.get("teamIds") instanceof List<?> ids)||ids.size()>10)throw new IdentityException(400,"INVALID_INPUT");
        var teams=new HashSet<UUID>();for(var id:ids)if(!teams.add(uuid(id)))throw new IdentityException(400,"INVALID_INPUT");
        Publish p;
        try{p=new Publish(str(b,"title"),str(b,"content"),Audience.valueOf(str(b,"audience")),teams,
            Instant.parse(str(b,"validFrom")),Instant.parse(str(b,"validUntil")));}
        catch(IllegalArgumentException|java.time.DateTimeException e){throw new IdentityException(400,"INVALID_INPUT");}
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore()).body(Map.of("id",service.publish(uuid(command),p)));
    }
    @ExceptionHandler(IdentityException.class) public ResponseEntity<ProblemDetail> error(IdentityException e){
        return ResponseEntity.status(e.status()).cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(ApiProblems.body(e.status(),e.code()));
    }
    @ExceptionHandler(HttpMessageNotReadableException.class) public ResponseEntity<ProblemDetail> bad(){return error(new IdentityException(400,"INVALID_INPUT"));}
}

