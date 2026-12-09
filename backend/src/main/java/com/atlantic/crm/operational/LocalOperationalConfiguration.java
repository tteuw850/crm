package com.atlantic.crm.operational;
import java.util.*;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
@Configuration(proxyBeanMethods=false)
@Profile("local-operational")
public class LocalOperationalConfiguration {
 @Bean(destroyMethod="close")
 HikariDataSource localOperationalDataSource(Environment e){
  if(!e.getProperty("crm.local-operational.enabled",Boolean.class,false)||!e.getProperty("crm.api.enabled",Boolean.class,false)||
     !e.getProperty("crm.auth.enabled",Boolean.class,false)||!e.getProperty("crm.identity.enabled",Boolean.class,false)||
     !e.getProperty("crm.api.dev-loopback",Boolean.class,false)||!"127.0.0.1".equals(e.getProperty("server.address"))||
     e.getProperty("spring.flyway.enabled",Boolean.class,false)||!"never".equals(e.getProperty("spring.sql.init.mode"))||
     e.getProperty("crm.aftersales.enabled",Boolean.class,false)||e.getProperty("crm.aftersales.synthetic.enabled",Boolean.class,false)||
     e.getProperty("crm.conversation.enabled",Boolean.class,false)||e.getProperty("crm.message.enabled",Boolean.class,false)||e.getProperty("crm.campaign.enabled",Boolean.class,false))
   throw LocalOperationalDatabase.blocked("LOCAL_OPERATIONAL_PROFILE_NOT_AUTHORIZED");
  var required=new HashSet<String>();
  if(e.getProperty("crm.commercial.enabled",Boolean.class,false))required.addAll(List.of("internal_notices","internal_notice_teams","customers"));
  var modules=Map.of("customer",List.of("customers","customer_favorites","customer_history","leads"),
   "opportunity",List.of("opportunities","opportunity_stage_history","leads","customers"),"task",List.of("tasks","task_history","customers"),
   "importcsv",List.of("leads","customers","importcsv_portfolio_rows"),"visit",List.of("commercial_visits","commercial_visit_history","customers"),
   "campaign.audience",List.of("commercial_campaigns","commercial_campaign_teams","commercial_campaign_opportunities","opportunities"),
   "routing.admin",List.of("routing_calendar_settings","routing_cursors","routing_cycles","routing_attempts","routing_attempt_clocks","routing_alerts","conversations","messages","conversation_episodes","conversation_events","channels","channel_teams","channel_identities"));
  modules.forEach((name,tables)->{if(e.getProperty("crm."+name+".enabled",Boolean.class,false))required.addAll(tables);});
  return LocalOperationalDatabase.open(e.getRequiredProperty("spring.datasource.url"),e.getRequiredProperty("spring.datasource.username"),e.getRequiredProperty("spring.datasource.password"),LocalOperationalDatabase.Purpose.APP,required);
 }
}

