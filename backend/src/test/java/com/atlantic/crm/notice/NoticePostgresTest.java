package com.atlantic.crm.notice;

import com.atlantic.crm.identity.IdentityDtos.RoleCode;
import com.atlantic.crm.identity.IdentityException;
import com.atlantic.crm.identity.IdentityPorts.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import static org.junit.jupiter.api.Assertions.*;
import static com.atlantic.crm.notice.NoticeModel.*;

@Testcontainers
class NoticePostgresTest {
    @Container static final PostgreSQLContainer DB=new PostgreSQLContainer("postgres:17-alpine").withDatabaseName("notice_a324_test");
    static JdbcTemplate jdbc;
    static JdbcTransactionManager manager;
    static final UUID MASTER=UUID.randomUUID(),USER=UUID.randomUUID(),A=UUID.randomUUID(),B=UUID.randomUUID();
    static final Instant NOW=Instant.parse("2026-11-30T13:00:00Z");
    static final Clock CLOCK=Clock.fixed(NOW,ZoneOffset.UTC);
    static final Limits LIMITS=new Limits(120,4000,10,100);
    final AtomicBoolean failAudit=new AtomicBoolean();
    final ThreadLocal<Access> current=new ThreadLocal<>();
    NoticeService service;
    @BeforeAll static void schema(){
        if(!DB.isRunning()||DB.getMappedPort(5432)==5434||
            !DB.getJdbcUrl().split("[?]",2)[0].endsWith("/notice_a324_test"))
            throw new IllegalStateException("Disposable database required");
        var ds=new DriverManagerDataSource(DB.getJdbcUrl(),DB.getUsername(),DB.getPassword());
        jdbc=new JdbcTemplate(ds);manager=new JdbcTransactionManager(ds);
        jdbc.execute("""
            create table internal_notices(
                id uuid primary key, actor_id uuid not null, command_id uuid not null,
                title text not null, content text not null, audience text not null check(audience in ('GLOBAL','TEAMS')),
                valid_from timestamptz not null, valid_until timestamptz not null, created_at timestamptz not null,
                unique(actor_id,command_id),check(valid_until>valid_from)
            );
            create table internal_notice_teams(
                notice_id uuid not null references internal_notices(id),team_id uuid not null,
                primary key(notice_id,team_id)
            );
            create index ix_notice_team on internal_notice_teams(team_id,notice_id);
            create index ix_notice_validity on internal_notices(valid_from,valid_until,id);
            create table notice_test_audit(id uuid primary key, actor_id uuid,target_id uuid,outcome text not null);
            """);
    }
    Access master(){return new Access(MASTER,RoleCode.MASTER,true,true,true,Set.of(A),Set.of(A,B));}
    Access reader(Set<UUID> teams){return new Access(USER,RoleCode.SELLER_INTERNAL,true,false,false,teams,Set.of());}
    @BeforeEach void setup(){
        jdbc.update("delete from internal_notice_teams");jdbc.update("delete from internal_notices");jdbc.update("delete from notice_test_audit");
        current.set(master());failAudit.set(false);
        var audit=new Audit(){
            void write(Event e){jdbc.update("insert into notice_test_audit values (?,?,?,?)",
                UUID.randomUUID(),e.actorId(),e.targetId(),e.outcome());}
            public void success(Event e){write(e);if(failAudit.get())throw new IllegalStateException("synthetic failure");}
            public void deniedOrFailed(Event e){write(e);}
        };
        service=new NoticeService(new JdbcNoticeStore(jdbc),current::get,audit,CLOCK,LIMITS,manager);
    }
    @AfterEach void clear(){current.remove();}
    Publish global(String title){return new Publish(title,"Synthetic content",Audience.GLOBAL,Set.of(),NOW,NOW.plusSeconds(600));}
    Publish teams(Set<UUID> ids){return new Publish("Team notice","Synthetic content",Audience.TEAMS,ids,NOW,NOW.plusSeconds(600));}
    long count(String table){return jdbc.queryForObject("select count(*) from "+table,Long.class);}
    Set<UUID> ids(Page p){var ids=new HashSet<UUID>();p.items().forEach(v->ids.add(v.id()));return ids;}
    @Test void globalAndTeamAudienceAreScoped(){
        var g=service.publish(UUID.randomUUID(),global("Global"));var a=service.publish(UUID.randomUUID(),teams(Set.of(A)));
        var b=service.publish(UUID.randomUUID(),teams(Set.of(B)));
        current.set(reader(Set.of(A)));assertEquals(Set.of(g,a),ids(service.current(10,null)));
        current.set(reader(Set.of(B)));assertEquals(Set.of(g,b),ids(service.current(10,null)));
        current.set(reader(Set.of()));assertEquals(Set.of(g),ids(service.current(10,null)));
    }
    @Test void futureAndExpiredAreNotCurrentAndHistoryIsPreserved(){
        var id=service.publish(UUID.randomUUID(),global("Current"));
        service.publish(UUID.randomUUID(),new Publish("Future","Synthetic",Audience.GLOBAL,Set.of(),NOW.plusSeconds(1),NOW.plusSeconds(600)));
        jdbc.update("update internal_notices set valid_from=?,valid_until=? where id=?",
            java.sql.Timestamp.from(NOW.minusSeconds(2)),java.sql.Timestamp.from(NOW),id);
        assertTrue(service.current(10,null).items().isEmpty());assertEquals(2,count("internal_notices"));
    }
    @Test void onlyExplicitlyAuthorizedMasterCanPublish(){
        current.set(new Access(USER,RoleCode.SUPERVISOR,true,true,true,Set.of(A),Set.of(A)));
        assertEquals(403,assertThrows(IdentityException.class,()->service.publish(UUID.randomUUID(),global("Denied"))).status());
        current.set(new Access(MASTER,RoleCode.MASTER,true,false,false,Set.of(A),Set.of(A)));
        assertEquals(403,assertThrows(IdentityException.class,()->service.publish(UUID.randomUUID(),global("Denied"))).status());
        assertEquals(0,count("internal_notices"));
    }
    @Test void globalAndTeamPublishRequireExplicitScope(){
        current.set(new Access(MASTER,RoleCode.MASTER,true,true,false,Set.of(A),Set.of(A)));
        assertEquals(403,assertThrows(IdentityException.class,()->service.publish(UUID.randomUUID(),global("Denied"))).status());
        assertEquals(403,assertThrows(IdentityException.class,()->service.publish(UUID.randomUUID(),teams(Set.of(B)))).status());
        assertNotNull(service.publish(UUID.randomUUID(),teams(Set.of(A))));
    }
    @Test void invalidInputRejected(){
        assertEquals(400,assertThrows(IdentityException.class,()->service.publish(UUID.randomUUID(),
            new Publish(" ","Synthetic",Audience.GLOBAL,Set.of(),NOW,NOW.plusSeconds(1)))).status());
        assertEquals(400,assertThrows(IdentityException.class,()->service.publish(UUID.randomUUID(),teams(Set.of()))).status());
        assertEquals(400,assertThrows(IdentityException.class,()->service.publish(UUID.randomUUID(),
            new Publish("Title","Synthetic",Audience.GLOBAL,Set.of(A),NOW,NOW.plusSeconds(1)))).status());
        assertEquals(400,assertThrows(IdentityException.class,()->service.publish(UUID.randomUUID(),
            new Publish("Title","Synthetic",Audience.GLOBAL,Set.of(),NOW,NOW))).status());
        assertEquals(0,count("internal_notices"));
    }
    @Test void replayIsIdempotentAndConflictFails(){
        UUID key=UUID.randomUUID();var p=global("Same");var id=service.publish(key,p);
        assertEquals(id,service.publish(key,p));assertEquals(1,count("internal_notices"));
        assertEquals(409,assertThrows(IdentityException.class,()->service.publish(key,global("Different"))).status());
        assertEquals(1,jdbc.queryForObject("select count(*) from notice_test_audit where outcome='SUCCESS'",Long.class));
    }
    @Test void replayReauthorizesCurrentScope(){
        UUID key=UUID.randomUUID();var p=teams(Set.of(B));service.publish(key,p);
        current.set(new Access(MASTER,RoleCode.MASTER,true,true,true,Set.of(A),Set.of(A)));
        assertEquals(403,assertThrows(IdentityException.class,()->service.publish(key,p)).status());
        assertEquals(1,count("internal_notices"));
    }
    @Test void auditFailureRollsBackNoticeAndTargets(){
        failAudit.set(true);
        assertEquals(503,assertThrows(IdentityException.class,()->service.publish(UUID.randomUUID(),teams(Set.of(A)))).status());
        assertEquals(0,count("internal_notices"));assertEquals(0,count("internal_notice_teams"));
        assertEquals(0,jdbc.queryForObject("select count(*) from notice_test_audit where outcome='SUCCESS'",Long.class));
    }
    @Test void concurrentSameCommandCreatesSingleNotice() throws Exception {
        UUID key=UUID.randomUUID();var p=teams(Set.of(A));
        var start=new CountDownLatch(1);
        try(var executor=Executors.newFixedThreadPool(2)){
            Callable<UUID> call=()->{current.set(master());try{start.await();return service.publish(key,p);}finally{current.remove();}};
            var a=executor.submit(call);var b=executor.submit(call);start.countDown();
            assertEquals(a.get(10,TimeUnit.SECONDS),b.get(10,TimeUnit.SECONDS));
        }
        assertEquals(1,count("internal_notices"));assertEquals(1,count("internal_notice_teams"));
        assertEquals(1,jdbc.queryForObject("select count(*) from notice_test_audit where outcome='SUCCESS'",Long.class));
    }
    @Test void readRechecksPermissionAndSession(){
        service.publish(UUID.randomUUID(),global("Global"));
        current.set(new Access(USER,RoleCode.SELLER_INTERNAL,false,false,false,Set.of(A),Set.of()));
        assertEquals(403,assertThrows(IdentityException.class,()->service.current(10,null)).status());
        current.remove();assertEquals(401,assertThrows(IdentityException.class,()->service.current(10,null)).status());
    }
    @Test void pagingDoesNotExposeOtherTeams(){
        var g=service.publish(UUID.randomUUID(),global("Global"));var a=service.publish(UUID.randomUUID(),teams(Set.of(A)));
        service.publish(UUID.randomUUID(),teams(Set.of(B)));current.set(reader(Set.of(A)));
        var first=service.current(1,null);assertNotNull(first.nextCursor());var next=service.current(1,first.nextCursor());
        assertNull(next.nextCursor());var found=new HashSet<>(ids(first));found.addAll(ids(next));
        assertEquals(Set.of(g,a),found);
        assertEquals(400,assertThrows(IdentityException.class,()->service.current(101,null)).status());
    }
}

