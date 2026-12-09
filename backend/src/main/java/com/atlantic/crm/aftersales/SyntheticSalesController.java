package com.atlantic.crm.aftersales;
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
@RequestMapping("/api/v1/commercial/synthetic-sales")
@ConditionalOnProperty(name={"crm.api.enabled","crm.commercial.enabled","crm.aftersales.enabled","crm.aftersales.synthetic.enabled","crm.api.dev-loopback"},havingValue="true")
public final class SyntheticSalesController {
 private final JdbcTemplate j;private final CommercialAccess access;private final IdentityCursor cursor;private final TransactionTemplate tx;
 public SyntheticSalesController(JdbcTemplate j,CommercialAccess a,IdentityCursor c,PlatformTransactionManager tm){this.j=j;access=a;cursor=c;tx=new TransactionTemplate(tm);}
 public record Option(UUID saleId,UUID customerId,String customerName,UUID ownerId,UUID teamId,String orderReference,String quality){}
 @GetMapping public ResponseEntity<AfterSalesModel.Page<Option>> list(@RequestParam Map<String,String> q){
  if(!Set.of("cursor").containsAll(q.keySet()))throw AfterSalesErrors.bad();
  try{
   var result=tx.execute(st->{
    var a=access.resolve();a.require("aftersales.read");a.require("aftersales.create");var scope=a.require("sale.read");a.require("customer.read");
    var args=new ArrayList<Object>();String sql="""
     select s.id,s.customer_id,c.name,s.owner_id,s.team_id,s.order_reference from synthetic_confirmed_sales s
     join customers c on c.id=s.customer_id and c.active and c.owner_user_id=s.owner_id and c.team_id=s.team_id
     where s.confirmed
     """;
    if(scope!=CommercialPermissions.Scope.GLOBAL){sql+=" and s.team_id=?";args.add(a.teams().iterator().next());}
    if(scope==CommercialPermissions.Scope.OWN){sql+=" and s.owner_id=?";args.add(a.id());}
    String b="synthetic-sales|"+a.id()+"|"+a.version()+"|"+a.role()+"|"+a.teams().stream().sorted().toList();UUID after=cursor.decode(b,q.get("cursor"));
    if(after!=null){sql+=" and s.id>?";args.add(after);}
    var rows=j.query(sql+" order by s.id limit 51",(r,n)->new Option(r.getObject(1,UUID.class),r.getObject(2,UUID.class),r.getString(3),r.getObject(4,UUID.class),r.getObject(5,UUID.class),r.getString(6),"SYNTHETIC"),args.toArray());
    var items=rows.stream().limit(50).toList();return new AfterSalesModel.Page<>(items,rows.size()>50?cursor.encode(b,items.getLast().saleId()):null);
   });return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
  }catch(IdentityException e){throw e;}catch(RuntimeException ex){throw AfterSalesErrors.unavailable();}
 }
 @ExceptionHandler(IdentityException.class) public ResponseEntity<ProblemDetail> error(IdentityException e){return ResponseEntity.status(e.status()).cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(ApiProblems.body(e.status(),e.code()));}
}

