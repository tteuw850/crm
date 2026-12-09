package com.atlantic.crm.notice;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static com.atlantic.crm.notice.NoticeModel.*;

/** Candidate SQL adapter; no operational DDL or bean. */
public final class JdbcNoticeStore {
    private final JdbcTemplate jdbc;
    public JdbcNoticeStore(JdbcTemplate jdbc){this.jdbc=Objects.requireNonNull(jdbc);}
    private void requireTx(){
        if(!TransactionSynchronizationManager.isActualTransactionActive()||
            !TransactionSynchronizationManager.hasResource(Objects.requireNonNull(jdbc.getDataSource())))
            throw new IllegalStateException("NOTICE_TRANSACTION_REQUIRED");
    }
    Optional<Stored> find(UUID actor,UUID commandId){
        requireTx();
        var rows=jdbc.query("""
            select id,title,content,audience,valid_from,valid_until
            from internal_notices where actor_id=? and command_id=?
            """,JdbcNoticeStore::view,actor,commandId);
        if(rows.isEmpty())return Optional.empty();
        var v=rows.getFirst();
        var teams=Set.copyOf(jdbc.query("select team_id from internal_notice_teams where notice_id=?",
            (r,n)->r.getObject(1,UUID.class),v.id()));
        return Optional.of(new Stored(v.id(),new Publish(v.title(),v.content(),v.audience(),
            teams,v.validFrom(),v.validUntil())));
    }
    private static View view(java.sql.ResultSet r,int n) throws java.sql.SQLException {
        return new View(r.getObject("id",UUID.class),r.getString("title"),
            r.getString("content"),Audience.valueOf(r.getString("audience")),
            r.getTimestamp("valid_from").toInstant(),r.getTimestamp("valid_until").toInstant());
    }
    boolean insert(UUID id,UUID actor,UUID commandId,Publish p,Instant now){
        requireTx();
        int inserted=jdbc.update("""
            insert into internal_notices(id,actor_id,command_id,title,content,audience,valid_from,valid_until,created_at)
            values (?,?,?,?,?,?,?,?,?) on conflict(actor_id,command_id) do nothing
            """,id,actor,commandId,p.title(),p.content(),p.audience().name(),
            Timestamp.from(p.validFrom()),Timestamp.from(p.validUntil()),Timestamp.from(now));
        if(inserted==0)return false;
        for(UUID team:p.teamIds())
            jdbc.update("insert into internal_notice_teams(notice_id,team_id) values (?,?)",id,team);
        return true;
    }
    Page history(int limit,UUID after){
        requireTx();
        String sql="select id,title,content,audience,valid_from,valid_until from internal_notices";
        var args=new ArrayList<Object>();
        if(after!=null){sql+=" where id>?";args.add(after);}
        args.add(limit+1);
        var items=jdbc.query(sql+" order by id limit ?",JdbcNoticeStore::view,args.toArray());
        boolean more=items.size()>limit;
        var page=more?items.subList(0,limit):items;
        return new Page(page,more?page.getLast().id():null);
    }
    Page current(Set<UUID> teams,Instant now,int limit,UUID after){
        requireTx();
        var args=new ArrayList<Object>();
        args.add(Timestamp.from(now));args.add(Timestamp.from(now));
        String audience="n.audience='GLOBAL'";
        if(!teams.isEmpty()){
            String markers=String.join(",",Collections.nCopies(teams.size(),"?"));
            audience+=" or (n.audience='TEAMS' and exists (select 1 from internal_notice_teams t where t.notice_id=n.id and t.team_id in ("+markers+")))";
            args.addAll(teams);
        }
        String sql="select n.id,n.title,n.content,n.audience,n.valid_from,n.valid_until from internal_notices n where n.valid_from<=? and n.valid_until>? and ("+audience+")";
        if(after!=null){sql+=" and n.id>?";args.add(after);}
        sql+=" order by n.id limit ?";args.add(limit+1);
        var items=jdbc.query(sql,JdbcNoticeStore::view,args.toArray());
        boolean more=items.size()>limit;
        var page=more?items.subList(0,limit):items;
        return new Page(page,more?page.getLast().id():null);
    }
}

