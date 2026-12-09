package com.atlantic.crm.operational;
import com.zaxxer.hikari.HikariDataSource;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.regex.Pattern;
import org.flywaydb.core.Flyway;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;

/** Local connection factory. Validation only, never migration, repair or DDL. */
public final class LocalOperationalDatabase {
 private LocalOperationalDatabase(){}
 private static final Pattern URL=Pattern.compile("jdbc:postgresql://127\\.0\\.0\\.1:([0-9]{4,5})/(crm_local_operational_([a-z0-9]{8,24}))");
 private static final String V1="C50F18DDDAC2CB1C6A1FCEB0CF43D0570D6BB2F512AE0B902573A3C4E56EEFAE";
 private static final String V2="19A0CBE420F7863CFF2B30B7766CE7117548E2884E15E37CDC7D0E7E78F70CC3";
 private static final String V6="9C1A8C741CE20D56E2B3884D0E672DD7D928FC091F2D12D7AF6542228681CEA4";
 public enum Purpose { APP, BOOTSTRAP }
 public record Target(String database,String username){}
 public static final Set<String> CORE=Set.of("users","roles","permissions","user_roles","role_permissions","teams","team_members","seller_profiles","sessions","audit_events","idempotency_records","identity_bootstrap");
 public static Target target(String url,String user,Purpose purpose){
  var m=URL.matcher(url==null?"":url);if(purpose==null||!m.matches())throw blocked("LOCAL_DATABASE_REQUIRED");
  int port=Integer.parseInt(m.group(1));if(port==5434||port>65535||port==0)throw blocked("LOCAL_DATABASE_REQUIRED");
  if(!("crm_local_"+(purpose==Purpose.APP?"app_":"bootstrap_")+m.group(3)).equals(user))throw blocked("LOCAL_DATABASE_ROLE_REQUIRED");
  return new Target(m.group(2),user);
 }
 static IllegalStateException blocked(String code){return new IllegalStateException(code);}
 public static void requireApprovedMigrations(){
  try(InputStream in=LocalOperationalDatabase.class.getResourceAsStream("/db/operational-approved.sha256")){
   if(in==null)throw blocked("OFFICIAL_MIGRATION_SET_NOT_APPROVED");
   var expected=new TreeMap<String,String>();var versions=new HashSet<Integer>();
   for(String line:new String(in.readAllBytes(),StandardCharsets.US_ASCII).split("\\R")){
    if(line.isBlank())continue;
    var m=Pattern.compile("(V([1-9][0-9]*)__[A-Za-z0-9_]+\\.sql) ([A-Fa-f0-9]{64})").matcher(line);
    if(!m.matches()||expected.put(m.group(1),m.group(3).toUpperCase(Locale.ROOT))!=null||!versions.add(Integer.parseInt(m.group(2))))throw blocked("OFFICIAL_MIGRATION_MANIFEST_INVALID");
   }
   if(!V1.equals(expected.get("V1__identity_core.sql"))||!V2.equals(expected.get("V2__identity_links.sql")))throw blocked("APPROVED_V12_HASH_MISMATCH");
   if(!versions.containsAll(List.of(1,2,3,4,5,6,7,8,9)))throw blocked("RESERVED_MIGRATION_SET_INCOMPLETE");
   if(!V6.equals(expected.get("V6__idempotency.sql")))throw blocked("APPROVED_V6_HASH_MISMATCH");
   var actual=new TreeMap<String,String>();
   for(var resource:new PathMatchingResourcePatternResolver().getResources("classpath*:db/migration/V*.sql")){
    try(var sql=resource.getInputStream()){
     String hash=HexFormat.of().withUpperCase().formatHex(MessageDigest.getInstance("SHA-256").digest(sql.readAllBytes()));
     if(actual.put(resource.getFilename(),hash)!=null)throw blocked("DUPLICATE_MIGRATION_RESOURCE");
    }
   }
   if(!actual.equals(expected))throw blocked("OFFICIAL_MIGRATION_HASH_MISMATCH");
  }catch(IllegalStateException e){throw e;}catch(Exception e){throw blocked("OFFICIAL_MIGRATION_VALIDATION_FAILED");}
 }
 public static HikariDataSource open(String url,String user,String password,Purpose purpose,Set<String> tables){
  Target target=target(url,user,purpose);if(password==null||password.isBlank())throw blocked("LOCAL_DATABASE_SECRET_REQUIRED");
  requireApprovedMigrations(); // before JDBC
  var ds=new HikariDataSource();ds.setJdbcUrl(url);ds.setUsername(user);ds.setPassword(password);
  ds.setSchema("public");ds.setMaximumPoolSize(8);ds.setMinimumIdle(0);ds.setConnectionTimeout(5000);ds.setInitializationFailTimeout(5000);
  try{
   var j=new JdbcTemplate(ds);
   if(!target.database().equals(j.queryForObject("select current_database()",String.class))||!target.username().equals(j.queryForObject("select current_user",String.class))||!"public".equals(j.queryForObject("select current_schema()",String.class))||j.queryForObject("select current_setting('server_version_num')::int/10000",Integer.class)!=17)throw blocked("LOCAL_DATABASE_IDENTITY_MISMATCH");
   if(!Boolean.TRUE.equals(j.queryForObject("""
    select not (r.rolsuper or r.rolcreatedb or r.rolcreaterole or r.rolreplication or r.rolbypassrls)
    and not exists(select 1 from pg_auth_members m where m.member=r.oid)
    and not exists(select 1 from pg_database d where d.datname=current_database() and d.datdba=r.oid)
    and not exists(select 1 from pg_class c join pg_namespace n on n.oid=c.relnamespace where n.nspname='public' and c.relowner=r.oid)
    and not has_schema_privilege(current_user,'public','CREATE')
    and not has_database_privilege(current_user,current_database(),'CREATE')
    from pg_roles r where r.rolname=current_user
    """,Boolean.class)))throw blocked("LOCAL_DATABASE_ROLE_EXCESSIVE");
   Flyway flyway=Flyway.configure().dataSource(ds).locations("classpath:db/migration").schemas("public").cleanDisabled(true).load();
   flyway.validate();if(flyway.info().pending().length!=0)throw blocked("OFFICIAL_MIGRATION_PENDING");
   var names=new HashSet<>(j.queryForList("select table_name from information_schema.tables where table_schema='public' and table_type='BASE TABLE'",String.class));
   var required=new HashSet<>(CORE);required.addAll(tables);if(!names.containsAll(required))throw blocked("OFFICIAL_SCHEMA_INCOMPLETE");
   if(Boolean.TRUE.equals(j.queryForObject("select has_table_privilege(current_user,'public.audit_events','UPDATE,DELETE,TRUNCATE')",Boolean.class)))throw blocked("AUDIT_ROLE_EXCESSIVE");
   if(purpose==Purpose.APP&&Boolean.TRUE.equals(j.queryForObject("select has_table_privilege(current_user,'public.identity_bootstrap','INSERT,UPDATE,DELETE,TRUNCATE')",Boolean.class)))throw blocked("BOOTSTRAP_ROLE_EXCESSIVE");
   return ds;
  }catch(RuntimeException e){ds.close();throw blocked("LOCAL_SCHEMA_OR_ROLE_VALIDATION_FAILED");}
 }
}

