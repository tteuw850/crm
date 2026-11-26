package com.atlantic.crm.task;

import com.atlantic.crm.identity.IdentityException;
import com.atlantic.crm.identity.IdentityPorts.Receipt;
import java.util.*;
import java.util.function.Supplier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;
import static com.atlantic.crm.task.TaskModel.*;

@RestController
@RequestMapping("/api/v1/tasks")
@ConditionalOnProperty(name="crm.task.enabled",havingValue="true")
public final class TaskController {
    private final TaskService service;
    public TaskController(TaskService service){this.service=Objects.requireNonNull(service);}
    private <T>T parse(Supplier<T> parser){
        try{return parser.get();}catch(IdentityException e){throw service.rejectInput(e);}
    }
    private static <T> ResponseEntity<T> ok(T body){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);}
    private static ResponseEntity<String> response(Receipt r){
        return ResponseEntity.status(r.status()).contentType(MediaType.APPLICATION_JSON).cacheControl(CacheControl.noStore()).body(r.json());
    }
    @GetMapping
    public ResponseEntity<Page<View>> list(@RequestParam Map<String,String> query){return ok(service.list(parse(()->TaskInput.filter(query))));}
    @GetMapping("/{id}")
    public ResponseEntity<View> get(@PathVariable String id){return ok(service.get(parse(()->TaskInput.uuid(id))));}
    @PostMapping
    public ResponseEntity<String> create(@RequestBody Map<String,Object> body,@RequestHeader(value="Idempotency-Key",required=false) String key){
        return response(service.create(parse(()->TaskInput.create(body)),key));
    }
    @PutMapping("/{id}")
    public ResponseEntity<String> update(@PathVariable String id,@RequestBody Map<String,Object> body,@RequestHeader(value="Idempotency-Key",required=false) String key){
        return response(service.update(parse(()->TaskInput.uuid(id)),parse(()->TaskInput.update(body)),key));
    }
    @PostMapping("/{id}/complete")
    public ResponseEntity<String> complete(@PathVariable String id,@RequestBody Map<String,Object> body,@RequestHeader(value="Idempotency-Key",required=false) String key){
        return response(service.transition(parse(()->TaskInput.uuid(id)),parse(()->TaskInput.transition(body)),Status.COMPLETED,key));
    }
    @PostMapping("/{id}/cancel")
    public ResponseEntity<String> cancel(@PathVariable String id,@RequestBody Map<String,Object> body,@RequestHeader(value="Idempotency-Key",required=false) String key){
        return response(service.transition(parse(()->TaskInput.uuid(id)),parse(()->TaskInput.transition(body)),Status.CANCELLED,key));
    }
    @GetMapping("/{id}/history")
    public ResponseEntity<Page<History>> history(@PathVariable String id,@RequestParam Map<String,String> query){
        int limit=parse(()->{TaskInput.keys(query,Set.of("limit","cursor"));return TaskInput.limit(query.get("limit"));});
        return ok(service.history(parse(()->TaskInput.uuid(id)),limit,query.get("cursor")));
    }
    @ExceptionHandler(IdentityException.class)
    public ResponseEntity<ProblemDetail> error(IdentityException e){
        var problem=ProblemDetail.forStatus(HttpStatusCode.valueOf(e.status()));
        problem.setTitle(e.code());problem.setDetail("Operacao de tarefa nao concluida.");
        return ResponseEntity.status(e.status()).contentType(MediaType.APPLICATION_PROBLEM_JSON).cacheControl(CacheControl.noStore()).body(problem);
    }
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ProblemDetail> invalid(HttpMessageNotReadableException ignored){return error(service.rejectInput(bad()));}
}
