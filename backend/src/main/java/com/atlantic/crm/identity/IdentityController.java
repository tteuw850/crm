package com.atlantic.crm.identity;

import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import static com.atlantic.crm.identity.IdentityDtos.*;
import static com.atlantic.crm.identity.IdentityPorts.Receipt;
import static com.atlantic.crm.identity.IdentityInput.*;

/** Disabled by default; A108 must explicitly compose the service and activate the module. */
@RestController
@RequestMapping("/api/v1")
@ConditionalOnProperty(name="crm.identity.enabled",havingValue="true")
public final class IdentityController {
    private final IdentityService service;
    public IdentityController(IdentityService service) { this.service=Objects.requireNonNull(service); }
    private static ResponseEntity<String> response(Receipt r) {
        if(r.json()==null) return ResponseEntity.status(r.status()).build();
        return ResponseEntity.status(r.status()).contentType(MediaType.APPLICATION_JSON).body(r.json());
    }
    @GetMapping("/users")
    public Page<UserView> users(@RequestParam Map<String,String> q) {
        keys(q,"status","teamId","q","limit","cursor");
        return service.users(new UserFilter(en(q,"status",UserStatus.class,false),
            q.containsKey("teamId")?uuid(q.get("teamId")):null,q.get("q"),pageLimit(q),q.get("cursor")));
    }
    @GetMapping("/users/{id}")
    public UserView user(@PathVariable String id) { return service.user(uuid(id)); }
    @PostMapping("/users")
    public ResponseEntity<String> createUser(@RequestBody Map<String,Object> m,@RequestHeader(value="Idempotency-Key",required=false) String key) {
        keys(m,"name","email","roleCode","teamIds");
        return response(service.createUser(new CreateUser(text(m,"name",true),text(m,"email",true),
            en(m,"roleCode",RoleCode.class,false),list(m,"teamIds")),key));
    }
    @PatchMapping("/users/{id}")
    public ResponseEntity<String> patchUser(@PathVariable String id,@RequestBody Map<String,Object> m,@RequestHeader(value="Idempotency-Key",required=false) String key) {
        keys(m,"expectedVersion","name","status");
        return response(service.patchUser(uuid(id),new PatchUser(expected(m),text(m,"name",false),
            en(m,"status",UserStatus.class,false)),key));
    }
    @PutMapping("/users/{id}/role")
    public ResponseEntity<String> role(@PathVariable String id,@RequestBody Map<String,Object> m,@RequestHeader(value="Idempotency-Key",required=false) String key) {
        keys(m,"expectedVersion","roleCode");
        return response(service.assignRole(uuid(id),new AssignRole(expected(m),en(m,"roleCode",RoleCode.class,true)),key));
    }
    @GetMapping("/roles")
    public List<RoleView> roles() { return service.roles(); }
    @GetMapping("/teams")
    public Page<TeamView> teams(@RequestParam Map<String,String> q) { keys(q,"limit","cursor"); return service.teams(pageLimit(q),q.get("cursor")); }
    @PostMapping("/teams")
    public ResponseEntity<String> createTeam(@RequestBody Map<String,Object> m,@RequestHeader(value="Idempotency-Key",required=false) String key) {
        keys(m,"name"); return response(service.createTeam(new CreateTeam(text(m,"name",true)),key));
    }
    @PatchMapping("/teams/{id}")
    public ResponseEntity<String> patchTeam(@PathVariable String id,@RequestBody Map<String,Object> m,@RequestHeader(value="Idempotency-Key",required=false) String key) {
        keys(m,"expectedVersion","name","active"); return response(service.patchTeam(uuid(id),new PatchTeam(expected(m),text(m,"name",false),bool(m,"active")),key));
    }
    @PutMapping("/teams/{id}/members")
    public ResponseEntity<String> members(@PathVariable String id,@RequestBody Map<String,Object> m,@RequestHeader(value="Idempotency-Key",required=false) String key) {
        keys(m,"expectedVersion","userIds"); return response(service.setMembers(uuid(id),new SetMembers(expected(m),list(m,"userIds")),key));
    }
    @GetMapping("/sellers")
    public Page<SellerView> sellers(@RequestParam Map<String,String> q) { keys(q,"limit","cursor"); return service.sellers(pageLimit(q),q.get("cursor")); }
    @PostMapping("/sellers")
    public ResponseEntity<String> createSeller(@RequestBody Map<String,Object> m,@RequestHeader(value="Idempotency-Key",required=false) String key) {
        keys(m,"userId","type"); return response(service.createSeller(new CreateSeller(uuid(text(m,"userId",true)),en(m,"type",SellerType.class,true)),key));
    }
    @PatchMapping("/sellers/{id}")
    public ResponseEntity<String> patchSeller(@PathVariable String id,@RequestBody Map<String,Object> m,@RequestHeader(value="Idempotency-Key",required=false) String key) {
        keys(m,"expectedVersion","type","active","routingStatus");
        return response(service.patchSeller(uuid(id),new PatchSeller(expected(m),en(m,"type",SellerType.class,false),
            bool(m,"active"),en(m,"routingStatus",RoutingStatus.class,false)),key));
    }
    @PostMapping("/users/{id}/sessions/revoke")
    public ResponseEntity<String> revokeSessions(@PathVariable String id,@RequestBody Map<String,Object> m,@RequestHeader(value="Idempotency-Key",required=false) String key) {
        keys(m,"reason"); return response(service.revokeSessions(uuid(id),new RevokeSessions(text(m,"reason",true)),key));
    }
    @ExceptionHandler(IdentityException.class)
    public ResponseEntity<ProblemDetail> error(IdentityException e) {
        ProblemDetail problem=ProblemDetail.forStatus(HttpStatusCode.valueOf(e.status()));
        problem.setTitle(e.code());
        problem.setDetail("Operacao de identidade nao concluida.");
        return ResponseEntity.status(e.status()).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem);
    }
    @ExceptionHandler({HttpMessageNotReadableException.class,MethodArgumentTypeMismatchException.class})
    public ResponseEntity<ProblemDetail> invalid(Exception ignored) { return error(IdentityException.bad()); }
}
