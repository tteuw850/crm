package com.atlantic.crm.operational;
import java.util.*;
import org.junit.jupiter.api.Test;
import com.atlantic.crm.security.OperationalCatalog;
import static org.junit.jupiter.api.Assertions.*;
class LocalOperationalGateTest {
 @Test void onlyIsolatedNamedLoopbackTargets(){
  var p=LocalOperationalDatabase.Purpose.APP;
  assertEquals("crm_local_operational_abcdef123456",LocalOperationalDatabase.target("jdbc:postgresql://127.0.0.1:55001/crm_local_operational_abcdef123456","crm_local_app_abcdef123456",p).database());
  for(String u:List.of("jdbc:postgresql://127.0.0.1:5434/crm_local_operational_abcdef123456","jdbc:postgresql://127.0.0.1:55001/crm_atlantic_drones","jdbc:postgresql://localhost:55001/crm_local_operational_abcdef123456","jdbc:postgresql://127.0.0.1:55001/crm_local_operational_abcdef123456?user=other"))
   assertThrows(IllegalStateException.class,()->LocalOperationalDatabase.target(u,"crm_local_app_abcdef123456",p));
  assertThrows(IllegalStateException.class,()->LocalOperationalDatabase.target("jdbc:postgresql://127.0.0.1:55001/crm_local_operational_abcdef123456","postgres",p));
 }
 @Test void incompleteOfficialSetRefusedBeforeConnection(){
  var e=assertThrows(IllegalStateException.class,()->LocalOperationalDatabase.open("jdbc:postgresql://127.0.0.1:55001/crm_local_operational_abcdef123456","crm_local_app_abcdef123456","synthetic-fixture",LocalOperationalDatabase.Purpose.APP,Set.of()));
  assertEquals("OFFICIAL_MIGRATION_SET_NOT_APPROVED",e.getMessage());
 }
 @Test void ceilingIsNotGrant(){
  assertFalse(OperationalCatalog.effective("MASTER","customer.create",Set.of(),0));
  assertTrue(OperationalCatalog.effective("MASTER","customer.create",Set.of("customer.create"),0));
  assertFalse(OperationalCatalog.effective("SUPERVISOR","customer.create",Set.of("customer.create"),1));
  assertFalse(OperationalCatalog.effective("SELLER_EXTERNAL","routing.participate",Set.of("routing.participate"),1));
  assertFalse(OperationalCatalog.effective("SELLER_INTERNAL","customer.read",Set.of("customer.read"),2));
  assertFalse(OperationalCatalog.allowed("MASTER","external.real.enable"));
  assertFalse(OperationalCatalog.allowed("routing-worker","identity.user.manage"));
 }
}

