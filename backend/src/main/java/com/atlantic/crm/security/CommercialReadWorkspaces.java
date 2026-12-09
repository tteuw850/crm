package com.atlantic.crm.security;
import com.atlantic.crm.equipment.*;
import com.atlantic.crm.lead.*;
import com.atlantic.crm.identity.*;
import com.atlantic.crm.identity.IdentityPorts.*;
import java.time.Clock;
import java.util.*;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.ObjectMapper;

/** Explicit isolated laboratory composition; no grants, no operational schema or provider. */
@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name={"crm.api.enabled","crm.commercial.enabled","crm.commercial.read-workspaces.enabled"},havingValue="true")
public class CommercialReadWorkspaces {
 public CommercialReadWorkspaces(Environment env){
  if(!env.getProperty("crm.api.dev-loopback",Boolean.class,false)||env.getProperty("crm.local-operational.enabled",Boolean.class,false)
    ||Arrays.asList(env.getActiveProfiles()).contains("local-operational")||env.getProperty("crm.lead.enabled",Boolean.class,false))
   throw new IllegalStateException("Workspaces require explicit isolated laboratory mode");
 }
 @Bean ManagedEquipmentService managedEquipment(JdbcTemplate j,CommercialAccess access,Idempotency receipts,Audit audit,IdentityCursor cursor,@Qualifier("crmApiJson") ObjectMapper json,Clock clock,PlatformTransactionManager tm){return new ManagedEquipmentService(j,access,receipts,audit,cursor,json,clock,tm);}
 @Bean ManagedLeadService managedLeads(JdbcTemplate j,CommercialAccess access,Idempotency receipts,Audit audit,IdentityCursor cursor,@Qualifier("crmApiJson") ObjectMapper json,Clock clock,PlatformTransactionManager tm){return new ManagedLeadService(j,access,receipts,audit,cursor,json,clock,tm);}
}
