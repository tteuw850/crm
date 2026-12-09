package com.atlantic.crm.security;

import com.atlantic.crm.bling.*;
import com.atlantic.crm.customer.*;
import com.atlantic.crm.identity.*;
import com.atlantic.crm.identity.IdentityPorts.*;
import com.atlantic.crm.notice.*;
import java.time.Clock;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.ObjectMapper;

/** Explicit composition, default off. No schema creation, seed, or real provider. */
@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name={"crm.api.enabled","crm.commercial.enabled"},havingValue="true")
public class CommercialConfig {
    @Bean CommercialAccess commercialAccess(JdbcTemplate j,Sessions s){return new CommercialAccess(j,s);}
    @Bean @ConditionalOnMissingBean(PurchaseLookup.class) PurchaseLookup fakePurchaseLookup(Clock c){
        return new FakeBlingPurchaseLookup(List.of(),c); // no invented mapping
    }
    @Bean NoticeService notices(JdbcTemplate j,CommercialAccess access,Audit audit,Clock clock,PlatformTransactionManager tm){
        return new NoticeService(new JdbcNoticeStore(j),()->{
            var a=access.resolve();
            var targets=a.has("notice.publish.team")?access.activeTeams(a,"notice.publish.team"):Set.<UUID>of();
            return new NoticeModel.Access(a.id(),IdentityDtos.RoleCode.valueOf(a.role()),a.has("notice.read"),
                a.has("notice.publish"),a.has("notice.publish.global"),a.teams(),targets,a.version(),a.has("notice.history.read"));
        },audit,clock,new NoticeModel.Limits(120,4000,10,100),tm);
    }
    @Bean @ConditionalOnProperty(name="crm.routing.admin.enabled",havingValue="true")
    com.atlantic.crm.routing.RoutingAdminService routingAdmin(JdbcTemplate j,CommercialAccess a,Sessions s,Audit audit,Idempotency receipts,Clock clock,PlatformTransactionManager tm,@Qualifier("crmApiJson") ObjectMapper json){
        return new com.atlantic.crm.routing.RoutingAdminService(j,a,s,audit,receipts,clock,tm,json);
    }
    @Bean @ConditionalOnProperty(name="crm.campaign.audience.enabled",havingValue="true")
    com.atlantic.crm.campaign.AudienceCampaignService commercialCampaigns(JdbcTemplate j,CommercialAccess a,Idempotency receipts,Audit audit,IdentityCursor cursor,
        @Qualifier("crmApiJson") ObjectMapper json,Clock clock,PlatformTransactionManager tm,org.springframework.core.env.Environment env){
        if(env.getProperty("crm.campaign.enabled",Boolean.class,false))throw new IllegalStateException("Legacy candidate campaign contract must remain disabled");
        return new com.atlantic.crm.campaign.AudienceCampaignService(j,a,receipts,audit,cursor,json,clock,tm);
    }
    @Bean @ConditionalOnProperty(name="crm.aftersales.enabled",havingValue="true")
    com.atlantic.crm.aftersales.AfterSalesService commercialAfterSales(JdbcTemplate j,Sessions s,Idempotency receipts,Audit audit,IdentityCursor cursor,
        @Qualifier("crmApiJson") ObjectMapper json,Clock clock,PlatformTransactionManager tm,org.springframework.core.env.Environment env){
        if(!env.getProperty("crm.aftersales.synthetic.enabled",Boolean.class,false)||!env.getProperty("crm.api.dev-loopback",Boolean.class,false))
            throw new IllegalStateException("After-sales requires explicit laboratory synthetic mode");
        return new com.atlantic.crm.aftersales.AfterSalesService(new com.atlantic.crm.aftersales.JdbcAfterSalesRepository(j),s,
            new com.atlantic.crm.aftersales.ApprovedAfterSalesPolicy(),new com.atlantic.crm.aftersales.SyntheticSaleReference(j),receipts,audit,cursor,json,clock,tm);
    }
    @Bean @ConditionalOnProperty(name="crm.visit.enabled",havingValue="true")
    com.atlantic.crm.visit.VisitService commercialVisits(JdbcTemplate j,CommercialAccess access,Idempotency receipts,Audit audit,IdentityCursor cursor,
        @Qualifier("crmApiJson") ObjectMapper json,Clock clock,PlatformTransactionManager tm){
        return new com.atlantic.crm.visit.VisitService(j,access,receipts,audit,cursor,json,clock,tm);
    }
    @Bean @ConditionalOnProperty(name="crm.importcsv.enabled",havingValue="true")
    com.atlantic.crm.importcsv.ImportService commercialImports(JdbcTemplate j,Sessions s,Idempotency receipts,Audit audit,
        @Qualifier("crmApiJson") ObjectMapper json,Clock clock,PlatformTransactionManager tm,org.springframework.core.env.Environment env){
        byte[] key;
        try{key=Base64.getDecoder().decode(env.getRequiredProperty("crm.importcsv.preview-key"));
            if(key.length<32)throw new IllegalArgumentException();
            for(String property:List.of("crm.api.csrf-key","crm.api.rate-key","crm.api.cursor-key"))
                if(Arrays.equals(key,Base64.getDecoder().decode(env.getRequiredProperty(property))))throw new IllegalArgumentException();
        }catch(RuntimeException ex){throw new IllegalStateException("Dedicated import preview key required");}
        return new com.atlantic.crm.importcsv.ImportService(new com.atlantic.crm.importcsv.JdbcImportRepository(j),s,
            new com.atlantic.crm.importcsv.ApprovedImportPolicy(),receipts,audit,key,json,clock,tm);
    }
    @Bean @ConditionalOnProperty(name="crm.opportunity.enabled",havingValue="true")
    com.atlantic.crm.opportunity.OpportunityService commercialOpportunities(JdbcTemplate j,Sessions s,Idempotency receipts,Audit audit,IdentityCursor cursor,
        @Qualifier("crmApiJson") ObjectMapper json,Clock clock,PlatformTransactionManager tm){
        return new com.atlantic.crm.opportunity.OpportunityService(new com.atlantic.crm.opportunity.JdbcOpportunityRepository(j),s,
            new com.atlantic.crm.opportunity.ApprovedOpportunityPolicy(),receipts,audit,cursor,json,clock,tm);
    }
    @Bean @ConditionalOnProperty(name="crm.task.enabled",havingValue="true")
    com.atlantic.crm.task.TaskService commercialTasks(JdbcTemplate j,Sessions s,Idempotency receipts,Audit audit,IdentityCursor cursor,
        @Qualifier("crmApiJson") ObjectMapper json,Clock clock,PlatformTransactionManager tm){
        return new com.atlantic.crm.task.TaskService(new com.atlantic.crm.task.JdbcTaskRepository(j),s,
            new com.atlantic.crm.task.ApprovedTaskPolicy(j),receipts,audit,cursor,json,clock,tm);
    }
    @Bean @ConditionalOnProperty(name="crm.customer.enabled",havingValue="true")
    CustomerService commercialCustomers(JdbcTemplate j,Sessions s,Idempotency receipts,Audit audit,IdentityCursor cursor,
        @Qualifier("crmApiJson") ObjectMapper json,Clock clock,PlatformTransactionManager tm){
        CustomerPolicy p=new CustomerPolicy(){
            public boolean approved(String role,String cap,Scope scope){return Set.of("customer.read","customer.create").contains(cap)&&CommercialPermissions.ceiling(role,cap).map(x->x.name().equals(scope.name())).orElse(false);}
            public boolean requiresPortfolio(){return true;}
        };
        return new CustomerService(new JdbcCustomerRepository(j),s,p,receipts,audit,cursor,json,clock,tm);
    }
}

