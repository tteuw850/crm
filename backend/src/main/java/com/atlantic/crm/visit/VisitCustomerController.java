package com.atlantic.crm.visit;
import com.atlantic.crm.identity.*;
import com.atlantic.crm.security.*;
import com.atlantic.crm.shared.ApiProblems;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/v1/commercial/visit-customers")
@ConditionalOnProperty(name={"crm.api.enabled","crm.commercial.enabled","crm.visit.enabled"},havingValue="true")
public final class VisitCustomerController {
    private final JdbcTemplate j;private final CommercialAccess access;private final IdentityCursor cursor;private final TransactionTemplate tx;
    public VisitCustomerController(JdbcTemplate j,CommercialAccess a,IdentityCursor c,PlatformTransactionManager tm){this.j=j;access=a;cursor=c;tx=new TransactionTemplate(tm);}
    public record Option(UUID id,String name){}
    @GetMapping public ResponseEntity<VisitModel.Page<Option>> list(@RequestParam Map<String,String> q){
        if(!Set.of("assigneeId","cursor").containsAll(q.keySet()))throw VisitModel.bad();
        UUID owner;try{String s=q.get("assigneeId");owner=UUID.fromString(s);if(!owner.toString().equalsIgnoreCase(s))throw VisitModel.bad();}catch(IllegalArgumentException|NullPointerException e){throw VisitModel.bad();}
        var page=tx.execute(st->{
            var a=access.resolve();a.require("visit.read");a.require("customer.read");
            String cap=a.has("visit.create")?"visit.create":"visit.update";a.require(cap);
            var teams=j.queryForList("select t.id from teams t join team_members m on m.team_id=t.id and m.left_at is null join users u on u.id=m.user_id and u.status='ACTIVE' where t.active and u.id=?",UUID.class,owner);
            if(teams.size()!=1||!a.visible(cap,owner,teams.getFirst())||!a.visible("customer.read",owner,teams.getFirst())||!a.visible("visit.read",owner,teams.getFirst())||!a.id().equals(owner)&&!a.visible("visit.assign",owner,teams.getFirst()))throw VisitModel.missing();
            String b="visit-customers|"+a.id()+"|"+a.version()+"|"+a.role()+"|"+owner+"|"+teams.getFirst();UUID after=cursor.decode(b,q.get("cursor"));
            var args=new ArrayList<Object>(List.of(owner,teams.getFirst()));String sql="select id,name from customers where active and owner_user_id=? and team_id=?";
            if(after!=null){sql+=" and id>?";args.add(after);}
            var rows=j.query(sql+" order by id limit 51",(r,n)->new Option(r.getObject(1,UUID.class),r.getString(2)),args.toArray());var items=rows.stream().limit(50).toList();return new VisitModel.Page<>(items,rows.size()>50?cursor.encode(b,items.getLast().id()):null);
        });return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(page);
    }
    @ExceptionHandler(IdentityException.class) public ResponseEntity<ProblemDetail> error(IdentityException e){return ResponseEntity.status(e.status()).cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(ApiProblems.body(e.status(),e.code()));}
}

