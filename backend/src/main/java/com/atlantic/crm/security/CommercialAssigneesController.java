package com.atlantic.crm.security;

import com.atlantic.crm.identity.*;
import com.atlantic.crm.shared.ApiProblems;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/commercial/assignees")
@ConditionalOnProperty(name={"crm.api.enabled","crm.commercial.enabled"},havingValue="true")
public final class CommercialAssigneesController {
    private final CommercialAccess access;private final JdbcTemplate jdbc;private final TransactionTemplate tx;private final IdentityCursor cursor;private final Environment env;
    public CommercialAssigneesController(CommercialAccess a,JdbcTemplate j,PlatformTransactionManager tm,IdentityCursor c,Environment e){access=a;jdbc=j;tx=new TransactionTemplate(tm);cursor=c;env=e;}
    public record Option(UUID id,String name,UUID teamId){}
    public record Page(List<Option> items,String nextCursor){}
    @GetMapping public ResponseEntity<Page> list(@RequestParam Map<String,String> q){
        if(!Set.of("module","cursor").containsAll(q.keySet()))throw new IdentityException(400,"INVALID_INPUT");
        String mod=q.get("module");
        boolean opp="opportunities".equals(mod);
        boolean imp="imports".equals(mod),vis="visits".equals(mod),aft="aftersales".equals(mod),cust="customers".equals(mod);
        if(!opp&&!imp&&!vis&&!aft&&!cust&&!"tasks".equals(mod))throw new IdentityException(400,"INVALID_INPUT");
        String prefix=opp?"opportunity":imp?"importcsv":vis?"visit":aft?"aftersales":cust?"customer":"task";
        if(!env.getProperty("crm."+prefix+".enabled",Boolean.class,false))throw new IdentityException(404,"NOT_FOUND");
        Page p=tx.execute(st->{
            var a=access.resolve();if(imp){a.require("importcsv.preview");a.require("lead.create");a.require("lead.queue.read");}else a.require(prefix+".read");
            CommercialPermissions.Scope scope;
            if(cust)scope=a.require("customer.create");
            else if(imp)scope=a.require("importcsv.preview");
            else if(a.has(prefix+".assign"))scope=a.require(prefix+".assign");
            else if((opp||vis||aft)&&a.has(prefix+".create")&&a.require(prefix+".create")==CommercialPermissions.Scope.OWN)scope=CommercialPermissions.Scope.OWN;
            else throw new IdentityException(403,"FORBIDDEN");
            String binding="assignee|"+prefix+"|"+a.id()+"|"+a.version()+"|"+scope+"|"+a.teams().stream().sorted().toList();
            UUID after=cursor.decode(binding,q.get("cursor"));var args=new ArrayList<Object>();
            String sql="""
                select u.id,u.name,t.id as team_id from users u join team_members m on m.user_id=u.id and m.left_at is null
                join teams t on t.id=m.team_id and t.active join user_roles ur on ur.user_id=u.id and ur.revoked_at is null
                join roles r on r.id=ur.role_id and r.active
                where u.status='ACTIVE' and (select count(*) from user_roles x where x.user_id=u.id and x.revoked_at is null)=1
                and (select count(*) from team_members x join teams y on y.id=x.team_id and y.active where x.user_id=u.id and x.left_at is null)=1
                """;
            if(opp||imp||vis||aft||cust)sql+=" and exists(select 1 from seller_profiles sp where sp.user_id=u.id and sp.active and ((r.code='SELLER_INTERNAL' and sp.type='INTERNAL') or (r.code='SELLER_EXTERNAL' and sp.type='EXTERNAL')))";
            if(scope!=CommercialPermissions.Scope.GLOBAL){sql+=" and t.id=?";args.add(a.teams().iterator().next());}
            if(scope==CommercialPermissions.Scope.OWN){sql+=" and u.id=?";args.add(a.id());}
            if(after!=null){sql+=" and u.id>?";args.add(after);}
            var rows=jdbc.query(sql+" order by u.id limit 51",(r,n)->new Option(r.getObject("id",UUID.class),r.getString("name"),r.getObject("team_id",UUID.class)),args.toArray());
            var items=rows.stream().limit(50).toList();return new Page(items,rows.size()>50?cursor.encode(binding,items.getLast().id()):null);
        });
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(p);
    }
    @ExceptionHandler(IdentityException.class) public ResponseEntity<ProblemDetail> error(IdentityException e){
        return ResponseEntity.status(e.status()).cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(ApiProblems.body(e.status(),e.code()));
    }
}

