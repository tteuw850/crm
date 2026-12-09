package com.atlantic.crm.validation;
import java.sql.*;
import java.util.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import org.flywaydb.core.Flyway;
import org.hibernate.cfg.Configuration;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import com.atlantic.crm.identity.*;

@Testcontainers
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class V12MigrationTest {
 @Container static final PostgreSQLContainer DB = new PostgreSQLContainer("postgres:17-alpine").withDatabaseName("crm_v12_disposable");
 static Flyway flyway;
 static final String U="00000000-0000-4000-8000-000000000001", U2="00000000-0000-4000-8000-000000000002", R="00000000-0000-4000-8000-000000000003", R2="00000000-0000-4000-8000-000000000004", P="00000000-0000-4000-8000-000000000005", X="00000000-0000-4000-8000-000000000099";
 static Connection connection() throws SQLException {return DriverManager.getConnection(DB.getJdbcUrl(),DB.getUsername(),DB.getPassword());}
 static void sql(String s) throws SQLException {try(var c=connection();var st=c.createStatement()){st.executeUpdate(s);}}
 static long count(String s) throws SQLException {try(var c=connection();var st=c.createStatement();var rs=st.executeQuery(s)){assertTrue(rs.next());return rs.getLong(1);}}
 static String q(String v){return "'"+v+"'";}
 static String user(String id,String email,String name,String status,String hash,int version){return "insert into users values ("+q(id)+","+q(name)+","+q(email)+","+q(email)+","+hash+","+q(status)+",0,"+version+",now(),now(),null)";}
 static void rejects(String state,String s){assertEquals(state,assertThrows(SQLException.class,()->sql(s)).getSQLState());}
 static String link(String id,String user,String role,String revoked){return "insert into user_roles values ("+q(id)+","+q(user)+","+q(role)+",now(),"+revoked+",null,null)";}
 static String grant(String id,String role,String permission,String revoked){return "insert into role_permissions values ("+q(id)+","+q(role)+","+q(permission)+",now(),"+revoked+")";}
 static String id(){return UUID.randomUUID().toString();}
 @BeforeAll static void migrate(){
  assertTrue(DB.isRunning());assertNotEquals(5434,DB.getMappedPort(5432));assertTrue(DB.getJdbcUrl().split("[?]",2)[0].endsWith("/crm_v12_disposable"));
  flyway=Flyway.configure().dataSource(DB.getJdbcUrl(),DB.getUsername(),DB.getPassword()).locations("classpath:db/migration").target("2").cleanDisabled(true).load();
  assertEquals(2,flyway.migrate().migrationsExecuted);flyway.validate();
 }
 @Test @Order(1) void tablesAndHistory() throws Exception {
  assertEquals(5,count("select count(*) from information_schema.tables where table_schema='public' and table_name in ('users','roles','permissions','user_roles','role_permissions')"));
  assertEquals(6,count("select count(*) from information_schema.tables where table_schema='public' and table_type='BASE TABLE'"));
  assertEquals(2,count("select count(*) from flyway_schema_history where success and version in ('1','2')"));
  assertEquals(1,count("select case when current_setting('server_version_num')::int between 170000 and 179999 then 1 else 0 end"));
 }
 @Test @Order(2) void validSyntheticRecords() throws Exception {
  sql(user(U,"alpha@example.invalid","Alpha","PENDING_ACTIVATION","null",0));
  sql(user(U2,"beta@example.invalid","Beta","ACTIVE","'$argon2id$synthetic-placeholder'",0));
  sql("insert into roles values ("+q(R)+",'MASTER','Master',true,0,now(),now()),("+q(R2)+",'SELLER','Seller',true,0,now(),now())");
  sql("insert into permissions values ("+q(P)+",'TEST_READ','Synthetic permission')");
  sql(link(id(),U2,R,"null"));sql(grant(id(),R,P,"null"));
  assertEquals(1,count("select count(*) from users u join user_roles ur on ur.user_id=u.id join roles r on r.id=ur.role_id join role_permissions rp on rp.role_id=r.id join permissions p on p.id=rp.permission_id where ur.revoked_at is null and rp.revoked_at is null"));
 }
 @Test @Order(3) void primaryAndForeignKeys() {
  rejects("23505",user(U,"other@example.invalid","Other","PENDING_ACTIVATION","null",0));
  rejects("23503",link(id(),X,R,"null"));rejects("23503",link(id(),U,X,"null"));rejects("23503",grant(id(),R,X,"null"));rejects("23503",grant(id(),X,P,"null"));
  rejects("23503","delete from roles where id="+q(R));
  rejects("23503","delete from users where id="+q(U2));
 }
 @Test @Order(4) void constraintsAndUniqueness() {
  rejects("23505",user(id(),"alpha@example.invalid","Duplicate","PENDING_ACTIVATION","null",0));
  rejects("23514",user(id(),"blank@example.invalid","   ","PENDING_ACTIVATION","null",0));
  rejects("23514",user(id(),"invalid@example.invalid","Invalid","BOGUS","null",0));
  rejects("23514",user(id(),"missing@example.invalid","Missing","ACTIVE","null",0));
  rejects("23514",user(id(),"bad@example.invalid","Bad","ACTIVE","'plain'",0));
  rejects("23514",user(id(),"pending@example.invalid","Pending","PENDING_ACTIVATION","'secret'",0));
  rejects("23514",user(id(),"version@example.invalid","Version","PENDING_ACTIVATION","null",-1));
  rejects("23505","insert into roles values ("+q(id())+",'MASTER','Duplicate',true,0,now(),now())");
  rejects("23505","insert into permissions values ("+q(id())+",'TEST_READ','Duplicate')");
  rejects("23514",link(id(),U,R,"now()-interval '1 day'"));
  rejects("23514",grant(id(),R,P,"now()-interval '1 day'"));
 }
 @Test @Order(5) void partialUniqueAndHistory() throws Exception {
  rejects("23505",link(id(),U2,R2,"null"));rejects("23505",grant(id(),R,P,"null"));
  sql("update user_roles set revoked_at=now() where user_id="+q(U2));
  sql(link(id(),U2,R2,"null"));
  sql("update role_permissions set revoked_at=now() where role_id="+q(R));
  sql(grant(id(),R,P,"null"));
  assertEquals(2,count("select count(*) from user_roles where user_id="+q(U2)));
  assertEquals(1,count("select count(*) from user_roles where user_id="+q(U2)+" and revoked_at is null"));
  assertEquals(2,count("select count(*) from role_permissions where role_id="+q(R)));
 }
 @Test @Order(6) void indexCatalog() throws Exception {
  assertEquals(5,count("select count(*) from pg_constraint where contype='p' and conrelid in ('users'::regclass,'roles'::regclass,'permissions'::regclass,'user_roles'::regclass,'role_permissions'::regclass)"));
  assertEquals(6,count("select count(*) from pg_constraint where contype='f' and conrelid in ('user_roles'::regclass,'role_permissions'::regclass)"));
  assertEquals(2,count("select count(*) from pg_indexes where schemaname='public' and indexname in ('uq_user_roles_active','uq_role_permissions_active') and indexdef like '%UNIQUE%WHERE%'"));
  assertEquals(7,count("select count(*) from pg_indexes where schemaname='public' and indexname in ('ix_users_status_id','ix_user_roles_user','ix_user_roles_role','ix_user_roles_granted_by','ix_user_roles_revoked_by','ix_role_permissions_role','ix_role_permissions_permission')"));
 }
 @Test @Order(7) void hibernateValidation() {
  var cfg=new Configuration();
  for(var entity:List.of(UserEntity.class,RoleEntity.class,PermissionEntity.class,UserRoleEntity.class,RolePermissionEntity.class))cfg.addAnnotatedClass(entity);
  cfg.setProperty("hibernate.connection.url",DB.getJdbcUrl());cfg.setProperty("hibernate.connection.username",DB.getUsername());cfg.setProperty("hibernate.connection.password",DB.getPassword());cfg.setProperty("hibernate.hbm2ddl.auto","validate");
  try(var sf=cfg.buildSessionFactory();var session=sf.openSession()){assertNotNull(session.find(UserEntity.class,UUID.fromString(U)));assertNotNull(session.find(RoleEntity.class,UUID.fromString(R)));}
 }
 @Test @Order(8) void flywayIdempotency() throws Exception {
  flyway.validate();assertEquals(0,flyway.migrate().migrationsExecuted);assertEquals(2,count("select count(*) from flyway_schema_history where success and version in ('1','2')"));assertEquals(2,count("select count(*) from users"));
 }
}

