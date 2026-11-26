package com.atlantic.crm.channel;

import java.util.*;
import com.atlantic.crm.identity.IdentityException;
import com.atlantic.crm.identity.IdentityPorts.Receipt;
import com.atlantic.crm.shared.ApiProblems;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import static com.atlantic.crm.channel.ChannelModel.*;
import static com.atlantic.crm.channel.ChannelInput.*;

/** Requires explicit composition and approved A108 route allowlist; disabled by default. */
@RestController
@RequestMapping("/api/v1/channels")
@ConditionalOnProperty(name="crm.channel.enabled",havingValue="true")
public final class ChannelController {
    private final ChannelService service;
    public ChannelController(ChannelService service) { this.service=Objects.requireNonNull(service); }
    private static ResponseEntity<String> response(Receipt r) {
        return ResponseEntity.status(r.status()).contentType(MediaType.APPLICATION_JSON)
            .cacheControl(CacheControl.noStore()).body(r.json());
    }
    @GetMapping
    public Page list(@RequestParam Map<String,String> q) {
        keys(q,"kind","limit","cursor");
        int l=50;
        if(q.containsKey("limit")) {
            try { l=limit(Integer.parseInt(q.get("limit"))); } catch(NumberFormatException ex) { throw bad(); }
        }
        return service.list(en(q,"kind",Kind.class,false),l,q.get("cursor"));
    }
    @GetMapping("/{id}")
    public Channel get(@PathVariable String id) { return service.get(uuid(id)); }
    @PostMapping
    public ResponseEntity<String> create(@RequestBody Map<String,Object> body,
        @RequestHeader(value="Idempotency-Key",required=false) String key) {
        keys(body,"kind","label","teamIds","ownerUserId");
        return response(service.create(new Create(en(body,"kind",Kind.class,true),text(body,"label",true),
            teamList(body,true),body.containsKey("ownerUserId")?uuid(body.get("ownerUserId")):null),key));
    }
    @PatchMapping("/{id}")
    public ResponseEntity<String> patch(@PathVariable String id,@RequestBody Map<String,Object> body,
        @RequestHeader(value="Idempotency-Key",required=false) String key) {
        keys(body,"expectedVersion","label","teamIds","state");
        return response(service.patch(uuid(id),new Patch(expected(body),text(body,"label",false),
            teamList(body,false),en(body,"state",State.class,false)),key));
    }
    @ExceptionHandler(IdentityException.class)
    public ResponseEntity<ProblemDetail> error(IdentityException e) {
        return ResponseEntity.status(e.status()).contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .cacheControl(CacheControl.noStore()).body(ApiProblems.body(e.status(),e.code()));
    }
    @ExceptionHandler({HttpMessageNotReadableException.class,MethodArgumentTypeMismatchException.class})
    public ResponseEntity<ProblemDetail> invalid(Exception ignored) { return error(bad()); }
}
