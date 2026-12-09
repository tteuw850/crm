package com.atlantic.crm.validation;

import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import com.atlantic.crm.identity.*;
import com.atlantic.crm.shared.JdbcIdempotency;
import static com.atlantic.crm.identity.IdentityPorts.*;
import static org.junit.jupiter.api.Assertions.*;

/** Deliberately partial chain, only disposable PostgreSQL. Never certify operational completeness. */
@Testcontainers
class V6MigrationTest {
 @Container static final PostgreSQLContainer DB=new PostgreSQLContainer("postgres:17-alpine").withDatabaseName("crm_v6_disposable");
 static JdbcTemplate j;static TransactionTemplate tx;static Flyway flyway;
 static final UUID U=UUID.randomUUID();
 static final Instant NOW=Instant.parse("2026-11-30T12:00:00Z");
 static final String HASH="a".repeat(64),OTHER="b".repeat(64);
 @BeforeAll static void migrate(){
  assertTrue(DB.isRunning());assertNotEquals(5434,DB.getMappedPort(5432));assertTrue(DB.getJdbcUrl().split("[?]",2)[0].endsWith("/crm_v6_disposable"));
  var ds=new DriverManagerDataSource(DB.getJdbcUrl(),DB.getUsername(),DB.getPassword());
  flyway=Flyway.configure().dataSource(ds).locations("classpath:db/migration").target("6").cleanDisabled(true).load();
  assertEquals(3,flyway.migrate().migrationsExecuted);flyway.validate();
  j=new JdbcTemplate(ds);tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
  j.update("insert into users values(?,?,?,?,null,'PENDING_ACTIVATION',0,0,now(),now(),null)",U,"Synthetic","v6@example.test","v6@example.test");
 }
 @BeforeEach void reset(){j.update("delete from idempotency_records");}
 JdbcIdempotency store(){return new JdbcIdempotency(j);}
 Key key(String value){return new Key(U,"POST","/api/v1/customers",value);}
 Receipt run(Key k,String hash,Instant time,java.util.function.Supplier<Receipt> effect){return tx.execute(s->store().execute(k,hash,time,effect));}
 int count(){return j.queryForObject("select count(*) from idempotency_records",Integer.class);}
 @Test void exactPartialChainAndIndex(){
  assertEquals(List.of("1","2","6"),j.queryForList("select version from flyway_schema_history where success order by installed_rank",String.class));
  assertEquals(1,j.queryForObject("select count(*) from pg_indexes where schemaname='public' and indexname='ix_idempotency_expiration'",Integer.class));
  assertEquals(0,flyway.migrate().migrationsExecuted);flyway.validate();
 }
 @Test void replayConflictAndExpiry(){
  var k=key("fixture");var r=new Receipt(201,"{\"id\":\"synthetic\"}");
  assertEquals(r,run(k,HASH,NOW,()->r));assertEquals(r,run(k,HASH,NOW.plusSeconds(1),()->{fail("unexpected replay effect");return null;}));
  assertEquals(409,assertThrows(IdentityException.class,()->run(k,OTHER,NOW,()->r)).status());
  assertEquals(1,count());assertEquals(new Receipt(204,null),run(k,OTHER,NOW.plus(Duration.ofHours(24)),()->new Receipt(204,null)));assertEquals(1,count());
 }
 @Test void rollbackAndNoUnsuccessfulReceipt(){
  assertThrows(IllegalStateException.class,()->run(key("rollback"),HASH,NOW,()->{throw new IllegalStateException("synthetic failure");}));
  assertEquals(0,count());assertThrows(IllegalStateException.class,()->run(key("failure"),HASH,NOW,()->new Receipt(403,"{}")));assertEquals(0,count());
  assertThrows(IllegalStateException.class,()->store().execute(key("outside"),HASH,NOW,()->new Receipt(201,"{}")));
 }
 @Test void concurrentReservationSingleEffectAndReplay()throws Exception{
  var reserved=new java.util.concurrent.CountDownLatch(1);var release=new java.util.concurrent.CountDownLatch(1);
  var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
  var k=key("race");var receipt=new Receipt(201,"{}");var effects=new java.util.concurrent.atomic.AtomicInteger();
  try{
   var first=pool.submit(()->run(k,HASH,NOW,()->{
    effects.incrementAndGet();reserved.countDown();try{if(!release.await(10,java.util.concurrent.TimeUnit.SECONDS))throw new IllegalStateException("test timeout");}catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException(e);}return receipt;
   }));
   assertTrue(reserved.await(10,java.util.concurrent.TimeUnit.SECONDS));
   var second=pool.submit(()->assertThrows(IdentityException.class,()->run(k,HASH,NOW,()->{effects.incrementAndGet();return receipt;})).status());
   assertEquals(409,second.get(10,java.util.concurrent.TimeUnit.SECONDS));
   release.countDown();assertEquals(receipt,first.get(10,java.util.concurrent.TimeUnit.SECONDS));
   assertEquals(receipt,run(k,HASH,NOW,()->{effects.incrementAndGet();return receipt;}));assertEquals(1,effects.get());assertEquals(1,count());
  }finally{release.countDown();pool.shutdownNow();assertTrue(pool.awaitTermination(10,java.util.concurrent.TimeUnit.SECONDS));}
 }
 @Test void databaseConstraints(){
  String insert="insert into idempotency_records values(?,?,?,?,?,?,?,now())";
  assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->j.update(insert,UUID.randomUUID(),"POST","/api/v1/customers","k",HASH,201,"{}"));
  for(var bad:List.of("GET","BOGUS"))assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->j.update(insert,U,bad,"/api/v1/customers","k",HASH,201,"{}"));
  assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->j.update(insert,U,"POST","/api/v1/customers","k","wrong",201,"{}"));
  assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->j.update(insert,U,"POST","/api/v1/customers","k",HASH,null,"{}"));
  assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->j.update(insert,U,"POST","/api/v1/customers","k",HASH,500,"{}"));
  assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->j.update(insert,U,"POST","/api/v1/customers","k",HASH,201,"a".repeat(1048577)));
  assertEquals(0,count());
 }
}

